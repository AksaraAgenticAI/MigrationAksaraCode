package my.aksara.nativeapp.feature.sara

import kotlin.math.exp
import kotlin.random.Random

/** What her hands do with a look. */
internal enum class Hold { CHEEKS, CHEEK, MOUTH, CHIN, HEART, HIPS, COVER, FOLDED, FISTS, YAWN }

/** What passes over a face that is at rest. */
internal enum class Look { SMILE, BRIGHT, CURIOUS, TENDER, SHY, PUZZLED, LAUGH, TEASE, WINK, POUT, WOW, NERVOUS, YAWN, GRIT, SLY, SHOCK, GLANCE, COSY, TIRED, GRIN, OOPS, MUSE }

/**
 * Nobody keeps one face for long. Between the feelings that words and songs give her, a smile comes and goes, she is
 * curious, tender, a little shy, and puzzled while she thinks; glad, she laughs, teases and winks, and seldom she pouts, is nervous, grits her teeth or yawns; and she answers what happens: somebody begins to speak, touches her, or the answer has come.
 */
internal class SaraMien(private val random: Random) {
    private val much = FloatArray(Look.entries.size)
    private var look = Look.SMILE; private var from = -9.0; private var long = 0f; private var next = .5
    private var heard = false; private var thought = false; private var touched = false
    /** Which way she tilts her head and looks away. */
    var side = 1f; private set
    /** 1 when a look has just begun: eyes blink then, and the brows speak first. */
    var began = false; private set
    operator fun get(which: Look) = much[which.ordinal]
    /** A look for the camera that is on its way to her. */
    fun invite(at: Double) { next = at; asked = true }
    private var asked = false
    /** What her hands do now, for a look that has the time for it. */
    val hold get() = if (phase < .86f) hands else null
    private var hands: Hold? = null
    /** How much of a smile there is, 0 to 1. */
    val smile get() = (this[Look.SMILE] + this[Look.BRIGHT] + .6f * this[Look.TENDER] + .75f * this[Look.SHY] + .25f * this[Look.CURIOUS] +
        this[Look.LAUGH] + 1.3f * this[Look.TEASE] + this[Look.WINK] + .9f * this[Look.SLY] + .3f * this[Look.GLANCE] + this[Look.COSY] + this[Look.GRIN]).coerceAtMost(1f) * (1 - this[Look.POUT]) * (1 - this[Look.WOW]) * (1 - this[Look.NERVOUS]) * (1 - this[Look.YAWN]) * (1 - this[Look.GRIT]) * (1 - this[Look.SHOCK]) * (1 - this[Look.TIRED]) * (1 - this[Look.OOPS]) * (1 - .8f * this[Look.MUSE])
    /** The first half of a shy look goes away from the person, the second comes back to them. */
    val away get() = if (look == Look.SHY || look == Look.POUT) this[look] * (1 - ((phase - .4f) / .2f).coerceIn(0f, 1f)) else 0f
    /** One eye shuts for a moment, 0 to 1, in the middle of the look that it belongs to. */
    val wink get() = this[Look.WINK] * (((since - .25f) / .14f).coerceIn(0f, 1f) * (1 - ((since - .8f) / .22f).coerceIn(0f, 1f)))
    /** What her head and chest do as a look begins: a little the other way first, and then too far. */
    val push get() = if (since > long) 0f else if (since < .17f) -.45f else 1f
    val now get() = look
    private var phase = 0f; private var since = 9f

    private fun begin(time: Double, which: Look, seconds: Float) { look = which; from = time; long = seconds; began = true; hands = null; if (random.nextFloat() < .6f) side = -side }

    /** A look that belongs to a play of her own; the next one waits until it is over. */
    fun show(which: Look, seconds: Float, way: Float) { shown = which; shownFor = seconds; shownWay = way }
    /** She is in such a play: no look comes by chance. */
    var led = false
    private var shown: Look? = null; private var shownFor = 0f; private var shownWay = 1f

