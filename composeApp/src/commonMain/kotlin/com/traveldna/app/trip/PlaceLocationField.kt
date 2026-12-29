package com.traveldna.app.trip

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp

@Composable
internal fun PlaceLocationField(
    api: TripsApi, selected: ActivityLocation?, query: String, enabled: Boolean,
    onQueryChange: (String) -> Unit, onSelect: (ActivityLocation?) -> Unit,
) {
    val scope = rememberCoroutineScope()
    val store = remember(api, scope) { PlaceSearchState(api, scope) }
    val state by store.state.collectAsState()
    val currentResults = state.query == query
    // Nearby prioritization stays off until provider latency and device-location behavior are validated.
    LaunchedEffect(query, selected, enabled) {
        if (selected == null && enabled) store.search(query) else store.clear()
    }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        OutlinedTextField(
            value = selected?.name ?: query, onValueChange = { onSelect(null); onQueryChange(it) },
            label = { Text("Location (optional)") }, placeholder = { Text("Colosseum, Rome") },
            enabled = enabled, singleLine = true, modifier = Modifier.fillMaxWidth(),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
            supportingText = { Text(if (selected != null) selected.address else "Type at least 2 characters and choose a result.") },
        )
        if (selected != null || query.isNotEmpty()) {
            TextButton(enabled = enabled, onClick = { onSelect(null); onQueryChange("") }) { Text("Remove location") }
        }
        if (selected == null && currentResults) {
            if (state.isLoading) LinearProgressIndicator(Modifier.fillMaxWidth())
            if (state.error != null) {
                Text(state.error!!, color = MaterialTheme.colorScheme.error)
                TextButton(enabled = enabled && !state.isLoading, onClick = { store.search(query) }) { Text("Retry search") }
            }
            for (location in state.items) {
                Card(enabled = enabled, onClick = { onSelect(location); onQueryChange("") },
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHighest),
                    modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
                    Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(location.name, style = MaterialTheme.typography.titleSmall)
                        Text(location.address, style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
            if (state.hasSearched && state.items.isEmpty() && state.error == null) Text("No places found. Try adding a city or address.")
            if (query.isNotBlank()) Text("Choose a result, or remove the search to save without a location.", style = MaterialTheme.typography.bodySmall)
        }
        if (selected != null || (currentResults && state.items.isNotEmpty())) PlaceAttribution()
    }
}

@Composable
internal fun PlaceAttribution() {
    val styles = TextLinkStyles(style = SpanStyle(color = MaterialTheme.colorScheme.onSurfaceVariant, textDecoration = TextDecoration.Underline))
    Text(buildAnnotatedString {
        append("Powered by ")
        withLink(LinkAnnotation.Url("https://www.geoapify.com/", styles)) { append("Geoapify") }
        append(" · ")
        withLink(LinkAnnotation.Url("https://www.openstreetmap.org/copyright", styles)) { append("© OpenStreetMap") }
    }, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}
