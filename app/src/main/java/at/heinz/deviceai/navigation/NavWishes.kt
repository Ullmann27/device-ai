package at.heinz.deviceai.navigation

import at.heinz.deviceai.cognitive.DriveMode
import at.heinz.deviceai.cognitive.OwnerAppLookupIntent
import at.heinz.deviceai.cognitive.OwnerInternalNavigationIntent
import at.heinz.deviceai.worldview.PlaceSearch
import at.heinz.deviceai.worldview.WorldText

/** How a route is weighed by the route service (Valhalla costing "auto"). */
internal enum class RouteProfile(val label: String) {
    /** Valhalla's default for cars: quickest by the speeds of the map data. No live traffic is in it. */
    FASTEST("schnellste Route"),
    /** `costing_options.auto.shortest = true`: the shortest distance; time is ignored. */
    SHORTEST("kürzeste Strecke")
}

/** What the owner wants of the route. Every flag maps to one documented Valhalla option, nothing is guessed. */
internal data class RouteWishes(
    val profile: RouteProfile = RouteProfile.FASTEST,
    val avoidHighways: Boolean = false,
    val avoidTolls: Boolean = false,
    val avoidFerries: Boolean = false,
    /**
     * The owner asked for the most economical route. There is no consumption model here: the shortest distance
     * stands in for it, and the lane says so.
     */
    val economy: Boolean = false
) {
    val label: String
        get() = buildString {
            append(profile.label)
            val avoided = listOfNotNull("Autobahn".takeIf { avoidHighways }, "Maut".takeIf { avoidTolls },
                "Fähre".takeIf { avoidFerries })
            if (avoided.isNotEmpty()) append(" ohne ").append(avoided.joinToString(" und "))
        }
}

/**
 * A kind of place the owner can ask for as "the nearest …". [phrase] is the German word that Nominatim's special
 * phrases resolve to the OSM tag (checked for "Tankstelle" → amenity=fuel on 18.12.2026); [osm] are the tags an
 * answer must carry, so a shop that is merely called "Tankstelle" is never passed off as one.
 */
internal enum class PoiKind(val phrase: String, val spoken: String, val dative: String, private val osm: Set<String>,
                            private val words: List<String>) {
    FUEL("Tankstelle", "Tankstelle", "zur nächsten Tankstelle", setOf("amenity/fuel"), listOf("tankstelle", "tanke")),
    CHARGING("Ladestation", "Ladestation", "zur nächsten Ladestation", setOf("amenity/charging_station"),
        listOf("ladestation", "ladesaeule", "e tankstelle", "stromtankstelle", "schnellladestation", "ladepunkt",
            "schnelllader", "e ladestation")),
    PARKING("Parkplatz", "Parkplatz", "zum nächsten Parkplatz", setOf("amenity/parking", "amenity/parking_entrance"),
        listOf("parkplatz", "parkhaus", "parkgarage", "tiefgarage")),
    REST_AREA("Raststätte", "Raststätte", "zur nächsten Raststätte", setOf("highway/services", "highway/rest_area"),
        listOf("raststaette", "rastplatz", "raststation", "autobahnraststaette")),
    CAR_REPAIR("Autowerkstatt", "Werkstatt", "zur nächsten Werkstatt", setOf("shop/car_repair"),
        listOf("werkstatt", "autowerkstatt", "kfz werkstatt", "autoreparatur")),
    PHARMACY("Apotheke", "Apotheke", "zur nächsten Apotheke", setOf("amenity/pharmacy"), listOf("apotheke")),
    HOSPITAL("Krankenhaus", "Krankenhaus", "zum nächsten Krankenhaus", setOf("amenity/hospital"),
        listOf("krankenhaus", "spital", "klinik", "klinikum")),
    SUPERMARKET("Supermarkt", "Supermarkt", "zum nächsten Supermarkt", setOf("shop/supermarket"), listOf("supermarkt")),
    ATM("Geldautomat", "Bankomat", "zum nächsten Bankomaten", setOf("amenity/atm", "amenity/bank"),
        listOf("bankomat", "bankomaten", "geldautomat", "geldautomaten")),
    CAR_WASH("Autowaschanlage", "Waschanlage", "zur nächsten Waschanlage", setOf("amenity/car_wash"),
        listOf("waschanlage", "waschstrasse", "autowaesche", "autowaschanlage"));

    /** true when a found place carries one of this kind's OSM tags (Nominatim `category`/`type`). */
    fun matches(category: String?, type: String?): Boolean =
        (category.orEmpty().lowercase() + "/" + type.orEmpty().lowercase()) in osm

    companion object {
        /** The kind for a spoken word ("Tankstelle", "Parkhaus", "Ladesäule"), or null. */
        fun of(word: String): PoiKind? {
            val folded = WorldText.fold(word)
            return entries.firstOrNull { kind -> kind.words.any { it == folded } }
        }
    }
}

