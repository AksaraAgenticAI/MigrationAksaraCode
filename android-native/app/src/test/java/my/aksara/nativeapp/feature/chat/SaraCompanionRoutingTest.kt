package my.aksara.nativeapp.feature.chat

import org.junit.Assert.*
import org.junit.Test
import my.aksara.nativeapp.core.storage.Message

class SaraCompanionRoutingTest {
    @Test fun standardTurnIsNotImplicitlySara() {
        assertEquals("Hello",SaraPersonalAssistant.forInference("Hello",false))
        assertEquals("Hello",SaraPersonalAssistant.forInference("Hello"))
    }
    @Test fun saraTurnIsExplicitAndIdempotent() {
        assertEquals("Sara: Hello",SaraPersonalAssistant.forInference("Hello",true))
        assertEquals("Sara: Hello",SaraPersonalAssistant.forInference("Sara: Hello",true))
        assertEquals("Hello",SaraPersonalAssistant.request("Sara: Hello"))
    }
    @Test fun retryKeepsAdmittedIdentityAcrossModeSwitch(){
        assertTrue(SaraPersonalAssistant.admittedIdentity("Hello",false,true))
        assertFalse(SaraPersonalAssistant.admittedIdentity("Hello",true,false))
        assertTrue(SaraPersonalAssistant.admittedIdentity("Sara: Hello",false,false))
        assertTrue(SaraPersonalAssistant.admittedIdentity("Hello",true,null))
        assertFalse(SaraPersonalAssistant.admittedIdentity("Hello",false,null))
    }
    @Test fun localPromptUsesAcceptedIdentity() {
        val standard=LocalChatRoute.prompt("Hello",emptyList(),"",false)
        val sara=LocalChatRoute.prompt("Sara: Hello",emptyList(),"",false)
        assertFalse(standard.contains(SaraPersonalAssistant.instruction))
        assertTrue(sara.contains(SaraPersonalAssistant.instruction))
    }
    @Test fun cameraProtocolRemainsOutermostAcrossReplay(){
        val request="CAMERA_VISION_SEARCH: Identify the public object"
        val wire=SaraPersonalAssistant.forInference(request,true)
        assertEquals("CAMERA_VISION_SEARCH: Sara: Identify the public object",wire)
        assertEquals(wire,SaraPersonalAssistant.forInference(wire,true))
        assertEquals(request,SaraPersonalAssistant.forInference(request,false))
    }
    @Test fun personalityDoesNotChangePolicyOrExposeDisabledMemory(){
        for(q in listOf("Explain Kotlin","Semak fakta terkini","tulis pantun")){
            fun policy(sara:Boolean)=my.aksara.nativeapp.core.network.NativeRequestPolicy.prepare(
                org.json.JSONObject().put("question",SaraPersonalAssistant.forInference(q,sara))).getJSONObject("nativePlan")
            val normal=policy(false)
            val sara=policy(true)
            for(key in listOf("task","purpose","effort","format"))assertEquals(normal.get(key),sara.get(key))
            val web=q=="Semak fakta terkini"
            assertEquals(web,sara.getBoolean("search"))
            if(web){
                assertFalse(ChatGptPlanRouting.eligible(q))
                assertTrue(runCatching{ChatGptPlanRouting.input(q,emptyList(),"",false,"adaptive",sara=true)}.isFailure)
            }
            val plan=ChatGptPlanRouting.input(q,emptyList(),"hidden-note",false,"adaptive",
                web=web,model="gpt-6.2-sol",sara=true).toString()
            assertFalse(plan.contains("hidden-note"))
            assertTrue(plan.contains("You are Sara"))
        }
    }
    @Test fun markedLocalTurnsAndGoalEvidenceStayOutOfRemoteHistory(){
        val turns=listOf(
            Message("u","user","Sara: /local private"),
            Message("a","assistant","local response"),
            Message("g","user","show my goals",model=SaraGoalQuery.MODEL),
            Message("e","assistant","private goal evidence",provider="aksara_local",model=SaraGoalQuery.MODEL),
            Message("q","user","ordinary question"),Message("r","assistant","ordinary response")
        )
        assertEquals(turns.takeLast(2),LocalChatRoute.cloudSafeHistory(turns))
        assertEquals(turns.takeLast(2),NativeEpisodicMemory.cloudHistory(turns))
        val plan=ChatGptPlanRouting.input("follow up",turns,"",true,"adaptive",sara=true).toString()
        assertFalse(plan.contains("private goal evidence"))
        assertFalse(plan.contains("local response"))
    }
}
