package my.aksara.nativeapp.feature.library

import android.content.SharedPreferences
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import my.aksara.nativeapp.core.design.*
import my.aksara.nativeapp.feature.chat.ListenSpeed
import my.aksara.nativeapp.feature.chat.SpokenPiece
import my.aksara.nativeapp.feature.chat.spokenLight

/** [start] and [end] are character offsets in the downloaded file, so a position survives any type size or window. */
internal data class ReadingBlock(val text:String,val start:Int,val end:Int,val verse:Boolean=false,val heading:Boolean=false)

/**
 * Project Gutenberg wraps plain text at about 70 columns. Prose lines are joined so the window decides the measure;
 * indented or short-lined blocks (verse, tables, contents) keep their own lines. No word is added or removed.
 */
internal fun readingBlocks(text:String):List<ReadingBlock> {
    val blocks=mutableListOf<ReadingBlock>()
    val lines=mutableListOf<String>()
    var blockStart=0;var blockEnd=0;var position=0
    fun flush(){
        if(lines.isEmpty())return
        val body=lines.map{it.trimEnd()}
        val inner=body.dropLast(1)
        val indented=body.count{it.startsWith("  ")}
        val verse=body.size>1&&(indented*2>=body.size||inner.isNotEmpty()&&inner.maxOf{it.length}<52)
        val joined=if(verse)body.joinToString("\n") else body.joinToString(" "){it.trim()}
        val letters=joined.filter(Char::isLetter)
        val heading=body.size<=2&&joined.length<=80&&letters.length>=3&&
            (letters.all(Char::isUpperCase)||Regex("^(CHAPTER|BOOK|PART|LETTER)\\b.*",RegexOption.IGNORE_CASE).matches(joined.trim()))
        // One paragraph is one laid-out item; an unbroken file must not become a single enormous one.
        var from=0
        while(from<joined.length){
            var to=(from+MAX_BLOCK).coerceAtMost(joined.length)
            if(to<joined.length){
                val space=joined.lastIndexOf(' ',to)
                if(space>from+MAX_BLOCK/2)to=space+1 else if(Character.isHighSurrogate(joined[to-1]))to--
            }
            val span=blockEnd-blockStart
            blocks+=ReadingBlock(joined.substring(from,to),blockStart+(span.toLong()*from/joined.length).toInt(),
                blockStart+(span.toLong()*to/joined.length).toInt(),verse,heading)
            from=to
        }
        lines.clear()
    }
    while(position<=text.length){
        val newline=text.indexOf('\n',position).let{if(it<0)text.length else it}
        val line=text.substring(position,newline).removeSuffix("\r").removePrefix("\uFEFF")
        if(line.isBlank())flush() else {
            if(lines.isEmpty())blockStart=position
            lines+=line;blockEnd=newline
        }
        if(newline>=text.length)break
        position=newline+1
    }
    flush()
    return blocks
}
private const val MAX_BLOCK=2400

internal fun readingBlockAt(blocks:List<ReadingBlock>,position:Int):Int {
    val found=blocks.binarySearchBy(position){it.start}
    return (if(found>=0)found else -found-2).coerceIn(0,(blocks.size-1).coerceAtLeast(0))
}
/** Offset of the line at the top of the window: the block, plus how much of its height has scrolled away. */
internal fun readingPosition(blocks:List<ReadingBlock>,index:Int,scrolled:Float):Int {
    val block=blocks.getOrNull(index)?:return 0
    return block.start+((block.end-block.start)*scrolled.coerceIn(0f,1f)).toInt()
}
internal fun readingProgress(position:Int,length:Int,atEnd:Boolean):Float =
    if(length<=0)0f else if(atEnd)1f else (position.toFloat()/length).coerceIn(0f,1f)

/** Gutenberg marks italics as _words_; an unmatched underscore stays as it was typed. */
internal fun readingItalics(text:String):AnnotatedString = buildAnnotatedString{
    var from=0
    Regex("(?<![\\p{L}\\p{N}_])_([^_\\n]{1,400})_(?![\\p{L}\\p{N}_])").findAll(text).forEach{match->
        append(text.substring(from,match.range.first))
        withStyle(SpanStyle(fontStyle=FontStyle.Italic)){append(match.groupValues[1])}
        from=match.range.last+1
    }
    append(text.substring(from))
}

