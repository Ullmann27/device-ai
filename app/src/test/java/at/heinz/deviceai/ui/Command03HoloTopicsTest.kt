package at.heinz.deviceai.ui

import at.heinz.deviceai.cognitive.ChatReplyFormatter
import at.heinz.deviceai.cognitive.JarvisVoiceProfile
import at.heinz.deviceai.ui.Command03HoloDeck.Change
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
 * Holo-Deck, whole path of an answer for seven subjects: law, science, mathematics, German, English, cars, aircraft.
 *
 * Each answer is written the way the cloud brain is told to write it ([Command03HoloScript.INSTRUCTION]) and goes
 * through the app's real steps: directives out of the text, the reply in its real speaking form
 * ([SpeechTextShaper], [JarvisVoiceProfile.speakableChunks]), then word by word what a speech output reports.
 * The strict part: every display must appear with the first word of the sentence it belongs to – at most one short
 * word earlier (the time a display needs to switch on) and never later – and the beam must point at it in the same
 * step. The expected first words are written down here by hand, independent of the code that finds them.
 *
 * The texts are fixtures for timing and layout, not advice. [writesTheReplayForThePage] stores the exact packets
 * (snapshot and light cues with their times) so that the page can be driven with them in a real browser.
 */
class Command03HoloTopicsTest {
    private data class Expect(val slot: String, val first: String, val second: String)
    private data class Topic(val name: String, val question: String, val answer: String, val expect: List<Expect>,
                             val greeting: String = "")
    private data class Reveal(val slot: String, val word: Int, val atMs: Long, val mode: String)
    private data class Step(val atMs: Long, val live: JSONObject)
    private class Run(val words: List<String>, val reveals: List<Reveal>, val snapshot: JSONObject, val steps: List<Step>,
                      val end: JSONObject, val lastMs: Long, val text: String)

    private val law = Topic("Recht", "Wie lange habe ich Gewährleistung, wenn ich etwas kaufe?",
        "Kurz gesagt: Beim Kauf als Verbraucher haftet der Händler für Mängel, die schon bei der Übergabe da waren.\n" +
        "[[D1 zahl | Gewährleistungsfrist | 2 Jahre | ab Übergabe der Ware]]\n" +
        "Die Frist läuft zwei Jahre ab der Übergabe, und zwar unabhängig von einer Garantie des Herstellers.\n" +
        "[[D2 zahl | Vermutung | 1 Jahr | Mangel gilt als von Anfang an vorhanden]]\n" +
        "Wichtig ist das erste Jahr: Zeigt sich der Mangel in dieser Zeit, wird vermutet, dass er schon bei der Übergabe bestand.\n" +
        "[[D3 zeitachse | Ablauf | Übergabe=Frist beginnt; 1 Jahr=Vermutung endet; 2 Jahre=Frist endet; +3 Monate=Klage verjährt]]\n" +
        "Danach hast du noch drei Monate, um deine Ansprüche bei Gericht geltend zu machen.\n" +
        "[[D4 liste | Deine Rechte | zuerst Verbesserung oder Austausch; dann Preisminderung; oder Vertragsauflösung]]\n" +
        "Verlangen kannst du zuerst die Verbesserung oder den Austausch, erst danach Preisminderung oder die Auflösung des Vertrags.",
        listOf(Expect("D1", "Die", "Frist"), Expect("D2", "Wichtig", "ist"), Expect("D3", "Danach", "hast"),
            Expect("D4", "Verlangen", "kannst")))

