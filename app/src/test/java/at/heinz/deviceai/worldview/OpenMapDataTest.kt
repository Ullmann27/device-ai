package at.heinz.deviceai.worldview

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.URLDecoder

class OpenMapDataTest {
    private val nominatim = MapEndpoint.of(MapEndpoint.PUBLIC_NOMINATIM)!!
    private val vienna = GeoPoint(48.2082, 16.3738)

    // ── coordinates ─────────────────────────────────────────────────────────────────────────────────────────

    @Test fun `only finite coordinates inside the range exist`() {
        assertNotNull(GeoPoint.of(90.0, 180.0))
        assertNotNull(GeoPoint.of(-90.0, -180.0))
        for ((lat, lon) in listOf(90.0001 to 0.0, -90.0001 to 0.0, 0.0 to 180.0001, 0.0 to -180.0001,
            Double.NaN to 0.0, 0.0 to Double.NaN, Double.POSITIVE_INFINITY to 0.0, 0.0 to Double.NEGATIVE_INFINITY))
            assertNull("$lat $lon", GeoPoint.of(lat, lon))
        assertThrows(IllegalArgumentException::class.java) { GeoPoint(91.0, 0.0) }
    }

    @Test fun `coordinate text is a plain decimal or nothing`() {
        assertEquals(GeoPoint(52.54274275, 13.36690305710228), GeoPoint.parse("52.54274275", "13.36690305710228"))
        assertEquals(GeoPoint(-12.0464, -77.0428), GeoPoint.parse(" -12.0464 ", "-77.0428"))
        for ((lat, lon) in listOf("52,5" to "13.4", "5e1" to "13.4", "+52.5" to "13.4", "52.5N" to "13.4", "" to "13.4",
            "NaN" to "13.4", "Infinity" to "13.4", "0x10" to "13.4", "52.5" to "181", "91" to "13", "1234" to "13",
            "52.5; DROP" to "13.4", "52." to "13.4", ".5" to "13.4", "52.5" to null, null to "13.4"))
            assertNull("$lat $lon", GeoPoint.parse(lat, lon))
        assertNull(GeoPoint.parse("9".repeat(400), "1"))
    }

    @Test fun `distance follows the great circle`() {
        val linz = GeoPoint(48.3069, 14.2858)
        // Vienna–Linz: about 155 km as the crow flies.
        assertEquals(155_000.0, vienna.distanceTo(linz), 3_000.0)
        assertEquals(0.0, vienna.distanceTo(vienna), 0.0001)
        assertEquals(vienna.distanceTo(linz), linz.distanceTo(vienna), 0.0001)
        // One degree of latitude is about 111.2 km everywhere.
        assertEquals(111_195.0, GeoPoint(0.0, 0.0).distanceTo(GeoPoint(1.0, 0.0)), 50.0)
        // Half way round the Earth, also across the date line and between the poles.
        assertEquals(Math.PI * GeoPoint.EARTH_RADIUS_METRES, GeoPoint(0.0, 0.0).distanceTo(GeoPoint(0.0, 180.0)), 1.0)
        assertEquals(Math.PI * GeoPoint.EARTH_RADIUS_METRES, GeoPoint(90.0, 0.0).distanceTo(GeoPoint(-90.0, 0.0)), 1.0)
        assertEquals(GeoPoint(0.0, 179.5).distanceTo(GeoPoint(0.0, -179.5)), GeoPoint(0.0, 0.0).distanceTo(GeoPoint(0.0, 1.0)), 0.01)
        assertTrue(GeoPoint(-90.0, -180.0).distanceTo(GeoPoint(90.0, 180.0)).isFinite())
    }

    @Test fun `distances and coordinates are worded in German`() {
        assertEquals("10 m", WorldText.distance(0.0))
        assertEquals("120 m", WorldText.distance(118.0))
        assertEquals("990 m", WorldText.distance(994.0))
        assertEquals("1,0 km", WorldText.distance(995.0))
        assertEquals("1,5 km", WorldText.distance(1_540.0))
        assertEquals("12 km", WorldText.distance(12_400.0))
        assertNull(WorldText.distance(Double.NaN))
        assertNull(WorldText.distance(-1.0))
        assertNull(WorldText.distance(Double.POSITIVE_INFINITY))
        assertEquals("48,2082° N, 16,3738° O", vienna.label())
        assertEquals("12,0464° S, 77,0428° W", GeoPoint(-12.0464, -77.0428).label())
        assertEquals("48.2082", vienna.latitudeText())
        assertEquals("-77.0428", GeoPoint(-12.0464, -77.0428).longitudeText())
    }

