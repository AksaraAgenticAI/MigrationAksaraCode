package my.aksara.nativeapp

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import androidx.compose.ui.graphics.Color
import androidx.test.platform.app.InstrumentationRegistry
import my.aksara.look.AksaraLook
import my.aksara.look.AksaraWallpaper
import my.aksara.nativeapp.core.design.AksaraAppearanceController
import my.aksara.nativeapp.core.design.integratedLook
import org.junit.Assert.*
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/** Real same-process provider IPC contract and a freshly created integrated appearance snapshot. */
class AppearanceSnapshotContractTest {
    private val instrumentation get()=InstrumentationRegistry.getInstrumentation()
    private fun drainArtwork() {
        val done=CountDownLatch(1)
        AksaraWallpaper.afterPendingArtwork{done.countDown()}
        assertTrue("Artwork worker must finish",done.await(10,TimeUnit.SECONDS))
        instrumentation.waitForIdleSync()
    }

    @Test fun integratedWeakPictureRegistrySurvivesDrawableChurn() {
        val context=instrumentation.targetContext
        val invalidations=AtomicInteger()
        instrumentation.runOnMainSync {
            val bitmap=Bitmap.createBitmap(2,2,Bitmap.Config.ARGB_8888)
            val canvas=android.graphics.Canvas(bitmap)
            fun register(retained:Boolean):android.view.View {
                val view=object:android.view.View(context){
                    override fun invalidateDrawable(drawable:android.graphics.drawable.Drawable){
                        if(retained&&drawable===background)invalidations.incrementAndGet()
                        super.invalidateDrawable(drawable)
                    }
                }
                // Exercise the actual shared registry while a drawable belongs to
                // a View, without sampling or modifying the optical kernel.
                val picture=object:my.aksara.look.WindowPicture(){
                    override fun draw(canvas:android.graphics.Canvas){scene(null)}
                }
                view.background=picture
                picture.setBounds(0,0,2,2)
                picture.draw(canvas)
                return view
            }
            val held=register(true)
            invalidations.set(0)
            try{
                repeat(10){
                    repeat(64){register(false)}
                    System.gc()
                    my.aksara.look.WindowPicture.redrawAll()
                }
                assertNotNull(held.background)
                assertTrue("Retained picture still receives redraw callbacks",invalidations.get()>0)
            }finally{held.background=null;bitmap.recycle()}
        }
    }

    @Test fun flatThemesReleaseLoadedWallpaperAndGlassReloadsTheSameSelection() {
        val before=AksaraLook.current
        val loads=AtomicInteger()
        var theme=AksaraLook.Theme.GLASS
        val picture=Bitmap.createBitmap(8,8,Bitmap.Config.ARGB_8888)
        try {
            instrumentation.runOnMainSync {
                AksaraLook.start{AksaraLook(theme,"cache-release",0){loads.incrementAndGet();picture}}
                AksaraWallpaper.read()
            }
            drainArtwork()
            instrumentation.runOnMainSync {
                assertSame(picture,AksaraWallpaper.clear)
                assertNotNull(AksaraWallpaper.settled)
                // Refreshing unchanged Glass must keep its one decode.
                AksaraLook.refresh();AksaraWallpaper.read()
            }
            drainArtwork()
            assertEquals(1,loads.get())
            for(flat in listOf(AksaraLook.Theme.DARK,AksaraLook.Theme.LIGHT)) {
                instrumentation.runOnMainSync {
                    theme=flat;AksaraLook.refresh();AksaraWallpaper.read()
                    assertNull(AksaraWallpaper.clear);assertNull(AksaraWallpaper.settled)
                }
                drainArtwork()
                val previousLoads=loads.get()
                instrumentation.runOnMainSync {
                    theme=AksaraLook.Theme.GLASS;AksaraLook.refresh();AksaraWallpaper.read()
                }
                drainArtwork()
                assertEquals(previousLoads+1,loads.get())
                instrumentation.runOnMainSync{assertSame(picture,AksaraWallpaper.clear)}
            }
        } finally {
            instrumentation.runOnMainSync {
                AksaraLook.start{AksaraLook(AksaraLook.Theme.DARK,"",0){null}}
                AksaraWallpaper.read()
                AksaraLook.start{before}
            }
            drainArtwork()
        }
    }

