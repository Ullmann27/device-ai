package at.heinz.deviceai.documents.studio

import at.heinz.deviceai.documents.studio.StudioTestSupport.classes
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Document
import org.w3c.dom.Element

class StudioHtmlRendererTest {
    private val day = LocalDate.of(2026, 12, 18)

    private fun doc(vararg blocks: StudioBlock, template: StudioTemplate = StudioTemplate.REPORT, title: String = "Titel",
                    subtitle: String? = null, author: String? = null, reference: String? = null) =
        StudioDocument(template, title, day, blocks.toList(), subtitle, author, reference)

    private fun dom(document: StudioDocument): Document = StudioTestSupport.parse(StudioTestSupport.page(document).html)

    private fun png(): StudioImage = StudioImage(StudioImage.Format.PNG,
        byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A, 1, 2, 3, 4), "Ein Bild")

    private fun chart(kind: StudioChart.Kind = StudioChart.Kind.COLUMN, rows: Int = 2) = StudioBlock.Chart(StudioChart(kind, "Diagramm",
        listOf("A", "B"), List(rows) { StudioChart.Series("Reihe ${it + 1}", listOf(1.0, 2.0)) }))

    /** What must hold for every page whatever it was built from. */
    private fun assertSafe(html: String): Document {
        val dom = StudioTestSupport.parse(html)
        val all = StudioTestSupport.elements(dom)
        val allowed = setOf("html", "head", "meta", "title", "base", "style", "body", "header", "main", "section", "div", "p", "span",
            "h1", "h2", "h3", "h4", "ul", "ol", "li", "strong", "em", "a", "br", "blockquote", "footer", "figure", "figcaption",
            "table", "thead", "tbody", "tr", "th", "td", "img", "svg", "title", "line", "path", "circle", "rect", "text")
        // No event handler, no style attribute, nothing that could carry an address besides href and src.
        val attributeNames = setOf("class", "lang", "charset", "http-equiv", "content", "name", "href", "src", "alt", "xmlns", "viewBox",
            "role", "aria-label", "aria-hidden", "x", "y", "x1", "y1", "x2", "y2", "cx", "cy", "r", "rx", "width", "height", "d", "fill",
            "stroke", "stroke-width", "stroke-linejoin", "stroke-linecap", "text-anchor")
        all.forEach { element ->
            assertTrue("unexpected element <${element.tagName}>", element.tagName in allowed)
            val attributes = element.attributes
            for (index in 0 until attributes.length) {
                val name = attributes.item(index).nodeName
                val value = attributes.item(index).nodeValue
                assertTrue("unexpected attribute $name on <${element.tagName}>", name in attributeNames)
                // An address can only stand where the two checks below look at it.
                if (name == "href") assertTrue("href on <${element.tagName}>", element.tagName == "a" || element.tagName == "base")
                if (name == "src") assertEquals("src on <${element.tagName}>", "img", element.tagName)
                if (name == "content" && element.getAttribute("name") != "generator") assertEquals(StudioHtmlRenderer.CONTENT_SECURITY_POLICY, value)
            }
            when (element.tagName) {
                "img" -> assertTrue("picture source is not data:", Regex("data:image/(png|jpeg|webp);base64,[A-Za-z0-9+/]+={0,2}").matches(element.getAttribute("src")))
                "a" -> assertTrue("link " + element.getAttribute("href"), Regex("(?i)(https?://|mailto:)[\\x21-\\x7E]+").matches(element.getAttribute("href")))
                "style" -> assertEquals("style only in the head", "head", (element.parentNode as Element).tagName)
                "base" -> assertTrue(element.getAttribute("href").startsWith("file:///"))
            }
        }
        val policy = all.filter { it.tagName == "meta" && it.getAttribute("http-equiv") == "Content-Security-Policy" }
        assertEquals(1, policy.size)
        assertEquals("default-src 'none'; style-src 'unsafe-inline'; img-src data:; font-src file: data:", policy[0].getAttribute("content"))
        // The policy is the first thing in the head after the charset, before any text of the document.
        val head = all.first { it.tagName == "head" }
        val headChildren = StudioTestSupport.elements(head).filter { it.parentNode == head }
        assertEquals(listOf("meta", "meta"), headChildren.take(2).map { it.tagName })
        assertEquals("utf-8", headChildren[0].getAttribute("charset"))
        assertEquals(policy[0], headChildren[1])
        assertTrue(html.startsWith("<!DOCTYPE html>\n<html lang=\"de\">"))
        listOf("<script", "<iframe", "<object", "<embed", "<link", "<form", "<!--", "<![CDATA[", "<?").forEach {
            assertFalse("$it in page", html.contains(it, ignoreCase = true))
        }
        // No entity but the five of XML: nothing in the page depends on a DTD.
        assertTrue(Regex("&(?!(amp|lt|gt|quot|#39);)").find(html) == null)
        return dom
    }

    // ── Every template ───────────────────────────────────────────────────────────────────────────────────────────

    @Test fun everySampleRendersToASafeWellFormedPage() {
        StudioSamples.all.forEach { sample ->
            val page = StudioTestSupport.page(sample)
            assertEquals("${sample.template}: nothing was printed differently", emptyList<String>(), page.notes)
            val dom = assertSafe(page.html)
            val body = StudioTestSupport.byTag(dom, "body").single()
            assertEquals(setOf("st", "st-" + sample.template.id), body.classes())
            assertEquals(StudioMarkup.clean(sample.title), StudioTestSupport.byTag(dom, "title").first().textContent)
            assertEquals("no base address inside the app", 0, StudioTestSupport.byTag(dom, "base").size)
        }
    }

    @Test fun theSamePageComesOutByteForByte() {
        StudioSamples.all.forEach { sample ->
            assertEquals(StudioTestSupport.page(sample).html, StudioTestSupport.page(sample).html)
        }
        assertNotEquals(StudioTestSupport.page(StudioSamples.report).html, StudioTestSupport.page(StudioSamples.report.copy(title = "Anderer Titel")).html)
    }

    @Test fun theSheetsOfTheTemplateAreInlineAndInOrder() {
        StudioTemplate.entries.forEach { template ->
            val styles = StudioTestSupport.styles(template)
            val html = StudioTestSupport.page(doc(StudioBlock.Paragraph("x"), template = template)).html
            val base = html.indexOf(styles.base)
            val own = html.indexOf(styles.template)
            val footer = html.indexOf("@page { @bottom-left { content: \"Titel\"; } }")
            assertTrue("$template: base sheet, then template sheet, then the document's footer line", base in 0 until own && own < footer)
        }
    }

    @Test fun stylesAreReadFromTheAssetDirectoryOfTheTemplate() {
        val asked = ArrayList<String>()
        val styles = StudioStyles.load(StudioTemplate.LEGAL_BRIEF) { path -> asked += path; "/* $path */" }
        assertEquals(listOf("continuum-documents/studio-base.css", "continuum-documents/studio-legal.css"), asked)
        assertEquals("/* continuum-documents/studio-base.css */", styles.base)
        assertEquals("/* continuum-documents/studio-legal.css */", styles.template)
        assertEquals("file:///android_asset/continuum-documents/", StudioHtmlRenderer.ANDROID_BASE)
    }

    // ── Refusals ─────────────────────────────────────────────────────────────────────────────────────────────────

    @Test fun aDocumentThatBreaksItsRulesIsRefusedWithTheReasons() {
        val render = StudioHtmlRenderer.render(doc(StudioBlock.Heading("x", 7), StudioBlock.Paragraph("p".repeat(StudioRules.MAX_TEXT + 1))),
            StudioTestSupport.styles(StudioTemplate.REPORT))
        assertTrue(render is StudioRender.Refused)
        assertEquals(listOf("Baustein 1 (Überschrift): Die Gliederungsebene 7 gibt es nicht (1 bis 3).",
            "Baustein 2 (Absatz): Der Absatz ist mit 20001 Zeichen länger als erlaubt (20000)."),
            (render as StudioRender.Refused).problems.map { it.toString() })
    }

    @Test fun aStyleSheetWithMarkupIsNotAccepted() {
        val good = StudioTestSupport.styles(StudioTemplate.REPORT)
        listOf("</style><script>alert(1)</script>", "a { color: red } <", "p::after { content: \"&\" }").forEach { bad ->
            assertThrows(IllegalArgumentException::class.java) { StudioHtmlRenderer.render(doc(StudioBlock.Paragraph("x")), StudioStyles(bad, good.template)) }
            assertThrows(IllegalArgumentException::class.java) { StudioHtmlRenderer.render(doc(StudioBlock.Paragraph("x")), StudioStyles(good.base, bad)) }
        }
    }

    @Test fun theBaseAddressMustBeAPlainFileDirectory() {
        val styles = StudioTestSupport.styles(StudioTemplate.REPORT)
        val document = doc(StudioBlock.Paragraph("x"))
        listOf("https://example.org/", "javascript:alert(1)/", "file:///tmp/x", "file:///tmp/a b/", "file:///tmp/\"/", "file://host/x/",
            "file:///tmp/<x>/", "", "file:///" + "a".repeat(401) + "/").forEach { base ->
            assertThrows(base, IllegalArgumentException::class.java) { StudioHtmlRenderer.render(document, styles, base) }
        }
        val page = StudioHtmlRenderer.render(document, styles, "file:///tmp/proben/continuum-documents/") as StudioRender.Page
        val base = StudioTestSupport.byTag(assertSafe(page.html), "base").single()
        assertEquals("file:///tmp/proben/continuum-documents/", base.getAttribute("href"))
    }

    // ── Hostile content ──────────────────────────────────────────────────────────────────────────────────────────

    @Test fun hostileTextInEveryFieldStaysText() {
        StudioTestSupport.HOSTILE.forEach { hostile ->
            if (StudioMarkup.clean(hostile).isEmpty()) return@forEach
            val short = hostile.take(StudioRules.MAX_FIGURE_VALUE)
            val everywhere = listOf(
                StudioBlock.Heading(hostile, 1), StudioBlock.Heading(hostile, 2), StudioBlock.Heading(hostile, 3),
                StudioBlock.Paragraph(StudioText(listOf(StudioText.Run(hostile), StudioText.Run(hostile, StudioText.Emphasis.STRONG, hostile),
                    StudioText.Run(hostile, StudioText.Emphasis.ITALIC, "https://example.org/?q=<script>")))),
                StudioBlock.Bullets(listOf(StudioText.of(hostile)), StudioBlock.Bullets.Marker.NUMBER),
                StudioBlock.Table(listOf(StudioBlock.Table.Column(hostile), StudioBlock.Table.Column(hostile, true)), listOf(listOf(hostile, hostile)), hostile),
                StudioBlock.Chart(StudioChart(StudioChart.Kind.COLUMN, hostile.take(80), listOf(hostile.take(80), "B"),
                    listOf(StudioChart.Series(hostile.take(80), listOf(1.0, 2.0)), StudioChart.Series("Zwei", listOf(2.0, 1.0))), hostile.take(12), hostile)),
                StudioBlock.Chart(StudioChart(StudioChart.Kind.SHARE, hostile.take(80), listOf(hostile.take(80), "B"),
                    listOf(StudioChart.Series("", listOf(1.0, 2.0))), hostile.take(12))),
                StudioBlock.Image(StudioImage(StudioImage.Format.PNG, png().bytes, hostile), hostile),
                StudioBlock.Image(StudioImage(StudioImage.Format.PNG, png().bytes, hostile), hostile, wide = false),
                StudioBlock.Quote(hostile, hostile),
                StudioBlock.KeyFigures(listOf(StudioBlock.KeyFigures.Figure(short, hostile, hostile))),
                StudioBlock.Sources(listOf(StudioBlock.Sources.Entry(hostile, hostile, hostile)), hostile))
            val submission = listOf(StudioBlock.LegalRequests(hostile, listOf(StudioText.of(hostile)), hostile),
                StudioBlock.LegalEnclosures(listOf(StudioBlock.LegalEnclosures.Enclosure(short, hostile, true)), hostile),
                StudioBlock.LegalSignature(hostile, hostile, hostile))
            val caption = StudioBlock.LegalCaption(hostile, listOf(StudioBlock.LegalCaption.Party(hostile, hostile, hostile, hostile, hostile, hostile)),
                hostile, hostile, hostile, hostile)
            StudioTemplate.entries.forEach { template ->
                val blocks = if (template == StudioTemplate.LEGAL_BRIEF) listOf(caption) + everywhere + submission else everywhere
                val document = StudioDocument(template, hostile.take(StudioRules.MAX_TITLE), day, blocks, hostile, hostile, hostile)
                assertEquals(emptyList<StudioProblem>(), StudioRules.problems(document))
                val page = StudioTestSupport.page(document)
                val dom = assertSafe(page.html)
                // The cleaned text arrives as text – once per place it was put.
                val cleaned = StudioMarkup.clean(hostile)
                assertEquals("$template heading", cleaned, StudioTestSupport.byClass(dom, "st-h2").first().textContent)
                assertEquals("$template title", cleaned, StudioTestSupport.byTag(dom, "title").first().textContent)
                assertEquals("$template picture description", cleaned, StudioTestSupport.byTag(dom, "img").first().getAttribute("alt"))
                // A cell keeps its line breaks as break elements, which carry no text of their own.
                assertEquals("$template table cell", StudioMarkup.clean(hostile, keepLineBreaks = true).replace("\n", ""),
                    StudioTestSupport.byTag(dom, "td").first().textContent)
                assertEquals("$template: no hostile address became a link", 0, StudioTestSupport.byTag(dom, "a").size)
                assertTrue("$template: every refused address is noted", page.notes.isNotEmpty())
            }
        }
    }

    @Test fun theFooterLineCannotLeaveItsCssString() {
        StudioTestSupport.HOSTILE.forEach { hostile ->
            if (StudioMarkup.clean(hostile).isEmpty()) return@forEach
            val html = StudioTestSupport.page(doc(StudioBlock.Paragraph("x"), title = hostile.take(StudioRules.MAX_TITLE), reference = hostile)).html
            val dom = assertSafe(html)
            val styles = StudioTestSupport.byTag(dom, "style")
            assertEquals(2, styles.size)
            val footer = styles[1].textContent.trim()
            val match = Regex("@page \\{ @bottom-left \\{ content: \"([\\p{L}\\p{N} ]|\\\\[0-9A-F]{1,6} )*\"; \\} \\}").matchEntire(footer)
            assertTrue("footer rule is not of the fixed shape: $footer", match != null)
            val content = footer.substringAfter("content: \"").substringBeforeLast("\"; } }")
            val cleaned = StudioMarkup.clean(hostile)
            val title = StudioMarkup.clean(hostile.take(StudioRules.MAX_TITLE)).let { if (it.length > 90) it.take(89).trimEnd() + "…" else it }
            assertEquals("$title · $cleaned", StudioTestSupport.cssUnescape(content))
        }
    }

    @Test fun aLongTitleIsShortenedInTheFooterOnly() {
        val title = "Ein sehr langer Titel ".repeat(9).trim()
        val html = StudioTestSupport.page(doc(StudioBlock.Paragraph("x"), title = title)).html
        val content = html.substringAfter("@page { @bottom-left { content: \"").substringBefore("\"; } }")
        val footer = StudioTestSupport.cssUnescape(content)
        assertTrue(footer.endsWith("…") && footer.length <= 90)
        assertTrue(title.startsWith(footer.dropLast(1)))
        assertEquals(title, StudioTestSupport.byClass(StudioTestSupport.parse(html), "st-title").single().textContent)
    }

    @Test fun onlyWebAndMailAddressesBecomeLinksAndARefusalIsNoted() {
        val text = StudioText(listOf(
            StudioText.Run("gut", link = "https://example.org/a?b=c&d=e"), StudioText.Run(" "),
            StudioText.Run("Post", link = "mailto:max.mustermann@example.org"), StudioText.Run(" "),
            StudioText.Run("böse", link = "javascript:alert(1)"), StudioText.Run(" "),
            StudioText.Run("Datei", link = "file:///data/data/at.heinz.deviceai/databases/x.db"), StudioText.Run(" "),
            StudioText.Run("Inhalt", link = "content://sms/inbox")))
        val page = StudioTestSupport.page(doc(StudioBlock.Paragraph(text),
            StudioBlock.Sources(listOf(StudioBlock.Sources.Entry("A", "B", "https://example.org/quelle"), StudioBlock.Sources.Entry("C", "D", "intent://x#Intent;end")))))
        val dom = assertSafe(page.html)
        assertEquals(listOf("https://example.org/a?b=c&d=e", "mailto:max.mustermann@example.org", "https://example.org/quelle"),
            StudioTestSupport.byTag(dom, "a").map { it.getAttribute("href") })
        // The words stay, the refused source address is printed as plain text, and each refusal is noted once.
        assertEquals("gut Post böse Datei Inhalt", StudioTestSupport.byClass(dom, "st-p").single().textContent)
        assertEquals("intent://x#Intent;end", StudioTestSupport.byTag(dom, "span").single { "st-source-link" in it.classes() }.textContent)
        assertEquals(4, page.notes.size)
        assertTrue(page.notes.all { it.startsWith("Ein Verweis wurde als Text gedruckt, weil nur http-, https- und mailto-Adressen verlinkt werden: ") })
        assertTrue(page.notes[0].endsWith("javascript:alert(1)"))
    }

    @Test fun aNoteAboutARefusedLinkIsBoundedAndNotRepeated() {
        val long = "javascript:" + "a".repeat(1_500)
        val runs = List(50) { StudioText.Run("x", link = long) }
        val page = StudioTestSupport.page(doc(StudioBlock.Paragraph(StudioText(runs))))
        assertEquals(1, page.notes.size)
        assertTrue(page.notes[0].length < 200)
    }

    // ── Text and blocks ──────────────────────────────────────────────────────────────────────────────────────────

    @Test fun runningTextKeepsItsBlanksEmphasisAndLineBreaks() {
        val text = StudioText(listOf(StudioText.Run("Das ist "), StudioText.Run("wichtig", StudioText.Emphasis.STRONG), StudioText.Run(" und "),
            StudioText.Run("schräg", StudioText.Emphasis.ITALIC), StudioText.Run(".\nNeue Zeile.")))
        val html = StudioTestSupport.page(doc(StudioBlock.Paragraph(text))).html
        assertTrue(html.contains("<p class=\"st-p\">Das ist <strong>wichtig</strong> und <em>schräg</em>.<br/>Neue Zeile.</p>"))
    }

    @Test fun headingsListsQuotesAndFiguresAreMarkedUpForTheSheet() {
        val dom = dom(doc(
            StudioBlock.Heading("Eins", 1), StudioBlock.Heading("Zwei", 2), StudioBlock.Heading("Drei", 3),
            StudioBlock.Bullets(listOf(StudioText.of("a"), StudioText.of("b"))),
            StudioBlock.Bullets(listOf(StudioText.of("c")), StudioBlock.Bullets.Marker.NUMBER),
            StudioBlock.Bullets(listOf(StudioText.of("1. d")), StudioBlock.Bullets.Marker.NONE),
            StudioBlock.Quote("Zeile eins\nZeile zwei", "Quelle"), StudioBlock.Quote("ohne Quelle", " "),
            StudioBlock.KeyFigures(listOf(StudioBlock.KeyFigures.Figure("12 %", "Anteil", "Anmerkung"), StudioBlock.KeyFigures.Figure("3", "Stück"))),
            StudioBlock.PageBreak))
        assertEquals(listOf("h2:Eins", "h3:Zwei", "h4:Drei"), listOf("st-h1", "st-h2", "st-h3").map { name -> StudioTestSupport.byClass(dom, name).single().let { it.tagName + ":" + it.textContent } })
        assertEquals("the only h1 is the document title", listOf("Titel"), StudioTestSupport.byTag(dom, "h1").map { it.textContent })
        val lists = StudioTestSupport.byClass(dom, "st-list")
        assertEquals(listOf("ul", "ol", "ul"), lists.map { it.tagName })
        assertEquals(listOf(setOf("st-list"), setOf("st-list", "st-list-numbered"), setOf("st-list", "st-list-plain")), lists.map { it.classes() })
        assertEquals(listOf("a", "b", "c", "1. d"), StudioTestSupport.byTag(dom, "li").map { it.textContent })
        val quotes = StudioTestSupport.byTag(dom, "blockquote")
        assertEquals(1, StudioTestSupport.elements(quotes[0]).count { it.tagName == "br" })
        assertEquals("Quelle", StudioTestSupport.elements(quotes[0]).single { it.tagName == "footer" }.textContent)
        assertEquals(0, StudioTestSupport.elements(quotes[1]).count { it.tagName == "footer" })
        val figures = StudioTestSupport.byClass(dom, "st-figures").single()
        assertTrue("st-figures-2" in figures.classes())
        assertEquals(listOf("12 %", "3"), StudioTestSupport.byClass(dom, "st-figure-value").map { it.textContent })
        assertEquals(listOf("Anmerkung"), StudioTestSupport.byClass(dom, "st-figure-note").map { it.textContent })
        assertEquals(1, StudioTestSupport.byClass(dom, "st-break").size)
    }

    @Test fun aTableHasAHeaderRowNumericColumnsAndKeepsLineBreaksInCells() {
        val dom = dom(doc(StudioBlock.Table(listOf(StudioBlock.Table.Column("Was"), StudioBlock.Table.Column("Wert", numeric = true)),
            listOf(listOf("erste\nZeile", "1,5"), listOf("zweite", "20")), "Unterschrift")))
        val table = StudioTestSupport.byTag(dom, "table").single()
        assertEquals(listOf("thead", "tbody"), StudioTestSupport.elements(table).filter { it.parentNode == table }.map { it.tagName })
        val heads = StudioTestSupport.byTag(dom, "th")
        assertEquals(listOf("Was", "Wert"), heads.map { it.textContent })
        assertEquals(listOf("", "st-num"), heads.map { it.getAttribute("class") })
        val cells = StudioTestSupport.byTag(dom, "td")
        assertEquals(listOf("", "st-num", "", "st-num"), cells.map { it.getAttribute("class") })
        assertEquals(1, StudioTestSupport.elements(cells[0]).count { it.tagName == "br" })
        assertEquals("Unterschrift", StudioTestSupport.byTag(dom, "figcaption").single().textContent)
    }

    @Test fun aChartIsAFigureWithTitleDrawingLegendAndNote() {
        val block = StudioBlock.Chart(StudioChart(StudioChart.Kind.LINE, "Verlauf", listOf("A", "B", "C"),
            listOf(StudioChart.Series("Erste", listOf(1.0, 2.0, 3.0)), StudioChart.Series("Zweite", listOf(3.0, 2.0, 1.0))), "t", "Quelle: Muster"))
        val dom = dom(doc(block))
        val figure = StudioTestSupport.byClass(dom, "st-chart").single()
        assertEquals(setOf("st-chart", "st-chart-line"), figure.classes())
        val drawing = StudioTestSupport.byClass(dom, "st-chart-svg").single()
        assertEquals("0 0 720 330", drawing.getAttribute("viewBox"))
        val legend = StudioTestSupport.byClass(dom, "st-legend").single()
        assertEquals(listOf("Erste", "Zweite"), StudioTestSupport.elements(legend).filter { it.tagName == "span" }.map { it.textContent })
        // The unit stands once beside the title, set apart from it.
        assertEquals("in t", StudioTestSupport.byClass(dom, "st-chart-unit").single().textContent)
        assertEquals("Verlauf in t", StudioTestSupport.byClass(dom, "st-chart-title").single().textContent)
        assertEquals(StudioChartSvg.SERIES.take(2), StudioTestSupport.elements(legend).filter { it.tagName == "rect" }.map { it.getAttribute("fill") })
        assertEquals("Quelle: Muster", StudioTestSupport.byClass(dom, "st-chart-note").single().textContent)
        // One row needs no legend, and a chart without a unit names none.
        val single = dom(doc(chart(rows = 1)))
        assertEquals(0, StudioTestSupport.byClass(single, "st-legend").size)
        assertEquals(0, StudioTestSupport.byClass(single, "st-chart-unit").size)
        assertEquals("Diagramm", StudioTestSupport.byClass(single, "st-chart-title").single().textContent)
        // The parts of a whole are named with amount and share in the legend; their unit stands there.
        val share = dom(doc(StudioBlock.Chart(StudioChart(StudioChart.Kind.SHARE, "Kosten", listOf("Miete", "Rest"),
            listOf(StudioChart.Series("", listOf(750.0, 250.0))), "€"))))
        assertEquals(0, StudioTestSupport.byClass(share, "st-chart-unit").size)
        assertEquals(listOf("750\u00A0€ · 75\u00A0%", "250\u00A0€ · 25\u00A0%"), StudioTestSupport.byClass(share, "st-legend-value").map { it.textContent })
    }

    @Test fun picturesAreEmbeddedAndHalfWidthNeighboursShareARow() {
        val wide = StudioBlock.Image(png(), "breit")
        val half = StudioBlock.Image(png(), "halb", wide = false)
        val dom = dom(doc(wide, half, half, half, StudioBlock.Paragraph("dazwischen"), half, wide))
        val rows = StudioTestSupport.byClass(dom, "st-image-row")
        assertEquals(listOf(3, 1), rows.map { row -> StudioTestSupport.elements(row).count { it.tagName == "img" } })
        assertEquals(6, StudioTestSupport.byTag(dom, "img").size)
        assertEquals(4, StudioTestSupport.byClass(dom, "st-image-half").size)
        assertTrue(StudioTestSupport.byTag(dom, "img").all { it.getAttribute("src") == "data:image/png;base64,iVBORw0KGgoBAgME" && it.getAttribute("alt") == "Ein Bild" })
        assertEquals(listOf("breit", "halb", "halb", "halb", "halb", "breit"), StudioTestSupport.byTag(dom, "figcaption").map { it.textContent })
    }

    @Test fun sourcesListOutletTitleAndAddress() {
        val dom = dom(doc(StudioBlock.Sources(listOf(StudioBlock.Sources.Entry("Musterblatt", "Eine Schlagzeile", "https://example.org/1"),
            StudioBlock.Sources.Entry("Archiv", "Ohne Adresse"), StudioBlock.Sources.Entry("Leer", "Leere Adresse", "  ")), "Fundstellen")))
        val section = StudioTestSupport.byClass(dom, "st-sources").single()
        assertEquals("Fundstellen", StudioTestSupport.elements(section).first { it.tagName == "h2" }.textContent)
        assertEquals(listOf("Musterblatt", "Archiv", "Leer"), StudioTestSupport.byClass(dom, "st-source-label").map { it.textContent })
        assertEquals(listOf("Eine Schlagzeile", "Ohne Adresse", "Leere Adresse"), StudioTestSupport.byClass(dom, "st-source-title").map { it.textContent })
        assertEquals(listOf("https://example.org/1"), StudioTestSupport.byClass(dom, "st-source-link").map { it.textContent })
    }

    @Test fun theCoverNamesTemplateTitleAuthorDateAndReference() {
        val dom = dom(doc(StudioBlock.Paragraph("x"), subtitle = "Untertitel", author = "Verfasser", reference = "Zl. 7"))
        assertEquals("Bericht", StudioTestSupport.byClass(dom, "st-kicker").single().textContent)
        assertEquals("Untertitel", StudioTestSupport.byClass(dom, "st-subtitle").single().textContent)
        val meta = StudioTestSupport.byClass(dom, "st-meta").single()
        assertEquals(listOf("Verfasser", "18. Dezember 2026", "Zl. 7"), StudioTestSupport.elements(meta).map { it.textContent })
        val bare = dom(doc(StudioBlock.Paragraph("x"), subtitle = " ", author = "\u200B"))
        assertEquals(0, StudioTestSupport.byClass(bare, "st-subtitle").size)
        assertEquals(listOf("18. Dezember 2026"), StudioTestSupport.elements(StudioTestSupport.byClass(bare, "st-meta").single()).map { it.textContent })
    }

    @Test fun datesAreWrittenOutTheAustrianWay() {
        assertEquals("1. Jänner 2027", StudioHtmlRenderer.longDate(LocalDate.of(2027, 1, 1)))
        assertEquals("29. Februar 2028", StudioHtmlRenderer.longDate(LocalDate.of(2028, 2, 29)))
        assertEquals("31. März 2026", StudioHtmlRenderer.longDate(LocalDate.of(2026, 3, 31)))
        assertEquals("18. Dezember 2026", StudioHtmlRenderer.longDate(day))
    }

    // ── Presentation ─────────────────────────────────────────────────────────────────────────────────────────────

    @Test fun everyFirstLevelHeadingStartsASlideAfterTheTitleSlide() {
        val dom = dom(doc(StudioBlock.Paragraph("Vorspann"),
            StudioBlock.Heading("Eins"), StudioBlock.Paragraph("a"), StudioBlock.Heading("Unterpunkt", 2), StudioBlock.Paragraph("b"),
            StudioBlock.Heading("Zwei"),
            StudioBlock.PageBreak, StudioBlock.Paragraph("ohne Überschrift"),
            StudioBlock.PageBreak, StudioBlock.Heading("Drei"), StudioBlock.Paragraph("c"),
            template = StudioTemplate.PRESENTATION, subtitle = "Untertitel"))
        val title = StudioTestSupport.byClass(dom, "st-slide-title").single()
        assertEquals("header", title.tagName)
        assertEquals("Titel", StudioTestSupport.elements(title).single { it.tagName == "h1" }.textContent)
        val slides = StudioTestSupport.byTag(dom, "section").filter { "st-slide" in it.classes() }
        // The empty slide between the second page break and „Drei“ is not printed.
        assertEquals(5, slides.size)
        assertEquals(listOf(null, "Eins", "Zwei", null, "Drei"), slides.map { slide -> StudioTestSupport.elements(slide).firstOrNull { "st-slide-heading" in it.classes() }?.textContent })
        assertEquals(listOf("Vorspann", "aUnterpunktb", "", "ohne Überschrift", "c"), slides.map { slide -> StudioTestSupport.elements(slide).single { "st-slide-body" in it.classes() }.textContent.replace("\n", "") })
        assertEquals("a second-level heading stays inside its slide", 1, StudioTestSupport.byClass(dom, "st-h2").size)
        // Slides of words alone are marked for the larger type; a slide with nothing but its heading is not.
        assertEquals(listOf(true, false, false, true, true), slides.map { "st-slide-text" in it.classes() })
    }

    @Test fun aPresentationSaysHowManySlidesItHas() {
        val three = StudioTestSupport.page(doc(StudioBlock.Heading("Eins"), StudioBlock.Paragraph("a"), StudioBlock.Heading("Zwei"), StudioBlock.PageBreak,
            StudioBlock.PageBreak, template = StudioTemplate.PRESENTATION))
        // Title slide and two slides; the page breaks without content print nothing. A PDF with more pages has a slide that ran over.
        assertEquals(3, three.slides)
        assertEquals(3, StudioTestSupport.byClass(StudioTestSupport.parse(three.html), "st-slide").size)
        assertEquals(1 + StudioSamples.presentation.blocks.count { it is StudioBlock.Heading && it.level == 1 }, StudioTestSupport.page(StudioSamples.presentation).slides)
        StudioTemplate.entries.filter { it != StudioTemplate.PRESENTATION }.forEach { template ->
            assertEquals(null, StudioTestSupport.page(doc(StudioBlock.Paragraph("x"), template = template)).slides)
        }
    }

    @Test fun textAndExactlyOneFigureStandSideBySide() {
        fun slide(vararg content: StudioBlock): Element {
            val dom = dom(doc(StudioBlock.Heading("Folie"), *content, template = StudioTemplate.PRESENTATION))
            return StudioTestSupport.byTag(dom, "section").single()
        }
        val split = slide(StudioBlock.Paragraph("Text"), chart(), StudioBlock.Bullets(listOf(StudioText.of("Punkt"))))
        assertTrue("st-slide-split" in split.classes())
        val text = StudioTestSupport.elements(split).single { "st-split-text" in it.classes() }
        val figure = StudioTestSupport.elements(split).single { "st-split-figure" in it.classes() }
        assertEquals("TextPunkt", text.textContent.replace("\n", ""))
        // Beside text the chart is drawn in its compact form.
        assertEquals("0 0 520 310", StudioTestSupport.elements(figure).single { "st-chart-svg" in it.classes() }.getAttribute("viewBox"))
        assertTrue("st-slide-split" in slide(StudioBlock.Quote("Zitat"), StudioBlock.Image(png(), "Bild")).classes())

        listOf(slide(chart()), slide(StudioBlock.Paragraph("Text"), chart(), chart()), slide(StudioBlock.Paragraph("Text")),
            slide(StudioBlock.Paragraph("Text"), chart(), StudioBlock.Table(listOf(StudioBlock.Table.Column("A")), listOf(listOf("1"))))).forEach { whole ->
            assertFalse("st-slide-split" in whole.classes())
            assertEquals(1, StudioTestSupport.elements(whole).count { "st-slide-body" in it.classes() })
        }
        // Alone on a slide a chart is drawn flat and wide, so that title, legend and note fit on the slide with it.
        assertEquals("0 0 900 280", StudioTestSupport.elements(slide(chart())).single { "st-chart-svg" in it.classes() }.getAttribute("viewBox"))
    }

    // ── Project folder ───────────────────────────────────────────────────────────────────────────────────────────

    @Test fun aPictureThatOpensAProjectFolderBecomesItsCover() {
        val dom = dom(doc(StudioBlock.Image(png(), "Titelbild"), StudioBlock.Paragraph("Text"), StudioBlock.Image(png(), "im Text"), template = StudioTemplate.PROJECT_FOLDER))
        val cover = StudioTestSupport.byClass(dom, "st-cover-page").single()
        assertEquals(1, StudioTestSupport.elements(cover).count { it.tagName == "img" })
        assertEquals("Titelbild", StudioTestSupport.byClass(dom, "st-cover-caption").single().textContent)
        val body = StudioTestSupport.byClass(dom, "st-body").single()
        assertEquals("the cover picture is not printed twice", 1, StudioTestSupport.elements(body).count { it.tagName == "img" })
        val plain = dom(doc(StudioBlock.Paragraph("Text"), StudioBlock.Image(png(), "später"), template = StudioTemplate.PROJECT_FOLDER))
        assertEquals(0, StudioTestSupport.byClass(plain, "st-cover-picture").size)
        assertEquals(1, StudioTestSupport.byClass(plain, "st-cover-page").size)
    }

    // ── Legal brief ──────────────────────────────────────────────────────────────────────────────────────────────

    @Test fun theHeadOfASubmissionLeavesTheRoomTheCourtNeeds() {
        val dom = dom(StudioSamples.legal)
        val head = StudioTestSupport.byClass(dom, "st-legal-head").single()
        val parts = StudioTestSupport.elements(head).filter { it.parentNode == head }.map { it.classes().first() }
        // § 58 Abs. 5 Geo: room above, court and case at the top, room for a short order below.
        assertEquals(listOf("st-legal-office", "st-legal-court", "st-legal-parties", "st-legal-subject", "st-legal-title", "st-legal-filing", "st-legal-order"), parts)
        assertEquals("", StudioTestSupport.byClass(dom, "st-legal-office").single().textContent)
        assertEquals("", StudioTestSupport.byClass(dom, "st-legal-order").single().textContent)
        assertEquals(3, StudioTestSupport.elements(StudioTestSupport.byClass(dom, "st-legal-court").single()).count { it.tagName == "br" })
        assertEquals(listOf("Klagende Partei", "Beklagte Partei"), StudioTestSupport.byClass(dom, "st-legal-role").map { it.textContent })
        assertEquals(listOf("Max Mustermann", "Musterbau Gesellschaft m.b.H."), StudioTestSupport.byClass(dom, "st-legal-name").map { it.textContent })
        assertEquals("Angestellter, geb. 1. Jänner 1980", StudioTestSupport.byClass(dom, "st-legal-detail").first().textContent)
        assertTrue(StudioTestSupport.byClass(dom, "st-legal-representative").single().textContent.startsWith("vertreten durch Dr. Erika Musterfrau"))
        assertEquals("wegen EUR 4.850,00 samt Anhang (Werklohn, Mängelbehebung)", StudioTestSupport.byClass(dom, "st-legal-subject").single().textContent)
        assertEquals("Klage", StudioTestSupport.byClass(dom, "st-legal-title").single().textContent)
        assertEquals("the caption replaces the cover", 0, StudioTestSupport.byClass(dom, "st-cover").size)
        assertEquals(emptyList<StudioLegalCheck.Finding>(), StudioLegalCheck.findings(StudioSamples.legal))
    }

    @Test fun requestsEnclosuresAndTheSignaturePlaceArePrintedAsHandedIn() {
        val dom = dom(StudioSamples.legal)
        val requests = StudioTestSupport.byClass(dom, "st-legal-requests").single()
        assertEquals("IV. Urteilsbegehren", StudioTestSupport.elements(requests).first { it.tagName == "h2" }.textContent)
        assertEquals(2, StudioTestSupport.elements(requests).count { it.tagName == "li" })
        val enclosures = StudioTestSupport.byClass(dom, "st-legal-enclosures").single()
        assertEquals(listOf("./A", "./B", "./C"), StudioTestSupport.byClass(dom, "st-legal-mark").map { it.textContent })
        assertEquals(listOf("in Abschrift", "in Abschrift", "in Abschrift"), StudioTestSupport.byClass(dom, "st-legal-kind").map { it.textContent })
        assertEquals("3 Beilagen in Abschrift", StudioTestSupport.elements(enclosures).single { "st-legal-count" in it.classes() }.textContent)
        val signature = StudioTestSupport.byClass(dom, "st-legal-signature").single()
        assertEquals("Musterstadt, am 18. Dezember 2026", StudioTestSupport.elements(signature).first().textContent)
        assertEquals("", StudioTestSupport.byClass(dom, "st-legal-line").single().textContent)
        assertEquals("Max Mustermann", StudioTestSupport.byClass(dom, "st-legal-signer").single().textContent)
        assertEquals("Klagende Partei", StudioTestSupport.byClass(dom, "st-legal-signer-role").single().textContent)
    }

    @Test fun aShortListOfEnclosuresStaysOnOnePageAndALongOneMayBreak() {
        fun classes(rows: Int): Set<String> {
            val entries = (1..rows).map { StudioBlock.LegalEnclosures.Enclosure("./$it", "Beilage $it", false) }
            val page = dom(doc(StudioBlock.LegalEnclosures(entries), template = StudioTemplate.LEGAL_BRIEF))
            return StudioTestSupport.byClass(page, "st-legal-enclosures").single().classes().toSet()
        }
        assertTrue("st-keep" in classes(1))
        assertTrue("st-keep" in classes(StudioHtmlRenderer.KEPT_TOGETHER_ROWS))
        assertFalse("st-keep" in classes(StudioHtmlRenderer.KEPT_TOGETHER_ROWS + 1))
        assertFalse("st-keep" in classes(StudioRules.MAX_ENCLOSURES))
        val sheets = StudioTestSupport.styles(StudioTemplate.LEGAL_BRIEF)
        assertTrue(Regex("\\.st-keep\\s*\\{\\s*break-inside:\\s*avoid;\\s*}").containsMatchIn(sheets.base))
        val legal = sheets.template
        assertTrue("the signature keeps to what it signs", Regex("\\.st-legal-signature\\s*\\{[^}]*break-before:\\s*avoid;").containsMatchIn(legal))
    }

    @Test fun enclosuresAreCountedByOriginalAndCopy() {
        fun count(vararg original: Boolean): String {
            val entries = original.mapIndexed { index, value -> StudioBlock.LegalEnclosures.Enclosure("./${'A' + index}", "Beilage", value) }
            return StudioTestSupport.byClass(dom(doc(StudioBlock.LegalEnclosures(entries), template = StudioTemplate.LEGAL_BRIEF)), "st-legal-count").single().textContent
        }
        assertEquals("1 Beilage in Urschrift", count(true))
        assertEquals("1 Beilage in Abschrift", count(false))
        assertEquals("2 Beilagen in Urschrift", count(true, true))
        assertEquals("3 Beilagen, davon 1 in Urschrift und 2 in Abschrift", count(false, true, false))
    }

    @Test fun aSubmissionWithoutCaptionShowsItsTitleInstead() {
        val dom = dom(doc(StudioBlock.Paragraph("Text"), template = StudioTemplate.LEGAL_BRIEF, title = "Äußerung"))
        assertEquals("Äußerung", StudioTestSupport.byClass(dom, "st-legal-title").single().textContent)
        assertEquals(0, StudioTestSupport.byClass(dom, "st-legal-head").size)
        assertEquals(1, StudioTestSupport.byClass(dom, "st-legal-plain").size)
    }

    // ── Size ─────────────────────────────────────────────────────────────────────────────────────────────────────

    @Test fun aDocumentAtItsBoundsStillRenders() {
        val paragraph = StudioBlock.Paragraph("Wort ".repeat(280))
        val blocks = Array<StudioBlock>(StudioRules.MAX_BLOCKS) { if (it % 40 == 0) chart() else paragraph }
        StudioTemplate.entries.forEach { template ->
            val page = StudioTestSupport.page(doc(*blocks, template = template))
            assertSafe(page.html)
            assertTrue(page.html.length > 500_000)
        }
    }
}
