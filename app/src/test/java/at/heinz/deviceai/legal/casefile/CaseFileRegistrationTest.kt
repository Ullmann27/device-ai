package at.heinz.deviceai.legal.casefile

import at.heinz.deviceai.cognitive.OwnerDocumentDialogue
import at.heinz.deviceai.lanes.OwnerAreaDocument
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

/** The registration of the papers before a case file is built: a first reading, and the owner's answer to it. */
class CaseFileRegistrationTest {
    private fun paper(name: String, vararg pages: String) = OwnerAreaDocument(name, pages.size,
        OwnerDocumentDialogue.TextState.EXTRACTED, "content://erfunden/$name") { page -> pages.getOrNull(page - 1) }

    private val complaint = paper("Klage.pdf", CaseFixture.complaintPage1, CaseFixture.complaintPage2)
    private val defence = paper("Scan_0042.pdf", CaseFixture.defencePage1)
    private val contract = paper("Beilage ./A Kaufvertrag.pdf", CaseFixture.contractPage1)

    @Test
    fun theFirstReadingComesFromNameAndTitle() {
        val first = CaseFileRegistration.guess(complaint)
        assertEquals(DocumentKind.COMPLAINT, first.kind)
        assertEquals(PartyRole.CLAIMANT, first.author)
        assertFalse(first.authorAssumed)
        // A pleading has no closing „Ort, am …“ here: no date is made up.
        assertNull(first.date)

        // The name says nothing, the title line does: „KLAGEBEANTWORTUNG“ – and it is no „Klage“.
        val second = CaseFileRegistration.guess(defence)
        assertEquals(DocumentKind.DEFENCE, second.kind)
        assertEquals(PartyRole.DEFENDANT, second.author)

        // An exhibit: its mark from the name, its date from „Musterdorf, am 3. Februar 2031“, its author only assumed.
        val third = CaseFileRegistration.guess(contract)
        assertEquals(DocumentKind.EXHIBIT, third.kind)
        assertEquals("./A", third.mark)
        assertEquals(LocalDate.of(2031, 2, 3), third.date)
        assertTrue(third.authorAssumed)
    }

    @Test
    fun aPleadingCarriesTheDateOfItsClosingLine() {
        val brief = paper("Vorbereitender Schriftsatz.pdf", CaseFixture.briefPage1 + "\n\nMusterdorf, am 30. Mai 2031")
        val entry = CaseFileRegistration.guess(brief)
        assertEquals(DocumentKind.BRIEF, entry.kind)
        assertEquals(LocalDate.of(2031, 5, 30), entry.date)
        // Who wrote a brief does not follow from its kind: assumed, and the question says so.
        assertTrue(entry.authorAssumed)
        val record = paper("Protokoll.pdf", "${CaseFixture.BANNER}\n\nVerhandlungsprotokoll vom 12.05.2031\n\nDie Verhandlung beginnt.")
        assertEquals(LocalDate.of(2031, 5, 12), CaseFileRegistration.guess(record).date)
        assertEquals(PartyRole.COURT, CaseFileRegistration.guess(record).author)
    }

