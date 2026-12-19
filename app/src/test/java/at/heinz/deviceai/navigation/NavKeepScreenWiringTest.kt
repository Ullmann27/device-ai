package at.heinz.deviceai.navigation

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * A route guidance only lives while the screen is on: Android stops handing positions to an app whose screen went off,
 * and there is no location foreground service. The activity therefore keeps the screen on while the navigation lane
 * reports an active drive on the stage, and the drive mode must not switch it off underneath a running guidance.
 * These checks read the activity source (Robolectric cannot load here) and fail when a merge loses the connection.
 */
class NavKeepScreenWiringTest {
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

    @Test
    fun theScreenStaysOnWhileTheNavigationLaneGuides() {
        val apply = body("private fun applyKeepScreenOn()")
        assertTrue(apply.contains("ownerAreaStage[\"navigation\"]?.optBoolean(\"active\", false) == true"))
        assertTrue(apply.contains("driveMode.active"))
        assertTrue(apply.contains("addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)"))
        assertTrue(apply.contains("clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)"))
    }

    @Test
    fun everyStageReportOfTheNavigationLaneReappliesTheScreenRule() {
        val stage = body("override fun stage(key: String, payload: org.json.JSONObject?)")
        assertTrue(stage.contains("if (key == \"navigation\") mainHandler.post { applyKeepScreenOn() }"))
    }

    @Test
    fun theDriveModeNeverSwitchesTheScreenOffUnderARunningGuidance() {
        val drive = body("private fun setDriveMode(active: Boolean, announce: Boolean)")
        assertEquals(2, Regex("applyKeepScreenOn\\(\\)").findAll(drive).count())
        // The only place that may clear the flag is the shared rule; a direct clear would end a running guidance.
        assertEquals(1, Regex("clearFlags\\(android\\.view\\.WindowManager\\.LayoutParams\\.FLAG_KEEP_SCREEN_ON\\)")
            .findAll(activity).count())
    }
}
