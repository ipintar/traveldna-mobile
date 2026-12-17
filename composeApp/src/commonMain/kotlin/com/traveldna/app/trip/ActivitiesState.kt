package com.traveldna.app.trip

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex

data class ActivitiesUiState(
    val items: List<TripActivity> = emptyList(),
    val page: Int = -1,
    val hasNext: Boolean = false,
    val hasLoaded: Boolean = false,
    val isLoading: Boolean = false,
    val isSaving: Boolean = false,
    val notFound: Boolean = false,
    val error: String? = null,
    val failedPage: Int? = null,
    val saveError: String? = null,
    val needsSaveReview: Boolean = false,
    val message: String? = null,
)

class ActivitiesState(private val api: TripsApi, private val tripId: String, private val date: String) {
    private val mutableState = MutableStateFlow(ActivitiesUiState())
    private val operation = Mutex()
    val state = mutableState.asStateFlow()

    suspend fun refresh() {
        if (!operation.tryLock()) return
        try { fetchPage(0) } finally { operation.unlock() }
    }

    suspend fun loadMore() {
        if (!state.value.hasLoaded || !state.value.hasNext || state.value.failedPage != null || state.value.notFound || !operation.tryLock()) return
        try { fetchPage(state.value.page + 1) } finally { operation.unlock() }
    }

    suspend fun retry() {
        val page = state.value.failedPage ?: return
        if (!operation.tryLock()) return
        try { fetchPage(page) } finally { operation.unlock() }
    }

    private suspend fun fetchPage(page: Int) {
        mutableState.update { it.copy(isLoading = true, error = null, failedPage = null) }
        try {
            val response = api.getActivities(tripId, date, page)
            require(response.page == page && response.items.all { it.date == date })
            mutableState.update {
                it.copy(
                    items = (if (page == 0) response.items else it.items + response.items).distinctBy(TripActivity::id),
                    page = response.page, hasNext = response.hasNext, hasLoaded = true, notFound = false,
                    needsSaveReview = if (page == 0) false else it.needsSaveReview,
                    saveError = if (page == 0) null else it.saveError,
                )
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: TripNotFoundException) {
            mutableState.update { it.copy(items = emptyList(), hasNext = false, notFound = true) }
        } catch (error: Exception) {
            mutableState.update { it.copy(failedPage = page, error = (error as? TripApiException)?.message
                ?: "Could not load activities. Check your connection and try again.") }
        } finally {
            mutableState.update { it.copy(isLoading = false) }
        }
    }

    suspend fun create(name: String, startTime: String, notes: String): Boolean {
        if (!validateActivityForm(name, startTime, notes).isValid) return false
        return mutate("Activity saved.") {
            api.createActivity(tripId, request(name, startTime, notes))
        }
    }

    suspend fun update(id: String, name: String, startTime: String, notes: String): Boolean {
        if (!validateActivityForm(name, startTime, notes).isValid) return false
        return mutate("Activity updated.") {
            val updated = api.updateActivity(tripId, id, request(name, startTime, notes))
            mutableState.update { current ->
                current.copy(items = current.items.map { if (it.id == id) updated else it }
                    .sortedWith(compareBy(TripActivity::startTime, TripActivity::id)))
            }
        }
    }

    suspend fun delete(id: String): Boolean = mutate("Activity deleted.") {
        api.deleteActivity(tripId, id)
        mutableState.update { current -> current.copy(items = current.items.filterNot { it.id == id }) }
    }

    private fun request(name: String, startTime: String, notes: String) =
        CreateActivityRequest(date, name.trim(), startTime.trim(), notes.trim().ifBlank { null })

    private suspend fun mutate(message: String, action: suspend () -> Unit): Boolean {
        if (!state.value.hasLoaded || state.value.notFound || state.value.needsSaveReview
            || !operation.tryLock()) return false
        mutableState.update { it.copy(isSaving = true, saveError = null, message = null) }
        try {
            action()
            mutableState.update { it.copy(message = message) }
            fetchPage(0)
            return true
        } catch (cancelled: CancellationException) {
            mutableState.update { it.copy(
                saveError = "The change was interrupted. Refresh and check the timeline before submitting again.",
                needsSaveReview = true,
            ) }
            throw cancelled
        } catch (_: TripNotFoundException) {
            mutableState.update { it.copy(notFound = true, items = emptyList(), hasNext = false) }
        } catch (_: ActivityNotFoundException) {
            fetchPage(0)
            mutableState.update { it.copy(saveError = "Activity no longer exists. Cancel editing and check the timeline.") }
        } catch (error: ActivityValidationException) {
            mutableState.update { it.copy(saveError = error.message) }
        } catch (_: Exception) {
            mutableState.update { it.copy(
                saveError = "Could not confirm the change. Refresh and check the timeline before submitting again.",
                needsSaveReview = true,
            ) }
        } finally {
            mutableState.update { it.copy(isSaving = false) }
            operation.unlock()
        }
        return false
    }
}
