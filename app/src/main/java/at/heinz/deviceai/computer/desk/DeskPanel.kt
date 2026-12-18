package at.heinz.deviceai.computer.desk

import org.json.JSONObject

/** The four states the computer window of the stage can say (holo-deck.js, kind "computer"). */
internal enum class DeskStatus { LIVE, PAUSIERT, FREIGABE, HALT }

/** "zeigen": the assistant only points, the owner acts. "machen": the assistant itself acts there right now. */
internal enum class DeskMarkerMode(val wire: String) { ZEIGEN("zeigen"), MACHEN("machen") }

/** A spot on the shown picture, normalized 0..1 to the picture (not to the target window). */
internal data class DeskMarker(val x: Float, val y: Float, val label: String, val mode: DeskMarkerMode) {
    init { require(x in 0f..1f && y in 0f..1f) { "MARKER_OUTSIDE_PICTURE" } }
}

/**
 * The part of the target window that the picture shows, in normalized window coordinates (what the capture measured
 * for exactly that frame). Targets are measured in window coordinates; [map] puts them on the picture.
 */
internal data class DeskViewport(val left: Float, val top: Float, val right: Float, val bottom: Float) {
    init { require(left in 0f..1f && top in 0f..1f && right in 0f..1f && bottom in 0f..1f && left < right && top < bottom) }

    /** The point on the picture, or null when the target lies outside the shown part. */
    fun map(x: Float, y: Float): Pair<Float, Float>? {
        if (x !in left..right || y !in top..bottom) return null
        return ((x - left) / (right - left)).coerceIn(0f, 1f) to ((y - top) / (bottom - top)).coerceIn(0f, 1f)
    }

    companion object { val WHOLE = DeskViewport(0f, 0f, 1f, 1f) }
}

/**
 * The display record of the stage's computer window, exactly in the language of holo-deck.js:
 * `{kind:"computer", title, note, screen:{app, status, thumbDataUri?, aspect?, halt}, marker?:{x, y, label, mode}}`.
 * Android's Command03HoloDeck.panel adds slot, live, tone and standing. Nothing here is invented: every field comes
 * from the running task, the captured picture or the owner's own stop.
 */
internal object DeskPanel {
    const val KIND = "computer"
    const val TITLE = "Computer"
    const val MAX_APP = 40
    const val MAX_NOTE = 70
    const val MAX_LABEL = 60
    /** The page accepts up to 400 000 characters; a reduced preview stays far below. */
    const val MAX_THUMB_CHARS = 200_000
    private val JPEG_URI = Regex("^data:image/jpeg;base64,[A-Za-z0-9+/]+={0,2}$")

    fun validThumb(uri: String?): Boolean =
        uri != null && uri.length <= MAX_THUMB_CHARS && JPEG_URI.matches(uri)

    fun display(app: String, status: DeskStatus, note: String = "", thumbDataUri: String? = null, aspect: Float? = null,
                halt: Boolean = false, marker: DeskMarker? = null): JSONObject {
        val screen = JSONObject().put("app", plain(app, MAX_APP).ifEmpty { TITLE })
            .put("status", status.name).put("halt", halt)
        if (validThumb(thumbDataUri)) screen.put("thumbDataUri", thumbDataUri)
        aspect?.takeIf { it.isFinite() && it in MIN_ASPECT..MAX_ASPECT }?.let { screen.put("aspect", round(it)) }
        val display = JSONObject().put("kind", KIND).put("title", TITLE).put("screen", screen)
        plain(note, MAX_NOTE).takeIf(String::isNotEmpty)?.let { display.put("note", it) }
        marker?.let {
            display.put("marker", JSONObject().put("x", round(it.x)).put("y", round(it.y))
                .put("label", plain(it.label, MAX_LABEL)).put("mode", it.mode.wire))
        }
        return display
    }

    const val MIN_ASPECT = 0.2f
    const val MAX_ASPECT = 5f

    /** A complete JPEG (SOI … EOI) as the page's data URI, or null when it is none or would exceed [MAX_THUMB_CHARS]. */
    fun jpegDataUri(jpeg: ByteArray): String? {
        if (jpeg.size < 4 || jpeg[0] != 0xff.toByte() || jpeg[1] != 0xd8.toByte() ||
            jpeg[jpeg.size - 2] != 0xff.toByte() || jpeg[jpeg.size - 1] != 0xd9.toByte()) return null
        if (JPEG_PREFIX.length + (jpeg.size + 2) / 3 * 4 > MAX_THUMB_CHARS) return null
        return JPEG_PREFIX + java.util.Base64.getEncoder().encodeToString(jpeg)
    }

    /** Cheap fingerprint of an encoded picture: an unchanged screen gives the same bytes and needs no new preview. */
    fun digest(bytes: ByteArray): Long = java.util.zip.CRC32().apply { update(bytes) }.value xor (bytes.size.toLong() shl 32)

    private const val JPEG_PREFIX = "data:image/jpeg;base64,"

    private fun round(value: Float): Double = Math.round(value * 10_000.0) / 10_000.0

    internal fun plain(text: String, max: Int): String {
        val clean = text.filter { !it.isISOControl() }.replace(Regex("\\s+"), " ").trim()
        if (clean.length <= max) return clean
        var end = max - 1
        if (end > 0 && clean[end - 1].isHighSurrogate()) end--
        return clean.substring(0, end) + "…"
    }
}
