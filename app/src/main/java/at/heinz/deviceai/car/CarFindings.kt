package at.heinz.deviceai.car

/**
 * Where a finding comes from. A finding built from a constructed example says so in every heading and in its
 * first sentence; it is never worded as something read from a car.
 */
enum class CarOrigin { VEHICLE, CONSTRUCTED_EXAMPLE }

/** One of the three trouble-code lists and whether a control unit answered it at all. */
enum class FaultListState {
    /** At least one control unit answered; the codes (possibly none) are in the finding. */
    ANSWERED,
    /** No control unit answered. This does NOT mean "no trouble codes". */
    UNANSWERED,
}

/** A value of an enumerated identifier ("Diesel", "EOBD (Europa)") or, where the table was not read, its number. */
data class CarFact(val label: String, val text: String)

/**
 * Everything one read-out found. Only what a control unit said is in here; what was not answered or could not be
 * decoded is named in [notes] or in [faultLists], never filled in.
 */
data class CarFindings(
    val origin: CarOrigin,
    val profile: AdapterProfile,
    val monitors: Map<Int, MonitorStatus>,
    val faults: List<FaultCode>,
    val faultLists: Map<CarCommand.Faults.Kind, FaultListState>,
    val vin: Vin?,
    val readings: List<LiveReading>,
    val exhaust: List<ExhaustTemperature>,
    val facts: List<CarFact>,
    val namedOnly: List<String>,
    val notes: List<String>,
) {
    /** True when any control unit commands the malfunction indicator lamp on; null when none reported its status. */
    val lampOn: Boolean? get() = if (monitors.isEmpty()) null else monitors.values.any { it.lampOn }
}

/** The fixed order of a read-out. Nothing in it writes: every entry is a [CarCommand]. */
object CarSurvey {
    private const val MONITOR_STATUS = 0x01

    /**
     * [includeVin]: the vehicle identification number identifies the car and its keeper; it is only asked for when
     * the caller says so, there is no default.
     */
    fun plan(profile: AdapterProfile, includeVin: Boolean): List<CarCommand> {
        val supported = profile.supported
        val plan = ArrayList<CarCommand>()
        fun live(pid: Int) { if (pid in supported) CarCommand.LiveData.of(pid)?.let { plan += it } }
        live(MONITOR_STATUS)
        // The three lists are always asked: whether a vehicle has them is not part of the support bitmaps.
        plan += CarCommand.Faults.ALL
        if (includeVin) plan += CarCommand.VehicleInfo.VIN
        live(ObdEnumerations.OBD_STANDARD_PID)
        live(ObdEnumerations.FUEL_TYPE_PID)
        LivePid.entries.forEach { live(it.pid) }
        ObdExhaust.PIDS.forEach { live(it) }
        return plan
    }
}

/** Collects the replies of one read-out into a [CarFindings]. */
class CarFindingsBuilder(private val origin: CarOrigin, private val profile: AdapterProfile) {
    private val monitors = LinkedHashMap<Int, MonitorStatus>()
    private val faults = ArrayList<FaultCode>()
    private val faultLists = LinkedHashMap<CarCommand.Faults.Kind, FaultListState>()
    private var vin: Vin? = null
    private val readings = ArrayList<LiveReading>()
    private val exhaust = ArrayList<ExhaustTemperature>()
    private val facts = ArrayList<CarFact>()
    private val notes = ArrayList<String>()

