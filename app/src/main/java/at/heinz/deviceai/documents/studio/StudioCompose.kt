package at.heinz.deviceai.documents.studio

import at.heinz.deviceai.cognitive.OwnerDeliverable
import at.heinz.deviceai.ui.Command03HoloScript
import java.time.LocalDate
import java.util.Locale

/**
 * A designed document and what belongs to it. [source]: the blocks before they were laid out on slides – a later
 * „als Präsentation“ or „als Bericht“ starts again from these. [stage]: holo-deck directives for the preview on the
 * stage, one per line. [data]: the numbers the document shows, when it shows numbers.
 */
internal class StudioComposition(
    val document: StudioDocument,
    val source: List<StudioBlock>,
    val stage: List<String>,
    val data: StudioData?,
    val chart: StudioChart.Kind? = null,
    /** A sentence for the owner about a choice the studio made for him (Anteilsbalken instead of a circle). */
    val notice: String? = null
)

/** Either a composition or the honest reason why there is none. */
internal sealed interface StudioComposed {
    class Made(val composition: StudioComposition) : StudioComposed
    class Impossible(val reason: String) : StudioComposed
}

/**
 * The pure composition of the document studio's lane: the owner's numbers as chart and table, the last result as a
 * document of a template, the model's text as a document, and the stage preview of each. Nothing is added to the
 * content – no number, name or source that was not handed in; a document that cannot be made as asked says why.
 */
internal object StudioCompose {
    /** The work tools' title of a plain answer; a heading of the answer itself is the better title. */
    const val GENERIC_TITLE = "Continuum Notiz"
    /** About what fills a slide in the large type of a text slide. */
    const val SLIDE_CHARS = 480

    /** The heading of a presentation's first slide when its words come before any heading of their own. */
    const val LEAD_HEADING = "Überblick"
    private const val MAX_STAGE_ROWS = 6
    private const val MAX_BOARD_LINES = 8
    /** The holo deck reads a directive only up to 600 characters of body; every directive here stays below that. */
    const val MAX_DIRECTIVE = 590

    // ── Time labels ─────────────────────────────────────────────────────────────────────────────────────────────

    enum class TimeKind(val header: String) { MONTH("Monat"), YEAR("Jahr"), QUARTER("Quartal"), WEEKDAY("Tag"), WEEK("Woche") }

    private val MONTH = Regex("(?iu)^(?:jänner|jaenner|januar|jan|jän|jaen|feber|februar|feb|märz|maerz|mär|mrz|april|apr|mai|" +
        "juni|jun|juli|jul|august|aug|september|sept|sep|oktober|okt|november|nov|dezember|dez)\\.?(?:\\s+'?\\d{2,4})?$")
    private val YEAR = Regex("^(?:1[5-9]|2[0-9])\\d{2}$")
    private val QUARTER = Regex("(?iu)^(?:q[1-4](?:[\\s/]+'?\\d{2,4})?|[1-4]\\.\\s*quartal(?:\\s+\\d{4})?|quartal\\s+[1-4](?:\\s+\\d{4})?)$")
    private val WEEKDAY = Regex("(?iu)^(?:montag|dienstag|mittwoch|donnerstag|freitag|samstag|sonnabend|sonntag|mo|di|mi|do|fr|sa|so)\\.?$")
    private val WEEK = Regex("(?iu)^(?:kw\\s*\\d{1,2}|woche\\s+\\d{1,2}|\\d{1,2}\\.\\s*woche)$")

    fun timeKind(label: String): TimeKind? {
        val text = label.trim()
        return when {
            MONTH.matches(text) -> TimeKind.MONTH
            YEAR.matches(text) -> TimeKind.YEAR
            QUARTER.matches(text) -> TimeKind.QUARTER
            WEEKDAY.matches(text) -> TimeKind.WEEKDAY
            WEEK.matches(text) -> TimeKind.WEEK
            else -> null
        }
    }

    /** true when every label names a time of one kind („Jänner … März“, „2019 … 2024“, „Q1 … Q4“). */
    fun isTimeSeries(labels: List<String>): Boolean = labels.isNotEmpty() && labels.map(::timeKind).let { kinds ->
        kinds.all { it != null } && kinds.toSet().size == 1
    }

