package my.aksara.nativeapp.feature.chat

import org.junit.Assert.*
import org.junit.Test

class SaraPersonalAssistantTest {
    @Test fun explicitCommandUsesSharedAssistantMarkerAndRejectsEmptyRequests() {
        assertEquals("Sara: Plan my week",SaraPersonalAssistant.route("/sara Plan my week"))
        assertNull(SaraPersonalAssistant.route("/sara   "))
        assertNull(SaraPersonalAssistant.route("ordinary chat"))
        assertTrue(SaraPersonalAssistant.isSara("Sara: Plan my week"))
        assertFalse(SaraPersonalAssistant.isSara("Aksara: Plan my week"))
        assertEquals("ordinary chat",SaraPersonalAssistant.forInference("ordinary chat"))
        assertEquals("Sara: ordinary chat",SaraPersonalAssistant.forInference("ordinary chat",true))
        assertEquals("Sara: Plan my week",SaraPersonalAssistant.forInference("Sara: Plan my week"))
    }

    @Test fun localAndChatGptRoutesShareSaraInstructionWithoutClaimingNewExecution() {
        assertFalse(LocalChatRoute.prompt("ordinary chat",emptyList(),"",false).contains(SaraPersonalAssistant.instruction))
        assertFalse(ChatGptPlanRouting.input("ordinary chat",emptyList(),"",false,"adaptive").toString()
            .contains(SaraPersonalAssistant.instruction))
        assertTrue(ChatGptPlanRouting.input("ordinary chat",emptyList(),"",false,"adaptive",sara=true).toString()
            .contains(SaraPersonalAssistant.instruction))
        val prompt=LocalChatRoute.prompt("Sara: Plan my week",emptyList(),"",false)
        assertTrue(prompt.contains(SaraPersonalAssistant.instruction))
        assertTrue(prompt.endsWith("Soalan terakhir:\nPlan my week"))
        assertTrue(SaraPersonalAssistant.instruction.contains("Do not claim to create reminders"))
        val plan=ChatGptPlanRouting.input("Sara: Plan my week",emptyList(),"",false,"adaptive").toString()
        assertTrue(plan.contains(SaraPersonalAssistant.instruction))
    }

    @Test fun saraResearchUsesExistingAuthorizedWebAndNativeResearchRoutes() {
        val visibleRequest = "Sara: Deep Research about renewable grid storage"
        val request = SaraPersonalAssistant.request(visibleRequest)
        val model = "gpt-6.2-sol"
        assertTrue(ChatGptPlanRouting.publicWeb(request, model))
        val plan = ChatGptPlanRouting.input(visibleRequest, emptyList(), "", false, "adaptive", web = true, model = model).toString()
        assertTrue(plan.contains(SaraPersonalAssistant.instruction))

        val explicitNativeRequest = SaraPersonalAssistant.request("Sara: /agent deep research about renewable grid storage")
        assertEquals(NativeToolRouter.Tool.RESEARCH,
            NativeRuntimePlanner.autonomousObservation(explicitNativeRequest)?.requests?.singleOrNull()?.tool)
    }

    @Test fun saraCommandContentIsRecognizedByExistingTaskAndConnectorOwners() {
        val queue=SaraPersonalAssistant.request(SaraPersonalAssistant.route("/sara /agent queue status")!!)
        assertTrue(AutonomousCore.isRequest(queue))
        assertTrue(AutonomousTaskQueue.isControl(queue))

        val native=SaraPersonalAssistant.request(SaraPersonalAssistant.route("/sara export attached text as pdf")!!)
        assertTrue(NativeExecutionIntent.matches(native))

        val connector=SaraPersonalAssistant.request(SaraPersonalAssistant.route("/sara use Google Calendar to list today's events")!!)
        assertTrue(McpChatTools.explicitRequest(connector))
    }

    @Test fun saraLocalRouteUsesOnlySuppliedSharedMemoryWhenEnabled() {
        val enabled=LocalChatRoute.prompt("Sara: What language did I choose?",emptyList(),"Preferred language: English",true)
        assertTrue(enabled.contains(SaraPersonalAssistant.instruction))
        assertTrue(enabled.contains("Preferred language: English"))
        val disabled=LocalChatRoute.prompt("Sara: What language did I choose?",emptyList(),"Preferred language: English",false)
        assertTrue(disabled.contains(SaraPersonalAssistant.instruction))
        assertFalse(disabled.contains("Preferred language: English"))
    }
}
