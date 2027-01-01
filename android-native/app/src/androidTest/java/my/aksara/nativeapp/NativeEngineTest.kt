package my.aksara.nativeapp

import androidx.test.platform.app.InstrumentationRegistry
import my.aksara.engine.voice.LiveVoiceClient
import my.aksara.engine.voice.SileroSpeechDetector
import org.junit.Assert.*
import org.junit.Test

class NativeEngineTest {
    private val context=InstrumentationRegistry.getInstrumentation().targetContext
    @Test fun voiceDoesNotSendAudioWithoutPermission() {
        val instrument=InstrumentationRegistry.getInstrumentation()
        instrument.uiAutomation.executeShellCommand("pm revoke ${context.packageName} android.permission.RECORD_AUDIO").close()
        val client=LiveVoiceClient(context,BuildConfig.API_ORIGIN)
        try{client.start();assertEquals("error",client.state.value.phase);assertNull(client.state.value.startedAt)}finally{client.close()}
    }
    /** The packaged detector opens with the packaged runtime. Made-up sound only; the JVM tests hold the real speech. */
    @Test fun voiceDetectorRunsInThePackagedApp() {
        val model=context.assets.open(SileroSpeechDetector.ASSET).use{it.readBytes()}
        SileroSpeechDetector(model).use{detector->
            val random=java.util.Random(1)
            val windows=List(60){FloatArray(512){(random.nextGaussian()*.01).toFloat()}}
            val from=System.nanoTime()
            val heard=windows.map(detector::of)
            val perWindowMs=(System.nanoTime()-from)/1e6/windows.size
            assertTrue("noise is no voice: $heard",heard.all{it in 0f..1f}&&heard.takeLast(40).max()<.6f)
            assertTrue("$perWindowMs ms for 32 ms of sound",perWindowMs<16)
        }
    }
}
