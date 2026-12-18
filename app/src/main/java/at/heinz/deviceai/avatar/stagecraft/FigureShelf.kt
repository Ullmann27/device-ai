package at.heinz.deviceai.avatar.stagecraft

import at.heinz.deviceai.avatar.stagecraft.MeshyClipCatalog.Occasion
import org.json.JSONArray
import org.json.JSONObject

/**
 * What is installed in the app for the full-body figure: the figure file and the clip of each occasion.
 *
 * The shelf is read from a manifest that is written when bought Meshy files are put into the app. It is the only
 * way a figure or a clip becomes known to [AvatarPresentationDirector]; without a shelf, or with [EMPTY], the head
 * stays. The manifest is read strictly: one line that cannot be read, a file name that leaves the folder, an origin
 * that is not Meshy – and nothing of it is used.
 *
 *     {"schema": "continuum.avatar.figure.v1",
 *      "figure": {"file": "figur.glb", "bytes": 123, "sha256": "<64 hex>", "origin": "meshy-rigging"},
 *      "clips": [{"occasion": "STAND", "file": "figur.glb", "clip": "Idle", "seconds": 4.2, "loop": true,
 *                 "bytes": 123, "sha256": "<64 hex>", "origin": "meshy-library", "actionId": 0}]}
 *
 * `bytes` and `sha256` are those of the file as Meshy delivered it, so the page can refuse any other file – the
 * same guard the head has today. A clip may lie in the figure's own file (Meshy puts several presets into one
 * file) or in a file of its own.
 */
class FigureShelf private constructor(val figure: Figure?, private val clips: Map<Occasion, Clip>) {
    /** Where a file came from. Only Meshy's own results exist; there is no value for anything made elsewhere. */
    enum class Origin(val token: String) {
        RIGGING("meshy-rigging"), LIBRARY("meshy-library"), TEXT_TO_MOTION("meshy-text-to-motion"),
        VIDEO_TO_MOTION("meshy-video-to-motion");

        companion object {
            fun of(token: String?): Origin? = entries.firstOrNull { it.token == token }
        }
    }

    data class Figure(val file: String, val bytes: Long, val sha256: String, val origin: Origin)

    data class Clip(val occasion: Occasion, val file: String, val clip: String, val seconds: Double, val loop: Boolean,
                    val bytes: Long, val sha256: String, val origin: Origin, val actionId: Int?)

    /** The result of reading a manifest: the shelf ([EMPTY] when anything was wrong) and what was wrong. */
    data class Reading(val shelf: FigureShelf, val problems: List<String>) {
        val ok: Boolean get() = problems.isEmpty()
    }

    /** The body can be shown: the figure is there and it has a clip to stand with. A figure is never shown frozen. */
    val presentable: Boolean get() = figure != null && clips.containsKey(Occasion.STAND)

    val occasions: Set<Occasion> get() = clips.keys

    /** The clip installed for exactly this occasion. */
    fun clip(occasion: Occasion): Clip? = clips[occasion]

    /** The clip to play for [occasion]: its own, otherwise that of the simpler occasions it falls back to. */
    fun resolve(occasion: Occasion): Clip? {
        var next: Occasion? = occasion
        while (next != null) {
            clips[next]?.let { return it }
            next = next.fallback
        }
        return null
    }

