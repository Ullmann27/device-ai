package at.heinz.deviceai.worldview

import java.net.URI
import java.util.Locale

/**
 * What kind of public camera source something is – in the order of preference. Only these three kinds exist: a
 * directory of cameras that merely happen to be reachable is none of them and can never become a source.
 */
internal enum class CameraSourceKind(val label: String) {
    /** A camera an authority or operator publishes for the public (traffic, weather, tourism), under its own terms. */
    OFFICIAL("amtliche oder vom Betreiber veröffentlichte Kamera"),
    /** A camera from a service that collects cameras with the operators' consent and has terms for showing them. */
    PROVIDER("Kameradienst mit Nutzungsbedingungen"),
    /** A live broadcast its publisher released for embedding. */
    EMBEDDABLE_STREAM("zum Einbetten freigegebene Live-Übertragung")
}

/**
 * Who delivers camera pictures. [hosts]: the only hosts (and their subdomains) pictures, players and pages of this
 * provider may come from. [credit]: what has to stand with the picture. [termsUrl]: where the conditions were read.
 */
internal data class CameraProvider(
    val id: String,
    val label: String,
    val kind: CameraSourceKind,
    val hosts: Set<String>,
    val credit: String,
    val termsUrl: String,
    /** The provider demands that a still picture is a link to its own page or player. */
    val imageMustLink: Boolean,
    /** The owner needs a key of his own for this provider. */
    val needsKey: Boolean,
    /**
     * The provider's conditions allow taking a frame of its picture, analysing it on the device and drawing marks over
     * it. False also when the conditions do not say – an unclear permission is none.
     */
    val analysisAllowed: Boolean
) {
    init {
        require(id.matches(Regex("[a-z][a-z0-9_-]{1,30}")) && label.isNotBlank() && credit.isNotBlank())
        require(hosts.isNotEmpty() && hosts.all { it == it.lowercase(Locale.ROOT) && CameraSources.plainHost(it) })
        require(termsUrl.startsWith("https://"))
    }
}

/**
 * The providers whose conditions were read from the provider's own pages (18.12.2026). A provider that is not here
 * does not deliver pictures; adding one means reading its terms first.
 */
internal object CameraProviders {
    /**
     * Windy Webcams API. Terms (api.windy.com/webcams/terms): "Link every image with either our webcam page or
     * timelapse player for full view", "Use images only with URLs provided by the API", "Do not stretch images",
     * "Add our courtesy to the context of the displayed webcams". Free key; picture addresses expire after minutes.
     * The terms also say "You may only use the data "as is" which is delivered by the API methods" and are silent on
     * analysing a picture or drawing over it – so that is not allowed here until Windy says otherwise.
     */
    val WINDY = CameraProvider("windy", "Windy Webcams", CameraSourceKind.PROVIDER, setOf("windy.com"),
        credit = "Webcams bereitgestellt von windy.com", termsUrl = "https://api.windy.com/webcams/terms",
        imageMustLink = true, needsKey = true, analysisAllowed = false)

    /**
     * A live broadcast on YouTube that its publisher released for embedding (the Data API reports this per video);
     * shown only in YouTube's own embedded player. The developer policies forbid to "modify, build upon, or block any
     * portion or functionality of a YouTube player" (III.I.6) and to "separate, isolate, or modify the audio or video
     * components of any YouTube audiovisual content" (III.I.7): no frame is taken from it and nothing is drawn over it.
     */
    val YOUTUBE_LIVE = CameraProvider("youtube_live", "YouTube Live", CameraSourceKind.EMBEDDABLE_STREAM,
        setOf("youtube.com", "youtube-nocookie.com"), credit = "Live-Übertragung auf YouTube",
        termsUrl = "https://developers.google.com/youtube/terms/developer-policies",
        imageMustLink = false, needsKey = true, analysisAllowed = false)

    val all: List<CameraProvider> = listOf(WINDY, YOUTUBE_LIVE)
}

/**
 * One camera. Every address is https and belongs to the provider. [point]/[countryCode]: where the camera stands as
 * the provider says. [active]: the provider reports it as running. [lastUpdatedMillis]: when the provider last got a
 * picture (null = not told). [imageValidUntilMillis]: until when [imageUrl] may be loaded (provider tokens expire).
 * [embeddable]: the provider or publisher released [playerUrl] for showing inside another app.
 */
