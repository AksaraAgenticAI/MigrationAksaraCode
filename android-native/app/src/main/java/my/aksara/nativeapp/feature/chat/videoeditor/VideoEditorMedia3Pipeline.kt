@file:OptIn(androidx.media3.common.util.UnstableApi::class)

package my.aksara.nativeapp.feature.chat.videoeditor

import android.content.Context
import android.net.Uri
import android.util.Pair
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.OverlaySettings
import androidx.media3.common.util.Size
import androidx.media3.common.VideoCompositorSettings
import androidx.media3.common.audio.DefaultGainProvider
import androidx.media3.common.audio.GainProcessor
import androidx.media3.common.audio.SpeedProvider
import androidx.media3.effect.Brightness
import androidx.media3.effect.Contrast
import androidx.media3.effect.RgbFilter
import androidx.media3.transformer.Composition
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.EditedMediaItemSequence
import androidx.media3.transformer.Effects
import java.util.concurrent.TimeUnit

/**
 * Converts the persisted timeline into the Media3 Composition consumed by preview and export.
 *
 * Each segment is represented by its own sequence. A leading gap preserves its absolute timeline
 * start, so segments on separate tracks can overlap without being flattened into a clip playlist.
 * Media3 currently cannot crossfade composition tracks; transitions are rejected rather than
 * silently producing an export that differs from the edit decision.
 */
object VideoEditorMedia3Pipeline {
    data class BuildResult(
        val composition: Composition,
        val videoSequenceCount: Int,
        val audioSequenceCount: Int,
        val warnings: List<String>
    )

    fun build(
        context: Context,
        project: VideoEditorProject,
        includeOriginalVideoAudio: Boolean = true,
        playbackRate: Float = 1f
    ): BuildResult {
        require(playbackRate.isFinite() && playbackRate in 0.25f..4f) { "Playback speed di luar julat." }
        require(project.durationUs > 0L) { "Timeline masih kosong." }
        require(project.transitions.isEmpty()) {
            "Export dihentikan: transition silang belum disokong oleh Media3 Composition. Buang transition dahulu supaya output tidak mengelirukan."
        }

        val hasSolo = project.tracks.any { it.solo && !it.muted }
        val enabledTracks = project.tracks.filter { track ->
            !track.muted && (!hasSolo || track.solo)
        }
        val videoSequences = mutableListOf<EditedMediaItemSequence>()
        val audioSequences = mutableListOf<EditedMediaItemSequence>()
        val videoLayers = mutableListOf<TimelineSegment>()
        val warnings = mutableListOf<String>()

        enabledTracks.forEach { track ->
            track.segments.sortedBy { it.timelineStartUs }.forEach { segment ->
                when (track.kind) {
                    TrackKind.VIDEO -> {
                        val mime = context.contentResolver.getType(Uri.parse(segment.assetUri)).orEmpty()
                        val isImage = mime.startsWith("image/")
                        videoSequences += visualSequence(segment, isImage, playbackRate)
                        videoLayers += segment
                        if (includeOriginalVideoAudio && !isImage) {
                            audioSequences += audioSequence(segment, playbackRate)
                        }
                    }
                    TrackKind.IMAGE, TrackKind.OVERLAY, TrackKind.STICKER -> {
                        val mime = context.contentResolver.getType(Uri.parse(segment.assetUri)).orEmpty()
                        val isImage = mime.startsWith("image/") || track.kind != TrackKind.VIDEO
                        videoSequences += visualSequence(segment, isImage, playbackRate)
                        videoLayers += segment
                    }
                    TrackKind.AUDIO -> audioSequences += audioSequence(segment, playbackRate)
                    TrackKind.TEXT -> warnings += "Track teks '${track.name}' belum mempunyai asset overlay yang boleh dirender."
                    TrackKind.EFFECT -> warnings += "Track kesan '${track.name}' belum dipetakan kepada Media3 Effect."
                }
            }
        }

        require(videoSequences.isNotEmpty()) { "Tiada lapisan video atau imej yang boleh dieksport." }

        // Video sequences are deliberately added first. Their order is the input order used by
        // VideoCompositorSettings for per-layer transforms and opacity keyframes.
        val sequences = videoSequences + audioSequences
        val compositor = object : VideoCompositorSettings {
            override fun getOutputSize(inputSizes: List<Size>): Size = Size(project.width, project.height)

            override fun getOverlaySettings(inputId: Int, presentationTimeUs: Long): OverlaySettings {
                val segment = videoLayers.getOrNull(inputId) ?: return object : OverlaySettings {}
                val localUs = ((presentationTimeUs - (segment.timelineStartUs / playbackRate)).coerceAtLeast(0L) * playbackRate).toLong()
                fun value(property: KeyframeProperty, fallback: Float): Float =
                    TimelineRenderPlan.evaluate(segment.keyframes.filter { it.property == property }, localUs, fallback)
                val x = value(KeyframeProperty.X, 0f).coerceIn(-1f, 1f)
                val y = value(KeyframeProperty.Y, 0f).coerceIn(-1f, 1f)
                val sx = value(KeyframeProperty.SCALE_X, 1f).coerceIn(0.01f, 8f)
                val sy = value(KeyframeProperty.SCALE_Y, 1f).coerceIn(0.01f, 8f)
                val opacity = value(KeyframeProperty.OPACITY, segment.opacity).coerceIn(0f, 1f)
                val rotation = value(KeyframeProperty.ROTATION, 0f)
                return object : OverlaySettings {
                    override fun getAlphaScale(): Float = opacity
                    override fun getBackgroundFrameAnchor(): Pair<Float, Float> = Pair(x, y)
                    override fun getScale(): Pair<Float, Float> = Pair(sx, sy)
                    override fun getRotationDegrees(): Float = rotation
                }
            }
        }
        val composition = Composition.Builder(*sequences.toTypedArray())
            .setVideoCompositorSettings(compositor)
            .build()
        return BuildResult(composition, videoSequences.size, audioSequences.size, warnings.distinct())
    }

