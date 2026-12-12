package my.aksara.nativeapp.feature.chat

import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService

/** Status-only presentation contract. Do not publish track names, station URLs or local filenames. */
internal object MediaPlaybackActivity {
    const val MODULE="media.playback"
    const val MUSIC="Music Player"
    const val RADIO="Radio"
    fun status(mediaId:String?,hasItem:Boolean,playWhenReady:Boolean,isPlaying:Boolean,playbackState:Int,failed:Boolean):String {
        if(!hasItem||failed||!playWhenReady)return "idle"
        val kind=if(mediaId?.startsWith("RADIO_BROWSER:")==true)"radio" else "music"
        return when {
            isPlaying&&playbackState==Player.STATE_READY->"$kind-playing"
            playbackState==Player.STATE_BUFFERING->"$kind-buffering"
            else->"idle"
        }
    }
    fun activity(status:String?):WorkspaceActivity?=when(status){
        "music-playing"->WorkspaceActivity(MUSIC,"Playing Music")
        "music-buffering"->WorkspaceActivity(MUSIC,"Buffering Music")
        "radio-playing"->WorkspaceActivity(RADIO,"Playing Radio")
        "radio-buffering"->WorkspaceActivity(RADIO,"Buffering Radio")
        else->null
    }
}

/** Owns the shared music player so audio can continue after the Hub screen closes. */
class AksaraMediaSessionService : MediaSessionService() {
    private var mediaSession:MediaSession?=null
    private val islandOwner=Any()
    private var publishedStatus="idle"
    private val playbackListener=object:Player.Listener {
        override fun onEvents(player:Player,events:Player.Events){syncPlayback(player)}
    }
    private fun syncPlayback(player:Player){
        val status=MediaPlaybackActivity.status(player.currentMediaItem?.mediaId,player.currentMediaItem!=null,
            player.playWhenReady,player.isPlaying,player.playbackState,player.playerError!=null)
        if(status==publishedStatus)return
        val registry=NativeRuntimeBus.cancellations
        registry.unregister(MediaPlaybackActivity.MUSIC,islandOwner)
        registry.unregister(MediaPlaybackActivity.RADIO,islandOwner)
        MediaPlaybackActivity.activity(status)?.let{activity->
            registry.register(activity.label,islandOwner){
                // Stop the same MediaSession player; no second player or controller.
                player.pause()
                player.stop()
            }
        }
        publishedStatus=status
        NativeRuntimeBus.publish(MediaPlaybackActivity.MODULE,status)
    }

    override fun onCreate() {
        super.onCreate()
        val player=ExoPlayer.Builder(this).build().apply {
            // Cooperate with Live Voice, TTS, game and system audio focus.
            setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA)
                .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).build(),true)
            setHandleAudioBecomingNoisy(true)
        }
        mediaSession=MediaSession.Builder(this,player).build()
        player.addListener(playbackListener)
        syncPlayback(player)
    }

    override fun onGetSession(controllerInfo:MediaSession.ControllerInfo):MediaSession? =
        if(controllerInfo.packageName==packageName || controllerInfo.isTrusted)mediaSession else null

    override fun onDestroy() {
        NativeRuntimeBus.cancellations.unregister(MediaPlaybackActivity.MUSIC,islandOwner)
        NativeRuntimeBus.cancellations.unregister(MediaPlaybackActivity.RADIO,islandOwner)
        NativeRuntimeBus.publish(MediaPlaybackActivity.MODULE,"idle")
        publishedStatus="idle"
        mediaSession?.run {
            player.removeListener(playbackListener)
            player.release()
            release()
        }
        mediaSession=null
        super.onDestroy()
    }
}
