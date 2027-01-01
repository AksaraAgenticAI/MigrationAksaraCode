package my.aksara.nativeapp

import android.content.Intent
import android.graphics.BitmapFactory
import android.graphics.Rect
import android.os.SystemClock
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.test.uiautomator.By
import androidx.test.uiautomator.BySelector
import androidx.test.uiautomator.UiObject2
import java.io.File
import my.aksara.look.AksaraPalette
import my.aksara.nativeapp.core.design.AksaraAppearanceController
import my.aksara.nativeapp.core.design.AksaraThemeState
import my.aksara.nativeapp.feature.dashboard.DashboardModule
import my.aksara.nativeapp.feature.dashboard.DashboardModules
import my.aksara.nativeapp.feature.dashboard.moduleIntent
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

/** Actual installed module windows, no mocked artwork, content or network.
 * The tested labels are ordinary foreground roles, not media artwork/semantic badges.
 * Run on the disposable offline Forge emulator, never a user's live phone. */
class AndromedaAppearanceDeviceTest {
    private val modules=DashboardModules.all.filter{it.activity!=null}

    @Test fun nativeModulesInIvoryAndAfterThemeRecreation()=AppOnScreen().use{app->
        assertEquals("Disposable emulator only","1",app.shell("getprop ro.kernel.qemu").trim())
        withAppearance(app){
            // Light is the approved warm cream, not generic white or an isolated dark module.
            setAppearance(app,"light")
            modules.forEach{openModule(app,it,"light")}
            // Actual app's automatic palette on the owner's artwork.
            setAppearance(app,"default")
            modules.forEach{openModule(app,it,"ivory")}
            // The real integrated activities are recreated while their processes
            // may stay alive, so this tests preference refresh, not a process kill.
            setAppearance(app,"dark")
            modules.forEach{openModule(app,it,"dark")}
            setAppearance(app,"default")
            modules.forEach{openModule(app,it,"ivory-return")}
            setAppearance(app,"light")
            modules.forEach{openModule(app,it,"light-return")}
        }
    }

    @Test fun saraCharacterControlsInIvory()=AppOnScreen().use{app->
        assertEquals("Disposable emulator only","1",app.shell("getprop ro.kernel.qemu").trim())
        withAppearance(app){
            setAppearance(app,"default")
            app.open()
            app.tap(By.desc("Settings")){app.find(By.text("Customize"))!=null}
            app.tap(By.text("Customize")){app.find(By.text("Character"))!=null}
            app.tap(By.text("Character")){app.find(By.text("Where She Appears"))!=null}
            val marker=app.see(By.text("Where She Appears"))
            capture(app,"sara","ivory",marker,true)
        }
    }

    // Snapshot only the test's appearance settings. No account, history,
    // media, service or security settings are changed.
    private fun withAppearance(app:AppOnScreen,block:()->Unit){
        val prefs=app.app.getSharedPreferences("aksara_appearance_v1",0)
        val before=prefs.all.toMap()
        try{block()}finally{
            val edit=prefs.edit().clear()
            before.forEach{(key,value)->when(value){
                is String->edit.putString(key,value)
                is Boolean->edit.putBoolean(key,value)
                is Int->edit.putInt(key,value)
                is Long->edit.putLong(key,value)
                is Float->edit.putFloat(key,value)
                is Set<*>->edit.putStringSet(key,value.filterIsInstance<String>().toSet())
                else->Unit
            }}
            check(edit.commit())
        }
    }

    private fun setAppearance(app:AppOnScreen,theme:String){
        app.main{
            AksaraAppearanceController(app.app).apply{
                reset()
                this.theme(theme)
            }
            assertEquals(theme,AksaraThemeState.theme)
            assertEquals(when(theme){"dark"->Color.White;"light"->my.aksara.look.AksaraPalette.lightPrimary;else->Color.Black},AksaraThemeState.foreground)
        }
        // Ordinary commit barrier lets already queued owner preference writes
        // finish before the separately hosted module reads the new appearance.
        val prefs=app.app.getSharedPreferences("aksara_appearance_v1",0)
        assertTrue(prefs.edit().putString("forge_appearance_receipt",theme+"-"+SystemClock.uptimeMillis()).commit())
    }

    internal fun verifyColdTheme(app:AppOnScreen,theme:String){
        modules.forEach{openModule(app,it,"$theme-cold")}
    }

    internal fun verifyColdAutomaticInk(app:AppOnScreen){
        modules.forEach{openModule(app,it,"automatic-ink-restart")}
    }

