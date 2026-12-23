package com.traveldna.app.trip

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.datetime.LocalDate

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
    val reviewedActivity: TripActivity? = null,
    val reviewedActivityMissing: Boolean = false,
    val mapRevision: Long = 0,
)

class ActivitiesState(private val api: TripsApi, private val tripId: String, private val date: String) {
    private val mutableState = MutableStateFlow(ActivitiesUiState())
    private val operation = Mutex()
    private var pendingUpdateId: String? = null
    val state = mutableState.asStateFlow()

    fun clearReview() {
        mutableState.update { if (it.needsSaveReview) it else it.copy(reviewedActivity = null,
            reviewedActivityMissing = false, saveError = null) }
    }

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
            require(response.page == page && response.items.all { it.date == date && validActivityLocation(it.location) && validActivityDuration(it.durationMinutes) && validActivityLink(it.link) })
            mutableState.update {
                it.copy(
                    items = (if (page == 0) response.items else it.items + response.items).distinctBy(TripActivity::id),
                    page = response.page, hasNext = response.hasNext, hasLoaded = true, notFound = false,
                    mapRevision = if (page == 0) it.mapRevision + 1 else it.mapRevision,
                    needsSaveReview = if (page == 0 && pendingUpdateId == null) false else it.needsSaveReview,
                    saveError = if (page == 0 && pendingUpdateId == null) null else it.saveError,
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

    suspend fun create(name: String, startTime: String, notes: String, location: ActivityLocation? = null,
        durationMinutes: Int? = null, category: ActivityCategory? = null, link: String? = null,
        incomingConnection: IncomingActivityConnection? = null): Boolean {
        if (!validateActivityForm(name, startTime, notes).isValid || !validActivityLocation(location) || !validActivityDuration(durationMinutes) || !validActivityLink(link)) return false
        return mutate("Activity saved.") {
            api.createActivity(tripId, request(name, startTime, notes, location, durationMinutes, category, link, incomingConnection))
        }
    }

    suspend fun update(id: String, name: String, startTime: String, notes: String, targetDate: String = date, location: ActivityLocation? = null,
        durationMinutes: Int? = null, category: ActivityCategory? = null, link: String? = null,
        incomingConnection: IncomingActivityConnection? = null): Boolean {
        if (!validateActivityForm(name, startTime, notes).isValid || !validActivityLocation(location) || !validActivityDuration(durationMinutes) || !validActivityLink(link)) return false
        if (runCatching { LocalDate.parse(targetDate).toString() }.getOrNull() != targetDate) return false
        return mutate(if (targetDate == date) "Activity updated." else "Activity moved.", refreshAfter = targetDate == date,
            updateId = id) {
            val updated = api.updateActivity(tripId, id, request(name, startTime, notes, location, durationMinutes, category, link, incomingConnection).copy(date = targetDate))
            require(updated.id == id && updated.date == targetDate && validActivityLocation(updated.location) && validActivityDuration(updated.durationMinutes) && validActivityLink(updated.link))
            mutableState.update { current ->
                if (targetDate == date) current.copy(items = current.items.map { if (it.id == id) updated else it }
                    .sortedWith(compareBy(TripActivity::startTime, TripActivity::id)))
                else current.copy(items = current.items.filterNot { it.id == id }, hasLoaded = false,
                    page = -1, hasNext = false, error = null, failedPage = null)
            }
        }
    }

    suspend fun reviewActivity(id: String): TripActivity? {
        if (pendingUpdateId != null && pendingUpdateId != id) return null
        if (!operation.tryLock()) return null
        mutableState.update { it.copy(isLoading = true, saveError = null, reviewedActivity = null, reviewedActivityMissing = false) }
        try {
            val activity = api.getActivity(tripId, id)
            require(activity.id == id && validActivityLocation(activity.location) && validActivityDuration(activity.durationMinutes) && validActivityLink(activity.link))
            LocalDate.parse(activity.date)
            pendingUpdateId = null
            mutableState.update { it.copy(needsSaveReview = false, reviewedActivity = activity) }
            return activity
        } catch (cancelled: CancellationException) {
            mutableState.update { it.copy(needsSaveReview = true) }
            throw cancelled
        } catch (_: ActivityNotFoundException) {
            pendingUpdateId = null
            mutableState.update { it.copy(needsSaveReview = false, reviewedActivityMissing = true,
                saveError = "Activity no longer exists. Close the form and refresh the timeline.") }
        } catch (_: Exception) {
            mutableState.update { it.copy(needsSaveReview = true,
                saveError = "Could not check the saved activity. Check your connection and try again.") }
        } finally {
            mutableState.update { it.copy(isLoading = false) }
            operation.unlock()
        }
        return null
    }

    suspend fun delete(id: String): Boolean = mutate("Activity deleted.") {
        api.deleteActivity(tripId, id)
        mutableState.update { current -> current.copy(items = current.items.filterNot { it.id == id }) }
    }

    private fun request(name: String, startTime: String, notes: String, location: ActivityLocation?,
        durationMinutes: Int?, category: ActivityCategory?, link: String?, incomingConnection: IncomingActivityConnection?) =
        CreateActivityRequest(date, name.trim(), startTime.trim(), notes.trim().ifBlank { null }, location, durationMinutes, category, normalizedActivityLink(link), incomingConnection)

    private suspend fun mutate(message: String, refreshAfter: Boolean = true, updateId: String? = null,
        action: suspend () -> Unit): Boolean {
        if (!state.value.hasLoaded || state.value.notFound || state.value.needsSaveReview
            || !operation.tryLock()) return false
        mutableState.update { it.copy(isSaving = true, saveError = null, message = null,
            reviewedActivity = null, reviewedActivityMissing = false) }
        try {
            action()
            pendingUpdateId = null
            mutableState.update { it.copy(message = message, mapRevision = it.mapRevision + 1) }
            if (refreshAfter) fetchPage(0)
            return true
        } catch (cancelled: CancellationException) {
            pendingUpdateId = updateId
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
        } catch (error: ActivityOrderConflictException) {
            mutableState.update { it.copy(saveError = error.message) }
        } catch (_: Exception) {
            pendingUpdateId = updateId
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
