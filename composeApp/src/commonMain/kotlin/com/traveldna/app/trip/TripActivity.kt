package com.traveldna.app.trip

import kotlinx.serialization.Serializable

@Serializable
data class TripActivity(val id: String, val date: String, val name: String, val startTime: String, val notes: String? = null)

@Serializable
data class CreateActivityRequest(val date: String, val name: String, val startTime: String, val notes: String? = null)

@Serializable
data class ActivityPage(val items: List<TripActivity>, val page: Int, val size: Int, val hasNext: Boolean)

data class ActivityFormErrors(val name: String? = null, val startTime: String? = null, val notes: String? = null) {
    val isValid: Boolean get() = name == null && startTime == null && notes == null
}

fun validateActivityForm(name: String, startTime: String, notes: String): ActivityFormErrors = ActivityFormErrors(
    name = if (name.trim().length !in 1..120) "Enter a name of up to 120 characters." else null,
    startTime = if (!activityTimePattern.matches(startTime.trim())) "Use HH:mm, from 00:00 to 23:59." else null,
    notes = if (notes.trim().length > 1000) "Use up to 1,000 characters." else null,
)

private val activityTimePattern = Regex("(?:[01][0-9]|2[0-3]):[0-5][0-9]")
