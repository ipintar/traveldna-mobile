package com.traveldna.app.auth

import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.*
import io.ktor.http.content.TextContent
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.*
import kotlinx.serialization.json.*
import kotlin.test.*

private class FlowStorage : SessionStorage {
    var value: String? = null
    override suspend fun read() = value
    override suspend fun write(value: String) { this.value = value }
    override suspend fun clear() { value = null }
}

@OptIn(ExperimentalCoroutinesApi::class)
class AccountFlowTest {
    private val configuration = AuthConfiguration("https://test-project.supabase.co", "sb_publishable_test")
    private val headers = headersOf(HttpHeaders.ContentType, "application/json")
    private val user = """{"id":"11111111-1111-4111-8111-111111111111","aud":"authenticated","role":"authenticated","email":"test@example.com","created_at":"2027-01-01T00:00:00Z"}"""
    private val session = """{"access_token":"flow-access","refresh_token":"flow-refresh","expires_in":3600,"token_type":"bearer","user":$user}"""

    @Test
    fun validationRejectsInvalidInputsAndCallbacksWithoutExposingCodes() {
        assertNotNull(newAccountError("testexample.com", "long-password", "long-password"))
        assertNotNull(newPasswordError("short", "short"))
        assertNotNull(newPasswordError("long-password", "different"))
        assertNull(newAccountError(" test@example.com ", "long-password", "long-password"))
        for (link in listOf("https://auth/recovery?code=x", "traveldna://evil/recovery?code=x",
            "traveldna://auth/recovery/extra?code=x", "traveldna://auth/recovery?code=a&code=b")) assertNull(parseAccountCallback(link))
        assertNull(parseAccountCallback("traveldna://auth/recovery#access_token=secret")?.code)
        val parsed = assertNotNull(parseAccountCallback("traveldna://auth/recovery?code=private-code"))
        assertEquals(EmailPurpose.RECOVERY, parsed.purpose)
        assertFalse(parsed.toString().contains("private-code"))
    }

    @Test
    fun encryptedAdapterRetainsPkceAcrossRestartAndReadsLegacySessions() = runTest {
        val storage = FlowStorage().apply { value = session }
        var manager = SecureSessionManager(storage)
        assertEquals("flow-access", manager.loadSession().accessToken)
        manager.beginEmail(EmailPurpose.RECOVERY, "test@example.com")
        manager.saveCodeVerifier("test-verifier")
        manager = SecureSessionManager(storage)
        assertEquals("test-verifier", manager.loadCodeVerifier())
        manager.deleteSession()
        assertEquals(EmailPurpose.RECOVERY, manager.pendingEmail()?.purpose)
        manager.deleteCodeVerifier()
        assertNull(manager.loadCodeVerifier())
        manager.clearEmail()
        assertNull(storage.value)
    }

    @Test
    fun signupConfirmationSurvivesRestartAndRejectsMismatchedOrReplayedCallbacks() = runTest {
        Dispatchers.setMain(UnconfinedTestDispatcher(testScheduler))
        val storage = FlowStorage()
        var exchanges = 0
        var auth = AuthState(configuration, storage, MockEngine { request ->
            assertEquals("/auth/v1/signup", request.url.encodedPath)
            assertEquals(EmailPurpose.SIGNUP.callback, request.url.parameters["redirect_to"])
            val body = Json.parseToJsonElement((request.body as TextContent).text).jsonObject
            assertNotNull(body["code_challenge"])
            respond(user, headers = headers)
        })
        try {
            auth.state.first { !it.initializing }
            auth.signUp("test@example.com", "long-password", "long-password")
            assertNull(auth.state.value.error)
            assertEquals(AccountForm.CHECK_EMAIL, auth.state.value.form)
            assertFalse(storage.value.orEmpty().contains("long-password"))
            auth.close(); runCurrent()
            auth = AuthState(configuration, storage, MockEngine { request ->
                exchanges++
                assertEquals("pkce", request.url.parameters["grant_type"])
                val body = Json.parseToJsonElement((request.body as TextContent).text).jsonObject
                assertEquals("test-code", body["auth_code"]?.jsonPrimitive?.content)
                assertNotNull(body["code_verifier"])
                respond(session, headers = headers)
            })
            auth.state.first { !it.initializing }
            assertEquals(AccountForm.CHECK_EMAIL, auth.state.value.form)
            auth.handleEmailCallback("traveldna://auth/recovery?code=test-code")
            assertEquals(0, exchanges)
            auth.handleEmailCallback("traveldna://auth/signup?code=test-code")
            assertEquals(1, exchanges)
            assertEquals(AccountForm.SIGN_IN, auth.state.value.form)
            assertNull(auth.state.value.userId)
            assertNull(storage.value)
            assertTrue(auth.state.value.notice.orEmpty().contains("confirmed"))
            auth.handleEmailCallback("traveldna://auth/signup?code=test-code")
            assertEquals(1, exchanges)
            assertNotNull(auth.state.value.error)
        } finally { auth.close(); runCurrent(); Dispatchers.resetMain() }
    }

