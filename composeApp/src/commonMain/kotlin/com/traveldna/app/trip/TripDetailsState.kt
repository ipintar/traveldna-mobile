package com.traveldna.app.trip

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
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

data class TripDeleteUiState(
    val isDeleting: Boolean = false,
    val isChecking: Boolean = false,
    val needsReview: Boolean = false,
    val isGone: Boolean = false,
    val error: String? = null,
)

data class TripDuplicateUiState(val isSaving: Boolean = false, val needsReview: Boolean = false,
    val error: String? = null, val copy: Trip? = null)

class TripDetailsState(private val api: TripsApi, private val tripId: String) {
    private val mutableState = MutableStateFlow<TripDetailsUiState>(TripDetailsUiState.Idle)
    private val loading = Mutex()
    val state = mutableState.asStateFlow()
    private val mutableLiveRevision = MutableStateFlow(0L)
    val liveRevision = mutableLiveRevision.asStateFlow()

    suspend fun refreshLive(): Trip? {
        val before = state.value
        if (before is TripDetailsUiState.NotFound) return null
        return try {
            // Do not hold the write mutex during a background read or replace a newer local result.
            val trip = api.getTrip(tripId)
            loading.withLock {
                if (state.value !== before) return@withLock null
                mutableState.value = ready(trip)
                mutableLiveRevision.value++
                trip
            }
        } catch (cancelled: CancellationException) { throw cancelled
        } catch (_: TripNotFoundException) {
            loading.withLock { if (state.value === before) markUnavailable() }; null
        } catch (_: Exception) {
            // Keep the last readable plan on transient failures; manual refresh remains available.
            null
        }
    }
    private val mutableEditState = MutableStateFlow(TripEditUiState())
    val editState = mutableEditState.asStateFlow()
    private val mutableDeleteState = MutableStateFlow(TripDeleteUiState())
    val deleteState = mutableDeleteState.asStateFlow()
    private val mutableDuplicateState = MutableStateFlow(TripDuplicateUiState())
    val duplicateState = mutableDuplicateState.asStateFlow()

    suspend fun duplicate(name: String, startDate: String): Trip? {
        val source = (state.value as? TripDetailsUiState.Ready)?.trip ?: return null
        if (source.access != TripRole.OWNER) return null
        val end = duplicateTripEndDate(source, startDate) ?: return null
        if (!validateTripForm(name, startDate, end).isValid || editState.value.needsReview || deleteState.value.needsReview
            || duplicateState.value.needsReview || duplicateState.value.copy != null || !loading.tryLock()) return null
        mutableDuplicateState.update { it.copy(isSaving = true, error = null) }
        try {
            val copied = api.duplicateTrip(tripId, DuplicateTripRequest(name.trim(), startDate))
            require(copied.id.isNotBlank() && copied.id != tripId)
            TripDays(LocalDate.parse(copied.startDate), LocalDate.parse(copied.endDate))
            mutableDuplicateState.update { it.copy(copy = copied) }
            return copied
        } catch (cancelled: CancellationException) {
            mutableDuplicateState.update { it.copy(needsReview = true, error = "The copy was interrupted. Check My trips before trying again.") }
            throw cancelled
        } catch (_: TripNotFoundException) {
            mutableState.value = TripDetailsUiState.NotFound
        } catch (error: TripValidationException) {
            mutableDuplicateState.update { it.copy(error = error.message) }
        } catch (_: Exception) {
            mutableDuplicateState.update { it.copy(needsReview = true, error = "Could not confirm the copy. Check My trips before trying again.") }
        } finally { mutableDuplicateState.update { it.copy(isSaving = false) }; loading.unlock() }
        return null
    }

    suspend fun delete(): Boolean {
        if ((state.value as? TripDetailsUiState.Ready)?.trip?.access != TripRole.OWNER || deleteState.value.needsReview
            || deleteState.value.isGone || !loading.tryLock()) return false
        mutableDeleteState.update { it.copy(isDeleting = true, error = null) }
        try {
            api.deleteTrip(tripId)
            markGone()
            return true
        } catch (cancelled: CancellationException) {
            mutableDeleteState.update { it.copy(needsReview = true,
                error = "The deletion was interrupted. Check whether the trip still exists before trying again.") }
            throw cancelled
        } catch (_: TripNotFoundException) {
            markGone()
            return true
        } catch (_: Exception) {
            mutableDeleteState.update { it.copy(needsReview = true,
                error = "Could not confirm the deletion. Check whether the trip still exists before trying again.") }
        } finally {
            mutableDeleteState.update { it.copy(isDeleting = false) }
            loading.unlock()
        }
        return false
    }

    suspend fun checkDeletion(): Boolean {
        if (deleteState.value.isGone) return true
        if (!loading.tryLock()) return false
        mutableDeleteState.update { it.copy(isChecking = true, error = null) }
        try {
            val trip = api.getTrip(tripId)
            mutableState.value = ready(trip)
            mutableDeleteState.update { it.copy(needsReview = false,
                error = "The trip still exists. You can confirm deletion again or cancel.") }
        } catch (cancelled: CancellationException) {
            mutableDeleteState.update { it.copy(needsReview = true) }
            throw cancelled
        } catch (_: TripNotFoundException) {
            markGone()
            return true
        } catch (_: Exception) {
            mutableDeleteState.update { it.copy(needsReview = true,
                error = "Could not check the trip. Check your connection and try again.") }
        } finally {
            mutableDeleteState.update { it.copy(isChecking = false) }
            loading.unlock()
        }
        return false
    }

    private fun markGone() {
        mutableState.value = TripDetailsUiState.NotFound
        mutableDeleteState.update { it.copy(isGone = true, needsReview = false, error = null) }
    }

    fun clearEditError() {
        mutableEditState.update { if (it.needsReview) it else it.copy(error = null) }
    }

    suspend fun update(name: String, startDate: String, endDate: String): Trip? {
        if ((state.value as? TripDetailsUiState.Ready)?.trip?.access?.canEditPlan != true) return null
        if (!validateTripForm(name, startDate, endDate).isValid || state.value !is TripDetailsUiState.Ready
            || editState.value.needsReview || deleteState.value.needsReview || deleteState.value.isGone || !loading.tryLock()) return null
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

    fun markUnavailable() { mutableState.value = TripDetailsUiState.NotFound }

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
