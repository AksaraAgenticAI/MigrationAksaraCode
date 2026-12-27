package my.aksara.nativeapp.core.linux

import org.junit.Assert.*
import org.junit.Test

class CortexSessionCheckpointTest {
    @Test fun recoveryRetainsIdentityWithoutReplayingWork() {
        val old=CortexNativeState(workspace="project",mode="build",model="provider/model",provider="custom",session="ses_123",
            status="Running",prompt="PRIVATE PROMPT",answer="PRIVATE ANSWER",logs=listOf("PRIVATE LOG"),pending=CortexNativeRequest("run","PRIVATE REQUEST"))
        val encoded=CortexSessionCheckpoint.encode(old,true)
        assertFalse(encoded.contains("PRIVATE"))
        val restored=CortexSessionCheckpoint.decode(encoded)!!
        assertEquals("project",restored.workspace);assertEquals("ses_123",restored.session)
        assertEquals("Interrupted",restored.status);assertEquals("build",restored.mode)
        assertTrue(restored.prompt.isEmpty());assertTrue(restored.answer.isEmpty());assertTrue(restored.logs.isEmpty())
        assertNull(restored.pending)
        assertEquals("Idle",CortexSessionCheckpoint.decode(CortexSessionCheckpoint.encode(old,false))!!.status)
    }
    @Test fun interruptionSurvivesASecondColdStartAndMetadataChange() {
        val restored=CortexSessionCheckpoint.decode(CortexSessionCheckpoint.encode(CortexNativeState(status="Running",session="ses_123"),true))!!
        val rewritten=CortexSessionCheckpoint.encode(restored.copy(model="new/model"),CortexSessionCheckpoint.needsRecovery(restored.status))
        assertEquals("Interrupted",CortexSessionCheckpoint.decode(rewritten)!!.status)
        assertTrue(CortexSessionCheckpoint.needsRecovery("Outcome Unknown"))
        assertFalse(CortexSessionCheckpoint.needsRecovery("Completed"))
    }
    @Test fun oldPlanDefaultsMigrateOnceButNewExplicitPlanSurvives() {
        assertEquals("build",CortexSessionCheckpoint.decode("""{"mode":"plan","session":"ses_abc"}""")!!.mode)
        val explicit=CortexNativeState(mode="plan")
        assertEquals("plan",CortexSessionCheckpoint.decode(CortexSessionCheckpoint.encode(explicit,false))!!.mode)
    }
    @Test fun changingExecutionContextInvalidatesOldVerification() {
        val state=CortexNativeState(workspace="project",mode="plan",model="provider/model",provider="provider",session="session",
            status="Verified",operation="test",answer="AKSARA_OK",exit=0)
        assertEquals("Verified",state.configured("project","plan","provider/model","provider","session").status)
        for(changed in listOf(
            state.configured("other","plan","provider/model","provider","session"),
            state.configured("project","build","provider/model","provider","session"),
            state.configured("project","plan","provider/new-model","provider","session"),
            state.configured("project","plan","provider/model","new-provider","session"),
            state.configured("project","plan","provider/model","provider","other-session"))) {
            assertEquals("Idle",changed.status);assertTrue(changed.answer.isEmpty());assertNull(changed.exit)
        }
        assertEquals("",state.configured("other","plan","provider/model","provider","session").session)
        assertEquals("",state.configured("project","plan","provider/new-model","provider","session").session)
        assertEquals("",state.configured("project","plan","provider/model","new-provider","session").session)
    }
    @Test fun damagedOrUnsafeMetadataCannotSelectAnotherDirectory() {
        assertNull(CortexSessionCheckpoint.decode("not json"))
        assertNull(CortexSessionCheckpoint.decode("""{"workspace":"../escape"}"""))
        assertNull(CortexSessionCheckpoint.decode("""{"workspace":"safe","model":"--flag; shell"}"""))
        assertNull(CortexSessionCheckpoint.decode("""{"session":"../bad"}"""))
    }
    @Test fun nativeQueueRoundtripAndRecoveryNeverReplayStartedTask() {
        val state=CortexNativeState(workspace="project",model="provider/model",provider="provider")
        val queue=CortexNativeQueue.create(state,"first task\nsecond task\nthird task").mark(0,"Completed",setOf("pdf")).mark(1,"Running")
        val restored=CortexNativeQueue.decode(queue.encode()).recover()
        assertEquals(listOf("Completed","Interrupted","Queued"),restored.tasks.map{it.state})
        assertEquals(listOf(setOf("pdf"),emptySet(),emptySet()),restored.tasks.map{it.unseen})
        assertEquals(2,restored.next())
        assertTrue(restored.matches(state))
        assertFalse(restored.matches(state.copy(workspace="other")))
        assertFalse(restored.matches(state.copy(model="another/model")))
        assertThrows(IllegalArgumentException::class.java){CortexNativeQueue.create(state,(1..13).joinToString("\n"){"task "+it})}
    }
}
