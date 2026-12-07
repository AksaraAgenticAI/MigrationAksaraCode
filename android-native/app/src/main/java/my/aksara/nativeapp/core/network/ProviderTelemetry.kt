package my.aksara.nativeapp.core.network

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
data class ProviderUsage(val input:Long?,val output:Long?,val total:Long?,val costUsd:Double?=null){
    fun merge(other:ProviderUsage)=ProviderUsage(other.input?:input,other.output?:output,other.total?:total,other.costUsd?:costUsd)
    companion object {
        private fun count(row:JSONObject?,key:String):Long?=(row?.opt(key) as? Number)?.toDouble()?.takeIf{it.isFinite()&&it>=0&&it<=1_000_000_000&&it%1==0.0}?.toLong()
        private fun cost(row:JSONObject?,key:String):Double?=(row?.opt(key) as? Number)?.toDouble()?.takeIf{it.isFinite()&&it>=0&&it<=1_000_000}
        fun parse(row:JSONObject?):ProviderUsage?{
            val input=count(row,"input");val output=count(row,"output")
            val total=count(row,"total")?:if(input!=null&&output!=null)input+output else null
            val price=cost(row,"costUsd")
            return if(input==null&&output==null&&total==null&&price==null)null else ProviderUsage(input,output,total,price)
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
            return if(input==null&&output==null&&total==null&&price==null)null else ProviderUsage(input,output,total,price)
        }
    }
}
internal data class ProviderTelemetryRow(
    val usage:ProviderUsage?=null,val observedTokens:Long=0,val reportedReplies:Int=0,
    val http:Int?=null,val rateRemaining:Long?=null,val rateLimit:Long?=null,
    val reset:String?=null,val quotaAt:Long?=null,val balance:String?=null,val balanceAt:Long?=null
)
internal object ProviderTelemetry{
    private val mutable=MutableStateFlow<Map<String,ProviderTelemetryRow>>(emptyMap())
    val state=mutable.asStateFlow()
    private val client=OkHttpClient.Builder().connectTimeout(10,TimeUnit.SECONDS).readTimeout(10,TimeUnit.SECONDS)
        .callTimeout(15,TimeUnit.SECONDS).followRedirects(false).followSslRedirects(false).retryOnConnectionFailure(false).build()
    private fun change(id:String,transform:(ProviderTelemetryRow)->ProviderTelemetryRow){
        if(!id.matches(Regex("[a-z_]{2,40}"))||id=="aksara_local")return
        mutable.update{old->old+(id to transform(old[id]?:ProviderTelemetryRow()))}
    }
    fun observe(id:String,usage:ProviderUsage?){
        val total=usage?.total?:usage?.let{if(it.input!=null&&it.output!=null)it.input+it.output else null}
        change(id){it.copy(http=200,usage=usage,observedTokens=it.observedTokens+(total?:0),reportedReplies=it.reportedReplies+if(total!=null)1 else 0)}
    }
    fun http(id:String,response:Response){
        val remaining=response.header("x-ratelimit-remaining-tokens")?.toLongOrNull()?.takeIf{it>=0}
        val limit=response.header("x-ratelimit-limit-tokens")?.toLongOrNull()?.takeIf{it>0}
        val reset=response.header("x-ratelimit-reset-tokens")?.takeIf{it.matches(Regex("[0-9a-zA-Z. :+-]{1,40}"))}
        change(id){it.copy(http=response.code,rateRemaining=remaining,rateLimit=limit,reset=reset,quotaAt=System.currentTimeMillis())}
    }
    fun clear(id:String){mutable.update{it-id}}
    fun clearAll(){mutable.value=emptyMap()}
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
