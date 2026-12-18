package at.heinz.deviceai.smarthome

import at.heinz.deviceai.lanes.OwnerAreaLanes
import at.heinz.deviceai.lanes.OwnerAreaRegistry
import at.heinz.deviceai.understanding.OwnerIntentLane
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The Zuhause lane against an invented home network: what it takes, what it leaves to the neighbours, and that it asks
 * before the first pairing and acts directly afterwards. Names, addresses and keys are made up.
 */
class OwnerHomeLaneTest {
    private val host = FakeAreaHost()
    private val net = FakeHomeNet()
    private val store = MemoryTvStore()
    private val lane = OwnerHomeLane(host, { store }, { net })

    private val samsung = FakeSamsungTv("192.168.1.20")
    private val lg = FakeLgTv("192.168.1.21")
    private val sony = FakeSonyTv("192.168.1.30")

    private fun withSamsung() {
        net.devices[samsung.address] = samsung
        net.answers = listOf(ssdpAnswer(samsung.address, HomeDeviceCatalog.SAMSUNG_REMOTE),
            ssdpAnswer("192.168.1.40", HomeDeviceCatalog.MEDIA_RENDERER + "1"))
    }

    private fun withLg() {
        net.devices[lg.address] = lg
        net.answers = listOf(ssdpAnswer(lg.address, HomeDeviceCatalog.LG_SECOND_SCREEN))
    }

    private fun say(text: String): Boolean = if (lane.awaitingAnswer() && lane.answer(text)) true else {
        lane.reset()
        lane.accepts(text) && lane.handle(text)
    }

    private fun pairedSamsung() {
        withSamsung()
        assertTrue(say("Koppel den Fernseher"))
        assertTrue(say("Ja"))
        assertEquals(1, store.tvs.size)
    }

    /** Sentences of every neighbouring area; none of them is this lane's, whatever the lane's state. */
    private val neighbours = listOf("Ruf Anna an", "Schreib Anna auf WhatsApp, dass ich später komme",
        "Fass mir die Nachrichten zusammen", "Wo ist Anna", "Wo ist der Fernseher?", "Wo ist der Fernseher",
        "Wie wird das Wetter morgen?", "Welche Termine habe ich heute?", "Spiel Musik von YouTube", "Spiel das Video auf dem Fernseher",
        "Geh auf YouTube", "Wechsle zu Spotify", "Auf Wiedersehen", "Schalte um auf Deutsch", "Schalte auf Lautsprecher",
        "Schalte auf lautlos", "Schalte das Handy auf lautlos", "Navigiere nach Hause", "Schalte auf 3D-Ansicht",
        "Zeig die Route auf der Karte", "Öffne das PDF Argon4", "Zeig mir die Akte", "Fass das Dokument zusammen",
        "Schreib mir eine Funktion in Kotlin", "Starte die Figur", "Zeig die Figur ganz", "Wo ist Lima", "Zeig mir die Kamera in Lima",
        "Wie viel Akku hat das Auto", "Verbinde dich mit dem Auto", "Mach das Licht aus", "Stell den Wecker auf 7",
        "Ist der Fernseher an?", "Ist der Fernseher an", "Läuft der Fernseher", "Der Fernseher ist kaputt", "Erklär mir, wie ein Fernseher funktioniert",
        "Aus dem Fernseher kommt kein Ton", "An den Fernseher habe ich nicht gedacht", "Kauf mir einen Fernseher",
        "Such im Internet nach Fernsehern", "Was kostet ein Fernseher?")

    private val followUps = listOf("lauter", "Mach leiser", "Ton aus", "auf 5", "Lautstärke auf 20")

    // ── recogniser ───────────────────────────────────────────────────────────────────────────────────────────

    @Test fun neighbourSentencesAreNeverTakenInAnyState() {
        neighbours.forEach { assertFalse("ohne Fernseher: $it", lane.accepts(it)) }
        pairedSamsung()
        neighbours.forEach { assertFalse("gekoppelt: $it", lane.accepts(it)) }
        assertTrue(say("Fernseher lauter"))
        neighbours.forEach { assertFalse("gleich nach einem Befehl: $it", lane.accepts(it)) }
        assertTrue(host.accepted.none { it in neighbours })
    }

    @Test fun theRecogniserHasNoSideEffects() {
        withSamsung()
        listOf("Schalte den Fernseher ein", "Such meine Geräte im WLAN", "Koppel den Fernseher", "lauter").forEach { lane.accepts(it) }
        assertTrue(net.outward.isEmpty())
        assertTrue(host.accepted.isEmpty() && host.heard.isEmpty() && host.jobs.isEmpty())
        assertEquals(0, store.saves)
    }

