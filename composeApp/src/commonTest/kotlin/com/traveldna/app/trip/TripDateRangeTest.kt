package com.traveldna.app.trip

import kotlin.test.*

class TripDateRangeTest {
    @Test
    fun datesRoundTripAsUtcCalendarDaysIncludingLeapYearsAndPreEpochDates() {
        for (date in listOf("0001-01-01", "1969-12-31", "1970-01-01", "2024-02-29", "2027-12-31", "2028-01-01", "9999-12-31")) {
            assertEquals(date, tripDateFromPickerMillis(tripDateToPickerMillis(date)!!))
        }
        assertEquals(0L, tripDateToPickerMillis("1970-01-01"))
        assertEquals("1969-12-31", tripDateFromPickerMillis(-1))
        assertEquals("1970-01-01", tripDateFromPickerMillis(86_399_999))
    }

    @Test
    fun invalidOrUnsupportedDraftDatesDoNotInitializeTheCalendar() {
        for (date in listOf("", "invalid", "2027-02-29", "2027-13-01", "+10000-01-01", "0000-01-01")) {
            assertNull(tripDateToPickerMillis(date), date)
        }
    }

    @Test
    fun requiresACompleteOrderedRangeAndKeepsSameDayTripsValid() {
        val first = tripDateToPickerMillis("2027-12-31")!!
        val last = tripDateToPickerMillis("2028-01-02")!!
        assertEquals(TripDateSelection("2027-12-31", "2028-01-02"), selectedTripDates(first, last))
        assertEquals(TripDateSelection("2027-12-31", "2027-12-31"), selectedTripDates(first, first))
        assertNull(selectedTripDates(first, null))
        assertNull(selectedTripDates(null, last))
        assertNull(selectedTripDates(last, first))
    }
}
