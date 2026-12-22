package com.traveldna.app.trip

import io.ktor.http.Url

private val zeroPortPattern = Regex(":0+$")
private val invalidEscapePattern = Regex("%(?![0-9a-fA-F]{2})")

fun normalizedActivityLink(value: String?): String? = value?.trim()?.ifBlank { null }

fun validActivityLink(value: String?): Boolean {
    val link = normalizedActivityLink(value) ?: return true
    if (link.length > 2048 || link.any { it.isWhitespace() || it.isISOControl() || it == '\\' }) return false
    if (!link.startsWith("https://", ignoreCase = true) && !link.startsWith("http://", ignoreCase = true)) return false
    val authority = link.substringAfter("://").takeWhile { it !in "/?#" }
    if (authority.isEmpty() || authority.contains('@') || zeroPortPattern.containsMatchIn(authority)
        || invalidEscapePattern.containsMatchIn(link)) return false
    return runCatching { Url(link).let { it.host.isNotBlank() && it.user == null && it.password == null && it.port in 1..65535 } }
        .getOrDefault(false)
}

internal fun openActivityLink(value: String?, openUri: (String) -> Unit): Boolean {
    val link = normalizedActivityLink(value) ?: return false
    if (!validActivityLink(link)) return false
    return try { openUri(link); true } catch (_: Exception) { false }
}
