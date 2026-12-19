package at.heinz.deviceai.understanding

/**
 * Keeps the proactive "think-along" function ("Mitdenken für mein Gehirn") from becoming a nuisance.
 *
 * Other parts of the app may produce candidate hints the assistant could offer on its own (a reminder of an open
 * decision, a spotted contradiction, a suggested next step). This object decides, with a strict budget, WHICH of
 * them — at most a very few — may actually be surfaced now, and suppresses the rest with an explicit reason.
 *
 * It is NOT a second incoming-message policy: notifications about messages from other people stay with the
 * existing notifications/ components. This governs only the assistant's own unprompted hints. It is a pure
 * function with the clock passed in via [ThinkAlongState.nowMs]; it does not mutate state. The caller persists
 * the new lastHintMs / hintsInWindow after it actually shows a surfaced hint.
 */
enum class HintImportance { LOW, NORMAL, HIGH }

data class ThinkAlongHint(
    val id: String,
    val text: String,
    val importance: HintImportance = HintImportance.NORMAL
) {
    init { require(id.isNotBlank() && id.length <= 64) { "HINT_ID" } }
}

data class ThinkAlongState(
    val nowMs: Long,
    val lastHintMs: Long? = null,
    val windowStartMs: Long? = null,
    val hintsInWindow: Int = 0,
    val driveMode: Boolean = false,
    val quietHours: Boolean = false,
    /** The owner and assistant are mid-exchange: a proactive hint must wait, never interrupt. */
    val conversationActive: Boolean = false,
    val ownerBusy: Boolean = false,
    val recentHintIds: Set<String> = emptySet()
) {
    init { require(hintsInWindow >= 0) { "HINTS_IN_WINDOW" } }
}

data class ThinkAlongPolicy(
    val maxPerWindow: Int = 3,
    val windowMs: Long = 60L * 60L * 1000L,
    val cooldownMs: Long = 10L * 60L * 1000L,
    val maxAtOnce: Int = 1,
    val maxTextLen: Int = 200,
    val maxCandidatesScanned: Int = 256
) {
    init {
        require(maxPerWindow in 0..1000) { "MAX_PER_WINDOW" }
        require(windowMs > 0L) { "WINDOW_MS" }
        require(cooldownMs >= 0L) { "COOLDOWN_MS" }
        require(maxAtOnce in 1..100) { "MAX_AT_ONCE" }
        require(maxTextLen in 1..4000) { "MAX_TEXT_LEN" }
        require(maxCandidatesScanned in 1..100_000) { "MAX_CANDIDATES" }
    }
}

enum class HintSuppression {
    DUPLICATE_ID, BLANK, TOO_LONG, ALREADY_SHOWN,
    CONVERSATION_ACTIVE, DRIVE, QUIET_HOURS, COOLDOWN, BUSY,
    BUDGET, DEFERRED
}

data class SuppressedHint(val id: String, val reason: HintSuppression)

data class ThinkAlongDecision(
    /** Highest importance first, stable within the same importance; at most policy.maxAtOnce and the remaining budget. */
    val surfaced: List<ThinkAlongHint>,
    val suppressed: List<SuppressedHint>
)

object ThinkAlongBudget {
    fun decide(
        candidates: List<ThinkAlongHint>,
        state: ThinkAlongState,
        policy: ThinkAlongPolicy = ThinkAlongPolicy()
    ): ThinkAlongDecision {
        val suppressed = ArrayList<SuppressedHint>()
        val survivors = ArrayList<ThinkAlongHint>()
        val seen = HashSet<String>()

        val windowActive = state.windowStartMs != null &&
            state.nowMs - state.windowStartMs in 0L until policy.windowMs
        val usedInWindow = if (windowActive) state.hintsInWindow else 0
        val remaining = (policy.maxPerWindow - usedInWindow).coerceAtLeast(0)
        val cooldownActive = state.lastHintMs != null && state.nowMs - state.lastHintMs < policy.cooldownMs

        candidates.forEachIndexed { index, hint ->
            when {
                index >= policy.maxCandidatesScanned ->
                    suppressed += SuppressedHint(hint.id, HintSuppression.DEFERRED)
                !seen.add(hint.id) ->
                    suppressed += SuppressedHint(hint.id, HintSuppression.DUPLICATE_ID)
                hint.text.isBlank() ->
                    suppressed += SuppressedHint(hint.id, HintSuppression.BLANK)
                hint.text.length > policy.maxTextLen ->
                    suppressed += SuppressedHint(hint.id, HintSuppression.TOO_LONG)
                hint.id in state.recentHintIds ->
                    suppressed += SuppressedHint(hint.id, HintSuppression.ALREADY_SHOWN)
                else -> {
                    val gate = gate(hint.importance, state, cooldownActive)
                    if (gate != null) suppressed += SuppressedHint(hint.id, gate) else survivors += hint
                }
            }
        }

        // Highest importance first; keep the input order within one importance so the result is deterministic.
        val ordered = survivors.withIndex().sortedWith(
            compareByDescending<IndexedValue<ThinkAlongHint>> { it.value.importance.ordinal }.thenBy { it.index }
        ).map { it.value }
        val limit = minOf(remaining, policy.maxAtOnce)
        val surfaced = ArrayList<ThinkAlongHint>()
        ordered.forEachIndexed { i, hint ->
            if (i < limit) surfaced += hint else suppressed += SuppressedHint(hint.id, HintSuppression.BUDGET)
        }
        return ThinkAlongDecision(surfaced, suppressed)
    }

    /** The first applicable reason a hint of this importance may not be shown right now, or null if it may. */
    private fun gate(importance: HintImportance, s: ThinkAlongState, cooldownActive: Boolean): HintSuppression? {
        if (s.conversationActive) return HintSuppression.CONVERSATION_ACTIVE
        val high = importance == HintImportance.HIGH
        if (s.driveMode && !high) return HintSuppression.DRIVE
        if (s.quietHours && !high) return HintSuppression.QUIET_HOURS
        if (cooldownActive && !high) return HintSuppression.COOLDOWN
        if (s.ownerBusy && importance == HintImportance.LOW) return HintSuppression.BUSY
        return null
    }
}
