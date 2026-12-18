package at.heinz.deviceai.documents.studio

import java.time.LocalDate

/**
 * The document model of the document studio: the one form in which every part of the app hands over content that is
 * to become a designed PDF (presentation, report, legal brief, project folder). It is plain data, free of Android,
 * and says WHAT a document contains – never how it is drawn. [StudioHtmlRenderer] turns it into one self-contained
 * print page (HTML, print CSS, charts as inline SVG); the page becomes a PDF through the print engine of the system
 * WebView. Nothing in here is trusted: every text may come from a model, a mail or a web page, so [StudioRules]
 * bounds it and the renderer escapes it.
 */
internal data class StudioDocument(
    val template: StudioTemplate,
    val title: String,
    val date: LocalDate,
    val blocks: List<StudioBlock>,
    val subtitle: String? = null,
    /** Who the document is from, printed on the cover; never invented by the studio. */
    val author: String? = null,
    /** A file number, project number or version that is repeated in the page footer. */
    val reference: String? = null
)

/**
 * The page designs. [stylesheet] is the template's own sheet next to [BASE_STYLESHEET] in the asset directory
 * [ASSET_DIRECTORY]; the page size is what the sheet's `@page` rule declares and what the Android print attributes
 * must repeat.
 */
internal enum class StudioTemplate(val id: String, val label: String, val stylesheet: String,
                                   val widthMm: Double, val heightMm: Double) {
    /** 16:9 slides (13.333 in × 7.5 in): every first-level heading starts a slide. */
    PRESENTATION("presentation", "Präsentation", "studio-presentation.css", 338.67, 190.5),
    REPORT("report", "Bericht", "studio-report.css", 210.0, 297.0),
    /** A4 as § 58 Abs. 1 Geo demands for party submissions; serif text, wide line spacing. */
    LEGAL_BRIEF("legal", "Juristischer Schriftsatz", "studio-legal.css", 210.0, 297.0),
    PROJECT_FOLDER("project", "Projektmappe", "studio-project.css", 210.0, 297.0);

    companion object {
        const val ASSET_DIRECTORY = "continuum-documents"
        const val BASE_STYLESHEET = "studio-base.css"

        fun byId(id: String?): StudioTemplate? = entries.firstOrNull { it.id == id?.trim()?.lowercase() }
    }
}

/** Running text with the little emphasis a document needs. A link is kept only when [StudioMarkup.link] accepts it. */
internal data class StudioText(val runs: List<Run>) {
    enum class Emphasis { NONE, STRONG, ITALIC }

    data class Run(val text: String, val emphasis: Emphasis = Emphasis.NONE, val link: String? = null)

    val plain: String get() = runs.joinToString("") { it.text }

    companion object {
        fun of(text: String): StudioText = StudioText(listOf(Run(text)))
    }
}

/** An owner picture as bytes; only raster formats, checked by their first bytes, never SVG or anything scriptable. */
internal class StudioImage(val format: Format, val bytes: ByteArray, val description: String) {
    enum class Format(val mime: String) { PNG("image/png"), JPEG("image/jpeg"), WEBP("image/webp") }

    /** true when the first bytes are those of [format]. */
    fun matchesFormat(): Boolean = when (format) {
        Format.PNG -> startsWith(0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)
        Format.JPEG -> startsWith(0xFF, 0xD8, 0xFF)
        Format.WEBP -> startsWith(0x52, 0x49, 0x46, 0x46) && bytes.size >= 12 &&
            bytes[8] == 'W'.code.toByte() && bytes[9] == 'E'.code.toByte() && bytes[10] == 'B'.code.toByte() &&
            bytes[11] == 'P'.code.toByte()
    }

    private fun startsWith(vararg head: Int): Boolean =
        bytes.size >= head.size && head.indices.all { bytes[it] == head[it].toByte() }
}

/** One building block of a document, in reading order. */
internal sealed interface StudioBlock {
    /** [level] 1..3. In a presentation a level-1 heading starts a new slide. */
    data class Heading(val text: String, val level: Int = 1) : StudioBlock

    data class Paragraph(val text: StudioText) : StudioBlock {
        constructor(text: String) : this(StudioText.of(text))
    }

