package com.traveldna.app.auth

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.ui.unit.dp
import androidx.compose.ui.Alignment
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.shape.RoundedCornerShape
import com.traveldna.app.trip.TripsScreen
import kotlinx.coroutines.launch

@Composable
fun AccountScreen(apiBaseUrl: String, configuration: AuthConfiguration, storage: SessionStorage, modifier: Modifier,
    backHandler: @Composable (Boolean, () -> Unit) -> Unit, retainedController: AuthState? = null, heading: @Composable () -> Unit) {
    val controller = retainedController ?: remember(configuration, storage) { AuthState(configuration, storage) }
    DisposableEffect(controller) { onDispose { if (retainedController == null) controller.close() } }
    val state by controller.state.collectAsState()
    val scope = rememberCoroutineScope()
    if (state.initializing) {
        Column(modifier, verticalArrangement = Arrangement.spacedBy(24.dp)) {
            heading(); LinearProgressIndicator(Modifier.fillMaxWidth()); Text("Restoring your plans…")
        }
    } else if (state.userId == null || state.busy) {
        var email by remember { mutableStateOf("") }
        // Passwords are deliberately excluded from saved instance state and persistent storage.
        val password = remember { TextFieldState() }
        Column(modifier.verticalScroll(rememberScrollState()).imePadding(), verticalArrangement = Arrangement.spacedBy(20.dp)) {
            heading()
            Spacer(Modifier.height(12.dp))
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Welcome back", style = MaterialTheme.typography.headlineLarge)
                Text("Sign in to pick up where you left off.", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            OutlinedTextField(email, { email = it }, label = { Text("Email") }, enabled = !state.busy,
                singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email), modifier = Modifier.fillMaxWidth())
            OutlinedSecureTextField(state = password, label = { Text("Password") }, enabled = !state.busy,
                modifier = Modifier.fillMaxWidth())
            state.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            if (state.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            Button(modifier = Modifier.fillMaxWidth(),
                contentPadding = PaddingValues(vertical = 16.dp, horizontal = 24.dp),
                enabled = !state.busy && email.isNotBlank() && password.text.isNotEmpty(), onClick = {
                val entered = password.text.toString(); password.edit { replace(0, length, "") }
                scope.launch { controller.signIn(email, entered) }
            }) { Text("Sign in") }
            Surface(color = MaterialTheme.colorScheme.secondaryContainer, shape = RoundedCornerShape(16.dp)) {
                Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("Your plans stay private", style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSecondaryContainer)
                    Text("Use your existing account. Registration and password recovery are coming soon.",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSecondaryContainer)
                }
            }
            if (state.error != null) TextButton(enabled = !state.busy, onClick = { scope.launch { controller.signOut() } }) { Text("Clear saved session") }
        }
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
                                accountMenuOpen = false; scope.launch { controller.signOut() }
                            })
                        }
                    }
                }
                TripsScreen(apiBaseUrl, Modifier.weight(1f), backHandler, session = session)
            }
        }
    }
}
