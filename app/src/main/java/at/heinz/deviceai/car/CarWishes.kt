package at.heinz.deviceai.car

import java.util.Locale

/** The one value the owner asked about („Wie warm ist der Motor?“); the read still covers all live values. */
internal enum class CarLiveFocus(val label: String, val pids: List<LivePid>) {
    COOLANT("Kühlmitteltemperatur", listOf(LivePid.COOLANT_TEMPERATURE)),
    OIL("Motoröltemperatur", listOf(LivePid.OIL_TEMPERATURE)),
    ENGINE_SPEED("Drehzahl", listOf(LivePid.ENGINE_SPEED)),
    /** The control unit's supply (01 42); the plug's own measurement at the socket comes with every read. */
    VOLTAGE("Bordspannung", listOf(LivePid.MODULE_VOLTAGE)),
    FUEL("Tankfüllstand", listOf(LivePid.FUEL_LEVEL)),
}

/** What the owner wants from the car. Every wish but [ClearFaults] is a read; [ClearFaults] is answered, never done. */
internal sealed interface CarWish {
    /** „Wie ist der Zustand vom Auto?“, „Lies das Auto aus“: lamp, trouble codes and live values. */
    data object Report : CarWish

    /** „Lies die Fehler vom Auto aus“, „Was steht im Fehlerspeicher?“: lamp and the three trouble-code lists. */
    data object Faults : CarWish

    /** „Zeig die Livewerte“, „Wie warm ist der Motor?“ ([focus]). */
    data class Live(val focus: CarLiveFocus?) : CarWish

    /** „Welche Fahrgestellnummer hat das Auto?“. [full]: he asked for the whole number („die ganze Fahrgestellnummer“). */
    data class Vin(val full: Boolean) : CarWish

    /** „Verbinde dich mit dem Auto“: plug, connection and the lamp; the connection is closed again afterwards. */
    data object Connect : CarWish

    /**
     * „Lösch die Fehler im Auto“. Clearing (service 04) is NOT built – the owner has not decided whether it should
     * exist (docs/handoff/raum/gebiete/auto.md, open decision 4). The lane says so in one sentence and sends nothing.
     */
    data object ClearFaults : CarWish
}

/**
 * The pure, side-effect free recogniser of the car lane (lane CAR of understanding/OwnerIntentOrder).
 *
 * Fail closed. A sentence is taken only when all of this holds:
 *  - it is about this car: it names the car („Auto“, „Wagen“, „Fahrzeug“, „Kfz“, „Pkw“) or a word only the car has
 *    here (OBD, Fehlerspeicher, Fehlercode, Motorkontrollleuchte, Fahrgestellnummer, Steuergerät, Motor, Livewerte,
 *    Kühlmittel, Drehzahl, Bordspannung, Tankfüllstand);
 *  - it is a request or a question of this area – an order („Lies …“, „Zeig …“, „Verbinde …“), a question
 *    („Hat das Auto Fehler?“, „Wie ist der Zustand vom Auto?“) or a bare request („Auto auslesen“, „Livewerte“);
 *    a statement („Das Auto hat Fehler gemacht“) is not;
 *  - without the car named, every other word belongs to a small closed vocabulary, so „Zeig die Livewerte der
 *    Wärmepumpe“ or „Wie hoch ist die Drehzahl beim Flugzeug?“ stay with the model;
 *  - it is no question of knowledge („Wie funktioniert ein Auto?“, „Was bedeutet P0401?“, „Wo ist das Auto?“, „Ist
 *    83 Grad normal?“, „Wie liest man die Fehler aus?“), carries no other order (send, call, navigate, drive, play,
 *    search, buy, repair …) and names no other device or subject (Handy, Fernseher, Wetter, Verkehr, Musik, Dokument,
 *    Android Auto, Autoradio, Akku, Reifen …) – those belong to the neighbouring lanes, to the model, or are not
 *    readable over OBD.
 */
internal object CarWishes {
    const val MAX_CHARS = 140

    private const val CAR = "(?:auto|autos|wagen|fahrzeug|fahrzeugs|kfz|pkw)"
    private val CAR_WORD = Regex("\\b$CAR\\b")
    private const val LAMP = "(?:motorkontrol+ ?(?:leuchte|lampe)|motor ?(?:leuchte|lampe)|kontrol+ ?leuchte|mil)"
    private val LAMP_WORD = Regex("\\b$LAMP\\b")
    private val OBD_WORD = Regex("\\b(?:obd|obd2|obd ii|obdii|elm327|elm 327)\\b")
    /** Words only the car has in this app. Live terms are not among them: „Livewerte“ alone says nothing about what. */
    private val DOMAIN = Regex("\\b(?:obd|obd2|obd ii|obdii|elm327|elm 327|fehlerspeicher|fehlerspeichers|fehlercode|" +
        "fehlercodes|$LAMP|fahrgestellnummer|fahrgestell nummer|fahrzeugidentifikationsnummer|motorsteuergeraet|" +
        "steuergeraet|steuergeraete|motor|motors)\\b")

