package at.heinz.deviceai.duewatch.law

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.time.LocalDate

/**
 * The test vectors of the specification (§ 12.2), recomputed with an independent reference before they were built in,
 * and the invariants over every day of 2026 to 2028. All cases are made up.
 */
class AustrianDeadlinesTest {

    private fun d(text: String): LocalDate = LocalDate.parse(text)

    private class Vector(val name: String, val event: String, val delivery: DueDelivery, val length: Int, val unit: DueUnit,
                         val authority: DueAuthority, val remedy: DueRemedy, val raw: String, val last: String, val later: String?)

    private fun result(input: DueInput): DueResult = when (val outcome = AustrianDeadlines.compute(input)) {
        is DueOutcome.Result -> outcome.result
        is DueOutcome.Refused -> { fail("abgelehnt: ${outcome.reason}"); error("unreachable") }
    }

    @Test fun theVectorsOfTheSpecification() {
        val court = DueAuthority.COURT_UNSURE
        val appeal = DueRemedy.APPEAL_LIKE
        val other = DueRemedy.OTHER
        val personal = DueDelivery.PERSONAL
        val days = DueUnit.DAYS
        val weeks = DueUnit.WEEKS
        val months = DueUnit.MONTHS
        val vectors = listOf(
            Vector("S1", "2026-12-21", DueDelivery.DEPOSITED, 14, days, court, appeal, "2027-01-04", "2027-01-04", "2027-01-18"),
            Vector("V1", "2026-12-18", DueDelivery.DEPOSITED, 14, days, court, appeal, "2027-01-01", "2027-01-04", "2027-01-15"),
            Vector("V1b", "2026-12-18", DueDelivery.DEPOSITED, 14, days, DueAuthority.COURT_NONCONTENTIOUS, appeal,
                "2027-01-01", "2027-01-04", null),
            Vector("V2", "2026-12-14", personal, 4, weeks, court, appeal, "2027-01-11", "2027-01-11", "2027-01-25"),
            Vector("V3", "2026-12-10", personal, 2, weeks, DueAuthority.AUTHORITY, DueRemedy.UNSURE, "2026-12-24", "2026-12-24", "2026-12-28"),
            Vector("V3b", "2026-12-10", personal, 2, weeks, court, other, "2026-12-24", "2026-12-24", null),
            Vector("V4", "2027-03-12", personal, 14, days, court, other, "2027-03-26", "2027-03-30", null),
            Vector("V5", "2027-07-20", personal, 4, weeks, court, appeal, "2027-08-17", "2027-08-17", "2027-09-14"),
            Vector("V6", "2026-12-28", personal, 14, days, court, appeal, "2027-01-11", "2027-01-11", "2027-01-20"),
            Vector("V6b", "2026-12-28", personal, 4, weeks, court, appeal, "2027-01-25", "2027-01-25", "2027-02-03"),
            Vector("V7", "2028-01-31", personal, 1, months, court, other, "2028-02-29", "2028-02-29", null),
            Vector("V8", "2027-01-31", personal, 1, months, court, other, "2027-02-28", "2027-03-01", null),
            Vector("V9", "2027-07-10", personal, 4, weeks, court, appeal, "2027-08-07", "2027-08-09", "2027-09-10"),
            Vector("V10", "2027-07-14", personal, 14, days, court, appeal, "2027-07-28", "2027-07-28", "2027-08-31"),
            Vector("V11", "2027-08-17", personal, 14, days, court, appeal, "2027-08-31", "2027-08-31", null),
            Vector("V12", "2027-01-06", personal, 14, days, court, appeal, "2027-01-20", "2027-01-20", null),
            Vector("V13", "2026-12-23", personal, 14, days, court, appeal, "2027-01-06", "2027-01-07", "2027-01-20"),
            Vector("V14", "2026-12-11", personal, 14, days, DueAuthority.AUTHORITY, DueRemedy.UNSURE, "2026-12-25", "2026-12-28", null),
            Vector("V15", "2027-03-04", personal, 4, weeks, DueAuthority.AUTHORITY, DueRemedy.UNSURE, "2027-04-01", "2027-04-01", null),
            Vector("V16", "2027-08-01", personal, 14, days, court, appeal, "2027-08-15", "2027-08-16", "2027-08-31"),
            Vector("V17", "2027-06-30", personal, 1, months, court, appeal, "2027-07-30", "2027-07-30", "2027-09-02"),
            Vector("V18", "2027-05-03", personal, 14, days, court, other, "2027-05-17", "2027-05-18", null),
            Vector("V19", "2027-05-13", personal, 14, days, court, other, "2027-05-27", "2027-05-28", null),
            Vector("V20", "2027-10-12", personal, 14, days, court, other, "2027-10-26", "2027-10-27", null),
        )
        for (v in vectors) {
            val r = result(DueInput(d(v.event), v.delivery, v.length, v.unit, v.authority, v.remedy))
            assertEquals(v.name + " Rohende", d(v.raw), r.rawEnd)
            assertEquals(v.name + " empfohlen", d(v.last), r.lastDay)
            assertEquals(v.name + " Alternative", v.later?.let(::d), r.later)
            assertEquals(v.name + " Bedingung nur mit Alternative", r.later != null, r.laterIf != null)
        }
    }

