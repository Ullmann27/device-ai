package at.heinz.deviceai.navigation

import android.content.Context
import android.content.Intent
import at.heinz.deviceai.cognitive.ApprovedWebResearchSession
import at.heinz.deviceai.cognitive.ApprovedWebToolGate
import at.heinz.deviceai.cognitive.InternetAccessMode
import at.heinz.deviceai.cognitive.InternetConsentPolicy
import at.heinz.deviceai.cognitive.NetworkTurnConstraint
import at.heinz.deviceai.cognitive.ResearchMode
import at.heinz.deviceai.cognitive.WebToolRequest
import at.heinz.deviceai.lanes.OwnerAreaHost
import at.heinz.deviceai.lanes.OwnerAreaLanes
import at.heinz.deviceai.lanes.PermissionAnswer
import at.heinz.deviceai.navigation.bild.MapAccess
import at.heinz.deviceai.navigation.bild.MapTileChannel
import at.heinz.deviceai.understanding.OwnerClarityDialogue
import at.heinz.deviceai.understanding.OwnerIntentLane
import at.heinz.deviceai.worldview.GeoPoint
import at.heinz.deviceai.worldview.MapEndpoint
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.net.URI
import java.net.URLDecoder
import java.util.TimeZone

/**
 * The navigation lane with a fake host: no Android, no network. Web reads answer from the invented test data
 * ([NavTestData]); the fake runs them like the app does – later, on "the work lane" – and checks the allowed hosts.
 */
class OwnerNavigationLaneTest {
    private class Timer(val at: Long, val order: Int, val action: () -> Unit)

    private class FakeHost : OwnerAreaHost {
        override val sessionId = "test"
        override val ownerTurn = 1L
        override val assistantName = "Continuum"
        override val context: Context get() = error("kein Android im Test")

        var now = 100_000L
        /** Counts the owner's switches of the internet mode, as InternetConsentPolicy.modeRevision does. */
        var modeRevision = 0L
        var mode = InternetAccessMode.ALWAYS_ON
            set(value) { if (value != field) modeRevision++; field = value }
        var refuseWeb = false
        var idle = true
        var grantPermissions = true
        val granted = HashSet<String>()
        val accepted = ArrayList<String>()
        val replies = ArrayList<String>()
        val said = ArrayList<String>()
        val activities = ArrayList<String>()
        val panels = ArrayList<Pair<Long, JSONObject?>>()
        val stages = ArrayList<Pair<String, JSONObject?>>()
        val permissionRequests = ArrayList<List<String>>()
        val fetched = ArrayList<Pair<String, String>>()
        val waited = ArrayList<Long>()
        var confirms = 0
        /** What each web question showed: the label of the request and the explanation above it. */
        val asked = ArrayList<Pair<String, String?>>()
        /** What each web question said its yes holds for (null: the app's own "Gilt nur für diese Anfrage …"). */
        val scopes = ArrayList<String?>()
        /** Another permission question of the app is open in Android (AgentActivity: pendingOwnerAreaPermission). */
        var otherQuestionOpen = false
        /** Android's permission dialog stays open until [answerPermission] (the owner has not tapped yet). */
        var holdPermission = false
        private var openQuestion: Pair<List<String>, (PermissionAnswer) -> Unit>? = null
        /** The stage's map channel, fed the way AgentActivity's OwnerAreaAdapter.panel() feeds it (null: not wired). */
        var tiles: MapTileChannel? = null
        /** Like the app's consent dialog in the mode "Fragen": the answer does not come at once. */
        var holdConsent = false
        private var heldConsent: ((ApprovedWebResearchSession?) -> Unit)? = null
        var answer: (String) -> String = ::respond
        var routeAnswer: (String) -> String = { NavTestData.routeJson() }
        var placeAnswer: String = NavTestData.NOMINATIM_TESTDORF
        private val timers = ArrayList<Timer>()
        private var order = 0

        fun respond(url: String): String {
            val decoded = URLDecoder.decode(url, "UTF-8")
            return when {
                url.startsWith("https://nominatim.openstreetmap.org/search?") ->
                    if (decoded.contains("q=Tankstelle")) NavTestData.NOMINATIM_FUEL else placeAnswer
                url.startsWith("https://valhalla1.openstreetmap.de/route?json=") -> routeAnswer(decoded)
                url.startsWith("https://valhalla1.openstreetmap.de/sources_to_targets?json=") -> NavTestData.matrixJson(500.0, 300.0)
                else -> error("unerwartete Adresse $url")
            }
        }

        private fun schedule(millis: Long, action: () -> Unit) { timers += Timer(now + millis, order++, action) }

        /** Lets [millis] pass: web reads and timers run in their order. */
        fun advance(millis: Long) {
            val end = now + millis
            while (true) {
                val next = timers.filter { it.at <= end }.minWithOrNull(compareBy<Timer>({ it.at }, { it.order })) ?: break
                timers.remove(next)
                now = maxOf(now, next.at)
                next.action()
            }
            now = end
        }

        val panel: JSONObject? get() = panels.lastOrNull()?.second
        fun routeReads() = fetched.count { it.first == "Route" }

        /**
         * The app closes an open consent without calling back: another sentence or a plain "Ja" (only "Ja, mach"
         * counts), the screen left, another web question. @return the callback that will never be called there.
         */
        fun dropConsent(): ((ApprovedWebResearchSession?) -> Unit)? = heldConsent.also { heldConsent = null }

        override fun nowMillis() = now
        override fun acceptOwnerTurn(request: String) { accepted += request }
        override fun reply(request: String, text: String) { replies += text }
        override fun say(text: String) { said += text }
        override fun activity(line: String) { activities += line }
        /** An open consent dialog keeps the app from being idle, as in the app. */
        override fun idle() = idle && heldConsent == null
        override fun later(action: () -> Unit) = action()
        override fun afterMillis(millis: Long, action: () -> Unit) = schedule(millis, action)
        override fun internetMode() = mode
        override fun internetModeRevision() = modeRevision

        override fun confirmWeb(call: WebToolRequest, explanation: String?, notGranted: String?,
                                completed: (ApprovedWebResearchSession?) -> Unit) =
            confirmWebScoped(call, explanation, null, notGranted, completed)

        override fun confirmWebScoped(call: WebToolRequest, explanation: String?, scope: String?, notGranted: String?,
                                      completed: (ApprovedWebResearchSession?) -> Unit) {
            confirms++
            asked += call.question to explanation
            scopes += scope
            if (refuseWeb || mode == InternetAccessMode.OFF) { completed(null); return }
            if (holdConsent) { heldConsent = completed; return }
            completed(grant(call))
        }

        fun grant(call: WebToolRequest = WebToolRequest.Search(OwnerNavigationLane.GRANT_LABEL)) =
            ApprovedWebToolGate(InternetConsentPolicy(InternetAccessMode.ALWAYS_ON)).authorizeAlwaysOn(call, ResearchMode.STANDARD)

        override fun <T> webRead(session: ApprovedWebResearchSession, request: String, label: String, allowedHosts: Set<String>,
                                 read: (fetch: (String, String) -> String) -> T, done: (Result<T>) -> Unit) {
            schedule(0) {
                done(runCatching {
                    read { what, url ->
                        val host = URI(url).host
                        check(host in allowedHosts) { "$host ist nicht freigegeben" }
                        fetched += what to url
                        answer(url)
                    }
                })
            }
        }

