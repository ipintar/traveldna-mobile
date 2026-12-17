package com.traveldna.app.trip

import io.ktor.http.URLBuilder

internal fun activityMapUrl(location: ActivityLocation?): String? {
    if (location == null || !validActivityLocation(location)) return null
    return URLBuilder("https://www.google.com/maps/search/").apply {
        parameters.append("api", "1")
        parameters.append("query", "${location.latitude},${location.longitude}")
    }.buildString()
}

internal fun openActivityMap(location: ActivityLocation?, openUri: (String) -> Unit): Boolean {
    val url = activityMapUrl(location) ?: return false
    return try {
        openUri(url)
        true
    } catch (_: Exception) {
        false
    }
}
