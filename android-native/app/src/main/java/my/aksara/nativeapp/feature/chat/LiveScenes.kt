package my.aksara.nativeapp.feature.chat

import android.graphics.Bitmap
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.RuntimeShader
import androidx.annotation.RequiresApi
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.tanh

/**
 * What one live wallpaper does at a moment. Everything that is the same for the whole picture (where a kitten looks,
 * where a leaf falls, how far a gust has come) is worked out here once a frame; the shader only draws it.
 */
internal interface LiveScene {
    /** Something is moving that thirty frames a second would show in steps. */
    val swift: Boolean get() = false
    /** [seconds] never goes back. [finger] is where the person touches, in scene coordinates, or null. */
    fun advance(seconds: Double, finger: FloatArray?)
    /** What the scene can feel around it: the [hour] of the day, 0 to 24, and whether music plays. */
    fun feel(hour: Double, music: Boolean) {}
    /** In Voice Chat: the person speaks, or Aksara does, and how loud it is, 0 to 1. */
    fun hear(listening: Boolean, speaking: Boolean, level: Float) {}
    /** Where somebody sings beside the picture, in scene coordinates, or null. */
    fun watch(singer: FloatArray?) {}
    /** Paints the picture in one or more rectangles, each with one of the programs of [LiveWallpaperShaders.source]. */
    @RequiresApi(33) fun paint(width: Float, height: Float, leanX: Float, leanY: Float, piece: LivePiece)
    /** The small things over the picture. Drawn one by one, so that no pixel has to ask about every one of them. */
    fun DrawScope.details(pictures: List<Bitmap>)
}

/** One rectangle: which program, where, and what it needs to know. A later one covers the edge of an earlier one. */
internal fun interface LivePiece { fun draw(program: Int, left: Float, top: Float, right: Float, bottom: Float, uniforms: (RuntimeShader) -> Unit) }

private const val TURN = 2 * PI
private fun part(x: Double) = x - floor(x)
/** A value from 0 to 1 that looks random and is always the same for the same two numbers. */
private fun chance(a: Double, b: Double) = part(sin(a * 127.1 + b * 311.7) * 43758.5453)
private fun chance(a: Int, b: Int) = chance(a.toDouble(), b.toDouble())
private fun ease(from: Double, to: Double, x: Double): Double { val t = ((x - from) / (to - from)).coerceIn(0.0, 1.0); return t * t * (3 - 2 * t) }
/**
 * One closing and opening of the lids. They set off and arrive softly, meet for a moment, and open more slowly than they
 * closed: quickly at first and then ever slower, the way an eyelid is let go.
 */
internal fun blink(t: Double, close: Double, hold: Double, open: Double): Double {
    if (t <= 0 || t >= close + hold + open) return 0.0
    fun soft(x: Double) = x * x * x * (x * (x * 6 - 15) + 10)
    if (t < close) return soft(t / close)
    val back = ((t - close - hold) / open).coerceIn(0.0, 1.0)
    return 1 - soft(back.pow(.78))
}
/** How sleepy the hour is: 0 by day, 1 from eleven at night to five. */
internal fun drowsiness(hour: Double) = if (hour < 12) 1 - ease(5.0, 7.5, hour) else ease(20.0, 23.0, hour)
/** The liveliest hours are those of the morning. */
internal fun liveliness(hour: Double) = ease(6.0, 7.5, hour) * (1 - ease(10.0, 12.0, hour))
private fun blend(a: Double, b: Double, t: Double) = a + (b - a) * t
/** The noise repeats every 32 cells, and a sine every turn: a place that wraps there keeps its precision for days. */
private fun cells(x: Double) = (part(x / 32) * 32).toFloat()
private fun phase(x: Double) = (part(x / TURN) * TURN).toFloat()

/** What a hand does to one kitten: how much it enjoys it, 0 to 1, and how its head and ears lean into the side that is stroked. It follows the hand and fades when that goes. */
internal class Petted {
    var ease = 0.0; private set
    var roll = 0.0; private set
    var left = 0.0; private set
    var right = 0.0; private set
    /** [dx], [dy]: the hand from the middle of the face, in artwork pixels. [speed]: how fast it strokes. Each kitten has its own [pace]. */
    fun step(seconds: Double, touched: Boolean, dx: Double, dy: Double, speed: Double, pace: Int) {
        fun follow(x: Double, to: Double, rate: Double) = x + (to - x) * (1 - exp(-rate * seconds))
        val side = tanh(dx / 94)
        ease = follow(ease, if (touched) .74 + .20 * (speed / 10).coerceAtMost(1.0) else 0.0, if (touched) 5.4 + .32 * pace else 1.95 + .12 * pace)
        roll = follow(roll, if (touched) side * .072 else 0.0, if (touched) 6.0 else 3.0)
        // The ear beside the hand gives way first and further, most of all when the hand is above it.
        val bend = if (touched) .078 + .065 * (-dy / 128).coerceIn(0.0, 1.0) else 0.0
        left = follow(left, bend * (1 - .47 * side), if (touched) 10 - 3 * side else 4.0)
        right = follow(right, bend * (1 + .47 * side), if (touched) 10 + 3 * side else 4.0)
    }
}

/** Five kittens that hold on to the right edge of the phone. They look about, follow a finger, blink, move their ears, breathe; one of them dozes off.
 * No two moments have all of them do the same: two are in it together, and swing to the music when there is any, while one watches
 * you, one rests its chin and one looks about. After a while they change places. They grow sleepy at night and are lively in the morning.
 * A movement starts in the body. The head follows from the neck, then the ears, and the fur last. */
internal class KittenScene : LiveScene {
    private class Kitten { val pose = DoubleArray(3); val speed = DoubleArray(3); val gaze = DoubleArray(2); val petted = Petted(); var pupil = 0.0; var awake = 0.0
        val lean = DoubleArray(2); val drift = DoubleArray(2); val lag = DoubleArray(2); val swing = DoubleArray(2); var dance = 0.0; var rest = 0.0; var admires = 0.0 }
    private val kittens = List(COUNT) { Kitten() }
    private val motion = Array(COUNT) { KittenMotion(it) }
    private val muscles = FloatArray(12)
    private var now = 0.0
    private var last = -1.0
    private var held = false
    private var drowsy = 0.0
    private var lively = 0.0
    private var music = false
    // A conversation: since when the person speaks, whether Aksara answers, and its voice, smoothed until no word shakes a head.
    private var listening = false
    private var turned = 0.0
    private var speaking = false
    private var level = 0f
    private var voice = 0.0
    private var singer: FloatArray? = null
    // The hand on the fur: where it was, which way it combs, and how firmly it lies there.
    private val hand = DoubleArray(2)
    private val comb = DoubleArray(2)
    private var press = 0.0
    val pose = FloatArray(COUNT * 4)
    val look = FloatArray(COUNT * 4)
    val flick = FloatArray(COUNT * 2)
    /** How far each body leans, in artwork pixels, and how far its fur trails behind. */
    val body = FloatArray(COUNT * 4)
    private val glow = FloatArray(2)
    // One kitten and its neighbours, as the shader wants them.
    private val near = Array(4) { FloatArray(12) }
    private val turn = FloatArray(12)
    private val bodies = FloatArray(12)
    private val touch = FloatArray(4)
    private val fur = FloatArray(4)
    private val dust = FloatArray(DUST * 4)

