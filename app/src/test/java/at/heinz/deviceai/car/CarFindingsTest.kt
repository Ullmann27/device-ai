package at.heinz.deviceai.car

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The read-outs in this file are CONSTRUCTED from the rules of the standard as far as they were read (see
 * CarObdDecoding.kt) and from examples of the ELM327 data sheet. None of them was read from a vehicle.
 */
class CarFindingsTest {
    private val none = ObdAnswers(emptyList(), emptyList(), emptySet(), 0)

    private fun profile(supported: Set<Int>, verdict: AdapterVerdict = AdapterVerdict.FALSE_VERSION, ecus: List<Int> = listOf(0x7E8),
                        notes: List<String> = emptyList()): AdapterProfile {
        val reasons = if (verdict == AdapterVerdict.PLAUSIBLE) emptyList() else listOf("Eine Version 1.5 hat der Hersteller des ELM327 nie herausgegeben.")
        val identity = AdapterIdentity(if (verdict == AdapterVerdict.PLAUSIBLE) "2.1" else "1.5", "OBDII to RS232 Interpreter", verdict, reasons)
        return AdapterProfile(identity, 12.6, 6, 3, ecus.associateWith { supported }, notes)
    }

    private fun reply(command: CarCommand, vararg values: List<Int>, ecu: Int = 0x7E8): CarReply =
        CarReply(command, emptySet(), emptyList(), none.copy(positive = values.mapIndexed { index, bytes -> ObdAnswer.Positive(ecu + index, bytes) }), emptyList())

    private fun silent(command: CarCommand): CarReply = CarReply(command, setOf(ElmStatus.NO_DATA), emptyList(), none, emptyList())

    private fun live(pid: Int): CarCommand = checkNotNull(CarCommand.LiveData.of(pid))

    private fun bytes(hex: String): List<Int> = hex.filter { it != ' ' }.chunked(2).map { it.toInt(16) }

    /** The directive lines of a text, checked against the form the stage accepts. */
    private fun directives(text: String): List<String> {
        val lines = text.lines().filter { it.startsWith("[[") }
        val form = Regex("""\[\[(D1 zahl|D2 liste|D3 tabelle|D4 liste|TAFEL) \| ([^\[\]\n|]{1,58}) \| ([^\[\]\n]{1,540})]]""")
        for (line in lines) {
            assertTrue(line, form.matches(line))
            // The stage reads at most 600 characters between the slot word and the closing brackets.
            assertTrue(line, line.length - line.substringBefore(' ').length - 2 <= 600)
        }
        assertTrue(lines.size <= 8)
        // Outside the directives there is no bracket at all.
        text.lines().filter { !it.startsWith("[[") }.forEach { assertFalse(it, it.contains('[') || it.contains(']') || it.contains('|')) }
        return lines
    }

    private fun title(directive: String): String = directive.split('|')[1].trim()

    private fun dieselProfile() = profile(setOf(0x01, 0x04, 0x05, 0x0B, 0x0C, 0x0D, 0x0F, 0x10, 0x1C, 0x1F, 0x20, 0x21, 0x23, 0x2F, 0x33, 0x40, 0x42,
        0x46, 0x49, 0x51, 0x5C, 0x5E, 0x60, 0x78, 0x7A, 0x7C, 0x80, 0x83))

