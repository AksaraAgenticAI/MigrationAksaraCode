package my.aksara.nativeapp.feature.graph

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.withInfiniteAnimationFrameNanos
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.imageResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlinx.coroutines.isActive
import my.aksara.nativeapp.R
import my.aksara.nativeapp.core.design.*

/** The silk, and the stronger threads that tie what belongs together. Nothing in the web is told apart by a colour. */
internal class GraphThreads(val silk:Color,val tie:Color) {
    companion object {
        private val light=GraphThreads(Color(0xFF8F8578),Color(0xFF6F6458));private val dark=GraphThreads(Color(0xFF7F786F),Color(0xFFB0A596));private val glass=GraphThreads(Color(0xFF7A6F61),Color(0xFF564B3F))
        val now get()=if(AksaraThemeState.isLight)light else if(AksaraThemeState.darkGlassInk)glass else dark
    }
}

/** A graph on its web, and where the eye is over it. Places are in dp at zoom 1. */
internal class GraphView(val graph:Graph,val web:GraphWeb) {
    val paths by lazy(LazyThreadSafetyMode.NONE){GraphSilkPaths(web.silk)}
    /** Lives as long as the web does, so he goes on from where he was. */
    val bisik by lazy(LazyThreadSafetyMode.NONE){GraphBisik(web.silk)}
    var zoom by mutableFloatStateOf(1f);private set
    var eye by mutableStateOf(Offset.Zero);private set
    var spacing by mutableFloatStateOf(1f)
    /** The part of the canvas that nothing covers. */
    var room by mutableStateOf(Size.Zero)
    var density=1f
    private var before:Pair<Float,Offset>?=null
    private var fitted=1f
    var placed=false;private set

    fun world(node:Int)=Offset(web.x[node],web.y[node])*spacing
    fun screen(at:Offset)=(at-eye)*(zoom*density)+Offset(room.width/2,room.height/2)
    fun screen(node:Int)=screen(world(node))
    fun radius(node:Int)=max(graph.nodes[node].size*density*zoom,1.2f*density)
    fun turn(centre:Offset,pan:Offset,by:Float){
        val next=(zoom*by).coerceIn(.03f,6f)
        val middle=centre-Offset(room.width/2,room.height/2)
        // What is under the fingers stays under them.
        eye+=middle/(zoom*density)-middle/(next*density)-pan/(next*density)
        zoom=next
    }
    private fun frame(nodes:Iterable<Int>,most:Float):Pair<Float,Offset>? {
        var left=Float.MAX_VALUE;var top=Float.MAX_VALUE;var right=-Float.MAX_VALUE;var bottom=-Float.MAX_VALUE
        for(node in nodes){val at=world(node);val spot=web.spots[node];val size=graph.nodes[node].size
            left=min(left,at.x+min(-size,spot?.x?:0f));right=max(right,at.x+max(size,spot?.let{it.x+it.wide}?:0f))
            top=min(top,at.y+min(-size,spot?.y?:0f));bottom=max(bottom,at.y+max(size,spot?.let{it.y+it.tall}?:0f))}
        if(left>right||room.width<=0)return null
        val wide=(room.width/density-20).coerceAtLeast(40f);val tall=(room.height/density-26).coerceAtLeast(40f)
        return min(most,min(wide/max(right-left,1f),tall/max(bottom-top,1f))).coerceAtLeast(.03f) to Offset((left+right)/2,(top+bottom)/2)
    }
    private fun all(shown:GraphShown)=graph.nodes.indices.filter{shown.nodes[it]&&!graph.nodes[it].inner}
    fun place(shown:GraphShown){frame(all(shown),1.35f)?.let{zoom=it.first;eye=it.second;fitted=it.first;placed=true}}
    /** Nearer when all is in view, and back to all of it otherwise. */
    suspend fun nearer(at:Offset,shown:GraphShown,animated:Boolean){
        if(zoom<=fitted*1.05f){val middle=at-Offset(room.width/2,room.height/2);glide(zoom*2f to eye+middle/(zoom*density)/2f,animated)}
        else frame(all(shown),1.35f)?.let{fitted=it.first;glide(it,animated)}
    }
    suspend fun look(nodes:Iterable<Int>,animated:Boolean,most:Float=1.35f){frame(nodes,most)?.let{glide(it,animated)}}
    fun keep(){if(before==null)before=zoom to eye}
    suspend fun goBack(animated:Boolean){before?.let{before=null;glide(it,animated)}}
    private suspend fun glide(to:Pair<Float,Offset>,animated:Boolean){
        val z=zoom;val e=eye
        if(!animated){zoom=to.first;eye=to.second;return}
        animate(0f,1f,animationSpec=tween(420,easing=FastOutSlowInEasing)){part,_->
            zoom=z*Math.pow((to.first/z).toDouble(),part.toDouble()).toFloat();eye=e+(to.second-e)*part}
    }
    /** The node under a finger: the nearest that is shown, lit ones first. */
    fun at(point:Offset,shown:GraphShown,lit:BooleanArray?):Int? {
        fun nearest(ok:(Int)->Boolean)=graph.nodes.indices.filter{shown.nodes[it]&&!graph.nodes[it].inner&&ok(it)}
            .map{node->
                val spot=web.spots[node];val at=screen(node);val k=zoom*density
                val dot=(at-point).getDistance()-radius(node)
                // A name opens its node just as well.
                val on=spot!=null&&zoom>=LEAST&&point.x-at.x in spot.x*k..(spot.x+spot.wide)*k&&point.y-at.y in spot.y*k..(spot.y+spot.tall)*k
                node to if(on)min(dot,0f) else dot}.minByOrNull{it.second}?.takeIf{it.second<20*density}?.first
        return lit?.let{nearest{node->it[node]}}?:nearest{true}
    }
    companion object{
        /** Below this, names written in the web are too small to read, and only some are written, larger. */
        const val LEAST=.55f
    }
}

