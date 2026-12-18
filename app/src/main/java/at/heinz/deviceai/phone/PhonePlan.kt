package at.heinz.deviceai.phone

import at.heinz.deviceai.Risk

/**
 * What the owner is asked to confirm in one go: the checked actions in their order, the strongest confirmation any of
 * them needs, and one text that shows every step in full. Only [PhonePlans.of] creates a plan, and only when every
 * step can run in this installation right now.
 */
class PhonePlan internal constructor(
    val actions: List<PhoneAction>,
    val confirmation: PhoneConfirmation,
    val reveals: PhoneReveal,
    val summary: String
) {
    /** The risk class the existing tool gate asks its confirmation for. */
    val risk: Risk get() = confirmation.risk

    /** The proposed tool names, in order; nothing is registered from here. */
    val tools: List<String> get() = actions.map { it.ability.tool }

    override fun toString(): String = "PhonePlan(steps=${actions.size}, confirmation=$confirmation, content=redacted)"
}

sealed interface PhonePlanResult {
    data class Ready(val plan: PhonePlan) : PhonePlanResult
    /** Every reason in the owner's language. Nothing was dropped to make the rest pass. */
    data class Refused(val reasons: List<String>) : PhonePlanResult
}

/**
 * Turns checked actions into one plan, whole or not at all.
 *
 * The shape is deliberately narrow: at most [MAX_STEPS] steps, every ability at most once, and only reading steps
 * (call log, SMS inbox) may stand before the last one. So a plan has at most one step that leaves the app or has an
 * effect outside the phone, and nothing ever runs after it – when a call, a message or a press in another app ends
 * unclear, there is no later step that could run on a wrong assumption.
 *
 * A plan is refused when any step cannot run here ([PhoneAbilities.status]): the owner is never asked to confirm
 * something that would fail afterwards for a missing permission, and a customer installation never shows a
 * full-edition step for confirmation.
 */
object PhonePlans {
    const val MAX_STEPS = 3

    private val READING = setOf(PhoneAbility.CALL_LOG, PhoneAbility.SMS_READ)

    fun of(actions: List<PhoneAction>, installation: PhoneInstallation): PhonePlanResult {
        // Bound first: an oversized list is not examined step by step.
        if (actions.isEmpty()) return PhonePlanResult.Refused(listOf("Der Plan enthält keinen Schritt."))
        if (actions.size > MAX_STEPS)
            return PhonePlanResult.Refused(listOf("Der Plan hat ${actions.size} Schritte; erlaubt sind höchstens $MAX_STEPS."))
        val reasons = LinkedHashSet<String>()
        if (actions.map { it.ability }.toSet().size != actions.size)
            reasons += "Jede Fähigkeit kommt in einem Plan höchstens einmal vor."
        if (actions.dropLast(1).any { it.ability !in READING })
            reasons += "Vor dem letzten Schritt darf nur gelesen werden: Ein Anruf, eine Nachricht oder das Bedienen einer " +
                "anderen App steht allein am Ende, danach läuft nichts mehr."
        actions.forEach { action ->
            val status = PhoneAbilities.status(action.ability, installation)
            if (status is PhoneAbilityStatus.Unavailable) reasons += status.sentence
        }
        if (reasons.isNotEmpty()) return PhonePlanResult.Refused(reasons.toList())
        val steps = actions.toList()
        val summary = if (steps.size == 1) steps[0].summary
        else steps.mapIndexed { index, action -> "${index + 1}. ${action.summary}" }.joinToString("\n")
        return PhonePlanResult.Ready(PhonePlan(steps, steps.maxOf { it.confirmation }, steps.maxOf { it.ability.reveals }, summary))
    }
}
