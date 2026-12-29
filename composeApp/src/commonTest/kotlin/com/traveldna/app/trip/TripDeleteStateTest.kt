package com.traveldna.app.trip

import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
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
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class TripDeleteStateTest {
    private val headers = headersOf(HttpHeaders.ContentType, "application/json")
    private val trip = """{"id":"trip-1","name":"Rome weekend","startDate":"2027-05-14","endDate":"2027-05-16"}"""

    @Test
    fun deletesOnlySelectedTripAndTreatsAlreadyMissingAsCompleted() = runTest {
        for (status in listOf(HttpStatusCode.NoContent, HttpStatusCode.NotFound)) {
            var deletes = 0
            val api = TripsApi("http://localhost:8080/", MockEngine { request ->
                assertEquals("/api/trips/trip-1", request.url.encodedPath)
                if (request.method == HttpMethod.Delete) { deletes++; respond("", status) }
                else respond(trip, headers = headers)
            })
            try {
                val store = TripDetailsState(api, "trip-1")
                assertFalse(store.delete())
                store.load()
                assertTrue(store.delete())
                assertIs<TripDetailsUiState.NotFound>(store.state.value)
                assertTrue(store.deleteState.value.isGone)
                assertFalse(store.deleteState.value.isDeleting)
                assertFalse(store.delete())
                assertTrue(store.checkDeletion())
                assertEquals(1, deletes)
            } finally { api.close() }
        }
    }

    @Test
    fun uncertainDeleteCanBeConfirmedMissingWithoutAnotherDelete() = runTest {
        var deletes = 0
        var gets = 0
        val api = TripsApi("http://localhost", MockEngine { request ->
            if (request.method == HttpMethod.Delete) { deletes++; error("Private host information") }
            gets++
            if (deletes > 0) respond("", HttpStatusCode.NotFound) else respond(trip, headers = headers)
        })
        try {
            val store = TripDetailsState(api, "trip-1")
            store.load()
            assertFalse(store.delete())
            assertTrue(store.deleteState.value.needsReview)
            assertFalse(store.deleteState.value.error!!.contains("Private"))
            assertFalse(store.delete())
            assertNull(store.update("Changed", "2027-05-14", "2027-05-16"))
            assertTrue(store.checkDeletion())
            assertTrue(store.deleteState.value.isGone)
            assertEquals(1, deletes)
            assertEquals(2, gets)
        } finally { api.close() }
    }

    @Test
    fun failedCheckPreservesReviewAndExistingTripRequiresNewConfirmation() = runTest {
        var deletes = 0
        var failCheck = false
        val api = TripsApi("http://localhost", MockEngine { request ->
            if (request.method == HttpMethod.Delete) {
                deletes++
                respond("Private SQL details", if (deletes == 1) HttpStatusCode.ServiceUnavailable else HttpStatusCode.NoContent)
            } else if (failCheck) respond("Private network details", HttpStatusCode.InternalServerError)
            else respond(trip, headers = headers)
        })
        try {
            val store = TripDetailsState(api, "trip-1")
            store.load()
            assertFalse(store.delete())
            failCheck = true
            assertFalse(store.checkDeletion())
            assertTrue(store.deleteState.value.needsReview)
            assertFalse(store.deleteState.value.error!!.contains("Private"))
            assertFalse(store.delete())
            assertEquals(1, deletes)
            failCheck = false
            assertFalse(store.checkDeletion())
            assertFalse(store.deleteState.value.needsReview)
            assertIs<TripDetailsUiState.Ready>(store.state.value)
            assertEquals(1, deletes)
            assertTrue(store.delete())
            assertEquals(2, deletes)
        } finally { api.close() }
    }

    @Test
    fun deletionSerializesOtherTripOperationsAndCancellationRequiresCheck() = runTest {
        val entered = CompletableDeferred<Unit>()
        var deletes = 0
        var gets = 0
        val api = TripsApi("http://localhost", MockEngine { request ->
            if (request.method == HttpMethod.Delete) { deletes++; entered.complete(Unit); awaitCancellation() }
            gets++
            respond(trip, headers = headers)
        })
        try {
            val store = TripDetailsState(api, "trip-1")
            store.load()
            val pending = async { store.delete() }
            entered.await()
            assertTrue(store.deleteState.value.isDeleting)
            assertFalse(store.delete())
            assertFalse(store.checkDeletion())
            assertNull(store.update("Changed", "2027-05-14", "2027-05-16"))
            assertNull(store.refreshForReview())
            store.load()
            assertEquals(1, gets)
            pending.cancelAndJoin()
            assertFalse(store.deleteState.value.isDeleting)
            assertTrue(store.deleteState.value.needsReview)
            assertFalse(store.delete())
            assertEquals(1, deletes)
            assertFalse(store.checkDeletion())
            assertFalse(store.deleteState.value.needsReview)
        } finally { api.close() }
    }

    @Test
    fun cancelledCheckDoesNotEnableAnotherDeletion() = runTest {
        val entered = CompletableDeferred<Unit>()
        var gets = 0
        val api = TripsApi("http://localhost", MockEngine { request ->
            if (request.method == HttpMethod.Delete) respond("{}", HttpStatusCode.ServiceUnavailable)
            else if (++gets == 1) respond(trip, headers = headers)
            else { entered.complete(Unit); awaitCancellation() }
        })
        try {
            val store = TripDetailsState(api, "trip-1")
            store.load()
            store.delete()
            val pending = async { store.checkDeletion() }
            entered.await()
            assertTrue(store.deleteState.value.isChecking)
            pending.cancelAndJoin()
            assertFalse(store.deleteState.value.isChecking)
            assertTrue(store.deleteState.value.needsReview)
            assertFalse(store.delete())
        } finally { api.close() }
    }

    @Test
    fun restoredPendingDeletionCanBeCheckedWithoutSubmittingDelete() = runTest {
        var requests = 0
        val api = TripsApi("http://localhost", MockEngine { request ->
            requests++
            assertEquals(HttpMethod.Get, request.method)
            respond("{}", HttpStatusCode.NotFound)
        })
        try {
            val store = TripDetailsState(api, "trip-1")
            store.load()
            assertTrue(store.checkDeletion())
            assertTrue(store.deleteState.value.isGone)
            assertEquals(2, requests)
        } finally { api.close() }
    }

    @Test
    fun removalUpdatesCacheWithoutLosingOtherTrips() = runTest {
        val other = trip.replace("trip-1", "trip-2")
        val api = TripsApi("http://localhost", MockEngine { respond(tripPageJson("[$trip,$other]"), headers = headers) })
        try {
            val store = TripsState(api)
            store.refresh()
            store.removeTrip("trip-1")
            assertEquals(listOf("trip-2"), store.state.value.trips.map { it.id })
            store.removeTrip("trip-2")
            assertTrue(store.state.value.trips.isEmpty())
        } finally { api.close() }
    }

    @Test
    fun delayedListRefreshCannotRestoreADeletedTrip() = runTest {
        val entered = CompletableDeferred<Unit>()
        val finish = CompletableDeferred<Unit>()
        val api = TripsApi("http://localhost", MockEngine {
            entered.complete(Unit)
            finish.await()
            respond(tripPageJson("[$trip]"), headers = headers)
        })
        try {
            val store = TripsState(api)
            val pending = async { store.refresh() }
            entered.await()
            store.removeTrip("trip-1")
            finish.complete(Unit)
            pending.await()
            assertTrue(store.state.value.hasLoaded)
            assertTrue(store.state.value.trips.isEmpty())
        } finally { api.close() }
    }
}
