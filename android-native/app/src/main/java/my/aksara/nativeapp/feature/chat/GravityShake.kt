package my.aksara.nativeapp.feature.chat

import android.view.Surface
import kotlin.math.exp
import kotlin.math.sqrt

/**
 * Recognises a deliberate shake in raw accelerometer samples (m/s², any sampling rate).
 *
 * A shake is a back-and-forth: strong acceleration that reverses direction several times in quick succession. That is
 * what separates it from other motion. Walking stays below the strength limit, picking up or putting down the phone
 * is one push and one stop, turning the phone moves gravity slowly in one direction, and a knock or typing is over
 * within one swing.
 */
internal class ShakeDetector {
    private var lastNanos = 0L
    private var gx = 0f; private var gy = 0f; private var gz = 0f
    // The strongest sample of the swing in progress and the direction of the last completed swing.
    private var swingX = 0f; private var swingY = 0f; private var swingZ = 0f; private var swing = 0f
    private var swingNanos = 0L
    private var swings = 0
    private var firstSwingNanos = 0L
    private var quietUntil = 0L
    /** Direction (device axes, unit length) of the last push of an accepted shake. */
    var directionX = 0f; private set
    var directionY = 0f; private set

    fun reset() { lastNanos = 0L; clearSwings() }
    private fun clearSwings() { swings = 0; swing = 0f; swingNanos = 0L }

    /** Ignore everything until [nanos], for example while a finger scrolls or just after bubbles returned. */
    fun mute(nanos: Long) { if (nanos > quietUntil) quietUntil = nanos; clearSwings() }

    fun update(nanos: Long, x: Float, y: Float, z: Float): Boolean {
        val dt = (nanos - lastNanos) / 1e9f
        if (lastNanos == 0L || dt <= 0f || dt > .5f) {
            // First sample, or a gap after the sensor was off: gravity is unknown, so start from this sample.
            lastNanos = nanos; gx = x; gy = y; gz = z; clearSwings()
            return false
        }
        lastNanos = nanos
        val k = 1f - exp(-dt / GRAVITY_SECONDS)
        gx += (x - gx) * k; gy += (y - gy) * k; gz += (z - gz) * k
        if (nanos < quietUntil) return false
        val lx = x - gx; val ly = y - gy; val lz = z - gz
        val strength = sqrt(lx * lx + ly * ly + lz * lz)
        if (swings > 0 && nanos - swingNanos > MAX_SWING_NANOS) clearSwings()
        if (strength < STRENGTH) return false
        val opposite = swing > 0f && (lx * swingX + ly * swingY + lz * swingZ) < OPPOSITE * strength * swing
        if (swing == 0f || opposite) {
            // A reversal faster than a hand can move is a knock or vibration; start over from it.
            if (opposite && nanos - swingNanos < MIN_SWING_NANOS) { clearSwings(); return false }
            if (swings == 0) firstSwingNanos = nanos
            swings++; swingX = lx; swingY = ly; swingZ = lz; swing = strength; swingNanos = nanos
            if (swings >= SWINGS) {
                val accepted = nanos - firstSwingNanos <= WINDOW_NANOS
                val length = sqrt(lx * lx + ly * ly).coerceAtLeast(1e-3f)
                directionX = lx / length; directionY = ly / length
                clearSwings()
                return accepted
            }
        } else if (strength > swing) {
            swingX = lx; swingY = ly; swingZ = lz; swing = strength
        }
        return false
    }

    private companion object {
        const val GRAVITY_SECONDS = .45f
        /** Above ordinary walking (about 2–5 m/s²), below a relaxed wrist shake (about 10 m/s² and more). */
        const val STRENGTH = 7f
        const val SWINGS = 5
        const val OPPOSITE = -.5f
        const val MIN_SWING_NANOS = 45_000_000L
        const val MAX_SWING_NANOS = 420_000_000L
        const val WINDOW_NANOS = 1_500_000_000L
    }
}

/**
 * Decides when the reader has stopped playing with the fallen bubbles. Only the hand counts: a push, a shake or a real
 * turn of the phone. Sensor noise, tremor, slow drift, a phone that lies flat or is simply held at an angle, and the
 * pile's own motion never do, so none of them can keep the bubbles away from home.
 */
internal class GravityIdle {
    private var lastNanos = 0L
    private var gx = 0f; private var gy = 0f; private var gz = 0f
    // The attitude the phone is judged against. It follows slowly, which is what absorbs drift.
    private var rx = 0f; private var ry = 0f; private var rz = 0f
    private var push = 0f; private var turning = 0f
    /** When the reader last did something. Sensor timestamps may use another clock, so the caller reports it. */
    var activeNanos = 0L; private set

