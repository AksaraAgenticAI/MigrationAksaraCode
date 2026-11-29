package my.aksara.nativeapp.core.linux

import org.junit.Assert.*
import org.junit.Test

class CortexNativeAgentEngineTest {
    @Test fun installEventsAreAllowlisted() {
        assertEquals("download",CortexNativeAgentEngine.parse("opencode","@AKSARA_STAGE\tdownload\tcompleted")?.label)
        assertNull(CortexNativeAgentEngine.parse("opencode","@AKSARA_STAGE\tfake\tcompleted"))
        assertNull(CortexNativeAgentEngine.parse("hermes","@AKSARA_STAGE\tlauncher\tinvented"))
    }
    @Test fun hermesUsesActualResultAndSession() {
        val start=CortexNativeAgentEngine.parse("hermes","""{"type":"system","subtype":"init","session_id":"abc-123","model":"example"}""")
        assertEquals("abc-123",start?.session)
        val text=CortexNativeAgentEngine.parse("hermes","""{"type":"text","text":"Hello"}""")
        assertEquals("Hello",text?.text)
        val result=CortexNativeAgentEngine.parse("hermes","""{"type":"result","exit_code":1,"session_id":"abc-123","text":"partial"}""")
        assertEquals(1,result?.code)
        assertEquals("partial",result?.text)
        assertNull(CortexNativeAgentEngine.parse("hermes","not json"))
    }
    @Test fun opencodeParsesPartAndToolState() {
        val result=CortexNativeAgentEngine.parse("opencode","""{"type":"text","sessionID":"ses_abc","part":{"text":"Hello"}}""")
        assertEquals("Hello",result?.text)
        assertEquals("ses_abc",result?.session)
        val tool=CortexNativeAgentEngine.parse("opencode","""{"type":"tool_use","sessionID":"ses_abc","part":{"tool":"bash","state":{"status":"completed"}}}""")
        assertEquals("bash",tool?.label);assertEquals("completed",tool?.text)
        val evidence=CortexNativeAgentEngine.parse("opencode","""{"type":"tool_use","part":{"tool":"bash","state":{"status":"completed","input":{"command":"npm test"},"metadata":{"exit":1},"output":"failed"}}}""")
        assertEquals(1,evidence?.code);assertTrue(evidence?.detail.orEmpty().contains("npm test"))
        assertTrue(evidence?.detail.orEmpty().contains("Reported exit: 1"))
        assertEquals("error",CortexNativeAgentEngine.parse("opencode","""{"type":"error"}""")?.type)
    }
    @Test fun promptCannotBecomeFlagsOrShell() {
        val prompt="--auto; echo unexpected"
        val args=CortexNativeAgentEngine.taskArgs("opencode",prompt,"plan","","","")
        assertEquals(listOf("--",prompt),args.takeLast(2))
        assertFalse(args.contains("--auto"))
        val h=CortexNativeAgentEngine.taskArgs("hermes",prompt,"plan","","","abc","/home/workspace")
        assertFalse(h.contains(prompt));assertTrue(h.contains("--query-file"));assertTrue(h.contains("--in"))
        assertTrue(h.contains("--resume"));assertFalse(h.contains("--api-key"))
    }
    @Test fun invalidModelAndSessionAreRejected() {
        assertThrows(IllegalArgumentException::class.java){CortexNativeAgentEngine.taskArgs("opencode","hi","plan","--auto; echo","","")}
        assertThrows(IllegalArgumentException::class.java){CortexNativeAgentEngine.taskArgs("hermes","hi","plan","","","../bad/")}
    }
    @Test fun emptyTurnNeverPassesAndTestMustMatch() {
        assertFalse(CortexNativeAgentEngine.successfulTurn("opencode",0,false,null,true,""))
        assertFalse(CortexNativeAgentEngine.successfulTurn("hermes",0,true,0,false," "))
        assertTrue(CortexNativeAgentEngine.successfulTurn("opencode",0,false,null,true,"Hi"))
        assertTrue(CortexNativeAgentEngine.successfulTurn("hermes",0,true,0,false,"Hi"))
        assertFalse(CortexNativeAgentEngine.successfulTurn("hermes",1,true,0,false,"Hi"))
        assertFalse(CortexNativeAgentEngine.verifiedReply("not AKSARA_OK"))
        assertTrue(CortexNativeAgentEngine.verifiedReply("AKSARA_OK\n"))
    }
    @Test fun onlyACompletedAssistantStepProvesOpenCodeCompletion() {
        assertTrue(CortexNativeAgentEngine.completedOpenCodeStep("stop"))
        for(reason in listOf("tool-calls","length","content-filter","error","unknown","")) {
            assertFalse(CortexNativeAgentEngine.completedOpenCodeStep(reason))
        }
        assertEquals("stop",CortexNativeAgentEngine.parse("opencode","""{"type":"step_finish","part":{"reason":"stop"}}""")?.label)
    }
    @Test fun engineFailuresAreClassifiedWithoutReturningSecrets() {
        assertEquals("Provider Authentication Failed",CortexNativeAgentEngine.classifyFailure("HTTP 401 invalid api key secret-value"))
        assertEquals("Provider Quota / Rate Limit",CortexNativeAgentEngine.classifyFailure("HTTP 429"))
        assertEquals("Native Runtime / Dependency Failure",CortexNativeAgentEngine.classifyFailure("node --version exited 127"))
        assertEquals("Network / TLS Failure",CortexNativeAgentEngine.classifyFailure("getaddrinfo ENOTFOUND"))
        assertEquals("",CortexNativeAgentEngine.classifyFailure("normal output"))
    }
    @Test fun cancellationUsesOnlyMatchingJobAndExplicitTerminalEvidence() {
        val job="a".repeat(32)
        assertNull(CortexNativeAgentEngine.cancellationControl("""{"type":"cortex_cancel","job_id":"wrong","confirmed":true}""",job))
        assertEquals("unknown",CortexNativeAgentEngine.cancellationControl("""{"type":"cortex_cancel","job_id":"$job","confirmed":"true"}""",job)?.label)
        assertEquals("cancelled",CortexNativeAgentEngine.cancellationControl("""{"type":"cortex_cancel","job_id":"$job","confirmed":true,"session_id":"s"}""",job)?.label)
        assertEquals("completed",CortexNativeAgentEngine.cancellationControl("""{"type":"cortex_cancel","job_id":"$job","terminal":true,"outcome":"completed"}""",job)?.label)
        assertEquals("cancel",CortexNativeAgentEngine.parse("hermes","""{"type":"system","subtype":"cortex_cancel","confirmed":true}""")?.type)
        assertEquals(-1,CortexNativeAgentEngine.parse("hermes","""{"type":"result","exit_code":"0"}""")?.code)
    }

}
