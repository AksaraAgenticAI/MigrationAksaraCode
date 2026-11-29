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
    @Test fun damagedOrUnsafeMetadataCannotSelectAnotherDirectory() {
        assertNull(CortexSessionCheckpoint.decode("not json"))
        assertNull(CortexSessionCheckpoint.decode("""{"workspace":"../escape"}"""))
        assertNull(CortexSessionCheckpoint.decode("""{"workspace":"safe","model":"--flag; shell"}"""))
        assertNull(CortexSessionCheckpoint.decode("""{"session":"../bad"}"""))
    }
}
