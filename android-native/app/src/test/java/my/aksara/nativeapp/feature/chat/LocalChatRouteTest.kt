package my.aksara.nativeapp.feature.chat

import my.aksara.nativeapp.core.storage.Message
import org.junit.Assert.*
import org.junit.Test

class LocalChatRouteTest {
    @Test fun askesisManifestNamesAreValidatedWithoutRoutingMatchers(){
        val revision="c".repeat(40)
        val digest="2".repeat(64)
        fun valid(repo:String="fixture/model-135M", file:String="sample.Q4_K_M.gguf",
                  rev:String=revision, sha:String=digest)=LocalModelUiCatalog.validArtifactName(repo,file,rev,sha)
        assertTrue(valid())
        assertFalse(valid(repo="fixture/model/extra"))
        assertFalse(valid(repo="https://fixture.example/model"))
        assertFalse(valid(file="folder/sample.gguf"))
        assertFalse(valid(file=".gguf"))
        assertFalse(valid(rev="C".repeat(40)))
        assertFalse(valid(sha="g".repeat(64)))
        assertFalse(valid(sha="f".repeat(63)))
    }

    @Test fun askesisAndDreamingReportIndependentStates(){
        assertEquals("Askesis",ON_DEVICE_MODEL_NAME)
        assertEquals("askesis-135m",LocalModelUiCatalog.ASKESIS_ID)
        assertEquals("Active",dreamingDisplayStatus(true,false))
        assertEquals("Hybrid",dreamingDisplayStatus(true,true))
        assertEquals("Off",dreamingDisplayStatus(false,true))
        // Memory activity never makes the generative model look present, or the reverse.
        val candidate=LocalModelUiCatalog.parse(java.io.File("src/main/assets/local-model-candidates.json").readText()).candidates.single()
        fun row(installed:Boolean,selected:Boolean=false,available:Boolean=true)=LocalModelUiRow(candidate,installed,selected,available)
        assertEquals("Checking",askesisDisplayStatus(null))
        assertEquals("Not Installed",askesisDisplayStatus(row(false)))
        assertEquals("Installed",askesisDisplayStatus(row(true)))
        assertEquals("Active",askesisDisplayStatus(row(true,true)))
        assertEquals("Unavailable",askesisDisplayStatus(row(false,available=false)))
        assertEquals("Downloading",askesisDisplayStatus(row(false),"Download"))
        assertEquals("Downloading 42%",askesisDisplayStatus(row(false),"Download",42L to 100L))
        assertEquals("Waiting for network",askesisDisplayStatus(row(false),"Download",42L to 100L,true))
        assertEquals("Validating",askesisDisplayStatus(row(true),"Activating"))
        // Only the state the Download button already shows is left out of the row.
        assertEquals("",askesisRowStatus(askesisDisplayStatus(row(false))))
        for(kept in listOf("Checking","Installed","Active","Unavailable","Downloading 42%","Waiting for network","Validating"))
            assertEquals(kept,askesisRowStatus(kept))
        assertEquals("Unavailable",e5DisplayStatus(false,true))
        assertEquals("Installed",e5DisplayStatus(true,true))
        assertEquals("On Demand",e5DisplayStatus(true,false))
    }

    @Test fun explicitLocalCommandDoesNotDependOnConnectivityOrSelection(){
        assertTrue(LocalChatRoute.requiresLocal(false,LocalChatRoute.requested(" /LOCAL hi"),false))
        assertTrue(LocalChatRoute.requiresLocal(false,false,true))
        assertTrue(LocalChatRoute.requiresLocal(true,false,false))
        assertFalse(LocalChatRoute.requiresLocal(false,LocalChatRoute.requested("/localhost"),false))
        assertFalse(LocalChatRoute.requiresLocal(false,false,false))
    }

    @Test fun compactLocalIdentityPreservesQuestionAndMemory(){
        val prompt=LocalChatRoute.prompt("helo",emptyList(),"owner note",true)
        assertTrue(prompt.startsWith(NativeIdentity.localInstruction))
        assertTrue(NativeIdentity.localInstruction.length < NativeIdentity.planInstruction.length)
        assertTrue(prompt.contains("Shaiful Ridhwan"))
        assertTrue(prompt.contains("owner note"))
        assertTrue(prompt.endsWith("helo"))
        assertFalse(prompt.contains(NativeIdentity.planInstruction))
    }

