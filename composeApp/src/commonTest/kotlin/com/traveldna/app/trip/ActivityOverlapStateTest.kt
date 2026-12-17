package com.traveldna.app.trip

import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.toByteArray
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlin.test.*

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class ActivityOverlapStateTest {
    private val request = ActivityOverlapRequest("2027-05-14", "09:30", 60, "editing")
    private val item = ActivityOverlap("other", "2027-05-14", "Museum", "09:00", 90)
    private val headers = headersOf(HttpHeaders.ContentType, "application/json")

    @Test
    fun debouncesChangedIntervalsSendsTheFullDraftAndClearsWithoutARequest() = runTest {
        val requests = mutableListOf<ActivityOverlapRequest>()
        val api = TripsApi("http://localhost", MockEngine { call ->
            assertEquals(HttpMethod.Post, call.method)
            assertEquals("/api/trips/trip/activities/overlaps", call.url.encodedPath)
            requests += Json.decodeFromString<ActivityOverlapRequest>(call.body.toByteArray().decodeToString())
            respond(Json.encodeToString(ActivityOverlaps(listOf(item), false)), headers = headers)
        })
        try {
            val store = ActivityOverlapState(api, "trip", backgroundScope)
            store.check(request)
            advanceTimeBy(250); runCurrent()
            val changed = request.copy(date = "2027-05-15", durationMinutes = 90)
            store.check(changed)
            advanceTimeBy(499); runCurrent()
            assertTrue(requests.isEmpty())
            advanceTimeBy(1); runCurrent()
            store.state.first { it.checked }
            assertEquals(listOf(changed), requests)
            assertEquals(item, store.state.value.items.single())
            store.check(null)
            advanceTimeBy(600); runCurrent()
            assertEquals(1, requests.size)
            assertEquals(ActivityOverlapUiState(), store.state.value)
        } finally { api.close() }
    }

    @Test
    fun oldResponseCannotReplaceAChangedIntervalOrReappearAfterClearingDuration() = runTest {
        val entered = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val api = TripsApi("http://localhost", MockEngine { call ->
            val draft = Json.decodeFromString<ActivityOverlapRequest>(call.body.toByteArray().decodeToString())
            if (draft.durationMinutes == 60) withContext(NonCancellable) {
                entered.complete(Unit); release.await()
                respond(Json.encodeToString(ActivityOverlaps(listOf(item), false)), headers = headers)
            } else respond(Json.encodeToString(ActivityOverlaps(emptyList(), false)), headers = headers)
        })
        try {
            val store = ActivityOverlapState(api, "trip", backgroundScope)
            store.check(request)
            advanceTimeBy(500); runCurrent(); entered.await()
            val changed = request.copy(durationMinutes = 30)
            store.check(changed)
            advanceTimeBy(500); runCurrent()
            store.state.first { it.checked }
            assertEquals(changed, store.state.value.request)
            assertTrue(store.state.value.items.isEmpty())
            store.check(null)
            release.complete(Unit); runCurrent()
            assertEquals(ActivityOverlapUiState(), store.state.value)
        } finally { release.complete(Unit); api.close() }
    }

    @Test
    fun failedOrUnboundedChecksAreNotReportedAsConflictFreeAndCanBeRetried() = runTest {
        var mode = 0
        val api = TripsApi("http://localhost", MockEngine {
            when (mode) {
                0 -> respond("Private server details", HttpStatusCode.InternalServerError)
                1 -> respond(Json.encodeToString(ActivityOverlaps(List(6) { item.copy(id = "$it") }, true)), headers = headers)
                else -> respond(Json.encodeToString(ActivityOverlaps(List(5) { item.copy(id = "$it") }, true)), headers = headers)
            }
        })
        try {
            val store = ActivityOverlapState(api, "trip", backgroundScope)
            for (next in 0..2) {
                mode = next
                store.check(request)
                advanceTimeBy(500); runCurrent()
                store.state.first { it.checked || it.error != null }
                if (next < 2) {
                    assertFalse(store.state.value.checked)
                    assertNotNull(store.state.value.error)
                    assertFalse(store.state.value.error!!.contains("Private"))
                    assertFalse(store.state.value.isLoading)
                } else {
                    assertNull(store.state.value.error)
                    assertTrue(store.state.value.checked)
                    assertTrue(store.state.value.hasMore)
                    assertEquals(5, store.state.value.items.size)
                }
            }
        } finally { api.close() }
    }
}
