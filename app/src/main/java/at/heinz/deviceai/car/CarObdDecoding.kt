package at.heinz.deviceai.car

import java.util.Locale

/**
 * Where the decoding rules of this file come from. The standards themselves (SAE J1979, ISO 15031-5, ISO 14229)
 * are sold, not published; they were not opened. Every rule therefore names the freely readable place it was
 * taken from, and rules for which no such place was found are not implemented at all.
 */
object CarSources {
    /** Table "Service 01" and the sections below it; a tertiary source for SAE J1979. */
    const val J1979_TABLE = "SAE J1979 nach der Tabelle en.wikipedia.org/wiki/OBD-II_PIDs (gelesen 18.12.2026); Norm selbst nicht geöffnet"
    /** The data sheet works two examples through: coolant 7B → 83 °C and engine speed 1A F8 → 1726 rpm (pages 30–31). */
    const val J1979_TABLE_AND_ELM = "$J1979_TABLE; dazu Rechenbeispiel im ELM327-Datenblatt ELM327DSI, S. 30–31"
    const val ELM_DATA_SHEET = "ELM327-Datenblatt ELM327DSI (v2.0), Elm Electronics"
    /** Which state of a readiness bit means "not complete" is not said in the table; taken from an open implementation. */
    const val READINESS_POLARITY = "$J1979_TABLE; Bit gesetzt = Prüfung noch nicht abgeschlossen nach python-OBD, obd/decoders.py (nur gelesen)"
    const val NEGATIVE_CODES = "ISO 14229 nach en.wikipedia.org/wiki/Unified_Diagnostic_Services (gelesen 18.12.2026); Norm selbst nicht geöffnet"
}

/** What one control unit answered to one request. */
sealed interface ObdAnswer {
    val ecu: Int

    /** [values]: the data bytes after the service byte, the identifier and (service 02) the frame number. */
    data class Positive(override val ecu: Int, val values: List<Int>) : ObdAnswer

    /** "7F, service, code": the control unit declined. */
    data class Negative(override val ecu: Int, val code: Int) : ObdAnswer
}

/**
 * The messages of a reply sorted by what they are to the request.
 * [pending]: control units that only said "response pending" and never answered.
 * [foreign]: messages that answer something else; they are counted and never decoded.
 */
data class ObdAnswers(
    val positive: List<ObdAnswer.Positive>,
    val negative: List<ObdAnswer.Negative>,
    val pending: Set<Int>,
    val foreign: Int,
)

object ObdResponses {
    private const val NEGATIVE = 0x7F
    private const val RESPONSE_PENDING = 0x78

    /**
     * A positive answer repeats the request: "the 41 … signifies a response from a mode 01 request (01 + 40 = 41),
     * while the second number (00) repeats the PID number requested" (ELM327 data sheet, page 30). An answer that
     * does not repeat exactly what was asked is foreign. Per control unit the first answer counts.
     */
    fun sort(command: CarCommand, messages: List<EcuMessage>): ObdAnswers {
        val service = command.service ?: return ObdAnswers(emptyList(), emptyList(), emptySet(), messages.size)
        val head = command.wire.substring(2).chunked(2).map { it.toInt(16) }
        val positive = ArrayList<ObdAnswer.Positive>()
        val negative = ArrayList<ObdAnswer.Negative>()
        val waiting = LinkedHashSet<Int>()
        var foreign = 0
        for (message in messages) {
            val payload = message.payload
            val answered = positive.any { it.ecu == message.ecu } || negative.any { it.ecu == message.ecu }
            when {
                payload.size == 3 && payload[0] == NEGATIVE && payload[1] == service ->
                    if (payload[2] == RESPONSE_PENDING) waiting += message.ecu
                    else if (answered) foreign++
                    else negative += ObdAnswer.Negative(message.ecu, payload[2])
                payload.size >= 1 + head.size && payload[0] == service + 0x40 && payload.subList(1, 1 + head.size) == head ->
                    if (answered) foreign++
                    else positive += ObdAnswer.Positive(message.ecu, payload.subList(1 + head.size, payload.size).toList())
                else -> foreign++
            }
        }
        val settled = positive.map { it.ecu } + negative.map { it.ecu }
        return ObdAnswers(positive, negative, waiting - settled.toSet(), foreign)
    }

