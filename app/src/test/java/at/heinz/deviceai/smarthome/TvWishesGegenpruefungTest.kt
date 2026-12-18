package at.heinz.deviceai.smarthome

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Gegenprüfung des Erkenners der Fernseher-Apps: Sätze, die die Spur nicht als App-Auftrag nehmen darf – Fragen ohne
 * Fragezeichen (die Spracheingabe liefert oft keins), verneinte Aufträge, zwei Aufträge in einem Satz, Folgesätze für
 * ein anderes Gerät – und ein Wunsch in der Ich-Form, der als App-Name „Ich möchte Netflix“ missverstanden wurde.
 * Erfundene Sätze und Geräte (192.168.1.20); kein Netz, kein echtes Gerät.
 */
class TvWishesGegenpruefungTest {
    private val host = FakeAreaHost()
    private val net = FakeHomeNet()
    private val store = MemoryTvStore()
    private var clock = 1_800_000_000_000L
    private val lane = OwnerHomeLane(host, { store }, { net }, { clock })
    private val samsung = FakeSamsungTv("192.168.1.20")

    /** The lane's own test of an app name: the catalogue, or the television's list matched in part. */
    private val tvApps = listOf(TvApp("3201907018807", "Netflix", 2), TvApp("111299001912", "YouTube", 2),
        TvApp("3201606009684", "Spotify", 2))
    private val known = { name: String -> TvApps.entry(name) != null || TvApps.resolve(name, tvApps) != TvAppMatch.None }

    private fun say(text: String): Boolean = if (lane.awaitingAnswer() && lane.answer(text)) true else {
        lane.reset()
        lane.accepts(text) && lane.handle(text)
    }

    private fun pairedSamsung() {
        net.devices[samsung.address] = samsung
        net.answers = listOf(ssdpAnswer(samsung.address, HomeDeviceCatalog.SAMSUNG_REMOTE))
        assertTrue(say("Koppel den Fernseher"))
        assertTrue(say("Ja"))
        assertEquals(1, store.tvs.size)
    }

    @Test fun aQuestionWithoutItsQuestionMarkIsNoAppOrder() {
        // Before: „Wie kann ich Netflix“ was taken as the name of an app to open.
        val questions = listOf("Wie kann ich Netflix am Fernseher starten", "Kann ich Netflix am Fernseher öffnen",
            "Soll ich YouTube am Fernseher starten", "Hey Continuum, wie kann ich Disney Plus am Fernseher starten",
            "Warum kann ich Netflix am Fernseher nicht öffnen")
        questions.forEach { assertNull(it, TvWishes.parse(it, known)) }
        // The lane's own questions and the polite order stay as they were.
        assertEquals(TvWish.ListApps, TvWishes.parse("Welche Apps hat der Fernseher", known))
        assertEquals(TvWish.RunningApp, TvWishes.parse("Welche App läuft gerade am Fernseher", known))
        assertEquals(TvWish.Abilities, TvWishes.parse("Was kannst du am Fernseher", known))
        assertEquals(TvWish.OpenApp("Netflix"), TvWishes.parse("Kannst du Netflix am Fernseher öffnen", known))
        // At the lane, the question went to the app list („„Wie kann ich Netflix“ steht nicht in der App-Liste …“)
        // instead of to the model.
        pairedSamsung()
        questions.forEach { assertFalse(it, lane.accepts(it)) }
    }

    @Test fun aWishInTheFirstPersonOpensTheAppItNames() {
        assertEquals(TvWish.OpenApp("Netflix"), TvWishes.parse("Ich möchte Netflix am Fernseher öffnen", known))
        assertEquals(TvWish.OpenApp("YouTube"), TvWishes.parse("Ich will YouTube am Fernseher starten", known))
        assertEquals(TvWish.OpenApp("Disney Plus"), TvWishes.parse("Wir würden gern Disney Plus am Fernseher öffnen", known))
        // Before: „„Ich möchte Netflix“ steht nicht in der App-Liste des Fernsehers. Er hat: Netflix, …“
        pairedSamsung()
        assertTrue(say("Ich möchte Netflix am Fernseher öffnen"))
        assertEquals("Netflix ist offen.", host.replies.last())
        assertEquals(listOf("3201907018807 DEEP_LINK"), samsung.launched)
    }

    @Test fun aNegatedOrderIsNoOrder() {
        // Before: the name with „nicht“ after it still matched the app in part – „Netflix nicht“ opened Netflix,
        // and „Gib nichts ein“ typed „nichts“.
        val negated = listOf("Öffne Netflix am Fernseher nicht", "Mach Netflix am Fernseher bloß nicht an",
            "Starte YouTube am Fernseher noch nicht", "Such Inception auf Netflix am Fernseher lieber nicht",
            "Gib am Fernseher nichts ein", "Such Inception nicht am Fernseher, sondern am Handy")
        negated.forEach { assertNull(it, TvWishes.parse(it, known)) }
        assertNull(TvWishes.followUp("Tipp nichts ein"))
        assertNull(TvWishes.followUp("Tipp Inception nicht ein"))
        pairedSamsung()
        negated.forEach { assertFalse(it, lane.accepts(it)) }
        assertTrue(samsung.launched.isEmpty() && samsung.typed.isEmpty())
    }

    @Test fun twoOrdersInOneSearchAreNotOneAppName() {
        // Before: „Netflix und mach lauter“ matched Netflix in part; Netflix opened, the second order was dropped unsaid.
        val twice = listOf("Such Inception auf Netflix am Fernseher und mach lauter",
            "Spiel Queen auf Spotify am Fernseher und kauf das Album",
            "Such auf Netflix und dann auf YouTube nach Inception am Fernseher")
        twice.forEach { assertNull(it, TvWishes.parse(it, known)) }
        // A title or a search with „und“ is still one.
        assertEquals(TvWish.Search("YouTube", "Tom und Jerry"), TvWishes.parse("Such Tom und Jerry auf YouTube am Fernseher", known))
        assertEquals(TvWish.Search(null, "Filme auf Deutsch und Englisch"),
            TvWishes.parse("Such Filme auf Deutsch und Englisch am Fernseher", known))
        pairedSamsung()
        twice.forEach { assertFalse(it, lane.accepts(it)) }
    }

    @Test fun aFollowUpForAnotherDeviceIsNotTypedIntoTheTelevision() {
        // Before: „Inception am Handy“ was waited for and typed into the television's keyboard.
        val elsewhere = listOf("Tipp Inception am Handy ein", "Gib Linz im Navi ein", "Tipp den Text auf dem Tablet ein",
            "Such dort nach Inception am Laptop")
        elsewhere.forEach { assertNull(it, TvWishes.followUp(it)) }
        assertEquals(TvWish.Type("Inception"), TvWishes.followUp("Tipp Inception ein"))
        pairedSamsung()
        assertTrue(say("Mach den Fernseher lauter"))
        // Right after a television order the short follow-up is taken, one for another device is not.
        assertTrue(lane.accepts("Tipp Inception ein"))
        elsewhere.forEach { assertFalse(it, lane.accepts(it)) }
    }
}
