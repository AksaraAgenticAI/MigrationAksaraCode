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
internal val LocalFluidityIme = staticCompositionLocalOf { false }

@OptIn(ExperimentalTextApi::class)
internal object FluidityTypography {
    private fun family(optical: Int) = FontFamily(listOf(400,450,500,600,650,700).map {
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

// V3 samples the real scene with a low-radius backdrop filter. No decorative glow.
// Cache the GPU effect per lens geometry; unsupported devices retain a readable fallback.
internal class FluidityLens {
    private val shader = if(Build.VERSION.SDK_INT >= 33) runCatching { RuntimeShader(SOURCE) }.onFailure { android.util.Log.w("AksaraOptics", "Optical shader unavailable", it) }.getOrNull() else null
    private var width = -1f
    private var height = -1f
    private var radius = -1f
    private var strength = -1f
    private var cached: RenderEffect? = null
    fun effect(w:Float,h:Float,r:Float,refractionScale:Float=1f):RenderEffect? {
        if(Build.VERSION.SDK_INT < 33 || w <= 1f || h <= 1f) return null
        val activeShader = shader ?: return null
        val corner=r.coerceIn(0f,minOf(w,h)*.5f)
        val amount=refractionScale.coerceIn(0f,1f)
        if(w == width && h == height && corner == radius && amount == strength) return cached
        width=w; height=h; radius=corner; strength=amount
        cached=runCatching {
            activeShader.setFloatUniform("extent",w,h)
            activeShader.setFloatUniform("corner",corner)
            activeShader.setFloatUniform("strength",amount)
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
                float2 direction = normal;
                float bevel = falloff*falloff;
                float2 samplePoint = clamp(p-direction*band*0.72*bevel*strength, float2(0.5),extent-float2(0.5));
                half4 color = backdrop.eval(samplePoint);
                // Directional edge highlight, based on the sampled material luminance.
                half light = dot(color.rgb,half3(0.2126,0.7152,0.0722));
                // Limit glare under text on bright ocean pixels. Preserve alpha.
                half glare = half(smoothstep(0.42,0.88,float(light)));
                color.rgb = mix(color.rgb,half3(0.035,0.055,0.085)*color.a,glare*0.48);
                float rim = 1.0-smoothstep(0.0,2.2,max(distance,0.0));
                float lighting = dot(direction,float2(-0.55,-0.83));
                half spec = half(rim*(0.13+0.58*max(0.0,lighting)) + bevel*max(0.0,lighting)*0.16);
                // Give lower-refraction headers a restrained optical rim without changing modal tint.
                half depthStrength = half(1.0+(1.0-strength)*0.22);
                color.rgb = mix(color.rgb,half3(color.a),clamp(spec*(0.6+0.4*light)*depthStrength,half(0.0),half(1.0)));
                half shade = half(bevel*max(0.0,-lighting)*0.20);
                color.rgb *= half(1.0)-shade*depthStrength;
                return color;
            }
        """
    }
}
