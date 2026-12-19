package at.heinz.deviceai.heat

import at.heinz.deviceai.heat.StageRestPolicy.Decision
import at.heinz.deviceai.heat.StageRestPolicy.Level
import at.heinz.deviceai.heat.StageRestPolicy.Profile
import at.heinz.deviceai.heat.StageRestPolicy.Reason
import at.heinz.deviceai.heat.StageRestPolicy.Signals
import at.heinz.deviceai.heat.StageRestPolicy.Tier
import at.heinz.deviceai.heat.StageRestPolicy.Timing
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * The stage's rest levels: quiet time lowers the frame cap, any event wakes it, bad input never rests it.
 * Pure decisions; no clock, no timer, no view.
 */
class StageRestPolicyTest {
    private val timing = Timing.of(20_000L, 120_000L)!!
    private val idle = Signals()

    private fun decide(quietMs: Long, signals: Signals = idle, tier: Tier = Tier.FULL, timing: Timing = this.timing): Decision =
        StageRestPolicy.decide(signals, 1_000_000L + quietMs, 1_000_000L, tier, timing)

    // ---- the page's own limits -----------------------------------------------------------------------------------------

    @Test fun awakeFramesAreExactlyThePagesOwnLimits() {
        val assets = listOf(File("src/main/assets"), File("app/src/main/assets")).first { it.isDirectory }
        val bridge = File(assets, "continuum-command03/native-bridge.js").readText(Charsets.UTF_8)
        val table = Regex("""const frameLimits = Object\.freeze\(\{FULL:\[(\d+),(\d+)\],BALANCED:\[(\d+),(\d+)\],REDUCED:\[(\d+),(\d+)\]\}\);""")
            .findAll(bridge).toList()
        assertEquals("the page defines its frame limits exactly once, in the form this test reads", 1, table.size)
        val numbers = table.single().groupValues.drop(1).map(String::toInt)
        assertEquals(numbers[0], Tier.FULL.awakeFrames)
        assertEquals(numbers[2], Tier.BALANCED.awakeFrames)
        assertEquals(numbers[4], Tier.REDUCED.awakeFrames)
    }

    @Test fun everyRestLevelDrawsFewerFramesThanTheOneBeforeAndNeverNone() {
        for (tier in Tier.entries) {
            assertTrue("$tier calm < awake", tier.calmFrames < tier.awakeFrames)
            assertTrue("$tier still < calm", tier.stillFrames < tier.calmFrames)
            assertTrue("$tier still draws at least one frame a second", tier.stillFrames >= 1)
        }
        // A warmer tier never draws more than a cooler one at the same level.
        assertTrue(Tier.BALANCED.calmFrames <= Tier.FULL.calmFrames)
        assertTrue(Tier.REDUCED.calmFrames <= Tier.BALANCED.calmFrames)
        assertTrue(Tier.REDUCED.stillFrames <= Tier.BALANCED.stillFrames)
    }

    // ---- reading tier and profile ------------------------------------------------------------------------------------------

    @Test fun anUnknownTierIsNeverGuessedLower() {
        assertEquals(Tier.FULL, Tier.of(null))
        assertEquals(Tier.FULL, Tier.of(""))
        assertEquals(Tier.FULL, Tier.of("reduced"))
        assertEquals(Tier.FULL, Tier.of(" REDUCED"))
        assertEquals(Tier.FULL, Tier.of("REDUCED\u0000"))
        assertEquals(Tier.FULL, Tier.of("X".repeat(100_000)))
        assertEquals(Tier.BALANCED, Tier.of("BALANCED"))
        assertEquals(Tier.REDUCED, Tier.of("REDUCED"))
        assertEquals(Tier.FULL, Tier.of("FULL"))
    }

    @Test fun anUnknownProfileIsAutomatic() {
        assertEquals(Profile.AUTO, Profile.of(null))
        assertEquals(Profile.AUTO, Profile.of("saver"))
        assertEquals(Profile.AUTO, Profile.of("FULL "))
        assertEquals(Profile.SAVER, Profile.of("SAVER"))
        assertEquals(Profile.FULL, Profile.of("FULL"))
    }

    // ---- timing ------------------------------------------------------------------------------------------------------------

