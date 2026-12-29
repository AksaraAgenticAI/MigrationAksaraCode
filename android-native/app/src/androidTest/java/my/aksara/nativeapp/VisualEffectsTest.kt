package my.aksara.nativeapp

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.view.TextureView
import androidx.activity.compose.setContent
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ActivityScenario
import androidx.test.uiautomator.By
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.hazeSource
import kotlin.math.abs
import my.aksara.nativeapp.core.design.AksaraAppearanceController
import my.aksara.nativeapp.core.design.LocalAksaraAppearance
import my.aksara.nativeapp.feature.chat.ChatWallpaper
import my.aksara.nativeapp.feature.chat.LiveClock
import my.aksara.nativeapp.feature.chat.LivePainter
import my.aksara.nativeapp.feature.chat.LiveShaderWallpaper
import my.aksara.nativeapp.feature.chat.forgetLiveArtwork
import my.aksara.nativeapp.feature.chat.LiquidTouchController
import my.aksara.nativeapp.feature.chat.LiquidTouchLayer
import my.aksara.nativeapp.feature.chat.NativeResourceGovernor
import my.aksara.nativeapp.feature.chat.gravitySurface
import my.aksara.nativeapp.feature.chat.liquidTouchSource
import my.aksara.nativeapp.feature.chat.rememberChatGravity
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test

/**
 * Customize > Visual Effects in the real app. What runs is read from outside the features: the water's own surface and
 * thread, and Android's list of sensor listeners.
 */
class VisualEffectsTest {
    private val aksara=AppOnScreen()
    private val saved get()=aksara.app.getSharedPreferences("aksara_appearance_v1",Context.MODE_PRIVATE)

    @Before fun fresh(){saved.edit().remove("liquid_touch").remove("gravity_chat").commit()}
    @After fun restore(){
        aksara.shell("cmd battery reset");aksara.shell("settings put global low_power 0")
        aksara.close()
        saved.edit().remove("liquid_touch").remove("gravity_chat").commit()
    }

    private fun waterThreads()=Thread.getAllStackTraces().keys.count{it.name=="aksara-liquid"}
    private fun shakeListeners()=aksara.shell("dumpsys sensorservice").lines()
        .count{it.contains("feature.chat.GravitySensor")&&it.contains("WakeLockRefCount")}
    private fun running()="water threads=${waterThreads()}, shake listeners=${shakeListeners()}, extra work=${NativeResourceGovernor.allowExtraWork(aksara.app)}, effects=${NativeResourceGovernor.allowEffects(aksara.app)}, "+
        "available memory=${ActivityManager.MemoryInfo().also{aksara.app.getSystemService(ActivityManager::class.java).getMemoryInfo(it)}.run{"${availMem shr 20} of ${totalMem shr 20} MB, low=$lowMemory"}}"
    private fun stroke(){val w=aksara.device.displayWidth;val h=aksara.device.displayHeight
        aksara.device.swipe(w/4,h*6/10,w*3/4,h*6/10,30)}
    private fun waterMoves()=aksara.until("a finger stirs the water",detail=::running){
        stroke();aksara.view(TextureView::class.java)!=null&&waterThreads()==1}
    private fun waterRests(){
        repeat(3){stroke()}
        assertNull("No surface",aksara.view(TextureView::class.java))
        aksara.until("the water's thread is gone",detail=::running){waterThreads()==0}
    }
    private fun listeners(count:Int)=aksara.until("$count shake listener(s)",detail=::running){shakeListeners()==count}

    /** One answered question, so Main Chat has bubbles that could fall. */
    private fun conversation(){
        aksara.useFixedKeyboard()
        aksara.open()
        aksara.ask("Apa khabar").answer("Baik.")
        aksara.until("the answer",detail=aksara::situation){aksara.vm.state.value.let{!it.busy&&it.messages.lastOrNull()?.text=="Baik."}}
        if(aksara.keyboardHeight()>0)aksara.device.pressBack()
        aksara.until("the keyboard closes"){aksara.keyboardHeight()==0}
    }
    private fun customize(){
        aksara.tap(By.desc("Settings")){aksara.find(By.text("Customize"))!=null}
        aksara.tap(By.text("Customize")){aksara.find(By.text("Visual Effects"))!=null}
    }
    private fun leaveSettings(){
        aksara.device.pressBack();aksara.see(By.text("Notification"))
        aksara.device.pressBack();aksara.see(aksara.composer)
        aksara.until("Settings is closed"){aksara.find(By.text("Notification"))==null}
    }
    /** The switch of the row [name], as Android's accessibility describes it. */
    private fun control(name:String)=aksara.see(By.text(name)).visibleBounds.centerY().let{row->
        aksara.device.findObjects(By.checkable(true)).minBy{abs(it.visibleBounds.centerY()-row)}
    }
    private fun shown(name:String)=if(control(name).isChecked)"On" else "Off"
    private fun switch(name:String,to:String){
        control(name).click()
        aksara.until("$name is $to"){runCatching{shown(name)==to}.getOrDefault(false)}
    }

