/*
 * SPDX-License-Identifier: MPL-2.0
 */
package acr.browser.lightning.aksara

import acr.browser.lightning.AppTheme
import acr.browser.lightning.BrowserApp
import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * What the person chose in Aksara. The browser runs in a process of its own, so the host reads it again each time the
 * browser comes to the front.
 *
 * @param wallpaperKey changes when the picture does.
 * @param font Aksara's variable interface font.
 * @param loadWallpaper decodes the picture, off the main thread.
 */
class BrowserLook(
    val theme: Theme,
    val wallpaperKey: String,
    val font: Int,
    val loadWallpaper: () -> Bitmap?,
) {
    enum class Theme { GLASS, LIGHT, DARK }

    /** A private window is never light, so the two are not mistaken for each other. */
    fun appTheme(incognito: Boolean): AppTheme = when (theme) {
        Theme.GLASS -> AppTheme.DARK
        Theme.DARK -> AppTheme.BLACK
        Theme.LIGHT -> if (incognito) AppTheme.BLACK else AppTheme.LIGHT
    }
}

private val ink = Color(0xFFF4F7FB)
private val teal = Color(0xFF7CC9BB)

private fun dark(surface: Color, low: Color, container: Color, high: Color) = darkColorScheme(
    primary = teal,
    onPrimary = Color(0xFF06201D),
    primaryContainer = Color(0xFF1F5F57),
    onPrimaryContainer = ink,
    secondary = teal,
    onSecondary = Color(0xFF06201D),
    secondaryContainer = high,
    onSecondaryContainer = ink,
    tertiary = teal,
    background = surface,
    onBackground = ink,
    surface = surface,
    onSurface = ink,
    surfaceVariant = container,
    onSurfaceVariant = Color(0xFFD6DEE8),
    surfaceTint = Color.Transparent,
    inverseSurface = high,
    inverseOnSurface = ink,
    inversePrimary = teal,
    outline = Color(0xFF9AA7AC),
    outlineVariant = Color(0x33FFFFFF),
    surfaceBright = high,
    surfaceDim = surface,
    surfaceContainer = container,
    surfaceContainerHigh = container,
    surfaceContainerHighest = high,
    surfaceContainerLow = low,
    surfaceContainerLowest = surface,
)

private val glassColors = dark(Color(0xFF0D2223), Color(0xFF122B2C), Color(0xFF183434), Color(0xFF24494A))
private val darkColors = dark(Color.Black, Color(0xFF0B0B0B), Color(0xFF161616), Color(0xFF262626))
private val lightColors = lightColorScheme(
    primary = Color(0xFF155D55),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFD1C6B8),
    onPrimaryContainer = Color(0xFF211E1B),
    secondary = Color(0xFF155D55),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFD1C6B8),
    onSecondaryContainer = Color(0xFF211E1B),
    tertiary = Color(0xFF155D55),
    background = Color(0xFFF5F1EB),
    onBackground = Color(0xFF211E1B),
    surface = Color(0xFFF5F1EB),
    onSurface = Color(0xFF211E1B),
    surfaceVariant = Color(0xFFE9E2D9),
    onSurfaceVariant = Color(0xFF514A43),
    surfaceTint = Color.Transparent,
    inverseSurface = Color(0xFF211E1B),
    inverseOnSurface = Color(0xFFFFFCF8),
    inversePrimary = teal,
    outline = Color(0xFF554E47),
    outlineVariant = Color(0x24000000),
    surfaceBright = Color(0xFFFFFCF8),
    surfaceDim = Color(0xFFE9E2D9),
    surfaceContainer = Color(0xFFFFFCF8),
    surfaceContainerHigh = Color(0xFFFFFCF8),
    surfaceContainerHighest = Color(0xFFE9E2D9),
    surfaceContainerLow = Color(0xFFFFFCF8),
    surfaceContainerLowest = Color(0xFFFFFCF8),
)

fun AppTheme.aksaraColors(): ColorScheme = when (this) {
    AppTheme.LIGHT -> lightColors
    AppTheme.BLACK -> darkColors
    AppTheme.DARK, AppTheme.SYSTEM -> glassColors
}

