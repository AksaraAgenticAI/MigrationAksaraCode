package my.aksara.nativeapp.feature.sara

import kotlin.math.*
import kotlin.random.Random

/** How a song asks to be danced to. */
internal enum class Dance { SOFT, GROOVE, LIVELY, HEAVY }

/**
 * What Mochy has measured of a song: when its beats are, which of them start a bar, how loud every second is and how the
 * whole feels. Without trustworthy beats [beats] is empty, and Sara keeps a slow time of her own.
 */
internal class SongBeat(private val beats: IntArray, bars: IntArray, private val loud: FloatArray, feel: FloatArray) {
    private val energy = feel.getOrElse(0) { .5f }; private val dance = feel.getOrElse(1) { .4f }; private val bright = feel.getOrElse(2) { .4f }
    private val bass = feel.getOrElse(3) { .4f }; private val minor = feel.getOrElse(4) { 0f } > .5f
    /** The time between beats where the measured ones end: the middle one, so that a missed beat does not count. */
    private val gap = if (beats.size < 2) 0f else IntArray(beats.size - 1) { beats[it + 1] - beats[it] }.also { it.sort() }.let { it[it.size / 2].toFloat() }
    val timed = beats.size >= 16 && gap in 200f..2_000f
    /** Nobody moves arms to every beat of a fast song: she takes each second one then. */
    private val each = if (timed && gap < 430f) 2f else 1f
    private val first = (bars.firstOrNull() ?: 0).coerceIn(0, 64)
    private val bpm = if (gap > 0) 60_000f / gap else 0f
    private val usual = loud.filter { it > .2f }.let { if (it.isEmpty()) .6f else it.average().toFloat() }

    /** [words]: the mood of the lyrics when there are any. They only tip a song that stands between two kinds. */
    fun kind(words: Mood = Mood.CALM): Dance {
        val pace = if (timed) ((bpm - 72f) / 62f).coerceIn(0f, 1f) else .35f
        val life = .48f * energy + .22f * dance + .18f * pace + .12f * bright + (if (minor) -.03f else .03f) +
            when (words) { Mood.HAPPY -> .06f; Mood.SAD -> -.06f; else -> 0f }
        return when {
            life < .40f -> Dance.SOFT
            bass > .55f && life > .48f && (bpm < 112f || minor) -> Dance.HEAVY
            life > .60f -> Dance.LIVELY
            else -> Dance.GROOVE
        }
    }
    val sad get() = minor && kind() == Dance.SOFT

    /** Where the song is at [ms], counted in the beats she moves to and from the start of a bar; NaN without a beat. */
    fun at(ms: Long): Double {
        if (!timed) return Double.NaN
        val i = beats.binarySearch(ms.toInt()).let { if (it >= 0) it else -it - 2 }
        val beat = when {
            i < 0 -> (ms - beats[0]) / gap.toDouble()
            i >= beats.lastIndex -> beats.lastIndex + (ms - beats.last()) / gap.toDouble()
            else -> i + (ms - beats[i]) / (beats[i + 1] - beats[i]).coerceAtLeast(1).toDouble()
        }
        return (beat - first) / each
    }
    /** How strong the song is around [ms] against the rest of it: small in a quiet verse, large in a chorus. */
    fun strength(ms: Long): Float {
        if (loud.isEmpty()) return 1f
        val s = (ms / 1_000).toInt(); if (s > loud.lastIndex) return 1f
        var sum = 0f; var n = 0; for (k in s - 1..s + 2) { sum += loud[k.coerceIn(0, loud.lastIndex)]; n++ }
        return (1f + (sum / n - usual) * 1.5f).coerceIn(.45f, 1.25f)
    }
}

/**
 * Sara's dancing. It has its own clock that follows the beat of the song without ever jumping, and moves that last two or
 * four bars and melt into one another. A move is a place for the arms and hands plus what the beat does to them; the back,
 * shoulders and head share the beat in a wave from the hips up. What comes next, which side leads and how large it is are
 * chosen anew every time, so that no two minutes are the same.
 */
