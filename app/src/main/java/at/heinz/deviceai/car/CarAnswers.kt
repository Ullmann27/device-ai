package at.heinz.deviceai.car

import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.min

/**
 * What the car lane says, in plain German. Each display of [CarStageReport] stands on its own line directly in front
 * of the sentence it belongs to, so the stage shows it when the voice reaches that sentence; the host takes the
 * display lines out of what is shown in the chat and spoken. Every name that came from outside (the plug's Bluetooth
 * name) passes [quote], so it can neither open a display nor break a sentence.
 */
internal object CarAnswers {
    const val CLEAR_NOT_BUILT = "Fehler löschen kann ich nicht: Das ist bewusst nicht eingebaut, solange du nicht " +
        "entschieden hast, ob es das geben soll. Auslesen kann ich sie – sag „Lies die Fehler vom Auto aus“."
    const val NO_BLUETOOTH = "Dieses Gerät hat kein Bluetooth; ohne Bluetooth erreiche ich keinen OBD-Stecker."
    const val BLUETOOTH_OFF = "Bluetooth ist aus. Schalte es bitte ein – ich schalte es nicht selbst ein – und frag " +
        "dann noch einmal."
    const val RADIO_TROUBLE = "Bluetooth gibt mir gerade keine Auskunft über die gekoppelten Geräte; ich lese nichts aus."
    const val PERMISSION_DENIED = "Ohne die Erlaubnis „Geräte in der Nähe“ kann ich den OBD-Stecker nicht ansprechen. " +
        "Du kannst sie in den Einstellungen der App erteilen; bis dahin lese ich nichts aus."
    /** Android shows one permission question at a time; another one of the app was still open, so this one was not asked. */
    const val PERMISSION_BUSY = "Android fragt gerade schon nach einer anderen Freigabe; nach „Geräte in der Nähe“ habe " +
        "ich deshalb noch nicht gefragt. Beantworte zuerst diese Frage und sag es dann noch einmal – ausgelesen habe ich nichts."
    val NO_ADAPTER = "Ich finde keinen gekoppelten OBD-Stecker. Kopple den Stecker einmal in den Bluetooth-Einstellungen " +
        "des Handys – ich suche und kopple nicht selbst. Ich erkenne ihn an Namen wie ${CarAdapterNames.EXAMPLES}."
    const val ALREADY_READING = "Ich lese das Auto gerade schon aus; die Antwort kommt gleich."
    const val BUSY = "Gerade läuft ein anderer Auftrag. Frag mich gleich noch einmal nach dem Auto."
    const val DECLINED = "Gut, ich lese nichts aus."
    const val TOO_LONG = "Der Stecker hat zu lange gebraucht; ich habe das Auslesen abgebrochen."
    const val LINK_LOST = "Die Bluetooth-Verbindung zum Stecker ist abgerissen."
    const val SESSION_LOST = "Der Dialog mit dem Stecker ist unerwartet stehen geblieben; ich lese nichts weiter."
    const val FAILED = "Das Auslesen ist fehlgeschlagen; im Auto wurde nichts verändert."
    /** Why a read ended on the owner's STOP. The lane says nothing more after a STOP; the log keeps [STOPPED_LOG]. */
    const val STOPPED = "Das Auslesen ist mit STOPP beendet; die Verbindung zum Stecker ist getrennt."
    const val STOPPED_LOG = "AUTO · mit STOPP beendet · keine Verbindung mehr offen · nichts geschrieben"
    /** The log line when the read ended because another conversation was opened; nothing is said in the new one. */
    const val SWITCHED_LOG = "AUTO · Gespräch gewechselt · Auslesen beendet · keine Verbindung mehr offen · nichts geschrieben"
    const val NOTHING_CHANGED = "Nur gelesen – im Auto wurde nichts verändert."
    const val NO_EXPLANATIONS = "Erklärungen zu den Codes sind nicht eingebaut; ich nenne nur, was das Auto meldet."
    const val CONNECT_CLOSING = "Die Verbindung habe ich wieder getrennt. Sag „Lies die Fehler vom Auto aus“ oder „Zeig " +
        "die Livewerte“, dann lese ich."
    /** In front of a result that arrives after the owner already said something else. */
    const val LATER = "Zum Auto: "

