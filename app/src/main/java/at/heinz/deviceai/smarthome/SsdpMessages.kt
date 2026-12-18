package at.heinz.deviceai.smarthome

/**
 * Where a discovered device describes itself (the LOCATION of an SSDP answer). Only a literal local address is ever
 * kept, so following it cannot leave the WLAN.
 */
internal data class SsdpLocation(val secure: Boolean, val address: LocalIpv4, val port: Int, val path: String) {
    val url: String get() = (if (secure) "https://" else "http://") + address.text + ":" + port + path
}

/** One SSDP search response or `ssdp:alive` advertisement, reduced to what the home lane uses. */
internal data class SsdpAnswer(
    val location: SsdpLocation,
    /** The ST of a search response or the NT of an advertisement. */
    val target: String,
    val usn: String,
    /** The device's own SERVER line; shown to the owner, never interpreted. */
    val server: String?,
    val maxAgeSeconds: Int?
) {
    val address: LocalIpv4 get() = location.address
}

/**
 * SSDP as defined in UPnP Device Architecture 2.0, clause 1.3 (Open Connectivity Foundation, 17.04.2020): the search
 * request a control point multicasts to 239.255.255.250:1900 and the answers devices send back. Pure message code:
 * no socket is opened here.
 *
 * Every answer is untrusted. It is dropped unless it is small, well formed, names a literal local address in its
 * LOCATION and that address is the one the datagram came from – a device may describe itself, not point the app at
 * a third host.
 */
internal object SsdpMessages {
    const val GROUP = "239.255.255.250"
    const val PORT = 1900
    /** Larger datagrams are not SSDP answers of a home device; they are dropped unread. */
    const val MAX_DATAGRAM = 4_096
    const val ALL = "ssdp:all"
    const val ROOT_DEVICE = "upnp:rootdevice"

    private const val MAX_HEADERS = 40
    private const val MAX_LINE = 1_024
    private val TARGET = Regex("[A-Za-z0-9][A-Za-z0-9:._-]{0,127}")

    /** The control point's friendly name, sent as CPFN.UPNP.ORG; a plain product word, never the owner's name. */
    const val CONTROL_POINT_NAME = "Continuum"

    /**
     * The multicast M-SEARCH for [target] (a search target such as [ALL] or a device or service URN). [mxSeconds] is
     * the time devices may spread their answers over; the specification requires 1 to 5. UPnP 2.0 (clause 1.3.2)
     * lists CPFN.UPNP.ORG as required for the multicast search; devices of the 1.x form ignore the unknown field.
     */
    fun search(target: String, mxSeconds: Int = 2): ByteArray {
        require(TARGET.matches(target)) { "Not a search target." }
        require(mxSeconds in 1..5) { "MX must be 1..5 seconds." }
        return ("M-SEARCH * HTTP/1.1\r\n" +
            "HOST: $GROUP:$PORT\r\n" +
            "MAN: \"ssdp:discover\"\r\n" +
            "MX: $mxSeconds\r\n" +
            "ST: $target\r\n" +
            "CPFN.UPNP.ORG: $CONTROL_POINT_NAME\r\n" +
            "\r\n").toByteArray(Charsets.US_ASCII)
    }

    /**
     * Reads one received datagram. [sender] is the address the datagram came from, as the socket reported it.
     * Returns null for everything that is not a usable presence message (other control points' searches, `byebye`,
     * malformed, oversized or foreign-pointing messages).
     */
    fun parse(datagram: ByteArray, length: Int, sender: String?): SsdpAnswer? {
        if (length !in 1..MAX_DATAGRAM || length > datagram.size) return null
        val from = LocalIpv4.parse(sender) ?: return null
        val text = StringBuilder(length)
        for (index in 0 until length) {
            val value = datagram[index].toInt() and 0xFF
            // Header text is ASCII; a control byte other than CR, LF and TAB – including the C1 range 0x80–0x9F –
            // has no place in it.
            if (value == 0x7F || value in 0x80..0x9F || (value < 0x20 && value != 0x0D && value != 0x0A && value != 0x09)) return null
            text.append(value.toChar())
        }
        val lines = text.split('\n').map { it.removeSuffix("\r") }
        val start = lines.first().trim()
        val notify = when {
            Regex("HTTP/1\\.[01] 200(?: .{0,64})?").matches(start) -> false
            start == "NOTIFY * HTTP/1.1" -> true
            else -> return null
        }
        val headers = HashMap<String, String>()
        var count = 0
        for (line in lines.drop(1)) {
            if (line.isEmpty()) break
            if (++count > MAX_HEADERS || line.length > MAX_LINE) return null
            val colon = line.indexOf(':')
            if (colon <= 0) return null
            val name = line.substring(0, colon).trim().uppercase()
            val value = line.substring(colon + 1).trim()
            // The same field twice with different values is ambiguous; nothing is picked.
            val earlier = headers.put(name, value)
            if (earlier != null && earlier != value) return null
        }
        if (notify && headers["NTS"] != "ssdp:alive") return null
        val target = headers[if (notify) "NT" else "ST"]?.takeIf { it.length in 1..256 } ?: return null
        val usn = headers["USN"]?.takeIf { it.length in 1..512 } ?: return null
        val location = location(headers["LOCATION"]) ?: return null
        if (location.address != from) return null
        val maxAge = headers["CACHE-CONTROL"]?.let { Regex("(?i)max-age\\s*=\\s*(\\d{1,7})(?!\\d)").find(it) }
            ?.groupValues?.get(1)?.toInt()?.takeIf { it <= 604_800 }
        return SsdpAnswer(location, target, usn, headers["SERVER"]?.take(200)?.takeIf { it.isNotBlank() }, maxAge)
    }

    /** `http://a.b.c.d[:port][/path]` with a literal local address; null for everything else. */
    internal fun location(raw: String?): SsdpLocation? {
        if (raw == null || raw.length !in 12..512) return null
        val secure = when {
            raw.startsWith("http://", ignoreCase = true) -> false
            raw.startsWith("https://", ignoreCase = true) -> true
            else -> return null
        }
        val rest = raw.substring(if (secure) 8 else 7)
        val slash = rest.indexOf('/')
        val authority = if (slash < 0) rest else rest.substring(0, slash)
        val path = if (slash < 0) "/" else rest.substring(slash)
        // No user info, no bracketed IPv6, no second colon: the authority is `address` or `address:port`.
        if (authority.any { it == '@' || it == '[' || it == ']' }) return null
        val parts = authority.split(':')
        if (parts.size > 2) return null
        val address = LocalIpv4.parse(parts[0]) ?: return null
        val port = if (parts.size == 1) (if (secure) 443 else 80) else {
            val digits = parts[1]
            if (digits.isEmpty() || digits.length > 5 || digits.any { it !in '0'..'9' }) return null
            digits.toInt().takeIf { it in 1..65_535 } ?: return null
        }
        if (path.length > 400 || path.any { it <= ' ' || it > '~' || it == '#' || it == '\\' }) return null
        return SsdpLocation(secure, address, port, path)
    }
}
