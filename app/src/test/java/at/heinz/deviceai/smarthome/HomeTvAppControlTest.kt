package at.heinz.deviceai.smarthome

import at.heinz.deviceai.media.hub.MediaReference
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The television's apps against invented televisions in an invented home network: the list, opening an app, a video,
 * typing, the app in front – and everything that goes wrong. No real device is contacted.
 */
class HomeTvAppControlTest {
    private val net = FakeHomeNet()
    private val samsung = FakeSamsungTv("192.168.1.20").also { net.devices[it.address] = it }
    private val lg = FakeLgTv("192.168.1.21").also { net.devices[it.address] = it }
    private var clock = 1_800_000_000_000L
    private val pairing = "123e4567-e89b-12d3-a456-426614174000"
    private val control = HomeTvAppControl(net, { clock }, { pairing })
    private val video = MediaReference.YouTubeVideo("Abc123_-xyZ")

    private fun address(text: String) = checkNotNull(LocalIpv4.parse(text))
    private val samsungTv = PairedTv(HomeAdapter.SAMSUNG_TIZEN, address(samsung.address), "TV Wohnzimmer", samsung.mac,
        samsung.pin, samsung.token)
    private val lgTv = PairedTv(HomeAdapter.LG_WEBOS, address(lg.address), "", null, lg.pin, lg.clientKey)
    private val sonyTv = PairedTv(HomeAdapter.SONY_SIMPLE_IP, address("192.168.1.22"), "", null)

    private fun withSamsungApps() = samsungTv.copy(apps = listOf(TvApp("3201907018807", "Netflix", 2),
        TvApp("111299001912", "YouTube", 2), TvApp("3201611010983", "YouTube Kids", 2), TvApp("3201901017640", "Disney+", 2),
        TvApp("org.tizen.browser", "Internet", 4)), appsAt = clock, appsSource = TvAppSource.LISTED)

    // ── the list ────────────────────────────────────────────────────────────────────────────────────────────

    @Test fun samsungNamesItsAppsOnTheRemoteChannel() {
        val read = control.readApps(samsungTv)
        assertEquals("Am Fernseher sind 5 Apps: Netflix, YouTube, YouTube Kids, Disney+ und Internet.", read.sentence)
        assertTrue(read.done)
        val updated = read.updated!!
        assertEquals(TvAppSource.LISTED, updated.appsSource)
        assertEquals(clock, updated.appsAt)
        assertEquals(TvApp("3201907018807", "Netflix", 2), updated.apps.first())
        assertEquals(listOf("ed.installedApp.get"), samsung.emitted)
        // Reading launches nothing and types nothing.
        assertTrue(samsung.launched.isEmpty() && samsung.remote.isEmpty())
    }

    @Test fun aNewerSamsungThatGivesNoListIsAskedAboutKnownAppsOneByOne() {
        samsung.listsApps = false
        val read = control.readApps(samsungTv)
        assertEquals("Seine vollständige App-Liste gibt der Fernseher nicht heraus. Bestätigt hat er mir diese 5 bekannten " +
            "Apps: Netflix, YouTube, YouTube Kids, Disney+ und Internet.", read.sentence)
        assertEquals(TvAppSource.CONFIRMED, read.updated!!.appsSource)
        // Only reading requests; nothing was launched, installed or closed.
        assertTrue(net.requests.isNotEmpty() && net.requests.all { it.startsWith("GET 192.168.1.20:8001/api/v2/") })
        assertTrue(net.outward.none { it.startsWith("http") })
        assertTrue(samsung.launched.isEmpty())
        // A set that answers for no app at all: said as it is.
        samsung.restApps = false
        val none = control.readApps(samsungTv)
        assertEquals("Der Fernseher gibt mir seine App-Liste nicht und hat mir auch keine bekannte App bestätigt.", none.sentence)
        assertFalse(none.done)
    }

    @Test fun lgListsItsLaunchPoints() {
        val read = control.readApps(lgTv)
        assertEquals("Am Fernseher sind 4 Apps: Netflix, YouTube, Webbrowser und Prime Video.", read.sentence)
        assertEquals(listOf("netflix", "youtube.leanback.v4", "com.webos.app.browser", "amazon"), read.updated!!.apps.map { it.id })
        assertEquals("ssap://com.webos.applicationManager/listLaunchPoints", lg.uris.single())
    }

