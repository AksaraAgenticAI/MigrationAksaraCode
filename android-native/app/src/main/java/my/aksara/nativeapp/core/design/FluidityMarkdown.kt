package my.aksara.nativeapp.core.design

import android.text.Spanned
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.offset
import kotlin.math.roundToInt
import my.aksara.nativeapp.core.storage.ArtifactStaticHtml
import my.aksara.nativeapp.feature.chat.AksaraDialogHeader
import my.aksara.nativeapp.feature.chat.LocalSpokenOnScreen
import my.aksara.nativeapp.feature.chat.SpokenText
import my.aksara.nativeapp.feature.chat.lightSpoken
import my.aksara.nativeapp.feature.chat.showSpoken
import my.aksara.nativeapp.feature.chat.tapSpoken
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.ui.viewinterop.AndroidView
import io.noties.markwon.Markwon
import io.noties.markwon.SoftBreakAddsNewLinePlugin
import io.noties.markwon.ext.tables.TablePlugin
import io.noties.markwon.inlineparser.MarkwonInlineParserPlugin
import io.noties.markwon.ext.latex.JLatexMathPlugin
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.withContext

/** Formatting-only HTML compatibility; no executable HTML, attributes or remote resources. */
private val codeOrTag=Regex("""(?ms)^(\x60{3,}|~{3,})[^\n]*\n.*?(?:^\1[ \t]*(?:\n|$)|\z)|(\x60+).*?\2|(?<!\\)<(i|em|b|strong)>([^<>\n]+)</\3>""",RegexOption.IGNORE_CASE)
internal fun normalizeSafeInlineMarkdown(source:String):String {
    if(!source.contains('<'))return source
    return codeOrTag.replace(source){match->
        val tag=match.groups[3]?.value?.lowercase()
        if(tag==null)match.value else {
            val marker=if(tag=="i"||tag=="em")"*" else "**"
            marker+match.groups[4]!!.value+marker
        }
    }
}
private val listOrQuote=Regex("""(?m)^\s*(?:[-+>]\s|\d+[.)]\s)""")
internal fun markdownPresentationNeeded(value:String):Boolean =
    value.any{it in "*_#`|["}||chatMathCandidate(value)||normalizeSafeInlineMarkdown(value)!=value||listOrQuote.containsMatchIn(value)

private class MarkdownSegment(val slice: MarkdownFenceSlice) {
    val text = slice.text
    val language = slice.language
    val blocks=if(language==null)MarkdownTable.split(text) else emptyList()
}

/** Reuse completed fence/prose objects including table parsing results.
 * The unsettled part still uses the full, existing table parser. */
private class MarkdownSegmentsCursor {
    private val fences=MarkdownFenceCursor()
    private var segments=emptyList<MarkdownSegment>()

    fun markdownSegments(source: String): List<MarkdownSegment> {
        val known=segments
        return fences.split(source).mapIndexed { index,slice ->
            known.getOrNull(index)?.takeIf { it.slice === slice } ?: MarkdownSegment(slice)
        }.also { segments=it }
    }
}

