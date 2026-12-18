package at.heinz.deviceai.duewatch.law

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.temporal.ChronoUnit

/** How the document reached the owner. */
internal enum class DueDelivery { PERSONAL, DEPOSITED, PLAIN_MAIL, ELECTRONIC }

/** Who sent it, as far as the owner's words tell. Unsure stays unsure: the app never asks and never guesses. */
internal enum class DueAuthority { COURT_CIVIL, COURT_NONCONTENTIOUS, COURT_UNSURE, AUTHORITY, UNSURE }

/** The remedy the owner named: appeal-like (Berufung, Rekurs, Revision, Revisionsrekurs and their answers) or other. */
internal enum class DueRemedy { APPEAL_LIKE, OTHER, UNSURE }

internal enum class DueUnit { DAYS, WEEKS, MONTHS }

/** Which later day [DueResult.later] is. */
internal enum class DueLaterKind {
    /** § 222 ZPO: only in civil appeal proceedings without an exception of § 222 Abs 2. */
    HEMMUNG,
    /** § 33 Abs 2 AVG: only before an administrative authority, where the 24th of December does not count. */
    AVG_CHRISTMAS_EVE,
    /** § 35 Abs 6 ZustG, § 89d Abs 2 GOG: only when the electronic document was not opened before that day. */
    OPENED_LATER,
}

/** The part of the calculation a step belongs to; the board shows the parts as its headings. */
internal enum class DueStepPart { SERVICE, LENGTH, RESULT }

/**
 * What the owner said. [event]: the day of his delivery fact (handed over, ready for pick-up from, date of the letter,
 * arrived electronically). [length]/[unit]: only what the owner said. [exception]: true when he named a case of
 * § 222 Abs 2 ZPO; null when nothing is known.
 */
internal data class DueInput(
    val event: LocalDate,
    val delivery: DueDelivery,
    val length: Int,
    val unit: DueUnit,
    val authority: DueAuthority = DueAuthority.UNSURE,
    val remedy: DueRemedy = DueRemedy.UNSURE,
    val exception: Boolean? = null,
)

/** One line of the calculation with its legal source. [formula]: an arithmetic line („21.12.2026 + 14 Tage = …“). */
internal data class DueStep(val text: String, val source: String, val part: DueStepPart = DueStepPart.RESULT,
                            val formula: Boolean = false)

/**
 * [served]: the day from which the recommendation counts (the earliest possible service day). [rawEnd]: [served] plus
 * the length (§ 125 ZPO, § 32 AVG). [lastDay]: the recommended, earliest safe last day. [later]: at most one later
 * day, only with its spoken condition [laterIf]. [servedLatest]: for an electronic delivery the day the law deems it
 * served when it was not opened earlier; otherwise [served].
 */
internal data class DueResult(
    val served: LocalDate,
    val rawEnd: LocalDate,
    val lastDay: LocalDate,
    val later: LocalDate?,
    val laterIf: String?,
    val steps: List<DueStep>,
    val laterKind: DueLaterKind? = null,
    val servedLatest: LocalDate = served,
)

internal sealed interface DueOutcome {
    data class Result(val result: DueResult) : DueOutcome
    /** Not calculated; [reason] is one sentence for the owner. */
    data class Refused(val reason: String) : DueOutcome
}

