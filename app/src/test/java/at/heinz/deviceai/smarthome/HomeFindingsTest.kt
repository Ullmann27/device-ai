package at.heinz.deviceai.smarthome

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The findings of the review „pruefung:zuhause“ (board, 18.12.2026), one test each: what was wrong stays fixed.
 * Station lists are invented examples, not a real scan.
 */
class HomeFindingsTest {

    // ── (1) HIGH: a deeply nested reply must never reach the recursive JSON reader ─────────────────────────────

    @Test fun deeplyNestedRepliesAreRefusedBeforeTheyAreParsed() {
        val bomb = "{\"type\":\"response\",\"id\":\"1\",\"payload\":" + "[".repeat(3_000) + "]".repeat(3_000) + "}"
        assertFalse(HomeJson.depthWithin(bomb))
        assertNull(HomeJson.objectOrNull(bomb, 1_000_000))
        assertEquals(LgReply.Unreadable, LgWebOsMessages.reply(bomb))
        assertEquals(SamsungEvent.Unreadable, SamsungTvMessages.event("{\"event\":\"ms.channel.connect\",\"data\":" + "{\"a\":".repeat(500) +
            "1" + "}".repeat(500) + "}"))
        assertNull(SamsungTvMessages.deviceInfo("[".repeat(10_000)))
        // Exactly at the limit is fine, one deeper is not.
        assertTrue(HomeJson.depthWithin("[".repeat(HomeJson.MAX_DEPTH) + "]".repeat(HomeJson.MAX_DEPTH)))
        assertFalse(HomeJson.depthWithin("[".repeat(HomeJson.MAX_DEPTH + 1) + "]".repeat(HomeJson.MAX_DEPTH + 1)))
    }

    @Test fun bracketsInsideStringsAreNotCountedAndLenientFormsAreRefused() {
        assertTrue(HomeJson.depthWithin("""{"name":"[[[[{{{{","escaped":"a\"[[[","n":[1,2,{"x":null}]}"""))
        assertNotNull(HomeJson.objectOrNull("""{"name":"[[[[{{{{"}""", 1_000))
        // Forms only the lenient Android reader knows; a scanner could miscount brackets in them.
        listOf("{'a':'[[['}", "{\"a\":1;\"b\":2}", "{\"a\"=1}", "{\"a\":1 /* x */}", "{\"a\":1} # x", "{\"a\":x\"[\"}",
            "{\"a\":\"unterminated}", "{\"a\":1}}", "{\"a\":\"line\nbreak\"}").forEach {
            assertFalse(it, HomeJson.depthWithin(it))
        }
        assertNull(HomeJson.objectOrNull("[]", 100))
        assertNull(HomeJson.objectOrNull(null, 100))
        assertNull(HomeJson.objectOrNull("{\"a\":\"" + "x".repeat(200) + "\"}", 100))
    }

    // ── (2) MEDIUM: „SPORT1+“ is not „SPORT1“, „ATV+“ is not „ATV“ ───────────────────────────────────────────

    @Test fun aPlusMakesAnotherStation() {
        val list = listOf(TvChannel("s1", "20", "SPORT1"), TvChannel("s1p", "21", "SPORT1+"), TvChannel("a", "11", "ATV"),
            TvChannel("ap", "30", "ATV+"))
        assertEquals("s1", (TvChannels.byName("Sport eins", list) as TvChannelMatch.Found).channel.id)
        assertEquals("s1p", (TvChannels.byName("Sport 1 plus", list) as TvChannelMatch.Found).channel.id)
        assertEquals("a", (TvChannels.byName("ATV", list) as TvChannelMatch.Found).channel.id)
        assertEquals("ap", (TvChannels.byName("ATV plus", list) as TvChannelMatch.Found).channel.id)
        assertTrue(TvChannels.key("SPORT1+") != TvChannels.key("SPORT1"))
    }

    @Test fun numberWordsAreReadAsWholeWordsFirst() {
        // „dreizehn“ is 13, not „drei“ + „zehn“; „Pro Sieben“ and „ProSieben“ stay the same station.
        assertEquals("kanal13", TvChannels.key("Kanal dreizehn"))
        assertEquals(TvChannels.key("ProSieben"), TvChannels.key("Pro Sieben"))
        assertEquals(TvChannels.key("kabeleins"), TvChannels.key("Kabel 1"))
    }

