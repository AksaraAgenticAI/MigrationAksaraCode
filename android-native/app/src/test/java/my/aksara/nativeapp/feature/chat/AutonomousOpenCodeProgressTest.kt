package my.aksara.nativeapp.feature.chat

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.io.File

class AutonomousOpenCodeProgressTest {
    private val emit:(String,String)->Unit={_,_->}
    private fun event(progress:AutonomousOpenCodeProgress,source:String)=progress.accept(JSONObject(source),emit)
    private fun tool(progress:AutonomousOpenCodeProgress,id:String,state:String)=
        event(progress,"""{"type":"tool_use","part":{"callID":"$id","tool":"bash","state":{"status":"$state"}}}""")
    private fun stop(progress:AutonomousOpenCodeProgress)=event(progress,"""{"type":"step_finish","part":{"reason":"stop"}}""")

    @Test fun requiresTerminalAndAllDistinctToolCalls(){
        val progress=AutonomousOpenCodeProgress()
        tool(progress,"first","running")
        tool(progress,"second","running")
        tool(progress,"first","completed")
        stop(progress)
        assertFalse(progress.complete())
        progress.finish(emit)
        assertFalse(progress.complete())
        tool(progress,"second","completed")
        assertTrue(progress.complete())
    }

    @Test fun newStepInvalidatesOldTerminalAndFatalErrorCannotBeOverwritten(){
        val progress=AutonomousOpenCodeProgress()
        stop(progress)
        assertTrue(progress.complete())
        event(progress,"""{"type":"step_start"}""")
        assertFalse(progress.complete())
        event(progress,"""{"type":"error"}""")
        stop(progress)
        assertFalse(progress.complete())
    }

    @Test fun onlyAcceptsUnterminatedJsonAtFinalDrain(){
        val progress=AutonomousOpenCodeProgress()
        val file=File.createTempFile("opencode-events",".jsonl")
        try {
            file.writeText("""{"type":"text","part":{"text":"Hasil sebenar"}}"""+ "\n"+"""{"type":"step_finish","part":{"reason":"stop"}}""")
            progress.drain(file,emit)
            assertEquals("Hasil sebenar",progress.finalText())
            assertFalse(progress.complete())
            progress.drain(file,emit,final=true)
            assertTrue(progress.complete())
        } finally {file.delete()}
    }

    @Test fun unidentifiedPendingToolCannotBeClearedByAnotherCall(){
        val progress=AutonomousOpenCodeProgress()
        event(progress,"""{"type":"tool_use","part":{"tool":"bash","state":{"status":"running"}}}""")
        tool(progress,"other","completed")
        stop(progress)
        assertFalse(progress.complete())
    }

    @Test fun contentFilterIsNotSuccessfulCompletion(){
        val progress=AutonomousOpenCodeProgress()
        event(progress,"""{"type":"step_finish","part":{"reason":"content-filter"}}""")
        stop(progress)
        assertFalse(progress.complete())
    }

    private fun hermes(job:String="a".repeat(32))=AutonomousOpenCodeProgress(job)
    private fun bind(progress:AutonomousOpenCodeProgress,job:String="a".repeat(32)){
        event(progress,JSONObject().put("type","system").put("subtype","cortex_session").put("job_id",job).put("session_id","session-1").toString())
        event(progress,JSONObject().put("type","system").put("subtype","cortex_admission").put("job_id",job).put("session_id","session-1").put("admission_id","admission-1").toString())
    }

    @Test fun hermesRequiresMatchingJobAdmissionAndFinalReceipt(){
        val progress=hermes()
        bind(progress)
        assertFalse(progress.complete())
        event(progress,"""{"type":"result","session_id":"session-1","exit_code":0,"text":"Hasil Hermes"}""")
        assertTrue(progress.complete())
        assertEquals("Hasil Hermes",progress.finalText())
    }

    @Test fun hermesRejectsWrongJobSessionAndStringExit(){
        for (mode in 0..2) {
            val progress=hermes()
            bind(progress,if(mode==0)"b".repeat(32) else "a".repeat(32))
            val receipt=JSONObject().put("type","result").put("session_id",if(mode==1)"foreign" else "session-1").put("text","false receipt")
            if(mode==2)receipt.put("exit_code","0")else receipt.put("exit_code",0)
            event(progress,receipt.toString())
            assertFalse(progress.complete())
        }
    }