    /** German wording of a negative response code. Source: [CarSources.NEGATIVE_CODES]. */
    fun negativeMeaning(code: Int): String = when (code) {
        0x10 -> "allgemein abgelehnt"
        0x11 -> "Dienst wird nicht unterstützt"
        0x12 -> "Unterfunktion wird nicht unterstützt"
        0x13 -> "Länge oder Form der Anfrage falsch"
        0x21 -> "Steuergerät beschäftigt"
        0x22 -> "Bedingungen nicht erfüllt"
        0x31 -> "Anfrage außerhalb des Bereichs"
        0x33 -> "Sicherheitszugriff verweigert"
        RESPONSE_PENDING -> "Antwort steht noch aus"
        else -> "Ablehnungscode " + hexByte(code)
    }
}

/**
 * Support bitmaps (service 01 and 09, identifiers 00, 20, 40 …): "4 bytes of data (big-endian). Each bit, from MSB
 * to LSB, represents one of the next 32 PIDs". Source: [CarSources.J1979_TABLE], section "Service 01 PID 00", with
 * the worked example BE1FA813; the data sheet shows the same answer form on page 30.
 */
object ObdSupport {
    val RANGES: List<Int> = listOf(0x00, 0x20, 0x40, 0x60, 0x80, 0xA0, 0xC0, 0xE0)

    /** The supported identifiers [base]+1 … [base]+0x20, or null when [values] are not exactly the four bytes. */
    fun decode(base: Int, values: List<Int>): Set<Int>? {
        if (base !in RANGES || values.size != 4 || values.any { it !in 0..0xFF }) return null
        val supported = sortedSetOf<Int>()
        for (bit in 0 until 32) {
            val identifier = base + bit + 1
            if (identifier <= 0xFF && (values[bit / 8] shr (7 - bit % 8)) and 1 == 1) supported += identifier
        }
        return supported
    }

    /** The next bitmap to ask for: the last bit of a bitmap says whether the following one exists. */
    fun next(base: Int, supported: Set<Int>): Int? = (base + 0x20).takeIf { it in RANGES && it in supported }
}

/**
 * The current values that are decoded. Each carries its formula as text and its source; A and B are the first and
 * second data byte. Identifiers without an entry are reported as supported or not, and never decoded.
 */
