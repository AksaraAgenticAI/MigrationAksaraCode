package my.aksara.nativeapp.feature.graph

import android.graphics.DashPathEffect
import android.graphics.Paint
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import my.aksara.nativeapp.core.design.*

/** Warm earth tones, told apart also by lightness. */
internal class GraphPalette(val topic:Color,val person:Color,val fact:Color,val knowledge:Color,val project:Color,val other:Color,val part:Color,val idea:Color) {
    companion object {
        private val light=GraphPalette(Color(0xFF211E1B),Color(0xFF8A6B50),Color(0xFFBFA285),Color(0xFF8B9A82),Color(0xFFC28468),Color(0xFFA59B8E),Color(0xFFCDBFAE),Color(0xFF8E8199))
        private val dark=GraphPalette(Color(0xFFF3ECE2),Color(0xFFB08E6E),Color(0xFFD9C2A6),Color(0xFF9DAF93),Color(0xFFCF9277),Color(0xFF7F786F),Color(0xFF5D574F),Color(0xFFB3A6BE))
        private val glass=GraphPalette(Color(0xFF1C1814),Color(0xFF7A5B41),Color(0xFFA98763),Color(0xFF6F8066),Color(0xFFB06E50),Color(0xFF857A6C),Color(0xFFA89C8B),Color(0xFF786A84))
        val now get()=if(AksaraThemeState.isLight)light else if(AksaraThemeState.darkGlassInk)glass else dark
    }
    fun of(node:GraphNode,byLicence:Boolean):Color {
        if(node.kind==GraphKind.SELF||node.kind==GraphKind.TOPIC)return topic
        if(byLicence)return of(LicenceFamily.of(node.licence))
        return when(node.kind){
            GraphKind.FACT,GraphKind.APP,GraphKind.DESIGN->fact
            GraphKind.KNOWLEDGE,GraphKind.ENGINE->knowledge
            GraphKind.PROJECT,GraphKind.CORTEX,GraphKind.MODEL->project
            GraphKind.PERSON,GraphKind.CHAT,GraphKind.FEATURE,GraphKind.SHARED->person
            GraphKind.IDEA->idea
            GraphKind.PART->part
            else->other
        }
    }
    fun of(family:LicenceFamily)=when(family){LicenceFamily.GPL->person;LicenceFamily.MIT->knowledge;LicenceFamily.APACHE->fact;LicenceFamily.MPL->project;LicenceFamily.OTHER->other}
}

/** A graph with its places, and where the eye is over it. Places are in dp at zoom 1. */
internal class GraphView(val graph:Graph,private val x:FloatArray,private val y:FloatArray) {
    var zoom by mutableFloatStateOf(1f);private set
    var eye by mutableStateOf(Offset.Zero);private set
    var spacing by mutableFloatStateOf(1f)
    /** The part of the canvas that nothing covers. */
    var room by mutableStateOf(Size.Zero)
    var density=1f
    private var before:Pair<Float,Offset>?=null
    var placed=false;private set

    fun world(node:Int)=Offset(x[node],y[node])*spacing
    fun screen(node:Int)=(world(node)-eye)*(zoom*density)+Offset(room.width/2,room.height/2)
    fun radius(node:Int)=max(graph.nodes[node].size*density*zoom.coerceIn(.45f,1.7f),1.4f*density)
    fun turn(centre:Offset,pan:Offset,by:Float){
        val next=(zoom*by).coerceIn(.04f,6f)
        val middle=centre-Offset(room.width/2,room.height/2)
        // What is under the fingers stays under them.
        eye+=middle/(zoom*density)-middle/(next*density)-pan/(next*density)
        zoom=next
    }
    private fun frame(nodes:Iterable<Int>,most:Float):Pair<Float,Offset>? {
        var left=Float.MAX_VALUE;var top=Float.MAX_VALUE;var right=-Float.MAX_VALUE;var bottom=-Float.MAX_VALUE
        for(node in nodes){val at=world(node);left=min(left,at.x);right=max(right,at.x);top=min(top,at.y);bottom=max(bottom,at.y)}
        if(left>right||room.width<=0)return null
        val wide=(room.width/density-84).coerceAtLeast(40f);val tall=(room.height/density-64).coerceAtLeast(40f)
        return min(most,min(wide/max(right-left,1f),tall/max(bottom-top,1f))).coerceAtLeast(.04f) to Offset((left+right)/2,(top+bottom)/2)
    }
    fun place(shown:GraphShown){frame(shown.nodes.indices.filter{shown.nodes[it]},1.35f)?.let{zoom=it.first;eye=it.second;placed=true}}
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
        fun nearest(ok:(Int)->Boolean)=shown.nodes.indices.filter{shown.nodes[it]&&ok(it)}
            .map{it to (screen(it)-point).getDistance()-radius(it)}.minByOrNull{it.second}?.takeIf{it.second<20*density}?.first
        return lit?.let{nearest{node->it[node]}}?:nearest{true}
    }
}

