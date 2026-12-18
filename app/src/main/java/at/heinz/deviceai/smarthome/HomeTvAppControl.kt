package at.heinz.deviceai.smarthome

import at.heinz.deviceai.media.hub.MediaReference
import java.io.IOException
import java.util.UUID

/** What one order about the television's apps did, in honest sentences for the owner. */
internal data class TvAppOutcome(
    val sentence: String,
    /** true when the television confirmed it: the list read, the app in front, the launch or the text accepted. */
    val done: Boolean,
    /** The television with what this run learned (its app list, a new token, its hardware address); null: nothing new. */
    val updated: PairedTv? = null,
    /** Several apps fit what the owner said: he is asked which one. */
    val choices: List<TvApp> = emptyList(),
    /** The app whose launch went out without a refusal; a search continues in it. */
    val started: TvApp? = null,
    /** The pairing no longer works (refused at the television, certificate changed): pair again. */
    val pairingLost: Boolean = false
)

/**
 * The television's apps over [HomeTransport]: its app list, starting an app, a YouTube video by its link, text into
 * the keyboard the television shows, which app is in front. Blocking, for the single work lane only, like
 * [HomeTvControl], whose connections, sentences and power handling it shares.
 *
 * Never more than the television confirmed: an app counts as open when the television reports it in front (Samsung's
 * REST state of the app, LG's `getForegroundAppInfo` after the launch) and as „angenommen“ where the set only
 * acknowledged the launch; an app Samsung reports running but not visible is said to be not in front.
 * Text is typed only into a keyboard the television reported open (Samsung `ms.remote.imeStart`, LG's focused field),
 * never into a field LG reports as a password or PIN field, never digits alone ([TvTyping]), and nothing confirms it
 * afterwards: no ENTER, no `SendInputEnd`. Opening the search inside an app is not possible over these interfaces and
 * is left to the owner, as are choosing, playing, profiles, logins and purchases – always.
 *
 * A television that is off is switched on before an app is opened (Samsung: its REST state, then Wake-on-LAN through
 * [HomeTvControl]; LG: no answer on its socket, then Wake-on-LAN with the stored hardware address), each wait bounded.
 * A question (which apps, which app runs) never switches anything on.
 */
