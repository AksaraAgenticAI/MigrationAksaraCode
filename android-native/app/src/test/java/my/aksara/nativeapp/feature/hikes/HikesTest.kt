package my.aksara.nativeapp.feature.hikes

import java.io.ByteArrayOutputStream
import org.junit.Assert.*
import org.junit.Test
import org.kxml2.io.KXmlParser

class HikesTest {
    /** Metres north and east of a fixed place. */
    private fun at(north: Double, east: Double = 0.0) = GeoPoint(46.0 + north / 111_195, 8.0 + east / (111_195 * Math.cos(Math.toRadians(46.0))))
    private fun point(north: Double, east: Double = 0.0, height: Double? = null, second: Long? = null) =
        at(north, east).let { TrackPoint(it.latitude, it.longitude, height, second?.let { s -> 1_000_000 + s * 1000 }) }

    @Test fun distancesClimbAndGapsAreMeasured() {
        val line = TrailLine(listOf(point(0.0, height = 100.0), point(500.0, height = 150.0), point(1_000.0, height = 120.0), point(5_000.0, height = 120.0).copy(gap = true), point(5_100.0, height = 120.0)))
        assertEquals(1_100.0, line.length, 2.0)
        assertEquals(50.0, line.gain, .1)
        assertEquals(30.0, line.loss, .1)
        assertEquals(125.0, line.at(250.0)!!.elevation!!, .5)
    }

    @Test fun smallHeightNoiseIsNotClimbed() {
        val line = TrailLine(List(200) { point(it * 5.0, height = 100.0 + it % 2) })
        assertTrue(line.gain < 3.0) // 100 rises of one metre must not add up to 100 metres.
    }

    @Test fun walkingTimeGrowsWithClimb() {
        val flat = walkingSeconds(4_000.0, 0.0, 0.0)
        assertTrue(flat in 2_400.0..4_500.0)
        assertTrue(walkingSeconds(4_000.0, 600.0, 0.0) > flat)
    }

    @Test fun restingDoesNotCountAsMoving() {
        val meter = TrackMeter()
        for (s in 0L..100L) meter.add(point(s * 1.2, second = s))
        for (s in 101L..700L step 5) meter.add(point(120.0 + (s % 3), second = s))
        assertEquals(700.0, meter.recordedSeconds, 6.0)
        assertTrue("${meter.movingSeconds}", meter.movingSeconds < 180)
        assertEquals(120.0, meter.distance, 15.0)
    }

    @Test fun recordingPausesAndResumesByItself() {
        val pause = AutoPause()
        var stopped = false
        for (s in 0L..320L step 5) if (pause.observe(point(0.0, second = s)) is AutoPause.Event.Stopped) stopped = true
        assertTrue(stopped && pause.isStopped)
        val left = (1..12).firstNotNullOf { pause.observe(point(it * 6.0, second = 330L + it * 4)) }
        val outbound = (left as AutoPause.Event.Departed).outbound
        assertTrue(outbound.size > 1)
        assertFalse(pause.isStopped)
    }

    @Test fun gpxKeepsSegmentsPlacesAndText() {
        val points = listOf(point(0.0, height = 10.0, second = 0), point(50.0, height = 12.5, second = 30), point(90.0, second = 90).copy(gap = true), point(120.0, second = 120))
        val places = listOf(HikePlace("Hut <1> & \"spring\"", 46.1, 8.1, "alpine_hut", "Closed in winter", 1_900.0))
        val out = ByteArrayOutputStream().also { HikeGpx.write(it, "Ridge & lake", points, places) }
        val file = HikeGpx.read(out.toByteArray().inputStream(), KXmlParser())
        assertEquals("Ridge & lake", file.tracks.single().name)
        assertEquals(listOf(false, false, true, false), file.tracks.single().points.map { it.gap })
        assertEquals(points.map { it.timeMillis }, file.tracks.single().points.map { it.timeMillis })
        assertEquals(12.5, file.tracks.single().points[1].elevation!!, .01)
        assertEquals(places, file.places)
    }

