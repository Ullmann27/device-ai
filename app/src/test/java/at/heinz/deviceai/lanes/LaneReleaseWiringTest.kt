package at.heinz.deviceai.lanes

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * The owner's STOP frees the single assistant lane at once. The work of a plain job (a television command, a contact
 * search) and a file export cannot be interrupted; a Gmail job ends at its next check (OwnerMailDirector.stop). When
 * such work returns later, a newer turn may hold the lane: the late job must not release that turn's lane nor clear
 * its request flag, or the send button turns back into "send" in the middle of the new answer. The lease itself is the
 * pure [BusyLaneLease] (its behaviour: BusyLaneLeaseTest). A change of conversation drops what the area lanes still
 * have open, as [OwnerAreaLane.reset] promises ("The conversation changed or the owner stopped"), and a file job that
 * ends in another chat tells its lane, which logs the end truthfully and says nothing in the chat now open.
 * These checks read the activity source (Robolectric cannot load here) and only prove the wiring: spaces and line
 * breaks may change, the calls and their order may not.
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

    private fun has(text: String, pattern: String) = Regex(pattern).containsMatchIn(text)

    private val plainJob get() = body("override fun <T> runJob(request: String, label: String, work: () -> T, done: (Result<T>) -> Unit) {")
    private val fileJob get() = body("fun <T> runFileJob(request: String, work: (OwnerWorkFileJob) -> T, done: (Result<T>) -> Unit,")

    /** Every release in [job] is the guarded one; the lease is taken right after the lane and checked after the work. */
    private fun assertReleasesOnlyItsOwnLane(job: String) {
        assertTrue(job, has(job, "setBusy\\(true\\)\\s+val laneLease = busyLease\\b"))
        // The check runs in the UI continuation, after the work has returned.
        val work = job.indexOf("runCatching { work(")
        val continuation = job.indexOf("runOnUiThread", work)
        val check = job.indexOf("val ours = holdsLane(laneLease)")
        assertTrue(job, work >= 0 && continuation > work && check > continuation)
        assertTrue(job, has(job, "if\\s*\\(ours\\s*\\|\\|\\s*!busy\\)\\s*activeLocalRequest = false"))
        assertEquals(1, Regex("setBusy\\(false\\)").findAll(job).count())
        assertTrue(job, has(job, "if\\s*\\(ours\\)\\s*setBusy\\(false\\)"))
        // No unguarded clear of the request flag is left behind.
        assertEquals(1, Regex("activeLocalRequest = false").findAll(job).count())
    }

    @Test
    fun theLaneTakesItsLeaseFromThePureLease() {
        // No counter of its own: BusyLaneLease takes a new lease when the free lane is taken, holdsLane asks it.
        assertTrue(has(activity, "private val busyLane = at\\.heinz\\.deviceai\\.lanes\\.BusyLaneLease\\s*\\{\\s*busy\\s*\\}"))
        // The busy state stays the activity's own field (UI tests read and set it directly), and a pending deletion of
        // the owner's facts still counts as busy.
        assertTrue(has(activity, "private var busy = false\\s+get\\(\\) = field \\|\\| ownerFactDeletionPending\\.get\\(\\)"))
        assertTrue(has(activity, "private val busyLease: Long get\\(\\) = busyLane\\.lease"))
        assertTrue(has(activity, "private fun holdsLane\\(lease: Long\\): Boolean = busyLane\\.holds\\(lease\\)"))
        val busy = body("private fun setBusy(value: Boolean)")
        // The lease is asked before the state changes.
        val change = busy.indexOf("val starting = busyLane.change(value)")
        assertTrue(busy, change >= 0 && busy.indexOf("busy = value") > change)
        assertFalse(busy, busy.contains("busyLease++"))
        assertFalse(activity.contains("private var busyLease"))
    }

    @Test
    fun aLatePlainJobLeavesANewerTurnsLaneAlone() = assertReleasesOnlyItsOwnLane(plainJob)

    @Test
    fun aLateFileJobLeavesANewerTurnsLaneAlone() = assertReleasesOnlyItsOwnLane(fileJob)

    @Test
    fun aChangeOfConversationDropsWhatTheAreaLanesHaveOpen() {
        // Both ways into another conversation (a stored one, a new one) end in this one clean-up.
        assertEquals(2, Regex("(?<![.\\w])(?<!fun )clearConversationPresentation\\(\\)").findAll(activity).count())
        assertTrue(body("private fun newSession()").contains("clearConversationPresentation()"))
        assertTrue(body("private fun clearConversationPresentation()").contains("ownerAreaLanes.reset()"))
    }

    @Test
    fun neitherStopNorAChangeOfConversationBuildsTheAreaLanesOnlyToResetThem() {
        assertTrue(has(activity, "internal val ownerAreaLanes by ownerAreaLanesBuilt\\b"))
        for (owner in listOf(body("private fun clearConversationPresentation()"), body("private fun cancelLocalRequest() {"))) {
            assertTrue(owner, has(owner, "if\\s*\\(ownerAreaLanesBuilt\\.isInitialized\\(\\)\\)\\s*ownerAreaLanes\\.reset\\(\\)"))
        }
    }

    @Test
    fun theOwnersStopEndsAGmailJobToo() {
        assertTrue(has(activity, "internal val ownerMail by ownerMailBuilt\\b"))
        val stop = body("private fun cancelLocalRequest() {")
        assertTrue(stop, has(stop, "if\\s*\\(ownerMailBuilt\\.isInitialized\\(\\)\\)\\s*ownerMail\\.stop\\(\\)"))
        // No comment on these jobs claims that every such work cannot be interrupted any more.
        assertFalse(plainJob, plainJob.contains("this work cannot be interrupted"))
        assertFalse(fileJob, fileJob.contains("this work cannot be interrupted"))
    }

    @Test
    fun aFileJobThatEndsInAnotherChatTellsItsLane() {
        val job = fileJob
        assertTrue(job, has(job, "if\\s*\\(this@AgentActivity\\.sessionId == owner\\)\\s*done\\(result\\)\\s*else\\s*elsewhere\\(result\\)"))
        assertFalse(job, job.contains("EXPORT ·"))
        // Only the export keeps the export line; Gmail and sending hear of the end themselves.
        val export = body("override fun <T> runFileJob(request: String, work: (OwnerWorkFileJob) -> T, done: (Result<T>) -> Unit)")
        assertTrue(export, export.contains("EXPORT · Sitzung gewechselt · "))
        for (lane in listOf("private inner class OwnerMailAdapter", "private inner class OwnerSendAdapter")) {
            val adapter = body(lane)
            assertTrue(adapter, has(adapter, "this\\.work\\.runFileJob\\(request,[\\s\\S]*?\\},\\s*done,\\s*elsewhere = done\\)"))
        }
    }
}