    // ── endpoints ───────────────────────────────────────────────────────────────────────────────────────────

    @Test fun `an endpoint is a plain https address of a named host`() {
        assertEquals("https://nominatim.openstreetmap.org/search", nominatim.url)
        assertEquals("nominatim.openstreetmap.org", nominatim.host)
        assertEquals("https://maps.example.org/api/interpreter", MapEndpoint.of("HTTPS://Maps.Example.org/api/interpreter")!!.url)
        for (url in listOf("http://nominatim.openstreetmap.org/search", "ftp://example.org/x", "https://user:pw@example.org/x",
            "https://example.org:8443/x", "https://example.org/x?key=1", "https://example.org/x#f", "https://192.168.1.10/api",
            "https://10.0.0.1/api", "https://[::1]/api", "https://localhost/api", "https://example.org/a b", "https://exämple.org/x",
            "https://example.org/../etc", "https://example.org/x\n", "https:///x", "example.org/x", "", "https://",
            "https://example..org/x", "https://-example.org/x", "https://example.org/" + "a".repeat(400),
            "javascript:alert(1)", "https://example.org/%2e%2e/x", "https://2130706433/x", "https://example.org/x;y"))
            assertNull(url, MapEndpoint.of(url))
    }

    // ── finding a place ─────────────────────────────────────────────────────────────────────────────────────

    @Test fun `a known country becomes a country code and any other region joins the text`() {
        assertEquals(PlaceSearch.Request("Legoland", "de"), PlaceSearch.request("Legoland", "Deutschland"))
        assertEquals(PlaceSearch.Request("Stephansdom", "at"), PlaceSearch.request(" Stephansdom ", "Österreich"))
        assertEquals(PlaceSearch.Request("Legoland, Bayern", null), PlaceSearch.request("Legoland", "Bayern"))
        assertEquals(PlaceSearch.Request("Lima", null), PlaceSearch.request("Lima"))
        assertEquals("pe", PlaceSearch.countryCode("Peru"))
        assertEquals("gb", PlaceSearch.countryCode("Großbritannien"))
        assertEquals("tr", PlaceSearch.countryCode("Türkei"))
        assertNull(PlaceSearch.countryCode("Atlantis"))
        assertNull(PlaceSearch.countryCode(null))
        assertNull(PlaceSearch.request("", "Deutschland"))
        assertNull(PlaceSearch.request(" ? ", null))
        assertNull(PlaceSearch.request("x", null))
    }

    @Test fun `the request address carries only documented parameters and encodes the text`() {
        val url = PlaceSearch.url(nominatim, PlaceSearch.request("Café Müller & Söhne", "Deutschland")!!)
        assertEquals("https://nominatim.openstreetmap.org/search?q=Caf%C3%A9+M%C3%BCller+%26+S%C3%B6hne&format=jsonv2" +
            "&addressdetails=1&limit=5&accept-language=de&countrycodes=de", url)
        val hostile = PlaceSearch.url(nominatim, PlaceSearch.request("Wien&format=xml#x?y=1\u0000\n q=2", null)!!)
        val query = hostile.substringAfter('?')
        assertEquals(listOf("q", "format", "addressdetails", "limit", "accept-language"), query.split('&').map { it.substringBefore('=') })
        assertFalse(hostile.contains('#') || hostile.contains('\n') || hostile.contains(' '))
        assertEquals("Wien&format=xml#x?y=1 q=2", URLDecoder.decode(query.split('&')[0].substringAfter('='), "UTF-8"))
    }

    @Test fun `an oversized or control-laden name is bounded before it leaves`() {
        val request = PlaceSearch.request("Wien " + "x".repeat(5_000), "y".repeat(5_000))!!
        assertTrue(request.text.length <= PlaceSearch.MAX_QUERY)
        assertTrue(PlaceSearch.url(nominatim, request).length < 600)
        assertEquals("Wien Graz", PlaceSearch.request("Wien\u202E\u200B\tGraz")!!.text)
    }

