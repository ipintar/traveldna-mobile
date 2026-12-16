package com.traveldna.app.trip

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Button
import androidx.compose.material3.Card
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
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

    LazyColumn(modifier, verticalArrangement = Arrangement.spacedBy(24.dp)) {
        item {
            TextButton(onClick = onBack) { Text("← Back to My Trips") }
            Text("Trip details", style = MaterialTheme.typography.titleMedium)
        }
        when (val current = state) {
            TripDetailsUiState.Idle, TripDetailsUiState.Loading -> item {
                LinearProgressIndicator(Modifier.fillMaxWidth())
                Text("Loading trip…")
            }
            TripDetailsUiState.NotFound -> item {
                Text("Trip not found", style = MaterialTheme.typography.headlineSmall)
                Text("This trip is no longer available. Return to My Trips to choose another.")
            }
            is TripDetailsUiState.Error -> item {
                Text(current.message, color = MaterialTheme.colorScheme.error)
                Button(onClick = { scope.launch { store.load() } }) { Text("Retry") }
            }
            is TripDetailsUiState.Ready -> {
                item {
                    Text(current.trip.name, style = MaterialTheme.typography.headlineLarge, fontWeight = FontWeight.Bold)
                    Text(
                        "${displayDate(current.days.start)} – ${displayDate(current.days.end)}",
                        style = MaterialTheme.typography.bodyLarge,
                    )
                    Text(
                        "${current.days.count} ${if (current.days.count == 1) "day" else "days"}",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                item {
                    TripDaySelector(current.days, selectedDate, onSelectDate)
                }
            }
        }
    }
}

@Composable
private fun TripDetailsEffect(store: TripDetailsState) {
    LaunchedEffect(store) { store.load() }
}

@Composable
private fun TripDaySelector(days: TripDays, savedDate: String?, onSelectDate: (String) -> Unit) {
    val selected = days.selectionOrFirst(savedDate)
    val listState = rememberLazyListState(initialFirstVisibleItemIndex = days.indexOf(selected))
    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Text("Daily plan", style = MaterialTheme.typography.titleLarge)
        LazyRow(state = listState, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(count = days.count, key = { days.dateAt(it).toString() }) { index ->
                val date = days.dateAt(index)
                FilterChip(
                    selected = date == selected,
                    onClick = { onSelectDate(date.toString()) },
                    label = { Text("${date.dayOfWeek.name.take(3).lowercase().replaceFirstChar { it.uppercase() }} ${date.day}") },
                )
            }
        }
        Text(displayDate(selected), style = MaterialTheme.typography.headlineSmall)
        Card(Modifier.fillMaxWidth()) {
            Text("Activity planning is coming next.", modifier = Modifier.padding(24.dp))
        }
    }
}

private fun displayDate(date: LocalDate): String {
    val month = date.month.name.lowercase().replaceFirstChar { it.uppercase() }
    return "${date.day} $month ${date.year}"
}
