package my.aksara.nativeapp.feature.sara

import kotlin.math.*

/** What her feet do to a move of the dance. */
internal enum class Steps { HOME, SWAY, POP, TOUCH, VINE, BOUNCE, TIPTOE, MARCH, KICK, HEEL, CROSS, LUNGE, FLICK, STOMP, HOP, GIVE, TWIST, SHY, STRIDE, SWING, TURN, WALK, SWEEP, ROCK, PRANCE, LED, BEND }

/** Where her arms are in a stance: loose, one hand on the hip that carries her, both, joined before or behind her, or one that holds the other elbow. */
internal enum class Arms { LOOSE, HIP, HIPS, LAP, BEHIND, ACROSS }

/**
 * How she stands while no song moves her. Each foot has four numbers, first the one that carries her and then the free
 * one: outward from the middle, ahead, toes outward, heel up. [lean] is how much of her is on the first, [dip] how far
 * her knees give, and [hip] how much her hips show it.
 */
internal enum class Stance(val lean: Float, val dip: Float, val hip: Float, vararg val at: Float) {
    EVEN(0f, .002f, 0f, .05f, 0f, 0f, 0f, .05f, 0f, 0f, 0f),
    /** One leg carries her and the other rests, its knee loose and its toes turned out. */
    REST(.95f, .030f, 1f, .045f, 0f, .08f, 0f, .135f, .07f, .55f, .12f),
    TOE(.95f, .028f, .9f, .040f, 0f, .05f, 0f, .095f, -.11f, .32f, .70f),
    CROSS(.95f, .014f, .6f, -.01f, 0f, .12f, 0f, -.095f, .115f, -.12f, .60f),
    WIDE(.45f, .012f, .6f, .125f, 0f, .32f, 0f, .125f, .02f, .36f, 0f),
    /** Small: knees and toes together. */
    CLOSE(.5f, .032f, .35f, .05f, 0f, -.26f, 0f, .06f, .02f, -.45f, .30f),
    BEHIND(.95f, .026f, .6f, .035f, 0f, .06f, 0f, .03f, -.15f, .05f, .75f),
    /** A step towards somebody, and one away. */
    AHEAD(-.3f, .012f, .4f, .05f, -.05f, .18f, .20f, .06f, .14f, .08f, 0f),
    BACK(.5f, .020f, .2f, .055f, -.12f, .12f, 0f, .07f, -.02f, .16f, 0f),
    /** Knees bent, to lean on them, and a bow with one foot behind the other. */
    STOOP(0f, .085f, 0f, .065f, 0f, .06f, 0f, .065f, 0f, .06f, 0f),
    CURTSY(.75f, .070f, .1f, .03f, .03f, .15f, 0f, -.02f, -.14f, .10f, .75f)
}

/**
 * Sara's feet. For every beat a step says where each foot is to be and which one carries her. A foot that stands does not
 * move: only one at a time leaves the floor, except in a hop, and it lands on the beat. So any step may follow any other.
 * Places are metres on the floor of an ordinary figure, from the spot between her feet: x to her left, z to the person.
 */
internal class SaraSteps {
    private class Foot(val s: Float) {
        /** x, z, turn, heel up (toes up below zero), height. */
        val from = floatArrayOf(s * HOME, 0f, 0f, 0f, 0f); val to = from.clone(); val now = from.clone()
        var start = 0f; var end = 1f; var arc = 0f
        val lands get() = from[4] > .01f && to[4] < .01f
        val rises get() = to[4] > .01f
        val goes get() = hypot(to[0] - from[0], to[1] - from[1]) > .02f
        fun stay() { from.copyInto(to); to[4] = 0f }
    }
    private val feet = arrayOf(Foot(1f), Foot(-1f))
    private val hipFrom = FloatArray(3); private val hipTo = FloatArray(3)
    private var begin = 0.0; private var end = 0.0; private var leap = 0f; private var before = 0f
    /** Where her hips are: to her left, forward, and up. */
    val hips = FloatArray(3)

