package com.traveldna.app.trip

import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.toByteArray
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlin.test.*

class ActivityDuplicateTest {
    private val source = TripActivity("original", "2027-05-14", "Museum", "09:00", "Tickets",
        ActivityLocation("place", "Museum", "Rome", 41.89, 12.49), 90, ActivityCategory.SIGHTSEEING, "https://example.com/tickets")

    @Test
    fun duplicateDraftPreservesDetailsWithoutTheOriginalIdAndSurvivesSavedJson() {
        val draft = source.toCreateRequest("2027-05-16")
        assertEquals("2027-05-16", draft.date)
        assertEquals(source.name, draft.name)
        assertEquals(source.startTime, draft.startTime)
        assertEquals(source.notes, draft.notes)
        assertEquals(source.location, draft.location)
        assertEquals(source.durationMinutes, draft.durationMinutes)
        assertEquals(source.category, draft.category)
        assertEquals(source.link, draft.link)
        val encoded = Json.encodeToString(draft)
        assertFalse(encoded.contains("original"))
        assertEquals(draft, Json.decodeFromString<CreateActivityRequest>(encoded))
        assertEquals("2027-05-14", source.date)
        val empty = source.copy(notes = null, location = null, durationMinutes = null, category = null).toCreateRequest()
        assertNull(empty.notes)
        assertNull(empty.location)
        assertNull(empty.durationMinutes)
        assertNull(empty.category)
    }

    @Test
    fun savingOnTheChosenDayCreatesANewActivityWithoutEditingOrRefetchingTheOriginal() = runTest {
        val headers = headersOf(HttpHeaders.ContentType, "application/json")
        val stored = mutableListOf(source)
        var posts = 0
        val draft = source.toCreateRequest("2027-05-16")
        val api = TripsApi("http://localhost", MockEngine { call ->
            assertEquals("/api/trips/trip/activities", call.url.encodedPath)
            when (call.method) {
                HttpMethod.Post -> {
                    posts++
                    val body = Json.decodeFromString<CreateActivityRequest>(call.body.toByteArray().decodeToString())
                    assertEquals(draft, body)
                    val created = source.copy(id = "new-copy", date = body.date)
                    stored += created
                    respond(Json.encodeToString(created), HttpStatusCode.Created, headers)
                }
                HttpMethod.Get -> {
                    assertEquals(draft.date, call.url.parameters["date"])
                    respond(Json.encodeToString(ActivityPage(stored.filter { it.date == draft.date }, 0, 50, false)), headers = headers)
                }
                else -> error("Duplicating must not update or delete an activity")
            }
        })
        try {
            val destination = ActivitiesState(api, "trip", draft.date)
            destination.refresh()
            assertEquals(0, posts)
            assertTrue(destination.create(draft.name, draft.startTime, draft.notes.orEmpty(), draft.location, draft.durationMinutes, draft.category, draft.link))
            assertEquals(1, posts)
            assertEquals(source, stored.first())
            assertEquals("new-copy", destination.state.value.items.single().id)
        } finally { api.close() }
    }
}
