/* SPDX-License-Identifier: GPL-3.0-or-later */
package my.aksara.look

import android.graphics.BitmapShader
import android.graphics.RenderEffect
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import androidx.annotation.RequiresApi
import kotlin.math.min

/** One optical material for the Compose backdrop adapter and native Canvas adapter.
 * Bounds are pixels in the source sampling layer, not normalized texture coordinates.
 * Foreground must be drawn separately. Used by the shared production surface and native views.
 */
object LiquidGlassMaterial {
    data class Geometry(
        val width: Float, val height: Float, val corner: Float, val density: Float,
        val sourceWidth: Float = width, val sourceHeight: Float = height,
        val left: Float = 0f, val top: Float = 0f,
    ) {
        val valid: Boolean get() = width.isFinite() && height.isFinite() && corner.isFinite() && density.isFinite() &&
            sourceWidth.isFinite() && sourceHeight.isFinite() && left.isFinite() && top.isFinite() &&
            width > 1f && height > 1f && density > 0f && corner >= 0f && left >= 0f && top >= 0f &&
            sourceWidth >= left + width && sourceHeight >= top + height
        val radius: Float get() = corner.coerceIn(0f, min(width, height) * .5f)
        /** Maximum bevel width in source pixels. Source adapters may request matching outsets. */
        val bevel: Float get() = (min(width, height) * .245f).coerceIn(2f * density, 18f * density).coerceAtMost(min(width, height) * .5f)
    }

    data class Motion(
        val lightX: Float = 0f, val lightY: Float = -1f,
        val touchX: Float = 0f, val touchY: Float = 0f, val press: Float = 0f,
        val strength: Float = 1f, val dispersion: Boolean = true,
    ) {
        val valid: Boolean get() = lightX.isFinite() && lightY.isFinite() && touchX.isFinite() && touchY.isFinite() &&
            press.isFinite() && strength.isFinite()
    }

    /** A renderer is owned by one surface; mutable uniforms must never be shared across views. */
    @RequiresApi(33)
    class Renderer private constructor(private val shader: RuntimeShader) {
        private var previousGeometry: Geometry? = null
        private var previousMotion: Motion? = null
        private var effect: RenderEffect? = null

        private fun update(geometry: Geometry, motion: Motion): Boolean {
            if (!geometry.valid || !motion.valid) return false
            // The submitted values are immutable. A still surface retains the
            // existing uniforms/effect without allocating a List, Pair, or copy.
            if (previousGeometry == geometry && previousMotion == motion) return true
            // A failed native setter cannot leave the cache claiming that the
            // old uniforms are still intact.
            previousGeometry = null
            previousMotion = null
            effect = null
            shader.setFloatUniform("extent", geometry.width, geometry.height)
            shader.setFloatUniform("sourceExtent", geometry.sourceWidth, geometry.sourceHeight)
            shader.setFloatUniform("origin", geometry.left, geometry.top)
            shader.setFloatUniform("corner", geometry.radius)
            shader.setFloatUniform("band", geometry.bevel)
            shader.setFloatUniform("light", motion.lightX.coerceIn(-1f, 1f), motion.lightY.coerceIn(-1f, 1f))
            shader.setFloatUniform("touch", motion.touchX, motion.touchY, motion.press.coerceIn(0f, 1f))
            shader.setFloatUniform("strength", motion.strength.coerceIn(0f, 1f))
            shader.setFloatUniform("dispersion", if (motion.dispersion) 1f else 0f)
            previousGeometry = geometry
            previousMotion = motion
            return true
        }

        /** Android's RenderNode supplies previously drawn input. Null is a real fallback, not a fake lens. */
        fun effect(geometry: Geometry, motion: Motion = Motion()): RenderEffect? = runCatching {
            if (!update(geometry, motion)) return null
            effect ?: RenderEffect.createRuntimeShaderEffect(shader, "backdrop").also { effect = it }
        }.getOrNull()