internal data class CameraSource(
    val provider: CameraProvider,
    val id: String,
    val title: String,
    val pageUrl: String,
    val playerUrl: String? = null,
    val imageUrl: String? = null,
    val point: GeoPoint? = null,
    val countryCode: String? = null,
    val active: Boolean = true,
    val lastUpdatedMillis: Long? = null,
    val imageValidUntilMillis: Long? = null,
    val embeddable: Boolean = false
)

/** How a camera may be shown. */
internal enum class CameraShow {
    /** The provider's own player inside the app. */
    PLAYER,
    /** A still picture that is a link to the provider's page. */
    STILL_LINKED,
    /** Only the link to the provider's page. */
    LINK
}

/**
 * A search the owner runs himself in the provider's own app, while no key of his own lets Continuum search the
 * provider: the app shows only what its publishers released there, and the owner chooses what he watches.
 */
internal data class CameraAppSearch(val provider: CameraProvider, val words: String)

/** A camera that passed [CameraSources.refusal], with the way it may be shown and its distance from the asked place. */
internal data class RankedCamera(val source: CameraSource, val show: CameraShow, val distanceMetres: Double?, val ageMillis: Long?)

/**
 * Admission and order of camera sources – pure rules, no network. Whatever finds cameras hands its finds over here;
 * what is refused is never shown.
 */
internal object CameraSources {
    const val MAX_URL = 2_048
    const val MAX_RANKED = 5
    /** A still picture is only shown while its address is valid for at least this long. */
    const val IMAGE_MARGIN_MILLIS = 30_000L
    private const val HOUR = 3_600_000L
    private val HOST = Regex("""[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?(?:\.[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?)+""")
    private val ID = Regex("""[A-Za-z0-9_-]{1,64}""")

    /**
     * Hosts that are never a source, whatever a provider entry says: directories of cameras that are reachable without
     * their operators having published them.
     */
    private val refusedHosts = setOf("insecam.org", "insecam.com")

    /** A name with at least one dot, letters/digits/hyphens only, whose last label is not a number (no address). */
    fun plainHost(host: String): Boolean =
        host.length <= 253 && HOST.matches(host) && !host.substringAfterLast('.').all { it.isDigit() }

    /**
     * Why [url] is not an address of [provider], or null when it is one: https, a name (no numeric address), the
     * default port, no credentials, on one of the provider's hosts or below it.
     */
    fun urlRefusal(url: String, provider: CameraProvider): String? {
        if (url.length > MAX_URL || url.isBlank()) return "Adresse fehlt oder ist zu lang"
        if (url.any { it.isWhitespace() || it.isISOControl() || it.code > 126 || it == '\\' }) return "Adresse enthält unzulässige Zeichen"
        val uri = runCatching { URI(url) }.getOrNull() ?: return "Adresse nicht lesbar"
        if (!"https".equals(uri.scheme, ignoreCase = true)) return "nur verschlüsselte Adressen (https)"
        if (uri.rawUserInfo != null || uri.rawAuthority?.contains('@') == true) return "Adresse mit Zugangsdaten"
        val host = uri.host?.lowercase(Locale.ROOT)?.trimEnd('.') ?: return "Adresse ohne Rechnernamen"
        if (!plainHost(host)) return "Rechneradresse statt Name – so sehen ungesicherte Kameras aus"
        if (uri.port != -1 && uri.port != 443) return "ungewöhnlicher Port – so sehen ungesicherte Kameras aus"
        if (refusedHosts.any { host == it || host.endsWith(".$it") }) return "Verzeichnis ungesicherter Kameras"
        if (provider.hosts.none { host == it || host.endsWith(".$it") }) return "Adresse gehört nicht zu ${provider.label}"
        return null
    }

    /**
     * Why [source] may not be shown, in the owner's language; null when it may. [providers]: the providers whose
     * conditions were read – a source of any other provider is refused.
     */
    fun refusal(source: CameraSource, providers: List<CameraProvider> = CameraProviders.all): String? {
        if (source.provider !in providers) return "Quelle ohne geprüfte Nutzungsbedingungen"
        if (!ID.matches(source.id)) return "Kamera ohne gültige Kennung"
        if (WorldText.plain(source.title, 120).isEmpty()) return "Kamera ohne Namen"
        urlRefusal(source.pageUrl, source.provider)?.let { return it }
        source.playerUrl?.let { url -> urlRefusal(url, source.provider)?.let { return it } }
        source.imageUrl?.let { url -> urlRefusal(url, source.provider)?.let { return it } }
        if (source.provider.kind == CameraSourceKind.EMBEDDABLE_STREAM && !(source.embeddable && source.playerUrl != null))
            return "Übertragung ist nicht zum Einbetten freigegeben"
        return null
    }

