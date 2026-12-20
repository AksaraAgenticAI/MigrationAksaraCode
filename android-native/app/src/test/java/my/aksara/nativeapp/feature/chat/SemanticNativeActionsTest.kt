package my.aksara.nativeapp.feature.chat

import my.aksara.nativeapp.core.network.NativeActionDirective
import org.junit.Assert.*
import org.junit.Test
import kotlinx.coroutines.runBlocking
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
        assertNull(SemanticNativeActions.plan(image,"/agent native: jana image bunga"))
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
        assertEquals(emptyList<String>(),SemanticNativeActions.allowedHandoffActions("/agent native: semak RAM"))
        assertEquals(emptyList<String>(),SemanticNativeActions.allowedHandoffActions(""))
    }
    private fun adaptivePayload()=JSONObject().put("equalProviderPool",true).put("contextFallback",true)
        .put("nativeIntentRouting",true).put("question","semak dan ringkaskan").put("inlineMemoryNonce","hidden")
        .put("actionConnectors","local").put("coarseLocation","local")
    private fun read(action:String)=NativeActionDirective(action,"","groq","model")
    private fun receipt(action:String)=ChatEvent.Done("data for "+action,"aksara_local",emptyList(),
        researchStatus="native_observation",toolsUsed=listOf(action))

    @Test fun adaptiveReadbackPinsRecipientNarrowsScopeAndPreservesEvidence()=runBlocking {
        val reads=listOf("system.monitor","today.crypto","today.github")
        val payload=adaptivePayload()
        val executed=mutableListOf<String>()
        var requests=0
        val result=AdaptiveReadback.continueTurn(payload,reads.toSet()+"memory.manage",read(reads[0]),receipt(reads[0]),
            {true},{ d->executed+=d.action;receipt(d.action) },{request->
                requests++
                assertEquals("groq",request.getString("nativeRecipient"))
                assertFalse(request.has("coarseLocation")||request.has("actionConnectors")||request.has("inlineMemoryNonce"))
                assertEquals(requests,request.getJSONArray("nativeResults").length())
                val remaining=request.getJSONArray("allowedNativeHandoffActions")
                assertEquals(reads.drop(requests).toSet(),(0 until remaining.length()).map{remaining.getString(it)}.toSet())
                if(requests<3)ChatEvent.Done("","aksara_local",emptyList(),nativeAction=read(reads[requests]))
                else ChatEvent.Done("summary","groq",emptyList())
            },{false})
        assertTrue(payload.has("inlineMemoryNonce")&&!payload.has("nativeResults"))
        assertEquals(3,requests)
        assertEquals(reads.drop(1),executed)
        assertEquals("summary",result.reply)
        assertEquals(reads,result.toolsUsed)
    }

    @Test fun adaptivePrivateFailedDuplicateAndCancelledTurnsNeverReplay()=runBlocking {
        val action="system.monitor"
        val allowed=setOf(action,"today.github","memory.manage")
        for(name in listOf("memory.manage","connector.use","media.generate","task.run","explorer.list","studio.history")){
            val result=AdaptiveReadback.continueTurn(adaptivePayload(),allowed+name,read(name),receipt(name),
                {true},{error("unexpected execution")},{error("private result shared")},{false})
            assertEquals(receipt(name),result)
        }
        val original=receipt(action)
        for(next in listOf(read(action),read("memory.manage"),read("today.github").copy(provider="another"))){
            val answer=AdaptiveReadback.continueTurn(adaptivePayload(),allowed,read(action),original,{true},
                {error("invalid action executed")},{ChatEvent.Done("","aksara_local",emptyList(),nativeAction=next)},{false})
            assertEquals(original.reply,answer.reply)
        }
        for(failure in listOf(original.copy(partial=true),original.copy(researchStatus="native_unavailable"),original.copy(reply=""))){
            val answer=AdaptiveReadback.continueTurn(adaptivePayload(),allowed,read(action),failure,{true},
                {error("unexpected execution")},{error("invalid receipt shared")},{false})
            assertEquals(failure.reply,answer.reply)
        }
        val revoked=AdaptiveReadback.continueTurn(adaptivePayload(),allowed,read(action),original,{false},
            {error("unexpected execution")},{error("consent was revoked")},{false})
        assertEquals(original.reply,revoked.reply)
        val offline=AdaptiveReadback.continueTurn(adaptivePayload(),allowed,read(action),original,{true},
            {error("unexpected execution")},{throw java.io.IOException("offline")},{false})
        assertEquals(original.reply,offline.reply)
        try{
            AdaptiveReadback.continueTurn(adaptivePayload(),allowed,read(action),original,{true},
                {error("unexpected execution")},{throw kotlinx.coroutines.CancellationException("stop")},{false})
            fail("cancellation must propagate")
        }catch(_:kotlinx.coroutines.CancellationException){}
    }

    @Test fun liveFactReceiptsAreComposedByTheProposingProviderNotShownRaw()=runBlocking {
        val prayer=NativeActionDirective("live.prayer","Shah Alam","groq","model")
        // The gateway fact carries no native status; it is still a verified read the provider explains.
        val fact=ChatEvent.Done("Waktu solat untuk Shah Alam (zon SGR01): Subuh 05:52, Zohor 13:15","aksara_local",emptyList(),
            toolsUsed=listOf("live.prayer"))
        var shared=""
        val answer=AdaptiveReadback.continueTurn(adaptivePayload(),setOf("live.prayer","system.monitor"),prayer,fact,{true},
            {error("unexpected execution")},{request->
                shared=request.getJSONArray("nativeResults").getJSONObject(0).getString("content")
                ChatEvent.Done("Subuh esok di Shah Alam pukul 05:52 ikut JAKIM.","groq",emptyList())
            },{false})
        assertEquals(fact.reply,shared)
        assertEquals("Subuh esok di Shah Alam pukul 05:52 ikut JAKIM.",answer.reply)
        assertEquals(listOf("live.prayer"),answer.toolsUsed)
    }
}
