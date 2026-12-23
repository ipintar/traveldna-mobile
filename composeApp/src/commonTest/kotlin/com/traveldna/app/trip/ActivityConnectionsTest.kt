package com.traveldna.app.trip

import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.toByteArray
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject

class ActivityConnectionsTest {
    private val date = "2027-05-14"
    private val headers = headersOf(HttpHeaders.ContentType, "application/json")
    private fun point(id: String, latitude: Double = 0.0, longitude: Double = 0.0,
        target: String? = null, mode: TransportMode? = null) =
        ActivityMapPoint(id, id, "09:00", null, "Place", "Address", latitude, longitude, target, mode)
    private fun jsonPoint(id: String, target: String? = null, mode: String? = null) =
        """{"id":"$id","name":"$id","startTime":"09:00","placeName":"Place","address":"Address","latitude":0,"longitude":1,"targetActivityId":${target?.let { "\"$it\"" } ?: "null"},"transportMode":${mode?.let { "\"$it\"" } ?: "null"}}"""
    private fun page(items: String, number: Int = 0, more: Boolean = false) =
        """{"date":"$date","items":[$items],"page":$number,"size":100,"hasNext":$more}"""

    @Test
    fun connectsOnlyConsecutiveLocationsAndNeverTransfersModeToAnotherTarget() {
        val first = point("a", target = "b", mode = TransportMode.BUS)
        val second = point("b", longitude = 10.0)
        val connection = schematicConnections(listOf(first, second)).single()
        assertEquals(TransportMode.BUS, connection.mode)
        assertEquals(listOf(0.0, 10.0), connection.path.map { it.longitude })
        assertEquals(6.0, connection.arrow[1].longitude, 0.000001)
        assertTrue(connection.arrow.first().longitude < connection.arrow[1].longitude)
        val inserted = point("inserted", longitude = 5.0)
        val reordered = schematicConnections(listOf(first, inserted, second))
        assertEquals(listOf("inserted", "b"), reordered.map { it.targetId })
        assertTrue(reordered.all { it.mode == null })
        assertTrue(schematicConnections(emptyList()).isEmpty())
        assertTrue(schematicConnections(listOf(first)).isEmpty())
        assertTrue(schematicConnections(listOf(first, first.copy(id = "same-place"))).isEmpty())
    }

    @Test
    fun flightIsCurvedAndGeometryRemainsFiniteNearPolesAndDateline() {
        val flight = schematicConnections(listOf(point("a", target = "b", mode = TransportMode.FLIGHT), point("b", longitude = 10.0))).single()
        assertEquals(25, flight.path.size)
        assertTrue(flight.path[12].latitude > 0)
        assertEquals(10.0, flight.path.last().longitude, 0.000001)
        val dateline = schematicConnections(listOf(point("a", longitude = 179.0), point("b", longitude = -179.0))).single()
        assertEquals(2.0, dateline.path.last().longitude - dateline.path.first().longitude, 0.000001)
        val polar = schematicConnections(listOf(point("a", latitude = -90.0), point("b", latitude = 90.0))).single()
        assertTrue((polar.path + polar.arrow).all { it.longitude.isFinite() && it.latitude.isFinite() && abs(it.latitude) <= 90 })
        val features = Json.parseToJsonElement(activityConnectionsGeoJson(listOf(flight))).jsonObject["features"]!!.jsonArray
        assertEquals(2, features.size)
    }

    @Test
    fun loadsSavedPairAcrossPagesAndUpdatesAndClearsWithoutDroppingMarkers() = runTest {
        var saved: String? = null
        val api = TripsApi("http://localhost", MockEngine { request ->
            if (request.method == HttpMethod.Put) {
                assertEquals("/api/trips/trip/activities/a/connection", request.url.encodedPath)
                saved = request.body.toByteArray().decodeToString()
                respond("", HttpStatusCode.NoContent)
            } else if (request.url.parameters["page"] == "0") {
                respond(page(jsonPoint("a", "b", "BUS"), more = true), headers = headers)
            } else respond(page(jsonPoint("b"), 1), headers = headers)
        })
        try {
            val store = ActivityMapState(api, "trip", date)
            store.refresh()
            assertFalse(store.updateConnection("a", "b", TransportMode.CAR))
            store.loadMore()
            assertEquals(TransportMode.BUS, connectionMode(store.state.value.items[0], store.state.value.items[1]))
            assertTrue(store.updateConnection("a", "b", TransportMode.CAR))
            assertTrue(saved!!.contains("\"mode\":\"CAR\""))
            assertEquals(listOf("a", "b"), store.state.value.items.map { it.id })
            assertEquals(TransportMode.CAR, store.state.value.items[0].transportMode)
            assertTrue(store.updateConnection("a", "b", null))
            assertTrue(saved!!.contains("\"mode\":null"))
            assertEquals(null, store.state.value.items[0].transportMode)
            assertEquals(null, store.state.value.items[0].targetActivityId)
        } finally { api.close() }
    }

    @Test
    fun uncertainWriteRetainsSavedPairAndRequiresRefreshBeforeAnotherWrite() = runTest {
        var writes = 0
        val api = TripsApi("http://localhost", MockEngine { request ->
            if (request.method == HttpMethod.Put) {
                writes++
                respond("private error", HttpStatusCode.Conflict)
            } else respond(page("${jsonPoint("a", "b", "BUS")},${jsonPoint("b")}"), headers = headers)
        })
        try {
            val store = ActivityMapState(api, "trip", date)
            store.refresh()
            assertFalse(store.updateConnection("a", "b", TransportMode.FLIGHT))
            assertEquals(TransportMode.BUS, store.state.value.items[0].transportMode)
            assertTrue(store.state.value.needsSaveReview)
            assertFalse(store.updateConnection("a", "b", TransportMode.CAR))
            assertEquals(1, writes)
            store.refresh()
            assertFalse(store.state.value.needsSaveReview)
            assertEquals(null, store.state.value.saveError)
        } finally { api.close() }
    }

    @Test
    fun cancellationReleasesSaveLockAndDoesNotConfirmUncertainChoice() = runTest {
        val started = CompletableDeferred<Unit>()
        val api = TripsApi("http://localhost", MockEngine { request ->
            if (request.method == HttpMethod.Put) {
                started.complete(Unit)
                kotlinx.coroutines.awaitCancellation()
            } else respond(page("${jsonPoint("a")},${jsonPoint("b")}"), headers = headers)
        })
        try {
            val store = ActivityMapState(api, "trip", date)
            store.refresh()
            val job = async { store.updateConnection("a", "b", TransportMode.BOAT) }
            started.await()
            assertFalse(store.updateConnection("a", "b", TransportMode.CAR))
            job.cancelAndJoin()
            assertFalse(store.state.value.isSaving)
            assertTrue(store.state.value.needsSaveReview)
            assertEquals(null, store.state.value.items[0].transportMode)
            store.refresh()
            assertFalse(store.state.value.needsSaveReview)
        } finally { api.close() }
    }
}