    @Test fun aSpokenBeginningMustEndOnAWordOfTheListName() {
        val list = listOf(TvChannel("dw", "40", "Deutsche Welle"), TvChannel("st", "7", "ServusTV HD"),
            TvChannel("ard", "3", "ARD"), TvChannel("alpha", "41", "ARD alpha"), TvChannel("p7", "5", "ProSieben Austria"))
        // „Schalte um auf Deutsch“ is about a language, not „Deutsche Welle“.
        assertEquals(TvChannelMatch.None, TvChannels.byName("Deutsch", list))
        assertEquals(TvChannelMatch.None, TvChannels.byName("Servus", list))
        // A whole word with a country mark after it is the station; another word after it is asked back, never taken.
        assertEquals("p7", (TvChannels.byName("Pro Sieben", list) as TvChannelMatch.Found).channel.id)
        assertEquals("ard", (TvChannels.byName("ARD", list) as TvChannelMatch.Found).channel.id)
        assertTrue(TvChannels.byName("Deutsche", list) is TvChannelMatch.Ambiguous)
    }

    // ── (3) MEDIUM: power keeps its word order, questions are not orders ─────────────────────────────────────

    @Test fun powerNeedsTheTelevisionBeforeItsParticleAndAQuestionIsNoOrder() {
        listOf("Aus dem Fernseher", "An den Fernseher", "Ein Fernseher", "Fernseher aus?", "Ist der Fernseher an?",
            "Ist der Fernseher an", "Läuft der Fernseher", "Wie schalte ich den Fernseher ein", "Warum ist der Fernseher aus",
            "Wer hat den Fernseher eingeschaltet", "Kann man den Fernseher ausschalten?", "Hast du den Fernseher an",
            "Der Fernseher ist aus", "Aus mit dem Fernseher", "Schalte aus den Fernseher").forEach {
            assertNull(it, HomeCommandParser.parse(it))
        }
        assertEquals(HomeOrder(HomeCommand.PowerOn, HomeOrderStrength.NAMED), HomeCommandParser.parse("Kannst du den Fernseher einschalten?"))
        assertEquals(HomeOrder(HomeCommand.PowerOff, HomeOrderStrength.NAMED), HomeCommandParser.parse("Mach den Fernseher aus"))
        assertEquals(HomeOrder(HomeCommand.PowerOn, HomeOrderStrength.NAMED), HomeCommandParser.parse("Dreh den Fernseher auf"))
    }

    @Test fun homeScreenAndSourceMenuOnlyWithTheTelevisionNamed() {
        assertEquals(HomeOrder(HomeCommand.HomeScreen, HomeOrderStrength.NAMED), HomeCommandParser.parse("Fernseher Startseite"))
        assertEquals(HomeOrder(HomeCommand.HomeScreen, HomeOrderStrength.NAMED), HomeCommandParser.parse("Geh am Fernseher zur Startseite"))
        assertEquals(HomeOrder(HomeCommand.SourceMenu, HomeOrderStrength.NAMED), HomeCommandParser.parse("Quelle am Fernseher wechseln"))
        assertEquals(HomeOrder(HomeCommand.SourceHdmi(2), HomeOrderStrength.NAMED), HomeCommandParser.parse("Schalte auf HDMI 2"))
        // The app's own start page and an input field are not the television's.
        listOf("Geh zur Startseite", "Startseite", "Quelle wechseln", "Zeig die Quellen").forEach { assertNull(it, HomeCommandParser.parse(it)) }
        assertTrue(HomeCommandParser.mentionsTelevision("Schalte den TV auf ORF eins"))
        assertFalse(HomeCommandParser.mentionsTelevision("Schalte auf ServusTV"))
    }

    // ── low findings: LG replies, SSDP and the owner's address ───────────────────────────────────────────────

    @Test fun anLgResponseCountsOnlyWithoutAnError() {
        fun accepted(payload: String) = (LgWebOsMessages.reply("""{"type":"response","id":"5","payload":$payload}""") as LgReply.Response).accepted
        assertTrue(accepted("""{"returnValue":true}"""))
        assertTrue(accepted("""{"volume":12}"""))
        assertFalse(accepted("""{"returnValue":"true"}"""))
        assertFalse(accepted("""{"returnValue":true,"errorCode":-1}"""))
        assertFalse(accepted("""{"errorText":"denied"}"""))
        // The type and the key are text; a number in their place is not a registration.
        assertEquals(LgReply.Unreadable, LgWebOsMessages.reply("""{"type":"registered","payload":{"client-key":12345678901}}"""))
    }

