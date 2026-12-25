package my.aksara.nativeapp.feature.chat

import my.aksara.nativeapp.core.runCatchingCancellable
import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.update
import my.aksara.nativeapp.BuildConfig
import my.aksara.nativeapp.core.network.*
import my.aksara.nativeapp.core.storage.*
import my.aksara.engine.voice.VoiceContextTurn
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/** The transports are parameters so that a journey through the whole app can be answered by a scripted local server. */
class ChatViewModel internal constructor(app: Application, private val publicInference: PublicInferenceEngine, transport: ChatApi) : AndroidViewModel(app) {
    constructor(app: Application) : this(app, AdaptiveContextSharing.engine(app), ChatApi(BuildConfig.API_ORIGIN).withAdaptiveVault(app))
    internal val ambient=AmbientController(app)
    private val api = transport.withPublicInference(publicInference)
    private val nativeBridge = AksaraNativeSystemBridge(app, api)
    private val mcpApprovals = ChatMcpApprovalCoordinator()
    internal val mcpApproval = mcpApprovals.approval
    internal fun resolveMcpApproval(id: String, approved: Boolean) {
        mcpApprovals.resolve(id,approved)
    }
    private suspend fun awaitMcpApproval(approval: McpChatTools.Approval): Boolean = mcpApprovals.await(approval)
    private val store = SessionStore(app)
    private val contextStore = SessionContextStore(app)
    private val pendingStore = PendingDraftStore(app)
    private val pendingMutex = Mutex()
    private var pendingReadable = true
    private val contextMutex = Mutex()
    private val archiveMutex = Mutex()
    internal fun checkpointWorkspace(draft:String,index:Int,offset:Int,follow:Boolean,flush:Boolean=false) {
        val current=state.value
        if(!current.loaded||!storageReadable||archiveMutation)return
        workspaceCheckpoint.checkpointWorkspace(current,draft,index,offset,follow,flush)
    }
    private var savedContext = SavedConversationContext()
    private var contextReadable = true
    private val thinkingPrefs=app.getSharedPreferences("aksara_native_thinking",android.content.Context.MODE_PRIVATE)
    private val mutable:MutableStateFlow<ChatState> = ChatStateFlow(MutableStateFlow(ChatState(mode=thinkingPrefs.getString("mode","adaptive")?.takeIf{it in setOf("cahaya","adaptive","gelap")} ?: "adaptive")))
    val state = mutable.asStateFlow()
    private var requestJob: Job? = null
    private val sentUndoMutable=MutableStateFlow<SentTurnUndo?>(null)
    internal val sentUndo=sentUndoMutable.asStateFlow()
    internal fun expireSentUndo(offer:SentTurnUndo){
        if(offer.remaining(android.os.SystemClock.elapsedRealtime())==0L&&sentUndoMutable.value==offer)sentUndoMutable.value=null
    }
    internal suspend fun undoSentTurn(offer:SentTurnUndo):String?=withContext(NonCancellable+Dispatchers.Main.immediate){
        if(archiveMutation||!storageReadable||!contextReadable||sentUndoMutable.value!=offer||
            activeRequestId!=offer.requestId||!offer.available(state.value,android.os.SystemClock.elapsedRealtime()))return@withContext null
        if(state.value.messages.any{it.id==offer.assistantId&&it.connectorWriteReceipts.isNotEmpty()})return@withContext null
        val job=requestJob?:return@withContext null
        val prompt=state.value.messages[state.value.messages.lastIndex-1].text
        sentUndoMutable.value=null
        archiveMutation=true
        try{
            job.cancelAndJoin()
            archiveMutation=false
            if(activeRequestId!=null||!keepingMarks { sessionMutations.removeSentTurn(offer.userId,offer.assistantId) }){
                NativeRuntimeBus.publishNotice(WorkspaceNoticeKind.UNDO_UNAVAILABLE)
                return@withContext null
            }
            journeyGeneration++
            NativeRuntimeBus.publishNotice(WorkspaceNoticeKind.MESSAGE_REMOVED)
            prompt
        }finally{archiveMutation=false}
    }
    private var archiveMutation = false
    private var deferredMemoryJob:Job?=null
    private var deferredDreamingSignalOwner:Any?=null
    private var deferredTurnMaintenance:(suspend (()->Boolean)->Unit)?=null
    private var journeyGeneration=0L
    @Volatile private var eraseEpoch = 0L
    private var activeRequestId: String? = null
    private var observedAutonomousId:String?=null
    private var storageReadable = true
    private var activeAttachment: ActiveAttachment? = null
    private val providerRefresh = ChatProviderRefreshCoordinator(viewModelScope, mutable,
        fetchHealth = { probe -> api.post(BackendRoutes.CHAT, JSONObject().put("providerStatus", true).put("probe",probe)) },
        fetchTargetHealth = { id -> api.post(BackendRoutes.CHAT,JSONObject().put("providerStatus",true).put("probe",true).put("probeProvider",id)) },
        direct = PublicProviderStatus(publicInference))
    private val workspaceCheckpoint = ChatWorkspaceCheckpointCoordinator(store, viewModelScope) {
        mutable.update{it.copy(error="Workspace checkpoint could not be saved")}
    }
    private val contextMaintenance = ChatContextMaintenance(app, mutable, { savedContext }, { savedContext = it }, ::persistContext, ::commitOwnerMemory)
    private val persistence = ChatSessionPersistence(store, contextStore, archiveMutex, contextMutex, mutable,
        storageReadable = { storageReadable }, contextReadable = { contextReadable }, savedContext = { savedContext })
    private val derivedContext = ChatDerivedContextCoordinator(
        app, viewModelScope,
        onEmbeddingPrepare = { mutable.update { it.copy(responsePhase = "embedding_prepare") } },
        onClearFailure = { mutable.update { it.copy(error = "The memory index could not be deleted yet. Try turning memory off again.") } }
    )
    private suspend fun clearDerivedContext() = derivedContext.clearDerivedContext()
    private val sessionMutations = ChatSessionMutationCoordinator(
        store, contextStore, archiveMutex, contextMutex, mutable,
        storageReadable = { storageReadable }, contextReadable = { contextReadable },
        archiveMutation = { archiveMutation }, setArchiveMutation = { archiveMutation = it },
        readContext = { savedContext }, writeContext = { savedContext = it },
        derivedContext = derivedContext, clearAttachment = { activeAttachment = null },
        clearAnswerDiagnostics = ::clearAnswerDiagnostics
    )
    private val sessionMarks = ChatSessionMarksCoordinator(store, mutable)
    private val deviceLink = ChatDeviceLinkController(
        app, viewModelScope, nativeBridge,
        canPoll = { !state.value.busy && !archiveMutation },
        memoryEnabled = { savedContext.memoryEnabled },
        contextReadable = { contextReadable },
        linkNotice = ::linkNotice
    )
    private val inferencePayload = ChatInferencePayloadBuilder(app, mutable, deviceLink) { savedContext }
    private val localErase = ChatLocalEraseCoordinator(
        app, mutable, store, contextStore, pendingStore, archiveMutex, contextMutex, pendingMutex,
        storageReadable = { storageReadable }, contextReadable = { contextReadable },
        pendingReadable = { pendingReadable }, archiveMutation = { archiveMutation },
        setArchiveMutation = { archiveMutation = it }, incrementEraseEpoch = { eraseEpoch++ },
        readContext = { savedContext }, writeContext = { savedContext = it },
        deviceLink = deviceLink, workspaceCheckpoint = workspaceCheckpoint, derivedContext = derivedContext,
        ambient = ambient, clearAttachment = { activeAttachment = null },
        clearAnswerDiagnostics = ::clearAnswerDiagnostics
    )
    internal val backup = ChatBackupCoordinator(
        app, mutable, store, contextStore, pendingStore, archiveMutex, contextMutex, pendingMutex,
        storageReadable = { storageReadable }, contextReadable = { contextReadable }, pendingReadable = { pendingReadable },
        archiveMutation = { archiveMutation }, setArchiveMutation = { archiveMutation = it }, incrementEraseEpoch = { eraseEpoch++ },
        readContext = { savedContext }, writeContext = { savedContext = it },
        workspaceCheckpoint = workspaceCheckpoint, sessionMarks = sessionMarks, derivedContext = derivedContext,
        clearAttachment = { activeAttachment = null }, clearAnswerDiagnostics = ::clearAnswerDiagnostics
    )
    private val inferenceTransport = ChatInferenceTransport(mutable, { savedContext }, { savedContext = it }, ::refreshProviders) { english, malay ->
        my.aksara.nativeapp.core.design.backgroundUiLabel(getApplication<Application>(), english, malay)
    }
    private val turnHost = ChatTurnHost(app, api, nativeBridge, mutable, { savedContext }, { savedContext = it },
        { contextReadable }, { storageReadable }, ::persistContext, ::persistArchive, ::commitOwnerMemory, derivedContext, contextMaintenance,
        approve = ::awaitMcpApproval, checkpointConnectorWrite = ::checkpointConnectorWrite, productKnowledge = ::productKnowledge)
    private val onDeviceTurn = ChatOnDeviceTurn(turnHost)
    private val calculatorTurn = ChatCalculatorTurn(turnHost)
    private val planTurn = ChatGptPlanTurn(turnHost)
    private val nativeTurn = ChatNativeTurn(turnHost, ProviderDiagnosticReport(turnHost, providerRefresh))
    private val ownerCommands = ChatOwnerCommands(turnHost)
    private val contextRecall = ChatContextRecall(turnHost)
    private val autonomousTurn = ChatAutonomousTurn(turnHost) { observedAutonomousId = it }
    private val typedActions = ChatTypedActions(turnHost, autonomousTurn)
    init {
        runCatching{ProviderTelemetry.initialize(app)}
        NativeInferenceScheduler.configure { NativeResourceGovernor.parallelism(app) }
        viewModelScope.launch{ReplyListener.watch(app,state)}
        viewModelScope.launch {
            try {
                ChatGptTrialOwner.initialize(app)
                val snapshot = withContext(Dispatchers.IO) { store.loadSnapshot() }
                val archive = withContext(Dispatchers.IO){recoverAutonomousMessages(app,snapshot.messages)}
                var canonicalMigrationPending=false
                try {
                    val stored=withContext(Dispatchers.IO) { contextStore.load() }
                    savedContext=withContext(Dispatchers.Default) { AksaraContinuousLearning.restore(stored) }
                    canonicalMigrationPending=stored.memoryNotes!=savedContext.memoryNotes||stored.learning.factStamps!=savedContext.learning.factStamps
                }
                catch (e: CancellationException) { throw e }
                catch (_: Exception) {
                    contextReadable = false
                    savedContext=SavedConversationContext(memoryEnabled=false)
                    mutable.update { it.copy(error = "Encrypted context settings could not be read. The original file is kept.") }
                }
                // Persist the local migration once using the existing encrypted store.
                // A write failure is not a failed read: keep the recovered memory
                // available and let later persistence retry, without overwriting the archive.
                if(contextReadable&&canonicalMigrationPending){
                    try { persistContext() }
                    catch(e:CancellationException){throw e}
                    catch(_:Exception){mutable.update{it.copy(error="Canonical memory migration could not be persisted. The previous encrypted record is retained.")}}
                }
                // Repair a stale session summary left by an older interrupted deletion.
                if(contextReadable && savedContext.sessionFirstId.isNotBlank() && archive.none { it.id == savedContext.sessionFirstId }) {
                    savedContext=savedContext.withoutRemovedSession(setOf(savedContext.sessionFirstId))
                    try { persistContext() }
                    catch(e:CancellationException){throw e}
                    catch(_:Exception){mutable.update{it.copy(error="The old session summary could not be deleted from storage yet.")}}
                }
                // Retry derived-index erasure after an interrupted opt-out. Do
                // not touch unreadable canonical encrypted memory on startup.
                if(contextReadable && !savedContext.memoryEnabled) {
                    try { clearDerivedContext() }
                    catch(e:CancellationException){throw e}
                    catch(_:Exception){mutable.update{it.copy(error="The memory index could not be deleted yet. Try again.")}}
                }
                sessionMarks.load()
                val drafts=try { withContext(Dispatchers.IO) { pendingStore.load() } } catch(e:CancellationException){throw e} catch(_:Exception) {
                    pendingReadable=false
                    mutable.update{it.copy(error="The encrypted draft could not be read. The original file is kept.")}
                    emptyList()
                }
                val workspace=workspaceCheckpoint.restore()
                val restored=workspace?.let{saved->groupSessions(archive,snapshot.sessionStarts).firstOrNull{it.startId==saved.sessionId}?.messages}.orEmpty()
                val acceptedWorkspace=workspace?.takeIf{it.matches(restored,archive)}
                mutable.update { it.copy(archive = archive, sessionStarts = snapshot.sessionStarts, loaded = true,
                    messages=restored,restoredWorkspace=acceptedWorkspace,
                    memoryEnabled = savedContext.memoryEnabled && contextReadable, memoryNotes = if(contextReadable)savedContext.memoryNotes else "",
                    learning=AksaraContinuousLearning.snapshot(savedContext),
                    pendingDrafts = drafts) }
                if(archive!=snapshot.messages)persistArchive()
                scheduleDeferredMemory()
                if(acceptedWorkspace!=null&&(restored.isNotEmpty()||acceptedWorkspace.draft.isNotBlank())){
                    NativeRuntimeBus.publishNotice(if(restored.lastOrNull()?.incomplete==true)WorkspaceNoticeKind.RESPONSE_RECOVERED else WorkspaceNoticeKind.SESSION_RESTORED)
                }
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) {
                storageReadable = false
                mutable.update { it.copy(error = "Saved sessions could not be read yet. The original file is kept.", loaded = true) }
            }
        }
        deviceLink.observeForeground()
        viewModelScope.launch {
            state.first{it.loaded}
            AutonomousMediaService.updates.collect{snapshot->
                if(snapshot==null||(snapshot.id==observedAutonomousId&&requestJob?.isActive==true)||snapshot.state in setOf("queued","running"))return@collect
                while(archiveMutation)delay(50)
                if(!storageReadable)return@collect
                val before=state.value
                val recovered=withContext(Dispatchers.IO){recoverAutonomousMessages(app,before.archive)}
                if(recovered!=before.archive){
                    val replacements=recovered.associateBy{it.id}
                    mutable.update{v->v.copy(archive=v.archive.map{replacements[it.id]?:it},messages=v.messages.map{m->replacements[m.id]?.takeIf{m.incomplete||m.text.isBlank()}?:m})}
                    try{persistArchive()}catch(e:CancellationException){throw e}catch(_:Exception){mutable.update{it.copy(error="The Autonomous result is ready but the session was not saved yet.")}}
                }
            }
        }
        viewModelScope.launch {
            state.first{it.loaded}
            AutonomousMediaService.openRequests.collect{id->
                if(id==null)return@collect
                state.first{!it.busy}
                val selected=groupSessions(state.value.archive,state.value.sessionStarts).firstOrNull{session->session.messages.any{it.id==id}}
                if(selected!=null)restoreSession(selected.startId)
                AutonomousMediaService.consumeOpen(id)
            }
        }
        refreshProviders()
        viewModelScope.launch {
            // First run and every new network: read due catalogues and prove providers that have no answer yet.
            // Each result is shown as it arrives.
            merge(flowOf(Unit),DeviceNetwork.changes(app).onEach{withContext(Dispatchers.IO){SharedHttp.networkChanged()};publicInference.networkChanged()}).collectLatest{
                providerRefresh.publishDirect()
                publicInference.prepare{providerRefresh.publishDirect()}
                providerRefresh.publishDirect()
            }
        }
    }
    fun setMode(mode: String) { if(!archiveMutation&&!state.value.busy&&mode in listOf("cahaya","adaptive","gelap")) { thinkingPrefs.edit().putString("mode",mode).apply(); mutable.update { it.copy(mode = mode) } } }
    private suspend fun persistContext() = persistence.persistContext()
    private suspend fun commitOwnerMemory(before:SavedConversationContext,next:SavedConversationContext) =
        persistence.commitOwnerMemory(before,next){savedContext=it}
    private suspend fun persistArchive() = persistence.persistArchive()
    fun acceptVoiceTurns(turns: List<VoiceContextTurn>) {
        // Gemini callbacks arrive off the main thread. Never store raw audio or
        // unfinished fragments; completed transcript turns are ordinary session history.
        val epoch=eraseEpoch
        val session=state.value.sessionStarts.lastOrNull()
        viewModelScope.launch(Dispatchers.Main.immediate) {
            val messages = turns.filter { it.role in setOf("user", "assistant") && it.content.isNotBlank() }
                .map { Message(UUID.randomUUID().toString(), it.role, it.content,
                    provider = if (it.role == "assistant") "gemini" else null) }
            if (messages.isEmpty()) return@launch
            state.first { it.loaded }
            while(archiveMutation)delay(25)
            if(epoch!=eraseEpoch||session!=state.value.sessionStarts.lastOrNull()||!storageReadable)return@launch
            NativeEcosystemBridge.voiceCompleted(messages.size)
            mutable.update { it.copy(messages = it.messages + messages,
                sessionStarts = if (it.messages.isEmpty()) (it.sessionStarts + messages.first().id).distinct() else it.sessionStarts,
                resumedFromHistory = false) }
            derivedContext.invalidateFingerprint()
            try { withContext(NonCancellable) { persistArchive() } }
            catch (e: CancellationException) { throw e }
            catch (_: Exception) { mutable.update { it.copy(error = "The voice transcript was not saved yet. The text stays on screen.") };return@launch }
            // Natural owner statements only; never assistant output or raw recording.
            if(epoch==eraseEpoch&&!archiveMutation&&contextReadable&&savedContext.memoryEnabled&&!state.value.busy){
                val old=savedContext
                val captured=messages.filter{it.role=="user"&&!it.incomplete&&!NativeSemanticRetrieval.blocksMemory(it.text)&&!it.text.trimStart().startsWith("/")}
                    .fold(old){context,message->
                        val learned=AksaraMemoryProfile.learn(context.memoryNotes,message.text)
                        if(learned==context.memoryNotes)context
                        else AksaraContinuousLearning.stampFactChanges(context,learned,message.at,message.id)
                    }
                if(captured.memoryNotes!=old.memoryNotes){
                    val next=AksaraContinuousLearning.sync(captured,"owner")
                    try{commitOwnerMemory(old,next);derivedContext.ownerMemoryChanged(old.memoryNotes,next.memoryNotes)}
                    catch(e:CancellationException){throw e}
                    catch(_:Exception){mutable.update{it.copy(error="Voice memory could not be saved.")}}
                }
                val voiceQuestion = messages.lastOrNull { it.role == "user" }?.text.orEmpty()
                if (voiceQuestion.isNotBlank()) {
                    val selected = ContextPolicy.selectMemory(savedContext.memoryNotes, voiceQuestion,
                        savedContext.learning, enabled = savedContext.memoryEnabled)
                    contextMaintenance.recordUsage(selected)
                }
                val voicePair = messages.zipWithNext().lastOrNull { (first, second) ->
                    first.role == "user" && second.role == "assistant" &&
                        first.text.isNotBlank() && second.text.isNotBlank()
                }
                if (voicePair != null) {
                    contextMaintenance.reviewLocal(
                        voicePair.first.text, voicePair.second.text,
                        state.value.messages.dropLast(2), voicePair.first, voicePair.second
                    )
                }
            }
        }
    }
    fun setMemory(enabled: Boolean, notes: String) = setMemoryInternal(enabled,notes)
    internal fun clearMemory() = setMemoryInternal(false,"")
    private fun setMemoryInternal(enabled:Boolean,notes:String) {
        if (!state.value.loaded || !contextReadable || state.value.busy || archiveMutation) {
            mutable.update { it.copy(error = "Memory settings could not be saved yet. The original file is kept.") }
            return
        }
        if(enabled&&!AksaraContinuousLearning.canRepresentNotes(notes)){
            mutable.update{it.copy(error="The skill record cannot be stored without losing information.")}
            return
        }
        if(!enabled){
            ambient.clearLocal()
            deviceLink.stopShared()
            NativeThinkingBenchmark(getApplication<Application>()).clear()
            NativeRuntimeBus.clearSkillMetrics()
            derivedContext.scheduleClear()
        }
        val beforeMemoryEdit = savedContext
        val beforeSummaryStatus = state.value.summaryStatus
        savedContext = savedContext.copy(memoryEnabled = enabled, memoryNotes = notes,
            adaptiveDrafts=if(!enabled&&notes.isBlank())emptyList() else savedContext.adaptiveDrafts,
            lastReflection=if(!enabled&&notes.isBlank())"" else savedContext.lastReflection,
            learning=if(!enabled&&notes.isBlank())LearningLedger() else if(!enabled||notes!=savedContext.memoryNotes)
                savedContext.learning.copy(pendingMemorySources=emptyList(),pendingDreamingAnswers=emptyList(),
                    forgottenDreamingKnowledge=(savedContext.learning.forgottenDreamingKnowledge+
                        DreamingKnowledge.deletedKeys(beforeMemoryEdit.memoryNotes,notes)).distinct()) else savedContext.learning,
            skillLedgerRevision=if(!enabled&&notes!=savedContext.memoryNotes)0 else savedContext.skillLedgerRevision)
        if (enabled) {
            val stamped = AksaraContinuousLearning.stampFactChanges(beforeMemoryEdit, savedContext.memoryNotes)
            savedContext = savedContext.copy(summary = stamped.summary,
                summarizedThrough = stamped.summarizedThrough, thoughtLedger = stamped.thoughtLedger,
                adaptiveDrafts = stamped.adaptiveDrafts, lastReflection = stamped.lastReflection,
                learning = savedContext.learning.copy(factStamps = stamped.learning.factStamps))
        } else if (notes.isBlank()) {
            val stamped = AksaraContinuousLearning.stampFactChanges(beforeMemoryEdit, "")
            savedContext = savedContext.copy(summary = stamped.summary,
                summarizedThrough = stamped.summarizedThrough, thoughtLedger = stamped.thoughtLedger,
                learning = LearningLedger(factStamps = stamped.learning.factStamps.map { it.copy(forgotten = true,previous=emptyList(),sourceMessageId="") }))
        }
        savedContext=AksaraContinuousLearning.sync(savedContext)
        val pendingMemoryEdit = savedContext
        mutable.update { it.copy(memoryEnabled = enabled, memoryNotes = savedContext.memoryNotes,
            learning=AksaraContinuousLearning.snapshot(savedContext),
            summaryStatus=if(beforeMemoryEdit.summary.isNotBlank()&&savedContext.summary.isBlank())"not_requested" else it.summaryStatus) }
        viewModelScope.launch {
            try {
                persistContext()
                if (beforeMemoryEdit.memoryNotes != pendingMemoryEdit.memoryNotes) derivedContext.ownerMemoryChanged(beforeMemoryEdit.memoryNotes,pendingMemoryEdit.memoryNotes)
            }
            catch (e: CancellationException) { throw e }
            catch (_: Exception) {
                // An AtomicFile failure leaves the old encrypted record on disk.
                // Restore the matching in-memory edit so inference cannot consume
                // memory settings which would disappear after process restart.
                if (savedContext == pendingMemoryEdit) {
                    savedContext = beforeMemoryEdit
                    mutable.update { it.copy(memoryEnabled = beforeMemoryEdit.memoryEnabled,
                        memoryNotes = beforeMemoryEdit.memoryNotes,
                        learning = AksaraContinuousLearning.snapshot(beforeMemoryEdit),
                        summaryStatus = beforeSummaryStatus,
                        error = "Memory notes could not be saved. Try again.") }
                }
            }
        }
    }
    private fun clearAnswerDiagnostics(value: ChatState) = value.copy(
        dreamingExecutionStatus=null,executionToolNames=emptyMap(),
        lastProvider = "", lastModel = "", lastResearchStatus = "",
        lastToolsUsed = emptyList(), lastEvidenceLevel = "not_checked",
        lastReviewApplied = null, lastRequestMs=null,lastFirstTokenMs=null,lastRetrievalMs=null,lastSemanticMatches=0,lastGraphMatches=0,lastDocumentRetrievalMs=null,lastDocumentChunks=0,lastDocumentSelectedChunks=0,nativeTrace=null
    )
    fun dismissError() { mutable.update { it.copy(error = null) } }
    /** For Search Chats: conversations with the same meaning, from the recall index on this device. */
    suspend fun searchMeaning(query:String):List<String> {
        if(!state.value.memoryEnabled)return emptyList()
        return try{derivedContext.searchMeaning(query)}
        catch(e:kotlinx.coroutines.CancellationException){throw e}
        catch(_:Exception){emptyList()}
        catch(_:LinkageError){emptyList()}
    }
    fun restoreSession(startId: String) {
        if (state.value.busy||archiveMutation) return
        journeyGeneration++
        activeAttachment=null
        val selected = groupSessions(state.value.archive, state.value.sessionStarts)
            .firstOrNull { it.startId == startId } ?: return
        ambient.state.value?.let{ambient.hide(it.epoch)}
        mutable.update { clearAnswerDiagnostics(it.copy(messages = selected.messages, error = null, resumedFromHistory = true)) }
    }
    fun clearScreen():Boolean {
        if (!state.value.loaded || state.value.busy || archiveMutation) return false
        ambient.state.value?.let{ambient.hide(it.epoch)}
        activeAttachment=null
        journeyGeneration++
        savedContext = savedContext.copy(sessionFirstId = "", summary = "", summarizedThrough = 0, thoughtLedger = emptyList())
        mutable.update { clearAnswerDiagnostics(it.copy(messages = emptyList(),
            summaryStatus = "not_requested", resumedFromHistory = false,error=null)) }
        viewModelScope.launch { my.aksara.nativeapp.core.concurrency.runCatchingCancellable { persistContext() } }
        return true
    }
    fun refreshProviders(probe:Boolean=false): Job = providerRefresh.refreshProviders(probe)
    fun selectQuote(question:String):Boolean {
        if(!state.value.loaded||state.value.busy||archiveMutation||!storageReadable)return false
        val original=state.value.messages.map{it.id}
        val generation=++journeyGeneration
        val epoch=eraseEpoch
        viewModelScope.launch {
            val rows = try { withContext(Dispatchers.IO) { loadLocalJourneys(getApplication<Application>()) } }
            catch(e:CancellationException){throw e}
            catch(_:Exception){mutable.update{it.copy(error="Words of Wisdom could not be read.")};return@launch}
            val quote=rows.firstOrNull{it.group=="philosophy"&&it.question==question}?:return@launch
            if(state.value.busy||archiveMutation||epoch!=eraseEpoch||generation!=journeyGeneration||state.value.messages.map{it.id}!=original)return@launch
            val prior=state.value.messages
            val message=Message(UUID.randomUUID().toString(),"assistant",quote.answer,provider="aksara_local",model="local-philosophy-quote")
            mutable.update{it.copy(messages=prior+message,sessionStarts=if(prior.isEmpty())(it.sessionStarts+message.id).distinct() else it.sessionStarts,resumedFromHistory=false)}
            try{persistArchive()}catch(e:CancellationException){throw e}catch(_:Exception){mutable.update{it.copy(error="The quote was not saved yet.")}}
        }
        return true
    }
    /** The Brain and the sections relevant to this turn, chosen the same way for every inference route. */
    private suspend fun productKnowledge(question:String,previous:List<Message>):Pair<AksaraBrain,List<String>> {
        val app=getApplication<Application>()
        val brain=withContext(Dispatchers.IO){AksaraBrain.load(app)}
        val semantic=if(!NativeResourceGovernor.allowEmbeddingWork(app))emptyList() else runCatchingCancellable{derivedContext.readyEngine()?.selectBrainSections(app,question)}.getOrNull().orEmpty()
        return brain to withContext(Dispatchers.Default){brain.select(question,previous.lastOrNull{it.role=="user"}?.text.orEmpty(),semantic)}
    }
    fun showTaskQueueStatus(displayQuestion:String):Boolean = send("/agent queue status",displayQuestion=displayQuestion)

