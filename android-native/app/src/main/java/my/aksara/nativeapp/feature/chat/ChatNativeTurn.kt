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

    suspend fun answer(turn: ChatTurn, plan: NativeRuntimePlanner.Plan, bridge: AksaraNativeSystemBridge) {
        state.update { it.copy(responsePhase = "native_tool", executionTools = plan.requests.associate { r -> r.tool.id to "queued" }) }
        val progress = host.toolProgress(turn)
        // The user just asked for local weather or prayer times. Ask here, outside the tool's own time limit.
        if (plan.requests.any { it.tool in LOCATION_TOOLS }) AksaraPermissions.request(host.app, AksaraPermission.LOCATION)
        val started = SystemClock.elapsedRealtime()
        val health = plan.requests.singleOrNull()?.takeIf { it.tool == NativeToolRouter.Tool.PROVIDER_HEALTH }
        val result = if (health != null) diagnostics.answer(health, progress) else bridge.executePlan(plan, progress)
        currentCoroutineContext().ensureActive()
        if (!turn.isCurrent) return
        val elapsed = SystemClock.elapsedRealtime() - started
        val reply = result.reply + if (result.sources.isNotEmpty()) EvidenceIntegrity.formatSources(result.sources, result.evidenceLevel) else ""
        if (health != null) NativeRuntimeBus.publish("provider.health", if (result.researchStatus == "native_unavailable") "unavailable" else "ok", elapsed, true)
        if (!turn.publicOnly && host.memoryAvailable && !result.partial && result.researchStatus != "native_unavailable")
            host.savedContext = NativeRuntimePlanner.learn(host.savedContext, plan.requests, result, elapsed)
        val complete=!result.partial&&result.researchStatus!="native_unavailable"
        if(complete)NativeEcosystemBridge.chatCompleted()
        if (complete&&plan.requests.any { it.tool == NativeToolRouter.Tool.RESEARCH } && result.researchStatus == "research_findings")
            NativeEcosystemBridge.researchCompleted()
        state.update { value -> value.copy(
            messages = value.messages.map { if (it.id == turn.assistant.id) it.copy(text = reply, incomplete = result.partial, failureClass=if(result.partial)"partial" else null,
                provider = result.provider, model = result.model, researchStatus = result.researchStatus,
                toolsUsed = result.toolsUsed, evidenceLevel = result.evidenceLevel, studioImageId = result.studioImageId) else it },
            lastProvider = result.provider, lastModel = result.model, lastResearchStatus = result.researchStatus,
            lastToolsUsed = result.toolsUsed, lastEvidenceLevel = result.evidenceLevel,
            nativeTrace = value.nativeTrace?.let { it.copy(audit = it.audit + result.nativeAudit,outcome=if(result.partial)"partial" else if(!complete)"unavailable" else "done") },
            lastRequestMs = elapsed, learning = AksaraContinuousLearning.snapshot(host.savedContext),
            completedRequests = value.completedRequests + if(complete)1 else 0, failedRequests=value.failedRequests+if(complete)0 else 1, responsePhase = "finalizing") }
    }

    private companion object {
        val LOCATION_TOOLS = setOf(NativeToolRouter.Tool.WEATHER, NativeToolRouter.Tool.FORECAST, NativeToolRouter.Tool.PRAYER)
    }
}
