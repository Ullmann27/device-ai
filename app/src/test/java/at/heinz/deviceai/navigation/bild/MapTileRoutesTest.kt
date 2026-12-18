package at.heinz.deviceai.navigation.bild

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MapTileRoutesTest {
    private val version = "20261214_190122_pt"

    @Test fun theFourQuestionsAreUnderstood() {
        assertEquals(MapAsk.Status, MapTileRoutes.parse("/map/v1/status.json"))
        assertEquals(MapAsk.TileSet, MapTileRoutes.parse("/map/v1/planet.json"))
        assertEquals(MapAsk.Tile(version, 14, 8895, 5756), MapTileRoutes.parse("/map/v1/tiles/$version/14/8895/5756.pbf"))
        assertEquals(MapAsk.Tile(version, 0, 0, 0), MapTileRoutes.parse("/map/v1/tiles/$version/0/0/0.pbf"))
        assertEquals(MapAsk.Glyphs("Noto Sans Bold", 256), MapTileRoutes.parse("/map/v1/fonts/Noto Sans Bold/256-511.pbf"))
    }

    @Test fun everythingElseIsRefusedBeforeAnyNetwork() {
        listOf(
            null, "", "/map/v1/", "/map/v2/status.json", "/assets/continuum-command03/status.json",
            "/map/v1/status.json/", "/map/v1//status.json", "/map/v1/../status.json", "/map/v1/./planet.json",
            "/map/v1/tiles/$version/15/0/0.pbf",            // above the data set's zoom
            "/map/v1/tiles/$version/2/4/0.pbf",             // x outside 2^z
            "/map/v1/tiles/$version/2/0/4.pbf",             // y outside 2^z
            "/map/v1/tiles/$version/02/0/0.pbf",            // no leading zeros
            "/map/v1/tiles/$version/-1/0/0.pbf",
            "/map/v1/tiles/$version/1/0/0.png",
            "/map/v1/tiles/$version/1/0/0",
            "/map/v1/tiles/latest/1/0/0.pbf",               // no version, no other set
            "/map/v1/tiles/../../etc/1/0/0.pbf",
            "/map/v1/fonts/Comic Sans/0-255.pbf",           // not one of the style's fonts
            "/map/v1/fonts/Noto Sans Regular/1-256.pbf",    // not a block of 256
            "/map/v1/fonts/Noto Sans Regular/0-511.pbf",
            "/map/v1/fonts/Noto Sans Regular/65536-65791.pbf",
            "/map/v1/fonts/Noto Sans Regular/0-255.json",
            "/map/v1/" + "a".repeat(200)
        ).forEach { assertNull("refused: $it", MapTileRoutes.parse(it)) }
    }

    @Test fun eachQuestionHasExactlyOneAddressAtTheTileHost() {
        assertNull(MapTileRoutes.upstream(MapAsk.Status))
        assertEquals("https://tiles.openfreemap.org/planet", MapTileRoutes.upstream(MapAsk.TileSet))
        assertEquals("https://tiles.openfreemap.org/planet/$version/14/8895/5756.pbf",
            MapTileRoutes.upstream(MapAsk.Tile(version, 14, 8895, 5756)))
        assertEquals("https://tiles.openfreemap.org/fonts/Noto%20Sans%20Regular/0-255.pbf",
            MapTileRoutes.upstream(MapAsk.Glyphs("Noto Sans Regular", 0)))
    }

    @Test fun theTileSetIsPointedAtTheChannelAndReduced() {
        val upstream = JSONObject()
            .put("tilejson", "3.0.0")
            .put("tiles", org.json.JSONArray().put("https://tiles.openfreemap.org/planet/$version/{z}/{x}/{y}.pbf"))
            .put("minzoom", 0).put("maxzoom", 14)
            .put("bounds", org.json.JSONArray(listOf(-180, -85.0511, 180, 85.0511)))
            .put("vector_layers", org.json.JSONArray().put(JSONObject().put("id", "water")))
            .put("attribution", "<a href=\"https://example.invalid\">elsewhere</a>")
        val local = JSONObject(MapTileRoutes.localTileSet(upstream.toString())!!)
        assertEquals("cnmap://tiles/$version/{z}/{x}/{y}.pbf", local.getJSONArray("tiles").getString(0))
        assertEquals(1, local.getJSONArray("tiles").length())
        assertEquals(14, local.getInt("maxzoom"))
        assertEquals(MapTileRoutes.ATTRIBUTION, local.getString("attribution"))
        assertEquals(4, local.getJSONArray("bounds").length())
        assertTrue("no other field of the server passes", local.keys().asSequence().toSet() == setOf("tilejson", "tiles", "minzoom", "maxzoom", "attribution", "bounds"))
    }

    @Test fun aTileSetPointingElsewhereIsRefused() {
        listOf(
            "https://tiles.example.invalid/planet/$version/{z}/{x}/{y}.pbf",
            "http://tiles.openfreemap.org/planet/$version/{z}/{x}/{y}.pbf",
            "https://tiles.openfreemap.org/other/$version/{z}/{x}/{y}.pbf",
            "https://tiles.openfreemap.org/planet/$version/{z}/{x}/{y}.pbf?redirect=https://example.invalid",
            "https://tiles.openfreemap.org.example.invalid/planet/$version/{z}/{x}/{y}.pbf"
        ).forEach { address ->
            val body = JSONObject().put("tiles", org.json.JSONArray().put(address)).toString()
            assertNull("refused: $address", MapTileRoutes.localTileSet(body))
        }
        assertNull(MapTileRoutes.localTileSet("not json"))
        assertNull(MapTileRoutes.localTileSet("{}"))
        assertNull(MapTileRoutes.localTileSet("{\"tiles\":[]}"))
    }

    @Test fun zoomOfTheSetStaysWithinTheData() {
        val body = JSONObject().put("tiles", org.json.JSONArray().put("https://tiles.openfreemap.org/planet/$version/{z}/{x}/{y}.pbf"))
            .put("minzoom", -3).put("maxzoom", 22).toString()
        val local = JSONObject(MapTileRoutes.localTileSet(body)!!)
        assertEquals(0, local.getInt("minzoom"))
        assertEquals(14, local.getInt("maxzoom"))
    }
}
