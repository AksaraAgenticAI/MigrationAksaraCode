package my.aksara.nativeapp.feature.chat
import org.junit.Assert.*
import org.junit.Test
class WorkspaceProgressLabelTest {
    @Test fun showsOnlyValidMeasuredPercent(){
        assertEquals("Installing · 0%",workspaceProgressLabel("Installing","0"))
        assertEquals("Installing · 64%",workspaceProgressLabel("Installing","64"))
        assertEquals("Installing · 100%",workspaceProgressLabel("Installing","100"))
        for(raw in listOf(null,"idle","-1","101","unknown"))assertEquals("Installing",workspaceProgressLabel("Installing",raw))
    }
    @Test fun completedInstallDoesNotLeaveProgress(){
        val runtime=NativeRuntimeBus.Snapshot(latest=mapOf(
            "linux.install" to NativeRuntimeBus.Signal("linux.install","installed",0),
            "linux.install.progress" to NativeRuntimeBus.Signal("linux.install.progress","100",0),
            "cortex.agent.ubuntu" to NativeRuntimeBus.Signal("cortex.agent.ubuntu","idle",0),
            "cortex.ubuntu.progress" to NativeRuntimeBus.Signal("cortex.ubuntu.progress","100",0)
        ))
        assertTrue(activeWorkspaceOperations(ChatState(),runtime).isEmpty())
    }
    @Test fun aShortReasonIsShownWithoutATapAndALongOneIsNot(){
        assertEquals("Allow the camera to take a photo.",workspaceActionErrorLabel(" Allow the camera to take a photo. "))
        assertNull(workspaceActionErrorLabel(null))
        assertNull(workspaceActionErrorLabel(" "))
        assertNull(workspaceActionErrorLabel("Import failed\n at line 2"))
        assertNull(workspaceActionErrorLabel("x".repeat(81)))
    }
}
