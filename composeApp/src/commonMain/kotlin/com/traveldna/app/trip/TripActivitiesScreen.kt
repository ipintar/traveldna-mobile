package com.traveldna.app.trip

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

@Composable
internal fun TripActivitiesScreen(
    api: TripsApi,
    trip: Trip,
    days: TripDays,
    selectedDate: String?,
    onSelectDate: (String) -> Unit,
    modifier: Modifier,
) {
    val date = days.selectionOrFirst(selectedDate).toString()
    val store = remember(api, trip.id, date) { ActivitiesState(api, trip.id, date) }
    val state by store.state.collectAsState()
    val scope = rememberCoroutineScope()
    var showForm by rememberSaveable(trip.id, date) { mutableStateOf(false) }
    var name by rememberSaveable(trip.id, date) { mutableStateOf("") }
    var startTime by rememberSaveable(trip.id, date) { mutableStateOf("") }
    var notes by rememberSaveable(trip.id, date) { mutableStateOf("") }
    var attempted by rememberSaveable(trip.id, date) { mutableStateOf(false) }
    var pendingSave by rememberSaveable(trip.id, date) { mutableStateOf(false) }
    val errors = if (attempted) validateActivityForm(name, startTime, notes) else ActivityFormErrors()
    val busy = state.isLoading || state.isSaving
    ActivitiesEffect(store)

    LazyColumn(modifier.imePadding(), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        item {
            Text(trip.name, style = MaterialTheme.typography.headlineLarge, fontWeight = FontWeight.Bold)
            Text("${displayDate(days.start)} – ${displayDate(days.end)}", style = MaterialTheme.typography.bodyLarge)
            Text("${days.count} ${if (days.count == 1) "day" else "days"}", color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        item { TripDaySelector(days, date, onSelectDate, enabled = !showForm && !state.isSaving) }
        if (state.notFound) {
            item { Text("Trip not found. Return to My Trips to choose another trip.") }
        } else {
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { showForm = true; attempted = false }, enabled = state.hasLoaded && !busy && !showForm) {
                        Text("+ Add activity")
                    }
                    TextButton(onClick = { scope.launch {
                        store.refresh()
                        if (store.state.value.hasLoaded && store.state.value.error == null) pendingSave = false
                    } }, enabled = !busy) { Text("Refresh") }
                }
            }
            if (showForm) {
                item {
                    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            Text("New activity", style = MaterialTheme.typography.titleLarge)
                            Text("For ${displayDate(days.selectionOrFirst(date))}")
                            OutlinedTextField(
                                value = name, onValueChange = { name = it }, label = { Text("Activity name") },
                                modifier = Modifier.fillMaxWidth(), singleLine = true, enabled = !state.isSaving,
                                isError = errors.name != null, supportingText = { Text(errors.name ?: "Up to 120 characters") },
                            )
                            OutlinedTextField(
                                value = startTime, onValueChange = { startTime = it }, label = { Text("Start time") },
                                modifier = Modifier.fillMaxWidth(), singleLine = true, enabled = !state.isSaving,
                                isError = errors.startTime != null, supportingText = { Text(errors.startTime ?: "HH:mm, for example 09:00") },
                            )
                            OutlinedTextField(
                                value = notes, onValueChange = { notes = it }, label = { Text("Notes (optional)") },
                                modifier = Modifier.fillMaxWidth(), enabled = !state.isSaving,
                                isError = errors.notes != null, supportingText = { Text(errors.notes ?: "Up to 1,000 characters") },
                            )
                            state.saveError?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                            if (pendingSave && !state.isSaving) {
                                Text("A previous save was interrupted. Refresh and check the timeline before submitting again.")
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Button(enabled = !busy && !state.needsSaveReview && !pendingSave, onClick = {
                                    attempted = true
                                    if (validateActivityForm(name, startTime, notes).isValid) {
                                        pendingSave = true
                                        scope.launch {
                                            val saved = store.create(name, startTime, notes)
                                            pendingSave = false
                                            if (saved) {
                                                showForm = false; name = ""; startTime = ""; notes = ""; attempted = false
                                            }
                                        }
                                    }
                                }) { Text(if (state.isSaving) "Saving…" else "Save activity") }
                                TextButton(enabled = !state.isSaving, onClick = {
                                    showForm = false; name = ""; startTime = ""; notes = ""; attempted = false; pendingSave = false
                                }) { Text("Cancel") }
                            }
                        }
                    }
                }
            }
            state.message?.let { message -> item { Text(message, color = MaterialTheme.colorScheme.primary) } }
            if (state.isLoading) item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
            state.error?.let { message ->
                item {
                    Text(message, color = MaterialTheme.colorScheme.error)
                    TextButton(enabled = !busy, onClick = { scope.launch { store.retry() } }) { Text("Retry") }
                }
            }
            if (state.hasLoaded && !state.isLoading && state.error == null && state.items.isEmpty()) {
                item {
                    Card(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(24.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("Your day is open", style = MaterialTheme.typography.titleLarge)
                            Text("Add your first activity to start planning.")
                        }
                    }
                }
            }
            // Use the count overload to preserve the Live Edit workaround in TripsScreen.
            items(count = state.items.size, key = { state.items[it].id }) { index ->
                TimelineActivity(state.items[index], index < state.items.lastIndex)
            }
            if (state.hasNext) item {
                TextButton(enabled = !busy, onClick = { scope.launch { store.loadMore() } }) { Text("Load more") }
            }
        }
    }
}

@Composable
private fun ActivitiesEffect(store: ActivitiesState) {
    LaunchedEffect(store) { store.refresh() }
}

@Composable
private fun TimelineActivity(activity: TripActivity, hasNext: Boolean) {
    val color = MaterialTheme.colorScheme.primary
    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(activity.startTime, modifier = Modifier.width(52.dp).padding(top = 16.dp), fontWeight = FontWeight.SemiBold)
        Canvas(Modifier.width(12.dp).fillMaxHeight()) {
            val marker = Offset(size.width / 2, 24.dp.toPx())
            drawCircle(color, radius = 4.dp.toPx(), center = marker)
            if (hasNext) drawLine(color.copy(alpha = 0.4f), marker, Offset(marker.x, size.height + 40.dp.toPx()), 1.dp.toPx())
        }
        Card(Modifier.weight(1f), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(activity.name, style = MaterialTheme.typography.titleMedium)
                activity.notes?.let { Text(it, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            }
        }
    }
}
