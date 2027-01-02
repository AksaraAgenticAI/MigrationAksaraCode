/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.newpipe.app.aksara

import androidx.compose.foundation.Indication
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** Aksara's glass behind a composable. Light and Dark have the flat surface of their theme. */
@Composable
expect fun Modifier.aksaraGlass(radius: Dp): Modifier

/** Aksara's wallpaper behind a whole screen. Only Liquid Glass has one. */
@Composable
expect fun Modifier.aksaraWallpaper(): Modifier

/** Whether the screens are Liquid Glass over the wallpaper. */
@Composable
expect fun isAksaraGlass(): Boolean

/** The theme that is chosen in Aksara: true for its Light. */
@Composable
expect fun isAksaraLight(): Boolean
expect fun isAksaraGlassDarkInk(): Boolean

/** Aksara's font at Aksara's weights. */
@Composable
expect fun aksaraFont(): FontFamily

/** Android's single canonical type and foreground source. */
@Composable
expect fun aksaraTypography(): Typography

@Composable
expect fun aksaraTextInk(surface: Color): Color

@Composable
expect fun aksaraIconInk(surface: Color): Color

/** Touch feedback with soft corners. */
@Composable
expect fun aksaraTouch(): Indication

/** One entry of a list, on glass of its own. */
@Composable
fun Modifier.aksaraCard(): Modifier = fillMaxWidth()
    .padding(horizontal = 12.dp, vertical = 4.dp)
    .aksaraGlass(22.dp)
    .clip(RoundedCornerShape(22.dp))

// Platform bridge: canonical ordinary surfaces/ink, not Stream-specific media roles.
internal expect object HostPalette {
    val lightBackground: Color
    val lightSurface: Color
    val lightSecondarySurface: Color
    val lightSelectedSurface: Color
    val lightPrimary: Color
    val lightSecondary: Color
    val lightMuted: Color
    val darkBackground: Color
    val darkSecondarySurface: Color
    val darkSelectedSurface: Color
}

private val ink = Color(0xFFF4F7FB)

private fun dark(secondary: Color, background: Color, surface: Color, raised: Color) = darkColorScheme(
    primary = ink,
    onPrimary = Color(0xFF17191C),
    primaryContainer = surface,
    onPrimaryContainer = ink,
    secondary = ink,
    onSecondary = Color(0xFF17191C),
    secondaryContainer = raised,
    onSecondaryContainer = ink,
    tertiary = ink,
    onTertiary = Color(0xFF17191C),
    tertiaryContainer = raised,
    onTertiaryContainer = ink,
    background = background,
    onBackground = ink,
    surface = surface,
    onSurface = ink,
    onSurfaceVariant = secondary,
    surfaceVariant = raised,
    outline = secondary,
    outlineVariant = Color(0x33FFFFFF),
    surfaceTint = Color.Transparent,
    inverseSurface = ink,
    inverseOnSurface = Color(0xFF17191C),
    surfaceContainerLowest = surface,
    surfaceContainerLow = surface,
    surfaceContainer = surface,
    surfaceContainerHigh = raised,
    surfaceContainerHighest = raised
)

internal val aksaraGlassScheme get() =
    if (isAksaraGlassDarkInk()) aksaraLightScheme.copy(primary=Color.Black,secondary=Color.Black,tertiary=Color.Black,onBackground=Color.Black,onSurface=Color.Black,onSurfaceVariant=Color.Black,background=Color.Transparent,surface=Color.Transparent,surfaceContainerLowest=Color.Transparent,surfaceContainerLow=Color.Transparent,surfaceContainer=Color.Transparent)
    else dark(ink, Color.Transparent, Color.Transparent, Color(0xFF1C1C1F)).copy(primary = ink, onPrimary = Color(0xFF1C1C1F), secondary = ink)
internal val aksaraDarkScheme = dark(Color(0xFFB9C2C8), HostPalette.darkBackground, HostPalette.darkBackground, HostPalette.darkSecondarySurface).copy(surfaceVariant = HostPalette.darkSelectedSurface, surfaceContainerHighest = HostPalette.darkSelectedSurface)
// Same distinct OLED cards as the legacy BlackTheme resources.
internal val aksaraBlackScheme = aksaraDarkScheme.copy(
    surfaceVariant = Color(0xFF202020),
    surfaceContainerLowest = Color(0xFF0B0B0B),
    surfaceContainerLow = Color(0xFF0B0B0B),
    surfaceContainer = Color(0xFF0B0B0B),
    surfaceContainerHigh = Color(0xFF0B0B0B),
    surfaceContainerHighest = Color(0xFF202020),
)
internal val aksaraLightScheme: ColorScheme = lightColorScheme(
    primary = HostPalette.lightPrimary,
    onPrimary = HostPalette.lightSurface,
    primaryContainer = HostPalette.lightBackground,
    onPrimaryContainer = HostPalette.lightPrimary,
    secondary = HostPalette.lightPrimary,
    onSecondary = HostPalette.lightSurface,
    secondaryContainer = HostPalette.lightSelectedSurface,
    onSecondaryContainer = HostPalette.lightPrimary,
    tertiary = HostPalette.lightPrimary,
    onTertiary = HostPalette.lightSurface,
    tertiaryContainer = HostPalette.lightSelectedSurface,
    onTertiaryContainer = HostPalette.lightPrimary,
    background = HostPalette.lightBackground,
    onBackground = HostPalette.lightPrimary,
    surface = HostPalette.lightBackground,
    onSurface = HostPalette.lightPrimary,
    onSurfaceVariant = HostPalette.lightSecondary,
    surfaceVariant = HostPalette.lightSecondarySurface,
    outline = HostPalette.lightMuted,
    outlineVariant = Color(0x24000000),
    surfaceTint = Color.Transparent,
    inverseSurface = HostPalette.lightPrimary,
    inverseOnSurface = HostPalette.lightSurface,
    surfaceContainerLowest = HostPalette.lightSurface,
    surfaceContainerLow = HostPalette.lightSurface,
    surfaceContainer = HostPalette.lightSurface,
    surfaceContainerHigh = HostPalette.lightSurface,
    surfaceContainerHighest = HostPalette.lightSecondarySurface
)
