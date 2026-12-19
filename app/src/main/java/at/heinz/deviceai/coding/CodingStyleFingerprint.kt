package at.heinz.deviceai.coding

enum class CodingNameKind(val label: String) {
    FUNCTION("functions"),
    VARIABLE("variables"),
    CONSTANT("constants"),
    TYPE("types"),
    SELECTOR("class selectors")
}

enum class CodingIndentKind { TABS, SPACES, MIXED, UNKNOWN }
enum class CodingBraceStyle { SAME_LINE, NEXT_LINE, MIXED, UNKNOWN }
enum class CodingLineEnding { LF, CRLF, MIXED, UNKNOWN }
enum class CodingCommentLanguage { GERMAN, ENGLISH, MIXED, UNKNOWN }

/**
 * How the existing code of one language in a project is written, as counts: indentation, line length, brace
 * placement, naming, quotes, semicolons, line endings and the language of the comments.
 *
 * It holds numbers only – no identifier, no comment text, no path. It can therefore be shown, stored and placed in
 * a brief for a cloud model without carrying any source. Fingerprints of several files add up with [plus]; the
 * decisions ([indentKind], [dominantCase] …) are taken from the sums and say "unknown" below a minimum of samples
 * instead of guessing.
 */
data class CodingStyleFingerprint(
    val language: CodingLanguage,
    val files: Int = 0,
    /** Non-blank lines that were measured. */
    val lines: Int = 0,
    val tabIndentedLines: Int = 0,
    val spaceIndentedLines: Int = 0,
    val mixedIndentedLines: Int = 0,
    /** Index = columns one indentation step added (1..8); index 0 is unused. */
    val indentWidthVotes: List<Int> = List(MAX_INDENT_WIDTH + 1) { 0 },
    /** Index = columns of a line, the last bucket collects everything longer. A tab counts [TAB_COLUMNS]. */
    val columnHistogram: List<Int> = List(HISTOGRAM_COLUMNS + 1) { 0 },
    val maxColumns: Int = 0,
    val braceSameLine: Int = 0,
    val braceNextLine: Int = 0,
    val names: Map<CodingNameKind, Map<CodingCase, Int>> = emptyMap(),
    val singleQuoted: Int = 0,
    val doubleQuoted: Int = 0,
    val semicolonLines: Int = 0,
    val noSemicolonLines: Int = 0,
    val lfLines: Int = 0,
    val crlfLines: Int = 0,
    val filesWithFinalNewline: Int = 0,
    val filesWithoutFinalNewline: Int = 0,
    val trailingWhitespaceLines: Int = 0,
    val germanComments: Int = 0,
    val englishComments: Int = 0,
    val otherComments: Int = 0,
    /** Files that were measured only up to a limit, or not at all because they are not text. */
    val incompleteFiles: Int = 0
) {
    init {
        require(indentWidthVotes.size == MAX_INDENT_WIDTH + 1 && columnHistogram.size == HISTOGRAM_COLUMNS + 1)
    }

    val indentKind: CodingIndentKind
        get() {
            val total = sum(tabIndentedLines, spaceIndentedLines, mixedIndentedLines)
            return when {
                total < MIN_SAMPLES -> CodingIndentKind.UNKNOWN
                tabIndentedLines >= total * CLEAR_SHARE -> CodingIndentKind.TABS
                spaceIndentedLines >= total * CLEAR_SHARE -> CodingIndentKind.SPACES
                else -> CodingIndentKind.MIXED
            }
        }

    /**
     * Columns of one indentation step when the code is indented with spaces and the step is clear: the step with the
     * most votes, and only when it holds at least [INDENT_SHARE] of all votes. A plurality without such a majority
     * (two projects with different steps, aligned continuation lines) is "not clear", never a guess.
     */
    val indentWidth: Int?
        get() {
            if (indentKind != CodingIndentKind.SPACES) return null
            // Most votes win; with equal votes the smaller step.
            val best = (1..MAX_INDENT_WIDTH).maxByOrNull { indentWidthVotes[it].toLong() * 16 - it } ?: return null
            val votes = indentWidthVotes[best].toLong()
            val total = indentWidthVotes.sumOf { it.toLong() }
            return best.takeIf { votes >= MIN_VOTES && votes >= total * INDENT_SHARE }
        }

    /**
     * The column 95 % of the measured lines stay within; null without lines, and null when that column lies beyond
     * the histogram ([HISTOGRAM_COLUMNS]) – then it is not known, and [longLines] says so.
     */
    val columnsP95: Int?
        get() {
            val total = columnHistogram.sumOf { it.toLong() }
            if (total == 0L) return null
            val needed = (total * 95 + 99) / 100
            var seen = 0L
            for (columns in 0 until HISTOGRAM_COLUMNS) {
                seen += columnHistogram[columns]
                if (seen >= needed) return columns
            }
            return null
        }

    /** More than 5 % of the measured lines are longer than [HISTOGRAM_COLUMNS] columns. */
    val longLines: Boolean
        get() = columnHistogram.sumOf { it.toLong() } > 0L && columnsP95 == null

    val braceStyle: CodingBraceStyle
        get() {
            val total = sum(braceSameLine, braceNextLine)
            return when {
                total < MIN_SAMPLES -> CodingBraceStyle.UNKNOWN
                braceSameLine >= total * CLEAR_SHARE -> CodingBraceStyle.SAME_LINE
                braceNextLine >= total * CLEAR_SHARE -> CodingBraceStyle.NEXT_LINE
                else -> CodingBraceStyle.MIXED
            }
        }

    /**
     * The style most names of [kind] follow, or null when it is not clear. Single words fit several styles and are
     * not counted; names in no recognisable style count against a clear result.
     */
    fun dominantCase(kind: CodingNameKind): CodingCase? {
        val counts = names[kind].orEmpty().filterKeys { it != CodingCase.LOWER && it != CodingCase.UPPER }
        val total = counts.values.sumOf { it.toLong() }
        if (total < MIN_VOTES) return null
        val best = counts.entries.filter { it.key != CodingCase.OTHER }.maxByOrNull { it.value } ?: return null
        return best.key.takeIf { best.value >= total * NAME_SHARE }
    }

    /** `'` or `"` when one clearly prevails in ordinary strings; null otherwise. */
    val preferredQuote: Char?
        get() {
            val total = sum(singleQuoted, doubleQuoted)
            return when {
                total < MIN_SAMPLES -> null
                singleQuoted >= total * QUOTE_SHARE -> '\''
                doubleQuoted >= total * QUOTE_SHARE -> '"'
                else -> null
            }
        }

    /** True: statements end with a semicolon; false: they do not; null: unclear or not applicable. */
    val semicolons: Boolean?
        get() {
            val total = sum(semicolonLines, noSemicolonLines)
            return when {
                total < MIN_SAMPLES -> null
                semicolonLines >= total * CLEAR_SHARE -> true
                noSemicolonLines >= total * CLEAR_SHARE -> false
                else -> null
            }
        }

    val lineEnding: CodingLineEnding
        get() {
            val total = sum(lfLines, crlfLines)
            return when {
                total == 0L -> CodingLineEnding.UNKNOWN
                lfLines >= total * CLEAR_SHARE -> CodingLineEnding.LF
                crlfLines >= total * CLEAR_SHARE -> CodingLineEnding.CRLF
                else -> CodingLineEnding.MIXED
            }
        }

    val commentLanguage: CodingCommentLanguage
        get() {
            val total = sum(germanComments, englishComments)
            return when {
                total < MIN_VOTES -> CodingCommentLanguage.UNKNOWN
                germanComments >= total * COMMENT_SHARE -> CodingCommentLanguage.GERMAN
                englishComments >= total * COMMENT_SHARE -> CodingCommentLanguage.ENGLISH
                else -> CodingCommentLanguage.MIXED
            }
        }

    /** The sum of two fingerprints of the same language. Counts saturate instead of overflowing. */
    operator fun plus(other: CodingStyleFingerprint): CodingStyleFingerprint {
        require(language == other.language) { "CODING_STYLE_LANGUAGE_MISMATCH" }
        val merged = LinkedHashMap<CodingNameKind, Map<CodingCase, Int>>()
        for (kind in CodingNameKind.entries) {
            val a = names[kind].orEmpty()
            val b = other.names[kind].orEmpty()
            if (a.isEmpty() && b.isEmpty()) continue
            merged[kind] = CodingCase.entries.filter { it in a || it in b }.associateWith { add(a[it] ?: 0, b[it] ?: 0) }
        }
        return CodingStyleFingerprint(
            language, add(files, other.files), add(lines, other.lines),
            add(tabIndentedLines, other.tabIndentedLines), add(spaceIndentedLines, other.spaceIndentedLines),
            add(mixedIndentedLines, other.mixedIndentedLines),
            indentWidthVotes.indices.map { add(indentWidthVotes[it], other.indentWidthVotes[it]) },
            columnHistogram.indices.map { add(columnHistogram[it], other.columnHistogram[it]) },
            maxOf(maxColumns, other.maxColumns),
            add(braceSameLine, other.braceSameLine), add(braceNextLine, other.braceNextLine), merged,
            add(singleQuoted, other.singleQuoted), add(doubleQuoted, other.doubleQuoted),
            add(semicolonLines, other.semicolonLines), add(noSemicolonLines, other.noSemicolonLines),
            add(lfLines, other.lfLines), add(crlfLines, other.crlfLines),
            add(filesWithFinalNewline, other.filesWithFinalNewline),
            add(filesWithoutFinalNewline, other.filesWithoutFinalNewline),
            add(trailingWhitespaceLines, other.trailingWhitespaceLines),
            add(germanComments, other.germanComments), add(englishComments, other.englishComments),
            add(otherComments, other.otherComments), add(incompleteFiles, other.incompleteFiles)
        )
    }

    /**
     * The measured style as short instructions for an expert's brief, at most [maxChars] long. Only what is clear is
     * stated; a whole line is dropped rather than cut. Empty when nothing was measured.
     */
    fun describe(maxChars: Int = DEFAULT_DESCRIPTION_CHARS): String {
        require(maxChars in 0..MAX_DESCRIPTION_CHARS)
        if (files == 0 || lines == 0) return ""
        val out = ArrayList<String>()
        out += "Measured style of the existing ${language.label} code ($files file(s), $lines lines):"
        when (indentKind) {
            CodingIndentKind.TABS -> out += "- Indentation: tabs."
            CodingIndentKind.SPACES -> out += indentWidth?.let { "- Indentation: $it " + (if (it == 1) "space" else "spaces") + ", no tabs." }
                ?: "- Indentation: spaces (step width not clear; copy the surrounding lines)."
            CodingIndentKind.MIXED -> out += "- Indentation: tabs and spaces are both in use; copy the file you edit exactly."
            CodingIndentKind.UNKNOWN -> Unit
        }
        columnsP95?.let { out += "- Line length: 95 % of the lines stay within $it columns (longest: $maxColumns)." }
        if (longLines) out += "- Line length: more than 5 % of the lines are longer than $HISTOGRAM_COLUMNS columns " +
            "(longest: $maxColumns); keep the length of the lines around your change."
        when (braceStyle) {
            CodingBraceStyle.SAME_LINE -> out += "- Braces: the opening brace ends the line that starts the block."
            CodingBraceStyle.NEXT_LINE -> out += "- Braces: the opening brace stands on its own line."
            else -> Unit
        }
        val naming = CodingNameKind.entries.mapNotNull { kind -> dominantCase(kind)?.let { "${kind.label} ${it.label}" } }
        if (naming.isNotEmpty()) out += "- Names: " + naming.joinToString(", ") + "."
        preferredQuote?.let { out += "- Strings: " + (if (it == '"') "double" else "single") + " quotes." }
        semicolons?.let { out += if (it) "- Statements end with a semicolon." else "- Statements have no semicolon." }
        when (commentLanguage) {
            CodingCommentLanguage.GERMAN -> out += "- Comments are written in German."
            CodingCommentLanguage.ENGLISH -> out += "- Comments are written in English."
            else -> Unit
        }
        when (lineEnding) {
            CodingLineEnding.CRLF -> out += "- Line endings: CRLF."
            CodingLineEnding.MIXED -> out += "- Line endings are mixed; keep those of the file you edit."
            else -> Unit
        }
        if (filesWithoutFinalNewline > filesWithFinalNewline) out += "- Files end without a final newline."
        if (out.size == 1) return ""
        while (out.size > 1 && out.sumOf { it.length + 1 } - 1 > maxChars) out.removeAt(out.size - 1)
        val text = out.joinToString("\n")
        return if (out.size > 1 && text.length <= maxChars) text else ""
    }

    companion object {
        const val TAB_COLUMNS = 4
        const val MAX_INDENT_WIDTH = 8
        const val HISTOGRAM_COLUMNS = 200
        const val MIN_SAMPLES = 5
        const val MIN_VOTES = 3
        const val CLEAR_SHARE = 0.9
        const val NAME_SHARE = 0.75
        /** The indentation step must hold this share of all step votes. */
        const val INDENT_SHARE = 0.6
        const val QUOTE_SHARE = 0.8
        const val COMMENT_SHARE = 0.7
        const val DEFAULT_DESCRIPTION_CHARS = 900
        const val MAX_DESCRIPTION_CHARS = 4_000

        /** As the M8 worker's `maxFileBytes`: a larger file is measured up to here and counted as truncated. */
        const val MAX_FILE_CHARS = 400_000
        const val MAX_LINES = 20_000
        /** Longer lines (minified code, embedded data) count for the length only. */
        const val MAX_ANALYSED_LINE_CHARS = 2_000
        const val MAX_COMMENTS = 400
        const val MAX_COMMENT_CHARS = 600
        /** An ordinary string that runs longer than this is taken as unterminated at its first line end. */
        const val MAX_STRING_CHARS = 8_000

        private fun sum(vararg counts: Int): Long = counts.sumOf { it.toLong() }

        private fun add(a: Int, b: Int): Int = (a.toLong() + b.toLong()).coerceAtMost(Int.MAX_VALUE.toLong()).toInt()

        /** The fingerprint of one file's [text]. Never throws for any text. */
        fun measure(language: CodingLanguage, text: String): CodingStyleFingerprint =
            CodingStyleMeter(CodingLanguageExperts.of(language)).measure(text)

        /** The sum over several files of one language; an empty list gives the empty fingerprint. */
        fun measureAll(language: CodingLanguage, texts: List<String>): CodingStyleFingerprint =
            texts.fold(CodingStyleFingerprint(language)) { sum, text -> sum + measure(language, text) }
    }
}