/** One recognised navigation wish. */
internal sealed interface NavWish {
    /** Guide to a named place; [preview] = "Wie komme ich nach …?" (show the route first and ask). */
    data class Drive(val destination: String, val region: String?, val wishes: RouteWishes, val preview: Boolean) : NavWish
    /** Guide to the nearest place of a kind ("Bring mich zur nächsten Tankstelle"). */
    data class Nearest(val kind: PoiKind, val wishes: RouteWishes, val preview: Boolean) : NavWish
    /** "Wie weit ist es nach Graz?" – distance and driving time only. */
    data class HowFar(val destination: String?, val region: String?, val kind: PoiKind?) : NavWish
    /** "Bring mich nach Hause" – the home address is not stored here. */
    data object Home : NavWish
    /** "Starte die Navigation" – asks "Wohin?". */
    data object Start : NavWish
    /** "Navigation beenden". */
    data object Stop : NavWish
    /** "Wie lange noch?" (only while guiding). */
    data object Remaining : NavWish
    /** "Nimm die kürzeste Route", "Fahr ohne Autobahn" (only while guiding). */
    data class Change(val wishes: RouteWishes) : NavWish
    /** "Gibt es eine andere Route?" (only while guiding). */
    data object Alternatives : NavWish
    /** "Wiederhole die Ansage" (only while guiding). */
    data object Repeat : NavWish
    /** "Route neu berechnen" (only while guiding): the same wishes, from here. */
    data object Recalculate : NavWish
    /** "Gibt es Staus?", "Verkehrsmeldungen". */
    data object Traffic : NavWish
    /**
     * The drive's camera view on the stage instead of the map (only while guiding): on ([on]) – "Kamera an",
     * "Kamera statt Karte" – or off – "Kamera aus", "Zurück zur Karte".
     */
    data class Camera(val on: Boolean) : NavWish
}

/**
 * The navigation recogniser: pure, without side effects, and rejecting. It takes only sentences that are clearly
 * a navigation order or a question about the drive; a question of another area ("Wo ist …" of Welt-Blick, the
 * cockpit's own screens, Fahrmodus, media, phone, files) is left alone.
 */
internal object NavWishes {
    private const val MAX_INPUT = 200
    private const val MAX_DESTINATION = 100
    private const val PREP = "(nach|zum|zur|zu|ins|in\\s+die|in\\s+den|in\\s+das|ans|an\\s+den|an\\s+die|an\\s+das|" +
        "bis\\s+nach|bis\\s+zum|bis\\s+zur|bis)"
    private const val ADVERBS = "(?:\\s+(?:bitte|jetzt|schnell|sofort|mal|gleich|doch|am\\s+\\p{L}+|" +
        "auf\\s+(?:dem|der)\\s+\\p{L}+\\s+(?:weg|route|strecke)|(?:über|ueber)\\s+die\\s+\\p{L}+\\s+(?:route|strecke)|" +
        "ohne\\s+\\p{L}+))*"

    private val lead = Regex("(?iu)^(?:(?:hey|hallo|okay|ok|bitte|jetzt|so|also|und|dann)[\\s,]+)+")
    private val trailing = Regex("(?iu)[\\s.!?,;:]+$")

    private val stop = Regex("(?iu)^(?:(?:beende|beenden|stopp|stoppe|stop|halte|brich)\\s+(?:die\\s+)?" +
        "(?:navigation|navi|zielführung|zielfuehrung|routenführung|routenfuehrung)(?:\\s+(?:ab|an|bitte|jetzt))?|" +
        "(?:navigation|navi|zielführung|zielfuehrung|routenführung|routenfuehrung)\\s+(?:beenden|stoppen|aus|abbrechen|" +
        "ausschalten|beendet|stopp|stop|ende|aufhören|aufhoeren)(?:\\s+bitte)?|keine\\s+navigation\\s+mehr|" +
        "ich\\s+brauche\\s+keine\\s+navigation\\s+mehr)$")
    private val start = Regex("(?iu)^(?:starte?\\s+(?:die\\s+|eine\\s+)?(?:navigation|navi|zielführung|zielfuehrung|routenführung|" +
        "routenfuehrung)|(?:navigation|navi|zielführung|zielfuehrung)\\s+(?:starten|an|ein|einschalten|öffnen|oeffnen)|" +
        "öffne\\s+(?:die\\s+)?navigation|oeffne\\s+(?:die\\s+)?navigation|ich\\s+brauche\\s+(?:eine\\s+)?navigation|" +
        "navigiere(?:\\s+mich)?|navigation)$")
    private val home = Regex("(?iu)^(?:bring|bringe|fahr|fahre|führ|führe|fuehr|fuehre|lotse|lots|navigier|navigiere|leite)" +
        "(?:\\s+mich)?$ADVERBS\\s+(?:nach\\s+hause|heim|zu\\s+mir\\s+nach\\s+hause)$")
    private val traffic = Regex("(?iu)^(?:gibt\\s+es\\s+(?:gerade\\s+|aktuell\\s+|jetzt\\s+)?(?:einen\\s+|ein\\s+)?(?:stau|staus|" +
        "verkehrsmeldungen|baustellen|sperren|sperrungen|verkehrsbehinderungen)(?:\\s+.*)?|verkehrsmeldungen(?:\\s+.*)?|" +
        "verkehrslage|verkehrsinfo|verkehrsinfos|staumeldungen|wie\\s+ist\\s+(?:der|die)\\s+(?:verkehr|verkehrslage)(?:\\s+.*)?|" +
        "(?:die\\s+)?(?:ö3|oe3)[\\s-]*(?:verkehr|verkehrsmeldungen|verkehrsservice|staumeldungen)(?:\\s+.*)?)$")