    @Test fun gpxRoutesAndSeveralTracksAreRead() {
        val text = """<?xml version="1.0"?><gpx xmlns="http://www.topografix.com/GPX/1/1"><rte><name>R</name><rtept lat="1" lon="2"/><rtept lat="1.1" lon="2"/></rte>
            <trk><trkseg><trkpt lat="95" lon="2"/><trkpt lat="1" lon="2"/><trkpt lat="1.2" lon="2"/></trkseg></trk></gpx>"""
        val file = HikeGpx.read(text.byteInputStream(), KXmlParser())
        assertEquals(listOf("R", null), file.tracks.map { it.name })
        assertEquals(2, file.tracks[1].points.size)
        assertThrows(IllegalArgumentException::class.java) { HikeGpx.read("<html/>".byteInputStream(), KXmlParser()) }
    }

    @Test fun trackFileSurvivesACutLine() {
        val full = point(3.0, 4.0, 12.25, 7).copy(accuracy = 4.5f, speed = 1.25f, gap = true)
        val read = TrackFile.parse(TrackFile.line(full).trim())!!
        assertEquals(full.timeMillis, read.timeMillis)
        assertEquals(full.latitude, read.latitude, 1e-6)
        assertTrue(read.gap)
        assertNull(TrackFile.parse(TrackFile.line(full).take(30)))
    }

    private fun network(vararg ways: Pair<String, List<Pair<Long, GeoPoint>>>) =
        TrailNetwork(ways.flatMap { it.second }.toMap(), ways.map { (kind, nodes) -> TrailWay(nodes.map { it.first }.toLongArray(), kind, "gravel", "hiking", null) })

    @Test fun routesPreferTrailsOverRoads() {
        val a = 1L to at(0.0); val b = 2L to at(1_000.0)
        val found = network("primary" to listOf(a, b), "path" to listOf(a, 3L to at(500.0, 400.0), b)).route(at(0.0), at(1_000.0))!!
        assertEquals(3, found.size)
        assertEquals(2, network("primary" to listOf(a, b)).route(at(0.0), at(1_000.0))!!.size)
        assertTrue(network("primary" to listOf(a, b)).route(at(0.0), at(5_000.0)) == null)
    }

    @Test fun routesStartBetweenNodes() {
        val found = network("path" to listOf(1L to at(0.0), 2L to at(1_000.0), 3L to at(1_000.0, 1_000.0))).route(at(400.0, 10.0), at(1_000.0, 500.0))!!
        val length = found.zipWithNext().sumOf { (p, q) -> Geo.distance(p, q) }
        assertEquals(1_100.0, length, 5.0)
    }

    @Test fun forksAreFoundInBothDirections() {
        val fork = 2L to at(500.0)
        val paths = network("path" to listOf(1L to at(0.0), fork, 3L to at(1_000.0, 300.0)), "path" to listOf(fork, 4L to at(1_000.0, -300.0)))
        val line = TrailLine(listOf(point(0.0), point(500.0), point(1_000.0, 300.0)))
        val junction = paths.junctions(line).single()
        assertEquals(500.0, junction.along, 1.0)
        assertEquals(Turn.KeepRight, junction.towardsEnd)
        assertEquals(mapOf("gravel" to line.length), paths.breakdown(line).first.mapValues { (_, metres) -> if (Math.abs(metres - line.length) < 30) line.length else metres })
    }

    private fun walk(announcer: JunctionAnnouncer, places: Iterable<Int>) = places.mapNotNull { p -> announcer.advance(p.toDouble(), true)?.let { p to it.metresAhead } }
    private fun fork(along: Double) = Junction(along, Turn.Left, Turn.Right)

    @Test fun eachForkIsAnnouncedTwice() {
        assertEquals(listOf(850 to 150, 970 to null), walk(JunctionAnnouncer(listOf(fork(1_000.0))), 700..1_100 step 10))
    }

