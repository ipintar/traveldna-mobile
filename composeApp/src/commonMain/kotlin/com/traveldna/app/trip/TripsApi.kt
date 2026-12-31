package com.traveldna.app.trip

import io.ktor.client.HttpClient
import io.ktor.client.HttpClientConfig
import io.ktor.client.call.body
import io.ktor.client.engine.HttpClientEngine
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.request.get
import io.ktor.client.request.put
import io.ktor.client.request.delete
import io.ktor.client.request.post
import io.ktor.client.request.parameter
import io.ktor.client.request.setBody
import io.ktor.http.ContentType
import io.ktor.http.contentType
import io.ktor.serialization.kotlinx.json.json
import com.traveldna.app.auth.ApiSession
import io.ktor.client.plugins.HttpSend
import io.ktor.client.plugins.plugin
import io.ktor.http.HttpHeaders
import kotlinx.serialization.json.Json
import io.ktor.client.plugins.websocket.WebSockets
import io.ktor.client.plugins.websocket.webSocketSession
import io.ktor.client.request.header
import io.ktor.websocket.Frame
import io.ktor.websocket.readText
import io.ktor.websocket.send
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.cancel
import com.traveldna.app.notification.NotificationPage
import com.traveldna.app.notification.TripNotification
import com.traveldna.app.notification.UnreadNotifications

import com.traveldna.app.checklist.ChecklistPage
import com.traveldna.app.checklist.ChecklistTextRequest
import com.traveldna.app.checklist.ChecklistCompletionRequest

import com.traveldna.app.expense.ExpensePage
import com.traveldna.app.expense.ExpenseRequest
import com.traveldna.app.expense.ExpenseCategory
import com.traveldna.app.expense.ExpenseCurrencyRequest

import com.traveldna.app.offline.TripSnapshot

import com.traveldna.app.attachment.*
import io.ktor.client.request.forms.MultiPartFormDataContent
import io.ktor.client.request.forms.formData
import io.ktor.http.Headers

class TripsApi(baseUrl: String, engine: HttpClientEngine? = null, private val session: ApiSession? = null) : TripEventSource {
    private val tripsUrl = "${baseUrl.trimEnd('/')}/api/trips"
    private val client = if (engine == null) {
        HttpClient { configureTripsClient() }
    } else {
        HttpClient(engine) { configureTripsClient() }
    }
    private val socketUrl = tripsUrl.replaceFirst("https://", "wss://").replaceFirst("http://", "ws://")
    private val notificationsUrl = "${tripsUrl.removeSuffix("/trips")}/notifications"
    private val liveClient = if (engine == null) HttpClient { configureLiveClient() }
        else HttpClient(engine) { configureLiveClient() }

    override suspend fun connect(tripId: String, onChange: () -> Unit) {
        connectSocket("$socketUrl/$tripId/events", onChange)
    }

    suspend fun connectNotifications(onChange: () -> Unit) {
        connectSocket("${socketUrl.removeSuffix("/trips")}/notifications/live/events", onChange)
    }

    private suspend fun connectSocket(url: String, onChange: () -> Unit) {
        val token = session?.accessToken()
        val socket = withTimeoutOrNull(15_000) {
            liveClient.webSocketSession(url) {
                if (token != null) header(HttpHeaders.Authorization, "Bearer $token")
            }
        } ?: throw TripApiException("Live connection timed out.")
        try {
            onChange()
            while (true) {
                val frame = withTimeoutOrNull(65_000) { socket.incoming.receiveCatching().getOrNull() } ?: break
                if (frame.data.size > 1_024) throw TripApiException("Unexpected live notification size.")
                if (frame is Frame.Text) when (frame.readText()) {
                    "{\"type\":\"changed\"}" -> onChange()
                    "{\"type\":\"ping\"}" -> socket.send("pong")
                }
            }
        } finally { socket.cancel() }
    }

    suspend fun getNotifications(page: Int = 0, unreadOnly: Boolean = true): NotificationPage {
        val response = client.get(notificationsUrl) { parameter("page", page); parameter("size", 20); parameter("unreadOnly", unreadOnly) }
        if (response.status.value != 200) throw TripApiException("Could not load notifications. Please refresh.")
        return response.body()
    }

    suspend fun getUnreadNotifications(): UnreadNotifications {
        val response = client.get("$notificationsUrl/unread-count")
        if (response.status.value != 200) throw TripApiException("Could not refresh notification count.")
        return response.body()
    }

