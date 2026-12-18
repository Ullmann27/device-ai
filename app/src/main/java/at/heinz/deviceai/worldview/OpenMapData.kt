package at.heinz.deviceai.worldview

import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.net.URI
import java.net.URLEncoder
import java.util.Locale

/** A body of a map service that cannot be read. Never turned into an empty or a guessed result. */
internal class OpenMapFormatException(message: String) : IllegalArgumentException(message)

/**
 * The address of a map service. Both public services demand that an app can be moved to another server ("Apps must
 * make sure that they can switch the service at our request at any time", Nominatim usage policy), and the main public
 * Overpass server is "for use by the OSM community only" – so no server is built into the queries: the caller hands
 * one over, and it has to be a plain https address without credentials, port, query or fragment.
 */
internal class MapEndpoint private constructor(val url: String, val host: String) {
    override fun toString(): String = url
    override fun equals(other: Any?): Boolean = other is MapEndpoint && other.url == url
    override fun hashCode(): Int = url.hashCode()

    companion object {
        /** The public Nominatim server of the OpenStreetMap Foundation (usage policy: at most one request per second). */
        const val PUBLIC_NOMINATIM = "https://nominatim.openstreetmap.org/search"
        private val HOST = Regex("""[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?(?:\.[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?)+""")
        private val PATH = Regex("""(?:/[A-Za-z0-9._~-]+)*/?""")

        /** The endpoint, or null when [url] is anything but `https://host/path`. A host given as an address is refused. */
        fun of(url: String): MapEndpoint? {
            if (url.length > 300 || url.any { it.isWhitespace() || it.isISOControl() || it.code > 126 }) return null
            val uri = runCatching { URI(url) }.getOrNull() ?: return null
            val host = uri.host?.lowercase(Locale.ROOT) ?: return null
            if (!"https".equals(uri.scheme, ignoreCase = true) || uri.rawUserInfo != null || uri.port != -1 ||
                uri.rawQuery != null || uri.rawFragment != null) return null
            if (!HOST.matches(host) || host.length > 253 || host.substringAfterLast('.').all { it.isDigit() }) return null
            val path = uri.rawPath.orEmpty()
            if (!PATH.matches(path) || path.split('/').any { segment -> segment.isNotEmpty() && segment.all { it == '.' } }) return null
            return MapEndpoint("https://$host$path", host)
        }
    }
}

/**
 * Finding a place by its name with Nominatim (the search of OpenStreetMap): building the request and reading the
 * answer. Nothing is fetched here. Request form and answer fields follow the Nominatim documentation
 * (nominatim.org/release-docs/latest/api/Search and …/Output, read 18.12.2026).
 */
internal object PlaceSearch {
    const val MAX_QUERY = 120
    const val MAX_RESULTS = 5
    const val MAX_BODY = 512_000

    /**
     * German country names the owner may say, as ISO 3166-1 alpha-2 codes for Nominatim's `countrycodes`. A region
     * that is not in the table is added to the search text instead.
     */
    private val countries: Map<String, String> = mapOf(
        "deutschland" to "de", "oesterreich" to "at", "schweiz" to "ch", "liechtenstein" to "li", "italien" to "it",
        "frankreich" to "fr", "spanien" to "es", "portugal" to "pt", "niederlande" to "nl", "holland" to "nl",
        "belgien" to "be", "luxemburg" to "lu", "daenemark" to "dk", "schweden" to "se", "norwegen" to "no",
        "finnland" to "fi", "polen" to "pl", "tschechien" to "cz", "slowakei" to "sk", "ungarn" to "hu",
        "slowenien" to "si", "kroatien" to "hr", "irland" to "ie", "griechenland" to "gr", "tuerkei" to "tr",
        "grossbritannien" to "gb", "vereinigtes koenigreich" to "gb", "usa" to "us", "vereinigte staaten" to "us",
        "kanada" to "ca", "mexiko" to "mx", "brasilien" to "br", "argentinien" to "ar",
        "chile" to "cl", "peru" to "pe", "kolumbien" to "co", "japan" to "jp", "china" to "cn", "indien" to "in",
        "australien" to "au", "neuseeland" to "nz", "aegypten" to "eg", "suedafrika" to "za")

    /** The ISO code of a German country name, or null. */
    fun countryCode(region: String?): String? = region?.let { countries[WorldText.fold(it)] }

    /** What is sent: the search text and, when the region is a known country, its code. */
    data class Request(val text: String, val countryCode: String?)