    @Test fun askesisReceiptRejectsMixedClockValuesButPreservesValidTimings(){
        val row=Message("a","assistant","Hai",provider="aksara_local",model=LocalModelUiCatalog.ASKESIS_ID,
            firstTokenMs=10_180_343L,durationMs=94_597L)
        assertNull(LocalChatRoute.inspectorFirstTokenMs(row))
        assertEquals(52_012L,LocalChatRoute.inspectorFirstTokenMs(row.copy(firstTokenMs=52_012L)))
        assertEquals(0L,LocalChatRoute.inspectorFirstTokenMs(row.copy(firstTokenMs=0L,durationMs=0L)))
        assertNull(LocalChatRoute.inspectorFirstTokenMs(row.copy(firstTokenMs=-1L)))
        assertNull(LocalChatRoute.inspectorFirstTokenMs(row.copy(firstTokenMs=10L,durationMs=null)))
        assertEquals(row.firstTokenMs,LocalChatRoute.inspectorFirstTokenMs(row.copy(provider="cloud_fixture")))
    }

    @Test fun ordinaryTextUsesActivatedLocalModelOfflineWithoutPrefix(){
        val plain="hi"
        assertFalse(LocalChatRoute.requested(plain))
        val offline=LocalModelUiCatalog.routesSelectedLocal(adaptive=false,validatedNetwork=false)
        assertTrue(LocalChatRoute.requiresLocal(false,false,offline))
        assertEquals(plain,LocalChatRoute.question(plain))
        assertFalse(LocalModelUiCatalog.routesSelectedLocal(adaptive=false,validatedNetwork=true))
        assertFalse(LocalModelUiCatalog.routesSelectedLocal(adaptive=false,validatedNetwork=null))
        assertTrue(LocalModelUiCatalog.routesSelectedLocal(adaptive=true,validatedNetwork=true))
    }

    @Test fun verifiedAskesisReceiptDisplaysNameAndRemainsPrivate(){
        val user=Message("u","user","Kotlin",model=LocalChatRoute.MODEL)
        val answer=Message("a","assistant","Kotlin uses JVM",provider="aksara_local",model=LocalModelUiCatalog.ASKESIS_ID)
        val rows=listOf(user,answer)
        assertEquals("Askesis 135M Instruct",LocalChatRoute.modelDisplayName(answer))
        assertEquals(LocalChatRoute.MODEL,LocalChatRoute.modelDisplayName(answer.copy(model=LocalChatRoute.MODEL)))
        assertTrue(LocalChatRoute.cloudSafeHistory(rows).isEmpty())
        assertTrue(NativeEpisodicMemory.cloudHistory(rows).isEmpty())
        assertTrue(LocalChatRoute.prompt("Kotlin follow-up",rows,"",false).contains(answer.text))
    }

    @Test fun promptForSmallAdmittedContextKeepsTheFullQuestion(){
        val notes=(1..18).joinToString("\n"){"owner note $it "+"detail ".repeat(25)}
        val question="hi, sambung soalan ni"
        val compact=LocalChatRoute.prompt(question,emptyList(),notes,true,contextTokens=512)
        assertTrue(compact.endsWith(question))
        assertTrue(compact.contains("Shaiful Ridhwan"))
        assertFalse(compact.contains("owner note"))
        val roomy=LocalChatRoute.prompt(question,emptyList(),notes,true,contextTokens=1536)
        assertTrue(roomy.contains("owner note 1"))
        assertFalse(roomy.contains("owner note 18"))
        assertTrue(roomy.endsWith(question))
    }

    @Test fun explicitLocalPrefixFailsClosedAcrossHistoryEvenWithoutAnswer(){
        assertTrue(LocalChatRoute.requested(" /LOCAL hello"))
        assertEquals("hello",LocalChatRoute.question(" /LOCAL hello"))
        assertTrue(LocalChatRoute.requested("/local"))
        assertFalse(LocalChatRoute.requested("/localhost"))
        val user=Message("u","user","/local private question")
        val answer=Message("a","assistant","private reply",provider="aksara_local",model=LocalChatRoute.MODEL)
        assertTrue(NativeEpisodicMemory.cloudHistory(listOf(user)).isEmpty())
        assertTrue(NativeEpisodicMemory.cloudHistory(listOf(user,answer)).isEmpty())
        assertTrue(NativeEpisodicMemory.cloudHistory(listOf(user,answer.copy(incomplete=true,provider=null,model=null))).isEmpty())
    }

