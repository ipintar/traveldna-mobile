package com.traveldna.app.trip

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.DateRangePicker
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDateRangePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.unit.dp
import kotlinx.datetime.LocalDate

private const val datePickerMillisPerDay = 86_400_000L

// Material date pickers use UTC calendar days, not the device's timezone.
internal fun tripDateToPickerMillis(date: String): Long? = runCatching {
    val parsed = LocalDate.parse(date)
    require(parsed.year in 1..9999)
    parsed.toEpochDays() * datePickerMillisPerDay
}.getOrNull()

internal fun tripDateFromPickerMillis(millis: Long): String =
    LocalDate.fromEpochDays(millis.floorDiv(datePickerMillisPerDay)).toString()

internal data class TripDateSelection(val startDate: String, val endDate: String)

internal fun selectedTripDates(start: Long?, end: Long?): TripDateSelection? =
    if (start == null || end == null || end < start) null
    else TripDateSelection(tripDateFromPickerMillis(start), tripDateFromPickerMillis(end))

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun TripDateRangeField(
    startDate: String, endDate: String, enabled: Boolean, error: String?,
    onDatesSelected: (String, String) -> Unit,
) {
    var pickerOpen by rememberSaveable { mutableStateOf(false) }
    val keyboard = LocalSoftwareKeyboardController.current
    val focus = LocalFocusManager.current
    val selection = selectedTripDates(tripDateToPickerMillis(startDate), tripDateToPickerMillis(endDate))
    OutlinedButton(enabled = enabled, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(12.dp),
        onClick = { focus.clearFocus(); keyboard?.hide(); pickerOpen = true }) {
        Column(Modifier.weight(1f).padding(vertical = 4.dp), horizontalAlignment = Alignment.Start,
            verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("Trip dates", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(if (selection == null) "Choose dates" else if (selection.startDate == selection.endDate)
                "${displayDate(LocalDate.parse(selection.startDate))} · 1 day"
                else "${displayDate(LocalDate.parse(selection.startDate))} – ${displayDate(LocalDate.parse(selection.endDate))}",
                style = MaterialTheme.typography.bodyLarge)
        }
        if (selection != null) Text("Change")
    }
    if (error != null) Text(error, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)

    if (pickerOpen) {
        val initialStart = remember { tripDateToPickerMillis(startDate) }
        val initialEnd = remember { tripDateToPickerMillis(endDate)?.takeIf { initialStart != null && it >= initialStart } }
        val picker = rememberDateRangePickerState(initialSelectedStartDateMillis = initialStart,
            initialSelectedEndDateMillis = initialEnd, yearRange = 1..9999)
        val selected = selectedTripDates(picker.selectedStartDateMillis, picker.selectedEndDateMillis)
        Dialog(onDismissRequest = { pickerOpen = false }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
            Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
                Column(Modifier.fillMaxSize().safeDrawingPadding().imePadding()) {
                    Text("Trip dates", modifier = Modifier.padding(16.dp), style = MaterialTheme.typography.titleLarge)
                    DateRangePicker(state = picker, modifier = Modifier.weight(1f).fillMaxWidth(), title = null)
                    Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Choose the first and last day. For a one-day trip, select the same date twice.",
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                            TextButton(onClick = { pickerOpen = false }) { Text("Cancel") }
                            Button(enabled = enabled && selected != null, onClick = {
                                selected?.let { onDatesSelected(it.startDate, it.endDate); pickerOpen = false }
                            }) { Text("Use dates") }
                        }
                    }
                }
            }
        }
    }
}
