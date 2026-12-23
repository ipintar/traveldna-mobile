package com.traveldna.app.trip

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable

@Serializable
data class ActivityPredecessorRequest(val date: String, val startTime: String, val excludeActivityId: String? = null)

@Serializable
data class ActivityPredecessor(val previous: ActivityMapPoint? = null, val ambiguous: Boolean = false)

data class ActivityPredecessorUiState(val request: ActivityPredecessorRequest? = null,
    val result: ActivityPredecessor? = null, val isLoading: Boolean = false, val error: String? = null)

class ActivityPredecessorState(private val api: TripsApi, private val tripId: String, private val scope: CoroutineScope) {
    private val mutableState = MutableStateFlow(ActivityPredecessorUiState())
    val state = mutableState.asStateFlow()
    private var job: Job? = null
    private var revision = 0L

    fun check(request: ActivityPredecessorRequest?) {
        val current = ++revision
        job?.cancel()
        mutableState.value = ActivityPredecessorUiState(request = request, isLoading = request != null)
        if (request == null) return
        job = scope.launch {
            delay(400)
            try {
                val response = api.getActivityPredecessor(tripId, request)
                require(!response.ambiguous || response.previous == null)
                response.previous?.let { require(it.id.isNotBlank() && it.id != request.excludeActivityId && it.name.isNotBlank()) }
                if (current == revision) mutableState.value = ActivityPredecessorUiState(request, response)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                if (current == revision) mutableState.value = ActivityPredecessorUiState(request = request,
                    error = "Could not check the previous activity. Retry or save without changing travel.")
            }
        }
    }
}

internal fun savedIncomingMode(previous: ActivityMapPoint, editingId: String?): TransportMode? =
    previous.transportMode.takeIf { editingId != null && previous.targetActivityId == editingId }