private val named=setOf(GraphKind.SELF,GraphKind.TOPIC,GraphKind.CORTEX)
private class Pens {
    val line=Paint(Paint.ANTI_ALIAS_FLAG).apply{style=Paint.Style.STROKE;strokeCap=Paint.Cap.ROUND}
    val dash=Paint(Paint.ANTI_ALIAS_FLAG).apply{style=Paint.Style.STROKE}
    var points=FloatArray(256)
}

/** [lit] are the nodes that matter now; the others fade. [marked] have a ring, and the links between lit nodes stand out. */
@Composable internal fun GraphCanvas(view:GraphView,shown:GraphShown,lit:BooleanArray?,marked:List<Int>,path:List<Int>?,byLicence:Boolean,
    sayLinks:Boolean,english:Boolean,description:String,appear:()->Float,modifier:Modifier,onTap:(Int?)->Unit){
    val graph=view.graph;val palette=GraphPalette.now
    val ink=AksaraUnifiedGlass.primary;val quiet=AksaraUnifiedGlass.secondary
    val ground=if(AksaraThemeState.isLight)AksaraThemeState.surface else if(AksaraThemeState.darkGlassInk)Color(0xFFEFE6D8) else Color(0xFF1D1B19)
    val density=LocalDensity.current
    val measure=rememberTextMeasurer(0)
    val small=aksaraResolvedTextStyle(11f,14f,400,quiet);val strong=aksaraResolvedTextStyle(12f,15f,650,ink);val count=aksaraResolvedTextStyle(10f,13f,400,quiet)
    val texts=remember(graph,small,strong,density){HashMap<String,TextLayoutResult>()}
    val order=remember(graph){graph.nodes.indices.sortedByDescending{graph.nodes[it].size+(if(graph.nodes[it].kind in named)20 else 0)}}
    val pens=remember{Pens()}
    val tap by rememberUpdatedState(onTap);val nowShown by rememberUpdatedState(shown);val nowLit by rememberUpdatedState(lit)
    Canvas(modifier.onSizeChanged{view.density=density.density}.semantics{contentDescription=description;testTag="graph-canvas"}
        .pointerInput(view){detectTapGestures(onDoubleTap={view.turn(it,Offset.Zero,1.8f)}){tap(view.at(it,nowShown,nowLit))}}
        .pointerInput(view){detectTransformGestures{centre,pan,zoom,_->view.turn(centre,pan,zoom)}}
        .graphicsLayerFade(appear)){
        if(view.room.height<=0)return@Canvas
        links(view,shown,lit,path,pens,ink)
        val edge=40.dp.toPx();val frame=Rect(-edge,-edge,size.width+edge,view.room.height+edge)
        for(node in graph.nodes.indices){
            if(!shown.nodes[node])continue
            val at=view.screen(node);if(!frame.contains(at))continue
            dot(graph.nodes[node],at,view.radius(node),palette.of(graph.nodes[node],byLicence),if(lit==null||lit[node])1f else .16f,ground,palette)
        }
        marked.forEach{if(shown.nodes[it])drawCircle(ink,view.radius(it)+4.dp.toPx(),view.screen(it),style=Stroke(1.5.dp.toPx()))}
        val taken=ArrayList<Rect>()
        if(sayLinks&&lit!=null)marked.forEach{from->graph.around[from].forEach{at->
            val link=graph.links[at];val to=graph.other(at,from);val say=if(english)link.sayEn else link.sayMs
            if(say.isNotBlank()&&shown.links[at]){
                val text=texts.getOrPut("~$say"){measure.measure(say,small,maxLines=1)}
                val middle=(view.screen(from)+view.screen(to))/2f
                val box=Rect(middle.x-text.size.width/2-7.dp.toPx(),middle.y-text.size.height/2-3.dp.toPx(),middle.x+text.size.width/2+7.dp.toPx(),middle.y+text.size.height/2+3.dp.toPx())
                if(taken.none{it.overlaps(box)}){
                    taken+=box
                    drawRoundRect(ground,box.topLeft,box.size,CornerRadius(box.height/2))
                    drawText(text,ink,Offset(box.left+7.dp.toPx(),box.top+3.dp.toPx()))
                }
            }
        }}
        names(view,shown,lit,order,texts,taken,frame,ink,quiet,{text,style->measure.measure(text,style,maxLines=1)},small,strong,count)
        fade(view.room.height)
    }
}