    @Test fun theConditionsNameTheirRule() {
        val s1 = result(DueInput(d("2026-12-21"), DueDelivery.DEPOSITED, 14, DueUnit.DAYS, DueAuthority.COURT_UNSURE, DueRemedy.APPEAL_LIKE))
        assertEquals(DueLaterKind.HEMMUNG, s1.laterKind)
        assertTrue(s1.laterIf!!.startsWith("nur im Zivilprozess"))
        assertTrue(s1.laterIf.contains("§ 222 Abs 2 ZPO"))
        val v3 = result(DueInput(d("2026-12-10"), DueDelivery.PERSONAL, 2, DueUnit.WEEKS, DueAuthority.AUTHORITY, DueRemedy.UNSURE))
        assertEquals(DueLaterKind.AVG_CHRISTMAS_EVE, v3.laterKind)
        assertTrue(v3.laterIf!!.contains("24. Dezember"))
    }

    @Test fun theServiceDays() {
        val cases = listOf(
            Triple("Z1", d("2026-12-11") to DueDelivery.ELECTRONIC, d("2026-12-14")),
            Triple("Z2", d("2026-12-07") to DueDelivery.ELECTRONIC, d("2026-12-09")),
            Triple("Z3", d("2026-12-24") to DueDelivery.ELECTRONIC, d("2026-12-28")),
            Triple("Z4", d("2026-12-19") to DueDelivery.ELECTRONIC, d("2026-12-21")),
            Triple("Z5", d("2027-03-25") to DueDelivery.ELECTRONIC, d("2027-03-26")),
            Triple("Z6", d("2026-12-16") to DueDelivery.PLAIN_MAIL, d("2026-12-19")),
            Triple("Z7", d("2026-12-10") to DueDelivery.PLAIN_MAIL, d("2026-12-14")),
            Triple("Z8", d("2026-12-21") to DueDelivery.PLAIN_MAIL, d("2026-12-24")),
            Triple("Z9", d("2026-12-18") to DueDelivery.PERSONAL, d("2026-12-18")),
            Triple("Z10", d("2026-12-19") to DueDelivery.DEPOSITED, d("2026-12-19")),
        )
        cases.forEach { (name, input, expected) -> assertEquals(name, expected, AustrianDeadlines.servedOn(input.first, input.second)) }
        // Z7 in full: letterbox, letter of Thursday 10.12.2026, authority, two weeks.
        val z7 = result(DueInput(d("2026-12-10"), DueDelivery.PLAIN_MAIL, 2, DueUnit.WEEKS, DueAuthority.AUTHORITY, DueRemedy.UNSURE))
        assertEquals(d("2026-12-14"), z7.served)
        assertEquals(d("2026-12-28"), z7.lastDay)
    }

    @Test fun anElectronicDocumentCountsFromItsArrivalAndTheDeemedDayOnlyWithItsCondition() {
        // § 35 Abs 5 ZustG: opened on the day it arrived, it is served that day; the earliest day is recommended.
        val friday = result(DueInput(d("2026-12-11"), DueDelivery.ELECTRONIC, 14, DueUnit.DAYS, DueAuthority.COURT_UNSURE, DueRemedy.OTHER))
        assertEquals(d("2026-12-11"), friday.served)
        assertEquals(d("2026-12-14"), friday.servedLatest)
        assertEquals(d("2026-12-25"), friday.rawEnd)
        assertEquals(d("2026-12-28"), friday.lastDay)
        assertNull("aus dem 14.12. gerechnet wäre es derselbe Tag", friday.later)

        val monday = result(DueInput(d("2026-12-07"), DueDelivery.ELECTRONIC, 14, DueUnit.DAYS, DueAuthority.COURT_UNSURE, DueRemedy.APPEAL_LIKE))
        assertEquals(d("2026-12-21"), monday.lastDay)
        assertEquals(d("2026-12-23"), monday.later)
        assertEquals(DueLaterKind.OPENED_LATER, monday.laterKind)
        assertTrue(monday.laterIf!!.contains("Mi 09.12.2026"))

        // The suspension wins over the electronic variant (A before C).
        val rekurs = result(DueInput(d("2026-12-18"), DueDelivery.ELECTRONIC, 14, DueUnit.DAYS, DueAuthority.COURT_UNSURE, DueRemedy.APPEAL_LIKE))
        assertEquals(d("2027-01-04"), rekurs.lastDay)
        assertEquals(d("2027-01-15"), rekurs.later)
        assertEquals(DueLaterKind.HEMMUNG, rekurs.laterKind)
    }