    private val science = Topic("Wissenschaft", "Wie wirkt Koffein und wie lange hält das an?",
        "Koffein blockiert im Gehirn die Andockstellen für Adenosin, den Stoff, der dich müde macht.\n" +
        "[[GROSS verlauf | Koffein im Blut | 0; 62; 100; 88; 70; 55; 43; 34; 27 | %]]\n" +
        "Schau auf den großen Schirm: Der Spiegel im Blut steigt in der ersten Stunde steil an und fällt dann langsam ab.\n" +
        "[[D3 zahl | Halbwertszeit | 5 h | bei gesunden Erwachsenen]]\n" +
        "Nach ungefähr fünf Stunden ist erst die Hälfte abgebaut.\n" +
        "[[D1 balken | Koffein je Portion | Filterkaffee=90; Espresso=80; Schwarztee=50; Cola=40 | mg]]\n" +
        "Zum Vergleich die üblichen Mengen: Ein Filterkaffee bringt etwa neunzig Milligramm, eine Cola nicht einmal die Hälfte.\n" +
        "[[D2 ring | Tagesmenge | 400 / 400 | mg gelten als unbedenklich]]\n" +
        "Insgesamt gelten für gesunde Erwachsene bis zu vierhundert Milligramm am Tag als unbedenklich.",
        listOf(Expect("GROSS", "Schau", "auf"), Expect("D3", "Nach", "ungefähr"), Expect("D1", "Zum", "Vergleich"),
            Expect("D2", "Insgesamt", "gelten")))

    private val maths = Topic("Mathematik", "Erklär mir den Zinseszins an einem Beispiel.",
        "Beim Zinseszins bekommst du Zinsen auch auf die Zinsen der Vorjahre.\n" +
        "[[TAFEL | Zinseszins | #Endkapital nach n Jahren; =K = K0 · (1 + p)^n; K0 = 1.000 €, p = 5 %, n = 10]]\n" +
        "Auf der Tafel steht die Formel: Das Startkapital wird jedes Jahr mit eins plus Zinssatz multipliziert.\n" +
        "[[D1 verlauf | Kapital über zehn Jahre | 1000; 1050; 1103; 1158; 1216; 1276; 1340; 1407; 1477; 1551; 1629 | €]]\n" +
        "Links siehst du, wie die Kurve mit jedem Jahr ein Stück steiler wird.\n" +
        "[[D2 vergleich | Nach zehn Jahren | Mit Zinseszins=1629; Ohne=1500 | €]]\n" +
        "Rechts der Vergleich: Mit Zinseszins sind es rund 1.629 Euro, ohne nur 1.500 Euro.\n" +
        "[[D4 zahl | Unterschied | 129 € | allein durch Zinsen auf Zinsen]]\n" +
        "Der Unterschied von 129 Euro entsteht also nur dadurch, dass die Zinsen mitverzinst werden.",
        listOf(Expect("TAFEL", "Auf", "der"), Expect("D1", "Links", "siehst"), Expect("D2", "Rechts", "der"),
            Expect("D4", "Der", "Unterschied")))

    private val german = Topic("Deutsch", "Wann schreibt man das und wann dass?",
        "Die Regel ist einfacher, als sie klingt.\n" +
        "[[D1 liste | das | Artikel: das Haus; Pronomen: das, was du meinst; ersetzbar durch dieses oder welches]]\n" +
        "Mit einem s schreibst du das Wort immer dann, wenn du es durch dieses oder welches ersetzen kannst.\n" +
        "[[D2 liste | dass | Bindewort; leitet einen Nebensatz ein; nicht ersetzbar]]\n" +
        "Doppelt geschrieben wird es, wenn es einen Nebensatz einleitet und sich nicht ersetzen lässt.\n" +
        "[[D3 tabelle | Probe | Satz, Ersatz; Das Buch das ich lese, welches passt; Ich weiß dass du kommst, kein Ersatz]]\n" +
        "Unten links findest du die Probe an zwei Sätzen.\n" +
        "[[TAFEL | Merksatz | Passt dieses oder welches – dann das; Passt keines von beiden – dann dass]]\n" +
        "Merk dir einfach den Satz auf der Tafel, dann liegst du fast immer richtig.",
        listOf(Expect("D1", "Mit", "einem"), Expect("D2", "Doppelt", "geschrieben"), Expect("D3", "Unten", "links"),
            Expect("TAFEL", "Merk", "dir")))

