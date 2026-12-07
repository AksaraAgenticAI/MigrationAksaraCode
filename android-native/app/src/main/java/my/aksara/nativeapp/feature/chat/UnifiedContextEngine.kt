package my.aksara.nativeapp.feature.chat

import java.io.Closeable
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import my.aksara.nativeapp.core.embedding.TextEmbeddingRuntime
import my.aksara.nativeapp.core.embedding.EmbeddingPurpose
import my.aksara.nativeapp.core.storage.Message
import my.aksara.nativeapp.core.storage.VectorIndex
import my.aksara.nativeapp.core.storage.VectorMath
import my.aksara.engine.knowledgegraph.GraphEdge
import my.aksara.engine.knowledgegraph.GraphNode
import my.aksara.engine.knowledgegraph.GraphTraversalRequest
import my.aksara.engine.knowledgegraph.KnowledgeGraphStore
import my.aksara.engine.knowledgegraph.KnowledgeGraphTraversal
import java.security.MessageDigest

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
        val graphMatches: List<Message> = emptyList()
    )

    init {
        require(modelVersion.matches(Regex("[A-Za-z0-9._:-]{1,100}")))
    }

    /** Rebuild derived vectors from eligible user/assistant turns; never persist message text. */
    suspend fun rebuildIndex(messages: List<Message>, memoryEnabled: Boolean): Int =
        withContext(Dispatchers.IO) {
            if (!memoryEnabled) {
                vectorIndex.clear()
                graphStore?.clear()
                return@withContext 0
            }
            vectorIndex.clear()
            graphStore?.clear()
            vectorIndex.retainModelVersion(modelVersion)
            var indexed = 0
            var previousUser: Message? = null
            // Rebuild only the most recent 60 complete turns; older records remain in the
            // encrypted canonical archive and are never bulk-embedded on first use.
            val localSafe = NativeEpisodicMemory.cloudHistory(messages)
                .takeLast(MAX_REBUILD_MESSAGES)
            for (row in localSafe) {
                if (row.role == "user") {
                    previousUser = row
                    continue
                }
                if (row.role != "assistant") continue
                val user = previousUser ?: continue
                previousUser = null
                if (row.incomplete || row.text.isBlank()) continue
                if (user.incomplete || user.text.isBlank() ||
                    NativeSemanticRetrieval.isPrivate(user.text) ||
                    NativeSemanticRetrieval.isPrivate(row.text) ||
                    NativeEpisodicMemory.request(user.text) != null) continue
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

    suspend fun retrieve(
        messages: List<Message>,
        question: String,
        memoryNotes: String,
        memoryEnabled: Boolean,
        maxHistoryChars: Int = 28_000,
        maxHistoryTurns: Int = 24
    ): RetrievedContext = withContext(Dispatchers.IO) {
        val eligibleMessages = NativeEpisodicMemory.cloudHistory(messages)
            .filter { !it.incomplete && it.text.isNotBlank() && it.role in setOf("user", "assistant") }
        val history = ContextPolicy.selectHistory(eligibleMessages, question, maxHistoryChars, maxHistoryTurns, fillSpare=false)
        // Memory OFF and privacy-filtered requests must never receive saved notes,
        // even when this engine is called directly rather than through ChatViewModel.
        val selectedMemory = if (memoryEnabled && !NativeSemanticRetrieval.isPrivate(question)) {
            ContextPolicy.selectMemory(memoryNotes, question)
        } else {
            ""
        }
        if (!memoryEnabled || question.length !in 4..400 ||
            NativeSemanticRetrieval.isPrivate(question)) {
            return@withContext RetrievedContext(ContextPolicy.selectHistory(eligibleMessages,question,maxHistoryChars,maxHistoryTurns), emptyList(), selectedMemory, emptyList())
        }
        val queryVector = embeddingRuntime.embed(question.take(400), EmbeddingPurpose.QUERY)
        val matches = vectorIndex.search(queryVector, modelVersion, 8)
            .filter { it.similarity >= MIN_SEMANTIC_SIMILARITY }
        val positions = eligibleMessages.withIndex().asSequence()
            .filter { it.value.role == "user" && !it.value.incomplete }
            .associate { hash(it.value.id) to it.index }
        val semanticPairs = matches.mapNotNull { match ->
            val index = positions[match.sourceIdHash] ?: return@mapNotNull null
            val user = eligibleMessages[index]
            val assistant = eligibleMessages.getOrNull(index + 1)?.takeIf {
                it.role == "assistant" && !it.incomplete && it.text.isNotBlank()
            }
            if(assistant==null)return@mapNotNull null
            val pair = listOf(user, assistant)
            pair.takeIf { it.none { row -> NativeSemanticRetrieval.isPrivate(row.text) } }
        }
        val semantic = semanticPairs.flatten().distinctBy { it.id }
        val graphPairs = retrieveGraphPairs(question, eligibleMessages)
        val graph = graphPairs.flatten().distinctBy { it.id }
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
        // Semantic/graph additions have priority over spare chronological history.
        val combinedRows=(history+attributedSemantic+attributedGraph).distinctBy{it.id}.toMutableList()
        val included=combinedRows.mapTo(HashSet()){it.id}
        val spare=ContextPolicy.selectHistory(eligibleMessages,question,maxHistoryChars,maxHistoryTurns)
        for(row in spare.asReversed()){
            if(row.id !in included && row.text.length<=remaining && combinedRows.size<turnLimit){
                combinedRows.add(row);included.add(row.id);remaining-=row.text.length
            }
        }
        val combined=combinedRows.sortedBy{row->eligibleMessages.indexOfFirst{it.id==row.id}}
        RetrievedContext(
            history = combined,
            semanticMatches = semantic,
            selectedMemory = selectedMemory,
            graphMatches = graph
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
        if (question.length !in 4..400 || chunks.size == 1) {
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

    private fun retrieveGraphPairs(question: String, messages: List<Message>): List<List<Message>> {
        val store = graphStore ?: return emptyList()
        val traversal = KnowledgeGraphTraversal(store)
        val positions = messages.withIndex().asSequence()
            .filter { it.value.role == "user" && !it.value.incomplete }
            .associate { hash(it.value.id) to it.index }
        val found = linkedMapOf<String, List<Message>>()
        for (concept in extractConcepts(question).take(MAX_GRAPH_QUERY_CONCEPTS)) {
            val seed = store.findNodeByNormalizedLabel("concept", hash(concept)) ?: continue
            val neighbors = traversal.traverse(GraphTraversalRequest(
                seedNodeId = seed.id, maxDepth = 1, maxResults = MAX_GRAPH_RESULTS,
                allowedRelations = setOf("mentioned_in")
            ))
            for (neighbor in neighbors) {
                if (neighbor.node.kind != "turn") continue
                val index = positions[neighbor.node.normalizedLabel] ?: continue
                val user = messages[index]
                val assistant = messages.getOrNull(index + 1)?.takeIf {
                    it.role == "assistant" && !it.incomplete && it.text.isNotBlank()
                }
                if(assistant==null)continue
                val pair = listOf(user, assistant)
                if (pair.none { NativeSemanticRetrieval.isPrivate(it.text) }) {
                    found.putIfAbsent(user.id, pair)
                }
            }
        }
        return found.values.toList()
    }

    private fun extractConcepts(text: String): List<String> =
        CONCEPT_PATTERN.findAll(text).map { it.value }
            .filter { it.firstOrNull()?.isLowerCase() == true }
            .map { it.lowercase() }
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
        private const val MAX_REBUILD_MESSAGES = 120
        private const val MIN_SEMANTIC_SIMILARITY = 0.62f
        private const val SEMANTIC_SOURCE_MARKER = "[Memori semantik setempat · arkib perbualan · bukan fakta runtime semasa]"
        private const val GRAPH_SOURCE_MARKER = "[Konteks graf pengetahuan setempat · konsep berkaitan · arkib perbualan]"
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
