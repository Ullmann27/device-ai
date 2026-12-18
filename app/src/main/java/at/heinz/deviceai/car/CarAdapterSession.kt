package at.heinz.deviceai.car

/**
 * How long the dialogue waits. These figures are choices of this app, not values from a standard and not measured
 * at an adapter: the adapter's own wait for the vehicle is about 200 ms per request by default (data sheet
 * ELM327DSI, "AT ST", page 26), a protocol search tries one protocol after the other.
 */
data class AdapterLimits(
    val commandTimeoutMs: Long = 2_500,
    val resetTimeoutMs: Long = 5_000,
    val searchTimeoutMs: Long = 15_000,
) {
    init {
        require(commandTimeoutMs in 100..60_000 && resetTimeoutMs in 100..60_000 && searchTimeoutMs in 100..120_000) { "timeouts" }
    }
}

enum class AdapterVerdict {
    /** Nothing in the answers contradicts the reported version. This is not proof of an original chip. */
    PLAUSIBLE,
    /** The adapter works, but does not understand every optional command. */
    LIMITED,
    /** The reported version cannot be true. */
    FALSE_VERSION,
}

/** [reported]: the version the adapter states about itself, for example "1.5". [description]: its answer to "AT@1". */
data class AdapterIdentity(val reported: String, val description: String, val verdict: AdapterVerdict, val reasons: List<String>) {
    val sentence: String
        get() = when (verdict) {
            AdapterVerdict.PLAUSIBLE -> "Stecker meldet ELM327 v$reported. Die Antworten passen dazu; ob ein Original-Chip " +
                "oder ein Nachbau steckt, lässt sich aus Antworten allein nicht beweisen."
            AdapterVerdict.LIMITED -> "Stecker meldet ELM327 v$reported, versteht aber nicht alles: " + reasons.joinToString(" ")
            AdapterVerdict.FALSE_VERSION -> "Stecker meldet ELM327 v$reported – diese Angabe stimmt nicht: " + reasons.joinToString(" ")
        }
}

/**
 * Judges what an adapter says about itself.
 *
 * Sources: the list of versions the maker released, and "Elm Electronics never made a v1.4a" / "never made a v1.5",
 * are from en.wikipedia.org/wiki/ELM327 (read 2026-12-18), which quotes the maker; that the control of space
 * characters ("AT S0") came with v1.3 is from the version history on the same page. A copy "may falsely report the
 * version number" – so a plausible answer proves nothing about the chip.
 */
object AdapterIdentities {
    val RELEASED: Set<String> = setOf("1.0", "1.0a", "1.1", "1.2", "1.2a", "1.3", "1.3a", "1.4", "1.4b", "2.0", "2.1", "2.2", "2.3")

    private val BANNER = Regex("ELM327 v(\\d\\.\\d[a-z]?)", RegexOption.IGNORE_CASE)
    private val NUMBER = Regex("(\\d)\\.(\\d)[a-z]?")

    /** "1.5" from the line "ELM327 v1.5"; null for every other line. */
    fun version(line: String): String? = BANNER.matchEntire(line.trim())?.groupValues?.get(1)?.lowercase()

    fun judge(reported: String, repeated: String?, notUnderstood: Set<CarCommand.Adapter>, description: String): AdapterIdentity {
        val wrong = ArrayList<String>()
        val missing = ArrayList<String>()
        if (reported !in RELEASED) wrong += "Eine Version $reported hat der Hersteller des ELM327 nie herausgegeben."
        if (repeated != null && repeated != reported) wrong += "Bei der zweiten Abfrage nannte er Version $repeated."
        val number = NUMBER.matchEntire(reported)?.let { it.groupValues[1].toInt() * 10 + it.groupValues[2].toInt() } ?: 0
        for (command in notUnderstood) {
            if (command == CarCommand.Adapter.SPACES_OFF && number >= 13) {
                wrong += "Er versteht ${command.wire} nicht, das es seit Version 1.3 gibt."
            } else {
                missing += "${command.wire} (${command.label}) versteht er nicht."
            }
        }
        val verdict = when {
            wrong.isNotEmpty() -> AdapterVerdict.FALSE_VERSION
            missing.isNotEmpty() -> AdapterVerdict.LIMITED
            else -> AdapterVerdict.PLAUSIBLE
        }
        return AdapterIdentity(reported, description, verdict, wrong + missing)
    }
}

