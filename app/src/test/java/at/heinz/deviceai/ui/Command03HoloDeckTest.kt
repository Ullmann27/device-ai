package at.heinz.deviceai.ui

import at.heinz.deviceai.ui.Command03HoloDeck.Change
import at.heinz.deviceai.ui.Command03HoloScript.Cue
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Holo-Deck: display directives of an answer, the room's state for the snapshot and the voice's place in the
 * answer. The room shows what the answer itself says – a directive that cannot be read shows nothing.
 */
class Command03HoloDeckTest {
    private fun objects(list: JSONArray): List<JSONObject> = List(list.length(), list::getJSONObject)
    private fun wire(cue: Cue) = JSONObject(cue.wire)

    private val coffee = "Koffein wirkt je nach Getränk sehr unterschiedlich.\n" +
        "[[D1 balken | Koffein pro Tasse | Espresso=63; Filterkaffee=95; Energy-Drink=80 | mg]]\n" +
        "Ein Filterkaffee hat also deutlich mehr als ein Espresso.\n" +
        "[[D2 zahl | Halbwertszeit | 5 h | im Mittel bei Erwachsenen]]\n" +
        "Nach etwa fünf Stunden ist die Hälfte abgebaut."

    @Test fun anAnswerWithoutDirectivesStaysExactlyAsItIs() {
        val text = "Nur Text. In Python: [[1, 2], [3, 4]] bleibt stehen, [[D5 balken | x | a=1]] auch."
        val parsed = Command03HoloScript.parse(text)
        assertEquals(text, parsed.text)
        assertTrue(parsed.cues.isEmpty())
        assertEquals(text, Command03HoloScript.strip(text))
    }

    @Test fun directivesLeaveTheTextAndKeepTheirPlace() {
        val parsed = Command03HoloScript.parse(coffee)
        assertEquals("Koffein wirkt je nach Getränk sehr unterschiedlich.\n" +
            "Ein Filterkaffee hat also deutlich mehr als ein Espresso.\n" +
            "Nach etwa fünf Stunden ist die Hälfte abgebaut.", parsed.text)
        assertFalse(parsed.text.contains("[["))
        assertEquals(listOf("D1", "D2"), parsed.cues.map { it.slot })
        val first = parsed.text.indexOf("Ein Filterkaffee").toDouble() / parsed.text.length
        val second = parsed.text.indexOf("Nach etwa").toDouble() / parsed.text.length
        assertEquals(first, parsed.cues[0].relative, 0.001)
        assertEquals(second, parsed.cues[1].relative, 0.001)
        val bars = wire(parsed.cues[0])
        assertEquals("bars", bars.getString("kind"))
        assertEquals("Koffein pro Tasse", bars.getString("title"))
        assertEquals("mg", bars.getString("unit"))
        val rows = objects(bars.getJSONArray("rows"))
        assertEquals(listOf("Espresso", "Filterkaffee", "Energy-Drink"), rows.map { it.getString("label") })
        assertEquals(listOf(63.0, 95.0, 80.0), rows.map { it.getDouble("value") })
        val stat = wire(parsed.cues[1])
        assertEquals("stat", stat.getString("kind"))
        assertEquals("5 h", stat.getString("value"))
        assertEquals("im Mittel bei Erwachsenen", stat.getString("label"))
    }

    @Test fun aDirectiveInsideASentenceLeavesOneSpace() {
        val parsed = Command03HoloScript.parse("Links siehst du es. [[D3 vergleich | Wirkung | Kaffee=95; Tee=47 | mg]] Tee hat die Hälfte.")
        assertEquals("Links siehst du es. Tee hat die Hälfte.", parsed.text)
        val compare = wire(parsed.cues.single())
        assertEquals("Kaffee", compare.getJSONObject("left").getString("label"))
        assertEquals(47.0, compare.getJSONObject("right").getDouble("value"), 0.0)
    }

