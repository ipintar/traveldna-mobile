package com.traveldna.app.trip

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.IconButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import org.maplibre.compose.camera.CameraFit
import org.maplibre.compose.camera.CameraPosition
import org.maplibre.compose.camera.DpPadding
import org.maplibre.compose.expression.dsl.const
import org.maplibre.compose.expression.dsl.feature
import org.maplibre.compose.expression.dsl.asString
import org.maplibre.compose.expression.dsl.eq
import org.maplibre.compose.expression.dsl.neq
import org.maplibre.compose.expression.dsl.and
import org.maplibre.compose.interaction.ClickResult
import org.maplibre.compose.layer.CircleLayer
import org.maplibre.compose.layer.SymbolLayer
import org.maplibre.compose.layer.LineLayer
import org.maplibre.compose.expression.value.LineCap
import org.maplibre.compose.expression.value.LineJoin
import org.maplibre.compose.map.MaplibreMap
import org.maplibre.compose.map.rememberMapState
import org.maplibre.compose.source.GeoJsonData
import org.maplibre.compose.source.rememberGeoJsonSource
import org.maplibre.compose.style.BaseStyle
import org.maplibre.compose.style.StyleLoadState
import org.maplibre.spatialk.geojson.Position

// Public tile service: no Geoapify server key is sent to the app or the tile provider.
private const val activityMapStyle = "https://tiles.openfreemap.org/styles/liberty"

@Composable
internal fun ActivityDayMap(state: ActivityMapUiState, onRetry: () -> Unit, onLoadMore: () -> Unit,
    enabled: Boolean, onUpdateConnection: suspend (String, String, TransportMode?) -> Boolean, canEdit: Boolean = true) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (state.isLoading) LinearProgressIndicator(Modifier.fillMaxWidth())
        if (state.notFound) Text("Trip not found. Return to My Trips to choose another trip.")
        state.error?.let {
            Text(it, color = MaterialTheme.colorScheme.error)
            TextButton(enabled = !state.isLoading && !state.isSaving, onClick = onRetry) { Text("Retry locations") }
        }
        state.saveError?.let {
            Text(it, color = MaterialTheme.colorScheme.error)
            TextButton(enabled = !state.isLoading && !state.isSaving, onClick = onRetry) { Text("Refresh locations") }
        }
        if (state.hasLoaded && state.items.isEmpty() && state.error == null) {
            Text(if (canEdit) "No saved locations for this day. Add a location to an activity to show it here."
                else "No saved locations for this day.")
        }
        if (state.items.isNotEmpty()) {
            MapWithMarkers(state, enabled, onUpdateConnection, canEdit)
            Text("Arrows connect consecutive saved locations. Lines are schematic, not navigation routes.",
                style = MaterialTheme.typography.bodySmall)
            Text("${state.items.size} located activities${if (state.hasNext) " loaded · partial day" else ""}. Activities without a location are not shown.",
                style = MaterialTheme.typography.bodySmall)
            if (state.hasNext) {
                if (state.atLimit) Text("Showing the first $maxActivityMapPoints locations. Use Plan to view the remaining activities.",
                    style = MaterialTheme.typography.bodySmall)
                else TextButton(enabled = !state.isLoading && !state.isSaving, onClick = onLoadMore) { Text("Load more locations") }
            }
            PlaceAttribution()
        }
    }
}

