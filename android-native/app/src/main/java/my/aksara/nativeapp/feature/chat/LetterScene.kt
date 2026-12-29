package my.aksara.nativeapp.feature.chat

import android.graphics.Bitmap
import androidx.annotation.RequiresApi
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import kotlin.math.cos
import kotlin.math.sin

/** The Letter Beneath the Water. All three passes use the same viewport, including during rotation. */
internal class LetterScene : LiveScene {
    private val rig = BettaRig()
    override val swift get() = rig.swift
    override val viewportInput get() = true

    override fun feel(hour: Double, music: Boolean) {
        rig.night = drowsiness(hour)
        rig.music = music
    }

    override fun hear(listening: Boolean, speaking: Boolean, level: Float) {
        rig.sound = if (listening || speaking) level.toDouble() else 0.0
    }

    override fun watch(singer: FloatArray?) { rig.singingAt = singer }

    override fun advance(seconds: Double, finger: FloatArray?) = rig.advance(seconds, finger)

    @RequiresApi(33)
    override fun paint(width: Float, height: Float, leanX: Float, leanY: Float, piece: LivePiece) {
        rig.aspect = width.toDouble() / height.coerceAtLeast(1f)
        val span = minOf(width, height * .82f)
        val t = rig.clock
        val light = (1 - .23 * rig.night + .10 * rig.voice).toFloat()
        piece.draw(0, 0f, 0f, width, height) { s ->
            s.setFloatUniform("drift", sin(.54*t).toFloat(), cos(.37*t).toFloat(), leanX, leanY)
            s.setFloatUniform("lightLevel", light)
        }
        val x = rig.x.toFloat() * width
        val y = rig.y.toFloat() * height
        val w = span * 1.36f
        val a = rig.pitch
        val phase = rig.wave
        // The fan can extend past the screen. Keep a swept bound around the rotated fin tips.
        piece.draw(1, maxOf(0f, x - .17f*w), maxOf(0f, y - .76f*w),
            minOf(width, x + 1.06f*w), minOf(height, y + .8f*w)) { s ->
            s.setFloatUniform("root", x, y, w, light)
            s.setFloatUniform("turn", cos(a).toFloat(), sin(a).toFloat())
            s.setFloatUniform("strokePhase", sin(phase).toFloat(), cos(phase).toFloat(),
                rig.drive.toFloat(), (.5 + .5 * sin(rig.breath)).toFloat())
            s.setFloatUniform("attention", rig.gaze.toFloat(), leanX, leanY, sin(phase*2).toFloat())
        }
        val px = rig.petalX.toFloat() * width
        val py = rig.petalY.toFloat() * height
        val radius = .16f * span
        val roll = .32 * sin(t * .78) + .15 * sin(t * .39)
        piece.draw(2, px - radius, py - radius, px + radius, py + radius) { s ->
            s.setFloatUniform("curl", px, py, .21f * span, (.91 + .09 * cos(t * .86)).toFloat())
            s.setFloatUniform("rotation", cos(roll).toFloat(), sin(roll).toFloat())
            s.setFloatUniform("lightLevel", light)
        }
    }

    override fun DrawScope.details(pictures: List<Bitmap>) {
        val unit = size.minDimension / 400f
        val t = rig.clock
        for (i in 1..28) {
            val u = (i * .618034 + .021 * sin(.5*t + i)) % 1.0
            val v = 1 - (i * .3827 + t * (.004 + .001 * (i % 5))) % 1.0
            drawCircle(Color(0x38B9F2FA), unit * (.45f + .23f * (i % 4)), Offset(size.width*u.toFloat(), size.height*v.toFloat()))
        }
        val rim = Stroke(width = unit * .54f)
        for ((i, b) in rig.bubbles.withIndex()) {
            if (b.age >= 5) continue
            val alpha = minOf(1.0, b.age * 6, 5 - b.age).toFloat()
            val p = Offset(size.width*b.x.toFloat(), size.height*b.y.toFloat())
            val r = unit * (1.5f + i % 4 + .23f*b.age.toFloat())
            drawCircle(Color(0x8FD1FAFF), r, p, alpha, rim)
            drawCircle(Color.White, r * .21f, p + Offset(.34f*r, -.54f*r), alpha * .74f)
        }
    }
}

