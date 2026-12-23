package com.traveldna.app.trip

import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ActivityMapTest {
    private val date = "2027-05-14"
    private val headers = headersOf(HttpHeaders.ContentType, "application/json")
    private fun point(id: String) = """{"id":"$id","name":"Museum","startTime":"09:00","durationMinutes":60,"placeName":"Colosseum","address":"Rome","latitude":41.89,"longitude":12.49}"""
    private fun page(items: String, number: Int = 0, more: Boolean = false, day: String = date) =
        """{"date":"$day","items":[$items],"page":$number,"size":100,"hasNext":$more}"""

    @Test
    fun mapPagesAreIndependentAndFailedNextPageCanBeRetriedWithoutLosingMarkers() = runTest {
        var fail = true
        val api = TripsApi("http://localhost", MockEngine { request ->
            assertEquals("/api/trips/trip/activities/map", request.url.encodedPath)
            assertEquals(date, request.url.parameters["date"])
            assertEquals("100", request.url.parameters["size"])
            when (request.url.parameters["page"]) {
                "0" -> respond(page(point("a"), more = true), headers = headers)
                else -> if (fail) respond("private error", HttpStatusCode.InternalServerError)
                    else respond(page("${point("a")},${point("b")}", 1), headers = headers)
            }
        })
        try {
            val store = ActivityMapState(api, "trip", date)
            store.refresh()
            store.loadMore()
            assertEquals(listOf("a"), store.state.value.items.map { it.id })
            assertTrue(store.state.value.error != null)
            fail = false
            store.loadMore()
            assertEquals(listOf("a", "b"), store.state.value.items.map { it.id })
            assertFalse(store.state.value.hasNext)
            assertEquals(null, store.state.value.error)
        } finally { api.close() }
    }

    @Test
    fun refreshRemovesOldMarkersAndRejectsAnotherDayOrInvalidCoordinates() = runTest {
        var response = page(point("old"))
        val api = TripsApi("http://localhost", MockEngine { respond(response, headers = headers) })
        try {
            val store = ActivityMapState(api, "trip", date)
            store.refresh()
            response = page(point("wrong-day"), day = "2027-05-15")
            store.refresh()
            assertTrue(store.state.value.items.isEmpty())
            assertTrue(store.state.value.error != null)
            response = page(point("bad").replace("41.89", "91.0"))
            store.refresh()
            assertTrue(store.state.value.items.isEmpty())
            assertFalse(store.state.value.hasLoaded)
            response = page("")
            store.refresh()
            assertTrue(store.state.value.hasLoaded)
            assertEquals(null, store.state.value.error)
        } finally { api.close() }
    }

    @Test
    fun stopsAtBoundedMarkerLimitWithoutAutomaticallyFetchingPages() = runTest {
        var requests = 0
        val api = TripsApi("http://localhost", MockEngine { request ->
            requests++
            val number = request.url.parameters["page"]!!.toInt()
            respond(page((0 until 100).joinToString(",") { point("${number * 100 + it}") }, number, true), headers = headers)
        })
        try {
            val store = ActivityMapState(api, "trip", date)
            store.refresh()
            assertEquals(1, requests)
            repeat(6) { store.loadMore() }
            assertEquals(5, requests)
            assertEquals(500, store.state.value.items.size)
            assertTrue(store.state.value.atLimit)
            assertTrue(store.state.value.hasNext)
        } finally { api.close() }
    }

    @Test
    fun cancellationReleasesLoadingAndNextRefreshCanReportMissingTrip() = runTest {
        val started = CompletableDeferred<Unit>()
        var wait = true
        val api = TripsApi("http://localhost", MockEngine {
            if (wait) {
                started.complete(Unit)
                kotlinx.coroutines.awaitCancellation()
            } else respond("", HttpStatusCode.NotFound)
        })
        try {
            val store = ActivityMapState(api, "trip", date)
            val job = async { store.refresh() }
            started.await()
            job.cancelAndJoin()
            assertFalse(store.state.value.isLoading)
            wait = false
            store.refresh()
            assertTrue(store.state.value.notFound)
            assertTrue(store.state.value.items.isEmpty())
        } finally { api.close() }
    }

    @Test
    fun markerGeoJsonEscapesIdsAndUsesLongitudeLatitudeOrder() {
        val point = ActivityMapPoint("a\"b", "Museum", "09:00", null, "Place", "Address", 41.89, 12.49)
        val features = Json.parseToJsonElement(activityMapGeoJson(listOf(point, point.copy(id = "second")))).jsonObject["features"]!!.jsonArray
        val feature = features.first().jsonObject
        assertEquals("a\"b", feature["properties"]!!.jsonObject["activityId"]!!.jsonPrimitive.content)
        assertEquals("[12.49,41.89]", feature["geometry"]!!.jsonObject["coordinates"].toString())
        assertEquals("1", feature["properties"]!!.jsonObject["number"]!!.jsonPrimitive.content)
        assertEquals("2", features[1].jsonObject["properties"]!!.jsonObject["number"]!!.jsonPrimitive.content)
    }
}
