package my.aksara.nativeapp.feature.graph

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.sin
import kotlin.random.Random

/** Bisik on the web: he sits in the middle, leaps from thread to thread now and then, and comes home. Places are in dp. */
internal class GraphBisik(private val silk:GraphSilk,seed:Int=5) {
    private val random=Random(seed)
    /** The thread he sits on, or that is under him while he flies. */
    var x=0f;private set
    var y=0f;private set
    /** How high he is over the web. */
    var lift=0f;private set
    /** Leaning into the leap, in degrees; he is never upside down. */
    var lean=0f;private set
    /** Which moment of the picture shows him now. */
    var moment=0;private set
    /** A thread thrown to where he goes: how much of the way it has gone, from 0 to 1. */
    var thread=0f;private set
    var preyX=0f;private set
    var preyY=0f;private set
    /** Whether he has reached what he was sent to. */
    var arrived by mutableStateOf(false);private set
    val sitting get()=leap>=1f

    private var fromX=0f;private var fromY=0f;private var toX=0f;private var toY=0f;private var goalX=0f;private var goalY=0f
    private var leap=1f;private var long=LEAP;private var rest=2.2f;private var visits=0;private var hunting=false
    private var blink=1.6f;private var glad=0f

    private fun leapTo(tx:Float,ty:Float,seconds:Float){fromX=x;fromY=y;toX=tx;toY=ty;leap=0f;long=seconds}
    /** Goes to what was touched, in one leap along a thread that he throws there first. */
    fun hunt(tx:Float,ty:Float){hunting=true;arrived=false;preyX=tx;preyY=ty;thread=0f;leap=1f;lift=0f;lean=0f;glad=0f}
    /** Lets go of it and leaps home. */
    fun release(){if(!hunting)return;hunting=false;arrived=false;thread=0f;rest=.4f;goalX=0f;goalY=0f;visits=0}

    private fun next(){
        if(hunting){if(thread>=1f&&!arrived)leapTo(preyX,preyY,.8f);return}
        val far=hypot(goalX-x,goalY-y)
        if(far<1f){
            // Where he wanted to go. Home is every third place, and he stays there longest.
            visits++
            if(visits%3==0||silk.rings<2){goalX=0f;goalY=0f}
            else{val at=random.nextInt(silk.threads);val ring=min(silk.rings-1,1+random.nextInt(6));goalX=silk.x(at,ring);goalY=silk.y(at,ring)}
            if(hypot(goalX-x,goalY-y)<1f){rest=1f;return}
        }
        val left=hypot(goalX-x,goalY-y);if(left<=REACH){leapTo(goalX,goalY,LEAP);return}
        val (hx,hy)=silk.hold(x+(goalX-x)*REACH/left,y+(goalY-y)*REACH/left,14f);leapTo(hx,hy,LEAP)
    }
    /** [seconds] since the last one. A long pause is not caught up with. */
    fun step(seconds:Float){
        val dt=seconds.coerceIn(0f,.05f);if(dt<=0f)return
        if(hunting&&thread<1f)thread=min(1f,thread+dt/.26f)
        if(leap<1f){
            leap=min(1f,leap+dt/long)
            // He gathers himself, flies, and gives way when he lands.
            val fly=((leap-.3f)/.36f).coerceIn(0f,1f);val way=fly*fly*(3-2*fly);val far=hypot(toX-fromX,toY-fromY)
            x=fromX+(toX-fromX)*way;y=fromY+(toY-fromY)*way;lift=4*fly*(1-fly)*(9f+far*.14f);lean=sin(fly*Math.PI.toFloat())*((toX-fromX)/5f).coerceIn(-9f,9f)
            moment=LEAPS.first+min(LEAPS.last-LEAPS.first,(leap*(LEAPS.last-LEAPS.first+1)).toInt())
            if(hunting&&fly>=1f&&!arrived){arrived=true;thread=0f}
            if(leap>=1f){lift=0f;lean=0f;moment=0;val there=hypot(goalX-x,goalY-y)<1f
                rest=if(hunting)0f else if(!there).12f else if(hypot(x,y)<1f)4f+random.nextFloat()*4 else .9f+random.nextFloat()*1.4f
                if(there&&!hunting||arrived)glad=if(random.nextInt(2)==0||arrived)1f else 0f}
            return
        }
        if(hunting&&!arrived){moment=0;next();return}
        if(glad>0f){glad-=dt/.9f;val part=1-glad.coerceIn(0f,1f);val up=min(1f,4*min(part,1-part));moment=if(up<=.1f)0 else GLAD.first+min(3,(up*4).toInt())}
        else{blink-=dt;moment=if(blink>0f)0 else if(blink>-.04f)1 else if(blink>-.13f)2 else if(blink>-.19f)3 else{blink=2f+random.nextFloat()*3;0}}
        if(!hunting){rest-=dt;if(rest<=0f&&glad<=0f)next()}
    }
    companion object {
        /** tools/living/bisik_web.py: twenty moments in rows of five. 0 sits, 1 to 3 blink. */
        private val LEAPS=4..15;private val GLAD=16..19
        private const val ROW=5;private const val LEAP=1.05f
        /** The longest ordinary leap. */
        const val REACH=38f
        /** How wide one picture is on the web; he himself is about 49 high. */
        const val WIDE=58f
        /** Draws him on the web, whose dp are the units here. */
        fun DrawScope.draw(bisik:GraphBisik,picture:ImageBitmap){
            val cell=picture.width/ROW;val at=bisik.moment
            val left=bisik.x-WIDE/2;val top=bisik.y-bisik.lift-WIDE/2
            rotate(bisik.lean,Offset(bisik.x,bisik.y-bisik.lift)){
                // The picture is placed in its own pixels, so that it is as exact as the web under it.
                val scale=WIDE/cell
                drawContext.transform.translate(left,top);drawContext.transform.scale(scale,scale,Offset.Zero)
                drawImage(picture,IntOffset(at%ROW*cell,at/ROW*cell),IntSize(cell,cell),IntOffset.Zero,IntSize(cell,cell),filterQuality=androidx.compose.ui.graphics.FilterQuality.Medium)
            }
        }
    }
}
