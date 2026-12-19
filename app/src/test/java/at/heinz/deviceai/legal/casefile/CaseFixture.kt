package at.heinz.deviceai.legal.casefile

import java.time.LocalDate

/**
 * An INVENTED file for the tests of this package. No real person, company, place, court, file number or dispute is
 * meant: the names are placeholders, the year lies in the future and the subject (a second-hand cargo bike) is made up.
 * Every page says so in its first line.
 */
internal object CaseFixture {
    const val BANNER = "ERFUNDENER TESTFALL – kein echter Akt"

    val claimant = CaseParty("K", PartyRole.CLAIMANT, "Erika Musterfrau (erfunden)")
    val defendant = CaseParty("B", PartyRole.DEFENDANT, "Beispielrad GmbH (erfunden)")
    val witness = CaseParty("Z1", PartyRole.WITNESS, "Zeuge Platzhalter (erfunden)")
    val parties = listOf(claimant, defendant, witness)

    val complaintPage1 = """
        $BANNER

        KLAGE

        Die klagende Partei hat der beklagten Partei am 3. Februar 2031 ein gebrauchtes Lastenfahrrad verkauft.

        Der Kaufpreis von EUR 4.500,00 wurde bis heute nicht bezahlt.

        Das Lastenfahrrad wurde am 10.02.2031 in Musterdorf über-
        geben und war mangelfrei.
    """.trimIndent()

    val complaintPage2 = """
        $BANNER

        Beweis: Kaufvertrag vom 3. Februar 2031 (Beilage ./A); Übergabebestätigung (Beilage ./B).

        Die klagende Partei beantragt, die beklagte Partei zur Zahlung von EUR 4.500,00 samt Zinsen zu verpflichten.
    """.trimIndent()

    val defencePage1 = """
        $BANNER

        KLAGEBEANTWORTUNG

        Die beklagte Partei bestreitet, dass das Lastenfahrrad mangelfrei übergeben wurde.

        Außer Streit steht, dass am 3. Februar 2031 ein Kaufvertrag geschlossen wurde.

        Die Übergabe fand erst am 24.02.2031 statt, nicht früher.

        Der vereinbarte Kaufpreis betrug lediglich EUR 3.900,00.
    """.trimIndent()

    val briefPage1 = """
        $BANNER

        VORBEREITENDER SCHRIFTSATZ

        Die Übergabe des Lastenfahrrads erfolgte am 17.02.2031 in Beispielstadt.

        Die beklagte Partei hat den Kaufpreis von EUR 4.500,00 mit Schreiben vom 1. März 2031 anerkannt.
    """.trimIndent()

    /** No blank lines: the paragraph reader has to estimate the paragraph ends on this page. */
    val contractPage1 = listOf(
        BANNER,
        "KAUFVERTRAG",
        "Verkauft wird ein gebrauchtes Lastenfahrrad zum Preis von EUR 4.500,00, zahlbar binnen vierzehn Tagen ab Übergabe.",
        "Die Übergabe erfolgt am 10.02.2031.",
        "Musterdorf, am 3. Februar 2031"
    ).joinToString("\n")

    val receiptPage1 = """
        $BANNER

        ÜBERGABEBESTÄTIGUNG

        Das Lastenfahrrad wurde heute, am 24.02.2031, mit gebrochener Vordergabel übernommen.
    """.trimIndent()

    val complaint = CaseDocument("KL", DocumentKind.COMPLAINT, "K", LocalDate.of(2031, 3, 20), listOf(complaintPage1, complaintPage2))
    val defence = CaseDocument("KB", DocumentKind.DEFENCE, "B", LocalDate.of(2031, 4, 22), listOf(defencePage1))
    val brief = CaseDocument("VS", DocumentKind.BRIEF, "K", LocalDate.of(2031, 5, 30), listOf(briefPage1))
    val contract = CaseDocument("BA", DocumentKind.EXHIBIT, "K", LocalDate.of(2031, 2, 3), listOf(contractPage1), mark = "./A")
    val receipt = CaseDocument("B1", DocumentKind.EXHIBIT, "B", null, listOf(receiptPage1), mark = "./1")
    val documents = listOf(complaint, defence, brief, contract, receipt)

