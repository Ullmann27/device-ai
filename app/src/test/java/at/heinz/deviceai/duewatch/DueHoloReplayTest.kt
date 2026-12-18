package at.heinz.deviceai.duewatch

import at.heinz.deviceai.cognitive.ChatReplyFormatter
import at.heinz.deviceai.cognitive.JarvisVoiceProfile
import at.heinz.deviceai.lanes.OwnerAreaLanes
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
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

/**
 * Real answers of the lane with displays on their whole way through the stage, word by word as the voice reports them
 * (pattern CarAnswersTest): no display before the voice, each one with the first word of the sentence after it, none
 * left for the end. Writes build/holo-replay/waechter.json – seven answers – for a look at the real page in a browser
 * (tools/command03-native-qa). Made-up cases; today is Friday, 18 December 2026.
 */
class DueHoloReplayTest {
    private val clock = Clock.fixed(Instant.parse("2026-12-18T09:00:00Z"), ZoneId.of("Europe/Vienna"))

    private class Reveal(val slot: String, val atMs: Long, val mode: String)

    /** The owner's sentences through the switch of a fresh lane; the host holds everything the lane answered. */
    private fun talk(vararg sentences: String, book: List<DueEntry> = emptyList()): DueFakeHost {
        val host = DueFakeHost()
        val store = FakeDueStore(if (book.isEmpty()) null else DueBook.encode(book))
        val lanes = OwnerAreaLanes(listOf(OwnerDueLane(host, clock, store = { store }, calendar = { FakeDueCalendar() })))
        for (sentence in sentences) assertTrue(sentence, lanes.serve(sentence) || lanes.handle(sentence))
        return host
    }

    private val seven = listOf(
        DueEntry(id = "plan01", kind = DueKind.PLAN, title = "Anruf beim Installateur", due = LocalDate.of(2026, 12, 19),
            time = LocalTime.of(9, 0)),
        DueEntry(id = "plan02", kind = DueKind.PLAN, title = "Unterlagen abgeben", due = LocalDate.of(2026, 12, 23)),
        DueEntry(id = "plan03", kind = DueKind.PLAN, title = "die Vignette", due = LocalDate.of(2026, 12, 25)),
        DueEntry(id = "frst01", kind = DueKind.DEADLINE, title = "Rekurs", due = LocalDate.of(2027, 1, 4)),
        DueEntry(id = "plan04", kind = DueKind.PLAN, title = "Reifenwechsel", due = LocalDate.of(2027, 1, 8)),
        DueEntry(id = "frst02", kind = DueKind.DEADLINE, title = "Stellungnahme", due = LocalDate.of(2027, 1, 11)),
        DueEntry(id = "frst03", kind = DueKind.DEADLINE, title = "Berufung", due = LocalDate.of(2027, 1, 15)),
    )

    /**
     * Name, the deck's heading and the lane's answer with its displays. The answer goes without a request, because the
     * owner's words of a deadline or a plan are kept out of the model's context (technical cross-check); the deck's
     * heading is his sentence, handed over on its own (OwnerAreaHost.replyWithDisplaysUnrecorded → AgentActivity
     * presentHoloAnswer: screen only).
     */
    private fun answers(): List<Triple<String, String, String>> {
        val s1 = arrayOf("Ich hab einen gelben Zettel vom Gericht, abholbereit ab Montag", "Rekurs, vierzehn Tage")
        val scene = talk(*s1, "Wie hast du das gerechnet?")
        val list = talk(*s1, "Erinnere mich am Mittwoch an die Vignette", "Was ist fällig?")
        val long = talk("Zeig mir alle Fristen und Vorhaben", book = seven)
        val authority = talk("Ich habe am Montag einen Bescheid persönlich übernommen", "Beschwerde, vier Wochen")
        val electronic = talk("Ich habe einen Beschluss über JustizOnline bekommen", "am Mittwoch", "Rekurs, vierzehn Tage")
        val past = talk("Ich habe einen Beschluss vom Gericht persönlich übernommen", "Am 1. Dezember", "Rekurs, vierzehn Tage")
        val hosts = listOf(scene, list, long, authority, electronic, past)
        assertTrue(hosts.all { host -> host.displayRequests.all { it == OwnerDueLane.NO_CONTEXT } })
        assertTrue(hosts.all { host -> host.headings.size == host.withDisplays.size })
        assertEquals(listOf("Rekurs, vierzehn Tage", "Wie hast du das gerechnet?"), scene.headings)
        return listOf(
            Triple("Frist", scene.headings[0], scene.withDisplays[0]),
            Triple("Rechenweg", scene.headings[1], scene.withDisplays[1]),
            Triple("Liste", list.headings.last(), list.withDisplays.last()),
            Triple("Liste-lang", long.headings.single(), long.withDisplays.single()),
            Triple("Behoerde", authority.headings.single(), authority.withDisplays.single()),
            Triple("Elektronisch", electronic.headings.single(), electronic.withDisplays.single()),
            Triple("Vorbei", past.headings.single(), past.withDisplays.single()),
        )
    }

