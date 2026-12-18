package at.heinz.deviceai.smarthome

import java.io.IOException

/** A television found in the WLAN, with what its own REST answer told (Samsung). */
internal data class HomeTvCandidate(val device: HomeDevice, val info: SamsungDeviceInfo?) {
    val adapter: HomeAdapter get() = device.adapter
    val address: LocalIpv4 get() = device.address
    val name: String get() = info?.name ?: device.name
    val label: String get() = televisionLabel(adapter, name, address)
}

/** The result of one search: every device for the list, and the televisions this lane can pair. */
internal data class HomeSearch(val devices: List<HomeDevice>, val televisions: List<HomeTvCandidate>)

internal sealed interface HomePairing {
    data class Paired(val tv: PairedTv, val sentence: String) : HomePairing
    data class NotPaired(val sentence: String) : HomePairing
}

/** What one order did, in one honest sentence for the owner. */
internal data class HomeTvOutcome(
    val sentence: String,
    /** true when the television confirmed it or the key left over an open, authorised connection. */
    val sent: Boolean,
    /** The television with what this run learned (a new token, its station list, its hardware address). */
    val updated: PairedTv? = null,
    /** Several stations fit (LG): the owner is asked which one. */
    val choices: List<TvChannel> = emptyList(),
    /** The pairing no longer works (refused at the television, certificate changed): pair again. */
    val pairingLost: Boolean = false
)

/**
 * Speaks to the televisions over [HomeTransport]: search, pairing and orders for Samsung (Tizen WebSocket), LG (webOS
 * SSAP) and Sony (Simple IP). Blocking, for the single work lane only. It never claims more than the television
 * confirmed: Samsung acknowledges no key, so its keys are reported as sent; LG and Sony answer each command.
 */
internal class HomeTvControl(private val net: HomeTransport) {

    fun search(): HomeSearch {
        val answers = net.search(SEARCH_TARGETS, SEARCH_WINDOW_MS)
        val devices = HomeDeviceCatalog.fromSsdp(answers)
        val televisions = devices.filter { it.adapter == HomeAdapter.SAMSUNG_TIZEN || it.adapter == HomeAdapter.LG_WEBOS }
            .take(HomeTvRecords.MAX_TVS)
            .map { device -> HomeTvCandidate(device, if (device.adapter == HomeAdapter.SAMSUNG_TIZEN) samsungInfo(device.address) else null) }
        return HomeSearch(devices, televisions)
    }

    /** What a Samsung television reports about itself, or null when it does not answer as one. */
    fun samsungInfo(address: LocalIpv4): SamsungDeviceInfo? = try {
        net.http(address, SamsungTvMessages.REST_PORT, "GET", SamsungTvMessages.INFO_PATH, INFO_TIMEOUT_MS)
            .takeIf { it.ok }?.let { SamsungTvMessages.deviceInfo(it.body) }
    } catch (_: IOException) {
        null
    }

    fun pair(adapter: HomeAdapter, address: LocalIpv4, name: String, mac: String?): HomePairing = try {
        when (adapter) {
            HomeAdapter.SAMSUNG_TIZEN -> pairSamsung(address, name, mac)
            HomeAdapter.LG_WEBOS -> pairLg(address, name, mac)
            HomeAdapter.SONY_SIMPLE_IP -> pairSony(address, name, mac)
            else -> HomePairing.NotPaired("Für dieses Gerät habe ich keine Steuerung.")
        }
    } catch (_: NoWlanException) {
        HomePairing.NotPaired(NO_WLAN)
    } catch (_: IOException) {
        HomePairing.NotPaired("Der Fernseher unter ${address.text} nimmt keine Verbindung an. Er muss eingeschaltet und " +
            "im selben WLAN sein wie das Handy.")
    }

