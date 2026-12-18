package my.aksara.nativeapp

import my.aksara.nativeapp.feature.chat.videoeditor.*
import org.junit.Assert.*
import org.junit.Test

class VideoEditorRenderPlanTest {
    private fun project(): VideoEditorProject {
        val videoTrack = TimelineTrack(
            id = "video", name = "Video", kind = TrackKind.VIDEO,
            segments = listOf(TimelineSegment(
                id = "v1", trackId = "video", assetUri = "content://video",
                sourceStartUs = 1_000_000, sourceEndUs = 9_000_000,
                timelineStartUs = 0, timelineDurationUs = 4_000_000, speed = 2f,
                keyframes = listOf(
                    TimelineKeyframe(KeyframeProperty.OPACITY, 0, 0f),
                    TimelineKeyframe(KeyframeProperty.OPACITY, 4_000_000, 1f)
                )
            ))
        )
        val audioTrack = TimelineTrack(
            id = "audio", name = "Audio", kind = TrackKind.AUDIO,
            allowOverlap = true,
            segments = listOf(TimelineSegment(
                id = "a1", trackId = "audio", assetUri = "content://audio",
                sourceStartUs = 0, sourceEndUs = 8_000_000,
                timelineStartUs = 0, timelineDurationUs = 8_000_000, volume = 0.8f,
                keyframes = listOf(
                    TimelineKeyframe(KeyframeProperty.VOLUME, 0, 0f),
                    TimelineKeyframe(KeyframeProperty.VOLUME, 8_000_000, 1f)
                )
            ))
        )
        return VideoEditorProject(tracks = listOf(videoTrack, audioTrack))
    }

    @Test fun orderedKeyframeLookupMatchesUnsortedEntryPoint(){
        val frames=listOf(TimelineKeyframe(KeyframeProperty.VOLUME,0,0f),
            TimelineKeyframe(KeyframeProperty.VOLUME,1_000_000,1f,KeyframeInterpolation.EASE_IN),
            TimelineKeyframe(KeyframeProperty.VOLUME,3_000_000,0.2f))
        for(time in -100_000L..3_100_000L step 25_000L){
            assertEquals(TimelineRenderPlan.evaluate(frames.reversed(),time,0f),
                TimelineRenderPlan.evaluateOrdered(frames,time,0f),0.00001f)
        }
        assertEquals(0.5f,TimelineRenderPlan.evaluateOrdered(frames,500_000,0f),0.00001f)
    }
    @Test fun renderPlanMapsTimelineTimeToSourceTimeAtPlaybackSpeed() {
        val plan = TimelineRenderPlan.build(project(), 1_000_000)
        assertEquals(3_000_000L, plan.videoLayers.single().sourceTimeUs)
        assertEquals(1_000_000L, plan.videoLayers.single().localTimeUs)
    }

    @Test fun renderPlanEvaluatesVisualAndAudioKeyframes() {
        val plan = TimelineRenderPlan.build(project(), 2_000_000)
        assertEquals(0.5f, plan.videoLayers.single().opacity, 0.001f)
        assertEquals(0.25f, plan.audioLayers.single().volume, 0.001f)
    }

    @Test fun renderPlanOmitsInactiveLayers() {
        val plan = TimelineRenderPlan.build(project(), 5_000_000)
        assertTrue(plan.videoLayers.isEmpty())
        assertEquals(1, plan.audioLayers.size)
    }

    @Test fun mutedVideoTrackKeepsPictureAndIndependentAudio() {
        val original = project()
        val mutedVideo = original.tracks.first().copy(muted = true)
        val plan = TimelineRenderPlan.build(original.copy(tracks = listOf(mutedVideo, original.tracks.last())), 1_000_000)
        assertEquals(1, plan.videoLayers.size)
        assertEquals(1, plan.audioLayers.size)
    }

    @Test fun visualSoloDoesNotMuteIndependentAudioTracks() {
        val original = project()
        val solo = original.tracks.first().copy(solo = true)
        val plan = TimelineRenderPlan.build(original.copy(tracks = listOf(solo, original.tracks.last())), 1_000_000)
        assertEquals(1, plan.videoLayers.size)
        assertEquals(1, plan.audioLayers.size)
    }

    @Test fun audioSoloPreservesVideoAndMutesOtherAudioTracks() {
        val original = project()
        val soloAudio = original.tracks.last().copy(solo = true)
        val extraAudio = original.tracks.last().copy(id = "audio-2", name = "Audio 2", solo = false,
            segments = original.tracks.last().segments.map { it.copy(id = "a2", trackId = "audio-2") })
        val plan = TimelineRenderPlan.build(original.copy(tracks = listOf(original.tracks.first(), soloAudio, extraAudio)), 1_000_000)
        assertEquals(1, plan.videoLayers.size)
        assertEquals(1, plan.audioLayers.size)
    }

    @Test fun mutedVideoKeepsPictureAndHiddenAudioIsNotRendered() {
        val original = project()
        val muted = original.tracks.first().copy(muted = true)
        val hiddenAudio = original.tracks.last().copy(visible = false)
        val plan = TimelineRenderPlan.build(original.copy(tracks = listOf(muted, hiddenAudio)), 1_000_000)
        assertEquals(1, plan.videoLayers.size)
        assertTrue(plan.audioLayers.isEmpty())
    }
    @Test fun lockedTrackRemainsVisibleInRenderPlan() {
        val original = project()
        val lockedVideo = original.tracks.first().copy(locked = true)
        val plan = TimelineRenderPlan.build(original.copy(tracks = listOf(lockedVideo, original.tracks.last())), 1_000_000)
        assertEquals(1, plan.videoLayers.size)
        assertEquals(1, plan.audioLayers.size)
    }
}
