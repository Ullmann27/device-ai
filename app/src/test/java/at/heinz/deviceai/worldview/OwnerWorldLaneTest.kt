package at.heinz.deviceai.worldview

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
import at.heinz.deviceai.lanes.PermissionAnswer
import at.heinz.deviceai.media.hub.MediaLaunch
import at.heinz.deviceai.understanding.OwnerIntentLane
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.URI
import java.net.URLDecoder

/** The lane against a host without Android: every network read, permission and display goes through the fake. */
class OwnerWorldLaneTest {
    private class FakeHost : OwnerAreaHost {
        override var sessionId = "sitzung-a"
        override var ownerTurn = 0L
        override val assistantName: String? = null
        override val context: Context get() = error("kein Android im Test")
        var clock = 0L
        override fun nowMillis() = clock

        val turns = mutableListOf<String>()
        val replies = mutableListOf<String>()
        val said = mutableListOf<String>()
        val activities = mutableListOf<String>()
        val timers = mutableListOf<Pair<Long, () -> Unit>>()
        var internet = InternetAccessMode.ALWAYS_ON
        var grant = true
        val webCalls = mutableListOf<WebToolRequest>()
        val explanations = mutableListOf<String?>()
        val refusals = mutableListOf<String>()
        val hostsAsked = mutableListOf<Set<String>>()
        val fetched = mutableListOf<String>()
        var respond: (String) -> String = { error("kein Abruf erwartet: $it") }
        /** When set, a web read waits here until the test lets it finish. */
        var holdRead = false
        val held = mutableListOf<() -> Unit>()
        var busy = false
        val stage = mutableMapOf<String, JSONObject>()
        val permissionsAsked = mutableListOf<List<String>>()
        var permissionGranted = false
        val granted = mutableSetOf<String>()
        /** When set, [later] waits here until the test lets the UI thread go on (as Android's main queue does). */
        var deferLater = false
        val laterQueue = mutableListOf<() -> Unit>()
        /**
         * Android delivers the permission answer before the Activity is in the foreground again; the Activity then
         * refuses a web consent at once (confirmWebRequest: not in the foreground). Counted here.
         */
        private var answeringPermission = false
        var consentsRefusedInPermissionAnswer = 0

        override fun acceptOwnerTurn(request: String) { turns += request; ownerTurn++ }
        override fun reply(request: String, text: String) { replies += text }
        override fun say(text: String) { said += text }
        override fun activity(line: String) { activities += line }
        override fun idle() = !busy
        override fun later(action: () -> Unit) { if (deferLater) laterQueue += action else action() }
        fun runLater() { while (laterQueue.isNotEmpty()) laterQueue.removeAt(0)() }
        override fun afterMillis(millis: Long, action: () -> Unit) { timers += millis to action }
        override fun internetMode() = internet

        override fun confirmWeb(call: WebToolRequest, explanation: String?, notGranted: String?,
                                completed: (ApprovedWebResearchSession?) -> Unit) {
            if (answeringPermission) { consentsRefusedInPermissionAnswer++; return }
            webCalls += call
            explanations += explanation
            if (!grant) {
                refusals += notGranted.orEmpty()
                completed(null)
                return
            }
            completed(ApprovedWebToolGate(InternetConsentPolicy(InternetAccessMode.ALWAYS_ON)).authorizeAlwaysOn(call, ResearchMode.STANDARD)!!)
        }

        override fun <T> webRead(session: ApprovedWebResearchSession, request: String, label: String, allowedHosts: Set<String>,
                                 read: (fetch: (String, String) -> String) -> T, done: (Result<T>) -> Unit) {
            hostsAsked += allowedHosts
            if (busy) { done(Result.failure(IllegalStateException("Ein anderer Auftrag läuft bereits"))); return }
            val run = {
                done(runCatching {
                    read { _, url ->
                        val host = URI(url).host
                        check(host in allowedHosts) { "Research host is not allowlisted." }
                        check(url.startsWith("https://")) { "nur https" }
                        fetched += url
                        respond(url)
                    }
                })
            }
            if (holdRead) held += run else run()
        }

