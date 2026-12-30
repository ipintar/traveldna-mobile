package com.traveldna.app.notification

import com.traveldna.app.trip.TripsApi
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.*
import kotlinx.coroutines.*
import kotlinx.coroutines.test.runTest
import kotlin.test.*

class NotificationsStateTest {
    private val headers = headersOf(HttpHeaders.ContentType, "application/json")
    private fun item(id: Long = 1, read: Boolean = false, date: String = "2027-05-14", activity: String = "\"activity\"") =
        """{"id":$id,"tripId":"trip","tripName":"Rome","activityId":$activity,"targetDate":"$date","title":"Time changed","message":"09:00 → 10:30","createdAt":"2026-12-30T12:00:00Z","read":$read}"""
    private fun page(id: Long = 1, index: Int = 0, unread: Long = 2) =
        """{"items":[${item(id)}],"page":$index,"size":20,"hasNext":${index == 0},"totalElements":21,"totalPages":2,"unreadCount":$unread}"""

    @Test
    fun unreadIsDefaultAndFilterSurvivesRefreshAndPagination() = runTest {
        val filters = mutableListOf<String?>()
        val api = TripsApi("https://api.example.com", MockEngine { request ->
            filters += request.url.parameters["unreadOnly"]
            respond(page(index = request.url.parameters["page"]!!.toInt()), headers = headers)
        })
        try {
            val store = NotificationsState(api)
            store.loadPage()
            store.selectFilter(false)
            assertEquals(0, store.state.value.page)
            store.loadPage(1)
            store.loadPage()
            assertEquals(listOf<String?>("true", "false", "false", "false"), filters)
            assertFalse(store.state.value.unreadOnly)
            store.selectFilter(true)
            assertTrue(store.state.value.unreadOnly)
            assertEquals(0, store.state.value.page)
        } finally { api.close() }
    }

    @Test
    fun openingUnreadRemovesItButKeepsNavigationAndDoesNotReadTwice() = runTest {
        var reads = 0
        val api = TripsApi("https://api.example.com", MockEngine { request ->
            if (request.method == HttpMethod.Put) {
                reads++
                respond(item(read = true), headers = headers)
            } else respond(page(), headers = headers)
        })
        try {
            val store = NotificationsState(api)
            store.loadPage()
            val original = store.state.value.items.single()
            assertNotNull(store.open(original))
            assertTrue(store.state.value.items.isEmpty())
            assertEquals(1, store.state.value.unreadCount)
            assertEquals(20, store.state.value.totalElements)
            assertNull(store.open(original))
            assertEquals(1, reads)
        } finally { api.close() }
    }

    @Test
    fun closedInboxFetchesOnlyCountAndPaginationKeepsOnlyOnePage() = runTest {
        var lists = 0
        val api = TripsApi("https://api.example.com", MockEngine { request ->
            if (request.url.encodedPath.endsWith("unread-count")) respond("""{"unreadCount":2}""", headers = headers)
            else {
                lists++
                assertEquals("20", request.url.parameters["size"])
                val index = request.url.parameters["page"]!!.toInt()
                respond(page(if (index == 0) 1 else 2, index), headers = headers)
            }
        })
        try {
            val store = NotificationsState(api)
            store.refreshCount()
            assertEquals(2, store.state.value.unreadCount)
            assertEquals(0, lists)
            store.loadPage()
            store.loadPage(1)
            assertEquals(listOf(2L), store.state.value.items.map { it.id })
            assertEquals(1, store.state.value.page)
        } finally { api.close() }
    }

