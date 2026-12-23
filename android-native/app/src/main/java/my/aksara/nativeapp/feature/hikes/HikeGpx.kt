package my.aksara.nativeapp.feature.hikes

import java.io.InputStream
import java.io.OutputStream
import java.time.Instant
import java.time.OffsetDateTime
import java.util.Locale
import org.xmlpull.v1.XmlPullParser

internal data class HikePlace(
    val name: String,
    val latitude: Double,
    val longitude: Double,
    val kind: String = "",
    val note: String = "",
    val elevation: Double? = null,
) {
    val place get() = GeoPoint(latitude, longitude)
}

internal data class GpxTrack(val name: String?, val points: List<TrackPoint>)
internal data class GpxFile(val tracks: List<GpxTrack>, val places: List<HikePlace>)

/** GPX 1.0 and 1.1: every track and route becomes one hike, every waypoint a place. */
internal object HikeGpx {
    const val MAX_BYTES = 60L * 1024 * 1024
    private const val MAX_POINTS = 1_000_000

    fun read(input: InputStream, parser: XmlPullParser): GpxFile {
        // Entities stay unresolved: a GPX file has no reason to name another file.
        parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, true)
        parser.setInput(input, null)
        val tracks = mutableListOf<GpxTrack>()
        val places = mutableListOf<HikePlace>()
        var total = 0
        var points = mutableListOf<TrackPoint>()
        var trackName: String? = null
        var newSegment = false
        var point: Draft? = null
        var text = ""
        var sawRoot = false
        while (true) {
            when (parser.next()) {
                XmlPullParser.START_TAG -> {
                    text = ""
                    when (parser.name) {
                        "gpx" -> sawRoot = true
                        "trk", "rte" -> { points = mutableListOf(); trackName = null; newSegment = false }
                        "trkseg" -> newSegment = points.isNotEmpty()
                        "trkpt", "rtept", "wpt" -> point = Draft(
                            parser.getAttributeValue(null, "lat")?.toDoubleOrNull(),
                            parser.getAttributeValue(null, "lon")?.toDoubleOrNull(),
                        )
                    }
                }
                XmlPullParser.TEXT -> text += parser.text.orEmpty()
                XmlPullParser.END_TAG -> {
                    val value = text.trim()
                    val draft = point
                    when (parser.name) {
                        "ele" -> draft?.elevation = value.toDoubleOrNull()?.takeIf { it in -500.0..9_000.0 }
                        "time" -> draft?.time = time(value)
                        "name" -> if (draft != null) draft.name = value else if (trackName == null) trackName = value
                        "desc", "cmt" -> if (draft != null && draft.note.isEmpty()) draft.note = value
                        "sym", "type" -> if (draft != null && draft.kind.isEmpty()) draft.kind = value
                        "trkpt", "rtept" -> {
                            if (draft?.valid == true) {
                                require(++total <= MAX_POINTS) { "This GPX file has too many points" }
                                points += TrackPoint(draft.latitude!!, draft.longitude!!, draft.elevation, draft.time, gap = newSegment)
                                newSegment = false
                            }
                            point = null
                        }
                        "wpt" -> {
                            if (draft?.valid == true) places += HikePlace(
                                draft.name.take(200), draft.latitude!!, draft.longitude!!, draft.kind.take(60), draft.note.take(2_000), draft.elevation,
                            )
                            point = null
                        }
                        "trk", "rte" -> if (points.size > 1) tracks += GpxTrack(trackName?.takeIf(String::isNotBlank)?.take(200), points)
                    }
                    text = ""
                }
                XmlPullParser.END_DOCUMENT -> break
            }
        }
        require(sawRoot) { "This is not a GPX file" }
        return GpxFile(tracks, places)
    }

    fun write(output: OutputStream, name: String, points: List<TrackPoint>, places: List<HikePlace>) {
        output.bufferedWriter().use { out ->
            out.write("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n")
            out.write("<gpx version=\"1.1\" creator=\"Aksara\" xmlns=\"http://www.topografix.com/GPX/1/1\">\n")
            for (place in places) {
                out.write("  <wpt ${position(place.latitude, place.longitude)}>")
                place.elevation?.let { out.write("<ele>${number(it, 1)}</ele>") }
                out.write("<name>${escape(place.name)}</name>")
                if (place.note.isNotBlank()) out.write("<desc>${escape(place.note)}</desc>")
                if (place.kind.isNotBlank()) out.write("<type>${escape(place.kind)}</type>")
                out.write("</wpt>\n")
            }
            out.write("  <trk>\n    <name>${escape(name)}</name>\n    <trkseg>\n")
            points.forEachIndexed { index, point ->
                if (point.gap && index > 0) out.write("    </trkseg>\n    <trkseg>\n")
                out.write("      <trkpt ${position(point.latitude, point.longitude)}>")
                point.elevation?.let { out.write("<ele>${number(it, 1)}</ele>") }
                point.timeMillis?.let { out.write("<time>${Instant.ofEpochMilli(it)}</time>") }
                out.write("</trkpt>\n")
            }
            out.write("    </trkseg>\n  </trk>\n</gpx>\n")
        }
    }

    private class Draft(val latitude: Double?, val longitude: Double?) {
        var elevation: Double? = null
        var time: Long? = null
        var name = ""
        var note = ""
        var kind = ""
        val valid get() = latitude != null && longitude != null && latitude in -90.0..90.0 && longitude in -180.0..180.0
    }

    private fun time(value: String): Long? = runCatching { OffsetDateTime.parse(value).toInstant().toEpochMilli() }
        .recoverCatching { Instant.parse(value + "Z").toEpochMilli() }.getOrNull()

    private fun position(latitude: Double, longitude: Double) = "lat=\"${number(latitude, 7)}\" lon=\"${number(longitude, 7)}\""
    private fun number(value: Double, decimals: Int) = String.format(Locale.ROOT, "%.${decimals}f", value)
    private fun escape(value: String) = value.filter { it >= ' ' || it == '\n' || it == '\t' }
        .replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")
}
