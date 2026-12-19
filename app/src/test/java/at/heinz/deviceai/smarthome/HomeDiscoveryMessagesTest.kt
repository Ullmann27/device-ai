package at.heinz.deviceai.smarthome

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream

/**
 * Local addresses, SSDP and mDNS messages. The device answers in here are written after the specifications (UPnP
 * Device Architecture 2.0, RFC 1035, RFC 6762, RFC 6763); none of them was recorded from a real device.
 */
class HomeDiscoveryMessagesTest {

    // ── local addresses ─────────────────────────────────────────────────────────────────────────────────────

    @Test fun onlyPlainPrivateAndLinkLocalAddressesAreLocal() {
        listOf("10.0.0.1", "10.255.255.254", "172.16.0.1", "172.31.255.1", "192.168.0.1", "192.168.178.20", "169.254.10.3")
            .forEach { assertEquals(it, LocalIpv4.parse(it)?.text) }
        listOf("8.8.8.8", "172.15.0.1", "172.32.0.1", "192.169.1.1", "193.168.1.1", "127.0.0.1", "0.0.0.0", "224.0.0.251",
            "239.255.255.250", "255.255.255.255", "100.64.0.1", "169.253.1.1", "11.0.0.1")
            .forEach { assertNull(it, LocalIpv4.parse(it)) }
    }

    @Test fun otherNotationsAndHostNamesAreNeverAnAddress() {
        listOf(null, "", "192.168.1", "192.168.1.1.1", "192.168.01.1", "0300.0250.1.1", "0xC0.0xA8.1.1", "192.168.1.256",
            "192.168.1.-1", "192.168.1.1 ", " 192.168.1.1", "192.168.1.1\n", "192.168..1", "192.168.1.a", "3232235777",
            "fritz.box", "localhost", "192.168.1.1:80", "[::1]", "::ffff:192.168.1.1", "١٩٢.١٦٨.١.١", "192。168。1。1",
            "1".repeat(4_000))
            .forEach { assertNull(it.toString().take(40), LocalIpv4.parse(it)) }
    }

    @Test fun anAddressRecordGivesTheSameAddressAndPublicBytesGiveNone() {
        val local = LocalIpv4.fromBytes(byteArrayOf(192.toByte(), 168.toByte(), 1, 20))
        assertEquals(LocalIpv4.parse("192.168.1.20"), local)
        assertArrayEquals(byteArrayOf(192.toByte(), 168.toByte(), 1, 20), local!!.bytes())
        assertNull(LocalIpv4.fromBytes(byteArrayOf(8, 8, 8, 8)))
        assertNull(LocalIpv4.fromBytes(byteArrayOf(10, 0, 0), 0))
        assertNull(LocalIpv4.fromBytes(byteArrayOf(10, 0, 0, 1), 1))
        assertNull(LocalIpv4.fromBytes(byteArrayOf(10, 0, 0, 1), -1))
    }

    // ── SSDP ────────────────────────────────────────────────────────────────────────────────────────────────

    @Test fun theSearchIsTheMessageOfTheSpecification() {
        // UPnP Device Architecture 2.0 asks a control point to name itself in CPFN.UPNP.ORG.
        val expected = "M-SEARCH * HTTP/1.1\r\nHOST: 239.255.255.250:1900\r\nMAN: \"ssdp:discover\"\r\nMX: 2\r\nST: ssdp:all\r\n" +
            "CPFN.UPNP.ORG: Continuum\r\n\r\n"
        assertEquals(expected, String(SsdpMessages.search(SsdpMessages.ALL), Charsets.US_ASCII))
        val lg = String(SsdpMessages.search(HomeDeviceCatalog.LG_SECOND_SCREEN, 5), Charsets.US_ASCII)
        assertTrue(lg.contains("\r\nMX: 5\r\nST: urn:lge-com:service:webos-second-screen:1\r\nCPFN.UPNP.ORG: Continuum\r\n\r\n"))
    }

    @Test fun aSearchTargetCannotSmuggleHeadersAndTheWaitStaysInTheSpecifiedRange() {
        listOf("", " ssdp:all", "ssdp:all\r\nHOST: 10.0.0.1", "ssdp all", "a".repeat(129), "ssdp:all\u0000", "\"x\"").forEach {
            assertTrue(it, runCatching { SsdpMessages.search(it) }.isFailure)
        }
        listOf(0, 6, -1, Int.MAX_VALUE).forEach { assertTrue("$it", runCatching { SsdpMessages.search(SsdpMessages.ALL, it) }.isFailure) }
    }

