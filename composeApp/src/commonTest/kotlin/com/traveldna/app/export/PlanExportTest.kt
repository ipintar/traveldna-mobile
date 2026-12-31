package com.traveldna.app.export
import com.traveldna.app.offline.TripSnapshot
import com.traveldna.app.trip.*
import kotlin.test.*
class PlanExportTest {
    @Test fun exportContainsEveryActivityAndEscapesUserMarkupWithoutExternalResources() {
        val plan=TripSnapshot(Trip("trip","<script>alert(1)</script>","2027-01-01","2027-01-02"),listOf(
            TripActivity("one","2027-01-01","Čakovec & Zagreb","09:00",notes="<img src=x onerror=evil()>"),
            TripActivity("two","2027-01-02","Second day","10:00",durationMinutes=90)),"2026-12-31T00:00:00Z")
        val html=planHtml(plan)
        assertFalse(html.contains("<script>")); assertFalse(html.contains("<img"))
        assertContains(html,"Čakovec &amp; Zagreb"); assertContains(html,"Second day"); assertContains(html,"90 min")
        assertContains(html,"&lt;img"); assertContains(html,"default-src 'none'")
    }
}