    fun run(tv: PairedTv, command: HomeCommand): HomeTvOutcome = guarded(tv) {
        when (tv.adapter) {
            HomeAdapter.SAMSUNG_TIZEN -> runSamsung(tv, command)
            HomeAdapter.LG_WEBOS -> runLg(tv, command)
            HomeAdapter.SONY_SIMPLE_IP -> runSony(tv, command)
            else -> HomeTvOutcome("Für dieses Gerät habe ich keine Steuerung.", false)
        }
    }

    /** Tunes to [channel] from the television's own list, after the owner chose it among several (LG). */
    fun openChannel(tv: PairedTv, channel: TvChannel): HomeTvOutcome = guarded(tv) {
        if (tv.adapter != HomeAdapter.LG_WEBOS) HomeTvOutcome("Für diesen Fernseher habe ich keine Senderliste.", false)
        else lgSession(tv) { socket ->
            lgDone(lgRequest(socket, 12, LgWebOsMessages.openChannel(12, channel)), "Erledigt: Sender ${channel.name}.")
        }
    }

    private fun guarded(tv: PairedTv, work: () -> HomeTvOutcome): HomeTvOutcome = try {
        work()
    } catch (error: IOException) {
        val (sentence, lost) = trouble(tv, error)
        HomeTvOutcome(sentence, false, pairingLost = lost)
    }

    // ---- Samsung ------------------------------------------------------------------------------------------------

    private fun pairSamsung(address: LocalIpv4, name: String, mac: String?): HomePairing {
        val info = samsungInfo(address)
        net.openSocket(SamsungTvMessages.remoteUrl(address, null), address, null, CONNECT_TIMEOUT_MS).use { socket ->
            return when (val event = awaitSamsung(socket, PAIR_WAIT_MS)) {
                is SamsungEvent.Connected -> {
                    val pin = socket.certificatePin ?: return HomePairing.NotPaired("Der Fernseher hat sich ohne Zertifikat " +
                        "gemeldet; so koppele ich nicht.")
                    val tv = PairedTv(HomeAdapter.SAMSUNG_TIZEN, address, info?.name ?: name, info?.wlanMac ?: mac, pin, event.token)
                    HomePairing.Paired(tv, buildString {
                        append("Gekoppelt mit dem ${tv.label}. Ab jetzt schalte ich ihn ohne Nachfrage.")
                        if (event.token == null) append(" Er hat mir keinen Schlüssel gegeben; vielleicht fragt er beim nächsten Mal wieder.")
                        if (tv.mac == null) append(" Zum Einschalten über das Netz fehlt mir noch seine Hardware-Adresse (MAC).")
                    })
                }
                SamsungEvent.Unauthorized -> HomePairing.NotPaired("Der Fernseher hat die Verbindung abgelehnt. Wenn du es " +
                    "noch einmal versuchen willst, sag „Koppel den Fernseher“ und erlaube die Verbindung am Fernseher.")
                is SamsungEvent.Error -> HomePairing.NotPaired("Der Fernseher meldet einen Fehler: ${event.message}.")
                else -> HomePairing.NotPaired("Am Fernseher wurde die Verbindung nicht bestätigt. Ich habe nichts gekoppelt.")
            }
        }
    }

    private fun runSamsung(tv: PairedTv, command: HomeCommand): HomeTvOutcome =
        when (val request = SamsungTvMessages.request(command)) {
            is SamsungRequest.Unsupported -> HomeTvOutcome(request.reason, false)
            is SamsungRequest.Power -> if (request.on) samsungOn(tv) else samsungOff(tv)
            is SamsungRequest.Keys -> samsungKeys(tv, request.keys, if (command is HomeCommand.Mute)
                "Ton-Taste gesendet. Der Samsung-Fernseher meldet nicht zurück, ob der Ton jetzt aus oder an ist."
                else "Gesendet: ${describe(command)}.")
        }

