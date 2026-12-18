package at.heinz.deviceai.smarthome

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Samsung's remote-control channel as the open implementations describe it; addresses and tokens are invented. */
class SamsungTvMessagesTest {
    private val tv = LocalIpv4.parse("192.168.1.20")!!

    @Test fun theChannelAddressNamesTheAppInBase64AndAddsTheToken() {
        // „Continuum“ in Base64 is „Q29udGludXVt“; no padding, so nothing needs URL encoding here.
        assertEquals("wss://192.168.1.20:8002/api/v2/channels/samsung.remote.control?name=Q29udGludXVt",
            SamsungTvMessages.remoteUrl(tv, null))
        assertEquals("wss://192.168.1.20:8002/api/v2/channels/samsung.remote.control?name=Q29udGludXVt&token=12345678",
            SamsungTvMessages.remoteUrl(tv, "12345678"))
        listOf("", "a&b=c", "x y", "a".repeat(65), "tok/en").forEach {
            assertFalse(it, SamsungTvMessages.validToken(it))
            assertTrue(it, runCatching { SamsungTvMessages.remoteUrl(tv, it) }.isFailure)
        }
    }

    @Test fun aKeyIsOneClickOfTheRemoteAndOnlyKnownKeysAreSent() {
        val key = JSONObject(SamsungTvMessages.key("KEY_VOLUP"))
        assertEquals("ms.remote.control", key.getString("method"))
        val params = key.getJSONObject("params")
        assertEquals("Click", params.getString("Cmd"))
        assertEquals("KEY_VOLUP", params.getString("DataOfCmd"))
        assertEquals("false", params.getString("Option"))
        assertEquals("SendRemoteKey", params.getString("TypeOfRemote"))
        listOf("KEY_FACTORY", "KEY_POWEROFF", "KEY_VOLUP\"", "").forEach {
            assertTrue(it, runCatching { SamsungTvMessages.key(it) }.isFailure)
        }
    }

    @Test fun everyOrderHasAnHonestRequest() {
        assertEquals(SamsungRequest.Power(true), SamsungTvMessages.request(HomeCommand.PowerOn))
        assertEquals(SamsungRequest.Power(false), SamsungTvMessages.request(HomeCommand.PowerOff))
        assertEquals(SamsungRequest.Keys(listOf("KEY_1", "KEY_0", "KEY_3", "KEY_ENTER")), SamsungTvMessages.request(HomeCommand.ChannelNumber(103)))
        assertEquals(SamsungRequest.Keys(listOf("KEY_CHUP")), SamsungTvMessages.request(HomeCommand.ChannelUp))
        assertEquals(SamsungRequest.Keys(listOf("KEY_CHDOWN")), SamsungTvMessages.request(HomeCommand.ChannelDown))
        assertEquals(SamsungRequest.Keys(listOf("KEY_VOLUP")), SamsungTvMessages.request(HomeCommand.VolumeUp))
        assertEquals(SamsungRequest.Keys(listOf("KEY_VOLDOWN")), SamsungTvMessages.request(HomeCommand.VolumeDown))
        assertEquals(SamsungRequest.Keys(listOf("KEY_MUTE")), SamsungTvMessages.request(HomeCommand.Mute(true)))
        assertEquals(SamsungRequest.Keys(listOf("KEY_HOME")), SamsungTvMessages.request(HomeCommand.HomeScreen))
        assertEquals(SamsungRequest.Keys(listOf("KEY_SOURCE")), SamsungTvMessages.request(HomeCommand.SourceMenu))
        // What the remote cannot do is said, not faked.
        listOf(HomeCommand.ChannelName("ORF eins"), HomeCommand.VolumeSet(20), HomeCommand.SourceHdmi(2)).forEach {
            val request = SamsungTvMessages.request(it)
            assertTrue("$it", request is SamsungRequest.Unsupported && request.reason.endsWith("."))
        }
        // Every key a request can produce is in the allowlist.
        (0..9999).forEach { number ->
            (SamsungTvMessages.request(HomeCommand.ChannelNumber(number)) as SamsungRequest.Keys).keys.forEach {
                assertTrue(it in SamsungTvMessages.KEYS)
            }
        }
    }