    /** What she does when [Steps.HOME] leaves her alone: a stance, and the side that carries her in it. */
    var stance = Stance.EVEN; var way = 1f
    /** Where she is to stand at rest, in metres to her left, and where she stands now. Her dances are all about the middle. */
    var goal = 0f; /** She turns or walks without a song: her weight goes over one foot before the other leaves the floor. */
    var quiet = false; private var origin = 0f
    val roams get() = abs(goal - origin) > .01f
    /** How much she walks, 0 to 1, and which foot is in front: above zero the left one. */
    var pace = 0f; private set
    var stride = 0f; private set
    private var second = false
    /** At rest: both heels up, the free foot drawing on the floor with its toes, and its toes tapping. */
    var high = 0f; var swivel = 0f; var tap = 0f
    /** The free foot is to come down hard once. */
    var stamp = false
    /** Where a finger leads her, -1 to 1 to her left. */
    var led = 0f
    private var carry = 0f; private var sag = 0f; private var still = true; private var calm = 1f

    private val want = FloatArray(5); private var lean = 0f; private var dip = 0f
    private fun put(x: Float, z: Float = 0f, turn: Float = 0f, heel: Float = 0f, y: Float = 0f): Boolean { want[0] = x; want[1] = z; want[2] = turn; want[3] = heel; want[4] = y; return true }

