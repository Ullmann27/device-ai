package at.heinz.deviceai.documents.studio

import java.time.LocalDate

/** The text of the two style sheets a page is built with: the shared base sheet and the template's own. */
internal class StudioStyles(val base: String, val template: String) {
    companion object {
        /** Reads the sheets of [template] through [read] (asset path → text), e.g. `context.assets` on the phone. */
        fun load(template: StudioTemplate, read: (String) -> String): StudioStyles = StudioStyles(
            read(StudioTemplate.ASSET_DIRECTORY + "/" + StudioTemplate.BASE_STYLESHEET),
            read(StudioTemplate.ASSET_DIRECTORY + "/" + template.stylesheet))
    }
}

internal sealed interface StudioRender {
    /**
     * [html] is the complete print page. [notes] says what was printed differently from what was handed in (a link
     * that is not allowed stays as text) – nothing is dropped without a note. [slides] is the number of slides of
     * a presentation including its title slide, null for the other templates: a PDF of a presentation with more
     * pages than that has a slide whose content did not fit and ran over – whoever prints can check it.
     */
    class Page(val html: String, val notes: List<String>, val slides: Int? = null) : StudioRender

    class Refused(val problems: List<StudioProblem>) : StudioRender
}

/**
 * Turns a [StudioDocument] into one self-contained print page: HTML that is also well-formed XML, the style sheets
 * inline, charts as inline SVG, pictures as data: addresses. The page contains no script and no address outside
 * itself except the bundled font files next to the style sheets; its content security policy forbids everything
 * else. Page size, margins, page numbers and page breaks are CSS (`@page`, margin boxes, `break-*`), so the same
 * page prints the same in headless Chromium on a desk and in the print engine of the Android System WebView.
 * Pure and deterministic: the same document and sheets give the same page, byte for byte.
 */
internal object StudioHtmlRenderer {
    /**
     * Nothing may be loaded but what the page itself carries: inline styles, data: pictures and font files from
     * the app's own assets (file: – the page is loaded with the asset directory as base address).
     */
    const val CONTENT_SECURITY_POLICY = "default-src 'none'; style-src 'unsafe-inline'; img-src data:; font-src file: data:"

    /** The base address of the page inside the app: fonts are referenced relative to it. */
    const val ANDROID_BASE = "file:///android_asset/" + StudioTemplate.ASSET_DIRECTORY + "/"

    /** Lists up to this length are not split over two pages; longer ones may break between rows. */
    const val KEPT_TOGETHER_ROWS = 8

    /**
     * [baseHref] is only for rendering outside the app (a test writes the page to disk and points it at the asset
     * directory); inside the app the WebView is given [ANDROID_BASE] as base address and the page carries none.
     */
    fun render(document: StudioDocument, styles: StudioStyles, baseHref: String? = null): StudioRender {
        val problems = StudioRules.problems(document)
        if (problems.isNotEmpty()) return StudioRender.Refused(problems)
        require(SHEET_FORBIDDEN.none { it in styles.base || it in styles.template }) { "a style sheet contains markup characters" }
        require(baseHref == null || BASE_HREF.matches(baseHref)) { "base address must be a plain file: directory" }
        val page = Page(document)
        val body = when (document.template) {
            StudioTemplate.PRESENTATION -> page.presentation()
            StudioTemplate.REPORT -> page.report()
            StudioTemplate.LEGAL_BRIEF -> page.legal()
            StudioTemplate.PROJECT_FOLDER -> page.project()
        }
        val html = buildString(body.length + styles.base.length + styles.template.length + 1024) {
            append("<!DOCTYPE html>\n<html lang=\"de\">\n<head>\n<meta charset=\"utf-8\"/>\n")
            append("<meta http-equiv=\"Content-Security-Policy\" content=\"").append(CONTENT_SECURITY_POLICY).append("\"/>\n")
            append("<meta name=\"generator\" content=\"Continuum Dokument-Studio\"/>\n")
            append("<title>").append(StudioMarkup.line(document.title)).append("</title>\n")
            if (baseHref != null) append("<base href=\"").append(StudioMarkup.escape(baseHref)).append("\"/>\n")
            append("<style>\n").append(styles.base).append("\n").append(styles.template).append("\n</style>\n")
            append("<style>\n").append(page.runningFooter()).append("\n</style>\n")
            append("</head>\n<body class=\"st st-").append(document.template.id).append("\">\n")
            append(body)
            append("</body>\n</html>\n")
        }
        return StudioRender.Page(html, page.notes.distinct(), page.slides)
    }

