package at.heinz.deviceai.voice.dialog

import at.heinz.deviceai.cognitive.ContinuousConversationMode
import at.heinz.deviceai.voice.dialog.DialogFlow.AnnounceSlot
import at.heinz.deviceai.voice.dialog.DialogFlow.Phase
import at.heinz.deviceai.voice.dialog.DialogFlow.Reason
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The dialogue course as the app drives it: recogniser rounds of the existing hands-free mode go in, the host gets
 * the hand-over, the short questions and the control effects. Timing of these tests: thinking pause 2 s (unsure 3 s,
 * open ending 6 s), listening window 20 s, gap after the own voice 450 ms. All texts are invented examples.
 */
class DialogConductorTest {
    private class FakeHost(var current: DialogConductor.Settings) : DialogConductor.Host {
        val calls = ArrayList<String>()
        var effect = AskBack.Effect.NONE
        var wake: Long? = null
        var settingsRead = 0
        var onRest: (() -> Unit)? = null
        override fun settings(): DialogConductor.Settings { settingsRead++; return current }
        override fun listen(cold: Boolean) { calls += if (cold) "listen:cold" else "listen" }
        override fun stopListening() { calls += "stopListening" }
        override fun handOver(text: String) { calls += "handOver:$text" }
        override fun speakPrompt(text: String) { calls += "say:$text" }
        override fun stopSpeaking() { calls += "stopSpeaking" }
        override fun cancelWork() { calls += "cancelWork" }
        override fun changeVolume(louder: Boolean): String {
            calls += if (louder) "volume:up" else "volume:down"
            return if (louder) "Okay, lauter." else "Okay, leiser."
        }
        override fun haltJobs(spoken: String) { calls += "haltJobs:$spoken" }
        override fun offerResume() { calls += "offerResume" }
        override fun acknowledge() { calls += "acknowledge" }
        override fun endConversation(spoken: String) { calls += "end:$spoken" }
        override fun restConversation(reason: Reason) { calls += "rest:$reason"; onRest?.invoke() }
        override fun offerAnnouncement() { calls += "offerAnnouncement" }
        override fun wakeAt(atMs: Long?) { wake = atMs }
        override fun effectOf(text: String): AskBack.Effect { calls += "effectOf:$text"; return effect }

        fun handOvers() = calls.filter { it.startsWith("handOver:") }.map { it.removePrefix("handOver:") }
        fun said() = calls.filter { it.startsWith("say:") }.map { it.removePrefix("say:") }
    }

    private val timing = DialogTiming(thinkPauseMs = 2_000L, listenWindowMs = 20_000L)

    private fun rig(askBack: Boolean = true, bargeIn: Boolean = false): Pair<FakeHost, DialogConductor> {
        val host = FakeHost(DialogConductor.Settings(timing = timing, askBack = askBack, bargeIn = bargeIn))
        return host to DialogConductor(host)
    }

    /** One recogniser round with speech from [from] to [to]; its text arrives 100 ms after the end of speech. */
    private fun DialogConductor.round(from: Long, to: Long, text: String, confidence: Float? = 0.9f) {
        roundStarted(from - 100L)
        speechBegan(from)
        speechEnded(to)
        recognized(to + 100L, text, confidence)
    }

    @Test fun theTurnIsHandedOverOnlyAfterTheThinkingPauseAndTheRecogniserIsStoppedForTheWork() {
        val (host, conductor) = rig()
        conductor.round(500L, 1_500L, "Wie spät ist es?")
        assertEquals(Phase.PAUSE, conductor.phase)
        // A finished sentence: 2 s from the end of speech.
        assertEquals(3_500L, host.wake)
        conductor.tick(3_400L)
        assertTrue(host.handOvers().isEmpty())
        conductor.tick(3_500L)
        assertEquals(listOf("Wie spät ist es?"), host.handOvers())
        assertEquals(Phase.WORKING, conductor.phase)
        // The recogniser is stopped before the turn goes to work.
        val stopped = host.calls.lastIndexOf("stopListening")
        assertTrue(stopped >= 0 && stopped < host.calls.indexOf("handOver:Wie spät ist es?"))
        assertFalse(conductor.microphoneOpen(3_500L))
        assertNull("nothing to wait for while the assistant works", host.wake)
    }

