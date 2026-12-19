package at.heinz.deviceai.ui

import org.json.JSONArray
import org.json.JSONObject

/**
 * Holo-Deck: what the four displays (D1–D4) and the board of the stage's room show while Continuum answers.
 *
 * The text of an answer may carry display directives, one per line:
 *
 *     [[D1 balken | Koffein pro Tasse | Espresso=63; Filterkaffee=95 | mg]]
 *     [[D2 zahl | Halbwertszeit | 5 h | im Mittel bei Erwachsenen]]
 *     [[D3 vergleich | Wirkung | Kaffee=95; Tee=47 | mg]]
 *     [[D4 liste | Merke | erster Punkt; zweiter Punkt]]
 *     [[D1 verlauf | Spiegel im Blut | 100; 71; 50; 35; 25 | %]]
 *     [[D2 ring | Tagesgrenze | 285 / 400 | mg erreicht]]
 *     [[D3 zeitachse | Verlauf | 08:00=erste Tasse; 14:00=letzte Tasse]]
 *     [[D4 tabelle | Sorten | Sorte, Koffein; Arabica, 1,2 %; Robusta, 2,2 %]]
 *     [[D3 schritte | Ablauf | Schritt eins; Schritt zwei]]
 *     [[TAFEL | Herleitung | Zeile; =Formel; #Überschrift]]
 *     [[GROSS verlauf | Blutspiegel über acht Stunden | 0; 62; 100; 79; 55; 38; 27 | %]]
 *
 * D1–D4 are the four displays beside the head, TAFEL the board below it. GROSS is one large screen above the head
 * for what deserves room; it takes the place of D1 and D2 until the next directive for one of them closes it.
 *
 * An answer may also draw a hologram of its own: a `[[SZENE …]]` block over several lines and steps on it
 * (`[[ZEIGE …]]`, `[[BLICK …]]`, `[[ZERLEGE]]`, `[[ZUSAMMEN]]`, `[[EFFEKT …]]`, `[[WANDLE …]]`), see
 * [Command03HoloScene]. The scene stands where the large screen stands; each step is a cue of its own, so it happens
 * when the voice reaches its place.
 *
 * A directive is never shown as text and never spoken: [parse] takes it out and returns it as a [Cue] together with
 * the place in the answer it stood at. Only the strict form above counts as a directive, so nested brackets in code
 * (`[[1, 2], [3, 4]]`) stay untouched. A directive that cannot be read is taken out and shows nothing – no value
 * is ever guessed. Without directives [auto] turns the answer's own structure (a numbered list, a list of labelled
 * figures, a table) into the same cues; it only repeats what the answer says.
 */
object Command03HoloScript {
    const val MAX_DIRECTIVES = 8
    const val BOARD = "TAFEL"
    /** The large screen. It stands where D1 and D2 are; a later cue for D1 or D2 brings the four displays back. */
    const val BIG = "GROSS"
    val SLOTS = listOf("D1", "D2", "D3", "D4")

    /**
     * One thing to show. [slot]: D1–D4, [BIG], [BOARD], [Command03HoloScene.SCENE] or [Command03HoloScene.ACT].
     * [relative]: where in the answer it belongs (0 = start, 1 = end). [wire]: the display's JSON without
     * `slot`/`live` (for the board: `{title, lines}`; for a step: `{op, …}`), already bounded.
     * [anchor]: the words of the answer that follow the cue; the voice's place is found by them even when the spoken
     * form of the answer differs from the written one (numbers, abbreviations, lists).
     */
    data class Cue(val slot: String, val relative: Double, val wire: String, val anchor: String = "")
    const val ANCHOR = 96
    data class Parsed(val text: String, val cues: List<Cue>)

    /**
     * The constant instruction for a model with a large context (the cloud brain). The on-device model is not told:
     * its window is too small, and [auto] gives its answers displays without any instruction.
     */
    const val INSTRUCTION =
        "BÜHNEN-DISPLAYS: Neben dir stehen vier Displays (D1 links oben, D2 rechts oben, D3 links unten, D4 rechts " +
        "unten) und eine Tafel. Wenn Zahlen, Vergleiche, Abläufe oder Stichpunkte das Verstehen erleichtern, setze an " +
        "die passende Stelle deiner Antwort eine Anweisung in eine eigene Zeile. Sie wird weder vorgelesen noch als " +
        "Text gezeigt, sondern erscheint auf dem Display, sobald du an dieser Stelle sprichst:\n" +
        "[[D1 balken | Titel | Name=Zahl; Name=Zahl | Einheit]]\n" +
        "[[D2 zahl | Titel | Wert mit Einheit | kurze Erklärung]]\n" +
        "[[D3 vergleich | Titel | A=Zahl; B=Zahl | Einheit]]\n" +
        "[[D4 liste | Titel | Punkt; Punkt; Punkt]]\n" +
        "[[D1 verlauf | Titel | Zahl; Zahl; Zahl | Einheit]]\n" +
        "[[D2 ring | Titel | Wert / Maximum | Bezeichnung]]\n" +
        "[[D3 zeitachse | Titel | Wann=Was; Wann=Was]]\n" +
        "[[D4 tabelle | Titel | Spalte, Spalte; Zelle, Zelle; Zelle, Zelle]]\n" +
        "[[D3 schritte | Titel | Schritt; Schritt]]\n" +
        "[[TAFEL | Titel | Zeile; Zeile; =Formel]]\n" +
        "[[GROSS verlauf | Titel | Zahl; Zahl; Zahl | Einheit]]\n" +
        "GROSS ist ein großer Schirm über dir für die eine Darstellung, die Platz braucht (jede Art von oben); er " +
        "steht anstelle von D1 und D2, und die nächste Anweisung für D1 oder D2 holt die vier Displays zurück. " +
        "Regeln: höchstens vier Anweisungen je Antwort; nur Werte, die in deiner Antwort oder in Belegen stehen, " +
        "nie erfundene Zahlen; Titel höchstens 40 Zeichen; bei kurzen Plauderantworten keine Anweisung. Sprich nicht " +
        "über die Anweisungen selbst, sondern beziehe dich natürlich auf das Gezeigte („links siehst du …“).\n"

