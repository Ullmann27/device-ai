package at.heinz.deviceai.legal.casefile

/**
 * What the owner wants of the case file, read from one sentence. Pure and rejecting: a sentence is taken only when it
 * is clearly about a case file built from the papers of this conversation – anything else (a theatre act, „Akte X“,
 * a timeline of history, a quotation of a poet, „Hol den Akt aus JustizOnline“) is not.
 *
 * Four of the wishes work with a closed vocabulary: every word of the sentence must be a word of the wish, of the
 * papers or a filler word; one word more and the sentence belongs to someone else. The quote check takes the passage
 * itself from the sentence, as said or typed.
 *
 * [CaseFileWish.explicit]: the sentence names the case file or the papers („in der Akte“, „aus den Dokumenten“). A
 * bare wish („Mach eine Zeitleiste“) is only the case file's when this conversation has papers – the lane decides
 * that, the sentence alone cannot.
 */
internal sealed interface CaseFileWish {
    val explicit: Boolean

    /** „Leg eine Akte aus den Dokumenten an“, „Werte die Akte aus“. */
    data class Build(override val explicit: Boolean = true) : CaseFileWish

    /** „Zeig mir die Akte“, „Fass die Akte zusammen“. */
    data class Overview(override val explicit: Boolean = true) : CaseFileWish

    /** „Zeig mir die Widersprüche“, „Gibt es Widersprüche in der Akte?“. */
    data class Contradictions(override val explicit: Boolean) : CaseFileWish

    /** „Mach eine Zeitleiste“, „Zeitleiste der Akte“. */
    data class Timeline(override val explicit: Boolean) : CaseFileWish

    /** „Prüf dieses Zitat: …“; [quote] null: the passage was not said yet. */
    data class Quote(val quote: String?, override val explicit: Boolean) : CaseFileWish
}

internal object CaseFileWishes {
    /** Longer sentences are not read: a passage to check is at most [QuoteVerifier.MAX_QUOTE] characters. */
    private const val MAX_SENTENCE = 2_400

    fun parse(utterance: String?, assistantName: String? = null): CaseFileWish? {
        val raw = utterance?.trim().orEmpty()
        if (raw.isEmpty() || raw.length > MAX_SENTENCE) return null
        val sentence = withoutAddress(raw, assistantName)
        quote(sentence)?.let { return it }
        // A passage is no part of the other wishes: from here on, quotation marks mean another subject.
        if (QUOTE_MARKS.any { it in sentence }) return null
        val words = words(sentence)
        if (words.isEmpty() || words.size > 24) return null
        // „Was sind Widersprüche?“ asks what the word means, not what the papers hold.
        if (words.size >= 2 && words[0] == "was" && words[1] in setOf("ist", "sind", "bedeutet", "heißt", "heisst") &&
            words.none { it in CASE_WORDS || it in FILE_NOUNS }) return null
        // „Wie mache ich eine Zeitleiste?“ asks how to do it; only a named file or paper makes it a wish of this area.
        if (words[0] == "wie" && "ich" in words && words.none { it in CASE_WORDS || it in FILE_NOUNS }) return null
        return build(words) ?: overview(words) ?: contradictions(words) ?: timeline(words)
    }

    /**
     * The passage of an answer to „Welches Zitat soll ich prüfen?“, or null when the answer is no passage: shorter
     * than a passage can be, or – without quotation marks – a question of its own („Wie spät ist es?“).
     */
    fun passage(answer: String?): String? {
        val raw = answer?.trim().orEmpty()
        if (raw.isEmpty() || raw.length > QuoteVerifier.MAX_QUOTE * 4) return null
        val said = Regex("""^(?:das\s+)?zitat\s*(?:lautet|ist)?\s*[:,]?\s*""", RegexOption.IGNORE_CASE).replace(raw, "")
        if (quoted(said) == null && said.trimEnd().endsWith("?")) return null
        return passageOf(said)?.takeIf { QuoteVerifier.canonical(it).length >= QuoteVerifier.MIN_QUOTE }
    }

    // ── The case file ────────────────────────────────────────────────────────────────────────────────────────────

