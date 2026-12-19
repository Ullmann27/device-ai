package at.heinz.deviceai.navigation

import at.heinz.deviceai.worldview.GeoPoint
import at.heinz.deviceai.worldview.MapEndpoint
import at.heinz.deviceai.worldview.OpenMapFormatException
import at.heinz.deviceai.worldview.PlaceSearch
import at.heinz.deviceai.worldview.WorldPlace
import at.heinz.deviceai.worldview.WorldText
import java.net.URLEncoder
import java.util.Locale
import kotlin.math.cos
import kotlin.math.max

/** Where the guidance leads: a found place with the name the owner hears. */
internal data class NavTarget(val name: String, val point: GeoPoint, val address: String?) {
    /** "Graz" or "Tankstelle OMV, Kärntner Straße 5". */
    val spoken: String get() = if (address.isNullOrBlank() || address == name) name else "$name, $address"
}

/** A place search did not give a place; the lane says so in one sentence. */
internal class PlaceNotFoundException(message: String) : Exception(message)

/**
 * Finding the destination: a named place with Nominatim (the request form of [PlaceSearch], shared with Welt-Blick),
 * and "the nearest …" as a bounded box search for the kind's special phrase. Only the destination words and a box
 * around a ROUNDED position leave the device for Nominatim (about 10 km for a named place, about 1 km for the
 * nearest search) – never the position itself and no other data of the owner. The exact position goes only to the
 * route service, which needs it as the start.
 */
internal object NavPlaces {
    /** First box for a nearest search: about ±7 km; the second about ±30 km. */
    const val NEAR_BOX_DEGREES = 0.065
    const val WIDE_BOX_DEGREES = 0.27
    const val MAX_CANDIDATES = 20
    /** How many of the nearest by air are compared by driving time. */
    const val TIME_COMPARED = 4
    /** The centre of the preference box of a named search: 0.1° (about 10 km). */
    const val NAMED_ROUNDING_DEGREES = 0.1
    /** The centre of a nearest box: 0.01° (about 1 km), small against the box of ±7 km. */
    const val NEAREST_ROUNDING_DEGREES = 0.01

    /** [point] on a grid of [step] degrees: what leaves the device instead of the position. */
    fun rounded(point: GeoPoint, step: Double): GeoPoint =
        GeoPoint((Math.round(point.latitude / step) * step).coerceIn(-90.0, 90.0),
            (Math.round(point.longitude / step) * step).coerceIn(-180.0, 180.0))

    /** `lon1,lat1,lon2,lat2` around [center], about [degrees] of latitude to each side. */
    fun viewbox(center: GeoPoint, degrees: Double): String {
        val lonDegrees = degrees / max(0.2, cos(Math.toRadians(center.latitude)))
        fun f(value: Double) = String.format(Locale.ROOT, "%.4f", value)
        val west = (center.longitude - lonDegrees).coerceIn(-180.0, 180.0)
        val east = (center.longitude + lonDegrees).coerceIn(-180.0, 180.0)
        val north = (center.latitude + degrees).coerceIn(-90.0, 90.0)
        val south = (center.latitude - degrees).coerceIn(-90.0, 90.0)
        return "${f(west)},${f(north)},${f(east)},${f(south)}"
    }

    /** The place search for a named destination; the box around [near] only prefers close matches (not bounded). */
    fun placeUrl(endpoint: MapEndpoint, request: PlaceSearch.Request, near: GeoPoint?): String =
        PlaceSearch.url(endpoint, request) +
            (near?.let { "&viewbox=" + viewbox(rounded(it, NAMED_ROUNDING_DEGREES), 1.0) } ?: "")

    /** The bounded box search for the nearest places of [kind]. */
    fun nearestUrl(endpoint: MapEndpoint, kind: PoiKind, center: GeoPoint, degrees: Double): String =
        endpoint.url + "?q=" + URLEncoder.encode(kind.phrase, "UTF-8") + "&format=jsonv2&addressdetails=1&limit=" +
            MAX_CANDIDATES + "&accept-language=de&bounded=1&viewbox=" +
            viewbox(rounded(center, NEAREST_ROUNDING_DEGREES), degrees)

    /**
     * The destination among [places] for what the owner said. First Welt-Blick's strict name match; for an address
     * ("Musterstraße 5, Graz") every word he said has to be found in the name or the address. Nothing else counts:
     * the service's first guess is never passed off as the destination.
     */
    fun pick(asked: String, places: List<WorldPlace>): NavTarget? {
        val strict = PlaceSearch.matching(asked, places)
        val chosen = strict.firstOrNull() ?: run {
            val wanted = words(asked)
            if (wanted.isEmpty()) return null
            places.firstOrNull { place ->
                val known = words(listOfNotNull(place.name, place.address.street, place.address.houseNumber,
                    place.address.postcode, place.address.city).joinToString(" ")).toSet()
                wanted.all { it in known }
            }
        } ?: return null
        return target(chosen)
    }

    /** The places of a nearest answer that really are of [kind], nearest to [center] by air first. */
    fun nearest(json: String, kind: PoiKind, center: GeoPoint): List<NavTarget> {
        val places = try { PlaceSearchRows.parse(json) } catch (error: OpenMapFormatException) {
            throw RouteServiceException(RouteServiceException.Kind.UNREADABLE, "Antwort der Ortssuche nicht lesbar")
        }
        return places.filter { kind.matches(it.category, it.type) }
            .sortedBy { it.point.distanceTo(center) }
            .map { place -> target(place, kind) }
    }

    fun target(place: WorldPlace, kind: PoiKind? = null): NavTarget {
        val name = if (kind != null && WorldText.fold(place.name) != WorldText.fold(kind.spoken)) "${kind.spoken} ${place.name}"
            else place.name
        val address = place.address.line ?: place.address.city
        return NavTarget(WorldText.plain(name, 80), place.point, address?.let { WorldText.plain(it, 80) })
    }

    private val stopWords = setOf("in", "im", "am", "an", "der", "die", "das", "den", "dem", "bei", "von", "und")

    private fun words(text: String): List<String> = WorldText.fold(text).split(' ')
        .map { it.trim() }.filter { it.isNotEmpty() && it !in stopWords }
}

/**
 * Reading up to [NavPlaces.MAX_CANDIDATES] rows of a Nominatim `jsonv2` answer. [PlaceSearch.parse] keeps five, which
 * is right for a named place but too few to find the nearest of a kind; the rows are read the same way.
 */
internal object PlaceSearchRows {
    fun parse(json: String): List<WorldPlace> {
        if (json.length >= NavJson.TRANSPORT_LIMIT) throw OpenMapFormatException("Antwort der Ortssuche zu groß")
        if (!NavJson.depthWithin(json)) throw OpenMapFormatException("Antwort der Ortssuche zu tief verschachtelt")
        val rows = try { org.json.JSONArray(json) } catch (error: org.json.JSONException) {
            throw OpenMapFormatException("Antwort der Ortssuche nicht lesbar")
        }
        val places = ArrayList<WorldPlace>()
        for (index in 0 until minOf(rows.length(), NavPlaces.MAX_CANDIDATES)) {
            val single = org.json.JSONArray().put(rows.optJSONObject(index) ?: continue)
            places.addAll(PlaceSearch.parse(single.toString()))
        }
        return places
    }
}
