package at.heinz.deviceai.car

import at.heinz.deviceai.car.CarAdapterSession.Action
import at.heinz.deviceai.car.CarAdapterSession.Stop
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/**
 * A scripted adapter for the tests. CONSTRUCTED: its replies are written after the ELM327 data sheet ELM327DSI
 * (prompt, echo, "OK", "?", "SEARCHING...", "12.6V", "A6", the frame "7E8 06 41 00 BE 3F B8 13") and after the
 * frame layout described there. No reply was recorded from an adapter or from a vehicle.
 */
internal class ConstructedAdapter(private val version: String = "2.1", overrides: Map<String, String?> = emptyMap()) {
    val written = ArrayList<String>()

    private val replies: MutableMap<String, String?> = linkedMapOf<String, String?>(
        // Echo is still on for the first two commands.
        "ATZ" to "ATZ\r\r\rELM327 v$version\r\r>",
        "ATE0" to "ATE0\rOK\r\r>",
        "ATL0" to "OK\r\r>", "ATS0" to "OK\r\r>", "ATH1" to "OK\r\r>", "ATM0" to "OK\r\r>",
        "ATI" to "ELM327 v$version\r\r>",
        "AT@1" to "OBDII to RS232 Interpreter\r\r>",
        "ATRV" to "12.6V\r\r>",
        "ATSP0" to "OK\r\r>",
        "0100" to "SEARCHING...\r7E8064100BE3FB813\r\r>",
        "ATDPN" to "A6\r\r>",
        // Constructed continuation bitmaps: 21, 30, 31 and "more follows"; then 42 alone.
        "0120" to "7E806412080018001\r\r>",
        "0140" to "7E806414040000000\r\r>",
        "010C" to "7E804410C1AF8\r\r>",
        "0105" to "7E80341057B\r\r>",
        "03" to "7E80443010133\r\r>",
        "0902" to "7E81014490201314434\r7E82147503030523535\r7E82242313233343536\r\r>",
    ).also { it.putAll(overrides) }

    /** The reply to what was written; null means the adapter stays silent. */
    fun reply(text: String): String? {
        written += text
        assertTrue("a command ends with one carriage return", text.endsWith("\r") && text.count { it == '\r' } == 1)
        return replies.getOrDefault(text.dropLast(1), "NO DATA\r\r>")
    }
}

class CarAdapterSessionTest {
    private val setupOrder = listOf("ATZ", "ATE0", "ATL0", "ATS0", "ATH1", "ATM0", "ATI", "AT@1", "ATRV", "ATSP0", "0100", "ATDPN", "0120", "0140")
    private var now = 1_000L

    /** Feeds the adapter's replies until the session stops writing. Every written text is checked on the way. */
    private fun run(session: CarAdapterSession, adapter: ConstructedAdapter, first: Action): Action {
        var action = first
        while (action is Action.Write) {
            assertOnlyAReadOrSetting(action.text)
            assertEquals(action.deadlineMs, session.deadlineMs)
            val reply = adapter.reply(action.text) ?: return action
            now += 20
            action = session.received(reply, now)
        }
        return action
    }

    private fun assertOnlyAReadOrSetting(text: String) {
        val wire = text.dropLast(1)
        val admission = CarCommandGuard.admit(wire)
        assertTrue(wire, admission is CarCommandGuard.Admission.Allowed)
        val command = (admission as CarCommandGuard.Admission.Allowed).command
        assertEquals(wire, command.wire)
        assertTrue(wire, command is CarCommand.Adapter || command.service in setOf(0x01, 0x02, 0x03, 0x07, 0x09, 0x0A))
    }

    private fun ready(adapter: ConstructedAdapter = ConstructedAdapter(), limits: AdapterLimits = AdapterLimits()): Pair<CarAdapterSession, AdapterProfile> {
        val session = CarAdapterSession(limits)
        val action = run(session, adapter, session.start(now))
        assertTrue(action.toString(), action is Action.Ready)
        return session to (action as Action.Ready).profile
    }

    private fun stopped(action: Action, reason: Stop): Action.Stopped {
        assertTrue(action.toString(), action is Action.Stopped)
        assertEquals(reason, (action as Action.Stopped).reason)
        assertTrue(action.message.length in 20..300)
        return action
    }

