package my.aksara.nativeapp.feature.sara

import kotlin.math.*
import kotlin.random.Random

/** A short play of her own. [long] is in seconds; [whole]: it needs her feet, so all of her must be seen. */
internal enum class Act(val long: Float, val whole: Boolean = false) {
    /** Her head goes round in large soft bows and her hair comes after it. */
    ROLL(6.8f),
    /** Cheeks in her hands, eyes closed and glad, rocking a little. */
    COSY(5.6f),
    /** One finger after another greets. */
    WAVE(4.4f),
    /** Tired: she rubs an eye, strokes the hair from her forehead and holds out an open palm: "well". */
    RUB(7.4f),
    /** Hands before her eyes, two fingers part, and then a wide smile. */
    PEEK(4.7f),
    /** She turns away, looks back over her shoulder and waves. */
    SHOULDER(8.2f, true),
    /** Hands on her knees, bent towards something small on the floor, and up again to the person. */
    STOOP(6.8f, true),
    /** One foot behind the other, knees give, head bowed. */
    CURTSY(4.6f, true),
    /** A few steps to the side, a look at the person, and back. */
    WALK(11.5f, true)
}

/**
 * What she does of her own accord when nobody needs her. Words, a question, a touch and a song end it at once: then every
 * part goes home on the springs of [SaraActor], and nothing here ever touches her lips.
 */
internal class SaraActs(private val random: Random) {
    var now: Act? = null; private set
    /** Seconds since it began. */
    var t = 0f; private set
    /** 1: her left side leads. */
    var side = 1f; private set
    private var next = 11.0; private val bag = ArrayList<Act>(); private var last: Act? = null
    /** Hands before her face stay a rare thing, and only when somebody is close to it. */
    private var peeks = 40.0
    /** How far round she stands, where she walks to in metres to her left, and how far she bends from the hips. */
    var turn = 0f; private set
    var roam = 0f; private set
    var bow = 0f; private set
    /** Nod, turn and tilt of the head. */
    val head = FloatArray(3)
    /** Two places for each arm (left, right) and how far it is from the first to the second; null: the arm hangs. */
    val from = arrayOfNulls<FloatArray>(2); val to = arrayOfNulls<FloatArray>(2); val way = FloatArray(2); val grip = FloatArray(2)
    /** An arm that sets out does not do so at a stroke. */
    val up = FloatArray(2)
    /** What each finger adds to that grip, and how far they are spread. */
    val fingers = FloatArray(10); val fan = FloatArray(2)
    var stance: Stance? = null; private set
    /** Her hands are before her closed eyes; and the camera may stay at her face although her hands are up. */
    var covers = false; private set
    var near = false; private set
    private var shown = -1

    /** [free]: nothing else wants her. [whole]: all of her is seen. [visit]: the camera is coming to her face. */
    fun step(dt: Float, time: Double, free: Boolean, whole: Boolean, visit: Boolean, glad: Boolean, mien: SaraMien) {
        val act = now
        if (act != null) { t += dt; if (!free || t >= act.long || act.whole && !whole) { stop(); next = time + (if (free) 5 else 6) + random.nextDouble() * 8 } }
        else if (!free) next = maxOf(next, time + 5)
        else if (visit && time > peeks && random.nextFloat() < dt * .5f) begin(Act.PEEK)
        else if (time > next && !visit) {
            if (bag.none { whole || !it.whole }) bag += Act.entries.filter { it != Act.PEEK || !whole && time > peeks }
            // All of them come by before one comes again, and none follows itself.
            val some = bag.filter { (whole || !it.whole) && it != last }
            if (some.isEmpty()) bag.clear() else { val which = if (glad && Act.CURTSY in some) Act.CURTSY else some[random.nextInt(some.size)]; bag -= which; begin(which) }
        }
        if (now == Act.PEEK && t == 0f) peeks = time + 110 + random.nextDouble() * 60
        mien.led = now != null; play(mien, whole); for (i in 0..1) up[i] = if (from[i] == null) 0f else (up[i] + dt / .45f).coerceAtMost(1f)
    }
    fun begin(act: Act) { now = act; last = act; t = 0f; shown = -1; side = if (random.nextBoolean()) 1f else -1f }
    private fun stop() { now = null; t = 0f }
    private fun look(mien: SaraMien, n: Int, which: Look, seconds: Float) { if (shown < n) { shown = n; mien.show(which, seconds, side) } }
    private fun smooth(x: Float) = x.coerceIn(0f, 1f).let { it * it * (3 - 2 * it) }
    /** Up from [a], down at [b]. */
    private fun during(a: Float, b: Float, edge: Float = .5f) = smooth((t - a) / edge) * (1 - smooth((t - b + edge) / edge))
    private fun arm(left: Boolean, a: FloatArray, b: FloatArray = a, w: Float = 0f, closed: Float = .17f) { val i = if (left) 0 else 1; from[i] = a; to[i] = b; way[i] = w; grip[i] = closed }
    /** A wave that runs from the little finger to the first. */
    private fun ripple(left: Boolean, much: Float) { val o = if (left) 0 else 5; for (d in 1..4) fingers[o + d] = much * (.34f + .46f * sin(t * 6.4f + d * .85f)); fingers[o] = much * .12f * sin(t * 6.4f) }