    /** The place of the foot on side [s] at beat [k]; false: it stays where it is. [a] is the leading side and [g] how far she may travel. */
    private fun plan(kind: Steps, k: Int, s: Float, a: Float, g: Float): Boolean {
        val b = k and 3; val even = k and 1 == 0; val first = if (b < 2) 1f else -1f
        return when (kind) {
            Steps.HOME -> { lean = stance.lean * way; dip = stance.dip; val o = if (s == way) 0 else 4; put(s * stance.at[o], stance.at[o + 1], s * stance.at[o + 2], stance.at[o + 3]) }
            // The weight goes from foot to foot, and the free heel comes up.
            Steps.SWAY -> { lean = if (even) first else 0f; dip = .012f; put(s * .095f, turn = s * .15f, heel = if (lean == -s) .45f else 0f) }
            Steps.POP -> { lean = if (even) 1f else -1f; dip = .016f; put(s * .11f, turn = s * .2f, heel = if (lean == -s) .6f else 0f) }
            // A step to the side, and the other foot comes and touches.
            Steps.TOUCH -> { lean = first; dip = if (even) .03f else .01f; val w = .06f + .18f * g
                if (s == lean) put(s * w, turn = s * .15f) else if (even) false else put(lean * (w - .13f), .03f, s * .1f, .5f) }
            // To the side, behind, to the side, touch; and back again.
            Steps.VINE -> { val d = if (k and 7 < 4) 1f else -1f; val far = .18f * g; lean = if (b == 1) -d else d; dip = if (even) .024f else .012f
                if (s == d) when (b) { 0 -> put(d * .08f, turn = s * .15f); 2 -> put(d * (far + .1f), turn = s * .15f); else -> false }
                else when (b) { 1 -> put(d * .15f, -.12f, 0f, .3f); 3 -> put(d * (far - .04f), .03f, s * .1f, .5f); else -> false } }
            Steps.BOUNCE -> { lean = if (b == 0) .35f else if (b == 2) -.35f else 0f; dip = if (even) .055f else .012f; put(s * .13f, turn = s * .28f) }
            // On her toes and down again, knees together.
            Steps.TIPTOE -> { lean = 0f; dip = if (even) .03f else -.055f; put(s * .065f, turn = -s * .12f, heel = if (even) 0f else .55f) }
            // One knee up, then the other.
            Steps.MARCH -> { lean = if (even) 1f else -1f; dip = .012f; if (lean == -s) put(s * .07f, .05f, 0f, .4f, .12f) else put(s * .07f) }
            Steps.KICK -> { lean = first * (if (even) 1f else .6f); dip = if (even) .01f else .03f; if (even && first == -s) put(s * .06f, .25f, 0f, .5f, .07f) else put(s * .075f, turn = s * .1f) }
            Steps.HEEL -> { lean = if (even) first else 0f; dip = if (even) .035f else .01f; if (even && first == -s) put(s * .09f, .20f, s * .2f, -.42f) else put(s * .075f, turn = s * .1f) }
            // She stands on one leg with the other crossed before it, tapping.
            Steps.CROSS -> { lean = a * .9f; dip = .01f; if (s == a) put(a * .02f, turn = a * .15f) else put(a * .10f, .12f, -s * .15f, if (even) .4f else .75f) }
            // Wide, into the knee on the side that leads.
            Steps.LUNGE -> { lean = a * (if (even) .9f else .1f); dip = if (even) .055f else .015f; put(s * (.075f + .14f * g), turn = s * (if (s == a) .5f else .15f), heel = if (even && s != a) .3f else 0f) }
            Steps.FLICK -> { lean = first * (if (even) 1f else .5f); dip = if (even) .008f else .028f; if (even && first == -s) put(s * .07f, -.26f, 0f, 1f, .2f) else put(s * .065f) }
            // A knee up and the foot down hard.
            Steps.STOMP -> { lean = first * (if (even) 1f else -.35f); dip = if (even) .01f else .055f; if (even && first == -s) put(s * .09f, .04f, 0f, .3f, .12f) else put(s * .125f, turn = s * .25f) }
            Steps.HOP -> { lean = 0f; dip = .035f; put(s * (if (even) .065f + .085f * g else .055f), turn = s * (if (even) .25f else .05f)) }
            // A step to the person, and back.
            Steps.GIVE -> { lean = if (b < 2) a else -a; dip = if (even) .025f else .01f
                if (s == a) when (b) { 0 -> put(s * .07f, .19f, s * .1f); 3 -> put(s * .07f, .05f, 0f, .5f); else -> false }
                else when (b) { 1 -> put(s * .05f, .13f, 0f, .55f); 2 -> put(s * .075f, -.05f, s * .1f); else -> false } }
            // Both heels from side to side.
            Steps.TWIST -> { lean = if (even) .3f else -.3f; dip = .034f; put(s * .085f, turn = if (even) .42f else -.42f, heel = .22f) }
            // Toes inward, and one toe that draws on the floor.
            Steps.SHY -> { lean = -a * .7f; dip = .008f; if (s == a) put(s * .065f, .08f, -s * .2f + (if (even) .28f else -.28f), .6f) else put(s * .055f, turn = -s * .2f) }
            // Legs wide apart, and the whole of her from one side to the other.
            Steps.STRIDE -> { lean = first * (if (even) .8f else .45f); dip = if (even) .045f else .015f; put(s * (.08f + .20f * g), turn = s * .35f) }
            // A foot swings across before the other leg.
            Steps.SWING -> { lean = first * (if (even) 1f else .6f); dip = if (even) .01f else .03f; if (even && first == -s) put(-s * .07f, .22f, -s * .2f, .35f, .06f) else put(s * .075f, turn = s * .1f) }
            // A leg goes out to the side, low and straight, on the side that leads first, and the other one carries her.
            Steps.SWEEP -> { lean = -a * first * (if (even) 1f else .5f); dip = if (even) .02f else .04f; if (even && s == a * first) put(s * (.14f + .12f * g), .08f, s * .30f, -.30f, .035f) else if (even) false else put(s * .065f, turn = s * .12f) }
            // From her heels to her toes, and a little from foot to foot.
            Steps.ROCK -> { lean = .45f * first; dip = if (even) .022f else -.022f; put(s * .10f, turn = s * .2f, heel = if (even) 0f else .34f) }
            // A knee comes up before her, and the same heel behind her.
            Steps.PRANCE -> { lean = first; dip = .010f; if (s == -first) (if (even) put(s * .07f, .05f, 0f, .4f, .12f) else put(s * .065f, -.20f, 0f, .9f, .14f)) else if (even) put(s * .068f) else false }
            // After a finger: both feet go where it leads, a little at a time, and her weight is over the one that is ahead.
            Steps.LED -> { val x = (led * 5).roundToInt() / 5f; val to = if (led < 0f) -1f else 1f; lean = if (abs(x) > .15f) to * (if (even) .85f else .6f) else first * .5f; dip = if (even) .032f else .010f
                // The foot on the side of the finger goes first, the other one follows.
                if (even == (s == to)) put((.05f + .15f * g) * x + s * .085f, turn = s * .15f, heel = if (!even && abs(x) > .5f) .4f else 0f) else false }
            Steps.BEND -> { lean = 0f; dip = .075f; put((.04f + .13f * g) * led + s * .095f, .0f, s * .25f) }
            // One foot past the other when she goes the way she faces; otherwise one to the side and the other beside it.
            Steps.WALK -> { lean = 0f; dip = .010f; put(s * .038f, turn = s * .06f) }
            Steps.TURN -> { lean = 0f; dip = .012f; if (even == (s > 0)) put(s * .07f, turn = s * .1f) else false }
        }
    }

