package at.heinz.deviceai.smarthome

import at.heinz.deviceai.media.hub.MediaReference
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The recogniser of the television's apps: the owner's phrasings with the television as the place, and the sentences
 * that must stay with the other lanes. Pure; no device, no network.
 */
class TvWishesTest {

    @Test fun openingAnAppNeedsTheTelevisionAsThePlace() {
        mapOf(
            "Öffne Netflix am Fernseher" to "Netflix",
            "Starte YouTube auf dem TV" to "YouTube",
            "Mach Disney Plus am Fernseher auf" to "Disney Plus",
            "Mach Netflix am Fernseher an" to "Netflix",
            "Kannst du Netflix am Fernseher öffnen?" to "Netflix",
            "Öffne die App ORF ON auf dem Fernseher im Wohnzimmer" to "ORF ON",
            "Öffne bitte die Netflix-App am Fernseher" to "Netflix",
            "Ruf YouTube am Fernseher auf" to "YouTube",
            "Amazon Prime am Fernseher öffnen" to "Amazon Prime",
            "Hey Continuum, starte mal Joyn auf dem Smart TV" to "Joyn",
            "Öffne Kino Plus am großen Fernseher" to "Kino Plus"
        ).forEach { (sentence, app) -> assertEquals(sentence, TvWish.OpenApp(app), TvWishes.parse(sentence)) }
    }

    @Test fun questionsAboutTheAppsAndTheTelevisionsState() {
        assertEquals(TvWish.ListApps, TvWishes.parse("Welche Apps hat der Fernseher?"))
        assertEquals(TvWish.ListApps, TvWishes.parse("Welche Apps sind auf dem Fernseher?"))
        assertEquals(TvWish.ListApps, TvWishes.parse("Was für Apps gibt es am Fernseher"))
        assertEquals(TvWish.ListApps, TvWishes.parse("Zeig mir alle Apps vom Fernseher"))
        assertEquals(TvWish.RefreshApps, TvWishes.parse("Lies die Apps vom Fernseher neu ein"))
        assertEquals(TvWish.RefreshApps, TvWishes.parse("Aktualisiere die Apps vom Fernseher"))
        assertEquals(TvWish.RunningApp, TvWishes.parse("Welche App läuft gerade am Fernseher?"))
        assertEquals(TvWish.RunningApp, TvWishes.parse("Welche App ist offen auf dem TV?"))
        assertEquals(TvWish.Abilities, TvWishes.parse("Was kannst du am Fernseher?"))
        assertEquals(TvWish.Abilities, TvWishes.parse("Was kannst du alles am Fernseher machen?"))
        assertEquals(TvWish.Abilities, TvWishes.parse("Was kannst du mit dem Fernseher machen?"))
        assertEquals(TvWish.Abilities, TvWishes.parse("Was kannst du am Fernseher anklicken?"))
        // The search inside an app is opened by the owner; the lane says so instead of pretending.
        assertEquals(TvWish.OpenSearch, TvWishes.parse("Öffne die Suche am Fernseher"))
        assertEquals(TvWish.OpenSearch, TvWishes.parse("Mach die Tastatur am Fernseher auf"))
    }