    fun send(rawQuestion: String, documentText: String = "", documentName: String = "", media: JSONArray? = null,
             uploadedFiles: JSONArray? = null, attachmentNames: List<String> = emptyList(), ambientContext:String = "", forceLocal:Boolean = false, attachmentSharing:Boolean = false, displayQuestion:String?=null, replayMode:String?=null): Boolean {
        val app=getApplication<Application>()
        val question=rawQuestion
        if(question.isBlank()||archiveMutation||!state.value.loaded)return false
        val input=TurnInput(documentText,documentName,media,uploadedFiles,attachmentNames,attachmentSharing)
        val nativeDeterministic=NativeExecutionIntent.matches(question)
        // Experience only selects persona; never silently switch a private local request to cloud.
        val localOnly=LocalChatRoute.requiresLocal(forceLocal,LocalChatRoute.requested(question),LocalModelUiCatalog.selectedForChat(app))
        fun refuse(message:String):Boolean{mutable.update{it.copy(error=message)};return false}
        TurnAdmission.rejection(TurnAdmission.Facts(
            hasAttachment=input.hasAttachment,hasUploads=input.hasUploads,nativeDeterministic=nativeDeterministic,localOnly=localOnly,
            localQuestionBlank=localOnly&&LocalChatRoute.question(question).isBlank()))?.let{return refuse(it)}
        if(!localOnly&&!input.hasAttachment&&AutonomousTaskQueue.isControl(question)&&AutonomousMediaService.activeId()!=null)
            return controlRunningTask(question.trim())
        if (state.value.busy || deviceLink.commandActive) return false
        deferredMemoryJob?.cancel()
        deferredMemoryJob=null
        deferredTurnMaintenance=null
        if(!localOnly && handleLinkCommand(question))return true
        val publicPrefix=Regex("^/umum(?:\\s+|$)",RegexOption.IGNORE_CASE).find(question.trim())
        val publicOnly=publicPrefix!=null
        val publicQuestion=if(publicPrefix!=null)question.trim().substring(publicPrefix.range.last+1).trim()else question
        if(publicOnly&&(publicQuestion.isBlank()||input.hasAttachment))return refuse("/umum accepts one text question without attachments.")
        val previous=state.value.messages
        val attachment=when(val decision=ChatTurnAttachments.decide(question,input,previous,activeAttachment,
            mayReuse=!localOnly&&!nativeDeterministic&&!publicOnly,nowMs=System.currentTimeMillis())){
            is ChatTurnAttachments.Decision.Use->decision.attachment
            is ChatTurnAttachments.Decision.Reject->{
                if(decision.forget)activeAttachment=null
                return refuse(decision.message)
            }
        }
        val mode=replayMode?.takeIf{it in setOf("cahaya","adaptive","gelap")}?:state.value.mode
        val privateModel=if(nativeDeterministic)NativeExecutionIntent.MODEL else if(localOnly)LocalChatRoute.MODEL else null
        val user=Message(UUID.randomUUID().toString(),"user",(displayQuestion?.takeIf{it.isNotBlank()}?:question)+ChatTurnAttachments.note(input),
            provider=privateModel?.let{"aksara_local"},model=privateModel,routingMode=mode)
        val assistant=Message(UUID.randomUUID().toString(),"assistant","",incomplete=true,
            provider=privateModel?.let{"aksara_local"},model=privateModel)
        val command=question.trimStart().startsWith("/")
        val autonomous=AutonomousCore.isRequest(question)||AutonomousCore.isLegacy(question)
        val acceptedAmbient=if(!localOnly&&!publicOnly&&attachment==null&&!command&&!NativeSemanticRetrieval.isPrivate(question))ambientContext.take(1200).trim()else ""
        ambient.rememberReply(user.id,acceptedAmbient)
        ambient.state.value?.let{ambient.consume(it.epoch)}
        val requestId=UUID.randomUUID().toString()
        activeRequestId=requestId
        val turn=ChatTurn(requestId,mode,question,publicOnly,publicQuestion,localOnly,ChatWebSearchPreference.enabled(),ChatGptTrialOwner.routeSelected,
            input,attachment,previous,user,assistant,AksaraMonotonicClock.nowMillis()){activeRequestId==requestId}
        if(input.hasAttachment)activeAttachment=attachment?.copy(retryUserId=user.id)
        mutable.update { clearAnswerDiagnostics(it.copy(messages = previous + user + assistant,
            sessionStarts = if (previous.isEmpty()) (it.sessionStarts + user.id).distinct() else it.sessionStarts,
            resumedFromHistory = false, busy = true, responsePhase = "saving", operationStartedElapsedMs=turn.acceptedAtMs, executionTools=emptyMap(),
            error = null)) }
        sentUndoMutable.value=if(!nativeDeterministic&&!localOnly&&!publicOnly&&attachment==null&&!command&&!autonomous)
            SentTurnUndo(requestId,user.id,assistant.id,android.os.SystemClock.elapsedRealtime()+6_000L) else null
        val background=!autonomous
        if(background)ChatForegroundService.start(app,requestId)
        requestJob = viewModelScope.launch(start = CoroutineStart.UNDISPATCHED) {
            // Every delta remains recoverable; only UI publishes are batched to frames.
            val stream=ChatTurnStream(ChatStreamCoordinator(mutable, assistant.id,
                streamInterval = { NativeResourceGovernor.streamInterval(app) },
                isCurrentRequest = { turn.isCurrent },
                saveCheckpoint = { current -> archiveMutex.withLock { check(storageReadable); store.saveStreamingCheckpoint(current) } }),this)
            val memory=TurnMemory()
            try {
                savePrompt()
                if(turn.isCurrent)mutable.update{it.copy(responsePhase="context")}
                if(nativeDeterministic)answerNatively(turn) else answerTurn(turn,stream,memory,acceptedAmbient)
            } catch (e: CancellationException) {
                turnCancelled(turn,timedOut=e is TimeoutCancellationException)
            } catch (e: Exception) {
                turnFailed(turn,e)
            } finally {
                finalizeChatRequest(turn,background,stream,memory)
            }
        }
        return true
    }