/**
 * What the setup found out. [protocol]: the adapter's protocol number (6–9). [supportedBy]: per control unit the
 * identifiers of service 01 it reports as supported.
 */
data class AdapterProfile(
    val identity: AdapterIdentity,
    val voltage: Double?,
    val protocol: Int,
    val identifierDigits: Int,
    val supportedBy: Map<Int, Set<Int>>,
    val notes: List<String>,
) {
    val supported: Set<Int> get() = supportedBy.values.flatten().toSortedSet()
    val ecus: List<Int> get() = supportedBy.keys.toList()

    /** Wording after the protocol list of the data sheet ELM327DSI, pages 24–25. */
    val protocolLabel: String
        get() = when (protocol) {
            6 -> "CAN, 11-Bit-Kennung, 500 kBaud"
            7 -> "CAN, 29-Bit-Kennung, 500 kBaud"
            8 -> "CAN, 11-Bit-Kennung, 250 kBaud"
            9 -> "CAN, 29-Bit-Kennung, 250 kBaud"
            else -> "Protokoll $protocol"
        }
}

/**
 * The answer to one request. For a request to the vehicle [answers] holds what the control units said and [lines]
 * what was on the reply besides data; for the adapter's own voltage query [lines] is the reply.
 * A reply the adapter marked as damaged is not decoded: [answers] is then empty and [statuses] says why.
 */
data class CarReply(
    val command: CarCommand,
    val statuses: Set<ElmStatus>,
    val lines: List<String>,
    val answers: ObdAnswers,
    val flaws: List<CanFlaw>,
)

/**
 * The dialogue with an ELM327-type adapter as a pure automaton: no thread, no socket, no clock of its own. The
 * caller reports what happened ([start], [received], [tick], [ask]) with its own time in milliseconds and gets back
 * what to do. The only thing this class ever asks to be written is the wire text of a [CarCommand] followed by a
 * carriage return, and every such text passes [CarCommandGuard] again immediately before.
 *
 * Setup – the commands are the adapter-internal ones of [CarCommand.Adapter]: reset; echo, line feeds and spaces
 * off; headers on, so that every line names the control unit that sent it; memory off and automatic protocol
 * search, so that nothing is stored in the adapter; identity and voltage; then the first request to the vehicle
 * (service 01, identifier 00), the protocol number, and the further support bitmaps the vehicle announces.
 * Only the CAN protocols of ISO 15765-4 (numbers 6–9) are evaluated; with any other protocol the session ends
 * instead of decoding frames it has no rules for.
 *
 * One request at a time. A request that is not answered in time ends the session: a late answer could otherwise
 * be taken for the answer to the next request.
 */
class CarAdapterSession(private val limits: AdapterLimits = AdapterLimits()) {

    enum class Stop {
        /** Nothing identified itself as an ELM327 after the reset. */
        NO_ADAPTER,
        /** The adapter did not accept a setting the evaluation depends on. */
        SETUP_FAILED,
        /** No vehicle answered: ignition off, plug loose, or no OBD answer. */
        NO_VEHICLE,
        /** The adapter reports a fault on the vehicle's line. */
        BUS_PROBLEM,
        UNSUPPORTED_PROTOCOL,
        TIMEOUT,
        /** A reply or a single chunk broke the size limit. */
        OVERSIZED,
        /** The adapter went through a reset; its settings are back to default and the replies would be misread. */
        ADAPTER_RESET,
        /** The connection to the vehicle was lost or searched anew while reading. */
        VEHICLE_LOST,
        /** Data arrived that no request asked for. */
        UNEXPECTED_DATA,
        /** The second lock refused a command. By construction this cannot happen. */
        GUARD,
    }

    sealed interface Action {
        /** Write exactly [text] to the adapter; call [tick] at [deadlineMs] if no complete reply came. */
        data class Write(val text: String, val deadlineMs: Long) : Action
        data class Ready(val profile: AdapterProfile) : Action
        data class Answer(val reply: CarReply) : Action
        /** The request was not sent. The session goes on. */
        data class Rejected(val message: String) : Action
        /** The session is over. Nothing is written any more; every further call returns this again. */
        data class Stopped(val reason: Stop, val message: String) : Action
        data object None : Action
    }

    private enum class Phase { NEW, SETUP, READY, ASKING, STOPPED }

    private enum class Step {
        RESET, ECHO_OFF, LINEFEEDS_OFF, SPACES_OFF, HEADERS_ON, MEMORY_OFF, IDENTIFY, DESCRIBE, VOLTAGE,
        PROTOCOL_AUTO, CONNECT, PROTOCOL_NUMBER, SUPPORT
    }

