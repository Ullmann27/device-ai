package at.heinz.deviceai.legal.casefile

import at.heinz.deviceai.legal.casefile.CaseTimeline.Source
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

/** The file is invented ([CaseFixture]); every date lies in a year that has not come. */
class CaseTimelineTest {
    private val f = CaseFixture
    private val entries = CaseTimeline.of(f.file)

    private fun day(day: Int, month: Int) = LocalDate.of(2031, month, day)

    @Test fun ordersThePapersAndEveryDateThatStandsInAVerifiedPassage() {
        assertEquals(listOf(
            Triple("03.02.2031", Source.PAPER, "BA"),
            Triple("03.02.2031", Source.PASSAGE, "KL-1"),
            Triple("03.02.2031", Source.PASSAGE, "KL-4"),
            Triple("03.02.2031", Source.PASSAGE, "KB-2"),
            Triple("10.02.2031", Source.PASSAGE, "KL-3"),
            Triple("10.02.2031", Source.PASSAGE, "BA-2"),
            Triple("17.02.2031", Source.PASSAGE, "VS-1"),
            Triple("24.02.2031", Source.PASSAGE, "KB-3"),
            Triple("24.02.2031", Source.PASSAGE, "B1-1"),
            Triple("01.03.2031", Source.PASSAGE, "VS-2"),
            Triple("20.03.2031", Source.PAPER, "KL"),
            Triple("22.04.2031", Source.PAPER, "KB"),
            Triple("30.05.2031", Source.PAPER, "VS")
        ), entries.map { Triple(it.written, it.source, it.statement?.id ?: it.documentId) })
    }

    @Test fun everyEntryCarriesItsPlaceAndThePassageItself() {
        val paper = entries.first()
        assertEquals("Beilage ./A vom 03.02.2031", paper.place)
        assertNull(paper.statement)
        val passage = entries.single { it.statement?.id == "KL-3" }
        assertEquals("Klage vom 20.03.2031, S. 1, Abs. 3", passage.place)
        assertEquals(f.handedOver, passage.statement)
        assertEquals("KL", passage.documentId)
        assertEquals(day(10, 2), passage.date)
        // A paper without a date has no entry of its own; its passages have.
        assertTrue(entries.none { it.source == Source.PAPER && it.documentId == "B1" })
        assertEquals("Beilage ./1, S. 1, Abs. 1", entries.single { it.statement?.id == "B1-1" }.place)
        // No date is taken from a paraphrase: the fixture's gists name none, and a gist that does changes nothing.
        val withGist = CaseFile(f.parties, f.documents, listOf(f.unpaid.copy(gist = "Angeblich war am 31.12.2031 noch alles offen.")))
        assertTrue(CaseTimeline.of(withGist).all { it.source == Source.PAPER })
    }

    @Test fun showsWhereThePapersNameTheSameDay() {
        val shared = CaseTimeline.sharedDays(entries)
        assertEquals(setOf(day(3, 2), day(10, 2), day(24, 2)), shared.keys)
        assertEquals(listOf("KL-1", "KL-4", "KB-2"), shared.getValue(day(3, 2)).map { it.statement!!.id })
        assertEquals(listOf("KL-3", "BA-2"), shared.getValue(day(10, 2)).map { it.statement!!.id })
        assertEquals(listOf("KB-3", "B1-1"), shared.getValue(day(24, 2)).map { it.statement!!.id })
        assertTrue(CaseTimeline.sharedDays(emptyList()).isEmpty())
    }

    @Test fun aPassageWithSeveralDatesStandsUnderEachAndEachDayOnce() {
        val page = "${f.BANNER}\n\nBestellt am 2. Jänner 2031, geliefert am 09.01.2031, bezahlt am 2031-01-09 und am 2.1.2031 nochmals bestätigt; am 31.02.2031 geschah nichts."
        val document = CaseDocument("NT", DocumentKind.EXHIBIT, "B", LocalDate.of(2031, 1, 9), listOf(page), mark = "./2")
        val statement = CaseFixture.statement(document, 1, StatementKind.EVIDENCE_PASSAGE,
            "Bestellt am 2. Jänner 2031, geliefert am 09.01.2031, bezahlt am 2031-01-09 und am 2.1.2031 nochmals bestätigt; am 31.02.2031 geschah nichts.")
        val timeline = CaseTimeline.of(CaseFile(f.parties, listOf(document), listOf(statement)))
        assertEquals(listOf(
            Triple("02.01.2031", Source.PASSAGE, "NT-1"),
            Triple("09.01.2031", Source.PAPER, "NT"),
            Triple("09.01.2031", Source.PASSAGE, "NT-1")
        ), timeline.map { Triple(it.written, it.source, it.statement?.id ?: it.documentId) })
        assertTrue("one paper alone shares no day with another", CaseTimeline.sharedDays(timeline).isEmpty())
    }

    @Test fun theNumberOfEntriesIsBounded() {
        val sentences = (0 until 30).map { group ->
            val month = group % 12 + 1
            val year = 2031 + group / 12
            "Erfundene Termine der Gruppe ${group + 1}: " + (1..24).joinToString(", ") { "$it.$month.$year" } + "."
        }
        assertTrue(sentences.all { it.length <= QuoteVerifier.MAX_QUOTE })
        val document = CaseDocument("TL", DocumentKind.EXHIBIT, "K", LocalDate.of(2030, 12, 31), listOf(f.BANNER + "\n\n" + sentences.joinToString("\n\n")), mark = "./T")
        val statements = sentences.mapIndexed { index, sentence -> CaseFixture.statement(document, index + 1, StatementKind.EVIDENCE_PASSAGE, sentence) }
        val file = CaseFile(f.parties, listOf(document), statements)
        assertEquals(30 * 24, statements.sumOf { CaseFigures.dates(it.quote).size })
        val timeline = CaseTimeline.of(file)
        assertEquals(CaseTimeline.MAX_ENTRIES, timeline.size)
        assertEquals(timeline.map { it.date }, timeline.map { it.date }.sorted())
        assertEquals("the earliest are kept", LocalDate.of(2030, 12, 31), timeline.first().date)
        assertTrue(CaseTimeline.of(CaseFile(f.parties, f.documents)).all { it.source == Source.PAPER })
    }
}
