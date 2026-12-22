package my.aksara.nativeapp.feature.chat

import android.os.SystemClock
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.update
import my.aksara.nativeapp.AksaraPermission
import my.aksara.nativeapp.AksaraPermissions
import my.aksara.nativeapp.core.network.*

/** Runs native tools for a turn: observations come first, and an unavailable tool is never replaced with guessed facts. */
internal class ChatNativeTurn(private val host: ChatTurnHost, private val diagnostics: ProviderDiagnosticReport) {
    private val state get() = host.state

    /**
     * Executes [plan], or explains what the native agent accepts when an explicit agent command has none.
     * [delegate] is the ChatGPT model that may choose the read-only tools itself, if the turn admits it.
     */
    suspend fun answer(turn: ChatTurn, plan: NativeRuntimePlanner.Plan?, agent: Boolean, bridge: AksaraNativeSystemBridge, delegate: ChatGptPlanModel?) {
        state.update { it.copy(responsePhase = "native_tool", executionTools = plan?.requests?.associate { r -> r.tool.id to "queued" } ?: emptyMap()) }
        val progress = host.toolProgress(turn)
        // The user just asked for local weather or prayer times. Ask here, outside the tool's own time limit.
        if (plan?.requests?.any { it.tool in LOCATION_TOOLS } == true) AksaraPermissions.request(host.app, AksaraPermission.LOCATION)
        val started = SystemClock.elapsedRealtime()
        val health = plan?.requests?.singleOrNull()?.takeIf { it.tool == NativeToolRouter.Tool.PROVIDER_HEALTH }
        val result = when {
            plan == null -> ChatEvent.Done(AGENT_HELP, "aksara_local", emptyList(), model = "native-agent", researchStatus = "native_unavailable")
            agent -> bridge.executeAgent(plan, progress)
            health != null -> diagnostics.answer(health, turn.planSelected, progress)
            delegate != null && delegate.supports("function_calling") && ChatGptTrialOwner.blocked.isBlank() && ChatGptNativeDelegation.admitted(plan) ->
                ChatGptTrialOwner.delegateNative(plan, bridge, progress)
            else -> bridge.executePlan(plan, progress)
        }
        currentCoroutineContext().ensureActive()
        if (!turn.isCurrent) return
        val elapsed = SystemClock.elapsedRealtime() - started
        val reply = result.reply + if (result.sources.isNotEmpty()) EvidenceIntegrity.formatSources(result.sources, result.evidenceLevel) else ""
        if (health != null) NativeRuntimeBus.publish("provider.health", if (result.researchStatus == "native_unavailable") "unavailable" else "ok", elapsed, true)
        if (!turn.publicOnly && host.memoryAvailable && plan != null)
            host.savedContext = NativeRuntimePlanner.learn(host.savedContext, plan.requests, result, elapsed)
        NativeEcosystemBridge.chatCompleted()
        if (plan?.requests?.any { it.tool == NativeToolRouter.Tool.RESEARCH } == true && result.researchStatus == "research_findings")
            NativeEcosystemBridge.researchCompleted()
        state.update { value -> value.copy(
            messages = value.messages.map { if (it.id == turn.assistant.id) it.copy(text = reply, incomplete = false,
                provider = result.provider, model = result.model, researchStatus = result.researchStatus,
                toolsUsed = result.toolsUsed, evidenceLevel = result.evidenceLevel, studioImageId = result.studioImageId) else it },
            lastProvider = result.provider, lastModel = result.model, lastResearchStatus = result.researchStatus,
            lastToolsUsed = result.toolsUsed, lastEvidenceLevel = result.evidenceLevel,
            nativeTrace = value.nativeTrace?.let { it.copy(audit = it.audit + result.nativeAudit) },
            lastRequestMs = elapsed, learning = AksaraContinuousLearning.snapshot(host.savedContext),
            completedRequests = value.completedRequests + 1, responsePhase = "finalizing") }
    }

    private companion object {
        val LOCATION_TOOLS = setOf(NativeToolRouter.Tool.WEATHER, NativeToolRouter.Tool.FORECAST, NativeToolRouter.Tool.PRAYER)
        const val AGENT_HELP = "Native Agent hanya menerima pemerhatian setempat yang dibenarkan: status peranti, status Linux, semak GCC dan Python. Native Core mesti aktif; lampiran tidak disokong. Tiada arahan dihantar ke cloud."
    }
}
