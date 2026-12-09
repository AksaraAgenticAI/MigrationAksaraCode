package my.aksara.nativeapp.core.network

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class ChatGptPlanTransitionTest {
    private val models=listOf(ChatGptPlanTrial.Model("sol","Sol"),ChatGptPlanTrial.Model("luna","Luna"))
    private fun account(id:String)=ChatGptPlanTrial.Session(id,"same@example.invalid",true,"access","refresh",
        Long.MAX_VALUE,models,"subject-$id",ChatGptPlanProtocol.SCOPES,"fixture-id")
    @Test fun candidateSwitchCommitsOnlyAfterCompletedProbe()=runBlocking{
        val a=account("oaiapp_first")
        val before=ChatGptPlanVault.Snapshot(listOf(a),a.clientId,"luna",true)
        val after=ChatGptPlanTransition.validate(before,a,"sol"){_,model->
            assertEquals("sol",model);assertTrue(before.enabled);assertEquals("luna",before.model)
        }
        assertTrue(after.enabled);assertEquals("sol",after.model);assertEquals(a.clientId,after.selected)
    }
    @Test fun failedAndCancelledModelProbeLeaveWorkingModelUntouched()=runBlocking{
        val a=account("oaiapp_first")
        val before=ChatGptPlanVault.Snapshot(listOf(a),a.clientId,"luna",true)
        for(error in listOf(IllegalStateException("failure"),CancellationException("cancelled"))){
            val result=runCatching{ChatGptPlanTransition.validate(before,a,"sol"){_,_->throw error}}
            assertSame(error,result.exceptionOrNull());assertTrue(before.enabled);assertEquals("luna",before.model)
        }
    }
    @Test fun sameEmailRegistrationsRemainDistinctAndStageDoesNotSwitch()=runBlocking{
        val a=account("oaiapp_first");val b=account("oaiapp_second")
        val before=ChatGptPlanVault.Snapshot(listOf(a),a.clientId,"luna",true)
        val staged=before.stage(b)
        assertEquals(a.clientId,staged.selected);assertTrue(staged.enabled)
        assertEquals(2,staged.accounts.size);assertNotEquals(a.registrationLabel(),b.registrationLabel())
        val after=ChatGptPlanTransition.validate(staged,b,"sol"){_,_->}
        assertEquals(b.clientId,after.selected);assertEquals("sol",after.model);assertEquals(2,after.accounts.size)
        assertEquals(a.registrationLabel(),after.accounts.first().registrationLabel())
        val signedOut=b.signedOut()
        assertFalse(signedOut.hasCredentials());assertEquals("",signedOut.hint());assertEquals(b.clientId,signedOut.clientId)
    }
}