    @Test fun hermesRejectsUnboundResultAndApprovalWithoutViewer(){
        val unbound=hermes()
        event(unbound,"""{"type":"result","session_id":"session-1","exit_code":0,"text":"unbound"}""")
        assertFalse(unbound.complete())
        val progress=hermes()
        bind(progress)
        event(progress,"""{"type":"system","subtype":"cortex_approval"}""")
        event(progress,"""{"type":"result","session_id":"session-1","exit_code":0,"text":"unapproved"}""")
        assertFalse(progress.complete())
    }

    @Test fun privateOpenCodeRequiresExactTerminalAndRejectsPermissionOrForeignSession(){
        val job="a".repeat(32)
        for(mode in 0..4){
            val p=AutonomousOpenCodeProgress(openCodeJob=job)
            event(p,JSONObject().put("type","system").put("subtype","cortex_opencode_session").put("job_id",job).put("sessionID","ses_test").toString())
            event(p,JSONObject().put("type","system").put("subtype","cortex_opencode_admission").put("job_id",job).put("sessionID","ses_test").put("admission_id","msg_test").toString())
            event(p,JSONObject().put("type","text").put("sessionID",if(mode==1)"ses_foreign" else "ses_test").put("part",JSONObject().put("text","done")).toString())
            if(mode==2)event(p,"""{"type":"system","subtype":"cortex_opencode_permission_required"}""")
            val receipt=JSONObject().put("type","system").put("subtype","cortex_opencode_terminal").put("job_id",job).put("sessionID","ses_test").put("admission_id",if(mode==3)"msg_other" else "msg_test")
            if(mode==4)receipt.put("exit_code","0")else receipt.put("exit_code",0)
            assertFalse(p.complete())
            event(p,receipt.toString())
            assertEquals(mode==0,p.complete())
        }
    }

    @Test fun interactiveApprovalRequiresMatchingClosureBeforeCompletion(){
        val job="a".repeat(32)
        val nonce="b".repeat(32)
        for(mode in 0..3){
            val p=AutonomousOpenCodeProgress(hermesJob=job,interactive=true,expectedSession="session-1")
            bind(p)
            event(p,JSONObject().put("type","system").put("subtype","cortex_approval").put("job_id",job).put("session_id","session-1").put("nonce",nonce).put("prompt_id","prompt-1").put("command","echo test").put("description","Test command").toString())
            if(mode!=1)event(p,JSONObject().put("type","system").put("subtype","cortex_approval_closed").put("job_id",if(mode==2)"foreign" else job).put("session_id","session-1").put("nonce",if(mode==3)"c".repeat(32) else nonce).toString())
            event(p,"""{"type":"result","session_id":"session-1","exit_code":0,"text":"done"}""")
            assertEquals(mode==0,p.complete())
        }
    }

    @Test fun sharedApprovalViewerCannotConsumeRejectedOrDuplicateRequests(){
        val job="a".repeat(32)
        val nonce="b".repeat(32)
        for(mode in 0..5){
            val progress=AutonomousOpenCodeProgress(hermesJob=job,interactive=true,expectedSession="session-1")
            if(mode!=1)bind(progress)
            val request=JSONObject().put("type","system").put("subtype","cortex_approval")
                .put("job_id",if(mode==2)"c".repeat(32) else job).put("session_id",if(mode==3)"foreign" else "session-1")
                .put("nonce",nonce).put("prompt_id","prompt-1").put("command","echo test").put("description","Test command")
                .put("always_allowed",if(mode==4)"true" else false)
            event(progress,request.toString())
            if(mode==5)event(progress,request.toString())
            assertEquals(mode==0,progress.takeApproval()!=null)
            assertNull(progress.takeApproval())
            assertEquals(mode!=0,progress.failedEvidence())
        }
    }

    @Test fun hermesRejectsForeignOrPostTerminalToolEvents(){
        for(mode in 0..3){
            val progress=hermes()
            bind(progress)
            val tool=JSONObject().put("type","tool_use")
            if(mode==1)tool.put("session_id","foreign")
            if(mode==2)tool.put("session_id",42)
            val result="""{"type":"result","session_id":"session-1","exit_code":0,"text":"done"}"""
            if(mode==3)event(progress,result)
            event(progress,tool.toString())
            if(mode!=3)event(progress,result)
            assertEquals(mode==0,progress.complete())
        }
    }

    @Test fun malformedStructuredTailInvalidatesOtherwiseSuccessfulReceipt(){
        val p=AutonomousOpenCodeProgress()
        val file=File.createTempFile("agent-events",".jsonl")
        try{
            file.writeText("""{"type":"step_finish","part":{"reason":"stop"}}"""+ "\n"+"""{"type":""")
            p.drain(file,emit,final=true)
            assertFalse(p.complete())
        }finally{file.delete()}
    }
}
