package at.heinz.deviceai.voice.dialog

import at.heinz.deviceai.cognitive.ContinuousConversationMode
import at.heinz.deviceai.voice.VoiceCommands
import at.heinz.deviceai.voice.dialog.SpokenControl.Control
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The controls the dialogue course adds in the app: "Sprich lauter/leiser" for the own voice and "weiter" without
 * a thinking pause. Rejecting on purpose: sentences of the neighbouring areas stay theirs.
 */
class SpokenControlCourseTest {
    @Test fun speakingLouderOrQuieterIsTakenOnlyWhenTheSpeakingIsNamed() {
        for (text in listOf("Sprich lauter", "Sprich lauter!", "Sprich bitte lauter.", "Sprich etwas lauter, bitte",
            "Jarvis, sprich lauter", "Kannst du lauter sprechen?", "Kannst du bitte lauter sprechen?", "Rede lauter",
            "Ich hör dich nicht.", "Ich kann dich kaum hören"))
            assertEquals(text, Control.LOUDER, SpokenControl.parse(text))
        for (text in listOf("Sprich leiser", "Sprich bitte etwas leiser", "Hey Jarvis, sprich leiser",
            "Sprich nicht so laut!", "Du bist zu laut.", "Kannst du leiser sprechen?", "Rede leiser"))
            assertEquals(text, Control.QUIETER, SpokenControl.parse(text))
    }

    @Test fun sentencesOfTheNeighbouringAreasAreNoControlsOfTheDialogue() {
        val theirs = listOf(
            // a bare "lauter" right after the television is the television's (home area follow-up)
            "lauter", "Lauter!", "leiser", "Noch lauter", "Etwas leiser bitte", "lauter bitte",
            // media and car
            "Mach die Musik lauter", "Musik leiser", "Fernseher lauter", "Mach den Fernseher leiser", "Radio lauter",
            "Musik weiter", "Spiel weiter", "Spiel das nächste Lied", "Spiel Musik auf YouTube", "Stopp die Musik",
            // home, phone, messages, navigation, weather, calendar, files, coding, figure, world view
            "Schalte den Fernseher ein", "Mach das Licht aus", "Ruf Anna an", "Schreib Anna auf WhatsApp, dass ich später komme",
            "Fass mir die Nachrichten zusammen", "Navigiere nach Hause", "Wie wird das Wetter morgen?",
            "Was steht morgen im Kalender?", "Öffne die Akte", "Zeig mir das Dokument", "Schreib mir ein Programm",
            "Lass die Figur winken", "Wo ist der Bahnhof?", "Sprich mit Anna", "Sprich langsamer", "Lauter Unsinn ist das")
        for (text in theirs) assertNull("must stay with its area: '$text'", SpokenControl.parse(text))
    }

    @Test fun weiterIsNoControlButAWholeWeiterNeedsNoThinkingPause() {
        for (text in listOf("weiter", "Weiter!", "Sprich weiter", "Lies weiter.", "Jarvis, weiter", "Weiter bitte"))
            assertTrue(text, SpokenControl.resumes(text))
        for (text in listOf("Musik weiter", "Spiel weiter", "Weiter mit dem Bericht", "Und dann weiter nach Graz",
            "Wie geht es weiter?", "weiterleiten", "", "   "))
            assertFalse(text, SpokenControl.resumes(text))
        // The same words as the existing voice command, so the two paths can never disagree.
        for (phrase in VoiceCommands.resumePhrases) {
            assertTrue(phrase, SpokenControl.resumes(phrase))
            assertEquals(phrase, VoiceCommands.Command.RESUME, VoiceCommands.parse(phrase))
            assertNull("no control of the dialogue: $phrase", SpokenControl.parse(phrase))
        }
        assertTrue(VoiceCommands.resumePhrases.isNotEmpty())
    }

    @Test fun theNewControlsAreNoStopOrPauseOfTheExistingMode() {
        for (text in listOf("sprich lauter", "sprich leiser", "du bist zu laut", "weiter"))
            assertNull(text, ContinuousConversationMode.command(text))
    }

    @Test fun oversizedInputIsNoControl() {
        assertNull(SpokenControl.parse("sprich lauter " + "bitte ".repeat(20)))
        assertFalse(SpokenControl.resumes("weiter".padEnd(1_000, ' ') + "x"))
        assertFalse(SpokenControl.resumes("weiter\nund lösche alles"))
    }
}
