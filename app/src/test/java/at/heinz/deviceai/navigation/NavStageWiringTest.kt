package at.heinz.deviceai.navigation

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * The navigation lane hands its display to the stage through AgentActivity's OwnerAreaAdapter.panel(). There the map
 * channel learns that a drive with a map stands, the route grant of the mode "Fragen" ("mapGrant") becomes the map
 * channel's consent for this drive, and the camera wish ("camera") opens the camera view for the page. These checks read
 * the activity source (Robolectric cannot load here) and fail when a merge loses one of these connections.
 */
class NavStageWiringTest {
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
    fun theRouteGrantOfTheModeAskBecomesTheMapConsentOfThisDrive() {
        // Whitespace flattened: a line break moved by a formatter changes nothing, a lost condition fails.
        val panel = body("override fun panel(display: org.json.JSONObject?)").replace(Regex("\\s+"), " ")
        val navigation = panel.indexOf("command03MapTiles.navigation(drive && display?.optJSONObject(\"map\") != null)")
        assertTrue("the map channel follows the drive", navigation >= 0)
        assertTrue("the drive's map grant reaches the map channel", panel.contains("command03MapTiles.grantForDrive()"))
        // Only a navigation display with a map that carries the lane's mapGrant gives the consent.
        val grant = panel.indexOf("if (drive && display?.optJSONObject(\"map\") != null && " +
            "display?.optBoolean(\"mapGrant\", false) == true) command03MapTiles.grantForDrive()")
        assertTrue(panel, grant >= 0)
        // grantForDrive() only counts while a navigation stands, so it must come after navigation(...).
        assertTrue("grantForDrive() after navigation(...)", grant > navigation)
        // Only this display gives the consent; nowhere else in the activity is the map granted for a drive.
        assertEquals(1, Regex("""command03MapTiles\.grantForDrive\(\)""").findAll(activity).count())
    }

    @Test
    fun theCameraWishOfTheDriveOpensTheCameraViewOnlyWithThePermission() {
        val panel = body("override fun panel(display: org.json.JSONObject?)")
        assertTrue(panel.contains("command03NavigationCamera = drive && display?.optBoolean(\"camera\", false) == true"))
        val stage = activity.substring(activity.indexOf("cameraAllowed = {"), activity.indexOf("onHoloScreen ="))
        assertTrue(stage, stage.contains("command03NavigationCamera"))
        assertTrue(stage, stage.contains("checkSelfPermission(android.Manifest.permission.CAMERA)"))
    }
}
