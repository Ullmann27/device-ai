package at.heinz.deviceai.ui

import org.json.JSONArray
import org.json.JSONObject

/**
 * Holo-Werkstatt: the hologram an answer describes for itself.
 *
 * An answer may bring one scene – simple bodies, each with a name, composed for this one explanation – and steps that
 * are released while the voice speaks:
 *
 *     [[SZENE Antrieb eines Autos
 *     karosserie = quader | 0 0.8 0 ; 1.8 0.8 4.3 | cyan | Karosserie | geist
 *     motor = quader | 0 0.8 1.4 ; 0.9 0.6 0.7 | amber | Motor
 *     kolben = zylinder | 0 0.95 1.4 ; 0.14 0.3 | rot | Kolben | pendelt=y:0.12:2
 *     welle = rohr | 0 0.5 0.4 > 0 0.5 -1.4 ; 0.05 | grün | Kardanwelle | dreht=z
 *     rad_hl = zylinder | -0.9 0.36 -1.5 ; 0.36 0.24 | weiss | Rad | achse=x dreht=x
 *     ]]
 *     [[ZEIGE motor, kolben | Hier verbrennt der Kraftstoff]]
 *     [[BLICK links]]   [[ZERLEGE]]   [[ZUSAMMEN]]   [[ZEIGE alles]]
 *     [[EFFEKT blasen | essig]]
 *     [[WANDLE essig | hoch=1.8 farbe=weiss]]
 *
 * Nothing here is a ready-made picture: there is no "car" and no "engine", only bodies. What is unreadable is left
 * out, never guessed; every number is bounded; every text is plain text. The page draws what [scene] and [act] hand
 * over (holo-scene.js) and never anything else.
 */
object Command03HoloScene {
    /** The slot of a scene in the answer's cues; it stands where the large screen stands. */
    const val SCENE = "SZENE"
    /** The slot of a step. Its wire is `{op: show|view|explode|fx|change, …}`. */
    const val ACT = "AKT"
    val ACT_WORDS = listOf("ZEIGE", "BLICK", "ZERLEGE", "ZUSAMMEN", "EFFEKT", "WANDLE")
    const val MAX_PARTS = 48
    const val MAX_PATH = 16
    const val MAX_SCENES = 2
    const val MAX_ACTS = 16
    const val MAX_BODY = 8000

    /** [wire]: `{kind: "scene", title, parts: […]}`. [ids]: the names of its parts, for the steps that follow. */
    data class Scene(val wire: String, val ids: List<String>)

