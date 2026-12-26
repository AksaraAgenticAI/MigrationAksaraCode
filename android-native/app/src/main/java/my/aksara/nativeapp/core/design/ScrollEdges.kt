package my.aksara.nativeapp.core.design

import android.graphics.RenderEffect
import android.graphics.RuntimeShader
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex

/**
 * Content that scrolls has no hard edge: it passes behind what lies above and below its place, up to the edge of the
 * screen, and blurs and dissolves on the way. Nothing is darkened. One effect for the chat, both Dashboards and the pages.
 */
internal data class ScrollEdge(
    /** How far the content continues above and below its place. */
    val top: Dp = 0.dp, val bottom: Dp = 0.dp,
    /** The effect starts this far inside the place, once there is that much to scroll to. */
    val topSoft: Dp = 10.dp, val bottomSoft: Dp = 26.dp,
    /** Dissolved within this distance; without it, at the edge of the screen. Short where bare text lies over the edge. */
    val dissolve: Dp = Dp.Infinity, val bottomDissolve: Dp = dissolve
) {
    companion object {
        val blur = 9.dp

        // `span` is the distance over which each zone blurs and fades. Everything between the zones is copied as it is.
        const val SHADER = """
uniform shader content;
uniform float2 area;
uniform float2 zone;
uniform float2 span;
uniform float blur;
half4 main(float2 p) {
    float above = zone.x > 0.0 ? (zone.x - p.y) / span.x : 0.0;
    float below = zone.y > 0.0 ? (p.y - area.y + zone.y) / span.y : 0.0;
    float far = max(above, below);
    if (far <= 0.0) return content.eval(p);
    if (far > 0.97) return half4(0.0);
    half4 sum = content.eval(p) * 0.5;
    float weight = 0.5;
    for (int i = 0; i < 20; i++) {
        float t = (float(i) + 0.5) / 20.0;
        float angle = float(i) * 2.39996;
        float w = 1.0 - 0.6 * t;
        sum += content.eval(p + float2(cos(angle), sin(angle)) * sqrt(t) * blur * far) * half(w);
        weight += w;
    }
    return sum / half(weight) * half(1.0 - smoothstep(0.1, 0.97, far));
}
"""
    }

    /** The height of a zone in pixels: none with nothing [beyond] it, and it opens with the first pixels of the scroll. */
    fun zone(beyond: Float, reach: Dp, soft: Dp, density: Density): Float =
        if (beyond <= 0f) 0f else with(density) { reach.toPx() + minOf(beyond, soft.toPx()) }
    fun span(zone: Float, density: Density, within: Dp = dissolve): Float = if (within == Dp.Infinity) zone else minOf(zone, with(density) { within.toPx() })
}

/** How many pixels of content lie beyond each side; more than any zone when it is not known. */
internal interface ScrollBeyond { val above: Float; val below: Float }

internal fun ScrollState.beyond() = object : ScrollBeyond {
    override val above get() = value.toFloat()
    override val below get() = (maxValue - value).toFloat()
}
internal fun LazyListState.beyond() = object : ScrollBeyond {
    override val above get() = if (firstVisibleItemIndex > 0) FAR else firstVisibleItemScrollOffset.toFloat()
    override val below: Float get() {
        if (!canScrollForward) return 0f
        val layout = layoutInfo
        val last = layout.visibleItemsInfo.lastOrNull()?.takeIf { it.index == layout.totalItemsCount - 1 } ?: return FAR
        return (last.offset + last.size - layout.viewportEndOffset + layout.afterContentPadding).coerceAtLeast(0).toFloat()
    }
}
internal fun LazyGridState.beyond() = object : ScrollBeyond {
    override val above get() = if (firstVisibleItemIndex > 0) FAR else firstVisibleItemScrollOffset.toFloat()
    override val below: Float get() {
        if (!canScrollForward) return 0f
        val layout = layoutInfo
        val last = layout.visibleItemsInfo.lastOrNull()?.takeIf { it.index == layout.totalItemsCount - 1 } ?: return FAR
        return (last.offset.y + last.size.height - layout.viewportEndOffset + layout.afterContentPadding).coerceAtLeast(0).toFloat()
    }
}
private const val FAR = 1e6f

/** What a column keeps above and below its scrolling part, in pixels. */
@Stable internal class EdgeRoom {
    var above by mutableFloatStateOf(0f)
    var below by mutableFloatStateOf(0f)
}

/** The scrolling part of a column: it lies under its neighbours, and [room] learns their heights. */
internal fun Modifier.edgeRoom(room: EdgeRoom): Modifier = zIndex(-1f).onPlaced {
    room.above = it.positionInParent().y
    room.below = ((it.parentLayoutCoordinates?.size?.height ?: it.size.height) - room.above - it.size.height).coerceAtLeast(0f)
}

