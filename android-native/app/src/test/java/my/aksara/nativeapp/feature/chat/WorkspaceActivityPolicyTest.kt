package my.aksara.nativeapp.feature.chat

import my.aksara.nativeapp.core.storage.Message
import org.junit.Assert.*
import org.junit.Test

class WorkspaceActivityPolicyTest {
    @Test fun compactActivityRemovesOnlyRedundantSaraIdentityProse(){
        assertEquals("Running native tools",workspaceActivityStatus("Sara Personal Assistant · Running native tools"))
        assertEquals("Speaking",workspaceActivityStatus("Sara: Speaking"))
        assertEquals("Researching Sources",workspaceActivityStatus("Researching Sources"))
        val sara=WorkspaceActivity("Chat","Running native tools",UnifiedNotificationEngine.Identity.SARA)
        assertEquals("Sara",workspaceActivityTitle(sara))
    }
    @Test fun saraIslandMotionOnlyReflectsActualRuntimeStatus(){
        assertEquals(SaraMotionState.CURIOUS,saraIslandMotionState("Discovering Tools"))
        assertEquals(SaraMotionState.LISTENING,saraIslandMotionState("Listening"))
        assertEquals(SaraMotionState.THINKING,saraIslandMotionState("Preparing context"))
        assertEquals(SaraMotionState.WORKING,saraIslandMotionState("Researching Sources"))
        assertEquals(SaraMotionState.SPEAKING,saraIslandMotionState("Speaking"))
        assertEquals(SaraMotionState.IDLE,saraIslandMotionState("unknown"))
    }

    private fun snapshot(vararg entries:Pair<String,String>)=NativeRuntimeBus.Snapshot(
        latest=entries.associate{(id,status)->id to NativeRuntimeBus.Signal(id,status,0)}
    )

    @Test fun toolCatalogueUsesActualOwnerStateAndApproval(){
        val request=ChatState(busy=true,responsePhase="native_tool",saraTurn=true)
        fun status(tools:Map<String,String>,approval:Boolean=false)=activeWorkspaceOperations(request.copy(executionTools=tools),snapshot(),approvalPending=approval).single().saraStatusId
        assertNull(status(emptyMap()))
        assertEquals("sara.di.tool_execution.queued",status(mapOf("mcp.lookup" to "queued")))
        assertEquals("sara.di.tool_execution.running",status(mapOf("mcp.lookup" to "running")))
        assertNull(status(mapOf("mcp.disclosure" to "queued")))
        assertEquals("sara.di.permission.approval",status(emptyMap(),true))
        assertEquals(SaraMotionState.INTERRUPTED,saraIslandMotionState("Voice paused"))
        assertEquals(SaraMotionState.INTERRUPTED,saraIslandMotionState("Suara dijeda"))
    }

    @Test fun semanticAutonomousStagesRequireActualCurrentOwnerReceipts(){
        fun status(vararg tools:Pair<String,String>)=SaraContentCatalog.chatStatusId("native_tool",false,mapOf(*tools))
        assertEquals("sara.di.offline.needed",status("autonomous.queue.network" to "running"))
        assertNull(status("autonomous.queue.network" to "returned"))
        for((key,id) in mapOf(
            "autonomous.project.compare" to "thinking.compare","autonomous.project.validate" to "thinking.check",
            "autonomous.project.revise" to "planning.revise","mcp.scope" to "intent.scope",
            "research.dates" to "web_search.check","autonomous.native.audio" to "audio.export"
        )){
            assertEquals("sara.di."+id,status(key to "running"))
            for(terminal in listOf("idle","returned","unavailable","cancelled"))assertNull(status(key to terminal))
        }
        assertEquals("sara.di.autonomous.step",status("autonomous.project.step.a" to "running"))
        assertEquals("sara.di.autonomous.queued",status("autonomous.project.step.a" to "queued"))
        assertEquals("sara.di.planning.outline",status("autonomous.project.plan" to "running"))
        assertEquals("sara.di.research.review",status("autonomous.research" to "running"))
        assertEquals("sara.di.tool_execution.queued",status("autonomous.plan" to "queued"))
        assertNull(status("autonomous.project.step.a" to "returned"))
        assertNull(SaraContentCatalog.chatStatusId("streaming",false,mapOf("autonomous.research" to "running")))
        assertEquals("sara.di.permission.approval",SaraContentCatalog.chatStatusId("native_tool",true,mapOf("autonomous.research" to "running")))
    }
    @Test fun recoveryCopyDoesNotClaimCancellationOrSuccessfulRecovery(){
        assertEquals("sara.di.errors.timeout",SaraContentCatalog.recoveryStatusId("timeout"))
        assertEquals("sara.di.errors.generic",SaraContentCatalog.recoveryStatusId("backend"))
        assertEquals("sara.di.errors.unavailable",SaraContentCatalog.recoveryStatusId("provider_unavailable"))
        assertNull(SaraContentCatalog.recoveryStatusId("cancelled"))
        assertNull(SaraContentCatalog.recoveryStatusId(null))
        assertEquals("sara.di.recovery.active",SaraContentCatalog.voiceStatusId("reconnecting"))
        assertNull(SaraContentCatalog.voiceStatusId("connecting"))
    }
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

