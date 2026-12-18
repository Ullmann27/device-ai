package at.heinz.deviceai.duewatch

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * The wächter's answers with displays keep the owner's sentence as the holo deck's heading, while nothing of it enters
 * the model's context: AgentActivity's OwnerAreaAdapter.replyWithDisplaysUnrecorded shows [heading] on the deck and
 * hands the reply over with an empty request. Robolectric cannot load the activity here, so this reads its source.
 */
class DueStageHeadingWiringTest {
    private val root = if (File("src/main/java").isDirectory) File(".") else File("app")
    private val activity by lazy { File(root, "src/main/java/at/heinz/deviceai/AgentActivity.kt").readText(Charsets.UTF_8) }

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

    @Test fun theHeadingTitlesTheDeckAndTheReplyGoesWithoutARequest() {
        val unrecorded = body("override fun replyWithDisplaysUnrecorded(heading: String, text: String)").replace(Regex("\\s+"), " ")
        assertTrue("the heading titles the deck", unrecorded.contains("presentHoloAnswer(heading, script.text, script.cues)"))
        assertTrue("the reply goes with an empty request", Regex("""reply\(\s*"", script\.text\)""").findAll(unrecorded).count() == 2)
        assertFalse("the heading never becomes the request", Regex("""reply\(\s*heading""").containsMatchIn(unrecorded))
        assertFalse("nothing is recorded directly", unrecorded.contains("addNonModelReply"))
    }
}
