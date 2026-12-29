package my.aksara.nativeapp.feature.chat

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.sin

/** Positions are fractions of the viewport. The mouth is the root of the skeleton.
 * Integrate at 60 Hz even on the slower drawing clock. Never replay a suspended app's backlog. */
internal class BettaRig {
    var x = .36
        private set
    var y = .595
        private set
    var petalX = .245
        private set
    var petalY = .56
        private set
    var pitch = 0.0
        private set
    var wave = 0.0
        private set
    var clock = 0.0
        private set
    var breath = 0.0
        private set
    var drive = 0.0
        private set
    var voice = 0.0
        private set
    var gaze = 0.0
        private set
    var night = 0.0
    var music = false
    var sound = 0.0
    var singingAt: FloatArray? = null
    var aspect = .45
    private var last = Double.NaN
    private var debt = 0.0
    private var vx = 0.0
    private var vy = 0.0
    private var px = 0.0
    private var py = 0.0
    private var startle = 0.0
    private var hold = 0.0
    private var previousX = 0.0
    private var previousY = 0.0
    private var cooldown = 0.0
    private var bubbleWait = 1.8
    private var next = 0
    class Bubble(var x: Double = 0.0, var y: Double = 0.0, var age: Double = 9.0)
    val bubbles = Array(16) { Bubble() }
    val swift get() = hold > 0 || startle > .1 || abs(vx) + abs(vy) > .15

    fun advance(seconds: Double, finger: FloatArray?) {
        if (last.isNaN()) last = seconds
        debt += (seconds - last).coerceIn(0.0, .1)
        last = seconds
        while (debt + 1e-9 >= STEP) {
            step(finger)
            debt -= STEP
        }
    }

    private fun step(finger: FloatArray?) {
        clock += STEP
        voice += (sound.coerceIn(0.0, 1.0) - voice) * .09
        val rest = if (finger == null && !music && sound == 0.0) night else 0.0
        val pace = 1 - .54 * rest + (if (music) .18 else 0.0) + .26 * voice
        val span = minOf(1.0, .82 / aspect)
        val singer = singingAt
        val visit = cooldown <= 0 && clock % 27.0 in 15.0..23.5 && rest < .7
        var tx = .36 + .087 * sin(clock * .43) + .055 * sin(clock * .217)
        var ty = .57 + .10 * sin(clock * .31 + .25) + .09 * rest - .06 * voice
        startle *= .93
        cooldown -= STEP
        if (finger != null) {
            val fx = finger[0].toDouble().coerceIn(0.0, 1.0)
            val fy = finger[1].toDouble().coerceIn(0.0, 1.0)
            if (hold > 0) {
                val dx = fx - previousX
                val dy = fy - previousY
                if (hypot(dx * aspect, dy) > .052) {
                    startle = 1.0
                    hold = 0.0
                }
                val current = exp(-24 * ((fx - petalX) * (fx - petalX) + (fy - petalY) * (fy - petalY)))
                px += dx * current * 1.6
                py += dy * current * 1.6
            }
            previousX = fx
            previousY = fy
            hold += STEP
            tx = fx + .035 * span
            ty = fy
        } else {
            hold = 0.0
            if (visit) {
                tx = petalX + .075 * span
                ty = petalY + .046 * span * aspect
                if (hypot((x - tx) * aspect, y - ty) < .018 * span * aspect) {
                    px -= .22 * span
                    py -= .075
                    cooldown = 10.0
                    bubbleWait = 0.0
                }
            } else if (singer != null) {
                tx = .55 * tx + .45 * singer[0]
                ty = .55 * ty + .45 * singer[1]
            }
        }
        gaze += (((ty - y) * 9).coerceIn(-1.0, 1.0) - gaze) * .14
        val rate = if (finger != null) 4.6 else if (visit) 2.5 else 1.6 * pace
        vx += ((tx.coerceIn(.10, .78) - x) * rate * rate - 1.85 * rate * vx + 4 * startle) * STEP
        vy += ((ty.coerceIn(.24, .76) - y) * rate * rate - 1.85 * rate * vy) * STEP
        x = (x + vx * STEP).coerceIn(.09, .82)
        y = (y + vy * STEP).coerceIn(.22, .78)
        pitch += ((-vy * 1.4 - gaze * .085).coerceIn(-.39, .39) - pitch) * .067
        drive += ((hypot(vx * aspect, vy) * 4 + startle).coerceIn(0.0, 1.0) - drive) * .085
        wave = (wave + STEP * (2.05 * pace + 5 * drive)) % (2 * PI)
        breath = (breath + STEP * (3.7 * pace + 1.7 * drive)) % (2 * PI)

        px += ((.24 + .095 * sin(.41 * clock) - petalX) * .8 - px * 1.25) * STEP
        py += ((.51 + .09 * sin(.47 * clock + .6) - petalY) * .8 - py * 1.25) * STEP
        petalX = (petalX + px * STEP).coerceIn(.105, .83)
        petalY = (petalY + py * STEP).coerceIn(.15, .82)
        for (bubble in bubbles) if (bubble.age < 5) {
            bubble.age += STEP
            bubble.y -= STEP * (.069 + .009 * bubble.age)
            bubble.x += STEP * .014 * sin(clock * 3 + bubble.age)
        }
        bubbleWait -= STEP
        val held = hold > .55
        if (bubbleWait <= 0 || held && bubbleWait > .3) {
            val bubble = bubbles[next]
            next = (next + 1) % bubbles.size
            bubble.age = 0.0
            bubble.x = if (held) previousX else x
            bubble.y = if (held) previousY else y
            bubbleWait = if (held) .22 else (3.9 + 1.4 * sin(clock * 1.37)) / pace
        }
    }

    private companion object { const val STEP = 1.0 / 60 }
}
