package at.heinz.deviceai.car

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Every adapter text in this file is either quoted from the ELM327 data sheet ELM327DSI (marked "data sheet") or
 * constructed after it. Nothing was recorded from a vehicle.
 */
class CarAdapterRepliesTest {
    private fun bytes(hex: String): List<Int> = hex.filter { it != ' ' }.chunked(2).map { it.toInt(16) }

    // ---- reading the adapter's text ----

    @Test
    fun dataLinesAndStatusLinesAreSeparated() {
        // Data sheet, page 30: the first request, with the search message.
        val reply = ElmReplies.parse("SEARCHING...\r41 00 BE 1F B8 10\r\r")
        assertEquals(setOf(ElmStatus.SEARCHING), reply.statuses)
        assertEquals(listOf("41 00 BE 1F B8 10"), reply.lines)
        assertEquals(listOf("4100BE1FB810"), reply.hexLines())
        assertTrue(reply.otherLines().isEmpty())
        assertFalse(reply.oversized)
    }

    @Test
    fun everyDocumentedMessageIsRecognised() {
        val expected = mapOf(
            "OK" to ElmStatus.OK, "?" to ElmStatus.NOT_UNDERSTOOD, "NO DATA" to ElmStatus.NO_DATA, "SEARCHING..." to ElmStatus.SEARCHING,
            "UNABLE TO CONNECT" to ElmStatus.UNABLE_TO_CONNECT, "CAN ERROR" to ElmStatus.CAN_ERROR, "BUS ERROR" to ElmStatus.BUS_ERROR,
            "BUS BUSY" to ElmStatus.BUS_BUSY, "BUS INIT: ...ERROR" to ElmStatus.BUS_INIT_ERROR, "BUS INIT: ERROR" to ElmStatus.BUS_INIT_ERROR,
            "BUFFER FULL" to ElmStatus.BUFFER_FULL, "DATA ERROR" to ElmStatus.DATA_ERROR, "7E8 06 41 00 <DATA ERROR" to ElmStatus.DATA_ERROR,
            "7E8 06 41 00 BE <RX ERROR" to ElmStatus.RX_ERROR, "FB ERROR" to ElmStatus.FEEDBACK_ERROR, "STOPPED" to ElmStatus.STOPPED,
            "ERR94" to ElmStatus.INTERNAL_ERROR, "LV RESET" to ElmStatus.LOW_VOLTAGE_RESET, "ACT ALERT" to ElmStatus.ACTIVITY_ALERT,
            "!ACT ALERT" to ElmStatus.ACTIVITY_ALERT, "LP ALERT" to ElmStatus.LOW_POWER_ALERT, "!LP ALERT" to ElmStatus.LOW_POWER_ALERT,
            "no data" to ElmStatus.NO_DATA, "  OK  " to ElmStatus.OK)
        for ((text, status) in expected) {
            val reply = ElmReplies.parse(text + "\r\r")
            assertEquals(text, setOf(status), reply.statuses)
            assertTrue(text, reply.lines.isEmpty())
        }
        assertEquals(ElmStatus.entries.toSet(), expected.values.toSet())
    }

    @Test
    fun aMarkedLineIsNeverUsedAsData() {
        val reply = ElmReplies.parse("7E8 06 41 00 BE 3F B8 13\r7E9 06 41 00 80 <DATA ERROR\r")
        assertEquals(setOf(ElmStatus.DATA_ERROR), reply.statuses)
        assertEquals(listOf("7E8064100BE3FB813"), reply.hexLines())
    }

    @Test
    fun whatLooksLikeAMessageButIsNotStaysALine() {
        val reply = ElmReplies.parse("ERR9\rBUS INIT: OK\rOKAY\rNO DATA 1\rERR123\r")
        assertTrue(reply.statuses.isEmpty())
        assertEquals(listOf("ERR9", "OKAY", "NO DATA 1", "ERR123"), reply.lines)
        assertEquals(reply.lines, reply.otherLines())
        assertTrue(reply.hexLines().isEmpty())
    }