    // ── The owner's numbers as chart and table ─────────────────────────────────────────────────────────────────

    /** The labels as printed: the owner's names, or „1“, „2“, … when he named only numbers. */
    fun labels(data: StudioData): List<String> =
        if (data.entries.all { it.label.isEmpty() }) data.entries.indices.map { (it + 1).toString() } else data.entries.map { it.label }

    private class Kind(val kind: StudioChart.Kind, val notice: String? = null)

    /** The chart the owner asked for, as far as his numbers allow it; null with the reason when none fits. */
    private fun kindFor(ask: StudioChartAsk, data: StudioData): Pair<Kind?, String?> {
        val count = data.entries.size
        val series = isTimeSeries(labels(data))
        // Numbers without names keep their order, like a series: many of them become a line.
        val time = series || data.entries.all { it.label.isEmpty() }
        val negative = data.entries.any { it.value < 0 }
        val column = StudioChartRules.maxCategories(StudioChart.Kind.COLUMN)
        val bar = StudioChartRules.maxCategories(StudioChart.Kind.BAR)
        val line = StudioChartRules.maxCategories(StudioChart.Kind.LINE)
        fun tooMany(what: String, max: Int) = null to "Ein $what fasst höchstens $max Werte – du hast $count genannt."
        return when (ask) {
            StudioChartAsk.COLUMN -> when {
                count <= column -> Kind(StudioChart.Kind.COLUMN) to null
                time && count <= line -> Kind(StudioChart.Kind.LINE, "Für $count Werte zeichne ich eine Linie; ein Säulendiagramm fasst höchstens $column.") to null
                else -> tooMany("Säulendiagramm", column)
            }
            // Months, years and quarters stand side by side in time order: as upright columns.
            StudioChartAsk.BAR -> when {
                series && count <= column -> Kind(StudioChart.Kind.COLUMN, "Bei einer Zeitreihe stehen die Balken aufrecht, als Säulen.") to null
                count <= bar -> Kind(StudioChart.Kind.BAR) to null
                count <= column -> Kind(StudioChart.Kind.COLUMN, "Für $count Werte stelle ich die Balken aufrecht; liegend passen höchstens $bar.") to null
                time && count <= line -> Kind(StudioChart.Kind.LINE, "Für $count Werte zeichne ich eine Linie.") to null
                else -> tooMany("Balkendiagramm", bar)
            }
            StudioChartAsk.LINE -> if (count <= line) Kind(StudioChart.Kind.LINE) to null else tooMany("Liniendiagramm", line)
            StudioChartAsk.PIE -> {
                val share = StudioChartRules.maxCategories(StudioChart.Kind.SHARE)
                when {
                    negative -> (if (count <= column) Kind(StudioChart.Kind.COLUMN, "Anteile gibt es nur von Werten ab null; " +
                        "ich zeichne deine Zahlen deshalb als Säulen.") to null else tooMany("Säulendiagramm", column))
                    data.entries.none { it.value > 0 } -> null to "Deine Werte ergeben zusammen null – es gibt nichts aufzuteilen."
                    count <= share -> Kind(StudioChart.Kind.SHARE, "Statt eines Kreises zeichne ich Anteilsbalken – Längen liest man genauer als Winkel.") to null
                    count <= bar -> Kind(StudioChart.Kind.BAR, "Für mehr als $share Anteile zeichne ich Balken.") to null
                    else -> tooMany("Anteilsdiagramm", share)
                }
            }
            StudioChartAsk.ANY -> when {
                time && count > 12 && count <= line -> Kind(StudioChart.Kind.LINE) to null
                count <= column -> Kind(if (!time && longLabels(data)) StudioChart.Kind.BAR.takeIf { count <= bar } ?: StudioChart.Kind.COLUMN
                    else StudioChart.Kind.COLUMN) to null
                time && count <= line -> Kind(StudioChart.Kind.LINE) to null
                else -> tooMany("Diagramm", column)
            }
        }
    }

    /** Names too long to stand under upright columns read better beside lying bars. */
    private fun longLabels(data: StudioData): Boolean = data.entries.any { it.label.length > 14 }

