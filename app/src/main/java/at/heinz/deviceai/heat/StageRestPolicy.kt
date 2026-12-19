package at.heinz.deviceai.heat

import org.json.JSONObject

/**
 * Rest levels of the Command03 stage (heat).
 *
 * Finding this answers: the stage's frame limit knows the thermal tier and running work, but not time. A stage
 * nobody looks at or touches keeps its "otherwise" limit – 30 frames a second in the FULL tier – for as long as the
 * app is in front (native-bridge.js, `frameLimits`), with the 2D scene, the WebGL head and the orb all redrawing.
 * Android's thermal status only reports once the device is already warm.
 *
 * This policy adds the missing input: how long nothing happened. It only ever LOWERS what the existing rules allow
 * (a cap the page applies as a minimum with its own limit) and returns to AWAKE on the first owner action or stage
 * event. It decides; it starts no timer, reads no clock and touches no view. Times are monotonic milliseconds
 * (`SystemClock.elapsedRealtime`) handed in by the caller.
 *
 * Not wired anywhere yet: the hook points are in AgentActivity and native-bridge.js (shared files).
 */
object StageRestPolicy {
    /** What the stage does with its own motion. The wire names are what the page reads. */
    enum class Level(val wire: String) {
        /** Nothing is lowered. */
        AWAKE("awake"),
        /** Quiet for a while: fewer frames, every loop still runs. */
        CALM("calm"),
        /** Quiet for long: a few frames a second and the endless loops stand still. */
        STILL("still")
    }

    /** The thermal tier as [at.heinz.deviceai.ui.Command03StageSignals.quality] names it. */
    enum class Tier(val awakeFrames: Int, val calmFrames: Int, val stillFrames: Int) {
        // awakeFrames mirrors the page's "otherwise" limit (native-bridge.js, frameLimits) and must not exceed it.
        FULL(30, 12, 2),
        BALANCED(20, 10, 2),
        REDUCED(10, 6, 1);

        companion object {
            /** An unknown or missing tier is the page's own default: FULL. Never guessed lower. */
            fun of(quality: String?): Tier = entries.firstOrNull { it.name == quality } ?: FULL
        }
    }

    /** The owner's performance profile, same names as Command03StageSignals.Profile. */
    enum class Profile {
        AUTO, FULL, SAVER;

        companion object {
            fun of(stored: String?): Profile = entries.firstOrNull { it.name == stored } ?: AUTO
        }
    }

    /** Why the level is what it is; shown in diagnostics, never spoken. */
    enum class Reason { WORKING, ATTENTIVE, RECENT, QUIET, LONG_QUIET }

    /**
     * How long the stage must have been quiet before it calms and before it stands still.
     * [stillAfterMs] null = never stands still. Built only through [of] or [defaults].
     */
    class Timing private constructor(val calmAfterMs: Long, val stillAfterMs: Long?) {
        override fun equals(other: Any?): Boolean =
            other is Timing && other.calmAfterMs == calmAfterMs && other.stillAfterMs == stillAfterMs
        override fun hashCode(): Int = 31 * calmAfterMs.hashCode() + (stillAfterMs?.hashCode() ?: 0)
        override fun toString(): String = "Timing(calmAfterMs=$calmAfterMs, stillAfterMs=$stillAfterMs)"

        companion object {
            const val MIN_CALM_MS = 2_000L
            const val MAX_MS = 24L * 60L * 60L * 1_000L

            /** Null when the values are out of bounds or out of order; nothing is silently corrected. */
            fun of(calmAfterMs: Long, stillAfterMs: Long?): Timing? {
                if (calmAfterMs !in MIN_CALM_MS..MAX_MS) return null
                if (stillAfterMs != null && (stillAfterMs <= calmAfterMs || stillAfterMs > MAX_MS)) return null
                return Timing(calmAfterMs, stillAfterMs)
            }

            /**
             * Defaults, not measured on a device: a warm device (lower tier) rests sooner, the owner's FULL profile
             * later. The owner decides these times; they are parameters, not facts.
             */
            fun defaults(profile: Profile, tier: Tier): Timing = when (profile) {
                Profile.SAVER -> Timing(8_000L, 30_000L)
                Profile.FULL -> Timing(60_000L, 300_000L)
                Profile.AUTO -> when (tier) {
                    Tier.FULL -> Timing(20_000L, 120_000L)
                    Tier.BALANCED -> Timing(12_000L, 60_000L)
                    Tier.REDUCED -> Timing(6_000L, 30_000L)
                }
            }
        }
    }

    /**
     * What is going on right now, from the flags the activity already keeps.
     * [working]: something computes, speaks or is shown live (answer running, voice output, computer feed, a
     * hologram being built) – the existing rules own the frame limit. [attentive]: the stage waits for the owner
     * (open microphone, a pending approval) – it may calm but never stands still.
     */
    data class Signals(val working: Boolean = false, val attentive: Boolean = false)