    @Test fun timingRefusesValuesOutOfBoundsOrOutOfOrder() {
        assertNull(Timing.of(Timing.MIN_CALM_MS - 1, null))
        assertNull(Timing.of(0L, 10_000L))
        assertNull(Timing.of(-1L, 10_000L))
        assertNull(Timing.of(Long.MIN_VALUE, null))
        assertNull(Timing.of(Timing.MAX_MS + 1, null))
        assertNull(Timing.of(Long.MAX_VALUE, null))
        assertNull("still must come after calm", Timing.of(10_000L, 10_000L))
        assertNull(Timing.of(10_000L, 9_999L))
        assertNull(Timing.of(10_000L, -1L))
        assertNull(Timing.of(10_000L, Timing.MAX_MS + 1))
        assertNull(Timing.of(10_000L, Long.MAX_VALUE))
        assertNotNull(Timing.of(Timing.MIN_CALM_MS, null))
        assertNotNull(Timing.of(Timing.MIN_CALM_MS, Timing.MIN_CALM_MS + 1))
        assertNotNull(Timing.of(Timing.MAX_MS - 1, Timing.MAX_MS))
        assertNotNull(Timing.of(Timing.MAX_MS, null))
    }

    @Test fun everyDefaultTimingIsValidAndAWarmDeviceRestsSooner() {
        for (profile in Profile.entries) for (tier in Tier.entries) {
            val defaults = Timing.defaults(profile, tier)
            assertEquals("$profile/$tier passes its own check", defaults, Timing.of(defaults.calmAfterMs, defaults.stillAfterMs))
        }
        val full = Timing.defaults(Profile.AUTO, Tier.FULL)
        val balanced = Timing.defaults(Profile.AUTO, Tier.BALANCED)
        val reduced = Timing.defaults(Profile.AUTO, Tier.REDUCED)
        assertTrue(balanced.calmAfterMs < full.calmAfterMs && reduced.calmAfterMs < balanced.calmAfterMs)
        assertTrue(balanced.stillAfterMs!! < full.stillAfterMs!! && reduced.stillAfterMs!! < balanced.stillAfterMs!!)
        // The owner's "full quality" waits longest, "saver" shortest of the profiles at a cool device.
        assertTrue(Timing.defaults(Profile.FULL, Tier.FULL).calmAfterMs > full.calmAfterMs)
        assertTrue(Timing.defaults(Profile.SAVER, Tier.FULL).calmAfterMs < full.calmAfterMs)
    }

    // ---- the decision ------------------------------------------------------------------------------------------------------

    @Test fun aQuietStageCalmsAndThenStandsStillExactlyAtItsTimes() {
        assertEquals(Decision(Level.AWAKE, 30, false, 20_000L, Reason.RECENT, 0L), decide(0L))
        assertEquals(Decision(Level.AWAKE, 30, false, 250L, Reason.RECENT, 19_999L), decide(19_999L))
        assertEquals(Decision(Level.CALM, 12, false, 100_000L, Reason.QUIET, 20_000L), decide(20_000L))
        assertEquals(Decision(Level.CALM, 12, false, 250L, Reason.QUIET, 119_999L), decide(119_999L))
        assertEquals(Decision(Level.STILL, 2, true, null, Reason.LONG_QUIET, 120_000L), decide(120_000L))
        assertEquals(Level.STILL, decide(Timing.MAX_MS).level)
    }

    @Test fun onlyStandingStillPausesTheLoops() {
        for (tier in Tier.entries) for (quiet in listOf(0L, 19_999L, 20_000L, 119_999L, 120_000L, 10_000_000L)) {
            val decision = decide(quiet, tier = tier)
            assertEquals("$tier after $quiet ms", decision.level == Level.STILL, decision.pauseLoops)
            val expected = when (decision.level) {
                Level.AWAKE -> tier.awakeFrames; Level.CALM -> tier.calmFrames; Level.STILL -> tier.stillFrames
            }
            assertEquals(expected, decision.frameCap)
        }
    }

    @Test fun workNeverRestsHoweverLongNothingElseHappened() {
        for (quiet in listOf(0L, 120_000L, Timing.MAX_MS, Long.MAX_VALUE / 2)) {
            val decision = decide(quiet, Signals(working = true))
            assertEquals(Decision(Level.AWAKE, 30, false, null, Reason.WORKING, decision.quietMs), decision)
        }
        // Work wins over waiting for the owner.
        assertEquals(Reason.WORKING, decide(500_000L, Signals(working = true, attentive = true)).reason)
    }

