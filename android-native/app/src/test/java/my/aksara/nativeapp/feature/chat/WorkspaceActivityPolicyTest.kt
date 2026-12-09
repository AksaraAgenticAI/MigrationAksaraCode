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

    @Test fun realProgressAndCameraStateHaveNoIdleResidue(){
        val active=activeWorkspaceOperations(ChatState(),snapshot(
            "model.operation" to "downloading","model.progress" to "64",
            "voice.live" to "speaking","camera.operation" to "recording",
            "cortex.agent.hermes" to "ok","cortex.queue.hermes" to "queued"
        ))
        assertEquals("Downloading Model · 64%",active.single{it.label=="Model"}.status)
        assertEquals("Speaking",active.single{it.label=="Voice"}.status)
        assertEquals("Recording Video",active.single{it.label=="Camera"}.status)
        assertEquals("Queued",active.single{it.label=="Hermes"}.status)
        assertTrue(activeWorkspaceOperations(ChatState(),snapshot(
            "model.operation" to "idle","model.progress" to "64",
            "voice.live" to "idle","camera.operation" to "idle",
            "cortex.agent.hermes" to "ok","cortex.queue.hermes" to "idle"
        )).isEmpty())
    }

    @Test fun studioAudioAndPromptAreIndependent(){
        val active=activeWorkspaceOperations(ChatState(),snapshot("studio.generate" to "running","studio.enhance" to "running","studio.speech" to "playing"))
        assertEquals(setOf("Studio","Studio Prompt","Studio Audio"),active.map{it.label}.toSet())
        assertTrue(activeWorkspaceOperations(ChatState(),snapshot("studio.generate" to "idle","studio.enhance" to "idle","studio.speech" to "idle")).isEmpty())
    }

    @Test fun unknownProgressIsNeverShownAsPercentage(){
        val active=activeWorkspaceOperations(ChatState(),snapshot("model.operation" to "downloading","model.progress" to "101"))
        assertEquals("Downloading Model",active.single().status)
        assertNull(cameraActivity("unknown"))
    }

    @Test fun voiceMenuOrderIsOwnerApproved(){
        assertEquals(listOf("Microphone","Voice Chat","Voice Notes","Listening Mode","Live Translation"),voiceMenuItems.map{it.label})
    }

    @Test fun chatGptTrialShowsOnlyRealActiveStages(){
        for(phase in listOf("signing-in","verifying","models","testing","disconnecting")){
            val activity=activeWorkspaceOperations(ChatState(),snapshot("chatgpt.plan" to phase))
            assertEquals("ChatGPT Plus",activity.single().label)
        }
        assertTrue(activeWorkspaceOperations(ChatState(),snapshot("chatgpt.plan" to "idle")).isEmpty())
    }
}
