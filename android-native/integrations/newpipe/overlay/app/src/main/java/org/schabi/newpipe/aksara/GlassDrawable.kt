/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package org.schabi.newpipe.aksara

import android.content.res.Resources
import android.graphics.Canvas
import android.graphics.Color
import com.google.android.material.tabs.TabLayout
import android.util.AttributeSet
import android.util.TypedValue
import my.aksara.look.GlassSurface
import my.aksara.look.WallpaperPicture
import org.schabi.newpipe.R
import org.xmlpull.v1.XmlPullParser

/** Aksara's wallpaper, for `<drawable class="org.schabi.newpipe.aksara.WallpaperDrawable"/>`. */
class WallpaperDrawable : WallpaperPicture() {
    override fun getConstantState() = object : ConstantState() {
        override fun newDrawable() = WallpaperDrawable()
        override fun getChangingConfigurations() = 0
    }
}

/** Aksara's glass, for `<drawable class="org.schabi.newpipe.aksara.GlassDrawable" app:glassRadius="20dp"/>`. */
class GlassDrawable private constructor(private var state: State) : GlassSurface() {
    constructor() : this(State())

    init {
        show()
    }

    override fun inflate(resources: Resources, parser: XmlPullParser, attributes: AttributeSet, theme: Resources.Theme?) {
        val values = theme?.obtainStyledAttributes(attributes, R.styleable.GlassDrawable, 0, 0)
            ?: resources.obtainAttributes(attributes, R.styleable.GlassDrawable)
        state.radius = values.getDimension(R.styleable.GlassDrawable_glassRadius, state.radius)
        // Android reads a drawable without a theme first and applies the theme after that.
        val color = values.peekValue(R.styleable.GlassDrawable_glassColor)
        if (color?.type == TypedValue.TYPE_ATTRIBUTE) {
            state.themed = intArrayOf(color.data)
        } else {
            state.flat = values.getColor(R.styleable.GlassDrawable_glassColor, state.flat)
        }
        values.recycle()
        state.density = resources.displayMetrics.density
        show()
    }

    override fun canApplyTheme() = state.themed != null

    override fun applyTheme(theme: Resources.Theme) {
        val values = theme.obtainStyledAttributes(state.themed ?: return)
        state.flat = values.getColor(0, state.flat)
        values.recycle()
        state.themed = null
        show()
    }

    override fun draw(canvas: Canvas) {
        // The indicator is drawn by the scrolling strip, not installed as a View background.
        // Bind its coordinate owner here, before the strip draws the animated bounds.
        val tabs = view() as? TabLayout
        if (tabs != null) {
            val indicator = tabs.tabSelectedIndicator as? GlassDrawable
            val strip = tabs.getChildAt(0)
            if (indicator != null && indicator !== this && strip != null && indicator.callback !== strip) {
                indicator.selectionLens = true
                indicator.callback = strip
            }
        }
        super.draw(canvas)
    }

    private fun show() {
        radius = state.radius
        flat = state.flat
        density = state.density
    }

    override fun mutate() = apply { state = state.copy() }

    /** Android keeps this one and makes a drawable for every other view from it, so it always has the applied theme. */
    override fun getConstantState(): ConstantState = state

    private data class State(
        var radius: Float = Float.MAX_VALUE,
        var flat: Int = Color.TRANSPARENT,
        var density: Float = 1f,
        var themed: IntArray? = null
    ) : ConstantState() {
        override fun newDrawable() = GlassDrawable(this)
        override fun canApplyTheme() = themed != null
        override fun getChangingConfigurations() = 0
    }
}
