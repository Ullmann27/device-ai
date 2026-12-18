package at.heinz.deviceai.voice

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The rest of an interrupted private reply keeps the reply's mark „device voice only“, so „weiter“ never reads it
 * with the cloud voice (the wiring: PrivateReplyResumeWiringTest). The texts are invented examples.
 */
class PrivateReplyResumeTest {
    private var now = 0L
    private val speech = ResumableReplySpeech { now }

    private fun interruptAfterFirstPiece(turn: String) {
        speech.pieceStarted(turn, 0)
        speech.pieceFinished(turn, 0)
        speech.pieceStarted(turn, 1)
        speech.ended(turn, interrupted = true)
    }

    @Test fun theRestOfAPrivateReplyKeepsItsMark() {
        speech.begin("reply-1", "s1", listOf("Anruf von Anna Beispiel.", "Um 9 Uhr.", "Zweimal."), deviceVoiceOnly = true)
        interruptAfterFirstPiece("reply-1")
        val rest = speech.takeRest("s1")!!
        assertEquals(listOf("Um 9 Uhr.", "Zweimal."), rest)
        assertTrue(rest.deviceVoiceOnly)
        assertEquals("Um 9 Uhr. Zweimal.", rest.joinToString(" "))
        assertNull("taken once", speech.takeRest("s1"))
    }

    @Test fun anOrdinaryReplyHasNoMarkAndNoMarkOutlivesItsReply() {
        speech.begin("reply-1", "s1", listOf("Erster Satz.", "Zweiter Satz."))
        interruptAfterFirstPiece("reply-1")
        assertFalse(speech.takeRest("s1")!!.deviceVoiceOnly)
        // A private reply cut off, then an ordinary one cut off: the ordinary rest is the one kept, without the mark.
        speech.begin("reply-2", "s1", listOf("Privat eins.", "Privat zwei."), deviceVoiceOnly = true)
        interruptAfterFirstPiece("reply-2")
        speech.begin("reply-3", "s1", listOf("Offen eins.", "Offen zwei."))
        interruptAfterFirstPiece("reply-3")
        val rest = speech.takeRest("s1")!!
        assertEquals(listOf("Offen zwei."), rest)
        assertFalse(rest.deviceVoiceOnly)
        // An ordinary reply cut off, then a private one: the private rest with its mark.
        speech.begin("reply-4", "s1", listOf("Offen eins.", "Offen zwei."))
        interruptAfterFirstPiece("reply-4")
        speech.begin("reply-5", "s1", listOf("Privat eins.", "Privat zwei."), deviceVoiceOnly = true)
        interruptAfterFirstPiece("reply-5")
        assertTrue(speech.takeRest("s1")!!.deviceVoiceOnly)
    }

    @Test fun aPrivateRestStaysInItsChatAndItsTime() {
        speech.begin("reply-1", "s1", listOf("Anruf von Anna Beispiel.", "Um 9 Uhr."), deviceVoiceOnly = true)
        interruptAfterFirstPiece("reply-1")
        assertNull("another chat cannot resume it", speech.takeRest("s2"))
        now += ResumableReplySpeech.TTL_MS + 1
        assertNull(speech.takeRest("s1"))
    }
}
