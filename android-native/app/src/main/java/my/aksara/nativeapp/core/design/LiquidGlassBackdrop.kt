package my.aksara.nativeapp.core.design

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.layout.findRootCoordinates
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.IntrinsicMeasurable
import androidx.compose.ui.layout.IntrinsicMeasureScope
import androidx.compose.ui.layout.LayoutModifier
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.layout.MeasureScope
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
@Composable
internal fun Modifier.liquidGlassBackdrop(
    source: HazeState,
    lens: LiquidGlassMaterial.Renderer,
    radiusPx: Float,
    motion: () -> LiquidGlassMaterial.Motion,
): Modifier {
    val requested = with(LocalDensity.current) { 8.dp.roundToPx() }
    val overscan = remember(requested) { BackdropOverscan(requested) }
    return onGloballyPositioned { coordinates ->
        // A capture that starts outside the root is clipped at the scene origin.
        // Keep the layer and shader in the same coordinate space, even mid-slide.
        val origin = coordinates.positionInRoot()
        val root = coordinates.findRootCoordinates().size
        val room = minOf(minOf(origin.x, origin.y),
            root.width - coordinates.size.width - origin.x,
            root.height - coordinates.size.height - origin.y)
        overscan.margin.intValue = room.toInt().coerceIn(0, requested)
    }.then(overscan).graphicsLayer {
        val pad = overscan.margin.intValue.toFloat()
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
}


/** A backdrop is decoration: it must never size its own parent, including
 * IntrinsicSize.Max/Min controls (island, composer, chat and menus).
 * Default LayoutModifier intrinsics run a synthetic unbounded measure; only
 * the final matchParentSize pass is eligible to allocate the padded layer.
 */
private class BackdropOverscan(requested: Int) : LayoutModifier {
    val margin = mutableIntStateOf(requested)
    override fun IntrinsicMeasureScope.minIntrinsicWidth(measurable: IntrinsicMeasurable, height: Int) = 0
    override fun IntrinsicMeasureScope.maxIntrinsicWidth(measurable: IntrinsicMeasurable, height: Int) = 0
    override fun IntrinsicMeasureScope.minIntrinsicHeight(measurable: IntrinsicMeasurable, width: Int) = 0
    override fun IntrinsicMeasureScope.maxIntrinsicHeight(measurable: IntrinsicMeasurable, width: Int) = 0

    override fun MeasureScope.measure(measurable: Measurable, constraints: Constraints): MeasureResult {
        // matchParentSize supplies the actual finite content dimensions. A
        // transient loose/unbounded measurement must never allocate at infinity.
        val w = constraints.minWidth
        val h = constraints.minHeight
        if (w == 0 || h == 0) {
            val child = measurable.measure(Constraints.fixed(w,h))
            return layout(w,h) { child.place(0,0) }
        }
        val pad = margin.intValue
        val child = measurable.measure(Constraints.fixed(w + 2 * pad,h + 2 * pad))
        return layout(w,h) { child.place(-pad, -pad) }
    }
}
