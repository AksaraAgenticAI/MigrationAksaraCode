/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.newpipe.app.aksara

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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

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

/** The text of the shared screens. White on clear glass is held by a shadow of the letters, never by tint. */
@Composable
fun aksaraTypography(): Typography {
    val font = aksaraFont()
    val shadow = if (isAksaraGlass() && !isAksaraGlassDarkInk()) Shadow(Color(0x8F000000), Offset(0f, 2f), 6f) else null
    fun TextStyle.own() = copy(fontFamily = font, shadow = shadow, letterSpacing = 0.sp)
    return with(MaterialTheme.typography) {
        copy(
            headlineSmall = headlineSmall.own(),
            titleLarge = titleLarge.own().copy(fontWeight = FontWeight.Bold, fontSize = 20.sp),
            titleMedium = titleMedium.own().copy(fontWeight = FontWeight.SemiBold),
            titleSmall = titleSmall.own(),
            bodyLarge = bodyLarge.own(),
            bodyMedium = bodyMedium.own(),
            bodySmall = bodySmall.own(),
            labelLarge = labelLarge.own().copy(fontWeight = FontWeight.SemiBold),
            labelMedium = labelMedium.own(),
            labelSmall = labelSmall.own()
        )
    }
}

/** One entry of a list, on glass of its own. */
@Composable
fun Modifier.aksaraCard(): Modifier = fillMaxWidth()
    .padding(horizontal = 12.dp, vertical = 4.dp)
    .aksaraGlass(22.dp)
    .clip(RoundedCornerShape(22.dp))

private val ink = Color(0xFFF4F7FB)

private fun dark(secondary: Color, background: Color, surface: Color, raised: Color) = darkColorScheme(
    primary = ink,
    onPrimary = Color(0xFF17191C),
    primaryContainer = surface,
    onPrimaryContainer = ink,
    secondary = ink,
    background = background,
    onBackground = ink,
    surface = surface,
    onSurface = ink,
    onSurfaceVariant = secondary,
    surfaceContainerLowest = surface,
    surfaceContainerLow = surface,
    surfaceContainer = surface,
    surfaceContainerHigh = raised,
    surfaceContainerHighest = raised
)

internal val aksaraGlassScheme get() =
    if (isAksaraGlassDarkInk()) aksaraLightScheme.copy(primary=Color.Black,secondary=Color.Black,onBackground=Color.Black,onSurface=Color.Black,onSurfaceVariant=Color.Black,background=Color.Transparent,surface=Color.Transparent,surfaceContainerLowest=Color.Transparent,surfaceContainerLow=Color.Transparent,surfaceContainer=Color.Transparent)
    else dark(ink, Color.Transparent, Color.Transparent, Color(0xFF1C1C1F)).copy(primary = ink, onPrimary = Color(0xFF1C1C1F), secondary = ink)
internal val aksaraDarkScheme = dark(Color(0xFFB9C2C8), Color.Black, Color.Black, Color(0xFF161616))
internal val aksaraLightScheme: ColorScheme = lightColorScheme(
    primary = Color(0xFF155D55),
    onPrimary = Color(0xFFFFFCF8),
    primaryContainer = Color(0xFFF5F1EB),
    onPrimaryContainer = Color(0xFF211E1B),
    secondary = Color(0xFF155D55),
    background = Color(0xFFF5F1EB),
    onBackground = Color(0xFF211E1B),
    surface = Color(0xFFF5F1EB),
    onSurface = Color(0xFF211E1B),
    onSurfaceVariant = Color(0xFF514A43),
    surfaceContainerLowest = Color(0xFFFFFCF8),
    surfaceContainerLow = Color(0xFFFFFCF8),
    surfaceContainer = Color(0xFFFFFCF8),
    surfaceContainerHigh = Color(0xFFFFFCF8),
    surfaceContainerHighest = Color(0xFFE9E2D9)
)
