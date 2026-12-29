package my.aksara.nativeapp.core.network

import org.json.JSONArray
import org.json.JSONObject

/**
 * What the gateway measured about its own providers, kept here because a gateway instance forgets it when it stops.
 * Counts, times and provider names only: never a question, an answer or a key. The gateway uses it for the request
 * that carries it and for nobody else.
 */
internal class GatewayRouteMemory(
    private val now:()->Long={System.currentTimeMillis()},
    private val save:(String)->Unit={},
    restored:String?=null,
    /** Useful and not useful answers of a provider, as the owner marked them. */
    private val ratings:(String)->Pair<Int,Int> = {0 to 0}
){
    private class Row(val numbers:JSONObject,val at:Long,val revision:String)
    private val rows=HashMap<String,Row>()
    private var revisions=emptyMap<String,String>()
    /** When the gateway last said that it has no main provider. */
    private var missing:Long?=null
    init{restored?.let{runCatching{val saved=JSONObject(it);saved.keys().forEach{id->
        saved.getJSONObject(id).let{row->if(id in NativeRequestPolicy.memoryProposalProviders)rows[id]=Row(clean(row.getJSONObject("n")),row.getLong("at"),row.optString("rev"))}}}}}

    /** The rows for one request. [current] names the key in use by its random revision; another key has another allowance. */
    @Synchronized fun rows(current:Map<String,String>):JSONArray{
        revisions=current
        val at=now()
        rows.entries.removeAll{(id,row)->row.revision!=current[id].orEmpty()||at-row.at !in 0 until LASTS_MS}
        return JSONArray().also{out->NativeRequestPolicy.memoryProposalProviders.forEach{id->
            val row=rows[id];val (good,bad)=ratings(id)
            if(row==null&&bad==0)return@forEach
            val sent=JSONObject().put("provider",id)
            if(row!=null){
                val passed=at-row.at
                NUMBERS.forEach{sent.put(it,row.numbers.optLong(it))}
                sent.put("refused",row.numbers.optBoolean("refused"))
                AGES.forEach{key->if(row.numbers.has(key))sent.put(key,row.numbers.getLong(key)+passed)}
                (row.numbers.optLong("wait")-passed).takeIf{it>0}?.let{sent.put("wait",it)}
            }
            if(bad>0)sent.put("quality",(good+3.0)/(good+bad+3.0))
            out.put(sent)
        }}
    }
    /** The gateway's newest measurements, returned with an answer to a request that carried the keys [used]. What an older key experienced says nothing about the one that replaced it. */
    @Synchronized fun learn(told:JSONArray?,used:Map<String,String>,mainReady:Boolean){
        val at=now()
        for(i in 0 until minOf(told?.length()?:0,32)){
            val row=told?.optJSONObject(i)?:continue
            val id=row.optString("provider").takeIf{it in NativeRequestPolicy.memoryProposalProviders}?:continue
            val revision=used[id].orEmpty()
            if(revision!=revisions[id].orEmpty())continue
            rows[id]=Row(clean(row),at,revision)
        }
        if(told==null)return
        // Only the gateway knows whether the main provider is set up. Rows that leave it out may come from work that is
        // limited to another provider, or from an instance that has not asked it yet.
        if(mainReady)missing=null else{missing=at;rows.remove(MAIN)}
        save(JSONObject().also{o->rows.forEach{(id,row)->o.put(id,JSONObject().put("n",row.numbers).put("at",row.at).put("rev",row.revision))}}.toString())
    }
    /** Authoritative health says the key is configured. Never erase an observed provider wait. */
    @Synchronized fun confirmMainConfigured(){missing=null}
    /** Whether the gateway should be asked first because its main provider can answer: not while that rests, and not while
     * the gateway recently said that it is not set up there. */
    @Synchronized fun mainAvailable():Boolean{
        val at=now()
        val row=rows[MAIN]?.takeIf{at-it.at in 0 until LASTS_MS}?:return missing?.let{at-it !in 0 until MISSING_MS}?:true
        return row.numbers.optLong("wait")<=at-row.at
    }
    private fun clean(row:JSONObject)=JSONObject().also{o->
        NUMBERS.forEach{o.put(it,row.optLong(it).coerceIn(0,600_000))}
        (AGES+"wait").forEach{key->if(row.has(key))o.put(key,row.optLong(key).coerceIn(0,LASTS_MS))}
        o.put("refused",row.optBoolean("refused"))
    }
    companion object{
        private val NUMBERS=listOf("ok","fail","ms","firstMs")
        private val AGES=listOf("age","askedAge")
        val MAIN=AdaptiveProviders.all.single{it.access==AdaptiveProviders.Access.GATEWAY}.id
        /** The model of its Claw Free plan, which takes over a project when the credit is empty. */
        const val MAIN_PLAN="ilmu-nemo-nano"
        private const val MISSING_MS=10*60_000L
        /** Older numbers say little about today, and a provider without any is asked once again. */
        const val LASTS_MS=24*3_600_000L
    }
}

/** The key revisions that one request carried, kept with it until its answer. */
internal class GatewayRouteKeys(val revisions:Map<String,String>)
