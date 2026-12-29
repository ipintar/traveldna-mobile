package com.traveldna.app.auth

import io.github.jan.supabase.auth.SessionManager
import io.github.jan.supabase.auth.exception.NoSessionFoundException
import io.github.jan.supabase.auth.user.UserSession
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.Json
import kotlinx.serialization.encodeToString
import kotlinx.serialization.decodeFromString

interface SessionStorage {
    suspend fun read(): String?
    suspend fun write(value: String)
    suspend fun clear()
}

internal class SecureSessionManager(private val storage: SessionStorage) : SessionManager {
    private val lock = Mutex()
    private var allowSave = true
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    override suspend fun saveSession(session: UserSession) = lock.withLock {
        if (allowSave) storage.write(json.encodeToString(session))
    }
    override suspend fun loadSession(): UserSession = lock.withLock {
        val saved = storage.read() ?: throw NoSessionFoundException()
        try { json.decodeFromString<UserSession>(saved) } catch (_: Exception) {
            storage.clear()
            throw NoSessionFoundException()
        }
    }
    override suspend fun deleteSession() = lock.withLock { storage.clear() }
    suspend fun preventSavingAndClear() = lock.withLock { allowSave = false; storage.clear() }
    suspend fun enableSaving() = lock.withLock { allowSave = true }
}

interface ApiSession {
    suspend fun accessToken(): String
    suspend fun rejected(token: String)
}
