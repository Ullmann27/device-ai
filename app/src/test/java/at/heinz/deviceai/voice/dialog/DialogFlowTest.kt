package at.heinz.deviceai.voice.dialog

import at.heinz.deviceai.voice.dialog.DialogFlow.Action
import at.heinz.deviceai.voice.dialog.DialogFlow.AnnounceSlot
import at.heinz.deviceai.voice.dialog.DialogFlow.Features
import at.heinz.deviceai.voice.dialog.DialogFlow.Handling
import at.heinz.deviceai.voice.dialog.DialogFlow.Handover
import at.heinz.deviceai.voice.dialog.DialogFlow.Microphone
import at.heinz.deviceai.voice.dialog.DialogFlow.Phase
import at.heinz.deviceai.voice.dialog.DialogFlow.Prompt
import at.heinz.deviceai.voice.dialog.DialogFlow.Reason
import at.heinz.deviceai.voice.dialog.DialogFlow.StopWhy
import at.heinz.deviceai.voice.dialog.DialogFlow.Today
import at.heinz.deviceai.voice.dialog.EndOfUtterance.Completeness
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.util.Random

/**
 * Sequences of the dialogue, checked to the millisecond. Default timing: thinking pause 2 s, unsure 3 s, open
 * ending 6 s, listening window 120 s, gap after own speech 450 ms, barge-in guard 300 ms and minimum 300 ms.
 */
class DialogFlowTest {
    private val none = emptyList<Action>()

    private fun started(features: Features = Features(), timing: DialogTiming = DialogTiming()): DialogFlow =
        DialogFlow(timing, features).also { assertEquals(none, it.start(0L, byOwner = true)) }

    /** One spoken stretch from [from] to [to]; the recogniser's finished text arrives 50 ms after the end. */
    private fun DialogFlow.say(from: Long, to: Long, text: String): List<Action> =
        speechStarted(from) + speechEnded(to) + heard(to + 50L, text, final = true)

    private fun work(text: String, why: Handover, confirmed: Boolean = false, answerTo: Prompt? = null,
                     truncated: Boolean = false): List<Action> =
        listOf(Action.StartWork(text, why, confirmed, answerTo, truncated))

    /** "Wie spät ist es?" handed over at 4 000 ms; the flow works. */
    private fun working(features: Features = Features()): DialogFlow = started(features).also {
        assertEquals(none, it.say(1_000L, 2_000L, "Wie spät ist es?"))
        assertEquals(work("Wie spät ist es?", Handover.SENTENCE_FINISHED), it.tick(4_000L))
        assertEquals(Phase.WORKING, it.phase)
    }

    /** The reply is spoken since 5 000 ms. */
    private fun speaking(features: Features = Features()): DialogFlow = working(features).also {
        assertEquals(none, it.replySpeechStarted(5_000L))
        assertEquals(Phase.SPEAKING, it.phase)
    }

    /** A flow in [phase], built with events before 10 000 ms. */
    private fun flowIn(phase: Phase): DialogFlow = when (phase) {
        Phase.OFF -> DialogFlow()
        Phase.LISTENING -> started()
        Phase.HEARING -> started().also {
            it.speechStarted(9_000L)
            it.heard(9_500L, "Hallo du", final = false)
        }
        Phase.PAUSE -> started().also { it.say(8_000L, 9_000L, "Schreib Peter dass") }
        Phase.PROMPTING -> started().also {
            it.say(1_000L, 2_000L, "Schreib Peter dass")
            assertEquals(listOf(Action.Say(Prompt.CHECK_FINISHED)), it.tick(8_000L))
        }
        Phase.WORKING -> working()
        Phase.SPEAKING -> speaking()
        Phase.STANDBY -> started(Features(wakeWord = true)).also { it.interrupt(Reason.OWNER_PAUSE_WORD, 1_000L) }
        Phase.HALTED -> started().also { it.interrupt(Reason.OWNER_PAUSE_WORD, 1_000L) }
    }.also { assertEquals(phase, it.phase) }

    /**
     * Nobody says or taps anything any more; the app only finishes what it was asked to do. Returns the time at
     * which the dialogue came to rest, and fails if it does not.
     */
    private fun leftAlone(flow: DialogFlow, from: Long): Long {
        var now = from
        repeat(60) {
            when (flow.phase) {
                Phase.OFF, Phase.STANDBY, Phase.HALTED -> return now
                Phase.PROMPTING -> { now += 1_000L; flow.promptFinished(now) }
                Phase.WORKING -> { now += 1_000L; flow.replyWithoutSpeech(now) }
                Phase.SPEAKING -> { now += 1_000L; flow.replySpeechFinished(now) }
                Phase.LISTENING, Phase.HEARING, Phase.PAUSE -> {
                    val deadline = flow.nextDeadlineMs(now)
                    assertTrue("an open microphone always has a deadline", deadline != null)
                    now = maxOf(now, deadline!!)
                    flow.tick(now)
                }
            }
        }
        fail("the dialogue did not come to rest; phase ${flow.phase}")
        return now
    }

    // ------------------------------------------------------------------ the course

    @Test fun theWholeCourseToTheMillisecond() {
        val flow = DialogFlow()
        assertEquals(Phase.OFF, flow.phase)
        assertEquals(Microphone.CLOSED, flow.microphone(0L))
        assertNull(flow.nextDeadlineMs(0L))
        assertEquals(none, flow.start(0L, byOwner = true))
        assertEquals(Phase.LISTENING, flow.phase)
        assertEquals(Microphone.OPEN, flow.microphone(0L))
        assertEquals(120_000L, flow.nextDeadlineMs(0L))

        assertEquals(none, flow.speechStarted(1_000L))
        assertEquals(Phase.HEARING, flow.phase)
        assertEquals(none, flow.heard(1_500L, "Wie spät", final = false))
        assertEquals("Wie spät", flow.turnText)
        assertEquals(none, flow.speechEnded(2_000L))
        assertEquals(Phase.PAUSE, flow.phase)
        assertEquals(none, flow.heard(2_050L, "Wie spät ist es?", final = true))
        assertEquals("Wie spät ist es?", flow.turnText)
        assertEquals(Microphone.OPEN, flow.microphone(2_050L))

        // The thinking pause counts from the end of the speech, not from the arrival of the text.
        assertEquals(4_000L, flow.nextDeadlineMs(2_050L))
        assertEquals(none, flow.tick(3_999L))
        assertEquals(Phase.PAUSE, flow.phase)
        assertEquals(work("Wie spät ist es?", Handover.SENTENCE_FINISHED), flow.tick(4_000L))
        assertEquals(Phase.WORKING, flow.phase)
        assertEquals("", flow.turnText)
        assertEquals(Microphone.MONITOR, flow.microphone(4_000L))
        assertNull(flow.nextDeadlineMs(4_000L))

        assertEquals(none, flow.replySpeechStarted(4_600L))
        assertEquals(Phase.SPEAKING, flow.phase)
        assertEquals(Microphone.MONITOR, flow.microphone(4_600L))
        assertEquals(none, flow.replySpeechFinished(9_000L))
        assertEquals(Phase.LISTENING, flow.phase)
        // The own voice has just ended: the microphone reopens after the gap, without a tap.
        assertEquals(Microphone.CLOSED, flow.microphone(9_449L))
        assertEquals(Microphone.OPEN, flow.microphone(9_450L))
        assertEquals(129_450L, flow.nextDeadlineMs(9_000L))
    }

    @Test fun withoutASignThatTheSentenceIsFinishedTheWaitIsOneSecondLonger() {
        val flow = started()
        assertEquals(none, flow.say(1_000L, 2_000L, "Wie spät ist es"))
        assertEquals(5_000L, flow.nextDeadlineMs(2_050L))
        assertEquals(none, flow.tick(4_999L))
        assertEquals(work("Wie spät ist es", Handover.SILENCE), flow.tick(5_000L))
    }

    @Test fun aTurnModelsVerdictOverridesTheTextReading() {
        val flow = started()
        flow.speechStarted(1_000L)
        flow.speechEnded(2_000L)
        // No punctuation, but the audio model says the sentence is complete: the short pause applies.
        assertEquals(none, flow.heard(2_050L, "Wie spät ist es", final = true, sounds = Completeness.COMPLETE))
        assertEquals(none, flow.tick(3_999L))
        assertEquals(work("Wie spät ist es", Handover.SENTENCE_FINISHED), flow.tick(4_000L))
    }

    @Test fun theOwnersThinkPauseMovesTheHandOver() {
        val four = started(timing = DialogTiming(thinkPauseMs = 4_000L))
        four.say(1_000L, 2_000L, "Wie spät ist es?")
        assertEquals(none, four.tick(5_999L))
        assertEquals(work("Wie spät ist es?", Handover.SENTENCE_FINISHED), four.tick(6_000L))

        val eight = started(timing = DialogTiming.fromStored(8, 120))
        eight.say(1_000L, 2_000L, "Wie spät ist es?")
        assertEquals(none, eight.tick(9_999L))
        assertEquals(work("Wie spät ist es?", Handover.SENTENCE_FINISHED), eight.tick(10_000L))

        val one = started(timing = DialogTiming.fromStored(1, 120))
        one.say(1_000L, 2_000L, "Wie spät ist es?")
        assertEquals(none, one.tick(2_999L))
        assertEquals(work("Wie spät ist es?", Handover.SENTENCE_FINISHED), one.tick(3_000L))
    }

