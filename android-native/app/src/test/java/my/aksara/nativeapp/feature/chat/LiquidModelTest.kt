package my.aksara.nativeapp.feature.chat

import org.junit.Assert.*
import org.junit.Test
import kotlin.math.abs

class LiquidModelTest {
    private fun strokes() = Array(LiquidTouches.FINGERS) { LiquidStroke() }

    @Test fun aMovementBecomesOneContinuousStrokeWithItsRealSpeed() {
        val touches = LiquidTouches(); val out = strokes()
        assertTrue(touches.down(1, 100f, 200f, 0))
        assertEquals(1, touches.take(out)); assertTrue(out[0].began); assertEquals(0f, out[0].speedX, 0f)
        for (i in 1..4) touches.move(1, 100f + i * 10, 200f - i * 5, i * 4L)
        assertEquals(1, touches.take(out))
        out[0].run { assertFalse(began); assertEquals(100f, fromX, 0f); assertEquals(140f, toX, 0f); assertEquals(2500f, speedX, 1f); assertEquals(-1250f, speedY, 1f) }
        assertEquals("nothing new", 0, touches.take(out))
        touches.move(1, 150f, 180f, 32); touches.take(out)
        assertEquals("the next stroke starts where the last ended", 140f, out[0].fromX, 0f)
    }

    @Test fun aQuickTapBeforeTheRendererIsReadyIsNotLost() {
        val touches = LiquidTouches(); val out = strokes()
        touches.down(5, 10f, 10f, 0); touches.move(5, 60f, 10f, 20); touches.up(5)
        assertEquals(1, touches.take(out)); assertEquals(60f, out[0].toX, 0f)
        assertEquals(0, touches.take(out))
        assertTrue("both slots are free again", touches.down(6, 0f, 0f, 30) && touches.down(7, 0f, 0f, 30))
    }

    @Test fun fingersAreIndependentAndBounded() {
        val touches = LiquidTouches(); val out = strokes()
        assertTrue(touches.down(1, 0f, 0f, 0)); assertTrue(touches.down(2, 500f, 0f, 0)); assertFalse(touches.down(3, 9f, 9f, 0))
        assertEquals(2, touches.take(out))
        assertFalse("unknown finger", touches.move(3, 1f, 1f, 5)); assertFalse("no movement", touches.move(1, 0f, 0f, 5))
        touches.up(1); assertTrue(touches.down(4, 1f, 1f, 9))
        touches.clear(); assertEquals(0, touches.take(out))
    }

    @Test fun theFluidAlwaysEndsAndEndsSoon() {
        for (rate in listOf(45f, 60f, 90f)) {
            val life = LiquidLife(); repeat(50) { life.stir(.6f) }
            assertTrue(life.coverage <= 1f)
            var seconds = 0f
            while (life.visible) { life.pass(1f / rate); seconds += 1f / rate; assertTrue(seconds < 10f) }
            println("Liquid Touch: dissipates in %.2f s at %.0f fps".format(seconds, rate))
            assertTrue("$seconds", seconds in 1.5f..5f)
        }
    }

    @Test fun fadingDoesNotDependOnTheRefreshRate() {
        fun after(steps: Int): Float { val l = LiquidLife(); l.stir(1f); repeat(steps) { l.pass(1f / steps) }; return l.coverage }
        assertEquals(after(60), after(120), .004f)
    }

    @Test fun gridsFollowTheDisplayShape() {
        val phone = LiquidGrid.of(540, 1200, 0)
        assertEquals(phone.flowWidth.toFloat() / phone.flowHeight, 540f / 1200f, .01f)
        val wide = LiquidGrid.of(1200, 540, 0)
        assertEquals(phone.flowWidth, wide.flowHeight)
        assertTrue(LiquidGrid.of(100, 5000, 0).flowHeight <= 128 * 3)
        val cells = (0..LiquidGrid.LOWEST).map { LiquidGrid.of(540, 1200, it).run { flowWidth * flowHeight * pressureSteps } }
        assertEquals(cells.sortedDescending(), cells); assertEquals(3, cells.distinct().size)
    }

    @Test fun qualityDropsOnlyForASlowGpuAndNeverOscillates() {
        val fast = LiquidPace(); repeat(600) { fast.frame(it % 10 != 0) }; assertEquals(0, fast.tier)
        val slow = LiquidPace(); var drops = 0; repeat(600) { if (slow.frame(it % 4 == 0)) drops++ }
        assertEquals(LiquidGrid.LOWEST, slow.tier); assertEquals(LiquidGrid.LOWEST, drops)
        repeat(600) { slow.frame(true) }; assertEquals(LiquidGrid.LOWEST, slow.tier)
    }

    private fun rgb(r: Int, g: Int, b: Int) = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
    private fun channels(p: Int) = Triple(p shr 16 and 255, p shr 8 and 255, p and 255)

    @Test fun aBeachIsStirredWithItsOwnSeaColour() {
        val beach = IntArray(LiquidPalette.WIDTH * LiquidPalette.HEIGHT) { if (it < 24 * 26) rgb(60, 140, 150) else rgb(214, 190, 160) }
        val out = LiquidPalette.of(beach)
        val (r, g, b) = channels(out.last())
        assertTrue("sand turns toward the sea: $r $g $b", b >= r && g >= r)
        assertTrue("and stays light", r > 90 && g > 130)
        val sea = channels(out.first())
        assertTrue("sea is stirred up toward foam: $sea", sea.first > 80 && sea.second > 155)
    }

    @Test fun noWallpaperProducesNeonGoldOrVioletThatItDoesNotHave() {
        val scenes = listOf(rgb(255, 0, 255), rgb(0, 255, 0), rgb(255, 180, 0), rgb(20, 20, 24), rgb(250, 250, 250), rgb(180, 60, 80))
        for (scene in scenes) for (p in LiquidPalette.of(IntArray(LiquidPalette.WIDTH * LiquidPalette.HEIGHT) { scene })) {
            val (r, g, b) = channels(p); val spread = maxOf(r, g, b) - minOf(r, g, b)
            assertTrue("spread $spread", spread <= 110); assertEquals(255, p ushr 24)
            val grey = channels(scene).run { first * .2126 + second * .7152 + third * .0722 }
            assertTrue("at most a little deeper than the scene", r * .2126 + g * .7152 + b * .0722 >= grey * .78)
        }
        val grey = channels(LiquidPalette.of(IntArray(16) { rgb(128, 128, 128) })[0])
        assertTrue(abs(grey.first - grey.third) <= 1 && abs(grey.first - grey.second) <= 1)
    }

    @Test fun flatThemesStayNeutral() {
        for (light in listOf(true, false)) { val (r, g, b) = channels(LiquidPalette.flat(light)[0]); assertEquals(r, g); assertEquals(g, b) }
    }
}