    fun add(reply: CarReply): CarFindingsBuilder {
        val command = reply.command
        if (command is CarCommand.Adapter) return this
        val answers = reply.answers
        var undecoded = 0
        when (command) {
            is CarCommand.Faults -> {
                var answered = false
                for (answer in answers.positive) {
                    val codes = ObdFaults.decode(answer.values)
                    if (codes == null) { undecoded++; continue }
                    answered = true
                    codes.forEach { code -> FaultCode(code, answer.ecu, command.kind).takeIf { it !in faults }?.let { faults += it } }
                }
                faultLists[command.kind] = if (answered) FaultListState.ANSWERED else FaultListState.UNANSWERED
            }
            is CarCommand.VehicleInfo -> if (command == CarCommand.VehicleInfo.VIN) {
                for (answer in answers.positive) {
                    val decoded = ObdVin.decode(answer.values)
                    if (decoded == null) undecoded++ else if (vin == null) vin = decoded
                }
            }
            is CarCommand.LiveData -> for (answer in answers.positive) {
                val pid = command.pid
                val known = LivePid.of(pid)
                when {
                    pid == 0x01 -> ObdMonitors.decode(answer.values)?.let { monitors[answer.ecu] = it } ?: undecoded++
                    known != null -> known.decode(answer.values)?.let { readings += LiveReading(known, answer.ecu, it) } ?: undecoded++
                    pid in ObdExhaust.PIDS -> ObdExhaust.decode(pid, answer.values)?.let { exhaust += it } ?: undecoded++
                    pid == ObdEnumerations.OBD_STANDARD_PID || pid == ObdEnumerations.FUEL_TYPE_PID -> {
                        val value = answer.values.singleOrNull()
                        if (value == null) undecoded++ else facts += if (pid == ObdEnumerations.FUEL_TYPE_PID) {
                            CarFact("Kraftstoff", ObdEnumerations.fuelType(value) ?: "Kennzahl $value")
                        } else {
                            CarFact("OBD-Norm", ObdEnumerations.obdStandard(value) ?: "Kennzahl $value")
                        }
                    }
                    // Supported by the vehicle, but this app has no sourced rule for it: nothing is derived.
                    else -> Unit
                }
            }
            // A snapshot value is read with the rules of its current value in a later step; nothing is derived here.
            is CarCommand.FreezeFrame -> Unit
            is CarCommand.Adapter -> Unit
        }
        val label = command.label
        if (undecoded > 0) notes += "$label: $undecoded Antwort(en) hatten nicht die erwartete Form und wurden nicht ausgewertet."
        answers.negative.forEach { notes += "$label: Steuergerät ${ecuLabel(it.ecu)} lehnt ab (${ObdResponses.negativeMeaning(it.code)})." }
        answers.pending.forEach { notes += "$label: Steuergerät ${ecuLabel(it)} hat nur „Antwort steht noch aus“ gemeldet." }
        if (reply.flaws.isNotEmpty()) notes += "$label: ${reply.flaws.size} Zeile(n) der Antwort waren nicht lesbar."
        val damaged = reply.statuses - setOf(ElmStatus.OK, ElmStatus.NO_DATA, ElmStatus.SEARCHING)
        if (damaged.isNotEmpty()) notes += "$label: Der Stecker meldete " + damaged.joinToString(", ") { it.name.replace('_', ' ') } + "; die Antwort wurde verworfen."
        return this
    }

    fun build(): CarFindings {
        val supported = profile.supported
        return CarFindings(origin, profile, monitors.toMap(), faults.toList(), faultLists.toMap(), vin,
            readings.toList(), exhaust.toList(), facts.toList(),
            LivePid.NAMED_ONLY.filterKeys { it in supported }.values.toList(),
            (profile.notes + notes).take(MAX_NOTES))
    }

    private fun ecuLabel(ecu: Int): String = EcuMessage(ecu, emptyList()).ecuLabel

    companion object {
        const val MAX_NOTES = 24
    }
}

/**
 * Turns a finding into text in the language of the stage: two plain sentences and at most five display directives
 * (three displays, the adapter's display and the board). This file draws nothing and knows no class of the stage;
 * it keeps to the directive forms and limits of `ui/Command03HoloDeck.kt`: one directive per line, at most 600
 * characters between the slot word and the closing brackets, fields separated by "|", list entries by ";", table
 * cells by a comma and a space.
 *
 * Every text that did not originate in this file passes [plain], so nothing an adapter sends can open, close or
 * split a directive.
 */
