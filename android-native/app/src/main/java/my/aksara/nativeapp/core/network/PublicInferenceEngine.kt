package my.aksara.nativeapp.core.network

import android.content.Context
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject

/** Live model lists with stale tolerance: reading never waits, refreshing never runs twice at once. */
internal class PublicModelDirectory(
    private val fetch:suspend (PublicProviderCatalog.Provider)->List<PublicProviderCatalog.Model>,
    private val scope:CoroutineScope,
    private val now:()->Long={System.currentTimeMillis()},
    private val save:(String,String)->Unit={_,_->},
    restored:(String)->String?={null}
){
    private class Entry(val at:Long,val models:List<PublicProviderCatalog.Model>)
    private val entries=ConcurrentHashMap<String,Entry>()
    private val attempts=ConcurrentHashMap<String,Long>()
    private val jobs=HashMap<String,Job>()
    init{
        PublicProviderCatalog.providers.forEach{p->runCatching{
            val row=JSONObject(restored(p.id)?:return@forEach)
            val rows=row.getJSONArray("models")
            entries[p.id]=Entry(row.optLong("at").coerceAtMost(now()),(0 until rows.length()).mapNotNull{rows.optJSONObject(it)?.let(PublicProviderCatalog.Model::fromJson)})
        }}
    }
    /** The live list with documented facts filled in, or the documented starting models before the first read. */
    fun models(provider:PublicProviderCatalog.Provider):List<PublicProviderCatalog.Model>{
        val live=entries[provider.id]?.models.orEmpty()
        if(live.isEmpty())return provider.seeds
        return live.map{m->provider.seeds.firstOrNull{it.id==m.id}?.let{seed->m.copy(contextTokens=m.contextTokens?:seed.contextTokens,
            outputTokens=m.outputTokens?:seed.outputTokens,tools=m.tools?:seed.tools,reasoning=m.reasoning?:seed.reasoning)}?:m}
    }
    fun count(id:String):Int?=entries[id]?.models?.size
    private fun stale(provider:PublicProviderCatalog.Provider)=now()-(entries[provider.id]?.at?:Long.MIN_VALUE/2)>=provider.catalogTtlMs
    /** Refresh in the background when due. A failed read keeps the last list and is retried later. */
    fun refresh(provider:PublicProviderCatalog.Provider,force:Boolean=false):Job? = synchronized(jobs){
        jobs[provider.id]?.takeIf{it.isActive}?.let{return it}
        if(!force&&(!stale(provider)||now()-(attempts[provider.id]?:Long.MIN_VALUE/2)<RETRY_MS))return null
        attempts[provider.id]=now()
        scope.launch{
            try{
                val models=fetch(provider)
                if(models.isNotEmpty()){
                    val at=now()
                    entries[provider.id]=Entry(at,models)
                    runCatching{save(provider.id,JSONObject().put("at",at).put("models",JSONArray().also{a->models.forEach{a.put(it.toJson())}}).toString())}
                }
            }catch(e:CancellationException){throw e}catch(_:Exception){}
        }.also{jobs[provider.id]=it}
    }
    private companion object{const val RETRY_MS=10*60_000L}
}

/**
 * One Adaptive answer across two transports: the Native Gateway and the public endpoints this device can ask
 * directly. Choosing is arithmetic over local measurements, so it costs no request of its own; the gateway is a
 * candidate like any other and is never asked which route to use.
 */
