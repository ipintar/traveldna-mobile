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
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ActivityMoveStateTest {
    private val source = "2027-05-14"
    private val target = "2027-05-16"
    private val headers = headersOf(HttpHeaders.ContentType, "application/json")
    private fun activity(day: String = source, id: String = "a", time: String = "09:00") =
        """{"id":"$id","date":"$day","name":"Museum","startTime":"$time","notes":"Tickets booked"}"""
    private fun page(items: String, more: Boolean = false) =
        """{"items":[$items],"page":0,"size":50,"hasNext":$more}"""

    @Test
    fun movesSameIdWithChosenDateAndLoadsDestinationInsteadOfReloadingSource() = runTest {
        var moved = false
        val gets = mutableListOf<String?>()
        val api = TripsApi("http://localhost", MockEngine { request ->
            if (request.method == HttpMethod.Put) {
                assertEquals("/api/trips/trip-1/activities/a", request.url.encodedPath)
                val json = request.body.toByteArray().decodeToString()
                assertContains(json, "\"date\":\"$target\"")
                assertContains(json, "\"name\":\"Museum\"")
                assertContains(json, "\"startTime\":\"09:00\"")
                assertContains(json, "\"notes\":\"Tickets booked\"")
                moved = true
                respond(activity(target), headers = headers)
            } else {
                val day = request.url.parameters["date"]
                gets += day
                respond(page(if (day == target) "${activity(target)},${activity(target, "b", "13:00")}" else if (moved) "" else activity(),
                    more = day == source && !moved), headers = headers)
            }
        })
        try {
            val originalDay = ActivitiesState(api, "trip-1", source)
            originalDay.refresh()
            assertTrue(originalDay.update("a", "Museum", "09:00", "Tickets booked", target))
            assertTrue(originalDay.state.value.items.isEmpty())
            assertFalse(originalDay.state.value.hasLoaded)
            assertFalse(originalDay.state.value.hasNext)
            assertEquals("Activity moved.", originalDay.state.value.message)
            assertEquals(listOf<String?>(source), gets)
            val destination = ActivitiesState(api, "trip-1", target)
            destination.refresh()
            assertEquals(listOf("a", "b"), destination.state.value.items.map { it.id })
            assertTrue(destination.state.value.items.all { it.date == target })
            assertEquals(listOf<String?>(source, target), gets)
            originalDay.refresh()
            assertTrue(originalDay.state.value.items.isEmpty())
        } finally { api.close() }
    }

    @Test
    fun invalidDestinationDoesNotWriteAndRejectedDayPreservesOriginalRows() = runTest {
        var puts = 0
        val api = TripsApi("http://localhost", MockEngine { request ->
            if (request.method == HttpMethod.Put) { puts++; respond("{}", HttpStatusCode.BadRequest) }
            else respond(page(activity()), headers = headers)
        })
        try {
            val store = ActivitiesState(api, "trip-1", source)
            store.refresh()
            for (day in listOf("invalid", "2027-02-29", "")) assertFalse(store.update("a", "Museum", "09:00", "Tickets booked", day))
            assertEquals(0, puts)
            assertFalse(store.update("a", "Museum", "09:00", "Tickets booked", "2027-05-17"))
            assertEquals(source, store.state.value.items.single().date)
            assertFalse(store.state.value.needsSaveReview)
            assertEquals(1, puts)
        } finally { api.close() }
    }

    @Test
    fun uncertainMoveRequiresSingleActivityReviewEvenAfterSourceRefresh() = runTest {
        var puts = 0
        var reviews = 0
        val api = TripsApi("http://localhost", MockEngine { request ->
            when {
                request.method == HttpMethod.Put -> { puts++; error("Private host") }
                request.url.encodedPath.endsWith("/a") -> { reviews++; respond(activity(target), headers = headers) }
                else -> respond(page(if (puts == 0) activity() else ""), headers = headers)
            }
        })
        try {
            val store = ActivitiesState(api, "trip-1", source)
            store.refresh()
            assertFalse(store.update("a", "Museum", "09:00", "Tickets booked", target))
            assertTrue(store.state.value.needsSaveReview)
            store.refresh()
            assertTrue(store.state.value.needsSaveReview)
            assertFalse(store.update("a", "Museum", "09:00", "Tickets booked", target))
            assertNull(store.reviewActivity("wrong-id"))
            val saved = assertNotNull(store.reviewActivity("a"))
            assertEquals(target, saved.date)
            assertEquals("Tickets booked", saved.notes)
            assertFalse(store.state.value.needsSaveReview)
            assertEquals(saved, store.state.value.reviewedActivity)
            assertEquals(1, puts)
            assertEquals(1, reviews)
        } finally { api.close() }
    }

    @Test
    fun failedReviewKeepsRetryBlockedAndDoesNotLeakServerDetails() = runTest {
        val api = TripsApi("http://localhost", MockEngine { request ->
            when {
                request.method == HttpMethod.Put -> respond("Private SQL", HttpStatusCode.ServiceUnavailable)
                request.url.encodedPath.endsWith("/a") -> respond("Private SQL", HttpStatusCode.InternalServerError)
                else -> respond(page(activity()), headers = headers)
            }
        })
        try {
            val store = ActivitiesState(api, "trip-1", source)
            store.refresh()
            store.update("a", "Museum", "09:00", "Tickets booked", target)
            assertNull(store.reviewActivity("a"))
            assertTrue(store.state.value.needsSaveReview)
            assertFalse(store.state.value.saveError!!.contains("SQL"))
            assertFalse(store.update("a", "Museum", "09:00", "Tickets booked", target))
        } finally { api.close() }
    }

    @Test
    fun missingActivityIsReportedWithoutMarkingTripMissingAndNewFormsCanClearReview() = runTest {
        val api = TripsApi("http://localhost", MockEngine { request ->
            if (request.url.encodedPath.endsWith("/a")) respond("{}", HttpStatusCode.NotFound)
            else respond(page(""), headers = headers)
        })
        try {
            val store = ActivitiesState(api, "trip-1", source)
            store.refresh()
            assertNull(store.reviewActivity("a"))
            assertTrue(store.state.value.reviewedActivityMissing)
            assertFalse(store.state.value.notFound)
            store.clearReview()
            assertFalse(store.state.value.reviewedActivityMissing)
            assertNull(store.state.value.saveError)
        } finally { api.close() }
    }

    @Test
    fun restoredPendingMoveCanBeReviewedByIdWithoutScanningPages() = runTest {
        var gets = 0
        val api = TripsApi("http://localhost", MockEngine { request ->
            gets++
            assertEquals(HttpMethod.Get, request.method)
            assertEquals("/api/trips/trip-1/activities/a", request.url.encodedPath)
            assertTrue(request.url.parameters.isEmpty())
            respond(activity(target), headers = headers)
        })
        try {
            val store = ActivitiesState(api, "trip-1", source)
            assertEquals(target, store.reviewActivity("a")?.date)
            assertEquals(1, gets)
        } finally { api.close() }
    }

    @Test
    fun cancellationKeepsMoveUncertainAndBlocksConcurrentWritesUntilReview() = runTest {
        val entered = CompletableDeferred<Unit>()
        var puts = 0
        val api = TripsApi("http://localhost", MockEngine { request ->
            when {
                request.method == HttpMethod.Put -> { puts++; entered.complete(Unit); awaitCancellation() }
                request.url.encodedPath.endsWith("/a") -> respond(activity(target), headers = headers)
                else -> respond(page(activity()), headers = headers)
            }
        })
        try {
            val store = ActivitiesState(api, "trip-1", source)
            store.refresh()
            val pending = async { store.update("a", "Museum", "09:00", "Tickets booked", target) }
            entered.await()
            assertFalse(store.update("a", "Museum", "09:00", "Tickets booked", target))
            assertFalse(store.delete("a"))
            assertNull(store.reviewActivity("a"))
            pending.cancelAndJoin()
            assertTrue(store.state.value.needsSaveReview)
            assertFalse(store.state.value.isSaving)
            assertEquals(target, store.reviewActivity("a")?.date)
            assertFalse(store.state.value.needsSaveReview)
            assertEquals(1, puts)
        } finally { api.close() }
    }
}