    private fun samsungKeys(tv: PairedTv, keys: List<String>, done: String): HomeTvOutcome {
        val token = tv.secret?.takeIf(SamsungTvMessages::validToken)
        net.openSocket(SamsungTvMessages.remoteUrl(tv.address, token), tv.address, tv.pin, CONNECT_TIMEOUT_MS).use { socket ->
            return when (val event = awaitSamsung(socket, CONNECT_WAIT_MS)) {
                is SamsungEvent.Connected -> {
                    keys.forEachIndexed { index, key ->
                        if (!socket.send(SamsungTvMessages.key(key))) return HomeTvOutcome(BROKEN, false)
                        if (index < keys.size - 1) net.pause(KEY_GAP_MS)
                    }
                    val learned = event.token?.takeIf { it != tv.secret }?.let { tv.copy(secret = it) }
                    HomeTvOutcome(done, true, learned)
                }
                SamsungEvent.Unauthorized -> HomeTvOutcome(SAMSUNG_REFUSED, false, pairingLost = true)
                is SamsungEvent.Error -> HomeTvOutcome("Der Fernseher meldet einen Fehler: ${event.message}.", false)
                else -> HomeTvOutcome(SAMSUNG_UNCONFIRMED, false)
            }
        }
    }

    private fun samsungOff(tv: PairedTv): HomeTvOutcome {
        val before = samsungInfo(tv.address)
        if (before?.powerState == "standby") return HomeTvOutcome("Der Fernseher ist schon aus.", true)
        val sent = try {
            samsungKeys(tv, listOf("KEY_POWER"), "Ich habe die Aus-Taste gesendet.")
        } catch (error: IOException) {
            if (before == null && error !is CertificateChangedException && error !is NoWlanException) {
                return HomeTvOutcome("Der Fernseher antwortet nicht – er ist wohl schon aus oder nicht im WLAN.", false)
            }
            throw error
        }
        if (!sent.sent || before?.powerState == null) return sent
        // Newer models report their state: wait a few seconds for „standby“ before saying it is off.
        repeat(POWER_CHECKS) {
            net.pause(POWER_CHECK_GAP_MS)
            if (samsungInfo(tv.address)?.powerState == "standby") return sent.copy(sentence = "Der Fernseher ist aus.")
        }
        return sent.copy(sentence = "Ich habe die Aus-Taste gesendet; der Fernseher meldet noch nicht, dass er aus ist.")
    }

    private fun samsungOn(tv: PairedTv): HomeTvOutcome {
        val before = samsungInfo(tv.address)
        // A television that answers on its REST address without reporting a state is on (Home Assistant's fallback).
        if (before != null && before.powerState != "standby") return HomeTvOutcome("Der Fernseher ist schon an.", true)
        val mac = tv.mac ?: before?.wlanMac ?: return HomeTvOutcome(NEEDS_MAC, false)
        val hardware = WakeOnLan.hardwareAddress(mac) ?: return HomeTvOutcome(NEEDS_MAC, false)
        val learned = if (tv.mac == null) tv.copy(mac = mac) else null
        net.wake(WakeOnLan.magicPacket(hardware), tv.address)
        repeat(WAKE_CHECKS) {
            net.pause(POWER_CHECK_GAP_MS)
            val now = samsungInfo(tv.address)
            if (now != null && now.powerState != "standby") return HomeTvOutcome("Der Fernseher ist an.", true, learned)
        }
        return HomeTvOutcome("Ich habe das Aufweck-Signal geschickt, aber der Fernseher hat sich nicht gemeldet. Am " +
            "Fernseher muss das Einschalten über das Netzwerk erlaubt sein.", false, learned)
    }

    /** The answer to a connection: the first event about the channel itself; app and keyboard notices are skipped. */
    internal fun awaitSamsung(socket: HomeSocket, waitMillis: Long): SamsungEvent? {
        val end = System.nanoTime() + waitMillis * 1_000_000L
        while (true) {
            val left = (end - System.nanoTime()) / 1_000_000L
            if (left <= 0) return null
            when (val message = socket.receive(left)) {
                is HomeSocketEvent.Text -> when (val event = SamsungTvMessages.event(message.text)) {
                    SamsungEvent.Ignored, SamsungEvent.Unreadable, is SamsungEvent.Apps, is SamsungEvent.Keyboard,
                    is SamsungEvent.Launch -> Unit
                    else -> return event
                }
                HomeSocketEvent.Quiet -> return null
                is HomeSocketEvent.Closed -> return null
            }
        }
    }

