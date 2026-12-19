package at.heinz.deviceai.media.hub

/**
 * The device a media wish is meant for. The phone is the default. A television or a radio is a device in the home
 * network: the home area reaches it, this package never sends anything to it. [spoken] is the device as the owner
 * named it ("Fernseher im Wohnzimmer"), bounded plain text and empty for the phone; which real device that is, the
 * home area decides.
 */
data class MediaTarget(val kind: Kind, val spoken: String = "") {
    enum class Kind { PHONE, TELEVISION, RADIO }

    init {
        require(spoken.length <= MAX_SPOKEN && spoken == MediaText.plain(spoken, MAX_SPOKEN)) { "device name is not plain bounded text" }
        require(kind != Kind.PHONE || spoken.isEmpty()) { "the phone has no spoken device name" }
    }

    val isPhone: Boolean get() = kind == Kind.PHONE

    /** The device for a sentence to the owner. */
    val label: String get() = when (kind) {
        Kind.PHONE -> "Handy"
        Kind.TELEVISION -> spoken.ifEmpty { "Fernseher" }
        Kind.RADIO -> spoken.ifEmpty { "Radio" }
    }

    companion object {
        const val MAX_SPOKEN = 60
        val PHONE = MediaTarget(Kind.PHONE)
    }
}

/** What is to be shown or played, whichever device does it. */
sealed interface MediaContent {
    /** The service the content belongs to; null only for music without a named service. */
    val service: MediaService?

    /** A known item of a service. */
    data class Item(val reference: MediaReference) : MediaContent {
        override val service: MediaService get() = reference.service
    }

    /**
     * A service and the owner's words to look for there – what a device needs when no identifier is known: start
     * the service's app, enter [text], and with [play] start what is found. [service] null means the device's own
     * music source and is only possible with [play]. [text] is bounded plain text with at least one letter or digit;
     * build it with [MediaOrders.query].
     */
    data class Query(override val service: MediaService?, val text: String, val play: Boolean,
                     val focus: MediaHandover.MusicFocus = MediaHandover.MusicFocus.UNSTRUCTURED) : MediaContent {
        init {
            require(text.length <= MediaHandover.MAX_QUERY && text == MediaText.plain(text, MediaHandover.MAX_QUERY) &&
                MediaText.hasContent(text)) { "not a search text" }
            require(service != null || play) { "without a service only music can be played" }
        }
    }
}

/**
 * One handover of the media area: [content] on [target].
 *
 * For the phone, [launches] are the Android intents that carry it out, best first. For any other device [launches]
 * is empty on purpose: nothing may start on the phone for a wish that names the television. The home area's
 * transport takes the order and brings [content] to the device; all it needs is here – the service, and either the
 * item with its public address ([link]) or the words to look for.
 *
 * Whatever the target, carrying an order out is an effect outside Continuum and goes through the common ToolGate
 * with the owner's confirmation; [summary] is the sentence for it.
 */
data class MediaOrder(val target: MediaTarget, val content: MediaContent, val launches: List<MediaLaunch>,
                      val link: String, val summary: String)

object MediaOrders {
    /** The owner's words as a search text; null when they hold nothing to look for or name no service to search. */
    fun query(service: MediaService?, words: String, play: Boolean,
              focus: MediaHandover.MusicFocus = MediaHandover.MusicFocus.UNSTRUCTURED): MediaContent.Query? {
        if (service == null && !play) return null
        val text = MediaText.plain(words, MediaHandover.MAX_QUERY)
        return if (MediaText.hasContent(text)) MediaContent.Query(service, text, play, focus) else null
    }

    /**
     * [content] on [target]. [ownPackage] is this app's id for Spotify's referrer on the phone ([MediaHandover.open]);
     * the public [MediaOrder.link] never carries it.
     */
    fun of(target: MediaTarget, content: MediaContent, ownPackage: String = ""): MediaOrder {
        val link = when (content) {
            is MediaContent.Item -> MediaHandover.open(content.reference).first().uri
            is MediaContent.Query -> ""
        }
        if (target.isPhone) {
            val launches = when (content) {
                is MediaContent.Item -> MediaHandover.open(content.reference, ownPackage)
                is MediaContent.Query -> when {
                    content.play -> MediaHandover.play(content.service, content.text, content.focus)
                    else -> MediaHandover.search(content.service!!, content.text)
                }
            }
            return MediaOrder(target, content, launches, link, launches.first().summary)
        }
        val what = when (content) {
            is MediaContent.Item -> when (content.reference) {
                is MediaReference.YouTubeVideo -> "Video von YouTube zeigen"
                is MediaReference.YouTubeChannel, is MediaReference.YouTubeHandle -> "Kanal von YouTube zeigen"
                is MediaReference.SpotifyItem -> "Aus Spotify abspielen"
                is MediaReference.NetflixTitle -> "Titel von Netflix zeigen"
            }
            is MediaContent.Query -> {
                val service = content.service
                when {
                    service == null -> "„${content.text}“ abspielen"
                    content.play -> "In ${service.label} „${content.text}“ suchen und abspielen"
                    else -> "In ${service.label} nach „${content.text}“ suchen"
                }
            }
        }
        return MediaOrder(target, content, emptyList(), link, "$what – auf: ${target.label}")
    }
}
