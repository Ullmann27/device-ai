package at.heinz.deviceai.worldview

import java.util.Locale

/**
 * A kind of shop or service the owner may ask for by its everyday German word, with the OpenStreetMap tags that mean
 * it. Only tags that the OpenStreetMap wiki lists are used (Key:shop and Map features, read 18.12.2026).
 */
internal enum class ShopCategory(val label: String, val plural: String, val tags: List<Pair<String, String>>,
                                 internal val words: List<String>) {
    SUPERMARKET("Supermarkt", "Supermärkte", listOf("shop" to "supermarket"),
        listOf("supermarkt", "supermärkte", "supermaerkte", "lebensmittelgeschäft", "lebensmittelgeschaeft", "lebensmittelladen")),
    CONVENIENCE("Nahversorger", "Nahversorger", listOf("shop" to "convenience"), listOf("nahversorger", "greißler", "greissler")),
    BAKERY("Bäckerei", "Bäckereien", listOf("shop" to "bakery"),
        listOf("bäckerei", "baeckerei", "bäcker", "baecker", "bäckereien", "baeckereien")),
    BUTCHER("Fleischerei", "Fleischereien", listOf("shop" to "butcher"),
        listOf("fleischerei", "fleischer", "fleischhauer", "metzgerei", "metzger", "fleischereien", "metzgereien")),
    PHARMACY("Apotheke", "Apotheken", listOf("amenity" to "pharmacy"), listOf("apotheke", "apotheken")),
    CHEMIST("Drogerie", "Drogerien", listOf("shop" to "chemist"), listOf("drogerie", "drogeriemarkt", "drogerien")),
    FUEL("Tankstelle", "Tankstellen", listOf("amenity" to "fuel"), listOf("tankstelle", "tankstellen")),
    BANK("Bank", "Banken", listOf("amenity" to "bank"), listOf("bank", "banken", "bankfiliale")),
    ATM("Geldautomat", "Geldautomaten", listOf("amenity" to "atm"), listOf("geldautomat", "bankomat", "geldautomaten", "bankomaten")),
    POST("Postamt", "Postämter", listOf("amenity" to "post_office"),
        listOf("postamt", "post", "postfiliale", "postämter", "postaemter")),
    CAFE("Café", "Cafés", listOf("amenity" to "cafe"), listOf("café", "cafe", "kaffeehaus", "cafés", "cafes", "kaffeehäuser")),
    RESTAURANT("Restaurant", "Restaurants", listOf("amenity" to "restaurant"),
        listOf("restaurant", "gasthaus", "wirtshaus", "restaurants", "gasthäuser")),
    HAIRDRESSER("Friseur", "Friseure", listOf("shop" to "hairdresser"), listOf("friseur", "frisör", "frisoer", "friseure")),
    FLORIST("Blumengeschäft", "Blumengeschäfte", listOf("shop" to "florist"),
        listOf("blumengeschäft", "blumengeschaeft", "blumenladen", "florist", "blumengeschäfte")),
    BOOKS("Buchhandlung", "Buchhandlungen", listOf("shop" to "books"), listOf("buchhandlung", "buchladen", "buchhandlungen")),
    DIY("Baumarkt", "Baumärkte", listOf("shop" to "doityourself", "shop" to "hardware"),
        listOf("baumarkt", "baumärkte", "baumaerkte", "eisenwarenhandlung")),
    CLOTHES("Bekleidungsgeschäft", "Bekleidungsgeschäfte", listOf("shop" to "clothes"),
        listOf("bekleidungsgeschäft", "bekleidungsgeschaeft", "kleidergeschäft", "kleidergeschaeft", "modegeschäft", "modegeschaeft")),
    SHOES("Schuhgeschäft", "Schuhgeschäfte", listOf("shop" to "shoes"), listOf("schuhgeschäft", "schuhgeschaeft", "schuhladen")),
    ELECTRONICS("Elektronikgeschäft", "Elektronikgeschäfte", listOf("shop" to "electronics"),
        listOf("elektronikgeschäft", "elektronikgeschaeft", "elektronikmarkt", "elektrogeschäft", "elektrogeschaeft")),
    OPTICIAN("Optiker", "Optiker", listOf("shop" to "optician"), listOf("optiker")),
    BICYCLE("Fahrradgeschäft", "Fahrradgeschäfte", listOf("shop" to "bicycle"),
        listOf("fahrradgeschäft", "fahrradgeschaeft", "fahrradladen", "radgeschäft", "radgeschaeft", "fahrradhändler"));

    companion object {
        private val byWord: Map<String, ShopCategory> =
            entries.flatMap { category -> category.words.map { it to category } }.toMap()

        /** The category of one German word as the owner said it; null for any word that is not in the table. */
        fun ofWord(word: String): ShopCategory? = byWord[word.trim().lowercase(Locale.GERMAN)]

        /** All words of the table as one regex alternation, longest first. */
        internal val alternation: String = byWord.keys.sortedByDescending { it.length }.joinToString("|") { Regex.escape(it) }
    }
}