    /** Other devices and subjects, and what OBD does not report: a sentence that names one is not this lane's. */
    private val FOREIGN = Regex("\\b(?:android auto|carplay|autoradio|radio|handy|handys|telefon|smartphone|tablet|" +
        "fernseher|fernsehen|tv|computer|pc|laptop|rechner|drucker|router|wlan|wifi|heizung|waschmaschine|" +
        "geschirrspueler|kuehlschrank|staubsauger|rasenmaeher|waermepumpe|flugzeug|motorrad|boot|schiff|zug|traktor|" +
        "aktie|aktien|boerse|wetter|verkehr|stau|route|navi|navigation|karte|strasse|strassen|musik|lied|song|spotify|" +
        "youtube|netflix|video|film|dokument|pdf|akte|datei|mail|email|whatsapp|sms|nachricht|nachrichten|kalender|" +
        "termin|termine|wecker|timer|figur|avatar|kamera|code|programm|app|apk|build|gradle|compiler|kotlin|python|" +
        "java|server|website|webseite|internet|akku|akkus|akkustand|ladestand|reichweite|reifen|reifendruck|bremse|" +
        "bremsen|bremsbelaege|oelstand|oelwechsel|service|inspektion|wartung|pickerl|tuev|begutachtung|licht|lichter|" +
        "tuer|tueren|kofferraum|klima|klimaanlage|standort|parkplatz|geparkt)\\b")

    /**
     * Knowledge, advice or rules – not a read of this car. How-to questions too: „Kann man die Fehler auslesen?“,
     * „Wie lese ich die Fehler aus?“, „Wie oft soll ich …?“ ask for knowledge, „Kannst du …?“ asks Continuum to read.
     */
    private val KNOWLEDGE = Regex("^(?:was (?:ist|sind) (?:ein|eine|einen)\\b|was sind\\b|was (?:bedeutet|bedeuten|heisst|" +
        "macht man|tut man)\\b|wie funktionier|erklaer|warum\\b|wieso\\b|weshalb\\b|wo\\b|wann\\b|woher\\b|wohin\\b|" +
        "soll ich\\b|sollte ich\\b|welches auto\\b|welchen wagen\\b|wie \\w+ ich\\b)|\\b(?:bedeutet|bedeutung|erklaer\\w*|" +
        "funktioniert|funktionieren|kostet|kosten|teuer|kaufen|kauf|verkaufen|normal|normale|normaler|normalerweise|" +
        "sollte|ideal|optimal|empfohlen\\w*|darf|duerfen|muss|muessen|gefaehrlich|schlimm|man|wie oft)\\b")

    /** Any other order in the sentence: it belongs to another lane, or is something this lane cannot do. */
    private val OTHER_ORDER = Regex("\\b(?:schreib\\w*|schick\\w*|send\\w*|teil|teile|teilen|mail\\w*|ruf|rufe|rufen|" +
        "anruf\\w*|erinner\\w*|notier\\w*|merk|merke|merken|speicher|speichere|speichern|such|suche|suchen|google\\w*|" +
        "navigier\\w*|fahr|fahre|fahren|faehrt|spiel|spiele|spielen|bestell\\w*|buche|buchen|drucke|drucken|oeffne|" +
        "oeffnen|uebersetz\\w*|reparier\\w*|behebe\\w*|beheben|koppel\\w*|kopple\\w*|starte|starten|parke|parken)\\b")

    private const val LEAD = "^(?:(?:bitte|ok|okay|hey|so|jetzt|dann|und|nochmal|noch mal|einmal|mal) )*"
    /** An order or a question of this area, by its first word. */
    private val ASK_START = Regex(LEAD + "(?:wie|was|welche|welcher|welches|welchen|wieviel|hat|haben|hast|gibt|gibts|" +
        "sind|ist|steht|stehen|leuchtet|brennt|kannst|koenntest|kann|zeig\\w*|lies|les|lese|lesen|mach\\w*|pruef\\w*|" +
        "ueberpruef\\w*|check\\w*|gib|sag|sage|nenn\\w*|hol\\w*|schau\\w*|frag\\w*|verbind\\w*|stell\\w*|loesch\\w*|" +
        "setz\\w*|quittier\\w*|reset\\w*|ich (?:will|moechte|brauche|haette gern))\\b")
    /** A bare request without a verb in front: „Auto auslesen“, „Livewerte bitte“, „Den Fehlerspeicher auslesen“. */
    private val BARE = Regex(LEAD + "(?:(?:das|den|die|mein|meinen|unser|unseren) )?(?:$CAR|fehlerspeicher|fehlercodes|" +
        "fehler|obd|obd2|livewerte|livedaten|live werte|fahrgestellnummer|motorkontrollleuchte)(?: (?:vom|des|im) $CAR)?" +
        "(?: (?:komplett|kurz|einmal|bitte))?(?: (?:auslesen|abfragen|pruefen|ueberpruefen|checken|durchchecken|" +
        "diagnostizieren|diagnose|anzeigen|zeigen|status|zustand|befund))?(?: bitte)?$")

