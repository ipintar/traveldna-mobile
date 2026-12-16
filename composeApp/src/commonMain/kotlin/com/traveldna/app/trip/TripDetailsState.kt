package com.traveldna.app.trip

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.datetime.LocalDate

sealed interface TripDetailsUiState {
    data object Idle : TripDetailsUiState
    data object Loading : TripDetailsUiState
    data class Ready(val trip: Trip, val days: TripDays) : TripDetailsUiState
    data object NotFound : TripDetailsUiState
    data class Error(val message: String) : TripDetailsUiState
}

class TripDetailsState(private val api: TripsApi, private val tripId: String) {
    private val mutableState = MutableStateFlow<TripDetailsUiState>(TripDetailsUiState.Idle)
    private val loading = Mutex()
    val state = mutableState.asStateFlow()

    suspend fun load() {
        if (!loading.tryLock()) return
        mutableState.value = TripDetailsUiState.Loading
        try {
            val trip = api.getTrip(tripId)
            val days = TripDays(LocalDate.parse(trip.startDate), LocalDate.parse(trip.endDate))
            mutableState.value = TripDetailsUiState.Ready(trip, days)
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
