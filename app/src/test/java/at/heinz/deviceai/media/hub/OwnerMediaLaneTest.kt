package at.heinz.deviceai.media.hub

import android.content.Context
import android.content.Intent
import at.heinz.deviceai.cognitive.ApprovedWebResearchSession
import at.heinz.deviceai.cognitive.ApprovedWebToolGate
import at.heinz.deviceai.cognitive.InternetAccessMode
import at.heinz.deviceai.cognitive.InternetConsentPolicy
import at.heinz.deviceai.cognitive.ResearchMode
import at.heinz.deviceai.cognitive.WebToolRequest
import at.heinz.deviceai.lanes.OwnerAreaHost
import at.heinz.deviceai.lanes.OwnerAreaLanes
import at.heinz.deviceai.lanes.OwnerAreaRegistry
import at.heinz.deviceai.understanding.OwnerIntentLane
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OwnerMediaLaneTest {
    private class WebAsk(val call: WebToolRequest, val explanation: String?, val notGranted: String?,
                         val completed: (ApprovedWebResearchSession?) -> Unit)

    private class FakeHost : OwnerAreaHost {
        override var sessionId = "s1"
        override var ownerTurn = 1L
        override var assistantName: String? = null
        override val context: Context get() = error("no Android in host tests")
        var clock = 1_000_000L
        var mode = InternetAccessMode.ASK
        var screen: CinemaSurface? = null
        val accepted = mutableListOf<String>()
        val replies = mutableListOf<String>()
        val said = mutableListOf<String>()
        val activities = mutableListOf<String>()
        val web = mutableListOf<WebAsk>()
        val timers = mutableListOf<Pair<Long, () -> Unit>>()

        override fun nowMillis() = clock
        /** Like the Activity: showing the owner's sentence is his next turn. */
        override fun acceptOwnerTurn(request: String) { accepted += request; ownerTurn++ }
        override fun reply(request: String, text: String) { replies += text }
        override fun say(text: String) { said += text }
        override fun activity(line: String) { activities += line }
        override fun idle() = true
        override fun later(action: () -> Unit) = action()
        override fun afterMillis(millis: Long, action: () -> Unit) { timers += millis to action }
        override fun internetMode() = mode
        override fun confirmWeb(call: WebToolRequest, explanation: String?, notGranted: String?,
                                completed: (ApprovedWebResearchSession?) -> Unit) {
            web += WebAsk(call, explanation, notGranted, completed)
        }
        override fun <T> webRead(session: ApprovedWebResearchSession, request: String, label: String, allowedHosts: Set<String>,
                                 read: (fetch: (String, String) -> String) -> T, done: (Result<T>) -> Unit) {
            error("the media lane reads nothing from the net")
        }
        override fun <T> runJob(request: String, label: String, work: () -> T, done: (Result<T>) -> Unit) {
            error("the media lane runs no job")
        }
        override fun stage(key: String, payload: JSONObject?) { error("the media lane has no stage record") }
        override fun panel(display: JSONObject?) { error("the media lane has no panel") }
        override fun launch(intent: Intent): Boolean = error("the media lane starts through its device")
        override fun cinema(): CinemaSurface? = screen
        override fun requestPermissions(permissions: Array<String>, done: (Boolean) -> Unit) {
            error("the media lane asks for no permission")
        }
        override fun hasPermission(permission: String): Boolean = error("the media lane needs no permission")
        fun last() = replies.last()
    }

    private class FakeDevice : MediaDevice {
        val installed = mutableSetOf<String>()
        var browser = true
        var musicApp: String? = null
        val started = mutableListOf<MediaLaunch>()
        var startWorks = true
        var playing = false
        val keys = mutableListOf<Int>()
        var keyWorks = true
        var level: MediaDevice.Level? = MediaDevice.Level(7, 15)
        val steps = mutableListOf<Boolean>()

        override fun canStart(launch: MediaLaunch): Boolean = when {
            launch.packageName.isNotEmpty() -> launch.packageName in installed
            launch.action == MediaHandover.ACTION_VIEW -> browser
            launch.action == MediaHandover.ACTION_PLAY_FROM_SEARCH -> musicApp != null
            else -> false
        }
        override fun appName(launch: MediaLaunch): String? =
            if (launch.packageName.isEmpty() && launch.action == MediaHandover.ACTION_PLAY_FROM_SEARCH) musicApp else null
        override fun start(launch: MediaLaunch): Boolean { started += launch; return startWorks }
        override fun playing() = playing
        override fun mediaKey(keyCode: Int): Boolean { keys += keyCode; return keyWorks }
        override fun stepVolume(up: Boolean): MediaDevice.Level? { steps += up; return level }
    }

    private class FakeScreen : CinemaSurface {
        class Show(val video: MediaReference.YouTubeVideo, val view: CinemaScreen.View, val autoplay: Boolean,
                   val report: (CinemaSurface.Report) -> Unit)
        val shows = mutableListOf<Show>()
        val updates = mutableListOf<CinemaScreen.View>()
        var pauses = 0
        var plays = 0
        /** false: no player stands visibly on the screen (room closed, app not in front). */
        var visible = true
        var closes = 0
        override fun show(video: MediaReference.YouTubeVideo, view: CinemaScreen.View, autoplay: Boolean,
                          report: (CinemaSurface.Report) -> Unit) { shows += Show(video, view, autoplay, report) }
        override fun update(view: CinemaScreen.View) { updates += view }
        override fun pause() { pauses++ }
        override fun play(): Boolean { plays++; return visible }
        override fun close() { closes++ }
        fun report(report: CinemaSurface.Report) = shows.last().report(report)
    }

    private val host = FakeHost()
    private val device = FakeDevice()
    private val lane = OwnerMediaLane(host) { device }
    private val video = "AbCdEfGhI_-"
    private val policy = InternetConsentPolicy(InternetAccessMode.ALWAYS_ON)

    private fun grant(url: String): ApprovedWebResearchSession =
        ApprovedWebToolGate(policy).authorizeAlwaysOn(WebToolRequest.Read(url), ResearchMode.STANDARD)!!

    private fun say(text: String): Boolean {
        assertTrue(text, lane.accepts(text))
        return lane.handle(text)
    }

    // ---- handovers -----------------------------------------------------------------------------------------------

    @Test fun offersTheServiceAndStartsItOnlyAfterTheOwnersYes() {
        device.installed += MediaService.SPOTIFY.packageName
        assertTrue(say("Spiel Queen auf Spotify"))
        assertEquals(listOf("Spiel Queen auf Spotify"), host.accepted)
        assertEquals("Soll ich „Queen“ in Spotify abspielen?", host.last())
        assertTrue(device.started.isEmpty())
        assertTrue(lane.awaitingAnswer())
        assertTrue(lane.answer("Ja, bitte"))
        assertEquals(MediaHandover.play(MediaService.SPOTIFY, "Queen")[0], device.started.single())
        assertEquals("An Spotify übergeben.", host.last())
        assertEquals("MEDIEN · „Queen“ in Spotify abspielen", host.activities.last())
        assertFalse(lane.awaitingAnswer())
        assertFalse(lane.answer("Ja"))
        assertEquals(1, device.started.size)
    }

    @Test fun noOtherSentenceAndALateYesStartNothing() {
        device.installed += MediaService.SPOTIFY.packageName
        say("Spiel Queen auf Spotify")
        assertFalse(lane.answer("Wie spät ist es?"))
        assertTrue(lane.answer("Nein"))
        assertEquals("Gut, ich öffne nichts.", host.last())
        assertFalse(lane.awaitingAnswer())
        // Too late.
        say("Spiel Queen auf Spotify")
        host.clock += OwnerMediaLane.ANSWER_WINDOW_MS + 1
        assertFalse(lane.awaitingAnswer())
        assertFalse(lane.answer("Ja"))
        // Another conversation.
        say("Spiel Queen auf Spotify")
        host.sessionId = "s2"
        assertFalse(lane.answer("Ja"))
        // Reset by the lanes when another sentence comes.
        host.sessionId = "s1"
        say("Spiel Queen auf Spotify")
        lane.reset()
        assertFalse(lane.answer("Ja"))
        assertTrue(device.started.isEmpty())
    }

    @Test fun aYesInALaterTurnBelongsToSomethingElse() {
        // The owner leaves the question open and asks the model; its answer ends with a question of its own. His „Ja“
        // to that must not start Spotify (Gegenprüfung: the offer was open for 120 s regardless of the turns between).
        device.installed += MediaService.SPOTIFY.packageName
        say("Spiel Queen auf Spotify")
        assertFalse(lane.answer("Wie wird das Wetter morgen?"))
        host.ownerTurn++ // the Activity shows that sentence as the owner's next turn; the model answers it
        assertFalse(lane.awaitingAnswer())
        assertFalse(lane.answer("Ja"))
        assertTrue(device.started.isEmpty())
        // The very next turn is still the answer.
        say("Spiel Queen auf Spotify")
        assertTrue(lane.awaitingAnswer())
        assertTrue(lane.answer("Ja"))
        assertEquals(1, device.started.size)
    }

    @Test fun withoutTheAppTheBrowserIsOfferedAsSuchAndWithoutBrowserNothing() {
        assertTrue(say("Such auf YouTube nach Katzenvideos"))
        assertEquals("YouTube ist auf dem Handy nicht installiert. Soll ich es im Browser öffnen?", host.last())
        assertTrue(lane.answer("Ja"))
        val started = device.started.single()
        assertEquals("", started.packageName)
        assertEquals("https://www.youtube.com/results?search_query=Katzenvideos", started.uri)
        assertEquals("Im Browser geöffnet.", host.last())

        device.browser = false
        say("Spiel Stranger Things auf Netflix")
        assertEquals("Auf dem Handy nimmt keine App das an – auch kein Browser für Netflix.", host.last())
        assertFalse(lane.awaitingAnswer())
    }

    @Test fun androidRefusingTheStartIsSaid() {
        device.installed += MediaService.NETFLIX.packageName
        device.startWorks = false
        say("Zeig mir Stranger Things auf Netflix")
        assertEquals("Soll ich in Netflix nach „Stranger Things“ suchen?", host.last())
        lane.answer("Ja")
        assertEquals("Android hat das nicht geöffnet; ich habe nichts weiter versucht.", host.last())
        assertEquals(1, device.started.size)
    }

    @Test fun musicWithoutAServiceGoesToTheMusicAppThePhoneHas() {
        device.musicApp = "Beispiel-Player"
        say("Spiel Musik von Queen")
        assertEquals("Soll ich „Queen“ in Beispiel-Player abspielen?", host.last())
        lane.answer("Gern")
        assertEquals(MediaHandover.FOCUS_ARTIST, device.started.single().extras[MediaHandover.EXTRA_FOCUS])
        assertEquals("An die Musik-App übergeben.", host.last())

        device.musicApp = null
        say("Spiel das Lied Radio Ga Ga")
        assertEquals("Auf dem Handy nimmt keine App das an.", host.last())
    }

    @Test fun youTubeMusicIsOfferedInItsOwnApp() {
        device.installed += MediaService.YOUTUBE_MUSIC.packageName
        say("Spiel Queen auf YouTube Music")
        assertEquals("Soll ich „Queen“ in YouTube Music abspielen?", host.last())
        lane.answer("ok")
        assertEquals("com.google.android.apps.youtube.music", device.started.single().packageName)
        assertEquals("An YouTube Music übergeben.", host.last())
    }

    @Test fun theRadioOpensInItsOwnAppOrOnItsOwnWebsite() {
        device.installed += RadioStation.OE3.appPackage
        assertTrue(say("Spiel Ö3"))
        assertEquals("Soll ich die Ö3-App öffnen? Den Livestream startest du dort.", host.last())
        lane.answer("Ja")
        assertEquals(MediaHandover.ACTION_MAIN, device.started.single().action)
        assertEquals("Die Ö3-App ist offen; den Livestream startest du dort.", host.last())

        device.installed.clear()
        say("Ich möchte Ö3 hören")
        assertEquals("Die Ö3-App ist auf dem Handy nicht installiert. Soll ich oe3.orf.at im Browser öffnen? " +
            "Dort startest du den Livestream.", host.last())
        lane.answer("Ja")
        assertEquals("https://oe3.orf.at/", device.started.last().uri)
        assertEquals("oe3.orf.at ist offen; den Livestream startest du dort.", host.last())
        // Nothing of it reached the net from here.
        assertTrue(host.web.isEmpty())
    }

    @Test fun aSpotifyLinkIsOfferedWithoutTheAppsId() {
        device.installed += MediaService.SPOTIFY.packageName
        say("Spiel https://open.spotify.com/track/6rqhFgbbKwnb9MLmUQDhG6")
        assertEquals("Soll ich den Link in Spotify öffnen?", host.last())
        lane.answer("Ja")
        assertEquals("https://open.spotify.com/track/6rqhFgbbKwnb9MLmUQDhG6", device.started.single().uri)
        assertTrue(device.started.single().extras.isEmpty())
    }

    @Test fun theNewestVideoIsSaidHonestlyAndOfferedAsASearch() {
        device.installed += MediaService.YOUTUBE.packageName
        say("Zeig mir das neueste Video von Beispielkanal")
        assertEquals(MediaWords.newestNotReadable("Beispielkanal") + " Soll ich in YouTube nach „Beispielkanal“ suchen?", host.last())
        assertTrue(host.last().contains("kann ich nicht selbst nachsehen"))
        assertTrue(host.web.isEmpty())
        lane.answer("Ja")
        assertEquals("https://www.youtube.com/results?search_query=Beispielkanal", device.started.single().uri)
    }

    @Test fun aWishForAnotherDeviceIsAnsweredHonestlyAndStartsNothing() {
        device.installed += MediaService.SPOTIFY.packageName
        assertTrue(say("Spiel Queen auf Spotify auf dem Fernseher"))
        assertEquals(MediaWords.elsewhere(MediaTarget(MediaTarget.Kind.TELEVISION, "Fernseher")), host.last())
        assertTrue(host.last().startsWith("Auf dem Fernseher kann ich das von hier aus noch nicht abspielen"))
        assertTrue(say("Spiel Ö3 am Küchenradio"))
        assertTrue(host.last().startsWith("Auf dem Küchenradio kann ich"))
        assertTrue(say("Pausiere den Film auf dem Fernseher"))
        assertFalse(lane.awaitingAnswer())
        assertTrue(device.started.isEmpty() && device.keys.isEmpty())
        // The television's volume is the home area's.
        assertFalse(lane.accepts("Mach die Musik am Fernseher lauter"))
        assertFalse(lane.handle("Mach die Musik am Fernseher lauter"))
        assertTrue(device.steps.isEmpty())
    }

    // ---- what plays ----------------------------------------------------------------------------------------------

    @Test fun mediaKeysGoOutDirectlyAndAreReportedAsSent() {
        device.playing = true
        say("Pausiere die Musik")
        assertEquals(listOf(127), device.keys)
        assertEquals("Taste „Pause“ gesendet.", host.last())
        say("Spiel weiter")
        say("Nächstes Lied")
        say("Vorheriges Lied")
        say("Schließ das Video")
        assertEquals(listOf(127, 126, 87, 88, 86), device.keys)
        assertEquals("Taste „Stopp“ gesendet.", host.last())
        assertEquals("MEDIEN · Medientaste Stopp", host.activities.last())
        assertFalse(lane.awaitingAnswer())

        device.playing = false
        say("Pausiere die Musik")
        assertEquals("Am Handy spielt gerade nichts.", host.last())
        assertEquals(5, device.keys.size)

        device.playing = true
        device.keyWorks = false
        say("Nächstes Lied")
        assertEquals("Android hat die Medientaste nicht angenommen.", host.last())
    }

    @Test fun louderAndQuieterAreOneStepReadBack() {
        device.level = MediaDevice.Level(8, 15)
        say("Mach die Musik lauter")
        assertEquals("Lauter: Stufe 8 von 15.", host.last())
        device.level = MediaDevice.Level(15, 15)
        say("Musik lauter")
        assertEquals("Die Medienlautstärke ist ganz oben (15 von 15).", host.last())
        device.level = MediaDevice.Level(0, 15)
        say("Musik leiser")
        assertEquals("Die Medienlautstärke ist auf null.", host.last())
        device.level = MediaDevice.Level(4, 15)
        say("Dreh das Video runter")
        assertEquals("Leiser: Stufe 4 von 15.", host.last())
        device.level = null
        say("Mach die Musik leiser")
        assertEquals("Die Medienlautstärke lässt sich an diesem Gerät nicht ändern.", host.last())
        assertEquals(listOf(true, true, false, false, false), device.steps)
        assertFalse(lane.awaitingAnswer())
    }

    // ---- the cinema screen ---------------------------------------------------------------------------------------

    private fun showVideo(screen: FakeScreen = FakeScreen()): Pair<FakeScreen, ApprovedWebResearchSession> {
        host.screen = screen
        device.installed += MediaService.YOUTUBE.packageName
        assertTrue(say("Spiel https://youtu.be/$video ab"))
        val ask = host.web.last()
        assertEquals(WebToolRequest.Read("https://www.youtube.com/embed/$video"), ask.call)
        assertEquals("Für das Video lädt die App den Abspieler von YouTube.", ask.explanation)
        val session = grant("https://www.youtube.com/embed/$video")
        ask.completed(session)
        return screen to session
    }

    @Test fun aYouTubeLinkPlaysOnTheCinemaScreenAfterTheInternetGrant() {
        val (screen, session) = showVideo()
        val show = screen.shows.single()
        assertEquals(MediaReference.YouTubeVideo(video), show.video)
        assertTrue(show.autoplay)
        assertEquals(CinemaScreen.State.LOADING, show.view.state)
        assertEquals("YouTube-Video", show.view.headline)
        assertEquals("Das Video kommt auf die Leinwand.", host.last())
        assertTrue(device.started.isEmpty())
        screen.report(CinemaSurface.Report.Placed)
        screen.report(CinemaSurface.Report.Player(CinemaScreen.Event.PlayerReady))
        screen.report(CinemaSurface.Report.Player(CinemaScreen.Event.PlayerState(1)))
        assertEquals(CinemaScreen.State.PLAYING, screen.updates.last().state)
        // The wait for the screen's place is over: nothing more happens. Beside it, the grant is watched.
        assertEquals(listOf(OwnerMediaLane.SCREEN_WAIT_MS, OwnerMediaLane.GRANT_CHECK_MS), host.timers.map { it.first })
        val (millis, timeout) = host.timers.first()
        assertEquals(OwnerMediaLane.SCREEN_WAIT_MS, millis)
        timeout()
        assertEquals(0, screen.closes)

        say("Pausiere das Video")
        assertEquals(1, screen.pauses)
        assertEquals("Das Video auf der Leinwand hält an.", host.last())
        say("Spiel weiter")
        assertEquals(1, screen.plays)
        assertTrue(device.keys.isEmpty())
        say("Schließ das Video")
        assertEquals(1, screen.closes)
        assertEquals("Die Leinwand ist zu.", host.last())
        assertFalse(session.isAuthorized())
        // Afterwards a pause is for the phone again.
        say("Pausiere das Video")
        assertEquals("Am Handy spielt gerade nichts.", host.last())
        assertEquals(1, screen.pauses)
    }

    @Test fun withoutAGrantNothingLoads() {
        host.screen = FakeScreen()
        say("https://youtu.be/$video")
        val ask = host.web.single()
        assertEquals("Video nicht geladen: Es liegt keine Internetfreigabe dafür vor.", ask.notGranted)
        val replies = host.replies.size
        ask.completed(null)
        assertTrue((host.screen as FakeScreen).shows.isEmpty())
        assertEquals(replies, host.replies.size)
        assertTrue(host.timers.isEmpty())
    }

    @Test fun withTheInternetOffOrWithoutAStageTheVideoIsOfferedInTheApp() {
        device.installed += MediaService.YOUTUBE.packageName
        host.screen = FakeScreen()
        host.mode = InternetAccessMode.OFF
        say("https://youtu.be/$video")
        assertTrue(host.web.isEmpty())
        assertEquals("Das Internet ist in Continuum ausgeschaltet; auf der Leinwand kann ich das Video nicht laden. " +
            "Soll ich das Video in YouTube öffnen?", host.last())
        lane.answer("Ja")
        assertEquals("https://www.youtube.com/watch?v=$video", device.started.single().uri)

        host.mode = InternetAccessMode.ASK
        host.screen = null
        say("Spiel https://youtu.be/$video ab")
        assertTrue(host.web.isEmpty())
        assertEquals("Soll ich das Video in YouTube öffnen?", host.last())
    }

    @Test fun aScreenTooSmallOrNeverOpenHandsTheVideoToTheApp() {
        val (screen, session) = showVideo()
        screen.report(CinemaSurface.Report.Refused(CinemaScreen.Refusal.TOO_SMALL))
        assertEquals(1, screen.closes)
        assertFalse(session.isAuthorized())
        assertEquals("Die Leinwand ist gerade zu klein für YouTubes Abspieler. Soll ich das Video in YouTube öffnen?", host.said.last())
        assertTrue(lane.answer("Ja"))
        assertEquals("https://www.youtube.com/watch?v=$video", device.started.single().uri)

        val (second, _) = showVideo(FakeScreen())
        host.timers.last { it.first == OwnerMediaLane.SCREEN_WAIT_MS }.second()
        assertEquals(1, second.closes)
        assertEquals("Die Leinwand ist gerade nicht offen. Soll ich das Video in YouTube öffnen?", host.said.last())
    }

    @Test fun aVideoTheEmbeddedPlayerMayNotShowIsOfferedOnceInTheApp() {
        val (screen, _) = showVideo()
        screen.report(CinemaSurface.Report.Placed)
        screen.report(CinemaSurface.Report.Player(CinemaScreen.Event.PlayerError(101)))
        assertEquals(CinemaScreen.State.ERROR, screen.updates.last().state)
        assertEquals("Der Inhaber erlaubt die Wiedergabe nur bei YouTube selbst. Soll ich das Video in YouTube öffnen?", host.said.last())
        val said = host.said.size
        screen.report(CinemaSurface.Report.Player(CinemaScreen.Event.PlayerError(150)))
        screen.report(CinemaSurface.Report.Player(CinemaScreen.Event.PlayerError(5)))
        assertEquals(said, host.said.size)
        // The yes ends the screen before the app opens.
        lane.answer("Ja")
        assertEquals(1, screen.closes)
        assertEquals(1, device.started.size)
    }

    @Test fun anInvalidVideoIsShownAsSuchWithoutAnOffer() {
        val (screen, _) = showVideo()
        screen.report(CinemaSurface.Report.Placed)
        screen.report(CinemaSurface.Report.Player(CinemaScreen.Event.PlayerError(2)))
        assertEquals("Die Video-Kennung ist ungültig.", screen.updates.last().note)
        assertTrue(host.said.isEmpty())
        assertFalse(lane.awaitingAnswer())
    }

    @Test fun aRevokedGrantOrTheInternetSwitchedOffEndsTheVideo() {
        val (screen, _) = showVideo()
        screen.report(CinemaSurface.Report.Placed)
        policy.cancel()
        screen.report(CinemaSurface.Report.Player(CinemaScreen.Event.PlayerState(1)))
        assertEquals(1, screen.closes)
        assertEquals("Die Internetfreigabe gilt nicht mehr; ich habe das Video beendet.", host.said.last())
        assertTrue(screen.updates.isEmpty())

        val fresh = InternetConsentPolicy(InternetAccessMode.ALWAYS_ON)
        host.screen = FakeScreen()
        say("https://youtu.be/$video")
        host.web.last().completed(ApprovedWebToolGate(fresh).authorizeAlwaysOn(
            WebToolRequest.Read("https://www.youtube.com/embed/$video"), ResearchMode.STANDARD)!!)
        host.mode = InternetAccessMode.OFF
        (host.screen as FakeScreen).report(CinemaSurface.Report.Placed)
        assertEquals(1, (host.screen as FakeScreen).closes)
    }

    @Test fun anEndedGrantEndsTheVideoWithoutWaitingForThePlayer() {
        // The app's pause, the internet switch, another conversation or a stop end every grant at once; the player
        // must not go on streaming until it happens to send its next event (a long video sends none for minutes).
        val (screen, session) = showVideo()
        screen.report(CinemaSurface.Report.Placed)
        val watch = { host.timers.last { it.first == OwnerMediaLane.GRANT_CHECK_MS }.second() }
        watch()
        assertEquals(0, screen.closes)
        policy.cancel()
        val timers = host.timers.size
        watch()
        assertEquals(1, screen.closes)
        assertFalse(session.isAuthorized())
        assertEquals(MediaWords.GRANT_ENDED, host.said.last())
        assertEquals(timers, host.timers.size)
        assertTrue(screen.updates.isEmpty())

        val fresh = InternetConsentPolicy(InternetAccessMode.ALWAYS_ON)
        val next = FakeScreen()
        host.screen = next
        say("https://youtu.be/$video")
        host.web.last().completed(ApprovedWebToolGate(fresh).authorizeAlwaysOn(
            WebToolRequest.Read("https://www.youtube.com/embed/$video"), ResearchMode.STANDARD)!!)
        next.report(CinemaSurface.Report.Placed)
        host.mode = InternetAccessMode.OFF
        watch()
        assertEquals(1, next.closes)
        assertEquals(MediaWords.GRANT_ENDED, host.said.last())
    }

    @Test fun playingOnNeedsAVisiblePlayerAndAGrantThatStillHolds() {
        val (screen, _) = showVideo()
        say("Spiel weiter")
        assertEquals("Das Video kommt gleich auf die Leinwand.", host.last())
        assertEquals(0, screen.plays)
        screen.report(CinemaSurface.Report.Placed)
        // The room was closed: the player stands hidden and paused – no sound without its picture.
        screen.visible = false
        say("Spiel weiter")
        assertEquals("Die Leinwand ist gerade nicht offen; das Video bleibt angehalten.", host.last())
        screen.visible = true
        say("Spiel weiter")
        assertEquals("Das Video auf der Leinwand läuft weiter.", host.last())
        assertEquals(2, screen.plays)
        // A grant that ended in between is not played on.
        policy.cancel()
        say("Spiel weiter")
        assertEquals(MediaWords.GRANT_ENDED, host.last())
        assertEquals(2, screen.plays)
        assertEquals(1, screen.closes)
        assertTrue(device.keys.isEmpty())
    }

    @Test fun aGrantForAnOlderRequestOrAnotherConversationShowsNothing() {
        host.screen = FakeScreen()
        say("https://youtu.be/$video")
        val first = host.web.single()
        say("https://youtu.be/ZyXwVuTsR_1")
        val old = grant("https://www.youtube.com/embed/$video")
        first.completed(old)
        assertFalse(old.isAuthorized())
        assertTrue((host.screen as FakeScreen).shows.isEmpty())

        host.sessionId = "s2"
        val late = grant("https://www.youtube.com/embed/ZyXwVuTsR_1")
        host.web.last().completed(late)
        assertFalse(late.isAuthorized())
        assertTrue((host.screen as FakeScreen).shows.isEmpty())
    }

    @Test fun theStageGoingAwayEndsTheGrantAndAnotherAppClosesTheScreen() {
        val (screen, session) = showVideo()
        screen.report(CinemaSurface.Report.Closed)
        assertFalse(session.isAuthorized())
        device.playing = false
        say("Pausiere das Video")
        assertEquals("Am Handy spielt gerade nichts.", host.last())

        val (next, _) = showVideo(FakeScreen())
        next.report(CinemaSurface.Report.Placed)
        device.installed += MediaService.SPOTIFY.packageName
        say("Spiel Queen auf Spotify")
        lane.answer("Ja")
        assertEquals(1, next.closes)
        assertEquals(MediaService.SPOTIFY.packageName, device.started.last().packageName)
    }

    // ---- recogniser ----------------------------------------------------------------------------------------------

    @Test fun neighbouringAreasKeepTheirSentences() {
        listOf("Ruf Anna an", "Schreib Anna auf WhatsApp, dass ich später komme", "Fass mir die Nachrichten zusammen",
            "Wo ist Anna?", "Wie wird das Wetter morgen?", "Was steht heute im Kalender?", "Navigiere nach Beispielstadt",
            "Mach den Fernseher lauter", "Schalte auf Kanal 4", "Mach den Fernseher an", "Öffne Spotify", "Starte YouTube",
            "Programmiere mir eine Einkaufsliste", "Öffne die Akte", "Lies mir das Dokument vor", "Zeig mir die Figur",
            "Wie ist der Reifendruck vom Auto?", "Pause", "Lauter", "Leiser", "Weiter", "Mach lauter", "Sprich leiser",
            "Spiel Schach mit mir", "Was kostet Spotify?", "Schick Anna https://youtu.be/AbCdEfGhI_-", "Mach das Licht aus",
            "Ja", "Nein").forEach { text ->
            assertFalse(text, lane.accepts(text))
            assertFalse(text, lane.handle(text))
        }
        assertTrue(host.replies.isEmpty() && host.accepted.isEmpty())
        // The recogniser is pure: asking does not change the lane.
        repeat(3) { assertTrue(lane.accepts("Spiel Queen auf Spotify")) }
        assertFalse(lane.awaitingAnswer())
        assertTrue(host.replies.isEmpty())
    }

    @Test fun theLaneIsRegisteredAndWinsItsSentences() {
        val lanes = OwnerAreaLanes(OwnerAreaRegistry.lanes(host))
        assertTrue(OwnerIntentLane.MEDIA in lanes.lanes)
        assertEquals(OwnerIntentLane.MEDIA, lanes.winner("Spiel Queen auf Spotify"))
        assertEquals(OwnerIntentLane.MEDIA, lanes.winner("Spiel Ö3"))
        assertNull(lanes.winner("Ruf Anna an"))
        assertNull(lanes.winner("Mach die Musik am Fernseher lauter"))
    }
}