        override fun <T> runJob(request: String, label: String, work: () -> T, done: (Result<T>) -> Unit) =
            schedule(0) { done(runCatching(work)) }

        override fun stage(key: String, payload: JSONObject?) { stages += key to payload }
        override fun panel(display: JSONObject?) {
            panels += now to display
            // The same map-channel steps as AgentActivity's OwnerAreaAdapter.panel() (checked there by NavStageWiringTest).
            tiles?.let { channel ->
                val drive = display?.optString("kind") == "navigation"
                channel.navigation(drive && display?.optJSONObject("map") != null)
                if (drive && display?.optJSONObject("map") != null && display?.optBoolean("mapGrant", false) == true)
                    channel.grantForDrive(display.optLong("mapGrantRevision", -1L))
            }
        }
        override fun launch(intent: Intent) = false

        // As AgentActivity's OwnerAreaAdapter: requestPermissions is askPermissions without the reason.
        override fun requestPermissions(permissions: Array<String>, done: (Boolean) -> Unit) =
            askPermissions(permissions) { done(it == PermissionAnswer.GRANTED) }

        override fun askPermissions(permissions: Array<String>, done: (PermissionAnswer) -> Unit) {
            permissionRequests += permissions.toList()
            // Android shows one question at a time: while another one is open, this one is not asked at all.
            if (otherQuestionOpen || openQuestion != null) { done(PermissionAnswer.BUSY); return }
            if (holdPermission) { openQuestion = permissions.toList() to done; return }
            if (grantPermissions) granted += permissions
            done(if (grantPermissions) PermissionAnswer.GRANTED else PermissionAnswer.REFUSED)
        }

        /** The owner taps on Android's open permission dialog. */
        fun answerPermission(grant: Boolean) {
            val (permissions, done) = openQuestion ?: error("keine Freigabe-Frage offen")
            openQuestion = null
            if (grant) granted += permissions
            done(if (grant) PermissionAnswer.GRANTED else PermissionAnswer.REFUSED)
        }

        override fun hasPermission(permission: String) = permission in granted
    }

    private class FakePositions : NavPositionSource {
        var result = PositionStart.STARTED
        var starts = 0
        var stops = 0
        private var listener: ((NavFix) -> Unit)? = null
        override fun start(onFix: (NavFix) -> Unit): PositionStart {
            starts++
            if (result == PositionStart.STARTED) listener = onFix
            return result
        }
        override fun stop() { stops++; listener = null }
        val running: Boolean get() = listener != null
        fun push(fix: NavFix) { listener?.invoke(fix) }
    }

    private class FakeSettings : NavSettings {
        override var placeSearchAccepted = true
        override val routeEndpoint = MapEndpoint.of(ValhallaRoutes.PUBLIC_ENDPOINT)!!
        override val placeEndpoint = MapEndpoint.of(MapEndpoint.PUBLIC_NOMINATIM)!!
    }

    private class FakeVoice : NavBackgroundVoice {
        val said = ArrayList<String>()
        var releases = 0
        override fun say(text: String) { said += text }
        override fun release() { releases++ }
    }

    private val host = FakeHost()
    private val positions = FakePositions()
    private val settings = FakeSettings()
    private val voice = FakeVoice()
    private var front = true
    private val lane = OwnerNavigationLane(host, positions, settings, voice, foreground = { front },
        wallClock = { WALL }, zone = { TimeZone.getTimeZone("UTC") }, pause = { host.waited += it }, monotonic = { host.now })

    private val track = RouteTrack(NavTestData.route().shape)
    private val corner = track.cumulative[NavTestData.CORNER_INDEX]

    private fun fixAt(along: Double, northMeters: Double = 0.0, accuracy: Double = 5.0): NavFix {
        val p = track.pointAt(along)
        val point = GeoPoint(p.latitude + northMeters / RouteTrack.METRES_PER_DEGREE, p.longitude)
        return NavFix(point, accuracy, 13.9, track.bearingAt(along), host.now)
    }

    /** Asks for Testdorf, gives the first position and lets the route arrive. */
    private fun startDriving(request: String = "Navigiere nach Testdorf") {
        assertTrue(lane.handle(request))
        positions.push(fixAt(0.0))
        host.advance(0)
        assertTrue(lane.guiding)
    }

    private fun driveTo(along: Double, from: Double) {
        var at = from
        while (at < along) {
            at = minOf(along, at + 13.9)
            positions.push(fixAt(at))
            host.advance(1_000)
        }
    }

    @Test fun theWholeDriveFromTheWishToTheArrival() {
        settings.placeSearchAccepted = false
        assertTrue(lane.accepts("Navigiere nach Testdorf"))
        assertTrue(lane.handle("Navigiere nach Testdorf"))
        // The public place search needs the owner's informed decision first.
        assertEquals(OwnerNavigationLane.PLACE_SEARCH_QUESTION, host.replies.last())
        assertTrue(lane.awaitingAnswer())
        assertEquals(0, host.confirms)
        assertTrue(host.permissionRequests.isEmpty())

        assertTrue(lane.answer("Ja"))
        assertTrue(settings.placeSearchAccepted)
        assertEquals("Ich suche Testdorf und berechne die schnellste Route.", host.replies.last())
        assertEquals(listOf("android.permission.ACCESS_FINE_LOCATION", "android.permission.ACCESS_COARSE_LOCATION"),
            host.permissionRequests.single())
        assertEquals(1, positions.starts)
        assertEquals("eingabe", host.panel!!.getString("phase"))
        assertEquals("GPS wird gesucht", host.panel!!.getString("status"))
        assertEquals(0, host.confirms)

        positions.push(fixAt(0.0))
        host.advance(0)
        assertEquals(1, host.confirms)
        // Place, route, and the other profile as the alternative; the second route read waits for the pacing.
        assertEquals(listOf("Ziel suchen", "Route", "Route"), host.fetched.map { it.first })
        assertTrue(host.waited.any { it >= 1_000 })
        assertTrue(URLDecoder.decode(host.fetched[1].second, "UTF-8").contains("\"costing\":\"auto\""))
        assertTrue(lane.guiding)
        assertEquals("navigation" to "fahrt", host.stages.last().let { it.first to it.second!!.getString("phase") })
        assertTrue(host.said.toString(), host.said.contains("Bis Testdorf: 3,4 Kilometer, etwa 5 Minuten, Ankunft gegen 10:04 Uhr."))
        assertEquals("Richtung Osten auf Teststraße fahren.", host.said.last())
        assertNotNull(NavPositionBoard.current(host.now))

        driveTo(track.length, 0.0)
        assertTrue(host.said.contains("In 400 Metern links abbiegen auf Beispielweg. Benutze die linke Spur."))
        assertTrue(host.said.contains("Jetzt links abbiegen auf Beispielweg."))
        assertTrue(host.said.contains("In 150 Metern erreichst du dein Ziel."))
        assertEquals("Du hast dein Ziel erreicht.", host.said.last())
        assertTrue(voice.said.isEmpty())

        // The display: at most one per second, the map line starts at the position.
        val shown = host.panels.filter { it.second != null }
        shown.zipWithNext().forEach { (a, b) -> assertTrue("${a.first} → ${b.first}", b.first - a.first >= 1_000) }
        val turn = shown.map { it.second!! }.first { it.optString("maneuver") == "links" && it.getInt("distanceMeters") < 500 }
        assertEquals(2, turn.getJSONArray("lanes").length())
        val map = turn.getJSONObject("map")
        assertEquals(map.getJSONArray("position").toString(), map.getJSONArray("route").getJSONArray(0).toString())
        assertTrue(map.getJSONArray("route").length() <= NavPanel.MAX_ROUTE_POINTS)
        assertEquals("ziel", host.panel!!.getString("maneuver"))

        // Fifteen seconds after the arrival everything is put away.
        host.advance(15_000)
        assertFalse(lane.guiding)
        assertNull(host.panel)
        assertEquals("navigation" to null, host.stages.last())
        assertFalse(positions.running)
        assertEquals(1, voice.releases)
        assertNull(NavPositionBoard.current(host.now))
    }

