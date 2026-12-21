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
import androidx.compose.ui.unit.dp
import my.aksara.nativeapp.core.storage.ArtifactStaticHtml
import my.aksara.nativeapp.feature.chat.AksaraDialogHeader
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
internal fun markdownPresentationNeeded(value:String):Boolean =
    value.any{it in "*_#`|["}||chatMathCandidate(value)||normalizeSafeInlineMarkdown(value)!=value||
        Regex("""(?m)^\s*(?:[-+>]\s|\d+[.)]\s)""").containsMatchIn(value)

private data class MarkdownSegment(val text:String,val language:String?=null)

/** Only extract closed top-level fenced blocks. Incomplete, indented or
 * nested fences stay with the original Markdown parser. Preserve all content. */
private val fencePattern=Regex("(?m)^(`{3,}|~{3,})([A-Za-z0-9_+.#-]*)[ \\t]*\\r?\\n")
private fun markdownSegments(source:String):List<MarkdownSegment> {
    val parts=mutableListOf<MarkdownSegment>()
    var cursor=0
    while(cursor<source.length) {
        val open=fencePattern.find(source,cursor) ?: break
        val fence=open.groupValues[1]
        val close=Regex("(?m)^"+Regex.escape(fence)+"["+fence.first()+"]*[ \\t]*(?:\\r?\\n|$)").find(source,open.range.last+1) ?: break
        if(open.range.first>cursor) parts.add(MarkdownSegment(source.substring(cursor,open.range.first)))
        parts.add(MarkdownSegment(source.substring(open.range.last+1,close.range.first),open.groupValues[2].ifBlank{"Code"}))
        cursor=close.range.last+1
    }
    if(cursor<source.length)parts.add(MarkdownSegment(source.substring(cursor)))
    return parts.ifEmpty{listOf(MarkdownSegment(source))}
}

