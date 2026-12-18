package at.heinz.deviceai.phone

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** All numbers here are invented (ranges that no subscriber holds are not guaranteed; none is a real person's). */
class PhoneNumberTest {
    private fun valid(raw: String): PhoneNumber =
        (PhoneNumbers.parse(raw) as? PhoneNumberResult.Valid ?: error("refused: " + PhoneNumbers.parse(raw))).number

    private fun problem(raw: String): PhoneNumberProblem =
        (PhoneNumbers.parse(raw) as? PhoneNumberResult.Refused ?: error("accepted: $raw")).problem

    @Test fun internationalSpellingsEndAsPlusAndDigitsOnly() {
        for (raw in listOf("+43 660 1234567", "+436601234567", "0043 660 1234567", "+43 (0) 660 1234567",
            "+43(0)660/123 45 67", " +43-660-123-45-67 ", "+43\u00a0660\u202f1234567", "0043 (0) 660 1234567")) {
            val number = valid(raw)
            assertEquals(raw, "+436601234567", number.dial)
            assertEquals(raw, PhoneNumberKind.INTERNATIONAL, number.kind)
            assertTrue(raw, number.direct)
            assertFalse(raw, number.premium)
        }
    }

    @Test fun nationalAndLocalNumbersStayAsWritten() {
        valid("0660 1234567").let {
            assertEquals("06601234567", it.dial)
            assertEquals(PhoneNumberKind.NATIONAL, it.kind)
            assertTrue(it.direct)
        }
        valid("(0660) 123 45 67").let { assertEquals("06601234567", it.dial) }
        valid("123 45 67").let {
            assertEquals("1234567", it.dial)
            assertEquals(PhoneNumberKind.LOCAL, it.kind)
            assertTrue(it.direct)
        }
    }

    @Test fun shortNumbersAreNeverDirect() {
        for (raw in listOf("112", "133", "144", "1450", "116 117", "012345")) {
            val number = valid(raw)
            assertEquals(raw, PhoneNumberKind.SHORT, number.kind)
            assertFalse(raw, number.direct)
        }
        // Six digits is still short, seven is not.
        assertEquals(PhoneNumberKind.SHORT, valid("123456").kind)
        assertEquals(PhoneNumberKind.LOCAL, valid("1234567").kind)
    }

    @Test fun premiumRangesOfTheAustrianRegulatorAreMarkedAndNeverDirect() {
        for (raw in listOf("0900 123456", "0901 123456", "0930 123456", "0931 123456", "0939 123456",
            "+43 900 123456", "0043 930 123456", "+43 (0) 939 123456", "118 899")) {
            val number = valid(raw)
            assertTrue(raw, number.premium)
            assertFalse(raw, number.direct)
        }
        // Neighbouring ranges are not premium: 0800 (free), 0810/0820 (capped), a mobile range that starts alike.
        for (raw in listOf("0800 123456", "0810 123456", "0820 123456", "0699 12345678", "+43 699 12345678", "0902 123456"))
            assertFalse(raw, valid(raw).premium)
        // 118 only as a short number: a long national number that merely contains 118 is ordinary.
        assertFalse(valid("0118 1234567").premium)
        assertFalse(valid("1181234567").premium)
    }

    @Test fun serviceCodesAndPostDialMarksAreRefused() {
        for (raw in listOf("*#06#", "**21*06601234567#", "#31#06601234567", "*100#", "0660 1234567#", "+43660*1234567"))
            assertEquals(raw, PhoneNumberProblem.SERVICE_CODE, problem(raw))
        for (raw in listOf("0660 1234567,123", "0660 1234567;9", ",0660 1234567"))
            assertEquals(raw, PhoneNumberProblem.POST_DIAL, problem(raw))
        // p and w are letters like any other.
        assertEquals(PhoneNumberProblem.NOT_A_NUMBER, problem("06601234567p123"))
        assertEquals(PhoneNumberProblem.NOT_A_NUMBER, problem("06601234567w1"))
    }

    @Test fun lettersForeignDigitsAndControlCharactersAreRefused() {
        for (raw in listOf("0800 BLUMEN", "anna", "tel:06601234567", "0660 1234567 oder 112", "0660\n1234567",
            "0660\u00001234567", "\u0660\u0661\u0662\u0663\u0664\u0665\u0666", "\uff10\uff16\uff16\uff10 1234567",
            "\uff0b436601234567", "0660\u202e1234567", "06601234567\u200b", "06601234567'--", "0660&1234567",
            "0660=1234567", "0660%2B1234567", "0660?x=1"))
            assertEquals(raw, PhoneNumberProblem.NOT_A_NUMBER, problem(raw))
    }

    @Test fun thePlusSignCountsOnlyOnceAndOnlyInFront() {
        for (raw in listOf("++436601234567", "+43+6601234567", "0660+1234567", "436601234567+", "(+43) 660 +1"))
            assertEquals(raw, PhoneNumberProblem.PLUS_MISPLACED, problem(raw))
        // A plus behind an opening bracket is still in front of every digit.
        assertEquals("+436601234567", valid("(+43) 660 1234567").dial)
    }

    @Test fun lengthLimitsAreEnforcedOnBothSides() {
        assertEquals(PhoneNumberProblem.EMPTY, problem(""))
        assertEquals(PhoneNumberProblem.EMPTY, problem("   \u00a0 "))
        assertEquals(PhoneNumberProblem.INCOMPLETE, problem("12"))
        assertEquals(PhoneNumberProblem.INCOMPLETE, problem("()-/."))
        assertEquals(PhoneNumberProblem.INCOMPLETE, problem("+43 660"))
        assertEquals(PhoneNumberProblem.INCOMPLETE, problem("+123456"))
        assertEquals("+1234567", valid("+1234567").dial)
        assertEquals(15, valid("+123456789012345").digits)
        assertEquals(PhoneNumberProblem.TOO_MANY_DIGITS, problem("+1234567890123456"))
        assertEquals(15, valid("012345678901234").digits)
        assertEquals(PhoneNumberProblem.TOO_MANY_DIGITS, problem("0123456789012345"))
        assertEquals(PhoneNumberProblem.TOO_LONG, problem("0".repeat(PhoneNumbers.MAX_RAW + 1)))
        assertEquals(PhoneNumberProblem.TOO_LONG, problem(" ".repeat(100_000)))
        // Exactly at the raw limit the text is still read (and then judged by its digits).
        assertEquals(PhoneNumberProblem.TOO_MANY_DIGITS, problem("1".repeat(PhoneNumbers.MAX_RAW)))
    }

    @Test fun anInternationalPrefixNeedsARealCountryCode() {
        for (raw in listOf("+", "00", "+0 660 1234567", "000 660 1234567", "0000", "+ ( ) -"))
            assertEquals(raw, PhoneNumberProblem.COUNTRY_CODE, problem(raw))
    }

    @Test fun theTrunkDigitForReadersIsDroppedOnlyOnceAndOnlyAfterAnInternationalPrefix() {
        // Without an international prefix the bracketed zero is an ordinary digit.
        assertEquals("06601234567", valid("(0) 660 1234567").dial)
        // Written twice it is no longer the readers' notation: both zeros are digits.
        assertEquals("+4306600123456", valid("+43 (0) 660 (0) 123456").dial)
        // Only directly behind the country code: a bracketed zero further back is a digit of the number.
        assertEquals("+4366001234567", valid("+43 660 (0) 1234567").dial)
        assertEquals("+4366001234567", valid("0043 660 (0) 1234567").dial)
        assertEquals("+436601234567", valid("+43-(0)660 1234567").dial)
        assertEquals("+16505550100", valid("+1 (0) 650 555 0100").dial)
    }

    @Test fun equalityAndTextNeverExposeTheNumber() {
        val one = valid("+43 660 1234567")
        val other = valid("0043 (0) 660 123 45 67")
        assertEquals(one, other)
        assertEquals(one.hashCode(), other.hashCode())
        assertFalse(one.toString().contains("660"))
        assertFalse(PhoneNumbers.parse("+43 660 1234567").toString().contains("1234567"))
        for (problem in PhoneNumberProblem.entries) assertTrue(problem.name, problem.sentence.endsWith("."))
    }
}