    // ---- LG -----------------------------------------------------------------------------------------------------

    private fun pairLg(address: LocalIpv4, name: String, mac: String?): HomePairing {
        net.openSocket(LgWebOsMessages.socketUrl(address), address, null, CONNECT_TIMEOUT_MS).use { socket ->
            socket.send(LgWebOsMessages.register(1, null))
            val end = System.nanoTime() + PAIR_WAIT_MS * 1_000_000L
            while (true) {
                val left = (end - System.nanoTime()) / 1_000_000L
                if (left <= 0) return HomePairing.NotPaired("Am Fernseher wurde die Verbindung nicht bestätigt. Ich habe nichts gekoppelt.")
                val message = socket.receive(left) as? HomeSocketEvent.Text
                    ?: return HomePairing.NotPaired("Am Fernseher wurde die Verbindung nicht bestätigt. Ich habe nichts gekoppelt.")
                when (val reply = LgWebOsMessages.reply(message.text)) {
                    is LgReply.Registered -> {
                        val pin = socket.certificatePin ?: return HomePairing.NotPaired("Der Fernseher hat sich ohne " +
                            "Zertifikat gemeldet; so koppele ich nicht.")
                        val channels = lgRequest(socket, 2, LgWebOsMessages.channelList(2))?.let(LgWebOsMessages::channels).orEmpty()
                        val inputs = lgRequest(socket, 3, LgWebOsMessages.inputList(3))?.let(LgWebOsMessages::inputs).orEmpty()
                        val tv = PairedTv(HomeAdapter.LG_WEBOS, address, name, mac, pin, reply.clientKey, channels, inputs)
                        return HomePairing.Paired(tv, "Gekoppelt mit dem ${tv.label}. Ab jetzt schalte ich ihn ohne Nachfrage." +
                            (if (channels.isEmpty()) "" else " Seine Senderliste habe ich gelesen (${channels.size} Sender)."))
                    }
                    is LgReply.Error -> return HomePairing.NotPaired("Der LG-Fernseher hat die Kopplung abgelehnt: ${reply.message}.")
                    else -> Unit
                }
            }
        }
    }

    private fun runLg(tv: PairedTv, command: HomeCommand): HomeTvOutcome {
        if (command == HomeCommand.PowerOn) {
            // LG's interface cannot switch a television on; only Wake-on-LAN can, with the owner's hardware address.
            val hardware = WakeOnLan.hardwareAddress(tv.mac) ?: return HomeTvOutcome(NEEDS_MAC, false)
            net.wake(WakeOnLan.magicPacket(hardware), tv.address)
            return HomeTvOutcome("Ich habe das Aufweck-Signal an den LG-Fernseher geschickt. Ob er angeht, meldet er mir " +
                "nicht; am Fernseher muss das Einschalten über das Netzwerk erlaubt sein.", true)
        }
        val request = LgWebOsMessages.command(10, command)
        if (request is LgRequest.Unsupported) return HomeTvOutcome(request.reason, false)
        return lgSession(tv) { socket ->
            when (request) {
                is LgRequest.Message -> lgDone(lgRequest(socket, 10, request.json), "Erledigt: ${describe(command)}.")
                LgRequest.NeedsChannel -> lgChannel(socket, tv, command)
                LgRequest.NeedsInput -> lgInput(socket, tv, command as HomeCommand.SourceHdmi)
                is LgRequest.Unsupported -> HomeTvOutcome(request.reason, false)
            }
        }
    }

