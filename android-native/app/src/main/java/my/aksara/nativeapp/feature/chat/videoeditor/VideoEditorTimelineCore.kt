package my.aksara.nativeapp.feature.chat.videoeditor

import java.util.UUID

enum class TrackKind { VIDEO, AUDIO, TEXT, IMAGE, OVERLAY, STICKER, EFFECT }
enum class KeyframeProperty { X, Y, SCALE_X, SCALE_Y, ROTATION, OPACITY, VOLUME, BRIGHTNESS, CONTRAST, SATURATION }
enum class KeyframeInterpolation { LINEAR, EASE_IN, EASE_OUT, EASE_IN_OUT }
enum class TransitionKind { CROSS_DISSOLVE, DIP_TO_BLACK, WIPE_LEFT, WIPE_RIGHT }

data class TimelineKeyframe(
    val property: KeyframeProperty,
    val timeUs: Long,
    val value: Float,
    val interpolation: KeyframeInterpolation = KeyframeInterpolation.LINEAR
) {
    init { require(timeUs >= 0L); require(value.isFinite()) }
}

data class TimelineEffect(
    val id: String,
    val kind: String,
    val parameters: Map<String, Float> = emptyMap(),
    val enabled: Boolean = true
)

data class TimelineTransition(
    val id: String,
    val fromSegmentId: String,
    val toSegmentId: String,
    val kind: TransitionKind,
    val durationUs: Long
) {
    init { require(durationUs > 0L); require(fromSegmentId != toSegmentId) }
}

data class TimelineSegment(
    val id: String = UUID.randomUUID().toString(),
    val trackId: String,
    val assetUri: String,
    val sourceStartUs: Long,
    val sourceEndUs: Long,
    val timelineStartUs: Long,
    val timelineDurationUs: Long,
    val speed: Float = 1f,
    val volume: Float = 1f,
    val opacity: Float = 1f,
    val keyframes: List<TimelineKeyframe> = emptyList(),
    val effects: List<TimelineEffect> = emptyList(),
    val assetDurationUs: Long = sourceEndUs
) {
    val timelineEndUs: Long get() = timelineStartUs + timelineDurationUs
    val sourceDurationUs: Long get() = sourceEndUs - sourceStartUs

    init {
        require(id.isNotBlank() && trackId.isNotBlank() && assetUri.isNotBlank())
        require(sourceStartUs >= 0L && sourceEndUs > sourceStartUs && assetDurationUs >= sourceEndUs)
        require(timelineStartUs >= 0L && timelineDurationUs > 0L && timelineStartUs<=Long.MAX_VALUE-timelineDurationUs)
        require(speed.isFinite() && speed in 0.1f..8f)
        require(volume.isFinite() && volume in 0f..4f)
        require(opacity.isFinite() && opacity in 0f..1f)
    }
}

data class TimelineTrack(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val kind: TrackKind,
    val muted: Boolean = false,
    val solo: Boolean = false,
    val locked: Boolean = false,
    val visible: Boolean = true,
    val allowOverlap: Boolean = true,
    val segments: List<TimelineSegment> = emptyList()
) {
    init {
        require(id.isNotBlank() && name.isNotBlank())
        require(segments.all { it.trackId == id })
        require(segments.map { it.id }.distinct().size == segments.size)
        if (!allowOverlap) {
            val ordered = segments.sortedBy { it.timelineStartUs }
            require(ordered.zipWithNext().all { (a, b) -> a.timelineEndUs <= b.timelineStartUs }) {
                "Segments overlap on track $name"
            }
        }
    }
}

data class VideoEditorProject(
    val id: String = UUID.randomUUID().toString(),
    val name: String = "Aksara Project",
    val width: Int = 1920,
    val height: Int = 1080,
    val frameRate: Int = 30,
    val backgroundArgb: Long = 0xFF000000,
    val tracks: List<TimelineTrack>,
    val transitions: List<TimelineTransition> = emptyList(),
    val revision: Int = 1
) {
    val durationUs: Long get() = tracks.flatMap { it.segments }.maxOfOrNull { it.timelineEndUs } ?: 0L

    init {
        require(id.isNotBlank() && name.isNotBlank())
        require(width>0 && height>0 && width.toLong()*height<=Int.MAX_VALUE/4L)
        require(frameRate>0)
        require(revision >= 1)
        require(tracks.map { it.id }.distinct().size == tracks.size)
        val segmentIds = tracks.flatMap { it.segments }.map { it.id }
        require(segmentIds.distinct().size == segmentIds.size)
        require(transitions.all { t -> t.fromSegmentId in segmentIds && t.toSegmentId in segmentIds })
    }
}

