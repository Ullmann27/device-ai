package at.heinz.deviceai.navigation

import at.heinz.deviceai.worldview.GeoPoint
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/** One position of the device. [atMillis] is monotonic (elapsedRealtime of the fix). */
internal data class NavFix(
    val point: GeoPoint,
    val accuracyMeters: Double,
    val speedMps: Double?,
    val bearing: Double?,
    val atMillis: Long
) {
    val speedKmh: Double? get() = speedMps?.takeIf { it.isFinite() && it >= 0 }?.times(3.6)
}

/** Distances along a route's shape and snapping a position onto it. Pure; built once per route. */
internal class RouteTrack(val points: List<GeoPoint>) {
    init { require(points.size >= 2) { "a track needs two points" } }

    /** Metres from the start to each shape point. */
    val cumulative: DoubleArray = DoubleArray(points.size).also { along ->
        for (i in 1 until points.size) along[i] = along[i - 1] + points[i - 1].distanceTo(points[i])
    }
    val length: Double get() = cumulative[cumulative.size - 1]

    data class Snap(val segment: Int, val along: Double, val offset: Double, val point: GeoPoint)

    /** The segment that holds [along]. */
    fun segmentAt(along: Double): Int {
        if (along <= 0) return 0
        var low = 0
        var high = points.size - 1
        while (low < high) {
            val mid = (low + high + 1) / 2
            if (cumulative[mid] <= along) low = mid else high = mid - 1
        }
        return low.coerceIn(0, points.size - 2)
    }

    /** The point [along] metres from the start. */
    fun pointAt(along: Double): GeoPoint {
        val clamped = along.coerceIn(0.0, length)
        val i = segmentAt(clamped)
        val span = cumulative[i + 1] - cumulative[i]
        val t = if (span <= 0) 0.0 else ((clamped - cumulative[i]) / span).coerceIn(0.0, 1.0)
        val a = points[i]
        val b = points[i + 1]
        return GeoPoint(a.latitude + (b.latitude - a.latitude) * t, a.longitude + (b.longitude - a.longitude) * t)
    }

    /** The direction of travel at [along], degrees clockwise from north. */
    fun bearingAt(along: Double): Double {
        var i = segmentAt(along.coerceIn(0.0, length))
        while (i < points.size - 2 && points[i].distanceTo(points[i + 1]) < 0.5) i++
        return bearing(points[i], points[i + 1])
    }

    /** The closest point of the segments between [fromAlong] and [toAlong]. */
    fun snap(point: GeoPoint, fromAlong: Double = 0.0, toAlong: Double = length): Snap {
        val first = segmentAt(fromAlong)
        val last = segmentAt(toAlong)
        var best: Snap? = null
        for (i in first..last) {
            val snap = project(point, i)
            if (best == null || snap.offset < best.offset) best = snap
        }
        return best ?: project(point, first)
    }

    /** The points from [fromAlong] to the end, starting with the point at [fromAlong]. */
    fun remainder(fromAlong: Double): List<GeoPoint> {
        val i = segmentAt(fromAlong)
        val rest = ArrayList<GeoPoint>(points.size - i)
        rest.add(pointAt(fromAlong))
        for (j in i + 1 until points.size) rest.add(points[j])
        return rest
    }

    private fun project(point: GeoPoint, i: Int): Snap {
        val a = points[i]
        val b = points[i + 1]
        val kx = METRES_PER_DEGREE * cos(Math.toRadians(point.latitude))
        val ax = (a.longitude - point.longitude) * kx
        val ay = (a.latitude - point.latitude) * METRES_PER_DEGREE
        val dx = (b.longitude - point.longitude) * kx - ax
        val dy = (b.latitude - point.latitude) * METRES_PER_DEGREE - ay
        val len2 = dx * dx + dy * dy
        val t = if (len2 <= 0) 0.0 else (-(ax * dx + ay * dy) / len2).coerceIn(0.0, 1.0)
        val px = ax + t * dx
        val py = ay + t * dy
        val along = cumulative[i] + t * (cumulative[i + 1] - cumulative[i])
        val snapped = GeoPoint(a.latitude + (b.latitude - a.latitude) * t, a.longitude + (b.longitude - a.longitude) * t)
        return Snap(i, along, sqrt(px * px + py * py), snapped)
    }

