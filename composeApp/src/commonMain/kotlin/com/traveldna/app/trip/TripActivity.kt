package com.traveldna.app.trip

import kotlinx.serialization.Serializable

@Serializable
data class TripActivity(val id: String, val date: String, val name: String, val startTime: String, val notes: String? = null,
    val location: ActivityLocation? = null, val durationMinutes: Int? = null, val category: ActivityCategory? = null, val link: String? = null)

@Serializable
data class CreateActivityRequest(val date: String, val name: String, val startTime: String, val notes: String? = null,
    val location: ActivityLocation? = null, val durationMinutes: Int? = null, val category: ActivityCategory? = null, val link: String? = null,
    val incomingConnection: IncomingActivityConnection? = null)

@Serializable
data class IncomingActivityConnection(val sourceActivityId: String, val mode: TransportMode?)

fun TripActivity.toCreateRequest(date: String = this.date) =
    CreateActivityRequest(date, name, startTime, notes, location, durationMinutes, category, link)

@Serializable
enum class ActivityCategory(val label: String) {
    SIGHTSEEING("Sightseeing"), FOOD_DRINK("Food & drink"), TRANSPORT("Transport"),
    ACCOMMODATION("Accommodation"), SHOPPING("Shopping"), OTHER("Other")
}

@Serializable
data class ActivityPage(val items: List<TripActivity>, val page: Int, val size: Int, val hasNext: Boolean)

data class ActivityFormErrors(val name: String? = null, val startTime: String? = null, val notes: String? = null,
    val location: ActivityLocation? = null, val durationMinutes: String? = null, val link: String? = null) {
    val isValid: Boolean get() = name == null && startTime == null && notes == null && durationMinutes == null && link == null
}

fun validateActivityForm(name: String, startTime: String, notes: String, durationMinutes: String = "", link: String = ""): ActivityFormErrors = ActivityFormErrors(
    name = if (name.trim().length !in 1..120) "Enter a name of up to 120 characters." else null,
    startTime = if (!activityTimePattern.matches(startTime.trim())) "Use HH:mm, from 00:00 to 23:59." else null,
    notes = if (notes.trim().length > 1000) "Use up to 1,000 characters." else null,
    durationMinutes = if (durationMinutes.isBlank() || parseActivityDuration(durationMinutes) != null)
        null else "Enter 1 to 1440 whole minutes, or leave empty.",
    link = if (validActivityLink(link)) null else "Enter a full http:// or https:// link of up to 2048 characters, or leave empty.",
)

fun parseActivityDuration(value: String): Int? = value.trim().takeIf { it.all { char -> char in '0'..'9' } }
    ?.toIntOrNull()?.takeIf { it in 1..1440 }

fun validActivityDuration(durationMinutes: Int?): Boolean = durationMinutes == null || durationMinutes in 1..1440

data class ActivityEndTime(val time: String, val nextDay: Boolean)

fun activityEndTime(startTime: String, durationMinutes: Int?): ActivityEndTime? {
    if (durationMinutes == null || !validActivityDuration(durationMinutes) || !activityTimePattern.matches(startTime)) return null
    // These are planned local clock times; crossing midnight does not move the activity to another day.
    val total = startTime.substring(0, 2).toInt() * 60 + startTime.substring(3, 5).toInt() + durationMinutes
    val end = total % 1440
    return ActivityEndTime("${(end / 60).toString().padStart(2, '0')}:${(end % 60).toString().padStart(2, '0')}", total >= 1440)
}

fun activityDurationLabel(durationMinutes: Int): String {
    require(validActivityDuration(durationMinutes))
    val hours = durationMinutes / 60
    val minutes = durationMinutes % 60
    return when {
        hours == 0 -> "$minutes min"
        minutes == 0 -> "$hours h"
        else -> "$hours h $minutes min"
    }
}

private val activityTimePattern = Regex("(?:[01][0-9]|2[0-3]):[0-5][0-9]")

@Serializable
data class ActivityLocation(val placeId: String, val name: String, val address: String, val latitude: Double, val longitude: Double)

fun validActivityLocation(location: ActivityLocation?): Boolean = location == null || (
    location.placeId.isNotBlank() && location.placeId.length <= 1024 &&
    location.name.isNotBlank() && location.name.length <= 200 &&
    location.address.isNotBlank() && location.address.length <= 500 &&
    location.latitude.isFinite() && location.latitude in -90.0..90.0 &&
    location.longitude.isFinite() && location.longitude in -180.0..180.0
)
