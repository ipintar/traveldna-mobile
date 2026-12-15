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
        startDate = if (start == null) "Enter a valid date: YYYY-MM-DD." else null,
        endDate = when {
            end == null -> "Enter a valid date: YYYY-MM-DD."
            start != null && end < start -> "End date must be on or after start date."
            else -> null
        },
    )
}

private fun parseTripDate(value: String): LocalDate? {
    if (!Regex("[0-9]{4}-[0-9]{2}-[0-9]{2}").matches(value)) return null
    return try { LocalDate.parse(value) } catch (_: IllegalArgumentException) { null }
}