    @Test fun withoutInternetNothingStarts() {
        host.mode = InternetAccessMode.OFF
        assertTrue(lane.handle("Navigiere nach Testdorf"))
        assertEquals(OwnerNavigationLane.NO_INTERNET, host.replies.single())
        assertTrue(host.permissionRequests.isEmpty())
        assertEquals(0, positions.starts)
        assertEquals(0, host.confirms)
        assertFalse(lane.awaitingAnswer())
    }

    @Test fun withoutLocationPermissionItSaysSo() {
        host.grantPermissions = false
        lane.handle("Navigiere nach Testdorf")
        assertEquals(OwnerNavigationLane.NO_PERMISSION, host.said.single())
        assertEquals(0, positions.starts)
        assertEquals(0, host.confirms)
    }

    @Test fun gpsSwitchedOffIsNamed() {
        positions.result = PositionStart.GPS_OFF
        lane.handle("Navigiere nach Testdorf")
        assertEquals(OwnerNavigationLane.GPS_OFF, host.said.single())
        assertEquals(0, host.confirms)
        assertFalse(lane.guiding)
    }

    @Test fun noUsablePositionWithin45Seconds() {
        lane.handle("Navigiere nach Testdorf")
        // A rough network position does not start a route.
        positions.push(fixAt(0.0, accuracy = 300.0))
        host.advance(44_000)
        assertEquals(0, host.confirms)
        host.advance(1_000)
        assertEquals(OwnerNavigationLane.NO_FIX, host.said.single())
        assertNull(host.panel)
        assertFalse(positions.running)
    }

    @Test fun whereToFirstThenTheDestination() {
        assertTrue(lane.handle("Navigation starten"))
        assertEquals("Wohin soll es gehen?", host.replies.last())
        assertTrue(lane.awaitingAnswer())
        assertEquals("eingabe", host.panel!!.getString("phase"))
        assertFalse(lane.answer("Wie spät ist es?"))
        assertTrue(lane.awaitingAnswer())
        assertTrue(lane.answer("Nach Testdorf"))
        assertFalse(lane.awaitingAnswer())
        assertEquals("Ich suche Testdorf und berechne die schnellste Route.", host.replies.last())
        positions.push(fixAt(0.0))
        host.advance(0)
        assertTrue(lane.guiding)
    }

    @Test fun anotherSentenceDropsTheQuestion() {
        lane.handle("Navigation starten")
        assertFalse(lane.answer("Ruf Anna an"))
        lane.reset()
        assertFalse(lane.awaitingAnswer())
        assertNull(host.panel)
    }

    @Test fun theNearestPetrolStationByDrivingTime() {
        assertTrue(lane.handle("Bring mich zur nächsten Tankstelle"))
        assertEquals("Ich berechne die schnellste Route zur nächsten Tankstelle.", host.replies.last())
        positions.push(fixAt(0.0))
        host.advance(0)
        assertEquals(listOf("Tankstelle suchen", "Fahrzeiten vergleichen", "Route", "Route"), host.fetched.map { it.first })
        assertTrue(URLDecoder.decode(host.fetched[0].second, "UTF-8").contains("bounded=1"))
        // The kiosk is not a petrol station; of the two, the one with the shorter driving time wins (not the closer).
        val summary = host.said.first { it.startsWith("Bis ") }
        assertTrue(summary, summary.startsWith("Bis Tankstelle Probetank Nord"))
    }

    @Test fun noWayForTheCarIsSaidPlainly() {
        host.routeAnswer = { throw IllegalArgumentException("Research request failed with HTTP 400.") }
        lane.handle("Navigiere nach Testdorf")
        positions.push(fixAt(0.0))
        host.advance(0)
        assertEquals("Der Routendienst findet keinen mit dem Auto befahrbaren Weg zu diesem Ziel. Nenne eine Adresse an einer Straße.",
            host.said.single())
        assertFalse(lane.guiding)
        assertNull(host.panel)
        assertFalse(positions.running)
    }

    @Test fun anUnknownPlaceIsNotGuessed() {
        host.placeAnswer = "[]"
        lane.handle("Navigiere nach Nirgendwohausen")
        positions.push(fixAt(0.0))
        host.advance(0)
        assertTrue(host.said.single(), host.said.single().startsWith("„Nirgendwohausen“ habe ich auf der Karte nicht gefunden."))
        assertEquals(0, host.routeReads())
        assertFalse(lane.guiding)
    }

    @Test fun aRefusedWebGrantReadsNothing() {
        host.refuseWeb = true
        lane.handle("Navigiere nach Testdorf")
        positions.push(fixAt(0.0))
        host.advance(0)
        assertEquals(1, host.confirms)
        assertTrue(host.fetched.isEmpty())
        assertFalse(lane.guiding)
        assertNull(host.panel)
        assertFalse(positions.running)
    }

    @Test fun aBusyWorkLaneIsWaitedForThenNamed() {
        host.idle = false
        lane.handle("Navigiere nach Testdorf")
        positions.push(fixAt(0.0))
        host.advance(OwnerNavigationLane.BUSY_RETRY_MILLIS * (OwnerNavigationLane.BUSY_RETRIES + 1))
        assertEquals(OwnerNavigationLane.BUSY, host.said.single())
        assertEquals(0, host.confirms)
    }

    @Test fun aWebQuestionClosedWithoutAnswerLetsTheLaneGo() {
        host.mode = InternetAccessMode.ASK
        host.holdConsent = true
        lane.handle("Navigiere nach Testdorf")
        positions.push(fixAt(0.0))
        host.advance(0)
        assertEquals(1, host.confirms)
        assertTrue(positions.running)
        // In the mode "Fragen" the owner hears how to grant by voice: a plain "Ja" would close the question.
        assertEquals(OwnerNavigationLane.WEB_ASK_HINT, host.said.single())
        // The owner says something else (or only "Ja"): the app closes the dialog and never answers.
        val late = host.dropConsent()!!
        host.advance(5_000)
        assertFalse(positions.running)
        assertNull(host.panel)
        // A late answer to the forgotten question reads nothing and is given back.
        val grant = host.grant()!!
        late(grant)
        host.advance(0)
        assertTrue(host.fetched.isEmpty())
        assertFalse(grant.isAuthorized())
        // The next wish is served at once, not with "I am already computing".
        host.holdConsent = false
        assertTrue(lane.handle("Navigiere nach Testdorf"))
        assertEquals("Ich suche Testdorf und berechne die schnellste Route.", host.replies.last())
        positions.push(fixAt(0.0))
        host.advance(0)
        assertTrue(lane.guiding)
    }