    override fun feel(hour: Double, music: Boolean) { drowsy = drowsiness(hour); lively = liveliness(hour); this.music = music }

    override fun hear(listening: Boolean, speaking: Boolean, level: Float) {
        if (listening != this.listening) { this.listening = listening; turned = now }
        this.speaking = speaking; this.level = level
    }

    override fun watch(singer: FloatArray?) { this.singer = singer }

    override fun advance(seconds: Double, finger: FloatArray?) {
        // After a pause they carry on from a settled pose instead of living through all of it.
        if (last < 0 || seconds - last > 20) { now = (seconds - 6).coerceAtLeast(0.0); last = now }
        val under = if (finger == null) -1 else beneath(finger)
        var left = seconds - last
        for (j in 0..1) {
            val pull = if (finger != null && held && left > 1e-4) ((finger[j] - hand[j]) / left * .03).coerceIn(-15.0, 15.0) else 0.0
            comb[j] += (pull - comb[j]) * (1 - exp(-left.coerceAtLeast(0.0) * if (finger != null) 9.0 else 2.6))
            if (finger != null) hand[j] = finger[j].toDouble()
        }
        press += ((if (finger != null) 1.0 else 0.0) - press) * (1 - exp(-left.coerceAtLeast(0.0) * 5))
        held = finger != null
        while (left > 1e-4) { val step = minOf(left, 1.0 / 60); live(step, finger, under); left -= step }
        last = seconds
        light(seconds)
    }

    /** The kitten whose face the hand is on, or -1. A hand may go from one to the next without leaving the glass. */
    private fun beneath(at: FloatArray): Int {
        val nearest = (0 until COUNT).minBy { hypot(at[0] - face[it * 4], at[1] - face[it * 4 + 1]) }
        return if (hypot(at[0] - face[nearest * 4], at[1] - face[nearest * 4 + 1]) < 230f) nearest else -1
    }

    private fun live(step: Double, finger: FloatArray?, under: Int) {
        now += step
        voice += ((if (speaking) level.toDouble() else 0.0) - voice) * (1 - exp(-step * 1.5))
        for (i in 0 until COUNT) {
            val kitten = kittens[i]; val petted = kitten.petted
            petted.step(step, under == i, hand[0] - face[i * 4], hand[1] - face[i * 4 + 1], hypot(comb[0], comb[1]), i)
            val pause = 3.1 + 1.7 * chance(i, 1)
            val glance = floor(now / pause + i * .41).toInt()
            var x = (chance(glance, i + 11) - .62) * 1.15
            var y = (chance(glance, i + 17) - .5) * 1.1
            if (chance(glance, i + 5) < .42) { x = 0.0; y = 0.0 } // looks at you
            val role = role(i)
            if (role == WATCHES) { x *= .15; y *= .15 }
            if (role == RESTS) { x = .20 + .10 * x; y = .62 }
            // Now and then something outside the picture catches the eye of the two, one after the other.
            val round = floor(now / 11).toInt()
            val since = now - round * 11 - i * .14
            val noticed = role == TOGETHER && !music && since > 0 && since < 3.6 && chance(round, 2) > .25
            if (noticed) { x = if (chance(round, 3) < .5) -1.05 else -.55; y = (chance(round, 4) - .5) * 1.7 }
            // Who sings beside them has an audience: they look over most of the time, each when it likes, and slowly. One goes on resting.
            val beside = singer
            val admires = beside != null && role != RESTS && chance(glance, i + 37) < (if (role == TOGETHER) .72 else .55)
            kitten.admires += ((if (admires) 1.0 else 0.0) - kitten.admires) * (1 - exp(-step * .9))
            if (beside != null) {
                x = blend(x, ((beside[0] - face[i * 4]) / 680.0).coerceIn(-.86, .5), kitten.admires); y = blend(y, ((beside[1] - face[i * 4 + 1]) / 900.0).coerceIn(-.6, .6), kitten.admires)
            }
            if (finger != null) {
                x = ((finger[0] - face[i * 4]) / 330.0).coerceIn(-1.15, .8)
                y = ((finger[1] - face[i * 4 + 1]) / 420.0).coerceIn(-1.1, 1.1)
            }
            // Who speaks to them has all five, one after the other. When Aksara answers, two of them watch the ink run.
            val hears = listening && finger == null && now - turned > .16 * chance(i, 97) + .11 * i
            if (hears) { x = 0.0; y = -.06 }
            if (speaking && finger == null && role == TOGETHER) { x = -.62; y = ((INK - face[i * 4 + 1]) / 1500.0).coerceIn(-.55, .55) }
            val alert = noticed || finger != null || hears
            kitten.dance += ((if (music && !listening && !speaking && role == TOGETHER && !stroked(kitten)) 1.0 else 0.0) - kitten.dance) * (1 - exp(-step * .9))
            kitten.rest += ((if (role == RESTS && finger == null && !hears) 1.0 else 0.0) - kitten.rest) * (1 - exp(-step * 1.1))
            kitten.awake += ((if (finger != null || hears) 1.0 else 0.0) - kitten.awake) * (1 - exp(-step * if (finger != null) 5.0 else if (hears) 2.5 else .25))
            val tired = drowsy * (1 - kitten.awake)
            x *= 1 - .45 * tired + .12 * lively; y = y * (1 - .45 * tired) + .20 * tired   // a tired head hangs
            x *= 1 - .8 * petted.ease; y += (-.35 - y) * petted.ease
            // The eyes jump first and the head follows, each in its own time.
            val jump = 1 - exp(-step * blend(12.0, 26.0, chance(i, 61)))
            kitten.gaze[0] += (x - kitten.gaze[0]) * jump; kitten.gaze[1] += (y - kitten.gaze[1]) * jump
            val curious = chance(glance, i + 23) < .24 || noticed && chance(glance, i + 29) < .5
            val tilt = (if (role == WATCHES) (if (chance(i, 71) < .5) -.07 else .07) else if (!curious) 0.0 else if (chance(glance, i + 31) < .5) -.07 else .07) + x * .03
            // Nothing listens to the sound. One swing takes eight seconds, slower than breathing, and a sleeper does not swing.
            val beat = now * SWAY + i * .4; val dance = kitten.dance * (1 - look[i * 4 + 2])
            // The voice moves them as breath does, each a little after the other.
            val nod = voice * (.55 + .45 * sin(now * 1.15 - i * .7)) * (1 - look[i * 4 + 2])
            val wish = doubleArrayOf(x * 5 + 12 * dance * sin(beat), y * 3 + 5 * kitten.rest + 3 * dance * sin(beat) * sin(beat) + 9 * nod)
            for (j in 0..1) {
                kitten.drift[j] += (14 * (wish[j] - kitten.lean[j]) - 7.2 * kitten.drift[j]) * step
                kitten.lean[j] += kitten.drift[j] * step
            }
            // The head arrives after the body, and never turns like a wheel: it tips a little from the neck.
            val goal = doubleArrayOf(x * .78 + .07 * dance * sin(beat - .8), y * .62 + .13 * nod, tilt * (1 - petted.ease) + petted.roll + .018 * petted.ease * sin(now * 2.6 + i) + .035 * dance * sin(beat - .9))
            for (j in 0..2) {
                val stiff = (if (j == 2) 12.0 else 16.0) * if (alert) 1.7 else .75
                val damp = (if (j == 2) 7.0 else 7.8) * if (alert) 1.25 else .85
                kitten.speed[j] += (stiff * (goal[j] - kitten.pose[j]) - damp * kitten.speed[j]) * step
                kitten.pose[j] += kitten.speed[j] * step
            }
            // Fur is light and late: it trails behind whatever carries it, and swings on a little when that stops.
            for (j in 0..1) {
                val carried = kitten.drift[j] + kitten.speed[j] * 46 + (if (j == 0) kitten.speed[2] * NECK else 0.0)
                kitten.swing[j] += (58 * ((-carried * .09).coerceIn(-8.0, 8.0) - kitten.lag[j]) - 9.5 * kitten.swing[j]) * step
                kitten.lag[j] += kitten.swing[j] * step
            }
            body.put(i * 4, kitten.lean[0], kitten.lean[1], kitten.lag[0], kitten.lag[1])
            val lid = lid(i, kitten, tired)
            if (i == 0) lids = 0.0
            lids = maxOf(lids, abs(lid - look[i * 4 + 2]) / step)
            kitten.pupil += ((if (alert) .20 else .03 * sin(now * .6 + i)) - kitten.pupil) * (1 - exp(-step * 3))
            val secondary = motion[i]
            secondary.advance(step, now, kitten.gaze[0], kitten.speed[0], petted.ease,
                maxOf(tired, lid * kitten.rest), alert, voice)
            val breath = secondary.breath
            pose.put(i * 4, kitten.pose[0], kitten.pose[1], kitten.pose[2] + .006 * breath, breath)
            look.put(i * 4, kitten.gaze[0] * (1 - lid * .5), kitten.gaze[1] * .8, lid, kitten.pupil)
            val late = (-kitten.speed[2] * .10 - kitten.speed[0] * .035).coerceIn(-.13, .13)
            for (ear in 0..1) {
                val side = if (ear == 0) -1 else 1
                val every = 3.7 + 2.6 * chance(i, ear + 13)
                val beat = now / every + chance(i, ear + 51)
                val t = part(beat) * every
                val twitch = if (chance(floor(beat).toInt(), i * 2 + ear) > .38 - .22 * lively && t < .7) exp(-t * 6.5) * sin(t * 31) * .34 else 0.0
                flick[i * 2 + ear] = (side * (twitch + (if (hears) -.11 else if (alert) -.05 else 0.0) + (if (ear == 0) petted.left else petted.right)) + late +
                    secondary.listen * (if (side * secondary.listen > 0) 1.0 else .46) + .012 * sin(now * 1.1 + i + ear)).toFloat()
            }
        }
    }

