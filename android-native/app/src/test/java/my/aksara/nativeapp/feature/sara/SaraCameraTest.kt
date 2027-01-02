package my.aksara.nativeapp.feature.sara

import java.io.File
import kotlin.math.abs
import org.junit.Assert.*
import org.junit.Test

/** The camera round Sara: it moves in takes, and whatever it does she stays in the picture, covered, and looks at who is there. */
class SaraCameraTest {
    private companion object { val sara by lazy { VrmModel.read(File("src/main/assets/sara/sara.vrm").readBytes()) }; const val DT = 1 / 30f; val WHOLE = setOf(Take.ARC, Take.PULL, Take.COUNTER, Take.WIDE) }
    private val beats = SongBeat(IntArray(400) { it * 540 }, IntArray(20) { it * 4 }, FloatArray(200) { if (it % 40 in 12..34) 1f else .5f }, floatArrayOf(.6f, .6f, .5f, .4f, 0f))
    private fun spot(rig: VrmRig, bone: String) = sara.bones.getValue(bone).let { rig.world.copyOfRange(it * 16 + 12, it * 16 + 15) }
    private fun dance(kind: Dance, seconds: Int, seed: Int, each: (Int, SaraActor, VrmRig) -> Unit) {
        val actor = SaraActor(seed); val rig = VrmRig(sara); actor.music = true; actor.singing = true; actor.dance = kind; actor.room = true
        for (frame in 0 until seconds * 30) { val ms = frame * 1000L / 30; actor.beat = beats.at(ms); actor.strength = beats.strength(ms); actor.part = beats.lift(ms); rig.apply(actor.advance(DT), DT); each(frame, actor, rig) }
    }
    /** Where a point is in the picture: -1 to 1 to the right and up. */
    private fun SaraCamera.seen(p: FloatArray, up: Float = 0f): FloatArray { val v = FloatArray(3) { view[it] * p[0] + view[4 + it] * (p[1] + up) + view[8 + it] * p[2] + view[12 + it] }; return floatArrayOf(lens[0] * v[0] / -v[2], lens[5] * v[1] / -v[2]) }
    /** How high the camera stands. */
    private fun SaraCamera.height() = -(view[4] * view[12] + view[5] * view[13] + view[6] * view[14])

    @Test fun `in every dance her face and hands stay in the picture and the whole of her is not cut`() {
        val out = ArrayList<String>(); val takes = HashSet<Take>()
        for (kind in Dance.entries) for (seed in 1..3) { val worst = HashMap<String, Pair<Float, String>>()
            dance(kind, 150, seed) { frame, actor, rig -> takes += actor.director.take; if (frame > 60) for (aspect in listOf(.5f, .66f, 1f)) { val cam = SaraCamera.of(rig, aspect, SaraShot.WAIST, actor)
                fun most(what: String, v: Float) { if (v > (worst[what]?.first ?: -9f)) worst[what] = v to "$aspect at ${frame / 30f} ${actor.director.take} seen ${actor.seen} wide ${actor.wide}" }
                val face = cam.seen(spot(rig, "head"), .06f * rig.scale); most("face aside", abs(face[0]) - .80f); most("face high", cam.seen(spot(rig, "head"), .21f * rig.scale)[1] - 1f); most("face low", -face[1] - .1f)
                for (hand in listOf("leftMiddleDistal", "rightMiddleDistal")) { val at = cam.seen(spot(rig, hand)); most("hand aside", abs(at[0]) - 1.05f); most("hand high", at[1] - 1.06f) }
                // The takes that are there to show all of her, once the one before has gone.
                if (actor.wide > .97f && actor.seen > .92f && actor.drop < .01f && actor.director.take in WHOLE) for (foot in listOf("leftFoot", "rightFoot")) { val at = cam.seen(spot(rig, foot), -.06f * rig.scale); most("foot low", -at[1] - 1f); most("foot aside", abs(at[0]) - 1f) }
                // Never below her hips and never looking up at her, in any picture that shows them.
                assertTrue("camera at ${cam.height()} of ${rig.hips}", actor.wide < .6f || cam.height() > rig.hips - .02f * rig.scale); assertTrue(actor.tilt >= 0f) } }
            worst.filterValues { it.first > 0 }.forEach { (what, v) -> out += "$kind $seed $what $v" } }
        assertTrue(out.joinToString("\n"), out.isEmpty())
        for (take in Take.entries.filter { it.dances }) assertTrue("$take is never seen: $takes", take in takes)
    }