internal object LetterShaders {
    const val WATER = """
        uniform shader sea;
        uniform float4 drift;
        uniform float lightLevel;
        half4 main(float2 p) {
            float2 art = float2(841.0,1870.0);
            float2 crop = size / (1.04 * max(size.x/art.x,size.y/art.y));
            float2 uv = p / size;
            float2 q = uv * crop + (art-crop)*float2(.78,.035) + drift.zw*float2(3.0,1.0);
            float surface = 1.0-smoothstep(0.0,.37,uv.y);
            float swell = noise(q*float2(.009,.038)+drift.xy)-.5;
            q += surface * swell * float2(8.0,3.0);
            float shaft = fbm(float2(q.x*.011+q.y*.006+drift.x*.48,q.y*.0008+drift.y*.27));
            half4 c = sea.eval(q);
            c.rgb *= half(lightLevel * (.9+.22*shaft+.18*surface*swell));
            return c;
        }
    """

    // Rest landmarks measured in the 1100 x 733 cutout. The skull remains rigid.
    // Inverse skinning follows the midline first, then the separate dorsal, anal and pelvic rays.
    const val FISH = """
        uniform shader fish;
        uniform float4 root;
        uniform float2 turn;
        uniform float4 strokePhase;
        uniform float4 attention;
        float patchWeight(float2 d) {
            return 1.0-smoothstep(.08,1.0,dot(d,d));
        }
        half4 main(float2 p) {
            float2 d = (p-root.xy)/root.z;
            float2 uv = float2(dot(d,turn),dot(d,float2(-turn.y,turn.x))*1.50068)+float2(.114,.445);
            float along = smoothstep(.215,.92,uv.x);
            float fan = smoothstep(.36,.88,uv.x);
            float h = uv.y-.49;
            float fin = smoothstep(.046,.35,abs(h));
            float power = .55 + strokePhase.z*.65;
            float bend = strokePhase.x*cos(4.7*along)-strokePhase.y*sin(4.7*along);
            float ray = strokePhase.x*cos(7.0*along+5.0*h)-strokePhase.y*sin(7.0*along+5.0*h);
            uv.y -= power*(.052*along*bend+.034*fin*ray*smoothstep(.22,.42,uv.x));
            uv.x += power*(.031*fan*bend+.026*fin*ray);
            uv.x += .021*attention.w*patchWeight((uv-float2(.18,.72))/float2(.107,.19));
            float breath = strokePhase.w;
            uv.x -= .006*breath*patchWeight((uv-float2(.219,.49))/float2(.038,.067));
            uv.y -= .014*attention.w*patchWeight((uv-float2(.26,.565))/float2(.065,.065));
            uv.y -= .006*breath*patchWeight((uv-float2(.13,.478))/float2(.034,.028));
            float2 eye = (uv-float2(.166,.462))/float2(.017,.024);
            uv.y -= .0035*attention.x*patchWeight(eye);
            if (min(uv.x,uv.y)<0.0 || max(uv.x,uv.y)>1.0) return half4(0.0);
            half4 c = fish.eval(uv*float2(1100.0,733.0));
            float glint = patchWeight((eye-float2(.22,-.32)-attention.yz*.22)*4.6);
            c.rgb = min(half3(c.a), c.rgb*half(root.w*(.94+.045*ray*fin))+half3(c.a*half(glint*.64)));
            return c;
        }
    """

    const val PETAL = """
        uniform shader petal;
        uniform float4 curl;
        uniform float2 rotation;
        uniform float lightLevel;
        half4 main(float2 p) {
            float2 d = (p-curl.xy)/curl.z;
            float2 uv = float2(dot(d,rotation),dot(d,float2(-rotation.y,rotation.x))/curl.w)+.5;
            uv.y += (.94-curl.w)*uv.x*uv.x;
            if (min(uv.x,uv.y)<0.0 || max(uv.x,uv.y)>1.0) return half4(0.0);
            half4 c = petal.eval(uv*320.0);
            c.rgb = min(half3(c.a), c.rgb*half(lightLevel));
            return c;
        }
    """
}
