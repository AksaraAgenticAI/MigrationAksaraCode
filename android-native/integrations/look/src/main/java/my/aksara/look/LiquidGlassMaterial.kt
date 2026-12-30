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
        val bevelLimitDp: Float = 18f,
    ) {
        val valid: Boolean get() = width.isFinite() && height.isFinite() && corner.isFinite() && density.isFinite() &&
            sourceWidth.isFinite() && sourceHeight.isFinite() && left.isFinite() && top.isFinite() &&
            bevelLimitDp.isFinite() && bevelLimitDp >= 2f && width > 1f && height > 1f && density > 0f && corner >= 0f && left >= 0f && top >= 0f &&
            sourceWidth >= left + width && sourceHeight >= top + height
        val radius: Float get() = corner.coerceIn(0f, min(width, height) * .5f)
        /** Maximum bevel width in source pixels. Source adapters may request matching outsets. */
        val bevel: Float get() = (min(width, height) * .36f).coerceIn(2f * density, bevelLimitDp * density).coerceAtMost(min(width, height) * .5f)
    }

    data class Motion(
        val lightX: Float = 0f, val lightY: Float = -1f,
        val touchX: Float = 0f, val touchY: Float = 0f, val press: Float = 0f,
        val strength: Float = 1f, val dispersion: Boolean = true,
        val reflectionScale: Float = 1f,
        val nested: Boolean = false,
    ) {
        val valid: Boolean get() = lightX.isFinite() && lightY.isFinite() && touchX.isFinite() && touchY.isFinite() &&
            press.isFinite() && strength.isFinite() && reflectionScale.isFinite()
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
            // Keep the last validated values as a local snapshot. During a
            // tilt or press, geometry and the unrelated motion uniforms do
            // not change. Updating those native uniforms again only adds JNI
            // work; the RenderEffect is still rebuilt for every changed frame.
            val oldGeometry = previousGeometry
            val oldMotion = previousMotion
            // A failed native setter cannot leave the cache claiming that the
            // old uniforms are still intact. The next valid update writes all.
            previousGeometry = null
            previousMotion = null
            effect = null
            if (oldGeometry != geometry) {
                shader.setFloatUniform("extent", geometry.width, geometry.height)
                shader.setFloatUniform("sourceExtent", geometry.sourceWidth, geometry.sourceHeight)
                shader.setFloatUniform("origin", geometry.left, geometry.top)
                shader.setFloatUniform("corner", geometry.radius)
                shader.setFloatUniform("band", geometry.bevel)
                shader.setFloatUniform("travelBudget", 8f * geometry.density)
            }
            // Bit comparison preserves signed zero as well as exact float values.
            if (oldMotion == null || oldMotion.lightX.toBits() != motion.lightX.toBits() ||
                oldMotion.lightY.toBits() != motion.lightY.toBits())
                shader.setFloatUniform("light", motion.lightX.coerceIn(-1f, 1f), motion.lightY.coerceIn(-1f, 1f))
            if (oldMotion == null || oldMotion.touchX.toBits() != motion.touchX.toBits() ||
                oldMotion.touchY.toBits() != motion.touchY.toBits() || oldMotion.press.toBits() != motion.press.toBits())
                shader.setFloatUniform("touch", motion.touchX, motion.touchY, motion.press.coerceIn(0f, 1f))
            if (oldMotion == null || oldMotion.strength.toBits() != motion.strength.toBits())
                shader.setFloatUniform("strength", motion.strength.coerceIn(0f, 1f))
            if (oldMotion == null || oldMotion.dispersion != motion.dispersion)
                shader.setFloatUniform("dispersion", if (motion.dispersion) 1f else 0f)
            if (oldMotion == null || oldMotion.reflectionScale.toBits() != motion.reflectionScale.toBits())
                shader.setFloatUniform("reflectionScale", motion.reflectionScale.coerceIn(0.75f, 1.5f))
            if (oldMotion == null || oldMotion.nested != motion.nested)
                shader.setFloatUniform("nested", if (motion.nested) 1f else 0f)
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
        uniform float travelBudget;
        uniform float2 light;
        uniform float3 touch;
        uniform float strength;
        uniform float dispersion;
        uniform float reflectionScale;
        uniform float nested;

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
            // A continuous optical shoulder: zero displacement at the geometric boundary
            // and at the untouched interior. The old monotone bevel displaced the
            // picture by its maximum at the clip, visibly cutting ears and fur.
            float t = clamp(dist / max(band,0.001), 0.0, 1.0);
            if (t >= 1.0 && touch.z <= 0.0) return backdrop.eval(bounded(p));
            float bevel = max(0.0,sin(3.14159265 * t));
            float sinI = 0.92 * bevel;
            float cosI = sqrt(max(1.0 - sinI*sinI, 0.0001));
            float sinT = sinI / 1.45;
            float cosT = sqrt(max(1.0 - sinT*sinT, 0.0001));
            float bend = (sinI*cosT - cosI*sinT) * band * 0.58 * strength;
            bend = min(bend, travelBudget * 0.97);
            float2 d = -normal * bend;
            float2 toTouch = xy - touch.xy;
            float reach = max(min(extent.x, extent.y) * 0.4, 1.0);
            float pressure = touch.z * exp(-dot(toTouch,toTouch)/(reach*reach));
            // Compression also returns to the scene at the actual clip boundary.
            float entry = smoothstep(0.0, min(band*0.35,travelBudget*0.375), dist);
            d -= toTouch * pressure * 0.07 * strength * entry;
            // Edge continuity is independent of the optical body and illumination.
            // Ordinary surfaces have geometric coverage at the clip; nested lenses
            // replace the parent at full coverage, so their *optical displacement*
            // must also ease to the shared backdrop at the first sampled pixels.
            // This is a spatial transition, not extra blur, tint or a second pass.
            float coverage = smoothstep(0.0,min(band*0.3,travelBudget*0.1875),dist);
            float boundaryJoin = mix(1.0,coverage,nested);
            d *= boundaryJoin;
            // Limit the vector continuously, not its two axes independently.
            // Reserve room for the red sample; do not create a strip of repeated
            // boundary pixels when the source reaches a window edge.
            float2 room = max(mix(p-float2(0.5),sourceExtent-float2(0.5)-p,
                step(float2(0.0),d)),float2(0.0));
            float2 allow = min(room,float2(travelBudget*0.97));
            float2 ratio = mix(float2(1.0),allow / max(abs(d)*1.025,float2(0.0001)),
                step(float2(0.0001),abs(d)));
            d *= min(1.0,min(ratio.x,ratio.y));
            half4 scene = backdrop.eval(bounded(p + d));
            if (dispersion > 0.5 && bevel > 0.03) {
                scene.r = backdrop.eval(bounded(p + d*1.025)).r;
                scene.b = backdrop.eval(bounded(p + d*0.975)).b;
            }
            if (t >= 1.0) return scene;
            // Finite, directional illumination of the curved shoulder. A
            // straight side still has a faint, spatially varying reflection,
            // not an all-or-nothing corner gate and not a painted white rim.
            float arc = smoothstep(0.0, 0.72, 2.0 * abs(normal.x * normal.y));
            float2 position = abs(local)/max(center,float2(1.0));
            float along = abs(normal.y)*position.x + abs(normal.x)*position.y;
            float endLight = smoothstep(0.58,0.98,along);
            // Refraction has two opposite slopes to restore the original
            // sample at both boundaries. Reflecting both slopes as if they
            // were two separate interfaces produces twin bands. Integrate
            // the reflected light into ONE convex shoulder with a single
            // depth lobe, using its representative outward-facing normal.
            float reflectedSin = 0.48;
            float reflectedCos = sqrt(1.0-reflectedSin*reflectedSin);
            float3 n = float3(normal * reflectedSin, reflectedCos);
            float3 lightDir = normalize(float3(light, 0.8));
            float3 halfDir = normalize(lightDir + float3(0.0,0.0,1.0));
            float fresnel = 0.034 + 0.966 * pow(1.0 - reflectedCos, 5.0);
            float spec = pow(max(dot(n,halfDir),0.0), 8.0);
            // The old cap-only light left most of a pill optically blank.
            // Reflect a finite directional environment across the convex
            // shoulder, with stronger localized highlights towards the caps.
            // One broad lobe, zero at both boundaries; no continuous rim,
            // opaque body, extra tint or secondary reflection pass.
            float facing = 0.5 + 0.5 * dot(normal,normalize(light + float2(0.0001,0.0)));
            float localReflection = mix(0.30 + 0.18*facing,1.0,max(arc,endLight*0.36));
            float reflectionProfile = pow(max(0.0,sin(3.14159265*t)),1.35);
            // Modulate the sampled scene with one environment lobe. Blending
            // towards opaque white made every low-contrast wallpaper read as
            // a milky line, especially after the modal focus pass.
            // Fresnel and localized specular remain independent contributions;
            // neither controls the Snell displacement or the geometry.
            float fresnelContribution = fresnel*0.62;
            float specularContribution = spec*0.20;
            half reflected = half(reflectionProfile * strength * reflectionScale *
                localReflection * (facing - 0.45) * 0.45 *
                (0.35 + fresnelContribution + specularContribution) * boundaryJoin);
            scene.rgb = clamp(scene.rgb * (1.0 + reflected), half3(0.0),half3(scene.a));
            // Geometric coverage, not a material-opacity/tint layer. On the
            // focus backdrop, let the premultiplied edge meet the actual
            // backdrop already on screen rather than cutting a sharp copy of it.
            // Coverage is confined to the outer 1.5dp; the body remains clear.
            // A nested independently sampled lens replaces, rather than
            // alpha-stacking, the parent optics inside its real clip. The
            // platform's rounded clip owns antialiasing of this boundary.
            if (nested > 0.5) coverage = 1.0;
            scene *= half(coverage);
            return scene;
        }
    """
}
