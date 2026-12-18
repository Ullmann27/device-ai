package at.heinz.deviceai.smarthome

import at.heinz.deviceai.cognitive.OwnerUnderstandingLexicon

/** One app on the television, as the television itself named it. */
internal data class TvApp(
    /** The television's own identifier: Samsung's app id („3201907018807“, „org.tizen.browser“), LG's („netflix“). */
    val id: String,
    /** The name the television shows; display text, bounded. */
    val name: String,
    /** Samsung's `app_type` from its own list (2 = web app); null where the television gave none. */
    val kind: Int? = null
) {
    init {
        require(TvApps.validId(id)) { "Not an app id." }
        require(name.isNotBlank() && name.length <= TvApps.MAX_NAME) { "Not an app name." }
    }
}

/** Where the stored app list came from. */
internal enum class TvAppSource {
    NONE,
    /** The television listed its apps itself (Samsung `ed.installedApp.get`, LG `listLaunchPoints`). */
    LISTED,
    /**
     * A Samsung television that gives no list: well-known apps were asked one by one at its REST address
     * (`/api/v2/applications/<id>`), and only those it answered for with their name are kept.
     */
    CONFIRMED
}

internal sealed interface TvAppMatch {
    data class Found(val app: TvApp) : TvAppMatch
    /** Several apps fit what the owner said; he is asked which one. */
    data class Ambiguous(val apps: List<TvApp>) : TvAppMatch
    data object None : TvAppMatch
}

/**
 * A well-known television app: the names the owner may say for it and the identifiers a community list reports for
 * Samsung. [onlyApp]: the name is never also a station's („Netflix“ yes, „ARTE“ no), so „Schalte den Fernseher auf
 * Netflix“ may be read as the app.
 */
internal data class TvAppEntry(val name: String, val spoken: List<String>, val samsungIds: List<String> = emptyList(),
                               val onlyApp: Boolean = true)

/**
 * The television's apps: matching a spoken name against the list the television gave, and a short catalogue of
 * well-known apps.
 *
 * The television's own list is the source. The catalogue only supplies spoken names („Amazon Prime“ for „Prime
 * Video“, „Disney Plus“ for „Disney+“) and, for Samsung sets that no longer list their apps, identifiers to ask the
 * set about one by one – an identifier counts only once the television answered for it with its own name.
 *
 * Samsung identifiers: the community list of `xchwarze/samsung-tv-ws-api`, APPLICATIONS.md at the repository root
 * (https://github.com/xchwarze/samsung-tv-ws-api/blob/master/APPLICATIONS.md), which names
 * https://tavicu.github.io/homebridge-samsung-tizen/extra/applications.html as its source („IDs are not guaranteed to
 * work on your TV … In many cases IDs changed around 2020+“). Facts only, nothing of the library is copied. Spoken
 * variants of YouTube and Spotify come from [OwnerUnderstandingLexicon]; none is added here.
 */
internal object TvApps {
    const val MAX_APPS = 120
    const val MAX_NAME = 60
    const val MAX_SPOKEN = 40
    /** At most this many names are read out; the rest are counted. */
    const val MAX_SPOKEN_LIST = 12
    const val MAX_CHOICES = 4
    private val ID = Regex("[A-Za-z0-9][A-Za-z0-9._-]{0,127}")

    fun validId(id: String?): Boolean = id != null && ID.matches(id)

    private fun heard(name: String): List<String> =
        OwnerUnderstandingLexicon.STATIC.firstOrNull { it.name.equals(name, ignoreCase = true) }?.heardAs.orEmpty()

