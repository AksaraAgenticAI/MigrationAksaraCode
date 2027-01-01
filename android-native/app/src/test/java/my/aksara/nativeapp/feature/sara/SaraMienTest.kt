package my.aksara.nativeapp.feature.sara

import java.io.File
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.sqrt
import org.junit.Assert.*
import org.junit.Test

/** Her face is never empty and never jumps, and her fingers stay out of her dress. */
class SaraMienTest {
    private companion object { val sara by lazy { VrmModel.read(File("src/main/assets/sara/sara.vrm").readBytes()) }; const val DT = 1 / 30f }
    private fun SaraActor.pass(seconds: Int, each: (Int) -> Unit = {}) = repeat(seconds * 30) { advance(DT); each(it) }
    private fun SaraActor.shape(name: String) = pose.fine[name] ?: 0f

    @Test fun `whenever her mouth smiles her eyes smile with it`() {
        for (mood in listOf(Mood.CALM, Mood.HAPPY)) for (dance in listOf(false, true)) { val her = SaraActor(4); her.mood = mood; her.music = dance; var seen = 0
            her.pass(40) { if (her.shape("MTH_Fun") > .3f && it > 60) { seen++; assertTrue("$mood $dance at $it: mouth ${her.shape("MTH_Fun")} eyes ${her.shape("EYE_Joy")}", her.shape("EYE_Joy") > .28f * her.shape("MTH_Fun") - .07f) } }
            assertTrue("she smiles $seen", seen > 200) }
    }
    @Test fun `at rest one look follows another and none comes at a stroke`() {
        for (state in 0..3) { val her = SaraActor(8 + state); when (state) { 1 -> her.listening = true; 2 -> her.thinking = true; 3 -> { her.speaking = true; her.level = .4f; her.mouth[0] = .6f } }
            val low = HashMap<String, Float>(); val high = HashMap<String, Float>(); var before = emptyMap<String, Float>()
            her.pass(30) { f -> val now = her.pose.fine.toMap()
                if (f > 30) for ((name, v) in now) { assertTrue("$state $name jumps at $f", abs(v - (before[name] ?: v)) < .16f); low[name] = minOf(low[name] ?: v, v); high[name] = maxOf(high[name] ?: v, v) }
                before = now }
            for (part in if (state == 2) listOf("BRW_") else listOf("BRW_", "EYE_")) assertTrue("$state $part is always the same", high.filterKeys { it.startsWith(part) }.any { (n, v) -> v - low.getValue(n) > .15f }) }
    }
    @Test fun `she answers what happens`() {
        val mien = SaraMien(kotlin.random.Random(1)); var t = 0.0
        fun go(seconds: Float, listening: Boolean = false, thinking: Boolean = false, free: Boolean = true) { var left = seconds; while (left > 0) { t += DT; left -= DT; mien.step(DT, t, free, false, listening, thinking, false) } }
        go(8f); go(.8f, listening = true); assertTrue(mien[Look.CURIOUS] > .7f)
        go(.8f, thinking = true); assertTrue(mien[Look.PUZZLED] > .7f)
        go(.8f); assertTrue("glad that it knows", mien[Look.BRIGHT] > .7f)
        go(3f, free = false); assertTrue("a stronger feeling has the face to itself", Look.entries.all { mien[it] < .01f })
    }
    @Test fun `a feeling stays while she speaks and the vowels keep the mouth`() {
        val her = SaraActor(2); her.mood = Mood.HAPPY; her.speaking = true; her.level = .8f; her.mouth[4] = 1f; her.pass(6)
        assertTrue("o ${her.pose.face["oh"]}", her.pose.face.getValue("oh") > .7f); assertTrue(her.shape("EYE_Joy") > .2f); assertTrue(her.shape("BRW_Joy") > .4f); assertEquals(0f, her.shape("MTH_Joy"), .02f)
        // b, m and p: the lips have met within a tenth of a second.
        her.mouth.fill(0f); repeat(3) { her.advance(DT) }; assertTrue("lips ${her.pose.face["oh"]}", her.pose.face.getValue("oh") < .06f)
    }

    @Test fun `gladness goes slowly when the glad words are over`() {
        val her = SaraActor(2); her.mood = Mood.HAPPY; her.pass(4); val then = her.shape("BRW_Joy"); her.mood = Mood.CALM; her.pass(1)
        assertTrue("${her.shape("BRW_Joy")} of $then", her.shape("BRW_Joy") > .3f * then)
    }