    @Test fun legacyAndSerializationExcludeLocalTurnsButKeepOrdinaryHistory(){
        val ordinary=Message("u0","user","ordinary question")
        val ordinaryAnswer=Message("a0","assistant","ordinary answer")
        val private=Message("u1","user","/local private question")
        val interrupted=Message("a1","assistant","PRIVATE PARTIAL",incomplete=true)
        val orphan=Message("u2","user","/LOCAL unfinished")
        val rows=listOf(ordinary,ordinaryAnswer,private,interrupted,orphan)
        assertEquals(listOf(ordinary,ordinaryAnswer),LocalChatRoute.cloudSafeHistory(rows))
        val summary=WebBrainBridge.summaryPayload(rows,"").getJSONArray("history")
        assertEquals(2,summary.length())
        assertFalse(summary.toString().contains("private"))
        assertFalse(summary.toString().contains("unfinished"))
        val serialized=WebBrainBridge.chatPayload("ordinary follow-up",rows,"Adaptive","",false,"",emptyList()).getJSONArray("history")
        assertEquals(2,serialized.length())
        assertFalse(serialized.toString().contains("private"))
        assertFalse(serialized.toString().contains("unfinished"))
    }

    @Test fun persistedPlainLocalPromptRemainsPrivateWithoutAssistant(){
        val local=Message("local","user","private plain prompt",provider="aksara_local",model=LocalChatRoute.MODEL)
        val answer=Message("reply","assistant","private local answer",provider="aksara_local",model=LocalChatRoute.MODEL)
        val public=Message("public","user","ordinary question")
        assertTrue(LocalChatRoute.cloudSafeHistory(listOf(local)).isEmpty())
        assertTrue(NativeEpisodicMemory.cloudHistory(listOf(local)).isEmpty())
        assertEquals(listOf(public),LocalChatRoute.cloudSafeHistory(listOf(local,answer,public)))
        assertEquals(listOf(public),NativeEpisodicMemory.cloudHistory(listOf(local,answer,public)))
        assertTrue(LocalChatRoute.prompt("private follow-up",listOf(local,answer),"",false).contains("private local answer"))
        assertEquals(0,WebBrainBridge.summaryPayload(listOf(local),"").getJSONArray("history").length())
    }

    @Test fun synchronizationLabelsPreserveQuotaAndVerificationStates(){
        assertEquals("Not synchronized",chatGptSyncStatus("Not connected"))
        assertEquals("Synchronized",chatGptSyncStatus("Permission granted"))
        assertEquals("Usage limit reached",chatGptSyncStatus("Usage limit reached"))
        assertEquals("Models not verified",chatGptSyncStatus("Models not verified"))
    }

    @Test fun adaptiveMenuRoutesKeepProviderDetailBackStack(){
        assertEquals(listOf(AdaptiveMenuRoutes.ALIBABA,AdaptiveMenuRoutes.CHATGPT,AdaptiveMenuRoutes.FREE,AdaptiveMenuRoutes.DREAMING,AdaptiveMenuRoutes.THINKING),
            AdaptiveMenuRoutes.groups)
        assertEquals(listOf("Alibaba" to "Cloud","ChatGPT" to "Codex","Aksara" to "Free Fallback","Askesis" to "Dreaming Memory","Thinking Mode" to "Routing"),
            AdaptiveMenuRoutes.groups.map{AdaptiveMenuRoutes.identity(it)})
        assertEquals(listOf("Alibaba Cloud","ChatGPT Codex","Aksara Free Fallback","Askesis Dreaming Memory","Thinking Mode"),
            AdaptiveMenuRoutes.groups.map{AdaptiveMenuRoutes.title(it)})
        assertEquals("Thinking Mode",AdaptiveMenuRoutes.title(AdaptiveMenuRoutes.THINKING))
        assertEquals("",AdaptiveMenuRoutes.parent(AdaptiveMenuRoutes.THINKING))
        val detail=AdaptiveMenuRoutes.freeDetail("gemini")
        assertEquals("gemini",AdaptiveMenuRoutes.detailId(detail))
        assertEquals(AdaptiveMenuRoutes.FREE,AdaptiveMenuRoutes.parent(detail))
        assertEquals("",AdaptiveMenuRoutes.parent(AdaptiveMenuRoutes.FREE))
        assertEquals(AdaptiveMenuRoutes.CHATGPT,AdaptiveMenuRoutes.parent(AdaptiveMenuRoutes.CHATGPT_ACCOUNTS))
        assertEquals(AdaptiveMenuRoutes.CHATGPT,AdaptiveMenuRoutes.parent(AdaptiveMenuRoutes.CHATGPT_DIAGNOSTICS))
        assertEquals("",AdaptiveMenuRoutes.parent(AdaptiveMenuRoutes.CHATGPT))
        assertTrue(AdaptiveMenuRoutes.isChatGpt(AdaptiveMenuRoutes.CHATGPT_ACCOUNTS))
        assertEquals("",AdaptiveMenuRoutes.parent(AdaptiveMenuRoutes.HYBRID_PRIMARY))
        assertEquals("",AdaptiveMenuRoutes.parent(AdaptiveMenuRoutes.HYBRID_FALLBACK))
        assertEquals("",AdaptiveMenuRoutes.parent(AdaptiveMenuRoutes.HYBRID_PROVIDERS))
        val hybrid=AdaptiveMenuRoutes.hybridDetail("openai")
        assertTrue(AdaptiveMenuRoutes.isHybrid(hybrid))
        assertEquals("openai",AdaptiveMenuRoutes.hybridProvider(hybrid))
        assertEquals(AdaptiveMenuRoutes.HYBRID_PROVIDERS,AdaptiveMenuRoutes.parent(hybrid))
        assertNull(AdaptiveMenuRoutes.title("opencode"))
    }