/** Source text with comments and string contents blanked (same length, same line breaks), plus what was removed. */
internal class CodingLexed(
    val code: String,
    val comments: List<String>,
    val singleQuoted: Int,
    val doubleQuoted: Int,
    /** Line indices (0-based) that begin inside a block comment or a multi-line string. */
    val continuationLines: Set<Int>
)

/** One linear pass; bounded for every input (unterminated comments and strings simply run to the end). */
internal object CodingLexer {
    fun lex(text: String, syntax: CodingSyntax): CodingLexed {
        val out = text.toCharArray()
        val comments = ArrayList<String>()
        val continuation = HashSet<Int>()
        var single = 0
        var double = 0
        var line = 0
        var i = 0
        val n = text.length

        fun blank(from: Int, to: Int, markContinuation: Boolean) {
            for (k in from until to) {
                if (out[k] == '\n') {
                    line++
                    if (markContinuation) continuation += line
                } else if (out[k] != '\r') out[k] = ' '
            }
        }

        fun keepComment(from: Int, to: Int) {
            if (comments.size < CodingStyleFingerprint.MAX_COMMENTS && to > from) {
                comments += text.substring(from, minOf(to, from + CodingStyleFingerprint.MAX_COMMENT_CHARS))
            }
        }

        while (i < n) {
            val c = text[i]
            if (c == '\n') { line++; i++; continue }
            val lineMarker = syntax.lineComments.firstOrNull { text.startsWith(it, i) }
            if (lineMarker != null && (!syntax.lineCommentNeedsSpaceBefore || i == 0 || text[i - 1].isWhitespace())) {
                var end = text.indexOf('\n', i)
                if (end < 0) end = n
                keepComment(i + lineMarker.length, end)
                blank(i, end, false)
                i = end
                continue
            }
            val open = syntax.blockCommentOpen
            if (open != null && text.startsWith(open, i)) {
                val close = syntax.blockCommentClose!!
                var j = i + open.length
                var depth = 1
                while (j < n && depth > 0) {
                    if (text.startsWith(close, j)) { depth--; j += close.length }
                    else if (syntax.nestedBlockComments && text.startsWith(open, j)) { depth++; j += open.length }
                    else j++
                }
                keepComment(i + open.length, if (depth == 0) j - close.length else j)
                blank(i, j, true)
                i = j
                continue
            }
            val triple = syntax.tripleQuotes.firstOrNull { text.startsWith(it, i) }
            if (triple != null) {
                var j = i + 3
                var end = -1
                while (j < n) {
                    if (text[j] == '\\' && syntax.tripleQuoteEscapes) { j += 2; continue }
                    if (text.startsWith(triple, j)) { end = j; break }
                    j++
                }
                val stop = if (end < 0) n else end
                blank(i + 3, stop, true)
                i = if (end < 0) n else end + 3
                continue
            }
            if (c == syntax.templateQuote || syntax.quotes.indexOf(c) >= 0) {
                val multiLine = c == syntax.templateQuote || syntax.multiLineStrings
                var j = i + 1
                var end = -1
                var firstLineEnd = -1
                while (j < n) {
                    val ch = text[j]
                    if (ch == '\\' && j + 1 < n && text[j + 1] != '\n') { j += 2; continue }
                    if (ch == '\n') {
                        if (!multiLine) break
                        if (firstLineEnd < 0) firstLineEnd = j
                    }
                    if (ch == c) { end = j; break }
                    if (j - i > CodingStyleFingerprint.MAX_STRING_CHARS) break
                    j++
                }
                if (end >= 0) {
                    blank(i + 1, end, true)
                    if (c == '\'') single++ else if (c == '"') double++
                    i = end + 1
                } else {
                    // Unterminated: an apostrophe in prose, a quote inside a regular expression. The damage stays
                    // within the line.
                    val stop = when {
                        firstLineEnd >= 0 -> firstLineEnd
                        else -> text.indexOf('\n', i).let { if (it < 0) n else it }
                    }
                    blank(i + 1, stop, false)
                    i = stop
                }
                continue
            }
            i++
        }
        return CodingLexed(String(out), comments, single, double, continuation)
    }
}