/** What the owner asked about the world outside the phone. */
internal sealed interface WorldQuestion {
    /**
     * "Wie schaut es derzeit in Peru aus" – a look at [place] through a public camera. [explicitCamera]: the owner
     * named a camera, a webcam or a live picture; without it the sentence only implies the wish.
     */
    data class LiveView(val place: String, val explicitCamera: Boolean) : WorldQuestion

    /** "Zähle die Personen am Bild" – count (and mark) the persons in the picture that is being shown. */
    data object CountPeople : WorldQuestion

    /**
     * Shops around the owner ([place] null) or in a named place. [category] null = any shop.
     * [nearestOnly]: "wo ist der nächste Supermarkt" – one answer, the nearest.
     */
    data class NearbyShops(val category: ShopCategory?, val place: String?, val nearestOnly: Boolean) : WorldQuestion

    /** "Wo ist das Legoland in Deutschland" – [name] in [region]; [wantsStreet]: the owner asked for street or address. */
    data class WhereIs(val name: String, val region: String?, val wantsStreet: Boolean) : WorldQuestion

    /** "Wo ist dieses Geschäft, welche Straße" – street and house number of the shop that was named or shown last. */
    data object StreetOfShown : WorldQuestion
}

/**
 * Reads a question about places from one utterance – as a pure function: text in, question or null out. It is strict:
 * a sentence counts only when it has one of the forms below from its first to its last word; an unknown word, a
 * sentence about the owner's own things ("wo ist mein Handy", "wo ist die Datei …") or anything oversized is no
 * question for this area. It decides nothing about other intents and is hooked in nowhere by itself.
 */
internal object WorldQuestions {
    const val MAX_LENGTH = 160
    private const val MAX_NAME = 60

    private val quotes = Regex("[\"„“”‚‘«»]")
    private val closing = Regex("""[\s?.!…]+$""")
    private val courtesyLead = Regex("(?iu)^(?:(?:bitte|also|so|ok|okay|du|hey|sag\\s+mal|sag\\s+mir(?:\\s+mal)?|weißt\\s+du|weisst\\s+du|" +
        "kannst\\s+du\\s+mir\\s+sagen)\\s+)+")
    private val courtesyTail = Regex("(?iu)\\s+(?:bitte|danke)$")
    private val spaces = Regex("""\s+""")

