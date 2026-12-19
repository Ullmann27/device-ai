package at.heinz.deviceai.smarthome

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The messages for LG webOS, Sony Simple IP control and Wake-on-LAN, checked against what the sources say (LG
 * Connect SDK, Sony's Simple IP control page, AMD's Magic Packet paper). Replies are examples in the documented
 * shape, not recordings; no television was contacted.
 */
class TvAdapterMessagesTest {

    // ── LG webOS ────────────────────────────────────────────────────────────────────────────────────────────

    @Test fun registrationAsksForTheSmallestPermissionSetAndCarriesAStoredKey() {
        assertEquals("wss://192.168.1.20:3001", LgWebOsMessages.socketUrl(LocalIpv4.parse("192.168.1.20")!!))
        val first = JSONObject(LgWebOsMessages.register(1, null))
        assertEquals("register", first.getString("type"))
        assertEquals(1, first.getInt("id"))
        val payload = first.getJSONObject("payload")
        assertFalse(payload.has("client-key"))
        assertEquals(1, payload.getJSONObject("manifest").getInt("manifestVersion"))
        val permissions = payload.getJSONObject("manifest").getJSONArray("permissions")
        // The four app permissions (start an app, its list, the app in front, text into its keyboard) joined the set.
        assertEquals(setOf("CONTROL_POWER", "CONTROL_AUDIO", "CONTROL_INPUT_TV", "READ_TV_CHANNEL_LIST", "READ_CURRENT_CHANNEL",
            "READ_INPUT_DEVICE_LIST", "LAUNCH", "READ_INSTALLED_APPS", "READ_RUNNING_APPS", "CONTROL_INPUT_TEXT"),
            (0 until permissions.length()).map { permissions.getString(it) }.toSet())
        val again = JSONObject(LgWebOsMessages.register(2, "0123456789abcdef0123456789abcdef"))
        assertEquals("0123456789abcdef0123456789abcdef", again.getJSONObject("payload").getString("client-key"))
        // A key that is not one never reaches a message; neither does an id outside the range.
        listOf("", "short", "a b c d e f g h", "key\"},\"x\":{\"", "k".repeat(129), "abcdefgh\n").forEach {
            assertTrue(it, runCatching { LgWebOsMessages.register(1, it) }.isFailure)
        }
        listOf(0, -1, 1_000_001).forEach { assertTrue(runCatching { LgWebOsMessages.register(it, null) }.isFailure) }
    }

    private fun message(command: HomeCommand, id: Int = 7) = JSONObject((LgWebOsMessages.command(id, command) as LgRequest.Message).json)

    @Test fun commandsAreRequestsToTheDocumentedAddresses() {
        val off = message(HomeCommand.PowerOff)
        assertEquals("request", off.getString("type"))
        assertEquals("7", off.getString("id"))
        assertEquals("ssap://system/turnOff", off.getString("uri"))
        assertFalse(off.has("payload"))
        assertEquals("ssap://tv/channelUp", message(HomeCommand.ChannelUp).getString("uri"))
        assertEquals("ssap://tv/channelDown", message(HomeCommand.ChannelDown).getString("uri"))
        assertEquals("ssap://audio/volumeUp", message(HomeCommand.VolumeUp).getString("uri"))
        assertEquals("ssap://audio/volumeDown", message(HomeCommand.VolumeDown).getString("uri"))
        val volume = message(HomeCommand.VolumeSet(20))
        assertEquals("ssap://audio/setVolume", volume.getString("uri"))
        assertEquals(20, volume.getJSONObject("payload").getInt("volume"))
        val mute = message(HomeCommand.Mute(true))
        assertEquals("ssap://audio/setMute", mute.getString("uri"))
        assertEquals(true, mute.getJSONObject("payload").getBoolean("mute"))
        assertEquals(false, message(HomeCommand.Mute(false)).getJSONObject("payload").getBoolean("mute"))
        assertEquals("ssap://tv/getChannelList", JSONObject(LgWebOsMessages.channelList(3)).getString("uri"))
        assertEquals("ssap://tv/getExternalInputList", JSONObject(LgWebOsMessages.inputList(4)).getString("uri"))
    }