    private const val NAME = 40
    private const val CODES_SPOKEN = 6
    private val ORDINALS = listOf("den ersten", "den zweiten", "den dritten", "den vierten", "den fünften")
    /** What the sentences name first; the displays keep their own order. */
    private val PRIORITY = listOf(LivePid.COOLANT_TEMPERATURE, LivePid.ENGINE_SPEED, LivePid.MODULE_VOLTAGE, LivePid.FUEL_LEVEL,
        LivePid.VEHICLE_SPEED, LivePid.OIL_TEMPERATURE, LivePid.ENGINE_LOAD, LivePid.INTAKE_AIR_TEMPERATURE)

    /** A plug's name for a sentence: no brackets, separators or control characters, bounded. */
    fun quote(name: String): String = CarStageReport.plain(name, NAME).replace("„", "").replace("“", "").ifBlank { "ohne Namen" }

    fun noConnection(name: String): String = "Ich erreiche den Stecker „${quote(name)}“ nicht. Steckt er in der " +
        "OBD-Buchse, ist die Zündung an, und ist er gerade mit keinem anderen Gerät verbunden?"

    fun lowEnergyOnly(name: String): String = "Der gekoppelte Stecker „${quote(name)}“ funkt nur mit Bluetooth Low Energy. " +
        "Ich spreche nur Stecker mit klassischem Bluetooth an."

    fun whichAdapter(names: List<String>): String {
        val shown = names.take(CarAdapterNames.MAX_CHOICES)
        val list = shown.mapIndexed { index, name -> "${index + 1}. „${quote(name)}“" }.joinToString(", ")
        val ordinals = ORDINALS.take(shown.size)
        return "Ich finde mehrere gekoppelte OBD-Stecker: $list. Welchen soll ich nehmen – " +
            ordinals.dropLast(1).joinToString(", ") + " oder " + ordinals.last() + "?"
    }

    /** The whole reply to [wish]: sentences, and for a read the displays in front of their sentences. */
    fun reply(wish: CarWish, adapterName: String, outcome: CarReadOutcome): String = when (outcome) {
        is CarReadOutcome.Failed -> failed(adapterName, outcome.end)
        is CarReadOutcome.Read -> read(wish, adapterName, outcome)
    }

    /** [reply] without its display lines: what the owner hears when the stage cannot follow. */
    fun withoutDisplays(text: String): String = text.lines().filterNot { it.startsWith("[[") }.joinToString("\n").trim()

    /** One line of the work log about a finished read. */
    fun logLine(outcome: CarReadOutcome): String = when (outcome) {
        is CarReadOutcome.Failed -> "AUTO · nicht ausgelesen · " + when (outcome.end.failure) {
            CarReadFailure.NO_CONNECTION -> "Stecker nicht erreicht"
            CarReadFailure.PERMISSION -> "Erlaubnis fehlt"
            CarReadFailure.LINK_LOST -> "Verbindung abgerissen"
            CarReadFailure.TOO_LONG -> "Zeitlimit"
            CarReadFailure.SESSION -> outcome.end.stop?.name ?: "Dialog beendet"
            CarReadFailure.STOPPED -> "mit STOPP beendet"
        }
        is CarReadOutcome.Read -> "AUTO · " + (if (outcome.interruption == null) "ausgelesen" else "teilweise ausgelesen") +
            " · ${outcome.findings.faults.map { it.code }.distinct().size} Fehlercode(s) · " +
            "${outcome.findings.readings.distinctBy { it.pid }.size} Livewert(e) · nichts geschrieben"
    }

    private fun failed(name: String, end: CarReadEnd): String = when (end.failure) {
        CarReadFailure.SESSION -> "Mit „${quote(name)}“ verbunden. " + end.message
        CarReadFailure.LINK_LOST -> end.message + " Ausgewertet wurde nichts; frag gern noch einmal."
        else -> end.message
    }