    private fun visualSequence(segment: TimelineSegment, image: Boolean, playbackRate: Float): EditedMediaItemSequence {
        val uri = Uri.parse(segment.assetUri)
        val sourceDurationUs = segment.sourceDurationUs.coerceAtLeast(1L)
        val mediaItem = if (image) {
            MediaItem.Builder()
                .setUri(uri)
                .setImageDurationMs(TimeUnit.MICROSECONDS.toMillis((segment.timelineDurationUs / playbackRate).toLong()).coerceAtLeast(1L))
                .build()
        } else {
            MediaItem.Builder()
                .setUri(uri)
                .setClippingConfiguration(
                    MediaItem.ClippingConfiguration.Builder()
                        .setStartPositionMs(TimeUnit.MICROSECONDS.toMillis(segment.sourceStartUs))
                        .setEndPositionMs(TimeUnit.MICROSECONDS.toMillis(segment.sourceEndUs))
                        .build()
                )
                .build()
        }
        val itemBuilder = EditedMediaItem.Builder(mediaItem)
            .setDurationUs(if (image) (segment.timelineDurationUs / playbackRate).toLong().coerceAtLeast(1L) else sourceDurationUs)
            .setRemoveAudio(true)
        if (!image) itemBuilder.setSpeed(staticSpeed(segment.speed * playbackRate))
        val item = itemBuilder.setEffects(Effects(emptyList(), visualEffects(segment))).build()
        val sequence = EditedMediaItemSequence.Builder(setOf(C.TRACK_TYPE_VIDEO))
        if (segment.timelineStartUs > 0L) sequence.addGap((segment.timelineStartUs / playbackRate).toLong())
        sequence.addItem(item)
        return sequence.build()
    }

    private fun audioSequence(segment: TimelineSegment, playbackRate: Float): EditedMediaItemSequence {
        val mediaItem = MediaItem.Builder()
            .setUri(Uri.parse(segment.assetUri))
            .setClippingConfiguration(
                MediaItem.ClippingConfiguration.Builder()
                    .setStartPositionMs(TimeUnit.MICROSECONDS.toMillis(segment.sourceStartUs))
                    .setEndPositionMs(TimeUnit.MICROSECONDS.toMillis(segment.sourceEndUs))
                    .build()
            )
            .build()
        val gain = DefaultGainProvider.Builder(segment.volume.coerceIn(0f, 4f)).build()
        val item = EditedMediaItem.Builder(mediaItem)
            .setDurationUs(segment.sourceDurationUs.coerceAtLeast(1L))
            .setRemoveVideo(true)
            .setSpeed(staticSpeed(segment.speed * playbackRate))
            .setEffects(Effects(listOf(GainProcessor(gain)), emptyList()))
            .build()
        val sequence = EditedMediaItemSequence.Builder(setOf(C.TRACK_TYPE_AUDIO))
        if (segment.timelineStartUs > 0L) sequence.addGap((segment.timelineStartUs / playbackRate).toLong())
        sequence.addItem(item)
        return sequence.build()
    }

    private fun staticSpeed(speed: Float) = object : SpeedProvider {
        override fun getSpeed(presentationTimeUs: Long): Float = speed
        override fun getNextSpeedChangeTimeUs(timeUs: Long): Long = C.TIME_UNSET
    }

    private fun visualEffects(segment: TimelineSegment): List<androidx.media3.common.Effect> {
        val effects = mutableListOf<androidx.media3.common.Effect>()
        segment.effects.filter { it.enabled }.forEach { effect ->
            when (effect.kind.lowercase()) {
                "grayscale", "black-and-white", "b&w" -> effects += RgbFilter.createGrayscaleFilter()
                "negative", "invert" -> effects += RgbFilter.createInvertedFilter()
                "brightness" -> effects += Brightness(effect.parameters["value"] ?: 0f)
                "contrast" -> effects += Contrast(effect.parameters["value"] ?: 0f)
            }
        }
        return effects
    }
}