    // Written after the documented jsonv2 form (nominatim.org/release-docs/latest/api/Output); not a recorded answer.
    private val legoland = """[{"place_id":105581712,"licence":"Data © OpenStreetMap contributors, ODbL 1.0. http://osm.org/copyright",
        "osm_type":"way","osm_id":29291977,"lat":"48.4248362","lon":"10.3005641","category":"tourism","type":"theme_park",
        "place_rank":30,"importance":0.45,"addresstype":"tourism","name":"LEGOLAND Deutschland",
        "display_name":"LEGOLAND Deutschland, 1, Legoland-Allee, Günzburg, Bayern, 89312, Deutschland",
        "address":{"tourism":"LEGOLAND Deutschland","house_number":"1","road":"Legoland-Allee","town":"Günzburg",
        "state":"Bayern","postcode":"89312","country":"Deutschland","country_code":"de"},
        "boundingbox":["48.4201","48.4296","10.2931","10.3084"]}]"""

    @Test fun `a jsonv2 answer becomes a place with its address`() {
        val place = PlaceSearch.parse(legoland).single()
        assertEquals("LEGOLAND Deutschland", place.name)
        assertEquals(GeoPoint(48.4248362, 10.3005641), place.point)
        assertEquals(PostalAddress("Legoland-Allee", "1", "89312", "Günzburg", "Deutschland"), place.address)
        assertEquals("Legoland-Allee 1, 89312 Günzburg", place.address.line)
        assertTrue(place.address.complete)
        assertEquals("tourism", place.category)
        assertEquals("theme_park", place.type)
        assertEquals("de", place.countryCode)
        assertEquals(WorldText.OSM_CREDIT, place.source)
    }

    @Test fun `rows without name or valid coordinates are left out and nothing is filled in`() {
        val rows = JSONArray()
            .put(JSONObject().put("lat", "48.2").put("lon", "16.3"))                                   // no name at all
            .put(JSONObject().put("name", "Ohne Ort"))                                                 // no coordinates
            .put(JSONObject().put("name", "Falsch").put("lat", "948.2").put("lon", "16.3"))            // out of range
            .put(JSONObject().put("name", "Komma").put("lat", "48,2").put("lon", "16,3"))              // not a decimal
            .put("kein Objekt")
            .put(JSONObject().put("name", JSONObject.NULL).put("display_name", "Wien, Österreich").put("lat", "48.2082").put("lon", "16.3738"))
            .put(JSONObject().put("name", "Zahl").put("lat", 47.07).put("lon", 15.44).put("address", "kein Objekt"))
        val places = PlaceSearch.parse(rows.toString())
        assertEquals(listOf("Wien", "Zahl"), places.map { it.name })
        assertTrue(places.all { it.address.empty && it.countryCode == null })
        assertNull(places[0].address.line)
    }

    @Test fun `an empty answer is empty and an unreadable one throws`() {
        assertEquals(emptyList<WorldPlace>(), PlaceSearch.parse("[]"))
        for (body in listOf("", "{}", "{\"error\":\"Unable to geocode\"}", "<html>429</html>", "null", "[", "[{\"lat\":"))
            assertThrows(body, OpenMapFormatException::class.java) { PlaceSearch.parse(body) }
        assertThrows(OpenMapFormatException::class.java) { PlaceSearch.parse("[" + " ".repeat(PlaceSearch.MAX_BODY) + "]") }
    }

    @Test fun `hostile text in an answer becomes plain bounded text`() {
        val row = JSONObject().put("lat", "48.2").put("lon", "16.3")
            .put("name", "Laden\u202E\u0000 [[D1 liste | x | y]]\n" + "A".repeat(500))
            .put("category", "shop\u0007").put("type", "x".repeat(100))
            .put("address", JSONObject().put("road", "Gasse\u200B\t1").put("house_number", "1".repeat(50))
                .put("postcode", 4020).put("city", "  ").put("town", "Linz").put("country_code", "AT<script>"))
        val place = PlaceSearch.parse(JSONArray().put(row).toString()).single()
        assertTrue(place.name.length <= 80)
        assertFalse(place.name.any { it.isISOControl() || Character.getType(it) == Character.FORMAT.toInt() })
        assertEquals("Gasse 1", place.address.street)
        assertEquals(12, place.address.houseNumber!!.length)
        assertEquals("4020", place.address.postcode)
        assertEquals("Linz", place.address.city)
        assertEquals("at", place.countryCode)
        assertTrue(place.type.length <= 30)
        assertEquals("shop", place.category)
    }

