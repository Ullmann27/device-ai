package at.heinz.deviceai.duewatch

import at.heinz.deviceai.cognitive.GermanNumberWords
import at.heinz.deviceai.duewatch.law.AustrianDeadlines
import at.heinz.deviceai.duewatch.law.AustrianHolidays
import at.heinz.deviceai.duewatch.law.DueUnit
import java.time.DateTimeException
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime
import java.time.YearMonth
import java.time.temporal.ChronoUnit
import java.time.temporal.TemporalAdjusters
import java.util.Locale

/**
 * Days, times and lengths as the owner says them („am Montag“, „am achtzehnten Dezember“, „in zwei Wochen“, „um halb
 * acht“, „vierzehn Tage“). Pure: today comes from the caller, nothing is guessed – an unclear day is a question back
 * ([Read.Ask]), an impossible one (31. Februar) is [Read.None] and [impossible] tells which.
 *
 * [Lean.PAST] reads a day that has happened (a service day): without a year the nearest such date within
 * [today − 300, today + 14] (the pick-up period of a yellow slip can begin in the next days); a weekday is the last
 * such day before today, „ab <Wochentag>“ the next one. [Lean.FUTURE] reads a day ahead (a reminder): the next such
 * date from today on; a weekday is the next one after today (the same weekday is in a week).
 */
internal object SpokenDates {
    enum class Lean { PAST, FUTURE }

    sealed interface Read {
        data class Day(val date: LocalDate, val time: LocalTime? = null) : Read
        data class Ask(val question: String, val options: List<LocalDate> = emptyList()) : Read
        data object None : Read
    }

    const val ASK_TIME = "Um wie viel Uhr?"
    const val ASK_DAY = "An welchem Tag?"

    /** How far a past reading may look back, and forward (days). */
    const val PAST_BACK = 300L
    const val PAST_AHEAD = 14L

    private val MONTHS: Map<String, Int> = linkedMapOf("jänner" to 1, "januar" to 1, "feber" to 2, "februar" to 2,
        "märz" to 3, "april" to 4, "mai" to 5, "juni" to 6, "juli" to 7, "august" to 8, "september" to 9,
        "oktober" to 10, "november" to 11, "dezember" to 12)
    private val MONTH_NAMES = listOf("Jänner", "Februar", "März", "April", "Mai", "Juni", "Juli", "August",
        "September", "Oktober", "November", "Dezember")
    private val WEEKDAYS: Map<String, DayOfWeek> = linkedMapOf("montag" to DayOfWeek.MONDAY, "dienstag" to DayOfWeek.TUESDAY,
        "mittwoch" to DayOfWeek.WEDNESDAY, "donnerstag" to DayOfWeek.THURSDAY, "freitag" to DayOfWeek.FRIDAY,
        "samstag" to DayOfWeek.SATURDAY, "sonnabend" to DayOfWeek.SATURDAY, "sonntag" to DayOfWeek.SUNDAY)
    private val WEEKDAY_NAMES = mapOf(DayOfWeek.MONDAY to "Montag", DayOfWeek.TUESDAY to "Dienstag",
        DayOfWeek.WEDNESDAY to "Mittwoch", DayOfWeek.THURSDAY to "Donnerstag", DayOfWeek.FRIDAY to "Freitag",
        DayOfWeek.SATURDAY to "Samstag", DayOfWeek.SUNDAY to "Sonntag")

