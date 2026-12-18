package at.heinz.deviceai.voice

import at.heinz.deviceai.voice.dialog.SpokenControl
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Coordinator's decision: in the dialogue course an area job on the device and an order of the coding workshop still
 * being prepared end only on a classic stop word (the words of the classic course); „sei still“, „Ruhe“, „das reicht“,
 * „Schluss für heute“ end the speaking or the conversation, never such a job. The wiring: DialogSideJobStopWiringTest.
 */
class DialogSideJobStopTest {
    @Test fun theClassicStopWordsEndAJobBesideTheConversation() {
        for (word in listOf("Stopp", "stop", "Halt!", "Ende", "beenden", "Gespräch beenden", "Gespräch stoppen",
                "Gesprächsmodus beenden", "Gesprächsmodus aus", "Beende das Gespräch", "Stopp.")) {
            assertTrue(word, DialogSideJobStop.endsDeviceWork(word))
        }
        // As the dialogue hears a control: with the name or a courtesy word around it.
        for (word in listOf("Jarvis, stopp", "Hey Jarvis stopp", "Stopp bitte", "Bitte Ende")) {
            assertTrue(word, DialogSideJobStop.endsDeviceWork(word))
        }
    }

    @Test fun wordsForTheVoiceOrTheConversationLeaveSuchAJobRunning() {
        // Counterexamples: halt words of the dialogue that are no classic stop word, its end words „Schluss“ and
        // „Schluss für heute“, the pause and wait words, and a sentence that only contains a stop word.
        for (word in listOf("Sei still", "sei ruhig", "Ruhe", "Ruhe!", "Das reicht", "es reicht", "danke das reicht",
                "Hör auf", "aufhören", "Schluss für heute", "Schluss", "Pause", "Warte", "Moment",
                "Stopp die Musik", "Jarvis, sei still", "", "   ")) {
            assertFalse(word, DialogSideJobStop.endsDeviceWork(word))
        }
        assertFalse("without words (a tap, a barge-in) nothing of this kind ends", DialogSideJobStop.endsDeviceWork(null))
    }

    @Test fun theOwnersNameForTheAssistantIsTakenOffToo() {
        val names = SpokenControl.DEFAULT_NAMES + "mira"
        assertTrue(DialogSideJobStop.endsDeviceWork("Mira, stopp", names))
        assertFalse(DialogSideJobStop.endsDeviceWork("Mira, sei still", names))
        assertFalse("another name is not taken off", DialogSideJobStop.endsDeviceWork("Mira, stopp"))
    }

    @Test fun theImmediateAnswerIsShortAndClaimsNothingDone() {
        assertEquals("Ich breche das ab.", DialogSideJobStop.ACKNOWLEDGEMENT)
    }
}
