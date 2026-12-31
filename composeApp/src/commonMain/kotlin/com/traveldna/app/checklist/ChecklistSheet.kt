package com.traveldna.app.checklist

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import com.traveldna.app.trip.Trip
import com.traveldna.app.trip.TripsApi
import com.traveldna.app.trip.canEditPlan
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ChecklistSheet(api: TripsApi, trip: Trip, liveRevision: Long, onDismiss: () -> Unit, onUnavailable: () -> Unit) {
    val store = remember(api, trip.id, trip.access) { ChecklistState(api, trip.id, trip.access) }
    val state by store.state.collectAsState()
    val scope = rememberCoroutineScope()
    val canWrite = trip.access.canEditPlan && state.loaded && !state.busy && !state.needsReview
    var draft by rememberSaveable(trip.id, trip.access) { mutableStateOf("") }
    var editing by rememberSaveable(trip.id, trip.access) { mutableStateOf<String?>(null) }
    var deleting by remember { mutableStateOf<ChecklistItem?>(null) }
    LaunchedEffect(store) { store.load() }
    LaunchedEffect(state.unavailable) { if (state.unavailable) onUnavailable() }
    var appliedRevision by remember(store) { mutableStateOf(liveRevision) }
    LaunchedEffect(store, liveRevision, state.busy) {
        if (!state.busy && liveRevision > appliedRevision) {
            appliedRevision = liveRevision
            scope.launch(start = CoroutineStart.UNDISPATCHED) { store.refreshLive() }
        }
    }
    val busy by rememberUpdatedState(state.busy)
    val sheet = rememberBottomSheetState(initialValue = SheetValue.Hidden,
        enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded),
        confirmValueChange = { it != SheetValue.Hidden || !busy })
    ModalBottomSheet(onDismissRequest = { if (!state.busy) onDismiss() }, sheetState = sheet,
        sheetGesturesEnabled = !state.busy, containerColor = MaterialTheme.colorScheme.surface) {
        Column(Modifier.fillMaxWidth().fillMaxHeight(0.9f).imePadding().padding(horizontal = 24.dp).padding(bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Checklist", Modifier.weight(1f), style = MaterialTheme.typography.headlineSmall)
                TextButton(enabled = !state.busy, onClick = { scope.launch { store.load(state.page) } }) { Text("Refresh") }
            }
            Text(if (trip.access.canEditPlan) "Prepare together. Changes are shared with your group." else "Shared preparation list · Read only",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (trip.access.canEditPlan) {
                OutlinedTextField(draft, { draft = it }, singleLine = true, enabled = !state.busy,
                    modifier = Modifier.fillMaxWidth(), label = { Text(if (editing == null) "New item" else "Edit item") },
                    isError = draft.isNotBlank() && !validChecklistText(draft),
                    supportingText = { Text("${draft.trim().length}/200") })
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(enabled = canWrite && validChecklistText(draft), onClick = {
                        val item = state.items.find { it.id == editing }
                        scope.launch {
                            val saved = if (editing == null) store.create(draft) else item?.let { store.rename(it, draft) } == true
                            if (saved) { draft = ""; editing = null }
                        }
                    }) { Text(if (editing == null) "Add item" else "Save") }
                    if (editing != null) TextButton(enabled = !state.busy, onClick = { editing = null; draft = "" }) { Text("Cancel") }
                }
            }
            if (state.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            state.error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
            if (state.needsReview) Text("Refresh and check the list before making another change.", style = MaterialTheme.typography.bodySmall)
            if (state.loaded && state.items.isEmpty()) Text("No checklist items yet.")
            LazyColumn(Modifier.fillMaxWidth().weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                // Keep the count overload: items(List) previously broke Android Studio Live Edit.
                items(state.items.size, key = { state.items[it].id }) { index ->
                    val item = state.items[index]
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = item.completed, enabled = canWrite,
                            onCheckedChange = { checked -> scope.launch { store.complete(item, checked) } },
                            modifier = Modifier.semantics { contentDescription = item.text })
                        Text(item.text, Modifier.weight(1f),
                            textDecoration = if (item.completed) TextDecoration.LineThrough else TextDecoration.None)
                        if (trip.access.canEditPlan) Box {
                            var expanded by remember(item.id) { mutableStateOf(false) }
                            IconButton(enabled = canWrite, onClick = { expanded = true },
                                modifier = Modifier.semantics { contentDescription = "Options for ${item.text}" }) { Text("⋮") }
                            DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                                DropdownMenuItem(text = { Text("Edit") }, onClick = { expanded = false; editing = item.id; draft = item.text })
                                DropdownMenuItem(text = { Text("Delete", color = MaterialTheme.colorScheme.error) },
                                    onClick = { expanded = false; deleting = item })
                            }
                        }
                    }
                }
            }
            if (state.page > 0 || state.hasNext) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                TextButton(enabled = !state.busy && state.page > 0 && editing == null,
                    onClick = { scope.launch { store.load(state.page - 1) } }) { Text("Previous") }
                TextButton(enabled = !state.busy && state.hasNext && editing == null,
                    onClick = { scope.launch { store.load(state.page + 1) } }) { Text("Next") }
            }
            TextButton(enabled = !state.busy, onClick = onDismiss, modifier = Modifier.fillMaxWidth()) { Text("Done") }
        }
    }
    if (trip.access.canEditPlan) deleting?.let { item ->
        AlertDialog(onDismissRequest = { if (!state.busy) deleting = null }, title = { Text("Delete item?") },
            text = { Text(state.error ?: item.text) },
            confirmButton = { TextButton(enabled = canWrite, onClick = {
                scope.launch { if (store.delete(item)) { deleting = null; if (editing == item.id) { editing = null; draft = "" } } }
            }) { Text("Delete") } },
            dismissButton = { TextButton(enabled = !state.busy, onClick = { deleting = null }) { Text("Cancel") } })
    }
}