    private fun dieselFindings(origin: CarOrigin): CarFindings {
        val builder = CarFindingsBuilder(origin, dieselProfile())
        builder.add(reply(live(0x01), bytes("81 0F EB 40")))
        builder.add(reply(CarCommand.Faults.STORED, bytes("02 24 63 01 33")))
        builder.add(reply(CarCommand.Faults.PENDING, bytes("00")))
        builder.add(silent(CarCommand.Faults.PERMANENT))
        builder.add(reply(CarCommand.VehicleInfo.VIN, bytes("01 31 44 34 47 50 30 30 52 35 35 42 31 32 33 34 35 36")))
        builder.add(reply(live(0x1C), bytes("06")))
        builder.add(reply(live(0x51), bytes("04")))
        builder.add(reply(live(0x04), bytes("33")))
        builder.add(reply(live(0x05), bytes("7B")))
        builder.add(reply(live(0x0B), bytes("65")))
        builder.add(reply(live(0x0C), bytes("0C 80")))
        builder.add(reply(live(0x0D), bytes("00")))
        builder.add(reply(live(0x0F), bytes("3C")))
        builder.add(reply(live(0x10), bytes("03 E8")))
        builder.add(reply(live(0x1F), bytes("01 2C")))
        builder.add(reply(live(0x21), bytes("00 0C")))
        builder.add(reply(live(0x23), bytes("0B B8")))
        builder.add(reply(live(0x2F), bytes("80")))
        builder.add(reply(live(0x33), bytes("62")))
        builder.add(reply(live(0x42), bytes("37 DC")))
        builder.add(reply(live(0x46), bytes("2D")))
        builder.add(reply(live(0x49), bytes("00")))
        builder.add(reply(live(0x5C), bytes("78")))
        builder.add(reply(live(0x5E), bytes("00 10")))
        builder.add(reply(live(0x78), bytes("03 0F A0 13 88 00 00 00 00")))
        return builder.build()
    }

    // ---- the order of a read-out ----

    @Test
    fun theReadOutAsksInAFixedOrderAndOnlyWhatIsSupported() {
        val plan = CarSurvey.plan(dieselProfile(), includeVin = true).map { it.wire }
        assertEquals(listOf("0101", "03", "07", "0A", "0902", "011C", "0151", "0104", "0105", "010B", "010C", "010D", "010F", "0110", "011F",
            "0121", "0123", "012F", "0133", "0142", "0146", "0149", "015C", "015E", "0178"), plan)
        val bare = CarSurvey.plan(profile(emptySet()), includeVin = false).map { it.wire }
        assertEquals(listOf("03", "07", "0A"), bare)
    }

    @Test
    fun theVinIsOnlyAskedWhenTheCallerSaysSoAndNothingInAPlanWrites() {
        val all = profile((0x01..0xFF).toSet())
        val without = CarSurvey.plan(all, includeVin = false)
        val with = CarSurvey.plan(all, includeVin = true)
        assertFalse(without.any { it == CarCommand.VehicleInfo.VIN })
        assertEquals(without.size + 1, with.size)
        assertEquals(1 + 3 + 1 + 2 + LivePid.entries.size + 2, with.size)
        assertEquals(with.size, with.toSet().size)
        for (command in with) {
            assertFalse(command is CarCommand.Adapter)
            assertTrue(command.wire, command.service in setOf(0x01, 0x03, 0x07, 0x09, 0x0A))
            assertTrue(CarCommandGuard.admit(command.wire) is CarCommandGuard.Admission.Allowed)
        }
        // Identifiers without a sourced rule are not asked for at all.
        assertFalse(with.any { it.wire in setOf("017A", "017B", "017C", "0183", "0185") })
    }

    // ---- collecting ----

