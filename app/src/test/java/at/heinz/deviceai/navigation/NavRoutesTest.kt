package at.heinz.deviceai.navigation

import at.heinz.deviceai.worldview.GeoPoint
import at.heinz.deviceai.worldview.MapEndpoint
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.net.URLDecoder

class NavRoutesTest {
    private fun kindOf(block: () -> Unit): RouteServiceException.Kind? = try {
        block(); null
    } catch (error: RouteServiceException) { error.kind }

    @Test fun theDocumentedPolylineDecodes() {
        // Google's documented example (precision 5): (38.5, -120.2), (40.7, -120.95), (43.252, -126.453).
        val points = Polyline6.decode("_p~iF~ps|U_ulLnnqC_mqNvxq`@", precision = 1e5)
        assertEquals(3, points.size)
        assertEquals(38.5, points[0].latitude, 1e-9)
        assertEquals(-120.95, points[1].longitude, 1e-9)
        assertEquals(43.252, points[2].latitude, 1e-9)
        // Our own encoder gives the same points back at Valhalla's precision.
        val round = Polyline6.decode(Polyline6.encode(NavTestData.shape))
        assertEquals(NavTestData.shape.size, round.size)
        round.zip(NavTestData.shape).forEach { (a, b) -> assertTrue(a.distanceTo(b) < 0.2) }
        assertEquals(RouteServiceException.Kind.UNREADABLE, kindOf { Polyline6.decode("_p~iF~ps|U_") })
    }

    @Test fun aRouteAnswerIsRead() {
        val routes = ValhallaRoutes.parse(NavTestData.routeJson(), RouteWishes())
        assertEquals(1, routes.size)
        val route = routes.single()
        assertEquals(NavTestData.shape.size, route.shape.size)
        assertEquals(3, route.steps.size)
        assertEquals(3390.0, route.lengthMeters, 0.01)
        assertEquals(270.0, route.seconds, 0.01)
        val turn = route.steps[1]
        assertEquals(Turn.LEFT, turn.turn)
        assertEquals("Beispielweg", turn.street)
        assertEquals("Links abbiegen auf Beispielweg.", turn.alert)
        assertEquals(listOf(LaneHint(8, 0, 8), LaneHint(2, 0, 0)), turn.lanes)
        assertEquals(NavTestData.CORNER_INDEX, turn.begin)
        assertEquals(Turn.ARRIVE, route.steps[2].turn)
        assertEquals("schnellste Route", route.label)
    }

    @Test fun alternatesComeAfterTheRequestedRoute() {
        val alternate = NavTestData.trip(seconds = 400.0, km = 3.1)
        val routes = ValhallaRoutes.parse(NavTestData.routeJson(alternates = listOf(alternate)), RouteWishes())
        assertEquals(2, routes.size)
        assertEquals("Alternative 1", routes[1].label)
        assertEquals(400.0, routes[1].seconds, 0.01)
        assertTrue(NavPanel.differs(routes[0], routes[1]))
        assertEquals(2, NavPanel.deltaMinutes(routes[0], routes[1]))
    }

    @Test fun nothingIsMadeUpFromABadAnswer() {
        assertEquals(RouteServiceException.Kind.NO_ROUTE, kindOf {
            ValhallaRoutes.parse("""{"error_code":442,"error":"No path could be found for input","status_code":400,"status":"Bad Request"}""", RouteWishes())
        })
        // The transport cuts at 100 000 characters: a cut answer is never read as a whole one.
        assertEquals(RouteServiceException.Kind.TOO_LONG, kindOf { ValhallaRoutes.parse("{" + " ".repeat(100_000) + "}", RouteWishes()) })
        // Deep nesting would make org.json recurse until the stack overflows; it is refused before.
        assertEquals(RouteServiceException.Kind.UNREADABLE, kindOf { ValhallaRoutes.parse("[".repeat(5_000), RouteWishes()) })
        assertEquals(RouteServiceException.Kind.UNREADABLE, kindOf { ValhallaRoutes.parse("""{"trip":{"legs":[]}}""", RouteWishes()) })
        assertEquals(RouteServiceException.Kind.UNREADABLE, kindOf { ValhallaRoutes.parse("<html>Fehler</html>", RouteWishes()) })
        assertTrue(NavJson.depthWithin("""{"a":"[[[[[[[[[[[[[[[[[[[[[[[[[[[[[[[[[[[[[[["}"""))
    }

    @Test fun jsonNullTextsStayEmpty() {
        val maneuvers = NavTestData.maneuvers()
        maneuvers.getJSONObject(1).put("verbal_transition_alert_instruction", JSONObject.NULL)
            .put("street_names", JSONArray().put(JSONObject.NULL))
        val root = JSONObject().put("trip", NavTestData.trip(maneuvers = maneuvers)).toString()
        val step = ValhallaRoutes.parse(root, RouteWishes()).single().steps[1]
        assertEquals("", step.alert)
        assertNull(step.street)
    }

