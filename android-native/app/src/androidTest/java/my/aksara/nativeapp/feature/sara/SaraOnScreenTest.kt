package my.aksara.nativeapp.feature.sara

import android.graphics.Bitmap
import android.graphics.Color
import android.os.SystemClock
import androidx.activity.compose.setContent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import java.util.concurrent.Semaphore
import java.util.concurrent.TimeUnit
import my.aksara.nativeapp.VisualTestActivity
import my.aksara.nativeapp.feature.chat.AksaraMonotonicClock
import my.aksara.nativeapp.feature.chat.IslandMedia
import my.aksara.nativeapp.feature.chat.AksaraScreen
import my.aksara.nativeapp.feature.chat.ChatState
import my.aksara.nativeapp.feature.chat.SongOnStage
import my.aksara.nativeapp.feature.voice.VoiceScreen
import my.aksara.engine.voice.VoiceState
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** All of Sara on a screen as large as a phone's, in the real Voice Chat and the real empty chat. The song is made up: nothing is played or fetched. */
class SaraOnScreenTest {
    private val phone = InstrumentationRegistry.getInstrumentation()
    private val context = phone.targetContext
    private fun shell(line: String) = phone.uiAutomation.executeShellCommand(line).use { android.os.ParcelFileDescriptor.AutoCloseInputStream(it).readBytes() }

    @Before fun large() { shell("wm size 720x1560"); shell("wm density 320"); SystemClock.sleep(1500) }
    @After fun back() { phone.runOnMainSync { SongOnStage.song = null }; shell("wm size reset"); shell("wm density reset"); SystemClock.sleep(1500) }

    private fun keep(name: String, picture: Bitmap) = File(File(context.getExternalFilesDir(null), "evidence").apply { mkdirs() }, "sara-$name.png").outputStream().use { picture.compress(Bitmap.CompressFormat.PNG, 100, it) }
    private fun shot(name: String) = keep(name, checkNotNull(phone.uiAutomation.takeScreenshot()) { "no screenshot" })

    /** How long the camera takes to show all of her here. This emulator draws on the CPU, and she moves no further than a tenth of a second in a frame. */
    private fun whole(): Long {
        val frames = Semaphore(0); var her: SaraActor? = null; val from = SystemClock.elapsedRealtime()
        val stage = SaraStage(context, SaraSource(null, 0), SaraLook(SaraShot.WAIST, .16f, SaraWorld(SaraWorld.Scene.PLAIN)), true, { her = it; it.room = true; it.listening = true }) { frames.release() }
        try {
            stage.size(720, 1100); stage.resume()
            while ((her?.wide ?: 0f) < .97f) { assertTrue("no frame", frames.tryAcquire(60, TimeUnit.SECONDS)); assertTrue("she cannot be drawn here", !stage.failed); assertTrue("the camera never went back", SystemClock.elapsedRealtime() - from < 90_000) }
            val took = SystemClock.elapsedRealtime() - from
            val seen = checkNotNull(checkNotNull(stage.frame).copy(Bitmap.Config.ARGB_8888, false)); keep("whole", seen)
            fun solid(y: Int) = (0 until seen.width).count { Color.alpha(seen.getPixel(it, y)) > 250 }
            // Her head, her skirt, two legs and nothing below her shoes.
            assertTrue("head ${solid(200)}", solid(200) > 40); assertTrue("legs ${solid(800)}", solid(800) in 20..200); assertEquals("below her feet", 0, solid(1095))
            return took
        } finally { stage.close() }
    }

    /** From its twelfth second a long chorus; the quiet rest tells it apart. */
    private fun song(): IslandMedia {
        val beats = IntArray(600) { it * 500 }
        return IslandMedia("Lagu ujian", "Aksara", durationMs = 300_000, positionMs = 12_000, updatedAtMs = AksaraMonotonicClock.nowMillis(),
            beat = SongBeat(beats, IntArray(150) { it * 4 }, FloatArray(300) { if (it in 8..180) 1f else .4f }, floatArrayOf(.6f, .6f, .5f, .4f, 0f)))
    }

    private fun show(content: @Composable () -> Unit, then: () -> Unit) = ActivityScenario.launch(VisualTestActivity::class.java).use { it.onActivity { a -> a.setContent { content() } }; then() }

    @Test fun allOfHerIsSeenInVoiceChatAndInAnEmptyChat() {
        // Time for what takes her about three seconds on a phone.
        val while3 = whole().coerceIn(3_000, 20_000)
        val quiet = VoiceState(phase = "listening", ready = true, mic = true, speaker = true, volume = 1f, capturingAudio = true)
        var state by mutableStateOf(quiet)
        show({ VoiceScreen(state, onClose = {}) }) {
            SystemClock.sleep(while3 * 2); shot("voice-quiet")
            phone.runOnMainSync { state = quiet.copy(phase = "speaking", playbackWriting = true) }
            SystemClock.sleep(while3 * 2); shot("voice-speaking")
            phone.runOnMainSync { state = quiet; SongOnStage.song = song() }
            for (i in 1..3) { SystemClock.sleep(while3); shot("voice-song-$i") }
        }
        show({ AksaraScreen(ChatState(loaded = true)) }) {
            phone.runOnMainSync { SongOnStage.song = song() }
            for (i in 1..4) { SystemClock.sleep(while3); shot("chat-song-$i") }
        }
    }
}
