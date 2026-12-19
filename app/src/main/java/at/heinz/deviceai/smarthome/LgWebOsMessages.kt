package at.heinz.deviceai.smarthome

import org.json.JSONArray
import org.json.JSONObject

/** What the lane has to send for a command, or why it cannot send it yet. */
internal sealed interface LgRequest {
    data class Message(val json: String) : LgRequest
    /** A station order: resolve it in the television's station list first, then [LgWebOsMessages.openChannel]. */
    data object NeedsChannel : LgRequest
    /** A source order: resolve it in the television's input list first, then [LgWebOsMessages.switchInput]. */
    data object NeedsInput : LgRequest
    /** The interface has no such command; [reason] is what the owner is told. */
    data class Unsupported(val reason: String) : LgRequest
}

internal sealed interface LgReply {
    /** Pairing is complete; [clientKey] is the secret to store and to send with every later registration. */
    data class Registered(val clientKey: String) : LgReply
    /** The television is asking its viewer to allow the connection; nothing is paired yet. */
    data class PairingPrompt(val id: String) : LgReply
    data class Response(val id: String, val accepted: Boolean, val payload: JSONObject) : LgReply
    data class Error(val id: String, val message: String) : LgReply
    /** The television's greeting (`hello`), which LG's SDK exchanges before registering; it carries nothing needed. */
    data object Hello : LgReply
    data object Unreadable : LgReply
}

/** The television's keyboard: a field has the focus; [hidden] when it is a password or PIN field (or unknown). */
internal data class LgKeyboard(val focused: Boolean, val hidden: Boolean)

/** One external input as the television lists it. */
internal data class TvInput(val id: String, val label: String)

/**
 * The messages of LG's webOS television interface (SSAP over a WebSocket), written after LG's own open
 * implementation: Connect SDK for Android, `WebOSTVServiceSocketClient`, `WebOSTVService` and `WebOSTVDeviceService`
 * (Copyright LG Electronics, Apache License 2.0, https://github.com/ConnectSDK/Connect-SDK-Android-Core). No code
 * is copied; the packet shapes, the `ssap://` addresses and the permission names are taken from it.
 *
 * Pure message code: nothing is connected here. Every reply is untrusted input and is bounded before it is read.
 */
internal object LgWebOsMessages {
    /** The SDK connects with `wss://<address>:3001`; the television's certificate is its own, not a public one. */
    const val SECURE_PORT = 3001
    /**
     * One reply of the television. The station list comes as one reply, and real ones reach several megabytes
     * (openHAB's LG binding: 4 316 809 bytes on webOS 8, its limit raised to 5 MB); bounded in nesting by [HomeJson].
     */
    const val MAX_REPLY = 6_000_000
    const val MAX_INPUTS = 32

    /**
     * What the app asks the television's viewer to allow – the smallest set for power, sound, stations and inputs,
     * and for its apps: LAUNCH (start an app), READ_INSTALLED_APPS (its app list), READ_RUNNING_APPS (which app is
     * in front) and CONTROL_INPUT_TEXT (text into its open keyboard). All names from the SDK's permission lists
     * (`kWebOSTVServiceOpenPermissions`, `…ProtectedPermissions`, `…PersonalActivityPermissions`). A changed set needs
     * a new pairing: a television paired with the earlier set asks again, and the lane says „Koppel den Fernseher neu“.
     */
    val PERMISSIONS = listOf("CONTROL_POWER", "CONTROL_AUDIO", "CONTROL_INPUT_TV", "READ_TV_CHANNEL_LIST",
        "READ_CURRENT_CHANNEL", "READ_INPUT_DEVICE_LIST", "LAUNCH", "READ_INSTALLED_APPS", "READ_RUNNING_APPS",
        "CONTROL_INPUT_TEXT")

    private val CLIENT_KEY = Regex("[A-Za-z0-9_-]{8,128}")

