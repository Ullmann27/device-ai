package at.heinz.deviceai.duewatch

import at.heinz.deviceai.duewatch.SpokenDates.Lean
import at.heinz.deviceai.duewatch.SpokenDates.Read
import at.heinz.deviceai.duewatch.law.DueUnit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalTime

/** The days of § 12.3 of the specification, read on Friday 18.12.2026. */
class SpokenDatesTest {
    private val today = LocalDate.parse("2026-12-18")

    private fun d(text: String): LocalDate = LocalDate.parse(text)
    private fun day(text: String, lean: Lean): LocalDate? = (SpokenDates.read(text, today, lean) as? Read.Day)?.date

    @Test fun relativeDays() {
        for (lean in Lean.entries) assertEquals(today, day("heute", lean))
        assertEquals(d("2026-12-17"), day("gestern", Lean.PAST))
        assertEquals(d("2026-12-16"), day("vorgestern", Lean.PAST))
        assertEquals(d("2026-12-19"), day("morgen", Lean.FUTURE))
        assertEquals(d("2026-12-20"), day("übermorgen", Lean.FUTURE))
        assertEquals(d("2026-12-20"), day("uebermorgen", Lean.FUTURE))
        assertEquals("jeden Morgen ist kein Tag", Read.None, SpokenDates.read("jeden Morgen", today, Lean.FUTURE))
    }

    @Test fun weekdays() {
        assertEquals(d("2026-12-21"), day("am Montag", Lean.FUTURE))
        assertEquals(d("2026-12-14"), day("am Montag", Lean.PAST))
        assertEquals(d("2026-12-11"), day("letzten Freitag", Lean.PAST))
        assertEquals(d("2026-12-11"), day("am vergangenen Freitag", Lean.PAST))
        val ask = SpokenDates.read("am Freitag", today, Lean.PAST)
        assertTrue(ask is Read.Ask)
        assertEquals("Heute oder letzten Freitag?", (ask as Read.Ask).question)
        assertEquals(listOf(today, d("2026-12-11")), ask.options)
        assertEquals(d("2026-12-25"), day("am Freitag", Lean.FUTURE))
        assertEquals("Weihnachten", SpokenDates.holiday(d("2026-12-25")))
        assertEquals(d("2026-12-21"), day("nächsten Montag", Lean.FUTURE))
        assertEquals(d("2026-12-21"), day("naechsten Montag", Lean.FUTURE))
        assertEquals(d("2026-12-25"), day("bis Freitag", Lean.FUTURE))
        // The yellow slip: „abholbereit ab Montag“ is the coming Monday (the pick-up period may begin in the next days).
        assertEquals(d("2026-12-21"), day("abholbereit ab Montag", Lean.PAST))
        assertEquals(today, day("abholbereit ab Freitag", Lean.PAST))
        assertEquals(d("2026-12-14"), day("seit Montag", Lean.PAST))
    }

    @Test fun calendarDates() {
        assertEquals(d("2026-12-18"), day("am achtzehnten Dezember", Lean.PAST))
        assertEquals(d("2027-01-04"), day("am 4. Jänner", Lean.FUTURE))
        assertEquals(d("2027-01-04"), day("am vierten Jänner", Lean.FUTURE))
        assertEquals(d("2027-01-04"), day("am vierten Jaenner", Lean.FUTURE))
        assertEquals(d("2027-01-04"), day("am 4. Januar", Lean.FUTURE))
        assertEquals(d("2026-12-28"), day("am 28. Dezember", Lean.PAST))
        assertEquals(d("2025-12-28"), day("am 28. Dezember 2025", Lean.PAST))
        for (lean in Lean.entries) for (text in listOf("18.12.", "18. 12.", "18.12.26", "18.12.2026", "2026-12-18")) {
            assertEquals("$text $lean", today, day(text, lean))
        }
        assertEquals(d("2027-03-03"), day("am 3. März", Lean.FUTURE))
        assertEquals(d("2027-03-03"), day("am 3. Maerz", Lean.FUTURE))
        assertEquals(d("2027-02-01"), day("am ersten Feber", Lean.FUTURE))
    }

    @Test fun spans() {
        assertEquals(d("2027-01-01"), day("in zwei Wochen", Lean.FUTURE))
        assertEquals("Neujahr", SpokenDates.holiday(d("2027-01-01")))
        assertEquals(d("2026-12-21"), day("in 3 Tagen", Lean.FUTURE))
        assertEquals(d("2026-12-25"), day("in einer Woche", Lean.FUTURE))
        assertEquals(d("2027-01-18"), day("in einem Monat", Lean.FUTURE))
        assertEquals(d("2027-01-31"), day("Ende Jänner", Lean.FUTURE))
        assertEquals(Read.Ask(SpokenDates.ASK_DAY), SpokenDates.read("nächste Woche", today, Lean.FUTURE))
        assertEquals(Read.Ask(SpokenDates.ASK_DAY), SpokenDates.read("Anfang Jänner", today, Lean.FUTURE))
    }