    @Test fun lgStationNumbersAreReadAsTheSdkReadsThem() {
        val payload = JSONObject("""{"channelList":[{"channelId":"a","channelNumber":"4-1","channelName":"Vier"},
            {"channelId":"b","channelNumber":7,"channelName":"Sieben"},{"channelId":"c","channelNumber":8.0,"channelName":"Acht"},
            {"channelId":"d","channelNumber":8.5,"channelName":"Halb"},{"channelId":"e","channelNumber":-3,"channelName":"Minus"},
            {"channelId":"f","channelNumber":"1;2","channelName":"Kaputt|Name"}]}""")
        val channels = LgWebOsMessages.channels(payload)
        assertEquals(listOf("4-1", "7", "8", "", "", ""), channels.map { it.number })
        // Names lose the stage's separators.
        assertEquals("KaputtName", channels.last().name)
    }

    @Test fun ssdpRefusesC1ControlBytesAndNamesTheControlPoint() {
        val good = "HTTP/1.1 200 OK\r\nLOCATION: http://192.168.1.20:8001/\r\nST: upnp:rootdevice\r\nUSN: uuid:a::upnp:rootdevice\r\n\r\n"
        assertNotNull(SsdpMessages.parse(good.toByteArray(Charsets.ISO_8859_1), good.length, "192.168.1.20"))
        val c1 = good.replace("OK", "O\u0085K").toByteArray(Charsets.ISO_8859_1)
        assertNull(SsdpMessages.parse(c1, c1.size, "192.168.1.20"))
        assertTrue(String(SsdpMessages.search(SsdpMessages.ALL), Charsets.US_ASCII).contains("\r\nCPFN.UPNP.ORG: Continuum\r\n"))
    }

    @Test fun theOwnersAddressMustBeOneDevice() {
        assertNull(HomeDeviceCatalog.byOwner("Fernseher", HomeDeviceKind.TELEVISION, HomeAdapter.SONY_SIMPLE_IP, "192.168.1.0"))
        assertNull(HomeDeviceCatalog.byOwner("Fernseher", HomeDeviceKind.TELEVISION, HomeAdapter.SONY_SIMPLE_IP, "192.168.1.255"))
        assertNotNull(HomeDeviceCatalog.byOwner("Fernseher", HomeDeviceKind.TELEVISION, HomeAdapter.SONY_SIMPLE_IP, "192.168.1.20"))
        assertNull(HomeDeviceCatalog.hostAddress("8.8.8.8"))
    }

    @Test fun samsungIsRecognisedByItsOwnAnnouncement() {
        val text = ("HTTP/1.1 200 OK\r\nLOCATION: http://192.168.1.20:9197/dmr\r\nST: urn:samsung.com:device:RemoteControlReceiver:1\r\n" +
            "USN: uuid:0ee5e2a4-0000-0000-0000-000000000000::urn:samsung.com:device:RemoteControlReceiver:1\r\n\r\n").toByteArray()
        val device = HomeDeviceCatalog.fromSsdp(listOf(SsdpMessages.parse(text, text.size, "192.168.1.20")!!)).single()
        assertEquals(HomeAdapter.SAMSUNG_TIZEN, device.adapter)
        assertEquals(HomeDeviceKind.TELEVISION, device.kind)
        assertEquals(listOf(device), HomeDeviceCatalog.controllableTelevisions(listOf(device)))
    }

    @Test fun sonyHasHomeAndInputKeys() {
        val home = (SonySimpleIpMessages.request(HomeCommand.HomeScreen) as SonyRequest.Frames).frames.single()
        assertEquals("*SCIRCC0000000000000006\n", String(home, Charsets.US_ASCII))
        val input = (SonySimpleIpMessages.request(HomeCommand.SourceMenu) as SonyRequest.Frames).frames.single()
        assertEquals("*SCIRCC0000000000000101\n", String(input, Charsets.US_ASCII))
    }
}
