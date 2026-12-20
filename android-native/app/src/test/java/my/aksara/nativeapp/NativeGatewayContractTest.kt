package my.aksara.nativeapp

import my.aksara.nativeapp.core.network.*
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.flow.toList
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.*
import org.json.JSONObject
import org.json.JSONArray
import org.junit.Assert.*
import org.junit.Test

class NativeGatewayContractTest {
    @Test fun protectedRoutePinsModelBeforeDisclosureAndRejectsDrift() = runBlocking {
        MockWebServer().use { server ->
            server.start()
            val origin = server.url("/").toString().removeSuffix("/")
            val api = ChatApi(origin, OkHttpClient(), nativeCore = true, nativeOrigin = origin)
            val receipt = JSONObject().put("nativeProtocol", 1).put("nativeMcpProtocol", 2)
                .put("provider", "groq").put("model", "openai/gpt-oss-120b")
            server.enqueue(MockResponse().setBody(receipt.toString()))
            val route = requireNotNull(api.adaptiveMcpRoute())
            val discovery = server.takeRequest()
            assertEquals(BackendRoutes.NATIVE_MCP, discovery.path)
            val metadata = JSONObject(discovery.body.readUtf8())
            assertEquals(2, metadata.length())
            assertTrue(metadata.getBoolean("discover"))
            assertEquals(2, metadata.getInt("nativeMcpProtocol"))
            assertTrue(route.recipient.contains(route.model))
            val changed = receipt.put("nativeDecision", true).put("toolsUsed", org.json.JSONArray()).put("model", "changed")
            server.enqueue(MockResponse().setBody(changed.toString()))
            var admitted = false
            val failure = runCatching {
                api.postAdaptiveMcpSelection(route, "fixture", false, { admitted = true }, true, null)
            }.exceptionOrNull()
            assertTrue(admitted)
            assertTrue(failure is IllegalStateException)
            val sent = server.takeRequest()
            assertEquals(BackendRoutes.NATIVE_MCP, sent.path)
            val body = JSONObject(sent.body.readUtf8())
            assertEquals(route.provider, body.getString("recipient"))
            assertEquals(route.model, body.getString("model"))
            assertFalse(body.has("continuation"))
            assertFalse(body.has("history"))
            assertTrue(runCatching {
                api.postAdaptiveMcpSelection(route, "fixture", false, { error("consent revoked") }, true, null)
            }.isFailure)
            assertEquals(2, server.requestCount)
        }
    }

    @Test fun singleDedicatedOriginUsesNativeChatAndAllAuxiliaryRoutes()=runBlocking {
        MockWebServer().use { server ->
            server.start()
            val origin=server.url("/").toString().removeSuffix("/")
            val api=ChatApi(origin,OkHttpClient(),nativeCore=true,nativeOrigin=origin)
            val routes=listOf(
                BackendRoutes.CHAT to BackendRoutes.NATIVE_CHAT,
                BackendRoutes.LIVE_TOKEN to BackendRoutes.LIVE_TOKEN,
                BackendRoutes.LARGE_UPLOAD to BackendRoutes.LARGE_UPLOAD,
                BackendRoutes.STUDIO_IMAGE to BackendRoutes.STUDIO_IMAGE,
                BackendRoutes.STUDIO_ENHANCE to BackendRoutes.STUDIO_ENHANCE
            )
            for ((requested,expected) in routes) {
                server.enqueue(MockResponse().setHeader("Content-Type","application/json").setBody("""{"nativeProtocol":1,"reply":"ok"}"""))
                api.post(requested,JSONObject().put("question","hello"))
                val sent=server.takeRequest()
                assertEquals(expected,sent.path)
                assertEquals(origin,sent.getHeader("Origin"))
            }
            assertEquals(routes.size,server.requestCount)
        }
    }

