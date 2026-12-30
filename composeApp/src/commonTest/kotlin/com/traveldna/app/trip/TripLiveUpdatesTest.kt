package com.traveldna.app.trip

import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.*
import kotlinx.coroutines.*
import kotlinx.coroutines.test.*
import kotlin.test.*

@OptIn(ExperimentalCoroutinesApi::class)
class TripLiveUpdatesTest {
    @Test
    fun burstsAreConflatedButChangesDuringAReadAreNotLost() = runTest {
        lateinit var signal: () -> Unit
        var disconnected = false
        val source = TripEventSource { id, changed ->
            assertEquals("trip", id)
            signal = changed
            changed()
            try { awaitCancellation() } finally { disconnected = true }
        }
        val live = TripLiveUpdates(source)
        val gate = CompletableDeferred<Unit>()
        var reads = 0
        val job = backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            live.run("trip") { reads++; if (reads == 2) gate.await() }
        }
        advanceTimeBy(301); runCurrent()
        assertEquals(1, reads)
        assertEquals(TripLiveStatus.LIVE, live.status.value)
        repeat(1_000) { signal() }
        advanceTimeBy(301); runCurrent()
        assertEquals(2, reads)
        repeat(1_000) { signal() }
        gate.complete(Unit)
        runCurrent(); advanceTimeBy(301); runCurrent()
        assertEquals(3, reads)
        job.cancelAndJoin()
        assertTrue(disconnected)
    }

    @Test
    fun failureRechecksAccessAndReconnectsWithBackoffUntilCancelled() = runTest {
        var attempts = 0
        var reads = 0
        val live = TripLiveUpdates(TripEventSource { _, _ -> attempts++; error("Offline") })
        val job = backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { live.run("trip") { reads++ } }
        advanceTimeBy(301); runCurrent()
        assertEquals(1, attempts)
        assertEquals(1, reads)
        assertEquals(TripLiveStatus.RECONNECTING, live.status.value)
        advanceTimeBy(1_500); runCurrent()
        assertEquals(2, attempts)
        assertEquals(2, reads)
        job.cancelAndJoin()
        advanceTimeBy(60_000); runCurrent()
        assertEquals(2, attempts)
    }

    @Test
    fun restartingAfterForegroundReturnAlwaysRefreshesEvenIfSocketCannotConnect() = runTest {
        var reads = 0
        val live = TripLiveUpdates(TripEventSource { _, _ -> awaitCancellation() })
        repeat(2) {
            val job = backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { live.run("trip") { reads++ } }
            advanceTimeBy(301); runCurrent()
            job.cancelAndJoin()
        }
        assertEquals(2, reads)
    }

    @Test
    fun backgroundReadDoesNotBlockSavingOrOverwriteNewerLocalResult() = runTest {
        val started = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        var gets = 0
        val headers = headersOf(HttpHeaders.ContentType, "application/json")
        fun trip(name: String) = """{"id":"trip","name":"$name","startDate":"2027-05-14","endDate":"2027-05-16"}"""
        val api = TripsApi("https://api.example.com", MockEngine { request ->
            if (request.method == HttpMethod.Put) respond(trip("My edit"), headers = headers)
            else {
                gets++
                if (gets == 2) { started.complete(Unit); release.await() }
                respond(trip("Old name"), headers = headers)
            }
        })
        try {
            val store = TripDetailsState(api, "trip")
            store.load()
            val refresh = async { store.refreshLive() }
            started.await()
            assertEquals("My edit", store.update("My edit", "2027-05-14", "2027-05-16")?.name)
            release.complete(Unit)
            assertNull(refresh.await())
            assertEquals("My edit", assertIs<TripDetailsUiState.Ready>(store.state.value).trip.name)
        } finally { api.close() }
    }

    @Test
    fun refreshUpdatesMetadataAndRevisionThenClearsRevokedTrip() = runTest {
        var revoked = false
        val api = TripsApi("https://api.example.com", MockEngine {
            if (revoked) respond("", HttpStatusCode.NotFound)
            else respond("""{"id":"trip","name":"Changed","startDate":"2027-05-15","endDate":"2027-05-17","access":"VIEWER"}""",
                headers = headersOf(HttpHeaders.ContentType, "application/json"))
        })
        try {
            val store = TripDetailsState(api, "trip")
            assertEquals("Changed", store.refreshLive()?.name)
            assertEquals(1, store.liveRevision.value)
            revoked = true
            assertNull(store.refreshLive())
            assertEquals(TripDetailsUiState.NotFound, store.state.value)
            assertNull(store.refreshLive())
        } finally { api.close() }
    }
}