    @Test fun aSearchInAnAppKeepsTheOwnersWords() {
        assertEquals(TvWish.Search("Netflix", "Inception"), TvWishes.parse("Such Inception auf Netflix am Fernseher"))
        assertEquals(TvWish.Search("YouTube", "Katzenvideos"), TvWishes.parse("Zeig Katzenvideos auf YouTube am Fernseher"))
        assertEquals(TvWish.Search("YouTube", "Katzen"), TvWishes.parse("Such auf YouTube nach Katzen am Fernseher"))
        assertEquals(TvWish.Search("Spotify", "Queen", play = true), TvWishes.parse("Spiel Queen auf Spotify am Fernseher"))
        assertEquals(TvWish.Search("Netflix", "Inception", play = true), TvWishes.parse("Spiel Inception auf Netflix am Fernseher"))
        assertEquals(TvWish.Search("Netflix", "Inception"), TvWishes.parse("Kannst du Inception auf Netflix am Fernseher suchen?"))
        assertEquals(TvWish.Search("Disney Plus", "Bluey"), TvWishes.parse("Such auf Disney Plus nach Bluey am Fernseher"))
        assertEquals(TvWish.Search("ARD Mediathek", "Tatort"), TvWishes.parse("Such Tatort in der ARD Mediathek am Fernseher"))
        assertEquals(TvWish.Search("Prime Video", "Der Herr der Ringe"),
            TvWishes.parse("Such nach Der Herr der Ringe bei Prime Video am Fernseher"))
        // The app first, then the search in it, in one sentence.
        assertEquals(TvWish.Search("Netflix", "Inception"), TvWishes.parse("Öffne Netflix am Fernseher und such nach Inception"))
        assertEquals(TvWish.Search("YouTube", "Katzen"), TvWishes.parse("Starte YouTube auf dem TV und such dort nach Katzen"))
        assertEquals(TvWish.Search("Kino Plus", "Inception"), TvWishes.parse("Öffne Kino Plus am Fernseher und suche Inception"))
        // Without an app the search goes into whatever app the owner opens the search of.
        assertEquals(TvWish.Search(null, "Tatort"), TvWishes.parse("Such Tatort am Fernseher"))
        // „Deutsch“ is no app: the whole phrase is the search.
        assertEquals(TvWish.Search(null, "Filme auf Deutsch"), TvWishes.parse("Such Filme auf Deutsch am Fernseher"))
        // An app only the television's own list knows.
        val kino = { name: String -> name == "Kino Plus" }
        assertEquals(TvWish.Search("Kino Plus", "Inception", play = true),
            TvWishes.parse("Spiel Inception auf Kino Plus am Fernseher", kino))
        assertNull(TvWishes.parse("Spiel Inception auf Kino Plus am Fernseher"))
    }

    @Test fun playingWithoutAnAppTheNewestVideoAndALink() {
        assertEquals(TvWish.PlayWithoutApp("Queen"), TvWishes.parse("Spiel Musik von Queen am Fernseher"))
        assertEquals(TvWish.NewestVideo("Beispielkanal"), TvWishes.parse("Spiel das neueste Video von Beispielkanal am Fernseher"))
        assertEquals(TvWish.NewestVideo("Beispielkanal"),
            TvWishes.parse("Zeig das neueste YouTube-Video von Beispielkanal auf dem Fernseher"))
        val video = MediaReference.YouTubeVideo("Abc123_-xyZ")
        assertEquals(TvWish.Video(video), TvWishes.parse("Spiel https://youtu.be/Abc123_-xyZ am Fernseher"))
        assertEquals(TvWish.Video(video), TvWishes.parse("Zeig das Video https://www.youtube.com/watch?v=Abc123_-xyZ auf dem TV"))
        assertEquals(TvWish.Video(MediaReference.YouTubeVideo("Abc123_-xyZ", 90)),
            TvWishes.parse("Spiel https://www.youtube.com/watch?v=Abc123_-xyZ&t=90 am Fernseher ab"))
        // A link that is not YouTube's, a question with a link, a link without the television: none.
        assertNull(TvWishes.parse("Spiel https://example.com/watch?v=Abc123_-xyZ am Fernseher"))
        assertNull(TvWishes.parse("Spiel https://youtu.be/Abc123_-xyZ am Fernseher?"))
        assertNull(TvWishes.parse("Spiel https://youtu.be/Abc123_-xyZ"))
    }

    @Test fun typingNeedsTheTelevisionOrAFollowUp() {
        assertEquals(TvWish.Type("Inception"), TvWishes.parse("Tipp Inception am Fernseher ein"))
        assertEquals(TvWish.Type("Der Pate"), TvWishes.parse("Gib am Fernseher Der Pate ein"))
        assertNull(TvWishes.parse("Tipp Inception ein"))
        assertEquals(TvWish.Type("Inception"), TvWishes.followUp("Tipp Inception ein"))
        assertEquals(TvWish.Type("Bluey"), TvWishes.followUp("Bitte tippe Bluey ein"))
        assertEquals(TvWish.Search(null, "Bluey"), TvWishes.followUp("Such dort nach Bluey"))
        assertEquals(TvWish.Search(null, "Bluey"), TvWishes.followUp("Such in der App nach Bluey"))
        listOf("Tipp Inception ein?", "Öffne Netflix", "Such Inception", "Lauter", "Ruf Anna an", "").forEach {
            assertNull(it, TvWishes.followUp(it))
        }
    }

