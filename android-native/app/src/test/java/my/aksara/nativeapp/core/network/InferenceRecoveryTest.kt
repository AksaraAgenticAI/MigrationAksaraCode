package my.aksara.nativeapp.core.network

import java.io.IOException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketAddress
import java.net.SocketTimeoutException
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeUnit
import javax.net.SocketFactory
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import okhttp3.mockwebserver.SocketPolicy
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test

/**
 * How one question survives every way a route can fail, through the production transports ([PublicInferenceWire],
 * [ChatApi]) and routing. Two rules hold throughout: a request that may still be running is never repeated, and no
 * other route speaks once text has been shown.
 */
class InferenceRecoveryTest {
    private val web=MockWebServer()
    private val gatewayServer=MockWebServer()
    private val asked=CopyOnWriteArrayList<String>()
    private var clock=86_400_000L*20_000
    private var health=PublicProviderHealth({clock})
    private val models=HashMap<String,List<PublicProviderCatalog.Model>>()
    private var answers=HashMap<String,(String)->MockResponse>()
    /** Where a provider's address leads, when it is not the shared test server. */
    private val elsewhere=HashMap<String,String>()
    private var readTimeoutMs=0
    private var firstSignMs=25_000L
    @Volatile private var tick=0L
    private lateinit var engine:PublicInferenceEngine
    private lateinit var wire:PublicInferenceWire
    private val first="kilo";private val second="blockrun"

    /** Reaches everything except port 9, where a connection attempt never completes. */
    private val sockets=object:SocketFactory(){
        override fun createSocket():Socket=object:Socket(){override fun connect(target:SocketAddress,timeout:Int){
            if((target as InetSocketAddress).port==9)throw SocketTimeoutException("connect timed out")
            super.connect(target,timeout)}}
        override fun createSocket(host:String?,port:Int)=throw UnsupportedOperationException()
        override fun createSocket(host:String?,port:Int,local:InetAddress?,localPort:Int)=throw UnsupportedOperationException()
        override fun createSocket(host:InetAddress?,port:Int)=throw UnsupportedOperationException()
        override fun createSocket(host:InetAddress?,port:Int,local:InetAddress?,localPort:Int)=throw UnsupportedOperationException()
    }

    @Before fun start(){
        ProviderCompatibility.resetForTest()
        web.dispatcher=object:Dispatcher(){override fun dispatch(request:RecordedRequest):MockResponse{
            val id=request.path!!.split('/')[1];val model=JSONObject(request.body.readUtf8()).getString("model")
            asked+="$id/$model"
            return (answers[id]?:{_->reply("Jawapan $id")})(model)
        }}
        web.start()
        gatewayServer.start()
        val client=OkHttpClient.Builder().socketFactory(sockets).addInterceptor{chain->
            val url=chain.request().url
            val id=PublicProviderCatalog.providers.first{it.base.toHttpUrl().host==url.host||it.alternateBase?.toHttpUrl()?.host==url.host}.id
            val target=(elsewhere[id]?:address(web))+"/"+id
            (if(readTimeoutMs>0&&id==first)chain.withReadTimeout(readTimeoutMs,TimeUnit.MILLISECONDS) else chain)
                .proceed(chain.request().newBuilder().url(target).build())
        }.build()
        wire=PublicInferenceWire(client)
        models[first]=listOf(model("a:free"));models[second]=listOf(model("b"))
        proven()
    }
    /** An installation whose first route is proven and faster, so it leads; the gateway comes last. */
    private fun proven(){
        health=PublicProviderHealth({clock})
        val directory=PublicModelDirectory({p->models[p.id]?:throw IOException("offline")},CoroutineScope(Dispatchers.Unconfined),{clock})
        engine=PublicInferenceEngine({_,_,_,_,_->"AKSARA"},health,directory,wire,
            listOf(first,second).map(PublicProviderCatalog::provider),{tick},clock={clock},firstSignMs=firstSignMs)
        repeat(12){health.success(first,"a:free",100);health.success(second,"b",900)}
        repeat(12){health.success(PublicProviderHealth.GATEWAY,"m",60_000)}
    }
    @After fun stop(){web.shutdown();gatewayServer.shutdown()}

