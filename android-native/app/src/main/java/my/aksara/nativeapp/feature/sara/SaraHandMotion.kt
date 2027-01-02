package my.aksara.nativeapp.feature.sara

import kotlin.math.exp
import kotlin.math.sin

/** Anatomical joint profiles. A missing middle or distal joint in an imported VRM
 * cannot shift the identity of another digit, and every joint remains bounded. */
internal fun handJointCurl(grip: Float, offset: Float, digit: Int, joint: Int): Float {
    val profile = if (digit == 0) floatArrayOf(.35f, .70f, .85f)
        else floatArrayOf(.95f, 1.35f, .95f)
    val digitBias = if (digit == 0) .8f else .82f + .075f * digit
    return (grip * profile[joint] * digitBias + offset).coerceIn(0f, if (joint == 1) 1.55f else 1.15f)
}

/** Independent, continuous finger articulation with slower fingertip follow-through. */
internal class SaraHandMotion {
    fun advance(pose: VrmPose, side: Int, dt: Float, time: Double, active: Float,
                speech: Float, thinking: Boolean, listening: Boolean, offering: Boolean, fingers: FloatArray? = null, fan: Float = 0f, bend: FloatArray? = null) {
        fun ease(now: Float, target: Float, rate: Float) = now + (target - now) * (1 - exp(-rate * dt.coerceIn(0f, .1f)))
        for (digit in 0..4) {
            val phase = time * (1.6 + .25 * digit) + side * 1.3 + digit * .67
            val wave = sin(phase).toFloat()
            val bias = when {
                offering -> -.095f + .014f * digit
                thinking -> if (digit == 1) -.24f else .05f
                listening -> .035f * wave
                else -> .02f * wave
            }
            for (joint in 0..2) {
                val index = side * 15 + digit * 3 + joint
                val delayed = sin(phase - joint * .38).toFloat()
                val target = bias + delayed * (.035f + active * .055f + speech * .09f) * (1f + .12f * joint) + ((fingers?.get(side * 5 + digit) ?: 0f) + (bend?.get(digit) ?: 0f)) * BEND[joint]
                pose.fingerOffset[index] = ease(pose.fingerOffset[index], target, 8f - joint * 1.5f)
            }
            val spread = (digit - 2.5f) * (if (offering) .075f else .026f) + wave * active * .035f + (if (digit == 0) 0f else if (fan < 0f) fan * PART[digit] else (digit - 2.5f) * .11f * fan)
            val index = side * 5 + digit
            pose.fingerSpread[index] = ease(pose.fingerSpread[index], if (digit == 0) -.12f - active * .10f else spread, 6f)
        }
        val oppose = if (thinking) .36f else if (offering) .07f else .12f + active * .12f + speech * .07f
        pose.thumbOpposition[side] = ease(pose.thumbOpposition[side], oppose, 5f)
    }
    /** Two fingers and two, with a gap between them; and how much each joint of a finger gives when it bends alone. */
    private companion object { val PART = floatArrayOf(0f, .17f, .15f, -.13f, -.15f); val BEND = floatArrayOf(.9f, 1.1f, .85f) }
}