    private fun response(vararg headers: String, start: String = "HTTP/1.1 200 OK"): ByteArray =
        (listOf(start) + headers + listOf("", "")).joinToString("\r\n").toByteArray(Charsets.ISO_8859_1)

    private fun parse(bytes: ByteArray, sender: String? = "192.168.1.20") = SsdpMessages.parse(bytes, bytes.size, sender)

    private val lgHeaders = arrayOf("CACHE-CONTROL: max-age=1800", "EXT:", "LOCATION: http://192.168.1.20:1754/",
        "SERVER: Linux/4.4 UPnP/1.0 Television/1.0", "ST: urn:lge-com:service:webos-second-screen:1",
        "USN: uuid:0f5a6c1e-1111-2222-3333-444455556666::urn:lge-com:service:webos-second-screen:1")

    @Test fun aSearchResponseIsReadWithLocationTargetNameAndAge() {
        val answer = parse(response(*lgHeaders))!!
        assertEquals("http://192.168.1.20:1754/", answer.location.url)
        assertEquals(1754, answer.location.port)
        assertEquals("192.168.1.20", answer.address.text)
        assertEquals("urn:lge-com:service:webos-second-screen:1", answer.target)
        assertTrue(answer.usn.startsWith("uuid:0f5a6c1e-"))
        assertEquals("Linux/4.4 UPnP/1.0 Television/1.0", answer.server)
        assertEquals(1800, answer.maxAgeSeconds)
    }

    @Test fun fieldNamesAreNotCaseSensitiveAndBareLineFeedsAreRead() {
        val text = "HTTP/1.1 200 OK\nlocation: HTTP://192.168.1.20\nst: upnp:rootdevice\nUsn: uuid:a::upnp:rootdevice\ncache-control: no-cache, MAX-AGE = 60\n\n"
        val answer = parse(text.toByteArray())!!
        assertEquals("http://192.168.1.20:80/", answer.location.url)
        assertEquals(60, answer.maxAgeSeconds)
        assertNull(answer.server)
        assertEquals("https://192.168.1.20:443/a/b.xml", SsdpMessages.location("https://192.168.1.20/a/b.xml")!!.url)
    }

    @Test fun anAliveAdvertisementCountsAndAByeByeOrAForeignSearchDoesNot() {
        val alive = response("HOST: 239.255.255.250:1900", "NT: roku:ecp", "NTS: ssdp:alive", "LOCATION: http://192.168.1.20:8060/",
            "USN: uuid:roku:ecp:P0A070000007", start = "NOTIFY * HTTP/1.1")
        assertEquals("roku:ecp", parse(alive)!!.target)
        assertNull(parse(response("NT: roku:ecp", "NTS: ssdp:byebye", "LOCATION: http://192.168.1.20:8060/", "USN: uuid:x", start = "NOTIFY * HTTP/1.1")))
        assertNull(parse(response("NT: roku:ecp", "LOCATION: http://192.168.1.20:8060/", "USN: uuid:x", start = "NOTIFY * HTTP/1.1")))
        assertNull(parse(SsdpMessages.search(SsdpMessages.ALL)))
        assertNull(parse(response(*lgHeaders, start = "HTTP/1.1 404 Not Found")))
        assertNull(parse(response(*lgHeaders, start = "HTTP/2 200 OK")))
    }

    @Test fun aDeviceMayOnlyDescribeItselfAtALocalLiteralAddress() {
        fun withLocation(location: String, sender: String? = "192.168.1.20") = parse(response("LOCATION: $location",
            "ST: upnp:rootdevice", "USN: uuid:a::upnp:rootdevice"), sender)
        assertNotNull(withLocation("http://192.168.1.20:49152/description.xml"))
        // A third host, the internet, a name, user info, other notations, other schemes.
        listOf("http://192.168.1.1/admin", "http://8.8.8.8/x", "http://example.org/x", "http://fritz.box/x",
            "http://192.168.1.20@example.org/x", "http://example.org@192.168.1.20/x", "http://[fe80::1]/x",
            "http://0300.0250.1.20/x", "http://192.168.1.20:0/x", "http://192.168.1.20:65536/x", "http://192.168.1.20:80:80/x",
            "http://192.168.1.20:/x", "http://192.168.1.20:8o/x", "ftp://192.168.1.20/x", "file:///etc/hosts",
            "//192.168.1.20/x", "192.168.1.20", "http://192.168.1.20/a b", "http://192.168.1.20/a#b", "http://192.168.1.20/a\\b",
            "http://192.168.1.20/" + "a".repeat(400), "http://192.168.1.20/ü").forEach { assertNull(it, withLocation(it)) }
        // Correct location, but the datagram came from somewhere else or from nowhere known.
        listOf("192.168.1.21", "8.8.8.8", null, "", "fritz.box").forEach { assertNull("$it", withLocation("http://192.168.1.20/x", it)) }
    }

