package my.aksara.nativeapp.feature.writing

import android.view.inputmethod.InputMethodManager
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.LocalTextSelectionColors
import androidx.compose.foundation.text.selection.TextSelectionColors
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import my.aksara.nativeapp.core.design.*
import my.aksara.nativeapp.feature.library.EditorialAction
import my.aksara.nativeapp.feature.library.EditorialHeader

/**
 * The machine. The sheet fills the space above the platen and is written from its top; once the line being typed
 * reaches the platen it stays there and the paper is fed up behind it. The type guide follows the caret. All of it
 * follows the real text layout.
 */
@Composable internal fun TypewriterEditor(model:WritingViewModel,document:WritingDocument,untitled:String,onBack:()->Unit,onRename:()->Unit,onExport:(()->Unit)?,footer:(@Composable ()->Unit)?=null) {
    val context=LocalContext.current;val view=LocalView.current;val density=LocalDensity.current
    val motion=aksaraMotionAllowed()
    val machine=remember{TypewriterSound(context)}
    DisposableEffect(machine){onDispose{machine.release()}}
    LaunchedEffect(machine,model.sound){if(model.sound)machine.prepare()}
    var styling by rememberSaveable{mutableStateOf(false)}
    val style=writingStyle(document)
    val lineHeight=with(density){style.lineHeight.toPx()}
    var layout by remember(document.id,model.sheet){mutableStateOf<TextLayoutResult?>(null)}
    val scroll=rememberScrollState()
    val carriage=remember{Animatable(.5f)}
    val strike=remember{Animatable(0f)}
    val bell=remember(document.id,model.sheet){MarginBell()}
    val focus=remember{FocusRequester()}
    LaunchedEffect(document.id){if(model.words==0&&model.field.text.isEmpty())focus.requestFocus()}
    val field=model.field
    val caret=layout?.let{result->
        if(result.layoutInput.text.text!=field.text)null
        else result.getLineForOffset(field.selection.end) to result.getCursorRect(field.selection.end)
    }
    val line=caret?.first
    val caretX=caret?.second?.left
    val width=layout?.size?.width?.toFloat()?.coerceAtLeast(1f)
    LaunchedEffect(caretX,width,motion){
        val target=if(caretX==null||width==null)return@LaunchedEffect else (caretX/width).coerceIn(0f,1f)
        if(motion)carriage.animateTo(target,spring(dampingRatio=.8f,stiffness=700f)) else carriage.snapTo(target)
    }
    // One event per key: its sound and pulse, then the bell or an automatic return once the line has been laid out.
    var heard by remember(document.id){mutableIntStateOf(model.lastKey.first)}
    LaunchedEffect(model.lastKey){
        val (number,key)=model.lastKey
        if(number==heard)return@LaunchedEffect
        heard=number
        if(model.sound)machine.key(key)
        if(model.haptics)AksaraHaptics.play(view,if(key==TypeKey.RETURN)AksaraHapticEvent.CONFIRM else AksaraHapticEvent.SLIDER_TICK)
        if(motion&&key==TypeKey.KEY){strike.snapTo(1f);strike.animateTo(0f,tween(110))}
    }
    var lineSeen by remember(document.id,model.sheet){mutableIntStateOf(-1)}
    var keySeen by remember(document.id,model.sheet){mutableIntStateOf(model.lastKey.first)}
    val zone=with(density){(document.size*4.6f).dp.toPx()}
    LaunchedEffect(line,caretX,model.lastKey){
        if(line==null||caretX==null||width==null)return@LaunchedEffect
        val typed=model.lastKey.first!=keySeen&&model.lastKey.second in setOf(TypeKey.KEY,TypeKey.SPACE)
        if(typed&&model.sound){
            if(lineSeen>=0&&line>lineSeen)machine.play(MachineSound.RETURN)
        }
        if(bell.reached(line,caretX,width,zone,typed)&&model.sound)machine.play(MachineSound.BELL)
        keySeen=model.lastKey.first;lineSeen=line
    }
    fun composes()=composesCharacters(context.getSystemService(InputMethodManager::class.java)?.currentInputMethodSubtype?.languageTag)
    BoxWithConstraints(Modifier.fillMaxSize()){val surface=maxHeight;Column(Modifier.fillMaxSize()){
        EditorialHeader(document.title.ifBlank{untitled},onBack,Modifier.padding(horizontal=8.dp)){
            EditorialAction("pencil",uiLabel("Rename","Namakan semula"),onRename)
            if(onExport!=null)EditorialAction("share",uiLabel("Share and export","Kongsi dan eksport"),onExport)
        }
        Row(Modifier.fillMaxWidth().padding(horizontal=20.dp).padding(bottom=6.dp),horizontalArrangement=Arrangement.spacedBy(12.dp)){
            AksaraText("${model.words} "+uiLabel(if(model.words==1)"word" else "words","perkataan"),Modifier.weight(1f),size=12f,line=16f,color=AksaraUnifiedGlass.secondary,tabularNums=true)
            AksaraText(when(model.saveState){SaveState.SAVED->uiLabel("Saved","Disimpan");SaveState.PENDING->uiLabel("Saving…","Menyimpan…");SaveState.FAILED->uiLabel("Not saved","Belum disimpan")},
                size=12f,line=16f,color=if(model.saveState==SaveState.FAILED)AksaraSemanticColour.error else AksaraUnifiedGlass.secondary)
        }
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth().clipToBounds()){
            val bed=maxHeight
            val viewport=with(density){bed.toPx()}
            val platen=26.dp
            val platenPx=with(density){platen.toPx()}
            val lineDp=with(density){lineHeight.toDp()}
            // The lowest place for the line being typed: just above the platen.
            val anchor=(maxHeight-platen-lineDp-10.dp).coerceAtLeast(0.dp)
            val head=minOf(30.dp,anchor)
            val headPx=with(density){head.toPx()};val anchorPx=with(density){anchor.toPx()}
            // Also when the keyboard changes the height, and when typing goes on after the sheet was scrolled by hand.
            LaunchedEffect(line,lineHeight,anchorPx,document.id,model.sheet,model.lastKey){
                val top=layout?.takeIf{line!=null&&line<it.lineCount}?.getLineTop(line!!)?:return@LaunchedEffect
                val target=(headPx+top-anchorPx).toInt().coerceAtLeast(0)
                // Opening a sheet places it at once; typing feeds it.
                if(motion&&model.lastKey.second!=TypeKey.NONE)scroll.animateScrollTo(target,spring(dampingRatio=.86f,stiffness=420f)) else scroll.scrollTo(target)
            }
            val margin=(maxWidth*.085f).coerceIn(18.dp,54.dp)
            val paperWidth=minOf(maxWidth-24.dp,720.dp)
            val travel=with(density){minOf(46.dp,maxWidth*.09f).toPx()}*(if(motion)1f else 0f)
            val typebar=rememberTextMeasurer()
            val struck=model.document?.sheets?.getOrNull(model.sheet)?.strikes.orEmpty()
            val cross=remember(style){typebar.measure("x",style)}
            @OptIn(ExperimentalFoundationApi::class)
            CompositionLocalProvider(LocalBringIntoViewSpec provides PlatenHoldsTheLine)
            {Box(Modifier.fillMaxSize().verticalScroll(scroll).pointerInput(Unit){detectTapGestures{focus.requestFocus()}},contentAlignment=Alignment.TopCenter){
                Box(Modifier.width(paperWidth).heightIn(min=bed)
                    .clip(RoundedCornerShape(topStart=5.dp,topEnd=5.dp)).drawBehind{drawPaper(document.paper,lineHeight,headPx+lineHeight*.98f)}
                    .padding(start=margin,end=margin,top=head,bottom=bed-anchor)){
                    val selection=TextSelectionColors(style.color,style.color.copy(alpha=.24f))
                    CompositionLocalProvider(LocalTextSelectionColors provides selection){
                        BasicTextField(field,{model.edit(it,composes())},Modifier.fillMaxWidth().focusRequester(focus).drawWithContent{
                            drawContent()
                            val result=layout
                            if(struck.isNotEmpty()&&result!=null&&result.layoutInput.text.text==field.text)drawStrikes(result,struck,cross)
                        },textStyle=style,cursorBrush=SolidColor(style.color),onTextLayout={layout=it},
                            // A typewriter has no autocorrection; it would strike whole words on its own.
                            keyboardOptions=KeyboardOptions(capitalization=KeyboardCapitalization.Sentences,autoCorrectEnabled=!model.noBackspace),
                            decorationBox={inner->Box{
                                if(field.text.isEmpty())androidx.compose.foundation.text.BasicText(uiLabel("Start typing","Mula menaip"),style=style.copy(color=style.color.copy(alpha=.42f)))
                                inner()
                            }})
                    }
                }
            }}
            // The platen, its paper bail and the typebar are drawn over the paper and never take a touch.
            val ink=style.color
            Canvas(Modifier.fillMaxSize().clearAndSetSemantics{}){
                val left=(size.width-paperWidth.toPx())/2f+margin.toPx();val inner=paperWidth.toPx()-margin.toPx()*2f
                val x=left+inner*carriage.value
                val baseline=line?.let{headPx+(layout?.takeIf{result->it<result.lineCount}?.getLineTop(it)?:0f)-scroll.value+lineHeight}?:anchorPx+lineHeight
                // The typebar only reaches a line that lies against the platen.
                val struckNow=if(baseline>anchorPx)strike.value else 0f
                drawPlaten(viewport-platenPx,platenPx,x,baseline,struckNow,ink,(carriage.value-.5f)*travel*2f)
            }
        }
        if(styling)StylePanel(model,document,(surface*.38f).coerceIn(96.dp,300.dp))
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal=10.dp,vertical=4.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(2.dp)){
            EditorialAction("palette",uiLabel("Paper, ink and type","Kertas, dakwat dan huruf"),{styling=!styling},active=styling)
            EditorialAction("strike-over",if(model.noBackspace)uiLabel("Strike-over on: backspace strikes, never erases","Tindih huruf aktif: undur menindih, tidak memadam") else uiLabel("Strike-over off","Tindih huruf dimatikan"),{model.chooseNoBackspace(!model.noBackspace)},active=model.noBackspace)
            EditorialAction("volume",if(model.sound)uiLabel("Machine sounds on","Bunyi mesin aktif") else uiLabel("Machine sounds off","Bunyi mesin dimatikan"),{model.chooseSound(!model.sound)},active=model.sound)
            EditorialAction("haptic",if(model.haptics)uiLabel("Key vibration on","Getaran kekunci aktif") else uiLabel("Key vibration off","Getaran kekunci dimatikan"),{model.chooseHaptics(!model.haptics)},active=model.haptics)
            Spacer(Modifier.width(8.dp))
            EditorialAction("arrow-left",uiLabel("Previous sheet","Helaian sebelum"),{model.turnTo(model.sheet-1)},enabled=model.sheet>0)
            AksaraText("${model.sheet+1} / ${document.sheets.size}",Modifier.widthIn(min=40.dp).semantics{contentDescription="${model.sheet+1} / ${document.sheets.size}"},size=12f,line=16f,textAlign=androidx.compose.ui.text.style.TextAlign.Center,tabularNums=true)
            EditorialAction("forward",uiLabel("Next sheet","Helaian seterusnya"),{model.turnTo(model.sheet+1)},enabled=model.sheet<document.sheets.lastIndex)
            EditorialAction("sheet-new",uiLabel("New sheet after this one","Helaian baharu selepas ini"),{model.insertSheet()})
            if(document.sheets.size>1&&field.text.isEmpty())EditorialAction("trash",uiLabel("Remove this empty sheet","Buang helaian kosong ini"),{model.removeEmptySheet()})
        }
        // The keyboard needs the room; what comes after writing waits until it is closed.
        @OptIn(ExperimentalLayoutApi::class)
        if(footer!=null&&!WindowInsets.isImeVisible)footer()
    }}
}

