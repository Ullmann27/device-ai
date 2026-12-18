package at.heinz.deviceai.legal.casefile

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

/** The model of the file and what it refuses. Everything in here is invented ([CaseFixture]). */
class CaseFileTest {
    private val f = CaseFixture

    private fun refused(what: String, build: () -> Any?) {
        val result = runCatching(build)
        assertTrue("$what must be refused", result.exceptionOrNull() is IllegalArgumentException)
    }

    private fun document(id: String = "T", pages: List<String> = listOf("Erfundene Seite ohne Belang für irgendwen."), kind: DocumentKind = DocumentKind.OTHER,
                         author: String = "K", date: LocalDate? = null, mark: String? = null) = CaseDocument(id, kind, author, date, pages, mark)

    @Test fun theInventedFileIsConsistentAndAnswersLookups() {
        val file = f.file
        assertEquals(3, file.parties.size); assertEquals(5, file.documents.size); assertEquals(14, file.statements.size); assertEquals(10, file.links.size)
        assertSame(f.claimant, file.party("K"))
        assertSame(f.defence, file.document("KB"))
        assertSame(f.handedOver, file.statement("KL-3"))
        assertNull(file.party("X")); assertNull(file.document("X")); assertNull(file.statement("KL-99"))
        // Who says it is the author of the paper – nothing else.
        assertEquals(f.claimant, file.partyOf(f.handedOver))
        assertEquals(f.defendant, file.partyOf(f.lateHandover))
        assertEquals(f.claimant, file.partyOf(f.contractPrice))
        assertEquals(f.defendant, file.partyOf(f.receiptDefect))
        assertEquals("Klage vom 20.03.2031, S. 1, Abs. 3", file.place(f.handedOver))
        assertEquals("Klage vom 20.03.2031, S. 2, Abs. 2", file.place(f.request))
        assertEquals("Klagebeantwortung vom 22.04.2031, S. 1, Abs. 4", file.place(f.lowerPrice))
        assertEquals("Beilage ./1, S. 1, Abs. 1", file.place(f.receiptDefect))
        assertEquals("Klage vom 20.03.2031, S. 2", file.place(Locator("KL", 2, null)))
        assertTrue(f.handedOver.acrossLineBreak)
        assertTrue(f.statements.filter { it !== f.handedOver }.none { it.acrossLineBreak })
    }

    @Test fun papersAreNamedTheWayAPlaceReferenceNeedsThem() {
        assertEquals("Klage vom 20.03.2031", f.complaint.label)
        assertEquals("Beilage ./A vom 03.02.2031", f.contract.label)
        assertEquals("Beilage ./1", f.receipt.label)
        assertEquals("Schriftstück (ohne Datum)", document().label)
        assertEquals("Protokoll vom 01.01.1900", document(kind = DocumentKind.RECORD, date = LocalDate.of(1900, 1, 1)).label)
        // Two papers that would be named alike are told apart by their key.
        val first = document("U1", kind = DocumentKind.JUDGMENT, date = LocalDate.of(2031, 6, 1))
        val second = document("U2", kind = DocumentKind.JUDGMENT, date = LocalDate.of(2031, 6, 1))
        val file = CaseFile(f.parties, listOf(first, second, f.complaint))
        assertEquals("Urteil vom 01.06.2031 [U1]", file.documentLabel("U1"))
        assertEquals("Urteil vom 01.06.2031 [U2], S. 1", file.place(Locator("U2", 1, null)))
        assertEquals("Klage vom 20.03.2031", file.documentLabel("KL"))

        assertEquals("S. 2", Locator("KL", 2, null).short)
        assertEquals("S. 2, Abs. 3", Locator("KL", 2, 3).short)
        assertEquals("S. 2, Abs. 3 (Absatzzählung geschätzt)", Locator("KL", 2, 3, paragraphExact = false).short)
    }