    suspend fun readNotification(id: Long): TripNotification {
        val response = client.put("$notificationsUrl/$id/read")
        when (response.status.value) {
            200 -> return response.body()
            404 -> throw TripNotFoundException()
            else -> throw TripApiException("Could not open this notification. Please try again.")
        }
    }

    suspend fun dismissNotification(id: Long) {
        val response = client.delete("$notificationsUrl/$id")
        when (response.status.value) {
            204 -> return
            404 -> throw TripNotFoundException()
            else -> throw TripApiException("Could not confirm removal. Refresh before trying again.")
        }
    }

    init {
        if (session != null) client.plugin(HttpSend).intercept { request ->
            val token = session.accessToken()
            request.headers[HttpHeaders.Authorization] = "Bearer $token"
            val call = execute(request)
            if (call.response.status.value == 401) {
                session.rejected(token)
                throw TripApiException("Your session is no longer accepted. Sign in again.")
            }
            call
        }
    }

    suspend fun getTripPage(page: Int = 0, scope: TripScope = TripScope.OWNED): TripPage {
        val response = client.get(tripsUrl) {
            parameter("page", page); parameter("size", 20)
            if (scope == TripScope.SHARED) parameter("scope", "SHARED")
        }
        if (response.status.value != 200) throw TripApiException("Could not load trips. Please try again.")
        return response.body()
    }

    suspend fun getTrip(id: String): Trip {
        val response = client.get("$tripsUrl/$id")
        when (response.status.value) {
            200 -> return response.body()
            404 -> throw TripNotFoundException()
            else -> throw TripApiException("Could not load this trip. Please try again.")
        }
    }

    suspend fun createTrip(request: CreateTripRequest): Trip {
        val response = client.post(tripsUrl) {
            contentType(ContentType.Application.Json)
            setBody(request)
        }
        when (response.status.value) {
            201 -> return response.body()
            400 -> throw TripApiException("Check the trip name and dates, then try again.")
            else -> throw TripApiException("Could not save the trip. Refresh the list before trying again.")
        }
    }

    suspend fun updateTrip(id: String, request: CreateTripRequest): Trip {
        val response = client.put("$tripsUrl/$id") {
            contentType(ContentType.Application.Json)
            setBody(request)
        }
        when (response.status.value) {
            200 -> return response.body()
            400 -> throw TripValidationException()
            404 -> throw TripNotFoundException()
            409 -> throw TripDateConflictException()
            else -> throw TripApiException("Could not confirm the update. Refresh the trip before trying again.")
        }
    }

    suspend fun deleteTrip(id: String) {
        val response = client.delete("$tripsUrl/$id")
        when (response.status.value) {
            204 -> return
            404 -> throw TripNotFoundException()
            else -> throw TripApiException("Could not confirm the deletion. Check whether the trip still exists before trying again.")
        }
    }

    suspend fun duplicateTrip(id: String, request: DuplicateTripRequest): Trip {
        val response = client.post("$tripsUrl/$id/duplicate") {
            contentType(ContentType.Application.Json)
            setBody(request)
        }
        when (response.status.value) {
            201 -> return response.body()
            400 -> throw TripValidationException()
            404 -> throw TripNotFoundException()
            else -> throw TripApiException("Could not confirm the copy. Check My trips before trying again.")
        }
    }

    suspend fun createTripInvitation(id: String): TripInvitation {
        val response = client.post("$tripsUrl/$id/invitation")
        when (response.status.value) {
            201 -> return response.body()
            404 -> throw TripNotFoundException()
            else -> throw TripApiException("Could not create an invitation. Try creating a new code.")
        }
    }

    suspend fun joinTrip(code: String, displayName: String? = null): Trip {
        val response = client.post("${tripsUrl.removeSuffix("/trips")}/trip-invitations/accept") {
            contentType(ContentType.Application.Json); setBody(JoinTripRequest(code.trim(), displayName?.trim()))
        }
        when (response.status.value) {
            200 -> return response.body()
            400 -> throw TripApiException("Check the code and your name. You cannot join a trip you already own.")
            404 -> throw TripApiException("This invitation is invalid, expired or no longer available.")
            else -> throw TripApiException("Could not confirm access. Try again with the same code.")
        }
    }

    suspend fun stopTripSharing(id: String) {
        val response = client.delete("$tripsUrl/$id/sharing")
        when (response.status.value) {
            204 -> return
            404 -> throw TripNotFoundException()
            else -> throw TripApiException("Could not confirm that sharing stopped. Try again.")
        }
    }

