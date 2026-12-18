package at.heinz.deviceai.smarthome

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The television's apps by name: what the owner says against the list the television gave, the list read out, and
 * what may be typed. The lists are invented examples in the shape the televisions give them.
 */
class TvAppsTest {
    private val samsung = listOf(TvApp("3201907018807", "Netflix", 2), TvApp("111299001912", "YouTube", 2),
        TvApp("3201611010983", "YouTube Kids", 2), TvApp("3201901017640", "Disney+", 2),
        TvApp("3201910019365", "Prime Video", 2), TvApp("3201412000679", "ARD Mediathek", 2),
        TvApp("3201705012365", "ZDF Mediathek", 2), TvApp("orf.on.app", "ORF ON"), TvApp("org.tizen.browser", "Internet", 4))

    private fun found(spoken: String): String? = (TvApps.resolve(spoken, samsung) as? TvAppMatch.Found)?.app?.name

    @Test fun theOwnersWordsFindTheTelevisionsOwnApp() {
        assertEquals("Netflix", found("Netflix"))
        assertEquals("Netflix", found("netflix"))
        assertEquals("Netflix", found("die App Netflix"))
        assertEquals("Netflix", found("Netflix-App"))
        assertEquals("Netflix", found("Netflix App"))
        assertEquals("Disney+", found("Disney Plus"))
        assertEquals("Disney+", found("Disney+"))
        assertEquals("Disney+", found("Disney"))
        assertEquals("Prime Video", found("Amazon Prime"))
        assertEquals("Prime Video", found("Prime Video"))
        assertEquals("Prime Video", found("Amazon Prime Video"))
        assertEquals("ORF ON", found("ORF TVthek"))
        assertEquals("ORF ON", found("ORF ON"))
        assertEquals("ORF ON", found("ORF"))
        assertEquals("Internet", found("Browser"))
        assertEquals("ARD Mediathek", found("ARD-Mediathek"))
        // „YouTube“ is the app of that name, not a question between YouTube and YouTube Kids.
        assertEquals("YouTube", found("YouTube"))
        assertEquals("YouTube", found("jutjub"))
        assertEquals("YouTube Kids", found("YouTube Kids"))
    }

    @Test fun severalFittingAppsAreAQuestionAndMissingOnesAreNone() {
        val both = TvApps.resolve("Mediathek", samsung)
        assertEquals(TvAppMatch.Ambiguous(listOf(samsung[5], samsung[6])), both)
        assertEquals("Welche meinst du: 1. ARD Mediathek, 2. ZDF Mediathek?", TvApps.question((both as TvAppMatch.Ambiguous).apps))
        assertEquals(TvAppMatch.None, TvApps.resolve("Spotify", samsung))
        assertEquals(TvAppMatch.None, TvApps.resolve("Joyn", samsung))
        assertEquals(TvAppMatch.None, TvApps.resolve("N", samsung))
        assertEquals(TvAppMatch.None, TvApps.resolve("", samsung))
        assertEquals(TvAppMatch.None, TvApps.resolve("Netflix", emptyList()))
        assertEquals(TvAppMatch.None, TvApps.resolve("x".repeat(200), samsung))
        // At most four choices, in the television's order.
        val many = (1..6).map { TvApp("app.mediathek$it", "Mediathek $it") }
        assertEquals(TvApps.MAX_CHOICES, (TvApps.resolve("Mediathek", many) as TvAppMatch.Ambiguous).apps.size)
        // One app under two identifiers counts once.
        val twice = listOf(TvApp("11101200001", "Netflix"), TvApp("3201907018807", "Netflix"))
        assertEquals(TvAppMatch.Found(twice[0]), TvApps.resolve("Netflix", twice))
    }

    @Test fun anAppTheCatalogueDoesNotKnowIsFoundByTheTelevisionsName() {
        val lg = listOf(TvApp("com.example.kino", "Kino Plus"), TvApp("netflix", "Netflix"))
        assertEquals(TvAppMatch.Found(lg[0]), TvApps.resolve("Kino Plus", lg))
        assertEquals(TvAppMatch.Found(lg[0]), TvApps.resolve("Kino", lg))
        assertEquals(TvAppMatch.None, TvApps.resolve("Ki", lg))
    }

