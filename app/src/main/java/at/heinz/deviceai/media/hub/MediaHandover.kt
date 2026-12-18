package at.heinz.deviceai.media.hub

/**
 * How well a handover is backed by a primary source. The adapter that turns a [MediaLaunch] into an Android intent
 * must check with the package manager that an activity really takes it before it is offered, whatever the basis.
 */
enum class MediaBasis {
    /** Android's or the service's own documentation describes exactly this intent or link. */
    DOCUMENTED,
    /** The service names the app for this host in its asset links and the address is the one its own pages use. */
    APP_LINK,
    /** Known from observation only; no primary source describes it. */
    UNCONFIRMED
}

/**
 * One thing Android is asked to do for a media wish, as plain data: an intent without any Android class.
 * [uri] is empty when the action has no data, [packageName] is empty when any app may take it (the browser as the
 * fallback). [summary] is the sentence for the owner's confirmation; it repeats the owner's own words bounded and
 * without characters that mean something to the stage.
 *
 * Starting another app is an effect outside Continuum: a launch is only ever carried out through the common
 * ToolGate with the owner's confirmation, never from here.
 */
data class MediaLaunch(
    val service: MediaService?,
    val action: String,
    val uri: String,
    val packageName: String,
    val extras: Map<String, String>,
    val basis: MediaBasis,
    val summary: String
)

/**
 * Builds the handovers to the apps of the phone. Every text of the owner goes into an address percent-encoded
 * ([MediaText.encode]); an identifier comes from a [MediaReference], which is valid by construction.
 *
 * Sources (read 2026-12-18):
 * - Android, "Common intents", "Play music based on a search query": `MEDIA_PLAY_FROM_SEARCH` with
 *   `EXTRA_MEDIA_FOCUS` and `QUERY`.
 * - Spotify, "Content linking" (Android): `ACTION_VIEW` on an `open.spotify.com` link, the own package name in
 *   `EXTRA_REFERRER` and, for attribution, in `utm_campaign`.
 * - YouTube: `https://www.youtube.com/watch?v=VIDEO_ID` and `…/channel/CHANNEL_ID` are the addresses of the
 *   documented feed format; `…/results?search_query=` and `…/@handle` are the site's own addresses (observed).
 * - Netflix publishes no developer documentation; only its asset links name the app for `www.netflix.com`.
 */
object MediaHandover {
    const val ACTION_VIEW = "android.intent.action.VIEW"
    /** Start the app [MediaLaunch.packageName] on its own start screen (its launcher entry); no data. */
    const val ACTION_MAIN = "android.intent.action.MAIN"
    const val ACTION_PLAY_FROM_SEARCH = "android.media.action.MEDIA_PLAY_FROM_SEARCH"
    const val EXTRA_FOCUS = "android.intent.extra.focus"
    const val EXTRA_ARTIST = "android.intent.extra.artist"
    const val EXTRA_ALBUM = "android.intent.extra.album"
    const val EXTRA_TITLE = "android.intent.extra.title"
    const val EXTRA_PLAYLIST = "android.intent.extra.playlist"
    const val EXTRA_QUERY = "query"
    const val EXTRA_REFERRER = "android.intent.extra.REFERRER"
    /** "Unstructured" and "Any" search mode of the common intent. */
    const val FOCUS_UNSTRUCTURED = "vnd.android.cursor.item/*"
    const val FOCUS_ARTIST = "vnd.android.cursor.item/artist"
    const val FOCUS_ALBUM = "vnd.android.cursor.item/album"
    const val FOCUS_TITLE = "vnd.android.cursor.item/audio"
    const val FOCUS_PLAYLIST = "vnd.android.cursor.item/playlist"
    const val MAX_QUERY = 120

    /** What the owner wants to hear, as far as the wording says it. */
    enum class MusicFocus { UNSTRUCTURED, ARTIST, ALBUM, TITLE, PLAYLIST }

