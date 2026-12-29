package com.traveldna.app.auth

import com.traveldna.app.trip.TripsApi
import com.traveldna.app.trip.TripsState
import com.traveldna.app.trip.tripPageJson
import io.github.jan.supabase.auth.user.UserSession
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.*
import kotlinx.serialization.json.Json
import kotlin.test.*

private class MemoryStorage : SessionStorage {
    var value: String? = null
    override suspend fun read() = value
    override suspend fun write(value: String) { this.value = value }
    override suspend fun clear() { value = null }
}

@OptIn(ExperimentalCoroutinesApi::class)
class AuthTest {
    private val headers = headersOf(HttpHeaders.ContentType, "application/json")
    private val userId = "11111111-1111-4111-8111-111111111111"
    private val sessionJson = """{"access_token":"test-access","refresh_token":"test-refresh","expires_in":3600,"token_type":"bearer","user":{"id":"$userId","aud":"authenticated","role":"authenticated","email":"test@example.com","created_at":"2027-01-01T00:00:00Z","updated_at":"2027-01-01T00:00:00Z"}}"""

    @Test
    fun secureSessionAdapterRestoresClearsAndPreventsLateRefreshFromPersistingAfterLogout() = runTest {
        val storage = MemoryStorage()
        val manager = SecureSessionManager(storage)
        val session = Json { ignoreUnknownKeys = true }.decodeFromString<UserSession>(sessionJson)
        manager.saveSession(session)
        assertEquals(session.accessToken, manager.loadSession().accessToken)
        assertEquals(session.expiresAt, manager.loadSession().expiresAt)
        manager.preventSavingAndClear()
        manager.saveSession(session)
        assertEquals(null, storage.value)
        manager.enableSaving()
        manager.saveSession(session)
        manager.deleteSession()
        assertEquals(null, storage.value)
        storage.value = "corrupt"
        assertEquals(null, manager.loadSessionOrNull())
        assertEquals(null, storage.value)
    }

    @Test
    fun sdkSignInRestoreAndOfflineLogoutClearCredentialsAndInvalidateOldApiScope() = runTest {
        Dispatchers.setMain(UnconfinedTestDispatcher(testScheduler))
        val storage = MemoryStorage()
        val configuration = AuthConfiguration("https://test-project.supabase.co", "sb_publishable_test")
        val engine = MockEngine { request ->
            if (request.url.encodedPath.endsWith("/token")) respond(sessionJson, headers = headers)
            else respond("offline", HttpStatusCode.ServiceUnavailable)
        }
        var auth = AuthState(configuration, storage, engine)
        try {
            auth.state.first { !it.initializing }
            auth.signIn("test@example.com", "password-for-test")
            auth.state.first { it.userId != null || it.error != null }
            assertEquals(userId, auth.state.value.userId)
            assertNotNull(storage.value)
            val apiSession = auth.apiSession(userId, auth.state.value.generation)
            assertEquals("test-access", apiSession.accessToken())
            auth.close(); runCurrent()
            assertFailsWith<IllegalStateException> { apiSession.accessToken() }
            val otherId = "22222222-2222-4222-8222-222222222222"
            auth = AuthState(configuration, storage, MockEngine { request ->
                if (request.url.encodedPath.endsWith("/token")) respond(sessionJson.replace(userId, otherId), headers = headers)
                else respond("offline", HttpStatusCode.ServiceUnavailable)
            })
            auth.state.first { !it.initializing }
            assertEquals(userId, auth.state.value.userId)
            val restoredApi = auth.apiSession(userId, auth.state.value.generation)
            auth.signOut()
            assertEquals(null, auth.state.value.userId)
            assertEquals(null, storage.value)
            assertFailsWith<IllegalStateException> { restoredApi.accessToken() }
            auth.signIn("other@example.com", "password-for-test")
            auth.state.first { it.userId != null || it.error != null }
            assertEquals(otherId, auth.state.value.userId)
            restoredApi.rejected("test-access")
            assertEquals(otherId, auth.state.value.userId)
            assertFailsWith<IllegalStateException> { restoredApi.accessToken() }
            auth.signOut()
        } finally { auth.close(); runCurrent(); Dispatchers.resetMain() }
    }

    @Test
    fun bearerHeaderIsAddedAndRejectedWriteIsNotRetried() = runTest {
        var calls = 0
        var rejected = 0
        val api = TripsApi("https://api.example.com", MockEngine { request ->
            calls++
            assertEquals("Bearer test-access", request.headers[HttpHeaders.Authorization])
            respond("", HttpStatusCode.Unauthorized)
        }, object : ApiSession {
            override suspend fun accessToken() = "test-access"
            override suspend fun rejected(token: String) { assertEquals("test-access", token); rejected++ }
        })
        try {
            assertFails { api.deleteTrip("id") }
            assertEquals(1, calls)
            assertEquals(1, rejected)
        } finally { api.close() }
    }

    @Test
    fun tripPagesRemainPrivateAndAppendOnlyOnExplicitLoadMore() = runTest {
        var calls = 0
        val first = """{"id":"a","name":"A","startDate":"2027-01-01","endDate":"2027-01-01"}"""
        val second = first.replace("\"a\"", "\"b\"").replace("\"A\"", "\"B\"")
        val api = TripsApi("https://api.example.com", MockEngine { request ->
            calls++
            val page = request.url.parameters["page"]!!.toInt()
            assertEquals("20", request.url.parameters["size"])
            respond(tripPageJson(if (page == 0) "[$first]" else "[$second]", page, page == 0), headers = headers)
        })
        try {
            val store = TripsState(api)
            store.refresh()
            assertEquals(1, calls)
            assertTrue(store.state.value.hasNext)
            store.loadMore()
            assertEquals(listOf("a", "b"), store.state.value.trips.map { it.id })
            assertFalse(store.state.value.hasNext)
        } finally { api.close() }
    }
}
