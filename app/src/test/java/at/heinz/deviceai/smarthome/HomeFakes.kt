package at.heinz.deviceai.smarthome

import android.content.Context
import android.content.Intent
import at.heinz.deviceai.cognitive.ApprovedWebResearchSession
import at.heinz.deviceai.cognitive.InternetAccessMode
import at.heinz.deviceai.cognitive.WebToolRequest
import at.heinz.deviceai.lanes.OwnerAreaHost
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.util.Base64

/*
 * Test doubles for the home lane: a home network with invented televisions, a host without Android, a store in
 * memory. Addresses, names, tokens and keys are made up; nothing here talks to a real device.
 */

internal fun ssdpAnswer(address: String, target: String): SsdpAnswer {
    val text = "HTTP/1.1 200 OK\r\nLOCATION: http://$address:9197/dmr\r\nST: $target\r\nUSN: uuid:fake-${address.replace('.', '-')}::$target\r\n\r\n"
    val bytes = text.toByteArray(Charsets.US_ASCII)
    return checkNotNull(SsdpMessages.parse(bytes, bytes.size, address))
}

/** A DIAL search answer of the television at [address]: its description on the port the Samsung fake serves it. */
internal fun dialAnswer(address: String): SsdpAnswer {
    val text = "HTTP/1.1 200 OK\r\nLOCATION: http://$address:${FakeSamsungTv.DIAL_PORT}/nservice/\r\nST: ${DialMessages.TARGET}\r\n" +
        "USN: uuid:fake-dial-${address.replace('.', '-')}::${DialMessages.TARGET}\r\n\r\n"
    val bytes = text.toByteArray(Charsets.US_ASCII)
    return checkNotNull(SsdpMessages.parse(bytes, bytes.size, address))
}

/** One device of the invented home network. */
internal interface FakeDevice {
    fun http(port: Int, path: String): HomeHttpResponse? = null
    /** Any request; a plain GET goes to [http]. */
    fun request(port: Int, method: String, path: String, body: String?, contentType: String?): HomeHttpResponse? =
        if (method == "GET" && body == null) http(port, path) else null
    fun socket(url: String, pin: String?): HomeSocket? = null
    fun stream(port: Int): HomeStream? = null
    fun woken(packet: ByteArray) {}
}

internal class FakeHomeNet : HomeTransport {
    var answers: List<SsdpAnswer> = emptyList()
    val devices = HashMap<String, FakeDevice>()
    val searches = mutableListOf<List<String>>()
    val opened = mutableListOf<String>()
    val wakes = mutableListOf<Pair<ByteArray, LocalIpv4>>()
    var paused = 0L
    var noWlan = false
    /** Everything that left the phone, in order: the lane must do nothing outward before the owner's yes. */
    val outward = mutableListOf<String>()
    /** Every HTTP request, „GET 192.168.1.20:8001/api/v2/“; reading is not outward, anything else is. */
    val requests = mutableListOf<String>()

    override fun search(targets: List<String>, windowMillis: Long): List<SsdpAnswer> {
        if (noWlan) throw NoWlanException()
        searches += targets
        outward += "search"
        return answers.filter { it.target in targets || SsdpMessages.ALL in targets }
    }

    override fun http(address: LocalIpv4, port: Int, method: String, path: String, timeoutMillis: Int, body: String?,
                      contentType: String?): HomeHttpResponse {
        if (noWlan) throw NoWlanException()
        requests += "$method ${address.text}:$port$path"
        if (method != "GET") outward += "http $method ${address.text}:$port$path"
        return devices[address.text]?.request(port, method, path, body, contentType) ?: throw IOException("refused")
    }

    override fun openSocket(url: String, address: LocalIpv4, pin: String?, timeoutMillis: Int): HomeSocket {
        if (noWlan) throw NoWlanException()
        opened += url
        outward += "socket $url"
        return devices[address.text]?.socket(url, pin) ?: throw IOException("refused")
    }

    override fun openStream(address: LocalIpv4, port: Int, timeoutMillis: Int): HomeStream {
        if (noWlan) throw NoWlanException()
        outward += "stream ${address.text}:$port"
        return devices[address.text]?.stream(port) ?: throw IOException("refused")
    }

