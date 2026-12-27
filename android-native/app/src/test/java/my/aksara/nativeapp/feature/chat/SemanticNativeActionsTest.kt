package my.aksara.nativeapp.feature.chat

import my.aksara.nativeapp.core.network.NativeActionDirective
import my.aksara.nativeapp.core.network.NativeActionSchema
import org.junit.Assert.*
import org.junit.Test
import my.aksara.nativeapp.core.network.ChatEvent
import org.json.JSONObject

class SemanticNativeActionsTest {
    @Test fun modelCanRouteWithoutExactKeyword() {
        val decision=NativeActionDirective("studio.generate","A graceful woman wearing an elegant gown","groq","model")
        val plan=SemanticNativeActions.plan(decision,"Aku nak kau gambarkan seorang wanita bergaun ayu")
        assertEquals(NativeToolRouter.Tool.STUDIO_GENERATE,plan?.requests?.single()?.tool)
        assertEquals(decision.prompt,plan?.requests?.single()?.argument)
    }
    @Test fun proposalsAreValidatedStructurallyNotByWording() {
        val image=NativeActionDirective("studio.generate","flower","gemini","model")
        assertNull(SemanticNativeActions.plan(image.copy(action="shell.exec"),"jalankan skrip"))
        assertNull(SemanticNativeActions.plan(image.copy(prompt=""),"jana image"))
        assertNull(SemanticNativeActions.plan(image.copy(prompt="x".repeat(851)),"jana image"))
        assertNull(SemanticNativeActions.plan(image.copy(prompt="a\u0007b"),"jana image"))
        assertNull(SemanticNativeActions.plan(image,""))
    }
    @Test fun researchPreservesOriginalTopicBeforePrivacyChecks() {
        val topic="GitHub API / Kotlin: CaseSensitivePath?"
        assertEquals(topic,NativeToolRouter.explicit("/native deep_research "+topic)?.argument)
        assertEquals(topic,SemanticNativeActions.plan(NativeActionDirective("deep_research",topic,"groq","m"),"kaji ini")?.requests?.single()?.argument)
        assertNull(NativeToolRouter.explicit("Deep Research tentang "+topic))
    }
    @Test fun noLanguageTriggerForImagesOnlyTheTypedShortcut() {
        assertEquals(NativeToolRouter.Tool.STUDIO_GENERATE,NativeToolRouter.explicit("/native studio.generate kucing di bulan")?.tool)
        assertEquals("kucing di bulan",NativeToolRouter.explicit("/native studio.generate kucing di bulan")?.argument)
        assertNull(NativeToolRouter.explicit("jana imej: kucing di bulan"))
        assertNull(NativeToolRouter.explicit("lukis kucing di bulan"))
        assertNull(NativeToolRouter.explicit("aku nak gambar kucing"))
    }
    @Test fun gatewayHandoffRunsOnlyTypedActions(){
        val monitor=NativeActionDirective("system.monitor","","gemini","model")
        assertEquals(NativeToolRouter.Tool.MONITOR,SemanticNativeActions.authorizedHandoff(monitor,"Boleh kau semak RAM yang tersedia")?.requests?.single()?.tool)
        assertNull(SemanticNativeActions.authorizedHandoff(monitor.copy(action="unknown.action"),"semak RAM"))
        val research=monitor.copy(action="deep_research",prompt="Model-generated query")
        // The validated proposal is the single source of truth; no local grammar overrides it.
        assertEquals("Model-generated query",SemanticNativeActions.authorizedHandoff(research,"Deep Research tentang Kotlin API")?.requests?.single()?.argument)
    }
    @Test fun typedReadOnlyAndResearchPlans() {
        for((action,tool) in mapOf("system.monitor" to NativeToolRouter.Tool.MONITOR,"linux.inventory" to NativeToolRouter.Tool.LINUX,"explorer.list" to NativeToolRouter.Tool.EXPLORER,"studio.history" to NativeToolRouter.Tool.STUDIO,"provider.health" to NativeToolRouter.Tool.PROVIDER_HEALTH)){
            val plan=SemanticNativeActions.plan(NativeActionDirective(action,"","groq","model"),"semak keadaan")
            assertEquals(tool,plan?.requests?.single()?.tool)
        }
        val research=SemanticNativeActions.plan(NativeActionDirective("deep_research","entropi","gemini","model"),"buat kajian tentang entropi")
        assertEquals("entropi",research?.requests?.single()?.argument)
    }
    @Test fun everyOrdinaryTurnOffersTheSameTypedSetAndSlashCommandsOfferNone() {
        val typed=setOf("studio.generate","studio.history","system.monitor","linux.inventory","explorer.list","provider.health","deep_research")
        for(question in listOf("Tulis esei tentang falsafah","semak status peranti","lukis kucing","Write a short fictional discussion about memory and Linux."))
            assertTrue(question,SemanticNativeActions.allowedHandoffActions(question).toSet().containsAll(typed))
        assertEquals(emptyList<String>(),SemanticNativeActions.allowedHandoffActions(""))
    }
    private fun adaptivePayload()=JSONObject().put("equalProviderPool",true).put("contextFallback",true)
        .put("nativeIntentRouting",true).put("question","semak dan ringkaskan").put("inlineMemoryNonce","hidden")
        .put("actionConnectors","local").put("coarseLocation","local")
    private fun read(action:String)=NativeActionDirective(action,"","groq","model")
    private fun receipt(action:String)=ChatEvent.Done("data for "+action,"aksara_local",emptyList(),
        researchStatus="native_observation",toolsUsed=listOf(action))

