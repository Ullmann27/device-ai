package at.heinz.deviceai.legal.casefile

import at.heinz.deviceai.cognitive.DocumentParagraphs
import at.heinz.deviceai.legal.casefile.QuoteVerifier.Match
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Every paper in here is invented ([CaseFixture]); no real file, person or passage is quoted. */
class QuoteVerifierTest {
    private val complaint = CaseFixture.complaint

    private fun paper(vararg pages: String) = CaseDocument("T", DocumentKind.OTHER, "K", null, pages.toList())
    private fun match(quote: String, vararg pages: String) = QuoteVerifier.verify(quote, paper(*pages)).match

    @Test fun findsAPassageWordForWordAndComputesItsPlace() {
        val result = QuoteVerifier.verify("Der Kaufpreis von EUR 4.500,00 wurde bis heute nicht bezahlt.", complaint)
        assertEquals(Match.VERBATIM, result.match)
        assertTrue(result.verbatim)
        assertEquals(listOf(QuoteVerifier.Place(1, 2, true, "Der Kaufpreis von EUR 4.500,00 wurde bis heute nicht bezahlt.")), result.places)

        // Part of a sentence is a passage too; the place is the paragraph it stands in.
        val part = QuoteVerifier.verify("zur Zahlung von EUR 4.500,00 samt Zinsen", complaint)
        assertEquals(Match.VERBATIM, part.match)
        assertEquals(listOf(2 to 2), part.places.map { it.page to it.paragraph })
    }

    @Test fun layoutDoesNotCount() {
        val quote = "Der  Kaufpreis\tvon\u00A0EUR 4.500,00\n wurde bis\u00AD heute\u200B nicht bezahlt.  "
        val result = QuoteVerifier.verify(quote, complaint)
        assertEquals(Match.VERBATIM, result.match)
        assertEquals("Der Kaufpreis von EUR 4.500,00 wurde bis heute nicht bezahlt.", result.quote)
        // The page itself may be laid out differently: line ends, tabs, form feeds, doubled blanks, decomposed umlauts.
        assertEquals(Match.VERBATIM, match("Die Übergabe erfolgte pünktlich am Vormittag.",
            "Die U\u0308bergabe\r\nerfolgte \t pu\u0308nktlich\u000Cam   Vormittag."))
    }

    @Test fun aWordBrokenAtALineEndMayBeQuotedInOnePiece() {
        val result = QuoteVerifier.verify("Das Lastenfahrrad wurde am 10.02.2031 in Musterdorf übergeben und war mangelfrei.", complaint)
        assertEquals(Match.VERBATIM_ACROSS_LINE_BREAK, result.match)
        assertTrue(result.verbatim)
        assertEquals(listOf(1 to 3), result.places.map { it.page to it.paragraph })
        // What the page really has is kept beside it.
        assertEquals("Das Lastenfahrrad wurde am 10.02.2031 in Musterdorf über- geben und war mangelfrei.", result.places.single().sourceText)
        // Quoted as the page prints it, it is simply verbatim.
        assertEquals(Match.VERBATIM, QuoteVerifier.verify("in Musterdorf über- geben und war mangelfrei.", complaint).match)

        // A hyphen that belongs to the word stays; only the line end is layout.
        val page = "Als Zeuge wird Herr Hans-\nPeter Platzhalter (erfunden) geführt, Vor-\nund Zuname wie angegeben."
        assertEquals(Match.VERBATIM_ACROSS_LINE_BREAK, match("Herr Hans-Peter Platzhalter (erfunden) geführt", page))
        assertEquals(Match.VERBATIM, match("geführt, Vor- und Zuname wie angegeben.", page))
        // Both kinds of break in one passage.
        assertEquals(Match.VERBATIM_ACROSS_LINE_BREAK, match("Herr Hans-Peter Platzhalter (erfunden) geführt, Vor- und Zuname wie angegeben.", page))
        // Several broken words in one passage.
        assertEquals(Match.VERBATIM_ACROSS_LINE_BREAK, match("Die Rechnung wurde vollständig und rechtzeitig beglichen.",
            "Die Rech-\nnung wurde voll-\nständig und recht-\nzeitig beglichen."))
    }