    override fun wake(packet: ByteArray, address: LocalIpv4) {
        wakes += packet to address
        outward += "wake ${address.text}"
        devices.values.forEach { it.woken(packet) }
    }

    override fun pause(millis: Long) {
        paused += millis
    }
}

internal class FakeSocket(override val certificatePin: String?, private val respond: (String) -> List<String>,
                          first: List<String> = emptyList()) : HomeSocket {
    private val inbox = ArrayDeque<HomeSocketEvent>(first.map { HomeSocketEvent.Text(it) })
    val sent = mutableListOf<String>()
    var closed = false

    override fun send(text: String): Boolean {
        if (closed) return false
        sent += text
        respond(text).forEach { inbox.addLast(HomeSocketEvent.Text(it)) }
        return true
    }

    override fun receive(timeoutMillis: Long): HomeSocketEvent = inbox.removeFirstOrNull() ?: HomeSocketEvent.Quiet
    override fun close() { closed = true }
}

/**
 * A Samsung television: REST information on 8001, the remote channel on 8002, waking by its WLAN address; its apps
 * on the channel (`ed.installedApp.get`, `ed.apps.launch`), at its REST address (`/api/v2/applications/<id>`), its
 * keyboard and, when asked, DIAL (description on 7678, YouTube on 8080). Identifiers from the community list.
 */