    private fun call(id:String,d:NativeActionDirective?)=my.aksara.nativeapp.core.network.NativeActionTurn.Call(id,
        d?.let{my.aksara.nativeapp.core.network.NativeActionSchema.functionName(it.action)}?:"unknown",d)

    @Test fun adaptiveReadbackSendsEveryParallelResultWithIdsAndKeepsScopeForComparisons() {
        val run=ActionTurnRun()
        val payload=adaptivePayload()
        val offered=setOf("system.monitor","today.crypto","memory.manage")
        // Parallel calls of the same action with different arguments are distinct work.
        val btc=NativeActionDirective("today.crypto","BTC","groq","model")
        val eth=NativeActionDirective("today.crypto","ETH","groq","model")
        val step=listOf(run.record(call("c1",btc),receipt("today.crypto"),false),run.record(call("c2",eth),receipt("today.crypto"),false))
        assertTrue(run.needsProvider(step,gateway=true))
        val request=run.adaptiveRows(step,payload,offered)!!
        assertFalse(request.has("coarseLocation")||request.has("actionConnectors")||request.has("inlineMemoryNonce"))
        assertTrue(payload.has("inlineMemoryNonce")&&!payload.has("nativeResults"))
        val rows=request.getJSONArray("nativeResults")
        assertEquals(listOf("c1","c2"),(0 until rows.length()).map{rows.getJSONObject(it).getString("id")})
        assertEquals("BTC",rows.getJSONObject(0).getString("prompt"))
        // Executed read types stay available: a comparison may read the same source again with new arguments.
        val scope=request.getJSONArray("allowedNativeHandoffActions")
        assertEquals(setOf("system.monitor","today.crypto"),(0 until scope.length()).map{scope.getString(it)}.toSet())
        val next=run.adaptiveRows(listOf(run.record(call("c3",read("system.monitor")),receipt("system.monitor"),false)),payload,offered)!!
        assertEquals(3,next.getJSONArray("nativeResults").length())
    }

    @Test fun interruptedContinuationKeepsPartialTextAndExecutedResultsWithoutFalseCompletion() {
        val run=ActionTurnRun()
        run.record(call("g1",read("today.github")),receipt("today.github"),false)
        val handoff=ChatEvent.Done("","aksara_local",emptyList(),researchStatus="native_action_pending")
        val done=run.interrupted("Aku semak repo GitHub kau.","Repo ini ada",handoff)
        assertTrue(done.partial)
        assertNull(done.actionTurn)
        assertNull(done.nativeAction)
        assertTrue(done.reply.startsWith("Aku semak repo GitHub kau.\n\nRepo ini ada"))
        assertTrue(done.reply.contains(ActionTurnRun.INTERRUPTED_RESULTS))
        assertTrue(done.reply.endsWith("data for today.github"))
        assertEquals(listOf("today.github"),done.toolsUsed)
        assertNotEquals("native_action_pending",done.researchStatus)
        // Nothing executed: the partial text stays, marked incomplete, with no invented result block.
        val empty=ActionTurnRun().interrupted("","Separa",handoff)
        assertEquals("Separa",empty.reply)
        assertTrue(empty.partial)
    }

