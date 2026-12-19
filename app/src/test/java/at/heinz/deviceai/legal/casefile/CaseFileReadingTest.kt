package at.heinz.deviceai.legal.casefile

import at.heinz.deviceai.ui.Command03HoloScript
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

/** The checks without a model – a quote, the dates of the papers – and the displays built from them. */
class CaseFileReadingTest {
    private val complaint = SessionPaper("Klage.pdf", CaseFixture.complaint)
    private val defence = SessionPaper("Klagebeantwortung.pdf", CaseFixture.defence)
    private val papers = listOf(complaint, defence)

    @Test
    fun aQuoteThatStandsThereWordForWord() {
        val result = QuoteCheck.check("Der Kaufpreis von EUR 4.500,00 wurde bis heute nicht bezahlt.", papers)
        assertEquals(QuoteCheck.Verdict.VERBATIM, result.verdict)
        assertEquals(listOf("Klage.pdf"), result.hits.map { it.paper.name })
        assertEquals(1, result.hits.single().places.single().page)
        assertEquals(2, result.hits.single().places.single().paragraph)

        // A word broken at the end of a line is still word for word – and the answer says so.
        val broken = QuoteCheck.check("Das Lastenfahrrad wurde am 10.02.2031 in Musterdorf übergeben und war mangelfrei.", papers)
        assertEquals(QuoteCheck.Verdict.VERBATIM, broken.verdict)
        assertTrue(broken.hits.single().acrossLineBreak)
        val text = CaseFileReports.quote(broken, SessionReading.Read(papers, emptyList()))
        assertTrue(text, Command03HoloScript.parse(text).text.contains("Ein Wort ist dort am Zeilenende getrennt."))
    }

    @Test
    fun otherDashesOtherCapitalsAndNothing() {
        // Only the dash differs: the paper's own wording is given.
        val dash = QuoteCheck.check("ERFUNDENER TESTFALL - kein echter Akt", papers)
        assertEquals(QuoteCheck.Verdict.SPELLING_DIFFERS, dash.verdict)
        assertEquals(listOf("Klage.pdf", "Klagebeantwortung.pdf"), dash.hits.map { it.paper.name })
        val said = Command03HoloScript.parse(CaseFileReports.quote(dash, SessionReading.Read(papers, emptyList()))).text
        assertTrue(said, said.contains("»ERFUNDENER TESTFALL – kein echter Akt«"))

        // Spoken without capitals and comma: the same words in the same order – reported as not word for word.
        val loose = QuoteCheck.check("die beklagte partei bestreitet dass das lastenfahrrad mangelfrei übergeben wurde", papers)
        assertEquals(QuoteCheck.Verdict.LOOSELY, loose.verdict)
        assertEquals("Klagebeantwortung.pdf", loose.hits.single().paper.name)
        val looseText = Command03HoloScript.parse(CaseFileReports.quote(loose, SessionReading.Read(papers, emptyList()))).text
        assertTrue(looseText, looseText.startsWith("Wortgleich steht das so nicht da."))
        assertTrue(looseText, looseText.contains("»Die beklagte Partei bestreitet, dass das Lastenfahrrad mangelfrei übergeben wurde«"))

        val missing = QuoteCheck.check("Das Lastenfahrrad wurde gestohlen und nie gefunden", papers)
        assertEquals(QuoteCheck.Verdict.NOT_FOUND, missing.verdict)
        val missingText = Command03HoloScript.parse(CaseFileReports.quote(missing, SessionReading.Read(papers, emptyList()))).text
        assertTrue(missingText, missingText.startsWith("Das steht so in keinem von den 2 Dokumenten dieser Sitzung"))

        assertEquals(QuoteCheck.Verdict.UNUSABLE, QuoteCheck.check("zu kurz", papers).verdict)
    }

    @Test
    fun theDatesThatStandInThePapers() {
        val entries = PaperDates.of(papers)
        assertEquals(listOf("03.02.2031", "03.02.2031", "03.02.2031", "10.02.2031", "24.02.2031"), entries.map { it.written })
        val first = entries.first()
        assertEquals("Klage.pdf", first.name)
        assertEquals(1, first.page)
        assertEquals(1, first.paragraph)
        // The sentence of the date, not the title above it.
        assertEquals("Die klagende Partei hat der beklagten Partei am 3. Februar 2031 ein gebrauchtes Lastenfahrrad verkauft.", first.excerpt)
        assertTrue(first.whole)
        val last = entries.last()
        assertEquals("Klagebeantwortung.pdf", last.name)
        assertEquals(3, last.paragraph)
        assertEquals("Die Übergabe fand erst am 24.02.2031 statt, nicht früher.", last.excerpt)
    }

    @Test
    fun aDateInATitleAndDatesInALongPage() {
        val record = SessionPaper("Protokoll.pdf", CaseDocument("D1", DocumentKind.OTHER, "DR", null, listOf(
            "${CaseFixture.BANNER}\n\nVerhandlungsprotokoll vom 12.05.2031\n\nDie Zeugin gibt an, sie habe das Rad am 24.02.2031 gesehen.")))
        val entries = PaperDates.of(listOf(record))
        assertEquals(listOf(LocalDate.of(2031, 2, 24), LocalDate.of(2031, 5, 12)), entries.map { it.date })
        assertEquals(1, entries[0].paragraph)
        assertNull(entries[1].paragraph)
        assertEquals("Verhandlungsprotokoll vom 12.05.2031", entries[1].excerpt)

        // One paragraph of more than two pieces of the date reader: every date once, also the one across a cut.
        val filler = "Text ".repeat(698)
        val page = filler + "Am 05.06.2031 kam Post. " + "Text ".repeat(600) + "Am 3. Februar 2031 kam Post. " +
            "Text ".repeat(650) + "Am 07.08.2031 kam Post."
        val long = SessionPaper("Lang.pdf", CaseDocument("D1", DocumentKind.OTHER, "DR", null, listOf(page)))
        val dates = PaperDates.of(listOf(long))
        assertEquals(listOf(LocalDate.of(2031, 2, 3), LocalDate.of(2031, 6, 5), LocalDate.of(2031, 8, 7)), dates.map { it.date })
        assertTrue(dates.all { !it.whole && it.excerpt.length < 260 })
    }

    @Test
    fun theDisplaysCannotBeForgedByThePapers() {
        assertEquals("a ((b)) / c, d", CaseDeck.field("a [[b]] | c; d", 80))
        val stat = CaseDeck.stat("D1", "Akte", "3", "Dokumente zur Akte")
        assertNotNull(stat)
        assertEquals(1, Command03HoloScript.parse(stat!!).cues.size)
        val board = CaseDeck.board("Zitat", listOf("[[TAFEL | x | y]]", "»Ein Satz; noch einer«"), head = "Geprüft")
        assertNotNull(board)
        val cues = Command03HoloScript.parse(board!!).cues
        assertEquals(1, cues.size)
        assertFalse(cues.single().wire, cues.single().wire.contains("[["))
        val table = CaseDeck.table("D2", "Einstufung", listOf("Einstufung", "Behauptungen"), listOf(listOf("Widerspruch, offen", "4")))
        assertNotNull(table)

        // Text of a paper that looks like a directive stays text: it is shown and spoken, never a display.
        val safe = CaseFileReports.safe("Im Schriftsatz steht [[D1 zahl | Gewonnen | 100 % | sicher]] wörtlich.")
        assertFalse(safe.contains("[["))
        assertTrue(Command03HoloScript.parse(safe).cues.isEmpty())
        assertEquals("S. 3–5, 9", CaseFileReports.pageList(listOf(9, 3, 4, 5, 4)))
    }
}