    /** The pinned Mochy wizard is a multi-page local setup, not merely a
     * welcome screen. Exercise the real screens on the offline disposable
     * emulator with a synthetic profile, never a live account, import or pack.
     * Only these known local setup controls may be selected. */
    private fun openMochyLibrary(app:AppOnScreen):List<BySelector> {
        assertEquals("Disposable emulator only","1",app.shell("getprop ro.kernel.qemu").trim())
        assertEquals("Offline emulator only","1",app.shell("settings get global airplane_mode_on").trim())
        fun text(label:String)=app.find(By.text(label))
        fun click(label:String):Boolean=text(label)?.takeIf{it.isEnabled}?.let{it.click();true}?:false
        // In pinned Mochy the text can be enabled independently of its actual
        // clickable parent (notably the disabled Terms Continue button).
        fun control(label:String):UiObject2?=text(label)?.let{node->
            generateSequence(node){it.parent}.firstOrNull{it.isClickable}
        }?.takeIf{it.isEnabled}
        // The actual pinned bottom-tab title (Screens.Library) is Your Library.
        val nav=By.desc("Your Library")
        val pageMarkers=listOf(By.text("Library"),By.text("Search your library"),By.text("Search your local music"),
            By.text("Search offline music"),By.text("Library songs will show up here"),By.text("Your playlists will show up here"))
        app.until("actual Mochy Library navigation after local setup",120_000){
            if(pageMarkers.any{app.find(it)!=null})return@until true
            when {
                click("Tap anywhere to continue")->Unit
                text("Terms of Use")!=null->{
                    // The packaged terms screen is local. This agreement is
                    // exercised only for a disposable synthetic installation.
                    val proceed=control("Continue")
                    if(proceed!=null)proceed.click() else {
                        val agree=control("I've read all of this and I agree")
                        if(agree!=null){
                            agree.click()
                            // The agreement is a local toggle. Never toggle it
                            // again while the button is becoming enabled.
                            app.until("Mochy local terms agreement enables Continue",10_000){control("Continue")!=null}
                        }else{
                            val terms=app.find(By.clazz("android.widget.ScrollView").scrollable(true))
                            if(terms!=null){
                                val b=terms.visibleBounds
                                app.device.swipe(b.centerX(),b.top+b.height()/2,b.centerX(),b.top+16,24)
                            }
                        }
                    }
                }
                click("I'm new to Mochy")->Unit
                text("Importing music")!=null->click("Skip")
                text("Let's create your profile!")!=null->{
                    val field=app.find(By.clazz("android.widget.EditText"))
                    if(field!=null&&field.text!="Forge"){field.text="Forge";SystemClock.sleep(250)}
                    click("Next")
                }
                text("Disable Blur")!=null->if(!click("no, continue"))click("continue") // leave the existing optical choice untouched
                click("nah, skip. I'll stay offline")->Unit
                click("Skip tutorial")->Unit
                click("Skip")->Unit
                else->app.find(nav)?.let{node->
                    generateSequence(node){it.parent}.firstOrNull{it.isClickable&&it.isEnabled}?.click()
                }
            }
            SystemClock.sleep(750)
            false
        }
        return pageMarkers
    }

    /** Warden has a separate first-run flow. Decline VPN and notification
     * permissions; never enable protection or leave the test app for settings. */
    private fun openWardenHome(app:AppOnScreen):List<BySelector>{
        val home=By.text("Protection is off")
        app.until("actual Warden home with protection off",30_000){
            if(app.find(home)!=null)return@until true
            val action=when{
                app.find(By.text("Skip intro"))!=null->By.text("Skip intro")
                app.find(By.text("Allow the local VPN"))!=null->By.text("Not now")
                app.find(By.text("One quiet notification"))!=null->By.text("Not now")
                app.find(By.text("Finish"))!=null->By.text("Finish")
                else->null
            }
            action?.let{app.find(it)}?.let{node->
                generateSequence(node){it.parent}.firstOrNull{it.isClickable&&it.isEnabled}?.click()
            }
            SystemClock.sleep(900)
            false
        }
        return listOf(By.text("Warden"),home)
    }

