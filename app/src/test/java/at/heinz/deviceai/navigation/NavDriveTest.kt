package at.heinz.deviceai.navigation

import at.heinz.deviceai.worldview.GeoPoint
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Announcements, the stage display with its map part, and traffic messages – all pure. */
class NavDriveTest {
    private val route = NavTestData.route()
    private val track = RouteTrack(route.shape)
    private val corner = track.cumulative[NavTestData.CORNER_INDEX]

    @Test fun announcementsBeforeTheTurnAndAtTheDestination() {
        val guidance = Guidance(route)
        val announcer = NavAnnouncer()
        var t = 0L
        fun at(along: Double, bearing: Double = 90.0): String? {
            t += 1_000
            return announcer.next(guidance.update(NavTestData.fix(track.pointAt(along), t, bearing = bearing)), route)
        }
        assertEquals("Richtung Osten auf Teststraße fahren.", at(0.0))
        assertNull(at(500.0))
        assertEquals("In 400 Metern links abbiegen auf Beispielweg. Benutze die linke Spur.", at(corner - 395))
        assertNull(at(corner - 380))
        assertEquals("In 150 Metern links abbiegen auf Beispielweg. Benutze die linke Spur.", at(corner - 160))
        assertNull(at(corner - 120))
        assertEquals("Jetzt links abbiegen auf Beispielweg.", at(corner - 40))
        assertNull(at(corner + 20, 0.0))
        assertEquals("In 300 Metern erreichst du dein Ziel.", at(track.length - 300, 0.0))
        assertEquals("In 150 Metern erreichst du dein Ziel.", at(track.length - 150, 0.0))
        assertNull(at(track.length - 50, 0.0))
        assertEquals("Du hast dein Ziel erreicht.", at(track.length, 0.0))
        assertNull(at(track.length, 0.0))
        assertEquals("Du hast dein Ziel erreicht.", announcer.last)
    }

    @Test fun everyAnnouncementHasAtMostTwoSentences() {
        val guidance = Guidance(route)
        val announcer = NavAnnouncer()
        var along = 0.0
        var t = 0L
        val said = ArrayList<String>()
        while (along <= track.length) {
            t += 1_000
            val bearing = if (along < corner) 90.0 else 0.0
            announcer.next(guidance.update(NavTestData.fix(track.pointAt(along), t, bearing = bearing)), route)?.let(said::add)
            along += 13.9
        }
        assertTrue(said.size >= 6)
        said.forEach { text -> assertTrue(text, Regex("""[.!?](\s|$)""").findAll(text).count() <= 2) }
        // Each stage once: no sentence twice in a row.
        assertEquals(said.size, said.zipWithNext().count { (a, b) -> a != b } + 1)
    }

    @Test fun aNewRouteMayBeAnnouncedAgain() {
        val announcer = NavAnnouncer()
        val guidance = Guidance(route)
        announcer.next(guidance.update(NavTestData.fix(track.pointAt(corner - 395), 1_000)), route)
        assertNull(announcer.next(guidance.update(NavTestData.fix(track.pointAt(corner - 390), 2_000)), route))
        announcer.reset()
        val again = Guidance(route)
        // After a reset the drive starts with the departure sentence again, then the turn.
        assertEquals("Richtung Osten auf Teststraße fahren.",
            announcer.next(again.update(NavTestData.fix(track.pointAt(corner - 1_000), 3_000)), route))
        assertTrue(announcer.next(again.update(NavTestData.fix(track.pointAt(corner - 390), 4_000)), route)!!.startsWith("In 400 Metern"))
    }

    @Test fun offTheRouteNothingIsAnnounced() {
        val guidance = Guidance(route)
        val announcer = NavAnnouncer()
        announcer.next(guidance.update(NavTestData.fix(track.pointAt(1_000.0), 0)), route)
        var last: String? = "x"
        for (i in 1..4) {
            val p = track.pointAt(corner - 300)
            last = announcer.next(guidance.update(NavTestData.fix(GeoPoint(p.latitude + 0.003, p.longitude), i * 2_000L)), route)
        }
        assertNull(last)
    }