    data class Decision(
        val level: Level,
        /** Upper bound for the page's frame limit; the page uses the smaller of this and its own limit. */
        val frameCap: Int,
        /** True = the page pauses its endless CSS loops (the same pause it uses while hidden). */
        val pauseLoops: Boolean,
        /** Milliseconds until the level changes if nothing happens; null = only an event changes it. */
        val recheckInMs: Long?,
        val reason: Reason,
        /** How long nothing happened, capped for display. */
        val quietMs: Long
    ) {
        /** The bounded record for the stage snapshot. */
        fun wire(): JSONObject = JSONObject()
            .put("level", level.wire)
            .put("frameCap", frameCap)
            .put("pauseLoops", pauseLoops)
            .put("quietSeconds", quietMs / 1_000L)
    }

    /** Shortest wait handed out, so that a caller can never be made to poll. */
    const val MIN_RECHECK_MS = 250L
    private const val MAX_QUIET_MS = Timing.MAX_MS

    /**
     * [lastEventMs] is the later of the last owner action and the last stage event. A time that is not in the past
     * (clock handed in wrongly, garbage) counts as "just now": bad input keeps the stage awake, it never rests it.
     */
    fun decide(signals: Signals, nowMs: Long, lastEventMs: Long, tier: Tier, timing: Timing): Decision {
        val quiet = quietFor(nowMs, lastEventMs)
        if (signals.working) return Decision(Level.AWAKE, tier.awakeFrames, false, null, Reason.WORKING, quiet)
        if (quiet < timing.calmAfterMs)
            return Decision(Level.AWAKE, tier.awakeFrames, false, wait(timing.calmAfterMs - quiet), Reason.RECENT, quiet)
        val still = timing.stillAfterMs
        if (signals.attentive) return Decision(Level.CALM, tier.calmFrames, false, null, Reason.ATTENTIVE, quiet)
        if (still == null) return Decision(Level.CALM, tier.calmFrames, false, null, Reason.QUIET, quiet)
        if (quiet < still) return Decision(Level.CALM, tier.calmFrames, false, wait(still - quiet), Reason.QUIET, quiet)
        return Decision(Level.STILL, tier.stillFrames, true, null, Reason.LONG_QUIET, quiet)
    }

    /** Saturating: never negative, never overflowing, capped. */
    internal fun quietFor(nowMs: Long, lastEventMs: Long): Long {
        if (nowMs <= lastEventMs) return 0L
        // nowMs > lastEventMs, so the difference is positive unless it overflowed.
        val difference = nowMs - lastEventMs
        return if (difference < 0L) MAX_QUIET_MS else difference.coerceAtMost(MAX_QUIET_MS)
    }

    private fun wait(ms: Long): Long = ms.coerceAtLeast(MIN_RECHECK_MS)
}

/**
 * Keeps the two times [StageRestPolicy] needs, for one activity, on the UI thread only.
 *
 * The end of work is an event of its own: an answer that ran for two minutes must not send the stage to rest the
 * moment it ends. [decide] therefore stamps the moment `working` turns false.
 */
class StageRestTracker(private val timing: (StageRestPolicy.Profile, StageRestPolicy.Tier) -> StageRestPolicy.Timing =
                           StageRestPolicy.Timing.Companion::defaults) {
    private var lastEventMs: Long? = null
    private var wasWorking = false

    /** The level of the last decision; AWAKE before the first one. */
    var level: StageRestPolicy.Level = StageRestPolicy.Level.AWAKE
        private set

    /**
     * The owner touched, typed or spoke, or came back to the app.
     * True = the stage was resting, so the caller should send a snapshot now; false = nothing to do.
     */
    fun ownerActed(nowMs: Long): Boolean = stamp(nowMs)

    /** Something new is on the stage (a reply, a cue, an announcement). Same return as [ownerActed]. */
    fun stageChanged(nowMs: Long): Boolean = stamp(nowMs)

    fun decide(signals: StageRestPolicy.Signals, nowMs: Long, tier: StageRestPolicy.Tier,
               profile: StageRestPolicy.Profile): StageRestPolicy.Decision {
        if (wasWorking && !signals.working) later(nowMs)
        wasWorking = signals.working
        // The first decision of an activity starts the count: nothing is known about the time before it.
        val last = lastEventMs ?: nowMs.also { lastEventMs = it }
        return StageRestPolicy.decide(signals, nowMs, last, tier, timing(profile, tier)).also { level = it.level }
    }

    private fun stamp(nowMs: Long): Boolean {
        later(nowMs)
        val resting = level != StageRestPolicy.Level.AWAKE
        // The stage counts as awake from here on; the next decision confirms it.
        if (resting) level = StageRestPolicy.Level.AWAKE
        return resting
    }

    /** Times only move forward: an older stamp never pulls the last event back. */
    private fun later(nowMs: Long) {
        val known = lastEventMs
        if (known == null || nowMs > known) lastEventMs = nowMs
    }
}
