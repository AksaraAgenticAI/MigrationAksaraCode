package my.aksara.nativeapp.feature.hikes

import android.content.Context
import android.util.Xml
import java.io.File
import java.io.InputStream
import java.util.Locale
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

/** What the library lists without reading a track. */
internal data class HikeSummary(
    val id: String,
    val name: String,
    val createdMillis: Long,
    val source: Source,
    val distance: Double,
    val gain: Double,
    val loss: Double,
    val lowest: Double?,
    val highest: Double?,
    /** Zero for a line that was drawn or imported without times. */
    val movingSeconds: Double,
    val recordedSeconds: Double,
    val places: List<HikePlace> = emptyList(),
    val walks: List<Walk> = emptyList(),
    val photos: List<Photo> = emptyList(),
    val edited: Boolean = false,
) {
    enum class Source { Recorded, Imported, Drawn }
    data class Walk(val startedMillis: Long, val seconds: Double, val covered: Double, val complete: Boolean)
    data class Photo(val file: String, val latitude: Double?, val longitude: Double?)
}

/** Hikes stay in the app's private storage: one folder each, with a track file and a small description. */
internal class HikeStore private constructor(private val root: File) {
    private val lock = Mutex()
    private val hikes = MutableStateFlow<List<HikeSummary>?>(null)
    val all: StateFlow<List<HikeSummary>?> get() = hikes

    suspend fun refresh() = io {
        hikes.value = root.listFiles().orEmpty().mapNotNull { folder -> runCatching { readSummary(folder) }.getOrNull() }
            .sortedByDescending { it.createdMillis }
    }

    suspend fun track(id: String): List<TrackPoint> = io { TrackFile.read(File(folder(id), TRACK)) }

    suspend fun original(id: String): List<TrackPoint>? = io { File(folder(id), ORIGINAL).takeIf(File::exists)?.let(TrackFile::read) }

    suspend fun add(
        name: String, points: List<TrackPoint>, source: HikeSummary.Source,
        places: List<HikePlace> = emptyList(), createdMillis: Long = System.currentTimeMillis(),
    ): String {
        require(points.size > 1) { "A hike needs at least two points" }
        val id = UUID.randomUUID().toString()
        io {
            val folder = File(root, id).apply { check(mkdirs()) { "Storage is not available" } }
            try {
                TrackFile.write(File(folder, TRACK), points)
                writeSummary(folder, measured(id, name.ifBlank { "Hike" }, createdMillis, source, points).copy(places = places))
            } catch (error: Exception) {
                folder.deleteRecursively()
                throw error
            }
        }
        refresh()
        return id
    }

    /** Keeps the first line of the hike, so every edit can be undone back to it. */
    suspend fun replaceTrack(id: String, points: List<TrackPoint>) {
        require(points.size > 1) { "A hike needs at least two points" }
        io {
            val folder = folder(id)
            val original = File(folder, ORIGINAL)
            if (!original.exists()) File(folder, TRACK).copyTo(original)
            TrackFile.write(File(folder, TRACK), points)
            val old = readSummary(folder)
            writeSummary(folder, measured(id, old.name, old.createdMillis, old.source, points)
                .copy(places = old.places, walks = old.walks, photos = old.photos, edited = true))
        }
        refresh()
    }

    suspend fun revert(id: String) {
        val points = original(id) ?: return
        io {
            val folder = folder(id)
            TrackFile.write(File(folder, TRACK), points)
            File(folder, ORIGINAL).delete()
            val old = readSummary(folder)
            writeSummary(folder, measured(id, old.name, old.createdMillis, old.source, points)
                .copy(places = old.places, walks = old.walks, photos = old.photos))
        }
        refresh()
    }

    suspend fun update(id: String, change: (HikeSummary) -> HikeSummary) {
        io { folder(id).let { writeSummary(it, change(readSummary(it))) } }
        refresh()
    }

    suspend fun delete(id: String) {
        io { check(folder(id).deleteRecursively()) { "The hike could not be deleted" } }
        refresh()
    }

