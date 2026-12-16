package com.traveldna.app.trip

import kotlinx.datetime.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class TripDaysTest {
    @Test
    fun sameDayTripHasExactlyOneDay() {
        val date = LocalDate(2027, 1, 15)
        val days = TripDays(date, date)
        assertEquals(1, days.count)
        assertEquals(date, days.dateAt(0))
        assertFailsWith<IllegalArgumentException> { days.dateAt(1) }
    }

    @Test
    fun includesBothEndpointsAcrossYearAndLeapDayBoundaries() {
        val newYear = TripDays(LocalDate(2027, 12, 31), LocalDate(2028, 1, 2))
        assertEquals(3, newYear.count)
        assertEquals(LocalDate(2028, 1, 1), newYear.dateAt(1))
        assertEquals(LocalDate(2028, 1, 2), newYear.dateAt(2))
        val leap = TripDays(LocalDate(2028, 2, 28), LocalDate(2028, 3, 1))
        assertEquals(3, leap.count)
        assertEquals(LocalDate(2028, 2, 29), leap.dateAt(1))
    }

    @Test
    fun restoresSelectedDateOrFallsBackWhenMissingInvalidOrOutsideRange() {
        val days = TripDays(LocalDate(2027, 5, 14), LocalDate(2027, 5, 16))
        assertEquals(LocalDate(2027, 5, 15), days.selectionOrFirst("2027-05-15"))
        assertEquals(1, days.indexOf(days.selectionOrFirst("2027-05-15")))
        listOf(null, "invalid", "2027-05-13", "2027-05-17").forEach {
            assertEquals(days.start, days.selectionOrFirst(it))
        }
    }

    @Test
    fun handlesLongTripsWithoutGeneratingACollection() {
        val days = TripDays(LocalDate(1900, 1, 1), LocalDate(2100, 12, 31))
        assertEquals(73414, days.count)
        assertEquals(LocalDate(2100, 12, 31), days.dateAt(days.count - 1))
        assertEquals(0, days.indexOf(days.start))
    }

    @Test
    fun rejectsReversedOrUnrepresentableSelectorRanges() {
        assertFailsWith<IllegalArgumentException> {
            TripDays(LocalDate(2027, 1, 2), LocalDate(2027, 1, 1))
        }
        assertFailsWith<IllegalArgumentException> {
            TripDays(LocalDate(-999999, 1, 1), LocalDate(9999999, 12, 31))
        }
    }
}
