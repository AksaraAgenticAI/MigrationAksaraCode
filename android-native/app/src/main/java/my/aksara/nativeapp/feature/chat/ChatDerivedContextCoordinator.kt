package my.aksara.nativeapp.feature.chat

import android.app.Application
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import my.aksara.nativeapp.core.storage.Message
import my.aksara.nativeapp.core.storage.FactStamp

/** Owns optional local embedding runtime and derived indexes.
 * Encrypted canonical memory remains in SessionContextStore/SessionStore.
 * Erasure uses the existing ViewModel coroutine scope. */
internal class ChatDerivedContextCoordinator(
    private val app: Application,
    private val scope: CoroutineScope,
    private val onEmbeddingPrepare: () -> Unit,
    private val onClearFailure: () -> Unit
) {
    private val semanticVectorIndex = my.aksara.nativeapp.core.storage.VectorIndexStore(app)
    private val knowledgeGraphStore = my.aksara.engine.knowledgegraph.SqliteKnowledgeGraphStore(app)
    private val embeddingInstallMutex = Mutex()
    private var unifiedContextEngine: UnifiedContextEngine? = null
    private var indexedContextFingerprint: String? = null
    private var indexClearJob: Job? = null
    private val derivedIndexMutex = Mutex()

    /** Canonical sessions are authoritative; derived recall can always be rebuilt. */
    suspend fun clearDerivedContext() {
        derivedIndexMutex.withLock {
            // A queued clear must invalidate the fingerprint AFTER any earlier rebuild.
            indexedContextFingerprint = null
            withContext(Dispatchers.IO + NonCancellable) {
                val vector = runCatching { semanticVectorIndex.clear() }
                val graph = runCatching { knowledgeGraphStore.clear() }
                vector.getOrThrow()
                graph.getOrThrow()
            }
            unifiedContextEngine?.invalidateCanonicalIndex()
        }
    }

    suspend fun ensureUnifiedContextEngine(notifyPreparation:Boolean=true): UnifiedContextEngine? =
        embeddingInstallMutex.withLock {
            unifiedContextEngine?.let { return@withLock it }
            if (android.os.Build.SUPPORTED_ABIS.none { it == "arm64-v8a" }) return@withLock null
            if (!NativeResourceGovernor.allowEmbeddingWork(app)) return@withLock null
            var runtime = my.aksara.nativeapp.core.embedding.E5SmallEmbeddingRuntimeFactory
                .createIfInstalled(app)
            if (runtime == null) {
                // Assets are already packaged in the APK; this only copies them locally.
                if(notifyPreparation)onEmbeddingPrepare()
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

    /** New facts do not require rebuilding all archive vectors. Replacement
     * and deletion still erase derived data before subsequent recall. */
    fun ownerMemoryChanged(before:String,after:String){
        val previous=NativeMemoryIntegrity.consolidate(before).lines().filter{it.isNotBlank()}.toSet()
        val current=NativeMemoryIntegrity.consolidate(after).lines().filter{it.isNotBlank()}.toSet()
        if(!current.containsAll(previous))scheduleClear()
    }

    fun scheduleClear() {
        indexedContextFingerprint = null
        val previousClear = indexClearJob
        indexClearJob = scope.launch {
            previousClear?.join()
            try { clearDerivedContext() }
            catch (e: CancellationException) { throw e }
            catch (_: Exception) { onClearFailure() }
        }
    }

    suspend fun awaitPendingClear() { indexClearJob?.join() }

    suspend fun recallArchive(
        archive: List<Message>, starts: List<String>, exclude: Set<String>,
        request: NativeEpisodicMemory.Request, factStamps: List<FactStamp> = emptyList(),onValidation:(Boolean)->Unit={}
    ) = withContext(Dispatchers.Default) {
        NativeEpisodicMemory.ranked(archive, starts, exclude, request, { ensureActive() }, factStamps) { topic, limit ->
            if (!NativeResourceGovernor.allowEmbeddingWork(app)) return@ranked null
            awaitPendingClear()
            withTimeoutOrNull(1500L) {
                val engine = ensureUnifiedContextEngine() ?: return@withTimeoutOrNull null
                derivedIndexMutex.withLock {
                    onValidation(true)
                    try{engine.searchArchive(topic, limit)}finally{onValidation(false)}
                }
            }
        }
    }

    /** Read-only: hashes of the archived questions nearest to [topic], best first. Never installs a model or changes the index. */
    suspend fun searchMeaning(topic:String):List<String> = withContext(Dispatchers.Default) {
        if(NativeSemanticRetrieval.blocksMemory(topic)||!NativeResourceGovernor.allowEmbeddingWork(app))return@withContext emptyList()
        awaitPendingClear()
        withTimeoutOrNull(2500L) {
            val engine=ensureUnifiedContextEngine(notifyPreparation=false)?:return@withTimeoutOrNull emptyList()
            derivedIndexMutex.withLock{engine.searchArchive(topic,NativeEpisodicMemory.SEMANTIC_CANDIDATES)}
                .filter{it.similarity.isFinite()&&it.similarity>=NativeEpisodicMemory.MIN_SEMANTIC_SIMILARITY}
                .sortedByDescending{it.similarity}.map{it.sourceIdHash}
        }.orEmpty()
    }

    /** Idle E5 preparation reuses the same archive fingerprint, mutex and
     * canonical vector namespace as foreground retrieval. No new model/store. */
    suspend fun prepareSemanticDreaming(archive:List<Message>,notes:String,stamps:List<FactStamp>,
        onWork:()->Unit={},isCurrent:()->Boolean):UnifiedContextEngine.DreamingProgress? {
        if(!isCurrent()||!NativeResourceGovernor.allowEmbeddingWork(app))return null
        awaitPendingClear()
        if(!isCurrent())return null
        return withTimeoutOrNull(12_000L){
            val engine=ensureUnifiedContextEngine(notifyPreparation=false)?:return@withTimeoutOrNull null
            val fingerprint=withContext(Dispatchers.Default){ChatContextFingerprint.compute(archive){ensureActive()}}
            derivedIndexMutex.withLock {
                if(!isCurrent()||!NativeResourceGovernor.allowEmbeddingWork(app))return@withLock null
                if(indexedContextFingerprint!=fingerprint){
                    onWork()
                    indexedContextFingerprint=null
                    val progress=engine.prepareArchiveDreaming(archive,stamps,fingerprint){
                        DreamingAvailability.idle&&NativeResourceGovernor.allowEmbeddingWork(app)
                    }
                    if(!isCurrent())return@withLock null
                    if(progress.remaining>0)return@withLock progress
                    indexedContextFingerprint=fingerprint
                }
                engine.prepareSemanticDreaming(notes,true){DreamingAvailability.idle&&NativeResourceGovernor.allowEmbeddingWork(app)}
            }
        }
    }

    suspend fun extractDreamingKnowledge(source:DreamingKnowledge.Turn,isCurrent:()->Boolean):List<DreamingKnowledge.Entry>? {
        if(!isCurrent()||!NativeResourceGovernor.allowEmbeddingWork(app))return null
        return withTimeoutOrNull(8_000L){
            val engine=ensureUnifiedContextEngine(notifyPreparation=false)?:return@withTimeoutOrNull null
            if(!isCurrent()||!derivedIndexMutex.tryLock())return@withTimeoutOrNull null
            // The governor has admitted this slice. Only check the cheap activity
            // signal between individual embeddings, never poll Android per token.
            try{engine.extractDreamingKnowledge(source){DreamingAvailability.idle}.takeIf{isCurrent()}}
            finally{derivedIndexMutex.unlock()}
        }
    }

    // Foreground retrieval must never wait behind a cold rebuild or an erase.
    // Canonical history/notes remain available when the optional index is not ready.
    fun readyEngine():UnifiedContextEngine? = unifiedContextEngine.takeIf{indexClearJob?.isActive!=true}

    suspend fun retrieveReady(
        engine:UnifiedContextEngine,completed:List<Message>,semanticCorpus:List<Message>,question:String,
        maxHistoryChars:Int,maxHistoryTurns:Int,factStamps:List<FactStamp>,memoryNotes:String,
        semanticSessionStarts:List<String>,budgetMs:Long=1500L
    ):UnifiedContextEngine.RetrievedContext? {
        if(budgetMs<=0||indexClearJob?.isActive==true||!derivedIndexMutex.tryLock())return null
        return try{
            if(indexedContextFingerprint==null||engine!==unifiedContextEngine)return null
            // Include the full archive identity check in the existing foreground
            // budget, not a separate unbounded scan before admission.
            withTimeoutOrNull(budgetMs){
                val fingerprint=withContext(Dispatchers.Default){ChatContextFingerprint.compute(semanticCorpus){ensureActive()}}
                if(indexedContextFingerprint!=fingerprint||engine!==unifiedContextEngine)return@withTimeoutOrNull null
                engine.retrieve(completed,question,memoryNotes,memoryEnabled=true,
                    maxHistoryChars=maxHistoryChars,maxHistoryTurns=maxHistoryTurns,semanticMessages=semanticCorpus,
                    factStamps=factStamps,semanticSessionStarts=semanticSessionStarts)
            }
        }finally{derivedIndexMutex.unlock()}
    }

    suspend fun retrieve(
        engine: UnifiedContextEngine,
        completed: List<Message>,
        semanticCorpus: List<Message>,
        question: String,
        fingerprint: String,
        maxHistoryChars: Int,
        maxHistoryTurns: Int,
        factStamps: List<FactStamp> = emptyList(),
        memoryNotes:String="",
        semanticSessionStarts:List<String> = emptyList()
    ): UnifiedContextEngine.RetrievedContext {
        awaitPendingClear()
        return derivedIndexMutex.withLock {
        if (indexedContextFingerprint != fingerprint) {
            // A failed or cancelled rebuild can leave a partially replaced index.
            indexedContextFingerprint = null
            engine.rebuildIndex(semanticCorpus, memoryEnabled = true, factStamps = factStamps)
            indexedContextFingerprint = fingerprint
        }
        engine.retrieve(completed, question, memoryNotes, memoryEnabled = true,
            maxHistoryChars = maxHistoryChars, maxHistoryTurns = maxHistoryTurns,
            semanticMessages = semanticCorpus, factStamps = factStamps,
            semanticSessionStarts=semanticSessionStarts)
        }
    }

    suspend fun indexCompletedTurn(
        engine: UnifiedContextEngine?,
        indexedCorpus: List<Message>,
        user: Message,
        assistant: Message
    ) {
        derivedIndexMutex.withLock {
            val priorFingerprint = indexedContextFingerprint
            val baseMatches = engine != null && priorFingerprint != null &&
                withContext(Dispatchers.Default) { ChatContextFingerprint.compute(indexedCorpus) { ensureActive() } } == priorFingerprint &&
                indexedContextFingerprint == priorFingerprint
            indexedContextFingerprint = null
            val indexed = engine?.indexCompletedTurn(user, assistant, memoryEnabled = true) == true
            // A single successful upsert cannot prove all preceding turns are indexed.
            if (indexed && baseMatches) indexedContextFingerprint = withContext(Dispatchers.Default) {
                ChatContextFingerprint.compute(
                    indexedCorpus.filterNot { it.id == user.id || it.id == assistant.id } + user + assistant
                ) { ensureActive() }
            }
        }
    }

    fun invalidateFingerprint() { indexedContextFingerprint = null }

    fun resetEngine() {
        runCatching { unifiedContextEngine?.close() }
        unifiedContextEngine = null
        indexedContextFingerprint = null
    }
}
