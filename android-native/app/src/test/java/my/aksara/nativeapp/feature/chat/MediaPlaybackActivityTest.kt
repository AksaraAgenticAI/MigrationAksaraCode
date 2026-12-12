package my.aksara.nativeapp.feature.chat

import androidx.media3.common.Player
import org.junit.Assert.*
import org.junit.Test

class MediaPlaybackActivityTest {
    @Test fun radioAndMusicUseRealPlaybackState(){
        val radio=MediaPlaybackActivity.status("RADIO_BROWSER:station",true,true,true,Player.STATE_READY,false)
        assertEquals(WorkspaceActivity("Radio","Playing Radio"),MediaPlaybackActivity.activity(radio))
        val buffer=MediaPlaybackActivity.status("RADIO_BROWSER:station",true,true,false,Player.STATE_BUFFERING,false)
        assertEquals(WorkspaceActivity("Radio","Buffering Radio"),MediaPlaybackActivity.activity(buffer))
        for(id in listOf("AUDIUS:track","JAMENDO:track","local")){
            assertEquals(WorkspaceActivity("Music Player","Playing Music"),MediaPlaybackActivity.activity(
                MediaPlaybackActivity.status(id,true,true,true,Player.STATE_READY,false)))
        }
    }
    @Test fun pauseEndErrorAndNoItemRemoveTheIsland(){
        val id="RADIO_BROWSER:station"
        for(status in listOf(
            MediaPlaybackActivity.status(id,true,false,false,Player.STATE_READY,false),
            MediaPlaybackActivity.status(id,true,true,false,Player.STATE_ENDED,false),
            MediaPlaybackActivity.status(id,true,true,false,Player.STATE_IDLE,true),
            MediaPlaybackActivity.status(null,false,true,false,Player.STATE_BUFFERING,false),
            MediaPlaybackActivity.status(id,true,true,false,Player.STATE_READY,false)
        ))assertNull(MediaPlaybackActivity.activity(status))
    }
    @Test fun switchingSourcesUsesOneActivityWithoutDuplicatingChatOrOtherWork(){
        val radio=NativeRuntimeBus.Signal(MediaPlaybackActivity.MODULE,"radio-playing",1L)
        val snapshot=NativeRuntimeBus.Snapshot(latest=mapOf(radio.module to radio))
        assertEquals(listOf(WorkspaceActivity("Radio","Playing Radio")),activeWorkspaceOperations(ChatState(),snapshot))
        val changed=snapshot.copy(latest=mapOf(radio.module to radio.copy(status="music-playing")))
        assertEquals(listOf(WorkspaceActivity("Music Player","Playing Music")),activeWorkspaceOperations(ChatState(),changed))
    }
}