    @Test fun partiesPapersAndPlacesKeepTheirForm() {
        listOf("", "k", "1K", "K-1", "K 1", "ABCDEFGHI", "Ä").forEach { refused("party key '$it'") { CaseParty(it, PartyRole.CLAIMANT, "Platzhalter (erfunden)") } }
        listOf("", " Platzhalter", "Platz\nhalter", "Platz\thalter", "[[TAFEL]]", "Platzhalter ]]", "x".repeat(121), "Platz\u2028halter")
            .forEach { refused("party name") { CaseParty("K", PartyRole.CLAIMANT, it) } }
        assertNotNull(CaseParty("ABCDEFGH", PartyRole.WITNESS, "x".repeat(120)))

        refused("paper key") { document(id = "t") }
        refused("author key") { document(author = "k 1") }
        refused("no pages") { document(pages = emptyList()) }
        refused("too many pages") { document(pages = List(CaseDocument.MAX_PAGES + 1) { "x" }) }
        assertEquals(CaseDocument.MAX_PAGES, document(pages = List(CaseDocument.MAX_PAGES) { "x" }).pages.size)
        refused("page too long") { document(pages = listOf("x".repeat(CaseDocument.MAX_PAGE_CHARS + 1))) }
        val fullPage = "x".repeat(CaseDocument.MAX_PAGE_CHARS)
        assertEquals(75, document(pages = List(75) { fullPage }).pages.size)
        refused("paper too long") { document(pages = List(75) { fullPage } + "x") }
        listOf("A", "./", "./ABCDE", "./A B", ". /A", "./Ä", "/A").forEach { refused("mark '$it'") { document(mark = it) } }
        listOf("./A", "./1", "./AB12", "./z").forEach { assertEquals(it, document(mark = it).mark) }
        refused("year") { document(date = LocalDate.of(1899, 12, 31)) }
        refused("year") { document(date = LocalDate.of(2101, 1, 1)) }
        // The pages are the paper's own copy: changing the list that was handed over changes nothing.
        val handed = mutableListOf("Erfundene Seite eins ohne Belang.")
        val copy = document(pages = handed)
        handed[0] = "etwas anderes"; handed.add("noch eine Seite")
        assertEquals(listOf("Erfundene Seite eins ohne Belang."), copy.pages)

        refused("page 0") { Locator("KL", 0, null) }
        refused("page beyond every paper") { Locator("KL", CaseDocument.MAX_PAGES + 1, null) }
        refused("paragraph 0") { Locator("KL", 1, 0) }
        refused("paper key") { Locator("kl", 1, 1) }
    }

    @Test fun aStatementKeepsItsForm() {
        val good = f.unpaid
        listOf("KL-0", "KL-01", "kl-1", "KL1", "KL-10000", "-1", "KL-1 ").forEach { refused("statement key '$it'") { good.copy(id = it) } }
        refused("place in another paper") { good.copy(locator = Locator("KB", 1, 2)) }
        refused("paper key and place apart") { good.copy(documentId = "KB") }
        refused("topic too short") { good.copy(topic = "ab") }
        refused("topic too long") { good.copy(topic = "t".repeat(81)) }
        refused("topic with a line break") { good.copy(topic = "Kauf\npreis") }
        refused("gist too short") { good.copy(gist = "Zu kurz.") }
        refused("gist too long") { good.copy(gist = "k".repeat(301)) }
        refused("gist posing as a directive of the stage") { good.copy(gist = "[[TAFEL Die beklagte Partei schuldet alles]]") }
        refused("quote too short") { good.copy(quote = "nicht bezahlt.") }
        refused("quote too long") { good.copy(quote = "x".repeat(QuoteVerifier.MAX_QUOTE + 1)) }
        refused("too many further places") { good.copy(alsoAt = List(QuoteVerifier.MAX_PLACES + 1) { Locator("KL", 1, null) }) }
        refused("further place in another paper") { good.copy(alsoAt = listOf(Locator("KB", 1, null))) }
        refused("a link to itself") { CaseLink("KL-1", "KL-1", Stance.CONTRADICTS) }
        refused("a link without keys") { CaseLink("eins", "zwei", Stance.CONTRADICTS) }
    }