/** Measures one file. Kept apart from the data class so that the data stays plain counts. */
internal class CodingStyleMeter(private val expert: CodingExpert) {
    private val language = expert.language

    fun measure(fullText: String): CodingStyleFingerprint {
        var truncated = fullText.length > CodingStyleFingerprint.MAX_FILE_CHARS
        val text = if (truncated) fullText.substring(0, CodingStyleFingerprint.MAX_FILE_CHARS) else fullText
        if (text.isEmpty() || text.indexOf('\u0000') >= 0) {
            // Not text: counted as a file that could not be measured, so that the report shows it.
            return CodingStyleFingerprint(language, files = if (text.isEmpty()) 0 else 1,
                incompleteFiles = if (text.isEmpty()) 0 else 1)
        }
        val lexed = CodingLexer.lex(text, expert.syntax)
        val rawLines = text.split('\n')
        val codeLines = lexed.code.split('\n')
        val votes = IntArray(CodingStyleFingerprint.MAX_INDENT_WIDTH + 1)
        val histogram = IntArray(CodingStyleFingerprint.HISTOGRAM_COLUMNS + 1)
        val names = LinkedHashMap<CodingNameKind, MutableMap<CodingCase, Int>>()
        var measured = 0
        var tabs = 0; var spaces = 0; var mixed = 0
        var maxColumns = 0
        var sameLine = 0; var nextLine = 0
        var semicolon = 0; var noSemicolon = 0
        var lf = 0; var crlf = 0
        var trailing = 0
        var previousSpaceIndent = -1
        // Kotlin: a @Composable function is named UpperCamelCase by the Compose convention; it says nothing about
        // how the project names its other functions. The annotation may stand on the lines before `fun`.
        var composablePending = false
        val lineCount = minOf(rawLines.size, CodingStyleFingerprint.MAX_LINES)
        if (rawLines.size > CodingStyleFingerprint.MAX_LINES) truncated = true

        fun vote(kind: CodingNameKind, name: String) {
            val byCase = names.getOrPut(kind) { LinkedHashMap() }
            val case = CodingCase.of(name)
            byCase[case] = (byCase[case] ?: 0) + 1
        }

        for (index in 0 until lineCount) {
            var raw = rawLines[index]
            val terminated = index < rawLines.size - 1
            if (raw.endsWith('\r')) {
                raw = raw.dropLast(1)
                if (terminated) crlf++
            } else if (terminated) lf++
            if (raw.isBlank()) continue
            measured++
            if (raw.last() == ' ' || raw.last() == '\t') trailing++
            var columns = 0
            for (ch in raw) columns += if (ch == '\t') CodingStyleFingerprint.TAB_COLUMNS else 1
            histogram[minOf(columns, CodingStyleFingerprint.HISTOGRAM_COLUMNS)]++
            if (columns > maxColumns) maxColumns = columns
            if (raw.length > CodingStyleFingerprint.MAX_ANALYSED_LINE_CHARS) { previousSpaceIndent = -1; continue }
            if (index !in lexed.continuationLines) {
                var lead = 0
                while (lead < raw.length && (raw[lead] == ' ' || raw[lead] == '\t')) lead++
                val whitespace = raw.substring(0, lead)
                when {
                    lead == 0 -> previousSpaceIndent = 0
                    whitespace.all { it == '\t' } -> { tabs++; previousSpaceIndent = -1 }
                    whitespace.all { it == ' ' } -> {
                        spaces++
                        val step = lead - previousSpaceIndent
                        if (previousSpaceIndent >= 0 && step in 1..CodingStyleFingerprint.MAX_INDENT_WIDTH) votes[step]++
                        previousSpaceIndent = lead
                    }
                    else -> { mixed++; previousSpaceIndent = -1 }
                }
            }
            val code = codeLines.getOrElse(index) { "" }.trimEnd('\r')
            val trimmed = code.trim()
            if (trimmed.isEmpty()) continue
            if (expert.syntax.braces) {
                if (trimmed == "{") nextLine++ else if (trimmed.endsWith("{")) sameLine++
            }
            if (language == CodingLanguage.JAVASCRIPT || language == CodingLanguage.TYPESCRIPT) {
                if (STATEMENT_START.containsMatchIn(trimmed)) {
                    val last = trimmed.last()
                    if (last == ';') semicolon++
                    else if (last.isLetterOrDigit() || last == ')' || last == ']' || last == '\'' || last == '"' || last == '`' || last == '_') noSemicolon++
                }
            }
            val composable = language == CodingLanguage.KOTLIN && (composablePending || trimmed.contains("@Composable"))
            collectNames(code, trimmed, ::vote, skipFunctions = composable)
            composablePending = composable && trimmed.startsWith("@") && !KOTLIN_FUN_KEYWORD.containsMatchIn(trimmed)
        }

        var german = 0; var english = 0; var other = 0
        for (comment in lexed.comments) {
            when (CodingCommentWords.classify(comment)) {
                CodingCommentLanguage.GERMAN -> german++
                CodingCommentLanguage.ENGLISH -> english++
                else -> other++
            }
        }
        val countsQuotes = language == CodingLanguage.JAVASCRIPT || language == CodingLanguage.TYPESCRIPT ||
            language == CodingLanguage.PYTHON || language == CodingLanguage.GDSCRIPT
        val finalNewline = text.endsWith('\n')
        return CodingStyleFingerprint(
            language, files = 1, lines = measured,
            tabIndentedLines = tabs, spaceIndentedLines = spaces, mixedIndentedLines = mixed,
            indentWidthVotes = votes.toList(), columnHistogram = histogram.toList(), maxColumns = maxColumns,
            braceSameLine = sameLine, braceNextLine = nextLine,
            names = names.mapValues { it.value.toMap() },
            singleQuoted = if (countsQuotes) lexed.singleQuoted else 0,
            doubleQuoted = if (countsQuotes) lexed.doubleQuoted else 0,
            semicolonLines = semicolon, noSemicolonLines = noSemicolon,
            lfLines = lf, crlfLines = crlf,
            // A file cut at the limit says nothing about its real end.
            filesWithFinalNewline = if (!truncated && finalNewline) 1 else 0,
            filesWithoutFinalNewline = if (!truncated && !finalNewline) 1 else 0,
            trailingWhitespaceLines = trailing,
            germanComments = german, englishComments = english, otherComments = other,
            incompleteFiles = if (truncated) 1 else 0
        )
    }