    companion object {
        const val METRES_PER_DEGREE = Math.PI / 180 * GeoPoint.EARTH_RADIUS_METRES

        fun bearing(from: GeoPoint, to: GeoPoint): Double {
            val kx = cos(Math.toRadians((from.latitude + to.latitude) / 2))
            val east = (to.longitude - from.longitude) * kx
            val north = to.latitude - from.latitude
            return (Math.toDegrees(atan2(east, north)) + 360) % 360
        }

        /** The smaller angle between two bearings, 0..180. */
        fun angle(a: Double, b: Double): Double {
            val d = abs(((a - b) % 360 + 360) % 360)
            return if (d > 180) 360 - d else d
        }
    }
}

internal enum class GuidancePhase { STARTING, ON_ROUTE, OFF_ROUTE, ARRIVED }

/** What the guidance knows after one position. */
internal data class GuidanceView(
    val phase: GuidancePhase,
    val fix: NavFix,
    /** The position on the route (the fix itself while off the route). */
    val shown: GeoPoint,
    val along: Double,
    val offsetMeters: Double,
    val remainingMeters: Double,
    val remainingSeconds: Double,
    /** Index into [PlannedRoute.steps] of the next maneuver. */
    val nextStep: Int,
    val toNextStepMeters: Double,
    val bearing: Double
) {
    val speedMps: Double? get() = fix.speedMps
}

/** Limits of the guidance. Values are the lane's choice, written down so tests and log name them. */
internal data class GuidanceConfig(
    val minOffRouteMeters: Double = 40.0,
    /** Before the first match with the route (a car park beside the road) the margin is wider. */
    val startOffRouteMeters: Double = 150.0,
    val offRouteFixes: Int = 3,
    val offRouteMillis: Long = 4_000,
    /** A fix less accurate than this neither proves nor disproves leaving the route. */
    val weakAccuracyMeters: Double = 80.0,
    val arriveMeters: Double = 30.0,
    val lookBehindMeters: Double = 150.0,
    val lookAheadMeters: Double = 2_500.0,
    /** Heading against the route at this speed or more counts as wrong way. */
    val wrongWaySpeedMps: Double = 4.0
)

/**
 * Following one route: snap each position to the route (in a window around the last progress, so a parallel road
 * or a loop does not make it jump), the next maneuver, distances and the remaining time by the route's own times,
 * leaving the route (several clear positions off it or against it) and arrival. Pure – no clock, no Android.
 */