    /** The words of the directives of one line: the displays, the board, the large screen and the hologram's steps. */
    private val LINE_WORDS = "D[1-4]|" + (listOf(BOARD, BIG) + Command03HoloScene.ACT_WORDS).joinToString("|")
    /**
     * Group 1 and 2: word and body of a directive of one line. Group 3: the body of a hologram block, which runs over
     * several lines up to the first `]]`.
     */
    private val DIRECTIVE = Regex("""\[\[[ \t]*(?:(""" + LINE_WORDS + """)\b([^\[\]\n]{0,600})|""" +
        Command03HoloScene.SCENE + """\b([\s\S]{0,""" + Command03HoloScene.MAX_BODY + """}?))]]""")
    /**
     * The unfinished start of a directive at the end of a running draft (`[[D1 balken | Tit`, `[[ZEI`, `[[ZEIGE a]`
     * with one of its two closing brackets, or a hologram block whose closing brackets have not arrived yet).
     */
    private val OPEN_TAIL = Regex("""\[\[[ \t]*(?:(?:""" + LINE_WORDS + """)(?![A-Za-z0-9_])[^\[\]\n]{0,600}|""" +
        Command03HoloScene.SCENE + """(?![A-Za-z0-9_])[\s\S]{0,""" + Command03HoloScene.MAX_BODY + """}|""" +
        (listOf("D1", BOARD, BIG, Command03HoloScene.SCENE) + Command03HoloScene.ACT_WORDS)
            .flatMap { word -> (1 until word.length).map { word.substring(0, it) } }.distinct()
            .sortedByDescending { it.length }.joinToString("|") + """)?]?$""")
    private val UNIT = Regex("""[%°€$\p{L}/²³]{0,10}""")
    private val NUMBER = Regex("""[-−]?\d[\d.]*(?:,\d+)?""")

    /**
     * Takes the directives out of [answer]. The returned text is what is shown, spoken and recorded.
     * [standing]: the parts of the hologram that still stands from the turn before; steps may go on with it.
     */
    fun parse(answer: String, standing: List<String> = emptyList()): Parsed {
        if (!answer.contains("[[")) return Parsed(answer, emptyList())
        val matches = DIRECTIVE.findAll(answer).toList()
        if (matches.isEmpty()) return Parsed(answer, emptyList())
        val out = StringBuilder(answer.length)
        val found = ArrayList<Pair<Int, Pair<String, String>>>()
        var last = 0
        // Each kind has its own limit: displays, holograms and the steps on them.
        var displays = 0
        var scenes = 0
        var acts = 0
        // The parts of the hologram that is open; a step may only name those.
        var ids: List<String> = standing
        for (match in matches) {
            out.append(answer, last, match.range.first)
            last = match.range.last + 1
            // A directive on a line of its own leaves no empty line; one inside a sentence leaves one space.
            val atLineStart = out.isEmpty() || out.last() == '\n'
            if (atLineStart) {
                if (last < answer.length && answer[last] == '\n') last++
                // The directive's own line is gone; two empty lines in a row are not left behind.
                while (out.endsWith("\n\n") && last < answer.length && answer[last] == '\n') last++
            }
            else if (out.last() == ' ' && last < answer.length && (answer[last] == ' ' || answer[last] == '\n')) {
                if (answer[last] == ' ') last++ else out.setLength(out.length - 1)
            }
            val word = match.groupValues[1]
            val cue: Pair<String, String>? = when {
                word.isEmpty() -> {
                    ids = emptyList()
                    if (scenes >= Command03HoloScene.MAX_SCENES) null
                    else Command03HoloScene.scene(match.groupValues[3])?.let { scenes++; ids = it.ids; Command03HoloScene.SCENE to it.wire }
                }
                word in Command03HoloScene.ACT_WORDS ->
                    if (acts >= Command03HoloScene.MAX_ACTS || ids.isEmpty()) null
                    else Command03HoloScene.act(word, match.groupValues[2], ids)?.let { acts++; Command03HoloScene.ACT to it }
                else ->
                    if (displays >= MAX_DIRECTIVES) null
                    else wire(word, match.groupValues[2])?.let {
                        displays++
                        // The large screen and the two upper displays take the hologram's place.
                        if (word == BIG || word == "D1" || word == "D2") ids = emptyList()
                        word to it
                    }
            }
            cue?.let { found.add(out.length to it) }
        }
        out.append(answer, last, answer.length)
        val leading = out.length - out.trimStart().length
        val text = out.toString().trim()
        val size = text.length.coerceAtLeast(1)
        return Parsed(text, found.map { (offset, cue) ->
            val place = (offset - leading).coerceIn(0, text.length)
            Cue(cue.first, place.toDouble() / size, cue.second, text.substring(place).trimStart().take(ANCHOR))
        })
    }

    /** A running draft without its directives and without the unfinished beginning of one at its end. */
    fun strip(draft: String): String {
        if (!draft.contains('[')) return draft
        var text = parse(draft).text
        OPEN_TAIL.find(text)?.let { text = text.substring(0, it.range.first).trimEnd() }
        return if (text.endsWith("[")) text.dropLast(1).trimEnd() else text
    }