        override fun <T> runJob(request: String, label: String, work: () -> T, done: (Result<T>) -> Unit) = done(runCatching(work))
        override fun stage(key: String, payload: JSONObject?) { if (payload == null) stage.remove(key) else stage[key] = payload }
        override fun panel(display: JSONObject?) = Unit
        override fun launch(intent: Intent): Boolean = error("Intents gehen im Test über die eingesetzte Öffnung")
        override fun requestPermissions(permissions: Array<String>, done: (Boolean) -> Unit) {
            permissionsAsked += permissions.toList()
            if (permissionGranted) granted += permissions
            answeringPermission = true
            try { done(permissionGranted) } finally { answeringPermission = false }
        }
        /** Android shows another permission question (of another lane) right now; a new one is not asked. */
        var otherQuestionOpen = false
        override fun askPermissions(permissions: Array<String>, done: (PermissionAnswer) -> Unit) {
            if (!otherQuestionOpen) return super.askPermissions(permissions, done)
            permissionsAsked += permissions.toList()
            done(PermissionAnswer.BUSY)
        }
        override fun hasPermission(permission: String) = permission in granted
    }

    private class FakeContacts(private val names: Set<String> = emptySet(), private val readable: Boolean = true) : WorldContacts {
        val asked = mutableListOf<String>()
        override fun isContact(name: String): Boolean? {
            asked += name
            if (!readable) return null
            val wanted = WorldContactNames.tokens(name)
            return names.any { WorldContactNames.matches(wanted, it) }
        }
    }

    private class FakePosition(var fix: WorldFix? = null, var start: LocateStart = LocateStart.STARTED) : WorldPosition {
        var stops = 0
        var asked = 0
        override fun locate(onFix: (WorldFix) -> Unit): LocateStart {
            asked++
            if (start == LocateStart.STARTED) fix?.let(onFix)
            return start
        }
        override fun stop() { stops++ }
    }

    private class FakeSettings(override var servicesAccepted: Boolean = true) : WorldSettings {
        override val placeEndpoint = MapEndpoint.of(MapEndpoint.PUBLIC_NOMINATIM)!!
        override val shopEndpoint = MapEndpoint.of(MapEndpoint.PRIVATE_COFFEE_OVERPASS)!!
    }

    private val host = FakeHost()
    private val contacts = FakeContacts(setOf("Anna Beispiel", "Bert Muster"))
    private val position = FakePosition()
    private val settings = FakeSettings()
    private val opened = mutableListOf<List<MediaLaunch>>()
    private var opens = true
    private var now = 10_000L
    private val pauses = mutableListOf<Long>()
    private val placePacer = RequestPacer(RequestPacer.NOMINATIM_INTERVAL_MILLIS)
    private val shopPacer = RequestPacer(RequestPacer.NOMINATIM_INTERVAL_MILLIS)

    private fun lane(contacts: WorldContacts = this.contacts) = OwnerWorldLane(host, contacts, position, settings,
        open = { launches -> opened += launches; opens }, clock = { now }, pause = { pauses += it },
        placePacer = placePacer, shopPacer = shopPacer, placeAnswers = AnswerCache(64, 6 * 3_600_000L),
        shopAnswers = AnswerCache(16, 15 * 60_000L))

    // ── answers of the services, as their documentation shows them (invented shops, real public places) ────

    private val legolandJson = """[{"place_id":1,"lat":"48.4248362","lon":"10.3005641","category":"tourism","type":"theme_park",
        "name":"LEGOLAND Deutschland","display_name":"LEGOLAND Deutschland, Günzburg, Bayern, Deutschland",
        "address":{"house_number":"1","road":"Legoland-Allee","town":"Günzburg","postcode":"89312","country":"Deutschland","country_code":"de"}}]"""
    private val linzJson = """[{"place_id":2,"lat":"48.3059078","lon":"14.2862448","category":"boundary","type":"administrative",
        "name":"Linz","display_name":"Linz, Oberösterreich, Österreich","address":{"city":"Linz","country":"Österreich","country_code":"at"}}]"""

    private fun element(id: Long, lat: Double, lon: Double, name: String, shop: String = "supermarket", street: String? = null,
                        number: String? = null) = JSONObject().put("type", "node").put("id", id).put("lat", lat).put("lon", lon)
        .put("tags", JSONObject().put("name", name).put("shop", shop).apply {
            street?.let { put("addr:street", it) }
            number?.let { put("addr:housenumber", it) }
        })

    private fun overpass(vararg elements: JSONObject, remark: String? = null) = JSONObject().put("version", 0.6)
        .put("elements", JSONArray(elements.toList())).apply { remark?.let { put("remark", it) } }.toString()

    // An invented position of the device for the tests: a public square in Vienna, nobody's address.
    private val device = GeoPoint(48.208_174_3, 16.373_819_9)
    private val nearMarket = element(11, 48.2086, 16.3741, "Testmarkt Mitte", street = "Beispielgasse", number = "4")
    private val farMarket = element(12, 48.2110, 16.3800, "Testmarkt Rand", street = "Musterweg")

