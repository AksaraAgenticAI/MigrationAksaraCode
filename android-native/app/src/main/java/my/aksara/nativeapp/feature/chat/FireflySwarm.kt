package my.aksara.nativeapp.feature.chat

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin
import kotlin.math.sqrt

/** Each insect has its own roost, flight velocity and flash phase. Coordinates are viewport fractions. */
internal class FireflySwarm {
    class Fly(i: Int) {
        val phase = i * 2.399963
        val depth = .35 + .65 * ((i * 37 % 41) / 41.0)
        val homeX = .08 + .84 * ((i * 23 % 43) / 43.0)
        val homeY = .39 + .46 * ((i * 17 % 41) / 41.0)
        var x = homeX
        var y = homeY
        var vx = 0.0
        var vy = 0.0
        var glow = 0.0
    }

    val flies = Array(36) { Fly(it) }
    var aspect = .45
    var night = 0.0
    var music = false
    var voice = 0.0
    var energy = 0.0
        private set
    var clock = 0.0
        private set
    var pulse = 0.0
        private set
    var waveX = .5
        private set
    var waveY = .7
        private set
    var waveAge = 3.0
        private set
    val swift get() = touching || waveAge < .75
    private var touching = false
    private var last = Double.NaN
    private var debt = 0.0

    fun advance(seconds: Double, finger: FloatArray?) {
        if (last.isNaN()) last = seconds
        debt += (seconds - last).coerceIn(0.0, .1)
        last = seconds
        if (finger != null) {
            waveX = finger[0].toDouble().coerceIn(0.0, 1.0)
            waveY = finger[1].toDouble().coerceIn(0.0, 1.0)
            if (!touching) waveAge = 0.0
        } else if (touching) {
            waveAge = 0.0
            for (fly in flies) {
                val speed = .22 + .25 * fly.depth
                fly.vx += cos(fly.phase + pulse) * speed * minOf(1.0, 1.0 / aspect)
                fly.vy += sin(fly.phase + pulse) * speed * minOf(1.0, aspect)
            }
        }
        touching = finger != null
        while (debt + 1e-9 >= STEP) {
            step()
            debt -= STEP
        }
    }

    private fun step() {
        clock += STEP
        waveAge = minOf(3.0, waveAge + STEP)
        energy += (voice.coerceIn(0.0, 1.0) - energy) * .08
        pulse = (pulse + STEP * ((if (music) 3.4 else 2.15) + energy)) % (2 * PI)
        val rate = if (touching) 5.0 else 1.75
        val damping = exp(-1.55 * rate * STEP)
        for (fly in flies) {
            val phase = fly.phase
            val orbit = phase + clock * (.46 + fly.depth)
            val radius = .035 + .19 * (1 - fly.depth)
            val tx = if (touching) waveX + cos(orbit) * radius * minOf(1.0, 1.0 / aspect)
                else fly.homeX + .063 * sin(orbit) + .018 * cos(clock * 2.1 + phase)
            val ty = if (touching) waveY + sin(orbit) * radius * minOf(1.0, aspect)
                else fly.homeY + .043 * sin(orbit * 1.17) + .012 * cos(clock * 2.8 + phase)
            fly.vx = (fly.vx + (tx - fly.x) * rate * rate * STEP) * damping
            fly.vy = (fly.vy + (ty - fly.y) * rate * rate * STEP) * damping
            fly.x = (fly.x + fly.vx * STEP).coerceIn(.014, .986)
            fly.y = (fly.y + fly.vy * STEP).coerceIn(.014, .986)
            val flash = .5 + .5 * sin(pulse + phase + .7 * sin(orbit))
            val echo = if (waveAge < 1) (1 - waveAge) * .42 else 0.0
            fly.glow = ((.09 + flash * flash * (.68 + .25 * night) + echo + energy * .36) *
                sqrt(fly.depth)).coerceIn(0.0, 1.0)
        }
    }

    private companion object { const val STEP = 1.0 / 60 }
}