    @Test fun theAppsAreLearnedQuietlyAfterAPairingAndNeverForSonyOrWithoutAToken() {
        assertEquals(TvAppSource.LISTED, control.learnApps(samsungTv).appsSource)
        assertEquals(samsungTv.copy(secret = null), control.learnApps(samsungTv.copy(secret = null)))
        assertEquals(sonyTv, control.learnApps(sonyTv))
        samsung.state = "off"
        assertEquals(samsungTv, control.learnApps(samsungTv))
        assertEquals(HomeTvAppControl.noApps(sonyTv), control.readApps(sonyTv).sentence)
        assertEquals("Beim Sony BRAVIA-Fernseher kann ich keine Apps lesen oder öffnen; seine einfache IP-Steuerung kennt nur " +
            "Ein, Aus, Lautstärke, Sender und Eingänge.", control.open(sonyTv, "Netflix").sentence)
    }

    // ── opening an app ──────────────────────────────────────────────────────────────────────────────────────

    @Test fun samsungOpensTheAppFromItsOwnListAndChecksItIsInFront() {
        val opened = control.open(samsungTv, "Disney Plus")
        assertEquals("Disney+ ist offen.", opened.sentence)
        assertTrue(opened.done)
        assertEquals("Disney+", opened.started?.name)
        assertEquals(listOf("3201901017640 DEEP_LINK"), samsung.launched)
        // The list was read on the way and is kept.
        assertEquals(TvAppSource.LISTED, opened.updated!!.appsSource)
        // „YouTube“ is YouTube, not a question between YouTube and YouTube Kids; the browser starts natively.
        assertEquals("YouTube ist offen.", control.open(withSamsungApps(), "YouTube").sentence)
        assertEquals("Internet ist offen.", control.open(withSamsungApps(), "Browser").sentence)
        assertEquals("org.tizen.browser NATIVE_LAUNCH", samsung.launched.last())
    }

    @Test fun severalFittingAppsAreAQuestionAndNothingStarts() {
        samsung.apps = listOf(Triple("3201412000679", "ARD Mediathek", 2), Triple("3201705012365", "ZDF Mediathek", 2))
        val asked = control.open(samsungTv, "Mediathek")
        assertEquals("Welche meinst du: 1. ARD Mediathek, 2. ZDF Mediathek?", asked.sentence)
        assertEquals(listOf("ARD Mediathek", "ZDF Mediathek"), asked.choices.map { it.name })
        assertFalse(asked.done)
        assertTrue(samsung.launched.isEmpty())
        val chosen = control.openChosen(asked.updated!!, asked.choices[1])
        assertEquals("ZDF Mediathek ist offen.", chosen.sentence)
        assertEquals(listOf("3201705012365 DEEP_LINK"), samsung.launched)
    }

    @Test fun anAppTheTelevisionDoesNotHaveIsSaidHonestly() {
        val missing = control.open(withSamsungApps(), "Spotify")
        assertEquals("„Spotify“ steht nicht in der App-Liste des Fernsehers. Er hat: Netflix, YouTube, YouTube Kids, Disney+ " +
            "und Internet.", missing.sentence)
        assertFalse(missing.done)
        assertTrue(samsung.launched.isEmpty())
        // A fresh list is not read again for it.
        assertTrue(samsung.emitted.isEmpty())
        // An old list is read again first; a newer set that confirms only known apps says so.
        samsung.listsApps = false
        val old = withSamsungApps().copy(appsAt = clock - HomeTvAppControl.RECHECK_MS - 1)
        assertEquals("„Spotify“ hat mir der Fernseher nicht bestätigt; seine vollständige App-Liste gibt er nicht heraus. " +
            "Bestätigt sind: Netflix, YouTube, YouTube Kids, Disney+ und Internet.", control.open(old, "Spotify").sentence)
        samsung.restApps = false
        assertEquals("„Spotify“ finde ich am Fernseher nicht; er gibt mir keine App-Liste und hat mir keine bekannte App " +
            "bestätigt.", control.open(samsungTv, "Spotify").sentence)
        assertTrue(samsung.launched.isEmpty())
    }

