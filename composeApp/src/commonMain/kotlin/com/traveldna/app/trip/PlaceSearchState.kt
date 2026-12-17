package com.traveldna.app.trip

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

data class PlaceSearchUiState(
    val query: String = "",
    val items: List<ActivityLocation> = emptyList(),
    val isLoading: Boolean = false,
    val hasSearched: Boolean = false,
    val error: String? = null,
)

class PlaceSearchState(private val api: TripsApi, private val scope: CoroutineScope) {
    private val mutableState = MutableStateFlow(PlaceSearchUiState())
    val state = mutableState.asStateFlow()
    private var request: Job? = null
    private var revision = 0L

    fun search(query: String) {
        val current = ++revision
        request?.cancel()
        val text = query.trim()
        mutableState.value = PlaceSearchUiState(query = query)
        if (text.length < 2) return
        if (text.length > 200) {
            mutableState.value = PlaceSearchUiState(query = query, error = "Use 200 characters or fewer.")
            return
        }
        request = scope.launch {
            delay(500)
            if (current != revision) return@launch
            mutableState.value = PlaceSearchUiState(query = query, isLoading = true)
            try {
                val results = api.searchPlaces(text)
                require(results.size <= 5 && results.all { validActivityLocation(it) })
                if (current == revision) mutableState.value = PlaceSearchUiState(query = query,
                    items = results.distinctBy { it.placeId }, hasSearched = true)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                if (current == revision) mutableState.value = PlaceSearchUiState(query = query,
                    error = (error as? TripApiException)?.message ?: "Could not search places. Check your connection and try again.")
            }
        }
    }

    fun clear() { search("") }
}
