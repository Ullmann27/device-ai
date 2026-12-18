package at.heinz.deviceai.car

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

/** A monotonic test clock in milliseconds: it moves only when the link waits or delivers. */
internal class TestCarClock(var now: Long = 10_000L)

/**
 * The plug end of a [CarLink] for tests: every written text goes to a [ConstructedAdapter], its reply comes back on
 * the following reads, [piece] characters at a time. A read that finds nothing waits its whole time on the test
 * clock. Nothing here talks to a device; the replies are the constructed ones of the session tests.
 */
internal class ScriptedCarLink(
    val adapter: ConstructedAdapter,
    private val clock: TestCarClock,
    greeting: String = "",
    private val piece: Int = Int.MAX_VALUE,
) : CarLink {
    private val pending = StringBuilder(greeting)
    var closed = 0
    var writes = 0
    /** From this write on (0 = the first), writing fails as if the connection broke. */
    var breakAtWrite = Int.MAX_VALUE
    /** Thrown by the write with this number, instead of the reply. */
    var refuseAtWrite: Int = Int.MAX_VALUE

    override fun write(text: String) {
        if (closed > 0) throw IOException("geschlossen")
        val number = writes++
        if (number >= breakAtWrite) throw IOException("Verbindung abgerissen")
        if (number == refuseAtWrite) throw SecurityException("Erlaubnis entzogen")
        adapter.reply(text)?.let { pending.append(it) }
    }

    override fun read(waitMs: Long): String {
        if (closed > 0) throw IOException("geschlossen")
        if (pending.isEmpty()) {
            clock.now += waitMs.coerceAtLeast(1L)
            return ""
        }
        clock.now += 5
        val count = minOf(piece, pending.length)
        return pending.substring(0, count).also { pending.delete(0, count) }
    }

    override fun close() {
        closed++
    }
}

/** The phone's side for tests: what is paired, whether Bluetooth is on, what opening a plug does. */
internal class FakeCarPort(
    var radio: CarRadio = CarRadio.ON,
    var paired: List<CarAdapterCandidate> = emptyList(),
    var needed: List<String> = emptyList(),
    var opener: (CarAdapterCandidate) -> CarLink = { throw IOException("kein Stecker im Test") },
) : CarAdapterPort {
    val opened = mutableListOf<CarAdapterCandidate>()
    var radioAsked = 0
    var pairedAsked = 0
    var permissionsAsked = 0
    var pairedFails: RuntimeException? = null

    override fun permissions(): List<String> { permissionsAsked++; return needed }
    override fun radio(): CarRadio { radioAsked++; return radio }
    override fun paired(): List<CarAdapterCandidate> {
        pairedAsked++
        pairedFails?.let { throw it }
        return paired
    }
    override fun open(candidate: CarAdapterCandidate): CarLink {
        opened += candidate
        return opener(candidate)
    }
}

class CarReadoutTest {
    private val clock = TestCarClock()
    private val setup = listOf("ATZ", "ATE0", "ATL0", "ATS0", "ATH1", "ATM0", "ATI", "AT@1", "ATRV", "ATSP0", "0100", "ATDPN", "0120", "0140")
    private val plug = CarAdapterCandidate("OBDII", "00:11:22:33:44:55", classic = true)

    private fun readout(budgetMs: Long = CarReadout.BUDGET_MS) = CarReadout(clock = { clock.now }, budgetMs = budgetMs)

    private fun link(adapter: ConstructedAdapter = ConstructedAdapter(), greeting: String = "", piece: Int = Int.MAX_VALUE) =
        ScriptedCarLink(adapter, clock, greeting, piece)

    /** What was asked of the vehicle after the setup, without the carriage returns. */
    private fun asked(link: ScriptedCarLink): List<String> {
        val all = link.adapter.written.map { it.dropLast(1) }
        assertEquals("the setup comes first, in its order", setup, all.take(setup.size))
        return all.drop(setup.size)
    }

    /** Every written text is exactly one command of the read-only set: adapter settings or services 01, 02, 03, 07, 09, 0A. */
    private fun assertOnlyReads(link: ScriptedCarLink) {
        for (text in link.adapter.written) {
            assertTrue(text, text.endsWith("\r") && text.count { it == '\r' } == 1)
            val admission = CarCommandGuard.admit(text.dropLast(1))
            assertTrue(text, admission is CarCommandGuard.Admission.Allowed)
            val command = (admission as CarCommandGuard.Admission.Allowed).command
            assertTrue(text, command is CarCommand.Adapter || command.service in setOf(0x01, 0x02, 0x03, 0x07, 0x09, 0x0A))
        }
    }