    /**
     * The part of the instruction for a model with a large context that describes the hologram. Appended to
     * [Command03HoloScript.INSTRUCTION].
     */
    const val INSTRUCTION =
        "HOLOGRAMM: Wenn du erklärst, wie ein Gegenstand, ein Körper, eine Maschine, ein Vorgang oder eine geometrische " +
        "Figur aufgebaut ist oder funktioniert, oder was bei einem Versuch geschieht, dann baue dafür selbst ein " +
        "3D-Hologramm – jedes Mal neu und passend zur Frage, aus so vielen Einzelteilen wie nötig (meist 5 bis 25). " +
        "Schreibe es als Block, ein Teil je Zeile:\n" +
        "[[SZENE Titel\n" +
        "name = art | zahlen | farbe | Beschriftung | optionen\n" +
        "]]\n" +
        "Arten und ihre Zahlen (x nach rechts, y nach oben, z nach vorn; Einheit frei, die Größe passt sich an; " +
        "Dezimalpunkt): quader x y z ; breite höhe tiefe · kugel x y z ; radius · zylinder x y z ; radius höhe · " +
        "kegel x y z ; radius höhe · ring x y z ; großer-radius rohr-radius · keil x y z ; breite höhe tiefe · " +
        "rohr x y z > x y z > … ; radius (auch gebogen, für Leitungen, Wellen, Adern) · pfeil x y z > x y z · " +
        "linie x y z > x y z · flach in der Ebene: rechteck x y z ; breite höhe · kreis x y z ; radius · " +
        "dreieck x y z > x y z > x y z · mass x y z > x y z (Maßlinie, ihre Beschriftung ist der Wert, z. B. 4 cm). " +
        "Farben: cyan, blau, violett, magenta, grün, amber, rot, weiss. Optionen, mit Leerzeichen getrennt: achse=x|y|z " +
        "(Richtung von Zylinder, Kegel, Ring), dreh=x,y,z (Grad), dreht=achse (dreht sich), pendelt=achse:weite " +
        "(Kolben, Pendel), pulsiert, fluss (etwas strömt durch das Rohr), geist (durchscheinende Hülle), draht (nur " +
        "Linien). Namen: klein, ohne Leerzeichen; gleiche Vorsilbe für Zusammengehöriges (rad_vl, rad_vr).\n" +
        "Während du sprichst, steuerst du das Hologramm mit Anweisungen in eigener Zeile an der Stelle, an der du " +
        "darüber redest:\n" +
        "[[ZEIGE name, name | kurzer Text]] hebt Teile hervor (rad_* meint alle mit dieser Vorsilbe, alles hebt " +
        "die Auswahl auf)\n" +
        "[[BLICK vorn|hinten|links|rechts|oben|schräg]] oder [[BLICK nah name]]\n" +
        "[[ZERLEGE]] zieht die Teile auseinander, [[ZUSAMMEN]] fügt sie wieder\n" +
        "[[EFFEKT knall|funken|blitz|welle|flamme|rauch|dampf|blasen | name]]\n" +
        "[[WANDLE name | farbe=rot gross=1.5 hoch=1.8 weg=0,1,0 blass=0.3]] verändert ein Teil (hoch wächst vom " +
        "Boden aus, weg verschiebt, blass macht durchsichtig)\n" +
        "Regeln: Baue nur, was zur Frage gehört, in richtigen Größenverhältnissen; das Wichtige farbig, Hüllen als " +
        "geist. Ist die Frage weit (wie funktioniert ein Auto), zeig zuerst das Ganze im Überblick und frag in einem " +
        "Satz, welcher Teil genauer sein soll – außer das Gespräch zeigt es schon. Bei einem Versuch zeigst du den " +
        "Ablauf, wie er nach gesichertem Wissen ausgeht, und sagst dazu, wenn etwas unsicher oder gefährlich ist; " +
        "keine Anleitung zu Gefährlichem. Für ein Kind: wenige große Teile, einfache Worte, Maße mit mass. Neben dem " +
        "Hologramm bleiben D3, D4 und die TAFEL frei für Zahlen und Rechenwege; D1, D2 und GROSS schließen es. " +
        "Höchstens ein Hologramm und zwölf Schritte je Antwort; die Displays zählen eigens.\n"

    private val NUMBER = Regex("""-?(?:\d+\.?\d*|\.\d+)(?:[eE][-+]?\d{1,2})?""")
    private val DECIMAL_COMMA = Regex("""(?<=\d),(?=\d)""")
    /** Two numbers set apart by a space (with or without a comma before it). */
    private val SPACED = Regex("""\d,?[ \t]+[-.\d]""")
    private const val MAX_NUMBERS = 64
    private val NAME = Regex("""[\p{L}\p{N}_]{1,24}""")

    private val SHAPES = mapOf(
        "quader" to "box", "box" to "box", "würfel" to "box", "wuerfel" to "box", "kasten" to "box",
        "kugel" to "sphere", "sphere" to "sphere", "ball" to "sphere", "ellipsoid" to "sphere",
        "zylinder" to "cylinder", "cylinder" to "cylinder", "walze" to "cylinder", "scheibe" to "cylinder",
        "kegel" to "cone", "cone" to "cone", "trichter" to "cone",
        "ring" to "torus", "torus" to "torus", "reifen" to "torus",
        "rohr" to "tube", "tube" to "tube", "leitung" to "tube", "stab" to "tube",
        "pfeil" to "arrow", "arrow" to "arrow",
        "linie" to "line", "line" to "line", "strecke" to "line",
        "keil" to "wedge", "wedge" to "wedge", "prisma" to "wedge", "dach" to "wedge",
        "rechteck" to "rect", "rect" to "rect", "quadrat" to "rect", "platte" to "rect",
        "kreis" to "disc", "disc" to "disc",
        "dreieck" to "triangle", "triangle" to "triangle",
        "mass" to "measure", "maß" to "measure", "measure" to "measure", "bemaßung" to "measure")
    private val PATH_SHAPES = setOf("tube", "arrow", "line", "triangle", "measure")

