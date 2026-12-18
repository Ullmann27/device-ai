package at.heinz.deviceai.cognitive

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Speech begin and end and the recogniser's score reach the dialogue course only for the current round, never after
 * it ended or was replaced; dictation passes no events and behaves as before.
 */
class LocalSpeechRoundEventsTest {
    private class Platform : LocalSpeechSession.Platform {
        val recognizers = mutableListOf<Recognizer>()
        override fun available() = true
        override fun microphoneGranted() = true
        override fun create(callbacks: LocalSpeechSession.Callbacks): LocalSpeechSession.Recognizer =
            Recognizer(callbacks).also { recognizers += it }
        override fun scheduleTimeout(task: () -> Unit): () -> Unit = {}
    }

    private class Recognizer(val callbacks: LocalSpeechSession.Callbacks) : LocalSpeechSession.Recognizer {
        override fun start() {}
        override fun cancel() {}
        override fun destroy() {}
    }

    private class Events : LocalSpeechSession.RoundEvents {
        val seen = mutableListOf<String>()
        override fun began() { seen += "began" }
        override fun ended() { seen += "ended" }
        override fun scored(confidence: Float?) { seen += "scored:$confidence" }
    }

    private class Fixture {
        val platform = Platform()
        val session = LocalSpeechSession(platform) { 0L }
        val texts = mutableListOf<String>()
        fun start(events: LocalSpeechSession.RoundEvents?): Recognizer {
            session.start({}, { texts += it }, {}, null, events)
            return platform.recognizers.last()
        }
    }

    @Test fun theCurrentRoundReportsSpeechAndItsScoreBeforeTheText() {
        val f = Fixture()
        val events = Events()
        val round = f.start(events)
        round.callbacks.ready()
        round.callbacks.speechBegan()
        round.callbacks.speechEnded()
        round.callbacks.scored(0.75f)
        round.callbacks.result("Wie spät ist es")
        assertEquals(listOf("began", "ended", "scored:0.75"), events.seen)
        assertEquals(listOf("Wie spät ist es"), f.texts)
        // Nothing after the round is over.
        round.callbacks.speechBegan()
        round.callbacks.scored(0.5f)
        assertEquals(3, events.seen.size)
    }

    @Test fun aMissingOrMeaninglessScoreIsReportedAsNone() {
        for (raw in listOf<Float?>(null, -1f, 0f, Float.NaN, 1.5f, Float.POSITIVE_INFINITY)) {
            val events = Events()
            Fixture().start(events).callbacks.scored(raw)
            assertEquals("raw $raw", listOf("scored:null"), events.seen)
        }
        val events = Events()
        Fixture().start(events).callbacks.scored(1f)
        assertEquals(listOf("scored:1.0"), events.seen)
    }

    @Test fun aReplacedOrCancelledRoundStaysSilent() {
        val f = Fixture()
        val old = Events()
        val first = f.start(old)
        val current = Events()
        val second = f.start(current)
        first.callbacks.speechBegan()
        first.callbacks.speechEnded()
        first.callbacks.scored(0.9f)
        assertTrue(old.seen.isEmpty())
        assertTrue(current.seen.isEmpty())
        second.callbacks.speechBegan()
        assertEquals(listOf("began"), current.seen)
        f.session.cancel()
        second.callbacks.speechEnded()
        second.callbacks.scored(0.9f)
        assertEquals(listOf("began"), current.seen)
    }

    @Test fun dictationWithoutEventsWorksAsBefore() {
        val f = Fixture()
        val round = f.start(null)
        round.callbacks.ready()
        round.callbacks.speechBegan()
        round.callbacks.speechEnded()
        round.callbacks.scored(0.4f)
        round.callbacks.result("Notiz für morgen")
        assertEquals(listOf("Notiz für morgen"), f.texts)
    }
}
