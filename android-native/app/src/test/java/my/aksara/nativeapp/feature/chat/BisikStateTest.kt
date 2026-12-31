package my.aksara.nativeapp.feature.chat

import org.junit.Assert.assertEquals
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
}