class VideoEditorStore(
    initial: VideoEditorProject,
    private val historyLimit: Int = 100,
    private val idFactory: () -> String = { UUID.randomUUID().toString() }
) {
    private val undoHistory = ArrayDeque<VideoEditorProject>()
    private val redoHistory = ArrayDeque<VideoEditorProject>()
    var project: VideoEditorProject = initial
        private set

    val canUndo: Boolean get() = undoHistory.isNotEmpty()
    val canRedo: Boolean get() = redoHistory.isNotEmpty()

    @Synchronized
    fun setCanvas(width:Int,height:Int,frameRate:Int){
        commit(project.copy(width=width,height=height,frameRate=frameRate))
    }

    @Synchronized
    fun addSegment(
        trackId: String,
        assetUri: String,
        sourceStartUs: Long,
        sourceEndUs: Long,
        timelineStartUs: Long,
        speed: Float = 1f,
        volume: Float = 1f,
        opacity: Float = 1f
    ): String? {
        val track = project.tracks.firstOrNull { it.id == trackId } ?: return null
        if (track.locked) return null
        val segment = runCatching {
            TimelineSegment(
                id = idFactory(),
                trackId = trackId,
                assetUri = assetUri,
                sourceStartUs = sourceStartUs,
                sourceEndUs = sourceEndUs,
                timelineStartUs = timelineStartUs,
                timelineDurationUs = ((sourceEndUs - sourceStartUs).toDouble() / speed).toLong(),
                speed = speed,
                volume = volume,
                opacity = opacity
            )
        }.getOrNull() ?: return null
        return runCatching {
            replaceTrack(track.copy(segments = track.segments + segment))
            segment.id
        }.getOrNull()
    }

    @Synchronized
    fun updateTrack(
        trackId: String,
        muted: Boolean? = null,
        solo: Boolean? = null,
        locked: Boolean? = null,
        visible: Boolean? = null
    ): Boolean {
        val track = project.tracks.firstOrNull { it.id == trackId } ?: return false
        val updated = track.copy(
            muted = muted ?: track.muted,
            solo = solo ?: track.solo,
            locked = locked ?: track.locked,
            visible = visible ?: track.visible
        )
        replaceTrack(updated)
        return true
    }

    @Synchronized
    fun moveTrack(trackId: String, newIndex: Int): Boolean {
        val oldIndex = project.tracks.indexOfFirst { it.id == trackId }
        if (oldIndex < 0 || newIndex !in project.tracks.indices) return false
        if (oldIndex == newIndex) return true
        val tracks = project.tracks.toMutableList()
        val moved = tracks.removeAt(oldIndex)
        tracks.add(newIndex, moved)
        commit(project.copy(tracks = tracks))
        return true
    }

    @Synchronized
    fun addTrack(name: String, kind: TrackKind, allowOverlap: Boolean = true): String {
        val id = idFactory()
        commit(project.copy(tracks = project.tracks + TimelineTrack(id = id, name = name, kind = kind, allowOverlap = allowOverlap)))
        return id
    }

    @Synchronized
    fun split(trackId: String, segmentId: String, atTimelineUs: Long): Boolean {
        val track = project.tracks.firstOrNull { it.id == trackId } ?: return false
        if (track.locked) return false
        val segment = track.segments.firstOrNull { it.id == segmentId } ?: return false
        if (atTimelineUs <= segment.timelineStartUs || atTimelineUs >= segment.timelineEndUs) return false
        val leftDuration = atTimelineUs - segment.timelineStartUs
        val sourceCut = segment.sourceStartUs + (leftDuration.toDouble() * segment.speed).toLong()
        if (sourceCut <= segment.sourceStartUs || sourceCut >= segment.sourceEndUs) return false
        val left = segment.copy(sourceEndUs = sourceCut, timelineDurationUs = leftDuration)
        val right = segment.copy(
            id = idFactory(),
            sourceStartUs = sourceCut,
            timelineStartUs = atTimelineUs,
            timelineDurationUs = segment.timelineEndUs - atTimelineUs
        )
        replaceTrack(track.copy(segments = track.segments.flatMap { if (it.id == segmentId) listOf(left, right) else listOf(it) }))
        return true
    }

    @Synchronized
    fun trim(trackId: String, segmentId: String, newStartUs: Long, newEndUs: Long): Boolean {
        val track = project.tracks.firstOrNull { it.id == trackId } ?: return false
        if (track.locked) return false
        val segment = track.segments.firstOrNull { it.id == segmentId } ?: return false
        if (newStartUs < 0L || newEndUs <= newStartUs) return false
        val sourceStart = segment.sourceStartUs + ((newStartUs - segment.timelineStartUs).toDouble() * segment.speed).toLong()
        val sourceEnd = segment.sourceStartUs + ((newEndUs - segment.timelineStartUs).toDouble() * segment.speed).toLong()
        if (sourceStart < 0L || sourceEnd <= sourceStart || sourceEnd > segment.assetDurationUs) return false
        val updated = segment.copy(
            sourceStartUs = sourceStart,
            sourceEndUs = sourceEnd,
            timelineStartUs = newStartUs,
            timelineDurationUs = newEndUs - newStartUs
        )
        return runCatching {
            replaceTrack(track.copy(segments = track.segments.map { if (it.id == segmentId) updated else it }))
            true
        }.getOrDefault(false)
    }

    @Synchronized
    fun move(trackId: String, segmentId: String, newTimelineStartUs: Long): Boolean {
        val track = project.tracks.firstOrNull { it.id == trackId } ?: return false
        val segment = track.segments.firstOrNull { it.id == segmentId } ?: return false
        if (track.locked || newTimelineStartUs < 0L) return false
        if(newTimelineStartUs>Long.MAX_VALUE-segment.timelineDurationUs)return false
        val moved = segment.copy(timelineStartUs = newTimelineStartUs)
        val updated = track.copy(segments = track.segments.map { if (it.id == segmentId) moved else it })
        return runCatching { replaceTrack(updated) }.isSuccess
    }

    @Synchronized
    fun duplicate(trackId: String, segmentId: String, offsetUs: Long? = null): String? {
        val track = project.tracks.firstOrNull { it.id == trackId } ?: return null
        val segment = track.segments.firstOrNull { it.id == segmentId } ?: return null
        if (track.locked) return null
        val copy = segment.copy(
            id = idFactory(),
            timelineStartUs = segment.timelineEndUs + (offsetUs ?: 0L)
        )
        return runCatching {
            replaceTrack(track.copy(segments = track.segments + copy))
            copy.id
        }.getOrNull()
    }

    @Synchronized
    fun remove(trackId: String, segmentId: String, ripple: Boolean = false): Boolean {
        val track = project.tracks.firstOrNull { it.id == trackId } ?: return false
        val segment = track.segments.firstOrNull { it.id == segmentId } ?: return false
        if (track.locked) return false
        val remaining = track.segments.filterNot { it.id == segmentId }.map {
            if (ripple && it.timelineStartUs >= segment.timelineEndUs) it.copy(timelineStartUs = it.timelineStartUs - segment.timelineDurationUs) else it
        }
        val transitions = project.transitions.filterNot { it.fromSegmentId == segmentId || it.toSegmentId == segmentId }
        commit(project.copy(tracks = project.tracks.map { if (it.id == trackId) track.copy(segments = remaining) else it }, transitions = transitions))
        return true
    }

    @Synchronized
    fun setKeyframe(trackId: String, segmentId: String, keyframe: TimelineKeyframe): Boolean {
        val track = project.tracks.firstOrNull { it.id == trackId } ?: return false
        val segment = track.segments.firstOrNull { it.id == segmentId } ?: return false
        if (track.locked || keyframe.timeUs > segment.timelineDurationUs) return false
        val frames = segment.keyframes.filterNot { it.property == keyframe.property && it.timeUs == keyframe.timeUs } + keyframe
        replaceTrack(track.copy(segments = track.segments.map { if (it.id == segmentId) segment.copy(keyframes = frames.sortedBy { frame -> frame.timeUs }) else it }))
        return true
    }

    @Synchronized
    fun setTransition(transition: TimelineTransition): Boolean {
        val ids = project.tracks.flatMap { it.segments }.map { it.id }.toSet()
        if (transition.fromSegmentId !in ids || transition.toSegmentId !in ids) return false
        val next = project.transitions.filterNot { it.fromSegmentId == transition.fromSegmentId && it.toSegmentId == transition.toSegmentId } + transition
        commit(project.copy(transitions = next))
        return true
    }

    @Synchronized
    fun undo(): Boolean {
        if (undoHistory.isEmpty()) return false
        redoHistory.addLast(project)
        project = undoHistory.removeLast()
        return true
    }

    @Synchronized
    fun redo(): Boolean {
        if (redoHistory.isEmpty()) return false
        undoHistory.addLast(project)
        project = redoHistory.removeLast()
        return true
    }

    private fun replaceTrack(track: TimelineTrack) {
        commit(project.copy(tracks = project.tracks.map { if (it.id == track.id) track else it }))
    }

    private fun commit(next: VideoEditorProject) {
        undoHistory.addLast(project)
        while (undoHistory.size > historyLimit) undoHistory.removeFirst()
        redoHistory.clear()
        project = next
    }
}