internal class PublicInferenceEngine(
    private val identity:(JSONObject,String,NativeActionFrame?,List<String>,Boolean)->String,
    internal val health:PublicProviderHealth,
    private val directory:PublicModelDirectory,
    private val wire:PublicInferenceWire,
    private val approved:(String)->Boolean,
    private val monotonicMs:()->Long={System.nanoTime()/1_000_000L}
){
    /** What one request needs from a model, derived from its structure and never from its wording. */
    private class Needs(
        val prepared:JSONObject,val turns:JSONArray,val actions:List<String>,val assets:List<Pair<String,String>>,
        val connectors:List<Pair<String,String>>,val images:List<PersonalInferenceWire.ImageInput>,
        val contextual:Boolean,val reasoning:Boolean,val turnChars:Int
    )
    private sealed interface Route{
        data object Gateway:Route
        class Direct(val provider:PublicProviderCatalog.Provider,val model:PublicProviderCatalog.Model,val compact:Boolean):Route
    }

    fun approvedIds():List<String> = PublicProviderCatalog.providers.map{it.id}.filter(approved)

    /** Null when this request must stay on the gateway: protected, attachment-bound or specialised work. */
    private fun admit(payload:JSONObject):Needs?{
        val prepared=NativeRequestPolicy.prepare(payload)
        val plan=prepared.getJSONObject("nativePlan")
        if(plan.optString("purpose")!="chat"||!plan.optBoolean("equalProviderPool")||(plan.optJSONArray("providers")?.length()?:0)==0)return null
        if(plan.optBoolean("search")||plan.optBoolean("url")||plan.optBoolean("visionSearch"))return null
        if(listOf("adaptiveTaskInference","nativeSynthesis","nativeIntentOnly","calculatorOnly","cameraVisionSearch","summarize",
                "publicEvidence","maintenancePool","memoryProposalPool").any{prepared.optBoolean(it)})return null
        if(listOf("nativeResults","nativeMcpProtocol","nativeAction","coarseLocation","adaptiveTaskRoute").any{prepared.has(it)&&!prepared.isNull(it)})return null
        if(listOf("episodicContext","nativeIntentImageContext").any{prepared.optString(it).isNotBlank()}||(prepared.optJSONArray("fileUploads")?.length()?:0)>0)return null
        val question=prepared.optString("question")
        if(question.isBlank()||question.trimStart().startsWith("/"))return null
        // Consent to share a conversation is not consent to publish a credential that happens to be in it.
        val shared=listOf("question","memoryNotes","summary","documentText","skillContext").map{prepared.optString(it)}+
            prepared.optJSONArray("history")?.let{h->(0 until h.length()).map{h.optJSONObject(it)?.optString("content").orEmpty()}}.orEmpty()
        if(NativeSensitiveInput.blocksOrdinaryInference(shared.first())||shared.drop(1).any(NativeSensitiveInput::protectedMaterial))return null
        val images=try{PersonalInferenceWire.validatedImages(prepared.optJSONArray("media"))}catch(_:ApiFailure){return null}
        val turns=NativePromptAssembler.turns(prepared)
        val connectors=NativePromptAssembler.actionConnectors(prepared)
        val offered=NativePromptAssembler.offeredActions(prepared).filter{it!="connector.use"||connectors.isNotEmpty()}
        // The gateway searches for its own providers. A direct model asks Android for the same evidence instead.
        val actions=if(offered.isNotEmpty()&&prepared.optBoolean("webSearchEnabled",true))(offered+SEARCH).distinct() else offered
        return Needs(prepared,turns,actions,NativePromptAssembler.actionAssets(prepared),connectors,images,
            plan.optBoolean("private",true),plan.optString("effort")=="high",(0 until turns.length()).sumOf{turns.getJSONObject(it).getString("content").length})
    }

    private fun candidates(needs:Needs,skip:Set<String>):List<Route.Direct> = PublicProviderCatalog.providers.asSequence()
        .filter{approved(it.id)&&(it.conversationContext||!needs.contextual)}
        .mapNotNull{provider->
            directory.models(provider).asSequence().filter{key(provider,it) !in skip&&(needs.images.isEmpty()||it.vision)}
                .mapNotNull{model->fit(provider,model,needs)?.let{compact->Route.Direct(provider,model,compact)}}
                .filter{health.available(provider,it.model.id)!=null}
                .maxWithOrNull(compareBy<Route.Direct>{modelScore(it,needs)*speed(it)}.thenBy{r->provider.seeds.any{it.id==r.model.id}}
                    .thenBy{-health.lastUsed(provider.id,it.model.id)})
        }.toList()
    private fun key(provider:PublicProviderCatalog.Provider,model:PublicProviderCatalog.Model)=provider.id+"\u0000"+model.id

    /** False: the full prompt fits. True: only the compact prompt fits. Null: the model cannot hold the turn. */
    private fun fit(provider:PublicProviderCatalog.Provider,model:PublicProviderCatalog.Model,needs:Needs):Boolean?{
        val window=listOfNotNull(model.contextTokens?.let{it-minOf(it/4,ANSWER_TOKENS)},provider.maxInputTokens).minOrNull()?:return false
        val turn=tokens(needs.turnChars)
        return when{
            turn+tokens(FULL_PROMPT_CHARS)<=window->false
            turn+tokens(COMPACT_PROMPT_CHARS)<=window->true
            else->null
        }
    }
    private fun modelScore(route:Route.Direct,needs:Needs):Double{
        val model=route.model
        var score=1.0
        if(needs.actions.isNotEmpty())score*=when{
            route.compact->0.6
            model.tools==true&&ProviderCompatibility.available(FUNCTIONS,route.provider.id,model.id)->1.0
            else->0.85
        }
        if(needs.reasoning)score*=when(model.reasoning){true->1.0;null->0.9;false->0.8}
        if(route.compact)score*=0.85
        // Small published output allowances cut ordinary answers short.
        model.outputTokens?.let{score*=0.5+0.5*minOf(1.0,it/ANSWER_TOKENS.toDouble())}
        score*=health.available(route.provider,model.id)?.let{0.5+0.5*it}?:0.0
        model.queued?.let{score*=1.0/(1.0+it/20.0)}
        return score
    }
    private fun speed(firstTokenMs:Double)=LATENCY_SCALE_MS/(LATENCY_SCALE_MS+firstTokenMs)
    /** Models of one endpoint differ by tens of seconds, so each is measured; an untried one is expected to be slowish. */
    private fun speed(route:Route.Direct)=speed(health.firstTokenMs(route.provider.id,route.model.id)?:UNTRIED_FIRST_TOKEN_MS)
    private fun measured(route:Route.Direct)=health.reliability(route.provider.id)*speed(route)
    private fun measuredGateway()=health.reliability(PublicProviderHealth.GATEWAY)*speed(health.firstTokenMs(PublicProviderHealth.GATEWAY)?:NEUTRAL_FIRST_TOKEN_MS)

    /**
     * Best route first. A public endpoint leads only after it has answered from this device; until then it can
     * still rescue a request that no proven route could serve.
     */
    private fun next(needs:Needs,skip:Set<String>):Route?{
        val direct=candidates(needs,skip)
        val proven=direct.filter{health.verified(it.provider.id)}
        val gateway=if(PublicProviderHealth.GATEWAY in skip)null else Route.Gateway
        val ranked=proven.map{it to measured(it)*modelScore(it,needs)}
        val best=ranked.maxWithOrNull(compareBy<Pair<Route.Direct,Double>>{it.second}.thenBy{-health.lastUsed(it.first.provider.id,it.first.model.id)})
        if(gateway!=null)return if(best!=null&&best.second>measuredGateway()*(if(gatewayPaused())0.1 else 1.0))best.first else gateway
        return best?.first?:direct.maxByOrNull{measured(it)*modelScore(it,needs)}
    }
    private fun gatewayPaused()=health.view(PublicProviderHealth.GATEWAY).retryAfterSeconds!=null

    /** Answer once. Another route is asked only after a definite refusal, and never after visible text. */
    fun chat(payload:JSONObject,gateway:()->Flow<ChatEvent>):Flow<ChatEvent> = flow{
        val needs=if(approvedIds().isEmpty())null else admit(payload)
        if(needs==null){emitAll(gateway());return@flow}
        approvedIds().forEach{directory.refresh(PublicProviderCatalog.provider(it))}
        val skip=HashSet<String>()
        var refusals=0
        var gatewayFailure:IOException?=null
        var last:IOException?=null
        while(true){
            val route=next(needs,skip)?:break
            var visible=false
            val events=when(route){
                is Route.Gateway->timedGateway(gateway)
                is Route.Direct->turn(route,needs,refusals>0)
            }
            try{
                events.collect{event->
                    if(event is ChatEvent.Done||event is ChatEvent.Delta&&event.text.isNotEmpty())visible=true
                    emit(if(event is ChatEvent.Done&&refusals>0&&route is Route.Gateway)event.copy(nativeAudit=event.nativeAudit+("Fallback used" to "true")) else event)
                }
                return@flow
            }catch(e:IOException){
                currentCoroutineContext().ensureActive()
                if(visible||!refused(e))throw e
                last=e
                when(route){
                    is Route.Gateway->{gatewayFailure=e;skip+=PublicProviderHealth.GATEWAY}
                    is Route.Direct->skip+=key(route.provider,route.model)
                }
            }
            if(++refusals>=MAX_ROUTES)break
        }
        throw gatewayFailure?:(last as? RouteRefused)?.let{ApiFailure(it.status?:503,"No eligible Adaptive route could answer right now. Your message is kept; tap Retry.",it.retryAfterSeconds?.toString())}
            ?:last?:ApiFailure(503,"No eligible Adaptive route is available right now.")
    }
    /** Whether the gateway or a public endpoint certainly produced no answer. */
    private fun refused(e:IOException):Boolean=when(e){
        is RouteRefused->true
        is ApiFailure->!e.accepted&&e.status in setOf(401,402,403,404,408,425,429,500,502,503,504)
        else->BackendNetworkErrors.neverConnected(e)
    }
    private fun timedGateway(gateway:()->Flow<ChatEvent>):Flow<ChatEvent> = flow{
        val started=monotonicMs()
        var first:Long?=null
        try{
            gateway().collect{event->
                if(first==null&&(event is ChatEvent.Done||event is ChatEvent.Delta&&event.text.isNotEmpty()))first=monotonicMs()-started
                if(event is ChatEvent.Done&&!event.partial&&event.researchStatus!="native_unavailable")
                    health.success(PublicProviderHealth.GATEWAY,event.model.takeIf(PersonalProviderCatalog::validModel).orEmpty(),first?:0)
                emit(event)
            }
        }catch(e:IOException){
            health.failure(PublicProviderHealth.GATEWAY,"",(e as? ApiFailure)?.status,if(e is ApiFailure)"http_"+e.status else "unreachable",ChatFailurePolicy.retrySeconds((e as? ApiFailure)?.retryAfter))
            throw e
        }
    }

    private fun turn(route:Route.Direct,needs:Needs,fallback:Boolean):Flow<ChatEvent> = flow{
        var functions=!route.compact&&route.model.tools==true&&ProviderCompatibility.available(FUNCTIONS,route.provider.id,route.model.id)
        while(true){
            val negotiable=functions&&needs.actions.isNotEmpty()
            try{
                ask(route,needs,functions,fallback).collect{emit(it)}
                if(!functions&&route.model.tools==true&&!route.compact&&needs.actions.isNotEmpty())ProviderCompatibility.markUnsupported(FUNCTIONS,route.provider.id,route.model.id)
                return@flow
            }catch(e:RouteRefused){
                // The endpoint rejected the request shape before running it: the same turn without functions.
                if(e.status!=400||!negotiable)throw e
                functions=false
            }
        }
    }
    private fun ask(route:Route.Direct,needs:Needs,functions:Boolean,fallback:Boolean):Flow<ChatEvent>{
        val provider=route.provider
        val actions=if(route.compact)emptyList() else needs.actions
        val connectors=if(provider.conversationContext)needs.connectors else emptyList()
        val assets=if(provider.conversationContext)needs.assets else emptyList()
        val offered=actions.filter{it!="connector.use"||connectors.isNotEmpty()}
        val native=if(functions)offered else emptyList()
        val frame=if(offered.isNotEmpty()&&native.isEmpty())NativeActionFrame(offered,assets=assets,connectors=connectors) else null
        val system=identity(needs.prepared,"Answered through a public model endpoint contacted directly by this device.",frame,native,!route.compact)
        val request=wire.request(provider,route.model,system,needs.turns,needs.images,native,assets,connectors)
        if((request.body?.contentLength()?:0)>provider.maxBodyBytes)return flow{throw RouteRefused(413,"too_large")}
        val conversation=Conversation(route,offered,fallback,needs)
        val events=exchange(route,request,tentative=native.isNotEmpty()){conversation.done(it,request)}
        return if(frame==null)events else NativeTurnProtocol.filtered(events,frame){conversation.framed(frame,it,request)}
    }
    /**
     * One accounted HTTP exchange: allowance, timing, health and guaranteed release. A rejected shape of a
     * [tentative] request says something about functions, not about the model, which is asked again without them.
     */
    private fun exchange(route:Route.Direct,request:okhttp3.Request,tentative:Boolean=false,done:(PublicInferenceWire.Turn)->ChatEvent.Done):Flow<ChatEvent> = flow{
        val id=route.provider.id
        if(!health.acquire(route.provider,route.model.id)){
            // A follow-up can arrive inside a one-second pacing window; waiting it out keeps the conversation.
            route.provider.limits.minOfOrNull{it.windowMs}?.takeIf{it<=PACING_MS}?.let{kotlinx.coroutines.delay(it)}
            if(!health.acquire(route.provider,route.model.id))throw RouteRefused(429,"local_allowance")
        }
        val started=monotonicMs()
        var first:Long?=null
        var spentFor:Long?=null
        try{
            wire.stream(route.provider,request){turn->spentFor=turn.spentForSeconds;done(turn)}.collect{event->
                if(first==null&&(event is ChatEvent.Done||event is ChatEvent.Delta&&event.text.isNotEmpty()))first=monotonicMs()-started
                if(event is ChatEvent.Done){
                    health.success(id,route.model.id,first?:0)
                    spentFor?.let{health.spent(id,route.model.id,it)}
                }
                emit(event)
            }
        }catch(e:RouteRefused){
            if(!(tentative&&e.status==400))health.failure(id,route.model.id,e.status,e.reason,e.retryAfterSeconds)
            if(e.status in setOf(402,404,410))directory.refresh(route.provider,force=true)
            throw e
        }catch(e:IOException){
            currentCoroutineContext().ensureActive()
            health.failure(id,route.model.id,null,if(e is java.net.SocketTimeoutException)"timeout" else "interrupted")
            throw if(e is java.net.SocketTimeoutException)IOException("The provider did not answer in time. The request is not repeated automatically; tap Retry.",e) else e
        }finally{health.release(id)}
    }

    /** One provider conversation. Results of actions go back to the same model only, a bounded number of times. */
    private inner class Conversation(private val route:Route.Direct,private val offered:List<String>,private val fallback:Boolean,private val needs:Needs){
        private val rounds=AtomicInteger()
        fun done(turn:PublicInferenceWire.Turn,request:okhttp3.Request):ChatEvent.Done{
            val result=ChatEvent.Done(if(turn.truncated)turn.text+"\n\n[Provider output limit reached.]" else turn.text,route.provider.id,emptyList(),
                model=turn.model.ifBlank{route.model.id}.take(100),usage=turn.usage,researchStatus="not_requested",direct=true,
                nativeAudit=mapOf("Access mode" to "Adaptive","Transport" to "Direct public endpoint","Requested model" to route.model.id,
                    "Fallback used" to fallback.toString(),"Routing admission" to when{
                        needs.images.isNotEmpty()->"consented_image"
                        needs.prepared.optString("documentText").isNotBlank()->"consented_document"
                        needs.contextual->"consented_context"
                        else->"standalone"
                    }))
            if(turn.tools.calls.isEmpty())return result
            val replay=turn.tools.assistantReplay(turn.text)
            return NativeTurnProtocol.called(result,turn.tools,turn.text,offered,route.provider.id,
                if(rounds.get()<MAX_CONTINUATIONS)({observations->continued(request,replay,observations)}) else null)
        }
        private fun continued(previous:okhttp3.Request,replay:JSONObject,observations:List<NativeActionTurn.Observation>):Flow<ChatEvent>{
            val last=rounds.incrementAndGet()>=MAX_CONTINUATIONS
            val request=wire.continued(previous,replay,observations,last)
            return exchange(route,request){done(it,request)}
        }
        fun framed(frame:NativeActionFrame,result:ChatEvent.Done,request:okhttp3.Request):ChatEvent.Done=
            NativeTurnProtocol.framed(frame,result,route.provider.id){visible,directive->
                if(rounds.get()<MAX_CONTINUATIONS)({observations->continuedText(request,visible,directive,observations,frame)}) else null}
        private fun continuedText(previous:okhttp3.Request,visible:String,directive:NativeActionDirective,observations:List<NativeActionTurn.Observation>,frame:NativeActionFrame):Flow<ChatEvent>{
            val next=if(rounds.incrementAndGet()<MAX_CONTINUATIONS)frame.next() else null
            val request=wire.continuedText(previous,visible.ifBlank{"Requesting Aksara action "+directive.action+"."},NativeTurnProtocol.resultsTurn(directive,observations,next))
            return NativeTurnProtocol.filtered(exchange(route,request){done(it,request)},next?:NativeActionFrame(emptyList())){result->
                if(next!=null)framed(next,result,request) else result.copy(reply=NativeActionFrame.stripControl(result.reply))}
        }
    }

    /**
     * Ask one approved endpoint a fixed synthetic question. This is the only way a route is reported as working
     * without an actual conversation, and it carries nothing of the owner's.
     */
    suspend fun probe(id:String):PublicProviderHealth.View{
        val provider=PublicProviderCatalog.provider(id)
        require(approved(id)){"Provider is not approved."}
        directory.refresh(provider)?.join()
        val model=directory.models(provider).filter{health.available(provider,it.id)!=null}
            .maxWithOrNull(compareBy<PublicProviderCatalog.Model>{m->provider.seeds.any{it.id==m.id}}.thenBy{-(it.queued?:0)}.thenBy{-health.lastUsed(id,it.id)})
            ?:return health.view(id)
        val turns=JSONArray().put(JSONObject().put("role","user").put("content",PROBE_QUESTION))
        try{
            exchange(Route.Direct(provider,model,true),wire.request(provider,model,"Reply briefly.",turns,outputTokens=PROBE_TOKENS)){turn->
                ChatEvent.Done(turn.text,id,emptyList(),model=turn.model.ifBlank{model.id},usage=turn.usage,direct=true)}.toList()
        }catch(e:CancellationException){throw e}catch(_:IOException){}
        return health.view(id)
    }
    /** Background readiness for approved endpoints: due catalogues, and one probe for those never tried. */
    suspend fun prepare(){
        approvedIds().forEach{id->
            directory.refresh(PublicProviderCatalog.provider(id))
            if(!health.observed(id))probe(id)
        }
    }
    fun modelCount(id:String):Int?=directory.count(id)
    fun currentModel(id:String):String=health.view(id).model.ifBlank{directory.models(PublicProviderCatalog.provider(id)).firstOrNull()?.id.orEmpty()}

    companion object {
        private const val FUNCTIONS="functions"
        private const val SEARCH="web.search"
        /** Routes one question may try in total, the gateway included. */
        const val MAX_ROUTES=4
        const val MAX_CONTINUATIONS=4
        private const val PACING_MS=1_000L
        private const val ANSWER_TOKENS=2_048
        private const val FULL_PROMPT_CHARS=19_000
        private const val COMPACT_PROMPT_CHARS=10_500
        private const val LATENCY_SCALE_MS=4_000.0
        private const val NEUTRAL_FIRST_TOKEN_MS=2_500.0
        private const val UNTRIED_FIRST_TOKEN_MS=8_000.0
        internal const val PROBE_QUESTION="What is 7 plus 5? Reply with the number only."
        private const val PROBE_TOKENS=512
        /** Mixed Malay and English averages above three characters per token on current tokenizers. */
        private fun tokens(chars:Int)=(chars+2)/3

        @Volatile private var shared:PublicInferenceEngine?=null
        /** One accounting of allowances per process: two instances would each believe a quota is unspent. */
        fun shared(context:Context,approved:(String)->Boolean):PublicInferenceEngine=shared?:synchronized(this){shared?:create(context.applicationContext,approved).also{shared=it}}
        private fun create(app:Context,approved:(String)->Boolean):PublicInferenceEngine{
            val prefs=app.getSharedPreferences("aksara_public_inference_v1",Context.MODE_PRIVATE)
            val brain by lazy{AksaraBrain.load(app)}
            ProviderCompatibility.init(app)
            val wire=PublicInferenceWire()
            return PublicInferenceEngine(
                identity={prepared,notice,frame,actions,knowledge->NativePromptAssembler.system(brain,prepared,notice,frame,actions,knowledge=knowledge)},
                health=PublicProviderHealth(save={prefs.edit().putString("health",it).apply()},restored=prefs.getString("health",null)),
                directory=PublicModelDirectory(wire::models,CoroutineScope(SupervisorJob()+Dispatchers.IO),
                    save={id,row->prefs.edit().putString("models."+id,row).apply()},restored={prefs.getString("models."+it,null)}),
                wire=wire,approved=approved)
        }
    }
}