    private const val FILL = "(?:(?:bitte|mal|kurz|doch|denn|eigentlich|überhaupt|ueberhaupt|genau|hier)\\s+)*"
    private const val NOW = "(?:(?:derzeit|gerade|jetzt|aktuell|momentan|zurzeit|im\\s+moment|zur\\s+zeit|heute|live|eben)\\s+)*"
    private const val WORD = "[\\p{L}\\p{N}][\\p{L}\\p{N}.'’&-]*"
    /** One to five words, as few as the rest of the sentence allows. */
    private const val NAME = "($WORD(?:\\s+$WORD){0,4}?)"
    private const val COUNT = "(?:zähl|zähle|zaehl|zaehle)"
    private const val MARK = "(?:markier|markiere)"
    private const val HOW_MANY = "(?:wie\\s+viele|wieviele)"
    private const val THERE = "(?:\\s+(?:da|dort|gerade|jetzt|denn))*"
    /** Words for a camera only. A "Livestream" or a "Live-Übertragung" of something is a wish for the media area. */
    private const val CAMERA = "(?:(?:live-?\\s?)?(?:kamera|webcam|straßenkamera|strassenkamera|verkehrskamera|cam)|" +
        "live-?\\s?bild|livecam)"
    private const val AT = "(?:in|im|am|auf|bei|an|vor|aus|von|vom|über|ueber|rund\\s+um|um)"
    private const val PEOPLE = "(?:personen|menschen|leute|fußgänger|fussgaenger|fußgaenger|fussgänger|passanten)"
    private const val PICTURE = "(?:bild|foto|video|kamerabild|livebild|live-bild|stream|standbild|bildschirm|display)"
    private const val ON_PICTURE = "(?:\\s+(?:am|im|auf\\s+dem|in\\s+dem|auf\\s+diesem|in\\s+diesem|aufm|vom)\\s+$PICTURE)"
    private const val SHOPS = "(?:geschäfte|geschaefte|läden|laeden|shops|einkaufsmöglichkeiten|einkaufsmoeglichkeiten)"
    private const val AROUND = "(?:in\\s+(?:der|meiner|unserer)\\s+(?:umgebung|nähe|naehe|gegend|nachbarschaft)|hier\\s+in\\s+der\\s+(?:umgebung|nähe|naehe|gegend)|" +
        "um\\s+mich\\s+herum|rund\\s+um\\s+mich|ums\\s+eck|um\\s+die\\s+ecke|hier)"
    private const val STREET = "(?:straße|strasse|gasse|adresse|anschrift)"
    private const val THAT_SHOP = "(?:dieses\\s+geschäft|dieses\\s+geschaeft|das\\s+geschäft|das\\s+geschaeft|dieser\\s+laden|der\\s+laden|das)"
    private val CATEGORY = "(" + ShopCategory.alternation + ")"

    private fun rx(pattern: String) = Regex("(?iu)^$pattern$")

    private val countPeople = listOf(
        rx("$COUNT\\s+(?:mir\\s+)?$FILL(?:(?:die|alle)\\s+)?$PEOPLE$ON_PICTURE?"),
        rx("$COUNT\\s+(?:mir\\s+)?$FILL$HOW_MANY\\s+$PEOPLE\\s+(?:da\\s+|dort\\s+)?(?:zu\\s+sehen\\s+)?sind"),
        rx("$HOW_MANY\\s+$PEOPLE\\s+(?:sind|stehen|gehen|laufen|siehst\\s+du|sieht\\s+man)$THERE$ON_PICTURE(?:\\s+zu\\s+sehen)?"),
        rx("$HOW_MANY\\s+$PEOPLE\\s+(?:sind|siehst\\s+du|sieht\\s+man)$THERE\\s+zu\\s+sehen"),
        rx("$HOW_MANY\\s+$PEOPLE\\s+siehst\\s+du$THERE"),
        rx("$MARK\\s+(?:mir\\s+)?$FILL(?:die|alle)\\s+$PEOPLE$ON_PICTURE?(?:\\s+und\\s+$COUNT\\s+sie)?"),
        rx("$COUNT\\s+und\\s+$MARK\\s+(?:mir\\s+)?(?:die|alle)\\s+$PEOPLE$ON_PICTURE?"))

    private val streetOfShown = listOf(
        rx("wo\\s+(?:genau\\s+)?(?:ist|liegt|befindet\\s+sich)\\s+(?:dieses\\s+geschäft|dieses\\s+geschaeft|dieser\\s+laden)" +
            "(?:\\s+(?:genau\\s+|und\\s+)?(?:in\\s+)?welche[r]?\\s+$STREET(?:\\s+ist\\s+das)?)?"),
        rx("(?:in\\s+)?welche[r]?\\s+$STREET(?:\\s+(?:ist|liegt|hat)\\s+$THAT_SHOP)?"),
        rx("(?:wie\\s+(?:lautet|ist)|was\\s+ist)\\s+die\\s+(?:adresse|anschrift)\\s+(?:von\\s+diesem\\s+geschäft|von\\s+diesem\\s+geschaeft|" +
            "von\\s+diesem\\s+laden|dieses\\s+geschäfts|dieses\\s+geschaefts|davon)"))