    companion object {
        const val SCHEMA = "continuum.avatar.figure.v1"
        const val MAX_MANIFEST_CHARS = 32_768
        const val MAX_FILE_BYTES = 64L * 1024 * 1024
        const val MAX_CLIP_SECONDS = 120.0
        const val MAX_CLIP_NAME = 96
        /** The manifest has three levels (object, list of clips, clip). Deeper text is not handed to the parser. */
        private const val MAX_NESTING = 4
        private const val MAX_PROBLEMS = 12
        private const val MAX_ECHO = 40
        private val FILE = Regex("""[A-Za-z0-9][A-Za-z0-9._-]{0,90}\.glb""")
        private val SHA256 = Regex("""[0-9a-f]{64}""")

        val EMPTY = FigureShelf(null, emptyMap())

        /** Reads a manifest. Any problem leaves the whole shelf empty; [Reading.problems] says why. */
        fun parse(manifest: String?): Reading {
            val problems = ArrayList<String>()
            fun problem(text: String) { if (problems.size < MAX_PROBLEMS) problems.add(text) }
            if (manifest == null) return Reading(EMPTY, listOf("no manifest"))
            if (manifest.length > MAX_MANIFEST_CHARS) return Reading(EMPTY, listOf("manifest larger than $MAX_MANIFEST_CHARS characters"))
            if (!nestedAtMost(manifest, MAX_NESTING)) return Reading(EMPTY, listOf("manifest is nested deeper than $MAX_NESTING levels"))
            val root = try { JSONObject(manifest) } catch (_: Exception) { return Reading(EMPTY, listOf("manifest is not a JSON object")) }
            if (root.opt("schema") != SCHEMA) return Reading(EMPTY, listOf("schema is not $SCHEMA"))

            val figure = (root.opt("figure") as? JSONObject)?.let { json ->
                val file = file(json, "figure", ::problem)
                val bytes = bytes(json, "figure", ::problem)
                val sha = sha(json, "figure", ::problem)
                val origin = origin(json, "figure", ::problem)
                if (file != null && bytes != null && sha != null && origin != null) Figure(file, bytes, sha, origin) else null
            }
            if (root.opt("figure") !is JSONObject) problem("figure is missing")

            val clips = LinkedHashMap<Occasion, Clip>()
            val list = root.opt("clips") as? JSONArray
            if (list == null) problem("clips is missing")
            else if (list.length() > Occasion.entries.size) problem("more clips than occasions")
            else for (index in 0 until list.length()) {
                val where = "clip $index"
                val json = list.opt(index) as? JSONObject
                if (json == null) { problem("$where is not an object"); continue }
                val occasion = (json.opt("occasion") as? String)?.let { name -> Occasion.entries.firstOrNull { it.name == name } }
                if (occasion == null) problem("$where: unknown occasion ${echo(json.opt("occasion"))}")
                else if (clips.containsKey(occasion)) problem("$where: occasion ${occasion.name} twice")
                val file = file(json, where, ::problem)
                val bytes = bytes(json, where, ::problem)
                val sha = sha(json, where, ::problem)
                val origin = origin(json, where, ::problem)
                val name = (json.opt("clip") as? String)?.takeIf { text ->
                    text.isNotEmpty() && text.length <= MAX_CLIP_NAME && text.none { it.isISOControl() } && text == text.trim()
                }
                if (name == null) problem("$where: clip name missing, too long or with control characters")
                val seconds = (json.opt("seconds") as? Number)?.toDouble()?.takeIf { it.isFinite() && it > 0.0 && it <= MAX_CLIP_SECONDS }
                if (seconds == null) problem("$where: seconds must be above 0 and at most ${MAX_CLIP_SECONDS.toInt()}")
                val loop = json.opt("loop") as? Boolean
                if (loop == null) problem("$where: loop must be true or false")
                else if (occasion != null && loop != occasion.loops)
                    problem("$where: ${occasion.name} ${if (occasion.loops) "must" else "must not"} loop")
                // A preset is known by its number; a generated motion or a rigging clip has none.
                val action = json.opt("actionId").takeUnless { it == JSONObject.NULL }
                val actionId = (action as? Int)?.takeIf { it >= 0 }
                when {
                    action != null && actionId == null -> problem("$where: actionId must be a whole number from 0")
                    origin == Origin.LIBRARY && actionId == null -> problem("$where: a library clip needs its actionId")
                    origin != null && origin != Origin.LIBRARY && actionId != null -> problem("$where: only a library clip has an actionId")
                }
                if (occasion != null && file != null && bytes != null && sha != null && origin != null && name != null &&
                    seconds != null && loop != null && !clips.containsKey(occasion))
                    clips[occasion] = Clip(occasion, file, name, seconds, loop, bytes, sha, origin, actionId)
            }
            // One file has one size and one hash, wherever the manifest names it.
            if (problems.isEmpty()) {
                val seen = HashMap<String, Pair<Long, String>>()
                figure?.let { seen[it.file] = it.bytes to it.sha256 }
                clips.values.forEach { clip ->
                    val known = seen.put(clip.file, clip.bytes to clip.sha256)
                    if (known != null && known != clip.bytes to clip.sha256) problem("${clip.file}: two different sizes or hashes")
                }
            }
            return if (problems.isEmpty() && figure != null) Reading(FigureShelf(figure, clips), emptyList())
            else Reading(EMPTY, problems.ifEmpty { listOf("figure is missing") })
        }

        /** Brackets outside of texts never open more than [limit] levels. Keeps a recursive parser off deep input. */
        private fun nestedAtMost(text: String, limit: Int): Boolean {
            var depth = 0
            var inText = false
            var escaped = false
            for (char in text) {
                if (inText) {
                    if (escaped) escaped = false
                    else if (char == '\\') escaped = true
                    else if (char == '"') inText = false
                    continue
                }
                when (char) {
                    '"' -> inText = true
                    '{', '[' -> if (++depth > limit) return false
                    '}', ']' -> depth--
                }
            }
            return true
        }

        private fun file(json: JSONObject, where: String, problem: (String) -> Unit): String? {
            val value = (json.opt("file") as? String)?.takeIf { FILE.matches(it) && !it.contains("..") }
            if (value == null) problem("$where: file must be a plain .glb name without a folder")
            return value
        }

        private fun bytes(json: JSONObject, where: String, problem: (String) -> Unit): Long? {
            val raw = json.opt("bytes")
            val whole: Long? = if (raw is Int) raw.toLong() else raw as? Long
            val value = whole?.takeIf { it in 1..MAX_FILE_BYTES }
            if (value == null) problem("$where: bytes must be a whole number from 1 to $MAX_FILE_BYTES")
            return value
        }

        private fun sha(json: JSONObject, where: String, problem: (String) -> Unit): String? {
            val value = (json.opt("sha256") as? String)?.takeIf { SHA256.matches(it) }
            if (value == null) problem("$where: sha256 must be 64 lower-case hex digits")
            return value
        }

        private fun origin(json: JSONObject, where: String, problem: (String) -> Unit): Origin? {
            val value = Origin.of(json.opt("origin") as? String)
            if (value == null) problem("$where: origin must be one of ${Origin.entries.joinToString { it.token }}")
            return value
        }

        /** A foreign value in a message: short, one line, never the whole input. */
        private fun echo(value: Any?): String {
            val text = (value as? String) ?: return "(${if (value == null) "missing" else "not a text"})"
            return "\"" + text.take(MAX_ECHO).filter { !it.isISOControl() } + (if (text.length > MAX_ECHO) "…" else "") + "\""
        }
    }
}
