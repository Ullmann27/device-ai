package at.heinz.deviceai.codingagents

import at.heinz.deviceai.cognitive.AgentModel

/**
 * The app's own coding workshop in front of a cloud run (Android-free). Before the owner is asked, the controller
 * hands it the order and a read-only view of the base commit. The workshop answers with a separately labelled section
 * for the run's order – never presented as the owner's words –, a short summary for the confirmation, the state of
 * the Werkstatt page and, when the order allows one, a plan job for the app's on-device model.
 *
 * Production: `at.heinz.deviceai.coding.CodingWorkshop` (language experts, work split, measured style, plan loop).
 */
interface CodingAgentWorkshop {
    /** Called off the main thread, once per order. Must not throw: what could not be done is part of the texts. */
    fun study(task: String, repository: String, baseSha: String, reader: CodingAgentRepositoryReader): CodingAgentStudy

    companion object {
        /**
         * The section for the run's order stays within the same limit as the owner's own order
         * ([CodingAgentOrderParser.MAX_ORDER_CHARACTERS]). It is whole or absent, never cut in the middle.
         */
        const val MAX_BRIEF_CHARS = CodingAgentOrderParser.MAX_ORDER_CHARACTERS
    }
}

/** Read-only access to one commit of the repository, through the app's own GitHub reads with the owner's token. */
interface CodingAgentRepositoryReader {
    /** Every file path of the commit (no directories), or null when the list cannot be read. */
    fun files(): CodingAgentRepositoryFiles?
    /** The beginning of [path] as text, at most [maxBytes] bytes and cut after its last full line; null when unreadable. */
    fun head(path: String, maxBytes: Int): String?
}

/** [complete] is false when GitHub itself reported the list as cut (very large repositories). */
class CodingAgentRepositoryFiles(val paths: List<String>, val complete: Boolean)

/** The workshop's view of one order. */
interface CodingAgentStudy {
    /** A plan the on-device model can make for this order before the owner is asked, or null when none is possible. */
    val plan: CodingAgentPlanJob?

    /** The result with whatever the plan reached; [planEnd] says how the plan job ended, null when there was none. */
    fun conclude(planEnd: CodingAgentPlanEnd?): CodingAgentWorkshopResult
}

/** One bounded plan loop on the app's existing on-device model. */
interface CodingAgentPlanJob {
    /** Runs the loop with [model] on the caller's worker thread and never throws. */
    fun run(model: AgentModel): CodingAgentPlanEnd
    /** From any thread; a running loop ends at its next checkpoint and [run] returns [CodingAgentPlanEnd.Stopped]. */
    fun cancel()
}

sealed interface CodingAgentPlanEnd {
    /** The loop ran to one of its ends; what it reached is in the study. */
    object Ran : CodingAgentPlanEnd
    /** The owner stopped it, or the app was closed while it ran: the order is dropped, nothing is asked. */
    object Stopped : CodingAgentPlanEnd
    /** It could not start; [reason] is one sentence for the owner. */
    class NotRun(val reason: String) : CodingAgentPlanEnd
}

/**
 * [brief]: the section for the run's order, at most [CodingAgentWorkshop.MAX_BRIEF_CHARS], or null when the workshop
 * adds nothing. [summary]: one or two sentences for the confirmation. [view]: the state of the Werkstatt page as
 * JSON (`ContinuumCoding.show(state)` in assets/continuum-coding/index.html), or null.
 */
class CodingAgentWorkshopResult(val brief: String?, val summary: String, val view: String?) {
    init {
        require(brief == null || brief.length in 1..CodingAgentWorkshop.MAX_BRIEF_CHARS) { "CODING_WORKSHOP_BRIEF_TOO_LONG" }
    }
}
