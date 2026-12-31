package my.aksara.nativeapp

import android.content.pm.ShortcutManager
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.drawable.AdaptiveIconDrawable
import androidx.test.uiautomator.By
import my.aksara.nativeapp.core.design.AksaraAppearanceController
import my.aksara.nativeapp.core.design.AksaraThemeState
import org.junit.Assert.*
import org.junit.Test
import kotlin.math.hypot

/** Real installed resources, launcher shortcuts, and actual app surfaces on the disposable emulator. */
class BisikBrandingDeviceTest {
    @Test fun installedAdaptiveAssetAndShortcutDestinations():Unit=AppOnScreen().use{app->
        val context=app.app
        val drawable=context.packageManager.getApplicationIcon(context.packageName)
        assertTrue("Aksara launcher is adaptive",drawable is AdaptiveIconDrawable)
        for(style in listOf(R.style.Theme_Aksara_Launch,R.style.Theme_Aksara_Launch_Light)){
            val splash=context.resources.newTheme().apply{applyStyle(style,true)}
            val icon=android.util.TypedValue()
            assertTrue(splash.resolveAttribute(android.R.attr.windowSplashScreenAnimatedIcon,icon,true))
            assertEquals(R.drawable.bisik_launcher_foreground,icon.resourceId)
        }
        val src=BitmapFactory.decodeResource(context.resources,R.drawable.bisik_launcher_foreground,
            BitmapFactory.Options().apply{inScaled=false})
        assertEquals(648,src.width);assertEquals(648,src.height)
        var visible=0
        for(y in 0 until src.height)for(x in 0 until src.width){
            if(Color.alpha(src.getPixel(x,y))>=8){
                visible++
                assertTrue("Bisik outside adaptive safe mask",hypot(x+.5-324,y+.5-324)<=198)
            }
        }
        assertTrue("Bisik has visible colour artwork",visible>10_000)
        src.recycle()
        // Call the exact normal startup publication path and verify unchanged routes and IDs.
        app.main{NativeEntry.shortcuts(context)}
        val manager=context.getSystemService(ShortcutManager::class.java)
        val expected=listOf("chat","voice","linux","today").take(manager.maxShortcutCountPerActivity)
        assertEquals(expected.toSet(),manager.dynamicShortcuts.map{it.id.removePrefix("aksara_")}.toSet())
        manager.dynamicShortcuts.forEach{shortcut->
            assertEquals(shortcut.id.removePrefix("aksara_"),NativeEntry.parse(shortcut.intent)?.target)
        }
        app.device.pressHome()
        val launcher=app.device.launcherPackageName
        app.until("Android launcher foreground",15_000){app.device.currentPackageName==launcher}
        val label=By.text("Aksara")
        if(app.find(label)==null){
            val w=app.device.displayWidth;val h=app.device.displayHeight
            app.device.swipe(w/2,h*9/10,w/2,h/5,30)
        }
        val icon=app.see(label,30_000)
        app.shot("bisik-launcher-icon")
        icon.longClick()
        app.see(By.text("Chat Aksara"),30_000)
        expected.forEach{target->
            val title=mapOf("chat" to "Chat Aksara","voice" to "Voice Live","linux" to "Aksara Linux","today" to "Aksara Today").getValue(target)
            app.see(By.text(title),10_000)
        }
        app.shot("bisik-shortcut-menu")
        app.tap(By.text("Chat Aksara")){app.find(app.composer)!=null}
        assertEquals(context.packageName,app.device.currentPackageName)
        app.device.pressBack()
        Unit // JUnit test methods must return void, not UiDevice.pressBack()'s Boolean.
    }

    private fun revealAbout(app:AppOnScreen){
        app.until("About is reachable in Settings",30_000){
            if(app.find(By.text("About"))!=null)true
            else { val w=app.device.displayWidth;val h=app.device.displayHeight;app.device.swipe(w/2,h*4/5,w/2,h/3,24);false }
        }
    }

    @Test fun approvedChatAndDashboardAboutSurfacesAcrossThemes()=AppOnScreen().use{app->
        val original=app.main{AksaraThemeState.theme}
        try{
            app.open()
            for(theme in listOf("light","dark","default")){
                app.main{AksaraAppearanceController(app.app).theme(theme)}
                app.show()
                app.see(app.composer)
                app.see(By.res("bisik-header"))
                app.shot("bisik-main-chat-$theme")
                val dashboard=By.desc("Dashboard")
                app.tap(dashboard){app.find(By.res("dashboard-search"))!=null}
                app.see(By.text("Search Chats"));app.see(By.text("New Chat"))
                app.shot("bisik-chat-dashboard-$theme")
                app.device.pressBack()
                val settings=By.desc("Settings")
                app.tap(settings){app.find(By.text("Settings"))!=null}
                revealAbout(app)
                app.tap(By.text("About")){app.find(By.text("AKSARA"))!=null}
                app.see(By.text("AKSARA"));app.shot("bisik-about-aksara-$theme")
                app.device.pressBack();app.device.pressBack()
                app.tap(By.desc("Code")){app.find(dashboard)!=null&&app.find(app.composer)==null}
                assertTrue(app.see(By.res("workspace-nav-code")).isSelected)
                app.tap(dashboard){app.find(By.res("cortex-dashboard-search"))!=null}
                app.see(By.text("Search Tutorials"))
                app.shot("bisik-tutorial-dashboard-$theme")
                app.device.pressBack()
                app.tap(settings){app.find(By.text("Settings"))!=null}
                revealAbout(app)
                app.tap(By.text("About")){app.find(By.text("AKSARA CORTEX"))!=null}
                app.shot("bisik-about-cortex-$theme")
                app.device.pressBack();app.device.pressBack()
                app.shot("navigation-actual-$theme-code")
                app.tap(By.desc("Chat")){app.find(app.composer)!=null}
                assertTrue(app.see(By.res("workspace-nav-chat")).isSelected)
                app.shot("navigation-actual-$theme-chat")
                app.tap(By.desc("Core")){app.find(By.text("Persona"))!=null}
                assertTrue(app.see(By.res("workspace-nav-core")).isSelected)
                app.shot("navigation-actual-$theme-core")
                app.tap(By.desc("Explore")){app.find(By.res("dashboard-module-category-aksara"))!=null}
                assertTrue(app.see(By.res("workspace-nav-explore")).isSelected)
                app.tap(By.res("dashboard-module-category-aksara")){app.find(By.res("dashboard-module-music"))!=null}
                assertTrue(app.see(By.res("dashboard-module-category-aksara")).isSelected)
                app.shot("navigation-actual-$theme-playground")
                app.tap(By.res("dashboard-module-category-cortex")){app.find(By.res("dashboard-module-music"))==null}
                assertTrue(app.see(By.res("dashboard-module-category-cortex")).isSelected)
                app.shot("navigation-actual-$theme-cortex")
                app.tap(By.desc("Chat")){app.find(app.composer)!=null}
            }
        }finally{app.main{AksaraAppearanceController(app.app).theme(original)}}
    }
}