    @Test fun withoutPunctuationTheUnsureWaitAppliesAndTheRecogniserIsReArmedForMore() {
        val (host, conductor) = rig()
        conductor.round(500L, 1_500L, "Wie spät ist es")
        // Re-armed so that the owner can simply go on speaking during the pause.
        assertEquals("listen", host.calls.last())
        conductor.tick(4_400L)
        assertTrue(host.handOvers().isEmpty())
        conductor.tick(4_500L)
        assertEquals(listOf("Wie spät ist es"), host.handOvers())
    }

    @Test fun whatTheOwnerSaysInsideTheThinkingPauseBecomesOneTurn() {
        val (host, conductor) = rig()
        conductor.round(500L, 1_500L, "Erklär mir bitte")
        conductor.tick(2_000L)
        conductor.round(2_500L, 4_000L, "wie Ebbe und Flut entstehen.")
        conductor.tick(5_900L)
        assertTrue(host.handOvers().isEmpty())
        conductor.tick(6_000L)
        assertEquals(listOf("Erklär mir bitte wie Ebbe und Flut entstehen."), host.handOvers())
    }

    @Test fun anUnfinishedSentenceIsCheckedBackAndAYesHandsTheWordsOver() {
        val (host, conductor) = rig()
        conductor.round(100L, 900L, "Ich brauche eine Erinnerung und")
        // An open ending gets 6 s, then the question instead of half an answer.
        conductor.tick(6_800L)
        assertTrue(host.said().isEmpty())
        conductor.tick(6_900L)
        assertEquals(listOf("War das schon alles?"), host.said())
        assertEquals(Phase.PROMPTING, conductor.phase)
        assertTrue(host.handOvers().isEmpty())
        conductor.promptFinished(7_500L)
        assertFalse("the own voice fades first", conductor.microphoneOpen(7_500L))
        assertEquals(7_950L, host.wake)
        conductor.tick(7_950L)
        assertEquals("listen", host.calls.last())
        conductor.roundStarted(8_000L)
        conductor.recognized(9_000L, "ja", 0.9f)
        assertEquals(listOf("Ich brauche eine Erinnerung und"), host.handOvers())
    }

    @Test fun soundWithoutWordsIsAskedAgainWithWieBitte() {
        val (host, conductor) = rig()
        conductor.roundStarted(0L)
        conductor.speechBegan(100L)
        conductor.roundSilent(1_500L)
        conductor.tick(4_400L)
        assertTrue(host.said().isEmpty())
        conductor.tick(4_500L)
        assertEquals(listOf("Wie bitte?"), host.said())
        assertTrue(host.handOvers().isEmpty())
    }

    @Test fun aMeasuredLowScoreIsAskedAgainAndTheRepetitionGoesAhead() {
        val (host, conductor) = rig()
        conductor.round(100L, 900L, "Wie spät ist es?", confidence = 0.3f)
        conductor.tick(2_900L)
        assertTrue(host.handOvers().isEmpty())
        assertEquals(listOf("Wie bitte?"), host.said())
        conductor.promptFinished(3_500L)
        conductor.tick(3_950L)
        conductor.round(4_100L, 5_000L, "Wie spät ist es?", confidence = 0.9f)
        conductor.tick(7_000L)
        assertEquals(listOf("Wie spät ist es?"), host.handOvers())
    }

    @Test fun anUnknownScoreIsNoDoubtAndAsksNothingEvenForAnOutwardRequest() {
        val (host, conductor) = rig()
        host.effect = AskBack.Effect.OUTWARD
        conductor.round(100L, 900L, "Ruf Anna an.", confidence = null)
        conductor.tick(2_900L)
        assertEquals(listOf("Ruf Anna an."), host.handOvers())
        assertTrue(host.said().isEmpty())
        // The reach is only asked with a measured score; the lane keeps its own "Soll ich …?".
        assertTrue(host.calls.none { it.startsWith("effectOf:") })
    }

    @Test fun aDoubtfulOutwardRequestIsReadBackAndGoesOnlyAfterYes() {
        val (host, conductor) = rig()
        host.effect = AskBack.Effect.OUTWARD
        conductor.round(100L, 900L, "Ruf Anna an.", confidence = 0.6f)
        conductor.tick(2_900L)
        assertTrue(host.handOvers().isEmpty())
        assertEquals(listOf("Ich hab verstanden: „Ruf Anna an.“. Stimmt das?"), host.said())
        conductor.promptFinished(3_500L)
        conductor.tick(3_950L)
        conductor.roundStarted(4_000L)
        conductor.recognized(4_500L, "ja", 0.9f)
        assertEquals(listOf("Ruf Anna an."), host.handOvers())
    }

