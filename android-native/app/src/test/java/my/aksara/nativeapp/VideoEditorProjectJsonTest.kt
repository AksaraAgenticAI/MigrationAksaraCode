package my.aksara.nativeapp

import my.aksara.nativeapp.feature.chat.videoeditor.*
import org.junit.Assert.*
import org.junit.Test

class VideoEditorProjectJsonTest {
    private fun fixture(): VideoEditorProject {
        val videoId = "video-track"
        val audioId = "audio-track"
        val video = TimelineTrack(
            id = videoId, name = "Main video", kind = TrackKind.VIDEO,
            segments = listOf(TimelineSegment(
                id = "clip-a", trackId = videoId, assetUri = "content://media/video-a",
                sourceStartUs = 250_000, sourceEndUs = 5_250_000,
                timelineStartUs = 0, timelineDurationUs = 5_000_000, speed = 1f,
                keyframes = listOf(
                    TimelineKeyframe(KeyframeProperty.OPACITY, 0, 0.25f, KeyframeInterpolation.EASE_IN),
                    TimelineKeyframe(KeyframeProperty.OPACITY, 5_000_000, 1f)
                ),
                effects = listOf(TimelineEffect("fx-1", "warm", mapOf("intensity" to 0.7f)))
            ))
        )
        val audio = TimelineTrack(
            id = audioId, name = "Music", kind = TrackKind.AUDIO, allowOverlap = true,
            segments = listOf(TimelineSegment(
                id = "music-a", trackId = audioId, assetUri = "content://media/audio-a",
                sourceStartUs = 0, sourceEndUs = 9_000_000,
                timelineStartUs = 0, timelineDurationUs = 9_000_000, volume = 0.6f
            ))
        )
        return VideoEditorProject(
            id = "project-1", name = "Test edit", width = 1080, height = 1920, frameRate = 60,
            tracks = listOf(video, audio),
            transitions = listOf(TimelineTransition("transition-1", "clip-a", "clip-a-copy", TransitionKind.CROSS_DISSOLVE, 400_000))
        ).let { it.copy(transitions = emptyList()) }
    }

    @Test fun projectRoundTripsAllTrackSegmentAndEffectData() {
        val original = fixture()
        val decoded = VideoEditorProjectJson.decode(VideoEditorProjectJson.encode(original))
        assertEquals(original, decoded)
    }

    @Test fun decoderRejectsUnknownFormatAndFutureVersion() {
        assertThrows(IllegalArgumentException::class.java) {
            VideoEditorProjectJson.decode("""{"format":"other","version":1}""")
        }
        assertThrows(IllegalArgumentException::class.java) {
            VideoEditorProjectJson.decode("""{"format":"aksara-video-project","version":999}""")
        }
    }

    @Test fun decoderSupportsLegacyFlatProjectEnvelopeDefaults() {
        val decoded = VideoEditorProjectJson.decode(
            """{"format":"aksara-video-project","version":5,"name":"Legacy","clips":[]}"""
        )
        assertEquals("Legacy", decoded.name)
        assertEquals(30, decoded.frameRate)
        assertTrue(decoded.tracks.isEmpty())
    }
}