    @Test fun aStepOfOnlyRepeatedCallsNeedsNoFurtherProviderRoundTrip() {
        val run=ActionTurnRun()
        val btc=NativeActionDirective("today.crypto","BTC","groq","model")
        val first=run.record(call("c1",btc),receipt("today.crypto"),false)
        assertFalse(ActionTurnRun.onlyRepeats(listOf(first)))
        val again=run.record(call("c2",btc),run.prior(btc)!!.result,true)
        assertTrue(ActionTurnRun.onlyRepeats(listOf(again)))
        // A repeat beside new work still returns the new result.
        val eth=run.record(call("c3",btc.copy(prompt="ETH")),receipt("today.crypto"),false)
        assertFalse(ActionTurnRun.onlyRepeats(listOf(again,eth)))
        assertFalse(ActionTurnRun.onlyRepeats(emptyList()))
    }

    @Test fun onlyALinkTheOwnerWroteIsOpened() {
        val link="https://github.com/AksaraAgenticAI/MigrationAksaraCode"
        for(text in listOf("ni link repo , $link","($link/).","github.com/AksaraAgenticAI/MigrationAksaraCode tengok jap","lama http://github.com/AksaraAgenticAI/MigrationAksaraCode"))
            assertTrue(text,PublicSearchAction.written(link,listOf("hai",text)))
        for(text in listOf("ni repo aku","https://github.com/AksaraAgenticAI","$link/issues",""))assertFalse(text,PublicSearchAction.written(link,listOf(text)))
        // An address a page suggests, or one that carries something out, was never written by the owner.
        assertFalse(PublicSearchAction.written("https://evil.example/kucing-comel",listOf(link)));assertFalse(PublicSearchAction.written("$link?q=kucing",listOf(link)))
        assertTrue(NativeActionSchema.validPrompt("web.read",link))
        for(bad in listOf("","github.com/a","http://a.example/b","$link dan lagi","$link\nhttps://b.example"))assertFalse(bad,NativeActionSchema.validPrompt("web.read",bad))
    }
    @Test fun aPublicModelHearsWhenNothingItAskedForRan() {
        val run=ActionTurnRun();val none=run.record(call("x",null),null,false)
        assertTrue(ActionTurnRun.tellsPublicly(listOf(none),true));assertFalse(ActionTurnRun.tellsPublicly(emptyList(),false))
        // Beside something private that did run, the receipt is the answer, as before.
        assertFalse(ActionTurnRun.tellsPublicly(listOf(none,run.record(call("t",read("task.run")),receipt("task.run"),false)),false))
        assertTrue(ActionTurnRun.tellsPublicly(listOf(run.record(call("p",read("web.read")),receipt("web.read"),false)),true))
    }

    @Test fun duplicateCallsAreNeverExecutedTwiceButDifferentArgumentsAre() {
        val run=ActionTurnRun()
        val btc=NativeActionDirective("today.crypto","BTC","groq","model")
        run.record(call("c1",btc),receipt("today.crypto"),false)
        assertNotNull(run.prior(btc.copy(provider="other")))
        assertNull(run.prior(btc.copy(prompt="ETH")))
        assertNull(run.prior(NativeActionDirective("studio.generate","cat","groq","model",JSONObject().put("aspect","16:9"))))
        val image=NativeActionDirective("studio.generate","cat","groq","model",JSONObject().put("aspect","1:1"))
        run.record(call("i1",image),receipt("studio.generate"),false)
        assertNull(run.prior(image.copy(args=JSONObject().put("aspect","16:9"))))
        val again=run.record(call("c9",btc),run.prior(btc)!!.result,true)
        assertTrue(again.repeated)
        assertEquals(2,run.results.size)
    }

