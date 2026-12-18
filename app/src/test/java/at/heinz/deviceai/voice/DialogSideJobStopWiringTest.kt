package at.heinz.deviceai.voice

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * The jobs beside the hands-free conversation in the dialogue course (coordinator's decision, as in the classic
 * course): an area job on the device (the case file's build, a quote check) and an order of the coding workshop still
 * being prepared end only on a classic stop word – also when the word comes over running work (cancelWork). A mission
 * and the document desk keep deciding by their own words, first. A job that really ended is answered at once („Ich
 * breche das ab.“), so the answer is the reply the conversation waits for; its lane's closing message follows when the
 * worker has returned. The decision itself: DialogSideJobStopTest. These checks read the activity source
 * (Robolectric cannot load here); spaces and line breaks may change.
 */
class DialogSideJobStopWiringTest {
    private val main = listOf(File("src/main/java/at/heinz/deviceai"), File("app/src/main/java/at/heinz/deviceai"))
        .first { it.isDirectory }
    private val activity = File(main, "AgentActivity.kt").readText()

    private fun section(start: String, end: String): String {
        val begin = activity.indexOf(start)
        assertTrue("missing marker: $start", begin >= 0)
        val finish = activity.indexOf(end, begin + start.length)
        assertTrue("missing marker: $end", finish >= 0)
        return activity.substring(begin, finish)
    }

    private fun has(text: String, pattern: String) = Regex(pattern).containsMatchIn(text)

    private val sideJobs get() = section("private fun stopDialogSideJobs(spoken: String)", "private fun bindDialogSideAnswer(")

    @Test fun theDialogueCourseEndsSuchAJobOnlyOnAClassicStopWord() {
        val stop = sideJobs
        assertTrue(stop, has(stop, "val classic = at\\.heinz\\.deviceai\\.voice\\.DialogSideJobStop\\.endsDeviceWork\\(word,\\s*dialogSettings\\(\\)\\.names\\)"))
        // Mission and document desk first, by their own words, as after the classic stop word.
        assertTrue(stop, has(stop, "val answered = ownerMission\\.intercept\\(word\\)\\s*\\|\\|\\s*ownerDocumentDesk\\.stop\\(word\\)"))
        assertTrue(stop, has(stop, "val area = classic\\s*&&\\s*!answered\\s*&&\\s*stopOwnerAreaDeviceJob\\(\\)"))
        assertTrue(stop, has(stop, "val preparation = classic\\s*&&\\s*codingAgents\\.stopPreparing\\(\\)"))
        // The classic branch keeps its course: every word that reaches it is a classic stop word.
        val classic = section("ContinuousConversationMode.Decision.STOP -> {", "ContinuousConversationMode.Decision.PAUSE")
        assertTrue(classic, classic.contains("if (!ownerMission.intercept(spoken.trim()) && " +
            "!ownerDocumentDesk.stop(spoken.trim())) stopOwnerAreaDeviceJob()"))
        assertTrue(classic, classic.contains("codingAgents.stopPreparing()"))
    }

    @Test fun aJobThatReallyEndedIsAnsweredAtOnceAndBound() {
        val stop = sideJobs
        assertTrue(stop, has(stop, "if\\s*\\(\\(area\\s*\\|\\|\\s*preparation\\)\\s*&&\\s*!answered\\)\\s*addAssistantMessage\\(\\s*" +
            "at\\.heinz\\.deviceai\\.voice\\.DialogSideJobStop\\.ACKNOWLEDGEMENT"))
        // While the dialogue listens on, the answer is given before the binding, so it is the awaited reply.
        val halt = section("override fun haltJobs(spoken: String)", "override fun offerResume()")
        assertTrue(halt, halt.indexOf("stopDialogSideJobs(spoken)") in 0 until halt.indexOf("bindDialogSideAnswer(before)"))
        // When the conversation ends, the answer is spoken to the end; the side jobs are asked before it ends.
        val end = section("override fun endConversation(spoken: String)", "override fun restConversation(")
        assertTrue(end, end.indexOf("stopDialogSideJobs(spoken)") in 0 until end.indexOf("endContinuousConversation("))
    }

    @Test fun aStopWordOverRunningWorkEndsAPreparationOnlyWhenItIsClassic() {
        val cancel = section("override fun cancelWork()", "override fun changeVolume(")
        assertTrue(cancel, has(cancel, "val classic = at\\.heinz\\.deviceai\\.voice\\.DialogSideJobStop\\.endsDeviceWork\\(" +
            "dialogHeard,\\s*dialogSettings\\(\\)\\.names\\)"))
        assertTrue(cancel, has(cancel, "if\\s*\\(classic\\)\\s*codingAgents\\.stopPreparing\\(\\)"))
        // An area job on the device holds the lane: other words over it leave it running; any other work ends as before.
        assertTrue(cancel, has(cancel, "if\\s*\\(classic\\s*\\|\\|\\s*ownerAreaDeviceCancellation\\s*==\\s*null\\)\\s*\\n?\\s*" +
            "cancelLocalRequest\\(preserveContinuousMode = continuousConversation\\.active, announceDraftStop = false\\)"))
        assertTrue(cancel, cancel.contains("ownerMission.stopRequested()"))
        // What the owner said reaches cancelWork: set right before the conductor hears it, cleared after.
        val apply = section("private fun applyConversationSpeech(turnToken: Long, recognized: String)",
            "private fun deliverConversationSpeech(")
        val set = apply.indexOf("dialogHeard = recognized")
        val call = apply.indexOf("dialogConductor.recognized(dialogNow(), recognized, dialogRoundConfidence)")
        assertTrue(apply, set in 0 until call)
        assertTrue(apply, apply.indexOf("dialogHeard = null", call) > call)
    }
}