    /** „Jänner bis März“: the stretch of time a series of the owner's own labels covers; null for anything else. */
    private fun span(labels: List<String>): String? =
        if (labels.size >= 2 && isTimeSeries(labels)) "${labels.first()} bis ${labels.last()}" else null

    /**
     * The owner's numbers ([data]) as the chart and/or table [wish] asks for. [origin] says where the numbers come
     * from; it is printed under the chart.
     */
    fun figures(wish: StudioWish.Figures, data: StudioData, date: LocalDate, origin: String): StudioComposed {
        val labels = labels(data)
        val values = data.entries.map { it.value }
        val blocks = ArrayList<StudioBlock>()
        var chart: StudioChart? = null
        var notice: String? = null
        val ask = wish.chart
        val documentTitle = wish.title ?: if (ask != null) "Diagramm" else "Tabelle"
        if (ask != null) {
            val (kind, impossible) = kindFor(ask, data)
            kind ?: return StudioComposed.Impossible(impossible ?: "Diese Zahlen kann ich so nicht zeichnen.")
            notice = kind.notice
            // The document carries the owner's title; the chart says which stretch of time it shows, where it shows one.
            chart = StudioChart(kind.kind, span(labels) ?: wish.title ?: kind.kind.label, labels, listOf(StudioChart.Series("", values)),
                unit = data.unit, note = "$origin, ${OwnerDeliverable.SHORT_DATE.format(date)}")
            StudioChartRules.problems(chart).firstOrNull()?.let { return StudioComposed.Impossible(it) }
            blocks += StudioBlock.Chart(chart)
        }
        var tableBlock: StudioBlock.Table? = null
        if (wish.table) {
            val made = table(data, if (ask == null) wish.title else null, if (ask == null) "$origin, ${OwnerDeliverable.SHORT_DATE.format(date)}" else null)
            tableBlock = made
            blocks += made
        }
        val document = StudioDocument(wish.template, documentTitle, date, shape(blocks, wish.template))
        val stage = listOfNotNull(chart?.let { chartDirective(it, wish.title ?: it.title) }, tableBlock?.let { tableDirective(it, wish.title ?: "Tabelle") })
        return StudioComposed.Made(StudioComposition(document, blocks, stage, data, chart?.kind, notice))
    }

    /** The numbers as a table of two columns: the names and the values with their unit. */
    fun table(data: StudioData, caption: String?, note: String?): StudioBlock.Table {
        val labels = labels(data)
        val unlabeled = data.entries.all { it.label.isEmpty() }
        val kinds = labels.map(::timeKind).toSet()
        val header = when {
            unlabeled -> "Nr."
            kinds.size == 1 && kinds.single() != null -> kinds.single()!!.header
            else -> "Bezeichnung"
        }
        val decimals = StudioNumbers.decimalsFor(data.entries.map { it.value })
        val valueHeader = "Wert" + (data.unit?.let { " ($it)" } ?: "")
        val rows = data.entries.mapIndexed { index, entry -> listOf(labels[index], StudioNumbers.format(entry.value, decimals)) }
        val shown = listOfNotNull(caption, note).joinToString(" · ").ifEmpty { null }
        return StudioBlock.Table(listOf(StudioBlock.Table.Column(header), StudioBlock.Table.Column(valueHeader, numeric = true)), rows, shown)
    }

    // ── The last result as a document ──────────────────────────────────────────────────────────────────────────

    /**
     * [result] – the chat's last result – as a document of [template]. The owner's [title] wins; the work tools'
     * plain „Continuum Notiz“ gives way to a first heading of the answer itself.
     */
    fun fromResult(result: OwnerDeliverable, template: StudioTemplate, title: String?): StudioComposition {
        var document = StudioBridge.of(result, template)
        var blocks = document.blocks
        if (title != null) document = document.copy(title = title)
        else if (document.title == GENERIC_TITLE) (blocks.firstOrNull() as? StudioBlock.Heading)?.takeIf { it.text.length <= 120 }?.let { first ->
            document = document.copy(title = first.text)
            blocks = blocks.drop(1)
        }
        val stage = listOfNotNull(outlineDirective(document.title, blocks))
        return StudioComposition(document.copy(blocks = shape(blocks, template)), blocks, stage, null)
    }