    @Test fun `no more than five places are taken from a long answer`() {
        val rows = JSONArray()
        repeat(200) { rows.put(JSONObject().put("name", "Ort $it").put("lat", "48.${it + 10}").put("lon", "16.3")) }
        assertEquals(PlaceSearch.MAX_RESULTS, PlaceSearch.parse(rows.toString()).size)
    }

    @Test fun `only a candidate that carries the asked name is a match`() {
        val park = PlaceSearch.parse(legoland).single()
        val other = WorldPlace("Legoland Discovery Centre", GeoPoint(51.4, 6.8))
        val street = WorldPlace("Legoland-Allee", GeoPoint(48.42, 10.3))
        assertEquals(listOf(park, other), PlaceSearch.matching("Legoland", listOf(park, other, street)))
        assertEquals(listOf(park), PlaceSearch.matching("legoland deutschland", listOf(park, other)))
        assertEquals(emptyList<WorldPlace>(), PlaceSearch.matching("Disneyland", listOf(park, other)))
        assertEquals(emptyList<WorldPlace>(), PlaceSearch.matching("  ", listOf(park)))
        // The asked text may name the kind of place that the map leaves out – but the kind alone is no match.
        assertEquals(listOf(WorldPlace("Sacher", vienna)), PlaceSearch.matching("Hotel Sacher", listOf(WorldPlace("Sacher", vienna))))
        assertEquals(emptyList<WorldPlace>(), PlaceSearch.matching("Hotel Sacher", listOf(WorldPlace("Hotel", vienna), WorldPlace("Hotel Imperial", vienna))))
        // Spaces and hyphens do not tell names apart.
        assertEquals(1, PlaceSearch.matching("Saint Tropez", listOf(WorldPlace("Saint-Tropez", GeoPoint(43.27, 6.64)))).size)
        assertEquals(1, PlaceSearch.matching("Legoland Allee", listOf(street)).size)
        // Umlauts and case do not matter.
        assertEquals(1, PlaceSearch.matching("GÜNZBURG", listOf(WorldPlace("Guenzburg", GeoPoint(48.45, 10.27)))).size)
    }

    // ── shops around a point ────────────────────────────────────────────────────────────────────────────────

    @Test fun `the Overpass text holds only fixed tags and numbers`() {
        assertEquals("[out:json][timeout:15][maxsize:16777216];(nwr[\"shop\"][\"name\"](around:500,48.2082,16.3738););out center 80;",
            ShopSearch.query(vienna))
        assertEquals("[out:json][timeout:15][maxsize:16777216];(nwr[\"amenity\"=\"pharmacy\"][\"name\"](around:300,48.2082,16.3738););out center 80;",
            ShopSearch.query(vienna, 300, ShopCategory.PHARMACY))
        assertEquals("[out:json][timeout:15][maxsize:16777216];(nwr[\"shop\"=\"doityourself\"][\"name\"](around:5000,-12.0464,-77.0428);" +
            "nwr[\"shop\"=\"hardware\"][\"name\"](around:5000,-12.0464,-77.0428););out center 80;",
            ShopSearch.query(GeoPoint(-12.0464, -77.0428), 9_999_999, ShopCategory.DIY))
        assertTrue(ShopSearch.query(vienna, -5).contains("(around:50,"))
        assertTrue(ShopSearch.query(vienna, Int.MIN_VALUE).contains("(around:50,"))
        for (category in ShopCategory.entries)
            assertTrue(category.name, Regex("""[\[\]a-z0-9_:;()"=.,\- ]+""").matches(ShopSearch.query(vienna, 500, category)))
    }

    @Test fun `the query travels url-encoded as form body or as read-only address`() {
        val query = ShopSearch.query(vienna)
        val body = ShopSearch.formBody(query)
        assertTrue(body.startsWith("data=%5Bout%3Ajson%5D"))
        assertEquals(query, URLDecoder.decode(body.removePrefix("data="), "UTF-8"))
        val endpoint = MapEndpoint.of("https://maps.example.org/api/interpreter")!!
        assertEquals("https://maps.example.org/api/interpreter?$body", ShopSearch.getUrl(endpoint, query))
        assertFalse(body.contains(' ') || body.contains('"') || body.contains('['))
    }