    @Test
    fun yesNoAndCorrections() {
        assertEquals(CaseFileRegistration.Answer.Yes, CaseFileRegistration.answer("Ja", 2))
        assertEquals(CaseFileRegistration.Answer.Yes, CaseFileRegistration.answer("Ja, passt.", 2))
        assertEquals(CaseFileRegistration.Answer.Yes, CaseFileRegistration.answer("Ja bitte leg sie an", 2))
        assertEquals(CaseFileRegistration.Answer.No, CaseFileRegistration.answer("Nein", 2))
        assertEquals(CaseFileRegistration.Answer.No, CaseFileRegistration.answer("Nein, lass es", 2))
        assertEquals(CaseFileRegistration.Answer.Changes(listOf(CaseFileRegistration.Change(1, kind = DocumentKind.EXPERT_OPINION))),
            CaseFileRegistration.answer("Das zweite ist ein Gutachten", 2))
        assertEquals(CaseFileRegistration.Answer.Changes(listOf(CaseFileRegistration.Change(0, date = LocalDate.of(2031, 3, 20)))),
            CaseFileRegistration.answer("Das erste ist vom 20. März 2031", 2))
        assertEquals(CaseFileRegistration.Answer.Changes(listOf(CaseFileRegistration.Change(2, author = PartyRole.THIRD_PARTY))),
            CaseFileRegistration.answer("Das dritte ist von einem Dritten", 3))
        assertEquals(CaseFileRegistration.Answer.Changes(listOf(CaseFileRegistration.Change(1, author = PartyRole.DEFENDANT))),
            CaseFileRegistration.answer("Das zweite ist von der beklagten Partei", 2))
        assertEquals(CaseFileRegistration.Answer.Changes(listOf(CaseFileRegistration.Change(1, drop = true))),
            CaseFileRegistration.answer("Nummer 2 weglassen", 3))
        assertEquals(CaseFileRegistration.Answer.Changes(listOf(CaseFileRegistration.Change(2, drop = true))),
            CaseFileRegistration.answer("Lass das letzte weg", 3))
        // Two corrections in one answer.
        assertEquals(CaseFileRegistration.Answer.Changes(listOf(CaseFileRegistration.Change(0, date = LocalDate.of(2031, 3, 20)),
            CaseFileRegistration.Change(1, withoutDate = true))),
            CaseFileRegistration.answer("Das erste ist vom 20. März 2031 und das zweite hat kein Datum", 2))
        // A single paper needs no number.
        assertEquals(CaseFileRegistration.Answer.Changes(listOf(CaseFileRegistration.Change(0, kind = DocumentKind.EXPERT_OPINION))),
            CaseFileRegistration.answer("Das ist ein Gutachten", 1))
    }

    @Test
    fun questionsAndOtherSentencesAreNoAnswer() {
        assertNull(CaseFileRegistration.answer("Wie ist das Urteil ausgegangen?", 2))
        assertNull(CaseFileRegistration.answer("Wie wird das Wetter morgen?", 2))
        assertNull(CaseFileRegistration.answer("Ruf Anna an", 2))
        // „das dritte“ of two papers is no paper.
        assertNull(CaseFileRegistration.answer("Das dritte ist ein Gutachten", 2))
        assertNull(CaseFileRegistration.answer("", 2))
    }

    @Test
    fun correctionsAreAppliedAndAPleadingStaysAPartysPaper() {
        val entries = listOf(CaseFileRegistration.guess(complaint), CaseFileRegistration.guess(defence))
        val (dated, none) = CaseFileRegistration.apply(entries, listOf(CaseFileRegistration.Change(0, date = LocalDate.of(2031, 3, 20))))
        assertEquals(LocalDate.of(2031, 3, 20), dated[0].date)
        assertTrue(none.isEmpty())

        val (opinion, _) = CaseFileRegistration.apply(entries, listOf(CaseFileRegistration.Change(1, kind = DocumentKind.EXPERT_OPINION)))
        assertEquals(DocumentKind.EXPERT_OPINION, opinion[1].kind)
        assertEquals(PartyRole.EXPERT, opinion[1].author)

        val (kept, notes) = CaseFileRegistration.apply(entries, listOf(CaseFileRegistration.Change(0, author = PartyRole.WITNESS)))
        assertEquals(PartyRole.CLAIMANT, kept[0].author)
        assertEquals(listOf("Ein Schriftsatz wie „Klage“ stammt immer von einer Partei des Verfahrens; den Verfasser habe ich nicht geändert."), notes)

        val (left, _) = CaseFileRegistration.apply(entries, listOf(CaseFileRegistration.Change(0, drop = true)))
        assertEquals(listOf("Scan_0042.pdf"), left.map { it.name })
    }
}
