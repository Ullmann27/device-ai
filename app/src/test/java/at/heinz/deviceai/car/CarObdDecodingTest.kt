package at.heinz.deviceai.car

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The test vectors are the worked examples of the ELM327 data sheet ELM327DSI and of the table
 * en.wikipedia.org/wiki/OBD-II_PIDs (both named at each vector), or constructed from the rules found there.
 * Nothing was recorded from a vehicle.
 */
class CarObdDecodingTest {
    private fun bytes(hex: String): List<Int> = hex.filter { it != ' ' }.chunked(2).map { it.toInt(16) }
    private fun live(pid: Int): CarCommand = checkNotNull(CarCommand.LiveData.of(pid))
    private fun message(hex: String, ecu: Int = 0x7E8) = EcuMessage(ecu, bytes(hex))

    // ---- which message answers which request ----

    @Test
    fun aPositiveAnswerRepeatsServiceAndIdentifier() {
        val answers = ObdResponses.sort(live(0x00), listOf(message("41 00 BE 3F B8 13")))
        assertEquals(listOf(ObdAnswer.Positive(0x7E8, bytes("BE 3F B8 13"))), answers.positive)
        assertTrue(answers.negative.isEmpty())
        assertTrue(answers.pending.isEmpty())
        assertEquals(0, answers.foreign)
    }

    @Test
    fun answersToSomethingElseAreForeignAndNeverDecoded() {
        val answers = ObdResponses.sort(live(0x0C), listOf(
            message("41 0D 32"), message("42 0C 00 1A F8"), message("43 01 01 33"), message("41"), message(""),
            message("7F 03 11"), message("7F 01"), message("7F 01 11 00"), message("62 F1 90 31"), message("01 0C")))
        assertTrue(answers.positive.isEmpty())
        assertTrue(answers.negative.isEmpty())
        assertEquals(10, answers.foreign)
    }

    @Test
    fun eachControlUnitAnswersOnce() {
        val answers = ObdResponses.sort(live(0x0C), listOf(
            message("41 0C 1A F8", 0x7E8), message("41 0C 00 00", 0x7E9), message("41 0C FF FF", 0x7E8), message("7F 01 12", 0x7E9)))
        assertEquals(listOf(ObdAnswer.Positive(0x7E8, bytes("1A F8")), ObdAnswer.Positive(0x7E9, bytes("00 00"))), answers.positive)
        assertEquals(2, answers.foreign)
    }

    @Test
    fun negativeAndPendingAnswersAreKeptApart() {
        val declined = ObdResponses.sort(CarCommand.Faults.PERMANENT, listOf(message("7F 0A 11")))
        assertEquals(listOf(ObdAnswer.Negative(0x7E8, 0x11)), declined.negative)
        assertEquals("Dienst wird nicht unterstützt", ObdResponses.negativeMeaning(0x11))

        val waited = ObdResponses.sort(live(0x0C), listOf(message("7F 01 78"), message("7F 01 78"), message("41 0C 1A F8")))
        assertTrue(waited.pending.isEmpty())
        assertEquals(1, waited.positive.size)
        assertEquals(0, waited.foreign)

        val never = ObdResponses.sort(live(0x0C), listOf(message("7F 01 78", 0x7E9), message("41 0C 1A F8", 0x7E8)))
        assertEquals(setOf(0x7E9), never.pending)

        assertEquals("Antwort steht noch aus", ObdResponses.negativeMeaning(0x78))
        assertEquals("Sicherheitszugriff verweigert", ObdResponses.negativeMeaning(0x33))
        assertEquals("Ablehnungscode A5", ObdResponses.negativeMeaning(0xA5))
    }

    @Test
    fun freezeFrameCodeListsAndInformationHaveTheirOwnHeads() {
        val frame = checkNotNull(CarCommand.FreezeFrame.of(0x0C))
        val sorted = ObdResponses.sort(frame, listOf(message("42 0C 00 1A F8"), message("42 0C 01 1A F8", 0x7E9), message("41 0C 1A F8", 0x7EA)))
        assertEquals(listOf(ObdAnswer.Positive(0x7E8, bytes("1A F8"))), sorted.positive)
        assertEquals(2, sorted.foreign)

        val codes = ObdResponses.sort(CarCommand.Faults.STORED, listOf(message("43 01 01 33"), message("47 00", 0x7E9)))
        assertEquals(listOf(ObdAnswer.Positive(0x7E8, bytes("01 01 33"))), codes.positive)
        assertEquals(1, codes.foreign)

        val vin = ObdResponses.sort(CarCommand.VehicleInfo.VIN, listOf(message("49 02 01 31 44 34"), message("49 04 01 31")))
        assertEquals(listOf(ObdAnswer.Positive(0x7E8, bytes("01 31 44 34"))), vin.positive)

        val adapter = ObdResponses.sort(CarCommand.Adapter.VOLTAGE, listOf(message("41 0C 1A F8")))
        assertEquals(ObdAnswers(emptyList(), emptyList(), emptySet(), 1), adapter)
    }

