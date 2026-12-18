package at.heinz.deviceai.documents.studio

import at.heinz.deviceai.cognitive.OwnerChatLine
import at.heinz.deviceai.cognitive.OwnerDeliverable
import at.heinz.deviceai.ui.Command03HoloScript
import java.time.LocalDate
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The studio's composition for the lane: the owner's numbers as chart and table, the last answer as a document, the
 * model's text as a draft, the stage preview of each. Every document here is rendered with the sheets that ship
 * with the app; every stage line is read back by the holo deck's own parser.
 */
class StudioComposeTest {
    private val day = LocalDate.of(2026, 12, 18)

    private fun data(vararg pairs: Pair<String, Double>, unit: String? = null) =
        StudioData(pairs.map { StudioEntry(it.first, it.second) }, unit)

    private fun made(composed: StudioComposed): StudioComposition {
        assertTrue("impossible: " + (composed as? StudioComposed.Impossible)?.reason, composed is StudioComposed.Made)
        return (composed as StudioComposed.Made).composition
    }

    private fun figures(wish: StudioWish.Figures, data: StudioData) =
        made(StudioCompose.figures(wish, data, day, StudioWords.ORIGIN_OWNER))

    private fun chartOf(made: StudioComposition) = made.source.filterIsInstance<StudioBlock.Chart>().single().chart

    /** The one cue a stage line gives; a line the holo deck cannot read, or one that leaves text behind, fails here. */
    private fun cue(directive: String): Command03HoloScript.Cue {
        assertTrue("too long for the deck: ${directive.length}", directive.length <= 600)
        val parsed = Command03HoloScript.parse(directive)
        assertEquals("nothing of the directive is left as text", "", parsed.text)
        return parsed.cues.single()
    }

    private fun reply(text: String) = OwnerDeliverable.ofReply(OwnerChatLine(text, OwnerChatLine.Kind.MODEL_ANSWER), day, 5L)!!

    // ── Time labels ────────────────────────────────────────────────────────────────────────────────────────────

    @Test fun monthsYearsQuartersDaysAndWeeksAreTimeLabels() {
        assertEquals(StudioCompose.TimeKind.MONTH, StudioCompose.timeKind("Jänner"))
        assertEquals(StudioCompose.TimeKind.MONTH, StudioCompose.timeKind("Feb."))
        assertEquals(StudioCompose.TimeKind.MONTH, StudioCompose.timeKind("März 2026"))
        assertEquals(StudioCompose.TimeKind.YEAR, StudioCompose.timeKind("2019"))
        assertEquals(StudioCompose.TimeKind.QUARTER, StudioCompose.timeKind("Q3"))
        assertEquals(StudioCompose.TimeKind.QUARTER, StudioCompose.timeKind("2. Quartal"))
        assertEquals(StudioCompose.TimeKind.WEEKDAY, StudioCompose.timeKind("Montag"))
        assertEquals(StudioCompose.TimeKind.WEEK, StudioCompose.timeKind("KW 12"))
        assertNull(StudioCompose.timeKind("Wien"))
        assertNull(StudioCompose.timeKind("123"))
        assertTrue(StudioCompose.isTimeSeries(listOf("Jänner", "Februar", "März")))
        assertFalse(StudioCompose.isTimeSeries(listOf("Jänner", "2019")))
        assertFalse(StudioCompose.isTimeSeries(listOf("Wien", "Graz")))
        assertFalse(StudioCompose.isTimeSeries(emptyList()))
    }

    // ── The owner's numbers ────────────────────────────────────────────────────────────────────────────────────

