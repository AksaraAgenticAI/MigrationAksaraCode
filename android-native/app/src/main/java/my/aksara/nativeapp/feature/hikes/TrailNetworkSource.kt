package my.aksara.nativeapp.feature.hikes

import android.content.Context
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import my.aksara.nativeapp.core.network.SharedHttp
import okhttp3.FormBody
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Request
import org.json.JSONObject

/** A waymarked route from OpenStreetMap. */
internal data class WaymarkedTrail(val id: Long, val name: String, val network: String, val from: String, val to: String, val parts: List<List<GeoPoint>>) {
    val length = parts.sumOf { part -> part.zipWithNext().sumOf { (a, b) -> Geo.distance(a, b) } }
}

/**
 * Paths, waymarked routes, places and heights. Asked only when the hiker plans, looks around or turns
 * warnings on; answers are kept, so a planned area works without a connection.
 */
internal class TrailNetworkSource private constructor(private val folder: File) {
    private val client = SharedHttp.builder().connectTimeout(10, TimeUnit.SECONDS).readTimeout(40, TimeUnit.SECONDS).callTimeout(50, TimeUnit.SECONDS).build()
    private val lock = Mutex()
    private var recent: Pair<Bounds, TrailNetwork>? = null

    suspend fun network(area: Bounds): TrailNetwork = lock.withLock {
        recent?.takeIf { area in it.first }?.let { return it.second }
        require(area.widthMetres <= MAX_SIDE && area.heightMetres <= MAX_SIDE) { "This area is too large. Add a stop in between." }
        // Aligned to a grid, so nearby plans reuse one answer instead of asking for almost the same area again.
        val wide = area.aligned()
        val network = TrailNetwork.parse(overpass(TrailNetwork.query(wide)))
        recent = wide to network
        network
    }

    /** Long trails are read in stretches. */
    suspend fun junctions(line: TrailLine): List<Junction> {
        require(line.length <= 80_000) { "This trail is too long" }
        val networks = mutableListOf<TrailNetwork>()
        var from = 0
        while (from < line.points.lastIndex) {
            var to = from + 1
            var area = Bounds.of(listOf(line.points[from].place, line.points[to].place))
            while (to < line.points.lastIndex) {
                val next = line.points[to + 1].place
                val wider = Bounds(minOf(area.south, next.latitude), minOf(area.west, next.longitude), maxOf(area.north, next.latitude), maxOf(area.east, next.longitude))
                if (wider.widthMetres > STRETCH || wider.heightMetres > STRETCH) break
                area = wider
                to++
            }
            networks += network(area.grown(80.0))
            from = to
        }
        val nodes = HashMap<Long, GeoPoint>()
        networks.forEach { nodes += it.nodes }
        return TrailNetwork(nodes, networks.flatMap { it.ways }.distinctBy { it.nodes.toList() }).junctions(line)
    }

    suspend fun waymarked(area: Bounds): List<WaymarkedTrail> {
        require(area.widthMetres <= 60_000 && area.heightMetres <= 60_000) { "Zoom in to look for trails" }
        return parseWaymarked(lock.withLock { overpass("[out:json][timeout:25];relation[\"type\"=\"route\"][\"route\"~\"^(hiking|foot)$\"](${area.aligned().text});out geom 60;") })
    }

    suspend fun places(area: Bounds): List<HikePlace> {
        require(area.widthMetres <= 40_000 && area.heightMetres <= 40_000) { "Zoom in to look for places" }
        val box = area.aligned().text
        return parsePlaces(lock.withLock {
            overpass(
                "[out:json][timeout:25];(nwr[\"tourism\"~\"^(alpine_hut|wilderness_hut|viewpoint|camp_site)$\"]($box);" +
                    "node[\"natural\"~\"^(peak|spring|saddle|cave_entrance)$\"]($box);nwr[\"waterway\"=\"waterfall\"]($box);" +
                    "node[\"amenity\"~\"^(drinking_water|shelter)$\"]($box););out center 200;",
            )
        })
    }

    /** Heights for a drawn line: at most a hundred along it, the points in between take the height between them. */
    suspend fun withHeights(points: List<TrackPoint>): List<TrackPoint> {
        if (points.size < 2 || points.all { it.elevation != null }) return points
        val line = TrailLine(points)
        val count = (line.length / 60).toInt().coerceIn(2, 100)
        val marks = List(count) { line.length * it / (count - 1) }
        val places = marks.map { line.at(it)!!.place }
        val url = "https://api.open-meteo.com/v1/elevation".toHttpUrl().newBuilder()
            .addQueryParameter("latitude", places.joinToString(",") { "%.5f".format(java.util.Locale.ROOT, it.latitude) })
            .addQueryParameter("longitude", places.joinToString(",") { "%.5f".format(java.util.Locale.ROOT, it.longitude) }).build()
        val heights = JSONObject(fetch(Request.Builder().url(url).build())).getJSONArray("elevation")
        check(heights.length() == count) { "The heights are incomplete" }
        return points.mapIndexed { index, point ->
            val at = (line.distances[index] / line.length * (count - 1)).coerceIn(0.0, count - 1.0)
            val low = at.toInt().coerceAtMost(count - 2)
            point.copy(elevation = heights.getDouble(low) + (heights.getDouble(low + 1) - heights.getDouble(low)) * (at - low))
        }
    }

