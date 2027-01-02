package my.aksara.nativeapp.feature.sara

import kotlin.math.*
import kotlin.random.Random

/**
 * One way the camera moves: where it begins and where it ends. Numbers are, in this order: round her to her left and how far
 * it looks down (radians), its slant, the lens (above 1 wider and nearer, she stays as large), how high the picture is against
 * the one that shows all of her, how far her eyes come down in it, to her left (metres), and how far to each side there is
 * room for her hands (metres). In a narrow picture that room decides how near it may come.
 */
internal enum class Take(val beats: Int, val from: FloatArray, val to: FloatArray) {
    /** Music, the whole of her: a slow half round, past in front. */
    ARC(12, floatArrayOf(-.61f, .05f, 0f, 1f, .95f, 0f, 0f, .71f), floatArrayOf(.61f, .09f, 0f, 1f, .94f, 0f, 0f, .71f)),
    /** From her waist up to her face. */
    RISE(10, floatArrayOf(.55f, .03f, 0f, 1.15f, .58f, -.05f, 0f, .42f), floatArrayOf(.22f, .03f, 0f, 1.3f, .47f, .05f, 0f, .37f)),
    /** From above and near down to the whole of her. */
    CRANE(10, floatArrayOf(-.50f, .27f, 0f, 1.15f, .60f, .05f, 0f, .52f), floatArrayOf(-.16f, .04f, 0f, 1f, .94f, 0f, 0f, .68f)),
    /** Sideways past her while she steps, from the knees up. */
    TRACK(10, floatArrayOf(-.48f, .05f, 0f, 1f, .70f, 0f, -.14f, .66f), floatArrayOf(.48f, .05f, 0f, 1f, .68f, 0f, .14f, .64f)),
    /** Nearer on a feeling, and out of it into a chorus. The lens goes the other way. */
    PUSH(8, floatArrayOf(.32f, .05f, 0f, .85f, .90f, 0f, 0f, .60f), floatArrayOf(.52f, .03f, .012f, 1.38f, .48f, .05f, 0f, .38f)),
    PULL(8, floatArrayOf(-.16f, .03f, 0f, 1.45f, .62f, .04f, 0f, .62f), floatArrayOf(-.61f, .10f, 0f, .90f, .97f, 0f, 0f, .84f)),
    /** From one side, and high, from the knees up. */
    SIDE(10, floatArrayOf(.61f, .10f, .014f, 1f, .68f, .01f, 0f, .54f), floatArrayOf(.40f, .18f, -.010f, 1.15f, .62f, .02f, 0f, .50f)),
    /** Against her own turn. */
    COUNTER(8, floatArrayOf(-.10f, .05f, 0f, 1f, .94f, 0f, 0f, .50f), floatArrayOf(-.61f, .09f, -.018f, 1f, .94f, 0f, 0f, .50f)),
    /** From her waist up, from one side of her face to the other. */
    GLIDE(8, floatArrayOf(.55f, .04f, 0f, 1.25f, .50f, .04f, 0f, .38f), floatArrayOf(-.38f, .05f, .010f, 1.2f, .52f, .04f, 0f, .38f)),
    /** Far back and high for arms that open wide, and round to her side. */
    WIDE(10, floatArrayOf(.24f, .16f, 0f, .95f, .97f, 0f, 0f, 1.06f), floatArrayOf(.61f, .06f, 0f, .95f, .95f, 0f, 0f, 1.06f)),
    /** In a verse she is near: round her with room for every arm, and nearer while her hands stay with her. */
    VERSE(12, floatArrayOf(-.43f, .02f, 0f, 1f, 1.27f, 0f, 0f, 1f), floatArrayOf(.43f, .05f, .008f, .95f, 1.25f, 0f, 0f, 1f)),
    VERSE_NEAR(10, floatArrayOf(.42f, .05f, -.008f, 1f, 1.10f, 0f, 0f, .50f), floatArrayOf(.16f, .02f, 0f, 1.2f, 1.02f, .02f, 0f, .50f)),
    VERSE_CLOSE(8, floatArrayOf(-.38f, .03f, 0f, 1.1f, 1f, .02f, 0f, .40f), floatArrayOf(.32f, .04f, .008f, 1.3f, .95f, .03f, 0f, .40f)),

    /** She talks: it drifts a little round her and nearer. */
    TALK_LEFT(14, floatArrayOf(-.04f, 0f, 0f, 1f, 1f, 0f, 0f, 1f), floatArrayOf(-.28f, .05f, .008f, 1.10f, .93f, .01f, 0f, 1f)),
    TALK_RIGHT(14, floatArrayOf(.04f, .01f, 0f, 1f, 1f, 0f, 0f, 1f), floatArrayOf(.28f, .03f, -.008f, 1.08f, .94f, .01f, 0f, 1f)),
    TALK_HIGH(12, floatArrayOf(.10f, .01f, 0f, 1f, .97f, 0f, 0f, 1f), floatArrayOf(-.08f, .11f, 0f, 1.15f, .95f, .01f, 0f, 1f)),