    @Test fun `wherever a finger leads her her face stays in the picture`() {
        for (verse in listOf(true, false)) for (room in listOf(true, false)) for (seed in 1..3) { val actor = SaraActor(seed); val rig = VrmRig(sara); actor.room = room; var led = 0; var near = 1f
            for (frame in 0 until 30 * 40) { val t = frame / 30.0; actor.music = true; actor.singing = true; actor.dance = if (seed == 1) Dance.GROOVE else Dance.LIVELY; actor.part = if (verse) .1f else 1f; actor.strength = 1f; actor.beat = t * 1.7
                // To one edge and the other, slowly and then quickly, and up and down.
                if (t > 12) { val p = t - 12; actor.fingerX = kotlin.math.sin(p * (if (p < 14) .9 else 2.6)).toFloat(); actor.fingerY = kotlin.math.sin(p * .7).toFloat() * .8f }
                rig.apply(actor.advance(DT), DT); val dancing = actor.javaClass.getDeclaredField("dancing").also { it.isAccessible = true }.get(actor) as SaraDance
                if (t > 12) { if (dancing.led > .9f) led++; near = minOf(near, actor.wide); for (aspect in listOf(.5f, .66f, 1f)) { val cam = SaraCamera.of(rig, aspect, SaraShot.WAIST, actor); val head = spot(rig, "head"); val at = cam.seen(head, .06f * rig.scale)
                    // The head is about sixteen centimetres wide: both cheeks count.
                    val half = .09f * rig.scale * cam.lens[0] / (-(cam.view[2] * head[0] + cam.view[6] * head[1] + cam.view[10] * head[2] + cam.view[14]))
                    assertTrue("verse $verse room $room $seed at $t, $aspect: ${at[0]} and $half", abs(at[0]) + half < .97f); assertTrue(at[1] in -.2f..0.95f) } } }
            assertTrue("led $led", led > 600); if (!room) assertEquals(0f, near, 0f) }
    }

    @Test fun `at rest and in a talk her face stays in the picture too`() {
        for (seed in 1..6) { val her = SaraActor(seed); val rig = VrmRig(sara); her.room = true
            for (frame in 0 until 180 * 30) { val p = frame / 30 % 60; her.speaking = p in 40..52; her.near = her.speaking; her.level = if (her.speaking) .4f else 0f; rig.apply(her.advance(DT), DT)
                if (frame % 3 == 0) for (aspect in listOf(.5f, .66f, 1f)) { val cam = SaraCamera.of(rig, aspect, SaraShot.WAIST, her); val at = cam.seen(spot(rig, "head"), .06f * rig.scale); assertTrue("$seed at ${frame / 30f} $aspect ${her.director.take}: ${at.toList()}", abs(at[0]) < .55f && at[1] in -.25f..0.9f) } } }
    }