    fun socketUrl(address: LocalIpv4): String = "wss://${address.text}:$SECURE_PORT"

    /**
     * The registration that opens a session. Without [clientKey] the television shows its viewer a prompt and
     * answers with a key once he agrees; with the stored key it answers at once.
     */
    fun register(id: Int, clientKey: String?): String {
        require(id in 1..1_000_000)
        require(clientKey == null || CLIENT_KEY.matches(clientKey)) { "Not a client key." }
        val payload = JSONObject()
        if (clientKey != null) payload.put("client-key", clientKey)
        payload.put("manifest", JSONObject().put("manifestVersion", 1).put("permissions", JSONArray(PERMISSIONS)))
        return JSONObject().put("type", "register").put("id", id).put("payload", payload).toString()
    }

    fun channelList(id: Int): String = request(id, "ssap://tv/getChannelList", null)

    fun inputList(id: Int): String = request(id, "ssap://tv/getExternalInputList", null)

    fun openChannel(id: Int, channel: TvChannel): String =
        request(id, "ssap://tv/openChannel", JSONObject().put("channelId", channel.id))

    fun switchInput(id: Int, input: TvInput): String =
        request(id, "ssap://tv/switchInput", JSONObject().put("inputId", input.id))

    // ---- apps and text (SDK: `getLaunchPoints`, `launchAppWithInfo`, `launchYouTube`, `getRunningApp`,
    // `WebOSTVKeyboardInput`; the subscription type „subscribe“ is ServiceCommand.TYPE_SUB) ---------------------------

    /** The television's launcher entries, its apps among them (`launchPoints[]` with `id` and `title`). */
    fun launchPoints(id: Int): String = request(id, "ssap://com.webos.applicationManager/listLaunchPoints", null)

    /** Starts the app [appId]; [contentId] for a YouTube video, the way the SDK's `launchYouTube` sends it. */
    fun launch(id: Int, appId: String, contentId: String? = null): String {
        require(TvApps.validId(appId)) { "Not an app id." }
        val payload = JSONObject().put("id", appId)
        if (contentId != null) {
            require(contentId.length <= 200 && contentId.all { it in '!'..'~' }) { "Not a content id." }
            payload.put("contentId", contentId).put("params", JSONObject().put("contentId", contentId))
        }
        return request(id, "ssap://system.launcher/launch", payload)
    }

    /** Which app is in front (`appId`). */
    fun foregroundApp(id: Int): String = request(id, "ssap://com.webos.applicationManager/getForegroundAppInfo", null)

    /** Subscribes to the television's keyboard: every change arrives as a response with this id. */
    fun keyboard(id: Int): String {
        require(id in 1..1_000_000)
        return JSONObject().put("type", "subscribe").put("id", id.toString())
            .put("uri", "ssap://com.webos.service.ime/registerRemoteKeyboard").toString()
    }

    /** [text] into the focused field, appended (`replace` 0, as the SDK sends it); never ENTER after it. */
    fun insertText(id: Int, text: String): String {
        require(TvTyping.allowed(text)) { "Not text to type." }
        return request(id, "ssap://com.webos.service.ime/insertText", JSONObject().put("text", text).put("replace", 0))
    }

    /** The apps among the launch points; entries without identifier or title are left out. */
    fun apps(payload: JSONObject): List<TvApp> {
        val list = payload.optJSONArray("launchPoints") ?: payload.optJSONArray("apps") ?: return emptyList()
        val apps = ArrayList<TvApp>()
        for (index in 0 until minOf(list.length(), TvApps.MAX_APPS)) {
            val row = list.optJSONObject(index) ?: continue
            val id = text(row, "id", 128)?.takeIf(TvApps::validId) ?: continue
            val name = text(row, "title", 120)?.let { HomeDeviceCatalog.plain(it, TvApps.MAX_NAME) }?.takeIf { it.isNotEmpty() } ?: continue
            runCatching { TvApp(id, name) }.getOrNull()?.let { apps += it }
        }
        return apps.distinctBy { it.id }
    }