internal class FakeSamsungTv(val address: String, var state: String = "on", var ownerAllows: Boolean = true,
                             val token: String = "55555555", val pin: String = "ab".repeat(32),
                             val mac: String = "A0:B1:C2:D3:E4:F5", val reportsState: Boolean = true) : FakeDevice {
    val keys = mutableListOf<String>()
    var prompts = 0
    /** The apps on the set: identifier, name, `app_type`. */
    var apps: List<Triple<String, String, Int>> = listOf(Triple("3201907018807", "Netflix", 2),
        Triple("111299001912", "YouTube", 2), Triple("3201611010983", "YouTube Kids", 2),
        Triple("3201901017640", "Disney+", 2), Triple("org.tizen.browser", "Internet", 4))
    /** Older sets answer `ed.installedApp.get`; newer ones ignore it. */
    var listsApps = true
    /** The REST address answers for apps. */
    var restApps = true
    /** The launch answer as in the library's fixture; null sends none. */
    var launchCode: Int? = 200
    /** The app in front. */
    var front: String? = null
    /** A launched app comes to the front; false: the set acknowledges the launch but shows nothing. */
    var opensApps = true
    /** The owner opens the search while the lane waits: the set reports its keyboard on the connection. */
    var keyboardOpens = false
    /** `TypeOfRemote` of every remote-control message and every emitted event, in order. */
    val remote = mutableListOf<String>()
    val emitted = mutableListOf<String>()
    /** „<appId> <action_type>“ of every launch. */
    val launched = mutableListOf<String>()
    /** The decoded text of every `SendInputString`. */
    val typed = mutableListOf<String>()
    var dial = false
    var dialStatus = 201
    val dialBodies = mutableListOf<String>()
    val dialTypes = mutableListOf<String>()

    override fun http(port: Int, path: String): HomeHttpResponse? {
        if (state == "off") return null
        if (port == DIAL_PORT && dial && path == "/nservice/") {
            return HomeHttpResponse(200, mapOf("application-url" to "http://$address:8080/ws/apps/"), "<root/>")
        }
        if (port != SamsungTvMessages.REST_PORT) return null
        if (path.startsWith(APPS_PATH)) {
            if (!restApps || state != "on") return null
            val id = path.removePrefix(APPS_PATH)
            val app = apps.firstOrNull { it.first == id } ?: return HomeHttpResponse(404, emptyMap(), """{"code":404}""")
            return HomeHttpResponse(200, emptyMap(), JSONObject().put("id", id).put("name", app.second)
                .put("running", front == id).put("visible", front == id).put("version", "1.0.0").toString())
        }
        if (path != SamsungTvMessages.INFO_PATH) return null
        val device = JSONObject().put("type", "Samsung SmartTV").put("name", "[TV] Wohnzimmer").put("modelName", "QE00TEST")
            .put("networkType", "wireless").put("wifiMac", mac.lowercase())
        if (reportsState) device.put("PowerState", state)
        return HomeHttpResponse(200, emptyMap(), JSONObject().put("device", device).toString())
    }

    override fun request(port: Int, method: String, path: String, body: String?, contentType: String?): HomeHttpResponse? {
        if (method == "POST" && dial && port == 8080 && path == "/ws/apps/YouTube" && state == "on") {
            dialBodies += body.orEmpty()
            dialTypes += contentType.orEmpty()
            return HomeHttpResponse(dialStatus, emptyMap(), "")
        }
        return if (method == "GET" && body == null) http(port, path) else null
    }

    override fun socket(url: String, pin: String?): HomeSocket? {
        if (state != "on") return null
        if (pin != null && pin != this.pin) throw CertificateChangedException()
        val known = url.endsWith("&token=$token")
        if (!known) prompts++
        val allowed = known || ownerAllows
        val first = mutableListOf("""{"event":"ed.edenTV.update","data":{}}""", if (allowed) JSONObject()
            .put("event", "ms.channel.connect").put("data", JSONObject().put("token", token).put("id", "x")).toString()
            else """{"event":"ms.channel.unauthorized"}""")
        if (allowed && keyboardOpens) first += """{"event":"ms.remote.imeStart","data":"","from":"host"}"""
        return FakeSocket(this.pin, { text -> answer(JSONObject(text)) }, first)
    }

    private fun answer(message: JSONObject): List<String> {
        val params = message.getJSONObject("params")
        if (message.getString("method") == "ms.remote.control") {
            remote += params.getString("TypeOfRemote")
            when (params.getString("TypeOfRemote")) {
                "SendRemoteKey" -> {
                    val key = params.getString("DataOfCmd")
                    keys += key
                    if (key == "KEY_POWER") state = if (state == "on") "standby" else "on"
                }
                "SendInputString" -> typed += String(Base64.getDecoder().decode(params.getString("Cmd")), Charsets.UTF_8)
            }
            return emptyList()
        }
        val event = params.getString("event")
        emitted += event
        return when (event) {
            "ed.installedApp.get" -> if (!listsApps) emptyList() else listOf(JSONObject().put("event", event).put("from", "host")
                .put("data", JSONObject().put("data", JSONArray(apps.map { (id, name, type) ->
                    JSONObject().put("appId", id).put("app_type", type).put("icon", "/opt/share/webappservice/icon.png")
                        .put("is_lock", 0).put("name", name)
                }))).toString())
            "ed.apps.launch" -> {
                val data = params.getJSONObject("data")
                val id = data.getString("appId")
                launched += "$id ${data.getString("action_type")}"
                if (opensApps && apps.any { it.first == id }) front = id
                launchCode?.let { listOf("""{"data":$it,"event":"ed.apps.launch","from":"host"}""") } ?: emptyList()
            }
            else -> emptyList()
        }
    }

    override fun woken(packet: ByteArray) {
        val expected = WakeOnLan.magicPacket(checkNotNull(WakeOnLan.hardwareAddress(mac)))
        if (packet.contentEquals(expected)) state = "on"
    }

    companion object {
        const val DIAL_PORT = 7678
        const val APPS_PATH = "/api/v2/applications/"
    }
}

