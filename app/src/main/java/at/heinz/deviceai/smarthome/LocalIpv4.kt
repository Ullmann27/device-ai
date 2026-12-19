package at.heinz.deviceai.smarthome

/**
 * A literal IPv4 address inside a private or link-local range (RFC 1918: 10/8, 172.16/12, 192.168/16; RFC 3927:
 * 169.254/16). Everything the home lane contacts must be one of these.
 *
 * Discovery answers come from whatever sits in the WLAN, so they are hostile input: a device could name a host on
 * the internet, a host name that resolves elsewhere later, or an address in octal or hex notation that another
 * parser reads differently. Only the plain dotted form with four decimal parts is accepted; host names never are.
 */
internal class LocalIpv4 private constructor(val text: String, private val octets: IntArray) {
    /** The four address bytes, for a datagram or an mDNS record comparison. */
    fun bytes(): ByteArray = ByteArray(4) { octets[it].toByte() }

    override fun equals(other: Any?): Boolean = other is LocalIpv4 && other.text == text
    override fun hashCode(): Int = text.hashCode()
    override fun toString(): String = text

    companion object {
        fun parse(raw: String?): LocalIpv4? {
            if (raw == null || raw.length !in 7..15) return null
            val parts = raw.split('.')
            if (parts.size != 4) return null
            val octets = IntArray(4)
            for (index in 0..3) {
                val part = parts[index]
                // ASCII digits only (Char.isDigit would let other scripts' digits through) and no leading zero.
                if (part.isEmpty() || part.length > 3 || part.any { it !in '0'..'9' } || (part.length > 1 && part[0] == '0')) return null
                val value = part.toInt()
                if (value > 255) return null
                octets[index] = value
            }
            return of(octets)
        }

        /** From the four bytes of an A record; null when the address is not a private or link-local one. */
        fun fromBytes(bytes: ByteArray, offset: Int = 0): LocalIpv4? {
            if (offset < 0 || bytes.size - offset < 4) return null
            return of(IntArray(4) { bytes[offset + it].toInt() and 0xFF })
        }

        private fun of(octets: IntArray): LocalIpv4? {
            val a = octets[0]
            val b = octets[1]
            val local = a == 10 || (a == 172 && b in 16..31) || (a == 192 && b == 168) || (a == 169 && b == 254)
            return if (local) LocalIpv4(octets.joinToString("."), octets) else null
        }
    }
}
