package com.traveldna.app.trip

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

internal fun validInvitationCode(value: String) = Regex("[A-Za-z0-9_-]{43}").matches(value.trim())

data class TripSharingUiState(val busy: Boolean = false, val invitation: TripInvitation? = null,
    val stopped: Boolean = false, val error: String? = null)

class TripSharingState(private val api: TripsApi, private val trip: Trip) {
    private val mutableState = MutableStateFlow(TripSharingUiState())
    val state = mutableState.asStateFlow()

    suspend fun create() {
        if (trip.access != TripRole.OWNER || state.value.busy) return
        mutableState.value = TripSharingUiState(busy = true)
        try {
            val invitation = api.createTripInvitation(trip.id)
            require(validInvitationCode(invitation.code))
            mutableState.value = TripSharingUiState(invitation = invitation)
        } catch (cancelled: CancellationException) { throw cancelled
        } catch (error: Exception) {
            mutableState.value = TripSharingUiState(error = (error as? TripApiException)?.message
                ?: "Could not create an invitation. Create a new code to replace the previous one.")
        } finally { mutableState.value = mutableState.value.copy(busy = false) }
    }

    suspend fun stop() {
        if (trip.access != TripRole.OWNER || state.value.busy) return
        mutableState.value = TripSharingUiState(busy = true)
        try { api.stopTripSharing(trip.id); mutableState.value = TripSharingUiState(stopped = true)
        } catch (cancelled: CancellationException) { throw cancelled
        } catch (_: Exception) { mutableState.value = TripSharingUiState(error = "Could not confirm that sharing stopped. Try again.")
        } finally { mutableState.value = mutableState.value.copy(busy = false) }
    }
}

data class JoinTripUiState(val busy: Boolean = false, val error: String? = null)

class JoinTripState(private val api: TripsApi) {
    private val mutableState = MutableStateFlow(JoinTripUiState())
    val state = mutableState.asStateFlow()

    suspend fun join(code: String): Trip? {
        if (state.value.busy) return null
        if (!validInvitationCode(code)) {
            mutableState.value = JoinTripUiState(error = "Paste the complete invitation code."); return null
        }
        mutableState.value = JoinTripUiState(busy = true)
        try {
            val trip = api.joinTrip(code)
            require(trip.access == TripRole.VIEWER)
            return trip
        } catch (cancelled: CancellationException) { throw cancelled
        } catch (error: Exception) {
            mutableState.value = JoinTripUiState(error = (error as? TripApiException)?.message
                ?: "Could not confirm access. Try again with the same code.")
        } finally { mutableState.value = mutableState.value.copy(busy = false) }
        return null
    }
}
