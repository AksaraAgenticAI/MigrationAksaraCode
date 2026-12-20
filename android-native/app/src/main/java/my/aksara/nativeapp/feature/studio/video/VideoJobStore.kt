package my.aksara.nativeapp.feature.studio.video

import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * Persistent Generate Video metadata. One JSON document written atomically (temp file + rename) so a process kill
 * never leaves a half-written index. Media, references and thumbnails live in app-private sub-directories.
 */
internal class VideoJobStore(private val root: File) {
    val mediaDir: File get() = File(root, "media").apply { mkdirs() }
    val referenceDir: File get() = File(root, "references").apply { mkdirs() }
    val thumbnailDir: File get() = File(root, "thumbnails").apply { mkdirs() }
    private val index get() = File(root, "jobs.json")
    private val lock = Any()

    fun list(): List<VideoJob> = synchronized(lock) { read() }.sortedByDescending { it.createdAt }

    fun get(id: String): VideoJob? = synchronized(lock) { read().firstOrNull { it.id == id } }

    fun upsert(job: VideoJob) = synchronized(lock) {
        write(read().filterNot { it.id == job.id } + job)
    }

    /** Atomic read-modify-write; returns the stored value, or null when the job no longer exists. */
    fun update(id: String, change: (VideoJob) -> VideoJob): VideoJob? = synchronized(lock) {
        val jobs = read()
        val current = jobs.firstOrNull { it.id == id } ?: return@synchronized null
        val next = change(current)
        write(jobs.map { if (it.id == id) next else it })
        next
    }

    /** Deletes a job and the app-private files it owns. Exported copies in shared storage are never touched. */
    fun delete(id: String): Boolean = synchronized(lock) {
        val jobs = read()
        val job = jobs.firstOrNull { it.id == id } ?: return@synchronized false
        listOfNotNull(job.outputPath, job.thumbnailPath, job.referencePath).map(::File)
            .filter { owned(it) && jobs.none { other -> other.id != id && other.referencePath == it.path } }
            .forEach { it.delete() }
        write(jobs.filterNot { it.id == id })
        true
    }

    private fun owned(file: File): Boolean = runCatching { file.canonicalPath.startsWith(root.canonicalPath + File.separator) }.getOrDefault(false)

    private fun read(): List<VideoJob> {
        val file = index
        if (!file.isFile) return emptyList()
        return runCatching { VideoJobCodec.decode(file.readText()) }.getOrDefault(emptyList())
    }

    private fun write(jobs: List<VideoJob>) {
        root.mkdirs()
        val temp = File(root, "jobs.json.tmp")
        temp.writeText(VideoJobCodec.encode(jobs))
        if (!temp.renameTo(index)) {
            index.delete()
            check(temp.renameTo(index)) { "Could not persist Generate Video history" }
        }
    }
}

internal object VideoJobCodec {
    private const val VERSION = 1

    fun encode(jobs: List<VideoJob>): String = JSONObject().put("version", VERSION).put("jobs", JSONArray().apply {
        jobs.forEach { j ->
            put(JSONObject()
                .put("id", j.id).put("key", j.idempotencyKey).put("provider", j.providerId).put("mode", j.mode.name)
                .put("prompt", j.prompt).put("reference", j.referencePath ?: JSONObject.NULL).put("referenceBytes", j.referenceBytes)
                .put("duration", j.durationSeconds).put("state", j.state.name).put("createdAt", j.createdAt).put("updatedAt", j.updatedAt)
                .put("remoteId", j.remoteId ?: JSONObject.NULL).put("progress", j.progressPercent ?: JSONObject.NULL)
                .put("error", j.error ?: JSONObject.NULL).put("retryable", j.retryable)
                .put("output", j.outputPath ?: JSONObject.NULL).put("thumbnail", j.thumbnailPath ?: JSONObject.NULL)
                .put("width", j.width).put("height", j.height).put("durationMs", j.durationMs).put("bytes", j.bytes))
        }
    }).toString()

    fun decode(raw: String): List<VideoJob> {
        val root = JSONObject(raw)
        if (root.optInt("version") != VERSION) return emptyList()
        val rows = root.optJSONArray("jobs") ?: return emptyList()
        return (0 until rows.length()).mapNotNull { i ->
            val o = rows.optJSONObject(i) ?: return@mapNotNull null
            runCatching {
                VideoJob(
                    id = o.getString("id"), idempotencyKey = o.getString("key"), providerId = o.getString("provider"),
                    mode = VideoMode.valueOf(o.getString("mode")), prompt = o.getString("prompt"),
                    referencePath = o.optStringOrNull("reference"), referenceBytes = o.optLong("referenceBytes"),
                    durationSeconds = o.getInt("duration"), state = VideoJobState.valueOf(o.getString("state")),
                    createdAt = o.getLong("createdAt"), updatedAt = o.getLong("updatedAt"),
                    remoteId = o.optStringOrNull("remoteId"),
                    progressPercent = if (o.isNull("progress")) null else o.optInt("progress").coerceIn(0, 100),
                    error = o.optStringOrNull("error"), retryable = o.optBoolean("retryable"),
                    outputPath = o.optStringOrNull("output"), thumbnailPath = o.optStringOrNull("thumbnail"),
                    width = o.optInt("width"), height = o.optInt("height"), durationMs = o.optLong("durationMs"), bytes = o.optLong("bytes"),
                )
            }.getOrNull()
        }
    }

    private fun JSONObject.optStringOrNull(key: String): String? = if (isNull(key)) null else optString(key).takeIf { it.isNotEmpty() }
}
