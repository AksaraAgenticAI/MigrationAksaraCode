package my.aksara.nativeapp.feature.sara

import java.io.File
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.sqrt
import org.junit.Assert.*
import org.junit.Test

/** What she does of her own accord, the looks that came with it, and how loosely she moves. */
class SaraActsTest {
    private companion object { val sara by lazy { VrmModel.read(File("src/main/assets/sara/sara.vrm").readBytes()) }; const val DT = 1 / 30f }
    private val sight by lazy { SaraSight(sara) }
    private fun spot(rig: VrmRig, bone: String) = sara.bones.getValue(bone).let { rig.world.copyOfRange(it * 16 + 12, it * 16 + 15) }
    private fun far(a: FloatArray, b: FloatArray) = sqrt((0..2).sumOf { (a[it] - b[it]).toDouble().let { d -> d * d } }).toFloat()
    /** Seen whole and quiet, or from near, and then one play from its first to its last moment and a second more. */
    private fun play(act: Act, seed: Int = 12, each: (Float, SaraActor, VrmRig) -> Unit) {
        val actor = SaraActor(seed); val rig = VrmRig(sara); actor.room = act.whole; var f = 0
        while (f < 60 || act.whole && actor.wide < .985f || actor.mien.hold != null) { rig.apply(actor.advance(DT), DT); assertTrue("she never comes to rest", f++ < 3000) }
        actor.acts.begin(act); for (i in 0 until ((act.long + 1) * 30).toInt()) { rig.apply(actor.advance(DT), DT); each(i * DT, actor, rig) }
    }

