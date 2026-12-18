package at.heinz.deviceai.navigation.bild

import at.heinz.deviceai.cognitive.InternetAccessMode
import org.json.JSONObject
import java.util.concurrent.Semaphore
import java.util.concurrent.TimeUnit

/** How the live map stands. The page words it for the owner; the wire name is what it reads. */
internal enum class MapAccess(val wire: String) {
    /** Tiles are fetched for the visible map. */
    ON("on"),
    /** No navigation with a map stands, so nothing is fetched. */
    IDLE("idle"),
    /** The owner switched the internet off. */
    INTERNET_OFF("off"),
    /** The owner wants to be asked first, and there is no consent for a whole drive's tiles yet. */
    ASK("ask")
}

/** One answer of the upstream tile server, already bounded in size. */
internal class MapUpstream(val status: Int, val body: ByteArray)

/** What the channel hands back to the page: an HTTP status, a type and the bytes (empty when refused). */
internal class MapAnswer(val status: Int, val mime: String, val body: ByteArray) {
    val ok: Boolean get() = status == 200
}

/**
 * The native map channel of the stage: answers the page's map questions ([MapTileRoutes]) only while a navigation
 * with a map stands and the owner's internet mode allows it. Free of Android classes, so it runs as a plain JVM test.
 *
 * Owner consent: the live map follows the app's own internet switch. OFF – nothing is fetched. ALWAYS_ON – the owner's
 * standing permission to go online, the same that lets [at.heinz.deviceai.lanes.OwnerAreaHost.confirmWeb] pass without a
 * dialog. ASK – the existing dialog grants ONE request ("Gilt nur für diese Anfrage"), which does not fit hundreds of
 * tiles during a drive: the navigation lane's question for a route to drive therefore names the live map (OpenFreeMap)
 * as part of that request, and its yes arrives here as [grantForDrive] (display fields "mapGrant" and
 * "mapGrantRevision", AgentActivity's OwnerAreaAdapter.panel()). The yes holds until the drive ends or the owner
 * switches the internet mode (cross-check of 18.12.2026: "Fragen" → "Aus" → "Fragen" must not bring it back). Without
 * it the map stays off and the page says so ([MapAccess.ASK]).
 *
 * Bounds: one fixed host, the four routes only, no redirects (the fetcher), at most [perMinute] upstream requests a
 * minute and [parallel] at a time, answers cached by their (versioned) address.
 *
 * Threads: WebView calls [serve] on its own background threads; the switches are called on the UI thread.
 */