    val CATALOGUE: List<TvAppEntry> = listOf(
        TvAppEntry("Netflix", listOf("Netflix"), listOf("11101200001", "3201907018807")),
        TvAppEntry("YouTube", listOf("YouTube") + heard("YouTube"), listOf("111299001912")),
        TvAppEntry("YouTube Kids", listOf("YouTube Kids"), listOf("3201611010983")),
        TvAppEntry("Prime Video", listOf("Prime Video", "Amazon Prime", "Amazon Prime Video", "Amazon Video", "Prime"),
            listOf("3201512006785", "3201910019365")),
        TvAppEntry("Disney+", listOf("Disney+", "Disney Plus", "Disney"), listOf("3201901017640", "3202009021709", "3202204027038")),
        TvAppEntry("Apple TV", listOf("Apple TV", "Apple TV+", "Apple TV Plus"), listOf("3201807016597")),
        TvAppEntry("Spotify", listOf("Spotify") + heard("Spotify"), listOf("3201606009684")),
        TvAppEntry("DAZN", listOf("DAZN", "Dazone", "Da Zone"), listOf("3201806016390")),
        TvAppEntry("Joyn", listOf("Joyn"), listOf("3201502001386")),
        TvAppEntry("RTL+", listOf("RTL+", "RTL Plus"), listOf("3201908018988")),
        TvAppEntry("MagentaTV", listOf("MagentaTV", "Magenta TV"), listOf("3201907018746")),
        TvAppEntry("Paramount+", listOf("Paramount+", "Paramount Plus"), listOf("3201710014981", "3202110025305")),
        TvAppEntry("SkyShowtime", listOf("SkyShowtime", "Sky Showtime"), listOf("3202208028071")),
        TvAppEntry("Pluto TV", listOf("Pluto TV"), listOf("3201808016802")),
        TvAppEntry("Twitch", listOf("Twitch"), listOf("3202203026841")),
        TvAppEntry("Plex", listOf("Plex"), listOf("3201512006963")),
        TvAppEntry("Deezer", listOf("Deezer"), listOf("3201608010191")),
        TvAppEntry("ARD Mediathek", listOf("ARD Mediathek", "ARD-Mediathek"), listOf("3201412000679")),
        TvAppEntry("ZDF Mediathek", listOf("ZDF Mediathek", "ZDFmediathek"), listOf("3201705012365")),
        TvAppEntry("ARTE", listOf("ARTE", "arte Mediathek"), listOf("3202011022316"), onlyApp = false),
        // ORF's streaming app was renamed from „ORF TVthek“; no Samsung identifier is known for it, only the
        // television's own list can name it.
        TvAppEntry("ORF ON", listOf("ORF ON", "ORF TVthek", "ORF TV-Thek", "TVthek")),
        TvAppEntry("Internet", listOf("Internet", "Browser", "Webbrowser", "Internet-Browser"),
            listOf("org.tizen.browser", "3201907018784", "3202010022079"), onlyApp = false))

    /** Comparison key: letters and digits in lower case; „+“ is spoken „plus“ (Disney+ = Disney Plus). */
    fun key(name: String): String = OwnerUnderstandingLexicon.letters(name.take(MAX_SPOKEN * 3).replace("+", " plus "))

    private val groups: Map<String, TvAppEntry> = buildMap {
        CATALOGUE.forEach { entry -> (entry.spoken + entry.name).forEach { putIfAbsent(key(it), entry) } }
    }

    /** One key for every name of the same app („amazonprime“ and „primevideo“ alike). */
    private fun canonical(key: String): String = groups[key]?.let { key(it.name) } ?: key

    /** The catalogue entry a spoken name or an app's own name belongs to, if any. */
    fun entry(name: String): TvAppEntry? = groups[key(name)]

    /** true for a name that is always an app and never a station („Netflix“, „Disney Plus“). */
    fun clearlyApp(spoken: String): Boolean = entry(spoken.trim())?.onlyApp == true

    /** The owner's words without „die App“ around them („die App Netflix“, „Netflix-App“). */
    fun spokenName(spoken: String): String = spoken.trim().trim('„', '“', '"', '\'')
        .replace(Regex("^(?:die\\s+|der\\s+)?app\\s+", RegexOption.IGNORE_CASE), "")
        .replace(Regex("[-\\s]app$", RegexOption.IGNORE_CASE), "").trim()

