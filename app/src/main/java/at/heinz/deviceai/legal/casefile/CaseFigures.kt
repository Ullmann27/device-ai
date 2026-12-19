package at.heinz.deviceai.legal.casefile

import java.time.DateTimeException
import java.time.LocalDate
import java.util.Locale

/**
 * Calendar dates and euro amounts that literally stand in a piece of text.
 *
 * The case file never takes a date or a sum from a model: the time line and the comparison of figures are built from
 * what this reader finds in a quote that was verified against its source ([QuoteVerifier]). The reader is deliberately
 * narrow. It knows the written forms that carry a full year (`3.2.2025`, `03.02.2025`, `3. Februar 2025`,
 * `3. Feber 2025`, `2025-02-03`) and amounts that name the currency (`EUR 4.500,00`, `4.500,– Euro`, `€ 4500`).
 * Anything else – a two-digit year, „Anfang Februar“, a bare number – is not a figure here; nothing is guessed, and a
 * date that does not exist (31.02.) is no date.
 */
internal object CaseFigures {
    /** [start] inclusive, [end] exclusive, both in the text that was read. */
    data class DateHit(val date: LocalDate, val start: Int, val end: Int)
    data class AmountHit(val cents: Long, val start: Int, val end: Int)

    /** Longer text is not read at all: a quote is far shorter, and nothing unbounded reaches the patterns. */
    const val MAX_TEXT = 4_000
    const val MAX_HITS = 24
    private const val FIRST_YEAR = 1900
    private const val LAST_YEAR = 2100

    private val MONTHS = mapOf(
        "jänner" to 1, "januar" to 1, "feber" to 2, "februar" to 2, "märz" to 3, "april" to 4, "mai" to 5,
        "juni" to 6, "juli" to 7, "august" to 8, "september" to 9, "oktober" to 10, "november" to 11, "dezember" to 12)

    private val NUMERIC_DATE = Regex("""(?<![\d.])(\d{1,2})\.[ \u00A0]?(\d{1,2})\.[ \u00A0]?(\d{4})(?!\d)""")
    private val NAMED_DATE = Regex("""(?<![\d.])(\d{1,2})\.[ \u00A0]?(""" + MONTHS.keys.joinToString("|") +
        """)[ \u00A0](\d{4})(?!\d)""", RegexOption.IGNORE_CASE)
    private val ISO_DATE = Regex("""(?<![\d-])(\d{4})-(\d{2})-(\d{2})(?![\d-])""")

    private const val NUMBER = """(\d{1,3}(?:\.\d{3}){1,4}|\d{1,9})(?:,(\d{2}|-{1,2}|[–—]))?(?![\d]|[.,]\d)"""
    private val AMOUNT_AFTER_CURRENCY = Regex("""(?<![\p{L}\d])(?:EUR|€)[ \u00A0]{0,2}""" + NUMBER)
    private val AMOUNT_BEFORE_CURRENCY = Regex("""(?<![\d.,])""" + NUMBER + """[ \u00A0]{0,2}(?:EUR(?![\p{L}\d])|Euro(?![\p{L}\d])|€)""")

    /** Every date of [text] in reading order, each place once; empty for text longer than [MAX_TEXT]. */
    fun dates(text: String): List<DateHit> {
        if (text.length > MAX_TEXT) return emptyList()
        val hits = ArrayList<DateHit>()
        fun add(day: Int, month: Int, year: Int, range: IntRange) {
            if (year !in FIRST_YEAR..LAST_YEAR) return
            val date = try { LocalDate.of(year, month, day) } catch (_: DateTimeException) { return }
            hits.add(DateHit(date, range.first, range.last + 1))
        }
        NUMERIC_DATE.findAll(text).forEach { m ->
            add(m.groupValues[1].toInt(), m.groupValues[2].toInt(), m.groupValues[3].toInt(), m.range)
        }
        NAMED_DATE.findAll(text).forEach { m ->
            add(m.groupValues[1].toInt(), MONTHS.getValue(m.groupValues[2].lowercase()), m.groupValues[3].toInt(), m.range)
        }
        ISO_DATE.findAll(text).forEach { m ->
            add(m.groupValues[3].toInt(), m.groupValues[2].toInt(), m.groupValues[1].toInt(), m.range)
        }
        return hits.sortedBy { it.start }.distinctBy { it.start }.take(MAX_HITS)
    }

    /** Every euro amount of [text] in reading order, in cents; the number of one place is counted once. */
    fun amounts(text: String): List<AmountHit> {
        if (text.length > MAX_TEXT) return emptyList()
        val hits = ArrayList<Pair<IntRange, AmountHit>>()
        fun add(match: MatchResult) {
            val number = match.groups[1] ?: return
            val euros = number.value.replace(".", "").toLongOrNull() ?: return
            val cents = match.groupValues[2].toLongOrNull() ?: 0L
            hits.add(number.range to AmountHit(Math.addExact(Math.multiplyExact(euros, 100L), cents), match.range.first, match.range.last + 1))
        }
        AMOUNT_AFTER_CURRENCY.findAll(text).forEach(::add)
        AMOUNT_BEFORE_CURRENCY.findAll(text).forEach(::add)
        // "EUR 4.500,00 Euro" names one sum twice; the number's own place decides.
        return hits.sortedBy { it.first.first }.distinctBy { it.first.first }.map { it.second }.take(MAX_HITS)
    }

    /** `03.02.2025` – the one written form the case file itself uses for a date. */
    fun written(date: LocalDate): String =
        String.format(Locale.ROOT, "%02d.%02d.%04d", date.dayOfMonth, date.monthValue, date.year)

    /** `4.500,00 EUR` from cents, with the dot as thousands separator. */
    fun written(cents: Long): String {
        require(cents >= 0)
        val euros = (cents / 100).toString().reversed().chunked(3).joinToString(".").reversed()
        return String.format(Locale.ROOT, "%s,%02d EUR", euros, cents % 100)
    }
}