    @Test fun stoppingWhileTheWebQuestionIsOpenFreesTheLane() {
        host.holdConsent = true
        lane.handle("Navigiere nach Testdorf")
        positions.push(fixAt(0.0))
        host.advance(0)
        host.dropConsent()
        assertTrue(lane.handle("Navigation beenden"))
        assertEquals("Navigation beendet.", host.replies.last())
        host.holdConsent = false
        assertTrue(lane.handle("Navigiere nach Testdorf"))
        assertEquals("Ich suche Testdorf und berechne die schnellste Route.", host.replies.last())
    }

    @Test fun aRecalculationWhoseQuestionIsLostIsTriedAgain() {
        startDriving()
        driveTo(500.0, 0.0)
        host.holdConsent = true
        for (i in 1..5) {
            positions.push(fixAt(500.0 + i * 14, northMeters = 200.0))
            host.advance(1_000)
        }
        assertTrue(host.said.contains("Route wird neu berechnet."))
        val asked = host.confirms
        assertEquals("Route wird neu berechnet", host.panel!!.optString("status"))
        host.dropConsent()
        host.holdConsent = false
        for (i in 6..60) {
            positions.push(fixAt(500.0 + i * 14, northMeters = 200.0))
            host.advance(1_000)
        }
        assertTrue(host.confirms > asked)
        assertTrue(host.said.toString(), host.said.any { it.startsWith("Neue Route: ") })
    }

    @Test fun aTooLargeRouteAnswerFallsBackToTheShortForm() {
        // The app's reader refuses more than 256 kB; a long route with alternatives and texts can be bigger.
        host.routeAnswer = { body ->
            if (body.contains("\"directions_type\":\"maneuvers\"")) NavTestData.routeJson()
            else throw IllegalArgumentException("Research response is too large.")
        }
        startDriving()
        assertTrue(host.said.toString(), host.said.none { it.contains("large") })
    }

    @Test fun leavingTheRouteLeadsToANewOneButNotToAFlood() {
        startDriving()
        driveTo(500.0, 0.0)
        val before = host.routeReads()
        for (i in 1..5) {
            positions.push(fixAt(500.0 + i * 14, northMeters = 200.0))
            host.advance(1_000)
        }
        assertTrue(host.said.contains("Route wird neu berechnet."))
        assertEquals(before + 1, host.routeReads())
        assertTrue(host.said.last(), host.said.any { it.startsWith("Neue Route: 3,4 Kilometer, Ankunft gegen ") })
        // The new request starts where the car is.
        val body = URLDecoder.decode(host.fetched.last().second, "UTF-8")
        val start = JSONObject(body.substringAfter("json=")).getJSONArray("locations").getJSONObject(0)
        assertEquals(track.pointAt(570.0).latitude + 200.0 / RouteTrack.METRES_PER_DEGREE, start.getDouble("lat"), 1e-4)
        // Still off the (test) route: no second request within twenty seconds.
        for (i in 1..10) {
            positions.push(fixAt(570.0 + i * 14, northMeters = 200.0))
            host.advance(1_000)
        }
        assertEquals(before + 1, host.routeReads())
    }

    @Test fun aClosureAheadIsDrivenAround() {
        startDriving()
        driveTo(1_000.0, 0.0)
        val before = host.routeReads()
        lane.trafficReport(TrafficReport("ASFINAG", "Sperre Beispielweg", listOf(track.pointAt(corner + 300)), null, closed = true))
        assertTrue(host.said.last(), host.said.last().startsWith("ASFINAG: Sperre "))
        host.advance(1_000)
        assertEquals(before + 1, host.routeReads())
        val body = URLDecoder.decode(host.fetched.last().second, "UTF-8")
        val excluded = JSONObject(body.substringAfter("json=")).getJSONArray("exclude_locations")
        assertEquals(1, excluded.length())
        assertEquals(track.pointAt(corner + 300).latitude, excluded.getJSONObject(0).getDouble("lat"), 1e-4)
        assertTrue(host.said.any { it.startsWith("Neue Route: ") })
        host.advance(1_000)
        val traffic = host.panel!!.getJSONObject("traffic")
        assertEquals("ASFINAG", traffic.getString("source"))
        assertEquals("Teststraße", traffic.getString("reroute"))
    }

    @Test fun trafficOffTheRouteIsIgnored() {
        startDriving()
        val said = host.said.size
        val reads = host.routeReads()
        lane.trafficReport(TrafficReport("ASFINAG", "Stau", listOf(GeoPoint(47.2, 15.6)), 900, closed = false))
        host.advance(1_000)
        assertEquals(said, host.said.size)
        assertEquals(reads, host.routeReads())
        assertTrue(host.activities.last().contains("IGNORE"))
    }

    @Test fun theTrafficQuestionGetsTheHonestAnswer() {
        assertTrue(lane.handle("Gibt es Staus auf meiner Strecke?"))
        assertEquals(TrafficSources.NOT_CONNECTED, host.replies.single())
        assertTrue(host.fetched.isEmpty())
        assertTrue(lane.handle("Ö3 Verkehrsmeldungen"))
        assertTrue(host.replies.last().contains("keine offene Schnittstelle"))
    }

    @Test fun theOtherProfileIsOfferedAndTaken() {
        host.routeAnswer = { body -> if (body.contains("\"shortest\":true")) NavTestData.routeJson(seconds = 400.0) else NavTestData.routeJson() }
        startDriving()
        assertTrue(host.said.any { it.endsWith("Uhr. Die kürzeste Strecke wäre 3,4 Kilometer und 2 Minuten langsamer.") })
        host.advance(1_000)
        val alternative = host.panel!!.getJSONObject("map").getJSONArray("alternatives").getJSONObject(0)
        assertEquals("kürzeste Strecke", alternative.getString("label"))
        assertEquals(2, alternative.getInt("deltaMinutes"))

        val reads = host.fetched.size
        assertTrue(lane.handle("Gibt es eine andere Route?"))
        assertEquals("Kürzeste Strecke: 3,4 Kilometer, 2 Minuten langsamer. Soll ich sie nehmen?", host.replies.last())
        assertTrue(lane.awaitingAnswer())
        assertTrue(lane.answer("Ja"))
        assertEquals("Ich nehme die kürzeste Strecke.", host.replies.last())
        // Same road under the car: switched without a new request; the route left behind is now the alternative.
        assertEquals(reads, host.fetched.size)
        host.advance(1_000)
        val previous = host.panel!!.getJSONObject("map").getJSONArray("alternatives").getJSONObject(0)
        assertEquals("schnellste Route", previous.getString("label"))
        assertEquals(-2, previous.getInt("deltaMinutes"))
        assertTrue(lane.handle("Wie lange noch?"))
        assertTrue(host.replies.last(), host.replies.last().startsWith("Noch 3,4 Kilometer, etwa "))
    }

    @Test fun aPreviewFirstAndThenTheGuidanceOnYes() {
        assertTrue(lane.handle("Wie komme ich nach Testdorf?"))
        positions.push(fixAt(0.0))
        host.advance(1_000)
        assertFalse(lane.guiding)
        assertTrue(host.said.last(), host.said.last().endsWith("Uhr. Soll ich dich hinführen?"))
        assertEquals("eingabe", host.panel!!.getString("phase"))
        assertTrue(host.panel!!.getJSONObject("map").getJSONArray("route").length() >= 2)
        assertTrue(lane.awaitingAnswer())
        assertTrue(lane.answer("Ja"))
        assertEquals("Los geht's nach Testdorf.", host.replies.last())
        assertTrue(lane.guiding)
        assertEquals(1, host.said.count { it.startsWith("Bis Testdorf") })
    }

