package at.heinz.deviceai.phone

import at.heinz.deviceai.cognitive.OwnerAppLookupIntent
import at.heinz.deviceai.sending.IndirectSpeech
import at.heinz.deviceai.sending.OwnerSendIntentParser
import java.util.Locale

/** What the owner asked of the phone, as the words alone say it. A wish grants nothing and starts nothing. */
sealed interface PhoneWish {
    data class CallLog(val filter: PhoneCallFilter) : PhoneWish
    data class SmsInbox(val unreadOnly: Boolean) : PhoneWish
    /** Only meaningful while a call rings or runs; whoever asks the recognizer checks that. */
    data class CallControl(val command: PhoneCallCommand) : PhoneWish

    /**
     * „Wähl 0660 1234567“, „Wähl die Nummer von Anna“: exactly one of [name] (the contacts decide who that is) and
     * [number] (already checked) is set. Whether this opens the dialer or places the call after a question is decided
     * by the edition, not by the words. `toString()` is redacted.
     */
    class Dial internal constructor(val name: String?, val number: PhoneNumber?) : PhoneWish {
        override fun toString(): String = "Dial(recipient=" + (if (name != null) "name" else "number") + ")"
    }

    /**
     * An order to write an SMS. At most one of [name], [number] and [unsplit] is set:
     *  - [name]: the recipient as the owner said it („Anna“, „meinem Vater“); the contacts decide who that is.
     *  - [number]: a number he dictated, already checked.
     *  - [unsplit]: recipient and text without anything between them („an Anna ich komme später“); only the contacts
     *    can tell where the name ends (the existing recipient resolver's split does that).
     *  - none: he named nobody yet.
     * [text] is his own wording, or null when he gave none or gave it in a form that cannot be turned into the
     * message without rephrasing – then he is asked. Nothing here was checked as an SMS text yet; [PhoneActions] does
     * that. `toString()` is redacted.
     */
    class SmsWrite internal constructor(
        val name: String?,
        val number: PhoneNumber?,
        val unsplit: String?,
        val text: String?
    ) : PhoneWish {
        override fun toString(): String = "SmsWrite(recipient=" + when {
            name != null -> "name"; number != null -> "number"; unsplit != null -> "unsplit"; else -> "none"
        } + ", text=" + (if (text == null) "none" else "redacted") + ")"
    }
}

/**
 * Recognises a spoken or typed phone order in German. Pure: it reads the words, nothing else. [OwnerPhoneLane] asks it
 * in the area switch before the model; what the order then does is decided there.
 *
 * Fail closed. It accepts ONLY
 *  - the call log („Zeig mir die verpassten Anrufe“, „Wer hat angerufen?“, „Wen habe ich zuletzt angerufen?“),
 *  - reading SMS („Lies mir die neuen SMS vor“, „Habe ich neue SMS?“),
 *  - writing an SMS – an imperative to write or send in front and the word „SMS“ in the order itself
 *    („Schreib Anna eine SMS: Komme später“, „Schick eine SMS an 0660 1234567, dass ich später komme“),
 *  - answering or ending a call, as the whole utterance („Geh ran“, „Leg auf“),
 *  - dialling a number, as the whole utterance („Wähl 0660 1234567“, „Wähle die Nummer von Anna“). A number of fewer
 *    than seven digits only with the word „Nummer“ („Wähl die Nummer 112“): „Wähl die 101“ may mean a TV channel.
 *    „Wähl Anna“ alone is not taken – „wählen“ is also choosing.
 * For the fixed forms the WHOLE utterance must fit; one word more – a time, a sender, a negation – means: not a
 * phone order, the other lanes keep their turn. Nothing is guessed from a part of a sentence.
 *
 * Limit to know about: in „Schreib <recipient> eine SMS …“ the recipient is whatever stands there, apart from the
 * words that can never be a name. Whether it is a person is decided afterwards by the contacts (exactly one match
 * or a question) and by the owner's confirmation, which shows name and number.
 *
 * It does NOT accept, because other lanes own them: „Ruf Anna an“ (the briefing lane opens the dialer), messages on
 * WhatsApp or by mail (the sending lane), „Öffne die SMS-App“ (the app lane), „Lies mir die Nachricht vor“ (the
 * incoming-message dialogue), and everything about music, televisions, stations or volume.
 *
 * Overlap to know about: the existing app-operation lane (OwnerComputerIntentParser) reads „schreib/sende/schicke …
 * per SMS …“ as its own message order and answers that the app is not connected. This recognizer reads the same
 * sentence as an SMS order, so the switch has to ask it first.
 */
