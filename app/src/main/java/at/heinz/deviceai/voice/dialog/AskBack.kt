package at.heinz.deviceai.voice.dialog

/**
 * Go ahead, ask briefly, or have it said again?
 *
 * The decision joins what the caller hands in: how sure the recogniser was, which details are missing, and whether
 * the request reaches beyond the conversation. It never guesses when something would take effect outside the device
 * (call, send, switch, buy): then it asks, and when asking is used up it stands down instead of acting.
 *
 * It grants nothing. [Decision.Proceed] only means "hand the turn to the normal path"; every outward effect still
 * stops at `ToolGate` and its confirmation by the owner. A spoken "ja" to a read-back confirms what was UNDERSTOOD,
 * never an approval prompt.
 *
 * Bounded like the published guidance on reprompts (short, varied, stop after two attempts, never blame the owner):
 * at most [Policy.maxAsksInARow] questions in a row.
 */
object AskBack {
    /** How far the request reaches. Handed in by the caller that understood the request. */
    enum class Effect {
        /** Talk only: an answer, an explanation. */
        NONE,
        /** Something on the device that the owner sees at once and can undo (open a view, change the volume). */
        LOCAL,
        /** Anything that reaches other people, devices, accounts or money. */
        OUTWARD,
    }

    /**
     * Thresholds on the recogniser's confidence (0..1). Design values, NOT calibrated on a device; the Android
     * recogniser may deliver no confidence at all, which counts as "not sure", never as "sure".
     */
    data class Policy(
        val lowConfidence: Float = 0.45f,
        val sureConfidence: Float = 0.80f,
        val maxAsksInARow: Int = 2,
    ) {
        init {
            require(lowConfidence > 0f && lowConfidence < sureConfidence && sureConfidence <= 1f) { "confidence thresholds" }
            require(maxAsksInARow in 1..3) { "asks in a row" }
        }
    }

    data class Input(
        /** What was recognised in this turn. */
        val text: String,
        /** There was speech in this turn (false: nobody said anything). */
        val heardSpeech: Boolean,
        /** Recogniser confidence 0..1; null, NaN or out of range = unknown. */
        val confidence: Float?,
        /** The turn was handed over although it still sounds unfinished. */
        val unfinished: Boolean,
        /** Details the request needs and does not contain, in the caller's words ("den Empfänger"). */
        val missing: List<String>,
        val effect: Effect,
        /** Questions already asked in a row without a turn that went ahead. */
        val asksInARow: Int,
        /** The owner just said yes to a read-back of exactly this text. */
        val confirmed: Boolean = false,
    )

    enum class Kind {
        /** Nothing usable was understood: have it said again. */
        REPEAT,
        /** The sentence sounds unfinished: "War das schon alles?" */
        CHECK_FINISHED,
        /** A needed detail is missing. */
        MISSING,
        /** Not sure enough for an outward effect: read back what was understood. */
        CONFIRM_HEARD,
    }

    enum class StandDownReason {
        /** Asked as often as allowed and still nothing usable. */
        NOT_UNDERSTOOD,
        /** Asked as often as allowed and still not sure enough to act. */
        NOT_SURE_ENOUGH,
    }

    sealed interface Decision {
        /** Hand the turn to the normal path. */
        data object Proceed : Decision
        /** Ask one short question. [detail] is the missing item or the understood text (bounded, single line). */
        data class Ask(val kind: Kind, val detail: String? = null) : Decision
        /** Do nothing with this turn and say so once; nothing is guessed. */
        data class StandDown(val reason: StandDownReason) : Decision
        /** Nobody said anything: stay quiet (never "I did not hear you"). */
        data object StayQuiet : Decision
    }

    fun decide(input: Input, policy: Policy = Policy()): Decision {
        val text = input.text.trim()
        if (!input.heardSpeech && text.isEmpty()) return Decision.StayQuiet
        val confidence = input.confidence?.takeIf { !it.isNaN() && it in 0f..1f }
        val missing = input.missing.asSequence().map(::singleLine).filter { it.isNotEmpty() }.take(MAX_MISSING).toList()

        val wanted: Decision = when {
            text.isEmpty() -> Decision.Ask(Kind.REPEAT)
            confidence != null && confidence < policy.lowConfidence -> Decision.Ask(Kind.REPEAT)
            input.unfinished -> Decision.Ask(Kind.CHECK_FINISHED)
            missing.isNotEmpty() -> Decision.Ask(Kind.MISSING, missing.first())
            input.effect == Effect.OUTWARD && !input.confirmed &&
                (confidence == null || confidence < policy.sureConfidence) ->
                Decision.Ask(Kind.CONFIRM_HEARD, quote(text))
            else -> Decision.Proceed
        }
        if (wanted !is Decision.Ask || input.asksInARow < policy.maxAsksInARow) return wanted
        // Asking is used up. Talk may go ahead with what is there; anything that acts stands down.
        return when {
            text.isEmpty() -> Decision.StandDown(StandDownReason.NOT_UNDERSTOOD)
            input.effect == Effect.NONE -> Decision.Proceed
            wanted.kind == Kind.REPEAT -> Decision.StandDown(StandDownReason.NOT_UNDERSTOOD)
            else -> Decision.StandDown(StandDownReason.NOT_SURE_ENOUGH)
        }
    }

