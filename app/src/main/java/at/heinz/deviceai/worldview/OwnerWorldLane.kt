package at.heinz.deviceai.worldview

import at.heinz.deviceai.briefing.ContinuumNextSteps
import at.heinz.deviceai.cognitive.InternetAccessMode
import at.heinz.deviceai.cognitive.WebToolRequest
import at.heinz.deviceai.lanes.OwnerAreaHost
import at.heinz.deviceai.lanes.OwnerAreaLane
import at.heinz.deviceai.lanes.PermissionAnswer
import at.heinz.deviceai.media.hub.MediaHandover
import at.heinz.deviceai.media.hub.MediaLaunch
import at.heinz.deviceai.media.hub.MediaService
import at.heinz.deviceai.understanding.OwnerIntentLane
import java.io.IOException
import java.util.concurrent.CancellationException

/**
 * Welt-Blick before the model: places, shops around the owner or around a named place, the street of what was named,
 * a look through a public camera and counting persons – read by [WorldQuestions], carried out through [OwnerAreaHost].
 *
 * What it really does:
 * - "Wo ist das Legoland in Deutschland", "Welche Adresse hat …": the place from Nominatim (OpenStreetMap's search),
 *   said with its source and put as a pin on the stage's globe ([WorldStage.globeRecord], key [WorldStage.GLOBE_KEY]).
 * - "Welche Geschäfte gibt es in der Umgebung", "Wo ist der nächste Supermarkt", "Zeig mir die Geschäfte in Linz": the
 *   shops from Overpass around the owner's position (runtime permission for the approximate position, which is
 *   rounded before it leaves the device) or around the named place; without the permission he is asked for a place.
 * - "Welche Straße": the street of the shop or place named last, from memory, without a new request.
 * - "Zeig mir eine Webcam in Peru": no own camera search exists yet (no key for Windy or YouTube); it offers to open
 *   YouTube's own search for live webcams of the place and does so only after an explicit yes.
 * - "Zähle die Personen am Bild": says in one sentence that no detection model is built in yet.
 *
 * Every network read goes through the owner's web grant ([OwnerAreaHost.confirmWeb], [OwnerAreaHost.webRead]) to exactly
 * the hosts of the configured services, GET only. The public services' usage policies are kept: the owner decides once
 * to use them (Nominatim: "LLMs may only suggest this service, if they prominently point to this usage policy"), at most
 * one request per second per service ([RequestPacer]), answers cached in memory ([AnswerCache]), the source named.
 * "Wo ist Anna" is no place when Anna is one of the owner's contacts ([WorldContacts]).
 */
