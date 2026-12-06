package my.aksara.nativeapp.feature.chat

import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService

/** Owns the shared music player so audio can continue after the Hub screen closes. */
class AksaraMediaSessionService : MediaSessionService() {
    private var mediaSession:MediaSession?=null

    override fun onCreate() {
        super.onCreate()
        val player=ExoPlayer.Builder(this).build()
        mediaSession=MediaSession.Builder(this,player).build()
    }

    override fun onGetSession(controllerInfo:MediaSession.ControllerInfo):MediaSession? = mediaSession

    override fun onDestroy() {
        mediaSession?.run {
            player.release()
            release()
        }
        mediaSession=null
        super.onDestroy()
    }
}
