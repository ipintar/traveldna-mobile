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
        Column(modifier) { heading(); LinearProgressIndicator(Modifier.fillMaxWidth()); Text("Restoring session…") }
    } else if (state.userId == null || state.busy) {
        var email by remember { mutableStateOf("") }
        // Passwords are deliberately excluded from saved instance state and persistent storage.
        val password = remember { TextFieldState() }
        Column(modifier.verticalScroll(rememberScrollState()).imePadding(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            heading()
            Text("Sign in", style = MaterialTheme.typography.headlineSmall)
            OutlinedTextField(email, { email = it }, label = { Text("Email") }, enabled = !state.busy,
                singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email), modifier = Modifier.fillMaxWidth())
            OutlinedSecureTextField(state = password, label = { Text("Password") }, enabled = !state.busy,
                modifier = Modifier.fillMaxWidth())
            state.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            if (state.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            Button(enabled = !state.busy && email.isNotBlank() && password.text.isNotEmpty(), onClick = {
                val entered = password.text.toString(); password.edit { replace(0, length, "") }
                scope.launch { controller.signIn(email, entered) }
            }) { Text("Sign in") }
            Text("Use your test account. Registration and password recovery are coming next.", style = MaterialTheme.typography.bodySmall)
            if (state.error != null) TextButton(enabled = !state.busy, onClick = { scope.launch { controller.signOut() } }) { Text("Clear saved session") }
        }
    } else {
        val userId = state.userId!!
        key(userId, state.generation) {
            val session = remember(controller, userId, state.generation) { controller.apiSession(userId, state.generation) }
            Column(modifier) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(state.email ?: "Account", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { scope.launch { controller.signOut() } }) { Text("Sign out") }
                }
                TripsScreen(apiBaseUrl, Modifier.weight(1f), backHandler, heading, session)
            }
        }
    }
}