    private fun read(wish: CarWish, name: String, read: CarReadOutcome.Read): String {
        val findings = read.findings
        val displays = CarStageReport.displays(findings, showFullVin = wish is CarWish.Vin && wish.full)
        val out = StringBuilder()
        val placed = HashSet<String>()
        fun sentence(text: String) { if (text.isNotBlank()) out.append(text.trim()).append('\n') }
        fun display(line: String) { if (line.isNotEmpty() && placed.add(line)) out.append(line) }
        val plug = "„${quote(name)}“"

        if (findings.origin == CarOrigin.CONSTRUCTED_EXAMPLE) sentence(CarStageReport.EXAMPLE_SENTENCE)
        when (wish) {
            CarWish.Report -> {
                sentence("Ich habe das Auto über $plug ausgelesen.")
                display(displays.lamp); sentence(lamp(findings))
                display(displays.faults); sentence(faults(findings))
                display(displays.live); sentence(values(findings, null, 3))
            }
            CarWish.Faults -> {
                sentence("Ich habe die Fehlerspeicher über $plug ausgelesen.")
                display(displays.lamp); sentence(lamp(findings))
                display(displays.faults); sentence(faults(findings))
            }
            is CarWish.Live -> {
                display(displays.live); sentence(values(findings, wish.focus, if (wish.focus == null) 5 else 3))
                display(displays.lamp); sentence(lamp(findings))
            }
            is CarWish.Vin -> {
                display(displays.board); sentence(vin(findings, wish.full))
                display(displays.lamp); sentence(lamp(findings))
            }
            CarWish.Connect -> {
                display(displays.adapter); sentence(connected(plug, findings.profile))
                display(displays.lamp); sentence(lamp(findings))
            }
            CarWish.ClearFaults -> sentence(CLEAR_NOT_BUILT)
        }
        // The displays not placed yet appear with the closing sentences.
        display(displays.adapter)
        display(displays.board)
        read.interruption?.let { sentence("Vorzeitig beendet: " + it.message) }
        displays.overflow?.let(::sentence)
        sentence(if (wish == CarWish.Connect) CONNECT_CLOSING else NOTHING_CHANGED)
        return out.toString().trimEnd()
    }

    private fun lamp(findings: CarFindings): String = when (findings.lampOn) {
        true -> "Die Motorkontrollleuchte ist an."
        false -> "Die Motorkontrollleuchte ist aus."
        null -> if (MONITOR_STATUS in findings.profile.supported) "Den Status der Motorkontrollleuchte hat kein Steuergerät gemeldet."
            else "Den Status der Motorkontrollleuchte meldet dieses Auto über OBD nicht."
    }

    private fun faults(findings: CarFindings): String {
        if (findings.faultLists.isEmpty()) return "Die Fehlerspeicher wurden nicht abgefragt."
        val kinds = CarCommand.Faults.Kind.entries
        val answered = kinds.filter { findings.faultLists[it] == FaultListState.ANSWERED }
        val silent = kinds.filter { findings.faultLists[it] == FaultListState.UNANSWERED }
        if (answered.isEmpty()) return "Keine der Fehlerlisten wurde beantwortet; das heißt nicht, dass keine Fehler gespeichert sind."
        val parts = ArrayList<String>()
        val codes = findings.faults.map { it.code }.distinct()
        if (codes.isEmpty()) {
            parts += "In den beantworteten Fehlerlisten steht kein Fehlercode."
        } else {
            var budget = CODES_SPOKEN
            val groups = ArrayList<String>()
            for (kind in kinds) {
                val ofKind = findings.faults.filter { it.kind == kind }.map { it.code }.distinct()
                if (ofKind.isEmpty() || budget <= 0) continue
                val shown = ofKind.take(budget)
                budget -= shown.size
                groups += kind.word + ": " + words(shown)
            }
            val spoken = findings.faults.groupBy { it.kind }.values.sumOf { list -> list.map { it.code }.distinct().size }
            val rest = spoken - (CODES_SPOKEN - budget)
            parts += (if (codes.size == 1) "Gemeldet ist ein Fehlercode – " else "Gemeldet sind ${codes.size} Fehlercodes – ") +
                groups.joinToString("; ") + (if (rest > 0) "; und $rest weitere Einträge" else "") + "."
            parts += NO_EXPLANATIONS
        }
        if (silent.isNotEmpty()) parts += (if (silent.size == 1) "Die Liste „${silent.single().word}“ blieb ohne Antwort"
            else "Die Listen " + words(silent.map { "„${it.word}“" }) + " blieben ohne Antwort") + "; das heißt nicht, dass dort nichts steht."
        return parts.joinToString(" ")
    }

