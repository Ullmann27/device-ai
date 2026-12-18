package at.heinz.deviceai.legal.casefile

import at.heinz.deviceai.lanes.OwnerAreaDeviceJob
import at.heinz.deviceai.lanes.OwnerAreaDocument
import at.heinz.deviceai.lanes.OwnerAreaPage
import java.text.Normalizer
import java.time.LocalDate
import java.util.concurrent.CancellationException

/**
 * A paper the owner read in this conversation, as the checks below search it: his name for it and its pages.
 * What was not searched is said with every answer: [kept] pages came from the text the reader kept when the paper was
 * opened (it may be shortened), [withoutText] pages have no text layer, [unreadable] pages could not be read, and
 * after [cutAfter] nothing was read (the bounds of [CaseDocument]).
 */
internal class SessionPaper(val name: String, val document: CaseDocument, val kept: List<Int> = emptyList(),
                            val withoutText: List<Int> = emptyList(), val unreadable: List<Int> = emptyList(),
                            val cutAfter: Int? = null)

/**
 * The papers of this conversation read page by page for a check without a model (a quote, the dates): every page
 * from the file where it can be read again. [left]: papers without one page of text, by name.
 */
internal object SessionReading {
    class Read(val papers: List<SessionPaper>, val left: List<String>)

    fun read(job: OwnerAreaDeviceJob, documents: List<OwnerAreaDocument>, label: String): Read {
        val papers = ArrayList<SessionPaper>()
        val left = ArrayList<String>()
        for ((index, document) in documents.withIndex()) {
            val count = document.pageCount.coerceIn(0, CaseDocument.MAX_PAGES)
            val pages = ArrayList<String>()
            val kept = ArrayList<Int>()
            val withoutText = ArrayList<Int>()
            val unreadable = ArrayList<Int>()
            var total = 0
            var cutAfter: Int? = if (document.pageCount > CaseDocument.MAX_PAGES) CaseDocument.MAX_PAGES else null
            for (page in 1..count) {
                if (job.cancelled()) throw CancellationException("gestoppt")
                if (page == 1 || page % 10 == 0) job.step("$label · Dokument ${index + 1} von ${documents.size}, Seite $page von $count")
                val text = when (val read = job.readPage(document, page)) {
                    is OwnerAreaPage.Text -> { if (!read.fromFile) kept.add(page); read.text.take(CaseDocument.MAX_PAGE_CHARS) }
                    OwnerAreaPage.NoText -> { withoutText.add(page); "" }
                    is OwnerAreaPage.Unreadable -> { unreadable.add(page); "" }
                }
                if (total + text.length > CaseDocument.MAX_DOCUMENT_CHARS) { cutAfter = page - 1; break }
                pages.add(text)
                total += text.length
            }
            if (pages.none { it.isNotBlank() }) { left.add(document.name); continue }
            val paper = CaseDocument("D${index + 1}", DocumentKind.OTHER, "DR", null, pages)
            papers.add(SessionPaper(document.name, paper, kept, withoutText, unreadable, cutAfter))
        }
        return Read(papers, left)
    }

    /** The papers of a built case file, read for it already. */
    fun of(outcome: CaseFileBuilder.Outcome): Read = Read(outcome.papers.map { paper ->
        SessionPaper(paper.entry.name, paper.document, paper.kept, paper.withoutText, paper.unreadable, paper.cutAfter)
    }, emptyList())
}

/**
 * Whether a passage the owner says stands in the papers of this conversation, and where – without any model.
 *
 * The verdict is [QuoteVerifier]'s: word for word, or only with other quotation marks or dashes. A spoken passage
 * rarely carries the paper's commas and capitals, so one more search is made and reported as what it is: the same
 * words in the same order with other capitals or punctuation ([Verdict.LOOSELY]) – then the paper's own wording is
 * given, never the owner's as if it stood there.
 */
internal object QuoteCheck {
    enum class Verdict { VERBATIM, SPELLING_DIFFERS, LOOSELY, NOT_FOUND, UNUSABLE, NOT_CHECKED }

    /** [places] on [paper]; [acrossLineBreak]: a word of the passage is broken at a line end there. */
    class Hit(val paper: SessionPaper, val places: List<QuoteVerifier.Place>, val acrossLineBreak: Boolean)

    class Result(val verdict: Verdict, val quote: String, val hits: List<Hit>)