    private fun node(id: Long, lat: Double, lon: Double, tags: JSONObject) =
        JSONObject().put("type", "node").put("id", id).put("lat", lat).put("lon", lon).put("tags", tags)

    private fun way(id: Long, lat: Double, lon: Double, tags: JSONObject) =
        JSONObject().put("type", "way").put("id", id).put("center", JSONObject().put("lat", lat).put("lon", lon)).put("tags", tags)

    private fun answer(vararg elements: Any) =
        JSONObject().put("version", 0.6).put("generator", "Overpass API").put("elements", JSONArray(elements.toList())).toString()

    @Test fun `shops come nearest first with what the data holds of their address`() {
        val json = answer(
            way(2, 48.2100, 16.3738, JSONObject().put("name", "Weit Markt").put("shop", "supermarket").put("addr:street", "Ringstraße")),
            node(1, 48.2083, 16.3739, JSONObject().put("name", "Nah Bäckerei").put("shop", "bakery").put("addr:street", "Stephansplatz")
                .put("addr:housenumber", "3").put("addr:postcode", "1010").put("addr:city", "Wien")),
            node(3, 48.2090, 16.3738, JSONObject().put("name", "Apotheke zum Test").put("amenity", "pharmacy")))
        val result = ShopSearch.parse(json, vienna)
        assertEquals(listOf("Nah Bäckerei", "Apotheke zum Test", "Weit Markt"), result.shops.map { it.name })
        assertEquals(listOf("bakery", "pharmacy", "supermarket"), result.shops.map { it.kind })
        assertEquals("Stephansplatz 3, 1010 Wien", result.shops[0].address.line)
        assertTrue(result.shops[0].address.complete)
        assertTrue(result.shops[1].address.empty)
        assertNull(result.shops[1].address.line)
        assertEquals("Ringstraße", result.shops[2].address.streetLine)
        assertFalse(result.shops[2].address.complete)
        assertEquals(200.0, result.shops[2].distanceMetres, 5.0)
        assertTrue(result.shops.zipWithNext().all { (a, b) -> a.distanceMetres <= b.distanceMetres })
        assertEquals("way", result.shops[2].osmType)
        assertEquals(2L, result.shops[2].osmId)
        assertFalse(result.truncated)
        assertNull(result.remark)
    }

    @Test fun `elements without name, position or kind are left out`() {
        val json = answer(
            node(1, 48.2083, 16.3739, JSONObject().put("shop", "bakery")),                                     // no name
            JSONObject().put("type", "way").put("id", 2).put("tags", JSONObject().put("name", "Ohne Ort").put("shop", "books")),
            node(3, 948.0, 16.3, JSONObject().put("name", "Falscher Ort").put("shop", "books")),
            node(4, 48.2083, 16.3739, JSONObject().put("name", "Kein Laden").put("highway", "bus_stop")),
            JSONObject().put("type", "area").put("id", 5).put("lat", 48.2).put("lon", 16.3).put("tags", JSONObject().put("name", "Fläche").put("shop", "books")),
            JSONObject().put("type", "node").put("id", 6).put("lat", 48.2083).put("lon", 16.3739),             // no tags
            "kein Objekt",
            node(7, 48.2083, 16.3739, JSONObject().put("name", 12345).put("shop", "books")),                  // name is no text
            node(8, 48.2084, 16.3739, JSONObject().put("name", "Bleibt").put("shop", "books")))
        assertEquals(listOf("Bleibt"), ShopSearch.parse(json, vienna).shops.map { it.name })
    }

    @Test fun `the same shop mapped as point and as building is named once with the fuller address`() {
        val json = answer(
            node(1, 48.20830, 16.37390, JSONObject().put("name", "Billa").put("shop", "supermarket")),
            way(2, 48.20835, 16.37395, JSONObject().put("name", "BILLA").put("shop", "supermarket")
                .put("addr:street", "Hauptstraße").put("addr:housenumber", "5")),
            node(3, 48.21200, 16.37390, JSONObject().put("name", "Billa").put("shop", "supermarket")))            // another branch
        val shops = ShopSearch.parse(json, vienna).shops
        assertEquals(2, shops.size)
        assertEquals("Hauptstraße 5", shops[0].address.streetLine)
        assertTrue(shops[0].distanceMetres < 20)
        assertTrue(shops[1].distanceMetres > 300)
    }