    private fun collectNames(code: String, trimmed: String, vote: (CodingNameKind, String) -> Unit, skipFunctions: Boolean = false) {
        fun all(pattern: Regex, kind: CodingNameKind, skip: (MatchResult) -> Boolean = { false }) {
            for (match in pattern.findAll(code)) if (!skip(match)) vote(kind, match.groupValues[1])
        }
        when (language) {
            CodingLanguage.KOTLIN -> {
                if (!skipFunctions) all(KOTLIN_FUN, CodingNameKind.FUNCTION)
                all(KOTLIN_CONST, CodingNameKind.CONSTANT)
                all(KOTLIN_VAL, CodingNameKind.VARIABLE) { precededByConst(code, it.range.first) }
                all(KOTLIN_TYPE, CodingNameKind.TYPE)
            }
            CodingLanguage.JAVA -> {
                all(JAVA_CONST, CodingNameKind.CONSTANT)
                all(JAVA_METHOD, CodingNameKind.FUNCTION)
                all(JAVA_TYPE, CodingNameKind.TYPE)
            }
            CodingLanguage.JAVASCRIPT, CodingLanguage.TYPESCRIPT -> {
                all(JS_FUNCTION, CodingNameKind.FUNCTION)
                val functionValues = JS_FUNCTION_VALUE.findAll(code).map { it.range.first }.toSet()
                all(JS_FUNCTION_VALUE, CodingNameKind.FUNCTION)
                all(JS_VARIABLE, CodingNameKind.VARIABLE) { it.range.first in functionValues }
                all(JS_TYPE, CodingNameKind.TYPE)
                if (language == CodingLanguage.TYPESCRIPT) all(TS_TYPE, CodingNameKind.TYPE)
            }
            CodingLanguage.GDSCRIPT -> {
                all(GD_FUNC, CodingNameKind.FUNCTION)
                all(GD_VAR, CodingNameKind.VARIABLE)
                all(GD_CONST, CodingNameKind.CONSTANT)
                all(GD_TYPE, CodingNameKind.TYPE)
            }
            CodingLanguage.PYTHON -> {
                all(PY_DEF, CodingNameKind.FUNCTION) { it.groupValues[1].startsWith("__") && it.groupValues[1].endsWith("__") }
                all(PY_CLASS, CodingNameKind.TYPE)
                all(PY_MODULE_NAME, CodingNameKind.VARIABLE) { it.groupValues[1].startsWith("__") }
            }
            CodingLanguage.SHELL -> {
                all(SH_FUNCTION_KEYWORD, CodingNameKind.FUNCTION)
                all(SH_FUNCTION, CodingNameKind.FUNCTION)
                all(SH_VARIABLE, CodingNameKind.VARIABLE)
            }
            CodingLanguage.CSS -> {
                if (trimmed.contains('{') || trimmed.endsWith(",")) {
                    for (match in CSS_CLASS.findAll(code.substringBefore('{'))) vote(CodingNameKind.SELECTOR, match.groupValues[1])
                }
                all(CSS_PROPERTY, CodingNameKind.VARIABLE)
            }
            else -> Unit
        }
    }

