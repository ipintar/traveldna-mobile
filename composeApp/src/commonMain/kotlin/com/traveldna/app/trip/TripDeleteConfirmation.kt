package com.traveldna.app.trip

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

@Composable
internal fun TripDeleteConfirmation(
    name: String,
    state: TripDeleteUiState,
    requiresCheck: Boolean,
    canDelete: Boolean,
    onDelete: () -> Unit,
    onCheck: () -> Unit,
    onDismiss: () -> Unit,
) {
    val busy = state.isDeleting || state.isChecking
    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        title = { Text("Delete trip?") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Delete \"$name\" and all its activities? This cannot be undone.")
                state.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                if (requiresCheck && !busy) Text("Check whether the trip still exists before deleting again.")
                if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            }
        },
        confirmButton = {
            TextButton(enabled = !busy && (requiresCheck || canDelete), onClick = if (requiresCheck) onCheck else onDelete) {
                Text(when {
                    state.isDeleting -> "Deleting…"
                    state.isChecking -> "Checking…"
                    requiresCheck -> "Check trip"
                    else -> "Delete trip"
                }, color = if (requiresCheck) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error)
            }
        },
        dismissButton = {
            TextButton(enabled = !busy, onClick = onDismiss) { Text("Cancel") }
        },
    )
}