object PhoneWishes {
    const val MAX_TEXT = 1_200
    private const val MAX_FIXED = 80
    private const val MAX_NAME_WORDS = 5

    private const val B = "(?![\\p{L}\\p{N}_-])"
    private const val PARTICLES = "(?:(?:bitte|mal|doch|kurz|schnell|einmal|gleich|jetzt|sofort)\\s+)*"
    private const val ARTICLE = "(?:(?:eine|ne|a)\\s+)?(?:kurze\\s+)?"

    private val whitespace = Regex("\\s+")
    private val leadCourtesy = Regex("(?iu)^(?:(?:hey|ok|okay)[,!]?\\s+)?(?:bitte\\s+)?")
    private val courtesyWord = Regex("(?:^|\\s)bitte(?=\\s|$)")

    private val answer = setOf("geh ran", "geh ans telefon", "heb ab", "nimm den anruf an", "anruf annehmen")
    private val end = setOf("leg auf", "auflegen", "beende den anruf", "anruf beenden", "lehn den anruf ab", "anruf ablehnen")

    private const val SHOW = "(?:zeig|zeige|lies|lese|nenn|nenne|sag|sage)\\s+(?:mir\\s+)?$PARTICLES(?:die|meine)\\s+"
    private val callLog: List<Pair<Regex, PhoneCallFilter>> = listOf(
        Regex("$SHOW(?:verpassten|entgangenen)\\s+anrufe(?:\\s+vor)?") to PhoneCallFilter.MISSED,
        Regex("(?:welche|wie\\s+viele)\\s+anrufe\\s+habe?\\s+ich\\s+verpasst") to PhoneCallFilter.MISSED,
        Regex("habe?\\s+ich\\s+(?:einen\\s+anruf|anrufe)\\s+verpasst") to PhoneCallFilter.MISSED,
        Regex("(?:verpasste|entgangene)\\s+anrufe(?:\\s+(?:zeigen|anzeigen|vorlesen))?") to PhoneCallFilter.MISSED,
        Regex("wer\\s+hat\\s+versucht,?\\s+mich\\s+(?:anzurufen|zu\\s+erreichen)") to PhoneCallFilter.MISSED,
        Regex("wer\\s+hat\\s+(?:mich\\s+)?(?:zuletzt\\s+)?angerufen") to PhoneCallFilter.INCOMING,
        Regex("wen\\s+habe?\\s+ich\\s+(?:zuletzt\\s+)?angerufen") to PhoneCallFilter.OUTGOING,
        Regex("$SHOW(?:anrufliste|letzten\\s+anrufe)(?:\\s+vor)?") to PhoneCallFilter.ALL,
        Regex("anrufliste(?:\\s+(?:zeigen|anzeigen|vorlesen))?") to PhoneCallFilter.ALL,
        Regex("mit\\s+wem\\s+habe?\\s+ich\\s+zuletzt\\s+telefoniert") to PhoneCallFilter.ALL)

    /** Each with the number of the group holding the adjective that decides; 0 = never only unread, null = always. */
    private val smsRead: List<Pair<Regex, Int?>> = listOf(
        Regex("(?:zeig|zeige|lies|lese)\\s+(?:mir\\s+)?$PARTICLES(?:die|meine)\\s+(?:(neuen|ungelesenen|letzten|neuesten)\\s+)?sms(?:\\s+vor)?") to 1,
        Regex("(?:welche|was\\s+für)\\s+sms\\s+habe?\\s+ich\\s+(?:bekommen|gekriegt)") to 0,
        Regex("habe?\\s+ich\\s+(?:eine\\s+)?(?:neue|ungelesene)\\s+sms(?:\\s+(?:bekommen|gekriegt))?") to null,
        Regex("(?:neue|ungelesene)\\s+sms(?:\\s+(?:zeigen|anzeigen|vorlesen))?") to null)

