/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package my.aksara.look

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.IndicationNodeFactory
import androidx.compose.foundation.interaction.FocusInteraction
import androidx.compose.foundation.interaction.HoverInteraction
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.node.DelegatableNode
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

/** The corner of a touched area without a shape of its own: that of a glass card, and round when it is lower than one. */
fun touchRadius(size: Size, density: Density): Float = with(density) { minOf(22.dp.toPx(), size.minDimension / 2f) }

/**
 * Touch feedback for every integrated app. A tap area that was never clipped used to light up as a sharp rectangle;
 * this one has soft corners of its own and still follows the shape of an area that is clipped.
 */
@Composable
fun aksaraTouch(): IndicationNodeFactory = AksaraTouch(AksaraLook.iconInk)

data class AksaraTouch(private val ink: Color) : IndicationNodeFactory {
    override fun create(interactionSource: InteractionSource): DelegatableNode = Node(interactionSource, ink)

    private class Node(private val source: InteractionSource, private val ink: Color) : Modifier.Node(), DrawModifierNode {
        private val strength = Animatable(0f)

        override fun onAttach() {
            coroutineScope.launch {
                val presses = mutableSetOf<PressInteraction.Press>()
                var focused = false
                var hovered = false
                source.interactions.collect {
                    when (it) {
                        is PressInteraction.Press -> presses += it
                        is PressInteraction.Release -> presses -= it.press
                        is PressInteraction.Cancel -> presses -= it.press
                        is FocusInteraction.Focus -> focused = true
                        is FocusInteraction.Unfocus -> focused = false
                        is HoverInteraction.Enter -> hovered = true
                        is HoverInteraction.Exit -> hovered = false
                        else -> return@collect
                    }
                    val held = presses.isNotEmpty()
                    val rest = if (focused) .8f else if (hovered) .5f else 0f
                    launch {
                        if (held) strength.animateTo(1f, tween(90)) else {
                            // A quick tap lets go before anything was seen.
                            if (it is PressInteraction.Release && strength.value < 1f) strength.animateTo(1f, tween(70))
                            strength.animateTo(rest, tween(260))
                        }
                    }
                }
            }
        }

        override fun ContentDrawScope.draw() {
            drawContent()
            val seen = strength.value
            if (seen > 0f) drawRoundRect(ink.copy(alpha = ink.alpha * .12f * seen), cornerRadius = CornerRadius(touchRadius(size, this)))
        }
    }
}
