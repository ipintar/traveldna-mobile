package com.traveldna.app.trip

import kotlinx.datetime.LocalDate

data class TripFormErrors(
    val name: String? = null,
    val startDate: String? = null,
    val endDate: String? = null,
) {
    val isValid: Boolean get() = name == null && startDate == null && endDate == null
}

fun validateTripForm(name: String, startDate: String, endDate: String): TripFormErrors {
    val start = parseTripDate(startDate)
    val end = parseTripDate(endDate)
    return TripFormErrors(
        name = when {
            name.trim().isEmpty() -> "Enter a trip name."
            name.trim().length > 120 -> "Use 120 characters or fewer."
            else -> null
        },
        startDate = if (start == null) "Choose a valid start date." else null,
        endDate = when {
            end == null -> "Choose a valid end date."
            start != null && end < start -> "End date must be on or after start date."
            else -> null
        },
    )
}

internal fun duplicateTripEndDate(trip: Trip, startDate: String): String? = runCatching {
    val start = LocalDate.parse(startDate)
    val duration = TripDays(LocalDate.parse(trip.startDate), LocalDate.parse(trip.endDate)).count
    val end = LocalDate.fromEpochDays(start.toEpochDays() + duration - 1)
    require(start.year in 1..9999 && end.year in 1..9999)
    end.toString()
}.getOrNull()

private fun parseTripDate(value: String): LocalDate? {
    if (!Regex("[0-9]{4}-[0-9]{2}-[0-9]{2}").matches(value)) return null
    return try { LocalDate.parse(value) } catch (_: IllegalArgumentException) { null }
}