internal class SaraDance(seed: Int) {
    private val random = Random(seed xor 7_741)
    /** Beats she has danced; its rate bends towards the song's. */
    private var step = 0.0; private var rate = 1 / 1.3
    private var told = Double.NaN
    /** Two steps to a weight, so that a move neither starts nor ends at once. */
    private val coming = FloatArray(MOVES); private val weight = FloatArray(MOVES); private var move = 0; private var before = -1; private var until = 0.0
    private var kind: Dance? = null
    private val lead = FloatArray(MOVES) { 1f }; private var side = 1f
    /** How large this move is meant to be, and how large and strong it is now. */
    private var large = 1f; private var extent = 1f; private var power = 1f
    private val bend = FloatArray(30); private val thumb = FloatArray(2)
    private val style = FloatArray(Dance.entries.size)
    /** Her eyes want to be closed, 0 to 1. */
    var dreamy = 0f; private set

    private fun ease(now: Float, to: Float, r: Float, dt: Float) = now + (to - now) * (1 - exp(-r * dt))

    /** [song] is the beat of the song now, or NaN. [much] is how far she is in the music at all. */
    fun advance(dt: Float, much: Float, wanted: Dance, song: Double, strength: Float) {
        // The clock: as fast as the song, and pulled to it a little at a time. A new song or a jump only bends its pace.
        if (song.isNaN()) rate += (1 / 1.3 - rate) * (1 - exp(-1.2 * dt)) else if (!told.isNaN() && dt > 0) {
            val now = (song - told) / dt
            if (now in .3..4.0) rate += (now - rate) * (1 - exp(-2.5 * dt))
        }
        told = song
        var pull = 0.0
        if (!song.isNaN()) { var off = (song - step) % 4.0; if (off > 2) off -= 4.0; if (off < -2) off += 4.0; pull = (off * 1.6).coerceIn(-.45 * rate, .6 * rate) }
        step += dt * (rate + pull)
        if (much < .02f && weight.all { it < .01f }) { kind = null }
        if (wanted != kind || step >= until) choose(wanted)
        extent = ease(extent, large, .8f, dt); power = ease(power, strength, 1.1f, dt)
        for (i in weight.indices) { coming[i] = ease(coming[i], if (i == move) 1f else 0f, 3.8f, dt); weight[i] = ease(weight[i], coming[i], 3.8f, dt) }
        for (d in Dance.entries) style[d.ordinal] = ease(style[d.ordinal], if (d == wanted) 1f else 0f, 1.1f, dt)
        dreamy = style[0] * much * (.35f + .65f * smooth(.5f + .9f * sin(step * PI / 16).toFloat()))
    }

    private fun choose(wanted: Dance) {
        val all = when (wanted) { Dance.SOFT -> SOFT; Dance.GROOVE -> GROOVE; Dance.LIVELY -> LIVELY; Dance.HEAVY -> HEAVY }
        val was = move
        val next = all.filter { it != move && it != before }.ifEmpty { all.toList() }
        move = next[random.nextInt(next.size)]; before = was; kind = wanted
        if (random.nextFloat() < .6f) side = -side
        // The leading hand of a move that still fades out stays what it was.
        if (weight[move] < .02f) lead[move] = side
        large = .82f + random.nextFloat() * .36f
        // Changes fall on the start of a bar.
        until = (floor(step / 4) + (if (random.nextFloat() < .35f) 4 else 2)) * 4
        if (until - step < 5) until += 4
    }

    /** 1 on every beat and 0 between two. */
    private fun hit(late: Double) = (.5 + .5 * cos((step - late) * 2 * PI)).toFloat()
    /** From one side to the other, there on one beat and back on the next; over two beats each in a slow song. */
    private fun swing(late: Double, per: Double = 1.0) = cos((step - late) * PI / per).toFloat()
    private fun smooth(x: Float) = x.coerceIn(0f, 1f).let { it * it * (3 - 2 * it) }