    @Test fun theDisplaysOfRealAnswersComeWithTheVoice() {
        val answers = answers()
        val slots = answers.associate { (name, _, answer) -> name to Command03HoloScript.parse(answer).cues.map { it.slot } }
        assertEquals(listOf("D2", "TAFEL", "D3"), slots["Frist"])
        assertEquals(listOf("TAFEL"), slots["Rechenweg"])
        assertEquals(listOf("D2", "D3"), slots["Liste"])
        assertEquals(listOf("TAFEL", "D2", "D3"), slots["Liste-lang"])
        assertEquals(listOf("D2", "TAFEL", "D3"), slots["Vorbei"])
        val replay = JSONArray()
        for ((name, question, answer) in answers) replay.put(speak(name, question, answer))
        val folder = File("build/holo-replay")
        folder.mkdirs()
        val file = File(folder, "waechter.json")
        file.writeText(JSONObject().put("charsPerSecond", CHARS_PER_SECOND).put("session", SESSION).put("topics", replay).toString())
        assertEquals(7, replay.length())
        assertTrue(file.length() > 2000)
    }

    /** The answer's whole way through the deck, word by word, in the order the activity calls it. */
    private fun speak(name: String, question: String, answer: String): JSONObject {
        println("== $name ($question)\n$answer\n")
        val parsed = Command03HoloScript.parse(answer)
        assertFalse(name, parsed.text.contains("[["))
        assertTrue("$name: displays", parsed.cues.isNotEmpty())
        val deck = Command03HoloDeck()
        val speech = Command03HoloSpeech()
        deck.beginTurn(SESSION)
        assertTrue(name, deck.present(SESSION, question, parsed.cues, staged = true, finished = true))
        speech.arm(ChatReplyFormatter.plain(parsed.text))
        val message = ChatReplyFormatter.plain(parsed.text)
        val pieces = JarvisVoiceProfile.speakableChunks(SpeechTextShaper.shape(message), maxChunks = 15).pieces
        val timing = speech.begin("t-$name", message, pieces, deck.marks)
        assertNotNull("$name: the spoken reply is the armed answer", timing)
        assertTrue("$name: every display is found in the spoken form (${timing!!.positions})", timing.positions.none { it == null })
        deck.retime(timing.positions, timing.lead)
        val snapshot = deck.snapshot(SESSION)
        assertEquals("$name: nothing is shown before the voice", 0, snapshot.getInt("shown"))

        val order = parsed.cues.sortedBy { it.relative }.map { it.slot }
        val reveals = ArrayList<Reveal>()
        val steps = JSONArray()
        var offset = 0
        var lastMs = 0L
        pieces.forEachIndexed { index, piece ->
            Regex("""\S+""").findAll(piece).forEachIndexed { wordIndex, word ->
                val atMs = ((offset + word.range.first) * 1000.0 / CHARS_PER_SECOND).toLong()
                lastMs = atMs
                val update = (if (wordIndex == 0 && word.range.first == 0) speech.piece("t-$name", index) else speech.range(word.range.first))!!
                val before = deck.live().getInt("shown")
                val change = deck.advance(update.progress!!)
                val sentence = deck.caption(update.caption)
                val live = deck.live()
                for (number in before until live.getInt("shown")) reveals += Reveal(order[number], atMs, deck.snapshot(SESSION).getString("mode"))
                if (change != Command03HoloDeck.Change.NONE || sentence) steps.put(JSONObject().put("atMs", atMs).put("live", live))
            }
            offset += piece.length + 1
        }
        assertEquals("$name: every display appeared while the answer was spoken", order, reveals.map { it.slot })
        assertTrue("$name: the last display came before the last word", reveals.last().atMs < lastMs)
        speech.end()?.let { update -> update.progress?.let(deck::advance); deck.caption(update.caption) }
        val end = deck.snapshot(SESSION)
        assertEquals("$name: everything is shown at the end", parsed.cues.size, end.getInt("shown"))
        return JSONObject().put("name", name).put("question", question).put("lastMs", lastMs)
            .put("snapshot", snapshot).put("end", end).put("steps", steps)
            .put("reveals", JSONArray().also { list ->
                reveals.forEach { list.put(JSONObject().put("slot", it.slot).put("atMs", it.atMs).put("mode", it.mode)) }
            })
    }

    private companion object {
        /** Only to express places as times: a calm German speaking rate. */
        const val CHARS_PER_SECOND = 14.0
        const val SESSION = "12345678-1234-1234-1234-123456789abc"
    }
}
