package my.aksara.nativeapp.feature.chat

import my.aksara.nativeapp.core.network.*
import my.aksara.nativeapp.core.storage.Message

/** Pure response projection apart from injected clocks. Persistence and request ownership remain outside. */
internal object ChatInferenceReducer {
    fun apply(
        value: ChatState, assistantId: String, event: ChatEvent,
        nativeCoreEnabled: Boolean, elapsedMs: () -> Long, wallMs: () -> Long
    ): ChatState {
        // Streaming deltas do not update completion evidence or timestamps.
        // Copy the list only when a matching message actually changes; keep
        // every other Message instance and all non-message state unchanged.
        if (event is ChatEvent.Stage) return value
        if (event is ChatEvent.Delta) {
            if (event.text.isEmpty()) return value
            var updated: MutableList<Message>? = null
            for ((index, message) in value.messages.withIndex()) {
                if (message.id != assistantId) continue
                val target = updated ?: value.messages.toMutableList().also { updated = it }
                target[index] = message.copy(text = message.text + event.text)
            }
            return updated?.let { value.copy(messages = it) } ?: value
        }
        val completed=event as? ChatEvent.Done
        val observed=completed?.takeIf{it.provider in ProviderConnectionStatus.expected&&
            it.model.isNotBlank()&&it.reply.isNotBlank()&&it.nativeAction==null&&!it.partial&&
            it.researchStatus !in setOf("native_unavailable","native_partial","research_partial")}
        val now=wallMs()
        return value.copy(messages = value.messages.map { m ->
                        if (m.id != assistantId) m else when (event) {
                            is ChatEvent.Stage -> m
                            is ChatEvent.Delta -> m.copy(text = m.text + event.text)
                            is ChatEvent.Done -> m.copy(text = (if(nativeCoreEnabled)event.reply else AksaraIntelligenceV8.repairLegacyGuard(event.reply,event.sources)) +
                                my.aksara.nativeapp.core.network.EvidenceIntegrity.formatSources(
                                    event.sources,event.evidenceLevel),
                                incomplete = event.partial, failureClass=if(event.partial)"partial" else null, provider = ProviderIdentity.normalize(event.provider),
                                model = event.model.takeIf { it.isNotBlank() },
                                researchStatus = event.researchStatus.takeIf { it.isNotBlank() },
                                toolsUsed = event.toolsUsed.take(12),
                                studioImageId = event.studioImageId,
                                evidenceLevel = event.evidenceLevel,
                                reviewApplied = event.reviewApplied,
                                routingMode=event.nativeAudit["Access mode"]?:value.nativeTrace?.mode?:value.mode,
                                thinkingTarget=value.nativeTrace?.effort?.takeIf{it.isNotBlank()},
                                firstTokenMs=value.lastFirstTokenMs,
                                durationMs=elapsedMs(),
                                fallbackUsed=event.nativeAudit["Fallback used"]?.toBooleanStrictOrNull(),
                                providerUsage=event.usage,
                                routingAdmission=event.nativeAudit["Routing admission"]?.takeIf{it in setOf("protected_context","consented_context","standalone","consented_image","consented_document","reduced_context","native_media_capability","explicit_text_scope","authorized_maintenance")},
                                intentPreflightMs=event.nativeAudit["Intent preflight ms"]?.toLongOrNull()?.takeIf{it in 0L..200_000L},
                                gatewayRoutingMs=event.nativeAudit["Gateway routing ms"]?.toLongOrNull()?.takeIf{it in 0L..200_000L})
                        }
                    }, providers = if(observed!=null) value.providers.map { (id,status) -> id to if(id==observed.provider) "online" else status } else value.providers,
                        providerHealth = if(observed!=null) value.providerHealth?.let { snapshot -> snapshot.copy(providers=snapshot.providers.map { row -> if(row.id==observed.provider) row.copy(status="online",http=200,latencyMs=elapsedMs(),model=observed.model,reason="session_inference",lastInference=ProviderCheckEvidence(200,elapsedMs(),now,"session_inference",observed.usage,observed.model)) else row }).withObservedChat(observed.provider,observed.model,now,now) } else value.providerHealth,
                        nativeTrace = if(event is ChatEvent.Done) value.nativeTrace?.let{trace->trace.copy(outcome=if(event.partial)"partial" else if(event.researchStatus=="native_unavailable")"unavailable" else "done",provider=event.provider,model=event.model,audit=trace.audit+event.nativeAudit,acceptedCoreSkills=event.acceptedCoreSkills?.filter{it in trace.coreSkills},http=200,latencyMs=elapsedMs(),usage=event.usage)} else value.nativeTrace,
                        lastProvider = if(event is ChatEvent.Done) event.provider else value.lastProvider,
                        lastModel = if(event is ChatEvent.Done) event.model else value.lastModel,
                        lastResearchStatus = if(event is ChatEvent.Done) event.researchStatus else value.lastResearchStatus,
                        lastToolsUsed = if(event is ChatEvent.Done) event.toolsUsed else value.lastToolsUsed,
                        lastEvidenceLevel = if(event is ChatEvent.Done) event.evidenceLevel else value.lastEvidenceLevel,
                        lastReviewApplied = if(event is ChatEvent.Done) event.reviewApplied else value.lastReviewApplied,
                        completedRequests = if(event is ChatEvent.Done && !event.partial && event.researchStatus!="native_unavailable") value.completedRequests+1 else value.completedRequests,
                         failedRequests = if(event is ChatEvent.Done && (event.partial||event.researchStatus=="native_unavailable")) value.failedRequests+1 else value.failedRequests,
                        lastRequestMs = if(event is ChatEvent.Done) elapsedMs() else value.lastRequestMs,
                        responsePhase = if(event is ChatEvent.Done) "finalizing" else value.responsePhase)
    }
}
