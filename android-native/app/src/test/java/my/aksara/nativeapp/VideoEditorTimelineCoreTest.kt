package my.aksara.nativeapp

import my.aksara.nativeapp.feature.chat.videoeditor.*
import org.junit.Assert.*
import org.junit.Test

class VideoEditorTimelineCoreTest {
    private fun fixture(allowOverlap: Boolean = true): Pair<VideoEditorStore, String> {
        val trackId = "video-1"
        val segment = TimelineSegment(
            id = "clip-1", trackId = trackId, assetUri = "content://media/1",
            sourceStartUs = 0, sourceEndUs = 10_000_000,
            timelineStartUs = 0, timelineDurationUs = 10_000_000
        )
        val project = VideoEditorProject(
            tracks = listOf(TimelineTrack(id = trackId, name = "Video 1", kind = TrackKind.VIDEO,
                allowOverlap = allowOverlap, segments = listOf(segment)))
        )
        return VideoEditorStore(project, idFactory = { "generated-${System.nanoTime()}" }) to trackId
    }

    @Test fun projectDurationUsesLatestTimelineEnd() {
        val (store, _) = fixture()
        assertEquals(10_000_000L, store.project.durationUs)
    }

    @Test fun splitKeepsSourceAndTimelineRangesContinuous() {
        val (store, track) = fixture()
        assertTrue(store.split(track, "clip-1", 4_000_000))
        val parts = store.project.tracks.single().segments.sortedBy { it.timelineStartUs }
        assertEquals(2, parts.size)
        assertEquals(4_000_000L, parts[0].sourceEndUs)
        assertEquals(4_000_000L, parts[1].sourceStartUs)
        assertEquals(4_000_000L, parts[1].timelineStartUs)
        assertEquals(10_000_000L, parts.last().timelineEndUs)
    }

    @Test fun trimMovesTimelineAndSourceEdgesAtClipSpeed() {
        val (store, track) = fixture()
        assertTrue(store.trim(track, "clip-1", 2_000_000, 8_000_000))
        val clip = store.project.tracks.single().segments.single()
        assertEquals(2_000_000L, clip.sourceStartUs)
        assertEquals(8_000_000L, clip.sourceEndUs)
        assertEquals(6_000_000L, clip.timelineDurationUs)
    }

    @Test fun trimCanExpandBackToOriginalSourceBounds() {
        val (store, track) = fixture()
        assertTrue(store.trim(track, "clip-1", 2_000_000, 8_000_000))
        assertTrue(store.trim(track, "clip-1", 1_000_000, 9_000_000))
        val clip = store.project.tracks.single().segments.single()
        assertEquals(1_000_000L, clip.sourceStartUs)
        assertEquals(9_000_000L, clip.sourceEndUs)
        assertEquals(10_000_000L, clip.assetDurationUs)
    }

    @Test fun splitAndTrimRespectPlaybackSpeed() {
        val (store, track) = fixture()
        val fast = store.project.tracks.single().segments.single().copy(speed = 2f, timelineDurationUs = 5_000_000)
        val updated = store.project.copy(tracks = listOf(store.project.tracks.single().copy(segments = listOf(fast))))
        val spedStore = VideoEditorStore(updated, idFactory = { "right-part" })
        assertTrue(spedStore.split(track, "clip-1", 2_000_000))
        val parts = spedStore.project.tracks.single().segments.sortedBy { it.timelineStartUs }
        assertEquals(4_000_000L, parts[0].sourceEndUs)
        assertEquals(4_000_000L, parts[1].sourceStartUs)
    }

    @Test fun lockedTrackRejectsMoveAndDuplicate() {
        val (store, track) = fixture()
        val locked = store.project.tracks.single().copy(locked = true)
        val lockedStore = VideoEditorStore(store.project.copy(tracks = listOf(locked)))
        assertFalse(lockedStore.move(track, "clip-1", 1_000_000))
        assertNull(lockedStore.duplicate(track, "clip-1"))
    }

