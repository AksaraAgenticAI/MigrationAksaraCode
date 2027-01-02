package my.aksara.nativeapp.feature.puzzles

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.systemGestureExclusion
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.min
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import my.aksara.nativeapp.core.design.*
import my.aksara.nativeapp.feature.chat.AksaraGlassModal
import my.aksara.nativeapp.feature.library.EditorialAction
import my.aksara.nativeapp.feature.library.EditorialHeader
import my.aksara.nativeapp.feature.library.EditorialProgress
import my.aksara.nativeapp.feature.library.EditorialSection

/** Practice boards with one rule each, in the order they are learned. Aksara's own, not from the packaged set. */
internal val puzzleLessons=listOf(
    PuzzleLevel("lesson-1","lesson","1",listOf("____","___3","____")),
    PuzzleLevel("lesson-2","lesson","2",listOf("3___","2___")),
    PuzzleLevel("lesson-3","lesson","3",listOf("_.__","____","_3__")),
    PuzzleLevel("lesson-4","lesson","4",listOf("____",".3._","____")),
    PuzzleLevel("lesson-5","lesson","5",listOf("3_._","___2","_._.","_2__"))
)
@Composable private fun lessonText(index:Int)=when(index){
    0->uiLabel("Drag the 3 to the left until its line has three cells.","Seret 3 ke kiri sampai garisnya ada tiga petak.")
    1->uiLabel("Each line must be exactly as long as its number.","Setiap garis mesti sama panjang dengan nombornya.")
    2->uiLabel("Every dot must lie under a line. Lines can also go up or down.","Setiap titik mesti berada di bawah garis. Garis boleh juga ke atas atau ke bawah.")
    3->uiLabel("A line can grow on both sides of its number. Cover both dots.","Garis boleh memanjang di kedua-dua belah nombor. Tutup kedua-dua titik.")
    else->uiLabel("Now everything together. Lines never cross. Tap a number to take its line away.","Sekarang semuanya sekali. Garis tidak boleh bersilang. Tekan nombor untuk membuang garisnya.")
}
@Composable private fun sizeName(size:String)=when(size){
    "small"->uiLabel("Small","Kecil")
    "medium"->uiLabel("Medium","Sederhana")
    "large"->uiLabel("Large","Besar")
    else->uiLabel("Extraordinary","Luar biasa")
}
private const val LESSON="lesson"

@Composable internal fun OrdinaryPuzzles(onClose:()->Unit) {
    val context=LocalContext.current.applicationContext
    val progress=remember(context){PuzzleProgress(context)}
    val levels by produceState<List<PuzzleLevel>?>(null,context){
        value=try{withContext(Dispatchers.IO){PuzzleLibrary.levels(context)}}catch(e:CancellationException){throw e}catch(_:Exception){emptyList()}
    }
    var solved by remember{mutableStateOf(progress.solved())}
    var playing by rememberSaveable{mutableStateOf<String?>(null)}
    fun back(){if(playing!=null)playing=null else onClose()}
    AksaraGlassModal(onClose={back()},preferredHeight=Dp.Unspecified,border=Color.Transparent,expanded=true){
        BackHandler(enabled=playing!=null&&LocalFluidPage.current?.live!=false){back()}
        val size=playing
        val set=remember(levels,size){levels?.filter{it.size==size}}
        when{
            size==LESSON->PuzzleLessons({back()}){playing=PuzzleLibrary.sizes.first()}
            size!=null&&!set.isNullOrEmpty()->PuzzleGame(size,set,progress,solved,{back()}){progress.finish(it);solved=solved+it}
            else->PuzzleHome(levels,solved,progress,onBack={onClose()}){playing=it}
        }
    }
}

