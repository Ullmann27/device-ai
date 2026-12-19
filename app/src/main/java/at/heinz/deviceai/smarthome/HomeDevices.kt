package at.heinz.deviceai.smarthome

/** What a device in the WLAN is, as far as its own announcement proves it. */
internal enum class HomeDeviceKind(val label: String) {
    TELEVISION("Fernseher"),
    MEDIA_RENDERER("Wiedergabegerät"),
    HOME_HUB("Zentrale"),
    UNKNOWN("Gerät")
}

/**
 * The control interface a device is spoken to through. Only interfaces whose identifiers come from the vendor's own
 * documentation or published source are listed; a device that announces none of them gets [NONE] and is shown, not
 * controlled.
 */
internal enum class HomeAdapter(val label: String) {
    /** LG webOS: announced as `urn:lge-com:service:webos-second-screen:1` (LG Connect SDK, WebOSTVService). */
    LG_WEBOS("LG webOS"),
    /** Sony BRAVIA Simple IP Control: has no announcement of its own; the owner names the television. */
    SONY_SIMPLE_IP("Sony BRAVIA"),
    /**
     * Samsung Tizen (2016 on): announced as `urn:samsung.com:device:RemoteControlReceiver:1` (Home Assistant core,
     * samsungtv manifest, Apache-2.0); remote control over the WebSocket channel `samsung.remote.control`.
     */
    SAMSUNG_TIZEN("Samsung"),
    /** Roku External Control Protocol: announced as `roku:ecp` (Roku developer documentation). */
    ROKU_ECP("Roku"),
    /** Home Assistant: announced as `_home-assistant._tcp` (Home Assistant core, zeroconf). */
    HOME_ASSISTANT("Home Assistant"),
    NONE("ohne Steuerung")
}

internal enum class HomeDiscovery { SSDP, MDNS, OWNER }

internal data class HomeDevice(
    /** Stable across searches where the announcement allows it (the UPnP UUID, the mDNS instance), else the address. */
    val id: String,
    /** Display text, already bounded and free of control characters. */
    val name: String,
    val kind: HomeDeviceKind,
    val adapter: HomeAdapter,
    val address: LocalIpv4,
    /** The port the announcement named (the description's or the service's); adapters know their control port. */
    val port: Int?,
    val foundBy: HomeDiscovery
)

/**
 * Turns discovery answers into the list of devices the owner is shown and the lane may address. Nothing is looked
 * up here and nothing is guessed: a device is classified only by an identifier it announced itself.
 */
internal object HomeDeviceCatalog {
    const val MAX_DEVICES = 64
    const val LG_SECOND_SCREEN = "urn:lge-com:service:webos-second-screen:1"
    const val SAMSUNG_REMOTE = "urn:samsung.com:device:RemoteControlReceiver:1"
    const val ROKU_TARGET = "roku:ecp"
    const val MEDIA_RENDERER = "urn:schemas-upnp-org:device:MediaRenderer:"
    const val HOME_ASSISTANT_TYPE = "_home-assistant._tcp"

    /** One device per address; a device answers once per service it offers, the most telling answer decides. */
    fun fromSsdp(answers: List<SsdpAnswer>): List<HomeDevice> = answers.groupBy { it.address }.entries
        .take(MAX_DEVICES).map { (address, own) ->
            fun announces(marker: String) = own.any { it.target.startsWith(marker) || it.usn.contains("::$marker") }
            val (kind, adapter) = when {
                announces(LG_SECOND_SCREEN) -> HomeDeviceKind.TELEVISION to HomeAdapter.LG_WEBOS
                announces(SAMSUNG_REMOTE) -> HomeDeviceKind.TELEVISION to HomeAdapter.SAMSUNG_TIZEN
                announces(ROKU_TARGET) -> HomeDeviceKind.MEDIA_RENDERER to HomeAdapter.ROKU_ECP
                announces(MEDIA_RENDERER) -> HomeDeviceKind.MEDIA_RENDERER to HomeAdapter.NONE
                else -> HomeDeviceKind.UNKNOWN to HomeAdapter.NONE
            }
            val uuid = own.firstNotNullOfOrNull { Regex("uuid:([A-Za-z0-9:_-]{1,80})").find(it.usn)?.groupValues?.get(1) }
                ?.substringBefore("::")
            val best = own.first()
            HomeDevice(
                id = if (uuid != null) "upnp:$uuid" else "ip:${address.text}",
                name = name(adapter, kind, null),
                kind = kind, adapter = adapter, address = address, port = best.location.port,
                foundBy = HomeDiscovery.SSDP)
        }

