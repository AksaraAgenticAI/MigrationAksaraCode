package my.aksara.nativeapp.core.design

import android.graphics.RuntimeShader
import android.os.Build
import androidx.compose.runtime.*
import androidx.compose.ui.graphics.RenderEffect
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.font.*
import androidx.compose.ui.unit.sp
import my.aksara.nativeapp.R

// Explicitly scoped. Literary routes retain the original typography and glass.
internal val LocalFluidityEnabled = staticCompositionLocalOf { false }
// IME changes frequently. Track readers, rather than invalidating the entire provider subtree.
internal val LocalFluidityIme = compositionLocalOf { false }

@OptIn(ExperimentalTextApi::class)
internal object FluidityTypography {
    private fun family(optical: Int) = FontFamily(listOf(400,450,500,550,600,650,700).map {
        Font(R.font.inter_variable, weight=FontWeight(it),
            variationSettings=FontVariation.Settings(FontVariation.weight(it),FontVariation.opticalSizing(optical.sp)))
    })
    val body by lazy { family(14) }
    // V40: UI titles use the very same Inter family and optical settings as body copy.
    val heading get() = body
    val dialog get() = body
    // Retain the former title families for explicitly protected literary surfaces.
    val literaryHeading by lazy { family(24) }
    val literaryDialog by lazy { FontFamily(Font(R.font.manrope_variable,weight=FontWeight.SemiBold,
        variationSettings=FontVariation.Settings(FontVariation.weight(600)))) }
    val mono by lazy { FontFamily(Font(R.font.jetbrains_mono_regular)) }
}

// V4 physical lens: samples the real scene (wallpaper frame, live or static) through the shared Haze source and bends it
// at the curved rim. Specular light follows device tilt, a touch compresses the surface locally, and spectral separation
// exists only inside the rim bevel. Foreground content is drawn above this layer, so text and icons are never distorted.
// Unsupported devices (API < 33 or no RuntimeShader) keep the readable Haze material.
internal class FluidityLens {
    private val shader = if(Build.VERSION.SDK_INT >= 33) runCatching { RuntimeShader(SOURCE) }.onFailure { android.util.Log.w("AksaraOptics", "Optical shader unavailable", it) }.getOrNull() else null
    private var key: List<Float> = emptyList()
    private var cached: RenderEffect? = null
    /**
     * [lightX]/[lightY] is the tilt-driven light direction in -1..1; [touchX]/[touchY] are local pixels and
     * [touchAmount] the spring-driven press (0 = released). Quantised so a still device never rebuilds the effect.
     */
    fun effect(w:Float,h:Float,r:Float,refractionScale:Float=1f,lightX:Float=0f,lightY:Float=1f,
               touchX:Float=0f,touchY:Float=0f,touchAmount:Float=0f,physics:Boolean=true):RenderEffect? {
        if(Build.VERSION.SDK_INT < 33 || w <= 1f || h <= 1f) return null
        val activeShader = shader ?: return null
        val corner=r.coerceIn(0f,minOf(w,h)*.5f)
        val amount=refractionScale.coerceIn(0f,1f)
        fun q(v:Float,step:Float)=kotlin.math.round(v/step)*step
        val press=q(touchAmount.coerceIn(0f,1f),.01f)
        val next=listOf(w,h,corner,amount,q(lightX,.02f),q(lightY,.02f),if(press>0f)q(touchX,1f) else 0f,if(press>0f)q(touchY,1f) else 0f,press,if(physics)1f else 0f)
        if(next == key) return cached
        key=next
        cached=runCatching {
            activeShader.setFloatUniform("extent",w,h)
            activeShader.setFloatUniform("corner",corner)
            activeShader.setFloatUniform("strength",amount)
            activeShader.setFloatUniform("light",next[4],next[5])
            activeShader.setFloatUniform("touch",next[6],next[7],if(physics)press else 0f)
            activeShader.setFloatUniform("physics",next[9])
            android.graphics.RenderEffect.createRuntimeShaderEffect(activeShader,"backdrop").asComposeRenderEffect()
        }.getOrNull()
        return cached
    }
    private companion object {
        const val SOURCE = """
            uniform shader backdrop;
            uniform float2 extent;
            uniform float corner;
            uniform float strength;
            uniform float2 light;
            uniform float3 touch;
            // 0 reproduces the earlier pass-through lens exactly (protected surfaces such as the Dynamic Island).
            uniform float physics;
            half4 main(float2 p) {
                float2 center = extent*0.5;
                float2 local = p-center;
                float2 q = abs(local) - (center-float2(corner));
                float2 outside = max(q,float2(0.0));
                float distance = -(length(outside)+min(max(q.x,q.y),0.0)-corner);
                float band = clamp(min(extent.x,extent.y)*0.23, 4.0, 36.0);
                float falloff = 1.0-smoothstep(0.0,band,distance);
                float2 normal = length(outside)>0.001 ? normalize(outside)*sign(local) :
                    (q.x>q.y ? float2(sign(local.x),0.0) : float2(0.0,sign(local.y)));
                float bevel = falloff*falloff;
                // Rim refraction: the curved edge bends the scene inward.
                float2 bend = -normal*band*0.72*bevel*strength;
                // Touch: a local, spring-driven compression magnifies the scene under the finger.
                float2 toTouch = p-touch.xy;
                float reach = max(min(extent.x,extent.y)*0.55, 24.0);
                float pressure = touch.z*exp(-dot(toTouch,toTouch)/(reach*reach));
                bend -= toTouch*0.09*pressure;
                float2 samplePoint = clamp(p+bend, float2(0.5),extent-float2(0.5));
                half4 scene = backdrop.eval(samplePoint);
                // Dispersion lives only inside the bevel: red bends slightly more than blue, never in the interior.
                if (physics > 0.5 && bevel > 0.002) {
                    half red = backdrop.eval(clamp(p+bend*1.035, float2(0.5),extent-float2(0.5))).r;
                    half blue = backdrop.eval(clamp(p+bend*0.965, float2(0.5),extent-float2(0.5))).b;
                    scene.rgb = mix(scene.rgb, half3(red, scene.g, blue), half(bevel*0.55*strength));
                }
                // Adaptive luminance: very bright scene regions are compressed by at most 5% (owner-approved, post-build
                // #754; was 20%) so the glass stays clear; white ink readability comes from the text contrast policy.
                half luminance = dot(scene.rgb, half3(0.2126,0.7152,0.0722));
                scene.rgb *= half(1.0) - half(0.05*physics)*smoothstep(half(0.6),half(1.0),luminance);
                // Specular: soft white light on the rim facing the tilt-driven light, plus a faint touch sheen.
                float facing = clamp(dot(normal, -normalize(light+float2(0.0001))), 0.0, 1.0);
                half sheen = half((pow(facing,3.0)*bevel*0.11*strength + pressure*0.035)*physics);
                scene.rgb = min(scene.rgb + half3(sheen)*scene.a, half3(scene.a));
                return scene;
            }
        """
    }
}