    private fun build(words: List<String>): CaseFileWish? {
        if (words.none { it in FILE_NOUNS }) return null
        val verb = words.firstOrNull { it in BUILD_VERBS } ?: return null
        // „Werte … aus“ and „Leg … an“ need their particle; „aus den Dokumenten“ alone builds nothing.
        if (verb in setOf("werte", "wert") && "aus" !in words) return null
        if (verb in setOf("leg", "lege") && "an" !in words) return null
        if (!words.all { it in FILE_NOUNS || it in BUILD_VERBS || it in BUILD_PARTICLES || it in CASE_WORDS || it in FILLER }) return null
        return CaseFileWish.Build()
    }

    private fun overview(words: List<String>): CaseFileWish? {
        if (words.none { it in FILE_NOUNS }) return null
        val asks = words.any { it in OVERVIEW_VERBS } || (words.contains("steht") && words.contains("was")) ||
            (words.contains("sieht") && words.contains("aus"))
        if (!asks) return null
        if (!words.all { it in FILE_NOUNS || it in OVERVIEW_VERBS || it in ASK_WORDS || it in FILLER }) return null
        return CaseFileWish.Overview()
    }

    private fun contradictions(words: List<String>): CaseFileWish? {
        val noun = words.any { it in CONTRADICTION_NOUNS }
        val verb = words.contains("sich") && words.any { it in CONTRADICTION_VERBS } || words.any { it in CONFRONT_VERBS }
        if (!noun && !verb) return null
        if (words.none { it in ASK_WORDS || it in SHOW_VERBS || it in CONFRONT_VERBS || it in CONTRADICTION_VERBS }) return null
        if (!words.all { it in CONTRADICTION_NOUNS || it in CONTRADICTION_VERBS || it in CONFRONT_VERBS || it in SHOW_VERBS ||
                it in ASK_WORDS || it in CASE_WORDS || it in FILE_NOUNS || it in FILLER }) return null
        // „Stell die Aussagen gegenüber“ names what it compares; a bare „gegenüberstellen“ compares nothing known.
        val explicit = words.any { it in CASE_WORDS || it in FILE_NOUNS }
        if (!noun && !explicit) return null
        return CaseFileWish.Contradictions(explicit)
    }

    private fun timeline(words: List<String>): CaseFileWish? {
        if (words.none { it in TIMELINE_NOUNS }) return null
        if (words.none { it in SHOW_VERBS || it in BUILD_VERBS || it in ASK_WORDS }) return null
        if (!words.all { it in TIMELINE_NOUNS || it in SHOW_VERBS || it in BUILD_VERBS || it in BUILD_PARTICLES || it in ASK_WORDS ||
                it in CASE_WORDS || it in FILE_NOUNS || it in EVENT_WORDS || it in FILLER }) return null
        return CaseFileWish.Timeline(words.any { it in CASE_WORDS || it in FILE_NOUNS })
    }

    // ── The quote check ──────────────────────────────────────────────────────────────────────────────────────────