/** Every text style in Aksara's own font. */
@OptIn(ExperimentalTextApi::class)
@Composable
fun aksaraTypography(font: Int): Typography = remember(font) {
    val family = FontFamily(
        listOf(400, 500, 600, 700).map {
            // Aksara draws its interface text one optical step heavier than the style asks for.
            Font(
                font,
                weight = FontWeight(it),
                variationSettings = FontVariation.Settings(FontVariation.weight(minOf(it + 100, 700)))
            )
        }
    )
    fun TextStyle.own() = copy(fontFamily = family, letterSpacing = 0.sp)
    Typography().run {
        Typography(
            displayLarge.own(), displayMedium.own(), displaySmall.own(),
            headlineLarge.own(), headlineMedium.own(), headlineSmall.own(),
            titleLarge.own(), titleMedium.own(), titleSmall.own(),
            bodyLarge.own(), bodyMedium.own(), bodySmall.own(),
            labelLarge.own(), labelMedium.own(), labelSmall.own(),
        )
    }
}

/** The wallpaper at two sharpnesses: as it is, and as frosted glass shows it. */
class Wallpaper(val clear: ImageBitmap, val frosted: ImageBitmap)

val LocalWallpaper = compositionLocalOf<Wallpaper?> { null }

/** Null in the themes without a wallpaper, and while the picture is being decoded. */
@Composable
fun rememberWallpaper(look: BrowserLook): Wallpaper? {
    val wallpaper by produceState<Wallpaper?>(null, look.theme, look.wallpaperKey) {
        value = if (look.theme != BrowserLook.Theme.GLASS) null else withContext(Dispatchers.IO) {
            look.loadWallpaper()?.let { Wallpaper(it.asImageBitmap(), it.frost().asImageBitmap()) }
        }
    }
    return wallpaper
}

/** Drawn at window size, 48 pixels across is a wide and even blur, for the cost of one small picture. */
private fun Bitmap.frost(): Bitmap {
    var image = this
    while (image.width > 96) {
        image = Bitmap.createScaledBitmap(image, image.width / 2, max(1, image.height / 2), true)
    }
    return Bitmap.createScaledBitmap(image, 48, max(1, 48 * image.height / image.width), true)
}

/** The part of the window's wallpaper that lies behind this element, so that every piece lines up. */
@Composable
private fun Modifier.windowPicture(picture: ImageBitmap, over: DrawScope.() -> Unit): Modifier {
    var position by remember { mutableStateOf(Offset.Zero) }
    val window = LocalWindowInfo.current.containerSize
    return onGloballyPositioned { position = it.positionInWindow() }.drawBehind {
        val scale = max(window.width / picture.width.toFloat(), window.height / picture.height.toFloat())
        val drawn = IntSize((picture.width * scale).roundToInt(), (picture.height * scale).roundToInt())
        drawImage(
            image = picture,
            dstOffset = IntOffset(
                ((window.width - drawn.width) / 2f - position.x).roundToInt(),
                ((window.height - drawn.height) / 2f - position.y).roundToInt(),
            ),
            dstSize = drawn,
        )
        over()
    }
}

/** What is behind everything: the wallpaper, slightly dimmed, or the plain colour of the theme. */
@Composable
fun Modifier.backdrop(plain: Color): Modifier {
    val wallpaper = LocalWallpaper.current ?: return background(plain)
    return clip(androidx.compose.ui.graphics.RectangleShape)
        .windowPicture(wallpaper.clear) { drawRect(Color(0x2E071416)) }
}

/** A glass surface over the wallpaper, or a plain one. */
@Composable
fun Modifier.glass(shape: Shape, plain: Color, selected: Boolean = false): Modifier {
    val wallpaper = LocalWallpaper.current ?: return clip(shape).background(plain)
    val tint = if (selected) Color(0xCC0F4A47) else Color(0x850E2C2E)
    return clip(shape).windowPicture(wallpaper.frosted) { drawRect(tint) }
}

/** Text that lies on the bare wallpaper keeps a tight edge, as in the rest of Aksara. */
@Composable
fun TextStyle.onWallpaper(): TextStyle =
    if (LocalWallpaper.current == null) this else copy(shadow = Shadow(Color(0x8F000000), Offset(0f, 1f), 5f))

/** The look the host last read. */
internal val currentLook get() = BrowserApp.current.look
