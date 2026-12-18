package at.heinz.deviceai.car

import at.heinz.deviceai.cognitive.ChatReplyFormatter
import at.heinz.deviceai.cognitive.JarvisVoiceProfile
import at.heinz.deviceai.ui.Command03HoloDeck
import at.heinz.deviceai.ui.Command03HoloScript
import at.heinz.deviceai.ui.Command03HoloSpeech
import at.heinz.deviceai.voice.SpeechTextShaper
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * What the car lane says and shows. The read-outs here are CONSTRUCTED after the rules of the standard (see
 * CarObdDecoding.kt); none was read from a vehicle. The vehicle number is the example of the ELM327 data sheet that the
 * other car tests use as well.
 */
class CarAnswersTest {
    private val none = ObdAnswers(emptyList(), emptyList(), emptySet(), 0)
    private val supported = setOf(0x01, 0x05, 0x0C, 0x0D, 0x2F, 0x42)
    private val fullVin = "1D4GP00R55B123456"

    private fun profile(supported: Set<Int>, voltage: Double? = 12.6): AdapterProfile = AdapterProfile(
        AdapterIdentity("2.1", "OBDII to RS232 Interpreter", AdapterVerdict.PLAUSIBLE, emptyList()), voltage, 6, 3,
        mapOf(0x7E8 to supported), emptyList())

    private fun bytes(hex: String): List<Int> = hex.filter { it != ' ' }.chunked(2).map { it.toInt(16) }

    private fun reply(command: CarCommand, hex: String): CarReply = CarReply(command, emptySet(), emptyList(),
        none.copy(positive = listOf(ObdAnswer.Positive(0x7E8, bytes(hex)))), emptyList())

    private fun silent(command: CarCommand): CarReply = CarReply(command, setOf(ElmStatus.NO_DATA), emptyList(), none, emptyList())

    private fun live(pid: Int): CarCommand = checkNotNull(CarCommand.LiveData.of(pid))

    /** Lamp on, two stored codes and one pending, the permanent list unanswered, five values and the vehicle number. */
    private fun findings(rpm: String = "1A F8", support: Set<Int> = supported, origin: CarOrigin = CarOrigin.VEHICLE): CarFindings {
        val builder = CarFindingsBuilder(origin, profile(support))
        builder.add(reply(live(0x01), "82 07 65 04"))
        builder.add(reply(CarCommand.Faults.STORED, "02 01 33 04 20"))
        builder.add(reply(CarCommand.Faults.PENDING, "01 01 71"))
        builder.add(silent(CarCommand.Faults.PERMANENT))
        builder.add(reply(CarCommand.VehicleInfo.VIN, "01 31 44 34 47 50 30 30 52 35 35 42 31 32 33 34 35 36"))
        builder.add(reply(live(0x05), "7B"))
        builder.add(reply(live(0x0C), rpm))
        builder.add(reply(live(0x0D), "00"))
        builder.add(reply(live(0x2F), "80"))
        builder.add(reply(live(0x42), "31 0C"))
        return builder.build()
    }

    private fun read(findings: CarFindings = findings(), interruption: CarReadEnd? = null): CarReadOutcome =
        CarReadOutcome.Read(findings, interruption, 10)

    private fun answer(wish: CarWish, outcome: CarReadOutcome = read(), name: String = "OBDII"): String = CarAnswers.reply(wish, name, outcome)

    /** The text as the owner sees and hears it, and the displays, through the stage's real reader. */
    private fun parsed(text: String): Command03HoloScript.Parsed {
        val parsed = Command03HoloScript.parse(text)
        assertFalse(parsed.text, parsed.text.contains("[["))
        assertFalse(parsed.text, parsed.text.contains("]]"))
        return parsed
    }

    private fun anchors(parsed: Command03HoloScript.Parsed): Map<String, String> = parsed.cues.associate { it.slot to it.anchor }