    @Test fun nonOverlappingTrackRejectsOverlappingDuplicate() {
        val (store, track) = fixture(allowOverlap = false)
        assertNull(store.duplicate(track, "clip-1", offsetUs = -2_000_000))
    }

    @Test fun rippleDeleteClosesGapAndRemovesAttachedTransitions() {
        val (store, track) = fixture()
        val second = store.project.tracks.single().segments.single().copy(
            id = "clip-2", timelineStartUs = 10_000_000
        )
        val third = second.copy(id = "clip-3", timelineStartUs = 20_000_000)
        val expanded = store.project.copy(tracks = listOf(store.project.tracks.single().copy(segments = listOf(
            store.project.tracks.single().segments.single(), second, third
        ))), transitions = listOf(TimelineTransition("t1", "clip-1", "clip-2", TransitionKind.CROSS_DISSOLVE, 500_000)))
        val expandedStore = VideoEditorStore(expanded)
        assertTrue(expandedStore.remove(track, "clip-2", ripple = true))
        assertEquals(10_000_000L, expandedStore.project.tracks.single().segments.first { it.id == "clip-3" }.timelineStartUs)
        assertTrue(expandedStore.project.transitions.isEmpty())
    }

    @Test fun keyframesReplaceSamePropertyAtSameTimestamp() {
        val (store, track) = fixture()
        assertTrue(store.setKeyframe(track, "clip-1", TimelineKeyframe(KeyframeProperty.OPACITY, 0, 0.2f)))
        assertTrue(store.setKeyframe(track, "clip-1", TimelineKeyframe(KeyframeProperty.OPACITY, 0, 0.8f)))
        val frames = store.project.tracks.single().segments.single().keyframes
        assertEquals(1, frames.size)
        assertEquals(0.8f, frames.single().value, 0.001f)
    }

    @Test fun undoRedoRestoresWholeProjectSnapshots() {
        val (store, track) = fixture()
        assertTrue(store.move(track, "clip-1", 2_000_000))
        assertEquals(2_000_000L, store.project.tracks.single().segments.single().timelineStartUs)
        assertTrue(store.undo())
        assertEquals(0L, store.project.tracks.single().segments.single().timelineStartUs)
        assertTrue(store.redo())
        assertEquals(2_000_000L, store.project.tracks.single().segments.single().timelineStartUs)
    }
    @Test fun addSegmentMapsSourceDurationThroughSpeed() {
        val (store, track) = fixture()
        val id = store.addSegment(track, "content://video/2", 0, 8_000_000, 10_000_000, speed = 2f)
        assertNotNull(id)
        val added = store.project.tracks.single().segments.single { it.id == id }
        assertEquals(4_000_000L, added.timelineDurationUs)
        assertEquals(10_000_000L, added.timelineStartUs)
    }

    @Test fun trackFlagsAndOrderingAreUndoable() {
        val (store, _) = fixture()
        val audioId = store.addTrack("Music", TrackKind.AUDIO)
        assertTrue(store.updateTrack(audioId, muted = true, solo = true, locked = true, visible = false))
        assertTrue(store.project.tracks.last().muted)
        assertTrue(store.project.tracks.last().solo)
        assertTrue(store.project.tracks.last().locked)
        assertFalse(store.project.tracks.last().visible)
        assertTrue(store.moveTrack(audioId, 0))
        assertEquals(audioId, store.project.tracks.first().id)
        assertTrue(store.undo())
        assertEquals("video-1", store.project.tracks.first().id)
    }

    @Test fun lockedTrackRejectsSplitAndTrim() {
        val (store, track) = fixture()
        val lockedStore = VideoEditorStore(store.project.copy(
            tracks = listOf(store.project.tracks.single().copy(locked = true))
        ))
        assertFalse(lockedStore.split(track, "clip-1", 5_000_000))
        assertFalse(lockedStore.trim(track, "clip-1", 1_000_000, 9_000_000))
    }
}
