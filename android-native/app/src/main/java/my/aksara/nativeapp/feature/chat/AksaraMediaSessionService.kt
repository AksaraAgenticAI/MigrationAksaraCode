package my.aksara.nativeapp.feature.chat

import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService

/** Owns the shared music player so audio can continue after the Hub screen closes. */
class AksaraMediaSessionService : MediaSessionService() {
    private var mediaSession:MediaSession?=null

    override fun onCreate() {
        super.onCreate()
        val player=ExoPlayer.Builder(this).build().apply {
            // Cooperate with Live Voice, TTS, game and system audio focus.
            setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA)
                .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).build(),true)
            setHandleAudioBecomingNoisy(true)
        }
        mediaSession=MediaSession.Builder(this,player).build()
    }

    override fun onGetSession(controllerInfo:MediaSession.ControllerInfo):MediaSession? =
        if(controllerInfo.packageName==packageName || controllerInfo.isTrusted)mediaSession else null

    override fun onDestroy() {
        mediaSession?.run {
            player.release()
            release()
        }
        mediaSession=null
        super.onDestroy()
    }
}