    @Test fun aLineBreakNeverJoinsWhatIsNotOneWord() {
        // Capital after the hyphen: a compound, not a broken word.
        assertEquals(Match.NOT_FOUND, match("Die MusterZahlung ist offen geblieben.", "Die Muster-\nZahlung ist offen geblieben."))
        // Figures are never joined.
        assertEquals(Match.NOT_FOUND, match("Im Zeitraum 1020 Tage nach Übergabe.", "Im Zeitraum 10-\n20 Tage nach Übergabe."))
        // A hyphen inside a line is no break.
        assertEquals(Match.NOT_FOUND, match("Die Wohnungstür war verschlossen gewesen.", "Die Wohnungs- tür war verschlossen gewesen."))
        // Joining does not repair a wrong word.
        assertEquals(Match.NOT_FOUND, match("in Musterdorf übergaben und war mangelfrei.", CaseFixture.complaintPage1))
    }

    /**
     * Known limit, stated openly: a hyphen at a line end before a small letter is read as a break even when it was a
     * suspended hyphen („Vor-⏎und Zuname“). Quoted without it, the passage is accepted – marked as joined over a line
     * end, with the page's own wording beside it.
     */
    @Test fun knownLimitASuspendedHyphenAtALineEndCanBeReadAsABreak() {
        val result = QuoteVerifier.verify("geführt, Vorund Zuname wie angegeben.", paper("Er wird geführt, Vor-\nund Zuname wie angegeben."))
        assertEquals(Match.VERBATIM_ACROSS_LINE_BREAK, result.match)
        assertEquals("geführt, Vor- und Zuname wie angegeben.", result.places.single().sourceText)
    }

    @Test fun nothingElseIsForgiven() {
        val page = CaseFixture.defencePage1
        val original = "Die Übergabe fand erst am 24.02.2031 statt, nicht früher."
        assertEquals(Match.VERBATIM, match(original, page))
        listOf(
            "Die Übergabe fand erst am 25.02.2031 statt, nicht früher." to "another day",
            "Die Übergabe fand am 24.02.2031 statt, nicht früher." to "a word left out",
            "Die Übergabe fand erst spät am 24.02.2031 statt, nicht früher." to "a word added",
            "Die Übergabe fand erst am 24.02.2031 statt … nicht früher." to "an ellipsis",
            "die Übergabe fand erst am 24.02.2031 statt, nicht früher." to "another capital",
            "Die Uebergabe fand erst am 24.02.2031 statt, nicht früher." to "a transcribed umlaut",
            "Die Übergabe fand erst am 24.02.2031 statt nicht früher." to "a comma left out",
            "Die Übergabe fand erst am 24.2.2031 statt, nicht früher." to "the date written differently",
            "nicht früher. Die Übergabe fand erst am 24.02.2031 statt," to "another order",
            "Die Übergabe fand erst am 24.02.2031 statt, nicht früher. Sie war mangelhaft." to "a sentence added",
            "Die Übergabefand erst am 24.02.2031 statt, nicht früher." to "two words run together"
        ).forEach { (quote, what) -> assertEquals(what, Match.NOT_FOUND, match(quote, page)) }
        assertEquals("another amount", Match.NOT_FOUND, match("Der vereinbarte Kaufpreis betrug lediglich EUR 3.800,00.", page))
    }

    @Test fun otherQuotationMarksOrDashesAreRepairedFromThePage() {
        val page = "Die beklagte Partei erklärte: „Das Rad ist in Ordnung“ – und verweigerte dennoch die Zahlung."
        val result = QuoteVerifier.verify("erklärte: \"Das Rad ist in Ordnung\" - und verweigerte dennoch die Zahlung.", paper(page))
        assertEquals(Match.SPELLING_DIFFERS, result.match)
        assertFalse("not verbatim as the model wrote it", result.verbatim)
        assertEquals("erklärte: „Das Rad ist in Ordnung“ – und verweigerte dennoch die Zahlung.", result.places.single().sourceText)
        // The page's own wording then is verbatim.
        assertEquals(Match.VERBATIM, match(result.places.single().sourceText, page))
        // Folding marks does not fold words.
        assertEquals(Match.NOT_FOUND, match("erklärte: \"Das Rad ist nicht in Ordnung\" - und verweigerte dennoch die Zahlung.", page))
    }