    /** The values of a read; with [focus] that value first, worded on its own. */
    private fun values(findings: CarFindings, focus: CarLiveFocus?, count: Int): String {
        val readings = findings.readings.distinctBy { it.pid }
            .sortedBy { reading -> PRIORITY.indexOf(reading.pid).let { if (it < 0) PRIORITY.size + reading.pid.ordinal else it } }
        val parts = ArrayList<String>()
        if (focus != null) parts += focused(findings, focus, readings)
        val others = readings.filter { focus == null || it.pid !in focus.pids }.take(count).map(::spoken)
        if (others.isNotEmpty()) parts += (if (focus == null) "Livewerte: " else "Außerdem: ") + others.joinToString(", ") + "."
        else if (focus == null) parts += "Verwertbare Livewerte liegen keine vor."
        if (focus != CarLiveFocus.VOLTAGE) findings.profile.voltage?.let { parts += "Am Stecker liegen ${CarNumbers.plain(it, 1)} Volt an." }
        return parts.joinToString(" ")
    }

    private fun focused(findings: CarFindings, focus: CarLiveFocus, readings: List<LiveReading>): String {
        val reading = readings.firstOrNull { it.pid in focus.pids }
        val supported = focus.pids.any { it.pid in findings.profile.supported }
        /** Asked but not answered usably, or not reported by this car at all – never the same sentence. */
        fun missing(accusative: String, genitive: String) =
            if (supported) "Auf die Abfrage $genitive kam keine verwertbare Antwort." else "$accusative meldet dieses Auto über OBD nicht."
        return when (focus) {
            CarLiveFocus.COOLANT -> reading?.let { "Die Kühlmitteltemperatur beträgt ${number(it)} Grad." }
                ?: missing("Die Kühlmitteltemperatur", "der Kühlmitteltemperatur")
            CarLiveFocus.OIL -> reading?.let { "Die Motoröltemperatur beträgt ${number(it)} Grad." }
                ?: missing("Die Motoröltemperatur", "der Motoröltemperatur")
            CarLiveFocus.ENGINE_SPEED -> reading?.let {
                if (it.value == 0.0) "Die Drehzahl ist 0 – der Motor läuft gerade nicht."
                else "Die Drehzahl beträgt ${number(it)} Umdrehungen pro Minute."
            } ?: missing("Die Drehzahl", "der Drehzahl")
            CarLiveFocus.FUEL -> reading?.let { "Der Tank ist laut Auto zu ${number(it)} Prozent gefüllt." }
                ?: missing("Den Tankfüllstand", "des Tankfüllstands")
            CarLiveFocus.VOLTAGE -> {
                val plug = findings.profile.voltage?.let { "Am Stecker misst er ${CarNumbers.plain(it, 1)} Volt Bordspannung." }
                val unit = reading?.let { "Das Steuergerät meldet ${number(it)} Volt." }
                listOfNotNull(plug, unit).joinToString(" ").ifEmpty { "Die Bordspannung meldet weder der Stecker noch das Auto." }
            }
        }
    }

    private fun vin(findings: CarFindings, full: Boolean): String {
        val vin = findings.vin ?: return "Die Fahrgestellnummer hat das Auto nicht gemeldet."
        return if (full) "Die Fahrgestellnummer lautet ${vin.full}."
        else "Die Fahrgestellnummer lautet gekürzt ${vin.masked}. Die ganze Nummer nenne ich nur als direkte Antwort, wenn du ausdrücklich danach fragst."
    }

    private fun connected(plug: String, profile: AdapterProfile): String {
        val units = profile.ecus.size
        val answering = (if (units == 1) "Ein Steuergerät antwortet" else "$units Steuergeräte antworten") + " über " + profile.protocolLabel + "."
        val voltage = profile.voltage?.let { " Am Stecker liegen ${CarNumbers.plain(it, 1)} Volt an." } ?: ""
        return "Verbunden mit $plug. " + profile.identity.sentence.trim().removeSuffix(".") + ". " + answering + voltage
    }

    /** "Kühlmitteltemperatur 83 Grad": label, number with at most one decimal, the unit as a word. */
    private fun spoken(reading: LiveReading): String = (reading.pid.label + " " + number(reading) + " " + unitWord(reading.pid.unit)).trim()