    /** How fast the quickest lid moves, in closings a second. */
    private var lids = 0.0
    override val swift get() = lids > .6
    private fun stroked(kitten: Kitten) = kitten.petted.ease > .015

    /** What a kitten is up to. Of the five, always two are [TOGETHER]; each changes over in its own time. */
    internal fun role(i: Int): Int {
        val turn = floor((now - 2.4 * chance(i, 81)) / PART).toInt()
        val mine = chance(turn, i + 91)
        val place = (0 until COUNT).count { chance(turn, it + 91) < mine }
        return if (place < 2) TOGETHER else place - 1
    }

    /** How far the lids have closed, 0 to 1. */
    private fun lid(i: Int, kitten: Kitten, tired: Double): Double {
        val every = 4.6 + 2.2 * chance(i, 7)
        val turn = now / every + i * .29
        val round = floor(turn).toInt()
        val kind = chance(round, i + 41)
        // Never at an even beat, and no two alike.
        val t = part(turn) * every - (every - 3.6) * chance(round, i + 43)
        val pace = .88 + .3 * chance(round, i + 47)
        var lid = when {
            kind > .70 -> blink(t / pace, .62, .34, 1.15) // a slow blink: "I trust you"
            kind > .56 -> .55 * blink(t / pace, .20, .02, .46) // half a one
            else -> blink(t / pace, .19, .05, .48)
        }
        if (kind < .16) lid = maxOf(lid, .8 * blink(t / pace - .80, .18, .03, .52))
        if (i == SLEEPY) { val doze = part(now / 27 + .55) * 27; lid = maxOf(lid, ease(.0, 2.6, doze) * (1 - ease(8.2, 9.3, doze))) }
        // At night the lids are heavy, and each of them nods off in its own time.
        lid = maxOf(lid, .30 * tired, .42 * kitten.rest)
        if (i != SLEEPY) { val length = 31.0 + 6 * i; val doze = part(now / length + i * .37) * length; lid = maxOf(lid, tired * ease(.0, 2.8, doze) * (1 - ease(11.0, 12.3, doze))) }
        // A tap makes it narrow its eyes; under a hand that stays they close.
        return maxOf(lid, ease(.0, .70, kitten.petted.ease))
    }

    /** The light of one wide window wanders from kitten to kitten, and a little dust hangs in it. The wall under the words stays even. */
    private fun light(t: Double) {
        glow[0] = (1010 + 70 * sin(t * .13)).toFloat(); glow[1] = (1100 + 800 * sin(t * .16)).toFloat()
        for (i in 0 until DUST) {
            val h = chance(i, 1); val h2 = chance(i, 4)
            dust.put(i * 4, blend(.60, .98, part(h + t * .004 * (1 + h2))) * WIDE, part(h2 * 7 - t * blend(.005, .014, h)) * 2370,
                blend(1.6, 6.5, h * h), blend(.55, .20, h * h) * (.6 + .4 * sin(t * .9 + i * 5)))
        }
    }