    @Test fun saraWorkspaceActivityCarriesOwnerElapsedStart(){
        val started = 1234L
        val operation=activeWorkspaceOperations(ChatState(busy=true,responsePhase="streaming",
            operationStartedElapsedMs=started,saraTurn=true,messages=listOf(my.aksara.nativeapp.core.storage.Message("u","user","hello"))),snapshot())
            .single()
        assertEquals(UnifiedNotificationEngine.Identity.SARA,operation.identity)
        assertEquals(started,operation.startedAtElapsedMs)
    }

    @Test fun saraAndCortexKeepTheirActivityIdentityOnTheSharedLifecycle(){
        val sara=ChatState(busy=true,responsePhase="streaming",saraTurn=true,messages=listOf(Message("u","user","plan tomorrow")))
        val activity=activeWorkspaceOperations(sara,snapshot("voice.live" to "listening"))
        assertEquals(UnifiedNotificationEngine.Identity.SARA,activity.first().identity)
        assertEquals("Chat",activity.first().label)
        val cortex=activeWorkspaceOperations(ChatState(busy=true,responsePhase="streaming"),snapshot())
        val expectedCortexIdentity=if(my.aksara.nativeapp.BuildConfig.CORTEX_PREVIEW)
            UnifiedNotificationEngine.Identity.CORTEX else UnifiedNotificationEngine.Identity.AKSARA
        assertEquals(expectedCortexIdentity,cortex.first().identity)
        assertNotEquals(UnifiedNotificationEngine.Identity.SARA,cortex.first().identity)
    }

    @Test fun gentleStatusRequiresAdmittedSaraIdentityAndMatchingOwnerState(){
        val request=ChatState(busy=true,responsePhase="recall",saraTurn=true)
        assertEquals("sara.di.memory_retrieval.search",activeWorkspaceOperations(request,snapshot()).single().saraStatusId)
        assertNull(activeWorkspaceOperations(request.copy(saraTurn=false),snapshot()).single().saraStatusId)
        assertNull(activeWorkspaceOperations(request.copy(responsePhase="streaming"),snapshot()).single().saraStatusId)
        val voice=activeWorkspaceOperations(ChatState(),snapshot("voice.live" to "listening","voice.live.personality" to "sara")).single()
        assertEquals("sara.di.voice.listen",voice.saraStatusId)
        assertEquals("Listening",voice.status)
        assertNull(activeWorkspaceOperations(ChatState(),snapshot("voice.live" to "active","voice.live.personality" to "sara")).single().saraStatusId)
        assertNull(activeWorkspaceOperations(ChatState(),snapshot("voice.live" to "listening","voice.live.personality" to "default")).single().saraStatusId)
        assertEquals("Saya mahu bercerita tentang: Minat.",saraTopicDraft("Minat",false))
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
        assertEquals("Queued",active.single{it.label=="Hermes"}.status)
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
        assertEquals(setOf("Studio","Studio Prompt","Studio Audio"),active.map{it.label}.toSet())
        assertTrue(activeWorkspaceOperations(ChatState(),snapshot("studio.generate" to "idle","studio.enhance" to "idle","studio.speech" to "idle")).isEmpty())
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
        assertEquals(listOf("Hermes"),activeWorkspaceOperations(ChatState(),signals).map{it.label})
        assertEquals(listOf("Hermes"),activeWorkspaceOperations(ChatState(),snapshot(
            "execution.headless.hermes" to "running","cortex.agent.hermes" to "running")).map{it.label})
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
}