    /**
     * Home Assistant instances from an mDNS response. A device may describe itself, not point the app at a third
     * host (the same rule as for SSDP): the instance is always contacted at [sender], the address the response came
     * from, and an instance whose own address records name other local hosts but not the sender is left out.
     */
    fun fromMdns(services: List<MdnsService>, sender: LocalIpv4): List<HomeDevice> = services
        .filter { it.type == HOME_ASSISTANT_TYPE && (it.addresses.isEmpty() || sender in it.addresses) }
        .take(MAX_DEVICES).map { service ->
            HomeDevice(
                id = "mdns:${service.type}:${plain(service.instance, 80).lowercase()}",
                name = name(HomeAdapter.HOME_ASSISTANT, HomeDeviceKind.HOME_HUB, service.instance),
                kind = HomeDeviceKind.HOME_HUB, adapter = HomeAdapter.HOME_ASSISTANT,
                address = sender, port = service.port,
                foundBy = HomeDiscovery.MDNS)
        }

    /**
     * A device the owner names himself („mein Fernseher hat die Adresse …“); null when the address is not a local
     * host address (a network or broadcast address of a /24 – last part 0 or 255 – is no single device).
     */
    fun byOwner(name: String, kind: HomeDeviceKind, adapter: HomeAdapter, address: String): HomeDevice? {
        val local = hostAddress(address) ?: return null
        val shown = plain(name, 60).ifEmpty { return null }
        return HomeDevice("owner:${adapter.name.lowercase()}:${local.text}", shown, kind, adapter, local, null, HomeDiscovery.OWNER)
    }

    /**
     * One list from several searches. The same address found twice is one device; what the owner named wins, then
     * the entry that can be controlled.
     */
    fun merge(vararg lists: List<HomeDevice>): List<HomeDevice> = lists.asList().flatten()
        .groupBy { it.address }.values.map { same ->
            same.minWith(compareBy<HomeDevice>({ it.foundBy != HomeDiscovery.OWNER }, { it.adapter == HomeAdapter.NONE }, { it.foundBy.ordinal }))
        }.sortedWith(compareBy<HomeDevice>({ it.kind.ordinal }, { it.address.text })).take(MAX_DEVICES)

    /** A local address that can be one device: not the network or broadcast address of a home /24. */
    fun hostAddress(text: String): LocalIpv4? = LocalIpv4.parse(text.trim())
        ?.takeIf { address -> (address.bytes()[3].toInt() and 0xFF).let { it != 0 && it != 255 } }

    /** The televisions the lane can actually switch. */
    fun controllableTelevisions(devices: List<HomeDevice>): List<HomeDevice> =
        devices.filter { it.kind == HomeDeviceKind.TELEVISION && it.adapter != HomeAdapter.NONE }

    /**
     * The device list as one display directive in the stage's language (`[[D4 liste | Titel | Punkt; Punkt]]`): up
     * to five entries, none of the directive's own separators in them. Empty when there is nothing to show.
     */
    fun stageDirective(devices: List<HomeDevice>, slot: String = "D4"): String {
        if (devices.isEmpty() || slot !in setOf("D1", "D2", "D3", "D4")) return ""
        val shown = devices.take(5).joinToString("; ") { "${plain(it.name, 60)} – ${it.address.text}" }
        val more = if (devices.size > 5) " (${devices.size} gefunden)" else ""
        return "[[$slot liste | Geräte im WLAN$more | $shown]]"
    }

    private fun name(adapter: HomeAdapter, kind: HomeDeviceKind, announced: String?): String {
        val own = announced?.let { plain(it, 60) }.orEmpty()
        return when {
            own.isNotEmpty() -> own
            adapter == HomeAdapter.NONE -> kind.label
            else -> "${adapter.label}-${kind.label}"
        }
    }

    /** Display text from untrusted input: no control or format characters, none of the stage's separators, bounded. */
    internal fun plain(raw: String, max: Int): String = raw.filterNot {
        it.isISOControl() || Character.getType(it) == Character.FORMAT.toInt() || it in "|;[]"
    }.replace(Regex("\\s+"), " ").trim().take(max).trim()
}
