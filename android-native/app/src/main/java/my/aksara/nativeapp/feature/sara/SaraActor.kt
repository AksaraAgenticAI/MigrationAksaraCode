package my.aksara.nativeapp.feature.sara

import kotlin.math.*
import kotlin.random.Random

/** What a sentence feels like, for the face only. */
internal enum class Mood { CALM, HAPPY, SAD, SURPRISED, THINKING }

/**
 * Sara's own behaviour: she breathes, blinks, looks at the person, listens with her head to one side, moves her hands to
 * what she says and sways to music. Every movement goes through a spring of its own, so nothing starts or stops with a
 * jerk, and none is fast: a head that hurries behind text makes a reader dizzy.
 */
internal class SaraActor(seed: Int = 7) {
    private val random = Random(seed)
    // What happens around her; written from other threads and read once a frame.
    @Volatile var listening = false
    @Volatile var speaking = false
    @Volatile var thinking = false
    @Volatile var music = false
    /** Her words are a song: she sways with it and her hands take their time. */
    @Volatile var singing = false
    @Volatile var mood = Mood.CALM
    /** How loud she speaks, 0 to 1. */
    @Volatile var level = 0f
    /** a, i, u, e, o: the shape of the mouth. */
    val mouth = FloatArray(5)
    /** A finger on the picture: -1 to 1 to the viewer's right and up; NaN when there is none. */
    @Volatile var fingerX = Float.NaN
    @Volatile var fingerY = Float.NaN

    /** The colour that the song's cover throws on her, or null for plain light. */
    @Volatile var cover: FloatArray? = null
    /** That light as it is now: one song's colour melts into the next one's. */
    val tint = floatArrayOf(1f, 1f, 1f)

    val pose = VrmPose()
    private var time = 0.0
    private val goal = FloatArray(Bone.entries.size * 3); private val speed = FloatArray(goal.size); private val at = FloatArray(goal.size)
    private val fingerGoal = floatArrayOf(.25f, .25f); private val fingerAt = floatArrayOf(.25f, .25f)
    private val lips = FloatArray(5); private val feel = FloatArray(4)
    private var blinkAt = 1.8; private var blink = -1.0; private var twice = false
    private var glanceAt = 2.0; private var glanceX = 0f; private var glanceY = 0f; private var eyeX = 0f; private var eyeY = 0f
    private var gesture = 0; private var gestureUntil = 0.0; private var gestureAt = .3; private var lastGesture = 0
    private var side = 1f; private var sideAt = 0.0
    private var sway = 0f; private var heard = 0f; private var touched = 0f
    private var beat = 0.0
    private val hum = FloatArray(6) { random.nextFloat() * 6.28f }

    init { stand(); goal.copyInto(at) }
    private fun goal(b: Bone, x: Float, y: Float, z: Float) { val o = b.ordinal * 3; goal[o] = x; goal[o + 1] = y; goal[o + 2] = z }
    private fun stand() {
        goal.fill(0f)
        goal(Bone.LEFT_ARM, -.05f, 0f, -1.27f); goal(Bone.RIGHT_ARM, -.05f, 0f, 1.27f)
        goal(Bone.LEFT_FOREARM, 0f, -.28f, -.1f); goal(Bone.RIGHT_FOREARM, 0f, .28f, .1f)
        fingerGoal[0] = .25f; fingerGoal[1] = .25f
    }
    /** A raised hand is held a little open beside the shoulder; [much] is how high. */
    private fun raise(left: Boolean, much: Float) {
        val s = if (left) -1f else 1f
        goal(if (left) Bone.LEFT_ARM else Bone.RIGHT_ARM, -.12f * much, s * .5f * much, s * (1.27f - .17f * much))
        goal(if (left) Bone.LEFT_FOREARM else Bone.RIGHT_FOREARM, -.2f * much, s * (.28f + 1.72f * much), s * (.1f - .42f * much))
        goal(if (left) Bone.LEFT_HAND else Bone.RIGHT_HAND, .1f * much, -s * .18f * much, -s * .12f * much)
        fingerGoal[if (left) 0 else 1] = .12f
    }

