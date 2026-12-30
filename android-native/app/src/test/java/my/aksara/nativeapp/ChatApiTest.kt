package my.aksara.nativeapp

import kotlinx.coroutines.*
import kotlinx.coroutines.flow.toList
import my.aksara.nativeapp.core.network.*
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.*
import org.json.JSONObject
import org.json.JSONArray
import org.junit.Assert.*
import org.junit.Test

class ChatApiTest {
    @Test fun nativeReplyUsesArchiveEnvelopeRatherThanLegacyLimit(){
        val text="x".repeat(150_000)
        val frame=JSONObject().put("type","done").put("reply",text)
        assertEquals(text,(Ndjson.parse(frame.toString()) as ChatEvent.Done).reply)
        frame.put("reply","x".repeat(512_001))
        assertThrows(java.io.IOException::class.java){Ndjson.parse(frame.toString())}
        assertEquals(3,NativeRequestPolicy.prepare(JSONObject().put("question","fixture")).getInt("nativeReplyEnvelope"))
    }
    @Test fun timingDiagnosticsCannotAbortTransport(){
        val captured=mutableListOf<String>()
        emitChatTiming("headersMs=12"){captured.add(it)}
        assertEquals(listOf("headersMs=12"),captured)
        emitChatTiming("firstDeltaTransportMs=15"){throw IllegalStateException("logger unavailable")}
        emitChatTiming("headersMs=12") // Android Log is unmocked on the host JVM.
    }

    private suspend fun awaitNetworkCleanup(client: OkHttpClient) {
        // The socket dispatcher can finish just after the cancelled collector.
        // Require cleanup within a strict deadline rather than on the same tick.
        withTimeout(3_000) {
            while (client.dispatcher.runningCallsCount() != 0) delay(10)
        }
    }