    @Test fun theWholeStateWithEachDisplayInFrontOfItsSentence() {
        val text = answer(CarWish.Report)
        val parsed = parsed(text)
        assertEquals(listOf("D1", "D2", "D3", "D4", Command03HoloScript.BOARD), parsed.cues.map { it.slot })
        val anchors = anchors(parsed)
        assertTrue(anchors["D1"], anchors.getValue("D1").startsWith("Die Motorkontrollleuchte ist an."))
        assertTrue(anchors["D2"], anchors.getValue("D2").startsWith("Gemeldet sind 3 Fehlercodes – gespeichert: P0133 und P0420; vorläufig: P0171."))
        assertTrue(anchors["D3"], anchors.getValue("D3").startsWith("Livewerte: Kühlmitteltemperatur 83 Grad, Drehzahl 1726 Umdrehungen pro Minute"))
        assertTrue(anchors["D4"], anchors.getValue("D4").startsWith(CarAnswers.NOTHING_CHANGED))
        assertTrue(parsed.text, parsed.text.startsWith("Ich habe das Auto über „OBDII“ ausgelesen.\nDie Motorkontrollleuchte ist an.\n"))
        assertTrue(parsed.text, parsed.text.contains(CarAnswers.NO_EXPLANATIONS))
        assertTrue(parsed.text, parsed.text.contains("Die Liste „dauerhaft“ blieb ohne Antwort; das heißt nicht, dass dort nichts steht."))
        assertTrue(parsed.text, parsed.text.contains("Am Stecker liegen 12,6 Volt an."))
        assertTrue(parsed.text, parsed.text.endsWith(CarAnswers.NOTHING_CHANGED))
        // The vehicle number was read, but only the shortened form is shown, and nothing of it is said in this answer.
        assertFalse(text.contains(fullVin))
        assertTrue(text.contains("1D4…3456 (gekürzt)"))
        // The directives of the stage report, only placed: the same lines as in the finding's own rendering.
        val rendered = CarStageReport.render(findings()).lines().filter { it.startsWith("[[") }
        assertEquals(rendered, text.lines().filter { it.startsWith("[[") })
    }

    @Test fun faultsOnly() {
        val parsed = parsed(answer(CarWish.Faults))
        assertEquals(listOf("D1", "D2", "D4", Command03HoloScript.BOARD), parsed.cues.map { it.slot })
        assertTrue(parsed.text, parsed.text.startsWith("Ich habe die Fehlerspeicher über „OBDII“ ausgelesen."))
        assertTrue(parsed.text.contains("Gemeldet sind 3 Fehlercodes"))
        assertFalse("no values in a fault answer", parsed.text.contains("Livewerte:"))
    }

    @Test fun manyCodesAreCountedNotAllSpoken() {
        val builder = CarFindingsBuilder(CarOrigin.VEHICLE, profile(supported))
        builder.add(reply(CarCommand.Faults.STORED, "07 01 01 01 02 01 03 01 04 01 05 01 06 01 07"))
        builder.add(reply(CarCommand.Faults.PENDING, "01 01 08"))
        builder.add(reply(CarCommand.Faults.PERMANENT, "00"))
        val text = parsed(answer(CarWish.Faults, read(builder.build()))).text
        assertTrue(text, text.contains("Gemeldet sind 8 Fehlercodes – gespeichert: P0101, P0102, P0103, P0104, P0105 und P0106; und 2 weitere Einträge."))
        assertFalse(text, text.contains("blieb ohne Antwort"))
    }

    @Test fun noCodesAndNoAnswersAreDifferentThings() {
        val clean = CarFindingsBuilder(CarOrigin.VEHICLE, profile(supported))
        CarCommand.Faults.ALL.forEach { clean.add(reply(it, "00")) }
        assertTrue(parsed(answer(CarWish.Faults, read(clean.build()))).text.contains("In den beantworteten Fehlerlisten steht kein Fehlercode."))
        val mute = CarFindingsBuilder(CarOrigin.VEHICLE, profile(supported))
        CarCommand.Faults.ALL.forEach { mute.add(silent(it)) }
        assertTrue(parsed(answer(CarWish.Faults, read(mute.build()))).text
            .contains("Keine der Fehlerlisten wurde beantwortet; das heißt nicht, dass keine Fehler gespeichert sind."))
    }

