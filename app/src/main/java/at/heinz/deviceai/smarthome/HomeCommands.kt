package at.heinz.deviceai.smarthome

import java.util.Locale

/** What the owner can ask a television to do. Values are bounded where they are created. */
internal sealed interface HomeCommand {
    data object PowerOn : HomeCommand
    data object PowerOff : HomeCommand
    data class ChannelNumber(val number: Int) : HomeCommand {
        init { require(number in 0..9_999) }
    }
    /**
     * A station by name, in the owner's words. The name is free text, so this is only a television order once
     * [TvChannels.byName] has found it in the television's own station list; „not found“ means the sentence was
     * about something else and belongs to another lane.
     */
    data class ChannelName(val spoken: String) : HomeCommand {
        init { require(spoken.isNotBlank() && spoken.length <= HomeCommandParser.MAX_NAME) }
    }
    data object ChannelUp : HomeCommand
    data object ChannelDown : HomeCommand
    data class VolumeSet(val level: Int) : HomeCommand {
        init { require(level in 0..100) }
    }
    data object VolumeUp : HomeCommand
    data object VolumeDown : HomeCommand
    data class Mute(val on: Boolean) : HomeCommand
    data class SourceHdmi(val port: Int) : HomeCommand {
        init { require(port in 1..9) }
    }
    /** The television's home screen (key Home). */
    data object HomeScreen : HomeCommand
    /** The television's source menu (key Source/Input); the owner picks the input there himself. */
    data object SourceMenu : HomeCommand
}

/** How sure the words alone are that a television is meant. The caller decides what it accepts in which situation. */
internal enum class HomeOrderStrength {
    /** The television or a station is named: „schalte den Fernseher ein“, „Sender 4“, „HDMI 2“. */
    NAMED,
    /**
     * A switching phrase without the device: „schalte auf 4“. Every [HomeCommand.ChannelName] has at most this
     * strength, even with „Sender“ or „Fernseher“ in the sentence.
     */
    SWITCH,
    /** Only an order right after another television order: „auf 5“, „lauter“, „Ton aus“. */
    FOLLOW_UP
}

internal data class HomeOrder(val command: HomeCommand, val strength: HomeOrderStrength)

/**
 * Recognises a spoken or typed television order in German. It only reads the words; it grants nothing, contacts
 * nothing and is not hooked into any lane by itself.
 *
 * Fail closed: the whole utterance must fit one of the fixed forms. One word outside them – a negation („nicht“), a
 * question („ist der Fernseher an?“, „Fernseher aus?“), a time („in zehn Minuten“) – means: not a television order,
 * other lanes keep their turn. Nothing is guessed from a part of the sentence. A question mark is only allowed after
 * the polite request form („Kannst du den Fernseher einschalten?“).
 *
 * Power orders keep the word order: the television comes first, the particle after it („schalte den Fernseher ein“,
 * „Fernseher aus“). „Aus dem Fernseher“, „An den Fernseher“ or „Ein Fernseher“ are not orders.
 */
internal object HomeCommandParser {
    const val MAX_TEXT = 160
    const val MAX_NAME = 40
    private const val MAX_TOKENS = 16

    private val fillers = setOf("bitte", "mal", "doch", "jetzt", "kurz", "schnell", "einmal", "gleich", "mir", "uns",
        "hey", "ok", "okay", "danke", "wieder", "nochmal", "einfach")
    private val televisions = setOf("fernseher", "fernsehgerät", "fernsehgeraet", "fernsehapparat", "glotze", "flimmerkiste")
    private val articles = setOf("den", "der", "dem", "das", "meinen", "mein", "meinem", "unseren", "unser", "unserem",
        "am", "beim", "im", "vom")
    /**
     * „TV“ is the television at the start, after an article („Mach den TV an“) or after the verb of an order
     * („Schalte TV ein“) – not after another word, where it is part of a station's name („Schalte auf Servus TV“).
     */
    private val beforeTv = articles + setOf("schalte", "schalt", "schalten", "mach", "mache", "machen", "stell", "stelle",
        "stellen", "dreh", "drehe", "drehen")
    /** „schalte auf …“ with one of these is another lane's order (phone sound mode, flight mode), never a station. */
    private val notStations = setOf("stumm", "lautlos", "laut", "leise", "leiser", "lauter", "flugmodus", "pause",
        "standby", "vibration", "aus", "ein", "an", "ab", "um", "weiter", "zurück", "zurueck", "hdmi")

