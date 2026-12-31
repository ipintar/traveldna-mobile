package com.traveldna.app.expense
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.traveldna.app.trip.*
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ExpensesSheet(api: TripsApi, trip: Trip, liveRevision: Long, onDismiss: () -> Unit, onUnavailable: () -> Unit) {
    val store = remember(api,trip.id,trip.access) { ExpensesState(api,trip.id,trip.access) }
    val state by store.state.collectAsState()
    val scope = rememberCoroutineScope()
    val canWrite = trip.access.canEditPlan && state.loaded && !state.busy && !state.needsReview
    var form by rememberSaveable(trip.id,trip.access) { mutableStateOf(false) }
    var editing by rememberSaveable(trip.id,trip.access) { mutableStateOf<String?>(null) }
    var name by rememberSaveable(trip.id,trip.access) { mutableStateOf("") }
    var amount by rememberSaveable(trip.id,trip.access) { mutableStateOf("") }
    var currencyAtOpen by rememberSaveable(trip.id,trip.access) { mutableStateOf("") }
    var categoryName by rememberSaveable(trip.id,trip.access) { mutableStateOf("OTHER") }
    var deleting by remember { mutableStateOf<Expense?>(null) }
    var currencyDialog by remember { mutableStateOf(false) }
    var currency by remember { mutableStateOf("") }
    var breakdown by remember { mutableStateOf(false) }
    LaunchedEffect(store) { store.load() }
    LaunchedEffect(state.unavailable) { if(state.unavailable) onUnavailable() }
    var applied by remember(store) { mutableStateOf(liveRevision) }
    LaunchedEffect(store,liveRevision,state.busy) {
        if(!state.busy && liveRevision>applied) { applied=liveRevision; scope.launch(start=CoroutineStart.UNDISPATCHED) { store.refreshLive() } }
    }
    val busy by rememberUpdatedState(state.busy)
    val sheet=rememberBottomSheetState(initialValue=SheetValue.Hidden,enabledValues=setOf(SheetValue.Hidden,SheetValue.Expanded),
        confirmValueChange={ it!=SheetValue.Hidden || !busy })
    ModalBottomSheet(onDismissRequest={ if(!state.busy) onDismiss() },sheetState=sheet,sheetGesturesEnabled=!state.busy) {
        Column(Modifier.fillMaxWidth().fillMaxHeight(0.9f).padding(horizontal=24.dp).padding(bottom=16.dp),verticalArrangement=Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment=Alignment.CenterVertically) {
                Text("Expenses",Modifier.weight(1f),style=MaterialTheme.typography.headlineSmall)
                TextButton(enabled=!state.busy,onClick={ scope.launch { store.load(state.page) } }) { Text("Refresh") }
            }
            state.summary?.let { summary ->
                Text("${summary.total} ${summary.currency}",style=MaterialTheme.typography.headlineMedium)
                Row {
                    TextButton(onClick={ breakdown=!breakdown }) { Text("By category") }
                    if(trip.access.canEditPlan) TextButton(enabled=canWrite && summary.totalElements==0L,
                        onClick={ currency=summary.currency; currencyDialog=true }) { Text("Currency: ${summary.currency}") }
                }
                if(breakdown) Column { for(total in summary.categories) Text("${total.category.label}: ${total.amount} ${summary.currency}",style=MaterialTheme.typography.bodySmall) }
            }
            if(trip.access.canEditPlan) Button(enabled=canWrite,onClick={ currencyAtOpen=state.summary?.currency.orEmpty(); editing=null; name=""; amount=""; categoryName="OTHER"; form=true }) { Text("+ Add expense") }
            else Text("Read only",style=MaterialTheme.typography.labelSmall)
            if(state.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            if(currencyAtOpen!=state.summary?.currency) Text("Currency changed. Close and reopen this form before saving.",color=MaterialTheme.colorScheme.error)
            state.error?.let { Text(it,color=MaterialTheme.colorScheme.error) }
            if(state.needsReview) Text("Refresh and check before making another change.")
            if(state.loaded && state.items.isEmpty()) Text("No expenses yet.")
            LazyColumn(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(8.dp)) {
                // Keep the count overload for Android Studio Live Edit compatibility.
                items(state.items.size,key={ state.items[it].id }) { index ->
                    val item=state.items[index]
                    Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) { Text(item.name); Text(item.category.label,style=MaterialTheme.typography.labelSmall) }
                        Text("${item.amount} ${state.summary?.currency.orEmpty()}")
                        if(trip.access.canEditPlan) Box {
                            var menu by remember(item.id) { mutableStateOf(false) }
                            IconButton(enabled=canWrite,onClick={ menu=true }) { Text("⋮") }
                            DropdownMenu(expanded=menu,onDismissRequest={ menu=false }) {
                                DropdownMenuItem(text={ Text("Edit") },onClick={ menu=false; currencyAtOpen=state.summary?.currency.orEmpty(); editing=item.id; name=item.name; amount=item.amount; categoryName=item.category.name; form=true })
                                DropdownMenuItem(text={ Text("Delete") },onClick={ menu=false; deleting=item })
                            }
                        }
                    }
                }
            }
            if(state.page>0 || state.hasNext) Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween) {
                TextButton(enabled=!state.busy && state.page>0,onClick={ scope.launch { store.load(state.page-1) } }) { Text("Previous") }
                TextButton(enabled=!state.busy && state.hasNext,onClick={ scope.launch { store.load(state.page+1) } }) { Text("Next") }
            }
            TextButton(enabled=!state.busy,onClick=onDismiss,modifier=Modifier.fillMaxWidth()) { Text("Done") }
        }
    }
    if(form && trip.access.canEditPlan) AlertDialog(onDismissRequest={ if(!state.busy) form=false },title={ Text(if(editing==null) "Add expense" else "Edit expense") },
        text={ Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(name,{ name=it },label={ Text("Name") },singleLine=true,enabled=!state.busy)
            OutlinedTextField(amount,{ amount=it },label={ Text("Amount ($currencyAtOpen)") },singleLine=true,enabled=!state.busy)
            var menu by remember { mutableStateOf(false) }
            Box { TextButton(onClick={ menu=true }) { Text("Category: ${ExpenseCategory.valueOf(categoryName).label}") }
                DropdownMenu(expanded=menu,onDismissRequest={ menu=false }) { for(category in ExpenseCategory.entries) DropdownMenuItem(
                    text={ Text(category.label) },onClick={ categoryName=category.name; menu=false }) }
            }
            if(currencyAtOpen!=state.summary?.currency) Text("Currency changed. Close and reopen this form before saving.",color=MaterialTheme.colorScheme.error)
            state.error?.let { Text(it,color=MaterialTheme.colorScheme.error) }
            if(state.needsReview) TextButton(enabled=!state.busy,onClick={ scope.launch { store.load(state.page) } }) { Text("Refresh before retrying") }
        } },
        confirmButton={ TextButton(enabled=canWrite && currencyAtOpen==state.summary?.currency && validExpenseName(name) && expenseAmount(amount,state.summary?.fractionDigits ?: 2)!=null,
            onClick={ scope.launch { if(store.save(editing,name,amount,ExpenseCategory.valueOf(categoryName))) form=false } }) { Text("Save") } },
        dismissButton={ TextButton(enabled=!state.busy,onClick={ form=false }) { Text("Cancel") } })
    deleting?.let { item -> AlertDialog(onDismissRequest={ if(!state.busy) deleting=null },title={ Text("Delete expense?") },text={ Text(state.error ?: item.name) },
        confirmButton={ TextButton(enabled=canWrite,onClick={ scope.launch { if(store.delete(item)) deleting=null } }) { Text("Delete") } },
        dismissButton={ TextButton(enabled=!state.busy,onClick={ deleting=null }) { Text("Cancel") } }) }
    if(currencyDialog && trip.access.canEditPlan) AlertDialog(onDismissRequest={ if(!state.busy) currencyDialog=false },title={ Text("Trip currency") },text={ Column {
        Text("Enter an ISO code such as EUR, USD or JPY. Change it only while the expense list is empty; amounts are not converted.")
        OutlinedTextField(currency,{ currency=it.uppercase().take(3) },singleLine=true,enabled=!state.busy)
        state.error?.let { Text(it,color=MaterialTheme.colorScheme.error) }
        if(state.needsReview) TextButton(onClick={ scope.launch { store.load(state.page) } }) { Text("Refresh") }
    } },confirmButton={ TextButton(enabled=canWrite && Regex("[A-Z]{3}").matches(currency),onClick={ scope.launch { if(store.currency(currency)) currencyDialog=false } }) { Text("Save") } },
        dismissButton={ TextButton(enabled=!state.busy,onClick={ currencyDialog=false }) { Text("Cancel") } })
}