    private val CLEAR = Regex("\\b(?:loesch\\w*|zuruecksetz\\w*|reset\\w*|quittier\\w*)\\b|\\bsetz\\w* .*\\bzurueck\\b|" +
        "\\bmach\\w* .*\\b$LAMP\\b.* aus\\b")
    private val FAULT_TERM = Regex("\\b(?:fehler|fehlern|fehlercode|fehlercodes|fehlerspeicher|fehlerspeichers|fehlermeldung|" +
        "fehlermeldungen|stoerung|stoerungen|$LAMP)\\b")
    private val VIN_TERM = Regex("\\b(?:fahrgestellnummer|fahrgestell nummer|fahrzeugidentifikationsnummer)\\b")
    private val VIN_SHORT = Regex("\\b(?:fin|vin)\\b")
    private val FULL = Regex("\\b(?:ganze|ganzen|vollstaendige|vollstaendigen|komplette|kompletten|ungekuerzte|ungekuerzten|" +
        "volle|vollen)\\b")
    /** The state of the car as a whole. */
    private val REPORT_TOPIC = Regex("\\b(?:zustand|status|diagnose|befund|diagnostizier\\w*)\\b|\\balles (?:in ordnung|ok|" +
        "okay|gut)\\b|\\bin ordnung\\b|^wie geht es\\b")
    /** Reading the car without naming what: „Lies das Auto aus“, „Prüf das Auto“, „Auto auslesen“. */
    private val REPORT_ACTION = Regex("\\b(?:auslesen|ausles|durchcheck\\w*|durchpruef\\w*)\\b|^(?:check\\w*|pruef\\w*|" +
        "ueberpruef\\w*)\\b|\\b(?:lies|les|lese)\\b.*\\baus$")
    private val LIVE_TERM = Regex("\\b(?:livewerte|livewert|live werte|live wert|livedaten|live daten|echtzeitwerte|" +
        "echtzeitdaten)\\b")
    private val LIVE_GENERIC = Regex("\\b(?:messwerte|sensorwerte|sensordaten|motordaten)\\b")
    private val FOCUS: List<Pair<Regex, CarLiveFocus>> = listOf(
        Regex("\\b(?:kuehlmittel\\w*|kuehlwasser\\w*|motortemperatur)\\b|\\bwie (?:warm|heiss|kalt) ist (?:der|mein|unser) " +
            "motor\\b|\\btemperatur (?:des|vom) motors?\\b") to CarLiveFocus.COOLANT,
        Regex("\\b(?:oeltemperatur|motoroeltemperatur)\\b|\\btemperatur (?:des|vom) (?:motor)?oels?\\b") to CarLiveFocus.OIL,
        Regex("\\bdrehzahl\\b") to CarLiveFocus.ENGINE_SPEED,
        Regex("\\b(?:bordspannung|bordnetzspannung|autobatterie|starterbatterie|batteriespannung)\\b") to CarLiveFocus.VOLTAGE,
        Regex("\\b(?:tankfuellstand|tankinhalt|tankanzeige)\\b|\\bwie (?:voll|leer) ist (?:der|mein|unser) tank\\b|" +
            "\\bwie viel (?:sprit|diesel|benzin|kraftstoff) (?:ist|hab|habe|hat)\\b") to CarLiveFocus.FUEL)
    /**
     * A focus word that is not the car's alone needs the car named: „Wie ist die Batteriespannung im Auto?“, „Wie voll
     * ist der Tank vom Auto?“ – a battery or a tank can also be one of the house.
     */
    private val FOCUS_NEEDS_CAR = Regex("\\b(?:batteriespannung|tank)\\b")
    private val CONNECT = Regex("^(?:(?:bitte|jetzt|dann|und) )*(?:verbind\\w*|connect\\w*)\\b|\\b(?:kannst|koenntest|kann|" +
        "ich (?:will|moechte))\\b.*\\bverbinden\\b|\\bstell\\w* (?:eine |die )?verbindung\\b.*\\bher\\b")

    /**
     * Area words that are taken out before the closed vocabulary is checked. The longer phrases first: „wie warm ist
     * der Motor“ goes as a whole before „Motor“ alone would leave „warm“ behind.
     */
    private val AREA_PHRASES: List<Regex> = FOCUS.map { it.first } +
        listOf(LIVE_TERM, LIVE_GENERIC, VIN_TERM, VIN_SHORT, LAMP_WORD, OBD_WORD, DOMAIN)

