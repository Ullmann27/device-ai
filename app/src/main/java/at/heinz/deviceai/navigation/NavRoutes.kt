package at.heinz.deviceai.navigation

import at.heinz.deviceai.worldview.GeoPoint
import at.heinz.deviceai.worldview.MapEndpoint
import at.heinz.deviceai.worldview.WorldText
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.net.URLEncoder
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToLong

/** The turn of a maneuver as the stage draws it (holo-deck.js `MAN`). */
internal enum class Turn(val stage: String) {
    STRAIGHT("geradeaus"), LEFT("links"), RIGHT("rechts"), SLIGHT_LEFT("leicht-links"), SLIGHT_RIGHT("leicht-rechts"),
    SHARP_LEFT("scharf-links"), SHARP_RIGHT("scharf-rechts"), UTURN("wenden"), ARRIVE("ziel");

    companion object {
        /**
         * The turn of a Valhalla maneuver `type` (API reference, "maneuver types", read 18.12.2026). A roundabout has
         * no side of its own; it is read from the bearings before and after.
         */
        fun of(type: Int, bearingBefore: Int? = null, bearingAfter: Int? = null): Turn = when (type) {
            2, 10 -> RIGHT
            3, 15 -> LEFT
            9, 18, 20, 23, 37 -> SLIGHT_RIGHT
            16, 19, 21, 24, 38 -> SLIGHT_LEFT
            11 -> SHARP_RIGHT
            14 -> SHARP_LEFT
            12, 13 -> UTURN
            4, 5, 6 -> ARRIVE
            26, 27 -> if (bearingBefore != null && bearingAfter != null) byBearing(bearingBefore, bearingAfter) else STRAIGHT
            else -> STRAIGHT
        }

        fun byBearing(before: Int, after: Int): Turn {
            val delta = ((after - before) % 360 + 540) % 360 - 180
            val size = abs(delta)
            return when {
                size < 20 -> STRAIGHT
                size < 60 -> if (delta > 0) SLIGHT_RIGHT else SLIGHT_LEFT
                size < 135 -> if (delta > 0) RIGHT else LEFT
                size < 170 -> if (delta > 0) SHARP_RIGHT else SHARP_LEFT
                else -> UTURN
            }
        }
    }
}

/**
 * One lane of a maneuver as Valhalla gives it with `turn_lanes` (from OpenStreetMap's turn:lanes, left to right):
 * bitmasks of the possible ([directions]), the usable ([valid]) and the best ([active]) directions.
 */
internal data class LaneHint(val directions: Int, val valid: Int, val active: Int) {
    /** The word the stage shows for this lane's direction. */
    val word: String get() = wordOf(if (active != 0) active else if (valid != 0) valid else directions)

    companion object {
        const val NONE = 1
        const val THROUGH = 2
        const val SHARP_LEFT = 4
        const val LEFT = 8
        const val SLIGHT_LEFT = 16
        const val SLIGHT_RIGHT = 32
        const val RIGHT = 64
        const val SHARP_RIGHT = 128
        const val REVERSE = 256
        const val MERGE_TO_LEFT = 512
        const val MERGE_TO_RIGHT = 1024

        fun wordOf(mask: Int): String = when {
            mask and THROUGH != 0 -> "geradeaus"
            mask and LEFT != 0 -> "links"
            mask and RIGHT != 0 -> "rechts"
            mask and SLIGHT_LEFT != 0 -> "leicht-links"
            mask and SLIGHT_RIGHT != 0 -> "leicht-rechts"
            mask and SHARP_LEFT != 0 -> "scharf-links"
            mask and SHARP_RIGHT != 0 -> "scharf-rechts"
            mask and REVERSE != 0 -> "wenden"
            mask and MERGE_TO_LEFT != 0 -> "leicht-links"
            mask and MERGE_TO_RIGHT != 0 -> "leicht-rechts"
            mask and NONE != 0 -> "geradeaus"
            else -> ""
        }
    }
}

