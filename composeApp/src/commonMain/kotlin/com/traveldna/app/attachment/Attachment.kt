package com.traveldna.app.attachment
import androidx.compose.runtime.Composable
import kotlinx.serialization.Serializable
internal const val MAX_ATTACHMENT_BYTES=5*1024*1024
@Serializable
data class Attachment(val id:String,val filename:String,val mediaType:String,val byteSize:Long,val createdAt:String)
data class PickedAttachment(val filename:String,val bytes:ByteArray) {
    override fun toString()="PickedAttachment(bytes=${bytes.size})"
}
data class DownloadedAttachment(val metadata:Attachment,val bytes:ByteArray) {
    override fun toString()="DownloadedAttachment(bytes=${bytes.size})"
}
@Composable internal expect fun rememberAttachmentPicker(onPicked:(PickedAttachment)->Unit,onError:(String)->Unit):()->Unit
@Composable internal expect fun rememberAttachmentOpener():suspend (DownloadedAttachment)->Unit
