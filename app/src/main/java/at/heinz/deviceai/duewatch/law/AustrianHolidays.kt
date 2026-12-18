package at.heinz.deviceai.duewatch.law

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.Month

/**
 * The Austrian days on which a deadline cannot end, and the Werktage of the service rules. Pure; no clock.
 *
 * Rules, each from the RIS text of the version in force (read 18.12.2026):
 * - Holidays: § 1 Abs 1 Feiertagsruhegesetz 1957 (RIS NOR40213432) – 1. Jänner (Neujahr), 6. Jänner (Heilige Drei
 *   Könige), Ostermontag, 1. Mai (Staatsfeiertag), Christi Himmelfahrt, Pfingstmontag, Fronleichnam, 15. August
 *   (Mariä Himmelfahrt), 26. Oktober (Nationalfeiertag), 1. November (Allerheiligen), 8. Dezember (Mariä Empfängnis),
 *   25. Dezember (Weihnachten) und 26. Dezember (Stephanstag). The names are the law's own.
 * - End of a deadline: § 126 Abs 2 ZPO (NOR40138482) – „Fällt das Ende einer Frist auf einen Samstag, Sonntag, Feiertag
 *   oder Karfreitag, so ist der nächste Tag, der nicht einer der vorgenannten Tage ist, als letzter Tag der Frist
 *   anzusehen.“ § 33 Abs 2 AVG (NOR40254631) names the 24. Dezember in addition ([closedForEnd] with avg = true).
 * - The Karfreitag is no general holiday; only those two rules name it. The 24. Dezember is no holiday at all.
 * - Werktage: Sundays and holidays never are. Saturdays count unless the rule excludes them: § 26 Abs 2 ZustG
 *   (NOR40096041) does not, § 35 Abs 6 ZustG (NOR40211388) and § 89d Abs 2 GOG (NOR40137951) do („wobei Samstage nicht
 *   als Werktage gelten“). The Karfreitag and the 24. Dezember are Werktage (the cautious reading for service).
 *
 * Easter: the Gregorian computus (Meeus/Jones/Butcher). Christi Himmelfahrt = Easter + 39 days, Pfingstmontag + 50,
 * Fronleichnam + 60. Only the years [FIRST_YEAR]..[LAST_YEAR] are computed; any other year is refused, never guessed.
 */
internal object AustrianHolidays {
    const val FIRST_YEAR = 2000
    const val LAST_YEAR = 2099

    fun inRange(d: LocalDate): Boolean = d.year in FIRST_YEAR..LAST_YEAR

    /** Easter Sunday of [year] (Gregorian). @throws IllegalArgumentException outside [FIRST_YEAR]..[LAST_YEAR]. */
    fun easterSunday(year: Int): LocalDate {
        require(year in FIRST_YEAR..LAST_YEAR) { "YEAR_OUT_OF_RANGE" }
        val a = year % 19
        val b = year / 100
        val c = year % 100
        val d = b / 4
        val e = b % 4
        val f = (b + 8) / 25
        val g = (b - f + 1) / 3
        val h = (19 * a + b - d - g + 15) % 30
        val i = c / 4
        val k = c % 4
        val l = (32 + 2 * e + 2 * i - h - k) % 7
        val m = (a + 11 * h + 22 * l) / 451
        val month = (h + l - 7 * m + 114) / 31
        val day = (h + l - 7 * m + 114) % 31 + 1
        return LocalDate.of(year, month, day)
    }

    /** The name of the public holiday on [d] (§ 1 Abs 1 Feiertagsruhegesetz), or null. */
    fun holidayName(d: LocalDate): String? {
        val easter = easterSunday(d.year)
        FIXED[d.month to d.dayOfMonth]?.let { return it }
        return when (d) {
            easter.plusDays(1) -> "Ostermontag"
            easter.plusDays(39) -> "Christi Himmelfahrt"
            easter.plusDays(50) -> "Pfingstmontag"
            easter.plusDays(60) -> "Fronleichnam"
            else -> null
        }
    }

    /** Easter Sunday − 2 days. */
    fun isGoodFriday(d: LocalDate): Boolean = d == easterSunday(d.year).minusDays(2)

    /**
     * true when a deadline cannot end on [d]: Saturday, Sunday, holiday or Karfreitag (§ 126 Abs 2 ZPO), and with
     * [avg] also the 24. Dezember (§ 33 Abs 2 AVG).
     */
    fun closedForEnd(d: LocalDate, avg: Boolean): Boolean =
        d.dayOfWeek == DayOfWeek.SATURDAY || d.dayOfWeek == DayOfWeek.SUNDAY || holidayName(d) != null ||
            isGoodFriday(d) || (avg && d.month == Month.DECEMBER && d.dayOfMonth == 24)

    /** A Werktag of the service rules: never Sunday or a holiday; Saturday only with [saturdayCounts]. */
    fun isWerktag(d: LocalDate, saturdayCounts: Boolean): Boolean = when {
        d.dayOfWeek == DayOfWeek.SUNDAY || holidayName(d) != null -> false
        d.dayOfWeek == DayOfWeek.SATURDAY -> saturdayCounts
        else -> true
    }

    /** The first day from [d] on that is not [closedForEnd]. */
    fun nextOpen(d: LocalDate, avg: Boolean): LocalDate {
        var day = d
        while (closedForEnd(day, avg)) day = day.plusDays(1)
        return day
    }

    private val FIXED: Map<Pair<Month, Int>, String> = mapOf(
        (Month.JANUARY to 1) to "Neujahr",
        (Month.JANUARY to 6) to "Heilige Drei Könige",
        (Month.MAY to 1) to "Staatsfeiertag",
        (Month.AUGUST to 15) to "Mariä Himmelfahrt",
        (Month.OCTOBER to 26) to "Nationalfeiertag",
        (Month.NOVEMBER to 1) to "Allerheiligen",
        (Month.DECEMBER to 8) to "Mariä Empfängnis",
        (Month.DECEMBER to 25) to "Weihnachten",
        (Month.DECEMBER to 26) to "Stephanstag",
    )
}