    private const val WORD = "[\\p{L}]+"
    private val MONTH_RE = de(MONTHS.keys.joinToString("|"))
    private val ISO = Regex("""(?<![\d-])(\d{4})-(\d{2})-(\d{2})(?![\d-])""")
    private val NUMERIC = Regex("""(?<![\d.])(\d{1,2})\.\s?(\d{1,2})\.(?:\s?(\d{4}|\d{2})(?![\d.]))?""")
    private val NAMED = Regex("""(?iu)(?<![\p{L}\d])(\d{1,2}\.?|$WORD)\s+($MONTH_RE)(?![\p{L}])(?:\s+(\d{4}))?""")
    private val END_OF_MONTH = Regex("""(?iu)(?<![\p{L}])ende\s+($MONTH_RE)(?![\p{L}])(?:\s+(\d{4}))?""")
    private val VAGUE_MONTH = Regex("""(?iu)(?<![\p{L}])(anfang|mitte)\s+($MONTH_RE)(?![\p{L}])""")
    private val MONTH_END = Regex("""(?iu)(?<![\p{L}])(ende des monats|monatsende)(?![\p{L}])""")
    private val SPAN = Regex("""(?iu)(?<![\p{L}])in\s+(\d{1,3}|$WORD)\s+(tag|tagen|woche|wochen|monat|monaten)(?![\p{L}])""")
    private val NEXT_WEEK = Regex(de("""(?iu)(?<![\p{L}])((über)?nächste|kommende)\s+woche(?![\p{L}])"""))
    private val WEEKDAY = Regex(de("""(?iu)(?<![\p{L}])(?:(am|ab|bis|seit|vom|von|letzten|letzter|vergangenen|diesen|nächsten|kommenden|am letzten|am vergangenen|am nächsten|am kommenden|ab nächstem|ab nächsten)\s+)?(""" +
        WEEKDAYS.keys.joinToString("|") + """)(?![\p{L}])"""))
    private val RELATIVE = Regex(de("""(?iu)(?<![\p{L}])(übermorgen|vorgestern|gestern|heute|morgen)(?![\p{L}])"""))
    /** „Morgen“ as the morning, not tomorrow: „jeden Morgen“, „am Morgen“, „heute Morgen“, „guten Morgen“. */
    private val MORNING = Regex(de("""(?iu)(?<![\p{L}])(jeden|am|guten|heute|gestern|diesen|den|einen)\s+morgen(?![\p{L}])"""))

    // Times.
    private val CLOCK = Regex("""(?iu)(?<![\p{L}\d])um\s+(\d{1,2})(?:[:.](\d{2}))?(?:\s*uhr(?:\s+(\d{1,2})(?![\d]))?)?(?![\d:])""")
    private val CLOCK_WORD = Regex("""(?iu)(?<![\p{L}])um\s+($WORD)(?:\s+uhr(?:\s+($WORD))?)?(?![\p{L}])""")
    private val HALF = Regex("""(?iu)(?<![\p{L}])um\s+halb\s+(\d{1,2}|$WORD)(?![\p{L}\d])""")
    private val QUARTER = Regex(de("""(?iu)(?<![\p{L}])um\s+(viertel nach|viertel vor|dreiviertel)\s+(\d{1,2}|$WORD)(?![\p{L}\d])"""))
    private val EVENING = Regex(de("""(?iu)(?<![\p{L}])(abends|am abend|nachmittags|am nachmittag|heute abend|morgen abend)(?![\p{L}])"""))
    private val EARLY = Regex(de("""(?iu)(?<![\p{L}])(früh|morgens|in der früh|am morgen|vormittags|am vormittag)(?![\p{L}])"""))
    private val NOON = Regex(de("""(?iu)(?<![\p{L}])(zu mittag|mittags)(?![\p{L}])"""))
    private val DAYTIME_WITHOUT_HOUR = Regex(de("""(?iu)(?<![\p{L}])(heute abend|morgen abend|am abend|abends|morgen früh|in der früh|am vormittag|am nachmittag|nachmittags|vormittags|heute nachmittag|morgen nachmittag|heute früh)(?![\p{L}])"""))

    // Lengths.
    private val LENGTH = Regex("""(?iu)(?<![\p{L}\d])(\d{1,3}|$WORD)\s+(tag|tage|tagen|woche|wochen|monat|monate|monaten)(?![\p{L}])""")

    /** Writes umlaut letters of a pattern so that „ae/oe/ue/ss“ match as well („jaenner“, „uebermorgen“). */
    fun de(pattern: String): String = buildString {
        for (c in pattern) when (c) {
            'ä' -> append("(?:ä|ae)")
            'ö' -> append("(?:ö|oe)")
            'ü' -> append("(?:ü|ue)")
            'ß' -> append("(?:ß|ss)")
            else -> append(c)
        }
    }

