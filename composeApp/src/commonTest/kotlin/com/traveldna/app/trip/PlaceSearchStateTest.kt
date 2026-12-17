package com.traveldna.app.trip

import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.toByteArray
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.encodeToString
import kotlinx.serialization.decodeFromString
import kotlin.test.*

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class PlaceSearchStateTest {
    private val headers = headersOf(HttpHeaders.ContentType, "application/json")
    private val location = ActivityLocation("place-1", "Colosseum", "Piazza del Colosseo, Rome", 41.89021, 12.49223)
    private fun results(name: String = "Colosseum") = Json.encodeToString(listOf(location.copy(name = name)))

    @Test
    fun waitsForMinimumLengthAndDebouncesTyping() = runTest {
        val queries = mutableListOf<String?>()
        val api = TripsApi("http://localhost:8080/", MockEngine { request ->
            assertEquals("/api/places/search", request.url.encodedPath)
            queries += request.url.parameters["query"]
            respond(results(), headers = headers)
        })
        try {
            val store = PlaceSearchState(api, backgroundScope)
            store.search("C")
            advanceTimeBy(600); runCurrent()
            assertTrue(queries.isEmpty())
            store.search("Col")
            advanceTimeBy(250); runCurrent()
            store.search(" Colosseum, Rome ")
            advanceTimeBy(499); runCurrent()
            assertTrue(queries.isEmpty())
            advanceTimeBy(1); runCurrent()
            store.state.first { it.hasSearched }
            assertEquals(listOf<String?>("Colosseum, Rome"), queries)
            assertEquals(location, store.state.value.items.single())
            store.clear()
            assertTrue(store.state.value.items.isEmpty())
            assertFalse(store.state.value.isLoading)
        } finally { api.close() }
    }

    @Test
    fun ordinarySearchStartsAtTwoCharactersWithoutDeviceCoordinates() = runTest {
        val api = TripsApi("http://localhost", MockEngine { request ->
            assertEquals("Co", request.url.parameters["query"])
            assertNull(request.url.parameters["latitude"])
            assertNull(request.url.parameters["longitude"])
            respond(results(), headers = headers)
        })
        try {
            val store = PlaceSearchState(api, backgroundScope)
            store.search("Co")
            advanceTimeBy(500); runCurrent()
            store.state.first { it.hasSearched }
            assertEquals(location, store.state.value.items.single())
        } finally { api.close() }
    }

    @Test
    fun clearingOrSelectingCancelsPendingSearch() = runTest {
        var calls = 0
        val api = TripsApi("http://localhost", MockEngine { calls++; respond(results(), headers = headers) })
        try {
            val store = PlaceSearchState(api, backgroundScope)
            store.search("Colosseum")
            advanceTimeBy(250); runCurrent()
            store.clear()
            advanceTimeBy(1000); runCurrent()
            assertEquals(0, calls)
            assertTrue(store.state.value.items.isEmpty())
            store.search("x".repeat(201))
            advanceTimeBy(600); runCurrent()
            assertEquals(0, calls)
            assertNotNull(store.state.value.error)
        } finally { api.close() }
    }

    @Test
    fun olderResponseCannotReplaceNewerResults() = runTest {
        val entered = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val api = TripsApi("http://localhost", MockEngine { request ->
            if (request.url.parameters["query"] == "Old") {
                withContext(NonCancellable) { entered.complete(Unit); release.await(); respond(results("Old place"), headers = headers) }
            } else respond(results("New place"), headers = headers)
        })
        try {
            val store = PlaceSearchState(api, backgroundScope)
            store.search("Old")
            advanceTimeBy(500); runCurrent()
            entered.await()
            store.search("New")
            advanceTimeBy(500); runCurrent()
            store.state.first { it.hasSearched && it.query == "New" }
            release.complete(Unit); runCurrent()
            assertEquals("New place", store.state.value.items.single().name)
            assertEquals("New", store.state.value.query)
        } finally { release.complete(Unit); api.close() }
    }

    @Test
    fun quotaMissingConfigurationAndNetworkFailuresAreActionableAndSanitized() = runTest {
        for (status in listOf(HttpStatusCode.TooManyRequests, HttpStatusCode.ServiceUnavailable, HttpStatusCode.GatewayTimeout)) {
            val api = TripsApi("http://localhost", MockEngine { respond("Private API key", status) })
            try {
                val store = PlaceSearchState(api, backgroundScope)
                store.search("Rome")
                advanceTimeBy(500); runCurrent()
                store.state.first { it.error != null }
                assertFalse(store.state.value.isLoading)
                assertTrue(store.state.value.items.isEmpty())
                assertFalse(store.state.value.error!!.contains("API key"))
                if (status == HttpStatusCode.ServiceUnavailable) assertContains(store.state.value.error!!, "without a location")
            } finally { api.close() }
        }
        val api = TripsApi("http://localhost", MockEngine { error("Private host") })
        try {
            val store = PlaceSearchState(api, backgroundScope)
            store.search("Rome")
            advanceTimeBy(500); runCurrent()
            store.state.first { it.error != null }
            assertFalse(store.state.value.error!!.contains("Private"))
        } finally { api.close() }
    }

    @Test
    fun rejectsInvalidOrUnboundedSuggestionsAndCanRetry() = runTest {
        var invalid = true
        val api = TripsApi("http://localhost", MockEngine {
            respond(if (invalid) Json.encodeToString(List(6) { location }) else results(), headers = headers)
        })
        try {
            val store = PlaceSearchState(api, backgroundScope)
            store.search("Rome")
            advanceTimeBy(500); runCurrent()
            store.state.first { it.error != null }
            assertNotNull(store.state.value.error)
            assertTrue(store.state.value.items.isEmpty())
            invalid = false
            store.search("Rome")
            advanceTimeBy(500); runCurrent()
            store.state.first { it.hasSearched }
            assertEquals(location, store.state.value.items.single())
        } finally { api.close() }
    }

    @Test
    fun validatesCoordinatesAndPreservesExplicitRemovalInSavedJson() {
        assertTrue(validActivityLocation(null))
        assertTrue(validActivityLocation(location))
        assertFalse(validActivityLocation(location.copy(latitude = Double.NaN)))
        assertFalse(validActivityLocation(location.copy(longitude = 181.0)))
        assertFalse(validActivityLocation(location.copy(placeId = "")))
        assertFalse(validActivityLocation(location.copy(address = "x".repeat(501))))
        assertEquals(location, Json.decodeFromString<ActivityLocation>(Json.encodeToString(location)))
        assertNull(Json.decodeFromString<ActivityLocation?>(Json.encodeToString<ActivityLocation?>(null)))
    }

    @Test
    fun createsMovesReviewsAndRemovesLocationUsingActivityContract() = runTest {
        val source = "2027-05-14"
        val target = "2027-05-16"
        var stored: TripActivity? = null
        val writes = mutableListOf<CreateActivityRequest>()
        val api = TripsApi("http://localhost", MockEngine { request ->
            if (request.method == HttpMethod.Post || request.method == HttpMethod.Put) {
                val body = Json.decodeFromString<CreateActivityRequest>(request.body.toByteArray().decodeToString())
                writes += body
                stored = TripActivity("a", body.date, body.name, body.startTime, body.notes, body.location)
                respond(Json.encodeToString(stored), if (request.method == HttpMethod.Post) HttpStatusCode.Created else HttpStatusCode.OK, headers)
            } else if (request.url.encodedPath.endsWith("/a")) respond(Json.encodeToString(stored!!), headers = headers)
            else {
                val items = listOfNotNull(stored).filter { it.date == request.url.parameters["date"] }
                respond(Json.encodeToString(ActivityPage(items, 0, 50, false)), headers = headers)
            }
        })
        try {
            val store = ActivitiesState(api, "trip-1", source)
            store.refresh()
            assertTrue(store.create("Visit", "09:00", "Tickets", location))
            assertEquals(location, store.state.value.items.single().location)
            assertTrue(store.update("a", "Visit", "09:00", "Tickets", target, location))
            assertEquals(location, writes.last().location)
            val moved = ActivitiesState(api, "trip-1", target)
            moved.refresh()
            assertEquals(location, moved.state.value.items.single().location)
            assertEquals(location, moved.reviewActivity("a")?.location)
            assertTrue(moved.update("a", "Visit", "09:00", "Tickets", target, null))
            assertNull(stored!!.location)
        } finally { api.close() }
    }
}
