package at.heinz.deviceai.smarthome

import at.heinz.deviceai.media.hub.MediaReference
import at.heinz.deviceai.media.hub.MediaReferences
import at.heinz.deviceai.media.hub.MediaTarget
import at.heinz.deviceai.media.hub.MediaWish
import at.heinz.deviceai.media.hub.MediaWishes

/** What the owner asked of the television's apps. Every text in it is his own words, bounded. */
internal sealed interface TvWish {
    /** „Öffne Netflix am Fernseher“: [app] as he said it. */
    data class OpenApp(val app: String) : TvWish
    /**
     * Type [query] into a search on the television: in [app], opened first, or – [app] null – in whatever app the
     * owner opens the search of. [play]: he asked to play it; choosing and playing stay his.
     */
    data class Search(val app: String?, val query: String, val play: Boolean = false) : TvWish
    /** „Spiel Musik von Queen am Fernseher“: something to play but no app named. */
    data class PlayWithoutApp(val query: String) : TvWish
    /** „Spiel das neueste Video von Beispielkanal am Fernseher“. */
    data class NewestVideo(val channel: String) : TvWish
    /** A YouTube video by its link, to start on the television. */
    data class Video(val video: MediaReference.YouTubeVideo) : TvWish
    /** „Tipp Inception ein“: text for the keyboard that is open on the television. */
    data class Type(val text: String) : TvWish
    data object ListApps : TvWish
    data object RefreshApps : TvWish
    data object RunningApp : TvWish
    data object Abilities : TvWish
    /** „Öffne die Suche am Fernseher“: not possible over these interfaces; the owner is told how it goes instead. */
    data object OpenSearch : TvWish
}

/**
 * Recognises a sentence about the television's apps (German). Pure and fail closed, like [HomeCommandParser]: the
 * television must be named as the place („am Fernseher“, „auf dem TV“, „auf dem Fernseher im Wohnzimmer“) or, in a
 * question, as the subject („Welche Apps hat der Fernseher?“). „Im Fernsehen“ is the programme, not the device, and
 * is never taken. A sentence without the television is another lane's („Öffne Netflix“, „Spiel Queen auf Spotify“,
 * „Zeig mir das neueste Video von …“); only [followUp] takes two short forms right after this lane's own television
 * order, and not when they name another device („Tipp Inception am Handy ein“).
 *
 * Not an order: a sentence that starts like a question, with or without its question mark (as in [HomeCommandParser];
 * speech input often has none), a negated one („Öffne Netflix am Fernseher nicht“) and two orders in one („… auf
 * Netflix und mach lauter“). A title with „nicht“ or „kein“ in it is then left to the owner – failing closed.
 *
 * Media sentences with the television as the place are read by the media area's own recogniser ([MediaWishes], no
 * form is repeated here); only its search, play and newest-video wishes for a television are taken, with the
 * service's name as the app. Opening an app, a search in an app the media area does not know, questions and typing
 * are this lane's own forms.
 */
internal object TvWishes {
    const val MAX_TEXT = 200
    const val MAX_QUERY = TvTyping.MAX

    private val options = setOf(RegexOption.IGNORE_CASE)
    private const val TV = "(?:[\\p{L}-]{0,20}fernseher|fernsehgerät|fernsehgeraet|fernsehapparat|glotze|flimmerkiste|" +
        "(?:smart[-\\s]?)?tv)"
    private const val ADJ = "(?:(?:großen|grossen|kleinen|neuen|alten)\\s+)?"
    private const val ROOM = "(?:\\s+(?:im|in\\s+der|in\\s+dem)\\s+\\p{L}[\\p{L}\\p{N}-]{1,30})?"
    private const val END = "(?![\\p{L}\\p{N}])"
    /** The television as the place. */
    private val place = Regex("(?:^|\\s)(?:am|aufm|auf\\s+(?:dem|den|meinem|meinen|unserem|unseren))\\s+$ADJ$TV$ROOM$END", options)
    /** The television as the subject or owner of the apps: „der Fernseher“, „vom Fernseher“. */
    private const val SUBJECT = "(?:der|mein|unser|vom|von\\s+(?:dem|meinem|unserem)|des)\\s+$ADJ$TV$ROOM"
    private val televisionWord = Regex("(?:^|[^\\p{L}])(?:[\\p{L}-]{0,20}fernseher|fernsehgerät|fernsehgeraet|fernsehapparat|" +
        "glotze|flimmerkiste|(?:smart[-\\s]?)?tv)$END", options)

