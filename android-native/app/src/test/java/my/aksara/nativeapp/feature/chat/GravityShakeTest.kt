package my.aksara.nativeapp.feature.chat

import android.view.Surface
import org.junit.Assert.*
import org.junit.Test
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin
import kotlin.random.Random

class GravityShakeTest {
    private val g = 9.81

    /** Feeds seconds of motion; [motion] is linear acceleration, [pose] the reaction to gravity, both in device axes. */
    private fun shakes(seconds: Double, rate: Double = 25.0, detector: ShakeDetector = ShakeDetector(), from: Double = 1.0,
                       pose: (Double) -> Triple<Double, Double, Double> = { Triple(0.0, g * .8, g * .6) },
                       motion: (Double) -> Triple<Double, Double, Double>): Int {
        var hits = 0
        val noise = Random(7)
        for (i in 0 until (seconds * rate).toInt()) {
            val t = i / rate
            val m = motion(t); val p = pose(t)
            fun n() = noise.nextDouble(-.15, .15)
            if (detector.update(((from + t) * 1e9).toLong(), (m.first + p.first + n()).toFloat(), (m.second + p.second + n()).toFloat(), (m.third + p.third + n()).toFloat())) hits++
        }
        return hits
    }
    private val still = Triple(0.0, 0.0, 0.0)

    @Test fun aGentleDeliberateShakeIsRecognisedAtAnySensorRate() {
        for (rate in listOf(20.0, 25.0, 50.0, 100.0, 200.0)) for (hz in listOf(2.5, 3.0, 4.0, 5.0)) for (strength in listOf(12.0, 18.0, 30.0)) {
            val hits = shakes(3.0, rate) { t -> if (t < 1) still else Triple(strength * sin(2 * PI * hz * (t - 1)), 2 * sin(2 * PI * hz * (t - 1)), 0.0) }
            assertTrue("rate $rate, $hz Hz, $strength m/s2", hits >= 1)
        }
    }

    @Test fun shakingUpAndDownCountsToo() {
        assertTrue(shakes(3.0) { t -> if (t < 1) still else Triple(0.0, 13 * sin(2 * PI * 3.2 * t), 3 * cos(2 * PI * 3.2 * t)) } >= 1)
    }

    @Test fun walkingAndBriskWalkingAreIgnored() {
        for (peak in listOf(2.0, 4.0, 5.5)) for (step in listOf(1.6, 2.0, 2.4))
            assertEquals("peak $peak", 0, shakes(30.0, 50.0) { t -> Triple(1.2 * sin(PI * step * t), peak * sin(2 * PI * step * t), peak * .5 * sin(4 * PI * step * t + 1)) })
    }

    @Test fun joggingHeelStrikesAreIgnored() {
        // A short hard strike and a long soft float: the direction does not reverse with equal strength.
        assertEquals(0, shakes(20.0, 50.0) { t -> val p = (t * 2.7) % 1.0; Triple(0.0, if (p < .22) 16 * sin(PI * p / .22) else -4.0, 1.5) })
    }

    @Test fun pickingUpAndPuttingDownAreIgnored() {
        assertEquals(0, shakes(4.0, 50.0, pose = { t -> val a = (t.coerceIn(1.0, 1.7) - 1.0) / .7 * 1.0; Triple(0.0, g * sin(a), g * cos(a)) }) { t ->
            if (t in 1.0..1.7) Triple(2.0, 11 * sin(2 * PI * (t - 1) / .7), 7 * sin(2 * PI * (t - 1) / .7)) else still })
        assertEquals(0, shakes(3.0, 100.0) { t -> if (t in 1.5..1.54) Triple(0.0, 0.0, 35.0) else if (t in 1.54..1.58) Triple(0.0, 0.0, -25.0) else still })
    }

    @Test fun rotatingTheScreenBackAndForthIsIgnored() {
        assertEquals(0, shakes(8.0, 50.0, pose = { t -> val a = PI / 4 * (1 - cos(2 * PI * t / 1.6)); Triple(g * sin(a), g * cos(a), 0.0) }) { still })
    }

    @Test fun typingTapsAndNotificationsAreIgnored() {
        assertEquals(0, shakes(15.0, 100.0) { t -> val p = (t * 6) % 1.0; Triple(0.0, .5, -9 * exp(-p * 30) * cos(p * 260)) })
        // A vibration motor alternates far faster than a hand.
        assertEquals(0, shakes(3.0, 200.0) { t -> Triple(14 * sin(2 * PI * 63 * t), 0.0, 0.0) })
    }

    @Test fun mutingCoversScrollingAndTheReturn() {
        val detector = ShakeDetector()
        detector.mute(4_000_000_000L)
        assertEquals(0, shakes(2.8, detector = detector) { t -> Triple(16 * sin(2 * PI * 4 * t), 0.0, 0.0) })
        assertTrue(shakes(2.0, detector = detector, from = 4.1) { t -> Triple(16 * sin(2 * PI * 4 * t), 0.0, 0.0) } >= 1)
    }

    @Test fun gravityFollowsTheScreenInEveryOrientation() {
        // Device axes of the reaction when each edge of the *screen* points down.
        fun settle(x: Double, y: Double, rotation: Int) = ScreenGravity().apply { repeat(200) { update(1_000_000_000L + it * 20_000_000L, x.toFloat(), y.toFloat(), rotation) } }
        settle(0.0, g, Surface.ROTATION_0).let { assertEquals(0f, it.x, .02f); assertTrue(it.y > .95f) }
        settle(g, 0.0, Surface.ROTATION_0).let { assertTrue("left edge down", it.x < -.95f); assertEquals(0f, it.y, .02f) }
        settle(0.0, -g, Surface.ROTATION_0).let { assertTrue("upside down", it.y < -.95f) }
        // Landscape: the system has rotated the screen, so its bottom edge is down again.
        settle(g, 0.0, Surface.ROTATION_90).let { assertEquals(0f, it.x, .02f); assertTrue(it.y > .95f) }
        settle(-g, 0.0, Surface.ROTATION_270).let { assertEquals(0f, it.x, .02f); assertTrue(it.y > .95f) }
        settle(0.0, -g, Surface.ROTATION_180).let { assertEquals(0f, it.x, .02f); assertTrue(it.y > .95f) }
    }

    @Test fun readingAngleKeepsWeightAndAFlatPhoneHasNone() {
        val reading = ScreenGravity().apply { repeat(200) { update(1_000_000_000L + it * 20_000_000L, 0f, (g * .6).toFloat(), 0) } }
        assertTrue("${reading.y}", reading.y in .8f..1f)
        val flat = ScreenGravity().apply { repeat(200) { update(1_000_000_000L + it * 20_000_000L, .1f, .1f, 0) } }
        assertEquals(0f, flat.x, .001f); assertEquals(0f, flat.y, .001f)
    }
}
