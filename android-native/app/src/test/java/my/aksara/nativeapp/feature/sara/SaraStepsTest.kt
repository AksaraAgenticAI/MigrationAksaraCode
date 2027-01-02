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

    /** A quiet Voice Chat: nobody speaks and the whole of her is seen. */
    private fun rest(seconds: Int, seed: Int, each: (Int, SaraActor, VrmRig) -> Unit) { val actor = SaraActor(seed); val rig = VrmRig(sara); actor.room = true; actor.listening = true; for (frame in 0 until seconds * 30) { rig.apply(actor.advance(DT), DT); each(frame, actor, rig) } }
    /** Where her weight is over the floor, from the parts of a body and what each weighs. */
    private val parts = listOf(Triple("head", "head", .08f), Triple("hips", "neck", .50f)) + listOf("left", "right").flatMap { s -> listOf(Triple(s + "UpperLeg", s + "LowerLeg", .10f), Triple(s + "LowerLeg", s + "Foot", .047f), Triple(s + "Foot", s + "Toes", .014f), Triple(s + "UpperArm", s + "LowerArm", .027f), Triple(s + "LowerArm", s + "Hand", .022f)) }
    private fun weight(rig: VrmRig): FloatArray { val sum = FloatArray(2); var all = 0f; for ((a, b, w) in parts) { val p = spot(rig, a); val q = spot(rig, b); sum[0] += w * (p[0] + q[0]) / 2; sum[1] += w * (p[2] + q[2]) / 2; all += w }; return FloatArray(2) { sum[it] / all } }

    @Test fun `at rest her feet carry her`() {
        val seen = HashSet<Stance>(); var hips = 0f; var knees = 0f; var moving = 0; var frames = 0
        for (seed in 1..5) { var old: FloatArray? = null; var asked: FloatArray? = null
            rest(75, seed) { frame, actor, rig -> seen += actor.feetNow; val s = rig.soles; val now = s.clone(); val pose = actor.pose
                val off = FloatArray(2) { pose.feet[it * 5 + 1] }; assertTrue("$seed $frame both feet are off the floor", minOf(off[0], off[1]) < 1e-4f)
                // Her weight is over the ground between the feet that stand, or over the only one.
                val a = if (off[0] < .02f) 0 else 3; val b = if (off[1] < .02f) 3 else 0; val c = weight(rig); val dx = s[b] - s[a]; val dz = s[b + 1] - s[a + 1]; val l = dx * dx + dz * dz
                val u = if (l < 1e-6f) 0f else (((c[0] - s[a]) * dx + (c[1] - s[a + 1]) * dz) / l).coerceIn(0f, 1f); val far = hypot(c[0] - s[a] - u * dx, c[1] - s[a + 1] - u * dz); assertTrue("$seed $frame ${actor.feetNow} she would fall: $far", far < .075f)
                val place = FloatArray(6) { pose.feet[it / 3 * 5 + intArrayOf(0, 2, 4)[it % 3]] }
                for (i in 0..1) if (off[i] < 1e-5f && abs(pose.feet[i * 5 + 3]) < .002f) asked?.let { o -> if ((0..2).all { abs(o[i * 3 + it] - place[i * 3 + it]) < 1e-5f }) old?.let { assertTrue("$seed $frame slid", hypot(now[i * 3] - it[i * 3], now[i * 3 + 1] - it[i * 3 + 1]) < .004f) } }
                old = now; asked = place; frames++; if (maxOf(off[0], off[1]) > .002f) moving++
                hips = maxOf(hips, abs(pose.turns[Bone.HIPS.ordinal * 3 + 2]))
                for (side in listOf("left", "right")) { val t = spot(rig, side + "UpperLeg"); val k = spot(rig, side + "LowerLeg"); val f = spot(rig, side + "Foot"); 
                    fun d(p: FloatArray, q: FloatArray) = kotlin.math.sqrt((0..2).sumOf { ((p[it] - q[it]) * (p[it] - q[it])).toDouble() }).toFloat()
                    knees = maxOf(knees, 1 - d(t, f) / (d(t, k) + d(k, f))) }
            } }
        assertTrue("$seen", seen.size >= 7); assertTrue("hips $hips", hips > .10f); assertTrue("a knee gives $knees", knees > .02f)
        assertTrue("steps are seldom: $moving of $frames", moving in frames / 50..frames / 6)
    }

    @Test fun `whatever interrupts her no joint jerks or bends too far`() {
        val names = listOf("head", "hips", "leftHand", "rightHand")
        fun cut(a: FloatArray, b: FloatArray) = FloatArray(3) { a[it] - b[it] }
        fun length(a: FloatArray) = kotlin.math.sqrt(a[0] * a[0] + a[1] * a[1] + a[2] * a[2])
        fun angle(a: FloatArray, b: FloatArray) = Math.toDegrees(kotlin.math.acos(((a[0] * b[0] + a[1] * b[1] + a[2] * b[2]) / (length(a) * length(b))).coerceIn(-1f, 1f).toDouble()))
        for (seed in 1..4) { val chance = kotlin.random.Random(seed); val actor = SaraActor(seed); val rig = VrmRig(sara); actor.room = true; var next = 0f; val at = HashMap<String, FloatArray>(); val speed = HashMap<String, FloatArray>()
            for (frame in 0 until 60 * 80) { val t = frame / 60f
                if (t > next) { next = t + .4f + chance.nextFloat() * 5; val k = chance.nextInt(8); actor.speaking = k == 1 || k == 6; actor.music = k == 2 || k == 3; actor.singing = k == 3; actor.listening = k == 0 || k == 4; actor.near = k == 4; actor.thinking = k == 5
                    actor.mood = Mood.entries[chance.nextInt(Mood.entries.size)]; actor.dance = Dance.entries[chance.nextInt(4)]; actor.fingerX = if (k == 7) chance.nextFloat() * 2 - 1 else Float.NaN; actor.fingerY = if (k == 7) chance.nextFloat() * 2 - 1 else Float.NaN }
                actor.level = if (actor.speaking) .3f + .3f * sin(t * 9) else 0f; actor.beat = if (actor.music) t * 1.9 else Double.NaN; actor.part = if (actor.music && t % 40 > 15) 1f else .2f
                rig.apply(actor.advance(1 / 60f), 1 / 60f)
                for (n in names) { val now = spot(rig, n); at[n]?.let { b -> val v = FloatArray(3) { (now[it] - b[it]) * 60 }; speed[n]?.let { assertTrue("$seed at $t: $n jerks ${length(cut(v, it))} m/s", length(cut(v, it)) < .9f) }; speed[n] = v }; at[n] = now }
                for (s in listOf("left", "right")) { val elbow = angle(cut(spot(rig, s + "LowerArm"), spot(rig, s + "UpperArm")), cut(spot(rig, s + "Hand"), spot(rig, s + "LowerArm"))); assertTrue("$seed at $t: elbow $elbow", elbow < 153)
                    val knee = angle(cut(spot(rig, s + "LowerLeg"), spot(rig, s + "UpperLeg")), cut(spot(rig, s + "Foot"), spot(rig, s + "LowerLeg"))); assertTrue("$seed at $t: knee $knee", knee < 120) }
            } }
    }

    @Test fun `nothing of a shoe goes through the floor and the toes stay on it while the heel is up`() {
        val rig = VrmRig(sara); val pose = VrmPose(); pose.stand = 1f; pose.rise = -.05f
        val toe = sara.bones.getValue("leftToes"); val g = sara.geometries.first { g -> g.skin >= 0 && (0 until g.count * 4).any { g.weights[it] > .5f && sara.skins[g.skin].joints[g.joints[it].toInt()] == toe } }; val skin = sara.skins[g.skin]
        val sole = (0 until g.count).filter { g.position[it * 3 + 1] < .03f }; val m = FloatArray(skin.joints.size * 16)
        fun low(): Float { rig.joints(skin, m); return sole.minOf { v -> (0..3).sumOf { k -> val w = g.weights[v * 4 + k]; val o = g.joints[v * 4 + k] * 16; (w * (m[o + 1] * g.position[v * 3] + m[o + 5] * g.position[v * 3 + 1] + m[o + 9] * g.position[v * 3 + 2] + m[o + 13])).toDouble() }.toFloat() } }
        rig.apply(pose, DT); val flat = low(); var before = spot(rig, "leftFoot")
        for (i in 0..40) { pose.feet[3] = i * .025f; rig.apply(pose, DT); val y = low(); assertTrue("heel ${pose.feet[3]}: $y", y > flat - .003f); val now = spot(rig, "leftFoot"); assertTrue("no jump", hypot(now[1] - before[1], now[2] - before[2]) < .008f); before = now }
        assertTrue("her heel is up", before[1] > spot(rig, "rightFoot")[1] + .03f)
    }

    @Test fun `her skirt covers her in every stance`() {
        for (seed in 1..4) rest(60, seed) { frame, actor, rig -> if (frame % 15 == 0) assertEquals("$seed at $frame ${actor.feetNow}", 0, bare(rig)) }
    }

    @Test fun `she comes back to both feet when the song ends`() {
        val actor = SaraActor(3); val rig = VrmRig(sara); val home = spot(VrmRig(sara), "leftFoot"); actor.music = true; actor.singing = true; actor.dance = Dance.LIVELY; actor.room = true
        for (frame in 0 until 900) { actor.beat = beats.at(frame * 1000L / 30); actor.part = 1f; rig.apply(actor.advance(DT), DT) }
        actor.music = false; actor.beat = Double.NaN; repeat(30 * 6) { rig.apply(actor.advance(DT), DT) }
        val now = spot(rig, "leftFoot"); assertTrue("${now.toList()} ${home.toList()}", hypot(now[0] - home[0], now[2] - home[2]) < .05f)
    }
}