    @Test fun aSamsungInStandbyIsSwitchedOnFirst() {
        samsung.state = "standby"
        val opened = control.open(withSamsungApps(), "Netflix")
        assertEquals("Der Fernseher ist an. Netflix ist offen.", opened.sentence)
        assertEquals(1, net.wakes.size)
        assertEquals("on", samsung.state)
        // Switched off entirely and without a hardware address: nothing is woken, the reason is said.
        samsung.state = "off"
        val unknown = withSamsungApps().copy(mac = null)
        assertEquals("${HomeTvAppControl.SILENT_TV} ${HomeTvControl.NEEDS_MAC}", control.open(unknown, "Netflix").sentence)
        assertEquals(1, net.wakes.size)
        // Off with the address: woken, then opened.
        assertEquals("Der Fernseher ist an. Netflix ist offen.", control.open(withSamsungApps(), "Netflix").sentence)
        assertEquals(2, net.wakes.size)
    }

    @Test fun whatSamsungDoesNotConfirmIsNotCalledOpen() {
        // The launch is acknowledged, the REST address says nothing about apps.
        samsung.restApps = false
        val accepted = control.open(withSamsungApps(), "Netflix")
        assertEquals("Der Fernseher hat den Start von Netflix angenommen.", accepted.sentence)
        assertEquals("Netflix", accepted.started?.name)
        // Not even acknowledged.
        samsung.launchCode = null
        val silent = control.open(withSamsungApps(), "Netflix")
        assertEquals("Den Start von Netflix habe ich an den Fernseher geschickt; ob die App läuft, meldet er mir nicht.", silent.sentence)
        assertFalse(silent.done)
        // Acknowledged, but the app never comes to the front.
        samsung.restApps = true
        samsung.launchCode = 200
        samsung.opensApps = false
        samsung.front = null
        net.requests.clear()
        val hidden = control.open(withSamsungApps(), "Netflix")
        assertEquals("Den Start von Netflix habe ich geschickt, aber der Fernseher meldet die App nicht als geöffnet.", hidden.sentence)
        assertNull(hidden.started)
        assertEquals(HomeTvAppControl.VISIBLE_CHECKS, net.requests.count { it.endsWith("/api/v2/applications/3201907018807") })
    }

    @Test fun lgOpensFromItsLaunchPointsAndIsWokenWithItsAddress() {
        val opened = control.open(lgTv, "Amazon Prime")
        assertEquals("Prime Video ist offen.", opened.sentence)
        assertEquals("amazon", lg.front)
        assertEquals("amazon", lg.payloads[lg.uris.lastIndexOf("ssap://system.launcher/launch")]!!.getString("id"))
        val listed = opened.updated!!
        assertEquals("„Spotify“ steht nicht in der App-Liste des Fernsehers. Er hat: Netflix, YouTube, Webbrowser und Prime " +
            "Video.", control.open(listed, "Spotify").sentence)
        lg.on = false
        assertEquals("Der LG-Fernseher antwortet nicht – er ist wohl aus. ${HomeTvControl.NEEDS_MAC}",
            control.open(listed, "Netflix").sentence)
        assertTrue(net.wakes.isEmpty())
        val woken = control.open(listed.copy(mac = lg.mac), "Netflix")
        assertEquals("Ich habe den Fernseher eingeschaltet. Netflix ist offen.", woken.sentence)
        assertEquals(1, net.wakes.size)
        assertEquals("netflix", lg.front)
    }

    @Test fun aBrokenPairingIsReportedAndNothingIsSent() {
        // Another certificate than at the pairing: no connection at all.
        val changed = control.open(withSamsungApps().copy(pin = "ef".repeat(32)), "Netflix")
        assertEquals(HomeTvControl.CERTIFICATE_CHANGED, changed.sentence)
        assertTrue(changed.pairingLost)
        // A token the set no longer accepts, and the owner refuses at the set.
        samsung.ownerAllows = false
        val refused = control.open(withSamsungApps().copy(secret = "11111111"), "Netflix")
        assertEquals(HomeTvControl.SAMSUNG_REFUSED, refused.sentence)
        assertTrue(refused.pairingLost)
        // LG asks for a new pairing (the app permissions are new).
        val again = control.open(lgTv.copy(secret = "otherclientkey01"), "Netflix")
        assertEquals(HomeTvControl.LG_NEW_PAIRING, again.sentence)
        assertTrue(again.pairingLost)
        assertTrue(samsung.launched.isEmpty())
        assertTrue(lg.uris.none { it == "ssap://system.launcher/launch" })
        net.noWlan = true
        assertEquals(HomeTvControl.NO_WLAN, control.open(withSamsungApps(), "Netflix").sentence)
    }

