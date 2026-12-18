package at.heinz.deviceai.legal.casefile

import at.heinz.deviceai.legal.casefile.ContradictionMatrix.Basis
import at.heinz.deviceai.legal.casefile.ContradictionMatrix.Rating
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The file is invented ([CaseFixture]): a made-up dispute about a cargo bike that does not exist. */
class ContradictionMatrixTest {
    private val f = CaseFixture
    private val matrix = ContradictionMatrix.of(f.file)

    private fun row(assertion: CaseStatement, from: ContradictionMatrix.Matrix = matrix) = from.rows.single { it.assertion.id == assertion.id }

    private fun fileOf(statements: List<CaseStatement>, links: List<CaseLink>, documents: List<CaseDocument> = f.documents) =
        CaseFile(f.parties, documents, statements, links)

    @Test fun everyAssertionHasARowAndOnlyAssertionsDo() {
        assertEquals(listOf(f.sold, f.unpaid, f.handedOver, f.lateHandover, f.lowerPrice, f.otherHandover, f.acknowledged), matrix.rows.map { it.assertion })
        assertEquals(listOf(Rating.ADMITTED, Rating.CONTRADICTION, Rating.CONTRADICTION, Rating.CONTRADICTION, Rating.CONTRADICTION,
            Rating.CONTRADICTION, Rating.UNSUPPORTED), matrix.rows.map { it.rating })
        assertEquals(5, matrix.count(Rating.CONTRADICTION))
        assertEquals(1, matrix.count(Rating.ADMITTED))
        assertEquals(1, matrix.count(Rating.UNSUPPORTED))
        assertEquals(0, matrix.count(Rating.DISPUTED))
        assertEquals(0, matrix.count(Rating.SUPPORTED))
        assertEquals(listOf(f.acknowledged), matrix.rows(Rating.UNSUPPORTED).map { it.assertion })
        assertEquals(Rating.entries.sumOf { matrix.count(it) }, matrix.rows.size)
        // A file without statements has an empty comparison, not a failure.
        assertTrue(ContradictionMatrix.of(CaseFile(f.parties, f.documents)).rows.isEmpty())
    }

    @Test fun aRowHoldsWhatStandsForAndAgainstTheAssertion() {
        val handedOver = row(f.handedOver)
        assertEquals(listOf(f.deniesFaultless), handedOver.denials)
        assertTrue(handedOver.admissions.isEmpty())
        assertEquals(listOf(f.contractHandover), handedOver.supporting)
        assertEquals(listOf(f.receiptDefect), handedOver.opposing)
        assertEquals(listOf(
            ContradictionMatrix.Conflict(f.lateHandover, sameParty = false, basis = Basis.FIGURES_DIFFER, figures = listOf("Datum: 10.02.2031 gegenüber 24.02.2031")),
            ContradictionMatrix.Conflict(f.otherHandover, sameParty = true, basis = Basis.FIGURES_DIFFER, figures = listOf("Datum: 10.02.2031 gegenüber 17.02.2031"))),
            handedOver.conflicts)
        assertFalse(handedOver.responseInconsistent)

        // A contradiction shows in the rows of both assertions, each from its own side.
        assertEquals(listOf(ContradictionMatrix.Conflict(f.handedOver, false, Basis.FIGURES_DIFFER, listOf("Datum: 24.02.2031 gegenüber 10.02.2031"))),
            row(f.lateHandover).conflicts)
        assertEquals(listOf(f.receiptDefect), row(f.lateHandover).supporting)
        assertEquals(listOf(ContradictionMatrix.Conflict(f.handedOver, true, Basis.FIGURES_DIFFER, listOf("Datum: 17.02.2031 gegenüber 10.02.2031"))),
            row(f.otherHandover).conflicts)

        val unpaid = row(f.unpaid)
        assertEquals(listOf(ContradictionMatrix.Conflict(f.lowerPrice, false, Basis.FIGURES_DIFFER, listOf("Betrag: 4.500,00 EUR gegenüber 3.900,00 EUR"))), unpaid.conflicts)
        assertEquals(listOf(f.contractPrice), unpaid.supporting)
        assertEquals(listOf(f.contractPrice), row(f.lowerPrice).opposing)

        row(f.sold).let {
            assertEquals(listOf(f.admitsContract), it.admissions)
            assertTrue(it.conflicts.isEmpty() && it.denials.isEmpty() && it.supporting.isEmpty() && it.opposing.isEmpty())
        }
        row(f.acknowledged).let { assertTrue(it.conflicts.isEmpty() && it.denials.isEmpty() && it.admissions.isEmpty() && it.supporting.isEmpty() && it.opposing.isEmpty()) }
    }

