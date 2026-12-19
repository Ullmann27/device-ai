package at.heinz.deviceai.media.hub

import at.heinz.deviceai.cognitive.OwnerUnderstandingLexicon

/**
 * What the owner asked the media area for, in the owner's own words; nothing in it is looked up or guessed.
 * [target] is the device the owner named as the place; the phone when none was named.
 */
sealed interface MediaWish {
    val target: MediaTarget

    /** Look for [query] at [service] and show what is found. */
    data class Search(val service: MediaService, val query: String,
                      override val target: MediaTarget = MediaTarget.PHONE) : MediaWish

    /** Play [query]. [service] is null when the owner named none; then the device's own music source is meant. */
    data class Play(val service: MediaService?, val query: String, val focus: MediaHandover.MusicFocus,
                    override val target: MediaTarget = MediaTarget.PHONE) : MediaWish

    /**
     * "Das neueste Video von …": [channel] is the channel as the owner said it. [serviceNamed] is false when YouTube
     * was not said and only follows from "Video von".
     */
    data class NewestFromChannel(val channel: String, val serviceNamed: Boolean,
                                 override val target: MediaTarget = MediaTarget.PHONE) : MediaWish

    /** A command for whatever is playing on [target] right now. */
    data class Transport(val command: Command, override val target: MediaTarget = MediaTarget.PHONE) : MediaWish

    /** Louder ([up]) or quieter for what is playing on [target] ("Mach die Musik lauter"). */
    data class Volume(val up: Boolean, override val target: MediaTarget = MediaTarget.PHONE) : MediaWish

    /** A live radio station by its name ("Spiel Ö3", "Ich will Ö3 hören"). */
    data class Radio(val station: RadioStation, override val target: MediaTarget = MediaTarget.PHONE) : MediaWish

    /** A link of one of the services that the owner pasted or dictated ("Spiel https://youtu.be/… ab"). */
    data class Open(val reference: MediaReference, override val target: MediaTarget = MediaTarget.PHONE) : MediaWish

    /**
     * [keyCode]: Android's media key for the command (`KeyEvent.KEYCODE_MEDIA_…`). It is for the phone only; for
     * another target the home area sends the device's own key for the command.
     */
    enum class Command(val keyCode: Int) { PLAY(126), PAUSE(127), NEXT(87), PREVIOUS(88), STOP(86) }
}

/**
 * Recognises a media wish in one utterance of the owner (German, plus "play … on …").
 *
 * Fail closed: the whole utterance must be one of the forms below. A bare "Öffne Spotify" is not a media wish (the
 * app lane keeps it), "Spiel Schach mit mir" is not one (no service and no word for music), a negated wish is not
 * one, and an utterance longer than [MAX_UTTERANCE] characters is not a command at all. The query and the channel
 * are returned as the owner said them, bounded and without control characters; they are data for a search field or
 * a link and are never interpreted further.
 *
 * The spoken spellings of the service names ("jutjub", "spotifei" …) are those of [OwnerUnderstandingLexicon]; no
 * spelling is added here.
 *
 * A device named as the place ("auf dem Fernseher im Wohnzimmer", "am Küchenradio") becomes the wish's
 * [MediaWish.target] and is taken out of the words; such a wish never yields a launch on the phone
 * ([handovers] is empty), the home area's transport carries its [order] to the device. A device named in a way that
 * may as well be the subject ("Videos über den Fernseher") or two devices in one utterance are not decided: no wish.
 */
object MediaWishes {
    const val MAX_UTTERANCE = 300
    const val MAX_QUERY = MediaHandover.MAX_QUERY
    const val MAX_CHANNEL = 80

    private val aliases: Map<MediaService, List<String>> = MediaService.entries.associateWith { service ->
        val entry = OwnerUnderstandingLexicon.STATIC.firstOrNull { it.name.equals(service.label, ignoreCase = true) }
        (listOf(service.label) + entry?.heardAs.orEmpty()).distinct()
    }
    private fun pattern(service: MediaService): String = aliases.getValue(service).sortedByDescending { it.length }
        .joinToString("|") { alias -> alias.trim().split(Regex("\\s+")).joinToString("\\s+") { Regex.escape(it) } }
    private val YT = pattern(MediaService.YOUTUBE)
    /** Longest names first: „auf YouTube Music Queen“ must not end as YouTube with the words „Music Queen“. */
    private val ANY = aliases.values.flatten().distinct().sortedByDescending { it.length }
        .joinToString("|") { alias -> alias.trim().split(Regex("\\s+")).joinToString("\\s+") { Regex.escape(it) } }
    private val keys: Map<String, MediaService> = aliases.flatMap { (service, names) ->
        names.map { OwnerUnderstandingLexicon.letters(it) to service }
    }.toMap()