    suspend fun getAttachments(trip:String,activity:String):List<Attachment> {
        val response=client.get("$tripsUrl/$trip/activities/$activity/attachments")
        if(response.status.value==404) throw TripNotFoundException()
        if(response.status.value!=200) throw TripApiException("Could not load attachments.")
        return response.body()
    }
    suspend fun uploadAttachment(trip:String,activity:String,file:PickedAttachment) {
        require(file.bytes.size in 1..MAX_ATTACHMENT_BYTES)
        val safeName=file.filename.take(120).map { if(it.isLetterOrDigit() && it.code<128 || it in "._ -") it else '_' }.joinToString("")
        val response=client.post("$tripsUrl/$trip/activities/$activity/attachments") {
            setBody(MultiPartFormDataContent(formData {
                append("file",file.bytes,Headers.build {
                    append(HttpHeaders.ContentType,"application/octet-stream")
                    append(HttpHeaders.ContentDisposition,"filename=\"$safeName\"")
                })
            }))
        }
        if(response.status.value!=201) throw TripApiException("Could not confirm upload. Use PDF/JPG/PNG up to 5 MiB; trip limit is 10 files / 20 MiB. Refresh before retrying.")
    }
    suspend fun downloadAttachment(trip:String,activity:String,item:Attachment):DownloadedAttachment {
        val response=client.get("$tripsUrl/$trip/activities/$activity/attachments/${item.id}/content")
        if(response.status.value!=200) throw TripApiException("File is no longer available or connection failed.")
        val length=response.headers[HttpHeaders.ContentLength]?.toLongOrNull()
        require(length!=null && length in 1..MAX_ATTACHMENT_BYTES.toLong())
        val bytes=response.body<ByteArray>(); require(bytes.size.toLong()==length)
        return DownloadedAttachment(item,bytes)
    }
    suspend fun deleteAttachment(trip:String,activity:String,id:String) {
        val response=client.delete("$tripsUrl/$trip/activities/$activity/attachments/$id")
        if(response.status.value!=204) throw TripApiException("Could not confirm deletion. Refresh and check your access.")
    }

    suspend fun getSnapshot(tripId: String): TripSnapshot {
        val response=client.get("$tripsUrl/$tripId/snapshot")
        if(response.status.value==404) throw TripNotFoundException()
        if(response.status.value==409) throw TripApiException("Save/export supports up to 500 activities per trip.")
        if(response.status.value!=200) throw TripApiException("Could not download plan. Check your connection.")
        return response.body()
    }

    suspend fun getExpenses(tripId: String, page: Int = 0): ExpensePage {
        val response = client.get("$tripsUrl/$tripId/expenses") { parameter("page", page); parameter("size", 20) }
        if (response.status.value == 404) throw TripNotFoundException()
        if (response.status.value != 200) throw TripApiException("Could not load expenses. Please refresh.")
        return response.body()
    }
    suspend fun saveExpense(tripId: String, id: String?, name: String, amount: String, category: ExpenseCategory, currency: String) {
        val request = ExpenseRequest(name, amount, category, currency)
        val response = if (id == null) client.post("$tripsUrl/$tripId/expenses") {
            contentType(ContentType.Application.Json); setBody(request)
        } else client.put("$tripsUrl/$tripId/expenses/$id") {
            contentType(ContentType.Application.Json); setBody(request)
        }
        if (response.status.value !in listOf(200,201)) throw TripApiException("Could not confirm expense. Refresh and check the amount, currency and access.")
    }
    suspend fun setExpenseCurrency(tripId: String, currency: String) {
        val response = client.put("$tripsUrl/$tripId/expenses/currency") {
            contentType(ContentType.Application.Json); setBody(ExpenseCurrencyRequest(currency))
        }
        if (response.status.value != 204) throw TripApiException("Use an ISO currency code. Currency can change only when the expense list is empty; amounts are not converted.")
    }
    suspend fun deleteExpense(tripId: String, id: String) {
        val response = client.delete("$tripsUrl/$tripId/expenses/$id")
        if (response.status.value != 204) throw TripApiException("Could not confirm deletion. Refresh and check before trying again.")
    }

    suspend fun getChecklist(tripId: String, page: Int = 0): ChecklistPage {
        val response = client.get("$tripsUrl/$tripId/checklist") { parameter("page", page); parameter("size", 20) }
        when (response.status.value) {
            200 -> return response.body()
            404 -> throw TripNotFoundException()
            else -> throw TripApiException("Could not load checklist. Please refresh.")
        }
    }

