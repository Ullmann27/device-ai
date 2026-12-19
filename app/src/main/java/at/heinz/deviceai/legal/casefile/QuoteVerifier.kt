package at.heinz.deviceai.legal.casefile

import at.heinz.deviceai.cognitive.DocumentParagraphs
import java.text.Normalizer

/**
 * Decides whether a passage stands word for word in a paper, and where.
 *
 * The rule of the case file is that a verbatim quote counts only when it is identical to the source. A model's claim
 * that it copied a passage is worth nothing; this check is the only way a quote gets into the file, and the place
 * reference (page, paragraph) is computed here, never taken from a model.
 *
 * What counts as identical: the same characters in the same order, where layout does not count –
 *  - any run of blanks and line ends is one blank, invisible characters (soft hyphen, zero width) do not exist;
 *  - a word that the page breaks at the end of a line („Zah-⏎lung“) may be quoted in one piece. This is reported
 *    separately ([Match.VERBATIM_ACROSS_LINE_BREAK]).
 * Nothing else is forgiven: no other capitals, no missing or added word, no ellipsis, no "close enough".
 * One near miss is recognised and repaired from the source: a passage copied with other quotation marks,
 * apostrophes or dashes than the page has ([Match.SPELLING_DIFFERS]). It is not verbatim as written, but the page's
 * own wording is returned so that the caller can keep that instead.
 *
 * Bounded: quote length, places returned and the work of the tolerant search have limits; when a limit is reached
 * the answer is "not verified", never "verified".
 */
internal object QuoteVerifier {
    enum class Match {
        /** The passage stands on the page as quoted. */
        VERBATIM,
        /** As [VERBATIM], with at least one word that the page breaks at a line end. */
        VERBATIM_ACROSS_LINE_BREAK,
        /** Only quotation marks, apostrophes or dashes differ; [Place.sourceText] is the page's own wording. */
        SPELLING_DIFFERS,
        NOT_FOUND,
        /** Too short, too long or without words: not a passage that can identify a place. */
        UNUSABLE,
        /** The tolerant search ran out of its work budget; treated as not verified. */
        BUDGET_EXCEEDED
    }

    /** [sourceText]: the passage as the page has it (blanks normalised). */
    data class Place(val page: Int, val paragraph: Int?, val paragraphExact: Boolean, val sourceText: String)

    data class Result(val match: Match, val places: List<Place>, val quote: String) {
        val verbatim: Boolean get() = match == Match.VERBATIM || match == Match.VERBATIM_ACROSS_LINE_BREAK
    }

    const val MIN_QUOTE = 15
    const val MAX_QUOTE = 500
    const val MIN_WORDS = 3
    const val MAX_PLACES = 8
    /** Character comparisons the tolerant search may spend on one quote over all pages. */
    const val WORK_BUDGET = 3_000_000

    /**
     * One page prepared for comparison. [lines]: blanks normalised, a run of blanks that contains a line end is one
     * `\n`. [flat]: the same with every `\n` as a blank – same length, same indices. [paragraphs]: the running text
     * of the page as the app's paragraph reader counts it, each normalised to one line.
     */
    class PageText internal constructor(val lines: String, val flat: String, val paragraphs: List<String>, val paragraphsExact: Boolean)

    fun pageText(raw: String): PageText {
        val lines = normalise(raw, keepLines = true)
        val split = DocumentParagraphs.of(raw)
        return PageText(lines, lines.replace('\n', ' '), split.paragraphs.map { normalise(it, keepLines = false) }, split.exact)
    }

    /** [text] with layout taken out: NFC, invisible characters dropped, every run of blanks one blank, trimmed. */
    fun canonical(text: String): String = normalise(text, keepLines = false)

    /**
     * Searches [quote] in [document], on [pages] (1-based, default: all). Places are in page order, at most
     * [MAX_PLACES]. The strictest reading that finds the passage decides the [Match].
     */
    fun verify(quote: String, document: CaseDocument, pages: IntRange = 1..document.pages.size): Result {
        if (quote.length > MAX_QUOTE * 4) return Result(Match.UNUSABLE, emptyList(), "")
        val wanted = canonical(quote)
        if (wanted.length !in MIN_QUOTE..MAX_QUOTE || words(wanted) < MIN_WORDS) return Result(Match.UNUSABLE, emptyList(), wanted)
        val range = maxOf(pages.first, 1)..minOf(pages.last, document.pages.size)
        if (range.isEmpty()) return Result(Match.NOT_FOUND, emptyList(), wanted)

        val exact = collect(document, range) { page -> allIndexesOf(page.flat, wanted).map { it until it + wanted.length } }
        if (exact.isNotEmpty()) return Result(Match.VERBATIM, places(document, exact, wanted, Mode.EXACT), wanted)

        val budget = Budget(WORK_BUDGET)
        val broken = try {
            collect(document, range) { page -> if (page.lines.contains("-\n")) tolerant(page.lines, wanted, '\n', budget) else emptyList() }
        } catch (_: BudgetExceeded) {
            return Result(Match.BUDGET_EXCEEDED, emptyList(), wanted)
        }
        if (broken.isNotEmpty()) return Result(Match.VERBATIM_ACROSS_LINE_BREAK, places(document, broken, wanted, Mode.LINE_BREAK), wanted)

        val folded = fold(wanted)
        val spelled = collect(document, range) { page -> allIndexesOf(fold(page.flat), folded).map { it until it + folded.length } }
        if (spelled.isNotEmpty()) return Result(Match.SPELLING_DIFFERS, places(document, spelled, wanted, Mode.SOURCE_SPELLING), wanted)
        return Result(Match.NOT_FOUND, emptyList(), wanted)
    }

