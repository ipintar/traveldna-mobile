package com.traveldna.app.auth

import io.github.jan.supabase.auth.SessionManager
import io.github.jan.supabase.auth.CodeVerifierCache
import io.github.jan.supabase.auth.exception.NoSessionFoundException
import io.github.jan.supabase.auth.user.UserSession
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.Json
import kotlinx.serialization.encodeToString
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.jsonObject
import kotlin.time.Clock

interface SessionStorage {
    suspend fun read(): String?
    suspend fun write(value: String)
    suspend fun clear()
}

@Serializable
internal enum class EmailPurpose(val callback: String) {
    SIGNUP("traveldna://auth/signup"), RECOVERY("traveldna://auth/recovery")
}

@Serializable
internal data class PendingEmail(val purpose: EmailPurpose, val email: String, val createdAt: Long, val verifier: String? = null) {
    override fun toString() = "PendingEmail(purpose=$purpose)"
}

@Serializable
private data class StoredAuth(val session: UserSession? = null, val pending: PendingEmail? = null)

internal class SecureSessionManager(private val storage: SessionStorage) : SessionManager, CodeVerifierCache {
    private val lock = Mutex()
    private var allowSave = true
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private suspend fun read(): StoredAuth {
        val saved = storage.read() ?: return StoredAuth()
        return try {
            // Read sessions written before PKCE storage was introduced without signing the user out.
            if ("access_token" in json.parseToJsonElement(saved).jsonObject) StoredAuth(session = json.decodeFromString(saved))
            else json.decodeFromString(saved)
        } catch (_: Exception) { storage.clear(); StoredAuth() }
    }
    private suspend fun write(value: StoredAuth) {
        if (value.session == null && value.pending == null) storage.clear()
        else storage.write(json.encodeToString(value))
    }
    override suspend fun saveSession(session: UserSession) = lock.withLock {
        if (allowSave) write(read().copy(session = session))
    }
    override suspend fun loadSession(): UserSession = lock.withLock {
        read().session ?: throw NoSessionFoundException()
    }
    override suspend fun deleteSession() = lock.withLock { write(read().copy(session = null)) }
    suspend fun preventSavingAndClear() = lock.withLock { allowSave = false; storage.clear() }
    suspend fun enableSaving() = lock.withLock { allowSave = true }
    suspend fun beginEmail(purpose: EmailPurpose, email: String) = lock.withLock {
        allowSave = false
        write(StoredAuth(pending = PendingEmail(purpose, email, Clock.System.now().epochSeconds)))
    }
    suspend fun pendingEmail(): PendingEmail? = lock.withLock {
        val stored = read()
        val pending = stored.pending ?: return@withLock null
        val age = Clock.System.now().epochSeconds - pending.createdAt
        if (age !in 0..3600) { write(stored.copy(pending = null)); null } else pending
    }
    suspend fun clearEmail() = lock.withLock { write(read().copy(pending = null)) }
    override suspend fun saveCodeVerifier(codeVerifier: String) = lock.withLock {
        val stored = read()
        stored.pending?.let { write(stored.copy(pending = it.copy(verifier = codeVerifier))) }
        Unit
    }
    override suspend fun loadCodeVerifier(): String? = pendingEmail()?.verifier
    override suspend fun deleteCodeVerifier() = lock.withLock {
        val stored = read()
        write(stored.copy(pending = stored.pending?.copy(verifier = null)))
    }
}

interface ApiSession {
    suspend fun accessToken(): String
    suspend fun rejected(token: String)
}
