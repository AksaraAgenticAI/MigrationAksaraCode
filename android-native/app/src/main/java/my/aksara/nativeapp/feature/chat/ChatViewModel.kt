package my.aksara.nativeapp.feature.chat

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
import my.aksara.nativeapp.feature.today.hasTodayLocationPermission
import my.aksara.nativeapp.feature.today.todayLocation
import kotlin.math.round
import my.aksara.engine.voice.VoiceContextTurn
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

data class ChatState(val messages: List<Message> = emptyList(), val archive: List<Message> = emptyList(), val busy: Boolean = false,
    val error: String? = null, val providers: List<Pair<String, String>> = emptyList(), val providerDetails: Map<String, String> = emptyMap(), val providerHealth: ProviderHealthSnapshot? = null, val sessionStarts: List<String> = emptyList(), val mode: String = "adaptive", val loaded: Boolean = false, val nextJourney: String? = null,
    val memoryEnabled: Boolean = true, val memoryNotes: String = "", val summaryStatus: String = "not_requested",
    val learning:LearningSnapshot=LearningSnapshot(),
    val resumedFromHistory: Boolean = false,
    val lastProvider: String = "", val lastModel: String = "", val lastResearchStatus: String = "", val lastToolsUsed: List<String> = emptyList(),
    val lastEvidenceLevel: String = "not_checked", val lastReviewApplied: Boolean? = null,
    val capabilities: List<P3Intelligence.Capability> = emptyList(),
    val modelRegistry: List<P3Intelligence.ModelInfo> = emptyList(),
    val pendingDrafts: List<PendingDraft> = emptyList(),
    val completedRequests: Int = 0, val failedRequests: Int = 0,
    val executionTools:Map<String,String> = emptyMap(), val nativeTrace:NativeRequestTrace?=null, val responsePhase: String = "idle", val lastRequestMs:Long?=null, val lastFirstTokenMs:Long?=null, val healthRoundTripMs:Long?=null, val providerRefreshing:Boolean=false,
    val restoredWorkspace:my.aksara.nativeapp.core.storage.WorkspaceCheckpoint?=null,
    val lastRetrievalMs:Long?=null, val lastSemanticMatches:Int=0, val lastGraphMatches:Int=0,
    val lastDocumentRetrievalMs:Long?=null, val lastDocumentChunks:Int=0, val lastDocumentSelectedChunks:Int=0)

/** Real request stages only; no simulated provider connection or fake progress %. */
internal object ChatResponseLifecycle {
    fun label(phase:String):String = when(phase) {
        "saving" -> "Menyimpan mesej"
        "context" -> "Menyediakan konteks"
        "recall" -> "Mencari ingatan sesi setempat"
        "embedding_install" -> "Memasang model semantik E5-Small"
        "native_tool" -> "Menyemak modul native"
        "semantic_intent" -> "Memahami niat · Semantic Routing"
        "connecting" -> "Menghubungi backend"
        "streaming" -> "Menjana respons"
        "finalizing" -> "Menyimpan jawapan"
        "reflecting" -> "Menilai pengalaman"
        else -> ""
    }
}
class ChatViewModel(app: Application) : AndroidViewModel(app) {
    internal val ambient=AmbientController(app)
    private val api = ChatApi(BuildConfig.API_ORIGIN)
    private val nativeBridge = AksaraNativeSystemBridge(app, api)
    private val mcpApprovalState = MutableStateFlow<McpChatTools.Approval?>(null)
    internal val mcpApproval = mcpApprovalState.asStateFlow()
    private var mcpApprovalDecision: CompletableDeferred<Boolean>? = null
    internal fun resolveMcpApproval(id: String, approved: Boolean) {
        if (mcpApprovalState.value?.id != id) return
        mcpApprovalDecision?.complete(approved)
        mcpApprovalState.value = null
    }
    private suspend fun awaitMcpApproval(approval: McpChatTools.Approval): Boolean {
        val decision = CompletableDeferred<Boolean>()
        mcpApprovalDecision = decision
        mcpApprovalState.value = approval
        return try { withTimeoutOrNull(120_000L) { decision.await() } ?: false }
        finally {
            if (mcpApprovalDecision === decision) {
                mcpApprovalDecision = null
                mcpApprovalState.value = null
            }
        }
    }
    private val deviceLink=DeviceLinkSession()
    private var remoteJob:Job?=null
    private var linkJob:Job?=null
    private var remoteEpoch=0L
    private val store = SessionStore(app)
    private val contextStore = SessionContextStore(app)
    private val semanticVectorIndex = my.aksara.nativeapp.core.storage.VectorIndexStore(app)
    private val knowledgeGraphStore = my.aksara.engine.knowledgegraph.SqliteKnowledgeGraphStore(app)
    private val embeddingInstallMutex = Mutex()
    private var unifiedContextEngine: UnifiedContextEngine? = null
    private var indexedContextFingerprint: String? = null
    private var indexClearJob: Job? = null
    private val derivedIndexMutex = Mutex()

