/* SPDX-License-Identifier: GPL-3.0-or-later */
package net.newpipe.app.aksara

import androidx.compose.material3.Icon as MaterialIcon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.vector.ImageVector

@Composable
private fun tintFor(tint: Color): Color {
    val c = MaterialTheme.colorScheme
    return if (tint in listOf(c.onSurface, c.onSurfaceVariant, c.onBackground))
        aksaraIconInk(c.surface).copy(alpha = tint.alpha) else tint
}

@Composable
fun Icon(painter: Painter, contentDescription: String?, modifier: Modifier = Modifier,
         tint: Color = LocalContentColor.current) = MaterialIcon(painter, contentDescription, modifier, tintFor(tint))

@Composable
fun Icon(imageVector: ImageVector, contentDescription: String?, modifier: Modifier = Modifier,
         tint: Color = LocalContentColor.current) = MaterialIcon(imageVector, contentDescription, modifier, tintFor(tint))
