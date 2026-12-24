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
 * The real application from its launcher activity: nothing is asked at startup, Camera asks when it is chosen,
 * a denial is explained and can be answered again, and an allowed camera opens the phone's own camera app.
 * A virtual camera may deliver no frames, so taking a picture needs a physical phone.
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
        return "on screen: "+device.findObjects(By.textContains("")).mapNotNull{runCatching{it.text?.takeIf(String::isNotBlank)?.let{words->it.applicationPackage+" "+words}}.getOrNull()}.take(30)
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
    private fun open()=app.startActivity(app.packageManager.getLaunchIntentForPackage(app.packageName)!!
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
    private fun granted()=app.checkSelfPermission(Manifest.permission.CAMERA)==PackageManager.PERMISSION_GRANTED
    /** The attachment sheet closes when the application is still settling, so its choice is offered again. */
    private fun chooseCamera(){
        val deadline=SystemClock.uptimeMillis()+120_000
        while(true){
            find(named("Attachments|Lampiran"),5_000)?.click()
            find(named("Camera"),10_000)?.let{it.click();return}
            assertTrue("Camera was not offered; "+onScreen(),SystemClock.uptimeMillis()<deadline)
        }
    }

    @Test fun cameraAsksInContextSurvivesDenialAndOpensThePhoneCamera(){
        Configurator.getInstance().setWaitForIdleTimeout(0)
        assertFalse("This journey needs an installation where the camera was never allowed",granted())
        open()
        see("Main Chat",named("Attachments|Lampiran"),150_000)
        assertNull("A permission was asked at startup",device.wait(Until.findObject(By.pkg(controller)),5_000))

        chooseCamera()
        answer("the camera permission request","permission_deny_button")
        assertNull("Asked again by itself after a denial",find(listOf(button("permission_deny_button")),2_000))
        see("why the camera did not open",named(".*(Allow the camera to take a photo|Benarkan kamera untuk ambil gambar).*"))
        assertFalse(granted())

        chooseCamera()
        answer("the second request","permission_allow_foreground_only_button")
        assertTrue(granted())
        val phoneCamera=device.executeShellCommand("cmd package resolve-activity --brief -a android.media.action.IMAGE_CAPTURE")
            .lineSequence().map{it.trim()}.lastOrNull{it.contains('/')}?.substringBefore('/')
        if(phoneCamera==null||phoneCamera=="android")
            see("that this device has no camera app",named(".*(No camera app is available|Tiada aplikasi kamera).*"))
        else{
            assertTrue("$phoneCamera did not open; "+onScreen(),device.wait(Until.hasObject(By.pkg(phoneCamera)),60_000))
            device.takeScreenshot(File(app.getExternalFilesDir(null),"evidence").apply{mkdirs()}.resolve("phone-camera.png"))
        }
        // The camera opened inside Aksara's own task, so Back leaves it, as it does for a person.
        val deadline=SystemClock.uptimeMillis()+60_000
        while(find(named("Attachments|Lampiran"),5_000)==null){
            assertTrue("Not shown: Main Chat again; "+onScreen(),SystemClock.uptimeMillis()<deadline)
            if(device.currentPackageName!=app.packageName)device.pressBack()
        }
    }
}
