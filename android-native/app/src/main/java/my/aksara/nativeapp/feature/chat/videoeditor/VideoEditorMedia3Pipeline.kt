@file:OptIn(androidx.media3.common.util.UnstableApi::class)

package my.aksara.nativeapp.feature.chat.videoeditor

import android.content.Context
import android.net.Uri
import android.util.Pair
import android.text.SpannableString
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.text.style.RelativeSizeSpan
import android.text.style.StyleSpan
import android.graphics.Typeface
import android.graphics.Matrix
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.OverlaySettings
import androidx.media3.common.util.Size
import androidx.media3.common.VideoCompositorSettings
import androidx.media3.common.audio.GainProcessor
import androidx.media3.common.audio.GainProcessor.GainProvider
import androidx.media3.common.audio.SpeedProvider
import androidx.media3.common.audio.ToInt16PcmAudioProcessor
import androidx.media3.common.audio.ChannelMixingAudioProcessor
import androidx.media3.common.audio.ChannelMixingMatrix
import androidx.media3.common.audio.SonicAudioProcessor
import androidx.media3.effect.Brightness
import androidx.media3.effect.MatrixTransformation
import androidx.media3.effect.OverlayEffect
import androidx.media3.effect.HslAdjustment
import androidx.media3.effect.Presentation
import androidx.media3.effect.ScaleAndRotateTransformation
import androidx.media3.effect.StaticOverlaySettings
import androidx.media3.effect.TextOverlay
import androidx.media3.effect.RgbMatrix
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
    data class RenderSettings(
        val aspect: String = "Original",
        val rotationDegrees: Float = 0f,
        val filter: String = "Original",
        val brightness: Float = 0f,
        val contrast: Float = 0f,
        val zoomStart: Float = 1f,
        val zoomEnd: Float = 1f,
        val panStartX: Float = 0f,
        val panEndX: Float = 0f,
        val panStartY: Float = 0f,
        val panEndY: Float = 0f,
        val transition: String = "Cut",
        val fadeDurationUs: Long = 350_000L,
        val title: String = "",
        val subtitle: String = "",
        val textStyle: String = "Bold",
        val textPosition: String = "Bottom",
        val originalAudioVolume: Float = 1f,
        val musicVolume: Float = 0.8f,
        val musicFadeInUs: Long = 500_000L
    )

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
        playbackRate: Float = 1f,
        settings: RenderSettings = RenderSettings()
    ): BuildResult {
        require(playbackRate.isFinite() && playbackRate in 0.25f..4f) { "Playback speed di luar julat." }
        require(project.durationUs > 0L) { "Timeline masih kosong." }
        require(project.tracks.flatMap { it.segments }.all { it.speed * playbackRate in 0.25f..4f }) {
            "Gabungan kelajuan segmen dan kelajuan projek mesti antara 0.25× hingga 4×."
        }
        require(project.transitions.isEmpty()) {
            "Export dihentikan: transition silang belum disokong oleh Media3 Composition. Buang transition dahulu supaya output tidak mengelirukan."
        }

        val visualKinds = setOf(TrackKind.VIDEO, TrackKind.IMAGE, TrackKind.OVERLAY, TrackKind.STICKER)
        val hasSoloVisual = project.tracks.any { it.kind in visualKinds && it.solo && it.visible }
        val hasSoloAudio = project.tracks.any { it.kind == TrackKind.AUDIO && it.solo && !it.muted && it.visible }
        val enabledTracks = project.tracks.filter { track ->
            track.visible &&
                when (track.kind) {
                    TrackKind.AUDIO -> !track.muted && (!hasSoloAudio || track.solo)
                    in visualKinds -> !hasSoloVisual || track.solo
                    else -> true
                }
        }
        val audioInputs=enabledTracks.sumOf{track->
            when(track.kind){
                TrackKind.AUDIO->track.segments.size
                TrackKind.VIDEO->if(includeOriginalVideoAudio&&!track.muted&&!hasSoloAudio)track.segments.count{!context.contentResolver.getType(Uri.parse(it.assetUri)).orEmpty().startsWith("image/")} else 0
                else->0
            }
        }
        val normalizeForMix=audioInputs>1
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
                        videoSequences += visualSequence(segment, isImage, playbackRate, settings)
                        videoLayers += segment
                        if (includeOriginalVideoAudio && !track.muted && !hasSoloAudio && !isImage) {
                            audioSequences += audioSequence(segment, playbackRate, settings.originalAudioVolume, 0L, normalizeForMix)
                        }
                    }
                    TrackKind.IMAGE, TrackKind.OVERLAY, TrackKind.STICKER -> {
                        val mime = context.contentResolver.getType(Uri.parse(segment.assetUri)).orEmpty()
                        val isImage = mime.startsWith("image/") || track.kind != TrackKind.VIDEO
                        videoSequences += visualSequence(segment, isImage, playbackRate, settings)
                        videoLayers += segment
                    }
                    TrackKind.AUDIO -> audioSequences += audioSequence(segment, playbackRate, settings.musicVolume, if (segment.timelineStartUs == 0L) settings.musicFadeInUs else 0L, normalizeForMix)
                    TrackKind.TEXT -> warnings += "Track teks '${track.name}' belum mempunyai asset overlay yang boleh dirender."
                    TrackKind.EFFECT -> warnings += "Track kesan '${track.name}' belum dipetakan kepada Media3 Effect."
                }
            }
        }

        require(videoSequences.isNotEmpty()) { "Tiada lapisan video atau imej yang boleh dieksport." }

        // Video sequences are deliberately added first. Their order is the input order used by
        // VideoCompositorSettings for per-layer transforms and opacity keyframes.
        val sequences = videoSequences + audioSequences
        val layerKeyframes=videoLayers.map{segment->segment.keyframes.groupBy{it.property}.mapValues{(_,frames)->frames.sortedBy{it.timeUs}}}
        val compositor = object : VideoCompositorSettings {
            override fun getOutputSize(inputSizes: List<Size>): Size = Size(project.width, project.height)

            override fun getOverlaySettings(inputId: Int, presentationTimeUs: Long): OverlaySettings {
                val segment = videoLayers.getOrNull(inputId) ?: return object : OverlaySettings {}
                val localUs = ((presentationTimeUs - (segment.timelineStartUs / playbackRate).toLong()).coerceAtLeast(0L) * playbackRate).toLong()
                fun value(property: KeyframeProperty, fallback: Float): Float =
                    TimelineRenderPlan.evaluateOrdered(layerKeyframes[inputId][property].orEmpty(),localUs,fallback)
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
        val composition = Composition.Builder(sequences)
            .setVideoCompositorSettings(compositor)
            .setEffects(Effects(emptyList(), compositionEffects(project, settings, playbackRate)))
            .build()
        return BuildResult(composition, videoSequences.size, audioSequences.size, warnings.distinct())
    }

    private fun visualSequence(segment: TimelineSegment, image: Boolean, playbackRate: Float, settings: RenderSettings): EditedMediaItemSequence {
        val uri = Uri.parse(segment.assetUri)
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
            .setRemoveAudio(true)
        if (!image) {
            itemBuilder.setDurationUs(segment.assetDurationUs)
            itemBuilder.setSpeed(staticSpeed(segment.speed * playbackRate))
        }
        val item = itemBuilder.setEffects(Effects(emptyList(), visualEffects(segment, settings, playbackRate))).build()
        val sequence = EditedMediaItemSequence.Builder(setOf(C.TRACK_TYPE_VIDEO))
        if (segment.timelineStartUs > 0L) sequence.addGap((segment.timelineStartUs / playbackRate).toLong())
        sequence.addItem(item)
        return sequence.build()
    }

    private fun audioSequence(
        segment: TimelineSegment,
        playbackRate: Float,
        gainMultiplier: Float,
        fadeInUs: Long,
        normalizeForMix:Boolean
    ): EditedMediaItemSequence {
        val mediaItem = MediaItem.Builder()
            .setUri(Uri.parse(segment.assetUri))
            .setClippingConfiguration(
                MediaItem.ClippingConfiguration.Builder()
                    .setStartPositionMs(TimeUnit.MICROSECONDS.toMillis(segment.sourceStartUs))
                    .setEndPositionMs(TimeUnit.MICROSECONDS.toMillis(segment.sourceEndUs))
                    .build()
            )
            .build()
        val volumeFrames = segment.keyframes.filter { it.property == KeyframeProperty.VOLUME }.sortedBy { it.timeUs }
        val gain = object : GainProvider {
            override fun getGainFactorAtSamplePosition(samplePosition: Long, sampleRate: Int): Float {
                val timeUs = (samplePosition.toDouble() * 1_000_000.0 / sampleRate * playbackRate).toLong()
                val base = TimelineRenderPlan.evaluateOrdered(volumeFrames,timeUs,segment.volume)
                val fade = if (fadeInUs > 0L) (timeUs.toFloat() / fadeInUs.toFloat()).coerceIn(0f, 1f) else 1f
                return (base * gainMultiplier * fade).coerceIn(0f, 1f)
            }

            override fun isUnityUntil(samplePosition: Long, sampleRate: Int): Long {
                val timeUs = (samplePosition.toDouble() * 1_000_000.0 / sampleRate * playbackRate).toLong()
                if (getGainFactorAtSamplePosition(samplePosition, sampleRate) != 1f) return C.TIME_UNSET
                // Gain may begin changing immediately between keyframes; do not skip an interpolated ramp.
                if(volumeFrames.any{it.timeUs>timeUs}||fadeInUs>timeUs)return C.TIME_UNSET
                return C.TIME_END_OF_SOURCE
            }
        }
        val channelMixer = ChannelMixingAudioProcessor().apply {
            (1..6).forEach { inputChannels ->
                putChannelMixingMatrix(ChannelMixingMatrix.createForConstantPower(inputChannels, 2))
            }
        }
        val resampler = SonicAudioProcessor().apply { setOutputSampleRateHz(48_000) }
        val needsGain=volumeFrames.isNotEmpty()||segment.volume!=1f||gainMultiplier!=1f||fadeInUs>0L
        val processors=when{
            normalizeForMix->listOf(ToInt16PcmAudioProcessor(),channelMixer,resampler,GainProcessor(gain))
            needsGain->listOf(ToInt16PcmAudioProcessor(),GainProcessor(gain))
            else->emptyList()
        }
        val item = EditedMediaItem.Builder(mediaItem)
            .setDurationUs(segment.assetDurationUs)
            .setRemoveVideo(true)
            .setSpeed(staticSpeed(segment.speed * playbackRate))
            .setEffects(Effects(processors, emptyList()))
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

    private fun compositionEffects(project: VideoEditorProject, settings: RenderSettings, playbackRate: Float): List<androidx.media3.common.Effect> {
        val effects = mutableListOf<androidx.media3.common.Effect>()
        when (settings.filter) {
            "B&W" -> effects += RgbFilter.createGrayscaleFilter()
            "Negative" -> effects += RgbFilter.createInvertedFilter()
        }
        if (settings.brightness != 0f) effects += Brightness(settings.brightness.coerceIn(-1f, 1f))
        if (settings.contrast != 0f) effects += Contrast(settings.contrast.coerceIn(-1f, 1f))
        if (settings.rotationDegrees != 0f) effects += ScaleAndRotateTransformation.Builder().setRotationDegrees(settings.rotationDegrees).build()
        when (settings.aspect) {
            "9:16" -> effects += Presentation.createForAspectRatio(9f / 16f, Presentation.LAYOUT_SCALE_TO_FIT_WITH_CROP)
            "16:9" -> effects += Presentation.createForAspectRatio(16f / 9f, Presentation.LAYOUT_SCALE_TO_FIT_WITH_CROP)
            "1:1" -> effects += Presentation.createForAspectRatio(1f, Presentation.LAYOUT_SCALE_TO_FIT_WITH_CROP)
        }
        if (settings.zoomStart != 1f || settings.zoomEnd != 1f ||
            settings.panStartX != 0f || settings.panEndX != 0f ||
            settings.panStartY != 0f || settings.panEndY != 0f
        ) {
            val outputDurationUs = (project.durationUs / playbackRate).toLong().coerceAtLeast(1L)
            effects += MatrixTransformation { timeUs ->
                val progress = (timeUs.toFloat() / outputDurationUs.toFloat()).coerceIn(0f, 1f)
                val zoom = settings.zoomStart + (settings.zoomEnd - settings.zoomStart) * progress
                val panX = settings.panStartX + (settings.panEndX - settings.panStartX) * progress
                val panY = settings.panStartY + (settings.panEndY - settings.panStartY) * progress
                Matrix().apply { postScale(zoom, zoom); postTranslate(panX * 0.5f, panY * 0.5f) }
            }
        }
        val overlays = mutableListOf<androidx.media3.effect.TextureOverlay>()
        val anchorY = when (settings.textPosition) { "Top" -> 0.78f; "Center" -> 0f; else -> -0.78f }
        if (settings.title.isNotBlank()) {
            val styled = SpannableString(settings.title).apply {
                setSpan(ForegroundColorSpan(android.graphics.Color.WHITE), 0, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                when (settings.textStyle) {
                    "Bold" -> setSpan(StyleSpan(Typeface.BOLD), 0, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                    "Italic" -> setSpan(StyleSpan(Typeface.ITALIC), 0, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                }
            }
            val placement = StaticOverlaySettings.Builder().setBackgroundFrameAnchor(0f, anchorY).setOverlayFrameAnchor(0f, 0f).build()
            overlays += TextOverlay.createStaticTextOverlay(styled, placement)
        }
        if (settings.subtitle.isNotBlank()) {
            val styled = SpannableString(settings.subtitle).apply {
                setSpan(ForegroundColorSpan(android.graphics.Color.WHITE), 0, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                setSpan(RelativeSizeSpan(0.68f), 0, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            }
            val y = if (settings.textPosition == "Top") 0.55f else if (settings.textPosition == "Center") -0.25f else -0.92f
            val placement = StaticOverlaySettings.Builder().setBackgroundFrameAnchor(0f, y).setOverlayFrameAnchor(0f, 0f).setAlphaScale(0.92f).build()
            overlays += TextOverlay.createStaticTextOverlay(styled, placement)
        }
        if (overlays.isNotEmpty()) effects += OverlayEffect(overlays)
        return effects
    }

    private fun saturationMatrix(saturation: Float): FloatArray {
        val s = saturation.coerceIn(0f, 2f)
        return floatArrayOf(
            0.213f + 0.787f * s, 0.213f - 0.213f * s, 0.213f - 0.213f * s, 0f,
            0.715f - 0.715f * s, 0.715f + 0.285f * s, 0.715f - 0.715f * s, 0f,
            0.072f - 0.072f * s, 0.072f - 0.072f * s, 0.072f + 0.928f * s, 0f,
            0f, 0f, 0f, 1f
        )
    }

    private fun visualEffects(segment: TimelineSegment, settings: RenderSettings, playbackRate: Float): List<androidx.media3.common.Effect> {
        val effects = mutableListOf<androidx.media3.common.Effect>()
        val brightnessFrames = segment.keyframes.filter { it.property == KeyframeProperty.BRIGHTNESS }.sortedBy{it.timeUs}
        if (brightnessFrames.isNotEmpty()) {
            effects += object : RgbMatrix {
                override fun getMatrix(presentationTimeUs: Long, useHdr: Boolean): FloatArray {
                    val localUs = (presentationTimeUs * playbackRate).toLong()
                    val value = TimelineRenderPlan.evaluateOrdered(brightnessFrames, localUs, 0f).coerceIn(-1f, 1f)
                    return Brightness(value).getMatrix(presentationTimeUs, useHdr)
                }
            }
        }
        val contrastFrames = segment.keyframes.filter { it.property == KeyframeProperty.CONTRAST }.sortedBy{it.timeUs}
        if (contrastFrames.isNotEmpty()) {
            effects += object : RgbMatrix {
                override fun getMatrix(presentationTimeUs: Long, useHdr: Boolean): FloatArray {
                    val localUs = (presentationTimeUs * playbackRate).toLong()
                    val value = TimelineRenderPlan.evaluateOrdered(contrastFrames, localUs, 0f).coerceIn(-1f, 1f)
                    return Contrast(value).getMatrix(presentationTimeUs, useHdr)
                }
            }
        }
        val saturationFrames = segment.keyframes.filter { it.property == KeyframeProperty.SATURATION }.sortedBy{it.timeUs}
        if (saturationFrames.isNotEmpty()) {
            effects += object : RgbMatrix {
                override fun getMatrix(presentationTimeUs: Long, useHdr: Boolean): FloatArray {
                    val localUs = (presentationTimeUs * playbackRate).toLong()
                    val value = TimelineRenderPlan.evaluateOrdered(saturationFrames, localUs, 1f).coerceIn(0f, 2f)
                    return saturationMatrix(value)
                }
            }
        }
        segment.effects.filter { it.enabled }.forEach { effect ->
            when (effect.kind.lowercase()) {
                "grayscale", "black-and-white", "b&w" -> effects += RgbFilter.createGrayscaleFilter()
                "negative", "invert" -> effects += RgbFilter.createInvertedFilter()
                "brightness" -> effects += Brightness(effect.parameters["value"] ?: 0f)
                "contrast" -> effects += Contrast(effect.parameters["value"] ?: 0f)
                "saturation" -> effects += HslAdjustment.Builder().adjustSaturation(((effect.parameters["value"] ?: 0f) * 100f).coerceIn(-100f, 100f)).build()
            }
        }
        if (settings.transition == "Fade through black") {
            val clipDurationUs = (segment.timelineDurationUs / playbackRate).toLong().coerceAtLeast(1L)
            val fadeUs = minOf(settings.fadeDurationUs.coerceAtLeast(1L), (clipDurationUs / 2L).coerceAtLeast(1L))
            effects += object : RgbMatrix {
                override fun getMatrix(presentationTimeUs: Long, useHdr: Boolean): FloatArray {
                    val fadeIn = (presentationTimeUs.toFloat() / fadeUs.toFloat()).coerceIn(0f, 1f)
                    val fadeOut = ((clipDurationUs - presentationTimeUs).toFloat() / fadeUs.toFloat()).coerceIn(0f, 1f)
                    return Brightness(minOf(fadeIn, fadeOut) - 1f).getMatrix(presentationTimeUs, useHdr)
                }
            }
        }
        return effects
    }
}
