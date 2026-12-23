package my.aksara.nativeapp.core.design

import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance

/** Presentation-only shared policy for the existing appearance and typography systems. */
internal object AksaraVisualPolicy {
    val lightBackground=Color(0xFFF5F1EB)
    val lightSurface=Color(0xFFFFFCF8)
    val lightSecondarySurface=Color(0xFFE9E2D9)
    val lightSelectedSurface=Color(0xFFD1C6B8)
    val lightPrimary=Color(0xFF211E1B)
    val lightSecondary=Color(0xFF514A43)
    val lightMuted=Color(0xFF554E47)
    fun opticalWeight(requested:Int):Int = when(requested){
        400->500
        450->550
        500->600
        550->650
        600,650->700
        else->requested.coerceIn(1,1000)
    }
    /** One 50-unit optical weight step for secondary UI ink; no size or line-height change. */
    fun secondaryOpticalWeight(requested:Int,secondary:Boolean):Int =
        (opticalWeight(requested)+if(secondary)50 else 0).coerceAtMost(1000)
    /** One bounded precision pass over existing UI sizes; never rescale reading/terminal text. */
    fun precisionSize(size:Float,protected:Boolean=false):Float = when {
        protected || size<9f || size>=15f -> size
        size<=10f || size%1f==.5f && size!=10.5f -> size+.5f
        else -> size+1f
    }
    fun precisionLine(size:Float,line:Float,refined:Float):Float =
        if(refined==size || size<=0f)line else line*refined/size
    fun trackingSp(size:Float):Float=if(size>=14f)-.12f else 0f
    val nativeBodyAxes get()="'opsz' 14, 'wght' "+opticalWeight(400)
    fun contrastRatio(a:Color,b:Color):Float {
        val x=a.luminance();val y=b.luminance()
        return (maxOf(x,y)+.05f)/(minOf(x,y)+.05f)
    }
    /** Keep brand/semantic ink and deliberate camera or media colors intact. */
    fun readableNeutralInk(ink:Color,surface:Color):Color {
        if(ink!=lightMuted&&ink!=lightSecondary)return ink
        if(surface.alpha<.99f||surface.luminance()<.5f)return ink
        if(contrastRatio(ink,surface)>=4.5f)return ink
        return if(contrastRatio(lightSecondary,surface)>=4.5f)lightSecondary else lightPrimary
    }
    /**
     * Contrast for light ink over a bright wallpaper: a tight (1dp) glyph shadow, never a dark layer. The glass tint
     * is 8% (post-build #754), so the shadow starts at a lower wallpaper brightness and reaches a little further than
     * it did over the former 21% tint. Owner-approved 2026-12-23: denser, so white ink holds over bright sand and sky.
     * It stays a per-glyph edge, not a halo.
     */
    fun shadowAlpha(risk:Float,readable:Boolean=false):Float {
        val threshold=if(readable).45f else .60f
        if(risk<=threshold)return 0f
        return .36f+.20f*((risk-threshold)/(1f-threshold)).coerceIn(0f,1f)
    }
}
// Preserve literary and terminal content without changing its existing motion or palette.
internal val LocalAksaraPrecisionProtected=compositionLocalOf { false }
internal val LocalAksaraSurfaceColor=compositionLocalOf<Color?>{null}
