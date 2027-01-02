package my.aksara.nativeapp.feature.chat

import android.os.SystemClock
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import my.aksara.nativeapp.core.network.*
import my.aksara.nativeapp.core.storage.Message

/** Chooses which earlier turns, memories and document passages go with a question. Local ranking only improves the choice. */
internal class ChatContextRecall(private val host: ChatTurnHost) {
    /** The history and topics for one provider request. [engine] and [corpus] are set when the local index did the ranking. */
    class Selection(
        val history: List<Message>,
        val factTopics: List<String> = emptyList(),
        val skillTopics: List<String> = emptyList(),
        val engine: UnifiedContextEngine? = null,
        val corpus: List<Message> = emptyList(),
        /** See [UnifiedContextEngine.RetrievedContext.answerNotes]. */
        val answerNotes: List<String>? = null,
    )

    private val state get() = host.state
    private val savedContext get() = host.savedContext

    /** [completed] is the answer when ranking is unavailable: an unsupported device or a cold index must not break chat. */
    suspend fun select(turn: ChatTurn, completed: List<Message>, limits: PersonalContextBudget.Limits?, startedAtMs: Long): Selection {
        val plain = Selection(completed)
        // The persisted current turn already contains a user row plus its unfinished
        // assistant placeholder. Do not count those as the memory corpus.
        val corpus=state.value.archive.filterNot { it.id == turn.user.id || it.id == turn.assistant.id }
        val notes=savedContext.memoryNotes
        if (!ContextPolicy.canRankHistory(turn.question, corpus.size, notes) || !host.memoryAvailable ||
            !NativeResourceGovernor.allowEmbeddingWork(host.app)) {
            state.update { it.copy(lastRetrievalStatus=if(corpus.isEmpty()&&notes.isBlank())"empty" else "not_admitted") }
            return plain
        }
        val recallStarted=SystemClock.elapsedRealtime()
        val budget=remaining(startedAtMs)
        return try {
            state.update { it.copy(responsePhase = "recall") }
            val engine = host.derivedContext.readyEngine()
            val retrieval = engine?.let {
                host.derivedContext.retrieveReady(it, ConversationTurns.answeredPairs(turn.previous), corpus, turn.question,
                    limits?.chars ?: NativeMemoryIntegrity.MEMORY_BUDGET, limits?.turns ?: 24,
                    savedContext.learning.factStamps, notes, state.value.sessionStarts, budgetMs = remaining(startedAtMs))
            }
            val elapsed=SystemClock.elapsedRealtime()-recallStarted
            state.update { it.copy(lastRetrievalMs=elapsed,lastRetrievalStatus=when{
                engine==null->"not_ready"
                retrieval==null&&elapsed>=budget->"timed_out"
                retrieval==null->"unavailable"
                !retrieval.rankingPerformed->"empty"
                else->"ranked"
            }) }
            if (retrieval == null) return plain
            state.update { it.copy(lastSemanticMatches = retrieval.semanticMatches.size, lastGraphMatches = retrieval.graphMatches.size) }
            Selection(ConversationTurns.withoutOpenQuestions(retrieval.history),
                (retrieval.memoryTopics + ContextPolicy.semanticFactTopics(notes, retrieval.semanticMatches, savedContext.learning.factStamps)).distinct(),
                retrieval.skillTopics, engine, corpus, retrieval.answerNotes)
        } catch (e: CancellationException) { throw e }
        catch (_: Exception) { host.derivedContext.resetEngine(); plain }
        catch (_: LinkageError) { host.derivedContext.resetEngine(); plain }
    }

    /**
     * Skill topics for the question: from the local index when it answered, otherwise from the optional cloud ranking,
     * which shares the same time budget and needs the owner's context sharing.
     */
    suspend fun skillTopics(turn: ChatTurn, selection: Selection, api: ChatApi, mayAskCloud: Boolean, startedAtMs: Long): List<String> {
        if (!savedContext.learning.semanticEnabled) return emptyList()
        if (selection.engine != null) return selection.skillTopics
        if (!mayAskCloud || turn.attachment != null || turn.question.length !in 4..1000 || !savedContext.memoryEnabled ||
            !AdaptiveContextSharing.allowed(host.app) || !NativeResourceGovernor.allowExtraWork(host.app)) return emptyList()
        val budget = remaining(startedAtMs).coerceAtMost(1200L)
        if (budget <= 0) return emptyList()
        return try { withTimeoutOrNull(budget) { NativeSemanticRetrieval.rank(api, turn.question, savedContext.learning) } ?: emptyList() }
        catch (e: CancellationException) { throw e } catch (_: Exception) { emptyList() }
    }

    /**
     * The attached documents as the request carries them: whole when they fit, otherwise the parts that matter for the
     * question. A table is calculated from all of its rows and keeps its first ones; see [DocumentTable].
     */
    suspend fun documentText(turn: ChatTurn): String {
        val whole = turn.attachment?.documentText.orEmpty()
        val name = turn.attachment?.documentName.orEmpty()
        if (whole.isEmpty()) return whole
        return withContext(Dispatchers.Default) {
            AttachedDocuments.forRequest(whole, name, DocumentTextChunker.WHOLE_CHARS) { text, title, room -> excerpt(turn, text, title, room) }
        }
    }

    private suspend fun excerpt(turn: ChatTurn, whole: String, name: String, maxChars: Int): String {
        suspend fun byWords() = withContext(Dispatchers.Default) { DocumentTextChunker.lexical(turn.question, whole, name, maxChars).text }
        if (!NativeResourceGovernor.allowEmbeddingWork(host.app)) return byWords()
        return try {
            if(turn.isCurrent) state.update { it.copy(responsePhase="recall") }
            val started=SystemClock.elapsedRealtime()
            val recall = host.derivedContext.retrieveDocument(turn.question, whole, name, maxChars) ?: return byWords()
            state.update { it.copy(lastDocumentRetrievalMs = SystemClock.elapsedRealtime()-started, lastDocumentChunks = recall.totalChunks, lastDocumentSelectedChunks = recall.selectedChunks) }
            recall.text.ifBlank { byWords() }
        } catch (e: CancellationException) { throw e }
        catch (_: Exception) { byWords() }
        catch (_: LinkageError) { byWords() }
    }

    private fun remaining(startedAtMs: Long) = (BUDGET_MS - (SystemClock.elapsedRealtime() - startedAtMs)).coerceAtLeast(0L)
    private companion object { const val BUDGET_MS = 1500L }
}

/** Looks up older sessions at most once per turn, before any provider or on-device session exists. */
internal class ChatArchiveRecall(private val host: ChatTurnHost, private val turn: ChatTurn) {
    private var found: List<NativeEpisodicMemory.Hit>? = null
    val available = host.memoryAvailable && host.storageReadable

    suspend fun hits(request: NativeEpisodicMemory.Request): List<NativeEpisodicMemory.Hit> {
        if (!available || request.topic.isBlank()) return emptyList()
        found?.let { return it }
        host.state.update { it.copy(responsePhase = "recall") }
        val snapshot = host.state.value
        return host.derivedContext.recallArchive(snapshot.archive, snapshot.sessionStarts,
            (turn.previous.map { it.id } + turn.user.id + turn.assistant.id).toSet(), request, host.savedContext.learning.factStamps,
            onValidation = { active ->
                if (turn.isCurrent) host.state.update { it.copy(responsePhase = if (active) "recall_validate" else "recall") }
            }).also { found = it }
    }
}
