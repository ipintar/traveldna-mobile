package com.traveldna.app.trip

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.serialization.Serializable

@Serializable
data class ActivityMapPoint(val id: String, val name: String, val startTime: String,
    val durationMinutes: Int? = null, val placeName: String, val address: String,
    val latitude: Double, val longitude: Double)

@Serializable
data class ActivityMapPage(val date: String, val items: List<ActivityMapPoint>, val page: Int,
    val size: Int, val hasNext: Boolean)

internal const val maxActivityMapPoints = 500

data class ActivityMapUiState(
    val items: List<ActivityMapPoint> = emptyList(), val page: Int = -1,
    val hasNext: Boolean = false, val hasLoaded: Boolean = false, val isLoading: Boolean = false,
    val error: String? = null, val notFound: Boolean = false,
) {
    val atLimit: Boolean get() = items.size >= maxActivityMapPoints
}

class ActivityMapState(private val api: TripsApi, private val tripId: String, private val date: String) {
    private val mutableState = MutableStateFlow(ActivityMapUiState())
    private val operation = Mutex()
    val state = mutableState.asStateFlow()

    // Drop old markers immediately on refresh so deleted/moved locations cannot look current.
    suspend fun refresh() = load(0)

    suspend fun loadMore() {
        val current = state.value
        if (current.hasLoaded && current.hasNext && !current.atLimit) load(current.page + 1)
    }

    private suspend fun load(page: Int) {
        if (!operation.tryLock()) return
        if (page == 0) mutableState.value = ActivityMapUiState(isLoading = true)
        else mutableState.update { it.copy(isLoading = true, error = null) }
        try {
            val result = api.getActivityMap(tripId, date, page)
            require(result.date == date && result.page == page && result.size == 100 && result.items.size <= 100)
            require(!result.hasNext || result.items.isNotEmpty())
            require(result.items.all {
                it.id.isNotBlank() && it.name.isNotBlank() && it.placeName.isNotBlank() &&
                    it.latitude.isFinite() && it.latitude in -90.0..90.0 &&
                    it.longitude.isFinite() && it.longitude in -180.0..180.0 &&
                    validActivityDuration(it.durationMinutes) && validateActivityForm(it.name, it.startTime, "").isValid
            })
            mutableState.update {
                it.copy(items = (it.items + result.items).distinctBy(ActivityMapPoint::id).take(maxActivityMapPoints),
                    page = page, hasNext = result.hasNext, hasLoaded = true)
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: TripNotFoundException) {
            mutableState.value = ActivityMapUiState(notFound = true)
        } catch (_: Exception) {
            mutableState.update { it.copy(error = "Could not load activity locations. Check your connection and try again.") }
        } finally {
            mutableState.update { it.copy(isLoading = false) }
            operation.unlock()
        }
    }
}