    @Test fun readbackRowsWithholdPrivateResultsAndReportRejectedCalls() {
        val run=ActionTurnRun()
        for(name in listOf("memory.manage","connector.use","task.run","explorer.list","studio.history")){
            val row=AdaptiveReadback.row(run.record(call(name,read(name)),receipt(name),false))!!
            assertTrue(row.getBoolean("withheld"));assertFalse(row.has("content"))
        }
        val image=AdaptiveReadback.row(run.record(call("img",NativeActionDirective("studio.generate","a red bicycle","groq","m")),receipt("studio.generate"),false))!!
        assertEquals("a red bicycle",image.getString("prompt"));assertTrue(image.getBoolean("withheld"))
        val rejected=AdaptiveReadback.row(run.record(call("bad",null),null,false))!!
        assertEquals(setOf("id","error"),rejected.keys().asSequence().toSet())
        val failed=AdaptiveReadback.row(run.record(call("f",read("system.monitor")),receipt("system.monitor").copy(researchStatus="native_unavailable"),false))!!
        assertTrue(failed.getBoolean("error"));assertEquals("data for system.monitor",failed.getString("content"))
        // A receipt that cannot be shared safely ends the readback; the receipts stand as the answer.
        for(unsafe in listOf(receipt("today.github").copy(partial=true),receipt("today.github").copy(reply=""),receipt("today.github").copy(provider="groq")))
            assertNull(AdaptiveReadback.row(ActionTurnRun().record(call("u",read("today.github")),unsafe,false)))
    }

    @Test fun publicEndpointsHearPublicReadingsAndOnlyTheOutcomeOfPrivateActions() {
        val run=ActionTurnRun()
        val public=run.record(call("p",read("today.crypto")),receipt("today.crypto"),false)
        assertTrue(AdaptiveReadback.informs(public))
        assertEquals("data for today.crypto",AdaptiveReadback.observation(public).content)
        for(name in listOf("memory.manage","connector.use","task.run","explorer.list")){
            val private=run.record(call(name,read(name)),receipt(name),false)
            assertFalse(name,AdaptiveReadback.informs(private))
            AdaptiveReadback.observation(private).let{
                assertFalse(it.content,it.content.contains("data for"));assertEquals(name,it.id);assertFalse(it.error)}
        }
        val secret=run.record(call("s",read("linux.probe")),receipt("linux.probe").copy(reply="password: Sintetik#12345"),false)
        assertFalse(AdaptiveReadback.observation(secret).content.contains("Sintetik"))
        assertTrue(AdaptiveReadback.observation(run.record(call("r",null),null,false)).error)
        // A provider limited to standalone questions: readings of this device are private context to it.
        for(name in AdaptiveReadback.reads-setOf("today.crypto","live.weather","live.prayer")){
            val reading=run.record(call("d-$name",read(name)),receipt(name),false)
            assertTrue(name,AdaptiveReadback.informs(reading));assertFalse(name,AdaptiveReadback.informs(reading,standalone=true))
            assertFalse(name,AdaptiveReadback.observation(reading,standalone=true).content.contains("data for"))
        }
        assertTrue(AdaptiveReadback.informs(public,standalone=true))
    }

    @Test fun readbackIsBoundedByTheGatewayEnvelopeNotByActionType() {
        val run=ActionTurnRun()
        val first=(0 until AdaptiveReadback.MAX_RESULTS).map{run.record(call("c$it",NativeActionDirective("today.crypto","T$it","groq","m")),receipt("today.crypto"),false)}
        assertNotNull(run.adaptiveRows(first,adaptivePayload(),setOf("today.crypto")))
        assertNull(run.adaptiveRows(listOf(run.record(call("over",read("system.monitor")),receipt("system.monitor"),false)),adaptivePayload(),setOf("system.monitor")))
        assertNull(ActionTurnRun().adaptiveRows(first.take(1),adaptivePayload().put("nativeIntentResolved",true),setOf("today.crypto")))
    }

