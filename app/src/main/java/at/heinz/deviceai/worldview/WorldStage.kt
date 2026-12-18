package at.heinz.deviceai.worldview

import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.roundToInt

/**
 * What this area hands to the stage and to the voice: text in the stage's language (one display directive per line,
 * `[[D1 liste | Titel | Punkt; Punkt]]`, `[[TAFEL | Titel | Zeile; Zeile]]`) and places for the stage's globe. It draws
 * nothing itself. Every word that came from a service or from the owner is made plain and bounded first; a directive
 * never grows beyond what the stage reads (its body holds at most 600 characters, a list five entries, the board
 * eight lines).
 *
 * The wording never calls open map data official: it says where a statement comes from, and it says so when a street
 * or a house number is not in the data instead of leaving the gap unnoticed.
 */
internal object WorldStage {
    private val SLOTS = setOf("D1", "D2", "D3", "D4")
    private const val TITLE = 48
    private const val ENTRY = 100
    private const val BOARD_LINE = 60
    private const val LIST_ENTRIES = 5
    private const val BOARD_LINES = 8
    const val MAX_GLOBE_PLACES = 8
    private const val SOURCE_NOTE = "Daten ${WorldText.OSM_CREDIT}, ODbL"
    /** The key of the globe's record in the stage snapshot (holo-deck.js draws it). */
    const val GLOBE_KEY = "worldPins"

    /** A place for the stage's globe: what to write beside it and where it lies (four decimals). */
    data class GlobePlace(val label: String, val latitude: Double, val longitude: Double)

    fun globePlace(label: String, point: GeoPoint): GlobePlace? {
        val text = WorldText.stage(label, 40).takeIf { it.isNotEmpty() } ?: return null
        fun round(value: Double) = (value * 10_000).roundToInt() / 10_000.0
        return GlobePlace(text, round(point.latitude), round(point.longitude))
    }

    /** The places for the globe, in the given order, at most [MAX_GLOBE_PLACES], the same spot only once. */
    fun globePlaces(places: List<WorldPlace>): List<GlobePlace> {
        val seen = HashSet<String>()
        return places.asSequence().take(200).mapNotNull { globePlace(it.name, it.point) }
            .filter { seen.add("${it.latitude},${it.longitude}") }.take(MAX_GLOBE_PLACES).toList()
    }

    /**
     * The record for the stage's globe ([GLOBE_KEY]): `{"kind":"worldPins","session":…,"title":…,"credit":…,
     * "pins":[{"label":…,"lat":…,"lon":…}]}`. The first pin is the one the globe turns to. [session]: the conversation
     * it belongs to – the page shows it only there. Null when no place can be drawn.
     */
    fun globeRecord(session: String, title: String, places: List<WorldPlace>): JSONObject? {
        val pins = globePlaces(places)
        if (pins.isEmpty() || session.isBlank()) return null
        val list = JSONArray()
        pins.forEach { list.put(JSONObject().put("label", it.label).put("lat", it.latitude).put("lon", it.longitude)) }
        return JSONObject().put("kind", GLOBE_KEY).put("session", session.take(120))
            .put("title", WorldText.stage(title, TITLE).ifEmpty { pins.first().label })
            .put("credit", WorldText.OSM_CREDIT_LICENCE).put("pins", list)
    }

    private fun directive(slot: String, title: String, entries: List<String>): String {
        if (slot !in SLOTS) return ""
        val items = entries.map { WorldText.stage(it, ENTRY) }.filter { it.isNotEmpty() }.take(LIST_ENTRIES)
        val head = WorldText.stage(title, TITLE)
        if (items.isEmpty() || head.isEmpty()) return ""
        return "[[$slot liste | $head | ${items.joinToString("; ")}]]"
    }

    /** One place on a display: street, town, country, coordinates, source. Empty for an unknown slot. */
    fun placeDirective(place: WorldPlace, slot: String = "D1"): String = directive(slot, place.name, listOfNotNull(
        place.address.streetLine, place.address.cityLine, place.address.country, place.point.label(), SOURCE_NOTE))