    @Test fun goingOnInsideTheThinkPauseMakesOneTurn() {
        val flow = started()
        flow.say(1_000L, 2_000L, "Ich brauche Milch.")
        assertEquals(none, flow.tick(3_500L))
        assertEquals(none, flow.speechStarted(3_500L))
        assertEquals(Phase.HEARING, flow.phase)
        // While the owner speaks nothing is handed over, however long the earlier pause was.
        assertEquals(none, flow.tick(4_900L))
        assertEquals(none, flow.speechEnded(5_000L))
        assertEquals(none, flow.heard(5_050L, "Und Brot.", final = true))
        assertEquals(none, flow.tick(6_999L))
        assertEquals(work("Ich brauche Milch. Und Brot.", Handover.SENTENCE_FINISHED), flow.tick(7_000L))
    }

    // ------------------------------------------------------------------ unfinished sentences and questions back

    @Test fun anOpenEndingIsNotAnsweredButAskedAndYesHandsItOver() {
        val flow = started()
        flow.say(1_000L, 2_000L, "Schreib Peter dass")
        assertEquals(8_000L, flow.nextDeadlineMs(2_050L))
        assertEquals(none, flow.tick(7_999L))
        assertEquals(listOf(Action.Say(Prompt.CHECK_FINISHED)), flow.tick(8_000L))
        assertEquals(Phase.PROMPTING, flow.phase)
        assertEquals(1, flow.asksInARow)
        assertEquals("Schreib Peter dass", flow.turnText)
        assertEquals(AnnounceSlot.LATER, flow.announceSlot(8_500L))

        assertEquals(none, flow.promptFinished(9_000L))
        assertEquals(Phase.LISTENING, flow.phase)
        assertEquals(Prompt.CHECK_FINISHED, flow.awaiting)
        assertEquals(Microphone.CLOSED, flow.microphone(9_449L))
        assertEquals(Microphone.OPEN, flow.microphone(9_450L))
        assertEquals(15_450L, flow.nextDeadlineMs(9_000L))
        assertEquals(AnnounceSlot.LATER, flow.announceSlot(10_000L))

        assertEquals(work("Schreib Peter dass", Handover.OWNER_CONFIRMED, answerTo = Prompt.CHECK_FINISHED),
            flow.say(10_000L, 10_300L, "Ja."))
        assertNull(flow.awaiting)
    }

    @Test fun noMeansPatienceAndTheContinuationIsJoined() {
        val flow = started()
        flow.say(1_000L, 2_000L, "Schreib Peter dass")
        flow.tick(8_000L)
        flow.promptFinished(9_000L)
        assertEquals(none, flow.say(10_000L, 10_300L, "Nein, noch nicht."))
        assertNull(flow.awaiting)
        assertEquals("Schreib Peter dass", flow.turnText)
        // Patience like after "warte": twenty seconds from the end of the answer.
        assertEquals(30_300L, flow.nextDeadlineMs(10_350L))
        assertEquals(none, flow.tick(14_999L))
        assertEquals(none, flow.say(15_000L, 16_000L, "ich später komme."))
        assertEquals(none, flow.tick(17_999L))
        assertEquals(work("Schreib Peter dass ich später komme.", Handover.SENTENCE_FINISHED), flow.tick(18_000L))
    }

    @Test fun simplyGoingOnAnswersTheQuestionAndALaterYesIsJustAWord() {
        val flow = started()
        flow.say(1_000L, 2_000L, "Schreib Peter dass")
        flow.tick(8_000L)
        flow.promptFinished(9_000L)
        assertEquals(none, flow.say(10_000L, 11_000L, "ich später komme"))
        assertNull(flow.awaiting)
        assertEquals(none, flow.say(11_500L, 11_800L, "Ja."))
        assertEquals("Schreib Peter dass ich später komme Ja.", flow.turnText)
        assertEquals(none, flow.tick(13_799L))
        assertEquals(work("Schreib Peter dass ich später komme Ja.", Handover.SENTENCE_FINISHED), flow.tick(13_800L))
    }

    @Test fun anUnansweredCheckIsAskedOnceMoreAndThenHandedOverMarkedNeverAThirdTime() {
        val flow = started()
        flow.say(1_000L, 2_000L, "Schreib Peter dass")
        assertEquals(listOf(Action.Say(Prompt.CHECK_FINISHED)), flow.tick(8_000L))
        flow.promptFinished(9_000L)
        assertEquals(none, flow.tick(15_449L))
        assertEquals(listOf(Action.Say(Prompt.CHECK_FINISHED)), flow.tick(15_450L))
        assertEquals(2, flow.asksInARow)
        flow.promptFinished(16_000L)
        assertEquals(22_450L, flow.nextDeadlineMs(16_000L))
        assertEquals(none, flow.tick(22_449L))
        assertEquals(work("Schreib Peter dass", Handover.UNANSWERED_CHECK, answerTo = Prompt.CHECK_FINISHED),
            flow.tick(22_450L))
        assertEquals(2, flow.asksInARow)
        // The reply resets the count.
        flow.replySpeechStarted(23_000L)
        assertEquals(0, flow.asksInARow)
    }

    @Test fun withQuestionsSwitchedOffTheOpenSentenceIsHandedOverMarked() {
        val flow = started(Features(askBack = false))
        flow.say(1_000L, 2_000L, "Schreib Peter dass")
        assertEquals(none, flow.tick(7_999L))
        assertEquals(work("Schreib Peter dass", Handover.UNANSWERED_CHECK), flow.tick(8_000L))
        assertEquals(0, flow.asksInARow)
    }

    @Test fun warteGivesTwentySecondsAndThenAsksInsteadOfGuessing() {
        val flow = started()
        flow.say(1_000L, 2_000L, "Schreib Peter.")
        assertEquals(none, flow.say(3_000L, 3_400L, "Warte"))
        assertEquals("Schreib Peter.", flow.turnText)
        assertEquals(23_400L, flow.nextDeadlineMs(3_450L))
        assertEquals(none, flow.tick(23_399L))
        assertEquals(listOf(Action.Say(Prompt.CHECK_FINISHED)), flow.tick(23_400L))
        assertEquals("Schreib Peter.", flow.turnText)
    }

    @Test fun warteWithNothingBeforeAndNothingAfterDissolves() {
        val flow = started()
        assertEquals(none, flow.say(1_000L, 1_400L, "Moment."))
        assertEquals(Phase.PAUSE, flow.phase)
        assertEquals(none, flow.tick(21_399L))
        assertEquals(none, flow.tick(21_400L))
        assertEquals(Phase.LISTENING, flow.phase)
        assertEquals("", flow.turnText)
        assertEquals(0, flow.asksInARow)
    }

    @Test fun soundWithoutWordsGetsAtMostTwoQuestionsAndDoesNotKeepTheMicrophoneOpen() {
        val flow = started()
        flow.speechStarted(1_000L)
        flow.speechEnded(1_500L)
        assertEquals(none, flow.tick(4_499L))
        assertEquals(listOf(Action.Say(Prompt.REPEAT)), flow.tick(4_500L))
        flow.promptFinished(5_000L)
        assertEquals(Prompt.REPEAT, flow.awaiting)
        assertEquals(none, flow.tick(11_449L))
        assertEquals(none, flow.tick(11_450L))
        assertNull(flow.awaiting)
        assertEquals(Phase.LISTENING, flow.phase)

        flow.speechStarted(12_000L)
        flow.speechEnded(12_500L)
        assertEquals(listOf(Action.Say(Prompt.REPEAT)), flow.tick(15_500L))
        assertEquals(2, flow.asksInARow)
        flow.promptFinished(16_000L)
        assertEquals(none, flow.tick(22_450L))

        // The third time nothing is asked any more.
        flow.speechStarted(23_000L)
        flow.speechEnded(23_500L)
        assertEquals(none, flow.tick(26_500L))
        assertEquals(Phase.LISTENING, flow.phase)
        // The window that the last question opened (16 450 + 120 000) is not renewed by further noise.
        flow.speechStarted(100_000L)
        flow.speechEnded(100_500L)
        assertEquals(none, flow.tick(103_500L))
        assertEquals(136_450L, flow.nextDeadlineMs(103_500L))
        assertEquals(Microphone.OPEN, flow.microphone(136_449L))
        assertEquals(Microphone.CLOSED, flow.microphone(136_450L))
        assertEquals(none, flow.tick(136_450L))
        assertEquals(Phase.HALTED, flow.phase)
        assertEquals(Reason.SILENCE_WINDOW_USED_UP, flow.lastReason)
    }

    @Test fun endlessNoiseCannotKeepTheMicrophoneOpenBeyondTheHardLimit() {
        val flow = started()
        var lastOpen = -1L
        var t = 1_000L
        while (t < 900_000L) {
            flow.speechStarted(t)
            flow.speechEnded(t + 500L)
            flow.tick(t + 3_500L)
            if (flow.phase == Phase.PROMPTING) flow.promptFinished(t + 4_000L)
            if (flow.microphone(t + 4_600L) == Microphone.OPEN) lastOpen = t + 4_600L
            t += 5_000L
        }
        assertEquals(Phase.HALTED, flow.phase)
        assertEquals(Reason.SILENCE_WINDOW_USED_UP, flow.lastReason)
        assertTrue("last open at $lastOpen", lastOpen in 500_000L..620_000L)
    }

    // ------------------------------------------------------------------ interrupting the assistant