    private val TONES = mapOf(
        "cyan" to "cyan", "türkis" to "cyan", "tuerkis" to "cyan",
        "blau" to "blue", "blue" to "blue",
        "violett" to "violet", "violet" to "violet", "lila" to "violet",
        "magenta" to "magenta", "pink" to "magenta", "rosa" to "magenta",
        "grün" to "green", "gruen" to "green", "green" to "green",
        "amber" to "amber", "gelb" to "amber", "orange" to "amber", "gold" to "amber",
        "rot" to "red", "red" to "red",
        "weiss" to "white", "weiß" to "white", "white" to "white", "grau" to "white", "silber" to "white")

    private val VIEWS = mapOf(
        "vorn" to "front", "vorne" to "front", "front" to "front",
        "hinten" to "back", "back" to "back", "rück" to "back",
        "links" to "left", "left" to "left", "rechts" to "right", "right" to "right",
        "oben" to "top", "top" to "top", "draufsicht" to "top",
        "schräg" to "iso", "schraeg" to "iso", "iso" to "iso", "übersicht" to "iso", "gesamt" to "iso")

    private val EFFECTS = mapOf(
        "knall" to "burst", "explosion" to "burst", "burst" to "burst",
        "funken" to "sparks", "sparks" to "sparks",
        "blitz" to "flash", "flash" to "flash",
        "welle" to "wave", "schall" to "wave", "druckwelle" to "wave", "wave" to "wave",
        "flamme" to "flame", "feuer" to "flame", "flame" to "flame",
        "rauch" to "smoke", "smoke" to "smoke",
        "dampf" to "steam", "steam" to "steam",
        "blasen" to "bubbles", "schaum" to "bubbles", "sprudeln" to "bubbles", "bubbles" to "bubbles")

    /** The scene of a `[[SZENE …]]` block: [body] is everything after the word. Null when no part can be read. */
    fun scene(body: String): Scene? {
        val lines = body.take(MAX_BODY).split('\n')
        val title = plain(lines.firstOrNull().orEmpty().trim().trim('|').trim(), 80)
        val parts = JSONArray()
        val ids = ArrayList<String>()
        for (line in lines.drop(if (lines.first().contains('=')) 0 else 1)) {
            if (ids.size >= MAX_PARTS) break
            val part = part(line) ?: continue
            val id = part.getString("id")
            if (id in ids) continue
            ids.add(id); parts.put(part)
        }
        if (ids.isEmpty()) return null
        // A first line that is itself a part has no title before it.
        val heading = if (lines.first().contains('=')) "" else title
        return Scene(JSONObject().put("kind", "scene").put("title", heading).put("parts", parts).toString(), ids)
    }

    private fun part(line: String): JSONObject? {
        val cut = line.indexOf('=').takeIf { it > 0 } ?: return null
        val id = name(line.substring(0, cut)) ?: return null
        val fields = line.substring(cut + 1).split('|').map { it.trim() }
        // The shape may stand in a field of its own or before the numbers ("quader 0 1 0 ; 1 1 1").
        val head = fields[0]
        val word = head.takeWhile { !it.isWhitespace() && it != ';' }.lowercase()
        val shape = SHAPES[word] ?: return null
        val inline = head.substring(word.length).trim()
        val rest = if (inline.isEmpty()) fields.drop(1) else listOf(inline) + fields.drop(1)
        val geometry = rest.getOrNull(0).orEmpty()
        val json = JSONObject().put("id", id).put("shape", shape)
        if (shape in PATH_SHAPES) {
            val chunks = geometry.split('>').map(::numbers)
            val points = chunks.filter { it.size >= 3 }.take(MAX_PATH)
            val needed = if (shape == "triangle") 3 else 2
            if (points.size < needed) return null
            json.put("path", JSONArray().also { list -> points.forEach { list.put(triple(it)) } })
            // The radius stands behind the last point, or alone behind a semicolon.
            chunks.lastOrNull()?.getOrNull(3)?.let { json.put("radius", size(it)) }
        } else {
            val values = numbers(geometry)
            json.put("at", triple(values))
            json.put("size", JSONArray().also { list -> values.drop(3).take(3).forEach { list.put(size(it)) } })
        }
        json.put("tone", TONES[rest.getOrNull(1).orEmpty().lowercase()] ?: "cyan")
        json.put("label", plain(rest.getOrNull(2).orEmpty(), 40))
        for (option in rest.getOrNull(3).orEmpty().split(Regex("""\s+""")).filter { it.isNotEmpty() }.take(8)) {
            val key = option.substringBefore('=').lowercase()
            val value = option.substringAfter('=', "")
            val pieces = value.split(':')
            when (key) {
                "achse", "axis" -> axis(value)?.let { json.put("axis", it) }
                "dreh", "drehung" -> json.put("turn", triple(numbers(value.replace(',', ' ')).map { it.coerceIn(-360.0, 360.0) }))
                "dreht", "rotiert" -> json.put("spin", JSONObject().put("axis", axis(pieces[0]) ?: "y")
                    .put("rate", number(pieces.getOrNull(1))?.coerceIn(-4.0, 4.0) ?: 0.5))
                "pendelt", "schwingt" -> json.put("swing", JSONObject().put("axis", axis(pieces[0]) ?: "y")
                    .put("span", number(pieces.getOrNull(1))?.let(::size) ?: 0.0)
                    .put("rate", number(pieces.getOrNull(2))?.coerceIn(0.05, 4.0) ?: 1.0))
                "pulsiert", "pocht" -> json.put("pulse", true)
                "fluss", "strom", "fließt", "fliesst" -> json.put("flow", number(value)?.coerceIn(-4.0, 4.0)?.takeIf { it != 0.0 } ?: 1.0)
                "geist", "hülle", "huelle", "durchsichtig" -> json.put("look", "ghost")
                "draht", "linien" -> json.put("look", "wire")
            }
        }
        return json
    }

