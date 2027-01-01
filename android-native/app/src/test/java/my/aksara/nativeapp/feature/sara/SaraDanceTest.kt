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

    /** Plays [songs] one after another, each for [seconds], and returns where [bones] were at every frame. */
    private fun watch(seconds: Int, songs: List<Pair<Dance, SongBeat?>>, bones: List<String>, actor: SaraActor = SaraActor(3), rig: VrmRig = VrmRig(sara)): Map<String, List<FloatArray>> {
        val seen = bones.associateWith { ArrayList<FloatArray>() }
        for ((kind, song) in songs) for (frame in 0 until seconds * 30) {
            actor.music = true; actor.singing = true; actor.dance = kind; actor.beat = song?.at(frame * 1000L / 30) ?: Double.NaN; actor.strength = song?.strength(frame * 1000L / 30) ?: .7f
            rig.apply(actor.advance(DT), DT)
            assertTrue(rig.world.all { it.isFinite() })
            assertTrue("fingers stay within reach", actor.pose.fingerOffset.all { abs(it) < 1.4f })
            seen.forEach { (bone, all) -> all += spot(rig, bone) }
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
            val feet = seen.getValue("leftFoot"); assertTrue("her feet stay", feet.maxOf { it[0] } - feet.minOf { it[0] } < .012f)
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