    /** Cues from the structure of an answer that carries no directive. Empty when there is nothing to lift out. */
    fun auto(answer: String): List<Cue> {
        if (answer.length < 40) return emptyList()
        val size = answer.length.toDouble()
        data class Line(val start: Int, val text: String)
        val lines = ArrayList<Line>()
        var offset = 0
        for (raw in answer.split('\n')) { lines.add(Line(offset, raw)); offset += raw.length + 1 }
        fun headBefore(index: Int, fallback: String): String {
            val before = lines.take(index).lastOrNull { it.text.isNotBlank() }?.text?.trim().orEmpty()
            return if (before.endsWith(":") && before.length <= 80) clean(before.dropLast(1)) else fallback
        }
        fun block(test: Regex): Pair<Int, List<String>>? {
            var index = 0
            while (index < lines.size) {
                if (test.matches(lines[index].text)) {
                    val items = ArrayList<String>()
                    var end = index
                    while (end < lines.size && (test.matches(lines[end].text) ||
                            (lines[end].text.isBlank() && end + 1 < lines.size && test.matches(lines[end + 1].text)))) {
                        test.matchEntire(lines[end].text)?.let { items.add(clean(it.groupValues[1])) }
                        end++
                    }
                    if (items.count { it.isNotEmpty() } >= 2) return index to items.filter { it.isNotEmpty() }
                    index = end
                } else index++
            }
            return null
        }
        val cues = ArrayList<Cue>()
        block(Regex("""\s{0,3}\d{1,2}[.)]\s+(.+)"""))?.let { (index, items) ->
            val board = JSONObject().put("title", headBefore(index, "Schritt für Schritt"))
                .put("lines", JSONArray().also { list ->
                    items.take(MAX_BOARD_LINES).forEach { list.put(JSONObject().put("text", bound(it, 160))
                        .put("state", "DONE").put("kind", "point")) }
                })
            cues.add(Cue(BOARD, lines[index].start / size, board.toString(), anchorAt(answer, lines[index].start)))
        }
        block(Regex("""\s{0,3}[-*•–]\s+(.+)"""))?.let { (index, items) ->
            val figures = items.mapNotNull { item ->
                val cut = item.indexOfFirst { it == ':' }.takeIf { it in 1..48 } ?: return@mapNotNull null
                val figure = figure(item.substring(cut + 1)) ?: return@mapNotNull null
                val label = item.substring(0, cut).trim()
                if (label.none { it.isLetter() }) return@mapNotNull null
                Triple(label, figure.first, figure.second)
            }
            val units = figures.map { it.third }.distinct()
            if (figures.size >= 2 && figures.size == items.size && units.size == 1) {
                val rows = JSONArray()
                figures.take(MAX_ROWS).forEach { rows.put(JSONObject().put("label", bound(it.first, 40)).put("value", it.second)) }
                cues.add(Cue("D1", lines[index].start / size, JSONObject().put("kind", "bars")
                    .put("title", headBefore(index, "In Zahlen")).put("unit", bound(units.single(), 10)).put("rows", rows).toString(),
                    anchorAt(answer, lines[index].start)))
            } else {
                val list = JSONArray()
                items.take(5).forEach { list.put(bound(it, 120)) }
                cues.add(Cue("D2", lines[index].start / size, JSONObject().put("kind", "text")
                    .put("title", headBefore(index, "Auf einen Blick")).put("lines", list).toString(),
                    anchorAt(answer, lines[index].start)))
            }
        }
        // A Markdown table: header, separator, at least one row.
        val first = lines.indexOfFirst { it.text.trim().startsWith("|") && it.text.count { c -> c == '|' } >= 3 }
        if (first >= 0 && first + 2 < lines.size && lines[first + 1].text.contains("---")) {
            fun cells(line: String) = line.trim().trim('|').split('|').map { clean(it) }
            val columns = cells(lines[first].text).take(4)
            val rows = lines.drop(first + 2).takeWhile { it.text.trim().startsWith("|") }.take(5)
                .map { cells(it.text).take(4) }.filter { row -> row.any { it.isNotEmpty() } }
            if (columns.size >= 2 && rows.isNotEmpty()) cues.add(Cue("D3", lines[first].start / size,
                table(headBefore(first, "Übersicht"), columns, rows).toString(), anchorAt(answer, lines[first].start)))
        }
        return cues.sortedBy { it.relative }
    }

    private fun anchorAt(answer: String, start: Int) = answer.substring(start.coerceIn(0, answer.length)).trimStart().take(ANCHOR)

    /** The first figure of [text] with its unit: "ca. 63 mg (klein)" → 63.0 to "mg". Null without a leading figure. */
    private fun figure(text: String): Pair<Double, String>? {
        val trimmed = text.trim().removePrefix("ca.").removePrefix("etwa").removePrefix("rund").trim().trimStart('~', '≈').trim()
        val match = NUMBER.find(trimmed)?.takeIf { it.range.first == 0 } ?: return null
        val value = number(match.value) ?: return null
        val unit = trimmed.substring(match.range.last + 1).trim().takeWhile { !it.isWhitespace() && it != '(' && it != ',' && it != ';' }
        return (value to unit.trimEnd('.')).takeIf { UNIT.matches(it.second) }
    }

    /** German and plain figures: "1.234,5" → 1234.5, "1,5" → 1.5, "1.5" → 1.5, "12.000" → 12000. */
    internal fun number(text: String): Double? {
        val match = NUMBER.find(text) ?: return null
        var digits = match.value.replace('−', '-')
        digits = when {
            digits.contains(',') -> digits.replace(".", "").replace(',', '.')
            Regex("""-?\d{1,3}(\.\d{3})+""").matches(digits) -> digits.replace(".", "")
            else -> digits
        }
        return digits.toDoubleOrNull()?.takeIf { it.isFinite() }
    }

    private fun clean(text: String): String = text.replace("**", "").replace("__", "").replace("`", "")
        .filter { !it.isISOControl() }.trim()

    private fun bound(text: String, max: Int): String {
        val value = clean(text)
        if (value.length <= max) return value
        var end = max - 1
        if (end > 0 && value[end - 1].isHighSurrogate()) end--
        return value.substring(0, end) + "…"
    }

    private fun pairs(text: String): List<Pair<String, String>> = text.split(';').mapNotNull { entry ->
        val cut = entry.indexOf('=').takeIf { it > 0 } ?: return@mapNotNull null
        val label = clean(entry.substring(0, cut))
        val value = clean(entry.substring(cut + 1))
        if (label.isEmpty() || value.isEmpty()) null else label to value
    }