@Composable private fun PuzzleHome(levels:List<PuzzleLevel>?,solved:Set<String>,progress:PuzzleProgress,onBack:()->Unit,onPlay:(String)->Unit) {
    Column(Modifier.fillMaxSize()){
        EditorialHeader("Ordinary Puzzles",onBack,Modifier.padding(horizontal=8.dp),closeModal=true)
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(start=16.dp,end=16.dp,bottom=24.dp),verticalArrangement=Arrangement.spacedBy(12.dp)){
            AksaraText(uiLabel("Draw a line from every number, as long as the number says. Cover every dot, and let no lines cross.",
                "Lukis garis dari setiap nombor, sepanjang nombor itu. Tutup setiap titik, dan jangan biar garis bersilang."),
                size=14f,line=21f,color=AksaraUnifiedGlass.secondary)
            PuzzleRow(uiLabel("How to play","Cara bermain"),uiLabel("Five short practice boards","Lima papan latihan pendek"),null,"puzzle-lessons"){onPlay(LESSON)}
            EditorialSection(uiLabel("Choose a size","Pilih saiz"),Modifier.padding(top=8.dp))
            when{
                levels==null->AksaraText(uiLabel("Loading…","Memuatkan…"),size=13f,color=AksaraUnifiedGlass.secondary)
                levels.isEmpty()->AksaraText(uiLabel("The puzzles could not be read.","Puzzle tidak dapat dibaca."),size=13f,color=AksaraUnifiedGlass.secondary)
                else->PuzzleLibrary.sizes.forEach{size->
                    val set=remember(levels,size){levels.filter{it.size==size}}
                    val done=set.count{it.id in solved}
                    val open=remember(set,solved){progress.open(size,set)?.takeIf{it.moves.isNotEmpty()&&!it.solved}!=null}
                    PuzzleRow(sizeName(size),uiLabel("$done of ${set.size} solved","$done daripada ${set.size} selesai")+
                        if(open)uiLabel(" · continue"," · sambung") else "",done.toFloat()/set.size.coerceAtLeast(1),"puzzle-size-$size"){onPlay(size)}
                }
            }
            AksaraText(uiLabel("Based on Ordinary Puzzles by Matteo Mazzarolo (MIT). Works without Internet; progress is kept on this phone and in your backups.",
                "Berdasarkan Ordinary Puzzles oleh Matteo Mazzarolo (MIT). Boleh dimain tanpa Internet; kemajuan disimpan dalam telefon ini dan dalam backup anda."),
                Modifier.padding(top=8.dp),size=11.5f,line=17f,color=AksaraUnifiedGlass.secondary)
        }
    }
}

@Composable private fun PuzzleRow(title:String,detail:String,fraction:Float?,tag:String,onClick:()->Unit) {
    AksaraGlassSurface(Modifier.fillMaxWidth().aksaraBouncyClick(onClick=onClick).testTag(tag),radius=20.dp,role=LiquidGlassRole.Row,border=Color.Transparent){
        Column(Modifier.fillMaxWidth().padding(horizontal=18.dp,vertical=14.dp),verticalArrangement=Arrangement.spacedBy(4.dp)){
            AksaraText(title,size=16f,line=22f,weight=650,color=AksaraUnifiedGlass.primary)
            AksaraText(detail,size=12.5f,line=18f,color=AksaraUnifiedGlass.secondary)
            if(fraction!=null)EditorialProgress(fraction,Modifier.padding(top=6.dp))
        }
    }
}

@Composable private fun PuzzleLessons(onBack:()->Unit,onDone:()->Unit) {
    var index by rememberSaveable{mutableIntStateOf(0)}
    var board by remember(index){mutableStateOf(PuzzleBoard(puzzleLessons[index]))}
    PuzzleScreen(uiLabel("How to play","Cara bermain"),"${index+1} / ${puzzleLessons.size}",lessonText(index),board,{board=it},onBack,
        nextLabel=if(index<puzzleLessons.lastIndex)uiLabel("Next","Seterusnya") else uiLabel("Play","Main")){
        if(index<puzzleLessons.lastIndex)index++ else onDone()
    }
}