    @Test fun theTasksBarChartBecomesColumnsInTimeOrderAndRenders() {
        val wish = StudioWishes.parse("Mach ein Balkendiagramm: Jänner 3, Februar 5, März 4") as StudioWish.Figures
        val made = figures(wish, wish.data!!)
        val chart = chartOf(made)
        assertEquals(StudioChart.Kind.COLUMN, chart.kind)
        assertEquals(listOf("Jänner", "Februar", "März"), chart.categories)
        assertEquals(listOf(3.0, 5.0, 4.0), chart.series.single().values)
        assertEquals("Jänner bis März", chart.title)
        assertEquals("Zahlen: deine Angaben, 18.12.2026", chart.note)
        assertEquals("Bei einer Zeitreihe stehen die Balken aufrecht, als Säulen.", made.notice)
        assertEquals("Diagramm", made.document.title)
        assertEquals(StudioTemplate.REPORT, made.document.template)
        assertEquals(made.data, wish.data)
        // On the stage: the large screen with three bars, in the owner's order.
        val stage = cue(made.stage.single())
        assertEquals("GROSS", stage.slot)
        val wire = JSONObject(stage.wire)
        assertEquals("bars", wire.getString("kind"))
        val rows = wire.getJSONArray("rows")
        assertEquals(3, rows.length())
        assertEquals("Februar", rows.getJSONObject(1).getString("label"))
        assertEquals(5.0, rows.getJSONObject(1).getDouble("value"), 0.0)
        val page = StudioTestSupport.page(made.document)
        assertTrue(page.html.contains("Jänner bis März"))
        assertTrue(page.html.contains("Zahlen: deine Angaben, 18.12.2026"))
    }

    @Test fun lyingBarsStayBarsForNamesThatAreNoTimes() {
        val made = figures(StudioWish.Figures(StudioChartAsk.BAR, false, null, "Einwohner"), data("Wien" to 1.9, "Graz" to 0.3, unit = "Mio."))
        assertEquals(StudioChart.Kind.BAR, made.chart)
        assertNull(made.notice)
        assertEquals("Einwohner", chartOf(made).title)
        assertEquals("Mio.", chartOf(made).unit)
        StudioTestSupport.page(made.document)
    }

    @Test fun aPieBecomesShareBarsAndSaysWhy() {
        val made = figures(StudioWish.Figures(StudioChartAsk.PIE, false, null, "Ausgaben"),
            data("Wohnen" to 40.0, "Essen" to 25.0, "Rest" to 35.0, unit = "%"))
        assertEquals(StudioChart.Kind.SHARE, made.chart)
        assertEquals("Statt eines Kreises zeichne ich Anteilsbalken – Längen liest man genauer als Winkel.", made.notice)
        StudioTestSupport.page(made.document)
    }

    @Test fun aPieOfNegativeNumbersBecomesColumnsAndOneOfZerosIsRefused() {
        val pie = StudioWish.Figures(StudioChartAsk.PIE, false, null, null)
        val negative = figures(pie, data("Gewinn" to 3.0, "Verlust" to -2.0))
        assertEquals(StudioChart.Kind.COLUMN, negative.chart)
        assertTrue(negative.notice!!.startsWith("Anteile gibt es nur von Werten ab null"))
        val zeros = StudioCompose.figures(pie, data("A" to 0.0, "B" to 0.0), day, StudioWords.ORIGIN_OWNER)
        assertEquals("Deine Werte ergeben zusammen null – es gibt nichts aufzuteilen.", (zeros as StudioComposed.Impossible).reason)
    }

    @Test fun tooManyNamesForAChartAreRefusedWithTheReason() {
        val many = StudioData((1..30).map { StudioEntry("Filiale $it", it.toDouble()) }, null)
        val bars = StudioCompose.figures(StudioWish.Figures(StudioChartAsk.BAR, false, null, null), many, day, StudioWords.ORIGIN_OWNER)
        assertEquals("Ein Balkendiagramm fasst höchstens 20 Werte – du hast 30 genannt.", (bars as StudioComposed.Impossible).reason)
        val columns = StudioCompose.figures(StudioWish.Figures(StudioChartAsk.COLUMN, false, null, null), many, day, StudioWords.ORIGIN_OWNER)
        assertEquals("Ein Säulendiagramm fasst höchstens 24 Werte – du hast 30 genannt.", (columns as StudioComposed.Impossible).reason)
        // A table holds them all.
        val table = figures(StudioWish.Figures(null, true, null, null), many)
        assertEquals(30, table.source.filterIsInstance<StudioBlock.Table>().single().rows.size)
        StudioTestSupport.page(table.document)
    }

