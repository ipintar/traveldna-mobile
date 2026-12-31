package com.traveldna.app.auth

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.Alignment
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import com.traveldna.app.trip.TripsScreen
import com.traveldna.app.trip.TripsApi
import com.traveldna.app.trip.TripEventSource
import com.traveldna.app.trip.TripLiveUpdates
import com.traveldna.app.notification.NotificationDestination
import com.traveldna.app.notification.NotificationsState
import com.traveldna.app.notification.NotificationsMenu
import com.traveldna.app.notification.ProfileAvatar
import com.traveldna.app.offline.*
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle

@Composable
fun AccountScreen(apiBaseUrl: String, configuration: AuthConfiguration, storage: SessionStorage, modifier: Modifier,
    backHandler: @Composable (Boolean, () -> Unit) -> Unit, retainedController: AuthState? = null, heading: @Composable () -> Unit) {
    val controller = retainedController ?: remember(configuration, storage) { AuthState(configuration, storage) }
    DisposableEffect(controller) { onDispose { if (retainedController == null) controller.close() } }
    val state by controller.state.collectAsState()
    val offline=rememberOfflineVault(apiBaseUrl+configuration.url)
    var showOffline by remember { mutableStateOf(false) }
    LaunchedEffect(state.userId) { state.userId?.let { offline.activate(it) } }
    backHandler(showOffline) { showOffline=false }
    if(showOffline) { OfflineLibrary(offline,state.userId) { showOffline=false }; return }
    backHandler(state.userId == null && state.form != AccountForm.SIGN_IN && !state.busy) {
        controller.launch { showForm(AccountForm.SIGN_IN) }
    }
    if (state.initializing) {
        Column(modifier, verticalArrangement = Arrangement.spacedBy(24.dp)) {
            heading(); LinearProgressIndicator(Modifier.fillMaxWidth()); Text("Restoring your plans…")
            TextButton(onClick={ showOffline=true }) { Text("Saved offline plans") }
        }
    } else if (state.userId == null || state.busy) {
        AccountFormScreen(controller, state, modifier, heading) { showOffline=true }
    } else {
        val userId = state.userId!!
        key(userId, state.generation) {
            val session = remember(controller, userId, state.generation) { controller.apiSession(userId, state.generation) }
            val api = remember(apiBaseUrl, session) { TripsApi(apiBaseUrl, session = session) }
            DisposableEffect(api) { onDispose { api.close() } }
            val notifications = remember(api) { NotificationsState(api) }
            var notificationsOpen by remember { mutableStateOf(false) }
            var destination by remember { mutableStateOf<NotificationDestination?>(null) }
            var tripsRevision by remember(api) { mutableLongStateOf(0L) }
            val live = remember(api) { TripLiveUpdates(TripEventSource { _, changed -> api.connectNotifications(changed) }) }
            val lifecycle = LocalLifecycleOwner.current.lifecycle
            val inboxExpanded by rememberUpdatedState(notificationsOpen)
            LaunchedEffect(live, lifecycle) {
                lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
                    live.run("notifications") {
                        tripsRevision++
                        if (inboxExpanded) notifications.loadPage() else notifications.refreshCount()
                    }
                }
            }
            var accountMenuOpen by remember { mutableStateOf(false) }
            Column(modifier, verticalArrangement = Arrangement.spacedBy(16.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("TravelDNA", modifier = Modifier.weight(1f), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary)
                    NotificationsMenu(notifications, notificationsOpen, { notificationsOpen = it }, { destination = it })
                    Box {
                        ProfileAvatar(state.email, onClick = { accountMenuOpen = true })
                        DropdownMenu(expanded = accountMenuOpen, onDismissRequest = { accountMenuOpen = false },
                            containerColor = MaterialTheme.colorScheme.surface) {
                            Text(state.email ?: "Account", Modifier.widthIn(max = 260.dp).padding(horizontal = 16.dp, vertical = 12.dp),
                                style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                            DropdownMenuItem(text = { Text("Saved offline") }, onClick = { accountMenuOpen=false; showOffline=true })
                            DropdownMenuItem(text = { Text("Sign out") }, onClick = {
                                accountMenuOpen = false; controller.launch { offline.clear(); signOut() }
                            })
                        }
                    }
                }
                CompositionLocalProvider(LocalOfflineAccess provides OfflineAccess(offline,userId)) {
                    TripsScreen(apiBaseUrl, Modifier.weight(1f), backHandler, session = session, suppliedApi = api,
                        notificationDestination = destination, onNotificationHandled = { destination = null }, liveRevision = tripsRevision)
                }
            }
        }
    }
}
