package my.aksara.nativeapp

import android.content.ContentValues
import android.content.Intent
import android.graphics.BitmapFactory
import android.graphics.Rect
import android.os.SystemClock
import android.provider.MediaStore
import androidx.test.uiautomator.By
import androidx.test.uiautomator.BySelector
import androidx.test.uiautomator.UiObject2
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import my.aksara.nativeapp.core.design.AksaraAppearanceController
import my.aksara.nativeapp.feature.dashboard.DashboardModules
import my.aksara.nativeapp.feature.dashboard.moduleIntent
import org.json.JSONObject
import kotlin.math.pow
import org.junit.Assert.*
import org.junit.Test

/** Real hosted Mochy windows; exclusively a disposable offline Forge installation. */
class MochyAppearanceDeviceTest {
    @Test fun threeAppearanceModesAndInteractiveNavigation()=AppOnScreen().use{app->
        guard(app)
        try {
            for (theme in listOf("light","dark","default")) {
                appearance(app,theme)
                launch(app)
                openMochyLibrary(app)
                sample(app,theme,"library-selected-chip",app.see(By.text("All")),false)
                sample(app,theme,"library-other-chip",app.see(By.text("Local")),false)
                sample(app,theme,"library-nav",app.see(By.desc("Your Library")),false)
                nav(app,"Search",By.text("Search"))
                sample(app,theme,"search",app.see(By.text("Search")),false)
                nav(app,"Settings",By.text("What you want to do?"))
                sample(app,theme,"profile-heading",app.see(By.text("What you want to do?")),false)
                sample(app,theme,"profile-module-store",app.see(By.text("Module store")),false)
                nav(app,"Home",By.desc("Mochy"))
                sample(app,theme,"home-hero-header",app.see(By.desc("Mochy")),true)
                // Capture navigation separately from artwork: an album cover must not tint standard chrome.
                sample(app,theme,"home-nav",app.see(By.desc("Home")),false)
            }
        } finally {
            app.main{AksaraAppearanceController(app.app).reset()}
        }
    }