    @Test
    fun recoverySessionCannotOpenTripsOrPersistAndPasswordUpdateReturnsToSignIn() = runTest {
        Dispatchers.setMain(UnconfinedTestDispatcher(testScheduler))
        val storage = FlowStorage()
        var updates = 0
        val auth = AuthState(configuration, storage, MockEngine { request ->
            when {
                request.url.encodedPath.endsWith("/recover") -> {
                    assertEquals(EmailPurpose.RECOVERY.callback, request.url.parameters["redirect_to"])
                    respond("{}", headers = headers)
                }
                request.url.encodedPath.endsWith("/token") -> respond(session, headers = headers)
                request.method == HttpMethod.Put -> {
                    updates++
                    assertEquals("Bearer flow-access", request.headers[HttpHeaders.Authorization])
                    assertEquals("new-long-password", Json.parseToJsonElement((request.body as TextContent).text)
                        .jsonObject["password"]?.jsonPrimitive?.content)
                    respond(user, headers = headers)
                }
                else -> respond("{}", headers = headers)
            }
        })
        try {
            auth.state.first { !it.initializing }
            auth.requestPasswordReset("test@example.com")
            assertTrue(auth.state.value.notice.orEmpty().contains("If an account exists"))
            auth.handleEmailCallback("traveldna://auth/recovery?code=test-code")
            assertEquals(AccountForm.NEW_PASSWORD, auth.state.value.form)
            assertNull(auth.state.value.userId)
            assertNull(storage.value)
            assertFailsWith<IllegalStateException> { auth.apiSession("11111111-1111-4111-8111-111111111111", 0).accessToken() }
            auth.updatePassword("short", "short")
            assertEquals(0, updates)
            auth.updatePassword("new-long-password", "new-long-password")
            assertEquals(1, updates)
            assertEquals(AccountForm.SIGN_IN, auth.state.value.form)
            assertNull(auth.state.value.error)
            assertNull(auth.state.value.userId)
            assertNull(storage.value)
        } finally { auth.close(); runCurrent(); Dispatchers.resetMain() }
    }

    @Test
    fun callbackCannotReplaceSignedInAccountAndRejectedSessionShowsAMessage() = runTest {
        Dispatchers.setMain(UnconfinedTestDispatcher(testScheduler))
        var exchanges = 0
        val auth = AuthState(configuration, FlowStorage(), MockEngine { request ->
            if (request.url.encodedPath.endsWith("/token")) {
                assertEquals("password", request.url.parameters["grant_type"])
                exchanges++
                respond(session, headers = headers)
            } else respond("{}", headers = headers)
        })
        try {
            auth.state.first { !it.initializing }
            auth.signIn("test@example.com", "long-password")
            val id = assertNotNull(auth.state.value.userId)
            val apiSession = auth.apiSession(id, auth.state.value.generation)
            auth.handleEmailCallback("traveldna://auth/recovery?code=foreign-code")
            assertEquals(1, exchanges)
            assertEquals(id, auth.state.value.userId)
            assertEquals("flow-access", apiSession.accessToken())
            apiSession.rejected("flow-access")
            assertNull(auth.state.value.userId)
            assertTrue(auth.state.value.error.orEmpty().contains("Sign in again"))
        } finally { auth.close(); runCurrent(); Dispatchers.resetMain() }
    }

    @Test
    fun failedResetEmailAndExpiredLinkRemainRecoverable() = runTest {
        Dispatchers.setMain(UnconfinedTestDispatcher(testScheduler))
        val auth = AuthState(configuration, FlowStorage(), MockEngine {
            respond("""{"code":"over_email_send_rate_limit","msg":"rate limited"}""", HttpStatusCode.TooManyRequests, headers)
        })
        try {
            auth.state.first { !it.initializing }
            auth.requestPasswordReset("test@example.com")
            assertEquals(AccountForm.FORGOT_PASSWORD, auth.state.value.form)
            assertFalse(auth.state.value.busy)
            assertNotNull(auth.state.value.error)
            auth.handleEmailCallback("traveldna://auth/recovery?error=access_denied&error_code=otp_expired")
            assertNotNull(auth.state.value.error)
            auth.showForm(AccountForm.SIGN_IN)
            assertNull(auth.state.value.error)
        } finally { auth.close(); runCurrent(); Dispatchers.resetMain() }
    }
}