    // ---- support bitmaps ----

    @Test
    fun supportBitmapsAreReadFromTheMostSignificantBit() {
        // Wikipedia, section "Service 01 PID 00", worked example BE1FA813.
        assertEquals(setOf(0x01, 0x03, 0x04, 0x05, 0x06, 0x07, 0x0C, 0x0D, 0x0E, 0x0F, 0x10, 0x11, 0x13, 0x15, 0x1C, 0x1F, 0x20),
            ObdSupport.decode(0x00, bytes("BE 1F A8 13")))
        // Data sheet, page 30: "41 00 BE 1F B8 10".
        assertEquals(setOf(0x01, 0x03, 0x04, 0x05, 0x06, 0x07, 0x0C, 0x0D, 0x0E, 0x0F, 0x10, 0x11, 0x13, 0x14, 0x15, 0x1C),
            ObdSupport.decode(0x00, bytes("BE 1F B8 10")))
        assertEquals(setOf(0x21, 0x40), ObdSupport.decode(0x20, bytes("80 00 00 01")))
        assertEquals(emptySet<Int>(), ObdSupport.decode(0x40, bytes("00 00 00 00")))
        // The last bitmap ends at FF: there is no identifier 100.
        assertEquals((0xE1..0xFF).toSet(), ObdSupport.decode(0xE0, bytes("FF FF FF FF")))
    }

    @Test
    fun aBitmapOfTheWrongFormIsNotRead() {
        assertNull(ObdSupport.decode(0x00, bytes("BE 1F A8")))
        assertNull(ObdSupport.decode(0x00, bytes("BE 1F A8 13 00")))
        assertNull(ObdSupport.decode(0x00, emptyList()))
        assertNull(ObdSupport.decode(0x10, bytes("BE 1F A8 13")))
        assertNull(ObdSupport.decode(0x100, bytes("BE 1F A8 13")))
        assertNull(ObdSupport.decode(0x00, listOf(0xBE, 0x1F, 0x100, 0x13)))
        assertNull(ObdSupport.decode(0x00, listOf(0xBE, 0x1F, -1, 0x13)))
    }

    @Test
    fun theNextBitmapIsOnlyAskedWhenAnnounced() {
        assertEquals(0x20, ObdSupport.next(0x00, setOf(0x01, 0x20)))
        assertNull(ObdSupport.next(0x00, setOf(0x01, 0x1F)))
        assertEquals(0xE0, ObdSupport.next(0xC0, setOf(0xE0)))
        assertNull(ObdSupport.next(0xE0, (0xE1..0xFF).toSet()))
        assertNull(ObdSupport.next(0x13, setOf(0x33)))
        assertEquals(listOf(0x00, 0x20, 0x40, 0x60, 0x80, 0xA0, 0xC0, 0xE0), ObdSupport.RANGES)
    }

    // ---- current values ----

    @Test
    fun theWorkedExamplesOfTheDataSheetComeOut() {
        // Data sheet, page 30: "41 05 7B" – 7B is 123, minus 40 gives 83 °C.
        assertEquals(83.0, LivePid.COOLANT_TEMPERATURE.decode(bytes("7B"))!!, 0.0)
        assertEquals("83 °C", LivePid.COOLANT_TEMPERATURE.text(83.0))
        // Data sheet, page 31: "41 0C 1A F8" – 1AF8 is 6904, divided by 4 gives 1726 rpm.
        assertEquals(1726.0, LivePid.ENGINE_SPEED.decode(bytes("1A F8"))!!, 0.0)
        assertEquals("1726 1/min", LivePid.ENGINE_SPEED.text(1726.0))
    }

