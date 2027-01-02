package my.aksara.nativeapp.feature.graph

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import my.aksara.nativeapp.R
import my.aksara.nativeapp.core.design.*
import my.aksara.nativeapp.feature.dashboard.DashboardModules

/** What a node looks like: the tile of an app as everywhere in Aksara, a line icon of the shared registry, or a small round
 * photo. Whatever has none of these is a knot in the web. */
internal object GraphArt {
    private val tiles=DashboardModules.all.filter{it.artwork!=null}.associate{it.primary to checkNotNull(it.artwork)}+
        mapOf("Ubuntu" to R.drawable.dashboard_ubuntu,"GitHub CLI" to R.drawable.dashboard_github,"OpenCode" to R.drawable.dashboard_opencode,"Cortex" to R.drawable.dashboard_cortex)
    private val photos=mapOf("Shaiful Ridhwan" to R.drawable.portrait_shaiful,"Jenna" to R.drawable.portrait_jenna,"李珍娜" to R.drawable.portrait_lioness,"Sara" to R.drawable.portrait_sara)
    private val round=photos.values.toSet()
    private val lines=mapOf("Chat" to "chat","Voice Chat" to "voice","Memory" to "memory","Live Translation" to "language","Journal" to "journal","ILMU" to "ilmu")
    fun round(art:Int)=art in round
    /** [node] with its picture. [hub] is one that hangs from the middle. */
    fun dress(node:GraphNode,hub:Boolean):GraphNode {
        photos[node.label]?.let{return node.copy(art=it,size=9.5f)}
        tiles[node.label]?.let{return node.copy(art=it,size=if(node.label=="Cortex")12f else if(hub)9.5f else 7f)}
        lines[node.label]?.let{return node.copy(glyph=it,size=9f)}
        if(node.label=="Bisik")return node.copy(art=R.drawable.bisik_brand,size=12f)
        val dot=if(hub)2.5f else 2f
        return node.copy(size=dot)
    }
}

/** The pictures of a graph, ready to be drawn. */
internal class GraphPictures(val art:Map<Int,Painter>,val glyphs:Map<String,Painter>,val paths:Map<String,List<Path>>)
@Composable internal fun rememberGraphPictures(graph:Graph):GraphPictures {
    val arts=remember(graph){graph.nodes.map{it.art}.filter{it!=0}.distinct()};val glyphs=remember(graph){graph.nodes.map{it.glyph}.filter{it.isNotEmpty()}.distinct()}
    val art=arts.associateWith{key(it){painterResource(it)}}
    val drawn=glyphs.mapNotNull{name->AksaraVectorIcons.drawables[name]?.let{name to key(name){painterResource(it)}}}.toMap()
    val paths=remember(graph){glyphs.filter{it !in AksaraVectorIcons.drawables}.associateWith{name->AksaraVectorIcons.pathData(name).map{PathParser().parsePathString(it).toPath()}}}
    return GraphPictures(art,drawn,paths)
}
/** Draws a node at [at], with the web cut away round it. */
internal fun DrawScope.picture(node:GraphNode,at:Offset,radius:Float,ink:Color,alpha:Float,pictures:GraphPictures,hollow:Boolean){
    val gap=if(node.drawn)1.5.dp.toPx() else 1.dp.toPx()
    drawCircle(Color.Black,radius+gap,at,blendMode=BlendMode.Clear)
    val art=pictures.art[node.art]
    if(art!=null){
        val round=GraphArt.round(node.art);val side=Size(radius*2,radius*2)
        fun DrawScope.put()=translate(at.x-radius,at.y-radius){with(art){draw(side,alpha)}}
        if(round)clipPath(Path().apply{addOval(Rect(at,radius))}){put()} else put()
        return
    }
    if(node.glyph.isNotEmpty()){
        val side=radius*1.5f;val drawn=pictures.glyphs[node.glyph]
        translate(at.x-side/2,at.y-side/2){
            if(drawn!=null)with(drawn){draw(Size(side,side),alpha,ColorFilter.tint(ink))}
            else scale(side/24f,Offset.Zero){pictures.paths[node.glyph]?.forEach{drawPath(it,ink,alpha,Stroke(1.7f,cap=StrokeCap.Round,join=StrokeJoin.Round))}}
        }
        return
    }
    if(hollow){val wide=radius*.34f;drawCircle(ink,radius-wide/2,at,alpha,Stroke(wide))} else drawCircle(ink,radius,at,alpha)
}

/** The same picture at the start of a row. */
@Composable internal fun GraphMark(node:GraphNode)=Box(Modifier.size(22.dp),contentAlignment=Alignment.Center){
    val ink=AksaraUnifiedGlass.primary
    when{
        node.art!=0->Image(painterResource(node.art),contentDescription=null,modifier=Modifier.size(22.dp).then(if(GraphArt.round(node.art))Modifier.clip(CircleShape) else Modifier))
        node.glyph.isNotEmpty()->AksaraIcon(node.glyph,Modifier.size(18.dp),ink,directAsset=true)
        else->GraphDot(ink,node.kind==GraphKind.CHAT)
    }
}
@Composable internal fun GraphDot(ink:Color,hollow:Boolean)=Box(Modifier.size(8.dp).drawBehind{
    if(hollow)drawCircle(ink,size.minDimension/2-.8.dp.toPx(),style=Stroke(1.5.dp.toPx())) else drawCircle(ink)})
