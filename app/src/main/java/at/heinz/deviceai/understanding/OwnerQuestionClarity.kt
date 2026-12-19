package at.heinz.deviceai.understanding

import java.util.Locale

/**
 * Result of judging whether an owner question is specific enough to answer well.
 *
 * Owner wish (Gebiet "verstehen"): when a question is very wide ("wie funktioniert ein Auto" -> Lack oder
 * Antrieb?) the assistant must NOT silently guess. It either asks ONE short question back, or states the single
 * assumption it is going to answer under. This type carries exactly that decision; it performs no side effect.
 */
sealed interface QuestionClarity {
    /** Specific enough, a command, or not a broad explanation question at all: answer as usual. */
    object Clear : QuestionClarity

    /** Ask the owner this one short question before answering. Always a single question mark. */
    data class AskBack(val question: String) : QuestionClarity

    /** Answer, but say this assumption out loud first. Never a question. */
    data class Assume(val spokenAssumption: String) : QuestionClarity
}

/**
 * A wide question that is worth one short question back, with the two sides the question offers. Produced only by
 * [OwnerQuestionClarity.wideQuestion]; [OwnerClarityDialogue] keeps it until the owner's next turn.
 */
data class WideQuestion(
    /** The topic in the nominative ("Auto"). */
    val topic: String,
    /** The one short question back. Exactly one question mark. */
    val askBack: String,
    /** The first side as the question offers it ("den Antrieb (Motor, Getriebe)"). */
    val sideA: String,
    /** The second side as the question offers it. */
    val sideB: String,
    /** Words of an answer that pick the first side. */
    val keysA: Set<String>,
    /** Words of an answer that pick the second side. */
    val keysB: Set<String>,
    /** Words that narrow the topic in any other way (an answer may name one of them). */
    val facets: Set<String>
) {
    /** Said instead of asking when the app may not ask now: what it answers under. Never a question. */
    val overview: String
        get() = "Ich gebe dir zuerst einen kurzen Überblick über beides — $sideA und $sideB. " +
            "Sag Bescheid, wenn du eines genauer willst."

    /** The clarification that stands behind the original question when the answer covers both sides. */
    val overviewClarification: String
        get() = "bitte als kurzer Überblick über beides: $sideA und $sideB"
}

/**
 * Detects a narrow, well-defined kind of under-specification only: a general "how does X work / explain X"
 * question about a broad everyday topic that has several clearly different facets, where the owner named none
 * of them. Everything else stays [QuestionClarity.Clear].
 *
 * Deliberately conservative so the assistant does not pester:
 *  - a command ("Öffne WhatsApp") carries no explanation frame and is Clear;
 *  - a topic that is not in the small starter taxonomy is Clear;
 *  - a question that already names a facet ("wie funktioniert der Motor vom Auto") is Clear;
 *  - a question with any other content word ("mein Auto", "Autos in Österreich", "kurz", "allgemein") is Clear:
 *    only the bare frame, articles, fillers, the topic and the assistant's name may stand in it;
 *  - definitions ("Was ist KI?") and status questions ("Wie läuft der Computer?") have their own answer and are Clear.
 *
 * Out of scope on purpose (handled by existing components, never duplicated here):
 *  - demonstrative / anaphoric follow-ups ("Was bedeutet das für …", "Wo arbeitet er?") ->
 *    cognitive.LocalConversationFollowUpPolicy;
 *  - deciding whether an explanation needs the web -> cognitive.FreshKnowledgeNeed / PublicKnowledgeTopicRouter.
 *
 * Pure function: no Android, no model, no network, no clock. The taxonomy is a starter set and is meant to be
 * widened later; widening it never changes the decision for an unrelated question.
 */
object OwnerQuestionClarity {
    private const val MAX_LEN = 600
    private const val MAX_FACET_HINT = 40
    /** An answer to the question back is short: a few words, never a new order. */
    private const val MAX_ANSWER_LEN = 80
    private const val MAX_ANSWER_WORDS = 10