    /**
     * The request for [name] in [region]. Null when nothing searchable is left. Only the name and the region leave
     * the device – nothing else of the owner's.
     */
    fun request(name: String, region: String? = null): Request? {
        val wanted = WorldText.plain(name, MAX_QUERY)
        if (wanted.count { it.isLetterOrDigit() } < 2) return null
        val area = WorldText.plain(region, 60)
        val code = countryCode(area)
        val text = if (area.isEmpty() || code != null) wanted else WorldText.plain("$wanted, $area", MAX_QUERY)
        return Request(text, code)
    }

    /** `…/search?q=…&format=jsonv2&addressdetails=1&limit=5&accept-language=de[&countrycodes=de]`. */
    fun url(endpoint: MapEndpoint, request: Request): String = buildString {
        append(endpoint.url).append("?q=").append(URLEncoder.encode(request.text, "UTF-8"))
        append("&format=jsonv2&addressdetails=1&limit=").append(MAX_RESULTS).append("&accept-language=de")
        request.countryCode?.let { append("&countrycodes=").append(it) }
    }

    /** The key under which an answer to [request] may be kept (the policy asks for a cache on the device). */
    fun cacheKey(request: Request): String = WorldText.fold(request.text) + "|" + request.countryCode.orEmpty()

    /**
     * The places of a `jsonv2` answer, in the service's order, at most [MAX_RESULTS]. A row without a name or without
     * valid coordinates is left out; an empty array is an empty list; anything that is not such an array throws.
     */
    fun parse(json: String): List<WorldPlace> {
        if (json.length > MAX_BODY) throw OpenMapFormatException("Antwort der Ortssuche zu groß")
        val rows = try { JSONArray(json) } catch (error: JSONException) {
            throw OpenMapFormatException("Antwort der Ortssuche nicht lesbar")
        }
        val places = ArrayList<WorldPlace>()
        for (index in 0 until minOf(rows.length(), 40)) {
            if (places.size >= MAX_RESULTS) break
            val row = rows.optJSONObject(index) ?: continue
            val point = GeoPoint.parse(text(row, "lat"), text(row, "lon")) ?: continue
            val name = WorldText.field(text(row, "name"), 80)
                ?: WorldText.field(text(row, "display_name")?.substringBefore(','), 80) ?: continue
            val address = row.optJSONObject("address")
            places.add(WorldPlace(
                name = name,
                point = point,
                address = PostalAddress(
                    street = first(address, 80, "road", "pedestrian", "footway", "square", "place"),
                    houseNumber = first(address, 12, "house_number"),
                    postcode = first(address, 12, "postcode"),
                    city = first(address, 60, "city", "town", "village", "municipality", "hamlet"),
                    country = first(address, 60, "country")),
                category = WorldText.plain(text(row, "category") ?: text(row, "class"), 30),
                type = WorldText.plain(text(row, "type"), 30),
                countryCode = first(address, 2, "country_code")?.lowercase(Locale.ROOT)?.takeIf { code -> code.length == 2 && code.all { it in 'a'..'z' } }))
        }
        return places
    }

    /**
     * The candidates that carry what the owner asked for, in the service's order. A candidate counts when every word
     * he said is a word of its name ("Legoland" → "LEGOLAND Deutschland", but not the street "Legoland-Allee"), when
     * both are the same apart from spaces and hyphens, or when its name is what he said without a word for the kind
     * of place ("Hotel Sacher" → "Sacher"). No such candidate = not found – the service's own first guess is never
     * passed off as the answer.
     */
    fun matching(asked: String, candidates: List<WorldPlace>): List<WorldPlace> {
        val wanted = words(asked)
        if (wanted.isEmpty()) return emptyList()
        val squashed = wanted.joinToString("").replace("-", "")
        val core = wanted.filter { it !in kindWords }
        return candidates.filter { place ->
            val name = words(place.name)
            name.isNotEmpty() && (wanted.all { it in name } || name.joinToString("").replace("-", "") == squashed ||
                (core.isNotEmpty() && core.size < wanted.size && core.toSet() == name.toSet()))
        }
    }

    /** Words that say what kind of place something is; a name on the map often leaves them out. */
    private val kindWords = setOf("hotel", "restaurant", "gasthaus", "gasthof", "cafe", "bahnhof", "flughafen", "museum",
        "kirche", "schloss", "burg", "freizeitpark", "stadt", "firma", "geschaeft")
    private val notNameCharacters = Regex("""[^\p{L}\p{N}-]+""")