    @Test fun manyNumbersWithoutNamesBecomeALine() {
        val made = figures(StudioWish.Figures(StudioChartAsk.BAR, false, null, null),
            StudioData((1..30).map { StudioEntry("", (it % 7).toDouble()) }, null))
        assertEquals(StudioChart.Kind.LINE, made.chart)
        assertEquals("Für 30 Werte zeichne ich eine Linie.", made.notice)
        assertEquals((1..30).map { it.toString() }, chartOf(made).categories)
        val stage = cue(made.stage.single())
        assertEquals("GROSS", stage.slot)
        val wire = JSONObject(stage.wire)
        assertEquals("line", wire.getString("kind"))
        assertEquals(30, wire.getJSONArray("series").getJSONObject(0).getJSONArray("points").length())
        assertEquals("1", wire.getString("from"))
        assertEquals("30", wire.getString("to"))
        StudioTestSupport.page(made.document)
    }

    @Test fun aLongRowOfNamesGoesToTheBoard() {
        val made = figures(StudioWish.Figures(StudioChartAsk.COLUMN, false, null, "Besucher"),
            StudioData((1..10).map { StudioEntry("Halle $it", it * 10.0) }, "Besucher"))
        val stage = cue(made.stage.single())
        assertEquals("TAFEL", stage.slot)
        val lines = JSONObject(stage.wire).getJSONArray("lines")
        assertEquals(8, lines.length())
        assertEquals("Halle 1: 10 Besucher", lines.getJSONObject(0).getString("text"))
        assertEquals("… und 3 weitere im Dokument", lines.getJSONObject(7).getString("text"))
    }

    @Test fun aTableNamesItsColumnsByWhatTheNamesAre() {
        val months = StudioCompose.table(data("Jänner" to 1234.5, "Februar" to 3.0, unit = "kWh"), null, null)
        assertEquals(listOf("Monat", "Wert (kWh)"), months.columns.map { it.title })
        assertFalse(months.columns[0].numeric)
        assertTrue(months.columns[1].numeric)
        assertEquals(listOf(listOf("Jänner", "1.234,5"), listOf("Februar", "3,0")), months.rows)
        assertNull(months.caption)
        val numbers = StudioCompose.table(data("" to 3.0, "" to -5.0), "Messung", "Zahlen: deine Angaben, 18.12.2026")
        assertEquals(listOf("Nr.", "Wert"), numbers.columns.map { it.title })
        assertEquals(listOf(listOf("1", "3"), listOf("2", "\u22125")), numbers.rows)
        assertEquals("Messung · Zahlen: deine Angaben, 18.12.2026", numbers.caption)
        assertEquals("Bezeichnung", StudioCompose.table(data("Wien" to 12.0, "Graz" to 7.0), null, null).columns[0].title)
    }

    @Test fun aSmallTableStandsOnDisplayFourAndALargeOneOnTheBoard() {
        val made = figures(StudioWish.Figures(null, true, null, "Einwohner"), data("Wien" to 1.9, "Graz" to 0.3, "Linz" to 0.2, unit = "Mio."))
        assertNull(made.chart)
        assertEquals("Einwohner", made.document.title)
        assertEquals("Einwohner · Zahlen: deine Angaben, 18.12.2026", made.source.filterIsInstance<StudioBlock.Table>().single().caption)
        val stage = cue(made.stage.single())
        assertEquals("D4", stage.slot)
        val wire = JSONObject(stage.wire)
        assertEquals("table", wire.getString("kind"))
        assertEquals("Bezeichnung", wire.getJSONArray("columns").getString(0))
        assertEquals("Wert (Mio.)", wire.getJSONArray("columns").getString(1))
        assertEquals(3, wire.getJSONArray("rows").length())
        assertEquals("1,9", wire.getJSONArray("rows").getJSONArray(0).getString(1))
        StudioTestSupport.page(made.document)
        val large = figures(StudioWish.Figures(null, true, null, null), StudioData((1..9).map { StudioEntry("Raum $it", it.toDouble()) }, null))
        val board = cue(large.stage.single())
        assertEquals("TAFEL", board.slot)
        val lines = JSONObject(board.wire).getJSONArray("lines")
        assertEquals("head", lines.getJSONObject(0).getString("kind"))
        assertEquals("Bezeichnung · Wert", lines.getJSONObject(0).getString("text"))
        assertEquals("… und 3 weitere im Dokument", lines.getJSONObject(7).getString("text"))
    }

