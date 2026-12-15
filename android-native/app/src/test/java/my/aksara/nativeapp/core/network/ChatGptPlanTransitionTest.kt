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
    @Test fun modelPreferencePersistsWhileQuotaBlocksInference()=runBlocking{
        val a=account("oaiapp_first")
        val before=ChatGptPlanVault.Snapshot(listOf(a),a.clientId,"luna",false,"Usage limit reached")
        val chosen=ChatGptPlanTransition.select(before,a,"sol")
        assertEquals("sol",chosen.model);assertFalse(chosen.enabled);assertEquals("Usage limit reached",chosen.blocked)
        val after=ChatGptPlanTransition.validate(chosen,a,"sol"){_,model->assertEquals("sol",model)}
        assertEquals("sol",after.model);assertTrue(after.enabled);assertEquals("",after.blocked)
    }
    @Test fun refreshNeverSilentlySelectsFirstModelOrClearsQuota(){
        val a=account("oaiapp_first")
        val before=ChatGptPlanVault.Snapshot(listOf(a),a.clientId,"luna",false,"Usage limit reached")
        assertEquals("Usage limit reached",ChatGptPlanTransition.refresh(before,a).blocked)
        val first=ChatGptPlanVault.Snapshot(listOf(a),a.clientId)
        assertEquals("",ChatGptPlanTransition.refresh(first,a).model)
        val reduced=ChatGptPlanTrial.Session(a.clientId,"same@example.invalid",true,"access","refresh",Long.MAX_VALUE,
            listOf(models.first()),"subject-${a.clientId}",ChatGptPlanProtocol.SCOPES,"fixture-id")
        val absent=ChatGptPlanTransition.refresh(before,reduced)
        assertEquals("luna",absent.model);assertFalse(absent.enabled);assertEquals("Selected model unavailable",absent.blocked)
    }
    @Test fun stagingAndCatalogueRefreshNeverActivateAnotherAccount(){
        val a=account("oaiapp_first");val b=account("oaiapp_second")
        val before=ChatGptPlanVault.Snapshot(listOf(a),a.clientId,"luna",true)
        val staged=ChatGptPlanTransition.authorized(before,b,false)
        val after=ChatGptPlanTransition.authorizationCatalogue(staged,b)
        assertEquals(a.clientId,after.selected);assertEquals("luna",after.model);assertTrue(after.enabled)
        assertEquals(2,after.accounts.size)
        val switched=ChatGptPlanTransition.authorized(after,b,true)
        assertEquals(b.clientId,switched.selected);assertEquals("",switched.model);assertFalse(switched.enabled)
    }
    @Test fun terminalRefreshAndReauthorizationPreservePreferenceButRequireProbe(){
        val a=account("oaiapp_first")
        val before=ChatGptPlanVault.Snapshot(listOf(a),a.clientId,"luna",true)
        val expired=ChatGptPlanTransition.terminalRefresh(before)
        assertFalse(expired.enabled);assertFalse(expired.active!!.hasCredentials())
        assertEquals("luna",expired.model);assertEquals("Sign in again",expired.blocked)
        val renewed=ChatGptPlanTransition.authorized(expired,a,true)
        val ready=ChatGptPlanTransition.authorizationCatalogue(renewed,a)
        assertFalse(ready.enabled);assertEquals("luna",ready.model);assertEquals("Model not verified",ready.blocked)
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