    /** The app in front, from a `getForegroundAppInfo` response. */
    fun foregroundAppId(payload: JSONObject): String? = text(payload, "appId", 128)?.takeIf(TvApps::validId)

    /**
     * The keyboard state of a `registerRemoteKeyboard` event: null when the event names no field. [LgKeyboard.hidden]
     * marks a password or PIN field (`hiddenText`); the lane never types into one.
     */
    fun keyboardState(payload: JSONObject): LgKeyboard? {
        val widget = payload.optJSONObject("currentWidget") ?: return null
        // The SDK reads `hiddenText` only where present; a field typed as a password, PIN or number counts as hidden too.
        val type = (widget.opt("contentType") as? String)?.lowercase().orEmpty()
        val hidden = widget.opt("hiddenText") == true || listOf("password", "pin", "number").any { it in type }
        return LgKeyboard(widget.opt("focus") == true, hidden)
    }

    fun command(id: Int, command: HomeCommand): LgRequest = when (command) {
        // The SDK's own powerOn() answers „not supported“: a television that is off does not listen on this socket.
        HomeCommand.PowerOn -> LgRequest.Unsupported("Über diese Schnittstelle lässt sich ein LG-Fernseher nicht " +
            "einschalten; dafür braucht es das Aufwecken über das Netzwerk (Wake-on-LAN), das am Fernseher erlaubt sein muss.")
        HomeCommand.PowerOff -> LgRequest.Message(request(id, "ssap://system/turnOff", null))
        HomeCommand.ChannelUp -> LgRequest.Message(request(id, "ssap://tv/channelUp", null))
        HomeCommand.ChannelDown -> LgRequest.Message(request(id, "ssap://tv/channelDown", null))
        HomeCommand.VolumeUp -> LgRequest.Message(request(id, "ssap://audio/volumeUp", null))
        HomeCommand.VolumeDown -> LgRequest.Message(request(id, "ssap://audio/volumeDown", null))
        is HomeCommand.VolumeSet -> LgRequest.Message(request(id, "ssap://audio/setVolume", JSONObject().put("volume", command.level)))
        is HomeCommand.Mute -> LgRequest.Message(request(id, "ssap://audio/setMute", JSONObject().put("mute", command.on)))
        is HomeCommand.ChannelNumber, is HomeCommand.ChannelName -> LgRequest.NeedsChannel
        is HomeCommand.SourceHdmi -> LgRequest.NeedsInput
        // Home and the source menu are keys of LG's second, pointer-input socket, which this lane does not open.
        HomeCommand.HomeScreen, HomeCommand.SourceMenu -> LgRequest.Unsupported("Diese Taste kann ich beim " +
            "LG-Fernseher noch nicht senden; Ein, Aus, Sender, Lautstärke, Ton und HDMI-Eingang gehen.")
    }

    /**
     * Reads one text frame from the television. The frame is bounded in length and in nesting before it is parsed
     * ([HomeJson]); the type and the client key must be text, a number in their place is not accepted.
     */
    fun reply(text: String?): LgReply {
        val message = HomeJson.objectOrNull(text, MAX_REPLY) ?: return LgReply.Unreadable
        val id = plain(message.opt("id")?.toString().orEmpty(), 40)
        val payload = message.optJSONObject("payload")
        return when (message.opt("type") as? String) {
            "registered" -> (payload?.opt("client-key") as? String)?.takeIf(CLIENT_KEY::matches)?.let(LgReply::Registered)
                ?: LgReply.Unreadable
            "response" -> when {
                payload == null -> LgReply.Unreadable
                payload.has("pairingType") -> LgReply.PairingPrompt(id)
                else -> LgReply.Response(id, accepted(payload), payload)
            }
            "error" -> LgReply.Error(id, plain(message.optString("error"), 200).ifEmpty { "ohne Angabe" })
            "hello" -> LgReply.Hello
            else -> LgReply.Unreadable
        }
    }

