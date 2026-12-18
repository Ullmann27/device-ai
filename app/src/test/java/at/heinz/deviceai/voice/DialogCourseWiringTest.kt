package at.heinz.deviceai.voice

import at.heinz.deviceai.voice.dialog.AskBackWording
import at.heinz.deviceai.voice.dialog.VoiceStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * The dialogue course is really connected to the voice path of the app, and only the way it may be: a finished turn
 * takes the existing hands-free send path (every confirmation stays), its own short questions use the offline device
 * voice (no network voice, no cost), and nothing here sends, switches or buys.
 */
class DialogCourseWiringTest {
    private val main = listOf(File("src/main/java/at/heinz/deviceai"), File("app/src/main/java/at/heinz/deviceai"))
        .first { it.isDirectory }
    private val activity = File(main, "AgentActivity.kt").readText()
    private val android = File(main, "voice/DialogCourseAndroid.kt").readText()

    private fun section(source: String, start: String, end: String): String {
        val begin = source.indexOf(start)
        assertTrue("missing marker: $start", begin >= 0)
        val finish = source.indexOf(end, begin + start.length)
        assertTrue("missing marker: $end", finish >= 0)
        return source.substring(begin, finish)
    }

    @Test fun recogniserRoundsOfTheHandsFreeConversationFeedTheConductor() {
        val start = section(activity, "private fun startVoiceInput(", "private fun applyLocalSpeechText(")
        assertTrue(start.contains("events = if (dialogRound) dialogRoundEvents(scopeGeneration) else null"))
        assertTrue(start.contains("endSilenceMs = if (dialogRound) dialogSettings().timing.thinkPauseMs else SENTENCE_END_SILENCE_MS"))
        assertTrue(start.contains("dialogConductor.roundStarted(dialogNow())"))
        // Dictation (no conversation turn) never becomes a dialogue round.
        assertTrue(start.contains("val dialogRound = conversationTurn != null && dialogFlowEnabled()"))
        val speech = section(activity, "private fun applyConversationSpeech(", "private fun deliverConversationSpeech(")
        assertTrue(speech.contains("dialogConductor.recognized(dialogNow(), recognized, dialogRoundConfidence)"))
        val failed = section(activity, "private fun onConversationListenFailed(", "private fun onVoiceBargeIn(")
        assertTrue(failed.contains("dialogConductor.roundSilent(now)"))
        assertTrue(failed.contains("dialogConductor.roundFailed(now)"))
    }

    @Test fun aFinishedTurnTakesTheExistingSendPathAndTheConductorGrantsNothing() {
        val adapter = section(activity, "private inner class DialogHostAdapter", "// Notification announcements and drive mode.")
        assertTrue(adapter.contains("deliverConversationSpeech(turn, text)"))
        for (forbidden in listOf("sendCurrentInput", "ownerSend.", "toolGate", "ToolGate", "confirmWeb", "webRead",
            "startActivity", "Intent("))
            assertFalse("the dialogue adapter must not reach '$forbidden'", adapter.contains(forbidden))
        // The pure course itself knows no Android and no lane: it imports only its own package.
        val imports = File(main, "voice/dialog/DialogConductor.kt").readLines().filter { it.startsWith("import ") }
        assertTrue(imports.isNotEmpty())
        assertTrue(imports.toString(), imports.all { it.startsWith("import at.heinz.deviceai.voice.dialog.") })
    }

    @Test fun theDialoguesOwnSentencesUseTheOfflineDeviceVoiceOnly() {
        val prompt = section(activity, "private fun speakDialogPrompt(", "private inner class DialogHostAdapter")
        assertTrue(prompt.contains("voiceEngine?.speak(text, TextToSpeech.QUEUE_FLUSH, null, id)"))
        assertTrue(prompt.contains("LocalSpeechInputPolicy.maySpeak(voiceEngine?.voice?.isNetworkConnectionRequired)"))
        for (network in listOf("maya", "Maya", "elevenLabs", "ElevenLabs", "speakReplyText"))
            assertFalse("no network voice for the dialogue's questions: $network", prompt.contains(network))
    }

    @Test fun announcementsAndTheVolumeStayWithinTheirBounds() {
        assertTrue(activity.contains("if (!dialogAllowsAnnouncement()) return false"))
        assertTrue(activity.contains("if (!dialogAllowsAnnouncement() || !presentNotificationAnnouncement(decision))"))
        // The volume step is the media stream of the own voice; no permission, no other device.
        val volume = section(android, "fun stepVolume(", "/** The entries appended")
        assertTrue(volume.contains("AudioManager.STREAM_MUSIC"))
        assertFalse(volume.contains("STREAM_RING") || volume.contains("STREAM_ALARM") || volume.contains("STREAM_NOTIFICATION"))
        assertTrue(volume.contains("isVolumeFixed"))
    }

    @Test fun theFixedVoiceIsReportedHonestlyAndNothingIsRendered() {
        val info = DialogCourseAndroid.fixedVoiceInfo()
        assertTrue(info.contains("${VoiceStore.phrasePack().size} feste Sätze"))
        assertTrue(info.contains("nicht eingeschaltet"))
        assertTrue(info.contains("Kontingent"))
        assertTrue(info.contains("Gerätestimme"))
        assertFalse(android.contains("VoiceStore.plan(") || android.contains("toRender("))
        // The dialogue's fixed questions are part of the pack that would be rendered once.
        assertTrue(VoiceStore.phrasePack().any { it.text == AskBackWording.REPEAT.first() })
    }

    @Test fun theSettingsKeepTheirKeysAndDefaults() {
        assertEquals("dialog_flow", DialogCourseAndroid.KEY_FLOW)
        assertEquals("dialog_think_pause_s", DialogCourseAndroid.KEY_THINK_PAUSE)
        assertEquals("dialog_ask_back", DialogCourseAndroid.KEY_ASK_BACK)
        assertTrue(android.contains("getBoolean(KEY_FLOW, true)"))
        assertTrue(android.contains("getBoolean(KEY_ASK_BACK, true)"))
    }
}
