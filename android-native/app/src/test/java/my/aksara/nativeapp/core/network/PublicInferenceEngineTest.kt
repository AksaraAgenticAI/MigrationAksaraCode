package my.aksara.nativeapp.core.network

import java.io.IOException
import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test

/** Routing, consent and no-replay behaviour with a synthetic network standing in for every provider. */
class PublicInferenceEngineTest {
    private class Call(val provider:String,val body:JSONObject,val raw:String)
    private val web=MockWebServer()
    private val calls=CopyOnWriteArrayList<Call>()
    private var answer:(String,JSONObject)->MockResponse={_,_->reply("jawapan")}
    private var clock=86_400_000L*20_000
    private var tick=0L
    private var approved=PublicProviderCatalog.ids
    private var gatewayCalls=0
    private val catalogues=HashMap<String,List<PublicProviderCatalog.Model>>()
    private val health=PublicProviderHealth({clock})
    private val prompts=CopyOnWriteArrayList<String>()
    private lateinit var engine:PublicInferenceEngine

    @Before fun start(){
        ProviderCompatibility.resetForTest()
        web.dispatcher=object:Dispatcher(){override fun dispatch(request:RecordedRequest):MockResponse{
            val host=request.path!!.split('/')[1]
            val raw=request.body.readUtf8()
            val id=PublicProviderCatalog.providers.first{it.base.contains(host)||it.alternateBase?.contains(host)==true}.id
            calls+=Call(id,JSONObject(raw),raw)
            return answer(id,calls.last().body)
        }}
        web.start()
        val client=OkHttpClient.Builder().addInterceptor{chain->
            val url=chain.request().url
            chain.proceed(chain.request().newBuilder().url(web.url("/"+url.host+url.encodedPath)).build())
        }.build()
        val directory=PublicModelDirectory({p->catalogues[p.id]?:throw IOException("offline")},CoroutineScope(Dispatchers.Unconfined),{clock})
        engine=PublicInferenceEngine({prepared,notice,frame,actions,full->
            ("AKSARA"+(if(full)"" else " COMPACT")+" "+prepared.optString("memoryNotes")+notice+frame?.instruction().orEmpty()+actions.joinToString()).also{prompts+=it}
        },health,directory,PublicInferenceWire(client),{it in approved},{tick})
    }
    @After fun stop(){web.shutdown()}

    private fun delta(text:String)="data: "+JSONObject().put("choices",JSONArray().put(JSONObject().put("delta",JSONObject().put("content",text))))+"\n\n"
    private val finish="data: {\"choices\":[{\"delta\":{},\"finish_reason\":\"stop\"}]}\n\ndata: [DONE]\n\n"
    private fun reply(text:String)=MockResponse().setHeader("Content-Type","text/event-stream").setBody(delta(text)+finish)
    private fun status(code:Int)=MockResponse().setResponseCode(code)
    private fun payload(question:String="Kenapa langit biru?")=JSONObject().put("question",question).put("contextFallback",true).put("equalProviderPool",true)
    private fun history(vararg rows:String)=JSONArray().also{a->rows.forEachIndexed{i,t->a.put(JSONObject().put("role",if(i%2==0)"user" else "assistant").put("content",t))}}
    private fun gateway(failure:IOException?=null,partial:String?=null)=flow<ChatEvent>{
        gatewayCalls++
        partial?.let{emit(ChatEvent.Delta(it))}
        failure?.let{throw it}
        emit(ChatEvent.Done("dari gateway","groq",emptyList(),model="llama"))
    }
    private fun run(payload:JSONObject=payload(),failure:IOException?=null,partial:String?=null,sink:MutableList<ChatEvent> = mutableListOf()):ChatEvent.Done=runBlocking{
        withTimeout(15_000){engine.chat(payload){gateway(failure,partial)}.collect{sink+=it}}
        sink.filterIsInstance<ChatEvent.Done>().single()
    }
    private fun prove(vararg ids:String,firstTokenMs:Long=300)=ids.forEach{health.success(it,(catalogues[it]?.first()?:PublicProviderCatalog.provider(it).seeds.firstOrNull())?.id?:"served",firstTokenMs)}

