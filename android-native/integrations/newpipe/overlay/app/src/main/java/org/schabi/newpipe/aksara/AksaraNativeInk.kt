/* SPDX-License-Identifier: GPL-3.0-or-later */
package org.schabi.newpipe.aksara

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Paint
import android.graphics.Typeface
import android.util.AttributeSet
import android.util.TypedValue
import android.view.View
import android.widget.ImageView
import android.widget.TextView
import androidx.appcompat.app.AppCompatViewInflater
import androidx.appcompat.widget.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import my.aksara.look.AksaraLook
import my.aksara.look.aksaraDrawnWeight
import java.util.WeakHashMap
import java.util.concurrent.ConcurrentHashMap
import org.schabi.newpipe.R

/** Native Views: resolve ordinary theme attributes at construction, including recycled items,
 * without a hierarchy polling loop or recoloring thumbnails / explicit semantic resources. */
object AksaraNativeInk {
    private const val ANDROID = "http://schemas.android.com/apk/res/android"
    private const val APP = "http://schemas.android.com/apk/res-auto"

    private fun Context.contextual(): Boolean {
        val v = TypedValue()
        return theme.resolveAttribute(R.attr.aksaraPreserveForeground, v, true) && v.data != 0
    }

    /** The inflated window/dialog owns its actual flat surface, even when the host has another
     * wallpaper or theme. Preserve the exact owner swatch over glass; only a known flat surface
     * applies the same shared contextual contrast correction as Compose. */
    private fun surface(context: Context): Color {
        val values = context.obtainStyledAttributes(intArrayOf(
            R.attr.aksaraSurface, android.R.attr.windowBackground, android.R.attr.colorBackground))
        try {
            for (index in 0 until values.length()) {
                val argb = runCatching { values.getColorStateList(index)?.defaultColor }.getOrNull()
                if (argb != null && argb ushr 24 == 255) return Color(argb)
            }
        } finally { values.recycle() }
        // Some framework wrappers expose a drawable instead of a color. The existing theme's
        // resolved ordinary text indicates its light/dark surface, not the host activity's theme.
        val ink = context.obtainStyledAttributes(intArrayOf(android.R.attr.textColorPrimary))
        return try {
            val foreground = Color(ink.getColorStateList(0)?.defaultColor ?: android.graphics.Color.WHITE)
            if (foreground.luminance() < .5f) Color.White else Color.Black
        } finally { ink.recycle() }
    }

    private fun textInk(context: Context): Int = if (AksaraLook.isGlass)
        AksaraLook.textInkArgb() else AksaraLook.textInkFor(surface(context)).toArgb()

    private fun iconInk(context: Context): Int = if (AksaraLook.isGlass)
        AksaraLook.iconInkArgb() else AksaraLook.iconInkFor(surface(context)).toArgb()

    /** The Dashboard action is added programmatically after chrome initialization. */
    @JvmStatic
    fun dashboardIconTint(context: Context): ColorStateList = ColorStateList.valueOf(iconInk(context))

    private fun ordinary(context: Context, color: Int, keys: IntArray): Boolean {
        val values = context.obtainStyledAttributes(keys)
        return try { keys.indices.any { values.getColorStateList(it)?.defaultColor == color } }
        finally { values.recycle() }
    }

    private fun explicit(attrs: AttributeSet?, namespace: String, name: String): Boolean {
        val raw = attrs?.getAttributeValue(namespace, name) ?: return false
        // Theme role references follow the owner; explicit resources/colors retain their meaning.
        return !raw.startsWith("?")
    }

    private fun stateful(old: ColorStateList, ink: Int): ColorStateList {
        if (!old.isStateful) return ColorStateList.valueOf(ink)
        val disabled = old.getColorForState(intArrayOf(-android.R.attr.state_enabled), old.defaultColor)
        val alpha = (if (disabled != old.defaultColor && disabled ushr 24 == 255) 97 else disabled ushr 24) * (ink ushr 24) / 255
        return ColorStateList(arrayOf(intArrayOf(-android.R.attr.state_enabled), intArrayOf()),
            intArrayOf((ink and 0x00FFFFFF) or (alpha shl 24), ink))
    }

    // Keep the variable font and all cuts alive for this process just like the host's
    // KeptTypefaces cache. An Android variable cut may reference its original font memory.
    private data class FontKey(val id: Int, val weight: Int, val italic: Boolean)
    private val baseFonts = ConcurrentHashMap<Int, Typeface>()
    private val italicFonts = ConcurrentHashMap<Int, Typeface>()
    private val cuts = ConcurrentHashMap<FontKey, Typeface>()
    private val appliedFont = WeakHashMap<TextView, Boolean>()

