package my.aksara.nativeapp.core.network

import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.SocketPolicy
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test

class PublicInferenceWireTest {
    private val web=MockWebServer()
    private val wire=PublicInferenceWire(OkHttpClient())
    @Before fun start(){web.start()}
    @After fun stop(){web.shutdown()}
    private fun provider(id:String="kilo",alternate:String?=null)=PublicProviderCatalog.provider(id).copy(base=web.url("/v1").toString(),alternateBase=alternate)
    private val model=PublicProviderCatalog.Model("test/model:free")
    private val turns=JSONArray().put(JSONObject().put("role","user").put("content","Kenapa langit biru?"))
    private fun sse(vararg events:String,type:String="text/event-stream")=MockResponse().setHeader("Content-Type",type).setBody(events.joinToString("")+"")
    private fun delta(text:String)="data: "+JSONObject().put("model","served/model").put("choices",JSONArray().put(JSONObject().put("delta",JSONObject().put("content",text))))+"\n\n"
    private val finish="data: {\"choices\":[{\"delta\":{},\"finish_reason\":\"stop\"}]}\n\ndata: [DONE]\n\n"
    private fun ask(p:PublicProviderCatalog.Provider=provider(),sink:MutableList<ChatEvent> = mutableListOf())=runBlocking{
        withTimeout(10_000){wire.stream(p,wire.request(p,model,"SYSTEM",turns)){t->ChatEvent.Done(t.text,p.id,emptyList(),model=t.model,partial=t.truncated)}.collect{sink+=it}}
        sink
    }
    private fun refusal(block:()->Unit):RouteRefused=try{block();throw AssertionError("Expected a refusal")}catch(e:RouteRefused){e}

