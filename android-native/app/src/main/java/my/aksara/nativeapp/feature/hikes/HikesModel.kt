package my.aksara.nativeapp.feature.hikes

import android.app.Application
import android.location.Location
import android.location.LocationManager
import android.media.ExifInterface
import android.net.Uri
import android.provider.OpenableColumns
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import my.aksara.nativeapp.core.runCatchingCancellable

internal sealed interface HikePage {
    data object Library : HikePage
    data object Statistics : HikePage
    data object Around : HikePage
    data object Draw : HikePage
    data object Record : HikePage
    data object Directions : HikePage
    data class Detail(val id: String) : HikePage
}

/** A trail being drawn: its stops, and between each pair the line that joins them. */
internal data class HikeDraft(val stops: List<GeoPoint> = emptyList(), val legs: List<Leg> = emptyList(), val roundTrip: Boolean = false) {
    /** [straight] says the mapped paths do not join these stops, so the line only shows the direction. */
    data class Leg(val from: GeoPoint, val to: GeoPoint, val points: List<GeoPoint>, val straight: Boolean, val snapped: Boolean)

    val pairs get() = (if (roundTrip && stops.size > 1) stops + stops.first() else stops).zipWithNext()
    val points get() = legs.flatMapIndexed { index, leg -> if (index == 0) leg.points else leg.points.drop(1) }.map { TrackPoint(it.latitude, it.longitude) }
}

/** Survives a turn of the phone, so the open hike, the drawing and the camera stay as they were. */
internal class HikesModel(app: Application) : AndroidViewModel(app) {
    private val store = HikeStore.of(app)
    private val paths = TrailNetworkSource.of(app)
    val hikes get() = store.all
    val mapPlace = HikeMapPlace()

    var page by mutableStateOf<HikePage>(HikePage.Library); private set
    var camera by mutableStateOf<HikeCamera?>(null); private set
    var message by mutableStateOf(""); private set
    var working by mutableStateOf(false); private set
    var line by mutableStateOf<TrailLine?>(null); private set
    var breakdown by mutableStateOf<Pair<Map<String, Double>, Map<String, Double>>?>(null); private set
    var marked by mutableStateOf<Double?>(null)
    var draft by mutableStateOf(HikeDraft()); private set
    var draftLine by mutableStateOf<TrailLine?>(null); private set
    var trails by mutableStateOf<List<WaymarkedTrail>>(emptyList()); private set
    var chosen by mutableStateOf<WaymarkedTrail?>(null)
    var around by mutableStateOf<List<HikePlace>>(emptyList()); private set
    var here by mutableStateOf<GeoPoint?>(null)
    var offline by mutableStateOf(""); private set
    var free by mutableStateOf(false)
    private val undo = mutableStateListOf<HikeDraft>()
    val canUndo get() = undo.isNotEmpty()
    private var drawing: Job? = null

    init {
        HikeService.recover(app)
        viewModelScope.launch { store.refresh() }
    }

    fun open(next: HikePage) {
        message = ""
        page = next
        marked = null
        if (next is HikePage.Detail) load(next.id, move = true)
    }

    fun look(points: List<GeoPoint>, zoom: Double? = null) { camera = HikeCamera(points, zoom) }

    private fun load(id: String, move: Boolean) = viewModelScope.launch {
        line = null
        breakdown = null
        runCatchingCancellable { store.track(id) }.onSuccess { points ->
            if (page != HikePage.Detail(id)) return@onSuccess
            line = TrailLine(points)
            if (move) look(points.map { it.place })
        }.onFailure { message = "This hike could not be read." }
    }

    /** Runs one piece of work at a time and says what went wrong in words. */
    private fun work(failed: String, block: suspend () -> Unit) {
        if (working) return
        working = true
        message = ""
        viewModelScope.launch {
            try {
                runCatchingCancellable { block() }.onFailure { message = it.message?.takeIf { text -> it is IllegalStateException || it is IllegalArgumentException } ?: failed }
            } finally {
                working = false
            }
        }
    }

