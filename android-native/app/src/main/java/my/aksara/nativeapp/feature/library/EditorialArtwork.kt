package my.aksara.nativeapp.feature.library

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.TextUnitType
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/** Authored line motifs shared by generated covers and the Words of Wisdom categories. */
internal enum class EditorialMotif { COLUMNS, HORIZON, SPIRAL, ENSO, MEANDER, PRISM, ORBITS, STAR }

/** Cloth and ink of one generated cover. Both are fixed colours: a book keeps its binding in every theme. */
internal data class CoverDesign(val cloth:Long,val ink:Long,val motif:EditorialMotif,val title:String,val author:String)

private val coverCloths=longArrayOf(0xFF2E4238,0xFF5A2A2C,0xFF39424C,0xFF4B3A2E,0xFF46344A,0xFF303030,0xFF505437,0xFF6A4534)
private const val COVER_INK=0xFFF1E9DC
// A cover follows from its position here, so a motif added for the wisdom shelves stays out.
private val coverMotifs=EditorialMotif.entries-EditorialMotif.STAR

/** The same book always gets the same cover; nothing on it claims to be the original binding. */
internal fun generatedCover(id:Int,title:String,author:String):CoverDesign {
    val seed=(id*31+title.fold(7){sum,letter->sum*31+letter.code}).ushr(1)
    return CoverDesign(coverCloths[seed%coverCloths.size],COVER_INK,
        coverMotifs[(seed/coverCloths.size)%coverMotifs.size],
        title.trim().ifBlank{"#$id"},author.trim())
}

internal fun DrawScope.drawEditorialMotif(motif:EditorialMotif,ink:Color,center:Offset,radius:Float,stroke:Float=radius*.045f) {
    val line=Stroke(stroke,cap=StrokeCap.Round,join=StrokeJoin.Round)
    fun polar(angle:Float,distance:Float)=center+Offset(cos(angle)*distance,sin(angle)*distance)
    when(motif) {
        EditorialMotif.COLUMNS->{
            drawLine(ink,center+Offset(-radius,-radius*.62f),center+Offset(radius,-radius*.62f),stroke)
            drawPath(Path().apply{moveTo(center.x-radius,center.y-radius*.62f);lineTo(center.x,center.y-radius*1.05f);lineTo(center.x+radius,center.y-radius*.62f)},ink,style=line)
            for(i in -2..2){
                val x=center.x+i*radius*.4f
                drawLine(ink,Offset(x-radius*.07f,center.y-radius*.5f),Offset(x-radius*.07f,center.y+radius*.72f),stroke)
                drawLine(ink,Offset(x+radius*.07f,center.y-radius*.5f),Offset(x+radius*.07f,center.y+radius*.72f),stroke)
            }
            drawLine(ink,center+Offset(-radius,radius*.86f),center+Offset(radius,radius*.86f),stroke)
        }
        EditorialMotif.HORIZON->{
            drawCircle(ink,radius*.42f,center+Offset(0f,-radius*.18f),style=line)
            for(i in 0..5){
                val half=radius*(1f-i*.13f);val y=center.y+radius*(.34f+i*.13f)
                drawLine(ink,Offset(center.x-half,y),Offset(center.x+half,y),stroke)
            }
        }
        EditorialMotif.SPIRAL->{
            val path=Path()
            for(i in 0..180){
                val p=polar(i/180f*7f*PI.toFloat(),radius*i/180f)
                if(i==0)path.moveTo(p.x,p.y) else path.lineTo(p.x,p.y)
            }
            drawPath(path,ink,style=line)
        }
        EditorialMotif.ENSO->{
            drawArc(ink,-50f,318f,false,center-Offset(radius*.86f,radius*.86f),Size(radius*1.72f,radius*1.72f),
                style=Stroke(stroke*2.6f,cap=StrokeCap.Round))
            drawArc(ink.copy(alpha=ink.alpha*.45f),-38f,280f,false,center-Offset(radius*.74f,radius*.74f),Size(radius*1.48f,radius*1.48f),style=line)
        }
        EditorialMotif.MEANDER->{
            val cell=radius*.5f
            for(row in -1..1)for(column in -2..1){
                val x=center.x+column*cell;val y=center.y+row*cell*1.18f-cell*.45f
                drawPath(Path().apply{
                    moveTo(x,y+cell*.9f);lineTo(x,y);lineTo(x+cell*.8f,y);lineTo(x+cell*.8f,y+cell*.64f)
                    lineTo(x+cell*.32f,y+cell*.64f);lineTo(x+cell*.32f,y+cell*.32f);moveTo(x,y+cell*.9f);lineTo(x+cell,y+cell*.9f)
                },ink,style=line)
            }
        }
        EditorialMotif.PRISM->{
            val corners=(0..5).map{polar((it*60f-90f)*PI.toFloat()/180f,radius*.95f)}
            corners.forEachIndexed{index,p->
                drawLine(ink,p,corners[(index+1)%6],stroke,StrokeCap.Round)
                drawLine(ink.copy(alpha=ink.alpha*.6f),p,corners[(index+2)%6],stroke*.7f,StrokeCap.Round)
                if(index%2==0)drawLine(ink,p,center,stroke,StrokeCap.Round)
            }
        }
        EditorialMotif.ORBITS->{
            drawCircle(ink,radius*.6f,center+Offset(-radius*.34f,0f),style=line)
            drawCircle(ink,radius*.6f,center+Offset(radius*.34f,0f),style=line)
            drawCircle(ink,radius*.07f,center)
        }
        EditorialMotif.STAR->{
            // Two squares, one turned an eighth of a circle: the star of Islamic geometry.
            for(turn in floatArrayOf(0f,45f))drawPath(Path().apply{
                for(corner in 0..3){val p=polar((corner*90f+turn)*PI.toFloat()/180f,radius*.95f);if(corner==0)moveTo(p.x,p.y) else lineTo(p.x,p.y)};close()
            },ink,style=line)
            drawCircle(ink,radius*.5f,center,style=line)
            drawCircle(ink,radius*.07f,center)
        }
    }
}

