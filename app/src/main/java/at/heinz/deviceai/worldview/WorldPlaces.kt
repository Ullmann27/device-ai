package at.heinz.deviceai.worldview

import java.util.Locale
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.roundToLong
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * A point on the Earth in WGS84 degrees. Only finite values inside the valid range exist; everything a service sends
 * goes through [of] or [parse] and is dropped when it does not fit.
 */
internal data class GeoPoint(val latitude: Double, val longitude: Double) {
    init { require(valid(latitude, longitude)) { "coordinate out of range" } }

    /** Great-circle distance in metres (haversine on a sphere of the mean Earth radius). */
    fun distanceTo(other: GeoPoint): Double {
        val phi1 = Math.toRadians(latitude)
        val phi2 = Math.toRadians(other.latitude)
        val dPhi = phi2 - phi1
        val dLambda = Math.toRadians(other.longitude - longitude)
        val a = sin(dPhi / 2).pow(2) + cos(phi1) * cos(phi2) * sin(dLambda / 2).pow(2)
        return 2 * EARTH_RADIUS_METRES * asin(min(1.0, sqrt(a)))
    }

    /** "48.2082" – four decimals (about 11 m), with a decimal point, as the map services expect it. */
    fun latitudeText(): String = String.format(Locale.ROOT, "%.4f", latitude)
    fun longitudeText(): String = String.format(Locale.ROOT, "%.4f", longitude)

    /** "48,2082° N, 16,3738° O" – for a display, in German. */
    fun label(): String {
        fun part(value: Double, positive: String, negative: String) =
            String.format(Locale.GERMAN, "%.4f", kotlin.math.abs(value)) + "° " + if (value < 0) negative else positive
        return part(latitude, "N", "S") + ", " + part(longitude, "O", "W")
    }

    companion object {
        const val EARTH_RADIUS_METRES = 6_371_008.8
        private val DECIMAL = Regex("""-?\d{1,3}(?:\.\d{1,15})?""")

        fun valid(latitude: Double, longitude: Double): Boolean =
            latitude.isFinite() && longitude.isFinite() && latitude in -90.0..90.0 && longitude in -180.0..180.0

        fun of(latitude: Double, longitude: Double): GeoPoint? =
            if (valid(latitude, longitude)) GeoPoint(latitude, longitude) else null

        /**
         * A coordinate pair as text ("52.54274275", "13.36690305710228"). Only a plain decimal with a point counts:
         * no exponent, no comma, no sign other than a leading minus, no surrounding text.
         */
        fun parse(latitude: String?, longitude: String?): GeoPoint? {
            val lat = latitude?.trim()?.takeIf { DECIMAL.matches(it) }?.toDoubleOrNull() ?: return null
            val lon = longitude?.trim()?.takeIf { DECIMAL.matches(it) }?.toDoubleOrNull() ?: return null
            return of(lat, lon)
        }
    }
}

/**
 * A postal address as far as the map data holds it. Every part may be missing – open map data often has a shop
 * without a house number – and a missing part is never filled in from somewhere else.
 */
internal data class PostalAddress(
    val street: String? = null,
    val houseNumber: String? = null,
    val postcode: String? = null,
    val city: String? = null,
    val country: String? = null
) {
    /** Street and house number are both known. */
    val complete: Boolean get() = street != null && houseNumber != null
    val empty: Boolean get() = street == null && houseNumber == null && postcode == null && city == null && country == null

    /** "Hauptstraße 5", "Hauptstraße" or null. A house number without a street is not an address line. */
    val streetLine: String? get() = street?.let { if (houseNumber != null) "$it $houseNumber" else it }

    /** "4020 Linz", "Linz", "4020" or null. */
    val cityLine: String? get() = listOfNotNull(postcode, city).takeIf { it.isNotEmpty() }?.joinToString(" ")

    /** "Hauptstraße 5, 4020 Linz" – what is known, in the order of a German address; null when nothing is known. */
    val line: String? get() = listOfNotNull(streetLine, cityLine).takeIf { it.isNotEmpty() }?.joinToString(", ")
}

