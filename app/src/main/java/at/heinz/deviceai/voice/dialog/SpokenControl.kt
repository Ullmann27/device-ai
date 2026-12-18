package at.heinz.deviceai.voice.dialog

import java.util.Locale

/**
 * Spoken control words of the dialogue itself: stop the answer, end the conversation, rest, give me time.
 *
 * Strict and rejecting, like the existing parsers ([at.heinz.deviceai.cognitive.ContinuousConversationMode.command]
 * and [at.heinz.deviceai.voice.VoiceCommands]): only a WHOLE short utterance counts, optionally with a courtesy word
 * or the assistant's name in front. "Stopp die Musik", "Pausiere das Video", "Warte auf den Bus" stay ordinary
 * requests for other areas. Text analysis only: it starts, sends and grants nothing.
 *
 * Difference to today, on purpose: the existing mode knows one STOP for everything and one PAUSE. Here "Stopp"
 * ends the answer but keeps the conversation ([Control.HALT]), "Gespräch beenden" ends it ([Control.END]),
 * "Pause" rests it ([Control.REST]) and "Warte" only asks for patience ([Control.WAIT]); today "warte" pauses the
 * mode until the next tap.
 */
object SpokenControl {
    enum class Control {
        /** Stop speaking or working now; the conversation stays open. */
        HALT,
        /** End the conversation. */
        END,
        /** Rest: no listening for requests until the wake word or a tap. */
        REST,
        /** The owner needs time: stay patient, decide nothing yet. */
        WAIT,
    }

    /** Answer to "War das schon alles?" and to a read-back; every question of this package is worded so that
     *  "ja" means [DONE]. */
    enum class Answer {
        /** Yes, that was all / yes, that is right. */
        DONE,
        /** No: more follows, or the read-back was wrong. */
        MORE,
    }

    /** The utterance addressed the assistant by name; [rest] is what followed (may be empty). */
    data class Addressed(val rest: String)

    const val MAX_CHARACTERS = 80
    val DEFAULT_NAMES: Set<String> = setOf("jarvis")

    private val halt = setOf("stopp", "stop", "halt", "halt stopp", "stopp stopp", "sei still", "sei ruhig", "ruhe",
        "hör auf", "aufhören", "das reicht", "es reicht", "danke das reicht")
    private val end = setOf("ende", "beenden", "gespräch beenden", "gespräch stoppen", "gesprächsmodus beenden",
        "gesprächsmodus aus", "beende das gespräch", "schluss", "schluss für heute")
    private val rest = setOf("pause", "mach pause", "gespräch pausieren", "pausiere das gespräch")
    private val wait = setOf("warte", "warte kurz", "kurz warten", "moment", "einen moment", "moment noch", "sekunde",
        "eine sekunde", "augenblick", "einen augenblick", "lass mich überlegen", "lass mich kurz überlegen",
        "ich überlege", "ich überlege noch", "ich muss überlegen", "ich muss kurz überlegen")

    private val done = setOf("ja", "ja das war alles", "das war alles", "das wars", "das war s", "ja das wars",
        "ja das war s", "fertig", "ja fertig", "passt", "ja passt", "genau", "ja genau", "richtig", "ja richtig",
        "stimmt", "ja stimmt", "leg los", "ja leg los", "mach", "ja mach", "ok", "okay", "ja ok", "ja okay")
    private val more = setOf("nein", "nein noch nicht", "noch nicht", "nein warte", "da kommt noch was",
        "es kommt noch was", "ich bin noch nicht fertig", "nicht fertig", "falsch", "nein falsch", "stimmt nicht",
        "nein stimmt nicht", "nicht richtig")

    private val punctuation = Regex("[\\p{Punct}„“”‚‘’«»…–—]")
    private val space = Regex("\\s+")
    private val courtesy = Regex("^(?:bitte |jetzt |und |okay |ok )+|(?: bitte| jetzt| mal)+$")
    private val greeting = setOf("hey", "he", "hallo", "ok", "okay")

    fun parse(text: String, names: Set<String> = DEFAULT_NAMES): Control? {
        val normalized = normalize(text, names) ?: return null
        return when (normalized) {
            in halt -> Control.HALT
            in end -> Control.END
            in rest -> Control.REST
            in wait -> Control.WAIT
            else -> null
        }
    }

    /** Only meaningful right after one of this package's yes/no questions; the caller decides that. */
    fun parseAnswer(text: String, names: Set<String> = DEFAULT_NAMES): Answer? {
        val normalized = normalize(text, names) ?: return null
        return when (normalized) {
            in done -> Answer.DONE
            in more -> Answer.MORE
            // After a question "warte" is an answer too: not yet.
            in wait -> Answer.MORE
            else -> null
        }
    }

    /**
     * Was the assistant addressed by name at the start? Only the unambiguous forms count: the name alone, the name
     * followed by punctuation ("Jarvis, wie spät ist es?"), or a greeting in front ("Hey Jarvis wie spät ist es").
     * "Jarvis ist ein Butler" is a sentence ABOUT the name and is not touched. This reads recognised text; hearing
     * the wake word in audio while the dialogue rests is a separate detector and not part of this function.
     */
    fun addressed(text: String, names: Set<String> = DEFAULT_NAMES): Addressed? {
        if (text.length > DialogTiming.MAX_PIECE_CHARACTERS) return null
        val trimmed = text.trim()
        for (name in cleanNames(names)) {
            val match = Regex("(?iu)^(?:(hey|he|hallo|ok|okay)[\\s,]+)?" + Regex.escape(name) +
                "(?![\\p{L}\\p{N}])([\\s,.:;!?–—…-]*)(.*)$", RegexOption.DOT_MATCHES_ALL).find(trimmed) ?: continue
            val greeted = match.groupValues[1].isNotEmpty()
            val separator = match.groupValues[2]
            val rest = match.groupValues[3].trim()
            val punctuated = separator.any { !it.isWhitespace() }
            if (rest.isEmpty() || greeted || punctuated) return Addressed(rest)
        }
        return null
    }

    private fun cleanNames(names: Set<String>): List<String> =
        names.asSequence().map { it.lowercase(Locale.GERMAN).trim() }
            .filter { it.length in 2..24 && it.all { c -> c.isLetter() } }.distinct().sortedByDescending { it.length }
            .take(MAX_NAMES).toList()

    /** Lower case, no punctuation, single spaces, without name and courtesy words; null when it cannot be a control. */
    private fun normalize(text: String, names: Set<String>): String? {
        if (text.length > MAX_CHARACTERS) return null
        var normalized = text.lowercase(Locale.GERMAN).replace(punctuation, " ").replace(space, " ").trim()
        if (normalized.isEmpty()) return null
        val words = normalized.split(' ')
        val cleaned = cleanNames(names)
        // "jarvis stopp", "hey jarvis stopp" – but never the name alone (that is an address, not a control).
        val skip = when {
            words.size >= 2 && words[0] in cleaned -> 1
            words.size >= 3 && words[0] in greeting && words[1] in cleaned -> 2
            else -> 0
        }
        if (skip > 0) normalized = words.drop(skip).joinToString(" ")
        normalized = normalized.replace(courtesy, "").trim()
        return normalized.takeIf { it.isNotEmpty() }
    }

    private const val MAX_NAMES = 4
}
