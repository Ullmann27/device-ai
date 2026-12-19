package at.heinz.deviceai.navigation

import at.heinz.deviceai.worldview.WorldText
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.roundToLong

/** German wording of distances, durations and clock times for the spoken and shown lines. */
internal object NavWords {
    /** "300 Meter", "1,5 Kilometer", "192 Kilometer". */
    fun distance(meters: Double): String = when {
        meters < 95 -> "${max(10, (meters / 10).roundToInt() * 10)} Meter"
        meters < 950 -> "${(meters / 50).roundToInt() * 50} Meter"
        meters < 9_950 -> {
            val km = (meters / 100).roundToInt() / 10.0
            if (km == 1.0) "ein Kilometer" else String.format(Locale.GERMAN, if (km % 1.0 == 0.0) "%.0f Kilometer" else "%.1f Kilometer", km)
        }
        else -> "${(meters / 1000).roundToLong()} Kilometer"
    }

    /** "In 300 Metern", "In einem Kilometer", "In 1,5 Kilometern". */
    fun inDistance(meters: Double): String {
        val plain = distance(meters)
        return when {
            plain == "ein Kilometer" -> "In einem Kilometer"
            plain.endsWith("Meter") -> "In ${plain}n"
            else -> "In ${plain}n"
        }
    }

    /** "45 Minuten", "1 Stunde 5 Minuten", "2 Stunden", "unter einer Minute". */
    fun duration(seconds: Double): String {
        val minutes = (seconds / 60).roundToLong()
        if (minutes < 1) return "unter einer Minute"
        val hours = minutes / 60
        val rest = minutes % 60
        val h = when (hours) { 0L -> null; 1L -> "1 Stunde"; else -> "$hours Stunden" }
        val m = when (rest) { 0L -> null; 1L -> "1 Minute"; else -> "$rest Minuten" }
        return listOfNotNull(h, m).joinToString(" ")
    }

    /** "15:40" in the device's zone. */
    fun clock(wallMillis: Long, zone: TimeZone): String {
        val calendar = Calendar.getInstance(zone, Locale.GERMAN)
        calendar.timeInMillis = wallMillis
        return String.format(Locale.ROOT, "%02d:%02d", calendar.get(Calendar.HOUR_OF_DAY), calendar.get(Calendar.MINUTE))
    }

    private val lowerable = setOf("links", "rechts", "leicht", "scharf", "geradeaus", "wenden", "weiter", "weiterfahren",
        "halten", "bleiben", "nehmen", "fahren", "abbiegen", "einfahren", "verlassen", "auf", "in", "im", "am", "an",
        "bei", "beim", "der", "die", "das", "den", "dem", "durch", "über", "ueber", "richtung", "bitte", "nach", "zur",
        "zum", "folgen", "auffahren", "abfahren", "einordnen", "sie", "ihr", "ihre", "dann", "danach", "anschließend",
        "anschliessend", "kurz")

    /** "Links abbiegen." → "links abbiegen." – only a leading function word or verb, never a name. */
    fun lowerLead(text: String): String {
        val first = text.substringBefore(' ')
        return if (first.lowercase(Locale.GERMAN).trimEnd(',', '.') in lowerable)
            first.lowercase(Locale.GERMAN) + text.substring(first.length) else text
    }

    fun sentence(text: String): String {
        val plain = WorldText.plain(text, 220)
        return if (plain.isEmpty() || plain.last() in ".!?") plain else "$plain."
    }
}

/** Which lanes to use, from Valhalla's lane flags (left to right), as one short sentence. */
internal object LaneWords {
    private val count = mapOf(3 to "drei", 4 to "vier", 5 to "fünf", 6 to "sechs")
    private val order = mapOf(2 to "zweite", 3 to "dritte", 4 to "vierte", 5 to "fünfte", 6 to "sechste")

    /**
     * "Benutze die linke Spur." Null when all lanes do, none is marked, or the marked lanes are not side by side.
     * GPS cannot tell the lane the car is in, so this never says "wechsle".
     */
    fun advice(lanes: List<LaneHint>): String? {
        if (lanes.size < 2) return null
        val active = lanes.indices.filter { lanes[it].active != 0 }
        val good = active.ifEmpty { lanes.indices.filter { lanes[it].valid != 0 } }
        if (good.isEmpty() || good.size == lanes.size) return null
        val k = good.size
        val n = lanes.size
        if (good.last() - good.first() + 1 != k) return null
        val left = good.first() == 0
        val right = good.last() == n - 1
        return when {
            left && k == 1 -> "Benutze die linke Spur."
            left && k == 2 -> "Benutze die beiden linken Spuren."
            left -> "Benutze die ${count[k] ?: k.toString()} linken Spuren."
            right && k == 1 -> "Benutze die rechte Spur."
            right && k == 2 -> "Benutze die beiden rechten Spuren."
            right -> "Benutze die ${count[k] ?: k.toString()} rechten Spuren."
            k == 1 && n == 3 -> "Benutze die mittlere Spur."
            k == 1 -> "Benutze die ${order[good.first() + 1] ?: "${good.first() + 1}."} Spur von links."
            else -> "Benutze eine der mittleren Spuren."
        }
    }