    @Test fun anExceptionOrTheNonContentiousProcedureNeverGetsTheSuspension() {
        val base = DueInput(d("2026-12-21"), DueDelivery.DEPOSITED, 14, DueUnit.DAYS, DueAuthority.COURT_CIVIL, DueRemedy.APPEAL_LIKE)
        assertEquals(d("2027-01-18"), result(base).later)
        assertNull(result(base.copy(exception = true)).later)
        assertNull(result(base.copy(authority = DueAuthority.COURT_NONCONTENTIOUS)).later)
        assertNull(result(base.copy(remedy = DueRemedy.OTHER)).later)
        assertEquals(d("2027-01-18"), result(base.copy(remedy = DueRemedy.UNSURE)).later)
    }

    @Test fun theBoundsAreRefused() {
        val day = d("2026-12-18")
        for ((length, unit) in listOf(0 to DueUnit.DAYS, 366 to DueUnit.DAYS, 53 to DueUnit.WEEKS, 25 to DueUnit.MONTHS,
                -1 to DueUnit.DAYS, 0 to DueUnit.MONTHS)) {
            assertTrue("$length $unit", AustrianDeadlines.compute(DueInput(day, DueDelivery.PERSONAL, length, unit)) is DueOutcome.Refused)
        }
        for ((length, unit) in listOf(1 to DueUnit.DAYS, 365 to DueUnit.DAYS, 52 to DueUnit.WEEKS, 24 to DueUnit.MONTHS)) {
            assertTrue("$length $unit", AustrianDeadlines.compute(DueInput(day, DueDelivery.PERSONAL, length, unit)) is DueOutcome.Result)
        }
        assertTrue(AustrianDeadlines.compute(DueInput(d("2100-01-04"), DueDelivery.PERSONAL, 14, DueUnit.DAYS)) is DueOutcome.Refused)
        assertTrue(AustrianDeadlines.compute(DueInput(d("1999-12-01"), DueDelivery.PERSONAL, 14, DueUnit.DAYS)) is DueOutcome.Refused)
        // The end itself would fall into 2100: refused, not guessed.
        assertTrue(AustrianDeadlines.compute(DueInput(d("2099-12-20"), DueDelivery.PERSONAL, 14, DueUnit.DAYS)) is DueOutcome.Refused)
    }

    @Test fun theVorfristIsAWeekBeforeOnAWorkingDay() {
        val today = d("2026-12-18")
        assertEquals(d("2026-12-28"), AustrianDeadlines.vorfrist(d("2027-01-04"), today))
        // 11.01.2027 − 7 = 04.01. (Monday); 13.01. − 7 = 06.01. (holiday) → 05.01.
        assertEquals(d("2027-01-05"), AustrianDeadlines.vorfrist(d("2027-01-13"), today))
        // 09.01.2027 − 7 = Saturday 02.01.; Friday 01.01. is a holiday: Thursday 31.12.2026.
        assertEquals(d("2026-12-31"), AustrianDeadlines.vorfrist(d("2027-01-09"), today))
        assertNull("nicht heute", AustrianDeadlines.vorfrist(d("2026-12-25"), today))
        assertNull(AustrianDeadlines.vorfrist(d("2026-12-22"), today))
    }

