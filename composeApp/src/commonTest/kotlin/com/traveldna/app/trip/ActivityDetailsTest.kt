package com.traveldna.app.trip

import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.toByteArray
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.SerializationException
import kotlinx.serialization.encodeToString
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.json.Json
import kotlin.test.*

class ActivityDetailsTest {
    private val source = "2027-05-14"
    private val target = "2027-05-16"
    private val headers = headersOf(HttpHeaders.ContentType, "application/json")
    private val initial = TripActivity("a", source, "Museum", "09:00")

    @Test
    fun durationIsOptionalButMustBeWholeMinutesWithinBounds() {
        for (valid in listOf("", " ", "1", "1440", " 90 ", "090")) {
            assertTrue(validateActivityForm("Museum", "09:00", "", valid).isValid, valid)
        }
        for (invalid in listOf("0", "-1", "+1", "1441", "1.5", "1e2", "1 0", "abc", "99999999999999999999")) {
            val errors = validateActivityForm("Museum", "09:00", "", invalid)
            assertFalse(errors.isValid, invalid)
            assertNotNull(errors.durationMinutes)
        }
        assertTrue(validActivityDuration(null))
        assertFalse(validActivityDuration(0))
        assertFalse(validActivityDuration(1441))
    }

    @Test
    fun calculatesEndTimeAcrossHourAndMidnightBoundariesWithoutTimezoneConversion() {
        assertEquals(ActivityEndTime("10:30", false), activityEndTime("09:00", 90))
        assertEquals(ActivityEndTime("10:00", false), activityEndTime("09:59", 1))
        assertEquals(ActivityEndTime("00:00", true), activityEndTime("23:59", 1))
        assertEquals(ActivityEndTime("01:00", true), activityEndTime("23:30", 90))
        assertEquals(ActivityEndTime("09:00", true), activityEndTime("09:00", 1440))
        assertNull(activityEndTime("09:00", null))
        assertNull(activityEndTime("24:00", 30))
        assertNull(activityEndTime("09:00", 0))
    }

    @Test
    fun formatsDurationWithoutLosingMinutePrecision() {
        assertEquals("1 min", activityDurationLabel(1))
        assertEquals("59 min", activityDurationLabel(59))
        assertEquals("1 h", activityDurationLabel(60))
        assertEquals("1 h 30 min", activityDurationLabel(90))
        assertEquals("24 h", activityDurationLabel(1440))
        assertFailsWith<IllegalArgumentException> { activityDurationLabel(0) }
    }

    @Test
    fun oldResponsesRemainCompatibleAndCategoriesUseStableApiValues() {
        val oldJson = """{"id":"a","date":"$source","name":"Museum","startTime":"09:00"}"""
        assertEquals(initial, Json.decodeFromString<TripActivity>(oldJson))
        for (category in ActivityCategory.entries) {
            val request = CreateActivityRequest(source, "Museum", "09:00", durationMinutes = 90, category = category)
            val encoded = Json.encodeToString(request)
            assertContains(encoded, "\"durationMinutes\":90")
            assertContains(encoded, "\"category\":\"${category.name}\"")
            assertEquals(request, Json.decodeFromString<CreateActivityRequest>(encoded))
        }
        assertFailsWith<SerializationException> {
            Json.decodeFromString<TripActivity>(oldJson.dropLast(1) + ",\"category\":\"UNKNOWN\"}")
        }
    }

    @Test
    fun createsEditsMovesReviewsAndRemovesOptionalDetailsWithoutLosingLocation() = runTest {
        val location = ActivityLocation("place", "Museum", "Rome", 41.89, 12.49)
        var stored: TripActivity? = null
        val writes = mutableListOf<CreateActivityRequest>()
        val api = TripsApi("http://localhost", MockEngine { request ->
            when {
                request.method in listOf(HttpMethod.Post, HttpMethod.Put) -> {
                    val body = Json.decodeFromString<CreateActivityRequest>(request.body.toByteArray().decodeToString())
                    writes += body
                    stored = TripActivity("a", body.date, body.name, body.startTime, body.notes, body.location, body.durationMinutes, body.category)
                    respond(Json.encodeToString(stored), if (request.method == HttpMethod.Post) HttpStatusCode.Created else HttpStatusCode.OK, headers)
                }
                request.url.encodedPath.endsWith("/a") -> respond(Json.encodeToString(stored!!), headers = headers)
                else -> respond(Json.encodeToString(ActivityPage(listOfNotNull(stored).filter { it.date == request.url.parameters["date"] },
                    0, 50, false)), headers = headers)
            }
        })
        try {
            val store = ActivitiesState(api, "trip", source)
            store.refresh()
            assertTrue(store.create("Museum", "09:00", "Tickets", location, 90, ActivityCategory.SIGHTSEEING))
            assertEquals(90, store.state.value.items.single().durationMinutes)
            assertTrue(store.update("a", "Museum", "10:00", "Tickets", location = location,
                durationMinutes = 60, category = ActivityCategory.OTHER))
            assertEquals(ActivityCategory.OTHER, store.state.value.items.single().category)
            assertTrue(store.update("a", "Museum", "23:30", "Tickets", target, location, 60, ActivityCategory.OTHER))
            assertTrue(store.state.value.items.isEmpty())
            val moved = ActivitiesState(api, "trip", target)
            moved.refresh()
            val reviewed = moved.reviewActivity("a")!!
            assertEquals(60, reviewed.durationMinutes)
            assertEquals(ActivityCategory.OTHER, reviewed.category)
            assertEquals(location, reviewed.location)
            assertTrue(moved.update("a", "Museum", "23:30", "Tickets", location = location))
            assertNull(writes.last().durationMinutes)
            assertNull(writes.last().category)
            assertEquals(location, moved.state.value.items.single().location)
        } finally { api.close() }
    }

    @Test
    fun invalidDurationIsRejectedBeforeNetworkAccessAndInvalidReadsPreserveLoadedData() = runTest {
        var calls = 0
        var invalidRead = false
        val api = TripsApi("http://localhost", MockEngine {
            calls++
            val item = initial.copy(durationMinutes = if (invalidRead) 1441 else null)
            respond(Json.encodeToString(ActivityPage(listOf(item), 0, 50, false)), headers = headers)
        })
        try {
            val store = ActivitiesState(api, "trip", source)
            store.refresh()
            for (duration in listOf(-1, 0, 1441)) {
                assertFalse(store.create("Museum", "09:00", "", durationMinutes = duration))
                assertFalse(store.update("a", "Museum", "09:00", "", durationMinutes = duration))
            }
            assertEquals(1, calls)
            invalidRead = true
            store.refresh()
            assertNotNull(store.state.value.error)
            assertEquals(initial, store.state.value.items.single())
        } finally { api.close() }
    }
}
