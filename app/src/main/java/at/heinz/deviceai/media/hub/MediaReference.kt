package at.heinz.deviceai.media.hub

import java.net.URI
import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction
import java.util.Locale

/**
 * The services of the media area. [packageName] is the Android app that the service itself names for its web host in
 * `/.well-known/assetlinks.json` (read 2026-12-18: www.youtube.com, open.spotify.com, www.netflix.com,
 * music.youtube.com); Spotify's content-linking guide names `com.spotify.music` as well.
 */
enum class MediaService(val label: String, val packageName: String) {
    YOUTUBE("YouTube", "com.google.android.youtube"),
    YOUTUBE_MUSIC("YouTube Music", "com.google.android.apps.youtube.music"),
    SPOTIFY("Spotify", "com.spotify.music"),
    NETFLIX("Netflix", "com.netflix.mediaclient")
}

/**
 * A live radio station the owner can ask for by name. Only stations whose operator names its own app and website:
 * Ö3 – `https://oe3.orf.at/.well-known/assetlinks.json` names `at.orf.android.oe3` (read 2026-12-18), and the
 * station's website carries its live player („Im Zentrum des neuen Onlineauftritts steht der interaktive Ö3-Player
 * mit dem Livestream des Senders“, orf.at/stories/3448556, 18.11.2026).
 *
 * No stream address: a search of orf.at, oe3.orf.at and sound.orf.at on 2026-12-18 found no stream address that the
 * ORF publishes for foreign players – only addresses in third-party directories, which are not a source. So the
 * station plays in its own app or its own web player, never in Continuum, and nothing is recorded.
 */
enum class RadioStation(val label: String, val appPackage: String, val appLabel: String, val website: String,
                        val websiteLabel: String) {
    OE3("Ö3", "at.orf.android.oe3", "Ö3-App", "https://oe3.orf.at/", "oe3.orf.at")
}

/** The kinds of Spotify content that Spotify's "URIs and IDs" page names. */
enum class SpotifyKind(val word: String) { TRACK("track"), ALBUM("album"), ARTIST("artist"), PLAYLIST("playlist") }

/**
 * One piece of content at a service, identified by the service's own identifier. Every instance is valid by
 * construction: an identifier that does not have the service's form cannot be held, so nothing built from a
 * reference (a link, a player address) can carry foreign text.
 */
sealed interface MediaReference {
    val service: MediaService

    /** [startSeconds]: 0 = from the beginning. [short]: the link it came from was a Shorts link. */
    data class YouTubeVideo(val videoId: String, val startSeconds: Int = 0, val short: Boolean = false) : MediaReference {
        init {
            require(MediaIds.isYouTubeVideoId(videoId)) { "not a YouTube video id" }
            require(startSeconds in 0..MediaIds.MAX_START_SECONDS) { "start out of range" }
        }
        override val service: MediaService get() = MediaService.YOUTUBE
    }

    data class YouTubeChannel(val channelId: String) : MediaReference {
        init { require(MediaIds.isYouTubeChannelId(channelId)) { "not a YouTube channel id" } }
        override val service: MediaService get() = MediaService.YOUTUBE
    }

    /** [handle] without the leading `@`, in the owner's spelling (handles are not case-sensitive). */
    data class YouTubeHandle(val handle: String) : MediaReference {
        init { require(MediaIds.isYouTubeHandle(handle)) { "not a YouTube handle" } }
        override val service: MediaService get() = MediaService.YOUTUBE
    }

    data class SpotifyItem(val kind: SpotifyKind, val id: String) : MediaReference {
        init { require(MediaIds.isSpotifyId(id)) { "not a Spotify id" } }
        override val service: MediaService get() = MediaService.SPOTIFY
    }

    data class NetflixTitle(val titleId: String) : MediaReference {
        init { require(MediaIds.isNetflixTitleId(titleId)) { "not a Netflix title id" } }
        override val service: MediaService get() = MediaService.NETFLIX
    }
}

/**
 * The forms of the services' identifiers.
 *
 * Documented: a YouTube video id has 11 characters (IFrame Player API, error 2); a Spotify id is a base-62
 * identifier; a handle is 3–30 characters (1–10 for Han/Hangul, 2–20 for some scripts) of letters and digits and may
 * contain `_ - . ·` inside. Observed, not documented: the alphabet of a video id (URL-safe base 64), the form of a
 * channel id (`UC` and 22 such characters), the length 22 of a Spotify id and the digits of a Netflix title id.
 * An identifier that a service really issues in another form is refused here; it is never repaired.
 */
