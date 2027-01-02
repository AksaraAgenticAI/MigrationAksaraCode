package my.aksara.nativeapp.feature.sara

import java.io.File
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.round
import kotlin.math.sin
import kotlin.math.sqrt
import org.junit.Assert.*
import org.junit.Test

/** What Sara has learned as a whole phrase, and how she dances after a finger. */
class SaraPhrasesTest {
    private companion object { val sara by lazy { VrmModel.read(File("src/main/assets/sara/sara.vrm").readBytes()) }; const val DT = 1 / 30f }
    private val sight by lazy { SaraSight(sara) }
    private fun field(of: Any, name: String): Any? = of.javaClass.getDeclaredField(name).also { it.isAccessible = true }.get(of)
    private fun dance(actor: SaraActor) = field(actor, "dancing") as SaraDance
    private fun spot(rig: VrmRig, bone: String) = sara.bones.getValue(bone).let { rig.world.copyOfRange(it * 16 + 12, it * 16 + 15) }
    private fun far(a: FloatArray, b: FloatArray) = sqrt(a.indices.sumOf { (a[it] - b[it]).toDouble().let { d -> d * d } }).toFloat()

    /** Begins [phrase] once she dances and the whole of her is seen; [each] gets the beat within it. */
    private fun play(phrase: Phrase, side: Float, bpm: Float, each: (Double, SaraActor, VrmRig) -> Unit) {
        val actor = SaraActor(5); val rig = VrmRig(sara); val dance = dance(actor); actor.room = true; var begun = false
        for (frame in 0 until 30 * 60) {
            actor.music = true; actor.singing = true; actor.dance = phrase.kinds.first(); actor.beat = frame / 30.0 * bpm / 60; actor.strength = 1f; actor.part = if (phrase.part < 0) .1f else 1f
            if (frame == 90) dance.ask(phrase.name, side)
            rig.apply(actor.advance(DT), DT); if (frame <= 90) continue
            val now = dance.phrase === phrase && field(dance, "move") == SaraDance.PHRASE
            if (now) begun = true else if (begun) return
            if (begun) each(((field(dance, "step") as Double) - (field(dance, "phraseAt") as Double)) / (field(dance, "slower") as Int), actor, rig)
        }
        assertTrue("${phrase.name} was danced", begun)
    }

    @Test fun `every phrase arrives on its beats stands on its feet and keeps her covered`() {
        for (phrase in SaraPhrases.all) for (side in listOf(1f, -1f)) for (bpm in if (Dance.SOFT in phrase.kinds) listOf(70f, 104f) else listOf(100f, 138f)) {
            val what = "${phrase.name} $side $bpm"; val old = HashMap<String, FloatArray>(); val speed = HashMap<String, FloatArray>(); var feet: FloatArray? = null; var place: FloatArray? = null; var n = 0; var through = 0f; var looked = 0; val reached = HashSet<Int>()
            play(phrase, side, bpm) { beat, actor, rig -> n++
                for (bone in listOf("leftHand", "rightHand", "leftMiddleDistal", "rightMiddleDistal")) { val at = spot(rig, bone); old[bone]?.let { o -> val v = FloatArray(3) { k -> (at[k] - o[k]) * 30 }
                    if (bone.endsWith("Hand")) { val quick = sqrt(v[0] * v[0] + v[1] * v[1] + v[2] * v[2]); assertTrue("$what $bone at $beat: $quick metres a second", quick < 2.6f); speed[bone]?.let { assertTrue("$what $bone at $beat jumps ${far(it, v)}", far(it, v) < .9f) }; speed[bone] = v } }; old[bone] = at }
                // On the beat of a count her arms are where it wants them.
                val dance = dance(actor); val whole = phrase.round; for ((i, at) in phrase.at.withIndex()) if (beat > -.03 && abs((beat + .03) % whole - .03 - at) < .5 * bpm / 60 / 30 && beat < phrase.beats - .7) { reached += i; val now = field(dance, "armNow") as FloatArray; val want = field(dance, "armTo") as FloatArray; val off = (0 until 20).maxOf { abs(now[it] - want[it]) }; assertTrue("$what count $i is $off late", off < .04f) }
                val s = rig.soles.clone(); val p = actor.pose.feet.clone()
                for (i in 0..1) if (p[i * 5 + 1] < 1e-4f && abs(p[i * 5 + 3]) < .002f) place?.let { q -> if (listOf(0, 1, 2, 3, 4).all { k -> abs(p[i * 5 + k] - q[i * 5 + k]) < 1e-4f }) assertTrue("$what at $beat slid", hypot(s[i * 3] - feet!![i * 3], s[i * 3 + 1] - feet!![i * 3 + 1]) < .004f) }
                assertTrue("$what both feet off", minOf(p[1], p[6]) < .012f); feet = s; place = p
                if (n % 9 == 0) { for (round in listOf(-.6f, 0f, .6f)) assertEquals("$what at $beat from $round", 0, sight.bare(rig, round)); if (bpm == 100f || bpm == 70f) { through += sight.sunk(rig); looked++ } }
            }
            assertTrue("$what reached $reached", reached.size >= phrase.counts.size - 1); assertTrue("$what fingers in her dress ${through / maxOf(looked, 1)}", through / maxOf(looked, 1) < .05f)
        }
    }

