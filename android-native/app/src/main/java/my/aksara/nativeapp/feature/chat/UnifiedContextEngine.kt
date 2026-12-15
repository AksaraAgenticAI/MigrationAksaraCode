package my.aksara.nativeapp.feature.chat

import java.io.Closeable
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import my.aksara.nativeapp.core.embedding.TextEmbeddingRuntime
import my.aksara.nativeapp.core.embedding.EmbeddingPurpose
import my.aksara.nativeapp.core.storage.Message
import my.aksara.nativeapp.core.storage.FactStamp
import my.aksara.nativeapp.core.storage.VectorIndex
import my.aksara.nativeapp.core.storage.VectorMath
import my.aksara.engine.knowledgegraph.GraphEdge
import my.aksara.engine.knowledgegraph.GraphNode
import my.aksara.engine.knowledgegraph.GraphTraversalRequest
import my.aksara.engine.knowledgegraph.KnowledgeGraphStore
import my.aksara.engine.knowledgegraph.KnowledgeGraphTraversal
import java.security.MessageDigest
import kotlinx.coroutines.ensureActive

/**
 * Coordinates bounded conversational context with the rebuildable local semantic index.
 * The encrypted SessionStore archive remains the sole source of truth.
 */
internal class UnifiedContextEngine(
    private val vectorIndex: VectorIndex,
    private val embeddingRuntime: TextEmbeddingRuntime,
    private val modelVersion: String,
    private val graphStore: KnowledgeGraphStore? = null
) : Closeable {
    data class RetrievedContext(
        val history: List<Message>,
        val semanticMatches: List<Message>,
        val selectedMemory: String,
        val graphMatches: List<Message> = emptyList(),
        val memoryTopics:List<String> = emptyList()
    )

    // The same encrypted vector table and E5 runtime also serve canonical
    // note sources. A namespace prevents note matches crowding archive recall.
    private val canonicalNamespace="mem:"+hash(modelVersion)
    private val canonicalIndexed=mutableSetOf<String>()
    init {
        require(modelVersion.matches(Regex("[A-Za-z0-9._:-]{1,100}")))
    }

    /** Rebuild derived vectors from eligible user/assistant turns; never persist message text. */
    suspend fun rebuildIndex(messages: List<Message>, memoryEnabled: Boolean,
                             factStamps: List<FactStamp> = emptyList()): Int =
        withContext(Dispatchers.IO) {
            canonicalIndexed.clear()
            if (!memoryEnabled) {
                vectorIndex.clear()
                graphStore?.clear()
                return@withContext 0
            }
            vectorIndex.clear()
            graphStore?.clear()
            vectorIndex.retainModelVersion(modelVersion)
            var indexed = 0
            // Preserve the original adjacent user/assistant pair before any filtering.
            // The encrypted archive is canonical. Rebuild from every eligible pair so
            // semantic recall can cross session boundaries after restart.
            val eligibleIds = ContextPolicy.withoutSupersededPairs(messages, factStamps)
                .map { it.id }.toSet()
            for ((user, row) in recallPairs(messages)) {
                kotlinx.coroutines.currentCoroutineContext().ensureActive()
                if (user.id !in eligibleIds || row.id !in eligibleIds) continue
                val source = (user.text.take(1800) + "\n" + row.text.take(1800)).take(3600)
                val vector = embeddingRuntime.embed(source, EmbeddingPurpose.PASSAGE)
                vectorIndex.upsert(user.id, modelVersion, vector)
                indexGraphTurn(user, row)
                indexed++
            }
            indexed
        }

    /** Index one newly completed, eligible turn without rebuilding the entire archive. */
    suspend fun indexCompletedTurn(user: Message, assistant: Message, memoryEnabled: Boolean): Boolean =
        withContext(Dispatchers.IO) {
            if (!memoryEnabled) {
                vectorIndex.clear()
                graphStore?.clear()
                return@withContext false
            }
            if (user.role != "user" || user.incomplete || assistant.role != "assistant" || assistant.incomplete ||
                user.text.isBlank() || assistant.text.isBlank() ||
                NativeSemanticRetrieval.isPrivate(user.text) ||
                NativeSemanticRetrieval.isPrivate(assistant.text) ||
                NativeEpisodicMemory.request(user.text) != null ||
                NativeEpisodicMemory.cloudHistory(listOf(user, assistant)).size != 2) {
                return@withContext false
            }
            val source = (user.text.take(1800) + "\n" + assistant.text.take(1800)).take(3600)
            vectorIndex.upsert(user.id, modelVersion,
                embeddingRuntime.embed(source, EmbeddingPurpose.PASSAGE))
            indexGraphTurn(user, assistant)
            true
        }

    /** Reuse the installed runtime without replacing the active vector/graph index. */
    suspend fun rankArchive(topic: String, hits: List<NativeEpisodicMemory.Hit>) =
        withContext(Dispatchers.Default) {
            val query = VectorMath.normalized(embeddingRuntime.embed(topic, EmbeddingPurpose.QUERY))
            hits.map { hit ->
                kotlinx.coroutines.currentCoroutineContext().ensureActive()
                val passage = embeddingRuntime.embed(hit.user + "\n" + hit.answer, EmbeddingPurpose.PASSAGE)
                val similarity = VectorMath.cosineNormalized(query, VectorMath.normalized(passage))
                require(similarity.isFinite())
                hit to similarity
            }.sortedByDescending { (hit, similarity) -> hit.score + similarity * 4f }.map { it.first }
        }

    internal data class DreamingProgress(val indexed:Int,val remaining:Int)
    private fun canonicalEntries(notes:String)=NativeMemoryIntegrity.consolidate(notes).lines().mapNotNull{line->
        val topic=NativeMemoryIntegrity.revisionTopic(line)?:return@mapNotNull null
        if(!NativeMemoryIntegrity.eligibleNote(line)||NativeSemanticRetrieval.isPrivate(line))return@mapNotNull null
        Triple("memory:"+hash(line),topic,line)
    }

    /** E5-first Dreaming: prepare existing derived memory vectors without
     * changing any owner fact or requiring a generative model. */
    suspend fun prepareSemanticDreaming(notes:String,memoryEnabled:Boolean,
        allowWork:()->Boolean={true}):DreamingProgress=withContext(Dispatchers.IO){
        if(!memoryEnabled)return@withContext DreamingProgress(0,0)
        indexCanonicalEntries(canonicalEntries(notes),allowWork)
    }

    // Must be called under the same derived-index mutex as a physical clear.
    internal fun invalidateCanonicalIndex(){canonicalIndexed.clear()}

    private suspend fun indexCanonicalEntries(entries:List<Triple<String,String,String>>,
        allowWork:()->Boolean):DreamingProgress{
        val live=entries.map{it.first}.toSet()
        (canonicalIndexed-live).forEach{id->vectorIndex.deleteSource(id);canonicalIndexed.remove(id)}
        val started=System.nanoTime()
        var indexed=0
        for((id,_,line) in entries){
            kotlinx.coroutines.currentCoroutineContext().ensureActive()
            if(id in canonicalIndexed)continue
            // Bound work per slice, not storage. Idle slices resume only after progress.
            if(!allowWork()||System.nanoTime()-started>1_200_000_000L)break
            val vector=embeddingRuntime.embed(line,EmbeddingPurpose.PASSAGE)
            kotlinx.coroutines.currentCoroutineContext().ensureActive()
            vectorIndex.upsert(id,canonicalNamespace,vector)
            canonicalIndexed.add(id)
            indexed++
        }
        return DreamingProgress(indexed,entries.count{it.first !in canonicalIndexed})
    }

    private suspend fun canonicalTopics(notes:String,queryVector:FloatArray,budget:Int):List<String>{
        val entries=canonicalEntries(notes)
        indexCanonicalEntries(entries){true}
        if(entries.isEmpty()||canonicalIndexed.isEmpty())return emptyList()
        val byHash=entries.associate{hash(it.first) to it.second}
        val average=entries.map{it.third.length.coerceAtLeast(1).toLong()}.average().toInt().coerceAtLeast(1)
        val limit=(budget/average).coerceIn(1,entries.size)
        return vectorIndex.search(queryVector,canonicalNamespace,limit)
            .filter{it.similarity.isFinite()&&it.similarity>=MIN_SEMANTIC_SIMILARITY&&it.similarity<=1f}
            .mapNotNull{byHash[it.sourceIdHash]}.distinct()
    }

    suspend fun retrieve(
        messages: List<Message>,
        question: String,
        memoryNotes: String,
        memoryEnabled: Boolean,
        maxHistoryChars: Int = 28_000,
        maxHistoryTurns: Int = 24,
        semanticMessages: List<Message> = messages,
        factStamps: List<FactStamp> = emptyList()
    ): RetrievedContext = withContext(Dispatchers.IO) {
        val supersededActiveIds = messages.map { it.id }.toSet() -
            ContextPolicy.withoutSupersededPairs(messages, factStamps).map { it.id }.toSet()
        val eligibleMessages = NativeEpisodicMemory.cloudHistory(messages)
            .filterNot { it.id in supersededActiveIds }
            .filter { !it.incomplete && it.text.isNotBlank() && it.role in setOf("user", "assistant") }
        // Memory OFF and privacy-filtered requests must never receive saved notes,
        // even when this engine is called directly rather than through ChatViewModel.
        val selectedMemory = if (memoryEnabled && !NativeSemanticRetrieval.isPrivate(question)) {
            ContextPolicy.selectMemory(memoryNotes, question)
        } else {
            ""
        }
        if (!memoryEnabled || question.length !in 3..400 ||
            NativeSemanticRetrieval.isPrivate(question)) {
            return@withContext RetrievedContext(ContextPolicy.selectHistory(eligibleMessages,question,maxHistoryChars,maxHistoryTurns), emptyList(), selectedMemory, emptyList())
        }
        val history = ContextPolicy.selectHistory(eligibleMessages, question, maxHistoryChars, maxHistoryTurns, fillSpare=false)
        val queryVector = embeddingRuntime.embed(question.take(400), EmbeddingPurpose.QUERY)
        val memoryTopics=canonicalTopics(memoryNotes,queryVector,maxHistoryChars)
        val matches = vectorIndex.search(queryVector, modelVersion, 8)
            .filter { it.similarity >= MIN_SEMANTIC_SIMILARITY }
        // Explicit owner revisions outrank older conversational assertions. Keep
        // the archive intact for explicit historical recall, but do not promote a
        // superseded topic into the current inference context.
        val eligibleSemanticIds = ContextPolicy.withoutSupersededPairs(semanticMessages, factStamps)
            .map { it.id }.toSet()
        val pairsBySource = recallPairs(semanticMessages).filter { it.first.id in eligibleSemanticIds && it.second.id in eligibleSemanticIds }
            .associateBy { hash(it.first.id) }
        val semanticPairs = matches.filter { it.similarity.isFinite() && it.similarity <= 1f }
            .sortedByDescending { it.similarity }
            .mapNotNull { match -> pairsBySource[match.sourceIdHash]?.let { listOf(it.first, it.second) } }
            .distinctBy { it.first().id }
        val semantic = semanticPairs.flatten().distinctBy { it.id }
        val graphPairs = retrieveGraphPairs(question, pairsBySource)
        val graph = graphPairs.flatten().distinctBy { it.id }
        // E5 note matches can lead back to their exact, still-eligible owner
        // sources. This is an association, not an inferred new fact or truth claim.
        val noteRanks=memoryTopics.mapIndexed{index,topic->topic.trim().lowercase(java.util.Locale.ROOT) to index}.toMap()
        val associatedPairs=factStamps.asSequence().filter{!it.forgotten&&it.sourceMessageId.isNotBlank()}
            .mapNotNull{stamp->noteRanks[stamp.topic.trim().lowercase(java.util.Locale.ROOT)]?.let{rank->
                pairsBySource[hash(stamp.sourceMessageId)]?.let{pair->rank to pair}
            }}.sortedBy{it.first}.map{listOf(it.second.first,it.second.second)}
            .distinctBy{it.first().id}.toList()
        val historyIds = history.mapTo(HashSet()) { it.id }
        val turnLimit = maxHistoryTurns.coerceIn(1,300)
        val budget = maxHistoryChars.coerceIn(1000, if(turnLimit>24)500_000 else 60_000)
        var remaining = (budget - history.sumOf { it.text.length }).coerceAtLeast(0)
        val attributedSemantic = mutableListOf<Message>()
        for (pair in semanticPairs) {
            val missing = pair.filterNot { it.id in historyIds || attributedSemantic.any { added -> added.id == it.id } }
            if (missing.isEmpty()) continue
            val tagged = missing.map { row ->
                row.copy(text = SEMANTIC_SOURCE_MARKER + "\n" + row.text)
            }
            val required = tagged.sumOf { it.text.length }
            if(turnLimit<=24&&tagged.any{it.text.length>30_000})continue
            // Keep each recalled turn paired and never exceed the caller's context budget.
            if (required <= remaining && history.size + attributedSemantic.size + tagged.size <= turnLimit) {
                attributedSemantic += tagged
                remaining -= required
            }
        }
        val attributedGraph = mutableListOf<Message>()
        for (pair in graphPairs) {
            val missing = pair.filterNot { it.id in historyIds ||
                attributedSemantic.any { added -> added.id == it.id } ||
                attributedGraph.any { added -> added.id == it.id } }
            if (missing.isEmpty()) continue
            val tagged = missing.map { row ->
                row.copy(text = GRAPH_SOURCE_MARKER + "\n" + row.text)
            }
            val required = tagged.sumOf { it.text.length }
            if(turnLimit<=24&&tagged.any{it.text.length>30_000})continue
            if (required <= remaining && history.size + attributedSemantic.size + attributedGraph.size + tagged.size <= turnLimit) {
                attributedGraph += tagged
                remaining -= required
            }
        }
        // Recover directly asserted attributes from eligible complete source
        // pairs even when a vector/graph index has not caught up. Rank by user
        // evidence, never by a model's repetition; reuse the existing budget.
        val queryTerms=ContextPolicy.conceptTokens(question)
        val lexicalPairs=if(queryTerms.isEmpty())emptyList() else pairsBySource.values.asSequence()
            .mapNotNull{pair->
                val overlap=ContextPolicy.conceptTokens(pair.first.text).count{it in queryTerms}
                if(overlap==0)null else pair to overlap
            }.sortedWith(compareByDescending<Pair<Pair<Message,Message>,Int>>{it.second}
                .thenByDescending{it.first.first.at}.thenBy{it.first.first.id})
            .take(turnLimit).map{listOf(it.first.first,it.first.second)}.toList()
        val directPairs=(associatedPairs+lexicalPairs).distinctBy{it.first().id}
        val attributedDirect=mutableListOf<Message>()
        for(pair in directPairs){
            val missing=pair.filterNot{row->row.id in historyIds||attributedSemantic.any{it.id==row.id}||
                attributedGraph.any{it.id==row.id}||attributedDirect.any{it.id==row.id}}
            if(missing.isEmpty())continue
            val tagged=missing.map{row->row.copy(text=DIRECT_SOURCE_MARKER+"\n"+row.text)}
            val required=tagged.sumOf{it.text.length}
            if(turnLimit<=24&&tagged.any{it.text.length>30_000})continue
            if(required<=remaining&&history.size+attributedSemantic.size+attributedGraph.size+attributedDirect.size+tagged.size<=turnLimit){
                attributedDirect+=tagged
                remaining-=required
            }
        }
        val directTopics=ContextPolicy.semanticFactTopics(memoryNotes,attributedDirect,factStamps)
        val relatedTopics=(memoryTopics+directTopics).distinct()
        // Semantic/graph/source additions have priority over spare chronological history.
        val combinedRows=(history+attributedSemantic+attributedGraph+attributedDirect).distinctBy{it.id}.toMutableList()
        val included=combinedRows.mapTo(HashSet()){it.id}
        val spare=ContextPolicy.selectHistory(eligibleMessages,question,maxHistoryChars,maxHistoryTurns)
        for(row in spare.asReversed()){
            if(row.id !in included && row.text.length<=remaining && combinedRows.size<turnLimit){
                combinedRows.add(row);included.add(row.id);remaining-=row.text.length
            }
        }
        val chronological = semanticMessages.withIndex().associate { it.value.id to it.index }
        val combined=combinedRows.sortedBy{row->chronological.getValue(row.id)}
        RetrievedContext(
            history = combined,
            semanticMatches = semantic,
            selectedMemory = ContextPolicy.selectMemory(memoryNotes,question,semanticFactTopics=relatedTopics),
            graphMatches = graph,
            memoryTopics=relatedTopics
        )
    }

    data class DocumentRecall(
        val text: String,
        val totalChunks: Int,
        val selectedChunks: Int,
        val elapsedMs: Long
    )

    /** On-demand local E5 ranking for an explicitly attached document. Content is not persisted. */
    suspend fun retrieveDocument(
        question: String,
        documentText: String,
        documentName: String,
        maxChars: Int = 12_000
    ): DocumentRecall = withContext(Dispatchers.IO) {
        val started = System.nanoTime()
        val safeName = documentName.filterNot { Character.isISOControl(it) }.take(120).ifBlank { "Document" }
        val chunks = DocumentTextChunker.chunk(documentText)
        if (chunks.isEmpty()) return@withContext DocumentRecall("", 0, 0, 0)
        val budget = maxChars.coerceIn(1000, 20_000)
        if (question.length !in 3..400 || chunks.size == 1) {
            val selected = chunks.take(1)
            val text = selected.joinToString("\n\n") {
                "[Document source: " + safeName + " · " + it.location + "]\n" + it.text
            }.take(budget)
            return@withContext DocumentRecall(text, chunks.size, selected.size,
                (System.nanoTime() - started) / 1_000_000)
        }
        val query = VectorMath.normalized(embeddingRuntime.embed(question.take(400), EmbeddingPurpose.QUERY))
        val ranked = chunks.map { chunk ->
            val vector = VectorMath.normalized(embeddingRuntime.embed(chunk.text, EmbeddingPurpose.PASSAGE))
            chunk to VectorMath.cosineNormalized(query, vector)
        }.sortedByDescending { it.second }
        val relevant = ranked.filter { it.second >= MIN_DOCUMENT_SIMILARITY }
        val selected = (if (relevant.isEmpty()) ranked.take(1) else relevant.take(MAX_DOCUMENT_RECALL_CHUNKS))
            .sortedBy { it.first.index }.map { it.first }
        val builder = StringBuilder()
        var included = 0
        for (chunk in selected) {
            val section = "[Document source: " + safeName + " · " + chunk.location + " · local semantic match]\n"
            val addition = section + chunk.text + "\n\n"
            if (builder.length + addition.length > budget) continue
            builder.append(addition)
            included++
        }
        DocumentRecall(builder.toString().trim(), chunks.size, included,
            (System.nanoTime() - started) / 1_000_000)
    }

    private fun indexGraphTurn(user: Message, assistant: Message) {
        val store = graphStore ?: return
        val sourceHash = hash(user.id)
        val now = System.currentTimeMillis()
        val turnId = "turn:$sourceHash"
        store.upsertNode(GraphNode(
            id = turnId, kind = "turn", label = "Conversation",
            normalizedLabel = sourceHash, createdAtEpochMs = now
        ))
        extractConcepts(user.text + " " + assistant.text).forEach { concept ->
            // Graph labels are opaque hashes: the relational index must not become a
            // plaintext side channel beside the encrypted canonical conversation archive.
            val conceptHash = hash(concept)
            val conceptId = "concept:$conceptHash"
            store.upsertNode(GraphNode(
                id = conceptId, kind = "concept", label = conceptHash,
                normalizedLabel = conceptHash, createdAtEpochMs = now
            ))
            store.upsertEdge(GraphEdge(
                id = "edge:" + hash("$conceptId:$turnId"),
                sourceNodeId = conceptId, targetNodeId = turnId,
                relation = "mentioned_in", weight = 0.72f,
                sourceRef = sourceHash, createdAtEpochMs = now
            ))
        }
    }

    private fun recallPairs(messages: List<Message>): List<Pair<Message, Message>> =
        NativeEpisodicMemory.completeRecallPairs(messages).filter { (user, assistant) ->
            !NativeSemanticRetrieval.isPrivate(user.text) && !NativeSemanticRetrieval.isPrivate(assistant.text)
        }

    private fun retrieveGraphPairs(question: String, pairsBySource: Map<String, Pair<Message, Message>>): List<List<Message>> {
        val store = graphStore ?: return emptyList()
        val traversal = KnowledgeGraphTraversal(store)
        val matches = linkedMapOf<String, MutableSet<String>>()
        for (concept in extractConcepts(question).take(MAX_GRAPH_QUERY_CONCEPTS)) {
            val seed = store.findNodeByNormalizedLabel("concept", hash(concept)) ?: continue
            val neighbors = traversal.traverse(GraphTraversalRequest(
                seedNodeId = seed.id, maxDepth = 1, maxResults = MAX_GRAPH_RESULTS,
                allowedRelations = setOf("mentioned_in")
            ))
            for (neighbor in neighbors) {
                if (neighbor.node.kind != "turn") continue
                val source = neighbor.node.normalizedLabel
                if (neighbor.edge.sourceRef != source || source !in pairsBySource) continue
                matches.getOrPut(source) { linkedSetOf() }.add(concept)
            }
        }
        // More independently matching concepts beat a single incidental term.
        // Recency breaks ties; original IDs make equal timestamps deterministic.
        return matches.entries.sortedWith(
            compareByDescending<Map.Entry<String, MutableSet<String>>> { it.value.size }
                .thenByDescending { pairsBySource.getValue(it.key).first.at }
                .thenBy { it.key }
        ).take(MAX_GRAPH_RESULTS).map { (source, _) ->
            val (user, assistant) = pairsBySource.getValue(source)
            listOf(user, assistant)
        }
    }

    private fun extractConcepts(text: String): List<String> =
        CONCEPT_PATTERN.findAll(text).map { it.value.lowercase(java.util.Locale.ROOT) }
            .filterNot { it in GRAPH_STOP_WORDS }
            .distinct().take(MAX_GRAPH_CONCEPTS).toList()

    override fun close() {
        runCatching { embeddingRuntime.close() }
    }

    private fun hash(value: String): String =
        MessageDigest.getInstance("SHA-256")
            .digest(value.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }

    companion object {
        private const val MIN_SEMANTIC_SIMILARITY = 0.62f
        private const val SEMANTIC_SOURCE_MARKER = "[Memori semantik setempat · arkib perbualan · bukan fakta runtime semasa]"
        private const val GRAPH_SOURCE_MARKER = "[Konteks graf pengetahuan setempat · konsep berkaitan · arkib perbualan]"
        private const val DIRECT_SOURCE_MARKER = "[Konteks sumber pengguna setempat · arkib perbualan · bukan fakta runtime semasa]"
        private const val MAX_GRAPH_CONCEPTS = 8
        private const val MAX_GRAPH_QUERY_CONCEPTS = 6
        private const val MAX_GRAPH_RESULTS = 24
        private const val MAX_DOCUMENT_RECALL_CHUNKS = 6
        private const val MIN_DOCUMENT_SIMILARITY = 0.28f
        private val CONCEPT_PATTERN = Regex("""[\p{L}]{5,}""")
        private val GRAPH_STOP_WORDS = setOf(
            "adalah", "antara", "apabila", "bahawa", "belum", "boleh", "dalam",
            "dengan", "untuk", "kerana", "kepada", "daripada", "sebagai", "sudah",
            "tidak", "yang", "this", "that", "there", "their", "about", "would",
            "could", "should", "these", "those", "where", "which", "while", "after",
            "before", "from", "have", "been", "were", "will", "your", "with"
        )
    }
}