    @Test
    fun aSearchMessageWithoutLineEndDoesNotSwallowWhatFollows() {
        val reply = ElmReplies.parse("SEARCHING...7E8 06 41 00 BE 3F B8 13\r")
        assertEquals(setOf(ElmStatus.SEARCHING), reply.statuses)
        assertEquals(listOf("7E8064100BE3FB813"), reply.hexLines())
        assertEquals(setOf(ElmStatus.SEARCHING, ElmStatus.UNABLE_TO_CONNECT), ElmReplies.parse("SEARCHING...UNABLE TO CONNECT\r").statuses)
    }

    @Test
    fun theEchoOfTheCommandIsDroppedOnlyAsFirstLine() {
        assertEquals(ElmReply(setOf(ElmStatus.OK), emptyList()), ElmReplies.parse("ATE0\rOK\r", sent = "ATE0"))
        assertEquals(ElmReply(setOf(ElmStatus.OK), emptyList()), ElmReplies.parse("at e0\rOK\r", sent = "ATE0"))
        assertEquals(listOf("41 0C 1A F8"), ElmReplies.parse("010C\r41 0C 1A F8\r", sent = "010C").lines)
        // The same digits later in the reply are data of the vehicle, not an echo.
        assertEquals(listOf("41 0C 1A F8", "010C"), ElmReplies.parse("41 0C 1A F8\r010C\r", sent = "010C").lines)
        assertEquals(listOf("010C"), ElmReplies.parse("010C\r", sent = null).lines)
    }

    @Test
    fun nullBytesLineFeedsAndNoiseAreIgnored() {
        // Data sheet, page 8: a byte of value 00 may be inserted and has to be ignored.
        assertEquals(listOf("41 0C 1A F8"), ElmReplies.parse("4\u00001 0C 1\u0000A F8\r\n").lines)
        assertEquals(listOf("41 0C 1A F8", "41 0D 32"), ElmReplies.parse("\r\n41 0C 1A F8\r\n\r\n41 0D 32\n").lines)
        assertEquals(listOf("41 05 7B"), ElmReplies.parse("\u00FF\u00FE41 05 \u00807B\u2028\r").lines)
        assertTrue(ElmReplies.parse("").lines.isEmpty())
        assertTrue(ElmReplies.parse("\r\r\n \t \r").lines.isEmpty())
    }

    @Test
    fun aReplyBeyondTheLimitsIsNotReadAtAll() {
        val atLimit = ElmReplies.parse("41 0C 1A F8\r" + " ".repeat(ElmReplies.MAX_CHARS - 12))
        assertFalse(atLimit.oversized)
        assertEquals(1, atLimit.lines.size)
        val over = ElmReplies.parse("41 0C 1A F8\rOK\r" + " ".repeat(ElmReplies.MAX_CHARS))
        assertEquals(ElmReply(emptySet(), emptyList(), oversized = true), over)

        val manyLines = "41 0D 32\r".repeat(ElmReplies.MAX_LINES)
        assertEquals(ElmReplies.MAX_LINES, ElmReplies.parse(manyLines).lines.size)
        assertEquals(ElmReply(emptySet(), emptyList(), oversized = true), ElmReplies.parse(manyLines + "41 0D 32\r"))

        assertEquals(1, ElmReplies.parse("A".repeat(ElmReplies.MAX_LINE_CHARS) + "\r").lines.size)
        assertEquals(ElmReply(emptySet(), emptyList(), oversized = true), ElmReplies.parse("OK\r" + "A".repeat(ElmReplies.MAX_LINE_CHARS + 1) + "\r"))
        assertEquals(ElmReply(emptySet(), emptyList(), oversized = true), ElmReplies.parse("F".repeat(5_000_000)))
    }

    @Test
    fun hexLinesAreUpperCaseAndWithoutSpaces() {
        val reply = ElmReplies.parse("7e8 03 41 0d 32\r7E803410D32\rHELLO\r41 0G\r")
        assertEquals(listOf("7E803410D32", "7E803410D32"), reply.hexLines())
        assertEquals(listOf("HELLO", "41 0G"), reply.otherLines())
    }

    // ---- putting frames together ----

