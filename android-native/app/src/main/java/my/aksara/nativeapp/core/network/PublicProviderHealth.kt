package my.aksara.nativeapp.core.network

import org.json.JSONArray
import org.json.JSONObject

/**
 * Observed health and local allowance accounting for direct public providers (and response timing of the
 * gateway route, so both are compared on measurements). Holds counts, times and model ids only: never a
 * question, an answer or an address.
 */
internal class PublicProviderHealth(
    private val now:()->Long={System.currentTimeMillis()},
    private val save:(String)->Unit={},
    restored:String?=null
){
    enum class Scope{PROVIDER,MODEL}
    /** What this device saw a model do. Counts fade, so a model that improves or declines is judged on recent answers. */
    private class Evidence(var whole:Double=0.0,var broken:Double=0.0,var validCalls:Double=0.0,var invalidCalls:Double=0.0,
        var validShape:Double=0.0,var invalidShape:Double=0.0,var check:Double?=null,var checkedAt:Long=0){
        fun json():JSONObject=JSONObject().put("w",whole).put("b",broken).put("vc",validCalls).put("ic",invalidCalls)
            .put("vs",validShape).put("is",invalidShape).also{o->check?.let{o.put("check",it).put("at",checkedAt).put("edition",PublicModelCheck.EDITION)}}
        val empty get()=whole+broken+validCalls+invalidCalls+validShape+invalidShape==0.0&&check==null
        companion object{
            fun of(o:JSONObject,at:Long)=Evidence(count(o,"w"),count(o,"b"),count(o,"vc"),count(o,"ic"),count(o,"vs"),count(o,"is")).also{e->
                if(o.optInt("edition")==PublicModelCheck.EDITION&&o.has("check")){e.check=o.optDouble("check",0.0).coerceIn(0.0,1.0);e.checkedAt=o.optLong("at").coerceAtMost(at)}}
            private fun count(o:JSONObject,key:String)=o.optDouble(key,0.0).takeIf{it.isFinite()}?.coerceIn(0.0,100.0)?:0.0
        }
    }
    private class ModelState(var cooldownUntil:Long=0,var http:Int?=null,var firstTokenMs:Double?=null,var failedAt:Long=0,val recent:ArrayDeque<Long> = ArrayDeque(),
        /** Images can be refused while text works, so that pause is separate. */
        var imagesUntil:Long=0,var imagesAt:Long=0,var evidence:Evidence=Evidence(),
        /** The current pause is a wait the endpoint confirmed, so it may outlast a day. */
        var confirmed:Boolean=false,
        /** Outages and silences in a row. Each doubles the next pause, so a dead model stops being the first one asked. */
        var strikes:Int=0,var successAt:Long=0)
    private class State(
        var cooldownUntil:Long=0,var http:Int?=null,var reason:String="",var checkedAt:Long=0,
        var successes:Double=0.0,var failures:Double=0.0,var firstTokenMs:Double?=null,
        var successAt:Long=0,var model:String="",var failedAt:Long=0,var usedAt:Long=0,
        var day:Long=0,var dayCount:Int=0,var active:Int=0,var confirmed:Boolean=false,
        val recent:ArrayDeque<Long> = ArrayDeque(),val models:HashMap<String,ModelState> = HashMap()
    )
    data class View(
        val status:String,val http:Int?,val reason:String,val model:String,val checkedAt:Long?,val firstTokenMs:Long?,
        val retryAfterSeconds:Long?,val verifiedAt:Long?
    )
    private val lock=Any()
    private val states=HashMap<String,State>()
    init{restored?.let{runCatching{restore(JSONObject(it))}}}

    private fun state(id:String)=states.getOrPut(id){State()}
    private fun prune(times:ArrayDeque<Long>,at:Long){while(times.isNotEmpty()&&(at-times.first()>=HISTORY_MS||times.first()>at))times.removeFirst()}
    private fun used(times:Collection<Long>,windowMs:Long,at:Long)=times.count{at-it<windowMs}
    private fun dayOf(at:Long)=at/DAY_MS

    /** Remaining share of the tightest published allowance, 0..1; zero means the next request would be refused. */
    private fun headroom(provider:PublicProviderCatalog.Provider,model:String,at:Long):Double{
        val s=state(provider.id);prune(s.recent,at)
        var share=1.0
        for(limit in provider.limits){
            val times=if(limit.perModel)s.models[model]?.recent.orEmpty() else s.recent
            share=minOf(share,1.0-used(times,limit.windowMs,at).toDouble()/limit.requests)
        }
        provider.dailyRequests?.let{daily->share=minOf(share,1.0-(if(s.day==dayOf(at))s.dayCount else 0).toDouble()/daily)}
        return share.coerceIn(0.0,1.0)
    }
    /** Null when this model cannot be asked now (cooldown, spent allowance or its concurrency is in use). */
    fun available(provider:PublicProviderCatalog.Provider,model:String,images:Boolean=false):Double? = synchronized(lock){
        if(state(provider.id).active>=provider.concurrency)null else open(provider,model,images)
    }
    /** The same, whether or not a request is in flight: what the allowance and the pauses leave. */
    fun open(provider:PublicProviderCatalog.Provider,model:String,images:Boolean=false):Double? = synchronized(lock){
        val at=now();val s=state(provider.id)
        val m=s.models[model]
        if(s.cooldownUntil>at||(m?.cooldownUntil?:0)>at||images&&(m?.imagesUntil?:0)>at)return null
        headroom(provider,model,at).takeIf{it>0.0}
    }
    /** When the first paused model of an endpoint opens again; null when none is paused. */
    fun opensIn(id:String,models:Collection<String>):Long? = synchronized(lock){
        val at=now();val s=state(id)
        models.mapNotNull{m->maxOf(s.cooldownUntil,s.models[m]?.cooldownUntil?:0).takeIf{it>at}}.minOrNull()?.let{(it-at+999)/1000}
    }
    /** Atomically take one request from the allowance. The caller must [release] it. */
    fun acquire(provider:PublicProviderCatalog.Provider,model:String):Boolean=synchronized(lock){
        if(available(provider,model)==null)return false
        val at=now();val s=state(provider.id)
        s.active++;s.usedAt=at
        s.recent.addLast(at)
        s.models.getOrPut(model){ModelState()}.recent.let{prune(it,at);it.addLast(at)}
        if(s.day!=dayOf(at)){s.day=dayOf(at);s.dayCount=0}
        s.dayCount++
        persist();true
    }
    fun release(id:String)=synchronized(lock){val s=state(id);s.active=(s.active-1).coerceAtLeast(0)}

    fun success(id:String,model:String,firstTokenMs:Long,images:Boolean=false)=synchronized(lock){
        val at=now();val s=state(id)
        s.successes=s.successes*DECAY+1;s.failures*=DECAY
        fun averaged(old:Double?)=old?.let{it*0.7+firstTokenMs*0.3}?:firstTokenMs.toDouble()
        s.firstTokenMs=averaged(s.firstTokenMs)
        s.successAt=at;s.checkedAt=at;s.model=model;s.http=200;s.reason="session_inference";s.cooldownUntil=0
        if(model.isNotEmpty())s.models.getOrPut(model){ModelState()}.let{it.cooldownUntil=0;it.strikes=0;it.successAt=at;it.firstTokenMs=averaged(it.firstTokenMs);if(images){it.imagesUntil=0;it.imagesAt=at}}
        persist()
    }
    /** The endpoint answered but reported that this was the last request of its current allowance. */
    fun spent(id:String,model:String,seconds:Long,confirmed:Boolean=false)=synchronized(lock){
        val until=now()+wait(seconds,confirmed);val s=state(id)
        s.models.getOrPut(model){ModelState()}.let{it.cooldownUntil=maxOf(it.cooldownUntil,until);it.confirmed=confirmed}
        if(PublicProviderCatalog.providers.firstOrNull{it.id==id}?.limits?.any{it.perModel}!=true){s.http=429;s.reason="rate_limit";s.cooldownUntil=maxOf(s.cooldownUntil,until);s.confirmed=confirmed}
        persist()
    }
    /** A long wait is kept in full when the endpoint confirmed it, and shortened to a day when it may be a mistake. */
    private fun wait(seconds:Long,confirmed:Boolean)=(seconds.coerceAtMost(QuotaReset.LONGEST_SECONDS)*1000).coerceIn(1_000L,if(confirmed)LONGEST_MS else DAY_MS)
    /** A definite refusal or an interrupted answer. A wait stated by the endpoint always wins. */
    fun failure(id:String,model:String,http:Int?,reason:String,retryAfterSeconds:Long?=null,confirmed:Boolean=false,modelOnly:Boolean=false,images:Boolean=false)=synchronized(lock){
        val at=now();val s=state(id)
        if(images&&(http in IMAGE_REFUSALS||(http?:0)>=500)){
            // The picture was refused, or its screening was down. Text answers of the same model are unaffected.
            s.models.getOrPut(model){ModelState()}.let{it.imagesUntil=maxOf(it.imagesUntil,at+(retryAfterSeconds?.let{r->wait(r,false)}
                ?:if((http?:0)>=500)10*MINUTE_MS else 6*HOUR_MS))}
            persist();return
        }
        val scope=if(modelOnly)Scope.MODEL else scope(id,model,http,reason,s)
        s.failedAt=at;s.checkedAt=at
        val m=s.models.getOrPut(model){ModelState()}
        val pause=pause(id,http,reason,s,at).coerceIn(1_000L,DAY_MS)
        val until=at+(retryAfterSeconds?.let{wait(it,confirmed)}?:pause)
        // The endpoint's own pause stays short; only the model that keeps failing waits longer each time.
        val struck=id!=GATEWAY&&(http?:0)>=500||http==null&&reason!="unreachable"
        if(struck)m.strikes=if(at-m.failedAt>DAY_MS)1 else m.strikes+1
        val longer=if(struck&&retryAfterSeconds==null)at+minOf(pause shl (m.strikes-1).coerceIn(0,10),maxOf(pause,LONGEST_STRIKE_MS)) else until
        m.cooldownUntil=maxOf(m.cooldownUntil,longer);m.confirmed=confirmed;m.http=http;m.failedAt=at
        if(scope==Scope.PROVIDER){
            s.failures=s.failures*DECAY+1;s.successes*=DECAY
            s.http=http;s.reason=reason;s.model=model;s.cooldownUntil=maxOf(s.cooldownUntil,until);s.confirmed=confirmed
        }
        if(s.models.size>MAX_MODEL_STATES)s.models.entries.sortedBy{(_,m)->maxOf(m.cooldownUntil,m.evidence.checkedAt,m.recent.lastOrNull()?:0L)}.take(s.models.size-MAX_MODEL_STATES).map{it.key}.forEach(s.models::remove)
        persist()
    }
    private fun scope(id:String,model:String,http:Int?,reason:String,s:State):Scope=if(id==GATEWAY)Scope.PROVIDER else when(http){
        // No connection at all concerns the endpoint. A model that is slow or whose answer broke off leaves its siblings alone.
        null->if(reason=="unreachable")Scope.PROVIDER else suspected(model,s){it.http==null}
        // Payment, unknown-model and request-shape answers concern the model that was asked for.
        400,402,404,410,413,422->Scope.MODEL
        // No account exists, so once anything has been answered an access refusal is about that model.
        401,403->if(s.successAt>0)Scope.MODEL else Scope.PROVIDER
        429->if(PublicProviderCatalog.providers.firstOrNull{it.id==id}?.limits?.any{it.perModel}==true)Scope.MODEL else Scope.PROVIDER
        // An endpoint that serves many upstreams relays the outage of one. A second one since its last answer is the endpoint's own.
        in 500..599->suspected(model,s){(it.http?:0)>=500}
        else->Scope.PROVIDER
    }
    private fun suspected(model:String,s:State,same:(ModelState)->Boolean)=
        if(s.successAt>0&&s.models.none{(other,m)->other!=model&&m.failedAt>0&&m.failedAt>=s.successAt&&same(m)})Scope.MODEL else Scope.PROVIDER
    private fun pause(id:String,http:Int?,reason:String,s:State,at:Long):Long=when(http){
        // Waiting out a silent model takes minutes, so it is not offered the very next question.
        null->if(reason=="timeout")2*MINUTE_MS else 20_000L
        401,403->HOUR_MS
        // A model that asks for payment is never asked again today, whatever its catalogue said.
        402->DAY_MS
        404,410->6*HOUR_MS
        400,413,422->10*MINUTE_MS
        429->{
            val provider=PublicProviderCatalog.providers.firstOrNull{it.id==id}
            when{
                // Refused although locally below the limit: another client shares this address. Wait one window.
                provider?.dailyRequests!=null&&provider.limits.isEmpty()->DAY_MS-at%DAY_MS
                else->provider?.limits?.minOfOrNull{it.windowMs}?.coerceIn(MINUTE_MS,10*MINUTE_MS)?:MINUTE_MS
            }
        }
        else->(30_000L*(1+s.failures.toInt())).coerceAtMost(10*MINUTE_MS)
    }

    /**
     * A successful explicit health check against the same IP-restricted preview
     * proves that the gateway's old admission refusal no longer applies.
     * This is not inference success and never clears rate limits or upstream rests.
     */
    fun previewAdmissionVerified()=synchronized(lock){
        val s=state(GATEWAY)
        if(s.http!=403||s.reason !in setOf("http_403","preview_access_denied")||s.confirmed)return@synchronized
        s.cooldownUntil=0;s.http=200;s.reason="preview_admission_verified";s.checkedAt=now()
        s.models[""]?.takeIf{it.http==403&&!it.confirmed}?.let{it.cooldownUntil=0;it.http=null}
        persist()
    }

    /**
     * The network this device uses changed. Only pauses that came from failing to connect end here: an allowance
     * or an access decision belongs to the endpoint, and moving to another network is no reason to ask it again.
     */
    fun networkChanged()=synchronized(lock){
        val at=now()
        states.values.forEach{s->
            if(s.http==null&&s.cooldownUntil>at)s.cooldownUntil=0
            s.models.values.forEach{m->if(m.http==null&&m.failedAt>0){m.strikes=0;if(m.cooldownUntil>at)m.cooldownUntil=0}}
        }
        persist()
    }

    private inline fun note(id:String,model:String,change:Evidence.()->Unit)=synchronized(lock){
        state(id).models.getOrPut(model){ModelState()}.evidence.change();persist()
    }
    /** Whether an answer was complete. Cut off and empty answers count against the model that gave them. */
    fun completed(id:String,model:String,whole:Boolean)=note(id,model){this.whole=this.whole*FADE+(if(whole)1 else 0);broken=broken*FADE+(if(whole)0 else 1)}
    /** Whether proposed actions matched what Android offered. */
    fun proposed(id:String,model:String,valid:Boolean)=note(id,model){validCalls=validCalls*FADE+(if(valid)1 else 0);invalidCalls=invalidCalls*FADE+(if(valid)0 else 1)}
    /** Whether a reply that had to be JSON was JSON. */
    fun shaped(id:String,model:String,valid:Boolean)=note(id,model){validShape=validShape*FADE+(if(valid)1 else 0);invalidShape=invalidShape*FADE+(if(valid)0 else 1)}
    fun checked(id:String,model:String,result:PublicModelCheck.Result){
        shaped(id,model,result.structured)
        note(id,model){check=result.score;checkedAt=now()}
    }
    fun checkedAt(id:String,model:String):Long?=synchronized(lock){states[id]?.models?.get(model)?.evidence?.takeIf{it.check!=null}?.checkedAt}
    fun seesImages(id:String,model:String):Boolean=synchronized(lock){(states[id]?.models?.get(model)?.imagesAt?:0)>0}

    /** The gateway's models cannot be checked from here, which is no reason to rank them below ones that were. */
    private fun unchecked(id:String)=if(id==GATEWAY)BEST_CHECKED else UNCHECKED
    /**
     * How far answers of this model can be relied on, 0..1, from what was observed here only. A model nobody has
     * checked is [UNCHECKED]: a perfect sheet raises it slightly, wrong answers lower it steeply, because passing
     * simple questions proves competence while failing them proves the lack of it.
     */
    fun quality(id:String,model:String,actions:Boolean=false,structured:Boolean=false):Double=synchronized(lock){
        val e=states[id]?.models?.get(model)?.evidence?:return unchecked(id)
        fun share(good:Double,bad:Double,prior:Double)=(good+prior)/(good+bad+prior)
        var value=e.check?.let{BEST_CHECKED*Math.pow(it,1.5)}?:unchecked(id)
        value*=share(e.whole,e.broken,4.0)
        if(actions)value*=share(e.validCalls,e.invalidCalls,2.0)
        if(structured)value*=share(e.validShape,e.invalidShape,2.0)
        return value.coerceIn(0.02,1.0)
    }

    /**
     * Only failures lower it. Many answers are no merit: they would make the route that is asked most look best for being asked.
     * Old failures fade: an endpoint that was down yesterday would otherwise never be chosen, and so never be seen to work again.
     */
    fun reliability(id:String):Double=synchronized(lock){val s=state(id);(s.successes+2.5)/(s.successes+s.failures*fresh(s.failedAt,FAILURE_HALF_LIFE_MS)+2.5)}
    /** The gateway takes no local allowance, so its use is noted here. */
    fun asked(id:String)=synchronized(lock){state(id).usedAt=now()}
    fun askedAt(id:String):Long=synchronized(lock){state(id).usedAt}
    private fun fresh(at:Long,halfLifeMs:Long)=Math.pow(0.5,(now()-at).coerceAtLeast(0)/halfLifeMs.toDouble())
    /**
     * [firstTokenMs] for choosing a route. A slow measurement drifts back to [neutral] with age so the route is measured
     * again some day; a fast one is believed until the next answer corrects it.
     */
    fun expectedFirstTokenMs(id:String,model:String?,neutral:Double):Double?=synchronized(lock){
        val s=state(id);val m=model?.let{s.models[it]}
        val measured=(if(model==null)s.firstTokenMs else m?.firstTokenMs)?:return null
        if(measured<=neutral)measured else neutral+(measured-neutral)*fresh(m?.successAt?.takeIf{it>0}?:s.successAt,LATENCY_HALF_LIFE_MS)
    }
    fun firstTokenMs(id:String,model:String?=null):Double?=synchronized(lock){state(id).let{s->if(model==null)s.firstTokenMs else s.models[model]?.firstTokenMs}}
    fun lastUsed(id:String,model:String):Long=synchronized(lock){state(id).models[model]?.recent?.lastOrNull()?:0L}
    /** A completed answer on this installation is the only proof that a public route works from this network. */
    fun verified(id:String):Boolean=synchronized(lock){state(id).successAt>0}
    fun observed(id:String):Boolean=synchronized(lock){state(id).checkedAt>0}

    fun view(id:String):View=synchronized(lock){
        val at=now();val s=state(id)
        val provider=PublicProviderCatalog.providers.firstOrNull{it.id==id}
        val cooling=s.cooldownUntil>at
        // A pacing window of seconds is over before anyone reads it; only a real wait is a limited provider.
        val spent=provider!=null&&provider.limits.none{it.perModel}&&
            headroom(provider.copy(limits=provider.limits.filter{it.windowMs>=MINUTE_MS}),"",at)<=0.0
        val status=when{
            cooling&&s.http==429||spent->"rate limited"
            cooling&&s.http in setOf(401,403)->"auth error"
            cooling&&s.reason=="timeout"->"timeout"
            cooling->"unavailable"
            s.successAt==0L->"unverified"
            at-s.successAt<=ONLINE_MS&&s.successAt>=s.failedAt->"online"
            s.successAt>=s.failedAt->"ready"
            else->"degraded"
        }
        View(status,s.http,s.reason,s.model,s.checkedAt.takeIf{it>0},s.firstTokenMs?.toLong(),
            if(cooling)(s.cooldownUntil-at+999)/1000 else null,s.successAt.takeIf{it>0})
    }

    private fun persist(){
        val out=JSONObject()
        val perModel=PublicProviderCatalog.providers.filter{p->p.limits.any{it.perModel}}.mapTo(HashSet()){it.id}
        states.forEach{(id,s)->out.put(id,JSONObject()
            .put("until",s.cooldownUntil).put("confirmed",s.confirmed).put("http",s.http?:JSONObject.NULL).put("reason",s.reason).put("checked",s.checkedAt)
            .put("ok",s.successes).put("fail",s.failures).put("ttft",s.firstTokenMs?:JSONObject.NULL)
            .put("okAt",s.successAt).put("model",s.model).put("failAt",s.failedAt).put("day",s.day).put("count",s.dayCount)
            .put("recent",JSONArray(s.recent.toList().takeLast(MAX_RECENT)))
            .put("models",JSONObject().also{rows->s.models.forEach{(model,m)->
                if(maxOf(m.cooldownUntil,m.imagesUntil)>now()||m.firstTokenMs!=null||m.imagesAt>0||m.strikes>0||id in perModel&&m.recent.isNotEmpty()||!m.evidence.empty)
                rows.put(model,JSONObject().put("until",m.cooldownUntil).put("confirmed",m.confirmed).put("http",m.http?:JSONObject.NULL).put("failAt",m.failedAt).put("ttft",m.firstTokenMs?:JSONObject.NULL)
                    .put("imagesUntil",m.imagesUntil).put("imagesAt",m.imagesAt).put("evidence",m.evidence.json())
                    .put("strikes",m.strikes).put("okAt",m.successAt).also{row->if(id in perModel)row.put("recent",JSONArray(m.recent.toList().takeLast(MAX_RECENT)))})}}))}
        runCatching{save(out.toString())}
    }
    private fun restore(data:JSONObject){
        val at=now()
        data.keys().forEach{id->
            if(id!=GATEWAY&&id !in PublicProviderCatalog.ids)return@forEach
            val o=data.optJSONObject(id)?:return@forEach
            val s=state(id)
            // A clock that moved backwards must not freeze a provider beyond one day, unless the endpoint confirmed a longer wait.
            fun longest(row:JSONObject)=at+if(row.optBoolean("confirmed"))LONGEST_MS else DAY_MS
            s.confirmed=o.optBoolean("confirmed")
            s.cooldownUntil=o.optLong("until").coerceAtMost(longest(o));s.http=(o.opt("http") as? Number)?.toInt()
            s.reason=o.optString("reason").take(40);s.checkedAt=o.optLong("checked").coerceAtMost(at)
            s.successes=o.optDouble("ok",0.0);s.failures=o.optDouble("fail",0.0);s.firstTokenMs=(o.opt("ttft") as? Number)?.toDouble()
            s.successAt=o.optLong("okAt").coerceAtMost(at);s.failedAt=o.optLong("failAt").coerceAtMost(at)
            s.model=o.optString("model").takeIf{PersonalProviderCatalog.validModel(it)}.orEmpty()
            s.day=o.optLong("day");s.dayCount=o.optInt("count").coerceAtLeast(0)
            o.optJSONArray("recent")?.let{rows->for(i in 0 until rows.length())s.recent.addLast(rows.optLong(i))}
            prune(s.recent,at)
            o.optJSONObject("models")?.let{rows->rows.keys().forEach{model->
                val row=rows.optJSONObject(model)
                if(row!=null&&PersonalProviderCatalog.validModel(model))s.models[model]=ModelState(row.optLong("until").coerceAtMost(longest(row)),
                    (row.opt("http") as? Number)?.toInt(),(row.opt("ttft") as? Number)?.toDouble(),row.optLong("failAt").coerceAtMost(at),
                    imagesUntil=row.optLong("imagesUntil").coerceAtMost(at+DAY_MS),imagesAt=row.optLong("imagesAt").coerceAtMost(at),
                    evidence=row.optJSONObject("evidence")?.let{Evidence.of(it,at)}?:Evidence(),confirmed=row.optBoolean("confirmed"),
                    strikes=row.optInt("strikes").coerceIn(0,64),successAt=row.optLong("okAt").coerceAtMost(at)).also{m->
                        // A published allowance per model is spent, whether or not the app was closed since.
                        row.optJSONArray("recent")?.let{times->for(i in 0 until times.length())m.recent.addLast(times.optLong(i))};prune(m.recent,at)}}}
        }
    }
    companion object {
        /** Timing bucket of the existing gateway route; it has no local allowance. */
        const val GATEWAY="gateway"
        private const val MINUTE_MS=60_000L
        private const val HOUR_MS=60*MINUTE_MS
        private const val DAY_MS=24*HOUR_MS
        private const val LONGEST_MS=QuotaReset.LONGEST_SECONDS*1000
        private val IMAGE_REFUSALS=setOf(400,415,422)
        private const val HISTORY_MS=HOUR_MS
        private const val LONGEST_STRIKE_MS=2*HOUR_MS
        private const val FAILURE_HALF_LIFE_MS=6*HOUR_MS
        /** One slow start must not keep a route unasked, and so unmeasured, for the rest of the day. */
        private const val LATENCY_HALF_LIFE_MS=HOUR_MS
        private const val ONLINE_MS=15*MINUTE_MS
        private const val DECAY=0.85
        private const val FADE=0.95
        internal const val UNCHECKED=0.8
        private const val BEST_CHECKED=0.9
        private const val MAX_RECENT=120
        private const val MAX_MODEL_STATES=80
    }
}
