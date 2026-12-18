package at.heinz.deviceai.smarthome

import org.json.JSONObject
import java.net.URLEncoder
import java.util.Base64

/** What the lane has to do for a command on a Samsung television. */
internal sealed interface SamsungRequest {
    /** Remote keys, sent one after another over one connection. */
    data class Keys(val keys: List<String>) : SamsungRequest
    /** Power on or off: decided against the television's reported power state, see the lane's driver. */
    data class Power(val on: Boolean) : SamsungRequest
    /** The interface has no such command; [reason] is what the owner is told. */
    data class Unsupported(val reason: String) : SamsungRequest
}

/** One event the television sends on the remote-control channel. */
internal sealed interface SamsungEvent {
    /** The channel is open. [token] is the pairing token the television hands out on its first accepted connection. */
    data class Connected(val token: String?) : SamsungEvent
    /** The owner refused the connection at the television (or it was refused earlier and is blocked there). */
    data object Unauthorized : SamsungEvent
    /** Nobody answered the television's prompt in time. */
    data object TimedOut : SamsungEvent
    data class Error(val message: String) : SamsungEvent
    /** The television's own list of its apps (`ed.installedApp.get`); older models answer it, newer ones do not. */
    data class Apps(val apps: List<TvApp>) : SamsungEvent
    /** The television's on-screen keyboard opened (`ms.remote.imeStart`) or closed (`ms.remote.imeEnd`). */
    data class Keyboard(val open: Boolean) : SamsungEvent
    /** The answer to a launch (`ed.apps.launch`): [code] as the television sent it, 200 when it started the app. */
    data class Launch(val code: Int?) : SamsungEvent
    /** An event without meaning for the lane (`ed.edenTV.update`, client lists, touch and voice notices). */
    data object Ignored : SamsungEvent
    data object Unreadable : SamsungEvent
}

/** What the television reports about itself on its REST address (`http://<ip>:8001/api/v2/`). */
internal data class SamsungDeviceInfo(
    /** The television's own name, display text, bounded. */
    val name: String,
    val model: String?,
    /** `on` or `standby` where the model reports it (newer models); null where it does not. */
    val powerState: String?,
    /** The WLAN hardware address, only when the television is connected by WLAN (a cable connection has another). */
    val wlanMac: String?,
    /** true when the television asks for a token on the secure channel (TokenAuthSupport). */
    val tokenAuth: Boolean
)

/** One app's state as the television reports it at `http://<ip>:8001/api/v2/applications/<id>`. */
internal data class SamsungAppState(val app: TvApp, val running: Boolean, val visible: Boolean?)

/**
 * The remote-control messages of Samsung's Tizen televisions (2016 on). Samsung does not publish this interface; the
 * facts are taken from the two best documented open implementations and only the message shapes are rebuilt, no code
 * is copied:
 * - `xchwarze/samsung-tv-ws-api` (LGPL-3.0): WebSocket `wss://<ip>:8002/api/v2/channels/samsung.remote.control` with
 *   the client name in Base64 and, once paired, `token`; keys as `ms.remote.control` with `Cmd: Click`; events
 *   `ms.channel.connect` (with `data.token`), `ms.channel.unauthorized`, `ms.channel.timeOut`, `ms.error`; REST
 *   device information at `http://<ip>:8001/api/v2/`. The owner has to allow the connection at the television.
 * - Home Assistant core, integration `samsungtv` (Apache-2.0): SSDP target
 *   `urn:samsung.com:device:RemoteControlReceiver:1`; the power state from the REST field `PowerState` („on“), power
 *   off with `KEY_POWER`, a station number as digit keys followed by `KEY_ENTER`, the WLAN address `wifiMac` for
 *   waking the set.
 *
 * Pure message code: nothing is connected here. Every reply is untrusted and bounded before it is read.
 */
internal object SamsungTvMessages {
    const val REST_PORT = 8001
    const val SECURE_PORT = 8002
    /** The name the television shows in its list of connected devices; a product word, never the owner's name. */
    const val CLIENT_NAME = "Continuum"
    const val MAX_REPLY = 64_000
    const val MAX_INFO = 32_000

    /** The keys this lane ever sends; anything else is refused before it reaches the socket. */
    val KEYS: Set<String> = setOf("KEY_POWER", "KEY_VOLUP", "KEY_VOLDOWN", "KEY_MUTE", "KEY_CHUP", "KEY_CHDOWN",
        "KEY_ENTER", "KEY_HOME", "KEY_SOURCE") + (0..9).map { "KEY_$it" }

    private val TOKEN = Regex("[A-Za-z0-9_-]{1,64}")
    private val MAC = Regex("[0-9A-Fa-f]{2}(?::[0-9A-Fa-f]{2}){5}")

    fun validToken(token: String?): Boolean = token != null && TOKEN.matches(token)

    /** The secure remote-control channel of the television at [address]; with the [token] of an earlier pairing. */
    fun remoteUrl(address: LocalIpv4, token: String?): String {
        require(token == null || validToken(token)) { "Not a token." }
        val name = URLEncoder.encode(Base64.getEncoder().encodeToString(CLIENT_NAME.toByteArray(Charsets.UTF_8)), "UTF-8")
        return "wss://${address.text}:$SECURE_PORT/api/v2/channels/samsung.remote.control?name=$name" +
            (token?.let { "&token=$it" } ?: "")
    }

