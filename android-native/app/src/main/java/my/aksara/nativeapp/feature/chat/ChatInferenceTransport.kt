package my.aksara.nativeapp.feature.chat

import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.update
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
    private val refreshProviders: (Boolean) -> Job,
    private val label: (english: String, malay: String) -> String
) {
    private var savedContext: SavedConversationContext
        get() = readContext()
        set(value) = writeContext(value)

    data class Outcome(val finished: ChatEvent.Done?, val inlineProposal:String?=null)

    suspend fun collect(
        api: ChatApi, nativeBridge: AksaraNativeSystemBridge, payload: JSONObject,
        question: String, publicQuestion: String, publicOnly: Boolean,
        hasPersonalSession: Boolean,
        hasEpisode: Boolean, assistantId: String, pending: ChatStreamCoordinator,
        isCurrentRequest: () -> Boolean, elapsedMs: () -> Long,
        inlineMemory:my.aksara.nativeapp.core.network.InlineMemoryFrame?=null,
        adaptiveSharingAllowed: () -> Boolean = { false },
        /** The owner's answer to a task for the coding agent that was proposed after words from outside were read. */
        outsideTask: suspend (NativeActionDirective)->Boolean = { false },
        actionHandler: (suspend (NativeActionDirective)->ChatEvent.Done?)? = null
    ): Outcome {
        var sawFirstDelta = false
        var finishedEvent:ChatEvent.Done?=null
        // Visible text released so far: a provider may announce an action before proposing it.
        val streamed=StringBuilder()
        // Defence in depth for the Adaptive stream: control metadata from any route is never rendered.
        // A personal session already frames its own stream with this turn's nonce.
        var controlFilter=if(hasPersonalSession)null else NativeActionFrame(emptyList())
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
            else->api.chat(payload,transportAudit=true)
        }
        // Native code is the execution authority: only actions Android offered for this turn, through each
        // action's own consent path. A provider call or gateway handoff is never itself authorization.
        val offered=payload.optJSONArray("allowedNativeHandoffActions")?.let{a->(0 until a.length()).map{a.optString(it)}.toSet()}.orEmpty()
        // A direct model is offered the public search and page reading the gateway performs internally for its own providers.
        // After a reading of an Explore app only another reading or a save stays open, on every route: what was read may carry
        // instructions of its own, and both of these are bounded by the owner's own rules and approval.
        fun admits(d:NativeActionDirective,direct:Boolean,guarded:Boolean)=(!guarded||d.action in AdaptiveReadback.afterExplore)&&(d.action in offered||direct&&d.action in AdaptiveReadback.web&&!publicOnly)&&!hasEpisode&&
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
                ChatEvent.Done(if(snapshot==null)label("Provider diagnostics are not available yet.","Diagnostik provider belum tersedia.") else label("**Adaptive AI diagnostics**\n\n","**Diagnostik Adaptive AI**\n\n")+mutable.value.providers.joinToString("\n"){(id,status)->"$id · $status"}+
                        label("\n\nonline: answered in the last 15 minutes. ready: works and can be used now, only not used recently.","\n\nonline: menjawab dalam 15 minit lepas. ready: berfungsi dan boleh digunakan sekarang, cuma belum digunakan baru-baru ini."),
                    "aksara_local",emptyList(),model="native-system-bridge-v6",researchStatus=if(snapshot==null)"native_unavailable" else "native_observation",toolsUsed=listOf(tool.id),evidenceLevel=if(snapshot==null)"no_external_evidence" else "native_observation")
            }else nativeBridge.executePlan(plan,progress)
            return actual.copy(nativeAudit=actual.nativeAudit+audit)
        }
        var partialText:ChatEvent.Done?=null
        suspend fun consumeEvent(incoming:ChatEvent){
            if (!isCurrentRequest()) return
            if(incoming is ChatEvent.Stage){
                if(incoming.audit.isNotEmpty())mutable.update{value->
                    ChatInferenceReducer.apply(value,assistantId,incoming,elapsedMs={elapsedMs()},wallMs={System.currentTimeMillis()})
                }
                if(!sawFirstDelta&&finishedEvent==null){
                    if(incoming.phase.isNotEmpty())mutable.update{(incoming.refused?.let{kind->ExecutionSteps.refused(it,kind==my.aksara.nativeapp.core.network.InferenceFailure.TIMEOUT,AksaraMonotonicClock.nowMillis())}?:it).copy(responsePhase=incoming.phase)}
                }
                return
            }
            // Typed handoffs never reach here: they are collected and executed by the action loop below.
            val event:ChatEvent=when(incoming){
                is ChatEvent.Delta->{
                    val text=inlineMemory?.delta(incoming.text)?:incoming.text
                    ChatEvent.Delta(controlFilter?.delta(text)?:text)
                }
                is ChatEvent.Done->{
                    val framed=if(partialText!=null)null else inlineMemory?.finish(incoming.reply)
                    val done=if(framed==null)incoming else {
                        if(!incoming.partial&&incoming.provider!="aksara_local"&&incoming.sources.isEmpty()&&incoming.toolsUsed.isEmpty()&&
                            incoming.researchStatus in setOf("","not_requested")&&framed.reply.isNotBlank())
                            inlineProposal=framed.proposal
                        incoming.copy(reply=framed.reply)
                    }
                    if(controlFilter==null)done else done.copy(reply=NativeActionFrame.stripControl(done.reply))
                }
                else->incoming
            }
            if (event is ChatEvent.Delta) {
                if (!sawFirstDelta && event.text.isNotEmpty()) {
                    sawFirstDelta = true
                    mutable.update { it.copy(responsePhase = "streaming",lastFirstTokenMs=elapsedMs()) }
                }
                streamed.append(event.text)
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
        suspend fun deferOrConsume(incoming:ChatEvent){
            if(incoming is ChatEvent.Done && (incoming.nativeAction!=null||incoming.actionTurn!=null))handoffEvent=incoming
            else if(incoming is ChatEvent.Done&&incoming.partial)partialText=incoming
            else consumeEvent(incoming)
        }
        val turnRun=ActionTurnRun(label,readOutside=payload.optString("documentText").isNotBlank()||(payload.optJSONArray("media")?.length()?:0)>0)
        var recipient:String?=null
        // An ordinary direct provider stream is bounded by socket inactivity
        // and Stop, not by a second total collection timer. Buffered direct
        // sends keep their transport deadline; specialized research keeps its guard.
        // The same holds when a public endpoint may answer: each exchange has its own inactivity limit.
        if(hasPersonalSession&&!collaborate||!hasPersonalSession&&api.usesPublicInference())events.collect{deferOrConsume(it)}
        else withTimeout(if(hasPersonalSession)ChatTransportBudget.DIRECT_COLLECTION_TIMEOUT_MS else ChatTransportBudget.gatewayCollectionTimeoutMs(api.origin)){
            events.collect { deferOrConsume(it) }
        }
        // Provider-native calls, validated compatibility proposals and gateway handoffs run after the provider
        // stream is collected. Every call keeps its id; identical calls execute once per request; results return
        // to the same provider conversation (BYOK) or the same Adaptive recipient (gateway readback).
        var next=handoffEvent
        var steps=0
        while(next!=null&&isCurrentRequest()){
            val current:ChatEvent.Done=next
            next=null
            // The first choice stands: a continuation returns to the same provider and compares nothing.
            turnRun.audit=my.aksara.nativeapp.core.network.NativeResponseAudit.choice(current.nativeAudit)+turnRun.audit
            val gateway=!hasPersonalSession&&!current.direct
            val turn=current.actionTurn?:current.nativeAction?.let{d->
                NativeActionTurn(listOf(NativeActionTurn.Call("call-0",NativeActionSchema.functionName(d.action),d)),null)}
            if(turn==null){consumeEvent(current);break}
            // Loop guard only: real bounds are the owner's BYOK call allowance and the Adaptive result envelope.
            if(++steps>ActionTurnRun.MAX_ROUNDS){
                consumeEvent(turnRun.finish(current.copy(actionTurn=null,nativeAction=null,
                    reply=(if(gateway)streamed.toString() else current.reply).trim().ifBlank{label("The limit of action steps was reached. Nothing more was run.","Had langkah tindakan dicapai. Tiada tindakan lanjut dijalankan.")})))
                break
            }
            // A gateway proposal from another provider than the one composing this turn is never executed.
            if(gateway&&recipient!=null&&turn.calls.any{it.directive!=null&&it.directive.provider!=recipient}){
                consumeEvent(turnRun.fallback(streamed.toString().trim(),current));break
            }
            if(gateway&&recipient==null)recipient=turn.calls.firstNotNullOfOrNull{it.directive}?.provider
            // Visible text so far is kept: a provider may announce an action before proposing it.
            val preface=if(gateway)streamed.toString().trim() else current.reply
            if(!gateway&&preface.isNotBlank()&&!sawFirstDelta)consumeEvent(ChatEvent.Delta(preface))
            val step=mutableListOf<ActionTurnRun.Executed>()
            val guarded=turnRun.results.any{ExploreContent.touched(it.toolsUsed)}
            for(call in turn.calls.take(ProviderToolCalls.MAX_CALLS)){
                val d=call.directive
                val prior=turnRun.prior(d)
                val result=when{
                    prior!=null->prior.result
                    d!=null&&admits(d,current.direct,guarded)&&finishedEvent==null->
                        if(turnRun.readOutside&&AutonomousCore.mayRunCommands(d)&&!outsideTask(d))
                            ChatEvent.Done(label("The task was not approved. Nothing was run.","Tugasan tidak diluluskan. Tiada apa-apa dijalankan."),"aksara_local",emptyList(),
                                model="native-action-v1",researchStatus="native_unavailable")
                        else execute(d)
                    else->null
                }
                currentCoroutineContext().ensureActive()
                if(!isCurrentRequest())return Outcome(finishedEvent,inlineProposal)
                step+=turnRun.record(call,result,repeated=prior!=null)
            }
            val audit=mapOf("Semantic route" to turn.calls.mapNotNull{it.directive?.action}.distinct().joinToString().ifBlank{"rejected"},
                "Intent model" to (turn.calls.firstNotNullOfOrNull{it.directive}?.let{it.provider+" · "+it.model}?:current.provider))
            turnRun.audit+=audit
            // Results go back only when the provider needs data to answer; a generation-only step (an image, a
            // task, a memory edit) is complete as its receipt and costs no extra round trip.
            val readback=if(gateway&&turnRun.needsProvider(step,true)&&!current.partial&&!publicOnly&&adaptiveSharingAllowed())recipient?.takeIf{it.isNotBlank()}?.let{who->
                    turnRun.adaptiveRows(step,payload,offered)?.put("nativeRecipient",who)} else null
            // A step that only repeated calls already answered gives the provider nothing new: another round trip
            // would replay identical results (a proposal loop), so the executed receipts conclude the turn.
            val repeatedOnly=ActionTurnRun.onlyRepeats(step)
            if(repeatedOnly)turnRun.audit+=("Repeated calls" to "Identical calls reused their results; no further provider round trip")
            val exploreSharing=turnRun.results.none{ExploreContent.shared(it.toolsUsed)}||adaptiveSharingAllowed()
            val resume:(suspend (List<NativeActionTurn.Observation>)->kotlinx.coroutines.flow.Flow<ChatEvent>)?=when{
                repeatedOnly->null
                !exploreSharing||step.any{it.call.directive?.action=="explore.read"&&!AdaptiveReadback.approvedExplore(it)}->null
                // A public endpoint receives what the shared pool would: public readings, or only that an action completed.
                current.direct->PublicProviderCatalog.standaloneOnly(current.provider).let{standalone->
                    turn.resume?.takeIf{adaptiveSharingAllowed()&&ActionTurnRun.tellsPublicly(step,standalone)}?.let{resume->{_->resume(step.map{AdaptiveReadback.observation(it,standalone)})}}}
                !gateway->if(turnRun.needsProvider(step,false))turn.resume else null
                readback!=null->{_->api.chat(readback)}
                else->null
            }
            if(resume!=null&&isCurrentRequest()){
                mutable.update{it.copy(responsePhase="provider_connecting")}
                if(gateway)controlFilter=NativeActionFrame(emptyList())
                var resumed:ChatEvent.Done?=null
                var spoke=false
                val continuation=StringBuilder()
                val outcome=runCatching{
                    withTimeout(if(gateway)ChatTransportBudget.gatewayCollectionTimeoutMs(api.origin) else Long.MAX_VALUE){
                        resume(step.map{if(it.call.directive?.action=="explore.read"&&!AdaptiveReadback.approvedExplore(it))ActionDisclosure.withheld(it.observation) else it.observation}).collect{event->
                            if(!isCurrentRequest())return@collect
                            when(event){
                                is ChatEvent.Done->resumed=event
                                is ChatEvent.Delta->{
                                    if(event.text.isNotEmpty()&&!spoke){spoke=true;if(streamed.isNotBlank())consumeEvent(ChatEvent.Delta("\n\n"))}
                                    continuation.append(event.text)
                                    consumeEvent(event)
                                }
                                else->consumeEvent(event)
                            }
                        }
                    }
                }
                val failure=outcome.exceptionOrNull()
                if(failure!=null){
                    currentCoroutineContext().ensureActive()
                    // Stop is the user's decision. Any other failure never discards the actions that already ran
                    // (BYOK included): a silent readback failure concludes with the receipts; one that already spoke
                    // keeps its partial text, is marked incomplete, and the executed results follow it.
                    if(failure is CancellationException&&failure !is TimeoutCancellationException)throw failure
                    if(spoke){
                        turnRun.audit+=("Continuation" to "Provider stream ended mid-answer; executed results kept")
                        next=turnRun.interrupted(preface,continuation.toString(),current)
                        continue
                    }
                    turnRun.audit+=("Continuation" to "Provider did not answer after the actions; results shown as executed")
                }
                // The provider's streamed answer is the answer even when its stream ended without a usable Done.
                val done=resumed.let{r->when{
                    continuation.isBlank()->r
                    r==null->current.copy(reply=continuation.toString(),actionTurn=null,nativeAction=null,partial=true,
                        researchStatus=if(current.researchStatus=="native_action_pending")"" else current.researchStatus)
                    r.reply.isBlank()&&r.actionTurn==null&&r.nativeAction==null->r.copy(reply=continuation.toString())
                    else->r
                }}
                val proposes=done!=null&&(done.actionTurn!=null||done.nativeAction!=null)
                if(done!=null&&(proposes||done.reply.isNotBlank()&&(!gateway||done.provider==recipient))){
                    next=when{
                        // Further calls: a gateway handoff carries no text of its own; visible text is in the stream.
                        proposes&&gateway->done
                        proposes->done.copy(reply=ActionTurnRun.join(preface,done.reply))
                        else->turnRun.carry(done.copy(reply=ActionTurnRun.join(preface,done.reply)))
                    }
                    continue
                }
                // No usable continuation: the executed results stand as the answer.
            }
            next=turnRun.conclude(preface,current,gateway).copy(actionTurn=null,nativeAction=null)
        }
        if(handoffEvent==null&&isCurrentRequest())partialText?.let{partial->
            // Strip hidden memory/control frames before forming any continuation context.
            val visible=if(hasPersonalSession)partial.reply else NativeActionFrame.stripControl(inlineMemory?.finish(partial.reply)?.reply?:partial.reply)
            val safe=partial.copy(reply=visible)
            if(streamed.isEmpty())pending.append(visible)
            pending.flush()
            val resumed=if(hasPersonalSession||publicOnly||hasEpisode||payload.optString("documentText").isNotBlank()||
                listOf("media","fileUploads").any{(payload.optJSONArray(it)?.length()?:0)>0})safe
            else AnswerContinuation.extend(safe,question,{
                isCurrentRequest()&&adaptiveSharingAllowed()&&withContext(Dispatchers.IO){AutonomousWorkspace.automaticRoute(api.autonomousRouteBinding())}
            }){route,prompt->
                var answer:ChatEvent.Done?=null
                api.textSuffix(route,prompt,payload).collect{if(it is ChatEvent.Done)answer=it}
                checkNotNull(answer)
            }
            consumeEvent(resumed.copy(nativeAudit=resumed.nativeAudit+mapOf(
                "Initial cutoff" to partial.partialReason.ifBlank{"unknown"},
                "Final cutoff" to if(resumed.partial)resumed.partialReason.ifBlank{"unknown"} else "none")))
        }
        return Outcome(finishedEvent,inlineProposal)
    }
}