    private fun list(text: String): List<String> = text.split(';').map { clean(it) }.filter { it.isNotEmpty() }

    private fun table(title: String, columns: List<String>, rows: List<List<String>>): JSONObject =
        JSONObject().put("kind", "table").put("title", bound(title, 48))
            .put("columns", JSONArray().also { list -> columns.forEach { list.put(bound(it, 18)) } })
            .put("rows", JSONArray().also { list ->
                rows.forEach { row -> list.put(JSONArray().also { cells -> row.forEach { cells.put(bound(it, 26)) } }) }
            })

    private const val MAX_ROWS = 6
    private const val MAX_BOARD_LINES = 8

    private val KINDS = mapOf(
        "balken" to "bars", "bars" to "bars", "säulen" to "bars",
        "verlauf" to "line", "linie" to "line", "kurve" to "line", "line" to "line",
        "ring" to "ring", "anteil" to "ring", "kreis" to "ring",
        "zahl" to "stat", "wert" to "stat", "kennzahl" to "stat", "stat" to "stat",
        "vergleich" to "compare", "compare" to "compare",
        "liste" to "text", "text" to "text", "punkte" to "text", "notiz" to "text",
        "schritte" to "steps", "ablauf" to "steps", "steps" to "steps",
        "zeitachse" to "timeline", "zeitleiste" to "timeline", "timeline" to "timeline",
        "tabelle" to "table", "table" to "table")

    /** The bounded JSON of one directive, or null when it cannot be read. */
    private fun wire(slot: String, body: String): String? {
        val parts = body.split('|').map { it.trim() }
        if (parts.size < 3) return null
        val title = bound(parts[1], 48)
        val data = parts[2]
        val extra = parts.getOrNull(3).orEmpty()
        if (slot == BOARD) {
            if (parts[0].isNotEmpty()) return null
            val lines = JSONArray()
            list(data).take(MAX_BOARD_LINES).forEach { line ->
                val kind = when { line.startsWith("=") -> "formula"; line.startsWith("#") -> "head"; else -> "point" }
                val text = bound(line.trimStart('=', '#').trim(), 160)
                if (text.isNotEmpty()) lines.put(JSONObject().put("text", text).put("state", "DONE").put("kind", kind))
            }
            return if (lines.length() == 0) null else JSONObject().put("title", bound(parts[1], 80)).put("lines", lines).toString()
        }
        val kind = KINDS[parts[0].lowercase()] ?: return null
        val json = JSONObject().put("kind", kind).put("title", title)
        when (kind) {
            "bars" -> {
                val rows = JSONArray()
                pairs(data).take(MAX_ROWS).forEach { (label, value) ->
                    number(value)?.let { rows.put(JSONObject().put("label", bound(label, 40)).put("value", it)) }
                }
                if (rows.length() == 0) return null
                json.put("rows", rows).put("unit", bound(extra, 10))
            }
            "line" -> {
                val entries = list(data)
                val points = JSONArray()
                entries.take(48).forEach { entry -> number(entry.substringAfter('='))?.let(points::put) }
                if (points.length() < 2) return null
                json.put("series", JSONArray().put(JSONObject().put("label", "").put("points", points))).put("unit", bound(extra, 10))
                // Labelled points („2019=4; 2024=9“) give the axis its ends.
                if (entries.first().contains('=') && entries.last().contains('='))
                    json.put("from", bound(entries.first().substringBefore('='), 14)).put("to", bound(entries.last().substringBefore('='), 14))
            }
            "ring" -> {
                val value = number(data.substringBefore('/')) ?: return null
                val max = if (data.contains('/')) number(data.substringAfter('/')) else null
                json.put("value", value).put("max", max?.takeIf { it > 0 } ?: 100.0).put("label", bound(extra, 50))
            }
            "stat" -> {
                if (clean(data).isEmpty()) return null
                json.put("value", bound(data, 16)).put("label", bound(extra, 90))
            }
            "compare" -> {
                val sides = pairs(data).mapNotNull { (label, value) -> number(value)?.let { label to it } }
                if (sides.size < 2) return null
                fun side(entry: Pair<String, Double>) = JSONObject().put("label", bound(entry.first, 28)).put("value", entry.second)
                json.put("left", side(sides[0])).put("right", side(sides[1])).put("unit", bound(extra, 10))
            }
            "text" -> {
                val lines = JSONArray()
                list(data).take(5).forEach { lines.put(bound(it, 120)) }
                if (lines.length() == 0) return null
                json.put("lines", lines)
            }
            "steps" -> {
                val items = JSONArray()
                list(data).take(MAX_ROWS).forEach { items.put(JSONObject().put("label", bound(it, 90)).put("state", "DONE")) }
                if (items.length() == 0) return null
                json.put("items", items)
            }
            "timeline" -> {
                val items = JSONArray()
                pairs(data).take(5).forEach { (at, label) -> items.put(JSONObject().put("when", bound(at, 16)).put("label", bound(label, 80))) }
                if (items.length() == 0) return null
                json.put("items", items)
            }
            "table" -> {
                val rows = data.split(';').map { row -> row.split(Regex(""",\s+""")).map { clean(it) } }
                    .filter { row -> row.any { it.isNotEmpty() } }
                if (rows.size < 2 || rows[0].size < 2) return null
                return table(parts[1], rows[0].take(4), rows.drop(1).take(5).map { it.take(4) }).toString()
            }
        }
        return json.toString()
    }
}

