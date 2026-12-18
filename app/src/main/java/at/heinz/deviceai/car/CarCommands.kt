package at.heinz.deviceai.car

/**
 * The complete command set of the vehicle-data lane: everything this app can send to an OBD adapter of the
 * ELM327 kind.
 *
 * Read-only by construction. A [CarCommand] exists only for
 *  - a fixed list of adapter-internal settings and queries ("AT" commands that put no message of their own on the
 *    vehicle bus and store nothing in the adapter), and
 *  - the legislated read services: 01 (current data), 02 (freeze frame), 03 / 07 / 0A (trouble codes) and
 *    09 (vehicle information: supported list and vehicle identification number).
 *
 * There is no constructor for service 04 (clear trouble codes), 08 (control of on-board systems), for any
 * manufacturer service (10, 11, 14, 21, 22, 27, 2E, 2F, 31, 34–37, 3D …), for raw frames, or for adapter commands
 * that change addressing (AT SH, AT CRA …), stored adapter settings (AT PP, AT SD, AT @3, AT CV, AT SP h) or bus
 * timing. Clearing trouble codes is designed as one separate, separately confirmed path (docs/handoff/raum/
 * gebiete/auto.md); it is deliberately absent from this file.
 *
 * Sources: the mode list ("01 - show current data … 04 - clear trouble codes and stored values … 08 - special
 * control mode, 09 - request vehicle information, 0A - request permanent trouble codes") and the AT command
 * summary are from the ELM327 data sheet ELM327DSI (v2.0), Elm Electronics, pages 9–10 and 30. "AT SP 0 … does not
 * perform a … write to EEPROM" is page 25 of the same data sheet; "M0, M1 – Memory off, or on" page 9.
 *
 * [CarCommandGuard] is a second, independent lock on the final text.
 */
sealed class CarCommand(
    /** Exactly what is written to the adapter, without the closing carriage return. Upper case, no spaces. */
    val wire: String,
    /** German label for reports. */
    val label: String,
) {
    final override fun equals(other: Any?): Boolean = other is CarCommand && other.wire == wire
    final override fun hashCode(): Int = wire.hashCode()
    final override fun toString(): String = wire

    /**
     * A setting or query of the adapter itself. [optional]: an adapter that answers "?" may still be used; the
     * missing command is recorded in the adapter's identity.
     */
    class Adapter private constructor(wire: String, label: String, val optional: Boolean) : CarCommand(wire, label) {
        companion object {
            /** "Z – reset all": every setting back to its default. Nothing is sent to the vehicle. */
            val RESET = Adapter("ATZ", "Stecker zurücksetzen", optional = false)
            val ECHO_OFF = Adapter("ATE0", "Echo aus", optional = false)
            val LINEFEEDS_OFF = Adapter("ATL0", "Zeilenvorschub aus", optional = true)
            /** "S0 – printing of spaces off"; added with v1.3 of the chip, so its absence tells something. */
            val SPACES_OFF = Adapter("ATS0", "Leerzeichen aus", optional = true)
            /** "H1 – headers on": every answer names the control unit that sent it. */
            val HEADERS_ON = Adapter("ATH1", "Absender anzeigen", optional = false)
            /** "M0 – memory off": the protocol found by the search is not stored in the adapter. */
            val MEMORY_OFF = Adapter("ATM0", "Protokoll nicht merken", optional = true)
            /** "SP 0": automatic protocol search, without a write to the adapter's EEPROM. */
            val PROTOCOL_AUTO = Adapter("ATSP0", "Protokoll selbst suchen", optional = false)
            val IDENTIFY = Adapter("ATI", "Kennung des Steckers", optional = true)
            val DESCRIBE = Adapter("AT@1", "Beschreibung des Steckers", optional = true)
            /** "RV – read the input voltage": measured by the adapter at its own supply pin. */
            val VOLTAGE = Adapter("ATRV", "Bordspannung am Stecker", optional = true)
            /** "DPN – describe the protocol by number". */
            val PROTOCOL_NUMBER = Adapter("ATDPN", "Protokollnummer", optional = false)

            /** Every adapter command there is. */
            val ALL: List<Adapter> = listOf(RESET, ECHO_OFF, LINEFEEDS_OFF, SPACES_OFF, HEADERS_ON, MEMORY_OFF,
                PROTOCOL_AUTO, IDENTIFY, DESCRIBE, VOLTAGE, PROTOCOL_NUMBER)
        }
    }

    /** Service 01: one current value. Every identifier 00–FF is a read; what it means is decided when decoding. */
    class LiveData private constructor(val pid: Int) : CarCommand("01" + hexByte(pid), "Livewert " + hexByte(pid)) {
        companion object {
            fun of(pid: Int): LiveData? = if (pid in 0..0xFF) LiveData(pid) else null
        }
    }

    /**
     * Service 02: one value of the snapshot stored with a trouble code. The third byte is the frame number; only
     * frame 00 is asked for.
     */
    class FreezeFrame private constructor(val pid: Int) :
        CarCommand("02" + hexByte(pid) + "00", "Standbild-Wert " + hexByte(pid)) {
        companion object {
            fun of(pid: Int): FreezeFrame? = if (pid in 0..0xFF) FreezeFrame(pid) else null
        }
    }

    /** Services 03, 07 and 0A: the three lists of trouble codes. None of them takes an argument. */
    class Faults private constructor(val kind: Kind) : CarCommand(hexByte(kind.service), kind.label) {
        enum class Kind(val service: Int, val label: String, val word: String) {
            STORED(0x03, "Gespeicherte Fehlercodes", "gespeichert"),
            PENDING(0x07, "Vorläufige Fehlercodes", "vorläufig"),
            PERMANENT(0x0A, "Dauerhafte Fehlercodes", "dauerhaft"),
        }

        companion object {
            val STORED = Faults(Kind.STORED)
            val PENDING = Faults(Kind.PENDING)
            val PERMANENT = Faults(Kind.PERMANENT)
            val ALL: List<Faults> = listOf(STORED, PENDING, PERMANENT)

            fun of(service: Int): Faults? = ALL.firstOrNull { it.kind.service == service }
        }
    }

    /** Service 09: the list of supported information types (00) and the vehicle identification number (02). */
    class VehicleInfo private constructor(val type: Int, label: String) : CarCommand("09" + hexByte(type), label) {
        companion object {
            val SUPPORTED = VehicleInfo(0x00, "Fahrzeug-Angaben: Liste")
            val VIN = VehicleInfo(0x02, "Fahrgestellnummer")
            val ALL: List<VehicleInfo> = listOf(SUPPORTED, VIN)

            fun of(type: Int): VehicleInfo? = ALL.firstOrNull { it.type == type }
        }
    }

    /** The service byte of a request to the vehicle; null for an adapter command. */
    val service: Int? get() = if (this is Adapter) null else wire.substring(0, 2).toInt(16)
}

