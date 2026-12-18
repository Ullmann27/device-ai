package at.heinz.deviceai.documents.studio

import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StudioDocumentRulesTest {
    private val day = LocalDate.of(2026, 12, 18)

    private fun doc(vararg blocks: StudioBlock, template: StudioTemplate = StudioTemplate.REPORT, title: String = "Titel",
                    subtitle: String? = null, author: String? = null, reference: String? = null) =
        StudioDocument(template, title, day, blocks.toList(), subtitle, author, reference)

    private fun problems(document: StudioDocument): List<String> = StudioRules.problems(document).map { it.toString() }

    private fun assertRefused(document: StudioDocument, part: String) {
        val found = problems(document)
        assertTrue("expected a complaint containing „$part“, got $found", found.any { part in it })
    }

    private fun png(size: Int): ByteArray = ByteArray(size).also { bytes ->
        listOf(0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A).forEachIndexed { index, value -> if (index < size) bytes[index] = value.toByte() }
    }

    private fun picture(size: Int = 64) = StudioBlock.Image(StudioImage(StudioImage.Format.PNG, png(size), "Bild"))

    private fun chart() = StudioBlock.Chart(StudioChart(StudioChart.Kind.COLUMN, "Diagramm", listOf("A", "B"),
        listOf(StudioChart.Series("Reihe", listOf(1.0, 2.0)))))

    // ── What is allowed ──────────────────────────────────────────────────────────────────────────────────────────

    @Test fun aSmallDocumentOfEveryBlockKindPasses() {
        val document = doc(
            StudioBlock.Heading("Überschrift", 1), StudioBlock.Heading("Unterpunkt", 3),
            StudioBlock.Paragraph("Ein Absatz."),
            StudioBlock.Bullets(listOf(StudioText.of("eins"), StudioText.of("zwei")), StudioBlock.Bullets.Marker.NUMBER),
            StudioBlock.Table(listOf(StudioBlock.Table.Column("Was"), StudioBlock.Table.Column("Wert", numeric = true)), listOf(listOf("a", "1"))),
            chart(), picture(), StudioBlock.Quote("Zitat", "Quelle"),
            StudioBlock.KeyFigures(listOf(StudioBlock.KeyFigures.Figure("12 %", "Anteil"))),
            StudioBlock.PageBreak,
            StudioBlock.Sources(listOf(StudioBlock.Sources.Entry("Quelle", "Titel", "https://example.org"))),
            subtitle = "Untertitel", author = "Verfasser", reference = "Zl. 1/26")
        StudioTemplate.entries.forEach { template -> assertEquals("$template", emptyList<String>(), problems(document.copy(template = template))) }
        val submission = document.copy(template = StudioTemplate.LEGAL_BRIEF, blocks = listOf(caption) + document.blocks + listOf(
            StudioBlock.LegalRequests("Anträge", listOf(StudioText.of("Antrag"))), enclosures, signature))
        assertEquals(emptyList<String>(), problems(submission))
    }

    @Test fun everyBoundIsInclusive() {
        val document = doc(
            StudioBlock.Heading("h".repeat(StudioRules.MAX_LINE)),
            StudioBlock.Paragraph("p".repeat(StudioRules.MAX_TEXT)),
            StudioBlock.Bullets(List(StudioRules.MAX_LIST_ITEMS) { StudioText.of("x") }),
            StudioBlock.Table(List(StudioRules.MAX_TABLE_COLUMNS) { StudioBlock.Table.Column("s") },
                List(StudioRules.MAX_TABLE_ROWS) { List(StudioRules.MAX_TABLE_COLUMNS) { "z" } }),
            StudioBlock.KeyFigures(List(StudioRules.MAX_FIGURES) { StudioBlock.KeyFigures.Figure("9".repeat(StudioRules.MAX_FIGURE_VALUE), "Zahl") }),
            StudioBlock.Sources(List(StudioRules.MAX_SOURCES) { StudioBlock.Sources.Entry("Q", "T") }),
            title = "t".repeat(StudioRules.MAX_TITLE))
        assertEquals(emptyList<String>(), problems(document))
    }

    // ── Title and frame ──────────────────────────────────────────────────────────────────────────────────────────

    @Test fun aDocumentNeedsATitleAndContent() {
        assertRefused(doc(StudioBlock.Paragraph("x"), title = ""), "Der Titel ist leer")
        assertRefused(doc(StudioBlock.Paragraph("x"), title = " \t\u200B\u202E "), "Der Titel ist leer")
        assertRefused(doc(StudioBlock.Paragraph("x"), title = "t".repeat(StudioRules.MAX_TITLE + 1)), "Der Titel ist mit 201 Zeichen länger als erlaubt (200)")
        assertRefused(doc(), "Es gibt keinen Inhalt")
    }

    @Test fun subtitleAuthorAndReferenceAreBounded() {
        val long = "x".repeat(StudioRules.MAX_LINE + 1)
        assertRefused(doc(StudioBlock.Paragraph("x"), subtitle = long), "Der Untertitel")
        assertRefused(doc(StudioBlock.Paragraph("x"), author = long), "Die Angabe zum Verfasser")
        assertRefused(doc(StudioBlock.Paragraph("x"), reference = long), "Das Zeichen in der Fußzeile")
    }

    @Test fun tooManyBlocksAreRefusedWithoutLookingAtEachOne() {
        val blocks = Array<StudioBlock>(StudioRules.MAX_BLOCKS + 1) { StudioBlock.Heading("", 9) }
        val found = problems(doc(*blocks))
        assertEquals(listOf("Dokument: Das Dokument hat 401 Bausteine, erlaubt sind 400."), found)
    }

    @Test fun aHostileDocumentGetsABoundedListOfComplaints() {
        val blocks = Array<StudioBlock>(StudioRules.MAX_BLOCKS) { StudioBlock.Heading("", 9) }
        assertEquals(StudioRules.MAX_REPORTED, StudioRules.problems(doc(*blocks)).size)
    }

    @Test fun aComplaintNamesThePlace() {
        val found = problems(doc(StudioBlock.Paragraph("gut"), StudioBlock.Heading("Ebene", 4)))
        assertEquals(listOf("Baustein 2 (Überschrift): Die Gliederungsebene 4 gibt es nicht (1 bis 3)."), found)
    }

    // ── Text ─────────────────────────────────────────────────────────────────────────────────────────────────────

    @Test fun headingsAreBoundedAndNeedText() {
        assertRefused(doc(StudioBlock.Heading("h".repeat(StudioRules.MAX_LINE + 1))), "Die Überschrift ist mit 301 Zeichen länger")
        assertRefused(doc(StudioBlock.Heading("  ")), "Die Überschrift ist leer")
        assertRefused(doc(StudioBlock.Heading("x", 0)), "Gliederungsebene 0")
    }

    @Test fun paragraphsAreBoundedAndNeedText() {
        assertRefused(doc(StudioBlock.Paragraph("p".repeat(StudioRules.MAX_TEXT + 1))), "Der Absatz ist mit 20001 Zeichen länger")
        assertRefused(doc(StudioBlock.Paragraph("\u0000\u0007")), "Der Absatz ist leer")
        assertRefused(doc(StudioBlock.Paragraph(StudioText(emptyList()))), "Der Absatz ist leer")
        // The bound counts all runs of one paragraph together.
        val runs = List(3) { StudioText.Run("r".repeat(7_000)) }
        assertRefused(doc(StudioBlock.Paragraph(StudioText(runs))), "Der Absatz ist mit 21000 Zeichen länger")
    }

    @Test fun aParagraphOfThousandsOfTinyRunsIsRefused() {
        val runs = List(401) { StudioText.Run("a") }
        assertRefused(doc(StudioBlock.Paragraph(StudioText(runs))), "zu vielen Textstücken (401, erlaubt 400)")
    }

    @Test fun anOverlongLinkIsRefused() {
        val run = StudioText.Run("Verweis", link = "https://example.org/" + "a".repeat(StudioRules.MAX_LINK))
        assertRefused(doc(StudioBlock.Paragraph(StudioText(listOf(run)))), "Der Absatz enthält einen Verweis, der länger als 2000 Zeichen ist")
        assertRefused(doc(StudioBlock.Sources(listOf(StudioBlock.Sources.Entry("Q", "T", "h".repeat(StudioRules.MAX_LINK + 1))))), "Der Verweis der Quelle 1")
    }

    @Test fun theWholeTextIsBounded() {
        val blocks = Array<StudioBlock>(31) { StudioBlock.Paragraph("p".repeat(StudioRules.MAX_TEXT)) }
        assertEquals(listOf("Dokument: Der Text ist mit 620005 Zeichen länger als erlaubt (600000)."), problems(doc(*blocks)))
        val fits = Array<StudioBlock>(29) { StudioBlock.Paragraph("p".repeat(StudioRules.MAX_TEXT)) }
        assertEquals(emptyList<String>(), problems(doc(*fits)))
    }

    @Test fun listsAreBounded() {
        assertRefused(doc(StudioBlock.Bullets(emptyList())), "Die Liste ist leer")
        assertRefused(doc(StudioBlock.Bullets(List(StudioRules.MAX_LIST_ITEMS + 1) { StudioText.of("x") })), "Die Liste hat 201 Punkte")
        assertRefused(doc(StudioBlock.Bullets(listOf(StudioText.of("gut"), StudioText.of(" ")))), "Punkt 2 ist leer")
    }

    @Test fun quotesAndKeyFiguresAreBounded() {
        assertRefused(doc(StudioBlock.Quote("")), "Das Zitat ist leer")
        assertRefused(doc(StudioBlock.Quote("z", "q".repeat(StudioRules.MAX_LINE + 1))), "Die Quelle des Zitats")
        assertRefused(doc(StudioBlock.KeyFigures(emptyList())), "keine Kennzahl")
        assertRefused(doc(StudioBlock.KeyFigures(List(StudioRules.MAX_FIGURES + 1) { StudioBlock.KeyFigures.Figure("1", "x") })), "Es sind 7 Kennzahlen")
        assertRefused(doc(StudioBlock.KeyFigures(listOf(StudioBlock.KeyFigures.Figure("9".repeat(StudioRules.MAX_FIGURE_VALUE + 1), "x")))), "Der Wert der Kennzahl 1")
        assertRefused(doc(StudioBlock.KeyFigures(listOf(StudioBlock.KeyFigures.Figure("1", "")))), "Die Bezeichnung der Kennzahl 1 ist leer")
    }

    @Test fun sourcesAreBounded() {
        assertRefused(doc(StudioBlock.Sources(emptyList())), "keine Quelle")
        assertRefused(doc(StudioBlock.Sources(List(StudioRules.MAX_SOURCES + 1) { StudioBlock.Sources.Entry("Q", "T") })), "Es sind 201 Quellen")
        assertRefused(doc(StudioBlock.Sources(listOf(StudioBlock.Sources.Entry("", "T")))), "Die Herkunft der Quelle 1 ist leer")
        assertRefused(doc(StudioBlock.Sources(listOf(StudioBlock.Sources.Entry("Q", "")))), "Der Titel der Quelle 1 ist leer")
        assertRefused(doc(StudioBlock.Sources(listOf(StudioBlock.Sources.Entry("Q", "T")), heading = "")), "Die Überschrift ist leer")
    }

    // ── Tables ───────────────────────────────────────────────────────────────────────────────────────────────────

    @Test fun tablesAreBounded() {
        val one = listOf(StudioBlock.Table.Column("A"))
        assertRefused(doc(StudioBlock.Table(emptyList(), listOf(listOf("x")))), "keine Spalten")
        assertRefused(doc(StudioBlock.Table(List(StudioRules.MAX_TABLE_COLUMNS + 1) { StudioBlock.Table.Column("s") }, emptyList())), "11 Spalten")
        assertRefused(doc(StudioBlock.Table(one, emptyList())), "keine Zeilen")
        assertRefused(doc(StudioBlock.Table(one, List(StudioRules.MAX_TABLE_ROWS + 1) { listOf("z") })), "301 Zeilen")
        assertRefused(doc(StudioBlock.Table(one, listOf(listOf("a"), listOf("a", "b"), emptyList()))), "Zeile 2 hat 2 Zellen, die Tabelle hat 1 Spalte.")
        assertRefused(doc(StudioBlock.Table(one, listOf(listOf("a"), listOf("a", "b"), emptyList()))), "Zeile 3 hat 0 Zellen")
        assertRefused(doc(StudioBlock.Table(one, listOf(listOf("c".repeat(StudioRules.MAX_CELL + 1))))), "Eine Zelle in Zeile 1")
        assertRefused(doc(StudioBlock.Table(listOf(StudioBlock.Table.Column("t".repeat(StudioRules.MAX_LINE + 1))), listOf(listOf("x")))), "Die Überschrift der Spalte 1")
        assertRefused(doc(StudioBlock.Table(one, listOf(listOf("x")), "u".repeat(StudioRules.MAX_CELL + 1))), "Die Tabellenunterschrift")
    }

    @Test fun aTableCountsTowardsTheWholeText() {
        val wide = StudioBlock.Table(List(10) { StudioBlock.Table.Column("s") }, List(300) { List(10) { "c".repeat(100) } })
        assertEquals(emptyList<String>(), problems(doc(wide)))
        assertRefused(doc(wide, wide, wide), "Der Text ist mit")
    }

    // ── Pictures ─────────────────────────────────────────────────────────────────────────────────────────────────

    @Test fun pictureFormatsAreRecognisedByTheirFirstBytes() {
        fun image(format: StudioImage.Format, vararg head: Int) = StudioImage(format, ByteArray(16).also { bytes -> head.forEachIndexed { i, v -> bytes[i] = v.toByte() } }, "x")
        assertTrue(image(StudioImage.Format.PNG, 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A).matchesFormat())
        assertTrue(image(StudioImage.Format.JPEG, 0xFF, 0xD8, 0xFF, 0xE0).matchesFormat())
        assertTrue(image(StudioImage.Format.WEBP, 0x52, 0x49, 0x46, 0x46, 0, 0, 0, 0, 0x57, 0x45, 0x42, 0x50).matchesFormat())
        assertFalse(image(StudioImage.Format.JPEG, 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A).matchesFormat())
        assertFalse(image(StudioImage.Format.PNG, 0xFF, 0xD8, 0xFF).matchesFormat())
        // RIFF that is not WebP (a wave file), and a RIFF head that ends too early.
        assertFalse(image(StudioImage.Format.WEBP, 0x52, 0x49, 0x46, 0x46, 0, 0, 0, 0, 0x57, 0x41, 0x56, 0x45).matchesFormat())
        assertFalse(StudioImage(StudioImage.Format.WEBP, byteArrayOf(0x52, 0x49, 0x46, 0x46, 0, 0, 0, 0, 0x57, 0x45, 0x42), "x").matchesFormat())
        assertFalse(StudioImage(StudioImage.Format.PNG, ByteArray(0), "x").matchesFormat())
        assertFalse(StudioImage(StudioImage.Format.JPEG, byteArrayOf(0xFF.toByte(), 0xD8.toByte()), "x").matchesFormat())
    }

    @Test fun scriptableOrWrongPictureDataIsRefused() {
        val svg = "<svg xmlns=\"http://www.w3.org/2000/svg\" onload=\"alert(1)\"/>".toByteArray()
        val html = "<html><script>alert(1)</script></html>".toByteArray()
        StudioImage.Format.entries.forEach { format ->
            assertRefused(doc(StudioBlock.Image(StudioImage(format, svg, "x"))), "Die Bilddaten sind kein ${format.name}-Bild")
            assertRefused(doc(StudioBlock.Image(StudioImage(format, html, "x"))), "Die Bilddaten sind kein ${format.name}-Bild")
        }
        assertRefused(doc(StudioBlock.Image(StudioImage(StudioImage.Format.PNG, ByteArray(0), "x"))), "Das Bild ist leer")
        assertRefused(doc(StudioBlock.Image(StudioImage(StudioImage.Format.PNG, png(64), ""))), "Die Bildbeschreibung ist leer")
    }

    @Test fun pictureSizeAndNumberAreBounded() {
        assertEquals(emptyList<String>(), problems(doc(picture(StudioRules.MAX_IMAGE_BYTES))))
        assertRefused(doc(picture(StudioRules.MAX_IMAGE_BYTES + 1)), "Das Bild ist mit 4097 KB größer als erlaubt (4096 KB)")
        val many = Array<StudioBlock>(StudioRules.MAX_IMAGES + 1) { picture() }
        assertRefused(doc(*many), "Das Dokument enthält 41 Bilder, erlaubt sind 40")
        val big = picture(3_500_000)
        assertEquals(emptyList<String>(), problems(doc(big, big, big, big)))
        assertRefused(doc(big, big, big, big, big), "Die Bilder sind zusammen 17 MB groß, erlaubt sind 16 MB")
    }

    // ── Charts ───────────────────────────────────────────────────────────────────────────────────────────────────

    @Test fun aBrokenChartRefusesTheDocumentWithTheChartsOwnReason() {
        val broken = StudioBlock.Chart(StudioChart(StudioChart.Kind.COLUMN, "Diagramm", listOf("A"), listOf(StudioChart.Series("R", listOf(Double.NaN)))))
        assertEquals(listOf("Baustein 1 (Diagramm): Die Datenreihe enthält einen Wert, der keine Zahl ist."), problems(doc(broken)))
        val many = Array<StudioBlock>(StudioRules.MAX_CHARTS + 1) { chart() }
        assertRefused(doc(*many), "Das Dokument enthält 41 Diagramme, erlaubt sind 40")
    }

    // ── Written submissions ──────────────────────────────────────────────────────────────────────────────────────

    private val party = StudioBlock.LegalCaption.Party("Klagende Partei", "Max Mustermann", "1010 Musterstadt, Musterweg 1")
    private val caption = StudioBlock.LegalCaption("Bezirksgericht Musterstadt", listOf(party), "EUR 1.000,00 s.A.", "Klage")
    private val enclosures = StudioBlock.LegalEnclosures(listOf(StudioBlock.LegalEnclosures.Enclosure("./A", "Rechnung", false)))
    private val signature = StudioBlock.LegalSignature("Musterstadt", "Max Mustermann")

    @Test fun theCaptionBelongsToTheLegalTemplateAndToTheTop() {
        assertEquals(emptyList<String>(), problems(doc(caption, StudioBlock.Paragraph("x"), template = StudioTemplate.LEGAL_BRIEF)))
        assertRefused(doc(caption, StudioBlock.Paragraph("x"), template = StudioTemplate.REPORT), "Ein Schriftsatzkopf gehört nur in die Vorlage „Juristischer Schriftsatz“")
        assertRefused(doc(StudioBlock.Paragraph("x"), caption, template = StudioTemplate.LEGAL_BRIEF), "muss der erste Baustein sein")
    }

    @Test fun thePartsOfASubmissionAreOnlyAcceptedWhereTheirSheetIs() {
        val requests = StudioBlock.LegalRequests("Anträge", listOf(StudioText.of("Antrag")))
        val expected = mapOf<StudioBlock, String>(
            requests to "Baustein 1 (Anträge): Anträge in Schriftsatzform gehören nur in die Vorlage „Juristischer Schriftsatz“.",
            enclosures to "Baustein 1 (Beilagen): Ein Beilagenverzeichnis gehört nur in die Vorlage „Juristischer Schriftsatz“.",
            signature to "Baustein 1 (Unterschrift): Eine Unterschriftszeile gehört nur in die Vorlage „Juristischer Schriftsatz“.")
        expected.forEach { (block, complaint) ->
            assertEquals(emptyList<String>(), problems(doc(block, template = StudioTemplate.LEGAL_BRIEF)))
            StudioTemplate.entries.filter { it != StudioTemplate.LEGAL_BRIEF }.forEach { template ->
                assertEquals("$template", listOf(complaint), problems(doc(block, template = template)))
                // A refused document is never turned into a page.
                assertTrue(StudioHtmlRenderer.render(doc(block, template = template), StudioTestSupport.styles(template)) is StudioRender.Refused)
            }
        }
    }

    @Test fun theLegalBlocksAreBounded() {
        val legal = StudioTemplate.LEGAL_BRIEF
        assertRefused(doc(caption.copy(documentTitle = ""), template = legal), "Die Bezeichnung des Schriftsatzes ist leer")
        assertRefused(doc(caption.copy(parties = List(StudioRules.MAX_PARTIES + 1) { party }), template = legal), "Es sind 21 Parteien")
        assertRefused(doc(caption.copy(parties = listOf(party.copy(name = "n".repeat(StudioRules.MAX_LINE + 1)))), template = legal), "Der Name der Partei 1")
        assertRefused(doc(caption.copy(court = "g".repeat(StudioRules.MAX_CELL + 1)), template = legal), "Die Bezeichnung des Gerichts")
        assertRefused(doc(StudioBlock.LegalRequests("Anträge", emptyList()), template = legal), "kein Antrag")
        assertRefused(doc(StudioBlock.LegalRequests("", listOf(StudioText.of("x"))), template = legal), "Die Überschrift ist leer")
        assertRefused(doc(StudioBlock.LegalRequests("A", List(StudioRules.MAX_LIST_ITEMS + 1) { StudioText.of("x") }), template = legal), "Es sind 201 Anträge")
        assertRefused(doc(StudioBlock.LegalEnclosures(emptyList()), template = legal), "Das Beilagenverzeichnis ist leer")
        assertRefused(doc(StudioBlock.LegalEnclosures(List(StudioRules.MAX_ENCLOSURES + 1) { StudioBlock.LegalEnclosures.Enclosure("./A", "x", true) }), template = legal), "Es sind 201 Beilagen")
        assertRefused(doc(StudioBlock.LegalEnclosures(listOf(StudioBlock.LegalEnclosures.Enclosure("", "x", true))), template = legal), "Die Bezeichnung der Beilage 1 ist leer")
        assertRefused(doc(StudioBlock.LegalSignature("", "x"), template = legal), "Der Ort ist leer")
        assertRefused(doc(StudioBlock.LegalSignature("x", " "), template = legal), "Wer unterschreibt ist leer")
    }

    @Test fun aCompleteSubmissionHasNoFindings() {
        val document = doc(caption, StudioBlock.Paragraph("Sachverhalt."), enclosures, signature, template = StudioTemplate.LEGAL_BRIEF)
        assertEquals(emptyList<StudioLegalCheck.Finding>(), StudioLegalCheck.findings(document))
    }

    @Test fun theCheckOnlyConcernsTheLegalTemplate() {
        assertEquals(emptyList<StudioLegalCheck.Finding>(), StudioLegalCheck.findings(doc(StudioBlock.Paragraph("x"))))
    }

    @Test fun whatParagraph75AsksForAndIsMissingIsNamedWithItsNumber() {
        val legal = StudioTemplate.LEGAL_BRIEF
        fun rules(document: StudioDocument) = StudioLegalCheck.findings(document).map { it.rule + " " + it.text }

        assertEquals(listOf(
            "§ 75 Z 1 ZPO Der Schriftsatzkopf fehlt: Bezeichnung des Gerichtes, der Parteien und des Streitgegenstandes.",
            "§ 75 Z 2 ZPO Es sind keine Beilagen bezeichnet. Werden Beilagen angeschlossen, sind sie mit ihrer Zahl und der Angabe „Urschrift“ oder „Abschrift“ anzuführen.",
            "§ 75 Z 3 ZPO Der Platz für die Unterschrift der Partei, ihres Vertreters oder – im Anwaltsprozess – des Rechtsanwalts fehlt."),
            rules(doc(StudioBlock.Paragraph("nur Text"), template = legal)))

        val bare = caption.copy(court = " ", subject = "", parties = listOf(
            StudioBlock.LegalCaption.Party("", "", null), StudioBlock.LegalCaption.Party("Beklagte Partei", "Erika Musterfrau", " ")))
        assertEquals(listOf(
            "§ 75 Z 1 ZPO Die Bezeichnung des Gerichtes fehlt.",
            "§ 75 Z 1 ZPO Partei 1: Vor- und Zuname (oder die Bezeichnung des Rechtsträgers) fehlen.",
            "§ 75 Z 1 ZPO Partei 1: Die Parteistellung fehlt.",
            "§ 75 Z 1 ZPO Partei 1: Der Wohnort fehlt.",
            "§ 75 Z 1 ZPO Erika Musterfrau: Der Wohnort fehlt.",
            "§ 75 Z 1 ZPO Die Bezeichnung des Streitgegenstandes fehlt."),
            rules(doc(bare, enclosures, signature, template = legal)))

        assertEquals(listOf("§ 75 Z 1 ZPO Die Parteien sind nicht bezeichnet."),
            rules(doc(caption.copy(parties = emptyList()), enclosures, signature, template = legal)))
    }

    // ── Templates ────────────────────────────────────────────────────────────────────────────────────────────────

    @Test fun templatesAreFoundByTheirIdOnly() {
        assertEquals(StudioTemplate.REPORT, StudioTemplate.byId("report"))
        assertEquals(StudioTemplate.LEGAL_BRIEF, StudioTemplate.byId("  LEGAL "))
        assertEquals(StudioTemplate.PRESENTATION, StudioTemplate.byId("presentation"))
        assertEquals(StudioTemplate.PROJECT_FOLDER, StudioTemplate.byId("project"))
        assertNull(StudioTemplate.byId(null))
        assertNull(StudioTemplate.byId(""))
        assertNull(StudioTemplate.byId("../studio-report.css"))
        assertEquals(StudioTemplate.entries.size, StudioTemplate.entries.map { it.id }.toSet().size)
        assertEquals(StudioTemplate.entries.size, StudioTemplate.entries.map { it.stylesheet }.toSet().size)
    }

    @Test fun plainTextOfRichTextJoinsItsRuns() {
        assertEquals("Das ist wichtig.", StudioText(listOf(StudioText.Run("Das ist "), StudioText.Run("wichtig", StudioText.Emphasis.STRONG), StudioText.Run("."))).plain)
        assertEquals("x", StudioText.of("x").plain)
    }
}