    private fun query(url: String): String = URLDecoder.decode(url.substringAfter("?data="), "UTF-8")

    // ── recognising ────────────────────────────────────────────────────────────────────────────────────────

    @Test fun `the lane is the world view lane and takes the owner's sentences of this area`() {
        val lane = lane()
        assertEquals(OwnerIntentLane.WORLDVIEW, lane.lane)
        for (text in listOf("Wo ist das Legoland in Deutschland", "Welche Geschäfte gibt es in der Umgebung", "Wo ist der nächste Supermarkt",
            "Wie schaut es derzeit in Peru aus", "Zähle die Personen am Bild", "Zeig mir die Geschäfte in Linz", "Wo liegt Los Angeles"))
            assertTrue(text, lane.accepts(text))
        // Recognising is pure: nothing was said, read or shown.
        assertTrue(host.replies.isEmpty() && host.said.isEmpty() && host.webCalls.isEmpty() && host.stage.isEmpty() && host.turns.isEmpty())
    }

    @Test fun `the sentences of the neighbouring areas are not taken`() {
        val lane = lane()
        for (text in listOf("Ruf Anna an", "Schreib Anna auf WhatsApp, dass ich später komme", "Fass mir die Nachrichten zusammen",
            "Schalte den Fernseher ein", "Wie sieht es im Wohnzimmer aus", "Wo ist mein Auto", "Wie viel Sprit hat das Auto",
            "Spiel Musik von Rammstein", "Spiel das neueste Video von Rammstein auf YouTube", "Zeig mir Lima live",
            "Navigiere nach Linz", "Navigiere zur nächsten Tankstelle", "Wie komme ich zum Legoland", "Öffne die Akte",
            "Wie sieht es in der Akte aus", "Erstelle ein PDF über Peru", "Wo ist das Dokument", "Programmiere mir eine App",
            "Wo ist der Fehler im Code", "Zeig dich ganz", "Wo ist der Avatar", "Wie ist das Wetter in Wien", "Wie wird das Wetter morgen",
            "Welche Termine habe ich heute", "Was steht morgen im Kalender", "Wo steht das im Gesetz", "Wo liegt der Vorteil",
            "Öffne die Kamera", "Zeig mir die Kamera im Vorzimmer"))
            assertFalse(text, lane.accepts(text))
        assertFalse(lane.handle("Ruf Anna an"))
        assertTrue(host.turns.isEmpty() && host.replies.isEmpty())
    }

    @Test fun `a contact's name is a person, not a place`() {
        val lane = lane()
        assertFalse(lane.accepts("Wo ist Anna"))
        assertFalse(lane.accepts("Wo ist Bert in Wien"))
        assertFalse(lane.accepts("Wo sind Anna und Bert"))
        assertFalse(lane.handle("Wo ist Anna"))
        assertTrue(host.turns.isEmpty())
        // A place that is no contact stays a place; a contact named like a part of it does not block it.
        assertTrue(lane.accepts("Wo ist Linz"))
        // Contacts that cannot be read (no permission): the place question is taken, nothing is asked for.
        assertTrue(lane(FakeContacts(readable = false)).accepts("Wo ist Anna"))
        assertTrue(host.permissionsAsked.isEmpty())
    }

    @Test fun `the area lane is taken by the switch and its question is answered there first`() {
        settings.servicesAccepted = false
        val switch = OwnerAreaLanes(listOf(lane()))
        assertEquals(OwnerIntentLane.WORLDVIEW, switch.winner("Wo ist das Legoland in Deutschland"))
        assertTrue(switch.handle("Wo ist das Legoland in Deutschland"))
        host.respond = { legolandJson }
        assertTrue(switch.serve("Ja"))
        assertTrue(host.said.single(), host.said.single().startsWith("LEGOLAND Deutschland liegt in Günzburg, Deutschland."))
    }

    // ── places ─────────────────────────────────────────────────────────────────────────────────────────────

