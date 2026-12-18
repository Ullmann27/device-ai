package at.heinz.deviceai.media.hub

import at.heinz.deviceai.briefing.ContinuumNextSteps
import at.heinz.deviceai.cognitive.ApprovedWebResearchSession
import at.heinz.deviceai.cognitive.InternetAccessMode
import at.heinz.deviceai.cognitive.WebToolRequest
import at.heinz.deviceai.lanes.OwnerAreaHost
import at.heinz.deviceai.lanes.OwnerAreaLane
import at.heinz.deviceai.understanding.OwnerIntentLane

/**
 * Medien (MEDIA): Spotify, YouTube, YouTube Music, Netflix and the radio Ö3 on the phone, commands for what plays,
 * and YouTube videos on the stage's cinema screen.
 *
 * Recogniser ([accepts]) = [MediaWishes.parse]: pure and fail closed. A volume wish for another device is left to the
 * home area, which has the device's own volume („Mach die Musik am Fernseher lauter“).
 *
 * What it does:
 * - Search / play / a service's link / Ö3: the handovers of [MediaWishes.handovers], best first; the first one an app
 *   on the phone takes is offered with „Soll ich …?“ and started only after the owner's yes – starting another app
 *   with the owner's words is an effect outside Continuum. Without the service's app the same address goes to the
 *   browser, said as such.
 * - Pause, play on, next, previous: one media key (AudioManager, no permission) to the app that plays; reported as
 *   sent, because what another app does with it cannot be read without notification access. Louder/quieter: one step
 *   of the media volume, read back. Both without a question: local and harmless.
 * - A YouTube video link: on the stage's cinema screen with YouTube's embedded player, after the owner's internet
 *   grant ([OwnerAreaHost.confirmWeb]); the player's network use ends when the grant ends. Without a stage, a screen
 *   or internet: offered in the YouTube app.
 * - „Das neueste Video von …“: said honestly that it cannot be looked up (YouTube's robots.txt disallows the channel
 *   feed for programs, and the Data API needs the owner's own key, which cannot be entered yet); offered as a search
 *   in the YouTube app.
 * - A wish for the television or a radio in the house: said honestly that the transport there is not built.
 */