    @Test fun everyKindIsReadInItsExactShape() {
        fun one(directive: String) = wire(Command03HoloScript.parse("Text davor.\n$directive\nText danach.").cues.single())
        val line = one("[[D1 verlauf | Spiegel | 2019=100; 2020=71; 2021=50 | %]]")
        assertEquals("line", line.getString("kind"))
        assertEquals(3, line.getJSONArray("series").getJSONObject(0).getJSONArray("points").length())
        assertEquals("2019", line.getString("from")); assertEquals("2021", line.getString("to"))
        val ring = one("[[D2 ring | Tagesgrenze | 285 / 400 | mg erreicht]]")
        assertEquals(285.0, ring.getDouble("value"), 0.0); assertEquals(400.0, ring.getDouble("max"), 0.0)
        assertEquals(100.0, one("[[D2 ring | Anteil | 62 | Prozent]]").getDouble("max"), 0.0)
        val text = one("[[D4 liste | Merke | erster Punkt; zweiter Punkt; ]]")
        assertEquals("text", text.getString("kind")); assertEquals(2, text.getJSONArray("lines").length())
        val steps = objects(one("[[D3 schritte | Ablauf | Wasser kochen; Kaffee mahlen]]").getJSONArray("items"))
        assertEquals(listOf("DONE", "DONE"), steps.map { it.getString("state") })
        val timeline = objects(one("[[D3 zeitachse | Tag | 08:00=erste Tasse; 14:00=letzte Tasse]]").getJSONArray("items"))
        assertEquals("08:00", timeline[0].getString("when")); assertEquals("letzte Tasse", timeline[1].getString("label"))
        val table = one("[[D4 tabelle | Sorten | Sorte, Koffein; Arabica, 1,2 %; Robusta, 2,2 %]]")
        assertEquals("table", table.getString("kind"))
        assertEquals(listOf("Sorte", "Koffein"), List(2) { table.getJSONArray("columns").getString(it) })
        assertEquals("1,2 %", table.getJSONArray("rows").getJSONArray(0).getString(1))
    }

    @Test fun theBoardTakesPointsFormulasAndHeads() {
        val parsed = Command03HoloScript.parse("Herleitung.\n[[TAFEL | Halbwertszeit | #Ansatz; N = N0 · 0,5^(t/T); =N(5 h) = 50 %]]")
        val cue = parsed.cues.single()
        assertEquals(Command03HoloScript.BOARD, cue.slot)
        val lines = objects(wire(cue).getJSONArray("lines"))
        assertEquals(listOf("head", "point", "formula"), lines.map { it.getString("kind") })
        assertEquals("Ansatz", lines[0].getString("text"))
        assertEquals("N(5 h) = 50 %", lines[2].getString("text"))
    }

    @Test fun anUnreadableDirectiveIsTakenOutAndShowsNothing() {
        val parsed = Command03HoloScript.parse("Davor.\n[[D1 hologramm | Titel | x=1]]\n[[D2 balken | Ohne Zahlen | a=viel; b=wenig | mg]]\n" +
            "[[D3 balken]]\n[[TAFEL sonst | Titel | Zeile]]\nDanach.")
        assertEquals("Davor.\nDanach.", parsed.text)
        assertTrue("No value is guessed", parsed.cues.isEmpty())
    }

    @Test fun germanFiguresAreReadAsNumbers() {
        assertEquals(1234.5, Command03HoloScript.number("1.234,5 €")!!, 0.0)
        assertEquals(1.5, Command03HoloScript.number("1,5")!!, 0.0)
        assertEquals(1.5, Command03HoloScript.number("1.5 l")!!, 0.0)
        assertEquals(12000.0, Command03HoloScript.number("12.000 Schritte")!!, 0.0)
        assertEquals(-3.0, Command03HoloScript.number("−3 °C")!!, 0.0)
        assertNull(Command03HoloScript.number("viel"))
    }

    @Test fun atMostEightDirectivesBecomeCuesAndAllOfThemLeaveTheText() {
        val text = (1..12).joinToString("\n") { "Satz $it.\n[[D${it % 4 + 1} zahl | Wert $it | $it | Stück]]" }
        val parsed = Command03HoloScript.parse(text)
        assertEquals(Command03HoloScript.MAX_DIRECTIVES, parsed.cues.size)
        assertFalse(parsed.text.contains("[["))
    }

