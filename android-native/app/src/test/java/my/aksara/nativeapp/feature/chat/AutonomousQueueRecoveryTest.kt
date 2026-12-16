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

    @Test fun startedExternalAgentCannotBecomeRecoverableFromUnrelatedCheckpoint(){
        val entry=AutonomousTaskQueue.Entry("fixture","/agent run opencode: build a test project",1,"running")
        assertEquals("unknown",AutonomousTaskQueue.recoveryState(entry,false,true))
        assertEquals("unknown",AutonomousTaskQueue.recoveryState(entry.copy(state="interrupted"),false,false))
        assertEquals("complete",AutonomousTaskQueue.recoveryState(entry,true,false))
    }
}
