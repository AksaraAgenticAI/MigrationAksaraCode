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
        assertEquals(23,ExploreContent.readers(DashboardModules.all+CortexExploreContent.modules).size)
    }

    @Test fun allCanonicalModulesHaveClosedTypedSelectors(){
        val modules=DashboardModules.all+CortexExploreContent.modules
        assertEquals(23,modules.size)
        assertEquals(modules.map{it.id}.toSet(),NativeActionSchema.exploreModules.toSet())
        val schema=NativeActionSchema.functionSchema("explore.read").getJSONObject("properties")
        assertEquals(23,schema.getJSONObject("module").getJSONArray("enum").length())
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

    @Test fun openingFollowsWhatEachAppCanReallyDo(){
        fun open(module:String,prompt:String)=NativeActionDirective.parse(JSONObject().put("action","explore.open").put("module",module).put("prompt",prompt))
        assertEquals(DashboardModules.all.map{it.id}.toSet(),ExploreReaders.opens.toSet())
        ExploreReaders.opens.forEach{assertNotNull(it,open(it,""))}
        assertNull(open("cortex-ssh",""))
        assertNotNull(open("streaming","lagu raya"))
        assertEquals("",NativeActionSchema.openingWords("music","lagu raya"))
        assertEquals("lagu raya",NativeActionSchema.openingWords("streaming","lagu raya"))
        assertNotNull(open("browser","https://example.com/a"))
        for(address in listOf("http://example.com","javascript://x","https://a b.com","file:///etc/passwd"))assertNull(address,open("browser",address))
        assertNull(open("streaming","https://example.com/a"))
        assertNull(open("streaming","x".repeat(201)));assertNull(open("streaming","a\nb"))
    }

    @Test fun savingIsBoundedToTheAppsThatTakeSomething(){
        fun save(module:String,prompt:String,title:String="")=NativeActionDirective.parse(JSONObject().put("action","explore.save").put("module",module).put("prompt",prompt).put("title",title))
        assertEquals(setOf("writing","literature","studio","editor"),ExploreReaders.saves.toSet())
        assertEquals("baris satu\nbaris dua",save("literature","baris satu\r\nbaris dua","Hujan")!!.prompt)
        assertEquals("Hujan",save("literature","x","Hujan")!!.args.getString("title"))
        assertNotNull("The answer before this one",save("writing",""))
        assertNull(save("browser","x"));assertNull("A project needs a name",save("editor",""))
        assertNotNull(save("editor","","Raya"))
        assertNull(save("studio","x".repeat(ExploreReaders.MAX_STUDIO+1)));assertNull(save("writing","x".repeat(ExploreReaders.MAX_TEXT+1)))
        assertNull(save("writing","x","t".repeat(ExploreReaders.MAX_TITLE+1)))
    }

    @Test fun publishedWorksAreNotAskedAboutAndTheRestIs(){
        val access=ExploreContent.Access.entries.associateWith{a->ExploreContent.asks(a,"ilmu",false) to ExploreContent.asks(a,"groq",false)}
        assertEquals(false to false,access[ExploreContent.Access.PUBLIC])
        assertEquals(false to true,access[ExploreContent.Access.DRAFT])
        assertEquals(true to true,access[ExploreContent.Access.PRIVATE])
        assertTrue("A personal connection is not ILMU's own",ExploreContent.asks(ExploreContent.Access.DRAFT,"ilmu",true))
        val published=ExploreContent.Entry("Senja","Literature"){"a"}
        val own=ExploreContent.Entry("Senja milikku","Literature",own=true){"b"}
        fun read(module:String,selector:String)=ExploreContent.bounded(ExploreContent.select("Literature",listOf(published,own),selector),module).access
        assertEquals(ExploreContent.Access.PUBLIC,read("literature","Senja"))
        assertEquals(ExploreContent.Access.DRAFT,read("literature","Senja milikku"))
        assertEquals("One own title in a list is enough",ExploreContent.Access.DRAFT,read("literature",""))
        assertEquals(ExploreContent.Access.PUBLIC,read("gutenberg",""))
        for(id in listOf("browser","firewall","studio","cortex-ssh","not-listed"))assertEquals(id,ExploreContent.Access.PRIVATE,read(id,"Senja"))
    }

    @Test fun openingAndSavingAreOfferedOnlyFromAnOrdinaryTurn(){
        val actions=listOf("explore.open","explore.save")
        fun offered(offer:SemanticNativeActions.Offer)=SemanticNativeActions.allowedHandoffActions("buka stream",offer)
        assertTrue(offered(SemanticNativeActions.Offer(apps=true)).containsAll(actions))
        assertTrue(offered(SemanticNativeActions.Offer()).none{it in actions})
        assertTrue(offered(SemanticNativeActions.Offer(apps=true,attachment=true)).none{it in actions})
    }

    @Test fun afterAReadingOnlyAnotherReadingOrASaveIsOffered(){
        val directive=NativeActionDirective("explore.read","","ilmu","model",JSONObject().put("module","literature"))
        for(tool in listOf(ExploreContent.PRIVATE_TOOL,ExploreContent.PUBLIC_TOOL)){
            val read=ActionTurnRun().record(NativeActionTurn.Call("c","aksara_explore_read",directive),ChatEvent.Done("Source: Literature\nx","aksara_local",emptyList(),
                researchStatus="native_observation",toolsUsed=listOf(tool)),false)
            assertTrue(AdaptiveReadback.approvedExplore(read))
        }
        assertEquals(setOf("explore.read","explore.save"),AdaptiveReadback.afterExplore)
        assertFalse(McpChatTools.privateHistoryRow(Message("a","assistant","published",toolsUsed=listOf(ExploreContent.PUBLIC_TOOL))))
    }
}
