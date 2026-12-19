package at.heinz.deviceai.smarthome

/** What the lane has to send for a command, or why this interface cannot do it. */
internal sealed interface SonyRequest {
    /** One or more 24-byte messages, sent in this order over one connection. */
    class Frames(val frames: List<ByteArray>) : SonyRequest
    data class Unsupported(val reason: String) : SonyRequest
}

/** One message from the television: the answer to a command ([notify] false) or an event it reports by itself. */
internal data class SonyMessage(val notify: Boolean, val command: String, val parameter: String) {
    val success: Boolean get() = parameter.all { it == '0' }
    val error: Boolean get() = parameter.all { it == 'F' }
    /** „Not found“ / „not available“, e.g. an input the television does not have. */
    val notFound: Boolean get() = parameter.all { it == 'N' }
    /** The decimal value of an answer that carries one (the volume); null for every other parameter. */
    val value: Int? get() = parameter.takeIf { text -> text.all { it in '0'..'9' } }?.trimStart('0')
        ?.let { if (it.isEmpty()) 0 else it.takeIf { digits -> digits.length <= 9 }?.toInt() }
}

/**
 * Sony's „Simple IP control“ for BRAVIA displays, written after Sony's own documentation
 * (https://pro-bravia.sony.net/remote-display-control/simple-ip-control/): the television listens on TCP 20060; a
 * message is always 24 bytes – `*S`, one type character (C control, E enquiry, A answer, N notify), a four-letter
 * command, 16 parameter characters and a line feed. The owner has to switch the interface on at the television
 * (remote device control and Simple IP control in its network settings).
 *
 * The documentation is written for Sony's professional displays; whether a given home television offers the same
 * setting is not known from it. Pure message code: nothing is connected here.
 */
internal object SonySimpleIpMessages {
    const val PORT = 20_060
    const val LENGTH = 24
    /** More than this in one read is not an answer to a command of this lane. */
    const val MAX_MESSAGES = 16

    // Codes of the documentation's „IR Commands“ table, sent with setIrccCode.
    private const val IR_NUM1 = 18
    private const val IR_NUM0 = 27
    private const val IR_VOLUME_UP = 30
    private const val IR_VOLUME_DOWN = 31
    private const val IR_CHANNEL_UP = 33
    private const val IR_CHANNEL_DOWN = 34
    private const val IR_HOME = 6
    private const val IR_INPUT = 101

    fun request(command: HomeCommand): SonyRequest = when (command) {
        HomeCommand.PowerOn -> one("POWR", number(1))
        HomeCommand.PowerOff -> one("POWR", number(0))
        is HomeCommand.VolumeSet -> one("VOLU", number(command.level))
        HomeCommand.VolumeUp -> one("IRCC", number(IR_VOLUME_UP))
        HomeCommand.VolumeDown -> one("IRCC", number(IR_VOLUME_DOWN))
        is HomeCommand.Mute -> one("AMUT", number(if (command.on) 1 else 0))
        HomeCommand.ChannelUp -> one("IRCC", number(IR_CHANNEL_UP))
        HomeCommand.ChannelDown -> one("IRCC", number(IR_CHANNEL_DOWN))
        // The interface has no „tune to station“; the number is keyed in like on the remote control, digit by digit.
        is HomeCommand.ChannelNumber -> SonyRequest.Frames(command.number.toString().map { digit ->
            frame('C', "IRCC", number(if (digit == '0') IR_NUM0 else IR_NUM1 + (digit - '1')))
        })
        is HomeCommand.ChannelName -> SonyRequest.Unsupported("Diese Schnittstelle kennt die Senderliste des " +
            "Fernsehers nicht; einen Sender beim Namen kann ich dort erst wählen, wenn seine Nummer bekannt ist.")
        // setInput: kind 1 = HDMI in the first eight characters, the port number in the last four.
        is HomeCommand.SourceHdmi -> one("INPT", "00000001" + "0000" + command.port.toString().padStart(4, '0'))
        HomeCommand.HomeScreen -> one("IRCC", number(IR_HOME))
        HomeCommand.SourceMenu -> one("IRCC", number(IR_INPUT))
    }

    /** The enquiry for the power state; the answer's parameter is 0 (standby) or 1 (on). */
    fun powerEnquiry(): ByteArray = frame('E', "POWR", "#".repeat(16))

    /**
     * Reads what one socket read delivered: whole 24-byte messages from the television, back to back. Null when the
     * bytes are not exactly that – a partial message, a foreign type, a character outside the documented format. A
     * transport reads the socket in steps of exactly [LENGTH] bytes and hands each message here on its own, so a
     * TCP read that ends inside a message never throws away the whole message before it.
     */
    fun messages(bytes: ByteArray, length: Int = bytes.size): List<SonyMessage>? {
        if (length <= 0 || length > bytes.size || length % LENGTH != 0 || length / LENGTH > MAX_MESSAGES) return null
        return (0 until length step LENGTH).map { start ->
            if (bytes[start] != '*'.code.toByte() || bytes[start + 1] != 'S'.code.toByte() ||
                bytes[start + LENGTH - 1] != '\n'.code.toByte()) return null
            val text = String(bytes, start + 2, LENGTH - 3, Charsets.US_ASCII)
            val type = text[0]
            val command = text.substring(1, 5)
            val parameter = text.substring(5)
            if (type != 'A' && type != 'N') return null
            if (command.any { it !in 'A'..'Z' } || parameter.any { it <= ' ' || it > '~' }) return null
            SonyMessage(type == 'N', command, parameter)
        }
    }

    private fun one(command: String, parameter: String): SonyRequest = SonyRequest.Frames(listOf(frame('C', command, parameter)))

    private fun number(value: Int): String = value.toString().padStart(16, '0')

    private fun frame(type: Char, command: String, parameter: String): ByteArray {
        require(command.length == 4 && parameter.length == 16)
        return ("*S$type$command$parameter\n").toByteArray(Charsets.US_ASCII)
    }
}