    /** One spoken word to its canonical form: umlaut spellings, lower case. */
    private fun canonical(word: String): String = word.lowercase(Locale.GERMAN)
        .replace("ae", "ä").replace("oe", "ö").replace("ue", "ü")

    private fun month(word: String): Int? = MONTHS[canonical(word)] ?: MONTHS[word.lowercase(Locale.GERMAN)]

    /**
     * Ordinals 1–31 as words („vierten“, „achtzehnte“, „einunddreißigsten“): the ending (n|r|s|m) and then „e“ go;
     * of the stem, the stem without „t“ and the stem without „st“ the first that [GermanNumberWords] takes counts.
     */
    fun ordinal(word: String): Int? {
        var w = word.lowercase(Locale.GERMAN).replace("ss", "ß")
        if (w.isEmpty() || w.length > 30) return null
        if (w.last() in "nrsm") w = w.dropLast(1)
        if (w.endsWith("e")) w = w.dropLast(1)
        when (w) {
            "erst" -> return 1
            "dritt" -> return 3
            "siebt", "siebent" -> return 7
        }
        if (!w.endsWith("t")) return null
        for (candidate in listOf(w, w.removeSuffix("t"), w.removeSuffix("st"))) {
            val value = GermanNumberWords.parse(candidate) ?: GermanNumberWords.parse(candidate.replace("ß", "ss"))
            if (value != null) return value.takeIf { it in 1..31 }
        }
        return null
    }

    /** A cardinal as digits or a word; „ein/eine/einen/einem/einer“ = 1 only where [article] allows it. */
    private fun cardinal(word: String, article: Boolean = false): Int? {
        val w = word.lowercase(Locale.GERMAN)
        if (article && w in setOf("ein", "eine", "einen", "einem", "einer")) return 1
        return GermanNumberWords.parse(w) ?: GermanNumberWords.parse(w.replace("ü", "ue").replace("ö", "oe").replace("ß", "ss"))
    }

    private fun unit(word: String): DueUnit = when {
        word.lowercase(Locale.GERMAN).startsWith("tag") -> DueUnit.DAYS
        word.lowercase(Locale.GERMAN).startsWith("woche") -> DueUnit.WEEKS
        else -> DueUnit.MONTHS
    }

    /** A length of a deadline („vierzehn Tage“, „binnen zwei Wochen“, „einen Monat“); null without a unit. */
    fun length(text: String): Pair<Int, DueUnit>? {
        if (text.length > 300) return null
        for (m in LENGTH.findAll(text)) {
            val n = cardinal(m.groupValues[1], article = true) ?: continue
            if (n <= 0) continue
            return n to unit(m.groupValues[2])
        }
        return null
    }

    /** The day and month of an impossible date („31. Februar“) for the sentence that asks back; null when none. */
    fun impossible(text: String): Pair<Int, String>? {
        if (text.length > 300) return null
        for (m in NAMED.findAll(text)) {
            val day = dayNumber(m.groupValues[1]) ?: continue
            val month = month(m.groupValues[2]) ?: continue
            if (day > maxDay(month)) return day to MONTH_NAMES[month - 1]
        }
        for (m in NUMERIC.findAll(text)) {
            val day = m.groupValues[1].toInt()
            val month = m.groupValues[2].toInt()
            if (month in 1..12 && day in 1..31 && day > maxDay(month)) return day to MONTH_NAMES[month - 1]
        }
        return null
    }

    private fun maxDay(month: Int): Int = YearMonth.of(2024, month).lengthOfMonth()

    private fun dayNumber(token: String): Int? {
        val t = token.removeSuffix(".")
        return if (t.all(Char::isDigit)) t.toIntOrNull()?.takeIf { it in 1..31 } else ordinal(t)
    }