    /** Nobody speaks. Round her it goes as it always did; the rest is height and lens. */
    REST_HIGH(18, floatArrayOf(0f, .02f, 0f, 1f, 1f, 0f, 0f, 1f), floatArrayOf(0f, .15f, 0f, 1.1f, .92f, .01f, 0f, 1f)),
    REST_RISE(18, floatArrayOf(0f, .05f, 0f, 1.1f, .78f, -.05f, 0f, 1f), floatArrayOf(0f, .03f, 0f, 1.15f, .68f, .07f, 0f, 1f)),
    REST_OUT(18, floatArrayOf(0f, .09f, .008f, 1.1f, .88f, .02f, 0f, 1f), floatArrayOf(0f, .03f, 0f, .95f, 1.03f, 0f, 0f, 1f)),
    REST_SIDE(18, floatArrayOf(0f, .04f, 0f, 1f, .96f, 0f, -.14f, 1f), floatArrayOf(0f, .06f, 0f, 1f, .94f, 0f, .14f, 1f)),
    /** Over her shoulder while she looks back, and slanting while she peeps through her hands. */
    BACK(8, floatArrayOf(0f, .05f, 0f, 1.1f, .92f, 0f, 0f, 1f), floatArrayOf(.26f, .07f, .012f, 1.35f, .62f, .08f, 0f, 1f)),
    PEEP(5, floatArrayOf(0f, .01f, 0f, 1f, 1f, 0f, 0f, 1f), floatArrayOf(.06f, .03f, .055f, 1.2f, .92f, 0f, 0f, 1f)),
    /** As it stood before: straight, still, in front of her. */
    STILL(8, CALM, CALM);

    /** How far out the hands of a move may come that she dances in this take. */
    val fits = min(from[7], to[7]) - abs(to[6])
    val dances get() = ordinal <= VERSE_CLOSE.ordinal
    val near get() = this == VERSE || this == VERSE_NEAR || this == VERSE_CLOSE
}
private val CALM = floatArrayOf(0f, 0f, 0f, 1f, 1f, 0f, 0f, 1f)

/**
 * Chooses how the camera of [SaraActor] moves and carries it there softly: each take has a beginning, a way and an end, none
 * follows itself, and one goes over into the next without a cut. In a song they change on a bar or with the chorus. All of it
 * comes on top of the camera that shows all of her or only her face; without room for that it does nothing.
 */
internal class SaraDirector(private val random: Random) {
    var take = Take.STILL; private set
    private var next: Take? = null; private var before = Take.STILL
    private var along = 0f; private var long = 8f; private var way = 1f; private var bar = -1.0; private var chorus = false; private var told = false; private var time = 0.0
    private val now = CALM.copyOf(); private val speed = FloatArray(8); private val goal = CALM.copyOf()
    val round get() = now[0]; val tilt get() = now[1].coerceAtLeast(0f); val roll get() = now[2]; val lens get() = now[3]; val seen get() = now[4]; val drop get() = now[5]; val side get() = now[6]
    /** How much room there is for her hands now, and how far out the next move may bring them: what fits this take and the one after it. */
    val reach get() = now[7]
    var allows = 1f; private set

