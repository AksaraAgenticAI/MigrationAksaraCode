package my.aksara.nativeapp.core.linux

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class CortexNativeAgentEngineTest {
    @Test fun nativeApprovalRequiresValidIdentityAndFullCommand() {
        val job="a".repeat(32);val nonce="b".repeat(32)
        val event=org.json.JSONObject().put("type","system").put("subtype","cortex_approval").put("job_id",job).put("nonce",nonce)
            .put("sessionID","s").put("prompt_id","p").put("command","python3 -c 'print(42)'").put("description","Review")
        val parsed=CortexNativeAgentEngine.parse("opencode",event.toString())
        assertEquals("approval",parsed?.type)
        assertEquals("python3 -c 'print(42)'",parsed?.approval?.command)
        assertEquals(nonce,parsed?.approval?.nonce)
        assertNull(CortexNativeAgentEngine.parse("opencode",event.put("nonce","../bad").toString()))
        assertNull(CortexNativeAgentEngine.parse("opencode",event.put("nonce",nonce).put("command","x".repeat(8001)).toString()))
    }

    @Test fun aDecisionWrittenAfterItsJobEndedIsTakenBack() {
        val dir=java.nio.file.Files.createTempDirectory("approval").toFile()
        try{
            val approval=my.aksara.nativeapp.feature.chat.EngineeringApproval("a".repeat(32),"b".repeat(32),"s","p","ls","",false,"opencode")
            val job=java.io.File(dir,"job.json");val decision=java.io.File(dir,"decision.json")
            fun open(record:String?):Boolean{
                if(record==null)job.delete() else job.writeText(record)
                decision.writeText("{}")
                return my.aksara.nativeapp.feature.chat.EngineeringApprovalInbox.stillOpen(job,decision,approval)
            }
            fun record(session:String)=JSONObject().put("job_id",approval.job).put("state","admitted").put("session_id",session).toString()
            assertTrue(open(record("s")));assertTrue(decision.exists())
            for(ended in listOf(null,record("other"),"{broken")){assertFalse(open(ended));assertFalse(decision.exists())}
        }finally{dir.deleteRecursively()}
    }

    @Test fun installEventsAreAllowlisted() {
        assertEquals("download",CortexNativeAgentEngine.parse("opencode","@AKSARA_STAGE\tdownload\tcompleted")?.label)
        assertNull(CortexNativeAgentEngine.parse("opencode","@AKSARA_STAGE\tfake\tcompleted"))
        assertNull(CortexNativeAgentEngine.parse("opencode","@AKSARA_STAGE\tlauncher\tinvented"))
    }
    @Test fun usesActualResultAndSession() {
        val start=CortexNativeAgentEngine.parse("opencode","""{"type":"system","subtype":"cortex_opencode_session","sessionID":"ses_abc"}""")
        assertEquals("start",start?.type);assertEquals("ses_abc",start?.session)
        assertNull(CortexNativeAgentEngine.parse("opencode","not json"))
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
        val resumed=CortexNativeAgentEngine.taskArgs("opencode",prompt,"build","","","ses_abc")
        assertEquals("ses_abc",resumed[resumed.indexOf("--session")+1]);assertFalse(resumed.contains("--api-key"))
        assertThrows(IllegalArgumentException::class.java){CortexNativeAgentEngine.taskArgs("other",prompt,"plan","","","")}
    }
    @Test fun requestedArtifactEvidenceIsNotAssumedFromExitCode() {
        val video="Cipta video animasi rangkaian neural selama 10 saat menggunakan Python dan FFmpeg, 720p, 24fps, 16:9. Jalankan proses sebenar dan sahkan fail MP4."
        assertEquals(setOf("mp4"),CortexTaskEvidence.missing(video,listOf("frames/frame_0001.png","animation.py")))
        assertTrue(CortexTaskEvidence.missing(video,listOf("animation.mp4")).isEmpty())
        assertEquals(setOf("csv","png"),CortexTaskEvidence.missing("Cipta dataset CSV dan hasilkan graf PNG",emptyList()))
        assertTrue(CortexTaskEvidence.expected("Audit environment Ubuntu. Semak FFmpeg dan Python.").isEmpty())
        assertNull(CortexAgentProviders.variable(CortexSlot.OPENCODE,"gemini"))
        assertEquals("OPENROUTER_API_KEY",CortexAgentProviders.variable(CortexSlot.OPENCODE,"openrouter"))
    }
    @Test fun everyKeyProviderHasOneVariableAndOneHttpsCatalog() {
        val providers=CortexProfileRoutes.providers(CortexSlot.OPENCODE)
        assertEquals(CortexAgentProviders.all.map{it.id},providers)
        assertEquals(providers.size,providers.map{CortexProfileRoutes.variable(it)}.distinct().size)
        providers.forEach{id->
            assertTrue(CortexProfileRoutes.endpoint(id).startsWith("https://"))
            assertTrue(CortexAgentProviders.isCredentialVariable(CortexProfileRoutes.variable(id)))
            assertTrue(CortexProfileRoutes.validate(CortexSlot.OPENCODE,id,"$id/model"))
            assertFalse(CortexProfileRoutes.validate(CortexSlot.OPENCODE,id,"other/model"))
        }
        assertFalse(CortexAgentProviders.isCredentialVariable("PATH"))
    }
    @Test fun aFailedEngineSaysWhatStoppedIt() {
        fun detail(error:String)=CortexNativeAgentEngine.parse("opencode","""{"type":"error","sessionID":"ses_abc","error":$error}""")?.detail
        assertEquals("Provider Authentication Failed",detail("""{"type":"provider.auth","status":401}"""))
        assertEquals("Model / Provider Configuration (HTTP 404)",detail("""{"type":"provider.invalid-request","status":404}"""))
        assertEquals("Model / Provider Configuration",detail("""{"type":"provider.no-route"}"""))
        assertEquals("Stopped: You Declined a Command",detail("""{"type":"permission.declined"}"""))
        assertEquals("Engine Error · compaction.failed",detail("""{"type":"compaction.failed"}"""))
        assertEquals("Engine Error · provider.api · HTTP 500",detail("""{"type":"provider.api","status":500}"""))
        fun step(error:String)=CortexNativeAgentEngine.parse("opencode","""{"type":"system","subtype":"cortex_opencode_step_failed","sessionID":"ses_abc","error":$error}""")
        assertEquals("retry",step("""{"type":"provider.rate-limit","status":429}""")?.type)
        assertEquals("Provider Quota / Rate Limit",step("""{"type":"provider.rate-limit","status":429}""")?.label)
        assertNull(step("""{"type":"provider.auth","status":401}"""));assertNull(step("""{"type":"aborted"}"""))
    }
    @Test fun projectLinesAreReadWholeAndAsUtf8() {
        val file=java.io.File.createTempFile("turn",".out")
        try {
            val command="printf 'siap \u2014 \u201cok\u201d \u2026'"
            // As aksara-workspace prints it: raw UTF-8, not escapes.
            val row="""{"type":"system","subtype":"cortex_approval","job_id":"${"a".repeat(32)}","nonce":"${"b".repeat(32)}","sessionID":"ses_abc","prompt_id":"per_1","command":"$command","description":"One-time permission only","always_allowed":false}"""
            assertTrue(row.toByteArray().any{it<0})
            file.writeText(row+"\n{\"type\":\"tool_")
            val (lines,next)=CortexNativeAgentEngine.completeLines(file,0)
            assertEquals(listOf(row),lines);assertEquals(row.toByteArray().size+1L,next)
            assertEquals(command,CortexNativeAgentEngine.parse("opencode",lines.single())?.approval?.command)
            file.appendText("use\",\"count\":1}\n")
            assertEquals("""{"type":"tool_use","count":1}""",CortexNativeAgentEngine.completeLines(file,next).first.single())
        } finally {file.delete()}
    }
    @Test fun invalidModelAndSessionAreRejected() {
        assertThrows(IllegalArgumentException::class.java){CortexNativeAgentEngine.taskArgs("opencode","hi","plan","--auto; echo","","")}
        assertThrows(IllegalArgumentException::class.java){CortexNativeAgentEngine.taskArgs("opencode","hi","plan","","","../bad/")}
    }
    @Test fun emptyTurnNeverPassesAndTestMustMatch() {
        fun result(answer:String,tools:Int)=CortexNativeAgentEngine.projectResult(listOf(JSONObject().put("type","result").put("session","ses_a").put("answer",answer).put("tools",tools).toString()),"")
        assertNull(result("",0));assertNull(result(" ",0))
        assertNotNull(result("Hi",0));assertNotNull(result("",2))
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
        assertEquals("Native Runtime / Dependency Failure",CortexNativeAgentEngine.classifyFailure("OpenCode bridge unavailable: ModuleNotFoundError (module: aiohttp)"))
        assertEquals("Native Runtime / Dependency Failure",CortexNativeAgentEngine.classifyFailure("connection refused\nOpenCode bridge unavailable: ModuleNotFoundError"))
        assertEquals("",CortexNativeAgentEngine.classifyFailure("normal output"))
    }
}
