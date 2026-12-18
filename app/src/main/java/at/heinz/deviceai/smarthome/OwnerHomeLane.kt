package at.heinz.deviceai.smarthome

import at.heinz.deviceai.briefing.ContinuumNextSteps
import at.heinz.deviceai.cognitive.OwnerAppLookupIntent
import at.heinz.deviceai.lanes.OwnerAreaHost
import at.heinz.deviceai.lanes.OwnerAreaLane
import at.heinz.deviceai.understanding.OwnerIntentLane
import java.util.Locale
import java.util.concurrent.CancellationException

/** A television the owner may pair: found in the WLAN or named by him with its address. */
internal data class HomePairTarget(val adapter: HomeAdapter, val address: LocalIpv4, val name: String, val mac: String?) {
    val label: String get() = televisionLabel(adapter, name, address)
}

/**
 * Zuhause (DEVICE_HOME): devices in the WLAN and the television by voice – „Such meine Geräte im WLAN“, „Schalte den
 * Fernseher ein“, „Sender 4“, „lauter“ right after a television order, „Koppel den Fernseher“ – and the television's
 * apps: „Welche Apps hat der Fernseher?“, „Öffne Netflix am Fernseher“, „Such Inception auf Netflix am Fernseher“,
 * „Spiel <YouTube-Link> am Fernseher“, „Was kannst du am Fernseher?“ ([TvWishes], [HomeTvAppControl]).
 *
 * Recogniser ([accepts]) pure and fail closed: a wish of [HomeWishes], a television order of [HomeCommandParser] that
 * names the television or a station number; a bare switching phrase („schalte auf 4“) only once a television is paired;
 * a follow-up („lauter“, „auf 5“, „Tipp Inception ein“) only shortly after this lane's own television order; a station
 * by name only when it is in the paired television's own list or the television is named – and a name that is only ever
 * an app („Schalte den Fernseher auf Netflix“) opens the app. An app sentence needs the television as the place („am
 * Fernseher“, „auf dem TV“; „im Fernsehen“ is the programme); without it the sentence stays with the media and phone
 * lanes. Questions are not orders, except this lane's own („Welche Geräte sind im WLAN?“, „Welche Apps hat der Fernseher?“).
 *
 * Consent: before the FIRST pairing with a television the owner is asked („Soll ich mich mit ihm koppeln?“) and
 * confirms once more at the television itself; afterwards orders go directly – a harmless effect at home (board 076),
 * opening an app as well. Several fitting apps are a question first („Welche meinst du: …?“). Nothing ever confirms a
 * purchase, a rental, a profile or a login: text goes only into a keyboard the television reported open and is never
 * confirmed. All network work runs on the single work lane ([OwnerAreaHost.runJob]), only in the local WLAN, never on
 * the main thread.
 *
 * Honest: what a television's interface cannot do (Samsung: no station names, no exact volume; LG: no power on without
 * its hardware address) is said in one sentence; a key that the television does not acknowledge is reported as sent,
 * not as done.
 */