    @Test fun theDisplayCarriesManeuverLanesAndTheMap() {
        val layer = RouteLayer(track)
        val guidance = Guidance(route)
        val far = guidance.update(NavTestData.fix(track.pointAt(100.0), 1_000))
        val farPanel = NavPanel.drive(route, layer, far, "Testdorf", "10:04", emptyList(), null, null)
        assertEquals("navigation", farPanel.getString("kind"))
        assertEquals("fahrt", farPanel.getString("phase"))
        assertEquals("links", farPanel.getString("maneuver"))
        assertEquals("Beispielweg", farPanel.getString("street"))
        assertEquals("Testdorf", farPanel.getString("destination"))
        assertEquals("10:04", farPanel.getString("eta"))
        assertEquals(50, farPanel.getInt("speedKmh"))
        assertEquals((corner - 100).toInt().toDouble(), farPanel.getInt("distanceMeters").toDouble(), 2.0)
        // More than two kilometres before the turn: no lanes yet.
        assertEquals(0, farPanel.getJSONArray("lanes").length())
        assertFalse(farPanel.has("traffic"))

        val near = guidance.update(NavTestData.fix(track.pointAt(corner - 300), 20_000))
        val panel = NavPanel.drive(route, layer, near, "Testdorf", "10:04", emptyList(), null, null)
        val lanes = panel.getJSONArray("lanes")
        assertEquals(2, lanes.length())
        assertTrue(lanes.getJSONObject(0).getBoolean("active"))
        assertEquals("links", lanes.getJSONObject(0).getString("dir"))
        assertFalse(lanes.getJSONObject(1).getBoolean("active"))
        assertEquals("geradeaus", lanes.getJSONObject(1).getString("dir"))

        val map = panel.getJSONObject("map")
        val position = map.getJSONArray("position")
        val line = map.getJSONArray("route")
        assertTrue(line.length() in 2..NavPanel.MAX_ROUTE_POINTS)
        assertEquals(position.toString(), line.getJSONArray(0).toString())
        val end = line.getJSONArray(line.length() - 1)
        assertEquals(NavTestData.end.latitude, end.getDouble(0), 1e-5)
        assertEquals(NavTestData.end.longitude, end.getDouble(1), 1e-5)
        assertEquals(90, map.getInt("bearing"))
        assertEquals(5, map.getInt("accuracyMeters"))
        assertEquals(16, map.getInt("zoom"))
        assertEquals(55, map.getInt("pitch"))
        assertTrue(map.getString("attribution").contains("OpenStreetMap"))
        assertEquals(0, map.getJSONArray("alternatives").length())
    }

    @Test fun theMapLineStaysSmallOnALongWindingRoute() {
        // About 230 km with a bend every 50 m.
        val points = (0..4_600).map { i -> GeoPoint(47.0 + i * 0.00045, 15.0 + if (i % 2 == 0) 0.0 else 0.0004) }
        val long = RouteTrack(points)
        val layer = RouteLayer(long)
        for (along in listOf(0.0, 50_000.0, long.length - 500)) {
            val position = long.pointAt(along)
            val ahead = layer.ahead(along, position)
            assertTrue(ahead.size <= NavPanel.MAX_ROUTE_POINTS)
            assertEquals(position, ahead.first())
            assertEquals(points.last(), ahead.last())
        }
        val overview = layer.overview(NavPanel.MAX_ALTERNATIVE_POINTS)
        assertTrue(overview.size <= NavPanel.MAX_ALTERNATIVE_POINTS)
        assertEquals(points.first(), overview.first())
        assertEquals(points.last(), overview.last())
    }

    @Test fun simplifyingKeepsTheCornerAndDropsStraightPoints() {
        val kept = RouteLayer.simplify(route.shape, RouteLayer.FINE_TOLERANCE_METERS)
        assertEquals(listOf(0, NavTestData.CORNER_INDEX, NavTestData.END_INDEX), kept.toList())
    }

    @Test fun alternativesAndThePreviewOnTheMap() {
        val other = ValhallaRoutes.parse(NavTestData.routeJson(seconds = 400.0), RouteWishes(RouteProfile.SHORTEST)).first()
        assertTrue(NavPanel.differs(route, other))
        assertFalse(NavPanel.differs(route, route.copy(seconds = route.seconds + 20)))
        assertEquals(2, NavPanel.deltaMinutes(route, other))
        val layer = RouteLayer(track)
        val preview = NavPanel.preview(layer, "Testdorf", NavTestData.start, 8.0,
            listOf(PanelAlternative(layer, other.label, 2)))
        assertEquals("eingabe", preview.getString("phase"))
        val alternative = preview.getJSONObject("map").getJSONArray("alternatives").getJSONObject(0)
        assertEquals("kürzeste Strecke", alternative.getString("label"))
        assertEquals(2, alternative.getInt("deltaMinutes"))
        assertTrue(alternative.getJSONArray("route").length() in 2..NavPanel.MAX_ALTERNATIVE_POINTS)
        val entry = NavPanel.entry("Testdorf", "GPS wird gesucht")
        assertEquals("eingabe", entry.getString("phase"))
        assertEquals("GPS wird gesucht", entry.getString("status"))
        assertFalse(entry.has("map"))
    }