    /** „18. Dezember 2026“ – written out here so that no locale data decides how a document is dated. */
    fun longDate(date: LocalDate): String = "${date.dayOfMonth}. ${MONTHS[date.monthValue - 1]} ${date.year}"

    private val MONTHS = listOf("Jänner", "Februar", "März", "April", "Mai", "Juni", "Juli", "August", "September",
        "Oktober", "November", "Dezember")
    private val SHEET_FORBIDDEN = listOf("<", "&")
    private val BASE_HREF = Regex("file:///[A-Za-z0-9/._~%-]{1,400}/")

    private class Page(private val document: StudioDocument) {
        val notes = ArrayList<String>()
        var slides: Int? = null
            private set

        // ── The four page designs ────────────────────────────────────────────────────────────────────────────────

        fun report(): String = cover("st-cover", null) + "<main class=\"st-body\">\n" + blocks(document.blocks) + "</main>\n"

        /** A cover page of its own; a picture that opens the document becomes the cover picture. */
        fun project(): String {
            val first = document.blocks.firstOrNull() as? StudioBlock.Image
            val rest = if (first != null) document.blocks.drop(1) else document.blocks
            return cover("st-cover-page", first) + "<main class=\"st-body\">\n" + blocks(rest) + "</main>\n"
        }

        /** The head of a submission is its caption block; without one the title stands in its place. */
        fun legal(): String {
            val head = if (document.blocks.any { it is StudioBlock.LegalCaption }) "" else
                "<header class=\"st-legal-plain\"><h1 class=\"st-legal-title\">" + StudioMarkup.line(document.title) + "</h1></header>\n"
            return head + "<main class=\"st-body\">\n" + blocks(document.blocks) + "</main>\n"
        }

        /**
         * A title slide, then one slide per first-level heading or page break. A slide that holds text and exactly
         * one chart or picture puts them side by side.
         */
        fun presentation(): String {
            val out = StringBuilder(cover("st-slide st-slide-title", null))
            val slides = ArrayList<Pair<StudioBlock.Heading?, MutableList<StudioBlock>>>()
            document.blocks.forEach { block ->
                when {
                    block is StudioBlock.Heading && block.level == 1 -> slides += block to ArrayList()
                    block == StudioBlock.PageBreak -> slides += null to ArrayList()
                    else -> {
                        if (slides.isEmpty()) slides += null to ArrayList()
                        slides.last().second += block
                    }
                }
            }
            val printed = slides.filter { it.first != null || it.second.isNotEmpty() }
            printed.forEach { (heading, content) ->
                val figures = content.filter { it is StudioBlock.Chart || it is StudioBlock.Image }
                val words = content.filter { it is StudioBlock.Paragraph || it is StudioBlock.Bullets || it is StudioBlock.Quote }
                val sideBySide = figures.size == 1 && words.isNotEmpty() && words.size + 1 == content.size
                // A slide of words alone is set in larger type, so that a few lines carry the slide.
                val kind = when {
                    sideBySide -> " st-slide-split"
                    content.isNotEmpty() && words.size == content.size -> " st-slide-text"
                    else -> ""
                }
                out.append("<section class=\"st-slide").append(kind).append("\">\n")
                if (heading != null) out.append("<h2 class=\"st-slide-heading\">").append(StudioMarkup.line(heading.text)).append("</h2>\n")
                if (sideBySide) {
                    out.append("<div class=\"st-split\">\n<div class=\"st-split-text\">\n").append(blocks(words)).append("</div>\n")
                    out.append("<div class=\"st-split-figure\">\n").append(blocks(figures, StudioChartSvg.Size.COMPACT)).append("</div>\n</div>\n")
                } else out.append("<div class=\"st-slide-body\">\n").append(blocks(content, StudioChartSvg.Size.SLIDE)).append("</div>\n")
                out.append("</section>\n")
            }
            this.slides = printed.size + 1
            return out.toString()
        }

