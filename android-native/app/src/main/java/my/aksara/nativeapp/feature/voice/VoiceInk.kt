package my.aksara.nativeapp.feature.voice

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.floor
import kotlin.math.sin
import kotlinx.coroutines.flow.first

/** The strokes of a pen that is moved by a voice: how loud it was, for as far back as the line reaches. Nothing is made up; silence is a thin straight line. */
internal class InkLine(private val length:Int=64) {
    private val loud=FloatArray(length)
    private var written=0L
    private var time=0.0
    private var pen=0f
    /** How far the pen is between two entries, 0 to 1. */
    var between=0f;private set
    /** The whole line is as thin as silence. */
    val still:Boolean get()=loud.all{it<.004f}

    fun write(seconds:Double,level:Float){
        time+=seconds.coerceIn(0.0,.1)
        // Quick to rise and slower to fall, as a hand is.
        val now=level.coerceIn(0f,1f)
        pen+=(now-pen)*(1-Math.exp(-seconds.coerceIn(0.0,.1)*if(now>pen)22.0 else 7.0)).toFloat()
        while(time>=STEP){time-=STEP;loud[(written++%length).toInt()]=pen}
        between=(time/STEP).toFloat()
    }
    private fun entry(back:Int):Float=if(back !in 0 until length||back>=written)0f else loud[((written-1-back)%length).toInt()]
    /** How loud it was [age] entries ago; 0 is where the pen is. */
    fun loudness(age:Float):Float {
        val back=age-between
        if(back<0f)return entry(0)+(pen-entry(0))*-back
        val at=floor(back).toInt();val part=back-at
        val soft=part*part*(3-2*part)
        return entry(at)+(entry(at+1)-entry(at))*soft
    }
    /** The wave belongs to the moment it was written in, so it travels away from the pen without changing. */
    fun wave(age:Float):Float {
        val moment=(written%WAVES)-1+between-age
        return (sin(moment*2*PI*7/WAVES)*.62+sin(moment*2*PI*17/WAVES+1)*.30).toFloat()
    }
    companion object{const val STEP=.045;private const val WAVES=80L}
}

/** What is said, as ink: loud words are thick and swing wide. The red seal is where the pen is. */
@Composable internal fun VoiceInk(level:()->Float,motion:Boolean,ink:Color,halo:Color,modifier:Modifier=Modifier){
    val line=remember{InkLine()}
    var frame by remember{mutableLongStateOf(0L)}
    val latest by rememberUpdatedState(level)
    if(motion)LaunchedEffect(line){
        while(true){
            var last=withFrameNanos{it}
            do withFrameNanos{now->line.write((now-last)/1e9,latest());last=now;frame=now} while(!line.still||latest()>.004f)
            // Nothing is drawn again while nobody speaks.
            snapshotFlow{latest()}.first{it>.004f}
        }
    }
    val shape=remember{Path()}
    Canvas(modifier){
        frame
        val seal=13.dp.toPx();val middle=size.height/2;val reach=size.width-seal
        if(reach<=0f)return@Canvas
        val swing=(size.height-seal)/2*.92f
        val points=(reach/2.dp.toPx()).toInt().coerceIn(24,200)
        fun age(part:Float)=(1-part)*AGES
        fun draw(extra:Float,colour:Color){
            shape.rewind()
            for(side in 0..1)for(n in 0..points){
                val part=(if(side==0)n else points-n)/points.toFloat()
                val loud=line.loudness(age(part));val wave=line.wave(age(part))
                // Old ink runs thin towards the left end; the pen holds the line at the right.
                val fade=(part*5).coerceAtMost(1f)
                val y=middle+wave*loud*swing*fade
                val half=(.7.dp.toPx()+loud*4.6.dp.toPx()*(.55f+.45f*wave))*(.35f+.65f*fade)+extra
                val edge=if(side==0)y-half else y+half
                if(side==0&&n==0)shape.moveTo(part*reach,edge) else shape.lineTo(part*reach,edge)
            }
            shape.close();drawPath(shape,colour)
        }
        if(halo.alpha>0f)for(step in 3 downTo 1)draw(step*1.3.dp.toPx(),halo)
        draw(0f,ink)
        val tip=middle+line.wave(0f)*line.loudness(0f)*swing
        drawRoundRect(SEAL,Offset(reach,tip-seal/2),Size(seal,seal),CornerRadius(2.5.dp.toPx()))
    }
}
private const val AGES=44f
/** The red of the seal in Aksara's own mark. */
private val SEAL=Color(0xFFB32635)
