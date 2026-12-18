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
    data object Unreadable : LgReply
}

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
    const val MAX_REPLY = 1_000_000
    const val MAX_INPUTS = 32

    /**
     * What the app asks the television's viewer to allow – the smallest set for power, sound, stations and inputs,
     * all names from the SDK's permission lists. A changed set needs a new pairing.
     */
    val PERMISSIONS = listOf("CONTROL_POWER", "CONTROL_AUDIO", "CONTROL_INPUT_TV", "READ_TV_CHANNEL_LIST",
        "READ_CURRENT_CHANNEL", "READ_INPUT_DEVICE_LIST")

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
    }

    /** Reads one text frame from the television. */
    fun reply(text: String?): LgReply {
        if (text == null || text.length > MAX_REPLY) return LgReply.Unreadable
        val message = try { JSONObject(text) } catch (_: Exception) { return LgReply.Unreadable }
        val id = plain(message.opt("id")?.toString().orEmpty(), 40)
        val payload = message.optJSONObject("payload")
        return when (message.optString("type")) {
            "registered" -> payload?.optString("client-key")?.takeIf(CLIENT_KEY::matches)?.let(LgReply::Registered)
                ?: LgReply.Unreadable
            "response" -> when {
                payload == null -> LgReply.Unreadable
                payload.has("pairingType") -> LgReply.PairingPrompt(id)
                else -> LgReply.Response(id, payload.optBoolean("returnValue", true), payload)
            }
            "error" -> LgReply.Error(id, plain(message.optString("error"), 200).ifEmpty { "ohne Angabe" })
            else -> LgReply.Unreadable
        }
    }

    /** The stations of a `getChannelList` response; entries without identifier or name are left out. */
    fun channels(payload: JSONObject): List<TvChannel> {
        val list = payload.optJSONArray("channelList") ?: return emptyList()
        val channels = ArrayList<TvChannel>()
        for (index in 0 until minOf(list.length(), TvChannels.MAX_CHANNELS)) {
            val row = list.optJSONObject(index) ?: continue
            val id = text(row, "channelId", 200) ?: continue
            val name = text(row, "channelName", 80) ?: continue
            // The SDK reads the number with optString: televisions send it as text or as a plain number.
            val number = text(row, "channelNumber", 16) ?: (row.opt("channelNumber") as? Int)?.toString().orEmpty()
            channels += TvChannel(id, number, name)
        }
        return channels
    }

    /** The inputs of a `getExternalInputList` response. */
    fun inputs(payload: JSONObject): List<TvInput> {
        val list = payload.optJSONArray("devices") ?: return emptyList()
        val inputs = ArrayList<TvInput>()
        for (index in 0 until minOf(list.length(), MAX_INPUTS)) {
            val row = list.optJSONObject(index) ?: continue
            val id = text(row, "id", 80) ?: continue
            inputs += TvInput(id, text(row, "label", 80) ?: id)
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
