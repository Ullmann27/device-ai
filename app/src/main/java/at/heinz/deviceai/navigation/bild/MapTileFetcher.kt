package at.heinz.deviceai.navigation.bild

import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.zip.GZIPInputStream

/**
 * One GET at the fixed tile host: https only, exactly [MapTileRoutes.UPSTREAM_HOST], no redirects, short time limits,
 * bounded bytes, no cookies or keys. A generic name as User-Agent (OpenFreeMap asks apps to identify themselves; no
 * personal data). Returns null when the address is not allowed or the network fails.
 */
internal object MapTileFetcher {
    private const val USER_AGENT = "ContinuumNavigation/1.0 (Android)"

    fun fetch(address: String): MapUpstream? {
        val url = runCatching { URL(address) }.getOrNull() ?: return null
        if (url.protocol != "https" || url.host != MapTileRoutes.UPSTREAM_HOST || url.port != -1 || url.userInfo != null)
            return null
        val connection = runCatching { url.openConnection() as HttpURLConnection }.getOrNull() ?: return null
        return try {
            connection.instanceFollowRedirects = false
            connection.useCaches = false
            connection.connectTimeout = 6_000
            connection.readTimeout = 10_000
            connection.requestMethod = "GET"
            connection.setRequestProperty("User-Agent", USER_AGENT)
            connection.setRequestProperty("Accept-Encoding", "gzip")
            val status = connection.responseCode
            if (status != 200) return MapUpstream(status, ByteArray(0))
            val raw = connection.inputStream
            val body = if (connection.contentEncoding.equals("gzip", ignoreCase = true)) GZIPInputStream(raw) else raw
            body.use { bounded(it) }?.let { MapUpstream(200, it) }
        } catch (_: Exception) {
            null
        } finally {
            connection.disconnect()
        }
    }

    /** Reads at most [MapTileChannel.MAX_BYTES]; more is not a tile (null). */
    private fun bounded(input: InputStream): ByteArray? {
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(16 * 1024)
        while (true) {
            val read = input.read(buffer)
            if (read < 0) break
            out.write(buffer, 0, read)
            if (out.size() > MapTileChannel.MAX_BYTES) return null
        }
        return out.toByteArray()
    }
}
