package at.heinz.deviceai.voice.dialog

import at.heinz.deviceai.voice.dialog.EndOfUtterance.CheckReason
import at.heinz.deviceai.voice.dialog.EndOfUtterance.Completeness
import at.heinz.deviceai.voice.dialog.EndOfUtterance.EndReason
import at.heinz.deviceai.voice.dialog.EndOfUtterance.Input
import at.heinz.deviceai.voice.dialog.EndOfUtterance.Verdict
import at.heinz.deviceai.voice.dialog.EndOfUtterance.WaitReason
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class EndOfUtteranceTest {
    private val timing = DialogTiming(thinkPauseMs = 2_000L)

    private fun silent(now: Long, completeness: Completeness, words: Boolean = true, hold: Boolean = false,
                       start: Long = 10_000L, end: Long? = 12_000L, timing: DialogTiming = this.timing) =
        EndOfUtterance.decide(Input(now, start, speaking = false, lastSpeechEndAtMs = end,
            completeness = completeness, hasWords = words, holdRequested = hold), timing)

    @Test fun nothingSaidIsNoTurn() {
        assertEquals(Verdict.NotStarted, EndOfUtterance.decide(
            Input(5_000L, null, speaking = false, lastSpeechEndAtMs = null, completeness = Completeness.UNKNOWN,
                hasWords = false), timing))
        // A stray flag without a turn start is still no turn.
        assertEquals(Verdict.NotStarted, EndOfUtterance.decide(
            Input(5_000L, null, speaking = true, lastSpeechEndAtMs = 4_000L, completeness = Completeness.COMPLETE,
                hasWords = true, holdRequested = true), timing))
    }

    @Test fun aFinishedSentenceEndsExactlyAtTheThinkPauseAndNotOneMillisecondEarlier() {
        assertEquals(Verdict.Wait(2_000L, WaitReason.THINK_PAUSE), silent(12_000L, Completeness.COMPLETE))
        assertEquals(Verdict.Wait(1L, WaitReason.THINK_PAUSE), silent(13_999L, Completeness.COMPLETE))
        assertEquals(Verdict.End(EndReason.SENTENCE_FINISHED), silent(14_000L, Completeness.COMPLETE))
        assertEquals(Verdict.End(EndReason.SENTENCE_FINISHED), silent(14_001L, Completeness.COMPLETE))
    }

    @Test fun withoutASignalTheWaitIsOneSecondLonger() {
        assertEquals(Verdict.Wait(1_000L, WaitReason.UNSURE), silent(14_000L, Completeness.UNKNOWN))
        assertEquals(Verdict.Wait(1L, WaitReason.UNSURE), silent(14_999L, Completeness.UNKNOWN))
        assertEquals(Verdict.End(EndReason.SILENCE), silent(15_000L, Completeness.UNKNOWN))
    }

    @Test fun anOpenEndingGetsSixSecondsAndIsThenAskedNotAnswered() {
        assertEquals(Verdict.Wait(4_000L, WaitReason.OPEN_ENDING), silent(14_000L, Completeness.OPEN))
        assertEquals(Verdict.Wait(1L, WaitReason.OPEN_ENDING), silent(17_999L, Completeness.OPEN))
        assertEquals(Verdict.CheckBack(CheckReason.SOUNDS_UNFINISHED), silent(18_000L, Completeness.OPEN))
    }

    @Test fun theOwnersThinkPauseMovesEveryThreshold() {
        val patient = DialogTiming(thinkPauseMs = 6_000L)
        assertEquals(Verdict.Wait(1L, WaitReason.THINK_PAUSE), silent(17_999L, Completeness.COMPLETE, timing = patient))
        assertEquals(Verdict.End(EndReason.SENTENCE_FINISHED), silent(18_000L, Completeness.COMPLETE, timing = patient))
        // 6 s + 1 s unsure, and 2 x 6 s open is capped at the hard silence limit of 10 s.
        assertEquals(7_000L, patient.unsureWaitMs)
        assertEquals(DialogTiming.MAX_SILENCE_MS, patient.openWaitMs)
        assertEquals(Verdict.Wait(1L, WaitReason.OPEN_ENDING), silent(21_999L, Completeness.OPEN, timing = patient))
        assertEquals(Verdict.CheckBack(CheckReason.SOUNDS_UNFINISHED), silent(22_000L, Completeness.OPEN, timing = patient))
        // The longest thinking pause never pushes any wait above the hard limit.
        val longest = DialogTiming(thinkPauseMs = DialogTiming.MAX_THINK_PAUSE_MS)
        assertEquals(9_000L, longest.unsureWaitMs)
        assertEquals(DialogTiming.MAX_SILENCE_MS, longest.openWaitMs)
        val shortest = DialogTiming(thinkPauseMs = DialogTiming.MIN_THINK_PAUSE_MS)
        assertEquals(2_000L, shortest.unsureWaitMs)
        assertEquals(DialogTiming.OPEN_MIN_WAIT_MS, shortest.openWaitMs)
    }

    @Test fun whileTheOwnerSpeaksNothingEndsBeforeTheHardTurnLimit() {
        fun speaking(now: Long) = EndOfUtterance.decide(Input(now, 10_000L, speaking = true,
            lastSpeechEndAtMs = 11_000L, completeness = Completeness.COMPLETE, hasWords = true), timing)
        assertEquals(Verdict.Wait(DialogTiming.MAX_TURN_MS - 50_000L, WaitReason.SPEAKING), speaking(60_000L))
        assertEquals(Verdict.Wait(1L, WaitReason.SPEAKING), speaking(10_000L + DialogTiming.MAX_TURN_MS - 1L))
        assertEquals(Verdict.End(EndReason.TURN_LIMIT), speaking(10_000L + DialogTiming.MAX_TURN_MS))
    }

    @Test fun theTurnLimitAlsoCutsAPatientWaitAndNeverHandsOverNothing() {
        val start = 0L
        val lastEnd = DialogTiming.MAX_TURN_MS - 500L
        // 500 ms before the limit the open ending would still wait 6 s; the recheck is cut to the limit.
        assertEquals(Verdict.Wait(500L, WaitReason.OPEN_ENDING),
            silent(lastEnd, Completeness.OPEN, start = start, end = lastEnd))
        assertEquals(Verdict.End(EndReason.TURN_LIMIT),
            silent(DialogTiming.MAX_TURN_MS, Completeness.OPEN, start = start, end = lastEnd))
        assertEquals(Verdict.End(EndReason.NO_WORDS),
            silent(DialogTiming.MAX_TURN_MS, Completeness.OPEN, words = false, start = start, end = lastEnd))
    }

    @Test fun soundWithoutWordsIsNeverTreatedAsAFinishedSentence() {
        // Even a "complete" signal cannot shorten the wait when nothing was recognised.
        assertEquals(Verdict.Wait(1_000L, WaitReason.UNSURE), silent(14_000L, Completeness.COMPLETE, words = false))
        assertEquals(Verdict.End(EndReason.NO_WORDS), silent(15_000L, Completeness.COMPLETE, words = false))
        assertEquals(Verdict.End(EndReason.NO_WORDS), silent(15_000L, Completeness.OPEN, words = false))
    }

    @Test fun afterWarteTheRuleIsPatientForTwentySecondsAndThenAsksOrLetsGo() {
        assertEquals(Verdict.Wait(18_000L, WaitReason.HOLD), silent(14_000L, Completeness.COMPLETE, hold = true))
        assertEquals(Verdict.Wait(1L, WaitReason.HOLD), silent(31_999L, Completeness.COMPLETE, hold = true))
        assertEquals(Verdict.CheckBack(CheckReason.HOLD_EXPIRED), silent(32_000L, Completeness.COMPLETE, hold = true))
        assertEquals(Verdict.CheckBack(CheckReason.HOLD_EXPIRED), silent(32_000L, Completeness.OPEN, hold = true))
        // Nothing was said besides the request for time: the turn dissolves instead of asking about nothing.
        assertEquals(Verdict.End(EndReason.HOLD_RELEASED), silent(32_000L, Completeness.UNKNOWN, words = false, hold = true))
    }

    @Test fun aClockThatRanBackwardsCountsAsExpiredNeverAsEndless() {
        // "Now" before the last end of speech: the silence is unknown, so the limit counts as passed.
        assertEquals(Verdict.End(EndReason.SENTENCE_FINISHED), silent(11_000L, Completeness.COMPLETE))
        assertEquals(Verdict.CheckBack(CheckReason.SOUNDS_UNFINISHED), silent(11_000L, Completeness.OPEN))
        // "Now" before the turn start: the turn limit counts as passed.
        assertEquals(Verdict.End(EndReason.TURN_LIMIT), silent(9_000L, Completeness.COMPLETE))
        assertEquals(Verdict.End(EndReason.TURN_LIMIT), EndOfUtterance.decide(Input(9_000L, 10_000L, speaking = true,
            lastSpeechEndAtMs = null, completeness = Completeness.UNKNOWN, hasWords = true), timing))
    }

    @Test fun extremeClockValuesNeverOverflowIntoAnEndlessWait() {
        assertEquals(Long.MAX_VALUE, EndOfUtterance.elapsed(Long.MIN_VALUE, Long.MAX_VALUE))
        assertEquals(Long.MAX_VALUE, EndOfUtterance.elapsed(5L, 4L))
        assertEquals(0L, EndOfUtterance.elapsed(5L, 5L))
        assertEquals(Verdict.End(EndReason.TURN_LIMIT), silent(Long.MAX_VALUE, Completeness.OPEN, start = Long.MIN_VALUE))
        val late = silent(Long.MAX_VALUE, Completeness.OPEN, start = Long.MAX_VALUE - 10L, end = Long.MAX_VALUE - 5L)
        assertEquals(Verdict.Wait(5_995L, WaitReason.OPEN_ENDING), late)
        for (now in listOf(Long.MIN_VALUE, -1L, 0L, 1L, Long.MAX_VALUE)) for (c in Completeness.entries) {
            val verdict = silent(now, c, start = 0L, end = 0L)
            if (verdict is Verdict.Wait) assertTrue(verdict.recheckInMs in 1L..DialogTiming.HOLD_WAIT_MS)
        }
    }

    @Test fun aTurnWithoutAReportedEndOfSpeechIsMeasuredFromItsStart() {
        assertEquals(Verdict.Wait(1L, WaitReason.THINK_PAUSE), silent(11_999L, Completeness.COMPLETE, end = null))
        assertEquals(Verdict.End(EndReason.SENTENCE_FINISHED), silent(12_000L, Completeness.COMPLETE, end = null))
    }

    @Test fun everyWaitIsBoundedForEveryCombinationOfInputs() {
        val timings = listOf(DialogTiming(DialogTiming.MIN_THINK_PAUSE_MS), timing, DialogTiming(DialogTiming.MAX_THINK_PAUSE_MS))
        for (t in timings) for (c in Completeness.entries) for (words in listOf(true, false))
            for (hold in listOf(true, false)) for (speaking in listOf(true, false)) {
                var now = 12_000L
                var steps = 0
                while (true) {
                    val verdict = EndOfUtterance.decide(Input(now, 10_000L, speaking, 12_000L, c, words, hold), t)
                    if (verdict !is Verdict.Wait) break
                    assertTrue(verdict.recheckInMs >= 1L)
                    now += verdict.recheckInMs
                    steps++
                    assertTrue("must decide after one recheck when nothing changes", steps <= 1)
                }
                val waited = now - 12_000L
                val limit = if (speaking) DialogTiming.MAX_TURN_MS else DialogTiming.HOLD_WAIT_MS
                assertTrue("waited $waited ms", waited <= limit)
            }
    }

    @Test fun textReadingReusesTheExistingNarrowCheck() {
        assertEquals(Completeness.OPEN, Completeness.fromText("Ich wollte fragen, ob"))
        assertEquals(Completeness.OPEN, Completeness.fromText("Schreib dem Hausmeister, weil"))
        assertEquals(Completeness.OPEN, Completeness.fromText("Also ähm"))
        assertEquals(Completeness.OPEN, Completeness.fromText("Zuerst das Licht,"))
        assertEquals(Completeness.COMPLETE, Completeness.fromText("Mach das Licht an."))
        assertEquals(Completeness.COMPLETE, Completeness.fromText("Wie spät ist es?"))
        // Without closing punctuation the narrow check proves nothing: stay honest.
        assertEquals(Completeness.UNKNOWN, Completeness.fromText("mach das licht an"))
        assertEquals(Completeness.UNKNOWN, Completeness.fromText("   "))
        assertEquals(Completeness.UNKNOWN, Completeness.fromText(""))
        // Oversized input is not analysed as open (the existing check refuses it) and cannot blow up.
        assertEquals(Completeness.UNKNOWN, Completeness.fromText("wort ".repeat(50_000) + "und"))
    }

    @Test fun timingRefusesValuesOutsideItsBoundsAndMapsStoredValuesSafely() {
        assertThrows(IllegalArgumentException::class.java) { DialogTiming(thinkPauseMs = 999L) }
        assertThrows(IllegalArgumentException::class.java) { DialogTiming(thinkPauseMs = 8_001L) }
        assertThrows(IllegalArgumentException::class.java) { DialogTiming(thinkPauseMs = -1L) }
        assertThrows(IllegalArgumentException::class.java) { DialogTiming(listenWindowMs = 9_999L) }
        assertThrows(IllegalArgumentException::class.java) { DialogTiming(listenWindowMs = 600_001L) }
        for (seconds in DialogTiming.THINK_PAUSE_CHOICES_S) assertEquals(seconds, DialogTiming.thinkPauseSeconds(seconds))
        for (stored in listOf(Int.MIN_VALUE, -1, 0, 5, 7, 9, Int.MAX_VALUE))
            assertEquals(DialogTiming.DEFAULT_THINK_PAUSE_S, DialogTiming.thinkPauseSeconds(stored))
        for (stored in listOf(Int.MIN_VALUE, -1, 0, 61, 601, Int.MAX_VALUE))
            assertEquals(DialogTiming.DEFAULT_LISTEN_WINDOW_S, DialogTiming.listenWindowSeconds(stored))
        assertEquals(DialogTiming(8_000L, 600_000L), DialogTiming.fromStored(8, 600))
        assertEquals(DialogTiming(), DialogTiming.fromStored(Int.MAX_VALUE, Int.MIN_VALUE))
        assertEquals("1 Sekunde Denkpause", DialogTiming.thinkPauseLabel(1))
        assertEquals("4 Sekunden Denkpause", DialogTiming.thinkPauseLabel(4))
    }
}