    @Test fun aChartWithATableGivesTwoDisplays() {
        val wish = StudioWishes.parse("Mach ein Diagramm und eine Tabelle: 2019 4,5; 2020 5,1; 2021 5,8") as StudioWish.Figures
        val made = figures(wish, wish.data!!)
        assertEquals(listOf("GROSS", "D4"), made.stage.map { cue(it).slot })
        val table = made.source.filterIsInstance<StudioBlock.Table>().single()
        assertEquals("Jahr", table.columns[0].title)
        // The chart carries where the numbers are from; the table under it does not repeat it.
        assertNull(table.caption)
        assertEquals("2019 bis 2021", chartOf(made).title)
        StudioTestSupport.page(made.document)
    }

    @Test fun aPresentationOfNumbersHasItsChartOnASlide() {
        val wish = StudioWishes.parse("Mach eine Präsentation mit einem Säulendiagramm: Q1 3, Q2 5, Q3 4, Q4 6") as StudioWish.Figures
        val made = figures(wish, wish.data!!)
        assertEquals(StudioTemplate.PRESENTATION, made.document.template)
        val page = StudioTestSupport.page(made.document)
        assertEquals(2, page.slides)
    }

    @Test fun whatTheOwnerTypedCannotBreakTheStage() {
        val made = figures(StudioWish.Figures(StudioChartAsk.COLUMN, true, null, "Probe]] [[TAFEL | x | y"),
            data("Wert]] [[D1 balken | X | Y=1 | ]]" to 1.0, "B|C;D=E" to 2.0, "Zeile\neins" to 3.0))
        made.stage.forEach { line -> cue(line) }
        assertEquals(listOf("GROSS", "D4"), made.stage.map { cue(it).slot })
    }

    @Test fun everyBoardAndCourseStaysWithinWhatTheDeckReads() {
        val headings = (1..12).map { StudioBlock.Heading("Abschnitt $it " + "mit einer sehr langen Überschrift ".repeat(3).trim()) }
        val outline = StudioCompose.outlineDirective("Ein Titel, der ebenfalls nicht gerade kurz ausfällt, wie man sieht", headings)!!
        val board = cue(outline)
        assertEquals("TAFEL", board.slot)
        assertEquals(8, JSONObject(board.wire).getJSONArray("lines").length())
        // 48 large values do not fit one line of the deck: they go to the board instead of being cut.
        val large = StudioChart(StudioChart.Kind.LINE, "Groß", (1..48).map { "P$it" }, listOf(StudioChart.Series("", (1..48).map { 123_456_789.12 + it })))
        assertEquals("TAFEL", cue(StudioCompose.chartDirective(large)).slot)
        val small = StudioChart(StudioChart.Kind.LINE, "Klein", (1..48).map { "P$it" }, listOf(StudioChart.Series("", (1..48).map { it.toDouble() })))
        val course = cue(StudioCompose.chartDirective(small))
        assertEquals("GROSS", course.slot)
        assertEquals(48, JSONObject(course.wire).getJSONArray("series").getJSONObject(0).getJSONArray("points").length())
    }

    // ── The last answer ────────────────────────────────────────────────────────────────────────────────────────

    private val answer = "# Die Eisenbahn\n\nDie erste öffentliche Eisenbahn fuhr mit Dampf. Sie veränderte Handel und Reisen.\n\n" +
        "# Heute\n\n- Schnellzüge verbinden die Städte\n- Güter fahren auf der Schiene"