    /** The radius as it was searched: [ShopSearch.query] holds it inside the same limits. */
    private fun radiusText(radiusMetres: Int): String =
        WorldText.distance(radiusMetres.coerceIn(ShopSearch.MIN_RADIUS, ShopSearch.MAX_RADIUS).toDouble()).orEmpty()

    private fun shopsTitle(radiusMetres: Int, category: ShopCategory?): String =
        (category?.plural ?: "Geschäfte") + " im Umkreis von " + radiusText(radiusMetres)

    /** "Name – Straße 5 – 120 m" in at most [max] characters: the street gets just under half, the name the rest. */
    private fun shopLine(shop: NearbyShop, max: Int): String {
        val distance = WorldText.distance(shop.distanceMetres)
        val street = WorldText.stage(shop.address.streetLine, max * 47 / 100).takeIf { it.isNotEmpty() }
        val tail = listOfNotNull(street, distance).joinToString(" – ")
        val name = WorldText.stage(shop.name, (max - tail.length - 3).coerceAtLeast(12))
        return if (tail.isEmpty()) name else "$name – $tail"
    }

    /** The nearest four shops and the source on one display (`liste`). Empty when there is no shop or no such slot. */
    fun shopsDirective(result: NearbyShops, radiusMetres: Int, category: ShopCategory? = null, slot: String = "D4"): String {
        if (result.shops.isEmpty()) return ""
        return directive(slot, shopsTitle(radiusMetres, category),
            result.shops.take(LIST_ENTRIES - 1).map { shopLine(it, ENTRY) } + SOURCE_NOTE)
    }

    /** The nearest seven shops and the source on the board. Empty when there is no shop. */
    fun shopsBoard(result: NearbyShops, radiusMetres: Int, category: ShopCategory? = null): String {
        if (result.shops.isEmpty()) return ""
        val lines = (result.shops.take(BOARD_LINES - 1).map { shopLine(it, BOARD_LINE) } + SOURCE_NOTE)
            // On the board a line that begins with = is a formula and one with # a heading; a name must not become either.
            .map { line -> WorldText.stage(line, BOARD_LINE).trimStart { it == '=' || it == '#' || it.isWhitespace() }.trim() }
            .filter { it.isNotEmpty() }
        return "[[TAFEL | ${WorldText.stage(shopsTitle(radiusMetres, category), BOARD_LINE)} | ${lines.joinToString("; ")}]]"
    }

    /** A camera on a display: its name, how far from the asked place, how old the picture is, whose it is. */
    fun cameraDirective(camera: RankedCamera, slot: String = "D3"): String {
        val live = camera.show == CameraShow.PLAYER && camera.source.provider.kind == CameraSourceKind.EMBEDDABLE_STREAM
        return directive(slot, camera.source.title, listOfNotNull(
            camera.distanceMetres?.let(WorldText::distance)?.let { "$it vom gesuchten Ort" },
            // A live broadcast has no age; for everything else an unknown age is said, not left out.
            CameraSources.ageText(camera.ageMillis)?.let { "Bild $it" } ?: if (live) null else "Alter des Bildes unbekannt",
            when (camera.show) {
                CameraShow.PLAYER -> if (live) "Live-Übertragung" else "Abspieler der Quelle"
                CameraShow.STILL_LINKED -> "Standbild"
                CameraShow.LINK -> "nur als Verweis"
            },
            camera.source.provider.credit))
    }

    private fun quoted(text: String): String = "„" + WorldText.say(text, 60) + "“"

