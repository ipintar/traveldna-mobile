package com.traveldna.app.auth

import io.github.jan.supabase.createSupabaseClient
import io.github.jan.supabase.auth.Auth
import io.github.jan.supabase.auth.MemoryCodeVerifierCache
import io.github.jan.supabase.auth.auth
import io.github.jan.supabase.auth.providers.builtin.Email
import io.github.jan.supabase.auth.status.SessionStatus
import io.github.jan.supabase.logging.LogLevel
import io.ktor.client.engine.HttpClientEngine
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlin.time.Clock
import kotlin.time.Duration.Companion.seconds

data class AuthConfiguration(val url: String, val publishableKey: String) {
    val valid: Boolean get() = Regex("https://[a-z0-9-]+\\.supabase\\.co/?").matches(url) &&
        publishableKey.startsWith("sb_publishable_") && publishableKey.none(Char::isWhitespace)
    override fun toString() = "AuthConfiguration(configured=$valid)"
}

data class AuthUiState(val initializing: Boolean = true, val userId: String? = null, val email: String? = null,
    val busy: Boolean = false, val error: String? = null, val generation: Long = 0)

class AuthState internal constructor(configuration: AuthConfiguration, storage: SessionStorage, engine: HttpClientEngine?) {
    constructor(configuration: AuthConfiguration, storage: SessionStorage) : this(configuration, storage, null)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val manager = SecureSessionManager(storage)
    private val client = createSupabaseClient(configuration.url, configuration.publishableKey) {
        defaultLogLevel = LogLevel.NONE
        requestTimeout = 15.seconds
        httpEngine = engine
        osInformation = null
        install(Auth) {
            sessionManager = manager
            codeVerifierCache = MemoryCodeVerifierCache()
            enableLifecycleCallbacks = engine == null
        }
    }
    private val operation = Mutex()
    private var locallySignedOut = false
    private val mutableState = MutableStateFlow(AuthUiState())
    val state = mutableState.asStateFlow()

    init {
        require(configuration.valid)
        scope.launch {
            client.auth.sessionStatus.collect { status ->
                mutableState.update { old -> when {
                    locallySignedOut -> old.copy(initializing = false, userId = null, email = null)
                    status is SessionStatus.Authenticated && status.session.expiresAt <= Clock.System.now() ->
                        old.copy(initializing = true, userId = null, email = null)
                    status is SessionStatus.Authenticated -> old.copy(initializing = false,
                        userId = status.session.user?.id, email = status.session.user?.email, error = null)
                    status is SessionStatus.Initializing -> old.copy(initializing = true)
                    status is SessionStatus.RefreshFailure -> old.copy(initializing = false, userId = null,
                        email = null, error = "Could not renew your session. Check your connection; renewal will retry automatically.")
                    else -> old.copy(initializing = false, userId = null, email = null)
                } }
            }
        }
    }

    suspend fun signIn(email: String, password: String) {
        if (email.isBlank() || password.isEmpty() || !operation.tryLock()) return
        mutableState.update { it.copy(busy = true, error = null) }
        try {
            client.auth.awaitInitialization()
            manager.enableSaving()
            locallySignedOut = false
            client.auth.signInWith(Email) { this.email = email.trim(); this.password = password }
            mutableState.update { it.copy(generation = it.generation + 1) }
        } catch (cancelled: CancellationException) { throw cancelled
        } catch (_: Exception) {
            mutableState.update { it.copy(error = "Could not sign in. Check your email, password and connection.") }
        } finally { mutableState.update { it.copy(busy = false) }; operation.unlock() }
    }

    suspend fun signOut() {
        if (!operation.tryLock()) return
        locallySignedOut = true
        mutableState.update { it.copy(userId = null, email = null, initializing = false, busy = true, generation = it.generation + 1) }
        try {
            manager.preventSavingAndClear()
            try { client.auth.signOut() } catch (cancelled: CancellationException) { throw cancelled } catch (_: Exception) { }
        } finally {
            withContext(NonCancellable) {
                try { client.auth.clearSession() } finally {
                    mutableState.update { it.copy(busy = false) }
                    operation.unlock()
                }
            }
        }
    }

    fun apiSession(userId: String, generation: Long): ApiSession = object : ApiSession {
        override suspend fun accessToken(): String {
            val current = state.value
            val session = client.auth.currentSessionOrNull()
            check(!locallySignedOut && current.userId == userId && current.generation == generation &&
                session?.user?.id == userId && session.expiresAt > Clock.System.now()) { "Session renewal required" }
            return session.accessToken
        }
        override suspend fun rejected(token: String) {
            if (state.value.userId == userId && state.value.generation == generation && client.auth.currentAccessTokenOrNull() == token) signOut()
        }
    }

    fun close() {
        locallySignedOut = true
        mutableState.update { it.copy(userId = null, email = null) }
        scope.launch { try { client.close() } finally { scope.cancel() } }
    }
}