    @Test fun theRatingFollowsFromWhatThePapersHold() {
        fun rating(assertion: CaseStatement, statements: List<CaseStatement>, vararg links: CaseLink) =
            row(assertion, ContradictionMatrix.of(fileOf(statements, links.toList()))).rating

        assertEquals(Rating.UNSUPPORTED, rating(f.handedOver, listOf(f.handedOver)))
        assertEquals(Rating.DISPUTED, rating(f.handedOver, listOf(f.handedOver, f.deniesFaultless), CaseLink(f.deniesFaultless.id, f.handedOver.id, Stance.DENIES)))
        assertEquals(Rating.ADMITTED, rating(f.sold, listOf(f.sold, f.admitsContract), CaseLink(f.admitsContract.id, f.sold.id, Stance.ADMITS)))
        assertEquals(Rating.SUPPORTED, rating(f.unpaid, listOf(f.unpaid, f.contractPrice), CaseLink(f.contractPrice.id, f.unpaid.id, Stance.SUPPORTS)))
        // Denied and supported: still only disputed – what the passage proves is not for the matrix to say.
        assertEquals(Rating.DISPUTED, rating(f.handedOver, listOf(f.handedOver, f.deniesFaultless, f.contractHandover),
            CaseLink(f.deniesFaultless.id, f.handedOver.id, Stance.DENIES), CaseLink(f.contractHandover.id, f.handedOver.id, Stance.SUPPORTS)))
        // Admitted and supported: admitted.
        assertEquals(Rating.ADMITTED, rating(f.sold, listOf(f.sold, f.admitsContract, f.contractPrice),
            CaseLink(f.admitsContract.id, f.sold.id, Stance.ADMITS), CaseLink(f.contractPrice.id, f.sold.id, Stance.SUPPORTS)))
        // A passage of a source against it is a contradiction, whatever else there is.
        assertEquals(Rating.CONTRADICTION, rating(f.handedOver, listOf(f.handedOver, f.receiptDefect, f.contractHandover),
            CaseLink(f.receiptDefect.id, f.handedOver.id, Stance.SPEAKS_AGAINST), CaseLink(f.contractHandover.id, f.handedOver.id, Stance.SUPPORTS)))
        assertEquals(Rating.CONTRADICTION, rating(f.unpaid, listOf(f.unpaid, f.lowerPrice), CaseLink(f.unpaid.id, f.lowerPrice.id, Stance.CONTRADICTS)))
    }

    @Test fun theOtherSideAdmittingAndDenyingTheSameIsAContradiction() {
        val file = fileOf(listOf(f.sold, f.admitsContract, f.deniesFaultless),
            listOf(CaseLink(f.admitsContract.id, f.sold.id, Stance.ADMITS), CaseLink(f.deniesFaultless.id, f.sold.id, Stance.DENIES)))
        val both = ContradictionMatrix.of(file)
        val row = both.rows.single()
        assertEquals(Rating.CONTRADICTION, row.rating)
        assertTrue(row.responseInconsistent)
        assertTrue(both.finding(row).contains("Die Gegenseite gesteht das Vorbringen damit an einer Stelle zu und bestreitet es an anderer."))
    }

