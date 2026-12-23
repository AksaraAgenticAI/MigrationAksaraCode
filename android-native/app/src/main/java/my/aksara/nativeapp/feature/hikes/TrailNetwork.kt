package my.aksara.nativeapp.feature.hikes

import java.util.PriorityQueue
import kotlin.math.*
import org.json.JSONArray
import org.json.JSONObject

// Kotlin port of OpenHikes' trail graph, routing and junction advice (MIT, see THIRD_PARTY_NOTICES.md).

internal enum class Turn(val words: String) {
    KeepLeft("Keep left"), KeepRight("Keep right"), Straight("Go straight on"),
    Left("Turn left"), Right("Turn right"), SharpLeft("Turn sharply left"), SharpRight("Turn sharply right"),
}

internal data class Junction(val along: Double, val towardsEnd: Turn?, val towardsStart: Turn?)

internal data class TrailWay(
    val nodes: LongArray,
    val highway: String,
    val surface: String?,
    val difficulty: String?,
    val name: String?,
) {
    val isTrail get() = highway in TRAILS
    val cost get() = CONNECTORS[highway] ?: 1.0

    companion object {
        val TRAILS = setOf("path", "footway", "track", "bridleway", "steps", "cycleway", "via_ferrata")
        val CONNECTORS = mapOf(
            "pedestrian" to 1.0, "living_street" to 1.2, "service" to 1.2, "residential" to 1.5, "unclassified" to 1.5,
            "road" to 1.5, "tertiary" to 2.0, "tertiary_link" to 2.0, "secondary" to 3.0, "secondary_link" to 3.0,
            "primary" to 4.0, "primary_link" to 4.0,
        )
        val HIGHWAYS = TRAILS + CONNECTORS.keys
    }
}

internal data class Bounds(val south: Double, val west: Double, val north: Double, val east: Double) {
    /** [metres] more on every side. */
    fun grown(metres: Double): Bounds {
        val lat = metres / 111_195
        val lon = lat / cos(Math.toRadians((south + north) / 2)).coerceAtLeast(0.01)
        return Bounds((south - lat).coerceAtLeast(-90.0), (west - lon).coerceAtLeast(-180.0), (north + lat).coerceAtMost(90.0), (east + lon).coerceAtMost(180.0))
    }

    val widthMetres get() = Geo.distance(GeoPoint((south + north) / 2, west), GeoPoint((south + north) / 2, east))
    val heightMetres get() = Geo.distance(GeoPoint(south, west), GeoPoint(north, west))
    operator fun contains(other: Bounds) = other.south >= south && other.north <= north && other.west >= west && other.east <= east

    companion object {
        fun of(points: Collection<GeoPoint>) = Bounds(
            points.minOf { it.latitude }, points.minOf { it.longitude }, points.maxOf { it.latitude }, points.maxOf { it.longitude },
        )
    }
}

/** The paths OpenStreetMap has mapped in one area. */
internal class TrailNetwork(val nodes: Map<Long, GeoPoint>, val ways: List<TrailWay>) {
    private class Edge(val to: Long, val metres: Double, val way: TrailWay)

    private val edges = HashMap<Long, MutableList<Edge>>()
    private val cells = HashMap<Long, MutableList<Triple<Long, Long, TrailWay>>>()

    init {
        for (way in ways) for (i in 1 until way.nodes.size) {
            val a = way.nodes[i - 1]
            val b = way.nodes[i]
            val from = nodes[a] ?: continue
            val to = nodes[b] ?: continue
            if (a == b) continue
            val metres = Geo.distance(from, to)
            edges.getOrPut(a) { mutableListOf() } += Edge(b, metres, way)
            edges.getOrPut(b) { mutableListOf() } += Edge(a, metres, way)
            for (row in cell(min(from.latitude, to.latitude))..cell(max(from.latitude, to.latitude)))
                for (column in cell(min(from.longitude, to.longitude))..cell(max(from.longitude, to.longitude)))
                    cells.getOrPut(key(row, column)) { mutableListOf() } += Triple(a, b, way)
        }
    }

    private data class Snap(val a: Long, val b: Long, val place: GeoPoint, val away: Double, val cost: Double)