    /** Group 1: the category word. */
    private val nearestOfKind = listOf(
        rx("wo\\s+(?:ist|finde\\s+ich|gibt\\s+es)\\s+$FILL(?:der|die|das|den)\\s+(?:nächste[nrs]?|naechste[nrs]?|nächstgelegene[nrs]?)\\s+$CATEGORY" +
            "(?:\\s+$AROUND)?"),
        rx("(?:wo\\s+)?gibt\\s+es\\s+$FILL(?:$AROUND\\s+)?(?:einen|eine|ein)\\s+$CATEGORY(?:\\s+$AROUND)?"),
        rx("wo\\s+ist\\s+$FILL(?:$AROUND\\s+)?(?:einen|eine|ein)\\s+$CATEGORY(?:\\s+$AROUND)?"),
        rx("(?:ich\\s+(?:suche|brauche)|such|suche)\\s+(?:mir\\s+)?$FILL(?:einen|eine|ein|den\\s+nächsten|die\\s+nächste|das\\s+nächste)\\s+$CATEGORY" +
            "(?:\\s+$AROUND)?"))

    /** Group 1: the category word (plural forms are in the table). */
    private val kindAround = listOf(
        rx("(?:welche|was\\s+für)\\s+$CATEGORY\\s+(?:gibt\\s+es|sind|haben\\s+wir)\\s+$AROUND"),
        rx("(?:nenn|nenne|zeig|zeige|sag)\\s+mir\\s+$FILL(?:die\\s+|alle\\s+)?$CATEGORY\\s+$AROUND"))

    private val shopsAround = listOf(
        rx("(?:welche|was\\s+für)\\s+$SHOPS\\s+(?:gibt\\s+es|sind|haben\\s+wir|hat\\s+es)\\s+(?:denn\\s+)?$AROUND"),
        rx("was\\s+gibt\\s+es\\s+$AROUND\\s+(?:für|an)\\s+$SHOPS"),
        rx("was\\s+gibt\\s+es\\s+(?:für|an)\\s+$SHOPS\\s+$AROUND"),
        rx("(?:nenn|nenne|zeig|zeige|sag)\\s+mir\\s+$FILL(?:die\\s+|alle\\s+)?$SHOPS\\s+(?:$AROUND|der\\s+(?:umgebung|nähe|naehe|gegend))"),
        rx("$SHOPS\\s+(?:$AROUND|der\\s+(?:umgebung|nähe|naehe|gegend))"))

    /** Group 1: the place. */
    private val shopsInPlace = listOf(
        rx("(?:welche|was\\s+für)\\s+$SHOPS\\s+(?:gibt\\s+es|sind|hat\\s+es)\\s+(?:in|im|am|bei|auf)\\s+$NAME"),
        rx("(?:nenn|nenne|zeig|zeige|sag)\\s+mir\\s+$FILL(?:die\\s+|alle\\s+)?$SHOPS\\s+(?:in|im|am|bei|auf|von)\\s+$NAME"))

    /** Group 1: the place. The owner named a camera or a live picture. */
    private val cameraAt = listOf(
        rx("(?:zeig|zeige|such|suche|finde|öffne|oeffne)\\s+(?:mir\\s+)?$FILL(?:(?:eine|einen|ein|die|den|das)\\s+)?$CAMERA\\s+$NOW$AT\\s+$NAME"),
        rx("(?:gibt\\s+es\\s+)?(?:(?:eine|einen|ein)\\s+)?$CAMERA\\s+$AT\\s+$NAME"))

    /** Group 1: the place. "Wie schaut es derzeit in Peru aus". */
    private val lookAt = listOf(
        rx("wie\\s+(?:schaut|sieht|schaut's|siehts|sieht's)\\s+(?:es\\s+)?$FILL$NOW$AT\\s+$NAME\\s+$NOW(?:so\\s+)?aus"))

    /** Group 1: name, group 2: region (may be empty). */
    private val whereIs = listOf(
        rx("wo\\s+(?:genau\\s+)?(?:ist|liegt|befindet\\s+sich|steht|finde\\s+ich)\\s+$FILL$NAME(?:\\s+in\\s+$NAME)?(?:\\s+genau)?"))