    @RequiresApi(33) override fun paint(width: Float, height: Float, leanX: Float, leanY: Float, piece: LivePiece) {
        val scale = maxOf(width / WIDE, height / 2370)
        fun x(a: Float) = width - (WIDE - a) * scale
        fun y(a: Float) = height / 2 + (a - 1185) * scale
        touch[0] = hand[0].toFloat(); touch[1] = hand[1].toFloat(); touch[2] = comb[0].toFloat(); touch[3] = comb[1].toFloat()
        fur.put(0, cells(last * .23).toDouble(), cells(sin(last * .37) * .6 + last * .05).toDouble(), press, 0.0)
        val light = { shader: RuntimeShader -> shader.setFloatUniform("glow", glow) }
        // Nothing but light moves on the wall.
        piece.draw(WALL, 0f, 0f, x(FROM) + 2, height, light)
        for (i in 0 until COUNT) {
            val top = if (i == 0) 0f else y((face[i * 4 - 3] + face[i * 4 + 1]) / 2)
            val bottom = if (i == COUNT - 1) height else y((face[i * 4 + 1] + face[i * 4 + 5]) / 2) + 2
            gather(i)
            val coat = { shader: RuntimeShader ->
                light(shader)
                shader.setFloatUniform("face", near[0]); shader.setFloatUniform("ears", near[1]); shader.setFloatUniform("pose", near[2])
                shader.setFloatUniform("flick", near[3]); shader.setFloatUniform("turn", turn); shader.setFloatUniform("body", bodies)
                shader.setFloatUniform("muscle", muscles)
                shader.setFloatUniform("touch", touch); shader.setFloatUniform("fur", fur)
            }
            if (bottom > 0 && top < height) piece.draw(BODY, x(FROM), top, width, bottom, coat)
            // The eyes, where the head has carried them.
            val middleX = (eyes[i * 4] + eyes[i * 4 + 2]) / 2 + pose[i * 4] * 46 + body[i * 4] + tip(i, 0)
            val middleY = (eyes[i * 4 + 1] + eyes[i * 4 + 3]) / 2 + pose[i * 4 + 1] * 46 + body[i * 4 + 1] + tip(i, 1)
            piece.draw(EYES, x(middleX - 142), y(middleY - 122), minOf(x(middleX + 142), width), y(middleY + 122)) { shader ->
                coat(shader)
                shader.setFloatUniform("shut", closed[i * 2] - i * 320, closed[i * 2 + 1])
                shader.setFloatUniform("eyes", eyes[i * 4], eyes[i * 4 + 1], eyes[i * 4 + 2], eyes[i * 4 + 3])
                shader.setFloatUniform("look", look[i * 4], look[i * 4 + 1], look[i * 4 + 2], look[i * 4 + 3])
                shader.setFloatUniform("lean", leanX.coerceIn(-1f, 1f), leanY.coerceIn(-1f, 1f))
                shader.setFloatUniform("ball", kittenBalls[i])
                shader.setFloatUniform("tilt", cos(face[i * 4 + 2]), sin(face[i * 4 + 2]))
            }
        }
    }

    /** Where the neck is: below the face, along its own tilt. */
    private fun neck(i: Int, axis: Int): Float = face[i * 4 + axis] + (NECK * if (axis == 0) -sin(face[i * 4 + 2]) else cos(face[i * 4 + 2])).toFloat()
    /** How far the middle of the eyes moves when the head tips from the neck. */
    private fun tip(i: Int, axis: Int): Float {
        val dx = (eyes[i * 4] + eyes[i * 4 + 2]) / 2 - neck(i, 0); val dy = (eyes[i * 4 + 1] + eyes[i * 4 + 3]) / 2 - neck(i, 1)
        val c = cos(pose[i * 4 + 2]); val s = sin(pose[i * 4 + 2])
        return if (axis == 0) dx * c - dy * s - dx else dx * s + dy * c - dy
    }

    /** A pixel is moved only by the kitten of its band and the ones above and below it. A missing neighbour is far away. */
    private fun gather(i: Int) {
        for (n in 0..2) {
            val k = i + n - 1
            if (k !in 0 until COUNT) { muscles.fill(0f, n * 4, n * 4 + 4); near[0].fill(-9000f, n * 4, n * 4 + 4); near[1].fill(-9000f, n * 4, n * 4 + 4); near[2].fill(0f, n * 4, n * 4 + 4); bodies.fill(0f, n * 4, n * 4 + 4); continue }
            muscles.put(n * 4, motion[k].pads, motion[k].jaw, k * 200.0 + 100 - (face[k * 4 + 1].toInt() / 4), kittens[k].petted.ease)
            for (j in 0..3) { bodies[n * 4 + j] = body[k * 4 + j]; near[0][n * 4 + j] = face[k * 4 + j]; near[1][n * 4 + j] = ears[k * 4 + j]; near[2][n * 4 + j] = pose[k * 4 + j] }
            for (ear in 0..1) { near[3][n * 4 + ear * 2] = cos(flick[k * 2 + ear]); near[3][n * 4 + ear * 2 + 1] = sin(flick[k * 2 + ear]) }
            turn[n * 4] = cos(pose[k * 4 + 2]); turn[n * 4 + 1] = sin(pose[k * 4 + 2]); turn[n * 4 + 2] = neck(k, 0); turn[n * 4 + 3] = neck(k, 1)
        }
    }

    override fun DrawScope.details(pictures: List<Bitmap>) {
        val scale = maxOf(size.width / WIDE, size.height / 2370)
        for (i in 0 until DUST) {
            val place = Offset(size.width - (WIDE - dust[i * 4]) * scale, size.height / 2 + (dust[i * 4 + 1] - 1185) * scale)
            val radius = dust[i * 4 + 2] * scale
            drawCircle(Brush.radialGradient(.25f to SUNLIT, 1f to Color.Transparent, center = place, radius = radius), radius, place, alpha = dust[i * 4 + 3] * .5f)
        }
    }

    internal companion object { val SUNLIT = Color(0xFFFFEDCC); const val COUNT = 5; const val SLEEPY = 2; const val SWAY = .75; const val NECK = 190.0; /** How high the ink of Voice Chat runs. */ const val INK = 900f; const val PART = 13.0; const val DUST = 16; const val WALL = 0; const val BODY = 1; const val EYES = 2
        const val TOGETHER = 0; const val WATCHES = 1; const val RESTS = 2 /* and 3: looks about */
        /** The width of the picture, and where the kittens begin; they go on to its right edge. */
        const val WIDE = 1064f; const val FROM = 500f }

