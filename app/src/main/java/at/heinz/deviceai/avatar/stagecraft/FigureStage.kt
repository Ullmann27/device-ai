package at.heinz.deviceai.avatar.stagecraft

import org.json.JSONObject
import java.io.InputStream

/**
 * What the figure lane ([OwnerFigureLane]) reads of the Command03 stage besides the area host: the snapshot the stage
 * was given last, whether it is laid out narrow, and the installed figure (its manifest and its files). The Activity
 * implements it with [FigureStageRelay]; a host without the stage (tests, the native layout) has none.
 */
internal interface FigureStage {
    /** The snapshot the stage was given last (AgentActivity.syncCommand03HtmlState), or null while no stage is shown. */
    fun snapshot(): JSONObject?

    /** The stage is laid out narrow right now, by the page's own rule (holo-deck.js: window.innerWidth < 700). */
    fun narrow(): Boolean

    /**
     * [listener] gets every snapshot right after the stage was given it, on the UI thread; null stops it. There is one
     * listener (the figure lane), and it only reads the snapshot.
     */
    fun watch(listener: ((JSONObject) -> Unit)?)

    /** The text of the installed figure's manifest ([FigureShelf.parse]), or null when no figure is installed. */
    fun manifest(): String?

    /** The installed figure's folder ([FOLDER]) holds [file], a plain file name ([FigureShelf] allows no folder). */
    fun hasFile(file: String): Boolean

    companion object {
        /**
         * The installed figure's folder in the app's assets; the page loads its files as `assets/figure/<file>`. The
         * manifest and the bought Meshy files go in here together with the stage's figure drawer, never before: a
         * figure the page cannot draw would be announced but not shown. Today the folder does not exist.
         */
        const val FOLDER = "continuum-command03/assets/figure"
        const val MANIFEST = "figure.json"
    }
}

/**
 * The Activity's side of [FigureStage]: keeps the snapshot the stage was given last, hands each new one to the lane
 * and reads the figure through the given functions ([open] a file of [FigureStage.FOLDER], [list] its names). A
 * listener that fails is logged and never breaks the stage's own update; a figure that cannot be read is none.
 */
internal class FigureStageRelay(private val shown: () -> Boolean, private val narrowNow: () -> Boolean,
                                private val open: (String) -> InputStream?, private val list: () -> Array<String>?,
                                private val log: (String) -> Unit = {}) : FigureStage {
    private var last: JSONObject? = null
    private var listener: ((JSONObject) -> Unit)? = null

    /** The stage was just given [snapshot]. */
    fun presented(snapshot: JSONObject) {
        last = snapshot
        val current = listener ?: return
        runCatching { current(snapshot) }.onFailure { error -> log("Figur: ${error.javaClass.simpleName}") }
    }

    override fun snapshot(): JSONObject? = if (shown()) last else null

    override fun narrow(): Boolean = narrowNow()

    override fun watch(listener: ((JSONObject) -> Unit)?) { this.listener = listener }

    override fun manifest(): String? = runCatching { open(FigureStage.MANIFEST)?.use(::boundedText) }.getOrNull()

    override fun hasFile(file: String): Boolean = runCatching { list()?.contains(file) == true }.getOrDefault(false)

    companion object {
        /**
         * The text of [stream] as UTF-8, at most [limit] characters: one more than a manifest may have, so that a
         * larger file is refused by [FigureShelf.parse] without being read whole.
         */
        fun boundedText(stream: InputStream, limit: Int = FigureShelf.MAX_MANIFEST_CHARS + 1): String {
            val reader = stream.reader(Charsets.UTF_8)
            val out = StringBuilder()
            val buffer = CharArray(4_096)
            while (out.length < limit) {
                val read = reader.read(buffer, 0, minOf(buffer.size, limit - out.length))
                if (read < 0) break
                out.append(buffer, 0, read)
            }
            return out.toString()
        }
    }
}
