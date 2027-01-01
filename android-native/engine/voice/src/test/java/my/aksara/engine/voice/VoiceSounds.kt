package my.aksara.engine.voice

import java.util.Random
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/** Sounds for the voice tests: two real Malay sentences, and rooms made from a fixed seed. 16 kHz, -1 to 1. */
internal object VoiceSounds {
    const val HZ=16_000
    fun sentence(name:String):FloatArray {
        val wav=requireNotNull(javaClass.getResourceAsStream("/voice/$name.wav")).use{it.readBytes()}
        val start=String(wav,0,minOf(wav.size,4_096),Charsets.ISO_8859_1).indexOf("data")+8
        return level(FloatArray((wav.size-start)/2){((wav[start+it*2+1].toInt() shl 8) or (wav[start+it*2].toInt() and 255)).toShort()/32768f},-26.0)
    }
    fun rms(x:FloatArray)=sqrt(x.sumOf{(it*it).toDouble()}/x.size)
    fun level(x:FloatArray,db:Double):FloatArray {
        val by=(10.0.pow(db/20)/rms(x).coerceAtLeast(1e-9)).toFloat()
        return FloatArray(x.size){(x[it]*by).coerceIn(-1f,1f)}
    }
    fun gain(x:FloatArray,db:Double)=10.0.pow(db/20).toFloat().let{by->FloatArray(x.size){i->x[i]*by}}
    operator fun FloatArray.rangeTo(next:FloatArray)=this+next
    fun mix(a:FloatArray,b:FloatArray)=FloatArray(a.size){(a[it]+b[it%b.size]).coerceIn(-1f,1f)}
    fun quiet(seconds:Double)=Random(1).let{r->FloatArray((seconds*HZ).toInt()){(r.nextGaussian()*2e-4).toFloat()}}

    private fun low(x:FloatArray,a:Float):FloatArray {var y=0f;return FloatArray(x.size){y+=a*(x[it]-y);y}}
    private fun white(seconds:Double,seed:Long)=Random(seed).let{r->FloatArray((seconds*HZ).toInt()){r.nextGaussian().toFloat()}}
    /** Air and blades: broad low noise with the hum of a motor. */
    fun fan(seconds:Double)=level(low(white(seconds,2),.12f).also{x->
        for(i in x.indices){val t=i.toDouble()/HZ;x[i]+=(.12*sin(2*PI*92*t)+.06*sin(2*PI*184*t)+.03*sin(2*PI*50*t)).toFloat()
            x[i]*=(1+.25*sin(2*PI*6.5*t)).toFloat()}
    },-30.0)
    fun airConditioner(seconds:Double)=level(low(white(seconds,3),.05f),-32.0)
    fun wind(seconds:Double)=level(low(low(white(seconds,4),.03f),.05f).also{x->
        val gusts=low(white(seconds,5),.0004f);val most=gusts.maxOf{abs(it)}
        for(i in x.indices)x[i]*=(abs(gusts[i])/most).let{it*it}
    },-26.0)
    /** Knocks, keys and dishes. */
    fun household(seconds:Double)=quiet(seconds).also{x->
        val r=Random(6);var at=HZ/3
        while(at<x.size-HZ/2){
            val hz=300+r.nextInt(3_500);val fade=40.0+r.nextInt(300);val loud=.1+.4*r.nextDouble()
            for(i in 0 until HZ/4)x[at+i]=(x[at+i]+loud*exp(-i/fade)*(sin(2*PI*hz*i/HZ)+.5*r.nextGaussian())).toFloat().coerceIn(-1f,1f)
            at+=HZ/8+r.nextInt(HZ)
        }
    }
    /** What a hands-free Bluetooth link leaves of a sound: 300 to 3400 Hz and eight bits. */
    fun bluetooth(x:FloatArray):FloatArray {
        var y=x;repeat(3){val bass=low(y,.11f);val kept=y;y=FloatArray(y.size){kept[it]-bass[it]}}
        repeat(3){y=low(y,.75f)}
        return FloatArray(y.size){Math.round(y[it]*2048)/2048f}
    }
    fun pcm(x:FloatArray)=ByteArray(x.size*2).also{out->x.forEachIndexed{i,v->
        val s=(v*32767).toInt().coerceIn(-32768,32767);out[i*2]=s.toByte();out[i*2+1]=(s shr 8).toByte()}}

    val detectorModel:ByteArray by lazy{java.io.File(System.getProperty("aksara.speechDetector")).readBytes()}
    fun detector()=SileroSpeechDetector(detectorModel)
}