enum class LivePid(
    val pid: Int,
    val label: String,
    val unit: String,
    val bytes: Int,
    val formula: String,
    val decimals: Int,
    val source: String,
    private val compute: (Int, Int) -> Double,
) {
    ENGINE_LOAD(0x04, "Motorlast (berechnet)", "%", 1, "A · 100 / 255", 1, CarSources.J1979_TABLE, { a, _ -> a * 100.0 / 255.0 }),
    COOLANT_TEMPERATURE(0x05, "Kühlmitteltemperatur", "°C", 1, "A − 40", 0, CarSources.J1979_TABLE_AND_ELM, { a, _ -> a - 40.0 }),
    INTAKE_PRESSURE(0x0B, "Saugrohrdruck (absolut)", "kPa", 1, "A", 0, CarSources.J1979_TABLE, { a, _ -> a.toDouble() }),
    ENGINE_SPEED(0x0C, "Drehzahl", "1/min", 2, "(256 · A + B) / 4", 0, CarSources.J1979_TABLE_AND_ELM, { a, b -> (256 * a + b) / 4.0 }),
    VEHICLE_SPEED(0x0D, "Geschwindigkeit", "km/h", 1, "A", 0, CarSources.J1979_TABLE, { a, _ -> a.toDouble() }),
    INTAKE_AIR_TEMPERATURE(0x0F, "Ansauglufttemperatur", "°C", 1, "A − 40", 0, CarSources.J1979_TABLE, { a, _ -> a - 40.0 }),
    AIR_FLOW(0x10, "Luftmasse", "g/s", 2, "(256 · A + B) / 100", 2, CarSources.J1979_TABLE, { a, b -> (256 * a + b) / 100.0 }),
    THROTTLE(0x11, "Drosselklappe", "%", 1, "A · 100 / 255", 1, CarSources.J1979_TABLE, { a, _ -> a * 100.0 / 255.0 }),
    RUN_TIME(0x1F, "Laufzeit seit Motorstart", "s", 2, "256 · A + B", 0, CarSources.J1979_TABLE, { a, b -> (256 * a + b).toDouble() }),
    DISTANCE_WITH_LAMP(0x21, "Weg mit Kontrollleuchte", "km", 2, "256 · A + B", 0, CarSources.J1979_TABLE, { a, b -> (256 * a + b).toDouble() }),
    RAIL_PRESSURE(0x23, "Raildruck (relativ)", "kPa", 2, "10 · (256 · A + B)", 0, CarSources.J1979_TABLE, { a, b -> 10.0 * (256 * a + b) }),
    COMMANDED_EGR(0x2C, "Abgasrückführung (Soll)", "%", 1, "A · 100 / 255", 1, CarSources.J1979_TABLE, { a, _ -> a * 100.0 / 255.0 }),
    FUEL_LEVEL(0x2F, "Tankfüllstand", "%", 1, "A · 100 / 255", 1, CarSources.J1979_TABLE, { a, _ -> a * 100.0 / 255.0 }),
    WARM_UPS_SINCE_CLEAR(0x30, "Warmläufe seit dem Löschen", "", 1, "A", 0, CarSources.J1979_TABLE, { a, _ -> a.toDouble() }),
    DISTANCE_SINCE_CLEAR(0x31, "Strecke seit dem Löschen", "km", 2, "256 · A + B", 0, CarSources.J1979_TABLE, { a, b -> (256 * a + b).toDouble() }),
    BAROMETRIC_PRESSURE(0x33, "Luftdruck", "kPa", 1, "A", 0, CarSources.J1979_TABLE, { a, _ -> a.toDouble() }),
    MODULE_VOLTAGE(0x42, "Spannung am Steuergerät", "V", 2, "(256 · A + B) / 1000", 2, CarSources.J1979_TABLE, { a, b -> (256 * a + b) / 1000.0 }),
    RELATIVE_THROTTLE(0x45, "Drosselklappe (relativ)", "%", 1, "A · 100 / 255", 1, CarSources.J1979_TABLE, { a, _ -> a * 100.0 / 255.0 }),
    AMBIENT_TEMPERATURE(0x46, "Außentemperatur", "°C", 1, "A − 40", 0, CarSources.J1979_TABLE, { a, _ -> a - 40.0 }),
    ACCELERATOR_PEDAL(0x49, "Fahrpedal (Geber D)", "%", 1, "A · 100 / 255", 1, CarSources.J1979_TABLE, { a, _ -> a * 100.0 / 255.0 }),
    TIME_WITH_LAMP(0x4D, "Zeit mit Kontrollleuchte", "min", 2, "256 · A + B", 0, CarSources.J1979_TABLE, { a, b -> (256 * a + b).toDouble() }),
    TIME_SINCE_CLEAR(0x4E, "Laufzeit seit dem Löschen", "min", 2, "256 · A + B", 0, CarSources.J1979_TABLE, { a, b -> (256 * a + b).toDouble() }),
    OIL_TEMPERATURE(0x5C, "Motoröltemperatur", "°C", 1, "A − 40", 0, CarSources.J1979_TABLE, { a, _ -> a - 40.0 }),
    FUEL_RATE(0x5E, "Kraftstoffdurchsatz", "l/h", 2, "(256 · A + B) / 20", 2, CarSources.J1979_TABLE, { a, b -> (256 * a + b) / 20.0 });

    /** The value, or null when [values] are not exactly the bytes this identifier returns. Nothing is guessed. */
    fun decode(values: List<Int>): Double? {
        if (values.size != bytes || values.any { it !in 0..0xFF }) return null
        return compute(values[0], if (bytes == 2) values[1] else 0)
    }

    /** "83 °C", "12,58 V": the value with this identifier's number of decimals and its unit. */
    fun text(value: Double): String = (CarNumbers.plain(value, decimals) + " " + unit).trim()

    companion object {
        private val BY_PID = entries.associateBy { it.pid }

        fun of(pid: Int): LivePid? = BY_PID[pid]

        /**
         * Identifiers that matter for a diesel with particulate filter and are named in the table, but whose byte
         * layout the table does not give completely. They are shown by name when the vehicle reports them and are
         * NOT decoded.
         */
        val NAMED_ONLY: Map<Int, String> = mapOf(
            0x7A to "Partikelfilter: Differenzdruck",
            0x7B to "Partikelfilter",
            0x7C to "Partikelfilter: Temperatur",
            0x83 to "NOx-Sensor",
            0x85 to "NOx-Reagenz (SCR-System)")
    }
}

/** One decoded current value of one control unit. */
data class LiveReading(val pid: LivePid, val ecu: Int, val value: Double) {
    val text: String get() = pid.text(value)
}

/** Plain figures for reports: a comma as the decimal mark, no grouping, never "-0". */
object CarNumbers {
    fun plain(value: Double, decimals: Int): String {
        val text = String.format(Locale.ROOT, "%." + decimals.coerceIn(0, 3) + "f", value)
        val unsigned = text.trimStart('-')
        val zero = unsigned.all { it == '0' || it == '.' }
        return (if (text.startsWith("-") && !zero) "-" else "") + unsigned.replace('.', ',')
    }
}

/** One readiness test of the monitor status. */
data class ReadinessTest(val name: String, val available: Boolean, val complete: Boolean)