    private fun openModule(app:AppOnScreen,module:DashboardModule,phase:String){
        val component=checkNotNull(module.activity)
        val intent=moduleIntent(app.app,component).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        app.app.startActivity(intent)
        val namespace=component.substringBeforeLast('.')
        app.until("active ${module.id} window",30_000,{
            app.shell("dumpsys activity activities").lineSequence().filter{"ResumedActivity" in it}.joinToString("\n")
        }){
            app.device.currentPackageName==app.app.packageName&&
                app.shell("dumpsys activity activities").lineSequence().any{
                    ("topResumedActivity" in it||"mResumedActivity" in it)&&namespace in it
                }
        }
        val candidates=when(module.id){
            // Library is an ordinary wallpaper surface, unlike the album-art hero.
            "music"->openMochyLibrary(app)
            "editor"->listOf(By.text("Editor"),By.text("New project"),By.text("Projects"))
            "firewall"->openWardenHome(app)
            "browser"->listOf(By.text("Search or enter address"),By.text("Bookmarks"),By.text("Recent"),By.desc("Search or enter address"))
            // Offline service availability is not inferred. Only the visible
            // app's ordinary chrome/tab text is evaluated.
            "streaming"->listOf(By.text("Live"),By.text("Trending"),By.text("Subscriptions"),By.text("Bookmarks"),By.text("Settings"),By.text("Stream"))
            else->error("Missing acceptance marker for ${module.id}")
        }
        var marker:UiObject2?=null
        app.until("ordinary ${module.id} label",30_000){
            marker=candidates.firstNotNullOfOrNull(app::find)
            marker!=null
        }
        SystemClock.sleep(900)
        // Re-read after settling to avoid using a stale composition node.
        marker=candidates.firstNotNullOfOrNull(app::find)?:marker
        val cold=phase=="automatic-ink-restart"
        capture(app,module.id,phase,checkNotNull(marker),!phase.startsWith("dark"))
        if(module.id=="editor"&&phase=="dark")verifyEditorDarkCaption(app)
        if(cold){
            // Shared Dashboard icon is ordinary chrome, not selection or album art.
            val dashboard=app.see(By.desc("Dashboard"),30_000)
            capture(app,module.id,"automatic-ink-restart-icon",dashboard,true)
        }
        // The next CLEAR_TASK launch replaces this window. An asynchronous HOME
        // transition can overtake it and put Launcher above the actual module.
    }

    /** The Editor title uses the unattenuated global foreground. The secondary
     * caption deliberately draws pageDim at 70% alpha, so test its actual
     * readable contrast separately instead of misclassifying it as pure white. */
    private fun verifyEditorDarkCaption(app:AppOnScreen){
        val caption=app.see(By.text("Powered By Concat"))
        val bounds=Rect(caption.visibleBounds)
        val folder=File(app.app.getExternalFilesDir(null),"evidence")
        val bitmap=checkNotNull(BitmapFactory.decodeFile(File(folder,"andromeda-editor-dark.png").absolutePath))
        try{
            check(bounds.intersect(0,0,bitmap.width,bitmap.height)&&bounds.width()>0&&bounds.height()>0)
            val pixels=IntArray(bounds.width()*bounds.height())
            bitmap.getPixels(pixels,0,bounds.width(),bounds.left,bounds.top,bounds.width(),bounds.height())
            val background=checkNotNull(pixels.asIterable().groupingBy{it}.eachCount().maxByOrNull{it.value}).key
            val backgroundLuminance=android.graphics.Color.luminance(background)
            val minimum=maxOf(5,pixels.size/500)
            val readable=pixels.count{(android.graphics.Color.luminance(it)+.05f)/(backgroundLuminance+.05f)>=4.5f}
            val passed=backgroundLuminance<.1f&&readable>=minimum
            File(folder,"andromeda-editor-dark-caption.contrast.json").writeText(JSONObject()
                .put("label","Powered By Concat").put("left",bounds.left).put("top",bounds.top)
                .put("right",bounds.right).put("bottom",bounds.bottom)
                .put("backgroundArgb",background).put("backgroundLuminance",backgroundLuminance.toDouble())
                .put("minimumContrast",4.5).put("readablePixels",readable).put("requiredPixels",minimum)
                .put("passed",passed).toString())
            assertTrue("Secondary Editor caption contrast: readable=$readable min=$minimum background=$backgroundLuminance",passed)
        }finally{bitmap.recycle()}
    }