    private const val VERB = "(?:schalte|schalt|schalten|mach|mache|machen|stell|stelle|stellen|dreh|drehe|drehen)"
    private const val GO = "(?:schalte|schalt|schalten|geh|gehe|gehen|wechsle|wechsel|wechseln)"
    private const val STATION = "(?:sender|kanal|programm)"
    private const val TO = "(?:auf|aufs|zu|zum)"

    /** Articles that may stand before the television in a power order; „am/vom/im Fernseher“ never do. */
    private const val POWER_ARTICLE = "(?:den|das|die|meinen|mein|meine|unseren|unser|unsere)"
    /** Power forms over the sentence with the television as the placeholder `<tv>`, in the order the words came. */
    private val powerOn = Regex("(?:$VERB )?(?:$POWER_ARTICLE )?<tv> (?:ein|an)|(?:$POWER_ARTICLE )?<tv> " +
        "(?:einschalten|anschalten|anmachen|aufdrehen)|(?:dreh|drehe|drehen) (?:$POWER_ARTICLE )?<tv> auf")
    private val powerOff = Regex("(?:$VERB )?(?:$POWER_ARTICLE )?<tv> (?:aus|ab)|(?:$POWER_ARTICLE )?<tv> " +
        "(?:ausschalten|abschalten|ausmachen|abdrehen)")
    /** A sentence that starts like a question is one, with or without its question mark. */
    private val questionWords = setOf("ist", "sind", "läuft", "laeuft", "was", "wie", "warum", "wieso", "weshalb", "welche",
        "welcher", "welches", "wo", "wer", "wann", "hat", "hast", "bist", "kann", "darf", "soll", "wird", "geht")
    private val homeScreen = Regex("(?:(?:geh|gehe|zeig|zeige|öffne|oeffne) )?(?:(?:zur|zum|auf die|auf den|die|den) )?" +
        "(?:startseite|startbildschirm|home|homescreen|hauptmenü|hauptmenue)")
    private val sourceMenu = Regex("(?:(?:öffne|oeffne|zeig|zeige|wechsle|wechsel|wechseln) )?(?:(?:die|den) )?" +
        "(?:quelle|quellen|eingang|eingänge|eingaenge)(?: (?:wechseln|wählen|waehlen|menü|menue|auswahl|auswählen|auswaehlen))?")
    private val channelUp = Regex("(?:$GO )?(?:einen |ein )?$STATION (?:weiter|vor|rauf|hoch)|(?:nächster|nächsten|nächstes|naechster|naechsten|naechstes) $STATION")
    private val channelDown = Regex("(?:$GO )?(?:einen |ein )?$STATION (?:zurück|zurueck|runter)|(?:vorheriger|vorherigen|vorheriges) $STATION")
    /** „lauter“, „etwas lauter“, „noch lauter“, „noch ein bisschen leiser“, „viel lauter“. */
    private const val AMOUNT = "(?:noch )?(?:etwas |ein bisschen |bisschen |ein wenig |ein stück |ein stueck |viel |deutlich )?"
    private val volumeUp = Regex("(?:$VERB )?${AMOUNT}lauter")
    private val volumeDown = Regex("(?:$VERB )?${AMOUNT}leiser")
    private val volumeSet = Regex("(?:$VERB )?(?:die )?(?:lautstärke|lautstaerke) (?:auf )?(\\d{1,3})(?: prozent)?")
    private val muteOn = Regex("(?:$VERB )?(?:den )?ton (?:aus|ab|weg)|(?:$VERB )?stumm|stummschalten")
    private val muteOff = Regex("(?:$VERB )?(?:den )?ton (?:an|ein)")
    private val hdmi = Regex("(?:$GO )?(?:um )?(?:$TO )?(?:(?:die |den )?(?:quelle|eingang) )?hdmi ?([1-9])")
    private val stationNumber = Regex("(?:$GO )?(?:um )?(?:$TO )?(?:den |das |die )?$STATION (?:nummer )?(\\d{1,4})")
    private val switchNumber = Regex("$GO (?:um )?$TO (?:nummer )?(\\d{1,4})")
    private val followNumber = Regex("(?:und )?(?:dann )?auf (\\d{1,4})")
    private val stationName = Regex("(?:$GO )?(?:um )?(?:$TO )?(?:den |das |die )?$STATION (.+)")
    private val switchName = Regex("$GO (?:um )?$TO (.+)")
    private val followName = Regex("(?:und )?(?:dann )?auf (.+)")
    /**
     * The drive's two views are navigation's orders, never a station: „Wechsel auf die Kameraansicht“, „Auf die
     * Karte“, „Schalte auf Kamera um“ (cross-check of 18.12.2026). Read on the name without its article and „um“.
     */
    private val views = Regex("(?:kamera|karte|karten|live-?karte|live karte)(?:[- ]?(?:ansicht|bild|sicht|modus))?")
    private val nameArticle = Regex("^(?:die|den|das|der) ")
    private val nameUm = Regex(" um$")

