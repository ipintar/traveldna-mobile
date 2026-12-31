package com.traveldna.app.attachment
import com.traveldna.app.trip.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

data class AttachmentsUiState(val items:List<Attachment> = emptyList(),val loaded:Boolean=false,val busy:Boolean=false,
    val needsReview:Boolean=false,val unavailable:Boolean=false,val error:String?=null)
class AttachmentsState(private val api:TripsApi,private val tripId:String,private val activityId:String,private val role:TripRole) {
    private val mutableState=MutableStateFlow(AttachmentsUiState())
    val state=mutableState.asStateFlow()
    private val lock=Mutex()
    private suspend fun fetch() {
        val items=api.getAttachments(tripId,activityId)
        require(items.size<=10 && items.distinctBy { it.id }.size==items.size && items.all { it.byteSize in 1..MAX_ATTACHMENT_BYTES.toLong() })
        mutableState.value=state.value.copy(items=items,loaded=true)
    }
    suspend fun load(clearReview:Boolean=true)=lock.withLock {
        mutableState.value=state.value.copy(busy=true,error=null)
        try { fetch(); if(clearReview) mutableState.value=state.value.copy(needsReview=false) }
        catch(cancelled:CancellationException) { throw cancelled }
        catch(_:TripNotFoundException) { mutableState.value=AttachmentsUiState(unavailable=true) }
        catch(_:Exception) { mutableState.value=state.value.copy(error="Could not load attachments. Refresh and check your connection.") }
        finally { mutableState.value=state.value.copy(busy=false) }
    }
    suspend fun upload(file:PickedAttachment):Boolean {
        if(file.bytes.isEmpty() || file.bytes.size>MAX_ATTACHMENT_BYTES) return false
        return write { api.uploadAttachment(tripId,activityId,file) }
    }
    suspend fun delete(item:Attachment)=write { api.deleteAttachment(tripId,activityId,item.id) }
    private suspend fun write(block:suspend ()->Unit):Boolean {
        if(!role.canEditPlan || !state.value.loaded || state.value.needsReview || !lock.tryLock()) return false
        mutableState.value=state.value.copy(busy=true,error=null)
        try { block(); fetch(); return true }
        catch(cancelled:CancellationException) { mutableState.value=state.value.copy(needsReview=true); throw cancelled }
        catch(error:Exception) { mutableState.value=state.value.copy(needsReview=true,error=error.message ?: "Could not confirm file change. Refresh before retrying.") }
        finally { mutableState.value=state.value.copy(busy=false); lock.unlock() }
        return false
    }
}
