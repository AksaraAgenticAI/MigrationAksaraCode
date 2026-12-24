package my.aksara.nativeapp.feature.writing

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.SoundPool
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.sin
import kotlin.random.Random
import my.aksara.nativeapp.core.design.AksaraFeedback
import my.aksara.nativeapp.core.design.AksaraSoundPolicy

internal enum class MachineSound(val volume:Float) { KEY_A(.5f),KEY_B(.5f),KEY_C(.5f),SPACE(.42f),BACK(.34f),RETURN(.5f),BELL(.42f) }

/** The machine's sounds, computed from noise bursts and decaying partials. No recording is used or shipped. */
internal object TypewriterPcm {
    const val RATE=22_050
    private class Voice(seconds:Float){
        val samples=FloatArray((RATE*seconds).toInt())
        fun tone(at:Float,frequency:Float,level:Float,decay:Float){
            val start=(at*RATE).toInt()
            for(i in start until samples.size){val t=(i-start)/RATE.toFloat();samples[i]+=(sin(2.0*PI*frequency*t)*level*exp(-t/decay)).toFloat()}
        }
        /** [soft] smooths the noise: 0 is a hard metal click, near 1 a dull thud. */
        fun noise(random:Random,at:Float,level:Float,decay:Float,soft:Float){
            val start=(at*RATE).toInt();var last=0f
            for(i in start until samples.size){
                val t=(i-start)/RATE.toFloat();val envelope=level*exp(-t/decay)
                if(envelope<.0004f)break
                last=last*soft+(random.nextFloat()*2f-1f)*(1f-soft);samples[i]+=last*envelope
            }
        }
        fun finish(peak:Float):ShortArray{
            val top=samples.maxOf{abs(it)}.coerceAtLeast(1e-6f)
            val fade=(RATE*.004f).toInt().coerceAtLeast(1)
            return ShortArray(samples.size){i->(samples[i]/top*peak*minOf(1f,(samples.size-1-i)/fade.toFloat())*Short.MAX_VALUE).toInt().toShort()}
        }
    }
    fun render(sound:MachineSound):ShortArray {
        val random=Random(7_001+sound.ordinal*97)
        return when(sound){
            MachineSound.KEY_A,MachineSound.KEY_B,MachineSound.KEY_C->Voice(.11f).run{
                val shift=1f+(sound.ordinal-1)*.07f
                noise(random,0f,1f,.0035f,.15f);noise(random,.006f,.8f,.012f,.62f)
                tone(0f,172f*shift,.55f,.02f);tone(.001f,2_350f*shift,.16f,.008f);tone(.002f,3_720f*shift,.09f,.005f)
                noise(random,.052f,.18f,.006f,.4f)
                finish(.82f)
            }
            MachineSound.SPACE->Voice(.12f).run{noise(random,0f,.8f,.01f,.78f);tone(0f,118f,.7f,.028f);noise(random,.045f,.22f,.007f,.5f);finish(.74f)}
            MachineSound.BACK->Voice(.08f).run{noise(random,0f,.7f,.004f,.3f);tone(0f,410f,.25f,.012f);noise(random,.026f,.35f,.005f,.5f);finish(.6f)}
            MachineSound.RETURN->Voice(.46f).run{
                for(tooth in 0 until 11)noise(random,.012f+tooth*.026f,.3f+.03f*tooth,.0035f,.25f)
                noise(random,.0f,.1f,.24f,.86f);noise(random,.315f,1f,.014f,.6f);tone(.315f,140f,.8f,.034f)
                finish(.78f)
            }
            MachineSound.BELL->Voice(1.15f).run{
                tone(0f,2_093f,.62f,.34f);tone(0f,2_101f,.3f,.3f);tone(0f,5_640f,.2f,.12f);tone(0f,9_150f,.07f,.05f);noise(random,0f,.16f,.002f,.1f)
                finish(.7f)
            }
        }
    }
    /** 16-bit mono WAV. */
    fun wav(samples:ShortArray):ByteArray {
        val bytes=samples.size*2;val out=ByteArrayOutputStream(44+bytes)
        fun text(value:String)=out.write(value.toByteArray(Charsets.US_ASCII))
        fun int(value:Int){for(shift in 0..24 step 8)out.write(value ushr shift and 255)}
        fun short(value:Int){out.write(value and 255);out.write(value ushr 8 and 255)}
        text("RIFF");int(36+bytes);text("WAVEfmt ");int(16);short(1);short(1);int(RATE);int(RATE*2);short(2);short(16);text("data");int(bytes)
        samples.forEach{short(it.toInt())}
        return out.toByteArray()
    }
}