internal class HomeTvAppControl(
    private val net: HomeTransport,
    private val wallClock: () -> Long = System::currentTimeMillis,
    private val pairingCode: () -> String = { UUID.randomUUID().toString() }
) {
    private val control = HomeTvControl(net)

    private sealed interface Session<out T> {
        /** The television accepted the connection; [tv] carries a token it handed out on it. */
        data class Open<T>(val value: T, val tv: PairedTv) : Session<T>
        data class Refused(val outcome: TvAppOutcome) : Session<Nothing>
    }

    private sealed interface Power {
        /** On; [sentence] when it was switched on for this order, [tv] with a hardware address learned on the way. */
        data class On(val tv: PairedTv, val sentence: String?) : Power
        data class Failed(val outcome: TvAppOutcome) : Power
    }

    private sealed interface Read {
        data class Done(val tv: PairedTv) : Read
        data class Failed(val outcome: TvAppOutcome) : Read
    }

    /** An app looked up in the list: [tv] with the list as read now, [problem] when the list could not be read at all. */
    private data class Lookup(val tv: PairedTv, val match: TvAppMatch, val problem: TvAppOutcome?)

    /** RUNNING: running, the set says nothing about visibility; BEHIND: running, but the set reports it not visible. */
    private enum class Seen { FRONT, RUNNING, BEHIND, HIDDEN, SILENT }

    private enum class Typing { CONFIRMED, SENT, NO_KEYBOARD, HIDDEN, REFUSED, BROKEN }

    private sealed interface Front {
        data class App(val name: String) : Front
        /** The television answered for its apps; none of them is in front (the programme or an input, probably). */
        data object Other : Front
        /** None of the [reported] apps whose state it gave is in front, but not every app of its own list was asked. */
        data class NotAll(val reported: Int) : Front
        /** The television says nothing about its apps. */
        data object Unknown : Front
    }

    // ---- questions ----------------------------------------------------------------------------------------------

    /** Reads the television's apps now and names them. */
    fun readApps(tv: PairedTv): TvAppOutcome = guarded(tv) {
        if (!hasApps(tv)) return@guarded TvAppOutcome(noApps(tv), false)
        when (val read = inventory(tv)) {
            is Read.Failed -> read.outcome
            is Read.Done -> TvAppOutcome(TvApps.listing(read.tv.apps, read.tv.appsSource, LABEL),
                read.tv.apps.isNotEmpty() || read.tv.appsSource == TvAppSource.LISTED, read.tv.takeIf { it != tv })
        }
    }

    /**
     * The apps right after a pairing, read quietly: the television as it was when nothing could be read. A Samsung
     * set that gave no token would ask its viewer again on the next connection; its list waits for the first app order.
     */
    fun learnApps(tv: PairedTv): PairedTv {
        if (!hasApps(tv) || (tv.adapter == HomeAdapter.SAMSUNG_TIZEN && tv.secret == null)) return tv
        return try {
            (inventory(tv) as? Read.Done)?.tv ?: tv
        } catch (_: IOException) {
            tv
        }
    }

    /** Which app is in front, where the television says it; a television that is off is not switched on for it. */
    fun foreground(tv: PairedTv): TvAppOutcome = guarded(tv) {
        when (tv.adapter) {
            HomeAdapter.SAMSUNG_TIZEN -> {
                val info = control.samsungInfo(tv.address)
                when {
                    info == null -> TvAppOutcome(SILENT_TV, false)
                    info.powerState == "standby" -> TvAppOutcome("Der Fernseher ist aus.", true)
                    else -> frontSentence(samsungFront(tv), false)
                }
            }
            HomeAdapter.LG_WEBOS -> when (val session = lgSession(tv) { socket -> lgFront(tv, socket) }) {
                is Session.Refused -> session.outcome
                is Session.Open -> frontSentence(session.value, false)
            }
            else -> TvAppOutcome(noApps(tv), false)
        }
    }

    /**
     * „Was kannst du am Fernseher?“: what is true now (on or off, the app in front where the television says it) and
     * what this lane can do with it, in two or three sentences.
     */
    fun abilities(tv: PairedTv): TvAppOutcome {
        val state = try {
            when (tv.adapter) {
                HomeAdapter.SAMSUNG_TIZEN -> {
                    val info = control.samsungInfo(tv.address)
                    when {
                        info == null -> SILENT_TV
                        info.powerState == "standby" -> "Der Fernseher ist aus."
                        else -> frontSentence(samsungFront(tv), true).sentence
                    }
                }
                HomeAdapter.LG_WEBOS -> when (val session = lgSession(tv) { socket -> lgFront(tv, socket) }) {
                    is Session.Refused -> session.outcome.sentence
                    is Session.Open -> frontSentence(session.value, true).sentence
                }
                else -> null
            }
        } catch (error: IOException) {
            if (error is CertificateChangedException) HomeTvControl.CERTIFICATE_CHANGED
            else if (error is NoWlanException) HomeTvControl.NO_WLAN else SILENT_TV
        }
        return TvAppOutcome(listOfNotNull(state, abilityText(tv)).joinToString(" "), true)
    }

    // ---- orders -------------------------------------------------------------------------------------------------

    /**
     * Opens the app the owner named, resolved in the television's own list – read again first when it is missing, or
     * older than [RECHECK_MS] and without the name. Several fitting apps are a question, none is said as such.
     */
    fun open(tv: PairedTv, spoken: String): TvAppOutcome = guarded(tv) {
        if (!hasApps(tv)) return@guarded TvAppOutcome(noApps(tv), false)
        val on = when (val power = switchOn(tv)) {
            is Power.Failed -> return@guarded power.outcome
            is Power.On -> power
        }
        val lookup = find(on.tv, spoken)
        lookup.problem?.let { return@guarded finish(tv, lookup.tv, on.sentence, it) }
        val outcome = when (val match = lookup.match) {
            is TvAppMatch.Found -> launch(lookup.tv, match.app, on.sentence != null)
            is TvAppMatch.Ambiguous -> TvAppOutcome(TvApps.question(match.apps), false, choices = match.apps)
            TvAppMatch.None -> TvAppOutcome(missing(spoken, lookup.tv), false)
        }
        finish(tv, lookup.tv, on.sentence, outcome)
    }

    /** Opens [app], the one the owner chose among several. */
    fun openChosen(tv: PairedTv, app: TvApp): TvAppOutcome = guarded(tv) {
        if (!hasApps(tv)) return@guarded TvAppOutcome(noApps(tv), false)
        val on = when (val power = switchOn(tv)) {
            is Power.Failed -> return@guarded power.outcome
            is Power.On -> power
        }
        finish(tv, on.tv, on.sentence, launch(on.tv, app, on.sentence != null))
    }

    /**
     * Starts the YouTube video [video] on the television. Samsung: DIAL, the way LG's open SDK starts YouTube on other
     * makers' sets (not documented by Samsung: am Gerät zu bestätigen); where the set offers no DIAL or refuses, YouTube
     * is opened from its own list and the owner is told that the video itself did not start. LG: YouTube launched with
     * the video as its content (the SDK's `launchYouTube`).
     */
    fun playVideo(tv: PairedTv, video: MediaReference.YouTubeVideo): TvAppOutcome = guarded(tv) {
        if (!hasApps(tv)) return@guarded TvAppOutcome(noApps(tv), false)
        val on = when (val power = switchOn(tv)) {
            is Power.Failed -> return@guarded power.outcome
            is Power.On -> power
        }
        val outcome = if (tv.adapter == HomeAdapter.SAMSUNG_TIZEN) samsungVideo(on.tv, video, on.sentence != null)
            else lgVideo(on.tv, video)
        finish(tv, on.tv, on.sentence, outcome)
    }

    /**
     * Waits up to [waitMillis] for the television's keyboard and types [text] into it once, without confirming it.
     * Nothing is switched on and nothing is opened for it: the owner opens the search himself.
     */
    fun type(tv: PairedTv, text: String, waitMillis: Long = KEYBOARD_WAIT_MS): TvAppOutcome = guarded(tv) {
        TvTyping.refusal(text)?.let { return@guarded TvAppOutcome(it, false) }
        when (tv.adapter) {
            HomeAdapter.SAMSUNG_TIZEN -> when (val session = samsungSession(tv) { socket, _ -> samsungType(socket, text, waitMillis) }) {
                is Session.Refused -> session.outcome
                is Session.Open -> typed(session.value, text).copy(updated = session.tv.takeIf { it != tv })
            }
            HomeAdapter.LG_WEBOS -> when (val session = lgSession(tv) { socket -> lgType(socket, text, waitMillis) }) {
                is Session.Refused -> session.outcome
                is Session.Open -> typed(session.value, text)
            }
            else -> TvAppOutcome(noApps(tv), false)
        }
    }

    // ---- the app list -------------------------------------------------------------------------------------------

    private fun inventory(tv: PairedTv): Read = when (tv.adapter) {
        HomeAdapter.SAMSUNG_TIZEN -> samsungInventory(tv)
        HomeAdapter.LG_WEBOS -> lgInventory(tv)
        else -> Read.Failed(TvAppOutcome(noApps(tv), false))
    }

    /** [spoken] in the television's list; the list is read again first when it is missing or old and lacks the name. */
    private fun find(tv: PairedTv, spoken: String): Lookup {
        val match = TvApps.resolve(spoken, tv.apps)
        if (match != TvAppMatch.None || fresh(tv, wallClock(), RECHECK_MS)) return Lookup(tv, match, null)
        return when (val read = inventory(tv)) {
            is Read.Failed -> Lookup(tv, match, read.outcome.takeIf { tv.apps.isEmpty() })
            is Read.Done -> Lookup(read.tv, TvApps.resolve(spoken, read.tv.apps), null)
        }
    }

    /**
     * Samsung: the list the set gives on its remote channel (`ed.installedApp.get`); newer sets ignore that request, so
     * then the catalogue's identifiers are asked one by one at the set's REST address and only the apps it answers for
     * with their own name are kept ([TvAppSource.CONFIRMED]). An identifier is never launched without that answer.
     */
    private fun samsungInventory(tv: PairedTv): Read {
        val session = samsungSession(tv) { socket, _ ->
            if (!socket.send(SamsungTvMessages.installedApps())) emptyList<TvApp>()
            else (awaitSamsung(socket, APPS_WAIT_MS) { it is SamsungEvent.Apps } as? SamsungEvent.Apps)?.apps.orEmpty()
        }
        val (listed, now) = when (session) {
            is Session.Refused -> return Read.Failed(session.outcome)
            is Session.Open -> session.value to session.tv
        }
        if (listed.isNotEmpty()) return Read.Done(now.copy(apps = listed, appsAt = wallClock(), appsSource = TvAppSource.LISTED))
        val confirmed = probe(now)
        return Read.Done(now.copy(apps = confirmed, appsAt = wallClock(),
            appsSource = if (confirmed.isEmpty()) TvAppSource.NONE else TvAppSource.CONFIRMED))
    }

    /** The catalogue's Samsung identifiers, asked one by one (GET only); stops at once when the REST address is silent. */
    private fun probe(tv: PairedTv): List<TvApp> {
        val found = ArrayList<TvApp>()
        for (entry in TvApps.CATALOGUE) {
            for (id in entry.samsungIds) {
                val state = try {
                    appState(tv, id)
                } catch (error: IOException) {
                    if (error is NoWlanException) throw error
                    return found
                }
                if (state != null) {
                    found += state.app
                    break
                }
            }
        }
        return found
    }

    private fun lgInventory(tv: PairedTv): Read =
        when (val session = lgSession(tv) { socket -> control.lgRequest(socket, ID_APPS, LgWebOsMessages.launchPoints(ID_APPS)) }) {
            is Session.Refused -> Read.Failed(session.outcome)
            is Session.Open -> session.value?.let { payload ->
                Read.Done(tv.copy(apps = LgWebOsMessages.apps(payload), appsAt = wallClock(), appsSource = TvAppSource.LISTED))
            } ?: Read.Failed(TvAppOutcome("Der LG-Fernseher gibt mir seine App-Liste nicht.", false))
        }

    /** One app's REST state on a Samsung set: null when the set does not know the app; throws when it does not answer. */
    private fun appState(tv: PairedTv, id: String): SamsungAppState? {
        val response = net.http(tv.address, SamsungTvMessages.REST_PORT, "GET", SamsungTvMessages.appPath(id), REST_TIMEOUT_MS)
        return if (response.ok) SamsungTvMessages.appState(response.body, id) else null
    }

    // ---- launching ----------------------------------------------------------------------------------------------

    private fun launch(tv: PairedTv, app: TvApp, woken: Boolean): TvAppOutcome =
        if (tv.adapter == HomeAdapter.SAMSUNG_TIZEN) samsungLaunch(tv, app, woken)
        else lgLaunch(tv, app, null, "${app.name} ist offen.", inFront = true)

    private fun samsungLaunch(tv: PairedTv, app: TvApp, woken: Boolean): TvAppOutcome {
        val session = retried(if (woken) SOCKET_TRIES else 1) {
            samsungSession(tv) { socket, _ ->
                if (!socket.send(SamsungTvMessages.launch(app))) null
                else awaitSamsung(socket, LAUNCH_WAIT_MS) { it is SamsungEvent.Launch || it is SamsungEvent.Error }
                    ?: SamsungEvent.Ignored
            }
        }
        val (reply, now) = when (session) {
            is Session.Refused -> return session.outcome
            is Session.Open -> session.value to session.tv
        }
        val updated = now.takeIf { it != tv }
        if (reply == null) return TvAppOutcome(HomeTvControl.BROKEN, false, updated)
        if (reply is SamsungEvent.Error) {
            return TvAppOutcome("Der Fernseher hat den Start von ${app.name} abgelehnt: ${reply.message}.", false, updated)
        }
        val accepted = (reply as? SamsungEvent.Launch)?.code == LAUNCH_ACCEPTED
        return when (seen(now, app)) {
            Seen.FRONT -> TvAppOutcome("${app.name} ist offen.", true, updated, started = app)
            Seen.RUNNING -> TvAppOutcome("${app.name} läuft am Fernseher.", true, updated, started = app)
            Seen.BEHIND -> TvAppOutcome("${app.name} läuft am Fernseher, er meldet die App aber nicht vorne.", true, updated,
                started = app)
            Seen.HIDDEN -> TvAppOutcome("Den Start von ${app.name} habe ich geschickt, aber der Fernseher meldet die App " +
                "nicht als geöffnet.", false, updated)
            Seen.SILENT -> if (accepted) TvAppOutcome("Der Fernseher hat den Start von ${app.name} angenommen.", true, updated, started = app)
                else TvAppOutcome("Den Start von ${app.name} habe ich an den Fernseher geschickt; ob die App läuft, meldet er " +
                    "mir nicht.", false, updated, started = app)
        }
    }

    /** What the set's REST address says about [app] after its launch, checked a few times a second apart. */
    private fun seen(tv: PairedTv, app: TvApp): Seen {
        var known = false
        var running = false
        for (check in 0 until VISIBLE_CHECKS) {
            if (check > 0) net.pause(CHECK_GAP_MS)
            val state = try {
                appState(tv, app.id)
            } catch (error: IOException) {
                if (error is NoWlanException) throw error
                null
            }
            if (state == null) {
                if (known) continue else return Seen.SILENT
            }
            known = true
            if (state.visible == true) return Seen.FRONT
            // Sets without the field report only whether the app runs.
            if (state.visible == null && state.running) return Seen.RUNNING
            running = state.running
        }
        // Running, but reported not visible on every check: started, not in front.
        return if (running) Seen.BEHIND else Seen.HIDDEN
    }

    /**
     * Launches [app] on an LG set. [done] is said once the set took the launch – with [inFront] only when it then also
     * reports the app in front (`getForegroundAppInfo`, asked a few times a second apart); otherwise the launch is said
     * as accepted, which is all the set confirmed.
     */
    private fun lgLaunch(tv: PairedTv, app: TvApp, contentId: String?, done: String, inFront: Boolean = false): TvAppOutcome =
        when (val session = lgSession(tv) { socket ->
            val taken = control.lgRequest(socket, ID_LAUNCH, LgWebOsMessages.launch(ID_LAUNCH, app.id, contentId)) != null
            taken to (taken && inFront && lgShows(socket, app))
        }) {
            is Session.Refused -> session.outcome
            is Session.Open -> {
                val (taken, shown) = session.value
                when {
                    !taken -> TvAppOutcome("Der Fernseher hat den Start von ${app.name} nicht angenommen.", false)
                    shown || !inFront -> TvAppOutcome(done, true, started = app)
                    else -> TvAppOutcome("Der Fernseher hat den Start von ${app.name} angenommen.", true, started = app)
                }
            }
        }

    /** true once the LG set reports [app] in front; false when it reports another or does not answer the question. */
    private fun lgShows(socket: HomeSocket, app: TvApp): Boolean {
        for (check in 0 until LG_FRONT_CHECKS) {
            if (check > 0) net.pause(CHECK_GAP_MS)
            val id = ID_SHOWN + check
            val payload = control.lgRequest(socket, id, LgWebOsMessages.foregroundApp(id)) ?: return false
            if (LgWebOsMessages.foregroundAppId(payload) == app.id) return true
        }
        return false
    }

    private fun samsungVideo(tv: PairedTv, video: MediaReference.YouTubeVideo, woken: Boolean): TvAppOutcome {
        val status = dial(tv, video)
        if (status != null && DialMessages.started(status)) return TvAppOutcome(VIDEO_TAKEN, true)
        val note = if (status == null) "Ein Video direkt starten lässt dieser Fernseher von mir nicht zu."
            else "Der Fernseher hat das Video nicht angenommen (Antwort $status)."
        val lookup = find(tv, YOUTUBE)
        lookup.problem?.let { return it.copy(sentence = "$note ${it.sentence}") }
        val youtube = (lookup.match as? TvAppMatch.Found)?.app
            ?: return TvAppOutcome("$note YouTube finde ich am Fernseher nicht.", false, lookup.tv.takeIf { it != tv })
        val opened = samsungLaunch(lookup.tv, youtube, woken)
        val hint = if (opened.started != null) " Such das Video dort bitte selbst." else ""
        return opened.copy(sentence = "$note ${opened.sentence}$hint", updated = (opened.updated ?: lookup.tv).takeIf { it != tv })
    }

    private fun lgVideo(tv: PairedTv, video: MediaReference.YouTubeVideo): TvAppOutcome {
        val lookup = find(tv, YOUTUBE)
        val youtube = (lookup.match as? TvAppMatch.Found)?.app
            // Without any list, the identifier LG's SDK launches YouTube with.
            ?: if (lookup.tv.apps.isEmpty()) TvApp(LG_YOUTUBE, YOUTUBE)
            else return TvAppOutcome("YouTube finde ich am Fernseher nicht.", false, lookup.tv.takeIf { it != tv })
        val outcome = lgLaunch(lookup.tv, youtube, DialMessages.youTubeContentId(video, pairingCode()), VIDEO_TAKEN)
        return outcome.copy(updated = lookup.tv.takeIf { it != tv })
    }

    /**
     * DIAL: the set's DIAL description (found by SSDP, only on the set's own address), its Application-URL, then one
     * POST that starts YouTube with the video. The answer's status; null when the set offers no DIAL.
     */
    private fun dial(tv: PairedTv, video: MediaReference.YouTubeVideo): Int? {
        val answers = net.search(listOf(DialMessages.TARGET), DIAL_WINDOW_MS)
            .filter { it.target == DialMessages.TARGET && it.address == tv.address && !it.location.secure }
            .distinctBy { it.location }
        for (answer in answers.take(2)) {
            val description = try {
                net.http(tv.address, answer.location.port, "GET", answer.location.path, DIAL_TIMEOUT_MS)
            } catch (error: IOException) {
                if (error is NoWlanException) throw error
                continue
            }
            if (!description.ok) continue
            val root = DialMessages.applicationUrl(description.headers[DialMessages.HEADER], tv.address) ?: continue
            return try {
                net.http(tv.address, root.port, "POST", DialMessages.appPath(root, DialMessages.YOUTUBE), DIAL_TIMEOUT_MS,
                    DialMessages.youTubeBody(video, pairingCode()), DialMessages.CONTENT_TYPE).status
            } catch (error: IOException) {
                if (error is NoWlanException) throw error
                null
            }
        }
        return null
    }

    // ---- typing -------------------------------------------------------------------------------------------------

    private fun samsungType(socket: HomeSocket, text: String, waitMillis: Long): Typing = when {
        awaitSamsung(socket, waitMillis) { it is SamsungEvent.Keyboard && it.open } == null -> Typing.NO_KEYBOARD
        // The library sends this broadcast before the first text („Some TVs require this“).
        socket.send(SamsungTvMessages.textReceived()) && socket.send(SamsungTvMessages.inputString(text)) -> Typing.SENT
        else -> Typing.BROKEN
    }

    private fun lgType(socket: HomeSocket, text: String, waitMillis: Long): Typing {
        if (!socket.send(LgWebOsMessages.keyboard(ID_KEYBOARD))) return Typing.BROKEN
        val field = awaitLgField(socket, waitMillis) ?: return Typing.NO_KEYBOARD
        if (field.hidden) return Typing.HIDDEN
        return if (control.lgRequest(socket, ID_TEXT, LgWebOsMessages.insertText(ID_TEXT, text)) != null) Typing.CONFIRMED
            else Typing.REFUSED
    }

    /** The first keyboard state with a focused field on the subscription; null when none came in [waitMillis]. */
    private fun awaitLgField(socket: HomeSocket, waitMillis: Long): LgKeyboard? {
        val id = ID_KEYBOARD.toString()
        val end = System.nanoTime() + waitMillis * 1_000_000L
        while (true) {
            val left = (end - System.nanoTime()) / 1_000_000L
            if (left <= 0) return null
            val message = socket.receive(left) as? HomeSocketEvent.Text ?: return null
            when (val reply = LgWebOsMessages.reply(message.text)) {
                is LgReply.Response -> if (reply.id == id && reply.accepted) {
                    LgWebOsMessages.keyboardState(reply.payload)?.takeIf { it.focused }?.let { return it }
                }
                is LgReply.Error -> if (reply.id == id) return null
                else -> Unit
            }
        }
    }

    private fun typed(result: Typing, text: String): TvAppOutcome = when (result) {
        Typing.CONFIRMED -> TvAppOutcome("„$text“ steht im Eingabefeld am Fernseher. $YOURS", true)
        Typing.SENT -> TvAppOutcome("Ich habe „$text“ in das offene Eingabefeld am Fernseher geschickt; bestätigt hat er es " +
            "nicht. $YOURS", true)
        Typing.NO_KEYBOARD -> TvAppOutcome("Die Tastatur am Fernseher hat sich nicht gemeldet; ich habe nichts eingetippt. " +
            "Sag „Tipp $text ein“ und öffne dann die Suche – sobald die Tastatur aufgeht, tippe ich.", false)
        Typing.HIDDEN -> TvAppOutcome("Das offene Feld am Fernseher ist ein Passwort- oder PIN-Feld; dort tippe ich nichts ein.", false)
        Typing.REFUSED -> TvAppOutcome("Der Fernseher hat den Text nicht angenommen.", false)
        Typing.BROKEN -> TvAppOutcome(HomeTvControl.BROKEN, false)
    }

    // ---- state --------------------------------------------------------------------------------------------------

    /**
     * The app in front on a Samsung set that is on: its REST state of the known apps, at most [RUNNING_CHECKS] asked.
     * „None of its apps“ is said only when every app of the set's own list was asked; otherwise how many were.
     */
    private fun samsungFront(tv: PairedTv): Front {
        val ids = (tv.apps.sortedBy { if (TvApps.entry(it.name) != null) 0 else 1 }.map { it.id } +
            TvApps.CATALOGUE.flatMap { it.samsungIds }).distinct().take(RUNNING_CHECKS)
        val asked = HashSet<String>()
        var answered = 0
        for (id in ids) {
            val state = try {
                appState(tv, id)
            } catch (error: IOException) {
                if (error is NoWlanException) throw error
                break
            }
            asked += id
            if (state == null) continue
            answered++
            if (state.visible == true) return Front.App(state.app.name)
        }
        return when {
            answered == 0 -> Front.Unknown
            tv.apps.any { it.id !in asked } -> Front.NotAll(answered)
            else -> Front.Other
        }
    }

    private fun lgFront(tv: PairedTv, socket: HomeSocket): Front {
        val id = control.lgRequest(socket, ID_FRONT, LgWebOsMessages.foregroundApp(ID_FRONT))
            ?.let(LgWebOsMessages::foregroundAppId) ?: return Front.Unknown
        return tv.apps.firstOrNull { it.id == id }?.let { Front.App(it.name) } ?: Front.Other
    }

    private fun frontSentence(front: Front, withPower: Boolean): TvAppOutcome {
        val on = if (withPower) "Der Fernseher ist an" else null
        return when (front) {
            is Front.App -> TvAppOutcome(if (on != null) "$on; vorne ist gerade ${front.name}." else "Vorne ist gerade ${front.name}.", true)
            Front.Other -> TvAppOutcome(listOfNotNull(on?.let { "$it." }, "Vorne ist keine der Apps, die ich von ihm kenne – " +
                "vermutlich das Fernsehprogramm oder ein Eingang.").joinToString(" "), true)
            is Front.NotAll -> TvAppOutcome(listOfNotNull(on?.let { "$it." }, (if (front.reported == 1) "Die eine App, deren " +
                "Zustand er mir gemeldet hat, ist nicht vorne" else "Keine der ${front.reported} Apps, deren Zustand er mir " +
                "gemeldet hat, ist vorne") + "; alle frage ich nicht einzeln ab.").joinToString(" "), true)
            Front.Unknown -> TvAppOutcome(if (on != null) "$on." else "Welche App vorne ist, meldet dieser Fernseher nicht.", on != null)
        }
    }

    // ---- connections and power ------------------------------------------------------------------------------------

    /**
     * One authorised connection to a Samsung set's remote channel with the stored token; [work] runs once the set
     * accepted it, with the television as it is now (a token handed out on this connection is kept).
     */
    private fun <T> samsungSession(tv: PairedTv, work: (HomeSocket, PairedTv) -> T): Session<T> {
        val token = tv.secret?.takeIf(SamsungTvMessages::validToken)
        net.openSocket(SamsungTvMessages.remoteUrl(tv.address, token), tv.address, tv.pin, HomeTvControl.CONNECT_TIMEOUT_MS).use { socket ->
            return when (val event = control.awaitSamsung(socket, HomeTvControl.CONNECT_WAIT_MS)) {
                is SamsungEvent.Connected -> {
                    val now = event.token?.takeIf { it != tv.secret }?.let { tv.copy(secret = it) } ?: tv
                    Session.Open(work(socket, now), now)
                }
                SamsungEvent.Unauthorized -> Session.Refused(TvAppOutcome(HomeTvControl.SAMSUNG_REFUSED, false, pairingLost = true))
                is SamsungEvent.Error -> Session.Refused(TvAppOutcome("Der Fernseher meldet einen Fehler: ${event.message}.", false))
                else -> Session.Refused(TvAppOutcome(HomeTvControl.SAMSUNG_UNCONFIRMED, false))
            }
        }
    }

    /** One registered LG session with the stored client key; [work] runs once the television accepted it. */
    private fun <T> lgSession(tv: PairedTv, work: (HomeSocket) -> T): Session<T> {
        val key = tv.secret ?: return Session.Refused(TvAppOutcome(HomeTvControl.LG_UNPAIRED, false, pairingLost = true))
        net.openSocket(LgWebOsMessages.socketUrl(tv.address), tv.address, tv.pin, HomeTvControl.CONNECT_TIMEOUT_MS).use { socket ->
            if (!socket.send(LgWebOsMessages.register(1, key))) return Session.Refused(TvAppOutcome(HomeTvControl.BROKEN, false))
            return when (control.awaitLgRegistration(socket)) {
                null -> Session.Refused(TvAppOutcome(HomeTvControl.LG_UNREGISTERED, false))
                false -> Session.Refused(TvAppOutcome(HomeTvControl.LG_NEW_PAIRING, false, pairingLost = true))
                true -> Session.Open(work(socket), tv)
            }
        }
    }

    /** The first event [wanted] takes within [waitMillis]; null when none came or the connection ended. */
    private fun awaitSamsung(socket: HomeSocket, waitMillis: Long, wanted: (SamsungEvent) -> Boolean): SamsungEvent? {
        val end = System.nanoTime() + waitMillis * 1_000_000L
        while (true) {
            val left = (end - System.nanoTime()) / 1_000_000L
            if (left <= 0) return null
            val message = socket.receive(left) as? HomeSocketEvent.Text ?: return null
            val event = SamsungTvMessages.event(message.text)
            if (wanted(event)) return event
        }
    }

    private fun switchOn(tv: PairedTv): Power = when (tv.adapter) {
        HomeAdapter.SAMSUNG_TIZEN -> samsungAwake(tv)
        HomeAdapter.LG_WEBOS -> lgAwake(tv)
        else -> Power.On(tv, null)
    }

    /**
     * A Samsung set is on when its REST address says so. Where that address is silent, the remote channel decides (some
     * sets keep it closed); only a set that answers neither, or reports standby, is woken through [HomeTvControl].
     */
    private fun samsungAwake(tv: PairedTv): Power {
        val info = control.samsungInfo(tv.address)
        if (info != null && info.powerState != "standby") return Power.On(tv, null)
        if (info == null) {
            val probe = try {
                samsungSession(tv) { _, now -> now }
            } catch (error: IOException) {
                if (error is NoWlanException || error is CertificateChangedException) throw error
                null
            }
            when (probe) {
                is Session.Open -> return Power.On(probe.value, null)
                is Session.Refused -> return Power.Failed(probe.outcome)
                null -> Unit
            }
        }
        val power = control.run(tv, HomeCommand.PowerOn)
        if (power.sent) return Power.On(power.updated ?: tv, power.sentence)
        val sentence = listOfNotNull(SILENT_TV.takeIf { info == null }, power.sentence).joinToString(" ")
        return Power.Failed(TvAppOutcome(sentence, false, power.updated, pairingLost = power.pairingLost))
    }

    /** An LG set is on when its socket answers; otherwise it is woken with the stored hardware address and asked again. */
    private fun lgAwake(tv: PairedTv): Power {
        fun reach(sentence: String?): Power? = try {
            when (val session = lgSession(tv) { }) {
                is Session.Open -> Power.On(tv, sentence)
                is Session.Refused -> Power.Failed(session.outcome)
            }
        } catch (error: IOException) {
            if (error is NoWlanException || error is CertificateChangedException) throw error
            null
        }
        reach(null)?.let { return it }
        val hardware = WakeOnLan.hardwareAddress(tv.mac)
            ?: return Power.Failed(TvAppOutcome("Der LG-Fernseher antwortet nicht – er ist wohl aus. ${HomeTvControl.NEEDS_MAC}", false))
        net.wake(WakeOnLan.magicPacket(hardware), tv.address)
        repeat(LG_WAKE_CHECKS) {
            net.pause(RETRY_GAP_MS)
            reach("Ich habe den Fernseher eingeschaltet.")?.let { return it }
        }
        return Power.Failed(TvAppOutcome("Ich habe das Aufweck-Signal geschickt, aber der LG-Fernseher hat sich nicht " +
            "gemeldet. Am Fernseher muss das Einschalten über das Netzwerk erlaubt sein.", false))
    }

    /** [work] again after a short pause while a television that was just woken opens its channel. */
    private fun <T> retried(tries: Int, work: () -> T): T {
        var left = tries
        while (true) {
            try {
                return work()
            } catch (error: IOException) {
                if (error is NoWlanException || error is CertificateChangedException || --left <= 0) throw error
                net.pause(RETRY_GAP_MS)
            }
        }
    }

    private fun guarded(tv: PairedTv, work: () -> TvAppOutcome): TvAppOutcome = try {
        work()
    } catch (error: IOException) {
        val (sentence, lost) = HomeTvControl.trouble(tv, error)
        TvAppOutcome(sentence, false, pairingLost = lost)
    }

    /** [outcome] after [current] was reached from [original]: the power sentence first, everything learned kept. */
    private fun finish(original: PairedTv, current: PairedTv, power: String?, outcome: TvAppOutcome): TvAppOutcome {
        val latest = outcome.updated ?: current
        return outcome.copy(sentence = listOfNotNull(power, outcome.sentence).joinToString(" "),
            updated = latest.takeIf { it != original })
    }

    private fun missing(spoken: String, tv: PairedTv): String {
        val name = TvApps.entry(spoken)?.name ?: HomeDeviceCatalog.plain(TvApps.spokenName(spoken), TvApps.MAX_SPOKEN)
        val names = TvApps.names(tv.apps)
        return when {
            tv.apps.isEmpty() -> "„$name“ finde ich am Fernseher nicht; er gibt mir keine App-Liste und hat mir keine " +
                "bekannte App bestätigt."
            tv.appsSource == TvAppSource.CONFIRMED -> "„$name“ hat mir der Fernseher nicht bestätigt; seine vollständige " +
                "App-Liste gibt er nicht heraus. Bestätigt sind: $names."
            else -> "„$name“ steht nicht in der App-Liste des Fernsehers. Er hat: $names."
        }
    }

    companion object {
        /** HA waits 3 s for the list, the library up to 10 × 1 s; newer sets never answer. */
        const val APPS_WAIT_MS = 6_000L
        const val LAUNCH_WAIT_MS = 4_000L
        /** The library's fixture of the launch answer carries 200. */
        const val LAUNCH_ACCEPTED = 200
        const val VISIBLE_CHECKS = 6
        const val CHECK_GAP_MS = 1_000L
        const val REST_TIMEOUT_MS = 1_500
        /** How long the owner has to open the search after the app is open. */
        const val KEYBOARD_WAIT_MS = 40_000L
        const val SOCKET_TRIES = 3
        const val RETRY_GAP_MS = 2_000L
        const val LG_WAKE_CHECKS = 5
        /** How often an LG set is asked for the app in front after a launch, [CHECK_GAP_MS] apart. */
        const val LG_FRONT_CHECKS = 4
        const val RUNNING_CHECKS = 30
        const val DIAL_WINDOW_MS = 2_000L
        const val DIAL_TIMEOUT_MS = 3_000
        /** A list younger than this is not read again before an app is called missing. */
        const val RECHECK_MS = 10 * 60_000L
        /** „Welche Apps hat der Fernseher?“ reads the list again when it is older than this. */
        const val LIST_MAX_AGE_MS = 24 * 60 * 60_000L
        const val LABEL = "Fernseher"
        const val YOUTUBE = "YouTube"
        /** YouTube on webOS in LG's SDK (`launchYouTube`); used only when the television gave no list at all. */
        const val LG_YOUTUBE = "youtube.leanback.v4"
        const val VIDEO_TAKEN = "YouTube am Fernseher hat das Video angenommen."
        const val SILENT_TV = "Der Fernseher antwortet gerade nicht – er ist wohl aus."
        /** „Öffne die Suche am Fernseher“: no interface here opens the search inside an app. */
        const val SEARCH_SELF = "Die Suche in einer App kann ich über die Verbindung zum Fernseher nicht öffnen. Sag mir " +
            "zuerst, was ich eintippen soll – zum Beispiel „Tipp Inception ein“ –, und öffne dann die Suche mit der " +
            "Fernbedienung; sobald die Tastatur aufgeht, tippe ich."
        private const val YOURS = "Auswählen und abspielen machst du – Käufe, Leihen, Profile und Anmeldungen bestätige ich nie."
        private const val ID_APPS = 20
        private const val ID_LAUNCH = 21
        private const val ID_FRONT = 22
        private const val ID_KEYBOARD = 30
        private const val ID_TEXT = 31
        /** The app in front after a launch: one id per check (40 to 43). */
        private const val ID_SHOWN = 40

        /** Samsung and LG have apps over these interfaces; Sony's Simple IP control has none. */
        fun hasApps(tv: PairedTv): Boolean = tv.adapter == HomeAdapter.SAMSUNG_TIZEN || tv.adapter == HomeAdapter.LG_WEBOS

        fun noApps(tv: PairedTv): String = "Beim ${tv.adapter.label}-Fernseher kann ich keine Apps lesen oder öffnen; seine " +
            "einfache IP-Steuerung kennt nur Ein, Aus, Lautstärke, Sender und Eingänge."

        /** true when the stored list was read less than [maxAge] ago (wall clock). */
        fun fresh(tv: PairedTv, now: Long, maxAge: Long): Boolean = tv.appsAt > 0L && now - tv.appsAt in 0..maxAge

        /** What this lane can do with [tv] (null: no television paired), without its current state. */
        fun abilityText(tv: PairedTv?): String = when {
            tv == null -> "Ich bin noch mit keinem Fernseher gekoppelt. Nach der Kopplung schalte ich ihn ein und aus und " +
                "steuere Lautstärke und Sender; bei Samsung und LG öffne ich auch Apps und tippe Suchbegriffe ein. Sag „Koppel " +
                "den Fernseher“."
            !hasApps(tv) -> "Beim ${tv.adapter.label}-Fernseher schalte ich ein und aus und steuere Lautstärke, Sender und " +
                "HDMI-Eingang; Apps kann ich über seine einfache IP-Steuerung nicht öffnen."
            else -> {
                val count = tv.apps.distinctBy { TvApps.key(it.name) }.size
                val apps = if (count > 0) "eine seiner $count Apps öffnen" else "Apps öffnen"
                "Ich kann ihn ein- und ausschalten, Lautstärke und Sender steuern, $apps und YouTube-Videos aus einem Link " +
                    "starten. Die Suche in einer App öffnest du selbst; sobald seine Tastatur aufgeht, tippe ich den Titel " +
                    "ein – auswählen, abspielen und Käufe bleiben bei dir."
            }
        }
    }
}