    data class Bullets(val items: List<StudioText>, val marker: Marker = Marker.BULLET) : StudioBlock {
        /** [NONE]: the items carry their own numbering in their text and are printed as written. */
        enum class Marker { BULLET, NUMBER, NONE }
    }

    /** A table with a header row. [Column.numeric] aligns a column to the right with tabular figures. */
    data class Table(val columns: List<Column>, val rows: List<List<String>>, val caption: String? = null) : StudioBlock {
        data class Column(val title: String, val numeric: Boolean = false)
    }

    data class Chart(val chart: StudioChart) : StudioBlock

    /** [wide] = full text width; otherwise two pictures in a row share it. */
    data class Image(val image: StudioImage, val caption: String? = null, val wide: Boolean = true) : StudioBlock

    data class Quote(val text: String, val source: String? = null) : StudioBlock

    /** Headline numbers („Kennzahlen“): a value as it is to be printed, what it is and an optional remark. */
    data class KeyFigures(val figures: List<Figure>) : StudioBlock {
        data class Figure(val value: String, val label: String, val note: String? = null)
    }

    /** Sources and references („Fundstellen“): what is cited, where it is from and – when there is one – its link. */
    data class Sources(val entries: List<Entry>, val heading: String = "Quellen") : StudioBlock {
        data class Entry(val label: String, val title: String, val link: String? = null)
    }

    /** What follows starts on a new page (in a presentation: on a new slide without a heading). */
    data object PageBreak : StudioBlock

    // ── Elements of a written submission (§ 75 ZPO) ──────────────────────────────────────────────────────────────

    /**
     * The head of a submission: the court, the parties with their role in the case, the subject of the dispute and
     * what kind of submission it is (§ 75 Z 1 ZPO). The studio prints what it is given; [StudioLegalCheck] names
     * what the statute asks for and is missing. [caseNumber] stays null for a first submission.
     */
    data class LegalCaption(
        val court: String,
        val parties: List<Party>,
        val subject: String,
        val documentTitle: String,
        val caseNumber: String? = null,
        /** Printed under the title, e.g. how many copies and enclosures are handed in – the caller's words. */
        val filingNote: String? = null
    ) : StudioBlock {
        /**
         * [role]: the party's position in the case. [occupation] and [birthDateOrRegister] (date of birth, or the
         * register number of an entity) are named „soweit bekannt“ by the statute; [residence] is asked for.
         */
        data class Party(val role: String, val name: String, val residence: String? = null,
                         val occupation: String? = null, val birthDateOrRegister: String? = null,
                         val representative: String? = null)
    }

    /** The requests of the submission, numbered in the order given. */
    data class LegalRequests(val heading: String, val requests: List<StudioText>, val introduction: String? = null) : StudioBlock

    /** The enclosures with their designation and whether each is attached as original or copy (§ 75 Z 2 ZPO). */
    data class LegalEnclosures(val entries: List<Enclosure>, val heading: String = "Beilagenverzeichnis") : StudioBlock {
        data class Enclosure(val mark: String, val description: String, val original: Boolean)
    }

    /**
     * The place for the signature (§ 75 Z 3 ZPO). The studio never signs: it prints place, date, a line and under it
     * who has to sign there.
     */
    data class LegalSignature(val place: String, val signer: String, val role: String? = null) : StudioBlock
}

/** Why a document is not rendered, in the owner's language, with the place it concerns. */
internal data class StudioProblem(val where: String, val text: String) {
    override fun toString(): String = "$where: $text"
}

/**
 * The bounds of a document. A document that breaks one is refused with the reason instead of being cut silently:
 * what the owner reads in the PDF must be what was handed in.
 */
internal object StudioRules {
    const val MAX_BLOCKS = 400
    const val MAX_TITLE = 200
    const val MAX_LINE = 300
    const val MAX_TEXT = 20_000
    const val MAX_TOTAL_TEXT = 600_000
    const val MAX_LIST_ITEMS = 200
    const val MAX_TABLE_COLUMNS = 10
    const val MAX_TABLE_ROWS = 300
    const val MAX_CELL = 2_000
    const val MAX_FIGURES = 6
    const val MAX_FIGURE_VALUE = 24
    const val MAX_SOURCES = 200
    const val MAX_LINK = 2_000
    const val MAX_IMAGES = 40
    const val MAX_IMAGE_BYTES = 4 * 1024 * 1024
    const val MAX_IMAGE_TOTAL_BYTES = 16 * 1024 * 1024
    const val MAX_CHARTS = 40
    const val MAX_PARTIES = 20
    const val MAX_ENCLOSURES = 200