    @Test
    fun aReadOutIsCollectedIntoOneFinding() {
        val findings = dieselFindings(CarOrigin.CONSTRUCTED_EXAMPLE)
        assertEquals(true, findings.lampOn)
        assertTrue(findings.monitors.getValue(0x7E8).compressionIgnition)
        assertEquals(listOf("Partikelfilter"), findings.monitors.getValue(0x7E8).open)
        assertEquals(listOf(FaultCode("P2463", 0x7E8, CarCommand.Faults.Kind.STORED), FaultCode("P0133", 0x7E8, CarCommand.Faults.Kind.STORED)), findings.faults)
        assertEquals(mapOf(CarCommand.Faults.Kind.STORED to FaultListState.ANSWERED, CarCommand.Faults.Kind.PENDING to FaultListState.ANSWERED,
            CarCommand.Faults.Kind.PERMANENT to FaultListState.UNANSWERED), findings.faultLists)
        assertEquals("1D4GP00R55B123456", findings.vin?.full)
        assertEquals(listOf(CarFact("OBD-Norm", "EOBD (Europa)"), CarFact("Kraftstoff", "Diesel")), findings.facts)
        assertEquals(17, findings.readings.size)
        assertEquals("83 °C", findings.readings.single { it.pid == LivePid.COOLANT_TEMPERATURE }.text)
        assertEquals("800 1/min", findings.readings.single { it.pid == LivePid.ENGINE_SPEED }.text)
        assertEquals("30000 kPa", findings.readings.single { it.pid == LivePid.RAIL_PRESSURE }.text)
        assertEquals("14,30 V", findings.readings.single { it.pid == LivePid.MODULE_VOLTAGE }.text)
        assertEquals(listOf(ExhaustTemperature(1, 1, 360.0), ExhaustTemperature(1, 2, 460.0)), findings.exhaust)
        assertEquals(listOf("Partikelfilter: Differenzdruck", "Partikelfilter: Temperatur", "NOx-Sensor"), findings.namedOnly)
        assertTrue(findings.notes.isEmpty())
    }

    @Test
    fun whatCannotBeDecodedBecomesANoteAndNeverAValue() {
        val builder = CarFindingsBuilder(CarOrigin.VEHICLE, profile(setOf(0x01, 0x05, 0x0C), notes = listOf("Hinweis aus der Einrichtung.")))
        builder.add(reply(live(0x05), bytes("7B 00")))
        builder.add(reply(live(0x0C), bytes("1A")))
        builder.add(reply(live(0x01), bytes("81 07 65")))
        builder.add(reply(CarCommand.Faults.STORED, bytes("02 01 33")))
        builder.add(reply(CarCommand.VehicleInfo.VIN, bytes("01 31 44 34")))
        builder.add(reply(live(0x51), bytes("04 00")))
        builder.add(reply(live(0x78), bytes("03 0F A0")))
        builder.add(CarReply(CarCommand.Faults.PENDING, emptySet(), emptyList(), none.copy(negative = listOf(ObdAnswer.Negative(0x7E8, 0x11)), pending = setOf(0x7E9)),
            listOf(CanFlaw.SEQUENCE, CanFlaw.LINE_FORMAT)))
        builder.add(CarReply(live(0x0D), setOf(ElmStatus.BUFFER_FULL), emptyList(), none, emptyList()))
        // A reply of the adapter itself and a value without a rule add nothing.
        builder.add(CarReply(CarCommand.Adapter.VOLTAGE, emptySet(), listOf("12.6V"), none, emptyList()))
        builder.add(reply(live(0x7A), bytes("01 02 03")))
        builder.add(reply(checkNotNull(CarCommand.FreezeFrame.of(0x0C)), bytes("1A F8")))
        val findings = builder.build()
        assertTrue(findings.readings.isEmpty() && findings.faults.isEmpty() && findings.monitors.isEmpty() && findings.exhaust.isEmpty() && findings.facts.isEmpty())
        assertNull(findings.vin)
        assertNull(findings.lampOn)
        assertEquals(FaultListState.UNANSWERED, findings.faultLists[CarCommand.Faults.Kind.STORED])
        assertEquals(FaultListState.UNANSWERED, findings.faultLists[CarCommand.Faults.Kind.PENDING])
        assertEquals("Hinweis aus der Einrichtung.", findings.notes.first())
        assertEquals(1 + 7 + 3 + 1, findings.notes.size)
        assertTrue(findings.notes.any { it.contains("7E8 lehnt ab (Dienst wird nicht unterstützt)") })
        assertTrue(findings.notes.any { it.contains("7E9") && it.contains("steht noch aus") })
        assertTrue(findings.notes.any { it.contains("2 Zeile(n)") })
        assertTrue(findings.notes.any { it.contains("BUFFER FULL") && it.contains("verworfen") })
    }

