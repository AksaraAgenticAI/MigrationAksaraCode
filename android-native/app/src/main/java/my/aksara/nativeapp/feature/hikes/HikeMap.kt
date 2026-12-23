package my.aksara.nativeapp.feature.hikes

import android.graphics.RectF
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.google.gson.JsonObject
import my.aksara.nativeapp.feature.today.TodayOfflineMaps
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.geometry.LatLngBounds
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style
import org.maplibre.android.style.expressions.Expression.get
import org.maplibre.android.style.expressions.Expression.toColor
import org.maplibre.android.style.layers.CircleLayer
import org.maplibre.android.style.layers.LineLayer
import org.maplibre.android.style.layers.Property
import org.maplibre.android.style.layers.PropertyFactory.*
import org.maplibre.android.style.sources.GeoJsonSource
import org.maplibre.geojson.Feature
import org.maplibre.geojson.FeatureCollection
import org.maplibre.geojson.LineString
import org.maplibre.geojson.Point

internal data class HikeLine(val points: List<GeoPoint>, val color: Color, val width: Float = 5f, val id: String = "")
internal data class HikeDot(val place: GeoPoint, val color: Color, val radius: Float = 7f, val id: String = "")

/** Where the camera should go. A new instance moves it, so the same place can be asked for twice. */
internal class HikeCamera(val points: List<GeoPoint>, val zoom: Double? = null)

/** What the map was showing, kept through a turn of the phone. */
internal class HikeMapPlace(var camera: CameraPosition? = null, var bounds: Bounds? = null)

internal object HikeMapStyle {
    const val DAY = "https://tiles.openfreemap.org/styles/liberty"
    const val NIGHT = "https://tiles.openfreemap.org/styles/dark"
    const val CREDITS = "OpenFreeMap © OpenMapTiles © OpenStreetMap contributors"

    /** Steeper than one in five up or down stands out from an easy slope. */
    fun grade(climb: Double, metres: Double): Color {
        val slope = if (metres > 0) climb / metres else 0.0
        return when {
            slope > 0.2 -> Color(0xFFC62828)
            slope > 0.1 -> Color(0xFFEF6C00)
            slope < -0.2 -> Color(0xFF283593)
            slope < -0.1 -> Color(0xFF1E88E5)
            else -> Color(0xFF2E9F5A)
        }
    }

    /** The line in pieces of about [step] metres, each in the colour of its slope. Gaps stay open. */
    fun graded(line: TrailLine, step: Double = maxOf(60.0, line.length / 400)): List<HikeLine> {
        val pieces = mutableListOf<HikeLine>()
        var from = 0
        for (i in 1 until line.points.size) {
            val gap = line.points[i].gap
            if (!gap && line.distances[i] - line.distances[from] < step && i < line.points.lastIndex) continue
            val to = if (gap) i - 1 else i
            if (to > from) {
                val climb = (line.points[to].elevation ?: 0.0) - (line.points[from].elevation ?: line.points[to].elevation ?: 0.0)
                val color = grade(climb, line.distances[to] - line.distances[from])
                val part = line.points.subList(from, to + 1).map { it.place }
                val last = pieces.lastOrNull()
                if (last != null && last.color == color && last.points.last() == part.first()) pieces[pieces.lastIndex] = last.copy(points = last.points + part.drop(1))
                else pieces += HikeLine(part, color)
            }
            from = i
        }
        return pieces
    }
}

