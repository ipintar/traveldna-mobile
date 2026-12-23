package com.traveldna.app.trip

import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.toByteArray
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

@OptIn(ExperimentalCoroutinesApi::class)
class ActivityPredecessorTest {
    private val date = "2027-05-14"
    private val headers = headersOf(HttpHeaders.ContentType, "application/json")
    private val location = ActivityLocation("place", "Museum", "Rome", 41.89, 12.49)
    private val point = """{"id":"previous","name":"Hotel","startTime":"08:00","placeName":"Hotel","address":"Rome","latitude":41,"longitude":12,"targetActivityId":"edited","transportMode":"BUS"}"""
    private val activity = """{"id":"edited","date":"$date","name":"Museum","startTime":"09:00"}"""
    private val page = """{"items":[$activity],"page":0,"size":50,"hasNext":false}"""

    @Test
    fun debouncesChangedDayAndTimeAndClearsObsoletePreviousActivity() = runTest {
        var calls = 0
        val api = TripsApi("http://localhost", MockEngine { request ->
            calls++
            assertEquals("/api/trips/trip/activities/previous-location", request.url.encodedPath)
            val body = Json.parseToJsonElement(request.body.toByteArray().decodeToString()).jsonObject
            assertEquals("10:00", body["startTime"]!!.jsonPrimitive.content)
            respond("""{"previous":$point,"ambiguous":false}""", headers = headers)
        })
        try {
            val store = ActivityPredecessorState(api, "trip", backgroundScope)
            store.check(ActivityPredecessorRequest(date, "09:00", "edited"))
            advanceTimeBy(200)
            store.check(ActivityPredecessorRequest(date, "10:00", "edited"))
            advanceTimeBy(399); runCurrent()
            assertEquals(0, calls)
            advanceTimeBy(1); runCurrent()
            store.state.first { it.result != null || it.error != null }
            assertEquals(1, calls)
            assertEquals("previous", store.state.value.result!!.previous!!.id)
            store.check(null)
            assertEquals(null, store.state.value.result)
            assertFalse(store.state.value.isLoading)
        } finally { api.close() }
    }

    @Test
    fun tiedCreateAndPreviewFailureNeverReusePreviousSelection() = runTest {
        var fail = false
        val api = TripsApi("http://localhost", MockEngine {
            if (fail) respond("private error", HttpStatusCode.InternalServerError)
            else respond("""{"previous":null,"ambiguous":true}""", headers = headers)
        })
        try {
            val store = ActivityPredecessorState(api, "trip", backgroundScope)
            val request = ActivityPredecessorRequest(date, "09:00")
            store.check(request); advanceTimeBy(400); runCurrent()
            store.state.first { it.result != null || it.error != null }
            assertTrue(store.state.value.result!!.ambiguous)
            fail = true
            store.check(request)
            assertEquals(null, store.state.value.result)
            advanceTimeBy(400); runCurrent()
            store.state.first { it.error != null }
            assertTrue(store.state.value.error != null)
            assertEquals(null, store.state.value.result)
        } finally { api.close() }
    }

    @Test
    fun existingModeOnlyBelongsToMatchingEditedTargetAndCopiesDoNotInheritIt() {
        val previous = ActivityMapPoint("previous", "Hotel", "08:00", null, "Hotel", "Rome", 41.0, 12.0, "edited", TransportMode.BUS)
        assertEquals(TransportMode.BUS, savedIncomingMode(previous, "edited"))
        assertEquals(null, savedIncomingMode(previous, null))
        assertEquals(null, savedIncomingMode(previous, "another"))
        assertEquals(null, TripActivity("edited", date, "Museum", "09:00").toCreateRequest().incomingConnection)
    }

    @Test
    fun createAndEditSendIncomingChoiceInSameRequestIncludingExplicitClear() = runTest {
        val writes = mutableListOf<String>()
        val api = TripsApi("http://localhost", MockEngine { request ->
            if (request.method == HttpMethod.Get) respond(page, headers = headers)
            else {
                assertFalse(request.url.encodedPath.endsWith("/connection"))
                writes += request.body.toByteArray().decodeToString()
                respond(activity, if (request.method == HttpMethod.Post) HttpStatusCode.Created else HttpStatusCode.OK, headers)
            }
        })
        try {
            val store = ActivitiesState(api, "trip", date)
            store.refresh()
            assertTrue(store.create("Museum", "09:00", "", location, incomingConnection = IncomingActivityConnection("previous", TransportMode.BUS)))
            assertTrue(store.update("edited", "Museum", "09:00", "", location = location, incomingConnection = IncomingActivityConnection("previous", null)))
            assertEquals(2, writes.size)
            val create = Json.parseToJsonElement(writes[0]).jsonObject["incomingConnection"]!!.jsonObject
            assertEquals("previous", create["sourceActivityId"]!!.jsonPrimitive.content)
            assertEquals("BUS", create["mode"]!!.jsonPrimitive.content)
            assertEquals("null", Json.parseToJsonElement(writes[1]).jsonObject["incomingConnection"]!!.jsonObject["mode"].toString())
        } finally { api.close() }
    }

    @Test
    fun rejectedStalePredecessorIsDefinitiveAndDoesNotTriggerUncertainSaveReview() = runTest {
        val api = TripsApi("http://localhost", MockEngine { request ->
            if (request.method == HttpMethod.Get) respond(page, headers = headers)
            else respond("", HttpStatusCode.Conflict)
        })
        try {
            val store = ActivitiesState(api, "trip", date)
            store.refresh()
            assertFalse(store.create("Museum", "09:00", "", location, incomingConnection = IncomingActivityConnection("old", TransportMode.CAR)))
            assertFalse(store.state.value.needsSaveReview)
            assertTrue(store.state.value.saveError!!.contains("previous activity changed"))
            assertEquals(listOf("edited"), store.state.value.items.map { it.id })
        } finally { api.close() }
    }
}