    /** One frame. [seconds] is what has passed since the last one. */
    fun advance(seconds: Float): VrmPose {
        val dt = seconds.coerceIn(0f, .1f); time += dt
        fun ease(now: Float, to: Float, rate: Float) = now + (to - now) * (1 - exp(-rate * dt))
        sway = ease(sway, if (music && (singing || !speaking) && !listening) 1f else 0f, 1.2f); heard = ease(heard, if (speaking) level else 0f, 5f)
        val shine = cover; for (i in 0..2) tint[i] = ease(tint[i], shine?.get(i) ?: 1f, .9f)
        val touch = !fingerX.isNaN(); touched = ease(touched, if (touch) 1f else 0f, 4f)
        stand()
        if (time > sideAt) { side = -side; sideAt = time + 5 + random.nextDouble() * 5 }
        hands()
        // The head: to one side when she listens, away and up when she thinks, a small nod with her own words.
        val nod = sin(time * 2.1).toFloat() * .035f * heard * (if (singing) .4f else 1f)
        val headX = when { thinking -> -.09f; listening -> .035f; mood == Mood.SAD -> .1f; else -> 0f } + nod
        val headY = if (thinking) side * .16f else if (touch) fingerX.coerceIn(-1f, 1f) * .22f else glanceX * .1f
        val headZ = when { listening -> side * .12f; thinking -> side * .06f; mood == Mood.HAPPY -> side * .07f; else -> side * .02f }
        goal(Bone.HEAD, headX - (if (touch) fingerY.coerceIn(-1f, 1f) * .12f else 0f), headY, headZ); goal(Bone.NECK, headX * .4f, headY * .4f, headZ * .35f)
        // Music: a slow swing of the weight from foot to foot, about one in two seconds and a half.
        beat += dt * 2 * PI / 2.6
        val swing = sin(beat).toFloat() * sway; val lift = (1 - cos(beat * 2)).toFloat() * .5f * sway
        settle(dt)
        for (i in at.indices) pose.turns[i] = at[i]
        val breath = sin(time * 2 * PI / 3.9).toFloat()
        fun drift(k: Int, period: Double) = sin(time * 2 * PI / period + hum[k]).toFloat()
        pose.add(Bone.HIPS, 0f, drift(0, 11.0) * .02f, drift(1, 8.3) * .012f + swing * .045f)
        pose.add(Bone.SPINE, breath * .008f, drift(2, 9.1) * .015f, -drift(1, 8.3) * .012f - swing * .03f)
        pose.add(Bone.CHEST, -breath * .014f, 0f, -swing * .035f)
        pose.add(Bone.HEAD, breath * .008f + drift(3, 6.7) * .012f, drift(4, 7.9) * .02f, drift(5, 10.3) * .012f + swing * .07f)
        pose.add(Bone.LEFT_SHOULDER, 0f, 0f, breath * .012f); pose.add(Bone.RIGHT_SHOULDER, 0f, 0f, -breath * .012f)
        pose.add(Bone.LEFT_ARM, 0f, 0f, swing * .05f + lift * .05f - breath * .006f); pose.add(Bone.RIGHT_ARM, 0f, 0f, swing * .05f - lift * .05f + breath * .006f)
        // The feet stay where they are while the hips swing.
        for (b in listOf(Bone.LEFT_THIGH, Bone.RIGHT_THIGH)) pose.add(b, 0f, 0f, -swing * .045f)
        pose.rise = -lift * .006f + breath * .0012f
        pose.leftFingers = fingerAt[0]; pose.rightFingers = fingerAt[1]
        eyes(dt, touch); face(dt)
        return pose
    }

