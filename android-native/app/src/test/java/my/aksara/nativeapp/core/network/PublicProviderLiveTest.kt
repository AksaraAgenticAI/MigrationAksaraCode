package my.aksara.nativeapp.core.network

import java.io.File
import java.io.IOException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.OkHttpClient
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assume.assumeTrue
import org.junit.Test

/**
 * Opt-in check of the real public endpoints through the production engine, prompt and wire code. Skipped unless
 * AKSARA_LIVE_PUBLIC_PROVIDERS names provider ids ("all" for every one); scripts/verify-public-providers.sh runs
 * it and prints the report. Fixed synthetic questions only. It records what happened instead of asserting that
 * third-party services are up, and it never counts as evidence from a physical device.
 */
class PublicProviderLiveTest {
    private class Case(val name:String,val question:String,val history:List<String> = emptyList(),val actions:List<String> = emptyList(),val quick:Boolean=false,val image:Boolean=false)
    private val cases=listOf(
        Case("malay","Kenapa langit berwarna biru? Jawab dalam dua ayat.",quick=true),
        Case("english","Why do satellites stay in orbit? Answer in two sentences."),
        Case("mixed","App Android aku selalu kena kill sebab memory. Apa first step nak debug?"),
        Case("code","Write a Python function that returns the three most common words in a text."),
        Case("reasoning","A train leaves at 14:35 and the trip takes 2 hours 50 minutes. When does it arrive?"),
        Case("context","Dan apa warna dia?",listOf("Kucing contoh aku nama Comel, warnanya oren.","Comelnya nama tu!")),
        Case("json","Reply with only a JSON object with keys city and country for Kuala Lumpur."),
        Case("tool","What is the current Bitcoin price?",actions=listOf("today.crypto")),
        Case("vision","What colour fills this picture? Answer with one word.",image=true)
    )
    @Test fun report()=runBlocking{
        val wanted=System.getenv("AKSARA_LIVE_PUBLIC_PROVIDERS").orEmpty().split(',').map{it.trim()}.filter{it.isNotEmpty()}
        assumeTrue("Live provider check not requested",wanted.isNotEmpty())
        val selected=PublicProviderCatalog.providers.filter{"all" in wanted||it.id in wanted}
        val named=System.getenv("AKSARA_LIVE_CASES").orEmpty().split(',').filter{it.isNotBlank()}
        val chosen=cases.filter{if(named.isEmpty())it.quick else "all" in named||it.name in named}
        val brain=AksaraBrain.parse(File("src/main/assets/aksara-brain.json").readText())
        val out=JSONObject()
        selected.map{provider->async(Dispatchers.IO){provider.id to check(provider,chosen,brain)}}.awaitAll().forEach{(id,row)->out.put(id,row)}
        File(System.getenv("AKSARA_LIVE_REPORT")?:"build/public-provider-report.json").also{it.absoluteFile.parentFile.mkdirs()}.writeText(out.toString(1))
    }
    private suspend fun check(provider:PublicProviderCatalog.Provider,chosen:List<Case>,brain:AksaraBrain):JSONObject{
        val row=JSONObject();val refusals=JSONArray()
        val wire=PublicInferenceWire(OkHttpClient.Builder().addNetworkInterceptor{chain->chain.proceed(chain.request()).also{r->
            if(r.code!=200)refusals.put(chain.request().url.encodedPath+" HTTP "+r.code)}}.build())
        val models=try{wire.models(provider)}catch(e:IOException){row.put("catalogueError",e.javaClass.simpleName+": "+e.message);emptyList()}
        row.put("eligibleModels",models.size).put("models",JSONArray(models.take(12).map{it.id}))
        val health=PublicProviderHealth()
        val engine=PublicInferenceEngine({p,notice,frame,actions,knowledge->NativePromptAssembler.system(brain,p,notice,frame,actions,knowledge=knowledge)},
            health,PublicModelDirectory({models},CoroutineScope(Dispatchers.Unconfined)),wire,{it==provider.id})
        val results=JSONObject()
        for(case in chosen){
            if(case.history.isNotEmpty()&&!provider.conversationContext){results.put(case.name,"not sent: standalone questions only");continue}
            if(case.image&&models.none{it.vision}){results.put(case.name,"not sent: no eligible model reads images");continue}
            val payload=JSONObject().put("question",case.question).put("contextFallback",true).put("equalProviderPool",true).put("webSearchEnabled",false)
                .put("history",JSONArray(case.history.mapIndexed{i,t->JSONObject().put("role",if(i%2==0)"user" else "assistant").put("content",t)}))
            if(case.image)payload.put("imageFallbackConsent",true).put("media",JSONArray().put(JSONObject().put("mimeType","image/png").put("data",RED_SQUARE_PNG)))
            if(case.actions.isNotEmpty())payload.put("nativeIntentRouting",true).put("allowedNativeHandoffActions",JSONArray(case.actions))
            val before=refusals.length()
            val started=System.nanoTime();fun ms()=(System.nanoTime()-started)/1_000_000
            var chunks=0;var first:Long?=null
            val result=JSONObject()
            val finished=withTimeoutOrNull(60_000){
                try{
                    engine.chat(payload){flow{throw ApiFailure(503,GATEWAY)}}.collect{event->
                        if(event is ChatEvent.Delta){chunks++;if(first==null)first=ms()}
                        if(event is ChatEvent.Done)result.put("ok",true).put("model",event.model).put("action",event.actionTurn?.calls?.map{it.name}?.toString()?:JSONObject.NULL).put("reply",event.reply.take(400))
                    }
                }catch(e:IOException){result.put("ok",false).put("error",if(e.message!=GATEWAY)e.javaClass.simpleName+": "+e.message
                    else if(refusals.length()>before)"every tried model refused; see refusals" else "not asked: no reachable model outside its cooldown")}
            }
            if(finished==null)result.put("ok",false).put("error","no complete answer within 60 s")
            results.put(case.name,result.put("firstTextMs",first?:JSONObject.NULL).put("totalMs",ms()).put("chunks",chunks))
        }
        return row.put("cases",results).put("status",health.view(provider.id).status).put("refusals",refusals)
    }
    private companion object{
        const val GATEWAY="The gateway is not part of this check"
        /** A generated 128 by 128 plain red picture. */
        const val RED_SQUARE_PNG="iVBORw0KGgoAAAANSUhEUgAAAIAAAACACAIAAABMXPacAAAAyElEQVR42u3RQREAAAjDsEmYf3VIQQY8clcFTabVYbEAAAABACAAAAQAgAAAEAAAAgBAAAAIAAABACAAAAQAgAAAEAAAAgBAAAAIAAABACAAAAQAgAAAEAAAAgBAAAAIAAABACAAAAQAgAAAEAAAAgBAAAAAcAEAAAEAIAAABACAAAAQAAACAEAAAAgAAAEAIAAABACAAAAQAAACAEAAAAgAAAEAIAAABACAAAAQAAACAEAAAAgAAAEAIAAABACAAAAQAAAC8KEFyLMDwSO0FwoAAAAASUVORK5CYII="
    }
}