internal class OwnerMediaLane(
    private val host: OwnerAreaHost,
    private val deviceFactory: () -> MediaDevice = { AndroidMediaDevice(host.context, host::launch) }
) : OwnerAreaLane {
    override val lane: OwnerIntentLane = OwnerIntentLane.MEDIA

    /**
     * „Soll ich …?“ – [launch] starts on the owner's yes in his very next turn of the same chat ([turn]), within
     * [ANSWER_WINDOW_MS]. A turn that another way takes (the model, another lane) ends the offer: a later „Ja“ belongs
     * to something else and must never start an app.
     */
    private data class Offer(val launch: MediaLaunch, val session: String, val turn: Long, val askedAt: Long)

    /** The video on the cinema screen. */
    private class Cinema(val number: Int, val surface: CinemaSurface, var showing: CinemaScreen.Showing,
                         val grant: ApprovedWebResearchSession, val session: String) {
        var placed = false
        var offered = false
    }

    private val device: MediaDevice by lazy(deviceFactory)
    private var offer: Offer? = null
    private var cinema: Cinema? = null
    private var cinemaNumber = 0

    override fun accepts(request: String): Boolean {
        val wish = MediaWishes.parse(request) ?: return false
        return wish !is MediaWish.Volume || wish.target.isPhone
    }

    override fun handle(request: String): Boolean {
        val wish = MediaWishes.parse(request) ?: return false
        if (wish is MediaWish.Volume && !wish.target.isPhone) return false
        offer = null
        host.acceptOwnerTurn(request)
        if (!wish.target.isPhone) {
            host.reply(request, MediaWords.elsewhere(wish.target))
            return true
        }
        when (wish) {
            is MediaWish.Transport -> transport(request, wish.command)
            is MediaWish.Volume -> volume(request, wish.up)
            is MediaWish.Search, is MediaWish.Play, is MediaWish.Radio -> offer(request, MediaWishes.handovers(wish), null)
            is MediaWish.Open -> open(request, wish.reference)
            is MediaWish.NewestFromChannel -> newest(request, wish.channel)
        }
        return true
    }

    override fun awaitingAnswer(): Boolean = offer?.let {
        it.session == host.sessionId && it.turn == host.ownerTurn && host.nowMillis() - it.askedAt in 0..ANSWER_WINDOW_MS
    } ?: false

    override fun answer(request: String): Boolean {
        val asked = offer ?: return false
        if (!awaitingAnswer()) {
            offer = null
            return false
        }
        val name = host.assistantName
        if (ContinuumNextSteps.isNo(request, name)) {
            offer = null
            host.acceptOwnerTurn(request)
            host.reply(request, "Gut, ich öffne nichts.")
            return true
        }
        if (!ContinuumNextSteps.isYes(request, name)) return false
        offer = null
        host.acceptOwnerTurn(request)
        // Another app takes over: no player keeps running behind it.
        closeCinema()
        if (device.start(asked.launch)) {
            host.activity("MEDIEN · ${asked.launch.summary}")
            host.reply(request, MediaWords.started(asked.launch))
        } else {
            host.reply(request, "Android hat das nicht geöffnet; ich habe nichts weiter versucht.")
        }
        return true
    }

    override fun reset() {
        offer = null
    }

    // ---- handovers ------------------------------------------------------------------------------------------------

    /**
     * Offers the first of [launches] that an app on the phone takes. [lead] is said before the question. Speaks to
     * the owner's turn [request], or – without one – as a later report of the lane.
     */
    private fun offer(request: String?, launches: List<MediaLaunch>, lead: String?) {
        val usable = launches.firstOrNull { device.canStart(it) }
        val text = if (usable == null) {
            listOfNotNull(lead, MediaWords.nothingTakes(launches)).joinToString(" ")
        } else {
            // Recorded after the owner's turn was accepted ([handle] accepts first), so his next turn is the answer.
            offer = Offer(usable, host.sessionId, host.ownerTurn, host.nowMillis())
            val missing = usable.packageName.isEmpty() && launches.any { it.packageName.isNotEmpty() }
            listOfNotNull(lead, MediaWords.question(usable, missing, launches, device.appName(usable))).joinToString(" ")
        }
        if (request != null) host.reply(request, text) else host.say(text)
    }

    private fun newest(request: String, channel: String) {
        offer(request, MediaHandover.search(MediaService.YOUTUBE, channel), MediaWords.newestNotReadable(channel))
    }

    // ---- what plays -----------------------------------------------------------------------------------------------

    private fun transport(request: String, command: MediaWish.Command) {
        val running = cinema
        if (running != null && running.session == host.sessionId) {
            when (command) {
                MediaWish.Command.PAUSE -> { running.surface.pause(); host.reply(request, "Das Video auf der Leinwand hält an."); return }
                MediaWish.Command.PLAY -> {
                    if (!granted(running)) {
                        closeCinema()
                        host.reply(request, MediaWords.GRANT_ENDED)
                    } else host.reply(request, when {
                        !running.placed -> "Das Video kommt gleich auf die Leinwand."
                        running.surface.play() -> "Das Video auf der Leinwand läuft weiter."
                        else -> "Die Leinwand ist gerade nicht offen; das Video bleibt angehalten."
                    })
                    return
                }
                MediaWish.Command.STOP -> { closeCinema(); host.reply(request, "Die Leinwand ist zu."); return }
                MediaWish.Command.NEXT, MediaWish.Command.PREVIOUS -> Unit
            }
        }
        if ((command == MediaWish.Command.PAUSE || command == MediaWish.Command.STOP) && !device.playing()) {
            host.reply(request, "Am Handy spielt gerade nichts.")
            return
        }
        if (device.mediaKey(command.keyCode)) {
            host.activity("MEDIEN · Medientaste ${MediaWords.key(command)}")
            host.reply(request, "Taste „${MediaWords.key(command)}“ gesendet.")
        } else {
            host.reply(request, "Android hat die Medientaste nicht angenommen.")
        }
    }

    private fun volume(request: String, up: Boolean) {
        val level = device.stepVolume(up)
        host.reply(request, when {
            level == null -> "Die Medienlautstärke lässt sich an diesem Gerät nicht ändern."
            up && level.now >= level.max -> "Die Medienlautstärke ist ganz oben (${level.now} von ${level.max})."
            !up && level.now <= 0 -> "Die Medienlautstärke ist auf null."
            else -> (if (up) "Lauter" else "Leiser") + ": Stufe ${level.now} von ${level.max}."
        })
    }

    // ---- links and the cinema screen ------------------------------------------------------------------------------

    private fun open(request: String, reference: MediaReference) {
        val video = reference as? MediaReference.YouTubeVideo
        val surface = host.cinema()
        if (video == null || surface == null) {
            offer(request, MediaHandover.open(reference), null)
            return
        }
        if (host.internetMode() == InternetAccessMode.OFF) {
            offer(request, MediaHandover.open(video), "Das Internet ist in Continuum ausgeschaltet; auf der Leinwand kann ich das Video nicht laden.")
            return
        }
        val session = host.sessionId
        val number = ++cinemaNumber
        host.confirmWeb(WebToolRequest.Read(EMBED + video.videoId), "Für das Video lädt die App den Abspieler von YouTube.",
            "Video nicht geladen: Es liegt keine Internetfreigabe dafür vor.") { grant ->
            if (grant == null) return@confirmWeb
            if (number != cinemaNumber || session != host.sessionId) {
                grant.cancel()
                return@confirmWeb
            }
            show(request, surface, video, grant, number)
        }
    }

    private fun show(request: String, surface: CinemaSurface, video: MediaReference.YouTubeVideo,
                     grant: ApprovedWebResearchSession, number: Int) {
        cinema?.let { old -> if (old.surface !== surface) old.surface.close(); old.grant.cancel() }
        val showing = CinemaScreen.showing(video, "YouTube-Video", "").after(CinemaScreen.Event.Requested)
        val running = Cinema(number, surface, showing, grant, host.sessionId)
        cinema = running
        host.activity("MEDIEN · Leinwand · YouTube-Video ${video.videoId}")
        surface.show(video, showing.view, autoplay = true) { report -> report(running, report) }
        host.reply(request, "Das Video kommt auf die Leinwand.")
        host.afterMillis(SCREEN_WAIT_MS) {
            if (cinema === running && !running.placed) {
                closeCinema()
                offer(null, MediaHandover.open(video), "Die Leinwand ist gerade nicht offen.")
            }
        }
        watch(running)
    }

    /**
     * Looks at the grant every [GRANT_CHECK_MS] while the video is on the screen, not only at the player's next event:
     * when the owner switches the internet off, the app leaves the front (its pause ends every grant), the conversation
     * changes or the request is stopped, the player and its network use end within that time.
     */
    private fun watch(running: Cinema) {
        host.afterMillis(GRANT_CHECK_MS) {
            if (cinema !== running) return@afterMillis
            if (granted(running)) watch(running) else grantEnded()
        }
    }

    private fun granted(running: Cinema): Boolean =
        running.grant.isAuthorized() && host.internetMode() != InternetAccessMode.OFF

    private fun grantEnded() {
        closeCinema()
        host.say(MediaWords.GRANT_ENDED)
    }

    private fun report(running: Cinema, report: CinemaSurface.Report) {
        if (cinema !== running) return
        if (!granted(running)) {
            grantEnded()
            return
        }
        when (report) {
            CinemaSurface.Report.Placed -> running.placed = true
            is CinemaSurface.Report.Refused -> {
                closeCinema()
                offer(null, MediaHandover.open(running.showing.video), MediaWords.refused(report.refusal))
            }
            is CinemaSurface.Report.Player -> {
                val next = running.showing.after(report.event)
                if (next == running.showing) return
                running.showing = next
                running.surface.update(next.view)
                if (next.state == CinemaScreen.State.ERROR && next.handover && !running.offered) {
                    running.offered = true
                    offer(null, MediaHandover.open(next.video), next.note)
                }
            }
            CinemaSurface.Report.Closed -> {
                cinema = null
                running.grant.cancel()
            }
        }
    }

    private fun closeCinema() {
        val running = cinema ?: return
        cinema = null
        running.grant.cancel()
        running.surface.close()
    }

    companion object {
        const val ANSWER_WINDOW_MS = 120_000L
        const val SCREEN_WAIT_MS = 8_000L
        const val GRANT_CHECK_MS = 2_000L
        private const val EMBED = "https://www.youtube.com/embed/"
    }
}

