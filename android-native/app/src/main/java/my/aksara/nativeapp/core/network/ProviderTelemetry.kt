package my.aksara.nativeapp.core.network

import android.content.Context
import android.content.SharedPreferences
import java.time.LocalDate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/** Observed metadata only. No prompts, keys, response bodies or billing guesses are retained. */
data class ProviderUsage(val input:Long?,val output:Long?,val total:Long?,val costUsd:Double?=null,val reasoning:Long?=null,val cachedInput:Long?=null,val calls:Int?=null,val reportedCalls:Int?=null){
    fun toJson()=JSONObject().apply{input?.let{put("input",it)};output?.let{put("output",it)};total?.let{put("total",it)};costUsd?.let{put("costUsd",it)};reasoning?.let{put("reasoning",it)};cachedInput?.let{put("cachedInput",it)};calls?.let{put("calls",it)};reportedCalls?.let{put("reportedCalls",it)}}
    fun merge(other:ProviderUsage)=ProviderUsage(other.input?:input,other.output?:output,other.total?:total,other.costUsd?:costUsd,other.reasoning?:reasoning,other.cachedInput?:cachedInput,other.calls?:calls,other.reportedCalls?:reportedCalls)
    companion object {
        private fun count(row:JSONObject?,key:String):Long?=(row?.opt(key) as? Number)?.toDouble()?.takeIf{it.isFinite()&&it>=0&&it<=1_000_000_000&&it%1==0.0}?.toLong()
        private fun cost(row:JSONObject?,key:String):Double?=(row?.opt(key) as? Number)?.toDouble()?.takeIf{it.isFinite()&&it>=0&&it<=1_000_000}
        fun parse(row:JSONObject?):ProviderUsage?{
            val input=count(row,"input");val output=count(row,"output")
            // Provider token semantics differ (e.g. Gemini reasoning). A missing total is unknown.
            val total=count(row,"total")
            val price=cost(row,"costUsd");val reasoning=count(row,"reasoning");val cachedInput=count(row,"cachedInput")
            val calls=count(row,"calls")?.takeIf{it in 1..16}?.toInt();val reportedCalls=count(row,"reportedCalls")?.takeIf{calls!=null&&it in 0..calls.toLong()}?.toInt()
            return if(input==null&&output==null&&total==null&&price==null&&reasoning==null&&cachedInput==null&&calls==null)null else ProviderUsage(input,output,total,price,reasoning,cachedInput,calls,reportedCalls)
        }
        fun fromProvider(provider:String,event:JSONObject):ProviderUsage?{
            val row=when(provider){
                "gemini"->event.optJSONObject("usageMetadata")
                "anthropic"->event.optJSONObject("message")?.optJSONObject("usage")?:event.optJSONObject("usage")
                else->event.optJSONObject("usage")?:event.optJSONObject("x_groq")?.optJSONObject("usage")
            }?:return null
            val input=count(row,when(provider){"gemini"->"promptTokenCount";"anthropic"->"input_tokens";else->"prompt_tokens"})
            val output=count(row,when(provider){"gemini"->"candidatesTokenCount";"anthropic"->"output_tokens";else->"completion_tokens"})
            val total=count(row,if(provider=="gemini")"totalTokenCount" else "total_tokens")
            val price=if(provider=="openrouter")cost(row,"cost")else null
            val reasoning=if(provider=="gemini")count(row,"thoughtsTokenCount")else count(row.optJSONObject("completion_tokens_details"),"reasoning_tokens")
            val cachedInput=when(provider){"gemini"->count(row,"cachedContentTokenCount");"anthropic"->count(row,"cache_read_input_tokens");else->count(row.optJSONObject("prompt_tokens_details"),"cached_tokens")}
            return if(input==null&&output==null&&total==null&&price==null&&reasoning==null&&cachedInput==null)null else ProviderUsage(input,output,total,price,reasoning,cachedInput)
        }
    }
}
data class ProviderQuota(val remaining:Long?,val limit:Long?,val reset:String?){
    companion object{
        fun parse(row:JSONObject?):ProviderQuota?{
            if(row==null)return null
            fun count(k:String)=(row.opt(k) as? Number)?.toDouble()?.takeIf{it.isFinite()&&it in 0.0..1e12&&it%1==0.0}?.toLong()
            val remaining=count("remaining");val limit=count("limit")?.takeIf{it>0}
            val reset=(row.opt("reset") as? String)?.takeIf{it.matches(Regex("[0-9a-zA-Z. :+-]{1,40}"))}
            return if(remaining==null&&limit==null&&reset==null)null else ProviderQuota(remaining,limit,reset)
        }
    }
}
internal data class ProviderTelemetryRow(
    val usage:ProviderUsage?=null,val observedTokens:Long=0,val reportedReplies:Int=0,
    val http:Int?=null,val rateRemaining:Long?=null,val rateLimit:Long?=null,
    val reset:String?=null,val quotaAt:Long?=null,val balance:String?=null,val balanceAt:Long?=null,
    val day:String="",val month:String="",val dailyTokens:Long=0,val monthlyTokens:Long=0,val totalsObserved:Boolean=false
)
internal object ProviderTelemetry{
    private val mutable=MutableStateFlow<Map<String,ProviderTelemetryRow>>(emptyMap())
    val state=mutable.asStateFlow()
    private val ids=setOf("gemini","groq","workers_ai","openrouter","sealion","crowllm","apisfreellm","nararouter","ai_horde","llmfaucet","kilo","ovhcloud","blockrun","byok_openai","byok_anthropic","byok_gemini","byok_deepseek","byok_openrouter","byok_groq","byok_mistral")
    private val lock=Any()
    private var prefs:SharedPreferences?=null
    fun initialize(context:Context)=synchronized(lock){
        if(prefs!=null)return@synchronized
        val p=context.applicationContext.getSharedPreferences("aksara_provider_usage_v1",Context.MODE_PRIVATE)
        prefs=p
        val restored=ids.mapNotNull{id->
            val usage=runCatching{p.getString(id+".usage",null)?.let{ProviderUsage.parse(JSONObject(it))}}.getOrNull()
            val totals=p.contains(id+".day")
            if(!totals&&usage==null)null else id to ProviderTelemetryRow(usage=usage,day=p.getString(id+".day","").orEmpty(),month=p.getString(id+".month","").orEmpty(),dailyTokens=p.getLong(id+".daily",0).coerceAtLeast(0),monthlyTokens=p.getLong(id+".monthly",0).coerceAtLeast(0),totalsObserved=totals)
        }.toMap()
        mutable.value=restored+mutable.value
    }
    private val client=my.aksara.nativeapp.core.network.SharedHttp.builder().connectTimeout(10,TimeUnit.SECONDS).readTimeout(10,TimeUnit.SECONDS)
        .callTimeout(15,TimeUnit.SECONDS).followRedirects(false).followSslRedirects(false).retryOnConnectionFailure(false).build()
    private fun change(id:String,transform:(ProviderTelemetryRow)->ProviderTelemetryRow){
        if(id !in ids)return
        synchronized(lock){mutable.update{old->old+(id to transform(old[id]?:ProviderTelemetryRow()))}}
    }
    fun observe(id:String,usage:ProviderUsage?,quota:ProviderQuota?=null){
        if(id !in ids)return
        val total=usage?.total
        val day=LocalDate.now().toString();val month=day.take(7)
        synchronized(lock){
            change(id){old->
                val next=old.copy(http=200,usage=usage?:old.usage,observedTokens=old.observedTokens+(total?:0),reportedReplies=old.reportedReplies+if(total!=null)1 else 0,
                    day=day,month=month,dailyTokens=(if(old.day==day)old.dailyTokens else 0)+(total?:0),
                    monthlyTokens=(if(old.month==month)old.monthlyTokens else 0)+(total?:0),totalsObserved=old.totalsObserved||total!=null)
                if(quota==null)next else next.copy(rateRemaining=quota.remaining,rateLimit=quota.limit,reset=quota.reset,quotaAt=System.currentTimeMillis())
            }
            val row=mutable.value[id]?:return@synchronized
            runCatching{prefs?.edit()?.apply{
                if(row.totalsObserved)putString(id+".day",row.day).putString(id+".month",row.month).putLong(id+".daily",row.dailyTokens).putLong(id+".monthly",row.monthlyTokens)
                row.usage?.let{putString(id+".usage",it.toJson().toString())}
            }?.apply()}
        }
    }
    fun http(id:String,response:Response){
        val remaining=response.header("x-ratelimit-remaining-tokens")?.toLongOrNull()?.takeIf{it>=0}
        val limit=response.header("x-ratelimit-limit-tokens")?.toLongOrNull()?.takeIf{it>0}
        val reset=response.header("x-ratelimit-reset-tokens")?.takeIf{it.matches(Regex("[0-9a-zA-Z. :+-]{1,40}"))}
        change(id){it.copy(http=response.code,rateRemaining=remaining,rateLimit=limit,reset=reset,quotaAt=System.currentTimeMillis())}
    }
    fun clear(id:String)=synchronized(lock){
        mutable.update{it-id}
        prefs?.edit()?.remove(id+".day")?.remove(id+".month")?.remove(id+".daily")?.remove(id+".monthly")?.remove(id+".usage")?.apply()
    }
    fun clearAll()=synchronized(lock){mutable.value=emptyMap();prefs?.edit()?.clear()?.apply();Unit}
    fun balanceUnavailable(id:String){change(id){it.copy(balance=null,balanceAt=System.currentTimeMillis())}}
    suspend fun refreshBalance(provider:String,key:String)=withContext(Dispatchers.IO){
        require(PersonalProviderCatalog.validKey(key))
        val url=when(provider){"deepseek"->"https://api.deepseek.com/user/balance";"openrouter"->"https://openrouter.ai/api/v1/key";else->return@withContext}
        client.newCall(Request.Builder().url(url).header("Authorization","Bearer "+key).get().build()).execute().use{r->
            if(!r.isSuccessful){balanceUnavailable("byok_"+provider);return@withContext}
            val source=r.body?.source()?:return@withContext
            if(source.request(65537))throw java.io.IOException("Balance metadata too large")
            val json=JSONObject(source.readUtf8())
            val balance=if(provider=="deepseek"){
                val rows=json.optJSONArray("balance_infos")
                (0 until minOf(rows?.length()?:0,8)).mapNotNull{i->
                    val row=rows?.optJSONObject(i)?:return@mapNotNull null
                    val currency=row.optString("currency").takeIf{it in setOf("USD","CNY")}?:return@mapNotNull null
                    val amount=row.optString("total_balance").takeIf{it.matches(Regex("[0-9]{1,12}(\\.[0-9]{1,8})?"))}?:return@mapNotNull null
                    currency+" "+amount
                }.joinToString(" · ").ifBlank{null}
            }else{
                val data=json.optJSONObject("data")
                val amount=(data?.opt("limit_remaining") as? Number)?.toDouble()?.takeIf{it.isFinite()&&it>=0}
                amount?.let{"USD "+it+" (key limit)"}?:if(data?.has("limit")==true&&data.isNull("limit"))"No key spending limit" else null
            }
            change("byok_"+provider){it.copy(balance=balance,balanceAt=System.currentTimeMillis())}
        }
    }
}
