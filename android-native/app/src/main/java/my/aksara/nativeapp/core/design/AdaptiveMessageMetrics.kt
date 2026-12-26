package my.aksara.nativeapp.core.design

import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

private val previewBlocks=Regex("(?m)^\\s{0,3}(?:#{1,6}\\s+|>\\s?|[-+*]\\s+)")
private val previewLinks=Regex("!?(?:\\[([^]\\n]*)\\])\\([^)]*\\)")
private val previewMarks=Regex("\\*\\*([^*]+)\\*\\*|__([^_]+)__|~~([^~]+)~~")
private val previewCode=Regex("`{1,3}([^`\\n]+)`{1,3}")
private val previewEmphasis=Regex("\\*([^*\\n]+)\\*")
private val previewFences=Regex("(?m)^\\s*(?:`{3,}|~{3,})[^\\n]*$")
private val previewSpaces=Regex("\\s+")

/** Display-only cleanup. Never rewrite the persisted message, search source, or copied text. */
internal fun plainMessagePreview(source:String):String = source
    .replace(previewBlocks,"")
    .replace(previewLinks,"$1")
    .replace(previewMarks) { m ->
        m.groupValues.drop(1).firstOrNull{it.isNotEmpty()}.orEmpty()
    }
    .replace(previewCode,"$1")
    .replace(previewEmphasis,"$1")
    .replace(previewFences,"")
    .replace(previewSpaces," ").trim()

/** Tables, code fences and media need the available viewport, not a narrow text estimate. */
internal fun messageNeedsWideLayout(value:String):Boolean =
    value.length>512 || value.contains("```") || value.contains("~~~") ||
        value.contains("![") || value.lineSequence().any{line->line.count{it=='|'}>=2}

/** Shared content width, preserving caller font, padding and existing viewport cap. */
@Composable internal fun adaptiveMessageWidth(
    value:String, cap:Dp, padding:Dp, style:TextStyle,
    wide:Boolean=false, minimum:Dp=0.dp
):Dp {
    if(wide || messageNeedsWideLayout(value))return cap
    if(value.isEmpty())return minOf(cap,maxOf(53.dp,minimum))
    val density=LocalDensity.current
    val measure=rememberTextMeasurer(cacheSize=4)
    return remember(value,cap,padding,style,density,minimum) {
        val limit=with(density){(cap-padding).roundToPx().coerceAtLeast(1)}
        val size=measure.measure(AnnotatedString(value),style,softWrap=true,
            constraints=Constraints(maxWidth=limit)).size
        minOf(cap,maxOf(minimum,with(density){size.width.toDp()}+padding))
    }
}

/** Measure the actual single-line glyph layout before applying the viewport cap.
 * Round each decoration independently, as the Row and padding modifiers do.
 */
@Composable internal fun singleLineIdentityWidth(value:String,cap:Dp,style:TextStyle,
    horizontalPadding:Dp,avatar:Dp,gap:Dp,minimum:Dp):Dp {
    val density=LocalDensity.current
    val measure=rememberTextMeasurer(cacheSize=4)
    val layout=measure.measure(AnnotatedString(value),style,softWrap=false,maxLines=1)
    return with(density){
        val needed=layout.size.width+horizontalPadding.roundToPx()*2+avatar.roundToPx()+gap.roundToPx()+2
        minOf(cap,maxOf(minimum,needed.toDp()))
    }
}