    @Test fun aReadBackAnsweredWithNoSendsNothing() {
        val (host, conductor) = rig()
        host.effect = AskBack.Effect.OUTWARD
        conductor.round(100L, 900L, "Schreib Anna auf WhatsApp: ich komme später", confidence = 0.6f)
        conductor.tick(4_000L)
        assertEquals(1, host.said().size)
        conductor.promptFinished(4_500L)
        conductor.tick(4_950L)
        conductor.roundStarted(5_000L)
        conductor.recognized(5_500L, "nein", 0.9f)
        conductor.tick(30_000L)
        assertTrue(host.handOvers().isEmpty())
    }

    @Test fun whenAskingIsUsedUpADoubtfulOutwardRequestStandsDownInsteadOfActing() {
        val (host, conductor) = rig()
        host.effect = AskBack.Effect.OUTWARD
        // Two rounds of sound without words: two questions in a row.
        conductor.roundStarted(0L); conductor.speechBegan(100L); conductor.roundSilent(1_500L)
        conductor.tick(4_500L)
        conductor.promptFinished(5_000L)
        conductor.tick(5_450L)
        conductor.roundStarted(5_500L); conductor.speechBegan(5_600L); conductor.roundSilent(7_000L)
        conductor.tick(10_000L)
        assertEquals(2, host.said().size)
        conductor.promptFinished(10_500L)
        conductor.tick(10_950L)
        conductor.round(11_100L, 12_000L, "Ruf Anna an.", confidence = 0.6f)
        conductor.tick(14_000L)
        assertTrue("nothing is guessed", host.handOvers().isEmpty())
        assertTrue(host.said().last() in AskBackWording.STAND_DOWN)
        assertEquals(Phase.SPEAKING, conductor.phase)
        conductor.promptFinished(15_000L)
        assertEquals(Phase.LISTENING, conductor.phase)
        assertTrue(conductor.microphoneOpen(15_450L))
    }

    @Test fun stoppDropsTheTurnEndsSideJobsAndKeepsListening() {
        val (host, conductor) = rig()
        conductor.round(100L, 900L, "Schreib eine Notiz")
        conductor.roundStarted(1_300L)
        conductor.recognized(1_800L, "Stopp", 0.9f)
        assertEquals(listOf("haltJobs:Stopp"), host.calls.filter { it.startsWith("haltJobs:") })
        assertEquals(Phase.LISTENING, conductor.phase)
        conductor.tick(10_000L)
        assertTrue(host.handOvers().isEmpty())
        assertTrue(conductor.microphoneOpen(10_000L))
        assertTrue(host.calls.none { it.startsWith("end:") || it.startsWith("rest:") })
    }

    @Test fun theEndWordEndsTheConversationAfterTheRecogniserStopped() {
        val (host, conductor) = rig()
        conductor.roundStarted(0L)
        conductor.recognized(1_000L, "Gespräch beenden", 0.9f)
        val stop = host.calls.indexOf("stopListening")
        val end = host.calls.indexOf("end:Gespräch beenden")
        assertTrue(stop >= 0)
        assertTrue(end > stop)
        assertTrue(host.handOvers().isEmpty())
    }

    @Test fun thePauseWordRestsTheConversationAndTheHostMayEndTheDialogueInside() {
        val (host, conductor) = rig()
        host.onRest = { conductor.end() }
        conductor.roundStarted(0L)
        conductor.recognized(1_000L, "Mach Pause.", 0.9f)
        assertEquals(listOf("rest:OWNER_PAUSE_WORD"), host.calls.filter { it.startsWith("rest:") })
        assertEquals(Phase.OFF, conductor.phase)
        assertFalse(conductor.active)
        assertNull(host.wake)
        // The next round (after the owner's tap) starts a fresh dialogue with the settings read anew.
        val reads = host.settingsRead
        conductor.roundStarted(60_000L)
        assertEquals(Phase.LISTENING, conductor.phase)
        assertEquals(reads + 1, host.settingsRead)
    }