    @Test fun nativeResizeIsExplicitBoundedAndPreservesAspect(){
        assertEquals(1024,NativeImageResize.edge("resize image to 1024 pixels"))
        assertEquals(512,NativeImageResize.edge("kecilkan gambar ni kepada 512 piksel"))
        assertNull(NativeImageResize.edge("how to resize image to 1024 pixels"))
        assertEquals(1024 to 512,NativeImageResize.dimensions(4000,2000,1024))
        assertEquals(100 to 80,NativeImageResize.dimensions(100,80,1024))
        assertEquals(AutonomousCore.Kind.IMAGE,AutonomousCore.parse("/agent resize image: 1024 px").kind)
    }

    @Test fun nativeRotationPreservesPixelsAndRejectsOversizedInputs(){
        assertEquals(90,NativeImageResize.rotation("rotate image by 90 degrees"))
        assertEquals(270,NativeImageResize.rotation("putar gambar ni sebanyak 270 darjah"))
        assertNull(NativeImageResize.rotation("how to rotate image by 90 degrees"))
        assertNull(NativeImageResize.rotation("rotate image by 45 degrees"))
        assertEquals(400 to 800,NativeImageResize.rotatedDimensions(800,400,90))
        assertEquals(800 to 400,NativeImageResize.rotatedDimensions(800,400,180))
        assertTrue(runCatching{NativeImageResize.rotatedDimensions(3000,1000,90)}.isFailure)
        assertTrue(NativeExecutionIntent.matches("/agent rotate image by 90 degrees"))
        assertEquals(AutonomousCore.Agent.LOCAL,AutonomousCore.parse("/agent rotate image by 90 degrees").agent)
    }

    @Test fun deterministicNativeOperationsNeverEnterCloudHistory(){
        assertTrue(NativeExecutionIntent.matches("/agent resize image: 1024 px"))
        assertTrue(NativeExecutionIntent.matches("export attached text as pdf"))
        assertEquals(AutonomousCore.Kind.VIDEO,AutonomousCore.parse("/agent mute video").kind)
        assertEquals(AutonomousCore.Kind.AUDIO,AutonomousCore.parse("extract audio as m4a").kind)
        assertEquals(AutonomousCore.Agent.LOCAL,AutonomousCore.parse("buang audio video").agent)
        assertFalse(NativeExecutionIntent.matches("how to mute video"))
        assertTrue(runCatching{AutonomousCore.parsePlan("""{"kind":"AUDIO"}""","generate music")}.isFailure)
        assertEquals(AutonomousCore.Kind.DOCX,AutonomousCore.parse("/agent export extracted text as docx").kind)
        assertEquals(AutonomousCore.Agent.LOCAL,AutonomousCore.parse("export attached text as pdf").agent)
        assertFalse(NativeExecutionIntent.matches("how to export attached text as pdf"))
        assertFalse(NativeExecutionIntent.matches("/local export attached text as pdf"))
        val u=Message("native","user","export attached text as pdf",model=NativeExecutionIntent.MODEL)
        val a=Message("reply","assistant","private output",provider="aksara_local",model=NativeExecutionIntent.MODEL)
        val ordinary=Message("ordinary","user","public question")
        assertTrue(LocalChatRoute.cloudSafeHistory(listOf(u)).isEmpty())
        assertEquals(listOf(ordinary),LocalChatRoute.cloudSafeHistory(listOf(u,a,ordinary)))
        assertEquals(listOf(ordinary),NativeEpisodicMemory.cloudHistory(listOf(u,a,ordinary)))
        assertTrue(LocalChatRoute.privateReplay(u,listOf(u,a)))
        assertFalse(LocalChatRoute.prompt("follow up",listOf(u,a),"",false).contains("private output"))
    }