    @Test fun soundInTheGuardIntervalCountsFromItsEndAndInterruptsOnlyWhenItLasts() {
        val flow = speaking()
        assertEquals(none, flow.speechStarted(5_100L))
        assertEquals(5_300L, flow.nextDeadlineMs(5_100L))
        assertEquals(none, flow.tick(5_299L))
        assertEquals(listOf(Action.DuckSpeech), flow.tick(5_300L))
        assertEquals(5_600L, flow.nextDeadlineMs(5_300L))
        assertEquals(none, flow.tick(5_599L))
        assertEquals(Phase.SPEAKING, flow.phase)
        assertEquals(listOf(Action.StopSpeaking(StopWhy.BARGE_IN)), flow.tick(5_600L))
        assertEquals(Phase.HEARING, flow.phase)
        assertEquals(Microphone.OPEN, flow.microphone(5_600L))
    }

    @Test fun theEchoOnsetAloneIsNothing() {
        val flow = speaking()
        assertEquals(none, flow.speechStarted(5_050L))
        assertEquals(none, flow.speechEnded(5_250L))
        assertEquals(Phase.SPEAKING, flow.phase)
        assertNull(flow.nextDeadlineMs(5_250L))
        assertEquals(none, flow.tick(6_000L))
    }

    @Test fun aShortNoiseLowersTheVoiceAndRestoresIt() {
        val flow = speaking()
        assertEquals(listOf(Action.DuckSpeech), flow.speechStarted(6_000L))
        assertEquals(none, flow.speechStarted(6_100L))
        assertEquals(none, flow.tick(6_200L))
        assertEquals(listOf(Action.RestoreSpeech), flow.speechEnded(6_299L))
        assertEquals(Phase.SPEAKING, flow.phase)
        // The next one starts from zero again.
        assertEquals(listOf(Action.DuckSpeech), flow.speechStarted(7_000L))
        assertEquals(listOf(Action.RestoreSpeech), flow.speechEnded(7_100L))
    }

    @Test fun threeHundredMillisecondsOfSpeechInterruptAndWithoutWordsTheRestIsOffered() {
        val flow = speaking()
        assertEquals(listOf(Action.DuckSpeech), flow.speechStarted(6_000L))
        assertEquals(listOf(Action.StopSpeaking(StopWhy.BARGE_IN)), flow.speechEnded(6_300L))
        assertEquals(Phase.PAUSE, flow.phase)
        assertEquals(none, flow.tick(9_299L))
        assertEquals(listOf(Action.OfferResume), flow.tick(9_300L))
        assertEquals(Phase.LISTENING, flow.phase)
        assertEquals(Microphone.OPEN, flow.microphone(9_300L))
        assertEquals(0, flow.asksInARow)
    }

    @Test fun wordsSpokenOverTheReplyBecomeTheNextTurn() {
        val flow = speaking()
        flow.speechStarted(6_000L)
        assertEquals(listOf(Action.StopSpeaking(StopWhy.BARGE_IN)), flow.tick(6_300L))
        assertEquals(none, flow.heard(6_800L, "Nein, anders", final = false))
        assertEquals(none, flow.speechEnded(7_000L))
        assertEquals(none, flow.heard(7_050L, "Nein, anders.", final = true))
        assertEquals(none, flow.tick(8_999L))
        assertEquals(work("Nein, anders.", Handover.SENTENCE_FINISHED), flow.tick(9_000L))
    }

    @Test fun theStopWordStopsTheAnswerAndTheConversationGoesOn() {
        val flow = speaking()
        // Anything else said meanwhile is not taken, and unfinished text is no command.
        assertEquals(none, flow.heard(6_000L, "Das ist ja interessant", final = true))
        assertEquals(none, flow.heard(6_200L, "Stopp", final = false))
        assertEquals(Phase.SPEAKING, flow.phase)
        assertEquals(listOf(Action.StopSpeaking(StopWhy.STOP_WORD)), flow.heard(6_500L, "Stopp!", final = true))
        assertEquals(Phase.LISTENING, flow.phase)
        assertEquals("", flow.turnText)
        assertEquals(Microphone.CLOSED, flow.microphone(6_949L))
        assertEquals(Microphone.OPEN, flow.microphone(6_950L))
        assertNull(flow.lastReason)
    }

    @Test fun whileWorkingOnlyTheStopWordCancels() {
        val flow = working()
        assertEquals(Microphone.MONITOR, flow.microphone(4_050L))
        assertEquals(none, flow.speechStarted(4_100L))
        assertEquals(none, flow.tick(4_500L))
        assertEquals(none, flow.speechEnded(4_600L))
        assertEquals(none, flow.heard(4_700L, "Moment", final = true))
        assertEquals(none, flow.heard(4_800L, "und dann noch Brot", final = true))
        assertEquals(Phase.WORKING, flow.phase)
        assertEquals(listOf(Action.CancelWork), flow.heard(4_900L, "Jarvis, stopp", final = true))
        assertEquals(Phase.LISTENING, flow.phase)
        assertEquals(Microphone.OPEN, flow.microphone(4_900L))
        // The late reply of the cancelled work is not waited for any more.
        assertEquals(none, flow.replySpeechStarted(5_000L))
        assertEquals(Phase.LISTENING, flow.phase)
    }

    @Test fun onlyWithTheOwnersSettingDoesSpeechCancelWork() {
        val flow = working(Features(speechCancelsWork = true))
        assertEquals(none, flow.speechStarted(4_100L))
        assertEquals(none, flow.tick(4_399L))
        assertEquals(listOf(Action.CancelWork), flow.tick(4_400L))
        assertEquals(Phase.HEARING, flow.phase)
    }

    @Test fun withoutBargeInTheMicrophoneIsClosedWhileTheAssistantTalksOrWorks() {
        val flow = working(Features(bargeIn = false))
        assertEquals(Microphone.CLOSED, flow.microphone(4_100L))
        assertEquals(none, flow.heard(4_200L, "Stopp", final = true))
        flow.replySpeechStarted(5_000L)
        assertEquals(Microphone.CLOSED, flow.microphone(6_000L))
        assertEquals(none, flow.speechStarted(6_000L))
        assertEquals(none, flow.tick(7_000L))
        assertEquals(none, flow.speechEnded(7_500L))
        assertEquals(none, flow.heard(7_600L, "Stopp", final = true))
        assertEquals(Phase.SPEAKING, flow.phase)
        // The tap always works.
        assertEquals(listOf(Action.StopSpeaking(StopWhy.OWNER_TAP)), flow.start(8_000L, byOwner = true))
        assertEquals(Phase.LISTENING, flow.phase)
        assertEquals(Microphone.OPEN, flow.microphone(8_000L))
    }

    @Test fun theMonitorDoesNotRunWithoutBound() {
        val flow = speaking()
        assertEquals(Microphone.MONITOR, flow.microphone(5_000L + DialogTiming.MAX_LISTEN_WINDOW_MS - 1L))
        assertEquals(Microphone.CLOSED, flow.microphone(5_000L + DialogTiming.MAX_LISTEN_WINDOW_MS))
        assertEquals(none, flow.speechStarted(5_000L + DialogTiming.MAX_LISTEN_WINDOW_MS))
        assertEquals(none, flow.heard(5_000L + DialogTiming.MAX_LISTEN_WINDOW_MS, "Stopp", final = true))
        assertEquals(Phase.SPEAKING, flow.phase)
    }

    // ------------------------------------------------------------------ rest and the wake word

    @Test fun pauseRestsAndTheWakeWordBringsAShortWindow() {
        val flow = started(Features(wakeWord = true))
        assertEquals(none, flow.say(1_000L, 1_400L, "Pause"))
        assertEquals(Phase.STANDBY, flow.phase)
        assertEquals(Reason.OWNER_PAUSE_WORD, flow.lastReason)
        assertEquals(Microphone.WAKE_WORD, flow.microphone(2_000L))
        // At rest nothing is taken as a turn, however long it lasts.
        assertEquals(none, flow.speechStarted(2_000L))
        assertEquals(none, flow.heard(2_500L, "Wie spät ist es?", final = true))
        assertEquals(none, flow.speechEnded(3_000L))
        assertEquals(none, flow.tick(500_000L))
        assertNull(flow.nextDeadlineMs(500_000L))
        assertEquals(Phase.STANDBY, flow.phase)
        assertEquals("", flow.turnText)

        assertEquals(listOf(Action.Acknowledge), flow.wakeWord(600_000L))
        assertEquals(Phase.LISTENING, flow.phase)
        assertEquals(Microphone.OPEN, flow.microphone(600_000L))
        assertEquals(608_000L, flow.nextDeadlineMs(600_000L))
        assertEquals(none, flow.tick(607_999L))
        // Nothing followed: back to rest without a word.
        assertEquals(none, flow.tick(608_000L))
        assertEquals(Phase.STANDBY, flow.phase)

        assertEquals(listOf(Action.Acknowledge), flow.wakeWord(700_000L))
        flow.say(700_500L, 701_500L, "Wie spät ist es?")
        assertEquals(work("Wie spät ist es?", Handover.SENTENCE_FINISHED), flow.tick(703_500L))
        flow.replySpeechStarted(704_000L)
        flow.replySpeechFinished(708_000L)
        // After a real exchange the full window applies, and its end is rest again, not off.
        assertEquals(828_450L, flow.nextDeadlineMs(708_000L))
        assertEquals(none, flow.tick(828_450L))
        assertEquals(Phase.STANDBY, flow.phase)
        assertEquals(Reason.SILENCE_WINDOW_USED_UP, flow.lastReason)
    }

