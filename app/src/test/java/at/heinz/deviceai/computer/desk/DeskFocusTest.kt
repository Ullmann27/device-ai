package at.heinz.deviceai.computer.desk

import at.heinz.deviceai.cockpit.CockpitAnimationBus
import at.heinz.deviceai.cognitive.ActionNode
import at.heinz.deviceai.cognitive.CockpitWorkEmitter
import at.heinz.deviceai.cognitive.CockpitWorkEvent
import at.heinz.deviceai.cognitive.CockpitWorkReducer
import at.heinz.deviceai.cognitive.ComputerApp
import at.heinz.deviceai.cognitive.ComputerGoal
import at.heinz.deviceai.cognitive.EffectVerdict
import at.heinz.deviceai.cognitive.LiveActionEvent
import at.heinz.deviceai.cognitive.LiveActionEventSink
import at.heinz.deviceai.cognitive.LiveTargetBounds
import at.heinz.deviceai.cognitive.NodeActionFrame
import at.heinz.deviceai.cognitive.NodeActionKind
import at.heinz.deviceai.cognitive.NodeActionRequest
import at.heinz.deviceai.cognitive.NodeActionResult
import at.heinz.deviceai.cognitive.ObservationStamp
import at.heinz.deviceai.cognitive.OwnerComputerIntent
import at.heinz.deviceai.cognitive.OwnerComputerWorkflow
import at.heinz.deviceai.cognitive.liveSha256
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The spot of the next input comes from the real workflow: before each dispatch it names the centre of the one node
 * the step addresses (FOCUS), and the existing reducer accepts it. Invented app, invented search text.
 */
class DeskFocusTest {
    private val pkg = "org.example.sample"
    private val search = LiveTargetBounds(.1f, .1f, .8f, .2f)
    private fun node(label: String, editable: Boolean = false, clickable: Boolean = false, bounds: LiveTargetBounds? = search) =
        ActionNode(label, null, true, true, clickable, false, editable, false, bounds)
    private fun frame(revision: Long, nodes: List<ActionNode>) = NodeActionFrame(
        ObservationStamp("task", 47, revision, pkg, 4, "tree-$revision", revision * 1_000_000, revision), true, true, nodes)

    private inner class Port(var frame: NodeActionFrame) : OwnerComputerWorkflow.Port {
        override fun checkActive() {}
        override fun observe() = frame
        override fun perform(request: NodeActionRequest, events: LiveActionEventSink): NodeActionResult {
            val before = frame
            val target = before.nodes.single { request.selector.matches(it) }
            events.emit(LiveActionEvent.Dispatched("task", request.stepId, request.kind, pkg, target.bounds,
                before.stamp.revision, before.stamp.frameSequence))
            frame = frame(before.stamp.revision + 1, before.nodes.map {
                if (request.selector.matches(it)) it.copy(textDigest = liveSha256(checkNotNull(request.text))) else it
            })
            events.emit(LiveActionEvent.Observed("task", request.stepId, frame.stamp))
            events.emit(LiveActionEvent.Verified("task", request.stepId, request.kind, EffectVerdict.CONFIRMED))
            return NodeActionResult(request.kind, EffectVerdict.CONFIRMED, true, true, true, before.stamp, frame.stamp, "CONFIRMED")
        }
        override fun click(before: NodeActionFrame, label: String, expectedLabel: String, expectedEditable: Boolean,
                           expectedHeading: Boolean, expectedSearchField: Boolean, expectedComposeField: Boolean,
                           onDispatched: (LiveTargetBounds?, Long) -> Unit): NodeActionFrame {
            onDispatched(search, before.stamp.frameSequence)
            frame = frame(before.stamp.revision + 1, listOf(node("Suchen", editable = true)))
            return frame
        }
    }

    private fun run(start: NodeActionFrame): List<CockpitWorkEvent> {
        val seen = mutableListOf<CockpitWorkEvent>()
        val bus = CockpitAnimationBus().also { it.subscribe { e -> if (e is CockpitWorkEvent) seen += e } }
        val result = OwnerComputerWorkflow("task", pkg, 47, CockpitWorkEmitter("task", 9, bus))
            .run(OwnerComputerIntent(ComputerApp.WHATSAPP, ComputerGoal.SEARCH, "Beispielort"), Port(start))
        assertEquals(OwnerComputerWorkflow.Status.VERIFIED, result.status)
        return seen
    }

    @Test fun eachInputIsAnnouncedAtItsMeasuredSpotBeforeDispatch() {
        val seen = run(frame(1, listOf(node("Suchen", clickable = true))))
        val focus = seen.filter { it.stage == CockpitWorkEvent.Stage.FOCUS }
        val dispatched = seen.filter { it.stage == CockpitWorkEvent.Stage.DISPATCHED }
        assertEquals(2, focus.size)
        assertEquals(2, dispatched.size)
        assertEquals(listOf(CockpitWorkEvent.Action.CLICK, CockpitWorkEvent.Action.SET_TEXT), focus.map { it.action })
        for ((announced, done) in focus.zip(dispatched)) {
            assertEquals(done.stepId, announced.stepId)
            assertTrue(seen.indexOf(announced) < seen.indexOf(done))
            assertEquals(search.centerX, checkNotNull(announced.target).x, 1e-6f)
            assertEquals(search.centerY, checkNotNull(announced.target).y, 1e-6f)
        }
        // The cockpit reducer that feeds the panel accepts every event in order, FOCUS included.
        val reducer = CockpitWorkReducer().also { it.bind("task", 9) }
        assertTrue(seen.all { reducer.apply(it, Long.MAX_VALUE) })
        assertEquals(CockpitWorkEvent.Stage.COMPLETED, reducer.snapshot(Long.MAX_VALUE).stage)
    }

    @Test fun noMeasuredBoundsNoAnnouncement() {
        val seen = run(frame(1, listOf(node("Suchen", clickable = true, bounds = null))))
        // The click target had no bounds: no FOCUS for it; the field after the click has bounds and is announced.
        assertEquals(1, seen.count { it.stage == CockpitWorkEvent.Stage.FOCUS })
        assertEquals(CockpitWorkEvent.Action.SET_TEXT, seen.single { it.stage == CockpitWorkEvent.Stage.FOCUS }.action)
    }
}