    // Measured on the artwork: the middle, tilt and depth of each face, its eyes, its ears, where the picture of its closed eyes belongs, and its eyeballs.
    private val face = floatArrayOf(898f, 373f, -0.4873f, 0.3686f, 901f, 766f, -0.4891f, 0.4510f, 862f, 1172f, -0.6294f, 0.5020f, 885f, 1658f, -0.5739f, 0.5255f, 875f, 2166f, -0.7587f, 0.6431f)
    private val eyes = floatArrayOf(848f, 382f, 965f, 320f, 847f, 777f, 971f, 711f, 821f, 1187f, 924f, 1112f, 837f, 1673f, 953f, 1598f, 839f, 2190f, 935f, 2099f)
    private val ears = floatArrayOf(685f, 303f, 945f, 153f, 680f, 688f, 965f, 518f, 643f, 1130f, 893f, 970f, 661f, 1598f, 906f, 1408f, 659f, 2144f, 864f, 1944f)
    private val closed = floatArrayOf(746f, 191f, 749f, 584f, 712f, 989f, 735f, 1475f, 727f, 1984f)
    // The measured eyeball geometry never changes. Split once rather than allocate in every eye draw.
    private val balls = floatArrayOf(0f, 2f, 31f, 26.5f, -3f, -2f, 28f, 26.5f, 0f, 0f, 28f, 28f, -2f, -2f, 28f, 28f, -4f, 0f, 33f, 26.5f, -1f, 0f, 28f, 26.5f, 0f, 0f, 35f, 30.5f, -2f, 0f, 32f, 31.5f, 0f, 0f, 33f, 28.5f, -2f, 0f, 31f, 29.5f)
    private val kittenBalls = Array(COUNT) { balls.copyOfRange(it * 8, it * 8 + 8) }
}

/** A wood in the mist: gusts, three layers of diffuse fog, birds and falling leaves. */
internal class MistScene : LiveScene {
    private var now = 0.0
    private val wind = FloatArray(8)
    private val gusts = FloatArray(2)
    private val drift = FloatArray(SHEETS * 4)
    private val bird = FloatArray(28)
    private val fall = FloatArray(44)
    private val turn = FloatArray(44)

    override fun advance(seconds: Double, finger: FloatArray?) {
        val t = seconds; now = t
        wind.put(0, phase(t * 1.15).toDouble(), phase(t * .9).toDouble(), phase(t * 2.6).toDouble(), phase(t * 2.2).toDouble())
        wind.put(4, phase(t * 6.3).toDouble(), phase(t * 5.4).toDouble(), phase(t * 4.4).toDouble(), 0.0)
        gusts[0] = cells(-t * .42); gusts[1] = cells(t * .05)
        for (i in 0 until SHEETS) {
            val speed = .050 + i * .045; val slot = i + 1.0
            val x = slot * 13.7 - t * speed; val y = slot * 5.1 + t * speed * .12
            drift[i * 4] = cells(x); drift[i * 4 + 1] = cells(y)
            drift[i * 4 + 2] = cells(x * 1.8 + t * .05 + slot); drift[i * 4 + 3] = cells(y * 1.8 - t * .04 + slot)
        }
        flock(t)
        for (i in 0 until 11) {
            val h = chance(i, 2); val near = chance(i, 8); val big = near * near * near
            val life = t / blend(15.0, 7.0, big) + chance(i, 5); val lap = floor(life); val u = life - lap
            val angle = u * blend(9.0, 20.0, h) + i
            fall.put(i * 4, blend(-120.0, 1300.0, u) + 80 * sin(u * 8 + i), blend(150.0, 1900.0, chance(i.toDouble(), lap + .5)) + u * 760 + 90 * sin(u * 11 + i * 2), cos(angle), sin(angle))
            turn.put(i * 4, blend(20.0, 74.0, big), cos(u * blend(24.0, 44.0, h) + i * 3), big, ease(.0, .05, u))
        }
    }

    /** Seven birds in a loose V cross twice a minute; they beat their wings and glide in turn. */
    private fun flock(t: Double) {
        val trip = t / 31 + .3; val lap = floor(trip); val u = (trip - lap) * 31
        val height = 420 + 170 * chance(lap, 3.0)
        for (i in 0 until 7) {
            val side = if (i < 4) i else 3 - i
            val h = chance(i.toDouble(), lap)
            val beat = blend(.35, sin(t * 7.4 + i * 1.9 + h * 4), ease(-.2, .5, sin(t * .5 + i)))
            bird.put(i * 4, -160 + u * 66 - abs(side) * (40 + 14 * h), height - u * 7 + side * 25 + 14 * h + 7 * sin(t * .7 + i * 2), beat, 0.0)
        }
    }

    @RequiresApi(33) override fun paint(width: Float, height: Float, leanX: Float, leanY: Float, piece: LivePiece) = piece.draw(0, 0f, 0f, width, height) { shader ->
        shader.setFloatUniform("cam", (9 * sin(now * .21)).toFloat() + leanX * 12f, (5 * sin(now * .17 + 1)).toFloat() + leanY * 12f)
        shader.setFloatUniform("wind", wind); shader.setFloatUniform("gusts", gusts); shader.setFloatUniform("drift", drift)
    }

    private val wings = Path()
    private val paint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val source = Rect(0, 0, LEAF, LEAF)
    private val target = RectF()