    // ── YouTube videos ──────────────────────────────────────────────────────────────────────────────────────

    @Test fun samsungTakesAVideoOverDialFromItsOwnAddressOnly() {
        samsung.dial = true
        net.answers = listOf(dialAnswer("192.168.1.99"), dialAnswer(samsung.address))
        val played = control.playVideo(withSamsungApps(), video)
        assertEquals("YouTube am Fernseher hat das Video angenommen.", played.sentence)
        assertTrue(played.done)
        assertEquals(listOf("pairingCode=$pairing&v=Abc123_-xyZ&t=0.0"), samsung.dialBodies)
        assertEquals(listOf(DialMessages.CONTENT_TYPE), samsung.dialTypes)
        assertEquals(listOf(DialMessages.TARGET), net.searches.single())
        assertTrue(net.requests.none { it.contains("192.168.1.99") })
        assertTrue(samsung.launched.isEmpty())
    }

    @Test fun withoutDialYouTubeIsOpenedAndTheOwnerIsToldTheVideoDidNotStart() {
        val opened = control.playVideo(withSamsungApps(), video)
        assertEquals("Ein Video direkt starten lässt dieser Fernseher von mir nicht zu. YouTube ist offen. Such das Video dort " +
            "bitte selbst.", opened.sentence)
        assertEquals(listOf("111299001912 DEEP_LINK"), samsung.launched)
        samsung.dial = true
        samsung.dialStatus = 503
        net.answers = listOf(dialAnswer(samsung.address))
        assertEquals("Der Fernseher hat das Video nicht angenommen (Antwort 503). YouTube ist offen. Such das Video dort bitte " +
            "selbst.", control.playVideo(withSamsungApps(), video).sentence)
    }

    @Test fun lgStartsYouTubeWithTheVideoAsItsContent() {
        val played = control.playVideo(lgTv, MediaReference.YouTubeVideo("Abc123_-xyZ", 90))
        assertEquals("YouTube am Fernseher hat das Video angenommen.", played.sentence)
        val payload = lg.payloads.last()!!
        assertEquals("youtube.leanback.v4", payload.getString("id"))
        assertEquals("Abc123_-xyZ&pairingCode=$pairing&t=90.0", payload.getString("contentId"))
        assertEquals(payload.getString("contentId"), payload.getJSONObject("params").getString("contentId"))
    }

    // ── typing ──────────────────────────────────────────────────────────────────────────────────────────────

    @Test fun samsungTypesOnlyIntoTheKeyboardItReportedAndNeverConfirms() {
        val nothing = control.type(samsungTv, "Inception", waitMillis = 50)
        assertEquals("Die Tastatur am Fernseher hat sich nicht gemeldet; ich habe nichts eingetippt. Sag „Tipp Inception ein“ " +
            "und öffne dann die Suche – sobald die Tastatur aufgeht, tippe ich.", nothing.sentence)
        assertTrue(samsung.typed.isEmpty())
        samsung.keyboardOpens = true
        val typed = control.type(samsungTv, "Inception", waitMillis = 50)
        assertEquals("Ich habe „Inception“ in das offene Eingabefeld am Fernseher geschickt; bestätigt hat er es nicht. " +
            "Auswählen und abspielen machst du – Käufe, Leihen, Profile und Anmeldungen bestätige ich nie.", typed.sentence)
        assertEquals(listOf("Inception"), samsung.typed)
        assertEquals(listOf("custom.remote.textReceived"), samsung.emitted)
        assertEquals(listOf("SendInputString"), samsung.remote)
        assertTrue(samsung.keys.isEmpty())
        // Digits alone are never typed; nothing is even connected for them.
        val opened = net.opened.size
        assertTrue(control.type(samsungTv, "1234", waitMillis = 50).sentence.startsWith("Nur Ziffern und Zeichen tippe ich nicht ein"))
        assertEquals(opened, net.opened.size)
    }