    @Test fun incompleteAmbiguousAndOversizedMessagesAreDropped() {
        assertNull(parse(response("ST: upnp:rootdevice", "USN: uuid:a")))
        assertNull(parse(response("LOCATION: http://192.168.1.20/", "USN: uuid:a")))
        assertNull(parse(response("LOCATION: http://192.168.1.20/", "ST: upnp:rootdevice")))
        assertNull(parse(response("LOCATION: http://192.168.1.20/", "ST: ", "USN: uuid:a")))
        // The same field twice with different values; the same value twice is harmless.
        assertNull(parse(response("LOCATION: http://192.168.1.20/", "LOCATION: http://192.168.1.20/other", "ST: a", "USN: b")))
        assertNotNull(parse(response("LOCATION: http://192.168.1.20/", "LOCATION: http://192.168.1.20/", "ST: a", "USN: b")))
        assertNull(parse(response("LOCATION: http://192.168.1.20/", "ST: a", "USN: b", "no colon here")))
        assertNull(parse(response("LOCATION: http://192.168.1.20/", "ST: a", "USN: b", ": empty name")))
        assertNull(parse(response("LOCATION: http://192.168.1.20/", "ST: " + "a".repeat(257), "USN: b")))
        assertNull(parse(response("LOCATION: http://192.168.1.20/", "ST: a", "USN: " + "b".repeat(513))))
        assertNull(parse(response(*(Array(41) { "X-$it: 1" } + arrayOf("LOCATION: http://192.168.1.20/", "ST: a", "USN: b")))))
        assertNull(parse(response("LOCATION: http://192.168.1.20/", "ST: a", "USN: b", "X: " + "y".repeat(1_100))))
        // A control byte in the header text.
        assertNull(parse(response("LOCATION: http://192.168.1.20/", "ST: a\u0000", "USN: b")))
        assertNull(parse(response("LOCATION: http://192.168.1.20/", "ST: a\u007F", "USN: b")))
        // Size limits: nothing, one byte too many, a declared length beyond the buffer.
        assertNull(SsdpMessages.parse(ByteArray(0), 0, "192.168.1.20"))
        val big = response("LOCATION: http://192.168.1.20/", "ST: a", "USN: b", "X: " + "y".repeat(900), "Y: " + "y".repeat(900),
            "Z: " + "y".repeat(900), "W: " + "y".repeat(900), "V: " + "y".repeat(500))
        assertTrue(big.size > SsdpMessages.MAX_DATAGRAM)
        assertNull(parse(big))
        val good = response(*lgHeaders)
        assertNull(SsdpMessages.parse(good, good.size + 1, "192.168.1.20"))
        assertNull(SsdpMessages.parse(good, -1, "192.168.1.20"))
        // A server line is display text only: bounded, and a missing or absurd max-age is simply unknown.
        val long = parse(response("LOCATION: http://192.168.1.20/", "ST: a", "USN: b", "SERVER: " + "s".repeat(600),
            "CACHE-CONTROL: max-age=99999999"))!!
        assertEquals(200, long.server!!.length)
        assertNull(long.maxAgeSeconds)
    }

    // ── mDNS ────────────────────────────────────────────────────────────────────────────────────────────────

    @Test fun theQueryIsOnePointerQuestionInWireFormat() {
        val expected = byteArrayOf(0, 0, 0, 0, 0, 1, 0, 0, 0, 0, 0, 0) +
            byteArrayOf(15) + "_home-assistant".toByteArray() + byteArrayOf(4) + "_tcp".toByteArray() +
            byteArrayOf(5) + "local".toByteArray() + byteArrayOf(0, 0, 12, 0, 1)
        assertArrayEquals(expected, MdnsMessages.query("_home-assistant._tcp"))
        val unicast = MdnsMessages.query("_home-assistant._tcp", unicastReply = true)
        assertEquals(0x80, unicast[unicast.size - 2].toInt() and 0xFF)
        // A query is not a response: the reader ignores it, as it ignores everybody else's questions.
        assertNull(MdnsMessages.parse(expected))
    }