    @Test
    fun everyFormulaAtBothEndsOfItsRange() {
        val oneByte = mapOf(
            LivePid.ENGINE_LOAD to (0.0 to 100.0), LivePid.COOLANT_TEMPERATURE to (-40.0 to 215.0), LivePid.INTAKE_PRESSURE to (0.0 to 255.0),
            LivePid.VEHICLE_SPEED to (0.0 to 255.0), LivePid.INTAKE_AIR_TEMPERATURE to (-40.0 to 215.0), LivePid.THROTTLE to (0.0 to 100.0),
            LivePid.COMMANDED_EGR to (0.0 to 100.0), LivePid.FUEL_LEVEL to (0.0 to 100.0), LivePid.WARM_UPS_SINCE_CLEAR to (0.0 to 255.0),
            LivePid.BAROMETRIC_PRESSURE to (0.0 to 255.0), LivePid.RELATIVE_THROTTLE to (0.0 to 100.0), LivePid.AMBIENT_TEMPERATURE to (-40.0 to 215.0),
            LivePid.ACCELERATOR_PEDAL to (0.0 to 100.0), LivePid.OIL_TEMPERATURE to (-40.0 to 215.0))
        val twoBytes = mapOf(
            LivePid.ENGINE_SPEED to (0.0 to 16383.75), LivePid.AIR_FLOW to (0.0 to 655.35), LivePid.RUN_TIME to (0.0 to 65535.0),
            LivePid.DISTANCE_WITH_LAMP to (0.0 to 65535.0), LivePid.RAIL_PRESSURE to (0.0 to 655350.0), LivePid.DISTANCE_SINCE_CLEAR to (0.0 to 65535.0),
            LivePid.MODULE_VOLTAGE to (0.0 to 65.535), LivePid.TIME_WITH_LAMP to (0.0 to 65535.0), LivePid.TIME_SINCE_CLEAR to (0.0 to 65535.0),
            LivePid.FUEL_RATE to (0.0 to 3276.75))
        assertEquals(LivePid.entries.toSet(), oneByte.keys + twoBytes.keys)
        for ((pid, range) in oneByte) {
            assertEquals(pid.name, 1, pid.bytes)
            assertEquals(pid.name, range.first, pid.decode(listOf(0x00))!!, 1e-9)
            assertEquals(pid.name, range.second, pid.decode(listOf(0xFF))!!, 1e-9)
        }
        for ((pid, range) in twoBytes) {
            assertEquals(pid.name, 2, pid.bytes)
            assertEquals(pid.name, range.first, pid.decode(listOf(0x00, 0x00))!!, 1e-9)
            assertEquals(pid.name, range.second, pid.decode(listOf(0xFF, 0xFF))!!, 1e-9)
        }
        // The high byte counts 256: one step of it, alone.
        assertEquals(64.0, LivePid.ENGINE_SPEED.decode(listOf(0x01, 0x00))!!, 0.0)
        assertEquals(2.56, LivePid.AIR_FLOW.decode(listOf(0x01, 0x00))!!, 1e-9)
        assertEquals(12.58, LivePid.MODULE_VOLTAGE.decode(bytes("31 24"))!!, 1e-9)
        assertEquals(50.196, LivePid.FUEL_LEVEL.decode(listOf(0x80))!!, 0.001)
    }

    @Test
    fun anAnswerOfTheWrongLengthIsNotDecoded() {
        for (pid in LivePid.entries) {
            assertNull(pid.name, pid.decode(emptyList()))
            assertNull(pid.name, pid.decode(List(pid.bytes + 1) { 0x10 }))
            if (pid.bytes == 2) assertNull(pid.name, pid.decode(listOf(0x10)))
            assertNull(pid.name, pid.decode(List(pid.bytes) { 0x100 }))
            assertNull(pid.name, pid.decode(List(pid.bytes) { -1 }))
        }
    }

