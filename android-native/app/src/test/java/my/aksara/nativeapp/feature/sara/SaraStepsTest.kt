package my.aksara.nativeapp.feature.sara

import java.io.File
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.math.tan
import org.junit.Assert.*
import org.junit.Test

/** Sara's feet and legs: what stands stands still, what hangs on her hips covers her, and the camera knows when to show all of her. */
class SaraStepsTest {
    private companion object { val sara by lazy { VrmModel.read(File("src/main/assets/sara/sara.vrm").readBytes()) }; const val DT = 1 / 30f
        /** The part of her file that is skin and not cloth. */
        const val SKIN = 9 }

    private val beats = SongBeat(IntArray(400) { it * 540 }, IntArray(20) { it * 4 }, FloatArray(200) { if (it % 40 in 12..34) 1f else .5f }, floatArrayOf(.6f, .6f, .5f, .4f, 0f))
    private fun dance(kind: Dance, seconds: Int, seed: Int = 3, room: Boolean = true, each: (Int, SaraActor, VrmRig) -> Unit) {
        val actor = SaraActor(seed); val rig = VrmRig(sara); actor.music = true; actor.singing = true; actor.dance = kind; actor.room = room
        for (frame in 0 until seconds * 30) { val ms = frame * 1000L / 30; actor.beat = beats.at(ms); actor.strength = beats.strength(ms); actor.part = beats.lift(ms); rig.apply(actor.advance(DT), DT); each(frame, actor, rig) }
    }
    private fun spot(rig: VrmRig, bone: String) = sara.bones.getValue(bone).let { rig.world.copyOfRange(it * 16 + 12, it * 16 + 15) }

    @Test fun `a foot that stands does not slide and none sinks into the floor`() {
        val rest = VrmRig(sara).let { spot(it, "leftFoot")[1] }
        for (kind in Dance.entries) {
            val before = arrayOfNulls<FloatArray>(2); val asked = Array(2) { FloatArray(3) }; var stood = 0
            dance(kind, 60) { frame, actor, rig ->
                for ((i, bone) in listOf("leftFoot", "rightFoot").withIndex()) {
                    val now = spot(rig, bone); val pose = actor.pose; val place = floatArrayOf(pose.feet[i * 5], pose.feet[i * 5 + 2], pose.feet[i * 5 + 4])
                    assertTrue("$kind $frame $bone in the floor ${now[1]}", now[1] > rest - .002f)
                    // The pose leaves it where it was: then so must the leg, whatever her hips do.
                    val flat = abs(pose.feet[i * 5 + 3]) < .002f && pose.feet[i * 5 + 1] < 1e-4f
                    if (flat && place.indices.all { k -> abs(place[k] - asked[i][k]) < 1e-4f }) before[i]?.let { stood++; assertTrue("$kind $frame $bone slid", hypot(now[0] - it[0], now[2] - it[2]) < .0015f) }
                    before[i] = if (flat) now else null; asked[i] = place
                }
            }
            assertTrue("$kind stands on something $stood", stood > 300)
        }
    }

    @Test fun `only a hop takes both feet off the floor`() {
        for (step in Steps.entries) for (next in Steps.entries) {
            val feet = SaraSteps(); val pose = VrmPose(); var t = 0.0; var both = 0f; var low = 0f
            while (t < 16) { t += .03; feet.advance(t, 1.9, if (t < 8) step else next, 1f, 1f, 0f) { 0f }; pose.shift = 0f; pose.ahead = 0f; pose.rise = 0f; feet.lay(pose, 0f); both = maxOf(both, minOf(pose.feet[1], pose.feet[6])); low = minOf(low, pose.feet[1], pose.feet[6]) }
            assertTrue("$step then $next: both feet at $both", both < .012f || step == Steps.HOP || next == Steps.HOP); assertEquals("below the floor", 0f, low, 1e-4f)
        }
    }