    fun import(uris: List<Uri>) = work("This file could not be read.") {
        var count = 0
        uris.forEach { uri ->
            val resolver = getApplication<Application>().contentResolver
            val name = withContext(Dispatchers.IO) {
                resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null }
            }?.substringBeforeLast('.') ?: "Hike"
            count += store.import(withContext(Dispatchers.IO) { checkNotNull(resolver.openInputStream(uri)) { "This file could not be opened." } }, name)
        }
        message = if (count == 1) "One hike imported." else "$count hikes imported."
    }

    fun export(id: String, to: Uri) = work("The file could not be written.") {
        val hike = checkNotNull(hike(id))
        val points = store.track(id)
        withContext(Dispatchers.IO) {
            checkNotNull(getApplication<Application>().contentResolver.openOutputStream(to, "wt")) { "The file could not be written." }
                .buffered().use { HikeGpx.write(it, hike.name, points, hike.places) }
        }
        message = "Saved as GPX."
    }

    fun hike(id: String) = store.all.value?.find { it.id == id }

    fun rename(id: String, name: String) = work("The name could not be saved.") { store.update(id) { it.copy(name = name.trim().ifEmpty { it.name }.take(200)) } }
    fun delete(id: String) = work("The hike could not be deleted.") {
        if (HikeSession.state.value.following?.hikeId == id) HikeService.send(getApplication(), HikeService.STOP_FOLLOWING)
        store.delete(id)
        open(HikePage.Library)
    }

    fun addPlace(id: String, name: String, at: GeoPoint, kind: String = "", elevation: Double? = null) = work("The place could not be saved.") {
        store.update(id) { it.copy(places = it.places + HikePlace(name.trim().ifEmpty { "Place" }.take(200), at.latitude, at.longitude, kind, "", elevation ?: line?.nearest(at)?.let { m -> line?.at(m.along)?.elevation })) }
    }
    fun removePlace(id: String, place: HikePlace) = work("The place could not be removed.") { store.update(id) { it.copy(places = it.places - place) } }

    fun addPhotos(id: String, uris: List<Uri>) = work("The photo could not be added.") {
        val resolver = getApplication<Application>().contentResolver
        uris.forEach { uri ->
            val taken = withContext(Dispatchers.IO) {
                runCatching {
                    resolver.openInputStream(uri)?.use { input ->
                        FloatArray(2).takeIf { ExifInterface(input).getLatLong(it) }?.let { GeoPoint(it[0].toDouble(), it[1].toDouble()) }
                    }
                }.getOrNull()
            }
            withContext(Dispatchers.IO) { checkNotNull(resolver.openInputStream(uri)) { "The photo could not be opened." } }.use { store.addPhoto(id, it, taken) }
        }
    }
    fun photo(id: String, name: String) = store.photo(id, name)
    fun removePhoto(id: String, name: String) = work("The photo could not be removed.") { store.removePhoto(id, name) }

    fun reverse(id: String) = edit(id) { TrackEdit.reversed(it.points) }
    fun cutBefore(id: String, along: Double) = edit(id) { it.cutKeepingTimes(along, it.length) }
    fun cutAfter(id: String, along: Double) = edit(id) { it.cutKeepingTimes(0.0, along) }
    fun revert(id: String) = work("The hike could not be reverted.") { store.revert(id); load(id, move = true).join() }

    private fun edit(id: String, change: (TrailLine) -> List<TrackPoint>) = work("The hike could not be changed.") {
        val points = change(checkNotNull(line))
        check(points.size > 1) { "Too little of the hike would be left." }
        store.replaceTrack(id, points)
        marked = null
        load(id, move = true).join()
    }

    fun readSurface() = work("The paths could not be read.") {
        val trail = checkNotNull(line)
        val network = paths.network(Bounds.of(trail.points.map { it.place }).grown(40.0))
        breakdown = withContext(Dispatchers.Default) { network.breakdown(trail) }
        if (breakdown?.let { it.first.isEmpty() && it.second.isEmpty() } == true) message = "OpenStreetMap has no surface or difficulty here."
    }

    fun addHeights(id: String) = work("The heights could not be read.") {
        store.replaceTrack(id, paths.withHeights(store.track(id)))
        load(id, move = false).join()
    }

    fun saveOffline(points: List<GeoPoint>, style: String) {
        offline = ""
        // The paths come with the map, so warnings and planning work out there as well.
        viewModelScope.launch { runCatchingCancellable { paths.network(Bounds.of(points).grown(100.0)) } }
        my.aksara.nativeapp.feature.today.TodayOfflineMaps.download(
            getApplication(), points.map { my.aksara.nativeapp.feature.today.RouteCoordinate(it.latitude, it.longitude) }, style, 0.25,
        ) { offline = it }
    }

    fun findTrails() = work("The trails could not be read. Check the connection.") {
        val area = checkNotNull(mapPlace.bounds) { "The map is not ready yet." }
        chosen = null
        trails = paths.waymarked(area)
        if (trails.isEmpty()) message = "OpenStreetMap has no waymarked trail here."
    }
    fun findPlaces() = work("The places could not be read. Check the connection.") {
        around = paths.places(checkNotNull(mapPlace.bounds) { "The map is not ready yet." })
        if (around.isEmpty()) message = "OpenStreetMap has no places here."
    }
    fun keep(trail: WaymarkedTrail) = work("The trail could not be saved.") {
        val points = trail.parts.flatMapIndexed { part, line -> line.mapIndexed { i, p -> TrackPoint(p.latitude, p.longitude, gap = part > 0 && i == 0) } }
        val heights = runCatchingCancellable { paths.withHeights(points) }.getOrDefault(points)
        open(HikePage.Detail(store.add(trail.name, heights, HikeSummary.Source.Imported)))
    }

    fun addStop(at: GeoPoint) = change { it.copy(stops = it.stops + at) }
    fun removeStop(index: Int) = change { it.copy(stops = it.stops.filterIndexed { i, _ -> i != index }) }
    fun moveStop(index: Int, by: Int) = change { old ->
        val to = index + by
        if (to !in old.stops.indices) old else old.copy(stops = old.stops.toMutableList().apply { add(to, removeAt(index)) })
    }
    fun roundTrip(on: Boolean) = change { it.copy(roundTrip = on) }
    fun undo() {
        val last = undo.removeLastOrNull() ?: return
        draft = last
        draw()
    }
    fun clearDraft() {
        undo.clear()
        drawing?.cancel()
        draft = HikeDraft()
        draftLine = null
    }

    private fun change(edit: (HikeDraft) -> HikeDraft) {
        undo += draft
        draft = edit(draft)
        draw()
    }

    /** Only legs whose ends or way of drawing changed are worked out again. */
    private fun draw() {
        drawing?.cancel()
        message = ""
        val snap = !free
        val known = draft.legs
        val stops = draft
        val first = stops.pairs.map { (a, b) -> known.find { it.from == a && it.to == b && it.snapped == snap } ?: HikeDraft.Leg(a, b, listOf(a, b), true, false) }
        draft = draft.copy(legs = first)
        draftLine = first.takeIf { it.isNotEmpty() }?.let { TrailLine(draft.points) }
        if (first.isEmpty()) return
        drawing = viewModelScope.launch {
            delay(350)
            if (snap) for ((index, leg) in first.withIndex()) {
                if (leg.snapped) continue
                val found = runCatchingCancellable {
                    val network = paths.network(Bounds.of(listOf(leg.from, leg.to)).grown(800.0))
                    withContext(Dispatchers.Default) { network.route(leg.from, leg.to) }
                }.onFailure { message = it.message?.takeIf { _ -> it is IllegalStateException || it is IllegalArgumentException } ?: "The paths could not be read. The line is straight until they are." }
                if (found.isFailure) break
                val route = found.getOrNull()
                if (route == null) message = "No mapped path joins two of the stops, so that part is straight."
                val done = HikeDraft.Leg(leg.from, leg.to, route ?: leg.points, route == null, true)
                draft = draft.copy(legs = draft.legs.toMutableList().apply { set(index, done) })
                draftLine = TrailLine(draft.points)
            }
            // Heights are asked for once the line has settled.
            delay(600)
            runCatchingCancellable { paths.withHeights(draft.points) }.onSuccess { draftLine = TrailLine(it) }
        }
    }
    fun redraw() = draw()

    fun saveDraft(name: String) = work("The trail could not be saved.") {
        drawing?.join()
        val points = checkNotNull(draftLine) { "Add at least two stops." }.points
        val id = store.add(name.ifBlank { "New trail" }, points, HikeSummary.Source.Drawn)
        clearDraft()
        open(HikePage.Detail(id))
    }

    fun locate(last: Location?) {
        here = last?.let { GeoPoint(it.latitude, it.longitude) }
        here?.let { look(listOf(it), 14.0) } ?: run { message = "Your location is not known yet." }
    }

    @android.annotation.SuppressLint("MissingPermission")
    fun lastKnown(): Location? = runCatching {
        getApplication<Application>().getSystemService(LocationManager::class.java).let { m -> m.getProviders(true).mapNotNull(m::getLastKnownLocation).maxByOrNull { it.time } }
    }.getOrNull()
}

internal object TrackEdit {
    /** Times would run backwards on a reversed line, so it becomes a plan. */
    fun reversed(points: List<TrackPoint>) = points.indices.reversed().map { i ->
        points[i].copy(timeMillis = null, accuracy = null, speed = null, gap = points.getOrNull(i + 1)?.gap == true)
    }
}

/** The part between two distances with its recorded points untouched. */
internal fun TrailLine.cutKeepingTimes(from: Double, to: Double): List<TrackPoint> =
    points.filterIndexed { i, _ -> distances[i] in from..to }.let { kept -> if (kept.isEmpty()) kept else listOf(kept[0].copy(gap = false)) + kept.drop(1) }