    @Test
    fun aSingleFrameIsOneMessage() {
        // Data sheet, page 40: "7E8 06 41 00 BE 3F B8 13 00" with headers on.
        val result = CanResponses.assemble(listOf("7E8064100BE3FB81300"), 3)
        assertEquals(listOf(EcuMessage(0x7E8, bytes("41 00 BE 3F B8 13"))), result.messages)
        assertTrue(result.flaws.isEmpty())
        assertEquals("7E8", result.messages[0].ecuLabel)
        // Without the filler byte the frame is as valid.
        assertEquals(result.messages, CanResponses.assemble(listOf("7E8064100BE3FB813"), 3).messages)
    }

    @Test
    fun interleavedFramesOfTwoControlUnitsAreGroupedBySender() {
        // Data sheet, page 45, the reply to "09 04" with headers on, in the order printed there.
        val lines = listOf(
            "7E8 10 13 49 04 01 35 36 30", "7E8 21 32 38 39 34 39 41 43", "7E9 10 13 49 04 01 35 36 30",
            "7E8 22 00 00 00 00 00 00 31", "7E9 21 32 38 39 35 34 41 43", "7E9 22 00 00 00 00 00 00 00").map { it.replace(" ", "") }
        val result = CanResponses.assemble(lines, 3)
        assertTrue(result.flaws.toString(), result.flaws.isEmpty())
        assertEquals(listOf(
            EcuMessage(0x7E8, bytes("49 04 01 35 36 30 32 38 39 34 39 41 43 00 00 00 00 00 00")),
            EcuMessage(0x7E9, bytes("49 04 01 35 36 30 32 38 39 35 34 41 43 00 00 00 00 00 00"))), result.messages)
        // 0x13 = 19 bytes: the last byte of the third frame (31) is filler and not part of the message.
        assertEquals(19, result.messages[0].payload.size)
    }

    @Test
    fun theSameFramesInAnotherOrderGiveTheSameMessages() {
        val lines = listOf("7E910134904013536 30", "7E810134904013536 30", "7E92132383935344143", "7E82132383934394143",
            "7E92200000000000000", "7E82200000000000031").map { it.replace(" ", "") }
        val result = CanResponses.assemble(lines, 3)
        assertTrue(result.flaws.isEmpty())
        assertEquals(listOf(0x7E9, 0x7E8), result.messages.map { it.ecu })
        assertEquals(bytes("49 04 01 35 36 30 32 38 39 34 39 41 43 00 00 00 00 00 00"), result.messages[1].payload)
    }

    @Test
    fun twentyNineBitIdentifiersAreRead() {
        // Constructed: the standard OBD response format 18 DA F1 xx (data sheet, page 43) with the frame from page 40.
        val result = CanResponses.assemble(listOf("18DAF110064100BE3FB81300"), 8)
        assertEquals(listOf(EcuMessage(0x18DAF110, bytes("41 00 BE 3F B8 13"))), result.messages)
        assertEquals("18DAF110", result.messages[0].ecuLabel)
        assertTrue(CanResponses.isObdResponder(0x18DAF1FFL, 8))
        assertFalse(CanResponses.isObdResponder(0x18DAF200L, 8))
        assertFalse(CanResponses.isObdResponder(0x7E8L, 8))
    }

    @Test
    fun framesFromOtherSendersAreIgnoredAndCounted() {
        val result = CanResponses.assemble(listOf("7DF0201000000000000".take(19), "7E0064100FFFFFFFF", "7E7064100FFFFFFFF",
            "7F0064100FFFFFFFF", "000064100FFFFFFFF", "7E803410D32"), 3)
        assertEquals(listOf(EcuMessage(0x7E8, bytes("41 0D 32"))), result.messages)
        assertEquals(List(5) { CanFlaw.FOREIGN_SENDER }, result.flaws)
        val wide = CanResponses.assemble(listOf("18DB33F102010000", "18DAF0100341 0D32".replace(" ", ""), "98DAF1100341 0D32".replace(" ", "")), 8)
        assertTrue(wide.messages.isEmpty())
        assertEquals(List(3) { CanFlaw.FOREIGN_SENDER }, wide.flaws)
        for (id in 0x7E8..0x7EF) assertTrue(CanResponses.isObdResponder(id.toLong(), 3))
        assertFalse(CanResponses.isObdResponder(0x7E7L, 3))
        assertFalse(CanResponses.isObdResponder(0x7F0L, 3))
    }

