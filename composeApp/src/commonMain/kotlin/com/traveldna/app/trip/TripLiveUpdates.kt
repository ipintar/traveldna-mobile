package com.traveldna.app.trip

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.random.Random
import kotlin.time.TimeSource

fun interface TripEventSource {
    suspend fun connect(tripId: String, onChange: () -> Unit)
}

internal enum class TripLiveStatus { CONNECTING, LIVE, RECONNECTING }

/** Socket notifications only invalidate data; the existing authorized REST API remains authoritative. */
internal class TripLiveUpdates(private val source: TripEventSource) {
    private val mutableStatus = MutableStateFlow(TripLiveStatus.CONNECTING)
    val status = mutableStatus.asStateFlow()

    suspend fun run(tripId: String, refresh: suspend () -> Unit): Unit = coroutineScope {
        mutableStatus.value = TripLiveStatus.CONNECTING
        val changes = Channel<Unit>(Channel.CONFLATED)
        // Verify current data immediately, including when a foreground reconnect fails.
        changes.trySend(Unit)
        launch {
            var backoff = 1_000L
            while (currentCoroutineContext().isActive) {
                val started = TimeSource.Monotonic.markNow()
                try {
                    source.connect(tripId) {
                        mutableStatus.value = TripLiveStatus.LIVE
                        changes.trySend(Unit)
                    }
                } catch (cancelled: CancellationException) { throw cancelled
                } catch (_: Exception) { /* REST refresh below also checks deletion, revocation and session expiry. */ }
                mutableStatus.value = TripLiveStatus.RECONNECTING
                changes.trySend(Unit)
                if (started.elapsedNow().inWholeSeconds >= 30) backoff = 1_000L
                delay(backoff + Random.nextLong(0, backoff / 4 + 1))
                backoff = (backoff * 2).coerceAtMost(30_000L)
            }
        }
        try {
            for (ignored in changes) {
                delay(300)
                // Drain the coalesced burst before reading, so events during the read remain pending.
                changes.tryReceive()
                refresh()
            }
        } finally { changes.close() }
    }
}