    @Test fun aCloseForkWaitsForTheFirst() {
        val cues = walk(JunctionAnnouncer(listOf(fork(1_000.0), fork(1_025.0))), 700..1_100 step 5)
        assertEquals(listOf(850, 970, 1_000), cues.map { it.first })
    }

    @Test fun aStrayFixBackDoesNotTurnTheHikerRound() {
        val announcer = JunctionAnnouncer(listOf(fork(1_000.0)))
        walk(announcer, listOf(700, 720, 740, 728, 745))
        assertEquals(1, announcer.direction)
        walk(announcer, listOf(700, 680))
        assertEquals(-1, announcer.direction)
    }

    @Test fun overpassAnswersAreReadAndBrokenOnesRefused() {
        val json = """{"elements":[{"type":"node","id":1,"lat":46.0,"lon":8.0},{"type":"node","id":2,"lat":46.01,"lon":8.0},
            {"type":"way","id":9,"nodes":[1,2],"tags":{"highway":"path","sac_scale":"hiking"}},{"type":"way","id":8,"nodes":[1,2],"tags":{"highway":"track","access":"private"}}]}"""
        assertEquals("hiking", TrailNetwork.parse(json).ways.single().difficulty)
        assertThrows(IllegalStateException::class.java) { TrailNetwork.parse("""{"elements":[],"remark":"runtime error: Query timed out"}""") }
    }

    @Test fun waymarkedMembersAreJoinedWhicheverWayTheyRun() {
        val a = at(0.0); val b = at(100.0); val c = at(200.0); val d = at(900.0); val e = at(1_000.0)
        assertEquals(listOf(listOf(a, b, c), listOf(d, e)), TrailNetworkSource.join(listOf(listOf(b, a), listOf(b, c), listOf(d, e))))
    }

    @Test fun reversingAndCuttingKeepGaps() {
        val points = listOf(point(0.0, second = 0), point(100.0, second = 60), point(300.0, second = 200).copy(gap = true), point(400.0, second = 260))
        val back = TrackEdit.reversed(points)
        assertEquals(listOf(false, false, true, false), back.map { it.gap })
        assertTrue(back.all { it.timeMillis == null })
        assertEquals(TrailLine(points).length, TrailLine(back).length, .01)
        val tail = TrailLine(points).cutKeepingTimes(150.0, 1_000.0)
        assertEquals(listOf(points[3].timeMillis), tail.map { it.timeMillis })
    }

    @Test fun onlyWalkedHikesCountTowardsTotals() {
        fun hike(source: HikeSummary.Source, walks: List<HikeSummary.Walk> = emptyList()) = HikeSummary("x", "x", 1_700_000_000_000, source, 1_000.0, 100.0, 0.0, null, null, 600.0, 700.0, walks = walks)
        val totals = HikeTotals.of(listOf(hike(HikeSummary.Source.Recorded), hike(HikeSummary.Source.Drawn), hike(HikeSummary.Source.Drawn, listOf(HikeSummary.Walk(1_700_000_000_000, 300.0, 500.0, false)))))
        assertEquals(HikeTotals.Sum(2, 1_500.0, 150.0, 900.0), totals.all)
    }

    @Test fun mapLinesFollowTheSlopeAndLeaveGapsOpen() {
        val line = TrailLine(listOf(point(0.0, height = 0.0), point(100.0, height = 0.0), point(200.0, height = 40.0), point(900.0, height = 40.0).copy(gap = true), point(1_000.0, height = 40.0)))
        val pieces = HikeMapStyle.graded(line)
        assertEquals(3, pieces.size)
        assertEquals(3, pieces.sumOf { it.points.size - 1 })
        assertNotEquals(pieces[0].color, pieces[1].color)
    }

    @Test fun theBarometerSteadiesGpsHeights() {
        val altitude = BarometricAltitude()
        assertEquals(500.0, altitude.fuse(500.0, 5f)!!, .01)
    }
}
