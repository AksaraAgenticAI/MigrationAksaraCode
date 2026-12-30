/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.newpipe.app.aksara

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import my.aksara.look.AksaraLook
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
actual fun Modifier.aksaraGlass(radius: Dp): Modifier =
    glass(radius, MaterialTheme.colorScheme.surfaceContainerHigh)

@Composable
actual fun Modifier.aksaraWallpaper(): Modifier =
    wallpaper(Color.Transparent)