    @Test fun whatNeedsTheTelevisionsOwnListsOrCannotBeDoneIsSaidNotSent() {
        assertEquals(LgRequest.NeedsChannel, LgWebOsMessages.command(1, HomeCommand.ChannelNumber(4)))
        assertEquals(LgRequest.NeedsChannel, LgWebOsMessages.command(1, HomeCommand.ChannelName("orf 1")))
        assertEquals(LgRequest.NeedsInput, LgWebOsMessages.command(1, HomeCommand.SourceHdmi(2)))
        val on = LgWebOsMessages.command(1, HomeCommand.PowerOn) as LgRequest.Unsupported
        assertTrue(on.reason.contains("Wake-on-LAN"))
        // A station or input identifier from the television goes back as a JSON string, whatever it contains.
        val odd = TvChannel("3_18_4_4_1089_17201_1\"},\"uri\":\"ssap://system/turnOff", "4", "ZDF")
        val open = JSONObject(LgWebOsMessages.openChannel(9, odd))
        assertEquals("ssap://tv/openChannel", open.getString("uri"))
        assertEquals(odd.id, open.getJSONObject("payload").getString("channelId"))
        assertEquals(1, open.getJSONObject("payload").length())
        val input = JSONObject(LgWebOsMessages.switchInput(9, TvInput("HDMI_2", "HDMI 2")))
        assertEquals("ssap://tv/switchInput", input.getString("uri"))
        assertEquals("HDMI_2", input.getJSONObject("payload").getString("inputId"))
        assertTrue(runCatching { LgWebOsMessages.command(0, HomeCommand.PowerOff) }.isFailure)
    }

    @Test fun repliesAreReadByTypeAndNothingElseCounts() {
        val registered = LgWebOsMessages.reply("""{"type":"registered","id":"1","payload":{"client-key":"0123456789abcdef0123456789abcdef"}}""")
        assertEquals(LgReply.Registered("0123456789abcdef0123456789abcdef"), registered)
        assertEquals(LgReply.PairingPrompt("1"), LgWebOsMessages.reply("""{"type":"response","id":1,"payload":{"pairingType":"PROMPT","returnValue":true}}"""))
        val ok = LgWebOsMessages.reply("""{"type":"response","id":"7","payload":{"returnValue":true}}""") as LgReply.Response
        assertEquals("7", ok.id)
        assertTrue(ok.accepted)
        assertFalse((LgWebOsMessages.reply("""{"type":"response","id":"7","payload":{"returnValue":false}}""") as LgReply.Response).accepted)
        assertEquals(LgReply.Error("7", "500 Application error"), LgWebOsMessages.reply("""{"type":"error","id":"7","error":"500 Application error","payload":{}}"""))
        assertEquals(LgReply.Error("", "ohne Angabe"), LgWebOsMessages.reply("""{"type":"error"}"""))
        // A key that is not one, a missing payload, another type, no JSON, nothing, too much.
        listOf("""{"type":"registered","payload":{"client-key":"a b"}}""", """{"type":"registered","payload":{}}""",
            """{"type":"registered"}""", """{"type":"response","id":"7"}""",
            """{"payload":{"client-key":"0123456789abcdef"}}""", "[]", "null", "", "{", "registered", "\u0000",
            """{"type":"registered","payload":"client-key"}""").forEach { assertEquals(it, LgReply.Unreadable, LgWebOsMessages.reply(it)) }
        assertEquals(LgReply.Unreadable, LgWebOsMessages.reply(null))
        // The greeting LG's SDK exchanges before registering is known, and carries nothing the lane needs.
        assertEquals(LgReply.Hello, LgWebOsMessages.reply("""{"type":"hello","payload":{}}"""))
        val tooMuch = """{"type":"response","id":"7","payload":{"x":"${"a".repeat(LgWebOsMessages.MAX_REPLY)}"}}"""
        assertEquals(LgReply.Unreadable, LgWebOsMessages.reply(tooMuch))
        // Identifier and error text are display data: bounded, no control characters.
        val long = LgWebOsMessages.reply(JSONObject().put("type", "error").put("id", "9".repeat(500)).put("error", "e\u0007" + "r".repeat(500)).toString()) as LgReply.Error
        assertEquals(40, long.id.length)
        assertEquals(200, long.message.length)
        assertFalse(long.message.contains('\u0007'))
    }