    /** By number: the name can also mean ::1, which OkHttp tries next after a broken connection and nobody answers. */
    private fun address(server:MockWebServer)="http://127.0.0.1:"+server.port
    private fun model(id:String)=PublicProviderCatalog.Model(id,contextTokens=128_000)
    private fun sse(body:String)=MockResponse().setHeader("Content-Type","text/event-stream").setBody(body)
    private fun delta(text:String)="data: "+JSONObject().put("choices",JSONArray().put(JSONObject().put("delta",JSONObject().put("content",text))))+"\n\n"
    private val finish="data: {\"choices\":[{\"delta\":{},\"finish_reason\":\"stop\"}]}\n\n"
    private val done="data: [DONE]\n\n"
    private fun reply(text:String)=sse(delta(text)+finish+done)
    private fun question()=JSONObject().put("question","Kenapa langit biru?").put("contextFallback",true).put("equalProviderPool",true)
    private class Turn(val events:List<ChatEvent>,val failure:Throwable?){
        val text=events.filterIsInstance<ChatEvent.Delta>().joinToString(""){it.text}
        val answer get()=events.filterIsInstance<ChatEvent.Done>().single()
        val kind get()=InferenceFailure.of(failure!!)
    }
    private val unusedGateway:()->Flow<ChatEvent> = {flow{asked+="gateway";throw ApiFailure(503,"No provider could answer.")}}
    private fun ask(gateway:()->Flow<ChatEvent> = unusedGateway):Turn=runBlocking{
        val events=mutableListOf<ChatEvent>()
        val failure=try{withTimeout(20_000){engine.chat(question(),gateway).collect{events+=it}};null}catch(e:IOException){e}
        Turn(events,failure)
    }
    private fun realGateway(vararg responses:MockResponse):()->Flow<ChatEvent>{
        responses.forEach(gatewayServer::enqueue)
        val api=ChatApi(address(gatewayServer))
        return {asked+="gateway";api.chat(question())}
    }
    private fun ndjson(vararg frames:String)=MockResponse().setHeader("Content-Type","application/x-ndjson").setBody(frames.joinToString("\n","","\n"))

    /** The first route fails, the second answers, and the owner sees one answer. */
    private fun recovers(kind:String){
        val turn=ask()
        assertNull("$kind: ${turn.failure}",turn.failure)
        assertEquals(kind,"Jawapan $second",turn.text);assertEquals(kind,"Jawapan $second",turn.answer.reply)
        assertEquals(kind,"true",turn.answer.nativeAudit["Fallback used"])
        assertEquals("$kind: every route at most once",asked.distinct(),asked.toList())
        assertEquals(kind,second,asked.last().substringBefore('/'))
    }
    /** Each way of failing meets the same starting point; what earlier ones taught about the routes is gone. */
    private fun again(){asked.clear();clock+=86_400_000;proven()}

