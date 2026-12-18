package at.heinz.deviceai.documents.studio

import java.util.Base64
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class StudioMarkupTest {
    // ── clean ────────────────────────────────────────────────────────────────────────────────────────────────────

    @Test fun cleanDropsControlCharacters() {
        assertEquals("abcdef", StudioMarkup.clean("a\u0000b\u0007c\u001Bd\u007Fe\u009Ff"))
    }

    @Test fun cleanDropsInvisibleFormatCharactersThatCanHideOrReorderText() {
        // Right-to-left override, isolates, byte order mark, soft hyphen, zero width space, word joiner.
        assertEquals("kehrtum isoliert marke weich null fuge",
            StudioMarkup.clean("kehrt\u202Eum \u2066isoliert\u2069 \uFEFFmarke \u00ADweich \u200Bnull \u2060fuge"))
    }

    @Test fun cleanKeepsTheTwoJoinersThatComposedSignsNeed() {
        val family = "\uD83D\uDC68\u200D\uD83D\uDC69\u200D\uD83D\uDC67"
        assertEquals(family, StudioMarkup.clean(family))
        assertEquals("می\u200Cخواهم", StudioMarkup.clean("می\u200Cخواهم"))
    }

    @Test fun cleanDropsLoneSurrogatesAndKeepsWholePairs() {
        assertEquals("einzeln und ganz \uD83D\uDE00", StudioMarkup.clean("\uD800 einzeln \uDC00 und ganz \uD83D\uDE00"))
        assertEquals("ab", StudioMarkup.clean("a\uDBFFb"))
    }

    @Test fun cleanDropsNonCharacters() {
        assertEquals("abc", StudioMarkup.clean("a\uFFFEb\uFFFFc\uFDD0\uFDEF"))
        assertEquals("xy", StudioMarkup.clean("x" + String(Character.toChars(0x1FFFE)) + String(Character.toChars(0x10FFFF)) + "y"))
    }

    @Test fun cleanTurnsTabsAndRunsOfBlanksIntoOneBlank() {
        assertEquals("a b c", StudioMarkup.clean("  a\t\tb     c  "))
    }

    @Test fun cleanFoldsLineBreaksToBlanksUnlessTheyAreKept() {
        assertEquals("eins zwei drei", StudioMarkup.clean("eins\r\nzwei\n\n\ndrei"))
        assertEquals("eins\nzwei\n\ndrei", StudioMarkup.clean("eins \r\n zwei\n\n\n\n\ndrei", keepLineBreaks = true))
        assertEquals("a\nb\nc\nd", StudioMarkup.clean("a\rb\u2028c\u0085d", keepLineBreaks = true))
        assertEquals("a\n\nb", StudioMarkup.clean("a\u2029\u2029\u2029b", keepLineBreaks = true))
    }

    @Test fun cleanKeepsABlankAtEitherEndOnlyWhenAsked() {
        assertEquals("mitte", StudioMarkup.clean("  mitte \n"))
        assertEquals(" mitte ", StudioMarkup.clean("  mitte  ", trim = false))
        assertEquals("", StudioMarkup.clean(" \t \r\n "))
    }

    @Test fun cleanKeepsOrdinaryTextOfManyScripts() {
        val text = "Größe: 5 m² – „Zitat“ … 日本語 العربية ελληνικά 😀 § 75 ZPO"
        assertEquals(text, StudioMarkup.clean(text))
        // A non-breaking blank is content (it holds a number and its unit together) and stays.
        assertEquals("5\u00A0%", StudioMarkup.clean("5\u00A0%"))
    }

    @Test fun cleanCopesWithAVeryLongHostileInput() {
        val hostile = ("\u0000\u202E<script>\t" + "x".repeat(50)).repeat(20_000)
        val cleaned = StudioMarkup.clean(hostile)
        assertFalse(cleaned.any { it.code < 0x20 || it == '\u202E' })
        assertTrue(cleaned.length < hostile.length)
    }

    // ── escape ───────────────────────────────────────────────────────────────────────────────────────────────────

    @Test fun escapeWritesTheFiveMarkupCharactersAsReferences() {
        assertEquals("&lt;a href=&quot;x&quot; b=&#39;y&#39;&gt; &amp; &amp;amp;", StudioMarkup.escape("<a href=\"x\" b='y'> & &amp;"))
    }

    @Test fun escapeDropsWhatXmlDoesNotAllow() {
        assertEquals("ab\tc\nd", StudioMarkup.escape("a\u0000b\tc\nd\u000B\u000C\u001F"))
        assertEquals("xy", StudioMarkup.escape("x\uFFFE\uFFFFy"))
        assertEquals("xy", StudioMarkup.escape("x\uD83Dy"))
        assertEquals("x\uD83D\uDE00y", StudioMarkup.escape("x\uD83D\uDE00y"))
    }

    @Test fun everyHostileStringStaysTextWhenParsed() {
        StudioTestSupport.HOSTILE.forEach { hostile ->
            val xml = "<r a=\"" + StudioMarkup.line(hostile) + "\">" + StudioMarkup.line(hostile) + "</r>"
            val root = StudioTestSupport.parse(xml).documentElement
            assertEquals(hostile, 0, root.childNodes.let { nodes -> (0 until nodes.length).count { nodes.item(it) is org.w3c.dom.Element } })
            assertEquals(hostile, 1, root.attributes.length)
            assertEquals(hostile, StudioMarkup.clean(hostile), root.textContent)
            assertEquals(hostile, StudioMarkup.clean(hostile), root.getAttribute("a"))
        }
    }

    @Test fun linesTurnsOnlyItsOwnLineBreaksIntoBreakElements() {
        assertEquals("eins<br/>zwei", StudioMarkup.lines("eins\nzwei"))
        assertEquals("&lt;br/&gt;<br/>echt", StudioMarkup.lines("<br/>\necht"))
        assertEquals(" mit Rand ", StudioMarkup.lines(" mit Rand ", trim = false))
        assertEquals("mit Rand", StudioMarkup.lines(" mit Rand "))
    }

    // ── cssString ────────────────────────────────────────────────────────────────────────────────────────────────

    @Test fun cssStringLeavesOnlyLettersDigitsBlanksAndEscapes() {
        val allowed = Regex("([\\p{L}\\p{N} ]|\\\\[0-9A-F]{1,6} )*")
        (StudioTestSupport.HOSTILE + listOf("Bericht 2026 · Zl. 12/26-3", "a\"b\\c\nd", "50 % – „fertig“", "</style>", "x; } @page { size: 1mm }")).forEach { text ->
            val css = StudioMarkup.cssString(text)
            assertTrue("unexpected character in: $css", allowed.matches(css))
            listOf("\"", "<", ">", "&", "\n", "/", ";", "{", "}", "(", ")", "@", ":", "'").forEach { assertFalse("$it in $css", it in css) }
        }
    }

    @Test fun cssStringReadsBackAsTheCleanedText() {
        (StudioTestSupport.HOSTILE + listOf("Bericht 2026 · Zl. 12/26-3", "a\"b\\c", "5 \\ 6", "Ende mit Backslash\\", "\\41 ist kein A", "😀 Größe")).forEach { text ->
            assertEquals(StudioMarkup.clean(text), StudioTestSupport.cssUnescape(StudioMarkup.cssString(text)))
        }
    }

    @Test fun cssStringKeepsABlankThatFollowsAnEscapedCharacter() {
        // „a: b“ – the colon is escaped, the escape ends with a blank, the real blank follows.
        assertEquals("a\\3A  b", StudioMarkup.cssString("a: b"))
        assertEquals("a: b", StudioTestSupport.cssUnescape("a\\3A  b"))
    }

    // ── link ─────────────────────────────────────────────────────────────────────────────────────────────────────

    @Test fun linkAcceptsPlainWebAndMailAddresses() {
        listOf("https://example.org", "http://example.org/", "https://example.org/a/b?c=d&e=f#g", "HTTPS://EXAMPLE.ORG/x",
            "https://example.org:8443/x", "https://sub.example.co.at/%C3%A4", "http://[2001:db8::1]/x",
            "mailto:max.mustermann@example.org", "MAILTO:a+b@example.org").forEach {
            assertEquals(it, StudioMarkup.link(it))
        }
        assertEquals("https://example.org", StudioMarkup.link("  https://example.org  "))
    }

    @Test fun linkRefusesEverythingThatIsNotAPlainWebOrMailAddress() {
        listOf(null, "", "   ", "javascript:alert(1)", "JaVaScRiPt:alert(1)", "java\tscript:alert(1)", "java\nscript:alert(1)",
            "data:text/html,<script>alert(1)</script>", "data:text/html;base64,PHNjcmlwdD4=", "vbscript:msgbox(1)",
            "file:///etc/passwd", "content://media/external/file/1", "intent://scan/#Intent;scheme=zxing;end",
            "about:blank", "blob:https://example.org/1", "tel:+431234567", "ftp://example.org/x",
            "https://user:pass@example.org/", "https://user@example.org/", "https:///ohne-host", "https:example.org",
            "https://", "//example.org/x", "example.org", "/etc/passwd", "https://example.org/a b",
            "https://example.org/\"onmouseover=\"alert(1)", "https://example.org/'x", "https://example.org/<x>",
            "https://example.org\\@evil.example", "https://exämple.org/", "https://example.org/ä", "https://example.org/\u202Egpj.exe",
            "mailto:a@b", "mailto:a@example.org?subject=x", "mailto:<script>@example.org", "mailto:",
            "https://example.org/" + "a".repeat(StudioRules.MAX_LINK)).forEach {
            assertNull(it.toString().take(60), StudioMarkup.link(it))
        }
    }

    @Test fun linkOfMaximalLengthIsStillAccepted() {
        val link = "https://example.org/" + "a".repeat(StudioRules.MAX_LINK - 20)
        assertEquals(StudioRules.MAX_LINK, link.length)
        assertEquals(link, StudioMarkup.link(link))
    }

    // ── dataUri ──────────────────────────────────────────────────────────────────────────────────────────────────

    @Test fun dataUriCarriesTheMimeTypeAndTheBytesUnchanged() {
        val bytes = ByteArray(300) { (it * 7).toByte() }
        val uri = StudioMarkup.dataUri(StudioImage(StudioImage.Format.JPEG, bytes, "x"))
        assertTrue(uri.startsWith("data:image/jpeg;base64,"))
        assertArrayEquals(bytes, Base64.getDecoder().decode(uri.substringAfter(",")))
        assertTrue(Regex("data:image/jpeg;base64,[A-Za-z0-9+/]+={0,2}").matches(uri))
    }

    // ── numbers ──────────────────────────────────────────────────────────────────────────────────────────────────

    @Test fun numbersAreWrittenWithCommaPointGroupsAndARealMinus() {
        assertEquals("1.234.567,89", StudioNumbers.format(1234567.891, 2))
        assertEquals("0", StudioNumbers.format(0.0, 0))
        assertEquals("999", StudioNumbers.format(999.0, 0))
        assertEquals("1.000", StudioNumbers.format(1000.0, 0))
        assertEquals("\u22121,5", StudioNumbers.format(-1.5, 1))
        assertEquals("\u221212.345", StudioNumbers.format(-12345.0, 0))
        assertEquals("0,13", StudioNumbers.format(0.125, 2))
        assertEquals("3", StudioNumbers.format(2.5, 0))
        assertEquals("1.000.000.000.000.000", StudioNumbers.format(1e15, 0))
        assertEquals("0,000001", StudioNumbers.format(1e-6, 6))
    }

    @Test fun aValueThatRoundsToZeroCarriesNoMinus() {
        assertEquals("0,00", StudioNumbers.format(-0.004, 2))
        assertEquals("0", StudioNumbers.format(-0.0, 0))
    }

    @Test fun decimalsAreBoundedAndNonNumbersRefused() {
        assertEquals("1,000000", StudioNumbers.format(1.0, 99))
        assertEquals("2", StudioNumbers.format(1.6, -3))
        assertThrows(IllegalArgumentException::class.java) { StudioNumbers.format(Double.NaN, 0) }
        assertThrows(IllegalArgumentException::class.java) { StudioNumbers.format(Double.POSITIVE_INFINITY, 0) }
    }

    @Test fun decimalsForFindsTheFewestDecimalsThatLoseNothing() {
        assertEquals(0, StudioNumbers.decimalsFor(emptyList()))
        assertEquals(0, StudioNumbers.decimalsFor(listOf(1.0, 250.0, -3.0)))
        assertEquals(1, StudioNumbers.decimalsFor(listOf(1.0, 2.5)))
        assertEquals(2, StudioNumbers.decimalsFor(listOf(1.25, 2.5)))
        assertEquals(2, StudioNumbers.decimalsFor(listOf(1.2345)))
        // A binary fraction that no two decimals hold exactly is printed with two, rounded.
        assertEquals(2, StudioNumbers.decimalsFor(listOf(0.1 + 0.2)))
        assertEquals("0,30", StudioNumbers.format(0.1 + 0.2, 2))
        assertEquals(0, StudioNumbers.decimalsFor(listOf(1e15)))
    }

    @Test fun coordinatesAreShortPlainAndNeverMinusZero() {
        assertEquals("0", StudioNumbers.coordinate(0.0))
        assertEquals("0", StudioNumbers.coordinate(-0.0))
        assertEquals("0", StudioNumbers.coordinate(-0.001))
        assertEquals("0", StudioNumbers.coordinate(1e-9))
        assertEquals("100", StudioNumbers.coordinate(100.0))
        assertEquals("1.01", StudioNumbers.coordinate(1.005))
        assertEquals("-12.5", StudioNumbers.coordinate(-12.5))
        assertEquals("123456.79", StudioNumbers.coordinate(123456.789))
        assertEquals("10000000000", StudioNumbers.coordinate(1e10))
        assertThrows(IllegalArgumentException::class.java) { StudioNumbers.coordinate(Double.NaN) }
        assertThrows(IllegalArgumentException::class.java) { StudioNumbers.coordinate(Double.NEGATIVE_INFINITY) }
    }
}