/** [room] and the system bars, with what else lies [above] and [below] the column. The keyboard is left out, which would be read every frame. */
@Composable internal fun rememberScrollEdge(room: EdgeRoom, above: Dp = 0.dp, below: Dp = 0.dp, topSoft: Dp = 10.dp, bottomSoft: Dp = 26.dp, dissolve: Dp = Dp.Infinity, bottomDissolve: Dp = dissolve): ScrollEdge {
    val density = LocalDensity.current
    val bars = WindowInsets.systemBars.union(WindowInsets.displayCutout)
    return with(density) { ScrollEdge((room.above + bars.getTop(this)).toDp() + above, (room.below + bars.getBottom(this)).toDp() + below, topSoft, bottomSoft, dissolve, bottomDissolve) }
}

/** Extends the content by [top] and [bottom], under what lies there, without moving anything else in the layout. */
internal fun Modifier.reachOut(top: Dp, bottom: Dp): Modifier = layout { measurable, constraints ->
    val up = top.roundToPx()
    val extra = up + bottom.roundToPx()
    fun more(size: Int) = if (size == androidx.compose.ui.unit.Constraints.Infinity) size else size + extra
    val placeable = measurable.measure(constraints.copy(minHeight = more(constraints.minHeight), maxHeight = more(constraints.maxHeight)))
    layout(placeable.width, (placeable.height - extra).coerceAtLeast(0)) { placeable.place(0, -up) }
}

@RequiresApi(33)
private class EdgeEffect(private val blur: Float) {
    private val shader = RuntimeShader(ScrollEdge.SHADER)
    private var size = Size.Zero
    private var top = 0f
    private var bottom = 0f
    private var edge: ScrollEdge? = null
    private var effect: androidx.compose.ui.graphics.RenderEffect? = null

    fun of(size: Size, top: Float, bottom: Float, edge: ScrollEdge, density: Density): androidx.compose.ui.graphics.RenderEffect? {
        if (size.width < 1f || size.height < 1f || top <= 0f && bottom <= 0f) return null
        if (effect != null && size == this.size && top == this.top && bottom == this.bottom && edge == this.edge) return effect
        this.size = size; this.top = top; this.bottom = bottom; this.edge = edge
        shader.setFloatUniform("area", size.width, size.height)
        shader.setFloatUniform("zone", top, bottom)
        shader.setFloatUniform("span", edge.span(top, density).coerceAtLeast(1f), edge.span(bottom, density, edge.bottomDissolve).coerceAtLeast(1f))
        shader.setFloatUniform("blur", blur)
        return RenderEffect.createRuntimeShaderEffect(shader, "content").asComposeRenderEffect().also { effect = it }
    }
}

/**
 * Softens the content that [reachOut] has extended by [edge]. Only a side with something beyond it is softened, so a
 * page that fits costs nothing. A touch that starts behind the neighbours stays there. [whole] switches the effect off.
 * Android 12 has no runtime shaders and fades without the blur.
 */
@Composable internal fun Modifier.scrollEdge(edge: ScrollEdge, beyond: ScrollBeyond, whole: () -> Boolean = { false }): Modifier {
    val density = LocalDensity.current
    val kept = pointerInput(edge) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            if (down.position.y < edge.top.toPx() || down.position.y > size.height - edge.bottom.toPx()) down.consume()
        }
    }
    if (Build.VERSION.SDK_INT >= 33) {
        val effects = remember(density) { runCatching { EdgeEffect(with(density) { ScrollEdge.blur.toPx() }) }.getOrNull() }
        if (effects != null) return kept.graphicsLayer {
            renderEffect = if (whole()) null else effects.of(size, edge.zone(beyond.above, edge.top, edge.topSoft, this),
                edge.zone(beyond.below, edge.bottom, edge.bottomSoft, this), edge, this)
        }
    }
    return kept.graphicsLayer {
        compositingStrategy = if (!whole() && (beyond.above > 0f || beyond.below > 0f)) CompositingStrategy.Offscreen else CompositingStrategy.Auto
    }.drawWithContent {
        drawContent()
        if (whole()) return@drawWithContent
        val top = edge.zone(beyond.above, edge.top, edge.topSoft, this)
        val bottom = edge.zone(beyond.below, edge.bottom, edge.bottomSoft, this)
        if (top > 0f) drawRect(Brush.verticalGradient(listOf(Color.Transparent, Color.Black), top - edge.span(top, this), top),
            Offset.Zero, Size(size.width, top), blendMode = BlendMode.DstIn)
        if (bottom > 0f) (size.height - bottom).let { from ->
            drawRect(Brush.verticalGradient(listOf(Color.Black, Color.Transparent), from, from + edge.span(bottom, this, edge.bottomDissolve)),
                Offset(0f, from), Size(size.width, bottom), blendMode = BlendMode.DstIn)
        }
    }
}