    /** `const val NAME` is a constant, not a variable. Looks back without copying the line. */
    private fun precededByConst(code: String, index: Int): Boolean {
        var end = index
        while (end > 0 && code[end - 1].isWhitespace()) end--
        return end >= 5 && code.regionMatches(end - 5, "const", 0, 5) && (end == 5 || !code[end - 6].isLetterOrDigit())
    }

    private companion object {
        val STATEMENT_START = Regex("^(?:const|let|var|return|import|throw)\\b")

        val KOTLIN_FUN_KEYWORD = Regex("\\bfun\\b")
        val KOTLIN_FUN = Regex("\\bfun\\s+(?:<[^>]{0,80}>\\s*)?(?:[A-Za-z_][\\w.<>?, ]{0,80}\\.)?([A-Za-z_]\\w*)\\s*\\(")
        val KOTLIN_CONST = Regex("\\bconst\\s+val\\s+([A-Za-z_]\\w*)")
        val KOTLIN_VAL = Regex("\\b(?:val|var)\\s+([A-Za-z_]\\w*)")
        val KOTLIN_TYPE = Regex("\\b(?:class|interface|object)\\s+([A-Za-z_]\\w*)")

        val JAVA_CONST = Regex("\\b(?:static\\s+final|final\\s+static)\\s+[\\w.]+(?:<[^>]{0,80}>)?(?:\\[\\])*\\s+([A-Za-z_]\\w*)\\s*[=;]")
        val JAVA_METHOD = Regex("^\\s*(?:(?:public|protected|private|static|final|abstract|synchronized|native|default)\\s+)+" +
            "[\\w.]+(?:<[^>]{0,80}>)?(?:\\[\\])*\\s+([A-Za-z_]\\w*)\\s*\\(")
        val JAVA_TYPE = Regex("\\b(?:class|interface|enum|record)\\s+([A-Za-z_]\\w*)")

        val JS_FUNCTION = Regex("\\bfunction\\s*\\*?\\s*([A-Za-z_$][\\w$]*)\\s*\\(")
        val JS_FUNCTION_VALUE = Regex("\\b(?:const|let|var)\\s+([A-Za-z_$][\\w$]*)\\s*=\\s*(?:async\\s+)?" +
            "(?:function\\b|\\([^)]{0,200}\\)\\s*=>|[A-Za-z_$][\\w$]*\\s*=>)")
        val JS_VARIABLE = Regex("\\b(?:const|let|var)\\s+([A-Za-z_$][\\w$]*)")
        val JS_TYPE = Regex("\\bclass\\s+([A-Za-z_$][\\w$]*)")
        val TS_TYPE = Regex("\\b(?:interface|type|enum)\\s+([A-Za-z_$][\\w$]*)")

        val GD_FUNC = Regex("^\\s*(?:static\\s+)?func\\s+([A-Za-z_]\\w*)\\s*\\(")
        val GD_VAR = Regex("^\\s*(?:@\\w+(?:\\([^)]{0,120}\\))?\\s+)*(?:static\\s+)?var\\s+([A-Za-z_]\\w*)")
        val GD_CONST = Regex("^\\s*const\\s+([A-Za-z_]\\w*)")
        val GD_TYPE = Regex("^\\s*(?:class_name|class)\\s+([A-Za-z_]\\w*)")

        val PY_DEF = Regex("^\\s*(?:async\\s+)?def\\s+([A-Za-z_]\\w*)\\s*\\(")
        val PY_CLASS = Regex("^\\s*class\\s+([A-Za-z_]\\w*)")
        val PY_MODULE_NAME = Regex("^([A-Za-z_]\\w*)\\s*(?::[^=]{1,80})?=(?!=)")

        val SH_FUNCTION_KEYWORD = Regex("^\\s*function\\s+([A-Za-z_][\\w-]*)")
        val SH_FUNCTION = Regex("^\\s*([A-Za-z_][\\w-]*)\\s*\\(\\)")
        val SH_VARIABLE = Regex("^\\s*(?:(?:export|local|readonly)\\s+)?([A-Za-z_]\\w*)=")

        val CSS_CLASS = Regex("\\.(-?[A-Za-z_][\\w-]*)")
        val CSS_PROPERTY = Regex("--([A-Za-z_][\\w-]*)\\s*:")
    }
}