    private const val LEAD = "(?:(?:hey|hallo|hi|ok|okay|bitte|continuum)[,!]?\\s+){0,3}"
    private const val POLITE = "(?:(?:mir|uns|mal|bitte|kurz|doch|jetzt|einmal|nochmal)\\s+){0,4}"
    private const val TAIL = "(?:\\s+bitte)?"
    private const val AT = "(?:auf|bei|in|über|ueber|via|mit|on)"
    private const val PLAY_VERB = "spiele?|hör|höre|hoer|hoere|play"
    private const val SHOW_VERB = "zeige?|suche?|finde?|schaue?"
    private const val THING = "(?:lied|song|titel|track|video|stück|stueck)"
    private const val PLAYING = "(?:die\\s+musik|das\\s+video|das\\s+lied|den\\s+song|die\\s+wiedergabe|den\\s+film|die\\s+serie)"
    private val options = setOf(RegexOption.IGNORE_CASE)
    private fun form(body: String) = Regex("^$LEAD$body$TAIL$", options)

    private val serviceLast = form("(?<verb>$PLAY_VERB|$SHOW_VERB)\\s+$POLITE(?<q>.+?)\\s+$AT\\s+(?<svc>$ANY)(?:\\s+ab)?")
    private val serviceFirst = form("(?<verb>$PLAY_VERB|$SHOW_VERB)\\s+$POLITE$AT\\s+(?<svc>$ANY)\\s+(?<q>.+?)(?:\\s+ab)?")
    private val musicOnly = form("(?:$PLAY_VERB)\\s+$POLITE(?<q>(?:das\\s+lied|den\\s+song|den\\s+titel|den\\s+track|das\\s+album|" +
        "(?:die|meine)\\s+playlist|(?:musik|lieder|songs|etwas|was)\\s+von)\\s+.+?)(?:\\s+ab)?")
    private val newest = form("(?:(?:$SHOW_VERB|$PLAY_VERB|öffne|oeffne)\\s+)?$POLITE(?:das\\s+)?" +
        "(?:neueste|neuste|letzte|aktuellste|jüngste|juengste)s?\\s+(?<pre>(?:$YT)[-\\s]?)?video\\s+" +
        "(?:von|vom|des\\s+kanals|auf\\s+dem\\s+kanal)\\s+(?<ch>.+?)(?<post>\\s+$AT\\s+(?:$YT))?(?:\\s+(?:an|ab))?")
    private val askForm = form("(?:kannst|könntest|koenntest|würdest|wuerdest)\\s+du\\s+(?<rest>.+?)\\s+" +
        "(?<inf>abspielen|spielen|zeigen|anzeigen|suchen|finden)")
    private val wantForm = form("ich\\s+(?:möchte|moechte|will|würde\\s+gerne?|wuerde\\s+gerne?)\\s+(?<rest>.+?)\\s+" +
        "(?<inf>hören|hoeren|sehen|schauen|anschauen|ansehen)")

