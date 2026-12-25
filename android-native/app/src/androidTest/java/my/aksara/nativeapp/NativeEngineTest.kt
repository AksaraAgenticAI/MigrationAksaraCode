package my.aksara.nativeapp

import androidx.test.platform.app.InstrumentationRegistry
import my.aksara.engine.voice.LiveVoiceClient
import org.junit.Assert.*
import org.junit.Test

class NativeEngineTest {
    private val context=InstrumentationRegistry.getInstrumentation().targetContext
    @Test fun voiceDoesNotSendAudioWithoutPermission() {
        val instrument=InstrumentationRegistry.getInstrumentation()
        instrument.uiAutomation.executeShellCommand("pm revoke ${context.packageName} android.permission.RECORD_AUDIO").close()
        val client=LiveVoiceClient(context,BuildConfig.API_ORIGIN,"Test identity")
        try{client.start();assertEquals("error",client.state.value.phase);assertNull(client.state.value.startedAt)}finally{client.close()}
    }
}