    /** Empty when [document] may be rendered. */
    fun problems(document: StudioDocument): List<StudioProblem> {
        val found = ArrayList<StudioProblem>()
        var total = 0L
        var images = 0
        var imageBytes = 0L
        var charts = 0
        fun add(where: String, text: String) { if (found.size < MAX_REPORTED) found += StudioProblem(where, text) }
        fun text(where: String, what: String, value: String?, max: Int, required: Boolean) {
            if (value == null) { if (required) add(where, "$what fehlt."); return }
            total += value.length
            if (value.length > max) add(where, "$what ist mit ${value.length} Zeichen länger als erlaubt ($max).")
            else if (required && StudioMarkup.clean(value).isEmpty()) add(where, "$what ist leer.")
        }
        fun rich(where: String, what: String, value: StudioText, max: Int) {
            if (value.runs.size > MAX_RUNS) { add(where, "$what besteht aus zu vielen Textstücken (${value.runs.size}, erlaubt $MAX_RUNS)."); return }
            val length = value.runs.sumOf { it.text.length.toLong() }
            total += length
            if (length > max) add(where, "$what ist mit $length Zeichen länger als erlaubt ($max).")
            else if (StudioMarkup.clean(value.plain).isEmpty()) add(where, "$what ist leer.")
            if (value.runs.any { (it.link?.length ?: 0) > MAX_LINK }) add(where, "$what enthält einen Verweis, der länger als $MAX_LINK Zeichen ist.")
        }

        // The parts of a submission are only laid out by the sheet of the legal template; elsewhere they would print unstyled.
        fun legalOnly(where: String, what: String) {
            if (document.template != StudioTemplate.LEGAL_BRIEF) add(where, "$what nur in die Vorlage „${StudioTemplate.LEGAL_BRIEF.label}“.")
        }

        text("Dokument", "Der Titel", document.title, MAX_TITLE, required = true)
        text("Dokument", "Der Untertitel", document.subtitle, MAX_LINE, required = false)
        text("Dokument", "Die Angabe zum Verfasser", document.author, MAX_LINE, required = false)
        text("Dokument", "Das Zeichen in der Fußzeile", document.reference, MAX_LINE, required = false)
        if (document.blocks.isEmpty()) add("Dokument", "Es gibt keinen Inhalt unter dem Titel.")
        if (document.blocks.size > MAX_BLOCKS) {
            add("Dokument", "Das Dokument hat ${document.blocks.size} Bausteine, erlaubt sind $MAX_BLOCKS.")
            return found
        }
        document.blocks.forEachIndexed { index, block ->
            val where = "Baustein ${index + 1} (${name(block)})"
            when (block) {
                is StudioBlock.Heading -> {
                    text(where, "Die Überschrift", block.text, MAX_LINE, required = true)
                    if (block.level !in 1..3) add(where, "Die Gliederungsebene ${block.level} gibt es nicht (1 bis 3).")
                }
                is StudioBlock.Paragraph -> rich(where, "Der Absatz", block.text, MAX_TEXT)
                is StudioBlock.Bullets -> {
                    if (block.items.isEmpty()) add(where, "Die Liste ist leer.")
                    if (block.items.size > MAX_LIST_ITEMS) add(where, "Die Liste hat ${block.items.size} Punkte, erlaubt sind $MAX_LIST_ITEMS.")
                    else block.items.forEachIndexed { item, value -> rich(where, "Punkt ${item + 1}", value, MAX_TEXT) }
                }
                is StudioBlock.Table -> table(where, block, ::add) { total += it }
                is StudioBlock.Chart -> {
                    charts++
                    StudioChartRules.problems(block.chart).forEach { add(where, it) }
                    total += block.chart.title.length + block.chart.categories.sumOf { it.length } + block.chart.series.sumOf { it.name.length }
                }
                is StudioBlock.Image -> {
                    images++
                    imageBytes += block.image.bytes.size
                    if (block.image.bytes.isEmpty()) add(where, "Das Bild ist leer.")
                    else if (block.image.bytes.size > MAX_IMAGE_BYTES) add(where, "Das Bild ist mit ${(block.image.bytes.size + 1023) / 1024} KB größer als erlaubt (${MAX_IMAGE_BYTES / 1024} KB).")
                    else if (!block.image.matchesFormat()) add(where, "Die Bilddaten sind kein ${block.image.format.name}-Bild.")
                    text(where, "Die Bildbeschreibung", block.image.description, MAX_LINE, required = true)
                    text(where, "Die Bildunterschrift", block.caption, MAX_CELL, required = false)
                }
                is StudioBlock.Quote -> {
                    text(where, "Das Zitat", block.text, MAX_TEXT, required = true)
                    text(where, "Die Quelle des Zitats", block.source, MAX_LINE, required = false)
                }
                is StudioBlock.KeyFigures -> {
                    if (block.figures.isEmpty()) add(where, "Es ist keine Kennzahl angegeben.")
                    if (block.figures.size > MAX_FIGURES) add(where, "Es sind ${block.figures.size} Kennzahlen, in eine Reihe passen höchstens $MAX_FIGURES.")
                    else block.figures.forEachIndexed { figure, value ->
                        text(where, "Der Wert der Kennzahl ${figure + 1}", value.value, MAX_FIGURE_VALUE, required = true)
                        text(where, "Die Bezeichnung der Kennzahl ${figure + 1}", value.label, MAX_LINE, required = true)
                        text(where, "Die Anmerkung der Kennzahl ${figure + 1}", value.note, MAX_LINE, required = false)
                    }
                }
                is StudioBlock.Sources -> {
                    text(where, "Die Überschrift", block.heading, MAX_LINE, required = true)
                    if (block.entries.isEmpty()) add(where, "Es ist keine Quelle angegeben.")
                    if (block.entries.size > MAX_SOURCES) add(where, "Es sind ${block.entries.size} Quellen, erlaubt sind $MAX_SOURCES.")
                    else block.entries.forEachIndexed { entry, value ->
                        text(where, "Die Herkunft der Quelle ${entry + 1}", value.label, MAX_LINE, required = true)
                        text(where, "Der Titel der Quelle ${entry + 1}", value.title, MAX_CELL, required = true)
                        text(where, "Der Verweis der Quelle ${entry + 1}", value.link, MAX_LINK, required = false)
                    }
                }
                StudioBlock.PageBreak -> Unit
                is StudioBlock.LegalCaption -> {
                    legalOnly(where, "Ein Schriftsatzkopf gehört")
                    if (index != 0) add(where, "Der Schriftsatzkopf steht an der Spitze des Schriftsatzes (§ 58 Abs. 5 Geo) und muss der erste Baustein sein.")
                    text(where, "Die Bezeichnung des Gerichts", block.court, MAX_CELL, required = false)
                    text(where, "Die Geschäftszahl", block.caseNumber, MAX_LINE, required = false)
                    text(where, "Der Streitgegenstand", block.subject, MAX_CELL, required = false)
                    text(where, "Die Bezeichnung des Schriftsatzes", block.documentTitle, MAX_LINE, required = true)
                    text(where, "Der Einbringungsvermerk", block.filingNote, MAX_CELL, required = false)
                    if (block.parties.size > MAX_PARTIES) add(where, "Es sind ${block.parties.size} Parteien, erlaubt sind $MAX_PARTIES.")
                    else block.parties.forEachIndexed { party, value ->
                        val who = "Partei ${party + 1}"
                        text(where, "Die Parteistellung der $who", value.role, MAX_LINE, required = false)
                        text(where, "Der Name der $who", value.name, MAX_LINE, required = false)
                        text(where, "Der Wohnort der $who", value.residence, MAX_CELL, required = false)
                        text(where, "Die Beschäftigung der $who", value.occupation, MAX_LINE, required = false)
                        text(where, "Geburtsdatum oder Firmenbuchnummer der $who", value.birthDateOrRegister, MAX_LINE, required = false)
                        text(where, "Der Vertreter der $who", value.representative, MAX_CELL, required = false)
                    }
                }
                is StudioBlock.LegalRequests -> {
                    legalOnly(where, "Anträge in Schriftsatzform gehören")
                    text(where, "Die Überschrift", block.heading, MAX_LINE, required = true)
                    text(where, "Die Einleitung", block.introduction, MAX_TEXT, required = false)
                    if (block.requests.isEmpty()) add(where, "Es ist kein Antrag angegeben.")
                    if (block.requests.size > MAX_LIST_ITEMS) add(where, "Es sind ${block.requests.size} Anträge, erlaubt sind $MAX_LIST_ITEMS.")
                    else block.requests.forEachIndexed { request, value -> rich(where, "Antrag ${request + 1}", value, MAX_TEXT) }
                }
                is StudioBlock.LegalEnclosures -> {
                    legalOnly(where, "Ein Beilagenverzeichnis gehört")
                    text(where, "Die Überschrift", block.heading, MAX_LINE, required = true)
                    if (block.entries.isEmpty()) add(where, "Das Beilagenverzeichnis ist leer.")
                    if (block.entries.size > MAX_ENCLOSURES) add(where, "Es sind ${block.entries.size} Beilagen, erlaubt sind $MAX_ENCLOSURES.")
                    else block.entries.forEachIndexed { entry, value ->
                        text(where, "Die Bezeichnung der Beilage ${entry + 1}", value.mark, MAX_FIGURE_VALUE, required = true)
                        text(where, "Die Beschreibung der Beilage ${entry + 1}", value.description, MAX_CELL, required = true)
                    }
                }
                is StudioBlock.LegalSignature -> {
                    legalOnly(where, "Eine Unterschriftszeile gehört")
                    text(where, "Der Ort", block.place, MAX_LINE, required = true)
                    text(where, "Wer unterschreibt", block.signer, MAX_LINE, required = true)
                    text(where, "Die Funktion", block.role, MAX_LINE, required = false)
                }
            }
        }
        if (images > MAX_IMAGES) add("Dokument", "Das Dokument enthält $images Bilder, erlaubt sind $MAX_IMAGES.")
        if (imageBytes > MAX_IMAGE_TOTAL_BYTES) add("Dokument", "Die Bilder sind zusammen ${(imageBytes + 1024 * 1024 - 1) / (1024 * 1024)} MB groß, erlaubt sind ${MAX_IMAGE_TOTAL_BYTES / (1024 * 1024)} MB.")
        if (charts > MAX_CHARTS) add("Dokument", "Das Dokument enthält $charts Diagramme, erlaubt sind $MAX_CHARTS.")
        if (total > MAX_TOTAL_TEXT) add("Dokument", "Der Text ist mit $total Zeichen länger als erlaubt ($MAX_TOTAL_TEXT).")
        return found
    }