    private fun answer(action: Action): CarReply {
        assertTrue(action.toString(), action is Action.Answer)
        return (action as Action.Answer).reply
    }

    // ---- setup ----

    @Test
    fun theSetupRunsInItsFixedOrderAndEndsReady() {
        val adapter = ConstructedAdapter()
        val (session, profile) = ready(adapter)
        assertEquals(setupOrder.map { it + "\r" }, adapter.written)
        assertSame(profile, session.profile)
        assertNull(session.deadlineMs)
        assertEquals(AdapterVerdict.PLAUSIBLE, profile.identity.verdict)
        assertEquals("2.1", profile.identity.reported)
        assertEquals("OBDII to RS232 Interpreter", profile.identity.description)
        assertTrue(profile.identity.reasons.isEmpty())
        assertTrue(profile.identity.sentence.contains("nicht beweisen"))
        assertEquals(12.6, profile.voltage!!, 1e-9)
        assertEquals(6, profile.protocol)
        assertEquals(3, profile.identifierDigits)
        assertEquals("CAN, 11-Bit-Kennung, 500 kBaud", profile.protocolLabel)
        assertEquals(listOf(0x7E8), profile.ecus)
        assertEquals(setOf(0x01, 0x03, 0x04, 0x05, 0x06, 0x07, 0x0B, 0x0C, 0x0D, 0x0E, 0x0F, 0x10, 0x11, 0x13, 0x14, 0x15, 0x1C, 0x1F, 0x20,
            0x21, 0x30, 0x31, 0x40, 0x42), profile.supported)
        assertTrue(profile.notes.isEmpty())
    }

    @Test
    fun theFirstRequestGetsTheLongSearchTimeAndTheResetItsOwn() {
        val limits = AdapterLimits(commandTimeoutMs = 300, resetTimeoutMs = 700, searchTimeoutMs = 9_000)
        val session = CarAdapterSession(limits)
        val adapter = ConstructedAdapter()
        var action = session.start(now)
        val waits = LinkedHashMap<String, Long>()
        while (action is Action.Write) {
            waits[action.text.dropLast(1)] = action.deadlineMs - now
            action = session.received(adapter.reply(action.text)!!, now)
        }
        assertEquals(700L, waits["ATZ"])
        assertEquals(9_000L, waits["0100"])
        assertEquals(setOf(300L), (waits - "ATZ" - "0100").values.toSet())
        assertEquals(AdapterLimits(), AdapterLimits(2_500, 5_000, 15_000))
        try { AdapterLimits(commandTimeoutMs = 0); fail("no timeout at all") } catch (expected: IllegalArgumentException) { }
    }

    @Test
    fun theReplyMayArriveInAnyPieces() {
        val adapter = ConstructedAdapter()
        val session = CarAdapterSession()
        var action = session.start(now)
        while (action is Action.Write) {
            val reply = adapter.reply(action.text)!!
            var result: Action = Action.None
            for (char in reply) {
                assertSame(Action.None, result)
                result = session.received(char.toString(), ++now)
            }
            action = result
        }
        assertTrue(action is Action.Ready)
        assertEquals(setupOrder.size, adapter.written.size)
        assertEquals(24, (action as Action.Ready).profile.supported.size)
    }

    @Test
    fun aVersionThatWasNeverReleasedIsCalledFalse() {
        for (version in listOf("1.5", "1.4a", "2.5", "9.9", "1.5a")) {
            val (_, profile) = ready(ConstructedAdapter(version))
            assertEquals(version, AdapterVerdict.FALSE_VERSION, profile.identity.verdict)
            assertTrue(profile.identity.reasons.single().contains("nie herausgegeben"))
            assertTrue(profile.identity.sentence.contains("stimmt nicht"))
        }
        for (version in AdapterIdentities.RELEASED) {
            assertEquals(version, AdapterVerdict.PLAUSIBLE, ready(ConstructedAdapter(version)).second.identity.verdict)
        }
        assertEquals("1.4b", ready(ConstructedAdapter("1.4B")).second.identity.reported)
    }