    @Test fun theRequestCarriesTheWishes() {
        val wishes = RouteWishes(RouteProfile.SHORTEST, avoidHighways = true, avoidTolls = true)
        val body = ValhallaRoutes.routeBody(NavTestData.start, 92.0, NavTestData.end, wishes, 2, listOf(NavTestData.corner))
        assertEquals("auto", body.getString("costing"))
        val auto = body.getJSONObject("costing_options").getJSONObject("auto")
        assertTrue(auto.getBoolean("shortest"))
        assertEquals(0.0, auto.getDouble("use_highways"), 0.0)
        assertEquals(0.0, auto.getDouble("use_tolls"), 0.0)
        assertFalse(auto.has("use_ferry"))
        assertTrue(body.getBoolean("turn_lanes"))
        assertEquals(2, body.getInt("alternates"))
        assertEquals("de-DE", body.getJSONObject("directions_options").getString("language"))
        assertEquals(92, body.getJSONArray("locations").getJSONObject(0).getInt("heading"))
        assertEquals(1, body.getJSONArray("exclude_locations").length())
        val endpoint = MapEndpoint.of(ValhallaRoutes.PUBLIC_ENDPOINT)!!
        val url = ValhallaRoutes.routeUrl(endpoint, body)
        assertTrue(url.startsWith("https://valhalla1.openstreetmap.de/route?json="))
        assertEquals(body.toString(), URLDecoder.decode(url.substringAfter("json="), "UTF-8"))
        // The fastest route sends no option at all, Valhalla's default.
        assertEquals(0, ValhallaRoutes.routeBody(NavTestData.start, null, NavTestData.end, RouteWishes(), 0)
            .getJSONObject("costing_options").getJSONObject("auto").length())
        assertFalse(ValhallaRoutes.routeBody(NavTestData.start, null, NavTestData.end, RouteWishes(), 0).has("alternates"))
    }

    @Test fun theTimeMatrixIsRead() {
        val times = ValhallaRoutes.parseMatrix(NavTestData.matrixJson(315.0, null, 550.0), 3)
        assertEquals(listOf(315.0, null, 550.0), times)
        val body = ValhallaRoutes.matrixBody(NavTestData.start, listOf(NavTestData.corner, NavTestData.end))
        assertEquals(2, body.getJSONArray("targets").length())
        assertTrue(ValhallaRoutes.matrixUrl(MapEndpoint.of(ValhallaRoutes.PUBLIC_ENDPOINT)!!, body)
            .startsWith("https://valhalla1.openstreetmap.de/sources_to_targets?json="))
    }

    @Test fun turnsAndLanesInTheStageWords() {
        assertEquals(Turn.SLIGHT_RIGHT, Turn.of(20))
        assertEquals(Turn.UTURN, Turn.of(13))
        assertEquals(Turn.RIGHT, Turn.of(26, 0, 90))
        assertEquals(Turn.SLIGHT_LEFT, Turn.of(27, 10, 330))
        assertEquals(Turn.STRAIGHT, Turn.of(8))
        assertEquals("links", LaneHint(10, 0, 8).word)
        assertEquals("geradeaus", LaneHint(10, 0, 0).word)
        assertEquals("rechts", LaneHint(64, 64, 0).word)
        val stage = Turn.entries.map { it.stage }.toSet()
        assertEquals(setOf("geradeaus", "links", "rechts", "leicht-links", "leicht-rechts", "scharf-links", "scharf-rechts",
            "wenden", "ziel"), stage)
    }

    @Test fun placesAreCheckedAndTheNearestComesFirst() {
        val center = GeoPoint(47.0, 15.40)
        val found = NavPlaces.nearest(NavTestData.NOMINATIM_FUEL, PoiKind.FUEL, center)
        // The kiosk that only carries the word is no fuel station.
        assertEquals(listOf("Tankstelle Probetank Süd", "Tankstelle Probetank Nord"), found.map { it.name })
        assertEquals("Beispielweg 9, Testdorf", found[1].address)
        val box = NavPlaces.viewbox(center, 0.065)
        val parts = box.split(',').map { it.toDouble() }
        assertTrue(parts[0] < 15.40 && parts[2] > 15.40 && parts[1] > 47.0 && parts[3] < 47.0)
        val url = NavPlaces.nearestUrl(MapEndpoint.of(MapEndpoint.PUBLIC_NOMINATIM)!!, PoiKind.FUEL, center, 0.065)
        assertTrue(url.contains("q=Tankstelle") && url.contains("bounded=1") && url.contains("viewbox="))
        val places = at.heinz.deviceai.worldview.PlaceSearch.parse(NavTestData.NOMINATIM_TESTDORF)
        assertEquals("Testdorf", NavPlaces.pick("Testdorf", places)?.name)
        assertNull(NavPlaces.pick("Nirgendwo", places))
        try {
            NavPlaces.nearest("[" .repeat(4_000), PoiKind.FUEL, center)
            fail("deep nesting must be refused")
        } catch (expected: RouteServiceException) {
            assertEquals(RouteServiceException.Kind.UNREADABLE, expected.kind)
        }
    }
}