    private val remaining = Regex("(?iu)^(?:wie\\s+(?:lange|weit)\\s+(?:noch|ist\\s+es\\s+noch|fahren\\s+wir\\s+noch|fahre\\s+ich\\s+noch|" +
        "dauert\\s+es\\s+noch|dauert\\s+die\\s+fahrt\\s+noch|brauchen\\s+wir\\s+noch|brauche\\s+ich\\s+noch)|" +
        "wann\\s+(?:sind\\s+wir|bin\\s+ich|komme\\s+ich|kommen\\s+wir)\\s+(?:da|an|dort)|wann\\s+ist\\s+die\\s+ankunft|" +
        "ankunftszeit|restzeit|restliche\\s+fahrzeit|wie\\s+viele\\s+kilometer\\s+(?:sind\\s+es\\s+)?noch)$")
    private val change = Regex("(?iu)^(?:nimm|nehmen\\s+wir|fahr|fahre|wähle|waehle|zeig\\s+mir|berechne|nimm\\s+lieber|" +
        "lieber|ich\\s+(?:will|möchte|moechte)|navigiere)\\s+(?:mir\\s+)?(?:die|den|eine|einen)?\\s*" +
        "(?:schnellst|kürzest|kuerzest|sparsamst|effizientest|spritsparend)\\p{L}*\\s+(?:route|strecke|weg|variante)|" +
        "^(?:fahr|fahre|navigiere|nimm\\s+eine\\s+route|lieber|bitte)?\\s*(?:ohne|vermeide|meide)\\s+(?:die\\s+)?" +
        "(?:autobahn|autobahnen|maut|mautstraßen|mautstrassen|vignette|fähre|faehre|fähren|faehren)" +
        "(?:\\s+(?:und|oder)\\s+(?:ohne\\s+)?(?:die\\s+)?(?:autobahn|autobahnen|maut|fähre|faehre)\\p{L}*)?$")
    private val alternatives = Regex("(?iu)^(?:(?:zeig\\s+mir\\s+)?(?:eine\\s+|die\\s+)?(?:andere|alternative|alternativen)\\s+" +
        "(?:route|routen|strecke|strecken|wege?)|alternativen(?:\\s+zeigen)?|alternativrouten?|" +
        "gibt\\s+es\\s+(?:eine\\s+)?(?:andere|schnellere|kürzere|kuerzere|bessere|alternative)\\s+(?:route|strecke|weg))$")
    private val repeat = Regex("(?iu)^(?:wiederhol\\p{L}*\\s+(?:bitte\\s+)?(?:die\\s+|das\\s+)?(?:letzte\\s+)?ansage|" +
        "was\\s+war\\s+die\\s+(?:letzte\\s+)?ansage|nochmal\\s+die\\s+ansage|noch\\s+einmal\\s+die\\s+ansage|" +
        "wie\\s+geht'?s\\s+weiter|wie\\s+geht\\s+es\\s+weiter|wo\\s+muss\\s+ich\\s+(?:als\\s+nächstes\\s+|als\\s+naechstes\\s+)?" +
        "(?:abbiegen|hin|lang|fahren|rausfahren|abfahren)|welche\\s+spur|welche\\s+ausfahrt)$")