        private fun cover(kind: String, picture: StudioBlock.Image?): String = buildString {
            append("<header class=\"").append(kind).append("\">\n")
            if (picture != null) append("<div class=\"st-cover-picture\">").append(img(picture.image)).append("</div>\n")
            append("<div class=\"st-cover-text\">\n")
            append("<p class=\"st-kicker\">").append(StudioMarkup.line(document.template.label)).append("</p>\n")
            append("<h1 class=\"st-title\">").append(StudioMarkup.line(document.title)).append("</h1>\n")
            document.subtitle?.let(StudioMarkup::clean)?.takeIf { it.isNotEmpty() }?.let {
                append("<p class=\"st-subtitle\">").append(StudioMarkup.escape(it)).append("</p>\n")
            }
            append("<p class=\"st-meta\">")
            val meta = listOfNotNull(document.author?.let(StudioMarkup::clean)?.takeIf { it.isNotEmpty() },
                longDate(document.date), document.reference?.let(StudioMarkup::clean)?.takeIf { it.isNotEmpty() })
            meta.forEach { append("<span>").append(StudioMarkup.escape(it)).append("</span>") }
            append("</p>\n</div>\n")
            if (picture?.caption != null) StudioMarkup.clean(picture.caption).takeIf { it.isNotEmpty() }?.let {
                append("<p class=\"st-cover-caption\">").append(StudioMarkup.escape(it)).append("</p>\n")
            }
            append("</header>\n")
        }

        /**
         * The line repeated at the foot of every page: the title and – when there is one – the reference. The
         * template's sheet styles the margin boxes and prints the page numbers; only this text is the document's.
         */
        fun runningFooter(): String {
            val reference = document.reference?.let(StudioMarkup::clean).orEmpty()
            val title = StudioMarkup.clean(document.title).let { if (it.length > 90) it.take(89).trimEnd() + "…" else it }
            val text = if (reference.isEmpty()) title else "$title · $reference"
            return "@page { @bottom-left { content: \"" + StudioMarkup.cssString(text) + "\"; } }"
        }

        // ── Blocks ───────────────────────────────────────────────────────────────────────────────────────────────

        private fun blocks(list: List<StudioBlock>, chartSize: StudioChartSvg.Size = StudioChartSvg.Size.WIDE): String {
            val out = StringBuilder()
            var index = 0
            while (index < list.size) {
                val block = list[index]
                // Two or more half-width pictures in a row share the line.
                if (block is StudioBlock.Image && !block.wide) {
                    var end = index
                    while (end < list.size && (list[end] as? StudioBlock.Image)?.wide == false) end++
                    out.append("<div class=\"st-image-row\">\n")
                    for (at in index until end) out.append(image(list[at] as StudioBlock.Image))
                    out.append("</div>\n")
                    index = end
                    continue
                }
                out.append(one(block, chartSize))
                index++
            }
            return out.toString()
        }