    @Test fun nativePlanUsesDedicatedRoutesAndDoesNotReplayWeb()=runBlocking{
        MockWebServer().use{server->
            server.enqueue(MockResponse().setResponseCode(404))
            server.enqueue(MockResponse().setHeader("Content-Type","application/json").setBody("""{"reply":"Native","provider":"gemini","nativeProtocol":1}"""))
            server.start()
            val origin=server.url("/").toString().removeSuffix("/")
            val api=ChatApi(origin,OkHttpClient(),nativeCore=true)
            api.chat(JSONObject().put("question","uji Kotlin")).toList()
            val first=server.takeRequest()
            assertEquals(BackendRoutes.NATIVE_STREAM,first.path)
            val json=JSONObject(first.body.readUtf8())
            assertEquals(1,json.getInt("nativeProtocol"))
            assertEquals("general",json.getJSONObject("nativePlan").getString("task"))
            assertEquals(BackendRoutes.NATIVE_CHAT,server.takeRequest().path)
            assertEquals(2,server.requestCount)
        }
    }
    @Test fun dedicatedOriginKeepsOtherRoutesOnOriginalBackend()=runBlocking{
        MockWebServer().use{web->MockWebServer().use{native->
            web.start();native.start()
            web.enqueue(MockResponse().setBody("""{"token":"mock"}"""))
            native.enqueue(MockResponse().setBody("""{"reply":"native","provider":"gemini","nativeProtocol":1}"""))
            val original=web.url("/").toString().removeSuffix("/")
            val dedicated=native.url("/").toString().removeSuffix("/")
            val api=ChatApi(original,OkHttpClient(),nativeCore=true,nativeOrigin=dedicated)
            api.post(BackendRoutes.CHAT,JSONObject().put("question","hello"))
            api.post(BackendRoutes.LIVE_TOKEN,JSONObject())
            assertEquals(BackendRoutes.NATIVE_CHAT,native.takeRequest().path)
            assertEquals(BackendRoutes.LIVE_TOKEN,web.takeRequest().path)
            assertEquals(1,native.requestCount)
            assertEquals(1,web.requestCount)
        }}
    }
    @Test fun ordinaryHistoryFallbackRequiresConsent(){
        val history=org.json.JSONArray().put(JSONObject().put("role","user").put("content","Kotlin concurrency"))
        val payload=JSONObject().put("question","Pendekkan kepada tiga ayat").put("history",history)
        assertEquals(1,NativeRequestPolicy.prepare(payload).getJSONObject("nativePlan").getJSONArray("providers").length())
        payload.put("contextFallback",true)
        val plan=NativeRequestPolicy.prepare(payload).getJSONObject("nativePlan")
        val providers=plan.getJSONArray("providers")
        assertEquals(listOf("gemini","groq","workers_ai","openrouter","sealion","crowllm","apisfreellm","nararouter"),(0 until providers.length()).map{providers.getString(it)})
        assertTrue(plan.getBoolean("private"))
        assertFalse(plan.getBoolean("search"))
        assertTrue(plan.getBoolean("contextFallback"))
        assertFalse(plan.getBoolean("safeContextFallback"))
        payload.put("history",org.json.JSONArray().put(JSONObject().put("role","user").put("content","OTP 123456")))
        val fullHistoryPlan=NativeRequestPolicy.prepare(payload).getJSONObject("nativePlan")
        assertEquals(8,fullHistoryPlan.getJSONArray("providers").length())
        assertTrue(fullHistoryPlan.getBoolean("contextFallback"))
        assertFalse(fullHistoryPlan.getBoolean("safeContextFallback"))
        payload.put("memoryNotes","nota pemilik").put("summary","ringkasan sesi").put("thoughtLedger",org.json.JSONArray().put(JSONObject().put("idea","idea pengguna")))
        val fullMemoryPlan=NativeRequestPolicy.prepare(payload).getJSONObject("nativePlan")
        assertEquals(8,fullMemoryPlan.getJSONArray("providers").length())
        assertTrue(fullMemoryPlan.getBoolean("contextFallback"))
        assertFalse(fullMemoryPlan.getBoolean("safeContextFallback"))
        payload.put("contextFallback",false)
        val optOut=NativeRequestPolicy.prepare(payload).getJSONObject("nativePlan")
        assertEquals(1,optOut.getJSONArray("providers").length())
        assertFalse(optOut.getBoolean("safeContextFallback"))
    }
    @Test fun cameraVisionSearchKeepsImagePrivateAndUsesDedicatedGatewayFlag(){
        val image=JSONObject().put("mimeType","image/jpeg").put("data","AAAA")
        val payload=JSONObject().put("question","CAMERA_VISION_SEARCH: Cari maklumat awam tentang subjek utama imej ini")
            .put("media",org.json.JSONArray().put(image))
        val prepared=NativeRequestPolicy.prepare(payload)
        val plan=prepared.getJSONObject("nativePlan")
        assertTrue(prepared.getBoolean("cameraVisionSearch"))
        assertTrue(plan.getBoolean("visionSearch"))
        assertTrue(plan.getBoolean("private"))
        assertFalse(plan.getBoolean("search"))
        assertEquals("research",plan.getString("task"))
        assertEquals(listOf("gemini"),(0 until plan.getJSONArray("providers").length()).map{plan.getJSONArray("providers").getString(it)})
    }
    @Test fun cameraVisionSearchDoesNotAcceptNonImageMedia(){
        val media=org.json.JSONArray().put(JSONObject().put("mimeType","audio/mpeg").put("data","AAAA"))
        val payload=JSONObject().put("question","CAMERA_VISION_SEARCH: Cari maklumat awam tentang kandungan ini").put("media",media)
        val prepared=NativeRequestPolicy.prepare(payload)
        assertFalse(prepared.getBoolean("cameraVisionSearch"))
        assertFalse(prepared.getJSONObject("nativePlan").getBoolean("visionSearch"))
    }
    @Test fun fullTextFallbackDoesNotPermitUnsupportedCurrentInput(){
        val base=JSONObject().put("question","kontena").put("memoryNotes","nota pemilik").put("contextFallback",true)
        val plan=NativeRequestPolicy.prepare(base).getJSONObject("nativePlan")
        assertEquals(8,plan.getJSONArray("providers").length())
        assertFalse(plan.getBoolean("safeContextFallback"))
        assertTrue(plan.getBoolean("contextFallback"))
        for ((key,value) in listOf<Pair<String,Any>>("question" to "kata laluan aku","documentText" to "dokumen","episodicContext" to "arkib","nativeSynthesis" to true,"media" to org.json.JSONArray().put(JSONObject()),"fileUploads" to org.json.JSONArray().put(JSONObject()))){
            val blocked=NativeRequestPolicy.prepare(JSONObject(base.toString()).put(key,value)).getJSONObject("nativePlan")
            assertEquals(key,if(key=="episodicContext")NativeRequestPolicy.memoryProposalProviders.size else 1,blocked.getJSONArray("providers").length())
            assertFalse(key,blocked.getBoolean("safeContextFallback"))
        }
    }
    @Test fun contextualLabelsDoNotMaskActualCredentialAssignments(){
        for(q in listOf("API authorization: abcdef","LLM token: abcdef","token aku ialah abcdef")){
            val p=NativeRequestPolicy.prepare(JSONObject().put("question",q).put("contextFallback",true)).getJSONObject("nativePlan")
            assertEquals(q,1,p.getJSONArray("providers").length())
            assertFalse(q,p.getBoolean("contextFallback"))
        }
    }
    @Test fun equalAdaptiveAdmissionHasNoPrivilegedVendor(){
        val payload=JSONObject().put("question","Apakah projek peribadi aku?").put("memoryNotes","[Pengetahuan pengguna] Projek utama => Nebula").put("equalProviderPool",true).put("contextFallback",true)
        fun plan()=NativeRequestPolicy.prepare(payload).getJSONObject("nativePlan")
        val allowed=plan()
        assertTrue(allowed.getBoolean("equalProviderPool"))
        assertEquals(NativeRequestPolicy.memoryProposalProviders,(0 until allowed.getJSONArray("providers").length()).map{allowed.getJSONArray("providers").getString(it)}.toSet())
        payload.put("contextFallback",false)
        assertEquals(0,plan().getJSONArray("providers").length())
        payload.put("contextFallback",true).put("question","token LLM = abcdef")
        assertEquals(0,plan().getJSONArray("providers").length())
        payload.put("question","Apakah portfolio peribadi aku?")
        assertTrue(plan().getJSONArray("providers").length()>1)
        payload.put("contextFallback",false).put("memoryNotes","").put("question","Terangkan compiler")
        assertTrue(plan().getJSONArray("providers").length()>1)
        payload.put("documentText","ordinary document").put("documentFallbackConsent",true)
        assertTrue(plan().getJSONArray("providers").length()>1)
        payload.put("memoryNotes","owner note")
        assertEquals(0,plan().getJSONArray("providers").length())
        payload.put("contextFallback",true)
        assertTrue(plan().getJSONArray("providers").length()>1)
    }
    @Test fun adaptiveInputGrantsComposeWithoutGrantingUnrelatedContext(){
        val p=JSONObject().put("question","rujuk sesi lama: Kotlin")
            .put("equalProviderPool",true).put("contextFallback",false)
            .put("episodicContext","prior Kotlin design").put("skillContext","selected guide")
            .put("documentText","selected document").put("documentFallbackConsent",true)
            .put("media",JSONArray().put(JSONObject().put("mimeType","image/png").put("data","AAAA")))
            .put("imageFallbackConsent",true)
        fun count()=NativeRequestPolicy.prepare(p).getJSONObject("nativePlan").getJSONArray("providers").length()
        assertEquals(NativeRequestPolicy.memoryProposalProviders.size,count())
        p.put("documentFallbackConsent",false);assertEquals(0,count())
        p.put("documentFallbackConsent",true).put("imageFallbackConsent",false);assertEquals(0,count())
        p.put("imageFallbackConsent",true).put("memoryNotes","unapproved memory");assertEquals(0,count())
        p.put("contextFallback",true);assertEquals(NativeRequestPolicy.memoryProposalProviders.size,count())
        p.put("question","Analyze selected data");assertEquals(NativeRequestPolicy.memoryProposalProviders.size,count())
    }
    @Test fun taskSynthesisUsesModernPoolInsteadOfLegacyVendorPin(){
        val p=JSONObject().put("question","Synthesize results about public health")
            .put("nativeSynthesis",true).put("adaptiveTaskInference",true).put("equalProviderPool",true)
        val plan=NativeRequestPolicy.prepare(p).getJSONObject("nativePlan")
        assertTrue(plan.getBoolean("equalProviderPool"))
        assertTrue(plan.getJSONArray("providers").length()>1)
        assertFalse(plan.getBoolean("search"))
    }
    @Test fun ownerCrossReviewUsesOnlyAuthorizedOrdinaryTextScope(){
        val input=JSONObject().put("question","Audit reka bentuk Kotlin").put("thoughtMode","gelap")
            .put("equalProviderPool",true).put("contextFallback",true).put("memoryNotes","owner note")
        fun plan()=NativeRequestPolicy.prepare(input).getJSONObject("nativePlan")
        // The client never requests a second provider round trip for cross-review.
        assertFalse(plan().getBoolean("verify"))
        input.put("contextFallback",false).put("memoryNotes","")
        assertFalse(plan().getBoolean("verify"))
        input.put("contextFallback",true).put("skillContext","selected guide")
        assertFalse(plan().getBoolean("verify"))
    }
    @Test fun selectedSkillDoesNotDisableExplicitPublicResearch(){
        val p=JSONObject().put("question","Cari sumber awam: sejarah Kotlin")
            .put("equalProviderPool",true).put("contextFallback",true).put("skillContext","selected guide")
        fun plan()=NativeRequestPolicy.prepare(p).getJSONObject("nativePlan")
        assertTrue(plan().getBoolean("search"))
        assertEquals("sejarah Kotlin",plan().getString("publicQuery"))
        p.put("question","Cari sumber awam: token = fixture")
        assertFalse(plan().getBoolean("search"))
    }
    @Test fun explicitPublicQueryComposesWithAuthorizedDocumentMediaAndSkill(){
        val p=JSONObject().put("question","Cari sumber awam: sejarah Kotlin")
            .put("equalProviderPool",true).put("contextFallback",true).put("skillContext","selected guide")
            .put("documentText","private attachment text").put("documentFallbackConsent",true)
            .put("media",org.json.JSONArray().put(JSONObject().put("mimeType","image/png").put("data","AAAA")))
            .put("imageFallbackConsent",true)
        fun plan()=NativeRequestPolicy.prepare(p).getJSONObject("nativePlan")
        assertEquals("sejarah Kotlin",plan().getString("publicQuery"))
        assertTrue(plan().getBoolean("search"))
        assertTrue(plan().getJSONArray("providers").length()>1)
        p.put("documentFallbackConsent",false)
        assertEquals(0,plan().getJSONArray("providers").length())
        p.put("documentFallbackConsent",true).put("question","Cari sumber awam: token = fixture")
        assertTrue(plan().isNull("publicQuery"))
        assertFalse(plan().getBoolean("search"))
        p.put("question","Cari sumber awam: sejarah Kotlin").put("nativeSynthesis",true)
        assertTrue(plan().isNull("publicQuery"))
    }
    @Test fun ownerModelAdmissionDoesNotUsePublicDomainVocabularyAsAVeto(){
        val p=JSONObject().put("question","Aku minat kesihatan mental").put("equalProviderPool",true)
            .put("contextFallback",true).put("memoryNotes","owner note")
        fun plan()=NativeRequestPolicy.prepare(p).getJSONObject("nativePlan")
        assertTrue(plan().getJSONArray("providers").length()>1)
        assertFalse(plan().getBoolean("search"))
        p.put("contextFallback",false).put("memoryNotes","")
        assertTrue(plan().getJSONArray("providers").length()>1)
        p.put("question","token LLM = abcdef")
        assertEquals(0,plan().getJSONArray("providers").length())
        val synthesis=JSONObject().put("question","Extract fact: Aku minat kesihatan mental")
            .put("nativeSynthesis",true).put("memoryProposalProvider","groq")
        assertEquals("groq",NativeRequestPolicy.prepare(synthesis).getJSONObject("nativePlan").getJSONArray("providers").getString(0))
    }
    @Test fun scopedAdaptiveTextAndMaintenanceKeepAllEligibleProviders(){
        val base=JSONObject().put("question","Terangkan Kotlin").put("equalProviderPool",true)
            .put("contextFallback",true).put("memoryNotes","owner note")
        fun plan(p:JSONObject)=NativeRequestPolicy.prepare(p).getJSONObject("nativePlan")
        assertTrue(plan(JSONObject(base.toString()).put("skillContext","selected guide")).getJSONArray("providers").length()>1)
        assertTrue(plan(JSONObject(base.toString()).put("question","rujuk sesi lama: Kotlin").put("episodicContext","previous Kotlin design")).getJSONArray("providers").length()>1)
        assertEquals(0,plan(JSONObject(base.toString()).put("skillContext","selected guide").put("contextFallback",false)).getJSONArray("providers").length())
        assertTrue(plan(JSONObject(base.toString()).put("skillContext","selected guide").put("contextFallback",false).put("memoryNotes","")).getJSONArray("providers").length()>1)
        val media=JSONArray().put(JSONObject().put("mimeType","application/pdf").put("data","AAAA"))
        val mediaPlan=plan(JSONObject(base.toString()).put("media",media).put("imageFallbackConsent",true))
        assertEquals(NativeRequestPolicy.memoryProposalProviders.sorted(),(0 until mediaPlan.getJSONArray("providers").length()).map{mediaPlan.getJSONArray("providers").getString(it)})
        val summary=plan(JSONObject().put("summarize",true).put("maintenancePool",true))
        assertTrue(summary.getBoolean("maintenancePool"))
        assertTrue(summary.getJSONArray("providers").length()>1)
    }
    @Test fun ordinarySemanticReferencesDoNotPinConsentedAdaptiveContextToGemini(){
        val notes="[Pengetahuan pengguna] Projek utama => Nebula"
        for(q in listOf("Apakah projek peribadi aku?","Aku belajar tentang token LLM","Aku bekerja di bank","Aku minat bidang kesihatan awam","Aku menulis tentang API authorization","Projek aku GitHub issue 123456")){
            val payload=JSONObject().put("question",q).put("memoryNotes",notes).put("contextFallback",true)
            val plan=NativeRequestPolicy.prepare(payload).getJSONObject("nativePlan")
            assertTrue(q,plan.getBoolean("contextFallback"))
            assertTrue(q,plan.getJSONArray("providers").length()>1)
            assertEquals(q,1,NativeRequestPolicy.prepare(payload.put("contextFallback",false)).getJSONObject("nativePlan").getJSONArray("providers").length())
            assertEquals(q,1,NativeRequestPolicy.prepare(payload.put("contextFallback",true).put("question",q+" password secret")).getJSONObject("nativePlan").getJSONArray("providers").length())
        }
    }
    @Test fun sensitiveAliasesBlockContextFallbackAndSearch(){
        val history=org.json.JSONArray().put(JSONObject().put("role","user").put("content","Kotlin"))
        for(question in listOf("semak gaji aku","ubat aku","seed phrase","recovery code","kata sandi","nombor akaun")){
            val payload=JSONObject().put("question",question).put("history",history).put("contextFallback",true)
            val plan=NativeRequestPolicy.prepare(payload).getJSONObject("nativePlan")
            assertTrue(question,plan.getBoolean("private"))
            assertFalse(question,plan.getBoolean("search"))
            assertEquals(question,1,plan.getJSONArray("providers").length())
        }
    }
    @Test fun productionTransportDoesNotForwardPostAcrossRedirect()=runBlocking {
        MockWebServer().use{source->MockWebServer().use{other->
            source.start();other.start()
            source.enqueue(MockResponse().setResponseCode(307).setHeader("Location",other.url("/unexpected")))
            other.enqueue(MockResponse().setBody("{}"))
            val origin=source.url("/").toString().removeSuffix("/")
            val failure=runCatching{ChatApi(origin).post(BackendRoutes.CHAT,JSONObject().put("question","test"))}.exceptionOrNull()
            assertTrue(failure is ApiFailure)
            assertEquals(307,(failure as ApiFailure).status)
            assertEquals(1,source.requestCount)
            assertEquals(0,other.requestCount)
        }}
    }
    @Test fun privateNotesOnlySelectGemini(){
        val p=NativeRequestPolicy.prepare(JSONObject().put("question","cari sumber").put("memoryNotes","nota pemilik"))
        val plan=p.getJSONObject("nativePlan")
        assertTrue(plan.getBoolean("private"))
        assertFalse(plan.getBoolean("search"))
        assertEquals(1,plan.getJSONArray("providers").length())
    }
    @Test fun adaptiveEffortAndContextualUrl(){
        val history=org.json.JSONArray().put(JSONObject().put("role","user").put("content","https://example.org/"))
        for(question in listOf("hai","terangkan ringkas","masuk web tu","crawl pun tak boleh ke")){
            val plan=NativeRequestPolicy.prepare(JSONObject().put("question",question).put("history",history).put("contextFallback",true)).getJSONObject("nativePlan")
            // Wording never changes effort or URL reading; the provider decides through the intent route.
            assertEquals("medium",plan.getString("effort"))
            assertFalse(plan.getBoolean("url"))
        }
    }
    @Test fun publicSearchAliasesKeepContextConsentAndAdaptiveEffort(){
        val history=org.json.JSONArray().put(JSONObject().put("role","user").put("content","Kotlin"))
        for(question in listOf("cari sumber awam: Kotlin","cari sumber awam: Gradle")){
            val input=JSONObject().put("question",question).put("history",history).put("contextFallback",true)
            val plan=NativeRequestPolicy.prepare(input).getJSONObject("nativePlan")
            assertEquals("research",plan.getString("task"))
            assertTrue(plan.getBoolean("search"))
            assertEquals("medium",plan.getString("effort"))
            // The explicit query is an independent public grant: it carries no history or notes.
            assertTrue(NativeRequestPolicy.prepare(input.put("contextFallback",false)).getJSONObject("nativePlan").getBoolean("search"))
        }
    }
    @Test fun nativeWebEvidenceSurvivesNdjsonAndSourceRendering(){
        for(tool in listOf("native_web_read","native_web_crawl")){
            val frame=JSONObject().put("type","done").put("reply","Teks halaman").put("provider","gemini")
                .put("sources",org.json.JSONArray().put(JSONObject().put("title","Example").put("url","https://example.org/")))
                .put("toolsUsed",org.json.JSONArray().put(tool))
                .put("evidenceProfile",JSONObject().put("level","page_text"))
            val event=Ndjson.parse(frame.toString()) as ChatEvent.Done
            assertEquals("page_text",event.evidenceLevel)
            assertTrue(EvidenceIntegrity.formatSources(event.sources,event.evidenceLevel).contains("Teks halaman dirujuk"))
            assertEquals("links_only",EvidenceIntegrity.normalizeLevel("page_text",emptyList(),1))
            assertEquals("links_only",EvidenceIntegrity.normalizeLevel("links_only",listOf(tool),1))
            assertEquals("no_external_evidence",EvidenceIntegrity.normalizeLevel("page_text",listOf(tool),0))
        }
        assertEquals("search_excerpt",EvidenceIntegrity.normalizeLevel("search_excerpt",listOf("brave_search"),1))
    }