internal class OwnerWorldLane(
    private val host: OwnerAreaHost,
    contacts: WorldContacts? = null,
    position: WorldPosition? = null,
    settings: WorldSettings? = null,
    /** Hands a search over to another app; true when one took it. Android: [AndroidWorldOpen] through the host. */
    private val open: (List<MediaLaunch>) -> Boolean = { launches -> launches.any { host.launch(AndroidWorldOpen.intent(it)) } },
    /** Monotonic milliseconds for pacing, caches and the time budget of one read (any thread). */
    private val clock: () -> Long = { System.nanoTime() / 1_000_000 },
    /** Waits on the work lane before a request the pacer holds back. */
    private val pause: (Long) -> Unit = { Thread.sleep(it) },
    private val placePacer: RequestPacer = PLACE_PACER,
    private val shopPacer: RequestPacer = SHOP_PACER,
    private val placeAnswers: AnswerCache<List<WorldPlace>> = PLACE_ANSWERS,
    private val shopAnswers: AnswerCache<String> = SHOP_ANSWERS
) : OwnerAreaLane {
    override val lane = OwnerIntentLane.WORLDVIEW

    // The Android parts are made on first use: building the area registry (app start, host tests) touches no Android.
    private val contacts: WorldContacts by lazy { contacts ?: AndroidWorldContacts(host.context) }
    private val position: WorldPosition by lazy { position ?: AndroidWorldPosition(host.context) }
    private val settings: WorldSettings by lazy { settings ?: AndroidWorldSettings(host.context) }

    private enum class Ask { NONE, SERVICES, PLACE, CAMERA }

    private var ask = Ask.NONE
    private var askedAt = 0L
    private var askedIn = ""
    private var waiting: WorldQuestion? = null
    private var waitingRequest = ""
    private var offer: CameraAppSearch? = null
    private var generation = 0
    private var pinGeneration = 0
    private var shown: Shown? = null

    /** What was named last in a conversation, for "welche Straße". */
    private class Shown(val session: String, val place: WorldPlace?, val shop: NearbyShop?)

    /** The work one question started: still this lane's current work, in the same conversation, at the same turn. */
    private inner class Ticket(val gen: Int, val session: String, val turn: Long) {
        /** No newer question of this lane and the same conversation. */
        val sameWork: Boolean get() = gen == generation && session == host.sessionId
        /** And the owner has not said anything since. */
        val current: Boolean get() = sameWork && turn == host.ownerTurn
        fun renewed() = Ticket(gen, session, host.ownerTurn)
    }

    private fun ticket() = Ticket(generation, host.sessionId, host.ownerTurn)

    override fun accepts(request: String): Boolean = understood(request) != null

    /** The question in [request] as this lane takes it: never a contact's name as a place, never "welche Straße" out of the blue. */
    private fun understood(request: String): WorldQuestion? = when (val question = WorldQuestions.parse(request)) {
        null -> null
        is WorldQuestion.WhereIs -> question.takeUnless { namesContact(it) }
        WorldQuestion.StreetOfShown -> question.takeIf { shown?.session == host.sessionId }
        else -> question
    }

    /** "Wo ist Anna", "Wo sind Anna und Bert": a name of the address book is a person, not a place. */
    private fun namesContact(question: WorldQuestion.WhereIs): Boolean {
        val names = (listOf(question.name) + question.name.split(AND)).map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        return names.any { name -> runCatching { contacts.isContact(name) }.getOrNull() == true }
    }

    override fun handle(request: String): Boolean {
        val question = understood(request) ?: return false
        reset()
        host.acceptOwnerTurn(request)
        val ticket = ticket()
        when (question) {
            WorldQuestion.CountPeople -> host.reply(request, COUNT_NOT_YET)
            WorldQuestion.StreetOfShown -> host.reply(request, streetOfShown())
            is WorldQuestion.LiveView -> offerCamera(request, question)
            is WorldQuestion.WhereIs, is WorldQuestion.NearbyShops -> start(request, question, ticket, immediate = true)
        }
        return true
    }

    override fun awaitingAnswer(): Boolean =
        ask != Ask.NONE && askedIn == host.sessionId && clock() - askedAt in 0..ASK_MILLIS

    override fun answer(request: String): Boolean {
        if (!awaitingAnswer()) return false
        return when (ask) {
            Ask.SERVICES -> answerServices(request)
            Ask.PLACE -> answerPlace(request)
            Ask.CAMERA -> answerCamera(request)
            Ask.NONE -> false
        }
    }

    override fun reset() {
        generation++
        forgetQuestion()
        position.stop()
    }

    private fun forgetQuestion() {
        ask = Ask.NONE
        waiting = null
        waitingRequest = ""
        offer = null
    }

    private fun asking(kind: Ask, question: WorldQuestion?, request: String) {
        ask = kind
        askedAt = clock()
        askedIn = host.sessionId
        waiting = question
        waitingRequest = request
    }

    private fun speak(request: String, immediate: Boolean, text: String) =
        if (immediate) host.reply(request, text) else host.say(text)

    // ---- the owner's answers ----------------------------------------------------------------------------------

    private fun answerServices(request: String): Boolean {
        val yes = ContinuumNextSteps.isYes(request, host.assistantName)
        if (!yes && !ContinuumNextSteps.isNo(request, host.assistantName)) return false
        val question = waiting
        val asked = waitingRequest
        forgetQuestion()
        host.acceptOwnerTurn(request)
        if (!yes) {
            host.reply(request, SERVICES_DECLINED)
            return true
        }
        settings.servicesAccepted = true
        host.reply(request, SERVICES_ACCEPTED)
        host.activity("WELT-BLICK · Kartendienste vom Besitzer angenommen")
        if (question != null) start(asked.ifEmpty { request }, question, ticket(), immediate = false)
        return true
    }

    private fun answerPlace(request: String): Boolean {
        val shops = waiting as? WorldQuestion.NearbyShops ?: return false
        val place = WorldQuestions.placeAnswer(request)
        if (place == null) {
            if (!ContinuumNextSteps.isNo(request, host.assistantName)) return false
            forgetQuestion()
            host.acceptOwnerTurn(request)
            host.reply(request, "Gut, dann suche ich nicht.")
            return true
        }
        forgetQuestion()
        host.acceptOwnerTurn(request)
        start(request, shops.copy(place = place), ticket(), immediate = true)
        return true
    }

    private fun answerCamera(request: String): Boolean {
        val search = offer ?: return false
        val yes = ContinuumNextSteps.isYes(request, host.assistantName)
        if (!yes && !ContinuumNextSteps.isNo(request, host.assistantName)) return false
        forgetQuestion()
        host.acceptOwnerTurn(request)
        if (!yes) {
            host.reply(request, "Gut, dann öffne ich nichts.")
            return true
        }
        val launches = MediaHandover.search(MediaService.YOUTUBE, search.words)
        val opened = launches.isNotEmpty() && runCatching { open(launches) }.getOrDefault(false)
        host.activity("WELT-BLICK · YouTube-Suche „${search.words}“ " + if (opened) "geöffnet" else "nicht geöffnet")
        host.reply(request, if (opened) "Ich öffne YouTube mit der Suche „${search.words}“. Was dort läuft, wählst du " +
            "selbst; ich werte davon nichts aus." else "YouTube lässt sich auf diesem Gerät nicht öffnen.")
        return true
    }

    // ---- the questions --------------------------------------------------------------------------------------------

    private fun offerCamera(request: String, question: WorldQuestion.LiveView) {
        val search = CameraSources.appSearch(question.place)
        if (search == null) {
            host.reply(request, "Für diesen Ort habe ich nichts, wonach ich suchen könnte.")
            return
        }
        asking(Ask.CAMERA, null, request)
        offer = search
        val place = WorldText.say(question.place, 60)
        host.reply(request, "Eine öffentliche Kamera für $place kann ich selbst noch nicht suchen: Dafür bräuchte ich " +
            "einen eigenen Zugang zu Windy Webcams oder zu YouTube, und der ist nicht eingerichtet. Soll ich YouTube mit der " +
            "Suche „${search.words}“ öffnen? Der Ortsname geht dann an YouTube; was dort läuft, wählst du selbst.")
    }

    private fun streetOfShown(): String {
        val memory = shown?.takeIf { it.session == host.sessionId }
        memory?.shop?.let { return WorldStage.streetSpoken(it) }
        memory?.place?.let { return WorldStage.placeStreetSpoken(it) }
        return "Ich habe in diesem Gespräch noch kein Geschäft und keinen Ort genannt."
    }

    /** A question that needs the map services: internet, the owner's decision for the services, then the search. */
    private fun start(request: String, question: WorldQuestion, ticket: Ticket, immediate: Boolean) {
        if (host.internetMode() == InternetAccessMode.OFF) {
            speak(request, immediate, OFFLINE)
            return
        }
        if (!settings.servicesAccepted) {
            asking(Ask.SERVICES, question, request)
            speak(request, immediate, servicesQuestion())
            return
        }
        when (question) {
            is WorldQuestion.WhereIs -> findPlace(request, question, ticket, immediate)
            is WorldQuestion.NearbyShops -> {
                val place = question.place
                if (place == null) aroundOwner(request, question, ticket) else shopsAt(request, question, place, ticket, immediate)
            }
            else -> Unit
        }
    }

    private fun findPlace(request: String, question: WorldQuestion.WhereIs, ticket: Ticket, immediate: Boolean) {
        val search = PlaceSearch.request(question.name, question.region)
        if (search == null) {
            speak(request, immediate, NOTHING_TO_SEARCH)
            return
        }
        val endpoint = settings.placeEndpoint
        look(request, ticket, immediate, "Welt-Blick: Ort „${WorldText.say(search.text, 80)}“ in OpenStreetMap suchen",
            setOf(endpoint.host)) { fetcher -> Found.Place(question, places(fetcher, endpoint, search)) }
    }

    private fun shopsAt(request: String, question: WorldQuestion.NearbyShops, place: String, ticket: Ticket, immediate: Boolean) {
        val search = PlaceSearch.request(place)
        if (search == null) {
            speak(request, immediate, NOTHING_TO_SEARCH)
            return
        }
        val placeEndpoint = settings.placeEndpoint
        val shopEndpoint = settings.shopEndpoint
        look(request, ticket, immediate, "Welt-Blick: " + (question.category?.plural ?: "Geschäfte") + " bei „" +
            WorldText.say(search.text, 80) + "“ in OpenStreetMap suchen", setOf(placeEndpoint.host, shopEndpoint.host)) { fetcher ->
            val matches = PlaceSearch.distinct(PlaceSearch.matching(place, places(fetcher, placeEndpoint, search)))
            val chosen = matches.firstOrNull()
            Found.Shops(question, place, chosen, matches.size, chosen?.let {
                shops(fetcher, shopEndpoint, it.point, it.point, 0, question.category, question.nearestOnly, ShopSearch.DEFAULT_RADIUS)
            }, accuracyMetres = null)
        }
    }

    /** Shops around the owner: his approximate position with the runtime permission, else a place he names. */
    private fun aroundOwner(request: String, question: WorldQuestion.NearbyShops, ticket: Ticket) {
        if (host.hasPermission(COARSE_LOCATION) || host.hasPermission(FINE_LOCATION)) {
            locate(request, question, ticket)
            return
        }
        host.activity("WELT-BLICK · Freigabe für den ungefähren Standort erbeten")
        host.askPermissions(arrayOf(COARSE_LOCATION)) { answer ->
            // Android answers before the screen is in the foreground again (onRequestPermissionsResult comes before
            // onResume): a web consent asked inside the answer would be refused at once. Carried on after it.
            host.later {
                if (!ticket.current) return@later
                when (answer) {
                    PermissionAnswer.GRANTED -> locate(request, question, ticket)
                    // Another question of the app is open in Android: this one was not asked, nothing was refused.
                    PermissionAnswer.BUSY -> askForPlace(request, question, "Android fragt gerade schon nach einer anderen " +
                        "Freigabe; nach deinem ungefähren Standort habe ich deshalb nicht gefragt.")
                    PermissionAnswer.REFUSED ->
                        askForPlace(request, question, "Ohne Freigabe für den ungefähren Standort weiß ich nicht, wo du bist.")
                }
            }
        }
    }

    private fun askForPlace(request: String, question: WorldQuestion.NearbyShops, why: String) {
        asking(Ask.PLACE, question, request)
        host.say("$why Wo soll ich suchen? Nenn mir einen Ort, zum Beispiel „in Linz“.")
    }

    private fun locate(request: String, question: WorldQuestion.NearbyShops, ticket: Ticket) {
        var settled = false
        host.activity("WELT-BLICK · Standort wird auf dem Gerät ermittelt")
        val started = runCatching {
            position.locate onFix@{ fix ->
                if (settled || !ticket.current) return@onFix
                settled = true
                position.stop()
                searchAround(request, question, ticket, fix)
            }
        }.getOrDefault(LocateStart.UNAVAILABLE)
        if (settled) return
        when (started) {
            LocateStart.STARTED -> host.afterMillis(LOCATE_MILLIS) {
                if (settled) return@afterMillis
                settled = true
                // A newer question of this lane looks for the position itself now (reset stopped this search).
                if (ticket.gen != generation) return@afterMillis
                // Stopped also when the owner went on meanwhile: a waiting location request keeps the radios busy.
                position.stop()
                if (ticket.current) askForPlace(request, question, "Ich bekomme gerade keine Position vom Gerät.")
            }
            LocateStart.OFF -> askForPlace(request, question, "Die Standortermittlung des Geräts ist ausgeschaltet.")
            LocateStart.UNAVAILABLE -> askForPlace(request, question, "Das Gerät liefert gerade keinen Standort.")
            LocateStart.NO_PERMISSION -> askForPlace(request, question, "Ohne Freigabe für den ungefähren Standort weiß ich nicht, wo du bist.")
        }
    }

    private fun searchAround(request: String, question: WorldQuestion.NearbyShops, ticket: Ticket, fix: WorldFix) {
        val endpoint = settings.shopEndpoint
        // Only a rounded position leaves the device; distances are measured from the true one, here.
        val sent = fix.point.coarse()
        val first = startRadius(fix.accuracyMetres)
        look(request, ticket, immediate = false, label = "Welt-Blick: " + (question.category?.plural ?: "Geschäfte") +
            " in deiner Umgebung in OpenStreetMap suchen (gesendet wird nur eine auf etwa 100 m gerundete Position)",
            hosts = setOf(endpoint.host)) { fetcher ->
            Found.Shops(question, null, null, 0, shops(fetcher, endpoint, sent, fix.point, COARSE_PAD_METRES,
                question.category, question.nearestOnly, first), fix.accuracyMetres)
        }
    }

    // ---- reading: from the cache on the device, else once online under the owner's grant --------------------------

    private class NeedsNetwork : RuntimeException()
    private class OutOfTime : RuntimeException()
    private class TooLarge : RuntimeException()

    /** One GET for a computation; offline it only says that the network would be needed. */
    private fun interface Fetcher {
        fun get(pacer: RequestPacer, label: String, url: String): String
    }

    private sealed interface Found {
        class Place(val question: WorldQuestion.WhereIs, val found: List<WorldPlace>) : Found
        class Shops(val question: WorldQuestion.NearbyShops, val asked: String?, val place: WorldPlace?, val places: Int,
                    val read: ShopRead?, val accuracyMetres: Double?) : Found
    }

    /** What the shop queries of one question gave: the radius said, its answer, and a radius whose answer was too large. */
    private class ShopRead(val radius: Int, val result: NearbyShops?, val tooLargeAt: Int?)

    private sealed interface Read {
        class Got(val found: Found) : Read
        class Failed(val sentence: String) : Read
    }

    /**
     * Answers from what this device already read when that suffices (no question, no request); else asks for the
     * owner's web grant and reads on the work lane. [compute] runs on the work lane and touches nothing of the lane
     * but the thread-safe pacers and caches; what it found is presented on the UI thread.
     */
    private fun look(request: String, ticket: Ticket, immediate: Boolean, label: String, hosts: Set<String>,
                     compute: (Fetcher) -> Found) {
        val local = try {
            compute(Fetcher { _, _, _ -> throw NeedsNetwork() })
        } catch (_: RuntimeException) {
            null
        }
        if (local != null) {
            host.activity("WELT-BLICK · aus den schon gelesenen Kartendaten")
            speak(request, immediate, present(local))
            return
        }
        host.activity("WELT-BLICK · " + hosts.sorted().joinToString(", "))
        host.confirmWeb(WebToolRequest.Search(label.take(400)), explanation(hosts), NOT_GRANTED) { session ->
            if (session == null) return@confirmWeb
            if (!ticket.sameWork) {
                session.cancel()
                return@confirmWeb
            }
            // A consent given in the chat ("Ja, mach") is a turn of the owner's own; the result belongs to it.
            val reading = ticket.renewed()
            host.webRead(session, request, "Kartendaten lesen", hosts, { fetch ->
                val began = clock()
                guarded {
                    compute(Fetcher { pacer, step, url ->
                        if (clock() - began > READ_BUDGET_MILLIS - QUERY_MILLIS) throw OutOfTime()
                        val wait = pacer.reserve(clock())
                        if (wait > 0) pause(wait)
                        fetch(step, url)
                    })
                }
            }) { result ->
                if (!reading.current) return@webRead
                result.fold(onSuccess = { read ->
                    when (read) {
                        is Read.Got -> host.say(present(read.found))
                        is Read.Failed -> host.say(read.sentence)
                    }
                }, onFailure = { error -> hostFailure(error)?.let(host::say) })
            }
        }
    }

    /** The computation's outcome; a failure of the service becomes one honest sentence here, on the work lane. */
    private inline fun guarded(block: () -> Found): Read = try {
        Read.Got(block())
    } catch (stop: InterruptedException) {
        Thread.currentThread().interrupt()
        throw stop
    } catch (error: Exception) {
        Read.Failed(serviceFailure(error))
    }

    private fun places(fetcher: Fetcher, endpoint: MapEndpoint, search: PlaceSearch.Request): List<WorldPlace> {
        val key = endpoint.host + "|" + PlaceSearch.cacheKey(search)
        placeAnswers.get(key, clock())?.let { return it }
        val found = PlaceSearch.parse(fetcher.get(placePacer, "Ortssuche", PlaceSearch.url(endpoint, search)))
        placeAnswers.put(key, found, clock())
        return found
    }

    /**
     * The shops of one question: [sent] goes to the service, distances are measured from [truth]; the circle is
     * searched [pad] metres wider (the rounding of [sent]) and cut back to its radius here. Widens and narrows by
     * [ShopSearch.nextRadius]; an answer too large for the transport narrows the circle as a cut answer does.
     */
    private fun shops(fetcher: Fetcher, endpoint: MapEndpoint, sent: GeoPoint, truth: GeoPoint, pad: Int,
                      category: ShopCategory?, nearestOnly: Boolean, firstRadius: Int): ShopRead {
        val tried = ArrayList<Int>()
        val results = ArrayList<Pair<Int, NearbyShops>>()
        var radius = firstRadius.coerceIn(ShopSearch.MIN_RADIUS, ShopSearch.MAX_RADIUS)
        var tooLargeAt: Int? = null
        while (tried.size < ShopSearch.MAX_QUERIES) {
            tried += radius
            val parsed = try {
                shopAnswer(fetcher, endpoint, sent, radius + pad, category, truth)
            } catch (_: TooLarge) {
                null
            } catch (late: OutOfTime) {
                if (results.isEmpty() && tooLargeAt == null) throw late
                break
            }
            if (parsed == null) {
                if (tooLargeAt == null) tooLargeAt = radius
                if (radius <= ShopSearch.MIN_RADIUS) break
                radius = maxOf(ShopSearch.MIN_RADIUS, radius / 3)
                continue
            }
            val inside = parsed.copy(shops = parsed.shops.filter { it.distanceMetres <= radius })
            results += radius to inside
            radius = ShopSearch.nextRadius(tried, inside, nearestOnly) ?: break
        }
        val best = ShopSearch.best(results)
        return ShopRead(best?.first ?: tried.last(), best?.second, tooLargeAt)
    }

    private fun shopAnswer(fetcher: Fetcher, endpoint: MapEndpoint, sent: GeoPoint, radius: Int, category: ShopCategory?,
                           truth: GeoPoint): NearbyShops {
        val key = endpoint.host + "|" + ShopSearch.cacheKey(sent, radius, category)
        shopAnswers.get(key, clock())?.let { return ShopSearch.parse(it, truth) }
        val body = try {
            fetcher.get(shopPacer, "Umgebungssuche", ShopSearch.getUrl(endpoint, ShopSearch.query(sent, radius, category)))
        } catch (error: IllegalArgumentException) {
            if (error.message.orEmpty().contains("too large")) throw TooLarge()
            throw error
        }
        val parsed = try {
            ShopSearch.parse(body, truth)
        } catch (error: OpenMapFormatException) {
            // The transport hands over at most this much text; a longer answer arrives cut and cannot be read.
            if (body.length >= TRANSPORT_TEXT_LIMIT) throw TooLarge()
            throw error
        }
        shopAnswers.put(key, body, clock())
        return parsed
    }

    // ---- what is said and shown ---------------------------------------------------------------------------------

    private fun present(found: Found): String = when (found) {
        is Found.Place -> {
            val matches = PlaceSearch.distinct(PlaceSearch.matching(found.question.name, found.found))
            matches.firstOrNull()?.let { place ->
                remember(place, null)
                pin(found.question.name, matches)
            }
            WorldStage.placeSpoken(found.question, matches)
        }
        is Found.Shops -> presentShops(found)
    }

    private fun presentShops(found: Found.Shops): String {
        val question = found.question
        val asked = found.asked
        if (asked != null && found.place == null)
            return WorldStage.placeSpoken(WorldQuestion.WhereIs(asked, null, false), emptyList())
        val read = found.read ?: return "Die Umgebungssuche hat nichts geliefert, das ich lesen kann."
        val result = read.result
        val kind = question.category?.let { "einen Eintrag für ${it.label}" } ?: "ein Geschäft mit Namen"
        val lead = (found.place?.let { WorldStage.placeChosen(it, found.places) + "Rund um den Kartenpunkt von " +
            WorldText.say(it.name, 80) + ": " }).orEmpty() + accuracyNote(found.accuracyMetres)
        if (result == null || (result.shops.isEmpty() && read.tooLargeAt != null)) {
            val wide = WorldText.distance((read.tooLargeAt ?: read.radius).toDouble()).orEmpty()
            val narrow = WorldText.distance(read.radius.toDouble()).orEmpty()
            return lead + "Für den Umkreis von $wide schickt der Kartendienst mehr Einträge, als ich auf einmal lesen kann" +
                (if (result != null) ", und im engeren Umkreis von $narrow finde ich kein $kind." else ".") +
                " Frag bitte nach einer bestimmten Art, etwa nach dem nächsten Supermarkt."
        }
        result.shops.firstOrNull()?.let { nearest ->
            remember(found.place, nearest)
            when {
                found.place != null -> pin(found.place.name, listOf(found.place))
                question.nearestOnly -> pin(nearest.name, listOf(WorldPlace(nearest.name, nearest.point, nearest.address)))
                else -> Unit
            }
        } ?: found.place?.let { remember(it, null) }
        return lead + WorldStage.shopsSpoken(result, read.radius, question.category, question.nearestOnly)
    }

    private fun accuracyNote(accuracy: Double?): String {
        if (accuracy == null || accuracy <= ROUGH_FIX_METRES) return ""
        val around = WorldText.distance(accuracy) ?: return ""
        return "Deinen Standort kenne ich nur auf etwa $around genau; die Entfernungen sind deshalb grob. "
    }

    private fun remember(place: WorldPlace?, shop: NearbyShop?) {
        shown = Shown(host.sessionId, place, shop)
    }

    /** The found places as pins on the stage's globe, for a while. */
    private fun pin(title: String, places: List<WorldPlace>) {
        val record = WorldStage.globeRecord(host.sessionId, title, places) ?: return
        host.stage(WorldStage.GLOBE_KEY, record)
        val mine = ++pinGeneration
        host.afterMillis(PIN_MILLIS) { if (pinGeneration == mine) host.stage(WorldStage.GLOBE_KEY, null) }
    }

    private fun startRadius(accuracy: Double): Int = if (!accuracy.isFinite() || accuracy <= ROUGH_FIX_METRES) ShopSearch.DEFAULT_RADIUS
        else ShopSearch.WIDER.firstOrNull { it >= accuracy } ?: ShopSearch.MAX_RADIUS

    private fun explanation(hosts: Set<String>): String =
        "Welt-Blick fragt die offenen Kartendaten von OpenStreetMap bei " + hosts.sorted().joinToString(" und ") + ". " +
            "Gesendet wird nur der gesuchte Name oder eine auf etwa 100 m gerundete Position; höchstens eine Anfrage pro " +
            "Sekunde und Dienst, die Antworten bleiben eine Weile nur im Arbeitsspeicher. Regeln der Ortssuche: " +
            NOMINATIM_POLICY + ". "

    private fun servicesQuestion(): String =
        "Für Orte und Geschäfte frage ich offene Kartendienste im Internet: die Ortssuche Nominatim (" +
            settings.placeEndpoint.host + ") und für Geschäfte die Umgebungssuche Overpass (" + settings.shopEndpoint.host +
            "). Das sind freiwillige Dienste mit Regeln: höchstens eine Anfrage pro Sekunde, Antworten werden im Gerät " +
            "zwischengespeichert, die Quelle wird genannt (${WorldText.OSM_CREDIT_LICENCE}). Hinaus geht nur der gesuchte " +
            "Name oder eine auf etwa 100 m gerundete Position. Die Regeln der Ortssuche stehen unter " +
            "operations.osmfoundation.org/policies/nominatim. Soll ich diese Dienste für den Welt-Blick verwenden?"

    private fun serviceFailure(error: Exception): String {
        val message = error.message.orEmpty()
        val status = HTTP_STATUS.find(message)?.groupValues?.get(1)
        return when {
            error is OpenMapFormatException -> "Die Antwort des Kartendienstes konnte ich nicht lesen; ich sage dazu nichts Geratenes."
            error is OutOfTime || "time limit" in message -> "Der Kartendienst hat nicht rechtzeitig geantwortet. Ich habe nichts gelesen."
            status == "429" -> "Der Kartendienst nimmt gerade keine weitere Anfrage an. Versuch es bitte in einer Weile noch einmal."
            status != null -> "Der Kartendienst hat mit einem Fehler geantwortet (HTTP $status). Ich habe nichts gelesen."
            "MIME" in message -> "Der Kartendienst hat keine Kartendaten geschickt, sondern etwas anderes. Ich habe nichts davon übernommen."
            "Internetfreigabe" in message -> "Die Internetfreigabe ist abgelaufen oder wurde zurückgenommen; ich habe nichts gelesen."
            error is IOException || "resolved" in message -> "Der Kartendienst war nicht erreichbar. Ich habe nichts gelesen."
            else -> "Die Kartensuche ist fehlgeschlagen. Ich habe nichts gelesen."
        }
    }

    private fun hostFailure(error: Throwable): String? = when {
        error is CancellationException -> null
        error.message.orEmpty().contains("anderer Auftrag") -> "Die Kartensuche konnte nicht starten, weil gerade etwas anderes läuft."
        else -> "Die Kartensuche wurde abgebrochen oder die Internetfreigabe zurückgenommen; ich habe nichts gelesen."
    }

    companion object {
        const val COARSE_LOCATION = "android.permission.ACCESS_COARSE_LOCATION"
        const val FINE_LOCATION = "android.permission.ACCESS_FINE_LOCATION"
        const val NOMINATIM_POLICY = "https://operations.osmfoundation.org/policies/nominatim/"
        /** How long a question of this lane waits for its answer. */
        const val ASK_MILLIS = 600_000L
        /** How long the position may take before the owner is asked for a place instead. */
        const val LOCATE_MILLIS = 20_000L
        /**
         * How long the found places stay on the globe: long enough to look at them, short enough not to stand beside
         * the next, unrelated answer (an answer with its own large display or D1/D2 displays covers them anyway).
         */
        const val PIN_MILLIS = 300_000L
        /** The search circle around the rounded position is this much wider (the rounding is at most 80 m). */
        const val COARSE_PAD_METRES = 100
        /** A position less exact than this is said to be rough, and the circle starts at its size. */
        const val ROUGH_FIX_METRES = 250.0
        /** One read of one question: inside the web grant's 45 seconds, one more query only with 12.5 s left. */
        const val READ_BUDGET_MILLIS = 40_000L
        const val QUERY_MILLIS = 12_500L
        /** The research transport hands over at most this many characters of an answer. */
        const val TRANSPORT_TEXT_LIMIT = 100_000

        const val OFFLINE = "Das Internet ist für Continuum ausgeschaltet. Orte und Geschäfte stehen in offenen Kartendaten " +
            "im Netz; ohne Internet kann ich sie nicht nachschlagen."
        const val NOT_GRANTED = "Ohne Freigabe habe ich die Kartendaten nicht gefragt."
        const val NOTHING_TO_SEARCH = "Davon ist nichts übrig, wonach ich in den Kartendaten suchen könnte."
        const val SERVICES_ACCEPTED = "Gut. Ich halte mich an die Regeln der Dienste und nenne die Quelle."
        const val SERVICES_DECLINED = "Gut, dann frage ich die Kartendienste nicht. Ohne sie finde ich keine Orte und " +
            "Geschäfte; ich frage beim nächsten Mal wieder."
        const val COUNT_NOT_YET = "Personen zählen kann ich noch nicht: Im Welt-Blick ist noch kein Erkennungsmodell für " +
            "Personen eingebaut, und eine Zahl rate ich nicht. Wenn es kommt, zählt es nur – es erkennt niemanden, wertet " +
            "keine Gesichter aus und speichert kein Bild. Bilder von Windy oder YouTube werte ich ohnehin nicht aus: " +
            "YouTube verbietet es, Bild und Ton herauszulösen, und Windy erlaubt es nicht ausdrücklich."

        private val AND = Regex("(?iu)\\s+und\\s+")
        private val HTTP_STATUS = Regex("HTTP (\\d{3})")

        /** One pacer per service for the whole app process: the policies count requests per app, not per screen. */
        private val PLACE_PACER = RequestPacer(RequestPacer.NOMINATIM_INTERVAL_MILLIS)
        private val SHOP_PACER = RequestPacer(RequestPacer.NOMINATIM_INTERVAL_MILLIS)
        private val PLACE_ANSWERS = AnswerCache<List<WorldPlace>>(64, 6 * 3_600_000L)
        private val SHOP_ANSWERS = AnswerCache<String>(16, 15 * 60_000L)
    }
}