/** The whole silk as it is drawn. It is built once for each web. */
internal class GraphSilkPaths(silk:GraphSilk) {
    private val straight=Path();private val across=Path();private val inner=Path()
    init {
        repeat(silk.threads){thread->
            straight.moveTo(0f,0f);straight.lineTo(silk.endX(thread),silk.endY(thread));val next=silk.next(thread)
            repeat(silk.rings){ring->across.moveTo(silk.x(thread,ring),silk.y(thread,ring));across.quadraticTo(silk.bendX(thread,ring),silk.bendY(thread,ring),silk.x(next,ring),silk.y(next,ring))}
            // The small close weave in the middle.
            for(ring in 1..5){val far=ring*3.5f;inner.moveTo(cos(silk.turns[thread])*far,sin(silk.turns[thread])*far);inner.lineTo(cos(silk.turns[next])*far,sin(silk.turns[next])*far)}
        }
    }
    fun DrawScope.draw(colour:Color,rest:Float=1f){
        drawPath(straight,colour,.62f*rest,Stroke(.52f));drawPath(across,colour,.5f*rest,Stroke(.45f));drawPath(inner,colour,.3f*rest,Stroke(.35f))
    }
}
/** Bisik is a layer of his own, so that the web under him is not drawn again for each of his steps. */
@Composable private fun Living(bisik:GraphBisik,moving:Boolean,modifier:Modifier,place:DrawScope.(DrawScope.()->Unit)->Unit){
    val tie=GraphThreads.now.tie;val picture=ImageBitmap.imageResource(R.drawable.bisik_web);var frame by remember(bisik){mutableLongStateOf(0L)}
    LaunchedEffect(bisik,moving){
        if(!moving)return@LaunchedEffect
        var last=withInfiniteAnimationFrameNanos{it}
        while(isActive)withInfiniteAnimationFrameNanos{now->bisik.step((now-last)/1e9f);last=now;frame=now}
    }
    Canvas(modifier){
        frame
        place{
            if(bisik.thread>0f){val from=Offset(bisik.x,bisik.y-bisik.lift);drawLine(tie,from,from+(Offset(bisik.preyX,bisik.preyY)-from)*bisik.thread,.9f,StrokeCap.Round)}
            with(GraphBisik){draw(bisik,picture)}
        }
    }
}

private class Written(val name:TextLayoutResult,val lines:List<TextLayoutResult>)