    @Test fun `phrases come in every kind of song and none comes back soon`() {
        for (kind in Dance.entries) {
            val actor = SaraActor(8); val dance = dance(actor); actor.room = true; val told = ArrayList<String>(); var last: Any? = null; var inside = 0; val n = 300 * 30
            for (frame in 0 until n) { actor.music = true; actor.singing = true; actor.dance = kind; actor.beat = frame / 30.0 * 1.7; actor.strength = 1f; actor.part = if (frame / 900 % 2 == 0) .1f else 1f; actor.advance(DT)
                val at = field(dance, "phraseAt"); if (field(dance, "move") == SaraDance.PHRASE) { inside++; if (at != last) { last = at; told += dance.phrase!!.name } } }
            assertTrue("$kind $told", told.size >= 8); assertTrue("$kind ${inside / n.toFloat()}", inside / n.toFloat() in .12f..0.5f)
            assertTrue("$kind sides with $told", told.all { kind in SaraPhrases.named.getValue(it).kinds }); val apart = if (kind == Dance.SOFT) 1 else 3
            for (i in told.indices) for (j in i + 1..minOf(i + apart, told.lastIndex)) assertNotEquals("$kind $told", told[i], told[j])
        }
    }

    @Test fun `steps land on a beat`() {
        val actor = SaraActor(4); val feet = dance(actor).feet; var last = -1.0; var all = 0; var between = 0; actor.room = true
        for (frame in 0 until 60 * 30) { actor.music = frame > 60; actor.singing = frame > 60; actor.dance = Dance.LIVELY; actor.beat = if (frame > 60) frame / 30.0 * 1.7 else Double.NaN; actor.advance(DT)
            val end = field(feet, "end") as Double; if (frame > 200 && end != last) { all++; if (abs(end - round(end)) > .01) between++ }; last = end }
        assertTrue("$between of $all", all > 60 && between < all * .15)
    }

    /** A song of 100 beats, and a finger that goes where [way] says from the eighth second to the [end]th. */
    private fun lead(end: Double, music: Boolean = true, way: (Double) -> Pair<Float, Float>, each: (Double, SaraActor, VrmRig) -> Unit) {
        val actor = SaraActor(5); val rig = VrmRig(sara); actor.room = true
        for (frame in 0 until (end + 6).toInt() * 30) { val t = frame / 30.0; actor.music = music; actor.singing = music; actor.dance = Dance.LIVELY; actor.part = 1f; actor.strength = 1f; actor.beat = if (music) t * 100 / 60 else Double.NaN
            if (t in 8.0..end) way(t - 8).let { actor.fingerX = it.first; actor.fingerY = it.second } else { actor.fingerX = Float.NaN; actor.fingerY = Float.NaN }
            rig.apply(actor.advance(DT), DT); each(t, actor, rig) }
    }

    @Test fun `she dances after a finger and is back in the song when it leaves`() {
        var right = 0f; var left = 0f; var after = 1f; var hand: FloatArray? = null; var bare = 0; val hips = VrmRig(sara).let { spot(it, "hips")[0] }; var leftHand = 0f; var rightHand = 0f
        lead(20.0, way = { t -> (.8f * sin(t * 1.1).toFloat()) to 0f }) { t, actor, rig ->
            val led = dance(actor).led; val at = spot(rig, "leftHand")
            // Seen from in front her left is where the finger has its right, and below nought in her own space.
            val x = hips - spot(rig, "hips")[0]; hand?.let { if (t > 3) assertTrue("her hand jumps at $t: ${far(it, at) * 30}", far(it, at) * 30 < 2.9f) }; hand = at
            if (t in 11.0..20.0) { assertTrue("$t led $led", led > .9f); val f = actor.fingerX; if (f > .7f) { left = maxOf(left, x); leftHand = maxOf(leftHand, -at[0]) }; if (f < -.7f) { right = minOf(right, x); rightHand = minOf(rightHand, -spot(rig, "rightHand")[0]) } }
            if (t > 22.6) after = led; if ((t * 30).toInt() % 15 == 0) bare += sight.bare(rig)
        }
        assertTrue("with the finger to her left $left and to her right $right", left > .06f && right < -.06f); assertTrue("$leftHand $rightHand", leftHand > .35f && rightHand < -.35f); assertTrue("she lets go: $after", after < .05f); assertEquals(0, bare)
    }