        private fun one(block: StudioBlock, chartSize: StudioChartSvg.Size): String = when (block) {
            is StudioBlock.Heading -> {
                val level = block.level.coerceIn(1, 3)
                "<h${level + 1} class=\"st-h$level\">" + StudioMarkup.line(block.text) + "</h${level + 1}>\n"
            }
            is StudioBlock.Paragraph -> "<p class=\"st-p\">" + rich(block.text) + "</p>\n"
            is StudioBlock.Bullets -> {
                val (tag, kind) = when (block.marker) {
                    StudioBlock.Bullets.Marker.BULLET -> "ul" to "st-list"
                    StudioBlock.Bullets.Marker.NUMBER -> "ol" to "st-list st-list-numbered"
                    StudioBlock.Bullets.Marker.NONE -> "ul" to "st-list st-list-plain"
                }
                block.items.joinToString("", "<$tag class=\"$kind\">\n", "</$tag>\n") { "<li>" + rich(it) + "</li>\n" }
            }
            is StudioBlock.Table -> table(block)
            is StudioBlock.Chart -> chart(block.chart, chartSize)
            is StudioBlock.Image -> image(block)
            is StudioBlock.Quote -> buildString {
                append("<blockquote class=\"st-quote\"><p>").append(StudioMarkup.lines(block.text)).append("</p>")
                block.source?.let(StudioMarkup::clean)?.takeIf { it.isNotEmpty() }?.let {
                    append("<footer>").append(StudioMarkup.escape(it)).append("</footer>")
                }
                append("</blockquote>\n")
            }
            is StudioBlock.KeyFigures -> block.figures.joinToString("", "<div class=\"st-figures st-figures-${block.figures.size}\">\n", "</div>\n") { figure ->
                "<div class=\"st-figure\"><p class=\"st-figure-value\">" + StudioMarkup.line(figure.value) + "</p>" +
                    "<p class=\"st-figure-label\">" + StudioMarkup.line(figure.label) + "</p>" +
                    (figure.note?.let(StudioMarkup::clean)?.takeIf { it.isNotEmpty() }?.let {
                        "<p class=\"st-figure-note\">" + StudioMarkup.escape(it) + "</p>"
                    } ?: "") + "</div>\n"
            }
            is StudioBlock.Sources -> sources(block)
            StudioBlock.PageBreak -> "<div class=\"st-break\"></div>\n"
            is StudioBlock.LegalCaption -> caption(block)
            is StudioBlock.LegalRequests -> buildString {
                append("<section class=\"st-legal-requests\">\n<h2 class=\"st-h1\">").append(StudioMarkup.line(block.heading)).append("</h2>\n")
                block.introduction?.let { StudioMarkup.lines(it) }?.takeIf { it.isNotEmpty() }?.let { append("<p class=\"st-p\">").append(it).append("</p>\n") }
                append("<ol class=\"st-legal-list\">\n")
                block.requests.forEach { append("<li>").append(rich(it)).append("</li>\n") }
                append("</ol>\n</section>\n")
            }
            is StudioBlock.LegalEnclosures -> enclosures(block)
            is StudioBlock.LegalSignature -> buildString {
                append("<section class=\"st-legal-signature\">\n<p class=\"st-legal-place\">").append(StudioMarkup.line(block.place))
                    .append(", am ").append(StudioMarkup.escape(longDate(document.date))).append("</p>\n")
                append("<div class=\"st-legal-line\"></div>\n<p class=\"st-legal-signer\">").append(StudioMarkup.line(block.signer)).append("</p>\n")
                block.role?.let(StudioMarkup::clean)?.takeIf { it.isNotEmpty() }?.let {
                    append("<p class=\"st-legal-signer-role\">").append(StudioMarkup.escape(it)).append("</p>\n")
                }
                append("</section>\n")
            }
        }

        private fun rich(text: StudioText): String = text.runs.joinToString("") { run ->
            val inner = StudioMarkup.lines(run.text, trim = false)
            val styled = when (run.emphasis) {
                StudioText.Emphasis.NONE -> inner
                StudioText.Emphasis.STRONG -> "<strong>$inner</strong>"
                StudioText.Emphasis.ITALIC -> "<em>$inner</em>"
            }
            if (run.link == null) styled else {
                val link = StudioMarkup.link(run.link)
                if (link == null) { refusedLink(run.link); styled } else "<a href=\"" + StudioMarkup.escape(link) + "\">$styled</a>"
            }
        }

        private fun refusedLink(link: String) {
            notes += "Ein Verweis wurde als Text gedruckt, weil nur http-, https- und mailto-Adressen verlinkt werden: " +
                StudioMarkup.clean(link).take(80)
        }

