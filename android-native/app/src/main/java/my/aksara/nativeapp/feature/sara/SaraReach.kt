package my.aksara.nativeapp.feature.sara

import kotlin.math.*

internal data class ArmPoint(val x: Float, val y: Float, val z: Float) {
    operator fun plus(b: ArmPoint) = ArmPoint(x+b.x,y+b.y,z+b.z)
    operator fun minus(b: ArmPoint) = ArmPoint(x-b.x,y-b.y,z-b.z)
    operator fun times(k: Float) = ArmPoint(x*k,y*k,z*k)
    fun dot(b: ArmPoint) = x*b.x+y*b.y+z*b.z
    fun length() = sqrt(dot(this))
    fun unit() = this * (1f / length().coerceAtLeast(1e-7f))
}

// Coordinates relative to shoulder. Retain the authored elbow plane during the reach.
internal fun solveArm(elbow: ArmPoint, wrist: ArmPoint, target: ArmPoint): Pair<ArmPoint,ArmPoint>? {
    val upper = elbow.length()
    val lower = (wrist-elbow).length()
    if (min(upper,lower) < 1e-5f || target.length() < 1e-5f) return null
    val direction = target.unit()
    val distance = target.length().coerceIn(abs(upper-lower)+1e-6f,upper+lower-1e-6f)
    val along = (upper*upper-lower*lower+distance*distance)/(2f*distance)
    val high = sqrt(max(0f,upper*upper-along*along))
    val oldAxis = wrist.unit()
    val pole = elbow - oldAxis * elbow.dot(oldAxis)
    val normal = pole - direction * direction.dot(pole)
    if (normal.length() < 1e-6f) return null
    return (direction*along + normal.unit()*high) to (direction*distance)
}

/** The same for a leg, which may be quite straight: [forward] is where its knee points. */
internal fun solveLeg(upper: Float, lower: Float, target: ArmPoint, forward: ArmPoint): Pair<ArmPoint,ArmPoint>? {
    val length = target.length()
    if (min(upper,lower) < 1e-5f || length < 1e-5f) return null
    val direction = target * (1f/length)
    val distance = length.coerceIn(abs(upper-lower)+1e-4f,(upper+lower)*.9995f)
    val along = (upper*upper-lower*lower+distance*distance)/(2f*distance)
    val normal = forward - direction*direction.dot(forward)
    if (normal.length() < 1e-4f) return null
    return (direction*along + normal.unit()*sqrt(max(0f,upper*upper-along*along))) to (direction*distance)
}