    private val transport: List<Pair<Regex, MediaWish.Command>> = listOf(
        form("(?:pausiere?|stoppe?|stop|halte)\\s+(?:bitte\\s+)?$PLAYING(?:\\s+an)?") to MediaWish.Command.PAUSE,
        form("(?:musik|video|wiedergabe|lied|film)\\s+(?:pausieren|anhalten|stoppen|pause|stopp|stop)") to MediaWish.Command.PAUSE,
        form("(?:musik|video|wiedergabe|lied|film)\\s+(?:weiter|fortsetzen|weiterspielen)") to MediaWish.Command.PLAY,
        form("spiele?\\s+(?:$PLAYING\\s+)?weiter") to MediaWish.Command.PLAY,
        form("setze?\\s+$PLAYING\\s+fort") to MediaWish.Command.PLAY,
        form("(?:nächste[sr]|naechste[sr])\\s+$THING") to MediaWish.Command.NEXT,
        form("$THING\\s+(?:überspringen|ueberspringen)") to MediaWish.Command.NEXT,
        form("(?:überspringe?|ueberspringe?)\\s+(?:das|den|dieses|diesen)\\s+$THING") to MediaWish.Command.NEXT,
        form("spiele?\\s+(?:das\\s+nächste|den\\s+nächsten|das\\s+naechste|den\\s+naechsten)\\s+$THING") to MediaWish.Command.NEXT,
        form("(?:vorherige[sr]|vorige[sr])\\s+$THING") to MediaWish.Command.PREVIOUS,
        form("spiele?\\s+(?:das\\s+vorherige|den\\s+vorherigen|das\\s+vorige|den\\s+vorigen)\\s+$THING") to MediaWish.Command.PREVIOUS,
        form("ein(?:en)?\\s+$THING\\s+(?:zurück|zurueck)") to MediaWish.Command.PREVIOUS,
        // Ending the video on the stage's screen (or, without one, the media key "stop").
        form("(?:schließe?|schliesse?|schliess|beende)\\s+(?:das\\s+video|die\\s+leinwand|das\\s+kino)") to MediaWish.Command.STOP,
        form("(?:video|leinwand|kino)\\s+(?:schließen|schliessen|beenden|aus|zu)") to MediaWish.Command.STOP)

    /** Only with a word for the playback: a bare „lauter“ can mean the voice, the television or the conversation. */
    private const val SOUNDING = "(?:die\\s+musik|das\\s+video|das\\s+lied|den\\s+song|die\\s+wiedergabe|das\\s+handy|die\\s+medien)"
    private const val BIT = "(?:(?:noch\\s+)?(?:etwas|ein\\s+bisschen|ein\\s+wenig|ein\\s+stück|ein\\s+stueck|viel)\\s+|noch\\s+)?"
    private val volume: List<Regex> = listOf(
        form("(?:mach|mache|stell|stelle|dreh|drehe)\\s+$SOUNDING\\s+$BIT(?<dir>lauter|leiser)"),
        form("(?:musik|video|lied|wiedergabe|handy|medien)\\s+$BIT(?<dir>lauter|leiser)"),
        form("(?:dreh|drehe)\\s+$SOUNDING\\s+$BIT(?<dir>auf|rauf|hoch|ab|runter|herunter)"))
    private val upwards = setOf("lauter", "auf", "rauf", "hoch")

    /** „Ö3“ as dictation writes it: „Ö3“, „Oe3“, „Ö 3“, „Ö drei“, with or without „Hitradio“. */
    private const val OE3 = "(?:hitradio\\s+|radio\\s+|den\\s+sender\\s+)?(?:ö|oe)\\s?(?:3|drei)(?![\\p{L}\\p{N}])"
    private val radio: List<Regex> = listOf(
        form("(?:spiele?|starte?|mach|mache)\\s+$POLITE$OE3(?:\\s+live)?(?:\\s+(?:an|ab|ein))?"),
        form("(?:hör|höre|hoer|hoere)\\s+$POLITE$OE3(?:\\s+live)?"),
        form("$OE3\\s+live(?:\\s+(?:hören|hoeren|spielen|abspielen|anmachen))?"))

    /** A pasted or dictated link: alone, or behind „spiel“, „zeig“, „öffne“. */
    private val linkForm = form("(?:(?:$PLAY_VERB|$SHOW_VERB|öffne|oeffne|starte?)\\s+$POLITE" +
        "(?:(?:das|dieses|den|diesen)\\s+(?:video|lied|song|link|titel)\\s+)?)?(?<link>\\S+?)(?:\\s+(?:ab|an))?")

