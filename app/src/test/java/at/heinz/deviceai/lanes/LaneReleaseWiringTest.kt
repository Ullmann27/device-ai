package at.heinz.deviceai.lanes

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * The owner's STOP frees the single assistant lane at once, although the work of a plain job (a television command,
 * a contact search, a file export) cannot be interrupted. When that work returns later, a newer turn may hold the lane:
 * the late job must not release that turn's lane nor clear its request flag, or the send button turns back into
 * "send" in the middle of the new answer. A change of conversation drops what the area lanes still have open, as
 * [OwnerAreaLane.reset] promises ("The conversation changed or the owner stopped").
 * These checks read the activity source (Robolectric cannot load here) and fail when a merge loses the guard.
 */
class LaneReleaseWiringTest {
    // Gradle runs unit tests in the module directory; an IDE may run them from the repository root.
    private val root = if (File("src/main/java").isDirectory) File(".") else File("app")
    private val activity by lazy { File(root, "src/main/java/at/heinz/deviceai/AgentActivity.kt").readText(Charsets.UTF_8) }

    /** The body of the first function whose declaration contains [signature], up to its closing brace. */
    private fun body(signature: String): String {
        val start = activity.indexOf(signature)
        assertTrue("missing: $signature", start >= 0)
        var depth = 0
        var opened = false
        for (index in activity.indexOf('{', start) until activity.length) {
            when (activity[index]) {
                '{' -> { depth++; opened = true }
                '}' -> { depth--; if (opened && depth == 0) return activity.substring(start, index + 1) }
            }
        }
        error("unbalanced: $signature")
    }

    /** Every release in [job] is the guarded one, and the lease is taken right after the lane. */
    private fun assertReleasesOnlyItsOwnLane(job: String) {
        assertTrue(job.contains("setBusy(true)\n            val laneLease = busyLease"))
        assertTrue(job.contains("val ours = holdsLane(laneLease)"))
        assertTrue(job.contains("if (ours || !busy) activeLocalRequest = false"))
        assertEquals(1, Regex("setBusy\\(false\\)").findAll(job).count())
        assertTrue(job.contains("if (ours) setBusy(false)"))
        // No unguarded clear of the request flag is left behind.
        assertEquals(1, Regex("activeLocalRequest = false").findAll(job).count())
    }

    @Test
    fun takingTheLaneStartsANewLease() {
        val busy = body("private fun setBusy(value: Boolean)")
        assertTrue(busy.contains("if(value && !busy) {\n            busyLease++"))
        assertTrue(activity.contains("private fun holdsLane(lease: Long): Boolean = busy && busyLease == lease"))
    }

    @Test
    fun aLatePlainJobLeavesANewerTurnsLaneAlone() {
        assertReleasesOnlyItsOwnLane(
            body("override fun <T> runJob(request: String, label: String, work: () -> T, done: (Result<T>) -> Unit) {"))
    }

    @Test
    fun aLateFileJobLeavesANewerTurnsLaneAlone() {
        assertReleasesOnlyItsOwnLane(
            body("override fun <T> runFileJob(request: String, work: (OwnerWorkFileJob) -> T, done: (Result<T>) -> Unit) {"))
    }

    @Test
    fun aChangeOfConversationDropsWhatTheAreaLanesHaveOpen() {
        // Both ways into another conversation (a stored one, a new one) end in this one clean-up.
        assertEquals(2, Regex("(?<![.\\w])(?<!fun )clearConversationPresentation\\(\\)").findAll(activity).count())
        assertTrue(body("private fun newSession()").contains("clearConversationPresentation()"))
        assertTrue(body("private fun clearConversationPresentation()").contains("runCatching { ownerAreaLanes.reset() }"))
    }
}
