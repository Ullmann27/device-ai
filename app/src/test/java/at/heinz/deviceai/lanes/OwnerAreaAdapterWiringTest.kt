package at.heinz.deviceai.lanes

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Two promises of [OwnerAreaHost] are kept only in AgentActivity's OwnerAreaAdapter (cross-check of 18.12.2026):
 * - A permission question while Android still shows another one is answered [PermissionAnswer.BUSY], not as a refusal,
 *   so no lane tells the owner that he refused something he was never asked.
 * - A web question with a scope (the drive's route and live map) shows that scope in the dialog and in the chat instead
 *   of "Gilt nur für diese Anfrage"; every other question keeps today's words (cognitive.WebConsentWording).
 * These checks read the activity source (Robolectric cannot load here) and fail when a merge loses a connection.
 */
class OwnerAreaAdapterWiringTest {
    // Gradle runs unit tests in the module directory; an IDE may run them from the repository root.
    private val root = if (File("src/main/java").isDirectory) File(".") else File("app")
    private val activity by lazy { File(root, "src/main/java/at/heinz/deviceai/AgentActivity.kt").readText(Charsets.UTF_8) }

    /** The activity's text from [from] up to [to] (searched behind [from]), whitespace flattened. */
    private fun section(from: String, to: String): String {
        val start = activity.indexOf(from)
        assertTrue("missing: $from", start >= 0)
        val end = activity.indexOf(to, start)
        assertTrue("missing: $to", end > start)
        return activity.substring(start, end).replace(Regex("\\s+"), " ")
    }

    @Test
    fun aPermissionQuestionWhileAndroidAsksAnotherOneIsBusyNotRefused() {
        val area = section("private inner class OwnerAreaAdapter", "private inner class OwnerWorkToolsAdapter")
        val from = area.indexOf("override fun askPermissions(")
        assertTrue("the adapter answers askPermissions itself", from >= 0)
        val ask = area.substring(from, area.indexOf("override fun hasPermission(", from))
        assertTrue(ask, ask.contains("if (pendingOwnerAreaPermission != null) { done(at.heinz.deviceai.lanes.PermissionAnswer.BUSY); return }"))
        assertTrue(ask, ask.contains("done(at.heinz.deviceai.lanes.PermissionAnswer.GRANTED)"))
        assertTrue(ask, ask.contains("at.heinz.deviceai.lanes.PermissionAnswer.REFUSED"))
        assertTrue(ask, ask.contains(
            "androidx.core.app.ActivityCompat.requestPermissions(this@AgentActivity, permissions, OWNER_AREA_PERMISSION_CODE)"))
        // The yes/no question goes through the same door, so a waiting question is never asked twice.
        assertTrue(ask, ask.contains("override fun requestPermissions(permissions: Array<String>, done: (Boolean) -> Unit) = " +
            "askPermissions(permissions) { answer -> done(answer == at.heinz.deviceai.lanes.PermissionAnswer.GRANTED) }"))
        assertEquals(1, Regex("""ActivityCompat\.requestPermissions\(this@AgentActivity, permissions, OWNER_AREA_PERMISSION_CODE\)""")
            .findAll(activity).count())
    }

    @Test
    fun theWebQuestionShowsItsScopeInTheDialogAndInTheChat() {
        val confirm = section("requireIdle: Boolean,", "private fun consumePendingResearchChatReply()")
        assertTrue(confirm, confirm.contains("scope: String? = null,"))
        assertTrue(confirm, confirm.contains(".setMessage(at.heinz.deviceai.cognitive.WebConsentWording.dialog(call, explanation, scope))"))
        assertTrue(confirm, confirm.contains(
            "addAssistantMessage(at.heinz.deviceai.cognitive.WebConsentWording.chat(call, explanation, scope), preserveLocalContext = true)"))
        // The words live in one place: no second copy of the one-request sentence is left in the activity.
        assertEquals(0, Regex("Gilt nur für diese Anfrage").findAll(activity).count())
        assertEquals(0, Regex("Die Freigabe gilt nur für diese Anfrage").findAll(activity).count())

        // The area lanes' door hands the scope to the work tools' door, which hands it to the dialog.
        val area = section("private inner class OwnerAreaAdapter", "private inner class OwnerWorkToolsAdapter")
        assertTrue(area, area.contains("override fun confirmWebScoped(call: at.heinz.deviceai.cognitive.WebToolRequest, " +
            "explanation: String?, scope: String?, notGranted: String?, " +
            "completed: (at.heinz.deviceai.cognitive.ApprovedWebResearchSession?) -> Unit) = " +
            "work.confirmWebScoped(call, explanation, scope, notGranted, completed)"))
        val tools = section("private inner class OwnerWorkToolsAdapter", "override fun startResearch(")
        assertTrue(tools, tools.contains("confirmWebRequest(call, ResearchMode.STANDARD, requireIdle = true, " +
            "explanation = explanation, scope = scope, notGranted = notGranted)"))
        // The plain door (news feeds and every other lane) asks without a scope, as before.
        assertTrue(tools, tools.contains("= confirmWebScoped(call, explanation, null, notGranted, completed)"))
    }
}