object CarStageReport {
    /** The stage accepts 600 characters after the slot word; the rest is margin. */
    const val MAX_BODY = 590
    /** What the entries of one list, table or board may take together; heading and separators come on top. */
    const val MAX_DATA = 500
    const val TABLE_ROWS = 5
    const val LIST_LINES = 5
    const val BOARD_LINES = 8
    const val CELL = 26
    const val LINE = 120
    const val BOARD_LINE = 160

    const val EXAMPLE_SENTENCE = "Das Folgende ist ein nach der Norm gebautes Beispiel und nicht von deinem Auto gelesen."
    const val EXAMPLE_TITLE = "Beispiel: "
    const val EXAMPLE_HEAD = "Beispiel nach Norm gebaut – nicht vom Auto gelesen"

    /** What the table shows first when more values were read than it has rows. */
    private val HEADLINE = listOf(LivePid.COOLANT_TEMPERATURE, LivePid.ENGINE_SPEED, LivePid.VEHICLE_SPEED, LivePid.MODULE_VOLTAGE,
        LivePid.FUEL_LEVEL, LivePid.ENGINE_LOAD, LivePid.INTAKE_AIR_TEMPERATURE, LivePid.RAIL_PRESSURE)

    /**
     * The display directives of one finding, each a whole line ending in a line break, or "" when it has no data.
     * [overflow]: the sentence that counts what did not fit on the board, or null.
     */
    data class Displays(val lamp: String, val faults: String, val live: String, val adapter: String, val board: String,
                        val overflow: String?) {
        /** All of them in the order of [render]. */
        val all: String get() = lamp + faults + live + adapter + board + (overflow?.let { it + "\n" } ?: "")
    }

    /** [showFullVin]: only when the owner asked for the whole number; otherwise it is shown shortened. */
    fun render(findings: CarFindings, showFullVin: Boolean = false): String {
        val out = StringBuilder()
        if (findings.origin == CarOrigin.CONSTRUCTED_EXAMPLE) out.append(EXAMPLE_SENTENCE).append('\n')
        out.append(summary(findings)).append('\n')
        out.append(displays(findings, showFullVin).all)
        return out.toString().trimEnd()
    }

