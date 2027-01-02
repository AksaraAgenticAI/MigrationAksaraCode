/*
 * SPDX-License-Identifier: MPL-2.0
 */
package acr.browser.lightning.aksara

import acr.browser.lightning.AppTheme
import acr.browser.lightning.BrowserApp
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color
import my.aksara.look.AksaraLook

/** A private window is never light, so the two are not mistaken for each other. */
fun AksaraLook.appTheme(incognito: Boolean): AppTheme = when (theme) {
    AksaraLook.Theme.GLASS -> if (incognito) AppTheme.BLACK else AppTheme.DARK
    AksaraLook.Theme.DARK -> AppTheme.BLACK
    AksaraLook.Theme.LIGHT -> if (incognito) AppTheme.BLACK else AppTheme.LIGHT
}

private val ink = Color(0xFFF4F7FB)

private fun dark(surface: Color, low: Color, container: Color, high: Color) = darkColorScheme(
    primary = ink,
    onPrimary = Color(0xFF17191C),
    primaryContainer = high,
    onPrimaryContainer = ink,
    secondary = ink,
    onSecondary = Color(0xFF17191C),
    secondaryContainer = high,
    onSecondaryContainer = ink,
    tertiary = ink,
    background = surface,
    onBackground = ink,
    surface = surface,
    onSurface = ink,
    surfaceVariant = container,
    onSurfaceVariant = Color(0xFFD6DEE8),
    surfaceTint = Color.Transparent,
    inverseSurface = high,
    inverseOnSurface = ink,
    inversePrimary = ink,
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

private val glassColors = dark(Color(0xFF141416), Color(0xFF1C1C1F), Color(0xFF232326), Color(0xFF2E2E33)).copy(
    // On the glass every ordinary text and icon is white.
    onBackground = Color.White,
    onSurface = Color.White,
    onSurfaceVariant = Color.White,
)
private val darkColors = dark(Color.Black, Color(0xFF0B0B0B), Color(0xFF161616), Color(0xFF262626))
// Words, icons and cursors take the primary colour too, so it is the dark ink. What is filled or on is the cream.
private val lightColors = lightColorScheme(
    primary = Color(0xFF211E1B),
    onPrimary = Color(0xFFFFFCF8),
    primaryContainer = Color(0xFFD1C6B8),
    onPrimaryContainer = Color(0xFF211E1B),
    secondary = Color(0xFF211E1B),
    onSecondary = Color(0xFFFFFCF8),
    secondaryContainer = Color(0xFFD1C6B8),
    onSecondaryContainer = Color(0xFF211E1B),
    tertiary = Color(0xFF211E1B),
    background = Color(0xFFF5F1EB),
    onBackground = Color(0xFF211E1B),
    surface = Color(0xFFF5F1EB),
    onSurface = Color(0xFF211E1B),
    surfaceVariant = Color(0xFFE9E2D9),
    onSurfaceVariant = Color(0xFF514A43),
    surfaceTint = Color.Transparent,
    inverseSurface = Color(0xFF211E1B),
    inverseOnSurface = Color(0xFFFFFCF8),
    inversePrimary = Color(0xFFD1C6B8),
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

private fun AppTheme.baseColors(): ColorScheme = when (this) {
    AppTheme.LIGHT -> lightColors
    AppTheme.BLACK -> darkColors
    AppTheme.DARK, AppTheme.SYSTEM -> if(AksaraLook.usesDarkGlassInk) lightColors.copy(primary=Color.Black,secondary=Color.Black,tertiary=Color.Black,onBackground=Color.Black,onSurface=Color.Black,onSurfaceVariant=Color.Black) else glassColors
}

/** Text and icons are independent owner preferences. Keep control fills and on-fill inks contextual. */
fun AppTheme.ordinaryTextInk(): Color = if (this == AppTheme.DARK && AksaraLook.isGlass)
    AksaraLook.textInk else AksaraLook.textInkFor(baseColors().surface)

fun AppTheme.ordinaryIconInk(): Color = if (this == AppTheme.DARK && AksaraLook.isGlass)
    AksaraLook.iconInk else AksaraLook.iconInkFor(baseColors().surface)

fun AppTheme.aksaraColors(): ColorScheme {
    val base = baseColors()
    val text = ordinaryTextInk()
    return base.copy(onBackground = text, onSurface = text, onSurfaceVariant = text)
}

/** The look the host last read. */
internal val currentLook get() = BrowserApp.current.look