    suspend fun createChecklistItem(tripId: String, text: String) {
        val response = client.post("$tripsUrl/$tripId/checklist") {
            contentType(ContentType.Application.Json); setBody(ChecklistTextRequest(text))
        }
        if (response.status.value != 201) throw TripApiException("Could not confirm the new item. Refresh and check before trying again.")
    }

    suspend fun renameChecklistItem(tripId: String, itemId: String, text: String) {
        val response = client.put("$tripsUrl/$tripId/checklist/$itemId") {
            contentType(ContentType.Application.Json); setBody(ChecklistTextRequest(text))
        }
        if (response.status.value != 200) throw TripApiException("Could not confirm the item change. Refresh and check your access.")
    }

    suspend fun completeChecklistItem(tripId: String, itemId: String, completed: Boolean) {
        val response = client.put("$tripsUrl/$tripId/checklist/$itemId/completion") {
            contentType(ContentType.Application.Json); setBody(ChecklistCompletionRequest(completed))
        }
        if (response.status.value != 200) throw TripApiException("Could not confirm the check mark. Refresh and check your access.")
    }

    suspend fun deleteChecklistItem(tripId: String, itemId: String) {
        val response = client.delete("$tripsUrl/$tripId/checklist/$itemId")
        if (response.status.value != 204) throw TripApiException("Could not confirm deletion. Refresh and check before trying again.")
    }

    suspend fun getTripGroup(id: String, page: Int = 0): TripGroupPage {
        val response = client.get("$tripsUrl/$id/group") { parameter("page", page); parameter("size", 20) }
        when (response.status.value) {
            200 -> return response.body()
            404 -> throw TripNotFoundException()
            else -> throw TripApiException("Could not load the group. Please refresh.")
        }
    }

    suspend fun updateTripMemberRole(id: String, memberId: String, role: TripRole) {
        val response = client.put("$tripsUrl/$id/members/$memberId/role") {
            contentType(ContentType.Application.Json); setBody(MemberRoleRequest(role))
        }
        when (response.status.value) {
            204 -> return
            400 -> throw TripApiException("Choose Editor or Read only. The owner cannot be changed.")
            404 -> throw TripApiException("The member or permission is no longer available. Refresh the group.")
            else -> throw TripApiException("Could not confirm the role change. Refresh the group before trying again.")
        }
    }

    suspend fun removeTripMember(id: String, memberId: String) {
        val response = client.delete("$tripsUrl/$id/members/$memberId")
        when (response.status.value) {
            204 -> return
            404 -> throw TripNotFoundException()
            else -> throw TripApiException("Could not confirm removal. Refresh the group before trying again.")
        }
    }

    suspend fun leaveTripGroup(id: String) {
        val response = client.delete("$tripsUrl/$id/members/me")
        if (response.status.value !in listOf(204, 404)) throw TripApiException("Could not confirm that you left. Please try again.")
    }

    suspend fun renameTripMember(id: String, name: String) {
        val response = client.put("$tripsUrl/$id/members/me") {
            contentType(ContentType.Application.Json); setBody(MemberNameRequest(name.trim()))
        }
        when (response.status.value) {
            204 -> return
            400 -> throw TripApiException("Use a name with 1 to 80 characters and no control characters.")
            404 -> throw TripNotFoundException()
            else -> throw TripApiException("Could not confirm the name change. Refresh the group.")
        }
    }

    suspend fun searchPlaces(query: String): List<ActivityLocation> {
        val response = client.get("${tripsUrl.removeSuffix("/trips")}/places/search") {
            parameter("query", query)
        }
        when (response.status.value) {
            200 -> return response.body()
            429 -> throw TripApiException("Too many place searches. Please wait and try again.")
            503 -> throw TripApiException("Place search is currently unavailable. You can save the activity without a location.")
            504 -> throw TripApiException("Place search timed out. Please try again.")
            else -> throw TripApiException("Could not search places. Please try again.")
        }
    }

    fun close() { liveClient.close(); client.close() }

    suspend fun getActivities(tripId: String, date: String, page: Int = 0): ActivityPage {
        val response = client.get("$tripsUrl/$tripId/activities") {
            parameter("date", date)
            parameter("page", page)
            parameter("size", 50)
        }
        when (response.status.value) {
            200 -> return response.body()
            404 -> throw TripNotFoundException()
            else -> throw TripApiException("Could not load activities. Please try again.")
        }
    }