/** One maneuver of a route. Shape indices are into [PlannedRoute.shape]. */
internal data class RouteStep(
    val type: Int,
    val turn: Turn,
    val instruction: String,
    /** Valhalla's `verbal_transition_alert_instruction` – for the announcement ahead. */
    val alert: String,
    /** Valhalla's `verbal_pre_transition_instruction` – for the announcement right before. */
    val pre: String,
    val street: String?,
    val toward: String?,
    val lengthMeters: Double,
    val seconds: Double,
    val begin: Int,
    val end: Int,
    val lanes: List<LaneHint>,
    val roundaboutExit: Int?
)

/** A route as the route service computed it. */
internal data class PlannedRoute(
    val shape: List<GeoPoint>,
    val steps: List<RouteStep>,
    val lengthMeters: Double,
    val seconds: Double,
    val toll: Boolean,
    val highway: Boolean,
    val ferry: Boolean,
    val wishes: RouteWishes,
    /** "schnellste Route", "kürzeste Strecke", "Alternative 1". */
    val label: String
) {
    val destination: GeoPoint get() = shape.last()
}

/** Why the route service gave no usable route. Each kind has one honest sentence in the lane. */
internal class RouteServiceException(val kind: Kind, message: String) : Exception(message) {
    enum class Kind { NO_ROUTE, TOO_LONG, UNREADABLE }
}

/** Encoded polylines (Google's algorithm, 6 decimals as Valhalla sends them). */
internal object Polyline6 {
    const val MAX_POINTS = 120_000

    fun decode(encoded: String, precision: Double = 1e6, maxPoints: Int = MAX_POINTS): List<GeoPoint> {
        val points = ArrayList<GeoPoint>(minOf(encoded.length / 4 + 1, maxPoints))
        var index = 0
        var lat = 0L
        var lon = 0L
        fun next(): Long {
            var result = 0L
            var shift = 0
            while (true) {
                if (index >= encoded.length || shift > 60) throw RouteServiceException(RouteServiceException.Kind.UNREADABLE,
                    "Routenform nicht lesbar")
                val b = encoded[index++].code - 63
                if (b < 0 || b > 63) throw RouteServiceException(RouteServiceException.Kind.UNREADABLE, "Routenform nicht lesbar")
                result = result or ((b and 0x1f).toLong() shl shift)
                shift += 5
                if (b < 0x20) break
            }
            return if (result and 1L != 0L) (result shr 1).inv() else result shr 1
        }
        while (index < encoded.length) {
            lat += next()
            lon += next()
            val point = GeoPoint.of(lat / precision, lon / precision)
                ?: throw RouteServiceException(RouteServiceException.Kind.UNREADABLE, "Routenpunkt außerhalb der Erde")
            points.add(point)
            if (points.size > maxPoints) throw RouteServiceException(RouteServiceException.Kind.TOO_LONG, "Route zu lang")
        }
        return points
    }

    fun encode(points: List<GeoPoint>, precision: Double = 1e6): String = buildString {
        var lastLat = 0L
        var lastLon = 0L
        fun put(value: Long) {
            var v = if (value < 0) (value shl 1).inv() else value shl 1
            while (v >= 0x20) {
                append(((0x20 or (v and 0x1f).toInt()) + 63).toChar())
                v = v shr 5
            }
            append((v.toInt() + 63).toChar())
        }
        for (point in points) {
            val lat = (point.latitude * precision).roundToLong()
            val lon = (point.longitude * precision).roundToLong()
            put(lat - lastLat)
            put(lon - lastLon)
            lastLat = lat
            lastLon = lon
        }
    }
}

/** Guards for service answers before org.json reads them. */
internal object NavJson {
    /**
     * The research transport hands over at most this many characters (ApprovedAreaReadRunner.policy). An answer
     * that long was cut, and a cut JSON is never read as a whole one.
     */
    const val TRANSPORT_LIMIT = 100_000
    /** Valhalla's answers nest about six levels; far more is no route answer (and org.json recurses per level). */
    const val MAX_DEPTH = 32

    fun depthWithin(text: String, max: Int = MAX_DEPTH): Boolean {
        var depth = 0
        var inString = false
        var escaped = false
        for (char in text) {
            if (inString) {
                when {
                    escaped -> escaped = false
                    char == '\\' -> escaped = true
                    char == '"' -> inString = false
                }
                continue
            }
            when (char) {
                '"' -> inString = true
                '{', '[' -> { depth++; if (depth > max) return false }
                '}', ']' -> depth--
            }
        }
        return true
    }