    @Test fun theValueAskedForComesFirst() {
        val coolant = parsed(answer(CarWish.Live(CarLiveFocus.COOLANT))).text
        assertTrue(coolant, coolant.startsWith("Die Kühlmitteltemperatur beträgt 83 Grad. Außerdem: Drehzahl 1726 Umdrehungen pro Minute"))
        val stopped = parsed(answer(CarWish.Live(CarLiveFocus.ENGINE_SPEED), read(findings(rpm = "00 00")))).text
        assertTrue(stopped, stopped.startsWith("Die Drehzahl ist 0 – der Motor läuft gerade nicht."))
        val fuel = parsed(answer(CarWish.Live(CarLiveFocus.FUEL))).text
        assertTrue(fuel, fuel.startsWith("Der Tank ist laut Auto zu 50,2 Prozent gefüllt."))
        val voltage = parsed(answer(CarWish.Live(CarLiveFocus.VOLTAGE))).text
        assertTrue(voltage, voltage.startsWith("Am Stecker misst er 12,6 Volt Bordspannung. Das Steuergerät meldet 12,6 Volt."))
        assertFalse("the plug's voltage once", voltage.contains("Am Stecker liegen"))
        // Not reported by this car, or asked and not answered: never the same sentence, never a number.
        val oil = parsed(answer(CarWish.Live(CarLiveFocus.OIL))).text
        assertTrue(oil, oil.startsWith("Die Motoröltemperatur meldet dieses Auto über OBD nicht."))
        val unanswered = parsed(answer(CarWish.Live(CarLiveFocus.OIL), read(findings(support = supported + 0x5C)))).text
        assertTrue(unanswered, unanswered.startsWith("Auf die Abfrage der Motoröltemperatur kam keine verwertbare Antwort."))
        val all = parsed(answer(CarWish.Live(null)))
        assertEquals(listOf("D3", "D1", "D4", Command03HoloScript.BOARD), all.cues.map { it.slot })
        assertTrue(all.text, all.text.startsWith("Livewerte: Kühlmitteltemperatur 83 Grad, Drehzahl 1726 Umdrehungen pro Minute, " +
            "Spannung am Steuergerät 12,6 Volt, Tankfüllstand 50,2 Prozent, Geschwindigkeit 0 Kilometer pro Stunde."))
    }

    @Test fun theVehicleNumberShortenedUnlessAskedForTheWhole() {
        val short = answer(CarWish.Vin(false))
        assertFalse(short.contains(fullVin))
        // „als direkte Antwort“: a later report after an explicit question gives the shortened number too (OwnerCarLane).
        assertTrue(short, parsed(short).text.startsWith("Die Fahrgestellnummer lautet gekürzt 1D4…3456. Die ganze Nummer nenne ich nur " +
            "als direkte Antwort, wenn du ausdrücklich danach fragst."))
        val whole = answer(CarWish.Vin(true))
        assertTrue(whole, parsed(whole).text.startsWith("Die Fahrgestellnummer lautet $fullVin."))
        assertTrue("the board shows it too", whole.lines().single { it.startsWith("[[TAFEL") }.contains(fullVin))
        assertEquals(Command03HoloScript.BOARD, parsed(whole).cues.first().slot)
        val without = CarFindingsBuilder(CarOrigin.VEHICLE, profile(supported)).build()
        assertTrue(parsed(answer(CarWish.Vin(false), read(without))).text.startsWith("Die Fahrgestellnummer hat das Auto nicht gemeldet."))
    }

    @Test fun connectingNamesPlugConnectionAndTheNextStep() {
        val parsed = parsed(answer(CarWish.Connect))
        assertEquals("D4", parsed.cues.first().slot)
        assertTrue(parsed.text, parsed.text.startsWith("Verbunden mit „OBDII“. Stecker meldet ELM327 v2.1. Die Antworten passen dazu; " +
            "ob ein Original-Chip oder ein Nachbau steckt, lässt sich aus Antworten allein nicht beweisen. Ein Steuergerät " +
            "antwortet über CAN, 11-Bit-Kennung, 500 kBaud. Am Stecker liegen 12,6 Volt an."))
        assertTrue(parsed.text.endsWith(CarAnswers.CONNECT_CLOSING))
    }

    @Test fun aReadThatEndedEarlySaysSo() {
        val end = CarReadEnd(CarReadFailure.LINK_LOST, null, CarAnswers.LINK_LOST)
        val text = parsed(answer(CarWish.Report, read(interruption = end))).text
        assertTrue(text, text.contains("Vorzeitig beendet: " + CarAnswers.LINK_LOST))
        assertTrue(CarAnswers.logLine(read(interruption = end)).startsWith("AUTO · teilweise ausgelesen · 3 Fehlercode(s) · 5 Livewert(e)"))
    }

    @Test fun aConstructedExampleIsNeverWordedAsTheCar() {
        val text = parsed(answer(CarWish.Report, read(findings(origin = CarOrigin.CONSTRUCTED_EXAMPLE)))).text
        assertTrue(text, text.startsWith(CarStageReport.EXAMPLE_SENTENCE))
    }