/**
 * The state of the room for the snapshot's "holo" field:
 * `{revision, open, mode, title, focus, caption, displays: [{slot, live, kind, …}], board, big, screen, shown, queue}`.
 * A hologram is `big` with `kind: "scene"`, its `parts` and, in `acts`, the steps reached so far; `mode` is "scene".
 *
 * It holds what was handed over and reveals it in the order of the spoken answer: a cue becomes visible when the
 * voice reaches its place ([advance]); without a voice everything is visible at once ([revealAll]).
 *
 * The page gets everything of an answer with one snapshot: what is visible already (`displays`, `board`, `big`) and,
 * in `queue`, what is still waiting for the voice. A cue that the voice reaches is then released by the light cue
 * alone (`shown` in [live]) – the page shows it in the same moment, without waiting for another snapshot. The
 * snapshot stays the truth: it always says how many cues are visible, so a missed light cue heals itself.
 */
class Command03HoloDeck(open: Boolean = true) {
    enum class Change { NONE, FOCUS, SHOWN }
    data class Video(val headline: String, val channel: String = "", val state: String = "LOADING", val note: String = "")
    /** Where a cue stands in the answer and the words that follow it, for [Command03HoloSpeech.begin]. */
    data class Mark(val relative: Double, val anchor: String)

    private var open = open
    private var session: String? = null
    private var title = ""
    private var cues: List<Command03HoloScript.Cue> = emptyList()
    /**
     * The hologram that was visible when the owner asked again. It stays where it is while he asks and while the
     * answer comes, so a follow-up question can go on with it; see [present] for when it leaves.
     */
    private var standing: Command03HoloScript.Cue? = null
    /** How many of [cues] are visible. They are ordered by their place, so these are always the first ones. */
    private var shown = 0
    private var lead = LEAD
    private var focus: String? = null
    private var caption = ""
    private var video: Video? = null
    /** The standing instrument of an area lane (navigation, computer); it stands behind an answer's own large display. */
    private var panel: JSONObject? = null
    /**
     * The window of a running computer task (kind "computer"). It stands in front of another area's instrument, which
     * waits behind it and comes back when the window leaves: the page confirms the task's live picture as visible
     * before every input, and a covered picture stops the task at once.
     */
    private var desk: JSONObject? = null
    var revision = 0L; private set

    @get:Synchronized val isOpen: Boolean get() = open
    @get:Synchronized val hasCues: Boolean get() = cues.isNotEmpty()
    @get:Synchronized val marks: List<Mark> get() = cues.map { Mark(it.relative, it.anchor) }

    /** The owner's switch. @return true when it changed. */
    @Synchronized fun setOpen(value: Boolean): Boolean {
        if (open == value) return false
        open = value; revision++
        return true
    }

    /**
     * A new request of the owner: what the last answer showed makes room – except a hologram, which stays as it was
     * built (without the steps taken on it) so that the next answer can go on with it.
     */
    @Synchronized fun beginTurn(sessionId: String): Boolean {
        val kept = if (session == sessionId) visible().big?.takeIf { it.slot == Command03HoloScene.SCENE }
            ?.let { if (it.relative == 0.0 && it.anchor.isEmpty()) it else it.copy(relative = 0.0, anchor = "") } else null
        val changed = cues.isNotEmpty() || title.isNotEmpty() || caption.isNotEmpty() || session != sessionId || kept != standing
        session = sessionId; cues = emptyList(); title = ""; shown = 0; lead = LEAD; focus = null; caption = ""
        standing = kept
        if (changed) revision++
        return changed
    }

    /** The names of the parts of the hologram that still stands from the turn before, for [Command03HoloScript.parse]. */
    @Synchronized fun standingIds(sessionId: String): List<String> =
        standing?.takeIf { session == sessionId }?.let { Command03HoloScene.ids(it.wire) } ?: emptyList()

    /** What a model with a large context is told about the hologram that still stands; null without one. */
    @Synchronized fun standingNote(): String? = standing?.let { Command03HoloScene.standingNote(it.wire) }

    /**
     * The displays of an answer. [staged]: they appear one after the other as the voice reaches them ([advance]);
     * otherwise all at once. A running draft hands its finished directives over with [staged] = false.
     * [finished]: this is the whole answer. A hologram standing from the turn before then stays only when the answer
     * goes on with it or brings what takes its place in time (a step, a new hologram, the large screen, D1 or D2);
     * an answer about something else lets it go at once.
     */
    @Synchronized fun present(sessionId: String, heading: String, items: List<Command03HoloScript.Cue>, staged: Boolean,
                              finished: Boolean = false): Boolean {
        val next = bounded(items).sortedBy { it.relative }
        val nextTitle = plain(heading, 140)
        val nextShown = if (staged) next.count { it.relative <= LEAD } else next.size
        val kept = standing?.takeIf { session == sessionId && (!finished || next.any { it.slot in TAKES_PLACE }) }
        if (session == sessionId && next == cues && nextTitle == title && nextShown == shown && kept == standing) return false
        session = sessionId; cues = next; title = nextTitle; shown = nextShown; lead = LEAD; standing = kept
        focus = if (staged) null else next.lastOrNull { it.slot != Command03HoloScript.BOARD }?.let(::place)
        revision++
        return true
    }

    /**
     * The places of the cues in the reply as it is really spoken ([Command03HoloSpeech.Timing]): [positions] in the
     * order of [marks], null where the words were not found (the written place stays, kept between its neighbours).
     * [leadFraction]: how much earlier than its sentence a display appears, as a share of the answer.
     */
    @Synchronized fun retime(positions: List<Double?>, leadFraction: Double) {
        if (positions.size != cues.size || cues.isEmpty()) return
        val places = DoubleArray(cues.size) { index -> positions[index]?.takeIf { it.isFinite() }?.coerceIn(0.0, 1.0) ?: Double.NaN }
        for (index in places.indices) if (places[index].isNaN()) {
            val low = (index - 1 downTo 0).firstOrNull { !places[it].isNaN() }?.let { places[it] } ?: 0.0
            val high = (index + 1 until places.size).firstOrNull { !places[it].isNaN() }?.let { places[it] } ?: 1.0
            places[index] = cues[index].relative.coerceIn(low, maxOf(low, high))
        }
        var floor = 0.0
        cues = cues.mapIndexed { index, cue ->
            floor = maxOf(floor, places[index])
            if (floor == cue.relative) cue else cue.copy(relative = floor)
        }
        lead = if (leadFraction.isFinite()) leadFraction.coerceIn(0.0, LEAD) else LEAD
    }