    override fun DrawScope.details(pictures: List<Bitmap>) {
        val scale = maxOf(size.width / 1152, size.height / 2496) * 1.045f
        fun x(a: Float) = (a - 576) * scale + size.width / 2
        fun y(a: Float) = (a - 1248) * scale + size.height / 2
        for (i in 0 until 7) {
            val up = -bird[i * 4 + 2] * 9
            wings.rewind()
            wings.moveTo(x(bird[i * 4] - 16), y(bird[i * 4 + 1] + up)); wings.quadraticTo(x(bird[i * 4] - 7), y(bird[i * 4 + 1] + up * .15f), x(bird[i * 4]), y(bird[i * 4 + 1]))
            wings.quadraticTo(x(bird[i * 4] + 7), y(bird[i * 4 + 1] + up * .15f), x(bird[i * 4] + 16), y(bird[i * 4 + 1] + up))
            drawPath(wings, BIRD, style = Stroke(2.6f * scale, cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
        val leaves = pictures.last()
        val canvas = drawContext.canvas.nativeCanvas
        for (i in 0 until 11) {
            val wide = turn[i * 4] * scale; val tilt = turn[i * 4 + 1]; val big = turn[i * 4 + 2]
            // Close to the lens a leaf is out of focus; far away the air is in front of it.
            val soft = (big * 4).toInt().coerceAtMost(3); source.offsetTo(soft * LEAF, 0)
            val haze = .16f + .32f * (1 - big); val light = (.91f + .15f * tilt) * (1 - haze)
            paint.colorFilter = ColorMatrixColorFilter(floatArrayOf(light, 0f, 0f, 0f, 194 * haze, 0f, light, 0f, 0f, 155 * haze, 0f, 0f, light, 0f, 153 * haze, 0f, 0f, 0f, 1f, 0f))
            paint.alpha = (255 * turn[i * 4 + 3] * (.96f - .16f * big)).toInt()
            canvas.save()
            canvas.translate(x(fall[i * 4]), y(fall[i * 4 + 1])); canvas.rotate(Math.toDegrees(kotlin.math.atan2(fall[i * 4 + 3], fall[i * 4 + 2]).toDouble()).toFloat())
            target.set(-wide, -wide * maxOf(.16f, abs(tilt)), wide, wide * maxOf(.16f, abs(tilt)))
            canvas.drawBitmap(leaves, source, target, paint)
            canvas.restore()
        }
    }

    private companion object { const val SHEETS = 3; const val LEAF = 128; val BIRD = Color(0x9E4D303A) }
}

private fun FloatArray.put(at: Int, a: Double, b: Double, c: Double, d: Double) {
    this[at] = a.toFloat(); this[at + 1] = b.toFloat(); this[at + 2] = c.toFloat(); this[at + 3] = d.toFloat()
}

internal fun liveScene(id: String): LiveScene = when (id) {
    "live:when_the_rain_remembers" -> RainScene()
    "live:rose_in_the_mist" -> MistScene()
    "live:a_parliament_of_kittens" -> KittenScene()
    else -> error("No scene for $id")
}

/** The AGSL of the living wallpapers. */
internal object LiveWallpaperShaders {
    private const val COMMON = """
        uniform shader grain;   // tiles without a seam; 32 cells across
        uniform float2 size;
        uniform float seed;
        float hash(float2 p) { float3 q = fract(float3(p.x, p.y, p.x)*0.1031); q += dot(q, q.yzx+33.33); return fract((q.x+q.y)*q.z); }
        float noise(float2 p) { return float(grain.eval(fract(p/32.0)*256.0).r); }
        float fbm(float2 p) { return float(grain.eval(fract(p/32.0)*256.0).g); }
    """

    /** The photograph, and the soft light of a window on the kittens. Bright fur takes less of it, so it never turns to plain white. */
    private const val LIGHT = """
        uniform shader photo;
        uniform shader depth;
        uniform float2 glow;      // the middle of the light
        const float2 ART = float2(1064.0, 2370.0);
        half3 view(float2 a) { return photo.eval(clamp(a, float2(1.0), ART-float2(1.0))).rgb; }
        float nearness(float2 a) { return float(depth.eval(clamp(a*0.25, float2(1.0), ART*0.25-float2(1.0))).r); }
        float2 place(float2 p) { float s = max(size.x/ART.x, size.y/ART.y); return float2(ART.x-(size.x-p.x)/s, (p.y-size.y*0.5)/s+ART.y*0.5); }
        half4 lit(half3 c, float2 a, float z) {
            float2 d = (a-glow)/float2(360.0, 620.0);
            float bright = dot(float3(c), float3(0.333));
            float sun = 0.62*exp(-dot(d, d))*(0.50+0.50*smoothstep(0.20, 0.55, z))*(1.0-0.85*smoothstep(0.38, 0.80, bright));
            return half4(clamp(c*(half3(0.935, 0.915, 0.905)+half3(0.88, 0.68, 0.40)*half(sun)), half3(0.0), half3(1.0)), 1.0);
        }
    """
    private const val WALL = """
        half4 main(float2 p) { float2 a = place(p); return lit(view(a), a, nearness(a)); }
    """

    /** Heads turn as solid shapes, over their depth. One kitten and its neighbours. */
    private const val BODY = """
        uniform shader rig;
        uniform float4 muscle[3]; // pads, jaw, atlas row offset, pressure
        uniform float4 face[3];   // centre of the head, tilt of the face, depth of the head
        uniform float4 ears[3];   // left ear, right ear
        uniform float4 pose[3];   // yaw, pitch, roll, breath
        uniform float4 flick[3];  // how far each ear has turned
        uniform float4 turn[3];   // how far the head tips, and the neck it tips from
        uniform float4 body[3];   // how far the body leans, how far its fur trails behind
        uniform float4 touch;     // the hand, and which way it combs
        uniform float4 fur;       // the air in the fur, how firmly the hand lies on it
        float2 spin(float2 d, float2 t) { return float2(d.x*t.x-d.y*t.y, d.x*t.y+d.y*t.x); }
        float2 still(float2 a, float z) {
            float2 move = float2(0.0); float2 trail = float2(0.0); float skin = 1.0;
            for (int i = 0; i < 3; i++) {
                float2 d = a-face[i].xy; float r = length(d*float2(1.0, 1.08));
                if (r > 380.0) continue;
                // Blender skin response, one 148 x 200 tile per kitten. Both eye and coat passes
                // invert the same pose. The relief includes the muzzle and the bridge of the nose.
                float2 uv = float2(a.x*.25-118.0, a.y*.25+muscle[i].z);
                float3 weights = float3(rig.eval(uv).rgb);
                float head = 1.0-smoothstep(145.0, 317.0, r);
                float lever = 180.0*weights.r;
                float2 rotate = spin(a-turn[i].zw, turn[i].xy)-(a-turn[i].zw);
                move += head*(rotate + pose[i].xy*10.0) + pose[i].xy*float2(.265,.225)*lever;
                // Whisker pads fan out symmetrically. The lower jaw follows the breath and
                // settles later. Work relative to each kitten's tilted eye line.
                if (r < 175.0) {
                    float2 axis = float2(cos(face[i].z),sin(face[i].z));
                    float2 local = spin(d,float2(axis.x,-axis.y));
                    float2 chin = (local-float2(0.0,88.0))/float2(63.0,36.0);
                    float2 nose = (local-float2(0.0,30.0))/float2(25.0,21.0);
                    float pads = weights.b*muscle[i].x;
                    float2 delta = float2(clamp(local.x/32.0,-1.0,1.0)*pads,
                        muscle[i].y*exp(-dot(chin,chin))-.52*pads-.36*muscle[i].x*exp(-dot(nose,nose)));
                    delta.y -= 3.2*muscle[i].w*head;
                    move += spin(delta,axis)*(1.0-smoothstep(134.0,175.0,r));
                }
                // The body leads, and carries the head.
                float2 low = d-float2(45.0, 85.0);
                move += body[i].xy*(1.0-(1.0-head)*smoothstep(170.0, 320.0, length(low)));
                trail += body[i].zw*smoothstep(80.0, 190.0, r)*(1.0-smoothstep(260.0, 400.0, r));
                skin = min(skin, smoothstep(85.0, 185.0, r));
                // Breathing lifts the chest below the head.
                float2 chest = d-float2(60.0, 190.0);
                move += pose[i].w*(exp(-dot(chest, chest)/26000.0)*(normalize(chest+0.01)*3.5+float2(-1.5, -5.0))+head*float2(-0.6, -2.6));
                // An ear turns about its root.
                float2 e = a-ears[i].xy; float2 stem = ears[i].xy+(face[i].xy-ears[i].xy)*0.42;
                float which = 1.0-smoothstep(96.0,162.0,length(e));
                move += weights.g*which*(spin(a-stem, flick[i].xy)-(a-stem));
                stem = ears[i].zw+(face[i].xy-ears[i].zw)*0.42;
                move += weights.g*(1.0-which)*(spin(a-stem, flick[i].zw)-(a-stem));
            }
            // Fur: it stirs in the air, trails behind a turn, and is parted and combed by a hand. Eyes and nose keep their shape.
            half4 air = grain.eval(fract((a*0.043+fur.xy)/32.0)*256.0); float2 tuft = float2(air.r, air.b)-0.5;
            float2 at = a-touch.xy; float hand = exp(-dot(at, at)/15000.0);
            // Single hairs lean with their tuft, each a little differently, so a coat never slides as one sheet.
            half4 hairs = grain.eval(fract((float2(a.x*0.21, a.y*0.13)+tuft*0.8-fur.yx*1.7)/32.0)*256.0); float2 hair = float2(hairs.b, hairs.r)-0.5;
            move += smoothstep(0.03, 0.22, z)*skin*(hair*(2.2+0.22*length(trail)+3.0*hand*fur.z)+tuft*(5.0+11.0*hand*fur.z)+trail*(0.7+1.2*tuft.x)+hand*(touch.zw*(0.8+tuft.y)+at*0.07*fur.z));
            return a-move*(1.0-smoothstep(ART.x-64.0, ART.x-4.0, a.x));   // where they hold on, nothing slips
        }
    """
    private const val HEAD = """
        half4 main(float2 p) { float2 a = place(p); float z = nearness(a); return lit(view(still(a, z)), a, z); }
    """

    /** Lids close over real eyes. What they draw over them is the same fur, and [asleep] holds it as it lies when they are shut. */
    private const val EYES = """
        uniform shader asleep;
        uniform float4 eyes;
        uniform float2 shut;      // where the closed eyes belong
        uniform float4 look;      // gaze, lid, pupil
        uniform float2 tilt;
        uniform float2 lean;      // how the phone is held
        uniform float4 ball[2];   // each eyeball: its middle from the eye, half its width and height
        // Fur that hangs between a rim and a side which stays: at both ends as it was, and stretched in the middle.
        float hung(float y, float rim, float home, float side) { float k = clamp((y-rim)/(side-rim), 0.0, 1.0); return k > 0.0 ? y-rim+home-(home-rim)*k*k*(3.0-2.0*k) : home; }
        half4 main(float2 p) {
            float2 a = place(p); float z = nearness(a); float2 b = still(a, z); half3 c = view(b);
            float2 left = b-eyes.xy; float2 right = b-eyes.zw;
            float2 at = dot(left, left) < dot(right, right) ? eyes.xy : eyes.zw;
            float2 d = spin(b-at, float2(tilt.x, -tilt.y)); float r = length(d);
            bool one = at.x == eyes.x; float4 o = one ? ball[0] : ball[1]; float2 q = (d-o.xy)/o.zw;
            if (r < 64.0) {
                // The eyeball rolls under the lids, and the pupil opens and closes.
                float2 e = (d-look.xy*6.5*(1.0-smoothstep(19.0, 31.0, r)))/(1.0+look.w*(1.0-smoothstep(4.0, 24.0, r)));
                c = mix(c, view(at+spin(e, tilt)), half(1.0-smoothstep(28.0, 33.0, r)));
                // The window mirrors in the wet eye and slides over it as the phone tilts, with a faint answer opposite.
                float2 held = spin(lean, float2(tilt.x, -tilt.y));
                float2 shine = q-float2(-0.16, -0.30)-held*float2(0.50, 0.42); float2 echo = q-float2(0.30, 0.42)+held*float2(0.34, 0.26);
                float wet = 0.50*(1.0-smoothstep(0.03, 0.22, length(shine*float2(1.0, 0.75))))+0.10*exp(-dot(shine, shine)*14.0)+0.14*exp(-dot(echo, echo)*9.0);
                c += half3(0.96, 0.98, 1.0)*half(wet*(1.0-smoothstep(0.72, 0.95, length(q))));
            }
            // The lids. Each is the kitten's own fur, hung on a rim that travels: the rim keeps its shape, and the fur behind it
            // stretches as far as the brow and the cheek. Nothing beside the eye moves, so there is no edge to see.
            // The outer canthus lags the inner one slightly. Both eyes seal at full closure.
            float lid = look.z + (one ? .11 : -.11)*look.z*(1.0-look.z);
            float t = q.x/1.42;
            if (lid > 0.0 && abs(t) < 1.0 && d.y > -80.0 && d.y < 70.0) {
                float bell = 1.0-t*t; float arch = 1.03*bell*sqrt(sqrt(bell))*(1.0+0.55*t*t)*o.w;
                float shutAt = o.y+(one ? 0.426 : -0.426)*o.w*t*bell+0.30*o.w*bell*sqrt(bell);
                float upper = mix(o.y-arch, shutAt, lid); float lower = mix(o.y+arch, shutAt, smoothstep(0.15, 1.0, lid));
                // The corners close first.
                float seam = (upper+lower)*0.5; float pin = smoothstep(0.34, 0.96, abs(t))*smoothstep(0.05, 0.75, lid); upper = mix(upper, seam, pin); lower = mix(lower, seam, pin);
                bool above = d.y < seam; float side = above ? -80.0 : 70.0; float rim = above ? upper : lower;
                float own = hung(d.y, rim, above ? o.y-arch : o.y+arch, side); float nap = hung(d.y, rim, shutAt, side);
                half3 fold = mix(view(at+spin(float2(d.x, own), tilt)), asleep.eval(at+spin(float2(d.x, nap), tilt)-shut).rgb, half(smoothstep(0.05, 0.7, lid)));
                float gap = smoothstep(-1.2, 1.2, d.y-upper)*smoothstep(-1.2, 1.2, lower-d.y)*smoothstep(0.0, 3.5, lower-upper);
                c *= half(1.0-0.45*exp(-max(d.y-upper, 0.0)/8.0)*gap*smoothstep(0.0, 0.25, lid)*(1.0-smoothstep(0.85, 1.05, length(q))));   // its shadow on the eye
                float join = smoothstep(.0,.085,lid)*(1.0-smoothstep(.88,1.0,abs(t)));
                c = mix(c, mix(fold, c, half(gap)), half(join));
                c *= half(1.0-0.42*exp(-(d.y-lower)*(d.y-lower)*0.22)*smoothstep(0.0, 0.3, lid)*(1.0-smoothstep(0.36, 0.76, abs(t))));   // the wet rim of the lower lid
                // Where the lids touch it is dark, in the kitten's own colour: widest in the middle, gone before the corners, and soft
                // on both sides. The fur below shows through, so it is nowhere a drawn line.
                float ends = 1.0-smoothstep(0.10, 0.84, abs(t)); float shown = smoothstep(0.05, 0.8, lid); float from = d.y-upper-0.3; float wide = from/(0.9+1.1*ends);
                // The full lid catches a little light above it; without that a black kitten would close its eyes unseen.
                c += half3(0.050, 0.047, 0.045)*half(shown*ends*(exp(-(from+8.0)*(from+8.0)*0.028)+0.7*exp(-(from-5.0)*(from-5.0)*0.16)));
                float dark = shown*smoothstep(0.0, 0.35, ends)*(0.60*exp(-wide*wide*0.62)+0.24*exp(-from*from*0.032));
                c *= half3(1.0)-half3(0.84, 0.95, 1.0)*half(dark);
            }
            return lit(c, a, z);
        }
    """

    /** One photograph and its depth: near things move against far ones, and mist hides only what is behind it. */
    private const val MIST = """
        uniform shader photo;
        uniform shader depth;
        uniform float2 cam;      // the camera breathes, and follows the hand
        uniform float4 wind[2];  // phases of the boughs, the twigs and the leaves
        uniform float2 gusts;
        uniform float4 drift[3]; // three sheets of mist: where each one is, and where its swirl is
        const float2 ART = float2(1152.0, 2496.0);
        half3 view(float2 a) { return photo.eval(clamp(a, float2(1.0), ART-float2(1.0))).rgb; }
        float nearness(float2 a) { return float(depth.eval(clamp(a*0.25, float2(1.0), ART*0.25-float2(1.0))).r); }
        // A sheet of mist, folded by its own slow swirl.
        float sheet(float2 a, float4 at) {
            float2 q = a*float2(0.00135, 0.0026);
            half4 swirl = grain.eval(fract((q*1.8+at.zw)/32.0)*256.0);
            return fbm(q+at.xy+(float2(swirl.r, swirl.b)-0.5)*0.75);
        }
        half4 main(float2 p) {
            float s = max(size.x/ART.x, size.y/ART.y)*1.045;
            float2 a = (p-size*0.5)/s+ART*0.5;
            // Filter the depth silhouette before moving it. A hard depth step dragged a second
            // dark edge across fine branches when the camera and wind pointed opposite ways.
            float2 offset = float2(6.0,0.0);
            float z = .4*nearness(a)+.15*(nearness(a+offset)+nearness(a-offset)
                + nearness(a+offset.yx)+nearness(a-offset.yx));
            float2 b = a-.46*cam*(z-0.35);
            // Gusts cross from the left. Boughs swing, twigs follow, leaves tremble.
            float gust = noise(float2(b.x*0.0016, b.y*0.0009)+gusts); gust = gust*gust*1.5+0.10;
            // Shared wind field. Only foliage attenuates the wind at its attachment points.
            float sway = 0.12+0.58*(gust-0.10);
            float close = smoothstep(0.45, 0.85, z); float reach = mix(0.10, 1.0, close)*smoothstep(0.08, 0.3, z);
            float ph = noise(b*0.0036)*10.0; float ph2 = noise(b*0.0125+31.0)*9.0;   // slow enough that a leaf moves as one piece
            float2 bend = float2(4.0*sway+6.0*sway*sin(wind[0].x+b.y*0.0022), 8.0*sway*sin(wind[0].y+b.x*0.003));
            float2 twig = 3.1*sway*float2(sin(wind[0].z+ph), cos(wind[0].w+ph*1.3));
            float2 tremble = 1.3*sway*float2(sin(wind[1].x+ph2), cos(wind[1].y+ph2*1.2))*close;
            half3 c = view(b-(bend+twig+tremble)*reach*.68);
            // Leaves that turn in the wind catch the sky.
            c *= half(1.0+0.047*close*sway*sin(wind[1].z+ph2));
            // A diffuse sky lifts the darkest foliage without flattening midtones.
            float luma = dot(float3(c),float3(.2126,.7152,.0722));
            c += half3(.069,.052,.060)*half(1.0-smoothstep(.035,.29,luma));
            // Three sheets of mist hang at three distances. Each one hides only what is behind it.
            half3 air = mix(half3(0.70, 0.50, 0.51), half3(0.82, 0.71, 0.69), half(1.0-smoothstep(200.0, 1700.0, a.y)));
            for (int i = 0; i < 3; i++) {
                float n = float(i); float at = 0.12+n*0.30;
                float f = sheet(a-cam*(at-0.35), drift[i]);
                float body = smoothstep(0.27, 0.83, f)*(1.0-smoothstep(at-0.05, at+0.13, z));
                float low = mix(0.30, 1.0, smoothstep(350.0, 1500.0, a.y))*mix(0.88, 0.52, n/2.0);
                // Fog only scatters light into darker trees. Moving noise cannot cut dark holes in the sky.
                half3 scattered = max(c,air*half(1.0-0.045*n));
                c = mix(c, scattered, half(body*low*.48));
            }
            c += half((hash(p)-0.5)*0.0035);
            return half4(clamp(c, half3(0.0), half3(1.0)), 1.0);
        }
    """

    /** The programs of a live wallpaper, in the order in which its scene numbers them. */
    fun source(id: String): List<String> = when (id) {
        "live:when_the_rain_remembers" -> listOf(COMMON + RainScene.RAIN)
        "live:a_parliament_of_kittens" -> listOf(COMMON + LIGHT + WALL, COMMON + LIGHT + BODY + HEAD, COMMON + LIGHT + BODY + EYES)
        "live:rose_in_the_mist" -> listOf(COMMON + MIST)
        else -> emptyList()
    }
}