    @Test fun aRunningDraftNeverShowsAStartedDirective() {
        assertEquals("Koffein wirkt.", Command03HoloScript.strip("Koffein wirkt.\n[[D1 balken | Koffein pro Ta"))
        assertEquals("Koffein wirkt.", Command03HoloScript.strip("Koffein wirkt.\n[[TAF"))
        assertEquals("Koffein wirkt.", Command03HoloScript.strip("Koffein wirkt.\n[[GRO"))
        assertEquals("Koffein wirkt.", Command03HoloScript.strip("Koffein wirkt.\n[[GROSS verlauf | Spie"))
        assertEquals("Koffein wirkt.", Command03HoloScript.strip("Koffein wirkt.\n[["))
        assertEquals("Koffein wirkt.", Command03HoloScript.strip("Koffein wirkt. ["))
        assertEquals("Liste: [[1, 2", Command03HoloScript.strip("Liste: [[1, 2"))
        assertEquals("Fertig.\nWeiter", Command03HoloScript.strip("Fertig.\n[[D2 zahl | Wert | 5 h | kurz]]\nWeiter"))
    }

    @Test fun theStructureOfAPlainAnswerBecomesCues() {
        val answer = "So gehst du vor:\n1. Wasser kochen\n2. **Kaffee** mahlen\n3. Aufgießen\n\n" +
            "Koffein je Getränk:\n- Espresso: 63 mg\n- Filterkaffee: ca. 95 mg pro Tasse\n- Energy-Drink: 80 mg\n"
        val cues = Command03HoloScript.auto(answer)
        assertEquals(listOf(Command03HoloScript.BOARD, "D1"), cues.map { it.slot })
        val board = wire(cues[0])
        assertEquals("So gehst du vor", board.getString("title"))
        assertEquals(listOf("Wasser kochen", "Kaffee mahlen", "Aufgießen"),
            objects(board.getJSONArray("lines")).map { it.getString("text") })
        val bars = wire(cues[1])
        assertEquals("Koffein je Getränk", bars.getString("title"))
        assertEquals("mg", bars.getString("unit"))
        assertEquals(listOf(63.0, 95.0, 80.0), objects(bars.getJSONArray("rows")).map { it.getDouble("value") })
        assertTrue(cues[0].relative < cues[1].relative)
    }

    @Test fun aListWithoutCommonFiguresBecomesTextAndProseBecomesNothing() {
        val list = Command03HoloScript.auto("Das spricht dafür:\n- schnell erledigt\n- 08:00: Termin beim Arzt\n- kostet 3 Euro und 2 Stunden\n")
        assertEquals("D2", list.single().slot)
        assertEquals("text", wire(list.single()).getString("kind"))
        assertTrue(Command03HoloScript.auto("Das ist ein ganz normaler Absatz ohne Liste, ohne Tabelle und ohne Aufzählung von Werten.").isEmpty())
        assertTrue(Command03HoloScript.auto("Kurz.").isEmpty())
    }

    @Test fun aMarkdownTableBecomesATableDisplay() {
        val cue = Command03HoloScript.auto("Vergleich der Tarife:\n| Tarif | Preis |\n|---|---|\n| Basis | 9,90 € |\n| Plus | 14,90 € |\n").single()
        assertEquals("D3", cue.slot)
        val table = wire(cue)
        assertEquals("Vergleich der Tarife", table.getString("title"))
        assertEquals(2, table.getJSONArray("rows").length())
        assertEquals("14,90 €", table.getJSONArray("rows").getJSONArray(1).getString(1))
    }