    // 1, 2, 3, 5, 6, 7, 9: an HTTP success without a usable answer
    @Test fun aSuccessWithoutAnAnswerIsRecovered(){
        val reasoning="data: {\"choices\":[{\"delta\":{\"reasoning_content\":\"private\"}}]}\n\n"
        for((kind,body) in listOf("empty body" to "","immediate end" to ": keep-alive\n\n","closed before the first token" to "data: {\"choices\":[{\"delta\":{\"role\":\"assistant\"}}]}\n\n",
            "marker only" to done,"finish reason only" to finish,"finish and marker" to finish+done,"reasoning only" to reasoning+finish+done,
            "reasoning cut short" to reasoning,"think block only" to delta("<think>private")+finish+done,"malformed frame" to "data: {broken\n\n","error frame" to "data: {\"error\":{\"code\":503}}\n\n")){
            again();answers[first]={sse(body)};recovers(kind)
        }
        again();answers[first]={MockResponse().setHeader("Content-Type","application/json").setBody("<html>")};recovers("not JSON")
        again();answers[first]={MockResponse().setHeader("Content-Type","application/json").setBody("{\"choices\":[]}")};recovers("no choices")
    }
    // 5, 6: either way of ending an answer is complete, also when the last line has no line break
    @Test fun aCompleteAnswerIsNeverCalledInterrupted(){
        for(ending in listOf(done,finish,finish+done,"data: [DONE]",finish+"data: [DONE]",finish.trimEnd())){
            again();answers[first]={sse(delta("Lengkap")+ending)}
            val turn=ask()
            assertNull(ending+turn.failure,turn.failure);assertEquals("Lengkap",turn.answer.reply);assertFalse(turn.answer.partial)
            assertEquals(1,asked.size)
        }
    }
    // 4: text was shown, so the answer is not restarted
    @Test fun anAnswerCutAfterVisibleTextIsNotRestarted(){
        for(body in listOf(delta("Separuh"),delta("Separuh")+"data: {\"error\":{\"code\":503}}\n\n",delta("Separuh")+"data: {broken\n\n")){
            again();answers[first]={sse(body)}
            val turn=ask()
            assertNotNull(turn.failure);assertEquals("Separuh",turn.text);assertTrue(turn.events.none{it is ChatEvent.Done})
            assertEquals(1,asked.size)
        }
    }
    // 8: a proposal without words is an answer of its own kind
    @Test fun aToolCallWithoutTextIsAnAnswer(){
        answers[first]={sse("data: {\"choices\":[{\"delta\":{\"tool_calls\":[{\"index\":0,\"id\":\"c1\",\"function\":{\"name\":\"web_search\",\"arguments\":\"{}\"}}]},\"finish_reason\":\"tool_calls\"}]}\n\n$done")}
        val turn=ask()
        assertNull("${turn.failure}",turn.failure);assertEquals(1,asked.size);assertEquals(first,turn.answer.provider)
    }
    // 10
    @Test fun aCharacterSplitBetweenPacketsArrivesIntact(){
        answers[first]={sse(delta("Café ✓ 你好")+finish+done).setChunkedBody(delta("Café ✓ 你好")+finish+done,1)}
        assertEquals("Café ✓ 你好",ask().answer.reply)
    }
    // 11 to 15
    @Test fun aRefusedRequestIsRecoveredAndItsWaitRespected(){
        for(status in listOf(429,500,502,503,504,401,403,402,404)){
            again();answers[first]={MockResponse().setResponseCode(status)};recovers("HTTP $status")
        }
        again();answers[first]={MockResponse().setResponseCode(429).setHeader("Retry-After","600")};recovers("limited")
        asked.clear();clock+=590_000;ask();assertEquals("Still waiting",listOf("$second/b"),asked.toList())
        asked.clear();clock+=20_000;repeat(12){health.success(second,"b",900)};ask();assertEquals("The wait is over",first,asked.first().substringBefore('/'))
    }
    // 16 to 19: nothing was delivered, so another route may answer
    @Test fun aRouteThatCannotBeReachedIsRecovered(){
        ServerSocket(0,8,InetAddress.getLoopbackAddress()).use{closing->
            // Taken while the other is open, or the system may hand it the freed port and nothing is refused.
            val refusing=ServerSocket(0,1,InetAddress.getLoopbackAddress()).use{it.localPort}
            kotlin.concurrent.thread(isDaemon=true){runCatching{while(true)closing.accept().close()}}
            for((kind,address) in listOf("no such address" to "http://nowhere.invalid","refused" to "http://127.0.0.1:$refusing",
                "failed secure handshake" to "https://localhost:${closing.localPort}","connect timeout" to "http://127.0.0.1:9")){
                again();elsewhere[first]=address;recovers(kind)
            }
        }
    }
    // 20: the request was delivered and may be running
    @Test fun silenceAfterDeliveryIsNotRepeatedButRetryLooksElsewhere(){
        readTimeoutMs=300
        answers[first]={MockResponse().setSocketPolicy(SocketPolicy.NO_RESPONSE)}
        val turn=ask()
        assertEquals(InferenceFailure.TIMEOUT,turn.kind);assertEquals("Not repeated by itself",1,asked.size)
        asked.clear();clock+=30_000
        assertEquals("The owner's Retry",second,ask().answer.provider);assertEquals(1,asked.size)
    }
    private fun drip(piece:String,times:Int,rest:String="")=(piece.repeat(times)+rest).let{sse(it).throttleBody(piece.toByteArray().size.toLong(),100,TimeUnit.MILLISECONDS)}
    private val thinking="data: {\"choices\":[{\"delta\":{\"reasoning_content\":\"fikir\"}}]}\n\n"
    @Test fun anEndpointWithoutASignOfAnAnswerIsLeftForTheNext(){
        firstSignMs=500
        val role="data: {\"choices\":[{\"delta\":{\"role\":\"assistant\",\"content\":\"\"}}]}\n\n"
        val blank="data: {\"choices\":[{\"delta\":{\"reasoning_content\":\"\",\"content\":null}}]}\n\n"
        for((kind,response) in listOf("nothing at all" to MockResponse().setSocketPolicy(SocketPolicy.NO_RESPONSE),
            "keep-alive comments" to drip(": keep-alive\n\n",40,delta("lewat")+finish+done),"empty frames" to drip(role,40,delta("lewat")+finish+done),
            "empty reasoning" to drip(blank,40,delta("lewat")+finish+done),"a late answer" to reply("lewat").setHeadersDelay(1_200,TimeUnit.MILLISECONDS))){
            again();answers[first]={response};recovers(kind)
            asked.clear();assertEquals("$kind: not offered the very next question",second,ask().answer.provider);assertEquals(1,asked.size)
        }
        again();answers[first]={MockResponse().setSocketPolicy(SocketPolicy.NO_RESPONSE)}
        assertEquals(listOf(InferenceFailure.TIMEOUT),ask().events.filterIsInstance<ChatEvent.Stage>().map{it.refused})
    }
    @Test fun aModelThatIsThinkingOrAnsweringIsNeverLeft(){
        firstSignMs=500
        for((kind,response) in listOf("thinking" to drip(thinking,12,delta("Jawab")+finish+done),
            "thinking, then a pause" to sse(thinking+": tunggu\n\n".repeat(12)+delta("Jawab")+finish+done).throttleBody(thinking.length.toLong(),300,TimeUnit.MILLISECONDS),
            "a pause after the first words" to sse(delta("Ja")+": tunggu\n\n".repeat(40)+delta("wab")+finish+done).throttleBody(delta("Ja").length.toLong(),300,TimeUnit.MILLISECONDS))){
            again();answers[first]={response}
            val turn=ask()
            assertNull("$kind: ${turn.failure}",turn.failure);assertEquals(kind,"Jawab",turn.answer.reply);assertEquals(kind,1,asked.size)
        }
    }
    @Test fun theSilentConnectionIsClosedBeforeTheNextIsAsked(){
        firstSignMs=500
        ServerSocket(0,8,InetAddress.getLoopbackAddress()).use{server->
            val closed=CompletableDeferred<Long>()
            kotlin.concurrent.thread(isDaemon=true){runCatching{server.accept().use{socket->
                val input=socket.getInputStream();val buffer=ByteArray(8_192)
                while(runCatching{input.read(buffer)}.getOrDefault(-1)>=0){}
                closed.complete(System.nanoTime())
            }}}
            proven();elsewhere[first]="http://127.0.0.1:${server.localPort}"
            var next=0L
            answers[second]={next=System.nanoTime();Thread.sleep(200);reply("Jawapan $second")}
            val turn=ask()
            assertEquals("Jawapan $second",turn.text)
            val at=runBlocking{withTimeout(2_000){closed.await()}}
            assertTrue("Closed ${(at-next)/1_000_000} ms after the next was asked",at-next<100_000_000)
        }
    }
    @Test fun nobodyElseToAskMeansWaitingLonger(){
        firstSignMs=500;proven()
        health.failure(second,"b",429,"rate_limit",600);health.failure(PublicProviderHealth.GATEWAY,"",503,"http_503",600)
        answers[first]={reply("Lambat").setHeadersDelay(1_200,TimeUnit.MILLISECONDS)}
        assertEquals("Lambat",ask().answer.reply);assertEquals(1,asked.size)
    }
    @Test fun silentRoutesShareOneLimit(){
        firstSignMs=500;proven()
        answers[first]={tick=119_800;MockResponse().setSocketPolicy(SocketPolicy.NO_RESPONSE)}
        answers[second]={MockResponse().setSocketPolicy(SocketPolicy.NO_RESPONSE)}
        val turn=ask()
        assertEquals(InferenceFailure.TIMEOUT,turn.kind)
        assertEquals("The gateway was still free, the time was not",listOf("$first/a:free","$second/b"),asked.toList())
    }
    @Test fun aTaskOnOneModelIsWaitedForAsBefore(){
        firstSignMs=500;proven()
        answers[first]={reply("Langkah").setHeadersDelay(1_200,TimeUnit.MILLISECONDS)}
        val task=question().put("adaptiveTaskInference",true).put("adaptiveTaskRoute",TaskInferenceRoute(first,"a:free",true).encode())
        val done=runBlocking{withTimeout(20_000){engine.chat(task,unusedGateway).toList()}}.filterIsInstance<ChatEvent.Done>().single()
        assertEquals("Langkah",done.reply);assertEquals(listOf("$first/a:free"),asked.toList())
    }
    @Test fun aConnectionThatBreaksAfterDeliveryIsNotRepeatedButRetryLooksElsewhere(){
        for(policy in listOf(SocketPolicy.DISCONNECT_AFTER_REQUEST,SocketPolicy.DISCONNECT_DURING_RESPONSE_BODY)){
            again();answers[first]={sse(": wait\n\n".repeat(400)).setSocketPolicy(policy)}
            val turn=ask()
            assertEquals(InferenceFailure.INTERRUPTED,turn.kind);assertEquals(1,asked.size)
            asked.clear()
            assertEquals(second,ask().answer.provider);assertEquals(1,asked.size)
        }
    }
    // 21, 22: one model fails, its sibling answers
    @Test fun aFailingModelLeavesTheProviderOpenForItsOtherModels(){
        // The sibling is next in line, and the other provider is the slowest.
        fun ranked(){again();repeat(12){health.success(first,"a:free",100);health.success(first,"a2:free",900);health.success(second,"b",60_000)}}
        models[first]=listOf(model("a:free"),model("a2:free"))
        for(broken in listOf<()->MockResponse>({MockResponse().setResponseCode(404)},{MockResponse().setResponseCode(503)},{sse("")})){
            ranked();answers[first]={m->if(m=="a:free")broken() else reply("Adik")}
            val turn=ask()
            assertEquals("Adik",turn.answer.reply);assertEquals(listOf("$first/a:free","$first/a2:free"),asked.toList())
        }
        ranked();readTimeoutMs=300
        answers[first]={m->if(m=="a:free")MockResponse().setSocketPolicy(SocketPolicy.NO_RESPONSE) else reply("Adik")}
        assertEquals(InferenceFailure.TIMEOUT,ask().kind)
        asked.clear();assertEquals("Retry keeps the provider and changes the model","Adik",ask().answer.reply)
        assertEquals(listOf("$first/a2:free"),asked.toList())
    }
    // 23, 24, 30: the gateway closes without an answer, which the owner saw as "closed before the provider answered"
    @Test fun aGatewayThatEndsWithoutAnAnswerIsRescuedByThisDevice(){
        repeat(12){health.success(PublicProviderHealth.GATEWAY,"m",1)};repeat(12){health.success(first,"a:free",60_000);health.success(second,"b",90_000)}
        val turn=ask(realGateway(ndjson("{\"type\":\"start\",\"version\":1}","{\"type\":\"ping\"}")))
        assertNull("${turn.failure}",turn.failure);assertEquals("gateway",asked.first());assertTrue(turn.answer.direct);assertEquals(2,asked.size)
        // The next question does not start at the gateway that just failed, although it answered many before.
        asked.clear();assertTrue(ask().answer.direct);assertFalse("gateway" in asked)
    }
    @Test fun aGatewayWhoseProvidersAllRefusedIsRescuedByThisDevice(){
        repeat(12){health.success(PublicProviderHealth.GATEWAY,"m",1)};repeat(12){health.success(first,"a:free",60_000);health.success(second,"b",90_000)}
        val turn=ask(realGateway(ndjson("{\"type\":\"start\",\"version\":1}","{\"type\":\"error\",\"status\":503,\"code\":\"NATIVE_PROVIDER_UNAVAILABLE\",\"error\":\"No provider could answer.\"}")))
        assertNull("${turn.failure}",turn.failure);assertTrue(turn.answer.direct)
    }
    @Test fun aGatewayAnswerThatMayStillBeRunningIsNotRepeatedAndRetryLeavesTheGateway(){
        repeat(12){health.success(PublicProviderHealth.GATEWAY,"m",1)};repeat(12){health.success(first,"a:free",60_000);health.success(second,"b",90_000)}
        val interrupted=ndjson("{\"type\":\"start\",\"version\":1}","{\"type\":\"error\",\"status\":502,\"code\":\"STREAM_INTERRUPTED\",\"interruption\":\"upstream\",\"error\":\"cut\"}")
        val turn=ask(realGateway(interrupted))
        assertEquals(InferenceFailure.INTERRUPTED,turn.kind);assertEquals(listOf("gateway"),asked.toList())
        asked.clear();assertTrue("Manual Retry",ask().answer.direct);assertFalse("gateway" in asked)
    }
    @Test fun aNewInstallationRetriesWithAnUnprovenEndpointBeforeAGatewayThatJustFailed(){
        val fresh=PublicProviderHealth({clock})
        fresh.failure(PublicProviderHealth.GATEWAY,"",502,"http_502")
        val directory=PublicModelDirectory({throw IOException("offline")},CoroutineScope(Dispatchers.Unconfined),{clock})
        val calls=mutableListOf<String>()
        val alone=PublicInferenceEngine({_,_,_,_,_->"AKSARA"},fresh,directory,PublicInferenceWire(OkHttpClient()),emptyList(),{0L},clock={clock})
        runBlocking{alone.chat(question()){flow{calls+="gateway";emit(ChatEvent.Done("ok","groq",emptyList(),model="m"))}}.collect{}}
        assertEquals("Nothing else exists, so the gateway is asked",listOf("gateway"),calls)
        assertNotNull(fresh.view(PublicProviderHealth.GATEWAY))
    }
    // 25: taps while a question runs are refused by the busy state; each later one is a single request
    @Test fun repeatedRetriesNeverRepeatOnePausedRoute(){
        answers[first]={MockResponse().setResponseCode(503)};recovers("first try")
        repeat(3){asked.clear();assertEquals(second,ask().answer.provider);assertEquals(listOf("$second/b"),asked.toList())}
    }
    // 26, 27
    @Test fun aRestoredNetworkReopensOnlyWhatFailedToConnect(){
        val refusing=ServerSocket(0,1,InetAddress.getLoopbackAddress()).use{it.localPort}
        elsewhere[first]="http://127.0.0.1:$refusing";elsewhere[second]="http://127.0.0.1:$refusing"
        val offline=ask(){flow{asked+="gateway";throw NeverSentException(IOException("offline"))}}
        assertEquals(InferenceFailure.CONNECTION,offline.kind)
        elsewhere.clear();asked.clear();SharedHttp.networkChanged();engine.networkChanged()
        assertEquals("Jawapan $first",ask().answer.reply)
        answers[first]={MockResponse().setResponseCode(429).setHeader("Retry-After","600")};ask()
        engine.networkChanged();asked.clear();ask()
        assertEquals("A limit is not lifted by another network",listOf("$second/b"),asked.toList())
    }
    // 28
    @Test fun stopDuringRecoveryEndsEverything()=runBlocking{
        answers[first]={MockResponse().setResponseCode(503)}
        val reached=CompletableDeferred<Unit>()
        answers[second]={reached.complete(Unit);MockResponse().setSocketPolicy(SocketPolicy.NO_RESPONSE)}
        val events=mutableListOf<ChatEvent>()
        val job=launch(Dispatchers.Default){engine.chat(question(),unusedGateway).collect{events+=it}}
        withTimeout(10_000){reached.await()};job.cancelAndJoin()
        assertEquals(listOf("$first/a:free","$second/b"),asked.toList())
        assertEquals("Only the refused route is told, never an answer",listOf(ChatEvent.Stage("provider_connecting",refused=InferenceFailure.PROVIDER_FAILED)),events.toList())
        answers.clear();clock+=60_000;asked.clear()
        assertNotNull("The stopped provider is free again",ask().answer);assertEquals(1,asked.size)
    }
    // 29
    @Test fun whenNothingCanAnswerTheOwnerIsToldOnceAndNothingLoops(){
        answers[first]={MockResponse().setResponseCode(503)};answers[second]={MockResponse().setResponseCode(429)}
        val turn=ask()
        assertTrue(turn.failure is ApiFailure)
        assertEquals("Each route left behind is told once, and never an answer",
            setOf(InferenceFailure.PROVIDER_FAILED,InferenceFailure.RATE_LIMITED),turn.events.map{(it as ChatEvent.Stage).refused}.toSet())
        assertEquals("The last refusal is the failure itself",2,turn.events.size)
        assertEquals("Every route once",setOf("$first/a:free","$second/b","gateway"),asked.toSet());assertEquals(3,asked.size)
    }
    @Test fun aRequestCutWhileBeingWrittenWasNeverDelivered(){
        // A pooled connection the server closed: the question is only partly written, so another route may be asked.
        ServerSocket(0,8,InetAddress.getLoopbackAddress()).use{server->
            kotlin.concurrent.thread(isDaemon=true){runCatching{while(true)server.accept().run{
                setSoLinger(true,0);getInputStream().read(ByteArray(64));close()}}}
            val request=okhttp3.Request.Builder().url("http://127.0.0.1:${server.localPort}/").post(object:okhttp3.RequestBody(){
                override fun contentType()=null
                override fun contentLength()=64L*1024*1024
                override fun writeTo(sink:okio.BufferedSink){repeat(1024){sink.write(ByteArray(64*1024))}}
            }).build()
            val call=OkHttpClient.Builder().eventListenerFactory{Dispatch.Listener()}.retryOnConnectionFailure(false).build().newCall(Dispatch.track(request))
            assertThrows(IOException::class.java){call.execute()}
            assertTrue(Dispatch.neverSent(call))
        }
    }
    @Test fun failuresAreToldApart(){
        assertEquals(InferenceFailure.RATE_LIMITED,InferenceFailure.of(RouteRefused(429,"rate_limit")))
        assertEquals(InferenceFailure.EMPTY_ANSWER,InferenceFailure.of(RouteRefused(502,"empty_answer")))
        assertEquals(InferenceFailure.MALFORMED,InferenceFailure.of(RouteRefused(502,"malformed")))
        assertEquals(InferenceFailure.PROVIDER_REJECTED,InferenceFailure.of(RouteRefused(403,"http_403")))
        assertEquals(InferenceFailure.UNSUPPORTED,InferenceFailure.of(RouteRefused(413,"too_large")))
        assertEquals(InferenceFailure.PROVIDER_FAILED,InferenceFailure.of(RouteRefused(503,"http_503")))
        assertEquals(InferenceFailure.GATEWAY,InferenceFailure.of(ApiFailure(502,"x")))
        assertEquals(InferenceFailure.EXHAUSTED,InferenceFailure.of(RoutesExhausted(503,"x")))
        assertEquals(InferenceFailure.CONNECTION,InferenceFailure.of(NeverSentException(IOException("x"))))
        assertEquals(InferenceFailure.CANCELLED,InferenceFailure.of(kotlinx.coroutines.CancellationException()))
        assertEquals("A connection label only when the connection failed",setOf(InferenceFailure.CONNECTION,InferenceFailure.INTERRUPTED),
            InferenceFailure.entries.filter{it.transport}.toSet())
    }
}