    @Test fun howFarOnlyCountsAndPutsEverythingAway() {
        assertTrue(lane.handle("Wie weit ist es nach Testdorf?"))
        assertEquals("Ich rechne die Strecke nach Testdorf aus.", host.replies.last())
        positions.push(fixAt(0.0))
        host.advance(0)
        assertEquals(listOf("Ziel suchen", "Route"), host.fetched.map { it.first })
        assertEquals("Bis Testdorf: 3,4 Kilometer, etwa 5 Minuten mit dem Auto, ohne aktuelle Verkehrslage.", host.said.single())
        assertFalse(lane.guiding)
        assertNull(host.panel)
        assertFalse(positions.running)
    }

    @Test fun theDestinationIsSearchedOnlyOnceInSixHours() {
        startDriving()
        assertTrue(lane.handle("Navigation beenden"))
        startDriving()
        assertEquals(1, host.fetched.count { it.first == "Ziel suchen" })
    }

    @Test fun withAnotherAppInFrontTheDriveVoiceSpeaks() {
        front = false
        startDriving()
        assertTrue(voice.said.any { it.startsWith("Bis Testdorf") })
        assertTrue(host.said.none { it.startsWith("Bis Testdorf") })
        lane.handle("Navigation beenden")
        assertEquals(1, voice.releases)
    }

    @Test fun stopPutsEverythingAway() {
        startDriving()
        assertTrue(lane.handle("Wiederhole die Ansage"))
        assertEquals("Richtung Osten auf Teststraße fahren.", host.replies.last())
        assertTrue(lane.handle("Navigation beenden"))
        assertEquals("Navigation beendet.", host.replies.last())
        assertFalse(lane.guiding)
        assertNull(host.panel)
        assertEquals("navigation" to null, host.stages.last())
        assertFalse(positions.running)
        // Positions after the end change nothing.
        positions.push(fixAt(100.0))
        assertNull(host.panel)
        assertTrue(lane.handle("Navi aus"))
        assertEquals("Es läuft keine Navigation.", host.replies.last())
    }

    @Test fun theLaneWinsItsSentencesAndLeavesTheOthers() {
        val lanes = OwnerAreaLanes(listOf(lane))
        assertEquals(OwnerIntentLane.NAVIGATION, lanes.winner("Navigiere nach Graz"))
        assertEquals(OwnerIntentLane.NAVIGATION, lanes.winner("Continuum, bring mich zur nächsten Tankstelle"))
        assertNull(lanes.winner("Wo ist Graz?"))
        assertNull(lanes.winner("Ruf Anna an"))
        assertNull(lanes.winner("Wie lange noch?"))
        assertNull(lanes.winner("Kamera an"))
    }

    @Test fun theLaneIsRegisteredOnceAndItsGrantIsAllowed() {
        val registry = listOf(File(REGISTRY), File("app", REGISTRY)).first { it.isFile }.readText()
        assertEquals(1, Regex("""OwnerNavigationLane\(host\)""").findAll(registry).count())
        assertFalse(NetworkTurnConstraint.forbidsExternalResearch(OwnerNavigationLane.GRANT_LABEL))
    }

    // ---- the camera view by voice (only during a drive) -----------------------------------------------------------

    @Test fun theCameraViewByVoiceWithThePermissionAlreadyGiven() {
        host.granted += CAMERA
        startDriving()
        host.advance(1_000)
        assertFalse(host.panel!!.optBoolean("camera"))
        assertTrue(lane.accepts("Kamera an"))
        assertTrue(lane.handle("Kamera an"))
        assertTrue(host.replies.last(), host.replies.last().startsWith("Kamera-Ansicht an"))
        // Honest about what it is: arrows after the route, no recognised lane, nothing kept, only on the full stage.
        assertTrue(host.replies.last().contains("keine erkannte Fahrspur"))
        assertTrue(host.replies.last().contains("nichts wird gespeichert"))
        assertTrue(host.replies.last().contains("vollen Bühnenstufe"))
        assertTrue(host.permissionRequests.none { CAMERA in it })
        host.advance(1_000)
        assertTrue(host.panel!!.getBoolean("camera"))
        assertEquals("fahrt", host.panel!!.getString("phase"))
        // The map stays in the display: the page falls back to it when the picture rests or is taken away.
        assertTrue(host.panel!!.has("map"))
        driveTo(300.0, 0.0)
        assertTrue(host.panel!!.getBoolean("camera"))

        assertTrue(lane.handle("Zurück zur Karte"))
        assertTrue(host.replies.last(), host.replies.last().startsWith("Kamera-Ansicht aus"))
        host.advance(1_000)
        assertFalse(host.panel!!.getBoolean("camera"))
        assertTrue(lane.handle("Kamera aus"))
        assertTrue(host.replies.last(), host.replies.last().startsWith("Die Kamera-Ansicht ist nicht an"))
        assertTrue(lane.handle("Kamera statt Karte"))
        host.advance(1_000)
        assertTrue(host.panel!!.getBoolean("camera"))
        assertTrue(lane.handle("Karte statt Kamera"))
        host.advance(1_000)
        assertFalse(host.panel!!.getBoolean("camera"))
    }

    @Test fun theCameraViewAsksAndroidForTheCameraFirst() {
        startDriving()
        assertTrue(lane.handle("Kameraansicht einschalten"))
        assertEquals(listOf(CAMERA), host.permissionRequests.last())
        assertTrue(host.replies.last(), host.replies.last().contains("Kamera-Freigabe"))
        // The owner allowed it: only now the view switches on, and the lane says so.
        assertTrue(host.said.last(), host.said.last().startsWith("Kamera-Ansicht an"))
        host.advance(1_000)
        assertTrue(host.panel!!.getBoolean("camera"))
        // Asked once: the next wish needs no new question.
        val asked = host.permissionRequests.size
        assertTrue(lane.handle("Kamera aus"))
        assertTrue(lane.handle("Zeig die Straße mit der Kamera"))
        assertEquals(asked, host.permissionRequests.size)
        host.advance(1_000)
        assertTrue(host.panel!!.getBoolean("camera"))
    }

    @Test fun aRefusedCameraKeepsTheMap() {
        startDriving()
        host.grantPermissions = false
        assertTrue(lane.handle("Kamera an"))
        assertEquals(listOf(CAMERA), host.permissionRequests.last())
        assertTrue(host.said.last(), host.said.last().startsWith("Ohne Kamera-Freigabe bleibt die Karte"))
        host.advance(1_000)
        assertFalse(host.panel!!.optBoolean("camera"))
        assertTrue(host.panel!!.has("map"))
        assertTrue(lane.guiding)
    }

    @Test fun withoutADriveTheCameraIsNotNavigations() {
        for (text in listOf("Kamera an", "Kamera-Ansicht", "Kamera statt Karte", "Zurück zur Karte", "Kamera aus")) {
            assertFalse(text, lane.accepts(text))
            assertFalse(text, lane.handle(text))
        }
        // The route before the drive is no drive either.
        assertTrue(lane.handle("Wie komme ich nach Testdorf?"))
        positions.push(fixAt(0.0))
        host.advance(1_000)
        assertFalse(lane.guiding)
        assertFalse(lane.accepts("Kamera an"))
        assertTrue(host.permissionRequests.none { CAMERA in it })
        assertTrue(host.replies.none { it.contains("Kamera") })
        assertFalse(host.panel!!.optBoolean("camera"))
        // Other areas' camera sentences stay theirs during a drive.
        lane.answer("Ja")
        assertTrue(lane.guiding)
        for (text in listOf("Zeig mir die Kamera am Stephansplatz", "Öffne die Kamera", "Mach ein Foto",
            "Hat das Auto eine Kamera?", "Kamera nicht an", "Zeig mir eine öffentliche Webcam")) {
            assertFalse(text, lane.accepts(text))
        }
    }