    /** A composition of this lane once more, in another template or with another title. */
    fun retemplate(made: StudioComposition, template: StudioTemplate, title: String?): StudioComposition {
        val document = made.document.copy(template = template, title = title ?: made.document.title,
            blocks = shape(made.source, template))
        return StudioComposition(document, made.source, made.stage, made.data, made.chart, null)
    }

    /**
     * The numbers of a result, when it holds a list of them: lines „Wien: 1,9“, a table of two columns, or one line
     * with a list after a colon. Null when there is no such list – nothing is guessed from running text.
     */
    fun dataOf(result: OwnerDeliverable): StudioData? {
        val lines = result.paragraphs.flatMap { it.split('\n') }.map { it.trim() }
        val runs = ArrayList<List<String>>()
        var current = ArrayList<String>()
        for (line in lines) {
            if (line.isEmpty()) continue
            if (TABLE_SEPARATOR.matches(line) || (line.startsWith("|") && line.none { it.isDigit() })) continue
            val entry = entryLine(line)
            if (entry != null) current += entry
            else { if (current.size >= 2) runs += current; current = ArrayList() }
        }
        if (current.size >= 2) runs += current
        runs.forEach { run -> StudioDataReader.read(run.joinToString("; "), strict = true)?.let { return it } }
        lines.forEach { line ->
            val after = line.substringAfter(':', "").trim()
            if (after.isNotEmpty()) StudioDataReader.read(after.replace("**", ""), strict = true)?.let { return it }
        }
        return null
    }

    private val TABLE_SEPARATOR = Regex("^\\|?\\s*:?-{2,}:?\\s*(?:\\|\\s*:?-{2,}:?\\s*)*\\|?$")
    private val LIST_MARK = Regex("^(?:[-*•–·]|\\d{1,2}[.)])\\s+")

    private fun entryLine(raw: String): String? {
        val line = raw.replace("**", "").replace("__", "")
        if (line.startsWith("|")) {
            val cells = line.trim().trim('|').split('|').map { it.trim() }
            return if (cells.size == 2 && cells[1].any { it.isDigit() }) cells[0] + ": " + cells[1] else null
        }
        val text = line.replace(LIST_MARK, "")
        val colon = text.indexOf(':')
        if (colon <= 0) return null
        val label = text.substring(0, colon).trim()
        val value = text.substring(colon + 1).trim()
        if (label.isEmpty() || label.length > 80 || value.isEmpty() || value.length > 40 || value.none { it.isDigit() }) return null
        return "$label: $value"
    }

    // ── The model's text as a document ─────────────────────────────────────────────────────────────────────────

    /** The order for the model: form and bounds of the text, nothing about the owner. */
    fun prompt(wish: StudioWish.Written): String {
        val what = when (wish.template) {
            StudioTemplate.PRESENTATION -> "die Folien einer Präsentation"
            StudioTemplate.PROJECT_FOLDER -> "eine Projektmappe"
            else -> "einen Bericht"
        }
        val form = if (wish.template == StudioTemplate.PRESENTATION)
            "Jede Folie beginnt mit einer eigenen Zeile „# Überschrift“; darunter höchstens vier kurze Stichpunkte, jeder in einer Zeile mit „- “."
        else "Gliedere mit Zwischenüberschriften in eigenen Zeilen, die mit „# “ beginnen; darunter Absätze, Aufzählungen mit „- “."
        return "Schreibe auf Deutsch den Text für $what über: ${wish.topic}\n" +
            "Länge: höchstens ${wish.length.words} Wörter.\n" +
            "$form Kein Titel am Anfang, keine Einleitung wie „Hier ist …“, keine Rückfrage am Ende.\n" +
            "Schreibe nur allgemein gesichertes Wissen. Erfinde keine Zahlen, Namen, Zitate, Daten oder Quellen; was du " +
            "nicht sicher weißt, lässt du weg."
    }

    private val CHATTY = Regex("(?iu)^(?:hier\\s+(?:ist|sind|kommt|kommen)|gerne?|klar|natürlich|natuerlich|sicher|" +
        "selbstverständlich|selbstverstaendlich|okay|ok|gut)(?![\\p{L}]).{0,160}[:!.]$")
    private val STRONG = Regex("\\*\\*(.+?)\\*\\*|__(.+?)__")