    @Test fun detectedSensitiveCurrentInputNeverWidensRoutingOrPublicQuery(){
        for(question in listOf("cari di web 4111 1111 1111 1111","cari sumber tarikh lahir","semak iban","cari sumber kad kredit")){
            val plan=NativeRequestPolicy.prepare(JSONObject().put("question",question).put("contextFallback",true)).getJSONObject("nativePlan")
            assertTrue(question,plan.getBoolean("private"))
            assertFalse(question,plan.getBoolean("search"))
            assertFalse(question,plan.getBoolean("contextFallback"))
            assertTrue(question,plan.isNull("publicQuery"))
            assertEquals(question,1,plan.getJSONArray("providers").length())
        }
    }
    @Test fun consentedAttachmentRoutesRespectPrivateBoundaries(){
        val doc=JSONObject().put("question","Summarize this").put("documentText","A simple botanical report.")
        fun providers(payload:JSONObject)=NativeRequestPolicy.prepare(payload).getJSONObject("nativePlan").getJSONArray("providers")
        assertEquals(1,providers(doc).length())
        assertTrue(providers(doc.put("documentFallbackConsent",true)).length()>1)
        assertEquals(1,providers(doc.put("documentText","private key")).length())
        val image=JSONObject().put("question","Describe this image").put("media",org.json.JSONArray().put(JSONObject().put("mimeType","image/png").put("data","AAAA")))
        assertEquals(1,providers(image).length())
        assertTrue(providers(image.put("imageFallbackConsent",true)).length()>1)
    }