    /** Group 1: name, group 2: region (may be empty). The owner asked for the street or the address. */
    private val streetOf = listOf(
        rx("in\\s+welcher\\s+(?:straße|strasse|gasse)\\s+(?:ist|liegt|befindet\\s+sich|steht)\\s+$FILL$NAME(?:\\s+in\\s+$NAME)?"),
        rx("(?:wie\\s+(?:lautet|ist)|was\\s+ist)\\s+die\\s+(?:adresse|anschrift)\\s+(?:von|vom|des|der)\\s+$NAME(?:\\s+in\\s+$NAME)?"),
        rx("welche\\s+(?:adresse|anschrift)\\s+hat\\s+$NAME(?:\\s+in\\s+$NAME)?"))

    /** Words a place or a name never starts with: the owner's own things, deictic words, a question going on. */
    private val leadStops = setOf("mein", "meine", "meinem", "meinen", "meiner", "meines", "dein", "deine", "deinem", "deinen",
        "deiner", "unser", "unsere", "unserem", "unseren", "unserer", "ihr", "ihre", "ihrem", "sein", "seine", "seinem",
        "mir", "dir", "uns", "euch", "ihm", "ihnen", "dieser", "diese", "dieses", "diesem", "diesen", "jener", "jene",
        "ein", "eine", "einem", "einen", "einer", "kein", "keine", "welche", "welcher", "welches", "wer", "was", "wie",
        "wo", "warum", "es", "er", "sie", "ich", "du", "wir", "man", "hier", "dort", "da", "heute", "morgen", "gestern",
        "nächste", "nächster", "nächstes", "nächsten", "naechste", "naechster", "naechstes", "naechsten", "allgemein", "sonst",
        "der", "die", "das", "dem", "den", "des",
        // A preposition goes on with the sentence ("wo steht das im Gesetz"); no place this area looks up starts with one.
        "im", "in", "am", "an", "auf", "bei", "beim", "vom", "von", "zum", "zur", "zu", "über", "ueber", "unter", "für", "fuer",
        "mit", "nach", "aus", "vor", "hinter", "neben", "zwischen", "durch", "gegen", "ohne", "um", "so", "noch", "denn", "dann")