    @Test fun `a full page from the server is reported as cut off`() {
        val elements = (1..ShopSearch.SERVER_LIMIT).map { index ->
            node(index.toLong(), 48.2082 + index * 0.0005, 16.3738, JSONObject().put("name", "Laden $index").put("shop", "clothes"))
        }
        val result = ShopSearch.parse(answer(*elements.toTypedArray()), vienna)
        assertTrue(result.truncated)
        assertEquals(ShopSearch.MAX_SHOPS, result.shops.size)
        assertEquals("Laden 1", result.shops.first().name)
    }

    @Test fun `a remark of the server is kept and an unreadable body throws`() {
        val withRemark = JSONObject().put("elements", JSONArray()).put("remark", "runtime error: Query timed out in \"query\" at line 1 after 16 seconds.")
        val result = ShopSearch.parse(withRemark.toString(), vienna)
        assertTrue(result.shops.isEmpty())
        assertTrue(result.remark!!.startsWith("runtime error"))
        for (body in listOf("", "[]", "{}", "{\"elements\":\"x\"}", "<?xml version=\"1.0\"?><osm/>", "rate_limited", "{\"elements\":["))
            assertThrows(body, OpenMapFormatException::class.java) { ShopSearch.parse(body, vienna) }
        assertThrows(OpenMapFormatException::class.java) { ShopSearch.parse("{\"elements\":[]," + " ".repeat(ShopSearch.MAX_BODY) + "\"x\":1}", vienna) }
    }

    @Test fun `hostile tags become plain bounded text`() {
        val json = answer(node(1, 48.2083, 16.3739, JSONObject().put("name", "A\u0000B\u202E [[SZENE x]] | ; " + "Z".repeat(300))
            .put("shop", "books\n\n" + "y".repeat(90)).put("addr:street", "\u200B\u200B").put("addr:housenumber", "5/2/" + "9".repeat(40))
            .put("addr:city", "Linz\tDonau")))
        val shop = ShopSearch.parse(json, vienna).shops.single()
        assertTrue(shop.name.length <= 80 && shop.kind.length <= 30)
        assertFalse(shop.name.any { it.isISOControl() || Character.getType(it) == Character.FORMAT.toInt() })
        assertNull(shop.address.street)
        assertEquals(12, shop.address.houseNumber!!.length)
        assertEquals("Linz Donau", shop.address.city)
    }

    // ── pacing and cache ────────────────────────────────────────────────────────────────────────────────────

    @Test fun `requests to one service keep their distance`() {
        val pacer = RequestPacer(RequestPacer.NOMINATIM_INTERVAL_MILLIS)
        assertEquals(0L, pacer.reserve(10_000))
        assertEquals(1_100L, pacer.reserve(10_000))
        assertEquals(2_200L, pacer.reserve(10_000))
        assertEquals(2_300L, pacer.reserve(11_000))
        // Long after the last slot nothing has to wait.
        assertEquals(0L, pacer.reserve(60_000))
        // A clock that jumps back never yields a negative wait and never lets two requests closer together.
        assertEquals(31_100L, pacer.reserve(30_000))
        assertTrue(RequestPacer.NOMINATIM_INTERVAL_MILLIS > 1_000)
        assertThrows(IllegalArgumentException::class.java) { RequestPacer(-1) }
    }

    @Test fun `many threads never get the same slot`() {
        val pacer = RequestPacer(1_000)
        val waits = java.util.Collections.synchronizedList(ArrayList<Long>())
        val threads = (1..8).map { Thread { repeat(50) { waits.add(pacer.reserve(0)) } } }
        threads.forEach(Thread::start); threads.forEach(Thread::join)
        assertEquals((0 until 400).map { it * 1_000L }, waits.sorted())
    }

    @Test fun `answers are kept for a while, bounded in number and age`() {
        val cache = AnswerCache<String>(maxEntries = 3, maxAgeMillis = 1_000)
        cache.put("a", "A", 0); cache.put("b", "B", 0); cache.put("c", "C", 0)
        assertEquals("A", cache.get("a", 500))
        cache.put("d", "D", 600)                         // b was used least recently and goes
        assertNull(cache.get("b", 600))
        assertEquals("A", cache.get("a", 1_000))
        assertNull(cache.get("a", 1_001))                // too old
        assertNull(cache.get("c", 2_000))
        assertEquals("D", cache.get("d", 1_600))
        assertNull(cache.get("d", 500))                  // the clock went back: not trusted
        assertEquals(0, cache.size)
        cache.put("k".repeat(AnswerCache.MAX_KEY + 1), "X", 0)
        assertEquals(0, cache.size)
        repeat(10_000) { cache.put("key$it", "v", 0) }
        assertEquals(3, cache.size)
        assertThrows(IllegalArgumentException::class.java) { AnswerCache<String>(0, 1) }
        assertThrows(IllegalArgumentException::class.java) { AnswerCache<String>(1, 0) }
    }