    @Test fun `the public services are used only after the owner decided so, with their rules named`() {
        settings.servicesAccepted = false
        val lane = lane()
        assertTrue(lane.handle("Wo ist das Legoland in Deutschland?"))
        val question = host.replies.single()
        assertTrue(question, question.contains("operations.osmfoundation.org/policies/nominatim"))
        assertTrue(question, question.contains("nominatim.openstreetmap.org") && question.contains("overpass.private.coffee"))
        assertTrue(question, question.contains("höchstens eine Anfrage pro Sekunde") && question.endsWith("Soll ich diese Dienste für den Welt-Blick verwenden?"))
        assertTrue(host.webCalls.isEmpty())
        assertTrue(lane.awaitingAnswer())
        // No: nothing is read, and the next question asks again.
        assertTrue(lane.answer("Nein"))
        assertFalse(settings.servicesAccepted)
        assertTrue(host.webCalls.isEmpty())
        assertTrue(lane.handle("Wo ist das Legoland in Deutschland?"))
        host.respond = { legolandJson }
        assertTrue(lane.answer("Ja"))
        assertTrue(settings.servicesAccepted)
        assertEquals(1, host.webCalls.size)
        assertEquals(listOf("Wo ist das Legoland in Deutschland?", "Nein", "Wo ist das Legoland in Deutschland?", "Ja"), host.turns)
        // Anything else is no answer: the question is dropped by the switch and the sentence keeps its route.
        settings.servicesAccepted = false
        assertTrue(lane.handle("Wo liegt Linz"))
        assertFalse(lane.answer("Wie spät ist es"))
    }

    @Test fun `where a place is, read once from Nominatim and shown as a pin on the globe`() {
        val lane = lane()
        host.respond = { legolandJson }
        assertTrue(lane.handle("Wo ist das Legoland in Deutschland?"))
        assertEquals(listOf("Wo ist das Legoland in Deutschland?"), host.turns)
        // One grant for one question, its explanation names the service and the rules; exactly that host.
        val call = host.webCalls.single() as WebToolRequest.Search
        assertTrue(call.query, call.query.contains("Legoland"))
        val explanation = host.explanations.single()!!
        assertTrue(explanation, explanation.contains("nominatim.openstreetmap.org") && explanation.contains(OwnerWorldLane.NOMINATIM_POLICY))
        assertEquals(setOf("nominatim.openstreetmap.org"), host.hostsAsked.single())
        val url = host.fetched.single()
        assertTrue(url, url.startsWith("https://nominatim.openstreetmap.org/search?q=Legoland&format=jsonv2&addressdetails=1&limit=5"))
        assertTrue(url, url.endsWith("&countrycodes=de"))
        assertEquals("LEGOLAND Deutschland liegt in Günzburg, Deutschland. Die Adresse laut OpenStreetMap: Legoland-Allee 1, 89312 Günzburg. " +
            "Quelle: OpenStreetMap.", host.said.single())
        val pins = host.stage.getValue(WorldStage.GLOBE_KEY)
        assertEquals("sitzung-a", pins.getString("session"))
        assertEquals("LEGOLAND Deutschland", pins.getJSONArray("pins").getJSONObject(0).getString("label"))
        assertEquals(48.4248, pins.getJSONArray("pins").getJSONObject(0).getDouble("lat"), 0.0)
        assertTrue(pins.getString("credit").contains("OpenStreetMap"))
        // The pins go away after a while – unless newer ones replaced them.
        val (delay, clear) = host.timers.single()
        assertEquals(OwnerWorldLane.PIN_MILLIS, delay)
        clear()
        assertNull(host.stage[WorldStage.GLOBE_KEY])
    }

    @Test fun `the same question again is answered from the device without a new request`() {
        val lane = lane()
        host.respond = { legolandJson }
        lane.handle("Wo ist das Legoland in Deutschland")
        lane.handle("Wo ist das LEGOLAND in Deutschland")
        assertEquals(1, host.fetched.size)
        assertEquals(1, host.webCalls.size)
        assertTrue(host.replies.single(), host.replies.single().startsWith("LEGOLAND Deutschland liegt in Günzburg"))
    }

    @Test fun `two place searches keep the distance the policy asks for`() {
        val lane = lane()
        host.respond = { url -> if ("Linz" in url) linzJson else legolandJson }
        lane.handle("Wo ist das Legoland in Deutschland")
        lane.handle("Wo liegt Linz")
        assertEquals(2, host.fetched.size)
        assertEquals(listOf(RequestPacer.NOMINATIM_INTERVAL_MILLIS), pauses)
    }

    @Test fun `what the map does not hold is said as not found, and the street of a place found before`() {
        val lane = lane()
        host.respond = { "[]" }
        lane.handle("Wo liegt Atlantis")
        assertEquals("„Atlantis“ finde ich in den offenen Kartendaten nicht.", host.said.single())
        assertTrue(host.stage.isEmpty())
        assertFalse(lane.accepts("Welche Straße"))
        host.respond = { legolandJson }
        lane.handle("Wo ist das Legoland")
        assertTrue(lane.accepts("Welche Straße"))
        lane.handle("Welche Straße")
        assertEquals("Die Adresse laut OpenStreetMap: Legoland-Allee 1, 89312 Günzburg.", host.replies.last())
        // In another conversation nothing was named yet.
        host.sessionId = "sitzung-b"
        assertFalse(lane.accepts("Welche Straße"))
    }

