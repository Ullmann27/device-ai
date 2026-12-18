package at.heinz.deviceai.legal.casefile

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

/** Every text in here is invented for the test; no real person, court file or sum is meant. */
class CaseFiguresTest {
    private fun dates(text: String) = CaseFigures.dates(text).map { it.date }
    private fun cents(text: String) = CaseFigures.amounts(text).map { it.cents }

    @Test fun readsTheWrittenFormsThatCarryAFullYear() {
        assertEquals(listOf(LocalDate.of(2025, 2, 3)), dates("Die Übergabe fand am 3.2.2025 statt."))
        assertEquals(listOf(LocalDate.of(2025, 2, 3)), dates("am 03.02.2025"))
        assertEquals(listOf(LocalDate.of(2025, 2, 3)), dates("am 3. 2. 2025"))
        assertEquals(listOf(LocalDate.of(2025, 2, 3)), dates("am 3. Februar 2025"))
        assertEquals(listOf(LocalDate.of(2025, 2, 3)), dates("am 3. Feber 2025"))
        assertEquals(listOf(LocalDate.of(2025, 1, 7)), dates("am 7. Jänner 2025"))
        assertEquals(listOf(LocalDate.of(2025, 1, 7)), dates("am 7. januar 2025"))
        assertEquals(listOf(LocalDate.of(2025, 3, 31)), dates("am 31.\u00A0März 2025"))
        assertEquals(listOf(LocalDate.of(2025, 2, 3)), dates("Stand 2025-02-03, geprüft"))
    }

    @Test fun keepsReadingOrderAndPlaces() {
        val text = "Vertrag vom 1. März 2025, Übergabe am 10.03.2025, Mahnung am 2025-04-02."
        val hits = CaseFigures.dates(text)
        assertEquals(listOf(LocalDate.of(2025, 3, 1), LocalDate.of(2025, 3, 10), LocalDate.of(2025, 4, 2)), hits.map { it.date })
        assertEquals("1. März 2025", text.substring(hits[0].start, hits[0].end))
        assertEquals("10.03.2025", text.substring(hits[1].start, hits[1].end))
        assertEquals("2025-04-02", text.substring(hits[2].start, hits[2].end))
    }

    @Test fun neverGuessesADate() {
        assertEquals("a day that does not exist", emptyList<LocalDate>(), dates("am 31.02.2025"))
        assertEquals("no leap day in 2025", emptyList<LocalDate>(), dates("am 29.02.2025"))
        assertEquals(listOf(LocalDate.of(2024, 2, 29)), dates("am 29.02.2024"))
        assertEquals("two-digit year is ambiguous", emptyList<LocalDate>(), dates("am 3.2.25 übergeben"))
        assertEquals("no year", emptyList<LocalDate>(), dates("Anfang Februar, am 3. Februar"))
        assertEquals("month 13", emptyList<LocalDate>(), dates("am 03.13.2025"))
        assertEquals("day 0", emptyList<LocalDate>(), dates("am 00.01.2025"))
        assertEquals("year outside the range", emptyList<LocalDate>(), dates("am 01.01.1899 und am 01.01.2101"))
        assertEquals("part of a longer number", emptyList<LocalDate>(), dates("Nummer 1.03.02.2025 und 03.02.20251"))
        assertEquals("ISO form inside a longer token", emptyList<LocalDate>(), dates("Kennung 2025-02-03-7 und 12025-02-03"))
        assertEquals("an unknown month name", emptyList<LocalDate>(), dates("am 3. Erfundember 2025"))
    }

    @Test fun readsEuroAmountsThatNameTheCurrency() {
        assertEquals(listOf(450_000L), cents("Kaufpreis EUR 4.500,00"))
        assertEquals(listOf(450_000L), cents("Kaufpreis von 4.500,– Euro"))
        assertEquals(listOf(450_000L), cents("Kaufpreis von 4.500,-- EUR"))
        assertEquals(listOf(450_000L), cents("€ 4500"))
        assertEquals(listOf(450_050L), cents("4500,50 €"))
        assertEquals(listOf(123_456_789L), cents("EUR 1.234.567,89"))
        assertEquals(listOf(99L), cents("EUR 0,99"))
        assertEquals("one sum named twice is one sum", listOf(450_000L), cents("EUR 4.500,00 Euro"))
        assertEquals(listOf(450_000L, 120_000L), cents("EUR 4.500,00 zuzüglich 1.200 Euro Spesen"))
    }

    @Test fun neverGuessesAnAmount() {
        assertEquals("no currency", emptyList<Long>(), cents("Kaufpreis 4.500,00"))
        assertEquals("another currency", emptyList<Long>(), cents("USD 4.500,00 und 300 CHF"))
        assertEquals("broken grouping", emptyList<Long>(), cents("EUR 4.5000"))
        assertEquals("three decimals", emptyList<Long>(), cents("EUR 4,500"))
        assertEquals("a word that only starts like the currency", emptyList<Long>(), cents("4500 Europaletten und 12 Eurocent"))
        assertEquals("currency glued to a word", emptyList<Long>(), cents("NEUR 500"))
        assertEquals("a date is not an amount", emptyList<Long>(), cents("am 03.02.2025"))
    }

    @Test fun refusesOversizedTextAndBoundsTheHits() {
        val long = "am 03.02.2025 EUR 5,00 " + "x".repeat(CaseFigures.MAX_TEXT)
        assertTrue(CaseFigures.dates(long).isEmpty())
        assertTrue(CaseFigures.amounts(long).isEmpty())
        val many = (1..28).joinToString(" ") { "am %02d.01.2025 EUR %d,00".format(it, it) }
        assertTrue(many.length <= CaseFigures.MAX_TEXT)
        assertEquals(CaseFigures.MAX_HITS, CaseFigures.dates(many).size)
        assertEquals(CaseFigures.MAX_HITS, CaseFigures.amounts(many).size)
    }

    @Test fun survivesHostileInput() {
        // Long runs that invite backtracking, control characters, lone surrogates: bounded work, no exception.
        val hostile = listOf("1.".repeat(1_900), "9".repeat(3_900), "EUR " + "1.234".repeat(700), "\u0000\uD800 03.02.2025 \uDC00",
            "€".repeat(3_000), "3. ".repeat(1_300), "2025-".repeat(790))
        hostile.forEach { text ->
            assertTrue(text.length <= CaseFigures.MAX_TEXT)
            CaseFigures.dates(text)
            CaseFigures.amounts(text)
        }
        assertEquals(listOf(LocalDate.of(2025, 2, 3)), dates("\u0000\uD800 03.02.2025 \uDC00"))
    }

    @Test fun writesFiguresInOneForm() {
        assertEquals("03.02.2025", CaseFigures.written(LocalDate.of(2025, 2, 3)))
        assertEquals("4.500,00 EUR", CaseFigures.written(450_000L))
        assertEquals("0,99 EUR", CaseFigures.written(99L))
        assertEquals("1.234.567,89 EUR", CaseFigures.written(123_456_789L))
        assertEquals("999,05 EUR", CaseFigures.written(99_905L))
    }
}