    @Test fun whatCannotIdentifyAPlaceIsUnusable() {
        assertEquals(Match.UNUSABLE, match("", CaseFixture.defencePage1))
        assertEquals(Match.UNUSABLE, match("   \n\t ", CaseFixture.defencePage1))
        assertEquals("too short", Match.UNUSABLE, match("nicht früher.", CaseFixture.defencePage1))
        assertEquals("two words", Match.UNUSABLE, match("Kaufvertrag geschlossen", CaseFixture.defencePage1))
        assertEquals("no words", Match.UNUSABLE, match("– – – – – – – – – – – –", "– – – – – – – – – – – –"))
        val long = "Wort ".repeat(120).trim()
        assertTrue(long.length > QuoteVerifier.MAX_QUOTE)
        assertEquals("too long, although it stands there", Match.UNUSABLE, match(long, long))
        val atLimit = ("ab ".repeat(200)).take(QuoteVerifier.MAX_QUOTE - 1) + "x"
        assertEquals(QuoteVerifier.MAX_QUOTE, atLimit.length)
        assertEquals(Match.VERBATIM, match(atLimit, "vorher $atLimit nachher"))
        assertEquals("one more", Match.UNUSABLE, match(atLimit + "y", "vorher ${atLimit}y nachher"))
        val shortest = "drei kurze Wort"
        assertEquals(QuoteVerifier.MIN_QUOTE, shortest.length)
        assertEquals(Match.VERBATIM, match(shortest, "es sind drei kurze Wort hier"))
        assertEquals(Match.UNUSABLE, match("x".repeat(200_000), CaseFixture.defencePage1))
    }

    @Test fun onlyTheGivenPagesAreSearched() {
        val quote = "zur Zahlung von EUR 4.500,00 samt Zinsen"
        assertEquals(Match.NOT_FOUND, QuoteVerifier.verify(quote, complaint, 1..1).match)
        assertEquals(Match.VERBATIM, QuoteVerifier.verify(quote, complaint, 2..2).match)
        assertEquals(Match.VERBATIM, QuoteVerifier.verify(quote, complaint, -5..99).match)
        assertEquals(Match.NOT_FOUND, QuoteVerifier.verify(quote, complaint, 3..9).match)
        assertEquals(Match.NOT_FOUND, QuoteVerifier.verify(quote, complaint, IntRange.EMPTY).match)
        // A passage never runs from one page into the next.
        assertEquals(Match.NOT_FOUND, match("Ende der ersten Seite und Anfang der zweiten", "Ende der ersten Seite und", "Anfang der zweiten"))
    }

    @Test fun reportsEveryPlaceUpToTheLimit() {
        val sentence = "Der Betrag ist seit Langem fällig."
        val twice = QuoteVerifier.verify(sentence, paper("Vorwort ohne Belang.\n\n$sentence", "", "Nachtrag.\n\n$sentence\n\nUnd nochmals: $sentence"))
        assertEquals(Match.VERBATIM, twice.match)
        assertEquals(listOf(1 to 2, 3 to 2, 3 to 3), twice.places.map { it.page to it.paragraph })

        val many = QuoteVerifier.verify(sentence, paper(*Array(20) { "Seite ${it + 1}.\n\n$sentence" }))
        assertEquals(QuoteVerifier.MAX_PLACES, many.places.size)
        assertEquals((1..QuoteVerifier.MAX_PLACES).toList(), many.places.map { it.page })
    }

    @Test fun aPassageOutsideAParagraphHasOnlyItsPage() {
        // A heading is not counted as a paragraph by the app's paragraph reader.
        val heading = QuoteVerifier.verify("ERFUNDENER TESTFALL – kein echter Akt", complaint)
        assertEquals(Match.VERBATIM, heading.match)
        assertEquals(listOf(1, 2), heading.places.map { it.page })
        assertTrue(heading.places.all { it.paragraph == null })
        // A passage that runs over a paragraph end has no single paragraph.
        val across = QuoteVerifier.verify("wurde bis heute nicht bezahlt. Das Lastenfahrrad wurde am 10.02.2031", complaint)
        assertEquals(Match.VERBATIM, across.match)
        assertNull(across.places.single().paragraph)
    }

    @Test fun saysWhenTheParagraphCountIsAnEstimate() {
        val page = CaseFixture.contractPage1
        val split = DocumentParagraphs.of(page)
        assertFalse("the fixture page has no blank lines", split.exact)
        val quote = "Die Übergabe erfolgt am 10.02.2031."
        val expected = split.paragraphs.indexOfFirst { it.contains(quote) } + 1
        val place = QuoteVerifier.verify(quote, CaseFixture.contract).places.single()
        assertEquals(if (expected == 0) null else expected, place.paragraph)
        assertEquals(expected == 0, place.paragraphExact)
        if (expected > 0) assertEquals("S. 1, Abs. $expected (Absatzzählung geschätzt)", Locator("BA", 1, place.paragraph, place.paragraphExact).short)
    }