    private data class BroadTopic(
        /** Nominative name used in the spoken assumption. */
        val display: String,
        /** Dative phrase used in the ask-back ("einem Auto", "dem Internet"). */
        val inLabel: String,
        /** Singular/plural tokens that name the topic; matched as whole words only. */
        val nouns: Set<String>,
        /** Lower-case multi-word spelling, matched as a substring, or null. */
        val phrase: String?,
        val exampleA: String,
        val exampleB: String,
        /** Words whose presence means the owner already narrowed the topic. */
        val facetWords: Set<String>,
        /** Words of an answer that pick [exampleA]. */
        val keysA: Set<String>,
        /** Words of an answer that pick [exampleB]. */
        val keysB: Set<String>
    )

    private val TOPICS: List<BroadTopic> = listOf(
        BroadTopic(
            display = "Auto", inLabel = "einem Auto",
            nouns = setOf("auto", "autos"),
            phrase = null,
            exampleA = "den Antrieb (Motor, Getriebe)",
            exampleB = "das Äußere (Lack, Karosserie)",
            facetWords = setOf("motor", "motoren", "antrieb", "getriebe", "lack", "lackierung", "farbe",
                "karosserie", "bremse", "bremsen", "reifen", "verbrauch", "sprit", "benzin", "diesel",
                "elektro", "elektroauto", "hybrid", "sicherheit", "airbag", "innenraum", "bedienung",
                "kosten", "preis", "versicherung", "pickerl", "hubraum"),
            keysA = setOf("antrieb", "motor", "motoren", "getriebe", "technik", "mechanik", "technisch", "technische",
                "technischen"),
            keysB = setOf("äußere", "äussere", "außen", "aussen", "lack", "lackierung", "karosserie", "aussehen",
                "optik", "design")
        ),
        BroadTopic(
            display = "Computer", inLabel = "einem Computer",
            nouns = setOf("computer", "computern", "rechner", "pc"),
            phrase = null,
            exampleA = "die Hardware (z. B. Prozessor, Speicher)",
            exampleB = "das Betriebssystem bzw. die Software",
            facetWords = setOf("prozessor", "cpu", "ram", "arbeitsspeicher", "festplatte", "ssd", "grafikkarte",
                "gpu", "betriebssystem", "software", "hardware", "kuehlung", "kühlung", "netzteil", "mainboard",
                "bios", "treiber", "windows", "linux"),
            keysA = setOf("hardware", "prozessor", "cpu", "speicher", "arbeitsspeicher", "ram", "technik", "technisch",
                "technische", "technischen"),
            keysB = setOf("betriebssystem", "software", "programme", "programm", "windows", "linux")
        ),
        BroadTopic(
            display = "Handy", inLabel = "einem Handy",
            nouns = setOf("handy", "handys", "smartphone", "smartphones"),
            phrase = null,
            exampleA = "die Technik (Akku, Prozessor, Display)",
            exampleB = "die Bedienung und die Apps",
            facetWords = setOf("akku", "batterie", "display", "bildschirm", "kamera", "prozessor", "speicher",
                "android", "ios", "mobilfunk", "sim", "apps", "bedienung", "laden"),
            keysA = setOf("technik", "akku", "batterie", "prozessor", "display", "bildschirm", "kamera", "technisch",
                "technische", "technischen"),
            keysB = setOf("bedienung", "apps", "app", "nutzung")
        ),
        BroadTopic(
            display = "Internet", inLabel = "dem Internet",
            nouns = setOf("internet"),
            phrase = null,
            exampleA = "die Technik dahinter (Router, Server, Leitungen)",
            exampleB = "die Nutzung (Browser, Webseiten)",
            facetWords = setOf("router", "wlan", "dns", "server", "provider", "kabel", "glasfaser", "protokoll",
                "browser", "webseite", "webseiten", "website", "leitung", "leitungen", "netzwerk"),
            keysA = setOf("technik", "router", "server", "leitung", "leitungen", "kabel", "glasfaser", "technisch",
                "technische", "technischen"),
            keysB = setOf("nutzung", "browser", "webseite", "webseiten", "website", "surfen")
        ),
        BroadTopic(
            display = "künstliche Intelligenz", inLabel = "künstlicher Intelligenz",
            nouns = setOf("ki"),
            phrase = "künstliche intelligenz",
            exampleA = "das Training (wie ein Modell lernt)",
            exampleB = "die Nutzung im Alltag",
            facetWords = setOf("training", "trainieren", "modell", "modelle", "neuronales", "neuronale", "daten",
                "parameter", "lernen", "gelernt", "inferenz", "prompt"),
            keysA = setOf("training", "trainieren", "lernen", "lernt", "modell", "modelle"),
            keysB = setOf("nutzung", "alltag", "anwendung", "anwendungen")
        )
    )

