package my.aksara.nativeapp.feature.chat

import my.aksara.nativeapp.core.linux.CortexExploreContent
import my.aksara.nativeapp.core.network.*
import my.aksara.nativeapp.core.storage.Message
import my.aksara.nativeapp.feature.dashboard.DashboardModules
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class ExploreContentTest {
    @Test fun discoveryOnlyDescribesResolvedRegisteredModules(){
        val editor=DashboardModules.all.single{it.id=="editor"}
        val unknown=editor.copy(id="unregistered",primary="Unknown")
        val report=ExploreContent.describe(listOf(editor,unknown,editor))
        assertEquals(1,report.lines().size)
        assertTrue(report.contains("video project metadata only"))
        assertFalse(report.contains("Unknown"))
        assertFalse(report.contains("writing"))
        assertEquals("",ExploreContent.describe(emptyList()))
        assertEquals(22,ExploreContent.readers(DashboardModules.all+CortexExploreContent.modules).size)
    }

    @Test fun allCanonicalModulesHaveClosedTypedSelectors(){
        val modules=DashboardModules.all+CortexExploreContent.modules
        assertEquals(22,modules.size)
        assertEquals(modules.map{it.id}.toSet(),NativeActionSchema.exploreModules.toSet())
        val schema=NativeActionSchema.functionSchema("explore.read").getJSONObject("properties")
        assertEquals(22,schema.getJSONObject("module").getJSONArray("enum").length())
        modules.forEach { module->
            val json=JSONObject().put("action","explore.read").put("module",module.id).put("prompt","")
            assertNotNull(NativeActionDirective.parse(json))
        }
        assertNull(NativeActionDirective.parse(JSONObject("""{"action":"explore.read","module":"../private","prompt":""}""")))
        assertNull(NativeActionDirective.parse(JSONObject("""{"action":"explore.read","module":"literature","prompt":"","path":"/etc/passwd"}""")))
    }

    @Test fun ambiguityDoesNotReadBodiesAndNamedResultIsActual(){
        var reads=0
        val entries=listOf(
            ExploreContent.Entry("Fixture A","Literature · poem"){reads++;"Actual first content"},
            ExploreContent.Entry("Fixture B","Literature · poem"){reads++;"Actual second content"})
        val list=ExploreContent.select("Literature",entries,"")
        assertTrue(list.found);assertTrue(list.text.contains("Fixture A"));assertEquals(0,reads)
        val ambiguous=ExploreContent.select("Literature",entries,"Fixture")
        assertTrue(ambiguous.text.contains("Multiple matches"));assertEquals(0,reads)
        assertFalse(ExploreContent.select("Literature",entries,"missing").found)
        assertEquals(0,reads)
        val exact=ExploreContent.select("Literature",entries,"fixture b")
        assertTrue(exact.text.contains("Actual second content"));assertFalse(exact.text.contains("Actual first content"))
        assertEquals(1,reads)
    }

    @Test fun privateExploreIsOnlyOfferedForAnEligibleOrdinaryTurn(){
        assertTrue("explore.read" in SemanticNativeActions.allowedHandoffActions("ada kat literature tu",SemanticNativeActions.Offer(explore=true)))
        assertFalse("explore.read" in SemanticNativeActions.allowedHandoffActions("ada kat literature tu"))
        assertFalse("explore.read" in SemanticNativeActions.allowedHandoffActions("/umum lihat draft",SemanticNativeActions.Offer(explore=true)))
        assertFalse("explore.read" in SemanticNativeActions.allowedHandoffActions("see attachment",SemanticNativeActions.Offer(explore=true,attachment=true)))
        assertTrue(McpChatTools.privateHistoryRow(Message("u","user","lihat karya",researchStatus="explore_private_request")))
        assertTrue(McpChatTools.privateHistoryRow(Message("a","assistant","private",toolsUsed=listOf("explore.read"))))
    }

    @Test fun unapprovedCandidatesNeverBecomeProviderContext(){
        val directive=NativeActionDirective("explore.read","Fixture","groq","model",JSONObject().put("module","literature"))
        val call=NativeActionTurn.Call("fixture","aksara_explore_read",directive)
        val run=ActionTurnRun()
        val failed=run.record(call,ChatEvent.Done("Private candidate name","aksara_local",emptyList(),researchStatus="native_unavailable"),false)
        assertFalse(AdaptiveReadback.informs(failed))
        assertTrue(AdaptiveReadback.row(failed)!!.getBoolean("withheld"))
        assertFalse(AdaptiveReadback.row(failed)!!.has("content"))
        assertFalse(AdaptiveReadback.observation(failed).content.contains("Private candidate"))
        assertFalse(run.needsProvider(listOf(failed),true));assertFalse(run.needsProvider(listOf(failed),false))
        val approved=run.record(call,ChatEvent.Done("Source: Literature\nActual approved content","aksara_local",emptyList(),
            researchStatus="native_observation",toolsUsed=listOf("explore.read")),false)
        assertTrue(AdaptiveReadback.approvedExplore(approved))
        assertTrue(AdaptiveReadback.row(approved)!!.getString("content").contains("Actual approved content"))
        assertFalse(AdaptiveReadback.informs(approved,true))
        assertFalse(AdaptiveReadback.observation(approved,true).content.contains("Actual approved"))
    }

    @Test fun referenceIsBoundedAndProtectedValuesAreNotShared(){
        val original="password: fixture-secret-12345\n"+"x".repeat(20000)
        val redacted=ExploreContent.safeReference(original)
        assertTrue(redacted.length<=7600)
        assertFalse(redacted.contains("fixture-secret"))
        assertTrue(redacted.startsWith("[Explore observation:"))
    }
}