    private var phase = Phase.NEW
    private var step = Step.RESET
    private var pending: CarCommand? = null
    private var deadline = 0L
    private val buffer = StringBuilder()
    private val stray = StringBuilder()
    private var stopped: Action.Stopped? = null

    private var reported = ""
    private var repeated: String? = null
    private var description = ""
    private var voltage: Double? = null
    private val notUnderstood = LinkedHashSet<CarCommand.Adapter>()
    private var connectLines: List<String> = emptyList()
    private var protocol = 0
    private var digits = 0
    private var scanBase = 0
    private val supportedBy = LinkedHashMap<Int, MutableSet<Int>>()
    private val notes = ArrayList<String>()

    /** The result of the setup; null until [Action.Ready]. */
    var profile: AdapterProfile? = null
        private set

    /** Until when the outstanding request has to be answered; null when nothing is outstanding. */
    val deadlineMs: Long? get() = if (pending != null) deadline else null

    fun start(nowMs: Long): Action {
        stopped?.let { return it }
        if (phase != Phase.NEW) return Action.Rejected("Die Einrichtung des Steckers läuft schon oder ist abgeschlossen.")
        phase = Phase.SETUP
        step = Step.RESET
        return emit(CarCommand.Adapter.RESET, nowMs, limits.resetTimeoutMs)
    }

    /** One request to the vehicle, or the adapter's voltage query. Only when the adapter is ready and idle. */
    fun ask(command: CarCommand, nowMs: Long): Action {
        stopped?.let { return it }
        if (phase != Phase.READY) return Action.Rejected("Der Stecker ist nicht bereit oder beantwortet gerade eine Abfrage.")
        if (command is CarCommand.Adapter && command != CarCommand.Adapter.VOLTAGE) {
            return Action.Rejected("Einstellungen des Steckers gehören zur Einrichtung und werden nicht einzeln gesendet.")
        }
        phase = Phase.ASKING
        return emit(command, nowMs, limits.commandTimeoutMs)
    }

    /** The same for a text from outside (a typed line, a proposal of a model): it has to pass [CarCommandGuard]. */
    fun askText(raw: String, nowMs: Long): Action {
        stopped?.let { return it }
        return when (val admission = CarCommandGuard.admit(raw)) {
            is CarCommandGuard.Admission.Allowed -> ask(admission.command, nowMs)
            is CarCommandGuard.Admission.Refused -> Action.Rejected(admission.message)
        }
    }

    fun tick(nowMs: Long): Action {
        stopped?.let { return it }
        val command = pending ?: return Action.None
        return if (nowMs >= deadline) timedOut(command) else Action.None
    }

    /** Whatever arrived from the adapter, in the pieces it arrived in. */
    fun received(chunk: String, nowMs: Long): Action {
        stopped?.let { return it }
        // Before the reset nothing is expected and nothing is read: an adapter may greet on its own when powered.
        if (phase == Phase.NEW) return Action.None
        if (chunk.length > ElmReplies.MAX_CHARS) return stop(Stop.OVERSIZED, OVERSIZED)
        var from = 0
        while (true) {
            val command = pending ?: return strayData(chunk, from) ?: Action.None
            if (nowMs >= deadline) return timedOut(command)
            val cut = chunk.indexOf(PROMPT, from)
            val end = if (cut < 0) chunk.length else cut
            if (buffer.length + (end - from) > ElmReplies.MAX_CHARS) return stop(Stop.OVERSIZED, OVERSIZED)
            buffer.append(chunk, from, end)
            if (cut < 0) return Action.None
            from = cut + 1
            val text = buffer.toString()
            buffer.setLength(0)
            // A prompt without the identification line is output from before the reset; the reset's answer follows.
            if (phase == Phase.SETUP && step == Step.RESET && bannerOf(text) == null) continue
            pending = null
            strayData(chunk, from)?.let { return it }
            return completed(command, text, nowMs)
        }
    }

