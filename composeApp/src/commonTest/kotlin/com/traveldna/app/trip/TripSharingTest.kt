package com.traveldna.app.trip

import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.toByteArray
import io.ktor.http.*
import kotlinx.coroutines.*
import kotlinx.coroutines.test.runTest
import kotlin.test.*

class TripSharingTest {
    private val code = "x".repeat(43)
    private val headers = headersOf(HttpHeaders.ContentType, "application/json")
    private val viewer = """{"id":"shared","name":"Shared Rome","startDate":"2027-05-14","endDate":"2027-05-16","access":"VIEWER"}"""
    private val owner = """{"id":"owned","name":"Private Rome","startDate":"2027-05-14","endDate":"2027-05-16","access":"OWNER"}"""
    private val ownedTrip = Trip("owned", "Private Rome", "2027-05-14", "2027-05-16")
    private fun invitation(value: String = code) = """{"code":"$value","expiresAt":"2027-01-06T12:00:00Z"}"""

    @Test
    fun editorCanUpdatePlanAndLiveDowngradeBlocksFurtherWrites() = runTest {
        var role = "EDITOR"
        var writes = 0
        val api = TripsApi("https://api.example.com", MockEngine { request ->
            if (request.method != HttpMethod.Get) writes++
            respond(viewer.replace("VIEWER", role), headers = headers)
        })
        try {
            val store = TripDetailsState(api, "shared")
            store.load()
            assertNotNull(store.update("Updated", "2027-05-14", "2027-05-16"))
            assertNull(store.duplicate("No", "2028-01-01"))
            assertFalse(store.delete())
            assertEquals(1, writes)
            // Rejoining an existing group preserves Editor rather than assuming every member is a reader.
            assertEquals(TripRole.EDITOR, assertNotNull(JoinTripState(api).join(code)).access)
            role = "VIEWER"
            store.refreshLive()
            assertNull(store.update("Denied", "2027-05-14", "2027-05-16"))
            assertEquals(2, writes)
        } finally { api.close() }
    }

    @Test
    fun joinPostsTrimmedCodeAndCanRetryAnUnknownResultWithoutAutomaticRetries() = runTest {
        var calls = 0
        val api = TripsApi("https://api.example.com", MockEngine { request ->
            calls++
            assertEquals(HttpMethod.Post, request.method)
            assertEquals("/api/trip-invitations/accept", request.url.encodedPath)
            assertEquals("""{"code":"$code"}""", request.body.toByteArray().decodeToString())
            if (calls == 1) respond("", HttpStatusCode.InternalServerError) else respond(viewer, headers = headers)
        })
        try {
            val store = JoinTripState(api)
            assertNull(store.join("short"))
            assertEquals(0, calls)
            assertNull(store.join(" $code "))
            assertEquals(1, calls)
            assertNotNull(store.state.value.error)
            assertEquals(TripRole.VIEWER, assertNotNull(store.join(code)).access)
            assertEquals(2, calls)
            assertFalse(JoinTripRequest(code).toString().contains(code))
            assertFalse(TripInvitation(code, "expiry").toString().contains(code))
        } finally { api.close() }
    }

    @Test
    fun invalidOrConsumedInvitationKeepsJoinRecoverableWithoutOpeningATrip() = runTest {
        val api = TripsApi("https://api.example.com", MockEngine { respond("", HttpStatusCode.NotFound) })
        try {
            val store = JoinTripState(api)
            assertNull(store.join(code))
            assertContains(store.state.value.error.orEmpty(), "invalid, expired")
            assertFalse(store.state.value.busy)
        } finally { api.close() }
    }