object MediaIds {
    const val MAX_START_SECONDS = 43_200
    private val videoId = Regex("[A-Za-z0-9_-]{11}")
    private val channelId = Regex("UC[A-Za-z0-9_-]{22}")
    private val spotifyId = Regex("[A-Za-z0-9]{22}")
    private val netflixId = Regex("[1-9][0-9]{0,11}")
    private const val HANDLE_MARKS = "_-.\u00B7"

    fun isYouTubeVideoId(value: String): Boolean = videoId.matches(value)
    fun isYouTubeChannelId(value: String): Boolean = channelId.matches(value)
    fun isSpotifyId(value: String): Boolean = spotifyId.matches(value)
    fun isNetflixTitleId(value: String): Boolean = netflixId.matches(value)

    fun isYouTubeHandle(value: String): Boolean {
        val length = value.codePointCount(0, value.length)
        if (length !in 1..30 || value.length > 60) return false
        var index = 0
        var position = 0
        var ascii = true
        while (index < value.length) {
            val cp = value.codePointAt(index)
            index += Character.charCount(cp)
            val edge = position == 0 || position == length - 1
            position++
            if (cp > 0x7F && cp != 0xB7) ascii = false
            when {
                Character.isLetterOrDigit(cp) -> Unit
                cp <= 0xFFFF && HANDLE_MARKS.indexOf(cp.toChar()) >= 0 && !edge -> Unit
                else -> return false
            }
        }
        // The short forms exist for other scripts only.
        return !ascii || length >= 3
    }
}

/**
 * Reads a link or a Spotify URI that the owner pasted, dictated or shared into a [MediaReference].
 *
 * Only the hosts of the three services count, compared exactly (no "ends with"), over http or https, without user
 * information and without a foreign port. The address is taken apart by [URI]; nothing is fetched and nothing is
 * followed, so a shortened link (`youtu.be` aside, which carries the id itself) is not a reference. Anything that is
 * not exactly one of the known forms yields null.
 */
object MediaReferences {
    const val MAX_LINK = 2_048
    private val youTubeHosts = setOf("www.youtube.com", "youtube.com", "m.youtube.com", "music.youtube.com")
    private const val YOUTUBE_SHORT_HOST = "youtu.be"
    private const val YOUTUBE_NOCOOKIE_HOST = "www.youtube-nocookie.com"
    private const val SPOTIFY_HOST = "open.spotify.com"
    private val netflixHosts = setOf("www.netflix.com", "netflix.com")
    private val spotifyUri = Regex("spotify:(track|album|artist|playlist):([A-Za-z0-9]{22})")
    /** `open.spotify.com/intl-de/track/…` – the language prefix the site adds to shared links (observed). */
    private val spotifyLanguage = Regex("intl-[a-z]{2}")
    /** `www.netflix.com/at-en/title/…` – the country prefix of the site (observed). */
    private val netflixCountry = Regex("[a-z]{2}(?:-[a-z]{2})?")
    private val clock = Regex("(?:(\\d{1,2})h)?(?:(\\d{1,3})m)?(?:(\\d{1,5})s?)?")

    fun parse(text: String): MediaReference? {
        val link = text.trim()
        if (link.isEmpty() || link.length > MAX_LINK || link.any { it.isWhitespace() || it.isISOControl() }) return null
        spotifyUri.matchEntire(link)?.let { match ->
            return MediaReference.SpotifyItem(SpotifyKind.entries.first { it.word == match.groupValues[1] }, match.groupValues[2])
        }
        val uri = try { URI(link) } catch (_: Exception) { return null }
        val scheme = uri.scheme?.lowercase(Locale.ROOT) ?: return null
        if (scheme != "https" && scheme != "http") return null
        if (uri.rawUserInfo != null || uri.rawAuthority?.contains('@') == true) return null
        if (uri.port != -1 && uri.port != (if (scheme == "https") 443 else 80)) return null
        val host = uri.host?.lowercase(Locale.ROOT) ?: return null
        val segments = (uri.rawPath ?: "").split('/').filter { it.isNotEmpty() }
        if (segments.size > 8) return null
        val query = query(uri.rawQuery)
        return when {
            host == YOUTUBE_SHORT_HOST -> segments.singleOrNull()?.let { video(it, query, short = false) }
            host in youTubeHosts -> youTube(segments, query)
            host == YOUTUBE_NOCOOKIE_HOST -> if (segments.size == 2 && segments[0] == "embed") video(segments[1], query, false) else null
            host == SPOTIFY_HOST -> spotify(segments)
            host in netflixHosts -> netflix(segments)
            else -> null
        }
    }