    // ── shops ──────────────────────────────────────────────────────────────────────────────────────────────

    @Test fun `the nearest supermarket around the owner, from a rounded position, with its street afterwards`() {
        host.granted += OwnerWorldLane.COARSE_LOCATION
        position.fix = WorldFix(device, 12.0, 0L)
        val lane = lane()
        host.respond = { overpass(farMarket, nearMarket) }
        assertTrue(lane.handle("Wo ist der nächste Supermarkt?"))
        assertTrue(host.permissionsAsked.isEmpty())
        assertEquals(setOf("overpass.private.coffee"), host.hostsAsked.single())
        val url = host.fetched.single()
        assertTrue(url, url.startsWith("https://overpass.private.coffee/api/interpreter?data="))
        val text = query(url)
        // Only the rounded position leaves the device, the circle 100 m wider for the rounding.
        assertTrue(text, text.contains("(around:600,48.2080,16.3740)"))
        assertFalse(text, text.contains("48.2082") || text.contains("16.3738"))
        assertTrue(text, text.contains("[\"shop\"=\"supermarket\"]"))
        val call = host.webCalls.single() as WebToolRequest.Search
        assertTrue(call.query, call.query.contains("gerundete Position"))
        val spoken = host.said.single()
        assertTrue(spoken, spoken.startsWith("Am nächsten ist Testmarkt Mitte, etwa 50 m entfernt. Die Adresse laut OpenStreetMap: Beispielgasse 4."))
        assertFalse(spoken, spoken.contains("grob"))
        assertEquals("Testmarkt Mitte", host.stage.getValue(WorldStage.GLOBE_KEY).getJSONArray("pins").getJSONObject(0).getString("label"))
        lane.handle("Wo ist dieses Geschäft, welche Straße?")
        assertEquals("Testmarkt Mitte: Beispielgasse 4. So steht es in OpenStreetMap.", host.replies.last())
    }

    @Test fun `without the location permission the owner is asked for a place and the shops there are read`() {
        val lane = lane()
        host.permissionGranted = false
        assertTrue(lane.handle("Welche Geschäfte gibt es in der Umgebung?"))
        assertEquals(listOf(listOf(OwnerWorldLane.COARSE_LOCATION)), host.permissionsAsked)
        assertEquals(0, position.asked)
        assertTrue(host.said.single(), host.said.single().contains("Wo soll ich suchen?"))
        assertTrue(lane.awaitingAnswer())
        host.respond = { url -> if (url.contains("nominatim")) linzJson else overpass(
            element(21, 48.3062, 14.2865, "Laden Eins", "books", "Hauptplatz", "1"),
            element(22, 48.3070, 14.2870, "Laden Zwei", "bakery")) }
        assertTrue(lane.answer("In Linz"))
        assertFalse(lane.awaitingAnswer())
        assertEquals(setOf("nominatim.openstreetmap.org", "overpass.private.coffee"), host.hostsAsked.single())
        assertEquals(2, host.fetched.size)
        assertTrue(query(host.fetched[1]), query(host.fetched[1]).contains("(around:500,48.3059,14.2862)"))
        val spoken = host.said.last()
        assertTrue(spoken, spoken.startsWith("Rund um den Kartenpunkt von Linz: Im Umkreis von 500 m finde ich 2 Geschäfte: Laden Eins (Hauptplatz 1, "))
        assertEquals("Linz", host.stage.getValue(WorldStage.GLOBE_KEY).getJSONArray("pins").getJSONObject(0).getString("label"))
    }

    @Test fun `a location question while Android asks another one is no refusal and still asks for a place`() {
        val lane = lane()
        host.otherQuestionOpen = true
        assertTrue(lane.handle("Welche Geschäfte gibt es in der Umgebung?"))
        assertEquals(listOf(listOf(OwnerWorldLane.COARSE_LOCATION)), host.permissionsAsked)
        assertEquals(0, position.asked)
        val spoken = host.said.single()
        assertTrue(spoken, spoken.startsWith("Android fragt gerade schon nach einer anderen Freigabe"))
        assertFalse(spoken, spoken.contains("Ohne Freigabe"))
        assertTrue(spoken, spoken.contains("Wo soll ich suchen?"))
        assertTrue(lane.awaitingAnswer())
        assertTrue(host.webCalls.isEmpty())
    }

