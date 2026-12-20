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

class ChatViewModel(app: Application) : AndroidViewModel(app) {
    internal val ambient=AmbientController(app)
    private val api = ChatApi(BuildConfig.API_ORIGIN).withAdaptiveVault(app)
    private val nativeBridge = AksaraNativeSystemBridge(app, api)
    private val mcpApprovals = ChatMcpApprovalCoordinator()
    internal val mcpApproval = mcpApprovals.approval
    internal fun resolveMcpApproval(id: String, approved: Boolean) {
        val owner=activeRequestId
        if(mcpApprovals.resolve(id,approved)&&owner!=null&&activeRequestId==owner&&state.value.busy&&state.value.saraTurn&&requestJob?.isActive==true)
            showSaraReceipt(if(approved)"sara.di.permission.granted" else "sara.di.permission.denied",2_000L)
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
    private val mutable = MutableStateFlow(ChatState(mode=thinkingPrefs.getString("mode","adaptive")?.takeIf{it in setOf("cahaya","adaptive","gelap")} ?: "adaptive"))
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
            if(activeRequestId!=null||!sessionMutations.removeSentTurn(offer.userId,offer.assistantId)){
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
        fetchTargetHealth = { id -> api.post(BackendRoutes.CHAT,JSONObject().put("providerStatus",true).put("probe",true).put("probeProvider",id)) })
    private val workspaceCheckpoint = ChatWorkspaceCheckpointCoordinator(store, viewModelScope) {
        mutable.update{it.copy(error="Workspace checkpoint could not be saved")}
    }
    private val contextMaintenance = ChatContextMaintenance(app, mutable, { savedContext }, { savedContext = it }, ::persistContext, ::commitOwnerMemory)
    private val persistence = ChatSessionPersistence(store, contextStore, archiveMutex, contextMutex, mutable,
        storageReadable = { storageReadable }, contextReadable = { contextReadable }, savedContext = { savedContext })
    private val derivedContext = ChatDerivedContextCoordinator(
        app, viewModelScope,
        onEmbeddingPrepare = { mutable.update { it.copy(responsePhase = "embedding_prepare") } },
        onClearFailure = { mutable.update { it.copy(error = "Indeks memori belum dapat dipadam. Cuba matikan memori semula.") } }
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
    private val inferenceTransport = ChatInferenceTransport(mutable, { savedContext }, { savedContext = it }, ::refreshProviders)
    init {
        runCatching{ProviderTelemetry.initialize(app)}
        NativeInferenceScheduler.configure { NativeResourceGovernor.parallelism(app) }
        viewModelScope.launch {
            try {
                ChatGptTrialOwner.initialize(app)
                val snapshot = withContext(Dispatchers.IO) { store.loadSnapshot() }
                val archive = withContext(Dispatchers.IO){recoverAutonomousMessages(app,snapshot.messages)}
                var canonicalMigrationPending=false
                try {
                    val stored=withContext(Dispatchers.IO) { contextStore.load() }
                    savedContext=AksaraContinuousLearning.restore(stored)
                    canonicalMigrationPending=stored.memoryNotes!=savedContext.memoryNotes||stored.learning.factStamps!=savedContext.learning.factStamps
                }
                catch (e: CancellationException) { throw e }
                catch (_: Exception) {
                    contextReadable = false
                    savedContext=SavedConversationContext(memoryEnabled=false)
                    mutable.update { it.copy(error = "Tetapan konteks tersulit tidak dapat dibaca. Fail asal dikekalkan.") }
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
                    catch(_:Exception){mutable.update{it.copy(error="Ringkasan sesi lama belum dapat dipadam daripada storan.")}}
                }
                // Retry derived-index erasure after an interrupted opt-out. Do
                // not touch unreadable canonical encrypted memory on startup.
                if(contextReadable && !savedContext.memoryEnabled) {
                    try { clearDerivedContext() }
                    catch(e:CancellationException){throw e}
                    catch(_:Exception){mutable.update{it.copy(error="Indeks memori belum dapat dipadam. Cuba lagi.")}}
                }
                val drafts=try { withContext(Dispatchers.IO) { pendingStore.load() } } catch(e:CancellationException){throw e} catch(_:Exception) {
                    pendingReadable=false
                    mutable.update{it.copy(error="Draf tersulit tidak dapat dibaca. Fail asal dikekalkan.")}
                    emptyList()
                }
                val workspace=workspaceCheckpoint.restore()
                val restored=workspace?.let{saved->groupSessions(archive,snapshot.sessionStarts).firstOrNull{it.startId==saved.sessionId}?.messages}.orEmpty()
                val acceptedWorkspace=workspace?.takeIf{it.matches(restored,archive)}
                mutable.update { it.copy(archive = archive, sessionStarts = snapshot.sessionStarts, loaded = true,
                    messages=restored,restoredWorkspace=acceptedWorkspace,
                    memoryEnabled = savedContext.memoryEnabled && contextReadable, memoryNotes = if(contextReadable)savedContext.memoryNotes else "",
                    learning=AksaraContinuousLearning.snapshot(savedContext),
                    personalGoals=if(contextReadable&&savedContext.memoryEnabled)savedContext.personalGoals else emptyList(),
                    pendingDrafts = drafts) }
                if(archive!=snapshot.messages)persistArchive()
                scheduleDeferredMemory()
                if(acceptedWorkspace!=null&&(restored.isNotEmpty()||acceptedWorkspace.draft.isNotBlank())){
                    NativeRuntimeBus.publishNotice(if(restored.lastOrNull()?.incomplete==true)WorkspaceNoticeKind.RESPONSE_RECOVERED else WorkspaceNoticeKind.SESSION_RESTORED)
                }
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) {
                storageReadable = false
                mutable.update { it.copy(error = "Sesi tersimpan belum dapat dibaca. Fail asal dikekalkan.", loaded = true) }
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
                    try{persistArchive()}catch(e:CancellationException){throw e}catch(_:Exception){mutable.update{it.copy(error="Hasil Autonomous tersedia tetapi sesi belum disimpan.")}}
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
    }
    fun setMode(mode: String) { if(!archiveMutation&&!state.value.busy&&mode in listOf("cahaya","adaptive","gelap")) { thinkingPrefs.edit().putString("mode",mode).apply(); mutable.update { it.copy(mode = mode) } } }
    private suspend fun ensureUnifiedContextEngine(): UnifiedContextEngine? = derivedContext.ensureUnifiedContextEngine()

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
            catch (_: Exception) { mutable.update { it.copy(error = "Transkrip suara belum berjaya disimpan. Teks kekal di skrin.") };return@launch }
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
                    catch(_:Exception){mutable.update{it.copy(error="Gagal menyimpan memori suara.")}}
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
    private fun saraProjectReceipt(step:String,status:String){
        if(step.startsWith("autonomous.native.")&&status=="running"&&
            getApplication<Application>().getSystemService(android.net.ConnectivityManager::class.java)?.let{it.activeNetwork==null}==true)
            showSaraReceipt("sara.di.offline.local",2_000L)
        if(step=="autonomous.queue.offline"&&status=="running")showSaraReceipt("sara.di.offline.confirmed",2_000L)
        if(step=="autonomous.project.dependency"&&status=="blocked")showSaraReceipt("sara.di.autonomous.blocked")
        if(status!="returned")return
        when(step){
            "autonomous.queue.network"->showSaraReceipt("sara.di.recovery.confirmed")
            "autonomous.project.resume"->showSaraReceipt("sara.di.continuity.resume")
            "autonomous.project.checkpoint"->showSaraReceipt("sara.di.continuity.checkpoint",2_000L)
        }
    }
    private fun showSaraProjectCompletion(tools:Map<String,String>,success:Boolean){
        if(!success)return
        when{
            tools["autonomous.project.bundle"]=="partial"||tools["autonomous.project.bundle"]=="returned"&&tools["autonomous.download"]=="unavailable"->showSaraReceipt("sara.di.completion.partial")
            tools["autonomous.project.bundle"]=="returned"->showSaraReceipt("sara.di.completion.success")
        }
    }
    internal fun publishSaraDocumentFailure(){
        showSaraReceipt("sara.di.document.unreadable")
    }
    private fun showSaraReceipt(id:String,duration:Long=5_000L){
        mutable.update{it.copy(saraReceiptId=id,saraReceiptUntilElapsedMs=AksaraMonotonicClock.nowMillis()+duration)}
    }
    private fun saraExperienceSelected()=my.aksara.nativeapp.core.design.AksaraThemeState.experience==my.aksara.nativeapp.core.design.AksaraExperience.SARA
    fun setMemory(enabled: Boolean, notes: String) = setMemoryInternal(enabled,notes,false)
    internal fun clearMemory() = setMemoryInternal(false,"",true)
    private fun setMemoryInternal(enabled:Boolean,notes:String,clearGoals:Boolean) {
        if (!state.value.loaded || !contextReadable || state.value.busy || archiveMutation) {
            mutable.update { it.copy(error = "Tetapan memori belum boleh disimpan. Fail asal dikekalkan.") }
            return
        }
        if(enabled&&!AksaraContinuousLearning.canRepresentNotes(notes)){
            mutable.update{it.copy(error="Rekod kemahiran tidak dapat diwakili tanpa kehilangan maklumat.")}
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
            personalGoals=if(clearGoals)emptyList() else savedContext.personalGoals,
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
        val receiptOwner=state.value.messages.lastOrNull()?.id
        val receiptKind=if(!saraExperienceSelected())null else when{
            clearGoals&&(beforeMemoryEdit.personalGoals.isNotEmpty()||beforeMemoryEdit.memoryNotes.isNotBlank())->"delete"
            beforeMemoryEdit.memoryNotes==pendingMemoryEdit.memoryNotes->null
            pendingMemoryEdit.memoryNotes.isBlank()->"delete"
            beforeMemoryEdit.memoryNotes.isBlank()->"save"
            else->"correct"
        }
        receiptKind?.let{showSaraReceipt("sara.di.memory_write."+it+"_pending",60_000L)}
        mutable.update { it.copy(memoryEnabled = enabled, memoryNotes = savedContext.memoryNotes,
            personalGoals=if(enabled)savedContext.personalGoals else emptyList(),goalStatus="",
            learning=AksaraContinuousLearning.snapshot(savedContext),
            summaryStatus=if(beforeMemoryEdit.summary.isNotBlank()&&savedContext.summary.isBlank())"not_requested" else it.summaryStatus) }
        viewModelScope.launch {
            try {
                persistContext()
                if (beforeMemoryEdit.memoryNotes != pendingMemoryEdit.memoryNotes) derivedContext.ownerMemoryChanged(beforeMemoryEdit.memoryNotes,pendingMemoryEdit.memoryNotes)
                if(savedContext==pendingMemoryEdit&&!state.value.busy&&receiptOwner==state.value.messages.lastOrNull()?.id)receiptKind?.let{showSaraReceipt("sara.di.memory_write."+it+"_confirmed")}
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
                        personalGoals=if(beforeMemoryEdit.memoryEnabled)beforeMemoryEdit.personalGoals else emptyList(),goalStatus="",
                        learning = AksaraContinuousLearning.snapshot(beforeMemoryEdit),
                        summaryStatus = beforeSummaryStatus,
                        error = "Gagal menyimpan nota memori. Cuba lagi.") }
                    if(receiptKind!=null&&!state.value.busy&&receiptOwner==state.value.messages.lastOrNull()?.id)showSaraReceipt(if(receiptKind=="save")"sara.di.memory_write.save_failed" else "sara.di.errors.generic")
                }
            }
        }
    }
    /** Explicit local Tell Me consent; the canonical notes and fact stamps remain authoritative. */
    internal suspend fun saveSaraDiscovery(answers:List<SaraDiscoveryAnswer>):Boolean = withContext(Dispatchers.Main.immediate) {
        if(!state.value.loaded||state.value.busy||requestJob?.isActive==true||archiveMutation||!contextReadable||!storageReadable||!savedContext.memoryEnabled||!SaraDiscoveryPolicy.canSave(answers))return@withContext false
        archiveMutation=true
        try {
            val before=savedContext
            if(!contextReadable||!before.memoryEnabled)return@withContext false
            val learned=AksaraMemoryProfile.learnDiscovery(before.memoryNotes,answers)?:return@withContext false
            if(!AksaraContinuousLearning.canRepresentNotes(learned))return@withContext false
            if(learned==before.memoryNotes)return@withContext true
            val next=AksaraContinuousLearning.sync(AksaraContinuousLearning.stampFactChanges(before,learned),"owner")
            showSaraReceipt("sara.di.memory_write.save_pending",60_000L)
            commitOwnerMemory(before,next)
            showSaraReceipt("sara.di.memory_write.save_confirmed")
            derivedContext.ownerMemoryChanged(before.memoryNotes,next.memoryNotes)
            true
        }catch(e:CancellationException){throw e}catch(_:Exception){showSaraReceipt("sara.di.memory_write.save_failed");false}
        finally{archiveMutation=false}
    }
    internal fun savePersonalGoal(draft:PersonalGoalDraft) = mutatePersonalGoals("saved") { goals ->
        PersonalGoals.save(goals,draft,System.currentTimeMillis())
    }
    internal fun deletePersonalGoal(id:String) = mutatePersonalGoals("deleted") { goals -> PersonalGoals.delete(goals,id) }
    private fun mutatePersonalGoals(success:String,change:(List<PersonalGoal>)->List<PersonalGoal>) {
        if(!state.value.loaded||state.value.busy||requestJob?.isActive==true||archiveMutation||!contextReadable||!storageReadable||!savedContext.memoryEnabled){
            mutable.update{it.copy(goalStatus="unavailable")};return
        }
        archiveMutation=true
        mutable.update{it.copy(goalStatus="saving")}
        viewModelScope.launch {
            try {
                withContext(NonCancellable) {
                    contextMutex.withLock {
                        val before=savedContext
                        check(contextReadable&&before.memoryEnabled)
                        val goals=change(before.personalGoals)
                        val next=before.copy(personalGoals=goals)
                        contextStore.save(next)
                        // Publish only after AtomicFile has committed the encrypted record.
                        savedContext=next
                        mutable.update{it.copy(personalGoals=goals,goalStatus=success)}
                    }
                }
            } catch(e:CancellationException){throw e}
            catch(_:IllegalArgumentException){mutable.update{it.copy(goalStatus="invalid")}}
            catch(_:Exception){mutable.update{it.copy(goalStatus="failed")}}
            finally{archiveMutation=false}
        }
    }
    private fun clearAnswerDiagnostics(value: ChatState) = value.copy(
        saraReceiptId=null,saraReceiptUntilElapsedMs=0L,saraTurn=value.busy&&value.saraTurn,
        dreamingExecutionStatus=null,executionToolNames=emptyMap(),
        lastProvider = "", lastModel = "", lastResearchStatus = "",
        lastToolsUsed = emptyList(), lastEvidenceLevel = "not_checked",
        lastReviewApplied = null, lastRequestMs=null,lastFirstTokenMs=null,lastRetrievalMs=null,lastSemanticMatches=0,lastGraphMatches=0,lastDocumentRetrievalMs=null,lastDocumentChunks=0,lastDocumentSelectedChunks=0,nativeTrace=null
    )
    fun dismissError() { mutable.update { it.copy(error = null,saraReceiptId=null,saraReceiptUntilElapsedMs=0L) } }
    fun restore() { if (!state.value.busy&&!archiveMutation) {
        ambient.state.value?.let{ambient.hide(it.epoch)}
        journeyGeneration++
        activeAttachment=null
        mutable.update { current ->
            val latest = groupSessions(current.archive, current.sessionStarts).maxByOrNull { it.lastAt }
            clearAnswerDiagnostics(current.copy(messages = latest?.messages.orEmpty(), nextJourney=null, resumedFromHistory = false))
        }
    } }
    fun restoreSession(startId: String) {
        if (state.value.busy||archiveMutation) return
        journeyGeneration++
        activeAttachment=null
        val selected = groupSessions(state.value.archive, state.value.sessionStarts)
            .firstOrNull { it.startId == startId } ?: return
        ambient.state.value?.let{ambient.hide(it.epoch)}
        mutable.update { clearAnswerDiagnostics(it.copy(messages = selected.messages,
            nextJourney = null, error = null, resumedFromHistory = true)) }
    }
    fun clearScreen():Boolean {
        if (!state.value.loaded || state.value.busy || archiveMutation) return false
        ambient.state.value?.let{ambient.hide(it.epoch)}
        activeAttachment=null
        journeyGeneration++
        savedContext = savedContext.copy(sessionFirstId = "", summary = "", summarizedThrough = 0, thoughtLedger = emptyList())
        mutable.update { clearAnswerDiagnostics(it.copy(messages = emptyList(),
            summaryStatus = "not_requested", resumedFromHistory = false, nextJourney=null,error=null,saraReceiptId=null,saraReceiptUntilElapsedMs=0L)) }
        viewModelScope.launch { my.aksara.nativeapp.core.concurrency.runCatchingCancellable { persistContext() } }
        return true
    }
    fun refreshProviders(probe:Boolean=false): Job = providerRefresh.refreshProviders(probe)
    fun selectQuote(question:String):Boolean {
        if(!state.value.loaded||state.value.busy||archiveMutation||!storageReadable)return false
        journey(question,quoteOnly=true)
        return true
    }
    fun journey(question:String) = journey(question,quoteOnly=false)
    private fun journey(question: String,quoteOnly:Boolean) {
        if(state.value.busy || !state.value.loaded||archiveMutation)return
        val original=state.value.messages.map{it.id}
        val generation=++journeyGeneration
        val epoch=eraseEpoch
        viewModelScope.launch {
            val rows = try { withContext(Dispatchers.IO) { loadLocalJourneys(getApplication<Application>(),BuildConfig.CORTEX_PREVIEW) } }
            catch(e:CancellationException){throw e}
            catch(_:Exception){mutable.update{it.copy(error="Local Journey tidak dapat dibaca.")};return@launch}
            val questions = rows.map { it.question }
            if(quoteOnly){
                val quote=rows.firstOrNull{it.group=="philosophy"&&it.question==question}?:return@launch
                if(state.value.busy||archiveMutation||epoch!=eraseEpoch||generation!=journeyGeneration||state.value.messages.map{it.id}!=original)return@launch
                val prior=state.value.messages
                val message=Message(UUID.randomUUID().toString(),"assistant",quote.answer,provider="aksara_local",model="local-philosophy-quote")
                mutable.update{it.copy(messages=prior+message,sessionStarts=if(prior.isEmpty())(it.sessionStarts+message.id).distinct() else it.sessionStarts,resumedFromHistory=false,nextJourney=null)}
                try{persistArchive()}catch(e:CancellationException){throw e}catch(_:Exception){mutable.update{it.copy(error="Quote belum berjaya disimpan.")}}
                return@launch
            }
            val corrected = LocalReasoningEngine.correctionQuery(question)
            val previousUser = state.value.messages.lastOrNull { it.role == "user" }?.text
            val contextual = LocalReasoningEngine.contextualQuery(question, previousUser)
            val lookupQuestion = corrected ?: contextual ?: question
            val exact=questions.indexOfFirst{it.equals(question.trim(),ignoreCase=true)}.takeIf{it>=0}
            val direct = exact ?: LocalJourneyMatcher.match(lookupQuestion, questions)
            val priorAssistant = state.value.messages.lastOrNull { it.role == "assistant" }?.text.orEmpty()
            val selectedOption = if (direct == null) LocalJourneyMatcher.followUpChoice(question, priorAssistant) else null
            val i = direct ?: selectedOption?.let { LocalJourneyMatcher.match(it, questions) }
            val knowledge = if (i == null) runCatchingCancellable {
                withContext(Dispatchers.IO) {
                    val json = getApplication<Application>().assets.open(if(BuildConfig.CORTEX_PREVIEW) "cortex-local-knowledge.json" else "aksara_local_knowledge_v2.json")
                        .bufferedReader().use { it.readText() }
                    LocalKnowledgeEngine.retrieve(lookupQuestion, json)
                }
            }.getOrNull() else null
            if (i == null && knowledge == null) return@launch
            val row = i?.let { rows[it] }
            val answer = row?.answer ?: knowledge!!.answer
            if(state.value.busy||archiveMutation||epoch!=eraseEpoch||generation!=journeyGeneration||state.value.messages.map{it.id}!=original)return@launch
            val prior=state.value.messages
            val user=Message(UUID.randomUUID().toString(),"user",row?.question ?: question)
            val messages=prior+user+Message(UUID.randomUUID().toString(),"assistant",answer,provider="aksara_local")
            ambient.state.value?.let{ambient.consume(it.epoch)}
            mutable.update {it.copy(messages=messages,
                sessionStarts=if(prior.isEmpty()) (it.sessionStarts+user.id).distinct() else it.sessionStarts,
                resumedFromHistory=false,
                nextJourney=i?.let { localJourneyNext(rows,it) })}
            if(storageReadable)try{persistArchive()}catch(_:Exception){mutable.update{it.copy(error="Sesi belum berjaya disimpan.")}}
        }
    }
    fun showTaskQueueStatus(displayQuestion:String):Boolean = send(SARA_TASK_STATUS_COMMAND,displayQuestion=displayQuestion)

    fun send(rawQuestion: String, documentText: String = "", documentName: String = "", media: JSONArray? = null,
             uploadedFiles: JSONArray? = null, attachmentNames: List<String> = emptyList(), pluginContext:String = "", ambientContext:String = "", forceLocal:Boolean = false, attachmentSharing:Boolean = false, displayQuestion:String?=null, replaySara:Boolean?=null, selectedSkillIds:List<String> = emptyList(), replayMode:String?=null): Boolean {
        val requestMode=replayMode?.takeIf{it in setOf("cahaya","adaptive","gelap")}?:state.value.mode
        val webSearchEnabled=ChatWebSearchPreference.enabled()
        val question = SaraPersonalAssistant.route(rawQuestion) ?: rawQuestion
        if (SaraPersonalAssistant.requested(rawQuestion) && !SaraPersonalAssistant.isSara(question)) {
            if(state.value.busy)return false
            if(rawQuestion.trim().equals("/sara",true))showSaraReceipt("sara.di.intent.ambiguity")
            mutable.update { it.copy(error = "Gunakan /sara diikuti permintaan untuk memulakan giliran Sara.") }
            return false
        }
        val saraTurn = SaraPersonalAssistant.admittedIdentity(question, my.aksara.nativeapp.core.design.AksaraThemeState.experience == my.aksara.nativeapp.core.design.AksaraExperience.SARA, replaySara)
        val routeQuestion = SaraPersonalAssistant.request(question)
        if(routeQuestion.isBlank()||archiveMutation||!state.value.loaded)return false
        val hasPlugin=pluginContext.isNotBlank()
        val goalQuery=saraTurn&&SaraGoalQuery.matches(routeQuestion)
        val uploadCount=uploadedFiles?.length()?:0
        val hasAttachment=documentText.isNotBlank()||attachmentNames.isNotEmpty()||(media?.length()?:0)>0||uploadCount>0
        val saraIdentity=saraTurn&&SaraPersonalAssistant.identityQuestion(routeQuestion)&&!hasPlugin&&!hasAttachment
        val nativeDeterministic=NativeExecutionIntent.matches(routeQuestion)
        // Experience only selects persona; never silently switch a private local request to cloud.
        val localOnly=LocalChatRoute.requiresLocal(forceLocal,LocalChatRoute.requested(routeQuestion),
            LocalModelUiCatalog.selectedForChat(getApplication<Application>()))
        TurnAdmission.rejection(TurnAdmission.Facts(
            pluginContextBytes=pluginContext.toByteArray(Charsets.UTF_8).size,pluginContextLimit=OfficialSkillLibrary.MAX_CONTEXT_BYTES,
            selectedSkillIds=selectedSkillIds,skillIdValid=SkillSelectionJournal::validId,hasPlugin=hasPlugin,goalQuery=goalQuery,
            hasAttachment=hasAttachment,hasUploads=uploadCount>0,nativeDeterministic=nativeDeterministic,localOnly=localOnly,
            localQuestionBlank=localOnly&&LocalChatRoute.question(routeQuestion).isBlank(),
            runtimeCommand=AutonomousCore.isRequest(routeQuestion)||routeQuestion.trim().startsWith("/agent",true)||
                routeQuestion.trim().startsWith("/umum",true)||AutonomousCore.isLegacy(routeQuestion)))?.let{message->
            mutable.update{it.copy(error=message)};return false
        }
        if(!localOnly&&AutonomousTaskQueue.isControl(routeQuestion)&&AutonomousMediaService.activeId()!=null&&documentText.isBlank()&&attachmentNames.isEmpty()&&(media?.length()?:0)==0&&(uploadedFiles?.length()?:0)==0){
            val app=getApplication<Application>()
            val q=routeQuestion.trim()
            if(q.equals("/agent stop",true)){
                val stopped=AutonomousMediaService.stop(app)
                mutable.update{it.copy(error=if(stopped)"Stop dihantar kepada runtime." else "Tiada tugasan aktif.")}
                return stopped
            }
            viewModelScope.launch{
                val notice=try{withContext(Dispatchers.IO){when{
                    q.startsWith("/agent queue add:",true)->AutonomousMediaService.appendQueue(app,q.substringAfter(":")).toString()+" tugasan ditambah ke queue."
                    q.equals("/agent pause",true)->if(AutonomousMediaService.pauseQueue(true))"Queue dijeda selepas tugasan aktif." else "Tiada queue aktif."
                    q.equals("/agent continue",true)->if(AutonomousMediaService.pauseQueue(false))"Queue disambung." else "Tiada queue aktif."
                    else->AutonomousTaskQueue.status(app).take(350)
                }}}catch(e:CancellationException){throw e}catch(e:Exception){e.message?.take(200)?:"Arahan queue gagal."}
                mutable.update{it.copy(error=notice)}
            }
            return true
        }
        if (state.value.busy || deviceLink.commandActive) return false
        deferredMemoryJob?.cancel()
        deferredMemoryJob=null
        deferredTurnMaintenance=null
        if(!localOnly && !hasPlugin && handleLinkCommand(routeQuestion))return true
        val publicPrefix=Regex("^/umum(?:\\s+|$)",RegexOption.IGNORE_CASE).find(routeQuestion.trim())
        val publicOnly=publicPrefix!=null
        val publicQuestion=if(publicPrefix!=null)routeQuestion.trim().substring(publicPrefix.range.last+1).trim()else routeQuestion
        if(publicOnly && (publicQuestion.isBlank() || hasPlugin || documentText.isNotBlank() || attachmentNames.isNotEmpty() || (media?.length() ?: 0)>0 || (uploadedFiles?.length() ?: 0)>0)) {
            mutable.update { it.copy(error="/umum hanya menerima satu soalan teks tanpa lampiran.") }
            return false
        }
        val planSelected=ChatGptTrialOwner.routeSelected
        val previous = state.value.messages
        val newAttachment = attachmentNames.isNotEmpty() ||
            documentText.isNotBlank() || (media?.length() ?: 0)>0 || (uploadedFiles?.length() ?: 0)>0
        val now = System.currentTimeMillis()
        val historicalNames = previous.asReversed().firstOrNull { it.role=="user" && it.text.contains("[Lampiran: ") }
            ?.text?.substringAfter("[Lampiran: ")?.substringBefore("]")?.split(", ") ?: emptyList()
        val available = activeAttachment
        val immediateAttachment = previous.lastOrNull { it.role=="user" }?.text?.contains("[Lampiran: ")==true
        val usesOld = !localOnly && !nativeDeterministic && !publicOnly && !newAttachment &&
            (available?.let { AttachmentContinuity.shouldReuse(routeQuestion,it.names,immediateAttachment) } == true ||
                (available==null && AttachmentContinuity.explicitReference(routeQuestion,historicalNames)))
        if (usesOld && available==null) {
            mutable.update { it.copy(error="Rujukan lampiran terdahulu tidak lagi tersedia selepas sesi dimuat semula. Muat naik fail asal sekali lagi supaya AI dapat membacanya.") }
            return false
        }
        if (usesOld && available!=null && !AttachmentContinuity.receiptValid(available,now)) {
            activeAttachment=null
            mutable.update { it.copy(error="Resit Gemini Files sudah menghampiri tamat tempoh. Muat naik semula fail sebelum meneruskan analisis.") }
            return false
        }
        val effective = if(newAttachment) ActiveAttachment(
            names=attachmentNames,documentText=documentText,documentName=documentName,
            mediaJson=(media?:JSONArray()).toString(),receiptsJson=(uploadedFiles?:JSONArray()).toString(),
            sinceMs=now,sharingAuthorized=attachmentSharing) else if(usesOld) available else null
        if(hasPlugin && (effective?.documentText ?: documentText).length + pluginContext.length > 250_000) {
            mutable.update{it.copy(error="Gabungan dokumen dan plugin melebihi bajet konteks.")};return false
        }
        val note = if(newAttachment) "\n\n[Lampiran: "+AttachmentContinuity.manifest(attachmentNames)+"]" else ""
        val privateModel=if(goalQuery)SaraGoalQuery.MODEL else if(nativeDeterministic)NativeExecutionIntent.MODEL else if(localOnly)LocalChatRoute.MODEL else null
        val inheritedMcpQuestion=if(!saraTurn&&!localOnly&&!nativeDeterministic&&!publicOnly&&effective==null&&!hasPlugin)
            if(McpChatTools.resumeIntent(routeQuestion))McpChatTools.resumeRead(previous)
            else if(McpChatTools.explicitProjectReference(routeQuestion))
                McpChatTools.archivedProjectFollowup(routeQuestion,state.value.archive,
                    savedContext.memoryEnabled&&contextReadable&&storageReadable)
            else McpChatTools.scopedFollowup(routeQuestion,previous) else null
        val nativeMcpComposition=if(!saraTurn&&!localOnly&&!nativeDeterministic&&!publicOnly)
            McpChatTools.nativeComposition(routeQuestion) else null
        val mcpQuestion=inheritedMcpQuestion?:nativeMcpComposition?.connectorQuestion?:routeQuestion
        val resumeMcp=!saraTurn&&!localOnly&&!nativeDeterministic&&!publicOnly&&McpChatTools.resumeIntent(routeQuestion)
        val explicitMcp = !localOnly && !nativeDeterministic && !publicOnly && McpChatTools.explicitRequest(mcpQuestion)||resumeMcp
        val mcpAttachment=effective?.takeIf{!saraTurn&&
            McpChatTools.explicitAttachmentEligible(mcpQuestion,explicitMcp,it)}
        val user = Message(UUID.randomUUID().toString(), "user", (displayQuestion?.takeIf{it.isNotBlank()}?:question)+note,
            provider=if(privateModel!=null)"aksara_local" else null,model=privateModel,
            routingMode=requestMode,
            researchStatus=if(explicitMcp&&(McpChatTools.explicitPrivateRequest(mcpQuestion)||nativeMcpComposition!=null||hasPlugin||effective!=null||resumeMcp))"mcp_private_request" else null, saraExperience=saraTurn,
            selectedSkillIds=if(hasPlugin)selectedSkillIds else emptyList(),selectedSkillDigest=if(hasPlugin)OfficialSkillLibrary.contextDigest(pluginContext) else null)
        val assistant = Message(UUID.randomUUID().toString(), "assistant", "", incomplete = true,
            provider = if(privateModel!=null) "aksara_local" else null, model = privateModel)
        val acceptedAmbient=if(!goalQuery&&!saraIdentity&&!localOnly&&!publicOnly&&effective==null&&!hasPlugin&&documentText.isBlank()&&
            !routeQuestion.trimStart().startsWith("/")&&!NativeSemanticRetrieval.isPrivate(routeQuestion))ambientContext.take(1200).trim()else ""
        ambient.rememberReply(user.id,acceptedAmbient)
        ambient.state.value?.let{ambient.consume(it.epoch)}
        val requestId = UUID.randomUUID().toString()
        activeRequestId = requestId
        val requestAcceptedAt = AksaraMonotonicClock.nowMillis()
        if (newAttachment) activeAttachment=effective?.copy(retryUserId=user.id)
        mutable.update { clearAnswerDiagnostics(it.copy(messages = previous + user + assistant,
            sessionStarts = if (previous.isEmpty()) (it.sessionStarts + user.id).distinct() else it.sessionStarts,
            resumedFromHistory = false, busy = true, saraTurn = saraTurn, responsePhase = "saving", operationStartedElapsedMs=requestAcceptedAt, executionTools=emptyMap(),
            error = null, nextJourney = null,saraReceiptId=null,saraReceiptUntilElapsedMs=0L)) }
        sentUndoMutable.value=if(!goalQuery&&!saraIdentity&&!nativeDeterministic&&!localOnly&&!publicOnly&&!hasPlugin&&effective==null&&
            !routeQuestion.trimStart().startsWith("/")&&!AutonomousCore.isRequest(routeQuestion)&&!AutonomousCore.isLegacy(routeQuestion))
            SentTurnUndo(requestId,user.id,assistant.id,android.os.SystemClock.elapsedRealtime()+6_000L) else null
        val backgroundChat=!goalQuery&&!saraIdentity&&!AutonomousCore.isRequest(routeQuestion)&&!AutonomousCore.isLegacy(routeQuestion)
        if(backgroundChat)ChatForegroundService.start(getApplication<Application>(),requestId)
        requestJob = viewModelScope.launch(start = CoroutineStart.UNDISPATCHED) {
            // Every delta remains recoverable; only UI publishes are batched to frames.
            val pending = ChatStreamCoordinator(mutable, assistant.id,
                streamInterval = { NativeResourceGovernor.streamInterval(getApplication<Application>()) },
                isCurrentRequest = { activeRequestId == requestId },
                saveCheckpoint = { current -> archiveMutex.withLock { check(storageReadable); store.saveStreamingCheckpoint(current) } })
            var renderer: Job? = null
            var checkpoint: Job? = null
            var inferenceStarted = android.os.SystemClock.elapsedRealtime()
            var pendingOwnerSynthesis: String? = null
            var pendingInlineProposal: String? = null
            try {
                // Persist the user's prompt before any summarization or inference.
                // Cancellation, process death or upstream failure must not erase this turn.
                if (!storageReadable) throw java.io.IOException("Sesi asal tidak dapat dibaca. Mesej kekal di skrin; permintaan belum dihantar.")
                try {
                    withContext(NonCancellable) {
                        persistArchive()
                    }
                } catch (e: CancellationException) { throw e }
                catch (e: Exception) {
                    throw java.io.IOException("Simpanan awal gagal. Mesej kekal di skrin; permintaan belum dihantar.", e)
                }
                if (activeRequestId == requestId)
                    mutable.update { it.copy(responsePhase = "context") }
                if(goalQuery||saraIdentity){
                    ensureActive()
                    val model=if(goalQuery)SaraGoalQuery.MODEL else "sara-local-identity-v1"
                    val reply=if(goalQuery){
                        val enabled=contextReadable&&savedContext.memoryEnabled
                        SaraGoalQuery.render(routeQuestion,enabled,if(enabled)savedContext.personalGoals else emptyList())
                    }else{
                        val catalogue=withContext(Dispatchers.IO){SaraContentCatalog.read(getApplication<Application>(),"02_fixed_identity")}
                        val english=SaraPersonalAssistant.englishIdentity(routeQuestion)
                        val ids=if(contextReadable&&savedContext.memoryEnabled)listOf("persona.intro","persona.body","persona.closing") else listOf("persona.intro","persona.closing")
                        ids.map{SaraContentCatalog.entry(catalogue,"sara.fixed."+it,english)}.filter{it.isNotBlank()}.joinToString("\n\n")
                            .ifBlank{if(english)"I'm Sara, Aksara's personal assistant." else "Saya Sara, pembantu peribadi Aksara."}
                    }
                    ensureActive()
                    if(activeRequestId!=requestId)return@launch
                    mutable.update{v->v.copy(messages=v.messages.map{if(it.id==assistant.id)it.copy(text=reply,incomplete=false,provider="aksara_local",model=model)else it},
                        lastProvider="aksara_local",lastModel=model,completedRequests=v.completedRequests+1,responsePhase="finalizing")}
                    return@launch
                }
                if(nativeDeterministic){
                    observedAutonomousId=assistant.id
                    val ctx=getApplication<Application>()
                    val progress:(String,String)->Unit={step,status->
                        if(activeRequestId==requestId){
                            val changed=state.value.executionTools[step]!=status
                            mutable.update{it.copy(executionTools=it.executionTools+(step to status))}
                            if(saraTurn&&changed&&state.value.saraReceiptId!="sara.di.cancellation.requested")saraProjectReceipt(step,status)
                        }
                    }
                    mutable.update{it.copy(responsePhase="native_tool",executionTools=mapOf("autonomous.plan" to "queued"))}
                    val result=ChatAutonomousTurnRunner.run(ctx,api,assistant.id,routeQuestion,false,effective,documentText,
                        hasInlineMediaOrUploads=(media?.length()?:0)>0||(uploadedFiles?.length()?:0)>0,
                        progress=progress,markUnavailable={
                            if(activeRequestId==requestId)mutable.update{v->v.copy(executionTools=v.executionTools.mapValues{(_,status)->if(status in setOf("queued","running"))"unavailable" else status})}
                        })
                    ensureActive()
                    if(activeRequestId!=requestId)return@launch
                    if(saraTurn)showSaraProjectCompletion(state.value.executionTools,result.success)
                    mutable.update{v->v.copy(messages=v.messages.map{if(it.id==assistant.id)it.copy(text=result.text,incomplete=false,provider="aksara_local",model=NativeExecutionIntent.MODEL,researchStatus=if(result.success)"native_observation" else "native_unavailable",toolsUsed=if(result.responseTool=="autonomous.artifact"&&!result.success)emptyList() else listOf(result.responseTool))else it},lastProvider="aksara_local",lastModel=NativeExecutionIntent.MODEL,completedRequests=v.completedRequests+(if(result.success)1 else 0),failedRequests=v.failedRequests+(if(result.success)0 else 1),error=null,responsePhase="finalizing")}
                    return@launch
                }
                suspend fun runMcp(api:ChatApi,personalSession:PersonalInferenceSession?,personalRoutePresent:Boolean,eligible:Boolean,explicit:Boolean,namedRegistrationRequested:Boolean=false):Boolean {
                    // A currently activated catalogue model may attempt explicit MCP. Only a
                    // validated function response can authorize the next approval prompt.
                    val attemptPlan=explicit&&!saraTurn&&ChatGptTrialOwner.enabled&&
                        ChatGptTrialOwner.session?.models?.any{it.slug==ChatGptTrialOwner.chosen}==true
                    val planMcp=planSelected&&ChatGptPlanRouting.capability(ChatGptTrialOwner.chosen,"function_calling",ChatGptTrialOwner.session?.models?.firstOrNull{it.slug==ChatGptTrialOwner.chosen}?.capabilities.orEmpty(),attemptPlan)&&ChatGptTrialOwner.blocked.isBlank()&&personalSession==null&&
                        !personalRoutePresent
                    val connectorResult = if(resumeMcp&&inheritedMcpQuestion==null)
                        ChatEvent.Done("No partial GitHub read can be resumed safely. Name the repository and request a fresh read.","aksara_local",emptyList(),model="mcp-native",researchStatus="mcp_unavailable")
                    else if(eligible&&!saraTurn&&McpChatTools.recoveryIntent(mcpQuestion))
                        McpChatTools.recoveryReport(previous,storageReadable)
                    else if(!eligible) ChatEvent.Done("Connector requires Native Core and authorized context. Use bounded text or up to three inline JPEG, PNG or WebP images without remote files. No data sent.","aksara_local",emptyList(),model="mcp-native",researchStatus="mcp_unavailable") else McpChatTools.run(getApplication<Application>(), api, mcpQuestion,
                        inheritedRepository=inheritedMcpQuestion!=null,namedRegistrationRequested=namedRegistrationRequested,
                        checkpointWrite = { receipt -> checkpointConnectorWrite(requestId,assistant.id,receipt) },
                        skillContext = if(explicit&&!saraTurn)pluginContext else "",
                        selectedSkillIds=if(explicit&&!saraTurn)selectedSkillIds else emptyList(),
                        attachment=if(explicit&&!saraTurn)mcpAttachment else null,
                        approve = { proposal -> if(activeRequestId==requestId)awaitMcpApproval(proposal) else false },
                        sara = saraTurn,
                        planSelection = if(planMcp) ChatGptTrialOwner.mcpSelector(if(explicit&&!saraTurn)mcpAttachment else null) else null,
                        planRequired = planSelected && personalSession == null && !personalRoutePresent,
                        planRecipient = if(planMcp) ChatGptTrialOwner.session?.let { "ChatGPT (Codex) · "+it.registrationLabel()+" · "+ChatGptTrialOwner.chosen } else null,
                        onToolIdentity = { id, server, tool ->
                            if(activeRequestId==requestId)mutable.update{it.copy(executionToolNames=it.executionToolNames+(id to (server to tool)))}
                        },
                        progress = { tool, status ->
                            if (activeRequestId == requestId) mutable.update { it.copy(responsePhase = "native_tool", executionTools = it.executionTools + (tool to status)) }
                        })
                    val mcpResult=if(eligible&&connectorResult!=null&&nativeMcpComposition!=null)
                        McpChatTools.composeNative(connectorResult,nativeMcpComposition){ request ->
                            nativeBridge.execute(request){tool,status->
                                if(activeRequestId==requestId)mutable.update{it.copy(responsePhase="native_tool",executionTools=it.executionTools+(tool to status))}
                            }
                        } else connectorResult
                    if (mcpResult != null) {
                        ensureActive()
                        if (activeRequestId != requestId) return true
                        val success = McpChatTools.completed(mcpResult)
                        mutable.update { v -> v.copy(messages = v.messages.map {
                            if (it.id == user.id && mcpResult.researchStatus in setOf("mcp_private_result", "mcp_private_partial"))
                                it.copy(researchStatus = "mcp_private_request")
                            else if (it.id == assistant.id) it.copy(text = mcpResult.reply, incomplete = false,
                                provider = mcpResult.provider, model = mcpResult.model,
                                researchStatus = mcpResult.researchStatus, toolsUsed = mcpResult.toolsUsed,
                                evidenceLevel = mcpResult.evidenceLevel, providerUsage=mcpResult.usage,
                                connectorRepository=McpChatTools.githubReceipt(mcpResult,mcpQuestion)) else it
                        }, lastProvider = mcpResult.provider, lastModel = mcpResult.model,
                            lastResearchStatus = mcpResult.researchStatus, lastToolsUsed = mcpResult.toolsUsed,
                            lastEvidenceLevel = mcpResult.evidenceLevel,
                            completedRequests = v.completedRequests + if (success) 1 else 0,
                            failedRequests = v.failedRequests + if (success) 0 else 1, responsePhase = "finalizing") }
                        return true
                    }
                    return false
                }
                val offline=getApplication<Application>().getSystemService(android.net.ConnectivityManager::class.java)?.let{cm->
                    cm.getNetworkCapabilities(cm.activeNetwork)?.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_VALIDATED)!=true}?:true
                // Ordinary online chat uses the model's typed proposal on both transports. Keep isolated,
                // attachment, recovery and scoped repository exchanges on their existing consent paths.
                val semanticChat=!offline&&!saraTurn&&!planSelected&&!localOnly&&!nativeDeterministic&&!publicOnly&&
                    effective==null&&!hasPlugin&&documentText.isBlank()&&!routeQuestion.trimStart().startsWith("/")&&
                    AdaptivePoolConsent.allowed(getApplication<Application>())&&!NativeSemanticRetrieval.isPrivate(routeQuestion)
                val semanticConnector=semanticChat&&inheritedMcpQuestion==null&&nativeMcpComposition==null&&
                    !resumeMcp&&!McpChatTools.recoveryIntent(mcpQuestion)&&!McpChatTools.explicitProjectReference(mcpQuestion)&&
                    McpChatTools.requestAdmission(mcpQuestion,true)==McpChatTools.RequestAdmission.PROCEED
                val namedMcp=!semanticConnector&&!explicitMcp&&!localOnly&&!nativeDeterministic&&!publicOnly&&
                    McpChatTools.registeredIntent(getApplication<Application>(),routeQuestion)==McpChatTools.RegistrationIntent.NAMED
                val eligibleMcp=(effective==null&&documentText.isBlank()||mcpAttachment!=null)&&
                    (!hasPlugin||!saraTurn&&(explicitMcp||namedMcp))
                if(!semanticConnector&&(explicitMcp||namedMcp)){
                    if(namedMcp){
                        mutable.update{v->v.copy(messages=v.messages.map{if(it.id==user.id)it.copy(researchStatus="mcp_private_request")else it})}
                        withContext(NonCancellable){persistArchive()}
                    }
                    val eligible=eligibleMcp
                    val localRecovery=!saraTurn&&(McpChatTools.recoveryIntent(mcpQuestion)||resumeMcp&&inheritedMcpQuestion==null)
                    val selectedPersonal=if(eligible&&!localRecovery)withContext(Dispatchers.IO){PersonalProviderVault(getApplication<Application>()).route(mcpQuestion)}else null
                    val scopedSession=selectedPersonal?.let{(access,credential)->PersonalInferenceSession(getApplication<Application>(),access,credential)}
                    val scopedApi=scopedSession?.let{this@ChatViewModel.api.withPersonal(it)}?:this@ChatViewModel.api
                    if(runMcp(scopedApi,scopedSession,selectedPersonal!=null,eligible,true,namedMcp))return@launch
                    mutable.update{v->v.copy(messages=v.messages.map{if(it.id==assistant.id)it.copy(
                        text="Connector unavailable. No ordinary chat fallback was attempted.",incomplete=false,provider="aksara_local",
                        model="mcp-native",researchStatus="mcp_unavailable")else it},
                        lastProvider="aksara_local",lastModel="mcp-native",lastResearchStatus="mcp_unavailable",
                        failedRequests=v.failedRequests+1,responsePhase="finalizing")}
                    return@launch
                }
                val memoryQuestion=if(localOnly)LocalChatRoute.question(routeQuestion) else routeQuestion
                val semanticMemory=semanticChat&&contextReadable&&savedContext.memoryEnabled&&
                    memoryQuestion.length<=2000&&!NativeSemanticRetrieval.blocksMemory(memoryQuestion)
                val explicitMemorySave=!semanticMemory&&!publicOnly&&effective==null&&documentText.isBlank()&&!hasPlugin&&attachmentNames.isEmpty()&&(media?.length()?:0)==0&&(uploadedFiles?.length()?:0)==0&&AksaraMemoryProfile.isExplicitSave(memoryQuestion)
                val memoryWriteFailed:Boolean
                val capture=captureOwnerMemory(memoryQuestion,user,localOnly,explicitMemorySave,nativeDeterministic,
                    !(semanticMemory&&AksaraMemoryProfile.isExplicitSave(memoryQuestion))&&
                        !publicOnly&&effective==null&&documentText.isBlank()&&!hasPlugin&&attachmentNames.isEmpty()&&
                        (media?.length()?:0)==0&&(uploadedFiles?.length()?:0)==0,
                    providerProposal=if(!localOnly&&explicitMemorySave&&AdaptivePoolConsent.allowed(getApplication<Application>()))
                        { prompt -> interpretMemoryCommand(memoryQuestion,prompt,planSelected) } else null)
                pendingOwnerSynthesis=capture.synthesis
                if(pendingOwnerSynthesis!=null&&activeRequestId==requestId)mutable.update{it.copy(dreamingExecutionStatus="queued")}
                memoryWriteFailed=capture.failed
                if(explicitMemorySave){
                    val expected=AksaraMemoryProfile.learn("",memoryQuestion)
                    val management=AksaraMemoryProfile.isManagementRequest(memoryQuestion)
                    val entries=capture.savedEntries.ifEmpty{expected.lines().filter{it.isNotBlank()}}
                    val saved=capture.receipt&&(management||entries.isNotEmpty()&&entries.all{it in savedContext.memoryNotes.lines()})
                    val reply=when {
                        !contextReadable||!savedContext.memoryEnabled->"Memori tidak tersedia atau dimatikan. Tiada maklumat disimpan."
                        memoryWriteFailed->"Aku belum dapat mengesahkan perubahan memori ini. Tiada pengesahan simpanan diberikan. Semak Memory Summary atau cuba semula."
                        saved&&management->"Perubahan memori disahkan dalam Memory Summary."
                        saved->"Disimpan dalam memori Aksara:\n"+entries.joinToString("\n"){it.substringAfter("] ").replace(" => ",": ")}+"\nButiran ini disahkan dalam memori setempat."
                        else->"Maklumat ini belum disimpan. Gunakan arahan ingatan yang jelas dan maklumat bukan sensitif; maklumat yang tidak disokong tidak disimpan secara automatik."
                    }
                    val model="native-profile-capture-v1"
                    mutable.update{v->v.copy(messages=v.messages.map{if(it.id==assistant.id)it.copy(text=reply,incomplete=false,provider="aksara_local",model=model)else it},lastProvider="aksara_local",lastModel=model,completedRequests=v.completedRequests+(if(saved)1 else 0),
                        failedRequests=v.failedRequests+(if(saved)0 else 1),responsePhase="finalizing")}
                    return@launch
                }
                // Saved notes normally reach the selected model, which understands recall in any wording. The local
                // renderer remains only where notes may not leave the device (local-only route, or Adaptive context off
                // with no personal route), so recall never silently disappears behind a privacy setting, and where no
                // validated network exists, so saved facts stay answerable offline instead of failing at the provider.
                val notesStayLocal=localOnly||offline||!AdaptivePoolConsent.allowed(getApplication<Application>())&&
                    withContext(Dispatchers.IO){runCatching{PersonalProviderVault(getApplication<Application>()).route(routeQuestion)==null}.getOrDefault(true)}
                val profileRecall=if(notesStayLocal&&!publicOnly&&effective==null&&documentText.isBlank()&&!hasPlugin)
                    AksaraMemoryProfile.recall(if(localOnly)LocalChatRoute.question(routeQuestion) else routeQuestion,savedContext.memoryNotes,savedContext.memoryEnabled&&contextReadable) else null
                if(profileRecall!=null){
                    val model="native-profile-recall-v1"
                    mutable.update{v->v.copy(messages=v.messages.map{if(it.id==assistant.id)it.copy(text=profileRecall,incomplete=false,provider="aksara_local",model=model)else it},
                        lastProvider="aksara_local",lastModel=model,completedRequests=v.completedRequests+1,responsePhase="finalizing")}
                    return@launch
                }
                // Resolve historical intent once, before creating any provider or llama.cpp session.
                val archiveRequest = if (!publicOnly && effective == null && documentText.isBlank() &&
                    !hasPlugin && attachmentNames.isEmpty() && (media?.length() ?: 0) == 0 &&
                    (uploadedFiles?.length() ?: 0) == 0)
                    NativeEpisodicMemory.request(memoryQuestion) else null
                val archiveEnabled = savedContext.memoryEnabled && contextReadable && storageReadable
                var archiveHits: List<NativeEpisodicMemory.Hit>? = null
                suspend fun recall(request: NativeEpisodicMemory.Request): List<NativeEpisodicMemory.Hit> {
                    if (!archiveEnabled || request.topic.isBlank()) return emptyList()
                    archiveHits?.let { return it }
                    mutable.update { it.copy(responsePhase = "recall") }
                    val snapshot = state.value
                    return derivedContext.recallArchive(snapshot.archive, snapshot.sessionStarts,
                        (previous.map { it.id } + user.id + assistant.id).toSet(), request,
                        savedContext.learning.factStamps,onValidation={active->
                            if(activeRequestId==requestId)mutable.update{it.copy(responsePhase=if(active)"recall_validate" else "recall")}
                        }).also { hits->
                         archiveHits=hits
                         if(saraTurn&&hits.isEmpty())showSaraReceipt("sara.di.memory_retrieval.none")
                     }
                }
                // Ordinary owner questions use the existing inference/context pipeline.
                // Only explicit archive requests may return verbatim transcript excerpts.
                // Do not turn an implicit query into permission to export local archive data.
                if (archiveRequest != null && (localOnly || !archiveRequest.cloud)) {
                    val reply = when {
                        !archiveEnabled -> "Memori tidak tersedia."
                        archiveRequest.topic.isBlank() -> "Format: ingat sesi lama: topik"
                        else -> NativeEpisodicMemory.render(recall(archiveRequest.copy(cloud = false)))
                    }
                    val model = "native-episodic-v1"
                    mutable.update { v -> v.copy(messages = v.messages.map {
                        if (it.id == assistant.id) it.copy(text = reply, incomplete = false,
                            provider = "aksara_local", model = model) else it
                    }, lastProvider = "aksara_local", lastModel = model,
                        completedRequests = v.completedRequests + 1, responsePhase = "finalizing") }
                    return@launch
                }
                // Private local inference is dispatched before any transport/session creation,
                // cloud summary, MCP, reflection, public search or device-link processing.
                if(localOnly){
                    val localQuestion=LocalChatRoute.question(routeQuestion)
                    val localPromptQuestion=SaraPersonalAssistant.forInference(localQuestion,saraTurn)
                    var notes=ContextPolicy.selectMemory(savedContext.memoryNotes, localQuestion,
                        savedContext.learning, enabled = savedContext.memoryEnabled && contextReadable,localOnly=true)
                    var localHistory = previous
                    if (savedContext.memoryEnabled && contextReadable && storageReadable &&
                        ContextPolicy.canRankHistory(localQuestion, state.value.archive.size, savedContext.memoryNotes) &&
                        NativeResourceGovernor.allowEmbeddingWork(getApplication<Application>())) {
                        try {
                            val engine = derivedContext.readyEngine()
                            val corpus = state.value.archive.filterNot{it.id==user.id||it.id==assistant.id}
                            val retrieval = engine?.let{derivedContext.retrieveReady(it,previous,corpus,localQuestion,
                                16_000,24,savedContext.learning.factStamps,savedContext.memoryNotes,state.value.sessionStarts)}
                            if(retrieval!=null){
                                localHistory = retrieval.history
                                notes=ContextPolicy.selectMemory(savedContext.memoryNotes,localQuestion,savedContext.learning,
                                    enabled=savedContext.memoryEnabled&&contextReadable,
                                    semanticFactTopics=(retrieval.memoryTopics+ContextPolicy.semanticFactTopics(savedContext.memoryNotes,retrieval.semanticMatches,savedContext.learning.factStamps)).distinct(),localOnly=true)
                            }
                        } catch (e: CancellationException) { throw e }
                        catch (_: Exception) { derivedContext.resetEngine() }
                        catch (_: LinkageError) { derivedContext.resetEngine() }
                    }
                    val promptHistory=ContextPolicy.withoutSupersededPairs(localHistory,savedContext.learning.factStamps)
                    val promptMemoryEnabled=savedContext.memoryEnabled&&contextReadable
                    var admittedNotes=""
                    val promptForContext:(Int)->String={ tokens->
                        if(promptMemoryEnabled)admittedNotes=LocalChatRoute.fittedNotes(notes,localPromptQuestion,tokens)
                        LocalChatRoute.prompt(localPromptQuestion,promptHistory,notes,promptMemoryEnabled,contextTokens=tokens)
                    }
                    renderer=pending.startRenderer(this)
                    checkpoint=pending.startCheckpoint(this)
                    inferenceStarted=android.os.SystemClock.elapsedRealtime()
                    mutable.update{it.copy(responsePhase="local_preparing",lastProvider="aksara_local",lastModel=LocalChatRoute.MODEL)}
                    // Native callback occurs on IO. Serialize delivery on the existing
                    // owning chat coroutine before publishing or persisting a delta.
                    val deltas=kotlinx.coroutines.channels.Channel<String>(kotlinx.coroutines.channels.Channel.UNLIMITED)
                    var localFirstTokenMs:Long?=null
                    val result=coroutineScope {
                        val consumer=launch {
                            for(delta in deltas)if(activeRequestId==requestId){
                                if(localFirstTokenMs==null&&delta.isNotEmpty())
                                    localFirstTokenMs=(AksaraMonotonicClock.nowMillis()-requestAcceptedAt).coerceAtLeast(0L)
                                pending.append(delta)
                                mutable.update{it.copy(responsePhase="streaming")}
                            }
                        }
                        try {
                            NativeInferenceScheduler.run {
                                LocalChatRuntime.generate(getApplication<Application>(),promptForContext,onPhase={phase->
                                    if(activeRequestId==requestId)mutable.update{it.copy(responsePhase=phase)}
                                }){delta->
                                    deltas.trySend(delta)
                                }
                            }
                        } finally {
                            deltas.close()
                            withContext(NonCancellable){
                                consumer.join()
                                // A cancelled consumer may leave accepted bytes in the channel.
                                // Native output is bounded; drain only after the worker has joined.
                                while(true){
                                    val delta=deltas.tryReceive().getOrNull()?:break
                                    if(activeRequestId==requestId)pending.append(delta)
                                }
                            }
                        }
                    }
                    pending.flush()
                    ensureActive()
                    if(activeRequestId!=requestId)return@launch
                    val answer=result.answer
                    if(answer==null){
                        mutable.update{v->v.copy(error=result.error?:"Inferens setempat gagal.",failedRequests=v.failedRequests+1,
                            responsePhase="finalizing",messages=v.messages.map{row->
                                if(row.id==assistant.id)row.copy(failureClass="local_inference")else row
                            })}
                        NativeRuntimeBus.publishNotice(WorkspaceNoticeKind.RESPONSE_INTERRUPTED)
                    }else{
                        val durationMs=(AksaraMonotonicClock.nowMillis()-requestAcceptedAt).coerceAtLeast(0L)
                        val firstTokenMs=LocalChatRoute.validFirstTokenMs(localFirstTokenMs,durationMs)
                        mutable.update{v->v.copy(messages=v.messages.map{if(it.id==assistant.id)
                            it.copy(text=answer,incomplete=false,provider="aksara_local",model=result.modelId?:LocalChatRoute.MODEL,
                                 firstTokenMs=firstTokenMs,durationMs=durationMs,routingMode="On-device",fallbackUsed=false,
                                 evidenceLevel="no_external_evidence")else it},
                            lastProvider="aksara_local",lastModel=result.modelId?:LocalChatRoute.MODEL,
                            lastFirstTokenMs=firstTokenMs,lastRequestMs=durationMs,lastEvidenceLevel="no_external_evidence",completedRequests=v.completedRequests+1,responsePhase="finalizing")}
                        if (answer.isNotBlank()) {
                            contextMaintenance.recordUsage(LocalChatRoute.selectedNotes(admittedNotes))
                            contextMaintenance.reviewLocal(localQuestion, answer, previous, user, assistant)
                        }
                    }
                    return@launch
                }
                // Product self-knowledge, identity and the clock reach the selected model as brain knowledge and a
                // deterministic time line; no phrase table answers in its place.
                // A direct shared calculator invocation is independent of the selected LLM.
                // Do not send history, notes, credentials, attachments or the original prose.
                val calculatorExpression=if(effective==null&&
                    documentText.isBlank()&&!hasPlugin&&attachmentNames.isEmpty()&&(media?.length()?:0)==0&&
                    (uploadedFiles?.length()?:0)==0&&!NativeSemanticRetrieval.isPrivate(routeQuestion))
                    SharedCalculatorIntent.expression(if(publicOnly)publicQuestion else routeQuestion) else null
                if(calculatorExpression!=null){
                    val started=android.os.SystemClock.elapsedRealtime()
                    mutable.update{it.copy(responsePhase="native_tool",executionTools=mapOf("native_calculator" to "running"),
                        nativeTrace=NativeRequestTrace("math","none","math","default","direct",0,0,false,false,0,
                            requestId=requestId,mode=requestMode,audit=mapOf("Transport" to "Shared Gateway calculator")))}
                    val response=try{
                        withTimeoutOrNull(15_000L){api.post(BackendRoutes.CHAT,SharedCalculatorReceipt.request(calculatorExpression))}
                    }catch(e:CancellationException){throw e}catch(_:Exception){null}
                    ensureActive()
                    if(activeRequestId!=requestId)return@launch
                    val verified=SharedCalculatorReceipt.verified(response,calculatorExpression)
                    val observed=verified!=null
                    val reply=if(observed)"Hasil calculator: "+verified+"\n\n*Dikira oleh calculator Aksara Gateway, bukan inferens model.*"
                        else "Calculator Aksara belum dapat mengesahkan hasil. Tiada inferens model atau fallback diminta."
                    val used=if(observed)listOf("native_calculator") else emptyList()
                    val status=if(observed)"native_observation" else "native_unavailable"
                    mutable.update{v->v.copy(messages=v.messages.map{if(it.id==assistant.id)it.copy(text=reply,incomplete=false,
                        provider="aksara_local",model="native-calculator",researchStatus=status,toolsUsed=used,
                        evidenceLevel=if(observed)"native_observation" else "no_external_evidence")else it},
                        lastProvider="aksara_local",lastModel="native-calculator",lastResearchStatus=status,lastToolsUsed=used,
                        lastEvidenceLevel=if(observed)"native_observation" else "no_external_evidence",
                        executionTools=mapOf("native_calculator" to if(observed)"returned" else "unavailable"),
                        lastRequestMs=android.os.SystemClock.elapsedRealtime()-started,
                        nativeTrace=v.nativeTrace?.copy(outcome=if(observed)"done" else "unavailable",provider="aksara_local",
                            model="native-calculator",http=if(observed)200 else null,latencyMs=android.os.SystemClock.elapsedRealtime()-started),
                        completedRequests=v.completedRequests+if(observed)1 else 0,
                        failedRequests=v.failedRequests+if(observed)0 else 1,responsePhase="finalizing")}
                    return@launch
                }
                // Plan is the primary Adaptive cloud route for supported turns, not a replacement
                // for private native actions, local commands, explicit MCP approval or BYOK/Hybrid.
                // Snapshot personal admission once. Adaptive automatic access may be configured
                // without excluding ChatGPT on turns not admitted to the personal provider.
                // Only a user-selected inline image, not a document or cloud receipt,
                // can be passed to a paid reference-media adapter.
                val referenceMedia=effective?.let{attachment->
                    attachment.documentText.isBlank()&&attachment.receiptsJson=="[]"&&
                        runCatching{JSONArray(attachment.mediaJson).let{rows->
                            rows.length()==1&&rows.getJSONObject(0).optString("mimeType") in setOf("image/jpeg","image/png","image/webp")
                        }}.getOrDefault(false)
                }==true
                val referenceAudio=effective?.let{attachment->
                    attachment.documentText.isBlank()&&attachment.receiptsJson=="[]"&&
                        runCatching{JSONArray(attachment.mediaJson).let{rows->
                            rows.length()==1&&rows.getJSONObject(0).optString("mimeType") in setOf("audio/mpeg","audio/wav","audio/x-wav","audio/mp4","audio/x-m4a","audio/ogg","audio/webm","audio/flac")
                        }}.getOrDefault(false)
                }==true
                val personalRoute=if(routeQuestion.trim().startsWith("CAMERA_VISION_SEARCH:",true))null else withContext(Dispatchers.IO){
                    val vault=PersonalProviderVault(getApplication<Application>())
                    if(!publicOnly&&!localOnly&&!hasPlugin&&
                        (referenceMedia||referenceAudio||effective==null&&documentText.isBlank()&&(media?.length()?:0)==0&&(uploadedFiles?.length()?:0)==0))
                        vault.routeWithMediaDiscovery(routeQuestion,referenceMedia,referenceAudio)
                    else vault.route(if(publicOnly)publicQuestion else routeQuestion,referenceMedia,referenceAudio)
                }
                val planModel=ChatGptTrialOwner.chosen
                val planCatalogueModel=ChatGptTrialOwner.session?.models?.firstOrNull{it.slug==planModel}
                val planCapabilities=planCatalogueModel?.capabilities.orEmpty()
                val functionExpression=if(effective==null&&documentText.isBlank()&&
                    !hasPlugin&&attachmentNames.isEmpty()&&(media?.length()?:0)==0&&(uploadedFiles?.length()?:0)==0&&
                    !NativeSemanticRetrieval.isPrivate(routeQuestion))
                    SharedCalculatorIntent.functionExpression(if(publicOnly)publicQuestion else routeQuestion) else null
                if(functionExpression!=null&&(personalRoute!=null||planSelected&&!publicOnly)){
                    val started=android.os.SystemClock.elapsedRealtime()
                    val requested=personalRoute?.second?.profile?.let{"byok_"+it.provider}?: "chatgpt_plan"
                    val requestedModel=personalRoute?.second?.profile?.model?:planModel
                    mutable.update{v->v.copy(responsePhase="native_tool",executionTools=mapOf("provider_function_request" to "running"),
                        nativeTrace=NativeRequestTrace("technical","model default","math","default","direct",0,0,false,false,1,
                            requestId=requestId,mode=requestMode,audit=mapOf("Requested provider" to requested,"Requested model" to requestedModel)))}
                    val selection=try{
                        if(personalRoute!=null){
                            val (access,credential)=personalRoute
                            NativeInferenceScheduler.runNetwork{PersonalInferenceSession(getApplication<Application>(),access,credential).requestCalculator(functionExpression)}
                        }else if(ChatGptTrialOwner.blocked.isBlank()&&ChatGptPlanRouting.capability(planModel,"function_calling",planCapabilities,planCatalogueModel!=null))
                            NativeInferenceScheduler.runNetwork{ChatGptTrialOwner.requestCalculator(functionExpression)}
                        else null
                    }catch(e:CancellationException){throw e}catch(_:Exception){null}
                    ensureActive()
                    if(activeRequestId!=requestId)return@launch
                    val matched=selection?.matched==true
                    mutable.update{v->v.copy(executionTools=mapOf("provider_function_request" to if(matched)"returned" else "unavailable","native_calculator" to "running"))}
                    val receipt=try{withTimeoutOrNull(15_000L){this@ChatViewModel.api.post(BackendRoutes.CHAT,SharedCalculatorReceipt.request(functionExpression))}}
                        catch(e:CancellationException){throw e}catch(_:Exception){null}
                    val value=SharedCalculatorReceipt.verified(receipt,functionExpression)
                    ensureActive()
                    if(activeRequestId!=requestId)return@launch
                    val tools=(if(matched)listOf("provider_function_request") else emptyList())+
                        (if(value!=null)listOf("native_calculator") else emptyList())
                    val reply=buildString{
                        append(if(value!=null)"Hasil calculator: "+value else "Calculator Gateway belum dapat mengesahkan hasil.")
                        append(if(matched)"\n\nModel mengeluarkan function call yang sepadan; pengiraan menggunakan calculator Gateway, tanpa sintesis model kedua."
                            else "\n\nFunction call model tidak disahkan. Tiada dakwaan native function execution dibuat.")
                    }
                    val event=ChatEvent.Done(reply,selection?.provider?:"aksara_local",emptyList(),
                        model=selection?.model?: "native-calculator",
                        researchStatus=if(value!=null)"native_observation" else "native_unavailable",toolsUsed=tools,
                        evidenceLevel=if(value!=null)"native_observation" else "no_external_evidence",usage=selection?.usage,
                        nativeAudit=mapOf("Function request verified" to matched.toString(),"Calculator receipt verified" to (value!=null).toString()))
                    mutable.update{v->
                        val result=ChatInferenceReducer.apply(v,assistant.id,event,
                            {android.os.SystemClock.elapsedRealtime()-started},{System.currentTimeMillis()})
                        result.copy(executionTools=mapOf("provider_function_request" to if(matched)"returned" else "unavailable",
                            "native_calculator" to if(value!=null)"returned" else "unavailable"),
                            nativeTrace=result.nativeTrace?.copy(http=if(selection!=null||value!=null)200 else null))
                    }
                    return@launch
                }
                val planEpisode=archiveRequest
                val explicitPlanArchive=if(planSelected&&planEpisode?.cloud==true&&!publicOnly&&!hasPlugin&&effective==null&&
                    documentText.isBlank()&&savedContext.memoryEnabled&&contextReadable&&!NativeSemanticRetrieval.blocksMemory(routeQuestion)&&
                    personalRoute==null){
                    val hits=recall(planEpisode)
                    if(hits.isEmpty())"" else NativeEpisodicMemory.context(hits).takeUnless{NativeSemanticRetrieval.blocksMemory(it)}.orEmpty()
                }else ""
                val planAttachment=if(planSelected)ChatGptPlanRouting.attachmentParts(effective,planModel,planCatalogueModel?.inputModalities) else null
                val planWeb=webSearchEnabled&&planSelected&&!hasPlugin&&effective==null&&documentText.isBlank()&&ChatGptPlanRouting.publicWeb(routeQuestion,planModel,planCapabilities,planCatalogueModel!=null)
                val compatiblePlanContext=effective==null&&documentText.isBlank()||planAttachment!=null
                val planNative=if(planSelected&&compatiblePlanContext)
                    ChatGptPlanRouting.publicNative(routeQuestion,planModel,planCapabilities,planCatalogueModel!=null) else null
                val planSkill=planSelected&&compatiblePlanContext&&ChatGptPlanRouting.capability(planModel,"custom_tools",planCapabilities,planCatalogueModel!=null)&&ChatGptPlanRouting.skillQuestion(routeQuestion)
                val planAdmitted=planSelected&&!publicOnly&&(planEpisode==null||explicitPlanArchive.isNotBlank())&&
                    ((ChatGptPlanRouting.eligible(question)&&(effective==null&&documentText.isBlank()||planAttachment!=null))||planWeb||planNative!=null||explicitPlanArchive.isNotBlank())&&
                    !AutonomousCore.isRequest(routeQuestion)&&!AutonomousCore.isLegacy(routeQuestion)&&
                    !McpChatTools.explicitRequest(routeQuestion)&&
                    AksaraAdaptiveLearning.command(routeQuestion,savedContext.memoryEnabled,savedContext.memoryNotes)==null&&
                    AksaraContinuousLearning.command(routeQuestion,savedContext)==null&&AksaraReflection.command(routeQuestion,savedContext)==null&&
                    (planNative!=null||NativeRuntimePlanner.plan(routeQuestion,previous)==null)&&
                    personalRoute==null
                var planFallback=false
                if(planAdmitted){
                    val useMemory=savedContext.memoryEnabled&&contextReadable
                    var notes=ContextPolicy.selectMemory(savedContext.memoryNotes, question, savedContext.learning, enabled = useMemory)
                    var preferredPlanIds=emptySet<String>()
                    var selectedPlanHistory:List<Message>?=null
                    // The existing encrypted archive/index remains authoritative. Local optional E5
                    // and graph ranking is used for the current session, never remote embedding.
                    if(useMemory&&explicitPlanArchive.isBlank()&&!planWeb&&!planSkill&&planNative==null&&
                        ContextPolicy.canRankHistory(question, state.value.archive.size, savedContext.memoryNotes) &&
                        NativeResourceGovernor.allowEmbeddingWork(getApplication<Application>())){
                        try{
                            val engine=derivedContext.readyEngine()
                            val began=android.os.SystemClock.elapsedRealtime()
                            val semanticCorpus=state.value.archive.filterNot{it.id==user.id||it.id==assistant.id}
                            val retrieval=engine?.let{derivedContext.retrieveReady(it,previous,semanticCorpus,question,ChatGptPlanRouting.historyBudget(question,previous.size),24,savedContext.learning.factStamps,savedContext.memoryNotes,state.value.sessionStarts)}
                            if(retrieval!=null){
                                val ids=retrieval.history.map{it.id}.toSet()
                                preferredPlanIds=ids
                                selectedPlanHistory=retrieval.history
                                notes=ContextPolicy.selectMemory(savedContext.memoryNotes,question,savedContext.learning,
                                    enabled=useMemory,semanticTopics=if(savedContext.learning.semanticEnabled)retrieval.skillTopics else emptyList(),
                                    semanticFactTopics=(retrieval.memoryTopics+ContextPolicy.semanticFactTopics(savedContext.memoryNotes,retrieval.semanticMatches,savedContext.learning.factStamps)).distinct())
                                mutable.update{it.copy(lastRetrievalMs=android.os.SystemClock.elapsedRealtime()-began,
                                    lastSemanticMatches=retrieval.semanticMatches.size,lastGraphMatches=retrieval.graphMatches.size)}
                            }
                        }catch(e:CancellationException){throw e}
                        catch(_:Exception){derivedContext.resetEngine();preferredPlanIds=emptySet()}
                        catch(_:LinkageError){derivedContext.resetEngine();preferredPlanIds=emptySet()}
                    }
                    val planInline=if(pendingOwnerSynthesis!=null&&!localOnly&&useMemory&&
                        AdaptivePoolConsent.allowed(getApplication<Application>())&&!hasPlugin&&!planWeb&&!planSkill&&planNative==null&&
                        planAttachment==null&&explicitPlanArchive.isBlank()&&
                        InlineMemoryFrame.eligible(JSONObject().put("question",question)))InlineMemoryFrame()else null
                    val input=ChatGptPlanRouting.input(question,
                        ContextPolicy.withoutSupersededPairs(previous,savedContext.learning.factStamps),
                        notes,useMemory,requestMode,
                        web=planWeb,attachments=planAttachment,model=planModel,skill=planSkill,native=planNative!=null,
                        capabilityFacts=if(ChatGptPlanRouting.capabilityQuestion(question))ChatGptPlanRouting.capabilityFacts(planModel,planCapabilities)else "",
                        preferredHistoryIds=preferredPlanIds,archiveContext=explicitPlanArchive,sara=saraTurn,selectedHistory=selectedPlanHistory,inlineMemoryNonce=planInline?.nonce,selectedSkillContext=pluginContext,advertised=planCapabilities,listed=planCatalogueModel!=null)
                    val effort=ChatGptPlanRouting.effort(planModel,requestMode,question,planCapabilities)
                    // No fallback for attachments, tool actions, a partially streamed answer, or
                    // unconsented private context. Existing Adaptive transport owns fallback.
                    val allowPlanFallback=explicitPlanArchive.isBlank()&&planAttachment==null&&planNative==null&&!planSkill&&
                        (previous.isEmpty()&&notes.isBlank()&&!hasPlugin||AdaptivePoolConsent.allowed(getApplication<Application>()))
                    if(ChatGptTrialOwner.blocked.isNotBlank()&&allowPlanFallback)planFallback=true
                    else {
                        renderer=pending.startRenderer(this)
                        checkpoint=pending.startCheckpoint(this)
                        inferenceStarted=android.os.SystemClock.elapsedRealtime()
                        mutable.update{it.copy(responsePhase="connecting",nativeTrace=NativeRequestTrace.forChatGptPlan(
                            input,requestId,requestMode,planModel,effort,planWeb,planAttachment!=null))}
                        val emitted=java.util.concurrent.atomic.AtomicBoolean(false)
                        val deltas=kotlinx.coroutines.channels.Channel<String>(kotlinx.coroutines.channels.Channel.UNLIMITED)
                        val result=try{
                            coroutineScope {
                                val consumer=launch {
                                    for(delta in deltas)if(activeRequestId==requestId){
                                        if(state.value.responsePhase!="streaming")mutable.update{it.copy(responsePhase="streaming",lastFirstTokenMs=android.os.SystemClock.elapsedRealtime()-inferenceStarted)}
                                        pending.append(delta)
                                    }
                                }
                                try {
                                    val progress:(String,String)->Unit={tool,status->
                                        if(activeRequestId==requestId)mutable.update{it.copy(responsePhase="native_tool",executionTools=it.executionTools+(tool to status))}
                                    }
                                    if(planNative!=null){
                                        // Native bridge may perform its own I/O; no nested inference lock.
                                        ChatGptTrialOwner.respondPublicNative(input,planNative.requests.single(),nativeBridge,progress).second
                                    }else NativeInferenceScheduler.runNetwork {
                                        val response=if(planSkill&&!planWeb)ChatGptTrialOwner.respondSkill(input)
                                        else ChatGptTrialOwner.respondTurnObserved(input,
                                            tools=if(planWeb)JSONArray().put(JSONObject().put("type","web_search")) else null,
                                            effort=effort,onDelta={delta->if(delta.isNotEmpty()){
                                                emitted.set(true)
                                                val visible=planInline?.delta(delta)?:delta
                                                if(!planWeb&&visible.isNotEmpty())deltas.trySend(visible)
                                            }},
                                            onActivity={key,status->
                                                if(planWeb&&activeRequestId==requestId)mutable.update{v->
                                                    if(status=="running"||key in v.executionTools)v.copy(responsePhase=if(status=="running")"native_tool" else v.responsePhase,executionTools=v.executionTools+(key to status))else v
                                                }
                                            })
                                        val turn=response.second
                                        check(turn.calls.isEmpty()){"Unexpected unfinished tool exchange"}
                                        val webVerified=planWeb&&turn.webCompleted&&turn.sources.isNotEmpty()
                                        val unavailable=planWeb&&!webVerified||planSkill&&!planWeb&&turn.localTools.isEmpty()
                                        val audit=mapOf("Access mode" to "ChatGPT (Codex)","Reasoning request" to (effort?:"model default"))+
                                            turn.usage.mapKeys{(key,_)->"Usage "+key}.mapValues{(_,value)->value.toString()}
                                        val framed=planInline?.finish(turn.text)
                                        if(!unavailable&&turn.localTools.isEmpty()&&turn.sources.isEmpty()&&
                                            framed?.proposal!=null)pendingInlineProposal=framed.proposal
                                        ChatEvent.Done(if(unavailable)if(planWeb)"Carian web tidak disahkan. Tiada sumber akan direka." else "Katalog kemahiran belum dapat disahkan." else framed?.reply?:turn.text,
                                            "chatgpt_plan",if(webVerified)turn.sources else emptyList(),model=response.first,
                                            researchStatus=if(unavailable)"native_unavailable" else if(webVerified)"web_search" else "",
                                            toolsUsed=turn.localTools+if(webVerified)listOf("openai_web_search") else emptyList(),
                                            evidenceLevel=if(webVerified)"search_excerpt" else "no_external_evidence",nativeAudit=audit,usage=turn.providerUsage())
                                    }
                                }finally{
                                    deltas.close()
                                    withContext(NonCancellable){consumer.join()
                                        while(true){val delta=deltas.tryReceive().getOrNull()?:break;if(activeRequestId==requestId)pending.append(delta)}
                                    }
                                }
                            }
                        }catch(e:CancellationException){throw e}
                        catch(e:ChatGptPlanFailure){
                            if(!allowPlanFallback||emitted.get()||!(e.pause.isNotBlank()||e.http in 500..599||
                                    e.code=="subscription_sharing_usage_unavailable"))throw e
                            planFallback=true;null
                        }
                        pending.flush()
                        ensureActive()
                        if(activeRequestId!=requestId)return@launch
                        if(result!=null){
                            mutable.update{value->ChatInferenceReducer.apply(value,assistant.id,result,
                                {android.os.SystemClock.elapsedRealtime()-inferenceStarted},{System.currentTimeMillis()})}
                            NativeEcosystemBridge.chatCompleted()
                            if(result.toolsUsed.contains("openai_web_search"))NativeEcosystemBridge.researchCompleted()
                            derivedContext.invalidateFingerprint()
                            if (useMemory && !planWeb && !planSkill && planNative == null &&
                                explicitPlanArchive.isBlank() && result.reply.isNotBlank()) {
                                contextMaintenance.recordUsage(ChatGptPlanRouting.selectedNotes(notes))
                            }
                            return@launch
                        }
                        renderer?.cancelAndJoin();renderer=null
                        checkpoint?.cancelAndJoin();checkpoint=null
                    }
                }
                if(planFallback)mutable.update{it.copy(responsePhase="connecting")}
                // Snapshot the access policy for the entire turn. Every nested
                // Main Chat model call uses this same request-scoped transport.
                val personalSession=personalRoute?.let{(access,credential)->
                    PersonalInferenceSession(getApplication<Application>(),access,credential)
                }
                val api=personalSession?.let{this@ChatViewModel.api.withPersonal(it)}?:this@ChatViewModel.api
                val nativeBridge=if(personalSession!=null)AksaraNativeSystemBridge(getApplication<Application>(),api)else this@ChatViewModel.nativeBridge
                // Native observations precede provider inference; an unavailable tool cannot be replaced with guessed facts.
                val explicitAgent=!publicOnly&&routeQuestion.trim().startsWith("/agent native:",ignoreCase=true)
                val nativeAgent=explicitAgent
                val nativeEligible=!publicOnly&&effective==null && documentText.isBlank() && !hasPlugin
                // One autonomous entry for explicit `/agent` grammar and for typed task/media proposals.
                // Approval for paid media and agent execution is enforced inside the runner, never by the proposal.
                suspend fun runAutonomous(command:String,mediaCommand:String?,runApi:ChatApi=api,typedTask:AutonomousCore.Task?=null,attachment:ActiveAttachment?=effective):ChatAutonomousTurnRunner.Outcome{
                    observedAutonomousId=assistant.id
                    val ctx=getApplication<Application>()
                    val progress:(String,String)->Unit={step,status->
                        if(activeRequestId==requestId){
                            val changed=state.value.executionTools[step]!=status
                            mutable.update{it.copy(executionTools=it.executionTools+(step to status))}
                            if(saraTurn&&changed&&state.value.saraReceiptId!="sara.di.cancellation.requested")saraProjectReceipt(step,status)
                        }
                    }
                    mutable.update{it.copy(responsePhase="native_tool",executionTools=mapOf("autonomous.plan" to "queued"))}
                    val result=ChatAutonomousTurnRunner.run(ctx,runApi,assistant.id,command,nativeEligible||mediaCommand!=null,attachment,documentText,
                        approve={proposal->if(activeRequestId==requestId)awaitMcpApproval(proposal) else false},
                        hasInlineMediaOrUploads=(media?.length()?:0)>0||(uploadedFiles?.length()?:0)>0,
                        naturalMediaCommand=mediaCommand,
                        typedTask=typedTask,
                        progress=progress,
                        markUnavailable={
                            if(activeRequestId==requestId)mutable.update{v->v.copy(executionTools=v.executionTools.mapValues{(_,status)->if(status in setOf("queued","running"))"unavailable" else status})}
                        })
                    if(saraTurn&&activeRequestId==requestId)showSaraProjectCompletion(state.value.executionTools,result.success)
                    return result
                }
                if(!publicOnly && (AutonomousCore.isRequest(routeQuestion)||AutonomousCore.isLegacy(routeQuestion))){
                    val result=runAutonomous(routeQuestion,null)
                    val responseTool=result.responseTool
                    ensureActive()
                    if(activeRequestId!=requestId)return@launch
                    mutable.update{v->v.copy(messages=v.messages.map{if(it.id==assistant.id)it.copy(text=result.text,incomplete=false,provider="aksara_local",model="autonomous-runtime-v25",researchStatus=if(result.success)"native_observation" else "native_unavailable",toolsUsed=if(responseTool=="autonomous.artifact"&&!result.success)emptyList() else listOf(responseTool))else it},lastProvider="aksara_local",lastModel="autonomous-runtime-v25",completedRequests=v.completedRequests+(if(result.success)1 else 0),failedRequests=v.failedRequests+(if(result.success)0 else 1),error=null,responsePhase="finalizing")}
                    return@launch
                }
                // Explicit tutorial requests are read-only and resolved before native tools or cloud routing.
                val tutorialAnswer=if(nativeEligible)my.aksara.nativeapp.feature.today.TutorialIntelligence.answer(routeQuestion)else null
                if(tutorialAnswer!=null){
                    val model="tutorial-registry-"+my.aksara.nativeapp.feature.today.TutorialRegistry.VERSION.lowercase(java.util.Locale.ROOT)
                    mutable.update{v->v.copy(messages=v.messages.map{if(it.id==assistant.id)it.copy(text=tutorialAnswer,incomplete=false,provider="aksara_local",model=model)else it},lastProvider="aksara_local",lastModel=model,completedRequests=v.completedRequests+1,responsePhase="finalizing")}
                    return@launch
                }
                val localCandidate=if(nativeEligible)
                    (if(nativeAgent)NativeRuntimePlanner.agentPlan(routeQuestion) else NativeRuntimePlanner.plan(routeQuestion,previous)) else null
                // The provider proposes natural-language actions through the structured intent call; only
                // explicit command grammar and deterministic aliases are planned locally.
                val semanticResolved=false
                val selected=localCandidate
                val nativeRequest=selected?.let{NativeRuntimePlanner.adapt(it,savedContext)}
                // Keep native dispatch in its own coroutine state machine. Inlining this
                // branch into send can exceed the JVM method bytecode limit.
                suspend fun dispatchNativeRequest() {
                    mutable.update{it.copy(responsePhase="native_tool",executionTools=nativeRequest?.requests?.associate{r->r.tool.id to "queued"}?:emptyMap())}
                    val progress:(String,String)->Unit={tool,status->
                        if(activeRequestId==requestId)mutable.update{it.copy(executionTools=it.executionTools+(tool to status))}
                    }
                    val started=android.os.SystemClock.elapsedRealtime()
                    val result=if(nativeRequest==null){
                        ChatEvent.Done("Native Agent hanya menerima pemerhatian setempat yang dibenarkan: status peranti, status Linux, semak GCC dan Python. Native Core mesti aktif; lampiran tidak disokong. Tiada arahan dihantar ke cloud.","aksara_local",emptyList(),model="native-agent",researchStatus="native_unavailable")
                    }else if(nativeAgent)nativeBridge.executeAgent(nativeRequest,progress)
                    else if(nativeRequest.requests.singleOrNull()?.tool==NativeToolRouter.Tool.PROVIDER_HEALTH){
                        progress("provider.health","running")
                        val requested=nativeRequest.requests.single().argument
                        // Typed argument: "full" is the unified diagnostic, otherwise empty or one provider id.
                        val unified=requested=="full"
                        val target=if(unified)"" else requested
                        val refresh=nativeRequest.requests.single().refresh
                        providerRefresh.awaitDiagnostic(refresh,target)
                        progress("provider.health",if(state.value.providerHealth==null)"unavailable" else "returned")
                        val snapshot=state.value.providerHealth
                        val rows=state.value.providers
                        val fixtureExpression="(847 * 293) + 1957"
                        val calculatorVerified=if(unified&&snapshot?.sharedTools?.get("calculator")==true){
                            progress("native_calculator","running")
                            val receipt=try{withTimeoutOrNull(10_000L){
                                this@ChatViewModel.api.post(BackendRoutes.CHAT,SharedCalculatorReceipt.request(fixtureExpression))
                            }}catch(e:CancellationException){throw e}catch(_:Exception){null}
                            val passed=SharedCalculatorReceipt.verified(receipt,fixtureExpression)=="250128"
                            progress("native_calculator",if(passed)"returned" else "unavailable")
                            passed
                        }else null
                        ensureActive()
                        val report=if(target.isNotBlank())targetedProviderReport(snapshot,target,nativeRequest.requests.single().refresh) else buildString{
                            append("**Diagnostik Adaptive AI**\n\nStatus: "+ProviderConnectionStatus.label(rows)+"\n\n")
                            if(snapshot==null)append(rows.firstOrNull{it.first=="backend"}?.second?:"Gateway belum disahkan")
                            else snapshot.providers.forEach{p->
                                val normalized=rows.firstOrNull{it.first==p.id}?.second?:p.status
                                append("- **"+p.name+"**: "+normalized+" · "+(p.http?.let{"HTTP $it"}?:"HTTP tidak dilaporkan"))
                                if(p.latencyMs!=null)append(" · "+p.latencyMs+" ms")
                                if(p.reason.isNotBlank())append(" · "+p.reason)
                                append("\n")
                            }
                            snapshot?.potential?.forEach{group->
                                append("\n**"+(snapshot?.providers?.firstOrNull{it.id==group.id}?.name?:group.id)+" capabilities**\n")
                                group.features.forEach{feature->append("- "+capabilityLabel(feature.id)+": "+(if(feature.verified)"Verified" else if(feature.configured)"Configured" else if(feature.supported)"Not enabled" else "Unsupported")+" · "+feature.execution+"\n")}
                                group.catalogCount?.let{append("Model metadata: $it\n")}
                            }
                            snapshot?.sharedTools?.takeIf{it.isNotEmpty()}?.let{shared->
                                append("\n**Shared tools**\n")
                                shared.forEach{(key,enabled)->append("- "+capabilityLabel(key)+": "+(if(enabled)"Configured" else "Not enabled")+"\n")}
                            }
                            if(unified){
                                append("\n**Account and personal routes**\n")
                                append("- ChatGPT (Codex): "+chatGptSyncStatus(ChatGptTrialOwner.status)+"; "+(if(planSelected)"selected route" else "not selected")+"; execution not tested\n")
                                val reported=snapshot?.providers.orEmpty().map{it.id}.toSet()
                                ProviderConnectionStatus.expected.filterNot{it in reported}.forEach{id->
                                    append("- "+(ProviderIdentity.of(id)?.name?:id)+": Not reported by gateway\n")
                                }
                                val localRows=try{withTimeoutOrNull(3000L){LocalChatRuntime.models(getApplication<Application>())}}
                                    catch(e:CancellationException){throw e}catch(_:Exception){null}
                                append("- On-device LLM: "+(when{localRows==null->"Unverified";localRows.any{it.selected}->"Selected";localRows.any{it.installed}->"Installed";localRows.any{it.available}->"Not installed";else->"Unavailable"})+"; inference not tested\n")
                                append("- Agentic Cortex Engine: Not tested; outside Main Chat inference\n")
                                val profiles=try{withContext(Dispatchers.IO){PersonalProviderVault(getApplication<Application>()).profiles()}}
                                    catch(e:CancellationException){throw e}catch(_:Exception){null}
                                if(profiles==null)append("- BYOK catalogue unavailable\n")
                                else if(profiles.isEmpty())append("- BYOK: no configured profiles\n")
                                else profiles.forEach{profile->append("- BYOK "+profile.provider+" / "+profile.model+": Configured; execution not tested\n")}
                                append("\n**Diagnostic coverage**\n")
                                append("- Gateway health: "+(snapshot?.probeStatus?.ifBlank{"Not reported"}?:"Unavailable")+"\n")
                                val app=getApplication<Application>()
                                val access=try{withContext(Dispatchers.IO){PersonalProviderVault(app).access()}}
                                    catch(e:CancellationException){throw e}catch(_:Exception){null}
                                append("- Automatic free routing: Configured; failover execution not tested\n")
                                append("- Personal access: "+(access?.let{if(it.mode=="Hybrid")"Adaptive (authorized personal provider)" else it.mode}?:"Unavailable")+"\n")
                                append("- Personal fallback: "+(access?.let{if(it.billingFallback) "Configured" else "Not authorized"}?:"Unavailable")+"\n")
                                append("- Memory storage: "+(if(!contextReadable)"Unavailable" else if(savedContext.memoryEnabled)"Enabled; "+AksaraMemoryProfile.sections(savedContext.memoryNotes).sumOf{it.entries.size}+" saved entries" else "Disabled")+"; retrieval execution not tested\n")
                                append("- Speech engine: "+(if(android.speech.SpeechRecognizer.isOnDeviceRecognitionAvailable(app))"Android on-device service available" else "Android on-device service unavailable")+"; model and transcription not tested\n")
                                append("- Shared calculator: "+(when(calculatorVerified){true->"Verified — synthetic expression matched execution receipt";false->"Unverified — missing or invalid execution receipt";null->"Not tested — gateway capability unavailable or not reported"})+"\n")
                                val fixture=AksaraMemoryProfile.learn("","Ingat bahawa nama projek eksperimen ialah Niraksara-8264 dan warna ialah ungu.")
                                val recall=AksaraMemoryProfile.recall("Apakah nama projek eksperimen dan warna yang aku beritahu tadi?",fixture,true)
                                val memoryFixturePassed=recall?.contains("Niraksara-8264")==true&&
                                    AksaraMemoryProfile.recall("Apakah nama projek eksperimen dan warna yang aku beritahu tadi?",fixture,false)==null
                                append("- Memory parser fixture: "+(if(memoryFixturePassed)"Verified" else "Failed")+"; no persistent write or private notes used\n")
                                append("- Provider-native functions, attachments, privacy and recovery: Not tested by this health probe.\n")
                            }
                            append("\nNative tools dan Cloud Studio mempunyai laluan berasingan. Degraded tidak semestinya semua provider gagal.")
                        }
                        val observed=snapshot!=null&&(target.isBlank()||snapshot.providers.any{it.id==target})
                        ChatEvent.Done(report,"aksara_local",emptyList(),model="native-system-bridge-v6",researchStatus=if(!observed)"native_unavailable" else "native_observation",toolsUsed=(if(observed)listOf("provider.health") else emptyList())+(if(calculatorVerified==true)listOf("native_calculator") else emptyList()),evidenceLevel=if(!observed)"no_external_evidence" else "native_observation")
                    }else if(planSelected&&personalSession==null&&!nativeAgent&&localCandidate!=null&&
                        ChatGptPlanRouting.capability(planModel,"function_calling",planCapabilities,planCatalogueModel!=null)&&ChatGptTrialOwner.blocked.isBlank()&&
                        nativeRequest.requests.toSet()==localCandidate.requests.toSet()&&
                        ChatGptNativeDelegation.admitted(nativeRequest)&&
                        personalRoute==null){
                        ChatGptTrialOwner.delegateNative(nativeRequest,nativeBridge,progress)
                    }else nativeBridge.executePlan(nativeRequest,progress)
                    ensureActive()
                    if(activeRequestId!=requestId)return
                    val reply=result.reply+if(result.sources.isNotEmpty())
                        EvidenceIntegrity.formatSources(result.sources,result.evidenceLevel) else ""
                    if(nativeRequest?.requests?.singleOrNull()?.tool==NativeToolRouter.Tool.PROVIDER_HEALTH)NativeRuntimeBus.publish("provider.health",if(result.researchStatus=="native_unavailable")"unavailable" else "ok",android.os.SystemClock.elapsedRealtime()-started,true)
                    if(!publicOnly&&contextReadable&&savedContext.memoryEnabled&&nativeRequest!=null){
                        savedContext=NativeRuntimePlanner.learn(savedContext,nativeRequest.requests,result,android.os.SystemClock.elapsedRealtime()-started)
                    }
                    NativeEcosystemBridge.chatCompleted()
                    if(nativeRequest?.requests?.any{it.tool==NativeToolRouter.Tool.RESEARCH}==true&&result.researchStatus=="research_findings")
                        NativeEcosystemBridge.researchCompleted()
                    mutable.update{value->value.copy(
                        messages=value.messages.map{if(it.id==assistant.id)it.copy(text=reply,incomplete=false,
                            provider=result.provider,model=result.model,researchStatus=result.researchStatus,
                            toolsUsed=result.toolsUsed,evidenceLevel=result.evidenceLevel,studioImageId=result.studioImageId)else it},
                        lastProvider=result.provider,lastModel=result.model,lastResearchStatus=result.researchStatus,
                        lastToolsUsed=result.toolsUsed,lastEvidenceLevel=result.evidenceLevel,
                        nativeTrace=value.nativeTrace?.let{trace->trace.copy(audit=trace.audit+result.nativeAudit)},
                        lastRequestMs=android.os.SystemClock.elapsedRealtime()-started,
                        learning=AksaraContinuousLearning.snapshot(savedContext),
                        completedRequests=value.completedRequests+1,responsePhase="finalizing")}
                }
                if (nativeRequest != null || nativeAgent) {
                    dispatchNativeRequest()
                    return@launch
                }
                // Implicit public documentation MCP retains existing local tool precedence.
                if (nativeEligible && !nativeAgent && !routeQuestion.trimStart().startsWith("/") &&
                    (personalSession == null || personalSession.publicResearchAllowed) && runMcp(api, personalSession, personalRoute!=null, true, false)) return@launch
                val episode=archiveRequest
                val recalled=if(episode!=null)recall(episode) else emptyList()
                val localEpisode=if(episode==null)null else if(!savedContext.memoryEnabled||!contextReadable)"Memori tidak tersedia." else if(episode.topic.isBlank())"Format: ingat sesi lama: topik (setempat), atau rujuk sesi lama: soalan (Adaptive yang layak)." else if(!episode.cloud||recalled.isEmpty())NativeEpisodicMemory.render(recalled) else null
                val localBridge=if(!publicOnly&&effective==null && documentText.isBlank() && !hasPlugin&&episode==null)withContext(Dispatchers.IO){runCatching{NativeEcosystemBridge.answer(getApplication<Application>(),routeQuestion)}.getOrElse{"Snapshot setempat tidak tersedia."}}else null
                val direct=localEpisode?:localBridge
                if(direct!=null){
                    val model=if(localEpisode!=null)"native-episodic-v1" else "native-ecosystem-v1"
                    mutable.update{v->v.copy(messages=v.messages.map{if(it.id==assistant.id)it.copy(text=direct,incomplete=false,provider="aksara_local",model=model)else it},lastProvider="aksara_local",lastModel=model,completedRequests=v.completedRequests+1,responsePhase="finalizing")}
                    return@launch
                }
                // Local, explicitly requested learning. Do not learn from untrusted documents,
                // assistant-generated text or a partial response; persist before acknowledging.
                if(routeQuestion.trim().startsWith("pindah kemahiran:",true)&&effective==null && documentText.isBlank() && !hasPlugin){
                    val transfer=NativeLearningQuality.transfer(routeQuestion.trim(),savedContext)
                    val reply=when{
                        !savedContext.memoryEnabled->"Memori OFF."
                        transfer==null->"Format: pindah kemahiran: topik aktif => topik sasaran. Kemahiran sensitif atau kuarantin tidak layak."
                        !AksaraContinuousLearning.canReview(savedContext)||!NativeResourceGovernor.allowExtraWork(getApplication<Application>())->"Kuota refleksi atau sumber peranti belum mengizinkan."
                        else->try{
                            val old=savedContext
                            val attempted=AksaraContinuousLearning.attempted(old)
                            savedContext=attempted
                            try{persistContext()}catch(e:Exception){savedContext=old;throw e}
                            val result=withTimeout(12_000L){api.post(BackendRoutes.CHAT,NativeLearningQuality.transferPayload(transfer))}
                            val draft=AksaraReflection.parseProposal(result.optString("reply"))?.takeIf{it.substringBefore(" => ").equals(transfer.target,true)}
                            val updated=if(draft==null)attempted else AksaraReflection.record(attempted,AksaraReflection.Audit("Cadangan pemindahan kemahiran",draft))
                            savedContext=updated
                            try{persistContext();mutable.update{it.copy(learning=AksaraContinuousLearning.snapshot(savedContext))}}catch(e:Exception){savedContext=attempted;throw e}
                            if(updated.adaptiveDrafts!=old.adaptiveDrafts)"Draf pemindahan disimpan untuk semakan. Taip draf kemahiran, uji draf: nombor, kemudian lulus kemahiran: nombor." else "Tiada draf baharu yang memenuhi penapis."
                        }catch(e:TimeoutCancellationException){"Pemindahan tamat masa."}catch(e:CancellationException){throw e}catch(_:Exception){"Pemindahan tidak berjaya; kemahiran asal dikekalkan."}
                    }
                    mutable.update{value->value.copy(messages=value.messages.map{if(it.id==assistant.id)it.copy(text=reply,incomplete=false,provider="aksara_local",model="native-skill-transfer")else it},lastProvider="aksara_local",lastModel="native-skill-transfer",completedRequests=value.completedRequests+1,responsePhase="finalizing")}
                    return@launch
                }
                if(routeQuestion.trim().equals("ulang pengalaman terakhir",true)&&effective==null && documentText.isBlank() && !hasPlugin){
                    val replayHistory=NativeEpisodicMemory.cloudHistory(previous)
                    val priorAnswer=replayHistory.lastOrNull{it.role=="assistant"&&!it.incomplete&&it.text.isNotBlank()}
                    val priorQuestion=priorAnswer?.let{answer->replayHistory.takeWhile{it.id!=answer.id}.lastOrNull{it.role=="user"}}
                    val result=when{
                        !savedContext.memoryEnabled->"Memori OFF."
                        priorAnswer==null||priorQuestion==null->"Tiada pengalaman lengkap untuk diuji semula."
                        priorQuestion.text.length>1200||priorAnswer.text.length>4000||NativeSemanticRetrieval.isPrivate(priorQuestion.text)||NativeSemanticRetrieval.isPrivate(priorAnswer.text)->"Pengalaman ini tidak layak dihantar untuk semakan model kerana had panjang atau privasi."
                        else->try{
                            val report=withTimeout(12_000L){api.post(BackendRoutes.CHAT,NativeLearningQuality.replayPayload(priorQuestion.text,priorAnswer.text))}
                            val raw=report.optString("reply").trim().removePrefix("```json").removePrefix("```").removeSuffix("```").trim()
                            val lesson=JSONObject(raw).optString("lesson").take(300)
                            if(lesson.isBlank())"Semakan model tidak memberikan penilaian." else "Penilaian semula model: "+lesson+"\nTidak mengubah jawapan asal atau mengaktifkan kemahiran."
                        }catch(e:TimeoutCancellationException){"Semakan pengalaman tamat masa."}catch(e:CancellationException){throw e}catch(_:Exception){"Semakan pengalaman tidak tersedia."}
                    }
                    mutable.update{value->value.copy(messages=value.messages.map{if(it.id==assistant.id)it.copy(text=result,incomplete=false,provider="aksara_local",model="native-experience-replay")else it},lastProvider="aksara_local",lastModel="native-experience-replay",completedRequests=value.completedRequests+1,responsePhase="finalizing")}
                    return@launch
                }
                if(routeQuestion.trim().equals("benchmark thinking",true)&&effective==null && documentText.isBlank() && !hasPlugin){
                    mutable.update{it.copy(responsePhase="native_tool")}
                    val result=if(!NativeResourceGovernor.allowExtraWork(getApplication<Application>()))"Sumber peranti tidak mengizinkan benchmark." else
                        NativeThinkingBenchmark(getApplication<Application>()).run(api,{key,status->
                            if(activeRequestId==requestId)mutable.update{it.copy(executionTools=it.executionTools+(key to status))}
                        },savedContext.memoryEnabled)
                    mutable.update{value->value.copy(messages=value.messages.map{if(it.id==assistant.id)it.copy(text=result,incomplete=false,provider="aksara_local",model="native-benchmark-report")else it},lastProvider="aksara_local",lastModel="native-benchmark-report",completedRequests=value.completedRequests+1,responsePhase="finalizing")}
                    return@launch
                }
                if(routeQuestion.trim().equals("benchmark model",true)&&effective==null && documentText.isBlank() && !hasPlugin){
                    val result=try{
                        val report=withTimeout(24_000L){api.post(BackendRoutes.CHAT,JSONObject().put("nativeBenchmark",true))}
                        val rows=report.optJSONArray("checks")?:JSONArray()
                        (0 until rows.length()).mapNotNull{i->rows.optJSONObject(i)?.let{check->(if(check.optBoolean("pass"))"LULUS · " else "GAGAL · ")+check.optString("name")}}.joinToString("\n")+"\nModel: "+report.optString("model")+" · "+report.optInt("passed")+"/"+report.optInt("total")+" ujian. Bukan skor IQ."
                    }catch(e:TimeoutCancellationException){"Benchmark tamat masa."}catch(e:CancellationException){throw e}catch(_:Exception){"Benchmark model tidak tersedia."}
                    mutable.update{value->value.copy(messages=value.messages.map{if(it.id==assistant.id)it.copy(text=result,incomplete=false,provider="aksara_local",model="native-benchmark-report")else it},lastProvider="aksara_local",lastModel="native-benchmark-report",completedRequests=value.completedRequests+1,responsePhase="finalizing")}
                    return@launch
                }
                val reviewCommand=if(effective==null && documentText.isBlank() && !hasPlugin) (AksaraContinuousLearning.command(routeQuestion,savedContext) ?: AksaraReflection.command(routeQuestion,savedContext)) else null
                if(reviewCommand!=null){
                    var reply=reviewCommand.reply
                    if(reviewCommand.updated!=null){
                        check(contextReadable) { "Memori tersulit asal belum dapat dibaca." }
                        val old=savedContext
                        savedContext=AksaraContinuousLearning.sync(reviewCommand.updated,"approved")
                        try { persistContext();if(old.memoryNotes!=savedContext.memoryNotes)derivedContext.scheduleClear();mutable.update{it.copy(memoryNotes=savedContext.memoryNotes,learning=AksaraContinuousLearning.snapshot(savedContext),summaryStatus=if(old.summary.isNotBlank()&&savedContext.summary.isBlank())"not_requested" else it.summaryStatus)} }
                        catch(e:Exception){savedContext=old;if(e is CancellationException)throw e;reply="Perubahan kemahiran gagal disimpan."}
                    }
                    mutable.update{value->value.copy(messages=value.messages.map{if(it.id==assistant.id)it.copy(text=reply,incomplete=false,provider="aksara_local",model="adaptive-reflection-v2")else it},lastProvider="aksara_local",lastModel="adaptive-reflection-v2",completedRequests=value.completedRequests+1,responsePhase="finalizing")}
                    return@launch
                }
                val learning = if(effective==null && documentText.isBlank() && !hasPlugin)
                    AksaraAdaptiveLearning.command(routeQuestion,savedContext.memoryEnabled,savedContext.memoryNotes) else null
                if(learning!=null){
                    var reply=learning.reply
                    if(learning.notes!=null){
                        check(contextReadable) { "Memori tersulit asal belum dapat dibaca." }
                        val old=savedContext
                        savedContext=AksaraContinuousLearning.sync(savedContext.copy(memoryNotes=learning.notes))
                        try {
                            persistContext()
                            mutable.update{it.copy(memoryNotes=savedContext.memoryNotes,learning=AksaraContinuousLearning.snapshot(savedContext))}
                        } catch(e:Exception){
                            savedContext=old
                            if(e is CancellationException)throw e
                            reply="Perubahan kemahiran gagal disimpan. Memori asal dikekalkan."
                        }
                    }
                    mutable.update{value->value.copy(
                        messages=value.messages.map{if(it.id==assistant.id)it.copy(text=reply,incomplete=false,provider="aksara_local",model="adaptive-learning-v1")else it},
                        lastProvider="aksara_local",lastModel="adaptive-learning-v1",completedRequests=value.completedRequests+1,responsePhase="finalizing")}
                    return@launch
                }
                val firstId = previous.firstOrNull()?.id ?: user.id
                if (!publicOnly && savedContext.sessionFirstId != firstId) {
                    savedContext = savedContext.copy(sessionFirstId = firstId, summary = "", summarizedThrough = 0, thoughtLedger = emptyList())
                }
                // An ordinary opening remains eligible for the same owner-selected memory
                // context as any other chat. Only explicit isolated tasks opt out.
                val isolatedContext = publicOnly || functionExpression!=null
                val completed = if(isolatedContext) emptyList() else ContextPolicy.withoutSupersededPairs(
                    NativeEpisodicMemory.cloudHistory(previous).filterNot { it.incomplete },
                    savedContext.learning.factStamps)
                val window = if(savedContext.memoryEnabled&&contextReadable)ContextPolicy.summaryWindow(completed.size, savedContext.summarizedThrough) else null
                val personalContextLimits=personalRoute?.let{(access,credential)->
                    PersonalContextBudget.limits(credential.profile,access,NativeMemoryIntegrity.memoryBudget(question,completed.size),question.length+(effective?.documentText?:documentText).length+pluginContext.length,personalSession?.brainChars?:0)
                }
                var inferenceHistory = completed
                val inferenceMemoryNotes = savedContext.memoryNotes
                var semanticContextEngine: UnifiedContextEngine? = null
                var indexedSemanticCorpus: List<Message> = emptyList()
                var localSemanticFactTopics: List<String> = emptyList()
                var localSemanticSkillTopics: List<String> = emptyList()
                val foregroundRecallStarted=android.os.SystemClock.elapsedRealtime()
                if (!isolatedContext && !publicOnly && ContextPolicy.canRankHistory(question, state.value.archive.size, savedContext.memoryNotes) &&
                    savedContext.memoryEnabled && contextReadable && episode == null &&
                    NativeResourceGovernor.allowEmbeddingWork(getApplication<Application>())) {
                    try {
                        mutable.update { it.copy(responsePhase = "recall") }
                        val engine = derivedContext.readyEngine()
                        val semanticCorpus = if(engine==null)emptyList() else state.value.archive.filterNot{it.id==user.id||it.id==assistant.id}
                        val retrieval=engine?.let{derivedContext.retrieveReady(it,previous,semanticCorpus,question,
                            personalContextLimits?.chars ?: NativeMemoryIntegrity.memoryBudget(question,completed.size),personalContextLimits?.turns ?: 24,
                            savedContext.learning.factStamps,inferenceMemoryNotes,state.value.sessionStarts,
                            budgetMs=(1500L-(android.os.SystemClock.elapsedRealtime()-foregroundRecallStarted)).coerceAtLeast(0L))}
                        mutable.update{it.copy(lastRetrievalMs=android.os.SystemClock.elapsedRealtime()-foregroundRecallStarted)}
                        if(retrieval!=null){
                            indexedSemanticCorpus=semanticCorpus
                            mutable.update { it.copy(
                                lastSemanticMatches = retrieval.semanticMatches.size,
                                lastGraphMatches = retrieval.graphMatches.size
                            ) }
                            inferenceHistory = retrieval.history
                            localSemanticFactTopics=(retrieval.memoryTopics+ContextPolicy.semanticFactTopics(inferenceMemoryNotes,retrieval.semanticMatches,savedContext.learning.factStamps)).distinct()
                            localSemanticSkillTopics=retrieval.skillTopics
                            semanticContextEngine = engine
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        // E5 is an optional local enhancement. Existing bounded context remains authoritative.
                        semanticContextEngine = null
                        derivedContext.resetEngine()
                        inferenceHistory = completed
                    } catch (_: LinkageError) {
                        // Unsupported/missing native ABI must fall back instead of breaking chat.
                        semanticContextEngine = null
                        derivedContext.resetEngine()
                        inferenceHistory = completed
                    }
                }
                val semanticTopics=if(!savedContext.learning.semanticEnabled)emptyList()
                else if(semanticContextEngine!=null)localSemanticSkillTopics
                else if(personalSession==null&&!isolatedContext&&question.length in 4..1000&&savedContext.memoryEnabled&&savedContext.learning.semanticEnabled&&AdaptivePoolConsent.allowed(getApplication<Application>())&&NativeResourceGovernor.allowExtraWork(getApplication<Application>())&&effective==null && documentText.isBlank() && !hasPlugin){
                    try{
                        // Optional cloud skill-topic ranking shares the same existing
                        // retrieval budget. Never stack another full wait on E5.
                        val remaining=(1500L-(android.os.SystemClock.elapsedRealtime()-foregroundRecallStarted)).coerceIn(0L,1200L)
                        if(remaining>0)withTimeoutOrNull(remaining){NativeSemanticRetrieval.rank(api,question,savedContext.learning)}?:emptyList() else emptyList()
                    }
                    catch(e:CancellationException){throw e}catch(_:Exception){emptyList()}
                }else emptyList()
                emitChatTiming("foregroundRecallMs="+(android.os.SystemClock.elapsedRealtime()-foregroundRecallStarted))
                val rawDocumentText = effective?.documentText ?: documentText
                var documentTextForInference = rawDocumentText
                if (rawDocumentText.isNotBlank() && !nativeAgent &&
                    NativeResourceGovernor.allowEmbeddingWork(getApplication<Application>())) {
                    try {
                        val documentEngine = ensureUnifiedContextEngine()
                        if (documentEngine != null) {
                            val recall = documentEngine.retrieveDocument(
                                question, rawDocumentText, effective?.documentName ?: documentName
                            )
                            if (recall.text.isNotBlank()) documentTextForInference = recall.text
                            mutable.update { it.copy(
                                lastDocumentRetrievalMs = recall.elapsedMs,
                                lastDocumentChunks = recall.totalChunks,
                                lastDocumentSelectedChunks = recall.selectedChunks
                            ) }
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        // Document extraction remains usable if optional local E5 ranking is unavailable.
                    } catch (_: LinkageError) {
                        // Keep the existing attachment path on unsupported native runtimes.
                    }
                }
                // Local E5 picks relevant product knowledge; never blocks or gates the request.
                val brainKnowledgeIds=my.aksara.nativeapp.core.concurrency.runCatchingCancellable{derivedContext.readyEngine()?.selectBrainSections(getApplication<Application>(),question)}
                    .getOrNull().orEmpty()
                val personalMediaOffer=!publicOnly&&!hasPlugin&&!localOnly&&withContext(Dispatchers.IO){
                    runCatching{PersonalProviderVault(getApplication<Application>()).personalMediaAvailable()}.getOrDefault(false)}
                // Application-issued handles for media already in this conversation (newest first) and this turn's
                // attachment, so a model can edit or animate a specific asset without ever naming a path.
                val assetRefs=if(!personalMediaOffer)emptyList() else withContext(Dispatchers.IO){
                    val ids=state.value.messages.filter{it.role=="assistant"&&it.id!=assistant.id}.map{it.id}.takeLast(40)
                    GeneratedAssetRefs.issue(ids){id->GeneratedAssetRefs.kindOf(getApplication<Application>(),id)}
                }
                val attachmentKind=if(referenceMedia)"image" else if(referenceAudio)"audio" else null
                // Short summaries of selectable MCP registrations (ids and names only); the reasoning model selects one
                // structurally instead of the message wording being matched against connector names.
                val connectorCatalogue=if((personalRoute==null&&!semanticConnector)||isolatedContext||localOnly||hasPlugin||
                    saraTurn||!nativeEligible||episode!=null)emptyList()
                    else withContext(Dispatchers.IO){my.aksara.nativeapp.core.concurrency.runCatchingCancellable{
                        McpChatTools.chatCatalogue(getApplication<Application>())}.getOrNull().orEmpty()}
                val actionOffer=SemanticNativeActions.Offer(personal=personalRoute!=null,personalMedia=personalMediaOffer,
                    publicSearch=webSearchEnabled&&personalSession?.publicResearchAllowed==true,
                    attachmentMediaOnly=!nativeEligible&&(referenceMedia||referenceAudio),web=webSearchEnabled,connectors=connectorCatalogue.isNotEmpty(),
                    // A command-phrase request was already applied natively before inference; never apply it twice.
                    memory=contextReadable&&savedContext.memoryEnabled&&!publicOnly&&!localOnly&&!saraTurn&&
                        !memoryWriteFailed&&(semanticMemory||personalRoute!=null&&!AksaraMemoryProfile.isManagementRequest(memoryQuestion)))
                // Typed proposals that are not one native tool request. Each keeps its own consent path:
                // paid media and agent tasks ask the owner; search needs the saved public-research grant.
                suspend fun typedAction(d:NativeActionDirective):ChatEvent.Done?{
                    fun local(text:String)=ChatEvent.Done(text,"aksara_local",emptyList(),model="native-action-v1",researchStatus="native_unavailable")
                    fun outcome(r:ChatAutonomousTurnRunner.Outcome)=ChatEvent.Done(r.text,"aksara_local",emptyList(),model="autonomous-runtime-v25",
                        researchStatus=if(r.success)"native_observation" else "native_unavailable",
                        toolsUsed=if(r.responseTool=="autonomous.artifact"&&!r.success)emptyList() else listOf(r.responseTool))
                    val app=getApplication<Application>()
                    return when(d.action){
                        "task.run"->if(!nativeEligible)local("Tugasan autonomi memerlukan giliran tanpa lampiran atau Skill. Tiada tugasan dijalankan.")
                            else runCatching{AutonomousCore.typed(d.args.optString("mode"),d.prompt)}.fold(
                                {task->outcome(runAutonomous(d.prompt,null,typedTask=task))},
                                {local(it.message?:"Tugasan tidak sah. Tiada tugasan dijalankan.")})
                        "media.generate"->{
                            if(!personalMediaOffer)return local("Tiada provider media peribadi yang dibenarkan. Tiada permintaan media dihantar.")
                            // Resolve an issued asset handle to real bytes; the operation becomes a genuine edit or
                            // animation of that asset, never a silent text-to-image substitute.
                            val reference=d.args.optString("reference")
                            var kind=d.args.optString("kind")
                            var input:ActiveAttachment?=effective
                            var refImage=referenceMedia
                            var refAudio=referenceAudio
                            if(reference==GeneratedAssetRefs.ATTACHMENT){
                                if(attachmentKind==null)return local("Tiada imej atau audio dilampirkan pada giliran ini. Tiada permintaan media dihantar.")
                                if(attachmentKind=="image"&&kind=="image")kind="edit"
                                if(attachmentKind=="image"&&kind=="video")kind="animate"
                            }else if(reference.isNotEmpty()){
                                val issued=assetRefs.firstOrNull{it.handle==reference}
                                    ?:return local("Rujukan aset tidak sah untuk perbualan ini. Tiada permintaan media dihantar.")
                                if(issued.kind!="image")return local("Suntingan atau penukaran video sedia ada belum disokong oleh laluan media peribadi. Tiada permintaan media dihantar.")
                                val media=withContext(Dispatchers.IO){GeneratedAssetRefs.loadImage(app,issued)}
                                    ?:return local("Aset rujukan tidak lagi tersedia atau melebihi had saiz suntingan. Tiada permintaan media dihantar.")
                                kind=when(kind){"image","edit"->"edit";"video","animate"->"animate"
                                    else->return local("Operasi ini tidak menerima imej rujukan. Tiada permintaan media dihantar.")}
                                input=ActiveAttachment(listOf("generated-"+issued.handle),"","",media,"[]",System.currentTimeMillis())
                                refImage=true;refAudio=false
                            }else if(kind in setOf("edit","animate")&&!referenceMedia)
                                return local("Pilih imej rujukan dahulu: lampirkan imej atau rujuk imej yang dijana sebelum ini. Tiada permintaan media dihantar.")
                            val proposal=PersonalMediaProposal.from(JSONObject(d.args.toString()).put("kind",kind),d.prompt,refImage,refAudio)
                            val route=withContext(Dispatchers.IO){PersonalProviderVault(app).mediaRoute(proposal)}
                                ?:return local("Model media peribadi yang dibenarkan tidak menyokong permintaan ini. Tiada permintaan media dihantar.")
                            val command=PersonalMediaRequest.commandFor(route.second.profile,proposal)
                                ?:return local("Model media peribadi yang dibenarkan tidak menyokong parameter ini. Tiada permintaan media dihantar.")
                            val mediaApi=if(personalSession!=null&&route.second.profile==personalRoute?.second?.profile)api
                                else this@ChatViewModel.api.withPersonal(PersonalInferenceSession(app,route.first,route.second))
                            outcome(runAutonomous(command,command,mediaApi,attachment=input))
                        }
                        "memory.manage"->{
                            if(personalRoute==null&&!AdaptivePoolConsent.allowed(app))return local("Perkongsian konteks dimatikan. Tiada perubahan disimpan.")
                            if(!contextReadable||!savedContext.memoryEnabled)return local("Memori dimatikan. Tiada perubahan disimpan.")
                            val old=savedContext
                            val learned=AksaraMemoryProfile.applyTypedProposal(old.memoryNotes,memoryQuestion,d.args)
                                ?:return local("Perubahan memori tidak dapat dipadankan dengan tepat kepada kata-kata anda. Tiada perubahan disimpan.")
                            if(learned==old.memoryNotes)return local("Memori sudah sepadan. Tiada perubahan disimpan.")
                            val updated=AksaraContinuousLearning.sync(AksaraContinuousLearning.stampFactChanges(old,learned,user.at,user.id,
                                if(d.args.optString("op")=="replace")"correction" else AksaraMemoryProfile.revisionKind(memoryQuestion)),"owner")
                            // Never enqueue the same user turn for a second, deferred memory mutation.
                            val next=updated.copy(learning=updated.learning.copy(
                                pendingMemorySources=updated.learning.pendingMemorySources-user.id))
                            try{
                                withContext(NonCancellable){commitOwnerMemory(old,next)}
                                derivedContext.ownerMemoryChanged(old.memoryNotes,next.memoryNotes)
                            }catch(e:CancellationException){throw e}
                            catch(_:Exception){return local("Gagal menyimpan memori pengguna. Tiada perubahan disahkan.")}
                            val removed=old.memoryNotes.lines().filter{it.isNotBlank()&&it !in next.memoryNotes.lines()}.size
                            val added=next.memoryNotes.lines().filter{it.isNotBlank()&&it !in old.memoryNotes.lines()}
                            val text=when(d.args.optString("op")){
                                "delete"->"Memori dipadam ($removed entri)."
                                "replace"->"Memori dikemas kini: "+added.joinToString("; "){it.substringAfter(" => ",it)}
                                else->"Memori disimpan: "+added.joinToString("; "){it.substringAfter(" => ",it)}
                            }
                            ChatEvent.Done(text,"aksara_local",emptyList(),model="native-memory-v1",researchStatus="native_observation",
                                toolsUsed=listOf("memory."+d.args.optString("op")))
                        }
                        "connector.use"->{
                            if(personalRoute==null&&!AdaptivePoolConsent.allowed(app))return local("Perkongsian konteks dimatikan. Tiada tindakan connector dihantar.")
                            // The proposal selects a connector; it never authorizes. The owner's original words stay the
                            // request for privacy admission, and every connector action keeps its approval card.
                            val connector=d.args.optString("connector")
                            if(connectorCatalogue.none{it.first==connector})
                                return local("Connector yang dicadangkan tidak didaftarkan untuk giliran ini. Tiada tindakan connector dihantar.")
                            mutable.update{v->v.copy(messages=v.messages.map{if(it.id==user.id)it.copy(researchStatus="mcp_private_request")else it})}
                            withContext(NonCancellable){persistArchive()}
                            McpChatTools.run(app,api,mcpQuestion,
                                checkpointWrite={receipt->checkpointConnectorWrite(requestId,assistant.id,receipt)},
                                approve={proposal->if(activeRequestId==requestId)awaitMcpApproval(proposal) else false},
                                onToolIdentity={id,server,tool->
                                    if(activeRequestId==requestId)mutable.update{it.copy(executionToolNames=it.executionToolNames+(id to (server to tool)))}},
                                progress={tool,status->
                                    if(activeRequestId==requestId)mutable.update{it.copy(responsePhase="native_tool",executionTools=it.executionTools+(tool to status))}},
                                targetIds=listOf(connector))
                                ?:local("Connector tidak menghasilkan keputusan. Tiada tindakan connector dihantar.")
                        }
                        "web.search"->{
                            val query=d.prompt
                            if(!webSearchEnabled)local("Web Search dimatikan dalam tetapan. Tiada carian dibuat.")
                            else if(personalSession==null||!personalSession.publicResearchAllowed||query.isBlank()||!api.canSharePublicResearchTopic(query)||!publicEvidenceEligible(query))
                                local("Carian awam tidak dibenarkan untuk pertanyaan ini pada laluan peribadi. Tiada data dihantar.")
                            else DeepResearchEngine.collaboratePublic(api,query){tool,status->
                                if(activeRequestId==requestId)mutable.update{it.copy(executionTools=it.executionTools+(tool to status))}
                            }
                        }
                        "live.weather","live.prayer"->{
                            if(!webSearchEnabled)return local("Web Search dimatikan dalam tetapan. Tiada fakta langsung diambil.")
                            var zone:String?=null
                            if(d.prompt.isBlank()){
                                // Device-location weather and today's prayer times run natively (no coordinates leave
                                // the device for Aksara). Prayer for another day sends only the device-detected zone.
                                if(d.action!="live.prayer")return local("Nyatakan nama tempat untuk ramalan ini.")
                                if(!my.aksara.nativeapp.feature.today.hasTodayLocationPermission(app))
                                    return local("Kebenaran lokasi belum diberikan. Nyatakan nama tempat atau benarkan lokasi dalam Dashboard.")
                                val loc=withTimeoutOrNull(3_500L){my.aksara.nativeapp.feature.today.todayLocation(app)}
                                    ?:return local("Lokasi semasa tidak tersedia. Nyatakan nama tempat.")
                                zone=withTimeoutOrNull(8_000L){runCatching{my.aksara.nativeapp.feature.today.TodayRepository(app).prayerZone(loc)}.getOrNull()}
                                    ?:return local("Zon solat JAKIM untuk lokasi semasa tidak dapat dikesan. Nyatakan nama tempat.")
                            }
                            LiveFactAction.fetch(this@ChatViewModel.api,d,true,zone)
                        }
                        else->null
                    }
                }
                val payload = inferencePayload.build(
                    functionExpression?.let{"guna function calling: kira "+it}?:question,
                    functionExpression?.let{"guna function calling: kira "+it}?:publicQuestion, publicOnly, isolatedContext, acceptedAmbient, inferenceHistory,
                    completed, inferenceMemoryNotes, documentTextForInference, documentText, documentName,
                    effective, pluginContext, hasPlugin, semanticTopics, semanticContextEngine != null,
                    personalContextLimits, personalRoute, nativeEligible, semanticResolved, episode != null,
                    episode?.cloud == true, recalled, requestId,localSemanticFactTopics,sara=saraTurn,knowledgeIds=brainKnowledgeIds,actionOffer=actionOffer)
                payload.put("webSearchEnabled",webSearchEnabled)
                if(payload.optJSONArray("allowedNativeHandoffActions")?.let{a->(0 until a.length()).any{a.optString(it)=="media.generate"}}==true)
                    payload.put("actionAssets",GeneratedAssetRefs.describe(assetRefs,attachmentKind))
                if(connectorCatalogue.isNotEmpty()&&payload.optJSONArray("allowedNativeHandoffActions")?.let{a->
                    (0 until a.length()).any{a.optString(it)=="connector.use"}}==true)payload.put("actionConnectors",org.json.JSONArray().also{a->
                    connectorCatalogue.forEach{(id,name)->a.put(JSONObject().put("id",id).put("name",name))}})
                payload.put("nativeLifecycleEvents",true)
                val transportInline=if(pendingOwnerSynthesis!=null&&!localOnly&&
                    !isolatedContext&&!publicOnly&&effective==null&&!hasPlugin&&episode==null&&functionExpression==null&&
                    AdaptivePoolConsent.allowed(getApplication<Application>())&&InlineMemoryFrame.eligible(payload))
                    InlineMemoryFrame()else null
                transportInline?.let{payload.put("inlineMemoryNonce",it.nonce)}
                if(planFallback)mutable.update{v->v.copy(nativeTrace=v.nativeTrace?.let{trace->trace.copy(audit=trace.audit+("Fallback from" to "ChatGPT (Codex)"))})}
                renderer = pending.startRenderer(this)
                if (activeRequestId == requestId)
                    mutable.update { it.copy(responsePhase = if(personalSession!=null)"provider_connecting" else "connecting") }
                inferenceStarted = android.os.SystemClock.elapsedRealtime()
                val admissionStarted=state.value.operationStartedElapsedMs
                emitChatTiming("preTransportMs="+(admissionStarted?.let{(inferenceStarted-it).coerceAtLeast(0L)}?:-1L))
                checkpoint = pending.startCheckpoint(this)
                val transportOutcome = inferenceTransport.collect(api, nativeBridge, payload, question, publicQuestion,
                    publicOnly, personalSession != null, effective, documentText, hasPlugin, nativeEligible,
                    semanticResolved, episode != null, assistant.id, pending,
                    isCurrentRequest = { activeRequestId == requestId },
                    elapsedMs = { android.os.SystemClock.elapsedRealtime()-inferenceStarted },
                    inlineMemory=transportInline,
                    adaptiveSharingAllowed={AdaptivePoolConsent.allowed(getApplication<Application>())},
                    actionHandler={directive->typedAction(directive)},
                    finalizeDelegated = if(planSelected&&personalSession==null&&!publicOnly&&!hasPlugin&&effective!=null&&planAttachment==null&&
                        ChatGptTrialOwner.blocked.isBlank()&&personalRoute==null){
                        { observation ->
                            val handoff=if(!observation.partial&&ChatGptTrialOwner.routeSelected&&ChatGptTrialOwner.chosen==planModel&&observation.nativeAction==null&&observation.studioImageId==null&&observation.toolsUsed.all{it in setOf("consented_image_fallback","consented_inline_media")}&&
                                observation.researchStatus !in setOf("native_unavailable","native_partial","research_partial")&&observation.sources.isEmpty())
                                ChatGptPlanRouting.delegatedAttachment(question,observation.reply,observation.provider,planModel,sara=saraTurn,listed=planCatalogueModel!=null,selectedRouteAuthorized=effective?.sharingAuthorized==true&&AdaptivePoolConsent.allowed(getApplication<Application>()))else null
                            if(handoff==null)observation else try{
                                mutable.update{it.copy(responsePhase="connecting")}
                                val (model,turn)=ChatGptTrialOwner.respondTurn(handoff)
                                if(turn.calls.isNotEmpty()||turn.text.isBlank())observation else observation.copy(reply=turn.text+
                                    "\n\nBerdasarkan analisis lampiran daripada "+observation.provider+".",
                                    provider="chatgpt_plan",model=model,nativeAudit=observation.nativeAudit+
                                        mapOf("Access mode" to "ChatGPT (Codex)","Delegated observation provider" to observation.provider,
                                            "Delegated observation model" to observation.model,"Raw attachment shared with ChatGPT" to "No"))
                            }catch(e:CancellationException){throw e}catch(_:Exception){observation}
                        }
                    }else null)
                val finished=transportOutcome.finished
                pendingInlineProposal=transportOutcome.inlineProposal
                if(planFallback&&finished!=null&&activeRequestId==requestId)mutable.update{v->v.copy(messages=v.messages.map{m->
                    if(m.id==assistant.id)m.copy(fallbackUsed=true)else m},nativeTrace=v.nativeTrace?.let{trace->trace.copy(audit=trace.audit+("Fallback from" to "ChatGPT (Codex)"))})}
                // Optional work follows the durable completion boundary. A new turn can
                // cancel it; the canonical archive and pending memory source IDs survive.
                if(finished!=null&&!finished.partial&&!isolatedContext&&savedContext.memoryEnabled&&contextReadable&&activeRequestId==requestId){
                    val indexEngine=semanticContextEngine
                    val indexCorpus=indexedSemanticCorpus
                    val indexEligible=indexEngine!=null&&!publicOnly&&effective==null&&documentText.isBlank()&&!hasPlugin&&episode==null
                    val summaryEligible=personalSession==null&&window!=null
                    val reflectionEligible=episode==null&&effective==null&&documentText.isBlank()&&!hasPlugin
                    deferredTurnMaintenance={current->
                        if(indexEligible&&current()){
                            try{
                                val completedAssistant=assistant.copy(text=finished.reply,incomplete=false,provider=finished.provider,model=finished.model)
                                ChatPerformanceTrace.section("aksara.chat.index_completed_turn"){derivedContext.indexCompletedTurn(indexEngine,indexCorpus,user,completedAssistant)}
                            }catch(e:CancellationException){throw e}catch(_:Exception){derivedContext.invalidateFingerprint()}
                        }
                        if(summaryEligible&&window!=null&&current()&&NativeResourceGovernor.allowExtraWork(getApplication<Application>())){
                            ChatPerformanceTrace.section("aksara.chat.summary"){contextMaintenance.summarizeNative(api,completed,window,current)}
                        }
                        if(reflectionEligible&&current()){
                            ChatPerformanceTrace.section("aksara.chat.reflection"){
                                contextMaintenance.review(api,question,finished,previous,user,assistant,payload,
                                    hasPersonalSession=personalSession!=null,isCurrentRequest=current)
                            }
                        }
                    }
                }
            } catch (e: TimeoutCancellationException) {
                if(finishedAnswer(state.value.messages,assistant.id))return@launch
                if(!publicOnly && contextReadable && savedContext.memoryEnabled && effective==null && !finishedAnswer(state.value.messages,assistant.id))savedContext=AksaraContinuousLearning.failed(savedContext,"watchdog-timeout")
                mutable.update { it.copy(nativeTrace=it.nativeTrace?.copy(outcome="timeout"),failedRequests=it.failedRequests+1,learning=AksaraContinuousLearning.snapshot(savedContext),error="Had masa respons dicapai. Teks separa dikekalkan; guna Retry jika perlu.") }
                NativeRuntimeBus.publishNotice(WorkspaceNoticeKind.RESPONSE_INTERRUPTED)
            } catch (e: CancellationException) {
                if(!finishedAnswer(state.value.messages,assistant.id)){
                    NativeRuntimeBus.publishNotice(WorkspaceNoticeKind.RESPONSE_STOPPED)
                    if(activeRequestId==requestId&&saraTurn&&state.value.saraReceiptId=="sara.di.cancellation.requested"){
                        showSaraReceipt(if(localOnly&&!nativeDeterministic&&state.value.executionTools.isEmpty())"sara.di.cancellation.confirmed" else "sara.di.cancellation.unconfirmed")
                    }
                }
                mutable.update { it.copy(nativeTrace=if(finishedAnswer(it.messages,assistant.id))it.nativeTrace else it.nativeTrace?.copy(outcome="cancelled"),error = if(finishedAnswer(it.messages,assistant.id)) null else "Penjanaan dihentikan. Teks separa dikekalkan.") }
            } catch (e: Exception) {
                if(finishedAnswer(state.value.messages,assistant.id))return@launch
                if(!publicOnly && contextReadable && savedContext.memoryEnabled && effective==null && !finishedAnswer(state.value.messages,assistant.id)){
                    savedContext=AksaraContinuousLearning.failed(savedContext,if(e is ApiFailure)"backend" else "transport-or-storage")
                }
                mutable.update { it.copy(failedRequests=it.failedRequests+1,learning=AksaraContinuousLearning.snapshot(savedContext)) }
                val retry = ChatFailurePolicy.retrySeconds((e as? ApiFailure)?.retryAfter)
                val recovery=ChatFailurePolicy.recovery((e as? ApiFailure)?.status)
                mutable.update{it.copy(nativeTrace=it.nativeTrace?.copy(outcome="failed",http=(e as? ApiFailure)?.status))}
                val publicHint = if(!publicOnly && (e.message.orEmpty().contains("protected context",true)||e.message.orEmpty().contains("Gemini sahaja",true)) && effective==null && documentText.isBlank() && !hasPlugin && state.value.messages.lastOrNull{it.id==assistant.id}?.text.isNullOrBlank()) " Untuk soalan umum yang tidak perlukan sejarah atau memori, taip /umum diikuti soalan. Jangan sertakan maklumat peribadi." else ""
                val message = (e.message ?: "Sambungan gagal. Cuba lagi.") + " " + recovery + publicHint +
                    if(retry != null && retry > 0) " Cuba semula selepas "+retry+" saat." else ""
                mutable.update { it.copy(error = message) }
                NativeRuntimeBus.publishNotice(WorkspaceNoticeKind.RESPONSE_INTERRUPTED)
            } finally {
                finalizeChatRequest(requestId,user,assistant,backgroundChat,renderer,checkpoint,pending,inferenceStarted,pendingOwnerSynthesis,pendingInlineProposal,learnAnswer=!publicOnly)
            }
        }
        return true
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
        fun authorized()=contextReadable&&savedContext.memoryEnabled&&AdaptivePoolConsent.allowed(app)&&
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
            result.optString("reply").takeIf{result.optString("provider") in NativeRequestPolicy.memoryProposalProviders}
        }
    }
    private data class OwnerCapture(val synthesis:String?=null,val failed:Boolean=false,val receipt:Boolean=false,val savedEntries:List<String> = emptyList())

    private suspend fun captureOwnerMemory(memoryQuestion:String,user:Message,localOnly:Boolean,
        explicitMemorySave:Boolean,nativeDeterministic:Boolean,eligible:Boolean,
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
            val synthesis=if(!explicitMemorySave&&!nativeDeterministic&&
                AksaraMemoryProfile.synthesisPrompt(memoryQuestion)!=null)memoryQuestion else null
            if(synthesis!=null&&user.id !in old.learning.pendingMemorySources){
                val queued=old.copy(learning=old.learning.copy(pendingMemorySources=old.learning.pendingMemorySources+user.id))
                try{commitOwnerMemory(old,queued)}
                catch(e:CancellationException){throw e}
                catch(_:Exception){mutable.update{it.copy(error="Memory consolidation checkpoint could not be saved.")}}
            }
            return OwnerCapture(synthesis)
        }
        val saraWrite=user.saraExperience==true&&explicitMemorySave
        if(saraWrite)showSaraReceipt("sara.di.memory_write.save_pending",60_000L)
        val captured=AksaraContinuousLearning.sync(AksaraContinuousLearning.stampFactChanges(old,learned,user.at,user.id,AksaraMemoryProfile.revisionKind(memoryQuestion)),"owner")
        // Fast capture stays authoritative and immediate. Its source can still
        // receive additive local enrichment after the answer; no extra cloud call.
        val pending=AksaraMemoryProfile.deferredEnrichmentSources(captured.learning.pendingMemorySources,user.id,
            memoryQuestion,explicitMemorySave,nativeDeterministic)
        val next=if(pending==captured.learning.pendingMemorySources)captured else
            captured.copy(learning=captured.learning.copy(pendingMemorySources=pending))
        try{
            commitOwnerMemory(old,next)
            if(saraWrite)showSaraReceipt("sara.di.memory_write.save_confirmed")
            derivedContext.ownerMemoryChanged(old.memoryNotes,next.memoryNotes)
        }catch(e:CancellationException){throw e}
        catch(_:Exception){if(saraWrite)showSaraReceipt("sara.di.memory_write.save_failed");mutable.update{it.copy(error="Gagal menyimpan memori pengguna.")};return OwnerCapture(failed=true)}
        return OwnerCapture(synthesis=memoryQuestion.takeIf{user.id in pending},receipt=true)
    }

    // Keep cleanup in a separate suspend method. The send coroutine has many
    // early returns and JVM bytecode otherwise duplicates the inlined finally.
    private suspend fun finalizeChatRequest(requestId:String,user:Message,assistant:Message,
        backgroundChat:Boolean,renderer:Job?,checkpoint:Job?,pending:ChatStreamCoordinator,
        inferenceStarted:Long,pendingOwnerSynthesis:String?,pendingInlineProposal:String?,learnAnswer:Boolean) {
        if(backgroundChat)ChatForegroundService.finish(getApplication<Application>(),requestId)
        renderer?.cancel()
        checkpoint?.cancel()
        pending.flush() // Stop/error must never discard the last streamed token.
        // Commit only an already-returned inline proposal. Additional model inference
        // is handled by the existing durable pending-source Dreaming queue after idle.
        val synthesisInput=pendingOwnerSynthesis
        if(synthesisInput!=null&&pendingInlineProposal!=null&&activeRequestId==requestId&&currentCoroutineContext().isActive&&
            contextReadable&&savedContext.memoryEnabled&&finishedAnswer(state.value.messages,assistant.id)){
            try{
                val priorNotes=savedContext.memoryNotes
                val accepted=contextMaintenance.commitInlineOwnerFact(synthesisInput,user.at,user.id,pendingInlineProposal){
                    activeRequestId==requestId&&contextReadable&&AdaptivePoolConsent.allowed(getApplication<Application>())
                }
                if(accepted&&priorNotes!=savedContext.memoryNotes)derivedContext.ownerMemoryChanged(priorNotes,savedContext.memoryNotes)
            }catch(_:CancellationException){/* canonical archive cleanup still runs */}
        }
        if (activeRequestId == requestId) {
            mutable.update { value ->
                val failureClass = when (value.nativeTrace?.outcome) {
                    "timeout" -> "timeout"
                    "cancelled" -> "cancelled"
                    "failed" -> if (value.nativeTrace.http != null) "backend" else "transport"
                    "unavailable" -> "provider_unavailable"
                    "partial" -> "partial"
                    else -> null
                }
                val elapsed = (android.os.SystemClock.elapsedRealtime() - inferenceStarted)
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
                check(storageReadable) { "Fail sesi asal belum dapat dibaca." }
                persistArchive()
                // Queue only the archive ID; no extraction or inference on the answer path.
                if(learnAnswer&&activeRequestId==requestId&&contextReadable&&savedContext.memoryEnabled&&
                    state.value.messages.any{it.id==assistant.id&&DreamingKnowledge.eligible(it)}){
                    val ledger=savedContext.learning
                    savedContext=savedContext.copy(learning=ledger.copy(pendingDreamingAnswers=
                        (ledger.pendingDreamingAnswers+assistant.id).distinct().takeLast(DreamingKnowledge.MAX_PENDING)))
                }
                persistContext()
                mutable.update{it.copy(learning=AksaraContinuousLearning.snapshot(savedContext))}
            } catch (_: Exception) {
                mutable.update { current -> current.copy(error = current.error
                    ?: "Sesi belum berjaya disimpan. Mesej kekal di skrin.") }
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
                        providerProposal=if(AdaptivePoolConsent.allowed(getApplication<Application>())){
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

    // Reload the exact, bundled skill data for an explicit retry/edit only. A concurrent
    // send, session change or deletion invalidates the pending replay before dispatch.
    private fun replaySelectedSkills(original:Message, onReady:(String)->Boolean):Boolean {
        val digest=original.selectedSkillDigest
        if(digest==null){
            if(original.selectedSkillIds.isEmpty())return onReady("")
            mutable.update{it.copy(error="Reselect the original Skills before retrying.")};return false
        }
        if(original.selectedSkillIds.isEmpty()){
            mutable.update{it.copy(error="Reselect the original Skills before retrying.")};return false
        }
        val snapshot=state.value.messages
        val epoch=eraseEpoch
        val generation=++journeyGeneration
        viewModelScope.launch {
            val guide=try{OfficialSkillLibrary.replay(getApplication<Application>(),original.selectedSkillIds,digest)}
                catch(e:CancellationException){throw e}catch(_:Exception){null}
            if(epoch!=eraseEpoch||generation!=journeyGeneration||archiveMutation||state.value.busy||!storageReadable||state.value.messages!=snapshot)return@launch
            if(guide==null){mutable.update{it.copy(error="Original Skills could not be verified. Reselect them before retrying.")};return@launch}
            onReady(guide)
        }
        return true
    }

    /** Edit creates a fork, never silently rewrites an already encrypted session. */
    fun forkAndSendFrom(userId: String, revisedQuestion: String): Boolean {
        val snapshot = state.value
        val original = snapshot.messages.firstOrNull { it.id == userId } ?: return false
        if (!snapshot.loaded || snapshot.busy || archiveMutation || !storageReadable || !ChatBranching.editable(original)) {
            mutable.update { it.copy(error = "Mesej ini tidak boleh diedit. Lampiran asal perlu dimuat naik semula.") }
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
        return replaySelectedSkills(original){guide->
            openBranch(prefix)
            send(question,pluginContext=guide,ambientContext=replyContext,forceLocal=LocalChatRoute.privateReplay(original,snapshot.messages),replaySara=original.saraExperience.takeIf{question==original.text.trim()},selectedSkillIds=original.selectedSkillIds,replayMode=original.routingMode)
        }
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
                val rows=try{withContext(Dispatchers.IO){loadLocalJourneys(getApplication<Application>(),BuildConfig.CORTEX_PREVIEW)}}catch(e:CancellationException){throw e}catch(_:Exception){mutable.update{it.copy(error="Quote tidak dapat dibaca.")};return@launch}
                val next=rows.filter{it.group=="philosophy"&&it.answer!=target.text}.randomOrNull()?:return@launch
                if(generation!=journeyGeneration||epoch!=eraseEpoch||archiveMutation||state.value.busy||state.value.messages.lastOrNull()!=target)return@launch
                mutable.update{it.copy(messages=it.messages.dropLast(1)+target.copy(text=next.answer),nextJourney=null)}
                try{persistArchive()}catch(e:CancellationException){throw e}catch(_:Exception){mutable.update{it.copy(error="Quote belum berjaya disimpan.")}}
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
            return replaySelectedSkills(original){guide->
                if(activeAttachment!=retained||!AttachmentContinuity.receiptValid(retained,System.currentTimeMillis()))return@replaySelectedSkills false
                openBranch(prefix)
                send(prompt,retained.documentText,retained.documentName,JSONArray(retained.mediaJson),JSONArray(retained.receiptsJson),retained.names,pluginContext=guide,attachmentSharing=retained.sharingAuthorized,replaySara=original.saraExperience,selectedSkillIds=original.selectedSkillIds,replayMode=original.routingMode).also{if(it&&state.value.busy&&state.value.saraTurn)showSaraReceipt("sara.di.retry.active")}
            }
        }
        val question = ChatBranching.questionForRegeneration(state.value.messages, answerId)
        if(question==null) {
            mutable.update { it.copy(error = "Jawapan ini tidak boleh dijana semula tanpa lampiran asal. Muat naik lampiran sekali lagi.") }
            return false
        }
        return forkAndSendFrom(question.id, question.text).also{if(it&&state.value.busy&&state.value.saraTurn)showSaraReceipt("sara.di.retry.active")}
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
                mutable.update { it.copy(error = "Cabang baharu belum berjaya disimpan; teks masih ada di skrin.") }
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
                resumedFromHistory = false, nextJourney = null,
                summaryStatus = "not_requested", error = null))
        }
    }

    fun exportSessions(startId: String? = null): String = sessionMutations.exportSessions(startId)
    suspend fun deleteSession(startId: String): Boolean = sessionMutations.deleteSession(startId)
    suspend fun deleteMessage(id:String):Boolean {
        val removed=sessionMutations.deleteMessage(id)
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
            if(saraExperienceSelected())showSaraReceipt("sara.di.completion.draft")
            true
        } catch(e:Exception) {
            if(e is CancellationException)throw e
            mutable.update{it.copy(error="Draf gagal disulitkan: "+(e.message?:"cuba lagi").take(110))}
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
            mutable.update{it.copy(error="Draf gagal dipadam: "+(e.message?:"cuba lagi").take(110))}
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
    fun stop() {
        if(state.value.saraTurn&&state.value.busy&&requestJob?.isActive==true)
            showSaraReceipt("sara.di.cancellation.requested",60_000L)
        observedAutonomousId?.takeIf{it==AutonomousMediaService.activeId()}?.let{AutonomousMediaService.stop(getApplication<Application>(),it)}
        requestJob?.cancel()
    }
    private fun recoverAutonomousMessages(context: Application, messages: List<Message>): List<Message> =
        ChatAutonomousRecovery.recover(context, messages)
}