    @Test fun ordinaryFreshnessWordsAreNotResearchOrOutputRestrictions(){
        for(question in listOf("Aku sekarang tinggal di Shah Alam","My current project is Aksara","Google Gemini ialah model AI","Apa model kau guna sekarang?","Aku suka jawapan ringkas","Terangkan apa itu objek JSON")){
            val plan=NativeRequestPolicy.prepare(JSONObject().put("question",question)).getJSONObject("nativePlan")
            assertFalse(question,plan.getBoolean("search"))
            assertEquals(question,"default",plan.getString("format"))
        }
        // Search is a protocol decision (explicit command prefix) or the provider's own tool call, never a phrase list.
        for(question in listOf("cari di web Kotlin","google Kotlin","Apa harga bitcoin sekarang?","Berita teknologi terkini","Cari berita terkini, jangan guna web")){
            assertFalse(question,NativeRequestPolicy.prepare(JSONObject().put("question",question)).getJSONObject("nativePlan").getBoolean("search"))
        }
        assertTrue(NativeRequestPolicy.prepare(JSONObject().put("question","cari sumber awam: harga bitcoin")).getJSONObject("nativePlan").getBoolean("search"))
        assertEquals("default",NativeRequestPolicy.prepare(JSONObject().put("question","Terangkan ringkas")).getJSONObject("nativePlan").getString("format"))
    }

