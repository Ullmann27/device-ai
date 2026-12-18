package at.heinz.deviceai.smarthome

import java.io.ByteArrayOutputStream

/** One resource record of an mDNS response, as far as service discovery needs it. Names are lists of labels. */
internal sealed interface MdnsRecord {
    val name: List<String>

    data class Ptr(override val name: List<String>, val target: List<String>) : MdnsRecord
    data class Srv(override val name: List<String>, val host: List<String>, val port: Int) : MdnsRecord
    data class Txt(override val name: List<String>, val entries: Map<String, String>) : MdnsRecord
    data class A(override val name: List<String>, val address: LocalIpv4) : MdnsRecord
}

/** A service instance put together from the PTR, SRV, TXT and A records of one response (RFC 6763, clause 4). */
internal data class MdnsService(
    /** The instance label as the device chose it, e.g. the name shown in its own menus. Untrusted display text. */
    val instance: String,
    /** The service type without the domain, lower case: `_home-assistant._tcp`. */
    val type: String,
    val host: String,
    val port: Int,
    /** Local addresses the response itself gave for [host]; empty when it carried none. */
    val addresses: List<LocalIpv4>,
    val text: Map<String, String>
)

/**
 * Multicast DNS (RFC 6762) and DNS-based service discovery (RFC 6763) in the DNS wire format of RFC 1035: the PTR
 * question a browser multicasts to 224.0.0.251:5353 and a reader for the responses. Pure message code: no socket is
 * opened here. On Android the system's NsdManager can do the same; this reader exists so that the lane can be
 * tested on the JVM and does not depend on what a given Android version resolves.
 *
 * A response is untrusted. One structural error (truncation, a compression pointer that does not point strictly
 * backwards, counts beyond the bounds) drops the whole packet; a single unusable record (foreign class, a public
 * address, control characters in a name) is skipped.
 */
internal object MdnsMessages {
    const val GROUP = "224.0.0.251"
    const val PORT = 5353
    /** RFC 6762, clause 17: a multicast DNS packet including headers never exceeds 9 000 bytes. */
    const val MAX_PACKET = 9_000
    const val MAX_RECORDS = 200
    const val MAX_SERVICES = 64
    const val MAX_TEXT_ENTRIES = 32

    private const val TYPE_A = 1
    private const val TYPE_PTR = 12
    private const val TYPE_TXT = 16
    private const val TYPE_SRV = 33
    private const val CLASS_IN = 1
    /**
     * RFC 6335, clause 5.1, limits a service name to 15 letters, digits and hyphens. Types in the field exceed that
     * by a character or two, so up to 30 are accepted; the label stays far below DNS's 63.
     */
    private val SERVICE_TYPE = Regex("_[a-z0-9](?:[a-z0-9-]{0,28}[a-z0-9])?\\._(?:tcp|udp)")

    /**
     * The one-question query „which instances of [serviceType] are there in `local`?“. [serviceType] is the type
     * without domain, e.g. `_home-assistant._tcp`. [unicastReply] sets the QU bit (RFC 6762, clause 5.4).
     */
    fun query(serviceType: String, unicastReply: Boolean = false): ByteArray {
        require(SERVICE_TYPE.matches(serviceType)) { "Not a DNS-SD service type." }
        val out = ByteArrayOutputStream(48)
        // Header: ID 0 (RFC 6762, clause 18.1), flags 0 = standard query, one question, no records.
        out.write(byteArrayOf(0, 0, 0, 0, 0, 1, 0, 0, 0, 0, 0, 0))
        (serviceType.split('.') + "local").forEach { label ->
            out.write(label.length)
            out.write(label.toByteArray(Charsets.US_ASCII))
        }
        out.write(0)
        out.write(byteArrayOf(0, TYPE_PTR.toByte(), (if (unicastReply) 0x80 else 0).toByte(), CLASS_IN.toByte()))
        return out.toByteArray()
    }

    /** The usable records of one response packet; null when the packet is not a well-formed response. */
    fun parse(packet: ByteArray, length: Int = packet.size): List<MdnsRecord>? {
        if (length !in 12..MAX_PACKET || length > packet.size) return null
        val flags = u16(packet, 2)
        // A response (QR=1) with opcode 0 and rcode 0; everything else is silently ignored (RFC 6762, 18.3, 18.11).
        if ((flags and 0x8000) == 0 || (flags and 0x7800) != 0 || (flags and 0x000F) != 0) return null
        val questions = u16(packet, 4)
        val total = u16(packet, 6) + u16(packet, 8) + u16(packet, 10)
        if (questions > 16 || total > MAX_RECORDS) return null
        var at = 12
        repeat(questions) {
            at = (readName(packet, length, at) ?: return null).next + 4
            if (at > length) return null
        }
        val records = ArrayList<MdnsRecord>()
        repeat(total) {
            val owner = readName(packet, length, at) ?: return null
            at = owner.next
            if (at + 10 > length) return null
            val type = u16(packet, at)
            val klass = u16(packet, at + 2) and 0x7FFF
            val ttl = (u16(packet, at + 4).toLong() shl 16) or u16(packet, at + 6).toLong()
            val size = u16(packet, at + 8)
            val data = at + 10
            if (data + size > length) return null
            at = data + size
            // A record of another class, or a goodbye (TTL 0, RFC 6762, clause 10.1), announces nothing.
            if (klass != CLASS_IN || ttl == 0L) return@repeat
            val name = clean(owner.labels) ?: return@repeat
            when (type) {
                TYPE_PTR -> {
                    val target = readName(packet, length, data) ?: return null
                    if (target.next != at) return null
                    clean(target.labels)?.let { records += MdnsRecord.Ptr(name, it) }
                }
                TYPE_SRV -> {
                    if (size < 7) return null
                    val host = readName(packet, length, data + 6) ?: return null
                    if (host.next != at) return null
                    val port = u16(packet, data + 4)
                    if (port != 0) clean(host.labels)?.let { records += MdnsRecord.Srv(name, it, port) }
                }
                TYPE_TXT -> records += MdnsRecord.Txt(name, text(packet, data, size) ?: return null)
                TYPE_A -> if (size == 4) LocalIpv4.fromBytes(packet, data)?.let { records += MdnsRecord.A(name, it) }
            }
        }
        return records
    }

