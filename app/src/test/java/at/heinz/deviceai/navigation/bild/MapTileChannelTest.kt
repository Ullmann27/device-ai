package at.heinz.deviceai.navigation.bild

import at.heinz.deviceai.cognitive.InternetAccessMode
import org.json.JSONObject
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MapTileChannelTest {
    private val version = "20261214_190122_pt"
    private val tile = "/map/v1/tiles/$version/14/8895/5756.pbf"
    private val tileAddress = "https://tiles.openfreemap.org/planet/$version/14/8895/5756.pbf"
    private val tileBytes = byteArrayOf(0x1a, 0x02, 0x08, 0x01)

    private class Rig(var mode: InternetAccessMode = InternetAccessMode.ALWAYS_ON, perMinute: Int = 240) {
        var clock = 1_000L
        val asked = mutableListOf<String>()
        val answers = mutableMapOf<String, MapUpstream?>()
        val channel = MapTileChannel(mode = { mode }, fetch = { address -> asked += address; answers[address] },
            now = { clock }, perMinute = perMinute)
    }

    private fun state(rig: Rig) = JSONObject(String(rig.channel.serve("/map/v1/status.json").body, Charsets.UTF_8))

    @Test fun withoutADriveNothingIsFetched() {
        val rig = Rig()
        rig.answers[tileAddress] = MapUpstream(200, tileBytes)
        assertEquals("idle", state(rig).getString("state"))
        assertEquals(403, rig.channel.serve(tile).status)
        assertTrue(rig.asked.isEmpty())
    }

    @Test fun theOwnersInternetSwitchDecides() {
        val rig = Rig()
        rig.answers[tileAddress] = MapUpstream(200, tileBytes)
        rig.channel.navigation(true)

        rig.mode = InternetAccessMode.OFF
        assertEquals("off", state(rig).getString("state"))
        assertEquals(403, rig.channel.serve(tile).status)

        rig.mode = InternetAccessMode.ASK
        assertEquals("ask", state(rig).getString("state"))
        assertEquals(403, rig.channel.serve(tile).status)
        assertTrue("asking means no tile without the owner's yes", rig.asked.isEmpty())

        rig.mode = InternetAccessMode.ALWAYS_ON
        assertEquals("on", state(rig).getString("state"))
        val answer = rig.channel.serve(tile)
        assertEquals(200, answer.status)
        assertEquals(MapTileChannel.PROTOBUF, answer.mime)
        assertArrayEquals(tileBytes, answer.body)
        assertEquals(listOf(tileAddress), rig.asked)
    }

    @Test fun aYesForTheDriveEndsWithTheDrive() {
        val rig = Rig(InternetAccessMode.ASK)
        rig.answers[tileAddress] = MapUpstream(200, tileBytes)
        rig.channel.grantForDrive()                                 // no drive yet: ignored
        rig.channel.navigation(true)
        assertEquals(403, rig.channel.serve(tile).status)
        rig.channel.grantForDrive()
        assertEquals(200, rig.channel.serve(tile).status)
        rig.channel.navigation(false)
        rig.channel.navigation(true)
        assertEquals("ask", state(rig).getString("state"))
        assertEquals(403, rig.channel.serve("/map/v1/tiles/$version/14/8895/5757.pbf").status)
    }

    @Test fun aSwitchOfTheInternetModeEndsTheYesForTheDrive() {
        var mode = InternetAccessMode.ASK
        var switches = 0L
        val asked = mutableListOf<String>()
        val channel = MapTileChannel(mode = { mode }, fetch = { asked += it; MapUpstream(200, tileBytes) }, now = { 1_000L },
            modeRevision = { switches })
        channel.navigation(true)
        channel.grantForDrive(switches)
        assertEquals(MapAccess.ON, channel.access())
        // "Fragen" → "Aus": off at once.
        mode = InternetAccessMode.OFF; switches++
        assertEquals(MapAccess.INTERNET_OFF, channel.access())
        // Back on "Fragen": the old yes is gone – also when the drive's display hands it over again.
        mode = InternetAccessMode.ASK; switches++
        assertEquals(MapAccess.ASK, channel.access())
        channel.grantForDrive(0L)
        assertEquals(MapAccess.ASK, channel.access())
        assertEquals(403, channel.serve(tile).status)
        assertTrue(asked.isEmpty())
        // A new yes, given in this mode, opens it again.
        channel.grantForDrive(switches)
        assertEquals(MapAccess.ON, channel.access())
        assertEquals(200, channel.serve(tile).status)
        // "Immer" in between ends it as well; a yes without its number (an older display) never counts.
        mode = InternetAccessMode.ALWAYS_ON; switches++
        assertEquals(MapAccess.ON, channel.access())
        mode = InternetAccessMode.ASK; switches++
        assertEquals(MapAccess.ASK, channel.access())
        channel.grantForDrive(-1L)
        assertEquals(MapAccess.ASK, channel.access())
    }

    @Test fun statusIsAnsweredLocallyWithTheAttribution() {
        val rig = Rig()
        rig.channel.navigation(true)
        val status = state(rig)
        assertEquals(MapTileRoutes.ATTRIBUTION, status.getString("attribution"))
        assertEquals(14, status.getInt("maxzoom"))
        assertTrue(rig.asked.isEmpty())
    }

    @Test fun unknownQuestionsAreRefusedWithoutNetwork() {
        val rig = Rig()
        rig.channel.navigation(true)
        listOf("/map/v1/tiles/$version/15/0/0.pbf", "/map/v1/../assets/x", "/map/v1/fonts/Other/0-255.pbf", null)
            .forEach { assertEquals(404, rig.channel.serve(it).status) }
        assertTrue(rig.asked.isEmpty())
    }

    @Test fun aTileIsFetchedOnceAndThenServedFromMemory() {
        val rig = Rig()
        rig.answers[tileAddress] = MapUpstream(200, tileBytes)
        rig.channel.navigation(true)
        repeat(3) { assertEquals(200, rig.channel.serve(tile).status) }
        assertEquals(1, rig.asked.size)
    }

    @Test fun answersOfTheServerAreBounded() {
        val rig = Rig()
        rig.channel.navigation(true)
        rig.answers[tileAddress] = MapUpstream(404, ByteArray(0))
        assertEquals("a tile outside the data is empty, not an error", 204, rig.channel.serve(tile).status)
        val other = "/map/v1/tiles/$version/14/8895/5757.pbf"
        rig.answers["https://tiles.openfreemap.org/planet/$version/14/8895/5757.pbf"] = MapUpstream(500, ByteArray(0))
        assertEquals(502, rig.channel.serve(other).status)
        val big = "/map/v1/tiles/$version/14/8895/5758.pbf"
        rig.answers["https://tiles.openfreemap.org/planet/$version/14/8895/5758.pbf"] =
            MapUpstream(200, ByteArray(MapTileChannel.MAX_BYTES + 1))
        assertEquals(502, rig.channel.serve(big).status)
        assertEquals("no answer (offline, timeout)", 502, rig.channel.serve("/map/v1/tiles/$version/14/8895/5759.pbf").status)
    }

    @Test fun theTileSetIsRewrittenAndKeptForHalfAnHour() {
        val rig = Rig()
        rig.channel.navigation(true)
        rig.answers["https://tiles.openfreemap.org/planet"] = MapUpstream(200,
            JSONObject().put("tiles", org.json.JSONArray().put("https://tiles.openfreemap.org/planet/$version/{z}/{x}/{y}.pbf"))
                .put("maxzoom", 14).toString().toByteArray())
        val first = rig.channel.serve("/map/v1/planet.json")
        assertEquals(200, first.status)
        assertEquals("cnmap://tiles/$version/{z}/{x}/{y}.pbf",
            JSONObject(String(first.body, Charsets.UTF_8)).getJSONArray("tiles").getString(0))
        rig.clock += 10 * 60_000L
        rig.channel.serve("/map/v1/planet.json")
        assertEquals(1, rig.asked.size)
        rig.clock += 25 * 60_000L
        rig.channel.serve("/map/v1/planet.json")
        assertEquals(2, rig.asked.size)
    }

    @Test fun aTileSetPointingElsewhereIsNotPassedOn() {
        val rig = Rig()
        rig.channel.navigation(true)
        rig.answers["https://tiles.openfreemap.org/planet"] = MapUpstream(200,
            "{\"tiles\":[\"https://tiles.example.invalid/{z}/{x}/{y}.pbf\"]}".toByteArray())
        assertEquals(502, rig.channel.serve("/map/v1/planet.json").status)
    }

    @Test fun atMostTheBudgetPerMinuteGoesOut() {
        val rig = Rig(perMinute = 3)
        rig.channel.navigation(true)
        val asks = (0 until 5).map { "/map/v1/tiles/$version/14/8895/${5700 + it}.pbf" }
        asks.forEach { rig.answers["https://tiles.openfreemap.org/planet/$version/14/8895/${it.substringAfterLast('/')}"] = MapUpstream(200, tileBytes) }
        val statuses = asks.map { rig.channel.serve(it).status }
        assertEquals(listOf(200, 200, 200, 429, 429), statuses)
        assertEquals(3, rig.asked.size)
        rig.clock += 60_000L
        assertEquals(200, rig.channel.serve(asks[3]).status)
    }

    @Test fun aTileArrivingAfterTheDriveEndedIsNotShown() {
        val rig = Rig()
        lateinit var channel: MapTileChannel
        channel = MapTileChannel(mode = { InternetAccessMode.ALWAYS_ON },
            fetch = { channel.navigation(false); MapUpstream(200, tileBytes) }, now = { rig.clock })
        channel.navigation(true)
        assertEquals(403, channel.serve(tile).status)
    }

    @Test fun theMemoryIsBoundedByBytes() {
        val cache = MapTileCache(maxBytes = 10)
        cache.put("a", ByteArray(4)); cache.put("b", ByteArray(4))
        cache.get("a")                                              // a was used last
        cache.put("c", ByteArray(4))
        assertEquals(2, cache.size())
        assertEquals(8, cache.bytes())
        assertTrue(cache.get("b") == null && cache.get("a") != null && cache.get("c") != null)
        cache.put("huge", ByteArray(11))
        assertTrue(cache.get("huge") == null)
    }
}
