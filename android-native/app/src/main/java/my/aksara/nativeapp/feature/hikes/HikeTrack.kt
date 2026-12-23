package my.aksara.nativeapp.feature.hikes

import kotlin.math.*

// Kotlin port of OpenHikes' recording and route measures (MIT, see THIRD_PARTY_NOTICES.md).

internal data class GeoPoint(val latitude: Double, val longitude: Double)

/** One accepted position. [gap] marks the first one after a pause: the leg to it was not walked. */
internal data class TrackPoint(
    val latitude: Double,
    val longitude: Double,
    val elevation: Double? = null,
    val timeMillis: Long? = null,
    val accuracy: Float? = null,
    val speed: Float? = null,
    val gap: Boolean = false,
) {
    val place get() = GeoPoint(latitude, longitude)
}

internal object Geo {
    private const val EARTH_METRES = 6_371_000.0
    private const val DEGREE_METRES = 111_195.0

    fun distance(a: GeoPoint, b: GeoPoint): Double {
        val dLat = Math.toRadians(b.latitude - a.latitude)
        val dLon = Math.toRadians(b.longitude - a.longitude)
        val h = sin(dLat / 2).pow(2) + cos(Math.toRadians(a.latitude)) * cos(Math.toRadians(b.latitude)) * sin(dLon / 2).pow(2)
        return 2 * EARTH_METRES * asin(sqrt(h.coerceIn(0.0, 1.0)))
    }

    fun bearing(a: GeoPoint, b: GeoPoint): Double {
        val from = Math.toRadians(a.latitude)
        val to = Math.toRadians(b.latitude)
        val dLon = Math.toRadians(b.longitude - a.longitude)
        return (Math.toDegrees(atan2(sin(dLon) * cos(to), cos(from) * sin(to) - sin(from) * cos(to) * cos(dLon))) + 360) % 360
    }

    fun between(a: GeoPoint, b: GeoPoint, fraction: Double) = GeoPoint(
        a.latitude + (b.latitude - a.latitude) * fraction,
        a.longitude + wrap(b.longitude - a.longitude) * fraction,
    )

    /** How far along the segment [a]–[b] the closest point to [p] is (0..1), and its distance from [p]. */
    fun project(p: GeoPoint, a: GeoPoint, b: GeoPoint): Pair<Double, Double> {
        val scale = cos(Math.toRadians(p.latitude)).coerceAtLeast(0.01)
        val ax = wrap(a.longitude - p.longitude) * scale
        val ay = a.latitude - p.latitude
        val dx = wrap(b.longitude - a.longitude) * scale
        val dy = b.latitude - a.latitude
        val length = dx * dx + dy * dy
        val t = if (length == 0.0) 0.0 else (-(ax * dx + ay * dy) / length).coerceIn(0.0, 1.0)
        return t to hypot(ax + dx * t, ay + dy * t) * DEGREE_METRES
    }

    /** [bearing] seen from [heading]: negative to the left, positive to the right. */
    fun relative(bearing: Double, heading: Double): Double {
        val delta = (bearing - heading) % 360
        return if (delta < -180) delta + 360 else if (delta >= 180) delta - 360 else delta
    }

    private fun wrap(degrees: Double) = when {
        degrees > 180 -> degrees - 360
        degrees < -180 -> degrees + 360
        else -> degrees
    }
}

/** Gain and loss, counted only when a climb or descent turns round by at least [threshold] metres. */
internal class ElevationMeter(private val threshold: Double = 3.0) {
    var minimum: Double? = null; private set
    var maximum: Double? = null; private set
    private var committedGain = 0.0
    private var committedLoss = 0.0
    private var anchor: Double? = null
    private var extreme: Double? = null

    fun record(value: Double?) {
        if (value == null || !value.isFinite()) return
        minimum = min(minimum ?: value, value)
        maximum = max(maximum ?: value, value)
        val start = anchor
        val peak = extreme
        if (start == null || peak == null) {
            anchor = value
            extreme = value
        } else if (peak >= start) {
            if (value > peak) extreme = value
            else if (peak - value >= threshold) { committedGain += peak - start; anchor = peak; extreme = value }
        } else {
            if (value < peak) extreme = value
            else if (value - peak >= threshold) { committedLoss += start - peak; anchor = peak; extreme = value }
        }
    }

    /** A pause: the height between its two ends was not climbed on foot. */
    fun endRun() {
        committedGain = gain
        committedLoss = loss
        anchor = null
        extreme = null
    }