    @Test fun ordersNamingTheTelevisionAndTheLanesOwnQuestionsAreTaken() {
        listOf("Schalte den Fernseher ein", "Fernseher aus", "Kannst du den Fernseher ausschalten?", "Sender 4",
            "Schalte den Fernseher auf ORF eins", "Fernseher lauter", "Mach den Fernseher leiser", "Schalte auf HDMI 2",
            "Such meine Geräte im WLAN", "Welche Geräte sind im WLAN?", "Ist der Fernseher gekoppelt?", "Koppel den Fernseher",
            "Mein Fernseher hat die Adresse 192.168.1.20").forEach { assertTrue(it, lane.accepts(it)) }
        // A bare switching phrase and follow-ups need a paired television and a recent order.
        (listOf("Schalte auf 4") + followUps).forEach { assertFalse(it, lane.accepts(it)) }
    }

    @Test fun aBareSwitchNeedsAPairedTelevisionAndFollowUpsARecentOrder() {
        pairedSamsung()
        assertTrue(lane.accepts("Schalte auf 4"))
        followUps.forEach { assertFalse(it, lane.accepts(it)) }
        assertTrue(say("Schalte den Fernseher auf 4"))
        followUps.forEach { assertTrue(it, lane.accepts(it)) }
        // Two minutes later „lauter“ is no longer about the television.
        host.now += OwnerHomeLane.FOLLOW_WINDOW_MS + 1
        followUps.forEach { assertFalse(it, lane.accepts(it)) }
        // Nor in another conversation.
        assertTrue(say("Fernseher lauter"))
        host.sessionId = "sitzung-2"
        assertFalse(lane.accepts("lauter"))
    }

    @Test fun theRegistryHasThisLaneAndTheSwitchSendsTelevisionOrdersHere() {
        val lanes = OwnerAreaLanes(OwnerAreaRegistry.lanes(FakeAreaHost()))
        assertTrue(OwnerIntentLane.DEVICE_HOME in lanes.lanes)
        assertEquals(OwnerIntentLane.DEVICE_HOME, lanes.winner("Schalte den Fernseher ein"))
        assertEquals(OwnerIntentLane.DEVICE_HOME, lanes.winner("Such meine Geräte im WLAN"))
        // Without a store (no Android in the test) the lane still answers honestly and takes no neighbour sentence.
        // Neighbour sentences may go to their own lane (e.g. NAVIGATION), never to this one.
        neighbours.forEach { assertNotEquals(it, OwnerIntentLane.DEVICE_HOME, lanes.winner(it)) }
    }

    // ── first pairing: ask, confirm at the television, then act directly ────────────────────────────────────

    @Test fun theFirstPairingIsAskedAndLaterOrdersGoDirectly() {
        withSamsung()
        assertTrue(say("Mach den Fernseher leiser"))
        // Searching is reading; nothing is opened on the television before the owner's yes.
        assertEquals(listOf("search"), net.outward)
        assertTrue(lane.awaitingAnswer())
        val question = host.replies.last()
        assertTrue(question, question.endsWith("Soll ich mich mit ihm koppeln?"))
        assertTrue(question, question.contains("Samsung-Fernseher „TV Wohnzimmer“ (192.168.1.20)"))
        assertTrue(question, question.contains("einmal am Fernseher"))

        assertTrue(say("Ja"))
        assertTrue(host.replies.last().contains("Bitte bestätige die Anfrage jetzt am Fernseher"))
        assertEquals(1, samsung.prompts)
        val tv = store.tvs.single()
        assertEquals(HomeAdapter.SAMSUNG_TIZEN, tv.adapter)
        assertEquals(samsung.token, tv.secret)
        assertEquals(samsung.pin, tv.pin)
        assertEquals(samsung.mac, tv.mac)
        // The order given before the pairing is carried out right after it.
        assertEquals(listOf("KEY_VOLDOWN"), samsung.keys)
        assertTrue(host.said.last(), host.said.last().startsWith("Gekoppelt mit dem Samsung-Fernseher"))

        // From now on no question: the order goes straight to the television, with the stored token and pin.
        val before = host.replies.size
        assertTrue(say("Schalte den Fernseher auf 103"))
        assertFalse(lane.awaitingAnswer())
        assertEquals(listOf("KEY_VOLDOWN", "KEY_1", "KEY_0", "KEY_3", "KEY_ENTER"), samsung.keys)
        assertEquals(1, samsung.prompts)
        assertTrue(net.opened.last().endsWith("&token=${samsung.token}"))
        assertEquals(before + 1, host.replies.size)
        assertEquals("Gesendet: Sender 103.", host.replies.last())
        // The secret never shows up in what the owner sees or in the work log.
        assertTrue((host.heard + host.log).none { it.contains(samsung.token) || it.contains(samsung.pin) })
    }

