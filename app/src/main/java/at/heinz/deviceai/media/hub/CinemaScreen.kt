package at.heinz.deviceai.media.hub

/**
 * The cinema screen of the stage as the media area sees it: what the screen says while a video is loaded and played,
 * and whether YouTube's embedded player may stand on the place the stage reports.
 *
 * The stage draws the screen and reports its place (`holo-screen`: left, top, width, height in CSS pixels of the
 * page); the player itself is an Android surface over that place, because the stage's page loads nothing from the
 * network. [View] carries exactly what the stage's cinema state takes: headline, channel, one of the five state
 * names and a note, bounded like the stage bounds them.
 *
 * The rules come from "YouTube API Services – Required Minimum Functionality" (read 2026-12-18):
 * - "Embedded players must have a viewport that is at least 200px by 200px."
 * - "an API Client must not initiate an automatic playback until the player is visible and more than half of the
 *   player is visible on the page or screen."
 * - "You must not display overlays, frames, or other visual elements in front of any part of a YouTube embedded
 *   player, including player controls." – so the screen's own headline and note belong outside the reported place.
 * The player's states and error numbers are those of the IFrame Player API reference.
 */
object CinemaScreen {
    /** The state names of the stage's cinema screen. */
    enum class State { READY, LOADING, PLAYING, PAUSED, ERROR }

    data class View(val headline: String, val channel: String, val state: State, val note: String)

    /** The place of the screen in CSS pixels of the stage's page. */
    data class Place(val left: Int, val top: Int, val width: Int, val height: Int)

    enum class Refusal { NO_SCREEN, TOO_SMALL }

    /** [refusal] null: the player may stand on [place]. [mayAutoplay]: more than half of the player is visible. */
    data class Placement(val place: Place?, val refusal: Refusal?, val mayAutoplay: Boolean)

    const val MIN_PLAYER_SIDE = 200
    private const val MAX_COORDINATE = 99_999
    const val MAX_HEADLINE = 120
    const val MAX_CHANNEL = 60
    const val MAX_NOTE = 140

    /** The four numbers of the stage's report; null for no screen or for anything that is not a place. */
    fun place(values: IntArray?): Place? {
        if (values == null || values.size != 4 || values.any { it !in 0..MAX_COORDINATE }) return null
        return Place(values[0], values[1], values[2], values[3]).takeIf { it.width > 0 && it.height > 0 }
    }

    /**
     * [visibleFraction]: how much of [place] is really visible on the display (0…1), as the Android side measures
     * it. A screen that is too small for the embedded player is refused; the video then belongs in the YouTube app.
     */
    fun placement(place: Place?, visibleFraction: Double): Placement {
        if (place == null) return Placement(null, Refusal.NO_SCREEN, false)
        if (place.width < MIN_PLAYER_SIDE || place.height < MIN_PLAYER_SIDE) return Placement(place, Refusal.TOO_SMALL, false)
        return Placement(place, null, visibleFraction.isFinite() && visibleFraction > 0.5 && visibleFraction <= 1.0)
    }

    /** What happens to a showing. The numbers are the player's own (IFrame Player API). */
    sealed interface Event {
        /** The player was asked to load the video. */
        data object Requested : Event
        /** onReady. */
        data object PlayerReady : Event
        /** onStateChange: -1 unstarted, 0 ended, 1 playing, 2 paused, 3 buffering, 5 video cued. */
        data class PlayerState(val code: Int) : Event
        /** onError: 2, 5, 100, 101, 150, 153. */
        data class PlayerError(val code: Int) : Event
    }

    /**
     * One showing of one video. [handover]: the embedded player cannot show this video (its owner does not allow
     * embedding, or the embedded player cannot play it), so opening it in the YouTube app is offered instead.
     */
    data class Showing(val video: MediaReference.YouTubeVideo, val headline: String, val channel: String,
                       val state: State, val note: String, val handover: Boolean) {
        val view: View get() = View(headline, channel, state, note)

        /** The showing after [event]. A number the player does not document changes nothing but an error's note. */
        fun after(event: Event): Showing = when (event) {
            Event.Requested -> copy(state = State.LOADING, note = "", handover = false)
            Event.PlayerReady -> if (state == State.LOADING) copy(state = State.READY) else this
            is Event.PlayerState -> when (event.code) {
                1 -> copy(state = State.PLAYING, note = "", handover = false)
                // Once an error is shown, only a real playback takes it away.
                else -> if (state == State.ERROR) this else when (event.code) {
                    -1, 5 -> copy(state = State.READY)
                    0 -> copy(state = State.READY, note = "Zu Ende")
                    2 -> copy(state = State.PAUSED)
                    3 -> copy(state = State.LOADING)
                    else -> this
                }
            }
            is Event.PlayerError -> when (event.code) {
                2 -> copy(state = State.ERROR, note = "Die Video-Kennung ist ungültig.", handover = false)
                5 -> copy(state = State.ERROR, note = "Der eingebettete Abspieler kann dieses Video nicht wiedergeben.",
                    handover = true)
                100 -> copy(state = State.ERROR, note = "Das Video wurde nicht gefunden (entfernt oder privat).",
                    handover = false)
                101, 150 -> copy(state = State.ERROR,
                    note = "Der Inhaber erlaubt die Wiedergabe nur bei YouTube selbst.", handover = true)
                153 -> copy(state = State.ERROR, note = "Der Abspieler wurde ohne Kennung dieser App gestartet (153).",
                    handover = false)
                else -> copy(state = State.ERROR, handover = false,
                    note = "Der Abspieler meldet einen Fehler" + (if (event.code in -9_999..9_999) " (${event.code})." else "."))
            }
        }
    }

    /** A new showing in state READY; texts are bounded and reduced to plain text. */
    fun showing(video: MediaReference.YouTubeVideo, headline: String, channel: String): Showing =
        Showing(video, MediaText.plain(headline, MAX_HEADLINE), MediaText.plain(channel, MAX_CHANNEL), State.READY, "", false)

    fun showing(video: ChannelVideo): Showing = showing(video.video, video.title, video.channelTitle)
}

/**
 * What the media area hands to the stage as text in the stage's own language. A directive is one line
 * `[[D4 liste | Titel | Punkt; Punkt]]`; inside it `|`, `;`, `[`, `]` and line breaks separate, so they are taken
 * out of every title before it is put in. Nothing is added that the feed does not say.
 */
object MediaStage {
    const val MAX_ITEMS = 5
    const val MAX_ITEM = 60
    const val MAX_TITLE = 48

    /** The newest videos of [feed] as a list for display [slot] (D1…D4); empty when there is nothing to show. */
    fun newestVideos(feed: ChannelFeed, slot: String = "D4"): String {
        if (slot !in setOf("D1", "D2", "D3", "D4")) return ""
        val items = feed.videos.filter { it.publishedAtMillis != null }.sortedByDescending { it.publishedAtMillis }
            .take(MAX_ITEMS).map { cell(it.title, MAX_ITEM) }.filter { it.isNotEmpty() }
        if (items.isEmpty()) return ""
        val title = cell(if (feed.channelTitle.isEmpty()) "Neue Videos" else "Neu von ${feed.channelTitle}", MAX_TITLE)
        return "[[$slot liste | $title | ${items.joinToString("; ")}]]"
    }

    private fun cell(text: String, max: Int): String =
        MediaText.plain(text.replace(';', ' ').replace('=', ' '), max)
}