/**
 * Service 01, identifier 01: "monitor status since DTCs cleared".
 * [lampOn]: the malfunction indicator lamp is commanded on. [codeCount]: number of confirmed emission-related codes.
 */
data class MonitorStatus(val lampOn: Boolean, val codeCount: Int, val compressionIgnition: Boolean, val tests: List<ReadinessTest>) {
    /** The tests this engine has and that have not run to completion since the codes were last cleared. */
    val open: List<String> get() = tests.filter { it.available && !it.complete }.map { it.name }
}

/**
 * Bit layout from [CarSources.J1979_TABLE], section "Service 01 PID 01": A7 lamp, A6–A0 number of codes; B3 engine
 * type (1 = compression ignition); availability in B2–B0 and C7–C0, completeness in B6–B4 and D7–D0. The lamp bit
 * and the count are also worked through in the ELM327 data sheet, page 32 ("81" = lamp on, one code).
 * Polarity of the completeness bits: [CarSources.READINESS_POLARITY].
 */
object ObdMonitors {
    private val COMMON = listOf("Bauteile" to 2, "Kraftstoffsystem" to 1, "Verbrennungsaussetzer" to 0)
    private val COMPRESSION = listOf("Abgasrückführung/Ventilsteuerung" to 7, "Partikelfilter" to 6, "Abgassensor" to 5,
        "Ladedruck" to 3, "NOx/SCR" to 1, "NMHC-Katalysator" to 0)
    private val SPARK = listOf("Abgasrückführung/Ventilsteuerung" to 7, "Lambdasonden-Heizung" to 6, "Lambdasonde" to 5,
        "Partikelfilter (Benzin)" to 4, "Sekundärluft" to 3, "Tankentlüftung" to 2, "Beheizter Katalysator" to 1, "Katalysator" to 0)

    fun decode(values: List<Int>): MonitorStatus? {
        if (values.size != 4 || values.any { it !in 0..0xFF }) return null
        val (a, b, c, d) = values
        val compression = (b shr 3) and 1 == 1
        val tests = ArrayList<ReadinessTest>()
        COMMON.forEach { (name, bit) -> tests += ReadinessTest(name, (b shr bit) and 1 == 1, (b shr (bit + 4)) and 1 == 0) }
        (if (compression) COMPRESSION else SPARK).forEach { (name, bit) ->
            tests += ReadinessTest(name, (c shr bit) and 1 == 1, (d shr bit) and 1 == 0)
        }
        return MonitorStatus(lampOn = a and 0x80 != 0, codeCount = a and 0x7F, compressionIgnition = compression, tests = tests)
    }
}

/** One trouble code as a control unit reported it. No description text is attached: the code is the finding. */
data class FaultCode(val code: String, val ecu: Int, val kind: CarCommand.Faults.Kind)

/**
 * Trouble codes of services 03, 07 and 0A on CAN.
 *
 * Source – ELM327 data sheet ELM327DSI, page 32: the bytes "have to be read in pairs", codes 0000 are filler; the
 * first hex digit is replaced by two characters after the table reproduced in [family] (0 → P0 … F → U3); on CAN
 * the answer "adds an extra data byte (in the second position), showing how many data items (DTCs) are to follow".
 * The same coding (two bits category, fourteen bits number) is in [CarSources.J1979_TABLE], section "Service 03",
 * with the example C158 → U0158.
 */
object ObdFaults {
    private const val LETTERS = "PCBU"
    private const val HEX = "0123456789ABCDEF"

    /**
     * [values]: the bytes after the service byte – the count, then two bytes per code. Null when count and bytes
     * contradict each other; a list that cannot be trusted is not shown in part.
     */
    fun decode(values: List<Int>): List<String>? {
        if (values.isEmpty() || values.any { it !in 0..0xFF }) return null
        val count = values[0]
        val rest = values.subList(1, values.size)
        if (rest.size < 2 * count) return null
        if (rest.subList(2 * count, rest.size).any { it != 0 }) return null
        val codes = ArrayList<String>()
        for (index in 0 until count) {
            val high = rest[2 * index]
            val low = rest[2 * index + 1]
            if (high == 0 && low == 0) continue
            codes += code(high, low)
        }
        return codes
    }

    fun code(high: Int, low: Int): String = "" + LETTERS[(high shr 6) and 3] + HEX[(high shr 4) and 3] +
        HEX[high and 0xF] + HEX[(low shr 4) and 0xF] + HEX[low and 0xF]

