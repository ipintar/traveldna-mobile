package com.traveldna.app.trip

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.first

data class TripsUiState(
    val trips: List<Trip> = emptyList(),
    val hasLoaded: Boolean = false,
    val isLoading: Boolean = false,
    val isSaving: Boolean = false,
    val loadError: String? = null,
    val saveError: String? = null,
    val page: Int = -1,
    val hasNext: Boolean = false,
    val totalElements: Long = 0,
)

class TripsState(private val api: TripsApi, val scope: TripScope = TripScope.OWNED) {
    private val mutableState = MutableStateFlow(TripsUiState())
    private val removedDuringRefresh = mutableSetOf<String>()
    val state = mutableState.asStateFlow()

    suspend fun refresh() {
        if (state.value.isLoading || state.value.isSaving) return
        fetchPage(0)
    }

    suspend fun refreshLive() {
        // A notification arriving during a load/save must not be silently dropped.
        while (true) {
            state.first { !it.isLoading && !it.isSaving }
            if (state.value.isLoading || state.value.isSaving) continue
            fetchPage(0)
            return
        }
    }

    suspend fun loadMore() {
        if (state.value.isLoading || state.value.isSaving || !state.value.hasNext) return
        fetchPage(state.value.page + 1)
    }

    private suspend fun fetchPage(page: Int) {
        removedDuringRefresh.clear()
        mutableState.update { it.copy(isLoading = true, loadError = null) }
        try {
            val result = api.getTripPage(page, scope)
            require(result.page == page && result.items.size <= 100 && result.size in 1..100)
            require(result.items.all { if (scope == TripScope.SHARED) it.access != TripRole.OWNER else it.access == TripRole.OWNER })
            mutableState.update { it.copy(trips = ((if (page == 0) emptyList() else it.trips) + result.items)
                .filterNot { trip -> trip.id in removedDuringRefresh }.distinctBy(Trip::id), hasLoaded = true,
                page = page, hasNext = result.hasNext, totalElements = result.totalElements) }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            mutableState.update {
                it.copy(loadError = (error as? TripApiException)?.message
                    ?: "Could not reach the server. Check your connection and try again.")
            }
        } finally {
            removedDuringRefresh.clear()
            mutableState.update { it.copy(isLoading = false) }
        }
    }

    fun clearSaveError() {
        mutableState.update { it.copy(saveError = null) }
    }

    fun applyUpdatedTrip(trip: Trip) {
        mutableState.update { current ->
            current.copy(trips = current.trips.map { if (it.id == trip.id) trip else it }
                .sortedWith(compareBy(Trip::startDate, Trip::name, Trip::id)))
        }
    }

    fun removeTrip(id: String) {
        if (state.value.isLoading) removedDuringRefresh += id
        mutableState.update { it.copy(trips = it.trips.filterNot { trip -> trip.id == id }) }
    }

    suspend fun create(name: String, startDate: String, endDate: String): Boolean {
        if (scope != TripScope.OWNED) return false
        if (state.value.isSaving || state.value.isLoading || !state.value.hasLoaded) return false
        if (!validateTripForm(name, startDate, endDate).isValid) return false
        mutableState.update { it.copy(isSaving = true, saveError = null) }
        try {
            val trip = api.createTrip(CreateTripRequest(name.trim(), startDate, endDate))
            mutableState.update {
                it.copy(trips = (it.trips + trip).distinctBy(Trip::id)
                    .sortedWith(compareBy(Trip::startDate, Trip::name, Trip::id)))
            }
            return true
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            mutableState.update {
                it.copy(saveError = (error as? TripApiException)?.message
                    ?: "Could not confirm the save. Refresh the list before trying again.")
            }
            return false
        } finally {
            mutableState.update { it.copy(isSaving = false) }
        }
    }
}
