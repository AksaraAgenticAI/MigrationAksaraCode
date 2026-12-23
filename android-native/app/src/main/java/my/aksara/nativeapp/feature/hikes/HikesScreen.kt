package my.aksara.nativeapp.feature.hikes

import android.content.Intent
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import java.text.DateFormat
import java.util.Calendar
import java.util.Date
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import my.aksara.nativeapp.AksaraPermission
import my.aksara.nativeapp.AksaraPermissions
import my.aksara.nativeapp.core.design.*
import my.aksara.nativeapp.feature.today.TodayFullMap
import my.aksara.nativeapp.rememberAksaraPermission

private val trailInk = Color(0xFF2E9F5A)
private val stopInk = Color(0xFF8BE0AE)
private val placeInk = Color(0xFF7DB7FF)
private val hereInk = Color(0xFF3D8BFF)
private val markInk = Color(0xFFFFFFFF)

/** OpenHikes for Android: the map, with one panel over it that changes with what the hiker is doing. */
@Composable internal fun HikesExperience(city: String?, onClose: () -> Unit) {
    val context = LocalContext.current
    val model = viewModel<HikesModel>()
    val session by HikeSession.state.collectAsState()
    val hikes by model.hikes.collectAsState()
    val coarse = rememberAksaraPermission(AksaraPermission.LOCATION)
    val precise = rememberAksaraPermission(AksaraPermission.PRECISE_LOCATION)
    var night by rememberSaveable { mutableStateOf(!AksaraThemeState.isLight) }
    val style = if (night) HikeMapStyle.NIGHT else HikeMapStyle.DAY
    val page = model.page
    val back: () -> Unit = {
        when (page) {
            HikePage.Library -> onClose()
            else -> model.open(HikePage.Library)
        }
    }
    BackHandler(onBack = back)
    val send: (String, String?, String?) -> Unit = { action, name, hike ->
        precise.request(true) { granted ->
            if (granted) {
                runCatching { HikeService.send(context, action, name, hike) }
                AksaraPermissions.offerNotifications(context)
            }
        }
    }
    LaunchedEffect(coarse.granted) {
        if (coarse.granted && model.mapPlace.camera == null) model.lastKnown()?.let(model::locate)
    }
    if (page == HikePage.Directions) {
        Column(Modifier.fillMaxSize().background(AksaraThemeState.background).safeDrawingPadding().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            PanelHeader(uiLabel("Directions", "Arah perjalanan"), back)
            TodayFullMap(if (coarse.granted) model.lastKnown() else null, city, Modifier.weight(1f))
        }
        return
    }
    val lines = rememberMapLines(model, session, page)
    val dots = rememberMapDots(model, session, page)
    BoxWithConstraints(Modifier.fillMaxSize().background(AksaraThemeState.background)) {
        val wide = maxWidth > maxHeight && maxWidth > 560.dp
        HikeMap(
            style, lines, dots, model.camera, model.mapPlace, Modifier.fillMaxSize(),
            onLine = if (page == HikePage.Around) { id -> model.chosen = model.trails.find { it.id.toString() == id } } else null,
            onLongPress = when (page) {
                is HikePage.Detail -> { at -> model.here = at }
                HikePage.Draw, HikePage.Record -> null
                else -> { at -> model.open(HikePage.Draw); model.addStop(at) }
            },
        ) { at -> if (page == HikePage.Draw) model.addStop(at) }
        Box(Modifier.fillMaxSize().safeDrawingPadding().padding(10.dp)) {
            Column(Modifier.align(if (wide) Alignment.TopEnd else Alignment.TopStart), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (!wide || page == HikePage.Library) MapControl("back", uiLabel("Back", "Kembali"), back)
                MapControl("location", uiLabel("My location", "Lokasi saya")) {
                    val at = session.position?.place
                    if (at != null) model.look(listOf(at), 15.0)
                    else coarse.request(true) { granted -> if (granted) model.locate(model.lastKnown()) }
                }
                MapControl(if (night) "sun" else "moon", uiLabel("Day or night map", "Peta siang atau malam")) { night = !night }
            }
            AksaraGlassSurface(
                (if (wide) Modifier.align(Alignment.CenterStart).width(372.dp).fillMaxHeight() else Modifier.align(Alignment.BottomCenter).fillMaxWidth().heightIn(max = this@BoxWithConstraints.maxHeight * .52f)).imePadding(),
                radius = 24.dp, blur = 14.dp,
            ) {
                Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    when (page) {
                        HikePage.Library -> LibraryPanel(model, hikes, session, send)
                        HikePage.Statistics -> StatisticsPanel(hikes.orEmpty(), back)
                        HikePage.Around -> AroundPanel(model, back)
                        HikePage.Draw -> DrawPanel(model, back)
                        HikePage.Record -> RecordPanel(model, session, send, back)
                        is HikePage.Detail -> hikes?.find { it.id == page.id }?.let { DetailPanel(model, it, session, style, send, back) }
                            ?: PanelHeader(uiLabel("Hike", "Laluan"), back)
                        HikePage.Directions -> Unit
                    }
                    val note = session.message.ifEmpty { model.message }
                    if (model.working) Note(uiLabel("Working…", "Sedang diproses…"))
                    else if (note.isNotEmpty()) Note(note)
                    AksaraText(HikeMapStyle.CREDITS, size = 9f, color = AksaraUnifiedGlass.muted)
                }
            }
        }
    }
}

