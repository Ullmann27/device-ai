package at.heinz.deviceai.smarthome

import at.heinz.deviceai.media.hub.MediaReference
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The exact messages for the television's apps: Samsung's remote channel and REST address, LG's SSAP and DIAL, each
 * as the sources describe it (samsung-tv-ws-api, Home Assistant core, LG Connect SDK). Every message is compared as
 * a whole, keys and value types included; answers are examples in the documented shape, not recordings.
 */
class TvAppMessagesTest {
    private val tv = checkNotNull(LocalIpv4.parse("192.168.1.20"))
    private val pairing = "123e4567-e89b-12d3-a456-426614174000"
    private val video = MediaReference.YouTubeVideo("Abc123_-xyZ")

    /** A JSON value with sorted keys, so that two messages compare by content: numbers stay numbers, text stays text. */
    private fun canonical(value: Any?): Any? = when (value) {
        is JSONObject -> value.keys().asSequence().toList().sorted().associateWith { canonical(value.get(it)) }
        is JSONArray -> (0 until value.length()).map { canonical(value.get(it)) }
        JSONObject.NULL -> null
        else -> value
    }

    private fun same(expected: String, actual: String) =
        assertEquals(canonical(JSONObject(expected)), canonical(JSONObject(actual)))

    // ── Samsung ─────────────────────────────────────────────────────────────────────────────────────────────

    @Test fun samsungAsksForItsAppsAndStartsOneAsTheLibraryDoes() {
        same("""{"method":"ms.channel.emit","params":{"event":"ed.installedApp.get","to":"host"}}""",
            SamsungTvMessages.installedApps())
        same("""{"method":"ms.channel.emit","params":{"event":"ed.apps.launch","to":"host",
            "data":{"action_type":"DEEP_LINK","appId":"3201907018807","metaTag":""}}}""",
            SamsungTvMessages.launch(TvApp("3201907018807", "Netflix", 2)))
        same("""{"method":"ms.channel.emit","params":{"event":"ed.apps.launch","to":"host",
            "data":{"action_type":"NATIVE_LAUNCH","appId":"org.tizen.browser","metaTag":""}}}""",
            SamsungTvMessages.launch(TvApp("org.tizen.browser", "Internet", 4)))
        // Without a type from the television's own list: DEEP_LINK, as Home Assistant launches.
        same("""{"method":"ms.channel.emit","params":{"event":"ed.apps.launch","to":"host",
            "data":{"action_type":"DEEP_LINK","appId":"111299001912","metaTag":""}}}""",
            SamsungTvMessages.launch(TvApp("111299001912", "YouTube")))
        assertEquals("/api/v2/applications/3201907018807", SamsungTvMessages.appPath("3201907018807"))
        listOf("../etc", "a/b", "", "x y").forEach { assertTrue(it, runCatching { SamsungTvMessages.appPath(it) }.isFailure) }
    }

    @Test fun samsungTextIsBase64AndNeverConfirmed() {
        same("""{"method":"ms.channel.emit","params":{"event":"custom.remote.textReceived","to":"broadcast"}}""",
            SamsungTvMessages.textReceived())
        same("""{"method":"ms.remote.control","params":{"Cmd":"SW5jZXB0aW9u","DataOfCmd":"base64","TypeOfRemote":"SendInputString"}}""",
            SamsungTvMessages.inputString("Inception"))
        same("""{"method":"ms.remote.control","params":{"Cmd":"QW3DqWxpZQ==","DataOfCmd":"base64","TypeOfRemote":"SendInputString"}}""",
            SamsungTvMessages.inputString("Amélie"))
        // Digits alone (a PIN pad), control characters, too long: never a message.
        listOf("1234", "", " Inception", "a\nb", "x".repeat(TvTyping.MAX + 1)).forEach {
            assertTrue(it, runCatching { SamsungTvMessages.inputString(it) }.isFailure)
        }
        val all = listOf(SamsungTvMessages.textReceived(), SamsungTvMessages.inputString("Inception")).joinToString()
        assertFalse(all.contains("SendInputEnd") || all.contains("KEY_ENTER"))
    }

