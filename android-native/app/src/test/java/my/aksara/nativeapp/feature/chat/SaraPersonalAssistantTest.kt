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
    }

    @Test fun localAndChatGptRoutesShareSaraInstructionWithoutClaimingNewExecution() {
        val prompt=LocalChatRoute.prompt("Sara: Plan my week",emptyList(),"",false)
        assertTrue(prompt.contains(SaraPersonalAssistant.instruction))
        assertTrue(prompt.endsWith("Soalan terakhir:\nPlan my week"))
        assertTrue(SaraPersonalAssistant.instruction.contains("Do not claim to create reminders"))
        val plan=ChatGptPlanRouting.input("Sara: Plan my week",emptyList(),"",false,"adaptive").toString()
        assertTrue(plan.contains(SaraPersonalAssistant.instruction))
    }

    @Test fun saraResearchShortcutReusesTheExistingDeepResearchPlanner() {
        val request = SaraPersonalAssistant.request("Sara: Deep Research about renewable grid storage")
        assertEquals(NativeToolRouter.Tool.RESEARCH,
            NativeRuntimePlanner.autonomousObservation(request)?.requests?.singleOrNull()?.tool)
    }
}
