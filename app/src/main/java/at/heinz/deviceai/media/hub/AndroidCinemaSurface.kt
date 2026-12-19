package at.heinz.deviceai.media.hub

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout

/**
 * The cinema screen on Android: YouTube's embedded player in its own WebView, laid exactly over the place the stage
 * reports for its screen (`holo-screen`, CSS pixels of the stage page). The stage page itself stays without network.
 *
 * Rules of YouTube's "Required Minimum Functionality" kept here: the player is a system WebView; it is not shown on a
 * place smaller than 200 × 200 ([CinemaScreen.placement]); it starts by itself only when the owner asked for exactly
 * this video and more than half of it is visible; nothing lies over it (it is the top view over the stage); it is
 * paused as soon as the app is no longer in front ([pause] from the Activity's pause), and removed with the showing.
 *
 * [stage] is the stage's WebView (null when the app shows no stage); [holo] puts the screen's text and state on the
 * stage (null = the stage leaves its cinema state).
 */
internal class AndroidCinemaSurface(
    private val activity: Activity,
    private val stage: () -> View?,
    private val holo: (CinemaScreen.View?) -> Unit
) : CinemaSurface {
    private var video: MediaReference.YouTubeVideo? = null
    private var autoplay = false
    private var report: ((CinemaSurface.Report) -> Unit)? = null
    private var player: WebView? = null
    private var loaded = false
    /** Every showing has its own number; an event of an earlier player is dropped. */
    private var generation = 0
    /** The screen's place as the stage reported it last (null = the stage shows no screen); kept between showings. */
    private var screen: IntArray? = null
    private val main = Handler(Looper.getMainLooper())

    override fun show(video: MediaReference.YouTubeVideo, view: CinemaScreen.View, autoplay: Boolean,
                      report: (CinemaSurface.Report) -> Unit) {
        removePlayer()
        val token = ++generation
        this.video = video
        this.autoplay = autoplay
        this.report = report
        holo(view)
        // A stage that already stands in its cinema state (another video was on the screen) reports no new place,
        // because the place did not change: the new player then takes the place reported last.
        if (screen != null) main.post { if (token == generation) screen?.let(::place) }
    }

    override fun update(view: CinemaScreen.View) {
        if (video != null) holo(view)
    }

    override fun pause() {
        player?.evaluateJavascript("window.cinemaPause && cinemaPause();", null)
    }

    override fun play(): Boolean {
        // No sound without its picture: a hidden player (room closed or set aside, app not in front) is not started.
        val view = player?.takeIf { it.isShown } ?: return false
        view.evaluateJavascript("window.cinemaPlay && cinemaPlay();", null)
        return true
    }

    override fun close() {
        if (video == null && player == null) return
        generation++
        video = null
        report = null
        removePlayer()
        holo(null)
    }

    /** The stage went away (another view, the page was closed): the player goes with it and the lane is told. */
    fun stageGone() {
        screen = null
        val told = report ?: return
        close()
        told(CinemaSurface.Report.Closed)
    }

    /** The stage's report of its screen (`left,top,width,height` in CSS pixels, null = no screen). UI thread. */
    fun place(values: IntArray?) {
        screen = values
        val current = video ?: return
        val place = CinemaScreen.place(values)
        val stageView = stage()
        if (place == null || stageView == null) {
            // The room was closed or another state stands on the stage: no player without its screen.
            pause()
            player?.visibility = View.GONE
            return
        }
        val density = stageView.resources.displayMetrics.density
        val placement = CinemaScreen.placement(place, visibleFraction(place, stageView, density))
        placement.refusal?.let { refusal ->
            val told = report
            close()
            told?.invoke(CinemaSurface.Report.Refused(refusal))
            return
        }
        if (!attach(stageView, place, density, current, autoplay && placement.mayAutoplay)) {
            val told = report
            close()
            told?.invoke(CinemaSurface.Report.Refused(CinemaScreen.Refusal.NO_SCREEN))
            return
        }
        report?.invoke(CinemaSurface.Report.Placed)
    }

    private fun visibleFraction(place: CinemaScreen.Place, stageView: View, density: Float): Double {
        val left = place.left * density
        val top = place.top * density
        val right = left + place.width * density
        val bottom = top + place.height * density
        val width = (minOf(right, stageView.width.toFloat()) - maxOf(left, 0f)).coerceAtLeast(0f)
        val height = (minOf(bottom, stageView.height.toFloat()) - maxOf(top, 0f)).coerceAtLeast(0f)
        val area = (right - left) * (bottom - top)
        return if (area <= 0f || !stageView.isShown) 0.0 else (width * height / area).toDouble()
    }

    private fun attach(stageView: View, place: CinemaScreen.Place, density: Float, video: MediaReference.YouTubeVideo,
                       autoplay: Boolean): Boolean {
        val parent = stageView.parent as? FrameLayout ?: return false
        val params = FrameLayout.LayoutParams(Math.round(place.width * density), Math.round(place.height * density),
            Gravity.TOP or Gravity.START).apply {
            leftMargin = stageView.left + Math.round(place.left * density)
            topMargin = stageView.top + Math.round(place.top * density)
        }
        var view = player
        if (view != null && view.parent !== parent) {
            (view.parent as? ViewGroup)?.removeView(view)
        }
        if (view == null) {
            val request = YouTubeEmbed.request(video, activity.packageName, autoplay) ?: return false
            // Android cannot always make a WebView (its system package is being updated): then there is no screen.
            view = runCatching { createPlayer(autoplay, generation) }.getOrNull() ?: return false
            player = view
            loaded = false
            parent.addView(view, params)
            view.loadDataWithBaseURL(request.referer, CinemaPlayerPage.html(request), "text/html", "UTF-8", null)
            loaded = true
        } else {
            if (view.parent == null) parent.addView(view, params) else view.layoutParams = params
        }
        view.visibility = View.VISIBLE
        view.bringToFront()
        return loaded
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun createPlayer(autoplay: Boolean, token: Int): WebView = WebView(activity).apply {
        setBackgroundColor(Color.BLACK)
        settings.javaScriptEnabled = true // the IFrame Player API is JavaScript
        settings.domStorageEnabled = true
        settings.allowFileAccess = false
        settings.allowContentAccess = false
        settings.setSupportMultipleWindows(false)
        settings.mediaPlaybackRequiresUserGesture = !autoplay
        webChromeClient = WebChromeClient()
        webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                if (!request.isForMainFrame) return false
                val uri = request.url
                CinemaPlayerPage.event(uri.scheme, uri.host, uri.path, uri.getQueryParameter("code"))?.let { event ->
                    if (token == generation) report?.invoke(CinemaSurface.Report.Player(event))
                    return true
                }
                // The owner tapped a link of the player (its logo, "watch on YouTube"): that belongs to YouTube itself.
                val host = uri.host?.lowercase()
                if (uri.scheme == "https" && host != null && host in YOUTUBE_HOSTS) {
                    pause()
                    runCatching {
                        activity.startActivity(Intent(Intent.ACTION_VIEW, uri).addCategory(Intent.CATEGORY_BROWSABLE))
                    }
                }
                return true
            }
        }
    }

    private fun removePlayer() {
        val view = player ?: return
        player = null
        loaded = false
        (view.parent as? ViewGroup)?.removeView(view)
        runCatching {
            view.stopLoading()
            view.loadUrl("about:blank")
            view.destroy()
        }
    }

    private companion object {
        val YOUTUBE_HOSTS = setOf("www.youtube.com", "youtube.com", "m.youtube.com", "youtu.be")
    }
}