    @Test fun theCameraWishEndsWithTheDrive() {
        host.granted += CAMERA
        startDriving()
        assertTrue(lane.handle("Kamera an"))
        host.advance(1_000)
        assertTrue(host.panel!!.getBoolean("camera"))
        assertTrue(lane.handle("Navigation beenden"))
        assertNull(host.panel)
        // A new drive starts with the map.
        startDriving()
        host.advance(1_000)
        assertFalse(host.panel!!.optBoolean("camera"))
        assertTrue(lane.handle("Kamera an"))
        host.advance(1_000)
        assertTrue(host.panel!!.getBoolean("camera"))
        // The destination reached: the camera gives way, a late wish gets the honest answer.
        driveTo(track.length, 0.0)
        assertEquals("ziel", host.panel!!.getString("maneuver"))
        assertFalse(host.panel!!.optBoolean("camera"))
        assertTrue(lane.handle("Kamera an"))
        assertTrue(host.replies.last(), host.replies.last().contains("am Ziel"))
        host.advance(15_000)
        assertNull(host.panel)
        assertFalse(lane.accepts("Kamera an"))
    }

    @Test fun aRunningDriveKeepsTheCameraOrderFromTheQuestionBack() {
        // AgentActivity.serveOwnerClarity reads an answer to the question back of "verstehen" only when no area lane
        // takes the sentence (ownerAreaLanes.winner). "Kamera an" would answer "Wie funktioniert ein Handy?" (the camera
        // is a part of a phone) – during a drive it is the navigation's order.
        val lanes = OwnerAreaLanes(listOf(lane))
        val clarity = OwnerClarityDialogue()
        assertTrue(clarity.beforeModel("Wie funktioniert ein Handy?", "chat", 1L, mayAsk = true) is OwnerClarityDialogue.Step.Ask)
        assertNotNull(clarity.answer("Kamera an", "chat", 1L, otherLaneTakes = { lanes.winner(it) != null }))
        startDriving()
        assertTrue(clarity.beforeModel("Wie funktioniert ein Handy?", "chat", 2L, mayAsk = true) is OwnerClarityDialogue.Step.Ask)
        assertNull(clarity.answer("Kamera an", "chat", 2L, otherLaneTakes = { lanes.winner(it) != null }))
        assertEquals(OwnerIntentLane.NAVIGATION, lanes.winner("Kamera an"))
    }

    @Test fun theDrivesOwnOrdersAreNoAnswerToWhereTo() {
        // "Navigation" during a drive asks "Wohin soll es stattdessen gehen?". "Kamera an" right after it is the camera
        // order of this drive – not a new destination called "Kamera an" (no place search, no new route). As in
        // AgentActivity: first the open question (serve), then the switch (handle).
        host.granted += CAMERA
        val lanes = OwnerAreaLanes(listOf(lane))
        fun owner(text: String) = lanes.serve(text) || lanes.handle(text)
        startDriving()
        host.advance(1_000)
        val reads = host.fetched.size
        assertTrue(owner("Navigation"))
        assertTrue(host.replies.last(), host.replies.last().contains("Wohin soll es stattdessen gehen?"))
        assertTrue(owner("Kamera an"))
        assertTrue(host.replies.last(), host.replies.last().startsWith("Kamera-Ansicht an"))
        assertFalse(lane.awaitingAnswer())
        host.advance(1_000)
        assertEquals(host.fetched.toString(), reads, host.fetched.size)
        assertTrue(host.panel!!.getBoolean("camera"))
        assertTrue(owner("Starte die Navigation"))
        assertTrue(owner("Zurück zur Karte"))
        assertTrue(host.replies.last(), host.replies.last().startsWith("Kamera-Ansicht aus"))
        host.advance(1_000)
        assertEquals(host.fetched.toString(), reads, host.fetched.size)
        assertFalse(host.panel!!.getBoolean("camera"))
        // The same for the drive's other orders.
        assertTrue(owner("Navigation"))
        assertTrue(owner("Wiederhole die Ansage"))
        assertFalse(host.replies.last(), host.replies.last().startsWith("Ich suche"))
        assertEquals(host.fetched.toString(), reads, host.fetched.size)
        // A destination still is one.
        assertTrue(owner("Navigation"))
        assertTrue(owner("Nach Testdorf"))
        positions.push(fixAt(14.0))
        host.advance(1_000)
        assertTrue(host.fetched.size > reads)
        assertTrue(lane.guiding)
    }

    // ---- the live map with the internet on "Fragen" ---------------------------------------------------------------

    @Test fun theGrantNamesTheLiveMapAndItsService() {
        for (text in listOf(OwnerNavigationLane.GRANT_LABEL, OwnerNavigationLane.WEB_EXPLANATION))
            assertTrue(text, text.contains("OpenFreeMap"))
        val explanation = OwnerNavigationLane.WEB_EXPLANATION
        assertTrue(explanation.contains("IP-Adresse"))
        assertTrue(explanation.contains("Kartenausschnitt"))
        assertTrue(explanation.contains("endet mit der Fahrt"))
        // The app puts its own sentence right behind the explanation ("Gilt nur für diese Anfrage …").
        assertTrue(explanation.endsWith(". "))
        assertTrue(OwnerNavigationLane.WEB_ASK_HINT.contains("Live-Karte"))
    }

    @Test fun inTheModeAskTheRouteGrantAlsoCoversTheLiveMapOfThisDriveOnly() {
        host.mode = InternetAccessMode.ASK
        val tiles = MapTileChannel(mode = { host.mode }, fetch = { null }, now = { host.now }, modeRevision = host::internetModeRevision)
        host.tiles = tiles
        // The route before the drive: the question names the live map, and its yes covers the preview's map.
        assertTrue(lane.handle("Wie komme ich nach Testdorf?"))
        positions.push(fixAt(0.0))
        host.advance(1_000)
        val (label, explanation) = host.asked.single()
        assertTrue(label, label.contains("Live-Karte") && label.contains("OpenFreeMap"))
        assertTrue(explanation.orEmpty(), explanation.orEmpty().contains("OpenFreeMap"))
        assertEquals("eingabe", host.panel!!.getString("phase"))
        assertTrue(host.panel!!.getBoolean("mapGrant"))
        assertEquals(MapAccess.ON, tiles.access())
        // "Ja": the drive keeps the grant.
        assertTrue(lane.answer("Ja"))
        host.advance(1_000)
        assertEquals("fahrt", host.panel!!.getString("phase"))
        assertTrue(host.panel!!.getBoolean("mapGrant"))
        assertEquals(MapAccess.ON, tiles.access())
        driveTo(300.0, 0.0)
        assertTrue(host.panel!!.getBoolean("mapGrant"))
        // The end of the drive ends the map grant.
        assertTrue(lane.handle("Navigation beenden"))
        assertEquals(MapAccess.IDLE, tiles.access())

        // A new drive without a new grant gets no map: in "Immer" nothing is asked and no grant is marked …
        host.mode = InternetAccessMode.ALWAYS_ON
        startDriving()
        host.advance(1_000)
        assertFalse(host.panel!!.has("mapGrant"))
        assertEquals(MapAccess.ON, tiles.access())
        // … and switched to "Fragen" during that drive, the grant of the drive before does not come back.
        host.mode = InternetAccessMode.ASK
        assertEquals(MapAccess.ASK, tiles.access())
        assertTrue(lane.handle("Navigation beenden"))

        // In "Fragen" each drive asks anew; refused, there is no route and no map.
        host.refuseWeb = true
        val asked = host.asked.size
        assertTrue(lane.handle("Navigiere nach Testdorf"))
        positions.push(fixAt(0.0))
        host.advance(1_000)
        assertEquals(asked + 1, host.asked.size)
        assertFalse(lane.guiding)
        assertNull(host.panel)
        assertEquals(MapAccess.IDLE, tiles.access())
        // Granted, the new drive has its own grant.
        host.refuseWeb = false
        startDriving()
        host.advance(1_000)
        assertTrue(host.panel!!.getBoolean("mapGrant"))
        assertEquals(MapAccess.ON, tiles.access())
    }

