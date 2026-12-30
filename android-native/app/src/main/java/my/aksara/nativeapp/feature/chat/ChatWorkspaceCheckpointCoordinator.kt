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
    /** False after a checkpoint that could not be read: it is kept, so nothing is written over it. */
    private var workspaceCheckpointReadable=true
    private var failureShown=false
    fun checkpointWorkspace(current: ChatState, draft:String,index:Int,offset:Int,follow:Boolean,flush:Boolean=false) {
        if(!workspaceCheckpointReadable)return
        val justSent=current.busy && current.messages.lastOrNull{it.role=="user"}?.text?.substringBefore("\n\n[Lampiran: ")==draft
        val checkpoint=my.aksara.nativeapp.core.storage.WorkspaceCheckpoint.capture(current.messages,if(justSent)"" else draft,index,offset,follow)
        workspaceCheckpointJob?.cancel()
        workspaceCheckpointJob=scope.launch {
            try {
                if(!flush)delay(220)
                workspaceCheckpointMutex.withLock { withContext(NonCancellable){store.writeWorkspaceCheckpoint(checkpoint)} }
                failureShown=false
            } catch(e:CancellationException){throw e}
            catch(_:Exception){
                // The next change writes again; the notice is not repeated for every keystroke meanwhile.
                if(!failureShown){failureShown=true;onFailure()}
            }
        }
    }

    suspend fun restore(): WorkspaceCheckpoint? = try { store.readWorkspaceCheckpoint() }
        catch(e:CancellationException){throw e}
        catch(_:Exception){workspaceCheckpointReadable=false;null}

    suspend fun erase() {
        workspaceCheckpointJob?.cancelAndJoin()
        workspaceCheckpointMutex.withLock { store.clearWorkspaceCheckpoint() }
    }
    suspend fun pauseForRestore() {
        workspaceCheckpointJob?.cancelAndJoin()
        workspaceCheckpointMutex.withLock { /* any noncancellable disk write has settled */ }
    }
}