    fun check(quote: String, papers: List<SessionPaper>): Result {
        val wanted = QuoteVerifier.canonical(quote.take(QuoteVerifier.MAX_QUOTE * 4))
        val words = wanted.split(' ').count { word -> word.any { it.isLetterOrDigit() } }
        if (wanted.length !in QuoteVerifier.MIN_QUOTE..QuoteVerifier.MAX_QUOTE || words < QuoteVerifier.MIN_WORDS)
            return Result(Verdict.UNUSABLE, wanted, emptyList())
        val results = papers.map { it to QuoteVerifier.verify(wanted, it.document) }
        results.filter { it.second.verbatim }.takeIf { it.isNotEmpty() }?.let { found ->
            return Result(Verdict.VERBATIM, wanted, found.map { (paper, result) ->
                Hit(paper, result.places, result.match == QuoteVerifier.Match.VERBATIM_ACROSS_LINE_BREAK) })
        }
        results.filter { it.second.match == QuoteVerifier.Match.SPELLING_DIFFERS }.takeIf { it.isNotEmpty() }?.let { found ->
            return Result(Verdict.SPELLING_DIFFERS, wanted, found.map { (paper, result) -> Hit(paper, result.places, false) })
        }
        val loose = papers.mapNotNull { loosely(wanted, it) }
        if (loose.isNotEmpty()) return Result(Verdict.LOOSELY, wanted, loose)
        val unchecked = results.any { it.second.match == QuoteVerifier.Match.BUDGET_EXCEEDED }
        return Result(if (unchecked) Verdict.NOT_CHECKED else Verdict.NOT_FOUND, wanted, emptyList())
    }

    /** The words of [wanted] in this order on a page of [paper], other capitals and punctuation allowed. */
    private fun loosely(wanted: String, paper: SessionPaper): Hit? {
        val folded = Folded.of(wanted).text
        if (folded.length < QuoteVerifier.MIN_QUOTE || folded.count { it == ' ' } + 1 < QuoteVerifier.MIN_WORDS) return null
        for ((index, raw) in paper.document.pages.withIndex()) {
            if (raw.isBlank()) continue
            val text = if (Normalizer.isNormalized(raw, Normalizer.Form.NFC)) raw else Normalizer.normalize(raw, Normalizer.Form.NFC)
            val page = Folded.of(text)
            var from = page.text.indexOf(folded)
            while (from >= 0) {
                val end = from + folded.length
                val wordStart = from == 0 || page.text[from - 1] == ' '
                val wordEnd = end == page.text.length || page.text[end] == ' '
                if (wordStart && wordEnd) {
                    val source = text.substring(page.origin[from], page.origin[end - 1] + 1)
                    val number = index + 1
                    val places = QuoteVerifier.verify(source, paper.document, number..number).places
                    return Hit(paper, places.ifEmpty { listOf(QuoteVerifier.Place(number, null, true, QuoteVerifier.canonical(source))) }, false)
                }
                from = page.text.indexOf(folded, from + 1)
            }
        }
        return null
    }

    /** Letters and digits in small letters, every other run one blank; [origin]: where each character came from. */
    private class Folded(val text: String, val origin: IntArray) {
        companion object {
            fun of(source: String): Folded {
                val out = StringBuilder(source.length)
                val origin = IntArray(source.length + 1)
                for ((index, char) in source.withIndex()) {
                    when {
                        char == '\u00AD' || char in '\u200B'..'\u200D' || char == '\u2060' || char == '\uFEFF' -> Unit
                        char.isLetterOrDigit() -> { origin[out.length] = index; out.append(char.lowercaseChar()) }
                        out.isNotEmpty() && out.last() != ' ' -> { origin[out.length] = index; out.append(' ') }
                    }
                }
                val text = out.toString().trimEnd()
                return Folded(text, origin.copyOf(text.length.coerceAtLeast(1)))
            }
        }
    }
}

/**
 * Every calendar date that stands literally on the pages of the papers – without a model and without a case file:
 * the date, the paper, the page, the paragraph and the sentence it stands in. Which event the date belongs to is
 * for the reader of that sentence.
 */
internal object PaperDates {
    /** [excerpt]: the sentence around the date as the page has it; [whole]: false when it was cut (marked with „…“). */
    data class Entry(val date: LocalDate, val paper: Int, val name: String, val page: Int, val paragraph: Int?,
                     val paragraphExact: Boolean, val excerpt: String, val whole: Boolean, private val position: Int) {
        val written: String get() = CaseFigures.written(date)
        internal val order: Int get() = position
    }

    const val MAX_ENTRIES = 600
    private const val CHUNK = 3_500
    private const val OVERLAP = 40
    private const val SENTENCE = 220
    private const val AROUND = 90

