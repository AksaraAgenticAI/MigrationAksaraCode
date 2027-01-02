package my.aksara.nativeapp

import android.content.pm.ShortcutManager
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.drawable.AdaptiveIconDrawable
import android.graphics.Rect
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import androidx.core.view.children
import androidx.test.uiautomator.StaleObjectException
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
        // Pixel Launcher can put a *predicted* Aksara item in the hotseat.
        // Its long press is a prediction action, not the installed app shortcut menu.
        // Open All Apps and use the exact non-predicted installed application icon.
        val label=context.packageManager.getApplicationLabel(context.applicationInfo).toString()
        val installed=By.text(label).desc(label)
        // The launcher can miss a swipe while it is still coming forward. Each attempt starts from Home:
        // a second swipe inside All Apps would scroll past the icon instead.
        app.until("Aksara is in All Apps",60_000){
            if(app.find(installed)==null){
                app.device.pressHome();app.device.waitForIdle()
                val w=app.device.displayWidth;val h=app.device.displayHeight
                app.device.swipe(w/2,h*9/10,w/2,h/5,30)
            }
            app.device.wait(androidx.test.uiautomator.Until.hasObject(installed),5_000)
        }
        app.shot("bisik-launcher-icon")
        // A hierarchy dump invalidates UiObject2 snapshots; look it up again.
        app.see(installed,30_000).longClick()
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

    /** Actual AndroidView, not an inaccessible Compose testTag in UiAutomator. */
    private fun verifyHeader(app:AppOnScreen) {
        val left=app.see(By.desc("Dashboard")).visibleBounds
        val right=app.see(By.desc("Settings")).visibleBounds
        // The artwork, not his 64 dp place in the header: 80 dp by owner decision of 2027-01-01.
        val expected=(80*app.dp).toInt()
        val screenCentre=app.device.displayWidth/2
        app.until("decoded 80dp Bisik centered in the actual header",30_000){
            var found=false
            app.screen.onActivity{activity->
                fun search(v:View) {
                    if(v is ImageView && v.isShown && v.drawable!=null &&
                        kotlin.math.abs(v.width-expected)<=1 && kotlin.math.abs(v.height-expected)<=1){
                        val xy=IntArray(2);v.getLocationOnScreen(xy)
                        val cx=xy[0]+v.width/2;val cy=xy[1]+v.height/2
                        if(kotlin.math.abs(cx-screenCentre)<=2 &&
                            kotlin.math.abs(cy-left.centerY())<=2 &&
                            kotlin.math.abs(cy-right.centerY())<=2)found=true
                    }
                    (v as? ViewGroup)?.children?.forEach{search(it)}
                }
                search(activity.window.decorView)
            }
            found
        }
    }

    /** The Compose geometry/selection test independently checks selected semantics
     * and all palette modes. Here we also sample the real root's visible active pill.
     * Android's accessibility bridge does not export Tab selected to UiObject2. */
    private fun verifyActivePill(app:AppOnScreen,label:String){
        val destinations=listOf("Chat","Code","Core","Explore")
        app.until("visible active navigation pill for $label",15_000){
            try {
                val cells=destinations.associateWith{Rect(app.find(By.desc(it))?.visibleBounds?:return@until false)}
                val frame=app.instrumentation.uiAutomation.takeScreenshot()?:return@until false
                try {
                    fun sample(b:Rect)=frame.getPixel(b.left+(b.width()*.16).toInt(),b.centerY())
                    val selected=sample(cells.getValue(label))
                    val neighbor=sample(cells.getValue(destinations.first{it!=label}))
                    kotlin.math.abs(Color.red(selected)-Color.red(neighbor))+
                        kotlin.math.abs(Color.green(selected)-Color.green(neighbor))+
                        kotlin.math.abs(Color.blue(selected)-Color.blue(neighbor))>=6
                }finally{frame.recycle()}
            }catch(_:StaleObjectException){false}
        }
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
                verifyHeader(app)
                app.shot("bisik-main-chat-$theme")
                val dashboard=By.desc("Dashboard")
                app.tap(dashboard){app.find(By.text("Search Messages"))!=null}
                app.see(By.text("Search Messages"));app.see(By.desc("New Chat"))
                app.shot("bisik-chat-dashboard-$theme")
                app.device.pressBack()
                val settings=By.desc("Settings")
                app.tap(settings){app.find(By.text("Settings"))!=null}
                revealAbout(app)
                app.tap(By.text("About")){app.find(By.text("AKSARA"))!=null}
                app.see(By.text("AKSARA"));app.shot("bisik-about-aksara-$theme")
                app.device.pressBack();app.device.pressBack()
                app.tap(By.desc("Code")){app.find(dashboard)!=null&&app.find(app.composer)==null}
                verifyActivePill(app,"Code")
                app.tap(dashboard){app.find(By.text("Search Tutorials"))!=null}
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
                verifyActivePill(app,"Chat")
                app.shot("navigation-actual-$theme-chat")
                app.tap(By.desc("Core")){app.find(By.text("Persona"))!=null}
                verifyActivePill(app,"Core")
                app.shot("navigation-actual-$theme-core")
                app.tap(By.desc("Explore")){app.find(By.desc("Aksara Playground"))!=null}
                verifyActivePill(app,"Explore")
                app.tap(By.desc("Aksara Playground")){app.find(By.desc("Music"))!=null}
                app.see(By.desc("Music")) // actual Aksara grid, not accessibility bridge selection flag
                app.shot("navigation-actual-$theme-playground")
                app.tap(By.desc("Cortex Ubuntu LTS")){app.find(By.desc("Music"))==null}
                app.see(By.desc("Ubuntu")) // actual Cortex grid
                app.shot("navigation-actual-$theme-cortex")
                app.tap(By.desc("Chat")){app.find(app.composer)!=null}
            }
        }finally{app.main{AksaraAppearanceController(app.app).theme(original)}}
    }
}