    @Test fun lgTypesIntoAFocusedFieldButNeverIntoAPasswordField() {
        assertEquals(HomeTvAppControl.KEYBOARD_WAIT_MS, 40_000L)
        val nothing = control.type(lgTv, "Inception", waitMillis = 50)
        assertFalse(nothing.done)
        assertEquals("ssap://com.webos.service.ime/registerRemoteKeyboard", lg.subscribed.single())
        lg.keyboard = true to true
        assertEquals("Das offene Feld am Fernseher ist ein Passwort- oder PIN-Feld; dort tippe ich nichts ein.",
            control.type(lgTv, "Inception", waitMillis = 50).sentence)
        assertTrue(lg.inserted.isEmpty())
        lg.keyboard = true to false
        val typed = control.type(lgTv, "Inception", waitMillis = 50)
        assertEquals("„Inception“ steht im Eingabefeld am Fernseher. Auswählen und abspielen machst du – Käufe, Leihen, " +
            "Profile und Anmeldungen bestätige ich nie.", typed.sentence)
        assertTrue(typed.done)
        assertEquals(listOf("Inception"), lg.inserted)
        assertEquals(0, lg.payloads.last()!!.getInt("replace"))
    }

    // ── state ───────────────────────────────────────────────────────────────────────────────────────────────

    @Test fun theAppInFrontIsSaidWhereTheTelevisionTellsIt() {
        val tv = withSamsungApps()
        assertEquals("Vorne ist keine der Apps, die ich von ihm kenne – vermutlich das Fernsehprogramm oder ein Eingang.",
            control.foreground(tv).sentence)
        samsung.front = "3201907018807"
        assertEquals("Vorne ist gerade Netflix.", control.foreground(tv).sentence)
        samsung.restApps = false
        assertEquals("Welche App vorne ist, meldet dieser Fernseher nicht.", control.foreground(tv).sentence)
        samsung.state = "standby"
        assertEquals("Der Fernseher ist aus.", control.foreground(tv).sentence)
        samsung.state = "off"
        assertEquals(HomeTvAppControl.SILENT_TV, control.foreground(tv).sentence)
        // A question never switches anything on.
        assertTrue(net.wakes.isEmpty())
        val lgApps = control.readApps(lgTv).updated!!
        assertEquals("Vorne ist keine der Apps, die ich von ihm kenne – vermutlich das Fernsehprogramm oder ein Eingang.",
            control.foreground(lgApps).sentence)
        lg.front = "netflix"
        assertEquals("Vorne ist gerade Netflix.", control.foreground(lgApps).sentence)
    }

    @Test fun whatItCanDoIsTheStateAndTwoSentences() {
        samsung.front = "3201907018807"
        assertEquals("Der Fernseher ist an; vorne ist gerade Netflix. Ich kann ihn ein- und ausschalten, Lautstärke und Sender " +
            "steuern, eine seiner 5 Apps öffnen und YouTube-Videos aus einem Link starten. Die Suche in einer App öffnest du " +
            "selbst; sobald seine Tastatur aufgeht, tippe ich den Titel ein – auswählen, abspielen und Käufe bleiben bei dir.",
            control.abilities(withSamsungApps()).sentence)
        samsung.state = "standby"
        assertTrue(control.abilities(withSamsungApps()).sentence.startsWith("Der Fernseher ist aus. Ich kann ihn ein- und ausschalten"))
        assertTrue(HomeTvAppControl.abilityText(null).startsWith("Ich bin noch mit keinem Fernseher gekoppelt."))
        assertEquals("Beim Sony BRAVIA-Fernseher schalte ich ein und aus und steuere Lautstärke, Sender und HDMI-Eingang; Apps " +
            "kann ich über seine einfache IP-Steuerung nicht öffnen.", HomeTvAppControl.abilityText(sonyTv))
        assertTrue(net.wakes.isEmpty())
    }
}