    @Test fun theStationListIsReadBoundedAndWithoutBrokenEntries() {
        val payload = JSONObject().put("returnValue", true).put("channelList", JSONArray()
            .put(JSONObject().put("channelId", "id-orf1").put("channelNumber", "1").put("channelName", "ORF1 HD"))
            .put(JSONObject().put("channelId", "id-zdf").put("channelNumber", 4).put("channelName", "ZDF HD"))
            .put(JSONObject().put("channelId", "id-nonumber").put("channelName", "Ohne Nummer"))
            .put(JSONObject().put("channelNumber", "9").put("channelName", "ohne Kennung"))
            .put(JSONObject().put("channelId", "id-noname").put("channelNumber", "10"))
            .put(JSONObject().put("channelId", 12345).put("channelNumber", "11").put("channelName", "Kennung ist Zahl"))
            .put(JSONObject().put("channelId", "id-ctl").put("channelNumber", "12").put("channelName", "Steuer\u0000zeichen"))
            .put(JSONObject().put("channelId", "id-long").put("channelNumber", "13").put("channelName", "n".repeat(81)))
            .put("kein Objekt").put(JSONObject.NULL))
        assertEquals(listOf(TvChannel("id-orf1", "1", "ORF1 HD"), TvChannel("id-zdf", "4", "ZDF HD"), TvChannel("id-nonumber", "", "Ohne Nummer")),
            LgWebOsMessages.channels(payload))
        assertTrue(LgWebOsMessages.channels(JSONObject()).isEmpty())
        assertTrue(LgWebOsMessages.channels(JSONObject().put("channelList", "x")).isEmpty())
        val flood = JSONArray()
        repeat(TvChannels.MAX_CHANNELS + 50) { flood.put(JSONObject().put("channelId", "i$it").put("channelNumber", "$it").put("channelName", "S$it")) }
        assertEquals(TvChannels.MAX_CHANNELS, LgWebOsMessages.channels(JSONObject().put("channelList", flood)).size)
        // From the reply to the order: the whole way for „schalte auf ORF eins“.
        val reply = LgWebOsMessages.reply(JSONObject().put("type", "response").put("id", "3").put("payload", payload).toString()) as LgReply.Response
        val station = (TvChannels.byName("orf eins", LgWebOsMessages.channels(reply.payload)) as TvChannelMatch.Found).channel
        assertEquals("id-orf1", JSONObject(LgWebOsMessages.openChannel(4, station)).getJSONObject("payload").getString("channelId"))
    }

    @Test fun anHdmiInputIsOnlyTakenWhenExactlyOneFits() {
        val payload = JSONObject().put("devices", JSONArray()
            .put(JSONObject().put("id", "HDMI_1").put("label", "Konsole").put("connected", true))
            .put(JSONObject().put("id", "HDMI_2").put("label", "HDMI 2"))
            .put(JSONObject().put("id", "AV_1"))
            .put(JSONObject().put("label", "ohne Kennung")).put(7))
        val inputs = LgWebOsMessages.inputs(payload)
        assertEquals(listOf(TvInput("HDMI_1", "Konsole"), TvInput("HDMI_2", "HDMI 2"), TvInput("AV_1", "AV_1")), inputs)
        assertEquals("HDMI_1", LgWebOsMessages.hdmiInput(1, inputs)!!.id)
        assertEquals("HDMI_2", LgWebOsMessages.hdmiInput(2, inputs)!!.id)
        assertNull(LgWebOsMessages.hdmiInput(3, inputs))
        // Found by label when no identifier fits; two that fit are not decided.
        assertEquals("in-b", LgWebOsMessages.hdmiInput(2, listOf(TvInput("in-a", "HDMI 1"), TvInput("in-b", "HDMI 2")))!!.id)
        assertNull(LgWebOsMessages.hdmiInput(1, listOf(TvInput("x", "HDMI 1"), TvInput("y", "HDMI-1"))))
        assertNull(LgWebOsMessages.hdmiInput(1, listOf(TvInput("HDMI_10", "HDMI 10"), TvInput("HDMI_11", "HDMI 11"))))
        val many = JSONArray()
        repeat(100) { many.put(JSONObject().put("id", "IN_$it")) }
        assertEquals(LgWebOsMessages.MAX_INPUTS, LgWebOsMessages.inputs(JSONObject().put("devices", many)).size)
    }

