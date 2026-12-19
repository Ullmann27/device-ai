package at.heinz.deviceai.understanding

import org.junit.Assert.*
import org.junit.Test

class OwnerIntentOrderTest {

    private val router = OwnerIntentRouter()

    private fun v(lane: OwnerIntentLane, value: String = lane.name) = LaneVerdict(lane, value)

    @Test fun proposedCoversEveryLaneExactlyOnce() {
        assertEquals(OwnerIntentLane.values().size, OwnerIntentOrder.PROPOSED.size)
        assertEquals(OwnerIntentLane.values().toSet(), OwnerIntentOrder.PROPOSED.toSet())
    }

    @Test fun worldviewIsLastAndContactsComeFirst() {
        assertEquals(OwnerIntentLane.WORLDVIEW, OwnerIntentOrder.PROPOSED.last())
        assertTrue(router.rank(OwnerIntentLane.CONTACT_CALL) < router.rank(OwnerIntentLane.PHONE))
        assertTrue(router.rank(OwnerIntentLane.PHONE) < router.rank(OwnerIntentLane.DEVICE_HOME))
        assertTrue(router.rank(OwnerIntentLane.DEVICE_HOME) < router.rank(OwnerIntentLane.MEDIA))
        assertTrue(router.rank(OwnerIntentLane.MEDIA) < router.rank(OwnerIntentLane.WORLDVIEW))
    }

    @Test fun emptyVerdictsHaveNoWinner() {
        val r = router.resolve<String>(emptyList())
        assertNull(r.winner)
        assertFalse(r.hasConflict)
        assertTrue(r.acceptingLanes.isEmpty())
    }

    @Test fun singleVerdictWinsWithoutConflict() {
        val r = router.resolve(listOf(v(OwnerIntentLane.MEDIA)))
        assertEquals(OwnerIntentLane.MEDIA, r.winner?.lane)
        assertEquals("MEDIA", r.winner?.value)
        assertFalse(r.hasConflict)
    }

    @Test fun earliestLaneWinsAndConflictIsFlagged() {
        val r = router.resolve(listOf(v(OwnerIntentLane.WORLDVIEW), v(OwnerIntentLane.CONTACT_CALL)))
        assertEquals(OwnerIntentLane.CONTACT_CALL, r.winner?.lane)
        assertTrue(r.hasConflict)
        assertEquals(listOf(OwnerIntentLane.CONTACT_CALL, OwnerIntentLane.WORLDVIEW), r.acceptingLanes)
    }

    @Test fun acceptingLanesAreSortedByPrecedence() {
        val r = router.resolve(
            listOf(v(OwnerIntentLane.FIGURE), v(OwnerIntentLane.PHONE), v(OwnerIntentLane.CODING))
        )
        assertEquals(
            listOf(OwnerIntentLane.PHONE, OwnerIntentLane.CODING, OwnerIntentLane.FIGURE),
            r.acceptingLanes
        )
        assertEquals(OwnerIntentLane.PHONE, r.winner?.lane)
    }

    @Test fun duplicateVerdictForLaneThrows() {
        assertThrows(IllegalArgumentException::class.java) {
            router.resolve(listOf(v(OwnerIntentLane.MEDIA), v(OwnerIntentLane.MEDIA)))
        }
    }

    @Test fun laneOutsideCustomOrderThrows() {
        val sub = OwnerIntentRouter(listOf(OwnerIntentLane.MEDIA, OwnerIntentLane.PHONE))
        assertThrows(IllegalArgumentException::class.java) {
            sub.resolve(listOf(v(OwnerIntentLane.WORLDVIEW)))
        }
    }

    @Test fun customOrderChangesTheWinner() {
        val reversed = OwnerIntentRouter(OwnerIntentOrder.PROPOSED.reversed())
        val r = reversed.resolve(listOf(v(OwnerIntentLane.WORLDVIEW), v(OwnerIntentLane.CONTACT_CALL)))
        assertEquals(OwnerIntentLane.WORLDVIEW, r.winner?.lane)
    }

    @Test fun routerRejectsEmptyOrDuplicateOrder() {
        assertThrows(IllegalArgumentException::class.java) { OwnerIntentRouter(emptyList()) }
        assertThrows(IllegalArgumentException::class.java) {
            OwnerIntentRouter(listOf(OwnerIntentLane.MEDIA, OwnerIntentLane.MEDIA))
        }
    }

    @Test fun winnerKeepsItsPayload() {
        val r = router.resolve(listOf(v(OwnerIntentLane.CASEFILE, "Akt 42"), v(OwnerIntentLane.WORLDVIEW, "Ort")))
        assertEquals("Akt 42", r.winner?.value)
    }
}