private fun Modifier.graphicsLayerFade(appear:()->Float)=graphicsLayer{alpha=appear();compositingStrategy=CompositingStrategy.Offscreen}

/** The graph ends softly where the tabs and the controls begin. */
private fun DrawScope.fade(bottom:Float){
    val soft=14.dp.toPx()
    drawRect(Brush.verticalGradient(0f to Color.Transparent,1f to Color.Black,startY=0f,endY=soft),size=Size(size.width,soft),blendMode=BlendMode.DstIn)
    drawRect(Brush.verticalGradient(0f to Color.Black,1f to Color.Transparent,startY=bottom-soft,endY=bottom),Offset(0f,bottom-soft),Size(size.width,size.height-bottom+soft),blendMode=BlendMode.DstIn)
}

private fun DrawScope.links(view:GraphView,shown:GraphShown,lit:BooleanArray?,path:List<Int>?,pens:Pens,ink:Color){
    val graph=view.graph;val steps=path?.zipWithNext()?.flatMap{listOf(it,it.second to it.first)}?.toSet()
    if(pens.points.size<graph.links.size*4)pens.points=FloatArray(graph.links.size*4)
    val points=pens.points
    fun draw(near:Boolean,strong:Boolean,alpha:Float,wide:Float){
        var used=0
        for(at in graph.links.indices){
            val link=graph.links[at]
            if(!shown.links[at]||link.near!=near)continue
            val out=if(steps!=null)(link.from to link.to) in steps else lit!=null&&lit[link.from]&&lit[link.to]
            if(out!=strong)continue
            val a=view.screen(link.from);val b=view.screen(link.to)
            if(max(a.x,b.x)<0||min(a.x,b.x)>size.width||max(a.y,b.y)<0||min(a.y,b.y)>view.room.height)continue
            points[used++]=a.x;points[used++]=a.y;points[used++]=b.x;points[used++]=b.y
        }
        if(used==0)return
        val pen=if(near)pens.dash else pens.line
        pen.color=ink.copy(alpha=alpha).toArgb();pen.strokeWidth=wide.dp.toPx()
        if(near)pen.pathEffect=DashPathEffect(floatArrayOf(3.dp.toPx(),3.dp.toPx()),0f)
        drawIntoCanvas{it.nativeCanvas.drawLines(points,0,used,pen)}
    }
    val rest=if(lit==null)1f else .35f
    draw(true,false,.20f*rest,.8f);draw(false,false,.24f*rest,.8f)
    draw(true,true,.55f,1.1f);draw(false,true,.6f,1.2f)
}

private fun DrawScope.dot(node:GraphNode,at:Offset,radius:Float,colour:Color,alpha:Float,ground:Color,palette:GraphPalette){
    when(node.kind){
        GraphKind.CHAT,GraphKind.SHARED->{val wide=1.4.dp.toPx();drawCircle(ground,radius,at,alpha);drawCircle(colour,(radius-wide/2).coerceAtLeast(1f),at,alpha,Stroke(wide))}
        // Many things in one node: a ring with seeds in it.
        GraphKind.MANY->{
            drawCircle(colour,radius,at,alpha,Stroke(1.dp.toPx()))
            repeat(24){val far=radius*.78f*kotlin.math.sqrt((it+.5f)/24);val turn=it*2.3999632f
                drawCircle(colour,radius*.075f,at+Offset(kotlin.math.cos(turn)*far,kotlin.math.sin(turn)*far),alpha)}
        }
        else->drawCircle(colour,radius,at,alpha)
    }
    if(node.disputed)drawCircle(palette.project,radius+3.5.dp.toPx(),at,alpha,Stroke(1.2.dp.toPx(),pathEffect=PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(),2.dp.toPx()))))
}

