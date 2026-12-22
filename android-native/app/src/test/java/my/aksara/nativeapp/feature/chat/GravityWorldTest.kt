package my.aksara.nativeapp.feature.chat

import org.junit.Assert.*
import org.junit.Test
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin

class GravityWorldTest {
    private val screenWidth = 360f
    private val screenHeight = 620f

    /** A chat as it is laid out: user bubbles right, replies left, 14 dp apart, from the top of the viewport. */
    private fun chat(vararg sizes: Pair<Float, Float>, top: Float = 10f): GravityWorld {
        val world = GravityWorld().apply { reset(screenWidth, screenHeight) }
        var y = top
        sizes.forEachIndexed { i, (w, h) ->
            world.add(if (i % 2 == 0) screenWidth - 8f - w / 2 else 8f + w / 2, y + h / 2, w, h); y += h + 14f
        }
        return world
    }
    private fun GravityWorld.run(seconds: Float, gx: Float = 0f, gy: Float = 1f, each: () -> Unit = {}) =
        repeat((seconds / GravityWorld.STEP).toInt()) { step(gx, gy); each() }

    private fun GravityWorld.reachX(i: Int) = halfWidth[i] * abs(cos(angle[i])) + halfHeight[i] * abs(sin(angle[i]))
    private fun GravityWorld.reachY(i: Int) = halfWidth[i] * abs(sin(angle[i])) + halfHeight[i] * abs(cos(angle[i]))
    private fun GravityWorld.assertInside() { for (i in 0 until count) {
        assertTrue("left $i ${x[i] - reachX(i)}", x[i] - reachX(i) >= -2.1f); assertTrue("right $i ${x[i] + reachX(i)}", x[i] + reachX(i) <= screenWidth + 2.1f)
        assertTrue("top $i ${y[i] - reachY(i)}", y[i] - reachY(i) >= -2.1f); assertTrue("bottom $i ${y[i] + reachY(i)}", y[i] + reachY(i) <= screenHeight + 2.1f)
    } }
    /** Deepest overlap of any two boxes, by separating axes. */
    private fun GravityWorld.deepest(): Float {
        var worst = 0f
        for (a in 0 until count) for (b in a + 1 until count) {
            var least = Float.MAX_VALUE
            for (t in floatArrayOf(angle[a], angle[a] + 1.5707964f, angle[b], angle[b] + 1.5707964f)) {
                val ux = cos(t); val uy = sin(t)
                fun r(i: Int) = halfWidth[i] * abs(ux * cos(angle[i]) + uy * sin(angle[i])) + halfHeight[i] * abs(-ux * sin(angle[i]) + uy * cos(angle[i]))
                least = minOf(least, r(a) + r(b) - abs((x[b] - x[a]) * ux + (y[b] - y[a]) * uy))
            }
            worst = max(worst, least)
        }
        return worst
    }

    @Test fun aSingleBubbleFallsLandsAndSleeps() {
        val world = chat(200f to 60f)
        world.run(.15f)
        assertTrue("falls at once", world.vy[0] > 200f)
        world.run(4f)
        assertEquals(screenHeight - 30f, world.y[0], 1.5f)
        assertTrue(world.sleeping)
        assertEquals(0f, world.vy[0], 0f)
    }

    @Test fun gravityPullsTowardWhicheverEdgeIsDown() {
        for ((gx, gy) in listOf(1f to 0f, -1f to 0f, 0f to -1f, .7f to .7f)) {
            val world = chat(150f to 50f, 120f to 60f)
            world.run(4f, gx, gy)
            for (i in 0 until 2) {
                if (gx > .5f) assertTrue(world.x[i] > screenWidth / 2) ; if (gx < -.5f) assertTrue(world.x[i] < screenWidth / 2)
                if (gy < -.5f) assertTrue(world.y[i] < screenHeight / 2) ; if (gy > .5f) assertTrue(world.y[i] > screenHeight / 2)
            }
            world.assertInside()
        }
    }