    /** The voice reached [spoken] (0…1) of the answer. */
    @Synchronized fun advance(spoken: Double): Change {
        if (cues.isEmpty() || spoken.isNaN()) return Change.NONE
        val next = spoken.coerceIn(0.0, 1.0)
        val reached = cues.count { it.relative <= next + lead }
        val revealed = reached > shown
        if (revealed) shown = reached
        val nextFocus = cues.take(reached).lastOrNull { it.slot != Command03HoloScript.BOARD }?.let(::place) ?: focus
        val moved = nextFocus != focus
        focus = nextFocus
        return when { revealed -> Change.SHOWN; moved -> Change.FOCUS; else -> Change.NONE }
    }

    /** Nothing is spoken (any more): everything the answer brought is visible. */
    @Synchronized fun revealAll(): Boolean {
        if (shown >= cues.size) return false
        shown = cues.size
        revision++
        return true
    }

    /** The sentence being spoken. It travels with the light cue and with the next snapshot; no revision of its own. */
    @Synchronized fun caption(text: String): Boolean {
        val next = plain(text, MAX_CAPTION)
        if (next == caption) return false
        caption = next
        return true
    }

    /** The cinema screen: a video is being shown (null = back to the talk layout). */
    @Synchronized fun video(next: Video?): Boolean {
        val bounded = next?.copy(headline = plain(next.headline, 120), channel = plain(next.channel, 60), note = plain(next.note, 140))
            ?.takeIf { it.state in VIDEO_STATES }
        if (bounded == video) return false
        video = bounded; revision++
        return true
    }

    /**
     * The standing instrument of an area lane: a display of kind "navigation" or "computer" (holo-deck.js), or null
     * to take it away. It is shown on the large screen while no answer brings its own large display or hologram.
     * A computer window stands in front of another area's instrument, which comes back after it; null takes away only
     * that instrument, never the window of a running computer task (it leaves with [clearPanel]).
     * @return true when it changed.
     */
    @Synchronized fun panel(next: JSONObject?): Boolean {
        val bounded = next?.takeIf { it.optString("kind") in PANEL_KINDS }?.let { JSONObject(it.toString()) }
        if (bounded?.optString("kind") == COMPUTER) {
            if (bounded.toString() == desk?.toString()) return false
            desk = bounded; revision++
            return true
        }
        if (bounded?.toString() == panel?.toString()) return false
        panel = bounded; revision++
        return true
    }

    /** Takes the standing instrument away only when it is of [kind]; another area's instrument stays. */
    @Synchronized fun clearPanel(kind: String): Boolean {
        if (kind == COMPUTER) {
            if (desk == null) return false
            desk = null; revision++
            return true
        }
        if (panel?.optString("kind") != kind) return false
        panel = null; revision++
        return true
    }

    /**
     * The light cue for the page's `holo` channel: `{revision, focus, caption, shown}`. `shown` releases the waiting
     * cues of the snapshot's `queue` up to that count.
     */
    @Synchronized fun live(): JSONObject = JSONObject().put("revision", revision)
        .put("focus", focus ?: JSONObject.NULL).put("caption", caption).put("shown", shown)

    /** The "holo" field of the snapshot. Displays of another conversation are not shown. */
    @Synchronized fun snapshot(sessionId: String): JSONObject {
        val mine = session == sessionId
        val scene = if (mine) visible() else Scene()
        // The window of a computer task must be seen: the page confirms its live picture as visible before any input,
        // and a covered picture stops the task at once. So it takes the large screen from a hologram that only stands
        // from an earlier turn; that hologram comes back when the window leaves. This answer's own displays and steps
        // still stand in front of it.
        if (desk != null && scene.big != null && scene.big === standing && scene.acts.isEmpty()) scene.big = null
        val displays = JSONArray()
        Command03HoloScript.SLOTS.forEach { slot -> scene.displays[slot]?.let { displays.put(display(it)) } }
        val queue = JSONArray()
        if (mine) cues.drop(shown).forEach { cue ->
            queue.put(when (cue.slot) {
                Command03HoloScript.BOARD -> JSONObject().put("slot", Command03HoloScript.BOARD).put("board", JSONObject(cue.wire))
                Command03HoloScene.ACT -> JSONObject().put("slot", Command03HoloScene.ACT).put("act", JSONObject(cue.wire))
                else -> display(cue)
            })
        }
        val film = video
        val instrument = desk ?: panel
        return JSONObject().put("revision", revision).put("open", open)
            .put("mode", when {
                film != null -> "cinema"
                scene.big?.slot == Command03HoloScene.SCENE -> "scene"
                scene.big != null -> "big"
                instrument != null -> "big"
                else -> "talk"
            })
            .put("title", if (mine) title else "")
            .put("focus", (if (mine) focus else null) ?: JSONObject.NULL)
            .put("caption", if (mine) caption else "")
            .put("displays", displays)
            .put("board", scene.board?.let { JSONObject(it.wire) } ?: JSONObject.NULL)
            .put("big", scene.big?.let { big ->
                display(big).also { json ->
                    if (big.slot == Command03HoloScene.SCENE)
                        json.put("acts", JSONArray().also { list -> scene.acts.forEach { list.put(JSONObject(it.wire)) } })
                }
            } ?: instrument?.let { JSONObject(it.toString()).put("slot", Command03HoloScript.BIG).put("live", true)
                .put("tone", "cyan").put("standing", true) } ?: JSONObject.NULL)
            .put("screen", film?.let { JSONObject().put("note", listOf(it.headline, it.channel, it.note)
                .filter(String::isNotEmpty).joinToString(" · ")).put("state", it.state) } ?: JSONObject.NULL)
            .put("shown", if (mine) shown else 0)
            .put("queue", queue)
    }

