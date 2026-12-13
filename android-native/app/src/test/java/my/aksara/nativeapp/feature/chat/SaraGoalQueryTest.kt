package my.aksara.nativeapp.feature.chat

import my.aksara.nativeapp.core.storage.PersonalGoal
import org.junit.Assert.*
import org.junit.Test

class SaraGoalQueryTest {
    private val goal=PersonalGoal("fixture","Write a poem",100,"owner note","2026-12-14",1L,1L)
    @Test fun exactReadOnlyAdmission(){
        assertTrue(SaraGoalQuery.matches("Show my goals?"))
        assertTrue(SaraGoalQuery.matches("status matlamat saya"))
        assertFalse(SaraGoalQuery.matches("delete my goals"))
        assertFalse(SaraGoalQuery.matches("send my goals to a connector"))
    }
    @Test fun unavailableMemoryNeverReturnsPrivateRecords(){
        val result=SaraGoalQuery.render("show my goals",false,listOf(goal))
        assertFalse(result.contains(goal.title))
        assertFalse(result.contains(goal.evidence))
    }
    @Test fun completionIsOwnerEvidenceNotExternalVerification(){
        val result=SaraGoalQuery.render("show my goals",true,listOf(goal))
        assertTrue(result.contains("100%"))
        assertTrue(result.contains("not independently verified"))
        assertFalse(result.contains(goal.evidence))
    }
    @Test fun explicitIdentityNeverMatchesAnAction(){
        assertTrue(SaraPersonalAssistant.identityQuestion("Siapa awak?"))
        assertFalse(SaraPersonalAssistant.identityQuestion("who are you and send my email"))
    }
}