    @Test fun aFullScreenSettlesWithoutOverlapTunnellingOrEscape() {
        val world = chat(180f to 58f, 300f to 130f, 112f to 40f, 220f to 64f, 260f to 90f, 140f to 40f, 90f to 40f)
        var worst = 0f
        world.run(6f) { world.assertInside(); worst = max(worst, world.deepest()) }
        assertTrue("overlap while moving $worst", worst < 8f)
        assertTrue("overlap at rest ${world.deepest()}", world.deepest() < 1.5f)
        assertTrue("settles", world.sleeping)
    }

    @Test fun thirtyWildSecondsStayStable() {
        val world = GravityWorld().apply { reset(screenWidth, screenHeight) }
        for (i in 0 until 14) world.add(80f + (i % 2) * 190f, 25f + i * 42f, 90f + (i * 37 % 60), 34f)
        var worst = 0f; var deep = 0; var steps = 0
        var t = 0f
        world.run(30f, 0f, 0f) {
            t += GravityWorld.STEP
            world.wake()
            if ((t * 10).toInt() % 7 == 0) world.kick(0, 60f, -40f, 1f)
            world.step(sin(t * 4f) * 1.25f, cos(t * 2.7f) * 1.25f)
            assertTrue(world.finite()); world.assertInside()
            val now = world.deepest(); worst = max(worst, now); steps++; if (now > 4f) deep++
        }
        println("GravityWorld: violent motion, worst overlap %.1f dp, above 4 dp in %.1f%% of steps".format(worst, deep * 100f / steps))
        assertTrue("overlap $worst", worst < 16f)
    }

    @Test fun tiltStaysSubtleAndTheFallDoesNotBounceLikeRubber() {
        val world = chat(240f to 60f, 130f to 44f, 200f to 80f)
        world.kick(1, 200f, 0f, 3f)
        var landed = false; var rise = 0f
        world.run(5f) {
            for (i in 0 until 3) assertTrue(abs(world.angle[i]) <= GravityWorld.MAX_ANGLE + 1e-4f)
            if (world.y[2] > screenHeight - 42f) landed = true
            if (landed) rise = max(rise, screenHeight - 40f - world.y[2])
        }
        assertTrue(landed); assertTrue("rebound $rise dp", rise < 40f)
    }

    @Test fun everyKindOfScreenComesToRest() {
        val random = kotlin.random.Random(11)
        val times = ArrayList<Float>(); var stuck = 0
        repeat(400) { case ->
            val world = GravityWorld().apply { reset(screenWidth, screenHeight) }
            var y = -random.nextFloat() * 60f; var i = 0
            while (y < screenHeight) {
                val w = 70f + random.nextFloat() * 250f; val h = listOf(40f, 58f, 80f, 130f, 260f)[random.nextInt(5)]
                val s = world.add(if (i++ % 2 == 0) screenWidth - 8f - w / 2 else 8f + w / 2, y + h / 2, w, h); y += h + 14f
                if (s >= 0) world.kick(s, 170f + (s * 7 % 5 - 2) * 15f, 0f, (s * 7 % 5 - 2) / 4f)
            }
            val lean = (case % 5 - 2) * .2f
            var steps = 0
            while (!world.sleeping && steps < 120 * 12) { world.step(lean, 1f); steps++ }
            if (!world.sleeping) stuck++
            times.add(steps * GravityWorld.STEP)
            assertTrue("overlap in case $case: ${world.deepest()}", world.deepest() < 3f)
        }
        times.sort()
        println("GravityWorld: rest after %.1f s median, %.1f s p95, %.1f s worst; still moving %d of 400".format(times[200], times[380], times.last(), stuck))
        assertEquals(0, stuck)
    }

    @Test fun aRestingPileWakesForARealTurnButNotForNoise() {
        val world = chat(200f to 60f, 160f to 50f)
        world.run(5f); assertTrue(world.sleeping)
        world.wakeIfGravityChanged(.02f, 1.02f); assertTrue(world.sleeping)
        world.wakeIfGravityChanged(.4f, .95f); assertFalse(world.sleeping)
    }