    fun obj(text: String): JSONObject {
        if (text.length >= TRANSPORT_LIMIT) throw RouteServiceException(RouteServiceException.Kind.TOO_LONG,
            "Antwort zu groß für eine Abfrage")
        if (!depthWithin(text)) throw RouteServiceException(RouteServiceException.Kind.UNREADABLE, "Antwort zu tief verschachtelt")
        return try { JSONObject(text) } catch (error: JSONException) {
            throw RouteServiceException(RouteServiceException.Kind.UNREADABLE, "Antwort nicht lesbar")
        }
    }

    fun array(text: String): JSONArray {
        if (text.length >= TRANSPORT_LIMIT) throw RouteServiceException(RouteServiceException.Kind.TOO_LONG,
            "Antwort zu groß für eine Abfrage")
        if (!depthWithin(text)) throw RouteServiceException(RouteServiceException.Kind.UNREADABLE, "Antwort zu tief verschachtelt")
        return try { JSONArray(text) } catch (error: JSONException) {
            throw RouteServiceException(RouteServiceException.Kind.UNREADABLE, "Antwort nicht lesbar")
        }
    }

    /** A string field, or null for a missing or JSON-null value (org.json's optString would give "null"). */
    fun text(obj: JSONObject?, key: String, max: Int): String? {
        if (obj == null || !obj.has(key) || obj.isNull(key)) return null
        val value = obj.opt(key)
        if (value !is String && value !is Number) return null
        return WorldText.field(value.toString(), max)
    }
}

/**
 * The route service: Valhalla's HTTP API (valhalla.github.io/valhalla/api/route/api-reference, read 18.12.2026).
 * Only request building and answer reading are here; the fetch goes through the owner's web grant. The public
 * FOSSGIS server's terms (fossgis.de/arbeitsgruppen/osm-server/nutzungsbedingungen, read 18.12.2026) allow it for
 * an app like this one with at most one request per second and the OpenStreetMap credit, and recommend not to
 * build the address into the app for good – the lane keeps it as a setting.
 */
internal object ValhallaRoutes {
    const val PUBLIC_ENDPOINT = "https://valhalla1.openstreetmap.de"
    const val CREDIT = "Route: FOSSGIS Valhalla · Daten © OpenStreetMap-Mitwirkende (ODbL)"
    const val MAX_EXCLUDED = 8
    const val MAX_LANES = 12
    const val MAX_STEPS = 2_000

    private fun location(point: GeoPoint, heading: Double? = null): JSONObject = JSONObject()
        .put("lat", round(point.latitude)).put("lon", round(point.longitude)).also { location ->
            if (heading != null && heading.isFinite()) {
                location.put("heading", ((heading % 360 + 360) % 360).roundToLong())
                location.put("heading_tolerance", 60)
            }
        }

    private fun round(value: Double): Double = Math.round(value * 1e5) / 1e5

    /** The JSON body of a route request (`/route?json=…`). */
    fun routeBody(from: GeoPoint, heading: Double?, to: GeoPoint, wishes: RouteWishes, alternates: Int,
                  exclude: List<GeoPoint> = emptyList(), withNarrative: Boolean = true): JSONObject {
        val auto = JSONObject()
        if (wishes.profile == RouteProfile.SHORTEST) auto.put("shortest", true)
        if (wishes.avoidHighways) auto.put("use_highways", 0.0)
        if (wishes.avoidTolls) auto.put("use_tolls", 0.0)
        if (wishes.avoidFerries) auto.put("use_ferry", 0.0)
        val body = JSONObject()
            .put("locations", JSONArray().put(location(from, heading)).put(location(to)))
            .put("costing", "auto")
            .put("costing_options", JSONObject().put("auto", auto))
            .put("turn_lanes", true)
            .put("directions_options", JSONObject().put("units", "kilometers").put("language", "de-DE")
                .also { if (!withNarrative) it.put("directions_type", "maneuvers") })
        if (alternates > 0) body.put("alternates", alternates.coerceAtMost(3))
        if (exclude.isNotEmpty()) {
            val excluded = JSONArray()
            exclude.take(MAX_EXCLUDED).forEach { excluded.put(location(it)) }
            body.put("exclude_locations", excluded)
        }
        return body
    }

