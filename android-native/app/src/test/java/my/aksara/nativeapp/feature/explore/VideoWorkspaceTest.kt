package my.aksara.nativeapp.feature.explore

import org.junit.Assert.*
import org.junit.Test

class VideoWorkspaceTest {
    private val a=VideoMedia("content://local/a","A",4_000)
    private val b=VideoMedia("content://local/b","B",3_000)
    private val clips=listOf(VideoSlice(a.uri,500,2_500),VideoSlice(b.uri,1_000,3_000))
    @Test fun absolutePlayheadMapsToHalfOpenOriginalRanges(){
        assertEquals(VideoWorkspaceTimeline.Position(0,0),VideoWorkspaceTimeline.at(clips,0))
        assertEquals(VideoWorkspaceTimeline.Position(0,1999),VideoWorkspaceTimeline.at(clips,1999))
        assertEquals(VideoWorkspaceTimeline.Position(1,0),VideoWorkspaceTimeline.at(clips,2000))
        assertEquals(VideoWorkspaceTimeline.Position(1,2_000),VideoWorkspaceTimeline.at(clips,4_000))
        assertEquals(2_700L,VideoWorkspaceTimeline.time(clips,VideoWorkspaceTimeline.Position(1,700)))
        assertNull(VideoWorkspaceTimeline.at(emptyList(),0))
    }
    @Test fun rippleRemovalPreservesBothOriginalSourceClocks(){
        assertEquals(listOf(VideoSlice(a.uri,500,1_500),VideoSlice(b.uri,1_500,3_000)),VideoWorkspaceTimeline.remove(clips,1_000,2_500))
        assertEquals(listOf(VideoSlice(a.uri,500,1_500),VideoSlice(a.uri,2_000,2_500),clips[1]),VideoWorkspaceTimeline.remove(clips,1_000,1_500))
        assertEquals(clips,VideoWorkspaceTimeline.remove(clips,1_000,1_000))
        assertEquals(emptyList<VideoSlice>(),VideoWorkspaceTimeline.remove(clips,0,4_000))
    }
    @Test fun projectsRoundTripWithoutChangingLegacyBrainReader(){
        val project=VideoProject(name="My edit",clips=clips,media=listOf(a,b),
            options=VideoOptions(height=720,effect=VideoEffect.MONOCHROME),playhead=2_400)
        val second=VideoProject(name="Second edit")
        val catalog=VideoCatalog(project.id,listOf(project)).add(second).select(project.id)
        val restored=VideoCatalog.decode(catalog.encode())
        assertEquals(catalog,restored)
        val metadata=VideoTimeline.savedSummary(restored.project.timelineJson())
        assertTrue(metadata.contains("2 clips, 4000 ms"));assertFalse(metadata.contains("content://"))
        assertEquals(listOf(project),restored.delete(second.id).projects)
        assertEquals(1_500L,restored.project.withClips(listOf(VideoSlice(a.uri,1_000,2_500))).playhead)
        val migrated=VideoProject.fromJson(org.json.JSONObject(project.timelineJson()))
        assertEquals(project.clips,migrated.clips)
        assertEquals(0L,migrated.playhead)
    }
    @Test fun invalidMediaAndFastEffectCannotEnterProject(){
        assertThrows(IllegalArgumentException::class.java){VideoOptions(precise=false,height=720)}
        assertThrows(IllegalArgumentException::class.java){VideoOptions(precise=false,effect=VideoEffect.MONOCHROME)}
        assertThrows(IllegalArgumentException::class.java){VideoProject(clips=clips,media=listOf(a))}
        assertThrows(IllegalArgumentException::class.java){VideoProject(clips=listOf(VideoSlice(a.uri,0,4_001)),media=listOf(a))}
    }
}