internal class OwnerHomeLane(
    private val host: OwnerAreaHost,
    private val storeFactory: () -> HomeTvStore = { AndroidHomeTvStore(host.context) },
    private val transportFactory: () -> HomeTransport = { AndroidHomeTransport(host.context) },
    /** Wall clock for the age of a stored app list (the host's clock is monotonic and starts again with the phone). */
    private val wallClock: () -> Long = System::currentTimeMillis
) : OwnerAreaLane {
    override val lane: OwnerIntentLane = OwnerIntentLane.DEVICE_HOME

    private sealed interface Turn {
        data class Wish(val wish: HomeWish) : Turn
        data class Order(val command: HomeCommand) : Turn
        data class Tv(val wish: TvWish) : Turn
    }

    private sealed interface Question {
        val askedAt: Long
        /**
         * „Soll ich mich mit ihm koppeln?“ – [then] is the order, [app] the app wish the owner gave before there was a
         * television; both are carried out after the pairing.
         */
        data class PairOffer(val target: HomePairTarget, val then: HomeCommand?, override val askedAt: Long,
                             val app: TvWish? = null) : Question
        data class ChooseTv(val targets: List<HomePairTarget>, val then: HomeCommand?, override val askedAt: Long,
                            val app: TvWish? = null) : Question
        data class ChooseChannel(val tv: PairedTv, val channels: List<TvChannel>, override val askedAt: Long) : Question
        /** „Welche meinst du: 1. YouTube, 2. YouTube Kids?“ – [query] is typed into the chosen app's search. */
        data class ChooseApp(val tv: PairedTv, val apps: List<TvApp>, val query: String?, override val askedAt: Long) : Question
    }

    private var store: HomeTvStore? = null
    private var storeOpened = false
    private var cache: List<PairedTv>? = null
    /**
     * The lane's open question. It is answered only by the owner's very next sentence in the same conversation
     * ([awaitingAnswer]): a „Ja“ in a new chat, or after a sentence another route took, must not pair a television.
     */
    private var question: Question? = null
        set(value) {
            field = value
            askedIn = value?.let { host.sessionId }
            askedTurn = if (value == null) NO_TURN else host.ownerTurn
        }
    private var askedIn: String? = null
    private var askedTurn = NO_TURN
    private var lastOrderAt = 0L
    private var lastOrderSession: String? = null
    private var lastCommand: HomeCommand? = null

    override fun accepts(request: String): Boolean = classify(addressed(request)) != null

    override fun handle(request: String): Boolean {
        val turn = classify(addressed(request)) ?: return false
        question = null
        host.acceptOwnerTurn(request)
        when (turn) {
            is Turn.Wish -> wish(request, turn.wish)
            is Turn.Order -> order(request, turn.command)
            is Turn.Tv -> tvWish(request, turn.wish)
        }
        return true
    }

    override fun awaitingAnswer(): Boolean = question?.let {
        askedIn == host.sessionId && askedTurn == host.ownerTurn && host.nowMillis() - it.askedAt in 0..ANSWER_WINDOW_MS
    } ?: false

    override fun answer(request: String): Boolean {
        val asked = question ?: return false
        if (!awaitingAnswer()) {
            question = null
            return false
        }
        val name = host.assistantName
        if (ContinuumNextSteps.isNo(request, name)) {
            question = null
            host.acceptOwnerTurn(request)
            host.reply(request, when (asked) {
                is Question.ChooseChannel -> "Gut, ich lasse den Sender, wie er ist."
                is Question.ChooseApp -> "Gut, ich öffne nichts."
                else -> "Gut, ich koppele nichts."
            })
            return true
        }
        when (asked) {
            is Question.PairOffer -> {
                if (!ContinuumNextSteps.isYes(request, name)) return false
                question = null
                host.acceptOwnerTurn(request)
                pair(request, asked.target, asked.then, asked.app)
            }
            is Question.ChooseTv -> {
                val target = pick(request, asked.targets.size)?.let(asked.targets::get) ?: brand(request, asked.targets) ?: return false
                question = null
                host.acceptOwnerTurn(request)
                pair(request, target, asked.then, asked.app)
            }
            is Question.ChooseApp -> {
                val app = pick(request, asked.apps.size)?.let(asked.apps::get)
                    ?: (TvApps.resolve(request.take(TvApps.MAX_SPOKEN * 2), asked.apps) as? TvAppMatch.Found)?.app
                    ?: return false
                question = null
                host.acceptOwnerTurn(request)
                noteOrder(null)
                appJob(request, asked.tv, "App ${app.name}", { it.openChosen(asked.tv, app) }) { current, outcome ->
                    opened(request, current, outcome, asked.query, prefix = null)
                }
            }
            is Question.ChooseChannel -> {
                val channel = pick(request, asked.channels.size)?.let(asked.channels::get)
                    ?: (TvChannels.byName(request.take(HomeCommandParser.MAX_NAME), asked.channels) as? TvChannelMatch.Found)?.channel
                    ?: return false
                question = null
                host.acceptOwnerTurn(request)
                noteOrder(HomeCommand.ChannelName(channel.name.take(HomeCommandParser.MAX_NAME).ifBlank { "Sender" }))
                host.activity("ZUHAUSE · ${asked.tv.label} · Sender ${channel.name}")
                host.runJob(request, "Fernseher", { control().openChannel(asked.tv, channel) }) { result ->
                    finishOrder(request, asked.tv, result)
                }
            }
        }
        return true
    }

    override fun reset() {
        question = null
    }

    /** „Continuum, schalte den Fernseher ein“ reads like „Schalte den Fernseher ein“, as in the other lanes. */
    private fun addressed(request: String): String = OwnerAppLookupIntent.stripAddress(request.trim(), host.assistantName)

    // ---- recogniser -------------------------------------------------------------------------------------------------

    private fun classify(request: String): Turn? {
        HomeWishes.parse(request)?.let { return Turn.Wish(it) }
        val order = HomeCommandParser.parse(request)
        if (order != null && order.command !is HomeCommand.ChannelName) return television(request, order)
        TvWishes.parse(request, ::knownApp)?.let { return Turn.Tv(it) }
        if (recentOrder()) TvWishes.followUp(request)?.let { return Turn.Tv(it) }
        if (order == null) return null
        val named = order.command as? HomeCommand.ChannelName ?: return null
        // „Schalte den Fernseher auf Netflix“: a name that is only ever an app opens it, unless the station list has it.
        if (HomeCommandParser.mentionsTelevision(request) && TvApps.clearlyApp(named.spoken) && !inStationList(named)) {
            return Turn.Tv(TvWish.OpenApp(named.spoken))
        }
        return television(request, order)
    }

    /** A television order of [HomeCommandParser], taken as described at the class. */
    private fun television(request: String, order: HomeOrder): Turn? {
        val recent = recentOrder()
        var command = order.command
        // „Auf 30“ right after a volume order is the volume, not station 30.
        if (order.strength == HomeOrderStrength.FOLLOW_UP && recent && command is HomeCommand.ChannelNumber &&
            command.number <= 100 && lastCommand.isVolume()) command = HomeCommand.VolumeSet(command.number)
        val accepted = when {
            // A name is free text („Geh auf YouTube“, „Auf Wiedersehen“): taken only with the television named or when the
            // paired television's own station list has it.
            command is HomeCommand.ChannelName -> HomeCommandParser.mentionsTelevision(request) ||
                (tvs().isNotEmpty() && inStationList(command) && (order.strength != HomeOrderStrength.FOLLOW_UP || recent))
            order.strength == HomeOrderStrength.NAMED -> true
            order.strength == HomeOrderStrength.SWITCH -> tvs().isNotEmpty()
            else -> recent && tvs().isNotEmpty()
        }
        return if (accepted) Turn.Order(command) else null
    }

    private fun recentOrder(): Boolean = lastOrderSession == host.sessionId && host.nowMillis() - lastOrderAt in 0..FOLLOW_WINDOW_MS

    /** A name that is an app: a well-known one, or one in the paired television's own list. */
    private fun knownApp(name: String): Boolean = TvApps.entry(name) != null ||
        tvs().firstOrNull()?.apps?.let { TvApps.resolve(name, it) != TvAppMatch.None } == true

    private fun inStationList(command: HomeCommand.ChannelName): Boolean {
        val channels = tvs().firstOrNull()?.channels.orEmpty()
        return channels.isNotEmpty() && TvChannels.byName(command.spoken, channels) != TvChannelMatch.None
    }

    private fun HomeCommand?.isVolume(): Boolean =
        this == HomeCommand.VolumeUp || this == HomeCommand.VolumeDown || this is HomeCommand.VolumeSet

    // ---- orders -----------------------------------------------------------------------------------------------------

    private fun order(request: String, command: HomeCommand) {
        val tv = tvs().firstOrNull()
        if (tv == null) {
            search(request, then = command, listAll = false)
            return
        }
        noteOrder(command)
        host.activity("ZUHAUSE · ${tv.label} · ${HomeTvControl.describe(command)}")
        host.runJob(request, "Fernseher", { control().run(tv, command) }) { result -> finishOrder(request, tv, result) }
    }

    private fun noteOrder(command: HomeCommand?) {
        lastOrderAt = host.nowMillis()
        lastOrderSession = host.sessionId
        lastCommand = command
    }

    private fun finishOrder(request: String, tv: PairedTv, result: Result<HomeTvOutcome>) {
        val outcome = result.getOrElse { error ->
            failure(error, "Beim Fernseher ist etwas schiefgegangen; ich habe nichts weiter geschaltet.")?.let { host.reply(request, it) }
            return
        }
        val current = outcome.updated ?: tv
        val saved = outcome.updated == null || remember(listOf(current) + tvs().filter { it.id != current.id })
        if (outcome.choices.isNotEmpty()) question = Question.ChooseChannel(current, outcome.choices, host.nowMillis())
        host.activity("ZUHAUSE · ${tv.label} · " + if (outcome.sent) "gesendet" else "nicht ausgeführt")
        host.reply(request, if (saved) outcome.sentence else "${outcome.sentence} $NOT_SAVED")
    }

    // ---- wishes -----------------------------------------------------------------------------------------------------

    private fun wish(request: String, wish: HomeWish) {
        val tvs = tvs()
        when (wish) {
            HomeWish.Discover -> search(request, then = null, listAll = true)
            is HomeWish.Pair -> {
                val known = tvs.firstOrNull()
                when {
                    known == null -> search(request, then = null, listAll = false)
                    // „Koppel den Fernseher neu“: the owner asks for exactly this; the known television is paired again.
                    wish.again -> pair(request, HomePairTarget(known.adapter, known.address, known.name, known.mac), null)
                    else -> host.reply(request, "Mit dem ${known.label} bin ich schon gekoppelt. Für eine neue Kopplung " +
                        "sag „Koppel den Fernseher neu“.")
                }
            }
            is HomeWish.OwnerAddress -> ownerAddress(request, wish, tvs)
            is HomeWish.OwnerMac -> {
                val tv = tvs.firstOrNull()
                if (tv == null) {
                    host.reply(request, "Ich bin noch mit keinem Fernseher gekoppelt. Sag zuerst „Koppel den Fernseher“; " +
                        "die Hardware-Adresse sagst du mir danach noch einmal.")
                } else {
                    val saved = remember(listOf(tv.copy(mac = wish.mac)) + tvs.drop(1))
                    host.activity("ZUHAUSE · ${tv.label} · Hardware-Adresse eingetragen")
                    host.reply(request, if (saved) "Ich habe mir die Hardware-Adresse für den ${tv.label} gemerkt. Damit " +
                        "kann ich ihn über das Netz einschalten, wenn er das in seinen Einstellungen erlaubt."
                        else "Die Hardware-Adresse konnte ich auf dem Handy nicht speichern.")
                }
            }
            HomeWish.Forget -> {
                if (tvs.isEmpty()) {
                    host.reply(request, "Ich bin mit keinem Fernseher gekoppelt.")
                } else {
                    val saved = remember(emptyList())
                    lastOrderSession = null
                    host.activity("ZUHAUSE · Kopplung gelöscht")
                    host.reply(request, if (saved) "Ich habe die Kopplung mit dem ${tvs.joinToString(" und dem ") { it.label }} " +
                        "gelöscht; der Schlüssel ist vom Handy entfernt. Am Fernseher kannst du Continuum zusätzlich aus der " +
                        "Liste der verbundenen Geräte nehmen." else "Die Kopplung konnte ich nicht löschen.")
                }
            }
            HomeWish.Status -> host.reply(request, if (tvs.isEmpty()) "Ich bin mit keinem Fernseher gekoppelt. Sag „Koppel " +
                "den Fernseher“, dann suche ich ihn im WLAN." else buildString {
                append("Gekoppelt bin ich mit dem ").append(tvs.joinToString(" und dem ") { it.label }).append('.')
                val first = tvs.first()
                if (first.mac == null && first.adapter != HomeAdapter.SONY_SIMPLE_IP) {
                    append(" Zum Einschalten über das Netz fehlt mir noch seine Hardware-Adresse.")
                }
            })
        }
    }

    private fun ownerAddress(request: String, wish: HomeWish.OwnerAddress, tvs: List<PairedTv>) {
        tvs.firstOrNull { it.address == wish.address && (wish.adapter == null || it.adapter == wish.adapter) }?.let { known ->
            host.reply(request, "Mit dem ${known.label} bin ich schon gekoppelt.")
            return
        }
        val adapter = wish.adapter
        if (adapter != null) {
            offer(request, listOf(HomePairTarget(adapter, wish.address, "", null)), then = null, prefix = "")
            return
        }
        // Without a brand only a Samsung television can be recognised at its address, by its own REST answer.
        host.activity("ZUHAUSE · Gerät unter ${wish.address.text} prüfen")
        host.runJob(request, "Gerät prüfen", { control().samsungInfo(wish.address) }) { result ->
            val info = result.getOrElse { error ->
                failure(error, "Das Gerät unter ${wish.address.text} konnte ich nicht prüfen.")?.let { host.reply(request, it) }
                return@runJob
            }
            if (info != null) {
                offer(request, listOf(HomePairTarget(HomeAdapter.SAMSUNG_TIZEN, wish.address, info.name, info.wlanMac)),
                    then = null, prefix = "")
            } else {
                host.reply(request, "Unter ${wish.address.text} meldet sich kein Samsung-Fernseher. Welche Marke ist er? " +
                    "Sag zum Beispiel „Mein Fernseher ist ein LG mit der Adresse ${wish.address.text}“ oder „… ein Sony …“.")
            }
        }
    }

    // ---- the television's apps ---------------------------------------------------------------------------------------

    private fun tvWish(request: String, wish: TvWish) {
        val tv = tvs().firstOrNull()
        when (wish) {
            // Nothing to send: the search inside an app is opened by the owner; „Tipp … ein“ may follow without the television.
            TvWish.OpenSearch -> when {
                tv == null -> host.reply(request, "Ich bin noch mit keinem Fernseher gekoppelt. Sag „Koppel den Fernseher“; " +
                    "danach tippe ich Suchbegriffe ein, sobald du die Suche einer App öffnest.")
                !HomeTvAppControl.hasApps(tv) -> host.reply(request, HomeTvAppControl.noApps(tv))
                else -> {
                    noteOrder(null)
                    host.reply(request, HomeTvAppControl.SEARCH_SELF)
                }
            }
            TvWish.Abilities -> if (tv == null || !HomeTvAppControl.hasApps(tv)) {
                host.reply(request, HomeTvAppControl.abilityText(tv))
            } else {
                appJob(request, tv, "Zustand", { it.abilities(tv) })
            }
            TvWish.ListApps, TvWish.RefreshApps, TvWish.RunningApp -> when {
                tv == null -> host.reply(request, "Ich bin noch mit keinem Fernseher gekoppelt; seine Apps lese ich nach der " +
                    "Kopplung. Sag „Koppel den Fernseher“.")
                !HomeTvAppControl.hasApps(tv) -> host.reply(request, HomeTvAppControl.noApps(tv))
                wish == TvWish.RunningApp -> appJob(request, tv, "laufende App", { it.foreground(tv) })
                wish == TvWish.ListApps && HomeTvAppControl.fresh(tv, wallClock(), HomeTvAppControl.LIST_MAX_AGE_MS) ->
                    host.reply(request, TvApps.listing(tv.apps, tv.appsSource, HomeTvAppControl.LABEL))
                else -> appJob(request, tv, "Apps lesen", { it.readApps(tv) })
            }
            else -> when {
                // Before the first pairing the television is searched and offered; the wish follows the owner's yes.
                tv == null -> search(request, then = null, listAll = false, app = wish)
                !HomeTvAppControl.hasApps(tv) -> host.reply(request, HomeTvAppControl.noApps(tv))
                else -> act(request, tv, wish)
            }
        }
    }

    private fun act(request: String, tv: PairedTv, wish: TvWish) {
        noteOrder(null)
        when (wish) {
            is TvWish.OpenApp -> appJob(request, tv, "App ${shown(wish.app)}", { it.open(tv, wish.app) }) { current, outcome ->
                opened(request, current, outcome, query = null, prefix = null)
            }
            is TvWish.Search -> searchIn(request, tv, wish.app, wish.query, prefix = null)
            // Which video is the newest cannot be looked up without YouTube's own permission; the channel is searched instead.
            is TvWish.NewestVideo -> searchIn(request, tv, HomeTvAppControl.YOUTUBE, wish.channel, prefix = "Welches Video " +
                "von „${wish.channel}“ das neueste ist, kann ich ohne YouTube-Zugang nicht nachschlagen; ich suche den Kanal " +
                "in YouTube am Fernseher.")
            is TvWish.PlayWithoutApp -> host.reply(request, "In welcher App am Fernseher soll ich „${wish.query}“ suchen? Sag " +
                "zum Beispiel „Such ${wish.query} auf YouTube am Fernseher“.")
            is TvWish.Video -> appJob(request, tv, "YouTube-Video", { it.playVideo(tv, wish.video) })
            is TvWish.Type -> {
                val refusal = TvTyping.refusal(wish.text)
                host.reply(request, refusal ?: "Ich warte auf die Tastatur am Fernseher; sobald sie aufgeht, tippe ich " +
                    "„${wish.text}“ ein.")
                if (refusal == null) typeJob(request, tv, wish.text)
            }
            TvWish.ListApps, TvWish.RefreshApps, TvWish.RunningApp, TvWish.Abilities, TvWish.OpenSearch -> Unit
        }
    }

    /** Opens [app] and types [query] into its search once the owner opened it; [app] null: the app that is open. */
    private fun searchIn(request: String, tv: PairedTv, app: String?, query: String, prefix: String?) {
        if (app == null) {
            val refusal = TvTyping.refusal(query)
            host.reply(request, listOfNotNull(prefix, refusal ?: "Öffne am Fernseher die Suche der App; sobald die Tastatur " +
                "aufgeht, tippe ich „$query“ ein.").joinToString(" "))
            if (refusal == null) typeJob(request, tv, query)
            return
        }
        appJob(request, tv, "App ${shown(app)}", { it.open(tv, app) }) { current, outcome ->
            opened(request, current, outcome, query, prefix)
        }
    }

    /** After an app order: the question among several apps, the sentence, and the wait for the keyboard of a search. */
    private fun opened(request: String, tv: PairedTv, outcome: TvAppOutcome, query: String?, prefix: String?) {
        if (outcome.choices.isNotEmpty()) question = Question.ChooseApp(tv, outcome.choices, query, host.nowMillis())
        val started = outcome.started
        val hint = if (query != null && started != null) {
            TvTyping.refusal(query) ?: "Öffne in ${started.name} bitte die Suche – selbst öffnen kann ich sie nicht; sobald " +
                "die Tastatur aufgeht, tippe ich „$query“ ein."
        } else null
        host.reply(request, listOfNotNull(prefix, outcome.sentence, hint).joinToString(" "))
        if (query != null && started != null && TvTyping.allowed(query)) typeJob(request, tv, query)
    }

    /** One app job on the work lane; what the television taught is stored, then [done] answers. */
    private fun appJob(request: String, tv: PairedTv, label: String, work: (HomeTvAppControl) -> TvAppOutcome,
                       done: (PairedTv, TvAppOutcome) -> Unit = { _, outcome -> host.reply(request, outcome.sentence) }) {
        host.activity("ZUHAUSE · ${tv.label} · $label")
        host.runJob(request, "Fernseher", { work(apps()) }) { result ->
            val outcome = result.getOrElse { error ->
                failure(error, "Beim Fernseher ist etwas schiefgegangen; ich habe nichts weiter geöffnet.")?.let { host.reply(request, it) }
                return@runJob
            }
            val current = outcome.updated ?: tv
            val saved = outcome.updated == null || remember(listOf(current) + tvs().filter { it.id != current.id })
            host.activity("ZUHAUSE · ${tv.label} · " + if (outcome.done) "erledigt" else "nicht ausgeführt")
            done(current, if (saved) outcome else outcome.copy(sentence = "${outcome.sentence} $NOT_SAVED"))
        }
    }

    /** Waits on the work lane for the television's keyboard and types [text]; the result is said when it is known. */
    private fun typeJob(request: String, tv: PairedTv, text: String) {
        host.activity("ZUHAUSE · ${tv.label} · wartet auf die Tastatur")
        host.runJob(request, "Tastatur am Fernseher", { apps().type(tv, text) }) { result ->
            val outcome = result.getOrElse { error ->
                failure(error, "Eintippen am Fernseher hat nicht geklappt.")?.let(host::say)
                return@runJob
            }
            outcome.updated?.let { current -> remember(listOf(current) + tvs().filter { it.id != current.id }) }
            host.activity("ZUHAUSE · ${tv.label} · " + if (outcome.done) "eingetippt" else "nichts eingetippt")
            host.say(outcome.sentence)
        }
    }

    // ---- search and pairing -----------------------------------------------------------------------------------------

    private fun search(request: String, then: HomeCommand?, listAll: Boolean, app: TvWish? = null) {
        host.activity("ZUHAUSE · Suche im WLAN")
        host.runJob(request, "Geräte im WLAN suchen", { control().search() }) { result ->
            val search = result.getOrElse { error ->
                failure(error, "Die Suche im WLAN hat nicht geklappt.")?.let { host.reply(request, it) }
                return@runJob
            }
            host.activity("ZUHAUSE · ${search.devices.size} Geräte gefunden")
            val paired = tvs()
            val targets = search.televisions
                .filter { found -> paired.none { it.address == found.address && it.adapter == found.adapter } }
                .map { HomePairTarget(it.adapter, it.address, it.info?.name.orEmpty(), it.info?.wlanMac) }
            val list = if (listAll) deviceList(search, paired) else ""
            when {
                targets.isNotEmpty() -> offer(request, targets, then, prefix = list, app = app)
                listAll -> host.reply(request, list)
                else -> host.reply(request, noTelevision(then))
            }
        }
    }

    private fun offer(request: String, targets: List<HomePairTarget>, then: HomeCommand?, prefix: String, app: TvWish? = null) {
        val now = host.nowMillis()
        val after = when (then) {
            null -> if (app == null) "" else " Deinen Auftrag am Fernseher erledige ich gleich im Anschluss."
            HomeCommand.PowerOn -> " Danach schalte ich ihn ein."
            HomeCommand.PowerOff -> " Danach schalte ich ihn aus."
            else -> " Deinen Auftrag führe ich gleich im Anschluss aus."
        }
        val text = if (targets.size == 1) {
            val target = targets[0]
            question = Question.PairOffer(target, then, now, app)
            if (target.adapter == HomeAdapter.SONY_SIMPLE_IP) {
                "Ich kann den ${target.label} eintragen; an ihm muss die einfache IP-Steuerung eingeschaltet sein.$after " +
                    "Soll ich mich mit ihm verbinden?"
            } else if (prefix.isNotBlank()) {
                "Du bestätigst die Verbindung einmal am Fernseher, danach schalte ich ihn ohne Nachfrage.$after Soll ich " +
                    "mich mit dem ${target.label} koppeln?"
            } else {
                "Gefunden: ${target.label}. Du bestätigst die Verbindung einmal am Fernseher, danach schalte ich ihn ohne " +
                    "Nachfrage.$after Soll ich mich mit ihm koppeln?"
            }
        } else {
            val shown = targets.take(HomeTvRecords.MAX_TVS)
            question = Question.ChooseTv(shown, then, now, app)
            "Ich sehe mehrere Fernseher: " + shown.mapIndexed { index, target -> "${index + 1}. ${target.label}" }
                .joinToString(", ") + ". Du bestätigst die Verbindung dann einmal am Fernseher.$after Welchen soll ich koppeln?"
        }
        host.reply(request, listOf(prefix, text).filter { it.isNotBlank() }.joinToString(" "))
    }

    private fun pair(request: String, target: HomePairTarget, then: HomeCommand?, app: TvWish? = null) {
        host.reply(request, if (target.adapter == HomeAdapter.SONY_SIMPLE_IP) "Ich verbinde mich mit dem ${target.label}."
            else "Ich verbinde mich mit dem ${target.label}. Bitte bestätige die Anfrage jetzt am Fernseher.")
        host.activity("ZUHAUSE · Kopplung · ${target.label}")
        host.runJob(request, "Fernseher koppeln", {
            val net = transportFactory()
            val control = HomeTvControl(net)
            // The apps are read right after the pairing, so that the first app order knows them.
            val pairing = when (val first = control.pair(target.adapter, target.address, target.name, target.mac)) {
                is HomePairing.Paired -> first.copy(tv = HomeTvAppControl(net, wallClock).learnApps(first.tv))
                is HomePairing.NotPaired -> first
            }
            val after = (pairing as? HomePairing.Paired)?.let { paired -> then?.let { control.run(paired.tv, it) } }
            pairing to after
        }) { result ->
            val (pairing, after) = result.getOrElse { error ->
                failure(error, "Die Kopplung hat nicht geklappt.")?.let(host::say)
                return@runJob
            }
            when (pairing) {
                is HomePairing.NotPaired -> {
                    host.activity("ZUHAUSE · nicht gekoppelt")
                    host.say(pairing.sentence)
                }
                is HomePairing.Paired -> {
                    val tv = after?.updated ?: pairing.tv
                    val saved = remember(listOf(tv) + tvs().filter { it.id != tv.id })
                    if (then != null) noteOrder(then)
                    if (after != null && after.choices.isNotEmpty()) question = Question.ChooseChannel(tv, after.choices, host.nowMillis())
                    host.activity("ZUHAUSE · gekoppelt · ${tv.label}")
                    val known = pairing.tv.apps.distinctBy { TvApps.key(it.name) }.size
                    val apps = if (known > 0) "Seine Apps kenne ich jetzt auch ($known)." else null
                    host.say(listOfNotNull(pairing.sentence, NOT_SAVED.takeIf { !saved }, apps, after?.sentence).joinToString(" "))
                    app?.let { tvWish(request, it) }
                }
            }
        }
    }

    // ---- texts and helpers ------------------------------------------------------------------------------------------

    private fun deviceList(search: HomeSearch, paired: List<PairedTv>): String {
        if (search.devices.isEmpty()) {
            return "Im WLAN hat sich kein Gerät gemeldet. Geräte, die aus sind oder die Suche nicht beantworten, sehe ich nicht."
        }
        val televisions = search.televisions.associateBy { it.address }
        val shown = search.devices.take(MAX_LISTED).map { device ->
            val label = televisions[device.address]?.label ?: "${device.name} (${device.address.text})"
            if (paired.any { it.address == device.address }) "$label, gekoppelt" else label
        }
        val more = search.devices.size - shown.size
        return "Im WLAN gefunden: " + shown.joinToString("; ") + (if (more > 0) " und $more weitere" else "") + "."
    }

    private fun noTelevision(then: HomeCommand?): String = if (then == HomeCommand.PowerOn) {
        "Solange der Fernseher aus ist, finde ich ihn nicht im WLAN. Schalte ihn einmal selbst ein und sag dann „Koppel den " +
            "Fernseher“; danach kann ich ihn auch einschalten, wenn er das Einschalten über das Netz erlaubt."
    } else {
        "Im WLAN hat sich kein Fernseher gemeldet, den ich steuern kann (Samsung oder LG); er muss eingeschaltet und im " +
            "selben WLAN sein. Einen Sony-Fernseher trägst du mit seiner Adresse ein, zum Beispiel „Mein Fernseher ist ein " +
            "Sony mit der Adresse 192.168.1.20“."
    }

    /** The sentence for a job that did not run or failed; null when the conversation changed and nothing is said. */
    private fun failure(error: Throwable, otherwise: String): String? = when {
        error is CancellationException -> null
        error is NoWlanException -> HomeTvControl.NO_WLAN
        error.message == BUSY -> "Gerade läuft noch ein anderer Auftrag. Sag es mir gleich noch einmal."
        else -> otherwise
    }

    private fun control(): HomeTvControl = HomeTvControl(transportFactory())

    private fun apps(): HomeTvAppControl = HomeTvAppControl(transportFactory(), wallClock)

    /** The owner's words for the work log: bounded, without the stage's separators. */
    private fun shown(spoken: String): String = HomeDeviceCatalog.plain(spoken, TvApps.MAX_SPOKEN)

    private fun tvs(): List<PairedTv> {
        cache?.let { return it }
        val loaded = quietly { openStore()?.load() }.orEmpty().take(HomeTvRecords.MAX_TVS)
        cache = loaded
        return loaded
    }

    /** Keeps [tvs] (most recently used first); false when the phone could not store them. */
    private fun remember(tvs: List<PairedTv>): Boolean {
        val kept = tvs.distinctBy { it.id }.take(HomeTvRecords.MAX_TVS)
        cache = kept
        val target = openStore() ?: return false
        return quietly { target.save(kept); true } ?: false
    }

    private fun openStore(): HomeTvStore? {
        if (!storeOpened) {
            storeOpened = true
            store = quietly(storeFactory)
        }
        return store
    }

    /** The store is Android's (preferences, Keystore); where it cannot work, the lane works without it. */
    private fun <T> quietly(work: () -> T): T? = try {
        work()
    } catch (error: VirtualMachineError) {
        throw error
    } catch (_: Throwable) {
        null
    }

    companion object {
        const val FOLLOW_WINDOW_MS = 120_000L
        const val ANSWER_WINDOW_MS = 300_000L
        private const val NO_TURN = Long.MIN_VALUE
        private const val MAX_LISTED = 8
        private const val BUSY = "Ein anderer Auftrag läuft bereits"
        private const val NOT_SAVED = "Speichern konnte ich die Kopplung auf dem Handy nicht; nach einem Neustart der App " +
            "frage ich wieder."
        private val pickFillers = setOf("der", "den", "die", "das", "nummer", "bitte", "nimm", "ja", "ich", "meine",
            "meinen", "mein", "nehme", "option", "lieber")
        private val ordinals = mapOf("erste" to 0, "ersten" to 0, "erster" to 0, "erstes" to 0, "zweite" to 1,
            "zweiten" to 1, "zweiter" to 1, "zweites" to 1, "dritte" to 2, "dritten" to 2, "dritter" to 2, "drittes" to 2,
            "vierte" to 3, "vierten" to 3, "vierter" to 3, "viertes" to 3, "fünfte" to 4, "fünften" to 4, "fuenfte" to 4,
            "fuenften" to 4)

        /** „2“, „zwei“, „die zweite“, „Nummer 2“ → index 1; null for anything else or out of range. */
        fun pick(answer: String, size: Int): Int? {
            if (answer.length > 40) return null
            val words = answer.lowercase(Locale.GERMAN).replace(Regex("[.,!?;:]"), " ").split(Regex("\\s+"))
                .filter { it.isNotEmpty() && it !in pickFillers }
            val word = words.singleOrNull() ?: return null
            val index = ordinals[word] ?: word.toIntOrNull()?.minus(1) ?: GermanNumbers.value(word)?.minus(1) ?: return null
            return index.takeIf { it in 0 until size }
        }

        /** „Samsung“, „den LG“ → the one target of that brand; null when none or several. */
        fun brand(answer: String, targets: List<HomePairTarget>): HomePairTarget? {
            if (answer.length > 40) return null
            val words = answer.lowercase(Locale.GERMAN).replace(Regex("[.,!?;:]"), " ").split(Regex("\\s+"))
                .filter { it.isNotEmpty() && it !in pickFillers && it != "fernseher" }
            val adapter = when (words.singleOrNull()) {
                "samsung" -> HomeAdapter.SAMSUNG_TIZEN
                "lg" -> HomeAdapter.LG_WEBOS
                "sony" -> HomeAdapter.SONY_SIMPLE_IP
                else -> return null
            }
            return targets.filter { it.adapter == adapter }.singleOrNull()
        }
    }
}
