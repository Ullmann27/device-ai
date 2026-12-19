package at.heinz.deviceai.navigation

import at.heinz.deviceai.worldview.GeoPoint
import at.heinz.deviceai.worldview.WorldText
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * A route prepared for the map once (off the UI thread): a fine line (3 m tolerance) for the next kilometres and a
 * coarse one for the rest, both simplified with Douglas-Peucker. [ahead] then costs only a binary search per second.
 */
internal class RouteLayer(val track: RouteTrack) {
    private val fineIndex: IntArray = simplify(track.points, FINE_TOLERANCE_METERS)
    private val coarseIndex: IntArray = run {
        var tolerance = 5.0
        var kept = simplify(track.points, tolerance)
        var rounds = 0
        while (kept.size > COARSE_MAX && rounds < 24) {
            tolerance *= 2
            kept = simplify(track.points, tolerance)
            rounds++
        }
        kept
    }

    /** At most [max] points from [position] to the destination: fine near the car, coarse further on. */
    fun ahead(along: Double, position: GeoPoint, max: Int = NavPanel.MAX_ROUTE_POINTS): List<GeoPoint> {
        val result = ArrayList<GeoPoint>(minOf(max, NEAR_MAX + COARSE_MAX + 1))
        result.add(position)
        val nearEnd = along + NEAR_METERS
        var lastAlong = along
        var i = firstAfter(fineIndex, along)
        while (i < fineIndex.size && result.size < NEAR_MAX + 1) {
            val at = track.cumulative[fineIndex[i]]
            if (at > nearEnd) break
            result.add(track.points[fineIndex[i]])
            lastAlong = at
            i++
        }
        var j = firstAfter(coarseIndex, lastAlong)
        while (j < coarseIndex.size && result.size < max) {
            result.add(track.points[coarseIndex[j]])
            j++
        }
        if (result.last() != track.points.last() && result.size < max) result.add(track.points.last())
        return result.take(max)
    }

    /** The whole route in at most [max] points (for alternatives and the preview). */
    fun overview(max: Int): List<GeoPoint> {
        if (coarseIndex.size <= max) return coarseIndex.map { track.points[it] }
        val step = coarseIndex.size.toDouble() / (max - 1)
        val picked = (0 until max - 1).map { track.points[coarseIndex[(it * step).toInt()]] }
        return picked + track.points.last()
    }

    private fun firstAfter(indices: IntArray, along: Double): Int {
        var low = 0
        var high = indices.size
        while (low < high) {
            val mid = (low + high) / 2
            if (track.cumulative[indices[mid]] <= along) low = mid + 1 else high = mid
        }
        return low
    }

    companion object {
        const val FINE_TOLERANCE_METERS = 3.0
        const val NEAR_METERS = 3_000.0
        const val NEAR_MAX = 150
        const val COARSE_MAX = 248

        /** Douglas-Peucker without recursion; returns the kept indices in order (first and last always). */
        fun simplify(points: List<GeoPoint>, tolerance: Double): IntArray {
            val n = points.size
            if (n <= 2) return IntArray(n) { it }
            val keep = BooleanArray(n)
            keep[0] = true
            keep[n - 1] = true
            val stack = ArrayDeque<Long>()
            stack.addLast(pack(0, n - 1))
            while (stack.isNotEmpty()) {
                val span = stack.removeLast()
                val a = (span shr 32).toInt()
                val b = (span and 0xffffffffL).toInt()
                if (b - a < 2) continue
                var farthest = -1
                var distance = -1.0
                for (i in a + 1 until b) {
                    val d = crossDistance(points[i], points[a], points[b])
                    if (d > distance) { distance = d; farthest = i }
                }
                if (farthest > 0 && distance > tolerance) {
                    keep[farthest] = true
                    stack.addLast(pack(a, farthest))
                    stack.addLast(pack(farthest, b))
                }
            }
            return keep.indices.filter { keep[it] }.toIntArray()
        }

        private fun pack(a: Int, b: Int): Long = (a.toLong() shl 32) or (b.toLong() and 0xffffffffL)

        /** Metres from [p] to the segment [a]–[b] (local flat projection; enough for a route display). */
        fun crossDistance(p: GeoPoint, a: GeoPoint, b: GeoPoint): Double {
            val kx = RouteTrack.METRES_PER_DEGREE * cos(Math.toRadians(a.latitude))
            val ky = RouteTrack.METRES_PER_DEGREE
            val bx = (b.longitude - a.longitude) * kx
            val by = (b.latitude - a.latitude) * ky
            val px = (p.longitude - a.longitude) * kx
            val py = (p.latitude - a.latitude) * ky
            val len2 = bx * bx + by * by
            if (len2 <= 0) return sqrt(px * px + py * py)
            val t = ((px * bx + py * by) / len2).coerceIn(0.0, 1.0)
            val dx = px - t * bx
            val dy = py - t * by
            return sqrt(dx * dx + dy * dy)
        }
    }
}