    /** The REST path of the device information (on [REST_PORT], plain HTTP inside the home network). */
    const val INFO_PATH = "/api/v2/"

    /** One key press („Click“) of the remote control. */
    fun key(key: String): String {
        require(key in KEYS) { "Not a key of this lane." }
        return JSONObject().put("method", "ms.remote.control").put("params", JSONObject()
            .put("Cmd", "Click").put("DataOfCmd", key).put("Option", "false").put("TypeOfRemote", "SendRemoteKey"))
            .toString()
    }

    fun request(command: HomeCommand): SamsungRequest = when (command) {
        HomeCommand.PowerOn -> SamsungRequest.Power(true)
        HomeCommand.PowerOff -> SamsungRequest.Power(false)
        // Home Assistant tunes a station number as its digits followed by ENTER.
        is HomeCommand.ChannelNumber -> SamsungRequest.Keys(command.number.toString().map { "KEY_$it" } + "KEY_ENTER")
        is HomeCommand.ChannelName -> SamsungRequest.Unsupported("Beim Samsung-Fernseher kann diese Schnittstelle die " +
            "Senderliste nicht lesen; sag mir die Nummer des Senders, zum Beispiel „schalte auf 4“.")
        HomeCommand.ChannelUp -> SamsungRequest.Keys(listOf("KEY_CHUP"))
        HomeCommand.ChannelDown -> SamsungRequest.Keys(listOf("KEY_CHDOWN"))
        HomeCommand.VolumeUp -> SamsungRequest.Keys(listOf("KEY_VOLUP"))
        HomeCommand.VolumeDown -> SamsungRequest.Keys(listOf("KEY_VOLDOWN"))
        is HomeCommand.VolumeSet -> SamsungRequest.Unsupported("Eine genaue Lautstärke kann ich beim Samsung-Fernseher " +
            "über die Fernbedienung nicht einstellen, nur lauter und leiser.")
        // The key toggles; the television does not report the result, the lane says so.
        is HomeCommand.Mute -> SamsungRequest.Keys(listOf("KEY_MUTE"))
        is HomeCommand.SourceHdmi -> SamsungRequest.Unsupported("Einen bestimmten HDMI-Eingang kann ich beim " +
            "Samsung-Fernseher nicht direkt wählen; ich kann das Quellen-Menü öffnen („Quelle am Fernseher“).")
        HomeCommand.HomeScreen -> SamsungRequest.Keys(listOf("KEY_HOME"))
        HomeCommand.SourceMenu -> SamsungRequest.Keys(listOf("KEY_SOURCE"))
    }

    /** Reads one text frame of the remote-control channel. */
    fun event(text: String?): SamsungEvent {
        val message = HomeJson.objectOrNull(text, MAX_REPLY) ?: return SamsungEvent.Unreadable
        val name = message.opt("event") as? String ?: return SamsungEvent.Unreadable
        val data = message.optJSONObject("data")
        return when (name) {
            "ms.channel.connect" -> SamsungEvent.Connected((data?.opt("token") as? String)?.takeIf(::validToken))
            "ms.channel.unauthorized" -> SamsungEvent.Unauthorized
            "ms.channel.timeOut" -> SamsungEvent.TimedOut
            "ms.error" -> SamsungEvent.Error(HomeDeviceCatalog.plain((data?.opt("message") as? String).orEmpty(), 160)
                .ifEmpty { "ohne Angabe" })
            "ed.installedApp.get" -> SamsungEvent.Apps(installed(data))
            "ms.remote.imeStart" -> SamsungEvent.Keyboard(true)
            "ms.remote.imeEnd" -> SamsungEvent.Keyboard(false)
            "ed.apps.launch" -> SamsungEvent.Launch(launchCode(message.opt("data")))
            // `ed.edenTV.update`, `ms.channel.clientConnect`, touch and voice notices: nothing the lane waits for.
            else -> SamsungEvent.Ignored
        }
    }

    // ---- apps and text (the television's own app list, launching one, typing into its open keyboard) -----------
    //
    // Message shapes after `xchwarze/samsung-tv-ws-api` (LGPL-3.0, samsungtvws/remote.py and event.py; facts only,
    // no code copied): `ChannelEmitCommand.get_installed_app` („not available on all TVs“), `launch_app` with
    // `action_type` DEEP_LINK or NATIVE_LAUNCH („app_type == 2 ? 'DEEP_LINK' : 'NATIVE_LAUNCH'“), `text_received`
    // („Some TVs require this broadcast before accepting text“), `SendInputString` with the text in Base64, the events
    // `ms.remote.imeStart`/`ms.remote.imeEnd`, and rest.py's `applications/<id>` for one app's state. Home Assistant
    // core (samsungtv, Apache-2.0) launches with DEEP_LINK and waits a few seconds for the list „as some TVs simply
    // ignore the request“. Samsung documents none of this: nicht offiziell, am Gerät zu bestätigen.

