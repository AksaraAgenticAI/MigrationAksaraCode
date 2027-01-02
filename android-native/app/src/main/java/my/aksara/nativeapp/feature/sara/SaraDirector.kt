package my.aksara.nativeapp.feature.sara

import kotlin.math.*
import kotlin.random.Random

/**
 * One way the camera moves: where it begins and where it ends. Numbers are, in this order: round her to her left and how far
 * it looks down (radians), its slant, the lens (above 1 wider and nearer, she stays as large), how much is seen against today's
 * picture, how far her eyes come down in the picture, and to her left (metres).
 */
internal enum class Take(val beats: Int, val from: FloatArray, val to: FloatArray) {
    /** Music, the whole of her: a slow half round, past in front. */
    ARC(16, floatArrayOf(-.56f, .05f, 0f, 1f, 1f, 0f, 0f), floatArrayOf(.56f, .09f, 0f, 1f, .96f, 0f, 0f)),
    /** From her waist up to her face. */
    RISE(12, floatArrayOf(.24f, .03f, 0f, 1.15f, .80f, -.08f, 0f), floatArrayOf(-.06f, .03f, 0f, 1.25f, .76f, .08f, 0f)),
    /** From above and near down to the whole of her. */
    CRANE(12, floatArrayOf(-.20f, .24f, 0f, 1.1f, .76f, .10f, 0f), floatArrayOf(.10f, .035f, 0f, 1f, 1f, 0f, 0f)),
    /** Sideways past her while she steps. */
    TRACK(12, floatArrayOf(-.16f, .04f, 0f, 1f, .94f, .01f, -.26f), floatArrayOf(.16f, .04f, 0f, 1f, .94f, .01f, .26f)),
    /** Nearer on a feeling, and out of it into a chorus. The lens goes the other way. */
    PUSH(8, floatArrayOf(.10f, .04f, 0f, .85f, .98f, 0f, 0f), floatArrayOf(.02f, .03f, .012f, 1.45f, .76f, .08f, 0f)),
    PULL(8, floatArrayOf(-.04f, .03f, 0f, 1.45f, .82f, .08f, 0f), floatArrayOf(-.30f, .07f, 0f, .90f, 1.04f, 0f, 0f)),
    /** From one side, and high. */
    SIDE(12, floatArrayOf(.58f, .10f, .014f, 1f, .96f, .01f, 0f), floatArrayOf(.34f, .16f, -.010f, 1.1f, .92f, .01f, 0f)),
    /** Against her own turn. */
    COUNTER(8, floatArrayOf(0f, .05f, 0f, 1f, 1f, 0f, 0f), floatArrayOf(-.60f, .08f, -.018f, 1f, 1f, 0f, 0f)),
    /** In a verse her arms fill the near picture: only a breath of a movement. */
    VERSE(16, floatArrayOf(-.06f, .01f, 0f, 1f, 1.04f, 0f, 0f), floatArrayOf(.07f, .04f, .008f, .95f, 1.10f, 0f, 0f)),
    VERSE_NEAR(16, floatArrayOf(.07f, .05f, -.008f, .95f, 1.11f, 0f, 0f), floatArrayOf(-.05f, .01f, 0f, 1f, 1.05f, 0f, 0f)),

    /** She talks: it drifts a little round her and nearer. */
    TALK_LEFT(14, floatArrayOf(-.04f, 0f, 0f, 1f, 1f, 0f, 0f), floatArrayOf(-.28f, .05f, .008f, 1.10f, .93f, .01f, 0f)),
    TALK_RIGHT(14, floatArrayOf(.04f, .01f, 0f, 1f, 1f, 0f, 0f), floatArrayOf(.28f, .03f, -.008f, 1.08f, .94f, .01f, 0f)),
    TALK_HIGH(12, floatArrayOf(.10f, .01f, 0f, 1f, .97f, 0f, 0f), floatArrayOf(-.08f, .11f, 0f, 1.15f, .95f, .01f, 0f)),

    /** Nobody speaks. Round her it goes as it always did; the rest is height and lens. */
    REST_HIGH(18, floatArrayOf(0f, .02f, 0f, 1f, 1f, 0f, 0f), floatArrayOf(0f, .15f, 0f, 1.1f, .92f, .01f, 0f)),
    REST_RISE(18, floatArrayOf(0f, .05f, 0f, 1.1f, .78f, -.05f, 0f), floatArrayOf(0f, .03f, 0f, 1.15f, .68f, .07f, 0f)),
    REST_OUT(18, floatArrayOf(0f, .09f, .008f, 1.1f, .88f, .02f, 0f), floatArrayOf(0f, .03f, 0f, .95f, 1.03f, 0f, 0f)),
    REST_SIDE(18, floatArrayOf(0f, .04f, 0f, 1f, .96f, 0f, -.14f), floatArrayOf(0f, .06f, 0f, 1f, .94f, 0f, .14f)),
    /** Over her shoulder while she looks back, and slanting while she peeps through her hands. */
    BACK(8, floatArrayOf(0f, .05f, 0f, 1.1f, .92f, 0f, 0f), floatArrayOf(.26f, .07f, .012f, 1.35f, .62f, .08f, 0f)),
    PEEP(5, floatArrayOf(0f, .01f, 0f, 1f, 1f, 0f, 0f), floatArrayOf(.06f, .03f, .055f, 1.2f, .92f, 0f, 0f)),
    /** As it stood before: straight, still, in front of her. */
    STILL(8, FloatArray(7) { if (it == 3 || it == 4) 1f else 0f }, FloatArray(7) { if (it == 3 || it == 4) 1f else 0f })
}