    @Test fun figuresFoundAContradictionEverythingElseIsAReading() {
        val page = "${f.BANNER}\n\nDas Lastenfahrrad wies bei der Übergabe einen Rahmenbruch auf.\n\nDie Übergabe geschah nicht in Musterdorf, sondern in Beispielstadt."
        val second = CaseDocument("KC", DocumentKind.BRIEF, "B", null, listOf(page))
        val broken = CaseFixture.statement(second, 1, StatementKind.ASSERTION, "Das Lastenfahrrad wies bei der Übergabe einen Rahmenbruch auf.")
        val elsewhere = CaseFixture.statement(second, 2, StatementKind.ASSERTION, "Die Übergabe geschah nicht in Musterdorf, sondern in Beispielstadt.")
        val file = fileOf(listOf(f.handedOver, broken, elsewhere, f.lateHandover),
            listOf(CaseLink(broken.id, f.handedOver.id, Stance.CONTRADICTS), CaseLink(f.handedOver.id, elsewhere.id, Stance.CONTRADICTS),
                CaseLink(f.lateHandover.id, f.handedOver.id, Stance.CONTRADICTS)), f.documents + second)
        val reading = ContradictionMatrix.of(file)
        val row = row(f.handedOver, reading)
        assertEquals(listOf(broken to Basis.READING, f.lateHandover to Basis.FIGURES_DIFFER, elsewhere to Basis.READING), row.conflicts.map { it.other to it.basis })
        assertTrue(row.conflicts.filter { it.basis == Basis.READING }.all { it.figures.isEmpty() })
        val finding = reading.finding(row)
        assertEquals("Dem hält die beklagte Partei entgegen: »Das Lastenfahrrad wies bei der Übergabe einen Rahmenbruch auf.« (vorbereitender Schriftsatz (ohne Datum), S. 1, Abs. 1). " +
            "Dass sich die beiden Stellen ausschließen, ist eine Lesart der Auswertung und im Wortlaut nachzuprüfen.", finding[1])

        // What differs on the face of two passages – and what does not.
        fun differ(first: String, second: String) = ContradictionMatrix.differingFigures(first, second)
        assertEquals(listOf("Datum: 10.02.2031 gegenüber 24.02.2031"), differ("am 10.02.2031 übergeben", "erst am 24. Februar 2031"))
        assertEquals("the same day written differently is the same day", emptyList<String>(), differ("am 3. Februar 2031", "am 03.02.2031"))
        assertEquals("one shared date is enough", emptyList<String>(), differ("am 3.2.2031 und am 10.2.2031", "am 10.02.2031"))
        assertEquals("a date on one side only says nothing", emptyList<String>(), differ("am 10.02.2031 übergeben", "nie übergeben"))
        assertEquals(listOf("Betrag: 4.500,00 EUR gegenüber 3.900,00 EUR"), differ("EUR 4.500,00", "3.900,– Euro"))
        assertEquals(emptyList<String>(), differ("EUR 4.500,00", "4.500 Euro"))
        assertEquals(listOf("Datum: 10.02.2031 gegenüber 11.02.2031, 12.02.2031", "Betrag: 1,00 EUR gegenüber 2,00 EUR"),
            differ("am 10.02.2031 EUR 1,00", "am 11.02.2031 und am 12.02.2031 je EUR 2,00"))
        assertEquals("a number without currency is no amount", emptyList<String>(), differ("4.500 Stück", "3.900 Stück"))
        assertEquals(emptyList<String>(), differ("", ""))
    }

    @Test fun theFindingCitesEveryPassageWithItsPlace() {
        val finding = matrix.finding(row(f.handedOver))
        assertEquals(listOf(
            "Die klagende Partei bringt vor: »Das Lastenfahrrad wurde am 10.02.2031 in Musterdorf übergeben und war mangelfrei.« " +
                "(Klage vom 20.03.2031, S. 1, Abs. 3; im Schriftstück am Zeilenende getrennt).",
            "Dem hält die beklagte Partei entgegen: »Die Übergabe fand erst am 24.02.2031 statt, nicht früher.« (Klagebeantwortung vom 22.04.2031, S. 1, Abs. 3). " +
                "Die beiden Stellen nennen unterschiedliche Angaben (Datum: 10.02.2031 gegenüber 24.02.2031).",
            "Dieselbe Partei bringt an anderer Stelle vor: »Die Übergabe des Lastenfahrrads erfolgte am 17.02.2031 in Beispielstadt.« " +
                "(vorbereitender Schriftsatz vom 30.05.2031, S. 1, Abs. 1). Die beiden Stellen nennen unterschiedliche Angaben (Datum: 10.02.2031 gegenüber 17.02.2031).",
            "Die beklagte Partei bestreitet dieses Vorbringen: »Die beklagte Partei bestreitet, dass das Lastenfahrrad mangelfrei übergeben wurde.« " +
                "(Klagebeantwortung vom 22.04.2031, S. 1, Abs. 1).",
            "Für das Vorbringen spricht: »Die Übergabe erfolgt am 10.02.2031.« (${f.file.place(f.contractHandover)}).",
            "Gegen das Vorbringen spricht: »am 24.02.2031, mit gebrochener Vordergabel übernommen« (Beilage ./1, S. 1, Abs. 1)."
        ), finding)
        // The page of the contract has no blank lines, and the place says so.
        assertTrue(f.file.place(f.contractHandover).startsWith("Beilage ./A vom 03.02.2031, S. 1"))
        assertTrue(f.file.place(f.contractHandover).endsWith("(Absatzzählung geschätzt)"))

        assertEquals(listOf(
            "Die klagende Partei bringt vor: »Die klagende Partei hat der beklagten Partei am 3. Februar 2031 ein gebrauchtes Lastenfahrrad verkauft.« (Klage vom 20.03.2031, S. 1, Abs. 1).",
            "Die beklagte Partei gesteht dieses Vorbringen zu: »Außer Streit steht, dass am 3. Februar 2031 ein Kaufvertrag geschlossen wurde.« (Klagebeantwortung vom 22.04.2031, S. 1, Abs. 2)."
        ), matrix.finding(row(f.sold)))

        assertEquals(listOf(
            "Die klagende Partei bringt vor: »Die beklagte Partei hat den Kaufpreis von EUR 4.500,00 mit Schreiben vom 1. März 2031 anerkannt.« (vorbereitender Schriftsatz vom 30.05.2031, S. 1, Abs. 2).",
            "In den ausgewerteten Schriftstücken fand sich dazu weder eine Erklärung der Gegenseite noch eine Belegstelle."
        ), matrix.finding(row(f.acknowledged)))

        val supported = ContradictionMatrix.of(fileOf(listOf(f.unpaid, f.contractPrice), listOf(CaseLink(f.contractPrice.id, f.unpaid.id, Stance.SUPPORTS))))
        assertEquals("Eine Erklärung der Gegenseite dazu fand sich in den ausgewerteten Schriftstücken nicht.", supported.finding(supported.rows.single()).last())
    }

