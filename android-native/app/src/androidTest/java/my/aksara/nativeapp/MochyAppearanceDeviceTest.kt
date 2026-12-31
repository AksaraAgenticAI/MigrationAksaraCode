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
import androidx.test.uiautomator.StaleObjectException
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
                sampleBounds(app,theme,"library-nav",selectedNavBounds(app,2),false)
                nav(app,"Search",1,By.text("Search"))
                sample(app,theme,"search",app.see(By.text("Search")),false)
                nav(app,"Settings",3,By.text("What you want to do?"))
                sample(app,theme,"profile-heading",app.see(By.text("What you want to do?")),false)
                sample(app,theme,"profile-module-store",app.see(By.text("Module store")),false)
                nav(app,"Home",0,By.desc("Mochy"))
                sample(app,theme,"home-hero-header",app.see(By.desc("Mochy")),true)
                // Capture navigation separately from artwork: an album cover must not tint standard chrome.
                sampleBounds(app,theme,"home-nav",selectedNavBounds(app,0),false)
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
                if(theme=="light") {
                    openMochyLibrary(app)
                    app.see(By.text("All")).click()
                    app.until("local library song collection",30_000){app.find(By.text("Songs"))!=null}
                    app.see(By.text("Songs")).click()
                    // Start the real imported track only once, from its genuine local song row.
                    val track=awaitBounds(app,"imported local song row"){
                        if(app.find(By.text("All Songs"))==null || navCells(app)==null) null
                        else app.device.findObjects(By.text(name)).firstNotNullOfOrNull{node->
                            val row=node.parent
                            if(row?.isClickable==true && row.isLongClickable &&
                                row.findObject(By.desc("On this device"))!=null) Rect(node.visibleBounds) else null
                        }
                    }
                    app.device.click(track.centerX(),track.centerY())
                }
                // Playback is retained across appearance changes and Activity relaunches.
                // The reopened sheet can actually be expanded (9e5a9e7 suite 3 shows
                // the same local title, seek time and real transport buttons in Dark).
                // Normalize that real sheet state before reading or tapping the mini;
                // never click a library row behind the player or restart the queue.
                val mini=collapseToMini(app,name)
                sampleBounds(app,theme,"mini-player",mini,false)
                // Accessibility snapshots are invalidated by dumpWindowHierarchy and moving
                // Compose player content. Reacquire the actual mini title before tapping.
                val tapMini=awaitBounds(app,"mini title before opening"){miniBounds(app,name)}
                app.device.click(tapMini.centerX(),tapMini.centerY())
                val full=awaitBounds(app,"expanded native player title"){fullBounds(app,name)}
                sampleBounds(app,theme,"full-player",full,true)
                // BottomSheet's real BackHandler collapses the expanded player.
                // Verify the settled mini before changing appearance. The player
                // can restore itself expanded on relaunch; inspect it again then.
                collapseToMini(app,name)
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
    // Actual 4 clickable navigation cells in the same capsule. Pinned upstream draws
    // the selected symbol using a custom Canvas with no contentDescription; other
    // cells have their real localized icon descriptions. Hierarchy evidence from
    // suite 3 shows siblings [Home,Search,unlabelled selected Library,Settings].
    private fun navCells(app:AppOnScreen):List<Rect>?=try{
        listOf("Home","Search","Your Library","Settings").firstNotNullOfOrNull{label->
            app.device.findObjects(By.desc(label)).firstNotNullOfOrNull{node->
                val button=node.parent
                val peers=button?.parent?.children?.filter{it.isClickable}?.sortedBy{it.visibleBounds.centerX()}
                if(button?.isClickable==true&&peers?.size==4)peers.map{Rect(it.visibleBounds)} else null
            }
        }
    }catch(_:StaleObjectException){null}
    private fun awaitBounds(app:AppOnScreen,label:String,probe:()->Rect?):Rect{
        var bounds:Rect?=null
        app.until(label,30_000){bounds=try{probe()}catch(_:StaleObjectException){null};bounds!=null}
        return checkNotNull(bounds)
    }
    private fun titleBounds(app:AppOnScreen,name:String):List<Rect> =
        app.device.findObjects(By.text(name)).map{Rect(it.visibleBounds)}
    private fun miniBounds(app:AppOnScreen,name:String):Rect?{
        val nav=navCells(app)?:return null
        val top=nav.minOf{it.top}
        return app.device.findObjects(By.text(name)).firstNotNullOfOrNull{node->
            val bounds=Rect(node.visibleBounds)
            // The real mini pill sits directly above bottom tabs, and its title
            // is not the title of a long-clickable library row.
            if(bounds.centerY() in (top-app.device.displayHeight/5)..top &&
                node.parent?.isLongClickable!=true) bounds else null
        }
    }
    // The full-screen transport controls and missing bottom capsule identify the
    // actual expanded player, not the alpha-hidden Compose subtree behind a mini.
    private fun fullBounds(app:AppOnScreen,name:String):Rect? {
        if(navCells(app)!=null || app.find(By.text("All Songs"))!=null ||
            app.find(By.desc("Previous song"))==null || app.find(By.desc("Next song"))==null) return null
        return titleBounds(app,name).maxByOrNull{it.centerY()}
    }
    private fun collapseToMini(app:AppOnScreen,name:String):Rect {
        var stable:Rect?=null
        var since=0L
        var backAt:Long?=null
        var dragged=false
        return awaitBounds(app,"settled retained mini player with visible bottom navigation"){
            val now=SystemClock.uptimeMillis()
            val expanded=fullBounds(app,name)
            if(expanded!=null) {
                // A relaunched activity may restore the expanded BottomSheet. Use
                // its real BackHandler once; only if still visibly expanded, use
                // the pinned player's supported downward handle gesture.
                val prior=backAt
                if(prior==null) {
                    app.device.pressBack()
                    backAt=now
                } else if(!dragged && now-prior>=4000L) {
                    val w=app.device.displayWidth
                    val h=app.device.displayHeight
                    app.device.swipe(w/2,h/18,w/2,h*3/5,32)
                    dragged=true
                }
                stable=null
                null
            } else {
                val next=miniBounds(app,name)?.takeIf{
                    app.find(By.desc("Previous song"))==null && app.find(By.desc("Next song"))==null
                }
                if(next==null || next!=stable) {
                    stable=next
                    since=now
                    null
                } else next.takeIf{now-since>=700L}
            }
        }
    }
    private fun selectedNavBounds(app:AppOnScreen,index:Int):Rect=
        awaitBounds(app,"navigation capsule selected cell $index"){navCells(app)?.get(index)}
    private fun nav(app:AppOnScreen,label:String,index:Int,marker:BySelector) {
        val target=awaitBounds(app,"unselected $label tab"){navCells(app)?.get(index)}
        app.device.click(target.centerX(),target.centerY())
        // Selected custom icon is no longer represented by the old unselected description.
        app.until("$label selected and actual destination visible",30_000){
            app.find(marker)!=null && navCells(app)!=null &&
                try{app.device.findObjects(By.desc(label)).none{node->
                    node.visibleBounds.centerY()>app.device.displayHeight*.75
                }}catch(_:StaleObjectException){false}
        }
        SystemClock.sleep(700)
    }
    private fun sample(app:AppOnScreen,theme:String,name:String,node:UiObject2,media:Boolean) {
        sampleBounds(app,theme,name,Rect(node.visibleBounds),media)
    }
    private fun sampleBounds(app:AppOnScreen,theme:String,name:String,source:Rect,media:Boolean) {
        val bounds=Rect(source)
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
            val backingPixels=pixels.filter{bucket(it)==backingBin}
            val backingValues=backingPixels.map(::luminance).sorted()
            val backing=backingValues[backingValues.size/2]
            val modalPixel=backingPixels.groupingBy{it}.eachCount().maxByOrNull{it.value}!!.key
            val canonicalLight=listOf(0xFFF5F1EB.toInt(),0xFFFFFCF8.toInt(),0xFFE9E2D9.toInt(),0xFFD1C6B8.toInt())
            // Screen colours are quantized by compositing/readback. Allow only ±2 channel
            // variation around a canonical flat role; plain white is NOT an accepted cream.
            val lightBacking=canonicalLight.any{role->
                kotlin.math.abs(android.graphics.Color.red(modalPixel)-android.graphics.Color.red(role))<=2 &&
                kotlin.math.abs(android.graphics.Color.green(modalPixel)-android.graphics.Color.green(role))<=2 &&
                kotlin.math.abs(android.graphics.Color.blue(modalPixel)-android.graphics.Color.blue(role))<=2
            }
            val threshold=if(name.endsWith("-nav")||name.endsWith("-header"))3.0 else 4.5
            fun hasContrast(ink:Double)=(maxOf(ink,backing)+.05)/(minOf(ink,backing)+.05)>=threshold
            val contrastPixels=pixels.count{hasContrast(luminance(it))}
            // Contextual ink is the user's selected ink adjusted only as much
            // as needed for WCAG. A gray icon on #131313 can meet 3:1; demanding
            // an unrelated pure-white pixel rejects that real glyph. Measure
            // the same directional glyph pixels against the actual modal backing.
            val directionalContrastPixels=pixels.count{p->
                val ink=luminance(p)
                (if(backing<.35)ink>backing else ink<backing)&&hasContrast(ink)
            }
            // Media can be light or dark. Flat ordinary surfaces must still be in the host palette.
            // Glass keeps its real optical backing rather than pretending it is opaque.
            val paletteOk= when {
                media || theme=="default" -> directionalContrastPixels>=min
                theme=="dark" -> light>=min && dark>=min
                else -> dark>=min && lightBacking
            }
            val ok=paletteOk&&contrastPixels>=min
            File(folder,"mochy-$theme-$name.appearance.json").writeText(JSONObject()
                .put("theme",theme).put("surface",name).put("media",media)
                .put("backingLuminance",backing).put("modalBackingArgb",String.format("#%08X",modalPixel))
                .put("canonicalLightBacking",lightBacking).put("contrastThreshold",threshold)
                .put("readableGlyphPixels",contrastPixels).put("readableDirectionalGlyphPixels",directionalContrastPixels)
                .put("requiredPixels",min)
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
            if(pageMarkers.any{app.find(it)!=null} && text("All")!=null && text("Local")!=null)return@until true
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
                else->{
                    try{
                        val tab=app.find(nav)
                        if(tab!=null)generateSequence(tab){it.parent}.firstOrNull{it.isClickable&&it.isEnabled}?.click()
                        // Library sub-routes also render a selected custom icon; navigate up
                        // via their actual visible Back action instead of waiting for its label.
                        else if(navCells(app)!=null)app.find(By.desc("Back"))?.click()
                    }catch(_:StaleObjectException){}
                }
            }
            SystemClock.sleep(750)
            false
        }
        return pageMarkers
    }

}