internal class Guidance(val route: PlannedRoute, private val config: GuidanceConfig = GuidanceConfig(),
                         val track: RouteTrack = RouteTrack(route.shape)) {
    private val stepStart = DoubleArray(route.steps.size) { track.cumulative[route.steps[it].begin.coerceIn(0, route.shape.size - 1)] }
    private var along = 0.0
    private var locked = false
    private var offCount = 0
    private var offSince: Long? = null
    private var arrived = false

    fun update(fix: NavFix): GuidanceView {
        val speed = fix.speedMps?.takeIf { it.isFinite() && it >= 0 } ?: 0.0
        val weak = fix.accuracyMeters > config.weakAccuracyMeters
        val base = baseLimit(fix)
        // Before the first match (a car park beside the road) a wider margin keeps the start from counting as a deviation.
        val limit = if (locked) base else max(base, config.startOffRouteMeters)
        var snap = if (locked) track.snap(fix.point, along - config.lookBehindMeters,
            along + max(config.lookAheadMeters, speed * 60)) else track.snap(fix.point)
        if (locked && snap.offset > base) {
            val anywhere = track.snap(fix.point)
            if (anywhere.offset <= base) snap = anywhere
        }
        val onRoad = snap.offset <= base
        val near = snap.offset <= limit
        val heading = fix.bearing?.takeIf { it.isFinite() && speed >= config.wrongWaySpeedMps }
        val wrongWay = onRoad && heading != null && RouteTrack.angle(heading, track.bearingAt(snap.along)) > 120
        if (!weak) {
            if (!near || wrongWay) {
                offCount++
                if (offSince == null) offSince = fix.atMillis
            } else {
                offCount = 0
                offSince = null
            }
        }
        if (onRoad && !wrongWay) {
            along = snap.along
            locked = true
        }
        val off = offCount >= config.offRouteFixes && fix.atMillis - (offSince ?: fix.atMillis) >= config.offRouteMillis
        val remaining = max(0.0, track.length - along)
        val atEnd = fix.point.distanceTo(route.destination) <= config.arriveMeters ||
            (locked && onRoad && remaining <= max(config.arriveMeters, min(fix.accuracyMeters, 50.0)))
        if (atEnd) arrived = true
        val phase = when {
            arrived -> GuidancePhase.ARRIVED
            off -> GuidancePhase.OFF_ROUTE
            !locked -> GuidancePhase.STARTING
            else -> GuidancePhase.ON_ROUTE
        }
        val next = nextStep(along)
        val moving = fix.bearing?.takeIf { it.isFinite() && speed >= 2.0 }
        val bearing = moving ?: track.bearingAt(along)
        return GuidanceView(
            phase = phase,
            fix = fix,
            shown = if (phase == GuidancePhase.OFF_ROUTE || !locked) fix.point else track.pointAt(along),
            along = along,
            offsetMeters = snap.offset,
            remainingMeters = if (arrived) 0.0 else remaining,
            remainingSeconds = if (arrived) 0.0 else secondsLeft(along),
            nextStep = next,
            toNextStepMeters = max(0.0, stepStart[next] - along),
            bearing = bearing)
    }

    /** The first maneuver after [at]; the last one (the destination) when none is left. */
    fun nextStep(at: Double): Int {
        for (i in 1 until route.steps.size) if (stepStart[i] > at + 1.0) return i
        return route.steps.size - 1
    }

    /** Seconds left from [at] by the route service's maneuver times (no live traffic). */
    fun secondsLeft(at: Double): Double {
        var current = 0
        for (i in route.steps.indices) if (stepStart[i] <= at) current = i
        val start = stepStart[current]
        val end = if (current + 1 < stepStart.size) stepStart[current + 1] else track.length
        val span = end - start
        val share = if (span <= 0) 0.0 else ((end - at) / span).coerceIn(0.0, 1.0)
        var seconds = route.steps[current].seconds * share
        for (i in current + 1 until route.steps.size) seconds += route.steps[i].seconds
        return max(0.0, seconds)
    }

    /** How far from the route a position may be and still be on it: 40 m, or more for a less accurate fix. */
    private fun baseLimit(fix: NavFix): Double {
        val byAccuracy = min(fix.accuracyMeters.takeIf { it.isFinite() && it >= 0 } ?: 50.0, 100.0) * 1.5 + 10
        return max(config.minOffRouteMeters, byAccuracy)
    }
}

/**
 * When a new route may be asked for: not more often than [minIntervalMillis], a pause after a failure, and at most
 * [maxPerWindow] in [windowMillis] (the route server allows one request per second for everyone; a car that keeps
 * leaving the route must not hammer it).
 */
internal class RerouteGate(
    private val minIntervalMillis: Long = 20_000,
    private val failurePauseMillis: Long = 30_000,
    private val maxPerWindow: Int = 6,
    private val windowMillis: Long = 600_000
) {
    private val started = ArrayDeque<Long>()
    private var lastStart: Long? = null
    private var blockedUntil = Long.MIN_VALUE
    var running = false
        private set

    /** [ownerAsked]: the owner (or a traffic closure) wants another route now – only a running request or twice the window cap stops that. */
    fun mayStart(now: Long, ownerAsked: Boolean = false): Boolean {
        if (running) return false
        while (started.isNotEmpty() && now - started.first() > windowMillis) started.removeFirst()
        if (ownerAsked) return started.size < maxPerWindow * 2
        if (now < blockedUntil) return false
        if (started.size >= maxPerWindow) return false
        val last = lastStart
        return last == null || now - last >= minIntervalMillis
    }

    fun start(now: Long) {
        running = true
        lastStart = now
        started.addLast(now)
    }

    fun finish(now: Long, succeeded: Boolean) {
        running = false
        if (!succeeded) blockedUntil = now + failurePauseMillis
    }
}
