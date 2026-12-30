/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package my.aksara.look

import androidx.compose.foundation.background
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Typography
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt

/** Ordinary UI shares the host Inter family, optical size and weight policy. */
@Composable
fun aksaraFont(): FontFamily {
    val font=AksaraLook.current.font
    val glass=AksaraLook.current.theme==AksaraLook.Theme.GLASS
    return remember(font,glass) { aksaraFont(font,glass) }
}
@Composable
fun aksaraHeadingFont():FontFamily {
    val font=AksaraLook.current.headingFont
    val glass=AksaraLook.current.theme==AksaraLook.Theme.GLASS
    return remember(font,glass) { aksaraFont(font,glass) }
}

/** The same optical weight mapping as the host; protected media/mono faces are not remapped. */
@OptIn(ExperimentalTextApi::class)
fun aksaraFont(font:Int,glass:Boolean=AksaraLook.current.theme==AksaraLook.Theme.GLASS):FontFamily {
    if(font==0)return FontFamily.Default
    return FontFamily(listOf(400,450,500,550,600,650,700).map { weight ->
        val drawn=aksaraDrawnWeight(weight,glass)
        Font(font,FontWeight(weight),variationSettings=FontVariation.Settings(FontVariation.weight(drawn),FontVariation.opticalSizing(14.sp)))
    })
}

/** White on clear glass is held by a shadow of the letters, never by a tint. */
val aksaraShadow: Shadow? get() = if (AksaraLook.isGlass && !AksaraLook.usesDarkGlassInk) Shadow(Color(0x8F000000), Offset(0f, 2f), 6f) else null

/** [base] in Aksara's font, with the letter shadow over glass. */
@Composable
fun aksaraTypography(base: Typography): Typography {
    val font = aksaraFont()
    val shadow = aksaraShadow
    return remember(base, font, shadow) { base.each { copy(fontFamily = font, shadow = shadow, letterSpacing = 0.sp) } }
}

/** Every style of this typography, changed by [change]. */
fun Typography.each(change: TextStyle.() -> TextStyle) = Typography(
    displayLarge.change(), displayMedium.change(), displaySmall.change(),
    headlineLarge.change(), headlineMedium.change(), headlineSmall.change(),
    titleLarge.change(), titleMedium.change(), titleSmall.change(),
    bodyLarge.change(), bodyMedium.change(), bodySmall.change(),
    labelLarge.change(), labelMedium.change(), labelSmall.change(),
)

/**
 * Aksara's glass behind a composable, or [flat] in Light and Dark. A [sheet] stands on the bottom edge: only its upper
 * corners are round.
 */
@Composable
fun Modifier.aksaraGlass(radius: Dp, flat: Color, selected: Boolean = false, sheet: Boolean = false): Modifier {
    val density = LocalDensity.current
    val color = flat.toArgb()
    val surface = remember(radius, density, color) {
        GlassSurface(with(density) { radius.toPx() }, color, density.density)
    }
    // The lower corners are drawn below the sheet, where the shape cuts them off.
    val below = if (sheet) with(density) { radius.toPx() * 2 } else 0f
    val shape = if (sheet) RoundedCornerShape(topStart = radius, topEnd = radius) else RoundedCornerShape(radius)
    return clip(shape).picture(surface, below, selected)
}

/** One row of a group of rows: calm glass without a rim, in the [shape] the row has in its group. */
@Composable
fun Modifier.aksaraPane(shape: Shape, flat: Color, selected: Boolean = false): Modifier {
    val density = LocalDensity.current.density
    val color = flat.toArgb()
    val surface = remember(density, color) { GlassSurface(0f, color, density, rim = false) }
    return clip(shape).picture(surface, 0f, selected)
}

/** Aksara's wallpaper behind a whole screen, or [plain] in Light and Dark. */
@Composable
fun Modifier.aksaraWallpaper(plain: Color): Modifier =
    if (AksaraLook.isGlass) picture(remember { WallpaperPicture() }, 0f, false) else background(plain)

/** The wallpaper again in front of what scrolls, as strong as [strength] is opaque: what is behind it fades away. */
@Composable
fun Modifier.aksaraWallpaperFade(strength: Brush): Modifier =
    graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
        .drawWithContent {
            drawContent()
            drawRect(strength, blendMode = BlendMode.DstIn)
        }
        .aksaraWallpaper(Color.Transparent)

private val SELECTED = intArrayOf(android.R.attr.state_selected)
private val UNSELECTED = intArrayOf()

@Composable
private fun Modifier.picture(picture: WindowPicture, below: Float, selected: Boolean): Modifier {
    picture.callback = LocalView.current
    var place by remember { mutableStateOf(Offset.Zero) }
    return onGloballyPositioned { place = it.positionInRoot() }.drawBehind {
        picture.state = if (selected) SELECTED else UNSELECTED
        show(picture, place, below)
    }
}

private fun DrawScope.show(picture: WindowPicture, place: Offset, below: Float) {
    val left = place.x.roundToInt()
    val top = place.y.roundToInt()
    picture.setBounds(left, top, left + size.width.roundToInt(), top + (size.height + below).roundToInt())
    drawIntoCanvas {
        it.save()
        it.translate(-left.toFloat(), -top.toFloat())
        picture.draw(it.nativeCanvas)
        it.restore()
    }
}
