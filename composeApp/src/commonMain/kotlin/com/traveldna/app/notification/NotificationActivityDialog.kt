package com.traveldna.app.notification

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.traveldna.app.trip.TripActivity
import com.traveldna.app.trip.TripsApi
import com.traveldna.app.trip.activityDurationLabel
import kotlinx.coroutines.CancellationException

@Composable
internal fun NotificationActivityDialog(api: TripsApi, tripId: String, activityId: String, onDismiss: () -> Unit) {
    var activity by remember(api, tripId, activityId) { mutableStateOf<TripActivity?>(null) }
    var failed by remember(api, tripId, activityId) { mutableStateOf(false) }
    LaunchedEffect(api, tripId, activityId) {
        try { activity = api.getActivity(tripId, activityId)
        } catch (cancelled: CancellationException) { throw cancelled
        } catch (_: Exception) { failed = true }
    }
    AlertDialog(onDismissRequest = onDismiss, title = { Text(activity?.name ?: "Activity") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                val current = activity
                if (current != null) {
                    Text("${current.date} · ${current.startTime}")
                    current.durationMinutes?.let { Text(activityDurationLabel(it)) }
                    current.location?.let { Text(it.name); Text(it.address, style = MaterialTheme.typography.bodySmall) }
                    current.notes?.takeIf { it.isNotBlank() }?.let { Text(it) }
                } else if (failed) Text("Could not load this activity. It may have been removed. You can still view the daily plan.")
                else LinearProgressIndicator()
            }
        }, confirmButton = { TextButton(onClick = onDismiss) { Text("View daily plan") } })
}
