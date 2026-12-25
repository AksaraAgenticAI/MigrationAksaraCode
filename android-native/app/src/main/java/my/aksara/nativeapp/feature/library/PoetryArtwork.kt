package my.aksara.nativeapp.feature.library

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.TextUnitType
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/** One drawn image per poem, taken from what the poem itself speaks of. */
internal enum class PoemMotif {
    HEARTS, SUNRISE, QUILL, MOON, PRISM, INFINITY, FORK, ARCH, KINTSUGI, HOURGLASS, MIRROR, LETTER, TRIANGLE, ORBIT, SCROLL,
    SILENCE, ECHO, LABYRINTH, WAVES, LEDGER, ECLIPSE, MOUNTAIN, MARGIN, BOARD, QUESTION, FLAME, ROOTS, NAME, EYE, DOOR
}

internal data class PoemCoverDesign(val top:Long,val bottom:Long,val motif:PoemMotif)

private val poemMotifs=mapOf(1 to PoemMotif.HEARTS,2 to PoemMotif.SUNRISE,3 to PoemMotif.QUILL,4 to PoemMotif.MOON,5 to PoemMotif.PRISM,
    6 to PoemMotif.INFINITY,7 to PoemMotif.FORK,8 to PoemMotif.ARCH,9 to PoemMotif.KINTSUGI,10 to PoemMotif.HOURGLASS,11 to PoemMotif.MIRROR,
    12 to PoemMotif.LETTER,13 to PoemMotif.TRIANGLE,14 to PoemMotif.ORBIT,15 to PoemMotif.SCROLL,16 to PoemMotif.SILENCE,17 to PoemMotif.ARCH,
    18 to PoemMotif.ECHO,19 to PoemMotif.LABYRINTH,20 to PoemMotif.HEARTS,21 to PoemMotif.WAVES,22 to PoemMotif.LEDGER,23 to PoemMotif.ECLIPSE,
    24 to PoemMotif.MOUNTAIN,25 to PoemMotif.MARGIN,26 to PoemMotif.BOARD,27 to PoemMotif.QUESTION,28 to PoemMotif.FLAME,29 to PoemMotif.ROOTS,
    30 to PoemMotif.NAME,31 to PoemMotif.EYE,32 to PoemMotif.DOOR,33 to PoemMotif.FORK)
// Evening colours, muted enough for the light ink printed on them.
private val poemSkies=listOf(0xFF2B4A52L to 0xFF13252CL,0xFF6A3A40L to 0xFF2B181EL,0xFF474A66L to 0xFF1E2033L,0xFF5C4A3EL to 0xFF271E19L,
    0xFF35503FL to 0xFF16241CL,0xFF5B3F5CL to 0xFF261A2AL,0xFF3F4650L to 0xFF1A1E24L,0xFF74503CL to 0xFF301F18L)

/** A poem always keeps the same cover; a poem added later gets one of the drawn images by its position. */
internal fun poemCover(id:Int):PoemCoverDesign {
    val (top,bottom)=poemSkies[Math.floorMod(id*5+id/8,poemSkies.size)]
    return PoemCoverDesign(top,bottom,poemMotifs[id]?:PoemMotif.entries[Math.floorMod(id,PoemMotif.entries.size)])
}

/** The cover of a poem written on this phone. It follows from the poem's identity, so it stays the same after a restore. */
internal fun ownPoemCover(id:String):Int=1_000+(id.hashCode() and 0xFFFFF)

/** The titles are stored in capitals. Only the narrow cover sets them in title case; the poem's own page keeps the original. */
internal fun poemCoverTitle(title:String):String=title.lowercase().split(' ').mapIndexed{index,word->
    if(index>0&&word in setOf("dan","di","yang"))word else word.replaceFirstChar{it.uppercase()}
}.joinToString(" ")

private val poemInk=Color(0xFFF7F0E6)

internal fun DrawScope.drawPoemSky(design:PoemCoverDesign,center:Offset,radius:Float,ink:Float=.8f) {
    drawRect(Brush.verticalGradient(listOf(Color(design.top),Color(design.bottom))))
    drawCircle(Brush.radialGradient(listOf(poemInk.copy(alpha=.16f),Color.Transparent),center,radius*2.1f),radius*2.1f,center)
    drawPoemMotif(design.motif,poemInk.copy(alpha=ink),center,radius)
}