    @Test fun theDistanceAloneAsksForNoMap() {
        host.mode = InternetAccessMode.ASK
        val tiles = MapTileChannel(mode = { host.mode }, fetch = { null }, now = { host.now }, modeRevision = host::internetModeRevision)
        host.tiles = tiles
        assertTrue(lane.handle("Wie weit ist es nach Testdorf?"))
        positions.push(fixAt(0.0))
        host.advance(1_000)
        val (label, explanation) = host.asked.single()
        assertFalse(label, label.contains("OpenFreeMap"))
        assertFalse(explanation.orEmpty(), explanation.orEmpty().contains("OpenFreeMap"))
        assertTrue(explanation.orEmpty().contains("Bereich um deinen Standort"))
        assertNull(host.panel)
        assertEquals(MapAccess.IDLE, tiles.access())
    }

    @Test fun inTheModeAlwaysNothingChanges() {
        val tiles = MapTileChannel(mode = { host.mode }, fetch = { null }, now = { host.now }, modeRevision = host::internetModeRevision)
        host.tiles = tiles
        startDriving()
        host.advance(1_000)
        assertTrue(host.said.none { it == OwnerNavigationLane.WEB_ASK_HINT })
        assertFalse(host.panel!!.has("mapGrant"))
        assertEquals(MapAccess.ON, tiles.access())
    }

    @Test fun inTheModeAskARecalculationAsksForTheRouteAloneAndKeepsMapAndCamera() {
        host.mode = InternetAccessMode.ASK
        val tiles = MapTileChannel(mode = { host.mode }, fetch = { null }, now = { host.now }, modeRevision = host::internetModeRevision)
        host.tiles = tiles
        startDriving()
        assertTrue(lane.handle("Kamera an"))
        driveTo(500.0, 0.0)
        val asked = host.asked.size
        for (i in 1..5) {
            positions.push(fixAt(500.0 + i * 14, northMeters = 200.0))
            host.advance(1_000)
        }
        assertTrue(host.said.toString(), host.said.any { it.startsWith("Neue Route: ") })
        // The live map of this drive is granted already: the new question is about the route alone …
        val (label, explanation) = host.asked.drop(asked).single()
        assertEquals(OwnerNavigationLane.ROUTE_GRANT_LABEL, label)
        assertEquals(OwnerNavigationLane.ROUTE_EXPLANATION, explanation)
        assertTrue(host.said.contains(OwnerNavigationLane.ROUTE_ASK_HINT))
        // … and the drive keeps its map and its camera view.
        host.advance(1_000)
        assertTrue(host.panel!!.getBoolean("mapGrant"))
        assertTrue(host.panel!!.getBoolean("camera"))
        assertEquals(MapAccess.ON, tiles.access())
    }

    @Test fun aNewDestinationDuringTheDriveKeepsCameraAndMap() {
        host.mode = InternetAccessMode.ASK
        val tiles = MapTileChannel(mode = { host.mode }, fetch = { null }, now = { host.now }, modeRevision = host::internetModeRevision)
        host.tiles = tiles
        startDriving()
        assertTrue(lane.handle("Kamera an"))
        host.advance(1_000)
        assertTrue(host.panel!!.getBoolean("camera"))
        assertTrue(lane.handle("Navigiere nach Testdorf"))
        positions.push(fixAt(14.0))
        host.advance(1_000)
        assertTrue(lane.guiding)
        assertEquals("fahrt", host.panel!!.getString("phase"))
        assertTrue(host.panel!!.getBoolean("camera"))
        assertTrue(host.panel!!.getBoolean("mapGrant"))
        assertEquals(MapAccess.ON, tiles.access())
    }

    // ---- cross-check of 18.12.2026 --------------------------------------------------------------------------------

    @Test fun aViewWordIsNeverSearchedAsAPlace() {
        // Without a drive "Navigiere zur Kameraansicht" or "Bring mich zur Karte" is no destination for the place search.
        for (text in listOf("Navigiere zur Kameraansicht", "Navigiere zur Kamera-Ansicht", "Bring mich zur Karte",
            "Navigiere zur Karte")) {
            assertFalse(text, lane.accepts(text))
            assertFalse(text, lane.handle(text))
        }
        assertEquals(0, host.confirms)
        assertTrue(host.fetched.isEmpty())
        // During a drive they switch the view, and nothing is searched either.
        host.granted += CAMERA
        startDriving()
        host.advance(1_000)
        val reads = host.fetched.size
        assertTrue(lane.handle("Navigiere zur Kamera-Ansicht"))
        assertTrue(host.replies.last(), host.replies.last().startsWith("Kamera-Ansicht an"))
        host.advance(1_000)
        assertTrue(host.panel!!.getBoolean("camera"))
        assertTrue(lane.handle("Bring mich zur Karte"))
        assertTrue(host.replies.last(), host.replies.last().startsWith("Kamera-Ansicht aus"))
        assertTrue(lane.handle("Navigiere zur Karte"))
        assertTrue(host.replies.last(), host.replies.last().startsWith("Die Kamera-Ansicht ist nicht an"))
        host.advance(1_000)
        assertFalse(host.panel!!.getBoolean("camera"))
        assertEquals(host.fetched.toString(), reads, host.fetched.size)
    }

    @Test fun aSwitchOfTheInternetModeTakesTheDrivesMapGrantBack() {
        host.mode = InternetAccessMode.ASK
        val tiles = MapTileChannel(mode = { host.mode }, fetch = { null }, now = { host.now }, modeRevision = host::internetModeRevision)
        host.tiles = tiles
        startDriving()
        host.advance(1_000)
        assertEquals(MapAccess.ON, tiles.access())
        val asked = host.asked.size
        // "Fragen" → "Aus": off at once …
        host.mode = InternetAccessMode.OFF
        assertEquals(MapAccess.INTERNET_OFF, tiles.access())
        // … and back on "Fragen" the yes of before does not come back, although the drive goes on showing itself.
        host.mode = InternetAccessMode.ASK
        driveTo(100.0, 0.0)
        assertEquals(MapAccess.ASK, tiles.access())
        assertFalse(host.panel.toString(), host.panel!!.has("mapGrant"))
        assertEquals("nothing is asked by itself", asked, host.asked.size)
        // Only a new yes brings the map back: the sentence the page names asks for route and live map again.
        assertTrue(lane.handle("Route neu berechnen"))
        assertTrue(host.replies.last(), host.replies.last().startsWith("Ich berechne die Route"))
        host.advance(1_000)
        assertEquals(OwnerNavigationLane.GRANT_LABEL, host.asked.drop(asked).single().first)
        driveTo(150.0, 100.0)
        assertTrue(host.panel!!.getBoolean("mapGrant"))
        assertEquals(MapAccess.ON, tiles.access())
        // The same over "Immer": "Fragen" → "Immer" → "Fragen" ends this yes too.
        host.mode = InternetAccessMode.ALWAYS_ON
        assertEquals(MapAccess.ON, tiles.access())
        host.mode = InternetAccessMode.ASK
        driveTo(200.0, 150.0)
        assertEquals(MapAccess.ASK, tiles.access())
        assertFalse(host.panel!!.has("mapGrant"))
    }