    /** The group of a code after the data sheet's table, in German. Null for anything that is not a code. */
    fun family(code: String): String? {
        if (code.length != 5 || code[0] !in LETTERS || code[1] !in "0123" || code.drop(2).any { it !in HEX }) return null
        val area = when (code[0]) { 'P' -> "Antrieb"; 'C' -> "Fahrwerk"; 'B' -> "Karosserie"; else -> "Netzwerk" }
        val origin = when (code.substring(0, 2)) {
            "P0", "P2", "C0", "B0", "U0" -> "genormt"
            "P3" -> "gemeinsam festgelegt"
            "C3", "B3", "U3" -> "reserviert"
            else -> "herstellereigen"
        }
        return "$area, $origin"
    }
}

/**
 * A vehicle identification number. It identifies one car and therefore its keeper: [toString] and every report use
 * [masked]; the full text is only read where the owner asked for exactly that.
 */
class Vin internal constructor(val full: String) {
    /** World manufacturer identifier: the first three characters. */
    val maker: String get() = full.substring(0, 3)
    val masked: String get() = maker + "…" + full.substring(13)

    override fun equals(other: Any?): Boolean = other is Vin && other.full == full
    override fun hashCode(): Int = full.hashCode()
    override fun toString(): String = masked
}

/**
 * Service 09, information type 02. Source – ELM327 data sheet ELM327DSI, page 44: after "49 02" the third byte
 * "tells the number of data items that are to follow (the vehicle can only have one VIN)", the remaining 17 bytes
 * are the characters in ASCII. [CarSources.J1979_TABLE], service 09: "17-char VIN, ASCII-encoded and left-padded
 * with null chars (0x00) if needed".
 */
object ObdVin {
    const val LENGTH = 17

    /** [values]: the bytes after "49 02". Null unless they are one item of exactly 17 capital letters and digits. */
    fun decode(values: List<Int>): Vin? {
        if (values.size < 1 + LENGTH || values[0] != 1) return null
        val characters = values.subList(1, values.size).dropWhile { it == 0 }
        if (characters.size != LENGTH) return null
        if (characters.any { !(it in '0'.code..'9'.code || it in 'A'.code..'Z'.code) }) return null
        return Vin(String(CharArray(LENGTH) { characters[it].toChar() }))
    }
}

/** One exhaust gas temperature sensor that the control unit reports as fitted. */
data class ExhaustTemperature(val bank: Int, val sensor: Int, val celsius: Double)

/**
 * Service 01, identifiers 78 (bank 1) and 79 (bank 2): nine bytes. The first says in its bits 0–3 which of the four
 * sensors are supported; the following four pairs are the temperatures, (256 · high + low) / 10 − 40 in °C. "Only
 * values for which the corresponding sensor is supported are meaningful." Source: [CarSources.J1979_TABLE], section
 * "Service 01 PID 78 and 79".
 */
object ObdExhaust {
    val PIDS: List<Int> = listOf(0x78, 0x79)

    fun decode(pid: Int, values: List<Int>): List<ExhaustTemperature>? {
        if (pid !in PIDS || values.size != 9 || values.any { it !in 0..0xFF }) return null
        val bank = pid - 0x77
        return (0 until 4).filter { (values[0] shr it) and 1 == 1 }.map { sensor ->
            ExhaustTemperature(bank, sensor + 1, (256 * values[1 + 2 * sensor] + values[2 + 2 * sensor]) / 10.0 - 40.0)
        }
    }
}

/** The two enumerated identifiers that describe the vehicle. Source: [CarSources.J1979_TABLE], "Enumerated PIDs". */
object ObdEnumerations {
    const val OBD_STANDARD_PID = 0x1C
    const val FUEL_TYPE_PID = 0x51

    /** Null for a value the table was not read for; the caller then shows the number, not a guess. */
    fun obdStandard(value: Int): String? = when (value) {
        1 -> "OBD-II (CARB)"
        2 -> "OBD (EPA)"
        3 -> "OBD und OBD-II"
        4 -> "OBD-I"
        5 -> "nicht OBD-konform"
        6 -> "EOBD (Europa)"
        7 -> "EOBD und OBD-II"
        8 -> "EOBD und OBD"
        9 -> "EOBD, OBD und OBD-II"
        10 -> "JOBD (Japan)"
        11 -> "JOBD und OBD-II"
        12 -> "JOBD und EOBD"
        13 -> "JOBD, EOBD und OBD-II"
        else -> null
    }

    fun fuelType(value: Int): String? = when (value) {
        1 -> "Benzin"
        2 -> "Methanol"
        3 -> "Ethanol"
        4 -> "Diesel"
        5 -> "Flüssiggas (LPG)"
        6 -> "Erdgas (CNG)"
        7 -> "Propan"
        8 -> "elektrisch"
        else -> null
    }
}
