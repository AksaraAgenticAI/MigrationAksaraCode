package my.aksara.nativeapp.feature.chat

import org.junit.Assert.*
import org.junit.Test

class WorkspaceActivityPolicyTest {
    private fun snapshot(vararg entries:Pair<String,String>)=NativeRuntimeBus.Snapshot(
        latest=entries.associate{(id,status)->id to NativeRuntimeBus.Signal(id,status,0)}
    )

    @Test fun idleAndCompletedSignalsDoNotCreateIsland(){
        assertTrue(activeWorkspaceOperations(ChatState(),snapshot(
            "cortex.agent.ubuntu" to "idle","model.operation" to "idle",
            "research.workspace" to "ok","media.process" to "cancelled","studio.generate" to "idle"
        )).isEmpty())
    }

    @Test fun concurrentRealOperationsAreRetained(){
        val activity=activeWorkspaceOperations(ChatState(busy=true,responsePhase="streaming"),snapshot(
            "cortex.agent.ubuntu" to "installing","model.operation" to "downloading",
            "research.workspace" to "running","media.process" to "running","studio.generate" to "running"
        ))
        assertEquals(setOf("Chat","Ubuntu","Model","Research","Media","Studio"),activity.map{it.label}.toSet())
        assertEquals("Installing",activity.single{it.label=="Ubuntu"}.status)
        assertEquals("Downloading Model",activity.single{it.label=="Model"}.status)
    }

    @Test fun voiceMenuOrderIsOwnerApproved(){
        assertEquals(listOf("Microphone","Voice Chat","Voice Notes","Listening Mode","Live Translation"),voiceMenuItems.map{it.label})
    }
}