@Composable internal fun FluidityMarkdown(value:String,modifier:Modifier=Modifier,size:Float=15f,line:Float=size*1.59f,color:Color=AksaraUnifiedGlass.primary,alignEnd:Boolean=false,growing:Boolean=false,onMessageLongPress:(()->Unit)?=null,preferPieces:Boolean=false) {
    // A reply that was watched while it was written stays in its pieces until it leaves the screen, so nothing moves at its end.
    val inPieces=remember{growing||preferPieces}
    val resolvedColor=uiTextColor(color)
    val latestSource=rememberUpdatedState(value)
    var previewHtml by remember { mutableStateOf<String?>(null) }
    // The first frame already has the final blocks: showing the raw source first would lay out every reply twice.
    val segments=remember { MarkdownSegmentsCursor() }
    var parts by remember { mutableStateOf(segments.markdownSegments(value)) }
    LaunchedEffect(segments) {
        // This effect and remember above share the initial composition's value. Only new sources need segmentation.
        var segmentedSource=value
        snapshotFlow { latestSource.value }.conflate().collect { source ->
            if(source!=segmentedSource){
                parts=withContext(Dispatchers.Default){segments.markdownSegments(source)}
                segmentedSource=source
            }
        }
    }
    Column(modifier.fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(6.dp)){
        parts.forEachIndexed { index, part -> key(index,part.language) {
            if(part.language==null) {
                // Tables render as a measured grid; the surrounding prose keeps the Markwon renderer.
                part.blocks.forEach{block->when(block){
                    is MarkdownTable.Block.Text->if(inPieces)GrowingMarkdownText(block.text,growing,size,line,resolvedColor,alignEnd,onMessageLongPress)
                        else FluidityMarkdownText(block.text,size,line,resolvedColor,alignEnd,onMessageLongPress)
                    is MarkdownTable.Block.Grid->MarkdownTableGrid(block.table,size,resolvedColor)
                }}
            }
            else {
                val context=LocalContext.current
                // Main Chat and Cortex share one Liquid Glass code block: a light translucent tint of the shared muted
                // glass ink over the wallpaper/theme, never an opaque dark slab or a separate colour.
                val codeBackground=AksaraUnifiedGlass.muted.copy(alpha=if(AksaraThemeState.isLight).16f else .22f)
                val codeLabel=if(AksaraThemeState.isLight)AksaraThemeState.secondary else Color(0xFFE5E7EA)
                val codeInk=if(AksaraThemeState.isLight)AksaraThemeState.foreground else Color(0xFFF1F3F5)
                // On the wallpaper itself the block brings the tint that a message surface would have given it.
                val codeBase=if(LocalOpenText.current&&AksaraThemeState.isDefault)AksaraUnifiedGlass.chatBubble else Color.Transparent
                Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(9.dp)).background(codeBase).background(codeBackground).padding(9.dp),verticalArrangement=Arrangement.spacedBy(5.dp)){
                    Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
                        AksaraText(part.language,size=10f,color=codeLabel,weight=500)
                        Spacer(Modifier.weight(1f))
                        if(part.language.lowercase() in setOf("html","htm") && part.text.isNotBlank()) {
                            AksaraText(uiLabel("Preview","Pratonton"),Modifier.aksaraBouncyClick{previewHtml=part.text}.padding(4.dp),size=10f,weight=500,color=codeLabel)
                            Spacer(Modifier.width(8.dp))
                        }
                        AksaraText(uiLabel("Copy","Salin"),Modifier.aksaraBouncyClick{my.aksara.nativeapp.core.linux.CortexClipboardHistory.copy(context,"Aksara code",part.text,persist=false)}.padding(4.dp),size=10f,weight=500,color=codeLabel)
                    }
                    val codeContent:@Composable ()->Unit={
                        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())){
                            AksaraText(part.text,size=size-1f,line=(size-1f)*1.45f,color=codeInk,family=FluidityTypography.mono)
                        }
                    }
                    if(onMessageLongPress==null)SelectionContainer{codeContent()} else codeContent()
                }
            }
        } }
    }
    previewHtml?.let { html ->
        AksaraNativeGlassDialog(onDismissRequest={previewHtml=null}) {
            AksaraGlassSurface(Modifier.fillMaxWidth(),radius=27.dp,role=LiquidGlassRole.Modal,border=Color.Transparent) {
                Column(Modifier.fillMaxWidth().padding(AksaraSpacing.dialogPadding),verticalArrangement=Arrangement.spacedBy(8.dp)) {
                    AksaraDialogHeader(uiLabel("HTML Preview","Pratonton HTML"),onBack={previewHtml=null})
                    ArtifactStaticHtml(html, previewModifier=Modifier.fillMaxWidth().heightIn(max=420.dp).height(420.dp))
                }
            }
        }
    }
}

/**
 * One Markwon for every text of the same size, with the finished texts that left the screen, so a reply that scrolls back
 * is not set up, parsed and laid out from its raw source again. Kept in memory only, and bounded.
 */