    @Test fun `she blushes for a look and weeps only over sad words that last`() {
        val her = SaraActor(6); var red = 0f; var pale = 1f
        her.pass(90) { if (it > 150) { red = maxOf(red, her.pose.blush); pale = minOf(pale, her.pose.blush) }; assertTrue("no tears at rest", her.pose.tears < .001f) }
        assertTrue("blush $pale to $red", red > .5f && pale < .15f)
        her.mood = Mood.SAD; her.pass(2); assertTrue("one sad word is not enough", her.pose.tears < .01f); var ran = 0
        her.pass(12) { assertFalse("both eyes at once", her.pose.tear.all { it in .001f..<.03f }); if (her.pose.tear.any { it in .4f..<.45f }) ran++ }
        assertTrue("tears ${her.pose.tears}, $ran", her.pose.tears > .9f && ran > 0)
        her.mood = Mood.HAPPY; her.pass(5); assertTrue("dry again", her.pose.tears < .02f)
    }
    @Test fun `her hands join her looks at rest and stay calm`() {
        val her = SaraActor(6); val rig = VrmRig(sara); val neck = sara.bones.getValue("neck") * 16 + 13; var up = 0; val frames = 30 * 90; var fastest = 0f; val before = Array(2) { FloatArray(3) }
        for (f in 0 until frames) { rig.apply(her.advance(DT), DT)
            for ((i, side) in listOf("left", "right").withIndex()) { val o = sara.bones.getValue("${side}Hand") * 16 + 12; val now = rig.world.copyOfRange(o, o + 3)
                if (now[1] > rig.world[neck] - .12f) up++
                if (f > 30) fastest = maxOf(fastest, sqrt((0..2).sumOf { ((now[it] - before[i][it]) * 30.0).let { d -> d * d } }).toFloat()); before[i] = now } }
        assertTrue("hands at her face $up of $frames", up in frames / 25..frames); assertTrue("$fastest metres a second", fastest < 1.8f)
    }
    @Test fun `the shader finds her eyes`() { val face = VrmRig(sara).face!!; assertTrue(face.toList().toString(), face[1] in .035f..0.05f && abs(face[0]) < .005f) }

    @Test fun `the camera visits her face glides and looks straight at who speaks`() {
        val her = SaraActor(5); her.room = true; her.listening = true; var near = 0f; var round = 0f; var last = floatArrayOf(0f, 0f, 0f, 0f); var visits = 0; var away = true
        her.pass(120) { val now = floatArrayOf(her.wide, her.close, her.orbit, her.pan); assertTrue("a jump at $it", now.indices.all { i -> abs(now[i] - last[i]) < .035f }); last = now
            near = maxOf(near, her.close); round = maxOf(round, abs(her.orbit)); if (her.wide < .2f && away && it > 300) { visits++; away = false }; if (her.wide > .9f) away = true }
        assertTrue("$visits visits", visits in 3..6); assertTrue("close $near", near > .8f); assertTrue("round her $round", round in .05f..0.25f)
        her.near = true; her.pass(8); assertTrue("${her.orbit}", abs(her.orbit) < .03f && her.close < .05f && her.wide < .05f)
        val small = SaraActor(5); small.pass(60) { assertTrue(small.wide == 0f && small.close == 0f && small.orbit == 0f && small.pan == 0f) }
    }

    @Test fun `her face is not the same on both sides and a look swings past its place`() {
        val her = SaraActor(6); val rig = VrmRig(sara); var brow = 0f; var mouth = 0f; var fastest = 0f; var last = 0f
        for (f in 0 until 30 * 60) { rig.apply(her.advance(DT), DT); brow = maxOf(brow, abs(her.pose.browLean)); mouth = maxOf(mouth, abs(her.pose.mouthLean)); val tilt = her.pose.turns[Bone.HEAD.ordinal * 3 + 2]; if (f > 30) fastest = maxOf(fastest, abs(tilt - last)); last = tilt }
        assertTrue("brows $brow mouth $mouth", brow > .5f && mouth > .4f); assertTrue("her head jumps $fastest", fastest < .05f)
        // One weight, two sides: the left brow moves more than the right one and the shape itself stays what it was.
        val shape = sara.expressions.getValue("BRW_Surprised").shapes[0]; val g = sara.geometries.first { it.mesh == shape.mesh && it.moves.size > shape.target }
        val from = FloatArray(g.count * 6) { i -> if (i % 6 < 3) g.position[i / 6 * 3 + i % 6] else g.normal[i / 6 * 3 + i % 6 - 3] }; val weights = FloatArray(g.moves.size).also { it[shape.target] = .4f }
        fun moved(lean: Float): Pair<Float, Float> { val into = from.clone(); val l = rig.lean!!; l.brows = lean; l.mouth = 0f; morph(g, weights, from, into, l); var a = 0f; var b = 0f
            for (v in 0 until g.count) { val d = abs(into[v * 6 + 1] - from[v * 6 + 1]); if (l.side(g.position[v * 3]) > .9f) a = maxOf(a, d) else if (l.side(g.position[v * 3]) < -.9f) b = maxOf(b, d) }; return a to b }
        val (l, r) = moved(.9f); val (a, b) = moved(0f); assertTrue("$l $r", l > 4 * r && l > 0f); assertEquals(a, b, a * .1f)
        assertEquals("iris and highlight", 2, rig.eyeballs.size)
    }