    suspend fun getActivityMap(tripId: String, date: String, page: Int = 0): ActivityMapPage {
        val response = client.get("$tripsUrl/$tripId/activities/map") {
            parameter("date", date)
            parameter("page", page)
            parameter("size", 100)
        }
        when (response.status.value) {
            200 -> return response.body()
            404 -> throw TripNotFoundException()
            else -> throw TripApiException("Could not load activity locations. Please try again.")
        }
    }

    suspend fun updateActivityConnection(tripId: String, sourceId: String, request: ActivityConnectionRequest) {
        val response = client.put("$tripsUrl/$tripId/activities/$sourceId/connection") {
            contentType(ContentType.Application.Json)
            setBody(request)
        }
        if (response.status.value != 204) throw TripApiException("Could not confirm the connection. Refresh locations and try again.")
    }

    suspend fun getActivityPredecessor(tripId: String, request: ActivityPredecessorRequest): ActivityPredecessor {
        val response = client.post("$tripsUrl/$tripId/activities/previous-location") {
            contentType(ContentType.Application.Json)
            setBody(request)
        }
        if (response.status.value != 200) throw TripApiException("Could not check the previous activity. Retry or save without changing travel.")
        return response.body()
    }

    suspend fun updateActivity(tripId: String, activityId: String, request: CreateActivityRequest): TripActivity {
        val response = client.put("$tripsUrl/$tripId/activities/$activityId") {
            contentType(ContentType.Application.Json)
            setBody(request)
        }
        when (response.status.value) {
            200 -> return response.body()
            400 -> throw ActivityValidationException()
            404 -> throw ActivityNotFoundException()
            409 -> throw ActivityOrderConflictException()
            else -> throw TripApiException("Could not confirm the update. Refresh and check the timeline.")
        }
    }

    suspend fun getActivity(tripId: String, activityId: String): TripActivity {
        val response = client.get("$tripsUrl/$tripId/activities/$activityId")
        when (response.status.value) {
            200 -> return response.body()
            404 -> throw ActivityNotFoundException()
            else -> throw TripApiException("Could not check the saved activity. Please try again.")
        }
    }

    suspend fun checkActivityOverlaps(tripId: String, request: ActivityOverlapRequest): ActivityOverlaps {
        val response = client.post("$tripsUrl/$tripId/activities/overlaps") {
            contentType(ContentType.Application.Json)
            setBody(request)
        }
        if (response.status.value != 200) throw TripApiException("Could not check overlaps.")
        return response.body()
    }

    suspend fun deleteActivity(tripId: String, activityId: String) {
        val response = client.delete("$tripsUrl/$tripId/activities/$activityId")
        when (response.status.value) {
            204 -> return
            404 -> throw ActivityNotFoundException()
            else -> throw TripApiException("Could not confirm the deletion. Refresh and check the timeline.")
        }
    }

    suspend fun createActivity(tripId: String, request: CreateActivityRequest): TripActivity {
        val response = client.post("$tripsUrl/$tripId/activities") {
            contentType(ContentType.Application.Json)
            setBody(request)
        }
        when (response.status.value) {
            201 -> return response.body()
            400 -> throw ActivityValidationException()
            404 -> throw TripNotFoundException()
            409 -> throw ActivityOrderConflictException()
            else -> throw TripApiException("Could not confirm the save. Refresh and check the timeline before submitting again.")
        }
    }
}

class TripApiException(message: String) : Exception(message)

class TripNotFoundException : Exception("Trip not found")

class TripValidationException : Exception("Check the trip name and dates, then try again.")

class TripDateConflictException : Exception("Some activities fall outside these dates. Move or delete those activities before shortening the trip.")

class ActivityNotFoundException : Exception("Activity no longer exists. Refresh the timeline.")

class ActivityValidationException : Exception("Check the activity details and try again.")

class ActivityOrderConflictException : Exception("The previous activity changed. Check incoming travel and choose again.")

private fun HttpClientConfig<*>.configureTripsClient() {
    followRedirects = false
    install(ContentNegotiation) { json(Json { ignoreUnknownKeys = true }) }
    install(HttpTimeout) {
        requestTimeoutMillis = 15_000
        connectTimeoutMillis = 10_000
        socketTimeoutMillis = 15_000
    }
}

private fun HttpClientConfig<*>.configureLiveClient() {
    followRedirects = false
    // OkHttp rejects custom maxFrameSize values; validate notification size after receipt instead.
    install(WebSockets)
    install(HttpTimeout) { connectTimeoutMillis = 10_000 }
}