    /**
     * The displays of [render] one by one, for a caller that words its own sentences and puts each display in front
     * of the sentence it belongs to (the car lane): the stage shows a display when the voice reaches the text after it.
     */
    fun displays(findings: CarFindings, showFullVin: Boolean = false): Displays {
        val example = findings.origin == CarOrigin.CONSTRUCTED_EXAMPLE
        fun title(text: String) = (if (example) EXAMPLE_TITLE else "") + text

        val lampValue = when (findings.lampOn) { true -> "AN"; false -> "AUS"; null -> "unbekannt" }
        val counted = findings.monitors.values.sumOf { it.codeCount }
        val lampNote = if (findings.lampOn == null) "Kein Steuergerät hat seinen Status gemeldet"
            else "$counted Fehlercode(s) laut Steuergerät seit dem letzten Löschen"
        val lamp = directive("D1 zahl", title("Motorkontrollleuchte"), lampValue, lampNote)

        val faults = directive("D2 liste", title("Fehlercodes"), fit(faultLines(findings), LIST_LINES, LINE).joinToString("; "), null)

        val sorted = findings.readings.sortedBy { reading -> HEADLINE.indexOf(reading.pid).let { if (it < 0) HEADLINE.size + reading.pid.ordinal else it } }
        // One line per value: when several control units report the same value, the first one is shown.
        val readings = sorted.distinctBy { it.pid }
        val shown = readings.take(TABLE_ROWS)
        val live = if (shown.isEmpty()) "" else {
            val rows = listOf("Wert, Messung") + shown.map { cell(it.pid.label) + ", " + cell(it.text) }
            directive("D3 tabelle", title("Livewerte"), rows.joinToString("; "), null)
        }

        val adapter = directive("D4 liste", title("Stecker"), fit(adapterLines(findings.profile), LIST_LINES, LINE).joinToString("; "), null)

        val board = ArrayList<String>()
        board += "#" + (if (example) EXAMPLE_HEAD else "Vom Fahrzeug gelesen, nichts geschrieben")
        findings.vin?.let { board += "Fahrgestellnummer: " + (if (showFullVin) it.full else it.masked + " (gekürzt)") }
        if (findings.facts.isNotEmpty()) board += findings.facts.joinToString(" · ") { it.label + ": " + it.text }
        val open = findings.monitors.values.flatMap { it.open }.distinct()
        if (findings.monitors.isNotEmpty()) board += if (open.isEmpty()) "Prüfbereitschaft: alle vorhandenen Prüfungen abgeschlossen"
            else "Prüfbereitschaft offen: " + open.joinToString(", ")
        val further = readings.drop(TABLE_ROWS)
        further.chunked(3).take(2).forEach { group -> board += group.joinToString(" · ") { it.pid.label + " " + it.text } }
        if (further.size > 6) board += "${further.size - 6} weitere Livewerte gelesen, hier nicht gezeigt"
        if (sorted.size > readings.size) board += "${sorted.size - readings.size} Werte kamen zusätzlich von weiteren Steuergeräten und sind hier nicht gezeigt"
        findings.exhaust.takeIf { it.isNotEmpty() }?.let { list ->
            board += "Abgastemperatur: " + list.joinToString(" · ") { "Bank ${it.bank} Sensor ${it.sensor} " + CarNumbers.plain(it.celsius, 1) + " °C" }
        }
        if (findings.namedOnly.isNotEmpty()) board += "Vom Auto gemeldet, Auswertung fehlt (Formel nicht belegt): " + findings.namedOnly.joinToString(", ")
        if (findings.notes.isNotEmpty()) board += "${findings.notes.size} Hinweis(e) zur Auslesung, erster: " + findings.notes.first()
        val lines = fit(board, BOARD_LINES, BOARD_LINE)
        val tafel = directive("TAFEL", title("Befund Fahrzeugdaten"), lines.joinToString("; "), null)
        // Nothing is left out silently: what did not fit on the board is counted in a sentence of its own.
        val overflow = if (lines.size < board.size) "Auf die Tafel passten ${board.size - lines.size} Zeile(n) des Befunds nicht." else null
        return Displays(lamp, faults, live, adapter, tafel, overflow)
    }

    private fun summary(findings: CarFindings): String {
        val units = findings.profile.ecus.size
        val head = (if (units == 1) "Ein Steuergerät hat" else "$units Steuergeräte haben") + " über den OBD-Stecker geantwortet."
        val answered = findings.faultLists.filterValues { it == FaultListState.ANSWERED }.keys
        val codes = when {
            findings.faultLists.isEmpty() -> "Die Fehlerspeicher wurden nicht abgefragt."
            answered.isEmpty() -> "Keine der Fehlerlisten wurde beantwortet; das heißt nicht, dass keine Fehler gespeichert sind."
            findings.faults.isEmpty() -> "In den beantworteten Fehlerlisten steht kein Fehlercode."
            findings.faults.size == 1 -> "Es ist ein Fehlercode gemeldet: " + findings.faults.first().code + "."
            else -> "Es sind ${findings.faults.size} Fehlercodes gemeldet."
        }
        return "$head $codes"
    }