    /**
     * The day (and time, for [Lean.FUTURE]) of [text]. A written or spoken date wins over a weekday, a weekday over
     * „heute/morgen…“. A time-of-day without an hour („heute Abend“) asks for the hour.
     */
    fun read(text: String, today: LocalDate, lean: Lean): Read {
        if (text.length > 300) return Read.None
        if (impossible(text) != null) return Read.None
        val day = day(text, today, lean)
        if (lean == Lean.PAST) return day
        val time = time(text)
        return when (day) {
            is Read.Ask -> day
            is Read.Day -> when (time) {
                is TimeRead.At -> Read.Day(day.date, time.time)
                TimeRead.AskHour -> Read.Ask(ASK_TIME)
                TimeRead.None -> day
            }
            Read.None -> when (time) {
                is TimeRead.At -> Read.Day(today, time.time)
                TimeRead.AskHour -> Read.Ask(ASK_TIME)
                TimeRead.None -> Read.None
            }
        }
    }

    sealed interface TimeRead {
        data class At(val time: LocalTime) : TimeRead
        data object AskHour : TimeRead
        data object None : TimeRead
    }

    /** The clock time of [text]: „um neun“, „um 21 Uhr“, „um halb acht“, „um viertel nach drei“, „um 7 Uhr abends“. */
    fun time(text: String): TimeRead {
        if (text.length > 300) return TimeRead.None
        val evening = EVENING.containsMatchIn(text)
        val early = EARLY.containsMatchIn(text)
        fun adjust(hour: Int, minute: Int): LocalTime? {
            if (hour !in 0..23 || minute !in 0..59) return null
            var h = hour
            if (evening && h < 12) h += 12
            else if (!early && h in 1..6) h += 12
            return LocalTime.of(h % 24, minute)
        }
        for (m in HALF.findAll(text)) {
            val h = cardinal(m.groupValues[1]) ?: continue
            if (h in 1..24) adjust(h - 1, 30)?.let { return TimeRead.At(it) }
        }
        for (m in QUARTER.findAll(text)) {
            val h = cardinal(m.groupValues[2]) ?: continue
            val time = if (canonical(m.groupValues[1]).startsWith("viertel nach")) adjust(h, 15)
                else if (h in 1..24) adjust(h - 1, 45) else null
            if (time != null) return TimeRead.At(time)
        }
        for (m in CLOCK.findAll(text)) {
            val minute = (m.groups[2]?.value ?: m.groups[3]?.value)?.toInt() ?: 0
            adjust(m.groupValues[1].toInt(), minute)?.let { return TimeRead.At(it) }
        }
        for (m in CLOCK_WORD.findAll(text)) {
            val h = cardinal(m.groupValues[1]) ?: continue
            // „um neun Uhr an den Anruf“: a word after „Uhr“ that is no number is not a minute.
            val minute = m.groups[2]?.value?.let { cardinal(it) } ?: 0
            adjust(h, minute)?.let { return TimeRead.At(it) }
        }
        if (NOON.containsMatchIn(text)) return TimeRead.At(LocalTime.NOON)
        if (DAYTIME_WITHOUT_HOUR.containsMatchIn(text)) return TimeRead.AskHour
        // „früh“ alone (not „frühestens“, not part of another word) asks as well.
        if (Regex(de("""(?iu)(?<![\p{L}])früh(?![\p{L}])""")).containsMatchIn(text)) return TimeRead.AskHour
        return TimeRead.None
    }

