package my.aksara.nativeapp.feature.chat

import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.update
import my.aksara.nativeapp.BuildConfig
import my.aksara.nativeapp.core.network.*
import my.aksara.nativeapp.core.storage.*
import org.json.JSONObject

/** Request-scoped event collection and typed tool handoff.
 * Caller owns the transport, cancellation, persistence and finalization. */
internal class ChatInferenceTransport(
    private val mutable: MutableStateFlow<ChatState>,
    private val readContext: () -> SavedConversationContext,
    private val writeContext: (SavedConversationContext) -> Unit,
    private val refreshProviders: (Boolean) -> Job
) {
    private var savedContext: SavedConversationContext
        get() = readContext()
        set(value) = writeContext(value)

    data class Outcome(val finished: ChatEvent.Done?, val inlineProposal:String?=null)

    suspend fun collect(
        api: ChatApi, nativeBridge: AksaraNativeSystemBridge, payload: JSONObject,
        question: String, publicQuestion: String, publicOnly: Boolean,
        hasPersonalSession: Boolean, effective: ActiveAttachment?, documentText: String,
        hasPlugin: Boolean, nativeEligible: Boolean, semanticResolved: Boolean,
        hasEpisode: Boolean, assistantId: String, pending: ChatStreamCoordinator,
        isCurrentRequest: () -> Boolean, elapsedMs: () -> Long,
        inlineMemory:my.aksara.nativeapp.core.network.InlineMemoryFrame?=null,
        finalizeDelegated: (suspend (ChatEvent.Done)->ChatEvent.Done)? = null,
        actionHandler: (suspend (NativeActionDirective)->ChatEvent.Done?)? = null
    ): Outcome {
        var sawFirstDelta = false
        var finishedEvent:ChatEvent.Done?=null
        var inlineProposal:String?=null
        val webSearchEnabled=payload.optBoolean("webSearchEnabled",true)
        // Explicit standalone public query plus the saved public-research grant.
        // Use only the original query, never the assembled context payload.
        val collaborate=webSearchEnabled&&publicOnly&&hasPersonalSession&&api.canSharePublicResearchTopic(publicQuestion)&&publicEvidenceEligible(publicQuestion)
        val events=when{
            collaborate->kotlinx.coroutines.flow.flow<ChatEvent>{
                emit(DeepResearchEngine.collaboratePublic(api,publicQuestion){tool,status->
                    if(isCurrentRequest())mutable.update{it.copy(responsePhase="native_tool",executionTools=it.executionTools+(tool to status))}
                })
            }
            else->api.chat(payload)
        }
        suspend fun consumeEvent(incoming:ChatEvent){
            if (!isCurrentRequest()) return
            if(incoming is ChatEvent.Stage){
                if(!sawFirstDelta&&finishedEvent==null)mutable.update{it.copy(responsePhase=incoming.phase)}
                return
            }
            // The gateway returns a typed handoff before streaming text; execute once in this turn.
            val directive=(incoming as? ChatEvent.Done)?.nativeAction
            val event:ChatEvent=if(directive!=null){
                val admitted=(nativeEligible||directive.action=="media.generate")&&!semanticResolved&&!sawFirstDelta&&finishedEvent==null&&!hasEpisode
                val plan=if(admitted)SemanticNativeActions.authorizedHandoff(directive,question) else null
                // Non-tool typed actions (media, tasks, search, connectors, named-place live facts) keep their own
                // consent and approval paths; the proposal itself never authorizes anything.
                val handled=if(plan==null&&admitted&&actionHandler!=null){
                    mutable.update{it.copy(responsePhase="native_tool")}
                    actionHandler(directive)
                }else null
                currentCoroutineContext().ensureActive()
                if(!isCurrentRequest())return
                if(handled!=null)handled.copy(nativeAudit=handled.nativeAudit+mapOf("Semantic route" to directive.action,"Intent model" to (directive.provider+" · "+directive.model)))
                else if(plan==null&&incoming is ChatEvent.Done&&incoming.provider!="aksara_local"&&
                    incoming.reply.isNotBlank()&&incoming.researchStatus!="native_action_pending"&&incoming.toolsUsed.isEmpty()){
                    incoming.copy(nativeAction=null)
                }else if(plan==null&&sawFirstDelta&&finishedEvent==null){
                    pending.flush()
                    throw ApiFailure(502,"Jawapan terputus sebelum habis. Tiada pengulangan automatik inferens; gunakan Retry jika perlu.")
                }else if(plan==null)ChatEvent.Done("Laluan modul tidak dapat disahkan untuk permintaan ini. Tiada tindakan dijalankan.", "aksara_local", emptyList(), model="native-system-bridge-v6", researchStatus="native_unavailable")
                else {
                    val tool=plan.requests.single().tool
                    mutable.update{it.copy(responsePhase="native_tool",executionTools=mapOf(tool.id to "queued"))}
                    val progress:(String,String)->Unit={id,status->
                        if(isCurrentRequest())mutable.update{it.copy(executionTools=it.executionTools+(id to status))}
                    }
                    val actual=if(tool==NativeToolRouter.Tool.PROVIDER_HEALTH){
                        progress(tool.id,"running")
                        refreshProviders(false).join()
                        val snapshot=mutable.value.providerHealth
                        progress(tool.id,if(snapshot==null)"unavailable" else "returned")
                        ChatEvent.Done(if(snapshot==null)"Diagnostik provider belum tersedia." else "**Diagnostik Adaptive AI**\n\n"+mutable.value.providers.joinToString("\n"){(id,status)->"$id · $status"},
                            "aksara_local",emptyList(),model="native-system-bridge-v6",researchStatus=if(snapshot==null)"native_unavailable" else "native_observation",toolsUsed=listOf(tool.id),evidenceLevel=if(snapshot==null)"no_external_evidence" else "native_observation")
                    }else nativeBridge.executePlan(plan,progress)
                    currentCoroutineContext().ensureActive()
                    if(!isCurrentRequest())return
                    actual.copy(nativeAudit=actual.nativeAudit+mapOf("Semantic route" to directive.action,"Intent model" to (directive.provider+" · "+directive.model)))
                }
            }else when(incoming){
                is ChatEvent.Delta->ChatEvent.Delta(inlineMemory?.delta(incoming.text)?:incoming.text)
                is ChatEvent.Done->{
                    val framed=inlineMemory?.finish(incoming.reply)
                    if(framed==null)incoming else {
                        if(!incoming.partial&&incoming.provider!="aksara_local"&&incoming.sources.isEmpty()&&incoming.toolsUsed.isEmpty()&&
                            incoming.researchStatus in setOf("","not_requested")&&framed.reply.isNotBlank())
                            inlineProposal=framed.proposal
                        incoming.copy(reply=framed.reply)
                    }
                }
                else->incoming
            }
            if (event is ChatEvent.Delta) {
                if (!sawFirstDelta && event.text.isNotEmpty()) {
                    sawFirstDelta = true
                    mutable.update { it.copy(responsePhase = "streaming",lastFirstTokenMs=elapsedMs()) }
                }
                pending.append(event.text)
                return
            }
            pending.flush()

            if(event is ChatEvent.Done){finishedEvent=event;if(!event.partial&&event.researchStatus!="native_unavailable")runCatching{NativeEcosystemBridge.chatCompleted()}}
            if(!publicOnly && savedContext.memoryEnabled && event is ChatEvent.Done && event.thoughtLedger.isNotEmpty()) {
                savedContext = savedContext.copy(thoughtLedger = ContextPolicy.mergeThoughtLedger(savedContext.thoughtLedger,event.thoughtLedger))
            }
            mutable.update { value ->
                ChatInferenceReducer.apply(value, assistantId, event,
                    elapsedMs = { elapsedMs() },
                    wallMs = { System.currentTimeMillis() })
            }
        }
        // Release the shared inference scheduler before the native bridge makes any further network calls.
        var handoffEvent:ChatEvent.Done?=null
        var deferredDone:ChatEvent.Done?=null
        suspend fun deferOrConsume(incoming:ChatEvent){
            if(incoming is ChatEvent.Done && incoming.nativeAction!=null)handoffEvent=incoming
            else if(incoming is ChatEvent.Done&&finalizeDelegated!=null)deferredDone=incoming
            else consumeEvent(incoming)
        }
        // An ordinary direct provider stream is bounded by socket inactivity
        // and Stop, not by a second total collection timer. Buffered direct
        // sends keep their transport deadline; specialized research keeps its guard.
        if(hasPersonalSession&&!collaborate)events.collect{deferOrConsume(it)}
        else withTimeout(if(hasPersonalSession)ChatTransportBudget.DIRECT_COLLECTION_TIMEOUT_MS else ChatTransportBudget.COLLECTION_TIMEOUT_MS){
            events.collect { deferOrConsume(it) }
        }
        handoffEvent?.let{consumeEvent(it)}
        // Provider transport is fully collected before invoking another model; no nested scheduler lock.
        deferredDone?.let{done->if(isCurrentRequest())consumeEvent(requireNotNull(finalizeDelegated)(done))}
        return Outcome(finishedEvent,inlineProposal)
    }
}
