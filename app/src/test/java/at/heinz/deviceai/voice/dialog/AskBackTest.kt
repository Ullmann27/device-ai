package at.heinz.deviceai.voice.dialog

import at.heinz.deviceai.voice.dialog.AskBack.Decision
import at.heinz.deviceai.voice.dialog.AskBack.Effect
import at.heinz.deviceai.voice.dialog.AskBack.Input
import at.heinz.deviceai.voice.dialog.AskBack.Kind
import at.heinz.deviceai.voice.dialog.AskBack.Policy
import at.heinz.deviceai.voice.dialog.AskBack.StandDownReason
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class AskBackTest {
    private fun input(text: String = "Ruf Peter an", heard: Boolean = true, confidence: Float? = 0.9f,
                      unfinished: Boolean = false, missing: List<String> = emptyList(), effect: Effect = Effect.NONE,
                      asks: Int = 0, confirmed: Boolean = false) =
        Input(text, heard, confidence, unfinished, missing, effect, asks, confirmed)

    @Test fun whenNobodySpokeItStaysQuiet() {
        assertEquals(Decision.StayQuiet, AskBack.decide(input(text = "", heard = false)))
        assertEquals(Decision.StayQuiet, AskBack.decide(input(text = " \n\t ", heard = false, asks = 5)))
        // Words without the speech flag are still words.
        assertEquals(Decision.Proceed, AskBack.decide(input(text = "Hallo", heard = false)))
    }

    @Test fun speechWithoutUsableWordsIsSaidAgainAndAfterTwoQuestionsLetGo() {
        assertEquals(Decision.Ask(Kind.REPEAT), AskBack.decide(input(text = "")))
        assertEquals(Decision.Ask(Kind.REPEAT), AskBack.decide(input(text = "  ", asks = 1)))
        assertEquals(Decision.StandDown(StandDownReason.NOT_UNDERSTOOD), AskBack.decide(input(text = "", asks = 2)))
        assertEquals(Decision.StandDown(StandDownReason.NOT_UNDERSTOOD),
            AskBack.decide(input(text = "", asks = Int.MAX_VALUE, effect = Effect.OUTWARD)))
    }

    @Test fun lowConfidenceAsksToRepeatExactlyBelowTheThreshold() {
        assertEquals(Decision.Ask(Kind.REPEAT), AskBack.decide(input(confidence = 0.44f)))
        assertEquals(Decision.Ask(Kind.REPEAT), AskBack.decide(input(confidence = 0f)))
        assertEquals(Decision.Proceed, AskBack.decide(input(confidence = 0.45f)))
        // An unknown confidence is not a low one: plain talk goes ahead.
        assertEquals(Decision.Proceed, AskBack.decide(input(confidence = null)))
    }

    @Test fun brokenConfidenceValuesCountAsUnknownNeverAsSure() {
        for (broken in listOf(Float.NaN, -0.1f, 1.01f, Float.POSITIVE_INFINITY, Float.NEGATIVE_INFINITY, Float.MAX_VALUE)) {
            assertEquals("talk $broken", Decision.Proceed, AskBack.decide(input(confidence = broken)))
            val outward = AskBack.decide(input(confidence = broken, effect = Effect.OUTWARD))
            assertEquals("outward $broken", Decision.Ask(Kind.CONFIRM_HEARD, "Ruf Peter an"), outward)
        }
    }

    @Test fun anUnfinishedSentenceIsCheckedAndAMissingDetailIsAskedFor() {
        assertEquals(Decision.Ask(Kind.CHECK_FINISHED), AskBack.decide(input(text = "Schreib Peter dass", unfinished = true)))
        assertEquals(Decision.Ask(Kind.MISSING, "den Empfänger"),
            AskBack.decide(input(missing = listOf("den Empfänger", "die Uhrzeit"))))
        // Order: not understood before unfinished before missing before the read-back.
        assertEquals(Decision.Ask(Kind.REPEAT),
            AskBack.decide(input(confidence = 0.1f, unfinished = true, missing = listOf("x"), effect = Effect.OUTWARD)))
        assertEquals(Decision.Ask(Kind.CHECK_FINISHED),
            AskBack.decide(input(unfinished = true, missing = listOf("x"), effect = Effect.OUTWARD, confidence = null)))
        assertEquals(Decision.Ask(Kind.MISSING, "x"),
            AskBack.decide(input(missing = listOf("x"), effect = Effect.OUTWARD, confidence = null)))
    }

    @Test fun anOutwardEffectIsNeverGuessed() {
        // Unknown or middling confidence: read back what was understood.
        assertEquals(Decision.Ask(Kind.CONFIRM_HEARD, "Ruf Peter an"), AskBack.decide(input(effect = Effect.OUTWARD, confidence = null)))
        assertEquals(Decision.Ask(Kind.CONFIRM_HEARD, "Ruf Peter an"), AskBack.decide(input(effect = Effect.OUTWARD, confidence = 0.79f)))
        assertEquals(Decision.Proceed, AskBack.decide(input(effect = Effect.OUTWARD, confidence = 0.80f)))
        assertEquals(Decision.Proceed, AskBack.decide(input(effect = Effect.OUTWARD, confidence = 1f)))
        // The owner's yes to the read-back lets the turn pass (to the normal path and its own confirmation).
        assertEquals(Decision.Proceed, AskBack.decide(input(effect = Effect.OUTWARD, confidence = null, confirmed = true)))
        // Talk and local effects do not need the read-back.
        assertEquals(Decision.Proceed, AskBack.decide(input(effect = Effect.LOCAL, confidence = null)))
        assertEquals(Decision.Proceed, AskBack.decide(input(effect = Effect.NONE, confidence = 0.5f)))
    }

    @Test fun whenAskingIsUsedUpTalkGoesAheadAndEverythingThatActsStandsDown() {
        assertEquals(Decision.Proceed, AskBack.decide(input(unfinished = true, effect = Effect.NONE, asks = 2)))
        assertEquals(Decision.Proceed, AskBack.decide(input(confidence = 0.2f, effect = Effect.NONE, asks = 2)))
        assertEquals(Decision.StandDown(StandDownReason.NOT_SURE_ENOUGH),
            AskBack.decide(input(unfinished = true, effect = Effect.LOCAL, asks = 2)))
        assertEquals(Decision.StandDown(StandDownReason.NOT_SURE_ENOUGH),
            AskBack.decide(input(missing = listOf("den Empfänger"), effect = Effect.OUTWARD, asks = 2)))
        assertEquals(Decision.StandDown(StandDownReason.NOT_SURE_ENOUGH),
            AskBack.decide(input(effect = Effect.OUTWARD, confidence = null, asks = 2)))
        assertEquals(Decision.StandDown(StandDownReason.NOT_UNDERSTOOD),
            AskBack.decide(input(effect = Effect.OUTWARD, confidence = 0.2f, asks = 3)))
        // Nothing to ask: the count does not matter.
        assertEquals(Decision.Proceed, AskBack.decide(input(effect = Effect.OUTWARD, confidence = 0.95f, asks = 99)))
        // A negative count is treated like none.
        assertEquals(Decision.Ask(Kind.CHECK_FINISHED), AskBack.decide(input(unfinished = true, asks = -7)))
    }

    @Test fun noCombinationLetsAnUnsureOutwardRequestPass() {
        val confidences = listOf(null, Float.NaN, -1f, 0f, 0.2f, 0.44f, 0.45f, 0.6f, 0.79f, 0.8f, 1f, 2f)
        var checked = 0
        for (confidence in confidences) for (unfinished in listOf(false, true)) for (missing in listOf(emptyList(), listOf("den Empfänger")))
            for (asks in 0..4) for (text in listOf("", "Ruf Peter an")) for (heard in listOf(false, true)) {
                val decision = AskBack.decide(input(text, heard, confidence, unfinished, missing, Effect.OUTWARD, asks, confirmed = false))
                val sure = confidence != null && !confidence.isNaN() && confidence in 0.8f..1f
                val complete = text.isNotEmpty() && !unfinished && missing.isEmpty()
                if (!(sure && complete)) assertNotEquals("c=$confidence u=$unfinished m=$missing a=$asks t='$text'", Decision.Proceed, decision)
                else assertEquals(Decision.Proceed, decision)
                // And never more questions than allowed.
                if (asks >= 2) assertFalse(decision is Decision.Ask)
                checked++
            }
        assertEquals(12 * 2 * 2 * 5 * 2 * 2, checked)
    }

    @Test fun hostileDetailsAreBoundedSingleLinesAndEmptyOnesAreSkipped() {
        val long = AskBack.decide(input(missing = listOf("   ", "\u0000\n", "den\nEmpfänger\t\u0007 " + "x".repeat(100_000))))
        assertTrue(long is Decision.Ask)
        val detail = (long as Decision.Ask).detail!!
        assertEquals(Kind.MISSING, long.kind)
        assertTrue(detail.startsWith("den Empfänger x"))
        assertTrue(detail.length <= AskBack.MAX_DETAIL_CHARACTERS + 1)
        assertFalse(detail.any { it.isISOControl() })
        // Only blank details: nothing is missing.
        assertEquals(Decision.Proceed, AskBack.decide(input(missing = listOf("", "  ", "\n"))))
        // A very long list costs nothing; blank entries are skipped wherever they stand.
        assertEquals(Decision.Proceed, AskBack.decide(input(missing = List(100_000) { " " })))
        assertEquals(Decision.Ask(Kind.MISSING, "x"), AskBack.decide(input(missing = listOf("", "", "") + List(100_000) { "x" })))
        // The read-back is bounded too and carries no quotation marks or line breaks of its own.
        val quoted = AskBack.decide(input(text = "Schreib „Hallo\"\n«Welt» " + "a".repeat(50_000), effect = Effect.OUTWARD, confidence = null))
        val read = (quoted as Decision.Ask).detail!!
        assertEquals(Kind.CONFIRM_HEARD, quoted.kind)
        assertTrue(read.startsWith("Schreib Hallo Welt a"))
        assertTrue(read.length <= AskBack.MAX_QUOTE_CHARACTERS + 1)
        assertFalse(read.any { it in "\"„“”«»\n\r" })
    }

    @Test fun thresholdsMustBeOrderedAndTheNumberOfQuestionsSmall() {
        assertThrows(IllegalArgumentException::class.java) { Policy(lowConfidence = 0f) }
        assertThrows(IllegalArgumentException::class.java) { Policy(lowConfidence = 0.8f, sureConfidence = 0.8f) }
        assertThrows(IllegalArgumentException::class.java) { Policy(sureConfidence = 1.01f) }
        assertThrows(IllegalArgumentException::class.java) { Policy(lowConfidence = Float.NaN) }
        assertThrows(IllegalArgumentException::class.java) { Policy(maxAsksInARow = 0) }
        assertThrows(IllegalArgumentException::class.java) { Policy(maxAsksInARow = 4) }
        val strict = Policy(lowConfidence = 0.6f, sureConfidence = 0.95f, maxAsksInARow = 1)
        assertEquals(Decision.Ask(Kind.REPEAT), AskBack.decide(input(confidence = 0.59f), strict))
        assertEquals(Decision.Ask(Kind.CONFIRM_HEARD, "Ruf Peter an"), AskBack.decide(input(confidence = 0.94f, effect = Effect.OUTWARD), strict))
        assertEquals(Decision.StandDown(StandDownReason.NOT_SURE_ENOUGH),
            AskBack.decide(input(confidence = 0.94f, effect = Effect.OUTWARD, asks = 1), strict))
    }

    @Test fun theWordingIsShortPersonalAndNeverBlamesTheOwner() {
        val all = AskBackWording.FIXED +
            (0 until 6).map { AskBackWording.question(Decision.Ask(Kind.MISSING, "den Empfänger"), it) } +
            (0 until 6).map { AskBackWording.question(Decision.Ask(Kind.CONFIRM_HEARD, "Ruf Peter an"), it) }
        assertEquals(AskBackWording.REPEAT + AskBackWording.CHECK_FINISHED + AskBackWording.STAND_DOWN, AskBackWording.FIXED)
        for (sentence in all) {
            assertTrue(sentence, sentence.length in 5..90)
            assertFalse(sentence, sentence.contains("nicht gehört", ignoreCase = true))
            assertFalse(sentence, sentence.contains("Sie ") || sentence.contains("Ihnen") || sentence.contains("%"))
            assertFalse(sentence, sentence.any { it.isISOControl() })
        }
        // Fixed sentences carry no inserted text, so they can be rendered ahead of time.
        assertTrue(AskBackWording.FIXED.none { it.contains("„") || it.contains("%s") })
        assertEquals(AskBackWording.FIXED.size, AskBackWording.FIXED.toSet().size)
        // Every yes/no question is worded so that "ja" means done or right.
        assertTrue(AskBackWording.CHECK_FINISHED.none { it.contains("noch") && it.contains("Kommt") })
    }

    @Test fun theSameWordingIsNeverUsedTwiceInARowAndTheChoiceIsRepeatable() {
        for (kind in Kind.entries) {
            val ask = Decision.Ask(kind, "den Empfänger")
            var previous: String? = null
            for (variation in -7..40) {
                val sentence = AskBackWording.question(ask, variation, previous)
                assertNotEquals("$kind $variation", previous, sentence)
                assertEquals(sentence, AskBackWording.question(ask, variation, previous))
                previous = sentence
            }
        }
        var previous: String? = null
        for (variation in listOf(Int.MIN_VALUE, -1, 0, 1, Int.MAX_VALUE, 0, 0, 0)) {
            val sentence = AskBackWording.standDown(variation, previous)
            assertNotEquals(previous, sentence)
            assertTrue(sentence in AskBackWording.STAND_DOWN)
            previous = sentence
        }
    }

    @Test fun insertedTextCannotBreakTheSentence() {
        val percent = AskBackWording.question(Decision.Ask(Kind.MISSING, "100 % %s %n \$1 \\d"), 0)
        assertTrue(percent, percent.contains("100 % %s %n \$1 \\d"))
        val multi = AskBackWording.question(Decision.Ask(Kind.CONFIRM_HEARD, "Zeile eins\nZeile „zwei“\u0000" + "z".repeat(10_000)), 1)
        assertFalse(multi.contains('\n') || multi.contains('\u0000'))
        assertTrue(multi.length <= AskBack.MAX_QUOTE_CHARACTERS + 60)
        // Exactly one pair of quotation marks: the frame's own.
        assertEquals(1, multi.count { it == '„' })
        assertEquals(1, multi.count { it == '“' })
        // Without a detail there is nothing to insert: the plain "say it again".
        assertTrue(AskBackWording.question(Decision.Ask(Kind.MISSING, " \n "), 0) in AskBackWording.REPEAT)
        assertTrue(AskBackWording.question(Decision.Ask(Kind.CONFIRM_HEARD, null), 3) in AskBackWording.REPEAT)
        assertTrue(AskBackWording.question(Decision.Ask(Kind.CONFIRM_HEARD, "„“\"\""), 3) in AskBackWording.REPEAT)
    }
}
