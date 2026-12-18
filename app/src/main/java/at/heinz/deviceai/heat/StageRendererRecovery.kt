package at.heinz.deviceai.heat

/**
 * What to do when the stage page's renderer process is gone (finding F1).
 *
 * The stage is a WebView whose page runs in a process of its own. Android may end that process to reclaim memory –
 * not a rare case next to an on-device model of several gigabytes – and it can crash. Unhandled, Android then ends
 * the whole app. The stage reports the end, the activity removes and destroys the dead view and asks this budget
 * whether to build a new one: at most [MAX_REBUILDS] automatic rebuilds within [WINDOW_MS]. A page that keeps dying
 * would otherwise rebuild itself in a loop; after the budget the stage stays off and the owner decides with one tap
 * ("Bühne neu laden"), the app keeps running in its native view.
 *
 * Pure logic for one activity on the UI thread: no clock of its own (monotonic milliseconds are handed in), no
 * Android, bounded state (the last [MAX_REBUILDS] rebuild times).
 */
class StageRendererRecovery {
    enum class Action {
        /** Build a new stage now (or when the activity is in front again). */
        REBUILD,
        /** The budget is used up: the stage stays off until the owner asks for it. */
        STAY_OFF
    }

    /** Why the renderer ended, as Android reported it; for the work log only. */
    enum class Cause { CRASHED, RECLAIMED }

    private val rebuilds = ArrayDeque<Long>(MAX_REBUILDS)
    private var lastGoneMs: Long? = null

    /** Ends of the renderer since this activity started (both kinds); for the work log. */
    var ends: Int = 0
        private set

    /** True while the stage stays off after the budget was used up. */
    var stayingOff: Boolean = false
        private set

    var lastCause: Cause? = null
        private set

    /** The renderer of the stage ended at [nowMs]. */
    fun gone(nowMs: Long, crashed: Boolean): Action {
        ends = if (ends == Int.MAX_VALUE) ends else ends + 1
        lastCause = if (crashed) Cause.CRASHED else Cause.RECLAIMED
        // A time before the last report (clock handed in wrongly) counts as "just now": bad input never adds a rebuild.
        val now = lastGoneMs?.let { maxOf(it, nowMs) } ?: nowMs
        lastGoneMs = now
        val recent = rebuilds.count { now - it in 0 until WINDOW_MS }
        if (recent >= MAX_REBUILDS) {
            stayingOff = true
            return Action.STAY_OFF
        }
        if (rebuilds.size == MAX_REBUILDS) rebuilds.removeFirst()
        rebuilds.addLast(now)
        stayingOff = false
        return Action.REBUILD
    }

    /**
     * The owner asked for the stage again ("Bühne neu laden"). His tap is always honoured; the rebuilds already
     * counted stay counted, so a page that dies at once again turns the stage off again without another loop.
     */
    fun ownerReload() {
        stayingOff = false
    }

    companion object {
        const val MAX_REBUILDS = 2
        const val WINDOW_MS = 60_000L
    }
}