/** The feed alone decides where the paper stands; the text field's own scrolling would compete with it. */
@OptIn(ExperimentalFoundationApi::class)
private object PlatenHoldsTheLine:BringIntoViewSpec {
    override fun calculateScrollDistance(offset:Float,size:Float,containerSize:Float)=0f
}

/** Struck letters get an x in the same ribbon, only on the lines being drawn. */
private fun DrawScope.drawStrikes(layout:TextLayoutResult,strikes:List<Strike>,cross:TextLayoutResult) {
    val length=layout.layoutInput.text.length
    for(strike in strikes)for(i in strike.start until minOf(strike.end,length)){
        val box=layout.getBoundingBox(i)
        if(box.width<=0f)continue
        val line=layout.getLineForOffset(i)
        drawText(cross,topLeft=Offset(box.center.x-cross.size.width/2f,layout.getLineBaseline(line)-cross.firstBaseline))
    }
}

private fun DrawScope.drawPlaten(top:Float,height:Float,x:Float,baseline:Float,strike:Float,ink:Color,shift:Float) {
    val body=Color(0xFF24262A);val w=size.width
    // Typebar: rises from under the platen to the printing point and falls back.
    if(strike>.01f){
        val tip=baseline-height*.1f
        val bar=Path().apply{moveTo(x-height*.16f,top+height*.4f);lineTo(x+height*.16f,top+height*.4f);lineTo(x+height*.1f,tip);lineTo(x-height*.1f,tip);close()}
        drawPath(bar,ink.copy(alpha=.34f*strike))
    }
    drawRect(Brush.verticalGradient(listOf(Color.Transparent,Color.Black.copy(alpha=.26f)),top-height*.36f,top),Offset(0f,top-height*.36f),Size(w,height*.36f))
    drawRoundRect(Brush.verticalGradient(listOf(Color(0xFF4A4D53),body,Color(0xFF131417)),top,top+height),Offset(height*.5f,top),Size(w-height,height),CornerRadius(height*.3f))
    // The knurled ends move with the carriage, so a return is visible even on an empty line.
    for(side in intArrayOf(0,1)){
        val knobX=if(side==0)height*.05f else w-height*.85f
        drawRoundRect(Color(0xFF35383D),Offset(knobX,top-height*.06f),Size(height*.8f,height*1.12f),CornerRadius(height*.18f))
        for(i in 0..3){
            val y=top+height*(((.16f+i*.25f+shift/height*.12f)%1f+1f)%1f)
            drawLine(Color.Black.copy(alpha=.4f),Offset(knobX+height*.1f,y),Offset(knobX+height*.7f,y),height*.04f)
        }
    }
    // Type guide: two low posts either side of the printing point.
    for(side in intArrayOf(-1,1))drawRoundRect(Color(0xFF8C9096),Offset(x+side*height*.42f-height*.06f,top-height*.34f),Size(height*.12f,height*.62f),CornerRadius(height*.06f))
    drawRoundRect(Color(0xFF8C9096),Offset(x-height*.62f,top+height*.2f),Size(height*1.24f,height*.18f),CornerRadius(height*.09f))
}