    @Test fun incidentalSentenceCountsAndMentionedUrlsDoNotForceRoutes(){
        for(q in listOf("Aku ada tiga ayat dalam puisi ini","My document has two sentences","Bina contoh kod dengan URL https://example.org/")){
            val p=NativeRequestPolicy.prepare(JSONObject().put("question",q)).getJSONObject("nativePlan")
            assertEquals(q,"default",p.getString("format"))
            assertFalse(q,p.getBoolean("url"))
        }
        assertEquals("default",NativeRequestPolicy.prepare(JSONObject().put("question","Jawab 3 ayat")).getJSONObject("nativePlan").getString("format"))
        assertTrue(NativeRequestPolicy.prepare(JSONObject().put("question","https://example.org/")).getJSONObject("nativePlan").getBoolean("url"))
    }

    @Test fun adaptiveInlineMediaAdvertisesCompatibleCandidatesWithoutPortableReceipts(){
        for(mime in listOf("audio/mpeg","audio/wav","video/mp4","application/pdf")){
            val p=JSONObject().put("question","Analyze attachment").put("equalProviderPool",true)
                .put("media",JSONArray().put(JSONObject().put("mimeType",mime).put("data","AAAA")))
            fun candidates()=NativeRequestPolicy.prepare(p).getJSONObject("nativePlan").getJSONArray("providers").let{r->(0 until r.length()).map{r.getString(it)}}
            assertTrue(candidates().isEmpty())
            p.put("imageFallbackConsent",true)
            assertEquals(NativeRequestPolicy.memoryProposalProviders.sorted(),candidates())
            p.put("fileUploads",JSONArray().put("provider-owned-receipt"))
            assertEquals(NativeRequestPolicy.memoryProposalProviders.sorted(),candidates())
        }
    }
    @Test fun ordinaryChatDelegatesOutputBudgetButInternalWorkRemainsBounded(){
        for(question in listOf("Apa khabar","Jawab dalam tiga ayat","Tulis dokumen panjang dengan terperinci","Audit Kotlin")){
            val plan=NativeRequestPolicy.prepare(JSONObject().put("question",question)).getJSONObject("nativePlan")
            assertEquals("provider",plan.getString("outputBudgetMode"))
            assertTrue(plan.isNull("outputBudget"))
        }
        val internal=NativeRequestPolicy.prepare(JSONObject().put("question","Extract user facts").put("nativeSynthesis",true)).getJSONObject("nativePlan")
        assertEquals("bounded",internal.getString("outputBudgetMode"))
        assertTrue(internal.getInt("outputBudget")>0)
    }