    /** Folded words of a name; a hyphenated compound stays one word. */
    private fun words(text: String): List<String> = text.lowercase(Locale.GERMAN).replace("ä", "ae").replace("ö", "oe")
        .replace("ü", "ue").replace("ß", "ss").replace("é", "e").replace("è", "e").replace(notNameCharacters, " ")
        .split(' ').map { it.trim('-') }.filter { it.isNotEmpty() }

    private fun text(row: JSONObject, key: String): String? =
        if (!row.has(key) || row.isNull(key)) null else row.opt(key)?.takeIf { it is String || it is Number }?.toString()

    private fun first(address: JSONObject?, max: Int, vararg keys: String): String? {
        if (address == null) return null
        for (key in keys) text(address, key)?.let { value -> WorldText.field(value, max)?.let { return it } }
        return null
    }
}

/** A shop or service near a point, as the map data holds it. [kind] is the OpenStreetMap value ("supermarket"). */
internal data class NearbyShop(
    val name: String,
    val kind: String,
    val point: GeoPoint,
    val address: PostalAddress,
    val distanceMetres: Double,
    val osmType: String,
    val osmId: Long
)

/** [shops] nearest first. [truncated]: the service delivered as many elements as were asked for – there may be more. */
internal data class NearbyShops(val shops: List<NearbyShop>, val truncated: Boolean, val remark: String?)

/**
 * Shops around a point with the Overpass API: building the query and reading the answer. Nothing is fetched here.
 * Query language after wiki.openstreetmap.org/wiki/Overpass_API/Overpass_QL (settings, `nwr`, `around`, `out center`),
 * read 18.12.2026.
 */
internal object ShopSearch {
    const val MIN_RADIUS = 50
    const val MAX_RADIUS = 5_000
    const val DEFAULT_RADIUS = 500
    /** How many elements the server may send; more than that is cut off and reported as [NearbyShops.truncated]. */
    const val SERVER_LIMIT = 80
    const val MAX_SHOPS = 40
    const val MAX_BODY = 1_500_000
    private const val TIMEOUT_SECONDS = 15
    private const val MAX_SIZE_BYTES = 16_777_216
    private const val SAME_PLACE_METRES = 25.0

    /**
     * The Overpass QL text: named shops (or, with [category], that kind of shop or service) within [radiusMetres] of
     * [center]. Ways and relations come with their centre. Only fixed tag values from [ShopCategory] and numbers go
     * into the text – never a word of the owner's.
     */
    fun query(center: GeoPoint, radiusMetres: Int = DEFAULT_RADIUS, category: ShopCategory? = null): String {
        val radius = radiusMetres.coerceIn(MIN_RADIUS, MAX_RADIUS)
        val around = "(around:$radius,${center.latitudeText()},${center.longitudeText()})"
        val filters = category?.tags?.map { (key, value) -> "[\"$key\"=\"$value\"]" } ?: listOf("[\"shop\"]")
        val statements = filters.joinToString("") { "nwr$it[\"name\"]$around;" }
        return "[out:json][timeout:$TIMEOUT_SECONDS][maxsize:$MAX_SIZE_BYTES];($statements);out center $SERVER_LIMIT;"
    }

    /** The body of a POST to the interpreter: `data=<url-encoded query>`. */
    fun formBody(query: String): String = "data=" + URLEncoder.encode(query, "UTF-8")

    /** The same request as a GET address (`…/interpreter?data=…`), for a transport that can only read. */
    fun getUrl(endpoint: MapEndpoint, query: String): String = endpoint.url + "?" + formBody(query)

    fun cacheKey(center: GeoPoint, radiusMetres: Int, category: ShopCategory?): String =
        center.latitudeText() + "," + center.longitudeText() + "|" + radiusMetres.coerceIn(MIN_RADIUS, MAX_RADIUS) + "|" +
            (category?.name ?: "*")