    /**
     * The invariant of [CaseFile]: the places of [quote] on [page] of [document] when it stands there word for word
     * and in its normal form – as it is, or, when [acrossLineBreak] says so, with a word the page breaks at a line
     * end. Empty when it does not stand there in exactly that reading.
     */
    fun placesOn(quote: String, document: CaseDocument, page: Int, acrossLineBreak: Boolean): List<Place> {
        if (page !in 1..document.pages.size) return emptyList()
        val result = verify(quote, document, page..page)
        val stands = result.quote == quote && when (result.match) {
            Match.VERBATIM -> !acrossLineBreak
            Match.VERBATIM_ACROSS_LINE_BREAK -> acrossLineBreak
            else -> false
        }
        return if (stands) result.places else emptyList()
    }

    fun standsOn(quote: String, document: CaseDocument, page: Int, acrossLineBreak: Boolean): Boolean =
        placesOn(quote, document, page, acrossLineBreak).isNotEmpty()

    private enum class Mode { EXACT, LINE_BREAK, SOURCE_SPELLING }

    private class Found(val page: Int, val range: IntRange)

    private fun collect(document: CaseDocument, pages: IntRange, find: (PageText) -> List<IntRange>): List<Found> {
        val found = ArrayList<Found>()
        for (page in pages) {
            for (range in find(document.comparable[page - 1])) {
                found.add(Found(page, range))
                if (found.size >= MAX_PLACES) return found
            }
        }
        return found
    }

    /** One place per paragraph the passage stands in; a passage outside every paragraph has the page as its place. */
    private fun places(document: CaseDocument, found: List<Found>, wanted: String, mode: Mode): List<Place> {
        val places = ArrayList<Place>()
        for (page in found.map { it.page }.distinct()) {
            val text = document.comparable[page - 1]
            val onPage = found.filter { it.page == page }
            val sourceText = text.flat.substring(onPage.first().range.first, onPage.first().range.last + 1)
            val inParagraphs = text.paragraphs.withIndex().filter { (_, paragraph) ->
                when (mode) {
                    Mode.EXACT -> paragraph.contains(wanted)
                    Mode.SOURCE_SPELLING -> fold(paragraph).contains(fold(wanted))
                    // The paragraph reader joins lines with a blank, so the broken word reads "Zah- lung" there.
                    Mode.LINE_BREAK -> paragraph.contains("- ") &&
                        runCatching { tolerant(paragraph, wanted, ' ', Budget(WORK_BUDGET / 10)).isNotEmpty() }.getOrDefault(false)
                }
            }
            if (inParagraphs.isEmpty()) places.add(Place(page, null, true, sourceText))
            else inParagraphs.forEach { (index, _) -> places.add(Place(page, index + 1, text.paragraphsExact, sourceText)) }
        }
        return places.take(MAX_PLACES)
    }

    private fun allIndexesOf(text: String, wanted: String): List<Int> {
        val indexes = ArrayList<Int>()
        var from = text.indexOf(wanted)
        while (from >= 0 && indexes.size < MAX_PLACES) {
            indexes.add(from)
            from = text.indexOf(wanted, from + wanted.length)
        }
        return indexes
    }

    private class BudgetExceeded : RuntimeException() {
        override fun fillInStackTrace(): Throwable = this
    }

    private class Budget(var left: Int) {
        fun spend() { if (--left < 0) throw BudgetExceeded() }
    }