    @Test fun arrivalOnTheDisplay() {
        val guidance = Guidance(route)
        guidance.update(NavTestData.fix(track.pointAt(3_000.0), 0, bearing = 0.0))
        val view = guidance.update(NavTestData.fix(NavTestData.end, 10_000, speed = 0.0, bearing = 0.0))
        val panel = NavPanel.drive(route, RouteLayer(track), view, "Testdorf", null, emptyList(), null, null)
        assertEquals("ziel", panel.getString("maneuver"))
        assertEquals(0, panel.getInt("distanceMeters"))
        assertEquals("Ziel erreicht", panel.getString("street"))
        assertEquals(1, panel.getJSONObject("map").getJSONArray("route").length())
        assertEquals(0, panel.getJSONArray("lanes").length())
        assertEquals(17, panel.getJSONObject("map").getInt("zoom"))
        assertEquals(35, panel.getJSONObject("map").getInt("pitch"))
    }

    @Test fun theDisplayIsSentAtMostOncePerSecondAndOnlyWhenChanged() {
        val pacer = PanelPacer()
        assertEquals(0L, pacer.check("a", 0))
        pacer.sent("a", 0)
        assertEquals(-1L, pacer.check("a", 5_000))
        assertEquals(600L, pacer.check("b", 400))
        assertEquals(0L, pacer.check("b", 1_000))
        pacer.sent(null, 1_000)
        assertEquals(1_000L, pacer.check("a", 1_000))
    }

    @Test fun trafficOnTheRouteAheadLeadsToAWayAround() {
        val closed = TrafficReport("ASFINAG", "Sperre Beispielweg", listOf(track.pointAt(corner + 300)), null, closed = true)
        val verdict = TrafficJudge.judge(closed, track, 1_000.0)
        assertEquals(TrafficAction.REROUTE, verdict.action)
        assertEquals(corner + 300 - 1_000, verdict.aheadMeters!!, 2.0)
        assertTrue(verdict.reason.startsWith("Sperre "))

        val jam = TrafficReport("ASFINAG", "Stau", listOf(track.pointAt(2_000.0)), 600, closed = false)
        assertEquals(TrafficAction.REROUTE, TrafficJudge.judge(jam, track, 1_000.0).action)
        val slow = jam.copy(delaySeconds = 60)
        val watch = TrafficJudge.judge(slow, track, 1_000.0)
        assertEquals(TrafficAction.WATCH, watch.action)
        assertTrue(watch.reason, watch.reason.startsWith("etwa eine Minute Verzögerung"))
        assertTrue(TrafficJudge.judge(jam, track, 1_000.0).reason.startsWith("etwa 10 Minuten Verzögerung"))
        assertEquals(TrafficAction.IGNORE, TrafficJudge.judge(jam, track, 2_500.0).action)
        val elsewhere = jam.copy(where = listOf(GeoPoint(47.05, 15.40)))
        assertEquals(TrafficAction.IGNORE, TrafficJudge.judge(elsewhere, track, 0.0).action)
    }

    @Test fun theStageAlwaysNamesTheTrafficSource() {
        val report = TrafficReport("ASFINAG", "Stau", listOf(track.pointAt(2_000.0)), 600, closed = false)
        val verdict = TrafficJudge.judge(report, track, 1_000.0)
        val record = TrafficJudge.panel(report, verdict, reroute = "Beispielweg", savedMinutes = 4)
        assertEquals("ASFINAG", record.getString("source"))
        assertTrue(record.getString("text").startsWith("Stau – "))
        assertEquals("Beispielweg", record.getString("reroute"))
        assertEquals("spart 4 min", record.getString("saved"))
        val nameless = TrafficJudge.panel(report.copy(source = ""), verdict, savedMinutes = 0)
        assertEquals("Meldung", nameless.getString("source"))
        assertFalse(nameless.has("saved"))
        assertTrue(TrafficSources.NOT_CONNECTED.contains("Ö3"))
        assertTrue(TrafficSources.NOT_CONNECTED.contains("Registrierung"))
    }

    @Test fun theDisplayShowsAGivenTrafficRecord() {
        val guidance = Guidance(route)
        val view = guidance.update(NavTestData.fix(track.pointAt(500.0), 0))
        val traffic = JSONObject().put("source", "ASFINAG").put("text", "Stau")
        val panel = NavPanel.drive(route, RouteLayer(track), view, "Testdorf", "10:04", emptyList(), traffic, "Route wird neu berechnet")
        assertEquals("ASFINAG", panel.getJSONObject("traffic").getString("source"))
        assertEquals("Route wird neu berechnet", panel.getString("status"))
        assertEquals("Route wird neu berechnet", panel.getString("street"))
        assertTrue(panel.getJSONObject("map").get("route") is JSONArray)
    }
}
