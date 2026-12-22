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
        assertEquals("rests on its smaller visible edge", screenHeight - 24f, world.y[0], 1.5f)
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

    @Test fun aShakenFullScreenSettlesForEveryShake() {
        var worst = 0f
        repeat(60) { seed ->
            val world = chat(180f to 58f, 300f to 130f, 112f to 40f, 220f to 64f, 260f to 90f, 140f to 40f, 90f to 40f)
            world.launch(if (seed % 2 == 0) 1f else -1f, 0f, 0f, 1f, seed)
            // Bubbles that let go apart hit each other at speed; one step of that is about 10 dp and is gone in the next.
            world.run(8f) { world.assertInside(); worst = max(worst, world.deepest()) }
            assertTrue("$seed at rest ${world.deepest()}", world.deepest() < 1.5f); assertTrue("$seed settles", world.sleeping)
        }
        println("GravityWorld: shaken full screen, worst overlap in motion %.1f dp".format(worst))
        assertTrue("$worst", worst < 16f)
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

    @Test fun textStaysReadableAndTheFallDoesNotBounceLikeRubber() {
        val world = chat(240f to 60f, 130f to 44f, 200f to 80f)
        world.kick(1, 200f, 0f, 3f)
        var landed = false; var rise = 0f
        world.run(5f) {
            for (i in 0 until 3) assertTrue(abs(world.angle[i]) <= GravityWorld.MAX_ANGLE + 1e-4f)
            if (world.y[2] > screenHeight - 34f) landed = true
            if (landed) rise = max(rise, screenHeight - 32f - world.y[2])
        }
        assertTrue(landed); assertTrue("rebound $rise dp", rise < 40f)
    }

    @Test fun everyKindOfScreenComesToRest() {
        val random = kotlin.random.Random(11)
        val times = ArrayList<Float>(); var stuck = 0; var moving = 0f
        repeat(400) { case ->
            val world = GravityWorld().apply { reset(screenWidth, screenHeight) }
            var y = -random.nextFloat() * 60f; var i = 0
            while (y < screenHeight) {
                val w = 70f + random.nextFloat() * 250f; val h = listOf(40f, 58f, 80f, 130f, 260f)[random.nextInt(5)]
                world.add(if (i++ % 2 == 0) screenWidth - 8f - w / 2 else 8f + w / 2, y + h / 2, w, h); y += h + 14f
            }
            val lean = (case % 5 - 2) * .2f
            world.launch(1f, 0f, lean, 1f, case)
            var steps = 0
            while (!world.sleeping && steps < 120 * 12) { world.step(lean, 1f); steps++; moving = max(moving, world.deepest()); assertTrue(world.finite()) }
            if (!world.sleeping) stuck++
            times.add(steps * GravityWorld.STEP)
            assertTrue("overlap in case $case: ${world.deepest()}", world.deepest() < 3f)
        }
        times.sort()
        println("GravityWorld: rest after %.1f s median, %.1f s p95, %.1f s worst; still moving %d of 400".format(times[200], times[380], times.last(), stuck))
        println("GravityWorld: worst overlap in motion %.1f dp".format(moving))
        assertEquals(0, stuck); assertTrue("overlap in motion $moving", moving < 24f)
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
        assertTrue("still covers the viewport", world.y[tall] - 560f <= 2f && world.y[tall] + 560f >= screenHeight - 2f)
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
        assertEquals(screenHeight - 48f - 24f, world.y[0], 2.1f)
    }

    @Test fun everyBubbleShrinksToEightyPercentAndCollidesAtThatSize() {
        val world = chat(200f to 60f, 260f to 90f)
        world.launch(1f, 0f, 0f, 1f, 1)
        var smallest = 1f; var last = 1f; var jump = 0f
        world.run(4f) { for (i in 0 until 2) {
            smallest = minOf(smallest, world.scale[i]); if (i == 0) { jump = max(jump, abs(world.scale[0] - last)); last = world.scale[0] }
            assertEquals("the box is the visible box", world.homeHalfWidth[i] * world.scale[i], world.halfWidth[i], 1e-3f)
            assertEquals(world.homeHalfHeight[i] * world.scale[i], world.halfHeight[i], 1e-3f)
        } }
        assertTrue("smooth, $jump a step", jump < .02f); assertTrue("soft overshoot $smallest", smallest > .77f)
        for (i in 0 until 2) assertEquals(.8f, world.scale[i], 0f)
        assertEquals(200f, world.homeHalfWidth[0] * 2, 0f)
        // Stacked: the distance between the two is the distance of their smaller boxes, so no gap and no overlap shows.
        if (abs(world.x[0] - world.x[1]) < 180f) assertEquals(24f + 36f, abs(world.y[0] - world.y[1]), 2f)
    }

    @Test fun neighboursLetGoFallAndTurnIndependently() {
        val world = chat(220f to 62f, 220f to 62f, 220f to 62f, 220f to 62f, 220f to 62f)
        world.launch(1f, 0f, 0f, 1f, 9)
        world.run(.14f)
        assertTrue("the lowest one leaves first", world.scale[4] < world.scale[0])
        world.run(.16f)
        val speeds = (0 until 5).map { world.vy[it] }; val turns = (0 until 5).map { world.angle[it] }
        assertTrue("different speeds $speeds", speeds.zipWithNext().all { (a, b) -> abs(a - b) > 8f })
        assertTrue("different angles $turns", turns.zipWithNext().all { (a, b) -> abs(a - b) > .01f } && turns.any { it > 0f } && turns.any { it < 0f })
        val again = chat(220f to 62f, 220f to 62f, 220f to 62f, 220f to 62f, 220f to 62f)
        again.launch(1f, 0f, 0f, 1f, 10); again.run(.3f)
        assertTrue("another shake plays out differently", (0 until 5).any { abs(again.angle[it] - world.angle[it]) > .02f })
    }

    @Test fun aCollisionPassesMotionOnAndTurnsBothBubbles() {
        val world = GravityWorld().apply { reset(screenWidth, screenHeight) }
        world.add(120f, 300f, 120f, 40f); world.add(230f, 318f, 120f, 40f)
        world.kick(0, 500f, 0f, 0f)
        world.run(.25f, 0f, 0f)
        assertTrue("pushed ${world.vx[1]}", world.vx[1] > 60f); assertTrue("slowed ${world.vx[0]}", world.vx[0] < 400f)
        assertTrue("off-centre contact turns them", abs(world.spin[0]) + abs(world.spin[1]) > .05f)
    }

    @Test fun threeLongQuotationBubblesFallApartAndSettle() {
        val random = kotlin.random.Random(21); var turned = 0f; var apart = 0f; var worst = 0f; var aligned = 0
        repeat(400) { case ->
            val h = List(3) { 110f + random.nextFloat() * 70f }
            val world = chat(330f to h[0], 334f to h[1], 328f to h[2], top = random.nextFloat() * 40f)
            val lean = (case % 5 - 2) * .08f
            world.launch(if (case % 2 == 0) 1f else -1f, 0f, lean, 1f, case)
            var steps = 0; var most = 0f
            while (!world.sleeping && steps < 120 * 12) { world.step(lean, 1f); steps++; most = max(most, (0 until 3).maxOf { abs(world.angle[it]) }); worst = max(worst, world.deepest()); world.assertInside() }
            assertTrue("case $case settles", world.sleeping); assertTrue("case $case ${world.deepest()}", world.deepest() < 2f)
            assertTrue("order down the pile is kept", world.y[0] < world.y[1] && world.y[1] < world.y[2])
            if (abs(world.x[0] - world.x[1]) < 10f && abs(world.x[1] - world.x[2]) < 10f) aligned++
            turned += most; apart += abs(world.x[0] - world.x[1]) + abs(world.x[1] - world.x[2])
        }
        println("GravityWorld: three quotations, largest turn %.1f deg on average, neighbours %.0f dp apart, edge on edge %d of 400, worst overlap %.1f dp".format(turned / 400 * 57.3f, apart / 800, aligned, worst))
        assertTrue("$turned", turned / 400 > .12f); assertTrue("no solid block: $apart", apart / 800 > 35f && aligned < 40)
    }

    /** A pile as [world] left it, and the return the controller would start from it. */
    private fun returning(world: GravityWorld, homeX: FloatArray, homeY: FloatArray, seed: Int): GravityReturn {
        val home = GravityReturn()
        for (i in 0 until world.count) {
            home.dx[i] = world.x[i] - homeX[i]; home.dy[i] = world.y[i] - homeY[i]; home.angle[i] = world.angle[i]; home.scale[i] = world.scale[i]
            home.vx[i] = world.vx[i]; home.vy[i] = world.vy[i]; home.spin[i] = world.spin[i]; home.depth[i] = world.y[i]
        }
        home.begin(world.count, 0f, 1f, seed)
        return home
    }

    @Test fun theBubblesAreDrawnBackOneAfterAnotherAndLandExactlyHome() {
        val world = chat(180f to 58f, 300f to 130f, 112f to 40f, 220f to 64f, 260f to 90f)
        val hx = world.x.copyOf(); val hy = world.y.copyOf()
        world.launch(1f, 0f, 0f, 1f, 3); world.run(3f)
        val home = returning(world, hx, hy, 3); val from = home.dy.copyOf(); val fromX = home.dx.copyOf()
        val left = FloatArray(5) { -1f }; val arrived = FloatArray(5) { -1f }; val early = FloatArray(5); val late = FloatArray(5)
        var seconds = 0f; var past = 0f
        while (home.advance(1f / 90f)) {
            seconds += 1f / 90f
            for (i in 0 until 5) {
                if (left[i] < 0f && home.dy[i] != from[i]) left[i] = seconds
                if (left[i] >= 0f && seconds - left[i] < .1f) early[i] = max(early[i], abs(home.vy[i])) else if (left[i] >= 0f) late[i] = max(late[i], abs(home.vy[i]))
                if (arrived[i] < 0f && home.dx[i] == 0f && home.dy[i] == 0f) arrived[i] = seconds
                val length = max(1f, kotlin.math.hypot(fromX[i], from[i]))
                past = max(past, -(home.dx[i] * fromX[i] + home.dy[i] * from[i]) / length)
            }
            assertTrue("ends", seconds < GravityReturn.MAX_SECONDS + .1f)
        }
        assertTrue("$seconds", seconds in .6f..1.6f)
        assertTrue("never past its place: $past", past < 1f)
        val starts = left.sorted().zipWithNext { a, b -> b - a }
        assertTrue("staggered $starts", starts.all { it in .03f..0.1f })
        for (i in 0 until 5) if (from[i] > 60f) assertTrue("gathers speed: ${early[i]} then ${late[i]}", late[i] > early[i] * 1.3f)
        for (i in 0 until 5) { assertEquals(0f, home.dx[i], 0f); assertEquals(0f, home.dy[i], 0f); assertEquals(0f, home.angle[i], 0f); assertEquals(1f, home.scale[i], 0f) }
    }

    @Test fun aLongConversationReturnsWithinTheSameBound() {
        val random = kotlin.random.Random(5); var longest = 0f
        repeat(200) { case ->
            val home = GravityReturn()
            for (i in 0 until GravityWorld.MAX_BODIES) { home.dx[i] = random.nextFloat() * 200f - 100f; home.dy[i] = random.nextFloat() * 600f; home.angle[i] = random.nextFloat() - .5f; home.scale[i] = .8f; home.vy[i] = random.nextFloat() * 1800f - 900f; home.depth[i] = random.nextFloat() }
            home.begin(GravityWorld.MAX_BODIES, 0f, 1f, case)
            var seconds = 0f; while (home.advance(1f / 60f)) seconds += 1f / 60f
            longest = max(longest, seconds)
            for (i in 0 until GravityWorld.MAX_BODIES) { assertEquals(0f, home.dy[i], 0f); assertEquals(1f, home.scale[i], 0f) }
        }
        println("GravityReturn: 28 bubbles, longest %.2f s".format(longest))
        assertTrue("$longest", longest <= GravityReturn.MAX_SECONDS)
    }

    @Test fun aRecallBringsEveryBubbleHomeTogetherAndQuickly() {
        val home = GravityReturn()
        for (i in 0 until 6) { home.dy[i] = 100f * i + 40f; home.angle[i] = .3f; home.scale[i] = .8f }
        home.recall(6)
        home.advance(1f / 60f); val first = home.dy[0]; assertTrue(first < 40f && home.dy[5] < 540f)
        var seconds = 0f; while (home.advance(1f / 60f)) seconds += 1f / 60f
        assertTrue("$seconds", seconds < .7f)
        for (i in 0 until 6) { assertEquals(0f, home.dy[i], 0f); assertEquals(0f, home.angle[i], 0f); assertEquals(1f, home.scale[i], 0f) }
    }

    @Test fun aBrokenValueNeverBlocksTheReturn() {
        val home = GravityReturn(); home.dx[0] = Float.NaN; home.begin(1, 0f, 1f, 1)
        home.advance(.016f); assertFalse(home.advance(.016f)); assertEquals(0f, home.dx[0], 0f)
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
