package com.traveldna.app.trip

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.FilterChip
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.rememberUpdatedState
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.filter
import com.traveldna.app.auth.ApiSession
import com.traveldna.app.notification.NotificationDestination

@Composable
fun TripsScreen(
    apiBaseUrl: String,
    modifier: Modifier = Modifier,
    backHandler: @Composable (Boolean, () -> Unit) -> Unit = { _, _ -> },
    listHeader: @Composable () -> Unit = {},
    session: ApiSession? = null,
    suppliedApi: TripsApi? = null,
    notificationDestination: NotificationDestination? = null,
    onNotificationHandled: () -> Unit = {},
    liveRevision: Long = 0,
) {
    val api = suppliedApi ?: remember(apiBaseUrl, session) { TripsApi(apiBaseUrl, session = session) }
    val owned = remember(api) { TripsState(api) }
    val shared = remember(api) { TripsState(api, TripScope.SHARED) }
    var listScope by rememberSaveable { mutableStateOf(TripScope.OWNED) }
    val store = if (listScope == TripScope.OWNED) owned else shared
    val scope = rememberCoroutineScope()
    var showJoin by rememberSaveable { mutableStateOf(false) }
    var selectedTripId by rememberSaveable(apiBaseUrl) { mutableStateOf<String?>(null) }
    var selectedDate by rememberSaveable(apiBaseUrl) { mutableStateOf<String?>(null) }
    var selectedActivityId by rememberSaveable(apiBaseUrl) { mutableStateOf<String?>(null) }
    val currentLiveRevision by rememberUpdatedState(liveRevision)
    LaunchedEffect(store, selectedTripId) {
        if (selectedTripId == null) {
            // Collect serially: a newer signal queues one more read instead of cancelling the current read.
            snapshotFlow { currentLiveRevision }.filter { it > 0 }.conflate().collect { store.refreshLive() }
        }
    }
    LaunchedEffect(notificationDestination) {
        notificationDestination?.let { target ->
            selectedTripId = target.tripId
            selectedDate = target.date
            selectedActivityId = target.activityId
            showJoin = false
            onNotificationHandled()
        }
    }
    val listStateHolder = rememberSaveableStateHolder()
    val onBack = { selectedTripId = null; selectedDate = null; selectedActivityId = null
        if (listScope == TripScope.SHARED && liveRevision == 0L) scope.launch { shared.refresh() }; Unit }

    TripsEffects(api, store, ownsApi = suppliedApi == null, autoLoad = liveRevision == 0L)
    backHandler(selectedTripId != null, onBack)
    if (showJoin) JoinTripSheet(api, onDismiss = { showJoin = false }, onJoined = { joined ->
        showJoin = false; listScope = TripScope.SHARED; selectedTripId = joined.id; selectedDate = null; selectedActivityId = null
        scope.launch { shared.refresh() }
    })

    val tripId = selectedTripId
    if (tripId == null) {
        Column(modifier, verticalArrangement = Arrangement.spacedBy(24.dp)) {
            listHeader()
            listStateHolder.SaveableStateProvider(listScope.name) {
                TripsList(store, onOpenTrip = { selectedTripId = it; selectedDate = null; selectedActivityId = null }, modifier = Modifier.weight(1f),
                    onScopeChange = { listScope = it }, onJoin = { showJoin = true })
            }
        }
    } else {
        TripDetailsScreen(api, tripId, selectedDate, { selectedDate = it }, onBack, modifier,
            onTripUpdated = store::applyUpdatedTrip,
            onTripDeleted = { id -> store.removeTrip(id); selectedTripId = null },
            onTripDuplicated = { copied -> selectedTripId = copied.id; selectedDate = null; selectedActivityId = null; scope.launch { store.refresh() } },
            notificationActivityId = selectedActivityId, onNotificationActivityDismissed = { selectedActivityId = null })
    }
}

@Composable
private fun TripsList(store: TripsState, onOpenTrip: (String) -> Unit, modifier: Modifier,
    onScopeChange: (TripScope) -> Unit, onJoin: () -> Unit) {
    val isShared = store.scope == TripScope.SHARED
    val state by store.state.collectAsState()
    val scope = rememberCoroutineScope()
    var showForm by rememberSaveable { mutableStateOf(false) }
    var name by rememberSaveable { mutableStateOf("") }
    var startDate by rememberSaveable { mutableStateOf("") }
    var endDate by rememberSaveable { mutableStateOf("") }
    var attempted by rememberSaveable { mutableStateOf(false) }
    val errors = if (attempted) validateTripForm(name, startDate, endDate) else TripFormErrors()
    val busy = state.isLoading || state.isSaving

    LazyColumn(modifier = modifier, contentPadding = PaddingValues(bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp)) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween) {
                    Column(Modifier.weight(1f)) {
                        Text(if (isShared) "Shared with me" else "My trips", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
                        Text("Your plans, all in one place.",
                            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    TextButton(enabled = !busy, onClick = { scope.launch { store.refresh() } }) { Text("Refresh") }
                }
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(modifier = Modifier.weight(1f), selected = !isShared, enabled = !state.isSaving,
                        onClick = { onScopeChange(TripScope.OWNED) }, label = { Text("My trips") })
                    FilterChip(modifier = Modifier.weight(1f), selected = isShared, enabled = !state.isSaving,
                        onClick = { onScopeChange(TripScope.SHARED) }, label = { Text("Shared with me") })
                }
                Button(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp),
                    contentPadding = PaddingValues(horizontal = 20.dp, vertical = 14.dp),
                    enabled = !busy && (isShared || state.hasLoaded && !showForm), onClick = {
                        if (isShared) onJoin() else {
                        attempted = false
                        store.clearSaveError()
                        showForm = true
                        }
                    }) { Text(if (isShared) "Join a trip" else "+  New trip", style = MaterialTheme.typography.labelLarge) }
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
        if (showForm && !isShared) {
            item {
                Card(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(24.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text("Start something memorable", style = MaterialTheme.typography.headlineSmall)
                            Text("Give your trip a name and choose when to go.",
                                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        OutlinedTextField(
                            value = name, onValueChange = { name = it }, label = { Text("Trip name") },
                            modifier = Modifier.fillMaxWidth(), singleLine = true, enabled = !state.isSaving,
                            isError = errors.name != null,
                            supportingText = errors.name?.let { message -> { Text(message) } },
                        )
                        TripDateRangeField(startDate, endDate, enabled = !state.isSaving,
                            error = errors.startDate ?: errors.endDate,
                            onDatesSelected = { start, end -> startDate = start; endDate = end })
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
                Card(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(24.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)) {
                    Column(modifier = Modifier.padding(28.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text(if (isShared) "Travel together" else "A new adventure awaits", style = MaterialTheme.typography.headlineSmall,
                            color = MaterialTheme.colorScheme.onSecondaryContainer)
                        Text(if (isShared) "Join with an invitation code to view someone’s travel plan."
                            else "Choose a name and your dates. We’ll keep the plan in one place.",
                            color = MaterialTheme.colorScheme.onSecondaryContainer)
                    }
                }
            }
        }
        // Avoid items(List): it triggered a Live Edit "Wrong offset" error in Android Studio Rabbit 3.
        items(count = state.trips.size, key = { index -> state.trips[index].id }) { index ->
            val trip = state.trips[index]
            TripSummaryCard(trip, enabled = !busy, onClick = { onOpenTrip(trip.id) })
        }
        if (state.hasNext) item {
            TextButton(modifier = Modifier.fillMaxWidth(), enabled = !busy,
                onClick = { scope.launch { store.loadMore() } }) { Text("Load more trips") }
        }
    }
}
