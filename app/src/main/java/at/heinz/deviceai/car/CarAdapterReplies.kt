package at.heinz.deviceai.car

/**
 * What an ELM327-type adapter says besides data. The wording of each message and its meaning are from the section
 * "Error Messages and Alerts" of the ELM327 data sheet ELM327DSI (v2.0), pages 78–80; "OK" and "?" from pages 7–9,
 * "SEARCHING..." from page 30.
 */
enum class ElmStatus {
    OK,
    /** "?": "the standard response for a misunderstood command". */
    NOT_UNDERSTOOD,
    /** "NO DATA": no response from the vehicle within the adapter's timeout, or the request is not supported. */
    NO_DATA,
    SEARCHING,
    /** "UNABLE TO CONNECT": all protocols tried, none found – "or … as simple as forgetting to turn the ignition key on". */
    UNABLE_TO_CONNECT,
    CAN_ERROR,
    BUS_ERROR,
    BUS_BUSY,
    BUS_INIT_ERROR,
    /** "BUFFER FULL": the adapter's transmit buffer overflowed, data was lost. */
    BUFFER_FULL,
    /** "DATA ERROR" or a line marked "<DATA ERROR". */
    DATA_ERROR,
    /** A line marked "<RX ERROR". */
    RX_ERROR,
    FEEDBACK_ERROR,
    /** "STOPPED": the adapter was interrupted by a character sent before its prompt. */
    STOPPED,
    /** "ERRxx": internal error of the adapter. */
    INTERNAL_ERROR,
    /** "LV RESET": the adapter went through a full reset after a supply dip; all settings are back to default. */
    LOW_VOLTAGE_RESET,
    ACTIVITY_ALERT,
    LOW_POWER_ALERT,
}

/**
 * One complete reply of the adapter: everything between a command and the next prompt character.
 * [lines]: what is neither a status nor the echo of the command, trimmed, in the order received.
 * [oversized]: the reply broke a limit and was not read at all – nothing of it is used.
 */
data class ElmReply(val statuses: Set<ElmStatus>, val lines: List<String>, val oversized: Boolean = false) {
    /** The lines that consist of hexadecimal digits only, without spaces and in upper case. */
    fun hexLines(): List<String> = lines.mapNotNull { line ->
        val compact = line.filter { it != ' ' }
        if (compact.isNotEmpty() && compact.all { it in '0'..'9' || it in 'A'..'F' || it in 'a'..'f' }) compact.uppercase() else null
    }

    /** Lines that are not hexadecimal data. In a reply to a vehicle request they should not exist. */
    fun otherLines(): List<String> = lines.filter { line ->
        val compact = line.filter { it != ' ' }
        compact.isEmpty() || compact.any { !(it in '0'..'9' || it in 'A'..'F' || it in 'a'..'f') }
    }
}

object ElmReplies {
    const val MAX_CHARS = 8_192
    const val MAX_LINES = 96
    /** The longest regular line is a CAN frame with a 29-bit identifier and spaces: 35 characters. */
    const val MAX_LINE_CHARS = 96

    private val INTERNAL_ERROR = Regex("ERR\\d\\d")

    /**
     * Reads the text of one reply (without the prompt). [sent]: the command this answers; its echo, which an
     * adapter prints until "echo off" has taken effect, is dropped.
     *
     * "Responses from the ELM327 are terminated with a single carriage return character and, optionally, a linefeed
     * character"; a byte of value 00 may occasionally be inserted and has to be ignored (data sheet pages 7–8).
     * Characters outside printable ASCII are dropped: they are noise (for example from a wrong serial speed).
     */
    fun parse(text: String, sent: String? = null): ElmReply {
        if (text.length > MAX_CHARS) return ElmReply(emptySet(), emptyList(), oversized = true)
        val statuses = LinkedHashSet<ElmStatus>()
        val lines = ArrayList<String>()
        val echo = sent?.filter { it != ' ' }?.uppercase()
        var first = true
        var count = 0
        for (raw in text.split('\r', '\n')) {
            val line = raw.filter { it in ' '..'~' }.trim()
            if (line.isEmpty()) continue
            if (line.length > MAX_LINE_CHARS || ++count > MAX_LINES) return ElmReply(emptySet(), emptyList(), oversized = true)
            if (first) {
                first = false
                if (echo != null && line.filter { it != ' ' }.uppercase() == echo) continue
            }
            classify(line, statuses, lines)
        }
        return ElmReply(statuses, lines)
    }

