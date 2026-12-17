package com.traveldna.app.trip

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

@Composable
fun TripsScreen(
    apiBaseUrl: String,
    modifier: Modifier = Modifier,
    backHandler: @Composable (Boolean, () -> Unit) -> Unit = { _, _ -> },
    listHeader: @Composable () -> Unit = {},
) {
    val api = remember(apiBaseUrl) { TripsApi(apiBaseUrl) }
    val store = remember(api) { TripsState(api) }
    var selectedTripId by rememberSaveable(apiBaseUrl) { mutableStateOf<String?>(null) }
    var selectedDate by rememberSaveable(selectedTripId) { mutableStateOf<String?>(null) }
    val listStateHolder = rememberSaveableStateHolder()
    val onBack = { selectedTripId = null }

    TripsEffects(api, store)
    backHandler(selectedTripId != null, onBack)

    val tripId = selectedTripId
    if (tripId == null) {
        Column(modifier, verticalArrangement = Arrangement.spacedBy(24.dp)) {
            listHeader()
            listStateHolder.SaveableStateProvider("trips") {
                TripsList(store, onOpenTrip = { selectedTripId = it }, modifier = Modifier.weight(1f))
            }
        }
    } else {
        TripDetailsScreen(api, tripId, selectedDate, { selectedDate = it }, onBack, modifier,
            onTripUpdated = store::applyUpdatedTrip,
            onTripDeleted = { id -> store.removeTrip(id); selectedTripId = null })
    }
}

@Composable
private fun TripsList(store: TripsState, onOpenTrip: (String) -> Unit, modifier: Modifier) {
    val state by store.state.collectAsState()
    val scope = rememberCoroutineScope()
    var showForm by rememberSaveable { mutableStateOf(false) }
    var name by rememberSaveable { mutableStateOf("") }
    var startDate by rememberSaveable { mutableStateOf("") }
    var endDate by rememberSaveable { mutableStateOf("") }
    var attempted by rememberSaveable { mutableStateOf(false) }
    val errors = if (attempted) validateTripForm(name, startDate, endDate) else TripFormErrors()
    val busy = state.isLoading || state.isSaving

    LazyColumn(modifier = modifier, verticalArrangement = Arrangement.spacedBy(16.dp)) {
        item {
            Text("My Trips", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(enabled = !busy && state.hasLoaded && !showForm, onClick = {
                    attempted = false
                    store.clearSaveError()
                    showForm = true
                }) { Text("New trip") }
                TextButton(enabled = !busy, onClick = { scope.launch { store.refresh() } }) {
                    Text("Refresh")
                }
            }
        }
        if (state.isLoading) {
            item {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                Text("Loading trips…", style = MaterialTheme.typography.bodyMedium)
            }
        }
        state.loadError?.let { message ->
            item {
                Text(message, color = MaterialTheme.colorScheme.error)
                TextButton(enabled = !busy, onClick = { scope.launch { store.refresh() } }) { Text("Retry") }
            }
        }
        if (showForm) {
            item {
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Text("New trip", style = MaterialTheme.typography.titleLarge)
                        OutlinedTextField(
                            value = name, onValueChange = { name = it }, label = { Text("Trip name") },
                            modifier = Modifier.fillMaxWidth(), singleLine = true, enabled = !state.isSaving,
                            isError = errors.name != null,
                            supportingText = { Text(errors.name ?: "Up to 120 characters") },
                        )
                        OutlinedTextField(
                            value = startDate, onValueChange = { startDate = it }, label = { Text("Start date") },
                            modifier = Modifier.fillMaxWidth(), singleLine = true, enabled = !state.isSaving,
                            isError = errors.startDate != null,
                            supportingText = { Text(errors.startDate ?: "YYYY-MM-DD") },
                        )
                        OutlinedTextField(
                            value = endDate, onValueChange = { endDate = it }, label = { Text("End date") },
                            modifier = Modifier.fillMaxWidth(), singleLine = true, enabled = !state.isSaving,
                            isError = errors.endDate != null,
                            supportingText = { Text(errors.endDate ?: "YYYY-MM-DD") },
                        )
                        state.saveError?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(enabled = !busy, onClick = {
                                attempted = true
                                if (validateTripForm(name, startDate, endDate).isValid) {
                                    scope.launch {
                                        if (store.create(name, startDate, endDate)) {
                                            showForm = false
                                            name = ""
                                            startDate = ""
                                            endDate = ""
                                            attempted = false
                                        }
                                    }
                                }
                            }) { Text(if (state.isSaving) "Saving…" else "Create trip") }
                            TextButton(enabled = !state.isSaving, onClick = {
                                showForm = false
                                store.clearSaveError()
                            }) { Text("Cancel") }
                        }
                    }
                }
            }
        }
        if (state.hasLoaded && !state.isLoading && state.loadError == null && state.trips.isEmpty()) {
            item {
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(24.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("No trips yet", style = MaterialTheme.typography.titleLarge)
                        Text("Your next adventure starts here.")
                    }
                }
            }
        }
        // Avoid items(List): it triggered a Live Edit "Wrong offset" error in Android Studio Rabbit 3.
        items(count = state.trips.size, key = { index -> state.trips[index].id }) { index ->
            val trip = state.trips[index]
            Card(onClick = { onOpenTrip(trip.id) }, enabled = !busy, modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(trip.name, style = MaterialTheme.typography.titleLarge)
                    Text("${trip.startDate} – ${trip.endDate}", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}