    @Test fun cancellationWaitsForBlockedHttpCallToRelease()=runBlocking {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setSocketPolicy(SocketPolicy.NO_RESPONSE))
            server.start()
            val client=OkHttpClient()
            val job=launch(Dispatchers.Default) {
                ChatApi(server.url("/").toString().removeSuffix("/"),client).chat(JSONObject()).collect {}
            }
            assertNotNull(server.takeRequest(5,java.util.concurrent.TimeUnit.SECONDS))
            withTimeout(3000) { job.cancelAndJoin() }
            awaitNetworkCleanup(client)
        }
    }

    @Test fun cancellationDuringStreamingRetainsBoundedCleanup()=runBlocking {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setHeader("Content-Type","application/x-ndjson")
                .setChunkedBody("{\"type\":\"delta\",\"text\":\"separa\"}\n"+" ".repeat(8192),64)
                // The throttle also paces reading the request, which has to fit in the first second.
                .throttleBody(2048,1,java.util.concurrent.TimeUnit.SECONDS))
            server.start()
            val client=OkHttpClient()
            val first=CompletableDeferred<Unit>()
            val job=launch(Dispatchers.Default) {
                ChatApi(server.url("/").toString().removeSuffix("/"),client).chat(JSONObject()).collect {
                    if(it is ChatEvent.Delta)first.complete(Unit)
                }
            }
            withTimeout(5000) { first.await() }
            withTimeout(3000) { job.cancelAndJoin() }
            awaitNetworkCleanup(client)
            assertEquals("Cancellation must not replay inference",1,server.requestCount)
        }
    }

    @Test fun responseRetainsActualThoughtLedgerWithoutInventingEntries() {
        val event=Ndjson.parse("""{"type":"done","reply":"Analisis","provider":"gemini","thoughtLedger":[{"idea":"Premis A","status":"premis"},{"idea":" ","status":"premis"}]}""") as ChatEvent.Done
        assertEquals(listOf(my.aksara.nativeapp.core.storage.ThoughtEntry("Premis A","premis")),event.thoughtLedger)
        val empty=Ndjson.parse("""{"type":"done","reply":"Hai"}""") as ChatEvent.Done
        assertTrue(empty.thoughtLedger.isEmpty())
    }
    @Test fun productionRoutesCannotUseWorkerFallback(){
        assertEquals("https://aksara-native-gateway.netlify.app",BackendRoutes.PRODUCTION)
        assertEquals(BackendRoutes.PRODUCTION,my.aksara.nativeapp.BuildConfig.API_ORIGIN)
        assertEquals(BackendRoutes.PRODUCTION,BackendRoutes.configuredOrigin)
        assertFalse(BackendRoutes.configuredOrigin.contains("workers.dev"))
        assertEquals("/.netlify/functions/aksara-native-chat",BackendRoutes.CHAT)
        assertEquals("/.netlify/functions/aksara-native-stream",BackendRoutes.STREAM)
    }
    @Test fun providerHealthCallsExactEndpointAndOrigin()=runBlocking {
        MockWebServer().use{server->
            server.enqueue(MockResponse().setBody("""{"nativeProtocol":1,"ok":true,"providers":[{"id":"gemini","status":"ready"}]}"""))
            server.start()
            val origin=server.url("/").toString().removeSuffix("/")
            val json=ChatApi(origin).post(BackendRoutes.CHAT,JSONObject().put("providerStatus",true))
            assertEquals("gemini",json.getJSONArray("providers").getJSONObject(0).getString("id"))
            val request=server.takeRequest()
            assertEquals("POST",request.method)
            assertEquals(BackendRoutes.CHAT,request.path)
            assertEquals(origin,request.getHeader("Origin"))
            assertEquals(1,server.requestCount)
        }
    }
    @Test fun dnsFailureReportsBackendUnreachableNotGeminiOffline()=runBlocking{
        // Hermetic: a system HTTP proxy (CI runners, sandboxes) would resolve the host itself and bypass this DNS.
        val deadDns=OkHttpClient.Builder().proxy(java.net.Proxy.NO_PROXY).dns(object:okhttp3.Dns{
            override fun lookup(hostname:String):List<java.net.InetAddress> =
                throw java.net.UnknownHostException("No A/AAAA")
        }).build()
        val e=runCatching{
            ChatApi(BackendRoutes.PRODUCTION,deadDns).post(BackendRoutes.CHAT,JSONObject().put("providerStatus",true))
        }.exceptionOrNull()
        assertNotNull(e)
        assertTrue(e!!.message.orEmpty().startsWith("Backend unreachable"))
        assertFalse(e.message.orEmpty().contains("Gemini Offline"))
        val streamError=runCatching{
            ChatApi(BackendRoutes.PRODUCTION,deadDns).chat(JSONObject().put("question","uji")).toList()
        }.exceptionOrNull()
        assertNotNull(streamError)
        assertTrue(streamError!!.message.orEmpty().startsWith("Backend unreachable"))
    }
    @Test fun quotaIsNotMistakenForDnsFailure(){
        assertFalse(BackendNetworkErrors.transportFailed(ApiFailure(429,"Groq 429")))
        assertEquals("Groq 429",BackendNetworkErrors.translate(ApiFailure(429,"Groq 429"),BackendRoutes.PRODUCTION).message)
        assertTrue(my.aksara.engine.voice.VoiceBackendFailure.message(java.net.UnknownHostException("no host"),
            BackendRoutes.PRODUCTION).startsWith("Backend unreachable"))
    }
    @Test fun evidenceMetadataIsNotInferredFromConfiguredTools() {
        val event=Ndjson.parse("""{"type":"done","reply":"Jawapan","provider":"groq","model":"safe-model","researchStatus":"search-snippets","toolsUsed":["browser_search"],"evidenceProfile":{"level":"search_excerpt"},"sources":[{"title":"Portal","url":"https://example.org/article"},{"title":"Bukan HTTPS","url":"http://not-safe.example"}]}""") as ChatEvent.Done
        assertEquals("groq",event.provider)
        assertEquals("search_excerpt",event.evidenceLevel)
        assertEquals(listOf("browser_search"),event.toolsUsed)
        assertEquals(1,event.sources.size)
        val noEvidence=Ndjson.parse("""{"type":"done","reply":"Tiada bukti","provider":"gemini","sources":[]}""") as ChatEvent.Done
        assertEquals("no_external_evidence",noEvidence.evidenceLevel)
        assertTrue(noEvidence.toolsUsed.isEmpty())
    }
    @Test fun evidenceClaimsCannotExceedObservedToolsAndSourceLinks() {
        val fabricated=Ndjson.parse("""{"type":"done","reply":"Cuba semak","evidenceProfile":{"level":"page_text"},"sources":[{"title":"Rujukan","url":"https://example.org/a"}]}""") as ChatEvent.Done
        assertEquals("links_only",fabricated.evidenceLevel)
        val noLinks=Ndjson.parse("""{"type":"done","reply":"Cuba semak","toolsUsed":["google_search"],"evidenceProfile":{"level":"grounded_search"}}""") as ChatEvent.Done
        assertEquals("no_external_evidence",noLinks.evidenceLevel)
        val page=Ndjson.parse("""{"type":"done","reply":"Dirujuk","toolsUsed":["tavily_extract"],"evidenceProfile":{"level":"page_text"},"sources":[{"title":"Dokumen","url":"https://example.org"}]}""") as ChatEvent.Done
        assertEquals("page_text",page.evidenceLevel)
    }
    @Test fun searchExcerptDoesNotPretendEntirePageWasRead() {
        val preview=EvidenceIntegrity.formatSources(
            listOf("Hasil" to "https://example.org/a","Duplikasi" to "https://example.org/a"),
            "search_excerpt")
        assertTrue(preview.contains("the full pages were not checked"))
        assertEquals(1,Regex("https://example.org/a").findAll(preview).count())
        assertTrue(EvidenceIntegrity.formatSources(listOf("Palsu" to "javascript:alert(1)"),"page_text").isEmpty())
    }
    @Test fun sourceTitlesCannotInjectMarkdownLinks() {
        val markdown=EvidenceIntegrity.formatSources(
            listOf("Sumber](https://evil.example)" to "https://example.org/a(b)"),"links_only")
        assertFalse(markdown.contains("](https://evil.example)"))
        assertTrue(markdown.contains("https://example.org/a%28b%29"))
        assertTrue(markdown.contains("The pages were not checked"))
    }
    @Test fun signedFileReceiptsAreSentToBackendWithoutUploadingFileBytes()=runBlocking {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setHeader("Content-Type","application/json")
                .setBody("""{"nativeProtocol":1,"reply":"PDF dianalisis","provider":"gemini"}"""))
            server.start()
            val receipt="signed.receipt.example"
            val payload=JSONObject().put("question","Analisis PDF ini")
                .put("fileUploads",org.json.JSONArray().put(receipt))
            val events=ChatApi(server.url("/").toString().removeSuffix("/")).chat(payload).toList()
            assertEquals("PDF dianalisis",(events.last() as ChatEvent.Done).reply)
            val sent=JSONObject(server.takeRequest().body.readUtf8())
            assertEquals(receipt,sent.getJSONArray("fileUploads").getString(0))
            assertFalse(sent.has("fileUri"))
            assertEquals(1,server.requestCount)
        }
    }

    @Test fun actualImageVideoAndAudioAttachmentsReachChatBackend()=runBlocking {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setResponseCode(200)
                .setHeader("Content-Type","application/json")
                .setBody("""{"nativeProtocol":1,"reply":"Lampiran diterima","provider":"gemini","sources":[]}"""))
            server.start()
            val media=JSONArray()
                .put(JSONObject().put("name","foto.jpg").put("mimeType","image/jpeg").put("data","AQID"))
                .put(JSONObject().put("name","klip.mp4").put("mimeType","video/mp4").put("data","BAUG"))
                .put(JSONObject().put("name","suara.mp3").put("mimeType","audio/mpeg").put("data","BwgJ"))
            val request=JSONObject()
                .put("question","Sila analisis kandungan lampiran ini.")
                .put("media",media)
            val events=ChatApi(server.url("/").toString().removeSuffix("/")).chat(request).toList()
            assertEquals("Lampiran diterima",(events.last() as ChatEvent.Done).reply)
            assertEquals(1,server.requestCount)
            val received=server.takeRequest()
            assertEquals(BackendRoutes.STREAM,received.path)
            val body=JSONObject(received.body.readUtf8())
            assertEquals("Sila analisis kandungan lampiran ini.",body.getString("question"))
            val sent=body.getJSONArray("media")
            assertEquals(3,sent.length())
            assertEquals("image/jpeg",sent.getJSONObject(0).getString("mimeType"))
            assertEquals("AQID",sent.getJSONObject(0).getString("data"))
            assertEquals("video/mp4",sent.getJSONObject(1).getString("mimeType"))
            assertEquals("BAUG",sent.getJSONObject(1).getString("data"))
            assertEquals("audio/mpeg",sent.getJSONObject(2).getString("mimeType"))
        }
    }

    @Test fun successfulJsonResponseNeverDuplicatesInference()=runBlocking {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setResponseCode(200)
                .setHeader("Content-Type","application/json")
                .setBody("""{"nativeProtocol":1,"reply":"Dijawab sekali","provider":"local","sources":[]}"""))
            server.start()
            val events=ChatApi(server.url("/").toString().removeSuffix("/")).chat(JSONObject().put("question","test")).toList()
            assertEquals("Dijawab sekali",(events.last() as ChatEvent.Done).reply)
            assertEquals("200 JSON must not trigger second call",1,server.requestCount)
        }
    }
    @Test fun jsonRateLimitReturnsBackendRetryAfterWithoutAnotherRequest()=runBlocking {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setResponseCode(429).setHeader("Content-Type","application/json")
                .setBody("""{"error":"Semua provider sibuk","retryAfterSeconds":47}"""))
            server.start()
            val api=ChatApi(server.url("/").toString().removeSuffix("/"))
            val failure=runCatching {
                api.post(BackendRoutes.CHAT, JSONObject().put("question","x"))
            }.exceptionOrNull()
            assertTrue(failure is ApiFailure)
            assertEquals(429,(failure as ApiFailure).status)
            assertEquals("47",failure.retryAfter)
            assertEquals(1,server.requestCount)
        }
    }
    @Test fun streamRateLimitDoesNotTriggerDuplicateFallback()=runBlocking {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setResponseCode(429).setHeader("Content-Type","application/json")
                .setBody("""{"error":"Sila cuba semula","retryAfterSeconds":21}"""))
            server.start()
            val failure=runCatching {
                ChatApi(server.url("/").toString().removeSuffix("/")).chat(JSONObject().put("question","x")).toList()
            }.exceptionOrNull()
            assertTrue(failure is ApiFailure)
            assertEquals("21",(failure as ApiFailure).retryAfter)
            assertEquals(1,server.requestCount)
        }
    }
    @Test fun interruptedNdjsonErrorRetainsRetryAfter() {
        val error=assertThrows(ApiFailure::class.java) {
            Ndjson.parse("""{"type":"error","status":429,"retryAfterSeconds":33,"error":"Provider rate-limited"}""")
        }
        assertEquals(429,error.status)
        assertEquals("33",error.retryAfter)
    }
    @Test fun ndjsonRejectsTruncatedJson() { assertThrows(java.io.IOException::class.java){Ndjson.parse("{broken") } }
    @Test fun errorFrameIsNeverSuccess() { assertThrows(ApiFailure::class.java){Ndjson.parse("{\"type\":\"error\",\"error\":\"rate limited\",\"status\":429}")} }
    @Test fun preservesUnicodeAndHistoryThroughRealHttpStream()=runBlocking {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setHeader("Content-Type","application/x-ndjson").setBody("{\"type\":\"delta\",\"text\":\"cahaya ☀\"}\n{\"type\":\"done\",\"nativeProtocol\":1,\"reply\":\"cahaya ☀\",\"provider\":\"fixture\"}\n"))
            server.start();val origin=server.url("/").toString().removeSuffix("/")
            val events=ChatApi(origin).chat(JSONObject().put("question","Kenapa?")).toList()
            assertEquals("cahaya ☀",(events.last() as ChatEvent.Done).reply)
            val request=server.takeRequest();assertEquals(origin,request.getHeader("Origin"));assertTrue(request.body.readUtf8().contains("Kenapa?"))
        }
    }
    @Test fun interruptedStreamDoesNotSilentlyFallback()=runBlocking {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setHeader("Content-Type","application/x-ndjson").setBody("{\"type\":\"delta\",\"text\":\"separa\"}\n"));server.start()
            var failure:Throwable?=null
            try {ChatApi(server.url("/").toString().removeSuffix("/")).chat(JSONObject()).toList()} catch(e:Throwable){failure=e}
            assertNotNull(failure);assertEquals(1,server.requestCount)
        }
    }
    @Test fun unsupportedStreamFallsBackOnlyBeforeDeltas()=runBlocking {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setResponseCode(404));server.enqueue(MockResponse().setBody("{\"nativeProtocol\":1,\"reply\":\"jawapan\",\"provider\":\"fixture\"}"));server.start()
            val events=ChatApi(server.url("/").toString().removeSuffix("/")).chat(JSONObject()).toList()
            assertEquals(1,events.size);assertEquals(2,server.requestCount)
        }
    }
    @Test fun heartbeatFramesAreNeverAnswerTextAndTheStreamCompletesOnce()=runBlocking {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setHeader("Content-Type","application/x-ndjson").setBody(
                "{\"type\":\"start\",\"version\":1}\n{\"type\":\"ping\"}\n{\"type\":\"ping\"}\n{\"type\":\"done\",\"nativeProtocol\":1,\"reply\":\"RM5,000\",\"provider\":\"fixture\"}\n"))
            server.start()
            val events=ChatApi(server.url("/").toString().removeSuffix("/")).chat(JSONObject().put("question","q")).toList()
            assertEquals(1,events.size)
            assertEquals("RM5,000",(events.single() as ChatEvent.Done).reply)
            assertEquals(1,server.requestCount)
        }
    }
    @Test fun idlePingsPreserveAResponseLongerThanItsReadInactivityBudget()=runBlocking {
        // MockWebServer.throttleBody also paces the incoming POST. With the real
        // native inference envelope, it could time out before sending any headers.
        // Drain the request normally and pace only complete outgoing NDJSON frames.
        val server=com.sun.net.httpserver.HttpServer.create(java.net.InetSocketAddress("127.0.0.1",0),0)
        val requests=java.util.concurrent.atomic.AtomicInteger()
        val readBudgetMs=3000L
        server.createContext("/"){exchange->
            requests.incrementAndGet()
            try {
                exchange.requestBody.use{it.transferTo(java.io.OutputStream.nullOutputStream())}
                exchange.responseHeaders.set("Content-Type","application/x-ndjson")
                exchange.sendResponseHeaders(200,0)
                exchange.responseBody.use{body->
                    val ping="{\"type\":\"ping\"}\n".toByteArray(Charsets.UTF_8)
                    repeat(14){
                        body.write(ping);body.flush()
                        Thread.sleep(250)
                    }
                    body.write("{\"type\":\"done\",\"nativeProtocol\":1,\"reply\":\"late answer\",\"provider\":\"fixture\"}\n".toByteArray(Charsets.UTF_8))
                    body.flush()
                }
            } finally {exchange.close()}
        }
        server.start()
        try {
            val client=OkHttpClient.Builder().readTimeout(readBudgetMs,java.util.concurrent.TimeUnit.MILLISECONDS)
                .callTimeout(20,java.util.concurrent.TimeUnit.SECONDS).retryOnConnectionFailure(false).build()
            val started=System.nanoTime()
            val events=ChatApi("http://127.0.0.1:${server.address.port}",client).chat(JSONObject().put("question","q")).toList()
            assertTrue(java.util.concurrent.TimeUnit.NANOSECONDS.toMillis(System.nanoTime()-started)>readBudgetMs)
            assertEquals("late answer",(events.single() as ChatEvent.Done).reply)
            assertEquals(1,requests.get())
        } finally {server.stop(0)}
    }
    @Test fun aTrulyIdleSocketStillTimesOutWithoutRequestReplay()=runBlocking {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setHeader("Content-Type","application/x-ndjson")
                .setBody("{\"type\":\"done\",\"nativeProtocol\":1,\"reply\":\"late answer\",\"provider\":\"fixture\"}\n")
                .setBodyDelay(5,java.util.concurrent.TimeUnit.SECONDS))
            server.start()
            val client=OkHttpClient.Builder().readTimeout(2,java.util.concurrent.TimeUnit.SECONDS)
                .callTimeout(15,java.util.concurrent.TimeUnit.SECONDS).retryOnConnectionFailure(false).build()
            var failure:Throwable?=null
            try {
                ChatApi(server.url("/").toString().removeSuffix("/"),client).chat(JSONObject().put("question","q")).toList()
            } catch(e:java.io.IOException){failure=e}
            assertTrue(generateSequence(failure){it.cause}.any{it is java.net.SocketTimeoutException})
            assertEquals(1,server.requestCount)
        }
    }
    @Test fun streamClosedBeforeFirstTokenIsReportedInEnglishAndNeverReplayed()=runBlocking {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setHeader("Content-Type","application/x-ndjson").setBody("{\"type\":\"start\",\"version\":1}\n{\"type\":\"ping\"}\n"))
            server.start()
            var failure:Throwable?=null
            try{ChatApi(server.url("/").toString().removeSuffix("/")).chat(JSONObject().put("question","q")).toList()}catch(e:Throwable){failure=e}
            assertEquals(StreamEnd.message(false),failure?.message)
            assertTrue(failure!!.message!!.startsWith("The gateway connection closed before the provider answered"))
            assertEquals("no duplicate inference",1,server.requestCount)
        }
    }
    @Test fun gatewayTimeoutErrorFrameKeepsItsOwnStatusAndMessage()=runBlocking {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setHeader("Content-Type","application/x-ndjson").setBody(
                "{\"type\":\"start\",\"version\":1}\n{\"type\":\"error\",\"status\":504,\"code\":\"STREAM_INTERRUPTED\",\"error\":\"The provider did not finish within the gateway streaming time limit.\",\"retryAfterSeconds\":3}\n"))
            server.start()
            var failure:Throwable?=null
            try{ChatApi(server.url("/").toString().removeSuffix("/")).chat(JSONObject().put("question","q")).toList()}catch(e:Throwable){failure=e}
            val api=failure as ApiFailure
            assertEquals(504,api.status)
            assertEquals("3",api.retryAfter)
            assertTrue(api.message!!.contains("streaming time limit"))
            assertEquals(1,server.requestCount)
        }
    }

    @Test fun correlatedAttemptSurvivesMissingTerminalAndNeverBecomesCompletedProvider()=runBlocking {
        MockWebServer().use { server ->
            server.dispatcher=object:Dispatcher(){
                override fun dispatch(request:RecordedRequest):MockResponse {
                    val id=requireNotNull(request.getHeader("X-Aksara-Request-Id"))
                    val transport=JSONObject().put("type","transport").put("requestId",id).put("runtime","netlify")
                        .put("versionId","0123456789abcdef01234567").put("envelopeMs",60_000)
                        .put("attemptProvider","ilmu").put("attemptModel","ilmu-glm-5.3-flash")
                    return MockResponse().setHeader("Content-Type","application/x-ndjson")
                        .setHeader("X-Aksara-Request-Id",id)
                        .setBody(transport.toString()+"\n{\"type\":\"delta\",\"text\":\"separa\"}\n")
                }
            }
            server.start()
            val events=mutableListOf<ChatEvent>()
            val failure=try{
                ChatApi(server.url("/").toString().removeSuffix("/")).chat(JSONObject(),transportAudit=true).collect{events+=it}
                null
            }catch(error:java.io.IOException){error}
            assertTrue(failure is AnswerInterrupted)
            val id=server.takeRequest().getHeader("X-Aksara-Request-Id")
            val stages=events.filterIsInstance<ChatEvent.Stage>()
            assertEquals("dispatch",stages.first().audit["Gateway attempt phase"])
            assertEquals(id,stages.first().audit["Gateway attempt request ID"])
            assertEquals("missing_terminal",stages.last().audit["Gateway attempt phase"])
            assertEquals("netlify",stages.last().audit["Gateway attempt runtime"])
            assertEquals("ilmu",stages.last().audit["Gateway attempted provider"])
            assertEquals("ilmu-glm-5.3-flash",stages.last().audit["Gateway attempted model"])
            assertEquals("60000",stages.last().audit["Gateway attempt envelope ms"])
            assertNotNull(stages.last().audit["Gateway attempt first delta ms"])
            assertNotNull(stages.last().audit["Gateway attempt last delta ms"])
            assertEquals("separa",events.filterIsInstance<ChatEvent.Delta>().single().text)
            assertEquals(0,events.filterIsInstance<ChatEvent.Done>().size)
            assertEquals(1,server.requestCount)
        }
    }

    @Test fun speechCommitOnlyArrivesWithCorrelatedVoiceText()=runBlocking {
        suspend fun run(voice:Boolean,correlated:Boolean,stageFirst:Boolean,hasDelta:Boolean):List<ChatEvent>{
            MockWebServer().use { server ->
                server.dispatcher=object:Dispatcher(){
                    override fun dispatch(request:RecordedRequest):MockResponse{
                        val id=requireNotNull(request.getHeader("X-Aksara-Request-Id"))
                        val marker="""{"type":"stage","phase":"voice_text_committed"}"""
                        val delta="""{"type":"delta","text":"Selamat pagi."}"""
                        val done="""{"type":"done","nativeProtocol":1,"reply":"Selamat pagi.","provider":"ilmu","model":"ilmu-glm-5.3-flash"}"""
                        val frames=if(hasDelta) {
                            if(stageFirst) listOf(marker,marker,delta,done) else listOf(delta,marker,done)
                        }else listOf(marker,done)
                        return MockResponse().setHeader("Content-Type","application/x-ndjson")
                            .setHeader("X-Aksara-Request-Id",if(correlated)id else "wrong")
                            .setBody(frames.joinToString("\n",postfix="\n"))
                    }
                }
                server.start()
                return ChatApi(server.url("/").toString().removeSuffix("/")).chat(JSONObject().put("voiceTurn",voice)).toList()
            }
        }
        val valid=run(true,true,true,true)
        assertEquals(listOf(ChatEvent.Stage(VOICE_TEXT_COMMITTED),ChatEvent.Delta("Selamat pagi.")),valid.take(2))
        assertEquals(1,valid.filterIsInstance<ChatEvent.Stage>().size)
        for(events in listOf(run(false,true,true,true),run(true,false,true,true),run(true,true,false,true),run(true,true,true,false))){
            assertTrue(events.filterIsInstance<ChatEvent.Stage>().none{it.phase==VOICE_TEXT_COMMITTED})
            assertEquals("Selamat pagi.",events.filterIsInstance<ChatEvent.Done>().single().reply)
        }
    }

    @Test fun voiceTimingIsClearedWhenGatewayFallsBackBeforeAnswer(){
        val audit=GatewayAttemptAudit("example.test","id",100,100)
        audit.correlated=true
        fun frame()=JSONObject().put("requestId","id").put("runtime","netlify").put("upstreamDispatchCount",1)
        assertTrue(audit.accept(frame().put("gatewayAdmissionMs",33).put("upstreamFirstTextMs",77)))
        assertEquals("77",audit.completed(100)["Provider first text ms"])
        assertTrue(audit.accept(frame()))
        assertNull(audit.completed(100)["Gateway admission ms"])
        assertNull(audit.completed(100)["Provider first text ms"])
        assertEquals("1",audit.completed(100)["Provider dispatch count"])
    }

    @Test fun terminalProviderAttributionRemainsActualAndMetadataRequiresCorrelation()=runBlocking {
        MockWebServer().use { server ->
            server.dispatcher=object:Dispatcher(){
                override fun dispatch(request:RecordedRequest):MockResponse {
                    val id=requireNotNull(request.getHeader("X-Aksara-Request-Id"))
                    val spoof=JSONObject().put("type","transport").put("requestId","wrong").put("runtime","netlify")
                        .put("attemptProvider","ilmu").put("attemptModel","ilmu-glm-5.3-flash").put("envelopeMs",99_000)
                    val valid=JSONObject().put("requestId",id).put("runtime","netlify").put("envelopeMs",20_000)
                        .put("versionId","0123456789abcdef01234567").put("deploymentRevision","7a7ca4ccaeef929023e9248d63f0eb8b0213650c").put("streamBudgetMs",19_000)
                        .put("inferenceBudgetMs",18_000).put("providerRemainingMs",-1).put("elapsedMs",1.5)
                        .put("gatewayAdmissionMs",42).put("upstreamFirstTextMs",2300).put("upstreamCompleteMs",9050).put("upstreamDispatchCount",2)
                    val done=JSONObject().put("type","done").put("nativeProtocol",1).put("reply","complete")
                        .put("provider","groq").put("model","actual-model").put("gatewayTransport",valid)
                        .put("outputBudget",JSONObject().put("source","provider_wire").put("tokens",16_384))
                    return MockResponse().setHeader("Content-Type","application/x-ndjson").setHeader("X-Aksara-Request-Id",id)
                        .setBody(spoof.toString()+"\n"+done.toString()+"\n")
                }
            }
            server.start()
            val events=ChatApi(server.url("/").toString().removeSuffix("/")).chat(JSONObject(),transportAudit=true).toList()
            val done=events.filterIsInstance<ChatEvent.Done>().single()
            val id=server.takeRequest().getHeader("X-Aksara-Request-Id")
            assertEquals("groq",done.provider)
            assertEquals("actual-model",done.model)
            assertEquals(id,done.nativeAudit["Gateway request ID"])
            assertEquals("20000",done.nativeAudit["Gateway envelope ms"])
            assertEquals("netlify",done.nativeAudit["Gateway runtime"])
            assertEquals("0123456789abcdef01234567",done.nativeAudit["Gateway deployment ID"])
            assertEquals("7a7ca4ccaeef929023e9248d63f0eb8b0213650c",done.nativeAudit["Gateway deployment revision"])
            assertEquals("provider_wire",done.nativeAudit["Output budget source"])
            assertEquals("16384",done.nativeAudit["Output token limit sent"])
            assertNull(done.nativeAudit["Gateway attempted provider"])
            assertNull(done.nativeAudit["Provider remaining deadline ms"])
            assertNull(done.nativeAudit["Gateway elapsed ms"])
            assertEquals("42",done.nativeAudit["Gateway admission ms"])
            assertEquals("2300",done.nativeAudit["Provider first text ms"])
            assertEquals("9050",done.nativeAudit["Provider completion ms"])
            assertEquals("2",done.nativeAudit["Provider dispatch count"])
            assertEquals(1,server.requestCount)
        }
    }

    @Test fun netlifyPreviewRouteRequiresExactConfiguredDebugOriginAndExplicitServerFlag(){
        val preview="https://deploy-preview-337--aksara-native-gateway.netlify.app"
        assertTrue(BackendRoutes.netlifyPreviewOrigin(preview,preview,true))
        for(bad in listOf("http://deploy-preview-337--aksara-native-gateway.netlify.app",
            "https://deploy-preview-0--aksara-native-gateway.netlify.app",
            "https://deploy-preview-0337--aksara-native-gateway.netlify.app",
            "https://deploy-preview-337--aksara-native-gateway.netlify.app/",
            preview+":443",preview+"?secret=x",preview+".example.com",
            "https://deploy-preview-337--another.netlify.app")){
            assertFalse(bad,BackendRoutes.netlifyPreviewOrigin(bad,bad,true))
            assertEquals(BackendRoutes.STREAM,BackendRoutes.streamPath(bad,bad,true,true))
        }
        assertFalse(BackendRoutes.netlifyPreviewOrigin(preview,preview,false))
        assertFalse(BackendRoutes.netlifyPreviewOrigin(preview,BackendRoutes.PRODUCTION,true))
        assertEquals(BackendRoutes.STREAM,BackendRoutes.streamPath(preview,preview,false,true))
        assertEquals(BackendRoutes.STREAM,BackendRoutes.streamPath(preview,preview,true,false))
        assertEquals("/api/aksara-native-stream-preview",BackendRoutes.streamPath(preview,preview,true,true))
        assertEquals(170L,ChatTransportBudget.CALL_TIMEOUT_SECONDS)
        assertEquals(1_840_000L,ChatTransportBudget.gatewayCollectionTimeoutMs(BackendRoutes.PRODUCTION))
        assertEquals(190_000L,ChatTransportBudget.gatewayCollectionTimeoutMs("http://localhost"))
        assertEquals(BackendRoutes.NETLIFY_SERVER_STREAM,BackendRoutes.streamPath(BackendRoutes.PRODUCTION,BackendRoutes.PRODUCTION,false,false))
        assertEquals(BackendRoutes.STREAM,BackendRoutes.streamPath(BackendRoutes.PRODUCTION,preview,true,true))
        assertEquals("netlify-server",BackendRoutes.streamRuntime(BackendRoutes.NETLIFY_SERVER_STREAM))
    }

    @Test fun serverRuntimeMetadataRequiresExplicitServerExpectationAndRemainsBounded(){
        val transport=JSONObject().put("requestId","same-id").put("runtime","netlify-server-preview")
            .put("envelopeMs",1_800_000).put("streamBudgetMs",1_800_001).put("inferenceBudgetMs",1_797_000)
        val function=GatewayAttemptAudit("fixture","same-id",170_000,165_000)
        val server=GatewayAttemptAudit("fixture","same-id",1_820_000,165_000,"netlify-server-preview")
        function.correlated=true
        server.correlated=true
        val production=GatewayAttemptAudit("fixture","same-id",1_820_000,165_000,"netlify-server")
        production.correlated=true
        assertFalse(production.accept(transport))
        assertFalse(function.accept(transport))
        assertTrue(server.accept(transport))
        transport.put("runtime","netlify-server")
        assertTrue(production.accept(transport))
        assertEquals("1800000",production.attempt(40_000)["Gateway attempt envelope ms"])
        assertFalse(server.accept(transport))
        transport.put("runtime","netlify-server-preview")
        val audit=server.attempt(40_000)
        assertEquals("netlify-server-preview",audit["Gateway attempt runtime"])
        assertEquals("1800000",audit["Gateway attempt envelope ms"])
        assertEquals("1797000",audit["Gateway attempt inference deadline ms"])
        assertNull(audit["Gateway attempt stream budget ms"])
        assertEquals("1820000",audit["Android HTTP deadline ms"])
        assertEquals("165000",audit["Android HTTP idle timeout ms"])
        assertFalse(server.accept(transport.put("runtime","netlify")))
        // A Functions receipt may truthfully advertise its full 60s ceiling,
        // but cannot imply that Server's long-running envelope applies to it.
        transport.put("envelopeMs",60_000).put("streamBudgetMs",60_001)
        assertTrue(function.accept(transport))
        val functionAudit=function.attempt(40_000)
        assertEquals("60000",functionAudit["Gateway attempt envelope ms"])
        assertNull(functionAudit["Gateway attempt stream budget ms"])
        assertNull(functionAudit["Gateway attempt inference deadline ms"])
        assertEquals("170000",functionAudit["Android HTTP deadline ms"])
    }
}