    @Test fun theRoomIsOpenAndEmptyUntilAnAnswerBringsDisplays() {
        val deck = Command03HoloDeck()
        val empty = deck.snapshot("s1")
        assertTrue(empty.getBoolean("open"))
        assertEquals("talk", empty.getString("mode"))
        assertEquals(0, empty.getJSONArray("displays").length())
        assertTrue(empty.isNull("board")); assertTrue(empty.isNull("focus")); assertTrue(empty.isNull("screen"))
        assertEquals(setOf("revision", "open", "mode", "title", "focus", "caption", "displays", "board", "big", "screen",
            "shown", "queue"), empty.keys().asSequence().toSet())
        assertTrue(empty.isNull("big")); assertEquals(0, empty.getInt("shown")); assertEquals(0, empty.getJSONArray("queue").length())
        assertTrue(deck.setOpen(false)); assertFalse(deck.setOpen(false))
        assertFalse(deck.snapshot("s1").getBoolean("open"))
    }

    @Test fun withoutAVoiceEverythingIsShownAtOnce() {
        val deck = Command03HoloDeck()
        val cues = Command03HoloScript.parse(coffee).cues
        val before = deck.revision
        assertTrue(deck.present("s1", "Wie viel Koffein ist in Kaffee?", cues, staged = false))
        assertFalse("The same hand-over changes nothing", deck.present("s1", "Wie viel Koffein ist in Kaffee?", cues, staged = false))
        assertTrue(deck.revision > before)
        val shown = deck.snapshot("s1")
        val displays = objects(shown.getJSONArray("displays"))
        assertEquals(listOf("D1", "D2"), displays.map { it.getString("slot") })
        assertTrue(displays.all { it.getBoolean("live") })
        assertEquals(listOf("cyan", "violet"), displays.map { it.getString("tone") })
        assertEquals("D2", shown.getString("focus"))
        assertEquals("Wie viel Koffein ist in Kaffee?", shown.getString("title"))
        assertEquals("Another conversation sees no displays", 0, deck.snapshot("s2").getJSONArray("displays").length())
        assertEquals("", deck.snapshot("s2").getString("title"))
    }

    @Test fun displaysAppearWhenTheVoiceReachesThem() {
        val deck = Command03HoloDeck()
        val cues = Command03HoloScript.parse(coffee).cues
        deck.present("s1", "Koffein", cues, staged = true)
        val waiting = deck.snapshot("s1")
        assertEquals(0, waiting.getJSONArray("displays").length())
        assertEquals("The answer's snapshot already carries what waits for the voice, in its order",
            listOf("D1", "D2"), objects(waiting.getJSONArray("queue")).map { it.getString("slot") })
        assertEquals(0, waiting.getInt("shown"))
        assertEquals(Change.NONE, deck.advance(0.1))
        val first = deck.revision
        assertEquals(Change.SHOWN, deck.advance(cues[0].relative))
        assertEquals("A display the voice reached needs no new snapshot: the light cue releases it", first, deck.revision)
        assertEquals(1, deck.live().getInt("shown"))
        val one = deck.snapshot("s1")
        assertEquals(listOf("D1"), objects(one.getJSONArray("displays")).map { it.getString("slot") })
        assertEquals(listOf("D2"), objects(one.getJSONArray("queue")).map { it.getString("slot") })
        assertEquals(1, one.getInt("shown"))
        assertEquals("D1", one.getString("focus"))
        assertEquals(Change.NONE, deck.advance(cues[0].relative + 0.05))
        assertEquals(Change.SHOWN, deck.advance(0.99))
        assertEquals("D2", deck.snapshot("s1").getString("focus"))
        assertEquals(2, deck.live().getInt("shown"))
        assertEquals(0, deck.snapshot("s1").getJSONArray("queue").length())
        assertFalse("Everything is visible already", deck.revealAll())
    }

    @Test fun whatWasShownStaysShownWhenTheVoiceIsReportedFurtherBack() {
        val deck = Command03HoloDeck()
        val cues = Command03HoloScript.parse(coffee).cues
        deck.present("s1", "Koffein", cues, staged = true)
        assertEquals(Change.SHOWN, deck.advance(1.0))
        assertEquals(2, deck.live().getInt("shown"))
        // A resumed or repeated piece reports an earlier place: the beam may move back, the displays stay.
        assertEquals(Change.FOCUS, deck.advance(cues[0].relative))
        assertEquals(2, deck.live().getInt("shown"))
        assertEquals(2, deck.snapshot("s1").getJSONArray("displays").length())
    }