    private val verb = Regex("(?iu)^(?:schreib|schreibe|schick|schicke|sende|send)(?![\\p{L}\\p{N}_])\\s+$PARTICLES")
    private val bare = Regex("(?iu)^${ARTICLE}sms$B(?:\\s+an\\s+(.+))?$", RegexOption.DOT_MATCHES_ALL)
    /** „… eine SMS an <tail>“ – the recipient stands behind the word. */
    private val smsFirst = Regex("(?iu)^${ARTICLE}sms$B\\s+an\\s+(.+)$", RegexOption.DOT_MATCHES_ALL)
    private val smsOnly = Regex("(?iu)^${ARTICLE}sms$B\\s*[.!]?$")
    /**
     * „<recipient> per SMS …“ and „<recipient> eine SMS …“ – the recipient stands in front of the word. The article
     * is required there: „Schick die letzte SMS an Anna weiter“ is about an SMS, not an order to text „die letzte“.
     */
    private val recipientPer = Regex("(?iu)^([^:,]+?)\\s+(?:per|via)\\s+sms$B(.*)$", RegexOption.DOT_MATCHES_ALL)
    private val recipientFirst = Regex("(?iu)^([^:,]+?)\\s+$PARTICLES(?:eine|ne|a)\\s+(?:kurze\\s+)?sms$B(.*)$", RegexOption.DOT_MATCHES_ALL)

    private const val TEXT_WORD = "mit\\s+(?:dem|folgendem)\\s+(?:text|inhalt|wortlaut)"
    /** What may stand between recipient and text. Group 1 or 2 holds „dass“ when the text is a reported clause. */
    private val separator = Regex("(?iu)\\s*:\\s*|\\s*,\\s*(?:(dass|daß)\\s+)?|\\s+(dass|daß)\\s+|\\s+$TEXT_WORD\\s*:?\\s+")
    private val separatorAtStart = Regex("(?iu)^(?:\\s*:\\s*|\\s*,\\s*(?:(dass|daß)\\s+)?|\\s+(dass|daß)\\s+|\\s+$TEXT_WORD\\s*:?\\s+)")

    private val toSomebody = Regex("(?iu)^an(?![\\p{L}\\p{N}_])")
    private val negation = Regex("(?iu)(?<![\\p{L}\\p{N}_])(?:nicht|nie|niemals|keinesfalls|kein(?:e|en|em|er|es)?)(?![\\p{L}\\p{N}_])")
    private val otherChannel = Regex("(?iu)(?<![\\p{L}\\p{N}_])(?:whats\\s?app|g\\s?mail|e-?mails?|mails?|signal|telegram|messenger|threema)(?![\\p{L}\\p{N}_])")
    private val nameLike = Regex("^[\\p{L}][\\p{L}\\p{N}.'’ -]{0,${PhoneText.MAX_NAME - 1}}$")
    private val articles = setOf("der", "dem", "den", "die", "das", "mein", "meine", "meinem", "meiner", "meinen",
        "unser", "unsere", "unserem", "unserer", "unseren")
    /** Words that are never part of a recipient: a head holding one is not an order to text one person. */
    private val notAName = setOf("mir", "mich", "dir", "dich", "uns", "euch", "ihr", "ihm", "ihn", "ihnen", "sie", "er",
        "es", "was", "wer", "wie", "wo", "wann", "ob", "dass", "daß", "auf", "zu", "von", "vom", "für", "fuer", "mit",
        "bei", "ist", "hat", "sich", "ein", "eine", "einen", "einer", "nachricht", "nachrichten", "text", "etwas", "mal",
        "bitte", "in", "im", "an", "aus", "vor", "noch", "jetzt", "heute", "per", "via", "und", "oder", "sowie", "plus",
        "alle", "allen", "jeden", "jedem", "gruppe", "sms",
        // Times and manners: „Schreib später eine SMS …“ names nobody.
        "später", "spaeter", "morgen", "gestern", "gleich", "sofort", "dann", "nachher", "bald", "danach", "vorher",
        "schnell", "kurz", "doch", "wieder", "einfach", "nochmal", "nochmals", "weiter", "zurück", "zurueck", "letzte", "letzten")

    /**
     * [assistantName]: the name the owner gave the assistant, so that „Jarvis, leg auf“ reads like „Leg auf“.
     * Null = not a phone order (also for anything longer than [MAX_TEXT] or holding characters nobody can see).
     */
    fun parse(utterance: String?, assistantName: String? = null): PhoneWish? {
        // Bound first: nothing of an oversized input is scanned.
        if (utterance == null || utterance.length > MAX_TEXT) return null
        val said = utterance.trim()
        if (said.length < 3 || !PhoneText.visibleLine(said)) return null
        val text = OwnerAppLookupIntent.stripAddress(said, assistantName).replace(leadCourtesy, "").trim()
        if (text.isEmpty()) return null
        return fixed(text) ?: dial(text) ?: write(text)
    }