        private fun table(table: StudioBlock.Table): String = buildString {
            append("<figure class=\"st-table\">\n<table>\n<thead><tr>")
            table.columns.forEach { column ->
                append("<th").append(if (column.numeric) " class=\"st-num\"" else "").append('>').append(StudioMarkup.line(column.title)).append("</th>")
            }
            append("</tr></thead>\n<tbody>\n")
            table.rows.forEach { row ->
                append("<tr>")
                row.forEachIndexed { index, cell ->
                    append("<td").append(if (table.columns[index].numeric) " class=\"st-num\"" else "").append('>').append(StudioMarkup.lines(cell)).append("</td>")
                }
                append("</tr>\n")
            }
            append("</tbody>\n</table>\n")
            table.caption?.let(StudioMarkup::clean)?.takeIf { it.isNotEmpty() }?.let { append("<figcaption>").append(StudioMarkup.escape(it)).append("</figcaption>\n") }
            append("</figure>\n")
        }

        private fun chart(chart: StudioChart, size: StudioChartSvg.Size): String = buildString {
            val drawing = StudioChartSvg.draw(chart, size)
            append("<figure class=\"st-chart st-chart-").append(chart.kind.name.lowercase()).append("\">\n")
            append("<figcaption class=\"st-chart-title\">").append(StudioMarkup.line(chart.title))
            // The unit is named once, beside the title; the parts of a share carry it with their amounts instead.
            val unit = chart.unit?.let(StudioMarkup::clean).orEmpty()
            if (unit.isNotEmpty() && chart.kind != StudioChart.Kind.SHARE)
                append(" <span class=\"st-chart-unit\">in ").append(StudioMarkup.escape(unit)).append("</span>")
            append("</figcaption>\n")
            append(drawing.svg).append('\n')
            if (drawing.legend.isNotEmpty()) {
                append("<ul class=\"st-legend\">")
                drawing.legend.forEach { entry ->
                    append("<li><svg xmlns=\"http://www.w3.org/2000/svg\" class=\"st-swatch\" viewBox=\"0 0 10 10\" aria-hidden=\"true\">")
                        .append("<rect width=\"10\" height=\"10\" rx=\"2\" fill=\"").append(entry.color).append("\"/></svg><span>")
                        .append(StudioMarkup.escape(entry.label)).append("</span>")
                    if (entry.detail != null) append(" <span class=\"st-legend-value\">").append(StudioMarkup.escape(entry.detail)).append("</span>")
                    append("</li>")
                }
                append("</ul>\n")
            }
            chart.note?.let(StudioMarkup::clean)?.takeIf { it.isNotEmpty() }?.let { append("<p class=\"st-chart-note\">").append(StudioMarkup.escape(it)).append("</p>\n") }
            append("</figure>\n")
        }

        private fun img(image: StudioImage): String =
            "<img src=\"" + StudioMarkup.dataUri(image) + "\" alt=\"" + StudioMarkup.line(image.description) + "\"/>"

        private fun image(block: StudioBlock.Image): String = buildString {
            append("<figure class=\"st-image").append(if (block.wide) "" else " st-image-half").append("\">").append(img(block.image))
            block.caption?.let(StudioMarkup::clean)?.takeIf { it.isNotEmpty() }?.let { append("<figcaption>").append(StudioMarkup.escape(it)).append("</figcaption>") }
            append("</figure>\n")
        }

        private fun sources(block: StudioBlock.Sources): String = buildString {
            append("<section class=\"st-sources\">\n<h2 class=\"st-h2\">").append(StudioMarkup.line(block.heading)).append("</h2>\n<ol>\n")
            block.entries.forEach { entry ->
                append("<li><span class=\"st-source-label\">").append(StudioMarkup.line(entry.label)).append("</span> ")
                append("<span class=\"st-source-title\">").append(StudioMarkup.line(entry.title)).append("</span>")
                entry.link?.let(StudioMarkup::clean)?.takeIf { it.isNotEmpty() }?.let { shown ->
                    val link = StudioMarkup.link(entry.link)
                    if (link == null) {
                        refusedLink(entry.link)
                        append(" <span class=\"st-source-link\">").append(StudioMarkup.escape(shown)).append("</span>")
                    } else append(" <a class=\"st-source-link\" href=\"").append(StudioMarkup.escape(link)).append("\">").append(StudioMarkup.escape(link)).append("</a>")
                }
                append("</li>\n")
            }
            append("</ol>\n</section>\n")
        }

