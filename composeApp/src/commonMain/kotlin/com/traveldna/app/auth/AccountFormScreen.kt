package com.traveldna.app.auth

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp

@Composable
internal fun AccountFormScreen(controller: AuthState, state: AuthUiState, modifier: Modifier, heading: @Composable () -> Unit, onOffline: () -> Unit = {}) {
    var email by rememberSaveable { mutableStateOf(state.pendingEmail) }
    // Neither passwords nor callback credentials are stored in saved instance state.
    val password = remember(state.form) { TextFieldState() }
    val confirmation = remember(state.form) { TextFieldState() }
    val hasPassword = state.form in listOf(AccountForm.SIGN_IN, AccountForm.SIGN_UP, AccountForm.NEW_PASSWORD)
    val needsConfirmation = state.form == AccountForm.SIGN_UP || state.form == AccountForm.NEW_PASSWORD
    val title = when (state.form) {
        AccountForm.SIGN_IN -> "Welcome back"
        AccountForm.SIGN_UP -> "Your next chapter"
        AccountForm.FORGOT_PASSWORD -> "Forgot password?"
        AccountForm.CHECK_EMAIL -> "Check your inbox"
        AccountForm.NEW_PASSWORD -> "A fresh start"
    }
    Column(modifier.verticalScroll(rememberScrollState()).imePadding(), verticalArrangement = Arrangement.spacedBy(20.dp)) {
        heading()
        TextButton(onClick=onOffline) { Text("Saved offline plans") }
        Spacer(Modifier.height(12.dp))
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(title, style = MaterialTheme.typography.headlineLarge)
            Text(when (state.form) {
                AccountForm.SIGN_IN -> "Sign in to pick up where you left off."
                AccountForm.SIGN_UP -> "Create an account to keep your travel plans private."
                AccountForm.FORGOT_PASSWORD -> "We’ll email you a link to reset your password."
                AccountForm.CHECK_EMAIL -> state.pendingEmail
                AccountForm.NEW_PASSWORD -> "Choose a new password for your account."
            }, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (state.form != AccountForm.CHECK_EMAIL && state.form != AccountForm.NEW_PASSWORD) {
            OutlinedTextField(email, { email = it }, label = { Text("Email") }, enabled = !state.busy,
                singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email), modifier = Modifier.fillMaxWidth())
        }
        if (hasPassword) {
            OutlinedSecureTextField(state = password, label = { Text(if (state.form == AccountForm.NEW_PASSWORD) "New password" else "Password") },
                enabled = !state.busy, modifier = Modifier.fillMaxWidth(),
                supportingText = if (needsConfirmation) { { Text("8–128 characters; project password rules also apply.") } } else null)
        }
        if (needsConfirmation) OutlinedSecureTextField(state = confirmation, label = { Text("Confirm password") },
            enabled = !state.busy, modifier = Modifier.fillMaxWidth())
        state.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        state.notice?.let {
            Surface(color = MaterialTheme.colorScheme.secondaryContainer) {
                Text(it, Modifier.fillMaxWidth().padding(16.dp), color = MaterialTheme.colorScheme.onSecondaryContainer)
            }
        }
        if (state.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        if (state.form != AccountForm.CHECK_EMAIL) Button(modifier = Modifier.fillMaxWidth(),
            contentPadding = PaddingValues(vertical = 16.dp, horizontal = 24.dp),
            enabled = !state.busy && (!hasPassword || password.text.isNotEmpty()) &&
                (state.form == AccountForm.NEW_PASSWORD || email.isNotBlank()), onClick = {
                val entered = password.text.toString()
                val repeated = confirmation.text.toString()
                val validationError = if (state.form == AccountForm.NEW_PASSWORD) newPasswordError(entered, repeated)
                    else newAccountError(email, entered, repeated)
                if (!needsConfirmation || validationError == null) {
                    password.edit { replace(0, length, "") }; confirmation.edit { replace(0, length, "") }
                }
                controller.launch { when (state.form) {
                    AccountForm.SIGN_IN -> signIn(email, entered)
                    AccountForm.SIGN_UP -> signUp(email, entered, repeated)
                    AccountForm.FORGOT_PASSWORD -> requestPasswordReset(email)
                    AccountForm.NEW_PASSWORD -> updatePassword(entered, repeated)
                    AccountForm.CHECK_EMAIL -> Unit
                } }
            }) {
            Text(when (state.form) {
                AccountForm.SIGN_IN -> "Sign in"
                AccountForm.SIGN_UP -> "Create account"
                AccountForm.FORGOT_PASSWORD -> "Send reset email"
                AccountForm.NEW_PASSWORD -> "Update password"
                AccountForm.CHECK_EMAIL -> "Continue"
            })
        }
        if (state.form == AccountForm.SIGN_IN) {
            TextButton(enabled = !state.busy, modifier = Modifier.fillMaxWidth(),
                onClick = { controller.launch { showForm(AccountForm.FORGOT_PASSWORD) } }) { Text("Forgot password?") }
            OutlinedButton(enabled = !state.busy, modifier = Modifier.fillMaxWidth(),
                onClick = { controller.launch { showForm(AccountForm.SIGN_UP) } }) { Text("Create an account") }
        } else TextButton(enabled = !state.busy, modifier = Modifier.fillMaxWidth(),
            onClick = { controller.launch { showForm(AccountForm.SIGN_IN) } }) { Text("Back to sign in") }
    }
}