    @Test
    fun theCatalogIsConsistentAndEveryEntryCarriesItsSource() {
        assertEquals(24, LivePid.entries.size)
        assertEquals(LivePid.entries.size, LivePid.entries.map { it.pid }.toSet().size)
        for (pid in LivePid.entries) {
            assertEquals(pid, LivePid.of(pid.pid))
            assertTrue(pid.name, pid.source.contains("en.wikipedia.org/wiki/OBD-II_PIDs") && pid.source.contains("18.12.2026"))
            assertTrue(pid.name, pid.source.contains("nicht geöffnet"))
            assertTrue(pid.name, pid.formula.contains("A"))
            assertEquals(pid.name, pid.bytes == 2, pid.formula.contains("B"))
            assertTrue(pid.name, pid.bytes in 1..2 && pid.decimals in 0..2)
            // A label has to fit a table cell of the stage and must not carry one of its separators.
            assertTrue(pid.label, pid.label.length in 3..26)
            assertFalse(pid.label, pid.label.any { it in "[]|;,=#" })
            assertTrue(pid.unit, pid.unit.length <= 6)
        }
        assertTrue(LivePid.COOLANT_TEMPERATURE.source.contains("ELM327-Datenblatt"))
        assertTrue(LivePid.ENGINE_SPEED.source.contains("ELM327-Datenblatt"))
        assertNull(LivePid.of(0x00))
        assertNull(LivePid.of(0x01))
        assertNull(LivePid.of(0x7A))
        // What has no sourced formula is named, not decoded.
        assertEquals(setOf(0x7A, 0x7B, 0x7C, 0x83, 0x85), LivePid.NAMED_ONLY.keys)
        for (pid in LivePid.NAMED_ONLY.keys) assertNull(LivePid.of(pid))
    }

    @Test
    fun figuresAreWrittenWithACommaAndWithoutGrouping() {
        assertEquals("12,58 V", LivePid.MODULE_VOLTAGE.text(12.58))
        assertEquals("50,2 %", LivePid.FUEL_LEVEL.text(50.196))
        assertEquals("655350 kPa", LivePid.RAIL_PRESSURE.text(655350.0))
        assertEquals("-40 °C", LivePid.OIL_TEMPERATURE.text(-40.0))
        assertEquals("12", LivePid.WARM_UPS_SINCE_CLEAR.text(12.0))
        assertEquals("0,0", CarNumbers.plain(-0.04, 1))
        assertEquals("-0,1", CarNumbers.plain(-0.06, 1))
        assertEquals("0", CarNumbers.plain(-0.4, 0))
        assertEquals("1234,5", CarNumbers.plain(1234.5, 1))
        assertEquals("16383,75", CarNumbers.plain(16383.75, 2))
        assertEquals("1,000", CarNumbers.plain(1.0, 9))
        assertEquals("1", CarNumbers.plain(1.2, -3))
        assertEquals("83 °C", LiveReading(LivePid.COOLANT_TEMPERATURE, 0x7E8, 83.0).text)
    }

    // ---- monitor status ----

    @Test
    fun theMonitorStatusOfTheDataSheetExample() {
        // Data sheet, page 32: "41 01 81 07 65 04" – 81: lamp on, one code.
        val status = checkNotNull(ObdMonitors.decode(bytes("81 07 65 04")))
        assertTrue(status.lampOn)
        assertEquals(1, status.codeCount)
        assertFalse(status.compressionIgnition)
        assertEquals(11, status.tests.size)
        assertEquals(listOf("Bauteile", "Kraftstoffsystem", "Verbrennungsaussetzer", "Lambdasonden-Heizung", "Lambdasonde", "Tankentlüftung", "Katalysator"),
            status.tests.filter { it.available }.map { it.name })
        // Constructed reading of the fourth byte (04): the bit of the evaporative system is set, so that test has not run.
        assertEquals(listOf("Tankentlüftung"), status.open)
    }

    @Test
    fun aDieselReportsItsOwnTests() {
        // Constructed: lamp off, no code, compression ignition, misfire and particulate filter monitors not yet complete.
        val status = checkNotNull(ObdMonitors.decode(bytes("00 1F EB 40")))
        assertFalse(status.lampOn)
        assertEquals(0, status.codeCount)
        assertTrue(status.compressionIgnition)
        assertEquals(9, status.tests.size)
        assertTrue(status.tests.all { it.available })
        assertEquals(listOf("Verbrennungsaussetzer", "Partikelfilter"), status.open)
        // A test the engine does not have is never "open", whatever its completeness bit says.
        val absent = checkNotNull(ObdMonitors.decode(bytes("00 78 00 FF")))
        assertTrue(absent.open.isEmpty())
        assertEquals(127, checkNotNull(ObdMonitors.decode(bytes("7F 00 00 00"))).codeCount)
        assertFalse(checkNotNull(ObdMonitors.decode(bytes("7F 00 00 00"))).lampOn)
    }