    private fun day(text: String, today: LocalDate, lean: Lean): Read {
        explicit(text, today, lean)?.let { return it }
        if (lean == Lean.FUTURE) {
            END_OF_MONTH.find(text)?.let { m ->
                val month = month(m.groupValues[1]) ?: return@let
                val year = m.groups[2]?.value?.toInt()
                val end = if (year != null) YearMonth.of(year, month).atEndOfMonth()
                    else nextFrom(today) { y -> YearMonth.of(y, month).atEndOfMonth() }
                return Read.Day(end)
            }
            if (MONTH_END.containsMatchIn(text)) return Read.Day(today.with(TemporalAdjusters.lastDayOfMonth()))
            SPAN.find(text)?.let { m ->
                val n = cardinal(m.groupValues[1], article = true) ?: return@let
                if (n <= 0 || n > 999) return@let
                return Read.Day(when (unit(m.groupValues[2])) {
                    DueUnit.DAYS -> today.plusDays(n.toLong())
                    DueUnit.WEEKS -> today.plusWeeks(n.toLong())
                    DueUnit.MONTHS -> today.plusMonths(n.toLong())
                })
            }
            if (NEXT_WEEK.containsMatchIn(text)) return Read.Ask(ASK_DAY)
            if (VAGUE_MONTH.containsMatchIn(text)) return Read.Ask(ASK_DAY)
        }
        WEEKDAY.find(text)?.let { m -> return weekday(m.groupValues[1], m.groupValues[2], today, lean) }
        val morning = MORNING.findAll(text).map { it.range.last }.toSet()
        RELATIVE.findAll(text).forEach { m ->
            val word = canonical(m.groupValues[1])
            // „jeden Morgen“, „heute Morgen“: the morning, not tomorrow.
            if (word == "morgen" && m.range.last in morning) return@forEach
            val date = when (word) {
                "heute" -> today
                "gestern" -> today.minusDays(1)
                "vorgestern" -> today.minusDays(2)
                "morgen" -> today.plusDays(1)
                "übermorgen" -> today.plusDays(2)
                else -> null
            } ?: return@forEach
            return Read.Day(date)
        }
        return Read.None
    }

    /** A written or spoken calendar date. */
    private fun explicit(text: String, today: LocalDate, lean: Lean): Read? {
        ISO.find(text)?.let { m ->
            return date(m.groupValues[3].toInt(), m.groupValues[2].toInt(), m.groupValues[1].toInt())?.let { Read.Day(it) } ?: Read.None
        }
        NUMERIC.find(text)?.let { m ->
            val day = m.groupValues[1].toInt()
            val month = m.groupValues[2].toInt()
            val year = m.groups[3]?.value?.let { if (it.length == 2) 2000 + it.toInt() else it.toInt() }
            if (month in 1..12 && day in 1..31) return resolve(day, month, year, today, lean)
        }
        for (m in NAMED.findAll(text)) {
            val day = dayNumber(m.groupValues[1]) ?: continue
            val month = month(m.groupValues[2]) ?: continue
            return resolve(day, month, m.groups[3]?.value?.toInt(), today, lean)
        }
        return null
    }

    private fun date(day: Int, month: Int, year: Int): LocalDate? =
        try { LocalDate.of(year, month, day) } catch (_: DateTimeException) { null }

    private fun resolve(day: Int, month: Int, year: Int?, today: LocalDate, lean: Lean): Read {
        if (year != null) return date(day, month, year)?.let { Read.Day(it) } ?: Read.None
        val candidates = (today.year - 1..today.year + 1).mapNotNull { date(day, month, it) }
        if (candidates.isEmpty()) return Read.None
        val chosen = when (lean) {
            Lean.FUTURE -> candidates.filter { !it.isBefore(today) }.minOrNull()
            Lean.PAST -> candidates.filter { !it.isBefore(today.minusDays(PAST_BACK)) && !it.isAfter(today.plusDays(PAST_AHEAD)) }
                .minByOrNull { kotlin.math.abs(ChronoUnit.DAYS.between(today, it)) }
        }
        return chosen?.let { Read.Day(it) } ?: Read.None
    }

    private fun nextFrom(today: LocalDate, of: (Int) -> LocalDate): LocalDate =
        (today.year..today.year + 1).map(of).first { !it.isBefore(today) }

