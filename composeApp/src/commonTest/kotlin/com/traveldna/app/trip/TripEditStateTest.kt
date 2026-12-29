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
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class TripEditStateTest {
    private val headers = headersOf(HttpHeaders.ContentType, "application/json")
    private val original = """{"id":"trip-1","name":"Rome weekend","startDate":"2027-05-14","endDate":"2027-05-16"}"""
    private val changed = """{"id":"trip-1","name":"Longer Rome trip","startDate":"2027-05-13","endDate":"2027-05-19"}"""

    @Test
    fun updatesUsingPutAndRebuildsDaysFromSavedResponse() = runTest {
        var puts = 0
        val api = TripsApi("http://localhost:8080/", MockEngine { request ->
            assertEquals("/api/trips/trip-1", request.url.encodedPath)
            if (request.method == HttpMethod.Put) {
                puts++
                val json = request.body.toByteArray().decodeToString()
                assertContains(json, "\"name\":\"Longer Rome trip\"")
                assertContains(json, "\"startDate\":\"2027-05-13\"")
                assertContains(json, "\"endDate\":\"2027-05-19\"")
                respond(changed, headers = headers)
            } else respond(original, headers = headers)
        })
        try {
            val store = TripDetailsState(api, "trip-1")
            assertNull(store.update("Trip", "2027-05-14", "2027-05-16"))
            store.load()
            assertNull(store.update(" ", "2027-05-14", "2027-05-16"))
            assertNull(store.update("Trip", "2027-05-16", "2027-05-14"))
            assertNotNull(store.update(" Longer Rome trip ", "2027-05-13", "2027-05-19"))
            val ready = assertIs<TripDetailsUiState.Ready>(store.state.value)
            assertEquals("Longer Rome trip", ready.trip.name)
            assertEquals(7, ready.days.count)
            assertEquals("2027-05-15", ready.days.selectionOrFirst("2027-05-15").toString())
            assertEquals("2027-05-13", ready.days.selectionOrFirst("2027-05-20").toString())
            assertEquals(1, puts)
            assertFalse(store.editState.value.isSaving)
        } finally { api.close() }
    }

    @Test
    fun shorteningSelectsFirstDayWhenPreviousSelectionIsOutsideRange() = runTest {
        val shortened = original.replace("2027-05-14", "2027-05-15").replace("2027-05-16", "2027-05-15")
        val api = TripsApi("http://localhost", MockEngine { request ->
            respond(if (request.method == HttpMethod.Put) shortened else original, headers = headers)
        })
        try {
            val store = TripDetailsState(api, "trip-1")
            store.load()
            assertNotNull(store.update("Rome weekend", "2027-05-15", "2027-05-15"))
            val ready = assertIs<TripDetailsUiState.Ready>(store.state.value)
            assertEquals(1, ready.days.count)
            assertEquals("2027-05-15", ready.days.selectionOrFirst("2027-05-16").toString())
        } finally { api.close() }
    }

    @Test
    fun conflictAndValidationErrorsPreserveTripAndAllowCorrection() = runTest {
        for (status in listOf(HttpStatusCode.Conflict, HttpStatusCode.BadRequest)) {
            var writes = 0
            val api = TripsApi("http://localhost", MockEngine { request ->
                if (request.method == HttpMethod.Get) respond(original, headers = headers)
                else if (++writes == 1) respond("Private SQL details", status)
                else respond(changed, headers = headers)
            })
            try {
                val store = TripDetailsState(api, "trip-1")
                store.load()
                assertNull(store.update("Trip", "2027-05-15", "2027-05-15"))
                assertEquals("Rome weekend", assertIs<TripDetailsUiState.Ready>(store.state.value).trip.name)
                assertFalse(store.editState.value.needsReview)
                val error = assertNotNull(store.editState.value.error)
                assertFalse(error.contains("SQL"))
                if (status == HttpStatusCode.Conflict) assertContains(error, "activities")
                assertNotNull(store.update("Longer Rome trip", "2027-05-13", "2027-05-19"))
                assertNull(store.editState.value.error)
            } finally { api.close() }
        }
    }

    @Test
    fun missingTripDuringUpdateIsDistinct() = runTest {
        val api = TripsApi("http://localhost", MockEngine { request ->
            if (request.method == HttpMethod.Get) respond(original, headers = headers)
            else respond("{}", HttpStatusCode.NotFound)
        })
        try {
            val store = TripDetailsState(api, "trip-1")
            store.load()
            assertNull(store.update("Trip", "2027-05-14", "2027-05-16"))
            assertIs<TripDetailsUiState.NotFound>(store.state.value)
            assertFalse(store.editState.value.isSaving)
        } finally { api.close() }
    }

    @Test
    fun uncertainUpdateRequiresSuccessfulRefreshWithoutAutomaticResubmission() = runTest {
        var puts = 0
        var failRefresh = false
        val api = TripsApi("http://localhost", MockEngine { request ->
            if (request.method == HttpMethod.Put) { puts++; error("Private host information") }
            if (failRefresh) respond("{}", HttpStatusCode.ServiceUnavailable)
            else respond(if (puts > 0) changed else original, headers = headers)
        })
        try {
            val store = TripDetailsState(api, "trip-1")
            store.load()
            assertNull(store.update("Trip", "2027-05-14", "2027-05-16"))
            assertTrue(store.editState.value.needsReview)
            assertFalse(store.editState.value.error!!.contains("Private"))
            assertNull(store.update("Trip", "2027-05-14", "2027-05-16"))
            assertEquals(1, puts)
            failRefresh = true
            assertNull(store.refreshForReview())
            assertTrue(store.editState.value.needsReview)
            assertIs<TripDetailsUiState.Ready>(store.state.value)
            failRefresh = false
            assertNotNull(store.refreshForReview())
            assertFalse(store.editState.value.needsReview)
            assertEquals("Longer Rome trip", assertIs<TripDetailsUiState.Ready>(store.state.value).trip.name)
            assertEquals(1, puts)
        } finally { api.close() }
    }

    @Test
    fun savingBlocksDuplicateUpdatesAndLoadsAndCancellationRequiresReview() = runTest {
        val entered = CompletableDeferred<Unit>()
        var puts = 0
        var gets = 0
        val api = TripsApi("http://localhost", MockEngine { request ->
            if (request.method == HttpMethod.Put) { puts++; entered.complete(Unit); awaitCancellation() }
            gets++
            respond(original, headers = headers)
        })
        try {
            val store = TripDetailsState(api, "trip-1")
            store.load()
            val pending = async { store.update("Trip", "2027-05-14", "2027-05-16") }
            entered.await()
            assertTrue(store.editState.value.isSaving)
            assertNull(store.update("Trip", "2027-05-14", "2027-05-16"))
            assertNull(store.refreshForReview())
            store.load()
            assertEquals(1, puts)
            assertEquals(1, gets)
            pending.cancelAndJoin()
            assertFalse(store.editState.value.isSaving)
            assertTrue(store.editState.value.needsReview)
            assertIs<TripDetailsUiState.Ready>(store.state.value)
            assertNotNull(store.refreshForReview())
            assertFalse(store.editState.value.needsReview)
        } finally { api.close() }
    }

    @Test
    fun rejectsInvalidSavedResponseWithoutReplacingGoodTrip() = runTest {
        val api = TripsApi("http://localhost", MockEngine { request ->
            respond(if (request.method == HttpMethod.Put) changed.replace("2027-05-19", "2027-05-12") else original, headers = headers)
        })
        try {
            val store = TripDetailsState(api, "trip-1")
            store.load()
            assertNull(store.update("Trip", "2027-05-13", "2027-05-19"))
            assertEquals("Rome weekend", assertIs<TripDetailsUiState.Ready>(store.state.value).trip.name)
            assertTrue(store.editState.value.needsReview)
        } finally { api.close() }
    }

    @Test
    fun updatesCachedTripListAndItsOrderWithoutAnotherRequest() = runTest {
        var gets = 0
        val other = """{"id":"trip-2","name":"Earlier","startDate":"2027-05-13","endDate":"2027-05-13"}"""
        val api = TripsApi("http://localhost", MockEngine { gets++; respond(tripPageJson("[$other,$original]"), headers = headers) })
        try {
            val store = TripsState(api)
            store.refresh()
            store.applyUpdatedTrip(Trip("trip-1", "Updated", "2027-05-12", "2027-05-19"))
            assertEquals(listOf("trip-1", "trip-2"), store.state.value.trips.map { it.id })
            assertEquals("Updated", store.state.value.trips.first().name)
            assertEquals(1, gets)
        } finally { api.close() }
    }
}
