package my.aksara.nativeapp.feature.chat

import android.graphics.Bitmap
import android.view.TextureView
import android.view.View
import android.view.ViewGroup
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.hazeSource
import my.aksara.nativeapp.VisualTestActivity
import my.aksara.nativeapp.core.design.AksaraThemeState
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Rule
import org.junit.Test

/** Liquid Touch on a real OpenGL ES driver: the shipped shaders, thread, surface and gesture observer. */
class LiquidTouchUiTest {
    @get:Rule val compose = createAndroidComposeRule<VisualTestActivity>()
    private val liquid = LiquidTouchController()
    private lateinit var list: LazyListState
    private var active by mutableStateOf(true)
    private var shown by mutableStateOf(true)
    private var end by mutableStateOf(0.dp)
    private lateinit var theme: String

    @Before fun remember() { theme = AksaraThemeState.theme }
    @After fun restore() { compose.runOnUiThread { AksaraThemeState.set(theme) } }

    private fun show() {
        compose.setContent {
            val haze = remember { HazeState() }
            if (shown) Box(Modifier.fillMaxSize().padding(end = end)) {
                ChatWallpaper(Modifier.fillMaxSize().hazeSource(haze), ocean = true)
                LiquidTouchLayer(liquid, true, active, haze, Modifier.fillMaxSize())
                list = rememberLazyListState()
                Box(Modifier.fillMaxSize().testTag("surface").liquidTouchSource(liquid)) {
                    LazyColumn(Modifier.fillMaxSize(), state = list) { items(60) { Box(Modifier.fillMaxWidth().height(90.dp)) } }
                }
            }
        }
        compose.waitForIdle()
        // The palette is decoded off the main thread.
        Thread.sleep(600)
    }
    private fun film(root: View = compose.activity.window.decorView): TextureView? {
        if (root is TextureView) return root
        if (root is ViewGroup) for (i in 0 until root.childCount) film(root.getChildAt(i))?.let { return it }
        return null
    }
    private fun pixels(): IntArray? = compose.runOnUiThread { film()?.takeIf { it.isAvailable }?.getBitmap(108, 234) }?.let { b: Bitmap ->
        IntArray(b.width * b.height).also { b.getPixels(it, 0, b.width, 0, 0, b.width, b.height) } }
    private fun alpha(all: IntArray, fromY: Int, toY: Int): Int { var m = 0; for (y in fromY until toY) for (x in 0 until 108) m = maxOf(m, all[y * 108 + x] ushr 24); return m }
    /** A slow horizontal stroke at 30% height, while the finger stays down at the end. */
    private fun stroke() = compose.onNodeWithTag("surface").performTouchInput {
        down(Offset(width * .2f, height * .3f)); repeat(20) { moveBy(Offset(width * .03f, 0f), 16) }
    }
    private fun lift() = compose.onNodeWithTag("surface").performTouchInput { up() }
    private fun waitForFilm(): IntArray {
        var last: IntArray? = null
        compose.waitUntil(15_000) { last = pixels(); last?.let { alpha(it, 0, 234) > 40 } == true }
        return last!!
    }
    private fun waitForStill() = compose.waitUntil(20_000) { liquid.stillSince != 0L }

    @Test fun aFingerLeavesATranslucentTrailWhereItWentAndNothingRemains() {
        show()
        assertNull("no surface before a touch", compose.runOnUiThread { film() })
        stroke()
        val seen = waitForFilm()
        assertTrue("trail at the finger", alpha(seen, 55, 85) > 40)
        assertEquals("the rest of the wallpaper is untouched", 0, alpha(seen, 180, 234))
        assertTrue("never opaque", alpha(seen, 0, 234) < 190)
        lift(); waitForStill()
        assertEquals("exactly transparent", 0, alpha(requireNotNull(pixels()), 0, 234))
        val frames = compose.runOnUiThread { liquid.framesDrawn }
        assertTrue(frames > 5)
        Thread.sleep(1_000)
        assertEquals("no loop while still", frames, compose.runOnUiThread { liquid.framesDrawn })
        compose.runOnUiThread { assertEquals(0f, film()!!.alpha, 0f) }
        compose.waitUntil(20_000) { !liquid.warm }; compose.waitForIdle()
        assertNull("surface released", compose.runOnUiThread { film() })
    }

    @Test fun scrollingUnderTheFingerStillWorks() {
        show()
        compose.onNodeWithTag("surface").performTouchInput { swipeUp() }
        compose.waitForIdle()
        assertTrue(list.firstVisibleItemIndex > 0)
        compose.waitUntil(10_000) { liquid.framesDrawn > 0 }
    }

    @Test fun aFingerThatStartsOnABubbleIsLeftAlone() {
        show()
        compose.runOnUiThread { liquid.covered = { _, _ -> true } }
        stroke(); lift(); compose.waitForIdle()
        assertFalse(liquid.warm)
    }

    @Test fun hiddenBackgroundAndDisposedScreensDoNoWork() {
        show()
        stroke(); waitForFilm()
        compose.runOnIdle { active = false }
        waitForStill()
        lift()
        stroke(); lift()
        val hidden = compose.runOnUiThread { liquid.framesDrawn }
        Thread.sleep(500); assertEquals("covered chat ignores touches", hidden, compose.runOnUiThread { liquid.framesDrawn })
        compose.runOnIdle { active = true }; compose.waitForIdle()
        stroke(); waitForFilm(); lift()
        compose.activityRule.scenario.moveToState(Lifecycle.State.CREATED)
        compose.runOnUiThread { assertFalse("released in background", liquid.warm) }
        compose.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
        compose.waitForIdle(); Thread.sleep(600)
        stroke(); waitForFilm(); lift()
        compose.runOnIdle { shown = false }; compose.waitForIdle()
        assertFalse(liquid.warm); assertNull(compose.runOnUiThread { film() })
    }

    @Test fun themesResizingAndANewContextKeepWorking() {
        show()
        for (next in listOf("light", "dark", "default")) {
            compose.runOnUiThread { AksaraThemeState.set(next) }
            compose.waitForIdle(); Thread.sleep(300)
            stroke(); waitForFilm(); lift()
        }
        compose.runOnIdle { end = 80.dp }; compose.waitForIdle()
        stroke(); waitForFilm(); lift()
        repeat(3) {
            compose.runOnUiThread { liquid.cool() }; compose.waitForIdle()
            assertNull(compose.runOnUiThread { film() })
            stroke(); waitForFilm(); lift()
        }
    }
}
