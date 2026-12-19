package at.heinz.deviceai.smarthome

import at.heinz.deviceai.lanes.OwnerAreaLanes
import at.heinz.deviceai.lanes.OwnerAreaRegistry
import at.heinz.deviceai.understanding.OwnerIntentLane
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The Zuhause lane with the television's apps, end to end against invented televisions: the list, opening an app,
 * the question among several, a missing app, a television that is off, the search and its keyboard, YouTube – and that
 * nothing leaves the phone before the owner's yes where a question is due. Names, addresses and keys are made up.
 */
class OwnerHomeLaneTvAppsTest {
    private val host = FakeAreaHost()
    private val net = FakeHomeNet()
    private val store = MemoryTvStore()
    private var clock = 1_800_000_000_000L
    private val lane = OwnerHomeLane(host, { store }, { net }, { clock })

    private val samsung = FakeSamsungTv("192.168.1.20")
    private val lg = FakeLgTv("192.168.1.21")

    private fun withSamsung() {
        net.devices[samsung.address] = samsung
        net.answers = listOf(ssdpAnswer(samsung.address, HomeDeviceCatalog.SAMSUNG_REMOTE))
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

    private fun pairedLg() {
        withLg()
        assertTrue(say("Koppel den Fernseher"))
        assertTrue(say("Ja"))
        assertEquals(1, store.tvs.size)
    }

    private val appSentences = listOf("Öffne Netflix am Fernseher", "Starte YouTube auf dem TV", "Mach Disney Plus am Fernseher auf",
        "Welche Apps hat der Fernseher?", "Lies die Apps vom Fernseher neu ein", "Welche App läuft gerade am Fernseher?",
        "Was kannst du am Fernseher?", "Such Inception auf Netflix am Fernseher", "Zeig Katzenvideos auf YouTube am Fernseher",
        "Spiel das neueste Video von Beispielkanal am Fernseher", "Spiel https://youtu.be/Abc123_-xyZ am Fernseher",
        "Tipp Inception am Fernseher ein", "Öffne die Suche am Fernseher", "Schalte den Fernseher auf Netflix")

    /** Media and other lanes' sentences without the television as the place: never this lane's. */
    private val others = listOf("Öffne Netflix", "Starte YouTube", "Öffne Spotify", "Spiel Queen auf Spotify",
        "Such Katzenvideos auf YouTube", "Zeig mir das neueste Video von Beispielkanal", "Spiel https://youtu.be/Abc123_-xyZ",
        "Was läuft heute im Fernsehen?", "Such Inception im Fernsehen", "Mach die Musik am Fernseher lauter",
        "Spiel das Video auf dem Fernseher", "Ruf Anna an", "Navigiere nach Linz", "Wie wird das Wetter morgen?",
        "Kauf mir Inception auf Prime Video am Fernseher", "Such Inception", "Öffne die Einstellungen am Fernseher")

    // ── recogniser ───────────────────────────────────────────────────────────────────────────────────────────

    @Test fun appSentencesAreTakenWithoutAnySideEffect() {
        withSamsung()
        appSentences.forEach { assertTrue(it, lane.accepts(it)) }
        others.forEach { assertFalse(it, lane.accepts(it)) }
        assertTrue(net.outward.isEmpty() && net.requests.isEmpty())
        assertTrue(host.accepted.isEmpty() && host.heard.isEmpty() && host.jobs.isEmpty())
        assertEquals(0, store.saves)
    }

    @Test fun otherLanesSentencesStayWithThemAlsoRightAfterAnAppOrder() {
        pairedSamsung()
        assertTrue(say("Öffne Netflix am Fernseher"))
        others.forEach { assertFalse("gleich nach einer App: $it", lane.accepts(it)) }
        // The lane's own short follow-ups are taken in that window, and only there.
        assertTrue(lane.accepts("Tipp Inception ein"))
        assertTrue(lane.accepts("Such dort nach Inception"))
        host.now += OwnerHomeLane.FOLLOW_WINDOW_MS + 1
        assertFalse(lane.accepts("Tipp Inception ein"))
        assertFalse(lane.accepts("Such dort nach Inception"))
    }

    @Test fun theRegistrySendsAppSentencesHereAndLeavesTheOthers() {
        val lanes = OwnerAreaLanes(OwnerAreaRegistry.lanes(FakeAreaHost()))
        listOf("Öffne Netflix am Fernseher", "Welche Apps hat der Fernseher?", "Was kannst du am Fernseher?",
            "Such Inception auf Netflix am Fernseher").forEach { assertEquals(it, OwnerIntentLane.DEVICE_HOME, lanes.winner(it)) }
        others.forEach { assertNotEquals(it, OwnerIntentLane.DEVICE_HOME, lanes.winner(it)) }
    }

    // ── before the first pairing: ask, then carry the app wish out ──────────────────────────────────────────

    @Test fun anAppWishBeforeThePairingAsksFirstAndIsCarriedOutAfterTheYes() {
        withSamsung()
        assertTrue(say("Öffne Netflix am Fernseher"))
        // Searching is reading; nothing is opened, launched or typed before the owner's yes.
        assertEquals(listOf("search"), net.outward)
        assertTrue(samsung.launched.isEmpty())
        assertTrue(lane.awaitingAnswer())
        val question = host.replies.last()
        assertTrue(question, question.contains("Deinen Auftrag am Fernseher erledige ich gleich im Anschluss."))
        assertTrue(question, question.endsWith("Soll ich mich mit ihm koppeln?"))

        assertTrue(say("Ja"))
        assertEquals(1, samsung.prompts)
        val tv = store.tvs.single()
        assertEquals(TvAppSource.LISTED, tv.appsSource)
        assertEquals(5, tv.apps.size)
        assertEquals(clock, tv.appsAt)
        assertTrue(host.said.last(), host.said.last().startsWith("Gekoppelt mit dem Samsung-Fernseher"))
        assertTrue(host.said.last(), host.said.last().endsWith("Seine Apps kenne ich jetzt auch (5)."))
        // Then the app, directly.
        assertEquals(listOf("3201907018807 DEEP_LINK"), samsung.launched)
        assertEquals("Netflix ist offen.", host.replies.last())
        // The app list holds no secret, and the secret never reaches what the owner hears.
        assertTrue((host.heard + host.log).none { it.contains(samsung.token) || it.contains(samsung.pin) })
    }

    @Test fun noBeforeThePairingMeansNothingAtAll() {
        withSamsung()
        assertTrue(say("Such Inception auf Netflix am Fernseher"))
        assertTrue(say("Nein"))
        assertEquals("Gut, ich koppele nichts.", host.replies.last())
        assertEquals(listOf("search"), net.outward)
        assertTrue(store.tvs.isEmpty() && samsung.launched.isEmpty() && samsung.typed.isEmpty())
    }

    @Test fun questionsBeforeThePairingAreAnsweredWithoutTheNetwork() {
        withSamsung()
        assertTrue(say("Welche Apps hat der Fernseher?"))
        assertEquals("Ich bin noch mit keinem Fernseher gekoppelt; seine Apps lese ich nach der Kopplung. Sag „Koppel den " +
            "Fernseher“.", host.replies.last())
        assertTrue(say("Was kannst du am Fernseher?"))
        assertTrue(host.replies.last().startsWith("Ich bin noch mit keinem Fernseher gekoppelt. Nach der Kopplung"))
        assertTrue(net.outward.isEmpty() && host.jobs.isEmpty())
    }

    // ── after the pairing: directly ─────────────────────────────────────────────────────────────────────────

    @Test fun theListIsReadOutAndReadAgainWhenItIsOld() {
        pairedSamsung()
        val jobs = host.jobs.size
        assertTrue(say("Welche Apps hat der Fernseher?"))
        assertEquals("Am Fernseher sind 5 Apps: Netflix, YouTube, YouTube Kids, Disney+ und Internet.", host.replies.last())
        // A fresh list is read out without asking the television.
        assertEquals(jobs, host.jobs.size)
        clock += HomeTvAppControl.LIST_MAX_AGE_MS + 1
        samsung.apps = samsung.apps + Triple("3201807016597", "Apple TV", 2)
        assertTrue(say("Welche Apps hat der Fernseher?"))
        assertEquals("Am Fernseher sind 6 Apps: Netflix, YouTube, YouTube Kids, Disney+, Internet und Apple TV.", host.replies.last())
        assertEquals(clock, store.tvs.single().appsAt)
        samsung.apps = samsung.apps.drop(1)
        assertTrue(say("Lies die Apps vom Fernseher neu ein"))
        assertEquals("Am Fernseher sind 5 Apps: YouTube, YouTube Kids, Disney+, Internet und Apple TV.", host.replies.last())
        assertEquals(5, store.tvs.single().apps.size)
    }

    @Test fun anAppOpensDirectlyFromTheTelevisionsOwnList() {
        pairedSamsung()
        assertTrue(say("Öffne Netflix am Fernseher"))
        assertFalse(lane.awaitingAnswer())
        assertEquals("Netflix ist offen.", host.replies.last())
        assertTrue(host.log.any { it.endsWith("· App Netflix") })
        assertTrue(say("Mach Disney Plus am Fernseher auf"))
        assertEquals("Disney+ ist offen.", host.replies.last())
        assertTrue(say("Starte YouTube auf dem TV"))
        assertEquals("YouTube ist offen.", host.replies.last())
        // A name that is only ever an app opens it, also in the words of a station order.
        assertTrue(say("Schalte den Fernseher auf Netflix"))
        assertEquals("Netflix ist offen.", host.replies.last())
        assertEquals(listOf("3201907018807", "3201901017640", "111299001912", "3201907018807"), samsung.launched.map { it.substringBefore(' ') })
        assertEquals(1, samsung.prompts)
        assertTrue(samsung.keys.isEmpty())
    }

    @Test fun severalFittingAppsAreAQuestionAndTheAnswerOpensOne() {
        samsung.apps = listOf(Triple("3201412000679", "ARD Mediathek", 2), Triple("3201705012365", "ZDF Mediathek", 2),
            Triple("3201907018807", "Netflix", 2))
        pairedSamsung()
        assertTrue(say("Öffne die Mediathek am Fernseher"))
        assertEquals("Welche meinst du: 1. ARD Mediathek, 2. ZDF Mediathek?", host.replies.last())
        assertTrue(lane.awaitingAnswer())
        assertTrue(samsung.launched.isEmpty())
        assertTrue(say("die zweite"))
        assertEquals("ZDF Mediathek ist offen.", host.replies.last())
        assertTrue(say("Öffne Mediathek am Fernseher"))
        assertTrue(say("ARD"))
        assertEquals("ARD Mediathek ist offen.", host.replies.last())
        assertTrue(say("Öffne Mediathek am Fernseher"))
        assertTrue(say("Nein"))
        assertEquals("Gut, ich öffne nichts.", host.replies.last())
        assertEquals(listOf("3201705012365", "3201412000679"), samsung.launched.map { it.substringBefore(' ') })
    }

    @Test fun aMissingAppIsSaidAndNothingStarts() {
        pairedSamsung()
        assertTrue(say("Öffne Spotify am Fernseher"))
        assertEquals("„Spotify“ steht nicht in der App-Liste des Fernsehers. Er hat: Netflix, YouTube, YouTube Kids, Disney+ und " +
            "Internet.", host.replies.last())
        assertTrue(samsung.launched.isEmpty())
    }

    @Test fun aTelevisionInStandbyIsSwitchedOnBeforeTheApp() {
        pairedSamsung()
        samsung.state = "standby"
        assertTrue(say("Öffne Netflix am Fernseher"))
        assertEquals("Der Fernseher ist an. Netflix ist offen.", host.replies.last())
        assertEquals(samsung.address, net.wakes.single().second.text)
    }

    @Test fun aChangedCertificateStopsTheAppOrder() {
        pairedSamsung()
        store.tvs = listOf(store.tvs.single().copy(pin = "ef".repeat(32)))
        val fresh = OwnerHomeLane(host, { store }, { net }, { clock })
        assertTrue(fresh.accepts("Öffne Netflix am Fernseher") && fresh.handle("Öffne Netflix am Fernseher"))
        assertEquals(HomeTvControl.CERTIFICATE_CHANGED, host.replies.last())
        assertTrue(samsung.launched.isEmpty())
    }

    // ── search and keyboard ─────────────────────────────────────────────────────────────────────────────────

    @Test fun aSearchOpensTheAppAndTypesOnlyOnceItsKeyboardIsOpen() {
        pairedSamsung()
        samsung.keyboardOpens = true
        assertTrue(say("Such Inception auf Netflix am Fernseher"))
        assertEquals("Netflix ist offen. Öffne in Netflix bitte die Suche – selbst öffnen kann ich sie nicht; sobald die " +
            "Tastatur aufgeht, tippe ich „Inception“ ein.", host.replies.last())
        assertEquals("Ich habe „Inception“ in das offene Eingabefeld am Fernseher geschickt; bestätigt hat er es nicht. " +
            "Auswählen und abspielen machst du – Käufe, Leihen, Profile und Anmeldungen bestätige ich nie.", host.said.last())
        assertEquals(listOf("Inception"), samsung.typed)
        // Nothing confirms the field: no ENTER, no end of input.
        assertTrue(samsung.keys.isEmpty())
        assertEquals(listOf("SendInputString"), samsung.remote)
        assertTrue(host.jobs.contains("Tastatur am Fernseher"))
    }

    @Test fun withoutAKeyboardNothingIsTypedAndTheFollowUpTypesLater() {
        pairedSamsung()
        assertTrue(say("Such Bluey auf Disney Plus am Fernseher"))
        assertEquals("Die Tastatur am Fernseher hat sich nicht gemeldet; ich habe nichts eingetippt. Sag „Tipp Bluey ein“ und " +
            "öffne dann die Suche – sobald die Tastatur aufgeht, tippe ich.", host.said.last())
        assertTrue(samsung.typed.isEmpty())
        samsung.keyboardOpens = true
        assertTrue(say("Tipp Bluey ein"))
        assertEquals("Ich warte auf die Tastatur am Fernseher; sobald sie aufgeht, tippe ich „Bluey“ ein.", host.replies.last())
        assertEquals(listOf("Bluey"), samsung.typed)
        // Digits alone are not typed: the field could be a PIN pad.
        val jobs = host.jobs.size
        assertTrue(say("Tipp 1234 am Fernseher ein"))
        assertTrue(host.replies.last().startsWith("Nur Ziffern und Zeichen tippe ich nicht ein"))
        assertEquals(jobs, host.jobs.size)
        assertEquals(listOf("Bluey"), samsung.typed)
    }

    @Test fun theSearchOfAnAppIsOpenedByTheOwnerAndTheTextFollows() {
        pairedSamsung()
        assertTrue(say("Öffne die Suche am Fernseher"))
        assertEquals(HomeTvAppControl.SEARCH_SELF, host.replies.last())
        assertTrue(samsung.launched.isEmpty() && samsung.remote.isEmpty())
        samsung.keyboardOpens = true
        assertTrue(say("Tipp Inception ein"))
        assertEquals(listOf("Inception"), samsung.typed)
        assertTrue(say("Such Tatort am Fernseher"))
        assertEquals("Öffne am Fernseher die Suche der App; sobald die Tastatur aufgeht, tippe ich „Tatort“ ein.", host.replies.last())
        assertEquals(listOf("Inception", "Tatort"), samsung.typed)
    }

    @Test fun lgTypesIntoAFocusedFieldButNeverIntoAPasswordField() {
        pairedLg()
        lg.keyboard = true to true
        assertTrue(say("Tipp Geheimnis am Fernseher ein"))
        assertEquals("Das offene Feld am Fernseher ist ein Passwort- oder PIN-Feld; dort tippe ich nichts ein.", host.said.last())
        assertTrue(lg.inserted.isEmpty())
        lg.keyboard = true to false
        assertTrue(say("Tipp Inception ein"))
        assertEquals("„Inception“ steht im Eingabefeld am Fernseher. Auswählen und abspielen machst du – Käufe, Leihen, Profile " +
            "und Anmeldungen bestätige ich nie.", host.said.last())
        assertEquals(listOf("Inception"), lg.inserted)
    }

    // ── playing ─────────────────────────────────────────────────────────────────────────────────────────────

    @Test fun somethingToPlayWithoutAnAppIsAskedBack() {
        pairedSamsung()
        assertTrue(say("Spiel Musik von Queen am Fernseher"))
        assertEquals("In welcher App am Fernseher soll ich „Queen“ suchen? Sag zum Beispiel „Such Queen auf YouTube am " +
            "Fernseher“.", host.replies.last())
        assertTrue(samsung.launched.isEmpty())
    }

    @Test fun theNewestVideoIsNotInventedTheChannelIsSearchedInYouTube() {
        pairedSamsung()
        samsung.keyboardOpens = true
        assertTrue(say("Spiel das neueste Video von Beispielkanal am Fernseher"))
        assertEquals("Welches Video von „Beispielkanal“ das neueste ist, kann ich ohne YouTube-Zugang nicht nachschlagen; ich " +
            "suche den Kanal in YouTube am Fernseher. YouTube ist offen. Öffne in YouTube bitte die Suche – selbst öffnen kann " +
            "ich sie nicht; sobald die Tastatur aufgeht, tippe ich „Beispielkanal“ ein.", host.replies.last())
        assertEquals(listOf("111299001912 DEEP_LINK"), samsung.launched)
        assertEquals(listOf("Beispielkanal"), samsung.typed)
        assertTrue(samsung.dialBodies.isEmpty())
    }

    @Test fun aVideoLinkStartsOnTheTelevision() {
        pairedSamsung()
        samsung.dial = true
        net.answers = net.answers + dialAnswer(samsung.address)
        assertTrue(say("Spiel https://youtu.be/Abc123_-xyZ am Fernseher"))
        assertEquals("YouTube am Fernseher hat das Video angenommen.", host.replies.last())
        val body = samsung.dialBodies.single()
        assertTrue(body, Regex("pairingCode=[0-9a-f-]{36}&v=Abc123_-xyZ&t=0\\.0").matches(body))
        // Without DIAL: YouTube opens, and the owner hears that the video itself did not start.
        samsung.dial = false
        assertTrue(say("Spiel https://youtu.be/Abc123_-xyZ am Fernseher"))
        assertEquals("Ein Video direkt starten lässt dieser Fernseher von mir nicht zu. YouTube ist offen. Such das Video dort " +
            "bitte selbst.", host.replies.last())
    }

    @Test fun lgRunningAppAndWhatItCanDo() {
        pairedLg()
        assertTrue(say("Welche App läuft gerade am Fernseher?"))
        assertEquals("Vorne ist keine der Apps, die ich von ihm kenne – vermutlich das Fernsehprogramm oder ein Eingang.",
            host.replies.last())
        assertTrue(say("Öffne Amazon Prime am Fernseher"))
        assertEquals("Prime Video ist offen.", host.replies.last())
        assertTrue(say("Welche App läuft gerade am Fernseher?"))
        assertEquals("Vorne ist gerade Prime Video.", host.replies.last())
        assertTrue(say("Was kannst du am Fernseher?"))
        assertEquals("Der Fernseher ist an; vorne ist gerade Prime Video. Ich kann ihn ein- und ausschalten, Lautstärke und " +
            "Sender steuern, eine seiner 4 Apps öffnen und YouTube-Videos aus einem Link starten. Die Suche in einer App öffnest " +
            "du selbst; sobald seine Tastatur aufgeht, tippe ich den Titel ein – auswählen, abspielen und Käufe bleiben bei dir.",
            host.replies.last())
        assertTrue(net.wakes.isEmpty())
    }

    @Test fun sonyHasNoAppsAndSaysSo() {
        net.devices["192.168.1.30"] = FakeSonyTv("192.168.1.30")
        assertTrue(say("Mein Fernseher ist ein Sony mit der Adresse 192.168.1.30"))
        assertTrue(say("Ja"))
        assertEquals(HomeAdapter.SONY_SIMPLE_IP, store.tvs.single().adapter)
        assertTrue(say("Öffne Netflix am Fernseher"))
        assertEquals("Beim Sony BRAVIA-Fernseher kann ich keine Apps lesen oder öffnen; seine einfache IP-Steuerung kennt nur " +
            "Ein, Aus, Lautstärke, Sender und Eingänge.", host.replies.last())
        assertTrue(say("Welche Apps hat der Fernseher?"))
        assertTrue(host.replies.last().startsWith("Beim Sony BRAVIA-Fernseher kann ich keine Apps lesen"))
    }
}