/** [lit] are the nodes that matter now; the others fade. [marked] have a ring. */
@Composable internal fun GraphCanvas(view:GraphView,shown:GraphShown,lit:BooleanArray?,marked:List<Int>,path:List<Int>?,
    description:String,moving:Boolean,appear:()->Float,modifier:Modifier,onNearer:(Offset)->Unit,onTap:(Int?)->Unit){
    val graph=view.graph;val web=view.web;val threads=GraphThreads.now;val pictures=rememberGraphPictures(graph)
    val ink=AksaraUnifiedGlass.primary;val quiet=AksaraUnifiedGlass.secondary
    val density=LocalDensity.current
    val measure=rememberTextMeasurer(0)
    // The web is a drawing: its words grow with the zoom and not with the font size of the phone.
    val own=remember(density){Density(density.density,1f)}
    @Composable fun style(size:Float,tall:Float,weight:Int,colour:Color)=aksaraResolvedTextStyle(size,tall,weight,colour).copy(fontSize=size.sp,lineHeight=tall.sp)
    val strong=style(GraphType.NAME,GraphType.NAME_TALL,650,ink);val small=style(GraphType.INNER,GraphType.NAME_TALL,500,ink);val line=style(GraphType.LINE,GraphType.LINE_TALL,450,quiet)
    val texts=remember(graph,strong,line,density){HashMap<Int,Written>()}
    fun written(node:Int)=texts.getOrPut(node){val about=graph.nodes[node]
        Written(measure.measure(GraphType.short(about.label),if(web.strong[node])strong else small,maxLines=1,softWrap=false,density=own),
            about.lines.map{measure.measure(GraphType.short(it),line,maxLines=1,softWrap=false,density=own)})}
    val order=remember(view){graph.nodes.indices.filter{web.spots[it]!=null}.sortedByDescending{graph.nodes[it].size+(if(graph.nodes[it].kind==GraphKind.TOPIC)9 else 0)}}
    val tap by rememberUpdatedState(onTap);val nearer by rememberUpdatedState(onNearer);val nowShown by rememberUpdatedState(shown);val nowLit by rememberUpdatedState(lit)
    Canvas(modifier.onSizeChanged{view.density=density.density}.semantics{contentDescription=description;testTag="graph-canvas"}
        .pointerInput(view){detectTapGestures(onDoubleTap={nearer(it)}){tap(view.at(it,nowShown,nowLit))}}
        .pointerInput(view){detectTransformGestures{centre,pan,zoom,_->view.turn(centre,pan,zoom)}}
        .graphicsLayerFade(appear)){
        if(view.room.height<=0)return@Canvas
        val k=view.zoom*this.density;val centre=view.screen(Offset.Zero);val rest=if(lit==null)1f else .4f
        withTransform({translate(centre.x,centre.y);scale(k*view.spacing,k*view.spacing,Offset.Zero)}){with(view.paths){draw(threads.silk,rest)}}
        links(view,shown,lit,path,ink,threads.tie,centre)
        val edge=60.dp.toPx();val frame=Rect(-edge,-edge,size.width+edge,view.room.height+edge)
        val near=view.zoom>=GraphView.LEAST
        // Names near enough to read are written in the web itself. From further away only some are, each where there is room.
        val names=if(near)order.filter{shown.nodes[it]&&(lit==null||lit[it])&&view.screen(it).let{at->val spot=checkNotNull(web.spots[it]);at.x+(spot.x+spot.wide)*k>0&&at.x+spot.x*k<size.width&&at.y+(spot.y+spot.tall)*k>0&&at.y+spot.y*k<view.room.height}}
            else room(view,shown,lit,order,frame)
        val write=if(near)k/this.density else 1f
        // The silk stops short of every name, whatever lies behind the page.
        for(node in names)name(view,node,written(node),write,Color.Black,Color.Black,cut=true)
        for(node in graph.nodes.indices){
            if(!shown.nodes[node]||node==web.middle||graph.nodes[node].inner)continue
            val at=view.screen(node);if(!frame.contains(at))continue
            val about=graph.nodes[node];val alpha=if(lit==null||lit[node])1f else .16f;val radius=view.radius(node)
            picture(about,at,radius,ink,alpha,pictures,about.kind==GraphKind.CHAT)
            if(about.disputed)drawCircle(ink,radius+2.5.dp.toPx(),at,alpha,Stroke(1.1.dp.toPx(),pathEffect=PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(),2.dp.toPx()))))
        }
        marked.forEach{if(shown.nodes[it]&&it!=web.middle)drawCircle(ink,view.radius(it)+4.dp.toPx(),view.screen(it),style=Stroke(1.5.dp.toPx()))}
        for(node in names)name(view,node,written(node),write,ink,quiet,cut=false)
        fade(view.room.height)
    }
    Living(view.bisik,moving,modifier.graphicsLayerFade(appear)){draw->
        if(view.room.height>0){
            val centre=view.screen(Offset.Zero);val k=view.zoom*this.density
            withTransform({translate(centre.x,centre.y);scale(k*view.spacing,k*view.spacing,Offset.Zero)}){draw()}
            fade(view.room.height)
        }
    }
}

private fun Modifier.graphicsLayerFade(appear:()->Float)=graphicsLayer{alpha=appear();compositingStrategy=CompositingStrategy.Offscreen}

/** The graph ends softly where the tabs and the controls begin. */
private fun DrawScope.fade(bottom:Float){
    val soft=14.dp.toPx()
    drawRect(Brush.verticalGradient(0f to Color.Transparent,1f to Color.Black,startY=0f,endY=soft),size=Size(size.width,soft),blendMode=BlendMode.DstIn)
    drawRect(Brush.verticalGradient(0f to Color.Black,1f to Color.Transparent,startY=bottom-soft,endY=bottom),Offset(0f,bottom-soft),Size(size.width,size.height-bottom+soft),blendMode=BlendMode.DstIn)
}

