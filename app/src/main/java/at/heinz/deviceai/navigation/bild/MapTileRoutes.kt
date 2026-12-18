package at.heinz.deviceai.navigation.bild

import org.json.JSONArray
import org.json.JSONObject

/**
 * What the stage page may ask the native map channel for. The page itself never reaches the network (its WebView
 * keeps `blockNetworkLoads`); it asks its own local host under [MapTileRoutes.PREFIX], and only these four questions
 * are understood. Everything else is refused before any network is touched.
 */
internal sealed class MapAsk {
    /** How the channel stands right now (on, idle, internet off, asking) – answered locally, never online. */
    object Status : MapAsk()

    /** The description of the current vector tile set (TileJSON), reduced and pointed at this channel. */
    object TileSet : MapAsk()

    /** One vector tile of the OpenMapTiles schema. */
    data class Tile(val version: String, val z: Int, val x: Int, val y: Int) : MapAsk()

    /** One block of 256 letters of a font, for street and place names. */
    data class Glyphs(val font: String, val start: Int) : MapAsk()
}

/**
 * The fixed routes of the map channel: local path -> one exact address at OpenFreeMap. Pure and testable.
 *
 * Source and terms (read 2026-12-18 on openfreemap.org, Terms of Service "Last Updated: December 17, 2026"): public
 * instance free of charge, also commercially, no key, no registration, no limit on map views; attribution required
 * ("OpenFreeMap © OpenMapTiles Data from OpenStreetMap"); collecting data in automated ways is not allowed except the
 * described offline downloads. This channel therefore only fetches what the visible map asks for – no prefetching of
 * a route, no bulk download.
 */
internal object MapTileRoutes {
    /** Local path prefix on the page's own host (appassets.androidplatform.net). */
    const val PREFIX = "/map/v1/"
    const val UPSTREAM_HOST = "tiles.openfreemap.org"
    /** The page's MapLibre protocol for this channel: every request then runs on the page's main thread. */
    const val PROTOCOL = "cnmap"
    /** OpenFreeMap's planet tiles end at zoom 14; MapLibre enlarges them further by itself. */
    const val MAX_ZOOM = 14
    const val ATTRIBUTION = "OpenFreeMap © OpenMapTiles Data from OpenStreetMap"
    val FONTS = setOf("Noto Sans Regular", "Noto Sans Bold", "Noto Sans Italic")

    private val VERSION = Regex("[0-9]{8}_[0-9]{6}_pt")
    private val NUMBER = Regex("0|[1-9][0-9]{0,5}")
    private val UPSTREAM_TILES = Regex(
        "https://tiles\\.openfreemap\\.org/planet/([0-9]{8}_[0-9]{6}_pt)/\\{z\\}/\\{x\\}/\\{y\\}\\.pbf")

    fun parse(path: String?): MapAsk? {
        if (path == null || path.length > 160 || !path.startsWith(PREFIX)) return null
        val parts = path.removePrefix(PREFIX).split('/')
        if (parts.any { it.isEmpty() || it == "." || it == ".." }) return null
        return when {
            parts == listOf("status.json") -> MapAsk.Status
            parts == listOf("planet.json") -> MapAsk.TileSet
            parts.size == 5 && parts[0] == "tiles" -> tile(parts)
            parts.size == 3 && parts[0] == "fonts" -> glyphs(parts[1], parts[2])
            else -> null
        }
    }

    private fun tile(parts: List<String>): MapAsk? {
        val version = parts[1].takeIf(VERSION::matches) ?: return null
        val z = parts[2].takeIf(NUMBER::matches)?.toInt() ?: return null
        val x = parts[3].takeIf(NUMBER::matches)?.toInt() ?: return null
        val y = parts[4].removeSuffix(".pbf").takeIf { parts[4].endsWith(".pbf") && NUMBER.matches(it) }?.toInt()
            ?: return null
        if (z !in 0..MAX_ZOOM) return null
        val size = 1 shl z
        if (x !in 0 until size || y !in 0 until size) return null
        return MapAsk.Tile(version, z, x, y)
    }

    private fun glyphs(font: String, range: String): MapAsk? {
        if (font !in FONTS || !range.endsWith(".pbf")) return null
        val bounds = range.removeSuffix(".pbf").split('-')
        if (bounds.size != 2 || !bounds.all(NUMBER::matches)) return null
        val start = bounds[0].toInt()
        val end = bounds[1].toInt()
        if (start % 256 != 0 || end != start + 255 || start > 65_280) return null
        return MapAsk.Glyphs(font, start)
    }

    /** The one address at OpenFreeMap for [ask]; null for what is answered locally. */
    fun upstream(ask: MapAsk): String? = when (ask) {
        MapAsk.Status -> null
        MapAsk.TileSet -> "https://$UPSTREAM_HOST/planet"
        is MapAsk.Tile -> "https://$UPSTREAM_HOST/planet/${ask.version}/${ask.z}/${ask.x}/${ask.y}.pbf"
        is MapAsk.Glyphs -> "https://$UPSTREAM_HOST/fonts/${ask.font.replace(" ", "%20")}/${ask.start}-${ask.start + 255}.pbf"
    }

    /**
     * The upstream TileJSON reduced to what the page needs, its tile address pointed at this channel. Anything that
     * does not look like OpenFreeMap's planet set (other host, other path, no version) is refused (null), so the page
     * can never be sent somewhere else by the answer of the tile server.
     */
    fun localTileSet(body: String): String? {
        val upstream = runCatching { JSONObject(body) }.getOrNull() ?: return null
        val tiles = upstream.optJSONArray("tiles") ?: return null
        if (tiles.length() < 1) return null
        val version = UPSTREAM_TILES.matchEntire(tiles.optString(0))?.groupValues?.get(1) ?: return null
        val minZoom = upstream.optInt("minzoom", 0).coerceIn(0, MAX_ZOOM)
        val maxZoom = upstream.optInt("maxzoom", MAX_ZOOM).coerceIn(minZoom, MAX_ZOOM)
        val local = JSONObject()
            .put("tilejson", "3.0.0")
            .put("tiles", JSONArray().put("$PROTOCOL://tiles/$version/{z}/{x}/{y}.pbf"))
            .put("minzoom", minZoom)
            .put("maxzoom", maxZoom)
            .put("attribution", ATTRIBUTION)
        upstream.optJSONArray("bounds")?.takeIf { it.length() == 4 }?.let { bounds ->
            val values = (0 until 4).map { bounds.optDouble(it) }
            if (values.all { it.isFinite() } && values[0] in -180.0..180.0 && values[2] in -180.0..180.0 &&
                values[1] in -90.0..90.0 && values[3] in -90.0..90.0) {
                local.put("bounds", JSONArray(values))
            }
        }
        return local.toString()
    }
}
