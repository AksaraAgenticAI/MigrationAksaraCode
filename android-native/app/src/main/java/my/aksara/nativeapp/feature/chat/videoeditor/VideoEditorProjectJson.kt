package my.aksara.nativeapp.feature.chat.videoeditor

import org.json.JSONArray
import org.json.JSONObject

/**
 * Versioned, forward-compatible persistence for the native multi-track project model.
 * Asset URIs are references, not copied media; callers must retain access or manage copies.
 */
object VideoEditorProjectJson {
    const val FORMAT = "aksara-video-project"
    const val CURRENT_VERSION = 6

    fun encode(project: VideoEditorProject): String = JSONObject().apply {
        put("format", FORMAT)
        put("version", CURRENT_VERSION)
        put("project", JSONObject().apply {
            put("id", project.id)
            put("name", project.name)
            put("width", project.width)
            put("height", project.height)
            put("frameRate", project.frameRate)
            put("backgroundArgb", project.backgroundArgb)
            put("revision", project.revision)
            put("tracks", JSONArray().apply {
                project.tracks.forEach { track ->
                    put(JSONObject().apply {
                        put("id", track.id)
                        put("name", track.name)
                        put("kind", track.kind.name)
                        put("muted", track.muted)
                        put("solo", track.solo)
                        put("locked", track.locked)
                        put("visible", track.visible)
                        put("allowOverlap", track.allowOverlap)
                        put("segments", JSONArray().apply {
                            track.segments.forEach { segment ->
                                put(JSONObject().apply {
                                    put("id", segment.id)
                                    put("trackId", segment.trackId)
                                    put("assetUri", segment.assetUri)
                                    put("sourceStartUs", segment.sourceStartUs)
                                    put("sourceEndUs", segment.sourceEndUs)
                                    put("assetDurationUs", segment.assetDurationUs)
                                    put("timelineStartUs", segment.timelineStartUs)
                                    put("timelineDurationUs", segment.timelineDurationUs)
                                    put("speed", segment.speed.toDouble())
                                    put("volume", segment.volume.toDouble())
                                    put("opacity", segment.opacity.toDouble())
                                    put("keyframes", JSONArray().apply {
                                        segment.keyframes.forEach { frame ->
                                            put(JSONObject().apply {
                                                put("property", frame.property.name)
                                                put("timeUs", frame.timeUs)
                                                put("value", frame.value.toDouble())
                                                put("interpolation", frame.interpolation.name)
                                            })
                                        }
                                    })
                                    put("effects", JSONArray().apply {
                                        segment.effects.forEach { effect ->
                                            put(JSONObject().apply {
                                                put("id", effect.id)
                                                put("kind", effect.kind)
                                                put("enabled", effect.enabled)
                                                put("parameters", JSONObject().apply {
                                                    effect.parameters.forEach { (key, value) -> put(key, value.toDouble()) }
                                                })
                                            })
                                        }
                                    })
                                })
                            }
                        })
                    })
                }
            })
            put("transitions", JSONArray().apply {
                project.transitions.forEach { transition ->
                    put(JSONObject().apply {
                        put("id", transition.id)
                        put("fromSegmentId", transition.fromSegmentId)
                        put("toSegmentId", transition.toSegmentId)
                        put("kind", transition.kind.name)
                        put("durationUs", transition.durationUs)
                    })
                }
            })
        })
    }.toString()

    fun decode(raw: String): VideoEditorProject {
        val root = JSONObject(raw)
        require(root.optString("format") == FORMAT) { "Unsupported project format" }
        val version = root.optInt("version", 0)
        require(version in 1..CURRENT_VERSION) { "Unsupported project version: $version" }
        val data = root.optJSONObject("project") ?: root
        val tracksJson = data.optJSONArray("tracks") ?: JSONArray()
        val tracks = (0 until tracksJson.length()).map { index ->
            val trackJson = tracksJson.getJSONObject(index)
            val trackId = trackJson.getString("id")
            val segmentsJson = trackJson.optJSONArray("segments") ?: JSONArray()
            val segments = (0 until segmentsJson.length()).map { segmentIndex ->
                val segmentJson = segmentsJson.getJSONObject(segmentIndex)
                val keyframesJson = segmentJson.optJSONArray("keyframes") ?: JSONArray()
                val keyframes = (0 until keyframesJson.length()).map { frameIndex ->
                    val frame = keyframesJson.getJSONObject(frameIndex)
                    TimelineKeyframe(
                        property = enumValueOf(frame.getString("property")),
                        timeUs = frame.getLong("timeUs"),
                        value = frame.getDouble("value").toFloat(),
                        interpolation = enumValueOf(frame.optString("interpolation", "LINEAR"))
                    )
                }
                val effectsJson = segmentJson.optJSONArray("effects") ?: JSONArray()
                val effects = (0 until effectsJson.length()).map { effectIndex ->
                    val effect = effectsJson.getJSONObject(effectIndex)
                    val params = effect.optJSONObject("parameters") ?: JSONObject()
                    val values = buildMap {
                        params.keys().forEach { key -> put(key, params.getDouble(key).toFloat()) }
                    }
                    TimelineEffect(
                        id = effect.getString("id"),
                        kind = effect.getString("kind"),
                        parameters = values,
                        enabled = effect.optBoolean("enabled", true)
                    )
                }
                TimelineSegment(
                    id = segmentJson.getString("id"),
                    trackId = segmentJson.optString("trackId", trackId),
                    assetUri = segmentJson.getString("assetUri"),
                    sourceStartUs = segmentJson.getLong("sourceStartUs"),
                    sourceEndUs = segmentJson.getLong("sourceEndUs"),
                    assetDurationUs = segmentJson.optLong("assetDurationUs", segmentJson.getLong("sourceEndUs")),
                    timelineStartUs = segmentJson.getLong("timelineStartUs"),
                    timelineDurationUs = segmentJson.getLong("timelineDurationUs"),
                    speed = segmentJson.optDouble("speed", 1.0).toFloat(),
                    volume = segmentJson.optDouble("volume", 1.0).toFloat(),
                    opacity = segmentJson.optDouble("opacity", 1.0).toFloat(),
                    keyframes = keyframes,
                    effects = effects
                )
            }
            TimelineTrack(
                id = trackId,
                name = trackJson.optString("name", trackId),
                kind = enumValueOf(trackJson.getString("kind")),
                muted = trackJson.optBoolean("muted", false),
                solo = trackJson.optBoolean("solo", false),
                locked = trackJson.optBoolean("locked", false),
                visible = trackJson.optBoolean("visible", true),
                allowOverlap = trackJson.optBoolean("allowOverlap", true),
                segments = segments
            )
        }
        val transitionsJson = data.optJSONArray("transitions") ?: JSONArray()
        val transitions = (0 until transitionsJson.length()).map { index ->
            val item = transitionsJson.getJSONObject(index)
            TimelineTransition(
                id = item.getString("id"),
                fromSegmentId = item.getString("fromSegmentId"),
                toSegmentId = item.getString("toSegmentId"),
                kind = enumValueOf(item.getString("kind")),
                durationUs = item.getLong("durationUs")
            )
        }
        return VideoEditorProject(
            id = data.optString("id", "imported-project"),
            name = data.optString("name", "Aksara Project"),
            width = data.optInt("width", 1920),
            height = data.optInt("height", 1080),
            frameRate = data.optInt("frameRate", 30),
            backgroundArgb = data.optLong("backgroundArgb", 0xFF000000),
            tracks = tracks,
            transitions = transitions,
            revision = data.optInt("revision", 1).coerceAtLeast(1)
        )
    }
}