    @Test fun modernSelectedSkillRetainsNeutralSemanticResearchPlan(){
        val payload=JSONObject().put("question","Cuba semak semula topik itu")
            .put("equalProviderPool",true).put("contextFallback",true)
            .put("nativeIntentRouting",true).put("skillContext","selected guide")
            .put("priorResearchStatus","not-configured-or-ineligible")
        val prepared=NativeRequestPolicy.prepare(payload)
        val plan=prepared.getJSONObject("nativePlan")
        assertEquals("general",plan.getString("task"))
        assertFalse(plan.getBoolean("search"))
        assertTrue(plan.getBoolean("contextFallback"))
        assertEquals("selected guide",prepared.getString("skillContext"))
        assertEquals(NativeRequestPolicy.memoryProposalProviders.size,plan.getJSONArray("providers").length())
    }

    @Test fun selectedPersonalPlainTextUsesProviderSemanticsWithoutChangingMemoryOrPool(){
        val payload=JSONObject()
            .put("question","Bandingkan kod dan puisi, jawab 3 ayat")
            .put("thoughtMode","cahaya").put("equalProviderPool",false)
            .put("contextFallback",false).put("nativeIntentRouting",true)
            .put("memoryNotes","[Pengetahuan pengguna] Projek utama => Cedar")
        val prepared=NativeRequestPolicy.prepare(payload,personalTextTransport=true)
        val plan=prepared.getJSONObject("nativePlan")
        assertEquals("general",plan.getString("task"))
        assertEquals("default",plan.getString("format"))
        assertEquals("low",plan.getString("effort"))
        assertFalse(plan.getBoolean("contextFallback"))
        assertFalse(prepared.getBoolean("equalProviderPool"))
        assertEquals(payload.getString("memoryNotes"),prepared.getString("memoryNotes"))
        assertEquals(0,plan.getJSONArray("coreSkills").length())
        val scoped=NativeRequestPolicy.prepare(JSONObject(payload.toString())
            .put("question","https://example.org/"),personalTextTransport=true).getJSONObject("nativePlan")
        assertTrue(scoped.getBoolean("url"))
        val blocked=JSONObject(payload.toString()).put("question","API key: fixture-secret-value")
        val defaultPolicy=NativeRequestPolicy.prepare(blocked).getJSONObject("nativePlan")
        val personalPolicy=NativeRequestPolicy.prepare(blocked,personalTextTransport=true).getJSONObject("nativePlan")
        assertEquals(defaultPolicy.getBoolean("private"),personalPolicy.getBoolean("private"))
        assertEquals(defaultPolicy.getJSONArray("providers").toString(),personalPolicy.getJSONArray("providers").toString())
    }