/**
 * Austrian deadline arithmetic for a lay person: the earliest safe last day, with every step's source. Pure; no
 * clock, no network, no model. Each rule is taken from the RIS text of the version in force, read 18.12.2026
 * ([RULES_AS_OF]):
 *
 * Service day ([servedOn]):
 * - Personal hand-over, also to an adult of the household: the day of the hand-over – § 13 Abs 1 ZustG
 *   (NOR40096028), § 16 Abs 1 ZustG (NOR40096030). The case of § 16 Abs 5 (absent, effective the day after the return)
 *   is not computed: it only makes the deadline later.
 * - Deposited with a yellow slip: § 17 Abs 3 ZustG (NOR40096031) „Hinterlegte Dokumente gelten mit dem ersten Tag
 *   dieser Frist als zugestellt.“ – the first day of the pick-up period, never the day it was fetched.
 * - Without proof of service, in the letterbox: § 26 Abs 2 ZustG (NOR40096041) „Die Zustellung gilt als am dritten
 *   Werktag nach der Übergabe an das Zustellorgan bewirkt.“ – counted from the date of the letter (the earliest
 *   possible hand-over); Saturdays count, the rule does not exclude them.
 * - Electronic: § 35 Abs 6 ZustG (NOR40211388) „am ersten Werktag nach der Versendung der ersten elektronischen
 *   Verständigung …, wobei Samstage nicht als Werktage gelten“; for the courts' electronic legal transactions
 *   § 89d Abs 2 GOG (NOR40137951), same day. But § 35 Abs 5 ZustG: „Ein zur Abholung bereitgehaltenes Dokument gilt
 *   jedenfalls mit seiner Abholung als zugestellt.“, and courts also serve through those delivery services
 *   (§ 89a Abs 3 GOG, NOR40137949). Opened on the day it arrived, it is served that day – so [compute] counts from
 *   the arrival day and names the deemed day only as the later variant with its condition.
 *
 * Length: § 125 Abs 1 and 2 ZPO (NOR12020258) and § 32 AVG (NOR12063019), same content – days: the day of the event
 * is not counted; weeks and months: the day of the same name or number, else the last day of that month.
 *
 * Recommended last day: the raw end, moved on while it is a Saturday, Sunday, holiday or Karfreitag (§ 126 Abs 2 ZPO,
 * NOR40138482). Never moved over the 24th of December and never extended by a Hemmung: it is the earliest of every
 * possible kind of procedure.
 *
 * At most one later variant, A before B before C:
 * - A, § 222 Abs 1 ZPO (NOR40124564): the Notfristen of appeal proceedings are suspended from 15 July to 17 August and
 *   from 24 December to 6 January (both inclusive). Not in non-contentious proceedings (§ 23 Abs 1 AußStrG,
 *   NOR40124990: „ausgenommen § 222 ZPO“), not before an authority, not in the cases of § 222 Abs 2 ZPO, and not in
 *   labour and social matters, execution or insolvency: „§ 222 ZPO ist nicht anzuwenden.“ (§ 39 Abs 4 ASGG,
 *   NOR40124905), likewise § 78 Abs 2 Z 3 EO (NOR40233593) and § 254 Abs 1 Z 4 IO (NOR40254170).
 * - B, § 33 Abs 2 AVG (NOR40254631): an end on the 24th of December moves on – only before an administrative authority.
 * - C, electronic: the day counted from the deemed service day, only when it was not opened earlier.
 */
internal object AustrianDeadlines {
    const val RULES_AS_OF = "2026-12-18"
    val RULES_DATE: LocalDate = LocalDate.parse(RULES_AS_OF)

    const val MAX_DAYS = 365
    const val MAX_WEEKS = 52
    const val MAX_MONTHS = 24

    /**
     * § 222 Abs 1 ZPO: only the Notfristen „im Berufungs- und Revisionsverfahren sowie im Rekurs- und
     * Revisionsrekursverfahren“; never in the proceedings of § 23 Abs 1 AußStrG, § 39 Abs 4 ASGG, § 78 Abs 2 Z 3 EO and
     * § 254 Abs 1 Z 4 IO, never in the cases of § 222 Abs 2 ZPO.
     */
    const val LATER_IF_HEMMUNG = "nur im Zivilprozess (nicht Außerstreit, nicht Arbeits- und Sozialgericht, nicht " +
        "Exekution oder Insolvenz, nicht Behörde), nur für Berufung, Rekurs, Revision oder Revisionsrekurs samt " +
        "Beantwortung und wenn keine Ausnahme des § 222 Abs 2 ZPO greift (etwa Unterhalt, einstweilige Verfügung, " +
        "Verfahrenshilfe, Versäumungs- oder Anerkenntnisurteil, Besitzstörung, Wechsel, Bau, Streit nach §§ 35–37 EO, " +
        "Beweissicherung, Wiedereinsetzung, Ablehnung)"
    const val LATER_IF_AVG = "nur bei einer Verwaltungsbehörde nach dem AVG – dort zählt der 24. Dezember nicht"

    fun laterIfOpened(deemed: LocalDate): String = "nur wenn du es nicht vor ${shortDate(deemed)} geöffnet hast"