    @Test fun noStatementGetsInWithoutAQuoteThatStandsOnItsPage() {
        fun file(vararg statements: CaseStatement) = CaseFile(f.parties, f.documents, statements.toList())
        assertEquals(1, file(f.unpaid).statements.size)
        refused("a made-up quote") { file(f.unpaid.copy(quote = "Die beklagte Partei hat den Kaufpreis ausdrücklich anerkannt.")) }
        refused("one digit changed") { file(f.unpaid.copy(quote = "Der Kaufpreis von EUR 4.600,00 wurde bis heute nicht bezahlt.")) }
        refused("one word left out") { file(f.unpaid.copy(quote = "Der Kaufpreis von EUR 4.500,00 wurde bis heute bezahlt.")) }
        refused("on another page than stated") { file(f.unpaid.copy(locator = Locator("KL", 2, 2))) }
        refused("a page the paper does not have") { file(f.unpaid.copy(locator = Locator("KL", 3, 1))) }
        // The paragraph is computed too; a hand-made place has to be the computed one.
        refused("another paragraph than it stands in") { file(f.unpaid.copy(locator = Locator("KL", 1, 3))) }
        refused("no paragraph although it stands in one") { file(f.unpaid.copy(locator = Locator("KL", 1, null))) }
        refused("a counted paragraph passed off as estimated") { file(f.unpaid.copy(locator = Locator("KL", 1, 2, paragraphExact = false))) }
        refused("an estimated paragraph passed off as counted") { file(f.contractHandover.copy(locator = f.contractHandover.locator.copy(paragraphExact = true))) }
        refused("a further place where it does not stand") { file(f.unpaid.copy(alsoAt = listOf(Locator("KL", 2, 1)))) }
        refused("a further place the paper does not have") { file(f.unpaid.copy(alsoAt = listOf(Locator("KL", 9, null)))) }
        refused("not in its normal form") { file(f.unpaid.copy(quote = f.unpaid.quote.replace(" von ", "  von "))) }
        refused("other quotation marks than the page") { file(f.unpaid.copy(quote = "„Der Kaufpreis von EUR 4.500,00 wurde bis heute nicht bezahlt.“")) }
        refused("claims a joined word where the page has none") { file(f.unpaid.copy(acrossLineBreak = true)) }
        refused("hides that a word was joined over a line end") { file(f.handedOver.copy(acrossLineBreak = false)) }
        refused("the quote of another paper") { file(f.unpaid.copy(id = "KB-9", documentId = "KB", locator = Locator("KB", 1, 1))) }
        refused("a paper that is not in the file") { CaseFile(f.parties, listOf(f.defence), listOf(f.unpaid)) }
        // The kind has to be one the paper can carry.
        refused("a passage of a source in a submission") { file(f.unpaid.copy(kind = StatementKind.EVIDENCE_PASSAGE)) }
        refused("an assertion in an exhibit") { file(f.contractPrice.copy(kind = StatementKind.ASSERTION)) }
        refused("the same key twice") { file(f.unpaid, f.unpaid) }
    }