    @Test fun theFirstHeadingOfAnAnswerIsItsTitle() {
        val made = StudioCompose.fromResult(reply(answer), StudioTemplate.REPORT, null)
        assertEquals("Die Eisenbahn", made.document.title)
        assertEquals("Antwort aus dem Gespräch mit Continuum", made.document.subtitle)
        assertFalse(made.source.any { it is StudioBlock.Heading && it.text == "Die Eisenbahn" })
        assertEquals(StudioBlock.Heading("Heute"), made.source[1])
        val board = cue(made.stage.single())
        assertEquals("TAFEL", board.slot)
        assertEquals("Die Eisenbahn", JSONObject(board.wire).getString("title"))
        assertEquals("Heute", JSONObject(board.wire).getJSONArray("lines").getJSONObject(0).getString("text"))
        StudioTestSupport.page(made.document)
        // The owner's title wins; the heading then stays in the text.
        val titled = StudioCompose.fromResult(reply(answer), StudioTemplate.PRESENTATION, "Verkehr")
        assertEquals("Verkehr", titled.document.title)
        assertEquals(StudioBlock.Heading("Die Eisenbahn"), titled.source.first())
        assertEquals(3, StudioTestSupport.page(titled.document).slides)
        // Another template from the same composition keeps its blocks.
        val again = StudioCompose.retemplate(made, StudioTemplate.PRESENTATION, null)
        assertEquals(StudioTemplate.PRESENTATION, again.document.template)
        assertEquals(made.document.title, again.document.title)
        assertEquals(made.source, again.source)
        // On a slide the words before the first heading are headed „Überblick“; the report prints them as they are.
        assertEquals(StudioBlock.Heading(StudioCompose.LEAD_HEADING), again.document.blocks.first())
        assertEquals(made.source, again.document.blocks.drop(1))
        assertEquals(3, StudioTestSupport.page(again.document).slides)
        assertFalse(made.document.blocks.contains(StudioBlock.Heading(StudioCompose.LEAD_HEADING)))
        assertFalse(titled.document.blocks.contains(StudioBlock.Heading(StudioCompose.LEAD_HEADING)))
    }

    @Test fun numbersAreTakenFromAnAnswerOnlyWhenItListsThem() {
        val lines = StudioCompose.dataOf(reply("So verteilt sich der Verbrauch:\n\n- Jänner: 3 kWh\n- Februar: 5 kWh\n- März: 4 kWh"))!!
        assertEquals(listOf("Jänner" to 3.0, "Februar" to 5.0, "März" to 4.0), lines.entries.map { it.label to it.value })
        assertEquals("kWh", lines.unit)
        val table = StudioCompose.dataOf(reply("Die Städte im Vergleich:\n\n| Stadt | Einwohner |\n|---|---|\n| Wien | 1,9 |\n| Graz | 0,3 |"))!!
        assertEquals(listOf("Wien" to 1.9, "Graz" to 0.3), table.entries.map { it.label to it.value })
        val inline = StudioCompose.dataOf(reply("Die Werte waren klar verteilt. Die Werte: Jänner 3, Februar 5, März 4"))!!
        assertEquals(3, inline.entries.size)
        val bold = StudioCompose.dataOf(reply("Ergebnis der Zählung:\n\n- **Wien:** 12\n- **Graz:** 7"))!!
        assertEquals(listOf("Wien" to 12.0, "Graz" to 7.0), bold.entries.map { it.label to it.value })
        // Running text, rough values and a scale at one value only are not guessed into a chart.
        assertNull(StudioCompose.dataOf(reply("Die erste Eisenbahn fuhr 1825 in England. Sie zog 38 Wagen mit Kohle und Menschen.")))
        assertNull(StudioCompose.dataOf(reply("Ungefähr so:\n\n- Wien: über 1,9\n- Graz: knapp 0,3 oder mehr")))
        assertNull(StudioCompose.dataOf(reply("Einwohner der Städte:\n\n- Wien: 2 Mio.\n- Graz: 300.000\n- Linz: 210.000")))
        assertNull(StudioCompose.dataOf(reply("Verbrauch im Winter:\n\n- Jänner: 3 kWh\n- Februar: 5")))
    }

    // ── The model's text ───────────────────────────────────────────────────────────────────────────────────────

    private val written = "Hier ist dein Bericht:\n\n# Anfänge\n\nDie ersten Bahnen fuhren mit Dampf. Sie zogen Wagen über Schienen " +
        "aus Eisen und veränderten das Reisen.\n\n# Ausbau\n\n- Netze wuchsen schnell\n- Städte rückten zusammen\n- Der Handel " +
        "wurde schneller und billiger\n\n[[D1 balken | Test | A=1; B=2 | ]]\n\nDie **Elektrifizierung** folgte später."