    const val REFUSED_LENGTH = "Diese Fristlänge rechne ich nicht – ich rechne 1 bis 365 Tage, 1 bis 52 Wochen oder " +
        "1 bis 24 Monate. Prüf bitte, was in der Rechtsmittelbelehrung steht."
    const val REFUSED_YEARS = "Für dieses Jahr rechne ich nicht – meine Feiertage reichen von 2000 bis 2099."

    fun lengthAllowed(length: Int, unit: DueUnit): Boolean = when (unit) {
        DueUnit.DAYS -> length in 1..MAX_DAYS
        DueUnit.WEEKS -> length in 1..MAX_WEEKS
        DueUnit.MONTHS -> length in 1..MAX_MONTHS
    }

    /** The day the law deems the document served (see the class comment). */
    fun servedOn(event: LocalDate, delivery: DueDelivery): LocalDate = when (delivery) {
        DueDelivery.PERSONAL, DueDelivery.DEPOSITED -> event
        DueDelivery.PLAIN_MAIL -> {
            var day = event
            var count = 0
            while (count < 3) {
                day = day.plusDays(1)
                if (AustrianHolidays.isWerktag(day, saturdayCounts = true)) count++
            }
            day
        }
        DueDelivery.ELECTRONIC -> {
            var day = event.plusDays(1)
            while (!AustrianHolidays.isWerktag(day, saturdayCounts = false)) day = day.plusDays(1)
            day
        }
    }

    /** The earliest possible service day: for an electronic delivery the arrival day (§ 35 Abs 5 ZustG). */
    fun earliestServed(event: LocalDate, delivery: DueDelivery): LocalDate =
        if (delivery == DueDelivery.ELECTRONIC) event else servedOn(event, delivery)

    /** [served] + the length (§ 125 ZPO, § 32 AVG). */
    fun rawEnd(served: LocalDate, length: Int, unit: DueUnit): LocalDate = when (unit) {
        DueUnit.DAYS -> served.plusDays(length.toLong())
        DueUnit.WEEKS -> served.plusWeeks(length.toLong())
        // plusMonths keeps the day of the month or takes the last day of the shorter month, as § 125 Abs 2 says.
        DueUnit.MONTHS -> served.plusMonths(length.toLong())
    }

    /**
     * The raw end extended by the suspension of § 222 Abs 1 ZPO (not yet moved by § 126). The windows are inclusive
     * (15.07.–17.08. = 34 days, 24.12.–06.01. = 14 days) and taken in time order: a window that begins within the
     * running deadline adds its whole length; a deadline that begins within a window gets the rest of it.
     */
    fun suspendedEnd(served: LocalDate, rawEnd: LocalDate): LocalDate {
        val first = served.plusDays(1)
        var end = rawEnd
        for ((start, stop) in windows(served.year - 1, served.year + 3)) {
            val length = ChronoUnit.DAYS.between(start, stop) + 1
            if (!start.isBefore(first) && !start.isAfter(end)) end = end.plusDays(length)
            else if (!first.isBefore(start) && !first.isAfter(stop)) end = end.plusDays(ChronoUnit.DAYS.between(first, stop) + 1)
        }
        return end
    }

    private fun windows(fromYear: Int, toYear: Int): List<Pair<LocalDate, LocalDate>> = (fromYear..toYear).flatMap { y ->
        listOf(LocalDate.of(y, 7, 15) to LocalDate.of(y, 8, 17), LocalDate.of(y, 12, 24) to LocalDate.of(y + 1, 1, 6))
    }.sortedBy { it.first }

    fun compute(input: DueInput): DueOutcome {
        if (!lengthAllowed(input.length, input.unit)) return DueOutcome.Refused(REFUSED_LENGTH)
        if (!AustrianHolidays.inRange(input.event)) return DueOutcome.Refused(REFUSED_YEARS)
        return try {
            DueOutcome.Result(calculate(input))
        } catch (outOfYears: IllegalArgumentException) {
            DueOutcome.Refused(REFUSED_YEARS)
        }
    }