    @Test
    fun linesThatAreNoFrameAreFlawsAndNeverData() {
        val result = CanResponses.assemble(listOf("7E8", "7E80", "7E8064", "7E8ZZ410D", "7e803410d32", "7E8 03 41 0D 32",
            "7E8064100BE3FB8130000", ""), 3)
        assertTrue(result.messages.isEmpty())
        assertEquals(List(8) { CanFlaw.LINE_FORMAT }, result.flaws)
    }

    @Test
    fun impossibleLengthsAndTypesAreFlaws() {
        assertEquals(listOf(CanFlaw.LENGTH), CanResponses.assemble(listOf("7E800410D32"), 3).flaws)
        assertEquals(listOf(CanFlaw.LENGTH), CanResponses.assemble(listOf("7E8084100BE3FB81300"), 3).flaws)
        assertEquals(listOf(CanFlaw.SHORT_FRAME), CanResponses.assemble(listOf("7E8064100"), 3).flaws)
        // A first frame announcing seven bytes or fewer: those would have been a single frame.
        assertEquals(listOf(CanFlaw.LENGTH), CanResponses.assemble(listOf("7E81007490201314434"), 3).flaws)
        assertEquals(listOf(CanFlaw.SHORT_FRAME), CanResponses.assemble(listOf("7E81014490201"), 3).flaws)
        for (type in listOf("4", "5", "8", "F")) {
            val result = CanResponses.assemble(listOf("7E8" + type + "3410D32"), 3)
            assertEquals(listOf(CanFlaw.FRAME_TYPE), result.flaws)
            assertTrue(result.messages.isEmpty())
        }
        // Flow control carries no data and is no flaw.
        assertEquals(CanAssembly(emptyList(), emptyList()), CanResponses.assemble(listOf("7E8300000"), 3))
    }

    @Test
    fun aLostOrSwappedConsecutiveFrameDiscardsTheWholeMessage() {
        val first = "7E81014490201314434"
        val one = "7E82147503030523535"
        val two = "7E82242313233343536"
        assertEquals(1, CanResponses.assemble(listOf(first, one, two), 3).messages.size)
        for (broken in listOf(listOf(first, two, one), listOf(first, two), listOf(first, one, one, two), listOf(first, "7E82047503030523535", two))) {
            val result = CanResponses.assemble(broken, 3)
            assertTrue(broken.toString(), result.messages.isEmpty())
            assertEquals(broken.toString(), listOf(CanFlaw.SEQUENCE), result.flaws)
        }
        // Not complete at the end of the reply.
        assertEquals(CanAssembly(emptyList(), listOf(CanFlaw.UNFINISHED)), CanResponses.assemble(listOf(first, one), 3))
        assertEquals(CanAssembly(emptyList(), listOf(CanFlaw.UNFINISHED)), CanResponses.assemble(listOf(first), 3))
        // Without a first frame.
        assertEquals(CanAssembly(emptyList(), listOf(CanFlaw.STRAY_CONSECUTIVE, CanFlaw.STRAY_CONSECUTIVE)), CanResponses.assemble(listOf(one, two), 3))
        // A consecutive frame that is too short in the middle of a message.
        assertEquals(CanAssembly(emptyList(), listOf(CanFlaw.SHORT_FRAME)), CanResponses.assemble(listOf(first, "7E821475030", two), 3))
    }

    @Test
    fun aNewMessageWhileOneIsOpenLeavesTheOpenOneUnfinished() {
        val result = CanResponses.assemble(listOf("7E81014490201314434", "7E803410D32", "7E82147503030523535"), 3)
        assertEquals(listOf(EcuMessage(0x7E8, bytes("41 0D 32"))), result.messages)
        assertEquals(listOf(CanFlaw.UNFINISHED, CanFlaw.STRAY_CONSECUTIVE), result.flaws)
        val restarted = CanResponses.assemble(listOf("7E81014490201314434", "7E81014490201314434", "7E82147503030523535", "7E82242313233343536"), 3)
        assertEquals(1, restarted.messages.size)
        assertEquals(listOf(CanFlaw.UNFINISHED), restarted.flaws)
    }

