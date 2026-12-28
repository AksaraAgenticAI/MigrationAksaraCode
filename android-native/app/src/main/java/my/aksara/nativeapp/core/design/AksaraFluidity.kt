package my.aksara.nativeapp.core.design

import androidx.compose.runtime.*
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.font.*
import androidx.compose.ui.unit.sp
import my.aksara.nativeapp.R

// Explicitly scoped. Literary routes retain the original typography and glass.
internal val LocalFluidityEnabled = staticCompositionLocalOf { false }
// IME changes frequently. Track readers, rather than invalidating the entire provider subtree.
internal val LocalFluidityIme = compositionLocalOf { false }

/**
 * Every typeface the app has used, for as long as it runs. Android gives a typeface with chosen axes only a bare pointer
 * to the font it was cut from. When a cache dropped that font, its memory was reused while text was still measured with
 * it, and the app closed without an exception. The set is small: a few files, each in the weights that are on screen.
 */
internal object KeptTypefaces {
    private val kept = java.util.concurrent.ConcurrentHashMap<String, android.graphics.Typeface>()

    fun file(context: android.content.Context, id: Int): android.graphics.Typeface =
        kept.computeIfAbsent("$id") { context.applicationContext.resources.getFont(id) }

    /** [axes] in the form of CSS font-variation-settings; empty for the file as it is. */
    fun cut(context: android.content.Context, id: Int, axes: String): android.graphics.Typeface {
        val file = file(context, id)
        if (axes.isEmpty()) return file
        return kept.computeIfAbsent("$id $axes") {
            android.graphics.Paint().apply { typeface = file; fontVariationSettings = axes }.typeface
        }
    }
}

/** A font of the app for Compose, which would otherwise create and drop typefaces through a cache of sixteen. */
@OptIn(ExperimentalTextApi::class)
internal data class KeptFont(val id: Int, override val weight: FontWeight = FontWeight.Normal,
    private val axes: FontVariation.Settings = FontVariation.Settings()) : AndroidFont(FontLoadingStrategy.Blocking, Loader, axes) {
    override val style: FontStyle get() = FontStyle.Normal

    private object Loader : TypefaceLoader {
        override fun loadBlocking(context: android.content.Context, font: AndroidFont): android.graphics.Typeface {
            font as KeptFont
            val density = androidx.compose.ui.unit.Density(context)
            return KeptTypefaces.cut(context, font.id, font.axes.settings.joinToString { "'${it.axisName}' ${it.toVariationValue(density)}" })
        }
        override suspend fun awaitLoad(context: android.content.Context, font: AndroidFont) = loadBlocking(context, font)
    }
}

@OptIn(ExperimentalTextApi::class)
internal object FluidityTypography {
    private fun family(optical: Int) = FontFamily(listOf(400,450,500,550,600,650,700).map {
        KeptFont(R.font.inter_variable, FontWeight(it),
            FontVariation.Settings(FontVariation.weight(it),FontVariation.opticalSizing(optical.sp)))
    })
    val body by lazy { family(14) }
    // V40: UI titles use the very same Inter family and optical settings as body copy.
    val heading get() = body
    val dialog get() = body
    // Retain the former title families for explicitly protected literary surfaces.
    val literaryHeading by lazy { family(24) }
    val literaryDialog by lazy { FontFamily(KeptFont(R.font.manrope_variable,FontWeight.SemiBold,
        FontVariation.Settings(FontVariation.weight(600)))) }
    val mono by lazy { FontFamily(KeptFont(R.font.jetbrains_mono_regular)) }
    /**
     * Creates the four typefaces of the first chat screen: the composer, the header and the composer's placeholder in this
     * family, and the sentence above the chat in the general one. Compose shares one typeface cache in a process and
     * otherwise creates them one by one while it measures the first frame. Safe on any thread: a text that comes first
     * creates its typeface itself, as before.
     */
    fun warm(context: android.content.Context) {
        val resolver = androidx.compose.ui.text.font.createFontFamilyResolver(context.applicationContext)
        for (weight in intArrayOf(550, 700, 500)) resolver.resolve(body, FontWeight(weight))
        resolver.resolve(AksaraTypography.body, FontWeight(700))
    }
}
