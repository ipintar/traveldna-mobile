package com.traveldna.app.auth

import io.github.jan.supabase.createSupabaseClient
import io.github.jan.supabase.auth.Auth
import io.github.jan.supabase.auth.FlowType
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
    val busy: Boolean = false, val error: String? = null, val generation: Long = 0,
    val form: AccountForm = AccountForm.SIGN_IN, val pendingEmail: String = "", val notice: String? = null)

enum class AccountForm { SIGN_IN, SIGN_UP, FORGOT_PASSWORD, CHECK_EMAIL, NEW_PASSWORD }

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
            flowType = FlowType.PKCE
            codeVerifierCache = manager
            enableLifecycleCallbacks = engine == null
        }
    }
    private val operation = Mutex()
    private val ready = CompletableDeferred<Unit>()
    private var locallySignedOut = false
    private val mutableState = MutableStateFlow(AuthUiState())
    val state = mutableState.asStateFlow()

    init {
        require(configuration.valid)
        scope.launch {
            client.auth.awaitInitialization()
            try {
                manager.pendingEmail()?.let { pending ->
                    mutableState.update { it.copy(form = AccountForm.CHECK_EMAIL, pendingEmail = pending.email,
                        notice = "Open the latest email on this device to continue.") }
                }
            } catch (_: Exception) {
                mutableState.update { it.copy(error = "Could not restore the pending email request. Request a new email.") }
            } finally { ready.complete(Unit) }
            client.auth.sessionStatus.collect { status ->
                mutableState.update { old -> when {
                    locallySignedOut -> old.copy(initializing = false, userId = null, email = null)
                    old.form != AccountForm.SIGN_IN -> old.copy(initializing = false, userId = null, email = null)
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
        if (!validAccountEmail(email)) {
            mutableState.update { it.copy(error = "Enter a valid email address.") }; return
        }
        if (email.isBlank() || password.isEmpty() || !operation.tryLock()) return
        mutableState.update { it.copy(busy = true, error = null) }
        try {
            ready.await()
            manager.clearEmail()
            manager.enableSaving()
            locallySignedOut = false
            mutableState.update { it.copy(form = AccountForm.SIGN_IN, notice = null) }
            client.auth.signInWith(Email) { this.email = email.trim(); this.password = password }
            mutableState.update { it.copy(generation = it.generation + 1) }
        } catch (cancelled: CancellationException) { throw cancelled
        } catch (failure: Exception) {
            mutableState.update { it.copy(error = authFailure(failure, "Could not sign in. Check your email, password and connection.")) }
        } finally { mutableState.update { it.copy(busy = false) }; operation.unlock() }
    }

    internal fun launch(action: suspend AuthState.() -> Unit) { scope.launch { action() } }
    fun openEmailLink(url: String) { scope.launch { handleEmailCallback(url) } }

    suspend fun showForm(form: AccountForm) {
        if (state.value.userId != null || !operation.tryLock()) return
        try {
            ready.await()
            if (state.value.form == AccountForm.NEW_PASSWORD) {
                locallySignedOut = true
                manager.preventSavingAndClear()
                client.auth.clearSession()
            }
            mutableState.update { it.copy(form = form, error = null, notice = null) }
        } finally { operation.unlock() }
    }

    suspend fun signUp(email: String, password: String, confirmation: String) {
        if (!validateNewAccount(email, password, confirmation)) return
        emailRequest(EmailPurpose.SIGNUP, email) {
            client.auth.signUpWith(Email, redirectUrl = EmailPurpose.SIGNUP.callback) {
                this.email = email.trim(); this.password = password
            }
            // Handle projects with email confirmation disabled without persisting an unintended login.
            if (client.auth.currentSessionOrNull() != null) {
                client.auth.clearSession()
                manager.clearEmail()
                mutableState.update { it.copy(form = AccountForm.SIGN_IN, notice = "Account created. You can now sign in.") }
            }
        }
    }

    suspend fun requestPasswordReset(email: String) {
        if (!validAccountEmail(email)) {
            mutableState.update { it.copy(error = "Enter a valid email address.") }; return
        }
        emailRequest(EmailPurpose.RECOVERY, email) {
            client.auth.resetPasswordForEmail(email.trim(), redirectUrl = EmailPurpose.RECOVERY.callback)
        }
    }

    private suspend fun emailRequest(purpose: EmailPurpose, email: String, request: suspend () -> Unit) {
        if (state.value.userId != null || !operation.tryLock()) return
        mutableState.update { it.copy(busy = true, error = null, notice = null) }
        try {
            ready.await()
            locallySignedOut = true
            client.auth.clearSession()
            manager.beginEmail(purpose, email.trim())
            mutableState.update { it.copy(form = AccountForm.CHECK_EMAIL, pendingEmail = email.trim()) }
            request()
            mutableState.update { it.copy(notice = if (purpose == EmailPurpose.RECOVERY)
                "If an account exists for this address, a password reset email has been sent. Open it on this device."
                else "Check your inbox to confirm your email. If you already have an account, sign in or reset your password.") }
        } catch (cancelled: CancellationException) { throw cancelled
        } catch (failure: Exception) {
            mutableState.update { it.copy(form = if (purpose == EmailPurpose.SIGNUP) AccountForm.SIGN_UP else AccountForm.FORGOT_PASSWORD,
                error = authFailure(failure, "Could not send the email. Check your connection and try again later.")) }
        } finally { mutableState.update { it.copy(busy = false) }; operation.unlock() }
    }

    suspend fun handleEmailCallback(url: String) {
        val callback = parseAccountCallback(url) ?: return
        ready.await()
        operation.lock()
        try {
            if (state.value.userId != null || state.value.form == AccountForm.NEW_PASSWORD) {
                mutableState.update { it.copy(error = "Sign out before opening an account email link.") }; return
            }
            val pending = manager.pendingEmail()
            if (callback.code == null || pending?.purpose != callback.purpose || pending.verifier == null) {
                mutableState.update { it.copy(initializing = false,
                    error = "This link is invalid, expired or belongs to another device. Request a new email here.") }; return
            }
            mutableState.update { it.copy(busy = true, userId = null, email = null, error = null, notice = null) }
            val session = client.auth.exchangeCodeForSession(callback.code, saveSession = false)
            check(session.user?.email.equals(pending.email, ignoreCase = true))
            manager.preventSavingAndClear()
            if (callback.purpose == EmailPurpose.RECOVERY) {
                mutableState.update { it.copy(form = AccountForm.NEW_PASSWORD, pendingEmail = pending.email) }
                locallySignedOut = false
                client.auth.importSession(session)
            } else {
                mutableState.update { it.copy(form = AccountForm.SIGN_IN, notice = "Email confirmed. You can now sign in.") }
            }
        } catch (cancelled: CancellationException) { throw cancelled
        } catch (_: Exception) {
            mutableState.update { it.copy(error = "Could not verify this link. Open the latest email or request a new one.") }
        } finally { mutableState.update { it.copy(busy = false) }; operation.unlock() }
    }

    suspend fun updatePassword(password: String, confirmation: String) {
        if (state.value.form != AccountForm.NEW_PASSWORD) return
        newPasswordError(password, confirmation)?.let { message ->
            mutableState.update { it.copy(error = message) }; return
        }
        if (!operation.tryLock()) return
        mutableState.update { it.copy(busy = true, error = null) }
        try {
            client.auth.updateUser { this.password = password }
            locallySignedOut = true
            try { client.auth.signOut() } catch (cancelled: CancellationException) { throw cancelled } catch (_: Exception) { }
            client.auth.clearSession()
            manager.preventSavingAndClear()
            mutableState.update { it.copy(form = AccountForm.SIGN_IN, userId = null, email = null,
                generation = it.generation + 1, notice = "Password updated. Sign in with your new password.") }
        } catch (cancelled: CancellationException) { throw cancelled
        } catch (failure: Exception) {
            mutableState.update { it.copy(error = authFailure(failure, "Could not confirm the password change. Try signing in or request a new reset email.")) }
        } finally { mutableState.update { it.copy(busy = false) }; operation.unlock() }
    }

    private fun validateNewAccount(email: String, password: String, confirmation: String): Boolean {
        val error = newAccountError(email, password, confirmation)
        if (error != null) mutableState.update { it.copy(error = error) }
        return error == null
    }

    suspend fun signOut() {
        if (!operation.tryLock()) return
        locallySignedOut = true
        mutableState.update { it.copy(userId = null, email = null, initializing = false, busy = true,
            form = AccountForm.SIGN_IN, notice = null, error = null, generation = it.generation + 1) }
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
            check(!locallySignedOut && current.form == AccountForm.SIGN_IN && current.userId == userId && current.generation == generation &&
                session?.user?.id == userId && session.expiresAt > Clock.System.now()) { "Session renewal required" }
            return session.accessToken
        }
        override suspend fun rejected(token: String) {
            if (state.value.userId == userId && state.value.generation == generation && client.auth.currentAccessTokenOrNull() == token) {
                signOut()
                mutableState.update { it.copy(error = "Your session is no longer accepted. Sign in again.") }
            }
        }
    }

    fun close() {
        locallySignedOut = true
        mutableState.update { it.copy(userId = null, email = null) }
        scope.launch { try { client.close() } finally { scope.cancel() } }
    }
}