    private fun table(where: String, table: StudioBlock.Table, add: (String, String) -> Unit, count: (Long) -> Unit) {
        val columns = table.columns.size
        if (columns == 0) { add(where, "Die Tabelle hat keine Spalten."); return }
        if (columns > MAX_TABLE_COLUMNS) { add(where, "Die Tabelle hat $columns Spalten, erlaubt sind $MAX_TABLE_COLUMNS."); return }
        if (table.rows.isEmpty()) add(where, "Die Tabelle hat keine Zeilen.")
        if (table.rows.size > MAX_TABLE_ROWS) { add(where, "Die Tabelle hat ${table.rows.size} Zeilen, erlaubt sind $MAX_TABLE_ROWS."); return }
        table.columns.forEachIndexed { index, column ->
            count(column.title.length.toLong())
            if (column.title.length > MAX_LINE) add(where, "Die Überschrift der Spalte ${index + 1} ist länger als $MAX_LINE Zeichen.")
        }
        table.rows.forEachIndexed { index, row ->
            if (row.size != columns) add(where, "Zeile ${index + 1} hat ${row.size} ${if (row.size == 1) "Zelle" else "Zellen"}, die Tabelle hat $columns ${if (columns == 1) "Spalte" else "Spalten"}.")
            row.forEach { cell ->
                count(cell.length.toLong())
                if (cell.length > MAX_CELL) add(where, "Eine Zelle in Zeile ${index + 1} ist länger als $MAX_CELL Zeichen.")
            }
        }
        table.caption?.let {
            count(it.length.toLong())
            if (it.length > MAX_CELL) add(where, "Die Tabellenunterschrift ist länger als $MAX_CELL Zeichen.")
        }
    }