internal class MapTileChannel(
    private val mode: () -> InternetAccessMode,
    private val fetch: (String) -> MapUpstream?,
    private val now: () -> Long,
    private val perMinute: Int = 240,
    private val parallel: Int = 4,
    private val cache: MapTileCache = MapTileCache(),
    /** The count of the owner's internet-mode switches (InternetConsentPolicy.modeRevision); a switch ends [grantForDrive]. */
    private val modeRevision: () -> Long = { 0L }
) {
    @Volatile private var navigating = false
    /** The owner's yes for the live map of this drive: the [modeRevision] it was given at; null: none. */
    @Volatile private var driveGrant: Long? = null
    private val recent = ArrayDeque<Long>()
    private val slots = Semaphore(parallel)
    @Volatile private var tileSet: Pair<String, Long>? = null

    /** A navigation with a live map stands (true) or ended (false). Ending also ends a consent for the drive. */
    fun navigation(active: Boolean) {
        navigating = active
        if (!active) driveGrant = null
    }

    /** The owner said yes to the live map for the current drive, in the internet mode as it stands now. */
    fun grantForDrive() = grantForDrive(modeRevision())

    /**
     * The owner said yes to the live map for the current drive (internet mode ASK) while the mode stood at [revision]
     * (InternetConsentPolicy.modeRevision). Ignored without a drive, and when the mode was switched since: a yes from
     * before "Aus" or "Immer" does not come back with "Fragen" – only a new one does.
     */
    fun grantForDrive(revision: Long) {
        if (navigating && revision == modeRevision()) driveGrant = revision
    }

    fun access(): MapAccess = when {
        !navigating -> MapAccess.IDLE
        else -> when (mode()) {
            InternetAccessMode.OFF -> MapAccess.INTERNET_OFF
            InternetAccessMode.ASK -> if (driveGrant?.let { it == modeRevision() } == true) MapAccess.ON else MapAccess.ASK
            InternetAccessMode.ALWAYS_ON -> MapAccess.ON
        }
    }

    /** Answers one question of the page, given as the decoded path of its local request. */
    fun serve(path: String?): MapAnswer {
        val ask = MapTileRoutes.parse(path) ?: return refused(404)
        if (ask == MapAsk.Status) {
            val status = JSONObject().put("state", access().wire).put("attribution", MapTileRoutes.ATTRIBUTION)
                .put("maxzoom", MapTileRoutes.MAX_ZOOM)
            return MapAnswer(200, JSON, status.toString().toByteArray(Charsets.UTF_8))
        }
        if (access() != MapAccess.ON) return refused(403)
        if (ask == MapAsk.TileSet) {
            tileSet?.takeIf { now() - it.second < TILESET_MAX_AGE_MS }?.let {
                return MapAnswer(200, JSON, it.first.toByteArray(Charsets.UTF_8))
            }
        }
        val address = MapTileRoutes.upstream(ask) ?: return refused(404)
        val mime = if (ask == MapAsk.TileSet) JSON else PROTOBUF
        if (ask != MapAsk.TileSet) cache.get(address)?.let { return MapAnswer(200, mime, it) }
        if (!admit()) return refused(429)
        if (!slots.tryAcquire(SLOT_WAIT_MS, TimeUnit.MILLISECONDS)) return refused(429)
        val upstream = try {
            runCatching { fetch(address) }.getOrNull()
        } finally {
            slots.release()
        }
        // The drive may have ended while the tile was on its way: then it is not shown.
        if (access() != MapAccess.ON) return refused(403)
        if (upstream == null) return refused(502)
        // A tile outside the land or sea of the data set: an empty tile, nothing to draw.
        if (upstream.status == 404 && ask is MapAsk.Tile) return MapAnswer(204, mime, ByteArray(0))
        if (upstream.status != 200 || upstream.body.size > MAX_BYTES) return refused(502)
        if (ask == MapAsk.TileSet) {
            val local = MapTileRoutes.localTileSet(String(upstream.body, Charsets.UTF_8)) ?: return refused(502)
            tileSet = local to now()
            return MapAnswer(200, JSON, local.toByteArray(Charsets.UTF_8))
        }
        cache.put(address, upstream.body)
        return MapAnswer(200, mime, upstream.body)
    }

    /** Counts one upstream request against the budget of the last minute. */
    @Synchronized private fun admit(): Boolean {
        val time = now()
        while (recent.isNotEmpty() && time - recent.first() >= 60_000L) recent.removeFirst()
        if (recent.size >= perMinute) return false
        recent.addLast(time)
        return true
    }

    private fun refused(status: Int) = MapAnswer(status, "text/plain", ByteArray(0))

    companion object {
        const val JSON = "application/json"
        const val PROTOBUF = "application/x-protobuf"
        /** A single tile or font block above this is not a map tile. */
        const val MAX_BYTES = 2 * 1024 * 1024
        const val TILESET_MAX_AGE_MS = 30 * 60_000L
        private const val SLOT_WAIT_MS = 8_000L
    }
}

/** Answers of the tile server by address, least recently used first out, bounded by bytes. */
internal class MapTileCache(private val maxBytes: Int = 24 * 1024 * 1024) {
    private val entries = LinkedHashMap<String, ByteArray>(64, 0.75f, true)
    private var bytes = 0

    @Synchronized fun get(address: String): ByteArray? = entries[address]

    @Synchronized fun put(address: String, body: ByteArray) {
        if (body.size > maxBytes) return
        entries.remove(address)?.let { bytes -= it.size }
        entries[address] = body
        bytes += body.size
        val oldest = entries.entries.iterator()
        while (bytes > maxBytes && oldest.hasNext()) {
            bytes -= oldest.next().value.size
            oldest.remove()
        }
    }

    @Synchronized fun size(): Int = entries.size
    @Synchronized fun bytes(): Int = bytes
}