@Composable private fun rememberMapLines(model: HikesModel, session: HikeSessionState, page: HikePage): List<HikeLine> {
    val detail = if (page is HikePage.Detail) model.line else null
    val followed = session.following?.hikeId
    val trail = remember(detail) { detail?.let { HikeMapStyle.graded(it) }.orEmpty() }
    val recorded = if (session.recording || session.recoverable) session.points else emptyList()
    val track = remember(recorded.size, session.startedMillis) { TrackEditView.parts(recorded).map { HikeLine(it, Color(0xFFE2483D), 5f) } }
    val draft = model.draft
    val chosen = model.chosen
    return remember(trail, track, draft, page, model.trails, chosen, followed) {
        buildList {
            addAll(trail)
            if (page == HikePage.Around) model.trails.forEach { found ->
                found.parts.forEach { add(HikeLine(it, if (found.id == chosen?.id) trailInk else Color(0xFF7E8CA0), if (found.id == chosen?.id) 6f else 4f, found.id.toString())) }
            }
            if (page == HikePage.Draw) draft.legs.forEach { add(HikeLine(it.points, if (it.straight) Color(0xFF8A94A0) else trailInk, if (it.straight) 3f else 5f)) }
            addAll(track)
        }
    }
}

@Composable private fun rememberMapDots(model: HikesModel, session: HikeSessionState, page: HikePage): List<HikeDot> {
    val places = (page as? HikePage.Detail)?.let { open -> model.hikes.value?.find { it.id == open.id } }
    val mark = model.marked?.let { model.line?.at(it)?.place }
    return remember(places, mark, model.draft, model.around, model.here, session.position, page) {
        buildList {
            if (page == HikePage.Around) model.around.forEach { add(HikeDot(it.place, placeInk, 6f)) }
            if (page == HikePage.Draw) model.draft.stops.forEach { add(HikeDot(it, stopInk, 8f)) }
            places?.places?.forEach { add(HikeDot(it.place, placeInk, 7f)) }
            places?.photos?.forEach { photo -> if (photo.latitude != null && photo.longitude != null) add(HikeDot(GeoPoint(photo.latitude, photo.longitude), Color(0xFFB79CFF), 7f)) }
            mark?.let { add(HikeDot(it, markInk, 7f)) }
            (session.position?.place ?: model.here)?.let { add(HikeDot(it, hereInk, 8f)) }
        }
    }
}

internal object TrackEditView {
    fun parts(points: List<TrackPoint>): List<List<GeoPoint>> {
        val parts = mutableListOf<MutableList<GeoPoint>>()
        points.forEach { if (it.gap || parts.isEmpty()) parts += mutableListOf(it.place) else parts.last() += it.place }
        return parts
    }
}

// Panels