    private data class TextRequest(val weight: Int, val italic: Boolean)

    private fun request(view: TextView, attrs: AttributeSet?): TextRequest {
        val keys = intArrayOf(android.R.attr.textAppearance, android.R.attr.textStyle, android.R.attr.textFontWeight)
        val direct = view.context.obtainStyledAttributes(attrs, keys)
        val appearance: Int
        val style: Int
        val weight: Int
        try {
            appearance = direct.getResourceId(0, 0)
            style = direct.getInt(1, -1)
            weight = direct.getInt(2, -1)
        } finally { direct.recycle() }
        var appearanceStyle = -1
        var appearanceWeight = -1
        if (appearance != 0) {
            val values = view.context.obtainStyledAttributes(appearance, keys)
            try {
                appearanceStyle = values.getInt(1, -1)
                appearanceWeight = values.getInt(2, -1)
            } finally { values.recycle() }
        }
        val effectiveStyle = if (style >= 0) style else if (appearanceStyle >= 0) appearanceStyle
            else view.typeface?.style ?: Typeface.NORMAL
        // The inherited XML family already maps normal 400 to optical 500. Do not read its
        // drawn weight and uplift a second time: use explicit requested weight/style instead.
        val requested = when {
            weight in 1..1000 -> weight
            style >= 0 && style and Typeface.BOLD != 0 -> 700
            appearanceWeight in 1..1000 -> appearanceWeight
            effectiveStyle and Typeface.BOLD != 0 -> 700
            else -> 400
        }
        return TextRequest(requested, effectiveStyle and Typeface.ITALIC != 0)
    }

    private fun canonicalTypeface(view: TextView, attrs: AttributeSet?) {
        // Explicit faces (e.g. the kaomoji/mono artwork) and explicit variable axes remain local.
        if (explicit(attrs, ANDROID, "fontFamily") || explicit(attrs, APP, "fontFamily") ||
            explicit(attrs, ANDROID, "fontVariationSettings") || explicit(attrs, APP, "fontVariationSettings")) return
        val id = AksaraLook.current.font
        if (id == 0) return
        // NewPipeTextView and the inflater may both see the same widget. Never remap a cut.
        synchronized(appliedFont) {
            if (appliedFont[view] == true) return
            val request = request(view, attrs)
            val weight = aksaraDrawnWeight(request.weight, AksaraLook.current.theme == AksaraLook.Theme.GLASS)
            val key = FontKey(id, weight, request.italic)
            val face = cuts.computeIfAbsent(key) {
                val base = baseFonts.computeIfAbsent(id) { view.context.applicationContext.resources.getFont(id) }
                val source = if (request.italic) italicFonts.computeIfAbsent(id) { Typeface.create(base, Typeface.ITALIC) } else base
                Paint().apply { typeface = source; fontVariationSettings = "'opsz' 14, 'wght' $weight" }.typeface
            }
            view.typeface = face
            appliedFont[view] = true
        }
    }

    @JvmStatic
    fun text(view: TextView, attrs: AttributeSet?) {
        if (view.context.contextual()) return
        val old = view.textColors
        if (!explicit(attrs, ANDROID, "textColor") && ordinary(view.context, old.defaultColor,
                intArrayOf(android.R.attr.textColorPrimary, android.R.attr.textColorSecondary,
                    android.R.attr.textColorTertiary))) {
            canonicalTypeface(view, attrs)
            view.setTextColor(stateful(old, textInk(view.context)))
        }
        val drawables = view.compoundDrawableTintList
        if (drawables != null && !explicit(attrs, ANDROID, "drawableTint") &&
            !explicit(attrs, APP, "drawableTint") && ordinary(view.context, drawables.defaultColor,
                intArrayOf(android.R.attr.textColorPrimary, android.R.attr.textColorSecondary,
                    androidx.appcompat.R.attr.colorControlNormal, androidx.appcompat.R.attr.colorAccent))) {
            view.compoundDrawableTintList = stateful(drawables, iconInk(view.context))
        }
    }