    private val NON_LETTER = Regex("[^\\p{L}]+")
    private val WS = Regex("\\s+")
    /**
     * A general "how does it work / explain" request, not a command. Applied to the lower-cased utterance, as whole
     * words. Definitions ("was ist") and status questions ("wie läuft", "wie geht") are not in it: they have their
     * own plain answer, so asking back would only pester.
     */
    private val FRAME = Regex(
        "(?<![\\p{L}])(?:wie\\s+funktionier(?:t|en)|wie\\s+arbeite(?:t|n)|erklär(?:e|st|en)?|" +
            "erzähl(?:e|st)?\\s+mir)(?![\\p{L}])"
    )
    /**
     * The only words besides the frame, the topic and the assistant's name a wide question may hold: articles,
     * pronouns of the frame and fillers that do not narrow anything. Any other word is content and makes it Clear.
     */
    private val BARE_WORDS = setOf(
        "wie", "funktioniert", "funktionieren", "arbeitet", "arbeiten",
        "erklär", "erkläre", "erklärst", "erklären", "erzähl", "erzähle", "erzählst",
        "mir", "uns", "mal", "bitte", "doch", "denn", "eigentlich", "überhaupt", "so", "genau", "nochmal",
        "kannst", "könntest", "du", "sag", "sage", "weißt", "weisst",
        "ein", "eine", "einen", "einem", "einer", "eines", "a", "der", "die", "das", "dem", "den", "des",
        "hey", "hallo", "ok", "okay"
    )
    /** Imperatives: a reply with one of these is an order of its own, never the answer to the question back. */
    private val ORDER_VERBS = setOf(
        "ruf", "rufe", "schreib", "schreibe", "schick", "schicke", "sende", "send", "spiel", "spiele", "öffne",
        "oeffne", "zeig", "zeige", "mach", "mache", "schalte", "schalt", "stell", "stelle", "starte", "start",
        "stopp", "stop", "halt", "navigiere", "navigier", "fahr", "fahre", "bring", "lies", "lese", "such", "suche",
        "merk", "merke", "lösch", "lösche", "wähl", "wähle", "leg", "lege", "dreh", "drehe", "pausiere", "pause",
        "programmier", "programmiere", "speicher", "speichere", "fass", "erinnere", "erinner", "kauf", "kaufe",
        "bestell", "bestelle", "buch", "buche", "installier", "installiere", "nimm", "geh", "gehe", "weiter",
        "vergiss", "hör", "höre", "lauter", "leiser", "wechsle", "wechsel", "teile", "teil", "übersetze", "übersetz",
        "prüf", "prüfe", "bereinig", "bereinige", "räum", "räume", "aktivier", "aktiviere", "deaktivier",
        "deaktiviere", "schließ", "schließe", "beend", "beende", "erstell", "erstelle", "zähl", "zähle", "wink",
        "winke", "lad", "lade", "frag", "frage", "check"
    )
    /** Imperatives that are just as often a noun, an adverb or a filler: an order only as the first word. */
    private val ALSO_NOUNS = setOf("start", "stopp", "stop", "halt", "pause", "speicher", "buch", "teil", "teile",
        "wechsel", "dreh", "stell", "stelle", "weiter", "lauter", "leiser", "lade", "frage", "check")
    /** Orders in the infinitive ("Akku prüfen", "WhatsApp öffnen"). */
    private val ORDER_INFINITIVES = setOf("anrufen", "schreiben", "schicken", "senden", "öffnen", "starten", "spielen",
        "abspielen", "zeigen", "suchen", "löschen", "speichern", "installieren", "deinstallieren", "kaufen",
        "bestellen", "buchen", "navigieren", "prüfen", "bereinigen", "aufräumen", "einschalten", "ausschalten",
        "anschalten", "abschalten", "umschalten", "aktivieren", "deaktivieren", "stoppen", "beenden", "programmieren",
        "erinnern", "übersetzen", "vorlesen")
    /** A verb right after these is the owner speaking of himself, not an order ("ich suche eher …"). */
    private val SPEAKERS = setOf("ich", "wir")
    /** A new question is not the answer to the question back. */
    private val QUESTION_WORDS = setOf("wie", "was", "wo", "wann", "warum", "wieso", "weshalb", "wer", "wem", "wen",
        "welche", "welcher", "welches", "welchen", "wohin", "woher", "wozu")
    private val FIRST = setOf("erste", "erstes", "ersten", "ersteres", "erstere")
    private val SECOND = setOf("zweite", "zweites", "zweiten", "letztere", "letzteres", "letzte", "letztes")
    private val BOTH = setOf("beides", "beide", "egal", "allgemein", "überblick", "grob", "grundsätzlich", "alles")
    /** „Nicht das erste“, „beides nicht“: a negated pick is no pick – no guess, the turn keeps its own route. */
    private val NEGATIONS = setOf("nicht", "kein", "keine", "keinen", "keinem", "keiner", "keines", "keins", "weder")