    /** One registered session with the stored client key; [work] runs only once the television accepted it. */
    private fun lgSession(tv: PairedTv, work: (HomeSocket) -> HomeTvOutcome): HomeTvOutcome {
        val key = tv.secret ?: return HomeTvOutcome(LG_UNPAIRED, false, pairingLost = true)
        net.openSocket(LgWebOsMessages.socketUrl(tv.address), tv.address, tv.pin, CONNECT_TIMEOUT_MS).use { socket ->
            if (!socket.send(LgWebOsMessages.register(1, key))) return HomeTvOutcome(BROKEN, false)
            return when (awaitLgRegistration(socket)) {
                null -> HomeTvOutcome(LG_UNREGISTERED, false)
                false -> HomeTvOutcome(LG_NEW_PAIRING, false, pairingLost = true)
                true -> work(socket)
            }
        }
    }

    private fun lgChannel(socket: HomeSocket, tv: PairedTv, command: HomeCommand): HomeTvOutcome {
        val channels = tv.channels.ifEmpty {
            lgRequest(socket, 11, LgWebOsMessages.channelList(11))?.let(LgWebOsMessages::channels).orEmpty()
        }
        val learned = if (tv.channels.isEmpty() && channels.isNotEmpty()) tv.copy(channels = channels) else null
        val match = when (command) {
            is HomeCommand.ChannelNumber -> TvChannels.byNumber(command.number, channels)
            is HomeCommand.ChannelName -> TvChannels.byName(command.spoken, channels)
            else -> TvChannelMatch.None
        }
        return when (match) {
            is TvChannelMatch.Found -> lgDone(lgRequest(socket, 12, LgWebOsMessages.openChannel(12, match.channel)),
                "Erledigt: Sender ${match.channel.name}.", learned)
            is TvChannelMatch.Ambiguous -> HomeTvOutcome(channelQuestion(match.candidates), false, learned, match.candidates)
            TvChannelMatch.None -> HomeTvOutcome(if (channels.isEmpty()) "Der Fernseher hat mir keine Senderliste gegeben."
                else "Diesen Sender finde ich nicht in der Senderliste des Fernsehers.", false, learned)
        }
    }

    private fun lgInput(socket: HomeSocket, tv: PairedTv, command: HomeCommand.SourceHdmi): HomeTvOutcome {
        val inputs = tv.inputs.ifEmpty { lgRequest(socket, 13, LgWebOsMessages.inputList(13))?.let(LgWebOsMessages::inputs).orEmpty() }
        val learned = if (tv.inputs.isEmpty() && inputs.isNotEmpty()) tv.copy(inputs = inputs) else null
        val input = LgWebOsMessages.hdmiInput(command.port, inputs)
            ?: return HomeTvOutcome("Einen Eingang HDMI ${command.port} finde ich am Fernseher nicht.", false, learned)
        return lgDone(lgRequest(socket, 14, LgWebOsMessages.switchInput(14, input)), "Erledigt: ${describe(command)}.", learned)
    }

    private fun lgDone(payload: org.json.JSONObject?, done: String, learned: PairedTv? = null): HomeTvOutcome =
        if (payload != null) HomeTvOutcome(done, true, learned)
        else HomeTvOutcome("Der Fernseher hat den Befehl nicht angenommen.", false, learned)

    /** true registered, false the television asks for a new pairing, null nothing in time. */
    internal fun awaitLgRegistration(socket: HomeSocket): Boolean? {
        val end = System.nanoTime() + CONNECT_WAIT_MS * 1_000_000L
        while (true) {
            val left = (end - System.nanoTime()) / 1_000_000L
            if (left <= 0) return null
            val message = socket.receive(left) as? HomeSocketEvent.Text ?: return null
            when (LgWebOsMessages.reply(message.text)) {
                is LgReply.Registered -> return true
                is LgReply.PairingPrompt, is LgReply.Error -> return false
                else -> Unit
            }
        }
    }