    fun routeUrl(endpoint: MapEndpoint, body: JSONObject): String =
        endpoint.url.trimEnd('/') + "/route?json=" + URLEncoder.encode(body.toString(), "UTF-8")

    /** The body of a time matrix from one start to several targets (`/sources_to_targets`). */
    fun matrixBody(from: GeoPoint, targets: List<GeoPoint>): JSONObject = JSONObject()
        .put("sources", JSONArray().put(location(from)))
        .put("targets", JSONArray().also { array -> targets.forEach { array.put(location(it)) } })
        .put("costing", "auto")
        .put("units", "kilometers")

    fun matrixUrl(endpoint: MapEndpoint, body: JSONObject): String =
        endpoint.url.trimEnd('/') + "/sources_to_targets?json=" + URLEncoder.encode(body.toString(), "UTF-8")

    /** Driving seconds to each of [count] targets; null where the service found no way. */
    fun parseMatrix(text: String, count: Int): List<Double?> {
        val root = NavJson.obj(text)
        val rows = root.optJSONArray("sources_to_targets")?.optJSONArray(0)
            ?: throw RouteServiceException(RouteServiceException.Kind.UNREADABLE, "Zeitmatrix fehlt")
        val times = MutableList<Double?>(count) { null }
        for (i in 0 until minOf(rows.length(), 64)) {
            val cell = rows.optJSONObject(i) ?: continue
            val target = cell.optInt("to_index", i)
            if (target !in 0 until count || cell.isNull("time")) continue
            val seconds = cell.optDouble("time", Double.NaN)
            if (seconds.isFinite() && seconds >= 0) times[target] = seconds
        }
        return times
    }

    /**
     * The routes of an answer: the requested one first, then the service's alternates. A Valhalla error answer, a
     * cut or unreadable body or a route without shape throws – nothing is filled in.
     */
    fun parse(text: String, wishes: RouteWishes): List<PlannedRoute> {
        val root = NavJson.obj(text)
        if (root.has("error_code") || root.has("error")) {
            val code = root.optInt("error_code", 0)
            throw RouteServiceException(if (code in 440..449 || code == 171 || code == 170) RouteServiceException.Kind.NO_ROUTE
                else RouteServiceException.Kind.UNREADABLE, NavJson.text(root, "error", 120) ?: "Fehler des Routendienstes")
        }
        val main = trip(root.optJSONObject("trip")
            ?: throw RouteServiceException(RouteServiceException.Kind.UNREADABLE, "Keine Route in der Antwort"), wishes,
            wishes.label)
        val routes = mutableListOf(main)
        val alternates = root.optJSONArray("alternates")
        if (alternates != null) for (i in 0 until minOf(alternates.length(), 3)) {
            val trip = alternates.optJSONObject(i)?.optJSONObject("trip") ?: continue
            runCatching { trip(trip, wishes, "Alternative ${i + 1}") }.getOrNull()?.let(routes::add)
        }
        return routes
    }