    val gain get() = committedGain + ((extreme ?: 0.0) - (anchor ?: 0.0)).coerceAtLeast(0.0)
    val loss get() = committedLoss + ((anchor ?: 0.0) - (extreme ?: 0.0)).coerceAtLeast(0.0)
}

/** The Swiss hiking formula: 4 km/h on the flat, 300 m/h up, 500 m/h down, the smaller half counted once. */
internal fun walkingSeconds(distanceMetres: Double, gain: Double, loss: Double): Double {
    fun clean(value: Double) = if (value.isFinite()) value.coerceAtLeast(0.0) else 0.0
    val flat = clean(distanceMetres) / 4_000
    val steep = clean(gain) / 300 + clean(loss) / 500
    return (max(flat, steep) + min(flat, steep) / 2) * 3_600
}

/** Live figures of a recording. Distance that turns out to be GPS drift while standing still is taken back. */
internal class TrackMeter {
    var distance = 0.0; private set
    var recordedSeconds = 0.0; private set
    var movingSeconds = 0.0; private set
    val elevation = ElevationMeter()
    private var previous: TrackPoint? = null
    private var windowStart: TrackPoint? = null
    private var windowDistance = 0.0
    private var windowSeconds = 0.0
    private var restingAt: TrackPoint? = null
    val isResting get() = restingAt != null

    fun add(point: TrackPoint) {
        val last = previous
        previous = point
        if (last == null || point.gap) {
            if (point.gap) elevation.endRun()
            elevation.record(point.elevation)
            restart(point)
            return
        }
        elevation.record(point.elevation)
        val seconds = seconds(last, point)
        recordedSeconds += seconds
        restingAt?.let { rest ->
            val moved = Geo.distance(rest.place, point.place)
            if (moved > RESUME_METRES) {
                distance += moved
                movingSeconds += seconds
                restart(point)
            }
            return
        }
        val leg = Geo.distance(last.place, point.place)
        distance += leg
        movingSeconds += seconds
        windowDistance += leg
        windowSeconds += seconds
        val start = windowStart ?: return restart(point)
        if (seconds(start, point) < REST_SECONDS) return
        if (Geo.distance(start.place, point.place) >= REST_METRES) return restart(point)
        distance = (distance - windowDistance).coerceAtLeast(0.0)
        movingSeconds = (movingSeconds - windowSeconds).coerceAtLeast(0.0)
        windowDistance = 0.0
        windowSeconds = 0.0
        restingAt = start
    }

    private fun restart(point: TrackPoint) {
        windowStart = point
        windowDistance = 0.0
        windowSeconds = 0.0
        restingAt = null
    }

    private fun seconds(a: TrackPoint, b: TrackPoint) =
        (((b.timeMillis ?: 0) - (a.timeMillis ?: 0)) / 1000.0).coerceAtLeast(0.0)

    companion object {
        const val REST_SECONDS = 30.0
        const val REST_METRES = 15.0
        const val RESUME_METRES = 20.0

        fun of(points: List<TrackPoint>) = TrackMeter().apply { points.forEach(::add) }
    }
}

/** Pauses a recording after five minutes in one place, and resumes it from where the hiker set off again. */
internal class AutoPause {
    sealed interface Event {
        data class Stopped(val sinceMillis: Long) : Event
        data class Departed(val outbound: List<TrackPoint>) : Event
    }

    private var anchor: TrackPoint? = null
    private var stop: TrackPoint? = null
    private var outbound = emptyList<TrackPoint>()
    val isStopped get() = stop != null

    fun reset() {
        anchor = null
        stop = null
        outbound = emptyList()
    }

    /** Recovers the state of a recording that was paused when the process ended. */
    fun resumeStop(at: TrackPoint) {
        reset()
        stop = at
    }

    fun observe(point: TrackPoint): Event? {
        val accuracy = point.accuracy ?: 0f
        val placed = accuracy <= MAX_ACCURACY
        stop?.let { place -> return if (placed) leave(place, point) else null }
        val from = anchor
        if (from == null) {
            if (placed) anchor = point
            return null
        }
        val climbed = from.elevation != null && point.elevation != null && abs(point.elevation - from.elevation) > STOP_HEIGHT
        if (outside(point, from) || placed && climbed) {
            anchor = point.takeIf { placed }
            return null
        }
        if (!placed || time(point) - time(from) < STOP_MILLIS) return null
        stop = from
        outbound = emptyList()
        return Event.Stopped(time(from))
    }