    @Test fun noMeansNothingIsPaired() {
        withSamsung()
        assertTrue(say("Koppel den Fernseher"))
        assertTrue(say("Nein"))
        assertEquals("Gut, ich koppele nichts.", host.replies.last())
        assertEquals(listOf("search"), net.outward)
        assertTrue(store.tvs.isEmpty())
        assertFalse(lane.awaitingAnswer())
    }

    @Test fun anotherSentenceDropsTheQuestionAndKeepsItsOwnRoute() {
        withSamsung()
        assertTrue(say("Koppel den Fernseher"))
        assertFalse(lane.answer("Wie wird das Wetter morgen?"))
        lane.reset()
        assertFalse(lane.awaitingAnswer())
        assertTrue(store.tvs.isEmpty())
    }

    @Test fun aRefusalAtTheTelevisionIsReportedAndNothingIsStored() {
        withSamsung()
        samsung.ownerAllows = false
        assertTrue(say("Koppel den Fernseher"))
        assertTrue(say("Ja"))
        assertTrue(host.said.last(), host.said.last().startsWith("Der Fernseher hat die Verbindung abgelehnt."))
        assertTrue(store.tvs.isEmpty())
    }

    // ── power, follow-ups and honesty ───────────────────────────────────────────────────────────────────────

    @Test fun powerFollowsTheTelevisionsReportedState() {
        pairedSamsung()
        assertTrue(say("Schalte den Fernseher aus"))
        assertEquals("Der Fernseher ist aus.", host.replies.last())
        assertEquals("standby", samsung.state)
        assertTrue(say("Fernseher aus"))
        assertEquals("Der Fernseher ist schon aus.", host.replies.last())
        assertTrue(say("Schalte den Fernseher ein"))
        assertEquals("Der Fernseher ist an.", host.replies.last())
        assertEquals(samsung.address, net.wakes.single().second.text)
        assertTrue(say("Mach den Fernseher an"))
        assertEquals("Der Fernseher ist schon an.", host.replies.last())
    }

    @Test fun whatTheRemoteCannotDoIsSaidNotFaked() {
        pairedSamsung()
        assertTrue(say("Fernseher lauter"))
        val keys = samsung.keys.size
        // „Auf 30“ right after a volume order is the volume – which Samsung's remote cannot set exactly.
        assertTrue(say("auf 30"))
        assertEquals(keys, samsung.keys.size)
        assertTrue(host.replies.last(), host.replies.last().startsWith("Eine genaue Lautstärke kann ich beim Samsung-Fernseher"))
        assertTrue(say("Schalte den Fernseher auf ORF eins"))
        assertTrue(host.replies.last().contains("sag mir die Nummer des Senders"))
        assertTrue(say("Ton aus"))
        assertTrue(host.replies.last().contains("meldet nicht zurück"))
    }

    @Test fun aChangedCertificateStopsEverything() {
        pairedSamsung()
        store.tvs = listOf(store.tvs.single().copy(pin = "ef".repeat(32)))
        val lane = OwnerHomeLane(host, { store }, { net })
        assertTrue(lane.accepts("Fernseher lauter") && lane.handle("Fernseher lauter"))
        assertTrue(host.replies.last(), host.replies.last().startsWith("Der Fernseher zeigt ein anderes Zertifikat"))
        assertTrue(samsung.keys.isEmpty())
    }

    @Test fun withoutATelevisionInTheWlanTheOwnerHearsWhy() {
        net.answers = emptyList()
        assertTrue(say("Schalte den Fernseher ein"))
        assertTrue(host.replies.last().startsWith("Solange der Fernseher aus ist, finde ich ihn nicht im WLAN."))
        assertTrue(say("Schalte den Fernseher auf 4"))
        assertTrue(host.replies.last().startsWith("Im WLAN hat sich kein Fernseher gemeldet"))
        net.noWlan = true
        assertTrue(say("Such meine Geräte im WLAN"))
        assertEquals(HomeTvControl.NO_WLAN, host.replies.last())
        host.busy = true
        net.noWlan = false
        assertTrue(say("Such meine Geräte im WLAN"))
        assertEquals("Gerade läuft noch ein anderer Auftrag. Sag es mir gleich noch einmal.", host.replies.last())
    }

    // ── LG: pairing from the device list, station names from the television's own list ──────────────────────

