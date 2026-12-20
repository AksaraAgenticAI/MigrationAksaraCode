package my.aksara.nativeapp.feature.chat

import my.aksara.nativeapp.core.storage.Message
import org.junit.Assert.*
import org.junit.Test

class ChatGptPlanRoutingTest {
    private fun row(id:String,role:String,text:String)=Message(id,role,text)
    @Test fun privateResearchAndCommandsKeepExistingRoute(){
        assertTrue(ChatGptPlanRouting.eligible("Write a short poem about rain"))
        // A URL or a news question is the provider's own web tool to use, not a reason to leave the route.
        assertTrue(ChatGptPlanRouting.eligible("https://example.com"))
        for(q in listOf("/local hi","/agent native: check","my password","CAMERA_VISION_SEARCH: identify")){
            assertFalse(q,ChatGptPlanRouting.eligible(q))
        }
    }
    @Test fun contextExcludesEntireSensitiveTurnAndAttachments(){
        val history=listOf(row("1","user","my password"),row("2","assistant","excluded-answer"),
            row("3","user","read this [Lampiran: file]"),row("4","assistant","excluded-file-answer"),
            row("5","user","rain"),row("6","assistant","a quiet morning"))
        val input=ChatGptPlanRouting.input("Write a short poem about rain",history,"token secret",true,"gelap").toString()
        assertFalse(input.contains("excluded-answer"))
        assertFalse(input.contains("excluded-file-answer"))
        assertFalse(input.contains("token secret"))
        assertTrue(input.contains("a quiet morning"))
        assertTrue(input.contains("careful"))
    }
    @Test fun selectedAttachmentCanUseRelevantOwnerContextWithoutOldPrivateTurns(){
        val history=listOf(row("1","user","my password"),row("2","assistant","excluded-secret-turn"),
            row("3","user","Aku minat kesihatan mental"),row("4","assistant","ordinary interest"))
        val attachments=org.json.JSONArray().put(org.json.JSONObject().put("type","input_text").put("text","selected document"))
        val input=ChatGptPlanRouting.input("Analisis dokumen ini",history,
            "[Pengetahuan pengguna] Projek => Orchid",true,"adaptive",attachments=attachments).toString()
        assertTrue(input.contains("ordinary interest"))
        assertTrue(input.contains("Orchid"))
        assertTrue(input.contains("selected document"))
        assertFalse(input.contains("excluded-secret-turn"))
    }
    @Test fun identityAndLocalToolPrivacyArePreserved(){
        val history=listOf(row("1","user","device status"),row("2","assistant","local-device-marker").copy(provider="aksara_local"),
            row("3","user","Ingat kod ujian aku: AKSARA-7291."),row("4","assistant","Baik, kod itu diterima."),
            row("5","user","Kenapa manusia bermimpi?"),row("6","assistant","Otak masih aktif semasa tidur."))
        val input=ChatGptPlanRouting.input("Apakah kod ujian yang aku berikan tadi?",history,"",true,"adaptive").toString()
        assertTrue(input.contains("Shaiful Ridhwan"))
        assertTrue(input.contains("Bahasa Melayu Malaysia"))
        assertTrue(input.contains("AKSARA-7291"))
        assertFalse(input.contains("local-device-marker"))
        assertFalse(input.contains("device status"))
    }
    @Test fun explicitArchiveRecallDoesNotUsePlanTextRoute(){
        assertFalse(ChatGptPlanRouting.eligible("ingat sesi lama: kod ujian"))
        // Natural phrasing is not parsed into a recall command; the E5 context path handles it.
        assertNull(NativeEpisodicMemory.request("Apakah kod ujian yang aku minta kau ingat dalam perbualan sebelum ini?"))
    }
    @Test fun selectedSemanticHistoryIsDeliveredEvenWhenOutsideCurrentSession(){
        val current=listOf(row("1","user","current question"),row("2","assistant","current answer"))
        val archived=listOf(row("3","user","earlier-session-marker "+"x".repeat(17_000)),
            row("4","assistant","earlier-session-answer"))
        val selected=archived+current
        val payload=ChatGptPlanRouting.input("Sambung projek Kotlin",current,"",true,"adaptive",selectedHistory=selected)
        val text=payload.toString()
        assertTrue(text.contains("earlier-session-marker"))
        assertTrue(text.contains("earlier-session-answer"))
        assertTrue(text.contains("x".repeat(17_000)))
        assertFalse(ChatGptPlanRouting.input("Sambung projek Kotlin",current,"",false,"adaptive",selectedHistory=selected).toString().contains("earlier-session-marker"))
        val sensitive=listOf(row("5","user","my password"),row("6","assistant","excluded-answer"))
        assertFalse(ChatGptPlanRouting.input("Sambung projek Kotlin",current,"",true,"adaptive",selectedHistory=sensitive+selected).toString().contains("excluded-answer"))
    }
    @Test fun disabledMemoryHasNoHistoryOrNotes(){
        val input=ChatGptPlanRouting.input("Write a poem",listOf(row("1","user","hidden-note")),"other-note",false,"cahaya").toString()
        assertFalse(input.contains("hidden-note"));assertFalse(input.contains("other-note"))
        assertTrue(input.contains("adapt answer length to the user request"))
        assertFalse(input.contains("Answer concisely."))
    }