/** The lane's sentences; pure, so the tests read exactly what the owner hears. */
internal object MediaWords {
    const val GRANT_ENDED = "Die Internetfreigabe gilt nicht mehr; ich habe das Video beendet."

    fun elsewhere(target: MediaTarget): String =
        "Auf dem ${target.label} kann ich das von hier aus noch nicht abspielen – das baut das Gebiet Zuhause. " +
            "Am Handy geht es: sag es mir dafür ohne Gerät."

    fun newestNotReadable(channel: String): String =
        "Das neueste Video von „${MediaText.plain(channel, MediaWishes.MAX_CHANNEL)}“ kann ich nicht selbst nachsehen: " +
            "YouTube erlaubt Programmen das Lesen der Kanal-Liste nicht, und für YouTubes Schnittstelle ist noch kein " +
            "eigener Schlüssel eingetragen."

    fun refused(refusal: CinemaScreen.Refusal): String = when (refusal) {
        CinemaScreen.Refusal.TOO_SMALL -> "Die Leinwand ist gerade zu klein für YouTubes Abspieler."
        CinemaScreen.Refusal.NO_SCREEN -> "Die Leinwand ist gerade nicht offen."
    }

    /** The question for [launch]. [missing]: the service's app is not installed and [launch] goes to the browser. */
    fun question(launch: MediaLaunch, missing: Boolean, all: List<MediaLaunch>, appName: String?): String {
        if (missing) {
            val app = all.first { it.packageName.isNotEmpty() }
            val name = app.service?.label ?: RadioStation.entries.firstOrNull { it.appPackage == app.packageName }?.appLabel
                ?: "Die App"
            val radio = RadioStation.entries.firstOrNull { it.website == launch.uri }
            return if (radio != null) "Die ${radio.appLabel} ist auf dem Handy nicht installiert. Soll ich ${radio.websiteLabel} " +
                "im Browser öffnen? Dort startest du den Livestream."
            else "$name ist auf dem Handy nicht installiert. Soll ich es im Browser öffnen?"
        }
        val radio = RadioStation.entries.firstOrNull { it.appPackage == launch.packageName && launch.action == MediaHandover.ACTION_MAIN }
        if (radio != null) return "Soll ich die ${radio.appLabel} öffnen? Den Livestream startest du dort."
        if (launch.action == MediaHandover.ACTION_PLAY_FROM_SEARCH && launch.service == null && appName != null) {
            val words = launch.extras[MediaHandover.EXTRA_QUERY].orEmpty()
            return "Soll ich „$words“ in $appName abspielen?"
        }
        return "Soll ich " + lower(launch.summary) + "?"
    }