    @Test fun lateDecodeCannotRepopulateFlatThemeOrAnEarlierRequestForTheSameArtwork() {
        val before=AksaraLook.current
        val entered=CountDownLatch(1);val release=CountDownLatch(1)
        val enteredAgain=CountDownLatch(1);val releaseAgain=CountDownLatch(1)
        val enteredFresh=CountDownLatch(1);val releaseFresh=CountDownLatch(1)
        val loads=AtomicInteger()
        val old=Bitmap.createBitmap(8,8,Bitmap.Config.ARGB_8888)
        val fresh=Bitmap.createBitmap(8,8,Bitmap.Config.ARGB_8888)
        var theme=AksaraLook.Theme.GLASS
        try {
            instrumentation.runOnMainSync {
                AksaraLook.start{AksaraLook(theme,"decode-race",0){
                    when(loads.incrementAndGet()){
                    1->{
                        entered.countDown();check(release.await(10,TimeUnit.SECONDS));old
                    }
                    2->{
                        enteredAgain.countDown();check(releaseAgain.await(10,TimeUnit.SECONDS));old
                    }
                    else->{
                        enteredFresh.countDown();check(releaseFresh.await(10,TimeUnit.SECONDS));fresh
                    }
                    }
                }}
                AksaraWallpaper.read()
            }
            assertTrue(entered.await(10,TimeUnit.SECONDS))
            instrumentation.runOnMainSync {
                theme=AksaraLook.Theme.DARK;AksaraLook.refresh();AksaraWallpaper.read()
                assertNull(AksaraWallpaper.clear);assertNull(AksaraWallpaper.settled)
            }
            // Finish the obsolete request while Dark is active.
            release.countDown();drainArtwork()
            instrumentation.runOnMainSync{assertNull(AksaraWallpaper.clear);assertNull(AksaraWallpaper.settled)}
            instrumentation.runOnMainSync {
                theme=AksaraLook.Theme.GLASS;AksaraLook.refresh();AksaraWallpaper.read()
            }
            assertTrue(enteredAgain.await(10,TimeUnit.SECONDS))
            // Invalidate this second request and immediately re-enter the same key.
            instrumentation.runOnMainSync {
                theme=AksaraLook.Theme.LIGHT;AksaraLook.refresh();AksaraWallpaper.read()
                theme=AksaraLook.Theme.GLASS;AksaraLook.refresh();AksaraWallpaper.read()
            }
            releaseAgain.countDown()
            assertTrue(enteredFresh.await(10,TimeUnit.SECONDS))
            // The old callback is queued before the third decode begins. A main
            // barrier proves it cannot publish even though the key matches again.
            instrumentation.runOnMainSync{assertNull(AksaraWallpaper.clear);assertNull(AksaraWallpaper.settled)}
            releaseFresh.countDown();drainArtwork()
            assertEquals(3,loads.get())
            instrumentation.runOnMainSync{assertSame(fresh,AksaraWallpaper.clear)}
        } finally {
            release.countDown();releaseAgain.countDown();releaseFresh.countDown()
            instrumentation.runOnMainSync {
                AksaraLook.start{AksaraLook(AksaraLook.Theme.DARK,"",0){null}}
                AksaraWallpaper.read()
                AksaraLook.start{before}
            }
            drainArtwork()
        }
    }

