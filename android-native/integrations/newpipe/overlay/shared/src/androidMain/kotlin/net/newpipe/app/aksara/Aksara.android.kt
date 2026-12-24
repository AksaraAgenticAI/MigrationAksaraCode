/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.newpipe.app.aksara

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import kotlin.math.roundToInt

@Composable
actual fun isAksaraGlass() = StreamLook.isGlass

@Composable
actual fun isAksaraLight() = StreamLook.current.theme == StreamLook.Theme.LIGHT

@OptIn(ExperimentalTextApi::class)
@Composable
actual fun aksaraFont(): FontFamily {
    val font = StreamLook.current.font
    return remember(font) {
        if (font == 0) return@remember FontFamily.Default
        // Each weight is drawn one step heavier, like the rest of Aksara.
        FontFamily(
            listOf(400 to 500, 500 to 600, 600 to 650, 700 to 700).map { (weight, drawn) ->
                Font(font, FontWeight(weight), variationSettings = FontVariation.Settings(FontVariation.weight(drawn)))
            }
        )
    }
}

@Composable
actual fun Modifier.aksaraGlass(radius: Dp): Modifier {
    val density = LocalDensity.current
    val flat = MaterialTheme.colorScheme.surfaceContainerHigh.toArgb()
    return picture(remember(radius, density, flat) {
        GlassSurface(with(density) { radius.toPx() }, flat, density.density)
    })
}

@Composable
actual fun Modifier.aksaraWallpaper(): Modifier =
    if (StreamLook.isGlass) picture(remember { WallpaperPicture() }) else this

@Composable
private fun Modifier.picture(picture: WindowPicture): Modifier {
    picture.callback = LocalView.current
    var place by remember { mutableStateOf(Offset.Zero) }
    return onGloballyPositioned { place = it.positionInRoot() }.drawBehind { show(picture, place) }
}

private fun DrawScope.show(picture: WindowPicture, place: Offset) {
    val left = place.x.roundToInt()
    val top = place.y.roundToInt()
    picture.setBounds(left, top, left + size.width.roundToInt(), top + size.height.roundToInt())
    drawIntoCanvas {
        it.save()
        it.translate(-left.toFloat(), -top.toFloat())
        picture.draw(it.nativeCanvas)
        it.restore()
    }
}