    /**
     * The model's [text] as markup for the document: holo-deck directives and a chatty first line out, bold marks
     * resolved; an answer cut off at the limit loses its unfinished last line. Null when too little is left.
     */
    fun accept(text: String, complete: Boolean): String? {
        var body = Command03HoloScript.parse(text).text.replace("\r\n", "\n").replace('\r', '\n')
        body = STRONG.replace(body) { it.groupValues[1].ifEmpty { it.groupValues[2] } }
        val lines = body.split('\n').toMutableList()
        while (lines.isNotEmpty() && lines.first().isBlank()) lines.removeAt(0)
        if (lines.isNotEmpty() && CHATTY.matches(lines.first().trim())) lines.removeAt(0)
        if (!complete) {
            while (lines.isNotEmpty() && lines.last().isBlank()) lines.removeAt(lines.size - 1)
            if (lines.isNotEmpty()) lines.removeAt(lines.size - 1)
        }
        val result = lines.joinToString("\n").trim()
        return result.takeIf { it.count(Char::isLetter) >= 120 }
    }

    /**
     * The accepted [markup] about [wish]'s topic as a document; null when the markup holds no block. [cloud]: the
     * owner's cloud brain wrote it, and the subtitle says so.
     */
    fun written(wish: StudioWish.Written, markup: String, date: LocalDate, complete: Boolean, cloud: Boolean = false): StudioComposition? {
        val title = wish.title ?: StudioWishes.title(wish.topic) ?: return null
        val made = StudioBridge.ofMarkup(title, date, markup, wish.template) ?: return null
        val subtitle = "Entwurf, geschrieben ${StudioWords.author(cloud)} · vor der Verwendung prüfen" +
            if (complete) "" else " · endet vorzeitig, weil die Länge begrenzt ist"
        val document = made.copy(subtitle = subtitle, blocks = shape(made.blocks, wish.template))
        return StudioComposition(document, made.blocks, listOfNotNull(outlineDirective(title, made.blocks)), null)
    }

    // ── For the work tools: the result as text ─────────────────────────────────────────────────────────────────

    /**
     * The composition as the result „speichere das als Word“ and „schick das per Mail“ take: its text with the small
     * markup the work tools read, its title and how it came about.
     */
    fun deliverable(made: StudioComposition, createdAtMillis: Long): OwnerDeliverable? {
        val paragraphs = ArrayList<String>()
        made.source.forEach { block ->
            when (block) {
                is StudioBlock.Heading -> paragraphs += "# " + block.text
                is StudioBlock.Paragraph -> paragraphs += block.text.plain
                is StudioBlock.Bullets -> paragraphs += block.items.joinToString("\n") { "- " + it.plain }
                is StudioBlock.Quote -> paragraphs += "„" + block.text + "“" + (block.source?.let { " – $it" } ?: "")
                is StudioBlock.Table -> paragraphs += block.rows.joinToString("\n") { row ->
                    "- " + row.first() + ": " + row.drop(1).joinToString(" · ") + (block.columns.getOrNull(1)?.title
                        ?.substringAfter("(", "")?.substringBefore(")")?.takeIf { it.isNotEmpty() }?.let { " $it" } ?: "")
                }
                is StudioBlock.Chart -> if (made.source.none { it is StudioBlock.Table }) {
                    val chart = block.chart
                    val decimals = StudioNumbers.decimalsFor(chart.series.first().values.filterNotNull())
                    paragraphs += chart.title + (chart.unit?.let { " (in $it)" } ?: "") + ":\n" + chart.categories.mapIndexed { index, label ->
                        "- " + label + ": " + (chart.series.first().values[index]?.let { StudioNumbers.format(it, decimals) } ?: "–")
                    }.joinToString("\n")
                }
                else -> Unit
            }
        }
        val kept = paragraphs.filter { it.isNotBlank() }
        if (kept.isEmpty()) return null
        return OwnerDeliverable(OwnerDeliverable.Kind.ASSISTANT_REPLY, made.document.title, made.document.date, kept,
            note = made.document.subtitle ?: "Gestaltet im Dokumentstudio von Continuum", createdAtMillis = createdAtMillis)
    }