    @Test fun `a new sentence instead of a place drops the question and keeps its own route`() {
        val lane = lane()
        lane.handle("Welche Geschäfte gibt es in der Umgebung")
        assertTrue(lane.awaitingAnswer())
        val switch = OwnerAreaLanes(listOf(lane))
        assertFalse(switch.serve("Ruf Anna an"))
        assertFalse(lane.awaitingAnswer())
        assertTrue(host.webCalls.isEmpty())
        // "Nein" ends it politely.
        lane.handle("Welche Geschäfte gibt es in der Umgebung")
        assertTrue(lane.answer("Nein"))
        assertEquals("Gut, dann suche ich nicht.", host.replies.last())
    }

    @Test fun `a position that does not come in time ends in the question for a place`() {
        host.granted += OwnerWorldLane.FINE_LOCATION
        val lane = lane()
        lane.handle("Wo ist die nächste Apotheke")
        assertEquals(1, position.asked)
        assertTrue(host.said.isEmpty())
        val (delay, timeout) = host.timers.single()
        assertEquals(OwnerWorldLane.LOCATE_MILLIS, delay)
        timeout()
        assertTrue(host.said.single(), host.said.single().startsWith("Ich bekomme gerade keine Position vom Gerät. Wo soll ich suchen?"))
        assertTrue(position.stops > 0)
        // Location switched off on the device is said as such.
        position.start = LocateStart.OFF
        lane.handle("Wo ist die nächste Apotheke")
        assertTrue(host.said.last(), host.said.last().startsWith("Die Standortermittlung des Geräts ist ausgeschaltet."))
    }

    @Test fun `a location permission just granted is used once the screen is back, not inside Android's answer`() {
        host.deferLater = true
        host.permissionGranted = true
        // A fresh last position: Android hands it over at once, inside the permission answer.
        position.fix = WorldFix(device, 12.0, 0L)
        host.respond = { overpass(farMarket, nearMarket) }
        val lane = lane()
        assertTrue(lane.handle("Wo ist der nächste Supermarkt"))
        assertEquals(listOf(listOf(OwnerWorldLane.COARSE_LOCATION)), host.permissionsAsked)
        // In the answer itself nothing is looked for and no web consent is asked (the Activity would refuse it).
        assertEquals(0, host.consentsRefusedInPermissionAnswer)
        assertEquals(0, position.asked)
        assertTrue(host.webCalls.isEmpty() && host.said.isEmpty())
        // The screen is back: the position is taken and the shops are read under the owner's grant.
        host.runLater()
        assertEquals(0, host.consentsRefusedInPermissionAnswer)
        assertEquals(1, position.asked)
        assertEquals(1, host.webCalls.size)
        assertTrue(host.said.single(), host.said.single().contains("Testmarkt Mitte"))
        // Refused: the owner is asked for a place, again only after the answer.
        host.permissionGranted = false
        host.granted.clear()
        lane.handle("Wo ist der nächste Supermarkt")
        assertEquals(1, host.said.size)
        host.runLater()
        assertTrue(host.said.last(), host.said.last().startsWith("Ohne Freigabe für den ungefähren Standort weiß ich nicht, wo du bist."))
    }

    @Test fun `a search for the position is stopped when the owner went on, and a newer search is left running`() {
        host.granted += OwnerWorldLane.COARSE_LOCATION
        val lane = lane()
        lane.handle("Wo ist die nächste Apotheke")
        val (_, firstTimeout) = host.timers.single()
        // The owner says something else meanwhile (another route answers it); the position never came.
        host.ownerTurn++
        val before = position.stops
        firstTimeout()
        assertEquals(before + 1, position.stops)
        assertTrue(host.said.isEmpty())
        // A newer question looks for the position itself; the older question's timer leaves that search alone.
        lane.handle("Wo ist die nächste Apotheke")
        lane.handle("Wo ist die nächste Bäckerei")
        val (_, older) = host.timers[1]
        val (_, newest) = host.timers[2]
        val running = position.stops
        older()
        assertEquals(running, position.stops)
        assertTrue(host.said.isEmpty())
        newest()
        assertEquals(running + 1, position.stops)
        assertTrue(host.said.single(), host.said.single().startsWith("Ich bekomme gerade keine Position vom Gerät. Wo soll ich suchen?"))
    }