    /** Every other word a sentence may have when it does not name the car. Closed on purpose. */
    private val VOCABULARY: Set<String> = ("bitte mal kurz jetzt gerade momentan aktuell aktuelle aktuellen aktueller aktuelles " +
        "noch nochmal einmal denn eigentlich so ok okay hey dann und oder ich du wir mir uns mich dich sich es die der das " +
        "den dem des ein eine einen einem einer alle allen alles was welche welcher welches welchen wie wieviel viele viel " +
        "hoch ist sind hat haben habe hab gibt gibts steht stehen liegt liegen betraegt lautet im in an aus auf am mit zu zum " +
        "von vom bei beim fuer ueber drin da gespeichert gemeldet vorhanden irgendwelche irgendein irgendeinen kannst " +
        "koenntest kann will moechte brauche haette gern gerne mein meine meinen meinem meiner unser unsere unseren " +
        "unserem schon neue neuen ganze ganzen vollstaendige vollstaendigen komplette kompletten ungekuerzte volle vollen " +
        "nummer zeig zeige zeigen anzeigen gib sag sage sagen nenn nenne nennen hol hole holen lies les lese lesen auslesen " +
        "ausles abfragen frag frage pruef pruefe pruefen ueberpruef ueberpruefe ueberpruefen check checke checken " +
        "durchchecken durch schau schaue schauen nach nachschauen leuchtet brennt loesch loesche loeschen setz setze setzen " +
        "zurueck zuruecksetzen mach mache machen verbind verbinde verbinden stell stelle her herstellen quittier quittiere " +
        "quittieren reset resette resetten fehler fehlern fehlermeldung fehlermeldungen stoerung stoerungen codes stecker " +
        "adapter verbindung werte wert daten diagnose zustand status befund leuchte lampe").split(' ').toSet()

    /**
     * The wish of [text], or null when the sentence is not this lane's. [text] is the owner's whole sentence with a
     * leading address („Continuum, …“) already taken off.
     */
    fun parse(text: String): CarWish? {
        if (text.isBlank() || text.length > MAX_CHARS) return null
        val t = normalize(text)
        if (t.isEmpty() || FOREIGN.containsMatchIn(t) || KNOWLEDGE.containsMatchIn(t) || OTHER_ORDER.containsMatchIn(t)) return null
        val car = CAR_WORD.containsMatchIn(t)
        val domain = DOMAIN.containsMatchIn(t)
        val focus = FOCUS.firstOrNull { (form, _) -> form.containsMatchIn(t) }?.second
            ?.takeUnless { !car && FOCUS_NEEDS_CAR.containsMatchIn(t) }
        val liveTerm = LIVE_TERM.containsMatchIn(t)
        if (!car && !domain && focus == null && !liveTerm) return null
        if (!ASK_START.containsMatchIn(t) && !BARE.matches(t)) return null
        if (!car && residue(t).any { it !in VOCABULARY }) return null
        val context = car || domain

        if (CLEAR.containsMatchIn(t)) return if (context && FAULT_TERM.containsMatchIn(t)) CarWish.ClearFaults else null
        if (VIN_TERM.containsMatchIn(t) || (car && VIN_SHORT.containsMatchIn(t))) return CarWish.Vin(FULL.containsMatchIn(t))
        val faults = context && FAULT_TERM.containsMatchIn(t)
        val live = focus != null || liveTerm || (context && LIVE_GENERIC.containsMatchIn(t))
        val topic = context && REPORT_TOPIC.containsMatchIn(t)
        return when {
            faults && (live || topic) -> CarWish.Report
            faults -> CarWish.Faults
            live -> CarWish.Live(focus)
            topic || (context && REPORT_ACTION.containsMatchIn(t)) -> CarWish.Report
            (car || OBD_WORD.containsMatchIn(t)) && CONNECT.containsMatchIn(t) -> CarWish.Connect
            else -> null
        }
    }

    /** The words of [t] that are not area words. */
    private fun residue(t: String): List<String> {
        var rest = t
        for (phrase in AREA_PHRASES) rest = phrase.replace(rest, " ")
        return rest.split(' ').filter { it.isNotEmpty() }
    }

    /** Lower case, umlauts and ß spelled out, every mark a space: „Motorkontroll-Leuchte!“ → "motorkontroll leuchte". */
    fun normalize(text: String): String {
        val lower = text.lowercase(Locale.GERMAN).replace("ä", "ae").replace("ö", "oe").replace("ü", "ue").replace("ß", "ss")
        val out = StringBuilder(lower.length)
        for (char in lower) out.append(if (char in 'a'..'z' || char in '0'..'9') char else ' ')
        return out.toString().replace(Regex("\\s+"), " ").trim()
    }
}
