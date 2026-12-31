package com.traveldna.app.checklist

import com.traveldna.app.trip.TripRole
import com.traveldna.app.trip.TripsApi
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.toByteArray
import io.ktor.http.*
import kotlinx.coroutines.*
import kotlinx.coroutines.test.runTest
import kotlin.test.*

class ChecklistStateTest {
    private val headers = headersOf(HttpHeaders.ContentType, "application/json")
    private fun page(id: String = "one", index: Int = 0, completed: Boolean = false) =
        """{"items":[{"id":"$id","text":"Passport","completed":$completed}],"page":$index,"size":20,"hasNext":${index == 0},"totalElements":21,"totalPages":2}"""

    @Test
    fun creationValidatesAndTrimsTextThenReturnsToFirstBoundedPage() = runTest {
        var posts = 0
        val api = TripsApi("https://api.example.com", MockEngine { request ->
            if (request.method == HttpMethod.Post) {
                posts++
                assertEquals("""{"text":"Passport"}""", request.body.toByteArray().decodeToString())
                respond("{}", HttpStatusCode.Created, headers)
            } else {
                assertEquals("20", request.url.parameters["size"])
                val index = request.url.parameters["page"]!!.toInt()
                respond(page(if (posts > 0) "new" else "one", index), headers = headers)
            }
        })
        try {
            val store = ChecklistState(api, "trip", TripRole.EDITOR)
            store.load(1)
            assertFalse(store.create(" "))
            assertFalse(store.create("x".repeat(201)))
            assertFalse(store.create("a\nb"))
            assertTrue(store.create(" Passport "))
            assertEquals(1, posts)
            assertEquals(0, store.state.value.page)
            assertEquals(listOf("new"), store.state.value.items.map { it.id })
        } finally { api.close() }
    }

    @Test
    fun readerCannotMutateAndLiveRefreshReplacesOnlyCurrentPage() = runTest {
        var writes = 0
        val api = TripsApi("https://api.example.com", MockEngine { request ->
            if (request.method != HttpMethod.Get) writes++
            respond(page(index = request.url.parameters["page"]!!.toInt()), headers = headers)
        })
        try {
            val store = ChecklistState(api, "trip", TripRole.VIEWER)
            store.load(1)
            val item = store.state.value.items.single()
            assertFalse(store.create("No"))
            assertFalse(store.rename(item, "No"))
            assertFalse(store.complete(item, true))
            assertFalse(store.delete(item))
            store.refreshLive()
            assertEquals(1, store.state.value.page)
            assertEquals(1, store.state.value.items.size)
            assertEquals(0, writes)
        } finally { api.close() }
    }

    @Test
    fun uncertainWriteKeepsConfirmedStateAndRequiresManualRefreshWithoutRetry() = runTest {
        var puts = 0
        val api = TripsApi("https://api.example.com", MockEngine { request ->
            if (request.method == HttpMethod.Put) {
                puts++
                assertEquals("/api/trips/trip/checklist/one/completion", request.url.encodedPath)
                assertEquals("""{"completed":true}""", request.body.toByteArray().decodeToString())
                respond("", HttpStatusCode.InternalServerError)
            } else respond(page(), headers = headers)
        })
        try {
            val store = ChecklistState(api, "trip", TripRole.OWNER)
            store.load()
            val item = store.state.value.items.single()
            assertFalse(store.complete(item, true))
            assertFalse(store.state.value.items.single().completed)
            assertTrue(store.state.value.needsReview)
            assertFalse(store.complete(item, true))
            store.refreshLive()
            assertTrue(store.state.value.needsReview)
            assertEquals(1, puts)
            store.load()
            assertFalse(store.state.value.needsReview)
            assertFalse(store.state.value.busy)
        } finally { api.close() }
    }

    @Test
    fun liveRefreshWaitsForWriteAndRenameDoesNotSendCompletion() = runTest {
        val started = CompletableDeferred<Unit>()
        val finish = CompletableDeferred<Unit>()
        var completed = false
        val api = TripsApi("https://api.example.com", MockEngine { request ->
            if (request.method == HttpMethod.Put) {
                assertEquals("/api/trips/trip/checklist/one", request.url.encodedPath)
                assertEquals("""{"text":"Documents"}""", request.body.toByteArray().decodeToString())
                started.complete(Unit); finish.await(); completed = true
                respond("{}", headers = headers)
            } else respond(page(completed = completed), headers = headers)
        })
        try {
            val store = ChecklistState(api, "trip", TripRole.EDITOR)
            store.load()
            val writing = async { store.rename(store.state.value.items.single(), " Documents ") }
            started.await()
            val refresh = async { store.refreshLive() }
            finish.complete(Unit)
            assertTrue(writing.await())
            refresh.await()
            assertTrue(store.state.value.items.single().completed)
            assertFalse(store.state.value.busy)
        } finally { api.close() }
    }

    @Test
    fun deletingLastItemOnLaterPageFallsBackToFirstPageAndRevocationClearsData() = runTest {
        var deleted = false
        var revoked = false
        val api = TripsApi("https://api.example.com", MockEngine { request ->
            when {
                request.method == HttpMethod.Delete -> { deleted = true; respond("", HttpStatusCode.NoContent) }
                revoked -> respond("", HttpStatusCode.NotFound)
                else -> {
                    val index = request.url.parameters["page"]!!.toInt()
                    respond(if (deleted && index == 1) """{"items":[],"page":1,"size":20,"hasNext":false,"totalElements":20,"totalPages":1}"""
                        else page(index = index), headers = headers)
                }
            }
        })
        try {
            val store = ChecklistState(api, "trip", TripRole.OWNER)
            store.load(1)
            assertTrue(store.delete(store.state.value.items.single()))
            assertEquals(0, store.state.value.page)
            revoked = true
            store.refreshLive()
            assertTrue(store.state.value.unavailable)
            assertTrue(store.state.value.items.isEmpty())
        } finally { api.close() }
    }

    @Test
    fun cancellationReleasesWriteLockAndKeepsReviewRequirement() = runTest {
        val started = CompletableDeferred<Unit>()
        val api = TripsApi("https://api.example.com", MockEngine { request ->
            if (request.method == HttpMethod.Post) { started.complete(Unit); awaitCancellation() }
            else respond(page(), headers = headers)
        })
        try {
            val store = ChecklistState(api, "trip", TripRole.OWNER)
            store.load()
            val writing = launch { store.create("Bag") }
            started.await(); writing.cancelAndJoin()
            assertFalse(store.state.value.busy)
            assertTrue(store.state.value.needsReview)
            store.load()
            assertFalse(store.state.value.needsReview)
        } finally { api.close() }
    }
}
