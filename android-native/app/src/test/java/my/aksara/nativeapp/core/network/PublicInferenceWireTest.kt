package my.aksara.nativeapp.core.network

import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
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
        assertEquals(setOf("model","messages","stream","temperature"),body.keys().asSequence().toSet())
        assertEquals("system",body.getJSONArray("messages").getJSONObject(0).getString("role"))
        web.enqueue(sse(delta("ok"),finish));ask(provider().copy(maxOutputTokens=1_024))
        web.takeRequest().let{assertNull(it.getHeader("Authorization"));assertEquals(1024,JSONObject(it.body.readUtf8()).getInt("max_tokens"))}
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
        var spent:QuotaReset.Wait?=null
        web.enqueue(sse(delta("\n\n12"),finish).setHeader("ratelimit-remaining","0").setHeader("ratelimit-reset","600"))
        val p=provider()
        val events=runBlocking{wire.stream(p,wire.request(p,model,"S",turns)){t->spent=t.spentFor;ChatEvent.Done(t.text,p.id,emptyList())}.toList()}
        assertEquals(600L,spent!!.seconds);assertEquals("Leading blank lines are not part of an answer","12",(events.last() as ChatEvent.Done).reply)
        web.enqueue(MockResponse().setResponseCode(429).setHeader("X-RateLimit-Remaining","0")
            .setHeader("X-RateLimit-Reset",java.time.Instant.now().plusSeconds(3_600).toString()))
        assertTrue("LLMFaucet publishes its reset as a date",refusal{ask()}.retryAfterSeconds!! in 3_590L..3_601L)
        web.enqueue(MockResponse().setResponseCode(429).setHeader("Retry-After","842391"))
        refusal{ask()}.let{assertEquals("One long header alone may be a mistake",86_400L,it.retryAfterSeconds);assertFalse(it.confirmedWait)}
        // As OVHcloud answered: a calendar-year window of one request, used up, with nine days left.
        web.enqueue(MockResponse().setResponseCode(429).setHeader("Retry-After","842391").setHeader("ratelimit-reset","842391").setHeader("ratelimit-remaining","0")
            .setHeader("x-ratelimit-limit-year","1").setHeader("x-ratelimit-remaining-year","0"))
        refusal{ask()}.let{assertEquals(842_391L,it.retryAfterSeconds);assertTrue(it.confirmedWait)}
    }
    @Test fun aRefusalOfOneModelIsToldApartFromTheEndpointsOwn(){
        fun answered(body:String)=refusal{web.enqueue(MockResponse().setResponseCode(429).setBody(body));ask()}.modelOnly
        assertTrue(answered("""{"error":{"message":"Provider returned error","code":429,"metadata":{"provider_name":"Upstream"}}}"""))
        assertTrue(answered("""{"error":{"code":"FREE_MODEL_FAILED","type":"rate_limit_error"}}"""))
        assertFalse(answered("""{"error":{"code":"PROMOTION_MODEL_LIMIT_REACHED"}}"""))
        assertFalse(answered("not json"))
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
    /** Closing the connection makes the reader fail. That failure is a consequence of Stop, never its reported result. */
    @Test fun stopIsNeverReportedAsABrokenConnection()=runBlocking{
        val first=delta("mula ")
        web.enqueue(sse(first,delta("lagi")).throttleBody(first.length.toLong(),3,TimeUnit.SECONDS))
        val p=provider();val started=CompletableDeferred<Unit>();var reported:Throwable?=null
        val job=launch(Dispatchers.Default){
            try{wire.stream(p,wire.request(p,model,"S",turns)){ChatEvent.Done("",p.id,emptyList())}.collect{
                started.complete(Unit)
                // Showing text takes long enough for the reader to fail before the cancellation is noticed here.
                withContext(NonCancellable){delay(700)}
            }}catch(e:Throwable){reported=e;throw e}
        }
        withTimeout(10_000){started.await()}
        job.cancelAndJoin()
        assertTrue("Stop was reported as $reported",reported is CancellationException)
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
    @Test fun aQuestionStillOnItsWayOutIsNotSilence(){
        java.net.ServerSocket().use{server->
            server.receiveBufferSize=4_096;server.bind(java.net.InetSocketAddress("127.0.0.1",0))
            val size=16L*1024*1024
            kotlin.concurrent.thread(isDaemon=true){runCatching{server.accept().use{socket->
                val input=socket.getInputStream();val answer=delta("sampai")+finish
                Thread.sleep(1_500)
                val buffer=ByteArray(256*1024);var left=size;while(left>0){val n=input.read(buffer);if(n<0)break;left-=n}
                socket.getOutputStream().write(("HTTP/1.1 200 OK\r\nContent-Type: text/event-stream\r\nConnection: close\r\n\r\n"+answer).toByteArray());socket.getOutputStream().flush()
                while(input.read(buffer)>=0){}
            }}}
            val p=provider()
            val client=OkHttpClient.Builder().writeTimeout(10,java.util.concurrent.TimeUnit.SECONDS).build()
            val request=okhttp3.Request.Builder().url("http://127.0.0.1:${server.localPort}/").post(object:okhttp3.RequestBody(){
                override fun contentType()=null
                override fun contentLength()=size
                override fun writeTo(sink:okio.BufferedSink){repeat((size/65_536).toInt()){sink.write(ByteArray(65_536))}}
            }).build()
            val events=runBlocking{withTimeout(15_000){PublicInferenceWire(client).stream(p,request,PublicInferenceWire.Patience(600,true)){t->ChatEvent.Done(t.text,p.id,emptyList())}.toList()}}
            assertEquals("sampai",(events.last() as ChatEvent.Done).reply)
        }
    }
    @Test fun resetHeadersAreReadInEveryPublishedForm(){
        val now=1_800_000_000_000L
        for(form in listOf("60"," 60 ","59.2","1800000060","1800000060000","2027-01-15T08:01:00Z","2027-01-15T16:01:00+08:00","Fri, 15 Jan 2027 08:01:00 GMT"))
            assertEquals(form,60L,QuotaReset.seconds(form,now))
        for(form in listOf(null,"","-5","0","soon","NaN","99999999","1700000000","2020-01-01T00:00:00Z","9".repeat(80)))assertNull(form,QuotaReset.seconds(form,now))
        fun read(refused:Boolean,vararg headers:Pair<String,String>)=headers.toMap().let{h->QuotaReset.read({h[it]},refused,now)}
        assertEquals(30L,read(true,"Retry-After" to "30")!!.seconds)
        assertNull("Allowance left: nothing to wait for",read(false,"RateLimit-Remaining" to "3","RateLimit-Reset" to "30"))
        assertNull("A success does not carry a wait by itself",read(false,"RateLimit-Reset" to "30"))
        assertEquals(30L,read(false,"RateLimit" to "limit=1, remaining=0, reset=30")!!.seconds)
        assertEquals(30L,read(false,"RateLimit" to "\"minute\";r=0;t=30")!!.seconds)
        // Daily and hourly windows.
        read(true,"X-RateLimit-Remaining-Hour" to "0","Retry-After" to "3000")!!.let{assertEquals(3_000L,it.seconds);assertTrue(it.confirmed)}
        read(true,"X-RateLimit-Remaining-Hour" to "0","Retry-After" to "200000")!!.let{assertEquals("Longer than the window that is used up",86_400L,it.seconds);assertFalse(it.confirmed)}
        read(true,"Retry-After" to "200000","X-RateLimit-Remaining" to "0","X-RateLimit-Reset" to "1800200000")!!.let{assertEquals(200_000L,it.seconds);assertTrue("Two forms agree",it.confirmed)}
    }
}