    @Test fun withoutAWakeWordRestWaitsForATap() {
        val flow = started()
        assertEquals(none, flow.say(1_000L, 1_800L, "Gespräch beenden."))
        assertEquals(Phase.HALTED, flow.phase)
        assertEquals(Reason.OWNER_END_WORD, flow.lastReason)
        assertEquals(Microphone.CLOSED, flow.microphone(2_000L))
        assertEquals(none, flow.wakeWord(3_000L))
        assertEquals(none, flow.speechStarted(3_000L))
        assertEquals(none, flow.heard(3_500L, "Hallo?", final = true))
        assertEquals(none, flow.tick(10_000_000L))
        assertEquals(Phase.HALTED, flow.phase)
        // The stored "always listen" setting does not override the owner's "Gespräch beenden".
        assertEquals(none, flow.start(10_000_001L, byOwner = false))
        assertEquals(Phase.HALTED, flow.phase)
        assertEquals(none, flow.start(10_000_002L, byOwner = true))
        assertEquals(Phase.LISTENING, flow.phase)
        assertEquals(Microphone.OPEN, flow.microphone(10_000_002L))
    }

    @Test fun theWakeWordAlsoInterruptsTheReply() {
        val flow = speaking(Features(wakeWord = true))
        assertEquals(listOf(Action.StopSpeaking(StopWhy.WAKE_WORD)), flow.wakeWord(6_000L))
        assertEquals(Phase.LISTENING, flow.phase)
        assertEquals(Microphone.OPEN, flow.microphone(6_000L))
        // While the owner is listened to, the wake word changes nothing.
        assertEquals(none, flow.wakeWord(6_100L))
        assertEquals(Phase.LISTENING, flow.phase)
    }

    @Test fun offIsOffUntilTheOwnerOrTheStoredSettingStartsAgain() {
        val flow = speaking(Features(wakeWord = true))
        assertEquals(listOf(Action.StopSpeaking(StopWhy.ENDED)), flow.interrupt(Reason.OWNER_LONG_PRESS, 6_000L))
        assertEquals(Phase.OFF, flow.phase)
        assertEquals(Reason.OWNER_LONG_PRESS, flow.lastReason)
        assertEquals(Microphone.CLOSED, flow.microphone(6_000L))
        assertEquals(none, flow.wakeWord(7_000L))
        assertEquals(none, flow.heard(7_000L, "Hallo", final = true))
        assertEquals(none, flow.tick(1_000_000L))
        assertEquals(AnnounceSlot.NO, flow.announceSlot(1_000_000L))
        assertEquals(Phase.OFF, flow.phase)
        assertEquals(none, flow.start(1_000_001L, byOwner = false))
        assertEquals(Phase.LISTENING, flow.phase)
        assertNull(flow.lastReason)
    }

    // ------------------------------------------------------------------ every reason listening stops today

    @Test fun theTableOfReasonsNamesWhatTheModeDoesTodayAndWhatHappensInstead() {
        assertEquals(18, Reason.entries.size)
        assertEquals(setOf("OWNER_END_WORD", "OWNER_LONG_PRESS", "STOP_CONTROL", "BOT_DIALOG_OPENED", "SESSION_CHANGED",
            "RESEARCH_APPROVAL_CHANGED", "MICROPHONE_DENIED", "HEAT_MEASUREMENT", "ACTIVITY_DESTROYED"),
            Reason.entries.filter { it.today == Today.MODE_OFF }.map { it.name }.toSet())
        // What ends the hands-free mode today but must not end a continuous conversation.
        assertEquals(setOf(Reason.STOP_CONTROL, Reason.REPLY_INTERRUPTED),
            Reason.entries.filter { it.handling == Handling.KEEP_LISTENING }.toSet())
        // What pauses it until a tap today and comes back by itself here.
        assertEquals(setOf(Reason.APPROVAL_PENDING, Reason.WINDOW_FOCUS_LOST, Reason.DRAFT_PENDING, Reason.SEND_REJECTED,
            Reason.BACKGROUND), Reason.entries.filter { it.handling == Handling.HOLD_UNTIL_CLEARED }.toSet())
        assertEquals(setOf(Reason.RECOGNISER_FAILED), Reason.entries.filter { it.handling == Handling.NEEDS_OWNER }.toSet())
    }

    @Test fun everyReasonHasADefinedOutcomeFromEveryPhase() {
        var checked = 0
        for (phase in Phase.entries) for (reason in Reason.entries) {
            val flow = flowIn(phase)
            val label = "$reason in $phase"
            val talking = phase == Phase.SPEAKING || phase == Phase.PROMPTING
            val stop = if (talking) listOf(Action.StopSpeaking(StopWhy.ENDED)) else none
            val actions = flow.interrupt(reason, 10_000L)
            checked++
            if (phase == Phase.OFF) {
                assertEquals(label, none, actions)
                assertEquals(label, Phase.OFF, flow.phase)
                assertEquals(label, Microphone.CLOSED, flow.microphone(10_000L))
                assertEquals(label, reason.handling == Handling.HOLD_UNTIL_CLEARED, reason in flow.suspendedBy)
                continue
            }
            assertEquals(label, reason, flow.lastReason)
            when (reason.handling) {
                Handling.OFF -> {
                    assertEquals(label, stop, actions)
                    assertEquals(label, Phase.OFF, flow.phase)
                    assertEquals(label, Microphone.CLOSED, flow.microphone(10_000L))
                }
                Handling.REST -> {
                    assertEquals(label, stop, actions)
                    assertEquals(label, if (phase == Phase.STANDBY) Phase.STANDBY else Phase.HALTED, flow.phase)
                    assertEquals(label, if (phase == Phase.STANDBY) Microphone.WAKE_WORD else Microphone.CLOSED,
                        flow.microphone(10_000L))
                    assertEquals(label, "", flow.turnText)
                    assertNull(label, flow.awaiting)
                }
                Handling.KEEP_LISTENING -> {
                    val stopControl = reason == Reason.STOP_CONTROL
                    when (phase) {
                        Phase.SPEAKING, Phase.PROMPTING -> {
                            assertEquals(label, if (stopControl) stop else none, actions)
                            assertEquals(label, Phase.LISTENING, flow.phase)
                            assertEquals(label, Microphone.CLOSED, flow.microphone(10_449L))
                            assertEquals(label, Microphone.OPEN, flow.microphone(10_450L))
                        }
                        Phase.WORKING -> {
                            assertEquals(label, if (stopControl) listOf(Action.CancelWork) else none, actions)
                            assertEquals(label, if (stopControl) Phase.LISTENING else Phase.WORKING, flow.phase)
                        }
                        Phase.LISTENING, Phase.HEARING, Phase.PAUSE -> {
                            assertEquals(label, none, actions)
                            assertEquals(label, if (stopControl) Phase.LISTENING else phase, flow.phase)
                            if (stopControl) assertEquals(label, "", flow.turnText)
                        }
                        else -> {
                            assertEquals(label, none, actions)
                            assertEquals(label, phase, flow.phase)
                        }
                    }
                }
                Handling.HOLD_UNTIL_CLEARED -> {
                    assertEquals(label, none, actions)
                    assertEquals(label, setOf(reason), flow.suspendedBy)
                    val notTaken = phase == Phase.WORKING && (reason == Reason.SEND_REJECTED || reason == Reason.DRAFT_PENDING)
                    val expected = when (phase) {
                        Phase.LISTENING, Phase.HEARING, Phase.PAUSE -> Phase.HALTED
                        Phase.WORKING -> if (notTaken) Phase.HALTED else Phase.WORKING
                        else -> phase
                    }
                    assertEquals(label, expected, flow.phase)
                    // Whatever arrives while it lasts: the microphone is closed and nothing is taken.
                    assertEquals(label, Microphone.CLOSED, flow.microphone(10_000L))
                    assertEquals(label, none, flow.speechStarted(10_100L))
                    assertEquals(label, none, flow.heard(10_200L, "Ja", final = true))
                    assertEquals(label, none, flow.heard(10_200L, "Stopp", final = true))
                    assertEquals(label, none, flow.speechEnded(10_300L))
                    assertEquals(label, none, flow.wakeWord(10_350L))
                    assertEquals(label, none, flow.tick(10_400L))
                    assertNull(label, flow.nextDeadlineMs(10_400L))
                    assertEquals(label, Microphone.CLOSED, flow.microphone(10_400L))
                    assertEquals(label, expected, flow.phase)
                    assertEquals(label, AnnounceSlot.LATER, flow.announceSlot(10_400L))
                    // It comes back by itself when the cause is over.
                    assertEquals(label, none, flow.cleared(reason, 10_500L))
                    assertTrue(label, flow.suspendedBy.isEmpty())
                    val back = when (phase) {
                        Phase.LISTENING, Phase.HEARING, Phase.PAUSE -> Microphone.OPEN
                        Phase.WORKING -> if (notTaken) Microphone.OPEN else Microphone.MONITOR
                        Phase.SPEAKING, Phase.PROMPTING -> Microphone.MONITOR
                        Phase.STANDBY -> Microphone.WAKE_WORD
                        else -> Microphone.CLOSED
                    }
                    assertEquals(label, back, flow.microphone(10_500L))
                }
                Handling.NEEDS_OWNER -> {
                    assertEquals(label, none, actions)
                    when (phase) {
                        Phase.PROMPTING -> flow.promptFinished(10_500L)
                        Phase.WORKING -> flow.replyWithoutSpeech(10_500L)
                        Phase.SPEAKING -> flow.replySpeechFinished(10_500L)
                        else -> Unit
                    }
                    assertEquals(label, Phase.HALTED, flow.phase)
                    assertEquals(label, Microphone.CLOSED, flow.microphone(10_600L))
                    assertEquals(label, none, flow.wakeWord(10_700L))
                    assertEquals(label, none, flow.tick(10_000_000L))
                    assertEquals(label, Phase.HALTED, flow.phase)
                    assertEquals(label, none, flow.start(10_000_100L, byOwner = true))
                    assertEquals(label, Microphone.OPEN, flow.microphone(10_000_100L))
                }
            }
            // And wherever it ended: left alone, the dialogue comes to rest in bounded time.
            val rest = leftAlone(flow, 10_001_000L)
            assertTrue(label, rest - 10_001_000L <= 20 * 60_000L)
            assertNotEquals(label, Microphone.OPEN, flow.microphone(rest))
        }
        assertEquals(Phase.entries.size * Reason.entries.size, checked)
    }