    private val english = Topic("Englisch", "Explain the difference between simple past and present perfect.",
        "Sure, here is the short version.\n" +
        "[[D1 liste | Simple past | finished time; yesterday, last year, in 2019; I visited Vienna last year]]\n" +
        "Use the simple past when the time is finished and named, for example yesterday or last year.\n" +
        "[[D2 liste | Present perfect | time not finished or not named; ever, never, already, yet; I have visited Vienna twice]]\n" +
        "Choose the present perfect when the time is still open or not mentioned at all.\n" +
        "[[D3 tabelle | Signal words | Tense, Words; Simple past, yesterday / ago / in 2019; Present perfect, ever / never / yet]]\n" +
        "Below on the left you can compare the typical signal words.\n" +
        "[[TAFEL | Rule of thumb | Finished time – simple past; Open time – present perfect]]\n" +
        "Remember the rule on the board and you will be right most of the time.",
        listOf(Expect("D1", "Use", "the"), Expect("D2", "Choose", "the"), Expect("D3", "Below", "on"),
            Expect("TAFEL", "Remember", "the")))

    private val cars = Topic("Autos", "Wie lang ist der Anhalteweg bei welchem Tempo?",
        "Der Anhalteweg besteht aus zwei Teilen: dem Weg, den du in der Schrecksekunde fährst, und dem eigentlichen Bremsweg.\n" +
        "[[TAFEL | Faustformeln | Reaktionsweg = (Tempo : 10) · 3; Bremsweg = (Tempo : 10) · (Tempo : 10); Anhalteweg = beides zusammen]]\n" +
        "Die Faustformeln stehen auf der Tafel, gerechnet wird mit dem Tempo in Kilometern pro Stunde.\n" +
        "[[GROSS balken | Anhalteweg nach Tempo | 30 km/h=18; 50 km/h=40; 100 km/h=130; 130 km/h=208 | m]]\n" +
        "Am großen Schirm siehst du, wie stark der Weg mit dem Tempo wächst.\n" +
        "[[D3 vergleich | Bei 100 km/h | Reaktionsweg=30; Bremsweg=100 | m]]\n" +
        "Bei hundert Kilometern pro Stunde legst du allein in der Schrecksekunde dreißig Meter zurück.\n" +
        "[[D4 zahl | Doppeltes Tempo | 4-fach | so viel länger wird der Bremsweg]]\n" +
        "Doppeltes Tempo bedeutet den vierfachen Bremsweg, das unterschätzen die meisten.",
        listOf(Expect("TAFEL", "Die", "Faustformeln"), Expect("GROSS", "Am", "großen"), Expect("D3", "Bei", "hundert"),
            Expect("D4", "Doppeltes", "Tempo")))

    private val aircraft = Topic("Flugzeuge", "Warum fliegt ein Flugzeug und wie hoch?",
        "Ein Flugzeug fliegt, weil die Tragflächen die Luft nach unten ablenken und dabei Auftrieb entsteht.\n" +
        "[[D1 liste | Vier Kräfte | Auftrieb nach oben; Gewicht nach unten; Schub nach vorne; Widerstand nach hinten]]\n" +
        "Im Reiseflug halten sich vier Kräfte die Waage: Auftrieb und Gewicht, Schub und Widerstand.\n" +
        "[[D2 zahl | Reiseflughöhe | 11 km | dort ist die Luft dünn und kalt]]\n" +
        "Verkehrsflugzeuge fliegen meist in rund elf Kilometern Höhe, weil der Luftwiderstand dort geringer ist.\n" +
        "[[D3 zahl | Außentemperatur | −56 °C | in elf Kilometern Höhe]]\n" +
        "Draußen hat es dort ungefähr minus sechsundfünfzig Grad.\n" +
        "[[D4 zahl | Reisetempo | 840 km/h | etwa Mach 0,79]]\n" +
        "Unterwegs ist so ein Jet mit ungefähr 840 Kilometern pro Stunde.",
        listOf(Expect("D1", "Im", "Reiseflug"), Expect("D2", "Verkehrsflugzeuge", "fliegen"), Expect("D3", "Draußen", "hat"),
            Expect("D4", "Unterwegs", "ist")),
        greeting = "Da bin ich wieder. ")