    private fun name(block: StudioBlock): String = when (block) {
        is StudioBlock.Heading -> "Überschrift"
        is StudioBlock.Paragraph -> "Absatz"
        is StudioBlock.Bullets -> "Liste"
        is StudioBlock.Table -> "Tabelle"
        is StudioBlock.Chart -> "Diagramm"
        is StudioBlock.Image -> "Bild"
        is StudioBlock.Quote -> "Zitat"
        is StudioBlock.KeyFigures -> "Kennzahlen"
        is StudioBlock.Sources -> "Quellen"
        StudioBlock.PageBreak -> "Seitenwechsel"
        is StudioBlock.LegalCaption -> "Schriftsatzkopf"
        is StudioBlock.LegalRequests -> "Anträge"
        is StudioBlock.LegalEnclosures -> "Beilagen"
        is StudioBlock.LegalSignature -> "Unterschrift"
    }

    private const val MAX_RUNS = 400
    /** A hostile document must not produce an endless list of complaints either. */
    const val MAX_REPORTED = 40
}

/**
 * What § 75 ZPO asks every written submission to contain, held against a document of the legal template. The
 * wording follows the statute (RIS, Fassung vom 18.12.2026); the check only says what is absent in the model – it
 * does not judge the content and replaces no lawyer.
 */