    /**
     * The SDK takes every response with a payload as success; a response that names an error or says `returnValue`
     * false is not one here. Only a literal `true` or a payload without any error field counts.
     */
    private fun accepted(payload: JSONObject): Boolean = when (val value = payload.opt("returnValue")) {
        null -> !payload.has("errorCode") && !payload.has("errorText")
        is Boolean -> value && !payload.has("errorCode")
        else -> false
    }

    /**
     * The stations of a `getChannelList` response; entries without identifier or name are left out. Names are display
     * text from the television: control characters and the stage's separators are removed.
     */
    fun channels(payload: JSONObject): List<TvChannel> {
        val list = payload.optJSONArray("channelList") ?: return emptyList()
        val channels = ArrayList<TvChannel>()
        for (index in 0 until minOf(list.length(), TvChannels.MAX_CHANNELS)) {
            val row = list.optJSONObject(index) ?: continue
            val id = text(row, "channelId", 200) ?: continue
            val name = text(row, "channelName", 80)?.let { HomeDeviceCatalog.plain(it, 80) }?.takeIf { it.isNotEmpty() } ?: continue
            channels += TvChannel(id, number(row.opt("channelNumber")), name)
        }
        return channels
    }

    /** The SDK reads the number with optString: televisions send it as text (`4`, `4-1`) or as a plain number. */
    private fun number(value: Any?): String = when (value) {
        is String -> value.takeIf { it.length <= 16 && it.all { c -> c in '0'..'9' || c == '-' || c == '.' } }.orEmpty()
        is Int, is Long -> (value as Number).toLong().takeIf { it in 0..99_999 }?.toString().orEmpty()
        // Android's reader gives a Double for `8.0`, other readers a BigDecimal: only a whole number counts.
        is Number -> value.toDouble().takeIf { it in 0.0..99_999.0 && it == Math.floor(it) }?.toLong()?.toString().orEmpty()
        else -> ""
    }

    /** The inputs of a `getExternalInputList` response. */
    fun inputs(payload: JSONObject): List<TvInput> {
        val list = payload.optJSONArray("devices") ?: return emptyList()
        val inputs = ArrayList<TvInput>()
        for (index in 0 until minOf(list.length(), MAX_INPUTS)) {
            val row = list.optJSONObject(index) ?: continue
            val id = text(row, "id", 80) ?: continue
            inputs += TvInput(id, text(row, "label", 80)?.let { HomeDeviceCatalog.plain(it, 80) }?.ifEmpty { null } ?: id)
        }
        return inputs
    }

    /** The one input that is HDMI [port] by its identifier or label (`HDMI_2`, `HDMI 2`, `HDMI2`); null otherwise. */
    fun hdmiInput(port: Int, inputs: List<TvInput>): TvInput? {
        val wanted = "hdmi$port"
        fun form(value: String) = value.lowercase().filter { it in 'a'..'z' || it in '0'..'9' }
        return inputs.filter { form(it.id) == wanted }.ifEmpty { inputs.filter { form(it.label) == wanted } }.singleOrNull()
    }

    private fun request(id: Int, uri: String, payload: JSONObject?): String {
        require(id in 1..1_000_000)
        val packet = JSONObject().put("type", "request").put("id", id.toString()).put("uri", uri)
        if (payload != null) packet.put("payload", payload)
        return packet.toString()
    }

    /** A text field of a reply: present, a string, without control characters, not longer than [max]. */
    private fun text(row: JSONObject, key: String, max: Int): String? {
        val value = row.opt(key) as? String ?: return null
        if (value.isEmpty() || value.length > max || value.any { it.isISOControl() }) return null
        return value
    }

    private fun plain(raw: String, max: Int): String = raw.filterNot { it.isISOControl() }.take(max).trim()
}