    @Test fun theBoardWaitsInTheQueueInItsOwnShape() {
        val deck = Command03HoloDeck()
        val cues = Command03HoloScript.parse("Erst der Überblick über alles.\n[[TAFEL | Merke | Zeile eins; =a + b]]\n" +
            "Dann die Einzelheiten dazu.\n[[D4 liste | Punkte | eins; zwei]]\nEnde.").cues
        deck.present("s1", "", cues, staged = true)
        val queue = objects(deck.snapshot("s1").getJSONArray("queue"))
        assertEquals(listOf("TAFEL", "D4"), queue.map { it.getString("slot") })
        assertEquals("Merke", queue[0].getJSONObject("board").getString("title"))
        assertEquals("formula", queue[0].getJSONObject("board").getJSONArray("lines").getJSONObject(1).getString("kind"))
        assertEquals("text", queue[1].getString("kind")); assertEquals("green", queue[1].getString("tone"))
    }

    @Test fun theLargeScreenStandsInPlaceOfTheUpperDisplaysUntilOneOfThemReturns() {
        val parsed = Command03HoloScript.parse("Zuerst das große Bild vom Verlauf.\n" +
            "[[GROSS verlauf | Blutspiegel | 0; 62; 100; 79; 55 | %]]\nDaneben bleibt die Kennzahl stehen.\n" +
            "[[D3 zahl | Halbwertszeit | 5 h | im Mittel]]\nJetzt wieder die vier Displays im Vergleich.\n" +
            "[[D1 balken | Tassen | Espresso=63; Filter=95 | mg]]\nDas war es.")
        assertEquals(listOf("GROSS", "D3", "D1"), parsed.cues.map { it.slot })
        assertFalse(parsed.text.contains("[["))
        val deck = Command03HoloDeck()
        deck.present("s1", "Koffein", parsed.cues, staged = true)
        assertEquals("talk", deck.snapshot("s1").getString("mode"))
        assertEquals(Change.SHOWN, deck.advance(parsed.cues[0].relative))
        val big = deck.snapshot("s1")
        assertEquals("big", big.getString("mode"))
        assertEquals("GROSS", big.getJSONObject("big").getString("slot"))
        assertEquals("line", big.getJSONObject("big").getString("kind"))
        assertEquals("GROSS", big.getString("focus"))
        assertEquals(Change.SHOWN, deck.advance(parsed.cues[1].relative))
        assertEquals("A lower display does not close the large screen", "big", deck.snapshot("s1").getString("mode"))
        assertEquals("D3", deck.snapshot("s1").getString("focus"))
        assertEquals(Change.SHOWN, deck.advance(parsed.cues[2].relative))
        val back = deck.snapshot("s1")
        assertEquals("talk", back.getString("mode")); assertTrue(back.isNull("big"))
        assertEquals(listOf("D1", "D3"), objects(back.getJSONArray("displays")).map { it.getString("slot") })
        // A video outranks the large screen.
        deck.present("s1", "Koffein", parsed.cues.take(1), staged = false)
        deck.video(Command03HoloDeck.Video("Film", state = "PLAYING"))
        assertEquals("cinema", deck.snapshot("s1").getString("mode"))
    }

    @Test fun aCueRemembersTheWordsThatFollowIt() {
        val cues = Command03HoloScript.parse(coffee).cues
        assertTrue(cues[0].anchor.startsWith("Ein Filterkaffee hat also deutlich mehr"))
        assertTrue(cues[1].anchor.startsWith("Nach etwa fünf Stunden"))
        assertTrue(cues.all { it.anchor.length <= Command03HoloScript.ANCHOR })
        val list = Command03HoloScript.auto("Das ist die Reihenfolge, in der du vorgehst:\n1. Wasser aufkochen lassen\n2. Kaffee mahlen\n3. Aufgießen")
        assertTrue(list.single().anchor.startsWith("1. Wasser aufkochen"))
    }