    private const val LEAD = "(?:(?:hey|hallo|hi|ok|okay|bitte|continuum)[,!]?\\s+){0,3}"
    private const val POLITE = "(?:(?:mir|uns|mal|bitte|kurz|doch|jetzt|einmal|gleich|noch)\\s+){0,4}"
    /** „die App Netflix“, „der ARD Mediathek“: an article and the word „App“ before the name are not the name. */
    private const val THE_APP = "(?:(?:die|der|den|dem|das)\\s+)?(?:app\\s+)?"
    private const val APP = "(?<app>[\\p{L}\\p{N}][\\p{L}\\p{N}+&.'’ -]{0,39}?)"
    private const val APP_WORD = "(?:[-\\s]app)?"
    private const val OPEN = "(?:öffnen|oeffnen|starten|aufmachen|aufrufen)"
    private const val ASK = "(?:kannst|könntest|koenntest|würdest|wuerdest)\\s+du"
    private const val TAIL = "(?:\\s+bitte)?"
    /** „Ich möchte Netflix am Fernseher öffnen“: the owner's wish in the first person, not part of the app's name. */
    private const val WANT = "(?:(?:ich|wir)\\s+(?:will|wollen|möchte|moechte|möchten|moechten|würde|wuerde|würden|wuerden)\\s+" +
        "(?:(?:gern|gerne|jetzt|mal|bitte|kurz)\\s+){0,2})?"

    private val openForms = listOf(
        Regex("^$LEAD(?:öffne|oeffne|starte|start)\\s+$POLITE$THE_APP$APP$APP_WORD$TAIL$", options),
        Regex("^$LEAD(?:mach|mache)\\s+$POLITE$THE_APP$APP$APP_WORD\\s+(?:auf|an)$TAIL$", options),
        Regex("^$LEAD(?:ruf|rufe)\\s+$POLITE$THE_APP$APP$APP_WORD\\s+auf$TAIL$", options),
        Regex("^$LEAD$WANT$THE_APP$APP$APP_WORD\\s+$OPEN$TAIL$", options))
    private val politeOpen = Regex("^$LEAD$ASK\\s+$POLITE$THE_APP$APP$APP_WORD\\s+$OPEN$TAIL$", options)
    /** „Öffne Netflix am Fernseher und such nach Inception“: the app, then the search in it. */
    private val openThenSearch = Regex("^$LEAD(?:öffne|oeffne|starte|start)\\s+$POLITE$THE_APP$APP$APP_WORD\\s+und\\s+" +
        "(?:(?:dann|da|dort|darin)\\s+)?(?:such|suche)\\s+(?:(?:dann|da|dort|darin)\\s+)?(?:nach\\s+)?(?<q>.+?)$TAIL$", options)

    private val searchInApp = Regex("^$LEAD(?<verb>such|suche|finde|find|zeig|zeige|spiel|spiele)\\s+$POLITE(?:nach\\s+)?" +
        "(?<q>.+)\\s+(?:auf|bei|in)\\s+$THE_APP$APP$APP_WORD(?:\\s+ab)?$TAIL$", options)
    private val searchAppFirst = Regex("^$LEAD(?<verb>such|suche)\\s+$POLITE(?:auf|bei|in)\\s+$THE_APP$APP$APP_WORD\\s+" +
        "nach\\s+(?<q>.+?)$TAIL$", options)
    private val searchAnywhere = Regex("^$LEAD(?:such|suche)\\s+$POLITE(?:nach\\s+)?(?<q>.+?)$TAIL$", options)
    private val searchThere = Regex("^$LEAD(?:such|suche)\\s+$POLITE(?:dort|da|darin|drin|in\\s+der\\s+app)\\s+nach\\s+" +
        "(?<q>.+?)$TAIL$", options)
    private val typeForm = Regex("^$LEAD(?:tipp|tippe|gib|gebe)\\s+$POLITE(?<q>.+?)\\s+ein$TAIL$", options)
    private val videoForm = Regex("^$LEAD(?:spiel|spiele|zeig|zeige|öffne|oeffne|starte|start)\\s+$POLITE(?:(?:das|dieses)\\s+)?" +
        "(?:video\\s+)?<link>(?:\\s+ab)?$TAIL$", options)

