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
 * Detects a narrow, well-defined kind of under-specification only: a general "how does X work / explain X"
 * question about a broad everyday topic that has several clearly different facets, where the owner named none
 * of them. Everything else stays [QuestionClarity.Clear].
 *
 * Deliberately conservative so the assistant does not pester:
 *  - a command ("Öffne WhatsApp") carries no explanation frame and is Clear;
 *  - a topic that is not in the small starter taxonomy is Clear;
 *  - a question that already names a facet ("wie funktioniert der Motor vom Auto") is Clear.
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
        val facetWords: Set<String>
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
                "kosten", "preis", "versicherung", "pickerl", "hubraum")
        ),
        BroadTopic(
            display = "Computer", inLabel = "einem Computer",
            nouns = setOf("computer", "computern", "rechner", "pc"),
            phrase = null,
            exampleA = "die Hardware (z. B. Prozessor, Speicher)",
            exampleB = "das Betriebssystem bzw. die Software",
            facetWords = setOf("prozessor", "cpu", "ram", "arbeitsspeicher", "festplatte", "ssd", "grafikkarte",
                "gpu", "betriebssystem", "software", "hardware", "kuehlung", "kühlung", "netzteil", "mainboard",
                "bios", "treiber", "windows", "linux")
        ),
        BroadTopic(
            display = "Handy", inLabel = "einem Handy",
            nouns = setOf("handy", "handys", "smartphone", "smartphones"),
            phrase = null,
            exampleA = "die Technik (Akku, Prozessor, Display)",
            exampleB = "die Bedienung und die Apps",
            facetWords = setOf("akku", "batterie", "display", "bildschirm", "kamera", "prozessor", "speicher",
                "android", "ios", "mobilfunk", "sim", "apps", "bedienung", "laden")
        ),
        BroadTopic(
            display = "Internet", inLabel = "dem Internet",
            nouns = setOf("internet"),
            phrase = null,
            exampleA = "die Technik dahinter (Router, Server, Leitungen)",
            exampleB = "die Nutzung (Browser, Webseiten)",
            facetWords = setOf("router", "wlan", "dns", "server", "provider", "kabel", "glasfaser", "protokoll",
                "browser", "webseite", "webseiten", "website", "leitung", "leitungen", "netzwerk")
        ),
        BroadTopic(
            display = "künstliche Intelligenz", inLabel = "künstlicher Intelligenz",
            nouns = setOf("ki"),
            phrase = "künstliche intelligenz",
            exampleA = "das Training (wie ein Modell lernt)",
            exampleB = "die Nutzung im Alltag",
            facetWords = setOf("training", "trainieren", "modell", "modelle", "neuronales", "neuronale", "daten",
                "parameter", "lernen", "gelernt", "inferenz", "prompt")
        )
    )

    private val NON_LETTER = Regex("[^\\p{L}]+")
    private val WS = Regex("\\s+")
    /** A general explanation request, not a command. Applied to the lower-cased utterance. */
    private val FRAME = Regex(
        "(?:wie\\s+funktionier(?:t|en)|wie\\s+arbeitet|wie\\s+arbeiten|wie\\s+läuft|wie\\s+geht|" +
            "wie\\s+macht\\s+man|was\\s+ist|was\\s+sind|erklär(?:e|st)?|erzähl(?:e)?\\s+mir)"
    )

    /**
     * @param utterance the owner's message.
     * @param assumableFacet an optional default facet the caller already has reason to assume (e.g. from the
     *        active task). It is used only when it is itself a facet word of the detected topic; otherwise it is
     *        ignored and the result is an ask-back.
     */
    fun assess(utterance: String, assumableFacet: String? = null): QuestionClarity {
        val raw = utterance.trim()
        if (raw.isEmpty() || raw.length > MAX_LEN) return QuestionClarity.Clear
        val lower = raw.lowercase(Locale.GERMAN)
        if (!FRAME.containsMatchIn(lower)) return QuestionClarity.Clear
        val tokens = lower.split(NON_LETTER).filterTo(HashSet()) { it.isNotEmpty() }
        val topic = TOPICS.firstOrNull { t ->
            t.nouns.any { it in tokens } || (t.phrase != null && lower.contains(t.phrase))
        } ?: return QuestionClarity.Clear
        if (hasFacet(topic, tokens)) return QuestionClarity.Clear

        val hint = normalizeFacetHint(assumableFacet)
        if (hint != null && matchesFacet(topic, hint)) {
            return QuestionClarity.Assume(
                "Ich gehe beim Thema ${topic.display} vom Bereich \"$hint\" aus " +
                    "— sag Bescheid, wenn du etwas anderes meinst."
            )
        }
        return QuestionClarity.AskBack(
            "Bei ${topic.inLabel} — meinst du eher ${topic.exampleA} oder ${topic.exampleB}?"
        )
    }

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