    @Test fun samsungAnswersAboutAppsAreReadCarefully() {
        assertEquals(SamsungEvent.Apps(listOf(TvApp("3201907018807", "Netflix", 2), TvApp("org.tizen.browser", "Internet", 4))),
            SamsungTvMessages.event("""{"event":"ed.installedApp.get","from":"host","data":{"data":[
                {"appId":"3201907018807","app_type":2,"icon":"/opt/share/icon.png","is_lock":0,"name":"Netflix"},
                {"appId":"org.tizen.browser","app_type":4,"name":"Internet"},
                {"appId":"bad id","app_type":2,"name":"Kaputt"},{"appId":"111299001912","name":""},{"name":"Ohne"},
                {"appId":"3201907018807","app_type":2,"name":"Netflix doppelt"}]}}"""))
        assertEquals(SamsungEvent.Apps(emptyList()), SamsungTvMessages.event("""{"event":"ed.installedApp.get","data":{}}"""))
        assertEquals(SamsungEvent.Launch(200), SamsungTvMessages.event("""{"data":200,"event":"ed.apps.launch","from":"host"}"""))
        assertEquals(SamsungEvent.Launch(null), SamsungTvMessages.event("""{"data":"ok","event":"ed.apps.launch"}"""))
        assertEquals(SamsungEvent.Launch(null), SamsungTvMessages.event("""{"data":99999999999,"event":"ed.apps.launch"}"""))
        assertEquals(SamsungEvent.Keyboard(true), SamsungTvMessages.event("""{"event":"ms.remote.imeStart","data":"","from":"host"}"""))
        assertEquals(SamsungEvent.Keyboard(false), SamsungTvMessages.event("""{"event":"ms.remote.imeEnd","from":"host"}"""))

        assertEquals(SamsungAppState(TvApp("3201907018807", "Netflix"), running = true, visible = true),
            SamsungTvMessages.appState("""{"id":"3201907018807","name":"Netflix","running":true,"visible":true,"version":"5.3.1"}""",
                "3201907018807"))
        assertEquals(SamsungAppState(TvApp("3201907018807", "Netflix"), running = false, visible = null),
            SamsungTvMessages.appState("""{"id":"3201907018807","name":"Netflix","running":false}""", "3201907018807"))
        // An answer for another app, an error body, an answer without a name: nothing.
        assertNull(SamsungTvMessages.appState("""{"id":"111299001912","name":"YouTube","running":true}""", "3201907018807"))
        assertNull(SamsungTvMessages.appState("""{"code":404}""", "3201907018807"))
        assertNull(SamsungTvMessages.appState("""{"id":"3201907018807","running":true}""", "3201907018807"))
        assertNull(SamsungTvMessages.appState(null, "3201907018807"))
    }

    // ── LG webOS ────────────────────────────────────────────────────────────────────────────────────────────

    @Test fun lgRequestsForAppsAndTextAreTheSdksAddresses() {
        same("""{"type":"request","id":"20","uri":"ssap://com.webos.applicationManager/listLaunchPoints"}""",
            LgWebOsMessages.launchPoints(20))
        same("""{"type":"request","id":"21","uri":"ssap://system.launcher/launch","payload":{"id":"netflix"}}""",
            LgWebOsMessages.launch(21, "netflix"))
        val content = DialMessages.youTubeContentId(video, pairing)
        assertEquals("Abc123_-xyZ&pairingCode=$pairing&t=0.0", content)
        same("""{"type":"request","id":"21","uri":"ssap://system.launcher/launch","payload":{"id":"youtube.leanback.v4",
            "contentId":"$content","params":{"contentId":"$content"}}}""", LgWebOsMessages.launch(21, "youtube.leanback.v4", content))
        same("""{"type":"request","id":"22","uri":"ssap://com.webos.applicationManager/getForegroundAppInfo"}""",
            LgWebOsMessages.foregroundApp(22))
        same("""{"type":"subscribe","id":"30","uri":"ssap://com.webos.service.ime/registerRemoteKeyboard"}""",
            LgWebOsMessages.keyboard(30))
        same("""{"type":"request","id":"31","uri":"ssap://com.webos.service.ime/insertText","payload":{"text":"Inception","replace":0}}""",
            LgWebOsMessages.insertText(31, "Inception"))
        listOf({ LgWebOsMessages.insertText(31, "1234") }, { LgWebOsMessages.insertText(31, "a\nb") },
            { LgWebOsMessages.launch(21, "bad id") }, { LgWebOsMessages.launch(21, "netflix", "a b") },
            { LgWebOsMessages.keyboard(0) }).forEach { assertTrue(runCatching(it).isFailure) }
        assertFalse(LgWebOsMessages.insertText(31, "Inception").contains("ENTER"))
    }

