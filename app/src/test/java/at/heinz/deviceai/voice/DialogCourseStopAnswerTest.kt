package at.heinz.deviceai.voice

import at.heinz.deviceai.cognitive.ContinuousConversationMode
import at.heinz.deviceai.cognitive.ContinuousConversationMode.Decision
import at.heinz.deviceai.cognitive.ContinuousConversationMode.State
import at.heinz.deviceai.voice.dialog.AskBack
import at.heinz.deviceai.voice.dialog.DialogConductor
import at.heinz.deviceai.voice.dialog.DialogFlow.Phase
import at.heinz.deviceai.voice.dialog.DialogFlow.Reason
import at.heinz.deviceai.voice.dialog.DialogTiming
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Cross-check of the dialogue course (Gegenprüfung): after „Stopp“ the conversation listens on, unlike after the
 * classic stop word, which ended it. A side job that takes the stop word answers at once („In Ordnung, ich mache
 * nichts davon.“). That answer must be the reply the existing mode waits for – otherwise the recogniser round the
 * dialogue re-arms 300 ms later stops the voice mid-sentence. A job stop that ends the speech scope must not leave a
 * listening conversation without any recogniser. All texts are invented examples.
 */
class DialogCourseStopAnswerTest {
    private val main = listOf(File("src/main/java/at/heinz/deviceai"), File("app/src/main/java/at/heinz/deviceai"))
        .first { it.isDirectory }
    private val activity = File(main, "AgentActivity.kt").readText()

    private fun section(source: String, start: String, end: String): String {
        val begin = source.indexOf(start)
        assertTrue("missing marker: $start", begin >= 0)
        val finish = source.indexOf(end, begin + start.length)
        assertTrue("missing marker: $end", finish >= 0)
        return source.substring(begin, finish)
    }

    @Test fun theAnswerOfASideJobToStoppIsBoundAsTheReplyAndAStoppedScopeIsReArmed() {
        val halt = section(activity, "override fun haltJobs(spoken: String)", "override fun offerResume()")
        // The utterance before the side jobs are asked is kept, so an older one is never taken for their answer.
        val before = halt.indexOf("val before = voiceUtteranceId")
        assertTrue(before >= 0)
        assertTrue(halt.indexOf("stopDialogSideJobs(spoken)") > before)
        assertTrue(halt.indexOf("bindDialogSideAnswer(before)") > halt.indexOf("stopDialogSideJobs(spoken)"))
        val bind = section(activity, "private fun bindDialogSideAnswer(before: String?)",
            "private fun rearmConversationAfterDialogEnded()")
        assertTrue(bind.contains("answer != null && answer != before"))
        assertTrue(bind.contains("continuousConversation.listeningTurn(sessionId) != null"))
        assertTrue(bind.contains("continuousConversation.ownerCorrection(sessionId)"))
        assertTrue(bind.contains("continuousConversation.assistantSpeechQueued(answer)"))
        assertTrue(bind.contains("dialogConductor.replySpeechStarted(dialogNow())"))
        assertTrue(bind.contains("rearmConversationAfterDialogEnded()"))
        val rearm = section(activity, "private fun rearmConversationAfterDialogEnded()", "private inner class DialogHostAdapter")
        // Never a second round over a running one, never for a conversation that no longer listens, never in the
        // background (there the existing foreground recovery decides).
        assertTrue(rearm.contains("dialogConductor.active || dialogRoundActive() || voiceListening"))
        assertTrue(rearm.contains("!foregroundLearningActive"))
        assertTrue(rearm.contains("continuousConversation.listeningTurn(sessionId) == null"))
        assertTrue(rearm.contains("mainHandler.postDelayed(conversationListen, CONVERSATION_RETRY_DELAY_MS)"))
        // The side jobs are asked in the order of the classic stop word: a mission first, then a desk job, then an area
        // job on the device (case file); a coding preparation ends as there. Adapted with the coordinator's decision
        // (Spur-Freigabe 18.12.2026, voice/DialogSideJobStop): in the dialogue course the area job and the preparation
        // end only on a classic stop word, so the expression is no longer copied from the classic branch – every word
        // that reaches that branch is a classic stop word. Mission and desk still decide by their own words, first.
        val stop = section(activity, "private fun stopDialogSideJobs(spoken: String)", "private fun bindDialogSideAnswer(")
        val classic = section(activity, "ContinuousConversationMode.Decision.STOP -> {", "ContinuousConversationMode.Decision.PAUSE")
        val sideJobs = "if (!ownerMission.intercept(spoken.trim()) && !ownerDocumentDesk.stop(spoken.trim())) stopOwnerAreaDeviceJob()"
        assertTrue(classic, classic.contains(sideJobs) && classic.contains("codingAgents.stopPreparing()"))
        val asked = stop.indexOf("val answered = ownerMission.intercept(word) || ownerDocumentDesk.stop(word)")
        assertTrue(stop, asked >= 0 && stop.indexOf("stopOwnerAreaDeviceJob()") > asked &&
            stop.indexOf("codingAgents.stopPreparing()") > stop.indexOf("stopOwnerAreaDeviceJob()"))
        assertTrue(stop, stop.contains("val area = classic && !answered && stopOwnerAreaDeviceJob()"))
        assertTrue(stop, stop.contains("val preparation = classic && codingAgents.stopPreparing()"))
        // The end word ends the conversation: its side-job answer is spoken to the end without any binding.
        val end = section(activity, "override fun endConversation(spoken: String)", "override fun restConversation(")
        assertTrue(end.contains("stopDialogSideJobs(spoken)"))
        assertFalse(end.contains("bindDialogSideAnswer"))
        // Choosing the classic course in the middle of a question of the dialogue does not leave the microphone shut.
        assertTrue(activity.contains("flowOff = { dialogConductor.end(); rearmConversationAfterDialogEnded() }"))
    }

