@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)
package com.traveldna.app.attachment
import androidx.compose.runtime.*
import kotlinx.cinterop.*
import kotlinx.coroutines.*
import platform.Foundation.*
import platform.UIKit.*
import platform.UniformTypeIdentifiers.*
import platform.CoreGraphics.CGRectMake
import platform.darwin.NSObject
private fun presenter():UIViewController {
    val window=UIApplication.sharedApplication.connectedScenes.filterIsInstance<UIWindowScene>()
        .flatMap { it.windows.filterIsInstance<UIWindow>() }.first { it.isKeyWindow() }
    var current=checkNotNull(window.rootViewController)
    while(current.presentedViewController!=null) current=checkNotNull(current.presentedViewController)
    return current
}
@Composable internal actual fun rememberAttachmentPicker(onPicked:(PickedAttachment)->Unit,onError:(String)->Unit):()->Unit {
    val scope=rememberCoroutineScope()
    val picked by rememberUpdatedState(onPicked); val failed by rememberUpdatedState(onError)
    val delegate=remember(scope) { object:NSObject(),UIDocumentPickerDelegateProtocol {
        override fun documentPicker(controller:UIDocumentPickerViewController,didPickDocumentsAtURLs:List<*>) {
            val url=didPickDocumentsAtURLs.firstOrNull() as? NSURL ?: return
            scope.launch {
                try {
                    val file=withContext(Dispatchers.IO) {
                        val secured=url.startAccessingSecurityScopedResource()
                        try {
                            val attributes=NSFileManager.defaultManager.attributesOfItemAtPath(checkNotNull(url.path),null)
                            val size=(attributes?.get(NSFileSize) as? NSNumber)?.longLongValue ?: error("File size unavailable")
                            require(size in 1..MAX_ATTACHMENT_BYTES.toLong())
                            val data=checkNotNull(NSData.dataWithContentsOfURL(url)); require(data.length.toLong() in 1..MAX_ATTACHMENT_BYTES.toLong())
                            PickedAttachment(url.lastPathComponent ?: "attachment",checkNotNull(data.bytes).reinterpret<ByteVar>().readBytes(data.length.toInt()))
                        } finally { if(secured) url.stopAccessingSecurityScopedResource() }
                    }
                    picked(file)
                } catch(cancelled:CancellationException) { throw cancelled }
                catch(_:Exception) { failed("Choose a PDF, JPG or PNG up to 5 MiB.") }
            }
        }
    } }
    return { val picker=UIDocumentPickerViewController(forOpeningContentTypes=listOf(UTTypePDF,UTTypePNG,UTTypeJPEG),asCopy=true)
        picker.delegate=delegate; picker.allowsMultipleSelection=false; presenter().presentViewController(picker,true,null) }
}
@Composable internal actual fun rememberAttachmentOpener():suspend (DownloadedAttachment)->Unit = remember {
    { file ->
        val path=withContext(Dispatchers.IO) {
            require(file.bytes.size in 1..MAX_ATTACHMENT_BYTES)
            val directory=NSTemporaryDirectory()+"traveldna-attachments"
            NSFileManager.defaultManager.createDirectoryAtPath(directory,true,mapOf(NSFileProtectionKey to NSFileProtectionComplete),null)
            val old=NSFileManager.defaultManager.contentsOfDirectoryAtPath(directory,null)?.filterIsInstance<String>().orEmpty()
            if(old.size>=3) old.forEach { NSFileManager.defaultManager.removeItemAtPath("$directory/$it",null) }
            val name=file.metadata.filename.replace('/','_').replace('\\','_').take(120)
            val target="$directory/${NSUUID().UUIDString}-$name"
            file.bytes.usePinned { pinned ->
                val data=NSData.create(bytes=pinned.addressOf(0),length=file.bytes.size.toULong())
                check(data.writeToFile(target,true))
            }
            NSFileManager.defaultManager.setAttributes(mapOf(NSFileProtectionKey to NSFileProtectionComplete),target,null)
            target
        }
        val host=presenter()
        val controller=UIActivityViewController(activityItems=listOf(NSURL.fileURLWithPath(path)),applicationActivities=null)
        controller.popoverPresentationController?.sourceView=host.view
        controller.popoverPresentationController?.sourceRect=CGRectMake(0.0,0.0,1.0,1.0)
        host.presentViewController(controller,true,null)
        Unit
    }
}