    /**
     * The camera view of a drive, read on the folded sentence ([WorldText.fold]: lower case, umlauts spelt out, every
     * other character a single space). Whole sentences only: a camera somewhere else ("Zeig mir die Kamera am
     * Stephansplatz"), the phone's camera app ("Öffne die Kamera"), a photo or a camera at home never match, and a bare
     * "Kamera" or "Zeig mir die Kamera" is no order to switch. Everyday fill words ("Mach mal die Kamera an", "Kamera
     * bitte an", "Kamera wieder aus") and the words of a switch ("Schalte auf Kamera um", "Navigiere zur Kameraansicht",
     * "Bring mich zur Karte") are part of it (cross-check of 18.12.2026).
     */
    private const val CAMERA = "kamera(?: ?(?:ansicht|bild|sicht|modus))?"
    private const val CAMERA_VIEW = "kamera ?(?:ansicht|bild|sicht|modus)"
    private const val MAP = "(?:karte|kartenansicht|karten ansicht|live ?karte)"
    /** Fill words between the words of an order: "Mach mal die Kamera an", "Kamera bitte wieder aus". */
    private const val FILL = "(?: (?:bitte|mal|jetzt|wieder|doch|gleich|sofort))*"
    private const val ARTICLE = "(?:die |das |den )?"
    /** The verbs of a switch to the other view; "navigiere/bring mich zur …" too – a view is never a destination. */
    private const val GO = "(?:wechsle|wechsel|schalte|schalt|geh|gehe|navigiere|navigier|bring mich|bringe mich|" +
        "fuehr mich|fuehre mich)"
    private const val SWITCH_ON = "(?:an|ein|einschalten|anschalten|anmachen|aktivieren)"
    private val cameraOn = Regex("^(?:$ARTICLE$CAMERA_VIEW$FILL(?: (?:an|ein|einschalten|anschalten|anmachen|aktivieren|zeigen|starten))?|" +
        "${ARTICLE}kamera$FILL $SWITCH_ON|" +
        "(?:schalte|schalt|mach|mache)$FILL $ARTICLE$CAMERA$FILL (?:an|ein)|" +
        "(?:zeig|zeige)(?: mir)?$FILL $ARTICLE$CAMERA_VIEW|" +
        "(?:zeig|zeige) (?:mir )?die (?:strasse|fahrbahn) (?:mit der|durch die|im|in der) $CAMERA|" +
        "$ARTICLE$CAMERA (?:statt|anstatt|anstelle) (?:der )?$MAP|" +
        "(?:$GO )?(?:zur|zum|auf die|auf den|in die|in den) $CAMERA_VIEW|" +
        "(?:schalte|schalt|wechsle|wechsel|geh|gehe)$FILL (?:auf|zur|zum|zu) $ARTICLE$CAMERA um|" +
        "(?:schalte|schalt) um auf $ARTICLE$CAMERA|" +
        "${ARTICLE}kamera bitte)(?: bitte)?$")
    private val cameraOff = Regex("^(?:$ARTICLE$CAMERA$FILL (?:aus|ausschalten|abschalten|ausmachen|deaktivieren|beenden|weg|zu)|" +
        "(?:schalte|schalt|mach|mache)$FILL $ARTICLE$CAMERA$FILL (?:aus|ab|zu)|" +
        "$ARTICLE$MAP (?:statt|anstatt|anstelle) (?:der |dem |des )?$CAMERA|" +
        "(?:$GO )?(?:zurueck |wieder )?(?:zur|auf die|in die) $MAP|" +
        "(?:zeig|zeige)(?: mir)?$FILL (?:wieder )?die $MAP|" +
        "$ARTICLE$MAP bitte|" +
        "(?:schalte|schalt|wechsle|wechsel|geh|gehe)$FILL (?:auf|zur|zu) $ARTICLE$MAP um|" +
        "(?:schalte|schalt) um auf $ARTICLE$MAP)(?: bitte)?$")
    /**
     * A polite request is an order too, also with a question mark – as the case file takes "Kannst du mir bitte dieses
     * Zitat prüfen?" and the route "Kannst du mich nach Linz bringen?": "du", the view and the verb of the switch, nothing
     * else. "Kannst du die Kamera sehen?" or "Kann die Kamera die Spur erkennen?" stay questions.
     */
    private const val POLITE = "(?:kannst|koenntest|wuerdest) du"
    private val politeOn = Regex("^(?:$POLITE$FILL $ARTICLE$CAMERA$FILL (?:einschalten|anschalten|anmachen|aktivieren)|" +
        "$POLITE(?: mir)?$FILL $ARTICLE$CAMERA_VIEW$FILL (?:zeigen|einschalten|anschalten|anmachen|aktivieren))(?: bitte)?$")
    private val politeOff = Regex("^(?:$POLITE$FILL $ARTICLE$CAMERA$FILL (?:ausschalten|abschalten|ausmachen|deaktivieren)|" +
        "$POLITE(?: mir)?$FILL (?:wieder )?die $MAP zeigen)(?: bitte)?$")
    /** "Kamera an, nicht die Karte": the negation names the other view; the order is the part in front of it. */
    private val contrastMap = Regex("^(.+?) (?:und |sondern |aber )?(?:nicht|kein\\p{L}*) (?:die |der )?$MAP$")
    private val contrastCamera = Regex("^(.+?) (?:und |sondern |aber )?(?:nicht|kein\\p{L}*) (?:die |das |den |der )?$CAMERA$")
    private val cameraNegated = Regex("\\b(?:nicht|nie|niemals|kein\\p{L}*)\\b")
    /** "Route neu berechnen" (only while guiding): the same route wishes, from where the car is now. */
    private val recalculate = Regex("(?iu)^(?:(?:berechne|berechnen|rechne)\\s+(?:die\\s+)?(?:route|strecke)\\s+" +
        "(?:(?:bitte|jetzt|noch\\s*mal|nochmal)\\s+)*neu|(?:die\\s+)?(?:route|strecke)\\s+(?:bitte\\s+)?neu\\s+" +
        "(?:berechnen|rechnen|planen))(?:\\s+bitte)?$")

