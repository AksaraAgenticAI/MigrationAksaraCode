package my.aksara.nativeapp.feature.chat

import java.io.File
import kotlin.random.Random
import org.json.JSONObject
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
        val plan = clips("Completed", many = 160).map { it.clip }
        assertEquals("Completed", plan.first())
        assertEquals(BISIK_PASTIMES.flatten().toSet() + "Idle", plan.drop(1).toSet())
        assertTrue(plan.zipWithNext().none { (a, b) -> a == b })
        assertEquals("Greeting", clips("Idle", greet = true).first().clip)
        assertEquals("Idle", clips("Idle").first().clip)
    }

    @Test fun noPastimeComesTwiceInARow() {
        for (seed in 1..20) {
            val plan = bisikPlan("Idle", laptop = false, greet = false, Random(seed)).take(200).map { it.clip }.toList()
            assertTrue(plan.filterIndexed { i, _ -> i % 2 == 0 }.all { it == "Idle" })
            val pastimes = plan.filterIndexed { i, _ -> i % 2 == 1 }
            assertEquals(BISIK_PASTIMES.flatten().toSet(), pastimes.toSet())
            // His first pastimes are still every second thing he does, each of them equally often.
            for (first in listOf("IdleStretch", "IdlePlay")) assertEquals(first, 25, pastimes.count { it == first })
            assertTrue(pastimes.zipWithNext().none { (a, b) -> a == b })
        }
    }

    private fun folder() = listOf("src/main/assets/bisik", "app/src/main/assets/bisik").map(::File).first { it.isDirectory }

    @Test fun everyClipOfARestIsPackaged() {
        val folder = folder()
        val lengths = JSONObject(File(folder, "clips.json").readText())
        for (clip in BISIK_PASTIMES.flatten() + "Idle") {
            assertTrue(clip, File(folder, "$clip.webp").length() > 0)
            assertTrue(clip, lengths.getInt(clip) > 0)
        }
    }

    @Test fun everyEarlierPerformanceCanStillBeSeen() {
        val earlier = setOf("Idle", "IdleStretch", "IdlePlay", "Ambient", "Greeting", "Completed", "Error", "Cancelled", "Remembering", "Open", "Typing", "Close",
            "Thinking", "ThinkingIn", "Waiting", "WaitingIn", "Reading", "ReadingIn", "Writing", "WritingIn", "Searching", "SearchingIn", "Listening", "ListeningIn",
            "Speaking", "SpeakingIn", "Translating", "TranslatingIn", "Dreaming", "DreamingIn", "Sleeping", "SleepingIn")
        val routes = JSONObject(File(folder(), "states.json").readText())
        val seen = routes.keys().asSequence().map(routes::getString).toSet().flatMap { route ->
            listOf(false, true).flatMap { laptop -> bisikPlan(route, laptop, greet = true, Random(3)).take(60).map { it.clip }.toList() }
        }.toSet()
        assertEquals(emptySet<String>(), earlier - seen)
    }
}
