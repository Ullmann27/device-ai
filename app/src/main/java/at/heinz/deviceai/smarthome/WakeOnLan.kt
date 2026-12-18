package at.heinz.deviceai.smarthome

/**
 * The „Magic Packet“ that wakes a sleeping network device, as AMD defined it (Magic Packet Technology, white paper,
 * publication 20213): six bytes of FFh followed by the device's hardware address sixteen times, anywhere in a
 * frame. It is the usual way to switch on a television that no longer listens on its control socket; the
 * television has to allow it in its own settings.
 *
 * Pure message code. The white paper defines no port; sending the packet as a UDP broadcast to port 9 is common
 * practice, not part of the definition.
 */
internal object WakeOnLan {
    const val USUAL_PORT = 9
    const val LENGTH = 6 + 16 * 6

    /** `AA:BB:CC:DD:EE:FF` or `AA-BB-CC-DD-EE-FF`; null for anything else and for addresses no single device has. */
    fun hardwareAddress(text: String?): ByteArray? {
        if (text == null || text.length != 17) return null
        val separator = text[2]
        if (separator != ':' && separator != '-') return null
        val parts = text.split(separator)
        if (parts.size != 6 || parts.any { part -> part.length != 2 || part.any { it !in '0'..'9' && it !in 'a'..'f' && it !in 'A'..'F' } }) return null
        val bytes = ByteArray(6) { parts[it].toInt(16).toByte() }
        // The all-zero address and group addresses (lowest bit of the first byte, which includes broadcast) wake nobody.
        if (bytes.all { it.toInt() == 0 } || (bytes[0].toInt() and 1) == 1) return null
        return bytes
    }

    fun magicPacket(hardwareAddress: ByteArray): ByteArray {
        require(hardwareAddress.size == 6) { "A hardware address has six bytes." }
        val packet = ByteArray(LENGTH) { 0xFF.toByte() }
        for (repeat in 0 until 16) hardwareAddress.copyInto(packet, 6 + repeat * 6)
        return packet
    }
}