    @Test
    fun aMonitorStatusOfTheWrongFormIsNotRead() {
        assertNull(ObdMonitors.decode(bytes("81 07 65")))
        assertNull(ObdMonitors.decode(bytes("81 07 65 04 00")))
        assertNull(ObdMonitors.decode(emptyList()))
        assertNull(ObdMonitors.decode(listOf(0x81, 0x07, 0x165, 0x04)))
    }

    // ---- trouble codes ----

    @Test
    fun troubleCodesAreReadInPairs() {
        // Data sheet, page 32: the bytes 01 33 are the code P0133.
        assertEquals("P0133", ObdFaults.code(0x01, 0x33))
        // Wikipedia, section "Service 03": C158 is U0158.
        assertEquals("U0158", ObdFaults.code(0xC1, 0x58))
        // Constructed from the table of first digits (data sheet, page 32).
        assertEquals("P1131", ObdFaults.code(0x11, 0x31))
        assertEquals("C0123", ObdFaults.code(0x41, 0x23))
        assertEquals("B1ABC", ObdFaults.code(0x9A, 0xBC))
        assertEquals("U1016", ObdFaults.code(0xD0, 0x16))
        assertEquals("U3FFF", ObdFaults.code(0xFF, 0xFF))
        val firsts = (0..15).map { ObdFaults.code(it shl 4, 0).take(2) }
        assertEquals(listOf("P0", "P1", "P2", "P3", "C0", "C1", "C2", "C3", "B0", "B1", "B2", "B3", "U0", "U1", "U2", "U3"), firsts)
    }

    @Test
    fun aCodeListOnCanStartsWithItsCount() {
        assertEquals(listOf("P0133", "U0158"), ObdFaults.decode(bytes("02 01 33 C1 58")))
        assertEquals(emptyList<String>(), ObdFaults.decode(bytes("00")))
        assertEquals(emptyList<String>(), ObdFaults.decode(bytes("00 00 00 00 00 00")))
        assertEquals(listOf("P0133"), ObdFaults.decode(bytes("01 01 33 00 00 00")))
        assertEquals(listOf("P0133"), ObdFaults.decode(bytes("02 00 00 01 33")))
        val many = listOf(60) + List(60) { index -> listOf(0x01, index + 1) }.flatten()
        assertEquals(60, ObdFaults.decode(many)!!.size)
    }

    @Test
    fun aCodeListThatContradictsItselfIsNotShownInPart() {
        assertNull(ObdFaults.decode(emptyList()))
        assertNull(ObdFaults.decode(bytes("02 01 33")))
        assertNull(ObdFaults.decode(bytes("01 01")))
        assertNull(ObdFaults.decode(bytes("01 01 33 02 34")))
        assertNull(ObdFaults.decode(bytes("00 01 33")))
        assertNull(ObdFaults.decode(listOf(0x01, 0x101, 0x33)))
        assertNull(ObdFaults.decode(bytes("FF 01 33")))
    }

    @Test
    fun theGroupOfACodeFollowsTheTableOfTheDataSheet() {
        assertEquals("Antrieb, genormt", ObdFaults.family("P0133"))
        assertEquals("Antrieb, herstellereigen", ObdFaults.family("P1131"))
        assertEquals("Antrieb, genormt", ObdFaults.family("P2002"))
        assertEquals("Antrieb, gemeinsam festgelegt", ObdFaults.family("P3400"))
        assertEquals("Fahrwerk, genormt", ObdFaults.family("C0123"))
        assertEquals("Fahrwerk, herstellereigen", ObdFaults.family("C2000"))
        assertEquals("Fahrwerk, reserviert", ObdFaults.family("C3000"))
        assertEquals("Karosserie, herstellereigen", ObdFaults.family("B1ABC"))
        assertEquals("Netzwerk, genormt", ObdFaults.family("U0158"))
        assertEquals("Netzwerk, reserviert", ObdFaults.family("U3FFF"))
        for (text in listOf("", "P013", "P01333", "X0133", "P4000", "P01G3", "p0133", "P0 33", "P0133\n")) assertNull(text, ObdFaults.family(text))
        for (high in 0..0xFF step 7) for (low in 0..0xFF step 13) assertNotNull(ObdFaults.family(ObdFaults.code(high, low)))
    }

    // ---- vehicle identification number ----