/**
 * Chooses how the camera of [SaraActor] moves and carries it there softly: each take has a beginning, a way and an end, none
 * follows itself, and one goes over into the next without a cut. In a song they change on a bar or with the chorus. All of it
 * comes on top of the camera that shows all of her or only her face; without room for that it does nothing.
 */
internal class SaraDirector(private val random: Random) {
    var take = Take.STILL; private set
    private var along = 0f; private var long = 8f; private var way = 1f; private var bar = -1.0; private var chorus = false; private var told = false; private var time = 0.0; private var fits = 1f
    private val now = FloatArray(7) { if (it == 3 || it == 4) 1f else 0f }; private val speed = FloatArray(7)
    val round get() = now[0]; val tilt get() = now[1].coerceAtLeast(0f); val roll get() = now[2]; val lens get() = now[3]; val seen get() = now[4]; val drop get() = now[5]; val side get() = now[6]

    /**
     * [beat] is the time of the dance, [rate] its beats a second. [song]: how far she is in the music. [wide]: how much of her
     * is seen, [broad]: her arms are far out and nothing may come nearer. [turning]: which way she spins, or 0.
     */
    fun step(dt: Float, room: Boolean, still: Boolean, speaking: Boolean, song: Float, wide: Float, whole: Boolean, broad: Boolean, beat: Double, rate: Double, open: Boolean, feeling: Boolean, turning: Float, act: Act?, actSide: Float) {
        time += dt; val dances = song > .5f
        along += dt * (if (dances) rate.toFloat() else 1f) / long
        val first = floor(beat / 4); val onBar = first != bar; bar = first
        val loud = dances && open && whole; val opens = loud && !chorus; chorus = loud
        val felt = feeling && !told; told = feeling
        val talks = take == Take.TALK_LEFT || take == Take.TALK_RIGHT || take == Take.TALK_HIGH
        val dancing = take.ordinal <= Take.VERSE_NEAR.ordinal; val resting = take.ordinal in Take.REST_HIGH.ordinal..Take.REST_SIDE.ordinal
        when {
            !room || still && !speaking && !dances -> if (take != Take.STILL) begin(Take.STILL, 1f)
            dances -> when {
                turning != 0f && take != Take.COUNTER && whole -> begin(Take.COUNTER, turning)
                opens -> begin(Take.PULL, side())
                felt && whole && !broad && take != Take.PUSH && along > .4f -> begin(Take.PUSH, side())
                // Otherwise only on the first beat of a bar, when the last one has come to its end or no longer fits.
                onBar && (along > .97f || !dancing || whole == (take == Take.VERSE || take == Take.VERSE_NEAR)) -> pick(if (!whole) NEAR else if (broad) BROAD else SONG)
            }
            act == Act.SHOULDER && whole -> if (take != Take.BACK) begin(Take.BACK, actSide)
            act == Act.PEEK -> if (take != Take.PEEP) begin(Take.PEEP, actSide)
            speaking -> if (!talks || along > 1.15f) pick(TALK)
            whole -> if (!resting || along > 1.1f) pick(REST)
            // It comes to her face, or she is small again: straight, and the face in the middle.
            take != Take.STILL -> begin(Take.STILL, 1f)
        }
        val p = along.coerceIn(0f, 1f).let { it * it * (3 - 2 * it) }
        // Arms that open far need the whole picture.
        fits += ((if (broad) 1f else 0f) - fits) * (1 - exp(-2.2f * dt))
        for (i in now.indices) {
            var to = take.from[i] + (take.to[i] - take.from[i]) * p
            if (i == 0 || i == 2 || i == 6) to *= way
            if (i == 4) to += (1f.coerceAtLeast(to) - to) * fits; if (i == 5) to *= 1 - fits
            // A breath of the hand that holds it, in a dance only.
            if (dances && whole) when (i) { 0 -> to += .010f * sin(time * .83).toFloat(); 1 -> to += .005f * sin(time * 1.07 + 1).toFloat(); 2 -> to += .003f * sin(time * .71 + 2).toFloat() }
            // Critically damped: it sets out and arrives softly, a little behind where it is wanted. Somebody who speaks to her has it back in front sooner.
            val w = if (take == Take.STILL) 1.9f else if (dances) 1.5f else .9f; val e = exp(-w * dt); val d = now[i] - to; val c = speed[i] + w * d
            now[i] = to + (d + c * dt) * e; speed[i] = (speed[i] - w * c * dt) * e
        }
    }
    private fun side() = if (random.nextBoolean()) 1f else -1f
    private fun pick(some: Array<Take>) { var next = some[random.nextInt(some.size)]; while (next == take) next = some[random.nextInt(some.size)]
        // It goes on from the side on which it is, rather than across to the other one first.
        begin(next, if (next.from[0] != 0f && abs(now[0]) > .08f) sign(now[0]) * sign(next.from[0]) else side()) }
    fun begin(next: Take, which: Float) { take = next; way = which; along = 0f; long = next.beats.toFloat() }

    private companion object {
        val SONG = arrayOf(Take.ARC, Take.RISE, Take.CRANE, Take.TRACK, Take.PUSH, Take.SIDE, Take.PULL)
        val BROAD = arrayOf(Take.ARC, Take.CRANE, Take.TRACK, Take.SIDE)
        val NEAR = arrayOf(Take.VERSE, Take.VERSE_NEAR)
        val TALK = arrayOf(Take.TALK_LEFT, Take.TALK_RIGHT, Take.TALK_HIGH)
        val REST = arrayOf(Take.REST_HIGH, Take.REST_RISE, Take.REST_OUT, Take.REST_SIDE)
    }
}
