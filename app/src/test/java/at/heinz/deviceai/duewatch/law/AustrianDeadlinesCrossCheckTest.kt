package at.heinz.deviceai.duewatch.law

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

/**
 * Gegenprüfung Recht: every day of 2026 to 2030 and 1066 deadlines (the vectors of [AustrianDeadlinesTest] and 1025
 * generated cases over 2026 to 2029: every kind of delivery, days, weeks and months, month ends and the 29th of
 * February, ends on a Saturday, Sunday, holiday, Karfreitag, 24th or 31st of December, starts before and inside both
 * suspension periods, deadlines over both periods, every authority and remedy) as an independent reference computed
 * them. The reference was written from the RIS text alone, not from this code: its own Easter formula (Lichtenberg),
 * the holiday list read from § 1 Feiertagsruhegesetz (NOR40213432), the suspension of § 222 Abs 1 ZPO (NOR40124564) by
 * counting the days outside the periods. It also checked that the recommended day is never after the last day of any
 * kind of procedure (civil with and without suspension, non-contentious, AVG) for every service day the facts allow.
 * The tables are in test/resources/duewatch; all cases are made up.
 */
class AustrianDeadlinesCrossCheckTest {

    private fun table(name: String): List<List<String>> =
        requireNotNull(javaClass.getResource("/duewatch/$name")) { "Tabelle fehlt: $name" }.readText()
            .lines().filter { it.isNotBlank() && !it.startsWith("#") }.map { it.split('\t') }

    private fun day(text: String): LocalDate? = if (text == "-") null else LocalDate.parse(text)

    @Test fun everyDayOf2026To2030IsTheReferenceDay() {
        val rows = table("gegenpruefung-tage.tsv")
        assertEquals("1826 Tage 2026–2030", 1826, rows.size)
        val wrong = ArrayList<String>()
        for (row in rows) {
            val d = LocalDate.parse(row[0])
            val name = row[1].takeIf { it != "-" }
            fun check(what: String, expected: Any?, actual: Any?) {
                if (expected != actual) wrong += "$d $what: Referenz $expected, App $actual"
            }
            check("Feiertag", name, AustrianHolidays.holidayName(d))
            check("Karfreitag", row[2].toBoolean(), AustrianHolidays.isGoodFriday(d))
            check("Fristende zu (ZPO)", row[3].toBoolean(), AustrianHolidays.closedForEnd(d, avg = false))
            check("Fristende zu (AVG)", row[4].toBoolean(), AustrianHolidays.closedForEnd(d, avg = true))
            check("Werktag mit Samstag", row[5].toBoolean(), AustrianHolidays.isWerktag(d, saturdayCounts = true))
            check("Werktag ohne Samstag", row[6].toBoolean(), AustrianHolidays.isWerktag(d, saturdayCounts = false))
        }
        assertTrue("${wrong.size} Abweichungen:\n" + wrong.take(30).joinToString("\n"), wrong.isEmpty())
    }

    @Test fun everyDeadlineIsTheReferenceDeadline() {
        val rows = table("gegenpruefung-faelle.tsv")
        assertTrue("mindestens 300 erzeugte Fälle", rows.count { it[0].startsWith("G") } >= 300)
        val wrong = ArrayList<String>()
        for (row in rows) {
            val id = row[0]
            val input = DueInput(LocalDate.parse(row[1]), DueDelivery.valueOf(row[2]), row[3].toInt(), DueUnit.valueOf(row[4]),
                DueAuthority.valueOf(row[5]), DueRemedy.valueOf(row[6]), if (row[7] == "true") true else null)
            val outcome = AustrianDeadlines.compute(input)
            if (outcome !is DueOutcome.Result) {
                wrong += "$id: nicht gerechnet"
                continue
            }
            val r = outcome.result
            fun check(what: String, expected: Any?, actual: Any?) {
                if (expected != actual) wrong += "$id $what: Referenz $expected, App $actual"
            }
            check("zugestellt", day(row[8]), r.served)
            check("fiktiv zugestellt", day(row[9]), r.servedLatest)
            check("Rohende", day(row[10]), r.rawEnd)
            check("empfohlen", day(row[11]), r.lastDay)
            check("später", day(row[12]), r.later)
            check("Art", row[13].takeIf { it != "-" }, r.laterKind?.name)
            check("Bedingung nur mit späterem Tag", r.later != null, r.laterIf != null)
        }
        assertTrue("${wrong.size} Abweichungen von ${rows.size} Fällen:\n" + wrong.take(30).joinToString("\n"), wrong.isEmpty())
    }
}