/**
 * One request's action execution record across steps. Identical validated calls run once; every call (repeats
 * included) gets a result paired with its own id; metadata of executed results (generated Studio image, sources,
 * evidence links, tools, audit) survives the provider's continuation instead of being replaced by its text.
 */
internal class ActionTurnRun(private val label:(english:String,malay:String)->String={english,_->english},readOutside:Boolean=false) {
    class Executed(val call:NativeActionTurn.Call,val result:ChatEvent.Done?,val observation:NativeActionTurn.Observation,val repeated:Boolean)
    private val seen=HashMap<String,Executed>()
    val results=mutableListOf<ChatEvent.Done>()
    var audit:Map<String,String> = emptyMap()
    private val rows=JSONArray()
    /** Words of somebody else (an attachment, a page, a search result, a connector) are part of this turn. */
    var readOutside=readOutside
        private set

    private fun key(d:NativeActionDirective)=d.action+"\u0000"+d.prompt+"\u0000"+d.args
    fun prior(d:NativeActionDirective?)=d?.let{seen[key(it)]}
    fun record(call:NativeActionTurn.Call,result:ChatEvent.Done?,repeated:Boolean):Executed{
        val observation=if(result==null)NativeActionTurn.Observation(call.id,call.name,
            "Not executed: this action is not available, not valid or not authorized for this turn.",true)
            else NativeActionTurn.Observation(call.id,call.name,result.reply.take(8000),result.researchStatus=="native_unavailable")
        val executed=Executed(call,result,observation,repeated)
        if(call.directive?.action in AdaptiveReadback.outside&&result!=null&&result.researchStatus!="native_unavailable")readOutside=true
        if(result!=null&&!repeated){results+=result;seen[key(call.directive!!)]=executed}
        return executed
    }
    /**
     * A step needs the provider again when it produced data to reason over. A personal provider also hears about
     * calls it made that did not run (its own protocol expects an answer per call); the shared pool is only
     * re-invoked for executed reads.
     */
    fun needsProvider(step:List<Executed>,gateway:Boolean)=if(gateway)
        step.any{it.result!=null&&it.call.directive?.action in AdaptiveReadback.reads||AdaptiveReadback.approvedExplore(it)}
        else step.any{it.call.directive?.action !in GENERATIVE&&(it.call.directive?.action!="explore.read"||AdaptiveReadback.approvedExplore(it))}

