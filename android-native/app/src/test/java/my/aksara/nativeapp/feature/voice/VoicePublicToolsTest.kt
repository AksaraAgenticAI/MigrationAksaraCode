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
    @Test fun declarationsHaveStructuredParametersNotAnEmptyObject(){
        val d=VoicePublicTools.declarations()
        assertEquals(5,d.length())
        for(i in 0 until d.length()){
            val props=d.getJSONObject(i).getJSONObject("parameters").getJSONObject("properties")
            assertTrue(d.getJSONObject(i).getString("name"),props.length()>0)
        }
    }
    @Test fun spokenCryptoAndCommitRequestsMapToTheSharedNativeTools(){
        val crypto=VoicePublicTools.directive("aksara_crypto_quote",JSONObject("""{"symbols":["BTC","ETH"]}"""))!!
        assertEquals(NativeToolRouter.Tool.CRYPTO,SemanticNativeActions.request(crypto)!!.tool)
        assertEquals("BTC,ETH",crypto.prompt)
        // "Berapa harga crypto sekarang" — the model calls without symbols: all coins.
        assertEquals(NativeToolRouter.Tool.CRYPTO,SemanticNativeActions.request(VoicePublicTools.directive("aksara_crypto_quote",JSONObject())!!)!!.tool)
        val commits=VoicePublicTools.directive("aksara_project_commits",JSONObject("""{"repository":"gateway"}"""))!!
        assertEquals(NativeToolRouter.Tool.COMMIT,SemanticNativeActions.request(commits)!!.tool)
    }
    @Test fun liveFactsNeedANamedPlaceAndNeverUseDeviceLocation(){
        val weather=VoicePublicTools.directive("aksara_weather",JSONObject("""{"place":"Johor Bahru","when":"tomorrow"}"""))!!
        val request=LiveFactAction.request(weather,null)!!
        assertEquals("Johor Bahru",request.getJSONObject("liveFact").getString("place"))
        assertFalse(request.has("coarseLocation"))
        assertNull(VoicePublicTools.directive("aksara_weather",JSONObject("""{"place":"","when":"today"}""")))
        assertNull(VoicePublicTools.directive("aksara_prayer_times",JSONObject("""{"place":"Ipoh","when":"current"}""")))
    }
    @Test fun unknownFunctionsAndExtraArgumentsAreRejected(){
        assertNull(VoicePublicTools.directive("aksara_public_lookup",JSONObject()))
        assertNull(VoicePublicTools.directive("aksara_crypto_quote",JSONObject("""{"symbols":["DOGE"]}""")))
        assertNull(VoicePublicTools.directive("aksara_crypto_quote",JSONObject("""{"symbols":["BTC"],"memory":"x"}""")))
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
        assertEquals("status: /agent run opencode: rm",AutonomousCore.typed("text","status: /agent run opencode: rm").objective)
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
        fun ask(topic:String)=VoicePublicTools.knowledge(brain,JSONObject().put("topic",topic))
        assertTrue(ask("Dreaming Memory")!!.contains("DREAMING MEMORY"))
        assertTrue(ask("zzz")!!.contains("GAMBARAN KESELURUHAN AKSARA"))
        assertTrue(ask("Cortex")!!.length<=3200)
        assertNull(ask(" "));assertNull(VoicePublicTools.knowledge(brain,JSONObject("""{"topic":"x","memory":"y"}""")))
    }
}