    @Test
    fun openingMarksReadButKeepsItemAndUsesFreshNavigationTarget() = runTest {
        val api = TripsApi("https://api.example.com", MockEngine { request ->
            if (request.method == HttpMethod.Put) {
                assertEquals("/api/notifications/1/read", request.url.encodedPath)
                respond(item(read = true, date = "2027-05-16", activity = "null"), headers = headers)
            } else respond(page(), headers = headers)
        })
        try {
            val store = NotificationsState(api)
            store.loadPage()
            store.selectFilter(false)
            val original = store.state.value.items.single()
            val target = assertNotNull(store.open(original))
            assertEquals("trip", target.tripId)
            assertEquals("2027-05-16", target.date)
            assertNull(target.activityId)
            assertTrue(store.state.value.items.single().read)
            assertEquals(1, store.state.value.unreadCount)
            store.open(original)
            assertEquals(1, store.state.value.unreadCount)
        } finally { api.close() }
    }

    @Test
    fun dismissDeletesOnlyChosenReceiptAndReloadsFirstPage() = runTest {
        var deleted = false
        val api = TripsApi("https://api.example.com", MockEngine { request ->
            if (request.method == HttpMethod.Delete) {
                assertEquals("/api/notifications/2", request.url.encodedPath)
                deleted = true
                respond("", HttpStatusCode.NoContent)
            } else {
                val index = request.url.parameters["page"]!!.toInt()
                if (deleted) assertEquals(0, index)
                respond(page(if (deleted) 3 else 2, index, unread = if (deleted) 1 else 2), headers = headers)
            }
        })
        try {
            val store = NotificationsState(api)
            store.loadPage(1)
            store.dismiss(store.state.value.items.single())
            assertTrue(deleted)
            assertEquals(listOf(3L), store.state.value.items.map { it.id })
            assertEquals(0, store.state.value.page)
            assertEquals(1, store.state.value.unreadCount)
        } finally { api.close() }
    }

    @Test
    fun revokedNotificationDoesNotNavigateAndRechecksUnreadCount() = runTest {
        val api = TripsApi("https://api.example.com", MockEngine { request ->
            when {
                request.method == HttpMethod.Put -> respond("", HttpStatusCode.NotFound)
                request.url.encodedPath.endsWith("unread-count") -> respond("""{"unreadCount":0}""", headers = headers)
                else -> respond(page(), headers = headers)
            }
        })
        try {
            val store = NotificationsState(api)
            store.loadPage()
            assertNull(store.open(store.state.value.items.single()))
            assertTrue(store.state.value.items.isEmpty())
            assertEquals(0, store.state.value.unreadCount)
            assertNotNull(store.state.value.error)
        } finally { api.close() }
    }

    @Test
    fun uncertainDismissDoesNotRetryOrOptimisticallyRemoveItem() = runTest {
        var deletes = 0
        val api = TripsApi("https://api.example.com", MockEngine { request ->
            if (request.method == HttpMethod.Delete) { deletes++; respond("", HttpStatusCode.InternalServerError) }
            else respond(page(), headers = headers)
        })
        try {
            val store = NotificationsState(api)
            store.loadPage()
            store.dismiss(store.state.value.items.single())
            assertEquals(1, deletes)
            assertEquals(1, store.state.value.items.size)
            assertNotNull(store.state.value.error)
            assertFalse(store.state.value.busy)
        } finally { api.close() }
    }

    @Test
    fun liveRefreshWaitsForReadAndAppliesAuthoritativeCount() = runTest {
        val started = CompletableDeferred<Unit>()
        val finish = CompletableDeferred<Unit>()
        val api = TripsApi("https://api.example.com", MockEngine { request ->
            when {
                request.method == HttpMethod.Put -> {
                    started.complete(Unit); finish.await(); respond(item(read = true), headers = headers)
                }
                request.url.encodedPath.endsWith("unread-count") -> respond("""{"unreadCount":0}""", headers = headers)
                else -> respond(page(), headers = headers)
            }
        })
        try {
            val store = NotificationsState(api)
            store.loadPage()
            val reading = async { store.open(store.state.value.items.single()) }
            started.await()
            val refreshing = async { store.refreshCount() }
            finish.complete(Unit)
            assertNotNull(reading.await())
            refreshing.await()
            assertEquals(0, store.state.value.unreadCount)
            assertFalse(store.state.value.busy)
        } finally { api.close() }
    }
}