    /** Sends [json] and waits for the accepted response with [id]; null for a refusal, an error or no answer. */
    internal fun lgRequest(socket: HomeSocket, id: Int, json: String): org.json.JSONObject? {
        if (!socket.send(json)) return null
        val end = System.nanoTime() + REQUEST_WAIT_MS * 1_000_000L
        while (true) {
            val left = (end - System.nanoTime()) / 1_000_000L
            if (left <= 0) return null
            val message = socket.receive(left) as? HomeSocketEvent.Text ?: return null
            when (val reply = LgWebOsMessages.reply(message.text)) {
                is LgReply.Response -> if (reply.id == id.toString()) return reply.payload.takeIf { reply.accepted }
                is LgReply.Error -> if (reply.id == id.toString()) return null
                else -> Unit
            }
        }
    }

    // ---- Sony ---------------------------------------------------------------------------------------------------

    private fun pairSony(address: LocalIpv4, name: String, mac: String?): HomePairing {
        net.openStream(address, SonySimpleIpMessages.PORT, CONNECT_TIMEOUT_MS).use { stream ->
            stream.write(SonySimpleIpMessages.powerEnquiry())
            return if (sonyAnswer(stream, "POWR") != null) {
                val tv = PairedTv(HomeAdapter.SONY_SIMPLE_IP, address, name, mac)
                HomePairing.Paired(tv, "Eingetragen: ${tv.label}. Ab jetzt schalte ich ihn ohne Nachfrage.")
            } else HomePairing.NotPaired(SONY_SETTING)
        }
    }

    private fun runSony(tv: PairedTv, command: HomeCommand): HomeTvOutcome {
        val frames = when (val request = SonySimpleIpMessages.request(command)) {
            is SonyRequest.Unsupported -> return HomeTvOutcome(request.reason, false)
            is SonyRequest.Frames -> request.frames
        }
        net.openStream(tv.address, SonySimpleIpMessages.PORT, CONNECT_TIMEOUT_MS).use { stream ->
            for (frame in frames) {
                stream.write(frame)
                val answer = sonyAnswer(stream, String(frame, 3, 4, Charsets.US_ASCII))
                    ?: return HomeTvOutcome("Der Sony-Fernseher hat nicht geantwortet.", false)
                when {
                    answer.notFound -> return HomeTvOutcome("Das hat der Fernseher gerade nicht: ${describe(command)}.", false)
                    answer.error -> return HomeTvOutcome("Der Fernseher hat den Befehl abgelehnt.", false)
                }
            }
        }
        return HomeTvOutcome("Erledigt: ${describe(command)}.", true)
    }

    /** The answer to [command], read message by message; notifications in between are skipped. */
    private fun sonyAnswer(stream: HomeStream, command: String): SonyMessage? {
        repeat(SONY_MAX_READS) {
            val bytes = stream.read(SonySimpleIpMessages.LENGTH, REQUEST_WAIT_MS.toInt()) ?: return null
            val message = SonySimpleIpMessages.messages(bytes)?.singleOrNull() ?: return null
            if (!message.notify && message.command == command) return message
        }
        return null
    }

