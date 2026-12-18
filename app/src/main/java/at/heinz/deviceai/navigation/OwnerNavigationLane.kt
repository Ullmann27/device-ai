package at.heinz.deviceai.navigation

import android.Manifest
import at.heinz.deviceai.briefing.ContinuumNextSteps
import at.heinz.deviceai.cognitive.ApprovedWebResearchSession
import at.heinz.deviceai.cognitive.InternetAccessMode
import at.heinz.deviceai.cognitive.WebToolRequest
import at.heinz.deviceai.lanes.OwnerAreaHost
import at.heinz.deviceai.lanes.OwnerAreaLane
import at.heinz.deviceai.lanes.PermissionAnswer
import at.heinz.deviceai.notifications.DriveBackgroundAnnouncer
import at.heinz.deviceai.understanding.OwnerIntentLane
import at.heinz.deviceai.worldview.AnswerCache
import at.heinz.deviceai.worldview.GeoPoint
import at.heinz.deviceai.worldview.MapEndpoint
import at.heinz.deviceai.worldview.OpenMapFormatException
import at.heinz.deviceai.worldview.PlaceSearch
import at.heinz.deviceai.worldview.RequestPacer
import at.heinz.deviceai.worldview.WorldText
import org.json.JSONObject
import java.util.TimeZone
import java.util.concurrent.CancellationException

/**
 * Continuum's own car navigation as an area lane: the destination by voice, the live position, the route from the
 * public FOSSGIS Valhalla server (fastest or shortest, alternatives, lanes), turn-by-turn announcements, recalculation
 * after leaving the route, and the stage's navigation display with its map part.
 *
 * Every network read goes through the owner's web grant (confirmWeb + webRead, ToolGate). What cannot work is said in
 * one sentence and nothing else is done: no internet, no location permission, GPS off, no traffic source.
 *
 * In the internet mode "Fragen" the question for a route to drive also names the live map (tiles of OpenFreeMap): its
 * yes covers the map of that one drive, marked "mapGrant" in the display, and ends with the drive or with a switch of
 * the internet mode ("mapGrantRevision"); "Route neu berechnen" asks again. During a drive the owner switches the
 * camera view by voice ("Kamera an", "Zurück zur Karte"): Android's camera permission first, the map stays when it is
 * refused, and the wish ends with the drive.
 */