    private fun read(outcome: CarReadOutcome): CarReadOutcome.Read {
        assertTrue(outcome.toString(), outcome is CarReadOutcome.Read)
        return outcome as CarReadOutcome.Read
    }

    private fun failed(outcome: CarReadOutcome): CarReadEnd {
        assertTrue(outcome.toString(), outcome is CarReadOutcome.Failed)
        return (outcome as CarReadOutcome.Failed).end
    }

    @Test fun everyScopeAsksOnlyWhatItNeedsAndOnlyReads() {
        val expected = mapOf(
            CarReadScope.CONNECT to listOf("0101"),
            CarReadScope.FAULTS to listOf("0101", "03", "07", "0A"),
            CarReadScope.VIN to listOf("0101", "0902"),
            CarReadScope.REPORT to listOf("0101", "03", "07", "0A", "011C", "0104", "0105", "010B", "010C", "010D", "010F",
                "0110", "0111", "011F", "0121", "0130", "0131", "0142"),
            CarReadScope.LIVE to listOf("0101", "011C", "0104", "0105", "010B", "010C", "010D", "010F", "0110", "0111",
                "011F", "0121", "0130", "0131", "0142"))
        for (scope in CarReadScope.entries) {
            val wire = link()
            val outcome = read(readout().run(wire, scope))
            assertNull(scope.name, outcome.interruption)
            assertEquals(scope.name, expected.getValue(scope), asked(wire))
            assertEquals(scope.name, expected.getValue(scope).size, outcome.answers)
            assertOnlyReads(wire)
        }
    }

    @Test fun theFaultListsAreReadAndWhatWasNotAnsweredStaysOpen() {
        val outcome = read(readout().run(link(), CarReadScope.FAULTS))
        val findings = outcome.findings
        assertEquals(CarOrigin.VEHICLE, findings.origin)
        assertEquals(listOf("P0133"), findings.faults.map { it.code })
        assertEquals(FaultListState.ANSWERED, findings.faultLists[CarCommand.Faults.Kind.STORED])
        assertEquals(FaultListState.UNANSWERED, findings.faultLists[CarCommand.Faults.Kind.PENDING])
        assertEquals(FaultListState.UNANSWERED, findings.faultLists[CarCommand.Faults.Kind.PERMANENT])
        // The constructed car answers the monitor status with NO DATA: the lamp stays unknown, it is not guessed.
        assertNull(findings.lampOn)
        assertEquals("2.1", findings.profile.identity.reported)
        assertEquals(12.6, findings.profile.voltage!!, 0.0)
        assertTrue(findings.readings.isEmpty())
    }

    @Test fun liveValuesAreDecodedAndTheVehicleNumberIsOnlyReadWhenAsked() {
        val live = read(readout().run(link(), CarReadScope.LIVE)).findings
        assertEquals(1726.0, live.readings.single { it.pid == LivePid.ENGINE_SPEED }.value, 0.0)
        assertEquals(83.0, live.readings.single { it.pid == LivePid.COOLANT_TEMPERATURE }.value, 0.0)
        assertNull(live.vin)
        assertTrue(live.faultLists.isEmpty())

        val wire = link()
        val vin = read(readout().run(wire, CarReadScope.VIN)).findings
        assertEquals("1D4GP00R55B123456", vin.vin?.full)
        assertTrue(asked(wire).contains("0902"))
        val report = link()
        assertNull(read(readout().run(report, CarReadScope.REPORT)).findings.vin)
        assertFalse(asked(report).contains("0902"))
    }

    @Test fun repliesInSmallPiecesReadTheSame() {
        val whole = read(readout().run(link(), CarReadScope.REPORT)).findings
        val pieces = read(readout().run(link(piece = 3), CarReadScope.REPORT)).findings
        assertEquals(whole.faults, pieces.faults)
        assertEquals(whole.readings, pieces.readings)
    }

    @Test fun aGreetingOfThePlugIsNotTakenForTheAnswerToTheReset() {
        val wire = link(greeting = "\r\rELM327 v1.5\r\r>")
        val outcome = read(readout().run(wire, CarReadScope.CONNECT))
        assertEquals("2.1", outcome.findings.profile.identity.reported)
        assertEquals(AdapterVerdict.PLAUSIBLE, outcome.findings.profile.identity.verdict)
    }

    @Test fun aSilentPlugIsNoPlug() {
        val wire = link(ConstructedAdapter(overrides = mapOf("ATZ" to null)))
        val end = failed(readout().run(wire, CarReadScope.FAULTS))
        assertEquals(CarReadFailure.SESSION, end.failure)
        assertEquals(CarAdapterSession.Stop.NO_ADAPTER, end.stop)
        assertEquals(listOf("ATZ\r"), wire.adapter.written)
    }