internal fun DrawScope.drawPoemMotif(motif:PoemMotif,ink:Color,c:Offset,r:Float,stroke:Float=r*.055f) {
    val line=Stroke(stroke,cap=StrokeCap.Round,join=StrokeJoin.Round)
    val soft=ink.copy(alpha=ink.alpha*.5f)
    fun at(x:Float,y:Float)=c+Offset(x*r,y*r)
    fun line(x:Float,y:Float,x2:Float,y2:Float,color:Color=ink)=drawLine(color,at(x,y),at(x2,y2),stroke,StrokeCap.Round)
    fun ring(x:Float,y:Float,size:Float,color:Color=ink)=drawCircle(color,size*r,at(x,y),style=line)
    fun dot(x:Float,y:Float,size:Float=.06f,color:Color=ink)=drawCircle(color,size*r,at(x,y))
    fun shape(color:Color=ink,build:Path.()->Unit)=drawPath(Path().apply(build),color,style=line)
    fun Path.to(x:Float,y:Float)=at(x,y).let{lineTo(it.x,it.y)}
    fun Path.from(x:Float,y:Float)=at(x,y).let{moveTo(it.x,it.y)}
    fun Path.curve(ax:Float,ay:Float,bx:Float,by:Float,x:Float,y:Float){val a=at(ax,ay);val b=at(bx,by);val p=at(x,y);cubicTo(a.x,a.y,b.x,b.y,p.x,p.y)}
    fun heart(x:Float,y:Float,s:Float,color:Color)=shape(color){
        from(x,y+s);curve(x-s*1.7f,y-.1f*s,x-s*.8f,y-s*1.25f,x,y-s*.35f);curve(x+s*.8f,y-s*1.25f,x+s*1.7f,y-.1f*s,x,y+s)
    }
    fun arc(x:Float,y:Float,size:Float,start:Float,sweep:Float,color:Color=ink)=drawArc(color,start,sweep,false,at(x-size,y-size),Size(size*2*r,size*2*r),style=line)
    fun wave(y:Float,height:Float,color:Color)=shape(color){from(-1f,y);for(i in 0..1){val x=-1f+i;curve(x+.25f,y-height,x+.25f,y-height,x+.5f,y);curve(x+.75f,y+height,x+.75f,y+height,x+1f,y)}}
    when(motif) {
        PoemMotif.HEARTS->{heart(-.36f,.1f,.5f,ink);heart(.46f,-.22f,.34f,soft)}
        PoemMotif.SUNRISE->{arc(0f,.3f,.5f,180f,180f);line(-1f,.3f,1f,.3f);line(-.7f,.55f,.7f,.55f,soft);line(-.4f,.8f,.4f,.8f,soft)
            for(i in 1..5){val a=(180f+i*30f)*PI.toFloat()/180f;line(cos(a)*.7f,.3f+sin(a)*.7f,cos(a)*.95f,.3f+sin(a)*.95f)}}
        PoemMotif.QUILL->{shape{from(-.55f,.75f);curve(-.5f,-.1f,.1f,-.8f,.8f,-.9f);curve(.75f,-.2f,.35f,.35f,-.35f,.4f)};line(-.55f,.75f,.45f,-.5f,soft);line(-.8f,.92f,.5f,.92f,soft)}
        PoemMotif.MOON->{shape{from(.3f,-.85f);curve(-.75f,-.75f,-.95f,.6f,.05f,.85f);curve(.35f,.9f,.6f,.78f,.75f,.55f);curve(-.1f,.6f,-.35f,-.35f,.3f,-.85f)}
            dot(.55f,-.35f);dot(.82f,.05f,.045f,soft);dot(-.85f,-.62f,.045f,soft)}
        PoemMotif.PRISM->{shape{from(0f,-.75f);to(.75f,.6f);to(-.75f,.6f);close()};line(-1.05f,.2f,-.42f,-.02f);line(.42f,-.02f,1.05f,.05f);line(.47f,.08f,1.05f,.27f,soft);line(.55f,.2f,1.05f,.5f,soft)}
        PoemMotif.INFINITY->shape{from(0f,0f);curve(.35f,-.6f,1f,-.55f,1f,0f);curve(1f,.55f,.35f,.6f,0f,0f);curve(-.35f,-.6f,-1f,-.55f,-1f,0f);curve(-1f,.55f,-.35f,.6f,0f,0f)}
        PoemMotif.FORK->{shape{from(-.12f,.9f);curve(-.12f,.2f,-.2f,0f,-.85f,-.6f)};shape{from(.12f,.9f);curve(.12f,.2f,.2f,0f,.85f,-.6f)};shape{from(-.5f,-.75f);curve(-.15f,-.4f,.0f,-.25f,0f,0f);curve(0f,-.25f,.15f,-.4f,.5f,-.75f)};dot(-.8f,-.88f,.07f,soft);dot(.8f,-.88f,.07f)}
        PoemMotif.ARCH->{shape{from(-.7f,.85f);to(-.7f,-.05f);curve(-.7f,-.5f,-.15f,-.5f,0f,-.95f);curve(.15f,-.5f,.7f,-.5f,.7f,-.05f);to(.7f,.85f)}
            shape(soft){from(-.4f,.85f);to(-.4f,.1f);curve(-.4f,-.2f,-.1f,-.2f,0f,-.5f);curve(.1f,-.2f,.4f,-.2f,.4f,.1f);to(.4f,.85f)};line(-1f,.85f,1f,.85f)}
        PoemMotif.KINTSUGI->{arc(0f,-.2f,.85f,0f,180f);line(-.85f,-.2f,.85f,-.2f);line(-.3f,.72f,.3f,.72f);shape(soft){from(.1f,-.2f);to(-.08f,.08f);to(.14f,.25f);to(-.02f,.62f)};line(.14f,.25f,.5f,.36f,soft)}
        PoemMotif.HOURGLASS->{line(-.6f,-.9f,.6f,-.9f);line(-.6f,.9f,.6f,.9f);shape{from(-.48f,-.9f);curve(-.48f,-.3f,-.08f,-.2f,-.06f,0f);curve(-.08f,.2f,-.48f,.3f,-.48f,.9f)};shape{from(.48f,-.9f);curve(.48f,-.3f,.08f,-.2f,.06f,0f);curve(.08f,.2f,.48f,.3f,.48f,.9f)};line(-.3f,-.45f,.3f,-.45f,soft);line(0f,0f,0f,.5f,soft);shape(soft){from(-.36f,.8f);curve(-.15f,.5f,.15f,.5f,.36f,.8f)}}
        PoemMotif.MIRROR->{ring(0f,0f,.85f);shape{from(0f,-.85f);curve(.5f,-.6f,.35f,-.1f,0f,0f);curve(-.35f,.1f,-.5f,.6f,0f,.85f)};dot(0f,-.42f,.07f,soft);dot(0f,.42f,.07f)}
        PoemMotif.LETTER->{shape{from(-.9f,-.55f);to(.9f,-.55f);to(.9f,.6f);to(-.9f,.6f);close()};shape{from(-.9f,-.55f);to(0f,.15f);to(.9f,-.55f)};line(-.9f,.6f,-.28f,-.02f,soft);line(.9f,.6f,.28f,-.02f,soft)}
        PoemMotif.TRIANGLE->{for(i in 0..2){val s=1f-i*.3f;shape(if(i==1)soft else ink){from(0f,-.85f*s+.1f);to(.92f*s,.7f*s+.1f);to(-.92f*s,.7f*s+.1f);close()}}}
        PoemMotif.ORBIT->{dot(0f,0f,.17f);ring(0f,0f,.5f,soft);ring(0f,0f,.9f);dot(.354f,-.354f,.08f);dot(-.78f,.45f,.1f)}
        PoemMotif.SCROLL->{shape{from(-.6f,-.7f);to(.7f,-.7f);to(.7f,.6f);curve(.7f,.95f,.3f,.95f,.3f,.6f);to(-.9f,.6f);curve(-.9f,.95f,-.5f,.9f,-.5f,.9f);to(.5f,.9f)};line(-.6f,-.7f,-.6f,.6f);line(-.3f,-.38f,.42f,-.38f,soft);line(-.3f,-.08f,.42f,-.08f,soft);line(-.3f,.22f,.15f,.22f,soft)}
        PoemMotif.SILENCE->{val h=floatArrayOf(.12f,.35f,.7f,.4f,.05f,.05f,.05f,.05f);h.forEachIndexed{i,v->val x=-.9f+i*.257f;line(x,-v,x,v,if(i<4)ink else soft)}}
        PoemMotif.ECHO->{dot(-.7f,0f,.1f);for(i in 1..4)arc(-.7f,0f,.38f*i,-42f,84f,if(i%2==0)soft else ink)}
        PoemMotif.LABYRINTH->{arc(0f,0f,.9f,-70f,320f);arc(0f,0f,.65f,110f,320f);arc(0f,0f,.4f,-70f,320f,soft);line(-.61f*.36f,.61f,-.31f,.85f);line(.31f,-.85f,.22f,-.61f,soft);dot(0f,0f,.09f)}
        PoemMotif.WAVES->{wave(-.45f,.38f,soft);wave(-.05f,.45f,ink);wave(.35f,.45f,ink);wave(.75f,.3f,soft)}
        PoemMotif.LEDGER->{line(0f,-.8f,0f,.8f);line(-.4f,.8f,.4f,.8f);line(-.8f,-.45f,.8f,-.7f);for(side in intArrayOf(-1,1)){val x=side*.8f;val y=if(side<0)-.45f else -.7f;line(x,y,x-.3f,y+.65f,soft);line(x,y,x+.3f,y+.65f,soft);arc(x,y+.65f,.3f,0f,180f)}}
        PoemMotif.ECLIPSE->{drawCircle(ink,.62f*r,c);drawCircle(Color.Black.copy(alpha=.72f),.58f*r,at(.13f,-.08f));ring(0f,0f,.9f,soft)}
        PoemMotif.MOUNTAIN->{shape{from(-1f,.7f);to(-.25f,-.7f);to(.25f,.15f);to(.45f,-.15f);to(1f,.7f);close()};shape(soft){from(-.5f,-.23f);to(-.3f,-.05f);to(-.18f,-.25f);to(.02f,-.1f);to(.05f,-.19f)};ring(.65f,-.65f,.18f,soft)}
        PoemMotif.MARGIN->{shape(soft){from(-.65f,-.85f);to(.65f,-.85f);to(.65f,.85f);to(-.65f,.85f);close()};line(-.35f,-.85f,-.35f,.85f);for(i in 0..3)line(-.15f,-.5f+i*.3f,.42f,-.5f+i*.3f,soft);shape{from(.1f,.55f);curve(.6f,.35f,1f,.45f,1.05f,.05f)}}
        PoemMotif.BOARD->{for(x in 0..3)for(y in 0..3)if((x+y)%2==0)drawRect(soft,at(-.8f+x*.4f,-.8f+y*.4f),Size(.4f*r,.4f*r));shape{from(-.8f,-.8f);to(.8f,-.8f);to(.8f,.8f);to(-.8f,.8f);close()};shape{from(-.6f,.6f);to(-.6f,-.2f);to(.2f,-.2f)};dot(.2f,-.2f,.12f)}
        PoemMotif.QUESTION->{shape{from(-.45f,-.4f);curve(-.45f,-1.05f,.55f,-1.05f,.5f,-.4f);curve(.48f,-.05f,0f,-.05f,0f,.4f)};dot(0f,.78f,.09f);line(-.95f,-.9f,-.95f,.9f,soft);line(.95f,-.9f,.95f,.9f,soft)}
        PoemMotif.FLAME->{shape{from(0f,-.95f);curve(.15f,-.45f,.65f,-.2f,.6f,.35f);curve(.55f,.95f,-.55f,.95f,-.6f,.35f);curve(-.62f,.0f,-.3f,-.1f,-.28f,-.4f);curve(-.1f,-.35f,.0f,-.6f,0f,-.95f)};shape(soft){from(.02f,.05f);curve(.1f,.25f,.3f,.35f,.24f,.58f);curve(.15f,.8f,-.2f,.8f,-.25f,.55f);curve(-.25f,.35f,0f,.3f,.02f,.05f)}}
        PoemMotif.ROOTS->{line(0f,-.2f,0f,.15f);ring(0f,-.55f,.35f);line(-1f,.05f,1f,.05f,soft);shape{from(0f,.1f);curve(-.1f,.5f,-.6f,.4f,-.8f,.85f)};shape{from(0f,.1f);curve(.1f,.5f,.6f,.4f,.8f,.85f)};line(0f,.15f,0f,.95f);line(-.35f,.47f,-.3f,.9f,soft);line(.35f,.47f,.3f,.9f,soft)}
        PoemMotif.NAME->{ring(0f,-.62f,.2f);line(0f,-.42f,0f,-.1f);line(-.65f,-.1f,.65f,-.1f);for(x in floatArrayOf(-.65f,0f,.65f)){line(x,-.1f,x,.15f);ring(x,.33f,.18f,if(x==0f)ink else soft)};line(0f,.51f,0f,.85f);dot(0f,.88f,.08f)}
        PoemMotif.EYE->{shape{from(-1f,0f);curve(-.45f,-.75f,.45f,-.75f,1f,0f);curve(.45f,.75f,-.45f,.75f,-1f,0f)};ring(0f,0f,.32f);dot(0f,0f,.12f);for(i in -1..1)line(i*.5f,-.72f-(if(i==0).06f else 0f),i*.6f,-.95f,soft)}
        PoemMotif.DOOR->{shape{from(-.55f,.9f);to(-.55f,-.9f);to(.55f,-.9f);to(.55f,.9f)};shape(soft){from(-.38f,.9f);to(-.38f,-.72f);to(.38f,-.72f);to(.38f,.9f)};dot(.22f,.1f,.07f);line(-.95f,.9f,.95f,.9f)}
    }
}