/** A bound cover drawn from the book's own title and author, used until or instead of the published image. */
@Composable internal fun GeneratedBookCover(design:CoverDesign,modifier:Modifier=Modifier) {
    val ink=Color(design.ink)
    BoxWithConstraints(modifier.semantics{contentDescription=design.title}) {
        val width=maxWidth
        // The title is part of the drawn binding, so it scales with the cover instead of the reader's font size.
        val perSp=1f/androidx.compose.ui.platform.LocalDensity.current.fontScale
        fun size(fraction:Float)=TextUnit(width.value*fraction*perSp,TextUnitType.Sp)
        Canvas(Modifier.fillMaxSize()){
            val cloth=Color(design.cloth)
            drawRect(cloth)
            // Cloth weave and the darker hinge along the spine.
            val step=max(3f,this.size.width/70f)
            var x=0f
            while(x<this.size.width){drawLine(Color.Black.copy(alpha=.05f),Offset(x,0f),Offset(x,this.size.height),1f);x+=step}
            drawRect(Brush.horizontalGradient(0f to Color.Black.copy(alpha=.34f),.05f to Color.Black.copy(alpha=.08f),.075f to Color.White.copy(alpha=.10f),.1f to Color.Transparent,1f to Color.Black.copy(alpha=.12f)))
            val inset=this.size.width*.1f
            val frame=Rect(inset*1.35f,inset,this.size.width-inset*.8f,this.size.height-inset)
            drawRect(ink.copy(alpha=.55f),frame.topLeft,frame.size,style=Stroke(this.size.width*.008f))
            drawRect(ink.copy(alpha=.3f),frame.topLeft+Offset(inset*.22f,inset*.22f),Size(frame.width-inset*.44f,frame.height-inset*.44f),style=Stroke(this.size.width*.005f))
            drawEditorialMotif(design.motif,ink.copy(alpha=.82f),Offset(frame.center.x,frame.top+frame.height*.7f),min(frame.width,frame.height)*.24f)
        }
        Column(Modifier.fillMaxWidth().padding(start=width*.17f,end=width*.12f,top=width*.2f).clearAndSetSemantics{},horizontalAlignment=Alignment.CenterHorizontally){
            BasicText(design.title,style=TextStyle(color=ink,fontFamily=FontFamily.Serif,fontWeight=FontWeight.SemiBold,fontSize=size(.098f),lineHeight=size(.12f),textAlign=TextAlign.Center),maxLines=4,overflow=TextOverflow.Ellipsis)
            if(design.author.isNotBlank()){
                Spacer(Modifier.height(width*.045f))
                BasicText(design.author,style=TextStyle(color=ink.copy(alpha=.8f),fontFamily=FontFamily.Serif,fontSize=size(.062f),lineHeight=size(.08f),textAlign=TextAlign.Center),maxLines=2,overflow=TextOverflow.Ellipsis)
            }
        }
    }
}

