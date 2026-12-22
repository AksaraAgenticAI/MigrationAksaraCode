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
    private class ModelState(var cooldownUntil:Long=0,var http:Int?=null,var firstTokenMs:Double?=null,var failedAt:Long=0,val recent:ArrayDeque<Long> = ArrayDeque())
    private class State(
        var cooldownUntil:Long=0,var http:Int?=null,var reason:String="",var checkedAt:Long=0,
        var successes:Double=0.0,var failures:Double=0.0,var firstTokenMs:Double?=null,
        var successAt:Long=0,var model:String="",var failedAt:Long=0,var usedAt:Long=0,
        var day:Long=0,var dayCount:Int=0,var active:Int=0,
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
    fun available(provider:PublicProviderCatalog.Provider,model:String):Double? = synchronized(lock){
        val at=now();val s=state(provider.id)
        if(s.cooldownUntil>at||(s.models[model]?.cooldownUntil?:0)>at||s.active>=provider.concurrency)return null
        headroom(provider,model,at).takeIf{it>0.0}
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

    fun success(id:String,model:String,firstTokenMs:Long)=synchronized(lock){
        val at=now();val s=state(id)
        s.successes=s.successes*DECAY+1;s.failures*=DECAY
        fun averaged(old:Double?)=old?.let{it*0.7+firstTokenMs*0.3}?:firstTokenMs.toDouble()
        s.firstTokenMs=averaged(s.firstTokenMs)
        s.successAt=at;s.checkedAt=at;s.model=model;s.http=200;s.reason="session_inference";s.cooldownUntil=0
        if(model.isNotEmpty())s.models.getOrPut(model){ModelState()}.let{it.cooldownUntil=0;it.firstTokenMs=averaged(it.firstTokenMs)}
        persist()
    }
    /** The endpoint answered but reported that this was the last request of its current allowance. */
    fun spent(id:String,model:String,seconds:Long)=synchronized(lock){
        val until=now()+(seconds*1000).coerceIn(1_000L,DAY_MS);val s=state(id)
        s.models.getOrPut(model){ModelState()}.let{it.cooldownUntil=maxOf(it.cooldownUntil,until)}
        if(PublicProviderCatalog.providers.firstOrNull{it.id==id}?.limits?.any{it.perModel}!=true){s.http=429;s.reason="rate_limit";s.cooldownUntil=maxOf(s.cooldownUntil,until)}
        persist()
    }
    /** A definite refusal or an interrupted answer. [retryAfterSeconds] from the endpoint always wins. */
    fun failure(id:String,model:String,http:Int?,reason:String,retryAfterSeconds:Long?=null)=synchronized(lock){
        val at=now();val s=state(id)
        val scope=scope(id,model,http,s)
        s.failedAt=at;s.checkedAt=at
        val pause=retryAfterSeconds?.let{it*1000}?:pause(id,http,s,at)
        val until=at+pause.coerceIn(1_000L,DAY_MS)
        val m=s.models.getOrPut(model){ModelState()}
        m.cooldownUntil=maxOf(m.cooldownUntil,until);m.http=http;m.failedAt=at
        if(scope==Scope.PROVIDER){
            s.failures=s.failures*DECAY+1;s.successes*=DECAY
            s.http=http;s.reason=reason;s.model=model;s.cooldownUntil=maxOf(s.cooldownUntil,until)
        }
        if(s.models.size>MAX_MODEL_STATES)s.models.entries.sortedBy{it.value.cooldownUntil}.take(s.models.size-MAX_MODEL_STATES).map{it.key}.forEach(s.models::remove)
        persist()
    }
    private fun scope(id:String,model:String,http:Int?,s:State):Scope=when(http){
        // Payment, unknown-model and request-shape answers concern the model that was asked for.
        400,402,404,410,413,422->Scope.MODEL
        // No account exists, so once anything has been answered an access refusal is about that model.
        401,403->if(s.successAt>0)Scope.MODEL else Scope.PROVIDER
        429->if(PublicProviderCatalog.providers.firstOrNull{it.id==id}?.limits?.any{it.perModel}==true)Scope.MODEL else Scope.PROVIDER
        // An endpoint that serves many upstreams relays the outage of one. A second one since its last answer is the endpoint's own.
        in 500..599->if(s.successAt>0&&s.models.none{(other,m)->other!=model&&(m.http?:0)>=500&&m.failedAt>=s.successAt})Scope.MODEL else Scope.PROVIDER
        else->Scope.PROVIDER
    }
    private fun pause(id:String,http:Int?,s:State,at:Long):Long=when(http){
        null->20_000L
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

    fun reliability(id:String):Double=synchronized(lock){val s=state(id);(s.successes+2)/(s.successes+s.failures+2.5)}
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
        states.forEach{(id,s)->out.put(id,JSONObject()
            .put("until",s.cooldownUntil).put("http",s.http?:JSONObject.NULL).put("reason",s.reason).put("checked",s.checkedAt)
            .put("ok",s.successes).put("fail",s.failures).put("ttft",s.firstTokenMs?:JSONObject.NULL)
            .put("okAt",s.successAt).put("model",s.model).put("failAt",s.failedAt).put("day",s.day).put("count",s.dayCount)
            .put("recent",JSONArray(s.recent.toList().takeLast(MAX_RECENT)))
            .put("models",JSONObject().also{rows->s.models.forEach{(model,m)->if(m.cooldownUntil>now()||m.firstTokenMs!=null)
                rows.put(model,JSONObject().put("until",m.cooldownUntil).put("ttft",m.firstTokenMs?:JSONObject.NULL))}}))}
        runCatching{save(out.toString())}
    }
    private fun restore(data:JSONObject){
        val at=now()
        data.keys().forEach{id->
            if(id!=GATEWAY&&id !in PublicProviderCatalog.ids)return@forEach
            val o=data.optJSONObject(id)?:return@forEach
            val s=state(id)
            // A clock that moved backwards must not freeze a provider beyond one day.
            s.cooldownUntil=o.optLong("until").coerceAtMost(at+DAY_MS);s.http=(o.opt("http") as? Number)?.toInt()
            s.reason=o.optString("reason").take(40);s.checkedAt=o.optLong("checked").coerceAtMost(at)
            s.successes=o.optDouble("ok",0.0);s.failures=o.optDouble("fail",0.0);s.firstTokenMs=(o.opt("ttft") as? Number)?.toDouble()
            s.successAt=o.optLong("okAt").coerceAtMost(at);s.failedAt=o.optLong("failAt").coerceAtMost(at)
            s.model=o.optString("model").takeIf{PersonalProviderCatalog.validModel(it)}.orEmpty()
            s.day=o.optLong("day");s.dayCount=o.optInt("count").coerceAtLeast(0)
            o.optJSONArray("recent")?.let{rows->for(i in 0 until rows.length())s.recent.addLast(rows.optLong(i))}
            prune(s.recent,at)
            o.optJSONObject("models")?.let{rows->rows.keys().forEach{model->
                val row=rows.optJSONObject(model)
                if(row!=null&&PersonalProviderCatalog.validModel(model))s.models[model]=ModelState(row.optLong("until").coerceAtMost(at+DAY_MS),
                    firstTokenMs=(row.opt("ttft") as? Number)?.toDouble())}}
        }
    }
    companion object {
        /** Timing bucket of the existing gateway route; it has no local allowance. */
        const val GATEWAY="gateway"
        private const val MINUTE_MS=60_000L
        private const val HOUR_MS=60*MINUTE_MS
        private const val DAY_MS=24*HOUR_MS
        private const val HISTORY_MS=HOUR_MS
        private const val ONLINE_MS=15*MINUTE_MS
        private const val DECAY=0.85
        private const val MAX_RECENT=120
        private const val MAX_MODEL_STATES=80
    }
}
