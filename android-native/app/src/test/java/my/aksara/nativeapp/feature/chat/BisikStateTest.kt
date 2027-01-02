package my.aksara.nativeapp.feature.chat

import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BisikStateTest {
    @Test fun usesActivityRatherThanAmbientMessageContents() {
        assertEquals("Idle", bisikState(null, null))
        assertEquals("Ambient", bisikState(WorkspaceActivity("Ambient", "Speaking"), null))
        assertEquals("Dreaming", bisikState(WorkspaceActivity("Dreaming Memory", "Mengingat", thought=ThoughtState.REMEMBERING), null))
        assertEquals("Searching", bisikState(WorkspaceActivity("Chat", "Mencari", thought=ThoughtState.SEARCHING), null))
        assertEquals("Speaking", bisikState(WorkspaceActivity("Voice", "Speaking"), null))
        assertEquals("Translating", bisikState(WorkspaceActivity("Live Translation", ""), null))
    }

    @Test fun recoveryIsNotCompletion() {
        val recovery = WorkspaceActivity("Recovery", "Stopped")
        assertEquals("Cancelled", bisikState(recovery, "cancelled"))
        assertEquals("Error", bisikState(recovery, "transport"))
        assertEquals("Completed", bisikState(WorkspaceActivity("Chat", "Done", finished=true), null))
    }

    private fun clips(clip: String, laptop: Boolean = false, greet: Boolean = false, many: Int = 6) = bisikPlan(clip, laptop, greet, Random(1)).take(many).toList()

    @Test fun workBeginsOnceAndThenGoesRound() {
        assertEquals(listOf(BisikStep("ReadingIn"), BisikStep("Reading", true)), clips("Reading"))
        assertEquals(listOf(BisikStep("Open"), BisikStep("Typing", true)), clips("Working"))
    }

    @Test fun theLaptopIsPutAwayUnlessSomethingWentWrong() {
        assertEquals("Close", clips("Completed", laptop = true).first().clip)
        assertEquals("Error", clips("Error", laptop = true).first().clip)
        assertEquals("Cancelled", clips("Cancelled", laptop = true).first().clip)
    }

    @Test fun aReactionEndsInARestThatChanges() {
        val plan = clips("Completed", many = 40).map { it.clip }
        assertEquals("Completed", plan.first())
        assertEquals(setOf("Idle", "IdleStretch", "IdlePlay"), plan.drop(1).toSet())
        assertTrue(plan.zipWithNext().none { (a, b) -> a == b })
        assertEquals("Greeting", clips("Idle", greet = true).first().clip)
        assertEquals("Idle", clips("Idle").first().clip)
    }
}
