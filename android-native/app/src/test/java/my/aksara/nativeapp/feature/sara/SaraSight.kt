package my.aksara.nativeapp.feature.sara

import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan

/** What the tests look at on her own figure: does her skirt cover her, and are her hands outside her. */
internal class SaraSight(private val model: VrmModel) {
    /** How much of what her skirt covers can be seen from as high as her waist, [round] radians to her side from straight in front. */
    fun bare(rig: VrmRig, round: Float = 0f): Int {
        val size = 90; val scale = rig.scale; val x0 = rig.world[model.bones.getValue("hips") * 16 + 12]; val z0 = rig.world[model.bones.getValue("hips") * 16 + 14]; val high = 1f * scale; val y0 = rig.hips - .25f * scale; val far = high / 2 / tan(Math.toRadians(9.0)).toFloat(); val f = size / high * far
        val depth = FloatArray(size * size) { 1e9f }; val own = BooleanArray(size * size); val mats = model.skins.map { FloatArray(it.joints.size * 16).also { o -> rig.joints(it, o) } }
        for ((n, d) in model.draws.withIndex()) {
            // Her body and its clothes share a geometry; hair and face are far above the picture.
            val g = model.geometries[d.geometry]; if (d.geometry != model.draws[SKIN].geometry) continue
            val own0 = n == SKIN
            val m = mats[g.skin]; val at = cache.getOrPut(d.geometry) { FloatArray(g.count * 3) }
            for (v in 0 until g.count) for (r in 0..2) { var sum = 0f; for (k in 0..3) { val w = g.weights[v * 4 + k]; if (w == 0f) continue; val o = g.joints[v * 4 + k] * 16; sum += w * (m[o + r] * g.position[v * 3] + m[o + 4 + r] * g.position[v * 3 + 1] + m[o + 8 + r] * g.position[v * 3 + 2] + m[o + 12 + r]) }; at[v * 3 + r] = sum }
            if (round != 0f) { val c = cos(round); val s = sin(round); for (v in 0 until g.count) { val x = at[v * 3] - x0; val z = at[v * 3 + 2] - z0; at[v * 3] = x0 + c * x + s * z; at[v * 3 + 2] = z0 - s * x + c * z } }
            for (i in d.indices.indices step 3) {
                val x = FloatArray(3); val y = FloatArray(3); val z = FloatArray(3); var hidden = own0
                for (k in 0..2) { val v = d.indices[i + k]; z[k] = far + at[v * 3 + 2]; x[k] = size / 2f - at[v * 3] * f / z[k]; y[k] = size / 2f - (at[v * 3 + 1] - y0) * f / z[k]; if (g.position[v * 3 + 1] !in rig.hips - .14f * scale..rig.hips + .03f || abs(g.position[v * 3]) > .2f) hidden = false }
                val area = (x[1] - x[0]) * (y[2] - y[0]) - (x[2] - x[0]) * (y[1] - y[0]); if (area == 0f || !model.materials[d.material].twoSided && area > 0) continue
                for (py in maxOf(0, y.min().toInt())..minOf(size - 1, y.max().toInt())) for (px in maxOf(0, x.min().toInt())..minOf(size - 1, x.max().toInt())) {
                    val b1 = ((px + .5f - x[0]) * (y[2] - y[0]) - (x[2] - x[0]) * (py + .5f - y[0])) / area; val b2 = ((x[1] - x[0]) * (py + .5f - y[0]) - (px + .5f - x[0]) * (y[1] - y[0])) / area; val b0 = 1 - b1 - b2
                    // A point on the edge that two pieces share belongs to both: rounding must not leave a hole there.
                    if (minOf(b0, b1, b2) < -1e-5f) continue
                    val deep = b0 * z[0] + b1 * z[1] + b2 * z[2]; val o = py * size + px; if (deep < depth[o]) { depth[o] = deep; own[o] = hidden }
                }
            }
        }
        return own.count { it }
    }
    private val cache = HashMap<Int, FloatArray>()
    private class Spot(val g: VrmGeometry, val skin: VrmSkin, val v: Int) { val at = FloatArray(3); val out = FloatArray(3) }
    /** How much of her fingers is inside her body or dress, 0 to 1. Hair and sleeves do not count: hands belong there. */
    private val fingers = ArrayList<Spot>(); private val trunk = ArrayList<Spot>()
    private fun sort() {
        val names = model.bones.entries.associate { it.value to it.key }; val digit = Regex("(left|right)(Thumb|Index|Middle|Ring|Little).*")
        for (g in model.geometries) if (g.skin >= 0) { val skin = model.skins[g.skin]
            for (v in 0 until g.count) { var best = 0; for (k in 1..3) if (g.weights[v * 4 + k] > g.weights[v * 4 + best]) best = k
                val node = skin.joints[g.joints[v * 4 + best].toInt()]; var up = node; while (up >= 0 && up !in names) up = model.parent[up]; val near = names[up] ?: ""
                if (digit.matches(names[node] ?: "")) fingers += Spot(g, skin, v) else if (listOf("hips", "spine", "chest", "upperChest", "UpperLeg").any(near::endsWith)) trunk += Spot(g, skin, v) } }
    }
    fun sunk(rig: VrmRig): Float {
        if (fingers.isEmpty()) sort()
        val mats = HashMap<VrmSkin, FloatArray>(); val cell = .03f
        for (s in fingers + trunk) { val m = mats.getOrPut(s.skin) { FloatArray(s.skin.joints.size * 16).also { rig.joints(s.skin, it) } }; s.at.fill(0f); s.out.fill(0f)
            for (k in 0..3) { val w = s.g.weights[s.v * 4 + k]; if (w == 0f) continue; val o = s.g.joints[s.v * 4 + k] * 16
                for (r in 0..2) { s.at[r] += w * (m[o + r] * s.g.position[s.v * 3] + m[o + 4 + r] * s.g.position[s.v * 3 + 1] + m[o + 8 + r] * s.g.position[s.v * 3 + 2] + m[o + 12 + r]); s.out[r] += w * (m[o + r] * s.g.normal[s.v * 3] + m[o + 4 + r] * s.g.normal[s.v * 3 + 1] + m[o + 8 + r] * s.g.normal[s.v * 3 + 2]) } } }
        fun key(a: FloatArray, x: Int, y: Int, z: Int) = Triple(floor(a[0] / cell).toInt() + x, floor(a[1] / cell).toInt() + y, floor(a[2] / cell).toInt() + z)
        val places = trunk.groupBy { key(it.at, 0, 0, 0) }; var n = 0
        for (f in fingers) { var near = 1e9f; var deep = 0f
            for (x in -1..1) for (y in -1..1) for (z in -1..1) places[key(f.at, x, y, z)]?.forEach { t -> val d = FloatArray(3) { f.at[it] - t.at[it] }; val far = d[0] * d[0] + d[1] * d[1] + d[2] * d[2]
                if (far < near) { near = far; deep = (d[0] * t.out[0] + d[1] * t.out[1] + d[2] * t.out[2]) / sqrt(t.out[0] * t.out[0] + t.out[1] * t.out[1] + t.out[2] * t.out[2] + 1e-9f) } }
            if (near < 1e8f && deep < -.003f) n++ }
        return n / fingers.size.toFloat()
    }
    private companion object {
        /** The part of her file that is skin and not cloth. */
        const val SKIN = 9
    }
}