    @Test fun generativeOnlyStepsDoNotRoundTripAndPersonalProvidersHearRejections() {
        val run=ActionTurnRun()
        val image=listOf(run.record(call("i",NativeActionDirective("studio.generate","cat","groq","m")),receipt("studio.generate"),false))
        assertFalse(run.needsProvider(image,gateway=true))
        assertFalse(run.needsProvider(image,gateway=false))
        val rejected=listOf(run.record(call("r",null),null,false))
        assertFalse(run.needsProvider(rejected,gateway=true))
        assertTrue(run.needsProvider(rejected,gateway=false))
    }

    @Test fun providerContinuationKeepsGeneratedImageSourcesAndExecutionMetadata() {
        val run=ActionTurnRun()
        val studio=ChatEvent.Done("Imej siap.","aksara_local",emptyList(),researchStatus="native_observation",
            toolsUsed=listOf("studio.generate"),studioImageId="img-42",nativeAudit=mapOf("Studio" to "klein"))
        val crypto=ChatEvent.Done("BTC 1","aksara_local",listOf("CoinGecko" to "https://www.coingecko.com"),
            researchStatus="native_observation",toolsUsed=listOf("today.crypto"),evidenceLevel="verified_live")
        run.record(call("i",NativeActionDirective("studio.generate","cat","groq","m")),studio,false)
        run.record(call("c",read("today.crypto")),crypto,false)
        val answer=run.carry(ChatEvent.Done("Ini imej dan harga.","groq",emptyList(),model="m"))
        assertEquals("img-42",answer.studioImageId)
        assertEquals(listOf("studio.generate","today.crypto"),answer.toolsUsed)
        assertEquals(crypto.sources,answer.sources)
        assertEquals("native_observation",answer.researchStatus)
        assertEquals("verified_live",answer.evidenceLevel)
        assertEquals("klein",answer.nativeAudit["Studio"])
        assertEquals("Ini imej dan harga.",answer.reply)
        // Without a continuation, a lone receipt is the answer unchanged.
        val single=ActionTurnRun().also{it.record(call("i",read("studio.generate")),studio,false)}
        assertEquals(studio.reply,single.conclude("",studio,gateway=true).reply)
        assertEquals("img-42",single.conclude("Sedang menjana.",studio,gateway=true).studioImageId)
    }

    @Test fun gatewayParallelCallsBecomeOneActionTurnWithIdsKept() {
        val T=my.aksara.nativeapp.core.network.NativeActionTurn
        val rows=org.json.JSONArray()
            .put(JSONObject().put("id","a1").put("action","today.crypto").put("prompt","BTC").put("provider","groq").put("model","m"))
            .put(JSONObject().put("id","a1").put("action","system.monitor").put("prompt","").put("provider","groq").put("model","m"))
            .put(JSONObject().put("id","r").put("name","aksara_shell").put("rejected",true))
            .put(JSONObject().put("id","bad").put("action","shell.exec").put("prompt","rm").put("provider","groq").put("model","m"))
        val turn=T.fromGateway(rows)!!
        assertEquals(listOf("a1","call-1","r","bad"),turn.calls.map{it.id})
        assertEquals(listOf("today.crypto","system.monitor",null,null),turn.calls.map{it.directive?.action})
        assertNull(T.fromGateway(org.json.JSONArray().put(JSONObject().put("id","r").put("rejected",true))))
        assertNull(T.fromGateway(org.json.JSONArray().apply{repeat(9){put(rows.getJSONObject(0))}}))
        assertNull(T.fromGateway(null))
    }

    @Test fun studioAspectIsAClosedOptionalArgument() {
        val schema=my.aksara.nativeapp.core.network.NativeActionSchema
        assertEquals("16:9",schema.args("studio.generate",JSONObject().put("action","studio.generate").put("aspect","16:9"))?.getString("aspect"))
        assertEquals("",schema.args("studio.generate",JSONObject().put("action","studio.generate"))?.getString("aspect"))
        assertNull(schema.args("studio.generate",JSONObject().put("action","studio.generate").put("aspect","21:9")))
        assertNull(schema.args("studio.generate",JSONObject().put("action","studio.generate").put("seed",1)))
        assertTrue(schema.functionSchema("studio.generate").toString().contains("16:9"))
    }
}