    /**
     * The hologram that is visible for [sessionId] and its part [id]: the scene's title and the part's label (its
     * name when it has none). Null when no hologram is visible or it has no such part.
     */
    @Synchronized fun part(sessionId: String, id: String): Pair<String, String>? {
        if (session != sessionId) return null
        val big = visible().big?.takeIf { it.slot == Command03HoloScene.SCENE } ?: return null
        val json = JSONObject(big.wire)
        val parts = json.optJSONArray("parts") ?: return null
        for (index in 0 until parts.length()) {
            val part = parts.optJSONObject(index) ?: continue
            if (part.optString("id") == id) return json.optString("title") to part.optString("label").ifEmpty { id }
        }
        return null
    }

    /** What is visible now: the hologram standing from the turn before and, over it, the cues reached so far. */
    private fun visible(): Scene = Scene().also { scene ->
        scene.big = standing
        cues.take(shown).forEach(scene::put)
    }

    /**
     * What the visible cues add up to: the newest cue of a slot is what the slot shows; the large screen stands in
     * place of D1 and D2, so a newer cue for one of them closes it. A hologram stands where the large screen stands
     * and collects the steps that follow it. The page folds its queue by the same rule.
     */
    private class Scene {
        val displays = HashMap<String, Command03HoloScript.Cue>()
        var board: Command03HoloScript.Cue? = null
        var big: Command03HoloScript.Cue? = null
        val acts = ArrayList<Command03HoloScript.Cue>()
        fun put(cue: Command03HoloScript.Cue) {
            when (cue.slot) {
                Command03HoloScript.BOARD -> board = cue
                Command03HoloScript.BIG, Command03HoloScene.SCENE -> { big = cue; acts.clear() }
                Command03HoloScene.ACT -> if (big?.slot == Command03HoloScene.SCENE) acts.add(cue)
                else -> { displays[cue.slot] = cue; if (cue.slot == "D1" || cue.slot == "D2") { big = null; acts.clear() } }
            }
        }
    }

    /** At most as many cues of each kind as an answer may bring; anything else is left out. */
    private fun bounded(items: List<Command03HoloScript.Cue>): List<Command03HoloScript.Cue> {
        var displays = 0
        var scenes = 0
        var acts = 0
        return items.filter { cue ->
            when (cue.slot) {
                Command03HoloScene.SCENE -> scenes++ < Command03HoloScene.MAX_SCENES
                Command03HoloScene.ACT -> acts++ < Command03HoloScene.MAX_ACTS
                in TONES -> displays++ < Command03HoloScript.MAX_DIRECTIVES
                else -> false
            }
        }
    }

    /** Where a cue is to be looked at: a step happens in the hologram. */
    private fun place(cue: Command03HoloScript.Cue): String =
        if (cue.slot == Command03HoloScene.ACT) Command03HoloScene.SCENE else cue.slot

    private fun display(cue: Command03HoloScript.Cue): JSONObject =
        JSONObject(cue.wire).put("slot", cue.slot).put("live", true).put("tone", TONES[cue.slot] ?: "cyan")

    private fun plain(text: String, max: Int): String {
        val clean = text.filter { !it.isISOControl() }.trim()
        if (clean.length <= max) return clean
        var end = max - 1
        if (end > 0 && clean[end - 1].isHighSurrogate()) end--
        return clean.substring(0, end) + "…"
    }

    companion object {
        const val MAX_CAPTION = 260
        /**
         * The most a display may appear before its sentence, as a share of the answer; used while the exact places
         * in the spoken reply are not known. With them ([retime]) the lead is a few characters – the time the
         * display needs to switch on.
         */
        const val LEAD = 0.02
        /** Every place a cue can go to, with its colour; the board has none. */
        private val TONES = mapOf("D1" to "cyan", "D2" to "violet", "D3" to "amber", "D4" to "green",
            Command03HoloScript.BIG to "cyan", Command03HoloScript.BOARD to "")
        /** The cues that go on with a hologram or stand where it stands. */
        private val TAKES_PLACE = setOf(Command03HoloScene.SCENE, Command03HoloScene.ACT, Command03HoloScript.BIG, "D1", "D2")
        private val VIDEO_STATES = setOf("READY", "LOADING", "PLAYING", "PAUSED", "ERROR")
        /** The display kinds an area lane may stand on the large screen. */
        val PANEL_KINDS = setOf("navigation", "computer")
        /** The instrument whose live picture has to be seen while its task works (see [snapshot]). */
        private const val COMPUTER = "computer"
    }
}

/**
 * Where the voice is in the answer, from what the speech output really reports: which piece of the reply started
 * and which character range of that piece is being spoken. It yields the sentence for the caption and, when the
 * spoken reply is the armed model answer, how far that answer is spoken (0…1) for [Command03HoloDeck.advance].
 *
 * The reply is spoken in its speaking form (numbers and abbreviations written out, lists reworded), so a place in
 * the written answer is not the same share of the spoken one. [begin] therefore looks each cue up by the words that
 * follow it and returns its real place ([Timing]); a display then appears with the first word of its sentence.
 */
class Command03HoloSpeech {
    /** [progress]: null when the spoken reply is not the armed answer (caption only). */
    data class Update(val progress: Double?, val caption: String, val captionChanged: Boolean)
    /** [positions]: each cue's place in the spoken answer (0…1), null where its words were not found. */
    data class Timing(val positions: List<Double?>, val lead: Double)

    private var armed: String? = null
    private var turn: String? = null
    private var bound = false
    private var lead = 0.0
    private var pieces: List<String> = emptyList()
    private var starts: IntArray = IntArray(0)
    private var total = 1
    private var piece = -1
    private var sentences: List<IntRange> = emptyList()
    private var caption = ""

