package at.heinz.deviceai.worldview

import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * A rectangle around one detected person in a picture, in shares of the picture (0 = left/top edge, 1 = right/bottom
 * edge), with the detector's confidence (0…1). It carries nothing else: no pixels, no face, no feature vector, no
 * identity – a person here is only "somebody stands there".
 */
internal data class PersonBox(val left: Double, val top: Double, val right: Double, val bottom: Double, val score: Double) {
    val width: Double get() = right - left
    val height: Double get() = bottom - top
    val area: Double get() = width * height
}

/**
 * The outcome of counting. [boxes]: one per counted person, most confident first. [uncertain]: the figure is an
 * estimate (many small or weak detections). [atLeast]: more persons were found than are kept – [count] is a floor.
 */
internal data class PeopleCountResult(val count: Int, val boxes: List<PersonBox>, val uncertain: Boolean, val atLeast: Boolean)

/**
 * Counting persons from the rectangles a detector found – pure geometry, no model and no picture here. The detector
 * (on the device) reports rectangles of the class "person"; this turns them into one figure: weak detections are
 * dropped, several rectangles on the same person become one, and the result says when it is only an estimate.
 */
internal object PeopleCount {
    /** No more detections than this are looked at (the most confident ones). */
    const val MAX_DETECTIONS = 5_000
    /** No more persons than this are counted one by one; beyond it the result is "at least". */
    const val MAX_PEOPLE = 300
    const val DEFAULT_MIN_SCORE = 0.35
    const val DEFAULT_OVERLAP = 0.5
    /** From this many persons on, a single frame of a wide camera is an estimate. */
    const val CROWD = 25
    private const val EDGE_TOLERANCE = 0.02
    private const val MIN_SIDE = 0.002
    private const val SMALL_HEIGHT = 0.04
    private const val WEAK_MARGIN = 0.15

    /** [box] with its edges inside the picture; null when it is no rectangle in the picture at all. */
    internal fun clean(box: PersonBox): PersonBox? {
        val values = doubleArrayOf(box.left, box.top, box.right, box.bottom, box.score)
        if (values.any { !it.isFinite() }) return null
        if (box.score < 0.0 || box.score > 1.0) return null
        if (values.take(4).any { it < -EDGE_TOLERANCE || it > 1 + EDGE_TOLERANCE }) return null
        val cleaned = PersonBox(box.left.coerceIn(0.0, 1.0), box.top.coerceIn(0.0, 1.0), box.right.coerceIn(0.0, 1.0),
            box.bottom.coerceIn(0.0, 1.0), box.score)
        return cleaned.takeIf { it.width >= MIN_SIDE && it.height >= MIN_SIDE }
    }

    /** Intersection over union of two rectangles (0 = apart, 1 = the same). */
    internal fun overlap(a: PersonBox, b: PersonBox): Double {
        val w = min(a.right, b.right) - max(a.left, b.left)
        val h = min(a.bottom, b.bottom) - max(a.top, b.top)
        if (w <= 0 || h <= 0) return 0.0
        val intersection = w * h
        val union = a.area + b.area - intersection
        return if (union <= 0) 0.0 else intersection / union
    }

    /**
     * The persons in [detections]: every rectangle with at least [minScore], and of rectangles that cover each other
     * by more than [maxOverlap] only the most confident one.
     */
    fun count(detections: List<PersonBox>, minScore: Double = DEFAULT_MIN_SCORE, maxOverlap: Double = DEFAULT_OVERLAP): PeopleCountResult {
        require(minScore.isFinite() && minScore in 0.05..0.99) { "minScore out of range" }
        require(maxOverlap.isFinite() && maxOverlap in 0.1..0.9) { "maxOverlap out of range" }
        val order = compareByDescending<PersonBox> { it.score }.thenBy { it.top }.thenBy { it.left }.thenBy { it.bottom }.thenBy { it.right }
        // The most confident [MAX_DETECTIONS] of ALL detections: a bounded heap whose head is the weakest kept one, so
        // a confident rectangle late in a long list is never cut off before the choice.
        val strongest = java.util.PriorityQueue(MAX_DETECTIONS + 1, order.reversed())
        for (box in detections) {
            val cleaned = clean(box)?.takeIf { it.score >= minScore } ?: continue
            strongest.add(cleaned)
            if (strongest.size > MAX_DETECTIONS) strongest.poll()
        }
        val candidates = strongest.sortedWith(order)
        val kept = ArrayList<PersonBox>()
        var beyond = false
        for (box in candidates) {
            if (kept.any { overlap(it, box) > maxOverlap }) continue
            if (kept.size >= MAX_PEOPLE) { beyond = true; break }
            kept.add(box)
        }
        val weak = kept.count { it.score < minScore + WEAK_MARGIN }
        val small = kept.count { it.height < SMALL_HEIGHT }
        val uncertain = beyond || kept.size >= CROWD || (kept.isNotEmpty() && (weak * 3 > kept.size || small * 2 > kept.size))
        return PeopleCountResult(kept.size, kept, uncertain, beyond)
    }

    /** What is said. Always that persons were counted – never who they are. */
    fun spoken(result: PeopleCountResult): String = when {
        result.count == 0 -> "Ich sehe auf dem Bild keine Person."
        result.atLeast -> "Auf dem Bild sind mindestens ${result.count} Personen – es sind zu viele, um sie einzeln sicher zu zählen."
        result.count == 1 -> if (result.uncertain) "Ich sehe auf dem Bild eine Person, bin mir aber nicht sicher." else "Ich sehe auf dem Bild eine Person."
        result.uncertain -> "Ich zähle auf dem Bild ungefähr ${result.count} Personen. Die Figuren sind klein oder undeutlich, die Zahl ist geschätzt."
        else -> "Ich zähle auf dem Bild ${result.count} Personen."
    }

    /** The figure as one display directive of the stage (`[[D2 zahl | Titel | Wert | Erklärung]]`). */
    fun stageDirective(result: PeopleCountResult, slot: String = "D2"): String {
        if (slot !in STAGE_SLOTS) return ""
        val value = when {
            result.atLeast -> "≥ ${result.count}"
            result.uncertain && result.count > 1 -> "≈ ${result.count}"
            else -> result.count.toString()
        }
        val note = if (result.uncertain) "geschätzt · nur gezählt, niemand erkannt" else "nur gezählt, niemand erkannt"
        return "[[$slot zahl | Personen im Bild | $value | $note]]"
    }

    /**
     * The marks for the picture as JSON: `{"count": 7, "estimate": false, "atLeast": false, "boxes": [[l, t, r, b], …]}`
     * with the rectangles in shares of the picture, four decimals. No scores, no order of persons that would mean
     * anything, nothing that could tell one person from another.
     */
    fun marks(result: PeopleCountResult): String {
        fun round(value: Double) = (value * 10_000).roundToInt() / 10_000.0
        val boxes = JSONArray()
        // Left to right, top to bottom – the order of the picture, not of the detector's confidence.
        result.boxes.sortedWith(compareBy<PersonBox> { it.left }.thenBy { it.top }).forEach { box ->
            boxes.put(JSONArray().put(round(box.left)).put(round(box.top)).put(round(box.right)).put(round(box.bottom)))
        }
        return JSONObject().put("count", result.count).put("estimate", result.uncertain).put("atLeast", result.atLeast)
            .put("boxes", boxes).toString()
    }

    private val STAGE_SLOTS = setOf("D1", "D2", "D3", "D4")
}