/** An alternative as the map shows it. */
internal data class PanelAlternative(val layer: RouteLayer, val label: String, val deltaMinutes: Int)

/**
 * The stage's navigation display (kind "navigation" of holo-deck.js) and its map part for the area navigation-bild:
 * `map{position, bearing, accuracyMeters, route, alternatives, zoom, pitch}`, the drive's `camera` wish and, in the
 * internet mode "Fragen", `mapGrant` with `mapGrantRevision` (see [drive]). Pure.
 */
internal object NavPanel {
    const val MAX_ROUTE_POINTS = 400
    const val MAX_ALTERNATIVE_POINTS = 120
    /** Lanes are shown for the next maneuver only when it is this close. */
    const val LANES_WITHIN_METERS = 2_000.0

    fun entry(destination: String?, status: String? = null): JSONObject = JSONObject()
        .put("kind", "navigation").put("phase", "eingabe").put("mode", "auto")
        .also { panel ->
            destination?.let { panel.put("destination", WorldText.plain(it, 60)) }
            status?.let { panel.put("status", WorldText.plain(it, 60)) }
        }

    /**
     * The route before the drive ("Wie komme ich nach …?"): entry phase with the whole route on the map. [mapGrant] as
     * in [drive]: the owner's yes to this route in the mode "Fragen" covers the preview's live map too.
     */
    fun preview(layer: RouteLayer, destination: String, position: GeoPoint, accuracy: Double,
                alternatives: List<PanelAlternative>, mapGrant: Long? = null): JSONObject = entry(destination)
        .put("map", JSONObject()
            .put("position", pair(position))
            .put("bearing", 0)
            .put("accuracyMeters", accuracy.roundToInt())
            .put("route", pairs(layer.overview(MAX_ROUTE_POINTS)))
            .put("alternatives", alternativesJson(alternatives))
            .put("zoom", 11)
            .put("pitch", 0)
            .put("attribution", ValhallaRoutes.CREDIT))
        .also { grant(it, mapGrant) }