    private fun calculate(input: DueInput): DueResult {
        val served = earliestServed(input.event, input.delivery)
        val deemed = servedOn(input.event, input.delivery)
        val raw = rawEnd(served, input.length, input.unit)
        val last = AustrianHolidays.nextOpen(raw, avg = false)
        require(AustrianHolidays.inRange(last)) { "YEAR_OUT_OF_RANGE" }

        var later: LocalDate? = null
        var kind: DueLaterKind? = null
        val hemmungPossible = input.authority in setOf(DueAuthority.COURT_CIVIL, DueAuthority.COURT_UNSURE, DueAuthority.UNSURE) &&
            input.remedy != DueRemedy.OTHER && input.exception != true
        if (hemmungPossible) {
            val suspended = AustrianHolidays.nextOpen(suspendedEnd(served, raw), avg = false)
            if (suspended.isAfter(last)) { later = suspended; kind = DueLaterKind.HEMMUNG }
        }
        if (later == null && input.authority in setOf(DueAuthority.AUTHORITY, DueAuthority.UNSURE)) {
            val avg = AustrianHolidays.nextOpen(raw, avg = true)
            if (avg.isAfter(last)) { later = avg; kind = DueLaterKind.AVG_CHRISTMAS_EVE }
        }
        if (later == null && input.delivery == DueDelivery.ELECTRONIC) {
            val opened = AustrianHolidays.nextOpen(rawEnd(deemed, input.length, input.unit), avg = false)
            if (opened.isAfter(last)) { later = opened; kind = DueLaterKind.OPENED_LATER }
        }
        later?.let { require(AustrianHolidays.inRange(it)) { "YEAR_OUT_OF_RANGE" } }
        val laterIf = when (kind) {
            DueLaterKind.HEMMUNG -> LATER_IF_HEMMUNG
            DueLaterKind.AVG_CHRISTMAS_EVE -> LATER_IF_AVG
            DueLaterKind.OPENED_LATER -> laterIfOpened(deemed)
            null -> null
        }
        val steps = steps(input, served, deemed, raw, last, later, kind)
        return DueResult(served, raw, last, later, laterIf, steps, kind, deemed)
    }

    private fun steps(input: DueInput, served: LocalDate, deemed: LocalDate, raw: LocalDate, last: LocalDate,
                      later: LocalDate?, kind: DueLaterKind?): List<DueStep> {
        val steps = ArrayList<DueStep>()
        val service = DueStepPart.SERVICE
        when (input.delivery) {
            DueDelivery.PERSONAL -> steps += DueStep("Persönlich übernommen am ${shortDate(input.event)} – an diesem " +
                "Tag zugestellt", "§ 13 Abs 1, § 16 Abs 1 ZustG", service)
            DueDelivery.DEPOSITED -> steps += DueStep("Hinterlegt, abholbereit ab ${shortDate(input.event)} – gilt als " +
                "zugestellt", "§ 17 Abs 3 ZustG", service)
            DueDelivery.PLAIN_MAIL -> steps += DueStep("Im Postkasten, Schreiben vom ${shortDate(input.event)} – gilt am " +
                "dritten Werktag danach als zugestellt, Samstag zählt mit: ${shortDate(served)}", "§ 26 Abs 2 ZustG", service)
            DueDelivery.ELECTRONIC -> {
                steps += DueStep("Elektronisch eingelangt am ${shortDate(input.event)} – an diesem Tag geöffnet, ist es " +
                    "an diesem Tag zugestellt", "§ 35 Abs 5 ZustG", service)
                steps += DueStep("Sonst gilt es am nächsten Werktag ohne Samstag als zugestellt: ${shortDate(deemed)}",
                    "§ 35 Abs 6 ZustG, § 89d Abs 2 GOG", service)
            }
        }
        val length = DueStepPart.LENGTH
        val count = lengthText(input.length, input.unit)
        val days = input.unit == DueUnit.DAYS
        val lengthSource = when (input.authority) {
            DueAuthority.AUTHORITY -> if (days) "§ 32 Abs 1 AVG" else "§ 32 Abs 2 AVG"
            DueAuthority.UNSURE -> if (days) "§ 125 Abs 1 ZPO, § 32 Abs 1 AVG" else "§ 125 Abs 2 ZPO, § 32 Abs 2 AVG"
            else -> if (days) "§ 125 Abs 1 ZPO" else "§ 125 Abs 2 ZPO"
        }
        steps += DueStep(if (days) "$count, der Zustelltag zählt nicht" else "$count, endet am Tag gleicher " +
            (if (input.unit == DueUnit.WEEKS) "Benennung" else "Zahl, sonst am Monatsletzten"), lengthSource, length)
        steps += DueStep("${numericDate(served)} + $count = ${shortDate(raw)}", lengthSource, length, formula = true)

        val result = DueStepPart.RESULT
        // § 33 Abs 2 AVG never ends a deadline on the 24th of December: a recommended 24th stands on § 126 Abs 2 ZPO.
        val endSource = if (input.authority == DueAuthority.AUTHORITY && !AustrianHolidays.closedForEnd(last, avg = true))
            "§ 33 Abs 2 AVG" else "§ 126 Abs 2 ZPO"
        steps += if (raw == last) {
            DueStep("Letzter sicherer Tag: ${shortDate(last)} – kein Feiertag, kein Wochenende", endSource, result)
        } else {
            DueStep("${shortDate(raw)} ist ${closedName(raw)} – letzter sicherer Tag: ${shortDate(last)}", endSource, result)
        }
        if (later != null) steps += when (kind) {
            DueLaterKind.HEMMUNG -> DueStep("Nur im Zivilprozess ohne Ausnahme, mit Hemmung: ${shortDate(later)}",
                "§ 222 ZPO", result)
            DueLaterKind.AVG_CHRISTMAS_EVE -> DueStep("Nur bei einer Verwaltungsbehörde, 24. Dezember zählt nicht: " +
                shortDate(later), "§ 33 Abs 2 AVG", result)
            DueLaterKind.OPENED_LATER -> DueStep("Nur wenn du es nicht vor ${shortDate(deemed)} geöffnet hast: " +
                shortDate(later), "§ 35 Abs 6 ZustG", result)
            null -> error("later without kind")
        }
        return steps
    }

