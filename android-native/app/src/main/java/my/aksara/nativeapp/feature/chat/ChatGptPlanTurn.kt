package my.aksara.nativeapp.feature.chat

import android.os.SystemClock
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.update
import my.aksara.nativeapp.core.design.appText
import my.aksara.nativeapp.core.network.*
import my.aksara.nativeapp.core.storage.Message
import org.json.JSONArray
import org.json.JSONObject

/** The model chosen for the ChatGPT (Codex) route and what the account catalogue says it can do. */
internal class ChatGptPlanModel(val id: String, val capabilities: Map<String, Boolean>, val listed: Boolean, val inputs: Set<String>?) {
    fun supports(feature: String) = ChatGptPlanRouting.capability(id, feature, capabilities, listed)

    companion object {
        /** Read once per turn, so a selection changed mid-answer never mixes two models. */
        fun selected(): ChatGptPlanModel {
            val id = ChatGptTrialOwner.chosen
            val row = ChatGptTrialOwner.session?.models?.firstOrNull { it.slug == id }
            return ChatGptPlanModel(id, row?.capabilities.orEmpty(), row != null, row?.inputModalities)
        }
    }
}

/** One turn on the ChatGPT (Codex) route. The Adaptive transport owns every fallback; this only says when one is allowed. */
internal class ChatGptPlanTurn(private val host: ChatTurnHost) {
    /** What the route may carry for one question. */
    class Admission(val web: Boolean, val native: NativeRuntimePlanner.Plan?, val attachments: JSONArray?, val archive: String) {
        val plain get() = !web && native == null && attachments == null && archive.isBlank()
    }

    sealed interface Outcome {
        /** The turn is over on this route. [memoryProposal] is an inline owner-memory proposal the same reply carried. */
        class Finished(val memoryProposal: String? = null) : Outcome
        /** Nothing was shown yet and the owner allows another provider to answer. */
        data object FallBack : Outcome
    }

    private val state get() = host.state
    private val savedContext get() = host.savedContext

    suspend fun answer(turn: ChatTurn, stream: ChatTurnStream, plan: ChatGptPlanModel, admission: Admission, wantsMemoryProposal: Boolean): Outcome {
        val context = selectContext(turn, admission)
        val inline = if (wantsMemoryProposal && !turn.localOnly && host.memoryAvailable && AdaptiveContextSharing.allowed(host.app) &&
            admission.plain && InlineMemoryFrame.eligible(JSONObject().put("question", turn.question))) InlineMemoryFrame() else null
        val input = ChatGptPlanRouting.input(turn.question,
            ContextPolicy.withoutSupersededPairs(turn.previous, savedContext.learning.factStamps),
            context.notes, host.memoryAvailable, turn.mode,
            web = admission.web, attachments = admission.attachments, model = plan.id, native = admission.native != null,
            capabilityFacts = ChatGptPlanRouting.capabilityFacts(plan.id, plan.capabilities),
            brain = host.productKnowledge(turn.question, turn.previous).let { (brain, ids) -> brain.identityAfterProduct(ids) },
            preferredHistoryIds = context.history?.map { it.id }?.toSet().orEmpty(), archiveContext = admission.archive,
            selectedHistory = context.history, inlineMemoryNonce = inline?.nonce, advertised = plan.capabilities, listed = plan.listed)
        val effort = ChatGptPlanRouting.effort(plan.id, turn.mode, turn.question, plan.capabilities)
        // No fallback for attachments, tool actions, a partially streamed answer or unconsented private context.
        val mayFallBack = admission.archive.isBlank() && admission.attachments == null && admission.native == null &&
            (turn.previous.isEmpty() && context.notes.isBlank() || AdaptiveContextSharing.allowed(host.app))
        if (ChatGptTrialOwner.blocked.isNotBlank() && mayFallBack) return Outcome.FallBack

        if (!admission.web && admission.native == null && admission.archive.isBlank()) host.noteMemoryUsed(turn, ChatGptPlanRouting.selectedNotes(context.notes))
        stream.begin()
        state.update { it.copy(responsePhase = "connecting", nativeTrace = NativeRequestTrace.forChatGptPlan(
            input, turn.requestId, turn.mode, plan.id, effort, admission.web, admission.attachments != null)) }
        val emitted = AtomicBoolean(false)
        var proposal: String? = null
        val result = try {
            pumpDeltas(
                deliver = { delta ->
                    if (turn.isCurrent) {
                        if (state.value.responsePhase != "streaming") state.update { it.copy(responsePhase = "streaming", lastFirstTokenMs = stream.elapsedMs) }
                        stream.text.append(delta)
                    }
                },
                salvage = { delta -> if (turn.isCurrent) stream.text.append(delta) },
            ) { emit ->
                // The native bridge may perform its own I/O; it must not run inside the inference lock.
                if (admission.native != null) ChatGptTrialOwner.respondPublicNative(input, admission.native.requests.single(),
                    host.bridge, host.toolProgress(turn, phase = "native_tool")).second
                else NativeInferenceScheduler.runNetwork {
                    val (model, reply) = ChatGptTrialOwner.respondTurnObserved(input,
                        tools = if (admission.web) JSONArray().put(JSONObject().put("type", "web_search")) else null,
                        effort = effort,
                        onDelta = { delta ->
                            if (delta.isNotEmpty()) {
                                emitted.set(true)
                                val visible = inline?.delta(delta) ?: delta
                                if (!admission.web && visible.isNotEmpty()) emit(visible)
                            }
                        },
                        onActivity = { key, status -> if (admission.web) reportActivity(turn, key, status) })
                    check(reply.calls.isEmpty()) { "Unexpected unfinished tool exchange" }
                    val verified = admission.web && reply.webCompleted && reply.sources.isNotEmpty()
                    val unavailable = admission.web && !verified
                    val framed = inline?.finish(reply.text)
                    if (reply.localTools.isEmpty() && reply.sources.isEmpty()) proposal = framed?.proposal
                    ChatEvent.Done(if (unavailable) appText("The web search was not confirmed. No source was made up.","Carian web tidak disahkan. Tiada sumber akan direka.") else framed?.reply ?: reply.text,
                        "chatgpt_plan", if (verified) reply.sources else emptyList(), model = model,
                        researchStatus = if (unavailable) "native_unavailable" else if (verified) "web_search" else "",
                        toolsUsed = reply.localTools + if (verified) listOf("openai_web_search") else emptyList(),
                        evidenceLevel = if (verified) "search_excerpt" else "no_external_evidence",
                        nativeAudit = mapOf("Access mode" to "ChatGPT (Codex)", "Reasoning request" to (effort ?: "model default")) +
                            reply.usage.entries.associate { (key, value) -> "Usage $key" to value.toString() },
                        usage = reply.providerUsage())
                }
            }
        } catch (e: CancellationException) { throw e }
        catch (e: ChatGptPlanFailure) {
            val temporary = e.pause.isNotBlank() || e.http in 500..599 || e.code == "subscription_sharing_usage_unavailable"
            if (!mayFallBack || emitted.get() || !temporary) throw e
            null
        }
        stream.text.flush()
        currentCoroutineContext().ensureActive()
        if (!turn.isCurrent) return Outcome.Finished(proposal)
        if (result == null) {
            stream.reset()
            return Outcome.FallBack
        }
        state.update { ChatInferenceReducer.apply(it, turn.assistant.id, result, { stream.elapsedMs }, { System.currentTimeMillis() }) }
        NativeEcosystemBridge.chatCompleted()
        if ("openai_web_search" in result.toolsUsed) NativeEcosystemBridge.researchCompleted()
        host.derivedContext.invalidateFingerprint()
        if (host.memoryAvailable && !admission.web && admission.native == null && admission.archive.isBlank() && result.reply.isNotBlank())
            host.maintenance.recordUsage(ChatGptPlanRouting.selectedNotes(context.notes))
        return Outcome.Finished(proposal)
    }