    @Test fun modelCapabilityAndReasoningAreConservative(){
        val known="gpt-6.2-sol"
        assertTrue(ChatGptPlanRouting.enhancedModel(known))
        assertFalse(ChatGptPlanRouting.enhancedModel("unknown-model"))
        assertNull(ChatGptPlanRouting.effort("unknown-model","gelap","Explain rain"))
        assertEquals("low",ChatGptPlanRouting.effort(known,"cahaya","Explain rain"))
        assertEquals("high",ChatGptPlanRouting.effort(known,"gelap","Explain rain"))
        assertTrue(ChatGptPlanRouting.capabilityFacts("unknown-model").contains("text only"))
    }
    @Test fun publicSearchDoesNotExportSessionOrNotes(){
        val model="gpt-6.2-sol"
        val q="cari web berita terkini"
        assertTrue(ChatGptPlanRouting.publicWeb(q,model))
        assertFalse(ChatGptPlanRouting.publicWeb(q,"unknown-model"))
        assertFalse(ChatGptPlanRouting.publicWeb("cari web my password",model))
        val input=ChatGptPlanRouting.input(q,listOf(row("1","user","old-message"),row("2","assistant","old-answer")),
            "saved-note",true,"adaptive",web=true,model=model).toString()
        assertFalse(input.contains("old-message"))
        assertFalse(input.contains("old-answer"))
        assertFalse(input.contains("saved-note"))
    }
    @Test fun onlyLiteralCommandPrefixesAreRecallCommands(){
        assertNull(NativeEpisodicMemory.request("Apakah kod ujian yang aku berikan tadi?"))
        assertEquals(NativeEpisodicMemory.Request("kod ujian",false),NativeEpisodicMemory.request("Ingat sesi lama: kod ujian"))
        assertEquals(NativeEpisodicMemory.Request("kod ujian",true),NativeEpisodicMemory.request("rujuk sesi lama: kod ujian"))
    }