    private val drive = Regex("(?iu)^(?:navigier(?:e)?(?:\\s+mich)?|bring(?:e)?\\s+mich|fahr(?:e)?\\s+mich|führ(?:e)?\\s+mich|" +
        "fuehr(?:e)?\\s+mich|lots(?:e)?\\s+mich|leite?\\s+mich|navigation|navi|route|zielführung|zielfuehrung|" +
        "starte\\s+(?:die\\s+)?(?:navigation|zielführung|zielfuehrung|route)|zeig(?:e)?\\s+mir\\s+(?:den\\s+weg|die\\s+route|die\\s+strecke)|" +
        "berechne\\s+(?:mir\\s+)?(?:die|eine|den)\\s+(?:route|weg|strecke)|plane?\\s+(?:mir\\s+)?(?:die|eine)\\s+route)" +
        "$ADVERBS\\s+$PREP\\s+(.+)$")
    private val polite = Regex("(?iu)^(?:kannst|könntest|koenntest|würdest|wuerdest)\\s+du\\s+mich$ADVERBS\\s+$PREP\\s+(.+?)\\s+" +
        "(?:bringen|navigieren|führen|fuehren|lotsen|fahren|leiten)(?:\\s+bitte)?$")
    private val desire = Regex("(?iu)^ich\\s+(?:möchte|moechte|will|muss|würde\\s+gern(?:e)?|wuerde\\s+gern(?:e)?)$ADVERBS\\s+" +
        "$PREP\\s+(.+?)\\s+(?:fahren|navigieren|gebracht\\s+werden|navigiert\\s+werden)$")
    private val howTo = Regex("(?iu)^wie\\s+(?:komme?\\s+ich|kommt\\s+man|fahre?\\s+ich|fährt\\s+man|faehrt\\s+man|gelange\\s+ich|" +
        "gelangt\\s+man)\\s+(?:denn\\s+)?(?:am\\s+\\p{L}+\\s+)?(?:mit\\s+dem\\s+auto\\s+)?(?:von\\s+hier\\s+(?:aus\\s+)?)?" +
        "$PREP\\s+(.+)$")
    private val howFar = Regex("(?iu)^wie\\s+(?:weit|lange)\\s+(?:ist\\s+es|sind\\s+es|fahre\\s+ich|fahr\\s+ich|brauche\\s+ich|" +
        "brauch\\s+ich|braucht\\s+man|fährt\\s+man|faehrt\\s+man)\\s+(?:noch\\s+)?(?:mit\\s+dem\\s+auto\\s+)?" +
        "(?:von\\s+hier\\s+(?:aus\\s+)?)?$PREP\\s+(.+)$")
    private val whereIs = Regex("(?iu)^wo\\s+(?:ist|sind|liegt|liegen|befindet|befinden|gibt|bin|war|habe|hab)\\b")
    private val howLongUntil = Regex("(?iu)^wie\\s+lange\\s+(?:ist|sind)\\s+es\\b")

    /** Times and events: "bis Mitternacht", "bis Dezember", "bis 18 Uhr", "bis zum Geburtstag" ask for time, not a route. */
    private val timeWords = setOf("mitternacht", "neujahr", "heiligabend", "pfingsten", "fasching", "karneval",
        "muttertag", "vatertag", "valentinstag", "uebermorgen", "sonnenaufgang", "sonnenuntergang", "fruehling", "sommer",
        "herbst", "winter", "januar", "jaenner", "februar", "feber", "maerz", "april", "mai", "juni", "juli", "august",
        "september", "oktober", "november", "dezember", "ferien", "rente", "pension", "pruefung", "hochzeit", "geburtstag",
        "monatsende", "jahresende", "zeugnis", "weihnachten", "ostern", "silvester", "wochenende", "feierabend", "urlaub",
        "uhr", "minuten", "stunden", "tage", "wochen", "monate", "jahre")
    /** The end of a clause after "bis" ("bis Anna kommt", "bis der Film anfängt"): a time question. */
    private val clauseEnds = setOf("kommt", "kommen", "ist", "sind", "beginnt", "anfaengt", "losgeht", "endet",
        "aufhoert", "faehrt", "landet", "startet", "fertig", "da", "zurueck", "wach")