@Composable private fun ColumnScope.LibraryPanel(model: HikesModel, hikes: List<HikeSummary>?, session: HikeSessionState, send: (String, String?, String?) -> Unit) {
    val import = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { if (it.isNotEmpty()) model.import(it) }
    AksaraText("Open Hikes", Modifier.semantics { heading() }, size = 20f, weight = 650, color = AksaraUnifiedGlass.primary)
    if (session.recoverable) {
        Note(uiLabel("A recording was interrupted. Its track is safe.", "Rakaman terganggu. Jejaknya selamat."))
        Actions {
            Act(uiLabel("Continue", "Sambung"), "play") { send(HikeService.CONTINUE, null, null); model.open(HikePage.Record) }
            Act(uiLabel("Save", "Simpan"), "save") { send(HikeService.FINISH, uiDate(System.currentTimeMillis()), null) }
            Act(uiLabel("Discard", "Buang"), "trash") { send(HikeService.DISCARD, null, null) }
        }
    }
    Actions {
        Act(if (session.recording) uiLabel("Recording", "Merakam") else uiLabel("Record", "Rakam"), "capture") { model.open(HikePage.Record) }
        Act(uiLabel("New trail", "Laluan baharu"), "pencil") { model.open(HikePage.Draw) }
        Act(uiLabel("Around here", "Sekitar sini"), "search") { model.open(HikePage.Around) }
        Act(uiLabel("Directions", "Arah"), "adaptive-routing") { model.open(HikePage.Directions) }
        Act(uiLabel("Import GPX", "Import GPX"), "download") { import.launch(arrayOf("*/*")) }
        Act(uiLabel("Statistics", "Statistik"), "activity") { model.open(HikePage.Statistics) }
    }
    session.following?.let { FollowingRow(it) { model.open(HikePage.Detail(it.hikeId)) } }
    if (hikes == null) Note(uiLabel("Reading your hikes…", "Membaca laluan anda…"))
    else if (hikes.isEmpty()) Note(uiLabel("Record a hike, draw a trail, or import a GPX file. Everything stays on this device.", "Rakam perjalanan, lukis laluan, atau import fail GPX. Semuanya kekal pada peranti ini."))
    else LazyColumn(Modifier.weight(1f, fill = false), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        items(hikes, key = { it.id }) { hike ->
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(AksaraUnifiedGlass.primary.copy(alpha = .07f)).aksaraBouncyClick { model.open(HikePage.Detail(hike.id)) }.padding(12.dp, 9.dp)) {
                AksaraText(hike.name, size = 14f, line = 19f, weight = 600, color = AksaraUnifiedGlass.primary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                AksaraText("${HikeFormat.distance(hike.distance)} · ↑ ${HikeFormat.height(hike.gain)} · ${uiDate(hike.createdMillis)}", size = 11.5f, line = 16f, color = AksaraUnifiedGlass.secondary)
            }
        }
    }
}

@Composable private fun FollowingRow(following: HikeSessionState.Following, onOpen: () -> Unit) {
    Column(Modifier.fillMaxWidth().aksaraBouncyClick(onClick = onOpen), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        AksaraText(uiLabel("Following ", "Mengikut ") + following.name, size = 13f, weight = 600, color = AksaraUnifiedGlass.primary, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Progress(if (following.length > 0) (following.along / following.length).toFloat() else 0f)
        AksaraText(
            if (following.away > TrailLine.FOLLOW_METRES) uiLabel("${HikeFormat.distance(following.away)} from the trail", "${HikeFormat.distance(following.away)} dari laluan")
            else uiLabel("${HikeFormat.distance(following.length - following.along)} and ${HikeFormat.duration(following.secondsLeft)} left", "Baki ${HikeFormat.distance(following.length - following.along)}, ${HikeFormat.duration(following.secondsLeft)}"),
            size = 11.5f, color = AksaraUnifiedGlass.secondary,
        )
        if (following.cue.isNotEmpty()) AksaraText(following.cue, size = 13f, weight = 600, color = AksaraUnifiedGlass.primary)
    }
}

@Composable private fun ColumnScope.RecordPanel(model: HikesModel, session: HikeSessionState, send: (String, String?, String?) -> Unit, back: () -> Unit) {
    var name by rememberSaveable { mutableStateOf("") }
    var discarding by rememberSaveable { mutableStateOf(false) }
    PanelHeader(if (!session.recording) uiLabel("Record a hike", "Rakam perjalanan") else if (session.resting) uiLabel("Resting", "Berehat") else if (session.paused) uiLabel("Paused", "Dijeda") else uiLabel("Recording", "Merakam"), back)
    if (!session.recording) {
        Note(uiLabel("Recording continues with the screen off, shown by a notification. Each point is saved as it arrives.", "Rakaman terus berjalan walaupun skrin dimatikan, dengan notifikasi. Setiap titik disimpan serta-merta."))
        Act(uiLabel("Start recording", "Mula merakam"), "capture") { send(HikeService.RECORD, null, null) }
        return
    }
    Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Figures(
            HikeFormat.distance(session.distance) to uiLabel("Distance", "Jarak"),
            HikeFormat.duration(session.movingSeconds) to uiLabel("Moving", "Bergerak"),
            HikeFormat.height(session.position?.elevation) to uiLabel("Elevation", "Ketinggian"),
        )
        Fact(uiLabel("Current speed", "Kelajuan semasa"), HikeFormat.speed((session.position?.speed ?: 0f).toDouble(), 1.0))
        Fact(uiLabel("Average speed", "Purata kelajuan"), HikeFormat.speed(session.distance, session.movingSeconds))
        Fact(uiLabel("Climbed and descended", "Naik dan turun"), "${HikeFormat.height(session.gain)} · ${HikeFormat.height(session.loss)}")
        Fact(uiLabel("Accuracy", "Ketepatan"), session.position?.accuracy?.let { "±${it.toInt()} m" } ?: "–")
        Fact(uiLabel("Points", "Titik"), session.points.size.toString())
        Entry(name, uiLabel("Name of the hike", "Nama perjalanan")) { name = it }
        val fallback = uiDate(session.startedMillis)
        Actions {
            if (session.paused) Act(uiLabel("Resume", "Sambung"), "play") { send(HikeService.RESUME, null, null) }
            else Act(uiLabel("Pause", "Jeda"), "pause") { send(HikeService.PAUSE, null, null) }
            Act(uiLabel("Finish and save", "Tamat dan simpan"), "save") { send(HikeService.FINISH, name.ifBlank { fallback }, null); name = "" }
            if (discarding) Act(uiLabel("Discard for good", "Sahkan buang"), "trash") { discarding = false; send(HikeService.DISCARD, null, null) }
            else Act(uiLabel("Discard", "Buang"), "trash") { discarding = true }
        }
    }
}