    private fun classify(line: String, statuses: MutableSet<ElmStatus>, lines: MutableList<String>) {
        val upper = line.uppercase()
        when {
            upper == "OK" -> statuses += ElmStatus.OK
            upper == "?" -> statuses += ElmStatus.NOT_UNDERSTOOD
            upper == "NO DATA" -> statuses += ElmStatus.NO_DATA
            upper.startsWith("SEARCHING") -> {
                statuses += ElmStatus.SEARCHING
                // An adapter that sends no line end after the dots: what follows is judged as a line of its own.
                val rest = line.substring("SEARCHING".length).trimStart('.').trim()
                if (rest.isNotEmpty()) classify(rest, statuses, lines)
            }
            upper == "UNABLE TO CONNECT" -> statuses += ElmStatus.UNABLE_TO_CONNECT
            upper == "CAN ERROR" -> statuses += ElmStatus.CAN_ERROR
            upper == "BUS ERROR" -> statuses += ElmStatus.BUS_ERROR
            upper == "BUS BUSY" -> statuses += ElmStatus.BUS_BUSY
            // "BUS INIT: ...ERROR"; "BUS INIT: OK" carries no information of its own.
            upper.startsWith("BUS INIT") -> if (upper.contains("ERROR")) statuses += ElmStatus.BUS_INIT_ERROR
            upper == "BUFFER FULL" -> statuses += ElmStatus.BUFFER_FULL
            // The adapter "still shows you what it received" in a marked line; a marked line is never used as data.
            upper == "DATA ERROR" || upper.endsWith("<DATA ERROR") -> statuses += ElmStatus.DATA_ERROR
            upper.endsWith("<RX ERROR") -> statuses += ElmStatus.RX_ERROR
            upper == "FB ERROR" -> statuses += ElmStatus.FEEDBACK_ERROR
            upper == "STOPPED" -> statuses += ElmStatus.STOPPED
            INTERNAL_ERROR.matches(upper) -> statuses += ElmStatus.INTERNAL_ERROR
            upper == "LV RESET" -> statuses += ElmStatus.LOW_VOLTAGE_RESET
            upper == "ACT ALERT" || upper == "!ACT ALERT" -> statuses += ElmStatus.ACTIVITY_ALERT
            upper == "LP ALERT" || upper == "!LP ALERT" -> statuses += ElmStatus.LOW_POWER_ALERT
            else -> lines += line
        }
    }
}

/** One complete diagnostic message of one control unit. [ecu]: its CAN identifier (7E8 … or 18DAF1xx). */
data class EcuMessage(val ecu: Int, val payload: List<Int>) {
    /** "7E8" for an 11-bit identifier, eight digits for a 29-bit one. */
    val ecuLabel: String get() = if (ecu <= 0x7FF) ecu.toString(16).uppercase().padStart(3, '0') else ecu.toString(16).uppercase().padStart(8, '0')
}

/** Why a line of frames could not be used. A flaw never makes up data: the affected message is simply missing. */
enum class CanFlaw {
    /** Not "identifier + 1…8 bytes" in hexadecimal digits. */
    LINE_FORMAT,
    /** A frame from an identifier outside the legislated response range. It is ignored. */
    FOREIGN_SENDER,
    /** The first nibble of the frame is none of single (0), first (1), consecutive (2) or flow-control (3). */
    FRAME_TYPE,
    /** A length that the frame type cannot have. */
    LENGTH,
    /** Fewer bytes on the line than the frame announces. */
    SHORT_FRAME,
    /** A consecutive frame without a first frame before it. */
    STRAY_CONSECUTIVE,
    /** A consecutive frame with the wrong sequence number: one was lost or they arrived out of order. */
    SEQUENCE,
    /** A message that was announced but did not arrive completely. */
    UNFINISHED,
    /** A message announced longer than [CanResponses.MAX_PAYLOAD]. */
    TOO_LONG,
    /** More frames or messages than the limits allow; the rest was not read. */
    TOO_MANY,
}

data class CanAssembly(val messages: List<EcuMessage>, val flaws: List<CanFlaw>)

/**
 * Puts the frames of a reply (adapter setting "headers on") together into messages, separately for every control
 * unit that answered.
 *
 * Source for the frame layout – ELM327 data sheet ELM327DSI, pages 44–46: with headers on a line is the identifier
 * followed by the bytes of the frame ("7E8 10 13 49 04 01 35 36 30"); the first byte is the PCI byte: a single frame
 * "tells how many data bytes are to follow" (up to seven); a first frame carries a length of 12 bits; a consecutive
 * frame carries "a single hex digit 'sequence number'" that "goes from 0 to F then repeats"; frames of several
 * control units may be interleaved and have to be grouped by identifier. That the sequence starts at 1 after the
 * first frame, and that a message of seven bytes or less is a single frame, is from the description of ISO 15765-2
 * at en.wikipedia.org/wiki/ISO_15765-2 (read 2026-12-18; the standard itself is not freely available).
 *
 * Source for the response identifiers – same data sheet, page 43: "ISO15765-4 states that all responses will use IDs
 * in the range from 7E8 to 7EF"; for 29-bit identifiers "18 DA F1 XX where XX is the address of the ECU that is
 * sending the message … (this is the standard OBD response format)".
 */
