package my.aksara.nativeapp.feature.chat

import android.graphics.Bitmap
import androidx.annotation.RequiresApi
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import kotlin.math.cos
import kotlin.math.sin

/** Where Fireflies Gather. A single river pass, then a bounded set of small lights. */
internal class FireflyScene : LiveScene {
    private val swarm = FireflySwarm()
    override val swift get() = swarm.swift
    override val viewportInput get() = true

    override fun feel(hour: Double, music: Boolean) {
        swarm.night = drowsiness(hour)
        swarm.music = music
    }

    override fun hear(listening: Boolean, speaking: Boolean, level: Float) {
        swarm.voice = if (speaking || listening) level.toDouble() else 0.0
    }

    override fun advance(seconds: Double, finger: FloatArray?) = swarm.advance(seconds, finger)

    @RequiresApi(33)
    override fun paint(width: Float, height: Float, leanX: Float, leanY: Float, piece: LivePiece) {
        swarm.aspect = width.coerceAtLeast(1f).toDouble() / height.coerceAtLeast(1f)
        val t = swarm.clock
        piece.draw(0, 0f, 0f, width, height) { s ->
            s.setFloatUniform("drift", sin(t*.73).toFloat(), cos(t*.48).toFloat(),
                leanX.coerceIn(-1f, 1f), leanY.coerceIn(-1f, 1f))
            s.setFloatUniform("ring", swarm.waveX.toFloat(), swarm.waveY.toFloat(), swarm.waveAge.toFloat())
            s.setFloatUniform("moonlight", (1.04 - .16*swarm.night + .08*swarm.energy).toFloat())
        }
    }

    override fun DrawScope.details(pictures: List<Bitmap>) {
        val scale = size.minDimension / 400f
        for (fly in swarm.flies) {
            val at = Offset(size.width * fly.x.toFloat(), size.height * fly.y.toFloat())
            val r = scale * (.55f + 1.18f * fly.depth.toFloat())
            val alpha = fly.glow.toFloat()
            drawCircle(Color(0xFF49FFC5), r * 6f, at, .052f * alpha)
            drawCircle(Color(0xFF74FFD0), r * 3f, at, .16f * alpha)
            drawCircle(Color(0xFFCEFFCE), r, at, alpha)
            drawCircle(Color(0xFFF1FFF9), r * .53f, at, alpha)
        }
    }

    companion object {
        // The waterline and boat mask are in artwork coordinates, independent of the crop.
        const val RIVER = """
            uniform shader river;
            uniform float4 drift;
            uniform float3 ring;
            uniform float moonlight;
            half4 main(float2 p) {
                float2 art = float2(841.0,1870.0);
                float2 crop = size / (1.025 * max(size.x/art.x,size.y/art.y));
                float2 q = p / size * crop + (art-crop)*float2(.70,.50) + drift.zw*float2(6.0,8.0);
                float2 uv = q/art;
                float water = smoothstep(.566,.596,uv.y)*(1.0-smoothstep(.75,.87,uv.y));
                water *= 1.0-smoothstep(.77,.88,uv.x);
                float hull = smoothstep(.334,.37,uv.x)*(1.0-smoothstep(.76,.81,uv.x))
                    *smoothstep(.64,.66,uv.y-.08*(uv.x-.37));
                water *= 1.0-hull;
                if (water > 0.0) {
                    float wave = noise(q*float2(.011,.148)+drift.xy*1.4)-.5;
                    float ripple = 0.0;
                    if (ring.z < 1.8) {
                        float2 delta = (p-size*ring.xy)/min(size.x,size.y);
                        float dist = length(delta*float2(1.0,2.3))-.31*ring.z;
                        ripple = sin(dist*105.0)*(1.0-smoothstep(.0,.115,abs(dist)))*(1.0-ring.z/1.8);
                    }
                    q += water * (wave*float2(6.5,2.4)+ripple*float2(1.6,3.6));
                }
                half4 col = river.eval(q);
                col.rgb = min(half3(1.0), col.rgb*half(moonlight));
                return col;
            }
        """
    }
}
