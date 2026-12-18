package at.heinz.deviceai.understanding

/**
 * The precedence of the pure, side-effect-free intent recognisers of the single areas (board entry 029).
 *
 * Each area delivers parse(text) -> wish-or-null without side effects and hooks nothing in itself. The switch
 * ("Weiche") in AgentActivity is built by the coordinator and runs the recognisers in ONE fixed order, first
 * match wins. This file owns only that ORDER and the rule "two recognisers that accept the same sentence are a
 * bug". It executes nothing, produces no area payload, and is not wired into the app.
 *
 * CAR, NAVIGATION and DOCUMENT were added by the coordinator for the areas auto, navigation and dokumente.
 *
 * CORRECTION, CONTACT_CALL and CONTACT_SEND stand for existing deterministic lanes
 * (cognitive.OwnerCorrectionIntent, briefing "Ruf Anna an", sending "Schreib Anna auf WhatsApp …"); they are
 * precedence anchors so the new recognisers can be placed relative to them. PHONE, DEVICE_HOME, MEDIA, CASEFILE,
 * CODING, FIGURE and WORLDVIEW are the new pure recognisers of the areas handy, zuhause, medien, akte, coding,
 * avatar and weltblick.
 */
enum class OwnerIntentLane {
    CORRECTION,
    CONTACT_CALL,
    CONTACT_SEND,
    PHONE,
    DEVICE_HOME,
    CAR,
    MEDIA,
    NAVIGATION,
    /** Area waechter: Austrian legal deadlines and the owner's own plans (duewatch/OwnerDueLane). */
    DUE_WATCH,
    CASEFILE,
    DOCUMENT,
    CODING,
    FIGURE,
    WORLDVIEW
}

/** One area's verdict for an utterance: the lane that accepted it and the wish it produced. */
data class LaneVerdict<out T>(val lane: OwnerIntentLane, val value: T)

/**
 * The outcome of resolving the verdicts for one utterance.
 *
 * [winner] is the accepting lane that comes earliest in the order (null if none accepted). [acceptingLanes] lists
 * every lane that accepted, by precedence; [hasConflict] is true when more than one did — which, per 029, is a
 * design error to fix by tightening the recognisers, not by relying on the order.
 */
data class IntentResolution<out T>(
    val winner: LaneVerdict<T>?,
    val acceptingLanes: List<OwnerIntentLane>
) {
    val hasConflict: Boolean get() = acceptingLanes.size > 1
}

object OwnerIntentOrder {
    /**
     * Proposed order, most specific / most device- or contact-targeted first; WORLDVIEW last because
     * "Wo ist Anna" must reach contacts, zuhause and handy before the place lane (board 046/047). The order is a
     * proposal on the area page; the coordinator may adjust it and [OwnerIntentRouter] accepts any order.
     */
    val PROPOSED: List<OwnerIntentLane> = listOf(
        OwnerIntentLane.CORRECTION,
        OwnerIntentLane.CONTACT_CALL,
        OwnerIntentLane.CONTACT_SEND,
        OwnerIntentLane.PHONE,
        OwnerIntentLane.DEVICE_HOME,
        OwnerIntentLane.CAR,
        OwnerIntentLane.MEDIA,
        OwnerIntentLane.NAVIGATION,
        // After the navigation, before the case file: its sentences are narrow, and a deadline in a case-file sentence is urgent.
        OwnerIntentLane.DUE_WATCH,
        OwnerIntentLane.CASEFILE,
        OwnerIntentLane.DOCUMENT,
        OwnerIntentLane.CODING,
        OwnerIntentLane.FIGURE,
        OwnerIntentLane.WORLDVIEW
    )

    init {
        require(PROPOSED.size == PROPOSED.toSet().size) { "DUPLICATE_LANE_IN_PROPOSED" }
        require(PROPOSED.toSet() == OwnerIntentLane.values().toSet()) { "PROPOSED_MUST_COVER_ALL_LANES" }
    }
}

/**
 * Resolves the accepting lanes of one utterance into a single winner by a fixed order, and reports overlaps.
 * Pure, deterministic, no side effects.
 */
class OwnerIntentRouter(val order: List<OwnerIntentLane> = OwnerIntentOrder.PROPOSED) {
    init {
        require(order.isNotEmpty()) { "EMPTY_ORDER" }
        require(order.size == order.toSet().size) { "DUPLICATE_LANE_IN_ORDER" }
    }

    private val rankByLane: Map<OwnerIntentLane, Int> =
        order.withIndex().associate { (index, lane) -> lane to index }

    fun rank(lane: OwnerIntentLane): Int = rankByLane[lane] ?: error("LANE_NOT_IN_ORDER")

    /**
     * @param verdicts at most one per lane (an area returns one wish or null). A lane outside [order], or the
     *        same lane twice, is a programming error and throws.
     */
    fun <T> resolve(verdicts: List<LaneVerdict<T>>): IntentResolution<T> {
        if (verdicts.isEmpty()) return IntentResolution(null, emptyList())
        val byLane = LinkedHashMap<OwnerIntentLane, LaneVerdict<T>>()
        verdicts.forEach { verdict ->
            require(verdict.lane in rankByLane) { "LANE_NOT_IN_ORDER" }
            require(byLane.put(verdict.lane, verdict) == null) { "DUPLICATE_VERDICT_FOR_LANE" }
        }
        val winner = byLane.values.minByOrNull { rank(it.lane) }
        val accepting = byLane.keys.sortedBy { rank(it) }
        return IntentResolution(winner, accepting)
    }
}
