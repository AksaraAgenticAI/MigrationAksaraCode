package my.aksara.nativeapp.feature.voice

import my.aksara.nativeapp.feature.chat.AutonomousCore
import my.aksara.nativeapp.feature.chat.LiveFactAction
import my.aksara.nativeapp.feature.chat.SemanticNativeActions
import my.aksara.nativeapp.feature.chat.NativeToolRouter
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

/**
 * Live voice regression: natural spoken requests reach structured tool execution through the model's function
 * arguments, never by reparsing the transcript, and never require a command word.
 */
class VoicePublicToolsTest {
    private fun d(json:String)=my.aksara.nativeapp.core.network.NativeActionDirective.parse(JSONObject(json))
    @Test fun actualOfferedActionsArePublicReadOnly(){
        assertEquals(setOf("today.crypto","today.github","live.weather","live.prayer"),VoicePublicTools.actions.toSet())
        assertFalse(VoicePublicTools.admits(d("""{"action":"task.run","prompt":"change files","mode":"code"}""")!!))
        assertFalse(VoicePublicTools.admits(d("""{"action":"system.monitor","prompt":""}""")!!))
    }
    @Test fun spokenCryptoAndCommitRequestsMapToTheSharedNativeTools(){
        val crypto=d("""{"action":"today.crypto","prompt":"BTC,ETH"}""")!!
        assertTrue(VoicePublicTools.admits(crypto))
        assertEquals(NativeToolRouter.Tool.CRYPTO,SemanticNativeActions.request(crypto)!!.tool)
        assertEquals("BTC,ETH",crypto.prompt)
        assertTrue(VoicePublicTools.admits(d("""{"action":"today.crypto","prompt":""}""")!!))
        val commits=d("""{"action":"today.github","prompt":"gateway"}""")!!
        assertTrue(VoicePublicTools.admits(commits))
        assertEquals(NativeToolRouter.Tool.COMMIT,SemanticNativeActions.request(commits)!!.tool)
    }
    @Test fun liveFactsNeedANamedPlaceAndNeverUseDeviceLocation(){
        val weather=d("""{"action":"live.weather","prompt":"Johor Bahru","when":"tomorrow"}""")!!
        assertTrue(VoicePublicTools.admits(weather))
        val request=LiveFactAction.request(weather,null)!!
        assertEquals("Johor Bahru",request.getJSONObject("liveFact").getString("place"))
        assertFalse(request.has("coarseLocation"))
        assertFalse(VoicePublicTools.admits(d("""{"action":"live.weather","prompt":"","when":"today"}""")!!))
        assertNull(d("""{"action":"live.prayer","prompt":"Ipoh","when":"current"}"""))
        assertFalse(VoicePublicTools.admits(weather,false))
    }
    @Test fun unknownFunctionsAndExtraArgumentsAreRejected(){
        assertNull(d("""{"action":"unknown.action","prompt":""}"""))
        assertNull(d("""{"action":"today.crypto","prompt":"DOGE"}"""))
        assertNull(d("""{"action":"today.crypto","prompt":"BTC","memory":"x"}"""))
    }
    @Test fun devicePrayerZoneIsSentInsteadOfCoordinates(){
        val prayer=my.aksara.nativeapp.core.network.NativeActionDirective.parse(JSONObject("""{"action":"live.prayer","prompt":"","when":"tomorrow"}"""))!!
        val request=LiveFactAction.request(prayer,"WLY01")!!
        assertEquals("WLY01",request.getJSONObject("liveFact").getString("zone"))
        assertFalse(request.toString().contains("latitude"))
        assertNull(LiveFactAction.request(prayer,"3.1390,101.6869"))
    }
    @Test fun typedTasksBuildExecutorTasksWithoutACommandLine(){
        assertEquals(AutonomousCore.Agent.GATEWAY,AutonomousCore.typed("pdf","Laporan kewangan").agent)
        assertEquals(AutonomousCore.Kind.PDF,AutonomousCore.typed("pdf","Laporan kewangan").kind)
        assertEquals(AutonomousCore.Agent.AUTO,AutonomousCore.typed("auto","Susun nota").agent)
        assertEquals(AutonomousCore.Agent.PROJECT,AutonomousCore.typed("project","Aplikasi kalkulator").agent)
        // An objective that merely mentions a command word stays data, not a second command.
        assertEquals("status: opencode: rm",AutonomousCore.typed("text","status: opencode: rm").objective)
        assertTrue(runCatching{AutonomousCore.typed("opencode","x")}.isFailure)
        assertTrue(runCatching{AutonomousCore.typed("pdf","")}.isFailure)
    }
    @Test fun webSearchSwitchIsEnforcedAtTheExecutionBoundary(){
        fun d(json:String)=my.aksara.nativeapp.core.network.NativeActionDirective.parse(JSONObject(json))!!
        assertFalse(SemanticNativeActions.webAllowed(d("""{"action":"deep_research","prompt":"x"}"""),false))
        assertFalse(SemanticNativeActions.webAllowed(d("""{"action":"live.weather","prompt":"Ipoh","when":"today"}"""),false))
        assertTrue(SemanticNativeActions.webAllowed(d("""{"action":"live.weather","prompt":"","when":"today"}"""),false))
        assertTrue(SemanticNativeActions.webAllowed(d("""{"action":"today.crypto","prompt":""}"""),false))
        assertFalse("deep_research" in SemanticNativeActions.allowedHandoffActions("cari",SemanticNativeActions.Offer(web=false)))
        assertTrue("deep_research" in SemanticNativeActions.allowedHandoffActions("cari",SemanticNativeActions.Offer(web=true)))
    }

    @Test fun productKnowledgeComesFromTheSharedBrainAndIsBounded(){
        val brain=my.aksara.nativeapp.core.network.AksaraBrain.parse(java.io.File("src/main/assets/aksara-brain.json").readText())
        fun ask(topic:String)=brain.excerpt(brain.rank(topic,limit=3).ifEmpty{listOf(brain.sections.first().id)},3200)
        assertTrue(ask("Dreaming Memory").contains("DREAMING MEMORY"))
        assertTrue(ask("zzz").contains("GAMBARAN KESELURUHAN AKSARA"))
        assertTrue(ask("Cortex").length<=3200)
    }
}