    @Test
    fun anAdapterThatClaimsANewVersionButLacksItsCommandsIsCalledFalse() {
        // Constructed: claims v2.1, does not know "spaces off" (there since v1.3) and so keeps printing spaces.
        val spaced = ConstructedAdapter("2.1", mapOf("ATS0" to "?\r\r>", "0100" to "SEARCHING...\r7E8 06 41 00 BE 3F B8 13\r\r>",
            "0120" to "7E8 06 41 20 80 01 80 01\r\r>", "0140" to "7E8 06 41 40 40 00 00 00\r\r>", "010C" to "7E8 04 41 0C 1A F8\r\r>"))
        val (session, profile) = ready(spaced)
        assertEquals(AdapterVerdict.FALSE_VERSION, profile.identity.verdict)
        assertTrue(profile.identity.reasons.single().contains("ATS0"))
        // The replies are read all the same.
        assertEquals(24, profile.supported.size)
        val reply = answer(run(session, spaced, session.ask(CarCommand.LiveData.of(0x0C)!!, now)))
        assertEquals(listOf(ObdAnswer.Positive(0x7E8, listOf(0x1A, 0xF8))), reply.answers.positive)

        // The same gap is consistent for a version before 1.3: limited, not false.
        val old = ready(ConstructedAdapter("1.2a", mapOf("ATS0" to "?\r\r>"))).second
        assertEquals(AdapterVerdict.LIMITED, old.identity.verdict)
        assertTrue(old.identity.sentence.contains("versteht aber nicht alles"))
    }

    @Test
    fun missingOptionalCommandsLimitTheAdapterButDoNotStopIt() {
        val adapter = ConstructedAdapter("1.4b", mapOf("ATL0" to "?\r\r>", "ATM0" to "?\r\r>", "ATI" to "?\r\r>", "AT@1" to "?\r\r>", "ATRV" to "?\r\r>"))
        val (_, profile) = ready(adapter)
        assertEquals(AdapterVerdict.LIMITED, profile.identity.verdict)
        assertEquals(5, profile.identity.reasons.size)
        assertNull(profile.voltage)
        assertEquals("", profile.identity.description)
        assertTrue(profile.notes.single().contains("merken"))
        assertEquals(setupOrder.size, adapter.written.size)
    }

    @Test
    fun anAdapterThatChangesItsVersionBetweenTwoQueriesIsCalledFalse() {
        val profile = ready(ConstructedAdapter("1.4b", mapOf("ATI" to "ELM327 v2.2\r\r>"))).second
        assertEquals(AdapterVerdict.FALSE_VERSION, profile.identity.verdict)
        assertTrue(profile.identity.reasons.single().contains("2.2"))
    }

    @Test
    fun aRequiredSettingThatIsNotConfirmedEndsTheSetup() {
        for (command in listOf("ATE0", "ATH1", "ATSP0")) {
            val adapter = ConstructedAdapter(overrides = mapOf(command to "?\r\r>"))
            val session = CarAdapterSession()
            stopped(run(session, adapter, session.start(now)), Stop.SETUP_FAILED)
            assertEquals(command + "\r", adapter.written.last())
            assertNull(session.profile)
        }
    }

    @Test
    fun outputFromBeforeTheResetIsNotTakenForItsAnswer() {
        // Constructed: a prompt and the end of an old reply are still on the line when the reset is sent.
        val adapter = ConstructedAdapter("1.4b", mapOf("ATZ" to "41 0C 1A F8\r\r>\r>ATZ\r\r\rELM327 v1.4b\r\r>"))
        val (_, profile) = ready(adapter)
        assertEquals("1.4b", profile.identity.reported)
        // What an adapter says before anything was asked is not read at all.
        val early = CarAdapterSession()
        assertSame(Action.None, early.received("ELM327 v1.5\r\r>LV RESET\r", now))
        assertTrue(run(early, ConstructedAdapter(), early.start(now)) is Action.Ready)
    }

    @Test
    fun withoutAnElm327ThereIsNoSession() {
        val silent = CarAdapterSession()
        val write = silent.start(now) as Action.Write
        assertEquals("ATZ\r", write.text)
        assertSame(Action.None, silent.tick(write.deadlineMs - 1))
        stopped(silent.tick(write.deadlineMs), Stop.NO_ADAPTER)

        val other = CarAdapterSession()
        val begun = other.start(now) as Action.Write
        assertSame(Action.None, other.received("ATZ\r\rOBD ADAPTER 3000\r\r>", now + 5))
        assertSame(Action.None, other.received("OK\r>?\r>", now + 6))
        stopped(other.tick(begun.deadlineMs), Stop.NO_ADAPTER)
    }