    /**
     * "in Günzburg, Deutschland" / "in Deutschland" / "bei 48,4250° N, 10,3000° O". A part that is the place itself
     * is left out: Paris lies "in Frankreich", not "in Paris, Frankreich", and Peru lies at its point, not "in Peru".
     */
    private fun whereabouts(place: WorldPlace): String {
        val own = WorldText.fold(place.name)
        val parts = listOfNotNull(place.address.city, place.address.country).map { WorldText.say(it, 60) }
            .filter { it.isNotEmpty() && WorldText.fold(it) != own }.distinct()
        return if (parts.isEmpty()) "bei " + place.point.label() else "in " + parts.joinToString(", ")
    }

    private fun streetSentence(name: String, address: PostalAddress): String = when {
        address.complete -> "Die Adresse laut OpenStreetMap: " + WorldText.say(address.line, 160) + "."
        address.street != null -> "Laut OpenStreetMap: " + WorldText.say(address.line, 160) + "; eine Hausnummer ist dort nicht eingetragen."
        else -> "Eine Straße ist für $name in OpenStreetMap nicht eingetragen."
    }

    /**
     * The answer to "wo ist …". [matches]: what [PlaceSearch.matching] left. Nothing found is said as such; several
     * finds are all named, never silently reduced to the first.
     */
    fun placeSpoken(question: WorldQuestion.WhereIs, found: List<WorldPlace>): String {
        val matches = PlaceSearch.distinct(found)
        if (matches.isEmpty()) {
            val region = WorldText.say(question.region, 60).takeIf { it.isNotEmpty() }?.let { " in $it" }.orEmpty()
            return "${quoted(question.name)}$region finde ich in den offenen Kartendaten nicht."
        }
        val first = matches.first()
        val name = WorldText.say(first.name, 80)
        val head = "$name liegt ${whereabouts(first)}."
        val street = if (question.wantsStreet || first.address.street != null) " " + streetSentence(name, first.address) else ""
        val further = matches.size - 1
        val others = matches.drop(1).take(3)
        val more = if (others.isEmpty()) "" else " Es gibt noch " + (if (further == 1) "einen weiteren Treffer" else "$further weitere Treffer") +
            (if (further > others.size) ", darunter: " else ": ") +
            others.joinToString("; ") { WorldText.say(it.name, 60) + " " + whereabouts(it) } + "."
        return head + street + more + " Quelle: OpenStreetMap."
    }

    /** The answer to "welche Geschäfte gibt es in der Umgebung" / "wo ist der nächste …". */
    fun shopsSpoken(result: NearbyShops, radiusMetres: Int, category: ShopCategory? = null, nearestOnly: Boolean = false): String {
        val radius = radiusText(radiusMetres)
        val kind = category?.label
        // A query the server did not finish says nothing about what is there – "nothing found" would be invented.
        if (result.incomplete && result.shops.isEmpty()) return "Der Kartendienst hat die Suche im Umkreis von $radius " +
            "nicht fertig beantwortet. Ob es dort " + (if (kind == null) "Geschäfte" else "einen Eintrag für $kind") +
            " gibt, weiß ich deshalb nicht; versuch es bitte gleich noch einmal."
        if (result.shops.isEmpty()) return "Im Umkreis von $radius finde ich in den offenen Kartendaten " +
            (if (kind == null) "kein Geschäft mit Namen." else "keinen Eintrag für $kind.")
        val note = " Die Angaben stammen aus OpenStreetMap, nicht aus einem amtlichen Register."
        val unfinished = if (result.incomplete) " Der Kartendienst hat die Suche nicht fertig beantwortet; es kann mehr geben." else ""
        if (nearestOnly) {
            val shop = result.shops.first()
            val name = WorldText.say(shop.name, 80)
            val away = WorldText.distance(shop.distanceMetres)?.let { ", etwa $it entfernt" }.orEmpty()
            // The server cut its answer by id: the nearest of what was read need not be the nearest there is.
            val lead = if (result.cutByServer || result.incomplete) "Unter den Einträgen, die ich lesen konnte, ist $name am nächsten$away; " +
                "es kann noch nähere geben. " else "Am nächsten ist $name$away. "
            return lead + streetSentence(name, shop.address) + note
        }
        val named = result.shops.take(4).joinToString(", ") { shop ->
            val detail = listOfNotNull(shop.address.streetLine?.let { WorldText.say(it, 80) }, WorldText.distance(shop.distanceMetres)).joinToString(", ")
            WorldText.say(shop.name, 60) + if (detail.isEmpty()) "" else " ($detail)"
        }
        val count = result.shops.size
        val what = when {
            kind == null -> if (count == 1) "ein Geschäft" else "$count Geschäfte"
            count == 1 -> "einen Eintrag für $kind"
            else -> "$count Einträge für $kind"
        }
        val more = when {
            result.cutByServer -> " Es gibt dort noch mehr, als der Kartendienst auf einmal liefert; ob die genannten die nächsten sind, ist deshalb nicht sicher."
            result.truncated -> " Es gibt dort noch mehr; ich habe nur die nächsten genommen."
            else -> ""
        }
        val lead = "Im Umkreis von $radius finde ich $what" +
            (if (count > 4) (if (result.cutByServer) ". Darunter: " else ". Die nächsten sind: ") else ": ") + named + "."
        return lead + more + unfinished + note
    }