    /** What the beat does to the trunk, straight on the pose: it must arrive on time. */
    fun body(pose: VrmPose, much: Float) {
        val m = much * power * extent
        val soft = style[0]; val groove = style[1]; val lively = style[2]; val heavy = style[3]
        val slow = soft * m; val quick = (groove * .8f + lively) * m; val low = heavy * m
        // Sad and slow: one long swing over four beats. Otherwise from foot to foot with the beat.
        fun side(late: Double) = swing(late * 2, 2.0) * slow * 1.15f + swing(late) * (quick * .85f + low * .55f)
        val twist = swing(.25, 2.0) * (quick * .75f + low * .5f + slow * .35f)
        pose.add(Bone.HIPS, 0f, twist * .07f, side(0.0) * .075f)
        pose.add(Bone.SPINE, hit(.08) * (low * .05f + quick * .018f), twist * .03f, -side(.1) * .045f)
        pose.add(Bone.CHEST, hit(.14) * (low * .055f + quick * .02f) + slow * .03f, -twist * .05f, -side(.18) * .05f)
        pose.add(Bone.UPPER_CHEST, -hit(.2) * quick * .018f, -twist * .06f, -side(.24) * .028f)
        pose.add(Bone.NECK, hit(.22) * (low * .075f + quick * .03f) + slow * .05f, twist * .03f, side(.34) * .035f)
        pose.add(Bone.HEAD, hit(.28) * (low * .1f + quick * .042f) + slow * .06f, twist * .03f, side(.42) * .055f)
        // Shoulders answer the beat, one and then the other.
        for (i in 0..1) {
            val s = if (i == 0) -1f else 1f
            val up = (.5f + .5f * s * swing(.12)) * (quick * .10f + low * .07f) + (.5f + .5f * s * swing(.3, 2.0)) * slow * .045f
            pose.add(if (i == 0) Bone.LEFT_SHOULDER else Bone.RIGHT_SHOULDER, 0f, s * up * .5f, -s * up)
        }
        pose.shift += side(0.0) * .03f
        pose.rise -= hit(.05) * (quick * .009f + low * .013f) + slow * .003f
    }

    /** The fingers of a pose live on from frame to frame: what the dance laid on them last time is taken off first. */
    fun release(pose: VrmPose) {
        for (i in bend.indices) pose.fingerOffset[i] -= bend[i]
        for (i in thumb.indices) pose.thumbOpposition[i] -= thumb[i]
        bend.fill(0f); thumb.fill(0f)
    }

    /** Arms, hands and fingers over the way they hang. */
    fun arms(pose: VrmPose, much: Float) {
        for (i in weight.indices) { val w = weight[i] * much; if (w > .004f) perform(i, w, pose) }
        for (i in bend.indices) pose.fingerOffset[i] += bend[i]
        for (i in thumb.indices) pose.thumbOpposition[i] += thumb[i]
    }