        /**
         * The head of a submission. § 58 Abs. 5 Geo: room above the writing for file number and receipt stamp, the
         * court and the case at the very top, and room below them for a short order of the court – the two empty
         * areas are that room.
         */
        private fun caption(block: StudioBlock.LegalCaption): String = buildString {
            append("<section class=\"st-legal-head\">\n<div class=\"st-legal-office\"></div>\n")
            StudioMarkup.lines(block.court).takeIf { it.isNotEmpty() }?.let { append("<p class=\"st-legal-court\">").append(it).append("</p>\n") }
            block.caseNumber?.let(StudioMarkup::clean)?.takeIf { it.isNotEmpty() }?.let { append("<p class=\"st-legal-number\">").append(StudioMarkup.escape(it)).append("</p>\n") }
            if (block.parties.isNotEmpty()) {
                append("<div class=\"st-legal-parties\">\n")
                block.parties.forEach { party ->
                    append("<div class=\"st-legal-party\"><p class=\"st-legal-role\">").append(StudioMarkup.line(party.role)).append("</p><div class=\"st-legal-who\">")
                    append("<p class=\"st-legal-name\">").append(StudioMarkup.line(party.name)).append("</p>")
                    val about = listOfNotNull(party.occupation, party.birthDateOrRegister).map(StudioMarkup::clean).filter { it.isNotEmpty() }
                    if (about.isNotEmpty()) append("<p class=\"st-legal-detail\">").append(StudioMarkup.escape(about.joinToString(", "))).append("</p>")
                    party.residence?.let { StudioMarkup.lines(it) }?.takeIf { it.isNotEmpty() }?.let { append("<p class=\"st-legal-detail\">").append(it).append("</p>") }
                    party.representative?.let { StudioMarkup.lines(it) }?.takeIf { it.isNotEmpty() }?.let {
                        append("<p class=\"st-legal-detail st-legal-representative\"><span class=\"st-legal-label\">vertreten durch</span> ").append(it).append("</p>")
                    }
                    append("</div></div>\n")
                }
                append("</div>\n")
            }
            StudioMarkup.lines(block.subject).takeIf { it.isNotEmpty() }?.let {
                append("<p class=\"st-legal-subject\"><span class=\"st-legal-label\">wegen</span> <span>").append(it).append("</span></p>\n")
            }
            append("<h1 class=\"st-legal-title\">").append(StudioMarkup.line(block.documentTitle)).append("</h1>\n")
            block.filingNote?.let { StudioMarkup.lines(it) }?.takeIf { it.isNotEmpty() }?.let { append("<p class=\"st-legal-filing\">").append(it).append("</p>\n") }
            append("<div class=\"st-legal-order\"></div>\n</section>\n")
        }

        /** § 75 Z 2 ZPO: the enclosures by designation, their number and whether original or copy. */
        private fun enclosures(block: StudioBlock.LegalEnclosures): String = buildString {
            // A short list stays on one page, so that a signature below it is never left alone on the next one.
            val kept = if (block.entries.size <= KEPT_TOGETHER_ROWS) " st-keep" else ""
            append("<section class=\"st-legal-enclosures").append(kept).append("\">\n<h2 class=\"st-h1\">").append(StudioMarkup.line(block.heading)).append("</h2>\n<table>\n<tbody>\n")
            block.entries.forEach { entry ->
                append("<tr><td class=\"st-legal-mark\">").append(StudioMarkup.line(entry.mark)).append("</td><td>").append(StudioMarkup.lines(entry.description))
                    .append("</td><td class=\"st-legal-kind\">").append(if (entry.original) "in Urschrift" else "in Abschrift").append("</td></tr>\n")
            }
            append("</tbody>\n</table>\n")
            val originals = block.entries.count { it.original }
            val copies = block.entries.size - originals
            val total = if (block.entries.size == 1) "1 Beilage" else "${block.entries.size} Beilagen"
            val kinds = when {
                copies == 0 -> " in Urschrift"
                originals == 0 -> " in Abschrift"
                else -> ", davon $originals in Urschrift und $copies in Abschrift"
            }
            append("<p class=\"st-legal-count\">").append(total).append(kinds).append("</p>\n</section>\n")
        }
    }
}
