package my.aksara.nativeapp.feature.sara

/** How the fingers of a hand are held. */
internal enum class Fingers { PLAIN, INDEX, WIDE, SIGN, CLAW }
/** What her face does as a count arrives. */
internal enum class Flash { NONE, WINK, LAUGH, SHUT }

/** One arm in one count: nine turns as in [SaraDance], and how far the hand is closed. */
internal class Hand(val at: FloatArray, val grip: Float = -.08f, val fingers: Fingers = Fingers.PLAIN)

/**
 * One count of a phrase, [beats] long. Her arms arrive on its first beat. [lead] is the arm of the side that leads, and the
 * turn and tilt of her head are towards that side.
 */
internal class Count(val beats: Int, val lead: Hand, val other: Hand, val step: Steps, val nod: Float = 0f, val turn: Float = 0f, val tilt: Float = 0f, val flash: Flash = Flash.NONE)

/**
 * Four or eight beats in which arms, steps, head and face belong together, as a dancer learns them. [twice]: danced once more
 * with the other side. [roomy]: only for the picture that shows all of her. [part]: 1 for a chorus, -1 for a verse, 0 for both.
 * [next]: what always follows, so that a few of them make a routine.
 */
internal class Phrase(val name: String, val kinds: Set<Dance>, val twice: Boolean, val roomy: Boolean, val part: Int, val counts: List<Count>, val next: String? = null, val opens: Boolean = true) {
    val round = counts.sumOf { it.beats }; val beats = round * (if (twice) 2 else 1)
    val reach get() = SaraPhrases.REACH.getValue(name)
    /** The beat on which each count arrives. */
    val at = IntArray(counts.size).also { var sum = 0; for (i in counts.indices) { it[i] = sum; sum += counts[i].beats } }
}

internal object SaraPhrases {
        // Solved on her own skeleton like the places in SaraDance.
        val EAR = floatArrayOf(-.80f, .51f, -1.21f, -.47f, 1.61f, -.20f, .46f, -.62f, .34f)
        val CHEEK_FAN = floatArrayOf(-.60f, -.18f, -.28f, -.17f, 2.07f, .08f, .74f, -.64f, -.24f)
        val SALUTE = floatArrayOf(-.53f, .37f, -1.35f, -.12f, 1.70f, -.42f, -.24f, .33f, .11f)
        val OUT_LOW = floatArrayOf(-.09f, .12f, -.83f, .09f, .14f, .13f, .08f, -.36f, -.26f)
        val OVER_LOW = floatArrayOf(-.56f, .38f, 0f, .56f, .99f, .25f, .95f, .26f, -.02f)
        val SIGN_UP = floatArrayOf(-.65f, .12f, -.53f, -.47f, 1.76f, -.06f, .72f, -.16f, -.11f)
        val SIGN_IN = floatArrayOf(-.37f, 0f, -.27f, -.38f, 1.77f, .67f, 1.10f, -.42f, -.60f)
        val PUNCH = floatArrayOf(-.59f, .82f, -.30f, .03f, .54f, -.23f, .63f, -.18f, .20f)
        val DIAG = floatArrayOf(-.55f, .51f, -1.42f, -.38f, .32f, -.40f, -.18f, -.22f, -.04f)
        val ALONG = floatArrayOf(-.92f, .77f, -.08f, .15f, 1.51f, .07f, .23f, -.03f, .08f)
        val EYE_IN = floatArrayOf(-.22f, .90f, -1.15f, .27f, 1.76f, -1.03f, -1.10f, -.66f, .60f)
        val EYE_OUT = floatArrayOf(-.24f, .60f, -1.11f, -.07f, 1.67f, -.97f, -1.10f, -.34f, .60f)
        val PUSH = floatArrayOf(-.57f, 1.04f, -.30f, -.28f, .71f, -.37f, 1.03f, -.43f, -.61f)
        val ASIDE_NEAR = floatArrayOf(-.38f, -.09f, -.35f, -.17f, 1.41f, -.18f, 1.10f, -.28f, -.60f)
        val ASIDE_OVER = floatArrayOf(-.61f, .51f, -.02f, .10f, 1.31f, .41f, 1.10f, -.63f, -.61f)
        val FACE_X = floatArrayOf(-.75f, .61f, .01f, .06f, 1.73f, -.16f, -1.10f, .18f, .23f)
        val FACE_X2 = floatArrayOf(-.77f, .44f, .05f, .06f, 1.91f, -.01f, -1.10f, .11f, .10f)
        val SHH = floatArrayOf(-.46f, .28f, -.05f, .21f, 1.94f, -.05f, -.13f, .40f, -.31f)
        val TWINE_A = floatArrayOf(-.34f, -.08f, -.38f, -.18f, 1.50f, -.07f, .93f, .57f, -.39f)
        val TWINE_B = floatArrayOf(.03f, .48f, -.30f, -.28f, 1.39f, -.66f, -1.10f, -.04f, -.60f)
        val CHEST_WAVE = floatArrayOf(-.37f, .49f, -.35f, .03f, 1.50f, .21f, .50f, .35f, .18f)
        val BOW_FACE = floatArrayOf(-1.00f, .63f, -1.26f, -.26f, 1.27f, -.03f, -.65f, .54f, .60f)
        val RING_TOP = floatArrayOf(-.75f, .54f, -.85f, -.25f, 1.28f, -.12f, .62f, -.30f, -.29f)
        val RING_OUT = floatArrayOf(-.41f, .14f, -.63f, -.04f, 1.08f, -.59f, .20f, -.10f, -.47f)
        val SMALL_BOW = floatArrayOf(.05f, .45f, -.38f, .34f, 1.46f, .01f, -.39f, -.04f, .60f)