    @Test fun `up is a hop down bends her knees and a circle turns her`() {
        var hop = 0f; var low = 1f; var usual = 1f
        // Up and down with a quick stroke each three seconds.
        lead(20.0, way = { t -> val u = t % 3; 0f to (if (u < .3) (-.7 + u / .3 * 1.5).toFloat() else if (u < 1.5) .8f else if (u < 1.8) (.8 - (u - 1.5) / .3 * 1.5).toFloat() else -.7f) }) { t, actor, rig -> if (t in 10.0..20.0) { hop = maxOf(hop, minOf(actor.pose.feet[1], actor.pose.feet[6])); low = minOf(low, spot(rig, "hips")[1]) } else if (t in 5.0..8.0) usual = minOf(usual, spot(rig, "hips")[1]) }
        assertTrue("she hops $hop", hop > .03f); assertTrue("her knees bend $low $usual", low < usual - .01f)
        var turned = 0f; var least = 0f; lead(16.0, way = { t -> (.5f * cos(t * 2 * PI / 1.6)).toFloat() to (.5f * sin(t * 2 * PI / 1.6)).toFloat() }) { t, actor, _ -> if (t > 8) { turned = maxOf(turned, actor.pose.spin); least = minOf(least, actor.pose.spin) } }
        assertTrue("$turned $least", turned > 5.5f && least > -.9f)
    }

    @Test fun `a finger that rests changes nothing and neither does one without a song`() {
        lead(20.0, way = { .4f to .2f }) { t, actor, _ -> assertEquals("$t", 0f, dance(actor).led, 0f) }
        lead(20.0, music = false, way = { t -> sin(t * 2).toFloat() to cos(t * 2).toFloat() }) { t, actor, _ -> assertEquals("$t", 0f, dance(actor).led, 0f) }
    }

    @Test fun `nothing she could do before has gone`() {
        val moves = IntArray(45); val steps = HashMap<String, Int>(); val looks = HashMap<String, Int>(); val holds = HashMap<String, Int>(); val arms = HashMap<String, Int>(); val hands = HashMap<String, Int>(); var inside = 0; var frames = 0
        fun HashMap<String, Int>.hit(what: Any?) { val k = "$what"; this[k] = (this[k] ?: 0) + 1 }
        for (seed in 1..6) for (kind in Dance.entries) { val actor = SaraActor(seed); val dance = dance(actor); actor.room = true; var was = -1; var beat = -1.0
            for (frame in 0 until 240 * 30) { actor.music = true; actor.singing = true; actor.dance = kind; actor.part = if (frame / 900 % 2 == 0) .1f else 1f; actor.strength = 1f; actor.beat = frame / 30.0 * 1.7; actor.advance(DT)
                val move = field(dance, "move") as Int; if (move != was) { was = move; if (move < 45) moves[move]++ }; frames++; if (move == SaraDance.PHRASE) inside++
                val end = field(dance.feet, "end") as Double; if (end != beat) { beat = end; if (move < 45) steps.hit(field(dance, "steps")) } } }
        for (seed in 1..12) { val actor = SaraActor(seed); val mien = actor.mien; actor.room = seed % 2 == 0; val was = arrayOfNulls<Any>(4)
            for (frame in 0 until 480 * 30) { val p = frame / 30.0 % 48; actor.mood = if (seed % 3 == 0) Mood.HAPPY else Mood.CALM; actor.speaking = p in 20.0..28.0; actor.level = if (actor.speaking) .5f else 0f; actor.thinking = p in 16.0..20.0; actor.listening = p in 10.0..16.0
                val touch = p in 34.0..36.0; actor.fingerX = if (touch) .1f else Float.NaN; actor.fingerY = if (touch) .1f else Float.NaN; actor.advance(DT)
                for ((i, now) in listOf(field(mien, "look"), field(mien, "hands"), field(actor, "arms"), field(actor, "gesture")).withIndex()) if (now != was[i]) { was[i] = now; listOf(looks, holds, arms, hands)[i].hit(now) } } }
        for ((i, n) in moves.withIndex()) assertTrue("move $i came $n times", n >= 2)
        for (step in "SWAY POP TOUCH VINE BOUNCE TIPTOE MARCH KICK HEEL CROSS LUNGE FLICK STOMP HOP GIVE TWIST SHY STRIDE SWING TURN".split(" ")) assertTrue("$step $steps", (steps[step] ?: 0) >= 30)
        for (look in "SMILE BRIGHT CURIOUS TENDER SHY PUZZLED LAUGH TEASE WINK POUT WOW NERVOUS YAWN GRIT".split(" ")) assertTrue("$look $looks", (looks[look] ?: 0) >= 5)
        for (hold in "CHEEK CHEEKS CHIN COVER FISTS FOLDED HEART HIPS MOUTH YAWN".split(" ")) assertTrue("$hold $holds", (holds[hold] ?: 0) >= 3)
        for (arm in "LOOSE HIP HIPS LAP BEHIND ACROSS".split(" ")) assertTrue("$arm $arms", (arms[arm] ?: 0) >= 5)
        for (hand in 1..6) assertTrue("$hand $hands", (hands["$hand"] ?: 0) >= 5)
        assertTrue("phrases take ${inside / frames.toFloat()} of a dance", inside / frames.toFloat() < .45f)
    }
}