    /** The print job's name: the title and the date, with characters every file system accepts. */
    fun jobName(title: String, date: LocalDate): String {
        val safe = buildString {
            title.forEach { char -> append(if (char in "\\/:*?\"<>|" || char.isISOControl()) ' ' else char) }
        }.replace(Regex("\\s+"), " ").trim('.', ' ').take(64).trim()
        return (safe.ifEmpty { "Continuum Dokument" } + " " + OwnerDeliverable.SHORT_DATE.format(date)).take(80)
    }

    // ── Slides ─────────────────────────────────────────────────────────────────────────────────────────────────

    /** [blocks] laid out for [template]: a presentation gets slides that its large type can carry. */
    fun shape(blocks: List<StudioBlock>, template: StudioTemplate): List<StudioBlock> =
        if (template == StudioTemplate.PRESENTATION) slides(blocks) else blocks

    /**
     * Slides from running blocks: a long slide is continued on the next one under its heading, a chart or table
     * that does not fit beside the words gets a slide of its own. Words before the first heading are headed
     * [LEAD_HEADING] rather than standing bare on their slide. Every block and every word stays.
     */
    fun slides(blocks: List<StudioBlock>): List<StudioBlock> {
        val out = ArrayList<StudioBlock>()
        var heading: StudioBlock.Heading? = null
        var words = 0
        var figure = false
        var started = false
        val first = blocks.firstOrNull()
        if (first is StudioBlock.Paragraph || first is StudioBlock.Bullets || first is StudioBlock.Quote) {
            val lead = StudioBlock.Heading(LEAD_HEADING)
            heading = lead
            out += lead
            started = true
        }
        fun next() {
            val current = heading
            out += if (current != null && current.text.length <= StudioRules.MAX_LINE - 14) StudioBlock.Heading(current.text + " (Fortsetzung)")
                else StudioBlock.PageBreak
            words = 0
            figure = false
        }
        fun place(size: Int) {
            if (started && (words + size > SLIDE_CHARS || figure && words + size > SLIDE_CHARS / 2) && (words > 0 || figure)) next()
            started = true
            words += size
        }
        for (block in blocks) {
            when (block) {
                is StudioBlock.Heading -> if (block.level == 1) {
                    heading = block; out += block; words = 0; figure = false; started = true
                } else { place(block.text.length + 40); out += block }
                StudioBlock.PageBreak -> { out += block; words = 0; figure = false; started = true }
                is StudioBlock.Chart, is StudioBlock.Image, is StudioBlock.Table, is StudioBlock.KeyFigures -> {
                    // Beside a few words a chart fits (the split layout); otherwise it gets its own slide.
                    if (started && (figure || words > SLIDE_CHARS / 2 || block is StudioBlock.Table && words > 0)) next()
                    started = true
                    out += block
                    figure = true
                    if (block is StudioBlock.Table) words = SLIDE_CHARS
                }
                is StudioBlock.Paragraph -> {
                    val single = block.text.runs.singleOrNull()
                    val pieces = if (single != null && single.text.length > SLIDE_CHARS) StudioBridge.chunks(single.text, SLIDE_CHARS - 20)
                        .map { StudioBlock.Paragraph(StudioText(listOf(single.copy(text = it)))) } else listOf(block)
                    pieces.forEach { piece -> place(piece.text.plain.length); out += piece }
                }
                is StudioBlock.Bullets -> {
                    var group = ArrayList<StudioText>()
                    block.items.forEach { item ->
                        val size = item.plain.length + 30
                        if (started && (words + size > SLIDE_CHARS || figure && words + size > SLIDE_CHARS / 2) && (words > 0 || figure)) {
                            if (group.isNotEmpty()) { out += StudioBlock.Bullets(group, block.marker); group = ArrayList() }
                            next()
                        }
                        started = true
                        words += size
                        group += item
                    }
                    if (group.isNotEmpty()) out += StudioBlock.Bullets(group, block.marker)
                }
                else -> { place(200); out += block }
            }
        }
        return out
    }

    // ── The stage ──────────────────────────────────────────────────────────────────────────────────────────────

