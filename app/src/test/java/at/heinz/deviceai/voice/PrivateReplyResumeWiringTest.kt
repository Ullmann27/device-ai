package at.heinz.deviceai.voice

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * A private reply (replyPrivate: call log, SMS, the whole vehicle number) is spoken with the device voice only. It can
 * be interrupted like any other reply, and its unspoken rest must keep that mark: „weiter“ reads it again with the
 * device voice, never with the cloud voice. „weiter“ is the only way an interrupted rest is spoken again: the dialogue
 * course hands „weiter“ to the normal send path, offerResume only shows a hint, and a failed cloud piece falls back to
 * the device voice. The behaviour of the mark itself: PrivateReplyResumeTest. These checks read the activity source
 * (Robolectric cannot load here); spaces and line breaks may change.
 */
class PrivateReplyResumeWiringTest {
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

    @Test fun theSpokenReplyRecordsWhetherItMayUseTheCloudVoice() {
        val speak = section("private fun speakReplyText(message: String, allowMaya: Boolean, shaped: Boolean)",
            "private fun speakNextChunk(")
        // The mark is the reply's own permission (the caller's and the owner's turn), not whether the cloud voice
        // happened to be available when it was spoken.
        assertTrue(speak, Regex("resumableSpeech\\.begin\\(turn,\\s*sessionId,\\s*pieces,\\s*" +
            "deviceVoiceOnly\\s*=\\s*!\\(allowMaya\\s*&&\\s*ownerReplyAllowsMaya\\)\\)").containsMatchIn(speak))
    }

    @Test fun weiterResumesAPrivateRestWithTheDeviceVoiceOnly() {
        val resume = section("if (command == at.heinz.deviceai.voice.VoiceCommands.Command.RESUME) {", "return true")
        assertTrue(resume, Regex("speakReplyText\\(rest\\.joinToString\\(\" \"\\),\\s*ownerReplyAllowsMaya\\s*&&\\s*" +
            "!rest\\.deviceVoiceOnly,\\s*shaped\\s*=\\s*true\\)").containsMatchIn(resume))
        assertFalse(resume, resume.contains("speakReplyText(rest.joinToString(\" \"), ownerReplyAllowsMaya, shaped = true)"))
    }

    @Test fun weiterIsTheOnlyPathThatSpeaksAnInterruptedRestAgain() {
        assertEquals(1, Regex("resumableSpeech\\.takeRest\\(").findAll(activity).count())
        assertEquals(1, Regex("speakReplyText\\(rest\\b").findAll(activity).count())
        // The dialogue course only points at „weiter“; it speaks nothing of the rest itself.
        val offer = section("override fun offerResume()", "override fun acknowledge()")
        assertFalse(offer, offer.contains("speakReply"))
    }
}