    @Test
    fun noVehicleNoSession() {
        val unable = ConstructedAdapter(overrides = mapOf("0100" to "SEARCHING...\rUNABLE TO CONNECT\r\r>"))
        val first = CarAdapterSession()
        assertTrue(stopped(run(first, unable, first.start(now)), Stop.NO_VEHICLE).message.contains("Zündung"))
        assertEquals("0100\r", unable.written.last())

        for (reply in listOf("SEARCHING...\rNO DATA\r\r>", "\r>", "SEARCHING...\rHELLO\r\r>")) {
            val session = CarAdapterSession()
            stopped(run(session, ConstructedAdapter(overrides = mapOf("0100" to reply)), session.start(now)), Stop.NO_VEHICLE)
        }
        for (reply in listOf("CAN ERROR\r\r>", "SEARCHING...\rBUS INIT: ...ERROR\r\r>", "BUS BUSY\r\r>", "FB ERROR\r\r>", "BUFFER FULL\r\r>",
            "7E8 06 41 00 BE 3F <DATA ERROR\r\r>", "STOPPED\r\r>")) {
            val session = CarAdapterSession()
            stopped(run(session, ConstructedAdapter(overrides = mapOf("0100" to reply)), session.start(now)), Stop.BUS_PROBLEM)
        }
        // A reply that names no control unit of the legislated range, or does not answer the request.
        for (reply in listOf("7DF064100BE3FB813\r\r>", "7E803410D32\r\r>", "7E8064100BE3FB8\r\r>", "4100BE3FB813\r\r>")) {
            val session = CarAdapterSession()
            val adapter = ConstructedAdapter(overrides = mapOf("0100" to reply))
            stopped(run(session, adapter, session.start(now)), Stop.NO_VEHICLE)
            assertEquals("ATDPN\r", adapter.written.last())
        }
    }

    @Test
    fun onlyTheCanProtocolsAreEvaluated() {
        for (number in listOf("A3", "3", "1", "A5", "AA", "B", "0", "A0", "", "6 7", "A66", "OK")) {
            val session = CarAdapterSession()
            val action = run(session, ConstructedAdapter(overrides = mapOf("ATDPN" to "$number\r\r>")), session.start(now))
            assertTrue(number, stopped(action, Stop.UNSUPPORTED_PROTOCOL).message.contains("nichts geraten"))
        }
        val wide = mapOf("ATDPN" to "A7\r\r>", "0100" to "SEARCHING...\r18DAF110064100BE3FB813\r\r>", "0120" to "18DAF11006412080018000\r\r>")
        val profile = ready(ConstructedAdapter(overrides = wide)).second
        assertEquals(7, profile.protocol)
        assertEquals(8, profile.identifierDigits)
        assertEquals(listOf(0x18DAF110), profile.ecus)
        assertEquals("CAN, 29-Bit-Kennung, 500 kBaud", profile.protocolLabel)
        assertEquals(8, ready(ConstructedAdapter(overrides = wide + ("ATDPN" to "9\r\r>"))).second.identifierDigits)
        assertEquals(3, ready(ConstructedAdapter(overrides = mapOf("ATDPN" to "a8\r\r>"))).second.identifierDigits)
    }

    @Test
    fun severalControlUnitsAreKeptApart() {
        val adapter = ConstructedAdapter(overrides = mapOf(
            "0100" to "SEARCHING...\r7E8064100BE3FB813\r7E906410080000000\r\r>",
            "0120" to "7E806412080018000\r\r>"))
        val profile = ready(adapter).second
        assertEquals(listOf(0x7E8, 0x7E9), profile.ecus)
        assertEquals(setOf(0x01), profile.supportedBy[0x7E9])
        assertTrue(0x21 in profile.supportedBy.getValue(0x7E8))
        assertFalse(adapter.written.contains("0140\r"))
    }

