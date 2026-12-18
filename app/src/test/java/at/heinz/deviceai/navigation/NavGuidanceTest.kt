package at.heinz.deviceai.navigation

import at.heinz.deviceai.worldview.GeoPoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.TimeZone

class NavGuidanceTest {
    private val route = NavTestData.route()
    private val track = RouteTrack(route.shape)
    private fun at(along: Double, offsetNorthMeters: Double = 0.0): GeoPoint {
        val p = track.pointAt(along)
        return GeoPoint(p.latitude + offsetNorthMeters / RouteTrack.METRES_PER_DEGREE, p.longitude)
    }

    @Test fun snappingFollowsTheRoute() {
        assertEquals(3390.0, track.length, 30.0)
        val snap = track.snap(at(1_000.0, 12.0))
        assertEquals(1_000.0, snap.along, 2.0)
        assertEquals(12.0, snap.offset, 0.5)
        assertEquals(90.0, track.bearingAt(500.0), 0.5)
        assertEquals(0.0, track.bearingAt(3_000.0) % 360, 0.5)
        assertEquals(2, track.remainder(track.length - 1).size)
        assertEquals(track.points.size, track.remainder(0.0).size)
    }

    @Test fun nextManeuverDistanceAndTime() {
        val guidance = Guidance(route)
        val first = guidance.update(NavTestData.fix(at(0.0), 0))
        assertEquals(GuidancePhase.ON_ROUTE, first.phase)
        assertEquals(1, first.nextStep)
        assertEquals(track.cumulative[NavTestData.CORNER_INDEX], first.toNextStepMeters, 1.0)
        assertEquals(270.0, first.remainingSeconds, 0.5)
        val half = guidance.update(NavTestData.fix(at(track.cumulative[NavTestData.CORNER_INDEX] / 2), 60_000))
        assertEquals(180.0, half.remainingSeconds, 1.0)
        val after = guidance.update(NavTestData.fix(at(2_800.0), 200_000, bearing = 0.0))
        assertEquals(2, after.nextStep)
        assertEquals(Turn.ARRIVE, route.steps[after.nextStep].turn)
        assertEquals(track.length - 2_800.0, after.remainingMeters, 1.0)
    }

    @Test fun leavingTheRouteNeedsSeveralClearPositions() {
        val guidance = Guidance(route)
        guidance.update(NavTestData.fix(at(500.0), 0))
        // 200 m north of the street, three times, four seconds apart.
        assertEquals(GuidancePhase.ON_ROUTE, guidance.update(NavTestData.fix(at(700.0, 200.0), 2_000)).phase)
        assertEquals(GuidancePhase.ON_ROUTE, guidance.update(NavTestData.fix(at(720.0, 210.0), 4_000)).phase)
        assertEquals(GuidancePhase.OFF_ROUTE, guidance.update(NavTestData.fix(at(740.0, 220.0), 6_000)).phase)
        // Back on the road: on the route again.
        assertEquals(GuidancePhase.ON_ROUTE, guidance.update(NavTestData.fix(at(800.0), 8_000)).phase)
    }

    @Test fun weakFixesNeitherLeaveNorKeepTheRoute() {
        val guidance = Guidance(route)
        guidance.update(NavTestData.fix(at(500.0), 0))
        for (i in 1..6) {
            val view = guidance.update(NavTestData.fix(at(500.0 + i * 20, 300.0), i * 2_000L, accuracy = 150.0))
            assertFalse(view.phase == GuidancePhase.OFF_ROUTE)
        }
    }

    @Test fun drivingAgainstTheRouteCountsAsLeavingIt() {
        val guidance = Guidance(route)
        guidance.update(NavTestData.fix(at(1_000.0), 0))
        var phase = GuidancePhase.ON_ROUTE
        for (i in 1..4) phase = guidance.update(NavTestData.fix(at(1_000.0 - i * 20), i * 2_000L, speed = 10.0, bearing = 270.0)).phase
        assertEquals(GuidancePhase.OFF_ROUTE, phase)
    }

