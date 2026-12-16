package com.traveldna.app.trip

import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.toByteArray
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ActivitiesTest {
    private val date = "2027-05-14"
    private val headers = headersOf(HttpHeaders.ContentType, "application/json")
    private fun activity(id: String = "a", day: String = date) =
        """{"id":"$id","date":"$day","name":"Museum","startTime":"09:00","notes":null}"""
    private fun page(items: String = "", number: Int = 0, more: Boolean = false) =
        """{"items":[$items],"page":$number,"size":50,"hasNext":$more}"""

    @Test
    fun validatesMinutePrecisionAndTrimmedFieldLimits() {
        assertTrue(validateActivityForm(" Museum ", "00:00", "").isValid)
        assertTrue(validateActivityForm("x".repeat(120), "23:59", "x".repeat(1000)).isValid)
        for (time in listOf("", "9:00", "24:00", "12:60", "09:00:00", "09:00Z")) {
            assertFalse(validateActivityForm("Museum", time, "").isValid)
        }
        assertFalse(validateActivityForm(" ", "09:00", "").isValid)
        assertFalse(validateActivityForm("x".repeat(121), "09:00", "").isValid)
        assertFalse(validateActivityForm("Museum", "09:00", "x".repeat(1001)).isValid)
    }

    @Test
    fun loadsOnlyTheSelectedTripDayWithBoundedPaging() = runTest {
        var requests = 0
        val api = TripsApi("http://localhost:8080", MockEngine { request ->
            requests++
            assertEquals("/api/trips/trip-1/activities", request.url.encodedPath)
            assertEquals(date, request.url.parameters["date"])
            assertEquals("0", request.url.parameters["page"])
            assertEquals("50", request.url.parameters["size"])
            respond(page(), headers = headers)
        })
        try {
            val store = ActivitiesState(api, "trip-1", date)
            assertFalse(store.state.value.hasLoaded)
            store.refresh()
            assertTrue(store.state.value.hasLoaded)
            assertTrue(store.state.value.items.isEmpty())
            store.loadMore()
            assertEquals(1, requests)
        } finally { api.close() }
    }

    @Test
    fun laterPageFailureRetainsRowsAndRetryTargetsTheFailedPage() = runTest {
        var fail = true
        val api = TripsApi("http://localhost:8080", MockEngine { request ->
            when (request.url.parameters["page"]) {
                "0" -> respond(page(activity(), more = true), headers = headers)
                else -> if (fail) respond("Private failure", HttpStatusCode.InternalServerError)
                else respond(page("${activity()},${activity("b")}", 1), headers = headers)
            }
        })
        try {
            val store = ActivitiesState(api, "trip-1", date)
            store.refresh()
            store.loadMore()
            assertEquals(listOf("a"), store.state.value.items.map { it.id })
            assertEquals(1, store.state.value.failedPage)
            assertFalse(store.state.value.error!!.contains("Private"))
            fail = false
            store.retry()
            assertEquals(listOf("a", "b"), store.state.value.items.map { it.id })
            assertFalse(store.state.value.hasNext)
        } finally { api.close() }
    }

    @Test
    fun failedRefreshRetriesPageZeroEvenWhenOlderRowsHaveAnotherPage() = runTest {
        val pages = mutableListOf<String?>()
        var fail = false
        val api = TripsApi("http://localhost:8080", MockEngine { request ->
            pages += request.url.parameters["page"]
            if (fail) respond("{}", HttpStatusCode.ServiceUnavailable)
            else respond(page(activity(), more = true), headers = headers)
        })
        try {
            val store = ActivitiesState(api, "trip-1", date)
            store.refresh()
            fail = true
            store.refresh()
            fail = false
            store.retry()
            assertEquals(listOf<String?>("0", "0", "0"), pages)
            assertEquals(null, store.state.value.error)
        } finally { api.close() }
    }

    @Test
    fun createsTrimmedJsonAndReloadsTheDayAfterSave() = runTest {
        var saved = false
        var gets = 0
        val api = TripsApi("http://localhost:8080", MockEngine { request ->
            if (request.method == HttpMethod.Post) {
                assertEquals("/api/trips/trip-1/activities", request.url.encodedPath)
                val json = request.body.toByteArray().decodeToString()
                assertContains(json, "\"date\":\"$date\"")
                assertContains(json, "\"name\":\"Museum\"")
                assertContains(json, "\"startTime\":\"09:00\"")
                saved = true
                respond(activity(), HttpStatusCode.Created, headers)
            } else {
                gets++
                respond(page(if (saved) activity() else ""), headers = headers)
            }
        })
        try {
            val store = ActivitiesState(api, "trip-1", date)
            store.refresh()
            assertTrue(store.create(" Museum ", " 09:00 ", " "))
            assertEquals("a", store.state.value.items.single().id)
            assertEquals(2, gets)
            assertEquals("Activity saved.", store.state.value.message)
            assertFalse(store.state.value.isSaving)
        } finally { api.close() }
    }

    @Test
    fun validationFailureCanBeCorrectedAndMissingTripsAreDistinct() = runTest {
        var posts = 0
        val api = TripsApi("http://localhost:8080", MockEngine { request ->
            if (request.method == HttpMethod.Get) respond(page(), headers = headers)
            else {
                posts++
                respond("{}", if (posts == 1) HttpStatusCode.BadRequest else HttpStatusCode.NotFound)
            }
        })
        try {
            val store = ActivitiesState(api, "trip-1", date)
            store.refresh()
            assertFalse(store.create("", "09:00", ""))
            assertEquals(0, posts)
            assertFalse(store.create("Museum", "09:00", ""))
            assertFalse(store.state.value.needsSaveReview)
            assertTrue(store.state.value.saveError != null)
            assertFalse(store.create("Museum", "09:00", ""))
            assertTrue(store.state.value.notFound)
        } finally { api.close() }
    }

    @Test
    fun ambiguousSaveIsNeverAutomaticallyRepeated() = runTest {
        var posts = 0
        val api = TripsApi("http://localhost:8080", MockEngine { request ->
            if (request.method == HttpMethod.Get) respond(page(), headers = headers)
            else { posts++; error("Private host details") }
        })
        try {
            val store = ActivitiesState(api, "trip-1", date)
            store.refresh()
            assertFalse(store.create("Museum", "09:00", ""))
            assertTrue(store.state.value.needsSaveReview)
            assertFalse(store.state.value.saveError!!.contains("Private"))
            assertFalse(store.create("Museum", "09:00", ""))
            assertEquals(1, posts)
            store.refresh()
            assertFalse(store.state.value.needsSaveReview)
        } finally { api.close() }
    }

    @Test
    fun concurrentSaveRefreshAndLoadMoreCannotDuplicateARequest() = runTest {
        val entered = CompletableDeferred<Unit>()
        val finish = CompletableDeferred<Unit>()
        var posts = 0
        var gets = 0
        val api = TripsApi("http://localhost:8080", MockEngine { request ->
            if (request.method == HttpMethod.Get) { gets++; respond(page(), headers = headers) }
            else {
                posts++; entered.complete(Unit); finish.await()
                respond(activity(), HttpStatusCode.Created, headers)
            }
        })
        try {
            val store = ActivitiesState(api, "trip-1", date)
            store.refresh()
            val save = async { store.create("Museum", "09:00", "") }
            entered.await()
            assertFalse(store.create("Museum", "09:00", ""))
            store.refresh(); store.loadMore()
            assertEquals(1, posts)
            assertEquals(1, gets)
            finish.complete(Unit)
            assertTrue(save.await())
        } finally { api.close() }
    }

    @Test
    fun dayScopedStoresCancelObsoleteLoadsWithoutReplacingTheNewDay() = runTest {
        val entered = CompletableDeferred<Unit>()
        val cancelled = CompletableDeferred<Unit>()
        val nextDate = "2027-05-15"
        val api = TripsApi("http://localhost:8080", MockEngine { request ->
            if (request.url.parameters["date"] == date) {
                entered.complete(Unit)
                try { awaitCancellation() } finally { cancelled.complete(Unit) }
            }
            respond(page(activity("next", nextDate)), headers = headers)
        })
        try {
            val old = ActivitiesState(api, "trip-1", date)
            val current = ActivitiesState(api, "trip-1", nextDate)
            val pending = async { old.refresh() }
            entered.await()
            current.refresh()
            pending.cancelAndJoin(); cancelled.await()
            assertTrue(pending.isCancelled)
            assertFalse(old.state.value.isLoading)
            assertEquals(nextDate, current.state.value.items.single().date)
            assertEquals(null, current.state.value.error)
        } finally { api.close() }
    }

    @Test
    fun missingTripLoadAndMalformedDayResponseCannotLookLikeAnEmptyDay() = runTest {
        var missing = true
        val api = TripsApi("http://localhost:8080", MockEngine {
            if (missing) respond("{}", HttpStatusCode.NotFound)
            else respond(page(activity("wrong", "2027-05-15")), headers = headers)
        })
        try {
            val store = ActivitiesState(api, "trip-1", date)
            store.refresh()
            assertTrue(store.state.value.notFound)
            assertFalse(store.state.value.hasLoaded)
            missing = false
            val other = ActivitiesState(api, "trip-1", date)
            other.refresh()
            assertTrue(other.state.value.error != null)
            assertFalse(other.state.value.hasLoaded)
        } finally { api.close() }
    }

    @Test
    fun cancelledSaveRequiresReviewBeforeAnotherSubmission() = runTest {
        val entered = CompletableDeferred<Unit>()
        val api = TripsApi("http://localhost:8080", MockEngine { request ->
            if (request.method == HttpMethod.Get) respond(page(), headers = headers)
            else { entered.complete(Unit); awaitCancellation() }
        })
        try {
            val store = ActivitiesState(api, "trip-1", date)
            store.refresh()
            val pending = async { store.create("Museum", "09:00", "") }
            entered.await()
            pending.cancelAndJoin()
            assertTrue(pending.isCancelled)
            assertFalse(store.state.value.isSaving)
            assertTrue(store.state.value.needsSaveReview)
            assertFalse(store.create("Museum", "09:00", ""))
            store.refresh()
            assertFalse(store.state.value.needsSaveReview)
        } finally { api.close() }
    }

    @Test
    fun confirmedSaveIsNotReportedAsFailedWhenTheFollowingRefreshFails() = runTest {
        var saved = false
        var posts = 0
        val api = TripsApi("http://localhost:8080", MockEngine { request ->
            if (request.method == HttpMethod.Post) {
                saved = true; posts++
                respond(activity(), HttpStatusCode.Created, headers)
            } else if (saved) respond("{}", HttpStatusCode.ServiceUnavailable)
            else respond(page(), headers = headers)
        })
        try {
            val store = ActivitiesState(api, "trip-1", date)
            store.refresh()
            assertTrue(store.create("Museum", "09:00", ""))
            assertEquals(1, posts)
            assertEquals("Activity saved.", store.state.value.message)
            assertTrue(store.state.value.error != null)
            assertEquals(null, store.state.value.saveError)
            assertFalse(store.state.value.needsSaveReview)
        } finally { api.close() }
    }
}