    @JvmStatic
    fun tabs(view: com.google.android.material.tabs.TabLayout) {
        if (view.context.contextual()) return
        // The chosen tab has a clear lens under it, on the same wallpaper: its ink is the ink of the others.
        val selected = intArrayOf(android.R.attr.state_selected)
        fun selectedInk(old: ColorStateList?, ordinaryInk: Int): Int =
            if (AksaraLook.isGlass) ordinaryInk else old?.getColorForState(selected, old.defaultColor) ?: ordinaryInk
        val oldIcons = view.tabIconTint
        val oldText = view.tabTextColors
        val iconInk = iconInk(view.context)
        val textInk = textInk(view.context)
        view.tabIconTint = ColorStateList(arrayOf(selected, intArrayOf()),
            intArrayOf(selectedInk(oldIcons, iconInk), iconInk))
        view.tabTextColors = ColorStateList(arrayOf(selected, intArrayOf()),
            intArrayOf(selectedInk(oldText, textInk), textInk))
    }

    /** Material masks the touch of a tab with a rectangle; this one has the shape of the lens that moves under it. */
    @JvmStatic
    fun tabTouch(view: View) {
        view.foreground = androidx.core.content.ContextCompat.getDrawable(view.context, R.drawable.aksara_tab_touch)
    }

    @JvmStatic
    fun chrome(toolbar: androidx.appcompat.widget.Toolbar, drawer: com.google.android.material.navigation.NavigationView) {
        if (!toolbar.context.contextual()) {
            val text = textInk(toolbar.context)
            val icon = iconInk(toolbar.context)
            toolbar.setTitleTextColor(text)
            toolbar.setSubtitleTextColor(text)
            toolbar.navigationIcon?.mutate()?.setTint(icon)
            toolbar.overflowIcon?.mutate()?.setTint(icon)
        }
        if (!drawer.context.contextual()) {
            val text = textInk(drawer.context)
            val icon = iconInk(drawer.context)
            drawer.itemTextColor = drawer.itemTextColor?.let { stateful(it, text) } ?: ColorStateList.valueOf(text)
            drawer.itemIconTintList = drawer.itemIconTintList?.let { stateful(it, icon) } ?: ColorStateList.valueOf(icon)
        }
    }

    @JvmStatic
    fun image(view: ImageView, attrs: AttributeSet?) {
        if (view.context.contextual() ||
            explicit(attrs, ANDROID, "tint") || explicit(attrs, APP, "tint")) return
        val old = view.imageTintList ?: (view as? AppCompatImageView)?.supportImageTintList
            ?: (view as? AppCompatImageButton)?.supportImageTintList ?: return
        if (ordinary(view.context, old.defaultColor,
                intArrayOf(android.R.attr.textColorPrimary, android.R.attr.textColorSecondary,
                    androidx.appcompat.R.attr.colorControlNormal, androidx.appcompat.R.attr.colorAccent))) {
            val next = stateful(old, iconInk(view.context))
            view.imageTintList = next
            (view as? AppCompatImageView)?.supportImageTintList = next
            (view as? AppCompatImageButton)?.supportImageTintList = next
        }
    }
}

/** AppCompat's standard widgets and supported fully-qualified views use the same role resolver. */
class AksaraViewInflater : AppCompatViewInflater() {
    override fun createTextView(context: Context, attrs: AttributeSet): AppCompatTextView =
        super.createTextView(context, attrs).also { AksaraNativeInk.text(it, attrs) }

    override fun createButton(context: Context, attrs: AttributeSet): AppCompatButton =
        super.createButton(context, attrs).also { AksaraNativeInk.text(it, attrs) }

    override fun createEditText(context: Context, attrs: AttributeSet): AppCompatEditText =
        super.createEditText(context, attrs).also { AksaraNativeInk.text(it, attrs) }

    override fun createImageView(context: Context, attrs: AttributeSet): AppCompatImageView =
        super.createImageView(context, attrs).also { AksaraNativeInk.image(it, attrs) }

    override fun createImageButton(context: Context, attrs: AttributeSet): AppCompatImageButton =
        super.createImageButton(context, attrs).also { AksaraNativeInk.image(it, attrs) }

    override fun createView(context: Context, name: String, attrs: AttributeSet): View? = when (name) {
        "androidx.appcompat.widget.AppCompatTextView" -> createTextView(context, attrs)
        "androidx.appcompat.widget.AppCompatButton" -> createButton(context, attrs)
        "androidx.appcompat.widget.AppCompatImageView" -> createImageView(context, attrs)
        "androidx.appcompat.widget.AppCompatImageButton" -> createImageButton(context, attrs)
        else -> super.createView(context, name, attrs)
    }
}
