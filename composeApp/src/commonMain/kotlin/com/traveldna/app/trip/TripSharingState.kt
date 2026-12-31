package com.traveldna.app.trip

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

internal fun validInvitationCode(value: String) = Regex("[A-Za-z0-9_-]{43}").matches(value.trim())
internal fun validGroupName(value: String) = value.trim().length in 1..80 && value.none { it.code < 32 || it.code == 127 }

data class TripSharingUiState(val busy: Boolean = false, val invitation: TripInvitation? = null,
    val stopped: Boolean = false, val error: String? = null, val group: TripGroupPage? = null,
    val unavailable: Boolean = false, val left: Boolean = false, val message: String? = null)

class TripSharingState(private val api: TripsApi, private val trip: Trip) {
    private val mutableState = MutableStateFlow(TripSharingUiState())
    val state = mutableState.asStateFlow()

    suspend fun create() {
        if (trip.access != TripRole.OWNER || state.value.busy) return
        mutableState.value = state.value.copy(busy = true, invitation = null, error = null, stopped = false, message = null)
        try {
            val invitation = api.createTripInvitation(trip.id)
            require(validInvitationCode(invitation.code))
            mutableState.value = state.value.copy(invitation = invitation)
        } catch (cancelled: CancellationException) { throw cancelled
        } catch (error: Exception) {
            mutableState.value = state.value.copy(error = (error as? TripApiException)?.message
                ?: "Could not create an invitation. Create a new code to replace the previous one.")
        } finally { mutableState.value = mutableState.value.copy(busy = false) }
    }

    suspend fun stop() {
        if (trip.access != TripRole.OWNER || state.value.busy) return
        mutableState.value = state.value.copy(busy = true, invitation = null, error = null, message = null)
        try {
            api.stopTripSharing(trip.id)
            mutableState.value = state.value.copy(stopped = true,
                group = state.value.group?.copy(items = emptyList(), totalElements = 0, totalPages = 0, page = 0, hasNext = false))
        } catch (cancelled: CancellationException) { throw cancelled
        } catch (_: Exception) { mutableState.value = state.value.copy(error = "Could not confirm that sharing stopped. Try again.")
        } finally { mutableState.value = mutableState.value.copy(busy = false) }
    }

    suspend fun loadMembers(more: Boolean = false, previous: Boolean = false) {
        if (state.value.busy || more && state.value.group?.hasNext != true) return
        val page = if (more) state.value.group!!.page + 1 else if (previous) ((state.value.group?.page ?: 0) - 1).coerceAtLeast(0) else 0
        action { loadPage(page) }
    }

    private suspend fun loadPage(page: Int = 0) {
        val result = api.getTripGroup(trip.id, page)
        require(result.page == page && result.size in 1..100 && result.items.size <= result.size)
        require(result.owner.role == TripRole.OWNER && result.self.currentUser && result.items.all {
            it.role != TripRole.OWNER && it.userId != result.owner.userId && it.displayName.isNotBlank()
        })
        // Keep only one page in memory even for large groups.
        mutableState.value = state.value.copy(group = result)
    }

    suspend fun remove(member: TripMember) {
        if (trip.access != TripRole.OWNER || member.role == TripRole.OWNER || member.currentUser) return
        action {
            api.removeTripMember(trip.id, member.userId)
            loadPage()
            mutableState.value = state.value.copy(message = "Member removed. They need a newly created code to rejoin.")
        }
    }

    suspend fun changeRole(member: TripMember, role: TripRole) {
        if (trip.access != TripRole.OWNER || member.role == TripRole.OWNER || member.currentUser || role == TripRole.OWNER) return
        action {
            api.updateTripMemberRole(trip.id, member.userId, role)
            loadPage(state.value.group?.page ?: 0)
            mutableState.value = state.value.copy(message = "Member role updated.")
        }
    }

    suspend fun rename(name: String) {
        if (trip.access == TripRole.OWNER) return
        if (!validGroupName(name)) {
            mutableState.value = state.value.copy(error = "Use a name with 1 to 80 characters and no control characters."); return
        }
        action { api.renameTripMember(trip.id, name); loadPage() }
    }

    suspend fun leave() {
        if (trip.access == TripRole.OWNER) return
        action {
            api.leaveTripGroup(trip.id)
            mutableState.value = TripSharingUiState(left = true)
        }
    }

    private suspend fun action(block: suspend () -> Unit) {
        if (state.value.busy) return
        mutableState.value = state.value.copy(busy = true, error = null, message = null)
        try { block()
        } catch (cancelled: CancellationException) { throw cancelled
        } catch (_: TripNotFoundException) {
            mutableState.value = TripSharingUiState(unavailable = true)
        } catch (error: Exception) {
            mutableState.value = state.value.copy(error = (error as? TripApiException)?.message ?: "Could not complete the group action. Please refresh.")
        } finally { mutableState.value = state.value.copy(busy = false) }
    }
}

data class JoinTripUiState(val busy: Boolean = false, val error: String? = null)

class JoinTripState(private val api: TripsApi) {
    private val mutableState = MutableStateFlow(JoinTripUiState())
    val state = mutableState.asStateFlow()

    suspend fun join(code: String, displayName: String? = null): Trip? {
        if (state.value.busy) return null
        if (!validInvitationCode(code)) {
            mutableState.value = JoinTripUiState(error = "Paste the complete invitation code."); return null
        }
        if (displayName != null && !validGroupName(displayName)) {
            mutableState.value = JoinTripUiState(error = "Enter a name with 1 to 80 characters."); return null
        }
        mutableState.value = JoinTripUiState(busy = true)
        try {
            val trip = api.joinTrip(code, displayName)
            require(trip.access != TripRole.OWNER)
            return trip
        } catch (cancelled: CancellationException) { throw cancelled
        } catch (error: Exception) {
            mutableState.value = JoinTripUiState(error = (error as? TripApiException)?.message
                ?: "Could not confirm access. Try again with the same code.")
        } finally { mutableState.value = mutableState.value.copy(busy = false) }
        return null
    }
}