    private val negated = Regex("^(?:nicht|kein|keine|keinen|keins|nie|niemals|bloß\\s+nicht|bloss\\s+nicht)(?![\\p{L}\\p{N}])", options)
    /** „Spiel das Lied nochmal“ means the song that plays, not a song called „nochmal“. */
    private val again = Regex("^(?:noch\\s?mal|noch\\s+einmal|nochmals|wieder|erneut|von\\s+vorne?|von\\s+anfang\\s+an)$", options)
    private val searchLead = Regex("^(?:nach\\s+)?(?:(?:ein|das|die|ein\\s+paar)\\s+)?(?:(?:$YT)[-\\s]?)?videos?\\s+" +
        "(?:von|über|ueber|zu|zum|zur)\\s+(?<rest>.+)$", options)
    private val afterWord = Regex("^nach\\s+(?<rest>.+)$", options)
    private val channelLead = Regex("^(?:dem\\s+)?kanal\\s+(?<rest>.+)$", options)
    /** "Das letzte Video von gestern" means the owner's own recordings, not a channel. */
    private val notChannel = Regex("^(?:heute|gestern|vorgestern|mir|uns|dir|(?:der|meiner|unserer)\\s+(?:kamera|galerie)|" +
        "(?:letzter|letzte|dieser)\\s+woche)$", options)
    private val otherService = Regex("\\s$AT\\s+(?:$ANY)$", options)
    /** A second "auf …" inside the words means two wishes in one utterance; that is not decided here. */
    private val innerService = Regex("(?:^|\\s)(?:auf|bei)\\s+(?:$ANY)(?:\\s|$)", options)
    private val focusLeads: List<Pair<Regex, MediaHandover.MusicFocus>> = listOf(
        Regex("^(?:das\\s+lied|den\\s+song|den\\s+titel|den\\s+track)\\s+(?<rest>.+)$", options) to MediaHandover.MusicFocus.TITLE,
        Regex("^(?:musik|lieder|songs|etwas|was)\\s+von\\s+(?<rest>.+)$", options) to MediaHandover.MusicFocus.ARTIST,
        Regex("^das\\s+album\\s+(?<rest>.+)$", options) to MediaHandover.MusicFocus.ALBUM,
        Regex("^(?:die|meine)\\s+playlist\\s+(?<rest>.+)$", options) to MediaHandover.MusicFocus.PLAYLIST)
    private const val SCREEN = "[\\p{L}-]{0,20}fernseher|fernsehgerät|fernsehgeraet|(?:smart[-\\s]?)?tv|beamer|projektor|" +
        "chromecast|television"
    private const val RADIO = "[\\p{L}-]{0,20}radio"
    /** The device with what the owner said about it: "großen Fernseher", "Fernseher im Wohnzimmer". */
    private const val DEVICE = "(?<dev>(?:(?:großen|grossen|kleinen|neuen|alten)\\s+)?(?:(?<radio>$RADIO)|$SCREEN)" +
        "(?:\\s+(?:im|in\\s+der|in\\s+dem)\\s+\\p{L}[\\p{L}\\p{N}-]{1,30})?)(?![\\p{L}\\p{N}])"
    /** A device named as the place of the playback. */
    private val devicePlace = Regex("(?:^|\\s)(?:(?:auf|an)\\s+(?:dem|den|meinem|meinen|unserem|unseren)|am|aufm|" +
        "on\\s+(?:the|my))\\s+$DEVICE", options)
    /** A device named so that it may be the way or the subject: "über den Fernseher". "Videos über Fernseher" is a subject. */
    private val deviceVia = Regex("(?:^|\\s)(?:über|ueber|durch|via|mit)\\s+(?:dem|den|das|meinem|meinen|mein|unserem|unseren|unser)" +
        "\\s+$DEVICE", options)
    private val spaces = Regex(" {2,}")
    private val showVerb = Regex("^(?:$SHOW_VERB)$", options)
    private val edge = Regex("^[\\s\"'„“”‚‘’«»]+|[\\s\"'„“”‚‘’«».!?,;:]+$")