    @Test fun anUnusedListeningWindowRestsTheConversation() {
        val (host, conductor) = rig()
        conductor.roundStarted(0L)
        conductor.roundSilent(6_000L)
        conductor.roundSilent(12_000L)
        conductor.tick(19_999L)
        assertTrue(host.calls.none { it.startsWith("rest:") })
        conductor.tick(20_000L)
        assertEquals(listOf("rest:SILENCE_WINDOW_USED_UP"), host.calls.filter { it.startsWith("rest:") })
    }

    @Test fun warteGivesTimeInsteadOfAnsweringHalfARequest() {
        val (host, conductor) = rig()
        conductor.round(100L, 900L, "Ich möchte")
        conductor.round(1_400L, 1_900L, "Warte")
        conductor.tick(5_000L)
        conductor.tick(10_000L)
        assertTrue(host.handOvers().isEmpty())
        assertTrue(host.said().isEmpty())
        // 20 s of patience after "Warte", then the question; nothing is answered on its own.
        conductor.tick(21_899L)
        assertTrue(host.said().isEmpty())
        conductor.tick(21_900L)
        assertEquals(listOf("War das schon alles?"), host.said())
        assertTrue(host.handOvers().isEmpty())
    }

    @Test fun weiterOnItsOwnGoesAtOnceButInsideATurnItIsOneOfTheWords() {
        val (host, conductor) = rig()
        conductor.roundStarted(0L)
        conductor.recognized(1_000L, "Weiter", 0.9f)
        assertEquals(listOf("Weiter"), host.handOvers())
        val (other, flowing) = rig()
        flowing.round(100L, 900L, "Lies den Text")
        flowing.round(1_400L, 1_900L, "weiter")
        assertTrue(other.handOvers().isEmpty())
        flowing.tick(10_000L)
        assertEquals(listOf("Lies den Text weiter"), other.handOvers())
    }

    @Test fun sprichLauterChangesTheVoiceOnceAndSaysSoInTheNewVolume() {
        val (host, conductor) = rig()
        conductor.roundStarted(0L)
        conductor.recognized(1_000L, "Sprich bitte etwas lauter", 0.9f)
        assertEquals(listOf("volume:up", "say:Okay, lauter."),
            host.calls.filter { it.startsWith("volume:") || it.startsWith("say:") })
        assertEquals(Phase.PROMPTING, conductor.phase)
        conductor.promptFinished(1_800L)
        assertEquals(Phase.LISTENING, conductor.phase)
        assertTrue(conductor.microphoneOpen(2_250L))
        assertTrue(host.handOvers().isEmpty())
    }

    @Test fun sprichLeiserInsideATurnChangesTheVolumeSilentlyAndKeepsTheWords() {
        val (host, conductor) = rig()
        conductor.round(100L, 900L, "Erklär mir")
        conductor.roundStarted(1_200L)
        conductor.recognized(1_500L, "sprich leiser", 0.9f)
        assertEquals(listOf("volume:down"), host.calls.filter { it.startsWith("volume:") })
        assertTrue(host.said().isEmpty())
        conductor.tick(10_000L)
        assertEquals(listOf("Erklär mir"), host.handOvers())
    }

    @Test fun aBareLauterIsNoVoiceControlAndGoesToTheNormalPath() {
        val (host, conductor) = rig()
        conductor.round(100L, 900L, "lauter")
        conductor.tick(10_000L)
        assertTrue(host.calls.none { it.startsWith("volume:") })
        assertEquals(listOf("lauter"), host.handOvers())
    }

    @Test fun theNameAloneIsAnsweredWithASignOfAttention() {
        val (host, conductor) = rig()
        conductor.roundStarted(0L)
        conductor.recognized(1_000L, "Jarvis", 0.9f)
        assertTrue("acknowledge" in host.calls)
        conductor.tick(15_000L)
        assertTrue(host.handOvers().isEmpty())
    }

    @Test fun announcementsWaitUntilNobodyTalksAndAreOfferedAfterASilentRound() {
        val (host, conductor) = rig()
        assertEquals(AnnounceSlot.NO, conductor.announceSlot(0L))
        conductor.roundStarted(0L)
        assertEquals(AnnounceSlot.NOW, conductor.announceSlot(10L))
        conductor.roundSilent(5_000L)
        assertEquals(1, host.calls.count { it == "offerAnnouncement" })
        conductor.roundStarted(5_300L)
        conductor.speechBegan(6_000L)
        assertEquals(AnnounceSlot.LATER, conductor.announceSlot(6_000L))
        assertFalse(conductor.announcementStarted(6_000L))
        conductor.speechEnded(6_500L)
        conductor.recognized(6_600L, "Wie spät ist es", 0.9f)
        assertEquals(AnnounceSlot.LATER, conductor.announceSlot(7_000L))
        conductor.roundSilent(7_500L)
        assertEquals("no offer while the owner's words wait", 1, host.calls.count { it == "offerAnnouncement" })
    }

