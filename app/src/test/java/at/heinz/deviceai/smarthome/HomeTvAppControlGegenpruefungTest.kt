package at.heinz.deviceai.smarthome

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Gegenprüfung der App-Steuerung: kein Satz sagt mehr, als der Fernseher gemeldet hat. LG nennt eine App erst „offen“,
 * wenn er sie vorne meldet; Samsung, das eine App als laufend, aber nicht sichtbar meldet; und die Frage nach der App
 * vorne, wenn nicht alle Apps abgefragt wurden. Erfundene Geräte (192.168.1.20/21); kein Netz, kein echtes Gerät.
 */
class HomeTvAppControlGegenpruefungTest {
    private val net = FakeHomeNet()
    private val samsung = FakeSamsungTv("192.168.1.20")
    private val lg = FakeLgTv("192.168.1.21")
    private var clock = 1_800_000_000_000L
    private val control = HomeTvAppControl(net, { clock }, { "123e4567-e89b-12d3-a456-426614174000" })

    private fun address(text: String) = checkNotNull(LocalIpv4.parse(text))
    private val samsungTv = PairedTv(HomeAdapter.SAMSUNG_TIZEN, address(samsung.address), "TV Wohnzimmer", samsung.mac,
        samsung.pin, samsung.token)
    private val lgTv = PairedTv(HomeAdapter.LG_WEBOS, address(lg.address), "", null, lg.pin, lg.clientKey)

    /** An LG set that takes every launch but keeps live television in front. */
    private class StubbornLg(private val inner: FakeLgTv) : FakeDevice {
        override fun socket(url: String, pin: String?): HomeSocket? = inner.socket(url, pin)?.let { socket ->
            object : HomeSocket by socket {
                override fun send(text: String): Boolean = socket.send(text).also {
                    if (text.contains("ssap://system.launcher/launch")) inner.front = "com.webos.app.livetv"
                }
            }
        }

        override fun woken(packet: ByteArray) = inner.woken(packet)
    }

    /** A Samsung set that reports [behind] as running but not visible: started, but something else is in front. */
    private class BackgroundSamsung(private val inner: FakeSamsungTv, private val behind: String) : FakeDevice {
        override fun http(port: Int, path: String): HomeHttpResponse? =
            if (port == SamsungTvMessages.REST_PORT && path == FakeSamsungTv.APPS_PATH + behind && inner.state == "on") {
                HomeHttpResponse(200, emptyMap(), JSONObject().put("id", behind).put("name", "Netflix").put("running", true)
                    .put("visible", false).put("version", "1.0.0").toString())
            } else inner.http(port, path)

        override fun request(port: Int, method: String, path: String, body: String?, contentType: String?): HomeHttpResponse? =
            if (method == "GET" && body == null) http(port, path) else inner.request(port, method, path, body, contentType)

        override fun socket(url: String, pin: String?): HomeSocket? = inner.socket(url, pin)
        override fun woken(packet: ByteArray) = inner.woken(packet)
    }

    @Test fun lgCallsAnAppOpenOnlyWhenItReportsItInFront() {
        net.devices[lg.address] = StubbornLg(lg)
        val accepted = control.open(lgTv, "Netflix")
        // Before: „Netflix ist offen.“ on the launch answer alone.
        assertEquals("Der Fernseher hat den Start von Netflix angenommen.", accepted.sentence)
        assertEquals("Netflix", accepted.started?.name)
        assertTrue(lg.uris.contains("ssap://com.webos.applicationManager/getForegroundAppInfo"))
        // Where LG reports it in front, it is open.
        net.devices[lg.address] = lg
        val opened = control.open(accepted.updated ?: lgTv, "Netflix")
        assertEquals("Netflix ist offen.", opened.sentence)
        assertEquals("netflix", lg.front)
    }

    @Test fun samsungThatReportsTheAppRunningButNotVisibleIsNotCalledOpen() {
        net.devices[samsung.address] = BackgroundSamsung(samsung, "3201907018807")
        val tv = samsungTv.copy(apps = listOf(TvApp("3201907018807", "Netflix", 2)), appsAt = clock,
            appsSource = TvAppSource.LISTED)
        val outcome = control.open(tv, "Netflix")
        // Before: „Netflix läuft am Fernseher.“ – as if it were on the screen.
        assertEquals("Netflix läuft am Fernseher, er meldet die App aber nicht vorne.", outcome.sentence)
        assertEquals("Netflix", outcome.started?.name)
        assertEquals(HomeTvAppControl.VISIBLE_CHECKS, net.requests.count { it.endsWith("/api/v2/applications/3201907018807") })
    }

    @Test fun theAppInFrontIsNotDeniedWhenNotEveryAppWasAsked() {
        // A set with more apps than are asked one by one; the one in front is the last of its list.
        samsung.apps = (1..40).map { Triple("32019990000%02d".format(it), "Beispiel-App $it", 2) }
        samsung.front = samsung.apps.last().first
        net.devices[samsung.address] = samsung
        val tv = samsungTv.copy(apps = samsung.apps.map { TvApp(it.first, it.second, it.third) }, appsAt = clock,
            appsSource = TvAppSource.LISTED)
        val sentence = control.foreground(tv).sentence
        // Before: „Vorne ist keine der Apps, die ich von ihm kenne – vermutlich das Fernsehprogramm oder ein Eingang.“
        assertFalse(sentence, sentence.contains("keine der Apps, die ich von ihm kenne"))
        assertEquals("Keine der ${HomeTvAppControl.RUNNING_CHECKS} Apps, deren Zustand er mir gemeldet hat, ist vorne; " +
            "alle frage ich nicht einzeln ab.", sentence)
        // Every app of its own list asked: the answer stays as it was.
        samsung.apps = samsung.apps.take(5)
        samsung.front = null
        val five = tv.copy(apps = tv.apps.take(5))
        assertEquals("Vorne ist keine der Apps, die ich von ihm kenne – vermutlich das Fernsehprogramm oder ein Eingang.",
            control.foreground(five).sentence)
    }
}