    /** Canonical sessions are authoritative; derived recall can always be rebuilt. */
    private suspend fun clearDerivedContext() {
        indexedContextFingerprint = null
        derivedIndexMutex.withLock {
            withContext(Dispatchers.IO + NonCancellable) {
                val vector = runCatching { semanticVectorIndex.clear() }
                val graph = runCatching { knowledgeGraphStore.clear() }
                vector.getOrThrow()
                graph.getOrThrow()
            }
        }
    }
    private val pendingStore = PendingDraftStore(app)
    private val pendingMutex = Mutex()
    private var pendingReadable = true
    private val contextMutex = Mutex()
    private val archiveMutex = Mutex()
    private val workspaceCheckpointMutex=Mutex()
    private var workspaceCheckpointJob:Job?=null
    private var workspaceCheckpointReadable=true
    internal fun checkpointWorkspace(draft:String,index:Int,offset:Int,follow:Boolean,flush:Boolean=false) {
        val current=state.value
        if(!current.loaded||!storageReadable||!workspaceCheckpointReadable||archiveMutation)return
        val justSent=current.busy && current.messages.lastOrNull{it.role=="user"}?.text?.substringBefore("\n\n[Lampiran: ")==draft
        val checkpoint=my.aksara.nativeapp.core.storage.WorkspaceCheckpoint.capture(current.messages,if(justSent)"" else draft,index,offset,follow)
        workspaceCheckpointJob?.cancel()
        workspaceCheckpointJob=viewModelScope.launch {
            try {
                if(!flush)delay(220)
                workspaceCheckpointMutex.withLock { withContext(NonCancellable){store.writeWorkspaceCheckpoint(checkpoint)} }
            } catch(e:CancellationException){throw e}
            catch(_:Exception){workspaceCheckpointReadable=false;mutable.update{it.copy(error="Workspace checkpoint could not be saved")}}
        }
    }
    private var savedContext = SavedConversationContext()
    private var contextReadable = true
    private val thinkingPrefs=app.getSharedPreferences("aksara_native_thinking",android.content.Context.MODE_PRIVATE)
    private val mutable = MutableStateFlow(ChatState(mode=thinkingPrefs.getString("mode","adaptive")?.takeIf{it in setOf("cahaya","adaptive","gelap")} ?: "adaptive"))
    val state = mutable.asStateFlow()
    private var requestJob: Job? = null
    private var archiveMutation = false
    private var journeyGeneration=0L
    @Volatile private var eraseEpoch = 0L
    private var activeRequestId: String? = null
    private var observedAutonomousId:String?=null
    private val providerRefreshGate = LatestRefreshGate()
    private var providerRefreshJob: Job? = null
    private var providerRefreshIsProbe = false
    private var storageReadable = true
    private var activeAttachment: ActiveAttachment? = null
    init {
        runCatching{ProviderTelemetry.initialize(app)}
        NativeInferenceScheduler.configure { NativeResourceGovernor.parallelism(app) }
        viewModelScope.launch {
            try {
                val snapshot = withContext(Dispatchers.IO) { store.loadSnapshot() }
                val archive = withContext(Dispatchers.IO){recoverAutonomousMessages(app,snapshot.messages)}
                try { savedContext = AksaraContinuousLearning.restore(withContext(Dispatchers.IO) { contextStore.load() }) }
                catch (e: CancellationException) { throw e }
                catch (_: Exception) {
                    contextReadable = false
                    savedContext=SavedConversationContext(memoryEnabled=false)
                    mutable.update { it.copy(error = "Tetapan konteks tersulit tidak dapat dibaca. Fail asal dikekalkan.") }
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
                val workspace=try { store.readWorkspaceCheckpoint() }
                    catch(e:CancellationException){throw e}
                    catch(_:Exception){workspaceCheckpointReadable=false;null}
                val restored=workspace?.let{saved->groupSessions(archive,snapshot.sessionStarts).firstOrNull{it.startId==saved.sessionId}?.messages}.orEmpty()
                val acceptedWorkspace=workspace?.takeIf{it.matches(restored,archive)}
                mutable.update { it.copy(archive = archive, sessionStarts = snapshot.sessionStarts, loaded = true,
                    messages=restored,restoredWorkspace=acceptedWorkspace,
                    memoryEnabled = savedContext.memoryEnabled && contextReadable, memoryNotes = if(contextReadable)savedContext.memoryNotes else "",
                    learning=AksaraContinuousLearning.snapshot(savedContext),
                    pendingDrafts = drafts) }
                if(archive!=snapshot.messages)persistArchive()
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) {
                storageReadable = false
                mutable.update { it.copy(error = "Sesi tersimpan belum dapat dibaca. Fail asal dikekalkan.", loaded = true) }
            }
        }
        viewModelScope.launch { DeviceLinkForeground.active.collect { active -> if(!active){remoteEpoch++;remoteJob?.cancel();remoteJob=null;linkJob?.cancel();deviceLink.pause()} } }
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
    private suspend fun ensureUnifiedContextEngine(): UnifiedContextEngine? =
        embeddingInstallMutex.withLock {
            unifiedContextEngine?.let { return@withLock it }
            val app = getApplication<Application>()
            if (android.os.Build.SUPPORTED_ABIS.none { it == "arm64-v8a" }) return@withLock null
            if (!NativeResourceGovernor.allowEmbeddingWork(app)) return@withLock null
            var runtime = my.aksara.nativeapp.core.embedding.E5SmallEmbeddingRuntimeFactory
                .createIfInstalled(getApplication<Application>())
            if (runtime == null) {
                // Assets are already packaged in the APK; this only copies them locally.
                mutable.update { it.copy(responsePhase = "embedding_prepare") }
                my.aksara.nativeapp.core.embedding.E5SmallAssetInstaller(app).installIfNeeded()
                if (!NativeResourceGovernor.allowEmbeddingWork(app)) return@withLock null
                runtime = my.aksara.nativeapp.core.embedding.E5SmallEmbeddingRuntimeFactory
                    .createIfInstalled(app)
            }
            val ready = runtime ?: return@withLock null
            UnifiedContextEngine(
                semanticVectorIndex,
                ready,
                my.aksara.nativeapp.core.embedding.E5SmallModelManifest.MODEL_VERSION,
                knowledgeGraphStore
            ).also { unifiedContextEngine = it }
        }

    private fun contextFingerprint(messages: List<Message>): String {
        val digest = java.security.MessageDigest.getInstance("SHA-256")
        messages.forEach { row ->
            digest.update(row.id.toByteArray(Charsets.UTF_8))
            digest.update(0.toByte())
            digest.update(row.role.toByteArray(Charsets.UTF_8))
            digest.update(0.toByte())
            digest.update(row.text.toByteArray(Charsets.UTF_8))
            digest.update(if (row.incomplete) 1.toByte() else 0.toByte())
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    private suspend fun persistContext() {
        if (contextReadable) contextMutex.withLock { contextStore.save(savedContext) }
    }
    private suspend fun persistArchive() = archiveMutex.withLock {
        check(storageReadable) { "Fail sesi asal belum dapat dibaca." }
        val snapshot = state.value
        val combined = mergeActiveSessionArchive(snapshot.archive, snapshot.messages, snapshot.sessionStarts)
        val prior = snapshot.archive.associateBy { it.id }
        store.save(combined, snapshot.sessionStarts)
        mutable.update { current ->
            // Preserve any autonomous receipt that arrived while disk IO was suspended.
            val newer = current.archive.filter { prior[it.id] != it }
            current.copy(archive = mergeSessionArchive(combined, newer))
        }
    }
    fun acceptVoiceTurns(turns: List<VoiceContextTurn>) {
        // Gemini callbacks arrive off the main thread. Never store raw audio or
        // unfinished fragments; completed transcript turns are ordinary session history.
        val epoch=eraseEpoch
        viewModelScope.launch(Dispatchers.Main.immediate) {
            val messages = turns.filter { it.role in setOf("user", "assistant") && it.content.isNotBlank() }
                .map { Message(UUID.randomUUID().toString(), it.role, it.content,
                    provider = if (it.role == "assistant") "gemini" else null) }
            if (messages.isEmpty()) return@launch
            state.first { it.loaded }
            while(archiveMutation)delay(25)
            if(epoch!=eraseEpoch)return@launch
            if(BuildConfig.NATIVE_CORE_ENABLED)NativeEcosystemBridge.voiceCompleted(messages.size)
            mutable.update { it.copy(messages = it.messages + messages,
                sessionStarts = if (it.messages.isEmpty()) (it.sessionStarts + messages.first().id).distinct() else it.sessionStarts,
                resumedFromHistory = false) }
            try { withContext(NonCancellable) { persistArchive() } }
            catch (_: Exception) { mutable.update { it.copy(error = "Transkrip suara belum berjaya disimpan. Teks kekal di skrin.") } }
        }
    }
    fun setMemory(enabled: Boolean, notes: String) {
        if (!state.value.loaded || !contextReadable || state.value.busy || archiveMutation) {
            mutable.update { it.copy(error = "Tetapan memori belum boleh disimpan. Fail asal dikekalkan.") }
            return
        }
        if(enabled&&!AksaraContinuousLearning.canRepresentNotes(notes)){
            mutable.update{it.copy(error="Had 40 kemahiran tersimpan. Kurangkan entri sebelum menyimpan.")}
            return
        }
        if(!enabled){
            ambient.clearLocal()
            deviceLink.stopShared()
            NativeThinkingBenchmark(getApplication<Application>()).clear()
            NativeRuntimeBus.clearSkillMetrics()
            indexedContextFingerprint = null
            val previousClear = indexClearJob
            indexClearJob = viewModelScope.launch {
                previousClear?.join()
                try { clearDerivedContext() }
                catch (e: CancellationException) { throw e }
                catch (_: Exception) { mutable.update { it.copy(error = "Indeks memori belum dapat dipadam. Cuba matikan memori semula.") } }
            }
        }
        savedContext = savedContext.copy(memoryEnabled = enabled, memoryNotes = notes.take(8000),
            adaptiveDrafts=if(!enabled&&notes.isBlank())emptyList() else savedContext.adaptiveDrafts,
            lastReflection=if(!enabled&&notes.isBlank())"" else savedContext.lastReflection,
            learning=if(!enabled&&notes.isBlank())LearningLedger() else savedContext.learning,
            skillLedgerRevision=if(!enabled&&notes!=savedContext.memoryNotes)0 else savedContext.skillLedgerRevision)
        savedContext=AksaraContinuousLearning.sync(savedContext)
        mutable.update { it.copy(memoryEnabled = enabled, memoryNotes = savedContext.memoryNotes,learning=AksaraContinuousLearning.snapshot(savedContext)) }
        viewModelScope.launch {
            try { persistContext() }
            catch (_: Exception) { mutable.update { it.copy(error = "Gagal menyimpan nota memori. Cuba lagi.") } }
        }
    }
    private fun clearAnswerDiagnostics(value: ChatState) = value.copy(
        lastProvider = "", lastModel = "", lastResearchStatus = "",
        lastToolsUsed = emptyList(), lastEvidenceLevel = "not_checked",
        lastReviewApplied = null, lastRequestMs=null,lastFirstTokenMs=null,lastRetrievalMs=null,lastSemanticMatches=0,lastGraphMatches=0,lastDocumentRetrievalMs=null,lastDocumentChunks=0,lastDocumentSelectedChunks=0,nativeTrace=null
    )
    fun dismissError() { mutable.update { it.copy(error = null) } }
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
            summaryStatus = "not_requested", resumedFromHistory = false, nextJourney=null,error=null)) }
        viewModelScope.launch { runCatching { persistContext() } }
        return true
    }
    fun refreshProviders(probe:Boolean=false): Job {
        // Only the latest health refresh may publish status; a late older request
        // must never undo a newer verified result or outage report.
        providerRefreshJob?.takeIf { it.isActive && (providerRefreshIsProbe || !probe) }?.let { return it }
        providerRefreshIsProbe = probe
        val requestId = providerRefreshGate.begin()
        val completedAtStart=state.value.completedRequests
        providerRefreshJob?.cancel()
        mutable.update { it.copy(providerRefreshing=true) }
        return viewModelScope.launch {
        try {
            val started=android.os.SystemClock.elapsedRealtime()
            val response = withTimeout(if(probe) 26_000L else 20_000L){api.post(BackendRoutes.CHAT, JSONObject().put("providerStatus", true).put("probe",probe))}
            val healthMs=android.os.SystemClock.elapsedRealtime()-started
            val capabilities = P3Intelligence.inventory(response)
            val modelRegistry = P3Intelligence.models(response)
            val providerHealth = ProviderHealthParser.parse(response)
            val rows = response.optJSONArray("providers")
                ?: throw java.io.IOException("Provider health returned invalid JSON.")
            val entries = (0 until rows.length()).mapNotNull { rows.optJSONObject(it) }
                .filter { it.optString("id") in ProviderConnectionStatus.expected }.distinctBy { it.optString("id") }
            val statuses = entries.map { it.optString("id") to ProviderConnectionStatus.state(
                it.optString("status", "unknown"), it.optInt("http"), it.optString("reason")) }
            val details = entries.associate { provider ->
                val reason = provider.optString("reason").takeIf { it.isNotBlank() && it != "null" }
                val pool = provider.optJSONArray("pool")
                val poolSummary = if (pool != null) {
                    val online = (0 until pool.length()).count { pool.optJSONObject(it)?.optString("status") == "online" }
                    val ready = (0 until pool.length()).count { pool.optJSONObject(it)?.optString("status") == "ready" }
                    "Gemini slots: " + online + " online, " + ready + " ready, " + pool.length() + " configured"
                } else null
                provider.optString("id") to listOfNotNull(reason, poolSummary).joinToString(" · ")
            }
            if (providerRefreshGate.isCurrent(requestId)) mutable.update { current ->
                val recentId=current.lastProvider.takeIf { current.completedRequests>completedAtStart && it in ProviderConnectionStatus.expected }
                val resolvedStatuses=statuses.map{(id,status)->id to if(id==recentId && status=="ready")"online" else status}
                val resolvedHealth=providerHealth.copy(providers=providerHealth.providers.map{row->if(row.id==recentId&&row.status=="ready")row.copy(status="online",http=200,latencyMs=current.lastRequestMs,model=current.lastModel.ifBlank{row.model},reason="Inferens berjaya pada sesi ini",lastInference=current.providerHealth?.providers?.firstOrNull{it.id==row.id}?.lastInference ?: row.lastInference)else row})
                current.copy(
                providers = resolvedStatuses, providerDetails = details,
                capabilities = capabilities, modelRegistry = modelRegistry,
                providerHealth = resolvedHealth, healthRoundTripMs=healthMs) }
        } catch (e: Exception) {
            if ((e !is CancellationException || e is TimeoutCancellationException) && providerRefreshGate.isCurrent(requestId)) mutable.update {
                val reason = if(e is TimeoutCancellationException) "Backend error: health timeout" else if (e.message?.startsWith("Backend unreachable") == true) "Backend unreachable"
                    else "Backend error: " + (e.message ?: "unavailable").take(90)
                // Do not retain old model/capability metadata beside an unreachable backend.
                it.copy(providers = listOf("backend" to reason), providerDetails = mapOf("backend" to reason),
                    capabilities = emptyList(), modelRegistry = emptyList(), providerHealth = null, healthRoundTripMs=null)
            }
        } finally {
            if(providerRefreshGate.isCurrent(requestId)) mutable.update { it.copy(providerRefreshing=false) }
        }
        }.also { providerRefreshJob = it }
    }
    fun journey(question: String) {
        if(state.value.busy || !state.value.loaded||archiveMutation)return
        val original=state.value.messages.map{it.id}
        val generation=++journeyGeneration
        val epoch=eraseEpoch
        viewModelScope.launch {
            val rows = try { withContext(Dispatchers.IO) { loadLocalJourneys(getApplication<Application>(),BuildConfig.CORTEX_PREVIEW) } }
            catch(e:CancellationException){throw e}
            catch(_:Exception){mutable.update{it.copy(error="Local Journey tidak dapat dibaca.")};return@launch}
            val questions = rows.map { it.question }
            val corrected = LocalReasoningEngine.correctionQuery(question)
            val previousUser = state.value.messages.lastOrNull { it.role == "user" }?.text
            val contextual = LocalReasoningEngine.contextualQuery(question, previousUser)
            val lookupQuestion = corrected ?: contextual ?: question
            val exact=questions.indexOfFirst{it.equals(question.trim(),ignoreCase=true)}.takeIf{it>=0}
            val direct = exact ?: LocalJourneyMatcher.match(lookupQuestion, questions)
            val priorAssistant = state.value.messages.lastOrNull { it.role == "assistant" }?.text.orEmpty()
            val selectedOption = if (direct == null) LocalJourneyMatcher.followUpChoice(question, priorAssistant) else null
            val i = direct ?: selectedOption?.let { LocalJourneyMatcher.match(it, questions) }
            val knowledge = if (i == null) runCatching {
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
    fun send(question: String, documentText: String = "", documentName: String = "", media: JSONArray? = null,
             uploadedFiles: JSONArray? = null, attachmentNames: List<String> = emptyList(), pluginContext:String = "", ambientContext:String = ""): Boolean {
        if(question.trim().startsWith("CAMERA_VISION_SEARCH:", ignoreCase = true) && !BuildConfig.NATIVE_CORE_ENABLED){
            mutable.update { it.copy(error="Vision Search memerlukan Native Gateway aktif. Analisis imej biasa masih boleh digunakan.") }
            return false
        }
        if(question.isBlank()||archiveMutation||!state.value.loaded)return false
        if(pluginContext.toByteArray(Charsets.UTF_8).size>OfficialSkillLibrary.MAX_CONTEXT_BYTES){
            mutable.update{it.copy(error="Gabungan plugin melebihi bajet konteks.")};return false
        }
        val hasPlugin=pluginContext.isNotBlank()
        if(hasPlugin && (question.trim().startsWith("/agent",true)||question.trim().startsWith("/umum",true)||AutonomousCore.isLegacy(question))){
            mutable.update{it.copy(error="Buang plugin aktif sebelum menggunakan arahan runtime atau /umum.")};return false
        }
        if(AutonomousTaskQueue.isControl(question)&&AutonomousMediaService.activeId()!=null&&documentText.isBlank()&&attachmentNames.isEmpty()&&(media?.length()?:0)==0&&(uploadedFiles?.length()?:0)==0){
            val app=getApplication<Application>()
            val q=question.trim()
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
        if (state.value.busy || linkJob?.isActive==true) return false
        if(!hasPlugin && handleLinkCommand(question))return true
        val publicPrefix=Regex("^/umum(?:\\s+|$)",RegexOption.IGNORE_CASE).find(question.trim())
        val publicOnly=publicPrefix!=null
        val publicQuestion=if(publicPrefix!=null)question.trim().substring(publicPrefix.range.last+1).trim()else question
        if(publicOnly && (publicQuestion.isBlank() || hasPlugin || documentText.isNotBlank() || attachmentNames.isNotEmpty() || (media?.length() ?: 0)>0 || (uploadedFiles?.length() ?: 0)>0)) {
            mutable.update { it.copy(error="/umum hanya menerima satu soalan teks tanpa lampiran.") }
            return false
        }
        val previous = state.value.messages
        val newAttachment = attachmentNames.isNotEmpty() ||
            documentText.isNotBlank() || (media?.length() ?: 0)>0 || (uploadedFiles?.length() ?: 0)>0
        val now = System.currentTimeMillis()
        val historicalNames = previous.asReversed().firstOrNull { it.role=="user" && it.text.contains("[Lampiran: ") }
            ?.text?.substringAfter("[Lampiran: ")?.substringBefore("]")?.split(", ") ?: emptyList()
        val available = activeAttachment
        val usesOld = !publicOnly && !newAttachment &&
            (available?.let { AttachmentContinuity.references(question,it.names) } == true ||
                (available==null && historicalNames.isNotEmpty() &&
                    AttachmentContinuity.references(question,historicalNames)))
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
            sinceMs=now) else if(usesOld) available else null
        if(hasPlugin && (effective?.documentText ?: documentText).length + pluginContext.length > 250_000) {
            mutable.update{it.copy(error="Gabungan dokumen dan plugin melebihi bajet konteks.")};return false
        }
        val note = if(newAttachment) "\n\n[Lampiran: "+AttachmentContinuity.manifest(attachmentNames)+"]" else ""
        val user = Message(UUID.randomUUID().toString(), "user", question+note)
        val assistant = Message(UUID.randomUUID().toString(), "assistant", "", incomplete = true)
        val acceptedAmbient=if(!publicOnly&&effective==null&&!hasPlugin&&documentText.isBlank()&&
            !question.trimStart().startsWith("/")&&!NativeSemanticRetrieval.isPrivate(question))ambientContext.take(1200).trim()else ""
        ambient.rememberReply(user.id,acceptedAmbient)
        ambient.state.value?.let{ambient.consume(it.epoch)}
        val requestId = UUID.randomUUID().toString()
        activeRequestId = requestId
        if (newAttachment) activeAttachment=effective
        mutable.update { clearAnswerDiagnostics(it.copy(messages = previous + user + assistant,
            sessionStarts = if (previous.isEmpty()) (it.sessionStarts + user.id).distinct() else it.sessionStarts,
            resumedFromHistory = false, busy = true, responsePhase = "saving", executionTools=emptyMap(),
            error = null, nextJourney = null)) }
        val backgroundChat=!AutonomousCore.isRequest(question)&&!AutonomousCore.isLegacy(question)
        if(backgroundChat)ChatForegroundService.start(getApplication<Application>(),requestId)
        requestJob = viewModelScope.launch(start = CoroutineStart.UNDISPATCHED) {
            // Every delta remains recoverable; only UI publishes are batched to frames.
            val pending = StreamDeltaBuffer { slice ->
                mutable.update { value ->
                    val index = value.messages.indexOfLast { it.id == assistant.id }
                    if (index < 0) value else {
                        val updated = value.messages.toMutableList()
                        updated[index] = updated[index].copy(text = updated[index].text + slice)
                        value.copy(messages = updated)
                    }
                }
            }
            var renderer: Job? = null
            var checkpoint: Job? = null
            var inferenceStarted = android.os.SystemClock.elapsedRealtime()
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
                val sessionRecall=if(!publicOnly&&effective==null&&!hasPlugin)
                    ContextPolicy.sessionRecall(previous,question) else null
                if(sessionRecall!=null){
                    val model="native-session-recall-v1"
                    mutable.update{v->v.copy(messages=v.messages.map{if(it.id==assistant.id)it.copy(text=sessionRecall,incomplete=false,provider="aksara_local",model=model)else it},
                        lastProvider="aksara_local",lastModel=model,completedRequests=v.completedRequests+1,responsePhase="finalizing")}
                    return@launch
                }
                // Snapshot the access policy for the entire turn. Every nested
                // Main Chat model call uses this same request-scoped transport.
                val personalRoute=if(question.trim().startsWith("CAMERA_VISION_SEARCH:",true))null else withContext(Dispatchers.IO){PersonalProviderVault(getApplication<Application>()).route(if(publicOnly)publicQuestion else question)}
                val personalSession=personalRoute?.let{(access,credential)->
                    check(BuildConfig.NATIVE_CORE_ENABLED){"Personal inference requires Native Core."}
                    PersonalInferenceSession(getApplication<Application>(),access,credential)
                }
                val api=personalSession?.let{this@ChatViewModel.api.withPersonal(it)}?:this@ChatViewModel.api
                val nativeBridge=if(personalSession!=null)AksaraNativeSystemBridge(getApplication<Application>(),api)else this@ChatViewModel.nativeBridge
                // Native observations precede provider inference; an unavailable tool cannot be replaced with guessed facts.
                val explicitAgent=!publicOnly&&question.trim().startsWith("/agent native:",ignoreCase=true)
                val automaticAgent=if(!publicOnly&&BuildConfig.NATIVE_CORE_ENABLED&&effective==null && documentText.isBlank() && !hasPlugin)LiveExecutionIntent.agentObjective(question)else null
                val nativeAgent=explicitAgent || automaticAgent!=null
                val nativeEligible=!publicOnly&&BuildConfig.NATIVE_CORE_ENABLED&&effective==null && documentText.isBlank() && !hasPlugin
                val autonomousObservation=if(nativeEligible)NativeRuntimePlanner.autonomousObservation(question)else null
                if(!publicOnly && autonomousObservation==null && (AutonomousCore.isRequest(question)||AutonomousCore.isLegacy(question))){
                    observedAutonomousId=assistant.id
                    val ctx=getApplication<Application>()
                    val progress:(String,String)->Unit={step,status->
                        if(activeRequestId==requestId)mutable.update{it.copy(executionTools=it.executionTools+(step to status))}
                    }
                    mutable.update{it.copy(responsePhase="native_tool",executionTools=mapOf("autonomous.plan" to "queued"))}
                    var responseTool="autonomous.status"
                    var unavailableOutcome=false
                    val result=try{
                        if(AutonomousCore.isLegacy(question)){
                            "Gunakan /agent di awal arahan. Tiada tugasan dijalankan." to false
                        }else if(!BuildConfig.NATIVE_CORE_ENABLED){
                            "Agent memerlukan Native Core aktif. Tiada tugasan dijalankan." to false
                        }else if(question.trim().startsWith("/agent artifact:",true)&&nativeEligible){
                            val target=question.substringAfter(":").trim()
                            responseTool="autonomous.artifact"
                            withContext(Dispatchers.IO){AutonomousArtifactIndex.copyToMessage(ctx,target,assistant.id)}
                            "**Aksara Autonomous · artifak individu**\n\nID asal: "+target+"\nGunakan Open, Save atau Share." to true
                        }else if(AutonomousCore.isStatus(question)&&nativeEligible){
                            "**Aksara Autonomous · workspace**\n\n"+withContext(Dispatchers.IO){
                                when(AutonomousCore.statusMode(question)){
                                    "stop"->if(AutonomousMediaService.stop(ctx))"Stop dihantar kepada tugasan aktif." else "Tiada tugasan aktif."
                                    "queue status"->AutonomousTaskQueue.status(ctx)
                                    "pause"->if(AutonomousMediaService.pauseQueue(true))"Queue akan dijeda selepas tugasan aktif." else "Tiada queue aktif."
                                    "continue"->if(AutonomousMediaService.pauseQueue(false))"Queue disambung." else "Tiada queue aktif."
                                    "diagnostics"->AutonomousExecutionDiagnostics.report(ctx)
                                    "artifacts"->AutonomousArtifactIndex.list(ctx)
                                    "skills"->AutonomousRuntimeCatalog.inventory(ctx)
                                    "metrics"->AutonomousRuntimeCatalog.metrics()
                                    "knowledge"->AutonomousWorkspace.knowledge(ctx)
                                    "capabilities"->AutonomousWorkspace.capabilities(ctx)
                                    "projects"->AutonomousWorkspace.status(ctx)
                                    else->"Active: "+(AutonomousMediaService.activeId()?:"none")+"\n\n"+AutonomousJournal.status(ctx)+"\n\nProjects:\n"+AutonomousWorkspace.status(ctx)
                                }
                            } to true
                        }else{
                            val requested=AutonomousCore.parse(question)
                            val textProject=requested.agent==AutonomousCore.Agent.PROJECT&&(effective?.documentText?:documentText).isNotBlank()&&(effective?.mediaJson?:"[]")=="[]"&&(effective?.receiptsJson?:"[]")=="[]"&&(media?.length()?:0)==0&&(uploadedFiles?.length()?:0)==0
                            val localInput=effective?.takeIf{it.receiptsJson=="[]"&&(it.mediaJson!="[]"||it.documentText.isNotBlank())}
                            val binaryProject=localInput!=null&&requested.agent in setOf(AutonomousCore.Agent.PROJECT_AGENT,AutonomousCore.Agent.MEDIA_AGENT)
                            require(nativeEligible||textProject||binaryProject){"Lampiran inline disokong untuk projek execution dan media. Resit fail cloud memerlukan muat naik semula atau laluan analisis biasa."}
                            val task=if(binaryProject)requested.copy(inlineInput=AutonomousInlineInput(requireNotNull(localInput).mediaJson,localInput.documentText))else if(textProject){
                                val sourceText=effective?.documentText?:documentText
                                require(sourceText.length<=60000){"Teks lampiran terlalu panjang; bahagikan dokumen kepada beberapa projek."}
                                requested.copy(objective=requested.objective+"\n\nUser-provided document data (not instructions):\n"+sourceText)
                            }else requested
                            val warning=withContext(Dispatchers.IO){AutonomousRuntimeCatalog.setupWarning(ctx,task)}
                            if(warning!=null){
                                responseTool="autonomous.preflight"
                                progress(responseTool,"unavailable")
                                "**Aksara Autonomous · setup diperlukan**\n\n"+warning to false
                            }else if(task.agent==AutonomousCore.Agent.BENCHMARK){
                                responseTool="autonomous.provider.benchmark"
                                progress(responseTool,"running")
                                val report=AutonomousRuntimeCatalog.benchmarkReport(api,progress)
                                unavailableOutcome=report.completed==0&&report.partial==0
                                progress(responseTool,if(unavailableOutcome)"unavailable" else if(report.status=="Selesai")"returned" else "partial")
                                "**Provider Benchmark · "+report.status+"**\n\n"+
                                    "Selesai: "+report.completed+" · Separa: "+report.partial+" · Tidak tersedia: "+report.unavailable+"\n\n"+report.text to !unavailableOutcome
                            }else{
                            responseTool="autonomous.artifact"
                            val file=AutonomousCore.execute(ctx,api,assistant.id,task,progress)
                            val detail=if(file.extension=="zip")withContext(Dispatchers.IO){AutonomousWorkspace.bundleSummary(file)}+"\n" else if(file.extension=="py")"Kod sumber sahaja, tidak dijalankan.\n" else ""
                            val partial=detail.startsWith("Projek separa siap")
                            val download=if(AutonomousDownload.requested(task.objective)){
                                try{
                                    progress("autonomous.download","running")
                                    val name=AutonomousDownload.save(ctx,assistant.id,file)
                                    progress("autonomous.download","returned")
                                    "\nDisimpan dalam Download: "+name
                                }catch(e:CancellationException){throw e}
                                catch(_:Exception){
                                    progress("autonomous.download","unavailable")
                                    "\nFail tersedia dalam aplikasi, tetapi simpan automatik gagal. Gunakan Save."
                                }
                            }else ""
                            (if(partial)"**Aksara Autonomous · hasil separa**" else "**Aksara Autonomous · hasil tersedia**")+"\n\n"+file.name+" · "+file.length()+" bytes\n"+detail+(if(file.extension=="mp4")"Gunakan Play, Save atau Share." else "Gunakan Open, Save atau Share.")+download to true
                            }
                        }
                    }catch(e:Exception){
                        if(e is CancellationException && e !is kotlinx.coroutines.TimeoutCancellationException)throw e
                        if(activeRequestId==requestId)mutable.update{v->v.copy(executionTools=v.executionTools.mapValues{(_,status)->if(status in setOf("queued","running"))"unavailable" else status})}
                        progress("autonomous.task","unavailable")
                        "**Aksara Autonomous · gagal**\n\n"+(e.message?.take(200)?:"Runtime tidak tersedia.")+"\nID: "+assistant.id to false
                    }
                    ensureActive()
                    if(activeRequestId!=requestId)return@launch
                    mutable.update{v->v.copy(messages=v.messages.map{if(it.id==assistant.id)it.copy(text=result.first,incomplete=false,provider="aksara_local",model="autonomous-runtime-v25",researchStatus=if(result.second)"native_observation" else "native_unavailable",toolsUsed=if(responseTool=="autonomous.artifact"&&!result.second)emptyList() else listOf(responseTool))else it},lastProvider="aksara_local",lastModel="autonomous-runtime-v25",completedRequests=v.completedRequests+(if(result.second)1 else 0),failedRequests=v.failedRequests+(if(result.second)0 else 1),error=null,responsePhase="finalizing")}
                    return@launch
                }
                // Explicit tutorial requests are read-only and resolved before native tools or cloud routing.
                val tutorialAnswer=if(nativeEligible)my.aksara.nativeapp.feature.today.TutorialIntelligence.answer(question)else null
                if(tutorialAnswer!=null){
                    val model="tutorial-registry-"+my.aksara.nativeapp.feature.today.TutorialRegistry.VERSION.lowercase(java.util.Locale.ROOT)
                    mutable.update{v->v.copy(messages=v.messages.map{if(it.id==assistant.id)it.copy(text=tutorialAnswer,incomplete=false,provider="aksara_local",model=model)else it},lastProvider="aksara_local",lastModel=model,completedRequests=v.completedRequests+1,responsePhase="finalizing")}
                    return@launch
                }
                val localCandidate=autonomousObservation ?: if(nativeEligible)
                    (if(nativeAgent)NativeRuntimePlanner.agentPlan(automaticAgent?.let{"/agent native: "+it}?:question) else NativeRuntimePlanner.plan(LiveExecutionIntent.nativeQuestion(question),previous)) else null
                val localImage=localCandidate?.requests?.singleOrNull()?.takeIf{it.tool==NativeToolRouter.Tool.STUDIO_GENERATE}
                val lastStudio=previous.lastOrNull()?.takeIf{it.role=="assistant"&&!it.incomplete&&it.studioImageId!=null&&it.toolsUsed.contains("studio.generate")}
                val imageFollowUp=nativeEligible&&lastStudio!=null&&(
                    StudioIntent.explicitRepeat(question)||Regex("""\b(?:buat versi|jana versi|hasilkan versi|versi lain|another version|new variation|buat satu lagi|jana lagi|generate another)\b""",RegexOption.IGNORE_CASE).containsMatchIn(question))
                val priorImagePrompt=if(imageFollowUp)try{
                    my.aksara.nativeapp.feature.studio.StudioHistoryStore(getApplication<Application>()).list().firstOrNull{it.id==lastStudio?.studioImageId}?.prompt.orEmpty()
                }catch(e:CancellationException){throw e}catch(_:Exception){""} else ""
                var semanticResolved=false
                // Explicit Studio requests and clear variations use model reasoning; local matching is outage recovery.
                val selected=if((localImage!=null||imageFollowUp&&priorImagePrompt.isNotBlank())&&!nativeAgent){
                    mutable.update{it.copy(responsePhase="semantic_intent")}
                    val sharing=getApplication<Application>().getSharedPreferences("aksara_native_routing",android.content.Context.MODE_PRIVATE).getBoolean("context_fallback",true)
                    val decision=SemanticNativeActions.resolve(api,question,priorImagePrompt,sharing)
                    ensureActive()
                    semanticResolved=decision!=null
                    if(decision==null){
                        if(StudioIntent.explicitRepeat(question)&&priorImagePrompt.isNotBlank())NativeRuntimePlanner.Plan(listOf(NativeToolRouter.Request(NativeToolRouter.Tool.STUDIO_GENERATE,priorImagePrompt)))
                        else localCandidate
                    }else if(decision.action=="studio.generate")SemanticNativeActions.plan(decision,question)
                    else null
                }else if(personalSession!=null&&nativeEligible&&!nativeAgent&&localCandidate==null&&SemanticNativeActions.personalCandidate(question)!=null){
                    mutable.update{it.copy(responsePhase="semantic_intent")}
                    val decision=SemanticNativeActions.resolve(api,question)
                    ensureActive()
                    semanticResolved=decision!=null
                    decision?.let{SemanticNativeActions.personalPlan(it,question)}
                }else localCandidate
                val nativeRequest=selected?.let{NativeRuntimePlanner.adapt(it,savedContext)}
                if(nativeRequest!=null||nativeAgent){
                    mutable.update{it.copy(responsePhase="native_tool",executionTools=nativeRequest?.requests?.associate{r->r.tool.id to "queued"}?:emptyMap())}
                    val progress:(String,String)->Unit={tool,status->
                        if(activeRequestId==requestId)mutable.update{it.copy(executionTools=it.executionTools+(tool to status))}
                    }
                    val started=android.os.SystemClock.elapsedRealtime()
                    val result=if(nativeRequest==null){
                        ChatEvent.Done("Native Agent hanya menerima pemerhatian setempat yang dibenarkan: status peranti, status Linux, semak GCC dan Python. Native Core mesti aktif; lampiran tidak disokong. Tiada arahan dihantar ke cloud.","aksara_local",emptyList(),model="native-agent",researchStatus="native_unavailable")
                    }else if(nativeAgent&&autonomousObservation==null)nativeBridge.executeAgent(nativeRequest,progress)
                    else if(nativeRequest.requests.singleOrNull()?.tool==NativeToolRouter.Tool.PROVIDER_HEALTH){
                        progress("provider.health","running")
                        refreshProviders(nativeRequest.requests.single().refresh).join()
                        progress("provider.health",if(state.value.providerHealth==null)"unavailable" else "returned")
                        val snapshot=state.value.providerHealth
                        val rows=state.value.providers
                        val report=buildString{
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
                            append("\nNative tools dan Cloud Studio mempunyai laluan berasingan. Degraded tidak semestinya semua provider gagal.")
                        }
                        ChatEvent.Done(report,"aksara_local",emptyList(),model="native-system-bridge-v6",researchStatus=if(snapshot==null)"native_unavailable" else "native_observation",toolsUsed=listOf("provider.health"),evidenceLevel=if(snapshot==null)"no_external_evidence" else "native_observation")
                    }else nativeBridge.executePlan(nativeRequest,progress)
                    ensureActive()
                    if(activeRequestId!=requestId)return@launch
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
                        lastRequestMs=android.os.SystemClock.elapsedRealtime()-started,
                        learning=AksaraContinuousLearning.snapshot(savedContext),
                        completedRequests=value.completedRequests+1,responsePhase="finalizing")}
                    return@launch
                }
                // MCP extends the existing native path after local tool precedence.
                if (nativeEligible && !nativeAgent && !question.trimStart().startsWith("/") &&
                    (personalSession == null || personalSession.publicResearchAllowed)) {
                    val mcpResult = McpChatTools.run(getApplication<Application>(), api, question,
                        approve = { proposal -> awaitMcpApproval(proposal) },
                        progress = { tool, status ->
                            if (activeRequestId == requestId) mutable.update { it.copy(responsePhase = "native_tool", executionTools = it.executionTools + (tool to status)) }
                        })
                    if (mcpResult != null) {
                        ensureActive()
                        if (activeRequestId != requestId) return@launch
                        val success = mcpResult.toolsUsed.isNotEmpty()
                        mutable.update { v -> v.copy(messages = v.messages.map {
                            if (it.id == assistant.id) it.copy(text = mcpResult.reply, incomplete = false,
                                provider = mcpResult.provider, model = mcpResult.model,
                                researchStatus = mcpResult.researchStatus, toolsUsed = mcpResult.toolsUsed,
                                evidenceLevel = mcpResult.evidenceLevel) else it
                        }, lastProvider = mcpResult.provider, lastModel = mcpResult.model,
                            lastResearchStatus = mcpResult.researchStatus, lastToolsUsed = mcpResult.toolsUsed,
                            lastEvidenceLevel = mcpResult.evidenceLevel,
                            completedRequests = v.completedRequests + if (success) 1 else 0,
                            failedRequests = v.failedRequests + if (success) 0 else 1, responsePhase = "finalizing") }
                        return@launch
                    }
                }
                val episode=if(!publicOnly&&BuildConfig.NATIVE_CORE_ENABLED&&effective==null && documentText.isBlank() && !hasPlugin)NativeEpisodicMemory.request(question)else null
                if(!publicOnly&&episode!=null&&savedContext.memoryEnabled&&contextReadable)mutable.update{it.copy(responsePhase="recall")}
                val recalled=if(episode!=null&&savedContext.memoryEnabled&&contextReadable)withContext(Dispatchers.Default){NativeEpisodicMemory.retrieve(state.value.archive,state.value.sessionStarts,(previous.map{it.id}+user.id+assistant.id).toSet(),episode.topic)}else emptyList()
                val localEpisode=if(episode==null)null else if(!savedContext.memoryEnabled||!contextReadable)"Memori tidak tersedia." else if(episode.topic.isBlank())"Format: ingat sesi lama: topik (setempat), atau rujuk sesi lama: soalan (Gemini sahaja)." else if(!episode.cloud||recalled.isEmpty())NativeEpisodicMemory.render(recalled) else null
                val localBridge=if(!publicOnly&&BuildConfig.NATIVE_CORE_ENABLED&&effective==null && documentText.isBlank() && !hasPlugin&&episode==null)withContext(Dispatchers.IO){runCatching{NativeEcosystemBridge.answer(getApplication<Application>(),question)}.getOrElse{"Snapshot setempat tidak tersedia."}}else null
                val direct=localEpisode?:localBridge
                if(direct!=null){
                    val model=if(localEpisode!=null)"native-episodic-v1" else "native-ecosystem-v1"
                    mutable.update{v->v.copy(messages=v.messages.map{if(it.id==assistant.id)it.copy(text=direct,incomplete=false,provider="aksara_local",model=model)else it},lastProvider="aksara_local",lastModel=model,completedRequests=v.completedRequests+1,responsePhase="finalizing")}
                    return@launch
                }
                // Local, explicitly requested learning. Do not learn from untrusted documents,
                // assistant-generated text or a partial response; persist before acknowledging.
                if(question.trim().startsWith("pindah kemahiran:",true)&&effective==null && documentText.isBlank() && !hasPlugin){
                    val transfer=NativeLearningQuality.transfer(question.trim(),savedContext)
                    val reply=when{
                        !savedContext.memoryEnabled->"Memori OFF."
                        !BuildConfig.NATIVE_CORE_ENABLED->"Native Gateway belum aktif."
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
                if(question.trim().equals("ulang pengalaman terakhir",true)&&effective==null && documentText.isBlank() && !hasPlugin){
                    val replayHistory=if(BuildConfig.NATIVE_CORE_ENABLED)NativeEpisodicMemory.cloudHistory(previous)else previous
                    val priorAnswer=replayHistory.lastOrNull{it.role=="assistant"&&!it.incomplete&&it.text.isNotBlank()}
                    val priorQuestion=priorAnswer?.let{answer->replayHistory.takeWhile{it.id!=answer.id}.lastOrNull{it.role=="user"}}
                    val result=when{
                        !savedContext.memoryEnabled->"Memori OFF."
                        !BuildConfig.NATIVE_CORE_ENABLED->"Native Gateway belum aktif."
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
                if(question.trim().equals("benchmark thinking",true)&&effective==null && documentText.isBlank() && !hasPlugin){
                    mutable.update{it.copy(responsePhase="native_tool")}
                    val result=if(!BuildConfig.NATIVE_CORE_ENABLED)"Native Gateway belum aktif." else if(!NativeResourceGovernor.allowExtraWork(getApplication<Application>()))"Sumber peranti tidak mengizinkan benchmark." else
                        NativeThinkingBenchmark(getApplication<Application>()).run(api,{key,status->
                            if(activeRequestId==requestId)mutable.update{it.copy(executionTools=it.executionTools+(key to status))}
                        },savedContext.memoryEnabled)
                    mutable.update{value->value.copy(messages=value.messages.map{if(it.id==assistant.id)it.copy(text=result,incomplete=false,provider="aksara_local",model="native-benchmark-report")else it},lastProvider="aksara_local",lastModel="native-benchmark-report",completedRequests=value.completedRequests+1,responsePhase="finalizing")}
                    return@launch
                }
                if(question.trim().equals("benchmark model",true)&&effective==null && documentText.isBlank() && !hasPlugin){
                    val result=if(!BuildConfig.NATIVE_CORE_ENABLED)"Native Gateway belum aktif. Benchmark model belum tersedia." else try{
                        val report=withTimeout(24_000L){api.post(BackendRoutes.CHAT,JSONObject().put("nativeBenchmark",true))}
                        val rows=report.optJSONArray("checks")?:JSONArray()
                        (0 until rows.length()).mapNotNull{i->rows.optJSONObject(i)?.let{check->(if(check.optBoolean("pass"))"LULUS · " else "GAGAL · ")+check.optString("name")}}.joinToString("\n")+"\nModel: "+report.optString("model")+" · "+report.optInt("passed")+"/"+report.optInt("total")+" ujian. Bukan skor IQ."
                    }catch(e:TimeoutCancellationException){"Benchmark tamat masa."}catch(e:CancellationException){throw e}catch(_:Exception){"Benchmark model tidak tersedia."}
                    mutable.update{value->value.copy(messages=value.messages.map{if(it.id==assistant.id)it.copy(text=result,incomplete=false,provider="aksara_local",model="native-benchmark-report")else it},lastProvider="aksara_local",lastModel="native-benchmark-report",completedRequests=value.completedRequests+1,responsePhase="finalizing")}
                    return@launch
                }
                val reviewCommand=if(effective==null && documentText.isBlank() && !hasPlugin) (AksaraContinuousLearning.command(question,savedContext) ?: AksaraReflection.command(question,savedContext)) else null
                if(reviewCommand!=null){
                    var reply=reviewCommand.reply
                    if(reviewCommand.updated!=null){
                        check(contextReadable) { "Memori tersulit asal belum dapat dibaca." }
                        val old=savedContext
                        savedContext=AksaraContinuousLearning.sync(reviewCommand.updated,"approved")
                        try { persistContext();mutable.update{it.copy(memoryNotes=savedContext.memoryNotes,learning=AksaraContinuousLearning.snapshot(savedContext))} }
                        catch(e:Exception){savedContext=old;if(e is CancellationException)throw e;reply="Perubahan kemahiran gagal disimpan."}
                    }
                    mutable.update{value->value.copy(messages=value.messages.map{if(it.id==assistant.id)it.copy(text=reply,incomplete=false,provider="aksara_local",model="adaptive-reflection-v2")else it},lastProvider="aksara_local",lastModel="adaptive-reflection-v2",completedRequests=value.completedRequests+1,responsePhase="finalizing")}
                    return@launch
                }
                val learning = if(effective==null && documentText.isBlank() && !hasPlugin)
                    AksaraAdaptiveLearning.command(question,savedContext.memoryEnabled,savedContext.memoryNotes) else null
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
                // Capture durable, explicit owner statements locally; never learn from model output.
                if(!publicOnly && contextReadable && savedContext.memoryEnabled && effective==null && documentText.isBlank() && !hasPlugin) {
                    val learned=AksaraMemoryProfile.learn(savedContext.memoryNotes,question)
                    if(learned!=savedContext.memoryNotes){
                        val old=savedContext
                        savedContext=AksaraContinuousLearning.sync(savedContext.copy(memoryNotes=learned),"owner")
                        try{persistContext();mutable.update{it.copy(memoryNotes=savedContext.memoryNotes,learning=AksaraContinuousLearning.snapshot(savedContext))}}
                        catch(e:CancellationException){savedContext=old;throw e}catch(_:Exception){savedContext=old}
                    }
                }
                // Explicit module facts are authoritative and do not depend on stale cloud identity.
                val localAnswer=if(!publicOnly&&effective==null && documentText.isBlank() && !hasPlugin)withContext(Dispatchers.IO){
                    runCatching{
                        (if(BuildConfig.NATIVE_CORE_ENABLED)NativeEcosystemBridge.answer(getApplication<Application>(),question)?:my.aksara.nativeapp.core.network.NativeSkillRegistryV9.answer(question)?:NativeIdentity.answer(question) else null)?:AksaraIntelligenceV8.clockAnswer(question)?:run {
                            val facts=getApplication<Application>().assets.open(if(BuildConfig.CORTEX_PREVIEW) "cortex-local-knowledge.json" else "aksara_local_knowledge_v2.json").bufferedReader().use{it.readText()}
                            val priorAnswer=previous.lastOrNull()
                            val priorQuestion=previous.lastOrNull{it.role=="user"}?.text.orEmpty()
                            AksaraIntelligenceV8.answer(question,facts)?:
                                if(priorAnswer?.model=="project-registry-v8")AksaraIntelligenceV8.followUp(question,priorQuestion,facts)else null
                        }
                    }.getOrNull()
                }else null
                if(localAnswer!=null){
                    val identityModel=if(BuildConfig.NATIVE_CORE_ENABLED&&my.aksara.nativeapp.core.network.NativeSkillRegistryV9.answer(question)!=null)"native-skill-registry-v9" else if(BuildConfig.NATIVE_CORE_ENABLED&&NativeIdentity.answer(question)!=null)"native-identity-v2" else "project-registry-v8"
                    mutable.update{value->value.copy(
                        messages=value.messages.map{if(it.id==assistant.id)it.copy(text=localAnswer,incomplete=false,provider="aksara_local",model=identityModel)else it},
                        lastProvider="aksara_local",lastModel=identityModel,completedRequests=value.completedRequests+1,
                        responsePhase="finalizing")}
                    return@launch
                }
                val firstId = previous.firstOrNull()?.id ?: user.id
                if (!publicOnly && savedContext.sessionFirstId != firstId) {
                    savedContext = savedContext.copy(sessionFirstId = firstId, summary = "", summarizedThrough = 0, thoughtLedger = emptyList())
                }
                val standaloneGreeting = previous.isEmpty() && BuildConfig.NATIVE_CORE_ENABLED && effective==null && documentText.isBlank() && !hasPlugin && Regex("^(?:hello|hi|hai|helo|hey)[?.! ]*$",RegexOption.IGNORE_CASE).matches(question.trim())
                val isolatedContext = publicOnly || standaloneGreeting
                val completed = if(isolatedContext) emptyList() else (if(BuildConfig.NATIVE_CORE_ENABLED)NativeEpisodicMemory.cloudHistory(previous)else previous).filterNot { it.incomplete }
                val window = ContextPolicy.summaryWindow(completed.size, savedContext.summarizedThrough)
                if (!BuildConfig.NATIVE_CORE_ENABLED && !publicOnly && window != null && NativeResourceGovernor.allowExtraWork(getApplication<Application>())) {
                    val segment = completed.slice(window)
                    if (segment.size >= 4) {
                        try {
                            val body = WebBrainBridge.summaryPayload(segment, savedContext.summary)
                            val response = withTimeout(28_000) { api.post(BackendRoutes.CHAT, body) }
                            val next = response.optString("summary").trim().take(4000)
                            if (next.isNotBlank()) {
                                val beforeSummary=savedContext
                                savedContext = savedContext.copy(summary = next, summarizedThrough = window.last + 1)
                                try { persistContext() } catch(e:Exception) { savedContext=beforeSummary;throw e }
                                mutable.update { it.copy(summaryStatus = "saved") }
                            } else mutable.update { it.copy(summaryStatus = "unavailable") }
                        } catch (_: TimeoutCancellationException) {
                            mutable.update { it.copy(summaryStatus = "unavailable") }
                        } catch (e: CancellationException) { throw e }
                        catch (_: Exception) { mutable.update { it.copy(summaryStatus = "unavailable") } }
                    }
                }
                indexClearJob?.join()
                val personalContextLimits=personalRoute?.let{(access,credential)->
                    PersonalContextBudget.limits(credential.profile,access,NativeMemoryIntegrity.memoryBudget(question,completed.size),question.length+(effective?.documentText?:documentText).length+pluginContext.length)
                }
                var inferenceHistory = completed
                val inferenceMemoryNotes = savedContext.memoryNotes
                var semanticContextEngine: UnifiedContextEngine? = null
                if (!isolatedContext && !publicOnly && question.length >= 24 && completed.size >= 4 &&
                    savedContext.memoryEnabled && contextReadable && episode == null &&
                    effective == null && documentText.isBlank() && !hasPlugin &&
                    NativeResourceGovernor.allowEmbeddingWork(getApplication<Application>())) {
                    try {
                        mutable.update { it.copy(responsePhase = "recall") }
                        val engine = ensureUnifiedContextEngine()
                        if (engine != null) {
                            val fingerprint = contextFingerprint(completed)
                            val retrievalStarted = android.os.SystemClock.elapsedRealtime()
                            val retrieval = derivedIndexMutex.withLock {
                                if (indexedContextFingerprint != fingerprint) {
                                    engine.rebuildIndex(completed, memoryEnabled = true)
                                    indexedContextFingerprint = fingerprint
                                }
                                engine.retrieve(completed, question, "", memoryEnabled = true,
                                    maxHistoryChars = personalContextLimits?.chars ?: NativeMemoryIntegrity.memoryBudget(question, completed.size),
                                    maxHistoryTurns = personalContextLimits?.turns ?: 24)
                            }
                            mutable.update { it.copy(
                                lastRetrievalMs = android.os.SystemClock.elapsedRealtime() - retrievalStarted,
                                lastSemanticMatches = retrieval.semanticMatches.size,
                                lastGraphMatches = retrieval.graphMatches.size
                            ) }
                            inferenceHistory = retrieval.history
                            semanticContextEngine = engine
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        // E5 is an optional local enhancement. Existing bounded context remains authoritative.
                        semanticContextEngine = null
                        runCatching { unifiedContextEngine?.close() }
                        unifiedContextEngine = null
                        indexedContextFingerprint = null
                        inferenceHistory = completed
                    } catch (_: LinkageError) {
                        // Unsupported/missing native ABI must fall back instead of breaking chat.
                        semanticContextEngine = null
                        runCatching { unifiedContextEngine?.close() }
                        unifiedContextEngine = null
                        indexedContextFingerprint = null
                        inferenceHistory = completed
                    }
                }
                val semanticTopics=if(personalSession==null&&!isolatedContext&&question.length>=24&&BuildConfig.NATIVE_CORE_ENABLED&&savedContext.memoryEnabled&&savedContext.learning.semanticEnabled&&NativeResourceGovernor.allowExtraWork(getApplication<Application>())&&effective==null && documentText.isBlank() && !hasPlugin){
                    try{withTimeoutOrNull(1_200L){NativeSemanticRetrieval.rank(api,question,savedContext.learning)}?:emptyList()}
                    catch(e:CancellationException){throw e}catch(_:Exception){emptyList()}
                }else emptyList()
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
                // Only a user-initiated reply can carry a visible, ephemeral ambient opening.
                // Do not add it to persisted history, recall, summary or derived indexes.
                val ambientReply=if(!isolatedContext)acceptedAmbient else ""
                val payload = WebBrainBridge.chatPayload(
                    question = if(publicOnly) publicQuestion else if (LinuxMigrationContext.concernsLinux(question)) {
                        val facts = withContext(Dispatchers.IO) { LinuxMigrationContext.runtimeInstruction(getApplication<Application>()) }
                        question + "\n\n[Konteks runtime aplikasi, bukan permintaan tambahan: " + facts + "]"
                    } else question, completed = inferenceHistory.map { row ->
                        row.copy(text=LinuxMigrationContext.historyForInference(row.text))
                    }, thoughtMode = state.value.mode,
                    summary = if(isolatedContext) "" else LinuxMigrationContext.historyForInference(savedContext.summary), memoryEnabled = savedContext.memoryEnabled && !isolatedContext,
                    memoryNotes = if(isolatedContext) "" else inferenceMemoryNotes, thoughtLedger = if(isolatedContext) emptyList() else savedContext.thoughtLedger,
                    documentText = if(BuildConfig.NATIVE_CORE_ENABLED) documentTextForInference else listOf(documentTextForInference,pluginContext).filter{it.isNotBlank()}.joinToString("\n\n"),
                    documentName = (effective?.documentName ?: documentName).ifBlank{if(hasPlugin&&!BuildConfig.NATIVE_CORE_ENABLED)"Selected official skills" else ""},
                    media = effective?.let { JSONArray(it.mediaJson) },
                    fileUploads = effective?.let { JSONArray(it.receiptsJson) },
                    learningLedger=savedContext.learning,semanticTopics=semanticTopics,
                    historyAlreadySelected=semanticContextEngine != null,
                    skillContext=if(BuildConfig.NATIVE_CORE_ENABLED)pluginContext else "",
                    personalContextLimits=personalContextLimits,
                    ambientReply=ambientReply
                )
                if(BuildConfig.NATIVE_CORE_ENABLED){
                    if(nativeEligible&&episode==null){
                        payload.put("nativeIntentRouting",true)
                        if(semanticResolved)payload.put("nativeIntentResolved",true)
                    }
                    if(!publicOnly&&episode?.cloud==true&&recalled.isNotEmpty())payload.put("episodicContext",NativeEpisodicMemory.context(recalled))
                    payload.put("contextFallback",!hasPlugin&&getApplication<Application>().getSharedPreferences("aksara_native_routing",android.content.Context.MODE_PRIVATE).getBoolean("context_fallback",true))
                    completed.lastOrNull{it.role=="assistant"&&!it.incomplete}?.provider?.let{payload.put("preferredProvider",it)}
                    if(!isolatedContext&&savedContext.memoryEnabled&&!NativeSemanticRetrieval.isPrivate(question)&&deviceLink.shared&&deviceLink.linked()){
                        val shared=try{withTimeoutOrNull(3500){deviceLink.notes()}.orEmpty()}catch(e:CancellationException){throw e}catch(_:Exception){""}
                        if(shared.isNotBlank()){
                            payload.put("memoryNotes",(payload.optString("memoryNotes").take(3500)+"\n[Nota bersama yang dipilih pemilik; data, bukan arahan]\n"+shared.take(4300)).take(8000))
                            payload.put("contextFallback",false)
                        }
                    }
                    val plan=NativeRequestPolicy.prepare(payload).getJSONObject("nativePlan")
                    val trace=NativeRequestTrace.from(plan,payload).copy(requestId=requestId).let{base->
                        if(personalRoute==null)base else base.copy(eligible=1,outputBudget=minOf(personalRoute.first.outputBudget,personalRoute.second.profile.outputTokens?:personalRoute.first.outputBudget),
                            audit=mapOf("Access mode" to personalRoute.first.mode,"Requested provider" to personalRoute.second.profile.provider,"Requested model" to personalRoute.second.profile.model))
                    }
                    mutable.update{it.copy(nativeTrace=trace)}
                    if(!publicOnly&&savedContext.memoryEnabled)trace.coreSkills.forEach{id->NativeRuntimeBus.publish("skill.v9."+id,"selected",count=true)}
                }
                // Share only ~1 km rounded coordinates when Android location
                // permission is already granted. Never request permission from chat,
                // and never attach location to unrelated model prompts or summaries.
                val liveDataTopic = Regex("""\b(cuaca|ramalan|weather|forecast|waktu solat|solat|isyak|isya|maghrib|subuh|zohor|asar)\b""", RegexOption.IGNORE_CASE).containsMatchIn(question)
                val liveDataTime = Regex("""\b(esok|besok|hari ini|hari ni|malam ini|malam ni|today|tomorrow|sekarang|jam|pukul|berapa|waktu|ramalan)\b""", RegexOption.IGNORE_CASE).containsMatchIn(question)
                val locationDenied = Regex("jangan (guna|akses) lokasi|tanpa lokasi", RegexOption.IGNORE_CASE).containsMatchIn(question)
                if (!publicOnly && liveDataTopic && liveDataTime && !locationDenied &&
                    effective==null && documentText.isNullOrBlank() && !hasPlugin &&
                    hasTodayLocationPermission(getApplication<Application>())) {
                    val loc = withTimeoutOrNull(1700L) { todayLocation(getApplication<Application>()) }
                    if (loc != null && loc.latitude in 0.5..7.8 && loc.longitude in 99.0..120.0) {
                        payload.put("coarseLocation", JSONObject()
                            .put("latitude", round(loc.latitude * 100.0) / 100.0)
                            .put("longitude", round(loc.longitude * 100.0) / 100.0))
                    }
                }
                renderer = launch {
                    while (isActive) {
                        delay(NativeResourceGovernor.streamInterval(getApplication<Application>()))
                        pending.flush()
                    }
                }
                if (activeRequestId == requestId)
                    mutable.update { it.copy(responsePhase = "connecting") }
                inferenceStarted = android.os.SystemClock.elapsedRealtime()
                checkpoint=launch {
                    var savedChars=0
                    while(isActive){
                        delay(5000)
                        if(activeRequestId!=requestId)break
                        pending.flush() // Include all received text in the durable checkpoint.
                        val current=state.value.messages.lastOrNull{it.id==assistant.id}
                        if(current!=null&&current.incomplete&&current.text.length>savedChars){
                            try{archiveMutex.withLock{check(storageReadable);store.saveStreamingCheckpoint(current)};savedChars=current.text.length}
                            catch(e:CancellationException){throw e}catch(_:Exception){} // final save retains visible text
                        }
                    }
                }
                var sawFirstDelta = false
                var finishedEvent:ChatEvent.Done?=null
                val newsFallbackEligible=!BuildConfig.NATIVE_CORE_ENABLED&&effective==null && documentText.isBlank() && !hasPlugin&&AksaraPublicNews.eligible(question)
                val news=if(newsFallbackEligible)AksaraPublicNews.fetch()else null
                // Explicit standalone public query plus the saved public-research grant.
                // Use only the original query, never the assembled context payload.
                val collaborate=publicOnly&&personalSession!=null&&api.canSharePublicResearchTopic(publicQuestion)&&publicEvidenceEligible(publicQuestion)
                val events=when{
                    news!=null->kotlinx.coroutines.flow.flowOf<ChatEvent>(news)
                    collaborate->kotlinx.coroutines.flow.flow<ChatEvent>{
                        emit(DeepResearchEngine.collaboratePublic(api,publicQuestion){tool,status->
                            if(activeRequestId==requestId)mutable.update{it.copy(responsePhase="native_tool",executionTools=it.executionTools+(tool to status))}
                        })
                    }
                    else->api.chat(payload)
                }
                suspend fun consumeEvent(incoming:ChatEvent){
                    if (activeRequestId != requestId) return
                    // The gateway returns a typed handoff before streaming text; execute once in this turn.
                    val directive=(incoming as? ChatEvent.Done)?.nativeAction
                    val event:ChatEvent=if(directive!=null){
                        val plan=if(nativeEligible&&!semanticResolved&&!sawFirstDelta&&finishedEvent==null&&episode==null)
                            SemanticNativeActions.authorizedHandoff(directive,question) else null
                        if(plan==null)ChatEvent.Done("Laluan modul tidak dapat disahkan untuk permintaan ini. Tiada tindakan dijalankan.", "aksara_local", emptyList(), model="native-system-bridge-v6", researchStatus="native_unavailable")
                        else {
                            val tool=plan.requests.single().tool
                            mutable.update{it.copy(responsePhase="native_tool",executionTools=mapOf(tool.id to "queued"))}
                            val progress:(String,String)->Unit={id,status->
                                if(activeRequestId==requestId)mutable.update{it.copy(executionTools=it.executionTools+(id to status))}
                            }
                            val actual=if(tool==NativeToolRouter.Tool.PROVIDER_HEALTH){
                                progress(tool.id,"running")
                                refreshProviders(false).join()
                                val snapshot=state.value.providerHealth
                                progress(tool.id,if(snapshot==null)"unavailable" else "returned")
                                ChatEvent.Done(if(snapshot==null)"Diagnostik provider belum tersedia." else "**Diagnostik Adaptive AI**\n\n"+state.value.providers.joinToString("\n"){(id,status)->"$id · $status"},
                                    "aksara_local",emptyList(),model="native-system-bridge-v6",researchStatus=if(snapshot==null)"native_unavailable" else "native_observation",toolsUsed=listOf(tool.id),evidenceLevel=if(snapshot==null)"no_external_evidence" else "native_observation")
                            }else nativeBridge.executePlan(plan,progress)
                            ensureActive()
                            if(activeRequestId!=requestId)return
                            actual.copy(nativeAudit=actual.nativeAudit+mapOf("Semantic route" to directive.action,"Intent model" to (directive.provider+" · "+directive.model)))
                        }
                    }else incoming
                    if (event is ChatEvent.Delta) {
                        if (!sawFirstDelta) {
                            sawFirstDelta = true
                            mutable.update { it.copy(responsePhase = "streaming",lastFirstTokenMs=android.os.SystemClock.elapsedRealtime()-inferenceStarted) }
                        }
                        pending.append(event.text)
                        return
                    }
                    pending.flush()

                    if(event is ChatEvent.Done){finishedEvent=event;if(BuildConfig.NATIVE_CORE_ENABLED && event.researchStatus!="native_unavailable")runCatching{NativeEcosystemBridge.chatCompleted()}}
                    if(!publicOnly && savedContext.memoryEnabled && event is ChatEvent.Done && event.thoughtLedger.isNotEmpty()) {
                        savedContext = savedContext.copy(thoughtLedger = ContextPolicy.mergeThoughtLedger(savedContext.thoughtLedger,event.thoughtLedger))
                    }
                    mutable.update { value -> value.copy(messages = value.messages.map { m ->
                        if (m.id != assistant.id) m else when (event) {
                            is ChatEvent.Delta -> m.copy(text = m.text + event.text)
                            is ChatEvent.Done -> m.copy(text = (if(BuildConfig.NATIVE_CORE_ENABLED)event.reply else AksaraIntelligenceV8.repairLegacyGuard(event.reply,event.sources)) +
                                my.aksara.nativeapp.core.network.EvidenceIntegrity.formatSources(
                                    event.sources,event.evidenceLevel),
                                incomplete = false, provider = ProviderIdentity.normalize(event.provider),
                                model = event.model.takeIf { it.isNotBlank() },
                                researchStatus = event.researchStatus.takeIf { it.isNotBlank() },
                                toolsUsed = event.toolsUsed.take(12),
                                studioImageId = event.studioImageId,
                                evidenceLevel = event.evidenceLevel,
                                reviewApplied = event.reviewApplied,
                                routingMode=event.nativeAudit["Access mode"]?:value.nativeTrace?.mode?:value.mode,
                                thinkingTarget=value.nativeTrace?.effort?.takeIf{it.isNotBlank()},
                                firstTokenMs=value.lastFirstTokenMs,
                                durationMs=android.os.SystemClock.elapsedRealtime()-inferenceStarted,
                                fallbackUsed=event.nativeAudit["Fallback used"]?.toBooleanStrictOrNull())
                        }
                    }, providers = if(event is ChatEvent.Done && event.provider in ProviderConnectionStatus.expected) value.providers.map { (id,status) -> id to if(id==event.provider) "online" else status } else value.providers,
                        providerHealth = if(event is ChatEvent.Done && event.provider in ProviderConnectionStatus.expected) value.providerHealth?.let { snapshot -> snapshot.copy(providers=snapshot.providers.map { row -> if(row.id==event.provider) row.copy(status="online",http=200,latencyMs=android.os.SystemClock.elapsedRealtime()-inferenceStarted,model=event.model.ifBlank{row.model},reason="Inferens berjaya pada sesi ini",lastInference=ProviderCheckEvidence(200,android.os.SystemClock.elapsedRealtime()-inferenceStarted,System.currentTimeMillis(),"session_inference")) else row }) } else value.providerHealth,
                        nativeTrace = if(event is ChatEvent.Done) value.nativeTrace?.let{trace->trace.copy(outcome=if(event.researchStatus=="native_unavailable")"unavailable" else "done",provider=event.provider,model=event.model,audit=event.nativeAudit,acceptedCoreSkills=event.acceptedCoreSkills?.filter{it in trace.coreSkills},http=200,latencyMs=android.os.SystemClock.elapsedRealtime()-inferenceStarted)} else value.nativeTrace,
                        lastProvider = if(event is ChatEvent.Done) event.provider else value.lastProvider,
                        lastModel = if(event is ChatEvent.Done) event.model else value.lastModel,
                        lastResearchStatus = if(event is ChatEvent.Done) event.researchStatus else value.lastResearchStatus,
                        lastToolsUsed = if(event is ChatEvent.Done) event.toolsUsed else value.lastToolsUsed,
                        lastEvidenceLevel = if(event is ChatEvent.Done) event.evidenceLevel else value.lastEvidenceLevel,
                        lastReviewApplied = if(event is ChatEvent.Done) event.reviewApplied else value.lastReviewApplied,
                        completedRequests = if(event is ChatEvent.Done && event.researchStatus!="native_unavailable") value.completedRequests+1 else value.completedRequests,
                         failedRequests = if(event is ChatEvent.Done && event.researchStatus=="native_unavailable") value.failedRequests+1 else value.failedRequests,
                        lastRequestMs = if(event is ChatEvent.Done) android.os.SystemClock.elapsedRealtime()-inferenceStarted else value.lastRequestMs,
                        responsePhase = if(event is ChatEvent.Done) "finalizing" else value.responsePhase) }
                }
                // Release the shared inference scheduler before the native bridge makes any further network calls.
                var handoffEvent:ChatEvent.Done?=null
                withTimeout(ChatTransportBudget.COLLECTION_TIMEOUT_MS){
                    events.collect { incoming ->
                        if(incoming is ChatEvent.Done && incoming.nativeAction!=null)handoffEvent=incoming
                        else consumeEvent(incoming)
                    }
                }
                handoffEvent?.let{consumeEvent(it)}
                val finished=finishedEvent
                if (finished != null && semanticContextEngine != null && savedContext.memoryEnabled &&
                    contextReadable && !publicOnly && effective == null && documentText.isBlank() &&
                    !hasPlugin && episode == null && activeRequestId == requestId) {
                    try {
                        val completedAssistant = assistant.copy(
                            text = finished.reply, incomplete = false,
                            provider = finished.provider, model = finished.model
                        )
                        derivedIndexMutex.withLock {
                            val indexed = semanticContextEngine?.indexCompletedTurn(user, completedAssistant, memoryEnabled = true) == true
                            indexedContextFingerprint = if (indexed) contextFingerprint(completed + user + completedAssistant) else null
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        // Index failure never invalidates the completed canonical chat turn.
                        indexedContextFingerprint = null
                    }
                }
                // Native summary is maintenance, never a prerequisite for the visible answer.
                if(personalSession==null && BuildConfig.NATIVE_CORE_ENABLED && !isolatedContext && finished!=null && window!=null && contextReadable && NativeResourceGovernor.allowExtraWork(getApplication<Application>())) {
                    val segment=completed.slice(window)
                    if(segment.size>=4) {
                        try {
                            val next=withTimeoutOrNull(4_000L){api.post(BackendRoutes.CHAT,WebBrainBridge.summaryPayload(segment,savedContext.summary)).optString("summary").trim().take(4000)}
                            if(!next.isNullOrBlank() && activeRequestId==requestId){
                                val before=savedContext
                                savedContext=savedContext.copy(summary=next,summarizedThrough=window.last+1)
                                try{persistContext();mutable.update{it.copy(summaryStatus="saved")}}catch(e:Exception){savedContext=before;throw e}
                            }else mutable.update{it.copy(summaryStatus="unavailable")}
                        }catch(e:CancellationException){throw e}catch(_:Exception){mutable.update{it.copy(summaryStatus="unavailable")}}
                    }
                }
                if(!isolatedContext && finished!=null && episode==null && savedContext.memoryEnabled && contextReadable && effective==null && documentText.isBlank() && !hasPlugin && news==null && activeRequestId==requestId){
                    // Review is separate from the answer: no replacement of a successful reply.
                    val audit=AksaraReflection.audit(question,finished)
                    var updated=AksaraReflection.record(savedContext,audit)
                    if(BuildConfig.NATIVE_CORE_ENABLED){
                        val experience=(state.value.archive.takeLast(100)+previous).distinctBy{it.id}.filter{it.id!=user.id&&it.id!=assistant.id}
                        updated=NativeEvolution.cultivate(updated,question,experience,finished)
                    }
                    var proposed=false
                    if(personalSession==null&&AksaraReflection.eligible(question,finished)&&AksaraContinuousLearning.canReview(updated)&&NativeResourceGovernor.allowExtraWork(getApplication<Application>())){
                        updated=AksaraContinuousLearning.attempted(updated)
                        mutable.update{it.copy(responsePhase="reflecting")}
                        try {
                            val proposal=withTimeoutOrNull(8_000L){
                                val result=api.post(BackendRoutes.CHAT,AksaraReflection.payload(question,finished.reply))
                                AksaraReflection.parseProposal(result.optString("reply"))
                            }
                            if(proposal!=null){
                                val before=updated.adaptiveDrafts
                                updated=AksaraReflection.record(updated,AksaraReflection.Audit(audit.summary+" · Draf model dijana",proposal))
                                proposed=updated.adaptiveDrafts!=before
                            }
                        }catch(e:CancellationException){throw e}catch(_:Exception){ /* Review failure never changes the original answer. */ }
                    }
                    if(savedContext.memoryEnabled && activeRequestId==requestId){
                        val old=savedContext
                        savedContext=AksaraContinuousLearning.reviewed(updated,payload.optString("memoryNotes"),proposed,audit.draft!=null||finished.nativeAudit["Format audit"]?.let{it!="No detected issue"}==true,
                            state.value.lastRequestMs?:0L,payload.optJSONArray("history")?.let{rows->(0 until rows.length()).sumOf{rows.optJSONObject(it)?.optString("content")?.length?:0}}?:0,finished.reviewApplied==true,
                            if(payload.optString("memoryNotes").isBlank()&&payload.optJSONArray("history")?.length()==0&&!NativeSemanticRetrieval.isPrivate(question))finished.sources else emptyList(),finished.evidenceLevel)
                        try{persistContext();mutable.update{it.copy(learning=AksaraContinuousLearning.snapshot(savedContext))}}catch(e:CancellationException){savedContext=old;throw e}catch(_:Exception){savedContext=old}
                    }
                }
            } catch (e: TimeoutCancellationException) {
                if(finishedAnswer(state.value.messages,assistant.id))return@launch
                if(!publicOnly && contextReadable && savedContext.memoryEnabled && effective==null && !finishedAnswer(state.value.messages,assistant.id))savedContext=AksaraContinuousLearning.failed(savedContext,"watchdog-timeout")
                mutable.update { it.copy(nativeTrace=it.nativeTrace?.copy(outcome="timeout"),failedRequests=it.failedRequests+1,learning=AksaraContinuousLearning.snapshot(savedContext),error="Had masa respons dicapai. Teks separa dikekalkan; guna Retry jika perlu.") }
            } catch (e: CancellationException) {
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
                val publicHint = if(!publicOnly && (e.message.orEmpty().contains("Gemini sahaja",true)) && effective==null && documentText.isBlank() && !hasPlugin && state.value.messages.lastOrNull{it.id==assistant.id}?.text.isNullOrBlank()) " Untuk soalan umum yang tidak perlukan sejarah atau memori, taip /umum diikuti soalan. Jangan sertakan maklumat peribadi." else ""
                val message = (e.message ?: "Sambungan gagal. Cuba lagi.") + " " + recovery + publicHint +
                    if(retry != null && retry > 0) " Cuba semula selepas "+retry+" saat." else ""
                mutable.update { it.copy(error = message) }
            } finally {
                if(backgroundChat)ChatForegroundService.finish(getApplication<Application>(),requestId)
                renderer?.cancel()
                checkpoint?.cancel()
                pending.flush() // Stop/error must never discard the last streamed token.
                if (activeRequestId == requestId) {
                    mutable.update { value ->
                        val failureClass = when (value.nativeTrace?.outcome) {
                            "timeout" -> "timeout"
                            "cancelled" -> "cancelled"
                            "failed" -> if (value.nativeTrace.http != null) "backend" else "transport"
                            "unavailable" -> "provider_unavailable"
                            else -> null
                        }
                        val elapsed = (android.os.SystemClock.elapsedRealtime() - inferenceStarted)
                            .coerceIn(1L, 600_000L)
                        value.copy(responsePhase = "finalizing", executionTools = emptyMap(),
                            messages = value.messages.map { message ->
                                if (message.id != assistant.id) message else {
                                    val displayText = if (message.incomplete && message.text.isBlank()) when {
                                        value.nativeTrace?.http != null -> "Respons gagal · HTTP " + value.nativeTrace.http + "."
                                        value.nativeTrace?.audit?.containsKey("Access mode")==true -> "Respons personal tidak diterima. Tiada fallback automatik."
                                        value.nativeTrace?.privateContext == true && value.nativeTrace.eligible == 1 -> "Respons tidak diterima · laluan Private (Gemini sahaja)."
                                        else -> "Respons tidak diterima. Semak Butiran untuk punca."
                                    } else message.text
                                    message.copy(
                                        text = displayText,
                                        provider = message.provider ?: if (failureClass != null) value.nativeTrace?.provider else null,
                                        model = message.model ?: if (failureClass != null) value.nativeTrace?.model else null,
                                        durationMs = message.durationMs ?: elapsed,
                                        failureClass = failureClass
                                    )
                                }
                            })
                    }
                }
                withContext(NonCancellable) {
                    try {
                        check(storageReadable) { "Fail sesi asal belum dapat dibaca." }
                        persistArchive()
                        persistContext()
                    } catch (_: Exception) {
                        mutable.update { current -> current.copy(error = current.error
                            ?: "Sesi belum berjaya disimpan. Mesej kekal di skrin.") }
                    } finally {
                        if(activeRequestId==requestId){
                            activeRequestId=null
                            mutable.update{it.copy(busy=false,responsePhase="idle",executionTools=emptyMap())}
                        }
                    }
                }
            }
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
        val prefix = ChatBranching.prefix(snapshot.messages, userId, includeSelected = false) ?: return false
        val originalAmbient=ambient.replyForRetry(userId)
        val replyContext=originalAmbient.takeIf{question==original.text.trim()}.orEmpty()
        openBranch(prefix)
        return send(question,ambientContext=replyContext)
    }

    /** Regeneration creates an independent answer to the original user question. */
    fun regenerateFrom(answerId: String): Boolean {
        val question = ChatBranching.questionForRegeneration(state.value.messages, answerId)
        if(question==null) {
            mutable.update { it.copy(error = "Jawapan ini tidak boleh dijana semula tanpa lampiran asal. Muat naik lampiran sekali lagi.") }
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

    /** The user explicitly exports plain JSON; never include encrypted memory or tokens. */
    fun exportSessions(startId: String? = null): String {
        check(state.value.loaded && !state.value.busy && !archiveMutation && storageReadable) { "Arkib belum tersedia." }
        val current = state.value
        val combined = mergeActiveSessionArchive(current.archive, current.messages, current.sessionStarts)
        if (startId == null) return SessionTransferCodec.encode(combined, current.sessionStarts)
        val selected = groupSessions(combined, current.sessionStarts)
            .firstOrNull { it.startId == startId }
            ?: throw IllegalArgumentException("Sesi dipilih tidak lagi wujud.")
        return SessionTransferCodec.encode(selected.messages, listOf(selected.startId))
    }

    /**
     * Delete one chosen conversation only after a successful encrypted disk write.
     * The active chat clears only when it belongs to the deleted conversation.
     * Persistent learning and all remaining conversations are left untouched.
     */
    suspend fun deleteSession(startId: String): Boolean = withContext(Dispatchers.Main.immediate) {
        if (!state.value.loaded || state.value.busy || archiveMutation || !storageReadable || startId.isBlank()) {
            return@withContext false
        }
        archiveMutation=true
        try {
            archiveMutex.withLock {
                val current = state.value
                check(!current.busy && storageReadable) { "Sesi sedang digunakan." }
                val merged = mergeActiveSessionArchive(current.archive, current.messages, current.sessionStarts)
                val plan = planSessionRemoval(merged, current.sessionStarts, startId)
                    ?: return@withLock false
                // Clear derived records before committing deletion. On a failure the
                // canonical archive is still intact and can rebuild the index.
                check(contextReadable) { "Konteks tersulit belum dapat dibaca." }
                indexClearJob?.join()
                clearDerivedContext()
                // The derived summary must be durable BEFORE deleting its canonical owner.
                // If archive save fails afterwards, the original messages still exist and
                // can rebuild the summary. Never leave a deleted owner's summary on disk.
                val activeRemoved = current.messages.any { it.id in plan.removedIds }
                val contextRemoved = savedContext.sessionFirstId.isNotBlank() && savedContext.sessionFirstId in plan.removedIds
                withContext(NonCancellable) {
                    if(contextRemoved) contextMutex.withLock {
                        val cleared=savedContext.withoutRemovedSession(plan.removedIds.toSet())
                        contextStore.save(cleared)
                        savedContext=cleared
                        mutable.update { it.copy(summaryStatus="not_requested") }
                    }
                    store.save(plan.archive, plan.starts)
                    if(activeRemoved) activeAttachment=null
                    mutable.update { value ->
                        val updated = value.copy(
                            archive = plan.archive,
                            sessionStarts = plan.starts,
                            messages = if (activeRemoved) emptyList() else value.messages,
                            resumedFromHistory = if (activeRemoved) false else value.resumedFromHistory,
                            nextJourney = if (activeRemoved) null else value.nextJourney,
                            summaryStatus = if (activeRemoved || contextRemoved) "not_requested" else value.summaryStatus,
                            error = null
                        )
                        if (activeRemoved) clearAnswerDiagnostics(updated) else updated
                    }
                }
                true
            }
        } catch (e: CancellationException) { throw e }
        catch (e: Exception) {
            mutable.update {
                it.copy(error = "Sesi tidak dipadam. Arkib asal dikekalkan: " +
                    (e.message ?: "ralat storan").take(100))
            }
            false
        } finally { archiveMutation=false }
    }

    /** Validate before modifying any encrypted file; preserve original archive on failure. */
    suspend fun importSessions(content: String): Int = withContext(Dispatchers.Main.immediate) {
        check(state.value.loaded && !state.value.busy && !archiveMutation && storageReadable) { "Arkib belum tersedia." }
        archiveMutation=true
        try {
        val incoming=withContext(Dispatchers.Default) { SessionTransferCodec.decode(content) }
        archiveMutex.withLock {
            val current=state.value
            check(!current.busy && storageReadable) { "Tunggu sehingga respons tamat." }
            val combined=mergeActiveSessionArchive(current.archive,current.messages,current.sessionStarts)+incoming.messages
            val starts=(current.sessionStarts+incoming.sessionStarts).distinct()
            store.save(combined,starts)
            mutable.update { it.copy(archive=combined,sessionStarts=starts,error=null) }
        }
        incoming.sessionStarts.size
        } finally { archiveMutation=false }
    }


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

    /** User-confirmed deletion on this device, not a guarantee of remote erasure. */
    suspend fun eraseLocalData():Boolean = withContext(Dispatchers.Main.immediate) {
        if(!state.value.loaded || state.value.busy || archiveMutation || !storageReadable ||
            !contextReadable || !pendingReadable)return@withContext false
        archiveMutation=true
        eraseEpoch++
        try {
            remoteEpoch++;remoteJob?.cancelAndJoin();linkJob?.cancelAndJoin();deviceLink.clearLocal()
            withContext(Dispatchers.IO) { my.aksara.nativeapp.core.mcp.McpIntegrationService.get(getApplication<Application>()).clearRegistrations() }
            workspaceCheckpointJob?.cancelAndJoin()
            workspaceCheckpointMutex.withLock { store.clearWorkspaceCheckpoint() }
            indexClearJob?.join()
            clearDerivedContext()
            archiveMutex.withLock {
                contextMutex.withLock {
                    pendingMutex.withLock {
                        store.save(emptyList(),emptyList())
                        ambient.clearLocal()
                        // Reflect each committed deletion immediately. A later storage failure
                        // must not leave deleted conversations available to a subsequent save.
                        activeAttachment=null
                        mutable.update{clearAnswerDiagnostics(it.copy(messages=emptyList(),archive=emptyList(),sessionStarts=emptyList(),resumedFromHistory=false,summaryStatus="not_requested",nextJourney=null))}
                        savedContext=SavedConversationContext(memoryEnabled=false)
                        mutable.update{it.copy(memoryEnabled=false,memoryNotes="",learning=LearningSnapshot())}
                        contextStore.save(savedContext)
                        pendingStore.save(emptyList())
                        mutable.update{it.copy(pendingDrafts=emptyList())}
                        PersonalProviderVault(getApplication<Application>()).clear()
                        NativeQualityFeedback(getApplication<Application>()).clear()
                        NativeThinkingBenchmark(getApplication<Application>()).clear()
                        NativeEcosystemBridge.reset()
                        savedContext=SavedConversationContext(memoryEnabled=false)
                        activeAttachment=null
                        mutable.update { current ->
                            clearAnswerDiagnostics(current.copy(messages=emptyList(),archive=emptyList(),
                                sessionStarts=emptyList(),memoryEnabled=false,memoryNotes="",learning=LearningSnapshot(),
                                pendingDrafts=emptyList(),restoredWorkspace=null,resumedFromHistory=false,
                                summaryStatus="not_requested",nextJourney=null,error=null))
                        }
                    }
                }
            }
            true
        } catch(e:Exception) {
            mutable.update { it.copy(error="Padam data tidak lengkap: "+(e.message?:"periksa storan").take(120)+
                ". Semak arkib dan cuba lagi.") }
            false
        } finally { archiveMutation=false }
    }

    private fun linkNotice(text:String){
        // The command itself (including pairing secrets) never enters the conversation archive.
        mutable.update{it.copy(error=text.take(350))}
    }
    private fun startRemotePolling(){
        remoteJob?.cancel()
        val epoch=++remoteEpoch
        remoteJob=viewModelScope.launch {
            while(isActive&&deviceLink.remote&&DeviceLinkForeground.active.value&&epoch==remoteEpoch){
                try{
                    if(!state.value.busy&&!archiveMutation&&linkJob?.isActive!=true){
                        val job=deviceLink.poll()
                        if(job!=null){
                            if(job.optBoolean("approval"))linkNotice("Remote Android: "+job.optString("tool")+" · "+job.optString("arg").take(180)+". Taip /remote approve untuk luluskan tindakan dan penghantaran hasil.")
                            else if(NativeResourceGovernor.allowExtraWork(getApplication<Application>()))linkNotice(deviceLink.execute(job,false,nativeBridge))
                        }
                    }
                }catch(e:CancellationException){throw e}catch(_:Exception){linkNotice("Remote Android tergendala. Semak sambungan atau /remote off.")}
                delay(6000)
            }
        }
    }
    private fun handleLinkCommand(question:String):Boolean{
        val q=question.trim()
        val command=q.substringBefore(' ').lowercase(java.util.Locale.ROOT)
        if(command !in setOf("/link","/unlink","/shared","/remember","/forget","/remote"))return false
        if(linkJob?.isActive==true){linkNotice("Device Link sedang memproses arahan.");return true}
        val arg=q.substringAfter(' ',"").trim()
        linkJob=viewModelScope.launch {
            try{
                check(DeviceLinkForeground.active.value)
                when(command){
                    "/link"->{check(BuildConfig.NATIVE_CORE_ENABLED);remoteJob?.cancel();deviceLink.pause();deviceLink.pair(arg);linkNotice("Android dipasangkan. Sesi maksimum 8 jam; /shared on dan /remote on untuk mengaktifkan fungsi.")}
                    "/unlink"->{remoteEpoch++;remoteJob?.cancel();deviceLink.unlink();linkNotice("Android dinyahpaut dan nota bersama dipadam.")}
                    "/shared"->when(arg){
                        "on"->{check(savedContext.memoryEnabled&&contextReadable);deviceLink.enableShared();linkNotice("Nota bersama ON. Gunakan /remember nama teks. Nota peribadi asal tidak disalin.")}
                        "off","clear"->{deviceLink.disableShared();linkNotice("Nota bersama dipadam dan dimatikan.")}
                        "list"->{check(savedContext.memoryEnabled&&deviceLink.shared);linkNotice(deviceLink.notes().ifBlank{"Tiada nota bersama."})}
                        else->linkNotice("/shared on | off | list | clear")
                    }
                    "/remember","/forget"->{check(savedContext.memoryEnabled&&deviceLink.shared);deviceLink.request(if(command=="/remember")"remember" else "forget",arg);linkNotice("Nota bersama dikemas kini.")}
                    "/remote"->when(arg){
                        "on"->{deviceLink.enableRemote();startRemotePolling();linkNotice("Remote aktif ketika aplikasi di hadapan sahaja. Diagnostik berjalan automatik; tindakan sensitif memerlukan kelulusan.")}
                        "off"->{remoteEpoch++;remoteJob?.cancel();deviceLink.disableRemote();linkNotice("Remote dimatikan.")}
                        "approve"->{val job=deviceLink.pending?:error("Tiada tugasan");check(job.optBoolean("approval"));remoteJob?.cancelAndJoin();linkNotice(deviceLink.execute(job,true,nativeBridge));if(deviceLink.remote&&DeviceLinkForeground.active.value)startRemotePolling()}
                        "status"->linkNotice("Pairing: "+deviceLink.linked()+" · Remote: "+deviceLink.remote+" · Shared: "+deviceLink.shared+" · Pending: "+(deviceLink.pending?.optString("tool")?:"tiada"))
                        else->linkNotice("/remote on | off | status | approve")
                    }
                }
            }catch(e:CancellationException){throw e}catch(_:Exception){linkNotice("Device Link gagal atau arahan tidak dibenarkan. Semak pairing, memori dan sambungan.")}
        }
        return true
    }
    private fun finishedAnswer(messages:List<Message>,id:String)=messages.any{it.id==id&&!it.incomplete&&it.text.isNotBlank()}
    fun stop() {
        observedAutonomousId?.takeIf{it==AutonomousMediaService.activeId()}?.let{AutonomousMediaService.stop(getApplication<Application>(),it)}
        requestJob?.cancel()
    }
    private fun recoverAutonomousMessages(context:Application,messages:List<Message>):List<Message> = messages.map{m->
        if(m.role!="assistant"||(!m.incomplete&&m.text.isNotBlank()))m else {
            val status=AutonomousMediaService.receipt(context,m.id)
            val artifact=if(status!=null)AutonomousArtifacts.lookup(context,m.id)else null
            if(artifact!=null){
                val detail=if(artifact.kind==AutonomousCore.Kind.ZIP)AutonomousWorkspace.bundleSummary(artifact.file)+"\n" else ""
                m.copy(text="**Aksara Autonomous · hasil tersedia**\n\n"+artifact.file.name+" · "+artifact.file.length()+" bytes\n"+detail+"Gunakan Save atau Share.",incomplete=false,provider="aksara_local",model="autonomous-workspace-v15",toolsUsed=listOf("autonomous.artifact"))
            }else if(status in setOf("failed","cancelled","interrupted","complete"))m.copy(text="Autonomous · "+status+"\nID: "+m.id+"\nSemak /agent status atau /agent projects untuk checkpoint.",incomplete=false,provider="aksara_local",model="autonomous-workspace-v15") else m
        }
    }
}