    /**
     * Why the persons in the picture of [source] may not be counted, or null when they may: the source itself has to
     * be admitted and its provider has to allow analysing a frame and drawing marks over it.
     */
    fun countRefusal(source: CameraSource, providers: List<CameraProvider> = CameraProviders.all): String? =
        refusal(source, providers) ?: if (source.provider.analysisAllowed) null
        else "Die Bedingungen von ${source.provider.label} erlauben es nicht, das Bild auszuwerten oder zu übermalen."

    /**
     * The search in YouTube's own app for public live webcams at [place] ("Peru live webcam"); null when nothing of
     * the place is left to search for. Shown there only in YouTube's own player – nothing is taken from it, nothing is
     * drawn over it ([CameraProviders.YOUTUBE_LIVE]). Only the place's name leaves the device.
     */
    fun appSearch(place: String): CameraAppSearch? {
        val name = WorldText.say(place, 60)
        if (name.count { it.isLetterOrDigit() } < 2) return null
        return CameraAppSearch(CameraProviders.YOUTUBE_LIVE, "$name live webcam")
    }

    /** How [source] may be shown at [nowMillis]. Call only for a source without [refusal]. */
    fun show(source: CameraSource, nowMillis: Long): CameraShow = when {
        source.playerUrl != null && source.embeddable -> CameraShow.PLAYER
        // Compared so that an absurd time cannot wrap around into "still valid".
        source.imageUrl != null && source.imageValidUntilMillis != null && source.imageValidUntilMillis > nowMillis &&
            source.imageValidUntilMillis - nowMillis >= IMAGE_MARGIN_MILLIS -> CameraShow.STILL_LINKED
        else -> CameraShow.LINK
    }

    /**
     * The cameras that may be shown for [target], best first, at most [MAX_RANKED]: admitted, running, one entry per
     * camera. Order: kind of source (official before service before broadcast), then how fresh the picture is (within
     * the hour, within the day, older or unknown), then the distance from [target] (unknown last), then the title.
     */
    fun rank(sources: List<CameraSource>, target: GeoPoint?, nowMillis: Long, max: Int = MAX_RANKED,
             providers: List<CameraProvider> = CameraProviders.all): List<RankedCamera> {
        val seen = HashSet<String>()
        return sources.asSequence().take(MAX_CANDIDATES)
            .filter { it.active && refusal(it, providers) == null && seen.add(it.provider.id + "/" + it.id) }
            .map { source ->
                val age = source.lastUpdatedMillis?.let { nowMillis - it }?.takeIf { it >= 0 }
                val distance = if (target != null && source.point != null) target.distanceTo(source.point) else null
                RankedCamera(source, show(source, nowMillis), distance, age)
            }
            .sortedWith(compareBy<RankedCamera> { it.source.provider.kind.ordinal }
                .thenBy { freshness(it.ageMillis) }
                .thenBy { it.distanceMetres ?: Double.MAX_VALUE }
                .thenBy { WorldText.fold(it.source.title) }
                .thenBy { it.source.id })
            .take(max.coerceIn(0, MAX_RANKED)).toList()
    }

    private fun freshness(ageMillis: Long?): Int = when {
        ageMillis == null -> 2
        ageMillis <= HOUR -> 0
        ageMillis <= 24 * HOUR -> 1
        else -> 2
    }

    /** "vor 12 Minuten", "vor 3 Stunden", "vor 2 Tagen"; null when the age is not known. */
    fun ageText(ageMillis: Long?): String? {
        if (ageMillis == null || ageMillis < 0) return null
        val minutes = ageMillis / 60_000
        return when {
            minutes < 1 -> "gerade eben"
            minutes == 1L -> "vor 1 Minute"
            minutes < 60 -> "vor $minutes Minuten"
            minutes < 120 -> "vor 1 Stunde"
            minutes < 48 * 60 -> "vor ${minutes / 60} Stunden"
            else -> "vor ${minutes / (24 * 60)} Tagen"
        }
    }

    private const val MAX_CANDIDATES = 500
}
