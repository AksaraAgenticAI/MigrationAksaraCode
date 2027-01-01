package my.aksara.nativeapp.feature.sara

import java.io.File
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sqrt
import org.junit.Assert.*
import org.junit.Test

/** Sara dances to what Mochy measured of a song, and comes to rest when it stops. */
class SaraDanceTest {
    private companion object { val sara by lazy { VrmModel.read(File("src/main/assets/sara/sara.vrm").readBytes()) }; const val DT = 1 / 30f }

    private fun song(bpm: Float, energy: Float = .6f, dance: Float = .6f, bass: Float = .4f, minor: Boolean = false, seconds: Int = 120, bars: IntArray = IntArray(20) { it * 4 }, loud: FloatArray = FloatArray(seconds) { .8f }) =
        SongBeat(IntArray((seconds * bpm / 60).toInt()) { (it * 60_000 / bpm).toInt() }, bars, loud, floatArrayOf(energy, dance, .5f, bass, if (minor) 1f else 0f))

    @Test fun `a song is danced to as it feels and its words only tip the scale`() {
        val slow = song(68f, .25f, .25f, .3f, minor = true)
        assertEquals(Dance.SOFT, slow.kind()); assertTrue(slow.sad)
        assertEquals(Dance.GROOVE, song(100f, .55f, .5f).kind())
        assertEquals(Dance.LIVELY, song(128f, .85f, .8f).kind())
        assertEquals(Dance.HEAVY, song(84f, .8f, .7f, .8f, minor = true).kind())
        assertEquals("cheerful words do not make a ballad a party", Dance.SOFT, slow.kind(Mood.HAPPY))
        assertEquals("sad words do not stop a party", Dance.LIVELY, song(128f, .9f, .9f).kind(Mood.SAD))
    }

    @Test fun `beats are counted from a bar and a fast song is danced at half its time`() {
        val song = song(100f, bars = intArrayOf(2, 6, 10))
        assertEquals(0.0, song.at(1_200), 1e-6); assertEquals(1.0, song.at(1_800), 1e-6); assertEquals(1.5, song.at(2_100), 1e-6)
        assertEquals("past the part that was read it goes on", song.at(120_000) + 100, song.at(180_000), .1)
        assertTrue("before the first beat", song.at(0) < 0)
        val fast = song(174f); assertEquals(174 / 2 / 60.0, (fast.at(50_000) - fast.at(20_000)) / 30, .01)
        val none = SongBeat(IntArray(0), IntArray(0), FloatArray(0), FloatArray(0))
        assertFalse(none.timed); assertTrue(none.at(1_000).isNaN()); assertEquals(1f, none.strength(5_000), 0f); none.kind()
        assertTrue("noise is no beat", SongBeat(IntArray(40) { it }, IntArray(0), FloatArray(0), FloatArray(5)).at(10).isNaN())
    }

    @Test fun `a chorus is danced larger than a verse`() {
        val song = song(100f, loud = FloatArray(120) { if (it in 40..80) 1f else .4f })
        assertTrue(song.strength(60_000) > song.strength(10_000) + .3f)
        for (ms in 0L..400_000L step 777) assertTrue(song.strength(ms) in .45f..1.25f)
    }

    private fun spot(rig: VrmRig, bone: String) = sara.bones.getValue(bone).let { rig.world.copyOfRange(it * 16 + 12, it * 16 + 15) }
    private fun far(a: FloatArray, b: FloatArray) = sqrt(a.indices.sumOf { (a[it] - b[it]).toDouble().let { d -> d * d } }).toFloat()

    /** How far she was turned at every frame of the last [watch]. */
    private val spins = ArrayList<Float>()

    /** Plays [songs] one after another, each for [seconds], and returns where [bones] were at every frame. */
    private fun watch(seconds: Int, songs: List<Pair<Dance, SongBeat?>>, bones: List<String>, actor: SaraActor = SaraActor(3), rig: VrmRig = VrmRig(sara), each: (SaraActor) -> Unit = {}): Map<String, List<FloatArray>> {
        val seen = bones.associateWith { ArrayList<FloatArray>() }; spins.clear()
        for ((kind, song) in songs) for (frame in 0 until seconds * 30) {
            actor.music = true; actor.singing = true; actor.dance = kind; actor.beat = song?.at(frame * 1000L / 30) ?: Double.NaN; actor.strength = song?.strength(frame * 1000L / 30) ?: .7f; actor.part = song?.lift(frame * 1000L / 30) ?: Float.NaN
            rig.apply(actor.advance(DT), DT)
            assertTrue(rig.world.all { it.isFinite() })
            assertTrue("fingers stay within reach", actor.pose.fingerOffset.all { abs(it) < 1.4f })
            seen.forEach { (bone, all) -> all += spot(rig, bone) }; spins += actor.pose.spin; each(actor)
        }
        return seen
    }