    private val topics = listOf(law, science, maths, german, english, cars, aircraft)

    /** The answer's whole way through the deck, word by word, exactly in the order AgentActivity calls it. */
    private fun run(topic: Topic, session: String = "s1"): Run {
        val parsed = Command03HoloScript.parse(topic.answer)
        assertFalse("${topic.name}: no directive is left in the text", parsed.text.contains("[["))
        assertEquals("${topic.name}: every directive is readable", topic.expect.map { it.slot }, parsed.cues.map { it.slot })
        val deck = Command03HoloDeck()
        val speech = Command03HoloSpeech()
        deck.beginTurn(session)
        assertTrue(deck.present(session, topic.question, parsed.cues, staged = true))
        speech.arm(ChatReplyFormatter.plain(parsed.text))
        val message = topic.greeting + ChatReplyFormatter.plain(parsed.text)
        val pieces = JarvisVoiceProfile.speakableChunks(SpeechTextShaper.shape(message), maxChunks = 15).pieces
        val timing = speech.begin("t-" + topic.name, message, pieces, deck.marks)
        assertNotNull("${topic.name}: the spoken reply is the armed answer", timing)
        assertTrue("${topic.name}: every display is found in the spoken form (${timing!!.positions})",
            timing.positions.none { it == null })
        deck.retime(timing.positions, timing.lead)
        val snapshot = deck.snapshot(session)
        assertEquals("${topic.name}: nothing is shown before the voice starts", 0, snapshot.getInt("shown"))
        assertEquals(parsed.cues.size, snapshot.getJSONArray("queue").length())

        val words = ArrayList<String>()
        val reveals = ArrayList<Reveal>()
        val steps = ArrayList<Step>()
        var offset = 0
        var lastMs = 0L
        pieces.forEachIndexed { index, piece ->
            Regex("""\S+""").findAll(piece).forEachIndexed { wordIndex, word ->
                val atMs = ((offset + word.range.first) * 1000.0 / CHARS_PER_SECOND).toLong()
                lastMs = atMs
                val update = (if (wordIndex == 0 && word.range.first == 0) speech.piece("t-" + topic.name, index)
                    else speech.range(word.range.first))!!
                val before = deck.live().getInt("shown")
                val change = deck.advance(update.progress!!)
                val sentence = deck.caption(update.caption)
                val live = deck.live()
                for (number in before until live.getInt("shown")) {
                    val slot = parsed.cues.sortedBy { it.relative }[number].slot
                    reveals.add(Reveal(slot, words.size, atMs, deck.snapshot(session).getString("mode")))
                    if (slot != Command03HoloScript.BOARD)
                        assertEquals("${topic.name}: the beam points at $slot in the step it appears", slot, live.getString("focus"))
                }
                if (change != Change.NONE || sentence) steps.add(Step(atMs, live))
                words.add(word.value)
            }
            offset += piece.length + 1
        }
        speech.end()?.let { update -> update.progress?.let(deck::advance); deck.caption(update.caption) }
        val end = deck.snapshot(session)
        assertEquals("${topic.name}: at the end everything is shown", parsed.cues.size, end.getInt("shown"))
        assertEquals(0, end.getJSONArray("queue").length())
        assertEquals("${topic.name}: the revision did not move while the answer was spoken – no snapshot was needed",
            snapshot.getLong("revision"), end.getLong("revision"))
        return Run(words, reveals, snapshot, steps, end, lastMs, parsed.text)
    }