    @get:Synchronized val active: Boolean get() = turn != null
    @get:Synchronized val boundToAnswer: Boolean get() = turn != null && bound

    /** The model answer about to be shown; the next spoken reply that ends with it is that answer. */
    @Synchronized fun arm(answer: String?) { armed = answer?.takeIf { it.isNotBlank() } }

    /**
     * A spoken reply starts: [message] as handed to the speech output, [spoken] its pieces in speaking form,
     * [marks] the cues of the armed answer. @return where those cues stand in the spoken reply, or null when this
     * reply is not the armed answer.
     */
    @Synchronized fun begin(turnId: String, message: String, spoken: List<String>,
                            marks: List<Command03HoloDeck.Mark> = emptyList()): Timing? {
        val answer = armed
        armed = null
        turn = turnId; pieces = spoken; piece = -1; caption = ""; sentences = emptyList()
        starts = IntArray(spoken.size)
        var sum = 0
        spoken.forEachIndexed { index, text -> starts[index] = sum; sum += text.length + 1 }
        total = sum.coerceAtLeast(1)
        bound = answer != null && message.isNotEmpty() && message.endsWith(answer)
        lead = if (bound) (message.length - answer!!.length).toDouble() / message.length else 0.0
        return if (bound && marks.isNotEmpty() && lead < 1.0) timing(marks) else null
    }

    @Synchronized fun piece(turnId: String, index: Int): Update? {
        if (turnId != turn || index !in pieces.indices) return null
        piece = index
        sentences = split(pieces[index])
        return at(0)
    }

    @Synchronized fun range(start: Int): Update? = if (turn == null || piece < 0) null else at(start)

    /** The reply ended or was stopped. */
    @Synchronized fun end(): Update? {
        if (turn == null) return null
        val wasBound = bound
        val had = caption.isNotEmpty()
        turn = null; bound = false; pieces = emptyList(); piece = -1; caption = ""
        return Update(if (wasBound) 1.0 else null, "", had)
    }

    private fun at(start: Int): Update {
        val text = pieces[piece]
        val position = start.coerceIn(0, text.length)
        val range = sentences.lastOrNull { it.first <= position } ?: (0 until text.length)
        val sentence = text.substring(range.first, (range.last + 1).coerceAtMost(text.length)).trim()
        val changed = sentence != caption
        caption = sentence
        val spoken = (starts[piece] + position).toDouble() / total
        val progress = if (!bound) null else if (lead >= 1.0) 1.0 else ((spoken - lead) / (1.0 - lead)).coerceIn(0.0, 1.0)
        return Update(progress, sentence, changed)
    }

    /**
     * Each mark's place in the spoken text. A mark is found by its first long word, confirmed by the next one close
     * behind it, and only near the place the written answer suggests; from the word it goes back to the start of
     * its spoken sentence. Places never run backwards.
     */
    private fun timing(marks: List<Command03HoloDeck.Mark>): Timing {
        val joined = pieces.joinToString(" ")
        val low = lower(joined)
        val span = 1.0 - lead
        val slack = maxOf(MIN_SLACK, total / 4)
        var from = (lead * total).toInt().coerceIn(0, low.length)
        val positions = marks.map { mark ->
            val words = WORD.findAll(mark.anchor).take(2).map { it.range.first to lower(it.value) }.toList()
            if (words.isEmpty()) return@map null
            val (offset, first) = words[0]
            val expected = ((lead + mark.relative.coerceIn(0.0, 1.0) * span) * total).toInt()
            var at = word(low, first, maxOf(from, expected - slack))
            var found = -1
            var tries = 0
            while (at >= 0 && at <= expected + slack && tries < MAX_TRIES) {
                val second = if (words.size < 2) at else word(low, words[1].second, at + first.length)
                if (second >= 0 && second - at <= NEAR) { found = at; break }
                at = word(low, first, at + 1); tries++
            }
            if (found < 0) return@map null
            val sentence = sentenceStart(joined, found)
            val start = (if (found - sentence <= offset + NEAR_START) sentence else found - offset).coerceIn(from, low.length)
            from = start
            ((start.toDouble() / total - lead) / span).coerceIn(0.0, 1.0)
        }
        return Timing(positions, LEAD_CHARS / total / span)
    }

    private fun lower(text: String) = String(CharArray(text.length) { text[it].lowercaseChar() })

    /** [needle] as the beginning of a word of [text], from [from] on; -1 when there is none. */
    private fun word(text: String, needle: String, from: Int): Int {
        var at = text.indexOf(needle, from.coerceAtLeast(0))
        while (at > 0 && text[at - 1].isLetterOrDigit()) at = text.indexOf(needle, at + 1)
        return at
    }

    /** The start of the sentence that contains [index]. */
    private fun sentenceStart(text: String, index: Int): Int {
        var at = index.coerceIn(0, text.length)
        while (at > 0) {
            val c = text[at - 1]
            if (at >= 2 && c.isWhitespace() && text[at - 2].let { it == '.' || it == '!' || it == '?' || it == '…' || it == ':' }) break
            at--
        }
        return at
    }

    private fun split(text: String): List<IntRange> {
        val ranges = ArrayList<IntRange>()
        var start = 0
        var index = 0
        while (index < text.length) {
            val c = text[index]
            if ((c == '.' || c == '!' || c == '?' || c == '…' || c == ':') && index + 1 < text.length && text[index + 1].isWhitespace()
                && index - start >= MIN_SENTENCE) {
                ranges.add(start..index); start = index + 1
            }
            index++
        }
        if (start < text.length) ranges.add(start until text.length)
        return ranges
    }

    private companion object {
        const val MIN_SENTENCE = 12
        /** A display switches on in about half a second; that many characters before its sentence it starts. */
        const val LEAD_CHARS = 7.0
        const val MIN_SLACK = 240
        const val NEAR = 160
        const val NEAR_START = 48
        const val MAX_TRIES = 8
        val WORD = Regex("""\p{L}{5,}""")
    }
}