    /** The lanes as the stage draws them: `[{active, dir}]`. */
    fun stage(lanes: List<LaneHint>): List<Pair<Boolean, String>> {
        val anyActive = lanes.any { it.active != 0 }
        return lanes.map { lane -> (if (anyActive) lane.active != 0 else lane.valid != 0) to lane.word }
    }
}

/**
 * The spoken announcements before each maneuver: an early one (2 km on a motorway, 1 km on a main road, 400 m in
 * town), a near one (about 12 seconds ahead, at least 150 m) and one right at the turn. Each is said once per
 * maneuver, a later stage replaces an earlier one that was not said yet, and every announcement has at most two
 * sentences (DriveMode.MAX_SPOKEN_SENTENCES). Words come from the route service's German instructions; only the
 * distance and the lane sentence are added here.
 */
internal class NavAnnouncer {
    private enum class Stage { PREPARE, APPROACH, NOW }

    private val said = HashMap<Int, Int>()
    private var departed = false
    private var arrivedSaid = false

    /** The last announcement, for "Wiederhole die Ansage". */
    var last: String? = null
        private set

    /** A new route: every maneuver may be announced again. */
    fun reset() {
        said.clear()
        departed = false
    }

    fun next(view: GuidanceView, route: PlannedRoute): String? {
        if (view.phase == GuidancePhase.ARRIVED) {
            if (arrivedSaid) return null
            arrivedSaid = true
            return remember("Du hast dein Ziel erreicht.")
        }
        if (view.phase != GuidancePhase.ON_ROUTE) return null
        val index = view.nextStep
        val step = route.steps.getOrNull(index) ?: return null
        val distance = view.toNextStepMeters
        val speed = view.speedMps?.takeIf { it.isFinite() && it > 0 } ?: 0.0
        val prepare = when { speed > 22 -> 2_000.0; speed > 14 -> 1_000.0; else -> 400.0 }
        val approach = max(150.0, speed * 12)
        val now = max(30.0, speed * 4)
        val stage = when {
            distance <= now -> Stage.NOW
            distance <= approach -> Stage.APPROACH
            distance <= prepare && distance > approach + 100 -> Stage.PREPARE
            else -> null
        }
        if (!departed) {
            departed = true
            if (stage == null && index >= 1) {
                val start = route.steps.first().pre.ifBlank { route.steps.first().instruction }
                if (start.isNotBlank()) return remember(NavWords.sentence(start))
            }
        }
        stage ?: return null
        if (step.turn == Turn.ARRIVE && stage == Stage.NOW) return null
        if ((said[index] ?: -1) >= stage.ordinal) return null
        said[index] = stage.ordinal
        return remember(words(step, stage, distance))
    }

    /** The next maneuver in words, for a question while driving. */
    fun describe(view: GuidanceView, route: PlannedRoute): String? {
        val step = route.steps.getOrNull(view.nextStep) ?: return null
        return words(step, Stage.APPROACH.takeIf { view.toNextStepMeters > 30 } ?: Stage.NOW, view.toNextStepMeters)
    }

    private fun remember(text: String): String = text.also { last = it }

    private fun words(step: RouteStep, stage: Stage, distance: Double): String {
        if (step.turn == Turn.ARRIVE) {
            val side = when (step.type) { 5 -> " Es liegt rechts."; 6 -> " Es liegt links."; else -> "" }
            return "${NavWords.inDistance(distance)} erreichst du dein Ziel.$side"
        }
        val action = when (stage) {
            Stage.NOW -> step.pre.ifBlank { step.alert }
            else -> step.alert.ifBlank { step.pre }
        }.ifBlank { step.instruction }.ifBlank { own(step) }
        val lead = if (stage == Stage.NOW) "Jetzt" else NavWords.inDistance(distance)
        val first = NavWords.sentence(lead + " " + NavWords.lowerLead(action.trimEnd('.', '!')))
        val lane = if (stage != Stage.NOW) LaneWords.advice(step.lanes) else null
        return listOfNotNull(first, lane).joinToString(" ")
    }

    private fun own(step: RouteStep): String = when (step.turn) {
        Turn.LEFT -> "links abbiegen"
        Turn.RIGHT -> "rechts abbiegen"
        Turn.SLIGHT_LEFT -> "leicht links halten"
        Turn.SLIGHT_RIGHT -> "leicht rechts halten"
        Turn.SHARP_LEFT -> "scharf links abbiegen"
        Turn.SHARP_RIGHT -> "scharf rechts abbiegen"
        Turn.UTURN -> "wenden"
        Turn.ARRIVE -> "Ziel erreichen"
        Turn.STRAIGHT -> "geradeaus weiterfahren"
    }
}
