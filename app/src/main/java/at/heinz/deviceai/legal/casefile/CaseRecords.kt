package at.heinz.deviceai.legal.casefile

/**
 * The strict line format in which a model hands over records for the case file, and its reader.
 *
 * A reply consists of blocks and one closing line, nothing else:
 *
 *     AUSSAGE
 *     ART: Behauptung
 *     THEMA: Übergabe
 *     KERN: …
 *     ZITAT: …
 *     ENDE
 *     FERTIG
 *
 * Lines instead of JSON on purpose: a verbatim passage is full of quotation marks, and a format without escaping
 * cannot corrupt it. Every field is one line, in a fixed order, exactly once. The closing line makes a reply that
 * was cut off recognisable. The reader never repairs: a line that does not belong, a field out of order or a block
 * without its end is a [Problem], and the block it spoils is dropped. What a field may contain is checked by the
 * caller ([StatementExtraction], [StatementLinking]).
 */
internal object CaseRecords {
    /** [line]: 1-based line of the reply, 0 for the reply as a whole. [text]: what is wrong, for the model and the journal. */
    data class Problem(val line: Int, val text: String)

    class Raw(val line: Int, val fields: Map<String, String>)

    /** [start]: the line that opens a block. [fields]: the field names in their order. [none]: the line that says "nothing found". */
    class Format(val start: String, val fields: List<String>, val none: String, val maxRecords: Int) {
        init { require(fields.isNotEmpty() && maxRecords in 1..64) }
    }

    /** [finished]: the closing line was there. [declaredEmpty]: the reply was the "nothing found" line. */
    class Reading(val records: List<Raw>, val problems: List<Problem>, val finished: Boolean, val declaredEmpty: Boolean) {
        /** The reply was complete and consisted of nothing but well-formed blocks. */
        val clean: Boolean get() = problems.isEmpty() && (finished || declaredEmpty)
    }

    const val END = "ENDE"
    const val DONE = "FERTIG"
    /** The bounded agent accepts model responses up to this length (AgentModelOutput). */
    const val MAX_REPLY = 8_000
    const val MAX_LINE = 1_200
    const val MAX_PROBLEMS = 24

    fun read(reply: String, format: Format): Reading {
        val problems = ArrayList<Problem>()
        fun problem(line: Int, text: String) { if (problems.size < MAX_PROBLEMS) problems.add(Problem(line, text)) }
        if (reply.length > MAX_REPLY) return Reading(emptyList(), listOf(Problem(0, "Antwort länger als $MAX_REPLY Zeichen")), false, false)
        if (reply.any { (it.isISOControl() && it != '\n' && it != '\r' && it != '\t') || it == '\u2028' || it == '\u2029' })
            return Reading(emptyList(), listOf(Problem(0, "Steuerzeichen in der Antwort")), false, false)

        val records = ArrayList<Raw>()
        var surplus = false
        var closed = false
        var finished = false
        var declaredEmpty = false
        var fields: LinkedHashMap<String, String>? = null
        var startLine = 0
        var spoiled = false

        fun open(line: Int) { fields = LinkedHashMap(); startLine = line; spoiled = false }
        fun unclosed() { problem(startLine, "Block ist nicht mit $END abgeschlossen"); fields = null }

        reply.replace("\r\n", "\n").replace('\r', '\n').split('\n').forEachIndexed { index, rawLine ->
            val number = index + 1
            val line = rawLine.trim()
            val current = fields
            when {
                // "KEINE …" followed by the closing line says the same thing twice; that is no fault.
                closed && declaredEmpty && !finished && line == DONE -> finished = true
                closed -> if (line.isNotEmpty()) problem(number, "Text nach der Schlusszeile")
                line.length > MAX_LINE -> { problem(number, "Zeile länger als $MAX_LINE Zeichen"); spoiled = true }
                current == null -> when (line) {
                    "" -> Unit
                    format.start -> open(number)
                    DONE -> { finished = true; closed = true }
                    format.none -> { declaredEmpty = true; closed = true }
                    else -> problem(number, "Zeile gehört nicht zum Format")
                }
                line == END -> {
                    val missing = format.fields.firstOrNull { it !in current }
                    when {
                        spoiled -> Unit
                        missing != null -> problem(startLine, "Feld $missing fehlt")
                        records.size >= format.maxRecords -> surplus = true
                        else -> records.add(Raw(startLine, current))
                    }
                    fields = null
                }
                line == format.start -> { unclosed(); open(number) }
                line == DONE -> { unclosed(); finished = true; closed = true }
                line == format.none -> { unclosed(); declaredEmpty = true; closed = true }
                spoiled || line.isEmpty() -> Unit
                else -> {
                    val expected = format.fields.getOrNull(current.size)
                    val value = if (expected != null && line.startsWith("$expected:")) line.substring(expected.length + 1).trim() else null
                    when {
                        expected == null -> { problem(number, "Zeile nach dem letzten Feld, $END erwartet"); spoiled = true }
                        value == null -> { problem(number, "Feld $expected erwartet"); spoiled = true }
                        value.isEmpty() -> { problem(number, "Feld $expected ist leer"); spoiled = true }
                        else -> current[expected] = value
                    }
                }
            }
        }
        if (fields != null) unclosed()
        if (surplus) problem(0, "Mehr als ${format.maxRecords} Blöcke; die überzähligen wurden nicht gelesen")
        if (!closed) problem(0, "Schlusszeile $DONE fehlt – die Antwort ist möglicherweise abgeschnitten")
        if (declaredEmpty && records.isNotEmpty()) problem(0, "„${format.none}“ steht neben Blöcken")
        return Reading(records, problems, finished, declaredEmpty)
    }

    /** At most [max] problems as one short text – the correction a model is given for its next attempt. */
    fun summary(problems: List<Problem>, max: Int = 4, limit: Int = 480): String =
        problems.take(max).joinToString("; ") { (if (it.line > 0) "Zeile ${it.line}: " else "") + it.text }
            .let { text -> if (problems.size > max) "$text; und ${problems.size - max} weitere" else text }.take(limit)
}