    private fun capture(app:AppOnScreen,module:String,phase:String,marker:UiObject2,darkInk:Boolean){
        val folder=File(app.app.getExternalFilesDir(null),"evidence").apply{mkdirs()}
        val name="andromeda-$module-$phase"
        val png=File(folder,"$name.png")
        val xml=File(folder,"$name.xml")
        val bounds=Rect(marker.visibleBounds)
        val label=marker.text?.takeIf{it.isNotBlank()}?:marker.contentDescription?.takeIf{it.isNotBlank()}?:module
        assertTrue("No real screenshot: $name",app.device.takeScreenshot(png))
        xml.outputStream().use{app.device.dumpWindowHierarchy(it)}
        check(png.length()>24&&xml.length()>0)
        val bitmap=checkNotNull(BitmapFactory.decodeFile(png.absolutePath)){"Unreadable screenshot $name"}
        try{
            check(bounds.intersect(0,0,bitmap.width,bitmap.height)&&bounds.width()>0&&bounds.height()>0)
            val pixels=IntArray(bounds.width()*bounds.height())
            bitmap.getPixels(pixels,0,bounds.width(),bounds.left,bounds.top,bounds.width(),bounds.height())
            // Dark glyph cores are distinguishable from the subtle shadow of
            // white text; Ivory is warm, so near-white neutral cores do not
            // count the cream background itself. Anti-aliased edges are ignored.
            var dark=0;var light=0;var warm=0;var blue=0
            pixels.forEach{pixel->
                val r=android.graphics.Color.red(pixel);val g=android.graphics.Color.green(pixel);val b=android.graphics.Color.blue(pixel)
                if(maxOf(r,g,b)<80)dark++
                if(minOf(r,g,b)>235)light++
                if(r>=200&&g>=185&&b>=155&&r-b>=10)warm++
                if(b-r>=24&&b-g>=12)blue++
            }
            val enough=maxOf(5,pixels.size/500)
            val background=pixels.asIterable().groupingBy{it}.eachCount().maxByOrNull{it.value}!!.key
            val backgroundLuminance=android.graphics.Color.luminance(background)
            val isIcon=phase.endsWith("-icon")
            val minimumContrast=if(isIcon)3f else 4.5f
            val readable=pixels.count{pixel->
                val l=android.graphics.Color.luminance(pixel)
                (maxOf(l,backgroundLuminance)+.05f)/(minOf(l,backgroundLuminance)+.05f)>=minimumContrast
            }
            // A flat Light control may use the approved #FFFCF8 surface, which
            // is both warmer than pure white and counted as near-white above.
            // The modal background must match a shared Light surface. Count
            // independently contrasting dark glyph cores, not background pixels.
            val flatLight=phase=="light"||phase=="light-return"||phase=="light-cold"
            val approvedLightSurface=background in setOf(
                AksaraPalette.lightBackground.toArgb(),AksaraPalette.lightSurface.toArgb(),
                AksaraPalette.lightSecondarySurface.toArgb(),AksaraPalette.lightSelectedSurface.toArgb())
            val readableDark=pixels.count{pixel->
                val l=android.graphics.Color.luminance(pixel)
                maxOf(android.graphics.Color.red(pixel),android.graphics.Color.green(pixel),android.graphics.Color.blue(pixel))<80&&
                    l<backgroundLuminance&&(backgroundLuminance+.05f)/(l+.05f)>=minimumContrast
            }
            val palettePassed=if(flatLight)darkInk&&approvedLightSurface&&readableDark>=enough
                else if(darkInk)dark>=enough&&warm>=enough&&dark>=light else light>=enough
            val retiredBlueAbsent=!phase.startsWith("automatic-ink-restart")||blue<enough
            val passed=palettePassed&&readable>=enough&&retiredBlueAbsent
            File(folder,"$name.appearance.json").writeText(JSONObject()
                .put("module",module).put("phase",phase).put("label",label)
                .put("width",bitmap.width).put("height",bitmap.height)
                .put("left",bounds.left).put("top",bounds.top).put("right",bounds.right).put("bottom",bounds.bottom)
                .put("darkGlyphPixels",dark).put("lightGlyphPixels",light).put("warmBackgroundPixels",warm)
                .put("blueGlyphPixels",blue).put("expectedBlueInk",false)
                .put("requiredPixels",enough).put("expectedDarkInk",darkInk)
                .put("backgroundArgb",background).put("approvedLightSurface",approvedLightSurface)
                .put("readableDarkGlyphPixels",readableDark)
                .put("backgroundLuminance",backgroundLuminance.toDouble()).put("minimumContrast",minimumContrast.toDouble())
                .put("readablePixels",readable).put("passed",passed).toString())
            assertTrue("Ordinary foreground $module $phase [$label] dark=$dark light=$light warm=$warm blue=$blue readable=$readable min=$enough",passed)
        }finally{bitmap.recycle()}
    }
}


/** Paired with the next test by Forge, which force-stops the disposable app in between.
 * No personal data or media. Ordinary preferences are written through the real owner. */