    @Test fun eventsAreReadByNameAndEverythingElseIsIgnoredOrUnreadable() {
        assertEquals(SamsungEvent.Connected("98765432"),
            SamsungTvMessages.event("""{"event":"ms.channel.connect","data":{"id":"x","token":"98765432","clients":[]}}"""))
        assertEquals(SamsungEvent.Connected(null), SamsungTvMessages.event("""{"event":"ms.channel.connect","data":{}}"""))
        // A token that is not one is not stored; a number in its place is not a token.
        assertEquals(SamsungEvent.Connected(null), SamsungTvMessages.event("""{"event":"ms.channel.connect","data":{"token":"a b"}}"""))
        assertEquals(SamsungEvent.Connected(null), SamsungTvMessages.event("""{"event":"ms.channel.connect","data":{"token":12345}}"""))
        assertEquals(SamsungEvent.Unauthorized, SamsungTvMessages.event("""{"event":"ms.channel.unauthorized"}"""))
        assertEquals(SamsungEvent.TimedOut, SamsungTvMessages.event("""{"event":"ms.channel.timeOut"}"""))
        assertEquals(SamsungEvent.Error("unrecognized method value"),
            SamsungTvMessages.event("""{"event":"ms.error","data":{"message":"unrecognized method value"}}"""))
        assertEquals(SamsungEvent.Error("ohne Angabe"), SamsungTvMessages.event("""{"event":"ms.error"}"""))
        listOf("ed.edenTV.update", "ms.voiceApp.hide", "ms.remote.touchEnable", "ms.channel.clientConnect").forEach {
            assertEquals(it, SamsungEvent.Ignored, SamsungTvMessages.event("""{"event":"$it","data":{}}"""))
        }
        listOf(null, "", "{", "[]", """{"event":5}""", """{"data":{}}""", "x".repeat(70_000)).forEach {
            assertEquals("$it".take(20), SamsungEvent.Unreadable, SamsungTvMessages.event(it))
        }
    }

    @Test fun theDeviceInformationIsTakenOnlyFromASamsungTelevision() {
        val info = SamsungTvMessages.deviceInfo("""{"device":{"type":"Samsung SmartTV","name":"[TV] Wohnzimmer","modelName":"QE55X",
            "PowerState":"on","networkType":"wireless","wifiMac":"a0:b1:c2:d3:e4:f5","TokenAuthSupport":"true"},
            "type":"Samsung SmartTV","name":"[TV] Wohnzimmer"}""")!!
        assertEquals("[TV] Wohnzimmer".replace("[", "").replace("]", ""), info.name)
        assertEquals("QE55X", info.model)
        assertEquals("on", info.powerState)
        assertEquals("A0:B1:C2:D3:E4:F5", info.wlanMac)
        assertTrue(info.tokenAuth)
        // A cable connection has another hardware address than the WLAN one: none is taken.
        val wired = SamsungTvMessages.deviceInfo("""{"device":{"type":"Samsung SmartTV","networkType":"wired","wifiMac":"a0:b1:c2:d3:e4:f5"}}""")!!
        assertNull(wired.wlanMac)
        assertNull(wired.powerState)
        assertEquals("Samsung-Fernseher", wired.name)
        assertEquals("standby", SamsungTvMessages.deviceInfo("""{"device":{"type":"Samsung SmartTV","PowerState":"Standby"}}""")!!.powerState)
        assertNull(SamsungTvMessages.deviceInfo("""{"device":{"type":"Samsung SmartTV","PowerState":"weird"}}""")!!.powerState)
        // Another device on the same port, a group address, nothing.
        assertNull(SamsungTvMessages.deviceInfo("""{"device":{"type":"Speaker"}}"""))
        assertNull(SamsungTvMessages.deviceInfo("""{"device":{"type":"Samsung SmartTV","wifiMac":"ff:ff:ff:ff:ff:ff"}}""")!!.wlanMac)
        assertNull(SamsungTvMessages.deviceInfo(null))
        assertNull(SamsungTvMessages.deviceInfo("<html></html>"))
    }
}