    @Test fun `a rough position is said to be rough and the circle starts at its size`() {
        host.granted += OwnerWorldLane.COARSE_LOCATION
        position.fix = WorldFix(device, 1_800.0, 0L)
        host.respond = { overpass(nearMarket) }
        lane().handle("Wo ist der nächste Supermarkt")
        assertTrue(query(host.fetched.single()), query(host.fetched.single()).contains("(around:2100,"))
        assertTrue(host.said.single(), host.said.single().startsWith("Deinen Standort kenne ich nur auf etwa 1,8 km genau; die Entfernungen sind deshalb grob. Am nächsten ist"))
    }

    @Test fun `an answer the server cut is searched again in a smaller circle`() {
        host.granted += OwnerWorldLane.COARSE_LOCATION
        position.fix = WorldFix(device, 10.0, 0L)
        val full = (1..ShopSearch.SERVER_LIMIT).map { element(100L + it, 48.2082 + it * 0.00003, 16.3738, "Laden $it") }
        host.respond = { url -> if (query(url).contains("(around:600,")) overpass(*full.toTypedArray()) else overpass(nearMarket) }
        lane().handle("Wo ist der nächste Supermarkt")
        assertEquals(2, host.fetched.size)
        assertTrue(query(host.fetched[1]), query(host.fetched[1]).contains("(around:266,"))
        val spoken = host.said.single()
        assertTrue(spoken, spoken.startsWith("Am nächsten ist Testmarkt Mitte"))
        assertFalse(spoken, spoken.contains("nähere geben"))
    }

    @Test fun `an answer too large for the transport narrows the circle and is never said to be empty`() {
        host.granted += OwnerWorldLane.COARSE_LOCATION
        position.fix = WorldFix(device, 10.0, 0L)
        val cut = "{\"elements\":[" + " ".repeat(OwnerWorldLane.TRANSPORT_TEXT_LIMIT - 13)
        host.respond = { cut }
        lane().handle("Welche Geschäfte gibt es in der Umgebung")
        assertEquals(3, host.fetched.size)
        val spoken = host.said.single()
        assertTrue(spoken, spoken.startsWith("Für den Umkreis von 500 m schickt der Kartendienst mehr Einträge, als ich auf einmal lesen kann."))
        assertFalse(spoken, spoken.contains("finde ich"))
        // The next answer fits into a smaller circle: that one is said.
        host.fetched.clear(); host.said.clear()
        host.respond = { url -> if (query(url).contains("(around:600,")) cut else overpass(nearMarket) }
        lane().handle("Welche Geschäfte gibt es in der Umgebung")
        assertTrue(host.said.single(), host.said.single().startsWith("Im Umkreis von 170 m finde ich ein Geschäft: Testmarkt Mitte"))
    }

    // ── what does not happen ───────────────────────────────────────────────────────────────────────────────

    @Test fun `with the internet switched off nothing is read and that is said`() {
        host.internet = InternetAccessMode.OFF
        val lane = lane()
        lane.handle("Wo ist das Legoland")
        assertEquals(OwnerWorldLane.OFFLINE, host.replies.single())
        assertTrue(host.webCalls.isEmpty() && host.fetched.isEmpty())
    }

    @Test fun `a refused grant reads nothing and adds nothing to the host's notice`() {
        host.grant = false
        lane().handle("Wo ist das Legoland")
        assertEquals(listOf(OwnerWorldLane.NOT_GRANTED), host.refusals)
        assertTrue(host.fetched.isEmpty() && host.said.isEmpty() && host.replies.isEmpty() && host.stage.isEmpty())
    }

    @Test fun `a failing service is said in one honest sentence`() {
        val lane = lane()
        host.respond = { throw IllegalArgumentException("Research request failed with HTTP 429.") }
        lane.handle("Wo ist das Legoland")
        assertEquals("Der Kartendienst nimmt gerade keine weitere Anfrage an. Versuch es bitte in einer Weile noch einmal.", host.said.last())
        host.respond = { "<html>Fehler</html>" }
        lane.handle("Wo liegt Linz")
        assertEquals("Die Antwort des Kartendienstes konnte ich nicht lesen; ich sage dazu nichts Geratenes.", host.said.last())
        host.respond = { throw java.net.SocketTimeoutException("Read timed out") }
        lane.handle("Wo liegt Graz")
        assertEquals("Der Kartendienst war nicht erreichbar. Ich habe nichts gelesen.", host.said.last())
        host.busy = true
        lane.handle("Wo liegt Wels")
        assertEquals("Die Kartensuche konnte nicht starten, weil gerade etwas anderes läuft.", host.said.last())
        assertTrue(host.stage.isEmpty())
    }

