package com.traveldna.app.export
import androidx.compose.runtime.Composable
import com.traveldna.app.offline.TripSnapshot
@Composable internal expect fun rememberPlanPrinter(): (String,String)->Unit
private fun html(text:String)=text.replace("&","&amp;").replace("<","&lt;").replace(">","&gt;").replace("\"","&quot;").replace("'","&#39;")
internal fun planHtml(plan:TripSnapshot):String = buildString {
    require(plan.activities.size<=500)
    append("<!doctype html><html><head><meta charset='utf-8'><meta http-equiv='Content-Security-Policy' content=\"default-src 'none'; style-src 'unsafe-inline'\"><style>body{font-family:sans-serif;color:#203b30;font-size:12pt}h1{font-size:24pt}article{margin:16pt 0;page-break-inside:avoid}small{color:#52665e}p{white-space:pre-wrap;overflow-wrap:anywhere}</style></head><body>")
    append("<h1>").append(html(plan.trip.name)).append("</h1><p>").append(html(plan.trip.startDate)).append(" – ").append(html(plan.trip.endDate)).append("</p>")
    append("<small>TravelDNA · Saved ").append(html(plan.savedAt)).append(" · Plan may change</small>")
    if(plan.activities.isEmpty()) append("<p>No activities planned.</p>")
    for(item in plan.activities) {
        append("<article><small>").append(html(item.date)).append(" · ").append(html(item.startTime)).append("</small><h2>").append(html(item.name)).append("</h2>")
        item.durationMinutes?.let { append("<p>").append(it).append(" min</p>") }
        item.location?.let { append("<p>").append(html(it.name)).append("<br>").append(html(it.address)).append("</p>") }
        item.notes?.let { append("<p>").append(html(it)).append("</p>") }
        item.link?.let { append("<p>").append(html(it)).append("</p>") }
        append("</article>")
    }
    append("</body></html>")
}