    @Test fun waitingForTheOwnerCalmsButNeverStandsStill() {
        val waiting = Signals(attentive = true)
        assertEquals(Decision(Level.AWAKE, 30, false, 20_000L, Reason.RECENT, 0L), decide(0L, waiting))
        assertEquals(Decision(Level.CALM, 12, false, null, Reason.ATTENTIVE, 20_000L), decide(20_000L, waiting))
        assertEquals(Decision(Level.CALM, 12, false, null, Reason.ATTENTIVE, 120_000L), decide(120_000L, waiting))
        assertEquals(Level.CALM, decide(Timing.MAX_MS, waiting).level)
    }

    @Test fun aTimingWithoutStillEndsAtCalm() {
        val calmOnly = Timing.of(5_000L, null)!!
        assertEquals(Decision(Level.AWAKE, 30, false, 5_000L, Reason.RECENT, 0L), decide(0L, timing = calmOnly))
        assertEquals(Decision(Level.CALM, 12, false, null, Reason.QUIET, 5_000L), decide(5_000L, timing = calmOnly))
        assertEquals(Level.CALM, decide(Timing.MAX_MS, timing = calmOnly).level)
    }

    @Test fun aRecheckIsNeverShorterThanTheFloorAndAlwaysEndsInAChange() {
        // Walk from "just now" along the rechecks: every step lands on a new level, and the walk ends.
        var quiet = 0L
        val seen = mutableListOf<Level>()
        repeat(10) {
            val decision = decide(quiet)
            if (seen.lastOrNull() != decision.level) seen += decision.level
            val wait = decision.recheckInMs ?: return@repeat
            assertTrue(wait >= StageRestPolicy.MIN_RECHECK_MS)
            quiet += wait
        }
        assertEquals(listOf(Level.AWAKE, Level.CALM, Level.STILL), seen)
        // One millisecond before a threshold the wait is the floor, not 1 ms.
        assertEquals(StageRestPolicy.MIN_RECHECK_MS, decide(19_999L).recheckInMs)
        assertEquals(StageRestPolicy.MIN_RECHECK_MS, decide(119_999L).recheckInMs)
    }

    // ---- hostile input -----------------------------------------------------------------------------------------------------

    @Test fun aTimeThatIsNotInThePastKeepsTheStageAwake() {
        fun at(now: Long, last: Long) = StageRestPolicy.decide(idle, now, last, Tier.FULL, timing)
        assertEquals(Level.AWAKE, at(1_000L, 1_000L).level)
        assertEquals(Level.AWAKE, at(1_000L, 5_000_000L).level)
        assertEquals(Level.AWAKE, at(0L, Long.MAX_VALUE).level)
        assertEquals(Level.AWAKE, at(Long.MIN_VALUE, Long.MAX_VALUE).level)
        assertEquals(Level.AWAKE, at(-5L, -5L).level)
        assertEquals(0L, at(Long.MIN_VALUE, Long.MAX_VALUE).quietMs)
        assertEquals(20_000L, at(1_000L, 5_000_000L).recheckInMs)
    }

    @Test fun extremeTimesSaturateInsteadOfOverflowing() {
        assertEquals(Timing.MAX_MS, StageRestPolicy.quietFor(Long.MAX_VALUE, Long.MIN_VALUE))
        assertEquals(Timing.MAX_MS, StageRestPolicy.quietFor(Long.MAX_VALUE, 0L))
        assertEquals(Timing.MAX_MS, StageRestPolicy.quietFor(Long.MAX_VALUE, -1L))
        assertEquals(Timing.MAX_MS, StageRestPolicy.quietFor(0L, Long.MIN_VALUE))
        assertEquals(1L, StageRestPolicy.quietFor(Long.MIN_VALUE + 1, Long.MIN_VALUE))
        assertEquals(0L, StageRestPolicy.quietFor(Long.MIN_VALUE, Long.MIN_VALUE))
        assertEquals(0L, StageRestPolicy.quietFor(-1L, 0L))
        val decision = StageRestPolicy.decide(idle, Long.MAX_VALUE, Long.MIN_VALUE, Tier.REDUCED, timing)
        assertEquals(Decision(Level.STILL, 1, true, null, Reason.LONG_QUIET, Timing.MAX_MS), decision)
    }