    @Test fun `cache keys do not depend on spelling details and keep requests apart`() {
        assertEquals(PlaceSearch.cacheKey(PlaceSearch.request("LEGOLAND", "Deutschland")!!), PlaceSearch.cacheKey(PlaceSearch.request(" legoland ", "deutschland")!!))
        assertFalse(PlaceSearch.cacheKey(PlaceSearch.request("Legoland", "Deutschland")!!) == PlaceSearch.cacheKey(PlaceSearch.request("Legoland", "Dänemark")!!))
        assertEquals("48.2082,16.3738|500|*", ShopSearch.cacheKey(vienna, 500, null))
        assertEquals("48.2082,16.3738|5000|PHARMACY", ShopSearch.cacheKey(vienna, 80_000, ShopCategory.PHARMACY))
    }

    // ── second wave ────────────────────────────────────────────────────────────────────────────────────────

    @Test fun `a deeply nested answer is refused before Android's reader can run out of stack`() {
        val deep = "[".repeat(5_000) + "]".repeat(5_000)
        assertThrows(OpenMapFormatException::class.java) { PlaceSearch.parse(deep) }
        val deepObject = "{\"elements\":" + "[".repeat(5_000) + "]".repeat(5_000) + "}"
        assertThrows(OpenMapFormatException::class.java) { ShopSearch.parse(deepObject, vienna) }
        // Brackets inside a text do not count, and the ordinary answers are far from the limit.
        assertTrue(WorldText.nestingWithin("[{\"name\":\"" + "[".repeat(100) + "\\\"\"}]", WorldText.MAX_JSON_DEPTH))
        assertEquals(1, PlaceSearch.parse(legoland).size)
        assertFalse(WorldText.nestingWithin("[".repeat(WorldText.MAX_JSON_DEPTH + 1), WorldText.MAX_JSON_DEPTH))
        assertTrue(WorldText.nestingWithin("[".repeat(WorldText.MAX_JSON_DEPTH) + "]".repeat(WorldText.MAX_JSON_DEPTH), WorldText.MAX_JSON_DEPTH))
    }

    @Test fun `Sankt and St are the same word of a name`() {
        val stPoelten = WorldPlace("St. Pölten", GeoPoint(48.2047, 15.6256))
        assertEquals(listOf(stPoelten), PlaceSearch.matching("Sankt Pölten", listOf(stPoelten)))
        assertEquals(1, PlaceSearch.matching("St. Pölten", listOf(WorldPlace("Sankt Pölten", GeoPoint(48.2047, 15.6256)))).size)
        assertEquals(1, PlaceSearch.matching("Sankt Anton am Arlberg", listOf(WorldPlace("St. Anton am Arlberg", GeoPoint(47.13, 10.27)))).size)
        // Only as a word of its own: "Sanktuarium" stays what it is.
        assertTrue(PlaceSearch.matching("Sanktuarium", listOf(WorldPlace("Stuarium", vienna))).isEmpty())
    }

    @Test fun `the same name close by is one place and far away another`() {
        val city = WorldPlace("Paris", GeoPoint(48.8535, 2.3484))
        val boundary = WorldPlace("Paris", GeoPoint(48.8589, 2.3200))
        val texas = WorldPlace("Paris", GeoPoint(33.6609, -95.5555))
        assertEquals(listOf(city, texas), PlaceSearch.distinct(listOf(city, boundary, texas)))
        assertEquals(listOf(city), PlaceSearch.distinct(listOf(city, city)))
        assertEquals(2, PlaceSearch.distinct(listOf(city, WorldPlace("Paris Plage", GeoPoint(48.8536, 2.3485)))).size)
    }