    private fun completed(command: CarCommand, text: String, nowMs: Long): Action {
        val reply = ElmReplies.parse(text, sent = command.wire)
        if (reply.oversized) return stop(Stop.OVERSIZED, OVERSIZED)
        val identifying = phase == Phase.SETUP && (step == Step.RESET || step == Step.IDENTIFY)
        val reset = ElmStatus.LOW_VOLTAGE_RESET in reply.statuses && !(phase == Phase.SETUP && step == Step.RESET) ||
            !identifying && reply.lines.any { AdapterIdentities.version(it) != null }
        if (reset) return stop(Stop.ADAPTER_RESET, "Der Stecker hat sich zurückgesetzt (Spannungseinbruch?). Seine " +
            "Einstellungen sind verloren; die Sitzung endet, statt Antworten falsch zu lesen.")
        return if (phase == Phase.SETUP) setupReply(command, reply, nowMs) else askReply(command, reply)
    }

    private fun setupReply(command: CarCommand, reply: ElmReply, nowMs: Long): Action {
        val statuses = reply.statuses
        when (step) {
            Step.RESET -> reported = bannerOf(reply.lines.joinToString("\r")) ?: return stop(Stop.NO_ADAPTER, NO_ADAPTER)
            Step.ECHO_OFF, Step.HEADERS_ON, Step.PROTOCOL_AUTO ->
                if (ElmStatus.OK !in statuses) return stop(Stop.SETUP_FAILED, "Der Stecker hat die Einstellung " +
                    "„${command.label}“ nicht bestätigt. Ohne sie lassen sich seine Antworten nicht sicher lesen.")
            Step.LINEFEEDS_OFF, Step.SPACES_OFF, Step.MEMORY_OFF -> if (ElmStatus.OK !in statuses) missing(command)
            Step.IDENTIFY -> {
                repeated = reply.lines.firstNotNullOfOrNull { AdapterIdentities.version(it) }
                if (repeated == null) missing(command)
            }
            Step.DESCRIBE -> {
                description = reply.lines.firstOrNull().orEmpty().filter { it.isLetterOrDigit() && it.code < 128 || it in " .-/" }.trim().take(40)
                if (description.isEmpty()) missing(command)
            }
            Step.VOLTAGE -> {
                voltage = voltageOf(reply.lines)
                if (voltage == null) missing(command)
            }
            Step.CONNECT -> when {
                ElmStatus.UNABLE_TO_CONNECT in statuses -> return stop(Stop.NO_VEHICLE,
                    "Der Stecker findet kein Fahrzeug. Ist die Zündung an und sitzt der Stecker fest in der Buchse?")
                statuses.any { it in LINE_TROUBLE || it in DAMAGED } -> return stop(Stop.BUS_PROBLEM,
                    "Der Stecker meldet eine Störung auf der Leitung zum Fahrzeug (" + trouble(statuses) + ").")
                ElmStatus.NOT_UNDERSTOOD in statuses -> return stop(Stop.SETUP_FAILED,
                    "Der Stecker versteht die erste Abfrage ans Fahrzeug nicht.")
                reply.hexLines().isEmpty() -> return stop(Stop.NO_VEHICLE,
                    "Das Fahrzeug hat auf die erste Abfrage nicht geantwortet.")
                else -> connectLines = reply.hexLines()
            }
            Step.PROTOCOL_NUMBER -> {
                val number = reply.lines.firstNotNullOfOrNull { PROTOCOL.matchEntire(it.trim())?.groupValues?.get(1) }
                digits = when (number) { "6", "8" -> 3; "7", "9" -> 8; else -> 0 }
                if (number == null || digits == 0) return stop(Stop.UNSUPPORTED_PROTOCOL, "Stecker und Fahrzeug sprechen ein " +
                    "Protokoll, das diese Stufe nicht auswertet" + (if (number != null) " (Nummer $number)" else "") +
                    ". Ausgewertet wird nur CAN nach ISO 15765-4; es wird nichts geraten.")
                protocol = number.toInt(16)
                if (!absorbSupport(0x00, connectLines)) return stop(Stop.NO_VEHICLE,
                    "Kein Steuergerät hat die erste Abfrage verwertbar beantwortet.")
                return scanOn(nowMs)
            }
            Step.SUPPORT -> {
                if (statuses.any { it in LINE_TROUBLE || it == ElmStatus.SEARCHING }) return stop(Stop.VEHICLE_LOST, VEHICLE_LOST)
                if (statuses.any { it in DAMAGED } || !absorbSupport(scanBase, reply.hexLines())) {
                    notes += "Das Fahrzeug kündigt die Liste ab " + hexByte(scanBase) + " an, beantwortet sie aber nicht verwertbar."
                    return ready()
                }
                return scanOn(nowMs)
            }
        }
        step = Step.entries[step.ordinal + 1]
        val next: CarCommand = when (step) {
            Step.ECHO_OFF -> CarCommand.Adapter.ECHO_OFF
            Step.LINEFEEDS_OFF -> CarCommand.Adapter.LINEFEEDS_OFF
            Step.SPACES_OFF -> CarCommand.Adapter.SPACES_OFF
            Step.HEADERS_ON -> CarCommand.Adapter.HEADERS_ON
            Step.MEMORY_OFF -> CarCommand.Adapter.MEMORY_OFF
            Step.IDENTIFY -> CarCommand.Adapter.IDENTIFY
            Step.DESCRIBE -> CarCommand.Adapter.DESCRIBE
            Step.VOLTAGE -> CarCommand.Adapter.VOLTAGE
            Step.PROTOCOL_AUTO -> CarCommand.Adapter.PROTOCOL_AUTO
            Step.CONNECT -> FIRST_REQUEST
            else -> CarCommand.Adapter.PROTOCOL_NUMBER
        }
        return emit(next, nowMs, if (step == Step.CONNECT) limits.searchTimeoutMs else limits.commandTimeoutMs)
    }