    fun begin(now: Long) { activeNanos = now; lastNanos = 0L; push = 0f; turning = 0f }
    fun touched(now: Long) { if (now > activeNanos) activeNanos = now }
    fun leftNanos(now: Long): Long = IDLE_NANOS - (now - activeNanos)

    /** One accelerometer sample (m/s²). Returns true when it shows deliberate movement. */
    fun update(nanos: Long, x: Float, y: Float, z: Float): Boolean {
        if (!x.isFinite() || !y.isFinite() || !z.isFinite()) return false
        val dt = (nanos - lastNanos) / 1e9f
        if (lastNanos == 0L || dt <= 0f || dt > .5f) {
            lastNanos = nanos; gx = x; gy = y; gz = z; rx = x; ry = y; rz = z; push = 0f; turning = 0f
            return false
        }
        lastNanos = nanos
        val fast = 1f - exp(-dt / ATTITUDE_SECONDS)
        var lx = x - gx; var ly = y - gy; var lz = z - gz
        // One knock or a noisy sample is not a gesture, a sustained push is: strength is limited, then averaged.
        val strength = sqrt(lx * lx + ly * ly + lz * lz)
        if (strength > KNOCK) { val k = KNOCK / strength; lx *= k; ly *= k; lz *= k }
        gx += lx * fast; gy += ly * fast; gz += lz * fast
        push += (minOf(strength, KNOCK) - push) * (1f - exp(-dt / PUSH_SECONDS))
        val slow = 1f - exp(-dt / DRIFT_SECONDS)
        rx += (gx - rx) * slow; ry += (gy - ry) * slow; rz += (gz - rz) * slow
        val tx = gx - rx; val ty = gy - ry; val tz = gz - rz
        turning = if (sqrt(tx * tx + ty * ty + tz * tz) > TURN) turning + dt else 0f
        if (turning < TURN_SECONDS && push < PUSH) return false
        rx = gx; ry = gy; rz = gz; turning = 0f
        return true
    }

    companion object {
        const val IDLE_NANOS = 2_000_000_000L
        private const val ATTITUDE_SECONDS = .15f
        private const val DRIFT_SECONDS = 1.2f
        private const val PUSH_SECONDS = .12f
        /** Change of gravity's direction, m/s²: about 6 degrees within a second or so. */
        private const val TURN = 1f
        /** A turn lasts; the swing that a knock leaves in the filter does not. */
        private const val TURN_SECONDS = .2f
        private const val KNOCK = 12f
        /** Above tremor and the sway of someone walking, below a relaxed shake. */
        private const val PUSH = 4f
    }
}

/**
 * Gravity along the screen plane, from the same samples: x to the right and y down as the user sees the screen,
 * 1 = standard gravity. Lightly smoothed, so a shake still pushes the bubbles while hand tremor does not.
 */
internal class ScreenGravity {
    var x = 0f; private set
    var y = 1f; private set
    private var lastNanos = 0L

    fun reset() { lastNanos = 0L }

    fun update(nanos: Long, deviceX: Float, deviceY: Float, rotation: Int) {
        // The sensor reports the push that holds the phone up, so gravity is the opposite; screen y points down.
        val sx = -screenX(deviceX, deviceY, rotation) / STANDARD
        val sy = screenY(deviceX, deviceY, rotation) / STANDARD
        // Held at a reading angle only part of gravity lies in the screen plane; raise it so bubbles keep their weight,
        // and let it fall to zero when the phone lies flat.
        val plane = sqrt(sx * sx + sy * sy)
        val gain = if (plane < FLAT) 0f else (minOf(plane * TILT_GAIN, MAX_PULL) / plane)
        val dt = (nanos - lastNanos) / 1e9f
        val k = if (lastNanos == 0L || dt <= 0f || dt > .5f) 1f else 1f - exp(-dt / SMOOTH_SECONDS)
        lastNanos = nanos
        x += (sx * gain - x) * k
        y += (sy * gain - y) * k
    }

    companion object {
        private const val STANDARD = 9.80665f
        private const val FLAT = .05f
        private const val TILT_GAIN = 1.4f
        private const val MAX_PULL = 1.25f
        private const val SMOOTH_SECONDS = .07f
        /** Device axes to the axes of the screen as it is currently shown (x right, y up). */
        fun screenX(x: Float, y: Float, rotation: Int): Float = when (rotation) {
            Surface.ROTATION_90 -> -y; Surface.ROTATION_180 -> -x; Surface.ROTATION_270 -> y; else -> x
        }
        fun screenY(x: Float, y: Float, rotation: Int): Float = when (rotation) {
            Surface.ROTATION_90 -> x; Surface.ROTATION_180 -> -y; Surface.ROTATION_270 -> -x; else -> y
        }
    }
}