/**
 * A place the map data knows. [category]/[type] are the main OpenStreetMap tag ("tourism"/"theme_park"); [source] is
 * the credit that has to be shown with it.
 */
internal data class WorldPlace(
    val name: String,
    val point: GeoPoint,
    val address: PostalAddress = PostalAddress(),
    val category: String = "",
    val type: String = "",
    val countryCode: String? = null,
    val source: String = WorldText.OSM_CREDIT
)

/** Text handling shared by this package: untrusted text from services and the owner becomes plain, bounded text. */
internal object WorldText {
    /** The credit OpenStreetMap asks for, in German. */
    const val OSM_CREDIT = "© OpenStreetMap-Mitwirkende"
    const val OSM_LICENCE_URL = "https://www.openstreetmap.org/copyright"

    /** The separators of the stage's directives; text that goes into a directive must not carry them. */
    private const val STAGE_SEPARATORS = "|;[]"
    private val SPACES = Regex("""\s+""")

    private fun invisible(char: Char): Boolean {
        val type = Character.getType(char)
        return char.isISOControl() || type == Character.FORMAT.toInt() || type == Character.LINE_SEPARATOR.toInt() ||
            type == Character.PARAGRAPH_SEPARATOR.toInt() || type == Character.PRIVATE_USE.toInt() ||
            type == Character.UNASSIGNED.toInt()
    }

    /**
     * Plain text: no control or format characters (also no bidi overrides and zero-width characters), white space
     * collapsed, at most [max] characters and never half of a surrogate pair. Blank input gives an empty string.
     */
    fun plain(raw: String?, max: Int): String {
        if (raw == null || max <= 0) return ""
        // Look at no more than a bounded head of an oversized input.
        val head = if (raw.length > max * 8 + 64) raw.substring(0, max * 8 + 64) else raw
        val cleaned = buildString(head.length) {
            for (char in head) append(if (invisible(char) || char.isWhitespace()) ' ' else char)
        }.replace(SPACES, " ").trim()
        return cut(cleaned, max)
    }

    /** [plain] and additionally none of the stage's separators – for one entry of a `[[… liste | … | a; b]]` directive. */
    fun stage(raw: String?, max: Int): String {
        if (raw == null || max <= 0) return ""
        val head = if (raw.length > max * 8 + 64) raw.substring(0, max * 8 + 64) else raw
        return plain(head.map { if (it in STAGE_SEPARATORS) ' ' else it }.joinToString(""), max)
    }

    /** An optional field: [plain], or null when nothing is left. */
    fun field(raw: String?, max: Int): String? = plain(raw, max).takeIf { it.isNotEmpty() }

    private fun cut(text: String, max: Int): String {
        if (text.length <= max) return text
        var end = max
        if (end > 0 && text[end - 1].isHighSurrogate()) end--
        return text.substring(0, end).trim()
    }

    /** Folded for comparing names: lower case, German umlauts spelled out, everything but letters and digits a space. */
    fun fold(text: String): String = text.lowercase(Locale.GERMAN).replace("ä", "ae").replace("ö", "oe")
        .replace("ü", "ue").replace("ß", "ss").replace(Regex("""[^\p{L}\p{N}]+"""), " ").trim()

    /** "120 m", "950 m", "1,2 km", "12 km" – a distance for a display or a sentence; null for a value that is none. */
    fun distance(metres: Double): String? {
        if (!metres.isFinite() || metres < 0) return null
        return when {
            metres < 995 -> ((metres / 10).roundToInt() * 10).coerceAtLeast(10).toString() + " m"
            metres < 9_950 -> String.format(Locale.GERMAN, "%.1f km", metres / 1000)
            else -> (metres / 1000).roundToLong().toString() + " km"
        }
    }
}