    /** Asks for the next support bitmap the vehicle announced, or finishes the setup. */
    private fun scanOn(nowMs: Long): Action {
        val next = ObdSupport.next(scanBase, supportedBy.values.flatten().toSet()) ?: return ready()
        scanBase = next
        step = Step.SUPPORT
        return emit(CarCommand.LiveData.of(next) ?: return ready(), nowMs, limits.commandTimeoutMs)
    }

    private fun absorbSupport(base: Int, hexLines: List<String>): Boolean {
        val request = CarCommand.LiveData.of(base) ?: return false
        val assembly = CanResponses.assemble(hexLines, digits)
        if (assembly.flaws.isNotEmpty()) notes += "Abfrage ${request.wire}: " + assembly.flaws.size + " Zeile(n) nicht lesbar."
        var any = false
        for (answer in ObdResponses.sort(request, assembly.messages).positive) {
            val supported = ObdSupport.decode(base, answer.values) ?: continue
            supportedBy.getOrPut(answer.ecu) { sortedSetOf() } += supported
            any = true
        }
        return any
    }

    private fun ready(): Action {
        if (CarCommand.Adapter.MEMORY_OFF in notUnderstood) {
            notes += "Der Stecker kann sich das gefundene Protokoll merken (Abschalten nicht verstanden); am Fahrzeug ändert das nichts."
        }
        val result = AdapterProfile(AdapterIdentities.judge(reported, repeated, notUnderstood, description), voltage,
            protocol, digits, supportedBy.mapValues { it.value.toSet() }, notes.toList())
        profile = result
        phase = Phase.READY
        return Action.Ready(result)
    }

    private fun askReply(command: CarCommand, reply: ElmReply): Action {
        phase = Phase.READY
        val statuses = reply.statuses
        if (command is CarCommand.Adapter) return Action.Answer(CarReply(command, statuses, reply.lines, NO_ANSWERS, emptyList()))
        if (statuses.any { it in LINE_TROUBLE || it == ElmStatus.SEARCHING }) return stop(Stop.VEHICLE_LOST, VEHICLE_LOST)
        if (statuses.any { it in DAMAGED } || ElmStatus.NOT_UNDERSTOOD in statuses) {
            return Action.Answer(CarReply(command, statuses, reply.otherLines(), NO_ANSWERS, emptyList()))
        }
        val assembly = CanResponses.assemble(reply.hexLines(), digits)
        return Action.Answer(CarReply(command, statuses, reply.otherLines(), ObdResponses.sort(command, assembly.messages), assembly.flaws))
    }

    /** The one place a write comes from. */
    private fun emit(command: CarCommand, nowMs: Long, timeoutMs: Long): Action {
        val leftover = stray.split('\n').map { it.trim() }.filter { it.isNotEmpty() && it.uppercase().trimStart('!') !in ALERTS }
        if (leftover.isNotEmpty()) return stop(Stop.UNEXPECTED_DATA, "Der Stecker hat Daten geschickt, nach denen nicht " +
            "gefragt war. Antworten lassen sich nicht mehr sicher zuordnen; die Sitzung endet.")
        stray.setLength(0)
        val admission = CarCommandGuard.admit(command.wire)
        if (admission !is CarCommandGuard.Admission.Allowed || admission.command != command) {
            return stop(Stop.GUARD, "Die Sperre hat einen Befehl abgewiesen; es wurde nichts gesendet.")
        }
        pending = command
        buffer.setLength(0)
        deadline = nowMs + timeoutMs
        return Action.Write(command.wire + "\r", deadline)
    }