@Composable private fun ColumnScope.DrawPanel(model: HikesModel, back: () -> Unit) {
    val draft = model.draft
    var name by rememberSaveable { mutableStateOf("") }
    PanelHeader(uiLabel("New trail", "Laluan baharu"), back) {
        if (model.canUndo) MapControl("undo", uiLabel("Undo", "Undur")) { model.undo() }
    }
    my.aksara.nativeapp.feature.chat.AksaraGlobalSelector(
        listOf(uiLabel("Follow paths", "Ikut denai"), uiLabel("Straight lines", "Garis lurus")),
        if (model.free) uiLabel("Straight lines", "Garis lurus") else uiLabel("Follow paths", "Ikut denai"),
    ) { choice -> model.free = choice == "Straight lines" || choice == "Garis lurus"; model.redraw() }
    if (draft.stops.isEmpty()) return Note(uiLabel("Tap the map to add stops. Each leg follows the paths OpenStreetMap has mapped.", "Tekan peta untuk menambah hentian. Setiap bahagian mengikut denai dalam OpenStreetMap."))
    val line = model.draftLine
    if (line != null) {
        val time = walkingSeconds(line.length, line.gain, line.loss)
        AksaraText(HikeFormat.duration(time), size = 20f, weight = 650, color = AksaraUnifiedGlass.primary)
        AksaraText("${HikeFormat.distance(line.length)} · ↑ ${HikeFormat.height(line.gain)} · ↓ ${HikeFormat.height(line.loss)}", size = 12f, color = AksaraUnifiedGlass.secondary)
    }
    Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (line != null && line.points.any { it.elevation != null }) Profile(line, null) {}
        draft.stops.forEachIndexed { index, stop ->
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(9.dp).clip(CircleShape).background(stopInk))
                Column(Modifier.weight(1f).padding(horizontal = 10.dp).aksaraBouncyClick { model.look(listOf(stop)) }) {
                    AksaraText(uiLabel("Stop ${index + 1}", "Hentian ${index + 1}"), size = 13f, weight = 600, color = AksaraUnifiedGlass.primary)
                    AksaraText("%.5f, %.5f".format(java.util.Locale.US, stop.latitude, stop.longitude), size = 11f, color = AksaraUnifiedGlass.secondary)
                }
                if (index > 0) MapControl("up", uiLabel("Move up", "Alih ke atas"), glass = false) { model.moveStop(index, -1) }
                if (index < draft.stops.lastIndex) MapControl("down", uiLabel("Move down", "Alih ke bawah"), glass = false) { model.moveStop(index, 1) }
                MapControl("close", uiLabel("Remove stop", "Buang hentian"), glass = false) { model.removeStop(index) }
            }
        }
        Entry(name, uiLabel("Name of the trail", "Nama laluan")) { name = it }
        Actions {
            Act(if (draft.roundTrip) uiLabel("End at the last stop", "Tamat di hentian akhir") else uiLabel("Back to start", "Kembali ke mula"), "repeat") { model.roundTrip(!draft.roundTrip) }
            Act(uiLabel("Clear", "Kosongkan"), "trash") { model.clearDraft() }
            if (line != null) Act(uiLabel("Save", "Simpan"), "save") { model.saveDraft(name); name = "" }
        }
    }
}