    /** The comparison reports what the papers hold. It never says who is right, what is proven or which norm applies. */
    @Test fun noFindingJudgesTheMerits() {
        val judging = Regex("(?i)bewiesen|beweist|erwiesen|unwahr|wahrheit|\\blüg|falsch|schuld(ig)?\\b|haftet|§|\\bArt\\.|obsiegt|unterliegt|gewinnt|verliert|glaubwürdig|unglaubwürdig")
        val own = matrix.rows.flatMap { matrix.finding(it) }.map { sentence ->
            // What stands between » and « is the papers' own wording, not the matrix speaking.
            sentence.replace(Regex("»[^«]*«"), "»…«")
        }
        assertTrue(own.size >= 14)
        own.forEach { assertFalse(it, judging.containsMatchIn(it)) }
        // The notice that goes with every report says what was checked and what was not, and judges nothing either.
        val notice = ContradictionMatrix.NOTICE
        assertFalse(judging.containsMatchIn(notice.replace("nicht die Wahrheit einer Behauptung", "")))
        assertTrue(notice.contains("maschinell gegen das Schriftstück geprüft") && notice.contains("hat ein Sprachmodell gelesen") &&
            notice.contains("Ob die Auswertung vollständig ist, wurde nicht geprüft."))
        assertTrue(CaseText.isLine(notice, 100, 700))
        // Every sentence that reports a passage carries it verbatim with a place.
        matrix.rows.forEach { row ->
            matrix.finding(row).filter { it.contains('»') }.forEach { sentence ->
                assertTrue(sentence, Regex("»[^«]+« \\([^()]+, S\\. \\d+").containsMatchIn(sentence))
            }
        }
    }

    @Test fun thePartyIsNamedByItsRoleNotByItsName() {
        assertEquals("Die klagende Partei", ContradictionMatrix.subject(f.claimant))
        assertEquals("die beklagte Partei", ContradictionMatrix.subject(f.defendant, capital = false))
        assertEquals("Der Zeuge", ContradictionMatrix.subject(f.witness))
        assertEquals("Das Gericht", ContradictionMatrix.subject(CaseParty("G", PartyRole.COURT, "Gericht (erfunden)")))
        assertEquals("Der Sachverständige", ContradictionMatrix.subject(CaseParty("SV", PartyRole.EXPERT, "Sachverständiger (erfunden)")))
        assertEquals("der Nebenintervenient", ContradictionMatrix.subject(CaseParty("N", PartyRole.INTERVENER, "Nebenintervenient (erfunden)"), capital = false))
        assertEquals("Der Dritte", ContradictionMatrix.subject(CaseParty("D", PartyRole.THIRD_PARTY, "Dritter (erfunden)")))
        matrix.rows.flatMap { matrix.finding(it) }.forEach { sentence -> f.parties.forEach { assertFalse(sentence.contains(it.name)) } }
    }

    @Test fun aContradictionReportedFromBothSidesIsOneConflict() {
        val file = fileOf(listOf(f.unpaid, f.lowerPrice),
            listOf(CaseLink(f.unpaid.id, f.lowerPrice.id, Stance.CONTRADICTS), CaseLink(f.lowerPrice.id, f.unpaid.id, Stance.CONTRADICTS)))
        assertEquals(1, file.links.size)
        val both = ContradictionMatrix.of(file)
        assertEquals(listOf(1, 1), both.rows.map { it.conflicts.size })
        assertEquals(listOf(f.lowerPrice, f.unpaid), both.rows.map { it.conflicts.single().other })
    }
}