    private fun trip(trip: JSONObject, wishes: RouteWishes, label: String): PlannedRoute {
        val legs = trip.optJSONArray("legs") ?: throw RouteServiceException(RouteServiceException.Kind.UNREADABLE, "Route ohne Abschnitte")
        val shape = ArrayList<GeoPoint>()
        val steps = ArrayList<RouteStep>()
        for (l in 0 until minOf(legs.length(), 10)) {
            val leg = legs.optJSONObject(l) ?: continue
            val encoded = leg.opt("shape") as? String ?: continue
            val legShape = Polyline6.decode(encoded)
            // Consecutive legs share their joining point.
            val offset = if (shape.isEmpty()) 0 else shape.size - 1
            if (shape.isEmpty()) shape.addAll(legShape) else shape.addAll(legShape.drop(1))
            val maneuvers = leg.optJSONArray("maneuvers") ?: continue
            for (m in 0 until maneuvers.length()) {
                if (steps.size >= MAX_STEPS) break
                val maneuver = maneuvers.optJSONObject(m) ?: continue
                step(maneuver, offset, shape.size)?.let(steps::add)
            }
        }
        if (shape.size < 2 || steps.isEmpty())
            throw RouteServiceException(RouteServiceException.Kind.UNREADABLE, "Route ohne Verlauf")
        val summary = trip.optJSONObject("summary")
        val length = summary?.optDouble("length", Double.NaN)?.takeIf { it.isFinite() && it >= 0 }?.times(1000)
            ?: steps.sumOf { it.lengthMeters }
        val seconds = summary?.optDouble("time", Double.NaN)?.takeIf { it.isFinite() && it >= 0 }
            ?: steps.sumOf { it.seconds }
        return PlannedRoute(shape, steps, length, seconds, summary?.optBoolean("has_toll") == true,
            summary?.optBoolean("has_highway") == true, summary?.optBoolean("has_ferry") == true, wishes, label)
    }

    private fun step(maneuver: JSONObject, offset: Int, shapeSize: Int): RouteStep? {
        val begin = maneuver.optInt("begin_shape_index", -1)
        val end = maneuver.optInt("end_shape_index", begin)
        if (begin < 0) return null
        val type = maneuver.optInt("type", 0)
        val before = if (maneuver.has("bearing_before")) maneuver.optInt("bearing_before") else null
        val after = if (maneuver.has("bearing_after")) maneuver.optInt("bearing_after") else null
        val lanes = ArrayList<LaneHint>()
        maneuver.optJSONArray("lanes")?.let { array ->
            for (i in 0 until minOf(array.length(), MAX_LANES)) {
                val lane = array.optJSONObject(i) ?: continue
                lanes.add(LaneHint(lane.optInt("directions", 0) and 0x7ff, lane.optInt("valid", 0) and 0x7ff,
                    lane.optInt("active", 0) and 0x7ff))
            }
        }
        val sign = maneuver.optJSONObject("sign")
        val toward = firstSign(sign, "exit_toward_elements") ?: firstSign(sign, "exit_branch_elements")
        val streets = firstOf(maneuver.optJSONArray("street_names")) ?: firstOf(maneuver.optJSONArray("begin_street_names"))
        val length = maneuver.optDouble("length", 0.0).takeIf { it.isFinite() && it >= 0 } ?: 0.0
        val time = maneuver.optDouble("time", 0.0).takeIf { it.isFinite() && it >= 0 } ?: 0.0
        return RouteStep(
            type = type,
            turn = Turn.of(type, before, after),
            instruction = NavJson.text(maneuver, "instruction", 200).orEmpty(),
            alert = NavJson.text(maneuver, "verbal_transition_alert_instruction", 200).orEmpty(),
            pre = NavJson.text(maneuver, "verbal_pre_transition_instruction", 200).orEmpty(),
            street = streets,
            toward = toward,
            lengthMeters = length * 1000,
            seconds = time,
            begin = (begin + offset).coerceIn(0, shapeSize - 1),
            end = (end + offset).coerceIn(0, shapeSize - 1),
            lanes = lanes,
            roundaboutExit = if (maneuver.has("roundabout_exit_count")) maneuver.optInt("roundabout_exit_count") else null)
    }

    private fun firstOf(array: JSONArray?): String? {
        if (array == null) return null
        for (i in 0 until minOf(array.length(), 4)) {
            val value = array.opt(i)
            if (value is String) WorldText.field(value, 60)?.let { return it }
        }
        return null
    }

    private fun firstSign(sign: JSONObject?, key: String): String? {
        val array = sign?.optJSONArray(key) ?: return null
        for (i in 0 until minOf(array.length(), 4)) NavJson.text(array.optJSONObject(i), "text", 60)?.let { return it }
        return null
    }

    /** "192 km, 2 h 14 min" style summary for the work log. */
    fun logLine(route: PlannedRoute): String = String.format(Locale.GERMAN, "%.1f km · %d min · %s",
        route.lengthMeters / 1000, Math.round(route.seconds / 60), route.label)
}