    private const val CHECK = """(?:prüf|prüfe|pruef|pruefe|überprüf|überprüfe|ueberpruef|ueberpruefe|kontrollier|kontrolliere|check|checke)"""
    private const val CHECKING = """(?:prüfen|pruefen|überprüfen|ueberpruefen|kontrollieren|checken)"""
    private const val SOFT = """(?:\s+(?:mir|mal|bitte|doch|kurz|noch|nochmal))*"""
    private const val PLACE = """(?:akte|akten|akt|gerichtsakt|gerichtsakte|dokument|dokumente|dokumenten|pdf|pdfs|schriftstück|schriftstücke|""" +
        """schriftstücken|schriftsatz|schriftsätzen|unterlagen|klage|klagebeantwortung|protokoll|urteil|beschluss|gutachten|beilage|beilagen|papieren)"""
    private const val ARTICLE = """(?:den|der|dem|die|das|einem|einer|meinen|meiner|diesen|dieser|allen|unseren|unserer)"""
    private const val HOW = """(?:(?:so|genau|wirklich|tatsächlich|wörtlich|woertlich|wortgleich|wortwörtlich|exakt)\s+)*"""
    private val OPTIONS = setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)

    /** „Prüf (mal) dieses Zitat: …“ */
    private val CHECK_QUOTE = Regex("""^$CHECK$SOFT\s+(?:dieses|das|folgendes|mein|meines|dies|ein|eine|den|die)?\s*zitat\b(.*)$""", OPTIONS)
    /** „(Kannst du) dieses Zitat prüfen: …“ */
    private val QUOTE_CHECKING = Regex("""^(?:dieses|das|folgendes|mein|ein)\s+zitat$SOFT\s+$CHECKING\b(.*)$""", OPTIONS)
    /** „Prüf, ob „…“ wörtlich in der Klage steht.“ */
    private val CHECK_WHETHER = Regex("""^$CHECK$SOFT\s*,?\s+ob\s+(.+?)\s+$HOW(?:in|im)\s+(?:$ARTICLE\s+)?(?:\S+\s+)?$PLACE\b.*?\s(?:steht|vorkommt|stehen)\s*[.?!]*$""", OPTIONS)
    /** „Steht „…“ wörtlich in den Dokumenten?“ */
    private val STANDS = Regex("""^(?:steht|stand)\s+(.+?)\s+$HOW(?:in|im)\s+(?:$ARTICLE\s+)?(?:\S+\s+)?$PLACE\b[^"„“”»«]*$""", OPTIONS)
    /** „Wo steht „…“ (in der Akte)?“ */
    private val WHERE = Regex("""^wo\s+(?:genau\s+)?steht\s+(.+?)(\s+(?:in|im)\s+(?:$ARTICLE\s+)?(?:\S+\s+)?$PLACE\b[^"„“”»«]*)?\s*[?.!]*$""", OPTIONS)
    /** „Such die Fundstelle für „…““ */
    private val FIND_PLACE = Regex("""^(?:such|suche|finde|find|zeig|zeige|nenn|nenne|gib)$SOFT\s+(?:die\s+)?fundstellen?\s+(?:für|fuer|von|zu|zum|zur|des|der)\s+(.+)$""", OPTIONS)
    private val EXPLICIT_PLACE = Regex("""\b$PLACE\b|wörtlich|woertlich|wortgleich|wortwörtlich|fundstelle""", RegexOption.IGNORE_CASE)
    /** „Prüf das Zitat in der Klage: …“ – a place before the passage. */
    private val LEADING_PLACE = Regex("""^(?:in|im|aus|gegen)\s+(?:$ARTICLE\s+)?(?:\S+\s+)?$PLACE\b\s*[:,]?\s*""", RegexOption.IGNORE_CASE)
    /** „… in der Klage“ at the end of an unquoted passage: where to look, not what to find. */
    private val TRAILING_PLACE = Regex("""\s+$HOW(?:in|im|aus)\s+(?:$ARTICLE\s+)?$PLACE\s*[?.!]*$""", RegexOption.IGNORE_CASE)
    /** Who said it, where it comes from: a question about the world, not about the papers. */
    private val ATTRIBUTION = Regex("""^(?:von|vom|aus\s+dem\s+(?:internet|netz|film|buch|lied)|des\s+tages|eines|einer)\b""", RegexOption.IGNORE_CASE)
    private val ORIGIN_QUESTION = Regex("""\b(?:stammt|stammen|gesagt|zugeschrieben|echt|authentisch|urheber|autor)\b""", RegexOption.IGNORE_CASE)

    private fun quote(sentence: String): CaseFileWish? {
        (CHECK_QUOTE.matchEntire(sentence) ?: QUOTE_CHECKING.matchEntire(sentence))?.let { match ->
            var rest = match.groupValues[1].trim().trimStart(':', ',', '-', '–', ' ').trim()
            if (QUOTE_MARKS.none { rest.startsWith(it) } && ATTRIBUTION.containsMatchIn(rest)) return null
            if (ORIGIN_QUESTION.containsMatchIn(withoutQuoted(rest))) return null
            val explicit = EXPLICIT_PLACE.containsMatchIn(withoutQuoted(rest))
            LEADING_PLACE.find(rest)?.let { place -> rest = rest.substring(place.range.last + 1).trim() }
            if (rest.none { it.isLetterOrDigit() }) return CaseFileWish.Quote(null, explicit)
            return passageOf(rest)?.let { CaseFileWish.Quote(it, explicit) }
        }
        CHECK_WHETHER.matchEntire(sentence)?.let { match ->
            if (ORIGIN_QUESTION.containsMatchIn(withoutQuoted(match.groupValues[1]))) return null
            return passageOf(match.groupValues[1])?.let { CaseFileWish.Quote(it, explicit = true) }
        }
        STANDS.matchEntire(sentence)?.let { match ->
            return passageOf(match.groupValues[1])?.let { CaseFileWish.Quote(it, explicit = true) }
        }
        FIND_PLACE.matchEntire(sentence)?.let { match ->
            return passageOf(match.groupValues[1])?.let { CaseFileWish.Quote(it, explicit = true) }
        }
        WHERE.matchEntire(sentence)?.let { match ->
            val said = match.groupValues[1].trim()
            val named = match.groupValues[2].isNotBlank()
            // „Wo steht mein Auto?“ is no passage: without quotation marks only a named paper makes it one.
            if (!named && QUOTE_MARKS.none { said.startsWith(it) }) return null
            return passageOf(said)?.let { CaseFileWish.Quote(it, explicit = named) }
        }
        return null
    }

    /**
     * The passage as said: inside the first pair of quotation marks, or – unquoted – the words without the sentence's
     * end and without a trailing „in der Klage“.
     */
    private fun passageOf(text: String): String? {
        val trimmed = text.trim()
        val passage = quoted(trimmed) ?: trimmed.replace(TRAILING_PLACE, "").trimEnd('?', '!', '.', ' ').trim()
        return passage.takeIf { usable(it) }
    }

    private fun usable(passage: String): Boolean {
        if (passage.length > QuoteVerifier.MAX_QUOTE * 4) return false
        val words = passage.split(Regex("\\s+")).count { word -> word.any { it.isLetterOrDigit() } }
        return words >= QuoteVerifier.MIN_WORDS
    }

    private val PAIRS = listOf("„" to "“", "„" to "”", "“" to "”", "\"" to "\"", "»" to "«", "«" to "»", "‚" to "‘")
    private val QUOTE_MARKS = listOf("„", "“", "”", "\"", "»", "«")

    /** The text inside the first pair of quotation marks of [text], or null when there is none. */
    private fun quoted(text: String): String? {
        var best: Pair<Int, String>? = null
        for ((open, close) in PAIRS) {
            val start = text.indexOf(open)
            if (start < 0) continue
            val end = text.indexOf(close, start + open.length)
            if (end <= start + open.length) continue
            if (best == null || start < best.first) best = start to text.substring(start + open.length, end).trim()
        }
        return best?.second
    }

    private fun withoutQuoted(text: String): String {
        var out = text
        for ((open, close) in PAIRS) out = out.replace(Regex(Regex.escape(open) + ".*?" + Regex.escape(close)), " ")
        return out
    }

    // ── Words ────────────────────────────────────────────────────────────────────────────────────────────────────

    private val LEADING = Regex("""^(?:(?:hey|hallo|ok|okay|also|so|und|dann|jetzt|bitte|na)\b[,!.]?\s*)+""", RegexOption.IGNORE_CASE)
    private val POLITE = Regex("""^(?:(?:kannst|könntest|koenntest|würdest|wuerdest)\s+du\s+(?:mir\s+)?(?:bitte\s+)?(?:mal\s+)?|""" +
        """ich\s+(?:möchte|moechte|will|hätte|haette)\s+(?:gerne?\s+)?)""", RegexOption.IGNORE_CASE)

    private fun withoutAddress(text: String, assistantName: String?): String {
        var out = text.trim()
        repeat(2) {
            out = out.replace(LEADING, "").trim()
            if (!assistantName.isNullOrBlank()) {
                val name = Regex("""^${Regex.escape(assistantName.trim())}\b[,:!]?\s*""", RegexOption.IGNORE_CASE)
                out = out.replace(name, "").trim()
            }
        }
        return out.replace(POLITE, "").trim()
    }

    private fun words(text: String): List<String> =
        text.lowercase().split(Regex("""[^\p{L}\p{N}§]+""")).filter { it.isNotEmpty() }

    private val FILE_NOUNS = setOf("akte", "akten", "akt", "gerichtsakt", "gerichtsakte", "gerichtsakten", "fallakte", "prozessakt",
        "prozessakte", "verfahrensakt", "verfahrensakte")
    private val BUILD_VERBS = setOf("leg", "lege", "anlegen", "mach", "mache", "erstell", "erstelle", "erstellen", "bilde", "bild",
        "bilden", "bau", "baue", "bauen", "stell", "stelle", "zusammenstellen", "werte", "wert", "auswerten")
    private val BUILD_PARTICLES = setOf("an", "zusammen", "auf", "aus")
    private val OVERVIEW_VERBS = setOf("zeig", "zeige", "zeigen", "fass", "fasse", "zusammen", "zusammenfassen", "überblick",
        "ueberblick", "übersicht", "uebersicht", "gib", "lies", "sag")
    private val CASE_WORDS = setOf("dokument", "dokumente", "dokumenten", "pdf", "pdfs", "schriftstück", "schriftstücke",
        "schriftstücken", "schriftstueck", "schriftstuecke", "schriftstuecken", "schriftsatz", "schriftsätze", "schriftsätzen",
        "schriftsaetze", "schriftsaetzen", "unterlagen", "papiere", "papieren", "verfahren", "verfahrens", "aussage", "aussagen",
        "vorbringen", "partei", "parteien", "klage", "klagebeantwortung", "protokoll", "protokolle", "protokollen",
        "zeugenaussage", "zeugenaussagen", "gutachten", "beilage", "beilagen", "sachverhalt", "sachverhalts", "stellen")
    private val CONTRADICTION_NOUNS = setOf("widerspruch", "widersprüche", "widersprueche", "widersprüchen", "widerspruechen",
        "widerspruchsanalyse", "gegenüberstellung", "gegenueberstellung", "widersprüchlichkeiten", "unstimmigkeiten")
    private val CONTRADICTION_VERBS = setOf("widersprechen", "widerspricht")
    private val CONFRONT_VERBS = setOf("gegenüberstellen", "gegenueberstellen", "gegenüber", "gegenueber")
    private val SHOW_VERBS = setOf("zeig", "zeige", "zeigen", "nenn", "nenne", "gib", "liste", "list", "such", "suche", "find",
        "finde", "mach", "mache", "erstell", "erstelle", "analysier", "analysiere", "prüf", "prüfe", "pruef", "pruefe", "stell",
        "stelle", "bau", "baue", "bilde", "sag", "lies", "fass", "fasse")
    private val ASK_WORDS = setOf("welche", "welcher", "gibt", "es", "wo", "sind", "stehen", "steht", "was", "wie", "viele",
        "hat", "haben", "gibts", "sieht", "aus", "denn", "sich")
    private val TIMELINE_NOUNS = setOf("zeitleiste", "zeitachse", "zeitstrahl", "zeittafel", "chronologie")
    private val EVENT_WORDS = setOf("ereignisse", "ereignissen", "geschehens", "ablaufs", "abläufe")
    private val FILLER = setOf("mir", "uns", "bitte", "mal", "doch", "jetzt", "nun", "gleich", "noch", "auch", "einmal", "kurz",
        "nochmal", "neu", "neue", "neuen", "eine", "einen", "ein", "einer", "die", "der", "das", "den", "dem", "des", "diese",
        "diesen", "dieser", "dieses", "alle", "allen", "aller", "beiden", "beide", "zwei", "drei", "vier", "fünf", "fuenf",
        "sechs", "von", "vom", "zu", "zum", "zur", "für", "fuer", "über", "ueber", "mit", "in", "im", "bei", "zwischen",
        "daraus", "davon", "dazu", "darin", "dort", "gelesenen", "gelesene", "geöffneten", "geoeffneten", "geöffnete",
        "offenen", "bisherigen", "sitzung", "hier", "meine", "meinen", "meiner", "unsere", "unseren", "unserer", "kannst",
        "könntest", "koenntest", "würdest", "wuerdest", "du", "ich", "möchte", "moechte", "will", "hätte", "haette", "gern",
        "gerne", "und", "so", "wieder", "ganze", "ganzen", "zusammen", "nach")
}