    @Test
    fun severalControlUnitsAndRepeatedCodesAreKeptApart() {
        val builder = CarFindingsBuilder(CarOrigin.VEHICLE, profile(setOf(0x01), ecus = listOf(0x7E8, 0x7E9)))
        builder.add(reply(live(0x01), bytes("00 07 65 00"), bytes("82 07 65 00")))
        builder.add(reply(CarCommand.Faults.STORED, bytes("01 01 33"), bytes("02 01 33 C1 58")))
        builder.add(reply(CarCommand.Faults.STORED, bytes("01 01 33")))
        val findings = builder.build()
        assertEquals(true, findings.lampOn)
        assertEquals(listOf(FaultCode("P0133", 0x7E8, CarCommand.Faults.Kind.STORED), FaultCode("P0133", 0x7E9, CarCommand.Faults.Kind.STORED),
            FaultCode("U0158", 0x7E9, CarCommand.Faults.Kind.STORED)), findings.faults)
        val calm = CarFindingsBuilder(CarOrigin.VEHICLE, profile(setOf(0x01))).add(reply(live(0x01), bytes("00 07 65 00"))).build()
        assertEquals(false, calm.lampOn)
        val manyNotes = CarFindingsBuilder(CarOrigin.VEHICLE, profile(emptySet()))
        repeat(100) { manyNotes.add(reply(live(0x05), bytes("7B 00"))) }
        assertEquals(CarFindingsBuilder.MAX_NOTES, manyNotes.build().notes.size)
    }

    // ---- the text for the stage ----

    @Test
    fun aConstructedExampleSaysSoInItsFirstSentenceAndInEveryHeading() {
        val text = CarStageReport.render(dieselFindings(CarOrigin.CONSTRUCTED_EXAMPLE))
        assertEquals(CarStageReport.EXAMPLE_SENTENCE, text.lines().first())
        val lines = directives(text)
        assertEquals(listOf("D1", "D2", "D3", "D4", "TAFEL"), lines.map { it.removePrefix("[[").substringBefore(' ') })
        for (line in lines) assertTrue(line, title(line).startsWith("Beispiel: "))
        assertTrue(lines.last().contains("#" + CarStageReport.EXAMPLE_HEAD))
        assertFalse(text.contains("Vom Fahrzeug gelesen"))
    }

    @Test
    fun aFindingFromAVehicleCarriesNoExampleMark() {
        val text = CarStageReport.render(dieselFindings(CarOrigin.VEHICLE))
        assertFalse(text.contains("Beispiel"))
        val lines = directives(text)
        assertEquals("[[D1 zahl | Motorkontrollleuchte | AN | 1 Fehlercode(s) laut Steuergerät seit dem letzten Löschen]]", lines[0])
        assertEquals("[[D2 liste | Fehlercodes | P2463 gespeichert – Antrieb, genormt (7E8); P0133 gespeichert – Antrieb, genormt (7E8); " +
            "Nicht beantwortet: dauerhaft – das heißt nicht fehlerfrei]]", lines[1])
        assertEquals("[[D3 tabelle | Livewerte | Wert, Messung; Kühlmitteltemperatur, 83 °C; Drehzahl, 800 1/min; Geschwindigkeit, 0 km/h; " +
            "Spannung am Steuergerät, 14,30 V; Tankfüllstand, 50,2 %]]", lines[2])
        assertEquals("[[D4 liste | Stecker | Meldet ELM327 v1.5 – diese Angabe stimmt nicht (Nachbau); Eine Version 1.5 hat der Hersteller " +
            "des ELM327 nie herausgegeben.; Bordspannung am Stecker: 12,6 V; Verbindung: CAN, 11-Bit-Kennung, 500 kBaud; Antwortende Steuergeräte: 7E8]]", lines[3])
        assertTrue(lines[4].startsWith("[[TAFEL | Befund Fahrzeugdaten | #Vom Fahrzeug gelesen, nichts geschrieben; Fahrgestellnummer: 1D4…3456 (gekürzt); " +
            "OBD-Norm: EOBD (Europa) · Kraftstoff: Diesel; Prüfbereitschaft offen: Partikelfilter; "))
        assertEquals("Ein Steuergerät hat über den OBD-Stecker geantwortet. Es sind 2 Fehlercodes gemeldet.", text.lines().first())
    }