@Composable internal fun HikeMap(
    style: String, lines: List<HikeLine>, dots: List<HikeDot>, camera: HikeCamera?, place: HikeMapPlace, modifier: Modifier = Modifier,
    onReady: () -> Unit = {}, onLine: ((String) -> Unit)? = null, onDot: ((String) -> Unit)? = null, onLongPress: ((GeoPoint) -> Unit)? = null, onTap: (GeoPoint) -> Unit = {},
) {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val view = remember {
        TodayOfflineMaps.configure(context)
        MapView(context).apply { onCreate(null) }
    }
    var map by remember { mutableStateOf<MapLibreMap?>(null) }
    var loaded by remember { mutableStateOf<Style?>(null) }
    val tap by rememberUpdatedState(onTap)
    val longPress by rememberUpdatedState(onLongPress)
    val lineTap by rememberUpdatedState(onLine)
    val dotTap by rememberUpdatedState(onDot)
    val ready by rememberUpdatedState(onReady)

    DisposableEffect(view, lifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> view.onStart()
                Lifecycle.Event.ON_RESUME -> view.onResume()
                Lifecycle.Event.ON_PAUSE -> view.onPause()
                Lifecycle.Event.ON_STOP -> view.onStop()
                else -> Unit
            }
        }
        // Replays the events up to the current state, so a map opened on a running screen starts too.
        lifecycle.addObserver(observer)
        view.getMapAsync { found ->
            found.uiSettings.isAttributionEnabled = false
            found.uiSettings.isLogoEnabled = false
            found.uiSettings.setCompassMargins(0, (72 * context.resources.displayMetrics.density).toInt(), (14 * context.resources.displayMetrics.density).toInt(), 0)
            place.camera?.let { found.cameraPosition = it }
            fun remember() {
                place.camera = found.cameraPosition
                found.projection.visibleRegion.latLngBounds.let { place.bounds = Bounds(it.latitudeSouth, it.longitudeWest, it.latitudeNorth, it.longitudeEast) }
            }
            found.addOnCameraIdleListener(::remember)
            found.addOnMapClickListener { at ->
                val point = found.projection.toScreenLocation(at)
                val reach = 18 * context.resources.displayMetrics.density
                val area = RectF(point.x - reach, point.y - reach, point.x + reach, point.y + reach)
                fun hit(layer: String) = found.queryRenderedFeatures(area, layer).firstNotNullOfOrNull { it.getStringProperty("id")?.ifEmpty { null } }
                val dot = dotTap?.let { hit(DOTS) }
                val line = if (dot == null) lineTap?.let { hit(LINES) } else null
                when {
                    dot != null -> dotTap?.invoke(dot)
                    line != null -> lineTap?.invoke(line)
                    else -> tap(GeoPoint(at.latitude, at.longitude))
                }
                true
            }
            found.addOnMapLongClickListener { at ->
                longPress?.invoke(GeoPoint(at.latitude, at.longitude))
                longPress != null
            }
            map = found
        }
        onDispose {
            lifecycle.removeObserver(observer)
            if (lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) view.onPause()
            if (lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) view.onStop()
            loaded = null
            view.onDestroy()
        }
    }
    LaunchedEffect(map, style) {
        loaded = null
        map?.setStyle(Style.Builder().fromUri(style)) { fresh ->
            fresh.addSource(GeoJsonSource(LINES))
            fresh.addSource(GeoJsonSource(DOTS))
            fresh.addLayer(LineLayer("$LINES-edge", LINES).withProperties(
                lineColor(Color(0xFF0B1512).toArgb()), lineOpacity(.55f), lineWidth(8f), lineCap(Property.LINE_CAP_ROUND), lineJoin(Property.LINE_JOIN_ROUND)))
            fresh.addLayer(LineLayer(LINES, LINES).withProperties(
                lineColor(toColor(get("color"))), lineWidth(get("width")), lineCap(Property.LINE_CAP_ROUND), lineJoin(Property.LINE_JOIN_ROUND)))
            fresh.addLayer(CircleLayer(DOTS, DOTS).withProperties(
                circleColor(toColor(get("color"))), circleRadius(get("width")), circleStrokeWidth(2f), circleStrokeColor(Color(0xFF0B1512).toArgb())))
            loaded = fresh
            ready()
        }
    }
    LaunchedEffect(loaded, lines) {
        loaded?.getSourceAs<GeoJsonSource>(LINES)?.setGeoJson(FeatureCollection.fromFeatures(lines.filter { it.points.size > 1 }.map { line ->
            Feature.fromGeometry(LineString.fromLngLats(line.points.map { Point.fromLngLat(it.longitude, it.latitude) }), properties(line.color, line.width, line.id))
        }))
    }
    LaunchedEffect(loaded, dots) {
        loaded?.getSourceAs<GeoJsonSource>(DOTS)?.setGeoJson(FeatureCollection.fromFeatures(dots.map { dot ->
            Feature.fromGeometry(Point.fromLngLat(dot.place.longitude, dot.place.latitude), properties(dot.color, dot.radius, dot.id))
        }))
    }
    LaunchedEffect(map, camera) {
        val found = map ?: return@LaunchedEffect
        val points = camera?.points?.takeIf { it.isNotEmpty() } ?: return@LaunchedEffect
        val area = Bounds.of(points)
        if (points.size == 1 || (area.widthMetres < 20 && area.heightMetres < 20))
            found.easeCamera(CameraUpdateFactory.newLatLngZoom(LatLng(points[0].latitude, points[0].longitude), camera.zoom ?: maxOf(found.cameraPosition.zoom, 14.0)), 500)
        else view.post {
            if (loaded != null || !view.isDestroyed) found.easeCamera(
                CameraUpdateFactory.newLatLngBounds(LatLngBounds.from(area.north, area.east, area.south, area.west), (48 * context.resources.displayMetrics.density).toInt()), 600)
        }
    }
    AndroidView({ view }, modifier)
}

private const val LINES = "aksara-hike-lines"
private const val DOTS = "aksara-hike-dots"

private fun properties(color: Color, width: Float, id: String) = JsonObject().apply {
    addProperty("color", "#%06X".format(color.toArgb() and 0xFFFFFF))
    addProperty("width", width)
    addProperty("id", id)
}