    @Test fun everyDecisionStaysInsideItsBounds() {
        val times = listOf(Long.MIN_VALUE, -1L, 0L, 1L, 19_999L, 20_000L, 120_000L, Timing.MAX_MS, Long.MAX_VALUE)
        val timings = listOf(timing, Timing.of(Timing.MIN_CALM_MS, null)!!, Timing.of(Timing.MAX_MS - 1, Timing.MAX_MS)!!) +
            Profile.entries.flatMap { profile -> Tier.entries.map { Timing.defaults(profile, it) } }
        for (now in times) for (last in times) for (tier in Tier.entries) for (chosen in timings)
            for (signals in listOf(idle, Signals(working = true), Signals(attentive = true), Signals(true, true))) {
                val decision = StageRestPolicy.decide(signals, now, last, tier, chosen)
                assertTrue(decision.frameCap in 1..tier.awakeFrames)
                assertTrue(decision.quietMs in 0L..Timing.MAX_MS)
                decision.recheckInMs?.let { assertTrue(it in StageRestPolicy.MIN_RECHECK_MS..Timing.MAX_MS) }
                if (signals.working) assertEquals(Level.AWAKE, decision.level)
                if (signals.attentive) assertFalse(decision.level == Level.STILL)
                if (now <= last) assertEquals(Level.AWAKE, decision.level)
            }
    }

    // ---- the record for the page -------------------------------------------------------------------------------------------

    @Test fun theRecordForThePageHoldsFourBoundedFields() {
        val still = decide(125_999L).wire()
        assertEquals(setOf("level", "frameCap", "pauseLoops", "quietSeconds"), still.keys().asSequence().toSet())
        assertEquals("still", still.getString("level"))
        assertEquals(2, still.getInt("frameCap"))
        assertTrue(still.getBoolean("pauseLoops"))
        assertEquals(125L, still.getLong("quietSeconds"))
        val awake = decide(0L, Signals(working = true), Tier.BALANCED).wire()
        assertEquals("awake", awake.getString("level"))
        assertEquals(20, awake.getInt("frameCap"))
        assertFalse(awake.getBoolean("pauseLoops"))
        assertEquals(setOf("awake", "calm", "still"), Level.entries.map { it.wire }.toSet())
        val longest = StageRestPolicy.decide(idle, Long.MAX_VALUE, Long.MIN_VALUE, Tier.FULL, timing).wire()
        assertEquals(Timing.MAX_MS / 1_000L, longest.getLong("quietSeconds"))
        assertTrue(longest.toString().length < 120)
    }

    // ---- the tracker -------------------------------------------------------------------------------------------------------

    private fun tracker() = StageRestTracker { _, _ -> timing }

    @Test fun theFirstDecisionStartsTheCount() {
        val rest = tracker()
        assertEquals(Level.AWAKE, rest.level)
        // Nothing is known about the time before the first decision, however large the clock value is.
        val first = rest.decide(idle, 9_000_000_000L, Tier.FULL, Profile.AUTO)
        assertEquals(Decision(Level.AWAKE, 30, false, 20_000L, Reason.RECENT, 0L), first)
        assertEquals(Level.CALM, rest.decide(idle, 9_000_020_000L, Tier.FULL, Profile.AUTO).level)
        assertEquals(Level.STILL, rest.decide(idle, 9_000_120_000L, Tier.FULL, Profile.AUTO).level)
        assertEquals(Level.STILL, rest.level)
    }

    @Test fun anOwnerActionWakesARestingStageAndSaysSoOnce() {
        val rest = tracker()
        rest.decide(idle, 0L, Tier.FULL, Profile.AUTO)
        assertFalse("awake already: no snapshot needed", rest.ownerActed(5_000L))
        assertEquals(Level.CALM, rest.decide(idle, 25_000L, Tier.FULL, Profile.AUTO).level)
        assertTrue("resting: send a snapshot now", rest.ownerActed(26_000L))
        assertEquals(Level.AWAKE, rest.level)
        assertFalse("the second touch of the same gesture asks for nothing", rest.ownerActed(26_010L))
        val after = rest.decide(idle, 26_150L, Tier.FULL, Profile.AUTO)
        assertEquals(Decision(Level.AWAKE, 30, false, 19_860L, Reason.RECENT, 140L), after)
    }