    @Test fun onlyAServiceTypeCanBeAsked() {
        listOf("", "home-assistant._tcp", "_home-assistant", "_home-assistant._tcp.local", "_Home._tcp", "_a b._tcp",
            "_x._sctp", "_-x._tcp", "_x-._tcp", "_" + "a".repeat(31) + "._tcp", "_x._tcp\u0000", "_x.._tcp").forEach {
            assertTrue(it, runCatching { MdnsMessages.query(it) }.isFailure)
            assertTrue(MdnsMessages.services(emptyList(), it).isEmpty())
        }
    }

    /** Writes DNS wire format; `at` is the offset the next byte gets, for compression pointers. */
    private class Wire {
        val out = ByteArrayOutputStream()
        val at: Int get() = out.size()
        fun u8(value: Int) = out.write(value)
        fun u16(value: Int) { u8(value shr 8); u8(value and 0xFF) }
        fun bytes(value: ByteArray) = out.write(value)
        fun labels(vararg labels: String) = labels.forEach { u8(it.toByteArray().size); bytes(it.toByteArray()) }
        fun end() = u8(0)
        fun pointer(offset: Int) = u16(0xC000 or offset)
        fun record(type: Int, klass: Int = 0x8001, ttl: Int = 120, name: Wire.() -> Unit, data: Wire.() -> Unit) {
            name()
            u16(type); u16(klass); u16(ttl shr 16); u16(ttl and 0xFFFF)
            val body = Wire().also { inner -> repeat(at + 2) { inner.u8(0) }; inner.data() }.out.toByteArray().drop(at + 2).toByteArray()
            u16(body.size); bytes(body)
        }
    }

    private fun packet(records: Int, flags: Int = 0x8400, questions: Int = 0, build: Wire.() -> Unit): ByteArray =
        Wire().apply { u16(0); u16(flags); u16(questions); u16(records); u16(0); u16(0); build() }.out.toByteArray()

    /** A complete Home Assistant announcement: PTR, SRV, TXT and A, with compressed names like real responders use. */
    private fun announcement(address: ByteArray = byteArrayOf(192.toByte(), 168.toByte(), 1, 5), ttl: Int = 120): ByteArray {
        var instanceAt = 0
        var hostAt = 0
        return packet(4) {
            val typeAt = at // 12: _home-assistant._tcp.local
            record(12, ttl = ttl, name = { labels("_home-assistant", "_tcp", "local"); end() }) {
                instanceAt = at; labels("Wohnzimmer Zentrale"); pointer(typeAt)
            }
            record(33, ttl = ttl, name = { pointer(instanceAt) }) {
                u16(0); u16(0); u16(8123); hostAt = at; labels("homeassistant"); pointer(typeAt + 21)
            }
            record(16, ttl = ttl, name = { pointer(instanceAt) }) {
                listOf("version=1.0", "UUID=abc", "flag", "empty=", "=nokey", "version=2.0").forEach { u8(it.length); bytes(it.toByteArray()) }
            }
            record(1, ttl = ttl, name = { pointer(hostAt) }) { bytes(address) }
        }
    }

    @Test fun anAnnouncementBecomesAServiceWithHostPortAddressAndText() {
        val records = MdnsMessages.parse(announcement())!!
        assertEquals(4, records.size)
        val service = MdnsMessages.services(records, "_home-assistant._tcp").single()
        assertEquals("Wohnzimmer Zentrale", service.instance)
        assertEquals("_home-assistant._tcp", service.type)
        assertEquals("homeassistant.local", service.host)
        assertEquals(8123, service.port)
        assertEquals(listOf("192.168.1.5"), service.addresses.map { it.text })
        // Keys are lower case, the first occurrence wins, a key without '=' is present with an empty value.
        assertEquals(mapOf("version" to "1.0", "uuid" to "abc", "flag" to "", "empty" to ""), service.text)
        // Asking for another type finds nothing in the same records.
        assertTrue(MdnsMessages.services(records, "_googlecast._tcp").isEmpty())
    }

