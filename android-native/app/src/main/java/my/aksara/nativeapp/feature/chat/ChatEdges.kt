package my.aksara.nativeapp.feature.chat

import android.graphics.RenderEffect
import android.graphics.RuntimeShader
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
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
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** Messages leave the chat softly: at the top they pass behind the header, blur and dissolve towards the edge of the screen; at the bottom they fade. */
internal object ChatEdge {
    /** The top edge starts this far below the header. The first message rests lower, so a chat that is not scrolled looks as before. */
    val below = 10.dp
    val blur = 9.dp
    /** The list's own bottom padding: the last message rests above it. */
    val bottom = 13.dp

    // Text above `start` is sampled over a disc that grows with the distance, and fades. Everything below is copied as it is.
    const val SHADER = """
uniform shader content;
uniform float2 area;
uniform float start;
uniform float blur;
uniform float bottom;
half4 main(float2 p) {
    float keep = bottom > 0.0 ? smoothstep(0.0, 1.0, (area.y - p.y) / bottom) : 1.0;
    if (start <= 0.0 || p.y >= start) return content.eval(p) * half(keep);
    float far = 1.0 - p.y / start;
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
    return sum / half(weight) * half((1.0 - smoothstep(0.1, 0.97, far)) * keep);
}
"""
}

/** Extends the content upwards by [distance], under what lies above it, without moving anything else in the layout. */
internal fun Modifier.reachUp(distance: Dp): Modifier = layout { measurable, constraints ->
    val extra = distance.roundToPx()
    val placeable = measurable.measure(constraints.copy(minHeight = constraints.minHeight + extra, maxHeight = constraints.maxHeight + extra))
    layout(placeable.width, (placeable.height - extra).coerceAtLeast(0)) { placeable.place(0, -extra) }
}

@RequiresApi(33)
private class EdgeEffect(private val blur: Float, private val bottom: Float) {
    private val shader = RuntimeShader(ChatEdge.SHADER)
    private var key: List<Any> = emptyList()
    private var effect: androidx.compose.ui.graphics.RenderEffect? = null

    fun of(size: Size, start: Float, above: Boolean, below: Boolean): androidx.compose.ui.graphics.RenderEffect? {
        if (size.width < 1f || size.height < 1f || !above && !below) return null
        val wanted = listOf(size, start, above, below)
        if (wanted == key) return effect
        shader.setFloatUniform("area", size.width, size.height)
        shader.setFloatUniform("start", if (above) start else 0f)
        shader.setFloatUniform("blur", blur)
        shader.setFloatUniform("bottom", if (below) bottom else 0f)
        effect = RenderEffect.createRuntimeShaderEffect(shader, "content").asComposeRenderEffect()
        key = wanted
        return effect
    }
}

/**
 * How far the messages continue above their place, to the top of the screen: the header, the island and the system bar.
 * [above] is their place in the column, in pixels. The keyboard's insets are left out, which would be read every frame.
 */
@Composable internal fun chatReach(above: Float, margin: Dp): Dp {
    val density = LocalDensity.current
    val bars = WindowInsets.systemBars.union(WindowInsets.displayCutout).getTop(density)
    return with(density) { (above + bars).toDp() } + margin
}

/**
 * Only an edge with something beyond it is softened, so a chat that fits costs nothing. [whole] keeps every bubble whole
 * while they lie on the floor of the chat. Android 12 has no runtime shaders and fades without the blur.
 */
@Composable internal fun Modifier.chatEdges(list: LazyListState, reach: Dp, whole: () -> Boolean): Modifier {
    val density = LocalDensity.current
    if (Build.VERSION.SDK_INT >= 33) {
        val edges = remember(density) { with(density) { runCatching { EdgeEffect(ChatEdge.blur.toPx(), ChatEdge.bottom.toPx()) }.getOrNull() } }
        if (edges != null) return graphicsLayer {
            renderEffect = if (whole()) null else edges.of(size, (reach + ChatEdge.below).toPx(), list.canScrollBackward, list.canScrollForward)
        }
    }
    return graphicsLayer {
        compositingStrategy = if (!whole() && (list.canScrollBackward || list.canScrollForward)) CompositingStrategy.Offscreen else CompositingStrategy.Auto
    }.drawWithContent {
        drawContent()
        if (whole()) return@drawWithContent
        val clear = listOf(Color.Transparent, Color.Black)
        val start = (reach + ChatEdge.below).toPx()
        val bottom = ChatEdge.bottom.toPx()
        if (list.canScrollBackward) drawRect(Brush.verticalGradient(clear, 0f, start), Offset.Zero, Size(size.width, start), blendMode = BlendMode.DstIn)
        if (list.canScrollForward) drawRect(Brush.verticalGradient(listOf(Color.Black, Color.Transparent), size.height - bottom, size.height), Offset(0f, size.height - bottom),
            Size(size.width, bottom), blendMode = BlendMode.DstIn)
    }
}
