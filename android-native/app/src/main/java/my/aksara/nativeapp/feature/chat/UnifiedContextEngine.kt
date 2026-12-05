package my.aksara.nativeapp.feature.chat

import java.io.Closeable
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import my.aksara.nativeapp.core.embedding.OnnxTextEmbeddingRuntime
import my.aksara.nativeapp.core.embedding.EmbeddingPurpose
import my.aksara.nativeapp.core.storage.Message
import my.aksara.nativeapp.core.storage.VectorIndexStore
import java.security.MessageDigest

/**
 * Coordinates bounded conversational context with the rebuildable local semantic index.
 * The encrypted SessionStore archive remains the sole source of truth.
 */
internal class UnifiedContextEngine(
    private val vectorIndex: VectorIndexStore,
    private val embeddingRuntime: OnnxTextEmbeddingRuntime,
    private val modelVersion: String
) : Closeable {
    data class RetrievedContext(
        val history: List<Message>,
        val semanticMatches: List<Message>,
        val selectedMemory: String
    )

    init {
        require(modelVersion.matches(Regex("[A-Za-z0-9._:-]{1,100}")))
    }

    /** Rebuild derived vectors from eligible user/assistant turns; never persist message text. */
    suspend fun rebuildIndex(messages: List<Message>, memoryEnabled: Boolean): Int =
        withContext(Dispatchers.IO) {
            if (!memoryEnabled) {
                vectorIndex.clear()
                return@withContext 0
            }
            vectorIndex.clear()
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
                if (row.role != "assistant" || row.incomplete || row.text.isBlank()) continue
                val user = previousUser ?: continue
                previousUser = null
                if (user.incomplete || user.text.isBlank() ||
                    NativeSemanticRetrieval.isPrivate(user.text) ||
                    NativeSemanticRetrieval.isPrivate(row.text) ||
                    NativeEpisodicMemory.request(user.text) != null) continue
                val source = (user.text.take(1800) + "\n" + row.text.take(1800)).take(3600)
                val vector = embeddingRuntime.embed(source, EmbeddingPurpose.PASSAGE)
                vectorIndex.upsert(user.id, modelVersion, vector)
                indexed++
            }
            indexed
        }

    /** Index one newly completed, eligible turn without rebuilding the entire archive. */
    suspend fun indexCompletedTurn(user: Message, assistant: Message, memoryEnabled: Boolean): Boolean =
        withContext(Dispatchers.IO) {
            if (!memoryEnabled) {
                vectorIndex.clear()
                return@withContext false
            }
            if (user.role != "user" || assistant.role != "assistant" || assistant.incomplete ||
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
            true
        }

    suspend fun retrieve(
        messages: List<Message>,
        question: String,
        memoryNotes: String,
        memoryEnabled: Boolean,
        maxHistoryChars: Int = 28_000
    ): RetrievedContext = withContext(Dispatchers.IO) {
        val eligibleMessages = NativeEpisodicMemory.cloudHistory(messages)
            .filter { !it.incomplete && it.role in setOf("user", "assistant") }
        val history = ContextPolicy.selectHistory(eligibleMessages, question, maxHistoryChars)
        if (!memoryEnabled || question.length !in 4..400 ||
            NativeSemanticRetrieval.isPrivate(question)) {
            return@withContext RetrievedContext(history, emptyList(),
                ContextPolicy.selectMemory(memoryNotes, question))
        }
        val queryVector = embeddingRuntime.embed(question.take(400), EmbeddingPurpose.QUERY)
        val matches = vectorIndex.search(queryVector, modelVersion, 8)
        val positions = eligibleMessages.withIndex().asSequence()
            .filter { it.value.role == "user" && !it.value.incomplete }
            .associate { hash(it.value.id) to it.index }
        val semantic = matches.flatMap { match ->
            val index = positions[match.sourceIdHash] ?: return@flatMap emptyList()
            val user = eligibleMessages[index]
            val assistant = eligibleMessages.getOrNull(index + 1)?.takeIf {
                it.role == "assistant" && !it.incomplete && it.text.isNotBlank()
            }
            listOfNotNull(user, assistant)
        }.filterNot { NativeSemanticRetrieval.isPrivate(it.text) }
            .distinctBy { it.id }
        val combined = (history + semantic).distinctBy { it.id }
            .sortedBy { row -> eligibleMessages.indexOfFirst { it.id == row.id } }
        RetrievedContext(
            history = combined,
            semanticMatches = semantic,
            selectedMemory = ContextPolicy.selectMemory(memoryNotes, question)
        )
    }

    override fun close() {
        runCatching { embeddingRuntime.close() }
    }

    private fun hash(value: String): String =
        MessageDigest.getInstance("SHA-256")
            .digest(value.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }

    companion object {
        private const val MAX_REBUILD_MESSAGES = 120
    }
}