    /** Words that make a sentence one about the phone, its files or the conversation – never a place. */
    private val foreign = setOf("datei", "dateien", "dokument", "dokumente", "pdf", "ordner", "foto", "fotos", "bild", "bilder",
        "video", "app", "apps", "handy", "telefon", "smartphone", "tablet", "schlüssel", "schluessel", "brille", "geldbörse",
        "geldboerse", "ladekabel", "kabel", "fernbedienung", "einstellung", "einstellungen", "menü", "menue", "knopf",
        "taste", "fehler", "problem", "unterschied", "haken", "termin", "termine", "kalender", "nachricht", "nachrichten",
        "mail", "email", "e-mail", "kontakt", "passwort", "kennwort", "code", "wetter", "und", "oder", "aber", "nicht",
        "weil", "dass", "wenn", "ob", "aus", "los", "live", "genau", "eigentlich", "gerade", "derzeit", "jetzt", "mit",
        "ohne", "wegen", "für", "fuer", "umgebung", "nähe", "naehe", "gegend",
        // The home and its devices (the home area), rooms and doors – a camera there is never a public one.
        "fernseher", "tv", "radio", "lautsprecher", "licht", "lampe", "drucker", "router", "wlan", "wohnzimmer", "schlafzimmer",
        "kinderzimmer", "badezimmer", "küche", "kueche", "garage", "büro", "buero", "zimmer", "wohnung", "zuhause", "daheim",
        "haustür", "haustuer", "tür", "tuer", "eingang", "einfahrt", "terrasse", "balkon", "kühlschrank", "kuehlschrank",
        // The phone, the computer, media and services (phone, computer and media areas).
        "computer", "laptop", "pc", "rechner", "bildschirm", "maus", "tastatur", "kopfhörer", "kopfhoerer", "browser", "desktop",
        "terminal", "fenster", "cursor", "film", "serie", "lied", "song", "musik", "kanal", "sender", "playlist", "stream",
        "livestream", "netflix", "youtube", "spotify", "whatsapp", "telegram", "instagram", "facebook", "tiktok", "google",
        "gmail", "drive", "github", "gitlab", "chrome",
        // People close to the owner – a contact, not a place.
        "mama", "papa", "mutter", "vater", "oma", "opa", "sohn", "tochter", "bruder", "schwester", "frau", "mann", "chef",
        // Papers, files of a case and work on code (documents, case and coding areas).
        "akte", "akten", "akt", "bericht", "präsentation", "praesentation", "schriftsatz", "tabelle", "liste", "notiz", "notizen",
        "rechnung", "brief", "vertrag", "zettel", "ausweis", "reisepass", "führerschein", "fuehrerschein", "geld", "konto",
        "tasche", "jacke", "karte", "seite", "webseite", "link", "projekt", "repository", "repo", "branch", "zweig", "build",
        "test", "tests", "klasse", "funktion", "zeile",
        // The car and the way (car and navigation areas).
        "auto", "wagen", "fahrzeug", "motor", "tank", "batterie", "akku", "reifen", "stau", "unfall", "baustelle", "blitzer",
        "abfahrt", "ausfahrt", "ziel", "route",
        // The avatar and the news.
        "avatar", "kopf", "figur", "politik", "wirtschaft", "börse", "boerse", "sport", "liga",
        // Matters of a case, a law or a question – "wo liegt der Vorteil", "wie sieht es im Verfahren aus".
        "verfahren", "prozess", "klage", "urteil", "beschluss", "antrag", "bescheid", "frist", "gesetz", "gesetzbuch",
        "paragraph", "paragraf", "abschnitt", "kapitel", "absatz", "satz", "wort", "beweis", "quelle", "sache",
        "angelegenheit", "thema", "inhalt", "ergebnis", "stand", "status", "fortschritt", "plan", "aufgabe", "auftrag",
        "vorteil", "nachteil", "hilfe", "sinn", "grund", "ursache", "lösung", "loesung", "antwort", "frage", "information",
        "info", "schwerpunkt", "knackpunkt", "witz", "spaß", "spass", "schuld", "risiko", "chance", "zusammenhang",
        "widerspruch", "regel", "vorschrift", "ruhe", "zeit", "begraben", "rest", "schlüsselwort",
        // The phone's camera and its modes (the phone area): "öffne die Kamera im Porträtmodus".
        "kamera", "selfie", "zoom", "blitz", "hochformat", "querformat", "weitwinkel", "porträt", "portraet", "portrait",
        // The phone's own functions and what it keeps: "wo ist die Taschenlampe", "wo finde ich das Update".
        "update", "download", "mikrofon", "taschenlampe", "verlauf", "lautstärke", "lautstaerke", "bluetooth", "hotspot",
        "benachrichtigung", "benachrichtigungen", "klingelton", "wecker", "timer", "stoppuhr", "screenshot", "papierkorb",
        "ladegerät", "ladegeraet")

    /** Endings that make a word one of the home, the phone or the files ("Vorzimmer", "Nachtmodus", "Textdatei"). */
    private val foreignEndings = listOf("zimmer", "modus", "datei", "dateien", "ordner", "einstellung", "einstellungen")

    /**
     * A word of [foreign], also in a plural or dative form ("Terminen", "Akten", "Fotos") or with one of the
     * [foreignEndings]. Only for these words – a place such as "Baden" is never cut back to a word of [bareRefused].
     */
    private fun isForeign(word: String): Boolean = word in foreign ||
        listOf("en", "n", "s", "e", "es").any { ending -> word.length > ending.length + 2 && word.endsWith(ending) &&
            word.dropLast(ending.length) in foreign } ||
        foreignEndings.any { word.endsWith(it) }

    /**
     * Small words that join the parts of real names: "Bosnien und Herzegowina", "Rothenburg ob der Tauber". Inside a
     * name they stand between capitalised words; anywhere else they join clauses and the sentence is no question here.
     */
    private val joiners = setOf("und", "ob")
    /** Words that are names of their own when written with a capital: the river Oder, Weil am Rhein, Los Angeles. */
    private val capitalNames = setOf("oder", "weil", "los")

    /**
     * Words that are no place when they stand alone ("wie sieht es im Garten aus", "wo ist der Hof") but are part of
     * real names ("Englischer Garten", "Bad Ischl", "Weißes Haus") and count together with a named region.
     */
    private val bareRefused = setOf("garten", "hof", "haus", "keller", "bad", "gang", "flur", "welt", "stadt", "ort", "dorf",
        "land", "straße", "strasse", "gasse", "platz", "nachbarschaft", "arbeit", "firma", "schule", "kirche", "park", "bahnhof",
        // The phone's picture gallery and the sky ("wo ist die Galerie", "wo ist der Mond") – but "Neue Galerie", "Gasthof zur Sonne".
        "galerie", "sonne", "mond")

