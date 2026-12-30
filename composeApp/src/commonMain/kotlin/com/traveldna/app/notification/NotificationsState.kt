package com.traveldna.app.notification

import com.traveldna.app.trip.TripsApi
import com.traveldna.app.trip.TripApiException
import com.traveldna.app.trip.TripNotFoundException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.datetime.LocalDate

data class NotificationsUiState(val items: List<TripNotification> = emptyList(), val unreadCount: Long = 0,
    val page: Int = 0, val hasNext: Boolean = false, val totalElements: Long = 0,
    val unreadOnly: Boolean = true, val busy: Boolean = false, val loaded: Boolean = false, val error: String? = null)

class NotificationsState(private val api: TripsApi) {
    private val mutableState = MutableStateFlow(NotificationsUiState())
    val state = mutableState.asStateFlow()
    private val operation = Mutex()

    suspend fun refreshCount() = operation.withLock {
        perform { mutableState.value = state.value.copy(unreadCount = api.getUnreadNotifications().unreadCount.coerceAtLeast(0)) }
    }

    suspend fun loadPage(page: Int = 0) = operation.withLock { perform { fetchPage(page.coerceAtLeast(0)) } }

    suspend fun selectFilter(unreadOnly: Boolean) = operation.withLock {
        if (state.value.unreadOnly != unreadOnly) {
            mutableState.value = state.value.copy(unreadOnly = unreadOnly, items = emptyList(), page = 0,
                hasNext = false, totalElements = 0, loaded = false)
            perform { fetchPage(0) }
        }
    }

    private suspend fun fetchPage(page: Int) {
        val result = api.getNotifications(page, state.value.unreadOnly)
        require(result.page == page && result.size in 1..100 && result.items.size <= result.size && result.unreadCount >= 0)
        require(result.items.distinctBy { it.id }.size == result.items.size && result.items.all {
            it.id > 0 && it.tripId.isNotBlank() && runCatching { LocalDate.parse(it.targetDate) }.isSuccess
        })
        if (page > 0 && result.items.isEmpty()) { fetchPage(0); return }
        // Retain one page only, regardless of inbox size.
        mutableState.value = state.value.copy(items = result.items, unreadCount = result.unreadCount, page = page,
            hasNext = result.hasNext, totalElements = result.totalElements, loaded = true)
    }

    suspend fun open(item: TripNotification): NotificationDestination? = operation.withLock {
        val current = state.value.items.find { it.id == item.id } ?: return@withLock null
        var destination: NotificationDestination? = null
        perform {
            val wasRead = current.read
            val updated = api.readNotification(item.id)
            require(updated.id == item.id && updated.read && updated.tripId.isNotBlank())
            LocalDate.parse(updated.targetDate)
            mutableState.value = state.value.copy(items = if (state.value.unreadOnly) state.value.items.filterNot { it.id == updated.id }
                    else state.value.items.map { if (it.id == updated.id) updated else it },
                totalElements = (state.value.totalElements - if (state.value.unreadOnly && !wasRead) 1 else 0).coerceAtLeast(0),
                unreadCount = (state.value.unreadCount - if (wasRead) 0 else 1).coerceAtLeast(0))
            destination = NotificationDestination(updated.id, updated.tripId, updated.targetDate, updated.activityId)
        }
        destination
    }

    suspend fun dismiss(item: TripNotification) = operation.withLock {
        perform { api.dismissNotification(item.id); fetchPage(0) }
    }

    private suspend fun perform(block: suspend () -> Unit) {
        mutableState.value = state.value.copy(busy = true, error = null)
        try { block()
        } catch (cancelled: CancellationException) { throw cancelled
        } catch (_: TripNotFoundException) {
            mutableState.value = state.value.copy(items = emptyList(), loaded = false,
                error = "This notification is no longer available. Refresh your notifications.")
            try { mutableState.value = state.value.copy(unreadCount = api.getUnreadNotifications().unreadCount) }
            catch (cancelled: CancellationException) { throw cancelled } catch (_: Exception) {}
        } catch (error: Exception) {
            mutableState.value = state.value.copy(error = (error as? TripApiException)?.message ?: "Could not load notifications. Please refresh.")
        } finally { mutableState.value = state.value.copy(busy = false) }
    }
}