/** Two upper-case hexadecimal digits of the low byte. */
internal fun hexByte(value: Int): String {
    val digits = "0123456789ABCDEF"
    return "" + digits[(value shr 4) and 0xF] + digits[value and 0xF]
}

/**
 * Second lock: judges a text by what an ELM327 would do with it, and admits it only when it is exactly one of the
 * commands of [CarCommand].
 *
 * The adapter "is not case-sensitive" and "ignores space characters and all control characters", and a carriage
 * return ends a command (data sheet ELM327DSI, pages 7–8). So "0 4", "at sh 7e0" and "01 0C\r04" are judged as
 * what they would become. Space characters are removed here the same way; every other character outside the
 * letters, digits and "@" refuses the whole text, because a control character can hide or split a command.
 *
 * [admit] is used twice: [CarAdapterSession] passes every command through it immediately before a write, and
 * anything that ever turns free text (a model's proposal, a typed line) into a command has to go through it.
 */
object CarCommandGuard {
    /** The longest allowed command is six characters ("02xx00"); spaces between the digits are tolerated. */
    const val MAX_RAW_CHARS = 32

    enum class Refusal {
        EMPTY, TOO_LONG, FOREIGN_CHARACTER, ADAPTER_COMMAND, NOT_HEX, FORM, CLEARS_FAULTS, CONTROLS_VEHICLE,
        SESSION_OR_WRITE, MANUFACTURER_READ, TEST_RESULTS, INFO_TYPE, UNKNOWN_SERVICE
    }

    sealed interface Admission {
        data class Allowed(val command: CarCommand) : Admission
        data class Refused(val kind: Refusal, val message: String) : Admission
    }

