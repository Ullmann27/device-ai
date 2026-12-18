package at.heinz.deviceai.car

import at.heinz.deviceai.car.CarCommandGuard.Admission
import at.heinz.deviceai.car.CarCommandGuard.Refusal
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class CarCommandGuardTest {
    private val readServices = setOf(0x01, 0x02, 0x03, 0x07, 0x09, 0x0A)

    private fun allowed(raw: String): CarCommand? = (CarCommandGuard.admit(raw) as? Admission.Allowed)?.command

    private fun refusal(raw: String): Refusal? = (CarCommandGuard.admit(raw) as? Admission.Refused)?.kind

    private fun everyCommand(): List<CarCommand> {
        val all = ArrayList<CarCommand>(CarCommand.Adapter.ALL)
        for (pid in 0..0xFF) {
            all += checkNotNull(CarCommand.LiveData.of(pid))
            all += checkNotNull(CarCommand.FreezeFrame.of(pid))
        }
        all += CarCommand.Faults.ALL
        all += CarCommand.VehicleInfo.ALL
        return all
    }

    @Test
    fun everyCommandThatCanBeBuiltIsAReadOrAFixedAdapterSetting() {
        val all = everyCommand()
        assertEquals(11 + 256 + 256 + 3 + 2, all.size)
        assertEquals(all.size, all.map { it.wire }.toSet().size)
        for (command in all) {
            assertTrue(command.wire, command.wire.matches(Regex("[0-9A-Z@]{2,6}")))
            if (command is CarCommand.Adapter) {
                assertNull(command.service)
                assertTrue(command.wire.startsWith("AT"))
            } else {
                assertTrue(command.wire, command.service in readServices)
            }
            assertEquals(command.wire, command, allowed(command.wire))
        }
    }

    @Test
    fun theAdapterCommandsAreExactlyTheFixedList() {
        assertEquals(listOf("ATZ", "ATE0", "ATL0", "ATS0", "ATH1", "ATM0", "ATSP0", "ATI", "AT@1", "ATRV", "ATDPN"),
            CarCommand.Adapter.ALL.map { it.wire })
        assertSame(CarCommand.Adapter.RESET, allowed("ATZ"))
    }

    @Test
    fun factoriesRefuseWhatIsOutOfRange() {
        assertNull(CarCommand.LiveData.of(-1))
        assertNull(CarCommand.LiveData.of(0x100))
        assertNull(CarCommand.FreezeFrame.of(256))
        assertNull(CarCommand.Faults.of(0x04))
        assertNull(CarCommand.VehicleInfo.of(0x04))
        assertEquals("010C", CarCommand.LiveData.of(0x0C)?.wire)
        assertEquals("020C00", CarCommand.FreezeFrame.of(0x0C)?.wire)
        assertEquals(listOf("03", "07", "0A"), CarCommand.Faults.ALL.map { it.wire })
        assertEquals(listOf("0900", "0902"), CarCommand.VehicleInfo.ALL.map { it.wire })
    }

    @Test
    fun ofAllOneByteRequestsOnlyTheThreeCodeListsPass() {
        for (service in 0..0xFF) {
            val command = allowed(hexByte(service))
            if (service == 0x03 || service == 0x07 || service == 0x0A) assertNotNull(hexByte(service), command)
            else assertNull(hexByte(service), command)
        }
    }

    @Test
    fun ofAllTwoByteRequestsOnlyCurrentDataAndTwoInformationTypesPass() {
        var passed = 0
        for (service in 0..0xFF) for (second in 0..0xFF) {
            val raw = hexByte(service) + hexByte(second)
            val expected = service == 0x01 || service == 0x09 && (second == 0x00 || second == 0x02)
            val command = allowed(raw)
            assertEquals(raw, expected, command != null)
            if (command != null) { passed++; assertEquals(raw, command.wire) }
        }
        assertEquals(256 + 2, passed)
    }

    @Test
    fun ofAllThreeByteRequestsOnlyFreezeFrameZeroPasses() {
        var passed = 0
        for (service in 0..0xFF) for (second in 0..0xFF) for (third in intArrayOf(0x00, 0x01, 0x80, 0xFF)) {
            val raw = hexByte(service) + hexByte(second) + hexByte(third)
            val expected = service == 0x02 && third == 0x00
            assertEquals(raw, expected, allowed(raw) != null)
            if (expected) passed++
        }
        assertEquals(256, passed)
    }

    @Test
    fun longerRequestsNeverPass() {
        for (service in 0..0xFF) {
            assertNull(allowed(hexByte(service) + "000000"))
            assertNull(allowed(hexByte(service) + "0C0D0E0F"))
            assertNull(allowed(hexByte(service) + "0C0D0E0F1011"))
        }
        // Several values in one request (allowed by the standard on CAN) are not used either.
        assertEquals(Refusal.FORM, refusal("010C0D"))
        assertEquals(Refusal.FORM, refusal("0100 0C"))
    }

    @Test
    fun clearingControllingAndWritingAreRefusedWithTheirReason() {
        assertEquals(Refusal.CLEARS_FAULTS, refusal("04"))
        assertEquals(Refusal.CLEARS_FAULTS, refusal("14FFFFFF"))
        assertEquals(Refusal.CONTROLS_VEHICLE, refusal("0801"))
        assertEquals(Refusal.CONTROLS_VEHICLE, refusal("2F123403"))
        assertEquals(Refusal.CONTROLS_VEHICLE, refusal("3101FF00"))
        assertEquals(Refusal.SESSION_OR_WRITE, refusal("1003"))
        assertEquals(Refusal.SESSION_OR_WRITE, refusal("1101"))
        assertEquals(Refusal.SESSION_OR_WRITE, refusal("2701"))
        assertEquals(Refusal.SESSION_OR_WRITE, refusal("2EF19031"))
        assertEquals(Refusal.SESSION_OR_WRITE, refusal("3E00"))
        assertEquals(Refusal.SESSION_OR_WRITE, refusal("3481110000"))
        assertEquals(Refusal.MANUFACTURER_READ, refusal("22F190"))
        assertEquals(Refusal.MANUFACTURER_READ, refusal("2101"))
        assertEquals(Refusal.MANUFACTURER_READ, refusal("1902FF"))
        assertEquals(Refusal.TEST_RESULTS, refusal("0600"))
        assertEquals(Refusal.TEST_RESULTS, refusal("050100"))
        assertEquals(Refusal.INFO_TYPE, refusal("0904"))
        assertEquals(Refusal.INFO_TYPE, refusal("090A"))
        assertEquals(Refusal.UNKNOWN_SERVICE, refusal("0B"))
        assertEquals(Refusal.UNKNOWN_SERVICE, refusal("FF00"))
        assertEquals(Refusal.FORM, refusal("0300"))
        assertEquals(Refusal.FORM, refusal("0A01"))
        assertEquals(Refusal.FORM, refusal("01"))
        assertEquals(Refusal.FORM, refusal("09"))
        assertEquals(Refusal.FORM, refusal("020C"))
    }

    @Test
    fun theTextIsJudgedAsTheAdapterWouldReadIt() {
        // The adapter ignores spaces and case: these ARE service 04 and an addressing command.
        assertEquals(Refusal.CLEARS_FAULTS, refusal("0 4"))
        assertEquals(Refusal.CLEARS_FAULTS, refusal(" 04 "))
        assertEquals(Refusal.ADAPTER_COMMAND, refusal("at sh 7e0"))
        assertEquals(Refusal.ADAPTER_COMMAND, refusal("A T S H 7 E 0"))
        // And these are harmless in the same way.
        assertEquals("010C", allowed("01 0c")?.wire)
        assertEquals("ATZ", allowed("at z")?.wire)
        assertEquals("AT@1", allowed("at @1")?.wire)
        assertEquals("0A", allowed("0a")?.wire)
    }

    @Test
    fun charactersThatCanHideOrSplitACommandRefuseTheWholeText() {
        val hostile = listOf("04\r", "01 0C\r04", "010C\n04", "010C\u000004", "01\t0C", "010C;04", "010C,04", "010C>04", "010C|04",
            "\uFF10\uFF14", "\u0410\u0422Z", "010C\u200B", "01 0C\u00A0", "ATZ\rATPP0CSV01", "0\u0660", "01-0C", "01.0C", "\"010C\"", "010C\u007F")
        for (raw in hostile) assertEquals(raw.map { it.code }.toString(), Refusal.FOREIGN_CHARACTER, refusal(raw))
    }

    @Test
    fun emptyOddAndOversizedTextsAreRefused() {
        assertEquals(Refusal.EMPTY, refusal(""))
        assertEquals(Refusal.EMPTY, refusal("      "))
        assertEquals(Refusal.FORM, refusal("0"))
        assertEquals(Refusal.FORM, refusal("010"))
        // A trailing digit is the adapter's "number of responses" form; it is not used.
        assertEquals(Refusal.FORM, refusal("010C1"))
        assertEquals(Refusal.FORM, refusal("09 02 1"))
        assertEquals(Refusal.NOT_HEX, refusal("01G0"))
        assertEquals(Refusal.NOT_HEX, refusal("ZZ"))
        assertEquals(Refusal.NOT_HEX, refusal("@1"))
        assertEquals(Refusal.NOT_HEX, refusal("TA"))
        assertNotNull(allowed("0 1 0 C" + " ".repeat(CarCommandGuard.MAX_RAW_CHARS - 7)))
        assertEquals(Refusal.TOO_LONG, refusal("0 1 0 C" + " ".repeat(CarCommandGuard.MAX_RAW_CHARS - 6)))
        assertEquals(Refusal.TOO_LONG, refusal("01".repeat(4_000)))
        assertEquals(Refusal.TOO_LONG, refusal("A".repeat(1_000_000)))
    }

    @Test
    fun noOtherAdapterCommandPasses() {
        val forbidden = listOf("AT", "ATD", "ATWS", "ATZ1", "ATZZ", "ATE1", "ATH0", "ATM1", "ATSP6", "ATSP00", "ATSPA6", "ATTP6",
            "ATSH7E0", "ATSH7DF", "ATCRA7E8", "ATCF7E8", "ATCM7FF", "ATFCSH7E0", "ATFCSD300000", "ATFCSM1", "ATPP0CSV01", "ATPP0CON",
            "ATPPFFOFF", "ATSD00", "ATCV1200", "AT@2", "AT@3ABCDEFGHIJKL", "ATBRD23", "ATIB10", "ATIB96", "ATSW00", "ATWM8110F13E",
            "ATMA", "ATMR10", "ATMT10", "ATBI", "ATFI", "ATSI", "ATPC", "ATLP", "ATKW0", "ATCAF0", "ATCFC0", "ATAT0", "ATST10",
            "ATAL", "ATNL", "ATR0", "ATV1", "ATD1", "ATJE", "ATJS", "ATRTR", "ATCSM1", "ATIGN", "ATRD", "ATAMC", "ATAMT20",
            "ATDP", "ATI1", "ATRV1", "ATDPN1", "AT@11", "ATTA10", "ATRA10", "ATSR10", "ATSS", "ATBD", "ATBD1")
        for (raw in forbidden) assertEquals(raw, Refusal.ADAPTER_COMMAND, refusal(raw))
        // Every two- and three-character suffix that is not on the list.
        val letters = "0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZ@"
        val known = CarCommand.Adapter.ALL.map { it.wire }.toSet()
        var passed = 0
        for (a in letters) {
            if ("AT$a" in known) passed++ else assertEquals(Refusal.ADAPTER_COMMAND, refusal("AT$a"))
            for (b in letters) {
                if ("AT$a$b" in known) passed++ else assertEquals(Refusal.ADAPTER_COMMAND, refusal("AT$a$b"))
                for (c in letters) if ("AT$a$b$c" in known) passed++ else assertEquals(Refusal.ADAPTER_COMMAND, refusal("AT$a$b$c"))
            }
        }
        assertEquals(known.size, passed)
    }

    @Test
    fun aRefusalNeverRepeatsTheRefusedText() {
        val texts = listOf("2EF19031", "ATSH7E0", "3101FF00", "14FFFFFF", "0904")
        for (raw in texts) {
            val refused = CarCommandGuard.admit(raw) as Admission.Refused
            assertTrue(refused.message.startsWith("Abgewiesen"))
            assertFalse(refused.message, refused.message.contains(raw))
            assertEquals(CarCommandGuard.message(refused.kind), refused.message)
        }
        for (kind in Refusal.entries) assertTrue(kind.name, CarCommandGuard.message(kind).length in 20..260)
    }

    @Test
    fun commandsCompareByTheirWireText() {
        assertEquals(CarCommand.LiveData.of(0x0C), CarCommand.LiveData.of(0x0C))
        assertEquals(CarCommand.LiveData.of(0x0C).hashCode(), CarCommand.LiveData.of(0x0C).hashCode())
        assertFalse(CarCommand.LiveData.of(0x0C) == CarCommand.LiveData.of(0x0D))
        assertEquals("010C", CarCommand.LiveData.of(0x0C).toString())
        assertEquals(0x0A, CarCommand.Faults.PERMANENT.service)
        assertEquals("00", hexByte(0))
        assertEquals("FF", hexByte(255))
        assertEquals("0A", hexByte(0x10A))
    }
}