/** An LG webOS television: SSAP on 3001, a pairing prompt the owner answers, a station list, its apps and keyboard. */
internal class FakeLgTv(val address: String, var ownerAllows: Boolean = true, val clientKey: String = "lgclientkey0001",
                        val pin: String = "cd".repeat(32), val mac: String = "02:11:22:33:44:55") : FakeDevice {
    val uris = mutableListOf<String>()
    val payloads = mutableListOf<JSONObject?>()
    var on = true
    /** The launcher entries: identifier and title. */
    var launchPoints: List<Pair<String, String>> = listOf("netflix" to "Netflix", "youtube.leanback.v4" to "YouTube",
        "com.webos.app.browser" to "Webbrowser", "amazon" to "Prime Video")
    /** The app in front; live television when no app was started. */
    var front = "com.webos.app.livetv"
    /** The keyboard the owner opens while the lane waits: a focused field, hidden for a password or PIN field. */
    var keyboard: Pair<Boolean, Boolean>? = null
    /** Every text typed into a field. */
    val inserted = mutableListOf<String>()
    /** Every subscription. */
    val subscribed = mutableListOf<String>()
    val channels = JSONArray()
        .put(JSONObject().put("channelId", "id-orf1").put("channelNumber", "1").put("channelName", "ORF1 HD"))
        .put(JSONObject().put("channelId", "id-orf2").put("channelNumber", "2").put("channelName", "ORF 2 W HD"))
        .put(JSONObject().put("channelId", "id-dw").put("channelNumber", "40").put("channelName", "Deutsche Welle"))
        .put(JSONObject().put("channelId", "id-p7").put("channelNumber", "5").put("channelName", "ProSieben Austria"))

    override fun socket(url: String, pin: String?): HomeSocket? {
        if (!on || url != "wss://$address:3001") return null
        if (pin != null && pin != this.pin) throw CertificateChangedException()
        return FakeSocket(this.pin, { text ->
            val message = JSONObject(text)
            val id = message.opt("id")?.toString().orEmpty()
            when (message.getString("type")) {
                "register" -> when (message.getJSONObject("payload").optString("client-key")) {
                    clientKey -> listOf(registered(id))
                    "" -> if (ownerAllows) listOf("""{"type":"response","id":"$id","payload":{"pairingType":"PROMPT","returnValue":true}}""",
                        registered(id)) else listOf("""{"type":"error","id":"$id","error":"403 User denied access","payload":{}}""")
                    else -> listOf("""{"type":"response","id":"$id","payload":{"pairingType":"PROMPT","returnValue":true}}""")
                }
                "request" -> {
                    val uri = message.getString("uri")
                    uris += uri
                    payloads += message.optJSONObject("payload")
                    val unknownApp = uri == "ssap://system.launcher/launch" &&
                        launchPoints.none { it.first == message.getJSONObject("payload").getString("id") }
                    if (unknownApp) listOf("""{"type":"error","id":"$id","error":"404 no such app","payload":{}}""")
                    else answer(id, uri, message)
                }
                "subscribe" -> {
                    subscribed += message.getString("uri")
                    val first = JSONObject().put("type", "response").put("id", id)
                        .put("payload", JSONObject().put("returnValue", true).put("subscribed", true)).toString()
                    val field = keyboard?.let { (focus, hidden) ->
                        JSONObject().put("type", "response").put("id", id).put("payload", JSONObject().put("currentWidget",
                            JSONObject().put("focus", focus).put("hiddenText", hidden).put("contentType", "text")
                                .put("predictionEnabled", false).put("correctionEnabled", false).put("autoCapitalization", false)))
                            .toString()
                    }
                    listOfNotNull(first, field)
                }
                else -> emptyList()
            }
        })
    }

    override fun woken(packet: ByteArray) {
        if (packet.contentEquals(WakeOnLan.magicPacket(checkNotNull(WakeOnLan.hardwareAddress(mac))))) on = true
    }

    private fun answer(id: String, uri: String, message: JSONObject): List<String> {
        val payload = when (uri) {
            "ssap://tv/getChannelList" -> JSONObject().put("returnValue", true).put("channelList", channels)
            "ssap://tv/getExternalInputList" -> JSONObject().put("returnValue", true).put("devices", JSONArray()
                .put(JSONObject().put("id", "HDMI_1").put("label", "HDMI 1"))
                .put(JSONObject().put("id", "HDMI_2").put("label", "Spielkonsole")))
            "ssap://com.webos.applicationManager/listLaunchPoints" -> JSONObject().put("returnValue", true)
                .put("launchPoints", JSONArray(launchPoints.map { (appId, title) ->
                    JSONObject().put("id", appId).put("title", title).put("icon", "http://$address:3000/icon.png")
                }))
            "ssap://com.webos.applicationManager/getForegroundAppInfo" -> JSONObject().put("returnValue", true)
                .put("appId", front).put("windowId", "")
            "ssap://system.launcher/launch" -> {
                val appId = message.getJSONObject("payload").getString("id")
                front = appId
                JSONObject().put("returnValue", true).put("id", appId).put("sessionId", "c2Vzc2lvbg==")
            }
            "ssap://com.webos.service.ime/insertText" -> {
                inserted += message.getJSONObject("payload").getString("text")
                JSONObject().put("returnValue", true)
            }
            else -> JSONObject().put("returnValue", true)
        }
        if (uri == "ssap://system/turnOff") on = false
        return listOf(JSONObject().put("type", "response").put("id", id).put("payload", payload).toString())
    }

    private fun registered(id: String) = JSONObject().put("type", "registered").put("id", id)
        .put("payload", JSONObject().put("client-key", clientKey)).toString()
}