    /** One line without control characters, bounded; used for anything that is put into a spoken question. */
    internal fun singleLine(value: String, limit: Int = MAX_DETAIL_CHARACTERS): String {
        val flat = buildString(minOf(value.length, limit + 1)) {
            var lastWasSpace = true
            for (c in value) {
                if (length > limit) break
                val isSpace = c.isWhitespace() || c.isISOControl()
                if (isSpace) { if (!lastWasSpace) append(' ') } else append(c)
                lastWasSpace = isSpace
            }
        }.trim()
        return if (flat.length <= limit) flat else flat.take(limit).trimEnd() + "…"
    }

    /** The understood text for a read-back: bounded, and without quotation marks that would break the wording. */
    internal fun quote(text: String): String =
        singleLine(text.replace(Regex("[\"„“”«»]"), ""), MAX_QUOTE_CHARACTERS)

    const val MAX_MISSING = 3
    const val MAX_DETAIL_CHARACTERS = 60
    const val MAX_QUOTE_CHARACTERS = 120
}

/**
 * The wording of the questions: short, per Du, varied, and never "Ich habe dich nicht gehört".
 *
 * Every yes/no question is worded so that "ja" means done or right ([SpokenControl.Answer.DONE]); a question such
 * as "Kommt da noch was?" would turn the meaning of "ja" around and is therefore not in the lists.
 * Deterministic for a given [variation], so a sequence can be replayed; the same wording is never used twice in a row.
 */
object AskBackWording {
    val REPEAT: List<String> = listOf("Wie bitte?", "Sag das bitte nochmal.", "Das hab ich nicht verstanden. Nochmal?",
        "Nochmal bitte.")
    val CHECK_FINISHED: List<String> = listOf("War das schon alles?", "War's das?", "Ist das alles?", "Bist du fertig?")
    val STAND_DOWN: List<String> = listOf("Das lass ich lieber, bevor ich etwas Falsches mache.",
        "Ich mach da jetzt nichts. Sag's mir einfach nochmal, wenn du magst.")
    private val MISSING: List<String> = listOf("Mir fehlt noch %s.", "Dazu brauch ich noch %s.", "Sag mir bitte noch %s.")
    private val CONFIRM_HEARD: List<String> = listOf("Ich hab verstanden: „%s“. Stimmt das?",
        "Nur zur Sicherheit: „%s“. Richtig?")

    /** The sentences without inserted text; they can be rendered in the fixed voice ahead of time. */
    val FIXED: List<String> = REPEAT + CHECK_FINISHED + STAND_DOWN

    fun question(ask: AskBack.Decision.Ask, variation: Int, previous: String? = null): String = when (ask.kind) {
        AskBack.Kind.REPEAT -> pick(REPEAT, variation, previous)
        AskBack.Kind.CHECK_FINISHED -> pick(CHECK_FINISHED, variation, previous)
        AskBack.Kind.MISSING -> {
            val detail = AskBack.singleLine(ask.detail.orEmpty())
            if (detail.isEmpty()) pick(REPEAT, variation, previous)
            else pick(MISSING.map { it.format(detail) }, variation, previous)
        }
        AskBack.Kind.CONFIRM_HEARD -> {
            val quoted = AskBack.quote(ask.detail.orEmpty())
            if (quoted.isEmpty()) pick(REPEAT, variation, previous)
            else pick(CONFIRM_HEARD.map { it.format(quoted) }, variation, previous)
        }
    }

    fun standDown(variation: Int, previous: String? = null): String = pick(STAND_DOWN, variation, previous)

    private fun pick(pool: List<String>, variation: Int, previous: String?): String {
        var index = ((variation % pool.size) + pool.size) % pool.size
        if (pool.size > 1 && pool[index] == previous) index = (index + 1) % pool.size
        return pool[index]
    }
}