    /**
     * The shops of an Overpass answer (`{"elements": […]}`), nearest to [center] first, at most [MAX_SHOPS]. An
     * element without a name or without a position is left out; the same shop mapped twice (as a point and as its
     * building) is named once. Anything that is not such an object throws.
     */
    fun parse(json: String, center: GeoPoint): NearbyShops {
        if (json.length > MAX_BODY) throw OpenMapFormatException("Antwort der Umgebungssuche zu groß")
        val root = try { JSONObject(json) } catch (error: JSONException) {
            throw OpenMapFormatException("Antwort der Umgebungssuche nicht lesbar")
        }
        val elements = root.optJSONArray("elements") ?: throw OpenMapFormatException("Antwort der Umgebungssuche ohne Elemente")
        val found = ArrayList<NearbyShop>()
        for (index in 0 until minOf(elements.length(), SERVER_LIMIT * 4)) {
            val element = elements.optJSONObject(index) ?: continue
            val type = element.optString("type").takeIf { it in ELEMENT_TYPES } ?: continue
            val tags = element.optJSONObject("tags") ?: continue
            val name = WorldText.field(tag(tags, "name"), 80) ?: continue
            val position = element.optJSONObject("center") ?: element
            val point = GeoPoint.of(position.optDouble("lat", Double.NaN), position.optDouble("lon", Double.NaN)) ?: continue
            val kind = WorldText.plain(tag(tags, "shop") ?: tag(tags, "amenity"), 30)
            if (kind.isEmpty()) continue
            found.add(NearbyShop(
                name = name,
                kind = kind,
                point = point,
                address = PostalAddress(
                    street = WorldText.field(tag(tags, "addr:street") ?: tag(tags, "addr:place"), 80),
                    houseNumber = WorldText.field(tag(tags, "addr:housenumber"), 12),
                    postcode = WorldText.field(tag(tags, "addr:postcode"), 12),
                    city = WorldText.field(tag(tags, "addr:city"), 60)),
                distanceMetres = center.distanceTo(point),
                osmType = type,
                osmId = element.optLong("id", 0L)))
        }
        val nearest = found.sortedWith(compareBy<NearbyShop> { it.distanceMetres }.thenBy { it.name }.thenBy { it.osmId })
        val distinct = ArrayList<NearbyShop>()
        for (shop in nearest) {
            val twin = distinct.indexOfFirst { other ->
                WorldText.fold(other.name) == WorldText.fold(shop.name) && other.point.distanceTo(shop.point) <= SAME_PLACE_METRES
            }
            // Of two entries for the same shop the one with the fuller address stays.
            if (twin < 0) distinct.add(shop)
            else if (!distinct[twin].address.complete && shop.address.complete)
                distinct[twin] = shop.copy(distanceMetres = minOf(shop.distanceMetres, distinct[twin].distanceMetres))
        }
        val remark = WorldText.field(root.optString("remark"), 160)
        return NearbyShops(distinct.take(MAX_SHOPS), truncated = elements.length() >= SERVER_LIMIT || distinct.size > MAX_SHOPS,
            remark = remark)
    }

    private val ELEMENT_TYPES = setOf("node", "way", "relation")

    private fun tag(tags: JSONObject, key: String): String? =
        if (!tags.has(key) || tags.isNull(key)) null else (tags.opt(key) as? String)
}

/**
 * Keeps a distance between two requests to one service ("an absolute maximum of 1 request per second", Nominatim
 * usage policy). The clock is handed in; nothing sleeps here.
 */
internal class RequestPacer(private val minIntervalMillis: Long) {
    init { require(minIntervalMillis in 0..600_000) }
    private var nextFreeAt = Long.MIN_VALUE

    /** Books the next slot at or after [nowMillis] and returns how long the caller has to wait before sending. */
    @Synchronized fun reserve(nowMillis: Long): Long {
        val start = maxOf(nowMillis, nextFreeAt)
        nextFreeAt = start + minIntervalMillis
        return start - nowMillis
    }

    companion object {
        /** A little more than the one second the Nominatim policy names as the absolute limit. */
        const val NOMINATIM_INTERVAL_MILLIS = 1_100L
    }
}

/**
 * Answers already read, kept in memory for a while ("Results must be cached on your side"; "Clients sending repeatedly
 * the same query may be classified as faulty and blocked", Nominatim usage policy). Bounded in number and age; the
 * least recently used entry goes first. Nothing is written to storage.
 */
internal class AnswerCache<V : Any>(private val maxEntries: Int, private val maxAgeMillis: Long) {
    init { require(maxEntries in 1..1_000 && maxAgeMillis in 1..86_400_000L * 30) }
    private class Kept<V>(val value: V, val storedAt: Long)
    private val entries = object : LinkedHashMap<String, Kept<V>>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Kept<V>>?): Boolean = size > maxEntries
    }

    @Synchronized fun get(key: String, nowMillis: Long): V? {
        val entry = entries[key] ?: return null
        // A clock that went backwards makes the entry unusable rather than immortal.
        if (nowMillis < entry.storedAt || nowMillis - entry.storedAt > maxAgeMillis) { entries.remove(key); return null }
        return entry.value
    }

    @Synchronized fun put(key: String, value: V, nowMillis: Long) {
        if (key.length > MAX_KEY) return
        entries[key] = Kept(value, nowMillis)
    }

    @get:Synchronized val size: Int get() = entries.size

    companion object { const val MAX_KEY = 400 }
}
