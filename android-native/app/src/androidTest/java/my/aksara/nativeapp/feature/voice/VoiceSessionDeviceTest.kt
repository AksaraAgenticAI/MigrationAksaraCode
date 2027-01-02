package my.aksara.nativeapp.feature.voice

import android.Manifest
import android.app.NotificationManager
import android.graphics.Bitmap
import android.os.Build
import android.os.SystemClock
import androidx.activity.compose.setContent
import androidx.compose.runtime.*
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.BySelector
import androidx.test.uiautomator.Configurator
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.UiObject2
import java.io.File
import my.aksara.engine.voice.VoiceRouteChoice
import my.aksara.engine.voice.VoiceState
import my.aksara.nativeapp.VisualTestActivity
import my.aksara.nativeapp.core.design.AksaraAppearanceController
import my.aksara.nativeapp.core.design.LocalAksaraAppearance
import org.junit.After
import org.junit.Before
import org.junit.Assert.*
import org.junit.Test

/** What the tests of the voice page share. The emulator needs about three seconds for one frame of Sara, and one class has ten
 * minutes in CI. All appearances in one class took 575 to 588 of its 600 seconds and were cut off on 2027-01-02, so they are
 * divided over classes. */
abstract class VoicePageOnDevice {
    protected val phone=InstrumentationRegistry.getInstrumentation()
    protected val context=phone.targetContext
    protected val device=UiDevice.getInstance(phone)
    protected fun shell(line:String)=phone.uiAutomation.executeShellCommand(line).use{android.os.ParcelFileDescriptor.AutoCloseInputStream(it).readBytes()}
    protected fun main(work:()->Unit)=phone.runOnMainSync(work)
    protected fun until(what:String,ms:Long=15_000,check:()->Boolean){
        val end=SystemClock.elapsedRealtime()+ms
        while(!check()){assertTrue(what,SystemClock.elapsedRealtime()<end);SystemClock.sleep(100)}
    }
    protected fun notification()=context.getSystemService(NotificationManager::class.java).activeNotifications.firstOrNull{it.notification.channelId=="aksara_voice_session"}?.notification
    protected fun shot(name:String)=File(File(context.getExternalFilesDir(null),"evidence").apply{mkdirs()},"voice-$name.png").outputStream().use{
        checkNotNull(phone.uiAutomation.takeScreenshot()){"no screenshot"}.compress(Bitmap.CompressFormat.PNG,100,it)}

    // The sound moves all the time, so the page is never idle; each look at it would wait ten seconds for that.
    private val patience=Configurator.getInstance().waitForIdleTimeout
    @Before fun look(){Configurator.getInstance().waitForIdleTimeout=500}
    @After fun leave(){Configurator.getInstance().waitForIdleTimeout=patience;main{VoiceConversation.end()};shell("wm size reset");shell("wm density reset");SystemClock.sleep(1500)}

    /** The emulator draws Sara in software, a second or more for one frame. The test can then keep an old copy of the
     * page and never see what has opened (2027-01-02: the log shows the settings open, the search did not find them in
     * twenty seconds). Every look therefore starts from a fresh copy. */
    protected fun seen(what:BySelector,ms:Long=30_000):UiObject2? {
        val end=SystemClock.elapsedRealtime()+ms
        while(true){
            if(Build.VERSION.SDK_INT>=34)phone.uiAutomation.clearCache()
            device.findObject(what)?.let{return it}
            if(SystemClock.elapsedRealtime()>=end)return null
            SystemClock.sleep(250)
        }
    }
    protected fun gone(what:BySelector):Boolean {
        val end=SystemClock.elapsedRealtime()+30_000
        while(seen(what,0)!=null){if(SystemClock.elapsedRealtime()>=end)return false;SystemClock.sleep(250)}
        return true
    }
    /** What was on the screen and in its tree when something was missing. */
    protected fun missing(name:String):Nothing {
        shot("missing");device.dumpWindowHierarchy(File(File(context.getExternalFilesDir(null),"evidence"),"voice-missing.xml"))
        throw AssertionError("no $name")
    }
    /** Taps [target] until [next] is there; it is only tapped again while a fresh look still shows the old page. */
    protected fun tapUntil(target:BySelector,next:BySelector,name:String):UiObject2 {
        repeat(3){
            (seen(target)?:missing(name)).click()
            seen(next)?.let{return it}
        }
        missing(name)
    }