/** Decides whether one comment is German or English from unambiguous function words and German letters. */
internal object CodingCommentWords {
    private val GERMAN = setOf("der", "das", "und", "ist", "nicht", "ein", "eine", "mit", "für", "auf", "wird", "werden",
        "nur", "wenn", "auch", "oder", "aus", "bei", "nach", "wie", "dass", "kein", "keine", "sich", "als", "noch", "dem",
        "den", "des", "im", "zum", "zur", "über", "durch", "sind", "wurde", "kann", "muss", "hier", "damit", "sonst",
        "immer", "bereits", "ohne", "zwischen", "alle", "jede", "jeder", "diese", "dieser", "dieses", "vom", "beim")
    private val ENGLISH = setOf("the", "and", "is", "not", "with", "for", "this", "that", "only", "when", "or", "from",
        "are", "were", "has", "have", "be", "of", "to", "it", "as", "by", "if", "must", "can", "should", "never",
        "always", "each", "every", "without", "between", "these", "those", "here", "otherwise", "already", "which",
        "then", "than", "its", "their")
    private val WORD = Regex("[A-Za-zÄÖÜäöüß]{2,24}")

    fun classify(comment: String): CodingCommentLanguage {
        var german = 0
        var english = 0
        for (match in WORD.findAll(comment.take(CodingStyleFingerprint.MAX_COMMENT_CHARS))) {
            val word = match.value.lowercase()
            if (word in GERMAN) german++ else if (word in ENGLISH) english++
            if (word.any { it == 'ä' || it == 'ö' || it == 'ü' || it == 'ß' }) german++
        }
        return when {
            german > english -> CodingCommentLanguage.GERMAN
            english > german -> CodingCommentLanguage.ENGLISH
            else -> CodingCommentLanguage.UNKNOWN
        }
    }
}
