package com.traveldna.app.attachment
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.traveldna.app.trip.*
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AttachmentsSheet(api:TripsApi,trip:Trip,activity:TripActivity,revision:Long,onDismiss:()->Unit) {
    val store=remember(api,trip.id,activity.id,trip.access) { AttachmentsState(api,trip.id,activity.id,trip.access) }
    val state by store.state.collectAsState()
    val scope=rememberCoroutineScope()
    var opening by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var deleting by remember { mutableStateOf<Attachment?>(null) }
    val opener=rememberAttachmentOpener()
    val picker=rememberAttachmentPicker({ file -> scope.launch { store.upload(file) } },{ error=it })
    LaunchedEffect(store) { store.load() }
    LaunchedEffect(state.unavailable) { if(state.unavailable) onDismiss() }
    var applied by remember(store) { mutableStateOf(revision) }
    LaunchedEffect(store,revision,state.busy) {
        if(!state.busy && revision>applied) { applied=revision; scope.launch(start=CoroutineStart.UNDISPATCHED) { store.load(clearReview=false) } }
    }
    val canWrite=trip.access.canEditPlan && state.loaded && !state.busy && !state.needsReview && !opening
    val busy by rememberUpdatedState(state.busy || opening)
    val sheet=rememberBottomSheetState(initialValue=SheetValue.Hidden,enabledValues=setOf(SheetValue.Hidden,SheetValue.Expanded),confirmValueChange={ it!=SheetValue.Hidden || !busy })
    ModalBottomSheet(onDismissRequest={ if(!busy) onDismiss() },sheetState=sheet,sheetGesturesEnabled=!busy) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(24.dp),verticalArrangement=Arrangement.spacedBy(12.dp)) {
            Text("Attachments",style=MaterialTheme.typography.headlineSmall)
            Text(activity.name)
            Text("PDF, JPG or PNG · 5 MiB per file · 10 files / 20 MiB per trip",style=MaterialTheme.typography.bodySmall)
            if(trip.access.canEditPlan) Button(enabled=canWrite,onClick={ error=null; picker() }) { Text("Add file") }
            if(state.busy || opening) LinearProgressIndicator(Modifier.fillMaxWidth())
            (error ?: state.error)?.let { Text(it,color=MaterialTheme.colorScheme.error) }
            if(state.needsReview) Text("Refresh and check files before trying another change.")
            if(state.loaded && state.items.isEmpty()) Text("No attachments yet.")
            for(item in state.items) Row(Modifier.fillMaxWidth()) {
                Column(Modifier.weight(1f)) { Text(item.filename); Text("${(item.byteSize+1023)/1024} KiB",style=MaterialTheme.typography.labelSmall) }
                TextButton(enabled=!busy,onClick={ opening=true; error=null; scope.launch {
                    try { opener(api.downloadAttachment(trip.id,activity.id,item)) }
                    catch(_:Exception) { error="Could not open file. Check your connection and that a compatible viewer is installed." }
                    finally { opening=false }
                } }) { Text("Open") }
                if(trip.access.canEditPlan) TextButton(enabled=canWrite,onClick={ deleting=item }) { Text("Delete") }
            }
            TextButton(enabled=!busy,onClick={ error=null; scope.launch { store.load() } }) { Text("Refresh") }
            TextButton(enabled=!busy,onClick=onDismiss) { Text("Done") }
        }
    }
    deleting?.let { item -> AlertDialog(onDismissRequest={ if(!busy) deleting=null },title={ Text("Delete attachment?") },text={ Text(state.error ?: item.filename) },
        confirmButton={ TextButton(enabled=canWrite,onClick={ scope.launch { if(store.delete(item)) deleting=null } }) { Text("Delete") } },
        dismissButton={ TextButton(enabled=!busy,onClick={ deleting=null }) { Text("Cancel") } }) }
}
