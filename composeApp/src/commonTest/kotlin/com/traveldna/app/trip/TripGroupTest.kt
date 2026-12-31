package com.traveldna.app.trip

import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.toByteArray
import io.ktor.http.*
import kotlinx.coroutines.test.runTest
import kotlin.test.*

class TripGroupTest {
    private val headers = headersOf(HttpHeaders.ContentType, "application/json")
    private val owner = Trip("trip", "Rome", "2027-05-14", "2027-05-16")
    private val viewer = owner.copy(access = TripRole.VIEWER)
    private fun member(id: String, name: String, role: String = "VIEWER", self: Boolean = false) =
        """{"userId":"$id","displayName":"$name","role":"$role","currentUser":$self}"""
    private fun group(page: Int = 0, name: String = "Ana", isOwner: Boolean = false): String {
        val leader = member("owner", "Trip owner", "OWNER", isOwner)
        val me = member("ana", name, self = !isOwner)
        val item = if (page == 0) me else member("marko", "Marko")
        return """{"owner":$leader,"self":${if (isOwner) leader else me},"items":[$item],"page":$page,"size":20,"hasNext":${page == 0},"totalElements":21,"totalPages":2}"""
    }

    @Test
    fun ownerChangesRoleAndReloadsWhileEditorsCannotManageRoles() = runTest {
        var puts = 0
        var edited = false
        val api = TripsApi("https://api.example.com", MockEngine { request ->
            if (request.method == HttpMethod.Put) {
                puts++
                assertEquals("/api/trips/trip/members/ana/role", request.url.encodedPath)
                assertEquals("""{"role":"EDITOR"}""", request.body.toByteArray().decodeToString())
                edited = true
                respond("", HttpStatusCode.NoContent)
            } else respond(group(isOwner = true).let { if (edited) it.replace("VIEWER", "EDITOR") else it }, headers = headers)
        })
        try {
            val store = TripSharingState(api, owner)
            store.loadMembers()
            val member = store.state.value.group!!.items.single()
            store.changeRole(member, TripRole.OWNER)
            assertEquals(0, puts)
            store.changeRole(member, TripRole.EDITOR)
            assertEquals(TripRole.EDITOR, store.state.value.group!!.items.single().role)
            val editor = TripSharingState(api, viewer.copy(access = TripRole.EDITOR))
            editor.changeRole(member, TripRole.VIEWER)
            editor.remove(member)
            editor.create(); editor.stop()
            assertEquals(1, puts)
        } finally { api.close() }
    }

    @Test
    fun failedRoleChangeKeepsAuthoritativeRosterWithoutRetry() = runTest {
        var puts = 0
        val api = TripsApi("https://api.example.com", MockEngine { request ->
            if (request.method == HttpMethod.Put) {
                puts++
                respond("", HttpStatusCode.InternalServerError)
            } else respond(group(isOwner = true), headers = headers)
        })
        try {
            val store = TripSharingState(api, owner)
            store.loadMembers()
            store.changeRole(store.state.value.group!!.items.single(), TripRole.EDITOR)
            assertEquals(1, puts)
            assertEquals(TripRole.VIEWER, store.state.value.group!!.items.single().role)
            assertNotNull(store.state.value.error)
            assertFalse(store.state.value.busy)
        } finally { api.close() }
    }

    @Test
    fun paginationKeepsOnlyCurrentPageAndRevocationDropsLoadedGroup() = runTest {
        var revoked = false
        val api = TripsApi("https://api.example.com", MockEngine { request ->
            assertEquals("/api/trips/trip/group", request.url.encodedPath)
            assertEquals("20", request.url.parameters["size"])
            if (revoked) respond("", HttpStatusCode.NotFound)
            else respond(group(request.url.parameters["page"]!!.toInt()), headers = headers)
        })
        try {
            val store = TripSharingState(api, viewer)
            store.loadMembers()
            assertEquals("ana", store.state.value.group!!.items.single().userId)
            store.loadMembers(more = true)
            assertEquals("marko", store.state.value.group!!.items.single().userId)
            assertEquals("ana", store.state.value.group!!.self.userId)
            store.loadMembers(previous = true)
            assertEquals(0, store.state.value.group!!.page)
            revoked = true
            store.loadMembers()
            assertTrue(store.state.value.unavailable)
            assertNull(store.state.value.group)
            assertFalse(store.state.value.busy)
        } finally { api.close() }
    }