/** Names are written from the largest node down, each only where there is room for it. Nearer shows more of them. */
private fun DrawScope.names(view:GraphView,shown:GraphShown,lit:BooleanArray?,order:List<Int>,texts:MutableMap<String,TextLayoutResult>,taken:MutableList<Rect>,frame:Rect,
    ink:Color,quiet:Color,measure:(String,TextStyle)->TextLayoutResult,small:TextStyle,strong:TextStyle,count:TextStyle){
    val graph=view.graph;val gap=4.dp.toPx()
    var tried=0;var written=0
    val most=if(lit!=null)40 else (16*max(view.zoom,1f)*max(view.zoom,1f)).toInt().coerceIn(22,70)
    // A name never covers a large node.
    for(node in order){if(graph.nodes[node].size<7f)break;if(shown.nodes[node]){val at=view.screen(node);val r=view.radius(node);taken+=Rect(at.x-r,at.y-r,at.x+r,at.y+r)}}
    for(node in order){
        if(!shown.nodes[node]||lit!=null&&!lit[node])continue
        val at=view.screen(node);if(!frame.contains(at))continue
        if(++tried>600||written>=most)break
        val about=graph.nodes[node];val big=about.size>=7f
        val text=texts.getOrPut((if(big)"*" else "")+about.label){measure(about.label,if(big)strong else small)}
        val extra=if(about.count>0)texts.getOrPut("#${about.count}"){measure("${about.count}",count)} else null
        val wide=text.size.width+(extra?.let{it.size.width+gap}?:0f);val tall=text.size.height.toFloat();val r=view.radius(node)
        val below=Rect(at.x-wide/2,at.y+r+1,at.x+wide/2,at.y+r+1+tall);val right=Rect(at.x+r+gap,at.y-tall/2,at.x+r+gap+wide,at.y+tall/2)
        val left=Rect(at.x-r-gap-wide,at.y-tall/2,at.x-r-gap,at.y+tall/2);val above=Rect(at.x-wide/2,at.y-r-tall-1,at.x+wide/2,at.y-r-1)
        val box=(if(big)listOf(below,right,above,left) else listOf(right,left,below,above))
            .firstOrNull{box->box.left>=0&&box.right<=size.width&&taken.none{it.overlaps(box)}}?:continue
        taken+=box;written++
        drawText(text,if(big)ink else quiet,box.topLeft)
        extra?.let{drawText(it,quiet,Offset(box.left+text.size.width+gap,box.top+(tall-it.size.height)/2))}
    }
}

/** The whole of a graph as a small picture, for its card. */
@Composable internal fun GraphPicture(view:GraphView,modifier:Modifier){
    val palette=GraphPalette.now;val ink=AksaraUnifiedGlass.primary
    Canvas(modifier.graphicsLayer{compositingStrategy=CompositingStrategy.Offscreen}){
        val graph=view.graph;val all=graph.nodes.indices.map(view::world)
        if(all.isEmpty())return@Canvas
        // The picture is wide and the graph is tall, so it lies on its side.
        val side=all.map{Offset(it.y,-it.x)}
        val wide=max(side.maxOf{abs(it.x)},1f);val tall=max(side.maxOf{abs(it.y)},1f)
        fun at(node:Int)=Offset(size.width/2+side[node].x/wide*(size.width/2-10.dp.toPx()),size.height/2+side[node].y/tall*(size.height/2-9.dp.toPx()))
        graph.links.forEach{drawLine(ink.copy(alpha=.18f),at(it.from),at(it.to),.7.dp.toPx())}
        graph.nodes.forEachIndexed{node,about->drawCircle(palette.of(about,false),about.size*.34f*this.density,at(node))}
        drawRect(Brush.horizontalGradient(0f to Color.Transparent,.35f to Color.Black),blendMode=BlendMode.DstIn)
    }
}
