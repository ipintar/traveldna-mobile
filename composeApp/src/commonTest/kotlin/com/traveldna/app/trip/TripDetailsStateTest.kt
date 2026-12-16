package com.traveldna.app.trip

import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

class TripDetailsStateTest {
    private val id = "a4e99298-13de-4adf-9786-d786aeb8359e"
    private val tripJson = """{"id":"$id","name":"Rome weekend","startDate":"2027-05-14","endDate":"2027-05-16","extra":true}"""
    private val jsonHeaders = headersOf(HttpHeaders.ContentType, "application/json")

    @Test
    fun loadsOnlyTheSelectedTripAndDateSelectionDoesNotFetchAgain() = runTest {
        var requests = 0
        val api = TripsApi("http://localhost:8080/", MockEngine { request ->
            requests++
            assertEquals("/api/trips/$id", request.url.encodedPath)
            assertEquals(HttpMethod.Get, request.method)
            respond(tripJson, headers = jsonHeaders)
        })
        try {
            val store = TripDetailsState(api, id)
            store.load()
            val ready = assertIs<TripDetailsUiState.Ready>(store.state.value)
            assertEquals(id, ready.trip.id)
            assertEquals("Rome weekend", ready.trip.name)
            assertEquals(3, ready.days.count)
            assertEquals("2027-05-15", ready.days.selectionOrFirst("2027-05-15").toString())
            assertEquals(1, requests)
        } finally { api.close() }
    }

    @Test
    fun distinguishesMissingTripFromServerErrors() = runTest {
        val api = TripsApi("http://localhost:8080", MockEngine {
            respond("Private server details", HttpStatusCode.NotFound)
        })
        try {
            val store = TripDetailsState(api, id)
            store.load()
            assertIs<TripDetailsUiState.NotFound>(store.state.value)
        } finally { api.close() }
    }

    @Test
    fun serverFailureIsSanitizedAndRetryCanSucceed() = runTest {
        var attempts = 0
        val api = TripsApi("http://localhost:8080", MockEngine {
            attempts++
            if (attempts == 1) respond("Private database details", HttpStatusCode.InternalServerError)
            else respond(tripJson, headers = jsonHeaders)
        })
        try {
            val store = TripDetailsState(api, id)
            store.load()
            val error = assertIs<TripDetailsUiState.Error>(store.state.value)
            assertFalse(error.message.contains("database"))
            store.load()
            assertIs<TripDetailsUiState.Ready>(store.state.value)
            assertEquals(2, attempts)
        } finally { api.close() }
    }

    @Test
    fun networkFailureCanBeRetriedWithoutLeakingExceptionDetails() = runTest {
        var fail = true
        val api = TripsApi("http://localhost:8080", MockEngine {
            if (fail) error("Private host information")
            respond(tripJson, headers = jsonHeaders)
        })
        try {
            val store = TripDetailsState(api, id)
            store.load()
            val error = assertIs<TripDetailsUiState.Error>(store.state.value)
            assertFalse(error.message.contains("Private"))
            fail = false
            store.load()
            assertIs<TripDetailsUiState.Ready>(store.state.value)
        } finally { api.close() }
    }

    @Test
    fun suppressesConcurrentLoadsAndPropagatesCancellation() = runTest {
        val entered = CompletableDeferred<Unit>()
        val cancelled = CompletableDeferred<Unit>()
        var requests = 0
        val api = TripsApi("http://localhost:8080", MockEngine {
            requests++
            if (requests == 1) {
                entered.complete(Unit)
                try { awaitCancellation() } finally { cancelled.complete(Unit) }
            }
            respond(tripJson, headers = jsonHeaders)
        })
        try {
            val store = TripDetailsState(api, id)
            val pending = async { store.load() }
            entered.await()
            assertIs<TripDetailsUiState.Loading>(store.state.value)
            store.load()
            assertEquals(1, requests)
            pending.cancelAndJoin()
            cancelled.await()
            assertTrue(pending.isCancelled)
            assertIs<TripDetailsUiState.Idle>(store.state.value)
            store.load()
            assertIs<TripDetailsUiState.Ready>(store.state.value)
            assertEquals(2, requests)
        } finally { api.close() }
    }

    @Test
    fun invalidDatesNeverProducePartialSuccess() = runTest {
        val api = TripsApi("http://localhost:8080", MockEngine {
            respond(tripJson.replace("2027-05-16", "2027-05-13"), headers = jsonHeaders)
        })
        try {
            val store = TripDetailsState(api, id)
            store.load()
            assertIs<TripDetailsUiState.Error>(store.state.value)
        } finally { api.close() }
    }
}