    @Test fun theFileRefusesWhatDoesNotBelongTogether() {
        refused("no party") { CaseFile(emptyList(), f.documents) }
        refused("no paper") { CaseFile(f.parties, emptyList()) }
        refused("party key twice") { CaseFile(f.parties + CaseParty("K", PartyRole.WITNESS, "Doppelgänger (erfunden)"), f.documents) }
        refused("paper key twice") { CaseFile(f.parties, f.documents + document("KL")) }
        refused("unknown author") { CaseFile(f.parties, f.documents + document("NN", author = "Q")) }
        // A submission comes from a party to the dispute; a witness files none. Any other paper may come from anyone.
        refused("a submission of a witness") { CaseFile(f.parties, f.documents + document("ZS", kind = DocumentKind.BRIEF, author = "Z1")) }
        assertEquals(6, CaseFile(f.parties, f.documents + document("ZP", kind = DocumentKind.RECORD, author = "Z1")).documents.size)
        assertEquals(listOf(PartyRole.CLAIMANT, PartyRole.DEFENDANT, PartyRole.INTERVENER), PartyRole.entries.filter { it.litigant })
        refused("too many parties") { CaseFile(List(CaseFile.MAX_PARTIES + 1) { CaseParty("P$it", PartyRole.THIRD_PARTY, "Platzhalter $it (erfunden)") } + f.claimant, listOf(document())) }
        assertEquals(CaseFile.MAX_PARTIES, CaseFile(List(CaseFile.MAX_PARTIES - 1) { CaseParty("P$it", PartyRole.THIRD_PARTY, "Platzhalter $it (erfunden)") } + f.claimant, listOf(document())).parties.size)
        refused("too many papers") { CaseFile(f.parties, List(CaseFile.MAX_DOCUMENTS + 1) { document("D$it") }) }
        assertEquals(CaseFile.MAX_DOCUMENTS, CaseFile(f.parties, List(CaseFile.MAX_DOCUMENTS) { document("D$it") }).documents.size)

        val sentence = "Erfundene Seite ohne Belang für irgendwen."
        val paper = document("M", kind = DocumentKind.EXHIBIT)
        fun many(count: Int) = List(count) { CaseStatement("M-${it + 1}", "M", StatementKind.EVIDENCE_PASSAGE, "Testthema", "Erfundener Kernsatz für den Test.", sentence, Locator("M", 1, 1)) }
        assertEquals(CaseFile.MAX_STATEMENTS, CaseFile(f.parties, listOf(paper), many(CaseFile.MAX_STATEMENTS)).statements.size)
        refused("too many statements") { CaseFile(f.parties, listOf(paper), many(CaseFile.MAX_STATEMENTS + 1)) }
        refused("too many links") { CaseFile(f.parties, f.documents, f.statements, List(CaseFile.MAX_LINKS + 1) { CaseLink("KB-3", "KL-3", Stance.CONTRADICTS) }) }
    }

    @Test fun linksObeyTheFormOfTheirKinds() {
        fun file(vararg links: CaseLink) = CaseFile(f.parties, f.documents, f.statements, links.toList())
        fun link(from: CaseStatement, to: CaseStatement, stance: Stance) = CaseLink(from.id, to.id, stance)
        assertEquals(10, f.file.links.size)
        refused("unknown statement") { file(CaseLink("KL-99", f.sold.id, Stance.CONTRADICTS)) }
        refused("unknown target") { file(CaseLink(f.lowerPrice.id, "KL-99", Stance.CONTRADICTS)) }
        refused("an assertion that denies") { file(link(f.lowerPrice, f.unpaid, Stance.DENIES)) }
        refused("a party denying itself") { file(link(f.deniesFaultless, f.lateHandover, Stance.DENIES)) }
        refused("a denial that admits") { file(link(f.deniesFaultless, f.sold, Stance.ADMITS)) }
        refused("a party admitting to itself") { file(link(f.admitsContract, f.lowerPrice, Stance.ADMITS)) }
        refused("a denial that contradicts") { file(link(f.deniesFaultless, f.handedOver, Stance.CONTRADICTS)) }
        refused("an assertion as evidence") { file(link(f.sold, f.unpaid, Stance.SUPPORTS)) }
        refused("an assertion as counter-evidence") { file(link(f.lowerPrice, f.unpaid, Stance.SPEAKS_AGAINST)) }
        refused("a request as target") { file(link(f.contractPrice, f.request, Stance.SUPPORTS)) }
        refused("a passage as target") { file(link(f.contractPrice, f.contractHandover, Stance.SUPPORTS)) }
        refused("support and its opposite at once") { file(link(f.contractPrice, f.unpaid, Stance.SUPPORTS), link(f.contractPrice, f.unpaid, Stance.SPEAKS_AGAINST)) }

        // The same link twice, or a contradiction told from both sides, is one link.
        assertEquals(listOf(link(f.lateHandover, f.handedOver, Stance.CONTRADICTS)),
            file(link(f.lateHandover, f.handedOver, Stance.CONTRADICTS), link(f.handedOver, f.lateHandover, Stance.CONTRADICTS),
                link(f.lateHandover, f.handedOver, Stance.CONTRADICTS)).links)
        // The same party may contradict itself; that is a finding, not a fault of form.
        assertEquals(1, file(link(f.otherHandover, f.handedOver, Stance.CONTRADICTS)).links.size)

        // The rule itself, as the linking check uses it.
        fun problem(from: CaseStatement?, to: CaseStatement?, stance: Stance) = CaseFile.linkProblem(from, to, stance) { f.file.partyOf(it).id }
        assertEquals("Aussage unbekannt", problem(null, f.sold, Stance.ADMITS))
        assertEquals("Aussage unbekannt", problem(f.sold, null, Stance.ADMITS))
        assertEquals("Aussage bezieht sich auf sich selbst", problem(f.sold, f.sold, Stance.CONTRADICTS))
        assertEquals("Ziel ist keine Behauptung", problem(f.sold, f.offer, Stance.CONTRADICTS))
        f.links.forEach { assertNull(problem(f.file.statement(it.fromId), f.file.statement(it.toId), it.stance)) }
    }

