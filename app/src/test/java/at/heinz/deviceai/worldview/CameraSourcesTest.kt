package at.heinz.deviceai.worldview

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class CameraSourcesTest {
    private val now = 1_800_000_000_000L
    private val minute = 60_000L
    private val hour = 60 * minute
    private val lima = GeoPoint(-12.0464, -77.0428)

    /** A provider of the first kind for the order of kinds; the app itself lists none until its terms are read. */
    private val official = CameraProvider("road_agency", "Straßenverwaltung", CameraSourceKind.OFFICIAL, setOf("verkehr.example.org"),
        credit = "Bild: Straßenverwaltung", termsUrl = "https://verkehr.example.org/nutzung", imageMustLink = false,
        needsKey = false, analysisAllowed = true)
    private val known = CameraProviders.all + official

    private fun windy(id: String = "1234", title: String = "Lima – Miraflores", point: GeoPoint? = lima, updated: Long? = now - 10 * minute,
                      active: Boolean = true, player: String? = "https://webcams.windy.com/webcams/public/embed/player/$id/day",
                      image: String? = "https://images-webcams.windy.com/34/$id/current/preview/$id.jpg?token=abc",
                      validUntil: Long? = now + 10 * minute, embeddable: Boolean = true) =
        CameraSource(CameraProviders.WINDY, id, title, "https://www.windy.com/webcams/$id", player, image, point, "pe", active,
            updated, validUntil, embeddable)

    private fun stream(id: String = "abcDEF12345", title: String = "Lima Live", embeddable: Boolean = true) =
        CameraSource(CameraProviders.YOUTUBE_LIVE, id, title, "https://www.youtube.com/watch?v=$id",
            "https://www.youtube-nocookie.com/embed/$id", null, null, null, true, null, null, embeddable)

    private fun road(id: String = "a1", title: String = "A1 Knoten Linz", point: GeoPoint? = GeoPoint(48.25, 14.3), updated: Long? = now - minute) =
        CameraSource(official, id, title, "https://verkehr.example.org/kamera/$id", null, "https://verkehr.example.org/bild/$id.jpg",
            point, "at", true, updated, now + hour, false)

    // ── admission ───────────────────────────────────────────────────────────────────────────────────────────

    @Test fun `a camera of a provider with read terms is admitted`() {
        assertNull(CameraSources.refusal(windy()))
        assertNull(CameraSources.refusal(stream()))
        assertNull(CameraSources.refusal(road(), known))
    }

    @Test fun `a provider whose terms were not read delivers nothing`() {
        assertEquals("Quelle ohne geprüfte Nutzungsbedingungen", CameraSources.refusal(road()))
        // Looking like a known provider is not being it.
        val fake = CameraProviders.WINDY.copy(hosts = setOf("windy.com", "example.net"))
        assertNotNull(CameraSources.refusal(windy().copy(provider = fake, pageUrl = "https://example.net/cam")))
    }

    @Test fun `addresses that look like unsecured cameras are refused whatever the provider says`() {
        val refused = listOf(
            "http://www.windy.com/webcams/1",                    // not encrypted
            "https://83.12.44.7/mjpg/video.mjpg",                // a bare address
            "https://83.12.44.7:8080/cam",                       // address and port
            "https://www.windy.com:8081/webcams/1",              // unusual port
            "https://admin:admin@www.windy.com/webcams/1",       // credentials
            "https://[2001:db8::1]/video",                       // IPv6 literal
            "https://2130706433/video",                          // an address written as one number
            "https://localhost/cam",                             // no public name
            "https://www.windy.com.example.net/webcams/1",       // provider name as a prefix
            "https://notwindy.com/webcams/1",                    // provider name as a suffix of another name
            "https://www.insecam.org/en/view/1",                 // a directory of unsecured cameras
            "rtsp://www.windy.com/stream",                       // another protocol
            "https://www.windy.com/web cams/1",                  // white space
            "https://www.windy.com/webcams/1\u0000",             // control character
            "https://www.wíndy.com/webcams/1",                   // look-alike letter
            "https://www.windy.com\\@example.net/",              // backslash trick
            "//www.windy.com/webcams/1", "", " ", "javascript:alert(1)", "file:///sdcard/x.jpg",
            "https://www.windy.com/" + "a".repeat(3_000))
        for (url in refused) assertNotNull(url, CameraSources.urlRefusal(url, CameraProviders.WINDY))
        // The directory stays refused even if somebody lists it as a provider host.
        val careless = official.copy(hosts = setOf("insecam.org"))
        assertEquals("Verzeichnis ungesicherter Kameras", CameraSources.urlRefusal("https://www.insecam.org/en/view/1", careless))
        // And the good forms pass.
        for (url in listOf("https://www.windy.com/webcams/1", "https://windy.com/x", "HTTPS://WWW.WINDY.COM/x", "https://www.windy.com:443/x",
            "https://images-webcams.windy.com/1/full/1.jpg?token=x&y=1"))
            assertNull(url, CameraSources.urlRefusal(url, CameraProviders.WINDY))
    }

    @Test fun `every address of a source is checked, not only its page`() {
        assertNotNull(CameraSources.refusal(windy(player = "https://evil.example.net/player")))
        assertNotNull(CameraSources.refusal(windy(image = "https://83.12.44.7/snapshot.jpg")))
        assertNotNull(CameraSources.refusal(windy().copy(pageUrl = "http://www.windy.com/webcams/1234")))
        assertNotNull(CameraSources.refusal(windy(id = "../../x")))
        assertNotNull(CameraSources.refusal(windy(id = "")))
        assertNotNull(CameraSources.refusal(windy(title = " \u200B\u0000 ")))
        assertNotNull(CameraSources.refusal(windy(id = "x".repeat(65))))
    }

    @Test fun `a broadcast that is not released for embedding is refused`() {
        assertEquals("Übertragung ist nicht zum Einbetten freigegeben", CameraSources.refusal(stream(embeddable = false)))
        assertNotNull(CameraSources.refusal(stream().copy(playerUrl = null)))
    }

    @Test fun `a provider entry itself has to be well formed`() {
        assertThrows(IllegalArgumentException::class.java) { official.copy(hosts = emptySet()) }
        assertThrows(IllegalArgumentException::class.java) { official.copy(hosts = setOf("10.0.0.1")) }
        assertThrows(IllegalArgumentException::class.java) { official.copy(hosts = setOf("Example.org")) }
        assertThrows(IllegalArgumentException::class.java) { official.copy(hosts = setOf("localhost")) }
        assertThrows(IllegalArgumentException::class.java) { official.copy(termsUrl = "http://example.org/terms") }
        assertThrows(IllegalArgumentException::class.java) { official.copy(id = "Bad Id") }
        assertThrows(IllegalArgumentException::class.java) { official.copy(credit = " ") }
        for (provider in CameraProviders.all) {
            assertTrue(provider.id, provider.termsUrl.startsWith("https://") && provider.credit.isNotBlank())
            // No listed provider allows analysing its pictures; counting on them stays off.
            assertFalse(provider.id, provider.analysisAllowed)
        }
    }

    // ── counting on a camera picture ────────────────────────────────────────────────────────────────────────

    @Test fun `persons are only counted where the provider's terms allow analysing the picture`() {
        assertTrue(CameraSources.countRefusal(windy())!!.contains("Windy Webcams"))
        assertTrue(CameraSources.countRefusal(stream())!!.contains("YouTube Live"))
        assertNull(CameraSources.countRefusal(road(), known))
        // A refused source is refused for counting with the same reason.
        assertEquals("Quelle ohne geprüfte Nutzungsbedingungen", CameraSources.countRefusal(road()))
    }

    // ── how a camera may be shown ───────────────────────────────────────────────────────────────────────────

    @Test fun `player, linked still picture or link only`() {
        assertEquals(CameraShow.PLAYER, CameraSources.show(windy(), now))
        assertEquals(CameraShow.STILL_LINKED, CameraSources.show(windy(embeddable = false), now))
        assertEquals(CameraShow.STILL_LINKED, CameraSources.show(windy(player = null), now))
        // A picture address that expires within the margin, has expired or has no known end is not loaded.
        assertEquals(CameraShow.LINK, CameraSources.show(windy(player = null, validUntil = now + CameraSources.IMAGE_MARGIN_MILLIS - 1), now))
        assertEquals(CameraShow.STILL_LINKED, CameraSources.show(windy(player = null, validUntil = now + CameraSources.IMAGE_MARGIN_MILLIS), now))
        assertEquals(CameraShow.LINK, CameraSources.show(windy(player = null, validUntil = now - 1), now))
        assertEquals(CameraShow.LINK, CameraSources.show(windy(player = null, validUntil = null), now))
        assertEquals(CameraShow.LINK, CameraSources.show(windy(player = null, image = null), now))
        assertEquals(CameraShow.LINK, CameraSources.show(windy(player = null, validUntil = Long.MIN_VALUE), now))
    }

    // ── order ───────────────────────────────────────────────────────────────────────────────────────────────

    @Test fun `official before service before broadcast`() {
        val ranked = CameraSources.rank(listOf(stream(), windy(), road()), lima, now, providers = known)
        assertEquals(listOf(CameraSourceKind.OFFICIAL, CameraSourceKind.PROVIDER, CameraSourceKind.EMBEDDABLE_STREAM),
            ranked.map { it.source.provider.kind })
        // Without the test provider the official camera is not there at all.
        assertEquals(listOf("windy", "youtube_live"), CameraSources.rank(listOf(stream(), windy(), road()), lima, now).map { it.source.provider.id })
    }

    @Test fun `fresh before stale before unknown, then near before far`() {
        val near = GeoPoint(-12.05, -77.04)
        val far = GeoPoint(-13.5, -72.0)
        val sources = listOf(
            windy("5", "Alt und nah", near, now - 30 * hour),
            windy("4", "Unbekannt und nah", near, null),
            windy("3", "Heute und nah", near, now - 5 * hour),
            windy("2", "Frisch und fern", far, now - 20 * minute),
            windy("1", "Frisch und nah", near, now - 50 * minute),
            windy("6", "Zukunft", near, now + hour))
        // Within the hour (near, then far), within the day, then old, unknown and a time in the future by their titles.
        assertEquals(listOf("1", "2", "3", "5", "4"), CameraSources.rank(sources, lima, now).map { it.source.id })
        assertEquals(listOf("5", "4", "6"), CameraSources.rank(sources.filter { it.id in setOf("4", "5", "6") }, lima, now).map { it.source.id })
    }

    @Test fun `distance and age are reported with the camera`() {
        val ranked = CameraSources.rank(listOf(windy(point = GeoPoint(-12.0464, -77.0328), updated = now - 12 * minute)), lima, now).single()
        assertEquals(1_087.0, ranked.distanceMetres!!, 15.0)
        assertEquals(12 * minute, ranked.ageMillis)
        assertEquals(CameraShow.PLAYER, ranked.show)
        val unknown = CameraSources.rank(listOf(windy(point = null, updated = null)), lima, now).single()
        assertNull(unknown.distanceMetres)
        assertNull(unknown.ageMillis)
        assertNull(CameraSources.rank(listOf(windy()), null, now).single().distanceMetres)
        // A time in the future is not an age.
        assertNull(CameraSources.rank(listOf(windy(updated = now + hour)), lima, now).single().ageMillis)
    }

    @Test fun `stopped, refused and repeated cameras are not ranked and the list is bounded`() {
        val sources = listOf(windy("1"), windy("1", title = "Doppelt"), windy("2", active = false),
            windy("3", player = "https://evil.example.net/p"), stream(embeddable = false), road())
        assertEquals(listOf("1"), CameraSources.rank(sources, lima, now).map { it.source.id })
        val many = (1..2_000).map { windy(it.toString(), "Kamera $it") }
        assertEquals(CameraSources.MAX_RANKED, CameraSources.rank(many, lima, now).size)
        assertEquals(CameraSources.MAX_RANKED, CameraSources.rank(many, lima, now, max = 1_000).size)
        assertEquals(2, CameraSources.rank(many, lima, now, max = 2).size)
        assertTrue(CameraSources.rank(many, lima, now, max = -3).isEmpty())
        assertTrue(CameraSources.rank(emptyList(), lima, now).isEmpty())
    }

    @Test fun `the order does not depend on the order of the input`() {
        val sources = (1..12).map { index ->
            windy(index.toString(), "Kamera ${index % 4}", GeoPoint(-12.0 - index * 0.01, -77.0), now - (index % 3) * 10 * hour)
        }
        val expected = CameraSources.rank(sources, lima, now).map { it.source.id }
        repeat(20) { round -> assertEquals(expected, CameraSources.rank(sources.shuffled(java.util.Random(round.toLong())), lima, now).map { it.source.id }) }
    }

    @Test fun `the age of a picture in words`() {
        assertEquals("gerade eben", CameraSources.ageText(0))
        assertEquals("gerade eben", CameraSources.ageText(59_999))
        assertEquals("vor 1 Minute", CameraSources.ageText(minute))
        assertEquals("vor 12 Minuten", CameraSources.ageText(12 * minute + 5))
        assertEquals("vor 59 Minuten", CameraSources.ageText(59 * minute))
        assertEquals("vor 1 Stunde", CameraSources.ageText(hour))
        assertEquals("vor 2 Stunden", CameraSources.ageText(2 * hour))
        assertEquals("vor 47 Stunden", CameraSources.ageText(47 * hour + 59 * minute))
        assertEquals("vor 2 Tagen", CameraSources.ageText(48 * hour))
        assertNull(CameraSources.ageText(null))
        assertNull(CameraSources.ageText(-1))
        assertEquals("vor 106751991167 Tagen", CameraSources.ageText(Long.MAX_VALUE))
    }

    @Test fun `the search in YouTube's own app carries only the place's name`() {
        val search = CameraSources.appSearch("Peru")!!
        assertEquals(CameraProviders.YOUTUBE_LIVE, search.provider)
        assertEquals("Peru live webcam", search.words)
        assertEquals("Rio de Janeiro live webcam", CameraSources.appSearch("  Rio   de Janeiro ")!!.words)
        // A name of brackets or of one letter leaves nothing to search for; markup never goes along.
        assertNull(CameraSources.appSearch("[[ ]]"))
        assertNull(CameraSources.appSearch("x"))
        assertFalse(CameraSources.appSearch("Lima <b>|</b>")!!.words.contains("<"))
        assertTrue(CameraSources.appSearch("y".repeat(500))!!.words.length <= 60 + " live webcam".length)
    }
}