    @Test fun anAnnouncementClosesTheMicrophoneAndListeningGoesOnInTheSameWindow() {
        val (host, conductor) = rig()
        conductor.roundStarted(0L)
        assertTrue(conductor.announcementStarted(1_000L))
        assertEquals(Phase.PROMPTING, conductor.phase)
        assertEquals("stopListening", host.calls.last())
        assertFalse(conductor.microphoneOpen(1_000L))
        conductor.announcementFinished(5_000L)
        assertEquals(Phase.LISTENING, conductor.phase)
        assertFalse(conductor.microphoneOpen(5_000L))
        assertTrue(conductor.microphoneOpen(5_450L))
        // An announcement is no sign of the owner: the window is not renewed beyond its bound.
        conductor.tick(20_000L)
        assertEquals(listOf("rest:SILENCE_WINDOW_USED_UP"), host.calls.filter { it.startsWith("rest:") })
    }

    @Test fun everySixthSilentRoundUsesAFreshRecogniser() {
        val (host, conductor) = rig()
        conductor.roundStarted(0L)
        for (round in 1..5) conductor.roundSilent(round * 1_000L)
        assertTrue(host.calls.none { it == "listen:cold" })
        conductor.roundSilent(6_000L)
        assertEquals("listen:cold", host.calls.last { it.startsWith("listen") })
        conductor.roundSilent(7_000L)
        assertEquals("listen", host.calls.last { it.startsWith("listen") })
    }

    @Test fun aFailedRoundIsLeftToTheExistingRecovery() {
        val (host, conductor) = rig()
        conductor.roundStarted(0L)
        val listens = host.calls.count { it.startsWith("listen") }
        conductor.roundFailed(1_000L)
        assertEquals(listens, host.calls.count { it.startsWith("listen") })
        assertTrue(conductor.active)
    }

    @Test fun interruptingByVoiceStopsTheReplyAndOffersToResumeWhenNoWordsFollow() {
        val (host, conductor) = rig(bargeIn = true)
        conductor.round(100L, 900L, "Erzähl mir einen Witz.")
        conductor.tick(2_900L)
        conductor.replySpeechStarted(4_000L)
        assertEquals(Phase.SPEAKING, conductor.phase)
        assertTrue(conductor.bargeIn(5_000L))
        assertEquals(listOf("listen", "stopSpeaking"), host.calls.takeLast(2))
        conductor.roundStarted(5_100L)
        conductor.roundSilent(7_000L)
        conductor.tick(10_000L)
        assertTrue("offerResume" in host.calls)
        assertEquals(Phase.LISTENING, conductor.phase)
    }

    @Test fun withoutInterruptingByVoiceTheMonitorEventIsATap() {
        val (_, conductor) = rig(bargeIn = false)
        conductor.round(100L, 900L, "Erzähl mir einen Witz.")
        conductor.tick(2_900L)
        conductor.replySpeechStarted(4_000L)
        assertFalse(conductor.bargeIn(5_000L))
        conductor.ownerTap(5_000L)
        assertEquals(Phase.LISTENING, conductor.phase)
        assertTrue(conductor.microphoneOpen(5_000L))
    }

    @Test fun aReplyTheDialogueDidNotHandOverClosesTheMicrophoneAndItsEndReopensIt() {
        val (host, conductor) = rig()
        conductor.roundStarted(0L)
        conductor.replySpeechStarted(1_000L)
        assertEquals(Phase.SPEAKING, conductor.phase)
        assertEquals("stopListening", host.calls.last())
        conductor.replySpeechFinished(3_000L)
        assertEquals(Phase.LISTENING, conductor.phase)
        assertFalse(conductor.microphoneOpen(3_000L))
        assertEquals(3_450L, host.wake)
        assertTrue(conductor.microphoneOpen(3_450L))
    }

