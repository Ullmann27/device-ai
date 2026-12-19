package at.heinz.deviceai.media.hub

/**
 * The stage's cinema screen as the media lane uses it. Implemented once on the Activity's side
 * ([AndroidCinemaSurface]); the lane only ever sees this, so a test drives it with a fake.
 *
 * Order of events: [show] puts the view on the stage, the stage enters its cinema state and reports the screen's place;
 * the player then stands on that place ([Report.Placed]) or cannot ([Report.Refused]). The player's own events follow
 * as [Report.Player]. All calls and reports happen on the UI thread.
 */
interface CinemaSurface {
    sealed interface Report {
        /** The screen has a place and YouTube's embedded player stands on it. */
        data object Placed : Report
        /** The screen cannot carry the embedded player (too small, no app id); nothing plays. */
        data class Refused(val refusal: CinemaScreen.Refusal) : Report
        /** An event of the player itself. */
        data class Player(val event: CinemaScreen.Event) : Report
        /** The stage went away (another view, the app closed it); the player is gone. */
        data object Closed : Report
    }

    /**
     * Shows [video] on the cinema screen with [view] as its text; replaces a showing that runs. [autoplay]: the owner
     * asked for exactly this video – it starts by itself only when more than half of the player is visible.
     */
    fun show(video: MediaReference.YouTubeVideo, view: CinemaScreen.View, autoplay: Boolean, report: (Report) -> Unit)

    /** New text and state for the screen of the running showing. */
    fun update(view: CinemaScreen.View)

    /** Asks the player to pause (the IFrame API's pauseVideo). */
    fun pause()

    /**
     * Asks the player to play on (the IFrame API's playVideo). @return false when no player stands visibly on the
     * screen (the room is closed or set aside, the app is not in front, the player is not placed yet): then nothing
     * is started – no sound without its picture.
     */
    fun play(): Boolean

    /** Ends the showing: the player is removed and the stage leaves its cinema state. */
    fun close()
}

/**
 * The small page that carries YouTube's embedded player in its own WebView over the stage's screen.
 *
 * It is loaded with `loadDataWithBaseURL("https://<app id>", …)`, the way "YouTube API Services – Required Minimum
 * Functionality" names for Android WebView, so the player's request carries the app id as its Referer (without it the
 * player reports error 153). The page holds exactly one `<iframe>` of the embed address and YouTube's IFrame Player
 * API; nothing else is drawn, nothing lies over the player, and the player is not changed.
 *
 * The player's events reach Android the way the stage's page talks to Android: a top-level navigation to
 * `continuum-cinema://event/<kind>?code=<n>` that the WebView cancels and reads ([event]). There is no JavaScript
 * interface. Events are queued and sent one by one, so quick successive events are not lost.
 */
object CinemaPlayerPage {
    const val SCHEME = "continuum-cinema"
    const val HOST = "event"
    private val KINDS = setOf("ready", "state", "error")

    /** The page for [request]; every value in it comes from [YouTubeEmbed.request] and is escaped for HTML. */
    fun html(request: YouTubeEmbed.Request): String {
        val src = escape(request.url)
        return """<!DOCTYPE html>
<html lang="de"><head><meta charset="utf-8">
<meta name="viewport" content="width=device-width,initial-scale=1">
<style>html,body{margin:0;height:100%;background:#000;overflow:hidden}#player{position:absolute;left:0;top:0;width:100%;height:100%;border:0}</style>
</head><body>
<iframe id="player" src="$src" title="YouTube-Videoplayer" allow="autoplay; encrypted-media; picture-in-picture; fullscreen" allowfullscreen referrerpolicy="strict-origin-when-cross-origin"></iframe>
<script>
var player = null, queue = [], sending = false;
function tell(kind, code) {
  queue.push('$SCHEME://$HOST/' + kind + '?code=' + (Number.isFinite(code) ? Math.trunc(code) : 0));
  if (!sending) flush();
}
function flush() {
  if (!queue.length) { sending = false; return; }
  sending = true;
  window.location.assign(queue.shift());
  setTimeout(flush, 120);
}
function onYouTubeIframeAPIReady() {
  player = new YT.Player('player', {events: {
    onReady: function () { tell('ready', 0); },
    onStateChange: function (e) { tell('state', e.data); },
    onError: function (e) { tell('error', e.data); }
  }});
}
function cinemaPause() { if (player && player.pauseVideo) player.pauseVideo(); }
function cinemaPlay() { if (player && player.playVideo) player.playVideo(); }
</script>
<script src="https://www.youtube.com/iframe_api"></script>
</body></html>
"""
    }

    /**
     * The player event in a navigation of the page, or null for anything else. [scheme], [host], [path] and [code]
     * are the parts of the address as Android read them.
     */
    fun event(scheme: String?, host: String?, path: String?, code: String?): CinemaScreen.Event? {
        if (scheme != SCHEME || host != HOST) return null
        val kind = path?.removePrefix("/")?.takeIf { it in KINDS } ?: return null
        val number = code?.takeIf { it.length <= 7 }?.toIntOrNull() ?: return null
        return when (kind) {
            "ready" -> CinemaScreen.Event.PlayerReady
            "state" -> CinemaScreen.Event.PlayerState(number)
            else -> CinemaScreen.Event.PlayerError(number)
        }
    }

    private fun escape(text: String): String = buildString(text.length + 16) {
        text.forEach { c ->
            when (c) {
                '&' -> append("&amp;")
                '<' -> append("&lt;")
                '>' -> append("&gt;")
                '"' -> append("&quot;")
                '\'' -> append("&#39;")
                else -> append(c)
            }
        }
    }
}