    /** Why a deadline cannot end on [d]: „ein Samstag“, „ein Feiertag (Neujahr)“, „Karfreitag“. */
    private fun closedName(d: LocalDate): String {
        AustrianHolidays.holidayName(d)?.let { return "ein Feiertag ($it)" }
        if (AustrianHolidays.isGoodFriday(d)) return "Karfreitag"
        return if (d.dayOfWeek == DayOfWeek.SATURDAY) "ein Samstag" else "ein Sonntag"
    }

    /**
     * The reminder day before the end: [last] − 7 days, back to the previous working day (Monday to Friday, no
     * holiday). Null when that is not at least the day after [today].
     */
    fun vorfrist(last: LocalDate, today: LocalDate): LocalDate? {
        var day = last.minusDays(7)
        while (day.dayOfWeek == DayOfWeek.SATURDAY || day.dayOfWeek == DayOfWeek.SUNDAY ||
            (AustrianHolidays.inRange(day) && AustrianHolidays.holidayName(day) != null)) day = day.minusDays(1)
        return day.takeIf { it.isAfter(today) && AustrianHolidays.inRange(it) }
    }

    /** „14 Tage“, „1 Woche“, „2 Monate“. */
    fun lengthText(length: Int, unit: DueUnit): String = "$length " + when (unit) {
        DueUnit.DAYS -> if (length == 1) "Tag" else "Tage"
        DueUnit.WEEKS -> if (length == 1) "Woche" else "Wochen"
        DueUnit.MONTHS -> if (length == 1) "Monat" else "Monate"
    }

    /** „Mo 04.01.2027“. */
    fun shortDate(d: LocalDate): String = WEEKDAYS.getValue(d.dayOfWeek) + " " + numericDate(d)

    /** „04.01.2027“. */
    fun numericDate(d: LocalDate): String = StringBuilder(10).apply {
        if (d.dayOfMonth < 10) append('0')
        append(d.dayOfMonth).append('.')
        if (d.monthValue < 10) append('0')
        append(d.monthValue).append('.').append(d.year)
    }.toString()

    private val WEEKDAYS = mapOf(DayOfWeek.MONDAY to "Mo", DayOfWeek.TUESDAY to "Di", DayOfWeek.WEDNESDAY to "Mi",
        DayOfWeek.THURSDAY to "Do", DayOfWeek.FRIDAY to "Fr", DayOfWeek.SATURDAY to "Sa", DayOfWeek.SUNDAY to "So")
}