    @Test fun textStreamsInOrderAndTheRequestCarriesOnlyThePublicIdentity(){
        web.enqueue(sse(": keepalive\n\n",delta("Cahaya "),": OPENROUTER PROCESSING\n\n",delta("biru"),finish))
        val events=ask()
        assertEquals(listOf("Cahaya ","biru"),events.filterIsInstance<ChatEvent.Delta>().map{it.text})
        assertEquals("Cahaya biru",(events.last() as ChatEvent.Done).reply)
        assertEquals("served/model",(events.last() as ChatEvent.Done).model)
        val sent=web.takeRequest()
        assertEquals("/v1/chat/completions",sent.path)
        assertNull(sent.getHeader("Authorization"));assertNull(sent.getHeader("Cookie"))
        val body=JSONObject(sent.body.readUtf8())
        assertEquals(setOf("model","messages","stream"),body.keys().asSequence().toSet())
        assertEquals("system",body.getJSONArray("messages").getJSONObject(0).getString("role"))
        web.enqueue(sse(delta("ok"),finish));ask(provider("ai_horde"))
        web.takeRequest().let{assertEquals("Bearer 0000000000",it.getHeader("Authorization"));assertEquals(1024,JSONObject(it.body.readUtf8()).getInt("max_tokens"))}
    }
    @Test fun endpointsThatIgnoreStreamingStillAnswer(){
        web.enqueue(MockResponse().setHeader("Content-Type","application/json").setBody("""{"model":"free-ai","choices":[{"message":{"content":"<think>private</think>Dua belas"},"finish_reason":"stop"}]}"""))
        val events=ask()
        assertEquals("Dua belas",(events.last() as ChatEvent.Done).reply)
        assertEquals(1,events.filterIsInstance<ChatEvent.Delta>().size)
    }
    @Test fun terminalMarkerWithoutFinishReasonCompletesTheAnswer(){
        web.enqueue(sse(delta("lengkap"),"data: [DONE]\n\n"))
        assertEquals("lengkap",(ask().last() as ChatEvent.Done).reply)
    }
    @Test fun leadingReasoningBlockIsRemovedAcrossChunksButDiscussionOfTheTagIsKept(){
        web.enqueue(sse(delta("<thi"),delta("nk>rahsia"),delta(" model</th"),delta("ink>\n\nJawapan"),delta(" siap"),finish))
        assertEquals("Jawapan siap",(ask().last() as ChatEvent.Done).reply)
        web.enqueue(sse(delta("Tag <think> digunakan"),delta(" oleh model"),finish))
        assertEquals("Tag <think> digunakan oleh model",(ask().last() as ChatEvent.Done).reply)
    }
    @Test fun refusalsKeepStatusAndTimingButNotTheBody(){
        web.enqueue(MockResponse().setResponseCode(429).setHeader("Retry-After","37").setBody("echo Kenapa langit biru?"))
        val e=refusal{ask()}
        assertEquals(429,e.status);assertEquals(37L,e.retryAfterSeconds);assertFalse(e.message!!.contains("langit"))
        web.enqueue(MockResponse().setResponseCode(402));assertEquals(402,refusal{ask()}.status)
        web.enqueue(sse("data: {\"error\":{\"code\":503,\"message\":\"no upstream\"}}\n\n"));assertEquals(503,refusal{ask()}.status)
        web.enqueue(sse("data: [DONE]\n\n"));assertEquals("An empty stream is not an answer",502,refusal{ask()}.status)
        assertEquals("Never repeated by the transport",4,web.requestCount)
    }
    @Test fun anAnswerThatSpendsTheAllowanceSaysSo(){
        var spent:Long?=null
        web.enqueue(sse(delta("\n\n12"),finish).setHeader("ratelimit-remaining","0").setHeader("ratelimit-reset","600"))
        val p=provider()
        val events=runBlocking{wire.stream(p,wire.request(p,model,"S",turns)){t->spent=t.spentForSeconds;ChatEvent.Done(t.text,p.id,emptyList())}.toList()}
        assertEquals(600L,spent);assertEquals("Leading blank lines are not part of an answer","12",(events.last() as ChatEvent.Done).reply)
        web.enqueue(MockResponse().setResponseCode(429).setHeader("X-RateLimit-Remaining","0")
            .setHeader("X-RateLimit-Reset",java.time.Instant.now().plusSeconds(3_600).toString()))
        assertTrue("LLMFaucet publishes its reset as a date",refusal{ask()}.retryAfterSeconds!! in 3_590L..3_601L)
        web.enqueue(MockResponse().setResponseCode(429).setHeader("Retry-After","842391"))
        assertEquals(86_400L,refusal{ask()}.retryAfterSeconds)
    }
    @Test fun failureAfterVisibleTextIsNotARefusal(){
        for(broken in listOf(sse(delta("Separuh"),"data: {\"error\":{\"code\":503}}\n\n"),sse(delta("Separuh")))){
            web.enqueue(broken)
            val seen=mutableListOf<ChatEvent>()
            try{ask(sink=seen);fail()}catch(e:IOException){assertFalse(e is RouteRefused)}
            assertEquals(listOf("Separuh"),seen.filterIsInstance<ChatEvent.Delta>().map{it.text})
        }
        assertEquals(2,web.requestCount)
    }
    @Test fun alternateAddressIsUsedOnlyWhenNothingWasSent(){
        val alternate=web.url("/alt").toString()
        val dead=MockWebServer().also{it.start()};val deadBase=dead.url("/v1").toString();dead.shutdown()
        web.enqueue(sse(delta("sampai"),finish))
        val p=PublicProviderCatalog.provider("apisfreellm").copy(base=deadBase,alternateBase=alternate)
        assertEquals("sampai",(ask(p).last() as ChatEvent.Done).reply)
        assertEquals("/alt/chat/completions",web.takeRequest().path)
        // Reached and refused: the quota belongs to the service, not to the address.
        web.enqueue(MockResponse().setResponseCode(429))
        assertEquals(429,refusal{ask(provider("apisfreellm",alternate))}.status)
        assertEquals(2,web.requestCount)
        // Sent, then dropped: the endpoint may be working on it, so it is uncertain and never duplicated.
        web.enqueue(MockResponse().setSocketPolicy(SocketPolicy.DISCONNECT_AFTER_REQUEST))
        try{ask(provider("apisfreellm",alternate));fail()}catch(e:IOException){assertFalse(e is RouteRefused)}
        assertEquals(3,web.requestCount)
    }
    @Test fun stopClosesTheConnectionPromptly()=runBlocking{
        web.enqueue(sse(delta("mula "),delta("x".repeat(4_000))).throttleBody(80,1,TimeUnit.SECONDS))
        val p=provider();val started=CompletableDeferred<Unit>()
        val job=launch{wire.stream(p,wire.request(p,model,"S",turns)){ChatEvent.Done("",p.id,emptyList())}.collect{started.complete(Unit)}}
        withTimeout(10_000){started.await()}
        val at=System.nanoTime();job.cancelAndJoin()
        assertTrue((System.nanoTime()-at)/1_000_000<2_000)
    }
    @Test fun toolCallsAndCatalogueUseTheSharedCodec()=runBlocking{
        web.enqueue(sse("data: {\"choices\":[{\"delta\":{\"tool_calls\":[{\"index\":0,\"id\":\"c1\",\"function\":{\"name\":\"x\",\"arguments\":\"{\\\"a\\\":\"}}]}}]}\n\n",
            "data: {\"choices\":[{\"delta\":{\"tool_calls\":[{\"index\":0,\"function\":{\"arguments\":\"1}\"}}]},\"finish_reason\":\"tool_calls\"}]}\n\n","data: [DONE]\n\n"))
        val p=provider();var calls=emptyList<ProviderToolCalls.Call>()
        wire.stream(p,wire.request(p,model,"S",turns)){t->calls=t.tools.calls;ChatEvent.Done(t.text,p.id,emptyList())}.toList()
        assertEquals("{\"a\":1}",calls.single().arguments)
        web.takeRequest()
        web.enqueue(MockResponse().setBody("""{"data":[{"id":"kilo-auto/free"},{"id":"paid/model"}]}"""))
        assertEquals(listOf("kilo-auto/free"),wire.models(p).map{it.id})
        assertEquals("/v1/models",web.takeRequest().path)
    }
    @Test fun resetHeadersAreReadInEveryPublishedForm(){
        val now=1_800_000_000_000L
        assertEquals(30L,wire.resetSeconds(30,now))
        assertEquals(60L,wire.resetSeconds(1_800_000_060,now))
        assertEquals(60L,wire.resetSeconds(1_800_000_060_000,now))
        assertNull(wire.resetSeconds(-5,now))
        assertEquals("Re-checked daily at most",86_400L,wire.resetSeconds(842_391,now))
    }
}
