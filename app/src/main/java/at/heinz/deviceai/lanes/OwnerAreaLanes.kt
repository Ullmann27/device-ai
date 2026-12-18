package at.heinz.deviceai.lanes

import at.heinz.deviceai.understanding.LaneVerdict
import at.heinz.deviceai.understanding.OwnerIntentLane
import at.heinz.deviceai.understanding.OwnerIntentOrder
import at.heinz.deviceai.understanding.OwnerIntentRouter

/**
 * One area's deterministic lane before the model: the area's pure recogniser ([accepts]) and its execution
 * ([handle]). Built by the area (phone/, smarthome/, car/, media/hub/, navigation/, legal/casefile/,
 * documents/studio/, coding/, avatar/stagecraft/, worldview/) on top of [OwnerAreaHost].
 */
internal interface OwnerAreaLane {
    /** The lane's place in [OwnerIntentOrder]. */
    val lane: OwnerIntentLane

    /** Pure and side-effect free: would this lane take [request]? Must agree with [handle]. */
    fun accepts(request: String): Boolean

    /**
     * Takes [request] and acts (shows the owner's turn, answers, starts its job). @return false when the lane does
     * not take it after all; the sentence then keeps its route to the model.
     */
    fun handle(request: String): Boolean

    /** The lane asked the owner something and the next sentence is its answer first. */
    fun awaitingAnswer(): Boolean = false

    /**
     * The owner's answer to the lane's own question. @return false when [request] is not an answer; the lane then
     * forgets its question and the sentence takes its normal route.
     */
    fun answer(request: String): Boolean = false

    /** The conversation changed or the owner stopped: drop open questions and pending work of this lane. */
    fun reset() {}
}

/**
 * The switch ("Weiche") of all area lanes before the model, in ONE fixed order ([OwnerIntentOrder.PROPOSED]);
 * first match wins. Two lanes that accept the same sentence are a design error of their recognisers (board 029):
 * the earlier one still wins and [conflicts] records it for the tests and the log.
 */
internal class OwnerAreaLanes(lanes: List<OwnerAreaLane>,
                              private val router: OwnerIntentRouter = OwnerIntentRouter(OwnerIntentOrder.PROPOSED),
                              private val log: (String) -> Unit = {}) {
    private val ordered: List<OwnerAreaLane> = lanes.sortedBy { router.rank(it.lane) }

    init {
        require(ordered.map { it.lane }.toSet().size == ordered.size) { "DUPLICATE_AREA_LANE" }
    }

    /** The lanes that accepted the same sentence, newest last; kept small. */
    val conflicts: List<Pair<String, List<OwnerIntentLane>>> get() = recorded.toList()
    private val recorded = ArrayDeque<Pair<String, List<OwnerIntentLane>>>()

    val lanes: List<OwnerIntentLane> get() = ordered.map { it.lane }

    /** The answer to a question one of the lanes asked. @return true when a lane took it. */
    fun serve(request: String): Boolean {
        val asking = ordered.firstOrNull { it.awaitingAnswer() } ?: return false
        if (asking.answer(request)) return true
        asking.reset()
        return false
    }

    /** Which lane would take [request] (pure), or null. */
    fun winner(request: String): OwnerIntentLane? = resolve(request)?.lane

    /** Runs the first accepting lane. @return true when it took the sentence. */
    fun handle(request: String): Boolean {
        val winner = resolve(request) ?: return false
        return winner.handle(request)
    }

    /**
     * Drops every lane's open question and pending work. Each lane on its own: a lane that throws is logged like in
     * [resolve] and does not keep the lanes after it open.
     */
    fun reset() = ordered.forEach { lane ->
        runCatching { lane.reset() }.onFailure { error ->
            log("Spur ${lane.lane} warf beim Zurücksetzen: ${error.javaClass.simpleName}")
        }
    }

    private fun resolve(request: String): OwnerAreaLane? {
        val verdicts = ordered.mapNotNull { lane ->
            val accepted = runCatching { lane.accepts(request) }.getOrElse { error ->
                log("Spur ${lane.lane} warf beim Erkennen: ${error.javaClass.simpleName}")
                false
            }
            if (accepted) LaneVerdict(lane.lane, lane) else null
        }
        val resolution = router.resolve(verdicts)
        if (resolution.hasConflict) {
            if (recorded.size >= MAX_CONFLICTS) recorded.removeFirst()
            recorded.addLast(request.take(80) to resolution.acceptingLanes)
            log("Mehrere Spuren erkennen denselben Satz: ${resolution.acceptingLanes.joinToString()}")
        }
        return resolution.winner?.value
    }

    companion object {
        private const val MAX_CONFLICTS = 16
    }
}
