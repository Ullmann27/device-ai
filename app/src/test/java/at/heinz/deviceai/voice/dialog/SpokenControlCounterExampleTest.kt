package at.heinz.deviceai.voice.dialog

import at.heinz.deviceai.voice.dialog.SpokenControl.Control
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * Counter-examples of the cross-check (Gegenprüfung), in addition to the builder's lists: questions ABOUT the voice
 * or the conversation are no orders, and short requests of the neighbouring areas (media, home, car, phone) stay
 * with them. All sentences are invented examples.
 */
class SpokenControlCounterExampleTest {
    @Test fun questionsAboutTheVoiceOrTheConversationAreNoControls() {
        val questions = listOf(
            "Warum sprichst du so laut?", "Ist das zu laut?", "Wie laut ist es?", "Bin ich zu laut?",
            "Hörst du mich?", "Kannst du mich hören?", "Ich höre dich nicht gut", "Hörst du mich nicht?",
            "Sprichst du lauter als vorhin?", "Warum bist du so leise?", "Ist das schon das Ende?",
            "Warum stopp?", "Was heißt Pause?", "Soll ich warten?", "Wie lange soll ich warten?",
            "Hast du Pause?", "Wann ist Schluss?", "Reicht das?", "Ist es dir zu laut?")
        for (text in questions) assertNull("a question is no order: '$text'", SpokenControl.parse(text))
    }

    @Test fun shortRequestsOfTheNeighbouringAreasStayWithThem() {
        val theirs = listOf(
            // media and home: a bare „lauter“/„leiser“ or a named object belongs to them
            "Lauter", "Leiser", "Mach lauter", "Mach leiser", "Mach den Fernseher leiser", "Pause die Musik",
            "Mach Pause mit der Musik", "Schluss mit dem Video", "Ruhe im Wohnzimmer", "Sei still, Fernseher",
            // car and phone
            "Halt an der nächsten Tankstelle", "Hör auf zu navigieren", "Ende der Durchsage", "Stopp den Timer",
            "Beende die Aufnahme", "Warte auf mich an der Ecke",
            // owner thinking aloud with content: the dialogue waits for the rest, it is no control word
            "Moment, ich suche das Dokument", "Augenblick, wo war das noch", "Sekunde, ich schaue nach")
        for (text in theirs) assertNull("must stay with its area: '$text'", SpokenControl.parse(text))
    }

    @Test fun onlyTheDialoguesOwnWordsCountAndTheyStayWhatTheyAre() {
        // The plain words keep their meaning; the courtesy word and the name change nothing.
        assertEquals(Control.HALT, SpokenControl.parse("Stopp bitte"))
        assertEquals(Control.END, SpokenControl.parse("Jarvis, Gespräch beenden"))
        assertEquals(Control.WAIT, SpokenControl.parse("Moment mal"))
        assertEquals(Control.LOUDER, SpokenControl.parse("Kannst du bitte lauter sprechen?"))
        // „weiter“ in another sense is no resume of the interrupted reply.
        for (text in listOf("Weiter so", "Wie geht es weiter?", "Weiter nach links", "Mach weiter mit dem Video"))
            assertFalse("no resume: '$text'", SpokenControl.resumes(text))
    }
}