    /**
     * The owner's answer to „An wen soll die SMS gehen?“: a checked number or a name that passes the same rules as a
     * recipient in an order. Null for anything else – a question, a negation, a plain yes or no, an order.
     */
    fun recipientAnswer(said: String?, assistantName: String? = null): Pair<String?, PhoneNumber?>? {
        if (said == null || said.length > MAX_FIXED) return null
        val text = OwnerAppLookupIntent.stripAddress(said.trim(), assistantName).trim().trimEnd('.', '!', ' ').trim()
        if (text.isEmpty() || text.endsWith('?') || !PhoneText.visibleLine(text) || negation.containsMatchIn(text)) return null
        if (text.lowercase(Locale.GERMAN).split(whitespace).any { it.trim(',') in notAnAnswer }) return null
        return recipient(text)
    }

    private val notAnAnswer = setOf("ja", "jo", "nein", "nö", "ok", "okay", "danke", "egal", "niemand", "niemandem",
        "keiner", "keinem", "abbrechen", "stopp", "stop", "schreib", "schreibe", "schick", "schicke", "sende", "ruf",
        "rufe", "wähl", "wähle", "zeig", "zeige", "lies", "öffne", "spiel", "mach")

    private const val DIAL_VERB = "(?:wähl|wähle|waehl|waehle)"
    /** Group 1: the word „Nummer“ (decides about short numbers), group 2: the number as said. */
    private val dialNumber = Regex("(?iu)^$DIAL_VERB\\s+$PARTICLES(?:(?:die|diese)\\s+)?(nummer\\s+)?([+0-9][0-9 ()/.\\-]{1,38})$")
    private val dialName = Regex("(?iu)^$DIAL_VERB\\s+$PARTICLES(?:die\\s+)?nummer\\s+von\\s+(.+)$")
    private val trailingCourtesy = Regex("(?iu)\\s+bitte$")

    private fun dial(text: String): PhoneWish? {
        // A question („Wählst du …?“, „Wähl 0660 …?“) is no order to dial.
        if (text.length > MAX_FIXED || text.trimEnd().endsWith('?')) return null
        val plain = text.trim().trimEnd('.', '!', ' ').replace(whitespace, " ").replace(trailingCourtesy, "")
        dialNumber.matchEntire(plain)?.let { match ->
            val number = (PhoneNumbers.parse(match.groupValues[2].trim()) as? PhoneNumberResult.Valid)?.number ?: return null
            if (number.kind == PhoneNumberKind.SHORT && match.groupValues[1].isEmpty()) return null
            return PhoneWish.Dial(null, number)
        }
        val tail = dialName.matchEntire(plain)?.groupValues?.get(1) ?: return null
        if (negation.containsMatchIn(tail)) return null
        val recipient = recipient(tail) ?: return null
        return PhoneWish.Dial(recipient.first, recipient.second)
    }

    private fun fixed(text: String): PhoneWish? {
        if (text.length > MAX_FIXED) return null
        val plain = text.lowercase(Locale.GERMAN).trimEnd('.', '!', '?', ' ').replace(courtesyWord, "")
            .replace(whitespace, " ").trim()
        // A question („Auflegen?“) is no order to answer or end a call.
        val asked = text.trimEnd().endsWith('?')
        if (!asked && plain in answer) return PhoneWish.CallControl(PhoneCallCommand.ANSWER)
        if (!asked && plain in end) return PhoneWish.CallControl(PhoneCallCommand.END)
        callLog.firstOrNull { it.first.matches(plain) }?.let { return PhoneWish.CallLog(it.second) }
        smsRead.forEach { (form, group) ->
            val match = form.matchEntire(plain) ?: return@forEach
            val unread = if (group == null) true else if (group == 0) false
                else match.groupValues[group] in setOf("neuen", "ungelesenen")
            return PhoneWish.SmsInbox(unread)
        }
        return null
    }

