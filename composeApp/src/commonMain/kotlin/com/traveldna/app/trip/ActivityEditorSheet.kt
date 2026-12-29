package com.traveldna.app.trip

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.SheetValue
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.serialization.json.Json
import kotlinx.serialization.encodeToString
import kotlinx.serialization.decodeFromString

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ActivityEditorSheet(
    api: TripsApi,
    tripId: String,
    editingId: String?,
    initialActivity: TripActivity?,
    initialCopy: CreateActivityRequest? = null,
    days: TripDays,
    sourceDate: String,
    state: ActivitiesUiState,
    pendingSave: Boolean,
    onRefresh: () -> Unit,
    onDismiss: () -> Unit,
    onSave: (String, String, String, String, ActivityLocation?, Int?, ActivityCategory?, String?, IncomingActivityConnection?) -> Unit,
) {
    val initial = initialActivity?.toCreateRequest() ?: initialCopy
    var name by rememberSaveable(editingId) { mutableStateOf(initial?.name.orEmpty()) }
    var startTime by rememberSaveable(editingId) { mutableStateOf(initial?.startTime.orEmpty()) }
    var notes by rememberSaveable(editingId) { mutableStateOf(initial?.notes.orEmpty()) }
    var link by rememberSaveable(editingId) { mutableStateOf(initial?.link.orEmpty()) }
    var duration by rememberSaveable(editingId) { mutableStateOf(initial?.durationMinutes?.toString().orEmpty()) }
    var categoryName by rememberSaveable(editingId) { mutableStateOf(initial?.category?.name.orEmpty()) }
    var categoryMenuOpen by remember { mutableStateOf(false) }
    val category = ActivityCategory.entries.firstOrNull { it.name == categoryName }
    var attempted by rememberSaveable(editingId) { mutableStateOf(false) }
    var activityDate by rememberSaveable(editingId) { mutableStateOf(initial?.date ?: sourceDate) }
    var locationJson by rememberSaveable(editingId) { mutableStateOf(Json.encodeToString(initial?.location)) }
    var locationQuery by rememberSaveable(editingId) { mutableStateOf("") }
    val location = remember(locationJson) { Json.decodeFromString<ActivityLocation?>(locationJson) }
    val validLocation = validActivityLocation(location) && (location != null || locationQuery.isBlank())
    val selectedDay = days.selectionOrFirst(activityDate)
    val validDate = selectedDay.toString() == activityDate
    val errors = if (attempted) validateActivityForm(name, startTime, notes, duration, link) else ActivityFormErrors()
    val busy = state.isLoading || state.isSaving
    val needsReview = pendingSave || state.needsSaveReview
    val saving by rememberUpdatedState(state.isSaving)
    val scope = rememberCoroutineScope()
    val predecessorStore = remember(api, scope, tripId) { ActivityPredecessorState(api, tripId, scope) }
    val predecessorState by predecessorStore.state.collectAsState()
    val predecessorRequest = if (location != null && validLocation && validDate &&
        validateActivityForm("Activity", startTime, "").isValid)
        ActivityPredecessorRequest(activityDate, startTime.trim(), editingId) else null
    val predecessor = predecessorState.takeIf { it.request == predecessorRequest }
    val previous = predecessor?.result?.previous
    var travelSourceId by rememberSaveable(editingId) { mutableStateOf<String?>(null) }
    var travelDate by rememberSaveable(editingId) { mutableStateOf<String?>(null) }
    var travelModeName by rememberSaveable(editingId) { mutableStateOf<String?>(null) }
    var travelMenuOpen by remember { mutableStateOf(false) }
    val travelChanged = previous != null && previous.id == travelSourceId && travelDate == activityDate
    val travelMode = if (travelChanged) travelModeName?.let(TransportMode::valueOf)
        else previous?.let { savedIncomingMode(it, editingId) }
    val incomingReady = predecessorRequest == null || predecessor?.result != null ||
        (predecessor?.error != null && !travelChanged)
    val incomingConnection = if (predecessorRequest != null && travelChanged)
        IncomingActivityConnection(previous.id, travelMode) else null
    LaunchedEffect(predecessorRequest, predecessorStore, state.saveError, state.reviewedActivity) {
        predecessorStore.check(predecessorRequest)
    }
    val overlapStore = remember(api, scope, tripId) { ActivityOverlapState(api, tripId, scope) }
    val overlaps by overlapStore.state.collectAsState()
    val parsedDuration = parseActivityDuration(duration)
    val overlapRequest = if (validDate && activityEndTime(startTime.trim(), parsedDuration) != null)
        ActivityOverlapRequest(activityDate, startTime.trim(), parsedDuration, editingId) else null
    val currentOverlaps = overlaps.takeIf { it.request == overlapRequest }
    val overlapReady = overlapRequest == null || currentOverlaps?.let { it.checked || it.error != null } == true
    LaunchedEffect(overlapRequest, overlapStore) { overlapStore.check(overlapRequest) }
    val sheetState = rememberBottomSheetState(
        initialValue = SheetValue.Hidden,
        enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded),
        confirmValueChange = { !saving },
    )
    ModalBottomSheet(
        onDismissRequest = { if (!state.isSaving) onDismiss() },
        sheetState = sheetState,
        sheetGesturesEnabled = !state.isSaving,
        containerColor = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
    ) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).imePadding()
            .padding(horizontal = 24.dp).padding(bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(if (editingId != null) "Edit activity" else if (initialCopy != null) "Duplicate activity" else "New activity",
                        style = MaterialTheme.typography.headlineSmall, fontFamily = FontFamily.Serif, fontWeight = FontWeight.Bold)
                    Text("Plan your day · ${displayDate(selectedDay)}", style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                IconButton(enabled = !state.isSaving, onClick = onDismiss,
                    modifier = Modifier.semantics { contentDescription = "Close activity form" }) {
                    Text("×", fontSize = 26.sp)
                }
            }
            if (editingId != null) {
                Text("Day", style = MaterialTheme.typography.labelLarge)
                TripDaySelector(days, activityDate, { activityDate = it }, enabled = !busy)
                if (!validDate) Text("Choose a day within the trip dates.", color = MaterialTheme.colorScheme.error)
            }
            OutlinedTextField(
                value = name, onValueChange = { name = it }, label = { Text("Activity name") },
                modifier = Modifier.fillMaxWidth(), singleLine = true, enabled = !state.isSaving,
                shape = RoundedCornerShape(12.dp), keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                isError = errors.name != null,
                supportingText = if (errors.name != null) { { Text(errors.name) } } else null,
            )
            ActivityScheduleFields(
                startTime = startTime, onStartTimeChange = { startTime = it },
                duration = duration, onDurationChange = { duration = it },
                timeError = errors.startTime, durationError = errors.durationMinutes, enabled = !state.isSaving,
            )
            Box(Modifier.fillMaxWidth()) {
                OutlinedButton(enabled = !busy, onClick = { categoryMenuOpen = true }, modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp)) {
                    Text(category?.label ?: "Category (optional)", modifier = Modifier.weight(1f))
                    Text("▾")
                }
                DropdownMenu(expanded = categoryMenuOpen && !busy, onDismissRequest = { categoryMenuOpen = false }) {
                    DropdownMenuItem(text = { Text("No category") }, onClick = { categoryName = ""; categoryMenuOpen = false })
                    for (option in ActivityCategory.entries) {
                        DropdownMenuItem(text = { Text(option.label) }, onClick = { categoryName = option.name; categoryMenuOpen = false })
                    }
                }
            }
            if (overlapRequest != null) {
                if (currentOverlaps == null || currentOverlaps.isLoading) {
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                    Text("Checking for overlaps…", style = MaterialTheme.typography.bodySmall)
                }
                currentOverlaps?.error?.let { message ->
                    Text(message, style = MaterialTheme.typography.bodySmall)
                    TextButton(enabled = !busy, onClick = { overlapStore.check(overlapRequest) }) { Text("Retry overlap check") }
                }
                if (currentOverlaps != null && currentOverlaps.items.isNotEmpty()) {
                    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)) {
                        Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text("Overlaps with other activities", style = MaterialTheme.typography.titleSmall)
                            for (item in currentOverlaps.items) {
                                val end = activityEndTime(item.startTime, item.durationMinutes)!!
                                Text("${item.name} · ${item.date} · ${item.startTime}–${end.time}${if (end.nextDay) " (+1 day)" else ""}",
                                    style = MaterialTheme.typography.bodySmall)
                            }
                            if (currentOverlaps.hasMore) Text("More activities overlap with this time.", style = MaterialTheme.typography.bodySmall)
                            Text("You can change the time or save anyway.", style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }
            OutlinedTextField(
                value = notes, onValueChange = { notes = it }, label = { Text("Notes (optional)") },
                placeholder = { Text("What would you like to remember?") },
                modifier = Modifier.fillMaxWidth(), enabled = !state.isSaving, minLines = 3, maxLines = 5,
                shape = RoundedCornerShape(12.dp), isError = errors.notes != null,
                supportingText = if (errors.notes != null) { { Text(errors.notes) } } else null,
            )
            PlaceLocationField(api, location, locationQuery, enabled = !busy,
                onQueryChange = { locationQuery = it }, onSelect = { locationJson = Json.encodeToString(it) })
            if (predecessorRequest != null) {
                if (predecessor == null || predecessor.isLoading) Text("Checking previous activity…", style = MaterialTheme.typography.bodySmall)
                predecessor?.error?.let { message ->
                    Text(message, style = MaterialTheme.typography.bodySmall)
                    TextButton(enabled = !busy, onClick = { predecessorStore.check(predecessorRequest) }) { Text("Retry previous activity") }
                }
                if (predecessor?.result?.ambiguous == true) Text(
                    "Another located activity starts at this time. Choose a different time to set incoming travel here, or use Map after saving.",
                    style = MaterialTheme.typography.bodySmall)
                if (previous != null) {
                    Text("From ${previous.name} → ${name.trim().ifEmpty { "this activity" }}", style = MaterialTheme.typography.bodySmall)
                    Box(Modifier.fillMaxWidth()) {
                        OutlinedButton(enabled = !busy, onClick = { travelMenuOpen = true }, modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(12.dp)) {
                            Text("Travel from previous · ${travelMode?.label ?: "Not specified"}", Modifier.weight(1f))
                            Text("▾")
                        }
                        DropdownMenu(expanded = travelMenuOpen && !busy, onDismissRequest = { travelMenuOpen = false }) {
                            for (mode in listOf(null) + TransportMode.entries) {
                                DropdownMenuItem(text = { Text(mode?.label ?: "Not specified") }, onClick = {
                                    travelSourceId = previous.id; travelDate = activityDate; travelModeName = mode?.name; travelMenuOpen = false
                                })
                            }
                        }
                    }
                }
            }
            OutlinedTextField(
                value = link, onValueChange = { link = it }, label = { Text("Link (optional)") },
                placeholder = { Text("https://…") }, modifier = Modifier.fillMaxWidth(), singleLine = true,
                enabled = !state.isSaving, shape = RoundedCornerShape(12.dp),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Done),
                isError = errors.link != null, supportingText = { Text(errors.link ?: "Booking, tickets, or another useful website.") },
            )
            state.saveError?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            state.reviewedActivity?.let { saved ->
                Text("Currently saved: ${saved.name} · ${saved.date} at ${saved.startTime}",
                    style = MaterialTheme.typography.bodyMedium)
                Text("Saved duration: ${saved.durationMinutes?.let(::activityDurationLabel) ?: "None"} · Category: ${saved.category?.label ?: "None"}",
                    style = MaterialTheme.typography.bodySmall)
                saved.location?.let { Text("Saved location: ${it.name}, ${it.address}", style = MaterialTheme.typography.bodySmall) }
                Text("Saved notes: ${saved.notes ?: "None"}", style = MaterialTheme.typography.bodySmall)
                Text("Saved link: ${saved.link ?: "None"}", style = MaterialTheme.typography.bodySmall)
                Text("Your entries above have been kept. Review them before saving again.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (needsReview && !state.isSaving) {
                Text(if (editingId == null) "Refresh and check the timeline before submitting again."
                    else "Check the saved activity before submitting again.")
                TextButton(enabled = !busy, onClick = onRefresh) {
                    Text(if (editingId == null) "Refresh timeline" else "Check saved activity")
                }
            }
            if (state.isSaving) LinearProgressIndicator(Modifier.fillMaxWidth())
            Button(enabled = !busy && !needsReview && !state.reviewedActivityMissing && state.hasLoaded && !state.notFound && validDate && validLocation && overlapReady && incomingReady, onClick = {
                attempted = true
                if (validLocation && validDate && validateActivityForm(name, startTime, notes, duration, link).isValid)
                    onSave(name, startTime, notes, activityDate, location, parsedDuration, category, normalizedActivityLink(link), incomingConnection)
            }, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(12.dp)) {
                Text(if (state.isSaving) "Saving…" else if (currentOverlaps?.error != null) "Save without checking"
                    else if (!currentOverlaps?.items.isNullOrEmpty()) "Save anyway"
                    else if (editingId == null) "Add activity" else "Save changes",
                    modifier = Modifier.padding(vertical = 6.dp))
            }
            TextButton(enabled = !state.isSaving, onClick = onDismiss, modifier = Modifier.fillMaxWidth()) { Text("Cancel") }
        }
    }
}