    @Test
    fun ownerRemovesViewerThenReloadsAndLocalRoleGuardsPreventOtherWrites() = runTest {
        var deletes = 0
        val api = TripsApi("https://api.example.com", MockEngine { request ->
            if (request.method == HttpMethod.Delete) {
                deletes++
                assertEquals("/api/trips/trip/members/ana", request.url.encodedPath)
                respond("", HttpStatusCode.NoContent)
            } else respond(group(isOwner = true), headers = headers)
        })
        try {
            val store = TripSharingState(api, owner)
            store.loadMembers()
            store.remove(store.state.value.group!!.owner)
            store.rename("Owner")
            store.leave()
            assertEquals(0, deletes)
            store.remove(store.state.value.group!!.items.single())
            assertEquals(1, deletes)
            assertContains(store.state.value.message.orEmpty(), "newly created code")
            val reader = TripSharingState(api, viewer)
            reader.remove(TripMember("ana", "Ana", TripRole.VIEWER, false))
            reader.create()
            reader.stop()
            assertEquals(1, deletes)
        } finally { api.close() }
    }

    @Test
    fun viewerRenamesWithValidationAndCanLeaveAfterAccessAlreadyDisappeared() = runTest {
        var puts = 0
        val api = TripsApi("https://api.example.com", MockEngine { request ->
            when (request.method) {
                HttpMethod.Put -> {
                    puts++
                    assertEquals("/api/trips/trip/members/me", request.url.encodedPath)
                    assertEquals("""{"displayName":"Ana New"}""", request.body.toByteArray().decodeToString())
                    respond("", HttpStatusCode.NoContent)
                }
                HttpMethod.Delete -> {
                    assertEquals("/api/trips/trip/members/me", request.url.encodedPath)
                    respond("", HttpStatusCode.NotFound)
                }
                else -> respond(group(name = "Ana New"), headers = headers)
            }
        })
        try {
            val store = TripSharingState(api, viewer)
            store.rename("\n")
            assertEquals(0, puts)
            store.rename(" Ana New ")
            assertEquals(1, puts)
            assertEquals("Ana New", store.state.value.group!!.self.displayName)
            store.leave()
            assertTrue(store.state.value.left)
            assertNull(store.state.value.group)
            assertFalse(store.state.value.busy)
        } finally { api.close() }
    }

    @Test
    fun joiningRequiresValidPublicNameAndSendsItWithCode() = runTest {
        var calls = 0
        val code = "x".repeat(43)
        val api = TripsApi("https://api.example.com", MockEngine { request ->
            calls++
            assertEquals("""{"code":"$code","displayName":"Ana"}""", request.body.toByteArray().decodeToString())
            respond("""{"id":"trip","name":"Rome","startDate":"2027-05-14","endDate":"2027-05-16","access":"VIEWER"}""", headers = headers)
        })
        try {
            val store = JoinTripState(api)
            assertNull(store.join(code, " "))
            assertNull(store.join(code, "a".repeat(81)))
            assertEquals(0, calls)
            assertNotNull(store.join(code, " Ana "))
            assertEquals(1, calls)
        } finally { api.close() }
    }

    @Test
    fun failedRemovalKeepsRosterAndDoesNotRetryAutomatically() = runTest {
        var deletes = 0
        val api = TripsApi("https://api.example.com", MockEngine { request ->
            if (request.method == HttpMethod.Delete) {
                deletes++
                respond("", HttpStatusCode.InternalServerError)
            } else respond(group(isOwner = true), headers = headers)
        })
        try {
            val store = TripSharingState(api, owner)
            store.loadMembers()
            store.remove(store.state.value.group!!.items.single())
            assertEquals(1, deletes)
            assertNotNull(store.state.value.group)
            assertNotNull(store.state.value.error)
            assertFalse(store.state.value.busy)
        } finally { api.close() }
    }
}