    @Test fun provenFastEndpointAnswersWithoutAnyGatewayRoundTrip(){
        prove("kilo")
        val done=run()
        assertEquals("kilo",done.provider);assertTrue(done.direct);assertEquals("jawapan",done.reply)
        assertEquals(0,gatewayCalls);assertEquals("Exactly one inference",1,calls.size)
        assertEquals("Direct public endpoint",done.nativeAudit["Transport"])
    }
    @Test fun unprovenEndpointNeverLeadsButCanRescue(){
        assertEquals("groq",run().provider)
        assertEquals(0,calls.size)
        val rescued=run(failure=ApiFailure(503,"no route"))
        assertTrue(rescued.direct);assertEquals("true",rescued.nativeAudit["Fallback used"])
    }
    @Test fun measuredLatencyDecidesNotListOrder(){
        catalogues["blockrun"]=listOf(PublicProviderCatalog.Model("open/free"))
        prove("apisfreellm",firstTokenMs=9_000);prove("blockrun",firstTokenMs=200);prove("ovhcloud",firstTokenMs=6_000)
        health.success(PublicProviderHealth.GATEWAY,"m",12_000)
        assertEquals("blockrun",run().provider)
        repeat(4){health.success(PublicProviderHealth.GATEWAY,"m",50)}
        repeat(9){health.success("blockrun","open/free",20_000)}
        assertEquals("The gateway is the same kind of candidate","groq",run().provider)
    }
    @Test fun aSlowModelDoesNotHideAFastSiblingAndSpentModelsAreSkipped(){
        approved=setOf("ovhcloud")
        catalogues["ovhcloud"]=listOf("slow","fast").map{PublicProviderCatalog.Model(it)}
        health.success("ovhcloud","slow",38_000);health.success("ovhcloud","fast",600)
        run();run()
        val model=calls.last().body.getString("model")
        assertEquals("fast",model)
        answer={_,_->reply("ok").setHeader("ratelimit-remaining","0").setHeader("ratelimit-reset","842391")}
        clock+=60_000;health.success("ovhcloud","fast",100);run();clock+=60_000;calls.clear()
        run(failure=ApiFailure(503,"down"))
        assertEquals(listOf("slow"),calls.map{it.body.getString("model")})
    }
    @Test fun nothingUnapprovedIsContacted(){
        approved=PublicProviderCatalog.previouslyApproved
        prove(*PublicProviderCatalog.ids.toTypedArray())
        assertEquals("apisfreellm",run().provider)
        approved=emptySet()
        assertEquals("groq",run().provider)
        assertEquals(setOf("apisfreellm"),calls.map{it.provider}.toSet())
        assertThrows(IllegalArgumentException::class.java){runBlocking{engine.probe("kilo")}}
    }
    @Test fun definiteRefusalMovesOnOnceAndAnswersOnce(){
        prove("kilo","ovhcloud")
        answer={id,_->if(id=="kilo")status(429).setHeader("Retry-After","60") else reply("ok")}
        repeat(3){health.success("kilo","kilo-auto/free",100)}
        val sink=mutableListOf<ChatEvent>()
        val done=run(sink=sink)
        assertEquals("ok",done.reply)
        assertEquals(1,calls.count{it.provider=="kilo"})
        assertEquals(1,sink.count{it is ChatEvent.Done})
        assertEquals("rate limited",health.view("kilo").status)
        calls.clear();run()
        assertEquals("A cooling provider is not asked again",0,calls.count{it.provider=="kilo"})
    }
    @Test fun everyRouteRefusingStopsAtTheBound(){
        catalogues["kilo"]=(1..20).map{PublicProviderCatalog.Model("m$it:free")}
        prove(*PublicProviderCatalog.ids.toTypedArray())
        answer={_,_->status(503)}
        try{run(failure=ApiFailure(503,"gateway down"));fail()}catch(e:IOException){assertTrue(e is ApiFailure)}
        assertEquals(PublicInferenceEngine.MAX_ROUTES,calls.size+gatewayCalls)
    }
    @Test fun visibleOrUncertainOutputIsNeverReplayed(){
        prove("kilo")
        answer={_,_->MockResponse().setHeader("Content-Type","text/event-stream").setBody(delta("Separuh"))}
        val sink=mutableListOf<ChatEvent>()
        try{run(sink=sink);fail()}catch(_:IOException){}
        assertEquals(listOf("Separuh"),sink.filterIsInstance<ChatEvent.Delta>().map{it.text})
        assertEquals(1,calls.size);assertEquals(0,gatewayCalls)
        clock+=86_400_000
        // Gateway: text already shown, or a stream the server had accepted.
        for((failure,partial) in listOf(ApiFailure(503,"x") to "teks",ApiFailure(502,"x",accepted=true) to null,IOException("reset") to null)){
            gatewayCalls=0;calls.clear();repeat(12){health.success(PublicProviderHealth.GATEWAY,"m",1)};repeat(12){health.success("kilo","kilo-auto/free",60_000)}
            try{run(failure=failure,partial=partial);fail()}catch(e:IOException){assertEquals(failure.message,e.message)}
            assertEquals(1,gatewayCalls);assertEquals(0,calls.size)
        }
    }
    @Test fun volunteersAndAggregatorsReceiveOnlyStandaloneQuestions(){
        approved=setOf("llmfaucet","ai_horde")
        catalogues["ai_horde"]=listOf(PublicProviderCatalog.Model("community",queued=0))
        prove("llmfaucet","ai_horde")
        assertTrue(run().provider in approved)
        calls.clear()
        for(extra in listOf<(JSONObject)->Unit>({it.put("history",history("nama kucing aku Comel","Comel!"))},{it.put("memoryNotes","nota pemilik")},{it.put("summary","ringkasan")})){
            assertEquals("groq",run(payload().also(extra)).provider)
        }
        assertEquals(0,calls.size)
        assertThrows(IOException::class.java){run(payload().put("memoryNotes","nota pemilik"),failure=ApiFailure(503,"down"))}
        assertEquals(0,calls.size)
    }
    @Test fun conversationKeepsIdentityMemoryAndOrderOnADirectRoute(){
        prove("kilo")
        val done=run(payload("Dan warna dia?").put("history",history("Kucing aku nama Comel","Hai Comel!")).put("memoryNotes","MEMORI-SINTETIK"))
        assertEquals("kilo",done.provider)
        val messages=calls.single().body.getJSONArray("messages")
        assertTrue(messages.getJSONObject(0).getString("content").startsWith("AKSARA"))
        assertTrue(messages.getJSONObject(0).getString("content").contains("MEMORI-SINTETIK"))
        assertEquals(listOf("system","user","assistant","user"),(0 until messages.length()).map{messages.getJSONObject(it).getString("role")})
        assertTrue(messages.getJSONObject(3).getString("content").contains("Dan warna dia?"))
    }
    @Test fun contextSharingOffKeepsProtectedContextOffPublicRoutes(){
        prove("kilo")
        assertEquals("groq",run(JSONObject().put("question","Dan warna dia?").put("history",history("Kucing aku nama Comel","Hai")).put("contextFallback",false).put("equalProviderPool",true)).provider)
        assertEquals(0,calls.size)
    }
    @Test fun credentialsAnywhereInTheSharedMaterialStayOffPublicRoutes(){
        prove(*PublicProviderCatalog.ids.toTypedArray())
        val secret="kata laluan aku: Sintetik#12345"
        for(p in listOf(payload(secret),payload().put("history",history(secret,"ok")),payload().put("memoryNotes",secret)))
            assertEquals("groq",run(p).provider)
        assertThrows(IOException::class.java){run(payload(secret),failure=ApiFailure(503,"down"))}
        assertEquals("Not even as a rescue",0,calls.size)
    }
    @Test fun gatewayOnlyWorkIsLeftToTheGateway(){
        prove("kilo")
        for(p in listOf(payload().put("nativeIntentOnly",true),payload().put("summarize",true),payload().put("nativeSynthesis",true),payload("/local hai"),
            payload().put("adaptiveTaskInference",true)))assertEquals("groq",run(p).provider)
        assertEquals(0,calls.size)
    }
    @Test fun imagesNeedAModelReportedToSeeThem(){
        prove("kilo")
        val image=payload().put("media",JSONArray().put(JSONObject().put("mimeType","image/png").put("data","iVBORw0KGgo="))).put("imageFallbackConsent",true)
        run(image);assertEquals(0,calls.size)
        catalogues["kilo"]=listOf(PublicProviderCatalog.Model("text:free"),PublicProviderCatalog.Model("sees:free",vision=true))
        clock+=86_400_000
        run(image,failure=ApiFailure(503,"down"))
        assertEquals("sees:free",calls.last().body.getString("model"))
        assertTrue(calls.last().raw.contains("image_url"))
    }
    @Test fun smallContextWindowsGetACompactPromptOrAreSkipped(){
        approved=setOf("ai_horde")
        catalogues["ai_horde"]=listOf(PublicProviderCatalog.Model("small"))
        prove("ai_horde");run()
        assertTrue(prompts.last().startsWith("AKSARA COMPACT"))
        calls.clear()
        assertEquals("groq",run(payload("perkataan ".repeat(2_000))).provider)
        assertEquals(0,calls.size)
    }
    private fun actionPayload(question:String="Berapa bateri aku?")=payload(question).put("nativeIntentRouting",true).put("webSearchEnabled",false)
        .put("allowedNativeHandoffActions",JSONArray().put("system.monitor"))
    @Test fun actionResultReturnsToTheSameModelAndNeverTwice()=runBlocking{
        approved=setOf("ovhcloud");prove("ovhcloud")
        val name=NativeActionSchema.functionName("system.monitor")
        answer={_,body->if(calls.size==1)MockResponse().setHeader("Content-Type","text/event-stream").setBody(
            "data: "+JSONObject().put("choices",JSONArray().put(JSONObject().put("finish_reason","tool_calls").put("delta",JSONObject().put("tool_calls",JSONArray().put(
                JSONObject().put("index",0).put("id","call-1").put("function",JSONObject().put("name",name).put("arguments","{}")))))))+"\n\ndata: [DONE]\n\n")
            else{assertTrue(body.toString().contains("call-1"));reply("Bateri 80%")}}
        val done=run(actionPayload())
        assertEquals("ovhcloud",done.provider);assertTrue(calls[0].body.has("tools"))
        val turn=done.actionTurn!!
        assertEquals("system.monitor",turn.calls.single().directive?.action)
        val out=mutableListOf<ChatEvent>()
        turn.resume!!(listOf(NativeActionTurn.Observation("call-1",name,"battery 80%",false))).collect{out+=it}
        assertEquals("Bateri 80%",(out.last() as ChatEvent.Done).reply)
        assertEquals(2,calls.size);assertEquals(calls[0].body.getString("model"),calls[1].body.getString("model"))
        assertEquals(0,gatewayCalls)
    }
    @Test fun endpointRejectingFunctionsGetsTheSameTurnWithoutThem(){
        approved=setOf("ovhcloud");prove("ovhcloud")
        answer={_,body->if(body.has("tools"))status(400) else reply("biasa")}
        assertEquals("biasa",run(actionPayload()).reply)
        assertEquals(listOf(true,false),calls.map{it.body.has("tools")})
        clock+=3_600_000;calls.clear();run(actionPayload())
        assertEquals("Remembered",listOf(false),calls.map{it.body.has("tools")})
    }
    @Test fun probeSendsOnlyTheFixedQuestion()=runBlocking{
        answer={_,_->reply("12")}
        val view=engine.probe("kilo")
        assertEquals("online",view.status)
        val body=calls.single().body
        assertEquals(PublicInferenceEngine.PROBE_QUESTION,body.getJSONArray("messages").getJSONObject(1).getString("content"))
        assertEquals("kilo-auto/free",body.getString("model"))
        answer={_,_->status(401)}
        assertEquals("auth error",engine.probe("blockrun").let{catalogues["blockrun"]=listOf(PublicProviderCatalog.Model("open/free"));clock+=3_600_000;engine.probe("blockrun")}.status)
    }
    @Test fun prepareChecksEachApprovedProviderOnceEver()=runBlocking{
        catalogues["blockrun"]=listOf(PublicProviderCatalog.Model("open/free"));catalogues["ai_horde"]=listOf(PublicProviderCatalog.Model("community"))
        engine.prepare();engine.prepare()
        assertEquals(PublicProviderCatalog.ids.toList(),calls.map{it.provider})
    }
}