    @Test
    fun theVinExampleOfTheDataSheetIsAssembled() {
        // Data sheet, page 44, shown there without headers; here with the sender in front as "headers on" prints it.
        val result = CanResponses.assemble(listOf("7E81014490201314434", "7E82147503030523535", "7E82242313233343536"), 3)
        assertTrue(result.flaws.isEmpty())
        assertEquals(listOf(EcuMessage(0x7E8, bytes("49 02 01 31 44 34 47 50 30 30 52 35 35 42 31 32 33 34 35 36"))), result.messages)
    }

    @Test
    fun theLastFrameMayBeShortAndTheSequenceNumberWrapsAround() {
        // Constructed: ten bytes, the second frame without filler.
        val short = CanResponses.assemble(listOf("7E9100A490401414243", "7E92144454647"), 3)
        assertEquals(listOf(EcuMessage(0x7E9, bytes("49 04 01 41 42 43 44 45 46 47"))), short.messages)
        // Constructed: 125 bytes need 17 consecutive frames, numbered 1 … F, 0, 1.
        val payload = List(125) { (it * 7 + 3) and 0xFF }
        val lines = ArrayList<String>()
        lines += "7E8107D" + payload.take(6).joinToString("") { hexByte(it) }
        payload.drop(6).chunked(7).forEachIndexed { index, part ->
            lines += "7E82" + "0123456789ABCDEF"[(index + 1) and 0xF] + part.joinToString("") { hexByte(it) }
        }
        assertEquals(18, lines.size)
        assertEquals("7E820", lines[16].take(5))
        val long = CanResponses.assemble(lines, 3)
        assertTrue(long.flaws.isEmpty())
        assertEquals(listOf(EcuMessage(0x7E8, payload)), long.messages)
    }

    @Test
    fun anAnnouncedLengthBeyondTheLimitIsRefusedWithItsFrames() {
        val result = CanResponses.assemble(listOf("7E81FFF490201314434", "7E82147503030523535", "7E82242313233343536", "7E803410D32"), 3)
        assertEquals(listOf(CanFlaw.TOO_LONG), result.flaws)
        assertEquals(listOf(EcuMessage(0x7E8, bytes("41 0D 32"))), result.messages)
        val atLimit = "7E81" + "400" + "000000000000"
        assertEquals(listOf(CanFlaw.UNFINISHED), CanResponses.assemble(listOf(atLimit), 3).flaws)
        val over = "7E81" + "401" + "000000000000"
        assertEquals(listOf(CanFlaw.TOO_LONG), CanResponses.assemble(listOf(over), 3).flaws)
        assertEquals(0x400, CanResponses.MAX_PAYLOAD)
    }

    @Test
    fun moreFramesOrMessagesThanTheLimitsAreNotRead() {
        val manyMessages = CanResponses.assemble(List(CanResponses.MAX_MESSAGES + 5) { "7E803410D32" }, 3)
        assertEquals(CanResponses.MAX_MESSAGES, manyMessages.messages.size)
        assertEquals(listOf(CanFlaw.TOO_MANY), manyMessages.flaws)
        val manyFrames = CanResponses.assemble(List(CanResponses.MAX_FRAMES + 1) { "7E8300000" }, 3)
        assertEquals(CanAssembly(emptyList(), listOf(CanFlaw.TOO_MANY)), manyFrames)
        assertTrue(CanResponses.assemble(List(CanResponses.MAX_FRAMES) { "7E8300000" }, 3).flaws.isEmpty())
        assertTrue(CanResponses.assemble(emptyList(), 3).messages.isEmpty())
    }

    @Test
    fun onlyTheTwoIdentifierWidthsOfCanAreAccepted() {
        for (digits in listOf(-1, 0, 2, 4, 5, 7, 9, 16)) {
            assertThrows(IllegalArgumentException::class.java) { CanResponses.assemble(listOf("7E803410D32"), digits) }
        }
    }
}
