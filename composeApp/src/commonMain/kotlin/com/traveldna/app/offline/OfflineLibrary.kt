package com.traveldna.app.offline
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.Dispatchers
import com.traveldna.app.export.*
@Composable
internal fun OfflineLibrary(vault: OfflineVault,userId: String?,onBack:()->Unit) {
    var plans by remember { mutableStateOf<List<TripSnapshot>>(emptyList()) }
    var selected by remember { mutableStateOf<TripSnapshot?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope=rememberCoroutineScope()
    val printPlan=rememberPlanPrinter()
    LaunchedEffect(vault,userId) { try { plans=vault.plans(userId) } catch(_:Exception) { error="Could not read saved plans." } }
    Column(Modifier.fillMaxSize().padding(20.dp),verticalArrangement=Arrangement.spacedBy(12.dp)) {
        TextButton(onClick={ if(selected!=null) selected=null else onBack() }) { Text("← Back") }
        Text(selected?.trip?.name ?: "Saved offline",style=MaterialTheme.typography.headlineSmall)
        Text("Read-only copies, saved for 7 days. They may be outdated. Maps, files, expenses and checklists need a connection.",style=MaterialTheme.typography.bodySmall)
        error?.let { Text(it,color=MaterialTheme.colorScheme.error) }
        val plan=selected
        if(plan==null) {
            if(plans.isEmpty()) Text("No saved plans. Open a trip online and choose Save offline.")
            for(item in plans) {
                Row { TextButton(modifier=Modifier.weight(1f),onClick={ selected=item }) { Text(item.trip.name) }
                    TextButton(onClick={ scope.launch { try { vault.remove(item.trip.id); plans=vault.plans(userId) } catch(_:Exception) { error="Could not remove saved copy." } } }) { Text("Remove") } }
            }
        } else {
            TextButton(onClick={ scope.launch { try { printPlan(plan.trip.name,withContext(Dispatchers.Default) { planHtml(plan) }) }
                catch(_:Exception) { error="Could not open PDF export." } } }) { Text("Export PDF") }
            Text("${plan.trip.startDate} – ${plan.trip.endDate}")
            Text("Saved ${plan.savedAt.replace('T',' ').take(16)} UTC",style=MaterialTheme.typography.labelSmall)
            LazyColumn(verticalArrangement=Arrangement.spacedBy(12.dp)) {
                // Count overload preserves Android Studio Live Edit compatibility.
                items(plan.activities.size,key={ plan.activities[it].id }) { index ->
                    val item=plan.activities[index]
                    Column {
                        Text("${item.date} · ${item.startTime}",style=MaterialTheme.typography.labelMedium)
                        Text(item.name,style=MaterialTheme.typography.titleMedium)
                        item.durationMinutes?.let { Text("$it min") }
                        item.location?.let { Text(it.name); Text(it.address,style=MaterialTheme.typography.bodySmall) }
                        item.notes?.let { Text(it) }
                        item.link?.let { Text(it,style=MaterialTheme.typography.bodySmall) }
                    }
                }
            }
        }
    }
}
