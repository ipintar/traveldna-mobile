package com.traveldna.app.trip

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

@Composable
internal expect fun rememberCopyInvitation(): (String) -> Unit

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun TripSharingSheet(api: TripsApi, trip: Trip, onDismiss: () -> Unit) {
    val store = remember(api, trip.id) { TripSharingState(api, trip) }
    val state by store.state.collectAsState()
    val scope = rememberCoroutineScope()
    var confirmStop by remember { mutableStateOf(false) }
    var copied by remember(state.invitation) { mutableStateOf(false) }
    var copyError by remember(state.invitation) { mutableStateOf(false) }
    val copyInvitation = rememberCopyInvitation()
    val busy by rememberUpdatedState(state.busy)
    val sheet = rememberBottomSheetState(initialValue = SheetValue.Hidden,
        enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded), confirmValueChange = { !busy })
    ModalBottomSheet(onDismissRequest = { if (!state.busy) onDismiss() }, sheetState = sheet,
        sheetGesturesEnabled = !state.busy, containerColor = MaterialTheme.colorScheme.surface) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp).padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Text("Share the adventure", style = MaterialTheme.typography.headlineSmall)
            Text("Invite someone to view this trip, its activities and map. Only you can make changes.",
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            state.invitation?.let { invitation ->
                Surface(color = MaterialTheme.colorScheme.secondaryContainer) {
                    Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text("Invitation code", style = MaterialTheme.typography.labelLarge)
                        SelectionContainer { Text(invitation.code, style = MaterialTheme.typography.bodyMedium) }
                        Text("Single use · Expires ${invitation.expiresAt.replace('T', ' ').take(16)} UTC",
                            style = MaterialTheme.typography.bodySmall)
                        Button(onClick = {
                            try { copyInvitation(invitation.code); copied = true; copyError = false }
                            catch (_: Exception) { copyError = true }
                        }) { Text(if (copied) "Copied" else "Copy code") }
                        if (copyError) Text("Could not copy. Select the code and copy it manually.", color = MaterialTheme.colorScheme.error)
                    }
                }
            }
            if (state.stopped) Text("Sharing stopped. All viewer access and invitation codes have been removed.",
                color = MaterialTheme.colorScheme.primary)
            state.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            if (state.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            Button(enabled = !state.busy, modifier = Modifier.fillMaxWidth(),
                onClick = { scope.launch { store.create() } }) { Text(if (state.invitation == null) "Create invitation" else "Create new code") }
            Text("A new code replaces the previous one. Existing viewers keep access until you stop sharing.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            TextButton(enabled = !state.busy, onClick = { confirmStop = true }, modifier = Modifier.fillMaxWidth()) {
                Text("Stop sharing", color = MaterialTheme.colorScheme.error)
            }
            TextButton(enabled = !state.busy, onClick = onDismiss, modifier = Modifier.fillMaxWidth()) { Text("Done") }
        }
    }
    if (confirmStop) AlertDialog(onDismissRequest = { confirmStop = false }, title = { Text("Stop sharing?") },
        text = { Text("All viewers will lose access and all invitation codes will stop working. Your trip stays private to you.") },
        confirmButton = { TextButton(onClick = { confirmStop = false; scope.launch { store.stop() } }) { Text("Stop sharing") } },
        dismissButton = { TextButton(onClick = { confirmStop = false }) { Text("Cancel") } })
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun JoinTripSheet(api: TripsApi, onDismiss: () -> Unit, onJoined: (Trip) -> Unit) {
    val store = remember(api) { JoinTripState(api) }
    val state by store.state.collectAsState()
    val scope = rememberCoroutineScope()
    // Invitation codes are kept only in memory, never saved instance state.
    var code by remember { mutableStateOf("") }
    val busy by rememberUpdatedState(state.busy)
    val sheet = rememberBottomSheetState(initialValue = SheetValue.Hidden,
        enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded), confirmValueChange = { !busy })
    ModalBottomSheet(onDismissRequest = { if (!state.busy) onDismiss() }, sheetState = sheet,
        sheetGesturesEnabled = !state.busy, containerColor = MaterialTheme.colorScheme.surface) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).imePadding().padding(horizontal = 24.dp).padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Text("Join a trip", style = MaterialTheme.typography.headlineSmall)
            Text("Paste the invitation from the trip owner. You’ll be able to view the plan and map.")
            OutlinedTextField(code, { code = it }, label = { Text("Invitation code") }, singleLine = true,
                enabled = !state.busy, modifier = Modifier.fillMaxWidth())
            state.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            if (state.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            Button(enabled = !state.busy && code.isNotBlank(), modifier = Modifier.fillMaxWidth(), onClick = {
                scope.launch { store.join(code)?.let { joined -> code = ""; onJoined(joined) } }
            }) { Text("Join trip") }
            TextButton(enabled = !state.busy, onClick = onDismiss, modifier = Modifier.fillMaxWidth()) { Text("Cancel") }
        }
    }
}