    @Test
    fun ownerCanCreateReplaceAndStopSharingWithoutKeepingAnOldCodeOnFailure() = runTest {
        var creates = 0
        var stops = 0
        val api = TripsApi("https://api.example.com", MockEngine { request ->
            if (request.method == HttpMethod.Post) {
                assertEquals("/api/trips/owned/invitation", request.url.encodedPath)
                creates++
                if (creates == 2) respond("", HttpStatusCode.InternalServerError)
                else respond(invitation(), HttpStatusCode.Created, headers)
            } else {
                stops++
                assertEquals("/api/trips/owned/sharing", request.url.encodedPath)
                assertEquals(HttpMethod.Delete, request.method)
                respond("", HttpStatusCode.NoContent)
            }
        })
        try {
            val store = TripSharingState(api, ownedTrip)
            store.create()
            assertEquals(code, store.state.value.invitation?.code)
            store.create()
            assertNull(store.state.value.invitation)
            assertNotNull(store.state.value.error)
            store.create()
            store.stop()
            assertTrue(store.state.value.stopped)
            assertNull(store.state.value.invitation)
            assertEquals(3, creates)
            assertEquals(1, stops)
        } finally { api.close() }
    }

    @Test
    fun viewerStateBlocksEveryTripMutationAndSharingRequestLocally() = runTest {
        var writes = 0
        val api = TripsApi("https://api.example.com", MockEngine { request ->
            if (request.method != HttpMethod.Get) writes++
            respond(viewer, headers = headers)
        })
        try {
            val details = TripDetailsState(api, "shared")
            details.load()
            val trip = assertIs<TripDetailsUiState.Ready>(details.state.value).trip
            assertEquals(TripRole.VIEWER, trip.access)
            assertNull(details.update("Changed", "2027-05-14", "2027-05-16"))
            assertNull(details.duplicate("Copy", "2028-01-01"))
            assertFalse(details.delete())
            val sharing = TripSharingState(api, trip)
            sharing.create(); sharing.stop()
            assertEquals(0, writes)
            details.markUnavailable()
            assertEquals(TripDetailsUiState.NotFound, details.state.value)
        } finally { api.close() }
    }

    @Test
    fun ownedAndSharedPagesKeepSeparateStateAndSharedListCannotCreateTrips() = runTest {
        val api = TripsApi("https://api.example.com", MockEngine { request ->
            assertEquals(HttpMethod.Get, request.method)
            val shared = request.url.parameters["scope"] == "SHARED"
            val page = request.url.parameters["page"]!!.toInt()
            respond(tripPageJson("[${if (shared) viewer.replace("shared", "shared-$page") else owner}]", page, shared && page == 0), headers = headers)
        })
        try {
            val owned = TripsState(api)
            val shared = TripsState(api, TripScope.SHARED)
            owned.refresh(); shared.refresh(); shared.loadMore()
            assertEquals(listOf("owned"), owned.state.value.trips.map { it.id })
            assertEquals(listOf("shared-0", "shared-1"), shared.state.value.trips.map { it.id })
            assertFalse(shared.create("No write", "2027-05-14", "2027-05-16"))
        } finally { api.close() }
    }

    @Test
    fun revokedViewerReloadDropsPreviouslyLoadedDetails() = runTest {
        var revoked = false
        val api = TripsApi("https://api.example.com", MockEngine {
            if (revoked) respond("", HttpStatusCode.NotFound) else respond(viewer, headers = headers)
        })
        try {
            val store = TripDetailsState(api, "shared")
            store.load()
            assertIs<TripDetailsUiState.Ready>(store.state.value)
            revoked = true
            store.load()
            assertEquals(TripDetailsUiState.NotFound, store.state.value)
        } finally { api.close() }
    }

    @Test
    fun sharingSerializesWritesAndCancellationDoesNotLeaveABusyScreen() = runTest {
        val started = CompletableDeferred<Unit>()
        var calls = 0
        val api = TripsApi("https://api.example.com", MockEngine {
            calls++; started.complete(Unit); awaitCancellation()
        })
        try {
            val store = TripSharingState(api, ownedTrip)
            val pending = async { store.create() }
            started.await()
            store.create(); store.stop()
            assertEquals(1, calls)
            pending.cancelAndJoin()
            assertFalse(store.state.value.busy)
            assertNull(store.state.value.invitation)
        } finally { api.close() }
    }
}