    // ── Sony Simple IP control ──────────────────────────────────────────────────────────────────────────────

    private fun frames(command: HomeCommand) = (SonySimpleIpMessages.request(command) as SonyRequest.Frames).frames.map { String(it, Charsets.US_ASCII) }

    @Test fun sonyMessagesAreTheDocumentedTwentyFourBytes() {
        assertEquals(20_060, SonySimpleIpMessages.PORT)
        // The documentation's own examples: power off, power on, volume 29.
        assertEquals(listOf("*SCPOWR0000000000000000\n"), frames(HomeCommand.PowerOff))
        assertEquals(listOf("*SCPOWR0000000000000001\n"), frames(HomeCommand.PowerOn))
        assertEquals(listOf("*SCVOLU0000000000000029\n"), frames(HomeCommand.VolumeSet(29)))
        assertEquals(listOf("*SCVOLU0000000000000000\n"), frames(HomeCommand.VolumeSet(0)))
        assertEquals(listOf("*SCVOLU0000000000000100\n"), frames(HomeCommand.VolumeSet(100)))
        assertEquals(listOf("*SCAMUT0000000000000001\n"), frames(HomeCommand.Mute(true)))
        assertEquals(listOf("*SCAMUT0000000000000000\n"), frames(HomeCommand.Mute(false)))
        // setInput: HDMI is kind 1, the port stands in the last four characters.
        assertEquals(listOf("*SCINPT0000000100000001\n"), frames(HomeCommand.SourceHdmi(1)))
        assertEquals(listOf("*SCINPT0000000100000004\n"), frames(HomeCommand.SourceHdmi(4)))
        // The IR table: volume up 30, down 31, channel up 33, down 34.
        assertEquals(listOf("*SCIRCC0000000000000030\n"), frames(HomeCommand.VolumeUp))
        assertEquals(listOf("*SCIRCC0000000000000031\n"), frames(HomeCommand.VolumeDown))
        assertEquals(listOf("*SCIRCC0000000000000033\n"), frames(HomeCommand.ChannelUp))
        assertEquals(listOf("*SCIRCC0000000000000034\n"), frames(HomeCommand.ChannelDown))
        assertEquals("*SEPOWR################\n", String(SonySimpleIpMessages.powerEnquiry(), Charsets.US_ASCII))
        val all = listOf(HomeCommand.PowerOn, HomeCommand.PowerOff, HomeCommand.VolumeSet(7), HomeCommand.VolumeUp, HomeCommand.VolumeDown,
            HomeCommand.Mute(true), HomeCommand.ChannelUp, HomeCommand.ChannelDown, HomeCommand.ChannelNumber(9_999), HomeCommand.SourceHdmi(9))
        assertTrue(all.flatMap { (SonySimpleIpMessages.request(it) as SonyRequest.Frames).frames }.all { it.size == SonySimpleIpMessages.LENGTH })
    }

    @Test fun aStationNumberIsKeyedInDigitByDigit() {
        // Num1 = 18 … Num9 = 26, Num0 = 27.
        assertEquals(listOf("*SCIRCC0000000000000021\n"), frames(HomeCommand.ChannelNumber(4)))
        assertEquals(listOf("*SCIRCC0000000000000018\n", "*SCIRCC0000000000000027\n", "*SCIRCC0000000000000020\n"), frames(HomeCommand.ChannelNumber(103)))
        assertEquals(listOf("*SCIRCC0000000000000026\n", "*SCIRCC0000000000000026\n", "*SCIRCC0000000000000026\n", "*SCIRCC0000000000000026\n"),
            frames(HomeCommand.ChannelNumber(9_999)))
        assertEquals(listOf("*SCIRCC0000000000000027\n"), frames(HomeCommand.ChannelNumber(0)))
        assertTrue((SonySimpleIpMessages.request(HomeCommand.ChannelName("orf 1")) as SonyRequest.Unsupported).reason.contains("Senderliste"))
    }

