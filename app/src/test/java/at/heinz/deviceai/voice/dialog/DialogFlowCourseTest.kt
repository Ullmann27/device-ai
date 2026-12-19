package at.heinz.deviceai.voice.dialog

import at.heinz.deviceai.voice.dialog.DialogFlow.Action
import at.heinz.deviceai.voice.dialog.DialogFlow.Features
import at.heinz.deviceai.voice.dialog.DialogFlow.Handover
import at.heinz.deviceai.voice.dialog.DialogFlow.Microphone
import at.heinz.deviceai.voice.dialog.DialogFlow.Phase
import at.heinz.deviceai.voice.dialog.DialogFlow.Prompt
import at.heinz.deviceai.voice.dialog.DialogFlow.StopWhy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** What the flow offers its caller in the app: the opening moment, a confirmed interruption, volume and "weiter". */
class DialogFlowCourseTest {
    private val none = emptyList<Action>()

    private fun started(features: Features = Features()): DialogFlow =
        DialogFlow(DialogTiming(), features).also { assertEquals(none, it.start(0L, byOwner = true)) }

    private fun DialogFlow.say(from: Long, to: Long, text: String): List<Action> =
        speechStarted(from) + speechEnded(to) + heard(to + 50L, text, final = true)

    /** "Wie spät ist es?" handed over at 4 000 ms. */
    private fun working(features: Features): DialogFlow = started(features).also {
        it.say(1_000L, 2_000L, "Wie spät ist es?")
        assertTrue(it.tick(4_000L).single() is Action.StartWork)
        assertEquals(Phase.WORKING, it.phase)
    }

    /** ... and its reply is spoken since 5 000 ms. */
    private fun speaking(features: Features): DialogFlow = working(features).also {
        it.replySpeechStarted(5_000L)
        assertEquals(Phase.SPEAKING, it.phase)
    }

    @Test fun theMomentTheMicrophoneOpensAfterTheOwnVoiceIsReported() {
        val flow = speaking(Features(bargeIn = false))
        flow.replySpeechFinished(8_000L)
        assertEquals(Phase.LISTENING, flow.phase)
        assertEquals(8_450L, flow.opensAtMs(8_000L))
        assertEquals(Microphone.CLOSED, flow.microphone(8_000L))
        // The deadline stays the end of the window, as before.
        assertEquals(8_450L + DialogTiming().listenWindowMs, flow.nextDeadlineMs(8_000L))
        assertNull(flow.opensAtMs(8_450L))
        assertEquals(Microphone.OPEN, flow.microphone(8_450L))
        assertNull(DialogFlow().opensAtMs(0L))
        assertNull(started().opensAtMs(10L))
    }

    @Test fun aConfirmedInterruptionStopsTheOwnVoiceAtOnceOnlyWhereTheMonitorMayRun() {
        val flow = speaking(Features(bargeIn = true))
        assertEquals(listOf<Action>(Action.StopSpeaking(StopWhy.BARGE_IN)), flow.bargeIn(6_000L))
        assertEquals(Phase.HEARING, flow.phase)
        assertEquals(Microphone.OPEN, flow.microphone(6_000L))
        assertEquals(none, speaking(Features(bargeIn = false)).bargeIn(6_000L))
        assertEquals(none, started(Features(bargeIn = true)).bargeIn(1_000L))
        val busy = working(Features(bargeIn = true))
        assertEquals("work is cancelled only by the stop word", none, busy.bargeIn(4_500L))
        assertEquals(Phase.WORKING, busy.phase)
        assertEquals(listOf<Action>(Action.CancelWork),
            working(Features(bargeIn = true, speechCancelsWork = true)).bargeIn(4_500L))
    }

    @Test fun louderOrQuieterChangesTheVolumeAndOnlyOutsideATurnSaysSo() {
        val flow = started()
        assertEquals(listOf(Action.ChangeVolume(louder = true), Action.Say(Prompt.NOTICE)),
            flow.heard(1_000L, "Sprich lauter", final = true))
        assertEquals("a notice is no question", 0, flow.asksInARow)
        assertEquals(Phase.PROMPTING, flow.phase)
        assertEquals(none, flow.promptFinished(1_500L))
        assertEquals(Phase.LISTENING, flow.phase)
        flow.say(3_000L, 4_000L, "Erklär mir")
        assertEquals(listOf<Action>(Action.ChangeVolume(louder = false)), flow.heard(4_500L, "Sprich leiser", final = true))
        assertEquals("Erklär mir", flow.turnText)
        assertEquals(Phase.PAUSE, flow.phase)
        // Over the own voice (interrupting by voice on) the volume changes while it speaks on.
        val talking = speaking(Features(bargeIn = true))
        assertEquals(listOf<Action>(Action.ChangeVolume(louder = true)), talking.heard(6_000L, "Sprich lauter", final = true))
        assertEquals(Phase.SPEAKING, talking.phase)
    }

    @Test fun weiterOnItsOwnIsHandedOverAtOnce() {
        val flow = started()
        assertEquals(listOf<Action>(Action.StartWork("Weiter", Handover.CONTROL_WORD, false, null, false)),
            flow.heard(1_000L, "Weiter", final = true))
        assertEquals(Phase.WORKING, flow.phase)
    }
}