    companion object {
        const val CONNECT_TIMEOUT_MS = 6_000
        const val PAIR_WAIT_MS = 45_000L
        const val CONNECT_WAIT_MS = 12_000L
        const val REQUEST_WAIT_MS = 5_000L
        const val KEY_GAP_MS = 350L
        const val POWER_CHECK_GAP_MS = 1_500L
        const val POWER_CHECKS = 5
        const val WAKE_CHECKS = 10
        const val INFO_TIMEOUT_MS = 2_500
        const val SEARCH_WINDOW_MS = 3_000L
        private const val SONY_MAX_READS = 8
        val SEARCH_TARGETS = listOf(HomeDeviceCatalog.SAMSUNG_REMOTE, HomeDeviceCatalog.LG_SECOND_SCREEN,
            HomeDeviceCatalog.MEDIA_RENDERER + "1", HomeDeviceCatalog.ROKU_TARGET)

        const val NO_WLAN = "Das Handy ist gerade in keinem WLAN; Geräte zu Hause erreiche ich nur über das WLAN."
        const val NEEDS_MAC = "Zum Einschalten über das Netz brauche ich die Hardware-Adresse (MAC) des Fernsehers. Sie " +
            "steht im Netzwerk-Menü des Fernsehers; sag dann zum Beispiel „Die MAC-Adresse vom Fernseher ist AA:BB:CC:DD:EE:FF“."
        const val SONY_SETTING = "Der Sony-Fernseher antwortet nicht auf die einfache IP-Steuerung. Am Fernseher muss sie " +
            "eingeschaltet sein (Netzwerk → IP-Steuerung → Simple IP control)."
        const val BROKEN = "Die Verbindung zum Fernseher ist abgebrochen."
        const val CERTIFICATE_CHANGED = "Der Fernseher zeigt ein anderes Zertifikat als bei der Kopplung. Ich schalte nichts. " +
            "Wenn es wirklich dein Fernseher ist, sag „Koppel den Fernseher neu“."
        const val SAMSUNG_REFUSED = "Der Fernseher lässt mich nicht mehr verbinden. Sag „Koppel den Fernseher neu“, dann " +
            "bestätigst du es am Fernseher noch einmal."
        const val SAMSUNG_UNCONFIRMED = "Der Fernseher hat die Verbindung nicht bestätigt. Fragt er bei jeder Verbindung nach, " +
            "lässt sich das in seinen Einstellungen zur Geräteverbindung auf „nur beim ersten Mal“ stellen."
        const val LG_UNPAIRED = "Mit dem LG-Fernseher bin ich nicht mehr gekoppelt. Sag „Koppel den Fernseher neu“."
        const val LG_UNREGISTERED = "Der LG-Fernseher hat die Anmeldung nicht bestätigt."
        const val LG_NEW_PAIRING = "Der LG-Fernseher fragt nach einer neuen Kopplung. Sag „Koppel den Fernseher neu“, dann " +
            "bestätigst du es am Fernseher."

        /** The sentence for a television that could not be reached, and whether its pairing is lost (a changed certificate). */
        fun trouble(tv: PairedTv, error: IOException): Pair<String, Boolean> = when (error) {
            is NoWlanException -> NO_WLAN to false
            is CertificateChangedException -> CERTIFICATE_CHANGED to true
            else -> "Der ${tv.adapter.label}-Fernseher antwortet nicht. Er muss eingeschaltet und im selben WLAN sein." to false
        }

        fun channelQuestion(candidates: List<TvChannel>): String =
            "Welchen Sender meinst du: " + candidates.mapIndexed { index, channel ->
                "${index + 1}. ${channel.name}" + (channel.number.takeIf { it.isNotEmpty() }?.let { " (Platz $it)" } ?: "")
            }.joinToString(", ") + "?"

        /** The order in a few words for the owner. */
        fun describe(command: HomeCommand): String = when (command) {
            HomeCommand.PowerOn -> "eingeschaltet"
            HomeCommand.PowerOff -> "ausgeschaltet"
            is HomeCommand.ChannelNumber -> "Sender ${command.number}"
            is HomeCommand.ChannelName -> "Sender"
            HomeCommand.ChannelUp -> "einen Sender weiter"
            HomeCommand.ChannelDown -> "einen Sender zurück"
            is HomeCommand.VolumeSet -> "Lautstärke ${command.level}"
            HomeCommand.VolumeUp -> "lauter"
            HomeCommand.VolumeDown -> "leiser"
            is HomeCommand.Mute -> if (command.on) "Ton aus" else "Ton an"
            is HomeCommand.SourceHdmi -> "Eingang HDMI ${command.port}"
            HomeCommand.HomeScreen -> "Startseite"
            HomeCommand.SourceMenu -> "Quellen-Menü"
        }
    }
}