    /** [side]: -1 her left arm, 1 her right. Angles are for the right arm and mirrored; zero leaves it where it hangs. */
    private fun arm(pose: VrmPose, s: Float, w: Float, ax: Float, ay: Float, az: Float, fx: Float, fy: Float, fz: Float, hx: Float = 0f, hy: Float = 0f, hz: Float = 0f, grip: Float = 0f) {
        val left = s < 0
        pose.add(if (left) Bone.LEFT_ARM else Bone.RIGHT_ARM, ax * w, s * ay * w, s * az * w)
        pose.add(if (left) Bone.LEFT_FOREARM else Bone.RIGHT_FOREARM, fx * w, s * fy * w, s * fz * w)
        pose.add(if (left) Bone.LEFT_HAND else Bone.RIGHT_HAND, hx * w, s * hy * w, s * hz * w)
        if (left) pose.leftFingers += grip * w else pose.rightFingers += grip * w
    }
    /** A wave through the fingers from the first to the last. */
    private fun ripple(pose: VrmPose, s: Float, w: Float, much: Float, per: Double = 1.0) {
        val k = if (s < 0) 0 else 1
        for (digit in 0..4) for (joint in 0..2) bend[k * 15 + digit * 3 + joint] += (.5f + .5f * sin((step / per - digit * .11 - joint * .07) * 2 * PI).toFloat()) * much * w
    }
    private fun snap(pose: VrmPose, s: Float, w: Float) {
        // Thumb against the middle finger, released on every second beat.
        val k = if (s < 0) 0 else 1; val shut = (.5 + .5 * cos((step - .86) * PI)).toFloat().let { it * it * it }
        for (joint in 0..2) { bend[k * 15 + 6 + joint] += (.25f + .5f * shut) * w; bend[k * 15 + 3 + joint] += .16f * w }
        thumb[k] += (.3f + .35f * shut) * w
    }