    private val listSubject = Regex("^$LEAD(?:welche|was\\s+für|was\\s+fuer)\\s+apps?\\s+(?:hat|kennt)\\s+$SUBJECT" +
        "(?:\\s+(?:alles|drauf|installiert))?$END$", options)
    private val listShow = Regex("^$LEAD(?:zeig|zeige|nenn|nenne|sag|lies)\\s+$POLITE(?:die|alle)\\s+apps\\s+$SUBJECT$END$", options)
    private val listAt = Regex("^$LEAD(?:welche|was\\s+für|was\\s+fuer)\\s+apps?\\s+(?:sind|gibt\\s+es|gibts|habe\\s+ich|" +
        "hab\\s+ich|haben\\s+wir|hast\\s+du)(?:\\s+(?:alles|drauf|installiert|da))?$", options)
    private val refresh = Regex("^$LEAD(?:lies|lese|lade|hol|hole)\\s+$POLITE(?:die\\s+)?apps\\s+$SUBJECT\\s+neu(?:\\s+ein)?$END$", options)
    private val refreshUpdate = Regex("^$LEAD(?:aktualisiere|aktualisier)\\s+$POLITE(?:die\\s+)?apps\\s+$SUBJECT$END$", options)
    private val runningAt = Regex("^$LEAD(?:welche\\s+app\\s+(?:läuft|laeuft|ist\\s+(?:offen|geöffnet|geoeffnet))|" +
        "was\\s+für\\s+eine\\s+app\\s+(?:läuft|laeuft))(?:\\s+(?:gerade|jetzt|da))?$", options)
    private val abilitiesAt = Regex("^$LEAD(?:was|welche\\s+sachen)\\s+(?:kannst|könntest|koenntest)\\s+du(?:\\s+alles)?" +
        "(?:\\s+(?:machen|tun|steuern|bedienen|anklicken))?$", options)
    private val abilitiesWith = Regex("^$LEAD(?:was|welche\\s+sachen)\\s+(?:kannst|könntest|koenntest)\\s+du\\s+(?:alles\\s+)?" +
        "mit\\s+(?:dem|meinem|unserem)\\s+$ADJ$TV$ROOM\\s+(?:machen|tun|anfangen|steuern)$END$", options)

    /** A sentence that starts like a question is one, with or without its question mark (the words of [HomeCommandParser]). */
    private val questionStart = Regex("^$LEAD(?:ist|sind|läuft|laeuft|was|wie|warum|wieso|weshalb|welche|welcher|welches|wo|" +
        "wer|wann|hat|hast|bist|kann|darf|soll|sollte|könnte|koennte|muss|wird|geht)$END", options)
    /** A negation anywhere: „Öffne Netflix am Fernseher nicht“ must never open Netflix, „Gib nichts ein“ type nothing. */
    private val negation = Regex("(?:^|\\s)(?:nicht|nichts|kein|keine|keinen|keinem|keiner|keines|keins|nie|niemals)$END", options)
    /** Another device as the place („am Handy“, „ins Navi“, „auf dem Tablet“): a follow-up naming it is not for the television. */
    private val elsewhere = Regex("(?:^|\\s)(?:am|aufm|im|ins|auf\\s+(?:dem|den|das|meinem|meinen|unserem|unseren)|" +
        "in\\s+(?:das|den|die|dem|der|mein|meinem|meine|meinen|unser|unserem))\\s+[\\p{L}-]{0,20}(?:handy|telefon|smartphone|" +
        "tablet|laptop|computer|rechner|browser|navi|navigationsgerät|navigationsgeraet|auto|radio|pc)$END", options)

