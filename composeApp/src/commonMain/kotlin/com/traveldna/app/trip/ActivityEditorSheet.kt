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
import androidx.compose.material3.SheetValue
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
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
    editingId: String?,
    initialActivity: TripActivity?,
    days: TripDays,
    sourceDate: String,
    state: ActivitiesUiState,
    pendingSave: Boolean,
    onRefresh: () -> Unit,
    onDismiss: () -> Unit,
    onSave: (String, String, String, String, ActivityLocation?, Int?, ActivityCategory?) -> Unit,
) {
    var name by rememberSaveable(editingId) { mutableStateOf(initialActivity?.name.orEmpty()) }
    var startTime by rememberSaveable(editingId) { mutableStateOf(initialActivity?.startTime.orEmpty()) }
    var notes by rememberSaveable(editingId) { mutableStateOf(initialActivity?.notes.orEmpty()) }
    var duration by rememberSaveable(editingId) { mutableStateOf(initialActivity?.durationMinutes?.toString().orEmpty()) }
    var categoryName by rememberSaveable(editingId) { mutableStateOf(initialActivity?.category?.name.orEmpty()) }
    var categoryMenuOpen by remember { mutableStateOf(false) }
    val category = ActivityCategory.entries.firstOrNull { it.name == categoryName }
    var attempted by rememberSaveable(editingId) { mutableStateOf(false) }
    var activityDate by rememberSaveable(editingId) { mutableStateOf(initialActivity?.date ?: sourceDate) }
    var locationJson by rememberSaveable(editingId) { mutableStateOf(Json.encodeToString(initialActivity?.location)) }
    var locationQuery by rememberSaveable(editingId) { mutableStateOf("") }
    val location = remember(locationJson) { Json.decodeFromString<ActivityLocation?>(locationJson) }
    val validLocation = validActivityLocation(location) && (location != null || locationQuery.isBlank())
    val selectedDay = days.selectionOrFirst(activityDate)
    val validDate = selectedDay.toString() == activityDate
    val errors = if (attempted) validateActivityForm(name, startTime, notes, duration) else ActivityFormErrors()
    val busy = state.isLoading || state.isSaving
    val needsReview = pendingSave || state.needsSaveReview
    val saving by rememberUpdatedState(state.isSaving)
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
                    Text(if (editingId == null) "New activity" else "Edit activity",
                        style = MaterialTheme.typography.headlineSmall, fontFamily = FontFamily.Serif, fontWeight = FontWeight.Bold)
                    Text(displayDate(selectedDay), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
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
            OutlinedTextField(
                value = startTime, onValueChange = { startTime = it }, label = { Text("Start time") },
                placeholder = { Text("09:00") }, modifier = Modifier.fillMaxWidth(), singleLine = true,
                enabled = !state.isSaving, shape = RoundedCornerShape(12.dp),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Ascii, imeAction = ImeAction.Next),
                isError = errors.startTime != null, supportingText = { Text(errors.startTime ?: "HH:mm, for example 09:00") },
            )
            OutlinedTextField(
                value = duration, onValueChange = { duration = it }, label = { Text("Duration in minutes (optional)") },
                placeholder = { Text("90") }, modifier = Modifier.fillMaxWidth(), singleLine = true,
                enabled = !state.isSaving, shape = RoundedCornerShape(12.dp),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Next),
                isError = errors.durationMinutes != null,
                supportingText = {
                    val end = activityEndTime(startTime.trim(), duration.trim().toIntOrNull())
                    Text(errors.durationMinutes ?: if (end != null) "Ends at ${end.time}${if (end.nextDay) " (+1 day)" else ""}"
                        else "Leave empty, or enter 1 to 1440 minutes.")
                },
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
            OutlinedTextField(
                value = notes, onValueChange = { notes = it }, label = { Text("Notes (optional)") },
                modifier = Modifier.fillMaxWidth(), enabled = !state.isSaving, minLines = 3, maxLines = 5,
                shape = RoundedCornerShape(12.dp), isError = errors.notes != null,
                supportingText = if (errors.notes != null) { { Text(errors.notes) } } else null,
            )
            PlaceLocationField(api, location, locationQuery, enabled = !busy,
                onQueryChange = { locationQuery = it }, onSelect = { locationJson = Json.encodeToString(it) })
            state.saveError?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            state.reviewedActivity?.let { saved ->
                Text("Currently saved: ${saved.name} · ${saved.date} at ${saved.startTime}",
                    style = MaterialTheme.typography.bodyMedium)
                Text("Saved duration: ${saved.durationMinutes?.let(::activityDurationLabel) ?: "None"} · Category: ${saved.category?.label ?: "None"}",
                    style = MaterialTheme.typography.bodySmall)
                saved.location?.let { Text("Saved location: ${it.name}, ${it.address}", style = MaterialTheme.typography.bodySmall) }
                Text("Saved notes: ${saved.notes ?: "None"}", style = MaterialTheme.typography.bodySmall)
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
            Button(enabled = !busy && !needsReview && !state.reviewedActivityMissing && state.hasLoaded && !state.notFound && validDate && validLocation, onClick = {
                attempted = true
                if (validLocation && validDate && validateActivityForm(name, startTime, notes, duration).isValid)
                    onSave(name, startTime, notes, activityDate, location, duration.trim().toIntOrNull(), category)
            }, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(12.dp)) {
                Text(if (state.isSaving) "Saving…" else if (editingId == null) "Add activity" else "Save changes",
                    modifier = Modifier.padding(vertical = 6.dp))
            }
            TextButton(enabled = !state.isSaving, onClick = onDismiss, modifier = Modifier.fillMaxWidth()) { Text("Cancel") }
        }
    }
}
