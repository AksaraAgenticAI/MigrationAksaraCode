package my.aksara.nativeapp.feature.chat

import android.app.Application
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import my.aksara.nativeapp.core.network.*
import my.aksara.nativeapp.core.storage.*

/** One accepted question and everything about it that no longer changes while it is being answered. */
internal class ChatTurn(
    val requestId: String,
    val mode: String,
    val question: String,
    val publicOnly: Boolean,
    val publicQuestion: String,
    val localOnly: Boolean,
    val webSearch: Boolean,
    val input: TurnInput,
    /** The attachment this turn works with: sent now, or an earlier one it refers to. */
    val attachment: ActiveAttachment?,
    val previous: List<Message>,
    val user: Message,
    val assistant: Message,
    val acceptedAtMs: Long,
    private val current: () -> Boolean,
) {
    val isCurrent: Boolean get() = current()
    /** Eligible for native tools and typed actions: not isolated and no file involved. */
    val nativeEligible = !publicOnly && attachment == null
    /** The model proposed a memory change and the owner has been told what came of it. */
    val memoryReceipts = mutableListOf<String>()
    /** The question as it may leave the device on an isolated turn. */
    val sentQuestion = if (publicOnly) publicQuestion else question
}

/** What the stages of a turn share. It holds the owners of chat state and storage; it makes no decision itself. */
internal class ChatTurnHost(
    val app: Application,
    val api: ChatApi,
    val bridge: AksaraNativeSystemBridge,
    val state: MutableStateFlow<ChatState>,
    private val readContext: () -> SavedConversationContext,
    private val writeContext: (SavedConversationContext) -> Unit,
    private val contextReadableNow: () -> Boolean,
    private val storageReadableNow: () -> Boolean,
    val persistContext: suspend () -> Unit,
    val persistArchive: suspend () -> Unit,
    val commitOwnerMemory: suspend (SavedConversationContext, SavedConversationContext) -> Unit,
    val derivedContext: ChatDerivedContextCoordinator,
    val maintenance: ChatContextMaintenance,
    val decide: suspend (McpChatTools.Approval) -> ApprovalChoice,
    val checkpointConnectorWrite: suspend (requestId: String, answerId: String, receipt: String) -> Boolean,
    val productKnowledge: suspend (String, List<Message>) -> Pair<AksaraBrain, List<String>>,
) {
    /** Yes or no to this one request; only a local agent's request can be remembered, see [decide]. */
    suspend fun approve(approval: McpChatTools.Approval): Boolean = decide(approval).allowed

    var savedContext: SavedConversationContext
        get() = readContext()
        set(value) = writeContext(value)
    val contextReadable get() = contextReadableNow()
    val storageReadable get() = storageReadableNow()
    val memoryAvailable get() = savedContext.memoryEnabled && contextReadable

    /** Notes which saved notes go with this question. Only while memory is on; an answer without it says nothing about it. */
    fun noteMemoryUsed(turn: ChatTurn, delivered: String) {
        if (!memoryAvailable || !turn.isCurrent) return
        val refs = MemoryBook.used(savedContext.memoryNotes, delivered, savedContext.learning.factStamps)
        state.update { value -> value.copy(messages = value.messages.map { if (it.id == turn.assistant.id) it.copy(memoryUsed = refs) else it }) }
    }

    /** Writes a memory change this message led to; asks the owner first unless the message itself shows it. */
    suspend fun changeMemory(user: Message, isCurrent: () -> Boolean, seen: String, learned: String, question: String,
        revision: String = AksaraMemoryProfile.revisionKind(question)): OwnerMemoryChange.Outcome =
        OwnerMemoryChange({ savedContext }, { rows -> isCurrent() && confirmMemory(rows) && isCurrent() }, commitOwnerMemory)
            .apply(seen, learned, question, user.at, user.id, revision)
            .also { if (it is OwnerMemoryChange.Outcome.Saved) derivedContext.ownerMemoryChanged(it.before, it.after) }

    suspend fun confirmMemory(rows: List<MemoryRowChange>): Boolean = approve(McpChatTools.Approval(java.util.UUID.randomUUID().toString(), "", "", "",
        MemoryChange.question(rows) { english, malay -> my.aksara.nativeapp.core.design.backgroundUiLabel(app, english, malay) }, memory = true))

    /** Reports one tool's progress, unless a newer request has taken over the screen. */
    fun toolProgress(turn: ChatTurn, phase: String? = null): (String, String) -> Unit = { tool, status ->
        if (turn.isCurrent) state.update { it.copy(responsePhase = phase ?: it.responsePhase, executionTools = it.executionTools + (tool to status)) }
    }
}

/** The visible text of a running answer: batched screen updates, recoverable checkpoints and when inference began. */
internal class ChatTurnStream(val text: ChatStreamCoordinator, private val scope: CoroutineScope) {
    var renderer: Job? = null
        private set
    var checkpoint: Job? = null
        private set
    var startedAtMs = android.os.SystemClock.elapsedRealtime()
        private set
    val elapsedMs get() = android.os.SystemClock.elapsedRealtime() - startedAtMs

    fun begin() {
        startRendering()
        markInferenceStarted()
        startCheckpoints()
    }
    fun startRendering() { renderer = text.startRenderer(scope) }
    fun startCheckpoints() { checkpoint = text.startCheckpoint(scope) }
    fun markInferenceStarted() { startedAtMs = android.os.SystemClock.elapsedRealtime() }

    /** Stops both jobs so another route can start the same answer from the beginning. */
    suspend fun reset() {
        renderer?.cancelAndJoin(); renderer = null
        checkpoint?.cancelAndJoin(); checkpoint = null
    }
}