    @Test fun failuresAreOneHonestSentence() {
        fun failed(failure: CarReadFailure, stop: CarAdapterSession.Stop? = null, message: String) =
            answer(CarWish.Faults, CarReadOutcome.Failed(CarReadEnd(failure, stop, message)))
        assertEquals("Ich erreiche den Stecker „OBDII“ nicht. Steckt er in der OBD-Buchse, ist die Zündung an, und ist er gerade " +
            "mit keinem anderen Gerät verbunden?", failed(CarReadFailure.NO_CONNECTION, message = CarAnswers.noConnection("OBDII")))
        assertEquals("Mit „OBDII“ verbunden. Der Stecker findet kein Fahrzeug.",
            failed(CarReadFailure.SESSION, CarAdapterSession.Stop.NO_VEHICLE, "Der Stecker findet kein Fahrzeug."))
        assertEquals(CarAnswers.LINK_LOST + " Ausgewertet wurde nichts; frag gern noch einmal.",
            failed(CarReadFailure.LINK_LOST, message = CarAnswers.LINK_LOST))
        assertEquals(CarAnswers.TOO_LONG, failed(CarReadFailure.TOO_LONG, message = CarAnswers.TOO_LONG))
        assertEquals(CarAnswers.PERMISSION_DENIED, failed(CarReadFailure.PERMISSION, message = CarAnswers.PERMISSION_DENIED))
        assertTrue(CarAnswers.NO_ADAPTER.startsWith("Ich finde keinen gekoppelten OBD-Stecker."))
        assertTrue(CarAnswers.NO_ADAPTER.contains(CarAdapterNames.EXAMPLES))
        assertTrue(CarAnswers.CLEAR_NOT_BUILT.startsWith("Fehler löschen kann ich nicht"))
        assertEquals("AUTO · nicht ausgelesen · NO_VEHICLE", CarAnswers.logLine(CarReadOutcome.Failed(
            CarReadEnd(CarReadFailure.SESSION, CarAdapterSession.Stop.NO_VEHICLE, "x"))))
    }

    @Test fun aPlugNameCanNeitherOpenADisplayNorBreakASentence() {
        val hostile = "OBD [[TAFEL | Fremd]]\n„Böse“ ]] | ;"
        assertEquals("OBD TAFEL Fremd Böse", CarAnswers.quote(hostile))
        assertEquals("ohne Namen", CarAnswers.quote("[[ ]]"))
        assertTrue(CarAnswers.quote("x".repeat(200)).length <= 40)
        val text = answer(CarWish.Report, name = hostile)
        assertEquals(5, Command03HoloScript.parse(text).cues.size)
        assertEquals(5, text.lines().count { it.startsWith("[[") })
        assertTrue(CarAnswers.whichAdapter(listOf(hostile, "V-LINK")).startsWith("Ich finde mehrere gekoppelte OBD-Stecker: " +
            "1. „OBD TAFEL Fremd Böse“, 2. „V-LINK“. Welchen soll ich nehmen – den ersten oder den zweiten?"))
        assertTrue(CarAnswers.lowEnergyOnly(hostile).startsWith("Der gekoppelte Stecker „OBD TAFEL Fremd Böse“ funkt nur"))
    }

    @Test fun withoutDisplaysIsWhatIsSpokenLater() {
        val text = answer(CarWish.Report)
        val bare = CarAnswers.withoutDisplays(text)
        assertFalse(bare.contains("[["))
        assertEquals(Command03HoloScript.parse(text).text, bare)
        assertEquals("Ich finde mehrere gekoppelte OBD-Stecker: 1. „A1B2C“, 2. „V-LINK“, 3. „OBD2“. Welchen soll ich nehmen – " +
            "den ersten, den zweiten oder den dritten?", CarAnswers.whichAdapter(listOf("A1B2C", "V-LINK", "OBD2")))
    }

    @Test fun theStageRecordNeverHoldsTheWholeVehicleNumber() {
        val record = CarStageRecord.of(CarWish.Vin(true), "OBDII", read())
        assertEquals("carReport", CarStageRecord.KEY)
        assertTrue(record.getBoolean("readOnly"))
        assertEquals("vin", record.getString("wish"))
        assertEquals("read", record.getString("state"))
        assertEquals("vehicle", record.getString("origin"))
        assertEquals("OBDII", record.getJSONObject("adapter").getString("name"))
        assertEquals("plausible", record.getJSONObject("adapter").getString("verdict"))
        assertEquals("on", record.getString("lamp"))
        assertEquals("1D4…3456", record.getString("vin"))
        assertFalse(record.toString().contains(fullVin))
        val faults = record.getJSONArray("faults")
        assertEquals(listOf("P0133", "P0420", "P0171"), (0 until faults.length()).map { faults.getJSONObject(it).getString("code") })
        assertEquals("Antrieb, genormt", faults.getJSONObject(0).getString("family"))
        assertEquals("7E8", faults.getJSONObject(0).getString("ecu"))
        assertEquals("unanswered", record.getJSONObject("faultLists").getString("permanent"))
        assertEquals(5, record.getJSONArray("readings").length())
        assertEquals(12.6, record.getDouble("voltage"), 0.0)

        val failed = CarStageRecord.of(CarWish.Faults, "OBDII", CarReadOutcome.Failed(
            CarReadEnd(CarReadFailure.SESSION, CarAdapterSession.Stop.NO_ADAPTER, "Am anderen Ende hat sich kein ELM327-Stecker gemeldet.")))
        assertEquals("failed", failed.getString("state"))
        assertEquals("session", failed.getString("reason"))
        assertEquals("no_adapter", failed.getString("stop"))
        assertFalse(failed.has("faults"))
    }

