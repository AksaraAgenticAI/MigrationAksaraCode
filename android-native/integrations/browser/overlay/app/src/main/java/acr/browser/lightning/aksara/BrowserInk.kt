/* SPDX-License-Identifier: MPL-2.0 */
package acr.browser.lightning.aksara

import androidx.compose.material3.Icon as MaterialIcon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.vector.ImageVector
import my.aksara.look.AksaraLook

internal val LocalBrowserIconInk = staticCompositionLocalOf { Color.Unspecified }

@Composable
internal fun browserIconInk(): Color = LocalBrowserIconInk.current.takeIf { it != Color.Unspecified } ?: AksaraLook.iconInk

@Composable
private fun resolvedIconTint(tint: Color): Color {
    val palette = MaterialTheme.colorScheme
    // Unspecified preserves the real favicon / SSL artwork. Semantic and on-fill ink remains local.
    return if (tint == palette.onSurface || tint == palette.onBackground || tint == palette.onSurfaceVariant ||
        tint == palette.primary || tint == palette.secondary) browserIconInk().copy(alpha = tint.alpha) else tint
}

@Composable
internal fun Icon(imageVector: ImageVector, contentDescription: String?, modifier: Modifier = Modifier,
                  tint: Color = LocalContentColor.current) =
    MaterialIcon(imageVector, contentDescription, modifier, resolvedIconTint(tint))

@Composable
internal fun Icon(painter: Painter, contentDescription: String?, modifier: Modifier = Modifier,
                  tint: Color = LocalContentColor.current) =
    MaterialIcon(painter, contentDescription, modifier, resolvedIconTint(tint))

@Composable
internal fun Icon(bitmap: ImageBitmap, contentDescription: String?, modifier: Modifier = Modifier,
                  tint: Color = LocalContentColor.current) =
    MaterialIcon(bitmap, contentDescription, modifier, resolvedIconTint(tint))
