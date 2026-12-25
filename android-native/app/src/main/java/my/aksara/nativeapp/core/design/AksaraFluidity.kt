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

/**
 * Every typeface the app has used, for as long as it runs. Android gives a typeface with chosen axes only a bare pointer
 * to the font it was cut from. When a cache dropped that font, its memory was reused while text was still measured with
 * it, and the app closed without an exception. The set is small: a few files, each in the weights that are on screen.
 */
internal object KeptTypefaces {
    private val kept = java.util.concurrent.ConcurrentHashMap<String, android.graphics.Typeface>()

    fun file(context: android.content.Context, id: Int): android.graphics.Typeface =
        kept.computeIfAbsent("$id") { context.applicationContext.resources.getFont(id) }

    /** [axes] in the form of CSS font-variation-settings; empty for the file as it is. */
    fun cut(context: android.content.Context, id: Int, axes: String): android.graphics.Typeface {
        val file = file(context, id)
        if (axes.isEmpty()) return file
        return kept.computeIfAbsent("$id $axes") {
            android.graphics.Paint().apply { typeface = file; fontVariationSettings = axes }.typeface
        }
    }
}

/** A font of the app for Compose, which would otherwise create and drop typefaces through a cache of sixteen. */
@OptIn(ExperimentalTextApi::class)
internal data class KeptFont(val id: Int, override val weight: FontWeight = FontWeight.Normal,
    private val axes: FontVariation.Settings = FontVariation.Settings()) : AndroidFont(FontLoadingStrategy.Blocking, Loader, axes) {
    override val style: FontStyle get() = FontStyle.Normal

    private object Loader : TypefaceLoader {
        override fun loadBlocking(context: android.content.Context, font: AndroidFont): android.graphics.Typeface {
            font as KeptFont
            val density = androidx.compose.ui.unit.Density(context)
            return KeptTypefaces.cut(context, font.id, font.axes.settings.joinToString { "'${it.axisName}' ${it.toVariationValue(density)}" })
        }
        override suspend fun awaitLoad(context: android.content.Context, font: AndroidFont) = loadBlocking(context, font)
    }
}

@OptIn(ExperimentalTextApi::class)
internal object FluidityTypography {
    private fun family(optical: Int) = FontFamily(listOf(400,450,500,550,600,650,700).map {
        KeptFont(R.font.inter_variable, FontWeight(it),
            FontVariation.Settings(FontVariation.weight(it),FontVariation.opticalSizing(optical.sp)))
    })
    val body by lazy { family(14) }
    // V40: UI titles use the very same Inter family and optical settings as body copy.
    val heading get() = body
    val dialog get() = body
    // Retain the former title families for explicitly protected literary surfaces.
    val literaryHeading by lazy { family(24) }
    val literaryDialog by lazy { FontFamily(KeptFont(R.font.manrope_variable,FontWeight.SemiBold,
        FontVariation.Settings(FontVariation.weight(600)))) }
    val mono by lazy { FontFamily(KeptFont(R.font.jetbrains_mono_regular)) }
    /**
     * Creates the four typefaces of the first chat screen: the composer, the header and the composer's placeholder in this
     * family, and the sentence above the chat in the general one. Compose shares one typeface cache in a process and
     * otherwise creates them one by one while it measures the first frame. Safe on any thread: a text that comes first
     * creates its typeface itself, as before.
     */
    fun warm(context: android.content.Context) {
        val resolver = androidx.compose.ui.text.font.createFontFamilyResolver(context.applicationContext)
        for (weight in intArrayOf(550, 700, 500)) resolver.resolve(body, FontWeight(weight))
        resolver.resolve(AksaraTypography.body, FontWeight(700))
    }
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
    fun effect(w:Float,h:Float,r:Float,density:Float,refractionScale:Float=1f,lightX:Float=0f,lightY:Float=1f,
               touchX:Float=0f,touchY:Float=0f,touchAmount:Float=0f,physics:Boolean=true):RenderEffect? {
        if(Build.VERSION.SDK_INT < 33 || w <= 1f || h <= 1f) return null
        val activeShader = shader ?: return null
        val corner=r.coerceIn(0f,minOf(w,h)*.5f)
        val amount=refractionScale.coerceIn(0f,1f)
        fun q(v:Float,step:Float)=kotlin.math.round(v/step)*step
        val press=q(touchAmount.coerceIn(0f,1f),.01f)
        val next=listOf(w,h,corner,amount,q(lightX,.02f),q(lightY,.02f),if(press>0f)q(touchX,1f) else 0f,if(press>0f)q(touchY,1f) else 0f,press,if(physics)1f else 0f,density)
        if(next == key) return cached
        key=next
        cached=runCatching {
            activeShader.setFloatUniform("extent",w,h)
            activeShader.setFloatUniform("corner",corner)
            activeShader.setFloatUniform("strength",amount)
            activeShader.setFloatUniform("light",next[4],next[5])
            activeShader.setFloatUniform("touch",next[6],next[7],if(physics)press else 0f)
            activeShader.setFloatUniform("physics",next[9])
            activeShader.setFloatUniform("unit",density)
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
            // 0 for glass that does not react to touch and has no colour separation.
            uniform float physics;
            // Pixels per dp: the rim is as thick on every screen.
            uniform float unit;
            half4 main(float2 p) {
                float2 center = extent*0.5;
                float2 local = p-center;
                float2 q = abs(local) - (center-float2(corner));
                float distance = -(length(max(q,float2(0.0)))+min(max(q.x,q.y),0.0)-corner);
                float inner = min(extent.x,extent.y)*0.5;
                float band = clamp(inner*0.53, 4.0*unit, 41.0*unit);
                // The rim turns the corner on a radius at least as wide as itself, so its light has no seam there.
                float2 turn = abs(local) - (center-float2(min(max(corner,band),inner)));
                float2 outside = max(turn,float2(0.0));
                float2 normal = length(outside)>0.001 ? normalize(outside)*sign(local) : float2(0.0);
                // A rounded, thick edge: nearly flat inside, steep at the rim.
                float rise = clamp(1.0-distance/band, 0.0, 1.0);
                float bevel = 1.0-sqrt(max(1.0-rise*rise, 0.0));
                float2 bend = -normal*band*1.25*bevel*strength;
                // Touch: a local, spring-driven compression magnifies the scene under the finger.
                float2 toTouch = p-touch.xy;
                float reach = max(min(extent.x,extent.y)*0.55, 24.0);
                float pressure = touch.z*exp(-dot(toTouch,toTouch)/(reach*reach));
                bend -= toTouch*0.09*pressure;
                float2 samplePoint = clamp(p+bend, float2(0.5),extent-float2(0.5));
                half4 scene = backdrop.eval(samplePoint);
                // Dispersion lives only inside the bevel: red bends slightly more than blue, never in the interior.
                if (physics > 0.5 && bevel > 0.002) {
                    scene.r = backdrop.eval(clamp(p+bend*1.06, float2(0.5),extent-float2(0.5))).r;
                    scene.b = backdrop.eval(clamp(p+bend*0.94, float2(0.5),extent-float2(0.5))).b;
                }
                // Light stays inside the bevel and fades with it: brighter towards the light, fainter opposite, no outline.
                float facing = dot(normal, -normalize(light+float2(0.0001)));
                float near = max(facing,0.0);
                float far = max(-facing,0.0);
                half sheen = half((near*near*0.34 + far*far*0.16)*bevel*strength + pressure*0.035*physics + 0.012);
                scene.rgb = min(scene.rgb*half(1.03) + half3(sheen)*scene.a, half3(scene.a));
                return scene;
            }
        """
    }
}