    // ------------------------------------------------------------------ approval prompts and other suspensions

    @Test fun whileAnApprovalIsOpenNoSpokenWordIsTakenAndNoneSurvivesIt() {
        val flow = started()
        flow.say(1_000L, 2_000L, "Lösch die Datei.")
        assertEquals(work("Lösch die Datei.", Handover.SENTENCE_FINISHED), flow.tick(4_000L))
        // The normal path raised its approval prompt.
        assertEquals(none, flow.interrupt(Reason.APPROVAL_PENDING, 4_500L))
        assertEquals(Phase.WORKING, flow.phase)
        assertEquals(Microphone.CLOSED, flow.microphone(4_500L))
        assertEquals(none, flow.speechStarted(5_000L))
        assertEquals(none, flow.heard(5_200L, "Ja", final = true))
        assertEquals(none, flow.heard(5_300L, "Ja, mach das.", final = true))
        assertEquals(none, flow.speechEnded(5_400L))
        assertEquals(none, flow.replyWithoutSpeech(6_000L))
        assertEquals(Phase.HALTED, flow.phase)
        assertEquals(none, flow.heard(6_500L, "Ja", final = true))
        assertEquals(none, flow.tick(7_000L))
        // Not even a tap opens the microphone over the prompt.
        assertEquals(none, flow.start(7_000L, byOwner = true))
        assertEquals(Phase.HALTED, flow.phase)
        assertEquals(Microphone.CLOSED, flow.microphone(7_000L))
        assertEquals(AnnounceSlot.LATER, flow.announceSlot(7_000L))
        assertEquals("", flow.turnText)

        assertEquals(none, flow.cleared(Reason.APPROVAL_PENDING, 8_000L))
        assertEquals(Phase.LISTENING, flow.phase)
        assertEquals(Microphone.OPEN, flow.microphone(8_000L))
        assertEquals("", flow.turnText)
        assertNull(flow.awaiting)
        // Nothing said during the prompt turns up later.
        assertEquals(none, flow.tick(20_000L))
    }

    @Test fun anApprovalThatOpenedWhileTheDialogueWasOffStillKeepsTheMicrophoneClosed() {
        val flow = DialogFlow()
        assertEquals(none, flow.interrupt(Reason.APPROVAL_PENDING, 0L))
        assertEquals(setOf(Reason.APPROVAL_PENDING), flow.suspendedBy)
        assertEquals(none, flow.start(100L, byOwner = false))
        assertEquals(Phase.OFF, flow.phase)
        assertEquals(none, flow.start(200L, byOwner = true))
        assertEquals(Phase.HALTED, flow.phase)
        assertEquals(Microphone.CLOSED, flow.microphone(200L))
        assertEquals(none, flow.heard(250L, "Ja", final = true))
        assertEquals(none, flow.cleared(Reason.APPROVAL_PENDING, 300L))
        assertEquals(Phase.LISTENING, flow.phase)
        assertEquals(Microphone.OPEN, flow.microphone(300L))
        // Clearing something that was never reported changes nothing.
        assertEquals(none, flow.cleared(Reason.WINDOW_FOCUS_LOST, 400L))
        assertEquals(Phase.LISTENING, flow.phase)
    }

    @Test fun twoCausesAtOnceBothHaveToEnd() {
        val flow = started()
        flow.interrupt(Reason.APPROVAL_PENDING, 1_000L)
        flow.interrupt(Reason.WINDOW_FOCUS_LOST, 1_100L)
        flow.interrupt(Reason.WINDOW_FOCUS_LOST, 1_200L)
        assertEquals(setOf(Reason.APPROVAL_PENDING, Reason.WINDOW_FOCUS_LOST), flow.suspendedBy)
        flow.cleared(Reason.WINDOW_FOCUS_LOST, 2_000L)
        assertEquals(Phase.HALTED, flow.phase)
        assertEquals(Microphone.CLOSED, flow.microphone(2_000L))
        assertEquals(none, flow.cleared(Reason.WINDOW_FOCUS_LOST, 2_100L))
        flow.cleared(Reason.APPROVAL_PENDING, 3_000L)
        assertEquals(Phase.LISTENING, flow.phase)
        assertEquals(Microphone.OPEN, flow.microphone(3_000L))
    }

    @Test fun wordsFromBeforeAShortSuspensionGetAFreshThinkPause() {
        val flow = started()
        flow.say(1_000L, 2_000L, "Schreib Peter dass ich")
        assertEquals(none, flow.interrupt(Reason.WINDOW_FOCUS_LOST, 2_500L))
        assertEquals(Phase.HALTED, flow.phase)
        assertEquals("Schreib Peter dass ich", flow.turnText)
        assertEquals(none, flow.tick(10_000L))
        // Exactly at the limit it still resumes.
        assertEquals(none, flow.cleared(Reason.WINDOW_FOCUS_LOST, 17_500L))
        assertEquals(Phase.PAUSE, flow.phase)
        assertEquals(20_500L, flow.nextDeadlineMs(17_500L))
        assertEquals(none, flow.tick(20_499L))
        assertEquals(work("Schreib Peter dass ich", Handover.SILENCE), flow.tick(20_500L))
    }

    @Test fun wordsFromBeforeALongSuspensionAreNotSentAfterIt() {
        val flow = started()
        flow.speechStarted(1_000L)
        flow.heard(1_500L, "Schreib Peter dass ich", final = false)
        assertEquals(none, flow.interrupt(Reason.APPROVAL_PENDING, 2_500L))
        assertEquals("Schreib Peter dass ich", flow.turnText)
        assertEquals(none, flow.cleared(Reason.APPROVAL_PENDING, 17_501L))
        assertEquals(Phase.LISTENING, flow.phase)
        assertEquals("", flow.turnText)
        assertEquals(none, flow.tick(60_000L))
    }

    @Test fun aShortAbsenceResumesAndALongOneNeedsTheOwner() {
        val short = started()
        short.interrupt(Reason.BACKGROUND, 5_000L)
        assertEquals(Microphone.CLOSED, short.microphone(5_000L))
        short.cleared(Reason.BACKGROUND, 5_000L + DialogTiming.BACKGROUND_GRACE_MS)
        assertEquals(Phase.LISTENING, short.phase)

        val long = started()
        long.interrupt(Reason.BACKGROUND, 5_000L)
        long.cleared(Reason.BACKGROUND, 5_001L + DialogTiming.BACKGROUND_GRACE_MS)
        assertEquals(Phase.HALTED, long.phase)
        assertEquals(Reason.BACKGROUND, long.lastReason)
        assertEquals(Microphone.CLOSED, long.microphone(30_000L))
        assertEquals(none, long.tick(10_000_000L))
        assertEquals(none, long.start(10_000_001L, byOwner = true))
        assertEquals(Phase.LISTENING, long.phase)

        // With a wake word a long absence ends at rest, not with an open microphone.
        val rest = started(Features(wakeWord = true))
        rest.interrupt(Reason.BACKGROUND, 5_000L)
        rest.cleared(Reason.BACKGROUND, 60_000L)
        assertEquals(Phase.STANDBY, rest.phase)

        // During a reply: it is finished, and then the owner is needed.
        val talking = speaking()
        assertEquals(none, talking.interrupt(Reason.BACKGROUND, 6_000L))
        assertEquals(Phase.SPEAKING, talking.phase)
        assertEquals(Microphone.CLOSED, talking.microphone(6_000L))
        talking.cleared(Reason.BACKGROUND, 40_000L)
        assertEquals(Phase.SPEAKING, talking.phase)
        talking.replySpeechFinished(41_000L)
        assertEquals(Phase.HALTED, talking.phase)
        assertEquals(Reason.BACKGROUND, talking.lastReason)
    }

    // ------------------------------------------------------------------ limits and hostile input

    @Test fun aTurnEndsAfterTwoMinutesEvenWhileTheOwnerIsStillTalking() {
        val flow = started()
        flow.speechStarted(1_000L)
        flow.heard(2_000L, "und dann und dann", final = false)
        assertEquals(121_000L, flow.nextDeadlineMs(2_000L))
        assertEquals(none, flow.tick(120_999L))
        assertEquals(Microphone.OPEN, flow.microphone(120_999L))
        // Even without a tick the microphone does not stay open beyond the limit.
        assertEquals(Microphone.CLOSED, flow.microphone(121_000L))
        assertEquals(work("und dann und dann", Handover.TURN_LIMIT), flow.tick(121_000L))
    }

    @Test fun aListeningWindowThatNobodyTicksClosesTheMicrophoneByItself() {
        val flow = started()
        assertEquals(Microphone.OPEN, flow.microphone(119_999L))
        assertEquals(Microphone.CLOSED, flow.microphone(120_000L))
        assertEquals(Microphone.CLOSED, flow.microphone(Long.MAX_VALUE))
        // Events after the end of the window are not taken either.
        assertEquals(none, flow.speechStarted(120_000L))
        assertEquals(none, flow.heard(120_001L, "Hallo.", final = true))
        assertEquals(Phase.LISTENING, flow.phase)
        assertEquals(none, flow.tick(120_002L))
        assertEquals(Phase.HALTED, flow.phase)
    }