    private fun weekday(qualifier: String, name: String, today: LocalDate, lean: Lean): Read {
        val target = WEEKDAYS[canonical(name)] ?: WEEKDAYS.getValue(name.lowercase(Locale.GERMAN))
        val q = canonical(qualifier).trim()
        val past = q.contains("letzt") || q.contains("vergangen") || q == "seit"
        val future = q.contains("nächst") || q.contains("kommend") || (lean == Lean.PAST && q == "ab")
        val before = today.with(TemporalAdjusters.previous(target))
        val after = today.with(TemporalAdjusters.next(target))
        // „ab Mittwoch“ said on a Friday about a pick-up period: the coming Wednesday is five days away, the past one two
        // days back. A pick-up period begins with the deposit, at most a few days after the slip – so a coming day
        // more than three days away is asked against the past one: read wrongly, the later day would make the last day
        // too late (§ 17 Abs 3 ZustG).
        val doubtful = q == "ab" && lean == Lean.PAST && today.dayOfWeek != target && ChronoUnit.DAYS.between(today, after) > 3
        return when {
            past -> Read.Day(before)
            doubtful -> Read.Ask("Kommenden ${WEEKDAY_NAMES.getValue(target)}, ${dayAndMonth(after)}, oder vergangenen " +
                "${WEEKDAY_NAMES.getValue(target)}, ${dayAndMonth(before)}?", listOf(after, before))
            future -> Read.Day(if (q == "ab" && today.dayOfWeek == target) today else after)
            lean == Lean.FUTURE -> Read.Day(after)
            today.dayOfWeek == target ->
                Read.Ask("Heute oder letzten ${WEEKDAY_NAMES.getValue(target)}?", listOf(today, before))
            else -> Read.Day(before)
        }
    }

    /**
     * A day expression as a pattern fragment for other recognisers („bis Freitag“, „bis 15. Jänner“, „bis Ende Jänner“),
     * umlauts already written for both spellings; to be used inside a case-insensitive pattern.
     */
    val DAY_EXPRESSION: String = de("(?:(?:nächsten|kommenden|diesen|am)\\s+)?(?:" + WEEKDAYS.keys.joinToString("|") + ")" +
        "|übermorgen|morgen|heute|\\d{1,2}\\.\\s?\\d{1,2}\\.(?:\\d{2,4})?" +
        "|(?:\\d{1,2}\\.?|\\p{L}+(?:te|ten|ter|tem|ste|sten|ster|stem))\\s+(?:" + MONTHS.keys.joinToString("|") + ")(?:\\s+\\d{4})?" +
        "|ende\\s+(?:" + MONTHS.keys.joinToString("|") + ")|ende des monats|monatsende|in\\s+\\S+\\s+(?:tagen|wochen|monaten)|nächste\\s+woche")

    /** true when [text] names a calendar date (written or spoken with its month). */
    fun containsDate(text: String): Boolean = ISO.containsMatchIn(text) || NUMERIC.containsMatchIn(text) ||
        NAMED.findAll(text).any { dayNumber(it.groupValues[1]) != null && month(it.groupValues[2]) != null }

    /** true when [text] names a day in any form this reader knows. */
    fun containsDay(text: String): Boolean = containsDate(text) || WEEKDAY.containsMatchIn(text) ||
        SPAN.findAll(text).any { cardinal(it.groupValues[1], article = true) != null } || END_OF_MONTH.containsMatchIn(text) ||
        MONTH_END.containsMatchIn(text) || NEXT_WEEK.containsMatchIn(text) || VAGUE_MONTH.containsMatchIn(text) ||
        run {
            val morning = MORNING.findAll(text).map { it.range.last }.toSet()
            RELATIVE.findAll(text).any { !(canonical(it.groupValues[1]) == "morgen" && it.range.last in morning) }
        }

    /** true when [text] names a day or a time. */
    fun containsTime(text: String): Boolean = containsDay(text) || time(text) != TimeRead.None

    private val RECURRENCE = Regex(de("""(?iu)(?<![\p{L}])(?:jeden|jede|jedes)\s+\p{L}+|(?<![\p{L}])(?:täglich|wöchentlich|monatlich|jährlich|stündlich)(?![\p{L}])|(?<![\p{L}])alle\s+(?:\d+|\p{L}+)\s+(?:minuten|stunden|tage|wochen|monate)(?![\p{L}])"""))
    private val DATE_WITH_PREPOSITION = Regex(de("""(?iu)(?:(?<![\p{L}])(?:am|bis|zum|ab|vom|den|dem|spätestens)\s+)?(?:""" +
        ISO.pattern + "|" + NUMERIC.pattern + "|" + NAMED.pattern.removePrefix("(?iu)") + ")"))
    private val RELATIVE_WITH_PREPOSITION = Regex(de("""(?iu)(?:(?<![\p{L}])(?:bis|ab|spätestens)\s+)?(?<![\p{L}])(übermorgen|vorgestern|gestern|heute|morgen)(?![\p{L}])"""))
    private val SPAN_WITH_PREPOSITION = Regex(de("""(?iu)(?:(?<![\p{L}])(?:bis|spätestens)\s+)?""") + SPAN.pattern.removePrefix("(?iu)"))
    private val END_WITH_PREPOSITION = Regex(de("""(?iu)(?:(?<![\p{L}])(?:bis|spätestens|zum)\s+)?""") + END_OF_MONTH.pattern.removePrefix("(?iu)"))