    private fun write(text: String): PhoneWish? {
        val command = verb.find(text)
        val rest = if (command != null) text.substring(command.range.last + 1) else text
        // The word and the recipient belong to the order, never to a text behind a colon or comma.
        val order = rest.substring(0, rest.indexOfFirst { it == ':' || it == ',' }.let { if (it < 0) rest.length else it })
        if (otherChannel.containsMatchIn(order)) return null
        if (command == null) {
            // Without a verb only the note form: „SMS an Anna“ or „SMS an Anna: …“. A sentence about SMS is no order.
            val tail = bare.matchEntire(rest)?.groupValues?.get(1)?.takeIf { it.isNotEmpty() } ?: return null
            return behind(tail, note = true)
        }
        if (smsOnly.matches(rest)) return PhoneWish.SmsWrite(null, null, null, null)
        smsFirst.matchEntire(rest)?.let { return behind(it.groupValues[1], note = false) }
        val front = recipientPer.matchEntire(rest) ?: recipientFirst.matchEntire(rest) ?: return null
        val head = front.groupValues[1]
        if (negation.containsMatchIn(head)) return null
        val recipient = recipient(head) ?: return null
        val after = front.groupValues[2]
        val mark = separatorAtStart.find(after)
        val body = if (mark == null) after.trim() else after.substring(mark.range.last + 1).trim()
        if (mark == null && negation.find(body)?.range?.first == 0) return null
        // „Schreib <word> eine SMS an Anna“: the word in front was no recipient; this form is not understood here.
        if (mark == null && toSomebody.containsMatchIn(body)) return null
        val reported = mark != null && (mark.groupValues[1].isNotEmpty() || mark.groupValues[2].isNotEmpty())
        return PhoneWish.SmsWrite(recipient.first, recipient.second, null, wording(body, reported, bare = mark == null))
    }

    /**
     * [tail]: everything behind „SMS an“ – a recipient, perhaps a separator and the text. [note]: no verb stood in
     * front; then only a colon separates, and without one the tail must be the recipient alone.
     */
    private fun behind(tail: String, note: Boolean): PhoneWish? {
        val mark = separator.find(tail)
        if (mark != null) {
            if (note && ':' !in mark.value) return null
            val head = tail.substring(0, mark.range.first)
            if (negation.containsMatchIn(head)) return null
            val recipient = recipient(head) ?: return null
            val reported = mark.groupValues[1].isNotEmpty() || mark.groupValues[2].isNotEmpty()
            return PhoneWish.SmsWrite(recipient.first, recipient.second, null,
                wording(tail.substring(mark.range.last + 1).trim(), reported, bare = false))
        }
        val plain = tail.trim().trimEnd('.', '!', '?').trim()
        if (plain.isEmpty() || negation.find(plain)?.range?.first == 0) return null
        val first = plain[0]
        if (first == '+' || first.isDigit()) {
            val number = PhoneNumbers.parse(plain)
            // A number with words behind it and nothing between them: where the number ends is not certain.
            return if (number is PhoneNumberResult.Valid) PhoneWish.SmsWrite(null, number.number, null, null)
            else if (note) null else PhoneWish.SmsWrite(null, null, plain, null)
        }
        if (whitespace.containsMatchIn(plain)) return if (note) null else PhoneWish.SmsWrite(null, null, plain, null)
        val recipient = recipient(plain) ?: return null
        return PhoneWish.SmsWrite(recipient.first, recipient.second, null, null)
    }

    /** The recipient in front of a separator: a checked number, or a name without any word that cannot be one. */
    private fun recipient(head: String): Pair<String?, PhoneNumber?>? {
        val folded = head.trim().replace(whitespace, " ").replace(Regex("(?iu)^an\\s+"), "")
        if (folded.isEmpty()) return null
        if (folded[0] == '+' || folded[0].isDigit())
            return (PhoneNumbers.parse(folded) as? PhoneNumberResult.Valid)?.let { null to it.number }
        if (!nameLike.matches(folded)) return null
        val words = folded.lowercase(Locale.GERMAN).split(' ')
        if (words.size > MAX_NAME_WORDS || words.any { it in notAName } || words.all { it in articles }) return null
        return folded to null
    }

    /**
     * The owner's own words, first letter upper-cased, nothing else. A reported clause („dass ich später komme“)
     * becomes direct speech only through the existing minimal transformation; where that does not apply the text
     * stays open and he is asked for the wording. [bare]: no separator stood in front, so a closing full stop of the
     * sentence is not part of the text.
     */
    private fun wording(body: String, reported: Boolean, bare: Boolean): String? {
        if (reported) return IndirectSpeech.toDirect(body)
        val said = if (bare && body.all { it in ".!?" }) "" else body
        return said.ifEmpty { null }?.let(OwnerSendIntentParser::capitalised)
    }
}