    fun parse(utterance: String): MediaWish? {
        if (utterance.length > MAX_UTTERANCE) return null
        val whole = MediaText.plain(utterance, MAX_UTTERANCE).trimEnd('.', '!', '?', ' ')
        if (whole.isEmpty()) return null
        val (text, target) = placed(whole) ?: return null
        transport.firstOrNull { it.first.matches(text) }?.let { return MediaWish.Transport(it.second, target) }
        volume.firstNotNullOfOrNull { it.matchEntire(text) }?.let { match ->
            return MediaWish.Volume(match.groups["dir"]!!.value.lowercase() in upwards, target)
        }
        val wish = direct(text) ?: reworded(text)?.let(::direct) ?: return null
        return if (target.isPhone) wish else when (wish) {
            is MediaWish.Search -> wish.copy(target = target)
            is MediaWish.Play -> wish.copy(target = target)
            is MediaWish.NewestFromChannel -> wish.copy(target = target)
            is MediaWish.Transport -> wish.copy(target = target)
            is MediaWish.Volume -> wish.copy(target = target)
            is MediaWish.Radio -> wish.copy(target = target)
            is MediaWish.Open -> wish.copy(target = target)
        }
    }

    /** The utterance without the device it names as the place, and that device; null when the place is not clear. */
    private fun placed(text: String): Pair<String, MediaTarget>? {
        if (deviceVia.containsMatchIn(text)) return null
        val places = devicePlace.findAll(text).take(2).toList()
        if (places.isEmpty()) return text to MediaTarget.PHONE
        if (places.size > 1) return null
        val place = places[0]
        val kind = if (place.groups["radio"] != null) MediaTarget.Kind.RADIO else MediaTarget.Kind.TELEVISION
        val spoken = MediaText.plain(place.groups["dev"]!!.value, MediaTarget.MAX_SPOKEN)
        val rest = spaces.replace(text.substring(0, place.range.first) + " " + text.substring(place.range.last + 1), " ")
            .trim().trimEnd(',', ';', ':', '.', '!', '?', ' ')
        return if (rest.isEmpty()) null else rest to MediaTarget(kind, spoken)
    }

    /** "Kannst du mir … zeigen", "Ich möchte … hören" as the imperative they mean. */
    private fun reworded(text: String): String? {
        askForm.matchEntire(text)?.let { match ->
            val verb = when (match.groups["inf"]!!.value.lowercase()) {
                "abspielen", "spielen" -> "spiel"
                "zeigen", "anzeigen" -> "zeig"
                else -> "such"
            }
            return verb + " " + match.groups["rest"]!!.value
        }
        wantForm.matchEntire(text)?.let { match ->
            val verb = if (match.groups["inf"]!!.value.lowercase().startsWith("h")) "spiel" else "zeig"
            return verb + " " + match.groups["rest"]!!.value
        }
        return null
    }

    private fun direct(text: String): MediaWish? {
        linkForm.matchEntire(text)?.let { match ->
            MediaReferences.parse(clean(match.groups["link"]!!.value))?.let { return MediaWish.Open(it) }
        }
        if (radio.any { it.matches(text) }) return MediaWish.Radio(RadioStation.OE3)
        newest.matchEntire(text)?.let { match ->
            var channel = clean(match.groups["ch"]!!.value)
            channelLead.matchEntire(channel)?.let { channel = clean(it.groups["rest"]!!.value) }
            if (negated.containsMatchIn(channel) || otherService.containsMatchIn(" $channel")) return null
            if (channel.length !in 1..MAX_CHANNEL || !MediaText.hasContent(channel)) return null
            val named = match.groups["pre"] != null || match.groups["post"] != null
            if (!named && notChannel.matches(channel)) return null
            return MediaWish.NewestFromChannel(channel, named)
        }
        (serviceLast.matchEntire(text) ?: serviceFirst.matchEntire(text))?.let { match ->
            val service = keys[OwnerUnderstandingLexicon.letters(match.groups["svc"]!!.value)] ?: return null
            return wish(service, showVerb.matches(match.groups["verb"]!!.value), match.groups["q"]!!.value)
        }
        musicOnly.matchEntire(text)?.let { return wish(null, false, it.groups["q"]!!.value) }
        return null
    }

