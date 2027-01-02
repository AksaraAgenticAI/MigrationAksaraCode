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
    // The one native lease owns model construction, embedded queries, derived
    // index mutations and native disposal. No direct caller receives an unleased engine.
    @Volatile private var unifiedContextEngine: UnifiedContextEngine? = null
    private var installJob: Deferred<Unit>? = null
    @Volatile private var indexedContextFingerprint: String? = null
    @Volatile private var indexClearJob: Job? = null
    private val derivedIndexMutex = Mutex()
    @Volatile private var disposed = false
    private val cleanupScope = CoroutineScope(SupervisorJob()+Dispatchers.IO)
    private val retirement=NativeEmbeddingRetirement(derivedIndexMutex,cleanupScope)
    private fun unavailable()=disposed||retirement.pending||indexClearJob?.isActive==true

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

    /** One copy for everyone who waits. A caller that runs out of time leaves; the copy goes on and serves the next one. */
    private suspend fun install() {
        val job = installJob?.takeIf { it.isActive } ?: scope.async(Dispatchers.IO) {
            my.aksara.nativeapp.core.embedding.E5SmallAssetInstaller(app).installIfNeeded(); Unit
        }.also { installJob = it }
        job.await()
    }

    /** Only called while derivedIndexMutex is held. With install=false use
     * the existing local files, never prepare assets or install in search. */
    private suspend fun ensureUnifiedContextEngine(notifyPreparation:Boolean=true,install:Boolean=true): UnifiedContextEngine? {
        if(disposed||retirement.pending)return null
        unifiedContextEngine?.let {
            if (withContext(Dispatchers.IO) { my.aksara.nativeapp.core.embedding.E5SmallEmbeddingRuntimeFactory.installed(app) }) {
                return it.takeUnless { disposed||retirement.pending }
            }
            unifiedContextEngine = null
            indexedContextFingerprint = null
            withContext(Dispatchers.IO+NonCancellable) { it.close() }
        }
        if (android.os.Build.SUPPORTED_ABIS.none { it == "arm64-v8a" }) return null
        if (!NativeResourceGovernor.allowEmbeddingWork(app)) return null
        var runtime = withContext(Dispatchers.IO) {
            my.aksara.nativeapp.core.embedding.E5SmallEmbeddingRuntimeFactory.createIfInstalled(app)
        }
        if (runtime == null) {
            if (!install) return null
            currentCoroutineContext().ensureActive()
            if(notifyPreparation)onEmbeddingPrepare()
            install()
            if (disposed||retirement.pending||!NativeResourceGovernor.allowEmbeddingWork(app)) return null
            runtime = withContext(Dispatchers.IO) {
                my.aksara.nativeapp.core.embedding.E5SmallEmbeddingRuntimeFactory.createIfInstalled(app)
            }
        }
        val ready = runtime ?: return null
        if(disposed||retirement.pending){
            withContext(Dispatchers.IO+NonCancellable){ready.close()}
            return null
        }
        return UnifiedContextEngine(
            semanticVectorIndex, ready, my.aksara.nativeapp.core.embedding.E5SmallModelManifest.MODEL_VERSION, knowledgeGraphStore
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
            onValidation(true)
            try { optionalEngineWork(1500L,notifyPreparation=true) { it.searchArchive(topic,limit) } }
            finally { onValidation(false) }
        }
    }

    /** Read-only hashes; never installs a model or changes the index. */
    suspend fun searchMeaning(topic:String):List<String> = withContext(Dispatchers.Default) {
        if(NativeSemanticRetrieval.isPrivate(topic)||!NativeResourceGovernor.allowEmbeddingWork(app))return@withContext emptyList()
        awaitPendingClear()
        optionalEngineWork(2500L,install=false){engine->
            engine.searchArchive(topic,NativeEpisodicMemory.SEMANTIC_CANDIDATES)
                .filter{it.similarity.isFinite()&&it.similarity>=NativeEpisodicMemory.MIN_SEMANTIC_SIMILARITY}
                .sortedByDescending{it.similarity}.map{it.sourceIdHash}
        }.orEmpty()
    }

    /** Attached-document semantic ranking is required work once admitted:
     * preserve the entire original rank, with no additional latency or content
     * cutoff. Wait for the shared native owner off Main instead of silently
     * downgrading because Dreaming, another query or retirement holds the lease. */
    suspend fun retrieveDocument(question:String,text:String,name:String,maxChars:Int):UnifiedContextEngine.DocumentRecall? =
        awaitOwnedLocalWork(scope) {
            while(!disposed) {
                awaitPendingClear()
                retirement.awaitIdle()
                var retry=false
                val result=derivedIndexMutex.withLock {
                    if(disposed)return@withLock null
                    if(unavailable()){
                        retry=true
                        return@withLock null
                    }
                    val engine=ensureUnifiedContextEngine(notifyPreparation=false)
                    if(unavailable()){
                        retry=true
                        return@withLock null
                    }
                    engine?.retrieveDocument(question,text,name,maxChars)
                }
                if(!retry)return@awaitOwnedLocalWork result
            }
            null
        }

    private suspend fun <T> optionalEngineWork(budgetMs:Long,install:Boolean=true,notifyPreparation:Boolean=false,block:suspend(UnifiedContextEngine)->T):T? {
        if(disposed)return null
        return awaitOptionalLocalWork(scope,budgetMs) {
            // Explicit recall and Search Meaning previously waited for the native
            // lease within their existing budgets. Preserve that opportunity.
            retirement.awaitIdle()
            derivedIndexMutex.withLock {
                if(unavailable())return@withLock null
                val engine=ensureUnifiedContextEngine(notifyPreparation=notifyPreparation,install=install)?:return@withLock null
                if(unavailable())return@withLock null
                block(engine)
            }
        }
    }

    /** Idle E5 preparation reuses the same archive fingerprint, mutex and
     * canonical vector namespace as foreground retrieval. No new model/store. */
    suspend fun prepareSemanticDreaming(archive:List<Message>,notes:String,stamps:List<FactStamp>,
        onWork:()->Unit={},isCurrent:()->Boolean):UnifiedContextEngine.DreamingProgress? {
        if(!isCurrent()||!NativeResourceGovernor.allowEmbeddingWork(app))return null
        awaitPendingClear()
        if(!isCurrent())return null
        return withTimeoutOrNull(12_000L){
            val fingerprint=withContext(Dispatchers.Default){ChatContextFingerprint.compute(archive){ensureActive()}}
            derivedIndexMutex.withLock {
                if(unavailable()||!isCurrent()||!NativeResourceGovernor.allowEmbeddingWork(app))return@withLock null
                val engine=ensureUnifiedContextEngine(notifyPreparation=false)?:return@withLock null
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
                val allowed={DreamingAvailability.idle&&NativeResourceGovernor.allowEmbeddingWork(app)}
                val facts=engine.prepareSemanticDreaming(notes,true,allowed)
                if(facts.remaining>0)return@withLock facts
                val sources=stamps.filter{!it.forgotten&&it.sourceMessageId.isNotBlank()}.associate{NativeMemoryIntegrity.topicKey(it.topic) to it.sourceMessageId}
                engine.prepareMeanings(notes,askedWords(archive),sources,allowed).let{it.copy(indexed=it.indexed+facts.indexed)}
            }
        }
    }

    /** What was asked, by the message it was asked in and by the answer to it. */
    private fun askedWords(archive:List<Message>):Map<String,String> = buildMap{
        archive.forEachIndexed{at,row->
            if(row.role=="user")put(row.id,row.text)
            else archive.getOrNull(at-1)?.takeIf{it.role=="user"}?.let{put(row.id,it.text)}
        }
    }

    /** What the notes are about, and which are close in meaning. Null while that is still being worked out. */
    suspend fun subjects(notes:String):Map<String,String>? = derivedIndexMutex.withLock{
        if(unavailable())null else withContext(Dispatchers.Default){unifiedContextEngine?.subjects(notes)}
    }
    suspend fun closeNotes(notes:String):List<Triple<String,String,Float>> = derivedIndexMutex.withLock{
        if(unavailable())emptyList() else withContext(Dispatchers.Default){unifiedContextEngine?.close(notes)}.orEmpty()
    }

    suspend fun extractDreamingKnowledge(source:DreamingKnowledge.Turn,isCurrent:()->Boolean):List<DreamingKnowledge.Entry>? {
        if(!isCurrent()||!NativeResourceGovernor.allowEmbeddingWork(app))return null
        return withTimeoutOrNull(8_000L){
            if(unavailable()||!isCurrent()||!derivedIndexMutex.tryLock())return@withTimeoutOrNull null
            try{
                if(unavailable())return@withTimeoutOrNull null
                val engine=ensureUnifiedContextEngine(notifyPreparation=false)?:return@withTimeoutOrNull null
                engine.extractDreamingKnowledge(source){DreamingAvailability.idle}.takeIf{isCurrent()}
            }finally{derivedIndexMutex.unlock()}
        }
    }

    // Foreground retrieval must never wait behind a cold rebuild or an erase.
    // Canonical history/notes remain available when the optional index is not ready.
    fun readyEngine():UnifiedContextEngine? = unifiedContextEngine.takeIf{!unavailable()}

    suspend fun retrieveReady(
        engine:UnifiedContextEngine,completed:List<Message>,semanticCorpus:List<Message>,question:String,
        maxHistoryChars:Int,maxHistoryTurns:Int,factStamps:List<FactStamp>,memoryNotes:String,
        semanticSessionStarts:List<String>,budgetMs:Long=1500L
    ):UnifiedContextEngine.RetrievedContext? {
        if(budgetMs<=0||unavailable())return null
        return awaitOptionalLocalWork(scope,budgetMs){
            if(unavailable()||!derivedIndexMutex.tryLock())return@awaitOptionalLocalWork null
            try{
                if(unavailable()||indexedContextFingerprint==null||engine!==unifiedContextEngine)return@awaitOptionalLocalWork null
                val fingerprint=withContext(Dispatchers.Default){ChatContextFingerprint.compute(semanticCorpus){ensureActive()}}
                if(indexedContextFingerprint!=fingerprint||engine!==unifiedContextEngine)return@awaitOptionalLocalWork null
                engine.retrieve(completed,question,memoryNotes,memoryEnabled=true,
                    maxHistoryChars=maxHistoryChars,maxHistoryTurns=maxHistoryTurns,semanticMessages=semanticCorpus,
                    factStamps=factStamps,semanticSessionStarts=semanticSessionStarts)
            }finally{derivedIndexMutex.unlock()}
        }
    }

    suspend fun selectBrainSections(question:String,budgetMs:Long=250L):List<String>{
        val engine=readyEngine()?:return emptyList()
        return awaitOptionalLocalWork(scope,budgetMs){
            if(!derivedIndexMutex.tryLock())return@awaitOptionalLocalWork emptyList()
            try{
                if(engine!==unifiedContextEngine||unavailable())return@awaitOptionalLocalWork emptyList()
                engine.selectBrainSections(app,question,budgetMs)
            }finally{derivedIndexMutex.unlock()}
        }.orEmpty()
    }

    suspend fun indexCompletedTurn(
        engine: UnifiedContextEngine?,
        indexedCorpus: List<Message>,
        user: Message,
        assistant: Message
    ) {
        derivedIndexMutex.withLock {
            if(unavailable()||engine!==unifiedContextEngine)return@withLock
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

    /** Immediately withdraw admission, then close on IO only after the last
     * native worker actually returns. Scope is independent only for teardown;
     * a cancelled ViewModel cannot prevent cleanup or schedule new inference. */
    fun resetEngine() {
        indexedContextFingerprint = null
        retirement.request {
            val retired=unifiedContextEngine
            unifiedContextEngine=null
            indexedContextFingerprint=null
            retired?.close()
        }
    }

    fun close() {
        disposed=true
        resetEngine()
    }
}
