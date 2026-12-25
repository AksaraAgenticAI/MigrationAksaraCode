package my.aksara.nativeapp.feature.chat

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class LiveScenesTest {
    private val kittens = 0 until 5
    private fun KittenScene.gaze(i: Int) = look[i * 4]
    private fun KittenScene.lid(i: Int) = look[i * 4 + 2]

    @Test fun everyKittenLooksAtAFinger() {
        val scene = KittenScene()
        fun hold(from: Double, x: Float) { for (n in 0..60) scene.advance(from + n / 30.0, floatArrayOf(x, 1200f)) }
        hold(100.0, 0f)
        for (i in kittens) assertTrue("kitten $i looks left", scene.gaze(i) < -.3f && scene.pose[i * 4] < -.3f)
        hold(102.1, 1150f)
        for (i in kittens) assertTrue("kitten $i looks right", scene.gaze(i) > .2f)
    }

    @Test fun theyBlinkAndTheCreamOneFallsAsleepAndWakes() {
        val scene = KittenScene()
        val open = BooleanArray(5); val shut = BooleanArray(5); var asleep = 0
        for (n in 0 until 30 * 60) {
            scene.advance(50 + n / 30.0, null)
            for (i in kittens) {
                assertTrue(scene.lid(i) in 0f..1f)
                if (scene.lid(i) < .02f) open[i] = true; if (scene.lid(i) > .9f) shut[i] = true
            }
            if (scene.lid(2) > .98f) asleep++
        }
        assertTrue(open.all { it } && shut.all { it })
        assertTrue("asleep for some seconds: $asleep frames", asleep > 90)
    }

    @Test fun nothingJumpsBetweenFramesOrAfterAPause() {
        val scene = KittenScene()
        var before = FloatArray(0)
        for (n in 0 until 30 * 60) {
            scene.advance(3_590 + n / 30.0, null)
            if (n > 0) for (i in scene.pose.indices) assertTrue("frame $n", abs(scene.pose[i] - before[i]) < .2f)
            before = scene.pose.clone()
        }
        // A frame that is drawn twice, or late, moves nothing back.
        scene.advance(3_600.0, null)
        for (i in before.indices) assertEquals(before[i], scene.pose[i], 0f)
        scene.advance(90_000.0, null)
        assertTrue(scene.pose.all { abs(it) < 2f })
    }

    @Test fun aStrokedKittenClosesItsEyes() {
        val scene = KittenScene()
        scene.advance(100.0, null)
        for (n in 1..30) scene.advance(100 + n / 30.0, floatArrayOf(898f, 373f))
        assertTrue(scene.lid(0) > .95f)
    }

    private fun KittenScene.live(seconds: Int, hour: Double, music: Boolean = false, finger: FloatArray? = null, each: () -> Unit) {
        feel(hour, music)
        for (n in 0 until 30 * seconds) { advance(200 + n / 30.0, finger); if (n > 90) each() }
    }

    @Test fun nightMakesThemSleepyAndAFingerWakesThem() {
        fun closed(hour: Double, finger: FloatArray? = null): Double {
            val scene = KittenScene(); var sum = 0.0; var frames = 0
            scene.live(120, hour, finger = finger) { for (i in kittens) { assertTrue(scene.lid(i) in 0f..1f); if (i != 2) { sum += scene.lid(i); frames++ } } }
            return sum / frames
        }
        val noon = closed(13.0); val night = closed(1.0)
        assertTrue("night $night, noon $noon", night > noon + .25)
        assertTrue(closed(1.0, floatArrayOf(300f, 1200f)) < noon + .05)
        assertEquals(drowsiness(23.99), drowsiness(0.0), 1e-9)
        assertEquals(drowsiness(11.99), drowsiness(12.0), 1e-9)
    }

    @Test fun theySwayWhileMusicPlaysAndThenSettle() {
        fun roll(music: Boolean): Double {
            val scene = KittenScene(); var sum = 0.0; var last = 0f; var first = true
            scene.live(40, 13.0, music) { val at = scene.pose[2]; if (!first) sum += abs(at - last); last = at; first = false }
            return sum
        }
        assertTrue("with ${roll(true)}, without ${roll(false)}", roll(true) > 1.8 * roll(false))
    }

    /** Faster than this, five heads behind the text made a reader dizzy. A quick glance or a stroke is something else. */
    @Test fun theirSwayToTheMusicStaysGentle() {
        fun sway(music: Boolean): List<Float> {val scene = KittenScene(); val at = mutableListOf<Float>(); scene.live(60, 13.0, music) { at += scene.pose[2] }; return at}
        // The same scene twice, so what remains is the music alone.
        val alone = sway(true).zip(sway(false)) { with, without -> (with - without).toDouble() }
        val fastest = alone.zipWithNext { a, b -> abs(b - a) * 30 }.max()
        assertTrue("sways ${alone.max()}", alone.max() > .05)
        assertTrue("$fastest radians a second", fastest < .25)
    }
}