    private fun hands() {
        if (speaking && time > gestureUntil && time > gestureAt && level > .16f) {
            // A hand joins a stressed word, never the same way twice in a row.
            do gesture = 1 + random.nextInt(4) while (gesture == lastGesture)
            lastGesture = gesture; gestureUntil = time + (1.3 + random.nextDouble() * 1.4) * (if (singing) 2 else 1); gestureAt = gestureUntil + .5 + random.nextDouble() * (if (singing) 4.4 else 2.2)
        }
        if (!speaking && gesture != 0 || time > gestureUntil) gesture = 0
        when {
            gesture == 1 -> raise(false, .92f)
            gesture == 2 -> raise(true, .92f)
            gesture == 3 -> { raise(true, .62f); raise(false, .62f) }
            gesture == 4 -> raise(side < 0, .55f)
            thinking -> { raise(false, 1f); fingerGoal[1] = .55f }
            touched > .5f && mood == Mood.HAPPY -> raise(side < 0, .8f)
        }
    }
    /** Critically damped springs: arms follow in about half a second, the head and the back a little slower. */
    private fun settle(dt: Float) {
        for (b in Bone.entries) {
            val w = when (b) { Bone.LEFT_ARM, Bone.RIGHT_ARM, Bone.LEFT_FOREARM, Bone.RIGHT_FOREARM, Bone.LEFT_HAND, Bone.RIGHT_HAND -> 6.5f; else -> 3f }
            for (i in b.ordinal * 3 until b.ordinal * 3 + 3) {
                val e = exp(-w * dt); val d = at[i] - goal[i]; val c = speed[i] + w * d
                at[i] = goal[i] + (d + c * dt) * e; speed[i] = (speed[i] - w * c * dt) * e
            }
        }
        for (i in 0..1) fingerAt[i] += (fingerGoal[i] - fingerAt[i]) * (1 - exp(-5 * dt))
    }

    private fun eyes(dt: Float, touch: Boolean) {
        if (time > glanceAt) {
            val away = if (thinking) .9f else if (speaking) .32f else if (listening) .06f else .22f
            if (glanceX == 0f && random.nextFloat() < away) { glanceX = (if (random.nextBoolean()) 1 else -1) * (.35f + random.nextFloat() * .4f); glanceY = if (thinking) .55f else random.nextFloat() * .5f - .2f; glanceAt = time + .5 + random.nextDouble() * (if (thinking) 1.8 else .8) }
            else { glanceX = 0f; glanceY = 0f; glanceAt = time + 1.6 + random.nextDouble() * 3 }
        }
        val x = if (touch) fingerX.coerceIn(-1f, 1f) else glanceX; val y = if (touch) fingerY.coerceIn(-1f, 1f) else glanceY
        val k = 1 - exp(-16 * dt); eyeX += (x - eyeX) * k; eyeY += (y - eyeY) * k
        // The eyes stay on the person while the head turns.
        pose.lookLeft = eyeX - at[Bone.HEAD.ordinal * 3 + 1] * 1.4f; pose.lookUp = eyeY + at[Bone.HEAD.ordinal * 3] * 1.4f
    }

    private fun face(dt: Float) {
        if (blink < 0 && time > blinkAt) blink = time
        var lid = 0f
        if (blink >= 0) {
            // Closed in a tenth of a second, open again in two.
            val t = (time - blink).toFloat()
            lid = if (t < .1f) smooth(t / .1f) else if (t < .13f) 1f else 1 - smooth((t - .13f) / .2f)
            if (t >= .33f) { lid = 0f; blink = -1.0; twice = !twice && random.nextFloat() < .16f; blinkAt = time + if (twice) .09 else 1.7 + random.nextDouble() * 3.6 }
        }
        val total = mouth.sum().coerceAtLeast(1f)
        val open = if (speaking) 1f else 0f
        for (i in 0..4) lips[i] += (mouth[i] / total * open - lips[i]) * (1 - exp(-(if (mouth[i] * open > lips[i]) 26f else 17f) * dt))
        val wanted = floatArrayOf(if (mood == Mood.HAPPY) (if (speaking) .38f else .8f) else 0f, if (mood == Mood.SAD) .6f else 0f, if (mood == Mood.SURPRISED) .6f else 0f,
            if (mood == Mood.CALM && !thinking) (if (sway > .3f) .55f else .2f) else 0f)
        for (i in 0..3) feel[i] += (wanted[i] - feel[i]) * (1 - exp(-3.2f * dt))
        val f = pose.face
        f["happy"] = feel[0]; f["sad"] = feel[1]; f["surprised"] = feel[2]; f["relaxed"] = feel[3]; f["blink"] = lid
        VOWELS.forEachIndexed { i, name -> f[name] = lips[i] * .85f }
    }
    private fun smooth(x: Float) = x.coerceIn(0f, 1f).let { it * it * (3 - 2 * it) }
    companion object { val VOWELS = listOf("aa", "ih", "ou", "ee", "oh") }
}