    @Test fun aTurnNeverGrowsBeyondFourThousandCharacters() {
        val flow = started()
        flow.speechStarted(1_000L)
        assertEquals(none, flow.heard(1_100L, "a".repeat(1_999) + ".", final = true))
        assertEquals(Phase.HEARING, flow.phase)
        val handed = flow.heard(1_200L, "b".repeat(2_000), final = true)
        val start = handed.single() as Action.StartWork
        assertEquals(DialogTiming.MAX_TURN_CHARACTERS, start.text.length)
        assertEquals(Handover.TURN_LIMIT, start.why)
        assertTrue(start.truncated)
        assertTrue(start.text.startsWith("a".repeat(1_999) + ". b"))
        assertEquals(Phase.WORKING, flow.phase)

        // An exact fit is handed over at once as well, and is not marked as cut.
        val exact = started()
        exact.speechStarted(1_000L)
        exact.heard(1_100L, "a".repeat(2_000), final = true)
        val full = exact.heard(1_200L, "b".repeat(1_999), final = true).single() as Action.StartWork
        assertEquals(DialogTiming.MAX_TURN_CHARACTERS, full.text.length)
        assertFalse(full.truncated)
    }

    @Test fun anOversizedPieceIsCutAndMarked() {
        val flow = started()
        flow.speechStarted(1_000L)
        assertEquals(none, flow.heard(1_100L, "x".repeat(1_000_000), final = false))
        assertEquals(DialogTiming.MAX_PIECE_CHARACTERS, flow.turnText.length)
        assertEquals(none, flow.heard(1_200L, "x".repeat(1_000_000), final = true))
        assertEquals(DialogTiming.MAX_PIECE_CHARACTERS, flow.turnText.length)
        flow.speechEnded(1_500L)
        val start = flow.tick(4_500L).single() as Action.StartWork
        assertEquals(DialogTiming.MAX_PIECE_CHARACTERS, start.text.length)
        assertTrue(start.truncated)
        assertEquals(Handover.SILENCE, start.why)
    }

    @Test fun controlCharactersNeverReachTheTurn() {
        val flow = started()
        flow.speechStarted(1_000L)
        flow.speechEnded(2_000L)
        flow.heard(2_050L, "\u0000Wie\u0007spät\nist\tes?\u001B[2J", final = true)
        val start = flow.tick(5_000L).single() as Action.StartWork
        assertEquals("Wie spät ist es? [2J", start.text)
        assertFalse(start.text.any { it.isISOControl() })
        // Only control characters and blanks: no words at all.
        val empty = started()
        empty.speechStarted(1_000L)
        empty.speechEnded(2_000L)
        assertEquals(none, empty.heard(2_050L, "\u0000\n\t  ", final = true))
        assertEquals("", empty.turnText)
        assertEquals(listOf(Action.Say(Prompt.REPEAT)), empty.tick(5_000L))
    }

    @Test fun aClockThatRunsBackwardsEndsTheWaitInsteadOfProlongingIt() {
        val flow = DialogFlow()
        flow.start(1_000_000L, byOwner = true)
        flow.say(1_001_000L, 1_002_000L, "Hallo.")
        assertEquals(work("Hallo.", Handover.TURN_LIMIT), flow.tick(5L))
        assertEquals(Phase.WORKING, flow.phase)

        val listening = DialogFlow()
        listening.start(1_000_000L, byOwner = true)
        assertEquals(Microphone.CLOSED, listening.microphone(5L))
        assertEquals(none, listening.speechStarted(5L))
        assertEquals(Phase.LISTENING, listening.phase)
    }

    @Test fun extremeTimesDoNotOverflow() {
        val late = DialogFlow()
        late.start(Long.MAX_VALUE - 5L, byOwner = true)
        assertEquals(Microphone.OPEN, late.microphone(Long.MAX_VALUE - 5L))
        assertEquals(Long.MAX_VALUE, late.nextDeadlineMs(Long.MAX_VALUE - 5L))
        late.speechStarted(Long.MAX_VALUE - 4L)
        late.speechEnded(Long.MAX_VALUE - 3L)
        late.heard(Long.MAX_VALUE - 2L, "Hallo.", final = true)
        assertEquals(none, late.tick(Long.MAX_VALUE))
        assertEquals(Phase.PAUSE, late.phase)

        val early = DialogFlow()
        early.start(Long.MIN_VALUE, byOwner = true)
        early.speechStarted(Long.MIN_VALUE + 1L)
        early.heard(Long.MIN_VALUE + 2L, "Hallo", final = false)
        // The difference overflows: it counts as an expired limit, not as a negative wait.
        assertEquals(work("Hallo", Handover.TURN_LIMIT), early.tick(Long.MAX_VALUE))
    }

    // ------------------------------------------------------------------ announcements ("darf ich stören?")

    @Test fun theSlotForAnAnnouncementIsOnlyWhereNobodyTalksOrOwesAnAnswer() {
        assertEquals(AnnounceSlot.NO, DialogFlow().announceSlot(0L))
        val flow = started()
        assertEquals(AnnounceSlot.NOW, flow.announceSlot(500L))
        flow.speechStarted(1_000L)
        assertEquals(AnnounceSlot.LATER, flow.announceSlot(1_500L))
        flow.speechEnded(2_000L)
        flow.heard(2_050L, "Wie spät ist es?", final = true)
        // The owner's thinking pause is the owner's.
        assertEquals(AnnounceSlot.LATER, flow.announceSlot(3_000L))
        assertFalse(flow.announcementStarted(3_000L))
        flow.tick(4_000L)
        assertEquals(AnnounceSlot.LATER, flow.announceSlot(4_100L))
        flow.replySpeechStarted(5_000L)
        assertEquals(AnnounceSlot.LATER, flow.announceSlot(6_000L))
        flow.replySpeechFinished(9_000L)
        // Not into the tail of the own voice, then yes.
        assertEquals(AnnounceSlot.LATER, flow.announceSlot(9_449L))
        assertEquals(AnnounceSlot.NOW, flow.announceSlot(9_450L))
        assertEquals(AnnounceSlot.NOW, flowIn(Phase.STANDBY).announceSlot(10_000L))
        assertEquals(AnnounceSlot.NOW, flowIn(Phase.HALTED).announceSlot(10_000L))
        assertEquals(AnnounceSlot.LATER, flowIn(Phase.PROMPTING).announceSlot(10_000L))
    }

    @Test fun anAnnouncementInsideTheWindowDoesNotProlongListening() {
        val flow = started()
        assertTrue(flow.announcementStarted(10_000L))
        assertEquals(Phase.PROMPTING, flow.phase)
        assertEquals(Microphone.MONITOR, flow.microphone(10_500L))
        assertFalse(flow.announcementStarted(10_500L))
        assertEquals(none, flow.promptFinished(13_000L))
        assertEquals(Phase.LISTENING, flow.phase)
        assertNull(flow.awaiting)
        assertEquals(0, flow.asksInARow)
        assertEquals(Microphone.CLOSED, flow.microphone(13_449L))
        assertEquals(Microphone.OPEN, flow.microphone(13_450L))
        assertEquals(120_000L, flow.nextDeadlineMs(13_000L))
        assertEquals(none, flow.tick(120_000L))
        assertEquals(Phase.HALTED, flow.phase)

        // Shortly before the end of the window the owner still gets eight seconds to answer.
        val late = started()
        assertTrue(late.announcementStarted(119_000L))
        late.promptFinished(121_000L)
        assertEquals(129_450L, late.nextDeadlineMs(121_000L))
        assertEquals(Microphone.OPEN, late.microphone(129_449L))
        assertEquals(Microphone.CLOSED, late.microphone(129_450L))
    }

    @Test fun announcementsCannotKeepTheMicrophoneOpenBeyondTheHardLimit() {
        val flow = started()
        var lastOpen = -1L
        var spoken = 0
        var t = 1_000L
        while (t < 2_000_000L) {
            if (flow.announcementStarted(t)) {
                spoken++
                flow.promptFinished(t + 2_000L)
            }
            flow.tick(t + 2_500L)
            if (flow.microphone(t + 2_500L) == Microphone.OPEN) lastOpen = t + 2_500L
            t += 5_000L
        }
        // Announcements go on at rest (with a closed microphone); only the one that fell between the end of the
        // window and the tick that noticed it had to wait.
        assertTrue("spoken $spoken", spoken in 395..400)
        assertEquals(Phase.HALTED, flow.phase)
        assertTrue("last open at $lastOpen", lastOpen in 500_000L..(DialogTiming.MAX_LISTEN_WINDOW_MS + 10_000L))
    }

    @Test fun anAnnouncementAtRestDoesNotTurnRoomTalkIntoATurn() {
        val flow = flowIn(Phase.STANDBY)
        assertTrue(flow.announcementStarted(10_000L))
        assertEquals(Microphone.WAKE_WORD, flow.microphone(10_100L))
        assertEquals(none, flow.speechStarted(10_400L))
        assertEquals(none, flow.tick(11_000L))
        assertEquals(none, flow.heard(11_200L, "ich komme gleich", final = true))
        assertEquals(none, flow.heard(11_300L, "Stopp", final = true))
        assertEquals(none, flow.speechEnded(11_500L))
        assertEquals(Phase.PROMPTING, flow.phase)
        assertEquals(none, flow.promptFinished(13_000L))
        // A short window to answer, then rest again.
        assertEquals(Phase.LISTENING, flow.phase)
        assertEquals(21_450L, flow.nextDeadlineMs(13_000L))
        assertEquals(none, flow.tick(21_450L))
        assertEquals(Phase.STANDBY, flow.phase)

        val silent = started(Features(wakeWord = true, answerAfterAnnouncement = false))
        silent.interrupt(Reason.OWNER_PAUSE_WORD, 1_000L)
        assertTrue(silent.announcementStarted(10_000L))
        silent.promptFinished(13_000L)
        assertEquals(Phase.STANDBY, silent.phase)

        // The wake word or the stop button end it; only the wake word opens the microphone.
        val woken = flowIn(Phase.STANDBY)
        woken.announcementStarted(10_000L)
        assertEquals(listOf(Action.StopSpeaking(StopWhy.WAKE_WORD)), woken.wakeWord(11_000L))
        assertEquals(Phase.LISTENING, woken.phase)
        val stopped = flowIn(Phase.STANDBY)
        stopped.announcementStarted(10_000L)
        assertEquals(listOf(Action.StopSpeaking(StopWhy.ENDED)), stopped.interrupt(Reason.STOP_CONTROL, 11_000L))
        assertEquals(Phase.STANDBY, stopped.phase)
    }