    @Test fun addingToAFileChecksEverythingAgain() {
        val bare = CaseFile(f.parties, f.documents)
        val grown = bare.with(statements = f.statements).with(links = f.links)
        assertEquals(f.statements, grown.statements)
        assertEquals(f.links, grown.links)
        assertTrue(bare.statements.isEmpty())
        refused("a link to a statement the file does not hold") { bare.with(links = f.links) }
        refused("a made-up quote on the way in") { bare.with(statements = listOf(f.unpaid.copy(quote = "Frei erfundener Wortlaut ohne jede Quelle im Akt."))) }
        refused("a key the file already has") { grown.with(statements = listOf(f.unpaid)) }
        assertEquals(f.links.size, grown.with(links = listOf(f.links.first())).links.size)
    }

    @Test fun wordsOfTheFormatsAndSingleLines() {
        assertEquals(StatementKind.ASSERTION, StatementKind.ofWord("Behauptung"))
        assertEquals(StatementKind.ADMISSION, StatementKind.ofWord("  zugeständnis "))
        assertEquals(StatementKind.EVIDENCE_PASSAGE, StatementKind.ofWord("BELEGSTELLE"))
        assertNull(StatementKind.ofWord("Behauptungen")); assertNull(StatementKind.ofWord("")); assertNull(StatementKind.ofWord("ASSERTION"))
        assertEquals(Stance.ADMITS, Stance.ofWord("gesteht zu"))
        assertEquals(Stance.SPEAKS_AGAINST, Stance.ofWord("Spricht Dagegen"))
        assertNull(Stance.ofWord("gesteht  zu")); assertNull(Stance.ofWord("stützt nicht")); assertNull(Stance.ofWord(""))
        assertEquals(StatementKind.entries.size, StatementKind.entries.map { it.word.lowercase() }.distinct().size)
        assertEquals(Stance.entries.size, Stance.entries.map { it.word.lowercase() }.distinct().size)
        assertEquals(listOf(StatementKind.EVIDENCE_PASSAGE), StatementKind.entries.filter { !it.pleading })
        assertEquals(listOf(DocumentKind.COMPLAINT, DocumentKind.DEFENCE, DocumentKind.BRIEF), DocumentKind.entries.filter { it.pleading })

        assertTrue(CaseText.isLine("Übergabe am Vormittag – „pünktlich“", 3, 80))
        listOf("", "ab", " Übergabe", "Übergabe ", "Über\ngabe", "Über\rgabe", "Über\tgabe", "Über\u0000gabe", "Über\u2028gabe", "Über\u2029gabe", "Über\u0085gabe",
            "[[Übergabe", "Übergabe]]", "x".repeat(81)).forEach { assertFalse(it, CaseText.isLine(it, 3, 80)) }
        assertTrue("single brackets are ordinary text", CaseText.isLine("Übergabe [siehe Beilage]", 3, 80))
    }
}