    private fun perform(which: Int, w: Float, pose: VrmPose) {
        val a = lead[which]; val b = -a; val p = power * extent
        when (which) {
            // Arms hang and follow the body.
            0 -> for (s in SIDES) arm(pose, s, w * .5f, swing(.3, 2.0) * s * .10f, 0f, -.05f, 0f, .25f, 0f, 0f, 0f, 0f)
            // A hand on the chest that breathes with the song.
            1 -> { arm(pose, a, w, .14f, .3f + swing(.3, 2.0) * .04f, -.11f, .1f, 2.02f, -.3f, 0f, .1f, 0f, -.08f); ripple(pose, a, w, .05f, 4.0); arm(pose, b, w * .45f, 0f, .05f, -.06f, 0f, .3f, 0f) }
            // Both hands together, low in front.
            2 -> for (s in SIDES) arm(pose, s, w, -.02f, .42f, -.05f, -.12f, 1.22f, .05f, 0f, .22f, swing(.4, 2.0) * s * .08f, .12f)
            // An open hand that rises and sinks over two bars, the other one answering.
            3 -> for (s in SIDES) { val up = .5f + .5f * swing(if (s == a) 0.0 else 4.0, 4.0); arm(pose, s, w, -.1f * up, .35f * up + .1f, -.12f * up, -.3f * up, .3f + 1.25f * up, -.1f * up, -.7f * up, 0f, swing(.6, 2.0) * .12f, -.12f); ripple(pose, s, w, .22f * up, 4.0) }
            // Snapping fingers beside the shoulder.
            4 -> { arm(pose, a, w, -.12f, .46f, -.16f + swing(.1) * .05f * p, -.18f + hit(0.0) * .14f * p, 1.62f, -.38f, .1f, -.16f, swing(.15) * .22f * p, .12f); snap(pose, a, w); arm(pose, b, w * .6f, swing(.2) * .12f, .1f, -.06f, -.1f, .6f, 0f) }
            // Both forearms up and from side to side.
            5 -> for (s in SIDES) { val g = swing(.1) * p; arm(pose, s, w, -.05f, .36f + s * g * .16f, -.12f - s * g * .05f, -.12f, 1.35f - s * g * .22f, -.22f, 0f, s * g * .25f, g * s * .16f, .18f); ripple(pose, s, w, .1f) }
            // A wave that runs from the shoulder into the fingers.
            6 -> { arm(pose, a, w, -.1f, .5f, -.42f + swing(0.0, 2.0) * .14f * p, 0f, .95f + swing(.5, 2.0) * .28f * p, -.25f + swing(.5, 2.0) * .2f * p, swing(.9, 2.0) * .35f * p, 0f, swing(.9, 2.0) * .38f * p, -.14f); ripple(pose, a, w, .4f, 2.0); arm(pose, b, w * .55f, 0f, .12f, -.06f, -.1f, .7f, 0f) }
            // Clapping on the beat.
            7 -> for (s in SIDES) { val open = (1 - hit(0.0)) * p; arm(pose, s, w, -.02f, .88f - open * .36f, -.02f - open * .08f, -.35f, 1.42f - open * .2f, -.12f, 0f, -.36f + open * .3f, 0f, -.18f) }
            // Both hands beside the head, bouncing.
            8 -> for (s in SIDES) { val g = hit(.1) * p; arm(pose, s, w, -.1f, .42f, -.34f - g * .1f, -.15f, 1.72f + swing(.2) * s * .08f, -.52f - g * .12f, .05f, -.1f, swing(.25) * .3f * p, -.1f); ripple(pose, s, w, .16f) }
            // One fist up, then the other.
            9 -> for (s in SIDES) { val up = (.5f + .5f * s * swing(0.0)) * p; arm(pose, s, w, -.1f, .48f, -.10f - up * .26f, -.1f, 1.72f - up * .1f, -.18f - up * .3f, 0f, 0f, 0f, .5f) }
            // Elbows bent, the whole top turning.
            10 -> { val g = swing(.05) * p; for (s in SIDES) arm(pose, s, w, .1f + s * g * .2f, .2f - s * g * .16f, -.14f, -.1f, 1.18f + s * g * .18f, 0f, 0f, 0f, 0f, .42f); pose.add(Bone.CHEST, 0f, g * .1f * w, 0f); pose.add(Bone.HEAD, 0f, -g * .06f * w, 0f) }
            // The hand talks along, chopping the beat.
            11 -> { val g = hit(.05) * p; arm(pose, a, w, -.05f - g * .1f, .52f, -.1f, -.3f + g * .3f, 1.35f - g * .16f, -.12f, g * .3f, .1f, 0f, -.02f); val k = if (a < 0) 0 else 1; for (d in 3..4) for (j in 0..2) bend[k * 15 + d * 3 + j] += .55f * w; arm(pose, b, w * .5f, 0f, .1f, -.08f, -.1f, .8f, 0f, 0f, 0f, 0f, .15f) }
            // Both palms press the beat down.
            12 -> for (s in SIDES) { val g = hit(0.0) * p; arm(pose, s, w, .02f + g * .05f, .36f, -.2f + g * .1f, .1f + g * .16f, 1.25f - g * .24f, -.1f + g * .1f, .55f, .05f, 0f, -.1f) }
            // Arms crossed low, leaning into it.
            13 -> { val g = hit(.1) * p; for (s in SIDES) arm(pose, s, w, if (s == a) -.06f else .06f, .5f, -.03f - g * .03f, -.1f, 1.72f, -.1f, 0f, .12f, 0f, .14f); pose.add(Bone.SPINE, 0f, 0f, a * .05f * w); pose.add(Bone.HEAD, 0f, 0f, -a * .05f * w) }
            // Shoulders only, hands at the waist.
            14 -> { for (s in SIDES) { val g = swing(.05, .5) * s * p; arm(pose, s, w, .18f, -.1f, -.42f, 0f, 1.75f, .62f, 0f, 0f, 0f, .2f); pose.add(if (s < 0) Bone.LEFT_SHOULDER else Bone.RIGHT_SHOULDER, 0f, g * s * .05f * w, -s * g * .05f * w) } }
        }
    }

    companion object {
        private const val MOVES = 15
        private val SIDES = floatArrayOf(-1f, 1f)
        private val SOFT = intArrayOf(0, 1, 2, 3, 6); private val GROOVE = intArrayOf(4, 5, 6, 14, 3, 10)
        private val LIVELY = intArrayOf(7, 8, 9, 10, 5, 4); private val HEAVY = intArrayOf(11, 12, 13, 9, 14, 4)
    }
}
