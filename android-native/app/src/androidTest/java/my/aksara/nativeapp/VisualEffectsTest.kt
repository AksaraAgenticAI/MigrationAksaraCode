package my.aksara.nativeapp

import android.content.Context
import android.view.TextureView
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ActivityScenario
import androidx.test.uiautomator.By
import my.aksara.nativeapp.core.design.AksaraAppearanceController
import my.aksara.nativeapp.core.design.LocalAksaraAppearance
import my.aksara.nativeapp.feature.chat.ChatWallpaper
import org.junit.After
import org.junit.Assert.*
import org.junit.Test

/** Retirement gate: real chat interaction, no old cosmetic workers/listeners, static artwork switching. */
class VisualEffectsTest {
    private val aksara=AppOnScreen()

    @After fun restore(){aksara.close()}
    private fun stroke(){val w=aksara.device.displayWidth;val h=aksara.device.displayHeight
        aksara.device.swipe(w/4,h*6/10,w*3/4,h*6/10,30)}
    private fun assertNoDecorativeWork(){
        assertFalse(Thread.getAllStackTraces().keys.any{it.name=="aksara-liquid"})
        assertNull(aksara.view(TextureView::class.java))
        val sensors=aksara.shell("dumpsys sensorservice")
        assertFalse(sensors.contains("feature.chat.GravitySensor"))
        assertFalse(sensors.contains("core.design.AksaraTilt"))
    }
    @Test fun legacySettingsCannotReactivateRemovedEffects(){
        val saved=aksara.app.getSharedPreferences("aksara_appearance_v1",Context.MODE_PRIVATE)
        saved.edit().putBoolean("liquid_touch",true).putBoolean("gravity_chat",true).commit()
        try {
            aksara.useFixedKeyboard();aksara.open()
            aksara.ask("Apa khabar").answer("Baik.")
            aksara.until("answer"){aksara.vm.state.value.let{!it.busy&&it.messages.lastOrNull()?.text=="Baik."}}
            if(aksara.keyboardHeight()>0)aksara.device.pressBack()
            repeat(3){stroke()};assertNoDecorativeWork()
            aksara.tap(By.desc("Settings")){aksara.find(By.text("Customize"))!=null}
            aksara.tap(By.text("Customize")){aksara.find(By.text("Reset to Default"))!=null}
            for(label in listOf("Visual Effects","Liquid Touch","Gravity Chat"))assertNull(aksara.find(By.text(label)))
            aksara.shot("visual-effects")
            aksara.screen.moveToState(Lifecycle.State.CREATED)
            aksara.screen.moveToState(Lifecycle.State.RESUMED)
            assertNoDecorativeWork()
        } finally {saved.edit().remove("liquid_touch").remove("gravity_chat").commit()}
    }
    @Test fun staticArtworkChangesAndRemainsStill(){
        val appearance=aksara.main{AksaraAppearanceController(aksara.app).apply{theme("default");wallpaper("the_stillness_of_ivory")}}
        aksara.screen=ActivityScenario.launch(VisualTestActivity::class.java)
        aksara.screen.onActivity{it.setContent{CompositionLocalProvider(LocalAksaraAppearance provides appearance){ChatWallpaper(Modifier.fillMaxSize())}}}
        fun image():IntArray{
            androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().waitForIdleSync()
            val shot=androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().uiAutomation.takeScreenshot()
            return try { IntArray(40){i->shot.getPixel(8+i%5*(shot.width-16)/5,shot.height*3/4+i/5*(shot.height/4-8)/8)} } finally{shot.recycle()}
        }
        // The launcher window can still cover the first Compose frames.
        aksara.until("ivory artwork replaces launch window"){
            image().count { android.graphics.Color.red(it)>160 }>=30
        }
        val first=image();Thread.sleep(600);assertArrayEquals(first,image())
        aksara.main{appearance.wallpaper("rose_in_the_mist")}
        aksara.until("artwork changes"){!first.contentEquals(image())}
        val second=image();Thread.sleep(600);assertArrayEquals(second,image())
        aksara.main{appearance.wallpaper("the_stillness_of_ivory")}
        aksara.until("original still returns"){first.contentEquals(image())}
        assertNoDecorativeWork()
    }
}
