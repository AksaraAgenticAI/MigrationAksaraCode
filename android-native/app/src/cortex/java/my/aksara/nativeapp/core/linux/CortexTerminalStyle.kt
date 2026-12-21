package my.aksara.nativeapp.core.linux

import android.graphics.Paint
import android.util.TypedValue
import com.termux.view.TerminalRenderer
import com.termux.view.TerminalView
import my.aksara.nativeapp.R

/**
 * Clean Workspace terminal typography. The terminal draws directly over the shared wallpaper: the view and the
 * renderer paint no default background (Termux draws only cells whose background differs from the default, so
 * explicit ANSI backgrounds and full-screen applications keep theirs).
 *
 * Text uses the real JetBrains Mono NL Medium face at 11sp (no synthetic weight; ANSI bold keeps the renderer's
 * own bold handling). Over the photographic Default wallpaper a subtle dark shadow keeps white and coloured output
 * readable on light and dark areas; flat Light/Dark themes have no shadow.
 */
internal object CortexTerminalStyle {
    const val TEXT_SP = 11f

    fun apply(view: TerminalView, theme: String) {
        val context = view.context
        view.setBackgroundColor(android.graphics.Color.TRANSPARENT)
        view.setTextSize(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, TEXT_SP, context.resources.displayMetrics).toInt().coerceAtLeast(1))
        // setTextSize and setTypeface each replace the renderer, so the shadow is applied after both.
        view.setTypeface(context.resources.getFont(R.font.jetbrains_mono_medium))
        applyShadow(view, theme)
    }

    /** Re-applied on theme change. Only wallpaper (Default) mode carries a shadow. */
    fun applyShadow(view: TerminalView, theme: String) {
        val paint = rendererPaint(view.mRenderer) ?: return
        if (theme == "light" || theme == "dark") paint.clearShadowLayer()
        else {
            val density = view.resources.displayMetrics.density
            paint.setShadowLayer(1.6f * density, 0f, .5f * density, 0x8C000000.toInt())
        }
        view.invalidate()
    }

    // The pinned terminal-view 0.118.0 keeps its text paint private and exposes no shadow setting. If a different
    // version changes that field, the terminal renders exactly as before, without a shadow.
    private val paintField by lazy { runCatching { TerminalRenderer::class.java.getDeclaredField("mTextPaint").apply { isAccessible = true } }.getOrNull() }
    private fun rendererPaint(renderer: TerminalRenderer?): Paint? = renderer?.let { runCatching { paintField?.get(it) as? Paint }.getOrNull() }
}
