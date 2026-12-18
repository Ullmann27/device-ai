package at.heinz.deviceai.lanes

/**
 * The lease of the single assistant lane. Taking the free lane starts a new lease; a job keeps the lease it took. The
 * owner's STOP frees the lane at once although some work cannot be interrupted, and the next turn takes it again with
 * a lease of its own: a job that returns late then sees with [holds] that the lane is no longer its own and releases
 * nothing. Pure, single-threaded (UI thread).
 *
 * The busy state itself stays with its owner and is read through [busy] (AgentActivity: its busy field, which also
 * counts a pending deletion of the owner's facts and which tests set directly); this class only keeps the lease.
 */
class BusyLaneLease(private val busy: () -> Boolean) {
    /** Counts up each time the lane is taken while it was free. */
    var lease = 0L
        private set

    /**
     * Call right before the lane is set busy or free ([value]).
     * @return true when this takes the free lane: a new lease starts.
     */
    fun change(value: Boolean): Boolean {
        val starting = value && !busy()
        if (starting) lease++
        return starting
    }

    /** Whether the lane taken with [lease] is still held. */
    fun holds(lease: Long): Boolean = busy() && this.lease == lease
}