    /**
     * The handovers for [reference], best first: the service's app, then the same address for any app.
     * [ownPackage]: this app's id for Spotify's referrer and attribution; empty sends neither.
     */
    fun open(reference: MediaReference, ownPackage: String = ""): List<MediaLaunch> = when (reference) {
        is MediaReference.YouTubeVideo -> {
            val time = if (reference.startSeconds > 0) "&t=${reference.startSeconds}s" else ""
            view(MediaService.YOUTUBE, "https://www.youtube.com/watch?v=${reference.videoId}$time", MediaBasis.APP_LINK,
                "Das Video in YouTube öffnen")
        }
        is MediaReference.YouTubeChannel -> view(MediaService.YOUTUBE,
            "https://www.youtube.com/channel/${reference.channelId}", MediaBasis.APP_LINK, "Den Kanal in YouTube öffnen")
        is MediaReference.YouTubeHandle -> view(MediaService.YOUTUBE,
            "https://www.youtube.com/@${MediaText.encode(reference.handle)}", MediaBasis.UNCONFIRMED,
            "Den Kanal @${MediaText.plain(reference.handle, 40)} in YouTube öffnen")
        is MediaReference.SpotifyItem -> {
            val own = ownPackage.takeIf(MediaText::isAppId)
            val address = "https://open.spotify.com/${reference.kind.word}/${reference.id}" +
                (own?.let { "?utm_campaign=$it" } ?: "")
            val extras = own?.let { mapOf(EXTRA_REFERRER to "android-app://$it") } ?: emptyMap()
            val summary = "Den Link in Spotify öffnen"
            listOf(MediaLaunch(MediaService.SPOTIFY, ACTION_VIEW, address, MediaService.SPOTIFY.packageName, extras,
                MediaBasis.DOCUMENTED, summary),
                MediaLaunch(MediaService.SPOTIFY, ACTION_VIEW, address, "", emptyMap(), MediaBasis.DOCUMENTED, summary))
        }
        is MediaReference.NetflixTitle -> view(MediaService.NETFLIX,
            "https://www.netflix.com/title/${reference.titleId}", MediaBasis.APP_LINK, "Den Titel in Netflix öffnen")
    }

    /** A search at [service] for the owner's words; empty when [query] holds nothing to search for. */
    fun search(service: MediaService, query: String): List<MediaLaunch> {
        val words = MediaText.plain(query, MAX_QUERY)
        if (!MediaText.hasContent(words)) return emptyList()
        val encoded = MediaText.encode(words)
        val summary = "In ${service.label} nach „$words“ suchen"
        return when (service) {
            MediaService.YOUTUBE -> view(service, "https://www.youtube.com/results?search_query=$encoded",
                MediaBasis.UNCONFIRMED, summary)
            MediaService.YOUTUBE_MUSIC -> view(service, "https://music.youtube.com/search?q=$encoded",
                MediaBasis.UNCONFIRMED, summary)
            MediaService.SPOTIFY -> view(service, "https://open.spotify.com/search/$encoded", MediaBasis.UNCONFIRMED, summary)
            MediaService.NETFLIX -> view(service, "https://www.netflix.com/search?q=$encoded", MediaBasis.UNCONFIRMED, summary)
        }
    }

    /**
     * "Play …" as Android's common intent. Without a service it goes to whatever music app the owner chose on the
     * phone, as the Android guide describes ([MediaBasis.DOCUMENTED]). Addressed to Spotify it is
     * [MediaBasis.UNCONFIRMED]: Spotify does not document that its app takes it. YouTube and Netflix are video
     * services and get a search instead. Empty when [query] holds nothing to play.
     */
    fun play(service: MediaService?, query: String, focus: MusicFocus = MusicFocus.UNSTRUCTURED): List<MediaLaunch> {
        val words = MediaText.plain(query, MAX_QUERY)
        if (!MediaText.hasContent(words)) return emptyList()
        val extras = LinkedHashMap<String, String>()
        when (focus) {
            MusicFocus.UNSTRUCTURED -> extras[EXTRA_FOCUS] = FOCUS_UNSTRUCTURED
            MusicFocus.ARTIST -> { extras[EXTRA_FOCUS] = FOCUS_ARTIST; extras[EXTRA_ARTIST] = words }
            MusicFocus.ALBUM -> { extras[EXTRA_FOCUS] = FOCUS_ALBUM; extras[EXTRA_ALBUM] = words }
            MusicFocus.TITLE -> { extras[EXTRA_FOCUS] = FOCUS_TITLE; extras[EXTRA_TITLE] = words }
            MusicFocus.PLAYLIST -> { extras[EXTRA_FOCUS] = FOCUS_PLAYLIST; extras[EXTRA_PLAYLIST] = words }
        }
        extras[EXTRA_QUERY] = words
        val where = service?.label ?: "der Musik-App des Handys"
        val launch = MediaLaunch(service, ACTION_PLAY_FROM_SEARCH, "", service?.packageName.orEmpty(), extras,
            if (service == null) MediaBasis.DOCUMENTED else MediaBasis.UNCONFIRMED, "„$words“ in $where abspielen")
        return when (service) {
            null -> listOf(launch)
            // An app that does not take the play intent still gets the owner's words as a search.
            MediaService.SPOTIFY, MediaService.YOUTUBE_MUSIC -> listOf(launch) + search(service, words)
            // The common intent is for music; the video services get the search only.
            MediaService.YOUTUBE, MediaService.NETFLIX -> search(service, words)
        }
    }

    /**
     * A live radio station: its own app first ([ACTION_MAIN] = the app's start screen), then its own website with the
     * station's player for any app (the browser). There is no stream address here on purpose: the station's operator
     * publishes none for foreign players (see [RadioStation]), and Continuum records nothing.
     */
    fun radio(station: RadioStation): List<MediaLaunch> = listOf(
        MediaLaunch(null, ACTION_MAIN, "", station.appPackage, emptyMap(), MediaBasis.APP_LINK, "Die ${station.appLabel} öffnen"),
        MediaLaunch(null, ACTION_VIEW, station.website, "", emptyMap(), MediaBasis.APP_LINK, "${station.websiteLabel} öffnen"))