@Composable private fun PuzzleGame(size:String,levels:List<PuzzleLevel>,progress:PuzzleProgress,solved:Set<String>,onBack:()->Unit,onSolved:(String)->Unit) {
    fun fresh(current:String?)=PuzzleBoard(PuzzleLibrary.next(levels,solved,current)?:levels.first())
    var board by remember(size,levels){mutableStateOf(progress.open(size,levels)?.takeUnless{it.solved}?:fresh(null))}
    val number=remember(levels,board.level){levels.indexOf(board.level)+1}
    PuzzleScreen(sizeName(size),"$number / ${levels.size}",null,board,{next->
        board=next
        progress.keep(next)
        if(next.solved)onSolved(next.level.id)
    },onBack,uiLabel("Next puzzle","Puzzle seterusnya")){board=fresh(board.level.id);progress.keep(board)}
}

@Composable private fun PuzzleScreen(title:String,place:String,help:String?,board:PuzzleBoard,onBoard:(PuzzleBoard)->Unit,onBack:()->Unit,nextLabel:String,onNext:()->Unit) {
    val context=LocalContext.current
    val view=LocalView.current
    val solved=board.solved
    Column(Modifier.fillMaxSize()){
        EditorialHeader(title,onBack,Modifier.padding(horizontal=8.dp)){
            AksaraText(place,Modifier.padding(horizontal=6.dp),size=13f,color=AksaraUnifiedGlass.secondary,tabularNums=true)
            EditorialAction("undo",uiLabel("Undo","Undur"),{onBoard(board.undo())},enabled=board.moves.isNotEmpty()&&!solved)
        }
        if(help!=null)AksaraText(help,Modifier.fillMaxWidth().padding(horizontal=20.dp,vertical=8.dp),size=16f,line=23f,color=AksaraUnifiedGlass.primary)
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth().padding(16.dp),contentAlignment=Alignment.Center){
            val cell=minOf(maxWidth/board.level.width,maxHeight/board.level.height,72.dp)
            key(board.level.id){
                PuzzleGrid(board,cell,!solved){move->
                    val next=board.place(move)
                    if(next!=null&&next!==board){
                        if(next.solved){
                            AksaraHaptics.play(view,AksaraHapticEvent.CONFIRM)
                            AksaraFeedback.play(context,AksaraSound.COMPLETE)
                        }
                        onBoard(next)
                    }
                }
            }
        }
        Row(Modifier.fillMaxWidth().heightIn(min=76.dp).padding(start=16.dp,end=16.dp,bottom=20.dp),horizontalArrangement=Arrangement.spacedBy(10.dp),verticalAlignment=Alignment.CenterVertically){
            if(solved){
                AksaraText(uiLabel("Solved","Selesai"),Modifier.weight(1f),size=18f,line=24f,weight=650,color=AksaraUnifiedGlass.primary)
                AksaraButton(nextLabel,onNext,Modifier.testTag("puzzle-next"),size=14f,height=48.dp,contentColor=AksaraUnifiedGlass.primary)
            }else{
                AksaraButton(uiLabel("Start over","Mula semula"),{onBoard(PuzzleBoard(board.level))},Modifier.weight(1f),size=13f,height=48.dp,
                    enabled=board.moves.isNotEmpty(),contentColor=AksaraUnifiedGlass.primary)
                AksaraButton(uiLabel("Skip","Langkau"),onNext,Modifier.weight(1f),size=13f,height=48.dp,contentColor=AksaraUnifiedGlass.primary)
            }
        }
    }
}

