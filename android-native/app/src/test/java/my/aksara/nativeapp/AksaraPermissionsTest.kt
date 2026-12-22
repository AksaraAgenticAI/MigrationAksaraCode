package my.aksara.nativeapp

import android.Manifest
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import my.aksara.nativeapp.AksaraPermission.*
import org.junit.Assert.*
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class AksaraPermissionsTest {
    private val held=mutableSetOf<AksaraPermission>()
    private val denied=mutableSetOf<AksaraPermission>()
    private var now=0L
    private val requests=AksaraPermissionRequests({it in held},object:AksaraPermissionRequests.Denials {
        override fun has(permission:AksaraPermission)=permission in denied
        override fun set(permission:AksaraPermission,denied:Boolean){if(denied)this@AksaraPermissionsTest.denied+=permission else this@AksaraPermissionsTest.denied-=permission}
    },{now})
    private inner class FakeHost(var foreground:Boolean=true,val answer:suspend (AksaraPermission)->Boolean):AksaraPermissionRequests.Host {
        val prompts=mutableListOf<AksaraPermission>()
        val settings=mutableListOf<AksaraPermission>()
        var rationale=false
        override suspend fun ready()=foreground
        override fun rationale(permission:AksaraPermission)=rationale
        override suspend fun prompt(permission:AksaraPermission):Boolean{prompts+=permission;return answer(permission)}
        override fun openSettings(permission:AksaraPermission){settings+=permission}
    }
    private fun host(foreground:Boolean=true,answer:suspend (AksaraPermission)->Boolean)=FakeHost(foreground,answer).also{requests.host=it}

    @Test fun grantedPermissionNeverPromptsAgain()=runTest {
        held+=MICROPHONE
        val host=host{error("no dialog expected")}
        assertTrue(requests.request(MICROPHONE,true))
        assertTrue(host.prompts.isEmpty())
    }
    @Test fun acceptedRequestResumesAndDenialIsStable()=runTest {
        val host=host{held+=it;true}
        assertTrue(requests.request(CAMERA,true))
        requests.host=FakeHost{true}
        assertFalse(requests.request(MICROPHONE,true))
        assertEquals(listOf(CAMERA),host.prompts)
        assertTrue(CAMERA in held)
    }
    @Test fun concurrentRequestsForOnePermissionShareOneDialog()=runTest {
        val open=CompletableDeferred<Unit>()
        val host=host{open.await();held+=it;true}
        val results=List(3){async{requests.request(MICROPHONE,true)}}
        runCurrent();open.complete(Unit)
        assertEquals(listOf(true,true,true),results.map{it.await()})
        assertEquals(1,host.prompts.size)
    }
    @Test fun callersQueuedBehindARefusalAreNotAskedAgain()=runTest {
        val open=CompletableDeferred<Unit>()
        val host=host{open.await();true}
        val results=List(3){async{requests.request(MICROPHONE,true)}}
        runCurrent();open.complete(Unit)
        assertEquals(listOf(false,false,false),results.map{it.await()})
        assertEquals(1,host.prompts.size)
    }
    @Test fun differentPermissionsNeverOpenTwoDialogsAtOnce()=runTest {
        var openDialogs=0;var most=0
        host{openDialogs++;most=maxOf(most,openDialogs);kotlinx.coroutines.delay(10);openDialogs--;held+=it;true}
        val a=async{requests.request(CAMERA,true)};val b=async{requests.request(LOCATION,true)}
        assertTrue(a.await()&&b.await());assertEquals(1,most)
    }
    @Test fun permanentDenialOpensSettingsOnlyForAnExplicitPress()=runTest {
        val host=host{true}
        host.rationale=true
        assertFalse(requests.request(CAMERA,true));assertTrue(host.settings.isEmpty())
        host.rationale=false
        assertFalse(requests.request(CAMERA,false));assertTrue(host.settings.isEmpty())
        assertFalse(requests.request(CAMERA,true));assertEquals(listOf(CAMERA),host.settings)
    }
    @Test fun aDialogTheUserSawIsNotTreatedAsPermanentDenial()=runTest {
        denied+=CAMERA
        val host=host{now+=2_000;true}
        assertFalse(requests.request(CAMERA,true));assertTrue(host.settings.isEmpty())
    }
    @Test fun nothingIsAskedWithoutAForegroundScreen()=runTest {
        assertFalse(requests.request(LOCATION,false))
        val host=host(foreground=false){held+=it;true}
        assertFalse(requests.request(LOCATION,false));assertTrue(host.prompts.isEmpty())
    }
    @Test fun interruptedDialogIsNotRecordedAsRefusal()=runTest {
        host{false}
        assertFalse(requests.request(MICROPHONE,true));assertTrue(denied.isEmpty())
    }
    @Test fun grantThatArrivesAfterLeavingDoesNotRunThePendingAction()=runTest {
        val host=host{true}
        requests.host=object:AksaraPermissionRequests.Host by host {
            override suspend fun prompt(permission:AksaraPermission):Boolean{held+=permission;host.foreground=false;return true}
        }
        assertFalse(requests.request(MICROPHONE,true));assertTrue(MICROPHONE in held)
    }
    @Test fun cancelledCallerReleasesTheQueue()=runTest {
        val never=CompletableDeferred<Unit>()
        host{never.await();true}
        val abandoned=async{requests.request(MICROPHONE,true)}
        runCurrent();abandoned.cancel();runCurrent()
        host{held+=it;true}
        assertTrue(requests.request(CAMERA,true))
    }
    @Test fun optionalNotificationsAreOfferedOnce()=runTest {
        val host=host{true}
        requests.offer(NOTIFICATIONS);requests.offer(NOTIFICATIONS)
        assertEquals(listOf(NOTIFICATIONS),host.prompts)
        requests.request(NOTIFICATIONS,true)
        assertEquals(2,host.prompts.size)
    }
    @Test fun revokedPermissionIsRequestedAgain()=runTest {
        val host=host{held+=it;true}
        assertTrue(requests.request(MICROPHONE,true));held-=MICROPHONE
        assertTrue(requests.request(MICROPHONE,true));assertEquals(2,host.prompts.size)
    }
    @Test fun platformRulesFollowTheApiLevel(){
        val coarse:(String)->Boolean={it==Manifest.permission.ACCESS_COARSE_LOCATION}
        assertTrue(LOCATION.granted(35,coarse));assertFalse(PRECISE_LOCATION.granted(35,coarse))
        assertTrue(NOTIFICATIONS.granted(32){false});assertFalse(NOTIFICATIONS.granted(33){false})
        assertFalse(BLUETOOTH.granted(31){false})
    }
}