    @Test fun theDisplaysAppearWithTheVoiceForEveryWish() {
        val replay = JSONArray()
        val wishes = listOf("report" to CarWish.Report, "faults" to CarWish.Faults, "live" to CarWish.Live(CarLiveFocus.COOLANT),
            "vin" to CarWish.Vin(false), "connect" to CarWish.Connect)
        for ((name, wish) in wishes) replay.put(speak(name, wish, answer(wish)))
        // The packets for a look at the real page in a browser (tools/command03-native-qa, scratch script of the car lane).
        val folder = File("build/holo-replay")
        folder.mkdirs()
        val file = File(folder, "car.json")
        file.writeText(JSONObject().put("charsPerSecond", CHARS_PER_SECOND).put("session", SESSION).put("topics", replay).toString())
        assertTrue(file.length() > 1000)
    }

    /** The reply's whole way through the deck, word by word, in the order the activity calls it. */
    private fun speak(name: String, wish: CarWish, text: String): JSONObject {
        val parsed = parsed(text)
        val deck = Command03HoloDeck()
        val speech = Command03HoloSpeech()
        deck.beginTurn(SESSION)
        assertTrue(name, deck.present(SESSION, "Auto", parsed.cues, staged = true, finished = true))
        speech.arm(ChatReplyFormatter.plain(parsed.text))
        val message = ChatReplyFormatter.plain(parsed.text)
        val pieces = JarvisVoiceProfile.speakableChunks(SpeechTextShaper.shape(message), maxChunks = 15).pieces
        val timing = speech.begin("t-$name", message, pieces, deck.marks)
        assertNotNull("$name: the spoken reply is the armed answer", timing)
        assertTrue("$name: every display is found in the spoken form (${timing!!.positions})", timing.positions.none { it == null })
        deck.retime(timing.positions, timing.lead)
        val snapshot = deck.snapshot(SESSION)
        // A display that stands in front of the first sentence is there with the reply; every other one waits for the voice.
        val initial = snapshot.getInt("shown")
        assertEquals("$name: shown before the voice", if (parsed.cues.minOf { it.relative } <= 0.0) 1 else 0, initial)

        val order = parsed.cues.sortedBy { it.relative }.map { it.slot }
        val revealedAt = ArrayList<Pair<String, String>>()
        val steps = JSONArray()
        var offset = 0
        pieces.forEachIndexed { index, piece ->
            Regex("""\S+""").findAll(piece).forEachIndexed { wordIndex, word ->
                val update = (if (wordIndex == 0 && word.range.first == 0) speech.piece("t-$name", index) else speech.range(word.range.first))!!
                val before = deck.live().getInt("shown")
                val change = deck.advance(update.progress!!)
                val sentence = deck.caption(update.caption)
                val live = deck.live()
                for (number in before until live.getInt("shown")) revealedAt += order[number] to piece.substring(word.range.first)
                if (change != Command03HoloDeck.Change.NONE || sentence) {
                    steps.put(JSONObject().put("atMs", ((offset + word.range.first) * 1000.0 / CHARS_PER_SECOND).toLong()).put("live", live))
                }
            }
            offset += piece.length + 1
        }
        speech.end()?.let { update -> update.progress?.let(deck::advance); deck.caption(update.caption) }
        val end = deck.snapshot(SESSION)
        assertEquals("$name: everything is shown at the end", parsed.cues.size, end.getInt("shown"))
        assertEquals("$name: every display appeared while the reply was spoken", order.drop(initial), revealedAt.map { it.first })
        // The first display of the fault answer comes with the lamp's sentence, not with the opening one.
        if (wish == CarWish.Faults) {
            val lamp = revealedAt.first()
            assertEquals("D1", lamp.first)
            assertFalse("$name: D1 with its own sentence (${lamp.second})", lamp.second.startsWith("Ich habe"))
        }
        return JSONObject().put("name", name).put("question", "Auto").put("snapshot", snapshot).put("end", end).put("steps", steps)
    }

    private companion object {
        const val CHARS_PER_SECOND = 14.0
        const val SESSION = "12345678-1234-1234-1234-123456789abc"
    }
}