    @Test fun zRealImportedSilentAudioMiniAndFullPlayer()=AppOnScreen().use{app->
        guard(app)
        // Original zero-amplitude PCM fixture, no network, protected music or provider playback.
        val name="AksaraForgeSilence"
        val uri=checkNotNull(app.app.contentResolver.insert(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
            ContentValues().apply {
                put(MediaStore.Audio.Media.DISPLAY_NAME,"$name.wav")
                put(MediaStore.Audio.Media.MIME_TYPE,"audio/wav")
                put(MediaStore.Audio.Media.RELATIVE_PATH,"Music/AksaraForge")
            }))
        try {
            val count=120 * 8000 * 2
            val h=ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN)
            h.put("RIFF".toByteArray()).putInt(count+36).put("WAVEfmt ".toByteArray())
                .putInt(16).putShort(1).putShort(1).putInt(8000).putInt(16000).putShort(2).putShort(16)
                .put("data".toByteArray()).putInt(count)
            checkNotNull(app.app.contentResolver.openOutputStream(uri)).use{out->
                out.write(h.array())
                val silence=ByteArray(16000)
                repeat(120){out.write(silence)}
            }
            appearance(app,"light")
            launch(app)
            openMochyLibrary(app)
            val component=checkNotNull(DashboardModules.all.first{it.id=="music"}.activity)
            app.app.startActivity(moduleIntent(app.app,component).apply{
                action=Intent.ACTION_SEND
                type="audio/wav"
                putExtra(Intent.EXTRA_STREAM,uri)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
            })
            for(theme in listOf("light","dark","default")) {
                if(theme!="light") {
                    appearance(app,theme)
                    launch(app)
                }
                openMochyLibrary(app)
                app.see(By.text("All")).click()
                app.until("local library song collection",30_000){app.find(By.text("Songs"))!=null}
                app.see(By.text("Songs")).click()
                // All three modes use the same imported persistent file and the real library/playback path.
                val track=app.device.findObjects(By.text(name)).minByOrNull{it.visibleBounds.centerY()}
                    ?:app.see(By.text(name),30_000)
                track.click()
                app.until("actual local mini player",25_000){
                    app.device.findObjects(By.text(name)).any{it.visibleBounds.centerY()>app.device.displayHeight*.70}
                }
                val mini=app.device.findObjects(By.text(name)).maxByOrNull{it.visibleBounds.centerY()}!!
                sample(app,theme,"mini-player",mini,false)
                mini.click()
                app.until("full native player title",25_000){
                    // Require the lower mini title to disappear; a mere visible background track row is not success.
                    app.device.findObjects(By.text(name)).let{titles->
                        titles.isNotEmpty()&&titles.none{it.visibleBounds.centerY()>app.device.displayHeight*.85}
                    }
                }
                val full=app.device.findObjects(By.text(name)).maxByOrNull{it.visibleBounds.centerY()}!!
                sample(app,theme,"full-player",full,true)
            }
        } finally {
            app.app.contentResolver.delete(uri,null,null)
            app.main{AksaraAppearanceController(app.app).reset()}
        }
    }

    private fun guard(app:AppOnScreen) {
        assertEquals("Disposable emulator only","1",app.shell("getprop ro.kernel.qemu").trim())
        assertEquals("Offline emulator only","1",app.shell("settings get global airplane_mode_on").trim())
    }
    private fun appearance(app:AppOnScreen,theme:String) {
        app.main{AksaraAppearanceController(app.app).apply{reset();theme(theme)}}
        check(app.app.getSharedPreferences("aksara_appearance_v1",0).edit()
            .putString("forge_appearance_receipt",theme+SystemClock.uptimeMillis()).commit())
    }
    private fun launch(app:AppOnScreen) {
        val component=checkNotNull(DashboardModules.all.first{it.id=="music"}.activity)
        app.app.startActivity(moduleIntent(app.app,component).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
        app.until("native Mochy foreground",30_000){
            app.device.currentPackageName==app.app.packageName &&
                app.shell("dumpsys activity activities").lineSequence().any{
                    ("topResumedActivity" in it||"mResumedActivity" in it)&&component.substringBeforeLast('.') in it
                }
        }
    }
    private fun nav(app:AppOnScreen,label:String,marker:BySelector) {
        app.tap(By.desc(label)){app.find(marker)!=null}
        app.see(marker,30_000)
        SystemClock.sleep(700)
    }
    private fun sample(app:AppOnScreen,theme:String,name:String,node:UiObject2,media:Boolean) {
        val bounds=Rect(node.visibleBounds)
        val folder=File(app.app.getExternalFilesDir(null),"evidence").apply{mkdirs()}
        val png=File(folder,"mochy-$theme-$name.png")
        assertTrue("Real screenshot $name",app.device.takeScreenshot(png))
        File(folder,"mochy-$theme-$name.xml").outputStream().use{app.device.dumpWindowHierarchy(it)}
        val bitmap=checkNotNull(BitmapFactory.decodeFile(png.absolutePath))
        try {
            assertTrue(bounds.intersect(0,0,bitmap.width,bitmap.height))
            val pixels=IntArray(bounds.width()*bounds.height())
            bitmap.getPixels(pixels,0,bounds.width(),bounds.left,bounds.top,bounds.width(),bounds.height())
            var dark=0;var light=0;var warm=0
            pixels.forEach { p->
                val r=android.graphics.Color.red(p); val g=android.graphics.Color.green(p); val b=android.graphics.Color.blue(p)
                if(maxOf(r,g,b)<85)dark++
                if(minOf(r,g,b)>220)light++
                if(r>=175&&g>=155&&b>=125&&r-b>=8)warm++
            }
            val min=maxOf(3,pixels.size/750)
            fun channel(v:Int):Double {
                val s=v/255.0
                return if(s<=.04045)s/12.92 else ((s+.055)/1.055).pow(2.4)
            }
            fun luminance(p:Int)=.2126*channel(android.graphics.Color.red(p))+
                .7152*channel(android.graphics.Color.green(p))+.0722*channel(android.graphics.Color.blue(p))
            // Quantized modal local backing (artwork/optical backgrounds vary), then use the
            // median measured luminance of pixels in that bin, not a synthetic reference swatch.
            fun bucket(p:Int)=((android.graphics.Color.red(p) shr 4) shl 8) or
                ((android.graphics.Color.green(p) shr 4) shl 4) or (android.graphics.Color.blue(p) shr 4)
            val counts=IntArray(4096)
            pixels.forEach{counts[bucket(it)]++}
            val backingBin=counts.indices.maxByOrNull{counts[it]}!!
            val backingValues=pixels.filter{bucket(it)==backingBin}.map(::luminance).sorted()
            val backing=backingValues[backingValues.size/2]
            val threshold=if(name.endsWith("-nav")||name.endsWith("-header"))3.0 else 4.5
            val contrastPixels=pixels.count{p->
                val ink=luminance(p)
                (maxOf(ink,backing)+.05)/(minOf(ink,backing)+.05)>=threshold
            }
            // Media can be light or dark. Flat ordinary surfaces must still be in the host palette.
            // Glass keeps its real optical backing rather than pretending it is opaque.
            val paletteOk= when {
                media || theme=="default" -> if(backing<.35)light>=min else dark>=min
                theme=="dark" -> light>=min && dark>=min
                else -> dark>=min && warm>=min
            }
            val ok=paletteOk&&contrastPixels>=min
            File(folder,"mochy-$theme-$name.appearance.json").writeText(JSONObject()
                .put("theme",theme).put("surface",name).put("media",media)
                .put("backingLuminance",backing).put("contrastThreshold",threshold)
                .put("readableGlyphPixels",contrastPixels).put("requiredPixels",min)
                .put("darkPixels",dark).put("lightPixels",light).put("warmPixels",warm).put("passed",ok).toString())
            assertTrue("Mochy $theme/$name backing=$backing contrast=$contrastPixels threshold=$threshold dark=$dark light=$light warm=$warm min=$min",ok)
        } finally {bitmap.recycle()}
    }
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

}
