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
 * Owner-approved post-build #754: the grid keeps a monospace face (Main Chat's proportional Inter cannot hold fixed
 * cells, cursor alignment or wide-character widths), optically matched to Main Chat's heavier body weight: the real
 * JetBrains Mono NL SemiBold face (600, same 2.242 release as the bundled Regular; no synthetic weight) at 12sp.
 * Termux measures cell width and line height from the face, so the grid, cursor and Unicode widths follow it. ANSI
 * bold keeps the renderer's own bold handling. Over the photographic Default wallpaper a tight dark glyph shadow (no
 * wide blur) keeps white and coloured output sharp on light and dark areas; flat Light/Dark themes have no shadow.
 */
internal object CortexTerminalStyle {
    const val TEXT_SP = 12f
    /** Shadow geometry in dp: a crisp edge under each glyph rather than a soft halo. */
    const val SHADOW_RADIUS_DP = .8f
    const val SHADOW_OFFSET_DP = .5f
    const val SHADOW_COLOR = 0xA6000000.toInt()

    /** Palette entries that `aksara-signature-terminal` prints Aksara's header and prompt with. Both are reds in any terminal. */
    const val SIGNATURE_INDEX = 88
    const val STATUS_INDEX = 124

    /**
     * Owner decision 2026-12-24: red over a wallpaper, where the former green sank into the sea. A deep red over a
     * bright picture and a light one over a dark picture; the flat themes keep their green.
     */
    fun signatureColor(theme: String, wallpaperLuminance: Float): Int = when {
        theme == "light" -> 0xFF155D55.toInt()
        theme == "dark" -> 0xFF9BE3D6.toInt()
        wallpaperLuminance > .5f -> 0xFFB3001B.toInt()
        else -> 0xFFFF6B6B.toInt()
    }

    fun apply(view: TerminalView, theme: String) {
        val context = view.context
        view.setBackgroundColor(android.graphics.Color.TRANSPARENT)
        view.setTextSize(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, TEXT_SP, context.resources.displayMetrics).toInt().coerceAtLeast(1))
        // setTextSize and setTypeface each replace the renderer, so the shadow is applied after both.
        view.setTypeface(my.aksara.nativeapp.core.design.KeptTypefaces.file(context,R.font.jetbrains_mono_semibold))
        applyShadow(view, theme)
    }

    /** Re-applied on theme change. Only wallpaper (Default) mode carries a shadow. */
    fun applyShadow(view: TerminalView, theme: String) {
        val paint = rendererPaint(view.mRenderer) ?: return
        if (theme == "light" || theme == "dark") paint.clearShadowLayer()
        else {
            val density = view.resources.displayMetrics.density
            paint.setShadowLayer(SHADOW_RADIUS_DP * density, 0f, SHADOW_OFFSET_DP * density, SHADOW_COLOR)
        }
        view.invalidate()
    }

    // The pinned terminal-view 0.118.0 keeps its text paint private and exposes no shadow setting. If a different
    // version changes that field, the terminal renders exactly as before, without a shadow.
    private val paintField by lazy { runCatching { TerminalRenderer::class.java.getDeclaredField("mTextPaint").apply { isAccessible = true } }.getOrNull() }
    private fun rendererPaint(renderer: TerminalRenderer?): Paint? = renderer?.let { runCatching { paintField?.get(it) as? Paint }.getOrNull() }
}
