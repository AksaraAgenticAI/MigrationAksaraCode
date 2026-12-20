package my.aksara.nativeapp.feature.chat

import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.update
import my.aksara.nativeapp.BuildConfig
import my.aksara.nativeapp.core.network.*
import my.aksara.nativeapp.core.storage.*
import org.json.JSONArray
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
        adaptiveSharingAllowed: () -> Boolean = { false },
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
        // Native code is the execution authority: only actions Android offered for this turn, through each
        // action's own consent path. A provider call or gateway handoff is never itself authorization.
        val offered=payload.optJSONArray("allowedNativeHandoffActions")?.let{a->(0 until a.length()).map{a.optString(it)}.toSet()}.orEmpty()
        fun admits(d:NativeActionDirective)=d.action in offered&&(nativeEligible||d.action=="media.generate")&&!semanticResolved&&!hasEpisode&&
            SemanticNativeActions.webAllowed(d,webSearchEnabled)
        suspend fun execute(directive:NativeActionDirective):ChatEvent.Done?{
            val plan=SemanticNativeActions.authorizedHandoff(directive,question)
            val audit=mapOf("Semantic route" to directive.action,"Intent model" to (directive.provider+" · "+directive.model))
            if(plan==null){
                if(actionHandler==null)return null
                mutable.update{it.copy(responsePhase="native_tool")}
                return actionHandler(directive)?.let{it.copy(nativeAudit=it.nativeAudit+audit)}
            }
            val tool=plan.requests.single().tool
            mutable.update{it.copy(responsePhase="native_tool",executionTools=it.executionTools+(tool.id to "queued"))}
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
            return actual.copy(nativeAudit=actual.nativeAudit+audit)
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
                val handled=if(admits(directive)&&!sawFirstDelta&&finishedEvent==null)execute(directive) else null
                currentCoroutineContext().ensureActive()
                if(!isCurrentRequest())return
                if(handled!=null && !hasPersonalSession && !publicOnly && !hasPlugin && effective==null &&
                    documentText.isBlank() && !incoming.partial && !sawFirstDelta && finishedEvent==null) {
                    AdaptiveReadback.continueTurn(payload,offered,directive,handled,
                        authorized={isCurrentRequest() && adaptiveSharingAllowed()},
                        execute={d->if(admits(d))execute(d) else null},
                        infer={request->
                            mutable.update{it.copy(responsePhase="provider_connecting")}
                            var response:ChatEvent.Done?=null
                            withTimeout(ChatTransportBudget.COLLECTION_TIMEOUT_MS){
                                api.chat(request).collect{part->
                                    if(isCurrentRequest())when(part){
                                        is ChatEvent.Done->response=part
                                        else->consumeEvent(part)
                                    }
                                }
                            }
                            response
                        },visible={sawFirstDelta})
                }else if(handled!=null)handled
                else if(incoming is ChatEvent.Done&&incoming.provider!="aksara_local"&&
                    incoming.reply.isNotBlank()&&incoming.researchStatus!="native_action_pending"&&incoming.toolsUsed.isEmpty()){
                    incoming.copy(nativeAction=null)
                }else if(sawFirstDelta&&finishedEvent==null){
                    pending.flush()
                    throw ApiFailure(502,"Jawapan terputus sebelum habis. Tiada pengulangan automatik inferens; gunakan Retry jika perlu.")
                }else ChatEvent.Done("Laluan modul tidak dapat disahkan untuk permintaan ini. Tiada tindakan dijalankan.", "aksara_local", emptyList(), model="native-system-bridge-v6", researchStatus="native_unavailable")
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
            if(incoming is ChatEvent.Done && (incoming.nativeAction!=null||incoming.actionTurn!=null))handoffEvent=incoming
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
        // Provider-native calls (and validated compatibility proposals) run after the provider stream is
        // collected; a continuation returns structured results to the same provider conversation.
        var next=handoffEvent
        var steps=0
        while(next!=null&&isCurrentRequest()){
            val current:ChatEvent.Done=next
            next=null
            val turn=current.actionTurn
            if(turn==null){consumeEvent(current);break}
            if(++steps>4){consumeEvent(current.copy(actionTurn=null,reply=current.reply.ifBlank{"Had langkah tindakan dicapai. Tiada tindakan lanjut dijalankan."}));break}
            val preface=current.reply
            if(preface.isNotBlank()&&!sawFirstDelta)consumeEvent(ChatEvent.Delta(preface))
            val observations=mutableListOf<NativeActionTurn.Observation>()
            val results=mutableListOf<ChatEvent.Done>()
            val seen=HashMap<String,NativeActionTurn.Observation>()
            var continuable=true
            for(call in turn.calls.take(my.aksara.nativeapp.core.network.ProviderToolCalls.MAX_CALLS)){
                val d=call.directive
                val key=d?.let{it.action+"\u0000"+it.prompt+"\u0000"+it.args}
                // The same validated action twice in one turn executes once.
                val repeat=seen[key]
                if(repeat!=null){observations+=NativeActionTurn.Observation(call.id,call.name,repeat.content,repeat.error);continue}
                val result=if(d!=null&&admits(d))execute(d) else null
                currentCoroutineContext().ensureActive()
                if(!isCurrentRequest())return Outcome(finishedEvent,inlineProposal)
                val observation=if(result==null)NativeActionTurn.Observation(call.id,call.name,
                    "Not executed: this action is not available, not valid or not authorized for this turn.",true)
                else{
                    results+=result
                    if(d!!.action in setOf("media.generate","task.run","connector.use","memory.manage"))continuable=false
                    NativeActionTurn.Observation(call.id,call.name,result.reply.take(8000),result.researchStatus=="native_unavailable")
                }
                observations+=observation
                if(key!=null)seen[key]=observation
            }
            val audit=mapOf("Semantic route" to turn.calls.mapNotNull{it.directive?.action}.distinct().joinToString().ifBlank{"rejected"},
                "Intent model" to (turn.calls.firstNotNullOfOrNull{it.directive}?.let{it.provider+" · "+it.model}?:current.provider))
            fun join(a:String,b:String)=listOf(a.trim(),b.trim()).filter{it.isNotEmpty()}.joinToString("\n\n")
            fun carried(done:ChatEvent.Done)=done.copy(
                toolsUsed=(results.flatMap{it.toolsUsed}+done.toolsUsed).distinct(),
                sources=(results.flatMap{it.sources}+done.sources).distinct(),
                evidenceLinks=(results.flatMap{it.evidenceLinks}+done.evidenceLinks).distinct(),
                nativeAudit=done.nativeAudit+audit)
            val resume=turn.resume
            if(resume!=null&&continuable&&observations.isNotEmpty()){
                mutable.update{it.copy(responsePhase="provider_connecting")}
                if(sawFirstDelta)consumeEvent(ChatEvent.Delta("\n\n"))
                var resumed:ChatEvent.Done?=null
                resume(observations).collect{event->if(event is ChatEvent.Done)resumed=event else consumeEvent(event)}
                val done=resumed?:break
                next=carried(done.copy(reply=join(preface,done.reply)))
                continue
            }
            next=when{
                results.size==1&&preface.isBlank()->results.single().let{it.copy(nativeAudit=it.nativeAudit+audit)}
                results.isEmpty()->ChatEvent.Done(preface.ifBlank{"Tindakan yang dicadangkan tidak tersedia atau tidak dibenarkan untuk giliran ini. Tiada tindakan dijalankan."},
                    current.provider,emptyList(),model=current.model,researchStatus="native_unavailable",nativeAudit=current.nativeAudit+audit)
                else->carried(results.last().copy(reply=join(preface,results.joinToString("\n\n"){it.reply})))
            }.copy(actionTurn=null)
        }
        // Provider transport is fully collected before invoking another model; no nested scheduler lock.
        deferredDone?.let{done->if(isCurrentRequest())consumeEvent(requireNotNull(finalizeDelegated)(done))}
        return Outcome(finishedEvent,inlineProposal)
    }
}