    @Test fun `she moves on the beat`() {
        // The beat of her head: how much of its rise and fall has the period of the song, against a period that is not there.
        val song = song(96f); val head = watch(60, listOf(Dance.HEAVY to song), listOf("head")).getValue("head").map { it[1].toDouble() }.drop(600)
        fun share(perSecond: Double): Double { val mean = head.average(); var c = 0.0; var s = 0.0
            head.forEachIndexed { i, y -> val a = i / 30.0 * perSecond * 2 * PI; c += (y - mean) * cos(a); s += (y - mean) * kotlin.math.sin(a) }; return sqrt(c * c + s * s) }
        assertTrue("${share(1.6)} against ${share(1.37)}", share(1.6) > 4 * share(1.37))
    }

    @Test fun `every kind of dance keeps arms hands and shoulders busy and no hand ever jumps`() {
        for (kind in Dance.entries) {
            val seen = watch(60, listOf(kind to song(if (kind == Dance.SOFT) 70f else 118f)), listOf("leftHand", "rightHand", "leftShoulder", "leftMiddleDistal", "leftFoot", "head"))
            for (hand in listOf("leftHand", "rightHand")) {
                val all = seen.getValue(hand).drop(90); val quickest = all.zipWithNext { a, b -> far(a, b) * 30 }.max()
                val high = all.maxOf { it[1] } - all.minOf { it[1] }
                assertTrue("$kind $hand reaches $high", high > .15f); assertTrue("$kind $hand $quickest metres a second", quickest < 2.6f)
                // A jump would show as a speed that changes within one frame.
                val jerk = all.zipWithNext { a, b -> FloatArray(3) { (b[it] - a[it]) * 30 } }.zipWithNext { a, b -> far(a, b) }.max()
                assertTrue("$kind $hand changes its speed by $jerk in a frame", jerk < .9f)
            }
            // Her feet stay; in a turn they go round on the spot and come back to the same place.
            val feet = seen.getValue("leftFoot"); val still = feet.indices.filter { spins[it] == 0f }.map { feet[it] }
            assertTrue("her feet stay", still.maxOf { it[0] } - still.minOf { it[0] } < .012f)
            fun out(a: FloatArray) = sqrt(a[0] * a[0] + a[2] * a[2])
            assertTrue("a turn is on the spot", feet.maxOf { out(it) } < still.maxOf { out(it) } + .07f)
        }
    }

    @Test fun `another song or a jump within it is joined without a jolt`() {
        val a = song(70f); val b = song(150f)
        val hand = watch(12, listOf(Dance.SOFT to a, Dance.LIVELY to b, Dance.HEAVY to null, Dance.GROOVE to a), listOf("rightHand", "head"))
        for ((bone, all) in hand) for (change in listOf(360, 720, 1080)) {
            val step = (change - 3..change + 3).maxOf { far(all[it], all[it - 1]) }
            assertTrue("$bone moved $step at a change", step < .05f)
        }
    }

    @Test fun `a pause lets her come to rest and the song finds her again`() {
        val song = song(118f); val actor = SaraActor(3); val rig = VrmRig(sara)
        watch(12, listOf(Dance.LIVELY to song), listOf("leftHand"), actor, rig)
        actor.music = false; actor.beat = Double.NaN
        repeat(30 * 7 / 2) { rig.apply(actor.advance(DT), DT) }
        val chest = spot(rig, "chest")[1]
        for (hand in listOf("leftHand", "rightHand")) assertTrue("$hand hangs at ${spot(rig, hand)[1]}, chest $chest", spot(rig, hand)[1] < chest - .1f)
        val again = watch(12, listOf(Dance.LIVELY to song), listOf("leftHand"), actor, rig).getValue("leftHand")
        assertTrue(again.zipWithNext { a, b -> far(a, b) }.max() < .09f); assertTrue(again.maxOf { it[1] } > chest - .1f)
    }

    private val parts = FloatArray(120) { if (it % 40 in 18..36) 1f else .5f }

    @Test fun `verses and choruses are told apart and an even song has none`() {
        val song = song(100f, loud = parts)
        assertTrue(song.lift(28_000) > .9f); assertTrue(song.lift(8_000) < .2f)
        for (ms in 0L..119_000L step 333) { assertTrue(song.lift(ms) in 0f..1f); assertTrue("no step", abs(song.lift(ms + 33) - song.lift(ms)) < .05f) }
        assertTrue("Mochy reads only the beginning: later she comes and goes by herself", song.lift(121_000).isNaN())
        assertTrue(song(100f).lift(20_000).isNaN()); assertTrue(song(100f, seconds = 30).lift(5_000).isNaN())
    }

