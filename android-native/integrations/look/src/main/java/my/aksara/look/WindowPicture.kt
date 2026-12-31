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
import android.graphics.Shader
import android.graphics.ColorFilter
import android.graphics.drawable.Drawable
import android.os.Build
import android.view.View
import java.util.Collections
import java.util.WeakHashMap
import kotlin.math.min
import kotlin.math.roundToInt

/** A drawable that shows its part of the window's wallpaper, wherever in the window its view stands. */
abstract class WindowPicture : Drawable() {
    protected val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val placed = Matrix()
    private val lastPlaced = Matrix()
    private val here = IntArray(2)
    private val drawnAt = IntArray(2)
    private var shownPicture: Bitmap? = null
    private var pictureShader: BitmapShader? = null

    protected fun view(): View? {
        var owner: Any? = callback
        while (owner is Drawable) owner = owner.callback
        return owner as? View
    }

    /** The picture as this drawable's top left corner sees it, or null while there is none. */
    protected fun scene(picture: Bitmap?, outset: Int = 0): BitmapShader? {
        val view = view()
        if (view == null) return null
        // Also before there is a picture: it is drawn again when the wallpaper has been read.
        synchronized(live) { live.add(this) }
        if (picture == null) return null
        view.getLocationOnScreen(here)
        here.copyInto(drawnAt)
        if (!AksaraWallpaper.place(picture, view, here[0] + bounds.left - outset, here[1] + bounds.top - outset, placed)) return null
        val changedPicture = picture !== shownPicture
        if (changedPicture) {
            shownPicture = picture
            pictureShader = BitmapShader(picture, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply {
                if (Build.VERSION.SDK_INT >= 33) filterMode = BitmapShader.FILTER_MODE_LINEAR
            }
        }
        // The same picture still moves with its actual owner window.
        // Skip only a truly unchanged local matrix, never a new source.
        return pictureShader!!.apply {
            if (changedPicture || placed != lastPlaced) {
                setLocalMatrix(placed)
                lastPlaced.set(placed)
            }
        }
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

        // WeakHashMap keys may disappear after size is read. Kotlin Collection.toList()
        // uses a size==1 fast path that calls next() without hasNext(), and can crash
        // a foreground window during GC. Snapshot with the iterator contract, under
        // the same lock as registration, then release the lock before callbacks.
        private fun snapshotLive(): List<WindowPicture> = synchronized(live) {
            val snapshot = ArrayList<WindowPicture>()
            val iterator = live.iterator()
            while (iterator.hasNext()) snapshot.add(iterator.next())
            snapshot
        }

        fun redrawAll() = snapshotLive().forEach { it.invalidateSelf() }

        /** Before each frame of this window, what has moved is drawn again at its new place. */
        fun followMovement(root: View) = root.viewTreeObserver.addOnPreDrawListener {
            snapshotLive().forEach { it.follow() }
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
 * The shared Liquid Glass material behind native Views and Compose adapters.
 * Sample the clear picture actually drawn in this window; never run a second
 * wallpaper or capture a different application's pixels. Flat themes remain flat.
 */
open class GlassSurface(
    protected var radius: Float = Float.MAX_VALUE,
    protected var flat: Int = Color.TRANSPARENT,
    protected var density: Float = Resources.getSystem().displayMetrics.density,
    /** False for one row of a group: the rows stand edge to edge, so none of them has a rim of its own. */
    private val rim: Boolean = true,
) : WindowPicture() {
    private val over = Paint(Paint.ANTI_ALIAS_FLAG)
    protected var selectionLens = false
    private var selected = false
    private val glint by lazy { Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE } }

    /** Soft selection edge, with no uniform fill over the sampled picture. */
    private fun selectionEdge(canvas: Canvas, width: Float, height: Float, corner: Float) {
        for (step in 1..3) {
            val inset = min(step * density, min(width,height) / 4f)
            glint.strokeWidth = 2f * inset
            glint.color = Color.argb(28 - step * 5, 255, 255, 255)
            canvas.drawRoundRect(inset,inset,width-inset,height-inset,
                (corner-inset).coerceAtLeast(0f),(corner-inset).coerceAtLeast(0f),glint)
        }
    }
    private val renderer by lazy { LiquidGlassMaterial.Renderer.create() }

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
        val hardwareOptics = glass && Build.VERSION.SDK_INT >= 33 && canvas.isHardwareAccelerated
        val pad = (8f * density).roundToInt()
        val clearScene = if (hardwareOptics) scene(AksaraWallpaper.clear, if (rim) pad else 0) else null
        // Native adapters stay still like the protected Compose Dynamic Island.
        // The same material kernel and overscan geometry are used, without a
        // second sensor/gesture owner or an offscreen CPU copy.
        val lens = if (clearScene != null && rim && hardwareOptics && Build.VERSION.SDK_INT >= 33)
            renderer?.paintShader(clearScene,
                LiquidGlassMaterial.Geometry(width,height,corner,density,
                    width+2*pad,height+2*pad,pad.toFloat(),pad.toFloat()),
                if (selected || selectionLens) SELECTED_MOTION else STILL_MOTION)
            else null
        val visibleScene = lens ?: if (hardwareOptics && !rim) clearScene
            else if (glass) scene(AksaraWallpaper.settled) else null
        canvas.save()
        canvas.translate(bounds.left.toFloat(), bounds.top.toFloat())
        paint.shader = visibleScene
        if (visibleScene != null) {
            if (lens != null) {
                canvas.save()
                canvas.translate(-pad.toFloat(),-pad.toFloat())
                canvas.drawRoundRect(pad.toFloat(),pad.toFloat(),width+pad,height+pad,corner,corner,paint)
                canvas.restore()
            } else {
                canvas.drawRoundRect(0f, 0f, width, height, corner, corner, paint)
            }
        }
        over.color = when {
            visibleScene == null && glass -> BEFORE_PICTURE
            visibleScene == null -> flat
            !rim && hardwareOptics -> Color.TRANSPARENT
            // Unavailable shader/software/older Android use the existing fallback.
            lens == null -> NO_LENS
            else -> Color.TRANSPARENT
        }
        if (over.color != Color.TRANSPARENT) canvas.drawRoundRect(0f, 0f, width, height, corner, corner, over)
        if ((selected || selectionLens) && glass && lens == null && visibleScene != null) {
            selectionEdge(canvas,width,height,corner)
        } else if (selected && lens == null) {
            over.color = if (!glass && Color.luminance(flat) > 0.5f) SELECTED_ON_LIGHT else SELECTED
            canvas.drawRoundRect(0f, 0f, width, height, corner, corner, over)
        }
        canvas.restore()
    }

    override fun getOutline(outline: Outline) {
        outline.setRoundRect(bounds, min(radius, min(bounds.width(), bounds.height()) / 2f))
        outline.alpha = 0f
    }

    companion object {
        private val STILL_MOTION = LiquidGlassMaterial.Motion(lightY=1f,dispersion=false)
        private val SELECTED_MOTION = LiquidGlassMaterial.Motion(lightY=1f,dispersion=false,reflectionScale=1.35f)
        private val SELECTED = Color.argb(56, 255, 255, 255)
        private val SELECTED_ON_LIGHT = Color.argb(28, 0, 0, 0)
        private val NO_LENS = Color.argb(20, 10, 23, 34)

    }
}
