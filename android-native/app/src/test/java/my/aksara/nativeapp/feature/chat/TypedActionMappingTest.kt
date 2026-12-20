package my.aksara.nativeapp.feature.chat

import my.aksara.nativeapp.core.network.NativeActionDirective
import my.aksara.nativeapp.core.network.PersonalMediaProposal
import my.aksara.nativeapp.core.network.PersonalMediaRequest
import my.aksara.nativeapp.core.network.PersonalProviderVault
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

/** A provider proposal maps structurally onto existing executors; the app keeps authority over execution. */
class TypedActionMappingTest {
    private fun d(json:String)=requireNotNull(NativeActionDirective.parse(JSONObject(json)))
    private fun tool(json:String,question:String="anything")=SemanticNativeActions.plan(d(json),question)?.requests?.single()

    @Test fun deviceLocationLiveFactsUseTheNativeTodayToolOnlyWithoutANamedPlace(){
        assertEquals(NativeToolRouter.Tool.WEATHER,tool("""{"action":"live.weather","when":"current","prompt":""}""")?.tool)
        val tomorrow=tool("""{"action":"live.weather","when":"tomorrow","prompt":""}""")!!
        assertEquals(NativeToolRouter.Tool.FORECAST,tomorrow.tool)
        assertEquals("esok",tomorrow.argument)
        assertEquals("subuh",tool("""{"action":"live.prayer","when":"today","prayer":"subuh","prompt":""}""")?.argument)
        // A named place, or prayer times for tomorrow, are not device-location tool calls (handled as public facts).
        assertNull(tool("""{"action":"live.weather","when":"today","prompt":"Kuala Lumpur"}"""))
        assertNull(tool("""{"action":"live.prayer","when":"tomorrow","prompt":""}"""))
    }
    @Test fun everyNativeToolIsReachableWithoutLocalPhraseMatching(){
        val expected=mapOf(
            """{"action":"system.monitor","prompt":""}""" to NativeToolRouter.Tool.MONITOR,
            """{"action":"system.registry","prompt":""}""" to NativeToolRouter.Tool.REGISTRY,
            """{"action":"linux.inventory","prompt":"gcc"}""" to NativeToolRouter.Tool.LINUX,
            """{"action":"linux.probe","prompt":"python3"}""" to NativeToolRouter.Tool.LINUX_PROBE,
            """{"action":"explorer.list","prompt":""}""" to NativeToolRouter.Tool.EXPLORER,
            """{"action":"studio.history","prompt":""}""" to NativeToolRouter.Tool.STUDIO,
            """{"action":"studio.generate","prompt":"A cinematic street at night"}""" to NativeToolRouter.Tool.STUDIO_GENERATE,
            """{"action":"deep_research","prompt":"Kotlin coroutines"}""" to NativeToolRouter.Tool.RESEARCH,
            """{"action":"today.crypto","prompt":"BTC"}""" to NativeToolRouter.Tool.CRYPTO,
            """{"action":"today.github","prompt":""}""" to NativeToolRouter.Tool.COMMIT,
            """{"action":"provider.health","prompt":"full"}""" to NativeToolRouter.Tool.PROVIDER_HEALTH)
        for((json,t) in expected)assertEquals(json,t,tool(json)?.tool)
        assertEquals("BTC,ETH,SOL",tool("""{"action":"today.crypto","prompt":""}""")?.argument)
        assertEquals("all:1",tool("""{"action":"linux.inventory","prompt":"all"}""")?.argument)
    }
    @Test fun nonToolActionsAndSlashTurnsAreNotNativeToolPlans(){
        assertNull(tool("""{"action":"task.run","mode":"pdf","prompt":"laporan"}"""))
        assertNull(tool("""{"action":"media.generate","kind":"image","prompt":"x"}"""))
        assertNull(tool("""{"action":"system.monitor","prompt":""}""","/umum status"))
    }
    @Test fun offersFollowTheRouteActualCapabilities(){
        val adaptive=SemanticNativeActions.allowedHandoffActions("hai",SemanticNativeActions.Offer())
        assertTrue("task.run" in adaptive)
        assertFalse("media.generate" in adaptive)
        assertFalse("web.search" in adaptive)
        val personal=SemanticNativeActions.allowedHandoffActions("hai",SemanticNativeActions.Offer(personal=true,personalMedia=true,publicSearch=true))
        assertTrue(personal.containsAll(listOf("media.generate","web.search","live.weather")))
        assertEquals(listOf("media.generate"),SemanticNativeActions.allowedHandoffActions("animate this",
            SemanticNativeActions.Offer(personalMedia=true,attachmentMediaOnly=true)))
        assertTrue(SemanticNativeActions.allowedHandoffActions("animate this",SemanticNativeActions.Offer(attachmentMediaOnly=true)).isEmpty())
        assertTrue(SemanticNativeActions.allowedHandoffActions("/agent status").isEmpty())
    }
    @Test fun followUpMediaRequestsCarryThePromptNotTheChatWording(){
        // "Yang tadi tu tukar kepada waktu malam" → the model resolves the earlier asset into a complete prompt.
        val directive=d("""{"action":"media.generate","kind":"image","prompt":"Same woman and composition, garden background at night","aspect":"3:2"}""")
        val proposal=PersonalMediaProposal.from(directive.args,directive.prompt,false,false)
        val command=PersonalMediaRequest.commandFor(PersonalProviderVault.Profile("openai","gpt-image-1.5"),proposal)!!
        val task=AutonomousCore.parse(command).personalMedia!!
        assertEquals("Same woman and composition, garden background at night",task.prompt)
        assertEquals("1536x1024",task.size)
    }
}
