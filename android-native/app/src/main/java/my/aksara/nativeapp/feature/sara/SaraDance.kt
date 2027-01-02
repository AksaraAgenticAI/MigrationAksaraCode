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
    /** The song in stretches of nine seconds, measured against its own quiet and loud ones; empty when they are all alike. */
    private val stretches = if (loud.size < 40) FloatArray(0) else {
        val all = FloatArray(loud.size) { s -> var sum = 0f; for (k in s - 3..s + 5) sum += loud[k.coerceIn(0, loud.lastIndex)]; sum / 9 }
        val order = all.sortedArray(); val low = order[order.size * 3 / 10]; val high = order[order.size * 8 / 10]
        if (high - low < .04f) FloatArray(0) else FloatArray(all.size) { ((all[it] - low) / (high - low)).coerceIn(0f, 1f) }
    }
    /** 0 in a verse and 1 in a chorus; NaN when the song does not tell them apart and after the part that was read. */
    fun lift(ms: Long): Float {
        val t = (ms / 1000f).coerceAtLeast(0f)
        if (t >= stretches.size) return Float.NaN
        val last = stretches.lastIndex; val i = t.toInt(); val a = stretches[i]; val b = stretches[minOf(i + 1, last)]
        return a + (b - a) * (t - i)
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
 * Sara's dancing. It has its own clock that follows the beat of the song without ever jumping, and moves that last one to
 * three bars and melt into one another. A move is a place for the arms and hands plus what the beat does to them; the back,
 * shoulders and head share the beat in a wave from the hips up. What comes next, which side leads and how large it is are
 * chosen anew every time, a longer move changes sides half way, and a chorus opens with something large: arms up or a turn.
 * Every move has steps of its own, which [SaraSteps] puts on the floor.
 * Her face belongs to the dance: what the song and the move ask of it stands in [joy] and the values after it.
 */
internal class SaraDance(seed: Int) {
    private val random = Random(seed xor 7_741)
    /** Beats she has danced; its rate bends towards the song's. */
    private var step = 0.0; private var rate = 1 / 1.3; private var time = 0.0
    private var told = Double.NaN
    /** Two steps to a weight, so that a move neither starts nor ends at once. */
    private val coming = FloatArray(MOVES); private val weight = FloatArray(MOVES); private var move = 0; private var until = 0.0
    private val lately = ArrayDeque<Int>()
    private var kind: Dance? = null
    /** How much of each move her right arm leads, 0 to 1, and when the other side takes over. */
    private val leading = FloatArray(MOVES) { 1f }; private val lead = FloatArray(MOVES) { 1f }; private val side = FloatArray(MOVES) { 1f }; private var swapAt = Double.MAX_VALUE
    /** How large this move is meant to be, and how large and strong it is now. */
    private var large = 1f; private var extent = 1f; private var power = 1f
    private val bend = FloatArray(30); private val thumb = FloatArray(2); private val spread = FloatArray(10)
    private val style = FloatArray(Dance.entries.size)

    /** 0 in a verse, 1 in a chorus. */
    private var lift = .5f; private var quiet = true; private var grand = false
    /** A turn: when it began, which way, how long it takes, and for one that shows her back how long she stays there. */
    private var turnAt = Double.NaN; private var turnWay = 1f; private var turnTime = 2f; private var back = 0f; private var turnedAt = -60.0
    private var spin = 0f; private var over = 0f
    /** A move that is danced half sideways. */
    private var facing = 0f; private var facingSpeed = 0f; private var facingWay = 1f
    /** At rest: how far she is to stand turned away, and how far she is. */
    var aside = 0f
    val turned get() = facing
    private var winkAt = Double.NaN; private var wowAt = -9.0; private var laughAt = -9.0; private var shutTo = 0f

    /** Her feet, in a song and out of one. */
    val feet = SaraSteps(); private var steps = Steps.HOME
    /** How far her arms are out of the smaller picture. */
    val outside get() = weight[WINGS] + weight[WING] + weight[ARCH] + (if (phrase?.roomy == true && present > .1f) weight[PHRASE] else 0f)
    /** How far to each side the hands of what she dances now come (metres), and how far the camera lets the next move bring them. */
    val outmost: Float get() { var most = 0f; for (i in weight.indices) if (weight[i] > .08f || i == move) most = max(most, if (i == PHRASE) spans else REACH[i]); return most }
    var within = 1f; private var spans = 0f
    private fun fits(i: Int) = REACH[i] <= within
    /** The song asks to see the whole of her: a chorus, or a turn. */
    val open get() = !quiet || !turnAt.isNaN()

    /** Her eyes want to be closed, 0 to 1. */
    var dreamy = 0f; private set
    /** What the song does to her face: gladness, sadness, a cool look, shyness, closed eyes that smile, a wink, surprise, a laugh, and the brows on the beat. */
    var joy = 0f; private set
    var sorrow = 0f; private set
    var cool = 0f; private set
    var shy = 0f; private set
    var shut = 0f; private set
    var wink = 0f; private set
    var wow = 0f; private set
    var laugh = 0f; private set
    var brows = 0f; private set
    /** The eye that winks is the one on the side of the leading hand. */
    val winksLeft get() = lead[move] < .5f
    /** How far she looks over her shoulder, and to which side. */
    val sidelong get() = over * turnWay
    /** She shows her back or is on the way: nobody can meet her eyes. */
    val away get() = abs(sin(spin / 2))

    /** For the camera: the time of the dance and its pace, and which way she turns right now. */
    val beat get() = step
    val pace get() = rate
    val turning get() = if (turnAt.isNaN()) 0f else turnWay

    private fun ease(now: Float, to: Float, r: Float, dt: Float) = now + (to - now) * (1 - exp(-r * dt))

    /**
     * [song] is the beat of the song now, or NaN. [much] is how far she is in the music at all. [part] is 0 in a verse and 1
     * in a chorus, or NaN. [feels] is the mood of the words. She starts no turn while [watching]: somebody touches her.
     * [wide] is 1 when the whole of her is seen, and then she takes more room; [far] is where the camera is going.
     */
    fun advance(dt: Float, much: Float, wanted: Dance, song: Double, strength: Float, part: Float = Float.NaN, feels: Mood = Mood.CALM, watching: Boolean = false, wide: Float = 0f, far: Boolean = false, toX: Float = 0f, toY: Float = 0f) {
        time += dt; present = much
        // The clock: as fast as the song, and pulled to it a little at a time. A new song or a jump only bends its pace.
        val goes = much < .1f && (aside != 0f || abs(facing) > .1f || feet.roams); feet.quiet = goes
        if (song.isNaN()) rate += ((if (goes) 1.9 else 1 / 1.3) - rate) * (1 - exp((if (goes) -5.0 else -1.2) * dt)) else if (!told.isNaN() && dt > 0) {
            val now = (song - told) / dt
            if (now in .3..4.0) rate += (now - rate) * (1 - exp(-2.5 * dt))
        }
        told = song
        var pull = 0.0
        if (!song.isNaN()) { var off = (song - step) % 4.0; if (off > 2) off -= 4.0; if (off < -2) off += 4.0; pull = (off * 1.6).coerceIn(-.45 * rate, .6 * rate) }
        step += dt * (rate + pull)
        // A song that does not tell its parts apart still comes and goes.
        lift = ease(lift, if (part.isNaN()) .5f - .5f * cos(step * PI / 32).toFloat() else part, .9f, dt)
        if (lift < .42f) quiet = true
        if (quiet && lift > .6f) { quiet = false; if (much > .6f) { grand = true; until = min(until, (floor(step / 4) + 1) * 4) } }
        if (much < .02f && weight.all { it < .01f }) { kind = null }
        room = wide; drag(dt, watching, toX, toY, much)
        // A turn is finished first: arms that open during one would leave the picture.
        val roomy = far && wide > .7f
        if (turnAt.isNaN() && (wanted != kind || step >= until || !far && (move in ROOMY || move == PHRASE && phrase!!.roomy))) choose(wanted, much > .8f && !watching, roomy)
        if (move == PHRASE && step < until && step >= phraseAt + phrase!!.beats * slower - max(1.02, early(phrase!!.counts.last().beats) * slower) && step < until - 2) follow(phrase!!, phraseAt + phrase!!.beats * slower)
        if (step >= swapAt) { side[move] = 1 - side[move]; swapAt = Double.MAX_VALUE }
        extent = ease(extent, large * (.94f + .12f * lift), .8f, dt); power = ease(power, strength, 1.1f, dt)
        for (i in weight.indices) {
            coming[i] = ease(coming[i], if (i == move) 1f else 0f, 3.8f, dt); weight[i] = ease(weight[i], coming[i], 3.8f, dt)
            leading[i] = ease(leading[i], side[i], 3.8f, dt); lead[i] = ease(lead[i], leading[i], 3.8f, dt)
        }
        for (d in Dance.entries) style[d.ordinal] = ease(style[d.ordinal], if (d == wanted) 1f else 0f, 1.1f, dt)
        turn(dt, watching, much); if (move == PHRASE || weight[PHRASE] > .004f) count(dt)
        val soon = { beats: Double -> facing + facingSpeed * .3f + (if (turnAt.isNaN()) 0f else turnWay * angle(time - turnAt + beats / rate)) }
        // Her feet turn her round. Away from a song she stands.
        val now = when { much < .6f -> if (!goes) Steps.HOME else if (feet.roams && abs(facing - aside) < .35f && (aside == 0f || abs(facing) > .9f)) Steps.WALK else if (abs(soon(1.0) - facing) > .12f) Steps.TURN else Steps.HOME; abs(soon(1.0) - spin - facing) > .12f -> Steps.TURN; move == TWIRL || move == BACK -> Steps.POP; move == LED -> leads(); else -> stepsNext() }
        // How long a step really takes: also while she catches up with the song.
        if (move == LED) feet.led = ledX
        // Where the camera is near she steps smaller, or she would dance out of the picture.
        val ground = if (much < .1f || move == LED) 1f else ((within - .28f) / .36f).coerceIn(.3f, 1f)
        feet.advance(step, rate + pull, now, if (now == Steps.LED) sign(ledX) else stepSide, wide * ground, spin + facing, soon)
        feel(dt, much, feels)
    }

    /** One of three, whichever she has not danced for longer: what only fits a far picture has its turn when there is one. */
    private fun old(some: List<Int>): Int { val a = some[random.nextInt(some.size)]; if (present < .1f) return a; var one = a; repeat(2) { val b = some[random.nextInt(some.size)]; if (cameAt[b] < cameAt[one]) one = b }; return one }
    /** She has not opened her arms as far as they go for a while and wants the room for it. */
    val longs get() = time - openedAt > 40
    private var openedAt = -20.0
    private val cameAt = DoubleArray(MOVES) { -1e9 }

    private fun choose(wanted: Dance, free: Boolean, roomy: Boolean) {
        // Arms held far out are only for the picture that shows all of her.
        val all = when (wanted) { Dance.SOFT -> SOFT; Dance.GROOVE -> GROOVE; Dance.LIVELY -> LIVELY; Dance.HEAVY -> HEAVY }.filter { (roomy || it !in ROOMY) && fits(it) }
        val turns = free && turnAt.isNaN() && time - turnedAt > (if (grand) 14 else 24)
        // Half of what she dances she has learned as a whole: a few phrases, none that she has danced lately.
        val often = if (present < .1f) .28f else if (within > .84f) .5f else .36f
        val known = if (weight[PHRASE] < .01f && (asked != null || random.nextFloat() < often)) learned(wanted, roomy) else null
        // A chorus opens with something large; at other times a turn is a surprise.
        val next = when {
            turns && asked == null && (grand && random.nextFloat() < .6f || random.nextFloat() < .22f) -> if (random.nextFloat() < (if (wanted == Dance.SOFT) .35f else .5f)) TWIRL else BACK
            known != null -> PHRASE
            grand && wanted != Dance.SOFT -> GRAND.filter { it != move && (roomy || it !in ROOMY) && fits(it) }.ifEmpty { all.filter { it != move } }.let(::old)
            // What needs much room has its turn while there is room.
            within > .96f && present > .1f && random.nextFloat() < .4f && all.any { REACH[it] > .84f && it != move } -> old(all.filter { REACH[it] > .84f && it != move })
            within > BIG && present > .1f && random.nextFloat() < .65f && all.any { REACH[it] > BIG && it != move && it !in lately } -> old(all.filter { REACH[it] > BIG && it != move && it !in lately })
            else -> all.filter { it != move && it !in lately }.ifEmpty { all.filter { it != move } }.let(::old)
        }
        lately += move; while (lately.size > 4) lately.removeFirst()
        if (grand) { wowAt = time; laughAt = time + .55 }
        grand = false; move = next; kind = wanted; cameAt[move] = time; if ((if (known != null && move == PHRASE) span(known) else REACH[move]) > .84f) openedAt = time
        // The leading hand of a move that still fades out stays what it was.
        if (weight[move] < .02f) { side[move] = if (random.nextBoolean()) 1f else 0f; leading[move] = side[move]; lead[move] = side[move] }
        val may = STEPS[move]; steps = may.filter { it != steps }.ifEmpty { may.toList() }.let { it[random.nextInt(it.size)] }
        large = .84f + random.nextFloat() * .34f
        // Changes fall on the start of a bar.
        val bars = when { move == BACK -> 3; move == TWIRL -> 1; move == MOUTH && rate < 1.7 -> 1; else -> if (random.nextFloat() < .4f) 1 else 2 }
        val start = floor(step / 4 + .25) * 4; until = start + bars * 4; if (until - step < 3) until += 4
        // What comes next sets out before the bar and is there when it begins.
        until -= AHEAD
        swapAt = if (move in TWO_SIDED && until - step > 7) start + 4 else Double.MAX_VALUE
        if (move == TWIRL || move == BACK) { turnAt = time + .5; turnWay = if (random.nextBoolean()) 1f else -1f; turnTime = (4 / rate).toFloat().coerceIn(1.9f, 2.8f); back = if (move == BACK) (6 / rate).toFloat().coerceIn(3f, 4.2f) else 0f }
        if (move == PHRASE) { after = null; slower = if (rate > (if (known!!.roomy) 1.95 else 2.05)) 2 else 1; phraseAt = -1e9; follow(known, start); var routine = false; var all = known.beats; var last: Phrase = known
            while (last.next != null) { last = SaraPhrases.named.getValue(last.next!!); all += last.beats; routine = true }
            // One that is no routine is mostly followed by another.
            if (!routine && all * slower < 16 && random.nextFloat() < .6f) learned(wanted, roomy)?.takeIf { it.next == null }?.let { after = it; spans = max(spans, span(it)); all += it.beats }
            until = start + all * slower - .6; swapAt = Double.MAX_VALUE }
        facingWay = if (random.nextBoolean()) 1f else -1f
        if (move == GUN || move == CHEEK) winkAt = time + 2 / rate
        shutTo = if (move == PHRASE) 0f else if (move == BOB || move == BOW || wanted != Dance.SOFT && lift > .5f && random.nextFloat() < .25f) 1f else 0f
    }

    /** The phrase she dances, from which beat on, and whether each count takes two beats because the song is quick. */
    var phrase: Phrase? = null; private set
    private var present = 0f; private var phraseAt = 0.0; private var slower = 1; private var after: Phrase? = null; private val danced = ArrayDeque<String>()
    /** The count her arms are on the way to or in, the places they come from, and where they are. */
    private var counted: Count? = null; private var countAt = 0.0; private var countFor = 1.0; private var countSide = 1f
    private val armFrom = FloatArray(26); private val armTo = FloatArray(26); private val armNow = FloatArray(26); private val shapes = FloatArray(10)
    /** To see one of them on purpose. */
    internal fun ask(name: String, side: Float) { asked = name; askedSide = side; until = 0.0 }
    private var asked: String? = null; private var askedSide = 1f

    private fun learned(wanted: Dance, roomy: Boolean): Phrase? {
        asked?.let { return SaraPhrases.named.getValue(it) }
        val some = SaraPhrases.all.filter { wanted in it.kinds && it.opens && (roomy || !it.roomy) && (it.part == 0 || it.part == (if (lift > .5f) 1 else -1)) }
        // What she danced last has to wait, as long as there is enough besides.
        val fresh = some.filter { span(it) <= within && it.name !in danced.takeLast(max(some.size / 2, min(some.size - 1, 4))) }
        val large = if (within > .84f && present > .1f && random.nextFloat() < .6f) fresh.filter { span(it) > BIG } else emptyList(); if (large.isNotEmpty()) return large[random.nextInt(large.size)]
        return if (fresh.isEmpty()) null else fresh[random.nextInt(fresh.size)]
    }
    /** How far out her hands come in a phrase and all that always follows it. */
    private fun span(p: Phrase): Float { var most = p.reach; var one = p; while (one.next != null) { one = SaraPhrases.named.getValue(one.next!!); most = max(most, one.reach) }; return most }
    private fun follow(last: Phrase, at: Double) {
        val now = if (phraseAt < -1e8) last else last.next?.let { SaraPhrases.named.getValue(it) } ?: after ?: last
        if (now === after) after = null
        lastBeats = last.counts.last().beats; phrase = now; spans = max(span(now), after?.let(::span) ?: 0f); phraseAt = at; danced += now.name; while (danced.size > 6) danced.removeFirst()
        side[PHRASE] = if (asked != null) (if (askedSide > 0) 1f else 0f) else if (now.opens) (if (random.nextBoolean()) 1f else 0f) else side[PHRASE]; leading[PHRASE] = side[PHRASE]; lead[PHRASE] = side[PHRASE]; asked = null
        if (weight[PHRASE] < .01f) counted = null
    }
    /** How long before its beat the next count sets out: a beat and a third at most, and not before the last one has arrived. */
    private fun early(before: Int) = min((.8 * rate / slower).coerceIn(.62, 1.3), before * .92)
    private var foundAt = 0.0; private var foundEarly = 1.0; private var mirrored = 1f; private var lastBeats = 2
    /** The count that holds [into] beats into the phrase, or that her arms are already on the way to. */
    private fun find(p: Phrase, into: Double, soon: Boolean): Count {
        var found = p.counts[0]; foundAt = 0.0; foundEarly = early(if (counted == null) 2 else lastBeats); mirrored = 1f
        for (round in 0 until (if (p.twice) 2 else 1)) for (i in p.counts.indices) {
            val beat = p.at[i] + round * p.round; val e = early(if (i > 0) p.counts[i - 1].beats else if (round > 0) p.counts.last().beats else lastBeats)
            if (beat > 0 && into >= beat - (if (soon) e else 0.0)) { found = p.counts[i]; foundAt = beat.toDouble(); foundEarly = e; mirrored = if (round == 0) 1f else -1f }
        }
        return found
    }
    /** Where her arms and head are in the phrase. They set out in time to arrive on the beat; from wherever they are, so nothing jumps. */
    private fun count(dt: Float) {
        val p = phrase ?: return; val c = find(p, (step - phraseAt) / slower, true); val s = (if (side[PHRASE] > .5f) 1f else -1f) * mirrored; val arrives = phraseAt + foundAt * slower
        if (counted == null || (c !== counted || arrives != countAt) && (arrives > countAt || countAt - step > 2.0 * slower)) {
            val first = counted == null; armNow.copyInto(armFrom); counted = c; countAt = arrives; countFor = foundEarly * slower; countSide = s
            // [armTo]: her left arm, her right arm, both grips, and her head: down, to her left, tilted to her right.
            for (k in 0..1) { val h = if ((k == 1) == s > 0) c.lead else c.other; h.at.copyInto(armTo, k * 9); armTo[18 + k] = h.grip }
            armTo[20] = c.nod; armTo[21] = -s * c.turn; armTo[22] = s * c.tilt; if (first) { armTo.copyInto(armFrom); armTo.copyInto(armNow) }
            when (c.flash) { Flash.WINK -> winkAt = time + (arrives - step) / rate; Flash.LAUGH -> laughAt = time + (arrives - step) / rate; Flash.SHUT -> if (time > shutAt) shutAt = time + (arrives - step) / rate + .7; Flash.NONE -> Unit }
        }
        // A little ahead of the beat, and then a soft hand on it all: a count that is cut short or a song that hurries gives no jolt.
        val f = smooth(((step + rate / SOFT_HAND - (countAt - countFor)) / countFor).toFloat()); for (i in armNow.indices) armNow[i] = ease(armNow[i], armFrom[i] + (armTo[i] - armFrom[i]) * f, SOFT_HAND, dt)
        for (k in 0..1) { val h = if ((k == 1) == countSide > 0) c.lead else c.other; for (shape in 0..4) shapes[k * 5 + shape] = ease(shapes[k * 5 + shape], if (h.fingers.ordinal == shape) 1f else 0f, 9f, dt) }
    }
    /** What her feet do on the beat that comes, and which side leads there: above zero her left. */
    private var stepSide = 1f
    private fun stepsNext(): Steps {
        stepSide = if (side[move] > .5f) -1f else 1f
        if (move != PHRASE) return steps
        val c = find(phrase!!, (floor(step + 1e-6) + 1 - phraseAt) / slower, false); stepSide *= mirrored
        return if (slower > 1 && c.step == Steps.SWEEP) Steps.TOUCH else c.step
    }

    /**
     * Somebody leads her: a finger drawn over her while the song plays. Arm, body and steps go along with it, up is a hop,
     * down bends her knees, and a circle turns her round. When the finger leaves she is back in the song on the next beat.
     */
    private var room = 0f; private val reach = FloatArray(9); private val other = FloatArray(9); private var fingerWas = false; private var wasX = 0f; private var wasY = 0f; private var drawn = 0f
    private var paceX = 0f; private var paceY = 0f; private var ledX = 0f; private var ledY = 0f; private var round = 0f
    private var upAt = -9.0; private var downAt = -9.0
    val led get() = weight[LED]
    val follows get() = move == LED
    private fun drag(dt: Float, touch: Boolean, x: Float, y: Float, much: Float) {
        if (!touch || much < .6f) {
            fingerWas = false; drawn = 0f; round = 0f; paceX = 0f; paceY = 0f
            if (move == LED) { until = 0.0 }; return
        }
        if (!fingerWas) { wasX = x; wasY = y; fingerWas = true; if (weight[LED] < .01f) { ledX = x; ledY = y } }
        val dx = x - wasX; val dy = y - wasY; wasX = x; wasY = y; drawn += abs(dx) + abs(dy)
        val oldX = paceX; val oldY = paceY; paceX = ease(paceX, dx / dt, 12f, dt); paceY = ease(paceY, dy / dt, 12f, dt)
        ledX = ease(ledX, x, 7f, dt); ledY = ease(ledY, y, 7f, dt)
        // A tap or a resting finger changes nothing.
        if (move != LED) { if (drawn > .18f && turnAt.isNaN()) { lately += move; while (lately.size > 4) lately.removeFirst(); move = LED; until = 1e12; swapAt = Double.MAX_VALUE; shutTo = 0f
            if (weight[LED] < .02f) { side[LED] = if (x > 0) 0f else 1f; leading[LED] = side[LED]; lead[LED] = side[LED] } } else return }
        if (ledX > .25f) side[LED] = 0f else if (ledX < -.25f) side[LED] = 1f
        if (paceY > 1.6f && paceY > 1.3f * abs(paceX)) upAt = time; if (paceY < -1.6f && -paceY > 1.3f * abs(paceX)) downAt = time
        // How far the way of the finger itself has gone round.
        val swift = hypot(paceX, paceY) * hypot(oldX, oldY)
        if (swift > .5f) round += atan2(oldX * paceY - oldY * paceX, oldX * paceX + oldY * paceY); round *= exp(-.55f * dt)
        if (abs(round) > 4.6f && turnAt.isNaN() && time - turnedAt > 1.2) { turnAt = time + .1; turnWay = sign(round); turnTime = 2.1f; back = 0f; round = 0f; laughAt = time + .6 }
    }
    private fun leads(): Steps = when { time - upAt < .45 -> Steps.HOP; time - downAt < .55 -> Steps.BEND; else -> Steps.LED }
    private var shutAt = -9.0

    /** All the way round, or half way, a while with her back to the person and a look over the shoulder, and on. */
    private fun turn(dt: Float, watching: Boolean, much: Float) {
        var look = 0f
        if (!turnAt.isNaN()) {
            val t = (time - turnAt).toFloat(); val whole = 2 * PI.toFloat()
            val angle = angle(time - turnAt)
            if (back > 0f) {
                val half = turnTime * .62f
                if (t > half + turnTime * .22f + .1f && t < half + back - .5f) look = 1f
                // She smiles at whoever is behind her.
                if (look > 0 && time - laughAt > 8) laughAt = time + .5
            }
            spin = turnWay * angle
            if (angle >= whole) { spin = 0f; turnAt = Double.NaN; turnedAt = time; if (random.nextFloat() < .6f) laughAt = time }
        }
        over = ease(over, look, 3.2f, dt)
        // Critically damped: neither starts nor stops with a jolt.
        val side = if (turnAt.isNaN() && !watching && (move == SIDE || move == RUN)) facingWay * .85f else if (much < .1f) aside else 0f
        val e = exp(-3.2f * dt); val d = facing - side; val c = facingSpeed + 3.2f * d
        facing = side + (d + c * dt) * e; facingSpeed = (facingSpeed - 3.2f * c * dt) * e
    }
    /** How far round she is, so many seconds after a turn began. */
    private fun angle(since: Double): Float {
        val t = since.toFloat(); val whole = 2 * PI.toFloat(); if (back == 0f) return whole * round(t / turnTime)
        val half = turnTime * .62f; return BACKWARD * round(t / half) + (whole - BACKWARD) * round((t - half - back) / (turnTime * .7f))
    }
    /** Starts and ends at rest, and without a jolt. */
    private fun round(x: Float) = x.coerceIn(0f, 1f).let { it * it * it * (it * (it * 6 - 15) + 10) }

    private fun feel(dt: Float, much: Float, feels: Mood) {
        val soft = style[0]; val groove = style[1]; val lively = style[2]; val heavy = style[3]
        fun at(i: Int) = weight[i]
        val sad = if (feels == Mood.SAD) soft + .4f * groove else 0f
        val glad = soft * (.14f + .30f * lift) + groove * (.30f + .42f * lift) + lively * (.50f + .45f * lift) + heavy * (.06f + .34f * lift) + (if (feels == Mood.HAPPY) .12f else 0f)
        joy = ease(joy, (glad * (1 - .85f * sad.coerceAtMost(1f)) + .25f * (at(BOB) + at(GUN) + at(CHEEK) + at(TWIRL)) - .3f * (at(FOLD) + at(MOUTH))).coerceIn(0f, 1f) * much, 1.6f, dt)
        sorrow = ease(sorrow, sad * (.72f - .25f * lift) * much, .9f, dt)
        cool = ease(cool, (heavy * (.75f - .45f * lift) + at(FOLD) * .7f + at(POINT) * .2f).coerceAtMost(1f) * much, 1.6f, dt)
        shy = ease(shy, at(MOUTH) * much, 3f, dt)
        shut = ease(shut, if (until - step < .8 || away > .4f) 0f else shutTo * (if (move == BOB || move == BOW) 1f else smooth(1.4f * sin((until - step) * PI / 8).toFloat())) * much, 7f, dt); shut = maxOf(shut, smoothPulse((time - shutAt + .7).toFloat(), .2f, .5f, .25f) * much * (1 - away))
        // The brows go up with the first beat of a bar and, less, with the third.
        brows = (hitOf(4.0) * .8f + hitOf(2.0) * .35f) * (.35f + .65f * lift) * (groove * .8f + lively + heavy * .5f) * much
        wow = smoothPulse((time - wowAt).toFloat(), .14f, .4f, .5f) * much; laugh = smoothPulse((time - laughAt).toFloat(), .2f, 1.1f, .6f) * much
        wink = 0f
        if (!winkAt.isNaN()) { val t = (time - winkAt).toFloat(); wink = smoothPulse(t, .1f, .55f, .2f) * much; if (t > .9f) winkAt = Double.NaN }
        // One eye cannot wink in the middle of a laugh: the laugh waits.
        laugh *= 1 - wink
        dreamy = soft * much * (1 - away) * (.35f + .65f * smooth(.05f + .95f * sin(step * PI / 12).toFloat()))
    }
    private fun smoothPulse(t: Float, up: Float, stay: Float, down: Float) = if (t < 0) 0f else smooth(t / up) * (1 - smooth((t - up - stay) / down))
    /** 1 on every [every]th beat, and short. */
    private fun hitOf(every: Double) = (.5 + .5 * cos(step * 2 * PI / every)).toFloat().let { val x = it * it; x * x * x }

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
        // Hips that are looked at do more: hands on them, arms folded, or her back to the person.
        val hips = 1 + .9f * (weight[HIPS] + weight[FOLD] + weight[BACK] + .5f * weight[GUN] + .5f * weight[CHIN])
        pose.add(Bone.HIPS, 0f, twist * .07f, side(0.0) * .075f * hips)
        pose.add(Bone.SPINE, hit(.08) * (low * .05f + quick * .018f), twist * .03f, -side(.1) * .045f * hips)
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
        // A turn goes through the whole figure. Her head stays with the person as long as it can and is back before the rest.
        pose.spin = spin + facing
        val late = (if (back == 0f) -.62f * sin(spin) else 0f) - facing * .85f * min(1f, much * 2) - over * turnWay * 1.4f
        pose.add(Bone.CHEST, 0f, late * .16f, 0f); pose.add(Bone.NECK, 0f, late * .38f, 0f); pose.add(Bone.HEAD, over * .05f, late * .46f, over * turnWay * .08f)
        pose.rise -= hit(.05) * (quick * .012f + low * .016f) + slow * .003f
    }
    /** Feet and hips; [rest] is the weight on her left leg (above zero) or her right one while she only stands. */
    fun stand(pose: VrmPose, rest: Float) = feet.lay(pose, rest)

    /** The fingers of a pose live on from frame to frame: what the dance laid on them last time is taken off first. */
    fun release(pose: VrmPose) {
        for (i in bend.indices) pose.fingerOffset[i] -= bend[i]
        for (i in thumb.indices) pose.thumbOpposition[i] -= thumb[i]
        for (i in spread.indices) pose.fingerSpread[i] -= spread[i]
        bend.fill(0f); thumb.fill(0f); spread.fill(0f)
    }

    /** Arms, hands and fingers over the way they hang. */
    fun arms(pose: VrmPose, much: Float) {
        for (i in weight.indices) for (s in SIDES) { val w = weight[i] * much * (if (s > 0) lead[i] else 1 - lead[i]); if (w > .004f) perform(i, w, pose, s) }
        for (i in bend.indices) pose.fingerOffset[i] += bend[i]
        for (i in thumb.indices) pose.thumbOpposition[i] += thumb[i]
        for (i in spread.indices) pose.fingerSpread[i] += spread[i]
    }

    /** One arm between two places, as far as [t] says. */
    private fun hold(pose: VrmPose, s: Float, w: Float, a: FloatArray, b: FloatArray = a, t: Float = 0f, grip: Float = -.08f) {
        fun of(i: Int) = a[i] + (b[i] - a[i]) * t
        arm(pose, s, w, of(0), of(1), of(2), of(3), of(4), of(5), of(6), of(7), of(8), grip)
    }
    /** The index finger straight while the others close. */
    private fun index(s: Float, w: Float) { val k = if (s < 0) 0 else 1; for (j in 0..2) bend[k * 15 + 3 + j] -= .85f * w; thumb[k] += .3f * w }
    /** Fingers wide apart. */
    private fun wide(s: Float, w: Float) { val k = if (s < 0) 0 else 1; for (d in 1..4) spread[k * 5 + d] += (d - 2.4f) * .11f * w }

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

    /** [a]: the side that leads. */
    private fun perform(which: Int, w: Float, pose: VrmPose, a: Float) {
        val b = -a; val p = power * extent; val m = p.coerceAtMost(1.1f)
        when (which) {
            // Arms hang and follow the body.
            0 -> for (s in SIDES) arm(pose, s, w * .5f, swing(.3, 2.0) * s * .10f, 0f, -.05f, -.12f, .25f, .02f, .02f, .12f, -.02f)
            // A hand on the chest that breathes with the song.
            1 -> { arm(pose, a, w, .14f, .3f + swing(.3, 2.0) * .04f, -.11f, .1f, 2.02f, -.3f, 0f, .1f, 0f, -.08f); ripple(pose, a, w, .05f, 4.0); arm(pose, b, w * .45f, 0f, .05f, -.06f, 0f, .3f, 0f) }
            // Both hands together, low in front.
            2 -> for (s in SIDES) arm(pose, s, w, -.05f, .54f, -.05f, -.12f, 1.2f, .05f, -.04f, .13f, swing(.4, 2.0) * s * .08f - .12f, .12f)
            // An open hand that rises and sinks over two bars, the other one answering.
            3 -> for (s in SIDES) { val up = .5f + .5f * swing(if (s == a) 0.0 else 4.0, 4.0); arm(pose, s, w, -.1f * up, .35f * up + .1f, -.12f * up, -.3f * up, .3f + 1.25f * up, -.1f * up, -.7f * up, 0f, swing(.6, 2.0) * .12f, -.12f); ripple(pose, s, w, .22f * up, 4.0) }
            // Snapping fingers beside the shoulder.
            4 -> { arm(pose, a, w, -.12f, .46f, -.16f + swing(.1) * .05f * p, -.18f + hit(0.0) * .14f * p, 1.62f, -.38f, .1f, -.16f, swing(.15) * .22f * p, .12f); snap(pose, a, w); arm(pose, b, w * .6f, swing(.2) * .12f, .1f, -.06f, -.1f, .6f, 0f) }
            // Both forearms up and from side to side.
            5 -> for (s in SIDES) { val g = swing(.1) * p; arm(pose, s, w, -.05f, .36f + s * g * .16f, -.12f - s * g * .05f, -.12f, 1.35f - s * g * .22f, -.22f, 0f, s * g * .25f, g * s * .16f, .18f); ripple(pose, s, w, .1f) }
            // A wave that runs from the shoulder into the fingers.
            6 -> { arm(pose, a, w, -.1f, .56f, -.36f + swing(0.0, 2.0) * .12f * p, 0f, .95f + swing(.5, 2.0) * .28f * p, -.25f + swing(.5, 2.0) * .2f * p, swing(.9, 2.0) * .35f * p, 0f, swing(.9, 2.0) * .38f * p, -.14f); ripple(pose, a, w, .4f, 2.0); arm(pose, b, w * .55f, 0f, .12f, -.06f, -.1f, .7f, 0f) }
            // Clapping on the beat.
            7 -> for (s in SIDES) { val open = (1 - hit(0.0)) * p; arm(pose, s, w, -.02f, .76f - open * .36f, .1f - open * .08f, -.37f, 1.47f - open * .2f, -.12f, .09f, -.35f + open * .3f, -.12f, -.18f) }
            // Both hands beside the head, bouncing.
            8 -> for (s in SIDES) { val g = hit(.1) * p; arm(pose, s, w, -.1f, .42f, -.34f - g * .1f, -.15f, 1.72f + swing(.2) * s * .08f, -.52f - g * .12f, .05f, -.1f, swing(.25) * .3f * p, -.1f); ripple(pose, s, w, .16f) }
            // One fist up, then the other.
            9 -> for (s in SIDES) { val up = (.5f + .5f * s * swing(0.0)) * p; arm(pose, s, w, -.1f, .48f, -.10f - up * .26f, -.1f, 1.72f - up * .1f, -.18f - up * .3f, 0f, 0f, 0f, .5f) }
            // Elbows bent, the whole top turning.
            10 -> { val g = swing(.05) * p; for (s in SIDES) arm(pose, s, w, .1f + s * g * .2f, .2f - s * g * .16f, -.14f, -.1f, 1.18f + s * g * .18f, 0f, 0f, 0f, 0f, .42f); pose.add(Bone.CHEST, 0f, g * .1f * w, 0f); pose.add(Bone.HEAD, 0f, -g * .06f * w, 0f) }
            // The hand talks along, chopping the beat.
            11 -> { val g = hit(.05) * p; arm(pose, a, w, -.05f - g * .1f, .52f, -.1f, -.3f + g * .3f, 1.35f - g * .16f, -.12f, g * .3f, .1f, 0f, -.02f); val k = if (a < 0) 0 else 1; for (d in 3..4) for (j in 0..2) bend[k * 15 + d * 3 + j] += .55f * w; arm(pose, b, w * .5f, 0f, .1f, -.08f, -.1f, .8f, 0f, 0f, 0f, 0f, .15f) }
            // Both palms press the beat down.
            12 -> for (s in SIDES) { val g = hit(0.0) * p; arm(pose, s, w, .02f + g * .05f, .48f, -.23f + g * .1f, .1f + g * .16f, 1.25f - g * .24f, -.1f + g * .1f, .26f, .18f, .12f, -.1f) }
            // Arms crossed low, leaning into it.
            13 -> { val g = hit(.1) * p; for (s in SIDES) if (s == a) arm(pose, s, w, -.02f, .62f, -.13f - g * .03f, -.1f, 1.72f, -.1f, .02f, .09f, -.12f, .14f) else arm(pose, s, w, .05f, .5f, .06f - g * .03f, -.1f, 1.72f, -.1f, 0f, .06f, -.05f, .14f); pose.add(Bone.SPINE, 0f, 0f, a * .05f * w); pose.add(Bone.HEAD, 0f, 0f, -a * .05f * w) }
            // Shoulders only, hands at the waist.
            14 -> { for (s in SIDES) { val g = swing(.05, .5) * s * p; arm(pose, s, w, .05f, .02f, -.37f, .01f, 1.7f, .67f, -.2f, -.05f, -.09f, .2f); pose.add(if (s < 0) Bone.LEFT_SHOULDER else Bone.RIGHT_SHOULDER, 0f, g * s * .05f * w, -s * g * .05f * w) } }
            // Hands on the hips, which do the dancing.
            HIPS -> for (s in SIDES) hold(pose, s, w, HIP)
            // A finger points past the person, drawn back and sent out again, the other hand on the hip.
            POINT -> { hold(pose, a, w, NEAR, FAR, (.5f + .5f * swing(.05, 2.0)) * m, .55f); index(a, w); hold(pose, b, w, HIP) }
            // A finger to the sky, the other palm low beside her.
            SKY -> { hold(pose, a, w, SKY_LOW, SKY_HIGH, (.35f + .65f * hit(0.0)) * m, .55f); index(a, w); hold(pose, b, w, LOW); pose.add(Bone.CHEST, 0f, 0f, a * .06f * w) }
            // Both hands at the cheek and a wink.
            CHEEK -> { for (s in SIDES) hold(pose, s, w, CHEEK_HAND, grip = .12f); pose.add(Bone.HEAD, 0f, 0f, a * (.1f + swing(.1) * .03f) * w) }
            // Small fists at the chest, from side to side with eyes that smile.
            BOB -> for (s in SIDES) { val g = swing(.1) * s * m; hold(pose, s, w, FIST, CHEEK_HAND, .18f + g * .18f, .62f) }
            // Open hands towards the person, one and then the other.
            PAWS -> for (s in SIDES) { hold(pose, s, w, PAW_BACK, PAW_OUT, (.5f + .5f * s * swing(.05)) * m, .1f); wide(s, w) }
            // Two palms weigh something, up and down against each other.
            SCALES -> for (s in SIDES) hold(pose, s, w, SCALE_LOW, SCALE_HIGH, (.5f + .5f * s * a * swing(.1, 2.0)) * m, -.05f)
            // Both hands up, swaying together.
            UP -> for (s in SIDES) { hold(pose, s, w, UP_OUT, UP_IN, .5f + .5f * s * swing(.1) * m); wide(s, w * .6f); ripple(pose, s, w, .1f) }
            // The forearms roll around each other.
            ROLL -> for (s in SIDES) { val t = (step * .5 + (if (s == a) 0.0 else .5)).let { it - floor(it) } * 4; val i = t.toInt().coerceIn(0, 3); val f = smooth((t - i).toFloat()); hold(pose, s, w * (1 - f), ROLLS[i], grip = .45f); hold(pose, s, w * f, ROLLS[(i + 1) % 4], grip = .45f) }
            // Shy: fingers before the mouth.
            MOUTH -> { hold(pose, a, w, MOUTH_HAND, grip = -.02f); hold(pose, b, w, LOW, SCALE_LOW, (.5f + .5f * swing(.2, 2.0)) * .5f); pose.add(Bone.HEAD, .05f * w, a * .05f * w, -a * .07f * w) }
            // From the heart to the person, over a bar.
            GIVE -> { val g = smooth(.5f - .6f * swing(0.0, 2.0)); hold(pose, a, w, HEART, GIVEN, g); hold(pose, b, w * .8f, LOW); ripple(pose, a, w * g, .12f, 4.0) }
            // The chin on a hand, that arm on the other.
            CHIN -> { hold(pose, a, w, CHIN_HAND, grip = .3f); hold(pose, b, w, UNDER, grip = .08f); pose.add(Bone.HEAD, 0f, 0f, a * .08f * w) }
            // Thumb and finger under the chin, and a wink.
            GUN -> { hold(pose, a, w, GUN_HAND, grip = .6f); index(a, w); hold(pose, b, w, HIP); pose.add(Bone.HEAD, -.03f * w, 0f, -a * .09f * w) }
            // A finger that keeps time, its elbow in the other hand.
            TICK -> { hold(pose, a, w, TICK_HAND, grip = .55f); index(a, w); val k = if (a < 0) Bone.LEFT_HAND else Bone.RIGHT_HAND; pose.add(k, 0f, 0f, a * swing(.1) * .24f * m * w); hold(pose, b, w, UNDER, grip = .08f) }
            FOLD -> for (s in SIDES) hold(pose, s, w, if (s == a) FOLDED else UNDER, grip = .1f)
            // Both palms open low at the sides, shaking a little.
            OPEN -> for (s in SIDES) { hold(pose, s, w, OPEN_LOW, OPEN_HIGH, (.4f + .6f * hit(.05)) * m, -.12f); wide(s, w); pose.add(if (s < 0) Bone.LEFT_HAND else Bone.RIGHT_HAND, 0f, 0f, s * swing(0.0, .5) * .08f * m * w) }
            // A hand through her hair, slowly.
            HAIR -> { hold(pose, a, w, HAIR_HIGH, HAIR_LOW, .5f - .5f * swing(.1, 4.0)); ripple(pose, a, w, .1f, 4.0); hold(pose, b, w * .7f, LOW); pose.add(Bone.HEAD, 0f, 0f, -a * .07f * w) }
            // Hands up and close: arms held out would leave the picture half way round.
            TWIRL -> for (s in SIDES) hold(pose, s, w, UP_OUT, FIST, .3f)
            BACK -> for (s in SIDES) hold(pose, s, w, HIP)
            // Arms out like wings, one rising while the other sinks.
            WINGS -> { for (s in SIDES) { hold(pose, s, w, SPAN_LEVEL, SPAN_HIGH, (.5f + .5f * s * swing(.1, 2.0)) * m, -.1f); ripple(pose, s, w, .12f, 2.0) }; pose.add(Bone.SPINE, 0f, 0f, -swing(.1, 2.0) * .05f * w) }
            // Hands behind her head, elbows wide.
            NAPE -> { for (s in SIDES) hold(pose, s, w, NAPE_HAND); pose.add(Bone.CHEST, -.03f * w, 0f, swing(.1, 2.0) * .07f * m * w) }
            // One arm in a bow over her head, and the whole side bends with it.
            ARCH -> { hold(pose, a, w, ARCH_HIGH); hold(pose, b, w, HIP); val t = -a * (.75f + .25f * swing(.1, 2.0)) * w
                pose.add(Bone.SPINE, 0f, 0f, -t * .13f); pose.add(Bone.CHEST, 0f, 0f, -t * .13f); pose.add(Bone.HEAD, 0f, 0f, -t * .1f) }
            // Wrists crossed before the chest.
            CROSSED -> { for (s in SIDES) { hold(pose, s, w, if (s == a) CROSS_OUTER else CROSS_INNER); wide(s, w); ripple(pose, s, w, .08f, 2.0) }; pose.add(Bone.HEAD, 0f, 0f, a * .07f * w) }
            // Forearms level, one over the other, changing places.
            STACK -> for (s in SIDES) hold(pose, s, w, STACK_LOW, STACK_HIGH, .5f + .5f * s * swing(.05, 1.0) * m.coerceAtMost(1f))
            // One forearm level under her chin, the other hand at the hip.
            SHELF -> { hold(pose, a, w, SHELF_HAND); hold(pose, b, w, HIP); ripple(pose, a, w, .12f, 2.0); pose.add(Bone.HEAD, 0f, 0f, a * (.07f + swing(.1) * .03f) * w) }
            // Bent far over to one side, hands together in her lap, eyes shut and glad.
            BOW -> { for (s in SIDES) hold(pose, s, w, LAP); val t = a * (.8f + .2f * swing(.1, 2.0)) * w
                pose.add(Bone.SPINE, .08f * w, 0f, t * .17f); pose.add(Bone.CHEST, .05f * w, 0f, t * .16f); pose.add(Bone.NECK, 0f, 0f, t * .08f); pose.add(Bone.HEAD, 0f, 0f, t * .12f) }
            // Running on the spot, half sideways.
            RUN -> { for (s in SIDES) hold(pose, s, w, RUN_BEHIND, RUN_AHEAD, .5f - .5f * s * swing(0.0) * m.coerceAtMost(1f), .6f); pose.add(Bone.SPINE, .09f * w, 0f, 0f); pose.add(Bone.CHEST, .07f * w, 0f, 0f); pose.add(Bone.NECK, -.1f * w, 0f, 0f) }
            // A palm held up to the side as if to ask, the other hand at the hip.
            PALM -> { hold(pose, a, w, PALM_OUT); hold(pose, b, w, HIP); pose.add(if (a < 0) Bone.LEFT_FOREARM else Bone.RIGHT_FOREARM, swing(.1, 2.0) * .06f * m * w, 0f, 0f); ripple(pose, a, w, .12f, 2.0); pose.add(Bone.HEAD, 0f, 0f, -a * .06f * w) }
            // Half sideways with both hands at the chin.
            SIDE -> for (s in SIDES) hold(pose, s, w, FIST, CHEEK_HAND, .3f + .2f * s * swing(.1) * m, .5f)
            // The arm on the side of the finger reaches for it, the other one goes along.
            LED -> {
                val x = (-a * ledX).coerceIn(-1f, 1f); val up = (.5f + .5f * ledY).coerceIn(0f, 1f); val g = hit(.06) * .06f * m
                for (i in 0..8) { fun at(low: FloatArray, mid: FloatArray, high: FloatArray) = if (up < .5f) low[i] + (mid[i] - low[i]) * smooth(up * 2) else mid[i] + (high[i] - mid[i]) * smooth(up * 2 - 1)
                    val near = at(SaraPhrases.CHEST_WAVE, SaraPhrases.PUSH, SaraPhrases.RING_TOP); reach[i] = near + (at(SaraPhrases.OUT_LOW, SaraPhrases.RING_OUT, SaraPhrases.DIAG) - near) * smooth(x * 1.3f) * (.25f + .75f * room)
                    val o = SaraPhrases.SMALL_BOW[i]; other[i] = o + (at(SaraPhrases.OVER_LOW, SaraPhrases.ALONG, SaraPhrases.ALONG)- o) * smooth(x) }
                arm(pose, a, w, reach[0] - g, reach[1], reach[2], reach[3] - g, reach[4] - g, reach[5], reach[6] + g, reach[7], reach[8], -.05f); wide(a, .5f * w); ripple(pose, a, w, .18f)
                arm(pose, b, w, other[0], other[1], other[2], other[3] - g, other[4] - g, other[5], other[6] + g, other[7], other[8], .02f); ripple(pose, b, w, .14f)
                pose.add(Bone.SPINE, -.03f * ledY * w, .10f * ledX * w, -.05f * ledX * w); pose.add(Bone.CHEST, -.04f * ledY * w, .10f * ledX * w, -.05f * ledX * w)
            }
            // A phrase: both arms and her head at once, whichever side leads. What is held still takes the beat.
            PHRASE -> for (j in 0..1) {
                val s = if (j == 0) -1f else 1f; val o = j * 9; val g = hit(.06) * .05f * m
                arm(pose, s, w, armNow[o] - g, armNow[o + 1], armNow[o + 2], armNow[o + 3] - g, armNow[o + 4] - g, armNow[o + 5], armNow[o + 6] + g * 1.4f, armNow[o + 7], armNow[o + 8], armNow[18 + j])
                val q = j * 5; index(s, w * shapes[q + 1]); wide(s, w * shapes[q + 2]); index(s, w * shapes[q + 3]); thumb[j] -= .55f * w * shapes[q + 3]; for (e in 0..2) bend[j * 15 + e] -= .3f * w * shapes[q + 3]
                for (d in 1..4) { bend[j * 15 + d * 3] -= .12f * w * shapes[q + 4]; for (e in 1..2) bend[j * 15 + d * 3 + e] += (if (e == 1) .55f else .40f) * w * shapes[q + 4] }; wide(s, .7f * w * shapes[q + 4]); ripple(pose, s, w * shapes[q], .10f, 2.0)
                if (j == 0) { pose.add(Bone.NECK, .4f * armNow[20] * w, .4f * armNow[21] * w, .35f * armNow[22] * w); pose.add(Bone.HEAD, .6f * armNow[20] * w, .6f * armNow[21] * w, .65f * armNow[22] * w); pose.add(Bone.CHEST, .3f * armNow[20] * w, .25f * armNow[21] * w, .3f * armNow[22] * w) }
            }
            // One arm out like a wing, the other hand at the heart.
            WING -> { hold(pose, a, w, SPAN_LEVEL, SPAN_HIGH, (.5f + .5f * swing(.1, 2.0)) * m, -.1f); hold(pose, b, w, HEART); ripple(pose, a, w, .12f, 2.0); pose.add(Bone.CHEST, 0f, 0f, -a * .07f * w) }
        }
    }

    companion object {
        // Moves 0 to 14 are known by their number; the later ones have names.
        private const val HIPS = 15
        private const val POINT = 16
        private const val SKY = 17
        private const val CHEEK = 18
        private const val BOB = 19
        private const val PAWS = 20
        private const val SCALES = 21
        private const val UP = 22
        private const val ROLL = 23
        private const val MOUTH = 24
        private const val GIVE = 25
        private const val CHIN = 26
        private const val GUN = 27
        private const val TICK = 28
        private const val FOLD = 29
        private const val OPEN = 30
        private const val HAIR = 31
        private const val TWIRL = 32
        private const val BACK = 33
        // After dances that the owner chose; WINGS, WING and ARCH need the whole picture.
        private const val WINGS = 34
        private const val NAPE = 35
        private const val ARCH = 36
        private const val CROSSED = 37
        private const val STACK = 38
        private const val SHELF = 39
        private const val BOW = 40
        private const val RUN = 41
        private const val PALM = 42
        private const val SIDE = 43
        private const val WING = 44
        /** Four or eight beats learned as a whole, see [SaraPhrases]. */
        const val PHRASE = 45
        /** A finger leads her. */
        const val LED = 46
        private const val SOFT_HAND = 20f
        private const val AHEAD = 1.0
        private const val MOVES = 47
        /** How far to each side the hands of each move come from where she stands (metres), seen from anywhere up to 35 degrees round her. A test measures them. */
        val REACH = floatArrayOf(
            .44f, .42f, .49f, .56f, .70f, .65f, .75f, .68f, .50f, .46f,
            .40f, .51f, .39f, .33f, .27f, .41f, .68f, .65f, .31f, .34f,
            .50f, .76f, .60f, .42f, .60f, .67f, .38f, .37f, .47f, .35f,
            .70f, .58f, .44f, .35f, 1f, .26f, .50f, .31f, .42f, .36f,
            .55f, .43f, .55f, .36f, .96f, .00f, .80f)
        private const val BIG = .5f
        private val ROOMY = setOf(WINGS, WING, ARCH)
        /** What the feet may do to each move. */
        private val STEPS = arrayOf(
            arrayOf(Steps.SWAY), arrayOf(Steps.SWAY, Steps.CROSS), arrayOf(Steps.SWAY, Steps.TOUCH), arrayOf(Steps.GIVE, Steps.SWAY), arrayOf(Steps.TOUCH, Steps.POP), // 0 to 4
            arrayOf(Steps.TOUCH, Steps.VINE), arrayOf(Steps.VINE, Steps.SWAY), arrayOf(Steps.HEEL, Steps.KICK, Steps.TOUCH), arrayOf(Steps.HOP, Steps.BOUNCE), arrayOf(Steps.MARCH, Steps.STOMP), // 5 to 9
            arrayOf(Steps.TWIST, Steps.MARCH), arrayOf(Steps.LUNGE, Steps.HEEL), arrayOf(Steps.STOMP, Steps.BOUNCE), arrayOf(Steps.POP, Steps.CROSS), arrayOf(Steps.POP, Steps.BOUNCE), // 10 to 14
            arrayOf(Steps.POP, Steps.HEEL), arrayOf(Steps.LUNGE, Steps.TOUCH), arrayOf(Steps.LUNGE, Steps.KICK), arrayOf(Steps.FLICK, Steps.TIPTOE), arrayOf(Steps.TIPTOE, Steps.FLICK), // HIPS POINT SKY CHEEK BOB
            arrayOf(Steps.KICK, Steps.HOP), arrayOf(Steps.TOUCH, Steps.HEEL), arrayOf(Steps.HOP, Steps.TOUCH), arrayOf(Steps.TWIST, Steps.VINE), arrayOf(Steps.SHY), // PAWS SCALES UP ROLL MOUTH
            arrayOf(Steps.GIVE), arrayOf(Steps.CROSS, Steps.SHY), arrayOf(Steps.CROSS, Steps.LUNGE), arrayOf(Steps.HEEL, Steps.CROSS), arrayOf(Steps.CROSS, Steps.STOMP), // GIVE CHIN GUN TICK FOLD
            arrayOf(Steps.VINE, Steps.HOP), arrayOf(Steps.SWAY, Steps.CROSS), arrayOf(Steps.TURN), arrayOf(Steps.TURN), // OPEN HAIR TWIRL BACK
            arrayOf(Steps.STRIDE, Steps.VINE), arrayOf(Steps.STRIDE, Steps.POP, Steps.TIPTOE), arrayOf(Steps.STRIDE, Steps.LUNGE), arrayOf(Steps.CROSS, Steps.SWAY), // WINGS NAPE ARCH CROSSED
            arrayOf(Steps.BOUNCE, Steps.TOUCH), arrayOf(Steps.LUNGE, Steps.POP), arrayOf(Steps.STRIDE), arrayOf(Steps.MARCH, Steps.FLICK), // STACK SHELF BOW RUN
            arrayOf(Steps.POP, Steps.SWING), arrayOf(Steps.TIPTOE, Steps.BOUNCE, Steps.POP), arrayOf(Steps.SWING, Steps.TOUCH, Steps.VINE), arrayOf(Steps.POP), arrayOf(Steps.LED)) // PALM SIDE WING PHRASE LED
        private val SIDES = floatArrayOf(-1f, 1f)
        /** How far round she is while she shows her back. */
        private const val BACKWARD = 2.4f
        private val SOFT = intArrayOf(0, 1, 2, 3, 6, GIVE, HAIR, MOUTH, CHIN, SCALES, CROSSED, SHELF, PALM, WING)
        private val GROOVE = intArrayOf(4, 5, 6, 14, 10, HIPS, SCALES, CHIN, GUN, TICK, BOB, OPEN, HAIR, POINT, MOUTH, SHELF, STACK, NAPE, SIDE, PALM, WING, CROSSED)
        private val LIVELY = intArrayOf(7, 8, 9, 10, 5, 4, SKY, CHEEK, BOB, PAWS, UP, ROLL, OPEN, POINT, GUN, HIPS, WINGS, WING, ARCH, BOW, STACK, RUN, NAPE, SIDE)
        private val HEAVY = intArrayOf(11, 12, 13, 9, 14, 4, FOLD, POINT, HIPS, TICK, GUN, PAWS, STACK, CROSSED, SHELF, RUN, ARCH)
        /** For the first bars of a chorus. */
        private val GRAND = intArrayOf(UP, SKY, PAWS, OPEN, WINGS, ARCH)
        /** Moves of one leading hand that the other takes over half way. */
        private val TWO_SIDED = setOf(1, 4, 6, 11, POINT, SKY, CHEEK, GIVE, GUN, HAIR, MOUTH, ARCH, SHELF, BOW, PALM, WING)

        // Places of her right arm: three turns each of the upper arm, the forearm and the hand, beside the way it hangs.
        // They were solved on her own skeleton for where elbow and wrist are and which way fingers and palm point.
        val HIP = floatArrayOf(.33f, -.22f, -.37f, .33f, 1.24f, .22f, -.60f, .10f, .10f)
        val LOW = floatArrayOf(.19f, .3f, -.22f, -.02f, .8f, -.4f, .77f, -.27f, -.35f)
        private val FAR = floatArrayOf(-.53f, .45f, -.37f, -.19f, .87f, -.22f, .98f, -.2f, .33f)
        private val NEAR = floatArrayOf(-.15f, .28f, -.34f, -.19f, 1.46f, -.21f, 1.01f, -.28f, .23f)
        val SKY_HIGH = floatArrayOf(-.8f, .4f, -.78f, -.38f, 1.39f, -.13f, .61f, -.31f, -.1f)
        private val SKY_LOW = floatArrayOf(-.58f, .42f, -.58f, -.44f, 1.36f, -.21f, .72f, -.25f, -.28f)
        val CHEEK_HAND = floatArrayOf(-.39f, -.17f, -.17f, .10f, 2.13f, -.07f, .10f, .26f, -.10f)
        val FIST = floatArrayOf(-.10f, -.13f, -.18f, .12f, 1.79f, .08f, .17f, .68f, -.38f)
        val PAW_OUT = floatArrayOf(-.67f, .49f, -.31f, -.09f, 1.04f, -.26f, .88f, -.21f, -.55f)
        val PAW_BACK = floatArrayOf(-.29f, .28f, -.32f, -.15f, 1.51f, -.27f, .97f, -.19f, -.6f)
        private val SCALE_HIGH = floatArrayOf(-.16f, .37f, -.25f, -.33f, 1.4f, -.48f, -1.1f, .03f, -.51f)
        val SCALE_LOW = floatArrayOf(-.02f, .09f, -.08f, -.23f, .98f, -.14f, -1.1f, .18f, -.04f)
        val UP_OUT = floatArrayOf(-.6f, .45f, -.96f, -.32f, 1.3f, -.35f, .47f, -.34f, -.24f)
        val UP_IN = floatArrayOf(-.62f, .62f, -1.03f, -.25f, 1.43f, -.3f, .6f, -.39f, -.19f)
        val MOUTH_HAND = floatArrayOf(-.39f, .23f, -.13f, .22f, 2.04f, -.17f, -1.02f, .05f, .43f)
        val HEART = floatArrayOf(.18f, .39f, -.20f, .18f, 1.84f, -.18f, -.60f, -.03f, .58f)
        private val GIVEN = floatArrayOf(-.52f, .44f, .01f, -.38f, .86f, -.1f, -1.1f, -.16f, .04f)
        val CHIN_HAND = floatArrayOf(-.31f, .38f, .06f, -.16f, 1.99f, -.02f, -1.03f, .06f, .54f)
        val UNDER = floatArrayOf(-.14f, .33f, -.11f, .43f, 1.43f, .04f, -.69f, 0f, .57f)
        private val GUN_HAND = floatArrayOf(-.41f, .36f, -.58f, -.01f, 1.93f, -.15f, .05f, .37f, .6f)
        private val TICK_HAND = floatArrayOf(-.51f, -.15f, -.02f, -.29f, 1.73f, -.07f, 1.01f, .1f, -.36f)
        /** Both palms over her eyes. */
        val COVER = floatArrayOf(-.87f, -.76f, .31f, .17f, 2.26f, .44f, .76f, 0f, .02f)
        val FOLDED = floatArrayOf(-.25f, .37f, -.13f, .42f, 1.61f, 0f, -.68f, -.31f, .61f)
        val OPEN_HIGH = floatArrayOf(-.13f, .07f, -.19f, -.34f, 1.24f, -.13f, .58f, .16f, -.6f)
        val OPEN_LOW = floatArrayOf(.03f, .18f, -.18f, -.37f, 1.04f, -.14f, .32f, .29f, -.6f)
        private val HAIR_HIGH = floatArrayOf(-.33f, .35f, -.54f, -.19f, 2.13f, -.38f, -.38f, .19f, -.2f)
        private val HAIR_LOW = floatArrayOf(-.06f, .28f, -.29f, -.14f, 1.88f, -.35f, -.36f, .52f, -.05f)
        val SPAN_LEVEL = floatArrayOf(-.08f, .10f, -.87f, -.18f, -.12f, -.84f, .41f, 0f, .42f)
        private val SPAN_HIGH = floatArrayOf(-.07f, .14f, -1.08f, -.16f, -.06f, -1.00f, .43f, .01f, .55f)
        val NAPE_HAND = floatArrayOf(-1.15f, .58f, -1.36f, -.58f, 2.04f, -.37f, -.10f, .05f, .60f)
        val ARCH_HIGH = floatArrayOf(-1.26f, .96f, -1.25f, -.29f, 1.15f, .09f, -1.03f, .21f, .60f)
        val CROSS_OUTER = floatArrayOf(-.43f, .61f, .13f, .16f, 1.57f, -.09f, -.93f, .54f, .28f)
        val CROSS_INNER = floatArrayOf(-.27f, .70f, -.14f, .21f, 1.74f, -.08f, -.72f, .52f, .27f)
        val STACK_HIGH = floatArrayOf(-.51f, .36f, -.75f, .22f, 1.86f, .24f, .08f, .29f, .18f)
        val STACK_LOW = floatArrayOf(-.19f, .26f, -.52f, .37f, 1.50f, .35f, .66f, .42f, -.08f)
        private val SHELF_HAND = floatArrayOf(-.57f, .45f, -.76f, .42f, 1.83f, -.16f, .04f, .32f, .39f)
        /** At rest: her hands joined behind her, the left one a little further out; her hands at her waist on the way there, so that they do not go through the skirt; a hand on the other elbow; and arms that hang loose, the elbows not straight. */
        val BEHIND = floatArrayOf(.93f, .13f, -.26f, .37f, .93f, .74f, 1.07f, .44f, -.30f); val BEHIND_LEFT = floatArrayOf(.90f, .03f, -.34f, .45f, 1.26f, .69f, .79f, .43f, -.14f)
        val ROUND = floatArrayOf(.80f, -.17f, -.75f, .39f, 1.45f, .26f, -.96f, -.70f, .13f)
        val ACROSS = floatArrayOf(-.17f, .59f, -.07f, -.01f, 1.09f, .51f, -.28f, .18f, .58f); val LOOSE = floatArrayOf(.06f, 0f, -.05f, 0f, .38f, 0f, 0f, 0f, -.05f)
        val LAP = floatArrayOf(-.25f, -.46f, .15f, .26f, .16f, .47f, -.28f, -.28f, -.22f)
        val RUN_AHEAD = floatArrayOf(-.33f, .10f, .06f, -.35f, 1.47f, .25f, -.16f, .37f, -.06f)
        val RUN_BEHIND = floatArrayOf(.60f, -.13f, 0f, -.32f, 1.48f, .15f, -.30f, .38f, .19f)
        private val PALM_OUT = floatArrayOf(-.16f, .07f, -.16f, .06f, 1.62f, -.48f, -.86f, .52f, -.40f)
        private val ROLLS = arrayOf(floatArrayOf(-.03f, .62f, -.29f, .21f, 1.59f, -.30f, -.33f, -.18f, .56f),
            floatArrayOf(-.10f, .72f, -.30f, .19f, 1.22f, -.27f, -.33f, .09f, .56f),
            floatArrayOf(.11f, .68f, -.33f, .22f, 1.30f, -.22f, -.22f, .20f, .56f),
            floatArrayOf(.16f, .56f, -.33f, .23f, 1.63f, -.19f, -.18f, 0f, .56f))
    }
}