    /** [free]: no stronger feeling and no song owns her face. [glad]: her words are. */
    fun step(dt: Float, time: Double, free: Boolean, speaking: Boolean, listening: Boolean, thinking: Boolean, touch: Boolean, glad: Boolean = false) {
        began = false
        if (free) when {
            thought && !thinking -> begin(time, Look.BRIGHT, 1.6f)
            thinking && !thought -> begin(time, Look.PUZZLED, 2.2f)
            touch && !touched -> { val which = TOUCHED[random.nextInt(TOUCHED.size)]; begin(time, which, if (which == Look.WOW || which == Look.SHOCK) .9f else 2.2f) }
            shown != null -> { begin(time, shown!!, shownFor); side = shownWay }
            listening && !heard -> begin(time, Look.CURIOUS, 2.4f)
            // After a surprise comes a smile.
            (look == Look.WOW || look == Look.SHOCK) && time > from + long -> begin(time, Look.BRIGHT, 2f)
            !led && time > next && time > from + long - .3 -> {
                val some = if (thinking) THINKING else if (listening) LISTENING else if (speaking) { if (glad) CHEERFUL else SPEAKING } else if (glad) GLAD else RESTING
                var which = some[random.nextInt(some.size)]; if (which == look) which = some[(some.indexOf(which) + 1) % some.size]
                if (asked) { asked = false; which = SHOWN[random.nextInt(SHOWN.size)].let { if (it == look) Look.SHY else it } }
                // The first thing she does is smile.
                if (from < 0) which = if (thinking) Look.PUZZLED else Look.SMILE
                begin(time, which, 2.4f + random.nextFloat() * 1.8f)
                // At rest her hands join about every second look.
                if (!thinking && !listening && !speaking && !touch && random.nextFloat() < .5f) { hands = WITH[which]?.let { it[random.nextInt(it.size)] }; if (hands != null) long += 1.4f }
            }
        }
        shown = null
        // Often one look melts into the next: that one begins before this one has gone, brows first, so no empty face lies between them.
        if (began) next = time + long + if (random.nextFloat() < .72f) -.3 else .6 + random.nextDouble() * 2.2
        heard = listening; thought = thinking; touched = touch
        since = (time - from).toFloat()
        phase = if (long > 0f) ((time - from) / long).toFloat() else 1f
        for (i in much.indices) { val to = if (free && i == look.ordinal && phase < 1f) 1f else 0f; much[i] += (to - much[i]) * (1 - exp(-(if (to > much[i]) 5.5f else 2.6f) * dt)) }
    }
    private companion object {
        val WITH = mapOf(Look.SHY to listOf(Hold.CHEEKS, Hold.CHEEK, Hold.COVER), Look.NERVOUS to listOf(Hold.FISTS, Hold.COVER), Look.YAWN to listOf(Hold.YAWN), Look.GRIT to listOf(Hold.FISTS), Look.LAUGH to listOf(Hold.MOUTH), Look.BRIGHT to listOf(Hold.CHEEKS), Look.CURIOUS to listOf(Hold.CHIN), Look.TENDER to listOf(Hold.HEART, Hold.CHEEK),
            Look.TEASE to listOf(Hold.CHIN, Hold.HIPS), Look.POUT to listOf(Hold.FOLDED, Hold.HIPS), Look.SLY to listOf(Hold.CHIN, Hold.FOLDED), Look.GLANCE to listOf(Hold.FOLDED, Hold.CHIN), Look.MUSE to listOf(Hold.CHIN))
        val SHOWN = listOf(Look.SHY, Look.LAUGH, Look.WINK, Look.TEASE, Look.POUT, Look.NERVOUS, Look.BRIGHT, Look.GRIT, Look.SLY, Look.GLANCE, Look.GRIN, Look.OOPS)
        val THINKING = listOf(Look.PUZZLED, Look.CURIOUS, Look.MUSE, Look.GLANCE)
        val RESTING = listOf(Look.SMILE, Look.CURIOUS, Look.TENDER, Look.BRIGHT, Look.SHY, Look.SMILE, Look.TEASE, Look.TENDER, Look.CURIOUS, Look.WINK, Look.BRIGHT, Look.POUT, Look.SMILE, Look.NERVOUS, Look.TENDER, Look.YAWN, Look.BRIGHT, Look.GRIT, Look.SLY, Look.SMILE, Look.GLANCE, Look.GRIN, Look.MUSE)
        val GLAD = listOf(Look.BRIGHT, Look.LAUGH, Look.SMILE, Look.WINK, Look.TEASE, Look.COSY, Look.SLY, Look.GRIN)
        val CHEERFUL = listOf(Look.SMILE, Look.BRIGHT, Look.WINK, Look.CURIOUS)
        val TOUCHED = listOf(Look.BRIGHT, Look.SHY, Look.LAUGH, Look.WINK, Look.WOW, Look.POUT, Look.TEASE, Look.NERVOUS, Look.GRIT, Look.SHOCK, Look.COSY, Look.OOPS)
        val LISTENING = listOf(Look.SMILE, Look.CURIOUS, Look.TENDER)
        val SPEAKING = listOf(Look.SMILE, Look.BRIGHT, Look.CURIOUS, Look.GLANCE)
    }
}
