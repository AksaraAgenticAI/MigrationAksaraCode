package my.aksara.nativeapp.core.linux

import org.junit.Assert.*
import org.junit.Test

class CortexNativeAgentEngineTest {
    @Test fun nativeApprovalRequiresValidIdentityAndFullCommand() {
        val job="a".repeat(32);val nonce="b".repeat(32)
        val event=org.json.JSONObject().put("type","system").put("subtype","cortex_approval").put("job_id",job).put("nonce",nonce)
            .put("session_id","s").put("prompt_id","p").put("command","python3 -c 'print(42)'").put("description","Review")
        val parsed=CortexNativeAgentEngine.parse("hermes",event.toString())
        assertEquals("approval",parsed?.type)
        assertEquals("python3 -c 'print(42)'",parsed?.approval?.command)
        assertEquals(nonce,parsed?.approval?.nonce)
        assertNull(CortexNativeAgentEngine.parse("hermes",event.put("nonce","../bad").toString()))
        assertNull(CortexNativeAgentEngine.parse("hermes",event.put("nonce",nonce).put("command","x".repeat(8001)).toString()))
    }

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
        assertEquals(1,evidence?.code);assertTrue(evidence?.record?.command.orEmpty().contains("npm test"))
        assertEquals(1,evidence?.record?.exit);assertEquals(CortexActivityKind.TEST,evidence?.record?.kind);assertTrue(evidence?.record?.failed==true)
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
    @Test fun hermesToolResultsExposeBlockedAndActualExit() {
        val blocked=CortexNativeAgentEngine.parse("hermes","""{"type":"tool_result","name":"terminal","output":"{\"status\":\"blocked\",\"exit_code\":-1}"}""")
        assertEquals("Approval / Policy Block",blocked?.text);assertEquals(-1,blocked?.code)
        val failed=CortexNativeAgentEngine.parse("hermes","""{"type":"tool_result","name":"terminal","output":"{\"exit_code\":1}"}""")
        assertEquals("Error",failed?.text);assertEquals(1,failed?.code)
        val success=CortexNativeAgentEngine.parse("hermes","""{"type":"tool_result","name":"terminal","output":"{\"exit_code\":0}"}""")
        assertEquals("Returned",success?.text);assertEquals(0,success?.code)
        assertEquals("Hermes Approval Required",CortexNativeAgentEngine.classifyFailure("Command flagged as dangerous"))
        assertEquals("Model / Provider Configuration (HTTP 404)",CortexNativeAgentEngine.classifyFailure("Provider said HTTP 404"))
    }
    @Test fun requestedArtifactEvidenceIsNotAssumedFromExitCode() {
        val video="Cipta video animasi rangkaian neural selama 10 saat menggunakan Python dan FFmpeg, 720p, 24fps, 16:9. Jalankan proses sebenar dan sahkan fail MP4."
        assertEquals(setOf("mp4"),CortexTaskEvidence.missing(video,listOf("frames/frame_0001.png","animation.py")))
        assertTrue(CortexTaskEvidence.missing(video,listOf("animation.mp4")).isEmpty())
        assertEquals(setOf("csv","png"),CortexTaskEvidence.missing("Cipta dataset CSV dan hasilkan graf PNG",emptyList()))
        assertTrue(CortexTaskEvidence.expected("Audit environment Ubuntu. Semak FFmpeg dan Python.").isEmpty())
        assertNull(CortexAgentProviders.variable(CortexSlot.HERMES,"gemini"))
        assertNull(CortexAgentProviders.variable(CortexSlot.OPENCODE,"gemini"))
        assertEquals("aksara-auto-free",CortexAgentProviders.defaultModel(CortexSlot.HERMES,""))
        assertTrue(CortexAgentProviders.ids(CortexSlot.HERMES).isEmpty())
        assertEquals("OPENROUTER_API_KEY",CortexAgentProviders.variable(CortexSlot.OPENCODE,"openrouter"))
        val h=CortexNativeAgentEngine.taskArgs("hermes","hi","build","legacy-model","legacy-provider","")
        assertFalse(h.contains("--model"));assertFalse(h.contains("--provider"))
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
        assertEquals("Native Runtime / Dependency Failure",CortexNativeAgentEngine.classifyFailure("Hermes bridge unavailable: ModuleNotFoundError (module: aksara_hermes_auto_free)"))
        assertEquals("Native Runtime / Dependency Failure",CortexNativeAgentEngine.classifyFailure("connection refused\nHermes bridge unavailable: ModuleNotFoundError"))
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