    /** From straight in front and as high as her waist, as the camera of the app sees her. */
    private fun bare(rig: VrmRig): Int {
        val size = 90; val scale = rig.scale; val high = 1f * scale; val y0 = rig.hips - .25f * scale; val far = high / 2 / tan(Math.toRadians(9.0)).toFloat(); val f = size / high * far
        val depth = FloatArray(size * size) { 1e9f }; val own = BooleanArray(size * size); val mats = sara.skins.map { FloatArray(it.joints.size * 16).also { o -> rig.joints(it, o) } }
        for ((n, d) in sara.draws.withIndex()) {
            // Her body and its clothes share a geometry; hair and face are far above the picture.
            val g = sara.geometries[d.geometry]; if (d.geometry != sara.draws[SKIN].geometry) continue
            val own0 = n == SKIN
            val m = mats[g.skin]; val at = cache.getOrPut(d.geometry) { FloatArray(g.count * 3) }
            for (v in 0 until g.count) for (r in 0..2) { var sum = 0f; for (k in 0..3) { val w = g.weights[v * 4 + k]; if (w == 0f) continue; val o = g.joints[v * 4 + k] * 16; sum += w * (m[o + r] * g.position[v * 3] + m[o + 4 + r] * g.position[v * 3 + 1] + m[o + 8 + r] * g.position[v * 3 + 2] + m[o + 12 + r]) }; at[v * 3 + r] = sum }
            for (i in d.indices.indices step 3) {
                val x = FloatArray(3); val y = FloatArray(3); val z = FloatArray(3); var hidden = own0
                for (k in 0..2) { val v = d.indices[i + k]; z[k] = far + at[v * 3 + 2]; x[k] = size / 2f - at[v * 3] * f / z[k]; y[k] = size / 2f - (at[v * 3 + 1] - y0) * f / z[k]; if (g.position[v * 3 + 1] !in rig.hips - .14f * scale..rig.hips + .03f || abs(g.position[v * 3]) > .2f) hidden = false }
                val area = (x[1] - x[0]) * (y[2] - y[0]) - (x[2] - x[0]) * (y[1] - y[0]); if (area == 0f || !sara.materials[d.material].twoSided && area > 0) continue
                for (py in maxOf(0, y.min().toInt())..minOf(size - 1, y.max().toInt())) for (px in maxOf(0, x.min().toInt())..minOf(size - 1, x.max().toInt())) {
                    val b1 = ((px + .5f - x[0]) * (y[2] - y[0]) - (x[2] - x[0]) * (py + .5f - y[0])) / area; val b2 = ((x[1] - x[0]) * (py + .5f - y[0]) - (px + .5f - x[0]) * (y[1] - y[0])) / area; val b0 = 1 - b1 - b2
                    // A point on the edge that two pieces share belongs to both: rounding must not leave a hole there.
                    if (minOf(b0, b1, b2) < -1e-5f) continue
                    val deep = b0 * z[0] + b1 * z[1] + b2 * z[2]; val o = py * size + px; if (deep < depth[o]) { depth[o] = deep; own[o] = hidden }
                }
            }
        }
        return own.count { it }
    }
    private val cache = HashMap<Int, FloatArray>()

    @Test fun `her skirt stays down whatever her legs do`() {
        // The check sees what it must: with a thigh straight up it finds something.
        val rig = VrmRig(sara); val pose = VrmPose(); pose.set(Bone.LEFT_THIGH, -1.5f, 0f, 0f); pose.set(Bone.RIGHT_THIGH, 0f, 0f, 0f); rig.apply(pose, DT); assertTrue("the check is blind", bare(rig) > 3)
        for (kind in Dance.entries) dance(kind, 60, seed = 5) { frame, _, her -> if (frame % 12 == 0) assertEquals("$kind at frame $frame", 0, bare(her)) }
    }

    @Test fun `the whole of her is seen in a chorus and never without room`() {
        var verse = 0f; var chorus = 1f
        dance(Dance.LIVELY, 34) { frame, actor, _ -> if (frame == 30 * 8) verse = actor.wide; if (frame == 30 * 30) chorus = actor.wide }
        assertTrue("$verse $chorus", verse < .1f || chorus > .9f); assertTrue(chorus > .9f)
        dance(Dance.LIVELY, 34, room = false) { _, actor, _ -> assertEquals(0f, actor.wide, 0f) }
    }

    @Test fun `her hands stay in a narrow picture too`() {
        val cut = ArrayList<String>()
        for (aspect in listOf(.5f, .66f, 1f)) for (kind in Dance.entries) for (seed in 1..4) {
            var most = 0f; var where = ""
            dance(kind, 60, seed) { frame, actor, rig -> if (frame > 60) { val half = SaraCamera.of(rig, aspect, SaraShot.WAIST, actor).high * aspect / 2
                for (bone in listOf("leftMiddleDistal", "rightMiddleDistal")) { val x = abs(spot(rig, bone).let { it[0] * cos(actor.orbit) + it[2] * sin(actor.orbit) } + actor.pan * rig.scale) / half; if (x > most) { most = x; where = "frame $frame, camera ${actor.wide}" } } } }
            if (most >= 1.03f) cut += "$aspect $kind $seed reaches $most at $where"
        }
        assertTrue(cut.joinToString("\n"), cut.isEmpty())
    }

    @Test fun `in a talk she is near while somebody speaks and whole when it is quiet`() {
        val actor = SaraActor(3); actor.room = true; fun pass(seconds: Int) { var last = actor.wide; repeat(seconds * 30) { actor.advance(DT); assertTrue("no jump", abs(actor.wide - last) < .04f); last = actor.wide } }
        pass(10); assertTrue("${actor.wide}", actor.wide > .95f)
        actor.speaking = true; actor.level = .5f; pass(4); assertTrue("${actor.wide}", actor.wide < .05f)
        actor.speaking = false; actor.listening = true; actor.near = true; pass(8); assertTrue(actor.wide < .05f)
        actor.near = false; pass(12); assertTrue(actor.wide > .95f)
    }

    @Test fun `she comes back to both feet when the song ends`() {
        val actor = SaraActor(3); val rig = VrmRig(sara); val home = spot(VrmRig(sara), "leftFoot"); actor.music = true; actor.singing = true; actor.dance = Dance.LIVELY; actor.room = true
        for (frame in 0 until 900) { actor.beat = beats.at(frame * 1000L / 30); actor.part = 1f; rig.apply(actor.advance(DT), DT) }
        actor.music = false; actor.beat = Double.NaN; repeat(30 * 6) { rig.apply(actor.advance(DT), DT) }
        val now = spot(rig, "leftFoot"); assertTrue("${now.toList()} ${home.toList()}", hypot(now[0] - home[0], now[2] - home[2]) < .05f)
    }
}
