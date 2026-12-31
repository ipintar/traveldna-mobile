package com.traveldna.app.trip

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import kotlinx.coroutines.CoroutineStart

@Composable
internal expect fun rememberCopyInvitation(): (String) -> Unit

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun TripGroupSheet(api: TripsApi, trip: Trip, onDismiss: () -> Unit, onLeft: () -> Unit, onUnavailable: () -> Unit, liveRevision: Long = 0) {
    val store = remember(api, trip.id) { TripSharingState(api, trip) }
    val state by store.state.collectAsState()
    val scope = rememberCoroutineScope()
    var confirmStop by remember { mutableStateOf(false) }
    var removing by remember { mutableStateOf<TripMember?>(null) }
    var confirmLeave by remember { mutableStateOf(false) }
    var rename by remember { mutableStateOf<String?>(null) }
    val owner = trip.access == TripRole.OWNER
    LaunchedEffect(store) { store.loadMembers() }
    var appliedRevision by remember(store) { mutableStateOf(liveRevision) }
    LaunchedEffect(store, liveRevision, state.busy) {
        if (!state.busy && liveRevision > appliedRevision) {
            appliedRevision = liveRevision
            // Keep the request alive when its busy flag changes this effect's keys.
            scope.launch(start = CoroutineStart.UNDISPATCHED) { store.loadMembers() }
        }
    }
    LaunchedEffect(state.left, state.unavailable) {
        if (state.left) onLeft() else if (state.unavailable) onUnavailable()
    }
    var copied by remember(state.invitation) { mutableStateOf(false) }
    var copyError by remember(state.invitation) { mutableStateOf(false) }
    val copyInvitation = rememberCopyInvitation()
    val busy by rememberUpdatedState(state.busy)
    // Loading starts before the opening animation; only block dismissal while busy.
    val sheet = rememberBottomSheetState(initialValue = SheetValue.Hidden,
        enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded),
        confirmValueChange = { target -> target != SheetValue.Hidden || !busy })
    ModalBottomSheet(onDismissRequest = { if (!state.busy) onDismiss() }, sheetState = sheet,
        sheetGesturesEnabled = !state.busy, containerColor = MaterialTheme.colorScheme.surface) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp).padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Text("Trip group", style = MaterialTheme.typography.headlineSmall)
            Text("The owner manages access. Editors can change the plan; readers can view the trip, activities and map.",
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            state.group?.let { group ->
                Text("${group.totalElements + 1} people", style = MaterialTheme.typography.titleMedium)
                Text(if (group.owner.currentUser) "Trip owner · You" else "Trip owner",
                    style = MaterialTheme.typography.labelLarge)
                if (group.items.isEmpty()) Text("No members on this page.")
                LazyColumn(Modifier.fillMaxWidth().heightIn(max = 280.dp)) {
                    // Keep the count overload: items(List) previously broke Android Studio Live Edit.
                    items(group.items.size, key = { group.items[it].userId }) { index ->
                        val member = group.items[index]
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(member.displayName + if (member.currentUser) " · You" else "")
                                Text(member.role.label, style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            if (owner) Box {
                                var memberMenu by remember(member.userId) { mutableStateOf(false) }
                                TextButton(enabled = !state.busy, onClick = { memberMenu = true }) { Text("⋮") }
                                DropdownMenu(expanded = memberMenu, onDismissRequest = { memberMenu = false }) {
                                    for (role in listOf(TripRole.EDITOR, TripRole.VIEWER)) {
                                        DropdownMenuItem(text = { Text(role.label) }, enabled = !state.busy && member.role != role,
                                            onClick = { memberMenu = false; scope.launch { store.changeRole(member, role) } })
                                    }
                                    DropdownMenuItem(text = { Text("Remove", color = MaterialTheme.colorScheme.error) },
                                        onClick = { memberMenu = false; removing = member })
                                }
                            }
                        }
                    }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    TextButton(enabled = !state.busy && group.page > 0,
                        onClick = { scope.launch { store.loadMembers(previous = true) } }) { Text("Previous") }
                    TextButton(enabled = !state.busy && group.hasNext,
                        onClick = { scope.launch { store.loadMembers(more = true) } }) { Text("Next") }
                }
                if (!owner) {
                    Text("Your group name: ${group.self.displayName}", style = MaterialTheme.typography.bodySmall)
                    TextButton(enabled = !state.busy, onClick = { rename = group.self.displayName }) { Text("Change your name") }
                }
            }
            TextButton(enabled = !state.busy, onClick = { scope.launch { store.loadMembers() } }) { Text("Refresh members") }
            if (owner) state.invitation?.let { invitation ->
                Surface(color = MaterialTheme.colorScheme.secondaryContainer) {
                    Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text("Group code", style = MaterialTheme.typography.labelLarge)
                        SelectionContainer { Text(invitation.code, style = MaterialTheme.typography.bodyMedium) }
                        Text("Reusable · Expires ${invitation.expiresAt.replace('T', ' ').take(16)} UTC",
                            style = MaterialTheme.typography.bodySmall)
                        Button(onClick = {
                            try { copyInvitation(invitation.code); copied = true; copyError = false }
                            catch (_: Exception) { copyError = true }
                        }) { Text(if (copied) "Copied" else "Copy code") }
                        if (copyError) Text("Could not copy. Select the code and copy it manually.", color = MaterialTheme.colorScheme.error)
                    }
                }
            }
            if (state.stopped) Text("Sharing stopped. All member access and invitation codes have been removed.",
                color = MaterialTheme.colorScheme.primary)
            state.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            state.message?.let { Text(it, color = MaterialTheme.colorScheme.primary) }
            if (state.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            if (owner) {
            Button(enabled = !state.busy, modifier = Modifier.fillMaxWidth(),
                onClick = { scope.launch { store.create() } }) { Text("Create new group code") }
            Text("Share one code with multiple people. A new code replaces the previous code and lets removed members rejoin. Existing members keep access.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            TextButton(enabled = !state.busy, onClick = { confirmStop = true }, modifier = Modifier.fillMaxWidth()) {
                Text("Stop sharing", color = MaterialTheme.colorScheme.error)
            }
            } else TextButton(enabled = !state.busy, onClick = { confirmLeave = true }) {
                Text("Leave group", color = MaterialTheme.colorScheme.error)
            }
            TextButton(enabled = !state.busy, onClick = onDismiss, modifier = Modifier.fillMaxWidth()) { Text("Done") }
        }
    }
    if (confirmStop) AlertDialog(onDismissRequest = { confirmStop = false }, title = { Text("Stop sharing?") },
        text = { Text("All members will lose access and all invitation codes will stop working. Your trip stays private to you.") },
        confirmButton = { TextButton(onClick = { confirmStop = false; scope.launch { store.stop() } }) { Text("Stop sharing") } },
        dismissButton = { TextButton(onClick = { confirmStop = false }) { Text("Cancel") } })
    removing?.let { member ->
        AlertDialog(onDismissRequest = { removing = null }, title = { Text("Remove ${member.displayName}?") },
            text = { Text("They will lose access and cannot rejoin with the current code. Creating a new group code will allow them to rejoin.") },
            confirmButton = { TextButton(onClick = { removing = null; scope.launch { store.remove(member) } }) { Text("Remove") } },
            dismissButton = { TextButton(onClick = { removing = null }) { Text("Cancel") } })
    }
    if (confirmLeave) AlertDialog(onDismissRequest = { confirmLeave = false }, title = { Text("Leave group?") },
        text = { Text("This trip will disappear from Shared with me. You can rejoin with a valid group code.") },
        confirmButton = { TextButton(onClick = { confirmLeave = false; scope.launch { store.leave() } }) { Text("Leave") } },
        dismissButton = { TextButton(onClick = { confirmLeave = false }) { Text("Cancel") } })
    rename?.let { name ->
        AlertDialog(onDismissRequest = { rename = null }, title = { Text("Your group name") },
            text = { OutlinedTextField(name, { rename = it }, singleLine = true, label = { Text("Name visible to members") }) },
            confirmButton = { TextButton(enabled = validGroupName(name), onClick = { rename = null; scope.launch { store.rename(name) } }) { Text("Save") } },
            dismissButton = { TextButton(onClick = { rename = null }) { Text("Cancel") } })
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun JoinTripSheet(api: TripsApi, onDismiss: () -> Unit, onJoined: (Trip) -> Unit) {
    val store = remember(api) { JoinTripState(api) }
    val state by store.state.collectAsState()
    val scope = rememberCoroutineScope()
    // Invitation codes are kept only in memory, never saved instance state.
    var code by remember { mutableStateOf("") }
    var displayName by remember { mutableStateOf("") }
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
            OutlinedTextField(displayName, { displayName = it }, label = { Text("Your name in this group") }, singleLine = true,
                enabled = !state.busy, modifier = Modifier.fillMaxWidth())
            Text("Your name is visible to group members. Your private email is not shared.", style = MaterialTheme.typography.bodySmall)
            state.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            if (state.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            Button(enabled = !state.busy && code.isNotBlank() && validGroupName(displayName), modifier = Modifier.fillMaxWidth(), onClick = {
                scope.launch { store.join(code, displayName)?.let { joined -> code = ""; onJoined(joined) } }
            }) { Text("Join trip") }
            TextButton(enabled = !state.busy, onClick = onDismiss, modifier = Modifier.fillMaxWidth()) { Text("Cancel") }
        }
    }
}