/** Page colours of the reader. Glass follows the app theme; the other two are fixed for long reading. */
private enum class ReadingPage { GLASS,PAPER,NIGHT }

@OptIn(FlowPreview::class)
@Composable internal fun GutenbergReader(bookId:Int,title:String,author:String,text:String,blocks:List<ReadingBlock>,
    prefs:SharedPreferences,legacyPosition:Int,onBack:()->Unit) {
    var size by rememberSaveable{mutableIntStateOf(prefs.getInt("type-size",17).coerceIn(13,28))}
    var leading by rememberSaveable{mutableStateOf(prefs.getString("type-leading","Normal")?:"Normal")}
    var serif by rememberSaveable{mutableStateOf(prefs.getBoolean("type-serif",true))}
    var page by rememberSaveable{mutableStateOf(prefs.getString("page-tone",ReadingPage.GLASS.name)?:ReadingPage.GLASS.name)}
    var controls by rememberSaveable{mutableStateOf(false)}
    val tone=ReadingPage.entries.firstOrNull{it.name==page}?:ReadingPage.GLASS
    val ink=when(tone){ReadingPage.GLASS->AksaraUnifiedGlass.primary;ReadingPage.PAPER->Color(0xFF26211C);ReadingPage.NIGHT->Color(0xFFD9D5CE)}
    val background=when(tone){ReadingPage.GLASS->Color.Transparent;ReadingPage.PAPER->Color(0xFFF4EEE4);ReadingPage.NIGHT->Color(0xFF121212)}
    val saved=remember(bookId){prefs.getInt("position-$bookId",legacyPosition).coerceIn(0,text.length)}
    val list=rememberLazyListState(readingBlockAt(blocks,saved))
    var restored by remember(bookId){mutableStateOf(false)}
    var position by rememberSaveable(bookId){mutableIntStateOf(saved)}
    // The remembered place is a character, not a pixel: re-find it on opening and whenever the text is set again.
    LaunchedEffect(size,leading,serif){
        restored=false
        val target=position;val index=readingBlockAt(blocks,target)
        list.scrollToItem(index)
        val block=blocks.getOrNull(index)
        val height=list.layoutInfo.visibleItemsInfo.firstOrNull{it.index==index}?.size?:0
        if(block!=null&&block.end>block.start)list.scrollToItem(index,(height.toLong()*(target-block.start)/(block.end-block.start)).toInt().coerceAtLeast(0))
        restored=true
    }
    LaunchedEffect(bookId){
        snapshotFlow{
            val first=list.layoutInfo.visibleItemsInfo.firstOrNull{it.index==list.firstVisibleItemIndex}
            readingPosition(blocks,list.firstVisibleItemIndex,if(first==null||first.size<=0)0f else list.firstVisibleItemScrollOffset.toFloat()/first.size)
        }.distinctUntilChanged().collect{if(restored)position=it}
    }
    LaunchedEffect(bookId){snapshotFlow{position}.debounce(400).collect{prefs.edit().putInt("position-$bookId",it).apply()}}
    DisposableEffect(bookId){onDispose{prefs.edit().putInt("position-$bookId",position).apply()}}
    val context=LocalContext.current
    val listening=BookListener.book?.takeIf{it.id==bookId}
    val lit=listening?.pieces?.getOrNull(BookListener.piece)
    val layouts=remember(bookId){mutableMapOf<Int,TextLayoutResult>()}
    // The page goes with the voice as long as the sentence before was on it; a reader who scrolled away is left alone.
    val motion=my.aksara.nativeapp.core.design.aksaraMotionAllowed()
    var shown by remember(bookId){mutableStateOf<SpokenPiece?>(null)}
    LaunchedEffect(lit,restored){
        val now=lit?:run{shown=null;return@LaunchedEffect}
        if(!restored)return@LaunchedEffect
        fun top(piece:SpokenPiece):Int? {
            val item=list.layoutInfo.visibleItemsInfo.firstOrNull{it.index==piece.block}?:return null
            val layout=layouts[piece.block]?:return null
            return item.offset+layout.getLineTop(layout.getLineForOffset(piece.from.coerceIn(0,layout.layoutInput.text.length))).toInt()
        }
        val start=list.layoutInfo.viewportStartOffset;val end=list.layoutInfo.viewportEndOffset
        val before=shown;shown=now
        if(before!=null&&top(before)?.let{it in start-(end-start)/4..end}!=true)return@LaunchedEffect
        val at=top(now)
        if(at==null){if(motion)list.animateScrollToItem(now.block,-(end-start)/5) else list.scrollToItem(now.block,-(end-start)/5)}
        else if(at<start||at>start+(end-start)*3/5){val by=(at-start-(end-start)/5).toFloat();if(motion)list.animateScrollBy(by) else list.scrollBy(by)}
    }
    fun listen(){
        val visible=list.layoutInfo.visibleItemsInfo
        BookListener.start(context,bookId,title,author,blocks,position,blocks.getOrNull(visible.lastOrNull()?.index?:0)?.end?:position)
    }
    val atEnd by remember{derivedStateOf{!list.canScrollForward&&list.canScrollBackward}}
    val progress=readingProgress(position,text.length,atEnd)
    BackHandler(enabled=my.aksara.nativeapp.core.design.LocalFluidPage.current?.live!=false,onBack=onBack)
    Column(Modifier.fillMaxSize()){
        EditorialHeader(title,onBack,Modifier.padding(horizontal=8.dp)){
            if(listening==null)EditorialAction("headphones",uiLabel("Listen to this book","Dengar buku ini"),{listen()},enabled=BookListener.preparing==null)
            EditorialAction("type-size",uiLabel("Reading settings","Tetapan bacaan"),{controls=!controls},active=controls)
        }
        if(controls)Column(Modifier.fillMaxWidth().padding(horizontal=16.dp,vertical=6.dp).widthIn(max=560.dp).align(Alignment.CenterHorizontally),verticalArrangement=Arrangement.spacedBy(8.dp)){
            Row(verticalAlignment=Alignment.CenterVertically){
                AksaraText(uiLabel("Type size","Saiz huruf"),Modifier.weight(1f),size=13f,weight=550)
                EditorialAction("remove",uiLabel("Smaller type","Kecilkan huruf"),{size=(size-1).coerceAtLeast(13);prefs.edit().putInt("type-size",size).apply()},enabled=size>13)
                AksaraText("$size",Modifier.widthIn(min=30.dp),size=13f,textAlign=androidx.compose.ui.text.style.TextAlign.Center,tabularNums=true)
                EditorialAction("add",uiLabel("Larger type","Besarkan huruf"),{size=(size+1).coerceAtMost(28);prefs.edit().putInt("type-size",size).apply()},enabled=size<28)
            }
            EditorialChoice(listOf("Compact" to uiLabel("Compact","Rapat"),"Normal" to uiLabel("Normal","Biasa"),"Relaxed" to uiLabel("Relaxed","Lapang")),leading){leading=it;prefs.edit().putString("type-leading",it).apply()}
            EditorialChoice(listOf("Serif" to "Serif","Sans" to "Sans"),if(serif)"Serif" else "Sans"){serif=it=="Serif";prefs.edit().putBoolean("type-serif",serif).apply()}
            EditorialChoice(listOf(ReadingPage.GLASS.name to uiLabel("Glass","Kaca"),ReadingPage.PAPER.name to uiLabel("Paper","Kertas"),ReadingPage.NIGHT.name to uiLabel("Night","Malam")),tone.name){chosen->
                page=chosen;prefs.edit().putString("page-tone",page).apply()
            }
        }
        val line=size*when(leading){"Compact"->1.4f;"Relaxed"->1.85f;else->1.62f}
        val family=if(serif)FontFamily.Serif else FluidityTypography.body
        val body=aksaraResolvedTextStyle(size.toFloat(),line,400,ink,family=family).copy(color=if(tone==ReadingPage.GLASS)uiTextColor(ink) else ink)
        // About 66 characters per line, whatever the window: the measure follows the type size, not the screen.
        val measure=(size*31*androidx.compose.ui.platform.LocalDensity.current.fontScale).dp
        SelectionContainer(Modifier.weight(1f).fillMaxWidth().padding(horizontal=if(tone==ReadingPage.GLASS)0.dp else 8.dp).clip(RoundedCornerShape(18.dp)).background(background)){
            LazyColumn(Modifier.fillMaxSize(),state=list,contentPadding=PaddingValues(horizontal=20.dp,vertical=18.dp),horizontalAlignment=Alignment.CenterHorizontally){
                itemsIndexed(blocks,key={index,_->index}){index,block->
                    // Keep layouts only for composed LazyColumn items (including its small prefetch window).
                    // Voice navigation already checks visible items, so off-screen layouts are never needed.
                    DisposableEffect(bookId,layouts,index){onDispose{layouts.remove(index)}}
                    val sentence=lit?.takeIf{it.block==index}
                    val content=remember(block){readingItalics(block.text)}
                    // Watches a tap without taking it, so that selecting text stays as it is.
                    val jump=if(listening==null)Modifier else Modifier.pointerInput(listening,index){awaitEachGesture{
                        val down=awaitFirstDown(requireUnconsumed=false)
                        val up=waitForUpOrCancellation()?:return@awaitEachGesture
                        if(up.uptimeMillis-down.uptimeMillis>300)return@awaitEachGesture
                        val offset=layouts[index]?.getOffsetForPosition(up.position)?:return@awaitEachGesture
                        listening.pieces.indexOfFirst{it.block==index&&offset<it.to}.takeIf{it>=0}?.let(BookListener::moveTo)
                    }}
                    BasicText(content,onTextLayout={layouts[index]=it},modifier=Modifier.widthIn(max=measure).fillMaxWidth().padding(top=if(block.heading)(size*1.4f).dp else 0.dp,bottom=(size*.8f).dp).then(jump).spokenLight(sentence?.let{it.from until it.to},ink){layouts[index]},
                        style=if(block.heading)body.copy(fontSize=body.fontSize*1.18f,lineHeight=body.lineHeight*1.12f,fontWeight=androidx.compose.ui.text.font.FontWeight.SemiBold) else body)
                }
            }
        }
        if(listening!=null)BookListenBar(Modifier.align(Alignment.CenterHorizontally))
        BookListener.error?.let{AksaraText(uiLabel("This phone's voice could not read the book. Check Text-to-speech in Android settings.","Suara telefon ini tidak dapat membaca buku. Semak Teks ke pertuturan dalam tetapan Android."),Modifier.padding(horizontal=18.dp),size=12f,color=AksaraUnifiedGlass.secondary)}
        Row(Modifier.fillMaxWidth().padding(horizontal=18.dp,vertical=10.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)){
            if(author.isNotBlank())AksaraText(author,Modifier.weight(1f),size=11f,color=AksaraUnifiedGlass.secondary,maxLines=1,overflow=androidx.compose.ui.text.style.TextOverflow.Ellipsis)
            EditorialProgress(progress,Modifier.weight(1f))
            AksaraText("${(progress*100).toInt()}%",size=11f,color=AksaraUnifiedGlass.secondary,tabularNums=true)
        }
    }
}