    @Test fun aCarParkBesideTheStartIsNoDeviation() {
        val guidance = Guidance(route)
        for (i in 0..4) {
            val view = guidance.update(NavTestData.fix(at(0.0, 90.0), i * 2_000L, speed = 0.0))
            assertTrue(view.phase != GuidancePhase.OFF_ROUTE)
        }
    }

    @Test fun arrival() {
        val guidance = Guidance(route)
        guidance.update(NavTestData.fix(at(3_000.0), 0, bearing = 0.0))
        val end = guidance.update(NavTestData.fix(NavTestData.end, 30_000, speed = 1.0, bearing = 0.0))
        assertEquals(GuidancePhase.ARRIVED, end.phase)
        assertEquals(0.0, end.remainingMeters, 0.0)
        // Arrived stays arrived while the car parks.
        assertEquals(GuidancePhase.ARRIVED, guidance.update(NavTestData.fix(at(3_300.0, 50.0), 40_000)).phase)
    }

    @Test fun reroutesArePaced() {
        val gate = RerouteGate(minIntervalMillis = 20_000, failurePauseMillis = 30_000, maxPerWindow = 3, windowMillis = 600_000)
        assertTrue(gate.mayStart(0))
        gate.start(0)
        assertFalse(gate.mayStart(1_000))
        gate.finish(2_000, succeeded = true)
        assertFalse(gate.mayStart(15_000))
        assertTrue(gate.mayStart(21_000))
        gate.start(21_000)
        gate.finish(22_000, succeeded = false)
        assertFalse(gate.mayStart(45_000))
        assertTrue(gate.mayStart(45_000, ownerAsked = true))
        assertTrue(gate.mayStart(53_000))
        gate.start(53_000); gate.finish(54_000, true)
        // Three in the window: only the owner may still ask.
        assertFalse(gate.mayStart(100_000))
        assertTrue(gate.mayStart(100_000, ownerAsked = true))
        assertTrue(gate.mayStart(700_000))
    }

    @Test fun wordsForDistancesTimesAndClock() {
        assertEquals("300 Meter", NavWords.distance(310.0))
        assertEquals("ein Kilometer", NavWords.distance(1_020.0))
        assertEquals("1,5 Kilometer", NavWords.distance(1_480.0))
        assertEquals("192 Kilometer", NavWords.distance(192_090.0))
        assertEquals("In 300 Metern", NavWords.inDistance(300.0))
        assertEquals("In einem Kilometer", NavWords.inDistance(1_000.0))
        assertEquals("In 2 Kilometern", NavWords.inDistance(2_000.0))
        assertEquals("2 Stunden 14 Minuten", NavWords.duration(8_033.0))
        assertEquals("1 Stunde", NavWords.duration(3_600.0))
        assertEquals("unter einer Minute", NavWords.duration(20.0))
        assertEquals("10:04", NavWords.clock(1_797_588_000_000L + 270_000L, TimeZone.getTimeZone("UTC")))
        assertEquals("links abbiegen auf Beispielweg.", NavWords.lowerLead("Links abbiegen auf Beispielweg."))
        assertEquals("A2 Richtung Wien nehmen", NavWords.lowerLead("A2 Richtung Wien nehmen"))
    }

    @Test fun laneSentences() {
        fun lanes(vararg active: Boolean) = active.map { LaneHint(2, 0, if (it) 2 else 0) }
        assertEquals("Benutze die linke Spur.", LaneWords.advice(lanes(true, false)))
        assertEquals("Benutze die beiden rechten Spuren.", LaneWords.advice(lanes(false, true, true)))
        assertEquals("Benutze die mittlere Spur.", LaneWords.advice(lanes(false, true, false)))
        assertEquals("Benutze die zweite Spur von links.", LaneWords.advice(lanes(false, true, false, false)))
        assertEquals("Benutze die drei linken Spuren.", LaneWords.advice(lanes(true, true, true, false)))
        assertNull(LaneWords.advice(lanes(true, true)))
        assertNull(LaneWords.advice(lanes(true, false, true)))
        assertNull(LaneWords.advice(lanes(true)))
        // Without an "active" flag the "valid" lanes count.
        assertEquals("Benutze die rechte Spur.", LaneWords.advice(listOf(LaneHint(2, 0, 0), LaneHint(66, 64, 0))))
    }
}