    @Test fun aDriveStartedOnAlwaysAsksForTheMapAfterTheSwitchToAsk() {
        val tiles = MapTileChannel(mode = { host.mode }, fetch = { null }, now = { host.now }, modeRevision = host::internetModeRevision)
        host.tiles = tiles
        startDriving()
        host.advance(1_000)
        host.mode = InternetAccessMode.ASK
        driveTo(100.0, 0.0)
        assertEquals(MapAccess.ASK, tiles.access())
        val asked = host.asked.size
        assertTrue(lane.handle("Route neu berechnen"))
        host.advance(1_000)
        val (label, explanation) = host.asked.drop(asked).single()
        assertEquals(OwnerNavigationLane.GRANT_LABEL, label)
        assertTrue(explanation.orEmpty(), explanation.orEmpty().contains("OpenFreeMap"))
        driveTo(150.0, 100.0)
        assertEquals(MapAccess.ON, tiles.access())
    }

    @Test fun theQuestionForRouteAndLiveMapSaysHowLongItsYesHolds() {
        host.mode = InternetAccessMode.ASK
        startDriving()
        // Its yes covers this route and the live map until the drive ends or the mode is switched – not "this request".
        val scope = host.scopes.single()
        assertNotNull("the map question says how long its yes holds", scope)
        assertTrue(scope!!, scope.contains("Route") && scope.contains("Live-Karte") && scope.contains("Ende dieser Fahrt"))
        assertTrue(scope, scope.contains("Internetmodus") && scope.contains("Neuberechnung"))
        assertFalse(scope, scope.contains("nur für diese Anfrage"))
        // The spoken hint names the map service and what it sees, short enough to be said during a drive.
        val hint = host.said.first { it.startsWith("Für Route und Live-Karte") }
        assertTrue(hint, hint.contains("OpenFreeMap") && hint.contains("IP-Adresse") && hint.contains("„Ja, mach“"))
        assertTrue("${hint.length} Zeichen", hint.length <= 190)
        // A recalculation with the map granted asks for the route alone: one request, the app's own sentence.
        driveTo(500.0, 0.0)
        for (i in 1..5) {
            positions.push(fixAt(500.0 + i * 14, northMeters = 200.0))
            host.advance(1_000)
        }
        assertEquals(OwnerNavigationLane.ROUTE_GRANT_LABEL, host.asked.last().first)
        assertNull(host.scopes.last())
    }

    @Test fun theDistanceAloneKeepsTheOneRequestSentence() {
        host.mode = InternetAccessMode.ASK
        assertTrue(lane.handle("Wie weit ist es nach Testdorf?"))
        positions.push(fixAt(0.0))
        host.advance(1_000)
        assertNull(host.scopes.single())
    }

    @Test fun aCameraQuestionWhileAndroidAsksAnotherOneIsNoRefusal() {
        startDriving()
        host.otherQuestionOpen = true
        assertTrue(lane.handle("Kamera an"))
        val answers = host.replies.takeLast(1) + host.said
        assertTrue(answers.toString(), answers.any { it.contains("Android fragt gerade schon nach einer anderen Freigabe") })
        assertTrue(answers.toString(), answers.none { it.startsWith("Ohne Kamera-Freigabe") })
        host.advance(1_000)
        assertFalse(host.panel!!.optBoolean("camera"))
        // The other question answered: the next wish asks Android itself.
        host.otherQuestionOpen = false
        assertTrue(lane.handle("Kamera an"))
        assertEquals(listOf(CAMERA), host.permissionRequests.last())
        assertTrue(host.said.last(), host.said.last().startsWith("Kamera-Ansicht an"))
    }

    @Test fun theCameraQuestionOfAnEndedDriveIsNoRefusalForTheNextOne() {
        startDriving()
        host.holdPermission = true
        assertTrue(lane.handle("Kamera an"))
        assertTrue(lane.handle("Navigation beenden"))
        // A little later the next drive; Android's camera question of the ended one is still open.
        host.advance(2_000)
        startDriving()
        val before = host.said.size
        assertTrue(lane.handle("Kamera an"))
        val answers = host.replies.takeLast(1) + host.said.drop(before)
        assertTrue(answers.toString(), answers.any { it.contains("Android fragt gerade schon nach einer anderen Freigabe") })
        assertTrue(answers.toString(), answers.none { it.startsWith("Ohne Kamera-Freigabe") })
        // The old question answered: it belonged to the ended drive; the camera comes on the next wish.
        host.answerPermission(true)
        host.advance(1_000)
        assertFalse(host.panel!!.optBoolean("camera"))
        assertTrue(lane.handle("Kamera an"))
        assertTrue(host.replies.last(), host.replies.last().startsWith("Kamera-Ansicht an"))
    }

    @Test fun aLocationQuestionWhileAndroidAsksAnotherOneIsNoRefusal() {
        host.otherQuestionOpen = true
        assertTrue(lane.handle("Navigiere nach Testdorf"))
        assertTrue(host.said.toString(), host.said.single().contains("Android fragt gerade schon nach einer anderen Freigabe"))
        assertFalse(host.said.single() == OwnerNavigationLane.NO_PERMISSION)
        assertEquals(0, positions.starts)
        assertEquals(0, host.confirms)
    }

    @Test fun cameraOffWhileAndroidsCameraQuestionIsOpenWithdrawsTheWish() {
        startDriving()
        host.holdPermission = true
        assertTrue(lane.handle("Kamera an"))
        assertTrue(host.replies.last(), host.replies.last().contains("Kamera-Freigabe"))
        assertTrue(lane.handle("Kamera aus"))
        assertFalse(host.replies.last(), host.replies.last().startsWith("Die Kamera-Ansicht ist nicht an"))
        assertTrue(host.replies.last(), host.replies.last().contains("bleibt aus"))
        // The owner still allows it in Android's dialog: the camera stays off, as he said.
        host.answerPermission(true)
        host.advance(1_000)
        assertFalse(host.panel!!.optBoolean("camera"))
        assertTrue(host.said.toString(), host.said.none { it.startsWith("Kamera-Ansicht an") })
        // A later wish turns it on without a new question.
        val asked = host.permissionRequests.size
        assertTrue(lane.handle("Kamera an"))
        assertEquals(asked, host.permissionRequests.size)
        host.advance(1_000)
        assertTrue(host.panel!!.getBoolean("camera"))
    }

    companion object {
        /** 18.12.2026, 10:00 UTC. */
        const val WALL = 1_797_588_000_000L
        const val CAMERA = "android.permission.CAMERA"
        const val REGISTRY = "src/main/java/at/heinz/deviceai/lanes/OwnerAreaRegistry.kt"
    }
}