    @Test fun halfScrolledBubblesSlideIntoViewInsteadOfBeingThrown() {
        val world = GravityWorld().apply { reset(screenWidth, screenHeight) }
        world.add(100f, -20f, 180f, 80f)          // cut by the header
        world.add(250f, screenHeight + 15f, 180f, 80f)  // cut by the composer
        var fastest = 0f
        world.run(4f) { for (i in 0 until 2) fastest = max(fastest, abs(world.y[i] - world.renderY(i, 0f)) / GravityWorld.STEP) }
        assertTrue("$fastest", fastest <= GravityWorld.MAX_SPEED + 700f)
        world.assertInside()
    }

    @Test fun anOversizedMessageStaysUprightAndReachable() {
        val world = GravityWorld().apply { reset(screenWidth, screenHeight) }
        val tall = world.add(170f, 100f, 330f, 1400f) // begins far above and ends below the viewport
        val small = world.add(290f, 480f, 0f, 0f)
        assertEquals(-1, small)
        world.run(3f) ; world.run(2f, 0f, -1f); world.run(2f, 1f, 0f)
        assertEquals(0f, world.angle[tall], 0f)
        assertTrue("still covers the viewport", world.y[tall] - 700f <= 2f && world.y[tall] + 700f >= screenHeight - 2f)
    }

    @Test fun aLongConversationIsBoundedToWhatFitsOnScreen() {
        val world = GravityWorld().apply { reset(screenWidth, screenHeight) }
        repeat(500) { world.add(180f, 10f + it, 100f, 20f) }
        assertEquals(GravityWorld.MAX_BODIES, world.count)
    }

    @Test fun anEmptyWorldAndASleepingWorldDoNothing() {
        val world = GravityWorld().apply { reset(screenWidth, screenHeight) }
        world.step(0f, 1f); assertEquals(0, world.count)
        val one = chat(100f to 40f); one.run(5f)
        val y = one.y[0]; one.run(1f); assertEquals(y, one.y[0], 0f)
    }

    @Test fun theDynamicIslandRowMovesTheFloorGently() {
        val world = chat(200f to 60f); world.run(5f)
        world.resize(screenWidth, screenHeight - 48f)
        assertFalse(world.sleeping)
        world.run(4f)
        assertEquals(screenHeight - 48f - 30f, world.y[0], 2.1f)
    }

    @Test fun everyBubbleReturnsExactlyHome() {
        val home = GravityReturn()
        home.begin(3)
        for (i in 0 until 3) { home.dx[i] = 120f * i - 80f; home.dy[i] = 480f - i * 90f; home.angle[i] = .2f; home.vy[i] = 700f; home.spin[i] = 2f }
        var seconds = 0f; var past = 0f
        while (home.advance(1f / 90f)) { seconds += 1f / 90f; past = max(past, -home.dy[0]); assertTrue("ends", seconds < 2f) }
        assertTrue("$seconds", seconds in .2f..1.2f)
        assertTrue("overshoot $past", past < 12f)
        for (i in 0 until 3) { assertEquals(0f, home.dx[i], 0f); assertEquals(0f, home.dy[i], 0f); assertEquals(0f, home.angle[i], 0f) }
    }

    @Test fun aBrokenValueNeverBlocksTheReturn() {
        val home = GravityReturn(); home.begin(1); home.dx[0] = Float.NaN
        assertFalse(home.advance(.016f)); assertEquals(0f, home.dx[0], 0f)
    }

    @Test fun aSimulatedSecondIsCheap() {
        val world = GravityWorld()
        fun fill() { world.reset(screenWidth, screenHeight); for (i in 0 until 14) world.add(60f + (i % 2) * 180f, 25f + i * 42f, 120f, 34f) }
        repeat(30) { fill(); world.run(2f) }
        fill()
        val start = System.nanoTime(); world.run(2f) { world.wake() }
        val perStep = (System.nanoTime() - start) / 240 / 1000.0
        println("GravityWorld: 14 bodies, %.1f us per step on this JVM".format(perStep))
        assertTrue("$perStep us", perStep < 2000)
    }
}