    /**
     * @param utterance the owner's message.
     * @param assumableFacet an optional default facet the caller already has reason to assume (e.g. from the
     *        active task). It is used only when it is itself a facet word of the detected topic; otherwise it is
     *        ignored and the result is an ask-back.
     * @param assistantName the name the owner gave the assistant, so that "Jarvis, wie funktioniert ein Auto?" reads
     *        like the question without it.
     */
    fun assess(utterance: String, assumableFacet: String? = null, assistantName: String? = null): QuestionClarity {
        val wide = wideQuestion(utterance, assistantName) ?: return QuestionClarity.Clear
        val topic = TOPICS.first { it.display == wide.topic }
        val hint = normalizeFacetHint(assumableFacet)
        if (hint != null && matchesFacet(topic, hint)) {
            return QuestionClarity.Assume(
                "Ich gehe beim Thema ${topic.display} vom Bereich \"$hint\" aus " +
                    "— sag Bescheid, wenn du etwas anderes meinst."
            )
        }
        return QuestionClarity.AskBack(wide.askBack)
    }

    /**
     * The wide question in [utterance] with its question back and its two sides, or null when it is not one (then
     * [assess] is [QuestionClarity.Clear]). Pure and deterministic.
     */
    fun wideQuestion(utterance: String, assistantName: String? = null): WideQuestion? {
        val raw = utterance.trim()
        if (raw.isEmpty() || raw.length > MAX_LEN) return null
        val lower = raw.lowercase(Locale.GERMAN)
        if (!FRAME.containsMatchIn(lower)) return null
        val tokens = lower.split(NON_LETTER).filterTo(LinkedHashSet()) { it.isNotEmpty() }
        val topic = TOPICS.firstOrNull { t ->
            t.nouns.any { it in tokens } || (t.phrase != null && lower.contains(t.phrase))
        } ?: return null
        if (hasFacet(topic, tokens)) return null
        val topicWords = topic.nouns + (topic.phrase?.split(' ')?.toSet() ?: emptySet())
        val names = nameTokens(assistantName)
        if (tokens.any { it !in BARE_WORDS && it !in topicWords && it !in names }) return null
        return WideQuestion(
            topic = topic.display,
            askBack = "Bei ${topic.inLabel} — meinst du eher ${topic.exampleA} oder ${topic.exampleB}?",
            sideA = topic.exampleA, sideB = topic.exampleB,
            keysA = topic.keysA, keysB = topic.keysB, facets = topic.facetWords
        )
    }