    private val articles = setOf("der", "die", "das", "dem", "den", "des")
    /** Places whose own name starts with a word that looks like a German article; it stays. */
    private val articleNames = setOf("den haag", "den helder", "den bosch", "des moines")

    private fun tokens(text: String): List<String> = text.lowercase(Locale.GERMAN).split(' ').filter { it.isNotEmpty() }

    /**
     * A place or name as the owner said it, without a leading German article ("das Legoland" → "Legoland",
     * "der Schweiz" → "Schweiz", but "Den Haag" stays); null when it is none. [bareAllowed]: an everyday word such as
     * "Bahnhof" counts, because the sentence also names where ("wo ist der Bahnhof in Linz").
     */
    private fun named(raw: String?, bareAllowed: Boolean = false): String? {
        var value = raw?.trim()?.takeIf { it.isNotEmpty() && it.length <= MAX_NAME } ?: return null
        var words = tokens(value)
        if (words.size >= 2 && words.first() in articles && words.joinToString(" ") !in articleNames) {
            value = value.substring(value.indexOf(' ') + 1).trim()
            words = words.drop(1)
        }
        val keepsArticle = words.joinToString(" ") in articleNames
        if (words.isEmpty() || (!keepsArticle && words.first() in leadStops)) return null
        val written = value.split(' ').filter { it.isNotEmpty() }
        if (written.size != words.size) return null
        for ((index, word) in words.withIndex()) {
            if (joinsName(index, word, written)) continue
            if (isForeign(word)) return null
        }
        if (!bareAllowed && words.size == 1 && words.first() in bareRefused) return null
        if (value.count { it.isLetter() } < 2) return null
        return value
    }

    /**
     * [word] (folded, at [index] of [written]) is part of a real name although it would end the question: a joiner
     * between two capitalised words, or a capitalised word that is a name of its own. Typed in lower case it is not –
     * the sentence then fails closed.
     */
    private fun joinsName(index: Int, word: String, written: List<String>): Boolean {
        val capital = { text: String -> text.firstOrNull()?.isUpperCase() == true }
        if (word in capitalNames && capital(written[index])) return true
        if (word !in joiners || index == 0 || index == written.lastIndex || !capital(written[0])) return false
        val next = written.drop(index + 1).firstOrNull { it.lowercase(Locale.GERMAN) !in articles }
        return next != null && capital(next)
    }

    private val sentenceBreak = Regex("""[?!]|\p{L}{4,}\.\s""")

    /** The sentence without quotes, greeting words and closing punctuation; null when it is no plain single sentence. */
    private fun plain(utterance: String): String? {
        if (utterance.length > MAX_LENGTH * 2) return null
        if (utterance.any { it.isISOControl() && it != '\n' && it != '\t' || Character.getType(it) == Character.FORMAT.toInt() }) return null
        var text = utterance.replace(quotes, "").replace(',', ' ').replace(spaces, " ").trim()
        text = text.replace(closing, "")
        // More than one sentence is a conversation, not an order ("St. Pölten" is none).
        if (sentenceBreak.containsMatchIn(text)) return null
        text = text.replace(courtesyLead, "").replace(courtesyTail, "").trim()
        return text.takeIf { it.isNotEmpty() && it.length <= MAX_LENGTH }
    }