    private fun faultLines(findings: CarFindings): List<String> {
        val lines = ArrayList<String>()
        val shown = findings.faults.take(LIST_LINES - 1)
        shown.forEach { fault ->
            lines += fault.code + " " + fault.kind.word + " – " + (ObdFaults.family(fault.code) ?: "unbekannte Gruppe") +
                " (" + EcuMessage(fault.ecu, emptyList()).ecuLabel + ")"
        }
        if (findings.faults.size > shown.size) lines += "und ${findings.faults.size - shown.size} weitere Fehlercodes"
        val silent = findings.faultLists.filterValues { it == FaultListState.UNANSWERED }.keys.map { it.word }
        val answered = findings.faultLists.filterValues { it == FaultListState.ANSWERED }.keys.map { it.word }
        if (findings.faults.isEmpty() && answered.isNotEmpty()) lines += "Kein Fehlercode in: " + answered.joinToString(", ")
        if (silent.isNotEmpty()) lines += "Nicht beantwortet: " + silent.joinToString(", ") + " – das heißt nicht fehlerfrei"
        if (findings.faultLists.isEmpty()) lines += "Fehlerspeicher nicht abgefragt"
        return lines
    }

    private fun adapterLines(profile: AdapterProfile): List<String> {
        val identity = profile.identity
        val lines = ArrayList<String>()
        lines += when (identity.verdict) {
            AdapterVerdict.PLAUSIBLE -> "Meldet ELM327 v${identity.reported} – passt zu den Antworten, beweist kein Original"
            AdapterVerdict.LIMITED -> "Meldet ELM327 v${identity.reported} – versteht nicht alle Befehle"
            AdapterVerdict.FALSE_VERSION -> "Meldet ELM327 v${identity.reported} – diese Angabe stimmt nicht (Nachbau)"
        }
        identity.reasons.firstOrNull()?.let { lines += it }
        lines += "Bordspannung am Stecker: " + (profile.voltage?.let { CarNumbers.plain(it, 1) + " V" } ?: "nicht gemeldet")
        lines += "Verbindung: " + profile.protocolLabel
        lines += "Antwortende Steuergeräte: " + profile.ecus.joinToString(" ") { EcuMessage(it, emptyList()).ecuLabel }
        return lines
    }

    /** One directive line, or nothing when it would break the stage's length limit or carry no data. */
    private fun directive(slot: String, title: String, data: String, extra: String?): String {
        if (data.isBlank()) return ""
        val body = " | " + plain(title, 48) + " | " + data + (if (extra != null) " | " + plain(extra, 90) else "")
        // The slot word itself is counted by the stage as well ("D1 zahl": kind included).
        if (slot.length + body.length > MAX_BODY) return ""
        return "[[$slot$body]]\n"
    }

    /** At most [max] entries of at most [width] characters each, together within the directive's budget. */
    private fun fit(entries: List<String>, max: Int, width: Int): List<String> {
        val kept = ArrayList<String>()
        var used = 0
        for (entry in entries.take(max)) {
            val text = keepMark(entry, width)
            if (text.isEmpty()) continue
            if (used + text.length + 2 > MAX_DATA) break
            kept += text
            used += text.length + 2
        }
        return kept
    }

    /** A board line keeps its leading "#" (heading); everything else is cleaned. */
    private fun keepMark(entry: String, width: Int): String =
        if (entry.startsWith("#")) "#" + plain(entry.substring(1), width - 1) else plain(entry, width)

    /**
     * Text that is safe inside a directive: no brackets, no field, entry or cell separator, no line break or control
     * character, no leading "=" or "#" (which would turn a board line into a formula or heading), bounded.
     */
    fun plain(text: String, max: Int): String {
        val cleaned = StringBuilder()
        for (char in text) {
            when {
                char == '[' || char == ']' || char == '|' || char == ';' || char == '`' -> cleaned.append(' ')
                char.isISOControl() -> cleaned.append(' ')
                else -> cleaned.append(char)
            }
        }
        var value = cleaned.toString().replace(Regex("\\s+"), " ").trim().trimStart('=', '#', '*', '_', ' ')
        if (value.length > max) value = value.substring(0, (max - 1).coerceAtLeast(0)).trimEnd() + "…"
        return value
    }

    /** A table cell: additionally without "comma and space", which separates cells on the stage. */
    fun cell(text: String): String = plain(text.replace(Regex(",\\s+"), " "), CELL)
}