    @Test fun sonyAnswersAreReadStrictly() {
        // The documentation's example: the answer to power off, followed by the notification.
        val both = SonySimpleIpMessages.messages("*SAPOWR0000000000000000\n*SNPOWR0000000000000000\n".toByteArray())!!
        assertEquals(listOf(SonyMessage(false, "POWR", "0000000000000000"), SonyMessage(true, "POWR", "0000000000000000")), both)
        assertTrue(both[0].success && !both[0].error && !both[0].notFound)
        val error = SonySimpleIpMessages.messages("*SAVOLUFFFFFFFFFFFFFFFF\n".toByteArray())!!.single()
        assertTrue(error.error && !error.success)
        assertNull(error.value)
        assertTrue(SonySimpleIpMessages.messages("*SAINPTNNNNNNNNNNNNNNNN\n".toByteArray())!!.single().notFound)
        assertEquals(29, SonySimpleIpMessages.messages("*SAVOLU0000000000000029\n".toByteArray())!!.single().value)
        assertEquals(0, both[0].value)
        assertNull(SonySimpleIpMessages.messages("*SAVOLU9999999999999999\n".toByteArray())!!.single().value)
        assertNull(SonySimpleIpMessages.messages("*SABADR192.168.0.14####\n".toByteArray())!!.single().value)
        // Not exactly whole messages from the television: nothing is read.
        listOf("", "*SAPOWR0000000000000000", "*SAPOWR0000000000000000\n*", "*SCPOWR0000000000000000\n", "*SEPOWR################\n",
            "#SAPOWR0000000000000000\n", "*XAPOWR0000000000000000\n", "*SApowr0000000000000000\n", "*SAPOWR000000000000000\n\n",
            "*SAPOWR00000000\u000000000000\n".take(24), "*SAPOWR0000000000000000\r", "*SAPO\nR0000000000000000\n")
            .forEach { assertNull(it, SonySimpleIpMessages.messages(it.toByteArray(Charsets.ISO_8859_1))) }
        val flood = "*SNVOLU0000000000000001\n".repeat(SonySimpleIpMessages.MAX_MESSAGES + 1).toByteArray()
        assertNull(SonySimpleIpMessages.messages(flood))
        assertEquals(SonySimpleIpMessages.MAX_MESSAGES, SonySimpleIpMessages.messages(flood, flood.size - 24)!!.size)
        assertNull(SonySimpleIpMessages.messages(ByteArray(24), 48))
        assertNull(SonySimpleIpMessages.messages(ByteArray(24), -24))
    }

    // ── Wake-on-LAN ─────────────────────────────────────────────────────────────────────────────────────────

    @Test fun theMagicPacketIsSixFfAndTheAddressSixteenTimes() {
        val address = WakeOnLan.hardwareAddress("a8:23:fe:01:02:03")!!
        assertArrayEquals(byteArrayOf(0xA8.toByte(), 0x23, 0xFE.toByte(), 1, 2, 3), address)
        assertArrayEquals(address, WakeOnLan.hardwareAddress("A8-23-FE-01-02-03"))
        val packet = WakeOnLan.magicPacket(address)
        assertEquals(102, packet.size)
        assertTrue(packet.take(6).all { it == 0xFF.toByte() })
        for (repeat in 0 until 16) assertArrayEquals(address, packet.copyOfRange(6 + repeat * 6, 12 + repeat * 6))
        assertTrue(runCatching { WakeOnLan.magicPacket(ByteArray(5)) }.isFailure)
        assertTrue(runCatching { WakeOnLan.magicPacket(ByteArray(7)) }.isFailure)
    }

    @Test fun onlyTheAddressOfOneDeviceIsAccepted() {
        listOf(null, "", "a8:23:fe:01:02", "a8:23:fe:01:02:03:04", "a8:23:fe:01:02:0g", "a823fe010203", "a8:23:fe-01:02:03",
            "a8:23:fe:01:02:3", " a8:23:fe:01:02:03", "a8:23:fe:01:02:03\n", "00:00:00:00:00:00", "ff:ff:ff:ff:ff:ff",
            "01:00:5e:00:00:fb", "a8.23.fe.01.02.03", "+8:23:fe:01:02:03", "-8:23:fe:01:02:03", "٠٠:23:fe:01:02:03")
            .forEach { assertNull(it.toString(), WakeOnLan.hardwareAddress(it)) }
    }
}
