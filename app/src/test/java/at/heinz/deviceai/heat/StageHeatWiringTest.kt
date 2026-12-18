package at.heinz.deviceai.heat

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * The heat building blocks are pure logic; their effect depends on being connected in the shared files. These checks
 * read the sources and fail when a merge loses a connection (Robolectric cannot load here, so the activity itself
 * is not run). The behaviour of the page side is tested in tools/command03-native-qa/native-bridge-behavior.test.mjs.
 */
class StageHeatWiringTest {
    // Gradle runs unit tests in the module directory; an IDE may run them from the repository root.
    private val root = if (File("src/main/java").isDirectory) File(".") else File("app")
    private fun source(path: String): String = File(root, path).readText(Charsets.UTF_8)
    private val activity by lazy { source("src/main/java/at/heinz/deviceai/AgentActivity.kt") }
    private val stage by lazy { source("src/main/java/at/heinz/deviceai/ui/ContinuumCommand03OriginalStage.kt") }
    private val bridge by lazy { source("src/main/assets/continuum-command03/native-bridge.js") }

    /** The body of the first function whose declaration contains [signature], up to its closing brace. */
    private fun body(text: String, signature: String): String {
        val start = text.indexOf(signature)
        assertTrue("missing: $signature", start >= 0)
        var depth = 0
        var opened = false
        for (index in text.indexOf('{', start) until text.length) {
            when (text[index]) {
                '{' -> { depth++; opened = true }
                '}' -> { depth--; if (opened && depth == 0) return text.substring(start, index + 1) }
            }
        }
        error("unbalanced: $signature")
    }

    @Test
    fun `F1 the stage reports a lost renderer as handled and the activity replaces it`() {
        val gone = body(stage, "override fun onRenderProcessGone(")
        assertTrue(gone.contains("return true"))
        assertTrue("a handled end must not be reported as unhandled", !gone.contains("return false"))
        assertTrue(gone.contains("onRendererGone(stage, detail.didCrash())"))
        assertTrue(activity.contains("onRendererGone = ::onCommand03RendererGone"))
        val handler = body(activity, "private fun onCommand03RendererGone(")
        assertTrue("the dead view is removed and destroyed", handler.contains("closeCommand03HtmlStage()"))
        assertTrue(handler.contains("command03StageRecovery.gone("))
        assertTrue("a rebuild happens in front only", handler.contains("command03StageRebuildRoot = root"))
        assertTrue(body(activity, "override fun onResume()").contains("command03StageRebuildRoot?.let(::rebuildCommand03Stage)"))
        assertTrue(body(activity, "private fun attachCommand03MainStage(").contains("command03StageRecovery.stayingOff"))
        assertTrue(body(activity, "private fun showCommand03StageNotice(").contains("Bühne neu laden"))
    }

    @Test
    fun `W1 the rest level reaches the stage snapshot and the owner's actions reach the tracker`() {
        val sync = body(activity, "private fun syncCommand03HtmlState()")
        val rest = sync.indexOf("data.put(\"rest\", rest.wire())")
        assertTrue(rest > 0)
        assertTrue("rest is decided before the page gets the snapshot", rest < sync.indexOf("stage.present(data)"))
        assertTrue("one timer, re-armed per snapshot", sync.contains("mainHandler.removeCallbacks(stageRestRecheck)") &&
            sync.contains("rest.recheckInMs?.let { mainHandler.postDelayed(stageRestRecheck, it) }"))
        assertTrue(sync.contains("working = busy || voiceSpeaking"))
        assertTrue(sync.contains("attentive = voiceListening"))
        assertTrue(body(activity, "override fun onUserInteraction()").contains("stageRest.ownerActed("))
        assertTrue(body(activity, "private fun receiveCommand03Draft(").contains("stageRest.ownerActed("))
        assertTrue(body(activity, "override fun onPause()").contains("mainHandler.removeCallbacks(stageRestRecheck)"))
        assertTrue(body(activity, "override fun stage(key: String").contains("stageRestChanged()"))
        assertTrue(body(activity, "private fun addBubble(").contains("stageRest.stageChanged("))
    }

    @Test
    fun `W2 W3 W7 the page reads the rest level, sleeps between frames and listens to the sensor only when awake`() {
        assertTrue(bridge.contains("const rest=restOf(state.rest);"))
        assertTrue(bridge.contains("document.body.classList.toggle('native-rest-still',rest!==null&&rest.pauseLoops);"))
        assertTrue(bridge.contains("if(wait>34) sleeping = setTimeout("))
        val css = source("src/main/assets/continuum-command03/native-layer.css")
        assertTrue(css.contains("body[data-design=\"command03\"].native-rest-still *::after {animation-play-state:paused!important;}"))
        assertTrue(css.contains(":not([data-native-effects=\"full\"]) .native-holo-field::before"))
        val holo = source("src/main/assets/continuum-command03/holo-deck.js")
        assertTrue(holo.contains("(rest === undefined || rest === 'awake')"))
    }

    @Test
    fun `W4 the dashboard counts the app's files at most once a minute and slows down at rest`() {
        val collector = source("src/main/java/at/heinz/deviceai/ContinuumDashboardCollector.kt")
        assertTrue(collector.contains("private val storageStats = at.heinz.deviceai.ui.ThrottledRead(60_000L)"))
        val code = collector.lines().map { it.substringBefore("//") }.joinToString("\n")
        assertEquals("the walk over all files runs only inside the throttle", 2, Regex("\\bstorage\\(\\)").findAll(code).count())
        assertTrue(collector.contains("val storage = storageStats.get(SystemClock.elapsedRealtime())"))
        val refresh = body(activity, "private val dashboardRefresh = object : Runnable")
        assertTrue(refresh.contains("if (stageRest.level == at.heinz.deviceai.heat.StageRestPolicy.Level.AWAKE || !hasWindowFocus()) 5_000L"))
        assertTrue("slow only while the stage rests and no dialog is in front", refresh.contains("else 30_000L"))
    }
}