    @Test fun `her hands stay in the picture whatever she dances`() {
        for (kind in Dance.entries) for (seed in 4..5) {
            val rig = VrmRig(sara); val half = .83f * rig.scale / 2
            val seen = watch(60, listOf(kind to song(104f, loud = parts)), listOf("leftMiddleDistal", "rightMiddleDistal"), SaraActor(seed), rig)
            for ((bone, all) in seen) { val wide = all.drop(60).maxOf { abs(it[0]) }; assertTrue("$kind $seed $bone reaches $wide of $half", wide < half * 1.1f) }
        }
    }

    @Test fun `she turns round now and then and faces the person again without a jolt`() {
        watch(120, listOf(Dance.LIVELY to song(118f, loud = parts)), emptyList()); val seen = spins.toList()
        assertTrue("her back was seen", seen.any { abs(it) in 2.2f..4f })
        // A whole round ends where it began: nought and a full turn are the same place.
        fun apart(a: Float, b: Float) = abs(a - b).let { minOf(it, abs(it - 2 * PI.toFloat())) }
        assertTrue("never quicker than a person", seen.zipWithNext { a, b -> apart(a, b) * 30 }.max() < 7.5f)
        assertTrue("mostly she faces the person", seen.count { abs(it) < .01f } > seen.size * .6)
        // A finger on her keeps her there.
        val actor = SaraActor(3); actor.fingerX = .2f; actor.fingerY = .1f
        watch(120, listOf(Dance.LIVELY to song(118f, loud = parts)), emptyList(), actor); assertTrue(spins.all { it == 0f })
    }

    @Test fun `her face follows the song`() {
        fun face(kind: Dance, mood: Mood = Mood.CALM, from: Int, until: Int, shape: String): Double { var n = 0; var sum = 0.0; var frame = 0
            val actor = SaraActor(3); actor.mood = mood
            watch(40, listOf(kind to song(110f, loud = parts)), emptyList(), actor) { if (frame++ / 30 in from..until) { n++; sum += (it.pose.fine[shape] ?: 0f).toDouble() } }; return sum / n }
        val verse = face(Dance.LIVELY, from = 6, until = 12, shape = "BRW_Joy"); val chorus = face(Dance.LIVELY, from = 24, until = 32, shape = "BRW_Joy")
        assertTrue("a chorus is gladder: $verse $chorus", chorus > verse + .12)
        val quiet = face(Dance.SOFT, Mood.SAD, 6, 12, "BRW_Sorrow"); assertTrue("a sad song is sad: $quiet", quiet > .4)
        assertTrue(face(Dance.LIVELY, from = 6, until = 12, shape = "BRW_Sorrow") < .15)
        assertTrue("a heavy one is cool", face(Dance.HEAVY, from = 6, until = 12, shape = "BRW_Angry") > .15)
        // With nothing to sing her lips are closed but for a laugh; before they stood open all the time.
        assertTrue(face(Dance.LIVELY, from = 6, until = 12, shape = "MTH_Joy") < .3)
    }

    @Test fun `she winks with one eye and sings with an open mouth`() {
        var winks = 0; val actor = SaraActor(3)
        watch(120, listOf(Dance.LIVELY to song(118f, loud = parts)), emptyList(), actor) { val f = it.pose.face; val l = f["blinkLeft"] ?: 0f; val r = f["blinkRight"] ?: 0f; assertTrue(l == 0f || r == 0f); if (maxOf(l, r) > .9f) winks++ }
        assertTrue("$winks", winks in 15..400)
        fun open(singing: Boolean): Float { val her = SaraActor(3); her.singing = singing; her.speaking = true; her.level = .4f; her.mouth[2] = .6f; repeat(30) { her.advance(DT) }; return SaraActor.VOWELS.sumOf { (her.pose.face[it] ?: 0f).toDouble() }.toFloat() }
        assertTrue("${open(true)} and ${open(false)}", open(true) > open(false) + .2f)
    }

    @Test fun `no two rounds of a song are the same`() {
        // The same sixteen beats, four times over: a loop would bring her hand back to the same places.
        val hand = watch(64, listOf(Dance.GROOVE to song(120f)), listOf("rightHand")).getValue("rightHand"); val round = 30 * 16
        for (n in 1..2) assertTrue("round $n", (0 until round).map { far(hand[round * n + it], hand[round * (n + 1) + it]) }.average() > .05)
    }

    @Test fun `fingers stay where they were left when the music has gone`() {
        val actor = SaraActor(3); val calm = SaraActor(3); val rig = VrmRig(sara)
        watch(20, listOf(Dance.GROOVE to song(100f)), emptyList(), actor, rig); actor.music = false; actor.singing = false
        repeat(30 * 10) { actor.advance(DT) }; repeat(30 * 30) { calm.advance(DT) }
        actor.pose.fingerOffset.indices.forEach { assertEquals(calm.pose.fingerOffset[it], actor.pose.fingerOffset[it], .25f) }
    }
}