    @Test fun lgIsPairedFromTheDeviceListAndStationsComeFromItsOwnList() {
        withLg()
        assertTrue(say("Welche Geräte sind im WLAN?"))
        assertTrue(host.replies.last(), host.replies.last().startsWith("Im WLAN gefunden: LG webOS-Fernseher (192.168.1.21)."))
        assertTrue(say("ja gern"))
        val tv = store.tvs.single()
        assertEquals(lg.clientKey, tv.secret)
        assertEquals(listOf("ORF1 HD", "ORF 2 W HD", "Deutsche Welle", "ProSieben Austria"), tv.channels.map { it.name })
        assertTrue(host.said.last().contains("4 Sender"))

        // A station by name is taken because the television's own list has it.
        assertTrue(lane.accepts("Schalte auf Pro Sieben"))
        assertFalse(lane.accepts("Schalte um auf Deutsch"))
        assertTrue(say("Schalte auf Pro Sieben"))
        assertEquals("Erledigt: Sender ProSieben Austria.", host.replies.last())
        assertEquals("id-p7", lg.payloads.last()!!.getString("channelId"))

        // Several stations fit: asked back, nothing chosen for the owner.
        assertTrue(say("Schalte auf ORF"))
        assertTrue(lane.awaitingAnswer())
        assertTrue(host.replies.last(), host.replies.last().startsWith("Welchen Sender meinst du: 1. ORF1 HD (Platz 1), 2. ORF 2 W HD (Platz 2)"))
        assertTrue(say("die zweite"))
        assertEquals("id-orf2", lg.payloads.last()!!.getString("channelId"))
        assertEquals("Erledigt: Sender ORF 2 W HD.", host.replies.last())

        assertTrue(say("Fernseher auf HDMI 2"))
        assertEquals("HDMI_2", lg.payloads.last()!!.getString("inputId"))
        // LG cannot be switched on over its socket; without the hardware address the owner is told what is missing.
        assertTrue(say("Fernseher aus"))
        assertTrue(say("Fernseher an"))
        assertTrue(host.replies.last().startsWith("Zum Einschalten über das Netz brauche ich die Hardware-Adresse"))
        assertTrue(say("Die MAC-Adresse vom Fernseher ist 02:11:22:33:44:55"))
        assertTrue(say("Fernseher an"))
        assertEquals("192.168.1.21", net.wakes.single().second.text)
    }

    // ── Sony: named by the owner, switched over Simple IP ───────────────────────────────────────────────────

    @Test fun sonyIsEnteredByItsAddressAndAnswersEachCommand() {
        net.devices[sony.address] = sony
        assertTrue(say("Mein Fernseher ist ein Sony mit der Adresse 192.168.1.30"))
        assertTrue(host.replies.last(), host.replies.last().endsWith("Soll ich mich mit ihm verbinden?"))
        assertTrue(net.outward.isEmpty())
        assertTrue(say("ok"))
        assertEquals(HomeAdapter.SONY_SIMPLE_IP, store.tvs.single().adapter)
        assertTrue(say("Fernseher lauter"))
        assertEquals("Erledigt: lauter.", host.replies.last())
        assertEquals("*SCIRCC0000000000000030", sony.commands.last())
        sony.enabled = false
        assertTrue(say("Fernseher leiser"))
        assertTrue(host.replies.last().startsWith("Der Sony BRAVIA-Fernseher antwortet nicht"))
    }

    // ── status and forgetting ───────────────────────────────────────────────────────────────────────────────

    @Test fun statusAndForgetting() {
        assertTrue(say("Ist der Fernseher gekoppelt?"))
        assertTrue(host.replies.last().startsWith("Ich bin mit keinem Fernseher gekoppelt."))
        pairedSamsung()
        assertTrue(say("Welcher Fernseher ist gekoppelt?"))
        assertTrue(host.replies.last(), host.replies.last().startsWith("Gekoppelt bin ich mit dem Samsung-Fernseher"))
        assertTrue(say("Koppel den Fernseher"))
        assertTrue(host.replies.last().startsWith("Mit dem Samsung-Fernseher"))
        assertTrue(say("Vergiss den Fernseher"))
        assertTrue(store.tvs.isEmpty())
        assertFalse(lane.accepts("Schalte auf 4"))
        assertFalse(lane.accepts("lauter"))
    }

    @Test fun choicesAreReadAsNumbersOrdinalsAndBrands() {
        assertEquals(1, OwnerHomeLane.pick("die zweite", 3))
        assertEquals(0, OwnerHomeLane.pick("Nummer 1", 3))
        assertEquals(2, OwnerHomeLane.pick("drei", 3))
        assertNull(OwnerHomeLane.pick("vier", 3))
        assertNull(OwnerHomeLane.pick("die zweite bitte und dann lauter", 3))
        val targets = listOf(HomePairTarget(HomeAdapter.SAMSUNG_TIZEN, LocalIpv4.parse("192.168.1.20")!!, "", null),
            HomePairTarget(HomeAdapter.LG_WEBOS, LocalIpv4.parse("192.168.1.21")!!, "", null))
        assertEquals(HomeAdapter.LG_WEBOS, OwnerHomeLane.brand("den LG", targets)?.adapter)
        assertNull(OwnerHomeLane.brand("Sony", targets))
    }
}