@Composable private fun ColumnScope.AroundPanel(model: HikesModel, back: () -> Unit) {
    PanelHeader(uiLabel("Around here", "Sekitar sini"), back)
    Note(uiLabel("Looks up the area on the map in OpenStreetMap.", "Mencari kawasan pada peta dalam OpenStreetMap."))
    Actions {
        Act(uiLabel("Waymarked trails", "Laluan bertanda"), "adaptive-routing") { model.findTrails() }
        Act(uiLabel("Huts, springs, peaks", "Pondok, mata air, puncak"), "pin") { model.findPlaces() }
    }
    val chosen = model.chosen
    LazyColumn(Modifier.weight(1f, fill = false), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        items(model.trails, key = { "t${it.id}" }) { trail ->
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(AksaraUnifiedGlass.primary.copy(alpha = if (trail.id == chosen?.id) .16f else .07f))
                .aksaraBouncyClick { model.chosen = trail; model.look(trail.parts.flatten()) }.padding(12.dp, 9.dp)) {
                AksaraText(trail.name, size = 13.5f, weight = 600, color = AksaraUnifiedGlass.primary)
                AksaraText(listOf(HikeFormat.distance(trail.length), listOf(trail.from, trail.to).filter { it.isNotBlank() }.joinToString(" – ")).filter { it.isNotBlank() }.joinToString(" · "), size = 11.5f, color = AksaraUnifiedGlass.secondary)
                if (trail.id == chosen?.id) Act(uiLabel("Save to my hikes", "Simpan ke laluan saya"), "save") { model.keep(trail) }
            }
        }
        items(model.around) { place ->
            Column(Modifier.fillMaxWidth().aksaraBouncyClick { model.look(listOf(place.place)) }.padding(12.dp, 6.dp)) {
                AksaraText(place.name, size = 13f, weight = 600, color = AksaraUnifiedGlass.primary)
                AksaraText(listOfNotNull(place.kind.replace('_', ' '), place.elevation?.let { HikeFormat.height(it) }).joinToString(" · "), size = 11f, color = AksaraUnifiedGlass.secondary)
            }
        }
    }
}