    private fun youTube(segments: List<String>, query: Map<String, String>): MediaReference? = when {
        segments.size == 1 && segments[0] == "watch" -> query["v"]?.let { video(it, query, short = false) }
        segments.size == 2 && segments[0] in setOf("embed", "live") -> video(segments[1], query, short = false)
        segments.size == 2 && segments[0] == "shorts" -> video(segments[1], query, short = true)
        segments.size in 2..3 && segments[0] == "channel" && MediaIds.isYouTubeChannelId(segments[1]) ->
            MediaReference.YouTubeChannel(segments[1])
        segments.size in 1..2 && segments[0].startsWith("@") ->
            decode(segments[0].substring(1))?.takeIf(MediaIds::isYouTubeHandle)?.let(MediaReference::YouTubeHandle)
        else -> null
    }

    private fun video(id: String, query: Map<String, String>, short: Boolean): MediaReference? {
        if (!MediaIds.isYouTubeVideoId(id)) return null
        return MediaReference.YouTubeVideo(id, seconds(query["t"] ?: query["start"]), short)
    }

    private fun spotify(segments: List<String>): MediaReference? {
        val rest = if (segments.size == 3 && spotifyLanguage.matches(segments[0])) segments.drop(1) else segments
        if (rest.size != 2 || !MediaIds.isSpotifyId(rest[1])) return null
        val kind = SpotifyKind.entries.firstOrNull { it.word == rest[0] } ?: return null
        return MediaReference.SpotifyItem(kind, rest[1])
    }

    private fun netflix(segments: List<String>): MediaReference? {
        val rest = if (segments.size == 3 && netflixCountry.matches(segments[0])) segments.drop(1) else segments
        if (rest.size != 2 || rest[0] !in setOf("title", "watch") || !MediaIds.isNetflixTitleId(rest[1])) return null
        return MediaReference.NetflixTitle(rest[1])
    }

    /** `90`, `90s`, `1m30s`, `1h2m3s`; anything else, and anything beyond the limit, means "from the beginning". */
    private fun seconds(value: String?): Int {
        if (value.isNullOrEmpty() || value.length > 12) return 0
        val match = clock.matchEntire(value) ?: return 0
        val (hours, minutes, rest) = match.destructured
        val total = (hours.toLongOrNull() ?: 0L) * 3_600 + (minutes.toLongOrNull() ?: 0L) * 60 + (rest.toLongOrNull() ?: 0L)
        return if (total in 0..MediaIds.MAX_START_SECONDS) total.toInt() else 0
    }

    /** The first value of each name; a name or value that is not well-formed is left out. */
    private fun query(raw: String?): Map<String, String> {
        if (raw.isNullOrEmpty()) return emptyMap()
        val values = HashMap<String, String>()
        for (pair in raw.split('&').take(32)) {
            val name = decode(pair.substringBefore('=')) ?: continue
            val value = decode(pair.substringAfter('=', "")) ?: continue
            if (name !in values) values[name] = value
        }
        return values
    }

    /** Strict percent-decoding as UTF-8: a broken escape or a byte sequence that is not UTF-8 yields null. */
    internal fun decode(raw: String): String? {
        if (raw.indexOf('%') < 0) return raw
        val bytes = ByteArray(raw.length)
        var count = 0
        var index = 0
        while (index < raw.length) {
            val c = raw[index]
            if (c == '%') {
                if (index + 2 >= raw.length) return null
                val high = Character.digit(raw[index + 1], 16)
                val low = Character.digit(raw[index + 2], 16)
                if (high < 0 || low < 0) return null
                bytes[count++] = (high * 16 + low).toByte()
                index += 3
            } else {
                if (c.code > 0x7F) return null
                bytes[count++] = c.code.toByte()
                index++
            }
        }
        return try {
            Charsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(bytes, 0, count)).toString()
        } catch (_: Exception) { null }
    }
}