    private fun wish(service: MediaService?, show: Boolean, raw: String): MediaWish? {
        var query = clean(raw)
        if (negated.containsMatchIn(query) || innerService.containsMatchIn(query)) return null
        var focus = MediaHandover.MusicFocus.UNSTRUCTURED
        if (service == MediaService.YOUTUBE) searchLead.matchEntire(query)?.let { query = clean(it.groups["rest"]!!.value) }
        if (show) afterWord.matchEntire(query)?.let { query = clean(it.groups["rest"]!!.value) }
        if (service == null || service == MediaService.SPOTIFY || service == MediaService.YOUTUBE_MUSIC) {
            focusLeads.firstNotNullOfOrNull { (lead, kind) -> lead.matchEntire(query)?.let { it to kind } }?.let { (match, kind) ->
                query = clean(match.groups["rest"]!!.value); focus = kind
            }
        }
        if (query.length !in 1..MAX_QUERY || !MediaText.hasContent(query) || again.matches(query)) return null
        // Without a named service only a wish for music is one; a service that shows things gets a search.
        return when {
            service == null -> if (focus == MediaHandover.MusicFocus.UNSTRUCTURED) null else MediaWish.Play(null, query, focus)
            show -> MediaWish.Search(service, query)
            else -> MediaWish.Play(service, query, focus)
        }
    }

    private fun clean(text: String): String = edge.replace(text, "")

    /**
     * The handovers to the phone's apps for [wish], best first. Empty for a wish that names another device (nothing
     * of it starts on the phone), for a transport command (that is a media key, not a launch) and for the newest
     * video of a channel that is not known by its id: finding it needs the channel's id, so the caller resolves the
     * channel first and only then opens a [MediaReference].
     */
    fun handovers(wish: MediaWish, ownPackage: String = ""): List<MediaLaunch> = if (!wish.target.isPhone) emptyList() else when (wish) {
        is MediaWish.Search -> MediaHandover.search(wish.service, wish.query)
        is MediaWish.Play -> MediaHandover.play(wish.service, wish.query, wish.focus)
        is MediaWish.Radio -> MediaHandover.radio(wish.station)
        is MediaWish.Open -> MediaHandover.open(wish.reference, ownPackage)
        is MediaWish.NewestFromChannel, is MediaWish.Transport, is MediaWish.Volume -> emptyList()
    }

    /**
     * [wish] as one order for its target: the service and the owner's words, for the phone with its launches, for a
     * television or radio as what the home area's transport carries there. Null for a transport command and for the
     * newest video of a channel (resolve the channel and the video first, then [MediaOrders.of] with the item).
     */
    fun order(wish: MediaWish, ownPackage: String = ""): MediaOrder? {
        val content = when (wish) {
            is MediaWish.Search -> MediaOrders.query(wish.service, wish.query, play = false)
            is MediaWish.Play -> MediaOrders.query(wish.service, wish.query, play = true, focus = wish.focus)
            is MediaWish.Open -> MediaContent.Item(wish.reference)
            is MediaWish.NewestFromChannel, is MediaWish.Transport, is MediaWish.Volume, is MediaWish.Radio -> null
        } ?: return null
        return MediaOrders.of(wish.target, content, ownPackage)
    }
}

/**
 * The owner's own list of channels: which spoken name means which channel id. It is the only way a name becomes a
 * channel without a network request – YouTube offers no lookup of a name without the Data API. A name matches only
 * as a whole (letters and digits compared, case and spacing ignored); a name that fits two different channels
 * matches none.
 */
class ChannelBook(entries: List<Entry>) {
    data class Entry(val channel: MediaReference.YouTubeChannel, val names: List<String>)

    private val byKey: Map<String, Set<String>>

    init {
        require(entries.size <= MAX_ENTRIES) { "too many channels" }
        val keys = HashMap<String, MutableSet<String>>()
        entries.forEach { entry ->
            entry.names.take(MAX_NAMES).forEach { name ->
                val key = key(name)
                if (key.length in 2..MAX_KEY) keys.getOrPut(key) { HashSet() } += entry.channel.channelId
            }
        }
        byKey = keys
    }

    fun find(spoken: String): MediaReference.YouTubeChannel? {
        if (spoken.length > MediaWishes.MAX_CHANNEL) return null
        return byKey[key(spoken)]?.singleOrNull()?.let(MediaReference::YouTubeChannel)
    }

    companion object {
        const val MAX_ENTRIES = 200
        const val MAX_NAMES = 8
        const val MAX_KEY = 80
        private fun key(name: String): String = OwnerUnderstandingLexicon.letters(name.take(MediaWishes.MAX_CHANNEL * 2))
    }
}
