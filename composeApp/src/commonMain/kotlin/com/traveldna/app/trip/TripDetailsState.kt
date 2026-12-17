package com.traveldna.app.trip

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.datetime.LocalDate

sealed interface TripDetailsUiState {
    data object Idle : TripDetailsUiState
    data object Loading : TripDetailsUiState
    data class Ready(val trip: Trip, val days: TripDays) : TripDetailsUiState
    data object NotFound : TripDetailsUiState
    data class Error(val message: String) : TripDetailsUiState
}

data class TripEditUiState(
    val isSaving: Boolean = false,
    val isRefreshing: Boolean = false,
    val error: String? = null,
    val needsReview: Boolean = false,
)

class TripDetailsState(private val api: TripsApi, private val tripId: String) {
    private val mutableState = MutableStateFlow<TripDetailsUiState>(TripDetailsUiState.Idle)
    private val loading = Mutex()
    val state = mutableState.asStateFlow()
    private val mutableEditState = MutableStateFlow(TripEditUiState())
    val editState = mutableEditState.asStateFlow()

    fun clearEditError() {
        mutableEditState.update { if (it.needsReview) it else it.copy(error = null) }
    }

    suspend fun update(name: String, startDate: String, endDate: String): Trip? {
        if (!validateTripForm(name, startDate, endDate).isValid || state.value !is TripDetailsUiState.Ready
            || editState.value.needsReview || !loading.tryLock()) return null
        mutableEditState.update { it.copy(isSaving = true, error = null) }
        try {
            val trip = api.updateTrip(tripId, CreateTripRequest(name.trim(), startDate, endDate))
            mutableState.value = ready(trip)
            return trip
        } catch (cancelled: CancellationException) {
            mutableEditState.update { it.copy(needsReview = true, error = "The update was interrupted. Refresh and check the trip before saving again.") }
            throw cancelled
        } catch (_: TripNotFoundException) {
            mutableState.value = TripDetailsUiState.NotFound
        } catch (error: TripValidationException) {
            mutableEditState.update { it.copy(error = error.message) }
        } catch (error: TripDateConflictException) {
            mutableEditState.update { it.copy(error = error.message) }
        } catch (_: Exception) {
            mutableEditState.update { it.copy(needsReview = true,
                error = "Could not confirm the update. Refresh and check the trip before saving again.") }
        } finally {
            mutableEditState.update { it.copy(isSaving = false) }
            loading.unlock()
        }
        return null
    }

    suspend fun refreshForReview(): Trip? {
        if (!loading.tryLock()) return null
        mutableEditState.update { it.copy(isRefreshing = true, error = null) }
        try {
            val trip = api.getTrip(tripId)
            mutableState.value = ready(trip)
            mutableEditState.update { it.copy(needsReview = false) }
            return trip
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: TripNotFoundException) {
            mutableState.value = TripDetailsUiState.NotFound
        } catch (_: Exception) {
            mutableEditState.update { it.copy(error = "Could not refresh the trip. Check your connection and try again.") }
        } finally {
            mutableEditState.update { it.copy(isRefreshing = false) }
            loading.unlock()
        }
        return null
    }

    private fun ready(trip: Trip): TripDetailsUiState.Ready {
        require(trip.id == tripId)
        return TripDetailsUiState.Ready(trip, TripDays(LocalDate.parse(trip.startDate), LocalDate.parse(trip.endDate)))
    }

    suspend fun load() {
        if (!loading.tryLock()) return
        mutableState.value = TripDetailsUiState.Loading
        try {
            val trip = api.getTrip(tripId)
            mutableState.value = ready(trip)
        } catch (cancelled: CancellationException) {
            mutableState.value = TripDetailsUiState.Idle
            throw cancelled
        } catch (_: TripNotFoundException) {
            mutableState.value = TripDetailsUiState.NotFound
        } catch (error: Exception) {
            mutableState.value = TripDetailsUiState.Error(
                (error as? TripApiException)?.message
                    ?: "Could not load this trip. Check your connection and try again."
            )
        } finally {
            loading.unlock()
        }
    }
}