    /** [text] without its day, time and recurrence words – what remains is what the owner wants to be reminded of. */
    fun withoutTimes(text: String): String {
        var t = RECURRENCE.replace(text, " ")
        t = MORNING.replace(t, " ")
        for (rx in listOf(DATE_WITH_PREPOSITION, END_WITH_PREPOSITION, MONTH_END, SPAN_WITH_PREPOSITION, NEXT_WEEK, VAGUE_MONTH,
                HALF, QUARTER, CLOCK, DAYTIME_WITHOUT_HOUR, EVENING, EARLY, NOON)) t = rx.replace(t, " ")
        // „um neun Uhr an den Anruf“: the word after „Uhr“ stays when it is no minute.
        t = CLOCK_WORD.replace(t) { m ->
            when {
                cardinal(m.groupValues[1]) == null -> m.value
                m.groups[2] != null && cardinal(m.groupValues[2]) == null -> " " + m.groupValues[2]
                else -> " "
            }
        }
        t = WEEKDAY.replace(t, " ")
        t = RELATIVE_WITH_PREPOSITION.replace(t, " ")
        return t.replace(Regex("\\s+"), " ").replace(Regex("\\s+,"), ",").trim()
    }

    /** The weekday of „jeden Montag“, or null. */
    fun weekdayAfterEvery(text: String): DayOfWeek? {
        val m = Regex(de("""(?iu)(?<![\p{L}])(?:jeden|immer am)\s+(""" + WEEKDAYS.keys.joinToString("|") + """)(?![\p{L}])""")).find(text)
            ?: return null
        return WEEKDAYS[canonical(m.groupValues[1])] ?: WEEKDAYS[m.groupValues[1].lowercase(Locale.GERMAN)]
    }

    /** „Montag, 4. Jänner“ – the year only when the day is more than half a year away. [article]: „Montag, der 4. Jänner“. */
    fun spoken(date: LocalDate, today: LocalDate, article: Boolean = false): String {
        val far = kotlin.math.abs(ChronoUnit.DAYS.between(today, date)) > 183
        return WEEKDAY_NAMES.getValue(date.dayOfWeek) + ", " + (if (article) "der " else "") + date.dayOfMonth + ". " +
            MONTH_NAMES[date.monthValue - 1] + if (far) " " + date.year else ""
    }

    /** „4. Jänner“. */
    fun dayAndMonth(date: LocalDate): String = date.dayOfMonth.toString() + ". " + MONTH_NAMES[date.monthValue - 1]

    /** „Mo 04.01.2027“. */
    fun short(date: LocalDate): String = AustrianDeadlines.shortDate(date)

    /** „04.01.“ */
    fun dotted(date: LocalDate): String = AustrianDeadlines.numericDate(date).substring(0, 6)

    fun weekdayName(date: LocalDate): String = WEEKDAY_NAMES.getValue(date.dayOfWeek)

    /** The holiday on [date], for „das ist der Christtag“-style remarks; null on an ordinary day or outside the years. */
    fun holiday(date: LocalDate): String? = if (AustrianHolidays.inRange(date)) AustrianHolidays.holidayName(date) else null

    /** „in 17 Tagen“, „morgen“, „heute“, „übermorgen“, „vor 3 Tagen“. */
    fun distance(date: LocalDate, today: LocalDate): String {
        val days = ChronoUnit.DAYS.between(today, date)
        return when {
            days == 0L -> "heute"
            days == 1L -> "morgen"
            days == 2L -> "übermorgen"
            days == -1L -> "gestern"
            days > 0 -> "in $days Tagen"
            else -> "vor ${-days} Tagen"
        }
    }
}