    @Test fun noVehicleBehindThePlugIsSaid() {
        val wire = link(ConstructedAdapter(overrides = mapOf("0100" to "SEARCHING...\rUNABLE TO CONNECT\r\r>")))
        val end = failed(readout().run(wire, CarReadScope.REPORT))
        assertEquals(CarReadFailure.SESSION, end.failure)
        assertEquals(CarAdapterSession.Stop.NO_VEHICLE, end.stop)
        assertTrue(end.message, end.message.contains("Zündung"))
        assertOnlyReads(wire)
    }

    @Test fun aRequestWithoutAnswerEndsTheReadButKeepsWhatCameBefore() {
        val wire = link(ConstructedAdapter(overrides = mapOf("07" to null)))
        val outcome = read(readout().run(wire, CarReadScope.FAULTS))
        assertEquals(CarAdapterSession.Stop.TIMEOUT, outcome.interruption?.stop)
        assertEquals(listOf("P0133"), outcome.findings.faults.map { it.code })
        assertEquals(setOf(CarCommand.Faults.Kind.STORED), outcome.findings.faultLists.keys)
        // Nothing is asked after a request that was not answered: a late answer could be taken for the next one.
        assertEquals(listOf("0101", "03", "07"), asked(wire))
    }

    @Test fun aBrokenConnectionAfterTheSetupKeepsWhatWasRead() {
        val wire = link()
        wire.breakAtWrite = setup.size + 2
        val outcome = read(readout().run(wire, CarReadScope.FAULTS))
        assertEquals(CarReadFailure.LINK_LOST, outcome.interruption?.failure)
        assertEquals(CarAnswers.LINK_LOST, outcome.interruption?.message)
        assertEquals(2, outcome.answers)
        assertEquals(listOf("P0133"), outcome.findings.faults.map { it.code })
    }

    @Test fun aBrokenConnectionDuringTheSetupIsAFailure() {
        val wire = link()
        wire.breakAtWrite = 3
        assertEquals(CarReadFailure.LINK_LOST, failed(readout().run(wire, CarReadScope.REPORT)).failure)
    }

    @Test fun theBudgetEndsAReadThatTakesTooLong() {
        val before = clock.now
        val silent = link(ConstructedAdapter(overrides = mapOf("ATZ" to null)))
        val end = failed(readout(budgetMs = 1_000).run(silent, CarReadScope.REPORT))
        assertEquals(CarReadFailure.TOO_LONG, end.failure)
        assertEquals(CarAnswers.TOO_LONG, end.message)
        assertTrue("stopped near its budget", clock.now - before in 1_000L..1_300L)

        // After the setup: what came in so far is kept.
        val slow = link(ConstructedAdapter(overrides = mapOf("0105" to null)))
        val outcome = read(readout(budgetMs = 2_000).run(slow, CarReadScope.REPORT))
        assertEquals(CarReadFailure.TOO_LONG, outcome.interruption?.failure)
        assertEquals(listOf("P0133"), outcome.findings.faults.map { it.code })
    }

    @Test fun readFromAlwaysClosesTheConnection() {
        val good = link()
        val port = FakeCarPort(opener = { good })
        read(readout().readFrom(port, plug, CarReadScope.CONNECT))
        assertEquals(1, good.closed)

        val broken = link().also { it.breakAtWrite = 5 }
        port.opener = { broken }
        failed(readout().readFrom(port, plug, CarReadScope.CONNECT))
        assertEquals(1, broken.closed)

        val refused = link().also { it.refuseAtWrite = 0 }
        port.opener = { refused }
        assertEquals(CarReadFailure.PERMISSION, failed(readout().readFrom(port, plug, CarReadScope.CONNECT)).failure)
        assertEquals(1, refused.closed)
        assertEquals(listOf(plug, plug, plug), port.opened)
    }

    @Test fun aPlugThatCannotBeOpenedIsNamed() {
        val port = FakeCarPort(opener = { throw IOException("Zeitlimit beim Verbinden") })
        val end = failed(readout().readFrom(port, plug, CarReadScope.FAULTS))
        assertEquals(CarReadFailure.NO_CONNECTION, end.failure)
        assertTrue(end.message, end.message.startsWith("Ich erreiche den Stecker „OBDII“ nicht."))
        port.opener = { throw SecurityException("BLUETOOTH_CONNECT") }
        val denied = failed(readout().readFrom(port, plug, CarReadScope.FAULTS))
        assertEquals(CarReadFailure.PERMISSION, denied.failure)
        assertEquals(CarAnswers.PERMISSION_DENIED, denied.message)
    }

