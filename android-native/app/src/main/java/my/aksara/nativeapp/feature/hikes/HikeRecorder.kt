package my.aksara.nativeapp.feature.hikes

import android.Manifest
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Build
import android.os.IBinder
import android.os.Looper
import android.speech.tts.TextToSpeech
import androidx.core.content.ContextCompat
import java.io.File
import java.io.FileOutputStream
import java.util.Locale
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import my.aksara.nativeapp.R
import my.aksara.nativeapp.feature.chat.UnifiedNotificationEngine
import org.json.JSONObject

internal data class HikeSessionState(
    val recording: Boolean = false,
    val paused: Boolean = false,
    /** Paused by [AutoPause], so it resumes by itself. */
    val resting: Boolean = false,
    val startedMillis: Long = 0,
    val points: List<TrackPoint> = emptyList(),
    val distance: Double = 0.0,
    val gain: Double = 0.0,
    val loss: Double = 0.0,
    val movingSeconds: Double = 0.0,
    val recordedSeconds: Double = 0.0,
    val position: TrackPoint? = null,
    val following: Following? = null,
    val message: String = "",
    /** An unfinished recording from a process that ended, waiting for the hiker to continue or save it. */
    val recoverable: Boolean = false,
) {
    data class Following(
        val hikeId: String, val name: String, val length: Double, val along: Double = 0.0, val away: Double = 0.0,
        val secondsLeft: Double = 0.0, val junctions: Int = 0, val cue: String = "", val warnings: Boolean = false, val covered: Double = 0.0,
    )
}

/** Recording and following live in the service, so turning the phone or leaving the screen changes nothing. */
internal object HikeSession {
    val state = MutableStateFlow(HikeSessionState())
}

/** Every accepted point reaches the disk at once, so a crash or a dead battery loses at most the last fix. */
internal class HikeJournal(context: Context) {
    private val folder = File(context.applicationContext.filesDir, "hike-recording").apply { mkdirs() }
    private val track = File(folder, "track.csv")
    private val info = File(folder, "info.json")
    private var output: FileOutputStream? = null

    val exists get() = info.exists() && track.length() > 0
    val startedMillis get() = runCatching { JSONObject(info.readText()).getLong("started") }.getOrDefault(track.lastModified())

    fun begin(startedMillis: Long) {
        discard()
        folder.mkdirs()
        info.writeText(JSONObject().put("started", startedMillis).toString())
    }

    fun append(points: List<TrackPoint>) {
        val out = output ?: FileOutputStream(track, true).also { output = it }
        out.write(points.joinToString("") { TrackFile.line(it) }.toByteArray())
        out.flush()
    }

    fun read(): List<TrackPoint> = if (track.exists()) TrackFile.read(track) else emptyList()

    fun close() {
        output?.close()
        output = null
    }

    fun discard() {
        close()
        track.delete()
        info.delete()
    }
}

/**
 * Started only by the hiker's own tap, with precise location allowed; as a foreground service it needs
 * no background location permission.
 */