    private fun reportActivity(turn: ChatTurn, key: String, status: String) {
        if (turn.isCurrent) state.update { v ->
            if (status == "running" || key in v.executionTools)
                v.copy(responsePhase = if (status == "running") "native_tool" else v.responsePhase, executionTools = v.executionTools + (key to status))
            else v
        }
    }

    private class Selected(val notes: String, val history: List<Message>? = null)

    /** The encrypted archive stays authoritative. Local E5 and graph ranking is optional and never uses a remote embedding. */
    private suspend fun selectContext(turn: ChatTurn, admission: Admission): Selected {
        val useMemory = host.memoryAvailable
        val dreaming = if (useMemory) DreamingKnowledge.shareableSources(savedContext.memoryNotes, state.value.archive, savedContext.learning.factStamps) else emptySet()
        val plain = Selected(ContextPolicy.selectMemory(savedContext.memoryNotes, turn.question, savedContext.learning, enabled = useMemory, dreamingSources = dreaming))
        if (!useMemory || admission.archive.isNotBlank() || admission.web || admission.native != null ||
            !ContextPolicy.canRankHistory(turn.question, state.value.archive.size, savedContext.memoryNotes) ||
            !NativeResourceGovernor.allowEmbeddingWork(host.app)) return plain
        return try {
            val engine = host.derivedContext.readyEngine() ?: return plain
            val began = SystemClock.elapsedRealtime()
            val corpus = state.value.archive.filterNot { it.id == turn.user.id || it.id == turn.assistant.id }
            val retrieval = host.derivedContext.retrieveReady(engine, ConversationTurns.answeredPairs(turn.previous), corpus, turn.question,
                NativeMemoryIntegrity.MEMORY_BUDGET, 24, savedContext.learning.factStamps, savedContext.memoryNotes, state.value.sessionStarts) ?: return plain
            val notes = ContextPolicy.selectMemory(savedContext.memoryNotes, turn.question, savedContext.learning, enabled = useMemory, dreamingSources = dreaming,
                semanticTopics = if (savedContext.learning.semanticEnabled) retrieval.skillTopics else emptyList(),
                semanticFactTopics = (retrieval.memoryTopics + ContextPolicy.semanticFactTopics(savedContext.memoryNotes,
                    retrieval.semanticMatches, savedContext.learning.factStamps)).distinct())
            state.update { it.copy(lastRetrievalMs = SystemClock.elapsedRealtime() - began,
                lastSemanticMatches = retrieval.semanticMatches.size, lastGraphMatches = retrieval.graphMatches.size) }
            Selected(notes, retrieval.history)
        } catch (e: CancellationException) { throw e }
        catch (_: Exception) { host.derivedContext.resetEngine(); plain }
        catch (_: LinkageError) { host.derivedContext.resetEngine(); plain }
    }
}