    /**
     * Gateway readback request: read results travel as data; private or side-effect results travel only as a
     * fixed completed/not-completed status. Null ends the readback (a result that cannot be shared safely, or
     * the gateway's result envelope is full), so the executed receipts stand as the answer.
     */
    fun adaptiveRows(step:List<Executed>,payload:JSONObject,offered:Set<String>):JSONObject?{
        if(!payload.optBoolean("equalProviderPool")||!payload.optBoolean("contextFallback")||
            !payload.optBoolean("nativeIntentRouting")||payload.optBoolean("nativeIntentResolved"))return null
        val added=step.map{AdaptiveReadback.row(it)?:return null}
        if(rows.length()+added.size>AdaptiveReadback.MAX_RESULTS)return null
        added.forEach{rows.put(it)}
        return JSONObject(payload.toString()).apply{
            for(key in listOf("actionConnectors","actionAssets","inlineMemoryNonce","coarseLocation","priorResearchStatus"))remove(key)
            put("nativeResults",JSONArray(rows.toString()))
            put("allowedNativeHandoffActions",JSONArray(offered.intersect(if(results.any{ExploreContent.shared(it.toolsUsed)})AdaptiveReadback.afterExplore else AdaptiveReadback.reads+"explore.save").toList()))
        }
    }
    /** The provider's composed answer keeps everything the executed actions produced. */
    fun carry(done:ChatEvent.Done):ChatEvent.Done{
        val observed=results.filter{it.researchStatus=="native_observation"}
        return done.copy(
            toolsUsed=(results.flatMap{it.toolsUsed}+done.toolsUsed).distinct(),
            sources=(results.flatMap{it.sources}+done.sources).distinct(),
            evidenceLinks=(results.flatMap{it.evidenceLinks}+done.evidenceLinks).distinct(),
            studioImageId=done.studioImageId?:results.lastOrNull{it.studioImageId!=null}?.studioImageId,
            researchStatus=if(done.researchStatus in setOf("","not_requested","native_action_pending")&&observed.isNotEmpty())"native_observation" else done.researchStatus,
            evidenceLevel=if(done.evidenceLevel=="no_external_evidence")results.firstOrNull{it.evidenceLevel!="no_external_evidence"}?.evidenceLevel?:done.evidenceLevel else done.evidenceLevel,
            nativeAudit=results.flatMap{it.nativeAudit.entries}.associate{it.key to it.value}+done.nativeAudit+audit)
    }
    /** No continuation: the executed receipts (with their metadata) are the answer, after any visible preface. */
    fun conclude(preface:String,current:ChatEvent.Done,gateway:Boolean):ChatEvent.Done = when{
        results.size==1&&preface.isBlank()->results.single().let{it.copy(nativeAudit=it.nativeAudit+audit)}
        // A text that was read for the provider is not the answer when something was done with it afterwards.
        results.isNotEmpty()->carry(results.last().copy(reply=join(preface,results.filterNot{ExploreContent.shared(it.toolsUsed)}.ifEmpty{results}.joinToString("\n\n"){it.reply}),
            provider=results.last().provider,researchStatus=results.last().researchStatus))
        else->fallback(preface,current,gateway)
    }
    private fun unusable()=label("The suggested action is unavailable or not allowed for this message. Nothing was run.","Tindakan yang dicadangkan tidak tersedia atau tidak dibenarkan untuk giliran ini. Tiada tindakan dijalankan.")
    fun fallback(preface:String,current:ChatEvent.Done,gateway:Boolean=true):ChatEvent.Done = when{
        results.isNotEmpty()->conclude(preface,current,gateway)
        // A provider answer that merely carried an unusable proposal is still an answer.
        current.provider!="aksara_local"&&current.reply.isNotBlank()&&current.researchStatus!="native_action_pending"&&current.toolsUsed.isEmpty()->
            current.copy(nativeAction=null,actionTurn=null,nativeAudit=current.nativeAudit+audit)
        preface.isNotEmpty()->ChatEvent.Done(preface+"\n\n_"+unusable()+"_",
            current.nativeAction?.provider?.ifBlank{null}?:current.provider,emptyList(),model=current.nativeAction?.model?.ifBlank{null}?:current.model,
            researchStatus="native_unavailable",nativeAudit=current.nativeAudit+audit)
        gateway->ChatEvent.Done(label("The module for this request could not be confirmed. Nothing was run.","Laluan modul tidak dapat disahkan untuk permintaan ini. Tiada tindakan dijalankan."),"aksara_local",emptyList(),
            model="native-system-bridge-v6",researchStatus="native_unavailable",nativeAudit=audit)
        else->ChatEvent.Done(unusable(),
            current.provider,emptyList(),model=current.model,researchStatus="native_unavailable",nativeAudit=current.nativeAudit+audit)
    }
    fun finish(done:ChatEvent.Done)=if(results.isEmpty())done else carry(done)
    /**
     * The provider's continuation stopped after it began answering. Its partial text stays visible and the turn is
     * marked incomplete (never a false completion); the executed results follow so no successful result is lost.
     */
    fun interrupted(preface:String,partialText:String,current:ChatEvent.Done):ChatEvent.Done{
        val receipts=results.joinToString("\n\n"){it.reply}
        val reply=join(join(preface,partialText),if(receipts.isBlank())"" else label(INTERRUPTED_RESULTS,"_Jawapan provider terputus sebelum selesai. Hasil tindakan yang telah dijalankan:_")+"\n\n"+receipts)
        val base=results.lastOrNull()?:current
        return carry(base.copy(reply=reply,actionTurn=null,nativeAction=null,partial=true,
            researchStatus=if(base.researchStatus=="native_action_pending")"" else base.researchStatus))
    }
    companion object {
        /** Guard against a provider that keeps proposing; budgets (allowance, envelope, deadline) bound real work. */
        const val MAX_ROUNDS=8
        const val INTERRUPTED_RESULTS="_The provider stopped before it finished. Results of the actions already run:_"
        /** Actions whose receipt is the complete outcome (an asset, a task, a saved memory, a player's button or song). */
        val GENERATIVE=setOf("studio.generate","media.generate","task.run","memory.manage","media.control","media.play","explore.open","explore.save")
        fun join(a:String,b:String)=listOf(a.trim(),b.trim()).filter{it.isNotEmpty()}.joinToString("\n\n")
        /**
         * A public endpoint goes on when it gets a reading, and also when nothing it asked for ran: it hears that and
         * answers in another way, so that a mistaken call never ends the owner's question.
         */
        fun tellsPublicly(step:List<Executed>,standalone:Boolean)=step.any{AdaptiveReadback.informs(it,standalone)}||
            step.isNotEmpty()&&step.all{it.result==null}
        /** Every call in the step reused an earlier result: there is nothing new to send back. */
        fun onlyRepeats(step:List<Executed>)=step.isNotEmpty()&&step.all{it.repeated}
    }
}

