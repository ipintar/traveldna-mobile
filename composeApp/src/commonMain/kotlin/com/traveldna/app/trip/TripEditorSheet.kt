package com.traveldna.app.trip

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun TripEditorSheet(
    trip: Trip,
    state: TripEditUiState,
    pendingSave: Boolean,
    onRefresh: () -> Unit,
    onDismiss: () -> Unit,
    onSave: (String, String, String) -> Unit,
) {
    var name by rememberSaveable(trip.id) { mutableStateOf(trip.name) }
    var startDate by rememberSaveable(trip.id) { mutableStateOf(trip.startDate) }
    var endDate by rememberSaveable(trip.id) { mutableStateOf(trip.endDate) }
    var reviewed by rememberSaveable(trip.id) { mutableStateOf(false) }
    var attempted by rememberSaveable(trip.id) { mutableStateOf(false) }
    val errors = if (attempted) validateTripForm(name, startDate, endDate) else TripFormErrors()
    val busy = state.isRefreshing || state.isSaving
    val needsReview = pendingSave || state.needsReview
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
                    Text("Edit trip",
                        style = MaterialTheme.typography.headlineSmall, fontFamily = FontFamily.Serif, fontWeight = FontWeight.Bold)
                    Text("Update the name and dates.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                IconButton(enabled = !state.isSaving, onClick = onDismiss,
                    modifier = Modifier.semantics { contentDescription = "Close trip form" }) {
                    Text("×", fontSize = 26.sp)
                }
            }
            OutlinedTextField(
                value = name, onValueChange = { name = it }, label = { Text("Trip name") },
                modifier = Modifier.fillMaxWidth(), singleLine = true, enabled = !busy,
                shape = RoundedCornerShape(12.dp), keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                isError = errors.name != null,
                supportingText = if (errors.name != null) { { Text(errors.name) } } else null,
            )
            OutlinedTextField(
                value = startDate, onValueChange = { startDate = it }, label = { Text("Start date") },
                modifier = Modifier.fillMaxWidth(), singleLine = true,
                enabled = !busy, shape = RoundedCornerShape(12.dp),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Ascii, imeAction = ImeAction.Next),
                isError = errors.startDate != null, supportingText = { Text(errors.startDate ?: "YYYY-MM-DD") },
            )
            OutlinedTextField(
                value = endDate, onValueChange = { endDate = it }, label = { Text("End date") },
                modifier = Modifier.fillMaxWidth(), singleLine = true, enabled = !busy,
                shape = RoundedCornerShape(12.dp),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Ascii, imeAction = ImeAction.Done),
                isError = errors.endDate != null, supportingText = { Text(errors.endDate ?: "YYYY-MM-DD") },
            )
            Text("Activities must stay within the trip dates. Move or delete activities before excluding their days.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            state.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            if (needsReview && !state.isSaving) {
                Text("Refresh and check the saved trip before trying again. Your entries will be kept.")
                TextButton(enabled = !busy, onClick = { reviewed = true; onRefresh() }) { Text("Refresh trip") }
            }
            if (reviewed && !busy && !needsReview) {
                Text("Currently saved: ${trip.name}, ${trip.startDate} – ${trip.endDate}.", style = MaterialTheme.typography.bodySmall)
            }
            if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            Button(enabled = !busy && !needsReview, onClick = {
                attempted = true
                if (validateTripForm(name, startDate, endDate).isValid) onSave(name, startDate, endDate)
            }, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(12.dp)) {
                Text(if (state.isSaving) "Saving…" else "Save changes",
                    modifier = Modifier.padding(vertical = 6.dp))
            }
            TextButton(enabled = !state.isSaving, onClick = onDismiss, modifier = Modifier.fillMaxWidth()) { Text("Cancel") }
        }
    }
}