    /** Text for a directive: no brackets, bars, separators or line breaks of the directive grammar. */
    private fun part(text: String, max: Int): String {
        val clean = text.replace(Regex("[\\[\\]|;=\\n\\r]"), " ").replace(", ", " / ").replace(Regex("\\s+"), " ").trim()
        return if (clean.length <= max) clean else clean.take(max - 1).trimEnd() + "…"
    }

    /**
     * The chart on the large screen under [title]: up to six bars, a course up to 48 points, else the first lines on
     * the board.
     */
    fun chartDirective(chart: StudioChart, title: String = chart.title): String {
        val values = chart.series.first().values
        val decimals = StudioNumbers.decimalsFor(values.filterNotNull())
        val unit = chart.unit?.let { part(it, 10) }.orEmpty()
        val named = chart.categories.mapIndexedNotNull { index, label ->
            values.getOrNull(index)?.let { part(label, 40) to StudioNumbers.format(it, decimals) }
        }
        val shown = part(title, 40)
        val time = isTimeSeries(chart.categories) || chart.categories.all { it.all(Char::isDigit) }
        if (named.size <= MAX_STAGE_ROWS && chart.kind != StudioChart.Kind.LINE)
            return "[[GROSS balken | $shown | ${named.joinToString("; ") { (label, value) -> "$label=$value" }} | $unit]]"
        if (named.size in 2..48 && (chart.kind == StudioChart.Kind.LINE || time)) {
            // The deck names the axis by its two ends; between them the values alone keep the directive short.
            val points = named.mapIndexed { index, (label, value) ->
                if (index == 0 || index == named.lastIndex) part(label, 14) + "=" + value else value
            }
            val line = "[[GROSS verlauf | $shown | ${points.joinToString("; ")} | $unit]]"
            if (line.length <= MAX_DIRECTIVE) return line
        }
        return board(shown, named.map { (label, value) -> "$label: $value" + if (unit.isEmpty()) "" else " $unit" })
    }

    /** The table on display D4 when it is small, else its first rows on the board. */
    fun tableDirective(table: StudioBlock.Table, title: String): String {
        val rows = table.rows
        return if (rows.size <= 5) {
            val head = table.columns.joinToString(", ") { part(it.title, 18) }
            val body = rows.joinToString("; ") { row -> row.joinToString(", ") { part(it, 26) } }
            "[[D4 tabelle | ${part(title, 40)} | $head; $body]]"
        } else board(part(title, 40), rows.map { row -> row.joinToString(": ") { part(it, 60) } }, "#" + table.columns.joinToString(" · ") { part(it.title, 30) })
    }

    /** A document's outline on the board: its headings, or the beginnings of its first paragraphs. */
    fun outlineDirective(title: String, blocks: List<StudioBlock>): String? {
        val headings = blocks.filterIsInstance<StudioBlock.Heading>().map { it.text }
        val lines = headings.ifEmpty {
            blocks.mapNotNull { block ->
                when (block) {
                    is StudioBlock.Paragraph -> block.text.plain
                    is StudioBlock.Bullets -> block.items.firstOrNull()?.plain
                    else -> null
                }
            }.map { it.substringBefore(". ").take(90) }
        }
        if (lines.isEmpty()) return null
        return board(part(title, 60), lines.map { part(it, 90) })
    }

    private fun board(title: String, lines: List<String>, head: String? = null): String {
        val room = MAX_BOARD_LINES - (if (head != null) 1 else 0)
        val shown = listOfNotNull(head) + if (lines.size <= room) lines else lines.take(room - 1) + "… und ${lines.size - room + 1} weitere im Dokument"
        // Long lines are shortened evenly, so that the whole directive stays readable for the deck.
        val each = (MAX_DIRECTIVE - 20 - title.length) / shown.size.coerceAtLeast(1) - 2
        val fitted = shown.map { if (it.length <= each) it else it.take(each - 1).trimEnd() + "…" }
        return "[[TAFEL | $title | " + fitted.joinToString("; ") + "]]"
    }

    /** The first words of a sentence in German with a capital. */
    internal fun capital(text: String): String = text.replaceFirstChar { if (it.isLowerCase()) it.titlecase(Locale.GERMAN) else it.toString() }
}