    /**
     * The step of one directive: [word] one of [ACT_WORDS], [body] what follows it, [ids] the parts of the scene it
     * belongs to. Null when it cannot be read or names no part of that scene.
     */
    fun act(word: String, body: String, ids: List<String>): String? {
        val fields = body.split('|').map { it.trim() }
        fun targets(text: String): List<String> = text.split(',', ' ', ';').mapNotNull { raw ->
            val star = raw.trim().endsWith("*")
            val id = name(raw.trim().trimEnd('*')) ?: return@mapNotNull null
            when {
                star -> (id + "*").takeIf { ids.any { known -> known.startsWith(id) } }
                id in ids -> id
                else -> null
            }
        }.distinct().take(12)
        return when (word.uppercase()) {
            "ZEIGE" -> {
                val wanted = fields[0]
                val all = wanted.lowercase().trim() in setOf("alles", "alle", "all", "")
                val parts = if (all) emptyList() else targets(wanted)
                if (!all && parts.isEmpty()) return null
                JSONObject().put("op", "show").put("parts", JSONArray(parts)).put("label", plain(fields.getOrNull(1).orEmpty(), 60))
            }
            "BLICK" -> {
                val words = fields.joinToString(" ").lowercase().split(Regex("""[\s,]+""")).filter { it.isNotEmpty() }
                if (words.firstOrNull() in setOf("nah", "nahe", "zoom", "auf")) {
                    val part = targets(words.drop(1).joinToString(" ")).firstOrNull { !it.endsWith("*") } ?: return null
                    JSONObject().put("op", "view").put("to", "near").put("part", part)
                } else JSONObject().put("op", "view").put("to", words.firstNotNullOfOrNull { VIEWS[it] } ?: return null)
            }
            "ZERLEGE" -> JSONObject().put("op", "explode").put("on", true)
            "ZUSAMMEN" -> JSONObject().put("op", "explode").put("on", false)
            "EFFEKT" -> {
                val kind = EFFECTS[fields[0].lowercase().substringBefore(' ')] ?: return null
                val part = targets(fields.getOrNull(1) ?: fields[0].substringAfter(' ', "")).firstOrNull() ?: return null
                JSONObject().put("op", "fx").put("kind", kind).put("part", part)
            }
            "WANDLE" -> {
                val part = targets(fields[0]).firstOrNull() ?: return null
                val json = JSONObject().put("op", "change").put("part", part)
                val scale = doubleArrayOf(1.0, 1.0, 1.0)
                var scaled = false
                var grounded = false
                for (option in fields.getOrNull(1).orEmpty().split(Regex("""\s+""")).filter { it.contains('=') }.take(8)) {
                    val value = option.substringAfter('=')
                    fun factor() = number(value)?.coerceIn(0.05, 8.0)
                    when (option.substringBefore('=').lowercase()) {
                        "farbe", "color" -> TONES[value.lowercase()]?.let { json.put("tone", it) }
                        "gross", "groß", "größe", "groesse" -> factor()?.let { scale.fill(it); scaled = true }
                        "hoch", "höhe", "hoehe" -> factor()?.let { scale[1] = it; scaled = true; grounded = true }
                        "breit", "breite" -> factor()?.let { scale[0] = it; scaled = true }
                        "tief", "tiefe" -> factor()?.let { scale[2] = it; scaled = true }
                        "weg", "verschiebe" -> numbers(value.replace(',', ' ')).takeIf { it.size == 3 }?.let { json.put("move", triple(it)) }
                        "blass", "sichtbar" -> number(value)?.let { json.put("fade", it.coerceIn(0.0, 1.0)) }
                    }
                }
                if (scaled) json.put("scale", JSONArray().put(scale[0]).put(scale[1]).put(scale[2])).put("grounded", grounded)
                if (json.length() <= 2) return null
                json
            }
            else -> null
        }?.toString()
    }

