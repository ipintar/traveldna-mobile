package com.traveldna.app.trip

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.text.font.FontWeight
import kotlinx.coroutines.launch
import kotlinx.datetime.LocalDate

@Composable
internal fun TripDetailsScreen(
    api: TripsApi,
    tripId: String,
    selectedDate: String?,
    onSelectDate: (String) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val store = remember(api, tripId) { TripDetailsState(api, tripId) }
    val state by store.state.collectAsState()
    val scope = rememberCoroutineScope()
    TripDetailsEffect(store)

    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
            TextButton(onClick = onBack) { Text("← My Trips") }
        when (val current = state) {
            TripDetailsUiState.Idle, TripDetailsUiState.Loading -> {
                LinearProgressIndicator(Modifier.fillMaxWidth())
                Text("Loading trip…")
            }
            TripDetailsUiState.NotFound -> {
                Text("Trip not found", style = MaterialTheme.typography.headlineSmall)
                Text("This trip is no longer available. Return to My Trips to choose another.")
            }
            is TripDetailsUiState.Error -> {
                Text(current.message, color = MaterialTheme.colorScheme.error)
                Button(onClick = { scope.launch { store.load() } }) { Text("Retry") }
            }
            is TripDetailsUiState.Ready -> {
                TripActivitiesScreen(api, current.trip, current.days, selectedDate, onSelectDate, Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun TripDetailsEffect(store: TripDetailsState) {
    LaunchedEffect(store) { store.load() }
}

@Composable
internal fun TripDaySelector(days: TripDays, savedDate: String?, onSelectDate: (String) -> Unit, enabled: Boolean) {
    val selected = days.selectionOrFirst(savedDate)
    val listState = rememberLazyListState(initialFirstVisibleItemIndex = days.indexOf(selected))
    Column {
        LazyRow(state = listState, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(count = days.count, key = { days.dateAt(it).toString() }) { index ->
                val date = days.dateAt(index)
                FilterChip(
                    selected = date == selected,
                    modifier = Modifier.height(48.dp).widthIn(min = 88.dp),
                    shape = RoundedCornerShape(12.dp),
                    enabled = enabled,
                    onClick = { onSelectDate(date.toString()) },
                    label = { Text("${date.dayOfWeek.name.take(3).lowercase().replaceFirstChar { it.uppercase() }} ${date.day}", fontWeight = if (date == selected) FontWeight.Bold else FontWeight.Medium) },
                )
            }
        }
    }
}

internal fun displayDate(date: LocalDate): String {
    val month = date.month.name.lowercase().replaceFirstChar { it.uppercase() }
    return "${date.day} $month ${date.year}"
}