    /** Cuts route wishes and fillers off the end of a destination ("Graz auf der schnellsten Route" → "Graz"). */
    private val destinationTail = Regex("(?iu)\\s+(?:(?:auf|über|ueber|mit|via|per)\\s+(?:der|die|dem|den)\\s+\\p{L}+\\s+" +
        "(?:route|strecke|weg|variante)|am\\s+(?:schnellsten|kürzesten|kuerzesten|sparsamsten|effizientesten|besten)|" +
        "(?:und\\s+|aber\\s+)?(?:ohne|vermeide)\\s+(?:die\\s+)?(?:autobahn|maut|vignette|fähre|faehre)\\p{L}*|" +
        "(?:möglichst|moeglichst)\\s+\\p{L}+|bitte|jetzt|sofort|mal|schnell|fahren|navigieren)(?=\\s|$).*$")
    private val leadingArticle = Regex("(?iu)^(?:der|dem|den|die|das|einer|einem|einen|eine|ein)\\s+")
    private val nearestWords = Regex("(?iu)^(?:nächst|naechst|nächstgelegen|naechstgelegen)\\p{L}*\\s+(.+)$")
    private val nearbyWords = Regex("(?iu)^(.+?)\\s+(?:in\\s+der\\s+(?:nähe|naehe)|hier\\s+in\\s+der\\s+(?:nähe|naehe)|in\\s+meiner\\s+(?:nähe|naehe))$")
    private val regionComma = Regex("^(.+?)\\s*,\\s*(\\p{L}[\\p{L} .-]{1,40})$")
    private val regionIn = Regex("^(.+?)\\s+in\\s+(?!der\\b|die\\b|den\\b|dem\\b|das\\b)(\\p{Lu}[\\p{L} .-]{1,40})$")

    /** Words that make a "destination" something else: abstract things, apps, files and other areas' objects. */
    private val notPlaces = setOf(
        "lachen", "weinen", "nachdenken", "schweigen", "schlafen", "staunen", "punkt", "thema", "sache", "loesung",
        "ergebnis", "anfang", "ende", "schluss", "start", "ruhe", "verzweiflung", "weissglut", "wahnsinn", "idee",
        "erfolg", "geld", "ruhm", "glueck", "verstand", "vernunft", "stimmung", "form", "fahrt", "bett", "ziel",
        "laufen", "reden", "sprechen", "kern", "sinn", "zweck", "kapitel", "abschnitt", "absatz", "zeile", "anfangsseite",
        "termin", "besprechung", "meeting", "anruf", "nachricht", "nachrichten", "mail", "email", "e mail",
        "uebersicht", "menue", "hauptmenue", "hilfe", "figur", "avatar", "kamera", "galerie", "kalender", "kontakte",
        "telefon", "einstellungen", "chat", "gespraech", "startseite", "code", "funktion", "klasse", "methode", "branch",
        "repository", "repo", "datei", "ordner", "akte", "akten", "dokument", "dokumente", "pdf", "seite", "musik",
        "lied", "song", "playlist", "video", "sender", "radio", "fernseher", "tv", "licht", "lampe", "heizung",
        "youtube", "spotify", "netflix", "whatsapp", "instagram", "facebook", "telegram", "signal", "gmail", "chrome",
        "browser", "outlook", "tiktok", "play store", "google maps", "maps", "waze", "app", "apps", "anfangszeit",
        "wochenende", "feierabend", "urlaub", "geburtstag", "weihnachten", "ostern", "silvester", "morgen", "heute",
        "montag", "dienstag", "mittwoch", "donnerstag", "freitag", "samstag", "sonntag", "mittag", "abend",
        // Talk and other things that only sound like a destination ("Bring mich zum Lächeln", "Wie komme ich ins Internet?").
        "laecheln", "einschlafen", "aufwachen", "internet", "wlan", "mond", "sonne", "mars", "weltall", "himmel",
        // The drive's two views: "Navigiere zur Kameraansicht", "Bring mich zur Karte" switch the view, never a route.
        "karte", "kartenansicht", "karten ansicht", "live karte", "livekarte", "kameraansicht", "kamera ansicht",
        "kamerabild", "kamera bild", "kamerasicht", "kamera sicht", "kameramodus", "kamera modus")
    private val blockedWords = setOf("datei", "pdf", "ordner", "akte", "akten", "dokument", "kapitel", "funktion", "klasse",
        "methode", "branch", "repository", "repo", "app", "apps", "youtube", "spotify", "netflix", "whatsapp", "instagram",
        "playlist", "song", "lied", "einstellungen", "startseite", "chat", "termin", "zeile", "absatz", "abschnitt", "seite")

    private val otherCommand = Regex("(?iu)^(?:ruf|rufe|schreib|schreibe|spiel|spiele|öffne|oeffne|zeig|zeige|mach|mache|schalte|" +
        "schalt|wie|was|wer|warum|wann|wo|welche|welcher|welches|erzähl|erzaehl|erklär|erklaer|fass|lies|such|suche|stopp|" +
        "halt|sag|sage|hast|habe|kannst|bist|ist|gibt|lösch|loesch|starte|start|beende|ich|du|er|sie|es|wir|ihr)\\b")

