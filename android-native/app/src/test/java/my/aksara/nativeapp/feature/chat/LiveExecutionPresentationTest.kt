package my.aksara.nativeapp.feature.chat

import org.junit.Assert.*
import org.junit.Test

class LiveExecutionPresentationTest {
    @Test fun sharedTimerUsesRealOwnerStartAndHandlesLongOperations(){
        assertNull(workspaceElapsedText(null,1000L))
        assertNull(workspaceElapsedText(0L,1000L))
        assertEquals("00:00",workspaceElapsedText(2000L,1000L))
        assertEquals("00:25",workspaceElapsedText(1000L,26999L))
        assertEquals("01:00",workspaceElapsedText(1000L,61000L))
        assertEquals("10:00:00",workspaceElapsedText(1L,36000001L))
    }
    @Test fun idleIsNotWaitingAndUnknownIsNotInventedProgress(){
        assertNull(liveExecutionStatusLabel("idle",true))
        assertEquals("Waiting",liveExecutionStatusLabel("queued",true))
        assertEquals("Status unavailable",liveExecutionStatusLabel("unknown",true))
        assertEquals("Result received",liveExecutionStatusLabel("returned",true))
        assertEquals(listOf("mcp.public-exa.web_search_exa","native_calculator"),
            liveExecutionTools(linkedMapOf("mcp.scope" to "idle","native_calculator" to "returned","mcp.public-exa.web_search_exa" to "running")).map{it.key})
    }
    @Test fun connectorNamesUseKnownCatalogueOrActualRegistration(){
        assertEquals(LiveToolPresentation("MCP","Preparing tools","network"),liveMcpPresentation("mcp.scope",null,true))
        assertEquals(LiveToolPresentation("Exa","Web search","search"),liveMcpPresentation("mcp.public-exa.web_search_exa",null,true))
        assertEquals("GitHub",liveMcpPresentation("mcp.connector-github.fetch_file",null,true)?.title)
        assertEquals(LiveToolPresentation("My registered server","Read document","network"),
            liveMcpPresentation("mcp.custom-server.read_document","My registered server" to "read_document",true))
        assertEquals("Fetch PDF via API",liveMcpPresentation("mcp.custom-server.fetch_pdf_via_api",null,true)?.subtitle)
        assertNull(liveMcpPresentation("native_calculator",null,true))
    }
    @Test fun dreamingRowReflectsCurrentOwnerSynthesisOnly(){
        val busy=ChatState(busy=true,memoryEnabled=true)
        assertNull(liveDreamingStatus(busy,true))
        val queued=busy.copy(dreamingExecutionStatus="queued")
        assertEquals("Waiting",liveDreamingStatus(queued,true))
        assertEquals("Processing",liveDreamingStatus(queued.copy(dreamingExecutionStatus="running"),true))
        assertEquals("Completed",liveDreamingStatus(queued.copy(dreamingExecutionStatus="completed"),true))
        assertEquals("Deferred",liveDreamingStatus(queued.copy(dreamingExecutionStatus="deferred"),true))
        assertEquals("Cancelled",liveDreamingStatus(queued.copy(dreamingExecutionStatus="cancelled"),true))
        assertNull(liveDreamingStatus(queued.copy(busy=false),true))
        assertNull(liveDreamingStatus(queued.copy(memoryEnabled=false),true))
    }
    @Test fun actualChatPhaseTakesPrecedenceOverPastToolEntries(){
        val state=ChatState(busy=true,responsePhase="native_tool",executionTools=mapOf("mcp.scope" to "running"))
        assertEquals("Preparing Tools",chatOperationStatus(state,true))
        assertEquals("Dreaming Memory is working...",chatOperationStatus(state.copy(responsePhase="dreaming_memory"),true))
        assertEquals("Generating response",chatOperationStatus(state.copy(responsePhase="streaming"),true))
    }
}