    @Test fun `it goes far round her in a song from take to take and never cuts or hurries`() {
        for (kind in Dance.entries) { val order = ArrayList<Take>(); val beat = ArrayList<Double>(); var old: FloatArray? = null; var speed: FloatArray? = null; var left = 0f; var right = 0f; var high = 0f; var near = 1f; var lens = 1f; var long = 1f
            dance(kind, 240, 4) { frame, actor, _ -> val now = floatArrayOf(actor.orbit, actor.tilt, actor.roll, actor.lens, actor.seen, actor.drop, actor.pan)
                if (order.lastOrNull() != actor.director.take) { order += actor.director.take; beat += frame / 30.0 }
                old?.let { o -> val v = FloatArray(7) { (now[it] - o[it]) * 30 }; for (i in 0..6) assertTrue("$kind $frame number $i goes at ${v[i]}", abs(v[i]) < .75f); speed?.let { s -> for (i in 0..6) assertTrue("$kind $frame number $i jolts ${v[i] - s[i]}", abs(v[i] - s[i]) < .09f) }; speed = v }; old = now
                left = maxOf(left, now[0]); right = minOf(right, now[0]); high = maxOf(high, now[1]); near = minOf(near, now[4]); lens = maxOf(lens, now[3]); long = minOf(long, now[3]) }
            assertTrue("$kind $left $right", left > .56f && right < -.56f && left < .66f && right > -.66f); assertTrue("$kind high $high", high > .12f); assertTrue("$kind near $near", near < .62f); assertTrue("$kind lens $long $lens", lens > 1.25f && long < .97f)
            assertTrue("$kind $order", order.size >= 18); assertTrue("$kind stays ${beat.zipWithNext { a, b -> b - a }.drop(1).average()}", beat.zipWithNext { a, b -> b - a }.drop(1).average() > 3) }
    }

    @Test fun `in a song she is really seen from the side and from far and near`() {
        for (kind in Dance.entries) { var n = 0; var aside = 0; var far = 0; var chorus = 0; var small = 0; var near = 0; var body = 0f; var sum = 0f; var old = 0f; var quick = 0f
            for (seed in 1..3) dance(kind, 200, seed) { frame, actor, rig -> if (frame > 150) { n++; val round = abs(actor.orbit); sum += round; if (round > .35f) aside++; if (round > .5f) far++; quick = maxOf(quick, abs(actor.orbit - old) * 30)
                val cam = SaraCamera.of(rig, .5625f, SaraShot.WAIST, actor); val l = spot(rig, "leftUpperArm"); val r = spot(rig, "rightUpperArm"); val d = FloatArray(3) { l[it] - r[it] }
                // Her shoulders stay turned away from the camera: her body does not follow it round.
                body += kotlin.math.atan2(abs(cam.view[2] * d[0] + cam.view[6] * d[1] + cam.view[10] * d[2]), abs(cam.view[0] * d[0] + cam.view[4] * d[1] + cam.view[8] * d[2]))
                if (actor.wide > .95f) { chorus++; val size = (cam.seen(spot(rig, "head"), .21f * rig.scale)[1] - minOf(cam.seen(spot(rig, "leftFoot"))[1], cam.seen(spot(rig, "rightFoot"))[1])) / 2; if (size < .55f) small++; if (size > .85f) near++ } }; old = actor.orbit }
            assertTrue("$kind stands on average ${sum / n} round her", sum / n > .28f); assertTrue("$kind $aside $far of $n", aside > n * .4 && far > n * .1); assertTrue("$kind shoulders ${body / n}", body / n > .2f)
            assertTrue("$kind small $small near $near of $chorus", small < chorus * .35 && near > chorus * .07); assertTrue("$kind $quick", quick < .62f) }
    }

    @Test fun `her hands come no farther out than each move says`() {
        val out = HashMap<String, Float>()
        for (kind in Dance.entries) for (seed in 1..2) dance(kind, 200, seed) { _, actor, rig -> val dance = actor.javaClass.getDeclaredField("dancing").also { it.isAccessible = true }.get(actor) as SaraDance
            val weight = SaraDance::class.java.getDeclaredField("weight").also { it.isAccessible = true }.get(dance) as FloatArray; val move = weight.indices.maxByOrNull { weight[it] }!!
            if (dance.turning == 0f && weight[move] > .95f) for (hand in listOf("leftMiddleDistal", "rightMiddleDistal")) for (round in listOf(-.6f, 0f, .6f)) { val p = spot(rig, hand); val far = abs((p[0] * kotlin.math.cos(round) + p[2] * kotlin.math.sin(round)) / rig.scale + actor.pan - actor.director.side)
                val over = far - (if (move == SaraDance.PHRASE) dance.phrase!!.reach else SaraDance.REACH[move]); val name = if (move == SaraDance.PHRASE) dance.phrase!!.name else "$move"; if (over > .06f) out.merge(name, over, ::maxOf) } }
        assertTrue("$out", out.isEmpty())
    }