    /** What happened after the owner's yes: handed over, never "it plays" – that the other app decides. */
    fun started(launch: MediaLaunch): String {
        val radio = RadioStation.entries.firstOrNull { it.appPackage == launch.packageName || it.website == launch.uri }
        return when {
            radio != null && launch.action == MediaHandover.ACTION_MAIN -> "Die ${radio.appLabel} ist offen; den Livestream startest du dort."
            radio != null -> "${radio.websiteLabel} ist offen; den Livestream startest du dort."
            launch.packageName.isEmpty() && launch.action == MediaHandover.ACTION_VIEW -> "Im Browser geöffnet."
            launch.service != null -> "An ${launch.service.label} übergeben."
            else -> "An die Musik-App übergeben."
        }
    }

    fun nothingTakes(launches: List<MediaLaunch>): String {
        val service = launches.firstNotNullOfOrNull { it.service }
        return if (service != null) "Auf dem Handy nimmt keine App das an – auch kein Browser für ${service.label}."
        else "Auf dem Handy nimmt keine App das an."
    }

    fun key(command: MediaWish.Command): String = when (command) {
        MediaWish.Command.PLAY -> "Wiedergabe"
        MediaWish.Command.PAUSE -> "Pause"
        MediaWish.Command.NEXT -> "Nächster Titel"
        MediaWish.Command.PREVIOUS -> "Vorheriger Titel"
        MediaWish.Command.STOP -> "Stopp"
    }

    /** „In Spotify …“, „Das Video …“, „Die Ö3-App …“ inside a question: the first word in lower case. */
    private fun lower(summary: String): String {
        val first = summary.substringBefore(' ')
        return if (first in setOf("In", "Die", "Das", "Den")) first.lowercase() + summary.substring(first.length) else summary
    }
}