@Composable private fun StylePanel(model:WritingViewModel,document:WritingDocument,limit:androidx.compose.ui.unit.Dp) {
    @Composable fun row(label:String,content:@Composable RowScope.()->Unit){
        Column(verticalArrangement=Arrangement.spacedBy(5.dp)){
            AksaraText(label,Modifier.padding(horizontal=16.dp),size=12f,line=16f,weight=600,color=AksaraUnifiedGlass.secondary)
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal=14.dp).selectableGroup(),horizontalArrangement=Arrangement.spacedBy(8.dp),verticalAlignment=Alignment.CenterVertically,content=content)
        }
    }
    @Composable fun choice(label:String,selected:Boolean,onClick:()->Unit,sample:@Composable BoxScope.()->Unit){
        Column(Modifier.aksaraMotionClick(selected=selected,onClick=onClick).padding(2.dp),horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(3.dp)){
            Box(Modifier.size(48.dp).clip(RoundedCornerShape(13.dp)).background(AksaraUnifiedGlass.primary.copy(alpha=if(selected).18f else .05f)),contentAlignment=Alignment.Center,content=sample)
            AksaraText(label,size=11f,line=14f,weight=if(selected)650 else 450,maxLines=1,overflow=TextOverflow.Ellipsis)
        }
    }
        // On a short window the panel scrolls instead of pushing the current line off the machine.
        Column(Modifier.fillMaxWidth().heightIn(max=limit).verticalScroll(rememberScrollState()).padding(vertical=6.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){
            row(uiLabel("Paper","Kertas")){PaperStyle.entries.forEach{paper->
                choice(uiLabel(paper.english,paper.malay),document.paper==paper,{model.restyle(paper=paper)}){Canvas(Modifier.size(28.dp,36.dp).clip(RoundedCornerShape(3.dp))){drawPaper(paper,7.dp.toPx(),7.dp.toPx())}}
            }}
            row(uiLabel("Ink","Dakwat")){InkStyle.entries.forEach{ink->
                choice(uiLabel(ink.english,ink.malay),document.ink==ink,{model.restyle(ink=ink)}){
                    Box(Modifier.size(32.dp).clip(CircleShape).background(Color(document.paper.paper)),contentAlignment=Alignment.Center){Box(Modifier.size(18.dp).clip(CircleShape).background(Color(if(document.paper.dark)ink.onDark else ink.ink)))}
                }
            }}
            row(uiLabel("Typeface","Muka taip")){TypeFace.entries.forEach{face->
                choice(face.label,document.face==face,{model.restyle(face=face)}){AksaraText("Aa",size=19f,line=25f,family=writingFamily(face))}
            }}
            Row(Modifier.padding(horizontal=16.dp),verticalAlignment=Alignment.CenterVertically){
                AksaraText(uiLabel("Type size","Saiz huruf"),Modifier.weight(1f),size=13f,line=18f,weight=550)
                EditorialAction("remove",uiLabel("Smaller type","Kecilkan huruf"),{model.restyle(size=document.size-1)},enabled=document.size>12)
                AksaraText("${document.size}",Modifier.widthIn(min=30.dp),size=13f,textAlign=androidx.compose.ui.text.style.TextAlign.Center,tabularNums=true)
                EditorialAction("add",uiLabel("Larger type","Besarkan huruf"),{model.restyle(size=document.size+1)},enabled=document.size<30)
            }
        }
}
