package com.traveldna.app.trip

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.datetime.LocalDate
import kotlinx.serialization.Serializable

@Serializable
data class ActivityOverlapRequest(val date: String, val startTime: String, val durationMinutes: Int?, val excludeActivityId: String? = null)

@Serializable
data class ActivityOverlap(val id: String, val date: String, val name: String, val startTime: String, val durationMinutes: Int)

@Serializable
data class ActivityOverlaps(val items: List<ActivityOverlap>, val hasMore: Boolean)

data class ActivityOverlapUiState(
    val request: ActivityOverlapRequest? = null,
    val items: List<ActivityOverlap> = emptyList(),
    val hasMore: Boolean = false,
    val isLoading: Boolean = false,
    val checked: Boolean = false,
    val error: String? = null,
)

class ActivityOverlapState(private val api: TripsApi, private val tripId: String, private val scope: CoroutineScope) {
    private val mutableState = MutableStateFlow(ActivityOverlapUiState())
    val state = mutableState.asStateFlow()
    private var job: Job? = null
    private var revision = 0L

    fun check(request: ActivityOverlapRequest?) {
        val current = ++revision
        job?.cancel()
        mutableState.value = ActivityOverlapUiState(request = request, isLoading = request != null)
        if (request == null) return
        job = scope.launch {
            delay(500)
            try {
                val response = api.checkActivityOverlaps(tripId, request)
                require(response.items.size <= 5 && (!response.hasMore || response.items.size == 5))
                require(response.items.map { it.id }.distinct().size == response.items.size)
                require(response.items.all { it.id != request.excludeActivityId && it.name.isNotBlank()
                    && activityEndTime(it.startTime, it.durationMinutes) != null && runCatching { LocalDate.parse(it.date) }.isSuccess })
                if (current == revision) mutableState.value = ActivityOverlapUiState(request = request,
                    items = response.items, hasMore = response.hasMore, checked = true)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                if (current == revision) mutableState.value = ActivityOverlapUiState(request = request,
                    error = "Could not check overlaps. Retry, or save without checking.")
            }
        }
    }
}