class HikeService : Service(), LocationListener, SensorEventListener {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val journal by lazy { HikeJournal(this) }
    private var meter = TrackMeter()
    private val autoPause = AutoPause()
    private var pendingGap = false
    private var listening = false
    private var altitude = BarometricAltitude()
    private var line: TrailLine? = null
    private var announcer: JunctionAnnouncer? = null
    private var walkStarted = 0L
    private var firstAlong: Double? = null
    private var covered = 0.0
    private var lastNotification = 0L
    private var offTrailWarned = false
    private var speech: TextToSpeech? = null
    private var speechReady = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (!foreground()) {
            say("Precise location is needed to follow or record a hike.")
            stopSelf()
            return START_NOT_STICKY
        }
        when (intent?.action) {
            RECORD -> record(continued = false)
            CONTINUE -> record(continued = true)
            PAUSE -> pause()
            RESUME -> resume()
            FINISH -> finish(intent.getStringExtra(NAME).orEmpty())
            DISCARD -> discard()
            FOLLOW -> intent.getStringExtra(HIKE)?.let(::follow)
            STOP_FOLLOWING -> stopFollowing()
            WARNINGS -> toggleWarnings()
        }
        if (intent?.action !in setOf(FOLLOW, FINISH)) settle()
        return START_NOT_STICKY
    }

    private fun foreground(): Boolean {
        if (checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) return false
        UnifiedNotificationEngine.ensureChannel(this, CHANNEL, "Aksara · Hikes", NotificationManager.IMPORTANCE_LOW)
        return runCatching {
            if (Build.VERSION.SDK_INT >= 29) startForeground(NOTIFICATION, notification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION)
            else startForeground(NOTIFICATION, notification())
        }.isSuccess
    }

    /** Listens while there is something to do, and ends the service when there is not. */
    private fun settle() {
        val state = HikeSession.state.value
        if (state.recording || state.following != null) listen() else stopSelf()
    }

    private fun listen() {
        if (listening) return
        val manager = getSystemService(LocationManager::class.java)
        val providers = buildList {
            if (Build.VERSION.SDK_INT >= 31 && manager.hasProvider(LocationManager.FUSED_PROVIDER)) add(LocationManager.FUSED_PROVIDER)
            add(LocationManager.GPS_PROVIDER)
        }
        runCatching {
            providers.firstOrNull(manager::isProviderEnabled)?.let {
                manager.requestLocationUpdates(it, 1_000L, 2f, this, Looper.getMainLooper())
                listening = true
            }
        }
        if (!listening) return say("Turn on location to continue.")
        val sensors = getSystemService(SensorManager::class.java)
        sensors.getDefaultSensor(Sensor.TYPE_PRESSURE)?.let { sensors.registerListener(this, it, SensorManager.SENSOR_DELAY_NORMAL) }
    }

    private fun record(continued: Boolean) {
        if (HikeSession.state.value.recording) return
        meter = TrackMeter()
        autoPause.reset()
        altitude = BarometricAltitude()
        val old = if (continued) journal.read() else emptyList()
        val started = if (continued && old.isNotEmpty()) journal.startedMillis else System.currentTimeMillis()
        if (old.isEmpty()) journal.begin(started) else old.forEach(meter::add)
        // The time the process was gone was not walked under the recorder's eyes.
        pendingGap = old.isNotEmpty()
        publish { it.copy(recording = true, paused = false, resting = false, recoverable = false, startedMillis = started, points = old, message = "") }
    }

    private fun pause() {
        if (!HikeSession.state.value.recording) return
        autoPause.reset()
        publish { it.copy(paused = true, resting = false) }
    }

    private fun resume() {
        if (!HikeSession.state.value.paused) return
        autoPause.reset()
        pendingGap = true
        publish { it.copy(paused = false, resting = false) }
    }

    private fun finish(name: String) {
        val state = HikeSession.state.value
        // The recording may belong to an earlier process that ended before it was saved.
        val points = if (state.recording) state.points else journal.read()
        val started = if (state.recording) state.startedMillis else journal.startedMillis
        if (points.size < 2) {
            say("Nothing was recorded yet, so there is no hike to save.")
            discard()
            return settle()
        }
        scope.launch {
            runCatching { HikeStore.of(this@HikeService).add(name, points, HikeSummary.Source.Recorded, createdMillis = started) }
                .onSuccess {
                    journal.discard()
                    publish { it.copy(recording = false, paused = false, resting = false, recoverable = false, points = emptyList(), message = "Hike saved.") }
                }
                // The journal stays, so nothing is lost and saving can be tried again.
                .onFailure { say("The hike could not be saved: ${it.message}. It is kept, try again.") }
            settle()
        }
    }

    private fun discard() {
        journal.discard()
        publish { it.copy(recording = false, paused = false, resting = false, recoverable = false, points = emptyList()) }
    }

    private fun follow(id: String) {
        scope.launch {
            val store = HikeStore.of(this@HikeService)
            if (store.all.value == null) store.refresh()
            val hike = store.all.value?.find { it.id == id }
            val points = runCatching { store.track(id) }.getOrNull()
            if (hike == null || points == null || points.size < 2) {
                say("This hike could not be opened.")
                return@launch settle()
            }
            val trail = TrailLine(points)
            line = trail
            announcer = null
            walkStarted = System.currentTimeMillis()
            firstAlong = null
            covered = 0.0
            offTrailWarned = false
            publish { it.copy(following = HikeSessionState.Following(id, hike.name, trail.length, secondsLeft = trail.secondsLeft(0.0)), message = "") }
            settle()
        }
    }

    private fun stopFollowing() {
        val following = HikeSession.state.value.following ?: return
        line = null
        announcer = null
        publish { it.copy(following = null) }
        if (following.covered < 50) return
        val walk = HikeSummary.Walk(
            walkStarted, (System.currentTimeMillis() - walkStarted) / 1000.0, following.covered, following.covered >= following.length * 0.9,
        )
        // Outlives this service: the history must be written even though the service ends now.
        CoroutineScope(Dispatchers.IO).launch { runCatching { HikeStore.of(applicationContext).update(following.hikeId) { it.copy(walks = it.walks + walk) } } }
    }

    private fun toggleWarnings() {
        val following = HikeSession.state.value.following ?: return
        val trail = line ?: return
        if (following.warnings) {
            announcer = null
            return publish { it.copy(following = following.copy(warnings = false, junctions = 0, cue = "")) }
        }
        publish { it.copy(following = following.copy(warnings = true, cue = "Reading the junctions…")) }
        if (speech == null) speech = TextToSpeech(applicationContext) { status ->
            speechReady = status == TextToSpeech.SUCCESS && (speech?.setLanguage(Locale.ENGLISH) ?: -1) >= TextToSpeech.LANG_AVAILABLE
        }
        scope.launch {
            val found = runCatching { TrailNetworkSource.of(this@HikeService).junctions(trail) }
            val now = HikeSession.state.value.following?.takeIf { it.warnings && line === trail } ?: return@launch
            found.onSuccess { junctions ->
                announcer = JunctionAnnouncer(junctions)
                publish { it.copy(following = now.copy(junctions = junctions.size, cue = if (junctions.isEmpty()) "No forks to warn about on this trail." else "")) }
            }.onFailure { publish { it.copy(following = now.copy(warnings = false, cue = "Junctions could not be read. Check the connection.")) } }
        }
    }

    override fun onLocationChanged(location: Location) {
        val height = altitude.fuse(location)
        val point = TrackPoint(
            location.latitude, location.longitude, height, location.time,
            location.accuracy.takeIf { location.hasAccuracy() }, location.speed.takeIf { location.hasSpeed() },
        )
        if (point.latitude !in -90.0..90.0 || point.longitude !in -180.0..180.0) return
        val before = HikeSession.state.value
        if (before.recording) recorded(point, before)
        publish { it.copy(position = point) }
        guide(point)
        if (System.currentTimeMillis() - lastNotification > 5_000) {
            lastNotification = System.currentTimeMillis()
            UnifiedNotificationEngine.notify(this, NOTIFICATION, notification())
        }
    }

    private fun recorded(point: TrackPoint, state: HikeSessionState) {
        if ((point.accuracy ?: 0f) > MAX_ACCURACY) return
        if (state.paused && !state.resting) return
        when (val event = autoPause.observe(point)) {
            is AutoPause.Event.Stopped -> return publish { it.copy(paused = true, resting = true) }
            is AutoPause.Event.Departed -> {
                pendingGap = true
                publish { it.copy(paused = false, resting = false) }
                return keep(event.outbound)
            }
            null -> if (state.resting) return
        }
        keep(listOf(point))
    }

    private fun keep(points: List<TrackPoint>) {
        val last = HikeSession.state.value.points.lastOrNull()
        val fresh = points.filter { last?.timeMillis == null || (it.timeMillis ?: 0) > last.timeMillis }
            .mapIndexed { index, point -> if (index == 0 && pendingGap) point.copy(gap = true) else point }
        if (fresh.isEmpty()) return
        pendingGap = false
        runCatching { journal.append(fresh) }.onFailure { say("Storage is full: the recording is only in memory.") }
        fresh.forEach(meter::add)
        publish {
            it.copy(
                points = it.points + fresh, distance = meter.distance, gain = meter.elevation.gain, loss = meter.elevation.loss,
                movingSeconds = meter.movingSeconds, recordedSeconds = meter.recordedSeconds,
            )
        }
    }

    private fun guide(point: TrackPoint) {
        val trail = line ?: return
        val following = HikeSession.state.value.following ?: return
        val match = trail.nearest(point.place, following.along.takeIf { firstAlong != null }) ?: return
        val onTrail = match.away <= TrailLine.FOLLOW_METRES
        if (!onTrail) {
            announcer?.advance(match.along, false)
            if (match.away > OFF_TRAIL && firstAlong != null && !offTrailWarned) {
                offTrailWarned = true
                speak("You have left the trail.")
            }
            return publish { it.copy(following = following.copy(away = match.away)) }
        }
        offTrailWarned = false
        if (firstAlong == null) firstAlong = match.along
        // A jump along the line is a match on another part of it, not ground covered.
        val step = kotlin.math.abs(match.along - following.along)
        if (following.along > 0 && step < 200) covered += step
        val cue = announcer?.advance(match.along, true)?.sentence
        cue?.let(::speak)
        val forward = (announcer?.direction ?: 1) >= 0
        val walkedSeconds = (System.currentTimeMillis() - walkStarted) / 1000.0
        val left = if (forward) trail.secondsLeft(match.along, covered, walkedSeconds)
        else TrailLine(trail.cut(0.0, match.along).asReversed()).let { walkingSeconds(it.length, it.gain, it.loss) }
        publish {
            it.copy(following = following.copy(along = match.along, away = match.away, secondsLeft = left, covered = covered, cue = cue ?: following.cue))
        }
        if (forward && trail.length - match.along < 25 && covered > trail.length * 0.8) {
            speak("You have reached the end of the trail.")
            say("You have reached the end of the trail.")
            stopFollowing()
            settle()
        }
    }

    private fun speak(text: String) {
        if (speechReady) speech?.speak(text, TextToSpeech.QUEUE_ADD, null, "aksara-hike")
    }

    override fun onSensorChanged(event: SensorEvent) = altitude.pressure(event.values[0])
    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
    override fun onProviderDisabled(provider: String) = say("Location is off. The hike continues when it is back.")
    override fun onProviderEnabled(provider: String) = say("")

    private fun say(message: String) = publish { it.copy(message = message) }
    private fun publish(change: (HikeSessionState) -> HikeSessionState) {
        HikeSession.state.value = change(HikeSession.state.value)
    }

    private fun notification() = HikeSession.state.value.let { state ->
        val following = state.following
        val text = listOfNotNull(
            if (state.recording) "${HikeFormat.distance(state.distance)} · ${HikeFormat.duration(state.movingSeconds)}${if (state.paused) " · paused" else ""}" else null,
            following?.let { if (it.away > TrailLine.FOLLOW_METRES) "${HikeFormat.distance(it.away)} from the trail" else "${HikeFormat.distance(it.length - it.along)} left on ${it.name}" },
        ).joinToString(" · ").ifEmpty { "Waiting for GPS" }
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, my.aksara.nativeapp.MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        fun action(name: String, label: String, icon: Int) = UnifiedNotificationEngine.Action(
            icon, label,
            PendingIntent.getService(this, name.hashCode(), Intent(this, HikeService::class.java).setAction(name), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE),
        )
        UnifiedNotificationEngine.build(
            this, CHANNEL, R.drawable.aksara_runtime_status, if (state.recording) "Recording a hike" else "Following a trail", text,
            identity = UnifiedNotificationEngine.Identity.AKSARA, kind = UnifiedNotificationEngine.Kind.NAVIGATION, ongoing = true, open = open,
            actions = listOfNotNull(
                if (!state.recording) null else if (state.paused) action(RESUME, "Resume", R.drawable.aksara_runtime_status) else action(PAUSE, "Pause", R.drawable.aksara_vector_stop),
                if (following == null) null else action(STOP_FOLLOWING, "Stop following", R.drawable.aksara_vector_stop),
            ),
        )
    }

    override fun onDestroy() {
        if (listening) {
            runCatching { getSystemService(LocationManager::class.java).removeUpdates(this) }
            getSystemService(SensorManager::class.java).unregisterListener(this)
        }
        journal.close()
        speech?.shutdown()
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        private const val CHANNEL = "aksara_hikes"
        private const val NOTIFICATION = 33_231
        private const val MAX_ACCURACY = 50f
        private const val OFF_TRAIL = 150.0
        internal const val RECORD = "my.aksara.nativeapp.HIKE_RECORD"
        internal const val CONTINUE = "my.aksara.nativeapp.HIKE_CONTINUE"
        internal const val PAUSE = "my.aksara.nativeapp.HIKE_PAUSE"
        internal const val RESUME = "my.aksara.nativeapp.HIKE_RESUME"
        internal const val FINISH = "my.aksara.nativeapp.HIKE_FINISH"
        internal const val DISCARD = "my.aksara.nativeapp.HIKE_DISCARD"
        internal const val FOLLOW = "my.aksara.nativeapp.HIKE_FOLLOW"
        internal const val STOP_FOLLOWING = "my.aksara.nativeapp.HIKE_STOP_FOLLOWING"
        internal const val WARNINGS = "my.aksara.nativeapp.HIKE_WARNINGS"
        private const val NAME = "name"
        private const val HIKE = "hike"

        fun send(context: Context, action: String, name: String? = null, hike: String? = null) = ContextCompat.startForegroundService(
            context, Intent(context, HikeService::class.java).setAction(action).putExtra(NAME, name).putExtra(HIKE, hike),
        )

        /** Offers an unfinished recording when the screen opens and nothing is running. */
        internal fun recover(context: Context) {
            val state = HikeSession.state.value
            if (!state.recording && !state.recoverable && HikeJournal(context).exists) HikeSession.state.value = state.copy(recoverable = true)
        }
    }
}

