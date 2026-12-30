package com.traveldna.app.trip

import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.*
import kotlinx.coroutines.*
import kotlinx.coroutines.test.*
import kotlinx.coroutines.flow.first
import kotlin.test.*

@OptIn(ExperimentalCoroutinesApi::class)
class TripsLiveRefreshTest {
    private val headers = headersOf(HttpHeaders.ContentType, "application/json")
    private fun trip(name: String, role: String = "VIEWER", end: String = "2027-05-16") =
        """{"id":"trip","name":"$name","startDate":"2027-05-14","endDate":"$end","access":"$role"}"""
    private fun page(name: String, role: String = "VIEWER", end: String = "2027-05-16") =
        """{"items":[${trip(name, role, end)}],"page":0,"size":20,"hasNext":false,"totalElements":1,"totalPages":1}"""

    @Test
    fun inboxSignalRefreshesSharedCardNameAndDatesWithoutOpeningTrip() = runTest {
        var renamed = false
        var reads = 0
        val api = TripsApi("https://api.example.com", MockEngine { request ->
            reads++
            assertEquals("/api/trips", request.url.encodedPath)
            assertEquals("SHARED", request.url.parameters["scope"])
            assertEquals("0", request.url.parameters["page"])
            respond(if (renamed) page("New name", end = "2027-05-17") else page("Old name"), headers = headers)
        })
        try {
            val store = TripsState(api, TripScope.SHARED)
            lateinit var inboxChanged: () -> Unit
            val live = TripLiveUpdates(TripEventSource { _, changed -> inboxChanged = changed; changed(); awaitCancellation() })
            val job = backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
                live.run("notifications") { store.refreshLive() }
            }
            advanceTimeBy(301); runCurrent()
            store.state.first { it.hasLoaded && !it.isLoading || it.loadError != null }
            assertNull(store.state.value.loadError)
            assertEquals("Old name", store.state.value.trips.single().name)
            renamed = true
            repeat(20) { inboxChanged() }
            advanceTimeBy(301); runCurrent()
            store.state.first { !it.isLoading && (it.trips.firstOrNull()?.name == "New name" || it.loadError != null) }
            assertNull(store.state.value.loadError)
            assertEquals("New name", store.state.value.trips.single().name)
            assertEquals("2027-05-17", store.state.value.trips.single().endDate)
            assertEquals(2, reads)
            job.cancelAndJoin()
        } finally { api.close() }
    }

    @Test
    fun liveSignalDuringExistingReadWaitsThenFetchesNewData() = runTest {
        val started = CompletableDeferred<Unit>()
        val finish = CompletableDeferred<Unit>()
        var reads = 0
        val api = TripsApi("https://api.example.com", MockEngine {
            reads++
            if (reads == 1) { started.complete(Unit); finish.await(); respond(page("Old name"), headers = headers) }
            else respond(page("New name"), headers = headers)
        })
        try {
            val store = TripsState(api, TripScope.SHARED)
            val initial = async { store.refresh() }
            started.await()
            val live = async { store.refreshLive() }
            runCurrent()
            assertEquals(1, reads)
            finish.complete(Unit)
            initial.await(); live.await()
            assertEquals(2, reads)
            assertEquals("New name", store.state.value.trips.single().name)
            assertFalse(store.state.value.isLoading)
        } finally { api.close() }
    }

    @Test
    fun liveSignalDuringTripCreationWaitsForWriteInsteadOfDroppingRefresh() = runTest {
        val started = CompletableDeferred<Unit>()
        val finish = CompletableDeferred<Unit>()
        var reads = 0
        val api = TripsApi("https://api.example.com", MockEngine { request ->
            if (request.method == HttpMethod.Post) {
                started.complete(Unit); finish.await()
                respond(trip("New name", "OWNER"), HttpStatusCode.Created, headers)
            } else {
                reads++
                respond(page(if (reads == 1) "Old name" else "New name", "OWNER"), headers = headers)
            }
        })
        try {
            val store = TripsState(api)
            store.refresh()
            val saving = async { store.create("New name", "2027-05-14", "2027-05-16") }
            started.await()
            val refresh = async { store.refreshLive() }
            runCurrent()
            assertEquals(1, reads)
            finish.complete(Unit)
            assertTrue(saving.await())
            refresh.await()
            assertEquals(2, reads)
            assertEquals("New name", store.state.value.trips.single().name)
            assertFalse(store.state.value.isSaving)
        } finally { api.close() }
    }
}