    suspend fun addPhoto(id: String, input: InputStream, place: GeoPoint?) {
        io {
            val folder = File(folder(id), PHOTOS).apply { mkdirs() }
            val file = File(folder, "${UUID.randomUUID()}.jpg")
            try {
                file.outputStream().use { out ->
                    val copied = input.copyTo(out)
                    require(copied in 1..MAX_PHOTO_BYTES) { "This photo is too large" }
                }
            } catch (error: Exception) {
                file.delete()
                throw error
            }
            val parent = folder(id)
            writeSummary(parent, readSummary(parent).let { it.copy(photos = it.photos + HikeSummary.Photo(file.name, place?.latitude, place?.longitude)) })
        }
        refresh()
    }

    fun photo(id: String, name: String) = File(File(folder(id), PHOTOS), File(name).name)

    suspend fun removePhoto(id: String, name: String) {
        io { photo(id, name).delete() }
        update(id) { hike -> hike.copy(photos = hike.photos.filter { it.file != name }) }
    }

    suspend fun import(input: InputStream, fallbackName: String): Int {
        val file = io { input.use { HikeGpx.read(LimitedInput(it, HikeGpx.MAX_BYTES), Xml.newPullParser()) } }
        require(file.tracks.isNotEmpty()) { "This file has no track or route" }
        file.tracks.forEachIndexed { index, track ->
            add(
                track.name ?: if (file.tracks.size == 1) fallbackName else "$fallbackName ${index + 1}", track.points,
                HikeSummary.Source.Imported, if (index == 0) file.places else emptyList(),
                track.points.firstNotNullOfOrNull { it.timeMillis } ?: System.currentTimeMillis(),
            )
        }
        return file.tracks.size
    }

    private fun folder(id: String): File {
        require(id.matches(Regex("[0-9a-f-]{36}"))) { "Unknown hike" }
        return File(root, id)
    }

    private suspend fun <T> io(block: () -> T): T = withContext(Dispatchers.IO) { lock.withLock { block() } }

    private fun readSummary(folder: File): HikeSummary {
        val json = JSONObject(File(folder, SUMMARY).readText())
        fun JSONObject.number(name: String) = if (has(name)) getDouble(name) else null
        fun <T> list(name: String, read: (JSONObject) -> T) = json.optJSONArray(name)?.let { a -> List(a.length()) { read(a.getJSONObject(it)) } }.orEmpty()
        return HikeSummary(
            folder.name, json.getString("name"), json.getLong("created"), HikeSummary.Source.valueOf(json.getString("source")),
            json.getDouble("distance"), json.getDouble("gain"), json.getDouble("loss"), json.number("lowest"), json.number("highest"),
            json.getDouble("moving"), json.getDouble("recorded"),
            list("places") { HikePlace(it.getString("name"), it.getDouble("lat"), it.getDouble("lon"), it.optString("kind"), it.optString("note"), it.number("ele")) },
            list("walks") { HikeSummary.Walk(it.getLong("started"), it.getDouble("seconds"), it.getDouble("covered"), it.getBoolean("complete")) },
            list("photos") { HikeSummary.Photo(it.getString("file"), it.number("lat"), it.number("lon")) },
            json.optBoolean("edited"),
        )
    }

    private fun writeSummary(folder: File, hike: HikeSummary) {
        fun <T> array(items: List<T>, write: (T) -> JSONObject) = JSONArray().apply { items.forEach { put(write(it)) } }
        val json = JSONObject().put("name", hike.name).put("created", hike.createdMillis).put("source", hike.source.name)
            .put("distance", hike.distance).put("gain", hike.gain).put("loss", hike.loss)
            .putOpt("lowest", hike.lowest).putOpt("highest", hike.highest)
            .put("moving", hike.movingSeconds).put("recorded", hike.recordedSeconds).put("edited", hike.edited)
            .put("places", array(hike.places) { JSONObject().put("name", it.name).put("lat", it.latitude).put("lon", it.longitude).put("kind", it.kind).put("note", it.note).putOpt("ele", it.elevation) })
            .put("walks", array(hike.walks) { JSONObject().put("started", it.startedMillis).put("seconds", it.seconds).put("covered", it.covered).put("complete", it.complete) })
            .put("photos", array(hike.photos) { JSONObject().put("file", it.file).putOpt("lat", it.latitude).putOpt("lon", it.longitude) })
        replace(File(folder, SUMMARY)) { it.writeText(json.toString()) }
    }