/** GPS says how high the place is, the barometer how the height changes: far steadier than GPS alone. */
internal class BarometricAltitude {
    private var pressure: Float? = null
    private var offset: Double? = null

    fun pressure(hectopascals: Float) {
        pressure = pressure?.let { it + (hectopascals - it) * 0.1f } ?: hectopascals
    }

    fun fuse(location: Location): Double? = fuse(location.altitude.takeIf { location.hasAltitude() }, if (location.hasVerticalAccuracy()) location.verticalAccuracyMeters else 15f)

    fun fuse(gps: Double?, accuracy: Float): Double? {
        val barometric = pressure?.let { SensorManager.getAltitude(SensorManager.PRESSURE_STANDARD_ATMOSPHERE, it).toDouble() } ?: return gps
        if (gps != null && accuracy <= 30) {
            // Slowly, so the weather's pressure changes are followed but a GPS jump is not.
            val measured = gps - barometric
            offset = offset?.let { it + (measured - it) * 0.01 } ?: measured
        }
        return offset?.let { barometric + it }
    }
}

internal object HikeFormat {
    fun distance(metres: Double) = if (metres < 1_000) "${metres.toInt()} m" else String.format(Locale.US, "%.1f km", metres / 1_000)
    fun height(metres: Double?) = metres?.let { "${Math.round(it)} m" } ?: "–"
    fun duration(seconds: Double): String {
        val minutes = (seconds / 60).toLong()
        return if (minutes < 60) "$minutes min" else "${minutes / 60} h ${minutes % 60} min"
    }
    fun speed(metres: Double, seconds: Double) = if (seconds < 1) "–" else String.format(Locale.US, "%.1f km/h", metres / seconds * 3.6)
}