    @Test fun theModelsTextIsCleanedAndCutAtAnUnfinishedEnd() {
        val markup = StudioCompose.accept(written, complete = true)!!
        assertTrue(markup.startsWith("# Anfänge"))
        assertFalse(markup.contains("[["))
        assertFalse(markup.contains("**"))
        assertTrue(markup.endsWith("Die Elektrifizierung folgte später."))
        val cut = StudioCompose.accept("$written\n\nDer letzte Satz bricht mitten im", complete = false)!!
        assertFalse(cut.contains("bricht mitten"))
        assertTrue(cut.endsWith("Die Elektrifizierung folgte später."))
        assertNull(StudioCompose.accept("Gern!\n\nZu kurz.", complete = true))
        assertNull(StudioCompose.accept("", complete = true))
    }

    @Test fun theModelsTextBecomesADraftThatSaysSo() {
        val wish = StudioWish.Written(StudioTemplate.REPORT, "die Geschichte der Eisenbahn", null)
        val made = StudioCompose.written(wish, StudioCompose.accept(written, true)!!, day, complete = true)!!
        assertEquals("Geschichte der Eisenbahn", made.document.title)
        assertEquals("Entwurf, geschrieben vom Sprachmodell auf dem Gerät · vor der Verwendung prüfen", made.document.subtitle)
        assertEquals(listOf("Anfänge", "Ausbau"), made.source.filterIsInstance<StudioBlock.Heading>().map { it.text })
        assertEquals(3, made.source.filterIsInstance<StudioBlock.Bullets>().single().items.size)
        val board = JSONObject(cue(made.stage.single()).wire)
        assertEquals(2, board.getJSONArray("lines").length())
        assertTrue(StudioTestSupport.page(made.document).html.contains("Entwurf, geschrieben vom Sprachmodell"))
        val cut = StudioCompose.written(wish, StudioCompose.accept(written, false)!!, day, complete = false)!!
        assertTrue(cut.document.subtitle!!.endsWith(" · endet vorzeitig, weil die Länge begrenzt ist"))
        val slides = StudioCompose.written(wish.copy(template = StudioTemplate.PRESENTATION, title = "Bahn"), StudioCompose.accept(written, true)!!, day, true)!!
        assertEquals("Bahn", slides.document.title)
        assertEquals(3, StudioTestSupport.page(slides.document).slides)
    }

    @Test fun thePromptAsksForFormAndForbidsInventions() {
        val prompt = StudioCompose.prompt(StudioWish.Written(StudioTemplate.REPORT, "Vulkane", null, StudioLength.SHORT))
        assertTrue(prompt.contains("einen Bericht über: Vulkane"))
        assertTrue(prompt.contains("höchstens 180 Wörter"))
        assertTrue(prompt.contains("Erfinde keine Zahlen, Namen, Zitate, Daten oder Quellen"))
        val slides = StudioCompose.prompt(StudioWish.Written(StudioTemplate.PRESENTATION, "Vulkane", null))
        assertTrue(slides.contains("die Folien einer Präsentation"))
        assertTrue(slides.contains("„# Überschrift“"))
        assertTrue(slides.contains("höchstens 320 Wörter"))
    }

    // ── Slides ─────────────────────────────────────────────────────────────────────────────────────────────────

    /** The slides as the renderer counts them: each level-one heading or page break starts one. */
    private fun pages(blocks: List<StudioBlock>): List<List<StudioBlock>> {
        val pages = ArrayList<MutableList<StudioBlock>>()
        blocks.forEach { block ->
            when {
                block is StudioBlock.Heading && block.level == 1 -> pages += mutableListOf<StudioBlock>(block)
                block == StudioBlock.PageBreak -> pages += mutableListOf<StudioBlock>()
                else -> { if (pages.isEmpty()) pages += mutableListOf<StudioBlock>(); pages.last() += block }
            }
        }
        return pages.filter { it.isNotEmpty() }
    }

    private fun words(blocks: List<StudioBlock>): List<String> = blocks.flatMap { block ->
        when (block) {
            is StudioBlock.Paragraph -> listOf(block.text.plain)
            is StudioBlock.Bullets -> block.items.map { it.plain }
            else -> emptyList()
        }
    }.joinToString(" ").split(Regex("\\s+")).filter { it.isNotEmpty() }