internal object StudioLegalCheck {
    /** [rule] is the provision the finding rests on. */
    data class Finding(val rule: String, val text: String)

    const val Z1 = "§ 75 Z 1 ZPO"
    const val Z2 = "§ 75 Z 2 ZPO"
    const val Z3 = "§ 75 Z 3 ZPO"

    fun findings(document: StudioDocument): List<Finding> {
        if (document.template != StudioTemplate.LEGAL_BRIEF) return emptyList()
        val found = ArrayList<Finding>()
        fun blank(value: String?) = value == null || StudioMarkup.clean(value).isEmpty()
        val caption = document.blocks.filterIsInstance<StudioBlock.LegalCaption>().firstOrNull()
        if (caption == null) {
            found += Finding(Z1, "Der Schriftsatzkopf fehlt: Bezeichnung des Gerichtes, der Parteien und des Streitgegenstandes.")
        } else {
            if (blank(caption.court)) found += Finding(Z1, "Die Bezeichnung des Gerichtes fehlt.")
            if (caption.parties.isEmpty()) found += Finding(Z1, "Die Parteien sind nicht bezeichnet.")
            caption.parties.forEachIndexed { index, party ->
                val who = StudioMarkup.clean(party.name).ifEmpty { "Partei ${index + 1}" }
                if (blank(party.name)) found += Finding(Z1, "Partei ${index + 1}: Vor- und Zuname (oder die Bezeichnung des Rechtsträgers) fehlen.")
                if (blank(party.role)) found += Finding(Z1, "$who: Die Parteistellung fehlt.")
                if (blank(party.residence)) found += Finding(Z1, "$who: Der Wohnort fehlt.")
            }
            if (blank(caption.subject)) found += Finding(Z1, "Die Bezeichnung des Streitgegenstandes fehlt.")
        }
        if (document.blocks.none { it is StudioBlock.LegalEnclosures })
            found += Finding(Z2, "Es sind keine Beilagen bezeichnet. Werden Beilagen angeschlossen, sind sie mit ihrer Zahl und der Angabe „Urschrift“ oder „Abschrift“ anzuführen.")
        if (document.blocks.none { it is StudioBlock.LegalSignature })
            found += Finding(Z3, "Der Platz für die Unterschrift der Partei, ihres Vertreters oder – im Anwaltsprozess – des Rechtsanwalts fehlt.")
        return found
    }
}
