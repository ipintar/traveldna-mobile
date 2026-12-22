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

class ActivityLinkTest {
    @Test
    fun acceptsOptionalWebLinksAndRejectsUnsupportedOrMalformedAddresses() {
        val prefix = "https://example.com/"
        for (link in listOf(null, "", "  ", " https://example.com/tickets?day=1&lang=en#entry ",
            "http://example.org", "HTTPS://example.com:8443/path", prefix + "x".repeat(2048 - prefix.length))) {
            assertTrue(validActivityLink(link), link)
        }
        assertNull(normalizedActivityLink("  "))
        assertEquals("https://example.com", normalizedActivityLink(" https://example.com "))
        for (link in listOf("example.com", "javascript:alert(1)", "data:text/html,test", "file:///tmp/test", "intent://example.com",
            "//example.com", "https://", "https:///path", "https://user:pass@example.com", "https://example.com/a b",
            "https://example.com/a\nb", "https://example.com/\\path", "https://example.com/%zz", "https://example.com:0/path",
            "https://example.com:65536/path", prefix + "x".repeat(2048))) {
            assertFalse(validActivityLink(link), link)
            assertFalse(validateActivityForm("Museum", "09:00", "", link = link).isValid)
        }
    }

    @Test
    fun openingIsExplicitPreservesTheExactLinkAndCanRecoverFromLaunchFailure() {
        var launches = 0
        val link = "https://example.com/tickets?day=1&lang=en#entry"
        for (invalid in listOf(null, "", "javascript:alert(1)")) assertFalse(openActivityLink(invalid) { launches++ })
        assertEquals(0, launches)
        assertFalse(openActivityLink(link) { throw IllegalArgumentException("Private platform details") })
        assertTrue(openActivityLink(" $link ") { launches++; assertEquals(link, it) })
        assertEquals(1, launches)
    }

    @Test
    fun savesChangesMovesReviewsAndClearsLinksWithoutLosingOtherDetails() = runTest {
        val source = "2027-05-14"
        val target = "2027-05-16"
        val headers = headersOf(HttpHeaders.ContentType, "application/json")
        var stored: TripActivity? = null
        val writes = mutableListOf<CreateActivityRequest>()
        val api = TripsApi("http://localhost", MockEngine { call ->
            when {
                call.method in listOf(HttpMethod.Post, HttpMethod.Put) -> {
                    val body = Json.decodeFromString<CreateActivityRequest>(call.body.toByteArray().decodeToString())
                    writes += body
                    stored = TripActivity("a", body.date, body.name, body.startTime, body.notes, body.location,
                        body.durationMinutes, body.category, body.link)
                    respond(Json.encodeToString(stored), if (call.method == HttpMethod.Post) HttpStatusCode.Created else HttpStatusCode.OK, headers)
                }
                call.url.encodedPath.endsWith("/a") -> respond(Json.encodeToString(stored!!), headers = headers)
                else -> respond(Json.encodeToString(ActivityPage(listOfNotNull(stored).filter { it.date == call.url.parameters["date"] },
                    0, 50, false)), headers = headers)
            }
        })
        try {
            val store = ActivitiesState(api, "trip", source)
            store.refresh()
            val link = "https://example.com/tickets"
            assertTrue(store.create("Museum", "09:00", "Tickets", durationMinutes = 90, category = ActivityCategory.SIGHTSEEING, link = " $link "))
            assertEquals(link, writes.last().link)
            assertFalse(store.create("Museum", "09:00", "", link = "javascript:alert(1)"))
            assertEquals(1, writes.size)
            assertTrue(store.update("a", "Museum", "09:00", "Tickets", target, durationMinutes = 90,
                category = ActivityCategory.SIGHTSEEING, link = "http://example.org/booking"))
            val destination = ActivitiesState(api, "trip", target)
            destination.refresh()
            val reviewed = destination.reviewActivity("a")!!
            assertEquals("http://example.org/booking", reviewed.link)
            assertEquals(90, reviewed.durationMinutes)
            assertEquals(ActivityCategory.SIGHTSEEING, reviewed.category)
            assertEquals(reviewed.link, reviewed.toCreateRequest().link)
            assertEquals(reviewed, Json.decodeFromString<TripActivity>(Json.encodeToString(reviewed)))
            assertTrue(destination.update("a", "Museum", "09:00", "Tickets", durationMinutes = 90,
                category = ActivityCategory.SIGHTSEEING, link = "  "))
            assertNull(writes.last().link)
            assertNull(destination.state.value.items.single().link)
        } finally { api.close() }
    }
}
