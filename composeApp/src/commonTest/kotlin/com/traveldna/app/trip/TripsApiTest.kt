package com.traveldna.app.trip

import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.toByteArray
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class TripsApiTest {
    private val tripJson = """{"id":"trip-1","name":"Zagreb","startDate":"2027-01-01","endDate":"2027-01-02"}"""
    private val jsonHeaders = headersOf(HttpHeaders.ContentType, "application/json")

    @Test
    fun loadsTripsAndIgnoresAdditionalServerFields() = runTest {
        val api = TripsApi("http://localhost:8080/", MockEngine { request ->
            assertEquals("/api/trips", request.url.encodedPath)
            assertEquals(HttpMethod.Get, request.method)
            respond(tripPageJson("[${tripJson.dropLast(1)},\"extra\":true}]"), headers = jsonHeaders)
        })
        try {
            assertEquals("Zagreb", api.getTripPage().items.single().name)
        } finally { api.close() }
    }

    @Test
    fun savesJsonAndUpdatesTheListFromTheServerResponse() = runTest {
        val api = TripsApi("http://localhost:8080", MockEngine { request ->
            if (request.method == HttpMethod.Get) respond(tripPageJson("[]"), headers = jsonHeaders)
            else {
                assertEquals("/api/trips", request.url.encodedPath)
                assertContains(request.body.toByteArray().decodeToString(), "\"name\":\"Zagreb\"")
                respond(tripJson, HttpStatusCode.Created, jsonHeaders)
            }
        })
        try {
            val store = TripsState(api)
            store.refresh()
            assertTrue(store.create("  Zagreb  ", "2027-01-01", "2027-01-02"))
            assertEquals("trip-1", store.state.value.trips.single().id)
            assertFalse(store.state.value.isSaving)
        } finally { api.close() }
    }

    @Test
    fun failedRefreshKeepsThePreviousListAndCanBeRetried() = runTest {
        var fail = false
        val api = TripsApi("http://localhost:8080", MockEngine {
            if (fail) respond("Internal database details", HttpStatusCode.InternalServerError)
            else respond(tripPageJson("[$tripJson]"), headers = jsonHeaders)
        })
        try {
            val store = TripsState(api)
            store.refresh()
            fail = true
            store.refresh()
            assertEquals(1, store.state.value.trips.size)
            assertNotNull(store.state.value.loadError)
            assertFalse(store.state.value.loadError!!.contains("database details"))
            fail = false
            store.refresh()
            assertEquals(null, store.state.value.loadError)
        } finally { api.close() }
    }

    @Test
    fun rejectsBadInputLocallyAndDisplaysServerValidationFailure() = runTest {
        var posts = 0
        val api = TripsApi("http://localhost:8080", MockEngine { request ->
            if (request.method == HttpMethod.Get) respond(tripPageJson("[]"), headers = jsonHeaders)
            else {
                posts++
                respond("{}", HttpStatusCode.BadRequest, jsonHeaders)
            }
        })
        try {
            val store = TripsState(api)
            store.refresh()
            assertFalse(store.create("", "2027-01-01", "2027-01-02"))
            assertEquals(0, posts)
            assertFalse(store.create("Zagreb", "2027-01-01", "2027-01-02"))
            assertEquals(1, posts)
            assertTrue(store.state.value.trips.isEmpty())
            assertNotNull(store.state.value.saveError)
            assertFalse(store.state.value.isSaving)
        } finally { api.close() }
    }

    @Test
    fun preventsDuplicateSubmissionsAndRefreshWhileSaving() = runTest {
        val entered = CompletableDeferred<Unit>()
        val complete = CompletableDeferred<Unit>()
        var gets = 0
        var posts = 0
        val api = TripsApi("http://localhost:8080", MockEngine { request ->
            if (request.method == HttpMethod.Get) {
                gets++
                respond(tripPageJson("[]"), headers = jsonHeaders)
            } else {
                posts++
                entered.complete(Unit)
                complete.await()
                respond(tripJson, HttpStatusCode.Created, jsonHeaders)
            }
        })
        try {
            val store = TripsState(api)
            store.refresh()
            val save = async { store.create("Zagreb", "2027-01-01", "2027-01-02") }
            entered.await()
            assertTrue(store.state.value.isSaving)
            assertFalse(store.create("Zagreb", "2027-01-01", "2027-01-02"))
            store.refresh()
            complete.complete(Unit)
            assertTrue(save.await())
            assertEquals(1, posts)
            assertEquals(1, gets)
        } finally { api.close() }
    }

    @Test
    fun propagatesCancellationAndClearsLoadingState() = runTest {
        val api = TripsApi("http://localhost:8080", MockEngine { throw CancellationException("Cancelled") })
        try {
            val store = TripsState(api)
            val error = try { store.refresh(); null } catch (error: CancellationException) { error }
            assertIs<CancellationException>(error)
            assertFalse(store.state.value.isLoading)
            assertEquals(null, store.state.value.loadError)
        } finally { api.close() }
    }
}
