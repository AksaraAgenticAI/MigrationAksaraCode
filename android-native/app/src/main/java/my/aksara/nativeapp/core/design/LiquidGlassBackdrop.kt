package my.aksara.nativeapp.core.design

import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import my.aksara.look.LiquidGlassMaterial
import kotlin.math.round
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

/** One rectangular source layer, enlarged around the actual surface while the
 * parent keeps its original geometry and clips the foreground and material once.
 * Placement, rather than a scaled texture, gives Haze the actual scene origin.
 */
internal fun Modifier.liquidGlassBackdrop(
    source: HazeState,
    lens: LiquidGlassMaterial.Renderer,
    radiusPx: Float,
    motion: () -> LiquidGlassMaterial.Motion,
): Modifier = layout { measurable, constraints ->
    check(constraints.hasBoundedWidth && constraints.hasBoundedHeight)
    val w = constraints.maxWidth
    val h = constraints.maxHeight
    val pad = 8.dp.roundToPx()
    val child = measurable.measure(Constraints.fixed(w + 2 * pad, h + 2 * pad))
    layout(w, h) { child.place(-pad, -pad) }
}.graphicsLayer {
    val pad = 8.dp.roundToPx().toFloat()
    val w = size.width - 2 * pad
    val h = size.height - 2 * pad
    // Preserve the previous Fluidity quantization; stable gestures and tilt
    // reuse the cached RenderEffect. No input is read during composition.
    val input = motion()
    fun q(value: Float, step: Float) = round(value / step) * step
    val press = q(input.press, .01f)
    val stable = input.copy(lightX = q(input.lightX, .02f), lightY = q(input.lightY, .02f),
        press = press, touchX = if (press > 0f) q(input.touchX, 1f) else 0f,
        touchY = if (press > 0f) q(input.touchY, 1f) else 0f)
    renderEffect = lens.effect(LiquidGlassMaterial.Geometry(w,h,radiusPx,density,
        size.width,size.height,pad,pad),stable)?.asComposeRenderEffect()
}.liquidGlassSource(source)