    @Test fun bothAreOnAtFirstAndEachSettingControlsOnlyItsOwnEffect(){
        conversation()
        waterMoves();listeners(1)
        customize()
        assertEquals("On",shown("Liquid Touch"));assertEquals("On",shown("Gravity Chat"))
        aksara.shot("visual-effects")
        switch("Liquid Touch","Off")
        assertEquals("On",shown("Gravity Chat"))
        leaveSettings()
        waterRests();listeners(1)
        customize();switch("Gravity Chat","Off");switch("Liquid Touch","On");leaveSettings()
        waterMoves();listeners(0)
        // A new window reads everything from storage again.
        aksara.show()
        waterMoves();listeners(0)
        assertEquals(true to false,AksaraAppearanceController(aksara.app).state.run{liquidTouch to gravityChat})
        customize()
        assertEquals("On",shown("Liquid Touch"));assertEquals("Off",shown("Gravity Chat"))
        switch("Gravity Chat","On");leaveSettings()
        listeners(1);waterMoves()
    }

    @Test fun aLowBatteryAndBatterySaverChangeNeitherSetting(){
        aksara.shell("cmd battery unplug");aksara.shell("cmd battery set level 5")
        // Android ignores Battery Saver on a charger and does not try again, and the power service learns of the unplugging later.
        aksara.until("the power service knows the charger is gone"){!aksara.shell("dumpsys power").contains("mIsPowered=true")}
        aksara.shell("settings put global low_power 1")
        aksara.until("Battery Saver is on"){aksara.app.getSystemService(android.os.PowerManager::class.java).isPowerSaveMode}
        // A shell can change what Android reports to apps, not the battery's own gauge.
        aksara.until("Android reports 5%"){aksara.app.registerReceiver(null,IntentFilter(Intent.ACTION_BATTERY_CHANGED))?.getIntExtra(BatteryManager.EXTRA_LEVEL,-1)==5}
        assertFalse("Other optional work still rests",NativeResourceGovernor.allowExtraWork(aksara.app))
        conversation()
        waterMoves();listeners(1)
        customize()
        assertEquals("On",shown("Liquid Touch"));assertEquals("On",shown("Gravity Chat"))
        switch("Liquid Touch","Off");leaveSettings()
        waterRests();listeners(1)
        // The end of Battery Saver does not switch anything on by itself either.
        aksara.shell("cmd battery reset");aksara.shell("settings put global low_power 0")
        aksara.until("Battery Saver is off"){!aksara.app.getSystemService(android.os.PowerManager::class.java).isPowerSaveMode}
        // Night mode ends with Battery Saver, so Android rebuilds the window; this host does not draw the app by itself.
        aksara.show()
        waterRests();listeners(1)
    }

    @Test fun leavingTheAppReleasesBothAndReturningRestoresOneOfEach(){
        conversation()
        repeat(2){
            waterMoves();listeners(1)
            aksara.screen.moveToState(Lifecycle.State.CREATED)
            listeners(0)
            aksara.until("the water's thread is gone",detail=::running){waterThreads()==0}
            aksara.screen.moveToState(Lifecycle.State.RESUMED)
            aksara.see(aksara.composer)
        }
        waterMoves();listeners(1)
    }

