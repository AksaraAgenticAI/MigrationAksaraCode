/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package my.aksara.look

import android.content.res.Resources
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Outline
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.graphics.ColorFilter
import android.graphics.drawable.Drawable
import android.os.Build
import android.view.View
import androidx.annotation.RequiresApi
import java.util.Collections
import java.util.WeakHashMap
import kotlin.math.min

/** A drawable that shows its part of the window's wallpaper, wherever in the window its view stands. */
abstract class WindowPicture : Drawable() {
    protected val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val placed = Matrix()
    private val here = IntArray(2)
    private val drawnAt = IntArray(2)
    private var shownPicture: Bitmap? = null
    private var pictureShader: BitmapShader? = null

    private fun view(): View? {
        var owner: Any? = callback
        while (owner is Drawable) owner = owner.callback
        return owner as? View
    }

    /** The picture as this drawable's top left corner sees it, or null while there is none. */
    protected fun scene(picture: Bitmap?): BitmapShader? {
        val view = view()
        if (view == null) return null
        // Also before there is a picture: it is drawn again when the wallpaper has been read.
        live += this
        if (picture == null) return null
        view.getLocationOnScreen(here)
        here.copyInto(drawnAt)
        if (picture !== shownPicture) {
            shownPicture = picture
            pictureShader = BitmapShader(picture, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply {
                if (Build.VERSION.SDK_INT >= 33) filterMode = BitmapShader.FILTER_MODE_LINEAR
            }
        }
        if (!AksaraWallpaper.place(picture, here[0] + bounds.left, here[1] + bounds.top, placed)) return null
        return pictureShader!!.apply { setLocalMatrix(placed) }
    }

    /** Lists and sheets move their views without drawing them again, so what is behind them is asked for again here. */
    private fun follow() {
        val view = view() ?: return
        // A registered drawable can outlive a visible activity (e.g. the music app behind Chat).
        // Do not query coordinates or invalidate it until its window is actually visible again.
        if (!view.isAttachedToWindow || view.windowVisibility != View.VISIBLE || !view.isShown) return
        view.getLocationOnScreen(here)
        if (here[0] != drawnAt[0] || here[1] != drawnAt[1]) invalidateSelf()
    }

    override fun setAlpha(alpha: Int) {
        if (paint.alpha == alpha) return
        paint.alpha = alpha
        invalidateSelf()
    }

    override fun getAlpha() = paint.alpha

    override fun setColorFilter(colorFilter: ColorFilter?) = Unit

    @Deprecated("Deprecated in Java")
    override fun getOpacity() = PixelFormat.TRANSLUCENT

    companion object {
        /** Under the glass until the wallpaper has been read. */
        val BEFORE_PICTURE = Color.rgb(24, 24, 27)

        private val live: MutableSet<WindowPicture> = Collections.newSetFromMap(WeakHashMap())

        fun redrawAll() = live.toList().forEach { it.invalidateSelf() }

        /** Before each frame of this window, what has moved is drawn again at its new place. */
        fun followMovement(root: View) = root.viewTreeObserver.addOnPreDrawListener {
            live.toList().forEach { it.follow() }
            true
        }
    }
}

/** What is behind everything in Liquid Glass: Aksara's wallpaper. */
open class WallpaperPicture : WindowPicture() {
    override fun draw(canvas: Canvas) {
        val scene = scene(AksaraWallpaper.clear)
        paint.shader = scene
        if (scene == null) paint.color = BEFORE_PICTURE
        canvas.save()
        canvas.translate(bounds.left.toFloat(), bounds.top.toFloat())
        canvas.drawRect(0f, 0f, bounds.width().toFloat(), bounds.height().toFloat(), paint)
        canvas.restore()
    }
}

/**
 * Aksara's Liquid Glass 2.0 as a background for any view: clear, with a thick rim that bends the wallpaper behind it
 * like a lens. Light and Dark show the flat surface of their theme instead.
 */
open class GlassSurface(
    protected var radius: Float = Float.MAX_VALUE,
    protected var flat: Int = Color.TRANSPARENT,
    protected var density: Float = Resources.getSystem().displayMetrics.density,
    /** False for one row of a group: the rows stand edge to edge, so none of them has a rim of its own. */
    private val rim: Boolean = true,
) : WindowPicture() {
    private val over = Paint(Paint.ANTI_ALIAS_FLAG)
    private var selected = false
    private var shader: Any? = null
    private var lensWidth = Float.NaN
    private var lensHeight = Float.NaN
    private var lensCorner = Float.NaN
    private var lensDensity = Float.NaN

    /** Rows and tabs that are selected say so without a second kind of surface. */
    override fun isStateful() = true

    override fun onStateChange(state: IntArray): Boolean {
        val next = state.any {
            it == android.R.attr.state_selected || it == android.R.attr.state_checked || it == android.R.attr.state_activated
        }
        if (next == selected) return false
        selected = next
        return true
    }

    override fun draw(canvas: Canvas) {
        val width = bounds.width().toFloat()
        val height = bounds.height().toFloat()
        if (width <= 0 || height <= 0) return
        val corner = min(radius, min(width, height) / 2f)
        val glass = AksaraLook.isGlass
        val scene = if (glass) scene(AksaraWallpaper.settled) else null
        canvas.save()
        canvas.translate(bounds.left.toFloat(), bounds.top.toFloat())
        if (scene != null) {
            paint.shader = if (rim && Build.VERSION.SDK_INT >= 33) lens(scene, width, height, corner) else scene
            canvas.drawRoundRect(0f, 0f, width, height, corner, corner, paint)
        }
        over.color = when {
            scene == null && glass -> BEFORE_PICTURE
            scene == null -> flat
            // Android 12 and older have no lens, so there a trace of tint marks where the glass is.
            Build.VERSION.SDK_INT < 33 -> NO_LENS
            !rim -> LIFT
            else -> Color.TRANSPARENT
        }
        if (over.color != Color.TRANSPARENT) canvas.drawRoundRect(0f, 0f, width, height, corner, corner, over)
        if (selected) {
            over.color = if (!glass && Color.luminance(flat) > 0.5f) SELECTED_ON_LIGHT else SELECTED
            canvas.drawRoundRect(0f, 0f, width, height, corner, corner, over)
        }
        canvas.restore()
    }

    @RequiresApi(33)
    private fun lens(scene: BitmapShader, width: Float, height: Float, corner: Float): Shader {
        val lens = shader as? RuntimeShader ?: RuntimeShader(LENS).also { shader = it }
        lens.setInputShader("backdrop", scene)
        // Moving over the wallpaper still rebinds the scene every draw. Geometry uniforms only
        // change when the surface is resized or its density/radius changes, not on every scroll frame.
        if (lensWidth != width || lensHeight != height) {
            lens.setFloatUniform("extent", width, height)
            lensWidth = width; lensHeight = height
        }
        if (lensCorner != corner) {
            lens.setFloatUniform("corner", corner)
            lensCorner = corner
        }
        if (lensDensity != density) {
            lens.setFloatUniform("unit", density)
            lensDensity = density
        }
        return lens
    }

    override fun getOutline(outline: Outline) {
        outline.setRoundRect(bounds, min(radius, min(bounds.width(), bounds.height()) / 2f))
        outline.alpha = 0f
    }

    companion object {
        private val SELECTED = Color.argb(56, 255, 255, 255)
        private val SELECTED_ON_LIGHT = Color.argb(28, 0, 0, 0)
        private val LIFT = Color.argb(30, 255, 255, 255)
        private val NO_LENS = Color.argb(20, 10, 23, 34)

        /** The lens of Aksara's own glass (AksaraFluidity.kt), without touch, for a surface that stays still. */
        internal const val LENS = """
            uniform shader backdrop;
            uniform float2 extent;
            uniform float corner;
            uniform float unit;
            half4 main(float2 p) {
                float2 center = extent*0.5;
                float2 local = p-center;
                float2 q = abs(local) - (center-float2(corner));
                float distance = -(length(max(q,float2(0.0)))+min(max(q.x,q.y),0.0)-corner);
                float inner = min(extent.x,extent.y)*0.5;
                float band = clamp(inner*0.53, 4.0*unit, 41.0*unit);
                float2 turn = abs(local) - (center-float2(min(max(corner,band),inner)));
                float2 outside = max(turn,float2(0.0));
                float2 normal = length(outside)>0.001 ? normalize(outside)*sign(local) : float2(0.0);
                float rise = clamp(1.0-distance/band, 0.0, 1.0);
                float bevel = 1.0-sqrt(max(1.0-rise*rise, 0.0));
                float2 bend = -normal*band*1.25*bevel;
                half4 scene = backdrop.eval(clamp(p+bend, float2(0.5),extent-float2(0.5)));
                float facing = dot(normal, float2(0.0,-1.0));
                float near = max(facing,0.0);
                float far = max(-facing,0.0);
                half sheen = half((near*near*0.34 + far*far*0.16)*bevel + 0.012);
                scene.rgb = min(scene.rgb*half(1.03) + half3(sheen)*scene.a, half3(scene.a));
                return scene;
            }
        """
    }
}