    @Test fun everyStepNamesItsSource() {
        val inputs = listOf(
            DueInput(d("2026-12-21"), DueDelivery.DEPOSITED, 14, DueUnit.DAYS, DueAuthority.COURT_UNSURE, DueRemedy.APPEAL_LIKE),
            DueInput(d("2026-12-10"), DueDelivery.PLAIN_MAIL, 2, DueUnit.WEEKS, DueAuthority.AUTHORITY, DueRemedy.UNSURE),
            DueInput(d("2026-12-07"), DueDelivery.ELECTRONIC, 14, DueUnit.DAYS, DueAuthority.UNSURE, DueRemedy.UNSURE),
            DueInput(d("2027-01-31"), DueDelivery.PERSONAL, 1, DueUnit.MONTHS, DueAuthority.COURT_CIVIL, DueRemedy.OTHER),
        )
        for (input in inputs) {
            val r = result(input)
            assertTrue(r.steps.isNotEmpty())
            r.steps.forEach { step ->
                assertTrue("Quelle fehlt: ${step.text}", step.source.contains("§"))
                assertFalse("kein Trennzeichen der Bühne: ${step.text}", step.text.any { it in "|[];" })
            }
            assertTrue(r.steps.any { it.formula })
        }
        val s1 = result(inputs[0])
        assertEquals(listOf(
            "Hinterlegt, abholbereit ab Mo 21.12.2026 – gilt als zugestellt",
            "14 Tage, der Zustelltag zählt nicht",
            "21.12.2026 + 14 Tage = Mo 04.01.2027",
            "Letzter sicherer Tag: Mo 04.01.2027 – kein Feiertag, kein Wochenende",
            "Nur im Zivilprozess ohne Ausnahme, mit Hemmung: Mo 18.01.2027"), s1.steps.map { it.text })
        assertEquals(listOf("§ 17 Abs 3 ZustG", "§ 125 Abs 1 ZPO", "§ 125 Abs 1 ZPO", "§ 126 Abs 2 ZPO", "§ 222 ZPO"),
            s1.steps.map { it.source })
        val v1 = result(DueInput(d("2026-12-18"), DueDelivery.DEPOSITED, 14, DueUnit.DAYS, DueAuthority.COURT_UNSURE, DueRemedy.APPEAL_LIKE))
        assertTrue(v1.steps.any { it.text == "Fr 01.01.2027 ist ein Feiertag (Neujahr) – letzter sicherer Tag: Mo 04.01.2027" })
    }

    @Test fun theInvariantsHoldForEveryDayOf2026To2028() {
        val lengths = listOf(14 to DueUnit.DAYS, 2 to DueUnit.WEEKS, 4 to DueUnit.WEEKS, 1 to DueUnit.MONTHS)
        var count = 0
        var day = d("2026-01-01")
        while (!day.isAfter(d("2028-12-31"))) {
            for (delivery in DueDelivery.entries) for ((length, unit) in lengths) {
                val recommendations = HashSet<LocalDate>()
                for (authority in DueAuthority.entries) for (remedy in DueRemedy.entries) for (exception in listOf(null, true)) {
                    val r = result(DueInput(day, delivery, length, unit, authority, remedy, exception))
                    count++
                    val where = "$day $delivery $length $unit $authority $remedy $exception"
                    assertFalse("empfohlen geschlossen: $where", AustrianHolidays.closedForEnd(r.lastDay, avg = false))
                    assertFalse("empfohlen vor dem Rohende: $where", r.lastDay.isBefore(r.rawEnd))
                    r.later?.let { assertTrue("Alternative nicht später: $where", it.isAfter(r.lastDay)) }
                    if (authority == DueAuthority.COURT_NONCONTENTIOUS || authority == DueAuthority.AUTHORITY || exception == true) {
                        assertTrue("Hemmung ohne Grundlage: $where", r.laterKind != DueLaterKind.HEMMUNG)
                    }
                    if (remedy == DueRemedy.OTHER) assertTrue(where, r.laterKind != DueLaterKind.HEMMUNG)
                    if (authority == DueAuthority.COURT_CIVIL || authority == DueAuthority.COURT_NONCONTENTIOUS ||
                        authority == DueAuthority.COURT_UNSURE) assertTrue(where, r.laterKind != DueLaterKind.AVG_CHRISTMAS_EVE)
                    if (delivery != DueDelivery.ELECTRONIC) assertTrue(where, r.laterKind != DueLaterKind.OPENED_LATER)
                    recommendations += r.lastDay
                }
                // The recommendation does not depend on the kind of procedure: it is the minimum over all of them.
                assertEquals("$day $delivery $length $unit", 1, recommendations.size)
                val serviceDays = listOfNotNull(AustrianDeadlines.earliestServed(day, delivery),
                    AustrianDeadlines.servedOn(day, delivery).takeIf { delivery == DueDelivery.ELECTRONIC })
                val options = serviceDays.flatMap { served ->
                    val raw = AustrianDeadlines.rawEnd(served, length, unit)
                    listOf(AustrianHolidays.nextOpen(raw, avg = false), AustrianHolidays.nextOpen(raw, avg = true),
                        AustrianHolidays.nextOpen(AustrianDeadlines.suspendedEnd(served, raw), avg = false))
                }
                assertEquals("Minimum $day $delivery $length $unit", options.min(), recommendations.single())
            }
            day = day.plusDays(1)
        }
        assertEquals(1096 * 4 * 4 * 5 * 3 * 2, count)
    }
}
