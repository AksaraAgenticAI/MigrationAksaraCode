package my.aksara.nativeapp

import androidx.test.platform.app.InstrumentationRegistry
import my.aksara.engine.voice.SileroSpeechDetector
import org.junit.Assert.assertTrue
import org.junit.Test

/** The packaged voice detector opens with the packaged runtime. Made-up noise only; the JVM tests hold the real speech. */
class VoiceDetectorDeviceTest {
    @Test fun runsInThePackagedAppAndHearsNoVoiceInNoise() {
        val context=InstrumentationRegistry.getInstrumentation().targetContext
        val model=context.assets.open(SileroSpeechDetector.ASSET).use{it.readBytes()}
        SileroSpeechDetector(model).use{detector->
            val random=java.util.Random(1)
            val heard=mutableListOf<Float>()
            val tookMs=List(60){
                val window=FloatArray(512){(random.nextGaussian()*.01).toFloat()}
                val from=System.nanoTime()
                heard+=detector.of(window)
                (System.nanoTime()-from)/1e6
            }
            assertTrue("noise is no voice: $heard",heard.all{it in 0f..1f}&&heard.takeLast(40).max()<.6f)
            assertTrue("$tookMs ms for 32 ms of sound each",tookMs.sorted()[30]<16)
        }
    }
}