@Composable internal fun FluidityMarkdown(value:String,modifier:Modifier=Modifier,size:Float=15f,line:Float=size*1.59f,color:Color=AksaraUnifiedGlass.primary,terminalOutput:Boolean=false,alignEnd:Boolean=false,onMessageLongPress:(()->Unit)?=null) {
    val resolvedColor=uiTextColor(color)
    val latestSource=rememberUpdatedState(value)
    var previewHtml by remember { mutableStateOf<String?>(null) }
    var parts by remember { mutableStateOf(listOf(MarkdownSegment(value))) }
    LaunchedEffect(Unit) {
        snapshotFlow { latestSource.value }.conflate().collect { source ->
            parts=withContext(Dispatchers.Default){markdownSegments(source)}
        }
    }
    Column(modifier.fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(6.dp)){
        parts.forEachIndexed { index, part -> key(index,part.language) {
            if(part.language==null) {
                // Tables render as a measured grid; the surrounding prose keeps the Markwon renderer.
                val blocks=remember(part.text){MarkdownTable.split(part.text)}
                blocks.forEach{block->when(block){
                    is MarkdownTable.Block.Text->FluidityMarkdownText(block.text,size,line,resolvedColor,terminalOutput,alignEnd,onMessageLongPress)
                    is MarkdownTable.Block.Grid->MarkdownTableGrid(block.table,size,resolvedColor)
                }}
            }
            else {
                val context=LocalContext.current
                // Agent output sits on the Cortex glass: its code blocks stay translucent instead of an opaque slab.
                val codeBackground=if(terminalOutput)AksaraUnifiedGlass.muted.copy(alpha=if(AksaraThemeState.isLight).16f else .22f)
                    else if(AksaraThemeState.isLight)AksaraThemeState.secondarySurface else Color(0xD0141C24)
                val codeLabel=if(AksaraThemeState.isLight)AksaraThemeState.secondary else Color(0xFFE5E7EA)
                val codeInk=if(AksaraThemeState.isLight)AksaraThemeState.foreground else Color(0xFFF1F3F5)
                Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(9.dp)).background(codeBackground).padding(9.dp),verticalArrangement=Arrangement.spacedBy(5.dp)){
                    Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
                        AksaraText(part.language,size=10f,color=codeLabel,weight=500)
                        Spacer(Modifier.weight(1f))
                        if(!terminalOutput && part.language.lowercase() in setOf("html","htm") && part.text.isNotBlank()) {
                            AksaraText(uiLabel("Preview","Pratonton"),Modifier.clickable{previewHtml=part.text}.padding(4.dp),size=10f,weight=500,color=codeLabel)
                            Spacer(Modifier.width(8.dp))
                        }
                        AksaraText(uiLabel("Copy","Salin"),Modifier.clickable{my.aksara.nativeapp.core.linux.CortexClipboardHistory.copy(context,"Aksara code",part.text,persist=false)}.padding(4.dp),size=10f,weight=500,color=codeLabel)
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

private val TERMINAL_HEADINGS=floatArrayOf(1.22f,1.14f,1.07f,1f,1f,1f)

/** Conflated parsing off the main thread; UI application stays on the main thread
 * and uses Markwon.setParsedMarkdown, preserving span and plugin lifecycle. */
@Composable private fun FluidityMarkdownText(value:String,size:Float,line:Float,color:Color,terminalOutput:Boolean,alignEnd:Boolean,onMessageLongPress:(()->Unit)?) {
    val context=LocalContext.current
    val fluidity=LocalFluidityEnabled.current
    val renderer=remember(context,size,terminalOutput){
        val builder=Markwon.builder(context).usePlugin(SoftBreakAddsNewLinePlugin.create()).usePlugin(TablePlugin.create(context))
        // Agent output: headings stay close to body size so a reply does not turn into a poster.
        if(terminalOutput)builder.usePlugin(object:io.noties.markwon.AbstractMarkwonPlugin(){
            override fun configureTheme(theme:io.noties.markwon.core.MarkwonTheme.Builder){
                theme.headingTextSizeMultipliers(TERMINAL_HEADINGS).headingBreakHeight(0)
            }
        })
        if(!terminalOutput)builder.usePlugin(MarkwonInlineParserPlugin.create())
            .usePlugin(JLatexMathPlugin.create(size*context.resources.displayMetrics.scaledDensity){latex->latex.inlinesEnabled(true)})
        builder.build()
    }
    val latest=rememberUpdatedState(value)
    var parsed by remember(renderer){mutableStateOf<Spanned?>(null)}
    LaunchedEffect(renderer){
        snapshotFlow{latest.value}.conflate().collect { source ->
            parsed=withContext(Dispatchers.Default){runCatching{renderer.toMarkdown(normalizeSafeInlineMarkdown(if(terminalOutput)source else normalizeChatMath(source)))}.getOrNull()}
        }
    }
    AndroidView(modifier=Modifier.fillMaxWidth(),factory={ctx->android.widget.TextView(ctx).apply{
        gravity=if(alignEnd)android.view.Gravity.END else android.view.Gravity.START
        typeface=ctx.resources.getFont(if(terminalOutput)my.aksara.nativeapp.R.font.jetbrains_mono_regular else if(fluidity)my.aksara.nativeapp.R.font.inter_variable else my.aksara.nativeapp.R.font.dm_sans)
        if(!terminalOutput)fontVariationSettings=AksaraVisualPolicy.nativeBodyAxes
        paint.isSubpixelText=true
        includeFontPadding=false
        setPadding(0,0,0,0)
        setLinkTextColor(color.toArgb())
        configureMarkdownMessageGesture(this,onMessageLongPress)
    }},update={view->
        view.gravity=if(alignEnd)android.view.Gravity.END else android.view.Gravity.START
        if(view.textSize != size*view.resources.displayMetrics.scaledDensity)view.textSize=size
        if(!terminalOutput)view.letterSpacing=AksaraVisualPolicy.trackingSp(size)/size
        if(view.currentTextColor!=color.toArgb())view.setTextColor(color.toArgb())
        if(view.linkTextColors.defaultColor!=color.toArgb())view.setLinkTextColor(color.toArgb())
        val shadow=AksaraTypography.adaptiveShadow(color,view.resources.displayMetrics.density,wallpaper=AksaraThemeState.isDefault&&!terminalOutput)
        if(shadow!=null)view.setShadowLayer(shadow.blurRadius,shadow.offset.x,shadow.offset.y,shadow.color.toArgb()) else view.setShadowLayer(0f,0f,0f,0)
        val height=(line*view.resources.displayMetrics.scaledDensity).toInt()
        if(view.lineHeight!=height)view.setLineHeight(height)
        val content=parsed
        if(content!=null) {
            if(view.tag!==content){renderer.setParsedMarkdown(view,content);view.tag=content}
        }else if(view.tag!=value){view.text=value;view.tag=value}
        configureMarkdownMessageGesture(view,onMessageLongPress)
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