/** The cover of one poem: its image, and its title set like a small print. */
@Composable internal fun PoemCover(id:Int,title:String,modifier:Modifier=Modifier,asWritten:Boolean=false) {
    BoxWithConstraints(modifier) {
        val width=maxWidth
        // The title is part of the drawn cover, so it scales with the cover instead of the reader's font size.
        val perSp=1f/LocalDensity.current.fontScale
        Canvas(Modifier.fillMaxSize()){
            drawPoemSky(poemCover(id),Offset(size.width*.5f,size.height*.35f),size.width*.27f)
            drawRect(Brush.verticalGradient(.45f to Color.Transparent,1f to Color.Black.copy(alpha=.38f)))
        }
        BasicText(if(asWritten)title else poemCoverTitle(title),Modifier.align(Alignment.BottomStart).padding(horizontal=width*.09f,vertical=width*.1f),
            style=TextStyle(color=poemInk,fontFamily=FontFamily.Serif,fontWeight=FontWeight.SemiBold,
                fontSize=TextUnit(width.value*.112f*perSp,TextUnitType.Sp),lineHeight=TextUnit(width.value*.138f*perSp,TextUnitType.Sp)),
            maxLines=4,overflow=TextOverflow.Ellipsis)
    }
}

/** A paper boat on a moonlit sea: an original drawing, made once per size, that never animates. */
@Composable internal fun MoonlitSeaArtwork(modifier:Modifier=Modifier) {
    Canvas(modifier.clearAndSetSemantics{}){
        val w=size.width;val h=size.height
        if(w<=1f||h<=1f)return@Canvas
        val horizon=h*.56f
        drawRect(Brush.verticalGradient(listOf(Color(0xFF131C30),Color(0xFF33425F),Color(0xFF7E7C92)),0f,horizon),size=Size(w,horizon))
        for(i in 0 until 70){val x=(i*7919%997)/997f*w;val y=(i*104729%991)/991f*horizon*.72f;drawCircle(Color.White.copy(alpha=.16f+(i*37%50)/100f),h*(.0022f+(i%4)*.0009f),Offset(x,y))}
        val moon=Offset(w*.7f,h*.24f);val m=h*.105f
        drawCircle(Brush.radialGradient(listOf(Color(0xFFF6F1E6).copy(alpha=.42f),Color.Transparent),moon,m*5f),m*5f,moon)
        drawCircle(Color(0xFFF6F1E6),m,moon)
        for((x,y,s) in listOf(Triple(-.32f,-.2f,.2f),Triple(.22f,.28f,.26f),Triple(.36f,-.3f,.12f)))drawCircle(Color(0xFFD9D3C8).copy(alpha=.6f),m*s,moon+Offset(m*x,m*y))
        // Far headlands, then the sea.
        fun land(points:List<Pair<Float,Float>>,color:Color)=drawPath(Path().apply{moveTo(points.first().first*w,horizon);points.forEach{lineTo(it.first*w,horizon-it.second*h)};lineTo(points.last().first*w,horizon);close()},color)
        land(listOf(0f to .1f,.08f to .135f,.17f to .09f,.27f to .11f,.4f to .035f,.52f to 0f),Color(0xFF39445F))
        land(listOf(.78f to 0f,.86f to .045f,.93f to .04f,1f to .08f),Color(0xFF424B66))
        drawRect(Brush.verticalGradient(listOf(Color(0xFF55607C),Color(0xFF1D2A40),Color(0xFF0C1422)),horizon,h),Offset(0f,horizon),Size(w,h-horizon))
        for(i in 0 until 26){
            val t=i/25f;val y=horizon+(h-horizon)*t*t*.96f+h*.008f
            val half=w*(.03f+.13f*t)*(.55f+(i*53%60)/100f);val shift=w*.022f*sin(i*2.1f)
            drawLine(Color(0xFFF6F1E6).copy(alpha=.6f*(1f-t*.75f)),Offset(moon.x-half+shift,y),Offset(moon.x+half+shift,y),h*(.003f+.006f*t),StrokeCap.Round)
            val x=(i*911%1000)/1000f*w
            drawLine(Color.White.copy(alpha=.07f+.05f*t),Offset(x,y),Offset(x+w*(.04f+.1f*t),y),h*.003f,StrokeCap.Round)
        }
        // The boat is folded from one sheet with lines of verse still on it.
        val b=Offset(w*.36f,h*.665f);val u=h*.17f
        fun p(x:Float,y:Float)=b+Offset(x*u,y*u)
        fun fill(color:Color,points:List<Offset>)=drawPath(Path().apply{points.forEachIndexed{i,q->if(i==0)moveTo(q.x,q.y) else lineTo(q.x,q.y)};close()},color)
        drawOval(Color.Black.copy(alpha=.3f),p(-1.15f,.42f),Size(u*2.3f,u*.26f))
        fill(Color(0xFFCFC9C4),listOf(p(-.5f,.08f),p(0f,-1f),p(0f,.2f)));fill(Color(0xFFF4EFE6),listOf(p(0f,-1f),p(.5f,.08f),p(0f,.2f)))
        fill(Color(0xFFF4EFE6),listOf(p(-1.25f,-.12f),p(0f,.12f),p(.72f,.5f),p(-.72f,.5f)));fill(Color(0xFFDDD7CF),listOf(p(1.25f,-.12f),p(0f,.12f),p(.72f,.5f)))
        for(i in 0..2)drawLine(Color(0xFF5B6378).copy(alpha=.55f),p(-.78f+i*.05f,.12f+i*.11f),p(-.12f+i*.12f,.2f+i*.1f),u*.028f,StrokeCap.Round)
        drawRect(Brush.verticalGradient(0f to Color.Black.copy(alpha=.12f),.4f to Color.Transparent,.66f to Color.Transparent,1f to Color.Black.copy(alpha=.6f)))
    }
}