    private fun view(service: MediaService, address: String, basis: MediaBasis, summary: String): List<MediaLaunch> = listOf(
        MediaLaunch(service, ACTION_VIEW, address, service.packageName, emptyMap(), basis, summary),
        MediaLaunch(service, ACTION_VIEW, address, "", emptyMap(), basis, summary))
}

/**
 * The address of YouTube's embedded player for the cinema screen and the identification YouTube requires with it.
 *
 * "API Clients that use the YouTube embedded player (including the YouTube IFrame Player API) must provide
 * identification through the HTTP Referer request header. […] the format is typically a fully qualified URL. Specify
 * HTTPS as the protocol. Within the URL, the domain name must be your application identifier" (YouTube API Services –
 * Required Minimum Functionality, read 2026-12-18). Without it the player reports error 153.
 */
object YouTubeEmbed {
    data class Request(val url: String, val referer: String)

    /**
     * [appId]: the id this app is installed under. [autoplay] may only be true when the owner asked for exactly this
     * video and the screen is visible ([CinemaScreen.placement]). Null when [appId] is not an application id.
     */
    fun request(video: MediaReference.YouTubeVideo, appId: String, autoplay: Boolean): Request? {
        if (!MediaText.isAppId(appId)) return null
        val referer = "https://" + appId.lowercase(java.util.Locale.ROOT)
        val url = StringBuilder("https://www.youtube.com/embed/").append(video.videoId)
            .append("?enablejsapi=1&origin=").append(MediaText.encode(referer))
        if (autoplay) url.append("&autoplay=1")
        if (video.startSeconds > 0) url.append("&start=").append(video.startSeconds)
        return Request(url.toString(), referer)
    }
}

/** Bounded, plain text and strict encoding for everything of the owner's words that leaves this package. */
object MediaText {
    private val appId = Regex("[A-Za-z][A-Za-z0-9_]*(?:\\.[A-Za-z][A-Za-z0-9_]*)+")
    private val spaces = Regex(" {2,}")

    /** An Android application id: at least two segments, each starting with a letter. */
    fun isAppId(value: String): Boolean = value.length <= 200 && appId.matches(value)

    fun hasContent(text: String): Boolean {
        var index = 0
        while (index < text.length) {
            val cp = text.codePointAt(index)
            if (Character.isLetterOrDigit(cp)) return true
            index += Character.charCount(cp)
        }
        return false
    }

    /**
     * One line of at most [max] characters: control, invisible, private-use and unpaired surrogate characters are
     * dropped, every kind of white space becomes one space, and the characters that mean something to the stage
     * (`[`, `]`, `|`) become spaces, so the owner's words can stand in a display without being read as a directive.
     */
    fun plain(text: String, max: Int): String {
        require(max in 1..10_000)
        val out = StringBuilder(minOf(text.length, max + 2))
        var index = 0
        // An oversized input is never walked whole.
        val end = minOf(text.length.toLong(), max.toLong() * 8 + 64).toInt()
        while (index < end) {
            val cp = text.codePointAt(index)
            index += Character.charCount(cp)
            val type = Character.getType(cp)
            when {
                cp == '['.code || cp == ']'.code || cp == '|'.code -> out.append(' ')
                Character.isWhitespace(cp) || type == Character.SPACE_SEPARATOR.toInt() ||
                    type == Character.LINE_SEPARATOR.toInt() || type == Character.PARAGRAPH_SEPARATOR.toInt() -> out.append(' ')
                Character.isISOControl(cp) || type == Character.FORMAT.toInt() || type == Character.SURROGATE.toInt() ||
                    type == Character.PRIVATE_USE.toInt() || type == Character.UNASSIGNED.toInt() -> Unit
                else -> out.appendCodePoint(cp)
            }
        }
        val clean = spaces.replace(out, " ").trim()
        if (clean.length <= max) return clean
        var cut = max
        if (Character.isHighSurrogate(clean[cut - 1])) cut--
        return clean.substring(0, cut).trimEnd()
    }

    /** RFC 3986 percent-encoding of the UTF-8 bytes; only unreserved characters stay as they are. */
    fun encode(text: String): String {
        val out = StringBuilder(text.length + 16)
        for (byte in text.toByteArray(Charsets.UTF_8)) {
            val value = byte.toInt() and 0xFF
            val c = value.toChar()
            if (c in 'A'..'Z' || c in 'a'..'z' || c in '0'..'9' || c == '-' || c == '.' || c == '_' || c == '~') out.append(c)
            else out.append('%').append(HEX[value ushr 4]).append(HEX[value and 0x0F])
        }
        return out.toString()
    }

    private const val HEX = "0123456789ABCDEF"
}