    /**
     * [step] is the time of the dance in beats, [kind] what she does from the next beat on. [spin] is how far she has turned,
     * [ahead] how far she will be in so many beats, and [wide] 1 when the whole of her is seen.
     */
    fun advance(step: Double, rate: Double, kind: Steps, a: Float, wide: Float, spin: Float, ahead: (Double) -> Float) {
        // A whole round done: the same place has a smaller number again.
        val jump = spin - before; before = spin
        if (abs(jump) > PI) { val back = if (jump > 0) 2 * PI.toFloat() else -2 * PI.toFloat(); feet.forEach { it.from[2] += back; it.to[2] += back; it.now[2] += back } }
        if (step >= end) next(step, rate, kind, a, .15f + .85f * wide, spin, ahead)
        val u = ((step - begin) / (end - begin)).toFloat().coerceIn(0f, 1f)
        val q = round(u); for (i in 0..2) hips[i] = hipFrom[i] + (hipTo[i] - hipFrom[i]) * q
        // Only the part of her that is seen decides how far her hips may go.
        for (f in feet) {
            val p = round((u - f.start) / (f.end - f.start)); val up = sin(PI.toFloat() * p)
            for (i in 0..4) f.now[i] = f.from[i] + (f.to[i] - f.from[i]) * p
            // In a turn a foot goes round close to the floor and its heel stays lower, so that no knee lifts the skirt while it swings.
            f.now[4] += up * f.arc; if (f.arc > 0 && leap == 0f) f.now[3] += up * (if (f.arc <= LOW) .05f else .22f)
            f.now[3] = f.now[3].coerceAtMost(1.2f - .96f * abs(sin(spin / 2)))
            // A foot that stands while she turns goes round on its ball as far as a leg cannot twist.
            f.now[2] = spin + (f.now[2] - spin).coerceIn(-.75f, .75f)
        }
        // Hips that go over to the other leg sink between the two.
        hips[2] -= sag * sin(PI.toFloat() * q); pace += ((if (kind == Steps.WALK) 1f else 0f) - pace) * .06f; stride = ((feet[0].now[0] - feet[1].now[0]) * sin(spin) + (feet[0].now[1] - feet[1].now[1]) * cos(spin)) / STRIDE; calm += ((if (still && kind == Steps.HOME) 1f else 0f) - calm) * .12f
        if (leap > 0f) hips[2] += leap * sin(PI.toFloat() * round((u - LEAP_FROM) / (LEAP_TO - LEAP_FROM)))
    }

