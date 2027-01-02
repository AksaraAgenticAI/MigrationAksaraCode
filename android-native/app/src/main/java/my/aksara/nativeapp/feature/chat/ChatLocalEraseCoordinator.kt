package my.aksara.nativeapp.feature.chat

import android.app.Application
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import my.aksara.nativeapp.core.design.appText
import my.aksara.nativeapp.core.storage.*
import my.aksara.nativeapp.core.network.*

/** Explicit local erase transaction. Shares canonical stores, locks and state with chat. */
internal class ChatLocalEraseCoordinator(
    private val app: Application,
    private val mutable: MutableStateFlow<ChatState>,
    private val store: SessionStore,
    private val contextStore: SessionContextStore,
    private val pendingStore: PendingDraftStore,
    private val archiveMutex: Mutex,
    private val contextMutex: Mutex,
    private val pendingMutex: Mutex,
    private val storageReadable: () -> Boolean,
    private val contextReadable: () -> Boolean,
    private val pendingReadable: () -> Boolean,
    private val archiveMutation: () -> Boolean,
    private val setArchiveMutation: (Boolean) -> Unit,
    private val incrementEraseEpoch: () -> Unit,
    private val readContext: () -> SavedConversationContext,
    private val writeContext: (SavedConversationContext) -> Unit,
    private val workspaceCheckpoint: ChatWorkspaceCheckpointCoordinator,
    private val derivedContext: ChatDerivedContextCoordinator,
    private val ambient: AmbientController,
    private val clearAttachment: () -> Unit,
    private val clearAnswerDiagnostics: (ChatState) -> ChatState
) {
    private var savedContext: SavedConversationContext
        get() = readContext()
        set(value) = writeContext(value)

    /** User-confirmed deletion on this device, not a guarantee of remote erasure. */
    suspend fun eraseLocalData():Boolean = withContext(Dispatchers.Main.immediate) {
        if(!mutable.value.loaded || mutable.value.busy || archiveMutation() || !storageReadable() ||
            !contextReadable() || !pendingReadable())return@withContext false
        if(AutonomousMediaService.activeId()!=null){
            mutable.update{it.copy(error=appText("A task is still running. Stop it first, then delete the data.","Tugasan masih berjalan. Hentikan dahulu, kemudian padam data."))}
            return@withContext false
        }
        setArchiveMutation(true)
        incrementEraseEpoch()
        try {
            LocalModelOperationOwner.cancelAndJoin()
            withContext(Dispatchers.IO) { my.aksara.nativeapp.core.network.RetiredChatGptAccount.erase(app) }
            withContext(Dispatchers.IO) { my.aksara.nativeapp.core.mcp.McpIntegrationService.get(app).clearRegistrations() }
            withContext(Dispatchers.IO){
                val notes=java.io.File(app.filesDir,"voice-notes")
                check(!notes.exists()||notes.deleteRecursively()){"Voice Notes deletion failed"}
                LeftoverFiles.erase(app.cacheDir)
                LeftoverFiles.eraseMadeInChat(app.filesDir,app.noBackupFilesDir)
            }
            withContext(Dispatchers.IO){check(my.aksara.nativeapp.feature.core.PersonaProfile.reset(app)){"Persona deletion failed"}}
            withContext(Dispatchers.IO) { my.aksara.nativeapp.core.network.InstallationToken.erase() }
            workspaceCheckpoint.erase()
            derivedContext.awaitPendingClear()
            derivedContext.clearDerivedContext()
            archiveMutex.withLock {
                contextMutex.withLock {
                    pendingMutex.withLock {
                        // The screen forgets first. Whatever fails after this, a later save has no deleted
                        // conversation left to write back, and the person is told that something remains.
                        clearAttachment()
                        mutable.update{clearAnswerDiagnostics(it.copy(messages=emptyList(),archive=emptyList(),sessionStarts=emptyList(),sessionMarks=SessionMarks(),resumedFromHistory=false,summaryStatus="not_requested"))}
                        store.eraseAll()
                        store.clearSessionMarks()
                        ambient.clearLocal()
                        my.aksara.nativeapp.core.design.MarkdownRenderers.forget()
                        savedContext=SavedConversationContext(memoryEnabled=false)
                        mutable.update{it.copy(memoryEnabled=false,memoryNotes="",learning=LearningSnapshot())}
                        contextStore.save(savedContext)
                        mutable.update{it.copy(pendingDrafts=emptyList())}
                        pendingStore.save(emptyList())
                        PersonalProviderVault(app).clear()
                        NativeQualityFeedback(app).clear()
                        NativeThinkingBenchmark(app).clear()
                        NativeEcosystemBridge.reset()
                        savedContext=SavedConversationContext(memoryEnabled=false)
                        clearAttachment()
                        mutable.update { current ->
                            clearAnswerDiagnostics(current.copy(messages=emptyList(),archive=emptyList(),
                                sessionStarts=emptyList(),memoryEnabled=false,memoryNotes="",learning=LearningSnapshot(),
                                pendingDrafts=emptyList(),restoredWorkspace=null,resumedFromHistory=false,
                                summaryStatus="not_requested",error=null))
                        }
                    }
                }
            }
            true
        } catch(e:Exception) {
            mutable.update { it.copy(error="Data was not fully deleted: "+(e.message?:appText("check the storage","periksa storan")).take(120)+
                appText(". Check the archive and try again.",". Semak arkib dan cuba lagi.")) }
            false
        } finally { setArchiveMutation(false) }
    }
}