    @Test fun aPublicAddressAGoodbyeAndAForeignClassAnnounceNothing() {
        val foreign = MdnsMessages.services(MdnsMessages.parse(announcement(byteArrayOf(8, 8, 8, 8)))!!, "_home-assistant._tcp").single()
        assertTrue(foreign.addresses.isEmpty())
        assertEquals(emptyList<MdnsRecord>(), MdnsMessages.parse(announcement(ttl = 0)))
        val chaos = packet(1) { record(12, klass = 3, name = { labels("_home-assistant", "_tcp", "local"); end() }) { labels("x"); pointer(12) } }
        assertEquals(emptyList<MdnsRecord>(), MdnsMessages.parse(chaos))
        // Without an SRV record there is nothing to contact: the instance is left out, not guessed.
        val pointerOnly = packet(1) { record(12, name = { labels("_home-assistant", "_tcp", "local"); end() }) { labels("x"); pointer(12) } }
        assertEquals(1, MdnsMessages.parse(pointerOnly)!!.size)
        assertTrue(MdnsMessages.services(MdnsMessages.parse(pointerOnly)!!, "_home-assistant._tcp").isEmpty())
        // A service on port 0 does not exist.
        val portZero = packet(1) { record(33, name = { labels("x", "_home-assistant", "_tcp", "local"); end() }) { u16(0); u16(0); u16(0); labels("h", "local"); end() } }
        assertEquals(emptyList<MdnsRecord>(), MdnsMessages.parse(portZero))
    }

    @Test fun headersThatAreNotAPlainResponseAreIgnored() {
        val good = announcement()
        assertNotNull(MdnsMessages.parse(good))
        fun withFlags(flags: Int) = good.copyOf().also { it[2] = (flags shr 8).toByte(); it[3] = flags.toByte() }
        assertNull(MdnsMessages.parse(withFlags(0x0000)))  // a query
        assertNull(MdnsMessages.parse(withFlags(0x8403)))  // rcode 3
        assertNull(MdnsMessages.parse(withFlags(0xA400)))  // opcode 4
        assertNull(MdnsMessages.parse(ByteArray(0)))
        assertNull(MdnsMessages.parse(ByteArray(11)))
        assertNull(MdnsMessages.parse(good, good.size + 1))
        assertNull(MdnsMessages.parse(ByteArray(MdnsMessages.MAX_PACKET + 1).also { it[2] = 0x84.toByte() }))
        // An empty response is a response with no records.
        assertEquals(emptyList<MdnsRecord>(), MdnsMessages.parse(packet(0) {}))
    }

    @Test fun truncationAndImpossibleCountsDropTheWholePacket() {
        val good = announcement()
        // Every proper prefix of a good packet is either rejected or – never – read as something else.
        for (length in 12 until good.size) assertNull("length $length", MdnsMessages.parse(good, length))
        // Counts the packet cannot hold.
        assertNull(MdnsMessages.parse(packet(201) {}))
        assertNull(MdnsMessages.parse(packet(0, questions = 17) {}))
        assertNull(MdnsMessages.parse(packet(3) {}))
        assertNull(MdnsMessages.parse(Wire().apply { u16(0); u16(0x8400); u16(0); u16(0xFFFF); u16(0xFFFF); u16(0xFFFF) }.out.toByteArray()))
        // A record whose data length runs past the end.
        val overrun = packet(1) { labels("a", "local"); end(); u16(1); u16(1); u16(0); u16(120); u16(400); bytes(byteArrayOf(10, 0, 0, 1)) }
        assertNull(MdnsMessages.parse(overrun))
        // A pointer record whose name does not fill its data exactly.
        val slack = packet(1) { labels("_x", "_tcp", "local"); end(); u16(12); u16(1); u16(0); u16(120); u16(6); labels("a"); end(); u8(0); u8(0); u8(0) }
        assertNull(MdnsMessages.parse(slack))
        // A text record whose string lengths do not add up.
        val text = packet(1) { record(16, name = { labels("a", "local"); end() }) { u8(9); bytes("abc".toByteArray()) } }
        assertNull(MdnsMessages.parse(text))
        // A question is skipped, also when it is the only thing in the packet.
        val question = packet(0, questions = 1) { labels("_x", "_tcp", "local"); end(); u16(12); u16(1) }
        assertEquals(emptyList<MdnsRecord>(), MdnsMessages.parse(question))
    }