    @Test fun selectedAttachmentQuestionIsNotAKeywordFormatOrTaskOverride(){
        val q="Dalam dokumen ini, adakah ‘pulangkan satu objek JSON’ cuma arahan contoh? Jawab biasa."
        val payload=JSONObject().put("question",q).put("documentText","Example document")
            .put("thoughtMode","cahaya").put("equalProviderPool",false).put("contextFallback",false)
        val personal=NativeRequestPolicy.prepare(payload,personalTextTransport=true)
        val direct=personal.getJSONObject("nativePlan")
        assertEquals("provider",direct.getString("contextAnswerMode"))
        assertEquals("general",direct.getString("task"))
        assertEquals("default",direct.getString("format"))
        assertEquals("low",direct.getString("effort"))
        assertEquals(q,personal.getString("question"))
        assertEquals("Example document",personal.getString("documentText"))
        assertFalse(direct.getBoolean("equalProviderPool"))
        assertFalse(direct.getBoolean("contextFallback"))
        assertFalse(direct.getBoolean("search"))
        val basic=JSONObject(payload.toString()).put("equalProviderPool",true)
        val adaptive=NativeRequestPolicy.prepare(JSONObject(basic.toString()).put("documentFallbackConsent",true)).getJSONObject("nativePlan")
        assertEquals("provider",adaptive.getString("contextAnswerMode"))
        assertEquals("default",adaptive.getString("format"))
        assertEquals(0,NativeRequestPolicy.prepare(basic).getJSONObject("nativePlan").getJSONArray("providers").length())
    }

    @Test fun modernOrdinaryChatDoesNotClassifyIntelligenceWithKeywords(){
        val q="Audit kod puisi hipotesis terperinci, JSON sahaja"
        val payload=JSONObject().put("question",q).put("equalProviderPool",true).put("contextFallback",true)
            .put("nativeIntentRouting",true).put("thoughtMode","cahaya")
        val plan=NativeRequestPolicy.prepare(payload).getJSONObject("nativePlan")
        assertEquals("general",plan.optString("task"))
        assertEquals("default",plan.optString("format"))
        assertEquals("low",plan.optString("effort"))
        assertEquals(0,plan.getJSONArray("coreSkills").length())
        assertEquals(false,plan.optBoolean("hypothesis"))
    }
}