private fun spineTone(seed:Int):Color {
    val tones=longArrayOf(0xFF6B4632,0xFF4F3226,0xFF7C5A43,0xFF3F4A40,0xFF5B2F2C,0xFF8A6D54,0xFF40372F,0xFF55483B,0xFF724036)
    return Color(tones[(seed*2654435 ushr 5 and 0x7fffffff)%tones.size])
}

/**
 * The reading hall: an original one-point perspective drawing (vault, two walls of shelves, a window at the far end),
 * so the hero needs no photograph, licence or download. It is drawn once per size and never animates.
 */
@Composable internal fun LibraryHallArtwork(modifier:Modifier=Modifier) {
    Canvas(modifier.clearAndSetSemantics{}){drawLibraryHall()}
}

private fun DrawScope.drawLibraryHall() {
    val w=size.width;val h=size.height
    if(w<=1f||h<=1f)return
    val eye=Offset(w*.5f,h*.55f)
    val half=max(w*.62f,h*.9f);val floor=h*.62f;val spring=-h*.42f;val rise=h*.62f
    fun at(x:Float,y:Float,z:Float)=Offset(eye.x+x/z,eye.y+y/z)
    fun quad(a:Offset,b:Offset,c:Offset,d:Offset,color:Color)=drawPath(Path().apply{moveTo(a.x,a.y);lineTo(b.x,b.y);lineTo(c.x,c.y);lineTo(d.x,d.y);close()},color)
    val far=7.4f
    fun glow(z:Float)=((z-1f)/(far-1f)).coerceIn(0f,1f)
    fun lit(color:Color,z:Float)=lerp(lerp(color,Color(0xFF1C1310),.48f),lerp(color,Color(0xFFE9D9C3),.22f),glow(z))
    drawRect(Color(0xFF1C1310))
    val depths=floatArrayOf(.72f,1f,1.35f,1.85f,2.6f,3.7f,5.2f,far)
    // Vault: one band per bay, with a rib in front of each.
    fun arch(z:Float,steps:Int=18)=(0..steps).map{i->val a=PI.toFloat()*(1f-i/steps.toFloat());at(cos(a)*half,spring-sin(a)*rise,z)}
    for(bay in 0 until depths.size-1){
        val near=arch(depths[bay]);val back=arch(depths[bay+1])
        for(i in 0 until near.size-1){
            val shade=if((i+bay)%2==0)Color(0xFF5E4331) else Color(0xFF553B2B)
            quad(near[i],near[i+1],back[i+1],back[i],lit(shade,depths[bay+1]))
        }
        val rib=Path().apply{near.forEachIndexed{i,p->if(i==0)moveTo(p.x,p.y) else lineTo(p.x,p.y)}}
        drawPath(rib,lit(Color(0xFF8B6A50),depths[bay]),style=Stroke(h*.022f/depths[bay]))
    }
    // Floor boards run to the vanishing point.
    quad(at(-half,floor,depths[0]),at(half,floor,depths[0]),at(half,floor,far),at(-half,floor,far),Color(0xFF3A2720))
    for(i in -7..7)drawLine(Color.Black.copy(alpha=.22f),at(half*i/7f,floor,depths[0]),at(half*i/7f,floor,far),h*.003f)
    // Both walls: seven shelves of books per bay, a post between bays and a gallery rail halfway up.
    val rows=7
    for(side in intArrayOf(-1,1))for(bay in depths.size-2 downTo 0){
        val z0=depths[bay];val z1=depths[bay+1];val x=side*half
        quad(at(x,spring,z0),at(x,spring,z1),at(x,floor,z1),at(x,floor,z0),lit(Color(0xFF33211A),z1))
        for(row in 0 until rows){
            val top=spring+(floor-spring)*(row+.1f)/rows;val bottom=spring+(floor-spring)*(row+.92f)/rows
            val books=16
            for(book in 0 until books){
                val seed=(bay+1)*7919+row*131+book*17+side
                val height=.12f+(seed*37%23)/100f
                fun depth(f:Float)=1f/(1f/z0+(1f/z1-1f/z0)*(.05f+.9f*f))
                val a=depth(book/books.toFloat());val b=depth((book+.88f)/books)
                val y=top+(bottom-top)*height
                quad(at(x,y,a),at(x,y,b),at(x,bottom,b),at(x,bottom,a),lit(spineTone(seed),z1))
            }
            drawLine(lit(Color(0xFF7A5740),z1),at(x,bottom,z0),at(x,bottom,z1),h*.009f/z0,StrokeCap.Butt)
        }
        val rail=spring+(floor-spring)*3f/rows
        drawLine(lit(Color(0xFF9A7658),z1),at(x*.93f,rail,z0),at(x*.93f,rail,z1),h*.014f/z0)
        drawLine(lit(Color(0xFF8B6A50),z0),at(x,spring,z0),at(x,floor,z0),h*.04f/z0)
    }
    // Far wall and its window; the window is the only light in the room.
    val wall=arch(far,24)
    drawPath(Path().apply{
        val left=at(-half,floor,far);val right=at(half,floor,far)
        moveTo(left.x,left.y);wall.forEach{lineTo(it.x,it.y)};lineTo(right.x,right.y);close()
    },Color(0xFF8C7159))
    val windowWidth=half/far*.66f;val sill=eye.y+floor/far*.35f;val shoulder=eye.y+spring/far*.9f
    val window=Path().apply{
        moveTo(eye.x-windowWidth,sill);lineTo(eye.x-windowWidth,shoulder)
        quadraticTo(eye.x-windowWidth*.86f,shoulder-windowWidth*1.05f,eye.x,shoulder-windowWidth*1.5f)
        quadraticTo(eye.x+windowWidth*.86f,shoulder-windowWidth*1.05f,eye.x+windowWidth,shoulder);lineTo(eye.x+windowWidth,sill);close()
    }
    drawPath(window,Brush.verticalGradient(listOf(Color(0xFFFFFDF7),Color(0xFFEFE3D0)),shoulder-windowWidth*1.5f,sill))
    val mullion=Color(0xFF6D5643);val thin=max(1f,windowWidth*.06f)
    for(i in -1..1)drawLine(mullion,Offset(eye.x+windowWidth*.5f*i,sill),Offset(eye.x+windowWidth*.5f*i,shoulder-windowWidth*(if(i==0)1.45f else 1.05f)),thin)
    for(i in 1..3)drawLine(mullion,Offset(eye.x-windowWidth,sill+(shoulder-sill)*i/3f),Offset(eye.x+windowWidth,sill+(shoulder-sill)*i/3f),thin)
    // Daylight on the floor, then a long table with reading lamps.
    quad(at(-half*.3f,floor,far),at(half*.3f,floor,far),at(half*.52f,floor,1f),at(-half*.52f,floor,1f),Color(0xFFF3E4CE).copy(alpha=.14f))
    val tableTop=floor*.66f;val tableHalf=half*.17f
    quad(at(-tableHalf,tableTop,1.7f),at(tableHalf,tableTop,1.7f),at(tableHalf,tableTop,5f),at(-tableHalf,tableTop,5f),Color(0xFF6B4632))
    quad(at(-tableHalf,tableTop,1.7f),at(tableHalf,tableTop,1.7f),at(tableHalf,tableTop+floor*.06f,1.7f),at(-tableHalf,tableTop+floor*.06f,1.7f),Color(0xFF3D281F))
    for(leg in intArrayOf(-1,1))drawLine(Color(0xFF2B1B15),at(leg*tableHalf*.9f,tableTop,1.7f),at(leg*tableHalf*.9f,floor,1.7f),h*.012f)
    for(z in floatArrayOf(4.2f,3f,2.15f)){
        val base=at(0f,tableTop,z);val shade=at(0f,tableTop-h*.12f,z);val r=h*.036f/z*1.4f
        drawLine(Color(0xFF2B1B15),base,shade,h*.008f/z*1.6f)
        drawCircle(Brush.radialGradient(listOf(Color(0xFFFFE9CB).copy(alpha=.5f),Color.Transparent),shade,r*5f),r*5f,shade)
        drawArc(Color(0xFF3F4A40),180f,180f,true,shade-Offset(r*1.5f,r),Size(r*3f,r*2f))
    }
    val source=Offset(eye.x,shoulder)
    drawCircle(Brush.radialGradient(listOf(Color(0xFFFFF6E6).copy(alpha=.42f),Color.Transparent),source,h*.62f),h*.62f,source)
    // The lower edge carries the caption, so it is darkened for contrast.
    drawRect(Brush.verticalGradient(0f to Color.Black.copy(alpha=.18f),.45f to Color.Transparent,1f to Color.Black.copy(alpha=.62f)))
}