    @Test fun aStageEventWakesLikeAnOwnerAction() {
        val rest = tracker()
        rest.decide(idle, 0L, Tier.FULL, Profile.AUTO)
        assertEquals(Level.STILL, rest.decide(idle, 500_000L, Tier.FULL, Profile.AUTO).level)
        assertTrue(rest.stageChanged(500_100L))
        assertEquals(Level.AWAKE, rest.decide(idle, 500_200L, Tier.FULL, Profile.AUTO).level)
    }

    @Test fun theEndOfLongWorkIsAnEventOfItsOwn() {
        val rest = tracker()
        rest.decide(idle, 0L, Tier.FULL, Profile.AUTO)
        val working = Signals(working = true)
        // An answer that runs for five minutes without any other event.
        assertEquals(Reason.WORKING, rest.decide(working, 1_000L, Tier.FULL, Profile.AUTO).reason)
        assertEquals(Reason.WORKING, rest.decide(working, 300_000L, Tier.FULL, Profile.AUTO).reason)
        // It ends: the stage stays awake for the full calm time from here, it does not drop to STILL at once.
        val ended = rest.decide(idle, 301_000L, Tier.FULL, Profile.AUTO)
        assertEquals(Decision(Level.AWAKE, 30, false, 20_000L, Reason.RECENT, 0L), ended)
        assertEquals(Level.AWAKE, rest.decide(idle, 320_999L, Tier.FULL, Profile.AUTO).level)
        assertEquals(Level.CALM, rest.decide(idle, 321_000L, Tier.FULL, Profile.AUTO).level)
    }

    @Test fun anOlderStampNeverPullsTheLastEventBack() {
        val rest = tracker()
        rest.decide(idle, 100_000L, Tier.FULL, Profile.AUTO)
        rest.ownerActed(110_000L)
        // A late, out-of-order report of an earlier moment, and garbage.
        rest.stageChanged(50_000L)
        rest.ownerActed(Long.MIN_VALUE)
        rest.ownerActed(-1L)
        assertEquals(19_000L, rest.decide(idle, 111_000L, Tier.FULL, Profile.AUTO).recheckInMs)
    }

    @Test fun aStampFromTheFutureKeepsTheStageAwakeAndNeverRestsIt() {
        val rest = tracker()
        rest.decide(idle, 1_000L, Tier.FULL, Profile.AUTO)
        rest.ownerActed(Long.MAX_VALUE)
        for (now in listOf(2_000L, 1_000_000L, Timing.MAX_MS * 4))
            assertEquals(Level.AWAKE, rest.decide(idle, now, Tier.FULL, Profile.AUTO).level)
    }

    @Test fun theTrackerUsesTheDefaultTimesOfProfileAndTier() {
        val rest = StageRestTracker()
        assertEquals(20_000L, rest.decide(idle, 0L, Tier.FULL, Profile.AUTO).recheckInMs)
        // The device got warm: the same quiet stage is now past the shorter calm time of the lower tier.
        assertEquals(Level.CALM, rest.decide(idle, 7_000L, Tier.REDUCED, Profile.AUTO).level)
        assertEquals(6, rest.decide(idle, 7_000L, Tier.REDUCED, Profile.AUTO).frameCap)
        // And back to cool: awake again until the longer time has passed.
        assertEquals(Level.AWAKE, rest.decide(idle, 7_500L, Tier.FULL, Profile.AUTO).level)
        assertEquals(Level.CALM, rest.decide(idle, 61_000L, Tier.FULL, Profile.FULL).level)
        assertEquals(Level.STILL, rest.decide(idle, 61_000L, Tier.FULL, Profile.SAVER).level)
    }

    @Test fun manyDecisionsInARowKeepNoGrowingState() {
        val rest = tracker()
        var now = 0L
        repeat(200_000) { index ->
            now += 37L
            if (index % 5_000 == 0) rest.ownerActed(now)
            val decision = rest.decide(if (index % 9_000 < 100) Signals(working = true) else idle, now, Tier.BALANCED, Profile.AUTO)
            assertTrue(decision.frameCap in 1..20)
        }
        assertTrue(now > 7_000_000L)
    }
}