internal class MarkdownRenderer(context:android.content.Context,size:Float) {
    private val markwon=Markwon.builder(context).usePlugin(SoftBreakAddsNewLinePlugin.create()).usePlugin(TablePlugin.create(context))
        .usePlugin(MarkwonInlineParserPlugin.create())
        .usePlugin(JLatexMathPlugin.create(size*context.resources.displayMetrics.scaledDensity){latex->latex.inlinesEnabled(true)})
        .build()
    private val finished=object:android.util.LruCache<String,Spanned>(200_000){
        override fun sizeOf(key:String,value:Spanned)=key.length+1
    }
    fun finished(source:String):Spanned?=finished.get(source)
    /** Mathematics and table rows belong to the one view that shows them, so those are parsed again. */
    fun keep(source:String,text:Spanned){
        if(text.getSpans(0,text.length,io.noties.markwon.image.AsyncDrawableSpan::class.java).isEmpty()&&
            text.getSpans(0,text.length,io.noties.markwon.ext.tables.TableRowSpan::class.java).isEmpty())finished.put(source,text)
    }
    /** Table parsing keeps its state in the plugin, so one text at a time. */
    fun parse(source:String):Spanned?=synchronized(this){
        runCatching{markwon.toMarkdown(normalizeSafeInlineMarkdown(normalizeChatMath(source)))}.getOrNull()
    }
    fun show(view:android.widget.TextView,text:Spanned)=markwon.setParsedMarkdown(view,text)
}
/** Main thread only. A new font scale or density starts over. */
internal object MarkdownRenderers {
    private val bySize=HashMap<Pair<Float,Boolean>,MarkdownRenderer>()
    private var scale=0f to 0f
    fun of(context:android.content.Context,size:Float,fluidity:Boolean):MarkdownRenderer {
        val metrics=context.resources.displayMetrics
        val now=metrics.density to metrics.scaledDensity
        if(now!=scale){bySize.clear();scale=now}
        // The configuration without the activity, which must not outlive its screen.
        return bySize.getOrPut(size to fluidity){MarkdownRenderer(context.applicationContext.createConfigurationContext(context.resources.configuration),size)}
    }
    /** Texts still on screen keep their own renderer, which goes with them. */
    fun forget()=bySize.clear()
}

/** Room around open text for its shadow, which a view would otherwise cut off in a straight line. The text itself does not move. */
internal val openShadowRoom=10.dp
internal fun Modifier.openEdge(open:Boolean):Modifier=if(!open)this else layout{measurable,constraints->
    val room=openShadowRoom.roundToPx()
    val placeable=measurable.measure(constraints.offset(room*2,room*2))
    layout(placeable.width-room*2,placeable.height-room*2){placeable.place(-room,-room)}
}
/** A TextView clips its drawing at its shadow radius, and a blur reaches further than that: give it the room, then the real radius. */
internal fun android.widget.TextView.letterShadow(shadow:androidx.compose.ui.graphics.Shadow?,open:Boolean){
    val room=if(open)(openShadowRoom.value*resources.displayMetrics.density).roundToInt() else 0
    if(paddingLeft!=room)setPadding(room,room,room,room)
    if(shadow==null){setShadowLayer(0f,0f,0f,0);return}
    setShadowLayer(maxOf(shadow.blurRadius,room.toFloat()),shadow.offset.x,shadow.offset.y,shadow.color.toArgb())
    if(open)paint.setShadowLayer(shadow.blurRadius,shadow.offset.x,shadow.offset.y,shadow.color.toArgb())
}

private data class MarkdownPiece(val text:String,val parsed:Spanned?)

/**
 * A reply while it is written. Only its last piece is parsed and laid out again for new words; the pieces before it are
 * finished. One cursor reads only appended complete lines and the unfinished tail;
 * the full parser remains the fallback for syntax that reaches across blocks.
 */
@Composable private fun GrowingMarkdownText(value:String,growing:Boolean,size:Float,line:Float,color:Color,alignEnd:Boolean,onMessageLongPress:(()->Unit)?) {
    val context=LocalContext.current
    val fluidity=LocalFluidityEnabled.current
    val renderer=remember(context,size,fluidity){MarkdownRenderers.of(context,size,fluidity)}
    val latest=rememberUpdatedState(value)
    val writing=rememberUpdatedState(growing)
    var pieces by remember(renderer){mutableStateOf(listOf(MarkdownPiece(value,renderer.finished(value))))}
    var whole by remember(renderer){mutableStateOf<MarkdownPiece?>(null)}
    // When it comes back to the screen it is one text like every other reply, and is ready as one.
    DisposableEffect(renderer){onDispose{whole?.let{piece->piece.parsed?.let{renderer.keep(piece.text,it)}}}}
    LaunchedEffect(renderer){
        val cursor=GrowingPiecesCursor()
        snapshotFlow{latest.value to writing.value}.conflate().collect{(source,more)->
            val known=pieces
            pieces=withContext(Dispatchers.Default){cursor.split(source).mapIndexed{index,text->
                known.getOrNull(index)?.takeIf{it.text==text&&it.parsed!=null}?:MarkdownPiece(text,renderer.parse(text))
            }}
            if(!more)whole=withContext(Dispatchers.Default){MarkdownPiece(source,renderer.parse(source))}
        }
    }
    val press by rememberUpdatedState(onMessageLongPress)
    val steady:(()->Unit)?=if(onMessageLongPress==null)null else remember{{press?.invoke();Unit}}
    // Reading aloud follows the sentences of the whole text.
    if(LocalSpokenOnScreen.current!=null){
        FluidityMarkdownText(value,size,line,color,alignEnd,steady,whole?.takeIf{it.text==value}?.parsed)
        return
    }
    MarkdownPieceColumn(pieces,size,line,color,alignEnd,steady)

}
/** Same renderer, spacing, font and long-press behavior as the existing growing
 * Markdown path. Only completed source pieces arrive pre-separated; full/cross-
 * block inputs are still rendered by FluidityMarkdown. */