    @Test fun aStopBeforeTheReadOpensNothing() {
        val stop = CarReadStop().also { it.stop() }
        val port = FakeCarPort(opener = { link() })
        val end = failed(readout().readFrom(port, plug, CarReadScope.FAULTS, stop))
        assertEquals(CarReadFailure.STOPPED, end.failure)
        assertEquals(CarAnswers.STOPPED, end.message)
        assertTrue(port.opened.isEmpty())
    }

    @Test fun aStopWhileConnectingIsTheStopAndNotAnUnreachablePlug() {
        val stop = CarReadStop()
        // The port closes the connection being made on STOP; connect() then fails like this.
        val port = FakeCarPort(opener = { stop.stop(); throw IOException("socket closed") })
        assertEquals(CarReadFailure.STOPPED, failed(readout().readFrom(port, plug, CarReadScope.FAULTS, stop)).failure)
    }

    @Test fun aStopRightAfterConnectingClosesTheLinkUnused() {
        val stop = CarReadStop()
        val wire = link()
        val port = FakeCarPort(opener = { stop.stop(); wire })
        assertEquals(CarReadFailure.STOPPED, failed(readout().readFrom(port, plug, CarReadScope.FAULTS, stop)).failure)
        assertTrue(wire.closed >= 1)
        assertEquals(0, wire.writes)
    }

    @Test fun aStopDuringTheReadClosesTheLinkAndAsksNothingMore() {
        val stop = CarReadStop()
        val wire = link()
        // Shortly after the setup (one read drains, one per setup command), STOP comes from the UI thread.
        val port = FakeCarPort(opener = { CarLinkStoppedWhileReading(wire, at = 17) { stop.stop() } })
        val outcome = readout().readFrom(port, plug, CarReadScope.FAULTS, stop)
        val ended = when (outcome) {
            is CarReadOutcome.Read -> outcome.interruption
            is CarReadOutcome.Failed -> outcome.end
        }
        assertEquals(outcome.toString(), CarReadFailure.STOPPED, ended?.failure)
        assertTrue("the stop closed the link: ${wire.closed}", wire.closed >= 1)
        assertTrue(wire.adapter.written.toString(), wire.adapter.written.size < setup.size + 4)
        assertOnlyReads(wire)

        // The same stop checked between the steps, without a link that throws: nothing is written after it.
        val quiet = link()
        val between = CarReadStop()
        val counted = CarLinkStoppedWhileReading(object : CarLink by quiet {
            override fun close() = Unit
        }, at = 20) { between.stop() }
        val stopped = readout().run(counted, CarReadScope.REPORT, stop = between)
        assertTrue(stopped.toString(), stopped is CarReadOutcome.Read && stopped.interruption?.failure == CarReadFailure.STOPPED)
        assertTrue(quiet.adapter.written.size < setup.size + 18)
    }

    @Test fun theStopHandleClosesWhatIsHeldOnceAndOnlyThat() {
        val stop = CarReadStop()
        val first = link()
        val second = link()
        assertTrue(stop.hold(first))
        stop.release(first)
        assertTrue(stop.hold(second))
        stop.stop()
        assertEquals(0, first.closed)
        assertEquals(1, second.closed)
        stop.stop()
        assertEquals("closed once", 1, second.closed)
        // Held after the STOP: closed at once, and the read must not use it.
        val late = link()
        assertFalse(stop.hold(late))
        assertEquals(1, late.closed)
        assertTrue(stop.stopped)
    }

    @Test fun everyPlanOfEveryScopeIsReadOnly() {
        val identity = AdapterIdentity("2.1", "", AdapterVerdict.PLAUSIBLE, emptyList())
        val everything = AdapterProfile(identity, 12.0, 6, 3, mapOf(0x7E8 to (0x00..0xFF).toSet()), emptyList())
        for (scope in CarReadScope.entries) {
            val plan = scope.plan(everything)
            assertTrue(scope.name, plan.isNotEmpty())
            for (command in plan) assertTrue("${scope.name}: ${command.wire}", command.service in setOf(0x01, 0x03, 0x07, 0x09, 0x0A))
            assertEquals(scope.name, scope == CarReadScope.VIN, plan.contains(CarCommand.VehicleInfo.VIN))
        }
        assertEquals(CarReadScope.REPORT, CarReadScope.of(CarWish.Report))
        assertEquals(CarReadScope.FAULTS, CarReadScope.of(CarWish.Faults))
        assertEquals(CarReadScope.LIVE, CarReadScope.of(CarWish.Live(CarLiveFocus.OIL)))
        assertEquals(CarReadScope.VIN, CarReadScope.of(CarWish.Vin(true)))
        assertEquals(CarReadScope.CONNECT, CarReadScope.of(CarWish.Connect))
        assertNull("clearing is never read or sent", CarReadScope.of(CarWish.ClearFaults))
        assertNotNull(CarReadScope.of(CarWish.Live(null)))
    }
}
