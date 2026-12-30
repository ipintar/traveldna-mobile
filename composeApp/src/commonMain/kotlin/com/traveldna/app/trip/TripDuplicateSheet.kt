package com.traveldna.app.trip

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.datetime.LocalDate

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun TripDuplicateSheet(trip: Trip, state: TripDuplicateUiState, pendingSave: Boolean,
    onDismiss: () -> Unit, onCheckTrips: () -> Unit, onSave: (String, String) -> Unit) {
    var name by rememberSaveable(trip.id) { mutableStateOf("Copy of ${trip.name}".take(120)) }
    var start by rememberSaveable(trip.id) { mutableStateOf(trip.startDate) }
    var pickerOpen by rememberSaveable { mutableStateOf(false) }
    var attempted by rememberSaveable { mutableStateOf(false) }
    val end = duplicateTripEndDate(trip, start)
    val errors = if (attempted) validateTripForm(name, start, end.orEmpty()) else TripFormErrors()
    val needsReview = pendingSave || state.needsReview
    val saving by rememberUpdatedState(state.isSaving)
    val sheet = rememberBottomSheetState(initialValue = SheetValue.Hidden,
        enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded), confirmValueChange = { !saving })
    ModalBottomSheet(onDismissRequest = { if (!state.isSaving) onDismiss() }, sheetState = sheet,
        sheetGesturesEnabled = !state.isSaving, containerColor = MaterialTheme.colorScheme.surface) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).imePadding().padding(horizontal = 24.dp)
            .padding(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Text("Another adventure", style = MaterialTheme.typography.headlineSmall)
            Text("Copy this trip with its activities, places and travel choices. Choose a new name and starting day.",
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            OutlinedTextField(name, { name = it }, label = { Text("Trip name") }, singleLine = true,
                enabled = !state.isSaving && !needsReview, modifier = Modifier.fillMaxWidth(),
                isError = errors.name != null, supportingText = errors.name?.let { message -> { Text(message) } })
            OutlinedButton(enabled = !state.isSaving && !needsReview, onClick = { pickerOpen = true }, modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.weight(1f).padding(vertical = 6.dp)) {
                    Text("Start date", style = MaterialTheme.typography.labelSmall)
                    Text(displayDate(LocalDate.parse(start)))
                }
                Text("Change")
            }
            Text(if (end == null) "Choose an earlier start date so the trip ends by year 9999."
                else "Ends ${displayDate(LocalDate.parse(end))}. The trip keeps the same number of days.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            state.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            if (state.isSaving) LinearProgressIndicator(Modifier.fillMaxWidth())
            if (needsReview && !state.isSaving) {
                Text("The copy may already exist. Return to My trips and refresh the list before creating another copy.")
                Button(onClick = onCheckTrips, modifier = Modifier.fillMaxWidth()) { Text("Check My trips") }
            } else Button(enabled = !state.isSaving && end != null, modifier = Modifier.fillMaxWidth(), onClick = {
                attempted = true
                if (end != null && validateTripForm(name, start, end).isValid) onSave(name, start)
            }) { Text(if (state.isSaving) "Copying…" else "Duplicate trip", Modifier.padding(vertical = 6.dp)) }
            TextButton(enabled = !state.isSaving, onClick = onDismiss, modifier = Modifier.fillMaxWidth()) { Text("Cancel") }
        }
    }
    if (pickerOpen) {
        val picker = rememberDatePickerState(initialSelectedDateMillis = tripDateToPickerMillis(start), yearRange = 1..9999)
        DatePickerDialog(onDismissRequest = { pickerOpen = false }, confirmButton = {
            TextButton(enabled = picker.selectedDateMillis != null, onClick = {
                picker.selectedDateMillis?.let { start = tripDateFromPickerMillis(it) }; pickerOpen = false
            }) { Text("Choose date") }
        }, dismissButton = { TextButton(onClick = { pickerOpen = false }) { Text("Cancel") } }) { DatePicker(picker) }
    }
}