    @Test fun lgAnswersAboutAppsAndItsKeyboard() {
        assertEquals(listOf(TvApp("netflix", "Netflix"), TvApp("youtube.leanback.v4", "YouTube")),
            LgWebOsMessages.apps(JSONObject("""{"returnValue":true,"launchPoints":[
                {"id":"netflix","title":"Netflix","icon":"http://192.168.1.21:3000/icon.png"},
                {"id":"youtube.leanback.v4","title":"YouTube"},{"id":"","title":"Leer"},{"id":"com.example.x","title":""},
                {"title":"Ohne"},{"id":"netflix","title":"Netflix doppelt"}]}""")))
        assertEquals(emptyList<TvApp>(), LgWebOsMessages.apps(JSONObject("""{"returnValue":true}""")))
        assertEquals("netflix", LgWebOsMessages.foregroundAppId(JSONObject("""{"returnValue":true,"appId":"netflix","windowId":""}""")))
        assertNull(LgWebOsMessages.foregroundAppId(JSONObject("""{"returnValue":true}""")))
        assertNull(LgWebOsMessages.foregroundAppId(JSONObject("""{"appId":"bad id"}""")))
        assertEquals(LgKeyboard(focused = true, hidden = false), LgWebOsMessages.keyboardState(JSONObject(
            """{"currentWidget":{"focus":true,"hiddenText":false,"contentType":"text","predictionEnabled":true}}""")))
        assertEquals(LgKeyboard(focused = true, hidden = true), LgWebOsMessages.keyboardState(JSONObject(
            """{"currentWidget":{"focus":true,"hiddenText":true}}""")))
        assertEquals(LgKeyboard(focused = true, hidden = true), LgWebOsMessages.keyboardState(JSONObject(
            """{"currentWidget":{"focus":true,"contentType":"password"}}""")))
        assertEquals(LgKeyboard(focused = true, hidden = true), LgWebOsMessages.keyboardState(JSONObject(
            """{"currentWidget":{"focus":true,"contentType":"number"}}""")))
        assertEquals(LgKeyboard(focused = false, hidden = false), LgWebOsMessages.keyboardState(JSONObject(
            """{"currentWidget":{"focus":false}}""")))
        assertNull(LgWebOsMessages.keyboardState(JSONObject("""{"returnValue":true,"subscribed":true}""")))
    }

    // ── DIAL ────────────────────────────────────────────────────────────────────────────────────────────────

    @Test fun dialStartsYouTubeOnlyOnTheTelevisionsOwnAddress() {
        assertEquals("urn:dial-multiscreen-org:service:dial:1", DialMessages.TARGET)
        val root = checkNotNull(DialMessages.applicationUrl("http://192.168.1.20:8080/ws/apps/", tv))
        assertEquals(SsdpLocation(false, tv, 8080, "/ws/apps/"), root)
        assertEquals(root, DialMessages.applicationUrl("http://192.168.1.20:8080/ws/apps", tv))
        assertEquals("/ws/apps/YouTube", DialMessages.appPath(root, DialMessages.YOUTUBE))
        // Another host, TLS, a query, nothing: refused.
        listOf("http://192.168.1.99:8080/ws/apps/", "https://192.168.1.20:8080/ws/apps/", "http://192.168.1.20:8080/ws/apps/?x=1",
            "http://example.com/ws/apps/", "", null).forEach { assertNull("$it", DialMessages.applicationUrl(it, tv)) }
        assertTrue(runCatching { DialMessages.appPath(root, "../YouTube") }.isFailure)

        assertEquals("pairingCode=$pairing&v=Abc123_-xyZ&t=0.0", DialMessages.youTubeBody(video, pairing))
        assertEquals("pairingCode=$pairing&v=Abc123_-xyZ&t=90.0",
            DialMessages.youTubeBody(MediaReference.YouTubeVideo("Abc123_-xyZ", 90), pairing))
        listOf("", "ABC", "123E4567-E89B-12D3-A456-426614174000", "$pairing&v=x").forEach {
            assertTrue(it, runCatching { DialMessages.youTubeBody(video, it) }.isFailure)
            assertTrue(it, runCatching { DialMessages.youTubeContentId(video, it) }.isFailure)
        }
        assertTrue(DialMessages.started(201))
        assertTrue(DialMessages.started(200))
        assertFalse(DialMessages.started(404))
        assertFalse(DialMessages.started(503))

        val body = DialMessages.youTubeBody(video, pairing)
        assertEquals("POST /ws/apps/YouTube HTTP/1.1\r\nHost: 192.168.1.20:8080\r\nUser-Agent: Continuum\r\n" +
            "Accept: application/json, text/xml, */*\r\nConnection: close\r\nContent-Type: text/plain; charset=\"utf-8\"\r\n" +
            "Content-Length: ${body.length}\r\n\r\n$body",
            String(HomeHttp.request("POST", "192.168.1.20:8080", "/ws/apps/YouTube", body, DialMessages.CONTENT_TYPE), Charsets.UTF_8))
    }
}