    private val edge = Regex("^[\\s\"'„“”‚‘’«»]+|[\\s\"'„“”‚‘’«».!,;:]+$")
    private val spaces = Regex("\\s{2,}")

    /**
     * The wish in [raw], or null when the sentence is not one about the television's apps. [knownApp] tells whether a
     * name after „auf“ is an app at all (the catalogue, or the paired television's own list): „Such Filme auf
     * Deutsch am Fernseher“ is a search for „Filme auf Deutsch“, not one in an app „Deutsch“.
     */
    fun parse(raw: String?, knownApp: (String) -> Boolean = { TvApps.entry(it) != null }): TvWish? {
        val text = clean(raw) ?: return null
        val asked = raw?.trimEnd()?.endsWith("?") == true || questionStart.containsMatchIn(text)
        if (listSubject.matches(text) || listShow.matches(text)) return TvWish.ListApps
        if (refresh.matches(text) || refreshUpdate.matches(text)) return TvWish.RefreshApps
        if (abilitiesWith.matches(text)) return TvWish.Abilities
        // A link is one word; it is held apart so that its characters never meet a form.
        val link = text.split(' ').firstNotNullOfOrNull { word ->
            (MediaReferences.parse(word.trimEnd('.', ',', '!', '?')) as? MediaReference.YouTubeVideo)?.let { word to it }
        }
        val linked = link?.let { text.replace(it.first, "<link>") } ?: text
        val rest = withoutPlace(linked) ?: return null
        if (negation.containsMatchIn(rest)) return null
        if (listAt.matches(rest)) return TvWish.ListApps
        if (runningAt.matches(rest)) return TvWish.RunningApp
        if (abilitiesAt.matches(rest)) return TvWish.Abilities
        if (link != null) return if (!asked && videoForm.matches(rest)) TvWish.Video(link.second) else null
        if (rest.contains("<link>")) return null
        politeOpen.matchEntire(rest)?.let { return open(it) }
        // The media area reads its own polite forms („Kannst du … auf dem Fernseher abspielen?“).
        media(text)?.let { return it }
        if (asked) return null
        typeForm.matchEntire(rest)?.let { return query(it)?.let(TvWish::Type) }
        searchThere.matchEntire(rest)?.let { return query(it)?.let { q -> TvWish.Search(null, q) } }
        (searchAppFirst.matchEntire(rest) ?: searchInApp.matchEntire(rest))?.let { match ->
            val app = TvApps.spokenName(match.groups["app"]!!.value)
            // „Such Inception auf Netflix und mach lauter“: an app and a second order, not one app name (as in [open]).
            val second = joined.find(app)
            if (second != null && knownApp(app.substring(0, second.range.first).trim())) return null
            val q = query(match)
            val play = match.groups["verb"]?.value?.lowercase()?.startsWith("spiel") == true
            if (q != null && app.isNotEmpty() && second == null && knownApp(app)) return TvWish.Search(app, q, play)
            if (q != null && play) return null
        }
        searchAnywhere.matchEntire(rest)?.let { return query(it)?.let { q -> TvWish.Search(null, q) } }
        openThenSearch.matchEntire(rest)?.let { match ->
            val app = open(match) as? TvWish.OpenApp ?: return null
            return query(match)?.let { TvWish.Search(app.app, it) }
        }
        openForms.firstNotNullOfOrNull { it.matchEntire(rest) }?.let { return open(it) }
        return null
    }

    /**
     * The two short forms that follow this lane's own television order without the television named again: „Tipp
     * Inception ein“, „Such dort nach Inception“ – not negated, and not when they name another device („am Handy“).
     * The caller decides whether such an order was just given.
     */
    fun followUp(raw: String?): TvWish? {
        if (raw?.trimEnd()?.endsWith("?") == true) return null
        val text = clean(raw) ?: return null
        if (negation.containsMatchIn(text) || elsewhere.containsMatchIn(text)) return null
        typeForm.matchEntire(text)?.let { return query(it)?.let(TvWish::Type) }
        searchThere.matchEntire(text)?.let { return query(it)?.let { q -> TvWish.Search(null, q) } }
        return null
    }