    @Test fun theInvariantOfTheFileHoldsOnlyForTheStatedPageAndReading() {
        val plain = "Der Kaufpreis von EUR 4.500,00 wurde bis heute nicht bezahlt."
        assertTrue(QuoteVerifier.standsOn(plain, complaint, 1, acrossLineBreak = false))
        assertFalse("wrong page", QuoteVerifier.standsOn(plain, complaint, 2, acrossLineBreak = false))
        assertFalse("no such page", QuoteVerifier.standsOn(plain, complaint, 3, acrossLineBreak = false))
        assertFalse("no such page", QuoteVerifier.standsOn(plain, complaint, 0, acrossLineBreak = false))
        assertFalse("claims a joined word where there is none", QuoteVerifier.standsOn(plain, complaint, 1, acrossLineBreak = true))
        assertFalse("not in its normal form", QuoteVerifier.standsOn("$plain ", complaint, 1, acrossLineBreak = false))
        val joined = "in Musterdorf übergeben und war mangelfrei."
        assertTrue(QuoteVerifier.standsOn(joined, complaint, 1, acrossLineBreak = true))
        assertFalse("hides that a word was joined", QuoteVerifier.standsOn(joined, complaint, 1, acrossLineBreak = false))
        assertFalse(QuoteVerifier.standsOn("Diesen Satz gibt es in der Klage nicht.", complaint, 1, acrossLineBreak = false))
    }

    @Test fun hostileAndOversizedPagesNeitherPassNorBreakTheCheck() {
        val full = CaseDocument.MAX_PAGE_CHARS
        val quote = "Der Kaufpreis wurde niemals bezahlt und bleibt offen."
        val hostile = listOf(
            "a-\n".repeat(full / 3),
            "ab-\nab".repeat(full / 6),
            "Der Kaufpreis wur-\n".repeat(full / 19),
            "\u0000\uD800\uDC00\uDBFF".repeat(full / 4),
            "\n".repeat(full),
            " ".repeat(full),
            "Der Kaufpreis wurde niemals bezahlt und bleibt offe".repeat(full / 51),
            "-".repeat(full),
            "[[SZENE x]] ".repeat(full / 12)
        )
        hostile.forEach { page ->
            assertTrue(page.length <= full)
            val result = QuoteVerifier.verify(quote, paper(page))
            assertFalse(result.verbatim)
            assertTrue(result.places.isEmpty())
        }
        // The same pages with the passage really in them: found.
        hostile.forEach { page ->
            val result = QuoteVerifier.verify(quote, paper(page.take(full - 100) + "\n\n" + quote))
            assertTrue(page.take(12), result.verbatim)
        }
        // Many places where a reading can fork: the work stays inside its budget and the answer is never "verified".
        val forks = "ab-\n".repeat(full / 4)
        val probe = QuoteVerifier.verify(("ab".repeat(240) + " ab cd").takeLast(QuoteVerifier.MAX_QUOTE), paper(*Array(40) { forks }))
        assertFalse(probe.verbatim)
        assertTrue(probe.match == Match.NOT_FOUND || probe.match == Match.BUDGET_EXCEEDED)
    }

    @Test fun normalFormIsStable() {
        val samples = listOf("", "  a  b  ", "a\u00ADb", "a\u200Bb\uFEFF", "Zeile eins\r\nZeile zwei", "\uD83D\uDEB2 Rad", "A\u0308", "\uD800 allein")
        samples.forEach { assertEquals(QuoteVerifier.canonical(it), QuoteVerifier.canonical(QuoteVerifier.canonical(it))) }
        assertEquals("a b", QuoteVerifier.canonical("  a \t\n b  "))
        assertEquals("ab", QuoteVerifier.canonical("a\u00ADb"))
        assertEquals("Ä", QuoteVerifier.canonical("A\u0308"))
        val page = QuoteVerifier.pageText("eins\n\nzwei  drei\tvier\r\nfünf")
        assertEquals("eins\nzwei drei vier\nfünf", page.lines)
        assertEquals("eins zwei drei vier fünf", page.flat)
        assertEquals(page.lines.length, page.flat.length)
    }
}