@Composable internal fun StreamingMarkdownPieces(value:List<String>,modifier:Modifier=Modifier,size:Float=15f,line:Float=23.85f,
    color:Color=AksaraUnifiedGlass.primary,onMessageLongPress:(()->Unit)?=null) {
    val context=LocalContext.current
    val fluidity=LocalFluidityEnabled.current
    val renderer=remember(context,size,fluidity){MarkdownRenderers.of(context,size,fluidity)}
    val latest=rememberUpdatedState(value)
    var pieces by remember(renderer){mutableStateOf(value.map{MarkdownPiece(it,renderer.finished(it))})}
    LaunchedEffect(renderer){
        snapshotFlow{latest.value}.conflate().collect{source->
            val known=pieces
            pieces=withContext(Dispatchers.Default){source.mapIndexed{index,text->
                known.getOrNull(index)?.takeIf{it.text==text&&it.parsed!=null}?:MarkdownPiece(text,renderer.parse(text))
            }}
        }
    }
    val press by rememberUpdatedState(onMessageLongPress)
    val steady:(()->Unit)?=if(onMessageLongPress==null)null else remember{{press?.invoke();Unit}}
    Column(modifier.fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(6.dp)){
        MarkdownPieceColumn(pieces,size,line,uiTextColor(color),false,steady,externalParsing=true)
    }
}

@Composable private fun MarkdownPieceColumn(pieces:List<MarkdownPiece>,size:Float,line:Float,color:Color,alignEnd:Boolean,steady:(()->Unit)?,externalParsing:Boolean=false) {
    val context=LocalContext.current
    val fluidity=LocalFluidityEnabled.current
    // Between two blocks of one text stands an empty line, and the last line of a text lacks the spacing of the others.
    val gap=remember(context,size,line,fluidity){
        val paint=android.text.TextPaint().apply{
            typeface=KeptTypefaces.cut(context,if(fluidity)my.aksara.nativeapp.R.font.inter_variable else my.aksara.nativeapp.R.font.dm_sans,AksaraVisualPolicy.nativeBodyAxes)
            textSize=size*context.resources.displayMetrics.scaledDensity
        }
        val height=(line*context.resources.displayMetrics.scaledDensity).toInt()
        2*height-paint.getFontMetricsInt(null)
    }
    Column(Modifier.fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(with(androidx.compose.ui.platform.LocalDensity.current){gap.toDp()})){
        pieces.forEachIndexed{index,piece->key(index){FluidityMarkdownText(piece.text,size,line,color,alignEnd,steady,piece.parsed,externalParsing)}}
    }
}