/** The book's controls: a sentence back, pause, a sentence on, then speed, the sleep timer and stop. */
@Composable internal fun BookListenBar(modifier:Modifier=Modifier){
    val context=LocalContext.current
    AksaraGlassSurface(modifier.padding(horizontal=16.dp,vertical=6.dp).widthIn(max=420.dp).fillMaxWidth().semantics{testTag="book-listen-bar"},radius=26.dp,role=LiquidGlassRole.Floating,border=Color.Transparent,physics=false){
        Column(Modifier.fillMaxWidth().padding(horizontal=12.dp,vertical=8.dp),horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(6.dp)){
            Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(26.dp)){
                EditorialAction("media-previous",uiLabel("Previous sentence","Ayat sebelumnya"),{BookListener.skip(-1)})
                EditorialAction(if(BookListener.paused)"play" else "pause",if(BookListener.paused)uiLabel("Continue","Sambung") else uiLabel("Pause","Jeda"),{BookListener.pauseOrResume(context)},active=true)
                EditorialAction("media-next",uiLabel("Next sentence","Ayat seterusnya"),{BookListener.skip(1)})
            }
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)){
                AksaraButton(ListenSpeed.label(ListenSpeed.of(context)),{BookListener.nextSpeed(context)},Modifier.weight(1f),icon="gauge",height=40.dp,size=13f)
                AksaraButton(if(BookListener.sleepMinutes==0)uiLabel("Sleep","Tidur") else uiLabel("${BookListener.sleepMinutes} min","${BookListener.sleepMinutes} min"),{
                    val choices=BookListener.sleepChoices
                    BookListener.sleep(choices[(choices.indexOf(BookListener.sleepMinutes)+1)%choices.size])
                },Modifier.weight(1f),icon="moon",height=40.dp,size=13f)
                EditorialEnd("stop",uiLabel("Stop","Henti"),{BookListener.stop()})
            }
        }
    }
}