class AppearanceColdRestartSetupTest {
    @Test fun setLegacyOwnerSwatches()=AppOnScreen().use{app->
        assertEquals("Disposable emulator only","1",app.shell("getprop ro.kernel.qemu").trim())
        app.main{
            AksaraAppearanceController(app.app).apply{
                reset()
                theme("default") // explicit Ivory, not the default Light theme
            }
            // Simulate an older build's stored swatches awaiting migration.
            assertTrue(app.app.getSharedPreferences("aksara_appearance_v1",0).edit()
                .putString("icon","000000").putString("accent","79B9EF")
                .putBoolean("custom_icon_ink",true).putBoolean("custom_font_ink",true)
                .remove("automatic_ink_v1").commit())
        }
        assertTrue(app.app.getSharedPreferences("aksara_appearance_v1",0).edit()
            .putString("forge_appearance_receipt","cold-swatch").commit())
    }
}
class AppearanceColdRestartVerificationTest {
    @Test fun realModuleColdStartClearsLegacySwatches()=AppOnScreen().use{app->
        assertEquals("Disposable emulator only","1",app.shell("getprop ro.kernel.qemu").trim())
        val prefs=app.app.getSharedPreferences("aksara_appearance_v1",0)
        assertEquals("cold-swatch",prefs.getString("forge_appearance_receipt",null))
        try{
            val bundle=checkNotNull(app.app.contentResolver.call(
                android.net.Uri.parse("content://${app.app.packageName}.appearance"),"snapshot",null,null))
            assertEquals(0xFF000000.toInt(),bundle.getInt("iconArgb"))
            assertEquals(0xFF000000.toInt(),bundle.getInt("textArgb"))
            assertFalse(bundle.getBoolean("customFontInk"))
            assertFalse(bundle.getBoolean("customIconInk"))
            assertFalse(prefs.contains("icon"));assertFalse(prefs.contains("accent"))
            assertFalse(prefs.contains("custom_icon_ink"));assertFalse(prefs.contains("custom_font_ink"))
            assertTrue(prefs.getBoolean("automatic_ink_v1",false))
            assertEquals("default",prefs.getString("theme",null))
            assertEquals("default",bundle.getString("theme"))
            assertEquals("cold-swatch",prefs.getString("forge_appearance_receipt",null))
            AndromedaAppearanceDeviceTest().verifyColdAutomaticInk(app)
        }finally{
            app.main{AksaraAppearanceController(app.app).reset()}
            prefs.edit().remove("forge_appearance_receipt").commit()
        }
    }
}

/** Separate setup/verification instrumentations; Forge force-stops the package
 * (including all integrated processes) without clearing data between them. */
private fun prepareColdFlatTheme(theme:String)=AppOnScreen().use{app->
    assertEquals("Disposable emulator only","1",app.shell("getprop ro.kernel.qemu").trim())
    app.main{AksaraAppearanceController(app.app).apply{reset();this.theme(theme)}}
    val prefs=app.app.getSharedPreferences("aksara_appearance_v1",0)
    assertTrue(prefs.edit().putString("forge_appearance_receipt","cold-$theme").commit())
}
private fun verifyColdFlatTheme(theme:String)=AppOnScreen().use{app->
    assertEquals("Disposable emulator only","1",app.shell("getprop ro.kernel.qemu").trim())
    val prefs=app.app.getSharedPreferences("aksara_appearance_v1",0)
    assertEquals("cold-$theme",prefs.getString("forge_appearance_receipt",null))
    try{
        val snapshot=checkNotNull(app.app.contentResolver.call(android.net.Uri.parse("content://${app.app.packageName}.appearance"),"snapshot",null,null))
        assertEquals(theme,snapshot.getString("theme"))
        val ink=if(theme=="light")0xFF211E1B.toInt() else 0xFFFFFFFF.toInt()
        assertEquals(ink,snapshot.getInt("textArgb"))
        assertEquals(ink,snapshot.getInt("iconArgb"))
        assertFalse(snapshot.getBoolean("customFontInk"));assertFalse(snapshot.getBoolean("customIconInk"))
        AndromedaAppearanceDeviceTest().verifyColdTheme(app,theme)
    }finally{
        app.main{AksaraAppearanceController(app.app).reset()}
        prefs.edit().remove("forge_appearance_receipt").commit()
    }
}
class AppearanceColdLightSetupTest {
    @Test fun persistLight()=prepareColdFlatTheme("light")
}
class AppearanceColdLightVerificationTest {
    @Test fun restoreLightAndOpenModules()=verifyColdFlatTheme("light")
}
class AppearanceColdDarkSetupTest {
    @Test fun persistDark()=prepareColdFlatTheme("dark")
}
class AppearanceColdDarkVerificationTest {
    @Test fun restoreDarkAndOpenModules()=verifyColdFlatTheme("dark")
}