    /** A statement as [StatementExtraction.admit] would build it: place and wording are computed from the paper. */
    fun statement(document: CaseDocument, number: Int, kind: StatementKind, quote: String, topic: String = "Testthema",
                  gist: String = "Erfundener Kernsatz für den Test."): CaseStatement {
        val result = QuoteVerifier.verify(quote, document)
        check(result.verbatim) { "fixture quote is not in the paper: $quote (${result.match})" }
        val place = result.places.first()
        return CaseStatement("${document.id}-$number", document.id, kind, topic, gist, result.quote,
            Locator(document.id, place.page, place.paragraph, place.paragraphExact),
            acrossLineBreak = result.match == QuoteVerifier.Match.VERBATIM_ACROSS_LINE_BREAK,
            alsoAt = result.places.drop(1).map { Locator(document.id, it.page, it.paragraph, it.paragraphExact) })
    }

    val sold = statement(complaint, 1, StatementKind.ASSERTION, "Die klagende Partei hat der beklagten Partei am 3. Februar 2031 ein gebrauchtes Lastenfahrrad verkauft.")
    val unpaid = statement(complaint, 2, StatementKind.ASSERTION, "Der Kaufpreis von EUR 4.500,00 wurde bis heute nicht bezahlt.")
    val handedOver = statement(complaint, 3, StatementKind.ASSERTION, "Das Lastenfahrrad wurde am 10.02.2031 in Musterdorf übergeben und war mangelfrei.")
    val offer = statement(complaint, 4, StatementKind.EVIDENCE_OFFER, "Beweis: Kaufvertrag vom 3. Februar 2031 (Beilage ./A)")
    val request = statement(complaint, 5, StatementKind.REQUEST, "die beklagte Partei zur Zahlung von EUR 4.500,00 samt Zinsen zu verpflichten")
    val deniesFaultless = statement(defence, 1, StatementKind.DENIAL, "Die beklagte Partei bestreitet, dass das Lastenfahrrad mangelfrei übergeben wurde.")
    val admitsContract = statement(defence, 2, StatementKind.ADMISSION, "Außer Streit steht, dass am 3. Februar 2031 ein Kaufvertrag geschlossen wurde.")
    val lateHandover = statement(defence, 3, StatementKind.ASSERTION, "Die Übergabe fand erst am 24.02.2031 statt, nicht früher.")
    val lowerPrice = statement(defence, 4, StatementKind.ASSERTION, "Der vereinbarte Kaufpreis betrug lediglich EUR 3.900,00.")
    val otherHandover = statement(brief, 1, StatementKind.ASSERTION, "Die Übergabe des Lastenfahrrads erfolgte am 17.02.2031 in Beispielstadt.")
    val acknowledged = statement(brief, 2, StatementKind.ASSERTION, "Die beklagte Partei hat den Kaufpreis von EUR 4.500,00 mit Schreiben vom 1. März 2031 anerkannt.")
    val contractPrice = statement(contract, 1, StatementKind.EVIDENCE_PASSAGE, "Verkauft wird ein gebrauchtes Lastenfahrrad zum Preis von EUR 4.500,00")
    val contractHandover = statement(contract, 2, StatementKind.EVIDENCE_PASSAGE, "Die Übergabe erfolgt am 10.02.2031.")
    val receiptDefect = statement(receipt, 1, StatementKind.EVIDENCE_PASSAGE, "am 24.02.2031, mit gebrochener Vordergabel übernommen")

    val statements = listOf(sold, unpaid, handedOver, offer, request, deniesFaultless, admitsContract, lateHandover, lowerPrice,
        otherHandover, acknowledged, contractPrice, contractHandover, receiptDefect)

    val links = listOf(
        CaseLink(admitsContract.id, sold.id, Stance.ADMITS),
        CaseLink(deniesFaultless.id, handedOver.id, Stance.DENIES),
        CaseLink(lateHandover.id, handedOver.id, Stance.CONTRADICTS),
        CaseLink(otherHandover.id, handedOver.id, Stance.CONTRADICTS),
        CaseLink(lowerPrice.id, unpaid.id, Stance.CONTRADICTS),
        CaseLink(contractPrice.id, unpaid.id, Stance.SUPPORTS),
        CaseLink(contractPrice.id, lowerPrice.id, Stance.SPEAKS_AGAINST),
        CaseLink(contractHandover.id, handedOver.id, Stance.SUPPORTS),
        CaseLink(receiptDefect.id, handedOver.id, Stance.SPEAKS_AGAINST),
        CaseLink(receiptDefect.id, lateHandover.id, Stance.SUPPORTS)
    )

    val file = CaseFile(parties, documents, statements, links)
}
