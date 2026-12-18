package at.heinz.deviceai.duewatch.law

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

/** Holidays after § 1 Abs 1 Feiertagsruhegesetz (RIS NOR40213432), Karfreitag and 24. Dezember after § 126 ZPO / § 33 AVG. */
class AustrianHolidaysTest {

    private fun d(text: String): LocalDate = LocalDate.parse(text)

    @Test fun easterSundaysFollowTheGregorianComputus() {
        assertEquals(d("2026-04-05"), AustrianHolidays.easterSunday(2026))
        assertEquals(d("2027-03-28"), AustrianHolidays.easterSunday(2027))
        assertEquals(d("2028-04-16"), AustrianHolidays.easterSunday(2028))
        assertEquals(d("2029-04-01"), AustrianHolidays.easterSunday(2029))
        assertEquals(d("2030-04-21"), AustrianHolidays.easterSunday(2030))
        // Edge years of the computus: the earliest (22.03. never in range) and a late one.
        assertEquals(d("2008-03-23"), AustrianHolidays.easterSunday(2008))
        assertEquals(d("2038-04-25"), AustrianHolidays.easterSunday(2038))
    }

    @Test fun goodFridayIsTwoDaysBeforeEaster() {
        assertTrue(AustrianHolidays.isGoodFriday(d("2026-04-03")))
        assertTrue(AustrianHolidays.isGoodFriday(d("2027-03-26")))
        assertFalse(AustrianHolidays.isGoodFriday(d("2026-04-10")))
    }

    @Test fun theMoveableFeastsOf2026And2027() {
        assertEquals("Ostermontag", AustrianHolidays.holidayName(d("2026-04-06")))
        assertEquals("Christi Himmelfahrt", AustrianHolidays.holidayName(d("2026-05-14")))
        assertEquals("Pfingstmontag", AustrianHolidays.holidayName(d("2026-05-25")))
        assertEquals("Fronleichnam", AustrianHolidays.holidayName(d("2026-06-04")))
        assertEquals("Ostermontag", AustrianHolidays.holidayName(d("2027-03-29")))
        assertEquals("Christi Himmelfahrt", AustrianHolidays.holidayName(d("2027-05-06")))
        assertEquals("Pfingstmontag", AustrianHolidays.holidayName(d("2027-05-17")))
        assertEquals("Fronleichnam", AustrianHolidays.holidayName(d("2027-05-27")))
    }

    @Test fun theNineFixedDaysCarryTheNamesOfTheLaw() {
        val fixed = mapOf("01-01" to "Neujahr", "01-06" to "Heilige Drei Könige", "05-01" to "Staatsfeiertag",
            "08-15" to "Mariä Himmelfahrt", "10-26" to "Nationalfeiertag", "11-01" to "Allerheiligen",
            "12-08" to "Mariä Empfängnis", "12-25" to "Weihnachten", "12-26" to "Stephanstag")
        for (year in listOf(2026, 2027, 2030)) {
            fixed.forEach { (day, name) -> assertEquals("$year-$day", name, AustrianHolidays.holidayName(d("$year-$day"))) }
        }
        assertNull("24.12. ist kein Feiertag", AustrianHolidays.holidayName(d("2026-12-24")))
        assertNull("31.12. ist kein Feiertag", AustrianHolidays.holidayName(d("2026-12-31")))
        assertNull("Karfreitag ist kein allgemeiner Feiertag", AustrianHolidays.holidayName(d("2026-04-03")))
        val all2026 = generateSequence(d("2026-01-01")) { it.plusDays(1) }.takeWhile { it.year == 2026 }
            .count { AustrianHolidays.holidayName(it) != null }
        assertEquals(13, all2026)
    }

    @Test fun goodFridayIsNoHolidayButAnEndMovesOverIt() {
        val goodFriday = d("2027-03-26")
        assertNull(AustrianHolidays.holidayName(goodFriday))
        assertTrue(AustrianHolidays.closedForEnd(goodFriday, avg = false))
        assertTrue(AustrianHolidays.closedForEnd(goodFriday, avg = true))
        assertTrue("Karfreitag ist für die Zustellung ein Werktag", AustrianHolidays.isWerktag(goodFriday, saturdayCounts = false))
    }

    @Test fun christmasEveIsClosedOnlyUnderTheAvg() {
        val eve = d("2026-12-24")
        assertFalse(AustrianHolidays.closedForEnd(eve, avg = false))
        assertTrue(AustrianHolidays.closedForEnd(eve, avg = true))
        assertTrue(AustrianHolidays.isWerktag(eve, saturdayCounts = false))
    }

    @Test fun weekendsHolidaysAndWerktage() {
        val saturday = d("2026-12-19")
        val sunday = d("2026-12-20")
        assertTrue(AustrianHolidays.closedForEnd(saturday, avg = false))
        assertTrue(AustrianHolidays.closedForEnd(sunday, avg = false))
        assertTrue(AustrianHolidays.isWerktag(saturday, saturdayCounts = true))
        assertFalse(AustrianHolidays.isWerktag(saturday, saturdayCounts = false))
        assertFalse(AustrianHolidays.isWerktag(sunday, saturdayCounts = true))
        assertFalse(AustrianHolidays.isWerktag(d("2026-12-08"), saturdayCounts = true))
        assertTrue(AustrianHolidays.isWerktag(d("2026-12-21"), saturdayCounts = false))
        assertFalse(AustrianHolidays.closedForEnd(d("2026-12-21"), avg = true))
        assertEquals(d("2027-01-04"), AustrianHolidays.nextOpen(d("2027-01-01"), avg = false))
        assertEquals(d("2026-12-28"), AustrianHolidays.nextOpen(d("2026-12-24"), avg = true))
        assertEquals(d("2026-12-24"), AustrianHolidays.nextOpen(d("2026-12-24"), avg = false))
    }

    @Test fun yearsOutsideTheRangeAreRefusedNotGuessed() {
        for (day in listOf(d("1999-12-31"), d("2100-01-01"))) {
            assertTrue(runCatching { AustrianHolidays.holidayName(day) }.isFailure)
            assertTrue(runCatching { AustrianHolidays.closedForEnd(day, avg = false) }.isFailure)
            assertFalse(AustrianHolidays.inRange(day))
        }
        assertTrue(runCatching { AustrianHolidays.easterSunday(1999) }.isFailure)
        assertTrue(runCatching { AustrianHolidays.easterSunday(2100) }.isFailure)
        assertTrue(AustrianHolidays.inRange(d("2000-01-01")) && AustrianHolidays.inRange(d("2099-12-31")))
    }
}
