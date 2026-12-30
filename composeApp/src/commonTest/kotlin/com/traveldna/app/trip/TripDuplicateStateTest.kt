package com.traveldna.app.trip

import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.toByteArray
import io.ktor.http.*
import kotlinx.coroutines.*
import kotlinx.coroutines.test.runTest
import kotlin.test.*

class TripDuplicateStateTest {
    private val headers = headersOf(HttpHeaders.ContentType, "application/json")
    private val original = """{"id":"original","name":"Rome weekend","startDate":"2027-05-14","endDate":"2027-05-16"}"""
    private val copied = """{"id":"copy","name":"Another adventure","startDate":"2028-02-28","endDate":"2028-03-01"}"""

    @Test
    fun duplicatePreviewPreservesInclusiveDurationAcrossLeapDaysAndRejectsOverflow() {
        val trip = Trip("a", "A", "2027-05-14", "2027-05-16")
        assertEquals("2028-03-01", duplicateTripEndDate(trip, "2028-02-28"))
        assertEquals("2028-01-02", duplicateTripEndDate(trip, "2027-12-31"))
        assertEquals("2028-02-29", duplicateTripEndDate(trip.copy(endDate = trip.startDate), "2028-02-29"))
        assertNull(duplicateTripEndDate(trip, "9999-12-31"))
        assertNull(duplicateTripEndDate(trip, "0000-01-01"))
        assertNull(duplicateTripEndDate(trip, "not-a-date"))
    }

    @Test
    fun duplicatesUsingPostAndReturnsNewTripWithoutReplacingOriginalStateOrRetrying() = runTest {
        var writes = 0
        val api = TripsApi("https://api.example.com", MockEngine { request ->
            if (request.method == HttpMethod.Post) {
                writes++
                assertEquals("/api/trips/original/duplicate", request.url.encodedPath)
                val json = request.body.toByteArray().decodeToString()
                assertContains(json, "\"name\":\"Another adventure\"")
                assertContains(json, "\"startDate\":\"2028-02-28\"")
                assertFalse(json.contains("endDate"))
                respond(copied, HttpStatusCode.Created, headers)
            } else respond(original, headers = headers)
        })
        try {
            val store = TripDetailsState(api, "original")
            assertNull(store.duplicate("Another adventure", "2028-02-28"))
            store.load()
            assertNull(store.duplicate(" ", "2028-02-28"))
            assertNull(store.duplicate("Copy", "9999-12-31"))
            val result = assertNotNull(store.duplicate(" Another adventure ", "2028-02-28"))
            assertEquals("copy", result.id)
            assertEquals(result, store.duplicateState.value.copy)
            assertEquals("original", assertIs<TripDetailsUiState.Ready>(store.state.value).trip.id)
            assertNull(store.duplicate("Another adventure", "2028-02-28"))
            assertEquals(1, writes)
            assertFalse(store.duplicateState.value.isSaving)
        } finally { api.close() }
    }

    @Test
    fun validationFailureAllowsCorrectionAndMissingSourceIsShownAsNotFound() = runTest {
        var status = HttpStatusCode.BadRequest
        val api = TripsApi("https://api.example.com", MockEngine { request ->
            if (request.method == HttpMethod.Post) respond("{}", status, headers)
            else respond(original, headers = headers)
        })
        try {
            val store = TripDetailsState(api, "original")
            store.load()
            assertNull(store.duplicate("Copy", "2028-02-28"))
            assertFalse(store.duplicateState.value.needsReview)
            assertNotNull(store.duplicateState.value.error)
            status = HttpStatusCode.NotFound
            assertNull(store.duplicate("Copy", "2028-02-28"))
            assertEquals(TripDetailsUiState.NotFound, store.state.value)
        } finally { api.close() }
    }

    @Test
    fun unknownFailureBlocksRepeatedWritesUntilTheUserChecksTheList() = runTest {
        var writes = 0
        val api = TripsApi("https://api.example.com", MockEngine { request ->
            if (request.method == HttpMethod.Post) { writes++; respond("", HttpStatusCode.InternalServerError) }
            else respond(original, headers = headers)
        })
        try {
            val store = TripDetailsState(api, "original")
            store.load()
            assertNull(store.duplicate("Copy", "2028-02-28"))
            assertTrue(store.duplicateState.value.needsReview)
            assertNull(store.duplicate("Copy", "2028-02-28"))
            assertEquals(1, writes)
        } finally { api.close() }
    }

    @Test
    fun duplicateSerializesAgainstOtherWritesAndCancellationRequiresReview() = runTest {
        val started = CompletableDeferred<Unit>()
        var writes = 0
        val api = TripsApi("https://api.example.com", MockEngine { request ->
            if (request.method != HttpMethod.Get) { writes++; started.complete(Unit); awaitCancellation() }
            else respond(original, headers = headers)
        })
        try {
            val store = TripDetailsState(api, "original")
            store.load()
            val pending = async { store.duplicate("Copy", "2028-02-28") }
            started.await()
            assertNull(store.duplicate("Copy again", "2028-02-28"))
            assertNull(store.update("Changed", "2027-05-14", "2027-05-16"))
            assertFalse(store.delete())
            assertEquals(1, writes)
            pending.cancelAndJoin()
            assertTrue(store.duplicateState.value.needsReview)
            assertFalse(store.duplicateState.value.isSaving)
        } finally { api.close() }
    }

    @Test
    fun malformedSuccessfulResponseCannotOpenTheOriginalOrTriggerAnotherCopy() = runTest {
        val api = TripsApi("https://api.example.com", MockEngine { request ->
            respond(original, if (request.method == HttpMethod.Post) HttpStatusCode.Created else HttpStatusCode.OK, headers)
        })
        try {
            val store = TripDetailsState(api, "original")
            store.load()
            assertNull(store.duplicate("Copy", "2028-02-28"))
            assertTrue(store.duplicateState.value.needsReview)
            assertNull(store.duplicateState.value.copy)
        } finally { api.close() }
    }
}