    private fun shops(count: Int, cut: Boolean = false, remark: String? = null) =
        NearbyShops((1..count).map { NearbyShop("Laden $it", "supermarket", vienna, PostalAddress(), it * 100.0, "node", it.toLong()) },
            truncated = cut, remark = remark, cutByServer = cut)

    @Test fun `the nearest is searched wider when nothing is found and narrower when the server cut its answer`() {
        // Nothing within 500 m: 2 km, then 5 km, then the answer.
        assertEquals(2_000, ShopSearch.nextRadius(listOf(500), shops(0), nearestOnly = true))
        assertEquals(5_000, ShopSearch.nextRadius(listOf(500, 2_000), shops(0), nearestOnly = true))
        assertNull(ShopSearch.nextRadius(listOf(500, 2_000, 5_000), shops(0), nearestOnly = true))
        // Something found: that is the answer.
        assertNull(ShopSearch.nextRadius(listOf(500), shops(3), nearestOnly = true))
        // The server cut its answer by id: a third of the circle, never below the smallest.
        assertEquals(166, ShopSearch.nextRadius(listOf(500), shops(80, cut = true), nearestOnly = true))
        assertEquals(ShopSearch.MIN_RADIUS, ShopSearch.nextRadius(listOf(500, 120), shops(80, cut = true), nearestOnly = true))
        assertNull(ShopSearch.nextRadius(listOf(ShopSearch.MIN_RADIUS), shops(80, cut = true), nearestOnly = true))
        // After narrowing, an empty smaller circle is not widened again.
        assertNull(ShopSearch.nextRadius(listOf(500, 166), shops(0), nearestOnly = true))
        // A list of shops around is one query; an unfinished answer ends the search.
        assertNull(ShopSearch.nextRadius(listOf(500), shops(0), nearestOnly = false))
        assertNull(ShopSearch.nextRadius(listOf(500), shops(0, remark = "runtime error: Query timed out"), nearestOnly = true))
        assertNull(ShopSearch.nextRadius(emptyList(), shops(0), nearestOnly = true))
    }

    @Test fun `the answer is the last query that holds a shop`() {
        val wide = 500 to shops(80, cut = true)
        val narrowEmpty = 166 to shops(0)
        val narrow = 166 to shops(2)
        assertEquals(wide, ShopSearch.best(listOf(wide, narrowEmpty)))
        assertEquals(narrow, ShopSearch.best(listOf(wide, narrow)))
        assertEquals(narrowEmpty, ShopSearch.best(listOf(500 to shops(0), narrowEmpty)))
        assertNull(ShopSearch.best(emptyList()))
    }

    @Test fun `a cut answer and an unfinished one are told apart`() {
        val elements = (1..ShopSearch.SERVER_LIMIT).map { index ->
            node(index.toLong(), 48.2082 + index * 0.0005, 16.3738, JSONObject().put("name", "Laden $index").put("shop", "clothes"))
        }
        val full = ShopSearch.parse(answer(*elements.toTypedArray()), vienna)
        assertTrue(full.cutByServer)
        assertFalse(full.incomplete)
        val few = ShopSearch.parse(answer(*elements.take(ShopSearch.MAX_SHOPS + 5).toTypedArray()), vienna)
        assertTrue(few.truncated)
        assertFalse(few.cutByServer)
        val timedOut = ShopSearch.parse(JSONObject().put("elements", JSONArray()).put("remark",
            "runtime error: Query timed out in \"query\" at line 1 after 16 seconds.").toString(), vienna)
        assertTrue(timedOut.incomplete)
    }

    @Test fun `the own position leaves the device rounded to about a hundred metres`() {
        val exact = GeoPoint(48.208_174_3, 16.373_819_9)
        val sent = exact.coarse()
        assertEquals(GeoPoint(48.208, 16.374), sent)
        assertTrue(exact.distanceTo(sent) <= GeoPoint.COARSE_ERROR_METRES)
        // Anywhere on the Earth the rounding stays within the bound, also at the edges of the range.
        for (lat in listOf(-89.9996, -45.0004, 0.0005, 12.3456789, 89.9995))
            for (lon in listOf(-179.9996, -0.0005, 16.3735, 179.9995)) {
                val point = GeoPoint(lat, lon)
                assertTrue("$lat $lon", point.distanceTo(point.coarse()) <= GeoPoint.COARSE_ERROR_METRES)
            }
        assertEquals("48.2080", sent.latitudeText())
    }
}
