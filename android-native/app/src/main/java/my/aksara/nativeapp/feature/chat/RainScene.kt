package my.aksara.nativeapp.feature.chat

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Shader
import androidx.annotation.RequiresApi
import androidx.compose.ui.graphics.drawscope.DrawScope
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** When the Rain Remembers. Keep the water screen-aligned while the city uses a centre crop. */
internal class RainScene : LiveScene {
    private var seconds = 0.0
    private var contact: FloatArray? = null
    private var pane: Pane? = null
    override val swift get() = contact != null

    override fun advance(seconds: Double, finger: FloatArray?) {
        this.seconds = seconds
        contact = finger
    }

    private class Pane(val ratio: Float) {
        // Bound upload size independently of phone resolution and multi-window resizing.
        private val width = sqrt(288000f * ratio).roundToInt()
        private val height = (288000f / width).roundToInt()
        val field = RainField(width, height)
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        var renderedAt = Double.NaN
        var waterInput: BitmapShader? = null
    }

    @RequiresApi(33)
    override fun paint(width: Float, height: Float, leanX: Float, leanY: Float, piece: LivePiece) {
        if (width <= 0f || height <= 0f) return
        val ratio = (width / height).coerceIn(.25f, 4f)
        val current = pane?.takeIf { abs(it.ratio / ratio - 1f) < .12f } ?: Pane(ratio).also { pane = it }
        val field = current.field
        // A layout or backdrop redraw can happen without the scene clock advancing.
        // Never wipe twice or upload a duplicate bitmap at that same instant.
        if (current.renderedAt != seconds || current.waterInput == null) {
            field.advance(seconds, contact, leanX.coerceIn(-1f, 1f))
            current.bitmap.setPixels(field.pixels, 0, field.width, 0, 0, field.width, field.height)
            current.waterInput = BitmapShader(current.bitmap, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply {
                filterMode = BitmapShader.FILTER_MODE_LINEAR
            }
            current.renderedAt = seconds
        }
        piece.draw(0, 0f, 0f, width, height) { shader ->
            // Rebind each new bitmap generation so the render thread sees the update.
            shader.setInputBuffer("water", checkNotNull(current.waterInput))
            shader.setFloatUniform("fieldSize", field.width.toFloat(), field.height.toFloat())
            shader.setFloatUniform("cityLean", leanX.coerceIn(-1f,1f), leanY.coerceIn(-1f,1f))
        }
    }

    override fun DrawScope.details(pictures: List<Bitmap>) = Unit

    companion object {
        const val RAIN = """
            uniform shader city;
            uniform shader mist;
            uniform shader water;
            uniform float2 fieldSize;
            uniform float2 cityLean;
            float heightAt(float2 p) {
                return float(water.eval(p).r) * (255.0 / 28.0);
            }
            half4 main(float2 p) {
                float2 art = float2(540.0,1200.0);
                // Move the city within a bounded overscan. Water samples and touch stay in screen space.
                float2 q = (p-size*.5)/(max(size.x/art.x,size.y/art.y)*1.035)+art*.5
                         - cityLean*art*.009;
                float2 pixel = p/size*fieldSize;
                float2 layer = float2(water.eval(pixel).rg);
                float veil = 1.0-layer.y;
                half3 base = mix(city.eval(q).rgb, mist.eval(q).rgb, half(.73*veil))
                           + half3(.02745,.04314,.05098)*half(veil);
                if (layer.x < .001) return half4(base,1.0);
                float2 dx = float2(1.0,0.0);
                float2 dy = float2(0.0,1.0);
                float2 slope = float2(heightAt(pixel+dx)-heightAt(pixel-dx),
                                      heightAt(pixel+dy)-heightAt(pixel-dy)) / 3.0;
                float3 normal = normalize(float3(slope,1.0));
                float2 lens = clamp(q*float2(.46,.39)+float2(151.63,424.56)
                                   +normal.xy*float2(287.0,541.0),float2(.5),art-.5);
                half3 light = mix(city.eval(lens).rgb,mist.eval(lens).rgb,half(.46));
                float edge = 1.0-normal.z;
                float2 spec = normal.xy-float2(.23,-.39);
                float shine = 185.0/(1.0+105.0*dot(spec,spec));
                float rim = edge*(max(0.0,-normal.y-.27)*175.0+max(0.0,normal.y-.52)*117.0);
                float depth = layer.x*(255.0/28.0);
                half3 reflected = half3(.86,.97,1.0)*half((shine+rim)*min(1.0,depth*1.7)/255.0);
                half3 bead = light*half(.85*clamp(1.55-3.05*edge,.32,1.32))+reflected+base*half(.16);
                return half4(min(half3(1.0),mix(base,bead,half(min(1.0,depth*3.8)))),1.0);
            }
        """
    }
}
