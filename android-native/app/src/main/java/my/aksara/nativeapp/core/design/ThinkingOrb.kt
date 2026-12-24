package my.aksara.nativeapp.core.design

import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTag
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/** One shape per kind of work, so the state can be told apart without reading the word beside it. */
internal enum class OrbShape { SPHERE, ORBIT, SPIRAL, GRID, WAVE, BARS }

/** Dots of the orb as x, y in -1..1 and a depth in 0..1. Every shape has the same dots, so one can turn into another. */
internal object OrbGeometry {
    const val DOTS=25
    const val STRIDE=3
    private const val TURN=(2*PI).toFloat()
    /** [t] runs from 0 to 1 and joins without a jump. */
    fun fill(shape:OrbShape,t:Float,out:FloatArray){
        for(i in 0 until DOTS){
            val f=i/(DOTS-1f)
            var x:Float;var y:Float;var z:Float
            when(shape){
                OrbShape.SPHERE->{
                    y=1f-2f*(i+.5f)/DOTS
                    val radius=sqrt(1f-y*y);val angle=i*2.39996f+t*TURN
                    x=cos(angle)*radius;z=(sin(angle)*radius+1f)/2f
                }
                OrbShape.ORBIT->{
                    // One bright head with a fading tail, circling a still centre.
                    val centre=i<5
                    if(centre){val a=i*TURN/5f;x=cos(a)*.2f;y=sin(a)*.2f;z=.55f}
                    else{val k=(i-5)/19f;val a=t*TURN-k*4.7f;x=cos(a)*.92f;y=sin(a)*.92f;z=1f-k*.95f}
                }
                OrbShape.SPIRAL->{
                    // Runs inwards: something is being brought back.
                    val r=1f-((f+t)%1f);val a=r*TURN*1.25f+i%2*(TURN/2f)
                    x=cos(a)*r*.95f;y=sin(a)*r*.95f;z=1f-kotlin.math.abs(r-.5f)*1.7f
                }
                OrbShape.GRID->{
                    val col=i%5;val row=i/5
                    x=(col-2)*.42f;y=(row-2)*.42f;z=.25f+.75f*(.5f+.5f*sin(t*TURN-(col+row)*.8f))
                }
                OrbShape.WAVE->{
                    // A line being written from left to right.
                    x=-1f+2f*f;y=sin(f*TURN*1.25f-t*TURN)*.42f
                    val head=(f-t+1f)%1f
                    z=.4f+.6f*head
                }
                OrbShape.BARS->{
                    val col=i%5;val row=i/5
                    val height=.35f+.65f*kotlin.math.abs(sin(t*TURN+col*1.15f))
                    x=(col-2)*.44f;y=(row-2)*.44f*height;z=.55f+.45f*height
                }
            }
            out[i*STRIDE]=x;out[i*STRIDE+1]=y;out[i*STRIDE+2]=z.coerceIn(0f,1f)
        }
    }
}

/** Plain ink only. With animations off it is a still shape that still tells the state. */
@Composable internal fun ThinkingOrb(shape:OrbShape,modifier:Modifier=Modifier){
    val motion=aksaraMotionAllowed()
    val ink=uiExternalStatusTextColor(AksaraUnifiedGlass.primary)
    val phase:State<Float> =if(motion)rememberInfiniteTransition(label="orb").animateFloat(0f,1f,infiniteRepeatable(tween(2600,easing=LinearEasing)),label="orb phase")
        else remember{mutableFloatStateOf(.3f)}
    var from by remember{mutableStateOf(shape)}
    var to by remember{mutableStateOf(shape)}
    val morph=remember{Animatable(1f)}
    LaunchedEffect(shape,motion){
        if(shape!=to){from=to;to=shape;morph.snapTo(0f)}
        if(motion)morph.animateTo(1f,tween(AksaraMotionTokens.entranceMs*2,easing=FastOutSlowInEasing)) else morph.snapTo(1f)
    }
    val a=remember{FloatArray(OrbGeometry.DOTS*OrbGeometry.STRIDE)}
    val b=remember{FloatArray(OrbGeometry.DOTS*OrbGeometry.STRIDE)}
    // Read only while drawing: a turning orb never recomposes the island.
    Canvas(modifier.semantics{testTag="thinking-orb-"+shape.name.lowercase()}){
        val m=morph.value
        OrbGeometry.fill(to,phase.value,b)
        if(m<1f)OrbGeometry.fill(from,phase.value,a)
        val reach=size.minDimension*.44f
        val dot=size.minDimension*.055f
        for(i in 0 until OrbGeometry.DOTS){
            fun at(k:Int):Float{val target=b[i*OrbGeometry.STRIDE+k];return if(m<1f)a[i*OrbGeometry.STRIDE+k]*(1f-m)+target*m else target}
            val z=at(2)
            drawCircle(ink.copy(alpha=ink.alpha*(.25f+.75f*z)),dot*(.6f+.55f*z),Offset(size.width/2f+at(0)*reach,size.height/2f+at(1)*reach))
        }
    }
}