/** A Sony BRAVIA with Simple IP control switched on (or off): answers each 24-byte command, with a notice before it. */
internal class FakeSonyTv(val address: String, var enabled: Boolean = true) : FakeDevice {
    val commands = mutableListOf<String>()

    override fun stream(port: Int): HomeStream? {
        if (!enabled || port != SonySimpleIpMessages.PORT) return null
        val pending = ArrayDeque<ByteArray>()
        return object : HomeStream {
            override fun write(bytes: ByteArray) {
                val text = String(bytes, Charsets.US_ASCII)
                commands += text.trimEnd('\n')
                val command = text.substring(3, 7)
                val answer = if (text[2] == 'E') "0000000000000001" else "0000000000000000"
                pending.addLast("*SNPOWR0000000000000001\n".toByteArray(Charsets.US_ASCII))
                pending.addLast("*SA$command$answer\n".toByteArray(Charsets.US_ASCII))
            }
            override fun read(count: Int, timeoutMillis: Int): ByteArray? = pending.removeFirstOrNull()?.takeIf { it.size == count }
            override fun close() {}
        }
    }
}

internal class MemoryTvStore(var tvs: List<PairedTv> = emptyList()) : HomeTvStore {
    var saves = 0
    override fun load(): List<PairedTv> = tvs
    override fun save(tvs: List<PairedTv>) {
        this.tvs = tvs
        saves++
    }
}

/** The host without Android: jobs run at once, replies and the work log are recorded. */
internal class FakeAreaHost : OwnerAreaHost {
    override var sessionId: String = "sitzung-1"
    override val ownerTurn: Long get() = turns
    var turns = 0L
    override val assistantName: String? = null
    override val context: Context get() = error("kein Android im Test")
    var now = 5_000_000L
    var busy = false
    val accepted = mutableListOf<String>()
    val replies = mutableListOf<String>()
    val said = mutableListOf<String>()
    val log = mutableListOf<String>()
    val jobs = mutableListOf<String>()
    /** Everything the owner heard, in order. */
    val heard = mutableListOf<String>()

    override fun nowMillis(): Long = now
    override fun acceptOwnerTurn(request: String) { accepted += request; turns++ }
    override fun reply(request: String, text: String) { replies += text; heard += text }
    override fun say(text: String) { said += text; heard += text }
    override fun activity(line: String) { log += line }
    override fun idle(): Boolean = !busy
    override fun later(action: () -> Unit) = action()
    override fun afterMillis(millis: Long, action: () -> Unit) = action()
    override fun internetMode(): InternetAccessMode = InternetAccessMode.OFF
    override fun confirmWeb(call: WebToolRequest, explanation: String?, notGranted: String?,
                            completed: (ApprovedWebResearchSession?) -> Unit) = error("Zuhause geht nicht ins Internet")
    override fun <T> webRead(session: ApprovedWebResearchSession, request: String, label: String, allowedHosts: Set<String>,
                             read: (fetch: (String, String) -> String) -> T, done: (Result<T>) -> Unit) =
        error("Zuhause geht nicht ins Internet")

    override fun <T> runJob(request: String, label: String, work: () -> T, done: (Result<T>) -> Unit) {
        jobs += label
        if (busy) {
            done(Result.failure(IllegalStateException("Ein anderer Auftrag läuft bereits")))
            return
        }
        done(runCatching(work))
    }

    override fun stage(key: String, payload: JSONObject?) = error("Zuhause hat keinen Bühnen-Eintrag")
    override fun panel(display: JSONObject?) = error("Zuhause hat keine Tafel")
    override fun launch(intent: Intent): Boolean = error("Zuhause startet keine App")
    override fun requestPermissions(permissions: Array<String>, done: (Boolean) -> Unit) = error("keine Laufzeit-Berechtigung")
    override fun hasPermission(permission: String): Boolean = error("keine Laufzeit-Berechtigung")
}
