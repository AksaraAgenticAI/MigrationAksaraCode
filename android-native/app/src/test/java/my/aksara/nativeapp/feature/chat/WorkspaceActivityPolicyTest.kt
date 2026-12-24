package my.aksara.nativeapp.feature.chat

import my.aksara.nativeapp.core.storage.Message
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
        assertEquals(setOf("Chat","Ubuntu","Model","Research","Media","Generate Image"),activity.map{it.label}.toSet())
        assertEquals("Installing",activity.single{it.label=="Ubuntu"}.status)
        assertEquals("Downloading Model",activity.single{it.label=="Model"}.status)
    }

    @Test fun chatWorkspaceActivityCarriesOwnerElapsedStart(){
        val started = 1234L
        val operation=activeWorkspaceOperations(ChatState(busy=true,responsePhase="streaming",
            operationStartedElapsedMs=started,messages=listOf(my.aksara.nativeapp.core.storage.Message("u","user","hello"))),snapshot())
            .single()
        assertEquals(started,operation.startedAtElapsedMs)
    }

    @Test fun navigationAndDownloadExposeOnlyMeasuredProgress(){
        val active=activeWorkspaceOperations(ChatState(),snapshot(
            "today.navigation" to "active","today.navigation.guidance" to "Turn left",
            "today.navigation.progress" to "35","model.operation" to "downloading","model.progress" to "64"))
        assertEquals(35,active.single{it.label=="Navigation"}.progress?.percent)
        assertEquals(64,active.single{it.label=="Model"}.progress?.percent)
        assertNull(activeWorkspaceOperations(ChatState(),snapshot("today.navigation" to "idle","today.navigation.progress" to "35")).firstOrNull())
    }

    @Test fun researchProgressUsesTheKnownEvidenceAngleCount(){
        val research=activeWorkspaceOperations(ChatState(),snapshot("research.workspace" to "running","research.workspace.progress" to "2"))
            .single{it.label=="Research"}
        assertEquals(2*100/DeepResearchEngine.angles.size,research.progress?.percent)
        assertNull(activeWorkspaceOperations(ChatState(),snapshot("research.workspace" to "running","research.workspace.progress" to "idle"))
            .single{it.label=="Research"}.progress)
        val synthesis=activeWorkspaceOperations(ChatState(),snapshot("research.workspace" to "running","research.workspace.progress" to "3","research.workspace.phase" to "synthesizing"))
            .single{it.label=="Research"}
        assertEquals("Synthesizing Evidence",synthesis.status)
        assertNull(synthesis.progress)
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
        assertEquals("Queued",active.single{it.label=="Cortex"}.status)
        assertTrue(activeWorkspaceOperations(ChatState(),snapshot(
            "model.operation" to "idle","model.progress" to "64",
            "voice.live" to "idle","camera.operation" to "idle",
            "cortex.agent.hermes" to "ok","cortex.queue.hermes" to "idle"
        )).isEmpty())
    }

    @Test fun waitingNetworkDoesNotClaimDownloadProgress(){
        val waiting=activeWorkspaceOperations(ChatState(),snapshot("model.operation" to "waiting-network","model.progress" to "64"))
        assertEquals("Waiting for Network",waiting.single{it.label=="Model"}.status)
        val unknown=activeWorkspaceOperations(ChatState(),snapshot("model.operation" to "downloading","model.progress" to "idle"))
        assertEquals("Downloading Model",unknown.single{it.label=="Model"}.status)
    }

    @Test fun askesisCompactDownloadUsesOnlyReportedProgress(){
        fun model(state:String,percent:String)=activeWorkspaceOperations(ChatState(),snapshot(
            "model.operation" to state,"model.progress" to percent),english=true).single()
        val downloading=model("downloading","34")
        assertEquals("Askesis · 34%",downloading.compactDownloadStatus)
        assertEquals(34,downloading.progress?.percent)
        assertEquals("Downloading Askesis",model("downloading","idle").compactDownloadStatus)
        assertEquals("Verifying Askesis",model("downloading","100").compactDownloadStatus)
        assertNull(model("downloading","100").progress)
        assertEquals("Askesis · Offline",model("waiting-network","34").compactDownloadStatus)
        assertNull(model("waiting-network","34").progress)
        assertNull(model("activating","34").compactDownloadStatus)
    }

    @Test fun studioAudioAndPromptAreIndependent(){
        val active=activeWorkspaceOperations(ChatState(),snapshot("studio.generate" to "running","studio.enhance" to "running","studio.speech" to "playing"))
        assertEquals(setOf("Generate Image","Studio Prompt","Studio Audio"),active.map{it.label}.toSet())
        assertTrue(activeWorkspaceOperations(ChatState(),snapshot("studio.generate" to "idle","studio.enhance" to "idle","studio.speech" to "idle")).isEmpty())
    }

    @Test fun workOwnedByACardCarriesThatCardsLogo(){
        val active=activeWorkspaceOperations(ChatState(),snapshot("studio.generate" to "running","video.generate" to "running","studio.enhance" to "running",
            "studio.speech" to "playing","writing.export" to "running","today.navigation" to "active","media.process" to "running")).associateBy{it.label}
        for((label,module) in mapOf("Generate Image" to "studio","Generate Video" to "studio","Studio Prompt" to "studio","Studio Audio" to "studio","Typewriter" to "writing","Navigation" to "today")) {
            assertEquals(label,module,active.getValue(label).module)
            assertNotNull(label,my.aksara.nativeapp.feature.dashboard.dashboardModule(module)?.artwork)
        }
        assertEquals("studio-video",active.getValue("Generate Video").page)
        assertNull(active.getValue("Media").module)
    }

    @Test fun unknownProgressIsNeverShownAsPercentage(){
        val active=activeWorkspaceOperations(ChatState(),snapshot("model.operation" to "downloading","model.progress" to "101"))
        assertEquals("Downloading Model",active.single().status)
        assertNull(cameraActivity("unknown"))
    }

    @Test fun readingModeDoesNotDuplicateListenAndVoiceSignalsClear(){
        val active=activeWorkspaceOperations(ChatState(),snapshot(
            "reading.mode" to "active","message.listen" to "running","microphone.capture" to "running",
            "voice.notes" to "running","voice.translation" to "running"))
        assertEquals(setOf("Reading Mode","Microphone","Voice Notes","Live Translation"),active.map{it.label}.toSet())
        assertTrue(activeWorkspaceOperations(ChatState(),snapshot("reading.mode" to "idle","message.listen" to "idle",
            "microphone.capture" to "idle","voice.notes" to "idle","voice.translation" to "idle")).isEmpty())
    }
    @Test fun headlessExecutionIsNotDuplicatedByActiveChatOrSameCortexAgent(){
        val signals=snapshot("execution.headless.hermes" to "running")
        assertEquals(listOf("Chat"),activeWorkspaceOperations(ChatState(busy=true),signals).map{it.label})
        assertEquals(listOf("Cortex"),activeWorkspaceOperations(ChatState(),signals).map{it.label})
        assertEquals(listOf("Cortex"),activeWorkspaceOperations(ChatState(),snapshot(
            "execution.headless.hermes" to "running","cortex.agent.hermes" to "running")).map{it.label})
    }
    @Test fun bothEnginesShareOneCortexLifecycleEntry(){
        val active=activeWorkspaceOperations(ChatState(),snapshot(
            "cortex.agent.opencode" to "running","cortex.queue.hermes" to "queued","execution.headless.opencode" to "running"))
        assertEquals(listOf("Cortex"),active.map{it.label})
        assertEquals("Running",active.single().status)
    }
    @Test fun voiceMenuOrderIsOwnerApproved(){
        assertEquals(listOf("Microphone","Voice Chat","Voice Notes","Listening Mode","Live Translation"),voiceMenuItems.map{it.label})
        assertEquals("voice-notes-signature",voiceMenuItems[2].icon)
        org.junit.Assert.assertTrue(my.aksara.nativeapp.core.design.isKnownAksaraIcon(voiceMenuItems[2].icon))
    }

    @Test fun chatGptTrialShowsOnlyRealActiveStages(){
        for(phase in listOf("signing-in","verifying","models","testing","disconnecting")){
            val activity=activeWorkspaceOperations(ChatState(),snapshot("chatgpt.plan" to phase))
            assertEquals("ChatGPT (Codex)",activity.single().label)
        }
        assertTrue(activeWorkspaceOperations(ChatState(),snapshot("chatgpt.plan" to "idle")).isEmpty())
    }

    @Test fun idleDreamingAppearsOnlyWhileWorkIsReported(){
        val chat=ChatState(memoryEnabled=true)
        val running=snapshot("dreaming.memory" to "running")
        assertEquals("Dreaming Memory is working...",activeWorkspaceOperations(chat,running,english=true).single().status)
        assertTrue(activeWorkspaceOperations(chat.copy(memoryEnabled=false),running).isEmpty())
        assertTrue(activeWorkspaceOperations(chat,snapshot("dreaming.memory" to "idle")).isEmpty())
        assertEquals("Chat",activeWorkspaceOperations(chat.copy(busy=true),running).single().label)
    }

    @Test fun connectorProgressUsesCurrentChatAndSeparateConfigurationState(){
        val queued=ChatState(busy=true,responsePhase="native_tool",executionTools=mapOf("mcp.disclosure" to "queued"))
        assertEquals("Awaiting Data Approval",mcpWorkspaceStatus(queued.executionTools,true))
        assertEquals("Running Connector Tool",mcpWorkspaceStatus(mapOf("mcp.connector-github.lookup" to "running"),true))
        assertNull(mcpWorkspaceStatus(mapOf("mcp.discovery" to "returned"),true))
        val active=activeWorkspaceOperations(queued,snapshot("connector.configuration" to "authorizing"),english=true)
        assertEquals(listOf(WorkspaceActivity("Chat","Awaiting Data Approval"),WorkspaceActivity("Connector","Authorizing Connector")),active)
        assertTrue(activeWorkspaceOperations(ChatState(),snapshot("connector.configuration" to "idle")).isEmpty())
    }

    @Test fun generateVideoIslandShowsOnlyRealProgress(){
        val indeterminate=activeWorkspaceOperations(ChatState(),snapshot("video.generate" to "running","video.generate.progress" to "idle","video.generate.phase" to "running")).single()
        assertEquals("Generate Video",indeterminate.label)
        assertEquals("Generating Video",indeterminate.status)
        assertNull(indeterminate.progress)
        val download=activeWorkspaceOperations(ChatState(),snapshot("video.generate" to "running","video.generate.progress" to "42","video.generate.phase" to "downloading")).single()
        assertEquals("Downloading Video",download.status)
        assertEquals(UnifiedNotificationEngine.Progress(42,100),download.progress)
        assertTrue(activeWorkspaceOperations(ChatState(),snapshot("video.generate" to "idle")).isEmpty())
    }
}
