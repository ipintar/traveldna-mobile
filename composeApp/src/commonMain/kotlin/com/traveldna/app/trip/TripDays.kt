package com.traveldna.app.trip

import kotlinx.datetime.LocalDate

class TripDays(val start: LocalDate, val end: LocalDate) {
    private val firstEpochDay = start.toEpochDays()
    private val dayCount = end.toEpochDays() - firstEpochDay + 1

    init {
        require(dayCount in 1 until Int.MAX_VALUE.toLong()) { "Trip date range cannot be displayed." }
    }

    val count = dayCount.toInt()

    fun dateAt(index: Int): LocalDate {
        require(index in 0 until count)
        return LocalDate.fromEpochDays(firstEpochDay + index)
    }

    fun selectionOrFirst(savedDate: String?): LocalDate {
        val date = savedDate?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
        return date?.takeIf { it >= start && it <= end } ?: start
    }

    fun indexOf(date: LocalDate): Int {
        require(date >= start && date <= end)
        return (date.toEpochDays() - firstEpochDay).toInt()
    }
}
