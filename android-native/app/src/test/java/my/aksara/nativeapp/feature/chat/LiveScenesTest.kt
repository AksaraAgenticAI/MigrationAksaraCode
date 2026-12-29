package my.aksara.nativeapp.feature.chat

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class LiveScenesTest {
    @Test fun eachKittenHasIndependentBreathAndDampedFacialMotion() {
        val rig = Array(5) { KittenMotion(it) }
        var peak = 0.0
        var ear = 0.0
        for (frame in 0..480) {
            val touched = frame in 35..95
            for (m in rig) {
                val previous = m.breath
                m.advance(1.0 / 60, frame / 60.0, if (touched) -.8 else 0.0,
                    if (frame in 35..51) 1.4 else 0.0, 0.0, 0.0, touched, 0.0)
                if (frame > 0) assertTrue(abs(m.breath - previous) < .07)
                assertTrue(abs(m.jaw) < 3 && abs(m.pads) < 7 && abs(m.listen) < .22)
                peak = maxOf(peak, m.pads)
                ear = maxOf(ear, abs(m.listen))
            }
            if (frame == 240) assertTrue(rig.map { it.breath }.toSet().size == 5)
        }
        assertTrue(peak > 2 && ear > .05)
        assertTrue(rig.all { abs(it.pads) < .6 && abs(it.listen) < .001 })
    }

    @Test fun rainWipesAcrossSkippedInputPositionsAndFogsUpAgain() {
        for (width in listOf(360, 800, 540)) {
            val height = 288000 / width
            val field = RainField(width, height)
            val middle = height / 2 * width + width / 2
            fun cleared() = (field.pixels[middle] ushr 8) and 255
            field.advance(0.0, null, 0f)
            assertEquals(0, cleared())
            field.advance(.03, floatArrayOf(.1f, .5f), 0f)
            field.advance(.06, floatArrayOf(.9f, .5f), 0f)
            assertTrue(cleared() >= 250)
            field.advance(3600.0, null, 0f)
            assertTrue("resume must not erase the interaction", cleared() >= 240)
            repeat(45) { field.advance(3600 + (it + 1) / 30.0, null, -.5f) }
            assertTrue(cleared() in 150..200)
        }
    }

    @Test fun rainMovesAndRepeatingTheSameTimestampDoesNotAdvanceIt() {
        val field = RainField(360, 800)
        field.advance(0.0, null, 0f)
        val initial = field.pixels.clone()
        assertTrue(initial.count { (it and 0xff0000) != 0 } > 1000)
        field.advance(0.0, null, 0f)
        assertTrue(initial.contentEquals(field.pixels))
        repeat(10) { field.advance((it + 1) / 30.0, null, .4f) }
        assertTrue(initial.indices.count { initial[it] != field.pixels[it] } > 1000)
    }

    private val kittens = 0 until 5
    private fun KittenScene.gaze(i: Int) = look[i * 4]
    private fun KittenScene.lid(i: Int) = look[i * 4 + 2]

    @Test fun aRestedSceneGoesOnFromItsLastPose() {
        LiveClock.resume()
        val start = LiveClock.step(1_000L)
        assertEquals(start + 500, LiveClock.step(1_500L))
        assertEquals("a second scene of the same frame adds nothing", start + 500, LiveClock.step(1_500L))
        LiveClock.resume()
        assertEquals(start + 500, LiveClock.step(9_000_000L))
        assertEquals(start + 530, LiveClock.step(9_000_030L))
    }

    @Test fun onlyWholePagesCoverTheScene() {
        for (page in listOf("dashboard", "settings", "settings:privacy", "weather", "crypto", "studio", "connectors", "voice")) assertTrue(page, coversScene(page))
        for (panel in listOf("connection", "thinking", "attachments", "message-actions", "voice-menu", "voice-permission")) assertTrue(panel, !coversScene(panel))
    }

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

    @Test fun aBlinkIsSmoothAndOpensMoreSlowlyThanItCloses() {
        val scene = KittenScene(); var fastest = 0f; var closing = 0; var opening = 0; val starts = mutableListOf<Double>()
        var before = FloatArray(5)
        for (n in 0 until 60 * 120) {
            scene.advance(700 + n / 60.0, null)
            for (i in kittens) if (i != 2) {
                val change = scene.lid(i) - before[i]
                fastest = maxOf(fastest, abs(change))
                if (change > .004f) closing++; if (change < -.004f) opening++
                if (i == 0 && before[0] < .02f && scene.lid(0) >= .02f) starts += n / 60.0
            }
            if (kittens.any { abs(scene.lid(it) - before[it]) > .02f }) if (n > 0) assertTrue("swift", scene.swift)
            before = FloatArray(5) { scene.lid(it) }
            if (n == 0) { fastest = 0f; closing = 0 }
        }
        assertTrue("the largest step is $fastest", fastest < .2f)
        assertTrue("closing $closing, opening $opening frames", opening > closing * 1.6)
        val pauses = starts.zipWithNext { a, b -> b - a }
        assertTrue("$pauses", pauses.max() - pauses.min() > 1.0)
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

    /** It answers for as long as the hand is there, a little to a tap, and goes on to the next one with the hand. */
    @Test fun aHandIsFollowedFromOneKittenToTheNext() {
        val scene = KittenScene(); var time = 100.0; scene.feel(13.0, false); scene.advance(time, null)
        var before = scene.pose.clone(); var lids = FloatArray(5) { scene.lid(it) }
        fun hold(seconds: Double, x: Float?, y: Float = 0f) { repeat((seconds * 60).toInt()) {
            time += 1 / 60.0; scene.advance(time, if (x == null) null else floatArrayOf(x, y))
            for (i in before.indices) assertTrue("a head jumps", abs(scene.pose[i] - before[i]) < .2f)
            for (i in kittens) assertTrue("a lid jumps by ${abs(scene.lid(i) - lids[i])}", abs(scene.lid(i) - lids[i]) < .2f)
            before = scene.pose.clone(); lids = FloatArray(5) { scene.lid(it) }
        } }
        hold(5.0, 898f, 373f); assertTrue("still closed after five seconds", scene.lid(0) > .95f)
        assertTrue("the other one is awake", kittens.filter { it != 0 && it != 2 }.any { scene.lid(it) < .3f })
        hold(1.2, 900f, 1130f); assertTrue("the next one", scene.lid(2) > .95f)
        hold(3.0, null); val tap = KittenScene(); tap.feel(13.0, false); tap.advance(500.0, null)
        for (n in 1..3) tap.advance(500 + n / 30.0, floatArrayOf(898f, 373f))
        assertTrue("only a little to a tap: ${tap.lid(0)}", tap.lid(0) < .9f)
    }
    @Test fun theStrokedSideAnswersFirstAndFadesWhenTheHandIsGone() {
        for (rate in listOf(30, 60, 120)) {
            val petted = Petted(); repeat(rate) { petted.step(1.0 / rate, true, -96.0, -120.0, 8.0, 1) }
            assertTrue(petted.left > petted.right && petted.roll < 0 && petted.ease in .85..1.0)
            repeat(rate) { petted.step(1.0 / rate, true, 96.0, -120.0, 8.0, 1) }; assertTrue(petted.right > petted.left && petted.roll > 0)
            repeat(rate * 3) { petted.step(1.0 / rate, false, 0.0, 0.0, 0.0, 1) }; assertTrue(petted.ease < .01 && abs(petted.roll) < .001 && petted.left < .001)
        }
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

    @Test fun twoSwingToTheMusicAndTheOthersDoSomethingElse() {
        val scene = KittenScene()
        val path = DoubleArray(5); var pairs = 0; var frames = 0; var alike = 0; val seen = Array(5) { mutableSetOf<Int>() }
        var before = FloatArray(0)
        scene.live(180, 13.0, music = true) {
            val roles = kittens.map { scene.role(it) }
            frames++; if (roles.count { it == KittenScene.TOGETHER } == 2) pairs++; if (roles.toSet().size < 3) alike++
            for (i in kittens) { seen[i] += roles[i]; if (before.isNotEmpty() && roles[i] == KittenScene.TOGETHER) path[i] += abs(scene.body[i * 4] - before[i * 4]).toDouble() }
            before = scene.body.clone()
        }
        assertTrue("two together in $pairs of $frames", pairs > frames * .8)
        assertTrue("$alike moments of too many alike", alike < frames * .1)
        assertTrue("they change places", seen.all { it.size >= 3 })
        assertTrue("those who swing do move: ${path.toList()}", path.count { it > 40 } >= 3)
        fun travel(music: Boolean): Double {
            val one = KittenScene(); var sum = 0.0; var last = FloatArray(0)
            one.live(90, 13.0, music) { if (last.isNotEmpty()) for (i in kittens) sum += abs(one.body[i * 4] - last[i * 4]); last = one.body.clone() }
            return sum
        }
        assertTrue(travel(true) > 1.5 * travel(false))
    }

    /** Faster than this, heads behind the text made a reader dizzy; and a head that turns like a wheel does not look alive. */
    @Test fun theMusicMovesTheBodyFirstAndNeverSpinsAHead() {
        fun course(): List<FloatArray> { val scene = KittenScene(); val at = mutableListOf<FloatArray>(); scene.live(120, 13.0, true) { at += scene.pose.clone() + scene.body }; return at }
        val with = course()
        for (i in kittens) {
            val roll = with.map { it[i * 4 + 2].toDouble() }; val lean = with.map { it[20 + i * 4].toDouble() }
            assertTrue("kitten $i tips ${roll.maxOf { abs(it) }}", roll.maxOf { abs(it) } < .15)
            assertTrue("kitten $i", roll.zipWithNext { a, b -> abs(b - a) * 30 }.max() < .25)
            assertTrue("kitten $i leans ${lean.maxOf { abs(it) }}", lean.maxOf { abs(it) } < 24)
            assertTrue("kitten $i", lean.zipWithNext { a, b -> abs(b - a) * 30 }.max() < 40)
        }
    }

    @Test fun furTrailsBehindAndComesToRest() {
        val scene = KittenScene(); scene.advance(100.0, floatArrayOf(100f, 1200f))
        var most = 0f
        for (n in 1..120) { scene.advance(100 + n / 30.0, floatArrayOf(if (n < 30) 100f else 1000f, 1200f)); for (i in kittens) most = maxOf(most, abs(scene.body[i * 4 + 2])) }
        assertTrue("trails $most", most > 1.5f && most <= 9f)
        for (i in kittens) assertTrue("kitten $i still trails ${scene.body[i * 4 + 2]}", abs(scene.body[i * 4 + 2]) < 1.2f)
    }

    /** A conversation: all of them look at who speaks, even at night, and a loud and choppy answer does not shake a head. */
    @Test fun theyListenToWhoSpeaksAndMoveSoftlyToTheAnswer() {
        val scene = KittenScene(); scene.feel(1.0, true); scene.hear(true, false, .7f)
        var away = 0.0; var frames = 0
        for (n in 0 until 900) { scene.advance(200 + n / 30.0, null); if (n > 90) { frames++; for (i in kittens) away += abs(scene.gaze(i)) } }
        assertTrue("they look away ${away / frames / 5}", away / frames / 5 < .05)
        fun course(voice: Boolean): List<FloatArray> { val one = KittenScene(); val at = mutableListOf<FloatArray>()
            one.feel(13.0, false)
            for (n in 0 until 2700) { one.hear(false, voice, if (n / 5 % 2 == 0) 1f else 0f); one.advance(200 + n / 30.0, null); if (n > 90) at += one.pose.clone() + one.body }
            return at }
        val spoken = course(true); val quiet = course(false)
        for (i in kittens) {
            fun fastest(of: List<FloatArray>, k: Int) = of.map { it[k].toDouble() }.zipWithNext { a, b -> abs(b - a) * 30 }.max()
            assertTrue("kitten $i nods at ${fastest(spoken, i * 4 + 1)}", fastest(spoken, i * 4 + 1) < maxOf(fastest(quiet, i * 4 + 1) * 1.4, .9))
            assertTrue("kitten $i leans", spoken.maxOf { abs(it[20 + i * 4 + 1]) } < 24)
        }
        fun rise(of: List<FloatArray>) = kittens.sumOf { i -> of.map { it[20 + i * 4 + 1].toDouble() }.average() }
        assertTrue("the answer is seen", rise(spoken) > rise(quiet) + 3)
    }

    /** Sara sings at the left: they look over, not all the time and not all of them, and no faster than to music alone. */
    @Test fun theyWatchWhoSingsAndStayCalm() {
        fun course(singer: FloatArray?): List<FloatArray> { val scene = KittenScene(); val at = mutableListOf<FloatArray>(); scene.watch(singer); scene.live(120, 13.0, true) { at += scene.pose.clone() + scene.look }; return at }
        val sung = course(floatArrayOf(250f, 1500f)); val alone = course(null)
        fun over(of: List<FloatArray>) = of.sumOf { f -> kittens.count { f[20 + it * 4] < -.6f } }.toDouble() / of.size
        assertTrue("${over(sung)} of five look, without her ${over(alone)}", over(sung) in 1.5..4.0 && over(sung) > over(alone) + 1)
        for (i in kittens) for (k in 0..2) {
            fun fastest(of: List<FloatArray>) = of.map { it[i * 4 + k].toDouble() }.zipWithNext { a, b -> abs(b - a) * 30 }.max()
            assertTrue("kitten $i turns at ${fastest(sung)}, alone ${fastest(alone)}", fastest(sung) < maxOf(.9, fastest(alone) * 1.05))
        }
    }
}
