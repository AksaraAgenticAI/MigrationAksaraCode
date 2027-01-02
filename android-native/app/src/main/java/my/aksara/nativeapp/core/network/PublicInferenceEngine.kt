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
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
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
            outputTokens=m.outputTokens?:seed.outputTokens,tools=m.tools?:seed.tools,vision=m.vision||seed.vision,reasoning=m.reasoning?:seed.reasoning)}?:m}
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

/** The owner no longer allows this transmission. Nothing was sent, and it says nothing about the endpoint. */
internal class SharingWithdrawn:RouteRefused(403,"sharing_withdrawn")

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
    private val providers:List<PublicProviderCatalog.Provider> = PublicProviderCatalog.providers,
    private val monotonicMs:()->Long={System.nanoTime()/1_000_000L},
    /** Whether the owner still shares remembered conversation with Adaptive. */
    private val sharing:()->Boolean={true},
    /** The owner's own ratings of a model: useful and not useful. */
    private val ratings:(String,String)->Pair<Int,Int> = {_,_->0 to 0},
    private val clock:()->Long={System.currentTimeMillis()},
    internal val gatewayRoutes:GatewayRouteMemory?=null,
    /** Whether the paid main provider, which only the gateway can ask, can answer now. */
    private val mainProvider:()->Boolean={gatewayRoutes?.mainAvailable()==true},
    private val firstSignMs:Long=FIRST_SIGN_MS
){
    /** What one request needs from a model, derived from its structure and never from its wording. */
    private class Needs(
        val prepared:JSONObject,val turns:JSONArray,val actions:List<String>,val assets:List<Pair<String,String>>,
        val connectors:List<Pair<String,String>>,val images:List<PersonalInferenceWire.ImageInput>,
        /** The owner's material of any kind. It never reaches an endpoint limited to standalone questions. */
        val contextual:Boolean,
        /** Conversation the device kept, which the owner can stop sharing at any moment. */
        val remembered:Boolean,
        val effort:String,val structured:Boolean,val work:PublicInferenceAdmission.Work,
        /** The public model this task started on. */
        val task:TaskInferenceRoute?,
        /** The task already has a model. Without [task] that is the main provider, which only the gateway can ask. */
        val bound:Boolean,val turnChars:Int
    ){
        val reasoning get()=effort=="high"
        /** Work that must finish on one model, or that nobody is waiting for, does not spend a small public allowance. */
        val rescueOnly get()=work==PublicInferenceAdmission.Work.TASK||work==PublicInferenceAdmission.Work.MAINTENANCE
        val compact get()=work==PublicInferenceAdmission.Work.MAINTENANCE
    }
    private sealed interface Route{
        data object Gateway:Route
        class Direct(val provider:PublicProviderCatalog.Provider,val model:PublicProviderCatalog.Model,val compact:Boolean):Route
    }

    /** Null when this request must stay on the gateway; [PublicInferenceAdmission] names the reason. */
    private fun admit(payload:JSONObject):Needs?{
        val prepared=NativeRequestPolicy.prepare(payload)
        if(PublicInferenceAdmission.gatewayOnly(prepared)!=null)return null
        val work=PublicInferenceAdmission.work(prepared)
        val plan=prepared.getJSONObject("nativePlan")
        val images=try{PersonalInferenceWire.validatedImages(prepared.optJSONArray("media"))}catch(_:ApiFailure){return null}
        val turns=NativePromptAssembler.turns(prepared)
        val connectors=NativePromptAssembler.actionConnectors(prepared)
        val offered=NativePromptAssembler.offeredActions(prepared).filter{it!="connector.use"||connectors.isNotEmpty()}
        // The gateway searches for its own providers. A direct model asks Android for the same evidence instead.
        // An attached picture or document does not take the web away from the question about it.
        val attached=images.isNotEmpty()||prepared.optString("documentText").isNotBlank()
        val search=prepared.optBoolean("webSearchEnabled",true)&&(offered.isNotEmpty()||work==PublicInferenceAdmission.Work.CHAT&&attached||work==PublicInferenceAdmission.Work.TASK&&!prepared.optBoolean("nativeSynthesis"))
        val actions=if(search)(offered+SEARCH+(if(work==PublicInferenceAdmission.Work.CHAT)listOf(READ) else emptyList())).distinct() else offered
        return Needs(prepared,turns,actions,NativePromptAssembler.actionAssets(prepared),connectors,images,
            work!=PublicInferenceAdmission.Work.CHAT||plan.optBoolean("private",true),PublicInferenceAdmission.remembered(prepared),
            plan.optString("effort"),plan.optString("format")=="json",work,PublicInferenceAdmission.taskRoute(prepared)?.takeIf{it.direct},prepared.has("adaptiveTaskRoute"),
            (0 until turns.length()).sumOf{turns.getJSONObject(it).getString("content").length})
    }
    /** Whether this endpoint may receive this request now. Read again right before every transmission. */
    private fun permitted(provider:PublicProviderCatalog.Provider,needs:Needs)=
        (provider.conversationContext||!needs.contextual)&&(!needs.remembered||sharing())

    private fun candidates(needs:Needs,skip:Set<String>):List<Route.Direct> = providers.asSequence()
        .filter{permitted(it,needs)&&(needs.task==null||it.id==needs.task.provider)&&(!needs.rescueOnly||needs.task!=null||it.sustained)}
        .mapNotNull{provider->
            directory.models(provider).asSequence().filter{key(provider,it) !in skip&&(needs.images.isEmpty()||it.vision)}
                .filter{needs.work!=PublicInferenceAdmission.Work.TASK||if(needs.task!=null)it.id==needs.task.model else PublicProviderCatalog.fixedModel(it.id)}
                .mapNotNull{model->fit(provider,model,needs)?.let{compact->Route.Direct(provider,model,compact||needs.compact)}}
                .filter{health.available(provider,it.model.id,needs.images.isNotEmpty())!=null}
                .maxWithOrNull(compareBy<Route.Direct>{modelScore(it,needs)*speed(it,needs)}.thenBy{r->provider.seeds.firstOrNull()?.id==r.model.id}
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
        var score=quality(route.provider.id,model.id,needs)
        if(needs.actions.isNotEmpty())score*=when{
            route.compact->0.6
            model.tools==true&&ProviderCompatibility.available(FUNCTIONS,route.provider.id,model.id)->1.0
            else->0.85
        }
        if(needs.reasoning)score*=when(model.reasoning){true->1.0;null->0.9;false->0.8}
        if(route.compact&&!needs.compact)score*=0.85
        // Small published output allowances cut ordinary answers short.
        model.outputTokens?.let{score*=0.5+0.5*minOf(1.0,it/ANSWER_TOKENS.toDouble())}
        score*=health.available(route.provider,model.id)?.let{0.5+0.5*it}?:0.0
        model.queued?.let{score*=1.0/(1.0+it/20.0)}
        if(model.busy)score*=0.5
        return score
    }
    /**
     * How well answers held up here, weighed by how much thinking the owner asked for: Quick Thinking lets a
     * fast model win, Deep Reasoning hardly does. Gateway and direct routes are weighed the same way.
     */
    private fun quality(id:String,model:String,needs:Needs):Double{
        val (good,bad)=ratings(id,model)
        val value=health.quality(id,model,needs.actions.isNotEmpty(),needs.structured)*(good+3.0)/(good+bad+3.0)
        return Math.pow(value,when(needs.effort){"high"->2.5;"medium"->1.5;else->1.0})
    }
    private fun speed(firstTokenMs:Double,needs:Needs)=Math.pow(LATENCY_SCALE_MS/(LATENCY_SCALE_MS+firstTokenMs),when(needs.effort){"high"->0.35;"medium"->0.7;else->1.0})
    /** Models of one endpoint differ by tens of seconds, so each is measured; an untried one is expected to be like its siblings, or slowish. */
    private fun speed(route:Route.Direct,needs:Needs)=speed(health.expectedFirstTokenMs(route.provider.id,route.model.id,UNTRIED_FIRST_TOKEN_MS)
        ?:health.expectedFirstTokenMs(route.provider.id,null,UNTRIED_FIRST_TOKEN_MS)?.let{it*SIBLING_MARGIN}?:UNTRIED_FIRST_TOKEN_MS,needs)
    private fun measured(route:Route.Direct,needs:Needs)=health.reliability(route.provider.id)*speed(route,needs)
    private fun measuredGateway(needs:Needs)=health.reliability(PublicProviderHealth.GATEWAY)*quality(PublicProviderHealth.GATEWAY,"",needs)*
        speed(health.expectedFirstTokenMs(PublicProviderHealth.GATEWAY,null,NEUTRAL_FIRST_TOKEN_MS)?:NEUTRAL_FIRST_TOKEN_MS,needs)

    /**
     * Best route first. A public endpoint leads only after it has answered from this device; until then it can
     * still rescue a request that no proven route could serve.
     */
    private fun next(needs:Needs,gatewayFirst:Boolean,skip:Set<String>,tried:Set<String>,left:Int,compared:(String)->Unit):Route?{
        // Another model of a refused provider may be asked, but never with an attempt that a provider still waiting for its first needs.
        val direct=candidates(needs,skip).let{all->
            val waiting=all.count{it.provider.id !in tried}+if(PublicProviderHealth.GATEWAY in skip)0 else 1
            if(left>waiting)all else all.filter{it.provider.id !in tried}
        }
        // A task that started on a public model continues there or stops; it never changes model on its own.
        if(needs.task!=null)return direct.firstOrNull()
        val gateway=if(PublicProviderHealth.GATEWAY in skip)null else Route.Gateway
        // It leaves that model only after a refusal of this very step, never because the gateway failed at something else.
        if(needs.bound&&gateway!=null)return gateway
        // The main provider answers behind the gateway, which falls back by itself; this device takes over when the gateway cannot.
        if((gatewayFirst||needs.rescueOnly)&&gateway!=null&&!gatewayPaused())return gateway
        val proven=direct.filter{health.verified(it.provider.id)}
        val paused=gatewayPaused()
        if(proven.isNotEmpty()){
            val ranked=proven.map<Route.Direct,Pair<Route,Double>>{it to measured(it,needs)*modelScore(it,needs)}+
                listOfNotNull(gateway?.takeUnless{paused}?.let{it to measuredGateway(needs)})
            compared(ranked.sortedByDescending{it.second}.take(4).joinToString(" · "){(route,score)->
                val id=if(route is Route.Direct)route.provider.id else PublicProviderHealth.GATEWAY
                id+" "+String.format(java.util.Locale.ROOT,"%.2f",score)+(health.firstTokenMs(id)?.let{String.format(java.util.Locale.ROOT," (%.1f s)",it/1000)}?:"")})
            // Scores this close differ by less than one answer to the next. Among such equals the one asked longest ago
            // goes first, which spreads the free allowances and keeps every measurement current. A clearly better route always wins.
            val equal=ranked.maxOf{it.second}*COMPARABLE
            return ranked.filter{it.second>=equal}.minWithOrNull(compareBy<Pair<Route,Double>>{(route,_)->
                health.askedAt(if(route is Route.Direct)route.provider.id else PublicProviderHealth.GATEWAY)}.thenByDescending{it.second})?.first
        }
        // A gateway that just failed is asked again only when nothing else can take the question.
        return gateway.takeUnless{paused}?:direct.maxByOrNull{measured(it,needs)*modelScore(it,needs)}?:gateway
    }
    private fun gatewayPaused()=health.view(PublicProviderHealth.GATEWAY).retryAfterSeconds!=null

    /** Answer once. Another route is asked only after a definite refusal, and never after visible text. */
    fun chat(payload:JSONObject,gateway:()->Flow<ChatEvent>):Flow<ChatEvent> = flow{
        val needs=admit(payload)
        if(needs==null){
            // The gateway never had a task that started on a public model, so it cannot continue it either.
            if(payload.optJSONObject("adaptiveTaskRoute")?.optBoolean("direct")==true)throw taskUnavailable()
            emitAll(gateway());return@flow
        }
        providers.forEach{directory.refresh(it)}
        val gatewayFirst=mainProvider()
        val skip=HashSet<String>()
        val tried=HashSet<String>()
        var refusals=0
        var directSince:Long?=null
        var refusal:InferenceFailure?=null
        var gatewayFailure:IOException?=null
        var last:IOException?=null
        while(true){
            var compared=""
            val route=next(needs,gatewayFirst,skip,tried,MAX_ROUTES-refusals){compared=it}?:break
            // Said only when another route is really asked; the last refusal ends the answer itself.
            refusal?.let{emit(ChatEvent.Stage("provider_connecting",refused=it))}
            refusal=null
            var visible=false
            val events=when(route){
                is Route.Gateway->timedGateway(gateway,needs.work==PublicInferenceAdmission.Work.CHAT)
                is Route.Direct->{
                    val waited=monotonicMs()-(directSince?:monotonicMs().also{directSince=it})
                    turn(route,needs,refusals>0,patience(route,needs,waited){
                        next(needs,gatewayFirst,skip+key(route.provider,route.model),tried+route.provider.id,MAX_ROUTES-refusals-1){}})
                }
            }
            try{
                events.collect{event->
                    if(event is ChatEvent.Done||event is ChatEvent.Delta&&event.text.isNotEmpty())visible=true
                    emit(if(event is ChatEvent.Done)event.copy(nativeAudit=event.nativeAudit+
                        (if(refusals>0&&route is Route.Gateway)mapOf("Fallback used" to "true") else emptyMap())+
                        (if(compared.isNotEmpty())mapOf(NativeResponseAudit.ROUTES to compared) else emptyMap())) else event)
                }
                return@flow
            }catch(e:IOException){
                currentCoroutineContext().ensureActive()
                val recovers=!visible&&refused(e)&&!(needs.bound&&route is Route.Gateway&&!exhausted(e))
                emitChatTiming("routeFailed="+(if(route is Route.Direct)route.provider.id else PublicProviderHealth.GATEWAY)+" kind="+InferenceFailure.of(e)+" visible="+visible+" recovers="+recovers)
                if(!recovers)throw e
                refusal=InferenceFailure.of(e)
                last=e
                when(route){
                    is Route.Gateway->{gatewayFailure=e;skip+=PublicProviderHealth.GATEWAY}
                    is Route.Direct->{tried+=route.provider.id;skip+=key(route.provider,route.model)}
                }
            }
            if(++refusals>=MAX_ROUTES)break
        }
        if(needs.task!=null)throw taskUnavailable((last as? RouteRefused)?.retryAfterSeconds)
        throw gatewayFailure?:(last as? RouteRefused)?.let{RoutesExhausted(it.status?:503,"No eligible Adaptive route could answer right now. Your message is kept; tap Retry.",it.retryAfterSeconds?.toString())}
            ?:last?:RoutesExhausted(503,"No eligible Adaptive route is available right now.")
    }
    /**
     * How long a silent endpoint is waited for. It is left early only while somebody else can still answer, and never by work that
     * belongs to one model. Together the silent ones take about as long as a single one may.
     */
    private fun patience(route:Route.Direct,needs:Needs,waited:Long,other:()->Route?):PublicInferenceWire.Patience?{
        if(needs.task!=null||needs.bound||needs.work==PublicInferenceAdmission.Work.TASK)return null
        val rest=SILENCE_MS-waited
        val switches=rest>firstSignMs&&when(other()){null->false;is Route.Gateway->!gatewayPaused();is Route.Direct->true}
        return if(switches)PublicInferenceWire.Patience(firstSignMs,true) else PublicInferenceWire.Patience(maxOf(rest,firstSignMs),false)
    }
    private fun taskUnavailable(retryAfter:Long?=null)=ApiFailure(503,"The model this task started with is not available now. Progress is kept; the task can continue on the same model later.",retryAfter?.toString())
    /**
     * The same choice for work that expects one JSON reply: summaries, reflections and memory proposals. The
     * gateway's own reply is returned untouched; a direct answer has the same fields.
     */
    suspend fun complete(payload:JSONObject,gateway:suspend ()->JSONObject):JSONObject{
        var served:JSONObject?=null
        var answer:ChatEvent.Done?=null
        chat(payload){flow{
            val reply=gateway()
            served=reply
            emit(ChatEvent.Done(reply.optString("reply").ifBlank{reply.optString("summary")},reply.optString("provider"),emptyList(),model=reply.optString("model")))
        }}.collect{if(it is ChatEvent.Done)answer=it}
        served?.let{return it}
        val done=answer?:throw IOException("No Adaptive route answered.")
        if(done.partial)throw IOException("The provider ended its answer early.")
        return JSONObject().put("reply",done.reply).put("provider",done.provider).put("model",done.model).put("direct",true)
            .also{if(payload.optBoolean("summarize"))it.put("summary",done.reply)}
    }
    /** The gateway said that none of its providers answered, or never got the request. After any other failure the step may
     * have run, and a task that already has a model does not leave it on a guess. */
    private fun exhausted(e:IOException)=if(e is ApiFailure)e.code in EXHAUSTED else BackendNetworkErrors.neverConnected(e)
    /** Whether the gateway or a public endpoint certainly produced no answer. */
    private fun refused(e:IOException):Boolean=when(e){
        is RouteRefused->true
        // The gateway turning down a shape or size says nothing about what another route can hold.
        is ApiFailure->!e.accepted&&(e.status in QUESTION_REFUSALS||e.status in setOf(401,402,403,404,408,425,429,500,502,503,504))
        else->BackendNetworkErrors.neverConnected(e)
    }
    /** [streamed] false: the reply arrives in one piece, so its timing says nothing about a first token. */
    private fun timedGateway(gateway:()->Flow<ChatEvent>,streamed:Boolean):Flow<ChatEvent> = flow{
        val started=monotonicMs()
        var first:Long?=null
        health.asked(PublicProviderHealth.GATEWAY)
        try{
            gateway().collect{event->
                if(first==null&&(event is ChatEvent.Done||event is ChatEvent.Delta&&event.text.isNotEmpty()))first=monotonicMs()-started
                if(event is ChatEvent.Done&&event.provider!="aksara_local")health.completed(PublicProviderHealth.GATEWAY,"",!event.partial)
                if(streamed&&event is ChatEvent.Done&&!event.partial&&event.researchStatus!="native_unavailable")
                    health.success(PublicProviderHealth.GATEWAY,event.model.takeIf(PersonalProviderCatalog::validModel).orEmpty(),first?:0)
                emit(event)
            }
        }catch(e:IOException){
            currentCoroutineContext().ensureActive()
            // A refused shape or size is about this one question, not about how well the gateway works.
            if((e as? ApiFailure)?.status !in QUESTION_REFUSALS)health.failure(PublicProviderHealth.GATEWAY,"",(e as? ApiFailure)?.status,if(e is ApiFailure)"http_"+e.status else "unreachable",ChatFailurePolicy.retrySeconds((e as? ApiFailure)?.retryAfter))
            throw e
        }
    }

    private fun turn(route:Route.Direct,needs:Needs,fallback:Boolean,patience:PublicInferenceWire.Patience?):Flow<ChatEvent> = flow{
        var functions=!route.compact&&route.model.tools==true&&ProviderCompatibility.available(FUNCTIONS,route.provider.id,route.model.id)
        while(true){
            val negotiable=functions&&needs.actions.isNotEmpty()
            try{
                ask(route,needs,functions,fallback,patience).collect{emit(it)}
                if(!functions&&route.model.tools==true&&!route.compact&&needs.actions.isNotEmpty())ProviderCompatibility.markUnsupported(FUNCTIONS,route.provider.id,route.model.id)
                return@flow
            }catch(e:RouteRefused){
                // The endpoint rejected the request shape before running it: the same turn without functions.
                if(e.status!=400||!negotiable||e.reason==PublicInferenceWire.PROMPT_LIMIT)throw e
                functions=false
            }
        }
    }
    private fun ask(route:Route.Direct,needs:Needs,functions:Boolean,fallback:Boolean,patience:PublicInferenceWire.Patience?):Flow<ChatEvent>{
        val provider=route.provider
        val actions=if(route.compact)emptyList() else needs.actions
        val connectors=if(provider.conversationContext)needs.connectors else emptyList()
        val assets=if(provider.conversationContext)needs.assets else emptyList()
        val offered=actions.filter{(it!="connector.use"||connectors.isNotEmpty())&&(it!="explore.read"||provider.conversationContext&&sharing())}
        val native=if(functions)offered else emptyList()
        val frame=if(offered.isNotEmpty()&&native.isEmpty())NativeActionFrame(offered,assets=assets,connectors=connectors) else null
        val system=identity(needs.prepared,"Answered through a public model endpoint contacted directly by this device.",frame,native,!route.compact)
        val request=wire.request(provider,route.model,system,needs.turns,needs.images,native,assets,connectors)
        if((request.body?.contentLength()?:0)>provider.maxBodyBytes)return flow{throw RouteRefused(413,"too_large")}
        val conversation=Conversation(route,offered,fallback,needs)
        val events=exchange(route,request,needs,tentative=native.isNotEmpty(),patience=patience){conversation.done(it,request)}
        return if(frame==null)events else NativeTurnProtocol.filtered(events,frame){conversation.framed(frame,it,request)}
    }
    /**
     * One accounted HTTP exchange: allowance, timing, health and guaranteed release. A rejected shape of a
     * [tentative] request says something about functions, not about the model, which is asked again without them.
     *
     * Every transmission to a public endpoint passes here, follow-ups included, so this is where Context
     * Sharing is read: turning it off while an action runs stops the next request, not the next question.
     */
    private fun exchange(route:Route.Direct,request:okhttp3.Request,needs:Needs?,tentative:Boolean=false,patience:PublicInferenceWire.Patience?=null,done:(PublicInferenceWire.Turn)->ChatEvent.Done):Flow<ChatEvent> = flow{
        val id=route.provider.id
        if(!health.acquire(route.provider,route.model.id)){
            // A follow-up can arrive inside a one-second pacing window; waiting it out keeps the conversation.
            route.provider.limits.minOfOrNull{it.windowMs}?.takeIf{it<=PACING_MS}?.let{kotlinx.coroutines.delay(it)}
            if(!health.acquire(route.provider,route.model.id))throw RouteRefused(429,"local_allowance")
        }
        val images=needs?.images?.isNotEmpty()==true
        val started=monotonicMs()
        var first:Long?=null
        var spentFor:QuotaReset.Wait?=null
        try{
            if(needs!=null&&!permitted(route.provider,needs))throw SharingWithdrawn()
            wire.stream(route.provider,request,patience){turn->
                spentFor=turn.spentFor
                health.completed(id,route.model.id,!turn.truncated)
                done(turn)
            }.collect{event->
                if(first==null&&(event is ChatEvent.Done||event is ChatEvent.Delta&&event.text.isNotEmpty()))first=monotonicMs()-started
                if(event is ChatEvent.Done){
                    health.success(id,route.model.id,first?:0,images)
                    spentFor?.let{health.spent(id,route.model.id,it.seconds,it.confirmed)}
                }
                emit(event)
            }
        }catch(e:RouteRefused){
            if(e is SharingWithdrawn)throw e
            if(e.reason=="empty_answer"||e.reason=="malformed")health.completed(id,route.model.id,false)
            // Too large is about this one request: the model still answers a smaller one. Only a 413 with a waiting time
            // is about an allowance, as endpoints that count tokens per minute send it.
            val oversized=e.status==413&&e.retryAfterSeconds==null&&!e.modelOnly
            if(!(tentative&&e.status==400&&e.reason!=PublicInferenceWire.PROMPT_LIMIT)&&!oversized)health.failure(id,route.model.id,e.status,e.reason,e.retryAfterSeconds,e.confirmedWait,e.modelOnly,images)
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
        private val chat=needs.work==PublicInferenceAdmission.Work.CHAT
        private val task=needs.work==PublicInferenceAdmission.Work.TASK
        /** The last turn's proposals, so that a result is judged by the action that produced it. */
        @Volatile private var proposals:Map<String,NativeActionDirective?> = emptyMap()
        private fun proposed(done:ChatEvent.Done)=done.also{it.actionTurn?.let{turn->proposals=turn.calls.associate{c->c.id to c.directive}}}
        private fun disclosed(observations:List<NativeActionTurn.Observation>)=
            observations.map{ActionDisclosure.result(!route.provider.conversationContext,proposals[it.id],it)}
        fun done(turn:PublicInferenceWire.Turn,request:okhttp3.Request):ChatEvent.Done{
            if(needs.structured&&turn.tools.calls.isEmpty())health.shaped(route.provider.id,route.model.id,isJson(turn.text))
            // A reader is told that an answer was cut; a program gets the text as it is, marked incomplete.
            val result=ChatEvent.Done(if(turn.truncated&&chat)turn.text+"\n\n[Provider output limit reached.]" else turn.text,route.provider.id,emptyList(),
                model=if(task)route.model.id else turn.model.ifBlank{route.model.id}.take(100),usage=turn.usage,researchStatus="not_requested",direct=true,
                partial=turn.truncated,partialReason=if(turn.truncated)"provider_output_limit" else "",adaptiveTaskRouteVerified=task,
                nativeAudit=mapOf("Access mode" to "Adaptive","Transport" to "Direct public endpoint","Requested model" to route.model.id,
                    "Fallback used" to fallback.toString(),"Routing admission" to when{
                        needs.images.isNotEmpty()->"consented_image"
                        needs.prepared.optString("documentText").isNotBlank()->"consented_document"
                        needs.contextual->"consented_context"
                        else->"standalone"
                    }))
            if(turn.tools.calls.isEmpty())return result
            val replay=turn.tools.assistantReplay(turn.text)
            return proposed(NativeTurnProtocol.called(result,turn.tools,turn.text,offered,route.provider.id,
                if(rounds.get()<MAX_CONTINUATIONS)({observations->continued(request,replay,observations)}) else null))
                .also{it.actionTurn?.calls?.forEach{call->health.proposed(route.provider.id,route.model.id,call.directive!=null)}}
        }
        private fun continued(previous:okhttp3.Request,replay:JSONObject,observations:List<NativeActionTurn.Observation>):Flow<ChatEvent>{
            val last=rounds.incrementAndGet()>=MAX_CONTINUATIONS
            val request=wire.continued(previous,replay,disclosed(observations),last)
            return exchange(route,request,needs){done(it,request)}
        }
        fun framed(frame:NativeActionFrame,result:ChatEvent.Done,request:okhttp3.Request):ChatEvent.Done{
            val done=proposed(NativeTurnProtocol.framed(frame,result,route.provider.id){visible,directive->
                if(rounds.get()<MAX_CONTINUATIONS)({observations->continuedText(request,visible,directive,observations,frame)}) else null})
            if(done.actionTurn?.calls?.any{it.directive!=null}==true)health.proposed(route.provider.id,route.model.id,true)
            else if(done.actionTurn!=null||done.reply!=result.reply)health.proposed(route.provider.id,route.model.id,false)
            return done
        }
        private fun continuedText(previous:okhttp3.Request,visible:String,directive:NativeActionDirective?,observations:List<NativeActionTurn.Observation>,frame:NativeActionFrame):Flow<ChatEvent>{
            val next=if(rounds.incrementAndGet()<MAX_CONTINUATIONS)frame.next() else null
            val request=wire.continuedText(previous,visible.ifBlank{NativeTurnProtocol.requested(directive)},NativeTurnProtocol.resultsTurn(directive,disclosed(observations),next))
            return NativeTurnProtocol.filtered(exchange(route,request,needs){done(it,request)},next?:NativeActionFrame(emptyList())){result->
                if(next!=null)framed(next,result,request) else result.copy(reply=NativeActionFrame.stripControl(result.reply))}
        }
    }

    /**
     * Ask one endpoint a fixed synthetic question. This is the only way a route is reported as working
     * without an actual conversation, and it carries nothing of the owner's.
     */
    suspend fun probe(id:String):PublicProviderHealth.View{
        val provider=PublicProviderCatalog.provider(id)
        val reading=directory.refresh(provider)
        // Documented starting models can be asked at once; only an endpoint without any needs its catalogue first.
        if(directory.models(provider).isEmpty())reading?.join()
        val model=directory.models(provider).filter{health.available(provider,it.id)!=null}
            .maxWithOrNull(compareBy<PublicProviderCatalog.Model>{provider.seeds.firstOrNull()?.id==it.id}.thenBy{!it.busy}.thenBy{-(it.queued?:0)}.thenBy{-health.lastUsed(id,it.id)})
            ?:return health.view(id)
        synthetic(provider,model,PROBE_QUESTION,PROBE_TOKENS)
        return health.view(id)
    }
    private suspend fun synthetic(provider:PublicProviderCatalog.Provider,model:PublicProviderCatalog.Model,question:String,tokens:Int):String?=try{
        val turns=JSONArray().put(JSONObject().put("role","user").put("content",question))
        exchange(Route.Direct(provider,model,true),wire.request(provider,model,"Reply briefly.",turns,outputTokens=tokens),null){turn->
            ChatEvent.Done(turn.text,provider.id,emptyList(),model=turn.model.ifBlank{model.id},usage=turn.usage,direct=true)}
            .toList().filterIsInstance<ChatEvent.Done>().lastOrNull()?.reply
    }catch(e:CancellationException){throw e}catch(_:IOException){null}

    /**
     * Mark the fixed question sheet for the model this provider would use next, when it has not been marked
     * recently. Endpoints with a small allowance are left for the owner's own questions. Null when nothing is due.
     */
    suspend fun assess(id:String):PublicModelCheck.Result?{
        val provider=PublicProviderCatalog.provider(id)
        if(!provider.sustained||!health.verified(id))return null
        val at=clock()
        val models=directory.models(provider)
        val recent=models.mapNotNull{health.checkedAt(id,it.id)}
        if(recent.any{at-it<ASSESS_EVERY_MS})return null
        val model=models.filter{m->health.available(provider,m.id)?.let{it>0.5}==true&&health.checkedAt(id,m.id).let{it==null||at-it>=ASSESSMENT_LASTS_MS}}
            .maxWithOrNull(compareBy<PublicProviderCatalog.Model>{provider.seeds.firstOrNull()?.id==it.id||health.view(id).model==it.id}
                .thenBy{health.quality(id,it.id)}.thenBy{it.contextTokens?:0})?:return null
        return assess(provider,model)
    }
    internal suspend fun assess(provider:PublicProviderCatalog.Provider,model:PublicProviderCatalog.Model):PublicModelCheck.Result?=
        synthetic(provider,model,PublicModelCheck.question,ASSESS_TOKENS)?.let{PublicModelCheck.mark(it).also{result->health.checked(provider.id,model.id,result)}}

    private val attempts=ConcurrentHashMap<String,Long>()
    /**
     * Background readiness for every endpoint, each on its own so a slow one holds up nobody: due catalogues,
     * a first proof for those without one, and one question sheet at most. A failed first proof is tried again
     * at a later occasion instead of being remembered as an answer. [changed] is called as each one finishes.
     */
    suspend fun prepare(changed:(String)->Unit={}):Unit=coroutineScope{
        providers.forEach{provider->launch{
            val id=provider.id
            directory.refresh(provider)
            if(!health.verified(id)&&clock()-(attempts[id]?:Long.MIN_VALUE/2)>=RETRY_PROOF_MS){
                attempts[id]=clock()
                try{withTimeoutOrNull(PROOF_TIMEOUT_MS){probe(id)}}catch(e:CancellationException){attempts.remove(id);throw e}
                changed(id)
            }
            withTimeoutOrNull(ASSESS_TIMEOUT_MS){assess(id)}
        }}
    }
    /** The device moved to another network, or got one back: connection failures of the old one prove nothing now. */
    fun networkChanged(){health.networkChanged();attempts.clear()}

    /** What can be asked now, as opposed to whether the endpoint works at all. */
    class Capacity(val models:Int,val available:Int,val vision:Int,val visionAvailable:Int,val visionProven:String?,val opensInSeconds:Long?)
    fun capacity(id:String):Capacity{
        val provider=PublicProviderCatalog.provider(id)
        val models=directory.models(provider)
        fun open(images:Boolean)=models.count{(!images||it.vision)&&health.open(provider,it.id,images)!=null}
        return Capacity(models.size,open(false),models.count{it.vision},open(true),models.firstOrNull{health.seesImages(id,it.id)}?.id,health.opensIn(id,models.map{it.id}))
    }
    fun modelCount(id:String):Int?=directory.count(id)
    fun currentModel(id:String):String=health.view(id).model.ifBlank{directory.models(PublicProviderCatalog.provider(id)).firstOrNull()?.id.orEmpty()}

    companion object {
        private const val FUNCTIONS="functions"
        private const val SEARCH="web.search"
        private const val READ="web.read"
        /** Attempts one question may use: enough for the gateway and every public provider to be asked once. */
        val MAX_ROUTES=PublicProviderCatalog.ids.size+1
        const val MAX_CONTINUATIONS=4
        /** An accepted question without text, reasoning or a tool call for this long is taken to another route. */
        private const val FIRST_SIGN_MS=25_000L
        private const val SILENCE_MS=120_000L
        private const val COMPARABLE=0.8
        private const val PACING_MS=1_000L
        private const val ANSWER_TOKENS=2_048
        private const val FULL_PROMPT_CHARS=19_000
        private const val COMPACT_PROMPT_CHARS=10_500
        private const val LATENCY_SCALE_MS=4_000.0
        private val QUESTION_REFUSALS=setOf(400,405,413,415,422)
        /** How the gateway names a request that every provider refused. */
        private val EXHAUSTED=setOf("NATIVE_PROVIDER_UNAVAILABLE","NATIVE_PROVIDER_RATE_LIMIT")
        private const val NEUTRAL_FIRST_TOKEN_MS=2_500.0
        private const val UNTRIED_FIRST_TOKEN_MS=8_000.0
        private const val SIBLING_MARGIN=1.25
        private const val PROOF_TIMEOUT_MS=25_000L
        private const val RETRY_PROOF_MS=5*60_000L
        private const val ASSESS_TIMEOUT_MS=90_000L
        private const val ASSESS_TOKENS=2_048
        private const val ASSESS_EVERY_MS=6*3_600_000L
        private const val ASSESSMENT_LASTS_MS=7*24*3_600_000L
        private fun isJson(text:String)=text.trim().removePrefix("```json").removePrefix("```").removeSuffix("```").trim().let{t->
            runCatching{if(t.startsWith("["))JSONArray(t) else JSONObject(t)}.isSuccess}
        internal const val PROBE_QUESTION="What is 7 plus 5? Reply with the number only."
        private const val PROBE_TOKENS=512
        /** Mixed Malay and English averages above three characters per token on current tokenizers. */
        private fun tokens(chars:Int)=(chars+2)/3

        @Volatile private var shared:PublicInferenceEngine?=null
        /** One accounting of allowances per process: two instances would each believe a quota is unspent. */
        fun shared(context:Context,sharing:()->Boolean,ratings:(String,String)->Pair<Int,Int>):PublicInferenceEngine=
            shared?:synchronized(this){shared?:create(context.applicationContext,sharing,ratings).also{shared=it}}
        private fun create(app:Context,sharing:()->Boolean,ratings:(String,String)->Pair<Int,Int>):PublicInferenceEngine{
            val prefs=app.getSharedPreferences("aksara_public_inference_v1",Context.MODE_PRIVATE)
            val brain by lazy{AksaraBrain.load(app)}
            ProviderCompatibility.init(app)
            val wire=PublicInferenceWire()
            return PublicInferenceEngine(
                identity={prepared,notice,frame,actions,knowledge->NativePromptAssembler.system(brain,prepared,notice,frame,actions,knowledge=knowledge)},
                health=PublicProviderHealth(save={prefs.edit().putString("health",it).apply()},restored=prefs.getString("health",null)),
                directory=PublicModelDirectory(wire::models,CoroutineScope(SupervisorJob()+Dispatchers.IO),
                    save={id,row->prefs.edit().putString("models."+id,row).apply()},restored={prefs.getString("models."+it,null)}),
                wire=wire,sharing=sharing,ratings=ratings,
                gatewayRoutes=GatewayRouteMemory(save={prefs.edit().putString("gatewayRoutes",it).apply()},restored=prefs.getString("gatewayRoutes",null),ratings={ratings(it,"")}))
        }
    }
}