    /** Controls for a task that is already running are accepted while the chat is busy. */
    private fun controlRunningTask(command:String):Boolean {
        val app=getApplication<Application>()
        if(command.equals("/agent stop",true)){
            val stopped=AutonomousMediaService.stop(app)
            mutable.update{it.copy(error=if(stopped)my.aksara.nativeapp.core.design.backgroundUiLabel(app,"Stop sent to the runtime.","Arahan berhenti dihantar kepada runtime.") else my.aksara.nativeapp.core.design.backgroundUiLabel(app,"No active task.","Tiada tugasan aktif."))}
            return stopped
        }
        viewModelScope.launch{
            val notice=try{withContext(Dispatchers.IO){when{
                command.startsWith("/agent queue add:",true)->AutonomousMediaService.appendQueue(app,command.substringAfter(":")).toString()+my.aksara.nativeapp.core.design.backgroundUiLabel(app," tasks added to the queue."," tugasan ditambah ke queue.")
                command.equals("/agent pause",true)->if(AutonomousMediaService.pauseQueue(true))my.aksara.nativeapp.core.design.backgroundUiLabel(app,"The queue pauses after the current task.","Queue dijeda selepas tugasan aktif.") else my.aksara.nativeapp.core.design.backgroundUiLabel(app,"No active queue.","Tiada queue aktif.")
                command.equals("/agent continue",true)->if(AutonomousMediaService.pauseQueue(false))my.aksara.nativeapp.core.design.backgroundUiLabel(app,"The queue continues.","Queue disambung.") else my.aksara.nativeapp.core.design.backgroundUiLabel(app,"No active queue.","Tiada queue aktif.")
                else->AutonomousTaskQueue.status(app).take(350)
            }}}catch(e:CancellationException){throw e}catch(e:Exception){e.message?.take(200)?:"Queue instruction failed."}
            mutable.update{it.copy(error=notice)}
        }
        return true
    }