    /**
     * [beat] is the time of the dance, [rate] its beats a second. [whole]: all of her may be seen. [needs]: how far out the
     * hands of her move come. [turning]: which way she spins, or 0.
     */
    fun step(dt: Float, room: Boolean, still: Boolean, speaking: Boolean, song: Float, whole: Boolean, needs: Float, longs: Boolean, beat: Double, rate: Double, open: Boolean, feeling: Boolean, turning: Float, act: Act?, actSide: Float, kind: Dance) {
        time += dt; val dances = song > .5f
        val first = floor(beat / 4); val onBar = first != bar; bar = first
        val loud = dances && open && whole; val opens = loud && !chorus; chorus = loud
        val felt = feeling && !told; told = feeling
        val talks = take == Take.TALK_LEFT || take == Take.TALK_RIGHT || take == Take.TALK_HIGH
        val resting = take.ordinal in Take.REST_HIGH.ordinal..Take.REST_SIDE.ordinal
        // A lively song changes sooner, a soft one glides longer.
        val calm = when (kind) { Dance.SOFT -> 1.25f; Dance.GROOVE -> 1f; else -> .8f }
        least = if (kind == Dance.SOFT) .44f else .37f
        along += dt * (if (dances) rate.toFloat() / calm else 1f) / long
        when {
            !room || still && !speaking && !dances -> if (take != Take.STILL) begin(Take.STILL, 1f)
            dances -> when {
                turning != 0f && take != Take.COUNTER && whole -> begin(Take.COUNTER, turning)
                opens -> begin(Take.PULL, onward(Take.PULL))
                felt && whole && needs <= room(Take.PUSH) && take != Take.PUSH && along > .4f -> begin(Take.PUSH, onward(Take.PUSH))
                // Otherwise only on the first beat of a bar, when the last one has come to its end or no longer fits.
                onBar && (along > .92f || !take.dances || whole == take.near) -> song(some(whole), needs)
            }
            act == Act.SHOULDER && whole -> if (take != Take.BACK) begin(Take.BACK, actSide)
            act == Act.PEEK -> if (take != Take.PEEP) begin(Take.PEEP, actSide)
            speaking -> if (!talks || along > 1.15f) pick(TALK)
            whole -> if (!resting || along > 1.1f) pick(REST)
            // It comes to her face, or she is small again: straight, and the face in the middle.
            take != Take.STILL -> begin(Take.STILL, 1f)
        }
        if (dances && take.dances && next == null && along > .5f) next = if (longs && whole && time - used[Take.WIDE.ordinal] > 50) Take.WIDE else old(some(whole).filter { it != take && it != before })
        allows = if (!dances || !take.dances) 1f else min(min(now[7] + speed[7] * .6f - abs(now[6]), max(room(take), take.to[7] - abs(take.to[6]))), next?.takeIf { take != Take.WIDE }?.let(::room) ?: 2f).coerceAtLeast(least)
        // How fast it follows. What it is behind by, it sets out earlier. Somebody who speaks to her has it back in front sooner.
        val w = if (take == Take.STILL) 1.9f else if (dances) (when (kind) { Dance.SOFT -> 1.9f; Dance.GROOVE -> 2.3f; else -> 2.7f }) else .9f
        val lead = if (dances) (1.6f / w + .25f) * rate.toFloat() / calm / long else 0f
        val p = (along + lead).coerceIn(0f, 1f).let { it * it * (3 - 2 * it) }; val soft = if (dances) 1 - exp(-4f * dt) else 1f
        for (i in now.indices) {
            var to = take.from[i] + (take.to[i] - take.from[i]) * p
            if (i == 0 || i == 2 || i == 6) to *= way
            if (i == 7 && dances) to = max(max(to, needs), least + .02f); if (i == 4 && dances && take.near) to = max(to, min(1.3f, needs * 2.1f))
            // A breath of the hand that holds it, in a dance only.
            if (dances && whole) when (i) { 0 -> to += .010f * sin(time * .83).toFloat(); 1 -> to += .005f * sin(time * 1.07 + 1).toFloat(); 2 -> to += .003f * sin(time * .71 + 2).toFloat() }
            // Round her never faster than twenty-odd degrees a second, or somebody grows dizzy.
            val goes = (to - goal[i]) * soft; goal[i] += if (i == 0 && dances) goes.coerceIn(-.44f * dt, .44f * dt) else goes
            // Critically damped: it sets out and arrives softly.
            val e = exp(-w * dt); val d = now[i] - goal[i]; val c = speed[i] + w * d
            now[i] = goal[i] + (d + c * dt) * e; speed[i] = (speed[i] - w * c * dt) * e
        }
    }
    /** Most of what she dances softly needs a little more room than the nearest takes have: there they stay that much farther. */
    private var least = .37f
    private fun room(take: Take) = max(take.fits, least)
    private fun some(whole: Boolean) = if (whole) SONG else NEAR
    /** The one that was meant to come, if her hands have room in it, or another that has it. */
    private fun song(all: Array<Take>, needs: Float) {
        val meant = next?.takeIf { it in all && it != take && room(it) >= needs }
        val one = meant ?: all.filter { it != take && room(it) >= needs }.ifEmpty { all.filter { it != take }.sortedBy { -it.fits }.take(2) }.let(::old)
        begin(one, onward(one))
    }
    /** One of two, whichever has not been seen for longer, so that every take has its turn. */
    private fun old(some: List<Take>): Take { val a = some[random.nextInt(some.size)]; val b = some[random.nextInt(some.size)]; return if (used[a.ordinal] <= used[b.ordinal]) a else b }
    private val used = DoubleArray(Take.entries.size) { -1e9 }
    /** It goes on from the side on which it is, rather than across to the other one first. */
    private fun onward(take: Take) = if (take.from[0] != 0f && abs(now[0]) > .08f) sign(now[0]) * sign(take.from[0]) else if (random.nextBoolean()) 1f else -1f
    private fun pick(some: Array<Take>) { var next = some[random.nextInt(some.size)]; while (next == take) next = some[random.nextInt(some.size)]; begin(next, onward(next)) }
    fun begin(next: Take, which: Float) { before = take; take = next; used[next.ordinal] = time; way = which; along = 0f; long = next.beats.toFloat(); this.next = null }

    private companion object {
        val SONG = arrayOf(Take.ARC, Take.RISE, Take.CRANE, Take.TRACK, Take.PUSH, Take.SIDE, Take.PULL, Take.GLIDE, Take.WIDE)
        val NEAR = arrayOf(Take.VERSE, Take.VERSE_NEAR, Take.VERSE_CLOSE)
        val TALK = arrayOf(Take.TALK_LEFT, Take.TALK_RIGHT, Take.TALK_HIGH)
        val REST = arrayOf(Take.REST_HIGH, Take.REST_RISE, Take.REST_OUT, Take.REST_SIDE)
    }
}