    private fun leave(place: TrackPoint, point: TrackPoint): Event? {
        if ((point.speed ?: 0f) > ON_FOOT_SPEED) {
            // Carried by a vehicle: the stop moves along, and nothing of the ride is recorded.
            if (outside(point, place)) stop = point
            outbound = emptyList()
            return null
        }
        val last = outbound.lastOrNull()
        val farther = last != null && Geo.distance(place.place, point.place) > Geo.distance(place.place, last.place)
        outbound = if (farther && time(point) - time(last!!) <= DEPARTURE_GAP_MILLIS) (outbound + point).takeLast(16) else listOf(point)
        if (!outside(point, place)) return null
        return Event.Departed(outbound).also { reset() }
    }

    private fun outside(point: TrackPoint, place: TrackPoint) =
        Geo.distance(place.place, point.place) > STOP_RADIUS + (point.accuracy ?: 0f)

    private fun time(point: TrackPoint) = point.timeMillis ?: 0

    private companion object {
        const val STOP_MILLIS = 5 * 60_000L
        const val DEPARTURE_GAP_MILLIS = 60_000L
        const val STOP_RADIUS = 30.0
        const val STOP_HEIGHT = 10.0
        const val MAX_ACCURACY = 50f
        const val ON_FOOT_SPEED = 8f
    }
}

/** A line with its distances, for the profile, progress along it and directions at junctions. */
internal class TrailLine(val points: List<TrackPoint>) {
    val distances = DoubleArray(points.size)

    init {
        for (i in 1 until points.size)
            distances[i] = distances[i - 1] + if (points[i].gap) 0.0 else Geo.distance(points[i - 1].place, points[i].place)
    }

    val length get() = distances.lastOrNull() ?: 0.0
    private val meter by lazy { ElevationMeter().also { m -> points.forEach { if (it.gap) m.endRun(); m.record(it.elevation) } } }
    val gain get() = meter.gain
    val loss get() = meter.loss
    val lowest get() = meter.minimum
    val highest get() = meter.maximum

    private fun leg(along: Double): Int {
        val found = distances.binarySearch(along)
        return (if (found >= 0) found else -found - 2).coerceIn(0, (points.size - 2).coerceAtLeast(0))
    }

    fun at(along: Double): TrackPoint? {
        if (points.size < 2) return points.firstOrNull()
        val i = leg(along.coerceIn(0.0, length))
        val span = distances[i + 1] - distances[i]
        val t = if (span > 0) ((along - distances[i]) / span).coerceIn(0.0, 1.0) else 0.0
        val a = points[i]
        val b = points[i + 1]
        val place = Geo.between(a.place, b.place, t)
        val height = if (a.elevation != null && b.elevation != null) a.elevation + (b.elevation - a.elevation) * t else a.elevation
        return TrackPoint(place.latitude, place.longitude, height)
    }

    data class Match(val along: Double, val away: Double)

    /** The closest place on the line. Where it passes the same ground twice, the one nearer [last] wins. */
    fun nearest(place: GeoPoint, last: Double? = null): Match? {
        if (points.size < 2) return null
        var best: Match? = null
        var bestScore = Double.POSITIVE_INFINITY
        for (i in 0 until points.size - 1) {
            if (points[i + 1].gap) continue
            val (t, away) = Geo.project(place, points[i].place, points[i + 1].place)
            val along = distances[i] + (distances[i + 1] - distances[i]) * t
            val score = away + if (last == null) 0.0 else min(abs(along - last) * 0.02, 40.0)
            if (score < bestScore) { bestScore = score; best = Match(along, away) }
        }
        return best
    }

    /** The part between two distances, as its own line. */
    fun cut(from: Double, to: Double): List<TrackPoint> {
        if (points.size < 2 || to <= from) return emptyList()
        val inside = points.indices.filter { distances[it] > from && distances[it] < to }.map { points[it] }
        return listOfNotNull(at(from)) + inside + listOfNotNull(at(to))
    }

    /** Walking time still ahead at the hiker's own pace, once there is enough of it to know. */
    fun secondsLeft(along: Double, walked: Double = 0.0, walkedSeconds: Double = 0.0): Double {
        val rest = TrailLine(cut(along, length))
        val planned = walkingSeconds(rest.length, rest.gain, rest.loss)
        if (walked < 1_000 || walkedSeconds < 600) return planned
        val done = TrailLine(cut((along - walked).coerceAtLeast(0.0), along))
        val expected = walkingSeconds(done.length, done.gain, done.loss)
        return if (expected > 0) planned * (walkedSeconds / expected).coerceIn(0.5, 2.5) else planned
    }

    companion object {
        /** Farther than this from the line, the hiker is off the trail. */
        const val FOLLOW_METRES = 75.0
    }
}
