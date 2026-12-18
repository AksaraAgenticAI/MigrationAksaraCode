package my.aksara.nativeapp.feature.chat.videoeditor

import kotlin.math.max
import kotlin.math.min

data class EvaluatedSegment(
    val trackId: String,
    val segmentId: String,
    val kind: TrackKind,
    val assetUri: String,
    val sourceTimeUs: Long,
    val localTimeUs: Long,
    val opacity: Float,
    val volume: Float,
    val x: Float,
    val y: Float,
    val scaleX: Float,
    val scaleY: Float,
    val rotation: Float,
    val brightness: Float,
    val contrast: Float,
    val saturation: Float,
    val effects: List<TimelineEffect>
)

data class TimelineRenderPlan(
    val projectId: String,
    val playheadUs: Long,
    val durationUs: Long,
    val videoLayers: List<EvaluatedSegment>,
    val audioLayers: List<EvaluatedSegment>,
    val activeTransitions: List<TimelineTransition>
) {
    companion object {
        fun build(project: VideoEditorProject, playheadUs: Long): TimelineRenderPlan {
            val time = playheadUs.coerceIn(0L, project.durationUs)
            val tracks = project.tracks
            val visualKinds = setOf(TrackKind.VIDEO, TrackKind.IMAGE, TrackKind.OVERLAY, TrackKind.STICKER)
            val hasSoloVisual = tracks.any { it.kind in visualKinds && it.solo && it.visible }
            val hasSoloAudio = tracks.any { it.kind == TrackKind.AUDIO && it.solo && !it.muted && it.visible }
            val ordered = tracks.sortedBy { renderOrder(it.kind) }
            val video = mutableListOf<EvaluatedSegment>()
            val audio = mutableListOf<EvaluatedSegment>()

            ordered.forEach { track ->
                if (!track.visible) return@forEach
                if (track.kind == TrackKind.AUDIO && (track.muted || (hasSoloAudio && !track.solo))) return@forEach
                if (track.kind in visualKinds && hasSoloVisual && !track.solo) return@forEach
                track.segments.forEach { segment ->
                    if (time !in segment.timelineStartUs until segment.timelineEndUs) return@forEach
                    val local = time - segment.timelineStartUs
                    val source = segment.sourceStartUs + (local.toDouble() * segment.speed).toLong()
                    fun value(property: KeyframeProperty, fallback: Float): Float =
                        evaluate(segment.keyframes.filter { it.property == property }, local, fallback)
                    val evaluated = EvaluatedSegment(
                        trackId = track.id,
                        segmentId = segment.id,
                        kind = track.kind,
                        assetUri = segment.assetUri,
                        sourceTimeUs = source.coerceIn(segment.sourceStartUs, segment.sourceEndUs - 1L),
                        localTimeUs = local,
                        opacity = value(KeyframeProperty.OPACITY, segment.opacity).coerceIn(0f, 1f),
                        volume = if (track.kind == TrackKind.AUDIO) value(KeyframeProperty.VOLUME, segment.volume).coerceIn(0f, 4f) else segment.volume,
                        x = value(KeyframeProperty.X, 0f),
                        y = value(KeyframeProperty.Y, 0f),
                        scaleX = value(KeyframeProperty.SCALE_X, 1f).coerceAtLeast(0.01f),
                        scaleY = value(KeyframeProperty.SCALE_Y, 1f).coerceAtLeast(0.01f),
                        rotation = value(KeyframeProperty.ROTATION, 0f),
                        brightness = value(KeyframeProperty.BRIGHTNESS, 0f),
                        contrast = value(KeyframeProperty.CONTRAST, 0f),
                        saturation = value(KeyframeProperty.SATURATION, 1f),
                        effects = segment.effects.filter { it.enabled }
                    )
                    if (track.kind == TrackKind.AUDIO) audio += evaluated else video += evaluated
                }
            }
            val activeIds = (video + audio).map { it.segmentId }.toSet()
            val transitions = project.transitions.filter {
                it.fromSegmentId in activeIds || it.toSegmentId in activeIds
            }
            return TimelineRenderPlan(project.id, time, project.durationUs, video, audio, transitions)
        }

        private fun renderOrder(kind: TrackKind): Int = when (kind) {
            TrackKind.VIDEO -> 0
            TrackKind.IMAGE -> 1
            TrackKind.OVERLAY -> 2
            TrackKind.STICKER -> 3
            TrackKind.TEXT -> 4
            TrackKind.EFFECT -> 5
            TrackKind.AUDIO -> 6
        }

        internal fun evaluate(
            frames: List<TimelineKeyframe>,
            timeUs: Long,
            fallback: Float
        ): Float {
            return evaluateOrdered(frames.sortedBy { it.timeUs },timeUs,fallback)
        }

        /** Hot render path accepts immutable frames sorted once when the composition is built. */
        internal fun evaluateOrdered(ordered:List<TimelineKeyframe>,timeUs:Long,fallback:Float):Float {
            if(ordered.isEmpty())return fallback
            if (timeUs <= ordered.first().timeUs) return ordered.first().value
            if (timeUs >= ordered.last().timeUs) return ordered.last().value
            var lo=0;var hi=ordered.size
            while(lo<hi){val mid=lo+(hi-lo)/2;if(ordered[mid].timeUs<timeUs)lo=mid+1 else hi=mid}
            val rightIndex=lo
            if (rightIndex <= 0) return ordered.first().value
            val left = ordered[rightIndex - 1]
            val right = ordered[rightIndex]
            val span = (right.timeUs - left.timeUs).coerceAtLeast(1L)
            val raw = ((timeUs - left.timeUs).toDouble() / span.toDouble()).toFloat().coerceIn(0f, 1f)
            val t = when (left.interpolation) {
                KeyframeInterpolation.LINEAR -> raw
                KeyframeInterpolation.EASE_IN -> raw * raw
                KeyframeInterpolation.EASE_OUT -> 1f - (1f - raw) * (1f - raw)
                KeyframeInterpolation.EASE_IN_OUT -> if (raw < 0.5f) 2f * raw * raw else 1f - (-2f * raw + 2f).let { it * it } / 2f
            }
            return left.value + (right.value - left.value) * t
        }
    }
}