    fun parse(raw: String?): HomeOrder? {
        // A spoken or typed order is one line of text; control and invisible format characters have no place in it.
        if (raw == null || raw.length > MAX_TEXT) return null
        if (raw.any { it.isISOControl() || Character.getType(it) == Character.FORMAT.toInt() }) return null
        val words = raw.lowercase(Locale.GERMAN).replace("%", " prozent ").replace(Regex("[.,!?;:\"„“”‚‘’'()]"), " ").trim()
            .split(Regex("\\s+")).filter { it.isNotEmpty() }
        if (words.isEmpty() || words.size > MAX_TOKENS) return null
        // Words of an order are Latin letters, the digits 0–9 and a hyphen inside a word; anything else – symbols,
        // digits of other scripts that a number parser might read differently – is not for this lane.
        if (words.any { word -> word.first() == '-' || word.last() == '-' || word.any { !wordCharacter(it) } }) return null
        var named = false
        val kept = ArrayList<String>()
        // The same words with the television as `<tv>` and its article kept, for the forms that depend on order.
        val shape = ArrayList<String>()
        val polite = words.size >= 3 && words[0] in setOf("kannst", "könntest", "koenntest", "würdest", "wuerdest") && words[1] == "du"
        if (!polite && (raw.contains('?') || words[0] in questionWords)) return null
        for (word in if (polite) words.drop(2) else words) {
            val television = word in televisions || (word == "tv" && (kept.isEmpty() || kept.last() in beforeTv))
            when {
                television -> {
                    named = true
                    if (kept.isNotEmpty() && kept.last() in articles) kept.removeAt(kept.size - 1)
                    shape += "<tv>"
                }
                word in fillers -> Unit
                else -> (GermanNumbers.digits(word) ?: word).let { kept += it; shape += it }
            }
        }
        val rest = kept.joinToString(" ")
        if (rest.isEmpty()) return null
        fun order(command: HomeCommand, strength: HomeOrderStrength) =
            HomeOrder(command, if (named) HomeOrderStrength.NAMED else strength)

        // Power needs the device in the sentence, before its particle: „schalte ein“ alone could mean anything.
        val ordered = shape.joinToString(" ")
        if (named && powerOn.matches(ordered)) return HomeOrder(HomeCommand.PowerOn, HomeOrderStrength.NAMED)
        if (named && powerOff.matches(ordered)) return HomeOrder(HomeCommand.PowerOff, HomeOrderStrength.NAMED)
        // Home screen and source menu only ever with the television named: „Geh zur Startseite“ is the app's own.
        if (named && homeScreen.matches(rest)) return HomeOrder(HomeCommand.HomeScreen, HomeOrderStrength.NAMED)
        if (channelUp.matches(rest)) return HomeOrder(HomeCommand.ChannelUp, HomeOrderStrength.NAMED)
        if (channelDown.matches(rest)) return HomeOrder(HomeCommand.ChannelDown, HomeOrderStrength.NAMED)
        if (volumeUp.matches(rest)) return order(HomeCommand.VolumeUp, HomeOrderStrength.FOLLOW_UP)
        if (volumeDown.matches(rest)) return order(HomeCommand.VolumeDown, HomeOrderStrength.FOLLOW_UP)
        volumeSet.matchEntire(rest)?.let { match ->
            val level = match.groupValues[1].toInt()
            return if (level <= 100) order(HomeCommand.VolumeSet(level), HomeOrderStrength.FOLLOW_UP) else null
        }
        if (muteOn.matches(rest)) return order(HomeCommand.Mute(true), HomeOrderStrength.FOLLOW_UP)
        if (muteOff.matches(rest)) return order(HomeCommand.Mute(false), HomeOrderStrength.FOLLOW_UP)
        hdmi.matchEntire(rest)?.let { return HomeOrder(HomeCommand.SourceHdmi(it.groupValues[1].toInt()), HomeOrderStrength.NAMED) }
        if (named && sourceMenu.matches(rest)) return HomeOrder(HomeCommand.SourceMenu, HomeOrderStrength.NAMED)
        stationNumber.matchEntire(rest)?.let { return HomeOrder(number(it), HomeOrderStrength.NAMED) }
        switchNumber.matchEntire(rest)?.let { return order(number(it), HomeOrderStrength.SWITCH) }
        followNumber.matchEntire(rest)?.let { return order(number(it), HomeOrderStrength.FOLLOW_UP) }
        // A name is free text, so the words alone never prove a television order: at most SWITCH, see ChannelName.
        stationName.matchEntire(rest)?.let { match -> return name(match)?.let { HomeOrder(it, HomeOrderStrength.SWITCH) } }
        switchName.matchEntire(rest)?.let { match -> return name(match)?.let { HomeOrder(it, HomeOrderStrength.SWITCH) } }
        followName.matchEntire(rest)?.let { match -> return name(match)?.let { HomeOrder(it, HomeOrderStrength.FOLLOW_UP) } }
        return null
    }