    @Test fun `a result whose turn is over is not said`() {
        val lane = lane()
        host.holdRead = true
        host.respond = { legolandJson }
        lane.handle("Wo ist das Legoland")
        assertEquals(1, host.held.size)
        // The owner says something else meanwhile.
        host.ownerTurn++
        host.held.single()()
        assertTrue(host.said.isEmpty())
        assertTrue(host.stage.isEmpty())
        // What was read is kept all the same: the same question again is answered from the device at once.
        host.held.clear()
        lane.handle("Wo ist das Legoland")
        assertTrue(host.held.isEmpty())
        assertTrue(host.replies.last(), host.replies.last().startsWith("LEGOLAND Deutschland liegt in Günzburg, Deutschland."))
        // A newer question of this lane makes the older read stale.
        lane.handle("Wo liegt Graz")
        lane.handle("Wo liegt Linz")
        assertEquals(2, host.held.size)
        host.held.first()()
        assertTrue(host.said.isEmpty())
        // And so does another conversation.
        host.held.clear()
        lane.handle("Wo liegt Wels")
        host.sessionId = "sitzung-b"
        host.held.single()()
        assertTrue(host.said.isEmpty())
    }

    // ── camera and counting ────────────────────────────────────────────────────────────────────────────────

    @Test fun `a look at a place offers YouTube's own search and opens it only after a yes`() {
        val lane = lane()
        assertTrue(lane.handle("Zeig mir eine Webcam in Peru"))
        val offer = host.replies.single()
        assertTrue(offer, offer.contains("Windy Webcams") && offer.contains("nicht eingerichtet"))
        assertTrue(offer, offer.contains("Soll ich YouTube mit der Suche „Peru live webcam“ öffnen?"))
        assertTrue(opened.isEmpty())
        assertTrue(lane.awaitingAnswer())
        assertTrue(lane.answer("Ja"))
        val launch = opened.single().first()
        assertEquals("https://www.youtube.com/results?search_query=Peru%20live%20webcam", launch.uri)
        assertEquals("com.google.android.youtube", launch.packageName)
        assertTrue(host.replies.last(), host.replies.last().startsWith("Ich öffne YouTube mit der Suche „Peru live webcam“."))
        assertTrue(host.webCalls.isEmpty())
        // No: nothing is opened. An app that is not there is said.
        lane.handle("Wie schaut es derzeit in Peru aus")
        assertTrue(lane.answer("Nein"))
        assertEquals(1, opened.size)
        opens = false
        lane.handle("Wie schaut es derzeit in Peru aus")
        lane.answer("Ja")
        assertEquals("YouTube lässt sich auf diesem Gerät nicht öffnen.", host.replies.last())
    }

    @Test fun `counting persons says honestly that it cannot be done yet`() {
        val lane = lane()
        assertTrue(lane.handle("Zähle die Personen am Bild"))
        val spoken = host.replies.single()
        assertEquals(OwnerWorldLane.COUNT_NOT_YET, spoken)
        assertTrue(spoken.contains("kein Erkennungsmodell") && spoken.contains("erkennt niemanden") && spoken.contains("speichert kein Bild"))
        assertFalse(lane.awaitingAnswer())
        assertTrue(host.webCalls.isEmpty() && host.stage.isEmpty() && opened.isEmpty())
    }

    @Test fun `a question waits only a while and only in its conversation`() {
        val lane = lane()
        lane.handle("Zeig mir eine Webcam in Peru")
        assertTrue(lane.awaitingAnswer())
        host.sessionId = "sitzung-b"
        assertFalse(lane.awaitingAnswer())
        host.sessionId = "sitzung-a"
        now += OwnerWorldLane.ASK_MILLIS + 1
        assertFalse(lane.awaitingAnswer())
        assertFalse(lane.answer("Ja"))
        assertTrue(opened.isEmpty())
    }

    @Test fun `contact names match word by word like the send lane`() {
        assertTrue(WorldContactNames.matches(WorldContactNames.tokens("anna"), "Anna Beispiel"))
        assertTrue(WorldContactNames.matches(WorldContactNames.tokens("Anna Beispiel"), "Beispiel, Anna"))
        assertFalse(WorldContactNames.matches(WorldContactNames.tokens("Ann"), "Anna Beispiel"))
        assertFalse(WorldContactNames.matches(WorldContactNames.tokens(" "), "Anna Beispiel"))
        assertNotNull(contacts.isContact("Bert"))
    }
}