internal class OwnerNavigationLane(
    private val host: OwnerAreaHost,
    positions: NavPositionSource? = null,
    settings: NavSettings? = null,
    backgroundVoice: NavBackgroundVoice? = null,
    private val foreground: () -> Boolean = { DriveBackgroundAnnouncer.foregroundPresenterActive },
    private val wallClock: () -> Long = System::currentTimeMillis,
    private val zone: () -> TimeZone = { TimeZone.getDefault() },
    /** Waits inside a web read (worker thread) so that each server gets at most one request per second. */
    private val pause: (Long) -> Unit = { if (it > 0) Thread.sleep(it) },
    private val monotonic: () -> Long = { System.nanoTime() / 1_000_000 }
) : OwnerAreaLane {
    override val lane: OwnerIntentLane = OwnerIntentLane.NAVIGATION

    // The Android parts are made on first use: building the area registry (app start, host tests) touches no Android.
    private val positionsMade = lazy { positions ?: AndroidNavPosition(host.context) }
    private val settingsMade = lazy { settings ?: AndroidNavSettings(host.context) }
    private val voiceMade: Lazy<NavBackgroundVoice> =
        if (backgroundVoice != null) lazyOf(backgroundVoice) else lazy { AndroidNavBackgroundVoice(host.context) }
    private val positions: NavPositionSource by positionsMade
    private val settings: NavSettings by settingsMade
    private val backgroundVoice: NavBackgroundVoice by voiceMade

    private enum class Mode { GUIDE, PREVIEW, DISTANCE }
    private enum class Ask { NONE, DESTINATION, PLACE_SEARCH, START, SWITCH }

    private sealed interface Goal {
        /** For the display and the work log. */
        val label: String
        /** "nach Graz", "zur nächsten Tankstelle". */
        val toward: String
        data class Place(val name: String, val region: String?) : Goal {
            override val label: String get() = name
            override val toward: String get() = "nach $name"
        }
        data class Nearest(val kind: PoiKind) : Goal {
            override val label: String get() = kind.spoken + " in der Nähe"
            override val toward: String get() = kind.dative
        }
    }

    private data class Start(val request: String, val goal: Goal, val wishes: RouteWishes, val mode: Mode)

    /**
     * [mapGrant]: the owner granted this route in the mode "Fragen" with the question that named the live map – the
     * internet mode's revision at his yes (OwnerAreaHost.internetModeRevision); null: no map grant.
     */
    private class Plan(val target: NavTarget, val main: PlannedRoute, val layer: RouteLayer,
                       val alternatives: List<Pair<PlannedRoute, RouteLayer>>, val mapGrant: Long? = null)

    /** A web grant that was asked for and whose answer has not come yet; [lost] lets go when it never will. */
    private class ConsentWait(val lost: () -> Unit)

    private class Session(val target: NavTarget, plan: Plan) {
        var route: PlannedRoute = plan.main
        var layer: RouteLayer = plan.layer
        var guidance = Guidance(plan.main, track = plan.layer.track)
        var alternatives: List<Pair<PlannedRoute, RouteLayer>> = plan.alternatives
        var wishes: RouteWishes = plan.main.wishes
        val announcer = NavAnnouncer()
        val gate = RerouteGate()
        var view: GuidanceView? = null
        var showAlternativesUntil = 0L
        var traffic: JSONObject? = null
        var status: String? = null
        var arrived = false
        var offlineSaid = false
        var failureSaid = false
        /** The owner asked for the camera view of this drive. */
        var camera = false
        /** The live map of this drive is granted in the mode "Fragen" (see [Plan.mapGrant]); valid until a mode switch. */
        var mapGrant: Long? = plan.mapGrant

        fun replace(main: PlannedRoute, layer: RouteLayer, wishes: RouteWishes,
                    alternatives: List<Pair<PlannedRoute, RouteLayer>>) {
            route = main
            this.layer = layer
            guidance = Guidance(main, track = layer.track)
            this.alternatives = alternatives
            this.wishes = wishes
            announcer.reset()
        }
    }

    private var ask = Ask.NONE
    private var pending: Start? = null
    private var preview: Plan? = null
    private var switchRoute: Pair<PlannedRoute, RouteLayer>? = null
    private var switchWishes: RouteWishes? = null
    private var session: Session? = null
    private var computing = false
    /** Android's camera question is open (asked for the camera view). */
    private var cameraAsking = false
    /** The owner still wants the camera view he asked Android for; "Kamera aus" while the question is open withdraws it. */
    private var cameraWanted = false
    private var consent: ConsentWait? = null
    private var generation = 0
    private var positionsOn = false
    private var latest: NavFix? = null
    private var waiter: ((NavFix?) -> Unit)? = null
    private var fixesSinceAlive = 0
    private val pacer = PanelPacer()
    /** The Nominatim policy asks for a cache on the device; found destinations are kept six hours in memory. */
    private val placeCache = AnswerCache<NavTarget>(32, 6 * 60 * 60 * 1000L)
    private var panelPending: JSONObject? = null
    private var panelFlushScheduled = false

    /** true while a guidance runs (for tests and other areas). */
    val guiding: Boolean get() = session != null

    override fun accepts(request: String): Boolean = NavWishes.read(request, host.assistantName, session != null) != null

    override fun awaitingAnswer(): Boolean = ask != Ask.NONE

    override fun handle(request: String): Boolean {
        val wish = NavWishes.read(request, host.assistantName, session != null) ?: return false
        host.acceptOwnerTurn(request)
        when (wish) {
            NavWish.Stop -> stop(request)
            NavWish.Start -> askDestination(request)
            NavWish.Home -> host.reply(request, HOME_UNKNOWN)
            NavWish.Traffic -> host.reply(request, TrafficSources.NOT_CONNECTED)
            NavWish.Remaining -> host.reply(request, remainingText())
            NavWish.Repeat -> host.reply(request, repeatText())
            NavWish.Alternatives -> alternatives(request)
            NavWish.Recalculate -> recalculate(request)
            is NavWish.Change -> change(request, wish.wishes)
            is NavWish.Camera -> camera(request, wish.on)
            is NavWish.Drive -> begin(Start(request, Goal.Place(wish.destination, wish.region), wish.wishes,
                if (wish.preview) Mode.PREVIEW else Mode.GUIDE))
            is NavWish.Nearest -> begin(Start(request, Goal.Nearest(wish.kind), wish.wishes,
                if (wish.preview) Mode.PREVIEW else Mode.GUIDE))
            is NavWish.HowFar -> {
                val goal = wish.kind?.let { Goal.Nearest(it) }
                    ?: wish.destination?.let { Goal.Place(it, wish.region) }
                if (goal == null) host.reply(request, HOME_UNKNOWN) else begin(Start(request, goal, RouteWishes(), Mode.DISTANCE))
            }
        }
        return true
    }

    override fun answer(request: String): Boolean = when (ask) {
        Ask.NONE -> false
        Ask.DESTINATION -> answerDestination(request)
        Ask.PLACE_SEARCH -> answerPlaceSearch(request)
        Ask.START -> answerStart(request)
        Ask.SWITCH -> answerSwitch(request)
    }

    override fun reset() {
        val asked = ask != Ask.NONE
        ask = Ask.NONE
        pending = null
        preview = null
        switchRoute = null
        switchWishes = null
        if (asked && session == null && !computing) {
            stopPositions()
            clearPanel()
        }
    }

    /**
     * A traffic message of a connected source. None is connected yet (see [TrafficSources]); the decision and the
     * way around are built and tested so that a source only has to call this.
     */
    fun trafficReport(report: TrafficReport) {
        val s = session ?: return
        val view = s.view ?: return
        val verdict = TrafficJudge.judge(report, s.guidance.track, view.along)
        host.activity("NAVIGATION · Verkehrsmeldung ${report.source} · ${verdict.action} · ${verdict.reason}")
        when (verdict.action) {
            TrafficAction.IGNORE -> Unit
            TrafficAction.WATCH -> {
                s.traffic = TrafficJudge.panel(report, verdict)
                speak("${report.source}: ${NavWords.sentence(verdict.reason)}")
            }
            TrafficAction.REROUTE -> {
                s.traffic = TrafficJudge.panel(report, verdict, reroute = "wird gesucht")
                speak("${report.source}: ${verdict.reason}. Ich suche eine Umfahrung.")
                reroute(s, s.wishes, exclude = report.where, announce = null, ownerAsked = true,
                    traffic = report to verdict)
            }
        }
        s.view?.let { showPanel(s, it) }
    }

    // ---- owner turns ----------------------------------------------------------------------------------------------

    private fun askDestination(request: String) {
        ask = Ask.DESTINATION
        if (session == null) offerPanel(NavPanel.entry(null))
        host.reply(request, session?.let { "Die Navigation nach ${it.target.name} läuft. Wohin soll es stattdessen gehen?" }
            ?: "Wohin soll es gehen?")
    }

    private fun answerDestination(request: String): Boolean {
        if (NavWishes.cancels(request, host.assistantName)) {
            host.acceptOwnerTurn(request)
            ask = Ask.NONE
            if (session == null) clearPanel()
            host.reply(request, "Gut, keine neue Navigation.")
            return true
        }
        // During a drive its own orders ("Kamera an", "Zurück zur Karte", "Wiederhole die Ansage") are no destination:
        // the question gives way, and the switch hands the sentence to handle() (OwnerAreaLanes.serve resets it).
        if (session != null) when (NavWishes.read(request, host.assistantName, guiding = true)) {
            is NavWish.Camera, is NavWish.Change, NavWish.Remaining, NavWish.Alternatives, NavWish.Repeat,
            NavWish.Recalculate -> return false
            else -> Unit
        }
        val wish = NavWishes.destinationAnswer(request, host.assistantName) ?: return false
        host.acceptOwnerTurn(request)
        ask = Ask.NONE
        when (wish) {
            is NavWish.Drive -> begin(Start(request, Goal.Place(wish.destination, wish.region), wish.wishes, Mode.GUIDE))
            is NavWish.Nearest -> begin(Start(request, Goal.Nearest(wish.kind), wish.wishes, Mode.GUIDE))
            else -> host.reply(request, HOME_UNKNOWN)
        }
        return true
    }

    private fun answerPlaceSearch(request: String): Boolean {
        val start = pending ?: run { ask = Ask.NONE; return false }
        return when {
            ContinuumNextSteps.isYes(request, host.assistantName) -> {
                host.acceptOwnerTurn(request)
                ask = Ask.NONE
                pending = null
                settings.placeSearchAccepted = true
                begin(start.copy(request = request))
                true
            }
            ContinuumNextSteps.isNo(request, host.assistantName) -> {
                host.acceptOwnerTurn(request)
                ask = Ask.NONE
                pending = null
                host.reply(request, "Gut, dann suche ich keine Orte. Ohne Ortssuche finde ich kein Ziel; ich frage beim nächsten Navigationswunsch wieder.")
                true
            }
            else -> false
        }
    }

    private fun answerStart(request: String): Boolean {
        val plan = preview ?: run { ask = Ask.NONE; return false }
        return when {
            ContinuumNextSteps.isYes(request, host.assistantName) -> {
                host.acceptOwnerTurn(request)
                ask = Ask.NONE
                preview = null
                host.reply(request, "Los geht's nach ${plan.target.name}.")
                startGuidance(plan, announce = false)
                true
            }
            ContinuumNextSteps.isNo(request, host.assistantName) -> {
                host.acceptOwnerTurn(request)
                ask = Ask.NONE
                preview = null
                if (session == null) { stopPositions(); clearPanel() }
                host.reply(request, "Gut, ich führe dich nicht hin.")
                true
            }
            else -> false
        }
    }

    private fun answerSwitch(request: String): Boolean {
        val s = session ?: run { ask = Ask.NONE; return false }
        return when {
            ContinuumNextSteps.isYes(request, host.assistantName) -> {
                host.acceptOwnerTurn(request)
                ask = Ask.NONE
                val other = switchRoute
                val wishes = switchWishes
                switchRoute = null
                switchWishes = null
                val fix = latest
                if (other != null && fix != null && other.second.track.snap(fix.point).offset <= SWITCH_NEAR_METERS) {
                    val previous = s.route to s.layer
                    s.replace(other.first, other.second, other.first.wishes, listOf(previous))
                    host.reply(request, "Ich nehme die ${other.first.label}.")
                    showFix(s, fix)
                } else if (wishes != null) {
                    host.reply(request, "Ich berechne die ${wishes.label} von hier aus.")
                    if (!reroute(s, wishes, announce = null, ownerAsked = true)) host.say(REROUTE_NOT_NOW)
                } else host.reply(request, "Diese Alternative ist von hier aus nicht mehr zu erreichen.")
                true
            }
            ContinuumNextSteps.isNo(request, host.assistantName) -> {
                host.acceptOwnerTurn(request)
                ask = Ask.NONE
                switchRoute = null
                switchWishes = null
                host.reply(request, "Gut, ich bleibe auf der Route.")
                true
            }
            else -> false
        }
    }

    private fun stop(request: String) {
        val running = session != null || computing || preview != null || positionsOn
        finish()
        host.reply(request, if (running) "Navigation beendet." else "Es läuft keine Navigation.")
    }

    private fun remainingText(): String {
        val s = session ?: return "Es läuft keine Navigation."
        val view = s.view ?: return "Ich warte noch auf den ersten GPS-Standort."
        if (view.phase == GuidancePhase.ARRIVED) return "Du bist am Ziel."
        return "Noch ${NavWords.distance(view.remainingMeters)}, etwa ${NavWords.duration(view.remainingSeconds)}. " +
            "Ankunft gegen ${eta(view.remainingSeconds)} Uhr, ohne aktuelle Verkehrslage."
    }

    private fun repeatText(): String {
        val s = session ?: return "Es läuft keine Navigation."
        return s.announcer.last ?: s.view?.let { s.announcer.describe(it, s.route) } ?: "Es gab noch keine Ansage."
    }

    private fun alternatives(request: String) {
        val s = session ?: return
        val other = s.alternatives.firstOrNull()
        if (other == null) {
            val wishes = s.wishes.copy(profile = if (s.wishes.profile == RouteProfile.FASTEST) RouteProfile.SHORTEST
                else RouteProfile.FASTEST, economy = false)
            switchWishes = wishes
            switchRoute = null
            ask = Ask.SWITCH
            host.reply(request, "Der Routendienst hat keine weitere Route geliefert. Soll ich die ${wishes.label} von hier aus berechnen?")
            return
        }
        s.showAlternativesUntil = host.nowMillis() + ALTERNATIVES_SHOWN_MILLIS
        val delta = NavPanel.deltaMinutes(s.route, other.first)
        val time = when {
            delta > 0 -> "$delta Minuten langsamer"
            delta < 0 -> "${-delta} Minuten schneller"
            else -> "etwa gleich schnell"
        }
        switchRoute = other
        switchWishes = other.first.wishes.takeIf { it != s.wishes }
        ask = Ask.SWITCH
        host.reply(request, "${other.first.label.replaceFirstChar { it.titlecase() }}: ${NavWords.distance(other.first.lengthMeters)}, " +
            "$time. Soll ich sie nehmen?")
        s.view?.let { showPanel(s, it) }
    }

    private fun change(request: String, wishes: RouteWishes) {
        val s = session ?: return
        val note = if (wishes.economy) " Ein Verbrauchsmodell habe ich nicht; die kürzeste Strecke steht für die sparsamste." else ""
        if (reroute(s, wishes, announce = null, ownerAsked = true)) host.reply(request, "Ich berechne die ${wishes.label} von hier aus.$note")
        else host.reply(request, REROUTE_NOT_NOW)
    }

    /**
     * "Route neu berechnen": the same wishes from here. In the mode "Fragen" it asks again – with the live map in the
     * question when this drive's map grant is gone (a switch of the internet mode); the page names this sentence then.
     */
    private fun recalculate(request: String) {
        val s = session ?: return
        if (reroute(s, s.wishes, announce = null, ownerAsked = true)) host.reply(request, RECALCULATING)
        else host.reply(request, REROUTE_NOT_NOW)
    }

    /**
     * "Kamera an" / "Zurück zur Karte" during the drive. The stage shows the rear camera's picture with the route's
     * arrows (holo-map.js, only at its full level, and only with Android's camera permission); the map stays in the
     * display and comes back whenever the picture cannot run. Asked once; refused, the map stays. "Kamera aus" while
     * Android's question is still open withdraws the wish: a later yes there turns nothing on.
     */
    private fun camera(request: String, on: Boolean) {
        val s = session ?: return
        if (!on) {
            if (cameraAsking && cameraWanted) {
                cameraWanted = false
                host.activity("NAVIGATION · Kamera-Wunsch zurückgenommen · Androids Frage ist noch offen")
                host.reply(request, CAMERA_WITHDRAWN)
                return
            }
            if (!s.camera) { host.reply(request, CAMERA_NOT_ON); return }
            s.camera = false
            host.activity("NAVIGATION · Kamera-Ansicht aus")
            host.reply(request, CAMERA_OFF)
            s.view?.let { showPanel(s, it) }
            return
        }
        when {
            s.arrived -> host.reply(request, CAMERA_ARRIVED)
            s.camera -> host.reply(request, CAMERA_ALREADY)
            host.hasPermission(Manifest.permission.CAMERA) -> { cameraOn(s); host.reply(request, CAMERA_ON) }
            cameraAsking -> { cameraWanted = true; host.reply(request, CAMERA_WAITING) }
            else -> askCamera(request)
        }
    }

    /**
     * Asks Android for the camera. Android shows one question at a time: while another one of the app is open (an
     * ended drive's, another lane's), this one is not asked at all – no refusal, and the owner hears that.
     */
    private fun askCamera(request: String) {
        cameraAsking = true
        cameraWanted = true
        val gen = generation
        var asking = true
        var early: PermissionAnswer? = null
        host.askPermissions(arrayOf(Manifest.permission.CAMERA)) { answer ->
            if (asking) early = answer else cameraAnswered(gen, answer)
        }
        asking = false
        val answer = early
        if (answer == PermissionAnswer.BUSY) {
            cameraAsking = false
            cameraWanted = false
            host.activity("NAVIGATION · Kamera-Freigabe nicht gefragt · Android fragt gerade nach einer anderen Freigabe")
            host.reply(request, CAMERA_BUSY)
            return
        }
        host.reply(request, CAMERA_ASK)
        if (answer != null) cameraAnswered(gen, answer)
    }

    private fun cameraAnswered(gen: Int, answer: PermissionAnswer) {
        // The drive ended meanwhile: finish() has let go of the question.
        if (gen != generation) return
        cameraAsking = false
        val wanted = cameraWanted
        cameraWanted = false
        if (answer == PermissionAnswer.BUSY) {
            if (wanted) host.say(CAMERA_BUSY)
            return
        }
        if (answer != PermissionAnswer.GRANTED || !host.hasPermission(Manifest.permission.CAMERA)) {
            host.activity("NAVIGATION · Kamera-Freigabe nicht erteilt · die Karte bleibt")
            if (wanted) host.say(CAMERA_REFUSED)
            return
        }
        if (!wanted) {
            // "Kamera aus" came while Android asked: the permission is there now, the view stays off as he said.
            host.activity("NAVIGATION · Kamera-Freigabe erteilt · die Kamera-Ansicht bleibt aus, wie gewünscht")
            return
        }
        // Android answers before the screen is back in front; the stage follows once it is.
        host.later {
            val current = session
            if (gen == generation && current != null && !current.arrived) {
                if (!current.camera) cameraOn(current)
                host.say(CAMERA_ON)
            }
        }
    }

    private fun cameraOn(s: Session) {
        s.camera = true
        host.activity("NAVIGATION · Kamera-Ansicht an · Pfeile nach der Route, keine Spurerkennung, nichts gespeichert")
        s.view?.let { showPanel(s, it) }
    }

    // ---- starting a route -----------------------------------------------------------------------------------------

    private fun begin(start: Start) {
        if (host.internetMode() == InternetAccessMode.OFF) { host.reply(start.request, NO_INTERNET); return }
        settleConsent()
        if (computing) { host.reply(start.request, "Ich berechne gerade schon eine Route; einen Moment."); return }
        if (!settings.placeSearchAccepted) {
            pending = start
            ask = Ask.PLACE_SEARCH
            host.reply(start.request, PLACE_SEARCH_QUESTION)
            return
        }
        val note = if (start.wishes.economy) " Ein Verbrauchsmodell habe ich nicht; die kürzeste Strecke steht für die sparsamste." else ""
        host.reply(start.request, when {
            start.mode == Mode.DISTANCE -> "Ich rechne die Strecke ${start.goal.toward} aus."
            start.goal is Goal.Place -> "Ich suche ${start.goal.name} und berechne die ${start.wishes.label}.$note"
            else -> "Ich berechne die ${start.wishes.label} ${start.goal.toward}.$note"
        })
        locate(start)
    }

    private fun locate(start: Start) {
        val gen = generation
        if (!host.hasPermission(Manifest.permission.ACCESS_FINE_LOCATION)) {
            host.askPermissions(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)) { answer ->
                if (gen != generation) return@askPermissions
                when {
                    // Another question of the app is open in Android: this one was not asked, nothing was refused.
                    answer == PermissionAnswer.BUSY -> host.say(LOCATION_BUSY)
                    answer == PermissionAnswer.GRANTED && host.hasPermission(Manifest.permission.ACCESS_FINE_LOCATION) -> locate(start)
                    else -> host.say(NO_PERMISSION)
                }
            }
            return
        }
        if (!ensurePositions()) return
        if (session == null) offerPanel(NavPanel.entry(start.goal.label, "GPS wird gesucht"))
        withFix { fix ->
            if (gen != generation) return@withFix
            if (fix == null) {
                host.say(NO_FIX)
                if (session == null) { stopPositions(); clearPanel() }
            } else compute(start, fix, 0)
        }
    }

    private fun ensurePositions(): Boolean {
        if (positionsOn) return true
        return when (positions.start(::onFix)) {
            PositionStart.STARTED -> { positionsOn = true; true }
            PositionStart.NO_PERMISSION -> { host.say(NO_PERMISSION); false }
            PositionStart.GPS_OFF -> { host.say(GPS_OFF); false }
            PositionStart.UNAVAILABLE -> { host.say(NO_GPS); false }
        }
    }

    private fun withFix(then: (NavFix?) -> Unit) {
        val fix = latest
        if (fix != null && host.nowMillis() - fix.atMillis <= FRESH_FIX_MILLIS && fix.accuracyMeters <= FIRST_FIX_ACCURACY) {
            then(fix)
            return
        }
        waiter = then
        host.afterMillis(FIRST_FIX_TIMEOUT_MILLIS) {
            if (waiter === then) {
                waiter = null
                then(null)
            }
        }
    }

    private fun compute(start: Start, fix: NavFix, attempt: Int) {
        val gen = generation
        if (!host.idle()) {
            if (attempt >= BUSY_RETRIES) { host.say(BUSY); if (session == null) { stopPositions(); clearPanel() }; return }
            host.afterMillis(BUSY_RETRY_MILLIS) { if (gen == generation) compute(start, latest ?: fix, attempt + 1) }
            return
        }
        computing = true
        val place = settings.placeEndpoint
        val route = settings.routeEndpoint
        host.activity("NAVIGATION · ${start.goal.label} · Route wird berechnet")
        val letGo = {
            computing = false
            if (gen == generation && session == null) { stopPositions(); clearPanel() }
        }
        // A route to drive (not the distance alone) shows the live map. In the mode "Fragen" its question names the
        // map too, and the yes covers the map of this drive (NavPanel mapGrant → MapTileChannel.grantForDrive) until
        // the drive ends or the owner switches the internet mode.
        val withMap = start.mode != Mode.DISTANCE
        val mapAsked = withMap && host.internetMode() == InternetAccessMode.ASK
        askWeb(withMap, lost = letGo) { grant ->
            if (grant == null) { letGo(); return@askWeb }
            val mapGrant = if (mapAsked) mapRevision() else null
            host.webRead(grant, start.request, "Route berechnen", setOf(place.host, route.host),
                read = { fetch -> plan(fetch, start.goal, start.wishes, fix, start.mode, place, route, mapGrant) },
                done = done@{ result ->
                    // finish() has already let go of an older computation; a newer one keeps its flag.
                    if (gen != generation) return@done
                    computing = false
                    result.fold({ planned(start, it) }, { failed(it) })
                })
        }
    }

    /**
     * Asks for the web grant. The app's consent can end without any answer: another sentence or a plain "Ja" closes
     * the dialog (only "Ja, mach" counts there), the screen is left, another web question replaces it, or the app is
     * busy when the grant comes. Then the app is idle again and [answered] never comes; the lane notices that and
     * calls [lost] instead of "computing" for ever. A late answer to a question given up is cancelled.
     */
    private fun askWeb(withMap: Boolean, lost: () -> Unit, answered: (ApprovedWebResearchSession?) -> Unit) {
        val wait = ConsentWait(lost)
        consent = wait
        if (host.internetMode() == InternetAccessMode.ASK) host.say(if (withMap) WEB_ASK_HINT else ROUTE_ASK_HINT)
        // The question that names the live map says how long its yes holds (dialog and chat); the route alone keeps
        // the app's own "Gilt nur für diese Anfrage".
        host.confirmWebScoped(WebToolRequest.Search(if (withMap) GRANT_LABEL else ROUTE_GRANT_LABEL),
            if (withMap) WEB_EXPLANATION else ROUTE_EXPLANATION, if (withMap) MAP_SCOPE else null, WEB_REFUSED) { grant ->
            if (consent !== wait) {
                grant?.cancel()
                return@confirmWebScoped
            }
            consent = null
            answered(grant)
        }
        if (consent === wait) watchConsent(wait)
    }

    private fun watchConsent(wait: ConsentWait) {
        host.afterMillis(CONSENT_CHECK_MILLIS) {
            if (consent !== wait) return@afterMillis
            if (host.idle()) giveUpConsent(wait) else watchConsent(wait)
        }
    }

    /** Lets go at once of a question that is gone (a new wish must not hear "einen Moment"). */
    private fun settleConsent() {
        val wait = consent ?: return
        if (host.idle()) giveUpConsent(wait)
    }

    private fun giveUpConsent(wait: ConsentWait) {
        consent = null
        host.activity("NAVIGATION · Internetfreigabe ohne Antwort beendet")
        wait.lost()
    }

    private fun planned(start: Start, plan: Plan) {
        host.activity("NAVIGATION · ${plan.target.spoken} · ${ValhallaRoutes.logLine(plan.main)} · ${ValhallaRoutes.CREDIT}")
        when (start.mode) {
            Mode.DISTANCE -> {
                host.say("Bis ${plan.target.spoken}: ${NavWords.distance(plan.main.lengthMeters)}, etwa " +
                    "${NavWords.duration(plan.main.seconds)} mit dem Auto, ohne aktuelle Verkehrslage.")
                if (session == null) { stopPositions(); clearPanel() }
            }
            Mode.PREVIEW -> {
                preview = plan
                ask = Ask.START
                latest?.let { fix ->
                    if (session == null) offerPanel(NavPanel.preview(plan.layer, plan.target.name, fix.point, fix.accuracyMeters,
                        plan.alternatives.map { PanelAlternative(it.second, it.first.label, NavPanel.deltaMinutes(plan.main, it.first)) },
                        mapGrant = valid(plan.mapGrant)))
                }
                host.say("${summary(plan)} Soll ich dich hinführen?")
            }
            Mode.GUIDE -> startGuidance(plan, announce = true)
        }
    }

    private fun failed(error: Throwable) {
        host.say(failureText(error))
        if (session == null) { stopPositions(); clearPanel() }
    }

    private fun startGuidance(plan: Plan, announce: Boolean) {
        val previous = session
        val s = Session(plan.target, plan)
        // A new destination during a drive continues that drive: its camera view and its map grant stay.
        if (previous != null) {
            s.camera = previous.camera
            s.mapGrant = valid(s.mapGrant) ?: valid(previous.mapGrant)
        }
        session = s
        preview = null
        s.showAlternativesUntil = host.nowMillis() + ALTERNATIVES_SHOWN_MILLIS
        host.stage(STAGE_KEY, JSONObject().put("active", true).put("phase", "fahrt"))
        if (announce) speak(summary(plan) + alternativeNote(plan))
        if (!positionsOn && !ensurePositions()) return
        latest?.let { fix ->
            NavPositionBoard.publish(fix)
            showFix(s, fix)
        }
    }

    private fun summary(plan: Plan): String =
        "Bis ${plan.target.spoken}: ${NavWords.distance(plan.main.lengthMeters)}, etwa ${NavWords.duration(plan.main.seconds)}, " +
            "Ankunft gegen ${eta(plan.main.seconds)} Uhr."

    private fun alternativeNote(plan: Plan): String {
        if (plan.main.wishes.economy) return " Ein Verbrauchsmodell habe ich nicht; die kürzeste Strecke steht für die sparsamste."
        val other = plan.alternatives.firstOrNull()?.first ?: return ""
        val delta = NavPanel.deltaMinutes(plan.main, other)
        return when {
            delta > 0 -> " Die ${other.label} wäre ${NavWords.distance(other.lengthMeters)} und $delta Minuten langsamer."
            delta < 0 -> " Die ${other.label} wäre ${-delta} Minuten schneller."
            else -> ""
        }
    }

    private fun eta(seconds: Double): String = NavWords.clock(wallClock() + (seconds * 1000).toLong(), zone())

    // ---- the drive ------------------------------------------------------------------------------------------------

    private fun onFix(fix: NavFix) {
        latest = fix
        // A destroyed screen never runs `later`; then the position updates stop by themselves.
        fixesSinceAlive++
        if (fixesSinceAlive > ALIVE_FIXES) {
            positions.stop()
            positionsOn = false
            session = null
            waiter = null
            NavPositionBoard.clear()
            // The drive voice holds a speech engine of its own; nobody else would release it.
            backgroundVoice.release()
            return
        }
        host.later { fixesSinceAlive = 0 }
        val w = waiter
        if (w != null && fix.accuracyMeters <= FIRST_FIX_ACCURACY) {
            waiter = null
            w(fix)
        }
        session?.let { s ->
            NavPositionBoard.publish(fix)
            showFix(s, fix)
        }
    }

    private fun showFix(s: Session, fix: NavFix) {
        val view = s.guidance.update(fix)
        s.view = view
        s.announcer.next(view, s.route)?.let(::speak)
        when (view.phase) {
            GuidancePhase.ARRIVED -> if (!s.arrived) {
                s.arrived = true
                // The camera view belongs to the drive: at the destination the map takes over again.
                s.camera = false
                host.activity("NAVIGATION · Ziel erreicht · ${s.target.name}")
                val gen = generation
                host.afterMillis(ARRIVED_CLOSE_MILLIS) { if (gen == generation && session === s) finish() }
            }
            GuidancePhase.OFF_ROUTE -> reroute(s, s.wishes, announce = "Route wird neu berechnet.", ownerAsked = false)
            else -> Unit
        }
        showPanel(s, view)
    }

    /** @return true when a new route is being computed. */
    private fun reroute(s: Session, wishes: RouteWishes, exclude: List<GeoPoint> = emptyList(),
                        announce: String?, ownerAsked: Boolean,
                        traffic: Pair<TrafficReport, TrafficVerdict>? = null): Boolean {
        settleConsent()
        val now = host.nowMillis()
        if (!s.gate.mayStart(now, ownerAsked)) return false
        if (host.internetMode() == InternetAccessMode.OFF) {
            if (!s.offlineSaid) {
                s.offlineSaid = true
                speak("Ohne Internet kann ich die Route nicht neu berechnen.")
            }
            return false
        }
        if (!host.idle()) return false
        val fix = latest ?: return false
        s.gate.start(now)
        s.status = "Route wird neu berechnet"
        announce?.let(::speak)
        val gen = generation
        val endpoint = settings.routeEndpoint
        val remainingBefore = s.view?.remainingSeconds
        host.activity("NAVIGATION · Neuberechnung · ${wishes.label}")
        val letGo = {
            s.gate.finish(host.nowMillis(), false)
            s.status = null
            if (gen == generation && session === s) s.view?.let { showPanel(s, it) }
        }
        // The live map of this drive is granted already (or not asked for in this mode): then the question is about
        // the route alone. A grant from before a switch of the internet mode is gone: then the map is asked again.
        // A refused or lost question leaves the map as it was.
        val withMap = valid(s.mapGrant) == null
        val mapAsked = withMap && host.internetMode() == InternetAccessMode.ASK
        askWeb(withMap, lost = letGo) { grant ->
            if (grant == null) { letGo(); return@askWeb }
            if (mapAsked && gen == generation && session === s) mapRevision()?.let { s.mapGrant = it }
            host.webRead(grant, "Neuberechnung der Route", "Route neu berechnen", setOf(endpoint.host),
                read = { fetch -> reroutePlan(fetch, endpoint, fix, s.target, wishes, exclude) },
                done = done@{ result ->
                    s.gate.finish(host.nowMillis(), result.isSuccess)
                    s.status = null
                    if (gen != generation || session !== s) return@done
                    result.fold({ plan ->
                        s.failureSaid = false
                        s.replace(plan.main, plan.layer, wishes, emptyList())
                        if (traffic != null) {
                            val saved = remainingBefore?.let { before ->
                                ((before + (traffic.first.delaySeconds ?: 0) - plan.main.seconds) / 60).toInt()
                            }
                            s.traffic = TrafficJudge.panel(traffic.first, traffic.second,
                                reroute = plan.main.steps.firstNotNullOfOrNull { it.street } ?: "neue Route", savedMinutes = saved)
                        }
                        speak("Neue Route: ${NavWords.distance(plan.main.lengthMeters)}, Ankunft gegen ${eta(plan.main.seconds)} Uhr.")
                        latest?.let { showFix(s, it) }
                    }, { error ->
                        if (!s.failureSaid) {
                            s.failureSaid = true
                            speak(failureText(error) + " Ich versuche es gleich wieder.")
                        }
                        s.view?.let { showPanel(s, it) }
                    })
                })
        }
        s.view?.let { showPanel(s, it) }
        return true
    }

    private fun showPanel(s: Session, view: GuidanceView) {
        val alternatives = if (host.nowMillis() < s.showAlternativesUntil)
            s.alternatives.map { PanelAlternative(it.second, it.first.label, NavPanel.deltaMinutes(s.route, it.first)) }
            else emptyList()
        val status = s.status ?: if (view.phase == GuidancePhase.OFF_ROUTE) "Abseits der Route" else null
        offerPanel(NavPanel.drive(s.route, s.layer, view, s.target.name,
            if (view.phase == GuidancePhase.ARRIVED) null else eta(view.remainingSeconds), alternatives, s.traffic, status,
            camera = s.camera, mapGrant = valid(s.mapGrant)))
    }

    /** [grant] while the internet mode was not switched since the owner's yes; else null (the yes is gone). */
    private fun valid(grant: Long?): Long? = grant?.takeIf { it == host.internetModeRevision() }

    /** The revision a yes given now holds for – only in the mode "Fragen", where the question named the live map. */
    private fun mapRevision(): Long? =
        if (host.internetMode() == InternetAccessMode.ASK) host.internetModeRevision() else null

    private fun offerPanel(panel: JSONObject) {
        val text = panel.toString()
        val now = host.nowMillis()
        val wait = pacer.check(text, now)
        when {
            // The stage shows this display already: an older one still waiting ("Kamera aus" right before "Kamera an")
            // is outdated by it and must not follow.
            wait < 0 -> panelPending = null
            wait == 0L -> {
                pacer.sent(text, now)
                panelPending = null
                host.panel(panel)
            }
            else -> {
                panelPending = panel
                if (!panelFlushScheduled) {
                    panelFlushScheduled = true
                    val gen = generation
                    host.afterMillis(wait) {
                        panelFlushScheduled = false
                        if (gen == generation) panelPending?.let { panelPending = null; offerPanel(it) }
                    }
                }
            }
        }
    }

    private fun clearPanel() {
        panelPending = null
        pacer.sent(null, host.nowMillis())
        host.panel(null)
    }

    private fun speak(text: String) {
        if (foreground()) host.say(text) else backgroundVoice.say(text)
    }

    private fun finish() {
        generation++
        // An open web question and a running computation belong to what ends here; their late answers are dropped.
        computing = false
        consent = null
        cameraAsking = false
        cameraWanted = false
        session = null
        preview = null
        pending = null
        ask = Ask.NONE
        switchRoute = null
        switchWishes = null
        waiter = null
        stopPositions()
        clearPanel()
        host.stage(STAGE_KEY, null)
        if (voiceMade.isInitialized()) backgroundVoice.release()
        NavPositionBoard.clear()
    }

    private fun stopPositions() {
        waiter = null
        if (positionsOn) positions.stop()
        positionsOn = false
        latest = null
    }

    // ---- web reads (worker thread) --------------------------------------------------------------------------------

    private fun plan(fetch: (String, String) -> String, goal: Goal, wishes: RouteWishes, fix: NavFix, mode: Mode,
                     place: MapEndpoint, route: MapEndpoint, mapGrant: Long?): Plan {
        val target = when (goal) {
            is Goal.Place -> findPlace(fetch, place, goal, fix)
            is Goal.Nearest -> findNearest(fetch, place, route, goal.kind, fix)
        }
        val heading = fix.bearing?.takeIf { (fix.speedMps ?: 0.0) >= MOVING_MPS }
        val routes = fetchRoutes(fetch, route, fix, heading, target, wishes, if (mode == Mode.DISTANCE) 0 else 2, emptyList())
        val main = routes.first()
        val others = ArrayList<PlannedRoute>()
        if (mode != Mode.DISTANCE) {
            val otherWishes = wishes.copy(profile = if (wishes.profile == RouteProfile.FASTEST) RouteProfile.SHORTEST
                else RouteProfile.FASTEST, economy = false)
            runCatching { fetchRoutes(fetch, route, fix, heading, target, otherWishes, 0, emptyList()).first() }
                .getOrNull()?.let(others::add)
            others.addAll(routes.drop(1))
        }
        val alternatives = others.filter { NavPanel.differs(main, it) }.take(MAX_ALTERNATIVES)
            .map { it to RouteLayer(RouteTrack(it.shape)) }
        return Plan(target, main, RouteLayer(RouteTrack(main.shape)), alternatives, mapGrant)
    }

    private fun reroutePlan(fetch: (String, String) -> String, endpoint: MapEndpoint, fix: NavFix, target: NavTarget,
                            wishes: RouteWishes, exclude: List<GeoPoint>): Plan {
        val heading = fix.bearing?.takeIf { (fix.speedMps ?: 0.0) >= MOVING_MPS }
        val main = fetchRoutes(fetch, endpoint, fix, heading, target, wishes, 0, exclude).first()
        return Plan(target, main, RouteLayer(RouteTrack(main.shape)), emptyList())
    }

    private fun fetchRoutes(fetch: (String, String) -> String, endpoint: MapEndpoint, fix: NavFix, heading: Double?,
                            target: NavTarget, wishes: RouteWishes, alternates: Int,
                            exclude: List<GeoPoint>): List<PlannedRoute> {
        val attempts = listOf(alternates to true, 0 to true, 0 to false).distinct()
        var last: RouteServiceException? = null
        for ((count, narrative) in attempts) {
            pause(routePacer.reserve(monotonic()))
            val body = ValhallaRoutes.routeBody(fix.point, heading, target.point, wishes, count, exclude, narrative)
            try {
                // Too long is either too many characters for the reader (parse) or too many bytes (guarded).
                val text = guarded { fetch("Route", ValhallaRoutes.routeUrl(endpoint, body)) }
                return ValhallaRoutes.parse(text, wishes)
            } catch (error: RouteServiceException) {
                if (error.kind != RouteServiceException.Kind.TOO_LONG) throw error
                last = error
            }
        }
        throw last ?: RouteServiceException(RouteServiceException.Kind.TOO_LONG, "Route zu lang")
    }

    private fun findPlace(fetch: (String, String) -> String, endpoint: MapEndpoint, goal: Goal.Place, fix: NavFix): NavTarget {
        val request = PlaceSearch.request(goal.name, goal.region)
            ?: throw PlaceNotFoundException("Mit „${goal.name}“ kann ich keine Ortssuche machen.")
        val key = PlaceSearch.cacheKey(request)
        placeCache.get(key, monotonic())?.let { return it }
        pause(placePacer.reserve(monotonic()))
        val text = guarded { fetch("Ziel suchen", NavPlaces.placeUrl(endpoint, request, fix.point)) }
        if (text.length >= NavJson.TRANSPORT_LIMIT || !NavJson.depthWithin(text))
            throw RouteServiceException(RouteServiceException.Kind.UNREADABLE, "Antwort der Ortssuche nicht lesbar")
        val places = try { PlaceSearch.parse(text) } catch (error: OpenMapFormatException) {
            throw RouteServiceException(RouteServiceException.Kind.UNREADABLE, "Antwort der Ortssuche nicht lesbar")
        }
        val target = NavPlaces.pick(goal.name, places)
            ?: throw PlaceNotFoundException("„${goal.name}“ habe ich auf der Karte nicht gefunden. Sag es bitte genauer, zum Beispiel mit dem Ort dazu.")
        placeCache.put(key, target, monotonic())
        return target
    }

    private fun findNearest(fetch: (String, String) -> String, places: MapEndpoint, routes: MapEndpoint, kind: PoiKind,
                            fix: NavFix): NavTarget {
        var found = emptyList<NavTarget>()
        for (box in listOf(NavPlaces.NEAR_BOX_DEGREES, NavPlaces.WIDE_BOX_DEGREES)) {
            pause(placePacer.reserve(monotonic()))
            val text = guarded { fetch("${kind.spoken} suchen", NavPlaces.nearestUrl(places, kind, fix.point, box)) }
            found = NavPlaces.nearest(text, kind, fix.point)
            if (found.isNotEmpty()) break
        }
        if (found.isEmpty()) throw PlaceNotFoundException("Im Umkreis von etwa 30 Kilometern finde ich in den Kartendaten keinen Treffer für ${kind.spoken}.")
        val compared = found.take(NavPlaces.TIME_COMPARED)
        if (compared.size == 1) return compared.first()
        pause(routePacer.reserve(monotonic()))
        val times = runCatching {
            val text = guarded { fetch("Fahrzeiten vergleichen", ValhallaRoutes.matrixUrl(routes,
                ValhallaRoutes.matrixBody(fix.point, compared.map { it.point }))) }
            ValhallaRoutes.parseMatrix(text, compared.size)
        }.getOrNull()
        val best = times?.withIndex()?.filter { it.value != null }?.minByOrNull { it.value!! }?.index
        return compared[best ?: 0]
    }

    /**
     * An HTTP 400 of the route service means "no way found" (Valhalla error 442 and kin); it is named so. An answer
     * over the reader's byte limit (256 kB, [at.heinz.deviceai.lanes.ApprovedAreaReadRunner.MAX_BYTES]) is a route
     * too long for one answer: the shorter forms (no alternatives, no texts) are tried next.
     */
    private fun guarded(read: () -> String): String = try { read() } catch (error: IllegalArgumentException) {
        val message = error.message.orEmpty()
        when {
            message.contains("HTTP 400") -> throw RouteServiceException(RouteServiceException.Kind.NO_ROUTE, "Kein Weg gefunden")
            message.contains("response is too large") ->
                throw RouteServiceException(RouteServiceException.Kind.TOO_LONG, "Antwort zu groß")
            else -> throw error
        }
    }

    private fun failureText(error: Throwable): String {
        val message = error.message.orEmpty()
        return when {
            error is PlaceNotFoundException -> message
            error is RouteServiceException && error.kind == RouteServiceException.Kind.NO_ROUTE ->
                "Der Routendienst findet keinen mit dem Auto befahrbaren Weg zu diesem Ziel. Nenne eine Adresse an einer Straße."
            error is RouteServiceException && error.kind == RouteServiceException.Kind.TOO_LONG ->
                "Die Route ist zu lang für eine Abfrage beim öffentlichen Routendienst. Nenne ein Zwischenziel."
            error is RouteServiceException ->
                "Die Antwort des Routendienstes war nicht lesbar; ich habe nichts ergänzt. Versuch es gleich noch einmal."
            message.contains("HTTP 429") ->
                "Der Routendienst nimmt gerade keine weiteren Anfragen an. Versuch es in einer Minute noch einmal."
            error is CancellationException || message.contains("abgebrochen") -> "Die Routenberechnung wurde abgebrochen."
            message.contains("Ein anderer Auftrag") -> BUSY
            else -> {
                // The transport's own words are English and technical: they go to the work log, not into the reply.
                host.activity("NAVIGATION · Routendienst nicht erreichbar · " + WorldText.plain(message, 120))
                "Der Routendienst war nicht erreichbar. Versuch es gleich noch einmal."
            }
        }
    }

    companion object {
        /** The question for a route to drive: in the mode "Fragen" its yes also covers the live map of that drive. */
        const val GRANT_LABEL = "Route, Ziel und Live-Karte (FOSSGIS-Valhalla, Nominatim, OpenFreeMap; OpenStreetMap-Daten)"
        /** The distance alone, or a new route while the map of this drive is granted already: no map in the question. */
        const val ROUTE_GRANT_LABEL = "Route und Ziel (FOSSGIS-Valhalla und Nominatim, OpenStreetMap)"
        const val STAGE_KEY = "navigation"
        /** The app puts its own sentence right behind an explanation ("Gilt nur für diese Anfrage …"). */
        const val ROUTE_EXPLANATION = "Für die Route gehen dein genauer Standort und das Ziel an den öffentlichen " +
            "Routendienst FOSSGIS-Valhalla, der Zielname und ein gerundeter Bereich um deinen Standort (auf etwa einen " +
            "Kilometer) an die Ortssuche Nominatim, beide OpenStreetMap, kostenlos und ohne Konto. "
        const val WEB_EXPLANATION = ROUTE_EXPLANATION + "Die Freigabe gilt auch für die Live-Karte: Für die " +
            "Routenvorschau und während der Fahrt lädt sie Kartenkacheln und Schriften von OpenFreeMap; dieser Dienst " +
            "sieht dabei deine IP-Adresse und die geladenen Kartenausschnitte um deine Position und entlang der Route. " +
            "Die Kartenfreigabe endet mit der Fahrt. "
        const val WEB_REFUSED = "Ohne Internetfreigabe berechne ich keine Route."
        /**
         * What the yes to the question that names the live map holds for; dialog and chat show it in place of the
         * app's "Gilt nur für diese Anfrage …" (cognitive/WebConsentWording).
         */
        const val MAP_SCOPE = "Gilt für diese Route und die Live-Karte bis zum Ende dieser Fahrt oder bis du den " +
            "Internetmodus wechselst; jede Neuberechnung und jedes neue Ziel fragt wieder. Keine Gerätefreigabe, keine " +
            "automatischen Folgeaufträge."
        /**
         * In the mode "Fragen" only "Ja, mach" or the button grants; a plain "Ja" closes the question unanswered. Said
         * during the drive: short, and it names the map service and what it sees.
         */
        const val WEB_ASK_HINT = "Für Route und Live-Karte brauche ich deine Internetfreigabe; OpenFreeMap sieht dabei " +
            "deine IP-Adresse und die Kartenausschnitte. Tippe auf „Einmal erlauben“ oder sag „Ja, mach“."
        const val ROUTE_ASK_HINT = "Für die Route brauche ich einmal deine Internetfreigabe: Tippe auf „Einmal erlauben“ " +
            "oder sag „Ja, mach“."
        const val CAMERA_ON = "Kamera-Ansicht an: Die Pfeile über dem Kamerabild folgen der berechneten Route, es gibt " +
            "keine erkannte Fahrspur, und nichts wird gespeichert. Das Bild läuft nur auf der vollen Bühnenstufe, " +
            "sonst bleibt die Karte."
        const val CAMERA_OFF = "Kamera-Ansicht aus, die Karte ist zurück."
        const val CAMERA_NOT_ON = "Die Kamera-Ansicht ist nicht an; die Fahrt zeigt die Karte."
        const val CAMERA_ALREADY = "Die Kamera-Ansicht ist schon an."
        const val CAMERA_ARRIVED = "Du bist am Ziel; die Kamera-Ansicht gibt es nur während der Fahrt."
        const val CAMERA_ASK = "Für die Kamera-Ansicht brauche ich die Kamera-Freigabe von Android."
        const val CAMERA_WAITING = "Ich warte noch auf deine Antwort zur Kamera-Freigabe."
        const val CAMERA_WITHDRAWN = "Gut, die Kamera-Ansicht bleibt aus – auch wenn du die Frage von Android noch erlaubst."
        /** Android shows one permission question at a time; another one of the app is still open. */
        const val CAMERA_BUSY = "Android fragt gerade schon nach einer anderen Freigabe. Beantworte zuerst diese Frage, " +
            "dann sag noch einmal „Kamera an“."
        const val CAMERA_REFUSED = "Ohne Kamera-Freigabe bleibt die Karte. Du kannst die Kamera in den " +
            "Android-Einstellungen für Continuum erlauben."
        const val NO_INTERNET = "Für eine Route brauche ich das Internet, der Internetzugang ist aber ausgeschaltet. " +
            "Schalte ihn in den Einstellungen ein, dann berechne ich sie."
        const val PLACE_SEARCH_QUESTION = "Für die Zielsuche würde ich den öffentlichen Dienst Nominatim von " +
            "OpenStreetMap nutzen: kostenlos und ohne Konto, höchstens eine Anfrage pro Sekunde. Gesendet werden der " +
            "Zielname und ein gerundeter Bereich um deinen Standort (auf etwa einen Kilometer), damit nahe Treffer " +
            "zuerst kommen; die Regeln stehen unter operations.osmfoundation.org/policies/nominatim. Soll ich ihn dafür verwenden?"
        const val HOME_UNKNOWN = "Deine Heimadresse habe ich nicht gespeichert. Sag mir Ort oder Adresse, zum Beispiel: " +
            "Navigiere nach Musterstraße 1, Graz."
        const val NO_PERMISSION = "Ohne Freigabe für den genauen Standort kann ich dich nicht führen. Du kannst sie in " +
            "den Android-Einstellungen für Continuum erlauben."
        const val LOCATION_BUSY = "Android fragt gerade schon nach einer anderen Freigabe; nach deinem Standort habe ich " +
            "deshalb noch nicht gefragt. Beantworte zuerst diese Frage, dann sag den Navigationswunsch noch einmal."
        const val GPS_OFF = "Der Standort ist am Handy ausgeschaltet. Schalte ihn ein, dann geht es los."
        const val NO_GPS = "Dieses Gerät liefert keinen GPS-Standort; ohne ihn kann ich nicht führen."
        const val NO_FIX = "Noch kein GPS-Empfang nach 45 Sekunden. Versuch es mit freier Sicht zum Himmel noch einmal."
        const val BUSY = "Ich bin noch mit etwas anderem beschäftigt; sag den Navigationswunsch gleich noch einmal."
        const val REROUTE_NOT_NOW = "Gerade kann ich keine neue Route berechnen: Es läuft schon eine Berechnung, " +
            "das Internet ist aus oder ich bin beschäftigt."
        const val RECALCULATING = "Ich berechne die Route von hier aus neu."

        const val FIRST_FIX_ACCURACY = 100.0
        const val FRESH_FIX_MILLIS = 10_000L
        const val FIRST_FIX_TIMEOUT_MILLIS = 45_000L
        const val BUSY_RETRIES = 15
        const val BUSY_RETRY_MILLIS = 2_000L
        /** How often an open web question is looked at: gone without an answer once the app is idle again. */
        const val CONSENT_CHECK_MILLIS = 2_000L
        const val ARRIVED_CLOSE_MILLIS = 15_000L
        const val ALTERNATIVES_SHOWN_MILLIS = 60_000L
        const val ALIVE_FIXES = 30
        const val MOVING_MPS = 3.0
        const val SWITCH_NEAR_METERS = 50.0
        const val MAX_ALTERNATIVES = 3

        /** FOSSGIS: at most one request per second to the routing servers; Nominatim: the same. */
        private val routePacer = RequestPacer(1_100L)
        private val placePacer = RequestPacer(RequestPacer.NOMINATIM_INTERVAL_MILLIS)
    }
}