@Composable
private fun MapWithMarkers(state: ActivityMapUiState, enabled: Boolean,
    onUpdateConnection: suspend (String, String, TransportMode?) -> Boolean, canEdit: Boolean) {
    val points = state.items
    var retry by remember { mutableStateOf(0) }
    var selectedId by remember { mutableStateOf<String?>(null) }
    var showList by remember { mutableStateOf(false) }
    var editingConnection by remember { mutableStateOf(false) }
    val selected = points.find { it.id == selectedId }
    val scope = rememberCoroutineScope()
    val markerColor = MaterialTheme.colorScheme.primary
    val outlineColor = MaterialTheme.colorScheme.surface
    val selectedColor = MaterialTheme.colorScheme.tertiary
    val numberColor = MaterialTheme.colorScheme.onPrimary
    val selectedNumberColor = MaterialTheme.colorScheme.onTertiary
    val lineColors = mapOf(null to MaterialTheme.colorScheme.outline, TransportMode.CAR to markerColor,
        TransportMode.BUS to Color(0xFFB05D13), TransportMode.WALK to MaterialTheme.colorScheme.secondary,
        TransportMode.FLIGHT to Color(0xFF7852A9), TransportMode.BOAT to Color(0xFF2479B5))
    val data = remember(points) { activityMapGeoJson(points) }
    val connectionsData by produceState("""{"type":"FeatureCollection","features":[]}""", points) {
        value = withContext(Dispatchers.Default) { activityConnectionsGeoJson(schematicConnections(points)) }
    }
    val positions = remember(points) { points.map { Position(latitude = it.latitude, longitude = it.longitude) } }
    key(retry) {
        val map = rememberMapState(baseStyle = BaseStyle.Uri(activityMapStyle),
            initialCameraPosition = CameraPosition(center = positions.first(), zoom = 13.0)) {
            val source = rememberGeoJsonSource(GeoJsonData.JsonString(data))
            val connections = rememberGeoJsonSource(GeoJsonData.JsonString(connectionsData))
            for (mode in listOf(null) + TransportMode.entries) {
                val modeFilter = feature["mode"] eq const(mode?.name ?: "UNSPECIFIED")
                LineLayer(id = "connection-${mode?.name}", source = connections) {
                    filter = modeFilter and (feature["kind"] eq const("path"))
                    color = const(lineColors.getValue(mode))
                    width = const(2.dp)
                    cap = const(LineCap.Round)
                    join = const(LineJoin.Round)
                    dasharray = when (mode) {
                        TransportMode.CAR -> null
                        TransportMode.WALK -> const(listOf(0.5f, 2f))
                        TransportMode.BUS -> const(listOf(2f, 2f))
                        TransportMode.FLIGHT -> const(listOf(6f, 3f))
                        TransportMode.BOAT -> const(listOf(4f, 3f))
                        null -> const(listOf(2f, 3f))
                    }
                }
                LineLayer(id = "connection-arrow-${mode?.name}", source = connections) {
                    filter = modeFilter and (feature["kind"] eq const("arrow"))
                    color = const(lineColors.getValue(mode))
                    width = const(3.dp)
                    cap = const(LineCap.Round)
                    join = const(LineJoin.Round)
                }
            }
            // Draw the selected marker last so its circle and number stay above nearby markers.
            for (highlighted in listOf(false, true)) {
                val selectedFilter = feature["activityId"] eq const(selectedId.orEmpty())
                val otherFilter = feature["activityId"] neq const(selectedId.orEmpty())
                CircleLayer(id = "activities-$highlighted", source = source) {
                    filter = if (highlighted) selectedFilter else otherFilter
                    color = const(if (highlighted) selectedColor else markerColor)
                    radius = const(if (highlighted) 18.dp else 15.dp)
                    strokeColor = const(outlineColor)
                    strokeWidth = const(if (highlighted) 4.dp else 2.dp)
                    interactions {
                        hitPadding = 12.dp
                        onClick { event ->
                            selectedId = event.hits.firstOrNull()?.feature?.properties?.get("activityId")?.jsonPrimitive?.contentOrNull
                            ClickResult.Consume
                        }
                    }
                }
                SymbolLayer(id = "activity-numbers-$highlighted", source = source) {
                    filter = if (highlighted) selectedFilter else otherFilter
                    textField = feature["number"].asString()
                    textFont = const(listOf("Noto Sans Regular"))
                    textSize = const(12.sp)
                    textColor = const(if (highlighted) selectedNumberColor else numberColor)
                    textAllowOverlap = const(true)
                    textIgnorePlacement = const(true)
                }
            }
        }
        suspend fun fit() {
            val camera = map.cameraForCoordinates(positions,
                CameraFit(margin = DpPadding(left = 40.dp, top = 40.dp, right = 40.dp, bottom = 40.dp))) ?: return
            map.moveCamera(camera.copy(zoom = minOf(camera.zoom, 15.0)).toCameraUpdate())
        }
        LaunchedEffect(map, positions) { fit() }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TextButton(onClick = { scope.launch { fit() } }) { Text("Show all") }
            TextButton(onClick = { showList = true }) { Text("Choose activity") }
        }
        // A bounded map prevents an unbounded native surface inside the daily-plan list.
        Card(Modifier.fillMaxWidth().height(420.dp)) {
            MaplibreMap(Modifier.fillMaxSize(), state = map)
        }
        when (map.style.loadState) {
            is StyleLoadState.Failed -> {
                Text("Could not load the map. Check your connection and try again.", color = MaterialTheme.colorScheme.error)
                TextButton(onClick = { retry++ }) { Text("Retry map") }
            }
            StyleLoadState.Loading, StyleLoadState.Pending -> Text("Loading map…", style = MaterialTheme.typography.bodySmall)
            else -> Unit
        }
        if (showList) {
            AlertDialog(onDismissRequest = { showList = false }, title = { Text("Located activities") },
                text = {
                    LazyColumn(Modifier.height(300.dp)) {
                        // Keep the Live Edit count-overload workaround used by the timeline.
                        items(count = points.size, key = { points[it].id }) { index ->
                            val point = points[index]
                            TextButton(onClick = {
                                selectedId = point.id
                                showList = false
                                map.moveCamera(CameraPosition(Position(latitude = point.latitude, longitude = point.longitude), 15.0).toCameraUpdate())
                            }) { Text("${index + 1}. ${point.startTime} · ${point.name}") }
                        }
                    }
                }, confirmButton = { TextButton(onClick = { showList = false }) { Text("Close") } })
        }
    }
    selected?.let { point ->
        val uri = LocalUriHandler.current
        var openFailed by remember(point.id) { mutableStateOf(false) }
        var menuOpen by remember(point.id) { mutableStateOf(false) }
        val index = points.indexOfFirst { it.id == point.id }
        val next = points.getOrNull(index + 1)
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("${index + 1}. ${point.name}", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                    androidx.compose.foundation.layout.Box {
                        IconButton(onClick = { menuOpen = true }, modifier = Modifier.semantics { contentDescription = "Activity map options" }) { Text("⋮") }
                        DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                            DropdownMenuItem(text = { Text("Open in maps") }, onClick = {
                                menuOpen = false
                                openFailed = !openActivityMap(ActivityLocation("saved", point.placeName, point.address, point.latitude, point.longitude), uri::openUri)
                            })
                            if (canEdit && next != null) DropdownMenuItem(text = { Text("Travel to next activity") },
                                enabled = enabled && !state.isLoading && !state.isSaving && !state.needsSaveReview,
                                onClick = { menuOpen = false; editingConnection = true })
                        }
                    }
                }
                Text(buildString {
                    append(point.startTime)
                    activityEndTime(point.startTime, point.durationMinutes)?.let {
                        append(" – ${it.time}${if (it.nextDay) " (+1 day)" else ""}")
                    }
                })
                Text(point.placeName)
                Text(point.address, style = MaterialTheme.typography.bodySmall)
                if (next != null) Text("To ${index + 2}. ${next.name} · ${connectionMode(point, next)?.label ?: "Travel not specified"}",
                    style = MaterialTheme.typography.bodySmall)
                else if (state.hasNext) Text(if (canEdit) "Load more locations to connect the next activity."
                    else "Load more locations to see the rest of the day.", style = MaterialTheme.typography.bodySmall)
                if (openFailed) Text("Could not open maps. Please try again.", color = MaterialTheme.colorScheme.error)
            }
        }
        if (canEdit && editingConnection && next != null) {
            key(point.id, next.id) {
                ActivityConnectionDialog(point, next, state.isSaving, state.saveError, state.needsSaveReview,
                    onDismiss = { editingConnection = false }, onSave = { mode ->
                        scope.launch { if (onUpdateConnection(point.id, next.id, mode)) editingConnection = false }
                    })
            }
        }
    }
}

internal fun activityMapGeoJson(points: List<ActivityMapPoint>): String = buildJsonObject {
    put("type", "FeatureCollection")
    put("features", buildJsonArray {
        points.forEachIndexed { index, point -> add(buildJsonObject {
            put("type", "Feature")
            putJsonObject("properties") {
                put("activityId", point.id)
                put("number", (index + 1).toString())
            }
            putJsonObject("geometry") {
                put("type", "Point")
                // GeoJSON uses longitude first, unlike most UI location APIs.
                putJsonArray("coordinates") { add(kotlinx.serialization.json.JsonPrimitive(point.longitude)); add(kotlinx.serialization.json.JsonPrimitive(point.latitude)) }
            }
        }) }
    })
}.toString()
