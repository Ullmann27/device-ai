package at.heinz.deviceai.voice.dialog

import at.heinz.deviceai.cognitive.OwnerTurnCompletion

/**
 * When is the owner's spoken turn over?
 *
 * A fixed silence threshold cannot tell a thinking pause from the end of a turn (see
 * docs/research/HUMAN-SPEECH-TIMING-20261117.md). This rule therefore joins three things: how long it has been
 * silent, whether the sentence sounds finished (a signal handed in by the caller), and the owner's thinking pause.
 * It is bounded on every side: no input makes it wait longer than [DialogTiming.HOLD_WAIT_MS] of silence or
 * [DialogTiming.MAX_TURN_MS] in total, and a clock that ran backwards counts as an expired limit, never as an
 * endless one.
 *
 * Pure function of its input. It starts nothing and grants nothing; the caller acts on the verdict.
 */
object EndOfUtterance {
    /**
     * Does the sentence sound finished? Today the text check [OwnerTurnCompletion] can answer [OPEN]; a turn model
     * on the audio may answer all three later. [UNKNOWN] is the honest value when nothing was checked.
     */
    enum class Completeness {
        COMPLETE, OPEN, UNKNOWN;

        companion object {
            private const val CLOSED_BY_RECOGNISER = ".!?…"

            /**
             * Text-only reading that reuses the existing narrow check: an audibly open ending is [OPEN], a sentence
             * the recogniser closed itself is [COMPLETE], everything else stays [UNKNOWN] (the narrow check does not
             * prove that a sentence is finished).
             */
            fun fromText(text: String): Completeness {
                val trimmed = text.trim()
                return when {
                    trimmed.isEmpty() -> UNKNOWN
                    OwnerTurnCompletion.looksUnfinished(trimmed) -> OPEN
                    trimmed.last() in CLOSED_BY_RECOGNISER -> COMPLETE
                    else -> UNKNOWN
                }
            }
        }
    }

    data class Input(
        val nowMs: Long,
        /** First sound of this turn; null while nothing was said. */
        val turnStartedAtMs: Long?,
        /** The owner is audibly speaking right now. */
        val speaking: Boolean,
        /** End of the last stretch of speech; null while the first one still runs (then the turn start counts). */
        val lastSpeechEndAtMs: Long?,
        val completeness: Completeness,
        /** At least one word was recognised in this turn. */
        val hasWords: Boolean,
        /** The owner asked for time ("warte"): be patient instead of deciding. */
        val holdRequested: Boolean = false,
    )

    enum class WaitReason { SPEAKING, THINK_PAUSE, UNSURE, OPEN_ENDING, HOLD }

    enum class EndReason {
        /** The sentence sounded finished and the thinking pause passed. */
        SENTENCE_FINISHED,
        /** Nothing said whether the sentence was finished; the longer wait passed. */
        SILENCE,
        /** The turn reached its hard length limit; what was said is handed over as it is. */
        TURN_LIMIT,
        /** There was sound but not one recognised word. */
        NO_WORDS,
        /** The owner asked for time and then said nothing: the turn dissolves, nothing is handed over. */
        HOLD_RELEASED,
    }

    enum class CheckReason {
        /** The limit passed while the sentence still sounds unfinished: do not answer the fragment, ask. */
        SOUNDS_UNFINISHED,
        /** The owner asked for time, the patience passed, and words are waiting. */
        HOLD_EXPIRED,
    }

    sealed interface Verdict {
        /** No sound yet: there is no turn to end. */
        data object NotStarted : Verdict
        /** Still the owner's turn; look again after [recheckInMs] (at least 1) unless something happens earlier. */
        data class Wait(val recheckInMs: Long, val reason: WaitReason) : Verdict
        /** The turn is over. */
        data class End(val reason: EndReason) : Verdict
        /** The turn is neither clearly over nor may it be answered as it is: ask back. */
        data class CheckBack(val reason: CheckReason) : Verdict
    }

    fun decide(input: Input, timing: DialogTiming): Verdict {
        val startedAt = input.turnStartedAtMs ?: return Verdict.NotStarted
        val turnAge = elapsed(startedAt, input.nowMs)
        // The hard limit applies in every situation, also while the owner is still talking.
        if (turnAge >= DialogTiming.MAX_TURN_MS)
            return if (input.hasWords) Verdict.End(EndReason.TURN_LIMIT) else Verdict.End(EndReason.NO_WORDS)
        val untilLimit = DialogTiming.MAX_TURN_MS - turnAge
        if (input.speaking) return Verdict.Wait(untilLimit.coerceAtLeast(1L), WaitReason.SPEAKING)
        // A turn without a reported end of speech is measured from its start, so it can never wait unobserved.
        val lastEnd = input.lastSpeechEndAtMs ?: startedAt

        val silence = elapsed(lastEnd, input.nowMs)
        val (required, reason) = when {
            input.holdRequested -> DialogTiming.HOLD_WAIT_MS to WaitReason.HOLD
            // Sound without a single word: nothing can sound finished yet.
            !input.hasWords -> timing.unsureWaitMs to WaitReason.UNSURE
            input.completeness == Completeness.COMPLETE -> timing.thinkPauseMs to WaitReason.THINK_PAUSE
            input.completeness == Completeness.OPEN -> timing.openWaitMs to WaitReason.OPEN_ENDING
            else -> timing.unsureWaitMs to WaitReason.UNSURE
        }
        if (silence < required)
            return Verdict.Wait(minOf(required - silence, untilLimit).coerceAtLeast(1L), reason)
        return when {
            input.holdRequested ->
                if (input.hasWords) Verdict.CheckBack(CheckReason.HOLD_EXPIRED) else Verdict.End(EndReason.HOLD_RELEASED)
            !input.hasWords -> Verdict.End(EndReason.NO_WORDS)
            input.completeness == Completeness.OPEN -> Verdict.CheckBack(CheckReason.SOUNDS_UNFINISHED)
            input.completeness == Completeness.COMPLETE -> Verdict.End(EndReason.SENTENCE_FINISHED)
            else -> Verdict.End(EndReason.SILENCE)
        }
    }

    /** Milliseconds from [sinceMs] to [nowMs]; a clock that ran backwards yields "longer than any limit". */
    internal fun elapsed(sinceMs: Long, nowMs: Long): Long {
        if (nowMs < sinceMs) return Long.MAX_VALUE
        val difference = nowMs - sinceMs
        // Overflow of the subtraction (extreme values) also counts as expired.
        return if (difference < 0L) Long.MAX_VALUE else difference
    }
}
