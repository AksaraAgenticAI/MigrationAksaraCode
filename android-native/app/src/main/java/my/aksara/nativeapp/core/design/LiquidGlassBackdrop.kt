package my.aksara.nativeapp.core.design

import androidx.compose.ui.Modifier
import dev.chrisbanes.haze.HazeEffectDrawScope
import dev.chrisbanes.haze.HazeEffectFactory
import dev.chrisbanes.haze.HazeEffectRenderer
import dev.chrisbanes.haze.HazeInput
import dev.chrisbanes.haze.HazeSampling
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.hazeEffect

/**
 * Source-only adapter, not an alternative blur engine. The caller places the
 * shared optical RenderEffect on a backdrop-only graphics layer, never on foreground.
 * Haze aligns the selected wallpaper layers. Allocate overscan in the caller's
 * sampling layer, so expanded pixels are available to the shader's sourceExtent.
 */
internal fun Modifier.liquidGlassSource(source: HazeState): Modifier =
    hazeEffect(
        factory = LiquidGlassSourceEffect,
        input = HazeInput.Sources(source),
        style = Unit,
        sampling = HazeSampling.FullResolution,
        expandLayerBounds = false,
    )

private object LiquidGlassSourceEffect : HazeEffectFactory<Unit> {
    override fun createRenderer(): HazeEffectRenderer<Unit> = object : HazeEffectRenderer<Unit> {
        override fun HazeEffectDrawScope.draw(style: Unit) = drawInput()
    }
}