    private fun next(step: Double, rate: Double, kind: Steps, a: Float, g: Float, spin: Float, ahead: (Double) -> Float) {
        begin = if (step - end > 1) floor(step) else end
        // Turning takes small steps, two to a beat unless the song is fast.
        // A foot that is still in the air from the last step, or a pace that is still that of a song, needs the whole beat.
        val length = if (kind == Steps.TURN && !quiet && rate < 2.6 && feet.none { it.now[4] > .01f } || kind == Steps.HOME && rate < 1.2) .5 else 1.0
        end = begin + length; while (end <= step) end += length
        // After half a beat of turning or standing the next step lands on a beat again, not for ever between two.
        if (length == 1.0 && !quiet && kind != Steps.HOME) { end = floor(end + .01); if (end - begin < .9 && (rate > 1.8 || feet.any { it.now[4] > .01f })) end += 1.0 }
        val k = if (length < 1) (end * 2).roundToInt() else end.roundToInt()
        hips.copyInto(hipFrom); val angle = ahead(end - step); val c = cos(angle); val n = sin(angle)
        // Which foot goes, and how far that takes her.
        val walks = kind == Steps.WALK; if (kind != Steps.HOME && kind != Steps.TURN && !walks) origin = 0f
        val far = goal - origin; val along = abs(n) > .7f; var goer = 0f; var load = 0f
        if (walks) { goer = if (along) (if (carry > 0f) -1f else 1f) else if (second) -sign(far) else sign(far)
            // The foot that she stands on cannot go: first her weight over the other one.
            val (l, r) = feet; val front = (l.now[0] - r.now[0]) * sign(far)
            // And in a walk it is always the foot behind that goes.
            if (abs(carry) < .3f || along && abs(front) > .05f && carry * front < 0f) { goer = 0f; load = if (front > 0f) 1f else -1f }
            else if (!along && goer * carry > 0f) { goer = 0f; load = -sign(carry) }
            else { if (along || !second) origin += far.coerceIn(-STRIDE / 2, STRIDE / 2); second = !along && !second } } else second = false
        for (f in feet) {
            f.now.copyInto(f.from); f.start = .25f; f.end = 1f; if (quiet && f.from[4] < .002f) f.from[4] = 0f
            if (walks && f.s != goer) { f.stay(); f.to[3] = if (along && roams) .38f else 0f; continue }
            if (plan(kind, k, f.s, a, g)) { f.to[0] = origin + c * want[0] + n * want[1]; f.to[1] = c * want[1] - n * want[0]; f.to[2] = angle + want[2]; f.to[3] = want[3]; f.to[4] = want[4]
                // A place as good as the one she stands on is no step.
                if (!f.goes && !f.rises && f.from[4] < .01f) { f.to[0] = f.from[0]; f.to[1] = f.from[1] } } else f.stay()
        }
        val (l, r) = feet; val rests = kind == Steps.HOME && l.from[4] < .01f && r.from[4] < .01f; sag = 0f; still = true
        leap = if (kind == Steps.HOP && l.from[4] < .01f && r.from[4] < .01f) HOP else 0f
        if (leap > 0f) for (f in feet) { f.start = LEAP_FROM; f.end = LEAP_TO; f.arc = leap } else if (rests) rest(l, r) else {
            // One foot comes down before the other goes up; two that would both leave the floor go one after the other.
            val busy = feet.all { it.goes || it.rises || it.lands }
            if (busy) when {
                l.lands != r.lands -> { val (down, up) = if (l.lands) l to r else r to l; down.start = 0f; down.end = .48f; up.start = .48f; lean = down.s * .9f }
                else -> { val stays = if (l.rises != r.rises) (if (l.rises) l else r) else if (lean * l.s > 0) r else l
                    // The one that carries her weight takes its place first.
                    stays.stay(); lean = stays.s * .8f }
            }
            for (f in feet) f.arc = if (f.goes && !f.rises && !f.lands) (.02f + .16f * hypot(f.to[0] - f.from[0], f.to[1] - f.from[1])).coerceAtMost(if (kind == Steps.TURN && !quiet) LOW else .07f) else 0f
        }
        if (kind == Steps.TURN && quiet) { val stays = if (l.goes == r.goes) null else if (l.goes) r else l; if (stays != null) { lean = stays.s * .9f; for (f in feet) if (f !== stays) f.start = .42f } }
        // Her hips go over the foot that carries her.
        val on = if (lean > 0) l else r; val much = abs(lean) * (if (rests) (if (still) .92f else 1.03f) else .8f); val air = l.rises != r.rises; val down = if (l.rises) r else l
        val on1 = if (load != 0f) .9f else .68f
        for (i in 0..1) { val mid = if (air) (down.to[i] * .7f + on.to[i] * .3f) else (l.to[i] + r.to[i]) / 2; val o = if (i == 0) origin else 0f; 
            // In a walk she is already on her way over the foot that comes down: it carries her next.
            hipTo[i] = if (walks) (if (goer == l.s || load > 0f) l.to[i] * on1 + r.to[i] * (1 - on1) else r.to[i] * on1 + l.to[i] * (1 - on1)) else o + (mid + (on.to[i] - mid) * much - o) * (if (rests) 1f else if (i == 0) .42f + .58f * ((g - .15f) / .85f) else .8f) }
        hipTo[2] = -dip; if (rests && abs(lean - carry) > .5f) sag = .007f
        carry = if (walks) (if (goer == 0f) load else goer) else lean
        if (walks) { sag = -.010f; for (f in feet) if (f.arc > 0f) { f.arc = .035f; f.start = .2f } }
    }
    /** At rest a foot is free to go only when the other one carries her: first her weight, then the step. */
    private fun rest(l: Foot, r: Foot) {
        for (f in feet) f.arc = 0f
        fun off(f: Foot) = f.goes || abs(f.to[2] - f.from[2]) > .1f
        val moves = (if (off(l) && off(r)) (if (carry > 0) r else l) else if (off(l)) l else if (off(r)) r else null) ?: (if (stamp && abs(lean) > .6f) (if (lean > 0) r else l) else null)
        if (moves == null) { for (f in feet) for (i in 0..2) f.to[i] = f.from[i]; stamp = false; return }
        still = false; val stays = if (moves === l) r else l; val ready = carry * stays.s > .6f; lean = stays.s * .95f
        stays.stay(); stays.to[3] = 0f
        if (!ready) { val heel = moves.from[3]; moves.stay(); moves.to[3] = heel; return }
        if (off(moves)) moves.arc = (.014f + .14f * hypot(moves.to[0] - moves.from[0], moves.to[1] - moves.from[1])).coerceAtMost(.05f)
        else { moves.arc = .055f; moves.end = .8f; stamp = false }
    }
    private fun round(x: Float) = x.coerceIn(0f, 1f).let { it * it * it * (it * (it * 6 - 15) + 10) }