    @Test fun theListIsReadOutShortAndHonestAboutItsSource() {
        assertEquals("Am Fernseher sind 3 Apps: Netflix, YouTube und YouTube Kids.",
            TvApps.listing(samsung.take(3), TvAppSource.LISTED, "Fernseher"))
        assertEquals("Am Fernseher ist eine App: Netflix.", TvApps.listing(samsung.take(1), TvAppSource.LISTED, "Fernseher"))
        assertEquals("Seine vollständige App-Liste gibt der Fernseher nicht heraus. Bestätigt hat er mir diese 2 bekannten " +
            "Apps: Netflix und YouTube.", TvApps.listing(samsung.take(2), TvAppSource.CONFIRMED, "Fernseher"))
        assertEquals("Der Fernseher hat mir keine Apps genannt.", TvApps.listing(emptyList(), TvAppSource.LISTED, "Fernseher"))
        assertEquals("Der Fernseher gibt mir seine App-Liste nicht und hat mir auch keine bekannte App bestätigt.",
            TvApps.listing(emptyList(), TvAppSource.NONE, "Fernseher"))
        val fifteen = (1..15).map { TvApp("app.nr$it", "App $it") }
        assertEquals("App 1, App 2, App 3, App 4, App 5, App 6, App 7, App 8, App 9, App 10, App 11, App 12 und 3 weitere",
            TvApps.names(fifteen))
        assertEquals("Am Fernseher sind 15 Apps: " + TvApps.names(fifteen) + ".", TvApps.listing(fifteen, TvAppSource.LISTED, "Fernseher"))
    }

    @Test fun onlyNamesThatAreNeverAStationCountAsClearlyAnApp() {
        assertTrue(TvApps.clearlyApp("Netflix"))
        assertTrue(TvApps.clearlyApp("Disney Plus"))
        assertTrue(TvApps.clearlyApp("YouTube"))
        assertFalse(TvApps.clearlyApp("ARTE"))
        assertFalse(TvApps.clearlyApp("Internet"))
        assertFalse(TvApps.clearlyApp("ORF 1"))
        assertFalse(TvApps.clearlyApp("Kanal 4"))
        assertEquals(TvApps.key("Disney+"), TvApps.key("Disney Plus"))
        assertEquals("Prime Video", TvApps.entry("Amazon Prime")?.name)
        assertNull(TvApps.entry("Beispielkanal"))
    }

    @Test fun appsAreOnlyWhatTheTelevisionCouldName() {
        listOf("", " ", "a b", "x\"y", "a/b", "x".repeat(129), "-start").forEach {
            assertFalse(it, TvApps.validId(it))
            assertTrue(it, runCatching { TvApp(it, "Name") }.isFailure)
        }
        listOf("3201907018807", "org.tizen.browser", "youtube.leanback.v4", "com.webos.app.browser", "netflix").forEach {
            assertTrue(it, TvApps.validId(it))
        }
        assertTrue(runCatching { TvApp("netflix", " ") }.isFailure)
        assertTrue(runCatching { TvApp("netflix", "n".repeat(TvApps.MAX_NAME + 1)) }.isFailure)
    }

    @Test fun onlyATitleInWordsIsTyped() {
        assertNull(TvTyping.refusal("Inception"))
        assertNull(TvTyping.refusal("Herr der Ringe 2"))
        assertNull(TvTyping.refusal("Amélie"))
        assertTrue(TvTyping.allowed("Bluey"))
        // Digits alone could answer a PIN pad (a profile lock, a purchase).
        assertEquals("Nur Ziffern und Zeichen tippe ich nicht ein – das Feld könnte nach einer PIN fragen. Gib „1234“ bitte " +
            "selbst mit der Fernbedienung ein.", TvTyping.refusal("1234"))
        assertFalse(TvTyping.allowed("0000"))
        assertFalse(TvTyping.allowed("12 34"))
        listOf("", " Inception", "Inception ", "a\nb", "a\u200Bb", "x".repeat(TvTyping.MAX + 1)).forEach {
            assertEquals(it, "Das ist kein Text, den ich eintippe.", TvTyping.refusal(it))
        }
    }
}
