package com.traveldna.app.auth

import io.github.jan.supabase.auth.exception.AuthRestException
import io.ktor.http.Url

internal fun validAccountEmail(email: String): Boolean =
    email.trim().length <= 254 && Regex("[^\\s@]+@[^\\s@]+\\.[^\\s@]+").matches(email.trim())

internal fun newAccountError(email: String, password: String, confirmation: String): String? = when {
    !validAccountEmail(email) -> "Enter a valid email address."
    else -> newPasswordError(password, confirmation)
}

internal fun newPasswordError(password: String, confirmation: String): String? = when {
    password.length !in 8..128 -> "Use a password with 8 to 128 characters."
    password != confirmation -> "Passwords do not match."
    else -> null
}

internal class AccountCallback(val purpose: EmailPurpose, val code: String?) {
    override fun toString() = "AccountCallback(purpose=$purpose)"
}

internal fun parseAccountCallback(value: String): AccountCallback? = runCatching {
    require(value.length <= 4096)
    val url = Url(value)
    val purpose = EmailPurpose.entries.singleOrNull { it.callback == value.substringBefore('?').substringBefore('#') } ?: return null
    if (url.fragment.isNotEmpty()) return AccountCallback(purpose, null)
    require(url.parameters.getAll("code").orEmpty().size <= 1)
    AccountCallback(purpose, url.parameters["code"]?.takeIf { it.isNotBlank() && it.length <= 2048 })
}.getOrNull()

internal fun authFailure(failure: Exception, fallback: String): String = when ((failure as? AuthRestException)?.error) {
    "email_not_confirmed" -> "Confirm your email before signing in. Check your inbox or request a password reset."
    "over_email_send_rate_limit", "over_request_rate_limit" -> "Too many requests. Wait before requesting another email."
    "email_address_not_authorized" -> "Email delivery is restricted for this project. Check its SMTP settings."
    "weak_password", "same_password" -> "Choose a different password that meets the project's password requirements."
    else -> fallback
}
