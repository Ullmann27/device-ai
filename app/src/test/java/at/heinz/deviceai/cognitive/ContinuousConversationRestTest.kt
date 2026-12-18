package at.heinz.deviceai.cognitive

import at.heinz.deviceai.cognitive.ContinuousConversationMode.Decision
import at.heinz.deviceai.cognitive.ContinuousConversationMode.State
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The dialogue course rests the conversation (pause word, used-up window) exactly like the silent limit does. */
class ContinuousConversationRestTest {
    @Test fun restPausesUntilTheNextTapAndOnlyOnce() {
        val mode = ContinuousConversationMode()
        assertEquals(Decision.IGNORE, mode.rest())
        assertTrue(mode.start("probe"))
        val turn = mode.listeningTurn("probe")
        assertEquals(Decision.PAUSE, mode.rest())
        assertEquals(State.PAUSED, mode.state)
        assertTrue("the next start uses a fresh recogniser, as after the silent limit", mode.coldRecognizerRecommended)
        assertNull(mode.listeningTurn("probe"))
        // A late result of the round before the rest is not taken.
        assertEquals(Decision.IGNORE, mode.recognized(turn ?: -1L, "probe", "Wie spät ist es?"))
        assertEquals(Decision.IGNORE, mode.rest())
        assertEquals(Decision.LISTEN, mode.ownerTap("probe"))
        assertEquals(State.LISTENING, mode.state)
        assertNotNull(mode.listeningTurn("probe"))
    }

    @Test fun restWhileTheAssistantSpeaksNoLongerWaitsForTheReply() {
        val mode = ContinuousConversationMode()
        assertTrue(mode.start("probe"))
        val turn = mode.listeningTurn("probe") ?: error("not listening")
        assertEquals(Decision.SEND, mode.recognized(turn, "probe", "Erzähl mir einen Witz"))
        mode.assistantSpeechQueued("reply-1")
        assertEquals(State.SPEAKING, mode.state)
        assertEquals(Decision.PAUSE, mode.rest())
        assertEquals(Decision.IGNORE, mode.assistantSpeechFinished("reply-1", interrupted = false))
        assertEquals(State.PAUSED, mode.state)
    }

    @Test fun anEndedConversationCannotRest() {
        val mode = ContinuousConversationMode()
        assertTrue(mode.start("probe"))
        mode.stop()
        assertEquals(Decision.IGNORE, mode.rest())
        assertEquals(State.OFF, mode.state)
    }
}