/** The board. A finger takes hold of a number or its line and pulls it; the line shown while pulling is what a release keeps. */
@Composable private fun PuzzleGrid(board:PuzzleBoard,cell:Dp,enabled:Boolean,onMove:(PuzzleMove)->Unit) {
    val level=board.level
    val view=LocalView.current
    val current by rememberUpdatedState(board)
    val move by rememberUpdatedState(onMove)
    var pulled by remember{mutableStateOf<PuzzleMove?>(null)}
    val ink=AksaraUnifiedGlass.primary
    val onInk=if(ink.luminance()>.5f)Color(0xFF171717) else Color.White
    val done=level.numbers.indices.count(board::complete)
    val description=uiLabel("Puzzle board, $done of ${level.numbers.size} numbers complete","Papan puzzle, $done daripada ${level.numbers.size} nombor lengkap")
    Box(Modifier.size(cell*level.width,cell*level.height).testTag("puzzle-board").semantics{contentDescription=description}
        // A line that starts at the edge of the screen must not become the system's Back.
        .systemGestureExclusion()
        .pointerInput(level.id,enabled){
            if(!enabled)return@pointerInput
            val side=size.width/level.width.toFloat()
            fun at(position:Offset)=(position.y/side).toInt().coerceIn(0,level.height-1)*level.width+(position.x/side).toInt().coerceIn(0,level.width-1)
            awaitEachGesture{
                val down=awaitFirstDown(requireUnconsumed=false)
                val drag=PuzzleDrag.start(current,at(down.position))?:return@awaitEachGesture
                down.consume()
                var last=at(down.position)
                try{
                    while(true){
                        val change=awaitPointerEvent().changes.firstOrNull{it.id==down.id}?:return@awaitEachGesture
                        if(!change.pressed){change.consume();break}
                        change.consume()
                        val now=at(change.position)
                        if(now==last)continue
                        last=now
                        val before=drag.line
                        drag.to(now)
                        if(drag.line==before)continue
                        pulled=PuzzleMove(drag.number,drag.line)
                        AksaraHaptics.play(view,AksaraHapticEvent.SLIDER_TICK)
                        // The last line completes the puzzle as it arrives, without waiting for the release.
                        if(current.place(PuzzleMove(drag.number,drag.line))?.solved==true)break
                    }
                    move(drag.end())
                }finally{pulled=null}
            }
        }){
        Canvas(Modifier.matchParentSize()){
            val side=size.width/level.width
            val gap=side*.05f
            for(row in 0 until level.height)for(column in 0 until level.width)
                drawRoundRect(ink.copy(alpha=.07f),Offset(column*side+gap,row*side+gap),Size(side-2*gap,side-2*gap),CornerRadius(side*.2f))
            for(dot in level.dots)drawCircle(ink,side*.09f,Offset((dot%level.width+.5f)*side,(dot/level.width+.5f)*side))
        }
        level.numbers.forEachIndexed{number,origin->
            val line=pulled?.takeIf{it.number==number}?.line?:board.lines[number]
            val complete=line.length==level.value(origin)
            PuzzleStroke(level,origin,line,aksaraMotionColor(if(complete)ink.copy(alpha=.92f) else ink.copy(alpha=if(line.length>1).34f else .16f)),Modifier.matchParentSize())
            Box(Modifier.offset(cell*(origin%level.width),cell*(origin/level.width)).size(cell),contentAlignment=Alignment.Center){
                AksaraText(level.value(origin).toString(),size=min(cell.value*.42f,26f),line=min(cell.value*.52f,32f),weight=650,
                    color=aksaraMotionColor(if(complete)onInk else ink),textAlign=TextAlign.Center)
            }
        }
    }
}

/** One line. Its ends follow the finger on springs; with reduced motion they are simply there. */
@Composable private fun PuzzleStroke(level:PuzzleLevel,origin:Int,line:PuzzleLine,tone:Color,modifier:Modifier) {
    val motion=aksaraMotionAllowed()
    val before=remember(line.vertical){Animatable(0f)}
    val after=remember(line.vertical){Animatable(0f)}
    LaunchedEffect(before,line.before,motion){if(motion)before.animateTo(line.before.toFloat(),pull) else before.snapTo(line.before.toFloat())}
    LaunchedEffect(after,line.after,motion){if(motion)after.animateTo(line.after.toFloat(),pull) else after.snapTo(line.after.toFloat())}
    Canvas(modifier){
        val side=size.width/level.width
        val gap=side*.05f
        val x=(origin%level.width)*side+gap
        val y=(origin/level.width)*side+gap
        val start=before.value.coerceAtLeast(0f)*side
        val length=start+after.value.coerceAtLeast(0f)*side+side-2*gap
        drawRoundRect(tone,if(line.vertical)Offset(x,y-start) else Offset(x-start,y),
            if(line.vertical)Size(side-2*gap,length) else Size(length,side-2*gap),CornerRadius(side*.2f))
    }
}
private val pull=spring<Float>(dampingRatio=Spring.DampingRatioNoBouncy,stiffness=Spring.StiffnessMedium)