/** A gateway handoff has already released the inference scheduler. Each read is executed once,
 * then the same Adaptive recipient can reason over its results or request another distinct read.
 * This path never resumes private connector exchanges, memory edits or side effects. */
internal object AdaptiveReadback {
    private val reads=setOf("today.crypto","today.github","system.monitor","provider.health")
    private const val MAX_READS=3

    suspend fun continueTurn(payload:JSONObject,offered:Set<String>,first:NativeActionDirective,initial:ChatEvent.Done,
        authorized:()->Boolean,execute:suspend (NativeActionDirective)->ChatEvent.Done?,
        infer:suspend (JSONObject)->ChatEvent.Done?,visible:()->Boolean):ChatEvent.Done {
        if(first.action !in reads || first.action !in offered || first.provider.isBlank() ||
            !payload.optBoolean("equalProviderPool") || !payload.optBoolean("contextFallback") ||
            !payload.optBoolean("nativeIntentRouting") || payload.optBoolean("nativeIntentResolved"))return initial
        val remaining=offered.intersect(reads).toMutableSet()
        val rows=JSONArray()
        val receipts=mutableListOf<ChatEvent.Done>()
        fun carry(result:ChatEvent.Done)=result.copy(
            toolsUsed=(receipts.flatMap{it.toolsUsed}+result.toolsUsed).distinct(),
            sources=(receipts.flatMap{it.sources}+result.sources).distinct(),
            evidenceLinks=(receipts.flatMap{it.evidenceLinks}+result.evidenceLinks).distinct(),
            nativeAudit=receipts.flatMap{it.nativeAudit.entries}.associate{it.key to it.value}+result.nativeAudit)
        fun fallback()=carry(receipts.last().copy(reply=receipts.joinToString("\n\n"){it.reply}))
        var directive=first
        var receipt=initial
        while(true){
            receipts+=receipt
            currentCoroutineContext().ensureActive()
            if(!authorized() || !remaining.remove(directive.action) || receipt.partial ||
                receipt.provider!="aksara_local" || receipt.researchStatus!="native_observation" ||
                directive.action !in receipt.toolsUsed || receipt.reply.isBlank() || receipt.reply.length>8000 ||
                NativeSensitiveInput.protectedMaterial(receipt.reply))return fallback()
            rows.put(JSONObject().put("action",directive.action).put("content",receipt.reply))
            if(rows.length()>=MAX_READS)remaining.clear()
            val request=JSONObject(payload.toString()).apply{
                for(key in listOf("actionConnectors","actionAssets","inlineMemoryNonce","coarseLocation","priorResearchStatus"))remove(key)
                put("nativeRecipient",first.provider)
                put("nativeResults",JSONArray(rows.toString()))
                put("allowedNativeHandoffActions",JSONArray(remaining.toList()))
            }
            val response=try{infer(request)}catch(e:Exception){
                currentCoroutineContext().ensureActive()
                if(visible() || e is CancellationException && e !is TimeoutCancellationException)throw e
                return fallback()
            }?:return fallback()
            currentCoroutineContext().ensureActive()
            val next=response.nativeAction
            if(next==null){
                if(response.actionTurn!=null || response.reply.isBlank() || response.provider!=first.provider)return fallback()
                return carry(response)
            }
            if(visible() || response.partial || next.provider!=first.provider || next.action !in remaining ||
                !authorized())return fallback()
            directive=next
            receipt=execute(next)?:return fallback()
        }
    }
}