/**
 * Plays the machine. Synthesis, loading and every system query run on one background thread, so a key press never waits
 * for audio. It uses the system sound usage and the shared sound rules: silent and vibrate mode, calls, any active
 * recording and the app's Sound Effect setting all mute it, and it never takes audio focus from music.
 */
internal class TypewriterSound(context:Context) {
    private val app=context.applicationContext
    private val audio=app.getSystemService(AudioManager::class.java)
    private val worker=ThreadPoolExecutor(1,1,5,TimeUnit.SECONDS,LinkedBlockingQueue(8),{Thread(it,"aksara-typewriter").apply{isDaemon=true}},ThreadPoolExecutor.DiscardPolicy())
        .apply{allowCoreThreadTimeOut(true)}
    // Touched by the worker only.
    private var pool:SoundPool?=null
    private val ids=IntArray(MachineSound.entries.size)
    private val ready=java.util.concurrent.ConcurrentHashMap.newKeySet<Int>()
    private var last=-10_000L
    private var strikes=0
    @Volatile private var released=false

    fun prepare()=worker.execute{open()}
    private fun open():SoundPool? {
        pool?.let{return it}
        if(released)return null
        return runCatching{
            val folder=File(app.cacheDir,"typewriter-v1").apply{mkdirs()}
            val created=SoundPool.Builder().setMaxStreams(5).setAudioAttributes(AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()).build()
            created.setOnLoadCompleteListener{_,id,status->if(status==0)ready.add(id)}
            MachineSound.entries.forEach{sound->
                val file=File(folder,sound.name+".wav")
                val expected=TypewriterPcm.wav(TypewriterPcm.render(sound))
                if(file.length()!=expected.size.toLong())file.writeBytes(expected)
                ids[sound.ordinal]=created.load(file.path,1)
            }
            pool=created;created
        }.getOrNull()
    }
    fun key(key:TypeKey)=when(key){
        TypeKey.KEY->play(null);TypeKey.SPACE->play(MachineSound.SPACE);TypeKey.BACK->play(MachineSound.BACK)
        TypeKey.RETURN->play(MachineSound.RETURN);TypeKey.NONE->Unit
    }
    fun play(sound:MachineSound?) {
        if(released||!AksaraFeedback.soundEnabled)return
        val asked=android.os.SystemClock.uptimeMillis()
        worker.execute{
            val sounds=open()?:return@execute
            val now=android.os.SystemClock.uptimeMillis()
            // A strike that is already late would sound like a second key.
            if(now-asked>120L&&sound!=MachineSound.BELL)return@execute
            val recording=runCatching{audio.activeRecordingConfigurations.isNotEmpty()}.getOrDefault(false)||
                my.aksara.nativeapp.feature.voice.VoiceCaptureOwner.lease.active
            val gap=if(sound==MachineSound.BELL||sound==MachineSound.RETURN)-10_000L else last-AksaraSoundPolicy.ANY_SOUND_GAP_MS+18L
            if(!AksaraSoundPolicy.allowed(true,audio.ringerMode==AudioManager.RINGER_MODE_NORMAL,audio.mode!=AudioManager.MODE_NORMAL,recording,now,-10_000L,gap))return@execute
            val chosen=sound?:MachineSound.entries[strikes++%3]
            val id=ids[chosen.ordinal]
            if(id !in ready)return@execute
            last=now
            sounds.play(id,chosen.volume,chosen.volume,1,0,1f+((strikes*7)%5-2)*.012f)
        }
    }
    fun release() {
        if(released)return
        released=true
        worker.execute{pool?.release();pool=null}
        worker.shutdown()
    }
}