    @Test fun ownerSnapshotPropagatesIndependentInkAndResetsAcrossReinitialization() {
        val context=InstrumentationRegistry.getInstrumentation().targetContext
        val prefs=context.getSharedPreferences("aksara_appearance_v1",Context.MODE_PRIVATE)
        val previous=prefs.all
        val provider=Uri.parse("content://${context.packageName}.appearance")
        try {
            // Missing theme (fresh install) and reset must both select Light; existing explicit selections survive.
            assertTrue(prefs.edit().remove("theme").commit())
            assertEquals("light",context.contentResolver.call(provider,"snapshot",null,null)?.getString("theme"))
            val appearance=AksaraAppearanceController(context)
            assertEquals("light",appearance.state.theme)
            appearance.reset()
            AksaraLook.start{integratedLook(context)}
            assertEquals(AksaraLook.Theme.LIGHT,AksaraLook.current.theme)
            assertEquals(Color(0xFF211E1B),AksaraLook.textInk)
            assertEquals(Color(0xFF211E1B),AksaraLook.iconInk)
            appearance.theme("dark")
            assertTrue(AksaraLook.refresh())
            assertEquals(AksaraLook.Theme.DARK,AksaraLook.current.theme)
            assertEquals(Color.White,AksaraLook.textInk)
            assertEquals(Color.White,AksaraLook.iconInk)
            appearance.theme("default")
            assertTrue(AksaraLook.refresh())
            assertEquals(AksaraLook.Theme.GLASS,AksaraLook.current.theme)
            assertEquals(Color.Black,AksaraLook.textInk)
            assertEquals(Color.Black,AksaraLook.iconInk)
            assertEquals(R.font.inter_variable,AksaraLook.current.font)
            assertEquals(AksaraLook.current.font,AksaraLook.current.headingFont)
            // Legacy stored swatches are cleared by the controller migration and
            // never reach integrated processes; automatic Ivory ink is black.
            assertTrue(prefs.edit().putString("icon","EA8895").putString("accent","79B9EF")
                .putBoolean("custom_icon_ink",true).putBoolean("custom_font_ink",true)
                .remove("automatic_ink_v1").commit())
            // Before the host migrates storage, the read-only snapshot must already
            // ignore obsolete custom inks, and must not write to preferences itself.
            val beforeMigration=checkNotNull(context.contentResolver.call(provider,"snapshot",null,null))
            assertEquals(Color.Black,AksaraLook.textInk)
            assertEquals(AksaraLook.textInkArgb(),beforeMigration.getInt("textArgb"))
            assertEquals(AksaraLook.iconInkArgb(),beforeMigration.getInt("iconArgb"))
            assertFalse(beforeMigration.getBoolean("customFontInk"))
            assertFalse(beforeMigration.getBoolean("customIconInk"))
            assertTrue(prefs.contains("accent"));assertTrue(prefs.contains("icon"))
            assertFalse("Ignoring swatches is not a visible palette change",AksaraLook.refresh())
            val migrated=AksaraAppearanceController(context)
            assertFalse(prefs.contains("icon"));assertFalse(prefs.contains("accent"))
            assertFalse(prefs.contains("custom_icon_ink"));assertFalse(prefs.contains("custom_font_ink"))
            assertTrue(prefs.getBoolean("automatic_ink_v1",false))
            assertEquals("default",migrated.state.theme)
            assertFalse("Idempotent storage migration must not rebuild an unchanged palette",AksaraLook.refresh())
            assertEquals(Color.Black,AksaraLook.iconInk)
            assertEquals(Color.Black,AksaraLook.textInk)
            val snapshot=checkNotNull(context.contentResolver.call(provider,"snapshot",null,null))
            assertEquals(AksaraLook.iconInkArgb(),snapshot.getInt("iconArgb"))
            assertEquals(AksaraLook.textInkArgb(),snapshot.getInt("textArgb"))
            assertFalse(snapshot.getBoolean("customIconInk"))
            assertFalse(snapshot.getBoolean("customFontInk"))
            // Fresh controller and fresh look source emulate process reinitialization without a live Activity.
            val fresh=AksaraAppearanceController(context)
            AksaraLook.start{integratedLook(context)}
            assertEquals(Color.Black,AksaraLook.iconInk)
            assertEquals(Color.Black,AksaraLook.textInk)
            fresh.reset()
            assertTrue(AksaraLook.refresh())
            assertEquals("light",fresh.state.theme)
            assertEquals(AksaraLook.Theme.LIGHT,AksaraLook.current.theme)
            assertEquals(Color(0xFF211E1B),AksaraLook.textInk)
            assertEquals(Color(0xFF211E1B),AksaraLook.iconInk)
        } finally {
            val edit=prefs.edit().clear()
            previous.forEach{(k,v)->when(v){
                is String->edit.putString(k,v);is Boolean->edit.putBoolean(k,v);is Int->edit.putInt(k,v)
                is Long->edit.putLong(k,v);is Float->edit.putFloat(k,v)
                is Set<*>->edit.putStringSet(k,v.filterIsInstance<String>().toSet())
                else->Unit
            }}
            edit.commit()
            AksaraAppearanceController(context)
            AksaraLook.start{integratedLook(context)}
        }
    }
}