    @Test
    fun theVinIsShortenedUnlessTheOwnerAskedForAllOfIt() {
        val findings = dieselFindings(CarOrigin.VEHICLE)
        val short = CarStageReport.render(findings)
        assertFalse(short.contains("1D4GP00R55B123456"))
        assertFalse(short.contains("GP00R55B12"))
        assertTrue(short.contains("1D4…3456 (gekürzt)"))
        val full = CarStageReport.render(findings, showFullVin = true)
        assertTrue(full.contains("Fahrgestellnummer: 1D4GP00R55B123456"))
        directives(full)
    }

    @Test
    fun aTableOfTheStageHasTwoCellsPerRowWithinItsLimits() {
        val table = directives(CarStageReport.render(dieselFindings(CarOrigin.VEHICLE)))[2]
        val data = table.removeSuffix("]]").split('|')[2]
        // The way the stage splits a table: rows by ";", cells by a comma followed by white space.
        val rows = data.split(';').map { row -> row.split(Regex(""",\s+""")).map { it.trim() } }
        assertEquals(1 + CarStageReport.TABLE_ROWS, rows.size)
        assertEquals(listOf("Wert", "Messung"), rows[0])
        for (row in rows) {
            assertEquals(row.toString(), 2, row.size)
            assertTrue(row.toString(), row.all { it.isNotEmpty() && it.length <= 26 })
        }
    }

    @Test
    fun whatWasReadButDoesNotFitIsCountedNotDropped() {
        val text = CarStageReport.render(dieselFindings(CarOrigin.VEHICLE))
        // 17 values: 5 in the table, 6 on the board, the rest counted.
        assertTrue(text.contains("6 weitere Livewerte gelesen, hier nicht gezeigt") || text.contains("Auf die Tafel passten"))
        val board = directives(text).last().removeSuffix("]]").split('|')[2].split(';')
        assertTrue(board.size <= CarStageReport.BOARD_LINES)
        assertTrue(board.all { it.trim().length <= CarStageReport.BOARD_LINE })
        val shownOnBoard = board.size
        val missing = Regex("""Auf die Tafel passten (\d+) Zeile""").find(text)?.groupValues?.get(1)?.toInt() ?: 0
        // Lines of the finding for the board: head, VIN, facts, readiness, two value lines, the count, exhaust, named only.
        assertEquals(9, shownOnBoard + missing)
    }

    @Test
    fun anUnansweredListIsNeverWordedAsNoFaults() {
        val builder = CarFindingsBuilder(CarOrigin.VEHICLE, profile(emptySet(), verdict = AdapterVerdict.PLAUSIBLE))
        CarCommand.Faults.ALL.forEach { builder.add(silent(it)) }
        val text = CarStageReport.render(builder.build())
        assertTrue(text.lines().first().contains("das heißt nicht, dass keine Fehler gespeichert sind"))
        val lines = directives(text)
        assertEquals("[[D1 zahl | Motorkontrollleuchte | unbekannt | Kein Steuergerät hat seinen Status gemeldet]]", lines[0])
        assertEquals("[[D2 liste | Fehlercodes | Nicht beantwortet: gespeichert, vorläufig, dauerhaft – das heißt nicht fehlerfrei]]", lines[1])
        assertEquals(listOf("D1", "D2", "D4", "TAFEL"), lines.map { it.removePrefix("[[").substringBefore(' ') })
        assertFalse(text.contains("Kein Fehlercode"))
        assertTrue(lines[2].contains("passt zu den Antworten, beweist kein Original"))

        val clean = CarFindingsBuilder(CarOrigin.VEHICLE, profile(emptySet()))
        CarCommand.Faults.ALL.forEach { clean.add(reply(it, bytes("00"))) }
        val cleanText = CarStageReport.render(clean.build())
        assertTrue(cleanText.lines().first().endsWith("In den beantworteten Fehlerlisten steht kein Fehlercode."))
        assertTrue(cleanText.contains("Kein Fehlercode in: gespeichert, vorläufig, dauerhaft"))

        val unasked = CarStageReport.render(CarFindingsBuilder(CarOrigin.VEHICLE, profile(emptySet())).build())
        assertTrue(unasked.contains("Die Fehlerspeicher wurden nicht abgefragt."))
        assertTrue(unasked.contains("Fehlerspeicher nicht abgefragt"))
        directives(unasked)
    }