    /** Text that arrived while nothing was asked. Alerts are tolerated, a reset ends the session. */
    private fun strayData(chunk: String, from: Int): Action? {
        for (index in from until chunk.length) {
            val char = chunk[index]
            when {
                char == '\r' || char == '\n' || char == PROMPT -> stray.append('\n')
                char in ' '..'~' -> stray.append(char)
            }
            if (stray.length > MAX_STRAY) return stop(Stop.UNEXPECTED_DATA, "Der Stecker sendet ungefragt Daten. Die Sitzung endet.")
        }
        val upper = stray.toString().uppercase()
        if (upper.contains("LV RESET") || upper.contains("ELM327")) return stop(Stop.ADAPTER_RESET,
            "Der Stecker hat sich zurückgesetzt (Spannungseinbruch?). Seine Einstellungen sind verloren; die Sitzung endet.")
        return null
    }

    private fun timedOut(command: CarCommand): Action =
        if (phase == Phase.SETUP && step == Step.RESET) stop(Stop.NO_ADAPTER, NO_ADAPTER)
        else stop(Stop.TIMEOUT, "Keine vollständige Antwort auf „${command.label}“ in der gesetzten Zeit. Der Zustand des " +
            "Steckers ist unbekannt; die Sitzung endet, statt eine späte Antwort der falschen Abfrage zuzuordnen.")

    private fun missing(command: CarCommand) {
        if (command is CarCommand.Adapter) notUnderstood += command
    }

    private fun stop(reason: Stop, message: String): Action {
        phase = Phase.STOPPED
        pending = null
        buffer.setLength(0)
        stray.setLength(0)
        return Action.Stopped(reason, message).also { stopped = it }
    }

    private fun bannerOf(text: String): String? = text.split('\r', '\n').firstNotNullOfOrNull { line ->
        AdapterIdentities.version(line.filter { it in ' '..'~' })
    }

    private fun trouble(statuses: Set<ElmStatus>): String =
        statuses.filter { it in LINE_TROUBLE || it in DAMAGED }.joinToString(", ") { it.name.replace('_', ' ') }

    companion object {
        private const val PROMPT = '>'
        private const val MAX_STRAY = 256
        private const val OVERSIZED = "Der Stecker hat mehr gesendet, als eine Antwort lang sein kann. Nichts davon wird verwendet."
        private const val NO_ADAPTER = "Am anderen Ende hat sich kein ELM327-Stecker gemeldet."
        private const val VEHICLE_LOST = "Die Verbindung zum Fahrzeug ist abgerissen oder wurde neu gesucht (Zündung aus?). " +
            "Die Sitzung endet, statt mit alten Annahmen weiterzulesen."

        private val FIRST_REQUEST: CarCommand = checkNotNull(CarCommand.LiveData.of(0x00))
        private val NO_ANSWERS = ObdAnswers(emptyList(), emptyList(), emptySet(), 0)
        private val ALERTS = setOf("ACT ALERT", "LP ALERT")
        private val LINE_TROUBLE = setOf(ElmStatus.UNABLE_TO_CONNECT, ElmStatus.CAN_ERROR, ElmStatus.BUS_ERROR, ElmStatus.BUS_BUSY,
            ElmStatus.BUS_INIT_ERROR, ElmStatus.FEEDBACK_ERROR)
        private val DAMAGED = setOf(ElmStatus.BUFFER_FULL, ElmStatus.DATA_ERROR, ElmStatus.RX_ERROR, ElmStatus.STOPPED,
            ElmStatus.INTERNAL_ERROR)

        /** "A6" or "6": the letter says that the protocol was found by the automatic search (data sheet, page 16). */
        private val PROTOCOL = Regex("A?([0-9A-C])", RegexOption.IGNORE_CASE)
        private val VOLTAGE = Regex("(\\d{1,2}\\.\\d{1,2}) ?V", RegexOption.IGNORE_CASE)

        /** "12.6V" (data sheet, page 28) as a number; null for anything else. */
        fun voltageOf(lines: List<String>): Double? =
            lines.firstNotNullOfOrNull { VOLTAGE.matchEntire(it.trim())?.groupValues?.get(1)?.toDoubleOrNull() }
    }
}