    /**
     * The navigation wish in [raw], or null when it is not clearly one. [guiding] = a guidance runs; only then are
     * "Wie lange noch?", route changes, alternatives, "Wiederhole die Ansage" and the camera view taken.
     */
    fun read(raw: String, assistantName: String? = null, guiding: Boolean = false): NavWish? {
        if (raw.length !in 2..MAX_INPUT || raw.any { it.isISOControl() && it != '\n' }) return null
        val text = clean(raw, assistantName)
        if (text.length < 2) return null
        if (DriveMode.command(text) != null) return null
        if (stop.matches(text)) return NavWish.Stop
        if (whereIs.containsMatchIn(text)) {
            return if (guiding && repeat.matches(text)) NavWish.Repeat else null
        }
        if (traffic.matches(text)) return NavWish.Traffic
        if (guiding) {
            camera(raw, text)?.let { return it }
            if (recalculate.matches(text)) return NavWish.Recalculate
            if (remaining.matches(text)) return NavWish.Remaining
            if (alternatives.matches(text)) return NavWish.Alternatives
            if (repeat.matches(text)) return NavWish.Repeat
            if (change.containsMatchIn(text) && (change.matches(text) || changeOnly(text))) return NavWish.Change(wishesIn(text))
        }
        if (home.matches(text)) return NavWish.Home
        if (start.matches(text)) return NavWish.Start
        // Internal cockpit screens ("Navigiere zur Startseite", "Bring mich zum Gedächtnis") belong to the cockpit.
        if (OwnerInternalNavigationIntent.resolve(text, assistantName) != null) return null
        howFar.matchEntire(text)?.let { match ->
            val target = destination(match.groupValues[1], match.groupValues[2]) ?: return null
            if (target is Target.Place && asksForTime(text, match.groupValues[1], target.name)) return null
            return when (target) {
                is Target.Home -> NavWish.Home
                is Target.Place -> NavWish.HowFar(target.name, target.region, null)
                is Target.Kind -> NavWish.HowFar(null, null, target.kind)
            }
        }
        val wishes = wishesIn(text)
        howTo.matchEntire(text)?.let { match ->
            return wish(destination(match.groupValues[1], match.groupValues[2]) ?: return null, wishes, preview = true)
        }
        for (pattern in listOf(drive, polite, desire)) {
            val match = pattern.matchEntire(text) ?: continue
            return wish(destination(match.groupValues[1], match.groupValues[2]) ?: return null, wishes, preview = false)
        }
        return null
    }

    /**
     * The owner's answer to "Wohin?": a destination ("Graz", "Nach Wien", "Zur nächsten Tankstelle") or a full
     * navigation sentence. Null when it is not a destination – another order, a question or too long.
     */
    fun destinationAnswer(raw: String, assistantName: String? = null): NavWish? {
        read(raw, assistantName)?.let { wish ->
            return wish.takeIf { it is NavWish.Drive || it is NavWish.Nearest || it is NavWish.Home }
        }
        if (raw.length > 80 || raw.contains('?')) return null
        val text = clean(raw, assistantName)
        if (text.length < 2 || text.split(' ').size > 8 || otherCommand.containsMatchIn(text)) return null
        if (OwnerInternalNavigationIntent.resolve(text, assistantName) != null) return null
        val prepared = Regex("(?iu)^$PREP\\s+(.+)$").matchEntire(text)
        val target = if (prepared != null) destination(prepared.groupValues[1], prepared.groupValues[2])
            else destination("nach", text)
        return wish(target ?: return null, wishesIn(text), preview = false)
    }

    /** "Abbrechen", "Nein", "Doch nicht" as the answer to "Wohin?". */
    fun cancels(raw: String, assistantName: String? = null): Boolean {
        val text = WorldText.fold(clean(raw, assistantName))
        return text in setOf("abbrechen", "nein", "nichts", "doch nicht", "egal", "keine", "keins", "lass es", "vergiss es",
            "nein danke", "abbruch", "stopp", "stop", "nirgends", "nirgendwohin")
    }

    /** The route wishes said anywhere in [text]. */
    fun wishesIn(text: String): RouteWishes {
        val folded = WorldText.fold(text)
        val economy = Regex("\\b(?:sparsam\\p{L}*|effizient\\p{L}*|spritspar\\p{L}*|verbrauchsarm\\p{L}*|oekologisch\\p{L}*)\\b")
            .containsMatchIn(folded)
        val shortest = economy || Regex("\\b(?:kuerzest\\p{L}*|kurzest\\p{L}*|kuerzere\\p{L}*)\\b").containsMatchIn(folded)
        val trigger = Regex("\\b(?:ohne|keine|vermeide|vermeiden|meide|meiden)\\b").find(folded)
        val avoided = trigger?.let { folded.substring(it.range.first) }.orEmpty()
        val after = Regex("\\bautobahn\\p{L}*\\s+(?:meiden|vermeiden)\\b").containsMatchIn(folded)
        return RouteWishes(
            profile = if (shortest) RouteProfile.SHORTEST else RouteProfile.FASTEST,
            avoidHighways = after || Regex("\\bautobahn").containsMatchIn(avoided),
            avoidTolls = Regex("\\b(?:maut|vignette)").containsMatchIn(avoided),
            avoidFerries = Regex("\\bfaehre").containsMatchIn(avoided),
            economy = economy)
    }

    private fun changeOnly(text: String): Boolean = !Regex("(?iu)\\s$PREP\\s").containsMatchIn(text)

