package com.traveldna.app.trip

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import kotlinx.datetime.LocalDate
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import androidx.compose.runtime.rememberUpdatedState
import com.traveldna.app.notification.NotificationActivityDialog
import com.traveldna.app.checklist.ChecklistSheet
import com.traveldna.app.expense.ExpensesSheet
import com.traveldna.app.offline.LocalOfflineAccess
import com.traveldna.app.export.rememberPlanPrinter
import com.traveldna.app.export.planHtml
import kotlinx.coroutines.withContext
import kotlinx.coroutines.Dispatchers

@Composable
internal fun TripDetailsScreen(
    api: TripsApi,
    tripId: String,
    selectedDate: String?,
    onSelectDate: (String) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    onTripUpdated: (Trip) -> Unit = {},
    onTripDeleted: (String) -> Unit = {},
    onTripDuplicated: (Trip) -> Unit = {},
    notificationActivityId: String? = null,
    onNotificationActivityDismissed: () -> Unit = {},
) {
    val store = remember(api, tripId) { TripDetailsState(api, tripId) }
    val state by store.state.collectAsState()
    val live = remember(api, tripId) { TripLiveUpdates(api) }
    val liveStatus by live.status.collectAsState()
    val revision by store.liveRevision.collectAsState()
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val tripUpdated by rememberUpdatedState(onTripUpdated)
    val selectDate by rememberUpdatedState(onSelectDate)
    val currentDate by rememberUpdatedState(selectedDate)
    val unavailable = state is TripDetailsUiState.NotFound
    LaunchedEffect(live, lifecycle, unavailable) {
        if (!unavailable) lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            live.run(tripId) {
                store.refreshLive()?.let { trip ->
                    tripUpdated(trip)
                    val validDate = TripDays(LocalDate.parse(trip.startDate), LocalDate.parse(trip.endDate))
                        .selectionOrFirst(currentDate).toString()
                    if (currentDate != validDate) selectDate(validDate)
                }
            }
        }
    }
    val role = (state as? TripDetailsUiState.Ready)?.trip?.access
    val printPlan=rememberPlanPrinter()
    var exportBusy by remember { mutableStateOf(false) }
    val offline=LocalOfflineAccess.current
    var offlineMessage by remember { mutableStateOf<String?>(null) }
    var offlineBusy by remember { mutableStateOf(false) }
    val owner = role == TripRole.OWNER
    val canEdit = role?.canEditPlan == true
    var showExpenses by rememberSaveable(tripId) { mutableStateOf(false) }
    var showChecklist by rememberSaveable(tripId) { mutableStateOf(false) }
    var showSharing by rememberSaveable(tripId) { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val editState by store.editState.collectAsState()
    val deleteState by store.deleteState.collectAsState()
    val duplicateState by store.duplicateState.collectAsState()
    var showDuplicate by rememberSaveable(tripId) { mutableStateOf(false) }
    var pendingDuplicate by rememberSaveable(tripId) { mutableStateOf(false) }
    var menuOpen by remember { mutableStateOf(false) }
    var showEditor by rememberSaveable(tripId) { mutableStateOf(false) }
    var pendingSave by rememberSaveable(tripId) { mutableStateOf(false) }
    var showDelete by rememberSaveable(tripId) { mutableStateOf(false) }
    var deletingName by rememberSaveable(tripId) { mutableStateOf("") }
    var pendingDelete by rememberSaveable(tripId) { mutableStateOf(false) }
    val deleteBusy = deleteState.isDeleting || deleteState.isChecking
    val applyTrip: (Trip) -> Unit = { trip ->
        onTripUpdated(trip)
        val days = TripDays(LocalDate.parse(trip.startDate), LocalDate.parse(trip.endDate))
        onSelectDate(days.selectionOrFirst(selectedDate).toString())
    }
    TripDetailsEffect(store)

    if (showDelete && owner) TripDeleteConfirmation(
        name = (state as? TripDetailsUiState.Ready)?.trip?.name ?: deletingName,
        state = deleteState,
        requiresCheck = pendingDelete || deleteState.needsReview,
        canDelete = state is TripDetailsUiState.Ready && !editState.isSaving && !editState.isRefreshing,
        onDismiss = { if (!deleteBusy) showDelete = false },
        onDelete = {
            pendingDelete = true
            scope.launch {
                val deleted = store.delete()
                pendingDelete = false
                if (deleted) onTripDeleted(tripId)
            }
        },
        onCheck = { scope.launch {
            val gone = store.checkDeletion()
            pendingDelete = !gone && (store.deleteState.value.needsReview || store.state.value !is TripDetailsUiState.Ready)
            if (gone) onTripDeleted(tripId)
            else (store.state.value as? TripDetailsUiState.Ready)?.let { applyTrip(it.trip) }
        } },
    )

    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = onBack, enabled = !editState.isSaving && !deleteBusy && !duplicateState.isSaving) { Text("← Trips") }
            Spacer(Modifier.weight(1f))
            if (state is TripDetailsUiState.Ready && !canEdit) {
                Text(role?.label.orEmpty(), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
            }
            if (role == TripRole.EDITOR) Text("Editor", style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary)
            if (role != null) Box {
                IconButton(enabled = state is TripDetailsUiState.Ready && !editState.isSaving && !deleteBusy && !duplicateState.isSaving,
                    onClick = { menuOpen = true }, modifier = Modifier.semantics { contentDescription = "Trip options" }) {
                    Text("⋮", fontSize = 26.sp)
                }
                DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false },
                    containerColor = MaterialTheme.colorScheme.surface) {
                    DropdownMenuItem(text={ Text("Export PDF") },enabled=!exportBusy,onClick={
                        menuOpen=false; exportBusy=true
                        scope.launch { try {
                            val snapshot=api.getSnapshot(tripId)
                            val html=withContext(Dispatchers.Default) { planHtml(snapshot) }
                            printPlan(snapshot.trip.name,html); offlineMessage="Choose Save as PDF in the system print preview."
                        } catch(_:Exception) { offlineMessage="Could not export. Check your connection or use a saved offline plan." }
                        finally { exportBusy=false } }
                    })
                    if(offline!=null) DropdownMenuItem(text={ Text(if(offlineBusy) "Saving…" else "Save offline") },enabled=!offlineBusy,onClick={
                        menuOpen=false; offlineBusy=true
                        scope.launch { try { offline.vault.save(offline.userId,api.getSnapshot(tripId)); offlineMessage="Saved offline. Available from your profile." }
                            catch(_:Exception) { offlineMessage="Could not save offline. Check connection and available space." }
                            finally { offlineBusy=false } }
                    })
                    DropdownMenuItem(text = { Text("Trip group") }, onClick = { menuOpen = false; showSharing = true })
                    DropdownMenuItem(text = { Text("Expenses") }, onClick = { menuOpen = false; showExpenses = true })
                    DropdownMenuItem(text = { Text("Checklist") }, onClick = { menuOpen = false; showChecklist = true })
                    if (canEdit) DropdownMenuItem(text = { Text("Edit trip") }, enabled = !pendingDelete && !deleteState.needsReview, onClick = {
                        menuOpen = false; store.clearEditError(); showEditor = true
                    })
                    if (owner) DropdownMenuItem(text = { Text("Duplicate trip") },
                        enabled = !pendingSave && !pendingDelete && !editState.needsReview && !deleteState.needsReview,
                        onClick = { menuOpen = false; showDuplicate = true })
                    if (owner) DropdownMenuItem(text = { Text("Delete trip", color = MaterialTheme.colorScheme.error) }, onClick = {
                        menuOpen = false
                        deletingName = (state as? TripDetailsUiState.Ready)?.trip?.name.orEmpty()
                        showDelete = true
                    })
                }
            }
        }
        offlineMessage?.let { Text(it,style=MaterialTheme.typography.bodySmall) }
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
                notificationActivityId?.let { activityId ->
                    NotificationActivityDialog(api, tripId, activityId, onNotificationActivityDismissed)
                }
                if (liveStatus != TripLiveStatus.LIVE) Text(
                    if (liveStatus == TripLiveStatus.CONNECTING) "Connecting live updates…" else "Live updates reconnecting… You can still refresh manually.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                TripActivitiesScreen(api, current.trip, current.days, selectedDate, onSelectDate, Modifier.weight(1f),
                    onUnavailable = store::markUnavailable, onRefreshTrip = { scope.launch { store.load() } }, liveRevision = revision)
                if (showExpenses) ExpensesSheet(api, current.trip, revision, { showExpenses = false }, { showExpenses = false; store.markUnavailable() })
                if (showChecklist) ChecklistSheet(api, current.trip, revision,
                    onDismiss = { showChecklist = false }, onUnavailable = { showChecklist = false; store.markUnavailable() })
                if (showSharing) TripGroupSheet(api, current.trip, onDismiss = { showSharing = false },
                    onLeft = { showSharing = false; onBack() },
                    onUnavailable = { showSharing = false; store.markUnavailable() }, liveRevision = revision)
                if (showDuplicate && owner) TripDuplicateSheet(current.trip, duplicateState, pendingDuplicate,
                    onDismiss = { if (!duplicateState.isSaving) showDuplicate = false },
                    onCheckTrips = { showDuplicate = false; onBack() },
                    onSave = { name, start ->
                        pendingDuplicate = true
                        scope.launch {
                            val copied = store.duplicate(name, start)
                            pendingDuplicate = false
                            if (copied != null) { showDuplicate = false; onTripDuplicated(copied) }
                        }
                    })
                if (showEditor && canEdit) TripEditorSheet(
                    trip = current.trip, state = editState, pendingSave = pendingSave,
                    onDismiss = { if (!editState.isSaving) showEditor = false },
                    onRefresh = { scope.launch {
                        store.refreshForReview()?.let { applyTrip(it); pendingSave = false }
                    } },
                    onSave = { name, start, end ->
                        pendingSave = true
                        scope.launch {
                            val updated = store.update(name, start, end)
                            pendingSave = false
                            if (updated != null) { applyTrip(updated); showEditor = false }
                        }
                    },
                )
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
    LaunchedEffect(days.start, days.end, selected) {
        val index = days.indexOf(selected)
        if (listState.layoutInfo.visibleItemsInfo.none { it.index == index }) listState.scrollToItem(index)
    }
    Column {
        LazyRow(state = listState, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(count = days.count, key = { days.dateAt(it).toString() }) { index ->
                val date = days.dateAt(index)
                FilterChip(
                    selected = date == selected,
                    modifier = Modifier.height(68.dp).widthIn(min = 64.dp),
                    shape = RoundedCornerShape(16.dp),
                    enabled = enabled,
                    onClick = { onSelectDate(date.toString()) },
                    label = {
                        Column(horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(date.dayOfWeek.name.take(3).lowercase().replaceFirstChar { it.uppercase() },
                                style = MaterialTheme.typography.labelSmall)
                            Text(date.day.toString(), style = MaterialTheme.typography.titleMedium,
                                fontWeight = if (date == selected) FontWeight.Bold else FontWeight.Medium)
                        }
                    },
                )
            }
        }
    }
}

internal fun displayDate(date: LocalDate): String {
    val month = date.month.name.lowercase().replaceFirstChar { it.uppercase() }
    return "${date.day} $month ${date.year}"
}