@Composable private fun ColumnScope.DetailPanel(model: HikesModel, hike: HikeSummary, session: HikeSessionState, style: String, send: (String, String?, String?) -> Unit, back: () -> Unit) {
    val context = LocalContext.current
    val line = model.line
    val following = session.following?.takeIf { it.hikeId == hike.id }
    var editing by rememberSaveable(hike.id) { mutableStateOf(false) }
    var name by rememberSaveable(hike.id) { mutableStateOf(hike.name) }
    var place by rememberSaveable(hike.id) { mutableStateOf("") }
    var deleting by rememberSaveable(hike.id) { mutableStateOf(false) }
    val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/gpx+xml")) { uri: Uri? -> uri?.let { model.export(hike.id, it) } }
    val photos = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(20)) { if (it.isNotEmpty()) model.addPhotos(hike.id, it) }
    PanelHeader(hike.name, back) { MapControl("edit", uiLabel("Edit", "Sunting"), glass = false) { editing = !editing } }
    Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Actions {
            if (following == null) Act(uiLabel("Walk this trail", "Ikut laluan ini"), "play") { send(HikeService.FOLLOW, null, hike.id) }
            else {
                Act(uiLabel("Stop following", "Berhenti mengikut"), "stop") { send(HikeService.STOP_FOLLOWING, null, null) }
                Act(if (following.warnings) uiLabel("Junction warnings on", "Amaran simpang hidup") else uiLabel("Junction warnings", "Amaran simpang"), "speaker") { send(HikeService.WARNINGS, null, null) }
            }
            if (following != null && !session.recording) Act(uiLabel("Record", "Rakam"), "capture") { send(HikeService.RECORD, null, null) }
        }
        following?.let { FollowingRow(it) {} }
        Figures(
            HikeFormat.distance(hike.distance) to uiLabel("Distance", "Jarak"),
            HikeFormat.duration(if (hike.movingSeconds > 0) hike.movingSeconds else walkingSeconds(hike.distance, hike.gain, hike.loss)) to if (hike.movingSeconds > 0) uiLabel("Moving", "Bergerak") else uiLabel("Estimate", "Anggaran"),
            HikeFormat.height(hike.gain) to uiLabel("Climb", "Tanjakan"),
        )
        if (line == null) Note(uiLabel("Reading the track…", "Membaca jejak…"))
        else {
            if (hike.highest != null) Profile(line, model.marked) { model.marked = it }
            else Act(uiLabel("Add heights", "Tambah ketinggian"), "activity") { model.addHeights(hike.id) }
            model.marked?.let { at ->
                val point = line.at(at)
                AksaraText("${HikeFormat.distance(at)} · ${HikeFormat.height(point?.elevation)}", size = 12f, color = AksaraUnifiedGlass.secondary)
            }
            Fact(uiLabel("Descent", "Turunan"), HikeFormat.height(hike.loss))
            Fact(uiLabel("Lowest and highest", "Terendah dan tertinggi"), "${HikeFormat.height(hike.lowest)} · ${HikeFormat.height(hike.highest)}")
            if (hike.movingSeconds > 0) Fact(uiLabel("Average speed", "Purata kelajuan"), HikeFormat.speed(hike.distance, hike.movingSeconds))
            if (hike.recordedSeconds > hike.movingSeconds) Fact(uiLabel("With rests", "Termasuk rehat"), HikeFormat.duration(hike.recordedSeconds))
            val ground = model.breakdown
            if (ground == null) Act(uiLabel("Surface and difficulty", "Permukaan dan kesukaran"), "layers") { model.readSurface() }
            else {
                ground.first.entries.sortedByDescending { it.value }.take(6).forEach { Fact(it.key.replace('_', ' '), HikeFormat.distance(it.value)) }
                ground.second.entries.sortedByDescending { it.value }.forEach { Fact(it.key.replace('_', ' '), HikeFormat.distance(it.value)) }
            }
        }
        if (hike.places.isNotEmpty()) Section(uiLabel("Places", "Tempat"))
        hike.places.forEach { spot ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                AksaraText(spot.name, Modifier.weight(1f).aksaraBouncyClick { model.look(listOf(spot.place)) }, size = 13f, weight = 550, color = AksaraUnifiedGlass.primary)
                if (editing) MapControl("close", uiLabel("Remove place", "Buang tempat"), glass = false) { model.removePlace(hike.id, spot) }
            }
        }
        if (hike.photos.isNotEmpty()) {
            Section(uiLabel("Photos", "Foto"))
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                hike.photos.forEach { photo -> HikePhoto(model.photo(hike.id, photo.file).path, editing) { model.removePhoto(hike.id, photo.file) } }
            }
        }
        if (hike.walks.isNotEmpty()) {
            Section(uiLabel("Walks", "Perjalanan lalu"))
            hike.walks.takeLast(10).asReversed().forEach { Fact(uiDate(it.startedMillis), "${HikeFormat.distance(it.covered)} · ${HikeFormat.duration(it.seconds)}") }
        }
        if (editing) {
            Entry(name, uiLabel("Name", "Nama")) { name = it }
            Actions {
                if (name.isNotBlank() && name.trim() != hike.name) Act(uiLabel("Save name", "Simpan nama"), "save") { model.rename(hike.id, name) }
                Act(uiLabel("Reverse", "Songsangkan"), "sync") { model.reverse(hike.id) }
                model.marked?.let { at ->
                    Act(uiLabel("Cut before the mark", "Potong sebelum tanda"), "back") { model.cutBefore(hike.id, at) }
                    Act(uiLabel("Cut after the mark", "Potong selepas tanda"), "forward") { model.cutAfter(hike.id, at) }
                }
                if (hike.edited) Act(uiLabel("Revert to original", "Kembali kepada asal"), "undo") { model.revert(hike.id) }
            }
            val at = model.marked?.let { line?.at(it)?.place } ?: model.here
            if (at == null) Note(uiLabel("Touch the elevation profile or hold the map to mark a spot, then add a place or cut the track there.", "Sentuh profil ketinggian atau tahan peta untuk menanda tempat, kemudian tambah tempat atau potong jejak di situ."))
            else {
                Entry(place, uiLabel("Name of the place", "Nama tempat")) { place = it }
                Act(uiLabel("Add place at the mark", "Tambah tempat di tanda"), "pin") { model.addPlace(hike.id, place, at); place = "" }
            }
        }
        Actions {
            Act(uiLabel("Photos", "Foto"), "photos") { photos.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }
            Act(uiLabel("Save map offline", "Simpan peta offline"), "download") { line?.let { trail -> model.saveOffline(trail.points.map { it.place }, style) } }
            Act("GPX", "share") { export.launch(hike.name.replace(Regex("[^\\p{L}\\p{N} _-]"), "").trim().ifEmpty { "hike" } + ".gpx") }
            line?.points?.firstOrNull()?.let { start ->
                Act(uiLabel("Drive to the start", "Pandu ke permulaan"), "external-link") {
                    runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("geo:${start.latitude},${start.longitude}?q=${start.latitude},${start.longitude}"))) }
                }
            }
            if (deleting) Act(uiLabel("Delete for good", "Sahkan padam"), "trash") { model.delete(hike.id) }
            else Act(uiLabel("Delete", "Padam"), "trash") { deleting = true }
        }
        if (model.offline.isNotEmpty()) Note(model.offline)
    }
}