    /** Asks for the list of installed apps. */
    fun installedApps(): String = JSONObject().put("method", "ms.channel.emit")
        .put("params", JSONObject().put("event", "ed.installedApp.get").put("to", "host")).toString()

    /** Starts [app]: DEEP_LINK for a web app (`app_type` 2) and where the type is unknown, else NATIVE_LAUNCH. */
    fun launch(app: TvApp): String {
        val action = if (app.kind == null || app.kind == 2) "DEEP_LINK" else "NATIVE_LAUNCH"
        return JSONObject().put("method", "ms.channel.emit").put("params", JSONObject()
            .put("event", "ed.apps.launch").put("to", "host")
            .put("data", JSONObject().put("action_type", action).put("appId", app.id).put("metaTag", ""))).toString()
    }

    /** The broadcast sent once before the first text of a keyboard session. */
    fun textReceived(): String = JSONObject().put("method", "ms.channel.emit")
        .put("params", JSONObject().put("event", "custom.remote.textReceived").put("to", "broadcast")).toString()

    /**
     * [text] for the keyboard the television reported open, as Base64 of its UTF-8 bytes. Neither ENTER nor
     * `SendInputEnd` follows, ever: confirming the field (a search, but also a login or a purchase) stays the owner's.
     */
    fun inputString(text: String): String {
        require(TvTyping.allowed(text)) { "Not text to type." }
        return JSONObject().put("method", "ms.remote.control").put("params", JSONObject()
            .put("Cmd", Base64.getEncoder().encodeToString(text.toByteArray(Charsets.UTF_8)))
            .put("DataOfCmd", "base64").put("TypeOfRemote", "SendInputString")).toString()
    }

    /** The REST path of one app's state (GET only; the same path would also install or close an app). */
    fun appPath(appId: String): String {
        require(TvApps.validId(appId)) { "Not an app id." }
        return "/api/v2/applications/$appId"
    }

    /** The state of [appId] from its REST answer; null when the answer is not one for exactly that app. */
    fun appState(body: String?, appId: String): SamsungAppState? {
        val root = HomeJson.objectOrNull(body, MAX_INFO) ?: return null
        if (root.opt("id") != appId) return null
        val name = (root.opt("name") as? String)?.let { HomeDeviceCatalog.plain(it, TvApps.MAX_NAME) }?.takeIf { it.isNotEmpty() }
            ?: return null
        val app = runCatching { TvApp(appId, name) }.getOrNull() ?: return null
        return SamsungAppState(app, root.opt("running") == true, root.opt("visible") as? Boolean)
    }

    /** The library's fixture of the launch answer carries `"data": 200`; a whole number only, anything else is none. */
    private fun launchCode(value: Any?): Int? {
        if (value is Int) return value
        if (value is Long && value in 0L..999L) return value.toInt()
        return null
    }

    /** The apps of an `ed.installedApp.get` event: `data.data[]` with `appId`, `name` and `app_type`. */
    private fun installed(data: JSONObject?): List<TvApp> {
        val list = data?.optJSONArray("data") ?: return emptyList()
        val apps = ArrayList<TvApp>()
        for (index in 0 until minOf(list.length(), TvApps.MAX_APPS)) {
            val row = list.optJSONObject(index) ?: continue
            val id = (row.opt("appId") as? String)?.takeIf(TvApps::validId) ?: continue
            val name = (row.opt("name") as? String)?.let { HomeDeviceCatalog.plain(it, TvApps.MAX_NAME) }?.takeIf { it.isNotEmpty() } ?: continue
            runCatching { TvApp(id, name, (row.opt("app_type") as? Int)?.takeIf { it in 0..99 }) }.getOrNull()?.let { apps += it }
        }
        return apps.distinctBy { it.id }
    }

    /** The device information of the REST answer, or null when it is not one of a Samsung television. */
    fun deviceInfo(body: String?): SamsungDeviceInfo? {
        val root = HomeJson.objectOrNull(body, MAX_INFO) ?: return null
        val device = root.optJSONObject("device") ?: return null
        fun text(key: String, max: Int): String? =
            (device.opt(key) as? String)?.let { HomeDeviceCatalog.plain(it, max) }?.takeIf { it.isNotEmpty() }
        val type = text("type", 60) ?: (root.opt("type") as? String).orEmpty()
        if (!type.contains("Samsung", ignoreCase = true)) return null
        val name = text("name", 60) ?: (root.opt("name") as? String)?.let { HomeDeviceCatalog.plain(it, 60) }
            ?.takeIf { it.isNotEmpty() } ?: "Samsung-Fernseher"
        val power = text("PowerState", 20)?.lowercase()?.takeIf { it == "on" || it == "standby" }
        val wired = text("networkType", 20).equals("wired", ignoreCase = true)
        val mac = text("wifiMac", 17)?.takeIf { !wired && MAC.matches(it) && WakeOnLan.hardwareAddress(it) != null }?.uppercase()
        return SamsungDeviceInfo(name, text("modelName", 40), power, mac, text("TokenAuthSupport", 8) == "true")
    }
}
