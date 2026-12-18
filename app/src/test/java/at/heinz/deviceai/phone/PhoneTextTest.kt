package at.heinz.deviceai.phone

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PhoneTextTest {
    private val family = "\ud83d\udc68\u200d\ud83d\udc69\u200d\ud83d\udc67" // three people joined by zero-width joiners

    @Test fun ordinaryTextIsVisible() {
        for (text in listOf("Komme später", "Grüße aus Wien – bis 18:30!", "100 % sicher? Ja.", "😀 passt", family,
            "naïve façade", "Привет", "你好", "a\u00a0b", "a\u202fb"))
            assertTrue(text, PhoneText.visibleLine(text))
        assertTrue(PhoneText.visible("Zeile 1\nZeile 2", newline = true))
    }

    @Test fun theLineFeedCountsOnlyWhereALineBreakIsAllowed() {
        assertFalse(PhoneText.visibleLine("a\nb"))
        assertFalse(PhoneText.visible("a\r\nb", newline = true))
    }

    @Test fun charactersNobodyCanSeeAreRefused() {
        val hidden = mapOf(
            "NUL" to "\u0000", "tab" to "\t", "carriage return" to "\r", "escape" to "\u001b", "delete" to "\u007f",
            "C1 control" to "\u0085", "right-to-left override" to "\u202e", "left-to-right embedding" to "\u202a",
            "isolate" to "\u2066", "pop isolate" to "\u2069", "right-to-left mark" to "\u200f",
            "zero-width space" to "\u200b", "byte order mark" to "\ufeff", "soft hyphen" to "\u00ad",
            "word joiner" to "\u2060", "line separator" to "\u2028", "paragraph separator" to "\u2029",
            "private use" to "\ue000", "unassigned" to "\u0378", "lone high surrogate" to "\ud83d",
            "lone low surrogate" to "\ude00", "tag character" to "\udb40\udc41")
        for ((name, character) in hidden) {
            assertFalse(name, PhoneText.visibleLine("Hallo${character}Anna"))
            assertFalse("$name at the end", PhoneText.visible("Hallo$character", newline = true))
            assertNull(name, PhoneText.message("Hallo${character}Anna", PhoneText.MAX_SMS))
        }
        // A high surrogate followed by something that is no low surrogate is still half a pair.
        assertFalse(PhoneText.visibleLine("\ud83da"))
    }

    @Test fun aMessageIsTakenAsItIsOrNotAtAll() {
        assertEquals("Komme  später,\nbis  dann", PhoneText.message("  Komme  später,\nbis  dann \n", PhoneText.MAX_SMS))
        assertNull(PhoneText.message("", PhoneText.MAX_SMS))
        assertNull(PhoneText.message("   \n ", PhoneText.MAX_SMS))
    }

    @Test fun theLengthLimitHoldsOnBothSides() {
        assertEquals(PhoneText.MAX_SMS, PhoneText.message("a".repeat(PhoneText.MAX_SMS), PhoneText.MAX_SMS)!!.length)
        assertNull(PhoneText.message("a".repeat(PhoneText.MAX_SMS + 1), PhoneText.MAX_SMS))
        // Outer whitespace does not count, but only a bounded amount of it is looked at.
        assertEquals("a", PhoneText.message(" ".repeat(60) + "a", 1))
        assertNull(PhoneText.message(" ".repeat(100) + "a", 1))
        assertNull(PhoneText.message("a".repeat(1_000_000), PhoneText.MAX_REPLY))
        assertNull(PhoneText.message(" ".repeat(1_000_000), PhoneText.MAX_REPLY))
    }

    @Test fun theLineLimitHolds() {
        val thirtyLines = (1..PhoneText.MAX_LINES).joinToString("\n") { "Zeile $it" }
        assertEquals(thirtyLines, PhoneText.message(thirtyLines, PhoneText.MAX_REPLY))
        assertNull(PhoneText.message(thirtyLines + "\nnoch eine", PhoneText.MAX_REPLY))
        assertNull(PhoneText.message("a" + "\n".repeat(500) + "b", PhoneText.MAX_REPLY))
    }

    @Test fun aLabelNeverCarriesWhatCouldMisleadTheReader() {
        assertEquals("Anna Beispiel", PhoneText.label("  Anna \n\t Beispiel "))
        assertEquals("Anna (Büro)", PhoneText.label("Anna [Büro]"))
        // A name that tries to turn the line around or to hide a part of it loses exactly those characters.
        assertEquals("Annagepj.exe", PhoneText.label("Anna\u202egepj.exe"))
        assertEquals("Anna", PhoneText.label("\u200bAn\u0000na\u2069\ud83d"))
        assertEquals("", PhoneText.label("\u202e\u200b\u0000"))
        assertEquals("", PhoneText.label(""))
        assertEquals(family, PhoneText.label(family))
    }

    @Test fun aLongLabelEndsVisiblyAndNeverInHalfACharacter() {
        val long = PhoneText.label("a".repeat(200))
        assertEquals(PhoneText.MAX_NAME, long.length)
        assertTrue(long.endsWith("…"))
        assertEquals("a".repeat(60), PhoneText.label("a".repeat(60)))
        // The cut would fall between the two halves of the emoji: the whole emoji goes.
        val cut = PhoneText.label("a".repeat(58) + "😀" + "bbbb")
        assertEquals("a".repeat(58) + "…", cut)
        assertTrue(PhoneText.visibleLine(cut))
        assertEquals("abcd…", PhoneText.label("abcdefghij", 5))
    }

    @Test fun anOversizedLabelIsNotScannedToItsEnd() {
        // Only a bounded prefix is read; what follows cannot make the label longer or slower.
        val label = PhoneText.label("x".repeat(2_000_000) + "\u202e")
        assertEquals(PhoneText.MAX_NAME, label.length)
        assertEquals("", PhoneText.label("\u0000".repeat(2_000_000) + "Anna"))
    }
}
