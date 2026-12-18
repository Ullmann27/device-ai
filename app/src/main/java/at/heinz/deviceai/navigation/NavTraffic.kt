package at.heinz.deviceai.navigation

import at.heinz.deviceai.worldview.GeoPoint
import at.heinz.deviceai.worldview.WorldText
import org.json.JSONObject
import kotlin.math.roundToInt

/**
 * One traffic message as a source would deliver it: where (one or more points of the affected road), how much
 * time it costs, and whether the road is closed. [source] is the name shown on the stage ("ASFINAG").
 */
internal data class TrafficReport(
    val source: String,
    val text: String,
    val where: List<GeoPoint>,
    val delaySeconds: Int?,
    val closed: Boolean
)

internal enum class TrafficAction { REROUTE, WATCH, IGNORE }

internal data class TrafficVerdict(val action: TrafficAction, val reason: String, val aheadMeters: Double?)

/**
 * What a traffic message means for the running route: not on it or already behind → ignore; a closure ahead or a
 * delay of five minutes or more within reach → look for a way around (the affected points are excluded from the new
 * route); a smaller delay → watch. Pure.
 */
internal object TrafficJudge {
    /** A message point farther than this from the route is on another road. */
    const val CORRIDOR_METERS = 60.0
    const val REROUTE_DELAY_SECONDS = 300
    /** Beyond this a message is too far ahead to act on now; it may be over when the car gets there. */
    const val MAX_AHEAD_METERS = 150_000.0

    fun judge(report: TrafficReport, track: RouteTrack, along: Double): TrafficVerdict {
        val hits = report.where.map { track.snap(it) }.filter { it.offset <= CORRIDOR_METERS }
        if (hits.isEmpty()) return TrafficVerdict(TrafficAction.IGNORE, "nicht auf deiner Route", null)
        val ahead = hits.map { it.along - along }.filter { it > 0 }
        if (ahead.isEmpty()) return TrafficVerdict(TrafficAction.IGNORE, "bereits hinter dir", null)
        val distance = ahead.min()
        val where = NavWords.distance(distance) + " vor dir"
        if (distance > MAX_AHEAD_METERS) return TrafficVerdict(TrafficAction.WATCH, "noch $where, ich beobachte es", distance)
        if (report.closed) return TrafficVerdict(TrafficAction.REROUTE, "Sperre $where", distance)
        val delay = report.delaySeconds
        if (delay != null && delay >= REROUTE_DELAY_SECONDS)
            return TrafficVerdict(TrafficAction.REROUTE, "etwa ${minutes(delay)} Verzögerung $where", distance)
        return TrafficVerdict(TrafficAction.WATCH, if (delay != null && delay > 0)
            "etwa ${minutes(delay)} Verzögerung $where, ich beobachte es" else "$where, ich beobachte es", distance)
    }

    private fun minutes(seconds: Int): String {
        val n = maxOf(1, (seconds / 60.0).roundToInt())
        return if (n == 1) "eine Minute" else "$n Minuten"
    }

    /** The `traffic` record of the stage's navigation display; source is always named (the page would say Ö3). */
    fun panel(report: TrafficReport, verdict: TrafficVerdict, reroute: String? = null, savedMinutes: Int? = null): JSONObject =
        JSONObject().put("source", WorldText.plain(report.source, 16).ifEmpty { "Meldung" })
            .put("text", WorldText.plain(report.text + " – " + verdict.reason, 90))
            .also { record ->
                reroute?.let { record.put("reroute", WorldText.plain(it, 60)) }
                savedMinutes?.takeIf { it > 0 }?.let { record.put("saved", "spart $it min") }
            }
}

/**
 * The traffic sources as they stand (researched 18.12.2026). None is connected: this is said, nothing is invented.
 */
internal object TrafficSources {
    /** What the owner hears when he asks for traffic messages. */
    const val NOT_CONNECTED = "Live-Verkehrsmeldungen sind noch nicht angeschlossen: Ö3 hat keine offene Schnittstelle " +
        "und sendet seine Meldungen nur über TMC im UKW-Radio, und die offiziellen ASFINAG-Verkehrsdaten gibt es nur " +
        "nach Registrierung. Die Fahrzeiten der Route beruhen auf den Straßendaten von OpenStreetMap ohne aktuelle Verkehrslage."

    /** Where official data would come from, for the area page and the report. */
    val needed = listOf(
        "ASFINAG Verkehrsdaten (DATEX II, Meldungen und Baustellen): Registrierung und Nutzungsvertrag über das ASFINAG-Contentportal",
        "Mobilitätsdaten Österreich (nationaler Zugangspunkt, AustriaTech): Zugangsbedingungen je Datensatz prüfen",
        "Ö3-Verkehrsservice: keine offene Schnittstelle; TMC nur über einen UKW-Empfänger mit RDS")
}
