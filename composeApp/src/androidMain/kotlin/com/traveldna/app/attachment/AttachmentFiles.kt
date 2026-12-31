package com.traveldna.app.attachment
import android.content.Intent
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.FileProvider
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.UUID
import kotlinx.coroutines.*
@Composable internal actual fun rememberAttachmentPicker(onPicked:(PickedAttachment)->Unit,onError:(String)->Unit):()->Unit {
    val context=LocalContext.current
    val scope=rememberCoroutineScope()
    val picked by rememberUpdatedState(onPicked); val failed by rememberUpdatedState(onError)
    val launcher=rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if(uri!=null) scope.launch {
            try {
                val file=withContext(Dispatchers.IO) {
                    val name=context.contentResolver.query(uri,arrayOf(OpenableColumns.DISPLAY_NAME),null,null,null)?.use { cursor ->
                        if(cursor.moveToFirst()) cursor.getString(0) else "attachment"
                    } ?: "attachment"
                    val bytes=context.contentResolver.openInputStream(uri)!!.use { input ->
                        val output=ByteArrayOutputStream(); val buffer=ByteArray(8192)
                        while(true) { val count=input.read(buffer); if(count<0) break; require(output.size()+count<=MAX_ATTACHMENT_BYTES); output.write(buffer,0,count) }
                        output.toByteArray()
                    }
                    require(bytes.isNotEmpty()); PickedAttachment(name,bytes)
                }
                picked(file)
            } catch(cancelled:CancellationException) { throw cancelled }
            catch(_:Exception) { failed("Choose a PDF, JPG or PNG up to 5 MiB.") }
        }
    }
    return { launcher.launch(arrayOf("application/pdf","image/jpeg","image/png")) }
}
@Composable internal actual fun rememberAttachmentOpener():suspend (DownloadedAttachment)->Unit {
    val context=LocalContext.current
    return remember(context) { { file ->
        val cached=withContext(Dispatchers.IO) {
            require(file.bytes.size in 1..MAX_ATTACHMENT_BYTES)
            val folder=File(context.cacheDir,"attachments").apply { mkdirs() }
            folder.listFiles()?.sortedByDescending { it.lastModified() }?.drop(2)?.forEach { it.delete() }
            val name=file.metadata.filename.replace('/','_').replace('\\','_').take(120)
            File(folder,UUID.randomUUID().toString()+"-"+name).apply { writeBytes(file.bytes) }
        }
        val uri=FileProvider.getUriForFile(context,context.packageName+".files",cached)
        context.startActivity(Intent.createChooser(Intent(Intent.ACTION_VIEW).setDataAndType(uri,file.metadata.mediaType)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION),"Open attachment").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        Unit
    } }
}