    /** Every display with the first word of its sentence: one short word earlier at most, never later. */
    private fun check(topic: Topic): Run {
        val result = run(topic)
        assertEquals("${topic.name}: every display appeared while the answer was spoken",
            topic.expect.map { it.slot }, result.reveals.map { it.slot })
        var from = 0
        topic.expect.forEachIndexed { index, expect ->
            val sentence = (from until result.words.size - 1).firstOrNull {
                result.words[it].startsWith(expect.first) && result.words[it + 1].startsWith(expect.second)
            }
            assertNotNull("${topic.name}: the sentence „${expect.first} ${expect.second}“ is spoken", sentence)
            val shown = result.reveals[index].word
            val early = sentence!! - shown
            val place = "${topic.name} ${expect.slot}: appeared at word $shown „${result.words[shown]}“, " +
                "its sentence starts at word $sentence „${result.words[sentence]}“"
            assertTrue("$place – never after its sentence has begun", early >= 0)
            assertTrue("$place – at most one short word early",
                early == 0 || (early == 1 && result.words[shown].length + 1 <= MAX_EARLY_CHARS))
            from = sentence + 1
        }
        return result
    }

    @Test fun law_theDisplaysFollowTheSpokenSentences() {
        val result = check(law)
        assertTrue(result.reveals.all { it.mode == "talk" })
        val displays = result.end.getJSONArray("displays")
        assertEquals(4, displays.length())
        assertEquals("timeline", displays.getJSONObject(2).getString("kind"))
        assertEquals(4, displays.getJSONObject(2).getJSONArray("items").length())
    }

    @Test fun science_theLargeScreenOpensAndTheFourDisplaysReturn() {
        val result = check(science)
        assertEquals("The large screen opens, stays beside D3 and closes when D1 returns",
            listOf("big", "big", "talk", "talk"), result.reveals.map { it.mode })
        assertTrue(result.end.isNull("big"))
        assertEquals(listOf("D1", "D2", "D3"), List(3) { result.end.getJSONArray("displays").getJSONObject(it).getString("slot") })
    }

    @Test fun mathematics_theBoardCarriesTheFormulaAndTheDisplaysTheFigures() {
        val result = check(maths)
        val board = result.end.getJSONObject("board")
        assertEquals("Zinseszins", board.getString("title"))
        assertEquals(listOf("head", "formula", "point"), List(3) { board.getJSONArray("lines").getJSONObject(it).getString("kind") })
        assertEquals("K = K0 · (1 + p)^n", board.getJSONArray("lines").getJSONObject(1).getString("text"))
        val line = result.end.getJSONArray("displays").getJSONObject(0)
        assertEquals(11, line.getJSONArray("series").getJSONObject(0).getJSONArray("points").length())
    }

    @Test fun german_listsATableAndTheBoard() {
        val result = check(german)
        val table = result.end.getJSONArray("displays").getJSONObject(2)
        assertEquals("table", table.getString("kind"))
        assertEquals(2, table.getJSONArray("rows").length())
        assertEquals("Merksatz", result.end.getJSONObject("board").getString("title"))
    }

    @Test fun english_anAnswerInAnotherLanguageKeepsStep() {
        val result = check(english)
        assertEquals(3, result.end.getJSONArray("displays").length())
        assertEquals("Rule of thumb", result.end.getJSONObject("board").getString("title"))
    }

    @Test fun cars_boardThenLargeScreenThenTheLowerDisplays() {
        val result = check(cars)
        assertEquals(listOf("talk", "big", "big", "big"), result.reveals.map { it.mode })
        val big = result.end.getJSONObject("big")
        assertEquals("bars", big.getString("kind"))
        assertEquals(listOf(18.0, 40.0, 130.0, 208.0), List(4) { big.getJSONArray("rows").getJSONObject(it).getDouble("value") })
        assertEquals("D4", result.end.getString("focus"))
    }

    @Test fun aircraft_aGreetingBeforeTheAnswerDoesNotShiftTheDisplays() {
        val result = check(aircraft)
        assertTrue("The greeting is spoken first", result.words.take(4).joinToString(" ").startsWith("Da bin ich wieder."))
        assertTrue("Nothing appears during the greeting", result.reveals.first().word >= 4)
        assertEquals(4, result.end.getJSONArray("displays").length())
    }

