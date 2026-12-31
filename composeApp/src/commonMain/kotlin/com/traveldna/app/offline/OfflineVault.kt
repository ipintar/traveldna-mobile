package com.traveldna.app.offline
import androidx.compose.runtime.*
import com.traveldna.app.auth.SessionStorage
import com.traveldna.app.trip.Trip
import com.traveldna.app.trip.TripActivity
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.encodeToString
import kotlinx.serialization.decodeFromString
import kotlin.time.Clock
import kotlin.time.Instant

@Serializable
data class TripSnapshot(val trip: Trip, val activities: List<TripActivity>, val savedAt: String)
@Serializable
private data class SavedPlans(val userId: String, val namespace: String, val plans: List<TripSnapshot>)
internal data class OfflineAccess(val vault: OfflineVault, val userId: String)
internal val LocalOfflineAccess = staticCompositionLocalOf<OfflineAccess?> { null }
@Composable internal expect fun rememberOfflineVault(scope: String): OfflineVault

class OfflineVault(private val storage: SessionStorage, private val namespace: String = "default") {
    private val lock=Mutex()
    private val json=Json { ignoreUnknownKeys=true; encodeDefaults=true }
    private fun fresh(plan: TripSnapshot): Boolean = runCatching {
        val age=Clock.System.now().epochSeconds-Instant.parse(plan.savedAt).epochSeconds
        age in 0..604800 && plan.activities.size<=500
    }.getOrDefault(false)
    private suspend fun read(): SavedPlans? {
        val raw=storage.read() ?: return null
        if(raw.length>4_194_304) { storage.clear(); return null }
        return withContext(Dispatchers.Default) { runCatching { json.decodeFromString<SavedPlans>(raw) }.getOrNull()?.takeIf { it.namespace==namespace } }
    }
    suspend fun plans(userId: String? = null): List<TripSnapshot> = lock.withLock {
        val saved=read() ?: return@withLock emptyList()
        if(userId!=null && saved.userId!=userId) return@withLock emptyList()
        val valid=saved.plans.filter(::fresh).take(3)
        if(valid.size!=saved.plans.size) storage.write(withContext(Dispatchers.Default) { json.encodeToString(saved.copy(plans=valid)) })
        valid
    }
    suspend fun activate(userId: String) = lock.withLock {
        val saved=read(); if(saved!=null && saved.userId!=userId) storage.clear()
    }
    suspend fun save(userId: String, plan: TripSnapshot) = lock.withLock {
        require(fresh(plan)) { "Invalid or oversized saved plan" }
        val saved=read()
        val others=if(saved?.userId==userId) saved.plans.filter { it.trip.id!=plan.trip.id && fresh(it) } else emptyList()
        val raw=withContext(Dispatchers.Default) { json.encodeToString(SavedPlans(userId,namespace,(listOf(plan)+others).take(3))) }
        require(raw.encodeToByteArray().size<=4_194_304) { "Offline storage is full. Remove a saved plan first." }
        storage.write(raw)
    }
    suspend fun remove(id: String) = lock.withLock {
        val saved=read() ?: return@withLock
        storage.write(withContext(Dispatchers.Default) { json.encodeToString(saved.copy(plans=saved.plans.filterNot { it.trip.id==id })) })
    }
    suspend fun clear() = lock.withLock { storage.clear() }
}
