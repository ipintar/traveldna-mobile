package com.traveldna.app.trip

import kotlinx.serialization.Serializable

@Serializable
data class TripActivity(val id: String, val date: String, val name: String, val startTime: String, val notes: String? = null, val location: ActivityLocation? = null)

@Serializable
data class CreateActivityRequest(val date: String, val name: String, val startTime: String, val notes: String? = null, val location: ActivityLocation? = null)

@Serializable
data class ActivityPage(val items: List<TripActivity>, val page: Int, val size: Int, val hasNext: Boolean)

data class ActivityFormErrors(val name: String? = null, val startTime: String? = null, val notes: String? = null, val location: ActivityLocation? = null) {
    val isValid: Boolean get() = name == null && startTime == null && notes == null
}

fun validateActivityForm(name: String, startTime: String, notes: String): ActivityFormErrors = ActivityFormErrors(
    name = if (name.trim().length !in 1..120) "Enter a name of up to 120 characters." else null,
    startTime = if (!activityTimePattern.matches(startTime.trim())) "Use HH:mm, from 00:00 to 23:59." else null,
    notes = if (notes.trim().length > 1000) "Use up to 1,000 characters." else null,
)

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