    private fun snap(place: GeoPoint, reach: Double): Snap? {
        var best: Snap? = null
        val rows = ceil(reach / (CELL * 111_195)).toInt()
        val columns = ceil(rows / cos(Math.toRadians(place.latitude)).coerceAtLeast(0.05)).toInt()
        for (row in cell(place.latitude) - rows..cell(place.latitude) + rows)
            for (column in cell(place.longitude) - columns..cell(place.longitude) + columns)
                for ((a, b, way) in cells[key(row, column)].orEmpty()) {
                    val from = nodes.getValue(a)
                    val to = nodes.getValue(b)
                    val (t, away) = Geo.project(place, from, to)
                    if (away <= reach && away < (best?.away ?: Double.POSITIVE_INFINITY)) best = Snap(a, b, Geo.between(from, to, t), away, way.cost)
                }
        return best
    }

    /** The cheapest walk between two places, preferring trails to roads. Null when the mapped paths don't join them. */
    fun route(from: GeoPoint, to: GeoPoint, reach: Double = 120.0): List<GeoPoint>? {
        val start = snap(from, reach) ?: return null
        val end = snap(to, reach) ?: return null
        val cost = HashMap<Long, Double>()
        val previous = HashMap<Long, Long>()
        val open = PriorityQueue<Triple<Long, Double, Double>>(compareBy { it.second })
        fun offer(node: Long, value: Double, by: Long?) {
            if (value >= (cost[node] ?: Double.POSITIVE_INFINITY)) return
            cost[node] = value
            if (by == null) previous.remove(node) else previous[node] = by
            open += Triple(node, value + Geo.distance(nodes.getValue(node), end.place), value)
        }
        for (node in listOf(start.a, start.b)) offer(node, Geo.distance(start.place, nodes.getValue(node)) * start.cost, null)
        var bestEnd: Long? = null
        // Both on one stretch: walk along it, unless the way round by trail is cheaper.
        val along = setOf(start.a, start.b) == setOf(end.a, end.b)
        var bestCost = if (along) Geo.distance(start.place, end.place) * start.cost else Double.POSITIVE_INFINITY
        while (true) {
            val (node, estimate, at) = open.poll() ?: break
            if (estimate >= bestCost) break
            if (at > cost.getValue(node)) continue
            if (node == end.a || node == end.b) {
                val total = at + Geo.distance(nodes.getValue(node), end.place) * end.cost
                if (total < bestCost) { bestCost = total; bestEnd = node }
            }
            for (edge in edges[node].orEmpty()) offer(edge.to, at + edge.metres * edge.way.cost, node)
        }
        var at = bestEnd ?: return if (along) listOf(start.place, end.place) else null
        val path = mutableListOf(end.place, nodes.getValue(at))
        while (true) {
            at = previous[at] ?: break
            path += nodes.getValue(at)
        }
        path += start.place
        return path.asReversed().fold(mutableListOf()) { line, point -> if (line.lastOrNull() != point) line += point; line }
    }

    /** Forks along [line] where another trail competes with the right one. */
    fun junctions(line: TrailLine): List<Junction> {
        if (line.points.size < 2) return emptyList()
        val trail = HashMap<Long, MutableSet<Long>>()
        for ((node, around) in edges) for (edge in around) if (edge.way.isTrail) trail.getOrPut(node) { sortedSetOf() } += edge.to
        val forks = trail.filterValues { it.size >= 3 }.keys
        val hits = HashMap<Long, MutableList<TrailLine.Match>>()
        val filed = forks.groupBy { key(cell(nodes.getValue(it).latitude), cell(nodes.getValue(it).longitude)) }
        for (i in 0 until line.points.size - 1) {
            if (line.points[i + 1].gap) continue
            val a = line.points[i].place
            val b = line.points[i + 1].place
            val area = Bounds.of(listOf(a, b)).grown(NODE_REACH)
            for (row in cell(area.south)..cell(area.north)) for (column in cell(area.west)..cell(area.east))
                for (node in filed[key(row, column)].orEmpty()) {
                    val (t, away) = Geo.project(nodes.getValue(node), a, b)
                    if (away <= NODE_REACH)
                        hits.getOrPut(node) { mutableListOf() } += TrailLine.Match(line.distances[i] + (line.distances[i + 1] - line.distances[i]) * t, away)
                }
        }
        val found = mutableListOf<Junction>()
        for ((node, matches) in hits) {
            val passes = mutableListOf<TrailLine.Match>()
            var last = Double.NEGATIVE_INFINITY
            for (match in matches.sortedBy { it.along }) {
                if (match.along - last > PASS_MERGE) passes += match
                else if (match.away < passes.last().away) passes[passes.lastIndex] = match
                last = match.along
            }
            passes.mapNotNullTo(found) { junction(node, it.along, line, trail) }
        }
        return found.sortedBy { it.along }.take(500)
    }