    /**
     * The service instances of [serviceType] that [records] describe completely enough to be contacted: a PTR from
     * the type to the instance and the instance's SRV record. Instances without SRV are left out, not guessed.
     */
    fun services(records: List<MdnsRecord>, serviceType: String): List<MdnsService> {
        if (!SERVICE_TYPE.matches(serviceType)) return emptyList()
        val type = serviceType.split('.') + "local"
        val found = LinkedHashMap<String, MdnsService>()
        for (pointer in records.filterIsInstance<MdnsRecord.Ptr>()) {
            if (found.size >= MAX_SERVICES) break
            if (!same(pointer.name, type) || pointer.target.size != type.size + 1 || !same(pointer.target.drop(1), type)) continue
            val service = records.filterIsInstance<MdnsRecord.Srv>().firstOrNull { same(it.name, pointer.target) } ?: continue
            val addresses = records.filterIsInstance<MdnsRecord.A>().filter { same(it.name, service.host) }
                .map { it.address }.distinct().take(4)
            val text = records.filterIsInstance<MdnsRecord.Txt>().firstOrNull { same(it.name, pointer.target) }?.entries.orEmpty()
            val instance = pointer.target.first()
            found.putIfAbsent(instance.lowercase(), MdnsService(instance, serviceType, service.host.joinToString("."),
                service.port, addresses, text))
        }
        return found.values.toList()
    }

    private class Name(val labels: List<ByteArray>, val next: Int)

    /**
     * Reads a possibly compressed domain name (RFC 1035, clause 4.1.4). A pointer must point strictly before the
     * place it stands at, so a chain of pointers always ends; the name is bounded to 255 bytes like any DNS name.
     */
    private fun readName(packet: ByteArray, length: Int, start: Int): Name? {
        val labels = ArrayList<ByteArray>()
        var at = start
        var next = -1
        var limit = start
        var bytes = 0
        while (true) {
            if (at < 0 || at >= length) return null
            val head = packet[at].toInt() and 0xFF
            when (head and 0xC0) {
                0x00 -> {
                    if (head == 0) return Name(labels, if (next >= 0) next else at + 1)
                    if (at + 1 + head > length) return null
                    bytes += head + 1
                    if (bytes > 255) return null
                    labels += packet.copyOfRange(at + 1, at + 1 + head)
                    at += 1 + head
                }
                0xC0 -> {
                    if (at + 1 >= length) return null
                    val target = ((head and 0x3F) shl 8) or (packet[at + 1].toInt() and 0xFF)
                    if (target >= limit) return null
                    if (next < 0) next = at + 2
                    limit = target
                    at = target
                }
                else -> return null
            }
        }
    }

    /** Labels as text; null when one of them is empty, not UTF-8 or carries a control character. */
    private fun clean(labels: List<ByteArray>): List<String>? {
        if (labels.isEmpty()) return null
        return labels.map { raw ->
            val text = decode(raw) ?: return null
            if (text.isEmpty() || text.any { it.isISOControl() }) return null
            text
        }
    }

    /** Strict UTF-8: malformed input is not replaced by a substitute character, it is refused. */
    private fun decode(raw: ByteArray): String? = try {
        Charsets.UTF_8.newDecoder().decode(java.nio.ByteBuffer.wrap(raw)).toString()
    } catch (_: java.nio.charset.CharacterCodingException) {
        null
    }

    /** `key=value` strings of a TXT record (RFC 6763, clause 6); null when the record's lengths do not add up. */
    private fun text(packet: ByteArray, start: Int, size: Int): Map<String, String>? {
        val entries = LinkedHashMap<String, String>()
        var at = start
        val end = start + size
        while (at < end) {
            val len = packet[at].toInt() and 0xFF
            if (at + 1 + len > end) return null
            val raw = packet.copyOfRange(at + 1, at + 1 + len)
            at += 1 + len
            if (entries.size >= MAX_TEXT_ENTRIES) continue
            val split = raw.indexOf('='.code.toByte())
            // Clause 6.4: a key is 1+ printable ASCII characters without '='; the first occurrence of a key wins.
            val keyBytes = if (split < 0) raw else raw.copyOfRange(0, split)
            if (keyBytes.isEmpty() || keyBytes.size > 64 || keyBytes.any { it < 0x20 || it > 0x7E }) continue
            val key = String(keyBytes, Charsets.US_ASCII).lowercase()
            val value = if (split < 0) "" else decode(raw.copyOfRange(split + 1, raw.size))
                ?.filterNot { it.isISOControl() } ?: continue
            entries.putIfAbsent(key, value)
        }
        return entries
    }

    private fun same(a: List<String>, b: List<String>): Boolean =
        a.size == b.size && a.indices.all { a[it].equals(b[it], ignoreCase = true) }

    private fun u16(bytes: ByteArray, at: Int): Int = ((bytes[at].toInt() and 0xFF) shl 8) or (bytes[at + 1].toInt() and 0xFF)
}
