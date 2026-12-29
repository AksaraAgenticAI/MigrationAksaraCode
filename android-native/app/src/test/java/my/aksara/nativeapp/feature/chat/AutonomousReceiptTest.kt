package my.aksara.nativeapp.feature.chat

import org.junit.Assert.*
import org.junit.Test

class AutonomousReceiptTest {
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
    @Test fun artifactDigestChangesWhenBytesChangeAtSameLength(){
        val file=java.io.File.createTempFile("aksara-receipt-",".txt")
        try{
            file.writeText("chapter one")
            val first=AutonomousArtifacts.digest(file)
            file.writeText("chapter two")
            assertNotEquals(first,AutonomousArtifacts.digest(file))
        }finally{file.delete()}
    }
    @Test fun localExportCheckpointPreservesPdfPageContractAndRejectsMedia(){
        val checkpoint=AutonomousJournal.ExportCheckpoint(AutonomousCore.Kind.PDF,"fixture",3)
        assertEquals(checkpoint,AutonomousJournal.decodeExport(checkpoint.encode()))
        assertEquals(null,AutonomousJournal.decodeExport(org.json.JSONObject().put("kind","TEXT").put("content","legacy")).pdfPages)
        assertTrue(runCatching{AutonomousJournal.ExportCheckpoint(AutonomousCore.Kind.VIDEO,"fixture")}.isFailure)
        assertTrue(runCatching{AutonomousJournal.ExportCheckpoint(AutonomousCore.Kind.TEXT,"fixture",3)}.isFailure)
        assertTrue(runCatching{AutonomousJournal.ExportCheckpoint(AutonomousCore.Kind.PDF,"fixture",21)}.isFailure)
    }
}