    private fun h(at: FloatArray, grip: Float = -.08f, fingers: Fingers = Fingers.PLAIN) = Hand(at, grip, fingers)
    private val hip = h(SaraDance.HIP); private val low = h(SaraDance.LOW); private val fist = h(SaraDance.FIST, .6f)
    private val earOpen = h(EAR, -.05f); private val earShut = h(EAR, .62f); private val fan = h(CHEEK_FAN, -.12f, Fingers.WIDE)
    private val rollUp = h(SaraDance.STACK_HIGH, .5f); private val rollDown = h(SaraDance.STACK_LOW, .5f)
    private val soft = setOf(Dance.SOFT); private val groove = setOf(Dance.GROOVE); private val lively = setOf(Dance.LIVELY); private val heavy = setOf(Dance.HEAVY)

    val all: List<Phrase> = listOf(
        // Paws at her ears that open and close, up and down on her toes.
        Phrase("telinga", lively + groove, true, false, 0, listOf(Count(1, earOpen, earOpen, Steps.TIPTOE, tilt = .10f), Count(1, earShut, earShut, Steps.TIPTOE, tilt = .10f, nod = .04f),
            Count(1, earOpen, earOpen, Steps.TIPTOE, tilt = -.10f), Count(1, earShut, earShut, Steps.TIPTOE, tilt = -.10f, nod = .04f, flash = Flash.SHUT))),
        // One arm winds round over her head while the other comes up behind it.
        Phrase("lilit", groove + lively + heavy, true, false, 0, listOf(Count(2, h(SaraDance.NAPE_HAND), h(CHEST_WAVE), Steps.SWAY, tilt = .08f), Count(2, h(SaraDance.ARCH_HIGH), h(SaraDance.HEART), Steps.SWAY, tilt = -.10f))),
        // Both hands spread beside her face, a salute, and a wink with a heel up behind her.
        Phrase("tabik", lively + groove, false, false, 0, listOf(Count(1, fan, fan, Steps.POP, tilt = .14f), Count(1, fan, fan, Steps.POP, tilt = -.14f), Count(1, fan, fan, Steps.POP, tilt = .14f), Count(1, fan, fan, Steps.POP, tilt = -.14f),
            Count(2, h(SALUTE), hip, Steps.HEEL, tilt = .06f), Count(2, h(SALUTE), hip, Steps.FLICK, tilt = .15f, flash = Flash.WINK))),
        // Small bounces with a hand at the chin while the other arm swings.
        Phrase("dagu", groove + soft, true, false, -1, listOf(Count(1, h(SaraDance.CHIN_HAND, .3f), h(SaraDance.RUN_AHEAD, .3f), Steps.BOUNCE, tilt = .07f), Count(1, h(SaraDance.CHIN_HAND, .3f), h(SaraDance.RUN_BEHIND, .3f), Steps.BOUNCE, tilt = .04f),
            Count(1, h(SaraDance.CHIN_HAND, .3f), h(SaraDance.RUN_AHEAD, .3f), Steps.BOUNCE, tilt = .07f), Count(1, h(SaraDance.CHIN_HAND, .3f), h(SaraDance.RUN_BEHIND, .3f), Steps.BOUNCE, tilt = .04f))),
        // A leg and both arms sweep to one side and to the other; an arm goes straight up, an elbow behind her head.
        Phrase("sapuan", lively + groove, false, true, 0, listOf(Count(1, h(OUT_LOW), h(OVER_LOW), Steps.SWEEP, turn = .14f, tilt = -.08f), Count(1, hip, hip, Steps.SWEEP), Count(1, h(OVER_LOW), h(OUT_LOW), Steps.SWEEP, turn = -.14f, tilt = .08f), Count(1, hip, hip, Steps.SWEEP),
            Count(1, h(SaraDance.SKY_HIGH, .55f, Fingers.INDEX), low, Steps.POP, nod = -.05f), Count(1, h(SaraDance.NAPE_HAND), hip, Steps.POP, tilt = .10f), Count(1, low, h(SaraDance.SKY_HIGH, .55f, Fingers.INDEX), Steps.POP, nod = -.05f), Count(1, hip, h(SaraDance.NAPE_HAND), Steps.POP, tilt = -.10f, flash = Flash.SHUT))),
        // Thumb and finger make signs at one side and the other, and the fists roll round each other.
        Phrase("isyarat", lively + groove, false, false, 0, listOf(Count(2, h(SIGN_UP, .6f, Fingers.SIGN), h(SIGN_IN, .6f, Fingers.SIGN), Steps.TOUCH, tilt = -.10f), Count(2, h(SIGN_IN, .6f, Fingers.SIGN), h(SIGN_UP, .6f, Fingers.SIGN), Steps.TOUCH, tilt = .10f, flash = Flash.WINK),
            Count(1, rollUp, rollDown, Steps.TWIST), Count(1, rollDown, rollUp, Steps.TWIST), Count(1, rollUp, rollDown, Steps.TWIST), Count(1, rollDown, rollUp, Steps.TWIST))),
        // Fists to the person, one after the other, and then one arm far up with the other pointing along it.
        Phrase("anak panah", lively + heavy, false, true, 0, listOf(Count(1, h(PUNCH, .75f), fist, Steps.STOMP), Count(1, fist, h(PUNCH, .75f), Steps.STOMP), Count(1, h(PUNCH, .75f), fist, Steps.STOMP), Count(1, fist, fist, Steps.STOMP),
            Count(2, h(DIAG, .5f, Fingers.INDEX), h(ALONG, .5f, Fingers.INDEX), Steps.LUNGE, turn = .12f, tilt = -.06f), Count(2, h(ALONG, .5f, Fingers.INDEX), h(DIAG, .5f, Fingers.INDEX), Steps.SWAY, turn = -.12f, tilt = .06f, flash = Flash.LAUGH))),
        // A finger sweeps past her eyes; then knees and heels, arms open above her.
        Phrase("sapu mata", heavy + groove + lively, false, false, 0, listOf(Count(2, h(EYE_IN, .5f, Fingers.SIGN), hip, Steps.LUNGE, turn = -.06f), Count(2, h(EYE_OUT, .5f, Fingers.SIGN), hip, Steps.LUNGE, turn = .08f, tilt = .06f, flash = Flash.WINK),
            Count(1, h(SaraDance.UP_IN), h(SaraDance.UP_IN), Steps.PRANCE, nod = -.03f), Count(1, h(SaraDance.UP_OUT, fingers = Fingers.WIDE), h(SaraDance.UP_OUT, fingers = Fingers.WIDE), Steps.PRANCE), Count(1, h(SaraDance.UP_IN), h(SaraDance.UP_IN), Steps.PRANCE, nod = -.03f), Count(1, h(SaraDance.UP_OUT, fingers = Fingers.WIDE), h(SaraDance.UP_OUT, fingers = Fingers.WIDE), Steps.PRANCE, flash = Flash.LAUGH))),
        // Palms out to both sides while she rocks from heels to toes, and signs to one side.
        Phrase("timbang", groove + lively, false, false, -1, listOf(Count(1, h(SaraDance.OPEN_HIGH, -.12f, Fingers.WIDE), h(SaraDance.OPEN_LOW), Steps.ROCK, tilt = .07f), Count(1, h(SaraDance.OPEN_LOW), h(SaraDance.OPEN_HIGH, -.12f, Fingers.WIDE), Steps.ROCK, tilt = -.07f), Count(1, h(SaraDance.OPEN_HIGH, -.12f, Fingers.WIDE), h(SaraDance.OPEN_LOW), Steps.ROCK, tilt = .07f), Count(1, h(SaraDance.OPEN_LOW), h(SaraDance.OPEN_HIGH, -.12f, Fingers.WIDE), Steps.ROCK, tilt = -.07f),
            Count(2, h(SIGN_UP, .55f, Fingers.INDEX), h(ALONG, .55f, Fingers.INDEX), Steps.LUNGE, turn = .10f, tilt = -.05f), Count(2, h(SIGN_UP, .1f), hip, Steps.LUNGE, turn = .05f, tilt = .08f))),
        // Claws that come nearer; then a hand draws a round and opens its palm.
        Phrase("cakar", heavy + groove + lively, false, false, 0, listOf(Count(1, h(SaraDance.PAW_BACK, .25f, Fingers.CLAW), h(SaraDance.PAW_BACK, .25f, Fingers.CLAW), Steps.POP, tilt = .08f), Count(1, h(SaraDance.PAW_OUT, .1f, Fingers.CLAW), h(SaraDance.PAW_BACK, .25f, Fingers.CLAW), Steps.POP, nod = .05f, tilt = .08f), Count(1, h(SaraDance.PAW_BACK, .25f, Fingers.CLAW), h(SaraDance.PAW_OUT, .1f, Fingers.CLAW), Steps.POP, nod = .05f, tilt = -.08f), Count(1, h(SaraDance.PAW_OUT, .1f, Fingers.CLAW), h(SaraDance.PAW_OUT, .1f, Fingers.CLAW), Steps.POP, flash = Flash.LAUGH),
            Count(1, h(RING_TOP), hip, Steps.LUNGE, turn = .05f), Count(1, h(SaraDance.OPEN_HIGH), hip, Steps.LUNGE, turn = .10f), Count(1, h(SaraDance.SCALE_LOW), hip, Steps.LUNGE, turn = .08f), Count(1, h(SaraActs.WELL, -.1f, Fingers.WIDE), hip, Steps.LUNGE, tilt = .08f))),
        // A palm to the person, both palms aside with her face turned away, and hands crossed before it that open to a look.
        Phrase("tolak", heavy + groove, false, false, 0, listOf(Count(2, h(PUSH, -.1f, Fingers.WIDE), hip, Steps.STOMP, nod = .04f), Count(2, h(ASIDE_NEAR), h(ASIDE_OVER), Steps.CROSS, turn = -.20f, tilt = .08f, flash = Flash.SHUT),
            Count(2, h(FACE_X), h(FACE_X2), Steps.CROSS, nod = .08f), Count(2, fan, fan, Steps.POP, nod = -.04f, flash = Flash.WINK))),
        // Arms open low, together at her heart, a hand before her mouth, and a finger at her lips.
        Phrase("rahsia", groove + soft, false, false, -1, listOf(Count(2, h(SaraDance.OPEN_LOW), h(SaraDance.OPEN_LOW), Steps.TOUCH), Count(2, h(SaraDance.CROSS_OUTER), h(SaraDance.CROSS_INNER), Steps.SWAY, nod = .07f, flash = Flash.SHUT),
            Count(2, h(SaraDance.MOUTH_HAND, -.02f), low, Steps.SHY, tilt = .08f, flash = Flash.WINK), Count(2, h(SHH, .55f, Fingers.INDEX), low, Steps.SHY, tilt = -.08f))),
        // Slow and courtly: wrists that turn, a wave before her chest, palms to one side.
        Phrase("selendang", soft, false, false, 0, listOf(Count(2, h(TWINE_A), low, Steps.SWAY, tilt = .07f), Count(2, h(TWINE_B), low, Steps.SWAY, turn = .08f, tilt = .05f), Count(2, h(CHEST_WAVE), h(SaraDance.SCALE_LOW), Steps.SWAY, turn = -.06f, tilt = -.06f), Count(2, h(ASIDE_NEAR), h(ASIDE_OVER), Steps.GIVE, turn = .12f, tilt = .06f))),
        Phrase("bingkai", soft, false, false, 0, listOf(Count(2, h(BOW_FACE), h(SaraDance.UNDER), Steps.CROSS, tilt = -.10f), Count(2, h(TWINE_A), h(SaraDance.HEART), Steps.CROSS, tilt = .07f, flash = Flash.SHUT), Count(1, rollUp, rollDown, Steps.SWAY), Count(1, rollDown, rollUp, Steps.SWAY), Count(1, rollUp, rollDown, Steps.SWAY), Count(1, h(SaraDance.HEART), h(SaraDance.HEART), Steps.SWAY, nod = .05f))),
        // A whole routine: each of the four follows the one before.
        Phrase("persembahan 1", lively + heavy, false, true, 1, listOf(Count(2, h(SaraDance.SPAN_LEVEL), h(SaraDance.SPAN_LEVEL), Steps.STRIDE, nod = -.05f, flash = Flash.LAUGH), Count(2, h(SaraDance.NAPE_HAND), h(SaraDance.HEART), Steps.CROSS, turn = -.10f, tilt = .08f),
            Count(1, h(EAR, .5f), h(OUT_LOW), Steps.STRIDE, tilt = -.08f), Count(1, h(EAR, .5f), h(EAR, .5f), Steps.STRIDE), Count(1, h(OUT_LOW), h(EAR, .5f), Steps.STRIDE, tilt = .08f), Count(1, h(EAR, .5f), h(EAR, .5f), Steps.STRIDE)), "persembahan 2"),
        Phrase("persembahan 2", lively + heavy, false, true, 1, listOf(Count(2, h(SaraDance.SKY_HIGH, .5f, Fingers.INDEX), h(OUT_LOW), Steps.TIPTOE, nod = -.07f), Count(2, h(SMALL_BOW), h(OUT_LOW), Steps.HEEL, nod = .16f, flash = Flash.SHUT),
            Count(1, fist, h(OUT_LOW), Steps.MARCH, tilt = .06f), Count(1, h(SaraDance.FOLDED), h(OUT_LOW), Steps.MARCH), Count(1, h(OUT_LOW), fist, Steps.MARCH, tilt = -.06f), Count(1, h(OUT_LOW), h(SaraDance.FOLDED), Steps.MARCH)), "persembahan 3", opens = false),
        Phrase("persembahan 3", lively + heavy, false, true, 1, listOf(Count(2, h(RING_OUT, -.1f, Fingers.WIDE), h(ASIDE_OVER, -.1f, Fingers.WIDE), Steps.TOUCH, turn = .12f), Count(2, h(ASIDE_OVER, -.1f, Fingers.WIDE), h(RING_OUT, -.1f, Fingers.WIDE), Steps.TOUCH, turn = -.12f),
            Count(1, h(SaraDance.UP_IN, -.1f, Fingers.WIDE), h(SaraDance.UP_OUT, -.1f, Fingers.WIDE), Steps.POP, tilt = .09f), Count(1, h(SaraDance.UP_OUT, -.1f, Fingers.WIDE), h(SaraDance.UP_IN, -.1f, Fingers.WIDE), Steps.POP, tilt = -.09f, flash = Flash.LAUGH), Count(1, h(SaraDance.UP_IN, -.1f, Fingers.WIDE), h(SaraDance.UP_OUT, -.1f, Fingers.WIDE), Steps.POP, tilt = .09f), Count(1, h(SaraDance.UP_OUT, -.1f, Fingers.WIDE), h(SaraDance.UP_IN, -.1f, Fingers.WIDE), Steps.POP, tilt = -.09f)), "persembahan 4", opens = false),
        Phrase("persembahan 4", lively + heavy, false, true, 1, listOf(Count(2, h(SaraDance.CROSS_OUTER), h(SaraDance.CROSS_INNER), Steps.POP, nod = .07f), Count(2, h(OVER_LOW), h(OUT_LOW), Steps.SWEEP, turn = -.12f, tilt = .06f),
            Count(2, h(SaraDance.COVER, .05f), h(SaraDance.COVER, .05f), Steps.CROSS, nod = .07f, flash = Flash.SHUT), Count(2, h(SaraDance.OPEN_HIGH, -.12f, Fingers.WIDE), h(SaraDance.OPEN_HIGH, -.12f, Fingers.WIDE), Steps.LUNGE, nod = -.05f, tilt = .10f, flash = Flash.WINK)), opens = false)
    )
    val named = all.associateBy { it.name }
    /** How far to each side her hands come in each, as in [SaraDance.REACH]. */
    val REACH = mapOf("anak panah" to .69f, "bingkai" to .48f, "cakar" to .66f, "dagu" to .48f, "isyarat" to .56f, "lilit" to .44f, "persembahan 1" to .92f, "persembahan 2" to .88f, "persembahan 3" to .78f, "persembahan 4" to .75f, "rahsia" to .57f, "sapu mata" to .52f, "sapuan" to .65f, "selendang" to .60f, "tabik" to .47f, "telinga" to .47f, "timbang" to .55f, "tolak" to .54f)
}