    @Test
    fun anAnnouncedBitmapThatIsNotAnsweredEndsTheScanWithANote() {
        val adapter = ConstructedAdapter(overrides = mapOf("0120" to "NO DATA\r\r>"))
        val profile = ready(adapter).second
        assertTrue(profile.notes.single().contains("20"))
        assertFalse(adapter.written.contains("0140\r"))
        assertTrue(profile.supported.none { it > 0x20 })
    }

    @Test
    fun theScanNeverAsksMoreThanTheEightBitmaps() {
        // Constructed, hostile: every bitmap claims everything, including that another one follows.
        val all = listOf("00", "20", "40", "60", "80", "A0", "C0", "E0").associate { "01$it" to "7E80641${it}FFFFFFFF\r\r>" }
        val adapter = ConstructedAdapter(overrides = all + ("0100" to "SEARCHING...\r7E8064100FFFFFFFF\r\r>"))
        val profile = ready(adapter).second
        assertEquals((0x01..0xFF).toSet(), profile.supported)
        assertEquals(10 + 1 + 1 + 7, adapter.written.size)
        assertEquals("01E0\r", adapter.written.last())
    }

    // ---- asking ----

    @Test
    fun aRequestIsAnsweredWithWhatTheControlUnitSaid() {
        val adapter = ConstructedAdapter()
        val (session, _) = ready(adapter)
        val speed = answer(run(session, adapter, session.ask(CarCommand.LiveData.of(0x0C)!!, now)))
        assertEquals("010C\r", adapter.written.last())
        assertEquals(1726.0, LivePid.ENGINE_SPEED.decode(speed.answers.positive.single().values)!!, 0.0)
        assertTrue(speed.flaws.isEmpty() && speed.lines.isEmpty() && speed.statuses.isEmpty())

        val coolant = answer(run(session, adapter, session.ask(CarCommand.LiveData.of(0x05)!!, now)))
        assertEquals(83.0, LivePid.COOLANT_TEMPERATURE.decode(coolant.answers.positive.single().values)!!, 0.0)

        val codes = answer(run(session, adapter, session.ask(CarCommand.Faults.STORED, now)))
        assertEquals(listOf("P0133"), ObdFaults.decode(codes.answers.positive.single().values))

        val vin = answer(run(session, adapter, session.ask(CarCommand.VehicleInfo.VIN, now)))
        assertEquals("1D4GP00R55B123456", ObdVin.decode(vin.answers.positive.single().values)!!.full)

        val nothing = answer(run(session, adapter, session.ask(CarCommand.Faults.PERMANENT, now)))
        assertEquals(setOf(ElmStatus.NO_DATA), nothing.statuses)
        assertTrue(nothing.answers.positive.isEmpty() && nothing.answers.negative.isEmpty())

        val voltage = answer(run(session, adapter, session.ask(CarCommand.Adapter.VOLTAGE, now)))
        assertEquals(12.6, CarAdapterSession.voltageOf(voltage.lines)!!, 1e-9)
    }

    @Test
    fun anAdapterThatKeepsEchoingIsStillReadCorrectly() {
        // Constructed: says OK to "echo off" and echoes all the same.
        val adapter = ConstructedAdapter(overrides = mapOf("010C" to "010C\r7E804410C1AF8\r\r>", "03" to "03\r7E80443010133\r\r>"))
        val (session, _) = ready(adapter)
        assertEquals(listOf(0x1A, 0xF8), answer(run(session, adapter, session.ask(CarCommand.LiveData.of(0x0C)!!, now))).answers.positive.single().values)
        assertEquals(listOf(0x01, 0x01, 0x33), answer(run(session, adapter, session.ask(CarCommand.Faults.STORED, now))).answers.positive.single().values)
    }

    @Test
    fun anAnswerToSomethingElseIsNotTakenForTheAnswer() {
        val adapter = ConstructedAdapter(overrides = mapOf("010C" to "7E803410D32\r7E8037F0112\r7E9037F0178\r\r>", "010D" to "7F0\r7E8\r\r>"))
        val (session, _) = ready(adapter)
        val reply = answer(run(session, adapter, session.ask(CarCommand.LiveData.of(0x0C)!!, now)))
        assertTrue(reply.answers.positive.isEmpty())
        assertEquals(listOf(ObdAnswer.Negative(0x7E8, 0x12)), reply.answers.negative)
        assertEquals(setOf(0x7E9), reply.answers.pending)
        assertEquals(1, reply.answers.foreign)
        val broken = answer(run(session, adapter, session.ask(CarCommand.LiveData.of(0x0D)!!, now)))
        assertEquals(listOf(CanFlaw.LINE_FORMAT, CanFlaw.LINE_FORMAT), broken.flaws)
        assertTrue(broken.answers.positive.isEmpty())
    }

