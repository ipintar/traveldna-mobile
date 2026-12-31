package com.traveldna.app.attachment
import com.traveldna.app.trip.*
import io.ktor.client.engine.mock.*
import io.ktor.http.*
import kotlinx.coroutines.test.runTest
import kotlin.test.*
class AttachmentsStateTest {
    private val item="""[{"id":"one","filename":"ticket.pdf","mediaType":"application/pdf","byteSize":12,"createdAt":"2026-12-31T00:00:00Z"}]"""
    @Test fun readersCannotWriteAndUnknownUploadNeedsExplicitReviewWithoutRetry()=runTest {
        var writes=0
        val api=TripsApi("https://api.example.com",MockEngine { req ->
            if(req.method!=HttpMethod.Get) { writes++; respond("",HttpStatusCode.InternalServerError) }
            else respond(item,headers=headersOf(HttpHeaders.ContentType,"application/json"))
        })
        try {
            val file=PickedAttachment("ticket.pdf","%PDF-1.4 abc".encodeToByteArray())
            val viewer=AttachmentsState(api,"trip","activity",TripRole.VIEWER); viewer.load()
            assertFalse(viewer.upload(file)); assertFalse(viewer.delete(viewer.state.value.items.single())); assertEquals(0,writes)
            val editor=AttachmentsState(api,"trip","activity",TripRole.EDITOR); editor.load()
            assertFalse(editor.upload(file)); assertTrue(editor.state.value.needsReview)
            assertFalse(editor.upload(file)); assertEquals(1,writes)
            editor.load(clearReview=false); assertTrue(editor.state.value.needsReview)
            editor.load(); assertFalse(editor.state.value.needsReview)
            assertEquals(1,editor.state.value.items.size)
        } finally { api.close() }
    }
    @Test fun fileDownloadUsesProtectedRouteAndChecksBoundedLength()=runTest {
        val bytes="%PDF-1.4 abc".encodeToByteArray()
        val api=TripsApi("https://api.example.com",MockEngine { req ->
            assertEquals("/api/trips/trip/activities/activity/attachments/one/content",req.url.encodedPath)
            respond(bytes,headers=headersOf(HttpHeaders.ContentType to listOf("application/pdf"),HttpHeaders.ContentLength to listOf(bytes.size.toString())))
        })
        try { val file=api.downloadAttachment("trip","activity",Attachment("one","ticket.pdf","application/pdf",bytes.size.toLong(),"now")); assertContentEquals(bytes,file.bytes) }
        finally { api.close() }
    }
}