    @Test fun theVoiceFindsEachCueInTheSpokenFormOfTheAnswer() {
        // Written: figures and an abbreviation. Spoken: written out – the same place is a different share of the text.
        val written = "Koffein wirkt je nach Getränk sehr unterschiedlich stark auf den Körper.\n" +
            "[[D1 balken | Koffein | Espresso=63; Filter=95 | mg]]\n" +
            "95 mg stecken in einer Tasse Filterkaffee, 63 mg in einem Espresso.\n" +
            "[[D2 zahl | Halbwertszeit | 5 h | im Mittel]]\n" +
            "Die Halbwertszeit liegt bei rund 5 Stunden."
        val parsed = Command03HoloScript.parse(written)
        val spoken = listOf("Koffein wirkt je nach Getränk sehr unterschiedlich stark auf den Körper. " +
            "Fünfundneunzig Milligramm stecken in einer Tasse Filterkaffee, dreiundsechzig Milligramm in einem Espresso.",
            "Die Halbwertszeit liegt bei rund fünf Stunden.")
        val deck = Command03HoloDeck()
        deck.present("s1", "Koffein", parsed.cues, staged = true)
        val speech = Command03HoloSpeech()
        speech.arm(parsed.text)
        val timing = speech.begin("t1", parsed.text, spoken, deck.marks)!!
        assertEquals(2, timing.positions.size)
        val total = (spoken.sumOf { it.length + 1 }).toDouble()
        // „stecken“ is the first long word after the first cue; its sentence starts at „Fünfundneunzig“.
        assertEquals(spoken[0].indexOf("Fünfundneunzig") / total, timing.positions[0]!!, 0.0001)
        assertEquals((spoken[0].length + 1) / total, timing.positions[1]!!, 0.0001)
        assertEquals("With real places the lead is seven characters – the time a display needs to switch on",
            7.0 / total, timing.lead, 0.0001)
        deck.retime(timing.positions, timing.lead)
        // Word by word, as the speech output reports it.
        speech.piece("t1", 0)
        var shownAt = -1
        Regex("""\S+""").findAll(spoken[0]).forEach { word ->
            val update = speech.range(word.range.first)!!
            if (deck.advance(update.progress!!) == Change.SHOWN && shownAt < 0) shownAt = word.range.first
        }
        val sentence = spoken[0].indexOf("Fünfundneunzig")
        assertTrue("D1 appears with the last short word before its sentence or with its first word, not later (was $shownAt)",
            shownAt in (sentence - 8)..sentence)
        assertEquals(1, deck.live().getInt("shown"))
        assertEquals(Change.SHOWN, deck.advance(speech.piece("t1", 1)!!.progress!!))
        assertEquals(2, deck.live().getInt("shown"))
    }

    @Test fun aCueWhoseWordsAreNotSpokenKeepsItsWrittenPlaceBetweenItsNeighbours() {
        val deck = Command03HoloDeck()
        val cues = listOf(Cue("D1", 0.2, """{"kind":"stat","title":"A","value":"1"}""", "Erstens kommt"),
            Cue("D2", 0.5, """{"kind":"stat","title":"B","value":"2"}""", "Xyzzyqq gibt es nicht"),
            Cue("D3", 0.8, """{"kind":"stat","title":"C","value":"3"}""", "Drittens folgt"))
        deck.present("s1", "", cues, staged = true)
        deck.retime(listOf(0.6, null, 0.7), 0.001)
        assertEquals(listOf(0.6, 0.6, 0.7), deck.marks.map { it.relative })
        deck.retime(listOf(0.1), 0.001)
        assertEquals("A list of another length changes nothing", listOf(0.6, 0.6, 0.7), deck.marks.map { it.relative })
        assertEquals(Change.NONE, deck.advance(0.55))
        assertEquals(Change.SHOWN, deck.advance(0.6))
        assertEquals(2, deck.live().getInt("shown"))
    }

