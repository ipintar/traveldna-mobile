package com.traveldna.app.trip

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class TripFormTest {
    @Test
    fun acceptsSameDayPastAndLeapDayTrips() {
        assertTrue(validateTripForm("  A trip  ", "2024-02-29", "2024-02-29").isValid)
    }

    @Test
    fun rejectsMissingNamesAndNamesOverTheLimit() {
        assertNotNull(validateTripForm("   ", "2027-01-01", "2027-01-02").name)
        assertNotNull(validateTripForm("a".repeat(121), "2027-01-01", "2027-01-02").name)
        assertTrue(validateTripForm("a".repeat(120), "2027-01-01", "2027-01-02").isValid)
    }

    @Test
    fun rejectsInvalidCalendarDatesAndReversedRanges() {
        for (date in listOf("", "2027-02-29", "2027-04-31", "2027-13-01", "2027-1-01")) {
            assertNotNull(validateTripForm("Trip", date, "2027-12-31").startDate, date)
        }
        assertFalse(validateTripForm("Trip", "2027-02-02", "2027-02-01").isValid)
    }
}
