package com.traveldna.app.export
import android.os.Bundle
import android.os.CancellationSignal
import android.os.ParcelFileDescriptor
import android.print.*
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
@Composable internal actual fun rememberPlanPrinter(): (String,String)->Unit {
    val context=LocalContext.current
    var retained by remember { mutableStateOf<WebView?>(null) }
    DisposableEffect(context) { onDispose { retained?.destroy(); retained=null } }
    return remember(context) { { title,content ->
        check(retained==null) { "Finish the current export first" }
        val view=WebView(context); retained=view
        view.settings.javaScriptEnabled=false; view.settings.allowFileAccess=false; view.settings.allowContentAccess=false; view.settings.blockNetworkLoads=true
        var started=false
        view.webViewClient=object:WebViewClient() {
            override fun onPageFinished(web:WebView,url:String?) {
                if(started) return; started=true
                val delegate=web.createPrintDocumentAdapter("TravelDNA itinerary")
                val adapter=object:PrintDocumentAdapter() {
                    override fun onStart() { delegate.onStart() }
                    override fun onLayout(old:PrintAttributes?,new:PrintAttributes?,signal:CancellationSignal?,callback:LayoutResultCallback?,extras:Bundle?) {
                        delegate.onLayout(old,new,signal,callback,extras)
                    }
                    override fun onWrite(pages:Array<out PageRange>?,destination:ParcelFileDescriptor?,signal:CancellationSignal?,callback:WriteResultCallback?) {
                        delegate.onWrite(pages,destination,signal,callback)
                    }
                    override fun onFinish() {
                        try { delegate.onFinish() } finally { web.destroy(); retained=null }
                    }
                }
                try { context.getSystemService(PrintManager::class.java).print(title.take(120),adapter,PrintAttributes.Builder().setMediaSize(PrintAttributes.MediaSize.ISO_A4).build()) }
                catch(failure:Exception) { web.destroy(); retained=null }
            }
        }
        view.loadDataWithBaseURL(null,content,"text/html","UTF-8",null)
    } }
}