    /**
     * Reads the owner's [reply] to the question back of [wide]. @return the clarification that goes behind the
     * original question ("gemeint: den Motor"), or null when the reply is not an answer to it: an order, a new
     * question, anything long, or words that pick no side. Pure; the caller drops the question on null.
     *
     * An order is never an answer, wherever its verb stands: first ("Zeig mir den Lack"), after an address or a
     * "bitte" ("Coding-Agent, schreib Tests für die App") or as an infinitive ("Akku prüfen"). Not an order: a word of
     * this question's own sides ("den Speicher"), a word that is mostly a noun or a filler ("der Teil", "halt") further
     * in, and a verb right after "ich"/"wir" ("ich suche eher was zur Technik").
     *
     * A negated pick ("Nicht das erste", "Beides nicht") is no pick: null, never the side it names. A named side or
     * part keeps the owner's own words, negation included ("gemeint: Nicht den Motor, das Äußere").
     */
    fun clarification(wide: WideQuestion, reply: String, assistantName: String? = null): String? {
        val raw = reply.trim().trimEnd('.', '!', '?', ' ').trim()
        if (raw.isEmpty() || raw.length > MAX_ANSWER_LEN || raw.any { it.isISOControl() }) return null
        val names = nameTokens(assistantName)
        val words = raw.lowercase(Locale.GERMAN).split(NON_LETTER).filter { it.isNotEmpty() && it !in names }
        if (words.isEmpty() || words.size > MAX_ANSWER_WORDS) return null
        if (words.first() in ORDER_VERBS || words.first() in ORDER_INFINITIVES || words.first() in QUESTION_WORDS)
            return null
        val own = wide.keysA + wide.keysB + wide.facets
        if (words.withIndex().any { (i, w) ->
                i > 0 && w !in own && words[i - 1] !in SPEAKERS &&
                    ((w in ORDER_VERBS && w !in ALSO_NOUNS) || w in ORDER_INFINITIVES)
            }) return null
        val namesSide = words.any { it in wide.keysA || it in wide.keysB }
        val namesFacet = words.any { w -> w in wide.facets || wide.facets.any { f -> f.length >= 6 && w.contains(f) } }
        val first = words.any { it in FIRST }
        val second = words.any { it in SECOND }
        return when {
            namesSide || namesFacet -> "gemeint: $raw"
            words.any { it in NEGATIONS } -> null
            first && !second -> "gemeint: ${wide.sideA}"
            second && !first -> "gemeint: ${wide.sideB}"
            words.any { it in BOTH } || (first && second) -> wide.overviewClarification
            else -> null
        }
    }

    private fun nameTokens(assistantName: String?): Set<String> =
        assistantName?.lowercase(Locale.GERMAN)?.split(NON_LETTER)?.filterTo(HashSet()) { it.length >= 2 }
            ?: emptySet()

    private fun hasFacet(topic: BroadTopic, tokens: Set<String>): Boolean = tokens.any { token ->
        token in topic.facetWords || topic.facetWords.any { f -> f.length >= 6 && token.contains(f) }
    }

    private fun matchesFacet(topic: BroadTopic, hint: String): Boolean =
        hint.lowercase(Locale.GERMAN).split(NON_LETTER).any { it.isNotEmpty() && it in topic.facetWords }

    private fun normalizeFacetHint(hint: String?): String? {
        if (hint == null) return null
        val clean = hint.filterNot { it.isISOControl() || it == '?' }.replace(WS, " ").trim()
        if (clean.isEmpty()) return null
        return if (clean.length > MAX_FACET_HINT) clean.substring(0, MAX_FACET_HINT).trim() else clean
    }
}