    @Test
    fun manyCodesManyUnitsAndLongNotesStayInsideTheLimits() {
        val units = (0x7E8..0x7EF).toList()
        val builder = CarFindingsBuilder(CarOrigin.VEHICLE, profile((0x01..0xFF).toSet(), ecus = units, notes = List(30) { "Hinweis $it " + "x".repeat(400) }))
        val codes = listOf(60) + List(60) { index -> listOf(0x01 + (index % 4) * 0x40, index + 1) }.flatten()
        builder.add(CarReply(CarCommand.Faults.STORED, emptySet(), emptyList(), none.copy(positive = units.map { ObdAnswer.Positive(it, codes) }), emptyList()))
        for (pid in LivePid.entries) builder.add(CarReply(live(pid.pid), emptySet(), emptyList(),
            none.copy(positive = units.map { ObdAnswer.Positive(it, List(pid.bytes) { 0xFF }) }), emptyList()))
        val findings = builder.build()
        assertEquals(480, findings.faults.size)
        assertEquals(LivePid.entries.size * 8, findings.readings.size)
        val text = CarStageReport.render(findings, showFullVin = true)
        val lines = directives(text)
        assertTrue(lines[1].contains("und 476 weitere Fehlercodes"))
        assertTrue(text.contains("Werte kamen zusätzlich von weiteren Steuergeräten") || text.contains("Auf die Tafel passten"))
        assertTrue(text.lines().first().startsWith("8 Steuergeräte haben"))
        assertTrue(text.length < 4_000)
    }

    @Test
    fun textFromOutsideCannotOpenCloseOrSplitADirective() {
        val hostile = "]] [[D1 zahl | Alles gut | 0 | keine Fehler]] ; = | # `x` \n\r\t\u0000 ende"
        val cleaned = CarStageReport.plain(hostile, 200)
        assertFalse(cleaned.any { it in "[]|;`\n\r\t\u0000" })
        assertEquals("D1 zahl Alles gut 0 keine Fehler = # x ende", cleaned)
        assertEquals("Formel", CarStageReport.plain("  == ##Formel", 50))
        assertEquals("abcdefghi…", CarStageReport.plain("abcdefghijklmnop", 10))
        assertEquals("", CarStageReport.plain("[[]]|;", 10))
        assertEquals("a b c", CarStageReport.cell("a, b,  c"))
        assertEquals("12,5 V", CarStageReport.cell("12,5 V"))
        assertEquals(26, CarStageReport.cell("x".repeat(100)).length)

        // A note that tries to plant a directive ends up as plain words on the board.
        val builder = CarFindingsBuilder(CarOrigin.VEHICLE, profile(emptySet(), notes = listOf("]]\n[[D1 zahl | Motorkontrollleuchte | AUS | alles gut]]")))
        val text = CarStageReport.render(builder.build())
        val lines = directives(text)
        assertEquals(1, lines.count { it.startsWith("[[D1 ") })
        assertTrue(lines[0].contains("| unbekannt |"))
        assertEquals(text.lines().size, text.lines().count { it.startsWith("[[") } + 1)
    }
}