    @Test fun aStoppedVoiceRevealsTheRest() {
        val deck = Command03HoloDeck()
        deck.present("s1", "Koffein", Command03HoloScript.parse(coffee).cues, staged = true)
        assertTrue(deck.revealAll())
        assertEquals(2, deck.snapshot("s1").getJSONArray("displays").length())
        assertFalse(deck.revealAll())
    }

    @Test fun whenAllIsVisibleTheVoiceOnlyMovesTheBeam() {
        val deck = Command03HoloDeck()
        val cues = Command03HoloScript.parse(coffee).cues
        deck.present("s1", "Koffein", cues, staged = false)
        val revision = deck.revision
        assertEquals(Change.FOCUS, deck.advance(cues[0].relative))
        assertEquals("No new snapshot for a moved beam", revision, deck.revision)
        assertEquals("D1", deck.live().getString("focus"))
        assertEquals(Change.FOCUS, deck.advance(1.0))
        assertEquals("D2", deck.live().getString("focus"))
    }

    @Test fun theNewestCueOfASlotReplacesTheOlderOneAndTheBoardIsSeparate() {
        val deck = Command03HoloDeck()
        val cues = Command03HoloScript.parse("Erst.\n[[D1 zahl | Alt | 1 | eins]]\nDann.\n[[D1 zahl | Neu | 2 | zwei]]\n" +
            "Zum Schluss.\n[[TAFEL | Merke | Zeile eins; Zeile zwei]]\nEnde der Antwort hier.").cues
        deck.present("s1", "", cues, staged = true)
        deck.advance(cues[0].relative)
        assertEquals("Alt", deck.snapshot("s1").getJSONArray("displays").getJSONObject(0).getString("title"))
        deck.advance(cues[1].relative)
        val displays = deck.snapshot("s1").getJSONArray("displays")
        assertEquals(1, displays.length()); assertEquals("Neu", displays.getJSONObject(0).getString("title"))
        assertTrue(deck.snapshot("s1").isNull("board"))
        deck.advance(1.0)
        assertEquals("Merke", deck.snapshot("s1").getJSONObject("board").getString("title"))
        assertEquals("The board is no display to point at", "D1", deck.snapshot("s1").getString("focus"))
    }

    @Test fun aNewRequestClearsWhatTheLastAnswerShowed() {
        val deck = Command03HoloDeck()
        deck.present("s1", "Koffein", Command03HoloScript.parse(coffee).cues, staged = false)
        deck.caption("Ein Satz.")
        assertTrue(deck.beginTurn("s1"))
        val shown = deck.snapshot("s1")
        assertEquals(0, shown.getJSONArray("displays").length())
        assertEquals("", shown.getString("title")); assertEquals("", shown.getString("caption"))
        assertFalse(deck.beginTurn("s1"))
    }

    @Test fun theCaptionTravelsWithoutANewRevisionAndIsBounded() {
        val deck = Command03HoloDeck()
        val revision = deck.revision
        assertTrue(deck.caption("Satz eins."))
        assertFalse(deck.caption("Satz eins."))
        assertEquals(revision, deck.revision)
        assertEquals("Satz eins.", deck.live().getString("caption"))
        assertEquals(revision, deck.live().getLong("revision"))
        deck.caption("x".repeat(600) + "\u0007")
        assertEquals(Command03HoloDeck.MAX_CAPTION, deck.live().getString("caption").length)
    }

    @Test fun aVideoTurnsTheRoomIntoTheCinemaAndBack() {
        val deck = Command03HoloDeck()
        assertTrue(deck.video(Command03HoloDeck.Video("Neues Video", "Kanal", "PLAYING")))
        val cinema = deck.snapshot("s1")
        assertEquals("cinema", cinema.getString("mode"))
        assertEquals("PLAYING", cinema.getJSONObject("screen").getString("state"))
        assertEquals("Neues Video · Kanal", cinema.getJSONObject("screen").getString("note"))
        assertTrue("An unknown state is no video: the screen closes", deck.video(Command03HoloDeck.Video("x", state = "SPINNING")))
        assertEquals("talk", deck.snapshot("s1").getString("mode"))
        assertFalse(deck.video(null))
    }