    companion object {
        private const val TRACK = "track.csv"
        private const val ORIGINAL = "original.csv"
        private const val SUMMARY = "hike.json"
        private const val PHOTOS = "photos"
        private const val MAX_PHOTO_BYTES = 40L * 1024 * 1024

        @Volatile private var instance: HikeStore? = null
        fun of(context: Context) = instance ?: synchronized(this) {
            instance ?: HikeStore(File(context.applicationContext.filesDir, "hikes").apply { mkdirs() }).also { instance = it }
        }

        fun measured(id: String, name: String, created: Long, source: HikeSummary.Source, points: List<TrackPoint>): HikeSummary {
            val line = TrailLine(points)
            // A line without times has nothing to tell resting from walking, so it is measured as drawn.
            val timed = points.count { it.timeMillis != null } > points.size / 2
            val meter = if (timed) TrackMeter.of(points) else null
            return HikeSummary(
                id, name.trim().take(200), created, source, meter?.distance ?: line.length, line.gain, line.loss,
                line.lowest, line.highest, meter?.movingSeconds ?: 0.0, meter?.recordedSeconds ?: 0.0,
            )
        }

        fun replace(file: File, write: (File) -> Unit) {
            val next = File(file.parentFile, file.name + ".new")
            write(next)
            check(next.renameTo(file)) { "Storage is not available" }
        }
    }
}

/** One point per line. A line cut short by a crash is dropped on reading, everything before it is kept. */
internal object TrackFile {
    fun line(point: TrackPoint) = listOf(
        String.format(Locale.ROOT, "%.7f", point.latitude), String.format(Locale.ROOT, "%.7f", point.longitude),
        point.elevation?.let { String.format(Locale.ROOT, "%.2f", it) }.orEmpty(), point.timeMillis?.toString().orEmpty(),
        point.accuracy?.let { String.format(Locale.ROOT, "%.1f", it) }.orEmpty(),
        point.speed?.let { String.format(Locale.ROOT, "%.2f", it) }.orEmpty(), if (point.gap) "1" else "0",
    ).joinToString(",") + "\n"

    fun parse(line: String): TrackPoint? {
        val fields = line.split(',')
        if (fields.size != 7 || fields[6] !in setOf("0", "1")) return null
        val latitude = fields[0].toDoubleOrNull()?.takeIf { it in -90.0..90.0 } ?: return null
        val longitude = fields[1].toDoubleOrNull()?.takeIf { it in -180.0..180.0 } ?: return null
        return TrackPoint(latitude, longitude, fields[2].toDoubleOrNull(), fields[3].toLongOrNull(), fields[4].toFloatOrNull(), fields[5].toFloatOrNull(), fields[6] == "1")
    }

    fun read(file: File): List<TrackPoint> = file.bufferedReader().useLines { lines -> lines.mapNotNull(::parse).toList() }
    fun write(file: File, points: List<TrackPoint>) = HikeStore.replace(file) { next -> next.bufferedWriter().use { out -> points.forEach { out.write(line(it)) } } }
}

private class LimitedInput(private val input: InputStream, private var left: Long) : InputStream() {
    override fun read(): Int = ByteArray(1).let { if (read(it, 0, 1) < 0) -1 else it[0].toInt() and 0xff }
    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        val count = input.read(buffer, offset, length)
        if (count > 0) left -= count
        require(left >= 0) { "This GPX file is too large" }
        return count
    }
}