    @Test fun sentencesOfOtherLanesStayWithThem() {
        listOf(
            // Media without the television as the place.
            "Öffne Netflix", "Starte YouTube", "Öffne Spotify", "Spiel Queen auf Spotify", "Such Katzenvideos auf YouTube",
            "Zeig mir das neueste Video von Beispielkanal", "Spiel Musik von YouTube", "Geh auf YouTube", "Wechsle zu Spotify",
            "Spiel https://youtu.be/Abc123_-xyZ",
            // The programme is not the device.
            "Was läuft heute im Fernsehen?", "Such Inception im Fernsehen", "Öffne Netflix im Fernsehen",
            // The media area's own wishes for the television, and the television's own orders.
            "Mach die Musik am Fernseher lauter", "Spiel das Video auf dem Fernseher", "Pausiere das Video am Fernseher",
            "Mach den Fernseher an", "Schalte den Fernseher ein", "Mach den Fernseher lauter", "Sender 4 am Fernseher",
            "Ist der Fernseher an?", "Starte den Fernseher neu", "Such meine Geräte im WLAN", "Koppel den Fernseher",
            // Parts of the television, never an app; two orders in one are not one app.
            "Öffne die Einstellungen am Fernseher", "Öffne das Menü am Fernseher", "Öffne die Quelle am Fernseher",
            "Öffne Netflix am Fernseher und mach lauter", "Starte Netflix oder YouTube am Fernseher",
            // Other lanes.
            "Ruf Anna an", "Ruf Anna am Fernseher an", "Navigiere nach Linz", "Fahr mich nach Hause", "Wie wird das Wetter morgen?",
            "Was steht morgen im Kalender?", "Erstelle einen Termin am Freitag", "Lies das Dokument am Fernseher vor",
            "Öffne den Akt am Handy", "Schreib ein Programm in Kotlin", "Zeig den Avatar am Fernseher",
            "Wie viel Sprit hat das Auto?", "Zeig mir die Kamera am Hauptplatz", "Was kannst du?", "Welche Apps hast du?",
            "Such im Internet nach Fernsehern", "Öffne Netflix am Handy",
            // Two places, purchases and rentals, nothing to say.
            "Öffne Netflix am Fernseher auf dem TV", "Kauf mir Inception auf Prime Video am Fernseher",
            "Leih Inception auf Prime Video am Fernseher aus", "Am Fernseher", "Öffne am Fernseher", "?"
        ).forEach { assertNull(it, TvWishes.parse(it)) }
    }

    @Test fun boundsAndTheTelevisionWord() {
        assertNull(TvWishes.parse(null))
        assertNull(TvWishes.parse("Öffne Netflix am Fernseher " + "x".repeat(TvWishes.MAX_TEXT)))
        assertNull(TvWishes.parse("Öffne Net\u0000flix am Fernseher"))
        assertNull(TvWishes.parse("Öffne Net\u200Bflix am Fernseher"))
        assertNull(TvWishes.parse("Öffne " + "N".repeat(TvApps.MAX_SPOKEN + 1) + " am Fernseher"))
        assertNull(TvWishes.parse("Such " + "a".repeat(TvWishes.MAX_QUERY + 1) + " am Fernseher"))
        assertTrue(TvWishes.namesTelevision("Fernseher im Wohnzimmer"))
        assertTrue(TvWishes.namesTelevision("großen TV"))
        assertTrue(TvWishes.namesTelevision("Wohnzimmerfernseher"))
        assertFalse(TvWishes.namesTelevision("Beamer"))
        assertFalse(TvWishes.namesTelevision("Küchenradio"))
    }
}