    @Test fun `left alone she does all of it in turn and never the same twice`() {
        for (whole in listOf(false, true)) { val actor = SaraActor(4); actor.room = whole; val seen = ArrayList<Act>(); var last: Act? = null
            repeat(30 * 60 * 6) { actor.advance(DT); val now = actor.act; if (now != null && now != last) seen += now; last = now }
            assertTrue("$seen", seen.zipWithNext().none { (a, b) -> a == b }); val wanted = if (whole) Act.entries.toSet() else Act.entries.filter { !it.whole }.toSet()
            assertEquals("$seen", wanted, seen.toSet()); assertTrue("it is not all she does: ${seen.size}", seen.size in 12..30) }
    }
    @Test fun `a word a question a touch and a song come first`() {
        val calls = listOf<(SaraActor) -> Unit>({ it.speaking = true; it.level = .5f }, { it.near = true }, { it.thinking = true }, { it.fingerX = .2f; it.fingerY = .1f }, { it.music = true; it.beat = 1.0 }, { it.mood = Mood.SAD })
        for (act in Act.entries) for (call in calls) { val actor = SaraActor(3); actor.room = act.whole; repeat(30 * 20) { actor.advance(DT) }; actor.acts.begin(act); repeat(20) { actor.advance(DT) }
            call(actor); repeat(2) { actor.advance(DT) }; assertNull("$act", actor.act); repeat(90) { actor.advance(DT); assertNull("$act", actor.act) } }
    }
    @Test fun `nothing she plays is quick slides or uncovers her`() {
        for (act in Act.entries) for (seed in listOf(12, 13, 14)) { var old: List<FloatArray>? = null; var soles: FloatArray? = null; var asked: FloatArray? = null; var through = 0f; var n = 0
            play(act, seed) { t, actor, rig -> val now = listOf(spot(rig, "leftHand"), spot(rig, "rightHand")); old?.let { o -> for (i in 0..1) { val v = far(now[i], o[i]) * 30; assertTrue("$act $seed at $t: a hand goes $v m/s", v < 1.8f) } }; old = now
                if (act.whole) { val s = rig.soles.clone(); val pose = actor.pose; assertTrue("$act $seed at $t she floats", minOf(pose.feet[1], pose.feet[6]) < 1e-4f); val place = FloatArray(6) { pose.feet[it / 3 * 5 + intArrayOf(0, 2, 4)[it % 3]] }
                    for (i in 0..1) if (pose.feet[i * 5 + 1] < 1e-5f && abs(pose.feet[i * 5 + 3]) < .002f) asked?.let { a -> if ((0..2).all { abs(a[i * 3 + it] - place[i * 3 + it]) < 1e-5f }) soles?.let { assertTrue("$act $seed at $t a foot slides", hypot(s[i * 3] - it[i * 3], s[i * 3 + 1] - it[i * 3 + 1]) < .004f) } }
                    soles = s; asked = place }
                if ((t * 30).toInt() % 9 == 0) { for (round in listOf(-.6f, 0f, .6f)) assertEquals("$act $seed at $t from $round", 0, sight.bare(rig, round)); through += sight.sunk(rig); n++ } }
            assertTrue("$act: ${through / n} of her fingers are in her dress", through / n < .02f) }
    }
    @Test fun `she walks a few steps to one side and comes back`() {
        for (seed in 12..15) { var most = 0f; var end = 0f; var start = Float.NaN; val feet = IntArray(2); val up = BooleanArray(2)
            play(Act.WALK, seed) { _, actor, rig -> val x = spot(rig, "hips")[0]; if (start.isNaN()) start = x; most = maxOf(most, abs(x - start)); end = abs(x - start)
                for (i in 0..1) { val off = actor.pose.feet[i * 5 + 1] > .01f; if (off && !up[i]) feet[i]++; up[i] = off } }
            assertTrue("$seed: $most m", most in .22f..0.48f); assertTrue("$seed: back within $end m", end < .1f); assertTrue("$seed: both feet go ${feet.toList()}", feet.all { it >= 3 }) }
    }
    @Test fun `her back is turned and her face is not`() {
        var least = 9f; var turned = 0f
        play(Act.SHOULDER) { t, actor, rig -> if (t in 3.5f..5f) { turned = maxOf(turned, abs(actor.pose.spin)); val o = sara.bones.getValue("head") * 16; val side = if (sara.first) 1f else -1f; least = minOf(least, side * rig.world[o + 10] / sqrt(rig.world[o + 8] * rig.world[o + 8] + rig.world[o + 10] * rig.world[o + 10])) } }
        assertTrue("$turned", turned > 1.5f); assertTrue("her face is to be seen: $least", abs(least) > .6f)
    }
    @Test fun `her irises are small in a fright and wide for what she likes`() {
        fun iris(which: Look): Float { val her = SaraActor(3); repeat(60) { her.advance(DT) }; her.mien.show(which, 2f, 1f); repeat(28) { her.advance(DT) }; return her.pose.iris }
        val plain = iris(Look.TEASE); assertTrue("$plain", abs(plain - 1) < .05f); assertTrue(iris(Look.SHOCK) < .75f); assertTrue(iris(Look.CURIOUS) > 1.08f); assertTrue(iris(Look.TENDER) > 1.08f)
        // It grows round its own middle: the eye looks where it looked.
        val rig = VrmRig(sara); val pose = VrmPose(); rig.apply(pose, DT); val node = sara.bones.getValue("leftEye") * 16; val still = rig.world.copyOfRange(node, node + 16); pose.iris = .7f; rig.apply(pose, DT)
        val g = sara.geometries.first { g -> g.skin >= 0 && g.mesh == rig.faceMesh && (0 until g.count).any { v -> (0..3).any { k -> g.weights[v * 4 + k] > .9f && sara.skins[g.skin].joints[g.joints[v * 4 + k].toInt()] * 16 == node } } }
        fun middle(m: FloatArray): Float { var low = 9f; var high = -9f; for (v in 0 until g.count) if ((0..3).any { k -> g.weights[v * 4 + k] > .9f && sara.skins[g.skin].joints[g.joints[v * 4 + k].toInt()] * 16 == node }) { val x = m[0] * (g.position[v * 3] - still[12]) + m[12]; low = minOf(low, x); high = maxOf(high, x) }; return (low + high) / 2 }
        assertEquals(middle(still), middle(rig.world.copyOfRange(node, node + 16)), .0015f)
    }
    @Test fun `brows set out first and the mouth last`() {
        val her = SaraActor(3); repeat(60) { her.advance(DT) }; her.mien.show(Look.SHOCK, 2f, 1f); val from = her.pose.fine.toMap(); val seen = ArrayList<Map<String, Float>>(); repeat(45) { her.advance(DT); seen += her.pose.fine.toMap() }
        fun half(name: String): Int { val a = from.getValue(name); val b = seen.last().getValue(name); return seen.indexOfFirst { abs(it.getValue(name) - a) > abs(b - a) / 2 } }
        val brow = half("BRW_Surprised"); val eye = half("EYE_Surprised"); val mouth = half("MTH_Surprised"); assertTrue("$brow $eye $mouth", brow < eye && eye < mouth)
    }
    @Test fun `one look melts into the next`() {
        var empty = 0; var n = 0; for (seed in 1..4) { val her = SaraActor(seed); repeat(30 * 90) { her.advance(DT); if (it > 60) { n++; if (Look.entries.maxOf { l -> her.mien[l] } < .12f) empty++ } } }
        assertTrue("$empty of $n without any look", empty < n / 12)
    }
    @Test fun `she counts on her fingers one after another while she thinks`() {
        val her = SaraActor(3); her.thinking = true; val at = IntArray(4) { -1 }; repeat(30 * 9) { f -> her.advance(DT); for (d in 1..3) { val bent = handJointCurl(her.pose.rightFingers, her.pose.fingerOffset[15 + d * 3 + 1], d, 1); if (f > 30 * 3 && at[d] < 0 && bent < .35f) at[d] = f } }
        assertTrue(at.toList().toString(), at[1] in 0 until at[2] && at[2] < at[3])
    }
    @Test fun `no hand stops dead and no two fingers are bent alike`() {
        var alike = 0; var still = 0; var n = 0; val stops = IntArray(2)
        for (seed in 1..3) { val actor = SaraActor(seed); val rig = VrmRig(sara); actor.room = true; var old = FloatArray(0); val joints = listOf(Bone.LEFT_ARM, Bone.LEFT_FOREARM, Bone.LEFT_HAND, Bone.RIGHT_ARM, Bone.RIGHT_FOREARM, Bone.RIGHT_HAND); val peak = FloatArray(6); var hand = FloatArray(3)
            for (f in 0 until 30 * 80) { val p = actor.advance(DT); rig.apply(p, DT); val t = p.turns.clone(); val h = spot(rig, "leftHand")
                if (f > 60) { n++; if (far(h, hand) * 30 < .005f) still++
                    for (i in 0..1) { val c = FloatArray(4) { d -> handJointCurl(if (i == 0) p.leftFingers else p.rightFingers, p.fingerOffset[i * 15 + (d + 1) * 3 + 1], d + 1, 1) }; if (c.max() - c.min() < .06f) alike++ }
                    var s = 0; for ((j, b) in joints.withIndex()) { val v = sqrt((0..2).sumOf { ((t[b.ordinal * 3 + it] - old[b.ordinal * 3 + it]) * 30.0).let { d -> d * d } }).toFloat(); peak[j] = maxOf(peak[j], v); if (peak[j] > .35f && v < .07f) { s++; peak[j] = 0f } }; stops[0] += s; if (s > 1) stops[1] += s }
                old = t; hand = h } }
        assertTrue("fingers alike in $alike of $n", alike < n / 20); assertTrue("still in $still of $n", still < n / 8); assertTrue("joints that stop together: ${stops.toList()}", stops[1] < stops[0] * .3f)
    }
    @Test fun `an arm goes a little too far and comes back`() {
        val her = SaraActor(3); repeat(90) { her.advance(DT) }; her.thinking = true; val way = ArrayList<Float>(); repeat(75) { way += her.advance(DT).turns[Bone.RIGHT_FOREARM.ordinal * 3 + 1] }
        assertTrue("${way.max()} then ${way.last()}", way.max() > way.takeLast(10).average() + .01f)
    }
}