    private fun play(mien: SaraMien, whole: Boolean) {
        turn = 0f; roam = 0f; bow = 0f; head.fill(0f); from.fill(null); to.fill(null); fingers.fill(0f); fan.fill(0f); stance = null; covers = false; near = false
        val l = side > 0
        when (now ?: return) {
            Act.ROLL -> { val m = during(0f, 6.8f, 1f) * (if (whole) 1f else .85f); val w = 2 * PI.toFloat() / 3.1f
                head[0] = m * (.10f * sin(2 * w * t + .6f) + .02f); head[1] = side * m * .36f * sin(w * t); head[2] = side * m * .34f * sin(w * t + 1.1f)
                look(mien, 0, Look.SMILE, 2.6f); if (t > 2.9f) look(mien, 1, Look.BRIGHT, 2.8f) }
            Act.COSY -> { val m = during(0f, 5.6f, .9f); arm(true, SaraDance.CHEEK_HAND); arm(false, SaraDance.CHEEK_HAND)
                head[0] = .05f * m; head[2] = side * m * .17f * sin(t * 2.5f); look(mien, 0, Look.COSY, 4.6f) }
            Act.WAVE -> { if (t < 3.9f) { arm(l, HELLO); ripple(l, during(.5f, 3.8f)); fan[if (l) 0 else 1] = .5f }
                head[2] = -side * .12f * during(.2f, 4f); look(mien, 0, Look.BRIGHT, 3.4f) }
            Act.RUB -> { val i = if (l) 0 else 1
                when { t < 2.9f -> { arm(l, EYE_HIGH, EYE_LOW, .5f + .5f * sin(t * 5.2f), .9f); covers = t > .45f; head[0] = .12f; head[2] = side * .11f }
                    t < 4.2f -> { arm(l, BROW_IN, BROW_OUT, smooth((t - 3.1f) / .9f), .2f); head[0] = -.03f; head[2] = side * .05f }
                    t < 6.9f -> { arm(l, WELL, closed = .08f); fan[i] = .6f; head[1] = side * .10f; head[2] = side * .11f } }
                look(mien, 0, Look.TIRED, 3.4f); if (t > 4.5f) look(mien, 1, Look.GLANCE, 2.2f) }
            Act.PEEK -> { near = true
                if (t < 3.1f) { val w = smooth((t - .95f) / .45f); arm(true, SaraDance.COVER, PEEK_HAND, w, .1f); arm(false, SaraDance.COVER, PEEK_HAND, w, .1f); covers = t < .95f
                    val part = during(.9f, 3f); for (i in 0..1) fan[i] = -part }
                head[2] = side * .08f * during(1f, 3.1f); look(mien, 0, Look.SMILE, 1f); if (t > 1f) look(mien, 1, Look.CURIOUS, 1.9f); if (t > 2.9f) look(mien, 2, Look.GRIN, 2f) }
            Act.SHOULDER -> { val m = during(.1f, 7.3f, 2.3f); turn = side * 1.85f * m; val back = during(1.5f, 6.6f, 1.1f)
                // Turned to her left she has her right shoulder towards the person.
                head[1] = -side * 1.22f * back; head[2] = side * .10f * back
                if (t in 2.2f..5.9f) { arm(!l, HELLO); ripple(!l, during(2.8f, 5.8f)); fan[if (l) 1 else 0] = .5f }
                if (t > 1.6f) look(mien, 0, Look.SMILE, 2f); if (t > 3.7f) look(mien, 1, Look.WINK, 1.6f) }
            Act.STOOP -> { stance = Stance.STOOP; bow = during(.5f, 6f, 1.3f); if (bow > .25f) { arm(true, KNEE, closed = .1f); arm(false, KNEE, closed = .1f) }
                val up = during(3.4f, 5.6f, .7f); head[0] = bow * (.04f - .42f * up); head[2] = side * .09f * up
                look(mien, 0, Look.CURIOUS, 2.8f); if (t > 3.5f) look(mien, 1, Look.BRIGHT, 2.4f) }
            Act.CURTSY -> { val m = during(.3f, 3.7f, .9f); stance = Stance.CURTSY; if (t < 3.9f) { arm(true, HEM, closed = .5f); arm(false, HEM, closed = .5f) }
                bow = .22f * m; head[0] = .15f * during(.7f, 2.9f, .7f); head[2] = side * .07f * m; look(mien, 0, Look.TENDER, 2.2f); if (t > 2.6f) look(mien, 1, Look.BRIGHT, 1.8f) }
            Act.WALK -> { val out = t < 5f; turn = side * (1.25f * during(.1f, 4.9f, 1.3f) - 1.25f * during(5.6f, 11.1f, 1.3f)); roam = if (t > 1f && t < 6.4f) side * FAR else 0f
                // She looks where she goes and then at the person.
                head[1] = -turn * (if (out) .25f + .35f * during(1.9f, 4.4f) else .2f + .45f * during(7.4f, 10.4f)); look(mien, 0, Look.SMILE, 3f); if (t > 4.6f) look(mien, 1, Look.CURIOUS, 1.6f); if (t > 7.5f) look(mien, 2, Look.BRIGHT, 2.4f) }
        }
    }
    companion object {
        private const val FAR = .36f
        // Solved on her own skeleton like the places in SaraDance.
        val HELLO = floatArrayOf(-0.55f, -0.04f, -0.42f, -0.38f, 2.02f, -0.07f, 0.74f, -0.39f, -0.01f)
        val EYE_HIGH = floatArrayOf(-0.40f, 0.94f, -0.61f, -0.14f, 1.92f, -0.70f, -1.10f, -0.20f, 0.15f)
        val EYE_LOW = floatArrayOf(-0.41f, 0.93f, -0.56f, -0.04f, 1.94f, -0.68f, -1.10f, -0.16f, 0.12f)
        val BROW_IN = floatArrayOf(-0.75f, 1.01f, -0.88f, -0.25f, 1.35f, -0.38f, -1.10f, -0.41f, 0.60f)
        val BROW_OUT = floatArrayOf(-0.51f, 0.82f, -1.08f, -0.30f, 1.50f, -0.64f, -1.10f, -0.08f, 0.27f)
        /** A hand before the other side of her chest, from where it goes across. */
        val ACROSS_IN = floatArrayOf(-0.40f, 0.50f, -0.16f, 0.40f, 1.53f, -0.10f, -0.81f, 0.02f, 0.50f)
        val PEEK_HAND = floatArrayOf(-0.55f, 0.71f, -0.37f, -0.03f, 1.96f, -0.54f, -1.10f, 0.14f, 0.05f)
        /** An open palm beside her, low enough to see her face. */
        val WELL = floatArrayOf(-0.09f, -0.09f, -0.10f, -0.37f, 1.74f, 0.17f, -0.08f, -0.07f, -0.60f)
        /** A hand held up before her shoulder, its palm to the person, for what its fingers show. */
        val SHOWN = floatArrayOf(-0.18f, -0.06f, -0.16f, -0.34f, 2.03f, 0.09f, 0.95f, -0.19f, -0.47f)
        val KNEE = floatArrayOf(-0.05f, 0.36f, -0.32f, 0.29f, 0.72f, 0.29f, 0.58f, -0.31f, 0.20f)
        val HEM = floatArrayOf(0.13f, -0.01f, -0.47f, -0.05f, 0.09f, 0.44f, -0.18f, 0.01f, 0.08f)
    }
}
