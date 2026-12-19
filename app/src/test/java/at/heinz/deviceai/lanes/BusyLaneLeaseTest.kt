package at.heinz.deviceai.lanes

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The lease of the single assistant lane as AgentActivity uses it (setBusy, holdsLane; the wiring:
 * LaneReleaseWiringTest): taken by a job, freed at once by the owner's STOP, taken by the next turn – and the late
 * return of the first job must not free the newer turn's lane.
 */
class BusyLaneLeaseTest {
    /** The busy state as AgentActivity keeps it; its setBusy asks the lease first and then sets the state. */
    private var busy = false
    private val lane = BusyLaneLease { busy }
    private fun setBusy(value: Boolean): Boolean = lane.change(value).also { busy = value }

    @Test fun busyThenStopThenANewTurnAndTheLateReturnDoesNotFreeIt() {
        // A job takes the free lane and keeps its lease.
        assertTrue(setBusy(true))
        val job = lane.lease
        assertTrue(lane.holds(job))
        // STOP frees the lane at once, while the job's work still runs.
        assertFalse(setBusy(false))
        assertFalse(lane.holds(job))
        // The next turn takes the lane: a lease of its own.
        assertTrue(setBusy(true))
        val turn = lane.lease
        assertNotEquals(job, turn)
        // The job returns late: it does not hold the lane, so it releases nothing; the newer turn keeps it.
        assertFalse(lane.holds(job))
        assertTrue(lane.holds(turn))
        assertTrue(busy)
    }

    @Test fun onlyTakingAFreeLaneStartsALease() {
        assertTrue(setBusy(true))
        val lease = lane.lease
        // Busy again while busy: the same lease, as before the extraction.
        assertFalse(setBusy(true))
        assertEquals(lease, lane.lease)
        assertTrue(lane.holds(lease))
        // Freeing does not count; a free lane is held by no lease.
        assertFalse(setBusy(false))
        assertFalse(setBusy(false))
        assertEquals(lease, lane.lease)
        assertFalse(lane.holds(lease))
        assertTrue(setBusy(true))
        assertEquals(lease + 1, lane.lease)
    }

    @Test fun aLaneBusyForAnotherReasonStartsNoLeaseAsBefore() {
        // AgentActivity's busy state also counts a pending deletion of the owner's facts as busy.
        var taken = false
        var deleting = false
        val lane = BusyLaneLease { taken || deleting }
        assertTrue(lane.change(true)); taken = true
        val job = lane.lease
        assertFalse(lane.change(false)); taken = false
        deleting = true
        // While the deletion is pending the lane is busy: taking it starts no new lease.
        assertFalse(lane.change(true)); taken = true
        assertEquals(job, lane.lease)
        deleting = false
        assertFalse(lane.change(false)); taken = false
        assertFalse(lane.holds(job))
    }
}