    @Test fun theVoiceReportsSentencesAndHowFarTheAnswerIs() {
        val speech = Command03HoloSpeech()
        val answer = "Koffein wirkt unterschiedlich stark. Ein Filterkaffee hat mehr als ein Espresso."
        val pieces = listOf("Koffein wirkt unterschiedlich stark. Ein Filterkaffee hat mehr als ein Espresso.")
        speech.arm(answer)
        assertFalse(speech.active)
        speech.begin("t1", answer, pieces)
        assertTrue(speech.boundToAnswer)
        assertNull("Another turn's piece is ignored", speech.piece("t0", 0))
        val start = speech.piece("t1", 0)!!
        assertEquals("Koffein wirkt unterschiedlich stark.", start.caption)
        assertTrue(start.captionChanged)
        assertEquals(0.0, start.progress!!, 0.0001)
        val same = speech.range(10)!!
        assertFalse(same.captionChanged)
        val second = speech.range(pieces[0].indexOf("Ein Filterkaffee") + 2)!!
        assertEquals("Ein Filterkaffee hat mehr als ein Espresso.", second.caption)
        assertTrue(second.captionChanged)
        assertTrue(second.progress!! > 0.4 && second.progress!! < 0.6)
        val end = speech.end()!!
        assertEquals(1.0, end.progress!!, 0.0); assertEquals("", end.caption); assertTrue(end.captionChanged)
        assertNull(speech.end())
        assertNull(speech.range(3))
    }

    @Test fun aGreetingInFrontOfTheAnswerDoesNotCountAsAnswer() {
        val speech = Command03HoloSpeech()
        val answer = "Das ist die eigentliche Antwort mit einem Display."
        speech.arm(answer)
        val message = "Da bin ich wieder. $answer"
        speech.begin("t1", message, listOf(message))
        assertEquals(0.0, speech.piece("t1", 0)!!.progress!!, 0.0)
        assertEquals(0.0, speech.range(5)!!.progress!!, 0.0)
        assertTrue(speech.range(message.length - 5)!!.progress!! > 0.8)
    }

    @Test fun anotherSpokenLineOnlyGetsACaption() {
        val speech = Command03HoloSpeech()
        speech.arm("Die Modellantwort.")
        speech.begin("t1", "Etwas ganz anderes wird gesprochen.", listOf("Etwas ganz anderes wird gesprochen."))
        assertFalse(speech.boundToAnswer)
        val update = speech.piece("t1", 0)!!
        assertNull(update.progress)
        assertEquals("Etwas ganz anderes wird gesprochen.", update.caption)
        assertNull("A stopped caption-only reply reveals nothing", speech.end()!!.progress)
        speech.begin("t2", "Die Modellantwort.", listOf("Die Modellantwort."))
        assertFalse("The armed answer was used up by the reply before", speech.boundToAnswer)
    }

    @Test fun theInstructionNamesEveryKindTheReaderUnderstands() {
        val text = Command03HoloScript.INSTRUCTION
        val directives = Regex("""\[\[[^\n]+]]""").findAll(text).map { it.value }.toList()
        assertEquals(11, directives.size)
        // Each example line of the instruction is itself a readable directive of the kind it names.
        val kinds = directives.mapNotNull { example ->
            val concrete = example.replace("Zahl", "7").replace("Wert / Maximum", "3 / 9").replace("Wert mit Einheit", "5 h")
            Command03HoloScript.parse("Vorher.\n$concrete\nNachher.").cues.singleOrNull()
        }
        assertEquals(11, kinds.size)
        assertNotNull(kinds.firstOrNull { it.slot == Command03HoloScript.BOARD })
        assertNotNull(kinds.firstOrNull { it.slot == Command03HoloScript.BIG })
    }
}