    fun parse(utterance: String): WorldQuestion? {
        val text = plain(utterance) ?: return null
        if (countPeople.any { it.matches(text) }) return WorldQuestion.CountPeople
        if (streetOfShown.any { it.matches(text) }) return WorldQuestion.StreetOfShown
        nearestOfKind.firstNotNullOfOrNull { it.matchEntire(text) }?.let { match ->
            return ShopCategory.ofWord(match.groupValues[1])?.let { WorldQuestion.NearbyShops(it, null, nearestOnly = true) }
        }
        kindAround.firstNotNullOfOrNull { it.matchEntire(text) }?.let { match ->
            return ShopCategory.ofWord(match.groupValues[1])?.let { WorldQuestion.NearbyShops(it, null, nearestOnly = false) }
        }
        if (shopsAround.any { it.matches(text) }) return WorldQuestion.NearbyShops(null, null, nearestOnly = false)
        shopsInPlace.firstNotNullOfOrNull { it.matchEntire(text) }?.let { match ->
            return named(match.groupValues[1])?.let { WorldQuestion.NearbyShops(null, it, nearestOnly = false) }
        }
        cameraAt.firstNotNullOfOrNull { it.matchEntire(text) }?.let { match ->
            return named(match.groupValues[1])?.let { WorldQuestion.LiveView(it, explicitCamera = true) }
        }
        lookAt.firstNotNullOfOrNull { it.matchEntire(text) }?.let { match ->
            return named(match.groupValues[1])?.let { WorldQuestion.LiveView(it, explicitCamera = false) }
        }
        streetOf.firstNotNullOfOrNull { it.matchEntire(text) }?.let { match -> return located(match, wantsStreet = true) }
        whereIs.firstNotNullOfOrNull { it.matchEntire(text) }?.let { match -> return located(match, wantsStreet = false) }
        return null
    }

    /** Group 1: the place after a preposition. "In Linz", "Such in Graz", "Dann am Stephansplatz", "In der Nähe von Wels". */
    private val placeReplyAt = rx("(?:(?:dann|also|ok|okay|na\\s+dann)\\s+)?(?:(?:such|suche|schau|schaue)\\s+(?:bitte\\s+|mal\\s+)*)?" +
        "(?:in\\s+der\\s+(?:nähe|naehe)\\s+(?:von|vom)|rund\\s+um|an\\s+der|auf\\s+der|in|im|am|bei|beim|um|nahe)\\s+$NAME")
    /** Group 1: the bare place. "Linz", "St. Pölten", "Frankfurt am Main". */
    private val placeReplyBare = rx("(?:(?:dann|also|ok|okay|na\\s+dann)\\s+)?$NAME")
    /** Orders and greetings an answer may start with; such an answer is a new turn, not a place. */
    private val orderWords = setOf("ruf", "rufe", "schreib", "schreibe", "spiel", "spiele", "zeig", "zeige", "öffne", "oeffne",
        "mach", "mache", "schalt", "schalte", "navigiere", "fahr", "fahre", "lies", "sag", "sage", "erzähl", "erzaehl",
        "erstelle", "schick", "schicke", "sende", "stopp", "stop", "hör", "hoer", "halt", "warte", "nimm", "gib", "bring",
        "merk", "merke", "lösch", "loesch", "speichere", "starte", "beende", "programmiere", "erkläre", "erklaere",
        "übersetze", "uebersetze", "fass", "wähl", "waehl", "sprich", "dreh", "stell", "setze", "leg", "lade", "zähl",
        "zähle", "zaehle", "markiere", "finde", "hilf", "nenn", "nenne", "danke", "hallo", "hi", "servus", "guten", "vergiss",
        "lass", "abbrechen", "egal", "nein", "ja", "doch")

    /**
     * The place in the owner's answer to "wo soll ich suchen?" – the same strict reading as in a question, so an
     * answer that is a new order or a question ("Wie spät ist es", "Ruf Anna an") is none and keeps its own route.
     * Without a preposition the answer is at most four words, begins and ends with a capital and is no order.
     */
    fun placeAnswer(utterance: String): String? {
        val text = plain(utterance) ?: return null
        if (text.split(' ').size > 8) return null
        placeReplyAt.matchEntire(text)?.let { return named(it.groupValues[1]) }
        val bare = placeReplyBare.matchEntire(text)?.groupValues?.get(1) ?: return null
        val written = bare.split(' ').filter { it.isNotEmpty() }
        if (written.size > 4 || written.any { it.lowercase(Locale.GERMAN) in orderWords }) return null
        if (written.first().firstOrNull()?.isUpperCase() != true || written.last().firstOrNull()?.isUpperCase() != true) return null
        return named(bare)
    }

    private fun located(match: MatchResult, wantsStreet: Boolean): WorldQuestion? {
        val regionRaw = match.groupValues.getOrNull(2).orEmpty()
        val name = named(match.groupValues[1], bareAllowed = regionRaw.isNotEmpty()) ?: return null
        val region = if (regionRaw.isEmpty()) null else named(regionRaw) ?: return null
        return WorldQuestion.WhereIs(name, region, wantsStreet)
    }
}