    /**
     * The app of [apps] the owner means by [spoken]: the same name or a name of the same app first („Disney Plus“ for
     * „Disney+“), then a name that begins with or contains what he said („ORF“ for „ORF ON“, „Mediathek“). One name
     * twice in the list (the same app under two identifiers) counts once, in the television's order.
     */
    fun resolve(spoken: String, apps: List<TvApp>): TvAppMatch {
        if (spoken.length > MAX_SPOKEN * 2) return TvAppMatch.None
        val wanted = key(spokenName(spoken))
        if (wanted.length < 2 || apps.isEmpty()) return TvAppMatch.None
        val named = apps.distinctBy { key(it.name) }.filter { key(it.name).isNotEmpty() }
        val target = canonical(wanted)
        val exact = named.filter { canonical(key(it.name)) == target }
        if (exact.isNotEmpty()) return choose(exact)
        val partial = named.filter { app ->
            val own = key(app.name)
            (wanted.length >= 3 && own.startsWith(wanted)) || (own.length >= 5 && wanted.startsWith(own)) ||
                (wanted.length >= 4 && own.contains(wanted))
        }
        return choose(partial)
    }

    private fun choose(apps: List<TvApp>): TvAppMatch = when (apps.size) {
        0 -> TvAppMatch.None
        1 -> TvAppMatch.Found(apps[0])
        else -> TvAppMatch.Ambiguous(apps.take(MAX_CHOICES))
    }

    /** „Netflix, YouTube und Disney+“; more than [MAX_SPOKEN_LIST] names end in „und 11 weitere“. */
    fun names(apps: List<TvApp>): String {
        val unique = apps.distinctBy { key(it.name) }
        val shown = unique.take(MAX_SPOKEN_LIST).map { it.name }
        val more = unique.size - shown.size
        return when {
            shown.isEmpty() -> ""
            more > 0 -> shown.joinToString(", ") + " und $more weitere"
            shown.size == 1 -> shown[0]
            else -> shown.dropLast(1).joinToString(", ") + " und " + shown.last()
        }
    }

    /** The app list for the owner, honest about where it came from. */
    fun listing(apps: List<TvApp>, source: TvAppSource, label: String): String {
        val count = apps.distinctBy { key(it.name) }.size
        return when {
            count == 0 && source == TvAppSource.LISTED -> "Der $label hat mir keine Apps genannt."
            count == 0 -> "Der $label gibt mir seine App-Liste nicht und hat mir auch keine bekannte App bestätigt."
            source == TvAppSource.CONFIRMED -> "Seine vollständige App-Liste gibt der $label nicht heraus. Bestätigt hat " +
                "er mir ${if (count == 1) "diese bekannte App" else "diese $count bekannten Apps"}: ${names(apps)}."
            else -> "Am $label ${if (count == 1) "ist eine App" else "sind $count Apps"}: ${names(apps)}."
        }
    }

    /** „Welche meinst du: 1. YouTube, 2. YouTube Kids?“ */
    fun question(apps: List<TvApp>): String =
        "Welche meinst du: " + apps.mapIndexed { index, app -> "${index + 1}. ${app.name}" }.joinToString(", ") + "?"
}

/**
 * What may be typed into the television's open keyboard: a title or a search in the owner's words, one line,
 * bounded. Never digits alone – the open field could be a PIN pad (a profile lock, a purchase), and choosing a
 * profile or confirming a purchase is never this lane's. Nothing confirms the field afterwards (no ENTER).
 */
internal object TvTyping {
    /** Also the bound of a search the recogniser takes ([TvWishes.MAX_QUERY]). */
    const val MAX = 80

    fun allowed(text: String): Boolean = refusal(text) == null

    /** Why [text] is not typed, in one sentence for the owner; null when it may be. */
    fun refusal(text: String): String? = when {
        text.isEmpty() || text.length > MAX || text.trim() != text -> "Das ist kein Text, den ich eintippe."
        text.any { it.isISOControl() || Character.getType(it) == Character.FORMAT.toInt() } -> "Das ist kein Text, den ich eintippe."
        text.none { it.isLetter() } -> "Nur Ziffern und Zeichen tippe ich nicht ein – das Feld könnte nach einer PIN fragen. " +
            "Gib „$text“ bitte selbst mit der Fernbedienung ein."
        else -> null
    }
}