/** What holds each node, what several share, and the way between two that were joined. */
private fun DrawScope.links(view:GraphView,shown:GraphShown,lit:BooleanArray?,path:List<Int>?,ink:Color,tie:Color,centre:Offset){
    val graph=view.graph;val web=view.web;val holds=Path();val belongs=Path();val rest=if(lit==null)1f else .35f
    fun seen(a:Offset,b:Offset)=max(a.x,b.x)>=0&&min(a.x,b.x)<=size.width&&max(a.y,b.y)>=0&&min(a.y,b.y)<=view.room.height
    // A thread between two nodes gives a little towards the middle, as all others do.
    fun Path.hang(a:Offset,b:Offset){if(seen(a,b)){val half=(a+b)/2f;val bend=half+(centre-half)*.05f;moveTo(a.x,a.y);quadraticTo(bend.x,bend.y,b.x,b.y)}}
    for(node in graph.nodes.indices)if(shown.nodes[node]&&!graph.nodes[node].inner&&web.fromMiddle(node)){val at=view.screen(node);if(seen(centre,at)){holds.moveTo(centre.x,centre.y);holds.lineTo(at.x,at.y)}}
    graph.links.forEachIndexed{at,link->
        if(!shown.links[at]||graph.nodes[link.from].inner||graph.nodes[link.to].inner||link.from==web.middle||link.to==web.middle)return@forEachIndexed
        if(link.near||web.holder[link.to]==link.from||web.holder[link.from]==link.to)belongs.hang(view.screen(link.from),view.screen(link.to))
    }
    val wide=.8.dp.toPx()*view.zoom.coerceIn(.5f,1.8f)
    drawPath(holds,tie,.55f*rest,Stroke(wide));drawPath(belongs,tie,.95f*rest,Stroke(wide))
    if(path!=null&&path.size>1){val way=Path();path.zipWithNext().forEach{(a,b)->way.hang(view.screen(a),view.screen(b))};drawPath(way,ink,.85f,Stroke(1.5.dp.toPx(),cap=StrokeCap.Round))}
}

/** Takes the shape of a word, and a little round it, out of what was drawn before. */
internal fun DrawScope.cutWord(line:TextLayoutResult,at:Offset,edge:Stroke)=drawText(line,Color.Black,at,drawStyle=edge,blendMode=BlendMode.DstOut)
/** A measured line keeps the style it was last drawn in, so a word that was cut must be asked for filled. */
internal fun DrawScope.writeWord(line:TextLayoutResult,ink:Color,at:Offset)=drawText(line,ink,at,drawStyle=Fill)

/** Writes a name and the lines under it, or cuts their shape out of what was drawn before. */
private fun DrawScope.name(view:GraphView,node:Int,text:Written,write:Float,ink:Color,quiet:Color,cut:Boolean){
    val spot=view.web.spots[node]?:return;val at=view.screen(node);val k=view.zoom*density
    // Far away the name stands under its node, larger than the web.
    val near=view.zoom>=GraphView.LEAST
    val left=if(near)at.x+spot.x*k else at.x;val top=if(near)at.y+spot.y*k else at.y+view.radius(node)+1.dp.toPx()
    val edge=Stroke(3.2.dp.toPx(),join=StrokeJoin.Round)
    var down=0f
    translate(left,top){scale(write,Offset.Zero){
        val wide=spot.wide*density
        (listOf(text.name)+if(near)text.lines else emptyList()).forEachIndexed{row,line->
            val x=if(near)(wide-line.size.width)/2 else -line.size.width/2f
            if(cut)cutWord(line,Offset(x,down),edge) else writeWord(line,if(row==0)ink else quiet,Offset(x,down))
            down+=line.size.height
        }
    }}
}
/** The names that fit next to each other when the whole is too far away to read, the largest first. */
private fun DrawScope.room(view:GraphView,shown:GraphShown,lit:BooleanArray?,order:List<Int>,frame:Rect):List<Int> {
    val taken=ArrayList<Rect>();val fit=ArrayList<Int>();val middle=view.screen(Offset.Zero);val r=SourceGraph.MIDDLE*view.zoom*density;taken+=Rect(middle.x-r,middle.y-r,middle.x+r,middle.y+r)
    for(node in order){
        if(fit.size>=60)break
        if(!shown.nodes[node]||lit!=null&&!lit[node])continue
        val at=view.screen(node);if(!frame.contains(at))continue
        val wide=GraphType.short(view.graph.nodes[node].label).length*GraphType.NAME*.56f*density;val top=at.y+view.radius(node)+1.dp.toPx()
        val box=Rect(at.x-wide/2,top,at.x+wide/2,top+GraphType.NAME_TALL*density)
        if(box.left<0||box.right>size.width||taken.any{it.overlaps(box)})continue
        taken+=box;fit+=node
    }
    return fit
}