    /** true when [spoken] (a device the owner named) is a television, not a projector or a radio. */
    fun namesTelevision(spoken: String): Boolean = televisionWord.containsMatchIn(spoken)

    private fun clean(raw: String?): String? {
        if (raw == null || raw.length > MAX_TEXT) return null
        if (raw.any { it.isISOControl() || Character.getType(it) == Character.FORMAT.toInt() }) return null
        val text = spaces.replace(edge.replace(raw.trim().trimEnd('?', '!', '.', ' '), ""), " ").trim()
        return text.ifEmpty { null }
    }

    /** [text] without the one television it names as the place; null when it names none or two. */
    private fun withoutPlace(text: String): String? {
        val places = place.findAll(text).take(2).toList()
        if (places.size != 1) return null
        val found = places[0]
        val rest = spaces.replace(text.substring(0, found.range.first) + " " + text.substring(found.range.last + 1), " ")
            .trim().trimEnd(',', ';', ':', '.', '!', '?', ' ')
        return rest.ifEmpty { null }
    }

    /** The media area's wish, when it names this television as the place. */
    private fun media(text: String): TvWish? {
        val wish = MediaWishes.parse(text) ?: return null
        if (wish.target.kind != MediaTarget.Kind.TELEVISION || !namesTelevision(wish.target.spoken)) return null
        return when (wish) {
            is MediaWish.Search -> bounded(wish.query)?.let { TvWish.Search(wish.service.label, it) }
            is MediaWish.Play -> bounded(wish.query)?.let { q ->
                wish.service?.let { TvWish.Search(it.label, q, play = true) } ?: TvWish.PlayWithoutApp(q)
            }
            is MediaWish.NewestFromChannel -> bounded(wish.channel)?.let(TvWish::NewestVideo)
            // Pause, volume, radio and links stay with the media area or are read above.
            else -> null
        }
    }

    private fun open(match: MatchResult): TvWish? {
        val app = TvApps.spokenName(match.groups["app"]!!.value)
        if (app.isEmpty() || app.length > TvApps.MAX_SPOKEN || app.none { it.isLetterOrDigit() }) return null
        val lower = app.lowercase()
        // „Öffne die Suche am Fernseher“ is not an app: the search of an app cannot be opened from here.
        if (lower in searchWords) return TvWish.OpenSearch
        // Two orders in one („Öffne Netflix und mach lauter“) are not read as one app name.
        if (lower in notApps || joined.containsMatchIn(lower)) return null
        return TvWish.OpenApp(app)
    }

    private val joined = Regex("(?:^|\\s)(?:und|dann|danach|oder)(?:\\s|$)", RegexOption.IGNORE_CASE)

    /** The search field or keyboard of an app: the owner opens it, this lane types into it. */
    private val searchWords = setOf("suche", "die suche", "suchfeld", "das suchfeld", "suchleiste", "die suchleiste",
        "tastatur", "die tastatur", "die suchfunktion", "suchfunktion")

    /** Words that name a part of the television or of what plays, never an app („Öffne die Suche am Fernseher“). */
    private val notApps = setOf("fernseher",
        "den fernseher", "tv", "menü", "menue", "das menü", "quelle", "quellen", "die quelle", "die quellen", "eingang",
        "einstellungen", "die einstellungen", "ton", "den ton", "licht", "das licht", "musik", "die musik", "video",
        "das video", "film", "den film", "serie", "die serie", "folge", "die folge", "sender", "den sender", "programm",
        "das programm", "lautstärke", "lautstaerke", "die lautstärke", "startseite", "die startseite", "home")

    private fun query(match: MatchResult): String? = bounded(match.groups["q"]!!.value)

    private fun bounded(raw: String): String? {
        val text = spaces.replace(edge.replace(raw, ""), " ").trim()
        return text.takeIf { it.length in 1..MAX_QUERY && it.any { c -> c.isLetterOrDigit() } }
    }
}