    /**
     * The display of the drive. [camera]: the owner asked for the camera view – the page shows the rear camera's
     * picture with the route's arrows where the stage allows it, otherwise the map. [mapGrant]: in the internet mode
     * "Fragen" the owner's yes to this route also named the live map of this drive (OpenFreeMap); the number is the
     * internet mode's revision it was given at (InternetConsentPolicy.modeRevision). AgentActivity hands it to the map
     * channel, which drops it when the drive ends or the mode is switched. Not sent in the other modes.
     */
    fun drive(route: PlannedRoute, layer: RouteLayer, view: GuidanceView, destination: String, eta: String?,
              alternatives: List<PanelAlternative>, traffic: JSONObject?, status: String?,
              camera: Boolean = false, mapGrant: Long? = null): JSONObject {
        val step = route.steps.getOrNull(view.nextStep)
        val arrived = view.phase == GuidancePhase.ARRIVED
        val panel = JSONObject()
            .put("kind", "navigation")
            .put("phase", "fahrt")
            .put("mode", "auto")
            .put("maneuver", if (arrived || step == null) Turn.ARRIVE.stage else step.turn.stage)
            .put("distanceMeters", if (arrived) 0 else view.toNextStepMeters.roundToInt())
            .put("destination", WorldText.plain(destination, 60))
            .put("remainingMeters", view.remainingMeters.roundToInt())
            .put("remainingMinutes", (view.remainingSeconds / 60).roundToInt())
        val street = status ?: if (arrived) "Ziel erreicht" else step?.street ?: step?.toward
            ?: if (step?.turn == Turn.ARRIVE) destination else null
        street?.let { panel.put("street", WorldText.plain(it, 60)) }
        eta?.let { panel.put("eta", it) }
        view.fix.speedKmh?.let { panel.put("speedKmh", it.roundToInt()) }
        status?.let { panel.put("status", WorldText.plain(it, 60)) }
        val lanes = JSONArray()
        if (step != null && !arrived && view.toNextStepMeters <= LANES_WITHIN_METERS) {
            LaneWords.stage(step.lanes).take(6).forEach { (active, dir) ->
                lanes.put(JSONObject().put("active", active).put("dir", dir))
            }
        }
        panel.put("lanes", lanes)
        traffic?.let { panel.put("traffic", it) }
        panel.put("camera", camera)
        grant(panel, mapGrant)
        val speed = view.fix.speedKmh
        panel.put("map", JSONObject()
            .put("position", pair(view.shown))
            .put("bearing", view.bearing.roundToInt() % 360)
            .put("accuracyMeters", view.fix.accuracyMeters.roundToInt())
            .put("route", pairs(if (arrived) listOf(view.shown) else layer.ahead(view.along, view.shown)))
            .put("alternatives", alternativesJson(alternatives))
            .put("zoom", zoom(speed))
            .put("pitch", if (speed != null && speed >= 5) 55 else 35)
            .put("attribution", ValhallaRoutes.CREDIT))
        return panel
    }

    /** Closer at walking pace, wider on the motorway. */
    fun zoom(speedKmh: Double?): Int = when {
        speedKmh == null || speedKmh < 35 -> 17
        speedKmh < 70 -> 16
        speedKmh < 100 -> 15
        else -> 14
    }

    private fun alternativesJson(alternatives: List<PanelAlternative>): JSONArray = JSONArray().also { array ->
        alternatives.take(3).forEach { alternative ->
            array.put(JSONObject().put("route", pairs(alternative.layer.overview(MAX_ALTERNATIVE_POINTS)))
                .put("label", WorldText.plain(alternative.label, 40)).put("deltaMinutes", alternative.deltaMinutes))
        }
    }

    /** The live map's grant of the mode "Fragen": the flag the page and the stage read, and the mode it was given in. */
    private fun grant(panel: JSONObject, revision: Long?) {
        if (revision != null) panel.put("mapGrant", true).put("mapGrantRevision", revision)
    }

    private fun pair(point: GeoPoint): JSONArray = JSONArray().put(round(point.latitude)).put(round(point.longitude))

    private fun pairs(points: List<GeoPoint>): JSONArray = JSONArray().also { array -> points.forEach { array.put(pair(it)) } }

    private fun round(value: Double): Double = Math.round(value * 1e5) / 1e5

    /** Minutes the alternative takes more (positive) or less (negative) than the main route. */
    fun deltaMinutes(main: PlannedRoute, other: PlannedRoute): Int = ((other.seconds - main.seconds) / 60).roundToInt()

    /** true when two routes are worth showing as different (not the same road with rounding noise). */
    fun differs(main: PlannedRoute, other: PlannedRoute): Boolean =
        abs(other.lengthMeters - main.lengthMeters) > main.lengthMeters * 0.02 + 200 || abs(other.seconds - main.seconds) >= 60
}

/** At most one display per second, and only a changed one. */
internal class PanelPacer(private val minIntervalMillis: Long = 1_000) {
    private var lastText: String? = null
    private var lastAt: Long? = null

    /** -1: unchanged, nothing to send; 0: send now; otherwise wait that many milliseconds. */
    fun check(text: String, now: Long): Long {
        if (text == lastText) return -1
        val last = lastAt ?: return 0
        val wait = last + minIntervalMillis - now
        return if (wait <= 0) 0 else wait
    }

    fun sent(text: String?, now: Long) {
        lastText = text
        lastAt = now
    }
}