    fun admit(raw: String): Admission {
        if (raw.length > MAX_RAW_CHARS) return refused(Refusal.TOO_LONG)
        val text = StringBuilder(raw.length)
        for (char in raw) {
            when {
                char == ' ' -> Unit
                char in '0'..'9' || char in 'A'..'Z' || char == '@' -> text.append(char)
                char in 'a'..'z' -> text.append(char - 32)
                else -> return refused(Refusal.FOREIGN_CHARACTER)
            }
        }
        // A carriage return alone makes the adapter repeat its last command (data sheet page 8).
        if (text.isEmpty()) return refused(Refusal.EMPTY)
        val wire = text.toString()
        if (wire.startsWith("AT")) {
            val known = CarCommand.Adapter.ALL.firstOrNull { it.wire == wire }
            return if (known != null) Admission.Allowed(known) else refused(Refusal.ADAPTER_COMMAND)
        }
        if (wire.any { !(it in '0'..'9' || it in 'A'..'F') }) return refused(Refusal.NOT_HEX)
        // An odd count is also what a trailing "number of responses" digit produces (data sheet page 31); the
        // data sheet warns that a wrong digit there "might cause problems", so the form is not used at all.
        if (wire.length % 2 != 0) return refused(Refusal.FORM)
        val bytes = wire.chunked(2).map { it.toInt(16) }
        val service = bytes[0]
        return when (service) {
            0x01 -> if (bytes.size == 2) allowed(CarCommand.LiveData.of(bytes[1])) else refused(Refusal.FORM)
            0x02 -> if (bytes.size == 3 && bytes[2] == 0) allowed(CarCommand.FreezeFrame.of(bytes[1])) else refused(Refusal.FORM)
            0x03, 0x07, 0x0A -> if (bytes.size == 1) allowed(CarCommand.Faults.of(service)) else refused(Refusal.FORM)
            0x09 -> when {
                bytes.size != 2 -> refused(Refusal.FORM)
                else -> CarCommand.VehicleInfo.of(bytes[1])?.let { Admission.Allowed(it) } ?: refused(Refusal.INFO_TYPE)
            }
            // The grouping below only chooses the wording of the refusal. Whatever is not one of the four cases
            // above is refused in every group.
            0x04, 0x14 -> refused(Refusal.CLEARS_FAULTS)
            0x08, 0x2F, 0x30, 0x31, 0x32 -> refused(Refusal.CONTROLS_VEHICLE)
            0x05, 0x06 -> refused(Refusal.TEST_RESULTS)
            0x10, 0x11, 0x27, 0x28, 0x29, 0x2C, 0x2E, 0x34, 0x35, 0x36, 0x37, 0x38, 0x3B, 0x3D, 0x3E,
            0x83, 0x84, 0x85, 0x86, 0x87 -> refused(Refusal.SESSION_OR_WRITE)
            0x12, 0x13, 0x17, 0x18, 0x19, 0x1A, 0x21, 0x22, 0x23, 0x24, 0x2A -> refused(Refusal.MANUFACTURER_READ)
            else -> refused(Refusal.UNKNOWN_SERVICE)
        }
    }

    /** German sentence for the owner. It never repeats the refused text itself. */
    fun message(kind: Refusal): String = when (kind) {
        Refusal.EMPTY -> "Abgewiesen: Ein leerer Befehl ließe den Stecker seinen letzten Befehl wiederholen."
        Refusal.TOO_LONG -> "Abgewiesen: Der Text ist länger als jede freigegebene Leseabfrage."
        Refusal.FOREIGN_CHARACTER -> "Abgewiesen: Der Text enthält Zeichen, die einen Befehl verstecken oder teilen können."
        Refusal.ADAPTER_COMMAND -> "Abgewiesen: Dieser Stecker-Befehl ist nicht freigegeben. Freigegeben sind nur " +
            CarCommand.Adapter.ALL.joinToString(", ") { it.wire } + "."
        Refusal.NOT_HEX -> "Abgewiesen: Eine Abfrage ans Fahrzeug besteht nur aus Hexadezimalziffern."
        Refusal.FORM -> "Abgewiesen: Die Form passt zu keiner freigegebenen Leseabfrage (genau ein Wert je Abfrage, " +
            "keine angehängte Antwortzahl)."
        Refusal.CLEARS_FAULTS -> "Abgewiesen: Dieser Dienst löscht Fehlerspeicher, Standbild und Prüfbereitschaften. " +
            "Der Lesezugriff hat dafür keinen Befehl."
        Refusal.CONTROLS_VEHICLE -> "Abgewiesen: Dieser Dienst steuert Bauteile oder startet Abläufe im Fahrzeug " +
            "(Stellglied-Test). Der Lesezugriff hat dafür keinen Befehl."
        Refusal.SESSION_OR_WRITE -> "Abgewiesen: Dieser Dienst schreibt, codiert, entsperrt oder wechselt die " +
            "Diagnose-Sitzung. Der Lesezugriff hat dafür keinen Befehl."
        Refusal.MANUFACTURER_READ -> "Abgewiesen: Herstellereigene Leseabfragen sind nicht freigegeben, solange ihre " +
            "Formeln für dieses Fahrzeug nicht geprüft sind."
        Refusal.TEST_RESULTS -> "Abgewiesen: Prüfergebnisse (Dienst 05 und 06) sind in dieser Stufe nicht freigegeben."
        Refusal.INFO_TYPE -> "Abgewiesen: Von den Fahrzeug-Angaben sind nur die Liste und die Fahrgestellnummer freigegeben."
        Refusal.UNKNOWN_SERVICE -> "Abgewiesen: unbekannter Dienst. Freigegeben sind nur die Lesedienste 01, 02, 03, 07, 09 und 0A."
    }

    private fun allowed(command: CarCommand?): Admission =
        if (command != null) Admission.Allowed(command) else refused(Refusal.FORM)

    private fun refused(kind: Refusal): Admission = Admission.Refused(kind, message(kind))
}