    private fun number(reading: LiveReading): String = CarNumbers.plain(reading.value, min(reading.pid.decimals, 1))

    private fun unitWord(unit: String): String = when (unit) {
        "°C" -> "Grad"
        "1/min" -> "Umdrehungen pro Minute"
        "V" -> "Volt"
        "%" -> "Prozent"
        "km/h" -> "Kilometer pro Stunde"
        "kPa" -> "Kilopascal"
        "g/s" -> "Gramm pro Sekunde"
        "s" -> "Sekunden"
        "km" -> "Kilometer"
        "min" -> "Minuten"
        "l/h" -> "Liter pro Stunde"
        else -> unit
    }

    /** "A", "A und B", "A, B und C". */
    private fun words(items: List<String>): String =
        if (items.size <= 1) items.joinToString("") else items.dropLast(1).joinToString(", ") + " und " + items.last()

    private const val MONITOR_STATUS = 0x01
}

/**
 * The record "carReport" of the stage snapshot (OwnerAreaHost.stage): what the last read found, for a page that
 * draws it. Readings and codes are bounded; the vehicle identification number is only ever there shortened.
 */
internal object CarStageRecord {
    const val KEY = "carReport"
    const val MAX_FAULTS = 16
    const val MAX_READINGS = 24

    fun of(wish: CarWish, adapterName: String, outcome: CarReadOutcome): JSONObject {
        val adapter = JSONObject().put("name", CarAnswers.quote(adapterName))
        val record = JSONObject().put("readOnly", true).put("wish", wishKey(wish)).put("adapter", adapter)
        when (outcome) {
            is CarReadOutcome.Failed -> {
                record.put("state", "failed").put("reason", outcome.end.failure.name.lowercase())
                outcome.end.stop?.let { record.put("stop", it.name.lowercase()) }
                record.put("message", outcome.end.message)
            }
            is CarReadOutcome.Read -> {
                val findings = outcome.findings
                val profile = findings.profile
                record.put("state", if (outcome.interruption == null) "read" else "partial")
                record.put("origin", if (findings.origin == CarOrigin.VEHICLE) "vehicle" else "constructed-example")
                adapter.put("reported", profile.identity.reported).put("verdict", profile.identity.verdict.name.lowercase())
                profile.voltage?.let { record.put("voltage", it) }
                record.put("protocol", profile.protocolLabel)
                record.put("ecus", JSONArray(profile.ecus.map(::ecu)))
                record.put("lamp", when (findings.lampOn) { true -> "on"; false -> "off"; null -> "unknown" })
                val faults = JSONArray()
                findings.faults.take(MAX_FAULTS).forEach { fault ->
                    val entry = JSONObject().put("code", fault.code).put("kind", fault.kind.name.lowercase()).put("ecu", ecu(fault.ecu))
                    ObdFaults.family(fault.code)?.let { entry.put("family", it) }
                    faults.put(entry)
                }
                record.put("faults", faults).put("faultCount", findings.faults.size)
                val lists = JSONObject()
                findings.faultLists.forEach { (kind, state) -> lists.put(kind.name.lowercase(), state.name.lowercase()) }
                record.put("faultLists", lists)
                val readings = JSONArray()
                findings.readings.take(MAX_READINGS).forEach { reading ->
                    readings.put(JSONObject().put("key", reading.pid.name.lowercase()).put("label", reading.pid.label)
                        .put("value", reading.value).put("unit", reading.pid.unit).put("text", reading.text).put("ecu", ecu(reading.ecu)))
                }
                record.put("readings", readings).put("readingCount", findings.readings.size)
                findings.vin?.let { record.put("vin", it.masked) }
                record.put("notes", findings.notes.size)
                outcome.interruption?.let { record.put("interruption", it.message) }
            }
        }
        return record
    }

    private fun wishKey(wish: CarWish): String = when (wish) {
        CarWish.Report -> "report"
        CarWish.Faults -> "faults"
        is CarWish.Live -> "live"
        is CarWish.Vin -> "vin"
        CarWish.Connect -> "connect"
        CarWish.ClearFaults -> "clear"
    }

    private fun ecu(id: Int): String = EcuMessage(id, emptyList()).ecuLabel
}