@Composable private fun ColumnScope.StatisticsPanel(hikes: List<HikeSummary>, back: () -> Unit) {
    PanelHeader(uiLabel("Statistics", "Statistik"), back)
    val totals = remember(hikes) { HikeTotals.of(hikes) }
    if (totals.all.count == 0) return Note(uiLabel("Your totals appear after the first recording or walk.", "Jumlah anda muncul selepas rakaman atau perjalanan pertama."))
    Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Section(uiLabel("All time", "Sepanjang masa"))
        Totals(totals.all)
        totals.years.forEach { (year, sum) ->
            Section(year.toString())
            Totals(sum)
        }
    }
}

@Composable private fun Totals(sum: HikeTotals.Sum) {
    Figures(
        sum.count.toString() to uiLabel("Outings", "Perjalanan"),
        HikeFormat.distance(sum.distance) to uiLabel("Distance", "Jarak"),
        HikeFormat.duration(sum.seconds) to uiLabel("Moving", "Bergerak"),
    )
    Fact(uiLabel("Climb", "Tanjakan"), HikeFormat.height(sum.gain))
}

/** Counts what was walked: recordings and walks of saved trails, not lines that were only drawn or imported. */
internal data class HikeTotals(val all: Sum, val years: List<Pair<Int, Sum>>) {
    data class Sum(val count: Int = 0, val distance: Double = 0.0, val gain: Double = 0.0, val seconds: Double = 0.0) {
        operator fun plus(o: Sum) = Sum(count + o.count, distance + o.distance, gain + o.gain, seconds + o.seconds)
    }

    companion object {
        fun of(hikes: List<HikeSummary>): HikeTotals {
            val years = sortedMapOf<Int, Sum>(reverseOrder())
            fun add(millis: Long, sum: Sum) = years.merge(Calendar.getInstance().apply { timeInMillis = millis }.get(Calendar.YEAR), sum, Sum::plus)
            for (hike in hikes) {
                if (hike.source == HikeSummary.Source.Recorded) add(hike.createdMillis, Sum(1, hike.distance, hike.gain, hike.movingSeconds))
                hike.walks.forEach { walk ->
                    add(walk.startedMillis, Sum(1, walk.covered, if (hike.distance > 0) hike.gain * (walk.covered / hike.distance).coerceAtMost(1.0) else 0.0, walk.seconds))
                }
            }
            return HikeTotals(years.values.fold(Sum(), Sum::plus), years.entries.map { it.key to it.value })
        }
    }
}

// Pieces

@Composable private fun PanelHeader(title: String, back: () -> Unit, actions: @Composable RowScope.() -> Unit = {}) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        MapControl("back", uiLabel("Back", "Kembali"), glass = false, onClick = back)
        AksaraText(title, Modifier.weight(1f).padding(horizontal = 6.dp).semantics { heading() }, size = 17f, line = 23f, weight = 650, color = AksaraUnifiedGlass.primary, maxLines = 2, overflow = TextOverflow.Ellipsis)
        actions()
    }
}

@Composable private fun MapControl(icon: String, label: String, onClick: () -> Unit) = MapControl(icon, label, true, onClick)

@Composable private fun MapControl(icon: String, label: String, glass: Boolean, onClick: () -> Unit) {
    val body: @Composable () -> Unit = {
        Box(Modifier.size(44.dp).clip(CircleShape).aksaraBouncyClick(onClick = onClick).semantics { contentDescription = label }, contentAlignment = Alignment.Center) {
            AksaraIcon(icon, Modifier.size(19.dp), AksaraUnifiedGlass.primary)
        }
    }
    if (glass) AksaraGlassSurface(radius = 99.dp, blur = 10.dp) { body() } else body()
}

@OptIn(ExperimentalLayoutApi::class)
@Composable private fun Actions(content: @Composable () -> Unit) =
    FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(7.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) { content() }

@Composable private fun Act(label: String, icon: String, onClick: () -> Unit) = AksaraButton(label, onClick, icon = icon, size = 12f, height = 44.dp)

@Composable private fun Note(text: String) = AksaraText(text, size = 12f, line = 17f, color = AksaraUnifiedGlass.secondary)
@Composable private fun Section(text: String) = AksaraText(text, Modifier.semantics { heading() }, size = 14f, weight = 650, color = AksaraUnifiedGlass.primary)

@Composable private fun Fact(label: String, value: String) = Row(Modifier.fillMaxWidth()) {
    AksaraText(label, Modifier.weight(1f), size = 12.5f, color = AksaraUnifiedGlass.secondary)
    AksaraText(value, size = 12.5f, weight = 600, color = AksaraUnifiedGlass.primary)
}