internal data class DocumentTextChunk(
    val index: Int,
    val location: String,
    val text: String
)

/** Bounded structural chunking; preserves PDF page markers and Markdown headings. */
internal object DocumentTextChunker {
    private const val CHUNK_CHARS = 1_200
    private const val OVERLAP_CHARS = 160
    private const val MAX_CHUNKS = 80

    fun chunk(input: String): List<DocumentTextChunk> {
        val source = input.replace("\u0000", "").trim()
        if (source.isBlank()) return emptyList()
        val sections = mutableListOf<Pair<String, String>>()
        var location = "Section 1"
        val body = StringBuilder()
        fun flush() {
            val value = body.toString().trim()
            if (value.isNotBlank()) sections += location to value
            body.setLength(0)
        }
        for (line in source.lines()) {
            val page = Regex("^Halaman\\s+(\\d+)\\s*:", RegexOption.IGNORE_CASE).find(line.trim())
            val heading = Regex("^#{1,3}\\s+(.+)$").find(line.trim())
            if (page != null || heading != null) {
                flush()
                location = if (page != null) "Page " + page.groupValues[1]
                    else heading?.groupValues?.get(1)?.trim()?.take(100) ?: location
            }
            body.append(line).append('\n')
        }
        flush()
        val chunks = mutableListOf<DocumentTextChunk>()
        for ((section, text) in sections) {
            var start = 0
            while (start < text.length && chunks.size < MAX_CHUNKS) {
                val end = minOf(text.length, start + CHUNK_CHARS)
                val value = text.substring(start, end).trim()
                if (value.isNotBlank()) chunks += DocumentTextChunk(chunks.size, section, value)
                if (end >= text.length) break
                start = (end - OVERLAP_CHARS).coerceAtLeast(start + 1)
            }
            if (chunks.size >= MAX_CHUNKS) break
        }
        return chunks
    }
}