/** Conflated parsing off the main thread; UI application stays on the main thread
 * and uses Markwon.setParsedMarkdown, preserving span and plugin lifecycle. */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable private fun FluidityMarkdownText(value:String,size:Float,line:Float,color:Color,alignEnd:Boolean,onMessageLongPress:(()->Unit)?,ready:Spanned?=null,externalParsing:Boolean=false) {
    val context=LocalContext.current
    val fluidity=LocalFluidityEnabled.current
    val renderer=remember(context,size,fluidity){MarkdownRenderers.of(context,size,fluidity)}
    val latest=rememberUpdatedState(value)
    val given=rememberUpdatedState(ready)
    var parsed by remember(renderer){mutableStateOf(renderer.finished(value)?.let{value to it})}
    DisposableEffect(renderer){onDispose{parsed?.let{(source,text)->renderer.keep(source,text)}}}
    LaunchedEffect(renderer,externalParsing){
        if(externalParsing)return@LaunchedEffect
        snapshotFlow{latest.value}.conflate().collect { source ->
            if(given.value==null&&parsed?.first!=source)parsed=withContext(Dispatchers.Default){renderer.parse(source)}?.let{source to it}
        }
    }
    // Every state is read here. A state read inside update posts to a view that may just have left the window, which crashes.
    val content=ready?:if(externalParsing)parsed?.takeIf{it.first==value}?.second else parsed?.second
    val open=LocalOpenText.current
    val shadow=AksaraTypography.adaptiveShadow(color,context.resources.displayMetrics.density,wallpaper=AksaraThemeState.isDefault,open=open)
    val spoken=LocalSpokenOnScreen.current
    val places=if(spoken==null)null else remember(content,value,spoken.pieces){SpokenText.places(content?:value,spoken.pieces)}
    val lit=spoken?.let{places?.getOrNull(it.piece)}
    val shown=remember{arrayOfNulls<android.widget.TextView>(1)}
    val intoView=remember{androidx.compose.foundation.relocation.BringIntoViewRequester()}
    LaunchedEffect(lit,spoken?.follow){
        if(lit==null||spoken?.follow!=true)return@LaunchedEffect
        withFrameNanos{}
        val view=shown[0]?:return@LaunchedEffect
        val lines=view.layout?.takeIf{lit.last<it.text.length}?:return@LaunchedEffect
        intoView.showSpoken(view.paddingTop+lines.getLineTop(lines.getLineForOffset(lit.first)).toFloat(),view.paddingTop+lines.getLineBottom(lines.getLineForOffset(lit.last)).toFloat(),view.width.toFloat(),spoken.above.value*view.resources.displayMetrics.density)
    }
    AndroidView(modifier=Modifier.openEdge(open).fillMaxWidth().bringIntoViewRequester(intoView),factory={ctx->android.widget.TextView(ctx).apply{
        gravity=if(alignEnd)android.view.Gravity.END else android.view.Gravity.START
        typeface=KeptTypefaces.cut(ctx,if(fluidity)my.aksara.nativeapp.R.font.inter_variable else my.aksara.nativeapp.R.font.dm_sans,AksaraVisualPolicy.nativeBodyAxes)
        paint.isSubpixelText=true
        includeFontPadding=false
        setPadding(0,0,0,0)
        setLinkTextColor(color.toArgb())
        configureMarkdownMessageGesture(this,onMessageLongPress)
    }},onReset={view->
        // A list hands the view of a bubble that left the screen to the next one.
        renderer.show(view,android.text.SpannableString(""));view.scrollTo(0,0);view.tag=null
    },update={view->
        view.gravity=if(alignEnd)android.view.Gravity.END else android.view.Gravity.START
        if(view.textSize != size*view.resources.displayMetrics.scaledDensity)view.textSize=size
        view.letterSpacing=AksaraVisualPolicy.trackingSp(size)/size
        if(view.currentTextColor!=color.toArgb())view.setTextColor(color.toArgb())
        if(view.linkTextColors.defaultColor!=color.toArgb())view.setLinkTextColor(color.toArgb())
        view.letterShadow(shadow,open)
        val height=(line*view.resources.displayMetrics.scaledDensity).toInt()
        if(view.lineHeight!=height)view.setLineHeight(height)
        if(content!=null) {
            if(view.tag!==content){renderer.show(view,content);view.tag=content}
        }else if(view.tag!=value){view.text=value;view.tag=value}
        configureMarkdownMessageGesture(view,onMessageLongPress)
        shown[0]=view
        view.lightSpoken(lit,color)
        view.tapSpoken(places,spoken?.jump)
    })
}

/** TextViews own their native gesture dispatch. In a message bubble, explicitly
 * forward long press to the same action owner as Compose text; in selection
 * and non-chat surfaces keep Android selection and link handling. */
internal fun configureMarkdownMessageGesture(view:android.widget.TextView,onMessageLongPress:(()->Unit)?){
    val selectable=onMessageLongPress==null
    if(view.isTextSelectable!=selectable)view.setTextIsSelectable(selectable)
    if(view.movementMethod!==android.text.method.LinkMovementMethod.getInstance())view.movementMethod=android.text.method.LinkMovementMethod.getInstance()
    if(onMessageLongPress!=null)view.setOnLongClickListener{onMessageLongPress();true}
    else view.setOnLongClickListener(null)
    view.isLongClickable=true
}
