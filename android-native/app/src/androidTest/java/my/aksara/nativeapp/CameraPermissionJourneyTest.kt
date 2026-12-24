package my.aksara.nativeapp

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.SystemClock
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.BySelector
import androidx.test.uiautomator.Configurator
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.UiObject2
import androidx.test.uiautomator.Until
import java.io.File
import java.util.regex.Pattern
import org.junit.Assert.*
import org.junit.Test

/**
 * The real application from its launcher activity: nothing is asked at startup, Camera Vision asks when it is opened,
 * a denial can be answered again on the same screen, and the camera is held only while that screen is in front.
 * A virtual camera may deliver no frames, so picture quality and capture need a physical phone.
 */
class CameraPermissionJourneyTest {
    private val instrumentation=InstrumentationRegistry.getInstrumentation()
    private val device=UiDevice.getInstance(instrumentation)
    private val app=instrumentation.targetContext
    private val controller=Pattern.compile("com\\.(google\\.)?android\\.permissioncontroller")
    private fun button(id:String)=By.res(Pattern.compile("com\\.(google\\.)?android\\.permissioncontroller:id/$id"))
    private fun named(words:String):List<BySelector> =Pattern.compile("(?i)$words").let{listOf(By.desc(it),By.text(it))}

    private fun find(selectors:List<BySelector>,ms:Long):UiObject2?{
        val end=SystemClock.uptimeMillis()+ms
        while(SystemClock.uptimeMillis()<end){
            instrumentation.uiAutomation.run{serviceInfo=serviceInfo}
            selectors.firstNotNullOfOrNull{device.wait(Until.findObject(it),500)}?.let{return it}
        }
        return null
    }
    private fun see(what:String,selectors:List<BySelector>,ms:Long=60_000)=find(selectors,ms)?:
        throw AssertionError("Not shown: $what; "+onScreen())
    /** What a person would see now, kept as a picture for the evidence too. */
    private fun onScreen():String{
        val folder=File(app.getExternalFilesDir(null),"evidence").apply{mkdirs()}
        device.takeScreenshot(folder.resolve("camera-failed.png"))
        return "on screen: "+device.findObjects(By.textContains("")).mapNotNull{runCatching{it.applicationPackage+" "+it.text}.getOrNull()}.take(20)
    }
    /** Answers Android's own dialog. It slides in, so a tap counts only once that dialog is gone. */
    private fun answer(what:String,id:String){
        see(what,listOf(button(id)))
        val end=SystemClock.uptimeMillis()+60_000
        while(true){
            val place=find(listOf(button(id)),1_000)?:break
            assertTrue("Still open after tapping: $what",SystemClock.uptimeMillis()<end)
            runCatching{
                // A tap while the dialog is still moving lands on the button next to this one.
                val before=place.visibleBounds
                val still=(1..5).all{
                    SystemClock.sleep(200)
                    find(listOf(button(id)),500)?.visibleBounds==before
                }
                if(still)place.click()
            }
            device.wait(Until.gone(button(id)),3_000)
        }
    }
    private fun open(fresh:Boolean)=app.startActivity(app.packageManager.getLaunchIntentForPackage(app.packageName)!!
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or if(fresh)Intent.FLAG_ACTIVITY_CLEAR_TASK else 0))
    private fun granted()=app.checkSelfPermission(Manifest.permission.CAMERA)==PackageManager.PERMISSION_GRANTED
    /** Android's own record of who holds the camera now. */
    private fun holdsCamera():Boolean=device.executeShellCommand("dumpsys media.camera").substringAfter("Active Camera Clients:","")
        .substringBefore("Allowed user IDs").contains(app.packageName)
    private fun camera(held:Boolean,when_:String){
        val end=SystemClock.uptimeMillis()+45_000
        while(holdsCamera()!=held){
            if(SystemClock.uptimeMillis()>=end)
                throw AssertionError("Camera held=${!held} $when_; "+onScreen()+"\n"+device.executeShellCommand("dumpsys media.camera").take(1500))
            SystemClock.sleep(500)
        }
    }

    @Test fun cameraAsksInContextSurvivesDenialAndIsReleased(){
        Configurator.getInstance().setWaitForIdleTimeout(0)
        assertFalse("This journey needs an installation where the camera was never allowed",granted())
        open(fresh=true)
        see("Main Chat",named("Attachments|Lampiran"),150_000)
        assertNull("A permission was asked at startup",device.wait(Until.findObject(By.pkg(controller)),5_000))
        assertFalse(holdsCamera())

        // The attachment sheet closes when the application is still settling, so its choice is offered again.
        val deadline=SystemClock.uptimeMillis()+120_000
        while(true){
            find(named("Attachments|Lampiran"),5_000)?.click()
            val choice=find(named("Camera Vision"),10_000)
            if(choice!=null){choice.click();break}
            assertTrue("Camera Vision was not offered",SystemClock.uptimeMillis()<deadline)
        }
        answer("the camera permission request","permission_deny_button")
        assertNull("Asked again by itself after a denial",find(listOf(button("permission_deny_button")),2_000))
        val allow=see("a way to allow the camera after a denial",named("Allow camera|Benarkan kamera"))
        assertFalse(granted());assertFalse(holdsCamera())

        allow.click()
        answer("the second request","permission_allow_foreground_only_button")
        camera(true,"after it was allowed on the same screen")
        assertTrue(granted())

        device.pressHome()
        camera(false,"in the background")
        open(fresh=false)
        camera(true,"after returning")
        see("Close",named("Close|Tutup")).click()
        camera(false,"after closing")
        see("Main Chat again",named("Attachments|Lampiran"))
    }
}