    /** Lays feet and hips on a pose. [rest] is the weight while she only stands: above zero on her left leg. */
    fun lay(pose: VrmPose, rest: Float) {
        pose.stand = 1f
        for ((i, f) in feet.withIndex()) {
            val o = i * 5; val t = f.now[2]
            // The pose tells how far a foot is from where the model has it.
            pose.feet[o] = f.now[0] - cos(t) * f.s * HOME; pose.feet[o + 1] = f.now[4]; pose.feet[o + 2] = f.now[1] + sin(t) * f.s * HOME
            val free = (-f.s * rest).coerceIn(0f, 1f); pose.feet[o + 3] = f.now[3] + .3f * free * free * (3 - 2 * free) + .42f * high * (1 - f.now[3].coerceIn(0f, 1f)); pose.feet[o + 4] = t
            // The free foot plays: it turns round its own toes, which stay where they are.
            if (f.s == -way && calm > .01f) { val d = swivel * calm; pose.feet[o + 4] = t + d; pose.feet[o + 3] += .35f * abs(d).coerceAtMost(.3f) - tap * calm * (1 - f.now[3].coerceIn(0f, 1f))
                pose.feet[o] += (sin(t) - sin(t + d)) * BALL; pose.feet[o + 2] += (cos(t) - cos(t + d)) * BALL
                // The pose counts from the place of the model, which turns with the foot.
                pose.feet[o] += (cos(t) - cos(t + d)) * f.s * HOME; pose.feet[o + 2] += (sin(t + d) - sin(t)) * f.s * HOME }
        }
        pose.shift += hips[0]; pose.ahead += hips[1]; pose.rise += hips[2] + .040f * high
    }
    private companion object { const val STRIDE = .24f; const val LOW = .010f; const val HOME = .05f; const val BALL = .11f; const val HOP = .05f; const val LEAP_FROM = .3f; const val LEAP_TO = .95f }
}