    /** true when the sentence names the television itself („Fernseher“, „TV“); pure, like [parse]. */
    fun mentionsTelevision(raw: String?): Boolean {
        if (raw == null || raw.length > MAX_TEXT) return false
        return raw.lowercase(Locale.GERMAN).split(Regex("[^\\p{L}\\p{N}]+")).any { it in televisions || it == "tv" }
    }

    private fun wordCharacter(it: Char): Boolean = it in '0'..'9' || it == '-' ||
        (it.isLetter() && Character.UnicodeScript.of(it.code) == Character.UnicodeScript.LATIN)

    private fun number(match: MatchResult): HomeCommand = HomeCommand.ChannelNumber(match.groupValues[1].toInt())

    private fun name(match: MatchResult): HomeCommand? {
        val spoken = match.groupValues[1].trim()
        if (spoken.isEmpty() || spoken.length > MAX_NAME) return null
        val first = spoken.substringBefore(' ')
        if (first in notStations || spoken.split(' ').any { it == "nicht" || it == "kein" || it == "keinen" }) return null
        if (views.matches(spoken.replace(nameArticle, "").replace(nameUm, ""))) return null
        return HomeCommand.ChannelName(spoken)
    }
}

/** German number words as speech recognition writes them; only whole words, and never the article „ein“. */
internal object GermanNumbers {
    private val units = mapOf("null" to 0, "eins" to 1, "zwei" to 2, "zwo" to 2, "drei" to 3, "vier" to 4, "fünf" to 5,
        "fuenf" to 5, "sechs" to 6, "sieben" to 7, "acht" to 8, "neun" to 9, "zehn" to 10, "elf" to 11, "zwölf" to 12,
        "zwoelf" to 12, "dreizehn" to 13, "vierzehn" to 14, "fünfzehn" to 15, "fuenfzehn" to 15, "sechzehn" to 16,
        "siebzehn" to 17, "achtzehn" to 18, "neunzehn" to 19)
    private val tens = mapOf("zwanzig" to 20, "dreißig" to 30, "dreissig" to 30, "vierzig" to 40, "fünfzig" to 50,
        "fuenfzig" to 50, "sechzig" to 60, "siebzig" to 70, "achtzig" to 80, "neunzig" to 90)
    private val compoundUnits = mapOf("ein" to 1, "zwei" to 2, "drei" to 3, "vier" to 4, "fünf" to 5, "fuenf" to 5,
        "sechs" to 6, "sieben" to 7, "acht" to 8, "neun" to 9)

    /** 0 to 100 for a number word, null for every other word (digits stay as they are with the caller). */
    fun value(word: String): Int? {
        units[word]?.let { return it }
        tens[word]?.let { return it }
        if (word == "hundert" || word == "einhundert") return 100
        val parts = word.split("und")
        if (parts.size == 2) {
            val unit = compoundUnits[parts[0]] ?: return null
            val ten = tens[parts[1]] ?: return null
            return ten + unit
        }
        return null
    }

    fun digits(word: String): String? = value(word)?.toString()
}