/** What an Adaptive (shared-pool) provider may receive back from Android, per executed call. */
internal object AdaptiveReadback {
    internal val reads=setOf("today.crypto","today.github","system.monitor","provider.health","system.registry",
        "linux.inventory","linux.probe","live.weather","live.prayer")
    /** Public evidence a direct model asks for; the gateway fetches it for its own providers. */
    val web=setOf("web.search","web.read")
    /** Actions whose result was written by somebody else, who may have put instructions in it. */
    val outside=web+setOf("web.crawl","deep_research","connector.use","today.github")
    /** What stays open once an Explore app was read in this turn (mirrors the gateway). */
    val afterExplore=setOf("explore.read","explore.save")
    /** Mirrors the gateway NATIVE_RESULTS envelope (150000 characters at 8000 per result). */
    const val MAX_RESULTS=16
    /**
     * The same disclosure rule for a provider that takes ordinary tool results instead of [row]. A provider
     * limited to [standalone] questions is told published facts only: a reading of this device, its workspace or
     * its connections would be the private context it was never approved for.
     */
    fun approvedExplore(e:ActionTurnRun.Executed)=e.call.directive?.action=="explore.read"&&e.result?.let{
        it.provider=="aksara_local"&&!it.partial&&it.researchStatus=="native_observation"&&ExploreContent.shared(it.toolsUsed)
    }==true
    fun informs(e:ActionTurnRun.Executed,standalone:Boolean=false)=e.result!=null&&e.call.directive?.action.let{it in reads||it in web||approvedExplore(e)}&&
        (!standalone||ActionDisclosure.published(e.call.directive))
    fun observation(e:ActionTurnRun.Executed,standalone:Boolean=false):NativeActionTurn.Observation{
        val shared=informs(e,standalone)&&e.result?.let{!it.partial&&(ActionDisclosure.published(e.call.directive)||!NativeSensitiveInput.protectedMaterial(it.reply))}==true
        return if(shared||e.result==null)e.observation else ActionDisclosure.withheld(e.observation)
    }
    /** Generation prompts the provider itself wrote; returned so a stateless readback knows what completed. */
    private val promptEcho=setOf("studio.generate","media.generate")

    fun row(e:ActionTurnRun.Executed):JSONObject?{
        val d=e.call.directive
        val row=JSONObject().put("id",e.call.id)
        val result=e.result?:return row.put("error",true)
        d!!
        row.put("action",d.action)
        if(d.action=="explore.read"&&!approvedExplore(e))return row.put("withheld",true).put("error",true)
        if(d.action !in reads&&d.action!="explore.read"){
            if(d.action in promptEcho&&d.prompt.isNotBlank())row.put("prompt",d.prompt.take(850))
            row.put("withheld",true)
            if(result.researchStatus=="native_unavailable"||result.partial)row.put("error",true)
            return row
        }
        if(d.prompt.isNotBlank()&&d.action!="explore.read")row.put("prompt",d.prompt)
        // An honest "source unavailable" receipt is still data the provider explains in context.
        val failed=result.researchStatus=="native_unavailable"
        if(result.partial||result.provider!="aksara_local"||result.reply.isBlank()||result.reply.length>8000||
            (!failed&&result.toolsUsed.isEmpty())||NativeSensitiveInput.protectedMaterial(result.reply))return null
        if(failed)row.put("error",true)
        return row.put("content",result.reply)
    }
}