    @Test fun `her skirt covers her from every side it is seen from`() {
        val sight = SaraSight(sara)
        for (kind in Dance.entries) for (seed in listOf(2, 6, 8)) dance(kind, 100, seed) { frame, _, rig -> if (frame % 10 == 0) for (round in listOf(-.66f, 0f, .66f)) assertEquals("$kind $seed at $frame from $round", 0, sight.bare(rig, round)) }
    }

    @Test fun `in a talk it drifts while she speaks and stands straight for who speaks to her`() {
        for (seed in 1..4) { val her = SaraActor(seed); her.room = true; var most = 0f; var old = 0f; val takes = HashSet<Take>(); fun pass(seconds: Int, each: () -> Unit = {}) = repeat(seconds * 30) { her.advance(DT); assertTrue("$seed hurries", abs(her.orbit - old) * 30 < .2f); old = her.orbit; each() }
            her.near = true; her.speaking = true; her.level = .5f; pass(70) { most = maxOf(most, abs(her.orbit)); takes += her.director.take }
            assertTrue("$seed drifts $most", most in .2f..0.35f); assertTrue("$takes", takes.size >= 2)
            her.speaking = false; her.listening = true; pass(7); assertTrue("$seed ${her.orbit} ${her.tilt}", abs(her.orbit) < .03f && her.tilt < .01f && abs(her.roll) < .002f && abs(her.seen - 1) < .01f) }
    }

    @Test fun `at rest every kind of take comes and a small stage keeps the camera it had`() {
        val takes = HashSet<Take>(); for (seed in 1..6) { val her = SaraActor(seed); her.room = true; var last = Take.STILL; repeat(300 * 30) { her.advance(DT); takes += her.director.take; if (her.director.take != last) last = her.director.take } }
        for (take in listOf(Take.REST_HIGH, Take.REST_RISE, Take.REST_OUT, Take.REST_SIDE, Take.BACK, Take.STILL, Take.PEEP)) assertTrue("$take $takes", take in takes)
        val small = SaraActor(5); small.music = true; repeat(60 * 30) { small.advance(DT); assertTrue(small.orbit == 0f && small.tilt == 0f && small.roll == 0f && small.lens == 1f && small.seen == 1f && small.drop == 0f && small.pan == 0f) }
        val rig = VrmRig(sara); val now = SaraCamera.of(rig, .6f, SaraShot.WHOLE, small); assertEquals("straight on", 0f, now.view[6], 0f); assertEquals(1f, abs(now.view[10]), 1e-6f)
        // No time passes for somebody who removed animations.
        val still = SaraActor(5); still.room = true; still.music = true; repeat(900) { still.advance(0f) }; assertTrue(still.orbit == 0f && still.seen == 1f && still.tilt == 0f)
    }

    @Test fun `her eyes find the person from every side`() {
        var beyond = 0; var n = 0; var sum = 0f
        for (seed in 1..3) dance(Dance.GROOVE, 120, seed) { frame, actor, _ -> val dance = actor.javaClass.getDeclaredField("dancing").also { it.isAccessible = true }.get(actor) as SaraDance
            if (frame > 90 && dance.turning == 0f && abs(actor.pose.spin) < .1f) { val off = abs(actor.pose.lookLeft); if (off > 1.1f) beyond++; sum += off; n++ } }
        // One is as far as they go.
        assertTrue("$beyond of $n", beyond < n * .05); assertTrue("${sum / n}", sum / n < .6f)
    }
}