        /** Canvas uses the exact same kernel with an aligned source shader. */
        fun paintShader(input: Shader, geometry: Geometry, motion: Motion = Motion()): Shader? = runCatching {
            if (!update(geometry, motion)) return null
            // RuntimeShader children default to NEAREST even when the outer Paint
            // enables bitmap filtering; RenderEffect's image input is interpolated.
            // Align the bitmap sampling contract, not the optical gate tolerance.
            if (input is BitmapShader && input.filterMode != BitmapShader.FILTER_MODE_LINEAR) {
                input.setFilterMode(BitmapShader.FILTER_MODE_LINEAR)
            }
            // The same BitmapShader object may have a different local matrix.
            // Rebind after scene movement; an identity-only cache would freeze that input.
            shader.setInputShader("backdrop", input)
            effect = null
            shader
        }.getOrNull()

        companion object {
            fun create(): Renderer? = if (Build.VERSION.SDK_INT < 33) null else
                runCatching { Renderer(RuntimeShader(SOURCE)) }.getOrNull()
        }
    }

    // Curved bevel normal and approximate Snell displacement. No blanket blur or colour fill.
    // Pixel origin/sourceExtent allow overscan; clamp only at the actual source boundary.
    private const val SOURCE = """
        uniform shader backdrop;
        uniform float2 extent;
        uniform float2 sourceExtent;
        uniform float2 origin;
        uniform float corner;
        uniform float band;
        uniform float2 light;
        uniform float3 touch;
        uniform float strength;
        uniform float dispersion;

        float2 bounded(float2 pos) {
            return clamp(pos, float2(0.5), sourceExtent - float2(0.5));
        }
        half4 main(float2 p) {
            float2 xy = p - origin;
            float2 center = extent * 0.5;
            float2 local = xy - center;
            float2 q = abs(local) - (center - float2(corner));
            float dist = -(length(max(q, float2(0.0))) + min(max(q.x,q.y),0.0) - corner);
            if (dist < 0.0 || strength <= 0.0) return backdrop.eval(bounded(p));
            float2 outside = max(q, float2(0.0));
            float2 normal = length(outside) > 0.0001 ? normalize(outside) * sign(local) :
                (q.x > q.y ? float2(sign(local.x),0.0) : float2(0.0,sign(local.y)));
            float rise = clamp(1.0 - dist / max(band,0.001), 0.0, 1.0);
            float bevel = rise * rise * (3.0 - 2.0 * rise);
            // Tilted surface normal and approximate glass/air Snell displacement.
            float sinI = 0.92 * bevel;
            float cosI = sqrt(max(1.0 - sinI*sinI, 0.0001));
            float sinT = sinI / 1.45;
            float cosT = sqrt(max(1.0 - sinT*sinT, 0.0001));
            // Bound the offset by the real overscan. Large sheets previously stretched
            // the same last texel across a wide band beyond the source.
            float available = min(origin.x, origin.y);
            float travel = available > 0.0 ? min(band * 1.85, available * 1.95) : band * 1.85;
            float bend = (sinI*cosT - cosI*sinT) * travel * strength;
            float2 d = -normal * bend;
            float2 toTouch = xy - touch.xy;
            float reach = max(min(extent.x, extent.y) * 0.4, 1.0);
            float pressure = touch.z * exp(-dot(toTouch,toTouch)/(reach*reach));
            d -= toTouch * pressure * 0.07 * strength;
            if (available > 0.0) {
                float2 limit = float2(available * 0.97);
                d = clamp(d, -limit, limit);
            }
            half4 scene = backdrop.eval(bounded(p + d));
            if (dispersion > 0.5 && bevel > 0.03) {
                scene.r = backdrop.eval(bounded(p + d*1.025)).r;
                scene.b = backdrop.eval(bounded(p + d*0.975)).b;
            }
            // Fresnel-inspired rim reflection (Schlick), directional specular lobe.
            float3 n = float3(normal * sinI, cosI);
            float3 lightDir = normalize(float3(light, 0.8));
            float3 halfDir = normalize(lightDir + float3(0.0,0.0,1.0));
            float fresnel = 0.034 + 0.966 * pow(1.0 - cosI, 5.0);
            float spec = pow(max(dot(n,halfDir),0.0), 12.0);
            half reflected = half(bevel * strength * (fresnel*0.45 + spec*0.16));
            // Premultiplied colour, preserving source alpha.
            scene.rgb = clamp(scene.rgb + (half3(scene.a)-scene.rgb)*reflected, half3(0.0),half3(scene.a));
            return scene;
        }
    """
}