    @Test
    fun aDamagedReplyIsNotDecoded() {
        for (reply in listOf("7E804410C1AF8\r7E9 04 41 0C <DATA ERROR\r\r>", "7E804410C1AF8\rBUFFER FULL\r\r>", "7E804410C1AF8\rSTOPPED\r\r>",
            "?\r\r>", "7E804410C1AF8\r7E9 04 41 <RX ERROR\r\r>", "ERR94\r\r>")) {
            val adapter = ConstructedAdapter(overrides = mapOf("010C" to reply))
            val (session, _) = ready(adapter)
            val result = answer(run(session, adapter, session.ask(CarCommand.LiveData.of(0x0C)!!, now)))
            assertTrue(reply, result.answers.positive.isEmpty())
            assertTrue(reply, result.statuses.isNotEmpty())
            // The session goes on.
            assertTrue(session.ask(CarCommand.LiveData.of(0x05)!!, now) is Action.Write)
        }
    }

    @Test
    fun aLostVehicleEndsTheSession() {
        for (reply in listOf("CAN ERROR\r\r>", "UNABLE TO CONNECT\r\r>", "SEARCHING...\r7E804410C1AF8\r\r>", "BUS ERROR\r\r>", "BUS BUSY\r\r>", "FB ERROR\r\r>")) {
            val adapter = ConstructedAdapter(overrides = mapOf("010C" to reply))
            val (session, _) = ready(adapter)
            val action = stopped(run(session, adapter, session.ask(CarCommand.LiveData.of(0x0C)!!, now)), Stop.VEHICLE_LOST)
            assertSame(action, session.ask(CarCommand.LiveData.of(0x05)!!, now))
        }
    }

    @Test
    fun aResetOfTheAdapterEndsTheSession() {
        for (reply in listOf("LV RESET\r\r>", "\r\rELM327 v2.1\r\r>", "7E804410C1AF8\rELM327 v1.5\r\r>")) {
            val adapter = ConstructedAdapter(overrides = mapOf("010C" to reply))
            val (session, _) = ready(adapter)
            stopped(run(session, adapter, session.ask(CarCommand.LiveData.of(0x0C)!!, now)), Stop.ADAPTER_RESET)
        }
        // While idle.
        val (idle, _) = ready()
        assertSame(Action.None, idle.received("\r\rLV RE", now))
        stopped(idle.received("SET\r", now), Stop.ADAPTER_RESET)
        val (greeted, _) = ready()
        stopped(greeted.received("\r\rELM327 v2.1\r\r>", now), Stop.ADAPTER_RESET)
        // During the setup, where no identification is asked for.
        val session = CarAdapterSession()
        stopped(run(session, ConstructedAdapter(overrides = mapOf("ATH1" to "LV RESET\r\r>")), session.start(now)), Stop.ADAPTER_RESET)
    }

    @Test
    fun aRequestThatIsNotAnsweredInTimeEndsTheSession() {
        val adapter = ConstructedAdapter(overrides = mapOf("010C" to null))
        val (session, _) = ready(adapter)
        val write = run(session, adapter, session.ask(CarCommand.LiveData.of(0x0C)!!, now)) as Action.Write
        assertEquals(now + 2_500, write.deadlineMs)
        assertSame(Action.None, session.tick(write.deadlineMs - 1))
        assertSame(Action.None, session.received("7E804410C", write.deadlineMs - 1))
        val action = stopped(session.tick(write.deadlineMs), Stop.TIMEOUT)
        // The late rest of the answer changes nothing, and nothing is written any more.
        assertSame(action, session.received("1AF8\r\r>", write.deadlineMs + 1))
        assertSame(action, session.ask(CarCommand.LiveData.of(0x05)!!, write.deadlineMs + 2))
        assertSame(action, session.askText("0105", write.deadlineMs + 2))
        assertSame(action, session.start(write.deadlineMs + 3))
        assertSame(action, session.tick(write.deadlineMs + 4))
        assertNull(session.deadlineMs)

        // A complete reply that arrives after the deadline is late as well.
        val (late, _) = ready()
        val asked = late.ask(CarCommand.LiveData.of(0x0C)!!, now) as Action.Write
        stopped(late.received("7E804410C1AF8\r\r>", asked.deadlineMs), Stop.TIMEOUT)

        // During the setup.
        val setup = CarAdapterSession()
        val stuck = run(setup, ConstructedAdapter(overrides = mapOf("ATH1" to null)), setup.start(now)) as Action.Write
        assertEquals("ATH1\r", stuck.text)
        stopped(setup.tick(stuck.deadlineMs), Stop.TIMEOUT)
    }