    @Test fun theExistingModeBindsSuchAnAnswerOnlyThroughTheCorrectionPath() {
        // Without the binding the answer is no reply: the mode keeps listening and ignores its end.
        val unbound = ContinuousConversationMode()
        assertTrue(unbound.start("probe"))
        unbound.assistantSpeechQueued("side-answer")
        assertEquals(State.LISTENING, unbound.state)
        assertNotNull("a recogniser round would start over the answer", unbound.listeningTurn("probe"))
        assertEquals(Decision.IGNORE, unbound.assistantSpeechFinished("side-answer", interrupted = false))

        // With the binding: no recogniser round while the answer is spoken, listening again after it.
        val mode = ContinuousConversationMode()
        assertTrue(mode.start("probe"))
        assertTrue(mode.ownerCorrection("probe"))
        mode.assistantSpeechQueued("side-answer")
        assertEquals(State.SPEAKING, mode.state)
        assertNull(mode.listeningTurn("probe"))
        assertEquals(Decision.LISTEN, mode.assistantSpeechFinished("side-answer", interrupted = false))
        assertEquals(Decision.LISTEN, mode.resume("probe", canListen = true, busy = false))
        assertNotNull(mode.listeningTurn("probe"))
    }

    private class BindingHost : DialogConductor.Host {
        lateinit var conductor: DialogConductor
        val calls = ArrayList<String>()
        var now = 0L
        override fun settings() = DialogConductor.Settings(timing = DialogTiming(2_000L, 20_000L))
        override fun listen(cold: Boolean) { calls += "listen" }
        override fun stopListening() { calls += "stopListening" }
        override fun handOver(text: String) { calls += "handOver:$text" }
        override fun speakPrompt(text: String) { calls += "say:$text" }
        override fun stopSpeaking() { calls += "stopSpeaking" }
        override fun cancelWork() { calls += "cancelWork" }
        override fun changeVolume(louder: Boolean): String = "Okay."
        // As the app: the side job answers at once and that answer is bound as the reply (re-entrant call).
        override fun haltJobs(spoken: String) {
            calls += "haltJobs:$spoken"
            conductor.replySpeechStarted(now)
        }
        override fun offerResume() { calls += "offerResume" }
        override fun acknowledge() { calls += "acknowledge" }
        override fun endConversation(spoken: String) { calls += "end:$spoken" }
        override fun restConversation(reason: Reason) { calls += "rest:$reason" }
        override fun offerAnnouncement() { calls += "offerAnnouncement" }
        override fun wakeAt(atMs: Long?) = Unit
        override fun effectOf(text: String) = AskBack.Effect.NONE
    }

    @Test fun theConductorClosesTheMicrophoneForTheBoundAnswerAndOpensItAfterTheGap() {
        val host = BindingHost()
        val conductor = DialogConductor(host).also { host.conductor = it }
        conductor.roundStarted(0L)
        conductor.recognized(900L, "Schreib eine Notiz", 0.9f)
        host.now = 1_800L
        conductor.roundStarted(1_300L)
        conductor.recognized(1_800L, "Stopp", 0.9f)
        assertEquals(listOf("haltJobs:Stopp"), host.calls.filter { it.startsWith("haltJobs:") })
        assertEquals(Phase.SPEAKING, conductor.phase)
        // The round requested after „Stopp“ is withdrawn before the answer is spoken.
        assertTrue(host.calls.lastIndexOf("stopListening") > host.calls.lastIndexOf("listen"))
        assertFalse(conductor.microphoneOpen(1_800L))
        conductor.replySpeechFinished(4_000L)
        assertEquals(Phase.LISTENING, conductor.phase)
        assertFalse("the own voice fades first", conductor.microphoneOpen(4_000L))
        assertTrue(conductor.microphoneOpen(4_000L + DialogTiming.RESUME_GAP_MS))
        assertTrue("nothing of the dropped turn is handed over", host.calls.none { it.startsWith("handOver:") })
    }
}