    private fun junction(id: Long, along: Double, line: TrailLine, trail: Map<Long, Set<Long>>): Junction? {
        if (along < ARM || along > line.length - ARM) return null
        val node = nodes.getValue(id)
        val into = Geo.bearing(line.at(along - ARM)!!.place, node)
        val out = Geo.bearing(node, line.at(along + ARM)!!.place)
        val ways = trail.getValue(id).mapNotNull { arm(id, it, trail) }
        fun closest(wanted: Double) = ways.indices.minByOrNull { abs(Geo.relative(ways[it], wanted)) }?.takeIf { abs(Geo.relative(ways[it], wanted)) <= 45 }
        val arrival = closest(into + 180) ?: return null
        val exit = closest(out) ?: return null
        if (arrival == exit) return null
        val others = ways.filterIndexed { index, _ -> index != arrival && index != exit }
        if (others.isEmpty()) return null
        val end = turn(into, ways[exit], others)
        val start = turn(out + 180, ways[arrival], others)
        return if (end == null && start == null) null else Junction(along, end, start)
    }

    /** The bearing of one way about 25 m out from the fork, where it has settled into its own direction. */
    private fun arm(from: Long, first: Long, trail: Map<Long, Set<Long>>): Double? {
        val origin = nodes.getValue(from)
        var previous = from
        var node = first
        var walked = Geo.distance(origin, nodes.getValue(node))
        while (walked < ARM) {
            val next = trail[node].orEmpty().filter { it != previous }.singleOrNull() ?: break
            if (next == from) break
            walked += Geo.distance(nodes.getValue(node), nodes.getValue(next))
            previous = node
            node = next
        }
        return if (walked < 4) null else Geo.bearing(origin, nodes.getValue(node))
    }

    /** Metres of [line] on each surface and each Swiss Alpine Club grade; what no mapped path is near stays out. */
    fun breakdown(line: TrailLine): Pair<Map<String, Double>, Map<String, Double>> {
        val byPair = HashMap<Pair<Long, Long>, TrailWay>()
        for (way in ways) for (i in 1 until way.nodes.size) byPair[way.nodes[i - 1] to way.nodes[i]] = way
        val surface = sortedMapOf<String, Double>()
        val difficulty = sortedMapOf<String, Double>()
        val step = max(20.0, line.length / 2_000)
        var along = step / 2
        while (along < line.length) {
            snap(line.at(along)!!.place, 20.0)?.let { byPair[it.a to it.b] }?.let { way ->
                way.surface?.let { surface.merge(it, step, Double::plus) }
                way.difficulty?.let { difficulty.merge(it, step, Double::plus) }
            }
            along += step
        }
        return surface to difficulty
    }

