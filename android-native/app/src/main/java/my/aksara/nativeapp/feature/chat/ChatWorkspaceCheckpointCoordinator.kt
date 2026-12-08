package my.aksara.nativeapp.feature.chat

import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import my.aksara.nativeapp.core.storage.SessionStore
import my.aksara.nativeapp.core.storage.WorkspaceCheckpoint

/** Serializes debounced writes and explicit erase against the same encrypted store. */
internal class ChatWorkspaceCheckpointCoordinator(
    private val store: SessionStore,
    private val scope: CoroutineScope,
    private val onFailure: () -> Unit
) {
    private val workspaceCheckpointMutex=Mutex()
    private var workspaceCheckpointJob:Job?=null
    private var workspaceCheckpointReadable=true
    fun checkpointWorkspace(current: ChatState, draft:String,index:Int,offset:Int,follow:Boolean,flush:Boolean=false) {
        if(!workspaceCheckpointReadable)return
        val justSent=current.busy && current.messages.lastOrNull{it.role=="user"}?.text?.substringBefore("\n\n[Lampiran: ")==draft
        val checkpoint=my.aksara.nativeapp.core.storage.WorkspaceCheckpoint.capture(current.messages,if(justSent)"" else draft,index,offset,follow)
        workspaceCheckpointJob?.cancel()
        workspaceCheckpointJob=scope.launch {
            try {
                if(!flush)delay(220)
                workspaceCheckpointMutex.withLock { withContext(NonCancellable){store.writeWorkspaceCheckpoint(checkpoint)} }
            } catch(e:CancellationException){throw e}
            catch(_:Exception){workspaceCheckpointReadable=false;onFailure()}
        }
    }

    suspend fun restore(): WorkspaceCheckpoint? = try { store.readWorkspaceCheckpoint() }
        catch(e:CancellationException){throw e}
        catch(_:Exception){workspaceCheckpointReadable=false;null}

    suspend fun erase() {
        workspaceCheckpointJob?.cancelAndJoin()
        workspaceCheckpointMutex.withLock { store.clearWorkspaceCheckpoint() }
    }
}
