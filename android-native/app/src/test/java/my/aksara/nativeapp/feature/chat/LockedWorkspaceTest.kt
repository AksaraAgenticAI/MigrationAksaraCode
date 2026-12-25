package my.aksara.nativeapp.feature.chat

import org.junit.Assert.*
import org.junit.Test

class LockedWorkspaceTest {
    @Test fun developerNameIsLanguageIndependent() {
        assertEquals("Developer",localDisplayName(""))
        assertEquals("Developer",localDisplayName("   "))
        assertEquals("Guest",localDisplayName(" Guest ")) // Explicitly saved names stay unchanged.
        assertEquals("Aksara",localDisplayName(" Aksara "))
        assertEquals(64,localDisplayName("x".repeat(100)).length)
    }
    @Test fun noActivityForIdleOrCompletedWork() {
        val runtime=NativeRuntimeBus.Snapshot(latest=mapOf(
            "cortex.agent.opencode" to NativeRuntimeBus.Signal("cortex.agent.opencode","ok",1),
            "cortex.agent.opencode" to NativeRuntimeBus.Signal("cortex.agent.opencode","idle",1)))
        assertTrue(activeWorkspaceOperations(ChatState(),runtime).isEmpty())
    }
    @Test fun activeOperationsUseActualLifecycle() {
        val runtime=NativeRuntimeBus.Snapshot(latest=mapOf(
            "cortex.agent.opencode" to NativeRuntimeBus.Signal("cortex.agent.opencode","running",1)))
        val active=activeWorkspaceOperations(ChatState(busy=true,responsePhase="streaming"),runtime)
        assertEquals(listOf("Chat","Cortex"),active.map{it.label})
        assertEquals("Running",active.last().status)
    }
    @Test fun leavingLinuxClearsStaleSlotRequests() {
        val nav=WorkspaceNavigation{}
        nav.linux("opencode");nav.chat()
        assertNull(nav.requestedSlot)
        nav.linux("opencode");nav.today()
        assertNull(nav.requestedSlot)
    }
    @Test fun routeSelectionNeverRunsCommands() {
        val pages=mutableListOf<Int>()
        val nav=WorkspaceNavigation{pages.add(it)}
        nav.today();nav.chat();nav.linux("opencode")
        assertEquals(listOf(0,1,2),pages)
        assertEquals("opencode",nav.requestedSlot)
        nav.consumeSlot()
        assertNull(nav.requestedSlot)
    }
}