@Composable private fun Figures(vararg figures: Pair<String, String>) = Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
    figures.forEach { (value, label) ->
        Column(Modifier.weight(1f)) {
            AksaraText(value, size = 17f, line = 23f, weight = 650, color = AksaraUnifiedGlass.primary)
            AksaraText(label, size = 11f, line = 15f, color = AksaraUnifiedGlass.secondary)
        }
    }
}

@Composable private fun Progress(fraction: Float) = Box(Modifier.fillMaxWidth().height(4.dp).clip(CircleShape).background(AksaraUnifiedGlass.primary.copy(alpha = .16f))) {
    Box(Modifier.fillMaxHeight().fillMaxWidth(fraction.coerceIn(0f, 1f)).background(trailInk))
}

@Composable private fun Entry(value: String, label: String, onChange: (String) -> Unit) {
    val ink = AksaraUnifiedGlass.primary
    Box(Modifier.fillMaxWidth().heightIn(min = 44.dp).clip(RoundedCornerShape(13.dp)).background(ink.copy(alpha = .08f)).padding(12.dp, 10.dp), contentAlignment = Alignment.CenterStart) {
        if (value.isEmpty()) AksaraText(label, size = 13f, color = AksaraUnifiedGlass.muted)
        BasicTextField(value, { onChange(it.take(200)) }, Modifier.fillMaxWidth().semantics { contentDescription = label }, singleLine = true,
            textStyle = AksaraTypography.style(13f, 18f, color = uiTextColor(ink)), cursorBrush = SolidColor(ink))
    }
}

/** Heights along the line. Touching it marks that spot here and on the map. */
@Composable private fun Profile(line: TrailLine, marked: Double?, onMark: (Double) -> Unit) {
    val ink = AksaraUnifiedGlass.primary
    val heights = remember(line) { List(120) { line.at(line.length * it / 119)?.elevation } }
    val low = heights.filterNotNull().minOrNull() ?: return
    val high = heights.filterNotNull().max().coerceAtLeast(low + 20)
    val label = uiLabel("Elevation profile from ${HikeFormat.height(low)} to ${HikeFormat.height(high)}", "Profil ketinggian dari ${HikeFormat.height(low)} ke ${HikeFormat.height(high)}")
    Canvas(Modifier.fillMaxWidth().height(84.dp).semantics { contentDescription = label }.pointerInput(line) {
        awaitEachGesture {
            val down = awaitFirstDown()
            fun mark(x: Float) = onMark(line.length * (x / size.width).coerceIn(0f, 1f))
            mark(down.position.x)
            drag(down.id) { change -> mark(change.position.x); change.consume() }
        }
    }) {
        fun at(i: Int, height: Double) = Offset(size.width * i / 119f, (size.height * (1 - (height - low) / (high - low)) * .88 + size.height * .06).toFloat())
        val top = Path()
        var started = false
        heights.forEachIndexed { i, height ->
            if (height == null) return@forEachIndexed
            val point = at(i, height)
            if (started) top.lineTo(point.x, point.y) else top.moveTo(point.x, point.y)
            started = true
        }
        drawPath(Path().apply { addPath(top); lineTo(size.width, size.height); lineTo(0f, size.height); close() }, trailInk.copy(alpha = .28f))
        drawPath(top, trailInk, style = Stroke(2.dp.toPx()))
        marked?.let { val x = (size.width * it / line.length).toFloat(); drawLine(ink, Offset(x, 0f), Offset(x, size.height), 1.5.dp.toPx()) }
    }
}

@Composable private fun HikePhoto(path: String, editing: Boolean, onRemove: () -> Unit) {
    val image by produceState<android.graphics.Bitmap?>(null, path) {
        value = withContext(Dispatchers.IO) {
            val size = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(path, size)
            BitmapFactory.decodeFile(path, BitmapFactory.Options().apply { inSampleSize = (minOf(size.outWidth, size.outHeight) / 320).coerceAtLeast(1) })
        }
    }
    Box(Modifier.size(104.dp).clip(RoundedCornerShape(14.dp)).background(AksaraUnifiedGlass.primary.copy(alpha = .08f))) {
        image?.let { Image(it.asImageBitmap(), uiLabel("Hike photo", "Foto perjalanan"), Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
        if (editing) Box(Modifier.align(Alignment.TopEnd)) { MapControl("close", uiLabel("Remove photo", "Buang foto"), onRemove) }
    }
}

private fun uiDate(millis: Long) = DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(millis))