    companion object {
        private const val CELL = 0.0005
        private const val NODE_REACH = 15.0
        private const val ARM = 25.0
        private const val PASS_MERGE = 30.0

        private fun cell(degrees: Double) = floor(degrees / CELL).toInt()
        private fun key(row: Int, column: Int) = row.toLong() shl 32 xor (column.toLong() and 0xffffffffL)

        /** Null when the right way is the obvious one. */
        fun turn(heading: Double, exit: Double, others: List<Double>): Turn? {
            val turn = Geo.relative(exit, heading)
            val alternatives = others.map { Geo.relative(it, heading) }
            if (abs(turn) <= 30 && alternatives.all { abs(it) >= 60 }) return null
            val ahead = (alternatives + turn).filter { abs(it) <= 75 }
            if (abs(turn) <= 75 && ahead.size > 1) return when (turn) {
                ahead.min() -> Turn.KeepLeft
                ahead.max() -> Turn.KeepRight
                else -> Turn.Straight
            }
            return when {
                abs(turn) <= 30 -> Turn.Straight
                abs(turn) <= 120 -> if (turn < 0) Turn.Left else Turn.Right
                else -> if (turn < 0) Turn.SharpLeft else Turn.SharpRight
            }
        }

        fun query(area: Bounds, seconds: Int = 25) =
            "[out:json][timeout:$seconds];way[\"highway\"~\"^(${TrailWay.HIGHWAYS.sorted().joinToString("|")})$\"]" +
                "(${area.south},${area.west},${area.north},${area.east})->.ways;node(w.ways)->.wayNodes;(.ways;.wayNodes;);out body;"

        /** A server that gave up part way says so in "remark" and must not pass for an empty area. */
        fun requireComplete(root: JSONObject) {
            val remark = root.optString("remark")
            check(!remark.contains("error", true) && !remark.contains("timed out", true)) { "The map service is busy. Try again in a minute." }
        }

        /** Reads Overpass JSON. */
        fun parse(json: String): TrailNetwork {
            val root = JSONObject(json)
            requireComplete(root)
            val nodes = HashMap<Long, GeoPoint>()
            val ways = mutableListOf<TrailWay>()
            val elements = root.optJSONArray("elements") ?: JSONArray()
            for (i in 0 until elements.length()) {
                val element = elements.getJSONObject(i)
                when (element.optString("type")) {
                    "node" -> nodes[element.getLong("id")] = GeoPoint(element.getDouble("lat"), element.getDouble("lon"))
                    "way" -> {
                        val tags = element.optJSONObject("tags") ?: continue
                        val list = element.optJSONArray("nodes") ?: continue
                        if (tags.optString("access") in setOf("no", "private") && tags.optString("foot") !in setOf("yes", "designated", "permissive")) continue
                        fun tag(name: String) = tags.optString(name).ifBlank { null }
                        ways += TrailWay(LongArray(list.length()) { list.getLong(it) }, tags.optString("highway"), tag("surface"), tag("sac_scale"), tag("name"))
                    }
                }
            }
            return TrailNetwork(nodes, ways)
        }
    }
}

/** Says each junction twice: once from about 150 m, once when the hiker is there. */
internal class JunctionAnnouncer(private val junctions: List<Junction>) {
    data class Cue(val turn: Turn, val metresAhead: Int?) {
        val sentence get() = if (metresAhead == null) "${turn.words} now." else "In $metresAhead metres, ${turn.words.replaceFirstChar(Char::lowercase)}."
    }

    private val said = HashMap<Int, Int>()
    private var last: Double? = null
    private var turnedAt: Double? = null
    /** 1 towards the end of the line, -1 back to its start, 0 until the hiker has moved far enough to tell. */
    var direction = 0; private set

    fun advance(along: Double, onTrail: Boolean): Cue? {
        if (!onTrail) {
            last = null
            return null
        }
        follow(along)
        if (direction == 0) return null
        val next = junctions.withIndex()
            .filter { (_, junction) -> (if (direction > 0) junction.towardsEnd else junction.towardsStart) != null }
            .map { (index, junction) -> Triple(index, (junction.along - along) * direction, junction) }
        // Well past a junction, a later pass is announced again.
        next.filter { abs(it.second) > FORGET }.forEach { said.remove(it.first) }
        // One junction at a time: the next is not spoken of until this one is reached.
        val (index, ahead, junction) = next.filter { it.second > 0 }.minByOrNull { it.second } ?: return null
        if (said[index] == 2) return null
        val turn = (if (direction > 0) junction.towardsEnd else junction.towardsStart)!!
        return when {
            ahead <= IMMINENT -> { said[index] = 2; Cue(turn, null) }
            ahead <= EARLY && index !in said -> { said[index] = 1; Cue(turn, ((ahead / 10).roundToInt() * 10).coerceAtLeast(10)) }
            else -> null
        }
    }

    private fun follow(along: Double) {
        val from = last
        if (from == null) {
            last = along
            turnedAt = along
            return
        }
        last = along
        val pivot = turnedAt ?: along
        val moved = along - pivot
        if (direction != 0 && moved * direction > 0) turnedAt = along
        else if (abs(moved) >= if (direction == 0) 10.0 else TURN_BACK) {
            direction = if (moved > 0) 1 else -1
            turnedAt = along
            said.clear()
        }
    }

    private companion object {
        const val EARLY = 150.0
        const val IMMINENT = 30.0
        const val FORGET = 200.0
        const val TURN_BACK = 40.0
    }
}
