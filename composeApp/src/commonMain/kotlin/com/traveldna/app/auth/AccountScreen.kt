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

@Composable
fun AccountScreen(apiBaseUrl: String, configuration: AuthConfiguration, storage: SessionStorage, modifier: Modifier,
    backHandler: @Composable (Boolean, () -> Unit) -> Unit, retainedController: AuthState? = null, heading: @Composable () -> Unit) {
    val controller = retainedController ?: remember(configuration, storage) { AuthState(configuration, storage) }
    DisposableEffect(controller) { onDispose { if (retainedController == null) controller.close() } }
    val state by controller.state.collectAsState()
    backHandler(state.userId == null && state.form != AccountForm.SIGN_IN && !state.busy) {
        controller.launch { showForm(AccountForm.SIGN_IN) }
    }
    if (state.initializing) {
        Column(modifier, verticalArrangement = Arrangement.spacedBy(24.dp)) {
            heading(); LinearProgressIndicator(Modifier.fillMaxWidth()); Text("Restoring your plans…")
        }
    } else if (state.userId == null || state.busy) {
        AccountFormScreen(controller, state, modifier, heading)
    } else {
        val userId = state.userId!!
        key(userId, state.generation) {
            val session = remember(controller, userId, state.generation) { controller.apiSession(userId, state.generation) }
            var accountMenuOpen by remember { mutableStateOf(false) }
            Column(modifier, verticalArrangement = Arrangement.spacedBy(16.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("TravelDNA", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary)
                    Box {
                        TextButton(onClick = { accountMenuOpen = true }) { Text("Account ▾") }
                        DropdownMenu(expanded = accountMenuOpen, onDismissRequest = { accountMenuOpen = false },
                            containerColor = MaterialTheme.colorScheme.surface) {
                            Text(state.email ?: "Account", Modifier.widthIn(max = 260.dp).padding(horizontal = 16.dp, vertical = 12.dp),
                                style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                            DropdownMenuItem(text = { Text("Sign out") }, onClick = {
                                accountMenuOpen = false; controller.launch { signOut() }
                            })
                        }
                    }
                }
                TripsScreen(apiBaseUrl, Modifier.weight(1f), backHandler, session = session)
            }
        }
    }
}