    protected fun theBarAndItsSettings(vararg themes:String){
        val routes=listOf(VoiceRouteChoice(1,"Phone speaker",2,false),VoiceRouteChoice(2,"Bluetooth headset",7,false))
        val quiet=VoiceState(phase="listening",ready=true,mic=true,micLevel=.12f,capturingAudio=true,volume=.8f,routes=routes)
        var state by mutableStateOf(quiet)
        for(theme in themes){
            shell("wm size 720x1560");shell("wm density 320");SystemClock.sleep(2000)
            lateinit var appearance:AksaraAppearanceController
            main{state=quiet;appearance=AksaraAppearanceController(context).apply{theme(theme)}}
            ActivityScenario.launch(VisualTestActivity::class.java).use{scenario->
                scenario.onActivity{it.setContent{CompositionLocalProvider(LocalAksaraAppearance provides appearance){VoiceScreen(state)}}}
                fun find(name:String)=seen(By.desc(name))?:missing("$name, $theme")
                find("Mute microphone");SystemClock.sleep(6000);shot("$theme-bar")
                if(theme=="light"){
                    main{state=quiet.copy(phase="paused",mic=false,micLevel=0f)}
                    SystemClock.sleep(1500);shot("$theme-muted");main{state=quiet}
                }
                tapUntil(By.desc("Voice settings"),By.text("Audio Device"),"settings, $theme")
                SystemClock.sleep(3000);shot("$theme-settings")
                val row=seen(By.text("Audio Device"))?:missing("settings, $theme")
                assertTrue("the settings stand above the bar",row.visibleBounds.bottom<=find("Mute microphone").visibleBounds.top)
                tapUntil(By.text("Audio Device"),By.text("Audio Diagnostics"),"devices, $theme")
                SystemClock.sleep(3000);shot("$theme-device")
                if(theme=="light"){
                    find("Voice settings").click()
                    assertTrue("the same button closes them",gone(By.text("Audio Diagnostics")))
                }
            }
        }
    }
}

/** The real service, notification and bar on Android. The conversation rests: nothing is recorded, sent or spoken. */
class VoiceSessionDeviceTest:VoicePageOnDevice(){
    @Test fun aConversationGoesOnBehindOtherAppsUntilStopIsTouched(){
        phone.uiAutomation.grantRuntimePermission(context.packageName,Manifest.permission.RECORD_AUDIO)
        phone.uiAutomation.grantRuntimePermission(context.packageName,Manifest.permission.POST_NOTIFICATIONS)
        ActivityScenario.launch(VisualTestActivity::class.java).use{
            main{assertTrue(VoiceConversation.start(context));VoiceConversation.makeRoom()}
            until("its service runs"){VoiceSessionService.running}
            until("its notification is shown"){notification()!=null}
            device.pressHome()
            // Longer than the look at the service that would end it.
            SystemClock.sleep(12_000)
            assertTrue("it goes on",VoiceConversation.live.value);assertTrue(VoiceSessionService.running)
            val shown=checkNotNull(notification())
            assertEquals("only Stop",1,shown.actions.size);assertNotNull("leads back",shown.contentIntent)
            shown.actions[0].actionIntent.send()
            until("Stop ends it"){!VoiceConversation.live.value}
            until("and its service"){!VoiceSessionService.running&&notification()==null}
        }
    }

    @Test fun theSettingsFitASmallPhoneAndALyingOne(){
        for((name,size) in listOf("small" to "640x1136","lying" to "1560x720")){
            shell("wm size $size");shell("wm density 320");SystemClock.sleep(2000)
            lateinit var appearance:AksaraAppearanceController
            main{appearance=AksaraAppearanceController(context).apply{theme("light")}}
            ActivityScenario.launch(VisualTestActivity::class.java).use{scenario->
                scenario.onActivity{it.setContent{CompositionLocalProvider(LocalAksaraAppearance provides appearance){VoiceScreen(VoiceState(phase="listening",ready=true,capturingAudio=true))}}}
                tapUntil(By.desc("Voice settings"),By.text("Language"),"settings, $name")
                SystemClock.sleep(3000);shot("$name-settings")
                val end=(seen(By.desc("Mute microphone"))?:missing("microphone, $name")).visibleBounds
                val title=(seen(By.text("Language"))?:missing("settings, $name")).visibleBounds
                assertFalse("$name: settings over the bar",android.graphics.Rect.intersects(title,end))
            }
        }
    }
}

class VoicePageLightTest:VoicePageOnDevice(){
    @Test fun theBarAndItsSettingsStandClearOfEachOther()=theBarAndItsSettings("light")
}

class VoicePageDarkAndGlassTest:VoicePageOnDevice(){
    @Test fun theBarAndItsSettingsStandClearOfEachOther()=theBarAndItsSettings("dark","default")
}
