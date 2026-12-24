package my.aksara.nativeapp.core.media

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.view.KeyEvent
import androidx.core.content.ContextCompat
import java.io.File

/**
 * The package's one receiver for the play button of a headset, car or watch while nothing is playing.
 *
 * Media3 refuses to create any session, and so stops the application, when a package declares two such receivers.
 * Mochy and Episteme leave the name of the service that last played in [LAST_PLAYED]; the button starts that one again.
 * Stream does not need this: it names its own receiver.
 */
class MediaButtonRouter : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_MEDIA_BUTTON) return
        @Suppress("DEPRECATION") val key = intent.getParcelableExtra<KeyEvent>(Intent.EXTRA_KEY_EVENT) ?: return
        val service = target(runCatching { File(context.filesDir, LAST_PLAYED).readText() }.getOrNull(), key.keyCode) ?: return
        // Android may refuse a start from the background; the button then does nothing, as without this receiver.
        runCatching { ContextCompat.startForegroundService(context, Intent(intent).setClassName(context, service)) }
    }

    internal companion object {
        const val LAST_PLAYED = "last-media-service"
        val services = setOf(
            "com.mochyy.mochymusic.playback.MusicService",
            "com.aryan.reader.tts.TtsService",
            "com.aryan.reader.audiobook.AudiobookPlaybackService",
            "com.aryan.reader.mediaoverlay.MediaOverlayPlaybackService",
        )
        private val play = setOf(KeyEvent.KEYCODE_MEDIA_PLAY, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, KeyEvent.KEYCODE_HEADSETHOOK)

        /** Only a known service, and only for a button that starts sound: any other would leave a service without its notification. */
        fun target(lastPlayed: String?, keyCode: Int) = lastPlayed?.takeIf { it in services && keyCode in play }
    }
}