    @Test fun naturalArchiveRecallIsNotACommandAndConsentIsExplicit(){
        assertNull(NativeEpisodicMemory.request("Apa yang kita bincang tentang relativiti masa dalam sesi lepas?"))
        val q="rujuk sesi lama: relativiti masa"
        val payload=ChatGptPlanRouting.input(q,listOf(row("1","user","unrelated-secret"),row("2","assistant","unrelated-answer")),
            "unrelated-note",true,"adaptive",archiveContext="Historical observation: relativiti masa").toString()
        assertTrue(payload.contains("Historical observation"))
        assertFalse(payload.contains("unrelated-answer"))
        assertFalse(payload.contains("unrelated-note"))
        assertTrue(runCatching{ChatGptPlanRouting.input(q,emptyList(),"",false,"adaptive",archiveContext="Historical observation")}.isFailure)
    }
    @Test fun delegatedAttachmentRequiresExplicitChatGptRequestAndNoProtectedText(){
        val model="gpt-6.2-sol"
        assertNotNull(ChatGptPlanRouting.delegatedAttachment("Gunakan ChatGPT untuk analisis video ini","A bird flies over a lake.","gemini",model))
        for(provider in listOf("groq","openrouter","nararouter"))assertNotNull(ChatGptPlanRouting.delegatedAttachment("Gunakan ChatGPT untuk analisis video ini","A bird flies over a lake.",provider,model))
        assertNull(ChatGptPlanRouting.delegatedAttachment("Gunakan ChatGPT untuk analisis video ini","A bird flies over a lake.","unknown",model))
        assertNull(ChatGptPlanRouting.delegatedAttachment("Analisis video ini","A bird flies over a lake.","gemini",model))
        assertNotNull(ChatGptPlanRouting.delegatedAttachment("Analisis video ini","A bird flies over a lake.","gemini",model,selectedRouteAuthorized=true))
        assertNull(ChatGptPlanRouting.delegatedAttachment("Jangan gunakan ChatGPT","A bird flies over a lake.","gemini",model,selectedRouteAuthorized=true))
        assertNull(ChatGptPlanRouting.delegatedAttachment("Analisis video ini","my password is secret","gemini",model,selectedRouteAuthorized=true))
        assertNull(ChatGptPlanRouting.delegatedAttachment("Jangan gunakan ChatGPT","A bird flies over a lake.","gemini",model))
        assertNull(ChatGptPlanRouting.delegatedAttachment("Gunakan ChatGPT untuk analisis","my password is secret","gemini",model))
    }
    @Test fun redactedNativeToolRequestsDoNotRevealArgumentsOrPrivateResults(){
        val plan=NativeRuntimePlanner.Plan(listOf(NativeToolRouter.Request(NativeToolRouter.Tool.MONITOR,"PRIVATE-ARG"),
            NativeToolRouter.Request(NativeToolRouter.Tool.EXPLORER,"PRIVATE-PATH")))
        val payload=ChatGptNativeDelegation.input(plan).toString()
        assertTrue(payload.contains("system.monitor"))
        assertFalse(payload.contains("PRIVATE-ARG"))
        assertFalse(payload.contains("PRIVATE-PATH"))
        val result=my.aksara.nativeapp.core.network.ChatEvent.Done("PRIVATE-RESULT","aksara_local",emptyList(),researchStatus="native_observation")
        assertFalse(ChatGptNativeDelegation.receipt(result).contains("PRIVATE-RESULT"))
        assertFalse(ChatGptNativeDelegation.admitted(NativeRuntimePlanner.Plan(listOf(NativeToolRouter.Request(NativeToolRouter.Tool.STUDIO_GENERATE)))))
        val call=my.aksara.nativeapp.core.network.ChatGptPlanProtocol.ToolCall("call_1","aksara_local","observe","function_call","{\"index\":0}")
        assertEquals(0,ChatGptNativeDelegation.index(call,2,emptySet()))
        assertNull(ChatGptNativeDelegation.index(call,2,setOf(0)))
        assertNull(ChatGptNativeDelegation.index(call.copy(input="{\"index\":0,\"command\":\"bad\"}"),2,emptySet()))
    }
    @Test fun selectedSkillTravelsAsUserReferenceWithoutToolGrant(){
        val context="fixture-selected-skill"
        val payload=ChatGptPlanRouting.input("Write a poem",emptyList(),"",false,"adaptive",selectedSkillContext=context)
        assertFalse(payload.getJSONObject(0).getString("content").contains(context))
        assertTrue(payload.getJSONObject(payload.length()-1).getString("content").contains(context))
        assertTrue(runCatching{ChatGptPlanRouting.input("Write a poem",emptyList(),"",false,"adaptive",skill=true,selectedSkillContext=context)}.isFailure)
        assertTrue(runCatching{ChatGptPlanRouting.input("Write a poem",emptyList(),"",false,"adaptive",selectedSkillContext="x".repeat(65537))}.isFailure)
    }
    @Test fun selectedSkillCanAccompanyIndependentCatalogueTool(){
        val model="gpt-6.2-sol"
        val q="Senaraikan skill Aksara yang tersedia"
        val context="fixture-selected-guide"
        val input=ChatGptPlanRouting.input(q,emptyList(),"",false,"adaptive",model=model,skill=true,selectedSkillContext=context)
        assertTrue(input.getJSONObject(input.length()-1).getString("content").contains(context))
        assertTrue(runCatching{ChatGptPlanRouting.input(q,emptyList(),"",false,"adaptive",model=model,skill=true,selectedSkillContext=context,advertised=mapOf("custom_tools" to false))}.isFailure)
        assertTrue(runCatching{ChatGptPlanRouting.input("cari web berita terkini",emptyList(),"",false,"adaptive",model=model,web=true,selectedSkillContext=context)}.isFailure)
    }
    @Test fun perCapabilityMetadataOverridesLegacyAndAllowsNewCatalogueModels(){
        val future="new-account-model"
        val caps=mapOf("reasoning" to true,"function_calling" to false,"web_search" to true)
        assertEquals("high",ChatGptPlanRouting.effort(future,"gelap","Explain rain",caps))
        assertFalse(ChatGptPlanRouting.capability(future,"function_calling",caps,true))
        assertFalse(ChatGptPlanRouting.capability("gpt-6.2-sol","web_search",mapOf("web_search" to false),true))
        assertTrue(ChatGptPlanRouting.publicWeb("cari web berita terkini",future,caps,true))
        assertTrue(ChatGptPlanRouting.capability(future,"function_calling",emptyMap(),true))
        assertFalse(ChatGptPlanRouting.capability(future,"reasoning",emptyMap(),true))
        assertFalse(ChatGptPlanRouting.capability(future,"function_calling"))
        val input=ChatGptPlanRouting.input("cari web berita terkini",emptyList(),"",false,"adaptive",web=true,model=future,advertised=caps,listed=true)
        assertTrue(input.toString().contains("Use web search"))
        val row=org.json.JSONObject("""{"capabilities":{"function_calling":false,"reasoning":true},"supports_function_calling":true}""")
        assertEquals(mapOf("function_calling" to false,"reasoning" to true),my.aksara.nativeapp.core.network.ChatGptPlanTrial.modelCapabilities(row))
        assertNotNull(ChatGptPlanRouting.delegatedAttachment("Gunakan ChatGPT untuk analisis video ini","A bird flies over a lake.","groq",future,listed=true))
    }

}
