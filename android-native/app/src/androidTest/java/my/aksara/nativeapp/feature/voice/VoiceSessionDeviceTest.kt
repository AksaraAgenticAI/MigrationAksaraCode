package my.aksara.nativeapp.feature.voice

import android.Manifest
import android.app.NotificationManager
import android.graphics.Bitmap
import android.os.SystemClock
import androidx.activity.compose.setContent
import androidx.compose.runtime.*
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.BySelector
import androidx.test.uiautomator.Configurator
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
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

/** The real service, notification and bar on Android. The conversation rests: nothing is recorded, sent or spoken. */
class VoiceSessionDeviceTest {
    private val phone=InstrumentationRegistry.getInstrumentation()
    private val context=phone.targetContext
    private val device=UiDevice.getInstance(phone)
    private fun shell(line:String)=phone.uiAutomation.executeShellCommand(line).use{android.os.ParcelFileDescriptor.AutoCloseInputStream(it).readBytes()}
    private fun main(work:()->Unit)=phone.runOnMainSync(work)
    private fun until(what:String,ms:Long=15_000,check:()->Boolean){
        val end=SystemClock.elapsedRealtime()+ms
        while(!check()){assertTrue(what,SystemClock.elapsedRealtime()<end);SystemClock.sleep(100)}
    }
    private fun notification()=context.getSystemService(NotificationManager::class.java).activeNotifications.firstOrNull{it.notification.channelId=="aksara_voice_session"}?.notification
    private fun shot(name:String)=File(File(context.getExternalFilesDir(null),"evidence").apply{mkdirs()},"voice-$name.png").outputStream().use{
        checkNotNull(phone.uiAutomation.takeScreenshot()){"no screenshot"}.compress(Bitmap.CompressFormat.PNG,100,it)}

    // The sound moves all the time, so the page is never idle; each look at it would wait ten seconds for that.
    private val patience=Configurator.getInstance().waitForIdleTimeout
    @Before fun look(){Configurator.getInstance().waitForIdleTimeout=500}
    @After fun leave(){Configurator.getInstance().waitForIdleTimeout=patience;main{VoiceConversation.end()};shell("wm size reset");shell("wm density reset");SystemClock.sleep(1500)}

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

    /** The emulator draws Sara in software, at times a second and a half for one frame, and can lose a tap meanwhile.
     * A lost one is tapped again, as a person would. What has to appear is found by what only the next page has. */
    private fun tapUntil(target:BySelector,next:BySelector):Boolean {
        repeat(4){
            device.findObject(target)?.click()
            if(device.wait(Until.hasObject(next),15_000))return true
        }
        return false
    }

    @Test fun theBarAndItsSettingsStandClearOfEachOther(){
        val routes=listOf(VoiceRouteChoice(1,"Phone speaker",2,false),VoiceRouteChoice(2,"Bluetooth headset",7,false))
        val quiet=VoiceState(phase="listening",ready=true,mic=true,micLevel=.12f,capturingAudio=true,volume=.8f,routes=routes)
        var state by mutableStateOf(quiet)
        for(theme in listOf("light","dark","default")){
            shell("wm size 720x1560");shell("wm density 320");SystemClock.sleep(2000)
            lateinit var appearance:AksaraAppearanceController
            main{state=quiet;appearance=AksaraAppearanceController(context).apply{theme(theme)}}
            ActivityScenario.launch(VisualTestActivity::class.java).use{scenario->
                scenario.onActivity{it.setContent{CompositionLocalProvider(LocalAksaraAppearance provides appearance){VoiceScreen(state)}}}
                fun find(name:String)=checkNotNull(device.wait(Until.findObject(By.desc(name)),20_000)?:device.findObject(By.text(name))){"$theme: no $name"}
                find("Mute microphone");SystemClock.sleep(6000);shot("$theme-bar")
                if(theme=="light"){
                    main{state=quiet.copy(phase="paused",mic=false,micLevel=0f)}
                    SystemClock.sleep(1500);shot("$theme-muted");main{state=quiet}
                }
                find("Voice settings").click()
                val row=checkNotNull(device.wait(Until.findObject(By.text("Audio Device")),20_000)){"$theme: no settings"}
                SystemClock.sleep(3000);shot("$theme-settings")
                assertTrue("the settings stand above the bar",row.visibleBounds.bottom<=find("Mute microphone").visibleBounds.top)
                assertTrue("$theme: no devices",tapUntil(By.text("Audio Device"),By.text("Audio Diagnostics")))
                SystemClock.sleep(3000);shot("$theme-device")
                if(theme=="light"){
                    find("Voice settings").click()
                    assertTrue("the same button closes them",device.wait(Until.gone(By.text("Audio Diagnostics")),20_000))
                }
            }
        }
    }

    @Test fun theSettingsFitASmallPhoneAndALyingOne(){
        for((name,size) in listOf("small" to "640x1136","lying" to "1560x720")){
            shell("wm size $size");shell("wm density 320");SystemClock.sleep(2000)
            lateinit var appearance:AksaraAppearanceController
            main{appearance=AksaraAppearanceController(context).apply{theme("light")}}
            ActivityScenario.launch(VisualTestActivity::class.java).use{scenario->
                scenario.onActivity{it.setContent{CompositionLocalProvider(LocalAksaraAppearance provides appearance){VoiceScreen(VoiceState(phase="listening",ready=true,capturingAudio=true))}}}
                checkNotNull(device.wait(Until.findObject(By.desc("Voice settings")),20_000)).click()
                assertTrue("$name: no settings",device.wait(Until.hasObject(By.text("Language")),20_000))
                SystemClock.sleep(3000);shot("$name-settings")
                val end=checkNotNull(device.findObject(By.desc("Mute microphone"))).visibleBounds
                val title=checkNotNull(device.findObject(By.text("Language"))){"$name: no settings"}.visibleBounds
                assertFalse("$name: settings over the bar",android.graphics.Rect.intersects(title,end))
            }
        }
    }
}