    @Test fun anAnnouncementWhileTheOwnerHasToTapKeepsTheMicrophoneClosed() {
        val flow = flowIn(Phase.HALTED)
        assertTrue(flow.announcementStarted(10_000L))
        assertEquals(Microphone.CLOSED, flow.microphone(10_500L))
        assertEquals(none, flow.speechStarted(10_500L))
        assertEquals(none, flow.heard(10_600L, "Ja", final = true))
        assertEquals(none, flow.promptFinished(13_000L))
        assertEquals(Phase.HALTED, flow.phase)
        assertEquals(Microphone.CLOSED, flow.microphone(13_500L))
        assertEquals(none, flow.tick(10_000_000L))
        assertEquals(Phase.HALTED, flow.phase)
    }

    // ------------------------------------------------------------------ questions asked by the caller

    private fun askedBack(kind: Prompt): DialogFlow = started().also {
        it.say(1_000L, 2_000L, "Ruf Peter an.")
        assertEquals(work("Ruf Peter an.", Handover.SENTENCE_FINISHED), it.tick(4_000L))
        assertEquals(listOf(Action.Say(kind)), it.ask(kind, 4_100L))
        assertEquals(Phase.PROMPTING, it.phase)
        assertEquals(1, it.asksInARow)
    }

    @Test fun yesToAReadBackThatWasHeardToItsEndConfirmsExactlyThatText() {
        val flow = askedBack(Prompt.CONFIRM_HEARD)
        flow.promptFinished(7_000L)
        assertEquals(Prompt.CONFIRM_HEARD, flow.awaiting)
        assertEquals(work("Ruf Peter an.", Handover.OWNER_CONFIRMED, confirmed = true, answerTo = Prompt.CONFIRM_HEARD),
            flow.say(8_000L, 8_300L, "Ja."))
    }

    @Test fun noToAReadBackDropsItAndALaterYesConfirmsNothing() {
        val flow = askedBack(Prompt.CONFIRM_HEARD)
        flow.promptFinished(7_000L)
        assertEquals(none, flow.say(8_000L, 8_300L, "Nein."))
        assertEquals(Phase.LISTENING, flow.phase)
        assertNull(flow.awaiting)
        assertEquals(none, flow.say(9_000L, 9_300L, "Ja."))
        assertEquals(work("Ja.", Handover.SENTENCE_FINISHED), flow.tick(11_300L))
    }

    @Test fun aCorrectionReplacesTheReadBackAndAYesAfterItIsOnlyAWord() {
        val flow = askedBack(Prompt.CONFIRM_HEARD)
        flow.promptFinished(7_000L)
        assertEquals(none, flow.say(8_000L, 9_000L, "Nein, ruf Paul an."))
        assertEquals(none, flow.say(9_500L, 9_800L, "Ja."))
        assertEquals(work("Nein, ruf Paul an. Ja.", Handover.SENTENCE_FINISHED, answerTo = Prompt.CONFIRM_HEARD),
            flow.tick(11_800L))
    }

    @Test fun yesOverAReadBackThatWasCutOffConfirmsNothing() {
        val flow = askedBack(Prompt.CONFIRM_HEARD)
        // The owner talks over the read-back before it ended.
        assertEquals(listOf(Action.DuckSpeech), flow.speechStarted(5_000L))
        assertEquals(listOf(Action.StopSpeaking(StopWhy.BARGE_IN)), flow.speechEnded(5_400L))
        assertEquals(Prompt.CONFIRM_HEARD, flow.awaiting)
        // It is read back once more instead of being taken as confirmed.
        assertEquals(listOf(Action.Say(Prompt.CONFIRM_HEARD)), flow.heard(5_450L, "Ja, passt.", final = true))
        assertEquals(2, flow.asksInARow)
        // Cut off again, and the questions are used up: nothing is confirmed, nothing is done.
        assertEquals(listOf(Action.StopSpeaking(StopWhy.OWNER_TAP)), flow.start(6_000L, byOwner = true))
        assertEquals(none, flow.say(6_500L, 6_800L, "Ja."))
        assertEquals(Phase.LISTENING, flow.phase)
        assertNull(flow.awaiting)
        assertEquals(none, flow.tick(60_000L))
        assertEquals(Phase.LISTENING, flow.phase)

        // Heard to its end the second time, the yes counts.
        val second = askedBack(Prompt.CONFIRM_HEARD)
        second.speechStarted(5_000L)
        second.speechEnded(5_400L)
        assertEquals(listOf(Action.Say(Prompt.CONFIRM_HEARD)), second.heard(5_450L, "Ja.", final = true))
        second.promptFinished(8_000L)
        assertEquals(work("Ruf Peter an.", Handover.OWNER_CONFIRMED, confirmed = true, answerTo = Prompt.CONFIRM_HEARD),
            second.say(9_000L, 9_300L, "Genau."))
    }

    @Test fun theAnswerToAMissingDetailIsHandedOverAsAnAnswer() {
        val flow = askedBack(Prompt.MISSING)
        flow.promptFinished(6_000L)
        assertEquals(12_450L, flow.nextDeadlineMs(6_000L))
        assertEquals(none, flow.say(7_000L, 8_000L, "Den Huber."))
        assertEquals(work("Den Huber.", Handover.SENTENCE_FINISHED, answerTo = Prompt.MISSING), flow.tick(10_000L))
    }

    @Test fun anUnansweredQuestionOfTheCallerDoesNothing() {
        val flow = askedBack(Prompt.MISSING)
        flow.promptFinished(6_000L)
        assertEquals(none, flow.tick(12_449L))
        assertEquals(none, flow.tick(12_450L))
        assertNull(flow.awaiting)
        assertEquals(Phase.LISTENING, flow.phase)
        // A yes that comes after the question has lapsed is an ordinary word.
        val lapsed = askedBack(Prompt.CONFIRM_HEARD)
        lapsed.promptFinished(6_000L)
        lapsed.tick(12_450L)
        assertEquals(none, lapsed.say(13_000L, 13_300L, "Ja."))
        assertEquals(work("Ja.", Handover.SENTENCE_FINISHED), lapsed.tick(15_300L))
    }

    @Test fun theCallerCannotAskMoreOftenThanAllowed() {
        val flow = askedBack(Prompt.MISSING)
        flow.promptFinished(5_000L)
        flow.say(6_000L, 7_000L, "Peter.")
        assertEquals(work("Peter.", Handover.SENTENCE_FINISHED, answerTo = Prompt.MISSING), flow.tick(9_000L))
        assertEquals(listOf(Action.Say(Prompt.CONFIRM_HEARD)), flow.ask(Prompt.CONFIRM_HEARD, 9_100L))
        assertEquals(2, flow.asksInARow)
        flow.promptFinished(11_000L)
        assertEquals(work("Peter.", Handover.OWNER_CONFIRMED, confirmed = true, answerTo = Prompt.CONFIRM_HEARD),
            flow.say(12_000L, 12_300L, "Ja."))
        // Used up: the third question is refused and the caller decides without it.
        assertEquals(none, flow.ask(Prompt.MISSING, 12_400L))
        assertEquals(Phase.WORKING, flow.phase)
        assertEquals(2, flow.asksInARow)
        assertEquals(none, flow.ask(Prompt.NOTICE, 12_400L))
        flow.replySpeechStarted(13_000L)
        assertEquals(0, flow.asksInARow)
        // Outside of work there is nothing to ask about.
        assertEquals(none, flow.ask(Prompt.REPEAT, 13_100L))
        assertEquals(none, started().ask(Prompt.REPEAT, 100L))
        assertEquals(none, DialogFlow().ask(Prompt.REPEAT, 100L))
    }

    @Test fun aCheckAskedByTheCallerKeepsTheWordsSoTheOwnerCanGoOn() {
        val flow = started(Features(askBack = false))
        flow.say(1_000L, 2_000L, "Schreib Peter dass")
        assertEquals(work("Schreib Peter dass", Handover.UNANSWERED_CHECK), flow.tick(8_000L))
        assertEquals(listOf(Action.Say(Prompt.CHECK_FINISHED)), flow.ask(Prompt.CHECK_FINISHED, 8_100L))
        assertEquals("Schreib Peter dass", flow.turnText)
        flow.promptFinished(9_000L)
        assertEquals(none, flow.say(10_000L, 11_000L, "ich später komme."))
        assertEquals(work("Schreib Peter dass ich später komme.", Handover.SENTENCE_FINISHED), flow.tick(13_000L))

        val yes = started(Features(askBack = false))
        yes.say(1_000L, 2_000L, "Schreib Peter dass")
        yes.tick(8_000L)
        yes.ask(Prompt.CHECK_FINISHED, 8_100L)
        yes.promptFinished(9_000L)
        assertEquals(work("Schreib Peter dass", Handover.OWNER_CONFIRMED, answerTo = Prompt.CHECK_FINISHED),
            yes.say(10_000L, 10_300L, "Ja, das war alles."))
    }