    private class Spot(val g: VrmGeometry, val skin: VrmSkin, val v: Int) { val at = FloatArray(3); val out = FloatArray(3) }
    /** How much of her fingers is inside her body or dress, 0 to 1. Hair and sleeves do not count: hands belong there. */
    private val fingers = ArrayList<Spot>(); private val trunk = ArrayList<Spot>()
    private fun sort() {
        val names = sara.bones.entries.associate { it.value to it.key }; val digit = Regex("(left|right)(Thumb|Index|Middle|Ring|Little).*")
        for (g in sara.geometries) if (g.skin >= 0) { val skin = sara.skins[g.skin]
            for (v in 0 until g.count) { var best = 0; for (k in 1..3) if (g.weights[v * 4 + k] > g.weights[v * 4 + best]) best = k
                val node = skin.joints[g.joints[v * 4 + best].toInt()]; var up = node; while (up >= 0 && up !in names) up = sara.parent[up]; val near = names[up] ?: ""
                if (digit.matches(names[node] ?: "")) fingers += Spot(g, skin, v) else if (listOf("hips", "spine", "chest", "upperChest", "UpperLeg").any(near::endsWith)) trunk += Spot(g, skin, v) } }
    }
    private fun sunk(rig: VrmRig): Float {
        val mats = HashMap<VrmSkin, FloatArray>(); val cell = .03f
        for (s in fingers + trunk) { val m = mats.getOrPut(s.skin) { FloatArray(s.skin.joints.size * 16).also { rig.joints(s.skin, it) } }; s.at.fill(0f); s.out.fill(0f)
            for (k in 0..3) { val w = s.g.weights[s.v * 4 + k]; if (w == 0f) continue; val o = s.g.joints[s.v * 4 + k] * 16
                for (r in 0..2) { s.at[r] += w * (m[o + r] * s.g.position[s.v * 3] + m[o + 4 + r] * s.g.position[s.v * 3 + 1] + m[o + 8 + r] * s.g.position[s.v * 3 + 2] + m[o + 12 + r]); s.out[r] += w * (m[o + r] * s.g.normal[s.v * 3] + m[o + 4 + r] * s.g.normal[s.v * 3 + 1] + m[o + 8 + r] * s.g.normal[s.v * 3 + 2]) } } }
        fun key(a: FloatArray, x: Int, y: Int, z: Int) = Triple(floor(a[0] / cell).toInt() + x, floor(a[1] / cell).toInt() + y, floor(a[2] / cell).toInt() + z)
        val places = trunk.groupBy { key(it.at, 0, 0, 0) }; var n = 0
        for (f in fingers) { var near = 1e9f; var deep = 0f
            for (x in -1..1) for (y in -1..1) for (z in -1..1) places[key(f.at, x, y, z)]?.forEach { t -> val d = FloatArray(3) { f.at[it] - t.at[it] }; val far = d[0] * d[0] + d[1] * d[1] + d[2] * d[2]
                if (far < near) { near = far; deep = (d[0] * t.out[0] + d[1] * t.out[1] + d[2] * t.out[2]) / sqrt(t.out[0] * t.out[0] + t.out[1] * t.out[1] + t.out[2] * t.out[2] + 1e-9f) } }
            if (near < 1e8f && deep < -.003f) n++ }
        return n / fingers.size.toFloat()
    }
    @Test fun `her fingers lie on her dress and not in it`() {
        sort(); val beats = SongBeat(IntArray(400) { it * 540 }, IntArray(20) { it * 4 }, FloatArray(200) { if (it % 40 in 12..34) 1f else .5f }, floatArrayOf(.6f, .6f, .5f, .4f, 0f))
        val all = Dance.entries.associateWith { kind -> val actor = SaraActor(3); val rig = VrmRig(sara); actor.music = true; actor.dance = kind; actor.room = true; var sum = 0f; var n = 0
            for (frame in 0 until 90 * 30) { val ms = frame * 1000L / 30; actor.beat = beats.at(ms); actor.strength = beats.strength(ms); actor.part = beats.lift(ms); rig.apply(actor.advance(DT), DT); if (frame % 15 == 0) { sum += sunk(rig); n++ } }
            sum / n }
        println("fingers in her dress: $all"); assertTrue("$all", all.values.all { it < LIMIT })
    }
    @Test fun `at rest her hands do not go through her`() {
        sort(); var sum = 0f; var n = 0
        for (seed in 1..3) { val actor = SaraActor(seed); val rig = VrmRig(sara); actor.room = true; actor.listening = true; for (frame in 0 until 60 * 30) { rig.apply(actor.advance(DT), DT); if (frame % 15 == 0) { sum += sunk(rig); n++ } } }
        println("fingers in her dress at rest: ${sum / n}"); assertTrue("${sum / n}", sum / n < LIMIT)
    }
    private val LIMIT = .02f
}