/** First light over a valley, darkest where the day's quotation is printed. Drawn once per size, never animated. */
@Composable internal fun FirstLightArtwork(modifier:Modifier=Modifier) {
    Canvas(modifier.clearAndSetSemantics{}){
        val w=size.width;val h=size.height
        if(w<=1f||h<=1f)return@Canvas
        // The picture keeps its proportions at the top; a long quotation only lengthens the dark ground below it.
        val s=min(h,w*.72f);val sun=Offset(w*.72f,s*.34f)
        drawRect(Brush.verticalGradient(listOf(Color(0xFF26364C),Color(0xFF6B6680),Color(0xFFC09A93)),0f,s*.56f))
        drawCircle(Brush.radialGradient(listOf(Color(0xFFFBE7DA).copy(alpha=.75f),Color.Transparent),sun,s*.62f),s*.62f,sun)
        drawCircle(Color(0xFFFDF0E6),s*.062f,sun)
        fun ridge(base:Float,height:Float,phase:Float,color:Color)=drawPath(Path().apply{
            moveTo(0f,h)
            for(i in 0..48){val x=i/48f;val y=base-height*(.55f+.3f*sin(x*5.1f+phase)+.12f*sin(x*13.7f+phase*2.3f)+.05f*sin(x*31f+phase));lineTo(x*w,s*y)}
            lineTo(w,h);close()
        },color)
        ridge(.56f,.2f,.4f,Color(0xFF8D7F8E));ridge(.62f,.18f,2.2f,Color(0xFF63647A));ridge(.7f,.17f,4.1f,Color(0xFF3E475C));ridge(.8f,.16f,5.6f,Color(0xFF232C3C))
        for(i in 0..4){val b=Offset(w*(.4f+i*.045f),s*(.2f+(i%3)*.026f));val q=s*.012f
            drawPath(Path().apply{moveTo(b.x-q*1.6f,b.y-q);quadraticTo(b.x-q*.6f,b.y-q*1.2f,b.x,b.y);quadraticTo(b.x+q*.6f,b.y-q*1.2f,b.x+q*1.6f,b.y-q)},Color(0xFF1B2433),style=Stroke(s*.0045f,cap=StrokeCap.Round))}
        drawRect(Brush.verticalGradient(listOf(Color.Black.copy(alpha=.16f),Color.Transparent),0f,s*.3f))
        drawRect(Brush.verticalGradient(listOf(Color.Transparent,Color(0xFF10161F).copy(alpha=.86f)),s*.3f,s*.86f))
    }
}