    /** The names of the parts of a scene's [wire]. */
    fun ids(wire: String): List<String> = parts(wire).map { it.first }

    /**
     * What a model with a large context is told about the hologram that still stands from the turn before: its
     * title and its parts by name, so that the answer can go on with it instead of building it again.
     */
    fun standingNote(wire: String): String? {
        val parts = parts(wire).takeIf { it.isNotEmpty() } ?: return null
        val title = runCatching { JSONObject(wire).optString("title") }.getOrDefault("")
        return "HOLOGRAMM IM RAUM: Dein Hologramm" + (if (title.isEmpty()) "" else " „$title“") + " steht noch, mit den Teilen " +
            parts.joinToString(", ") { (id, label) -> if (label.isEmpty() || label.equals(id, ignoreCase = true)) id else "$id ($label)" } +
            ". Gehört deine Antwort dazu, dann baue es nicht neu, sondern steuere es mit ZEIGE, BLICK, ZERLEGE, " +
            "ZUSAMMEN, EFFEKT und WANDLE weiter. Ohne einen solchen Schritt und ohne neues Hologramm wird es " +
            "ausgeblendet. Für ein anderes Thema oder mehr Einzelheiten baust du ein neues.\n"
    }

    /** The owner tapped a part of the hologram twice: his question about it, in his words. */
    fun question(title: String, label: String): String =
        if (title.isEmpty()) "Erkläre mir im Hologramm das Teil „$label“ genauer."
        else "Erkläre mir im Hologramm „$title“ das Teil „$label“ genauer."

    private fun parts(wire: String): List<Pair<String, String>> {
        val list = runCatching { JSONObject(wire).optJSONArray("parts") }.getOrNull() ?: return emptyList()
        return (0 until list.length()).mapNotNull { list.optJSONObject(it) }
            .mapNotNull { part -> name(part.optString("id"))?.let { it to part.optString("label") } }
    }

    private fun name(text: String): String? = text.trim().lowercase().takeIf { NAME.matches(it) }

    private fun axis(text: String): String? = text.trim().lowercase().takeIf { it == "x" || it == "y" || it == "z" }

    private fun number(text: String?): Double? = text?.let { NUMBER.find(it)?.value?.toDoubleOrNull() }?.takeIf { it.isFinite() }

    /**
     * The numbers of [text] in order. A comma tight between two digits is a decimal comma ("0,5 0,8 0") as soon as
     * the numbers are also set apart by spaces; where tight commas are the only thing between them ("1,2,3"), they
     * set them apart.
     */
    private fun numbers(text: String): List<Double> {
        val source = if (DECIMAL_COMMA.containsMatchIn(text) && SPACED.containsMatchIn(text)) text.replace(DECIMAL_COMMA, ".") else text
        return NUMBER.findAll(source).mapNotNull { it.value.toDoubleOrNull() }.filter { it.isFinite() }
            .map { it.coerceIn(-LIMIT, LIMIT) }.take(MAX_NUMBERS).toList()
    }

    private fun triple(values: List<Double>): JSONArray =
        JSONArray().put(round(values.getOrElse(0) { 0.0 })).put(round(values.getOrElse(1) { 0.0 })).put(round(values.getOrElse(2) { 0.0 }))

    private fun size(value: Double): Double = round(kotlin.math.abs(value).coerceIn(0.0, LIMIT))

    private fun round(value: Double): Double = Math.round(value * 10000.0) / 10000.0

    private fun plain(text: String, max: Int): String {
        val clean = text.replace("**", "").replace("`", "").filter { !it.isISOControl() }.trim()
        if (clean.length <= max) return clean
        var end = max - 1
        if (end > 0 && clean[end - 1].isHighSurrogate()) end--
        return clean.substring(0, end) + "…"
    }

    private const val LIMIT = 100000.0
}
