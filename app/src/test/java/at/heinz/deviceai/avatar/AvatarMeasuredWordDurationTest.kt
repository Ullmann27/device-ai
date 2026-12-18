package at.heinz.deviceai.avatar

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A voice that reports how long it speaks each word (ElevenLabs character timing) lets the mouth shapes follow that
 * measured time. Engines without such timing keep the fixed estimate, unchanged. The shapes themselves remain the
 * German grapheme approximation: this test is about when they happen, not which they are.
 */
class AvatarMeasuredWordDurationTest {
    /** "Bus" = SIL, PP, U, SS: four cues. */
    private fun cues(spokenMs: Long?): List<AvatarEvent.VisemeCue> {
        val events = mutableListOf<AvatarEvent>()
        val director = AvatarDirector(AvatarSink(events::add)) { 1_000L }
        director.speechStarted("a", "Bus")
        assertTrue(director.wordRange("a", 0, 3, audioFrame = 0, spokenMs = spokenMs))
        return events.filterIsInstance<AvatarEvent.VisemeCue>().also { assertEquals(4, it.size) }
    }

    private fun starts(cues: List<AvatarEvent.VisemeCue>) = cues.map { it.atMillis - 1_000L }
    private fun each(cues: List<AvatarEvent.VisemeCue>) = cues.map { it.durationMs }.distinct().single()

    @Test fun withoutVoiceTimingTheEstimateIsUnchanged() {
        val cues = cues(null)
        assertEquals(80L, each(cues))
        assertEquals(listOf(0L, 80L, 160L, 240L), starts(cues))
    }

    @Test fun aShortSpokenWordFinishesItsMouthShapesInThatTime() {
        val cues = cues(200L)
        assertEquals(50L, each(cues))
        assertEquals(listOf(0L, 50L, 100L, 150L), starts(cues))
    }

    @Test fun aLongSpokenWordKeepsTheMouthMovingUntilItsEnd() {
        val cues = cues(1_000L)
        assertEquals(250L, each(cues))
        assertEquals(listOf(0L, 250L, 500L, 750L), starts(cues))
    }

    @Test fun measuredTimeChangesOnlyTheTimingNeverTheShapes() {
        assertEquals(cues(null).map { it.viseme to it.weight }, cues(700L).map { it.viseme to it.weight })
    }

    @Test fun implausibleDurationsAreBounded() {
        // Shorter than one mouth shape can be shown: every shape still gets the minimum time.
        assertEquals(40L, each(cues(20L)))
        // A word "held" for ten seconds (a pause folded into the timing) never freezes one shape for seconds.
        assertEquals(400L, each(cues(10_000L)))
    }

    @Test fun zeroOrNegativeDurationsFallBackToTheEstimate() {
        assertEquals(80L, each(cues(0L)))
        assertEquals(80L, each(cues(-5L)))
    }
}