    @Test fun compressionPointersMustPointStrictlyBackwards() {
        fun named(name: Wire.() -> Unit) = packet(1) { name(); u16(1); u16(1); u16(0); u16(120); u16(4); bytes(byteArrayOf(10, 0, 0, 1)) }
        // To itself, forwards, to its own second byte, beyond the packet, and a two-step loop.
        assertNull(MdnsMessages.parse(named { pointer(12) }))
        assertNull(MdnsMessages.parse(named { pointer(14) }))
        assertNull(MdnsMessages.parse(named { pointer(13) }))
        assertNull(MdnsMessages.parse(named { pointer(0x3FFF) }))
        assertNull(MdnsMessages.parse(named { labels("a"); pointer(12) }))
        // A pointer into the header is backwards and therefore followed; what it finds there is an empty name,
        // which names no record – the record is skipped, the packet stays readable.
        assertEquals(emptyList<MdnsRecord>(), MdnsMessages.parse(named { pointer(0) }))
        // Reserved label types and a pointer cut off after its first byte.
        assertNull(MdnsMessages.parse(named { u8(0x40); u8(0) }))
        assertNull(MdnsMessages.parse(named { u8(0x80); u8(0) }))
        assertNull(MdnsMessages.parse(packet(1) { u8(0xC0) }))
        // A label that runs past the end, and a name longer than DNS allows (five labels of 63 bytes).
        assertNull(MdnsMessages.parse(packet(1) { u8(63); bytes("abc".toByteArray()) }))
        assertNull(MdnsMessages.parse(named { repeat(5) { labels("a".repeat(63)) }; end() }))
        assertNotNull(MdnsMessages.parse(named { repeat(3) { labels("a".repeat(63)) }; labels("a".repeat(61)); end() }))
    }

    @Test fun namesWithControlCharactersOrBrokenTextAreSkippedNotShown() {
        fun address(label: ByteArray) = packet(1) { u8(label.size); bytes(label); labels("local"); end(); u16(1); u16(1); u16(0); u16(120); u16(4); bytes(byteArrayOf(10, 0, 0, 1)) }
        assertEquals(1, MdnsMessages.parse(address("tv".toByteArray()))!!.size)
        assertEquals(1, MdnsMessages.parse(address("Fernseher Küche".toByteArray()))!!.size)
        assertEquals(emptyList<MdnsRecord>(), MdnsMessages.parse(address("tv\u0007".toByteArray())))
        assertEquals(emptyList<MdnsRecord>(), MdnsMessages.parse(address("tv\nX".toByteArray())))
        assertEquals(emptyList<MdnsRecord>(), MdnsMessages.parse(address(byteArrayOf(0xC3.toByte(), 0x28))))
        assertEquals(emptyList<MdnsRecord>(), MdnsMessages.parse(address(byteArrayOf(0xFF.toByte()))))
        // Text entries: at most 32 are kept, control characters are taken out of values, odd keys are left out.
        val many = packet(1) {
            record(16, name = { labels("a", "local"); end() }) {
                repeat(40) { index -> val entry = "k$index=v"; u8(entry.length); bytes(entry.toByteArray()) }
                listOf("bell=a\u0007b", "sp ace=ok", "k\u0001=x").forEach { u8(it.length); bytes(it.toByteArray()) }
            }
        }
        val entries = (MdnsMessages.parse(many)!!.single() as MdnsRecord.Txt).entries
        assertEquals(MdnsMessages.MAX_TEXT_ENTRIES, entries.size)
        assertEquals("v", entries["k31"])
        assertNull(entries["k32"])
        val odd = packet(1) { record(16, name = { labels("a", "local"); end() }) { listOf("bell=a\u0007b", "sp ace=ok", "k\u0001=x").forEach { u8(it.length); bytes(it.toByteArray()) } } }
        assertEquals(mapOf("bell" to "ab", "sp ace" to "ok"), (MdnsMessages.parse(odd)!!.single() as MdnsRecord.Txt).entries)
    }

    @Test fun manyInstancesAreBoundedAndTheSameInstanceCountsOnce() {
        val flood = packet(180) {
            repeat(90) { index ->
                val name = "i${index % 80}"
                record(12, name = { labels("_x", "_tcp", "local"); end() }) { labels(name, "_x", "_tcp", "local"); end() }
                record(33, name = { labels(name, "_X", "_TCP", "LOCAL"); end() }) { u16(0); u16(0); u16(80); labels("h", "local"); end() }
            }
        }
        val services = MdnsMessages.services(MdnsMessages.parse(flood)!!, "_x._tcp")
        assertEquals(MdnsMessages.MAX_SERVICES, services.size)
        assertEquals(services.size, services.map { it.instance }.distinct().size)
    }
}
