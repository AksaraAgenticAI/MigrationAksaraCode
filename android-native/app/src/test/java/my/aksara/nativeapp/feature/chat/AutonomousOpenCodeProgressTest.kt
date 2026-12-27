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

    private val job="a".repeat(32)
    private fun system(subtype:String,session:String="session-1",id:String=job)=
        JSONObject().put("type","system").put("subtype",subtype).put("job_id",id).put("sessionID",session)
    private fun bind(progress:AutonomousOpenCodeProgress,id:String=job){
        progress.accept(system("cortex_opencode_session",id=id),emit)
        progress.accept(system("cortex_opencode_admission",id=id).put("admission_id","admission-1"),emit)
    }
    /** An answer and its final receipt. */
    private fun settle(progress:AutonomousOpenCodeProgress){
        progress.accept(JSONObject().put("type","text").put("sessionID","session-1").put("part",JSONObject().put("text","done")),emit)
        progress.accept(system("cortex_opencode_terminal").put("admission_id","admission-1").put("exit_code",0),emit)
    }

    @Test fun rejectsAnotherJobAnUnboundReceiptAndApprovalWithoutViewer(){
        val other=AutonomousOpenCodeProgress(job);bind(other,"b".repeat(32));settle(other)
        assertFalse(other.complete())
        val unbound=AutonomousOpenCodeProgress(job);settle(unbound)
        assertFalse(unbound.complete())
        val unattended=AutonomousOpenCodeProgress(job);bind(unattended)
        unattended.accept(system("cortex_approval"),emit);settle(unattended)
        assertFalse(unattended.complete())
        val good=AutonomousOpenCodeProgress(job);bind(good);settle(good)
        assertTrue(good.complete());assertEquals("done",good.finalText())
    }

    @Test fun privateOpenCodeRequiresExactTerminalAndRejectsPermissionOrForeignSession(){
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
        val nonce="b".repeat(32)
        for(mode in 0..3){
            val p=AutonomousOpenCodeProgress(openCodeJob=job,interactive=true,expectedSession="session-1")
            bind(p)
            event(p,JSONObject().put("type","system").put("subtype","cortex_approval").put("job_id",job).put("sessionID","session-1").put("nonce",nonce).put("prompt_id","prompt-1").put("command","echo test").put("description","Test command").toString())
            if(mode!=1)event(p,JSONObject().put("type","system").put("subtype","cortex_approval_closed").put("job_id",if(mode==2)"foreign" else job).put("sessionID","session-1").put("nonce",if(mode==3)"c".repeat(32) else nonce).toString())
            settle(p)
            assertEquals(mode==0,p.complete())
        }
    }

    @Test fun sharedApprovalViewerCannotConsumeRejectedOrDuplicateRequests(){
        val nonce="b".repeat(32)
        for(mode in 0..5){
            val progress=AutonomousOpenCodeProgress(openCodeJob=job,interactive=true,expectedSession="session-1")
            if(mode!=1)bind(progress)
            val request=JSONObject().put("type","system").put("subtype","cortex_approval")
                .put("job_id",if(mode==2)"c".repeat(32) else job).put("sessionID",if(mode==3)"foreign" else "session-1")
                .put("nonce",nonce).put("prompt_id","prompt-1").put("command","echo test").put("description","Test command")
                .put("always_allowed",if(mode==4)"true" else false)
            event(progress,request.toString())
            if(mode==5)event(progress,request.toString())
            assertEquals(mode==0,progress.takeApproval()!=null)
            assertNull(progress.takeApproval())
            assertEquals(mode!=0,progress.failedEvidence())
        }
    }

    @Test fun aFailureTheEngineReportsIsKnownAndAnUnprovenOneIsNot(){
        fun receipt(p:AutonomousOpenCodeProgress,code:Any=1)=p.accept(system("cortex_opencode_terminal").put("admission_id","admission-1").put("exit_code",code),emit)
        val reported=JSONObject().put("type","error").put("sessionID","session-1").put("error",JSONObject().put("type","provider.auth").put("status",401))
        val failed=AutonomousOpenCodeProgress(job);bind(failed);failed.accept(reported,emit);receipt(failed)
        assertTrue(failed.settled());assertFalse(failed.complete());assertEquals(401,failed.failure?.optInt("status"))
        val unbound=AutonomousOpenCodeProgress(job);unbound.accept(reported,emit);receipt(unbound);assertFalse(unbound.settled())
        val foreign=AutonomousOpenCodeProgress(job);bind(foreign)
        foreign.accept(JSONObject().put("type","text").put("sessionID","foreign").put("part",JSONObject().put("text","x")),emit)
        receipt(foreign);assertFalse(foreign.settled())
        val untyped=AutonomousOpenCodeProgress(job);bind(untyped);receipt(untyped,"1");assertFalse(untyped.settled())
    }

    @Test fun finishedToolWorkCountsWithoutAClosingSentenceAndSilenceDoesNot(){
        fun turn(state:String?)=AutonomousOpenCodeProgress(job).also{p->
            bind(p)
            state?.let{p.accept(JSONObject().put("type","tool_use").put("sessionID","session-1").put("part",JSONObject().put("tool","write").put("callID","c1").put("state",JSONObject().put("status",it))),emit)}
            p.accept(system("cortex_opencode_terminal").put("admission_id","admission-1").put("exit_code",0),emit)
        }
        assertTrue(turn("completed").complete())
        for(state in listOf(null,"running","error"))assertFalse(turn(state).complete())
    }

    @Test fun aQuestionThatCannotBeShownIsReportedInsteadOfWaitedFor(){
        val request=system("cortex_approval").put("nonce","b".repeat(32)).put("prompt_id","p1").put("description","d")
        val hidden=AutonomousOpenCodeProgress(openCodeJob=job,interactive=true,expectedSession="session-1");bind(hidden)
        hidden.accept(request.put("command","echo \u0085"),emit)
        assertTrue(hidden.unshownApproval);assertNull(hidden.takeApproval())
        val shown=AutonomousOpenCodeProgress(openCodeJob=job,interactive=true,expectedSession="session-1");bind(shown)
        shown.accept(request.put("command","echo ok"),emit)
        assertFalse(shown.unshownApproval);assertNotNull(shown.takeApproval())
        // Both sides count UTF-16 units: 8,000 fit, and an emoji is two of them.
        for((command,fits) in listOf("\uD83D\uDE00".repeat(4000) to true,"\uD83D\uDE00".repeat(4001) to false,"tag \uDB40\uDC41" to false,"half \uD800" to false)){
            val p=AutonomousOpenCodeProgress(openCodeJob=job,interactive=true,expectedSession="session-1");bind(p)
            p.accept(request.put("command",command),emit)
            assertEquals(fits,p.takeApproval()!=null);assertEquals(!fits,p.unshownApproval)
        }
    }

    @Test fun aLongAnswerIsShortenedAndItsTaskStillCompletes(){
        val p=AutonomousOpenCodeProgress(job);bind(p)
        repeat(5){p.accept(JSONObject().put("type","text").put("sessionID","session-1").put("part",JSONObject().put("text","x".repeat(30_000))),emit)}
        settle(p)
        assertTrue(p.complete());assertEquals(100_000,p.finalText().length)
    }

    @Test fun rejectsForeignOrPostTerminalToolEvents(){
        for(mode in 0..3){
            val progress=AutonomousOpenCodeProgress(job)
            bind(progress)
            val tool=JSONObject().put("type","tool_use").put("sessionID","session-1")
            if(mode==1)tool.put("sessionID","foreign")
            if(mode==2)tool.put("sessionID",42)
            if(mode==3)settle(progress)
            progress.accept(tool,emit)
            if(mode!=3)settle(progress)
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
