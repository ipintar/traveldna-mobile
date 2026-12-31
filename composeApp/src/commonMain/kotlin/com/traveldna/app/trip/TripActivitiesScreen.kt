package com.traveldna.app.trip

import com.traveldna.app.attachment.AttachmentsSheet
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.key
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import kotlinx.coroutines.CoroutineStart
import kotlinx.serialization.json.Json
import kotlinx.serialization.encodeToString
import kotlinx.serialization.decodeFromString

@Composable
internal fun TripActivitiesScreen(
    api: TripsApi, trip: Trip, days: TripDays, selectedDate: String?,
    onSelectDate: (String) -> Unit, modifier: Modifier,
    onUnavailable: () -> Unit = {}, onRefreshTrip: () -> Unit = {},
    liveRevision: Long = 0,
) {
    var attachmentActivity by remember { mutableStateOf<TripActivity?>(null) }
    attachmentActivity?.let { AttachmentsSheet(api,trip,it,liveRevision) { attachmentActivity=null } }
    val readOnly = trip.access == TripRole.VIEWER
    val date = days.selectionOrFirst(selectedDate).toString()
    val store = remember(api, trip.id, date) { ActivitiesState(api, trip.id, date) }
    val state by store.state.collectAsState()
    val scope = rememberCoroutineScope()
    var mapVisible by rememberSaveable(trip.id) { mutableStateOf(false) }
    val mapStore = remember(api, trip.id, date) { ActivityMapState(api, trip.id, date) }
    val mapState by mapStore.state.collectAsState()
    var loadedMapRevision by remember(mapStore) { mutableStateOf(-1L) }
    LaunchedEffect(mapStore, mapVisible, state.mapRevision, state.isLoading, state.isSaving) {
        if (mapVisible && !state.isLoading && !state.isSaving &&
            (!mapStore.state.value.hasLoaded || loadedMapRevision != state.mapRevision)) {
            mapStore.refresh()
            if (mapStore.state.value.hasLoaded && mapStore.state.value.error == null) loadedMapRevision = state.mapRevision
        }
    }
    var editingId by rememberSaveable(trip.id, date) { mutableStateOf<String?>(null) }
    var deletingId by rememberSaveable(trip.id, date) { mutableStateOf<String?>(null) }
    var deletingName by rememberSaveable(trip.id, date) { mutableStateOf("") }
    var showForm by rememberSaveable(trip.id, date) { mutableStateOf(false) }
    var pendingSave by rememberSaveable(trip.id, date) { mutableStateOf(false) }
    var duplicateSourceJson by rememberSaveable(trip.id, date) { mutableStateOf("") }
    var duplicateDate by rememberSaveable(trip.id, duplicateSourceJson) { mutableStateOf(date) }
    var copyDraftJson by rememberSaveable(trip.id) { mutableStateOf("") }
    var copyOpen by rememberSaveable(trip.id) { mutableStateOf(false) }
    val copyDraft = remember(copyDraftJson) { copyDraftJson.takeIf { it.isNotBlank() }?.let { Json.decodeFromString<CreateActivityRequest>(it) } }
    val copying = copyOpen && copyDraft?.date == date
    val formOpen = !readOnly && (showForm || copying)
    val busy = state.isLoading || state.isSaving
    var appliedRevision by remember(store) { mutableStateOf(0L) }
    LaunchedEffect(store, liveRevision, busy, formOpen, pendingSave, state.needsSaveReview, mapState.isSaving) {
        if (liveRevision > appliedRevision && !busy && !formOpen && !pendingSave && !state.needsSaveReview && !mapState.isSaving) {
            appliedRevision = liveRevision
            // This effect observes busy; its own load must not be cancelled when busy becomes true.
            scope.launch(start = CoroutineStart.UNDISPATCHED) { store.refresh() }
        }
    }
    val canChange = !readOnly && state.hasLoaded && !busy && !mapState.isSaving && !pendingSave && !state.needsSaveReview && !state.notFound
    LaunchedEffect(state.notFound, mapState.notFound) {
        if (state.notFound || mapState.notFound) onUnavailable()
    }
    val refresh: () -> Unit = {
        if (readOnly) onRefreshTrip() else scope.launch {
            val id = editingId
            if ((pendingSave || store.state.value.needsSaveReview) && id != null) {
                store.reviewActivity(id)
                if (store.state.value.needsSaveReview) return@launch
            }
            store.refresh()
            if (store.state.value.hasLoaded && store.state.value.error == null && !store.state.value.needsSaveReview) pendingSave = false
        }
    }
    ActivitiesEffect(store)

    if (formOpen && !state.notFound) {
        ActivityEditorSheet(
            api = api, tripId = trip.id, editingId = editingId,
            initialActivity = state.items.find { it.id == editingId },
            initialCopy = copyDraft.takeIf { copying },
            days = days, sourceDate = date,
            state = state, pendingSave = pendingSave,
            onRefresh = {
                val id = editingId
                if (id == null) refresh()
                else scope.launch {
                    store.reviewActivity(id)
                    if (!store.state.value.needsSaveReview) pendingSave = false
                }
            },
            onDismiss = { if (!state.isSaving) {
                showForm = false
                copyOpen = false
                if (!pendingSave && !state.needsSaveReview) { editingId = null; copyDraftJson = "" }
            } },
            onSave = { name, time, notes, targetDate, location, duration, category, link, incoming ->
                pendingSave = true
                scope.launch {
                    val saved = editingId?.let { store.update(it, name, time, notes, targetDate, location, duration, category, link, incoming) }
                        ?: store.create(name, time, notes, location, duration, category, link, incoming)
                    pendingSave = false
                    if (saved) {
                        showForm = false; editingId = null; copyOpen = false; copyDraftJson = ""
                        if (targetDate != date) onSelectDate(targetDate)
                    }
                }
            },
        )
    }
    if (!readOnly && duplicateSourceJson.isNotEmpty()) {
        val source = remember(duplicateSourceJson) { Json.decodeFromString<CreateActivityRequest>(duplicateSourceJson) }
        AlertDialog(
            onDismissRequest = { duplicateSourceJson = "" },
            title = { Text("Duplicate activity") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("Choose a day for a new copy of \"${source.name}\". You can review and change its details before saving.")
                    TripDaySelector(days, duplicateDate, { duplicateDate = it }, enabled = canChange)
                }
            },
            confirmButton = {
                TextButton(enabled = canChange, onClick = {
                    val target = days.selectionOrFirst(duplicateDate).toString()
                    store.clearReview()
                    editingId = null
                    copyDraftJson = Json.encodeToString(source.copy(date = target))
                    copyOpen = true
                    duplicateSourceJson = ""
                    if (target != date) onSelectDate(target)
                }) { Text("Continue") }
            },
            dismissButton = { TextButton(onClick = { duplicateSourceJson = "" }) { Text("Cancel") } },
        )
    }
    if (!readOnly && deletingId != null) {
        AlertDialog(
            onDismissRequest = { if (!state.isSaving) deletingId = null },
            title = { Text("Delete activity?") },
            text = { Text("Delete \"$deletingName\" from this trip? This cannot be undone.") },
            confirmButton = {
                TextButton(enabled = canChange, onClick = {
                    val id = deletingId ?: return@TextButton
                    pendingSave = true
                    scope.launch {
                        store.delete(id)
                        pendingSave = false
                        deletingId = null
                    }
                }) { Text("Delete", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = {
                TextButton(enabled = !state.isSaving, onClick = { deletingId = null }) { Text("Cancel") }
            },
        )
    }
    LazyColumn(modifier, contentPadding = PaddingValues(bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                TripPhotoPlaceholder()
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("YOUR ITINERARY", style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary)
                    Text(trip.name, style = MaterialTheme.typography.headlineLarge,
                        fontFamily = FontFamily.Serif, fontWeight = FontWeight.Bold)
                    Text((if (days.start == days.end) displayDate(days.start)
                        else "${displayDate(days.start)} – ${displayDate(days.end)}") +
                        " · ${days.count} ${if (days.count == 1) "day" else "days"}",
                        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        item { TripDaySelector(days, date, onSelectDate, enabled = !formOpen && !state.isSaving && !mapState.isSaving && deletingId == null) }
        if (state.notFound) {
            item { Text("Trip not found. Return to My Trips to choose another trip.") }
        } else {
            item {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("Daily plan", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                        Text(displayDate(days.selectionOrFirst(date)), style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    if (!readOnly) Button(onClick = { store.clearReview(); editingId = null; copyOpen = false; copyDraftJson = ""; showForm = true }, enabled = canChange,
                        shape = RoundedCornerShape(12.dp), contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp)) {
                        Text("+ Add activity")
                    }
                }
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(modifier = Modifier.weight(1f), shape = RoundedCornerShape(12.dp),
                        selected = !mapVisible, enabled = !mapState.isSaving, onClick = { mapVisible = false }, label = { Text("Timeline") })
                    FilterChip(modifier = Modifier.weight(1f), shape = RoundedCornerShape(12.dp),
                        selected = mapVisible, enabled = !mapState.isSaving, onClick = { mapVisible = true }, label = { Text("Map") })
                    TextButton(onClick = refresh, enabled = !busy && !mapState.isSaving) { Text("Refresh") }
                }
            }
            if (!formOpen) {
                state.saveError?.let { message -> item { Text(message, color = MaterialTheme.colorScheme.error) } }
                if (pendingSave && !state.isSaving) item {
                    Text("A previous change was interrupted. Refresh and check the timeline before submitting again.")
                }
            }
            state.message?.let { message -> item { Text(message, color = MaterialTheme.colorScheme.primary) } }
            if (mapVisible) {
                item(key = "activity-map") {
                    key(date) {
                        ActivityDayMap(mapState,
                            onRetry = { scope.launch { mapStore.refresh() } },
                            onLoadMore = { scope.launch { mapStore.loadMore() } },
                            enabled = !busy && !formOpen, canEdit = !readOnly,
                            onUpdateConnection = { source, target, mode ->
                                if (store.state.value.isLoading || store.state.value.isSaving) false
                                else mapStore.updateConnection(source, target, mode)
                            })
                    }
                }
            } else {
                if (state.isLoading) item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
                state.error?.let { message -> item {
                    Text(message, color = MaterialTheme.colorScheme.error)
                    TextButton(enabled = !busy, onClick = { scope.launch { store.retry() } }) { Text("Retry") }
                } }
                if (state.hasLoaded && !state.isLoading && state.error == null && state.items.isEmpty()) item {
                    Card(Modifier.fillMaxWidth(), shape = RoundedCornerShape(20.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)) {
                        Column(Modifier.padding(24.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("Your day is open", style = MaterialTheme.typography.titleLarge, fontFamily = FontFamily.Serif)
                            Text(if (readOnly) "The owner hasn’t added any activities for this day yet."
                                else "Add your first activity to start planning.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
                // Use the count overload to preserve the Live Edit workaround in TripsScreen.
                items(count = state.items.size, key = { state.items[it].id }) { index ->
                    val activity = state.items[index]
                    TimelineActivity(activity, index < state.items.lastIndex, enabled = !busy && !formOpen,
                        canEdit = canChange, onAttachments = { attachmentActivity=activity },
                        onEdit = { store.clearReview(); copyOpen = false; copyDraftJson = ""; editingId = activity.id; showForm = true },
                        onDuplicate = { duplicateSourceJson = Json.encodeToString(activity.toCreateRequest()) },
                        onDelete = { deletingId = activity.id; deletingName = activity.name })
                }
                if (state.hasNext) item {
                    TextButton(modifier = Modifier.fillMaxWidth(), enabled = !busy && state.failedPage == null,
                        onClick = { scope.launch { store.loadMore() } }) { Text("Load more activities") }
                }
                if (state.items.any { it.location != null }) item { PlaceAttribution() }
            }
        }
    }
}

@Composable
private fun ActivitiesEffect(store: ActivitiesState) {
    LaunchedEffect(store) { store.refresh() }
}

@Composable
private fun TripPhotoPlaceholder() {
    Box(Modifier.fillMaxWidth().aspectRatio(2.6f).clip(RoundedCornerShape(24.dp))) {
        TripCoverPlaceholder(Modifier.matchParentSize())
    }
}

@Composable
private fun TimelineActivity(
    activity: TripActivity, hasNext: Boolean, enabled: Boolean, onEdit: () -> Unit, onDuplicate: () -> Unit, onDelete: () -> Unit,
    canEdit: Boolean = true, onAttachments: () -> Unit,
) {
    val color = MaterialTheme.colorScheme.primary
    var menuOpen by remember(activity.id) { mutableStateOf(false) }
    val uriHandler = LocalUriHandler.current
    var mapOpenFailed by remember(activity.id, activity.location) { mutableStateOf(false) }
    var linkOpenFailed by remember(activity.id, activity.link) { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Column(Modifier.width(56.dp).padding(top = 18.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(activity.startTime, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary)
            activityEndTime(activity.startTime, activity.durationMinutes)?.let { end ->
                Text("–${end.time}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (end.nextDay) Text("+1 day", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Canvas(Modifier.width(10.dp).fillMaxHeight()) {
            val marker = Offset(size.width / 2, 27.dp.toPx())
            if (hasNext) drawLine(color.copy(alpha = 0.2f), marker,
                Offset(marker.x, size.height + 16.dp.toPx() + marker.y), 2.dp.toPx())
            drawCircle(color.copy(alpha = 0.14f), radius = 5.dp.toPx(), center = marker)
            drawCircle(color, radius = 4.dp.toPx(), center = marker)
        }
        Card(Modifier.weight(1f), shape = RoundedCornerShape(20.dp),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
            Row(Modifier.padding(start = 16.dp, top = 4.dp, end = 2.dp, bottom = 12.dp), verticalAlignment = Alignment.Top) {
                Column(Modifier.weight(1f).padding(top = 12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(activity.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    activity.category?.let { category ->
                        Surface(color = MaterialTheme.colorScheme.secondaryContainer, shape = RoundedCornerShape(6.dp)) {
                            Text(category.label, modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSecondaryContainer)
                        }
                    }
                    activity.durationMinutes?.let { Text(activityDurationLabel(it), style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant) }
                    activity.location?.let { location ->
                        Text(location.name, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary)
                        Text(location.address, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                    activity.notes?.let { ActivityNotes(it) }
                    if (mapOpenFailed) Text("Could not open maps. Check that a maps app or browser is available, then try again.",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                    if (linkOpenFailed) Text("Could not open the link. Check that a browser is available, then try again.",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                }
                Box {
                    IconButton(enabled = enabled, onClick = { menuOpen = true },
                        modifier = Modifier.semantics { contentDescription = "Options for ${activity.name}" }) {
                        Text("⋮", fontSize = 26.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    DropdownMenu(expanded = menuOpen && enabled, onDismissRequest = { menuOpen = false },
                        containerColor = MaterialTheme.colorScheme.surface) {
                        normalizedActivityLink(activity.link)?.takeIf { validActivityLink(it) }?.let { link ->
                            DropdownMenuItem(text = { Text("Open link") }, onClick = {
                                menuOpen = false
                                linkOpenFailed = !openActivityLink(link, uriHandler::openUri)
                            })
                        }
                        activity.location?.takeIf { validActivityLocation(it) }?.let { location ->
                            DropdownMenuItem(text = { Text("Open in maps") }, onClick = {
                                menuOpen = false
                                mapOpenFailed = !openActivityMap(location, uriHandler::openUri)
                            })
                        }
                        DropdownMenuItem(text = { Text("Attachments") }, onClick = { menuOpen=false; onAttachments() })
                        if (canEdit) DropdownMenuItem(text = { Text("Edit") }, onClick = { menuOpen = false; onEdit() })
                        if (canEdit) DropdownMenuItem(text = { Text("Duplicate") }, onClick = { menuOpen = false; onDuplicate() })
                        if (canEdit) DropdownMenuItem(text = { Text("Delete", color = MaterialTheme.colorScheme.error) },
                            onClick = { menuOpen = false; onDelete() })
                    }
                }
            }
        }
    }
}

@Composable
private fun ActivityNotes(notes: String) {
    var expanded by rememberSaveable(notes) { mutableStateOf(false) }
    var truncated by remember(notes) { mutableStateOf(false) }
    Text(notes, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
        maxLines = if (expanded) Int.MAX_VALUE else 3, overflow = TextOverflow.Ellipsis,
        onTextLayout = { if (!expanded) truncated = it.hasVisualOverflow })
    if (truncated || expanded) TextButton(onClick = { expanded = !expanded }, contentPadding = PaddingValues(0.dp)) {
        Text(if (expanded) "Show less" else "Read notes", style = MaterialTheme.typography.labelMedium)
    }
}