    @Test
    fun theVinExampleOfTheDataSheetIsReadAndShortenedByDefault() {
        // Data sheet, page 44: the example number 1D4GP00R55B123456 – an example of the data sheet, not a real car.
        val vin = checkNotNull(ObdVin.decode(bytes("01 31 44 34 47 50 30 30 52 35 35 42 31 32 33 34 35 36")))
        assertEquals("1D4GP00R55B123456", vin.full)
        assertEquals("1D4", vin.maker)
        assertEquals("1D4…3456", vin.masked)
        assertEquals("1D4…3456", vin.toString())
        assertEquals("1D4…3456", "$vin")
        assertEquals(vin, ObdVin.decode(bytes("01 00 00 31 44 34 47 50 30 30 52 35 35 42 31 32 33 34 35 36")))
    }

    @Test
    fun whatIsNotExactlyOneNumberOfSeventeenCharactersIsNotAVin() {
        val body = "31 44 34 47 50 30 30 52 35 35 42 31 32 33 34 35 36"
        assertNull(ObdVin.decode(emptyList()))
        assertNull(ObdVin.decode(bytes(body)))
        assertNull(ObdVin.decode(bytes("02 $body")))
        assertNull(ObdVin.decode(bytes("00 $body")))
        assertNull(ObdVin.decode(bytes("01 $body 37")))
        assertNull(ObdVin.decode(bytes("01 " + body.dropLast(3))))
        assertNull(ObdVin.decode(bytes("01 " + body.replaceFirst("44", "64"))))
        assertNull(ObdVin.decode(bytes("01 " + body.replaceFirst("44", "2D"))))
        assertNull(ObdVin.decode(bytes("01 " + body.replaceFirst("44", "5B"))))
        assertNull(ObdVin.decode(bytes("01 " + body.replaceFirst("44", "00"))))
        assertNull(ObdVin.decode(bytes("01 " + "00 ".repeat(17))))
        assertNull(ObdVin.decode(List(4_000) { 0x41 }))
    }

    // ---- exhaust gas temperature, enumerations ----

    @Test
    fun exhaustTemperaturesOnlyOfTheSensorsReported() {
        // Constructed: sensors 1 and 2 supported; 0FA0 = 4000 → 360 °C, 1388 = 5000 → 460 °C; the other two carry noise.
        assertEquals(listOf(ExhaustTemperature(1, 1, 360.0), ExhaustTemperature(1, 2, 460.0)),
            ObdExhaust.decode(0x78, bytes("03 0F A0 13 88 FF FF 12 34")))
        assertEquals(listOf(ExhaustTemperature(2, 4, -40.0)), ObdExhaust.decode(0x79, bytes("08 FF FF FF FF FF FF 00 00")))
        assertEquals(emptyList<ExhaustTemperature>(), ObdExhaust.decode(0x78, bytes("F0 0F A0 13 88 FF FF 12 34")))
        assertEquals(6513.5, ObdExhaust.decode(0x78, bytes("01 FF FF 00 00 00 00 00 00"))!![0].celsius, 1e-9)
        assertNull(ObdExhaust.decode(0x78, bytes("03 0F A0 13 88 FF FF 12")))
        assertNull(ObdExhaust.decode(0x78, bytes("03 0F A0 13 88 FF FF 12 34 00")))
        assertNull(ObdExhaust.decode(0x77, bytes("03 0F A0 13 88 FF FF 12 34")))
        assertNull(ObdExhaust.decode(0x7A, bytes("03 0F A0 13 88 FF FF 12 34")))
    }

    @Test
    fun enumerationsNameOnlyWhatTheTableWasReadFor() {
        assertEquals("EOBD (Europa)", ObdEnumerations.obdStandard(6))
        assertEquals("OBD-II (CARB)", ObdEnumerations.obdStandard(1))
        assertEquals("JOBD, EOBD und OBD-II", ObdEnumerations.obdStandard(13))
        assertNull(ObdEnumerations.obdStandard(0))
        assertNull(ObdEnumerations.obdStandard(14))
        assertEquals("Benzin", ObdEnumerations.fuelType(1))
        assertEquals("Diesel", ObdEnumerations.fuelType(4))
        assertNull(ObdEnumerations.fuelType(0))
        assertNull(ObdEnumerations.fuelType(9))
        assertNull(ObdEnumerations.fuelType(255))
    }
}
