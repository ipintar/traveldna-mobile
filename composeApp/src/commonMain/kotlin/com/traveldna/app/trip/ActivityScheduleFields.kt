package com.traveldna.app.trip

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimeInput
import androidx.compose.material3.TimePicker
import androidx.compose.material3.TimePickerDialog
import androidx.compose.material3.isInputValid
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import kotlinx.datetime.LocalTime

private val activityDurationPresets = listOf(15, 30, 45, 60, 90, 120)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ActivityScheduleFields(
    startTime: String, onStartTimeChange: (String) -> Unit,
    duration: String, onDurationChange: (String) -> Unit,
    timeError: String?, durationError: String?, enabled: Boolean,
) {
    var pickerOpen by rememberSaveable { mutableStateOf(false) }
    var durationMenuOpen by remember { mutableStateOf(false) }
    val keyboard = LocalSoftwareKeyboardController.current
    val focus = LocalFocusManager.current
    val iconColor = MaterialTheme.colorScheme.onSurfaceVariant

    OutlinedTextField(
        value = startTime, onValueChange = onStartTimeChange, label = { Text("Start time") },
        placeholder = { Text("09:00") }, modifier = Modifier.fillMaxWidth(), singleLine = true,
        enabled = enabled, shape = RoundedCornerShape(12.dp),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Ascii, imeAction = ImeAction.Next),
        isError = timeError != null, supportingText = { Text(timeError ?: "Choose a time or enter HH:mm.") },
        trailingIcon = {
            IconButton(enabled = enabled, onClick = { focus.clearFocus(); keyboard?.hide(); pickerOpen = true },
                modifier = Modifier.semantics { contentDescription = "Choose start time" }) {
                Canvas(Modifier.size(20.dp)) {
                    drawCircle(iconColor, style = Stroke(1.7.dp.toPx()))
                    drawLine(iconColor, center, Offset(center.x, size.height * 0.25f), 1.7.dp.toPx(), StrokeCap.Round)
                    drawLine(iconColor, center, Offset(size.width * 0.7f, center.y), 1.7.dp.toPx(), StrokeCap.Round)
                }
            }
        },
    )
    Box(Modifier.fillMaxWidth()) {
        OutlinedTextField(
            value = duration, onValueChange = onDurationChange, label = { Text("Duration in minutes (optional)") },
            placeholder = { Text("90") }, modifier = Modifier.fillMaxWidth(), singleLine = true,
            enabled = enabled, shape = RoundedCornerShape(12.dp),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Next),
            isError = durationError != null,
            supportingText = {
                val end = activityEndTime(startTime.trim(), parseActivityDuration(duration))
                Text(durationError ?: if (end != null) "Ends at ${end.time}${if (end.nextDay) " (+1 day)" else ""}"
                    else "Choose a duration or enter 1 to 1440 minutes.")
            },
            trailingIcon = {
                IconButton(enabled = enabled, onClick = { focus.clearFocus(); keyboard?.hide(); durationMenuOpen = true },
                    modifier = Modifier.semantics { contentDescription = "Choose duration" }) { Text("▾") }
            },
        )
        DropdownMenu(expanded = durationMenuOpen && enabled, onDismissRequest = { durationMenuOpen = false }) {
            DropdownMenuItem(text = { Text("No duration") }, onClick = { onDurationChange(""); durationMenuOpen = false })
            for (minutes in activityDurationPresets) {
                DropdownMenuItem(text = { Text(activityDurationLabel(minutes)) },
                    onClick = { onDurationChange(minutes.toString()); durationMenuOpen = false })
            }
        }
    }
    if (pickerOpen) {
        val initial = remember { runCatching {
            require(startTime.trim().length == 5)
            LocalTime.parse(startTime.trim())
        }.getOrDefault(LocalTime(9, 0)) }
        val picker = rememberTimePickerState(initialHour = initial.hour, initialMinute = initial.minute, is24Hour = true)
        var inputMode by rememberSaveable { mutableStateOf(true) }
        TimePickerDialog(
            onDismissRequest = { pickerOpen = false },
            title = { Text("Choose start time") },
            confirmButton = {
                TextButton(enabled = enabled && picker.isInputValid, onClick = {
                    onStartTimeChange(LocalTime(picker.hour, picker.minute).toString())
                    pickerOpen = false
                }) { Text("Set time") }
            },
            dismissButton = { TextButton(onClick = { pickerOpen = false }) { Text("Cancel") } },
            modeToggleButton = { TextButton(onClick = { inputMode = !inputMode }) { Text(if (inputMode) "Use clock" else "Type time") } },
        ) {
            if (inputMode) TimeInput(picker) else TimePicker(picker)
        }
    }
}
