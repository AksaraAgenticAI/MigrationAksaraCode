package my.aksara.nativeapp.feature.dashboard

import my.aksara.nativeapp.feature.chat.IslandMedia
import my.aksara.nativeapp.feature.chat.WorkspaceActivity
import org.junit.Assert.assertEquals
import org.junit.Test

class IslandRestTest {
    private fun song(playing: Boolean) = IntegratedEntry(WorkspaceActivity("Mochy", "Playing", media = IslandMedia("Song", playing = playing)), null)
    private val download = IntegratedEntry(WorkspaceActivity("Stream Downloads", "Downloading"), null)

    @Test fun whatNobodyAnnouncesIsReadEverySecond() {
        assertEquals(2_000L, islandRestMs(emptyList()))
        assertEquals(1_000L, islandRestMs(listOf(download)))
        assertEquals("paused, about to leave", 1_000L, islandRestMs(listOf(song(false))))
        assertEquals("without a session nobody tells", 1_000L, islandRestMs(listOf(song(true))))
    }
}
