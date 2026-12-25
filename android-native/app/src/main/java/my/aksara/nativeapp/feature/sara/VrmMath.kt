package my.aksara.nativeapp.feature.sara

import kotlin.math.*

/** Quaternions are x, y, z, w in a FloatArray; matrices are column-major, as OpenGL reads them. Nothing here allocates unless it says so. */
internal object Rot {
    fun mul(out: FloatArray, o: Int, a: FloatArray, i: Int, b: FloatArray, j: Int) {
        val ax = a[i]; val ay = a[i + 1]; val az = a[i + 2]; val aw = a[i + 3]
        val bx = b[j]; val by = b[j + 1]; val bz = b[j + 2]; val bw = b[j + 3]
        out[o] = aw * bx + ax * bw + ay * bz - az * by
        out[o + 1] = aw * by - ax * bz + ay * bw + az * bx
        out[o + 2] = aw * bz + ax * by - ay * bx + az * bw
        out[o + 3] = aw * bw - ax * bx - ay * by - az * bz
    }
    fun inverse(out: FloatArray, o: Int, a: FloatArray, i: Int) { out[o] = -a[i]; out[o + 1] = -a[i + 1]; out[o + 2] = -a[i + 2]; out[o + 3] = a[i + 3] }
    /** Rx * Ry * Rz, in radians. */
    fun euler(out: FloatArray, o: Int, x: Float, y: Float, z: Float) {
        val cx = cos(x / 2); val sx = sin(x / 2); val cy = cos(y / 2); val sy = sin(y / 2); val cz = cos(z / 2); val sz = sin(z / 2)
        out[o] = sx * cy * cz + cx * sy * sz; out[o + 1] = cx * sy * cz - sx * cy * sz
        out[o + 2] = cx * cy * sz + sx * sy * cz; out[o + 3] = cx * cy * cz - sx * sy * sz
    }
    fun turn(out: FloatArray, o: Int, q: FloatArray, i: Int, x: Float, y: Float, z: Float) {
        val qx = q[i]; val qy = q[i + 1]; val qz = q[i + 2]; val w = q[i + 3]
        val tx = 2 * (qy * z - qz * y); val ty = 2 * (qz * x - qx * z); val tz = 2 * (qx * y - qy * x)
        out[o] = x + w * tx + qy * tz - qz * ty; out[o + 1] = y + w * ty + qz * tx - qx * tz; out[o + 2] = z + w * tz + qx * ty - qy * tx
    }
    /** The shortest turn from one unit direction to another. */
    fun between(out: FloatArray, o: Int, ax: Float, ay: Float, az: Float, bx: Float, by: Float, bz: Float) {
        val w = 1 + ax * bx + ay * by + az * bz
        if (w < 1e-6f) {
            // Opposite: half a turn about any direction across.
            val flat = abs(ax) > .9f
            val x = if (flat) 0f else 1f; val y = if (flat) 1f else 0f
            var cx = ay * 0f - az * y; var cy = az * x - ax * 0f; var cz = ax * y - ay * x
            val n = 1 / sqrt(cx * cx + cy * cy + cz * cz); cx *= n; cy *= n; cz *= n
            out[o] = cx; out[o + 1] = cy; out[o + 2] = cz; out[o + 3] = 0f; return
        }
        val x = ay * bz - az * by; val y = az * bx - ax * bz; val z = ax * by - ay * bx
        val n = 1 / sqrt(x * x + y * y + z * z + w * w)
        out[o] = x * n; out[o + 1] = y * n; out[o + 2] = z * n; out[o + 3] = w * n
    }
    fun normalize(q: FloatArray, o: Int) {
        val n = sqrt(q[o] * q[o] + q[o + 1] * q[o + 1] + q[o + 2] * q[o + 2] + q[o + 3] * q[o + 3])
        if (n < 1e-8f) { q[o] = 0f; q[o + 1] = 0f; q[o + 2] = 0f; q[o + 3] = 1f } else for (i in 0..3) q[o + i] /= n
    }
}

internal object Mat {
    fun mul(out: FloatArray, o: Int, a: FloatArray, i: Int, b: FloatArray, j: Int) {
        for (c in 0..3) for (r in 0..3) out[o + c * 4 + r] =
            a[i + r] * b[j + c * 4] + a[i + 4 + r] * b[j + c * 4 + 1] + a[i + 8 + r] * b[j + c * 4 + 2] + a[i + 12 + r] * b[j + c * 4 + 3]
    }
    fun compose(out: FloatArray, o: Int, t: FloatArray, ti: Int, q: FloatArray, qi: Int, s: FloatArray, si: Int) {
        val x = q[qi]; val y = q[qi + 1]; val z = q[qi + 2]; val w = q[qi + 3]
        val sx = s[si]; val sy = s[si + 1]; val sz = s[si + 2]
        out[o] = (1 - 2 * (y * y + z * z)) * sx; out[o + 1] = 2 * (x * y + z * w) * sx; out[o + 2] = 2 * (x * z - y * w) * sx; out[o + 3] = 0f
        out[o + 4] = 2 * (x * y - z * w) * sy; out[o + 5] = (1 - 2 * (x * x + z * z)) * sy; out[o + 6] = 2 * (y * z + x * w) * sy; out[o + 7] = 0f
        out[o + 8] = 2 * (x * z + y * w) * sz; out[o + 9] = 2 * (y * z - x * w) * sz; out[o + 10] = (1 - 2 * (x * x + y * y)) * sz; out[o + 11] = 0f
        out[o + 12] = t[ti]; out[o + 13] = t[ti + 1]; out[o + 14] = t[ti + 2]; out[o + 15] = 1f
    }
    /** Camera at ([x], [y], [z]) looking straight along -Z; allocates. */
    fun view(x: Float, y: Float, z: Float): FloatArray = floatArrayOf(1f, 0f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 0f, 1f, 0f, -x, -y, -z, 1f)
    fun perspective(fovDegrees: Float, aspect: Float, near: Float, far: Float): FloatArray {
        val f = 1 / tan(fovDegrees * PI.toFloat() / 360)
        return floatArrayOf(f / aspect, 0f, 0f, 0f, 0f, f, 0f, 0f, 0f, 0f, (far + near) / (near - far), -1f, 0f, 0f, 2 * far * near / (near - far), 0f)
    }
}