    @Test fun anAnswerWithoutDirectivesGetsItsDisplaysFromItsStructureAtTheRightSentence() {
        // The on-device model is not told about directives; its answers are shown by their own structure.
        val answer = "So gehst du beim Reifenwechsel vor:\n1. Wagen auf festem Boden abstellen und Handbremse anziehen\n" +
            "2. Radmuttern eine halbe Umdrehung lösen\n3. Wagen anheben und Rad abnehmen\n4. Neues Rad aufsetzen und über Kreuz festziehen\n\n" +
            "Diese Werte solltest du kennen:\n- Anzugsmoment: 110 Nm\n- Nachziehen nach: 50 km"
        val cues = Command03HoloScript.auto(answer)
        assertEquals(listOf(Command03HoloScript.BOARD, "D2"), cues.map { it.slot })
        val deck = Command03HoloDeck(); val speech = Command03HoloSpeech()
        deck.present("s1", "Reifen wechseln", cues, staged = true)
        speech.arm(ChatReplyFormatter.plain(answer))
        val message = ChatReplyFormatter.plain(answer)
        val pieces = JarvisVoiceProfile.speakableChunks(SpeechTextShaper.shape(message), maxChunks = 15).pieces
        val timing = speech.begin("t1", message, pieces, deck.marks)!!
        deck.retime(timing.positions, timing.lead)
        val joined = pieces.joinToString(" ")
        var offset = 0
        val shownAt = ArrayList<Int>()
        pieces.forEachIndexed { index, piece ->
            Regex("""\S+""").findAll(piece).forEachIndexed { wordIndex, word ->
                val update = (if (wordIndex == 0 && word.range.first == 0) speech.piece("t1", index) else speech.range(word.range.first))!!
                val before = deck.live().getInt("shown")
                deck.advance(update.progress!!)
                repeat(deck.live().getInt("shown") - before) { shownAt.add(offset + word.range.first) }
            }
            offset += piece.length + 1
        }
        assertEquals(2, shownAt.size)
        // The board with the steps appears when the first step is spoken, the figures when their list begins.
        val steps = joined.indexOf("Wagen auf festem Boden")
        val figures = joined.indexOf("Anzugsmoment")
        assertTrue("board at ${shownAt[0]}, first step at $steps", shownAt[0] <= steps && steps - shownAt[0] <= 24)
        assertTrue("figures at ${shownAt[1]}, their list at $figures", shownAt[1] <= figures && figures - shownAt[1] <= 24)
    }

    @Test fun writesTheReplayForThePage() {
        val out = JSONArray()
        topics.forEach { topic ->
            val result = run(topic, session = REPLAY_SESSION)
            out.put(JSONObject().put("name", topic.name).put("question", topic.question).put("lastMs", result.lastMs)
                .put("snapshot", result.snapshot).put("end", result.end)
                .put("steps", JSONArray().also { list -> result.steps.forEach { list.put(JSONObject().put("atMs", it.atMs).put("live", it.live)) } })
                .put("reveals", JSONArray().also { list ->
                    result.reveals.forEach { list.put(JSONObject().put("slot", it.slot).put("atMs", it.atMs).put("mode", it.mode)) }
                }))
        }
        val file = File("build/holo-replay/topics.json")
        file.parentFile.mkdirs()
        file.writeText(JSONObject().put("charsPerSecond", CHARS_PER_SECOND).put("session", REPLAY_SESSION).put("topics", out).toString())
        assertEquals(7, out.length())
        assertTrue(file.length() > 2000)
    }

    private companion object {
        /** Only to express places as times: a calm German speaking rate. */
        const val CHARS_PER_SECOND = 14.0
        /** One short word (with its space) may be spoken while the display switches on. */
        const val MAX_EARLY_CHARS = 8
        const val REPLAY_SESSION = "12345678-1234-1234-1234-123456789abc"
    }
}