object CanResponses {
    const val MAX_FRAMES = ElmReplies.MAX_LINES
    /** Far above the longest expected answer (a long list of trouble codes); the 12-bit field would allow 4095. */
    const val MAX_PAYLOAD = 1_024
    const val MAX_MESSAGES = 16

    private class Pending(val total: Int, val data: ArrayList<Int>, var next: Int, var discard: Boolean)

    /** [identifierDigits]: 3 for an 11-bit identifier (protocols 6 and 8), 8 for a 29-bit one (protocols 7 and 9). */
    fun assemble(hexLines: List<String>, identifierDigits: Int): CanAssembly {
        require(identifierDigits == 3 || identifierDigits == 8) { "identifier digits" }
        val messages = ArrayList<EcuMessage>()
        val flaws = ArrayList<CanFlaw>()
        val open = LinkedHashMap<Int, Pending>()
        var frames = 0
        fun finished(ecu: Int, payload: List<Int>): Boolean {
            if (messages.size >= MAX_MESSAGES) { flaws += CanFlaw.TOO_MANY; return false }
            messages += EcuMessage(ecu, payload)
            return true
        }
        for (line in hexLines) {
            if (++frames > MAX_FRAMES) { flaws += CanFlaw.TOO_MANY; break }
            val digits = line.length - identifierDigits
            if (digits < 2 || digits % 2 != 0 || digits > 16 || line.any { !(it in '0'..'9' || it in 'A'..'F') }) {
                flaws += CanFlaw.LINE_FORMAT
                continue
            }
            val ecu = line.substring(0, identifierDigits).toLong(16)
            if (!isObdResponder(ecu, identifierDigits)) { flaws += CanFlaw.FOREIGN_SENDER; continue }
            val id = ecu.toInt()
            val bytes = line.substring(identifierDigits).chunked(2).map { it.toInt(16) }
            val pci = bytes[0]
            when (pci shr 4) {
                0 -> {
                    val length = pci and 0xF
                    when {
                        length == 0 || length > 7 -> flaws += CanFlaw.LENGTH
                        bytes.size < 1 + length -> flaws += CanFlaw.SHORT_FRAME
                        else -> {
                            // A new message while one is still open: the open one will never be completed.
                            if (open.remove(id)?.discard == false) flaws += CanFlaw.UNFINISHED
                            if (!finished(id, bytes.subList(1, 1 + length).toList())) return CanAssembly(messages, flaws)
                        }
                    }
                }
                1 -> {
                    if (open.remove(id)?.discard == false) flaws += CanFlaw.UNFINISHED
                    if (bytes.size < 8) { flaws += CanFlaw.SHORT_FRAME; continue }
                    val total = ((pci and 0xF) shl 8) or bytes[1]
                    when {
                        // Seven bytes or fewer would have been a single frame.
                        total < 8 -> flaws += CanFlaw.LENGTH
                        total > MAX_PAYLOAD -> {
                            flaws += CanFlaw.TOO_LONG
                            // Its consecutive frames are swallowed without a flaw of their own.
                            open[id] = Pending(total, ArrayList(), 1, discard = true)
                        }
                        else -> open[id] = Pending(total, ArrayList(bytes.subList(2, 8)), 1, discard = false)
                    }
                }
                2 -> {
                    val pending = open[id]
                    if (pending == null) { flaws += CanFlaw.STRAY_CONSECUTIVE; continue }
                    if (pending.discard) continue
                    if ((pci and 0xF) != pending.next) { flaws += CanFlaw.SEQUENCE; pending.discard = true; continue }
                    val missing = pending.total - pending.data.size
                    val carried = bytes.size - 1
                    // Only the last frame of a message may carry fewer than seven bytes.
                    if (carried < minOf(missing, 7)) { flaws += CanFlaw.SHORT_FRAME; pending.discard = true; continue }
                    pending.data.addAll(bytes.subList(1, 1 + minOf(missing, 7)))
                    pending.next = (pending.next + 1) and 0xF
                    if (pending.data.size == pending.total) {
                        open.remove(id)
                        if (!finished(id, pending.data.toList())) return CanAssembly(messages, flaws)
                    }
                }
                // Flow control comes from the adapter itself and is normally not shown; it carries no data.
                3 -> Unit
                else -> flaws += CanFlaw.FRAME_TYPE
            }
        }
        open.values.forEach { if (!it.discard) flaws += CanFlaw.UNFINISHED }
        return CanAssembly(messages, flaws)
    }

    fun isObdResponder(identifier: Long, identifierDigits: Int): Boolean =
        if (identifierDigits == 3) identifier in 0x7E8L..0x7EFL else identifier in 0x18DAF100L..0x18DAF1FFL
}