    /** The answer to "welche Straße" for one shop that was named before. */
    fun streetSpoken(shop: NearbyShop): String {
        val name = WorldText.say(shop.name, 80)
        return when {
            shop.address.street != null -> "$name: " + WorldText.say(shop.address.line, 160) +
                (if (shop.address.complete) "" else " – eine Hausnummer ist nicht eingetragen") + ". So steht es in OpenStreetMap."
            else -> "Für $name ist in OpenStreetMap keine Straße eingetragen." +
                WorldText.distance(shop.distanceMetres)?.let { " Es liegt etwa $it entfernt." }.orEmpty()
        }
    }

    /**
     * The place a search around a named place starts from, when the map knows several of that name: "Es gibt 3 Orte
     * mit diesem Namen; ich nehme Neustadt in Österreich." Empty for one place.
     */
    fun placeChosen(place: WorldPlace, count: Int): String =
        if (count <= 1) "" else "Es gibt $count Orte mit diesem Namen; ich nehme ${WorldText.say(place.name, 80)} ${whereabouts(place)}. "

    /** The answer to "welche Straße" for a place that was found before ("wo ist …"). */
    fun placeStreetSpoken(place: WorldPlace): String {
        val name = WorldText.say(place.name, 80)
        return streetSentence(name, place.address) + (if (place.address.street == null) " $name liegt ${whereabouts(place)}." else "")
    }

    /** The answer to "wie schaut es derzeit in … aus". [cameras]: what [CameraSources.rank] left. */
    fun cameraSpoken(place: String, cameras: List<RankedCamera>): String {
        val asked = WorldText.say(place, 60)
        val camera = cameras.firstOrNull()
            ?: return "Für $asked finde ich keine öffentliche Kamera, die ich zeigen darf."
        val title = quoted(camera.source.title)
        val distance = camera.distanceMetres?.let(WorldText::distance)?.let { ", etwa $it vom gesuchten Ort entfernt" }.orEmpty()
        val age = CameraSources.ageText(camera.ageMillis)?.let { " Das Bild wurde $it aufgenommen." } ?: " Wie alt das Bild ist, sagt die Quelle nicht."
        val lead = when (camera.show) {
            CameraShow.PLAYER -> "Ich zeige dir $title$distance." +
                (if (camera.source.provider.kind == CameraSourceKind.EMBEDDABLE_STREAM) " Das ist eine Live-Übertragung." else age)
            CameraShow.STILL_LINKED -> "Ich zeige dir ein Standbild von $title$distance.$age"
            CameraShow.LINK -> "Zu $asked gibt es die Kamera $title$distance. Einbetten darf ich sie nicht, ich kann dir nur ihre Seite öffnen.$age"
        }
        return lead + " Quelle: " + camera.source.provider.credit + "."
    }
}
