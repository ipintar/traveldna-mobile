package com.traveldna.app.export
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
        retained?.destroy()
        val view=WebView(context); retained=view
        view.settings.javaScriptEnabled=false; view.settings.allowFileAccess=false; view.settings.allowContentAccess=false; view.settings.blockNetworkLoads=true
        var started=false
        view.webViewClient=object:WebViewClient() {
            override fun onPageFinished(web:WebView,url:String?) {
                if(started) return; started=true
                // Pass the native adapter directly so repeated layout/write requests retain its lifecycle.
                val adapter=web.createPrintDocumentAdapter("TravelDNA itinerary")
                try { context.getSystemService(PrintManager::class.java).print(title.take(120),adapter,PrintAttributes.Builder().setMediaSize(PrintAttributes.MediaSize.ISO_A4).build()) }
                catch(failure:Exception) { web.destroy(); retained=null }
            }
        }
        view.loadDataWithBaseURL(null,content,"text/html","UTF-8",null)
    } }
}