    /**
     * The camera view on or off, or null. A question is never an order to switch – except the polite request ("Kannst du
     * die Kamera einschalten?"); a negation only when it names the other view ("Kamera an, nicht die Karte").
     */
    private fun camera(raw: String, text: String): NavWish.Camera? {
        val folded = WorldText.fold(text)
        if (raw.contains('?')) {
            if (cameraNegated.containsMatchIn(folded)) return null
            return when {
                politeOn.matches(folded) -> NavWish.Camera(true)
                politeOff.matches(folded) -> NavWish.Camera(false)
                else -> null
            }
        }
        contrastMap.matchEntire(folded)?.let { return if (order(it.groupValues[1]) == true) NavWish.Camera(true) else null }
        contrastCamera.matchEntire(folded)?.let { return if (order(it.groupValues[1]) == false) NavWish.Camera(false) else null }
        return order(folded)?.let { NavWish.Camera(it) }
    }

    /** true: the camera view on, false: off, null: no order to switch (a negation or another sentence). */
    private fun order(folded: String): Boolean? {
        if (cameraNegated.containsMatchIn(folded)) return null
        return when {
            cameraOn.matches(folded) || politeOn.matches(folded) -> true
            cameraOff.matches(folded) || politeOff.matches(folded) -> false
            else -> null
        }
    }

    /**
     * "Wie lange ist es noch bis …" asks for time far more often than for a route. A time word, a clock time or a
     * clause ("bis Anna kommt") is never a destination; and for this form only "nach …" or a place name right after
     * "bis" counts – "bis zur Prüfung" is a time question ("bis zur nächsten Tankstelle" never gets here: a kind).
     */
    private fun asksForTime(text: String, preposition: String, place: String): Boolean {
        val words = WorldText.fold(place).split(' ')
        if (words.any { it in timeWords } || words.last() in clauseEnds || place.none { it.isLetter() }) return true
        if (!howLongUntil.containsMatchIn(text)) return false
        val prep = preposition.lowercase().replace(Regex("\\s+"), " ")
        return !(prep == "nach" || prep == "bis nach" || (prep == "bis" && place.first().isUpperCase()))
    }

    private sealed interface Target {
        data class Place(val name: String, val region: String?) : Target
        data class Kind(val kind: PoiKind) : Target
        data object Home : Target
    }

    private fun wish(target: Target, wishes: RouteWishes, preview: Boolean): NavWish = when (target) {
        is Target.Home -> NavWish.Home
        is Target.Kind -> NavWish.Nearest(target.kind, wishes, preview)
        is Target.Place -> NavWish.Drive(target.name, target.region, wishes, preview)
    }

    private fun clean(raw: String, assistantName: String?): String {
        var text = OwnerAppLookupIntent.stripAddress(raw.trim(), assistantName).trim()
        text = text.replace(lead, "").replace(trailing, "").trim()
        return text.replace(Regex("\\s+"), " ").trim('"', '„', '“', '\'', ' ')
    }

    /** The destination after [preposition], or null when it is no place (an app, a file, "zum Lachen"). */
    private fun destination(preposition: String, raw: String): Target? {
        var text = raw.replace(destinationTail, "").replace(trailing, "").trim().trim('"', '„', '“', '\'')
        val prep = preposition.lowercase().replace(Regex("\\s+"), " ")
        if (Regex("(?iu)^(?:hause|heim)$").matches(text)) return Target.Home
        if (prep.startsWith("zu") || prep.startsWith("an") || prep.startsWith("in") || prep.startsWith("bis z"))
            text = text.replace(leadingArticle, "")
        nearestWords.matchEntire(text)?.let { return PoiKind.of(it.groupValues[1].replace(trailing, ""))?.let(Target::Kind) }
        nearbyWords.matchEntire(text)?.let { match ->
            return PoiKind.of(match.groupValues[1].replace(leadingArticle, ""))?.let(Target::Kind)
        }
        PoiKind.of(text)?.let { return Target.Kind(it) }
        if (text.length !in 2..MAX_DESTINATION || text.count { it.isLetterOrDigit() } < 2) return null
        if (text.split(' ').size > 10) return null
        val folded = WorldText.fold(text)
        if (folded in notPlaces || folded.split(' ').any { it in blockedWords }) return null
        if (OwnerAppLookupIntent.looksLikeFileTarget(text)) return null
        regionComma.matchEntire(text)?.let { match ->
            if (PlaceSearch.countryCode(match.groupValues[2].trim()) != null)
                return Target.Place(match.groupValues[1].trim(), match.groupValues[2].trim())
        }
        regionIn.matchEntire(text)?.let { match ->
            val region = match.groupValues[2].trim()
            return if (PlaceSearch.countryCode(region) != null) Target.Place(match.groupValues[1].trim(), region)
            else Target.Place(match.groupValues[1].trim() + ", " + region, null)
        }
        return Target.Place(text, null)
    }
}
