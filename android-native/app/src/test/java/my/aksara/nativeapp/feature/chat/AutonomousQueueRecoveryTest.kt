package my.aksara.nativeapp.feature.chat

import org.junit.Assert.*
import org.junit.Test

class AutonomousQueueRecoveryTest {
    private fun entry(state:String)=AutonomousTaskQueue.Entry("fixture","/agent local: fixture",1,state)

    @Test fun startedWorkNeverAutomaticallyRepeatsWithoutCheckpoint(){
        assertEquals("interrupted",AutonomousTaskQueue.recoveryState(entry("running"),false,false))
        assertEquals("recoverable",AutonomousTaskQueue.recoveryState(entry("running"),false,true))
        assertEquals("complete",AutonomousTaskQueue.recoveryState(entry("interrupted"),true,false))
        assertEquals("partial",AutonomousTaskQueue.recoveryState(entry("running"),true,true,true))
    }

    @Test fun ownedQueueUncertainInferenceIsNotReplayed(){
        assertEquals("unknown",AutonomousTaskQueue.recoveryState(entry("running"),false,false,owned=true))
        assertEquals("unknown",AutonomousTaskQueue.recoveryState(entry("interrupted"),false,false,owned=true))
        assertEquals("recoverable",AutonomousTaskQueue.recoveryState(entry("running"),false,true,owned=true))
        assertEquals("complete",AutonomousTaskQueue.recoveryState(entry("running"),true,false,owned=true))
        assertEquals("queued",AutonomousTaskQueue.recoveryState(entry("queued"),false,false,owned=true))
    }

    @Test fun deletedTerminalArtifactsAreNotReportedCompleteOrAutomaticallyReplayed(){
        for(state in listOf("complete","partial")){
            assertEquals("interrupted",AutonomousTaskQueue.recoveryState(entry(state),false,false))
            assertEquals("interrupted",AutonomousTaskQueue.recoveryState(entry(state),false,true))
        }
    }
    @Test fun serviceReceiptCannotClaimMissingArtifact(){
        for(state in listOf("complete","partial")){
            assertEquals("interrupted",AutonomousMediaService.terminalReceipt(state,false))
            assertEquals(state,AutonomousMediaService.terminalReceipt(state,true))
        }
        assertEquals("cancelled",AutonomousMediaService.terminalReceipt("cancelled",false))
    }
    @Test fun durableStopCannotBeOverwrittenByStartup(){
        assertNull(AutonomousMediaService.nextReceiptState("stop_requested","queued"))
        assertNull(AutonomousMediaService.nextReceiptState("stop_requested","running"))
        assertEquals("cancelled",AutonomousMediaService.nextReceiptState("stop_requested","failed"))
        assertEquals("cancelled",AutonomousMediaService.nextReceiptState("stop_requested","interrupted"))
        assertEquals("complete",AutonomousMediaService.nextReceiptState("stop_requested","complete"))
        assertEquals("running",AutonomousMediaService.nextReceiptState("queued","running"))
    }
    @Test fun paidTaskIdentityCannotBeReusedAfterDispatch(){
        for(state in listOf("unknown","complete","recovered","running"))assertFalse(AutonomousJournal.mayBeginPaid(state))
        assertTrue(AutonomousJournal.mayBeginPaid(null))
        assertTrue(AutonomousJournal.mayBeginPaid("failed"))
        assertTrue(AutonomousJournal.mayBeginPaid("cancelled"))
    }
    @Test fun recoveryReusesOnlyVerifiedLinkedVideoArtifacts(){
        val id="123e4567-e89b-12d3-a456-426614174000"
        val row=org.json.JSONObject().put("status","unknown").put("recoveryAttempt",id)
        assertNull(AutonomousJournal.recoveryArtifactId(row){false})
        assertEquals(id,AutonomousJournal.recoveryArtifactId(row){it==id})
        row.put("recoveryAttempt","untrusted")
        assertNull(AutonomousJournal.recoveryArtifactId(row){true})
        row.put("status","recovered").put("recoveredArtifact",id)
        assertEquals(id,AutonomousJournal.recoveryArtifactId(row){it==id})
        row.put("status","failed")
        assertNull(AutonomousJournal.recoveryArtifactId(row){true})
    }
    @Test fun localExportCheckpointPreservesPdfPageContractAndRejectsMedia(){
        val checkpoint=AutonomousJournal.ExportCheckpoint(AutonomousCore.Kind.PDF,"fixture",3)
        assertEquals(checkpoint,AutonomousJournal.decodeExport(checkpoint.encode()))
        assertEquals(null,AutonomousJournal.decodeExport(org.json.JSONObject().put("kind","TEXT").put("content","legacy")).pdfPages)
        assertTrue(runCatching{AutonomousJournal.ExportCheckpoint(AutonomousCore.Kind.VIDEO,"fixture")}.isFailure)
        assertTrue(runCatching{AutonomousJournal.ExportCheckpoint(AutonomousCore.Kind.TEXT,"fixture",3)}.isFailure)
        assertTrue(runCatching{AutonomousJournal.ExportCheckpoint(AutonomousCore.Kind.PDF,"fixture",21)}.isFailure)
    }
    @Test fun terminalAndUnstartedStatesAreNotRewrittenByOrphanArtifact(){
        assertEquals("partial",AutonomousTaskQueue.recoveryState(entry("complete"),true,true,true))
        for(state in listOf("complete","partial","failed","queued")){
            assertEquals(state,AutonomousTaskQueue.recoveryState(entry(state),true,true))
        }
    }

    @Test fun unknownAgentOutcomeNeverReplaysEvenWithCheckpointOrArtifact(){
        for(artifact in listOf(false,true))for(checkpoint in listOf(false,true)){
            assertEquals("unknown",AutonomousTaskQueue.recoveryState(entry("unknown"),artifact,checkpoint))
        }
    }

    @Test fun stagedExportCanResumeWithoutRepeatingOriginalAgent(){
        val external=AutonomousTaskQueue.Entry("fixture","/agent run opencode: build a test project",1,"running")
        assertEquals("recoverable",AutonomousTaskQueue.recoveryState(external,false,false,owned=true,exportCheckpoint=true))
        assertEquals("unknown",AutonomousTaskQueue.recoveryState(external,false,false,owned=true))
        assertEquals("unknown",AutonomousTaskQueue.recoveryState(external.copy(state="unknown"),false,false,owned=true,exportCheckpoint=true))
        assertEquals("complete",AutonomousTaskQueue.recoveryState(external,true,false,owned=true,exportCheckpoint=true))
    }
    @Test fun startedExternalAgentCannotBecomeRecoverableFromUnrelatedCheckpoint(){
        val entry=AutonomousTaskQueue.Entry("fixture","/agent run opencode: build a test project",1,"running")
        assertEquals("unknown",AutonomousTaskQueue.recoveryState(entry,false,true))
        assertEquals("unknown",AutonomousTaskQueue.recoveryState(entry.copy(state="interrupted"),false,false))
        assertEquals("complete",AutonomousTaskQueue.recoveryState(entry,true,false))
    }
}