    @Test fun slidesCarryEveryWordAndATableStandsAlone() {
        val blocks = listOf(
            StudioBlock.Heading("Anfänge"),
            StudioBlock.Paragraph(StudioText.of("Die Bahn verband Städte und Häfen miteinander. ".repeat(30).trim())),
            StudioBlock.Bullets((1..12).map { StudioText.of("Punkt $it mit etwas Text, damit er Platz braucht") }),
            StudioBlock.Chart(StudioChart(StudioChart.Kind.COLUMN, "Werte", listOf("A", "B"), listOf(StudioChart.Series("", listOf(1.0, 2.0))))),
            StudioBlock.Table(listOf(StudioBlock.Table.Column("Name"), StudioBlock.Table.Column("Wert", numeric = true)), listOf(listOf("A", "1"))),
            StudioBlock.Heading("Ausblick"),
            StudioBlock.Paragraph(StudioText.of("Kurz."))
        )
        val slides = StudioCompose.slides(blocks)
        assertEquals(words(blocks), words(slides))
        assertTrue(slides.contains(StudioBlock.Heading("Anfänge (Fortsetzung)")))
        val pages = pages(slides)
        pages.filter { page -> page.any { it is StudioBlock.Table } }.forEach { page ->
            assertTrue(page.none { it is StudioBlock.Paragraph || it is StudioBlock.Bullets || it is StudioBlock.Chart })
        }
        pages.forEach { page -> assertTrue(words(page).joinToString(" ").length <= StudioCompose.SLIDE_CHARS) }
        val page = StudioTestSupport.page(StudioDocument(StudioTemplate.PRESENTATION, "Probe", day, slides))
        assertEquals(pages.size + 1, page.slides)
        // A report keeps its blocks as they are.
        assertEquals(blocks, StudioCompose.shape(blocks, StudioTemplate.REPORT))
    }

    // ── For the work tools ─────────────────────────────────────────────────────────────────────────────────────

    @Test fun theDocumentAsTheResultTheWorkToolsTake() {
        val made = figures(StudioWish.Figures(StudioChartAsk.COLUMN, false, null, "Strom"), data("Jänner" to 3.0, "Februar" to 5.5, unit = "kWh"))
        val result = StudioCompose.deliverable(made, 42L)!!
        assertEquals(OwnerDeliverable.Kind.ASSISTANT_REPLY, result.kind)
        assertEquals("Strom", result.title)
        assertEquals(day, result.date)
        assertEquals(listOf("Jänner bis Februar (in kWh):\n- Jänner: 3,0\n- Februar: 5,5"), result.paragraphs)
        assertEquals("Gestaltet im Dokumentstudio von Continuum", result.note)
        assertEquals(42L, result.createdAtMillis)
        val both = figures(StudioWish.Figures(StudioChartAsk.COLUMN, true, null, "Strom"), data("Jänner" to 3.0, "Februar" to 5.5, unit = "kWh"))
        assertEquals(listOf("- Jänner: 3,0 kWh\n- Februar: 5,5 kWh"), StudioCompose.deliverable(both, 1L)!!.paragraphs)
        val draft = StudioCompose.written(StudioWish.Written(StudioTemplate.REPORT, "Bahn", null), StudioCompose.accept(written, true)!!, day, true)!!
        val text = StudioCompose.deliverable(draft, 1L)!!
        assertEquals("# Anfänge", text.paragraphs.first())
        assertTrue(text.paragraphs.contains("- Netze wuchsen schnell\n- Städte rückten zusammen\n- Der Handel wurde schneller und billiger"))
        assertEquals(draft.document.subtitle, text.note)
    }

    @Test fun thePrintJobsNameIsSafeForEveryFileSystem() {
        assertEquals("Umsatz 2026 Q1 18.12.2026", StudioCompose.jobName("Umsatz: 2026/Q1?", day))
        assertEquals("Continuum Dokument 18.12.2026", StudioCompose.jobName("???", day))
        assertTrue(StudioCompose.jobName("x".repeat(300), day).length <= 80)
        assertNotNull(StudioCompose.jobName("Bericht", day))
    }
}