    fun of(papers: List<SessionPaper>): List<Entry> {
        val entries = ArrayList<Entry>()
        for ((paperIndex, paper) in papers.withIndex()) {
            for ((pageIndex, raw) in paper.document.pages.withIndex()) {
                if (raw.isBlank()) continue
                val flat = QuoteVerifier.canonical(raw)
                // Paragraph by paragraph as the app's paragraph reader counts them (the numbers of QuoteVerifier), so
                // that a sentence never runs into a heading above it.
                val split = at.heinz.deviceai.cognitive.DocumentParagraphs.of(raw)
                val paragraphs = split.paragraphs.map { QuoteVerifier.canonical(it) }
                fun add(text: String, paragraph: Int?) {
                    for ((start, end, date) in datesIn(text)) {
                        val (excerpt, whole) = sentence(text, start, end)
                        val inner = excerpt.removePrefix("…").removeSuffix("…")
                        entries.add(Entry(date, paperIndex, paper.name, pageIndex + 1, paragraph, split.exact, excerpt, whole,
                            flat.indexOf(inner).coerceAtLeast(0)))
                    }
                }
                paragraphs.forEachIndexed { index, text -> add(text, index + 1) }
                // The lines the paragraph reader does not count (a title above the running text) are read on their own.
                raw.lineSequence().map { QuoteVerifier.canonical(it) }
                    .filter { line -> line.isNotEmpty() && paragraphs.none { it.contains(line) } }
                    .forEach { add(it, null) }
            }
        }
        // The same sentence with the same date on several pages of one paper (a running head) is one entry: its first.
        return entries.sortedWith(compareBy<Entry>({ it.date }, { it.paper }, { it.page }, { it.order }))
            .distinctBy { Triple(it.date, it.paper, it.excerpt) }
            .take(MAX_ENTRIES)
    }

    /**
     * The dates of [text] with their start and end. The date reader takes bounded text: [text] in pieces that begin
     * after a blank, each read a little beyond its end so that a date across the cut is read whole – by the piece it
     * begins in.
     */
    private fun datesIn(text: String): List<Triple<Int, Int, LocalDate>> {
        val found = ArrayList<Triple<Int, Int, LocalDate>>()
        var offset = 0
        while (offset < text.length) {
            val limit = if (text.length - offset <= CHUNK) text.length
            else text.lastIndexOf(' ', offset + CHUNK).takeIf { it > offset + CHUNK / 2 }?.plus(1) ?: (offset + CHUNK)
            val chunk = text.substring(offset, minOf(text.length, limit + OVERLAP))
            for (hit in CaseFigures.dates(chunk)) {
                val start = offset + hit.start
                if (start < limit) found.add(Triple(start, offset + hit.end, hit.date))
            }
            offset = limit
        }
        return found
    }

    /** The sentence of [text] around [start]..[end]; longer than [SENTENCE] characters, a window around the date. */
    private fun sentence(text: String, start: Int, end: Int): Pair<String, Boolean> {
        var from = start
        while (from > 0 && !(text[from - 1] == ' ' && from >= 2 && text[from - 2] in ".!?;" && !abbreviation(text, from - 2))) from--
        var to = end
        while (to < text.length && !(text[to] in ".!?;" && (to + 1 == text.length || text[to + 1] == ' ') && !abbreviation(text, to))) to++
        if (to < text.length) to++
        val whole = text.substring(from, to).trim()
        if (whole.length <= SENTENCE) return whole to true
        val left = if (start - AROUND <= from) from
        else text.indexOf(' ', start - AROUND).let { if (it in (start - AROUND) until start) it + 1 else start - AROUND }
        val right = if (end + AROUND >= to) to
        else text.lastIndexOf(' ', end + AROUND).let { if (it > end) it else end + AROUND }
        val cut = text.substring(left, right).trim()
        return ((if (left > from) "…" else "") + cut + (if (right < to) "…" else "")) to false
    }

    /**
     * A dot that ends no sentence: after the day or month of a date („3.“, „12.“), an abbreviation („Abs.“, „S.“,
     * „Nr.“) or an initial. A year ends a sentence („… am 03.02.2025.“).
     */
    private fun abbreviation(text: String, dot: Int): Boolean {
        if (text[dot] != '.') return false
        val before = text.substring(maxOf(0, dot - 6), dot).substringAfterLast(' ')
        return before.isEmpty() || (before.all { it.isDigit() } && before.length <= 2) || before.length == 1 ||
            before.lowercase() in ABBREVIATIONS
    }

    private val ABBREVIATIONS = setOf("abs", "nr", "lit", "vgl", "bzw", "zb", "ca", "dr", "mag", "gem", "art", "rz", "zl", "bzgl", "ivm", "ua", "va")
}