    @Test
    fun aFloodWithoutPromptEndsTheSession() {
        val (session, _) = ready()
        assertTrue(session.ask(CarCommand.LiveData.of(0x0C)!!, now) is Action.Write)
        var action: Action = Action.None
        var sent = 0
        while (action === Action.None && sent < 100) {
            action = session.received("7E804410C1AF8\r".repeat(100), now)
            sent++
        }
        stopped(action, Stop.OVERSIZED)
        assertTrue(sent * 1_400 <= ElmReplies.MAX_CHARS + 1_400)

        val (second, _) = ready()
        assertTrue(second.ask(CarCommand.LiveData.of(0x0C)!!, now) is Action.Write)
        stopped(second.received("F".repeat(ElmReplies.MAX_CHARS + 1), now), Stop.OVERSIZED)

        // Too many lines inside the size limit.
        val (third, _) = ready()
        assertTrue(third.ask(CarCommand.LiveData.of(0x0C)!!, now) is Action.Write)
        stopped(third.received("7E803410D32\r".repeat(ElmReplies.MAX_LINES + 1) + ">", now), Stop.OVERSIZED)

        // A flood of prompts during the reset is neither an answer nor a loop.
        val reset = CarAdapterSession()
        val write = reset.start(now) as Action.Write
        assertSame(Action.None, reset.received(">".repeat(ElmReplies.MAX_CHARS), now))
        stopped(reset.tick(write.deadlineMs), Stop.NO_ADAPTER)
    }

    @Test
    fun dataNobodyAskedForEndsTheSessionBeforeTheNextRequest() {
        val (session, _) = ready()
        assertSame(Action.None, session.received("7E804410C1AF8\r\r>", now))
        stopped(session.ask(CarCommand.LiveData.of(0x0C)!!, now), Stop.UNEXPECTED_DATA)

        // Text after the prompt of a reply belongs to no request either.
        val adapter = ConstructedAdapter(overrides = mapOf("010C" to "7E804410C1AF8\r\r>7E803410D32\r"))
        val (trailing, _) = ready(adapter)
        answer(run(trailing, adapter, trailing.ask(CarCommand.LiveData.of(0x0C)!!, now)))
        stopped(trailing.ask(CarCommand.LiveData.of(0x0D)!!, now), Stop.UNEXPECTED_DATA)

        // The adapter's own alerts are tolerated.
        val (alerted, _) = ready()
        assertSame(Action.None, alerted.received("\rACT ALERT\r\n!LP ALERT\r>\r", now))
        assertTrue(alerted.ask(CarCommand.LiveData.of(0x0C)!!, now) is Action.Write)

        // An endless stream while idle.
        val (flooded, _) = ready()
        var action: Action = Action.None
        repeat(40) { if (action === Action.None) action = flooded.received("ACT ALERT\r", now) }
        stopped(action, Stop.UNEXPECTED_DATA)
    }

    // ---- what cannot be asked ----