    @Test fun aReplyWhoseStartWasMissedStillReopensTheMicrophoneWhenItEnds() {
        val (_, conductor) = rig()
        conductor.round(100L, 900L, "Wie spät ist es?")
        conductor.tick(2_900L)
        assertEquals(Phase.WORKING, conductor.phase)
        conductor.replySpeechFinished(4_000L)
        assertEquals(Phase.LISTENING, conductor.phase)
        assertTrue(conductor.microphoneOpen(4_450L))
    }

    @Test fun aRoundStartedWhileWorkingMeansTheReplyCameWithoutSpeech() {
        val (_, conductor) = rig()
        conductor.round(100L, 900L, "Wie spät ist es?")
        conductor.tick(2_900L)
        conductor.roundStarted(3_500L)
        assertEquals(Phase.LISTENING, conductor.phase)
        assertTrue(conductor.microphoneOpen(3_500L))
    }

    @Test fun changedSettingsAreTakenOverAtTheNextQuietMomentNeverInsideATurn() {
        val (host, conductor) = rig()
        conductor.roundStarted(0L)
        assertEquals(20_000L, host.wake)
        host.current = host.current.copy(timing = DialogTiming(thinkPauseMs = 2_000L, listenWindowMs = 60_000L))
        conductor.settingsChanged(1_000L)
        assertEquals(61_000L, host.wake)
        // Inside a turn the words are not thrown away for a setting.
        val (other, flowing) = rig()
        flowing.round(100L, 900L, "Erklär mir")
        val reads = other.settingsRead
        flowing.settingsChanged(1_100L)
        assertEquals(reads, other.settingsRead)
        flowing.tick(10_000L)
        assertEquals(listOf("Erklär mir"), other.handOvers())
        flowing.replyWithoutSpeech(11_000L)
        assertEquals(reads + 1, other.settingsRead)
    }

    @Test fun withAskingBackSwitchedOffNothingIsAskedAndDoubtfulTurnsGoTheNormalWay() {
        val (host, conductor) = rig(askBack = false)
        host.effect = AskBack.Effect.OUTWARD
        conductor.round(100L, 900L, "Ruf Anna an.", confidence = 0.3f)
        conductor.tick(2_900L)
        assertEquals(listOf("Ruf Anna an."), host.handOvers())
        assertTrue(host.said().isEmpty())
    }

    @Test fun endDropsEverythingAndCancelsTheTimer() {
        val (host, conductor) = rig()
        conductor.round(100L, 900L, "Erklär mir")
        conductor.end()
        assertFalse(conductor.active)
        assertNull(host.wake)
        assertEquals(AnnounceSlot.NO, conductor.announceSlot(1_000L))
        conductor.tick(10_000L)
        assertTrue(host.handOvers().isEmpty())
    }

    @Test fun theListeningWindowFollowsTheExistingSettingWithinItsBounds() {
        assertEquals(DialogConductor.SHORT_LISTEN_WINDOW_MS, DialogConductor.listenWindowMs(0L))
        assertEquals(120_000L, DialogConductor.listenWindowMs(120_000L))
        assertEquals(DialogTiming.MIN_LISTEN_WINDOW_MS, DialogConductor.listenWindowMs(1_000L))
        assertEquals(DialogTiming.MAX_LISTEN_WINDOW_MS, DialogConductor.listenWindowMs(3_600_000L))
        for (seconds in ContinuousConversationMode.SILENCE_WINDOW_CHOICES_S)
            DialogTiming(listenWindowMs = DialogConductor.listenWindowMs(seconds * 1_000L))
    }

    @Test fun theDialogueStartsNoRoundBeforeTheExistingRecoveryWould() {
        val mode = ContinuousConversationMode()
        assertTrue(mode.start("probe"))
        var slowest = ContinuousConversationMode.SERVICE_FAILURE_RETRY_DELAY_MS
        repeat(ContinuousConversationMode.MAX_RECOVERY_RETRIES) {
            val turn = mode.listeningTurn("probe") ?: error("not listening")
            assertEquals(ContinuousConversationMode.Decision.RETRY_LISTEN,
                mode.listenFailed(turn, "probe", silence = false, recoverable = true))
            slowest = maxOf(slowest, mode.recoveryRetryDelayMs())
        }
        assertTrue(DialogConductor.RECOVERY_GUARD_MS >= slowest)
    }
}