    /** Persist the prompt before any summarization or inference: cancellation, process death or an upstream failure
     * must not erase this turn. */
    private suspend fun savePrompt() {
        if (!storageReadable) throw java.io.IOException("The original session could not be read. The message stays on screen; the request was not sent.")
        try { withContext(NonCancellable) { persistArchive() } }
        catch (e: CancellationException) { throw e }
        catch (e: Exception) { throw java.io.IOException("The first save failed. The message stays on screen; the request was not sent.", e) }
    }

    private suspend fun answerNatively(turn:ChatTurn) {
        val result=autonomousTurn.run(turn,api,turn.question,eligible=false,mayAsk=false)
        currentCoroutineContext().ensureActive()
        if(turn.isCurrent)mutable.update{it.answeredByRunner(turn.assistant.id,result,NativeExecutionIntent.MODEL)}
    }

    /** What one turn leaves for memory: the source text to learn from and a proposal the answer may already carry. */
    private class TurnMemory { var source:String?=null;var proposal:String?=null }

    /**
     * Answers one saved prompt. The order matters: what the device can answer or must keep comes first, then the
     * owner's selected route, then explicit commands and native tools, and only then provider inference.
     */
    private suspend fun answerTurn(turn:ChatTurn,stream:ChatTurnStream,memory:TurnMemory,ambientReply:String) {
        val app=getApplication<Application>()
        val question=turn.question
        val attachment=turn.attachment
        fun finishLocally(text:String,model:String,succeeded:Boolean=true)=
            mutable.update{it.answeredLocally(turn.assistant.id,text,model,succeeded)}
        val offline=app.getSystemService(android.net.ConnectivityManager::class.java)?.let{cm->
            cm.getNetworkCapabilities(cm.activeNetwork)?.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_VALIDATED)!=true}?:true
        // Ordinary online chat uses the model's typed proposal on both transports. Keep isolated,
        // attachment, recovery and scoped repository exchanges on their existing consent paths.
        val semanticChat=!offline&&!turn.planSelected&&!turn.localOnly&&turn.nativeEligible&&!question.trimStart().startsWith("/")&&
            AdaptiveContextSharing.allowed(app)&&!NativeSemanticRetrieval.isPrivate(question)
        // Connectors are chosen only by the provider's typed `connector.use` proposal; no wording is matched.
        val semanticConnector=semanticChat&&McpChatTools.requestAdmission(question)==McpChatTools.RequestAdmission.PROCEED
        val memoryQuestion=if(turn.localOnly)LocalChatRoute.question(question) else question
        val semanticMemory=semanticChat&&contextReadable&&savedContext.memoryEnabled&&
            memoryQuestion.length<=2000&&!NativeSemanticRetrieval.blocksMemory(memoryQuestion)
        val explicitSave=AksaraMemoryProfile.isExplicitSave(memoryQuestion)
        val explicitMemorySave=!semanticMemory&&turn.nativeEligible&&explicitSave
        val capture=captureOwnerMemory(memoryQuestion,turn.user,turn.localOnly,explicitMemorySave,
            !(semanticMemory&&explicitSave)&&turn.nativeEligible,
            providerProposal=if(!turn.localOnly&&explicitMemorySave&&AdaptiveContextSharing.allowed(app))
                { prompt -> interpretMemoryCommand(memoryQuestion,prompt,turn.planSelected) } else null)
        memory.source=capture.synthesis
        if(capture.synthesis!=null&&turn.isCurrent)mutable.update{it.copy(dreamingExecutionStatus="queued")}
        if(explicitMemorySave){
            val management=AksaraMemoryProfile.isManagementRequest(memoryQuestion)
            val entries=capture.savedEntries.ifEmpty{AksaraMemoryProfile.learn("",memoryQuestion).lines().filter{it.isNotBlank()}}
            val saved=capture.receipt&&(management||entries.isNotEmpty()&&entries.all{it in savedContext.memoryNotes.lines()})
            finishLocally(OwnerMemoryReply.text(turnHost.memoryAvailable,capture.failed,saved,management,entries){english,malay->my.aksara.nativeapp.core.design.backgroundUiLabel(app,english,malay)},OwnerMemoryReply.MODEL,saved)
            return
        }
        // Saved notes normally reach the selected model, which understands recall in any wording. The local
        // renderer remains only where notes may not leave the device (local-only route, or Adaptive context off
        // with no personal route), so recall never silently disappears behind a privacy setting, and where no
        // validated network exists, so saved facts stay answerable offline instead of failing at the provider.
        val notesStayLocal=turn.localOnly||offline||!AdaptiveContextSharing.allowed(app)&&
            withContext(Dispatchers.IO){runCatching{PersonalProviderVault(app).route(question)==null}.getOrDefault(true)}
        if(notesStayLocal&&turn.nativeEligible)
            AksaraMemoryProfile.recall(memoryQuestion,savedContext.memoryNotes,turnHost.memoryAvailable)
                ?.let{finishLocally(it,"native-profile-recall-v1");return}
        // Resolve historical intent once, before creating any provider or llama.cpp session. Only explicit archive
        // requests may return verbatim excerpts; an implicit question is never permission to export the archive.
        val archive=ChatArchiveRecall(turnHost,turn)
        val archiveRequest=if(turn.nativeEligible)NativeEpisodicMemory.request(memoryQuestion) else null
        if(archiveRequest!=null&&(turn.localOnly||!archiveRequest.cloud)){
            finishLocally(when {
                !archive.available -> my.aksara.nativeapp.core.design.backgroundUiLabel(app,"Memory is unavailable.","Memori tidak tersedia.")
                archiveRequest.topic.isBlank() -> my.aksara.nativeapp.core.design.backgroundUiLabel(app,"Write: recall old session: topic","Format: ingat sesi lama: topik")
                else -> NativeEpisodicMemory.render(archive.hits(archiveRequest.copy(cloud = false)))
            },"native-episodic-v1")
            return
        }
        if(turn.localOnly)return onDeviceTurn.answer(turn,stream)
        // Product self-knowledge, identity and the clock reach the selected model as brain knowledge and a
        // deterministic time line; no phrase table answers in its place.
        val calculable=attachment==null&&!NativeSemanticRetrieval.isPrivate(question)
        if(calculable)SharedCalculatorIntent.expression(turn.sentQuestion)?.let{return calculatorTurn.answerDirect(turn,it)}
        // Snapshot personal admission once: Adaptive automatic access may be configured without
        // excluding ChatGPT on turns not admitted to the personal provider.
        val personalRoute=personalRoute(turn)
        val plan=ChatGptPlanModel.selected()
        val functionExpression=if(calculable)SharedCalculatorIntent.functionExpression(turn.sentQuestion) else null
        if(functionExpression!=null&&(personalRoute!=null||turn.planSelected&&!turn.publicOnly))
            return calculatorTurn.answerThroughModel(turn,functionExpression,personalRoute,plan)
        // The plan is the primary cloud route for supported turns, not a replacement for private native
        // actions, local commands, explicit MCP approval or a personal provider.
        var planFallback=false
        if(turn.planSelected&&personalRoute==null)planAdmission(turn,plan,archiveRequest,archive)?.let{admission->
            when(val outcome=planTurn.answer(turn,stream,plan,admission,wantsMemoryProposal=memory.source!=null)){
                is ChatGptPlanTurn.Outcome.Finished->{memory.proposal=outcome.memoryProposal;return}
                ChatGptPlanTurn.Outcome.FallBack->planFallback=true
            }
        }
        if(planFallback)mutable.update{it.copy(responsePhase="connecting")}
        // Snapshot the access policy for the entire turn. Every nested
        // Main Chat model call uses this same request-scoped transport.
        val personalSession=personalRoute?.let{(access,credential)->PersonalInferenceSession(app,access,credential)}
        val api=personalSession?.let{this.api.withPersonal(it)}?:this.api
        val nativeBridge=if(personalSession!=null)AksaraNativeSystemBridge(app,api)else this.nativeBridge
        if(!turn.publicOnly&&(AutonomousCore.isRequest(question)||AutonomousCore.isLegacy(question))){
            val result=autonomousTurn.run(turn,api,question,eligible=turn.nativeEligible)
            currentCoroutineContext().ensureActive()
            if(turn.isCurrent)mutable.update{it.answeredByRunner(turn.assistant.id,result,ChatAutonomousTurn.MODEL)}
            return
        }
        // Explicit tutorial requests are read-only and resolved before native tools or cloud routing.
        if(turn.nativeEligible)my.aksara.nativeapp.feature.today.TutorialIntelligence.answer(question,
            my.aksara.nativeapp.core.design.backgroundUiLabel(app,"en","ms")=="en")?.let{
            finishLocally(it,"tutorial-registry-"+my.aksara.nativeapp.feature.today.TutorialRegistry.VERSION.lowercase(java.util.Locale.ROOT))
            return
        }
        // The provider proposes natural-language actions through the structured intent call; only
        // explicit command grammar and deterministic aliases are planned locally.
        val nativeAgent=!turn.publicOnly&&question.trim().startsWith("/agent native:",ignoreCase=true)
        val requested=if(!turn.nativeEligible)null else if(nativeAgent)NativeRuntimePlanner.agentPlan(question) else NativeRuntimePlanner.plan(question,turn.previous)
        if(requested!=null||nativeAgent){
            val nativePlan=requested?.let{NativeRuntimePlanner.adapt(it,savedContext)}
            val delegate=plan.takeIf{turn.planSelected&&personalRoute==null&&!nativeAgent&&nativePlan?.requests?.toSet()==requested?.requests?.toSet()}
            return nativeTurn.answer(turn,nativePlan,nativeAgent,nativeBridge,delegate)
        }
        val recalled=archiveRequest?.let{archive.hits(it)}.orEmpty()
        if(archiveRequest!=null){
            val local=if(!turnHost.memoryAvailable)my.aksara.nativeapp.core.design.backgroundUiLabel(app,"Memory is unavailable.","Memori tidak tersedia.")
                else if(archiveRequest.topic.isBlank())"Format: ingat sesi lama: topik (setempat), atau rujuk sesi lama: soalan (Adaptive yang layak)."
                else if(recalled.isEmpty())NativeEpisodicMemory.render(recalled) else null
            if(local!=null){finishLocally(local,"native-episodic-v1");return}
        }else if(turn.nativeEligible){
            withContext(Dispatchers.IO){runCatching{NativeEcosystemBridge.answer(app,question)}.getOrElse{my.aksara.nativeapp.core.design.backgroundUiLabel(app,"The snapshot on this device is unavailable.","Snapshot setempat tidak tersedia.")}}
                ?.let{finishLocally(it,"native-ecosystem-v1");return}
        }
        ownerCommands.answer(turn,api)?.let{finishLocally(it.text,it.model);return}
        answerWithProvider(turn,stream,memory,ProviderTurn(api,nativeBridge,personalRoute,personalSession,plan,planFallback,
            functionExpression,archiveRequest,recalled,ambientReply,memoryQuestion,
            offersMemory=turnHost.memoryAvailable&&!turn.publicOnly&&!capture.failed&&
                // A command-phrase request was already applied natively before inference; never apply it twice.
                (semanticMemory||personalRoute!=null&&!AksaraMemoryProfile.isManagementRequest(memoryQuestion)),
            offersConnectors=personalRoute!=null||semanticConnector))
    }

    /** The owner's own provider for this turn, if one is authorized for it. */
    private suspend fun personalRoute(turn:ChatTurn):PersonalRoute? {
        val image=ChatTurnAttachments.isReferenceImage(turn.attachment)
        val audio=ChatTurnAttachments.isReferenceAudio(turn.attachment)
        return withContext(Dispatchers.IO){
            val vault=PersonalProviderVault(getApplication<Application>())
            if(!turn.publicOnly&&(image||audio||turn.attachment==null))vault.routeWithMediaDiscovery(turn.question,image,audio)
            else vault.route(turn.sentQuestion,image,audio)
        }
    }

    /** What the ChatGPT route may carry for this question, or null when the question belongs to another route. */
    private suspend fun planAdmission(turn:ChatTurn,plan:ChatGptPlanModel,archiveRequest:NativeEpisodicMemory.Request?,archive:ChatArchiveRecall):ChatGptPlanTurn.Admission? {
        val question=turn.question
        if(turn.publicOnly||AutonomousCore.isRequest(question)||AutonomousCore.isLegacy(question))return null
        val excerpt=if(archiveRequest?.cloud==true&&turnHost.memoryAvailable&&!NativeSemanticRetrieval.blocksMemory(question))
            archive.shareableExcerpt(archiveRequest) else ""
        if(archiveRequest!=null&&excerpt.isBlank())return null
        val attachments=ChatGptPlanRouting.attachmentParts(turn.attachment,plan.id,plan.inputs)
        val readable=turn.attachment==null||attachments!=null
        val web=turn.webSearch&&turn.attachment==null&&ChatGptPlanRouting.publicWeb(question,plan.id,plan.capabilities,plan.listed)
        val native=if(readable)ChatGptPlanRouting.publicNative(question,plan.id,plan.capabilities,plan.listed) else null
        if(!(ChatGptPlanRouting.eligible(question)&&readable||web||native!=null||excerpt.isNotBlank()))return null
        if(AksaraAdaptiveLearning.command(question,savedContext.memoryEnabled,savedContext.memoryNotes)!=null||
            AksaraContinuousLearning.command(question,savedContext)!=null||AksaraReflection.command(question,savedContext)!=null)return null
        if(native==null&&NativeRuntimePlanner.plan(question,turn.previous)!=null)return null
        return ChatGptPlanTurn.Admission(web,native,attachments,excerpt)
    }

    /** The routes and grants a provider answer works with, settled before its context is built. */
    private class ProviderTurn(
        val api:ChatApi,val bridge:AksaraNativeSystemBridge,val personalRoute:PersonalRoute?,val personalSession:PersonalInferenceSession?,
        val plan:ChatGptPlanModel,val planFallback:Boolean,val functionExpression:String?,
        val archiveRequest:NativeEpisodicMemory.Request?,val recalled:List<NativeEpisodicMemory.Hit>,
        val ambientReply:String,val memoryQuestion:String,val offersMemory:Boolean,val offersConnectors:Boolean)

    private suspend fun answerWithProvider(turn:ChatTurn,stream:ChatTurnStream,memory:TurnMemory,route:ProviderTurn) {
        val app=getApplication<Application>()
        val question=turn.question
        val firstId=turn.previous.firstOrNull()?.id?:turn.user.id
        if(!turn.publicOnly&&savedContext.sessionFirstId!=firstId)
            savedContext=savedContext.copy(sessionFirstId=firstId,summary="",summarizedThrough=0,thoughtLedger=emptyList())
        // An ordinary opening remains eligible for the same owner-selected memory
        // context as any other chat. Only explicit isolated tasks opt out.
        val isolated=turn.publicOnly||route.functionExpression!=null
        // Only answered turns reach a provider: a failed or interrupted turn must not capture the next answer.
        val completed=if(isolated)emptyList() else ContextPolicy.withoutSupersededPairs(
            NativeEpisodicMemory.cloudHistory(ConversationTurns.answeredPairs(turn.previous)).filterNot{it.incomplete},
            savedContext.learning.factStamps)
        val window=if(turnHost.memoryAvailable)ContextPolicy.summaryWindow(completed.size,savedContext.summarizedThrough) else null
        val document=turn.attachment?.documentText.orEmpty()
        val limits=route.personalRoute?.let{(access,credential)->
            PersonalContextBudget.limits(credential.profile,access,NativeMemoryIntegrity.MEMORY_BUDGET,question.length+document.length,route.personalSession?.brainChars?:0)
        }
        val notes=savedContext.memoryNotes
        val recallStarted=android.os.SystemClock.elapsedRealtime()
        val context=if(isolated||route.archiveRequest!=null)ChatContextRecall.Selection(completed)
            else contextRecall.select(turn,completed,limits,recallStarted)
        val skillTopics=contextRecall.skillTopics(turn,context,route.api,mayAskCloud=route.personalSession==null&&!isolated,startedAtMs=recallStarted)
        emitChatTiming("foregroundRecallMs="+(android.os.SystemClock.elapsedRealtime()-recallStarted))
        val passages=contextRecall.documentText(turn)
        // Relevant product knowledge; never blocks or gates the request.
        val brainKnowledgeIds=productKnowledge(question,turn.previous).second
        val offer=actionOffer(turn,route,isolated)
        val referenceKind=if(ChatTurnAttachments.isReferenceImage(turn.attachment))"image" else if(ChatTurnAttachments.isReferenceAudio(turn.attachment))"audio" else null
        val asked=route.functionExpression?.let{"guna function calling: kira "+it}
        val payload=inferencePayload.build(
            asked?:question,asked?:turn.publicQuestion,turn.publicOnly,isolated,route.ambientReply,context.history,
            completed,notes,passages,turn.input.documentText,turn.input.documentName,
            turn.attachment,skillTopics,context.engine!=null,
            limits,route.personalRoute,turn.nativeEligible,route.archiveRequest!=null,
            route.archiveRequest?.cloud==true,route.recalled,turn.requestId,context.factTopics,knowledgeIds=brainKnowledgeIds,
            actionOffer=SemanticNativeActions.Offer(personal=route.personalRoute!=null,personalMedia=offer.personalMedia,
                publicSearch=turn.webSearch&&route.personalSession?.publicResearchAllowed==true,
                attachmentMediaOnly=!turn.nativeEligible&&referenceKind!=null,web=turn.webSearch,
                connectors=offer.connectors.isNotEmpty(),memory=route.offersMemory))
        payload.put("webSearchEnabled",turn.webSearch).put("nativeLifecycleEvents",true)
        val offered=payload.optJSONArray("allowedNativeHandoffActions")?.let{a->(0 until a.length()).map{a.optString(it)}}.orEmpty()
        if("media.generate" in offered)payload.put("actionAssets",GeneratedAssetRefs.describe(offer.assets,referenceKind))
        if(offer.connectors.isNotEmpty()&&"connector.use" in offered)payload.put("actionConnectors",JSONArray().also{a->
            offer.connectors.forEach{(id,name)->a.put(JSONObject().put("id",id).put("name",name))}})
        val inlineMemory=if(memory.source!=null&&!isolated&&turn.nativeEligible&&route.archiveRequest==null&&
            AdaptiveContextSharing.allowed(app)&&InlineMemoryFrame.eligible(payload))InlineMemoryFrame()else null
        inlineMemory?.let{payload.put("inlineMemoryNonce",it.nonce)}
        val fallbackNote="Fallback from" to "ChatGPT (Codex)"
        fun noteFallback()=mutable.update{v->v.copy(nativeTrace=v.nativeTrace?.let{it.copy(audit=it.audit+fallbackNote)})}
        if(route.planFallback)noteFallback()
        stream.startRendering()
        if(turn.isCurrent)mutable.update{it.copy(responsePhase=if(route.personalSession!=null)"provider_connecting" else "connecting")}
        stream.markInferenceStarted()
        emitChatTiming("preTransportMs="+(state.value.operationStartedElapsedMs?.let{(stream.startedAtMs-it).coerceAtLeast(0L)}?:-1L))
        stream.startCheckpoints()
        val outcome=inferenceTransport.collect(route.api,route.bridge,payload,question,turn.publicQuestion,
            turn.publicOnly,route.personalSession!=null,turn.attachment,turn.input.documentText,turn.nativeEligible,
            route.archiveRequest!=null,turn.assistant.id,stream.text,
            isCurrentRequest={turn.isCurrent},elapsedMs={stream.elapsedMs},
            inlineMemory=inlineMemory,
            adaptiveSharingAllowed={AdaptiveContextSharing.allowed(app)},
            actionHandler={typedActions.run(turn,offer,it)},
            finalizeDelegated=attachmentSynthesis(turn,route))
        memory.proposal=outcome.inlineProposal
        val finished=outcome.finished?:return
        if(route.planFallback&&turn.isCurrent){
            mutable.update{v->v.copy(messages=v.messages.map{if(it.id==turn.assistant.id)it.copy(fallbackUsed=true)else it})}
            noteFallback()
        }
        if(!finished.partial&&!isolated&&turnHost.memoryAvailable&&turn.isCurrent)
            deferredTurnMaintenance=maintenanceAfter(turn,route,finished,completed,window,context,payload)
    }

    /** Media, connectors and memory the model may propose this turn. Ids and names only; paths and tokens never leave. */
    private suspend fun actionOffer(turn:ChatTurn,route:ProviderTurn,isolated:Boolean):ChatTypedActions.Offer=withContext(Dispatchers.IO){
        val app=getApplication<Application>()
        val media=!turn.publicOnly&&runCatching{PersonalProviderVault(app).personalMediaAvailable()}.getOrDefault(false)
        // Application-issued handles for media already in this conversation (newest first), so a model can edit or
        // animate a specific asset without ever naming a path.
        val assets=if(!media)emptyList() else GeneratedAssetRefs.issue(
            state.value.messages.filter{it.role=="assistant"&&it.id!=turn.assistant.id}.map{it.id}.takeLast(40)){GeneratedAssetRefs.kindOf(app,it)}
        // The reasoning model selects a registration structurally; the message wording is never matched against names.
        val connectors=if(!route.offersConnectors||isolated||!turn.nativeEligible||route.archiveRequest!=null)emptyList()
            else my.aksara.nativeapp.core.concurrency.runCatchingCancellable{McpChatTools.chatCatalogue(app)}.getOrNull().orEmpty()
        ChatTypedActions.Offer(route.api,route.personalRoute,route.personalSession,media,assets,connectors,route.memoryQuestion)
    }

    /** With ChatGPT selected, an attachment it cannot read is observed by an authorized provider and then answered by
     * ChatGPT from that observation; the file itself is never shared with it. */
    private fun attachmentSynthesis(turn:ChatTurn,route:ProviderTurn):(suspend (ChatEvent.Done)->ChatEvent.Done)? {
        val plan=route.plan
        val attachment=turn.attachment?:return null
        if(!turn.planSelected||route.personalRoute!=null||turn.publicOnly||ChatGptTrialOwner.blocked.isNotBlank()||
            ChatGptPlanRouting.attachmentParts(attachment,plan.id,plan.inputs)!=null)return null
        return { observation ->
            val usable=!observation.partial&&ChatGptTrialOwner.routeSelected&&ChatGptTrialOwner.chosen==plan.id&&
                observation.nativeAction==null&&observation.studioImageId==null&&observation.sources.isEmpty()&&
                observation.toolsUsed.all{it in setOf("consented_image_fallback","consented_inline_media")}&&
                observation.researchStatus !in setOf("native_unavailable","native_partial","research_partial")
            val handoff=if(usable)ChatGptPlanRouting.delegatedAttachment(turn.question,observation.reply,observation.provider,plan.id,listed=plan.listed,
                selectedRouteAuthorized=attachment.sharingAuthorized&&AdaptiveContextSharing.allowed(getApplication<Application>()))else null
            if(handoff==null)observation else try{
                mutable.update{it.copy(responsePhase="connecting")}
                val (model,reply)=ChatGptTrialOwner.respondTurn(handoff)
                if(reply.calls.isNotEmpty()||reply.text.isBlank())observation else observation.copy(
                    reply=reply.text+"\n\n"+my.aksara.nativeapp.core.design.backgroundUiLabel(getApplication<Application>(),"Based on the attachment analysis from ","Berdasarkan analisis lampiran daripada ")+observation.provider+".",
                    provider="chatgpt_plan",model=model,nativeAudit=observation.nativeAudit+
                        mapOf("Access mode" to "ChatGPT (Codex)","Delegated observation provider" to observation.provider,
                            "Delegated observation model" to observation.model,"Raw attachment shared with ChatGPT" to "No"))
            }catch(e:CancellationException){throw e}catch(_:Exception){observation}
        }
    }

    /** Optional work follows the durable completion boundary. A new turn can cancel it; the canonical archive and
     * pending memory source IDs survive. */
    private fun maintenanceAfter(turn:ChatTurn,route:ProviderTurn,finished:ChatEvent.Done,completed:List<Message>,window:IntRange?,
        context:ChatContextRecall.Selection,payload:JSONObject):suspend (()->Boolean)->Unit {
        val ordinary=turn.nativeEligible&&route.archiveRequest==null
        val engine=context.engine.takeIf{ordinary}
        val summary=window.takeIf{route.personalSession==null}
        return { current ->
            if(engine!=null&&current()){
                try{
                    val answer=turn.assistant.copy(text=finished.reply,incomplete=false,provider=finished.provider,model=finished.model)
                    ChatPerformanceTrace.section("aksara.chat.index_completed_turn"){derivedContext.indexCompletedTurn(engine,context.corpus,turn.user,answer)}
                }catch(e:CancellationException){throw e}catch(_:Exception){derivedContext.invalidateFingerprint()}
            }
            if(summary!=null&&current()&&NativeResourceGovernor.allowExtraWork(getApplication<Application>()))
                ChatPerformanceTrace.section("aksara.chat.summary"){contextMaintenance.summarizeNative(route.api,completed,summary,current)}
            if(ordinary&&current())
                ChatPerformanceTrace.section("aksara.chat.reflection"){
                    contextMaintenance.review(route.api,turn.question,finished,turn.previous,turn.user,turn.assistant,payload,
                        hasPersonalSession=route.personalSession!=null,isCurrentRequest=current)
                }
        }
    }

    /** Stop, or the overall time limit. A finished answer is never turned into a failure. */
    private fun turnCancelled(turn:ChatTurn,timedOut:Boolean) {
        val finished=finishedAnswer(state.value.messages,turn.assistant.id)
        if(!timedOut){
            if(!finished)NativeRuntimeBus.publishNotice(WorkspaceNoticeKind.RESPONSE_STOPPED)
            mutable.update{it.copy(nativeTrace=if(finished)it.nativeTrace else it.nativeTrace?.copy(outcome="cancelled"),error=if(finished)null else ChatTurnFailure.STOPPED)}
            return
        }
        if(finished)return
        rememberFailure(turn,"watchdog-timeout")
        mutable.update{it.copy(nativeTrace=it.nativeTrace?.copy(outcome="timeout"),failedRequests=it.failedRequests+1,learning=AksaraContinuousLearning.snapshot(savedContext),error=ChatTurnFailure.TIMED_OUT)}
        NativeRuntimeBus.publishNotice(WorkspaceNoticeKind.RESPONSE_INTERRUPTED)
    }

    private fun turnFailed(turn:ChatTurn,error:Exception) {
        if(finishedAnswer(state.value.messages,turn.assistant.id))return
        rememberFailure(turn,if(error is ApiFailure)"backend" else "transport-or-storage")
        val unanswered=state.value.messages.lastOrNull{it.id==turn.assistant.id}?.text.isNullOrBlank()
        mutable.update{it.copy(failedRequests=it.failedRequests+1,learning=AksaraContinuousLearning.snapshot(savedContext),
            nativeTrace=it.nativeTrace?.copy(outcome="failed",http=(error as? ApiFailure)?.status,failure=InferenceFailure.of(error)),
            error=ChatTurnFailure.message(error,mayAskPublicly=turn.nativeEligible&&unanswered))}
        NativeRuntimeBus.publishNotice(WorkspaceNoticeKind.RESPONSE_INTERRUPTED)
    }

    private fun rememberFailure(turn:ChatTurn,kind:String) {
        if(turn.nativeEligible&&turnHost.memoryAvailable)savedContext=AksaraContinuousLearning.failed(savedContext,kind)
    }
    /** One interpreter over the already activated provider routes. Proposals
     * carry only the source statement/command, never the saved memory ledger.
     * A paid route is selected by its existing access policy, not by failure
     * of a free provider. Each interpretation is a separate bounded task. */
    private suspend fun interpretMemoryCommand(question:String,prompt:String,planSelected:Boolean):String? =
        interpretOwnerMemory(question,prompt,planSelected,management=AksaraMemoryProfile.isManagementRequest(question))

    private suspend fun interpretMemoryCapture(question:String,prompt:String,answer:Message?):String? =
        interpretOwnerMemory(question,prompt,ChatGptTrialOwner.routeSelected,answer=answer)

    private suspend fun interpretOwnerMemory(question:String,prompt:String,planSelected:Boolean,
        answer:Message?=null,management:Boolean=false):String? {
        val app=getApplication<Application>()
        fun authorized()=contextReadable&&savedContext.memoryEnabled&&AdaptiveContextSharing.allowed(app)&&
            !LocalChatRoute.requested(question)&&!NativeSemanticRetrieval.blocksMemory(question)
        if(!authorized()||prompt.length>32_000)return null
        fun valid(text:String?):String?=text?.takeIf{
            if(management)AksaraMemoryProfile.decodeProposal(it)!=null
            else AksaraMemoryProfile.groundedProposal(question,it)
        }
        suspend fun attempt(block:suspend ()->String?):String?=try{
            if(!authorized())null else valid(block())
        }catch(e:CancellationException){throw e}catch(_:Exception){null}
        val payload=WebBrainBridge.chatPayload(prompt,emptyList(),"cahaya","",false,"",emptyList())
            .put("nativeSynthesis",true).put("contextFallback",false)
        val personal=withContext(Dispatchers.IO){PersonalProviderVault(app).route(question)}
        if(personal!=null){
            val (access,credential)=personal
            // Never send an extraction to an unselected stored API key.
            // Keep named paid access and call allowance under the existing vault.
            return attempt{
                NativeInferenceScheduler.runNetwork{PersonalInferenceSession(app,access,credential).post(payload)}
                    .optString("reply")
            }
        }
        if(planSelected&&ChatGptTrialOwner.routeSelected&&ChatGptTrialOwner.blocked.isBlank()){
            val chosen=ChatGptTrialOwner.chosen
            val result=attempt{
                val input=JSONArray().put(JSONObject().put("role","developer").put("content",
                    "Interpret owner memory as grounded JSON only. You have no memory write access."))
                    .put(JSONObject().put("role","user").put("content",prompt))
                val response=NativeInferenceScheduler.runNetwork{ChatGptTrialOwner.respondTurn(input)}
                response.second.text.takeIf{response.first==chosen&&response.second.calls.isEmpty()}
            }
            if(result!=null)return result
        }
        if(!authorized())return null
        // Prefer the already observed recipient when still available. A
        // separate isolated equal-pool grant permits cooperative recovery
        // without exporting history, notes, attachments or tool observations.
        val provider=answer?.provider?.takeIf{it in NativeRequestPolicy.memoryProposalProviders}
        if(provider!=null){
            val pinned=attempt{
                val result=api.post(BackendRoutes.CHAT,JSONObject(payload.toString()).put("memoryProposalProvider",provider))
                result.optString("reply").takeIf{result.optString("provider")==provider}
            }
            if(pinned!=null)return pinned
        }
        return attempt{
            val result=api.post(BackendRoutes.CHAT,JSONObject(payload.toString()).put("memoryProposalPool",true))
            result.optString("reply").takeIf{result.optBoolean("direct")||result.optString("provider") in NativeRequestPolicy.memoryProposalProviders}
        }
    }
    private data class OwnerCapture(val synthesis:String?=null,val failed:Boolean=false,val receipt:Boolean=false,val savedEntries:List<String> = emptyList())

    private suspend fun captureOwnerMemory(memoryQuestion:String,user:Message,localOnly:Boolean,
        explicitMemorySave:Boolean,eligible:Boolean,
        providerProposal:(suspend (String)->String?)?=null):OwnerCapture {
        if(!eligible||!contextReadable||!savedContext.memoryEnabled||
            (NativeSemanticRetrieval.blocksMemory(memoryQuestion)&&!AksaraMemoryProfile.canCaptureLocalWebsite(memoryQuestion))||memoryQuestion.trimStart().startsWith("/"))return OwnerCapture()
        val old=savedContext
        val management=AksaraMemoryProfile.isManagementRequest(memoryQuestion)
        val learned=if(management)contextMaintenance.proposeManagement(memoryQuestion,old,providerProposal){
            contextReadable&&savedContext==old&&activeRequestId!=null
        }?:return OwnerCapture(failed=true)
        else AksaraMemoryProfile.learn(old.memoryNotes,memoryQuestion,allowNatural=true)
        if(savedContext!=old)return OwnerCapture(failed=true)
        if(learned==old.memoryNotes){
            if(explicitMemorySave){
                val expected=AksaraMemoryProfile.learn("",memoryQuestion)
                if(!management&&(expected.isBlank()||!expected.lines().all{it in old.memoryNotes.lines()})){
                    val statement=AksaraMemoryProfile.explicitSynthesisStatement(memoryQuestion)?:return OwnerCapture()
                    val changed=contextMaintenance.synthesizeOwnerFact(statement,user.at,user.id,providerProposal){
                        contextReadable&&activeRequestId!=null
                    }
                    if(!changed)return OwnerCapture()
                    val entries=savedContext.memoryNotes.lines().filter{it.isNotBlank()&&it !in old.memoryNotes.lines()}
                    if(entries.isEmpty())return OwnerCapture()
                    derivedContext.ownerMemoryChanged(old.memoryNotes,savedContext.memoryNotes)
                    return OwnerCapture(receipt=true,savedEntries=entries)
                }
                return try{persistence.persistVerifiedMemory(old);OwnerCapture(receipt=true)}
                    catch(e:CancellationException){throw e}catch(_:Exception){OwnerCapture(failed=true)}
            }
            val synthesis=if(!explicitMemorySave&&
                AksaraMemoryProfile.synthesisPrompt(memoryQuestion)!=null)memoryQuestion else null
            if(synthesis!=null&&user.id !in old.learning.pendingMemorySources){
                val queued=old.copy(learning=old.learning.copy(pendingMemorySources=old.learning.pendingMemorySources+user.id))
                try{commitOwnerMemory(old,queued)}
                catch(e:CancellationException){throw e}
                catch(_:Exception){mutable.update{it.copy(error="Memory consolidation checkpoint could not be saved.")}}
            }
            return OwnerCapture(synthesis)
        }
        val captured=AksaraContinuousLearning.sync(AksaraContinuousLearning.stampFactChanges(old,learned,user.at,user.id,AksaraMemoryProfile.revisionKind(memoryQuestion)),"owner")
        // Fast capture stays authoritative and immediate. Its source can still
        // receive additive local enrichment after the answer; no extra cloud call.
        val pending=AksaraMemoryProfile.deferredEnrichmentSources(captured.learning.pendingMemorySources,user.id,
            memoryQuestion,explicitMemorySave,false)
        val next=if(pending==captured.learning.pendingMemorySources)captured else
            captured.copy(learning=captured.learning.copy(pendingMemorySources=pending))
        try{
            commitOwnerMemory(old,next)
            derivedContext.ownerMemoryChanged(old.memoryNotes,next.memoryNotes)
        }catch(e:CancellationException){throw e}
        catch(_:Exception){mutable.update{it.copy(error="Personal memory could not be saved.")};return OwnerCapture(failed=true)}
        return OwnerCapture(synthesis=memoryQuestion.takeIf{user.id in pending},receipt=true)
    }

    // Keep cleanup in a separate suspend method. The send coroutine has many
    // early returns and JVM bytecode otherwise duplicates the inlined finally.
    private suspend fun finalizeChatRequest(turn:ChatTurn,background:Boolean,stream:ChatTurnStream,memory:TurnMemory) {
        val requestId=turn.requestId
        val user=turn.user
        val assistant=turn.assistant
        val pending=stream.text
        val pendingInlineProposal=memory.proposal
        if(background)ChatForegroundService.finish(getApplication<Application>(),requestId)
        stream.renderer?.cancel()
        stream.checkpoint?.cancel()
        pending.flush() // Stop/error must never discard the last streamed token.
        // Commit only an already-returned inline proposal. Additional model inference
        // is handled by the existing durable pending-source Dreaming queue after idle.
        val synthesisInput=memory.source
        if(synthesisInput!=null&&pendingInlineProposal!=null&&activeRequestId==requestId&&currentCoroutineContext().isActive&&
            contextReadable&&savedContext.memoryEnabled&&finishedAnswer(state.value.messages,assistant.id)){
            try{
                val priorNotes=savedContext.memoryNotes
                val accepted=contextMaintenance.commitInlineOwnerFact(synthesisInput,user.at,user.id,pendingInlineProposal){
                    activeRequestId==requestId&&contextReadable&&AdaptiveContextSharing.allowed(getApplication<Application>())
                }
                if(accepted&&priorNotes!=savedContext.memoryNotes)derivedContext.ownerMemoryChanged(priorNotes,savedContext.memoryNotes)
            }catch(_:CancellationException){/* canonical archive cleanup still runs */}
        }
        if (activeRequestId == requestId) {
            mutable.update { value ->
                val failureClass = when (value.nativeTrace?.outcome) {
                    "timeout" -> "timeout"
                    "cancelled" -> "cancelled"
                    "failed" -> when {
                        value.nativeTrace.failure == InferenceFailure.TIMEOUT -> "timeout"
                        value.nativeTrace.failure?.transport == true -> "transport"
                        else -> "backend"
                    }
                    "unavailable" -> "provider_unavailable"
                    "partial" -> "partial"
                    else -> null
                }
                val elapsed = stream.elapsedMs
                    .coerceIn(1L, 600_000L)
                value.copy(responsePhase = "finalizing", executionTools = emptyMap(),executionToolNames=emptyMap(),
                    dreamingExecutionStatus=value.dreamingExecutionStatus?.takeUnless{it=="queued"||it=="running"},
                    messages = value.messages.map { message ->
                        if (message.id != assistant.id) message else {
                            // Recovery belongs to Dynamic Island; never manufacture assistant content.
                            val displayText = message.text
                            message.copy(
                                text = displayText,
                                provider = message.provider ?: if (failureClass != null) value.nativeTrace?.provider else null,
                                model = message.model ?: if (failureClass != null) value.nativeTrace?.model else null,
                                durationMs = message.durationMs ?: elapsed,
                                failureClass = failureClass ?: message.failureClass
                            )
                        }
                    })
            }
        }
        withContext(NonCancellable) {
            try {
                check(storageReadable) { "The original session file could not be read yet." }
                persistArchive()
                // Queue only the archive ID; no extraction or inference on the answer path.
                if(!turn.publicOnly&&activeRequestId==requestId&&contextReadable&&savedContext.memoryEnabled&&
                    state.value.messages.any{it.id==assistant.id&&DreamingKnowledge.eligible(it)}){
                    val ledger=savedContext.learning
                    savedContext=savedContext.copy(learning=ledger.copy(pendingDreamingAnswers=
                        (ledger.pendingDreamingAnswers+assistant.id).distinct().takeLast(DreamingKnowledge.MAX_PENDING)))
                }
                persistContext()
                mutable.update{it.copy(learning=AksaraContinuousLearning.snapshot(savedContext))}
            } catch (_: Exception) {
                mutable.update { current -> current.copy(error = current.error
                    ?: "The session was not saved yet. The message stays on screen.") }
            } finally {
                if(activeRequestId==requestId){
                    activeRequestId=null
                    sentUndoMutable.value=null
                    mutable.update{it.copy(busy=false,responsePhase="idle",executionTools=emptyMap(),executionToolNames=emptyMap(),dreamingExecutionStatus=null)}
                }
            }
        }
        scheduleDeferredMemory()
    }

    /** Existing ViewModel lifecycle; pending source IDs survive process death.
     * Optional local work yields to a new chat and commits only against the same snapshot. */
    private fun scheduleDeferredMemory(){
        if(!contextReadable||!storageReadable||!savedContext.memoryEnabled)return
        if(savedContext.memoryNotes.isBlank()&&savedContext.learning.pendingMemorySources.isEmpty()&&savedContext.learning.pendingDreamingAnswers.isEmpty()&&state.value.archive.isEmpty())return
        if(deferredMemoryJob?.isActive==true)return
        deferredMemoryJob=viewModelScope.launch {
            delay(750)
            DreamingAvailability.awaitIdle()
            val turnMaintenance=deferredTurnMaintenance
            deferredTurnMaintenance=null
            val turnEpoch=eraseEpoch
            val turnGeneration=journeyGeneration
            val turnArchive=state.value.archive
            val turnCurrent={ !state.value.busy&&!archiveMutation&&contextReadable&&storageReadable&&savedContext.memoryEnabled&&
                eraseEpoch==turnEpoch&&journeyGeneration==turnGeneration&&state.value.archive==turnArchive }
            if(turnMaintenance!=null&&turnCurrent())try{turnMaintenance(turnCurrent)}catch(e:CancellationException){throw e}catch(_:Exception){/* optional work */}
            // E5 runs first, independently of any optional local generative model.
            // Only continue a bounded idle slice when progress was made.
            while(isActive){
                delay(750)
                DreamingAvailability.awaitIdle()
                if(state.value.busy||archiveMutation||requestJob?.isActive==true)return@launch
                val epoch=eraseEpoch
                val snapshot=savedContext
                val archive=state.value.archive
                val current={ !state.value.busy&&!archiveMutation&&contextReadable&&storageReadable&&
                    eraseEpoch==epoch&&savedContext==snapshot&&state.value.archive==archive }
                var announced=false
                val signalOwner=Any()
                val onWork:()->Unit={
                    if(!announced&&current()){
                        announced=true
                        deferredDreamingSignalOwner=signalOwner
                        NativeRuntimeBus.publish("dreaming.memory","running")
                    }
                }
                try {
                    val semantic=try{ChatPerformanceTrace.section("aksara.chat.e5_dreaming"){
                        derivedContext.prepareSemanticDreaming(archive,snapshot.memoryNotes,
                            snapshot.learning.factStamps,onWork=onWork,isCurrent=current)
                    }}
                        catch(e:CancellationException){throw e}
                        catch(_:Exception){null}catch(_:LinkageError){null}
                    if(!current())return@launch
                    if(!DreamingAvailability.idle)continue
                    if(semantic!=null&&semantic.indexed>0&&semantic.remaining>0)continue
                    // Optional source-grounded generative enrichment remains additive.
                    if(snapshot.learning.pendingMemorySources.isNotEmpty())onWork()
                    val prepared=contextMaintenance.prepareDeferredMemory(archive,
                        providerProposal=if(AdaptiveContextSharing.allowed(getApplication<Application>())){
                            { question,prompt,answer -> interpretMemoryCapture(question,prompt,answer) }
                        }else null){
                        !state.value.busy&&!archiveMutation&&contextReadable&&storageReadable&&eraseEpoch==epoch
                    }?:contextMaintenance.prepareDreamingKnowledge(archive,extract={answer->
                        onWork()
                        try{derivedContext.extractDreamingKnowledge(answer,current)}
                        catch(e:CancellationException){throw e}catch(_:Exception){null}catch(_:LinkageError){null}
                    },isCurrent=current)
                    if(prepared==null){
                        if(!DreamingAvailability.idle)continue
                        return@launch
                    }
                    if(savedContext!=prepared.first||state.value.busy||archiveMutation||eraseEpoch!=epoch)return@launch
                    archiveMutation=true
                    try{
                        commitOwnerMemory(prepared.first,prepared.second)
                        val beforeOwner=prepared.first.memoryNotes.lineSequence().filterNot(AksaraMemoryProfile::isProviderEvidence).joinToString("\n")
                        val afterOwner=prepared.second.memoryNotes.lineSequence().filterNot(AksaraMemoryProfile::isProviderEvidence).joinToString("\n")
                        if(beforeOwner!=afterOwner)derivedContext.ownerMemoryChanged(beforeOwner,afterOwner)
                    }catch(e:CancellationException){throw e}
                    catch(_:Exception){
                        mutable.update{it.copy(error="Deferred memory commit failed; pending sources retained.")}
                        return@launch
                    }finally{archiveMutation=false}
                    if(prepared.second.learning.pendingMemorySources.size>=prepared.first.learning.pendingMemorySources.size&&
                        prepared.second.learning.pendingDreamingAnswers.size>=prepared.first.learning.pendingDreamingAnswers.size&&
                        prepared.second.memoryNotes==prepared.first.memoryNotes)return@launch
                }finally{
                    if(deferredDreamingSignalOwner===signalOwner){
                        deferredDreamingSignalOwner=null
                        NativeRuntimeBus.publish("dreaming.memory","idle")
                    }
                }
                // One more E5 pass also indexes newly enriched notes, even when
                // the optional proposal queue has now been drained.
            }
        }
    }

    /** A write checkpoint is committed to the existing encrypted archive before
     * any GitHub mutation; a returned receipt updates that exact entry. */
    private suspend fun checkpointConnectorWrite(requestId:String,answerId:String,receipt:String):Boolean {
        if(activeRequestId!=requestId||!storageReadable||archiveMutation)return false
        val current=state.value.messages.firstOrNull{it.id==answerId&&it.role=="assistant"}?:return false
        val next=ConnectorWriteJournal.record(current.connectorWriteReceipts,receipt)?:return false
        mutable.update{v->v.copy(messages=v.messages.map{m->if(m.id==answerId)m.copy(
            connectorWriteReceipts=next,researchStatus="mcp_private_partial")else m})}
        return try{
            withContext(NonCancellable){persistArchive()}
            activeRequestId==requestId
        }catch(e:CancellationException){throw e}catch(_:Exception){false}
    }

    /** Edit creates a fork, never silently rewrites an already encrypted session. */
    fun forkAndSendFrom(userId: String, revisedQuestion: String): Boolean {
        val snapshot = state.value
        val original = snapshot.messages.firstOrNull { it.id == userId } ?: return false
        if (!snapshot.loaded || snapshot.busy || archiveMutation || !storageReadable || !ChatBranching.editable(original)) {
            mutable.update { it.copy(error = "This message cannot be edited. The original attachment must be uploaded again.") }
            return false
        }
        val question = revisedQuestion.trim()
        if (question.isBlank()) return false
        if(question==original.text.trim()&&ChatBranching.hasConnectorWrite(snapshot.messages,userId)){
            mutable.update{it.copy(error="A connector action was recorded. Verify the remote outcome before submitting it again.")}
            return false
        }
        if(question==original.text.trim()&&snapshot.messages.dropWhile{it.id!=userId}.drop(1).takeWhile{it.role!="user"}.any{
                it.role=="assistant"&&AutonomousJournal.hasUncertainDispatch(getApplication<Application>(),it.id)}){
            mutable.update{it.copy(error="The original operation outcome is unknown. Recover or verify it before retrying.")}
            return false
        }
        val prefix = ChatBranching.prefix(snapshot.messages, userId, includeSelected = false) ?: return false
        val originalAmbient=ambient.replyForRetry(userId)
        val replyContext=originalAmbient.takeIf{question==original.text.trim()}.orEmpty()
        openBranch(prefix)
        return send(question,ambientContext=replyContext,forceLocal=LocalChatRoute.privateReplay(original,snapshot.messages),replayMode=original.routingMode)
    }

    /** Regeneration creates an independent answer to the original user question. */
    fun regenerateFrom(answerId: String): Boolean {
        val target=state.value.messages.lastOrNull()
        if(state.value.messages.any{it.id==answerId&&it.connectorWriteReceipts.isNotEmpty()}){
            mutable.update{it.copy(error="A connector action was recorded. Verify the remote outcome before submitting it again.")}
            return false
        }
        if(AutonomousJournal.hasUncertainDispatch(getApplication<Application>(),answerId)){
            mutable.update{it.copy(error="The original operation outcome is unknown. Recover or verify it before retrying.")}
            return false
        }
        if(target?.id==answerId&&target.model=="local-philosophy-quote"){
            if(!state.value.loaded||state.value.busy||archiveMutation||!storageReadable)return false
            val generation=++journeyGeneration
            val epoch=eraseEpoch
            viewModelScope.launch {
                val rows=try{withContext(Dispatchers.IO){loadLocalJourneys(getApplication<Application>())}}catch(e:CancellationException){throw e}catch(_:Exception){mutable.update{it.copy(error="The quote could not be read.")};return@launch}
                val next=rows.filter{it.group=="philosophy"&&it.answer!=target.text}.randomOrNull()?:return@launch
                if(generation!=journeyGeneration||epoch!=eraseEpoch||archiveMutation||state.value.busy||state.value.messages.lastOrNull()!=target)return@launch
                mutable.update{it.copy(messages=it.messages.dropLast(1)+target.copy(text=next.answer))}
                try{persistArchive()}catch(e:CancellationException){throw e}catch(_:Exception){mutable.update{it.copy(error="The quote was not saved yet.")}}
            }
            return true
        }
        val snapshot=state.value
        val original=snapshot.messages.getOrNull(snapshot.messages.lastIndex-1)
        val retained=activeAttachment
        if(target!=null&&target.id==answerId&&target.incomplete&&original!=null&&original.role=="user"&&retained!=null&&retained.retryUserId==original.id&&original.text.contains("[Lampiran: ")&&
            snapshot.loaded&&!snapshot.busy&&!archiveMutation&&storageReadable&&AttachmentContinuity.receiptValid(retained,System.currentTimeMillis())&&!retained.hasReceipts){
            val prompt=original.text.substringBeforeLast("\n\n[Lampiran: ").trim()
            val prefix=ChatBranching.prefix(snapshot.messages,original.id,includeSelected=false)?:return false
            if(prompt.isBlank())return false
            openBranch(prefix)
            return send(prompt,retained.documentText,retained.documentName,JSONArray(retained.mediaJson),JSONArray(retained.receiptsJson),retained.names,attachmentSharing=retained.sharingAuthorized,replayMode=original.routingMode)
        }
        val question = ChatBranching.questionForRegeneration(state.value.messages, answerId)
        if(question==null) {
            mutable.update { it.copy(error = "This reply cannot be regenerated without its original attachment. Upload the attachment again.") }
            return false
        }
        return forkAndSendFrom(question.id, question.text)
    }

    fun forkFrom(messageId: String): Boolean {
        val snapshot = state.value
        if (!snapshot.loaded || snapshot.busy || archiveMutation || !storageReadable) return false
        val copy = ChatBranching.prefix(snapshot.messages, messageId, includeSelected = true)
            ?: return false
        if (copy.isEmpty()) return false
        openBranch(copy)
        viewModelScope.launch {
            try {
                persistArchive()
                persistContext()
            } catch (_: Exception) {
                mutable.update { it.copy(error = "The new branch was not saved yet; the text is still on screen.") }
            }
        }
        return true
    }

    private fun openBranch(copied: List<Message>) {
        ambient.state.value?.let{ambient.hide(it.epoch)}
        activeAttachment = null
        savedContext = savedContext.copy(sessionFirstId = "", summary = "",
            summarizedThrough = 0, thoughtLedger = emptyList())
        mutable.update {
            clearAnswerDiagnostics(it.copy(messages = copied,
                sessionStarts = (it.sessionStarts + listOfNotNull(copied.firstOrNull()?.id)).distinct(),
                resumedFromHistory = false,
                summaryStatus = "not_requested", error = null))
        }
    }

    fun exportSessions(startId: String? = null): String = sessionMutations.exportSessions(startId)
    suspend fun deleteSession(startId: String): Boolean = keepingMarks { sessionMutations.deleteSession(startId) }
    suspend fun pinSession(startId:String,on:Boolean):Boolean = sessionMarks.change { it.withPinned(startId,on) }
    suspend fun renameSession(startId:String,title:String):Boolean = sessionMarks.change { it.withTitle(startId,title) }
    private suspend fun keepingMarks(remove:suspend()->Boolean):Boolean {
        val marks=state.value.sessionMarks
        if(marks.pinned.isEmpty()&&marks.titles.isEmpty())return remove()
        val before=conversationList(state.value)
        return remove().also { if(it)sessionMarks.reconcile(before,conversationList(state.value)) }
    }
    suspend fun deleteMessage(id:String):Boolean {
        val removed=keepingMarks { sessionMutations.deleteMessage(id) }
        if(removed){journeyGeneration++;ambient.state.value?.let{ambient.hide(it.epoch)}}
        return removed
    }
    suspend fun importSessions(content: String): Int = sessionMutations.importSessions(content)

    suspend fun saveOfflineDraft(text:String):Boolean = withContext(Dispatchers.Main.immediate) {
        if(!pendingReadable || !state.value.loaded || state.value.busy || archiveMutation)return@withContext false
        try {
            pendingMutex.withLock {
                val next=OfflineDraftPolicy.add(state.value.pendingDrafts,text)
                pendingStore.save(next)
                mutable.update{it.copy(pendingDrafts=next,error=null)}
            }
            true
        } catch(e:Exception) {
            if(e is CancellationException)throw e
            mutable.update{it.copy(error="The draft could not be encrypted: "+(e.message?:"try again").take(110))}
            false
        }
    }

    suspend fun removeOfflineDraft(id:String):Boolean = withContext(Dispatchers.Main.immediate) {
        if(!pendingReadable || state.value.busy || archiveMutation)return@withContext false
        try {
            pendingMutex.withLock {
                val next=OfflineDraftPolicy.remove(state.value.pendingDrafts,id)
                pendingStore.save(next)
                mutable.update{it.copy(pendingDrafts=next)}
            }
            true
        } catch(e:Exception) {
            if(e is CancellationException)throw e
            mutable.update{it.copy(error="The draft could not be deleted: "+(e.message?:"try again").take(110))}
            false
        }
    }

    suspend fun eraseLocalData():Boolean = localErase.eraseLocalData()

    private fun linkNotice(text:String){
        // The command itself (including pairing secrets) never enters the conversation archive.
        mutable.update{it.copy(error=text.take(350))}
    }
    private fun handleLinkCommand(question: String): Boolean = deviceLink.handleLinkCommand(question)
    private fun finishedAnswer(messages:List<Message>,id:String)=messages.any{it.id==id&&!it.incomplete&&it.text.isNotBlank()}
    /** The embedding model holds hundreds of megabytes outside the Java heap until it is closed. */
    override fun onCleared() { derivedContext.resetEngine() }
    fun stop() {
        observedAutonomousId?.takeIf{it==AutonomousMediaService.activeId()}?.let{AutonomousMediaService.stop(getApplication<Application>(),it)}
        requestJob?.cancel()
    }
    private fun recoverAutonomousMessages(context: Application, messages: List<Message>): List<Message> =
        ChatAutonomousRecovery.recover(context, messages)
}