    @Test fun privateReplaySurvivesProviderChangeAndEditedPrefix(){
        val plain=Message("u1","user","private question",model=LocalChatRoute.MODEL)
        val legacy=Message("u2","user","legacy question")
        val answer=Message("a2","assistant","local answer",provider="aksara_local",model=LocalChatRoute.MODEL)
        val ordinary=Message("u3","user","ordinary question")
        val rows=listOf(plain,legacy,answer,ordinary)
        assertTrue(LocalChatRoute.privateReplay(plain,rows))
        assertTrue(LocalChatRoute.privateReplay(legacy,rows))
        assertTrue(LocalChatRoute.privateReplay(Message("u4","user","/local secret"),emptyList()))
        assertFalse(LocalChatRoute.privateReplay(ordinary,rows))
        assertFalse(LocalChatRoute.privateReplay(legacy,listOf(legacy,ordinary)))
    }

    @Test fun localContextReusesCompletedConversationAndExcludesDiagnostics(){
        val rows=listOf(
            Message("u1","user","Kotlin coroutine"),
            Message("a1","assistant","Kotlin structured scope"),
            Message("u2","user","/local Kotlin follow-up"),
            Message("a2","assistant","Local Kotlin detail",provider="aksara_local",model=LocalChatRoute.MODEL),
            Message("u3","user","status peranti"),
            Message("a3","assistant","PRIVATE DEVICE DIAGNOSTIC",provider="aksara_local",model="native-ecosystem-v1"))
        val prompt=LocalChatRoute.prompt("Kotlin question",rows,"owner note",false)
        assertTrue(prompt.contains("Local Kotlin detail"))
        assertTrue(prompt.contains("Kotlin structured scope"))
        assertFalse(prompt.contains("PRIVATE DEVICE DIAGNOSTIC"))
        assertFalse(prompt.contains("owner note"))
        assertTrue(prompt.endsWith("Kotlin question"))
        assertTrue(LocalChatRoute.prompt("Kotlin question",rows,"owner note",true).contains("owner note"))
    }

    @Test fun audioTrimIsLocalBoundedAndRejectsInvalidRange(){
        val command="/agent trim audio from 5 to 10 seconds"
        assertTrue(NativeExecutionIntent.matches(command))
        assertEquals(AutonomousCore.Agent.LOCAL,AutonomousCore.parse(command).agent)
        assertEquals(AutonomousCore.Kind.AUDIO,AutonomousCore.parse(command).kind)
        assertEquals(5_000_000L,NativeExecutionIntent.audioWindow(command)?.startUs)
        assertEquals(10_000_000L,NativeExecutionIntent.audioWindow("potong audio dari 5 hingga 10 saat")?.endUs)
        assertTrue(NativeExecutionIntent.matches("trim audio from 10 to 5 seconds"))
        assertTrue(runCatching{AutonomousCore.parse("trim audio from 10 to 5 seconds")}.isFailure)
        assertTrue(runCatching{AutonomousCore.parse("trim audio from 0 to 601 seconds")}.isFailure)
        assertFalse(NativeExecutionIntent.matches("how to trim audio from 5 to 10 seconds"))
    }

    @Test fun nativeCropIsExplicitAndBounded(){
        val command="/agent crop image: 10,20,100,200"
        assertTrue(NativeExecutionIntent.matches(command))
        assertEquals(AutonomousCore.Agent.LOCAL,AutonomousCore.parse(command).agent)
        assertEquals(AutonomousCore.Kind.IMAGE,AutonomousCore.parse(command).kind)
        val crop=requireNotNull(NativeImageResize.crop(NativeExecutionIntent.objective(command)))
        assertEquals(100 to 200,NativeImageResize.cropDimensions(300,400,crop))
        assertTrue(runCatching{NativeImageResize.cropDimensions(100,400,crop)}.isFailure)
        assertTrue(runCatching{AutonomousCore.parse("/agent crop image: 0,0,0,20")}.isFailure)
        assertFalse(NativeExecutionIntent.matches("how to crop image: 10,20,100,200"))
    }

    @Test fun productFactsReachTheLocalModelOnlyWhenTheWindowAllows(){
        val fact="LIVE TRANSLATION "+"x".repeat(500)
        assertTrue(LocalChatRoute.prompt("Bahasa apa?",emptyList(),"",false,product=fact).contains(fact))
        assertTrue(LocalChatRoute.prompt("Bahasa apa?",emptyList(),"",false,contextTokens=2048,product=fact).contains(fact))
        assertFalse(LocalChatRoute.prompt("Bahasa apa?",emptyList(),"",false,contextTokens=640,product=fact).contains("LIVE TRANSLATION"))
    }
}
