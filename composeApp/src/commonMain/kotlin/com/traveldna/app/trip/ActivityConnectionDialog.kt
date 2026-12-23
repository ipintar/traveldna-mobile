package com.traveldna.app.trip

import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role

@Composable
internal fun ActivityConnectionDialog(source: ActivityMapPoint, target: ActivityMapPoint, saving: Boolean,
    error: String?, needsReview: Boolean, onDismiss: () -> Unit, onSave: (TransportMode?) -> Unit) {
    var modeName by rememberSaveable(source.id, target.id) { mutableStateOf(connectionMode(source, target)?.name) }
    AlertDialog(
        onDismissRequest = { if (!saving) onDismiss() },
        title = { Text("Travel to next activity") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text("${source.name} → ${target.name}")
                Text("Schematic connection only. No route or travel time is calculated.", style = MaterialTheme.typography.bodySmall)
                for (mode in listOf(null) + TransportMode.entries) {
                    val enabled = !saving && !needsReview
                    Row(Modifier.fillMaxWidth().clickable(enabled = enabled, role = Role.RadioButton) { modeName = mode?.name },
                        verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(selected = modeName == mode?.name, onClick = null, enabled = enabled)
                        Text(mode?.label ?: "Not specified")
                    }
                }
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = {
            TextButton(enabled = !saving && !needsReview, onClick = { onSave(modeName?.let(TransportMode::valueOf)) }) {
                Text(if (saving) "Saving…" else "Save")
            }
        },
        dismissButton = { TextButton(enabled = !saving, onClick = onDismiss) { Text("Cancel") } },
    )
}