    @Test fun warteOverTheCheckKeepsTheWords() {
        val flow = flowIn(Phase.PROMPTING)
        assertEquals(listOf(Action.StopSpeaking(StopWhy.STOP_WORD)), flow.heard(8_600L, "Warte!", final = true))
        assertEquals(Phase.PAUSE, flow.phase)
        assertEquals("Schreib Peter dass", flow.turnText)
        assertEquals(28_600L, flow.nextDeadlineMs(8_600L))
        // "Stopp" over the same question drops the turn.
        val stop = flowIn(Phase.PROMPTING)
        assertEquals(listOf(Action.StopSpeaking(StopWhy.STOP_WORD)), stop.heard(8_600L, "Stopp", final = true))
        assertEquals(Phase.LISTENING, stop.phase)
        assertEquals("", stop.turnText)
    }

    // ------------------------------------------------------------------ other ways in

    @Test fun aTypedRequestIsAwaitedLikeASpokenOneSoTheOwnVoiceIsNoTurn() {
        val flow = started()
        assertTrue(flow.workStarted(1_000L))
        assertEquals(Phase.WORKING, flow.phase)
        assertEquals(Microphone.MONITOR, flow.microphone(1_000L))
        flow.replySpeechStarted(2_000L)
        assertEquals(none, flow.heard(2_500L, "Das Wetter wird schön.", final = true))
        assertEquals("", flow.turnText)
        flow.replySpeechFinished(5_000L)
        assertEquals(Phase.LISTENING, flow.phase)

        // A half-spoken turn is dropped when the owner sends something typed instead.
        val half = flowIn(Phase.PAUSE)
        assertTrue(half.workStarted(9_500L))
        assertEquals("", half.turnText)
        // At rest, suspended or off the dialogue does not take part.
        for (phase in listOf(Phase.OFF, Phase.STANDBY, Phase.HALTED, Phase.WORKING, Phase.SPEAKING, Phase.PROMPTING)) {
            val other = flowIn(phase)
            assertFalse("$phase", other.workStarted(10_000L))
            assertEquals(phase, other.phase)
        }
    }

    @Test fun theBareNameIsAnAddressNotARequest() {
        val flow = started()
        assertEquals(listOf(Action.Acknowledge), flow.say(1_000L, 1_500L, "Jarvis?"))
        assertEquals(Phase.LISTENING, flow.phase)
        assertEquals("", flow.turnText)
        assertEquals(none, flow.tick(60_000L))
        // The name in front of a request stays part of the text; the caller strips it (SpokenControl.addressed).
        flow.say(61_000L, 62_000L, "Jarvis, wie spät ist es?")
        assertEquals(work("Jarvis, wie spät ist es?", Handover.SENTENCE_FINISHED), flow.tick(64_000L))

        // After words the name does not become part of them and does not end the turn.
        val mid = started()
        mid.say(1_000L, 2_000L, "Schreib Peter.")
        assertEquals(listOf(Action.Acknowledge), mid.say(2_500L, 3_000L, "Jarvis"))
        assertEquals("Schreib Peter.", mid.turnText)
        assertEquals(work("Schreib Peter.", Handover.SENTENCE_FINISHED), mid.tick(5_000L))
    }

    @Test fun aTapWhileListeningStartsTheWindowAnewAndKeepsTheWords() {
        val flow = started()
        assertEquals(none, flow.start(100_000L, byOwner = true))
        assertEquals(220_000L, flow.nextDeadlineMs(100_000L))
        // The stored setting never restarts a running dialogue.
        assertEquals(none, flow.start(150_000L, byOwner = false))
        assertEquals(220_000L, flow.nextDeadlineMs(150_000L))
        // While the owner speaks or thinks a tap changes nothing.
        flow.say(151_000L, 152_000L, "Wie spät ist es?")
        assertEquals(none, flow.start(152_500L, byOwner = true))
        assertEquals(work("Wie spät ist es?", Handover.SENTENCE_FINISHED), flow.tick(154_000L))
        assertEquals(none, flow.start(154_100L, byOwner = true))
        assertEquals(Phase.WORKING, flow.phase)
    }

    // ------------------------------------------------------------------ everything at once

    @Test fun randomEventStormsNeverBreakTheBounds() {
        val texts = listOf("", "Ja", "Nein", "Stopp", "Pause", "Warte", "Jarvis", "Gespräch beenden.", "Wie spät ist es?",
            "Schreib Peter dass", "x".repeat(5_000), "\u0000\n", "und", "Ruf Peter an.", "Hey Jarvis, stopp bitte")
        val soundings = listOf(null, null, Completeness.COMPLETE, Completeness.OPEN, Completeness.UNKNOWN)
        for (seed in 1L..60L) {
            val random = Random(seed)
            val features = Features(wakeWord = random.nextBoolean(), bargeIn = random.nextBoolean(),
                askBack = random.nextBoolean(), speechCancelsWork = random.nextBoolean(),
                answerAfterAnnouncement = random.nextBoolean())
            val timing = DialogTiming.fromStored(DialogTiming.THINK_PAUSE_CHOICES_S[random.nextInt(6)],
                DialogTiming.LISTEN_WINDOW_CHOICES_S[random.nextInt(4)])
            val flow = DialogFlow(timing, features)
            var now = random.nextInt(1_000).toLong()
            repeat(2_500) { step ->
                now += when (random.nextInt(10)) {
                    0 -> 0L
                    1 -> random.nextInt(200_000).toLong()
                    2 -> -random.nextInt(5_000).toLong()
                    else -> random.nextInt(3_000).toLong()
                }
                val label = "seed $seed step $step phase ${flow.phase}"
                val blockedBefore = flow.suspendedBy.isNotEmpty()
                var fromMicrophone = true
                val actions: List<Action> = when (random.nextInt(17)) {
                    0 -> flow.wakeWord(now)
                    1, 2 -> flow.speechStarted(now)
                    3, 4 -> flow.speechEnded(now)
                    5, 6, 7 -> flow.heard(now, texts[random.nextInt(texts.size)], random.nextBoolean(),
                        soundings[random.nextInt(soundings.size)])
                    8, 9 -> flow.tick(now)
                    else -> {
                        fromMicrophone = false
                        when (random.nextInt(9)) {
                            0 -> flow.start(now, byOwner = random.nextBoolean())
                            1 -> flow.promptFinished(now)
                            2 -> flow.replySpeechStarted(now)
                            3 -> flow.replySpeechFinished(now)
                            4 -> flow.replyWithoutSpeech(now)
                            5 -> flow.interrupt(Reason.entries[random.nextInt(Reason.entries.size)], now)
                            6 -> flow.cleared(Reason.entries[random.nextInt(Reason.entries.size)], now)
                            7 -> flow.ask(Prompt.entries[random.nextInt(Prompt.entries.size)], now)
                            else -> {
                                if (random.nextBoolean()) flow.announcementStarted(now) else flow.workStarted(now)
                                none
                            }
                        }
                    }
                }
                // While something suspends listening, nothing that comes from the microphone has any effect.
                if (blockedBefore && fromMicrophone) assertEquals(label, none, actions)
                val microphone = flow.microphone(now)
                if (flow.suspendedBy.isNotEmpty()) assertEquals(label, Microphone.CLOSED, microphone)
                if (flow.phase == Phase.OFF || flow.phase == Phase.HALTED) assertEquals(label, Microphone.CLOSED, microphone)
                if (microphone == Microphone.OPEN)
                    assertTrue(label, flow.phase == Phase.LISTENING || flow.phase == Phase.HEARING || flow.phase == Phase.PAUSE)
                if (microphone == Microphone.WAKE_WORD) assertTrue(label, features.wakeWord)
                if (!features.wakeWord) assertNotEquals(label, Phase.STANDBY, flow.phase)
                if (!features.bargeIn) assertNotEquals(label, Microphone.MONITOR, microphone)
                assertTrue(label, flow.turnText.length <= DialogTiming.MAX_TURN_CHARACTERS)
                assertTrue(label, flow.asksInARow in 0..2)
                for (action in actions) {
                    if (action is Action.StartWork) {
                        assertTrue(label, action.text.isNotBlank())
                        assertTrue(label, action.text.length <= DialogTiming.MAX_TURN_CHARACTERS)
                        assertFalse(label, action.text.any { it.isISOControl() })
                        assertEquals(label, Phase.WORKING, flow.phase)
                        if (action.confirmed) {
                            assertEquals(label, Handover.OWNER_CONFIRMED, action.why)
                            assertEquals(label, Prompt.CONFIRM_HEARD, action.answerTo)
                        }
                    }
                    if (action is Action.Say && action.prompt != Prompt.NOTICE) assertTrue(label, flow.asksInARow >= 1)
                }
                // Asking for the next deadline never fails and never changes anything.
                val phaseBefore = flow.phase
                flow.nextDeadlineMs(now)
                assertEquals(label, phaseBefore, flow.phase)
            }
            // Whatever the storm left behind: once the causes are over and nobody speaks, it comes to rest.
            now = maxOf(now, 0L) + 1_000_000L
            for (reason in Reason.entries) flow.cleared(reason, now)
            val rest = leftAlone(flow, now)
            assertTrue("seed $seed", rest - now <= 20 * 60_000L)
            assertNotEquals("seed $seed", Microphone.OPEN, flow.microphone(rest))
        }
    }
}
