package at.heinz.deviceai.voice.dialog

import at.heinz.deviceai.voice.VoiceCommands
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
 *
 * "Sprich lauter"/"Sprich leiser" ([Control.LOUDER], [Control.QUIETER]) name the speaking and mean the assistant's
 * own voice. A bare "lauter" is NOT taken: right after "Schalte den Fernseher ein" it is the television's (smarthome
 * follow-up); "Mach die Musik lauter", "Fernseher leiser", "Musik weiter", "spiel weiter" name what is meant and stay
 * with the media, home and car areas. "Weiter" is no control of the dialogue either: it is a request for the normal
 * path, which resumes the interrupted reply ([at.heinz.deviceai.voice.VoiceCommands]); [resumes] only tells the
 * dialogue that such a whole utterance needs no thinking pause.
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
        /** Speak louder. */
        LOUDER,
        /** Speak more quietly. */
        QUIETER,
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
    // Only forms that name the speaking: a bare „lauter“ right after „Schalte den Fernseher ein“ is the television's
    // (smarthome follow-up), „Mach die Musik lauter“ is the media area's.
    private val louder = setOf("sprich lauter", "rede lauter", "red lauter", "lauter sprechen", "lauter reden",
        "sprich etwas lauter", "sprich ein bisschen lauter", "sprich ein wenig lauter", "sprich mal lauter",
        "sprich noch lauter", "sprich noch etwas lauter", "kannst du lauter sprechen", "kannst du etwas lauter sprechen",
        "sprich bitte lauter", "sprich bitte etwas lauter", "rede bitte lauter", "kannst du bitte lauter sprechen",
        "ich hör dich nicht", "ich höre dich nicht", "ich hör dich kaum", "ich höre dich kaum",
        "ich kann dich nicht hören", "ich kann dich kaum hören")
    private val quieter = setOf("sprich leiser", "rede leiser", "red leiser", "leiser sprechen", "leiser reden",
        "sprich etwas leiser", "sprich ein bisschen leiser", "sprich ein wenig leiser", "sprich mal leiser",
        "sprich noch leiser", "sprich noch etwas leiser", "kannst du leiser sprechen", "kannst du etwas leiser sprechen",
        "sprich bitte leiser", "sprich bitte etwas leiser", "rede bitte leiser", "kannst du bitte leiser sprechen",
        "sprich nicht so laut", "du bist zu laut", "du sprichst zu laut")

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
            in louder -> Control.LOUDER
            in quieter -> Control.QUIETER
            else -> null
        }
    }

    /**
     * The whole utterance is "weiter" in exactly the words of [VoiceCommands] ("weiter", "sprich weiter", "lies
     * weiter" …), optionally with a courtesy word or the name in front. Not a control: the normal path carries it out.
     */
    fun resumes(text: String, names: Set<String> = DEFAULT_NAMES): Boolean =
        normalize(text, names)?.let { it in VoiceCommands.resumePhrases } == true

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

    /**
     * The utterance in the form the controls compare (lower case, no punctuation, without the name and courtesy words
     * in front or behind); null when it cannot be a control. For a caller that checks a word list of its own the same
     * way ([at.heinz.deviceai.voice.DialogSideJobStop]).
     */
    fun normalized(text: String, names: Set<String> = DEFAULT_NAMES): String? = normalize(text, names)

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