    @Test
    fun nothingButAReadEverReachesTheAdapter() {
        val adapter = ConstructedAdapter()
        val (session, _) = ready(adapter)
        val before = adapter.written.size
        val refused = listOf("04", "0 4", "04\r", "14FFFFFF", "0801", "2F110003", "3101FF00", "1003", "2701", "2EF19031", "3E00",
            "22F190", "0904", "ATSH7E0", "at sh 7e0", "ATZ\rATPP0CSV01", "ATMA", "010C\r04", "010C1", "", " ", "0100000000", "\u0000", "Lösch den Fehlerspeicher")
        for (raw in refused) {
            val action = session.askText(raw, now)
            assertTrue(raw, action is Action.Rejected)
            assertTrue((action as Action.Rejected).message.startsWith("Abgewiesen"))
        }
        // Settings of the adapter are not available one by one either – a reset would silently undo the setup.
        for (command in CarCommand.Adapter.ALL - CarCommand.Adapter.VOLTAGE) {
            assertTrue(command.wire, session.ask(command, now) is Action.Rejected)
            assertTrue(command.wire, session.askText(command.wire, now) is Action.Rejected)
        }
        assertEquals(before, adapter.written.size)
        assertNull(session.deadlineMs)
        // The session is still usable, and a text that is a read passes.
        val reply = answer(run(session, adapter, session.askText("01 0c", now)))
        assertEquals("010C\r", adapter.written.last())
        assertEquals(1, reply.answers.positive.size)
    }

    @Test
    fun oneRequestAtATimeAndOnlyWhenReady() {
        val fresh = CarAdapterSession()
        assertTrue(fresh.ask(CarCommand.LiveData.of(0x0C)!!, now) is Action.Rejected)
        assertSame(Action.None, fresh.tick(now))
        assertTrue(fresh.start(now) is Action.Write)
        assertTrue(fresh.start(now) is Action.Rejected)
        assertTrue(fresh.ask(CarCommand.LiveData.of(0x0C)!!, now) is Action.Rejected)

        val (session, _) = ready()
        assertTrue(session.start(now) is Action.Rejected)
        assertTrue(session.ask(CarCommand.LiveData.of(0x0C)!!, now) is Action.Write)
        assertTrue(session.ask(CarCommand.LiveData.of(0x0D)!!, now) is Action.Rejected)
        assertTrue(session.askText("0105", now) is Action.Rejected)
        assertNotNull(session.deadlineMs)
    }

    @Test
    fun everyTextWrittenInEveryScenarioIsAReadOrAFixedSetting() {
        // The same check runs inside run() for every scenario of this class; here once more over a whole read-out.
        val adapter = ConstructedAdapter()
        val (session, profile) = ready(adapter)
        for (command in CarSurvey.plan(profile, includeVin = true)) run(session, adapter, session.ask(command, now))
        assertTrue(adapter.written.size > setupOrder.size + 5)
        val services = adapter.written.map { it.dropLast(1) }.filter { !it.startsWith("AT") }.map { it.take(2) }.toSet()
        assertEquals(setOf("01", "03", "07", "0A", "09"), services)
        assertTrue(adapter.written.none { it.startsWith("04") || it.startsWith("08") || it.startsWith("2") || it.startsWith("3") || it.startsWith("1") })
    }

    // ---- small parts ----

    @Test
    fun versionsAndVoltagesAreReadStrictly() {
        assertEquals("1.5", AdapterIdentities.version("ELM327 v1.5"))
        assertEquals("1.4b", AdapterIdentities.version("  elm327 V1.4B "))
        for (line in listOf("ELM327", "ELM327 v15", "ELM327 v1.5 ", "ELM329 v2.1", "XELM327 v1.5", "ELM327 v1.5\rOK", "ELM327 v1.55", "ELM327 v1.5ab")) {
            if (line == "ELM327 v1.5 ") assertEquals("1.5", AdapterIdentities.version(line)) else assertNull(line, AdapterIdentities.version(line))
        }
        assertEquals(12.6, CarAdapterSession.voltageOf(listOf("12.6V"))!!, 1e-9)
        assertEquals(14.25, CarAdapterSession.voltageOf(listOf("noise", "14.25 v"))!!, 1e-9)
        for (line in listOf("12.6", "V", "126V", "12,6V", "-12.6V", "112.6V", "12.6V 13.0V", "1e1V", "12.666V")) assertNull(line, CarAdapterSession.voltageOf(listOf(line)))
        assertNull(CarAdapterSession.voltageOf(emptyList()))
        assertEquals(13, AdapterIdentities.RELEASED.size)
        assertFalse("1.5" in AdapterIdentities.RELEASED || "1.4a" in AdapterIdentities.RELEASED)
        assertEquals(AdapterVerdict.FALSE_VERSION, AdapterIdentities.judge("kaputt", null, emptySet(), "").verdict)
    }
}
