/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.newpipe.app.aksara

import androidx.compose.foundation.Indication
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import my.aksara.look.AksaraLook
import my.aksara.look.AksaraPalette
import my.aksara.look.aksaraGlass as glass
import my.aksara.look.aksaraWallpaper as wallpaper

@Composable
actual fun isAksaraGlass() = AksaraLook.isGlass
actual fun isAksaraGlassDarkInk() = AksaraLook.usesDarkGlassInk

@Composable
actual fun isAksaraLight() = AksaraLook.current.theme == AksaraLook.Theme.LIGHT

@Composable
actual fun aksaraFont() = my.aksara.look.aksaraFont()

@Composable
actual fun aksaraTypography() = my.aksara.look.aksaraTypography(Typography())

@Composable
actual fun aksaraTextInk(surface: Color) = if (AksaraLook.isGlass && surface == Color.Transparent)
    AksaraLook.textInk else AksaraLook.textInkFor(surface)

@Composable
actual fun aksaraIconInk(surface: Color) = if (AksaraLook.isGlass && surface == Color.Transparent)
    AksaraLook.iconInk else AksaraLook.iconInkFor(surface)

@Composable
actual fun aksaraTouch(): Indication = my.aksara.look.aksaraTouch()

@Composable
actual fun Modifier.aksaraGlass(radius: Dp): Modifier =
    glass(radius, MaterialTheme.colorScheme.surfaceContainerHigh)

@Composable
actual fun Modifier.aksaraWallpaper(): Modifier =
    wallpaper(MaterialTheme.colorScheme.background)

internal actual object HostPalette {
    actual val lightBackground: Color get() = AksaraPalette.lightBackground
    actual val lightSurface: Color get() = AksaraPalette.lightSurface
    actual val lightSecondarySurface: Color get() = AksaraPalette.lightSecondarySurface
    actual val lightSelectedSurface: Color get() = AksaraPalette.lightSelectedSurface
    actual val lightPrimary: Color get() = AksaraPalette.lightPrimary
    actual val lightSecondary: Color get() = AksaraPalette.lightSecondary
    actual val lightMuted: Color get() = AksaraPalette.lightMuted
    actual val darkBackground: Color get() = AksaraPalette.darkBackground
    actual val darkSecondarySurface: Color get() = AksaraPalette.darkSecondarySurface
    actual val darkSelectedSurface: Color get() = AksaraPalette.darkSelectedSurface
}