    @Test fun switchingManyTimesActsAtOnceAndLeavesNothingBehind(){
        val appearance=aksara.main{AksaraAppearanceController(aksara.app)}
        val liquid=LiquidTouchController()
        aksara.screen=ActivityScenario.launch(VisualTestActivity::class.java)
        aksara.screen.onActivity{it.setContent{CompositionLocalProvider(LocalAksaraAppearance provides appearance){
            val haze=remember{HazeState()}
            Box(Modifier.fillMaxSize()){
                ChatWallpaper(Modifier.fillMaxSize().hazeSource(haze))
                LiquidTouchLayer(liquid,appearance.state.liquidTouch,true,haze,Modifier.fillMaxSize())
                val gravity=rememberChatGravity(appearance.state.gravityChat,true,Unit){false}
                Box(Modifier.fillMaxSize().liquidTouchSource(liquid).gravitySurface(gravity))
            }
        }}}
        waterMoves();listeners(1)
        repeat(8){
            aksara.main{appearance.liquidTouch(false);appearance.gravityChat(false)}
            aksara.until("both stop",10_000,::running){waterThreads()==0&&shakeListeners()==0&&aksara.view(TextureView::class.java)==null}
            assertFalse(aksara.main{liquid.warm})
            aksara.main{appearance.gravityChat(true);appearance.liquidTouch(true)}
            waterMoves();listeners(1)
        }
        // Faster than a frame, ending as it began.
        aksara.main{repeat(21){i->appearance.liquidTouch(i%2==0);appearance.gravityChat(i%2==0)}}
        waterMoves();listeners(1)
        assertEquals(1,waterThreads())
    }

    /** The mean colour at the lower left, where the two pictures differ most and no kitten moves. */
    private fun corner():IntArray{
        val shot=androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().uiAutomation.takeScreenshot()
        val sum=LongArray(3);var count=0L
        for(y in shot.height*3/4 until shot.height*19/20 step 23)for(x in 8 until shot.width/3 step 23){
            val pixel=shot.getPixel(x,y);count++
            sum[0]+=(pixel shr 16 and 255).toLong();sum[1]+=(pixel shr 8 and 255).toLong();sum[2]+=(pixel and 255).toLong()
        }
        return IntArray(3){(sum[it]/count).toInt()}
    }
    private fun far(a:IntArray,b:IntArray)=(0..2).sumOf{abs(a[it]-b[it])}

    /** The kittens' eyes were once drawn over the picture of the mist, because the picture of the wallpaper before stayed. */
    @Test fun aLiveWallpaperNeverKeepsThePictureOfTheOneBefore(){
        val kittens="live:a_parliament_of_kittens";val mist="live:rose_in_the_mist"
        val wallpaper=androidx.compose.runtime.mutableStateOf(kittens)
        org.junit.Assume.assumeTrue(android.os.Build.VERSION.SDK_INT >= 33)
        aksara.screen=ActivityScenario.launch(VisualTestActivity::class.java)
        // The animated fog changes the mean colour even when it is the correct scene.
        // Compare the switching host against independently constructed real shader frames at
        // the same clock instant, not against a possibly transient still-photo bridge.
        val instant=LiveClock.now
        fun reference(id:String):IntArray {
            val painter=checkNotNull(LivePainter.load(aksara.app,id))
            val drawn=java.util.concurrent.atomic.AtomicBoolean(false)
            aksara.screen.onActivity{it.setContent{
                Canvas(Modifier.fillMaxSize()){
                    with(painter){paint(instant,null,0f,0f)}
                    drawn.set(true)
                }
            }}
            aksara.until("reference shader draws $id"){drawn.get()}
            // Wait for the submitted frame to reach the window before reading the screen.
            androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().waitForIdleSync()
            Thread.sleep(250)
            return corner()
        }
        val first=reference(kittens)
        val other=reference(mist)
        assertTrue("references are distinct ${first.toList()} ${other.toList()}",far(first,other)>60)
        // Discard decoded cache to exercise the actual asynchronous replacement path.
        forgetLiveArtwork()
        aksara.screen.onActivity{it.setContent{LiveShaderWallpaper(wallpaper.value,Modifier.fillMaxSize(),moving=false)}}
        fun expect(name:String,expected:IntArray,previous:IntArray){
            var actual=corner()
            aksara.until(name,detail={"${expected.toList()} ${actual.toList()}"}){
                actual=corner();far(expected,actual)<30 && far(previous,actual)>30
            }
        }
        expect("the kittens load",first,other)
        aksara.main{wallpaper.value=mist}
        expect("the mist replaces the kittens",other,first)
        repeat(3){
            aksara.main{wallpaper.value=kittens}
            expect("the kittens are back",first,other)
            aksara.main{wallpaper.value=mist}
            expect("the mist is back",other,first)
        }
    }
}