    @Test fun anImpossibleDateIsNoDay() {
        for (lean in Lean.entries) {
            assertEquals(Read.None, SpokenDates.read("am 31. Februar", today, lean))
            assertEquals(Read.None, SpokenDates.read("am 31.02.", today, lean))
        }
        assertEquals(31 to "Februar", SpokenDates.impossible("am 31. Februar"))
        assertEquals(31 to "April", SpokenDates.impossible("am einunddreißigsten April"))
        assertNull(SpokenDates.impossible("am 30. April"))
    }

    @Test fun clockTimes() {
        fun at(text: String): LocalTime? = (SpokenDates.read(text, today, Lean.FUTURE) as? Read.Day)?.time
        assertEquals(LocalTime.of(9, 0), at("morgen um neun"))
        assertEquals(LocalTime.of(15, 0), at("morgen um drei"))
        assertEquals(LocalTime.of(7, 30), at("morgen um halb acht"))
        assertEquals(LocalTime.of(21, 0), at("morgen um 21 Uhr"))
        assertEquals(LocalTime.of(19, 0), at("morgen um 7 Uhr abends"))
        assertEquals(LocalTime.of(9, 0), at("morgen um 9 an den Anruf"))
        assertEquals(LocalTime.of(9, 0), at("morgen um neun Uhr an den Anruf"))
        assertEquals(LocalTime.of(6, 0), at("morgen früh um 6"))
        assertEquals(LocalTime.of(15, 15), at("morgen um viertel nach drei"))
        assertEquals(LocalTime.of(9, 30), at("morgen um 9:30"))
        assertEquals(Read.Ask(SpokenDates.ASK_TIME), SpokenDates.read("heute Abend", today, Lean.FUTURE))
        assertEquals(Read.Ask(SpokenDates.ASK_TIME), SpokenDates.read("morgen früh", today, Lean.FUTURE))
        // Only a time: today, the lane checks whether it is still ahead.
        assertEquals(Read.Day(today, LocalTime.of(15, 0)), SpokenDates.read("um drei", today, Lean.FUTURE))
        // A past day has no time.
        assertEquals(Read.Day(today), SpokenDates.read("heute um neun", today, Lean.PAST))
    }

    @Test fun ordinalsOneToThirtyOneWithEveryEnding() {
        val words = listOf("erste", "zweite", "dritte", "vierte", "fünfte", "sechste", "siebte", "achte", "neunte", "zehnte",
            "elfte", "zwölfte", "dreizehnte", "vierzehnte", "fünfzehnte", "sechzehnte", "siebzehnte", "achtzehnte",
            "neunzehnte", "zwanzigste", "einundzwanzigste", "zweiundzwanzigste", "dreiundzwanzigste", "vierundzwanzigste",
            "fünfundzwanzigste", "sechsundzwanzigste", "siebenundzwanzigste", "achtundzwanzigste", "neunundzwanzigste",
            "dreißigste", "einunddreißigste")
        words.forEachIndexed { index, word ->
            for (ending in listOf("", "n", "r", "s", "m")) assertEquals(word + ending, index + 1, SpokenDates.ordinal(word + ending))
        }
        assertEquals(7, SpokenDates.ordinal("siebente"))
        assertEquals(30, SpokenDates.ordinal("dreissigsten"))
        for (word in listOf("nächste", "letzte", "beste", "hundertste", "zweiunddreißigste", "Montag", "ein")) {
            assertNull(word, SpokenDates.ordinal(word))
        }
    }

    @Test fun lengthsNeedAUnit() {
        assertEquals(14 to DueUnit.DAYS, SpokenDates.length("vierzehn Tage"))
        assertEquals(14 to DueUnit.DAYS, SpokenDates.length("Rekurs, 14 Tage"))
        assertEquals(2 to DueUnit.WEEKS, SpokenDates.length("binnen zwei Wochen"))
        assertEquals(4 to DueUnit.WEEKS, SpokenDates.length("innerhalb von 4 Wochen"))
        assertEquals(1 to DueUnit.MONTHS, SpokenDates.length("einen Monat"))
        assertEquals(1 to DueUnit.WEEKS, SpokenDates.length("eine Woche"))
        assertEquals(6 to DueUnit.WEEKS, SpokenDates.length("sechs Wochen"))
        assertEquals(3 to DueUnit.MONTHS, SpokenDates.length("drei Monate"))
        assertNull(SpokenDates.length("vierzehn"))
        assertNull(SpokenDates.length("nächste Woche"))
    }

    @Test fun spokenAndShortForms() {
        assertEquals("Montag, 4. Jänner", SpokenDates.spoken(d("2027-01-04"), today))
        assertEquals("Montag, der 4. Jänner", SpokenDates.spoken(d("2027-01-04"), today, article = true))
        assertEquals("Sonntag, 28. Dezember 2025", SpokenDates.spoken(d("2025-12-28"), today))
        assertEquals("Mo 04.01.2027", SpokenDates.short(d("2027-01-04")))
        assertEquals("04.01.", SpokenDates.dotted(d("2027-01-04")))
        assertEquals("in 17 Tagen", SpokenDates.distance(d("2027-01-04"), today))
        assertEquals("übermorgen", SpokenDates.distance(d("2026-12-20"), today))
    }
}
