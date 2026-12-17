package com.traveldna.app.trip

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

data class TripsUiState(
    val trips: List<Trip> = emptyList(),
    val hasLoaded: Boolean = false,
    val isLoading: Boolean = false,
    val isSaving: Boolean = false,
    val loadError: String? = null,
    val saveError: String? = null,
)

class TripsState(private val api: TripsApi) {
    private val mutableState = MutableStateFlow(TripsUiState())
    private val removedDuringRefresh = mutableSetOf<String>()
    val state = mutableState.asStateFlow()

    suspend fun refresh() {
        if (state.value.isLoading || state.value.isSaving) return
        removedDuringRefresh.clear()
        mutableState.update { it.copy(isLoading = true, loadError = null) }
        try {
            val trips = api.getTrips()
            mutableState.update { it.copy(trips = trips.filterNot { trip -> trip.id in removedDuringRefresh }, hasLoaded = true) }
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