    /**
     * Places where [wanted] stands in [text] when a word broken at a line end may be read in one piece. A break is a
     * hyphen between two letters that is followed by [gap] (the line end, or the blank the paragraph reader put
     * there). At a break the quote may go on in three ways: with the hyphen and the gap as written („Vor- und
     * Zuname“), with the hyphen alone („Hans-⏎Peter“ quoted as „Hans-Peter“), or – before a small letter – with
     * neither („Zah-⏎lung“ quoted as „Zahlung“). Only matches that use one of the last two are returned; the plain
     * reading is the exact search's business.
     */
    private fun tolerant(text: String, wanted: String, gap: Char, budget: Budget): List<IntRange> {
        val breaks = ArrayList<Int>()
        for (index in 1 until text.length - 2) if (isBreak(text, index, gap)) breaks.add(index)
        val found = ArrayList<IntRange>()
        var start = 0
        var next = 0
        while (start < text.length && found.size < MAX_PLACES) {
            budget.spend()
            while (next < breaks.size && breaks[next] < start) next++
            if (next == breaks.size) break
            // A match from here can only read a break in one piece if the break lies inside its first characters.
            if (breaks[next] >= start + wanted.length) { start = breaks[next] - wanted.length + 1; continue }
            if (same(text[start], wanted[0])) {
                val end = matchAcrossBreaks(text, start, wanted, gap, budget)
                if (end > start) { found.add(start until end); start = end; continue }
            }
            start++
        }
        return found
    }

    /** A hyphen between two letters with [gap] after it: the place where a page may have broken a word. */
    private fun isBreak(text: String, index: Int, gap: Char): Boolean =
        text[index] == '-' && index > 0 && index + 2 < text.length && text[index - 1].isLetter() &&
            text[index + 1] == gap && text[index + 2].isLetter()

    /** End (exclusive) of a match of [wanted] at [start] that reads at least one break in one piece, or -1. */
    private fun matchAcrossBreaks(text: String, start: Int, wanted: String, gap: Char, budget: Budget): Int {
        // Depth-first over the few places where the reading can fork; a state that was tried once is not tried again.
        val pending = ArrayDeque<LongArray>()
        val failed = HashSet<Long>()
        pending.addLast(longArrayOf(start.toLong(), 0L, 0L))
        while (pending.isNotEmpty()) {
            val state = pending.removeLast()
            var i = state[0].toInt()
            var j = state[1].toInt()
            val joined = state[2] == 1L
            while (true) {
                budget.spend()
                if (j == wanted.length) { if (joined) return i else break }
                if (i >= text.length) break
                if (isBreak(text, i, gap)) {
                    // Between two breaks a reading cannot fork, so remembering the states at breaks bounds the search.
                    if (!failed.add((i.toLong() shl 21) or (j.toLong() shl 1) or (if (joined) 1L else 0L))) break
                    // The hyphen belongs to the word, only the line end is layout.
                    if (wanted[j] == '-' && j + 1 < wanted.length && wanted[j + 1] == text[i + 2])
                        pending.addLast(longArrayOf(i + 2L, j + 1L, 1L))
                    // The hyphen is layout too: the word goes on in small letters.
                    if (j > 0 && wanted[j - 1].isLetter() && text[i + 2].isLowerCase() && wanted[j] == text[i + 2])
                        pending.addLast(longArrayOf(i + 2L, j.toLong(), 1L))
                }
                if (!same(text[i], wanted[j])) break
                i++; j++
            }
        }
        return -1
    }

    /** A line end in the page is a blank in the quote. */
    private fun same(source: Char, quoted: Char): Boolean = source == quoted || (source == '\n' && quoted == ' ')

    private fun words(text: String): Int = text.split(' ').count { word -> word.any { it.isLetterOrDigit() } }

    /** Quotation marks, apostrophes and dashes in one form each; one character stays one character. */
    private fun fold(text: String): String {
        var changed: CharArray? = null
        for (index in text.indices) {
            val folded = when (text[index]) {
                '„', '“', '”', '‟', '«', '»', '″' -> '"'
                '‚', '‘', '’', '‛', '‹', '›', '′', '´', '`' -> '\''
                '–', '—', '‐', '‑', '‒', '−' -> '-'
                else -> continue
            }
            if (changed == null) changed = text.toCharArray()
            changed[index] = folded
        }
        return changed?.let { String(it) } ?: text
    }

    private fun normalise(text: String, keepLines: Boolean): String {
        val composed = if (Normalizer.isNormalized(text, Normalizer.Form.NFC)) text else Normalizer.normalize(text, Normalizer.Form.NFC)
        val out = StringBuilder(composed.length)
        var blank = false
        var lineEnd = false
        for (ch in composed) {
            when {
                ch == '\u00AD' || ch == '\u200B' || ch == '\u200C' || ch == '\u200D' || ch == '\u2060' || ch == '\uFEFF' -> Unit
                ch == '\n' || ch == '\r' || ch == '\u000B' || ch == '\u000C' || ch == '\u0085' || ch == '\u2028' || ch == '\u2029' -> {
                    blank = true; lineEnd = true
                }
                ch.isWhitespace() || Character.isSpaceChar(ch) || ch.isISOControl() -> blank = true
                else -> {
                    if (blank && out.isNotEmpty()) out.append(if (lineEnd && keepLines) '\n' else ' ')
                    blank = false; lineEnd = false
                    out.append(ch)
                }
            }
        }
        return out.toString()
    }
}