    private suspend fun overpass(query: String): String {
        val file = File(folder, MessageDigest.getInstance("SHA-256").digest(query.toByteArray()).joinToString("") { "%02x".format(it) } + ".json")
        val kept = runInterruptible(Dispatchers.IO) { if (file.exists()) file.readText() else null }
        if (kept != null && System.currentTimeMillis() - file.lastModified() < FRESH_MILLIS) return kept
        val fresh = my.aksara.nativeapp.core.runCatchingCancellable {
            fetch(Request.Builder().url("https://overpass-api.de/api/interpreter").post(FormBody.Builder().add("data", query).build()).build())
                .also { TrailNetwork.requireComplete(JSONObject(it)) }
        }
        // Old paths are better than none on a mountain.
        val text = fresh.getOrElse { kept ?: throw it }
        if (fresh.isSuccess) runInterruptible(Dispatchers.IO) {
            HikeStore.replace(file) { it.writeText(text) }
            folder.listFiles().orEmpty().sortedByDescending { it.lastModified() }.drop(MAX_FILES).forEach(File::delete)
        }
        return text
    }

    private suspend fun fetch(request: Request): String = runInterruptible(Dispatchers.IO) {
        client.newCall(request.newBuilder().header("User-Agent", "AksaraAndroid (+https://github.com/AksaraAgenticAI/MigrationAksaraCode)").build()).execute().use { response ->
            check(response.isSuccessful) { if (response.code in setOf(429, 504)) "The map service is busy. Try again in a minute." else "The map service answered ${response.code}." }
            val source = response.body.source()
            check(!source.request(MAX_ANSWER + 1)) { "This area has too much detail. Zoom in." }
            source.buffer.readUtf8()
        }
    }

    companion object {
        private const val MAX_SIDE = 40_000.0
        private const val STRETCH = 12_000.0
        private const val MAX_ANSWER = 30L * 1024 * 1024
        private const val MAX_FILES = 60
        private const val FRESH_MILLIS = 30L * 24 * 60 * 60 * 1000

        @Volatile private var instance: TrailNetworkSource? = null
        fun of(context: Context) = instance ?: synchronized(this) {
            instance ?: TrailNetworkSource(File(context.applicationContext.filesDir, "hike-paths").apply { mkdirs() }).also { instance = it }
        }

        private val Bounds.text get() = "$south,$west,$north,$east"
        private fun Bounds.aligned(step: Double = 0.02) = Bounds(
            (Math.floor(south / step) * step).round(), (Math.floor(west / step) * step).round(), (Math.ceil(north / step) * step).round(), (Math.ceil(east / step) * step).round(),
        )
        private fun Double.round() = Math.round(this * 1e5) / 1e5

        fun parseWaymarked(json: String): List<WaymarkedTrail> {
            val elements = JSONObject(json).also(TrailNetwork::requireComplete).optJSONArray("elements") ?: return emptyList()
            return (0 until elements.length()).mapNotNull { index ->
                val element = elements.getJSONObject(index)
                val tags = element.optJSONObject("tags") ?: return@mapNotNull null
                val name = tags.optString("name").ifBlank { tags.optString("ref") }.ifBlank { return@mapNotNull null }
                val members = element.optJSONArray("members") ?: return@mapNotNull null
                val pieces = (0 until members.length()).mapNotNull { at ->
                    val member = members.getJSONObject(at)
                    // Alternatives and excursions are not part of the main line.
                    if (member.optString("type") != "way" || member.optString("role") !in setOf("", "main", "forward", "backward")) return@mapNotNull null
                    member.optJSONArray("geometry")?.let { line ->
                        (0 until line.length()).mapNotNull { line.optJSONObject(it)?.let { point -> GeoPoint(point.getDouble("lat"), point.getDouble("lon")) } }.takeIf { it.size > 1 }
                    }
                }
                val parts = join(pieces)
                if (parts.isEmpty()) null
                else WaymarkedTrail(element.getLong("id"), name, tags.optString("network"), tags.optString("from"), tags.optString("to"), parts)
            }.sortedBy { it.length }
        }

        /** Joins ways end to end in their order, turning one round where it was mapped the other way. */
        fun join(pieces: List<List<GeoPoint>>): List<List<GeoPoint>> {
            val parts = mutableListOf<List<GeoPoint>>()
            for (piece in pieces) {
                val last = parts.lastOrNull()
                val joined = when {
                    last == null -> null
                    last.last() == piece.first() -> last + piece.drop(1)
                    last.last() == piece.last() -> last + piece.asReversed().drop(1)
                    last.first() == piece.first() -> last.asReversed() + piece.drop(1)
                    last.first() == piece.last() -> last.asReversed() + piece.asReversed().drop(1)
                    else -> null
                }
                if (joined == null) parts += piece else parts[parts.lastIndex] = joined
            }
            return parts
        }

        fun parsePlaces(json: String): List<HikePlace> {
            val elements = JSONObject(json).also(TrailNetwork::requireComplete).optJSONArray("elements") ?: return emptyList()
            return (0 until elements.length()).mapNotNull { index ->
                val element = elements.getJSONObject(index)
                val tags = element.optJSONObject("tags") ?: return@mapNotNull null
                val centre = element.optJSONObject("center") ?: element
                if (!centre.has("lat")) return@mapNotNull null
                val kind = listOf("tourism", "natural", "waterway", "amenity").firstNotNullOfOrNull { tags.optString(it).ifBlank { null } } ?: return@mapNotNull null
                val label = kind.replace('_', ' ').replaceFirstChar(Char::uppercase)
                HikePlace(tags.optString("name").ifBlank { label }, centre.getDouble("lat"), centre.getDouble("lon"), kind, "", tags.optString("ele").toDoubleOrNull())
            }
        }
    }
}
