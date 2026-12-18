package at.heinz.deviceai.documents.studio

import at.heinz.deviceai.cognitive.OwnerAppLookupIntent
import at.heinz.deviceai.cognitive.OwnerExportCommand
import at.heinz.deviceai.cognitive.OwnerVerbLexicon
import at.heinz.deviceai.voice.dialog.SpokenControl
import java.util.Locale

/** The chart word the owner used; [ANY] stands for „Diagramm“, „Grafik“, „Schaubild“. */
internal enum class StudioChartAsk(val word: String) {
    ANY("Diagramm"), COLUMN("Säulendiagramm"), BAR("Balkendiagramm"), LINE("Liniendiagramm"), PIE("Kreisdiagramm")
}

/** One named number („Jänner 3“). [label] is empty when the owner named only numbers („3, 5, 4“). */
internal data class StudioEntry(val label: String, val value: Double)

/** Numbers as the owner said them: the entries in his order and the one unit they share, if he named one. */
internal data class StudioData(val entries: List<StudioEntry>, val unit: String?)

/** How long a written document should be; „kurz“ and „ausführlich“ in the owner's order. */
internal enum class StudioLength(val words: Int) { SHORT(180), NORMAL(320), LONG(450) }

/** What the owner asked the document studio for. Everything here is his own words – nothing is added. */
internal sealed interface StudioWish {
    val template: StudioTemplate
    /** A title the owner gave („mit dem Titel …“, „über …“), cleaned; null when he gave none. */
    val title: String?

    /**
     * A chart ([chart]) and/or a table ([table]) of numbers the owner named. [data] null: he named none – the lane
     * asks for them and never invents any. [show]: „Zeig mir …“ – the stage shows it, the PDF follows on his yes.
     */
    data class Figures(val chart: StudioChartAsk?, val table: Boolean, val data: StudioData?, override val title: String?,
                       override val template: StudioTemplate = StudioTemplate.REPORT, val show: Boolean = false,
                       val print: Boolean = false,
                       /** He named numbers after a colon or „mit den Werten“, but they cannot be read as said. */
                       val unreadable: Boolean = false) : StudioWish

    /**
     * The last result of the chat as a designed document („Mach daraus ein schönes PDF“, „Druck das aus“). [chart] /
     * [table]: its numbers as figures. [pointed] false: „Mach mir eine Präsentation“ without „daraus“ and without a
     * topic – the last result when there is one, otherwise the lane asks what it should be about.
     */
    data class FromLast(override val template: StudioTemplate, override val title: String?, val chart: StudioChartAsk? = null,
                        val table: Boolean = false, val show: Boolean = false, val print: Boolean = false,
                        val pointed: Boolean = true) : StudioWish

    /** A document the language model writes about [topic] („Mach mir einen Bericht über …“). */
    data class Written(override val template: StudioTemplate, val topic: String, override val title: String?,
                       val length: StudioLength = StudioLength.NORMAL) : StudioWish
}

/**
 * The recogniser of the document studio (Spur DOCUMENT): pure, without side effects, and fail closed. It takes only
 * an order to make a designed document, a chart or a table:
 * - „Mach ein Balkendiagramm: Jänner 3, Februar 5, März 4“, „Zeichne eine Kurve: 3, 5, 4, 6“, „Mach eine Tabelle …“
 * - „Mach daraus ein schönes PDF“, „Mach aus der letzten Antwort eine Präsentation“, „Druck das aus“
 * - „Mach mir einen Bericht über die Geschichte der Eisenbahn“, „Erstelle eine Präsentation zum Thema Photosynthese“
 *
 * Not its sentences: the plain file orders of the work tools („Speichere das als PDF“, „Mach mir daraus ein PDF“,
 * „Erstelle bitte eine pdf“ – [OwnerExportCommand] is asked first and wins), reading or opening a document, a
 * written submission („Schriftsatz“, the casefile area and an open owner decision), questions that are not orders
 * („Was ist ein Balkendiagramm?“), negations, and a report on something only another area or the owner knows – his
 * car, mails, calendar, the news of the day, a file, „mein …“. Those keep their route.
 */
internal object StudioWishes {
    const val MAX_UTTERANCE = 800
    const val MAX_TOPIC = 160
    const val MAX_TITLE = 120

    private enum class Verb { MAKE, WRITE, DRAW, DESIGN, PRINT, SHOW }

    private val IMPERATIVES: Map<String, Verb> = mapOf(
        "mach" to Verb.MAKE, "mache" to Verb.MAKE, "erstell" to Verb.MAKE, "erstelle" to Verb.MAKE,
        "erzeug" to Verb.MAKE, "erzeuge" to Verb.MAKE, "bau" to Verb.MAKE, "baue" to Verb.MAKE,
        "generier" to Verb.MAKE, "generiere" to Verb.MAKE,
        "schreib" to Verb.WRITE, "schreibe" to Verb.WRITE, "verfass" to Verb.WRITE, "verfasse" to Verb.WRITE,
        "zeichne" to Verb.DRAW, "zeichen" to Verb.DRAW, "zeichn" to Verb.DRAW, "mal" to Verb.DRAW, "male" to Verb.DRAW,
        "gestalte" to Verb.DESIGN, "gestalt" to Verb.DESIGN,
        "druck" to Verb.PRINT, "drucke" to Verb.PRINT,
        "zeig" to Verb.SHOW, "zeige" to Verb.SHOW)

    /** „Machst du mir …?“ – the second person of a question that is an order. */
    private val SECOND_PERSON: Map<String, Verb> = mapOf(
        "machst" to Verb.MAKE, "erstellst" to Verb.MAKE, "erzeugst" to Verb.MAKE, "baust" to Verb.MAKE,
        "schreibst" to Verb.WRITE, "zeichnest" to Verb.DRAW, "malst" to Verb.DRAW, "gestaltest" to Verb.DESIGN,
        "druckst" to Verb.PRINT, "zeigst" to Verb.SHOW)

    private val INFINITIVES: Map<String, Verb> = mapOf(
        "machen" to Verb.MAKE, "erstellen" to Verb.MAKE, "erzeugen" to Verb.MAKE, "bauen" to Verb.MAKE,
        "generieren" to Verb.MAKE, "anfertigen" to Verb.MAKE, "haben" to Verb.MAKE,
        "schreiben" to Verb.WRITE, "verfassen" to Verb.WRITE,
        "zeichnen" to Verb.DRAW, "malen" to Verb.DRAW,
        "gestalten" to Verb.DESIGN,
        "drucken" to Verb.PRINT, "ausdrucken" to Verb.PRINT,
        "zeigen" to Verb.SHOW)

    private val DOCUMENT_NOUNS: Map<String, StudioTemplate> = mapOf(
        "pdf" to StudioTemplate.REPORT, "pdf-datei" to StudioTemplate.REPORT, "pdfdatei" to StudioTemplate.REPORT,
        "pdf-dokument" to StudioTemplate.REPORT, "pdf-bericht" to StudioTemplate.REPORT,
        "dokument" to StudioTemplate.REPORT, "bericht" to StudioTemplate.REPORT, "kurzbericht" to StudioTemplate.REPORT,
        "report" to StudioTemplate.REPORT, "handout" to StudioTemplate.REPORT, "ausarbeitung" to StudioTemplate.REPORT,
        "präsentation" to StudioTemplate.PRESENTATION, "praesentation" to StudioTemplate.PRESENTATION,
        "präsi" to StudioTemplate.PRESENTATION, "praesi" to StudioTemplate.PRESENTATION,
        "folien" to StudioTemplate.PRESENTATION, "foliensatz" to StudioTemplate.PRESENTATION,
        "pdf-präsentation" to StudioTemplate.PRESENTATION,
        "projektmappe" to StudioTemplate.PROJECT_FOLDER)

    /** Nouns that name a PDF file: without an adjective („ein schönes PDF“) they are the work tools' plain export. */
    private val FILE_NOUNS = setOf("pdf", "pdf-datei", "pdfdatei", "pdf-dokument")

    private val CHART_NOUNS: Map<String, StudioChartAsk> = mapOf(
        "diagramm" to StudioChartAsk.ANY, "schaubild" to StudioChartAsk.ANY, "grafik" to StudioChartAsk.ANY,
        "graphik" to StudioChartAsk.ANY, "chart" to StudioChartAsk.ANY,
        "säulendiagramm" to StudioChartAsk.COLUMN, "saeulendiagramm" to StudioChartAsk.COLUMN,
        "säulengrafik" to StudioChartAsk.COLUMN,
        "balkendiagramm" to StudioChartAsk.BAR, "balkengrafik" to StudioChartAsk.BAR,
        "liniendiagramm" to StudioChartAsk.LINE, "kurvendiagramm" to StudioChartAsk.LINE,
        "verlaufsdiagramm" to StudioChartAsk.LINE, "kurve" to StudioChartAsk.LINE,
        "kreisdiagramm" to StudioChartAsk.PIE, "tortendiagramm" to StudioChartAsk.PIE,
        "kuchendiagramm" to StudioChartAsk.PIE, "anteilsdiagramm" to StudioChartAsk.PIE)

    private val TABLE_NOUNS = setOf("tabelle", "übersichtstabelle", "uebersichtstabelle", "wertetabelle")

    private const val ARTICLE = "(?:ein|eine|einen|einem|einer)"
    private const val ADJECTIVE = "(?:schön|schoen|hübsch|huebsch|ordentlich|sauber|professionell|elegant|ansprechend|" +
        "gestaltet|richtig|gut|toll|schick|übersichtlich|uebersichtlich|druckfertig|kurz|ausführlich|ausfuehrlich|" +
        "knapp|modern|seriös|serioes|edel)(?:e|es|en|er|em)?"
    private const val WORD = "[\\p{L}][\\p{L}\\p{N}-]*"
    private const val END = "(?![\\p{L}\\p{N}])"

    /** „ein schönes PDF“, „eine kurze Präsentation“, „einen Bericht“: article, adjectives, noun, the rest. */
    private val NOUN_PHRASE = Regex("(?iu)^(?:noch\\s+)?(?:$ARTICLE\\s+)?((?:$ADJECTIVE\\s+){0,3})($WORD)(.*)$",
        RegexOption.DOT_MATCHES_ALL)
    /** „… und eine Tabelle“ after the first noun. */
    private val SECOND_NOUN = Regex("(?iu)^\\s+(?:und|sowie|plus)\\s+(?:$ARTICLE\\s+)?($WORD)(.*)$", RegexOption.DOT_MATCHES_ALL)

    /** Words that point at the last result and may stand before the target („daraus ein PDF“). */
    private val POINTER_BEFORE = Regex("(?iu)^(?:noch\\s+)?(daraus|davon|hieraus|hiervon|damit|" +
        "aus\\s+(?:der|deiner|dieser)\\s+(?:letzten\\s+)?antwort|aus\\s+dem\\s+(?:letzten\\s+)?(?:ergebnis|text)|" +
        "aus\\s+dem|aus\\s+diesem|aus\\s+dieser)$END\\s*(.*)$", RegexOption.DOT_MATCHES_ALL)
    /** Words that point at the last result as the object („das als Präsentation“, „die letzte Antwort“); longest first. */
    private val POINTER_OBJECT = Regex("(?iu)^(?:noch\\s+)?(das\\s+(?:letzte\\s+)?ergebnis|(?:die|deine)\\s+(?:letzte\\s+)?antwort|" +
        "das\\s+ganze|das|dieses|dies|alles)$END\\s*(.*)$", RegexOption.DOT_MATCHES_ALL)
    /** The pointer after the target: „Mach eine Präsentation daraus“. */
    private val POINTER_AFTER = Regex("(?iu)^\\s*(daraus|davon|hieraus|hiervon|aus\\s+(?:der|deiner|dieser)\\s+" +
        "(?:letzten\\s+)?antwort|aus\\s+dem\\s+(?:letzten\\s+)?(?:ergebnis|text))$END(.*)$", RegexOption.DOT_MATCHES_ALL)
    /** „Zeig mir die Zahlen als Diagramm: …“, „Mach aus diesen Werten eine Tabelle: …“. */
    private val NUMBERS_AS = Regex("(?iu)^(?:(?:die|diese|meine|folgende|folgenden)\\s+)?(?:zahlen|werte|daten)\\s+als\\s+(.*)$",
        RegexOption.DOT_MATCHES_ALL)
    private val FROM_NUMBERS = Regex("(?iu)^aus\\s+(?:den|diesen|folgenden|meinen)\\s+(?:zahlen|werten|daten)\\s+(.*)$",
        RegexOption.DOT_MATCHES_ALL)

    private val TOPIC_INTRO = Regex("(?iu)^(?:über\\s+das\\s+thema|ueber\\s+das\\s+thema|zum\\s+thema|zu\\s+dem\\s+thema|" +
        "mit\\s+dem\\s+thema|über|ueber|zum|zur|zu|betreffend|bezüglich|bezueglich|rund\\s+um)$END\\s*(.*)$",
        RegexOption.DOT_MATCHES_ALL)
    /** What may introduce the title before the numbers of a chart. */
    private val FIGURE_INTRO = Regex("(?iu)^(?:über|ueber|zum\\s+thema|zu\\s+den|zu\\s+dem|zu\\s+der|zum|zur|zu|" +
        "von\\s+den|von\\s+der|von\\s+dem|vom|von|für\\s+die|für\\s+den|für\\s+das|für|der|des|namens)$END\\s*(.*)$",
        RegexOption.DOT_MATCHES_ALL)

    /** „…, mit dem Titel Umsatz 2026“ at the end of an order. */
    private val TITLE_CLAUSE = Regex("(?iu)[,;]?\\s*(?:mit\\s+dem\\s+titel|mit\\s+der\\s+überschrift|mit\\s+der\\s+ueberschrift|" +
        "unter\\s+dem\\s+titel|und\\s+nenn(?:e)?\\s+(?:es|sie|ihn|das))\\s*:?\\s+(.+)$")
    private val TEMPLATE_TAIL = Regex("(?iu)[,;]?\\s*(?:als|für\\s+eine|fuer\\s+eine|auf\\s+einer|auf\\s+eine|in\\s+einer|in\\s+eine)\\s+" +
        "(?:$ARTICLE\\s+)?(?:$ADJECTIVE\\s+)?(präsentation|praesentation|präsi|praesi|folie|folien|foliensatz|projektmappe|" +
        "bericht|pdf|pdf-datei|pdf-dokument|dokument)$END")
    private val FORMAT_TAIL = Regex("(?iu)[,;]?\\s*(?:im\\s+pdf-format|als\\s+pdf-datei|als\\s+pdf|als\\s+pdf-dokument|in\\s+pdf)\\s*$")
    /** Where the numbers start when there is no colon: „… mit den Werten Jänner 3, …“. */
    private val DATA_INTRO = Regex("(?iu)(?:^|\\s)(?:mit\\s+(?:den\\s+)?(?:folgenden\\s+)?(?:werten|zahlen|daten)|" +
        "mit(?!\\s+(?:dem\\s+titel|der\\s+überschrift|der\\s+ueberschrift))|aus)\\s*:?\\s+")
    private val DATA_INTRO_NAMED = Regex("(?iu)^\\s*mit\\s+(?:den\\s+)?(?:folgenden\\s+)?(?:werten|zahlen|daten)\\s*:?\\s*$")
    /** Words in front of the numbers that are no title: „aus folgenden Zahlen“, „mit diesen Werten“. */
    private val HEAD_NOISE = Regex("(?iu)^(?:(?:aus|mit|für|fuer|von|zu)\\s+)?(?:den\\s+|diesen\\s+|folgenden\\s+|meinen\\s+|" +
        "diese\\s+|folgende\\s+)?(?:zahlen|werten|werte|daten)$|^folgendes$|^folgende$")
    /** „eine Präsentation mit einem Säulendiagramm: …“ */
    private val WITH_FIGURE = Regex("(?iu)^\\s*mit\\s+(.*)$", RegexOption.DOT_MATCHES_ALL)
    private val AS_OR_TO = Regex("(?iu)^(?:als|zu)\\s+(.*)$", RegexOption.DOT_MATCHES_ALL)
    private val AS = Regex("(?iu)^als\\s+(.*)$", RegexOption.DOT_MATCHES_ALL)

    private val QUESTION_WORDS = Regex("(?iu)^(?:was|wie|warum|wieso|weshalb|wann|wo|wer|wen|wem|welche[rsmn]?|wozu|woher|" +
        "wohin|weißt|weisst|kennst|gibt|gibts|ist|sind|hast|bist|soll|sollte|darf|muss|kann)$END")
    private val POLITE = Regex("(?iu)^(?:kannst|könntest|koenntest|würdest|wuerdest|magst)\\s+du\\s+(.+)$", RegexOption.DOT_MATCHES_ALL)
    private val WISH = Regex("(?iu)^(?:(?:ich\\s+)?(?:hätte|haette|hätt)\\s+(?:gerne?|lieber)|ich\\s+(?:brauche|brauch|bräuchte|" +
        "braeuchte|möchte|moechte|will|wünsche\\s+mir|wuensche\\s+mir))\\s+(.+)$", RegexOption.DOT_MATCHES_ALL)
    private val LEADING_FILLERS = Regex("(?iu)^(?:\\s*(?:du|mir|uns|bitte|mal|noch|schnell|kurz|gleich|jetzt|einfach|doch|" +
        "nochmal|einmal|halt|eben|gerne?)$END[,]?)+")
    private val OPENERS = Regex("(?iu)^(?:bitte|also|ok|okay|so|und|jetzt|nun|dann|gut|super|danke)$END[,]?\\s+")
    private val NEGATION = Regex("(?iu)(?<![\\p{L}\\p{N}])(?:kein|keine|keinen|keinem|keiner|nicht|nie|niemals)$END")
    private val LINK = Regex("(?i)(https?://|www\\.|@)")

    /**
     * What neither a chart nor a written document is about here: what another area reads or knows – the casefile,
     * the news, weather, calendar, mails and messages, calls, the car, a route, a file or picture of the owner, the
     * conversation itself and the assistant.
     */
    private val FOREIGN_AREA = Regex("(?iu)(?<![\\p{L}\\p{N}])(?:akt|akte|akten|gerichtsakt|gerichtsakten|aktenzeichen|" +
        "schriftsatz|schriftsätze|schriftsaetze|klage|justizonline|nachrichten|news|schlagzeilen|meldungen|weltgeschehen|" +
        "tagesgeschehen|wetter|wetterbericht|wettervorhersage|termin|termine|kalender|terminkalender|mail|mails|e-mail|" +
        "e-mails|email|emails|posteingang|gmail|nachricht|sms|whatsapp|anruf|anrufe|anrufliste|kontakte|akku|" +
        "fahrzeugbericht|autobericht|fehlerspeicher|fehlercode|fehlercodes|obd|route|fahrt|fahrten|gespräch|gespraech|" +
        "gespräche|unterhaltung|chat|konversation|continuum|jarvis|pdf|dokument|dokumente|datei|dateien|anhang|seite|" +
        "seiten|foto|fotos|bild|bilder|screenshot|bildschirm|kamera|powerpoint|excel|word|canva|slides|docs|app|apps|" +
        "browser|computer|download|downloads|ordner)$END")
    /** „über das Auto“, „über das Haus“: the owner's own car or home, which other areas know – not an essay. */
    private val FOREIGN_THING = Regex("(?iu)^(?:das|dem|den|die)\\s+(?:auto|fahrzeug|wagen|handy|telefon|haus|zuhause|" +
        "wohnung|fernseher|tv|licht|heizung)$")
    /** „von einem Sonnenuntergang“, „einer Katze“: one thing named with an indefinite article – a picture, no values. */
    private val A_THING = Regex("(?iu)^(?:von\\s+)?(?:einem|einer|eines)$END\\s*\\S.*$")
    /** The events of a day the model on the device cannot know. */
    private val FOREIGN_TIME = Regex("(?iu)(?<![\\p{L}\\p{N}])(?:heute|gestern|morgen|vorgestern|übermorgen|uebermorgen|" +
        "(?:diese|dieser|diesen|letzte|letzten|nächste|nächsten|naechste|naechsten|kommende|kommenden)\\s+woche)$END")
    /** What only the owner knows: his own things, himself, the assistant („über mich“, „meine Firma“, „über dich“). */
    private val FOREIGN_PERSONAL = Regex("(?iu)(?<![\\p{L}\\p{N}])(?:dich|dir|mich|uns|mein|meine|meinen|meinem|meiner|" +
        "meines|unser|unsere|unseren|unserem|unserer|unseres|dein|deine|deinen|deinem|deiner|deines)$END")
    /** Answers that are no topic. */
    private val NO_TOPIC = setOf("ja", "nein", "ok", "okay", "egal", "passt", "gut", "danke", "stopp", "stop", "abbrechen",
        "vergiss es", "lass es", "nichts", "weiß nicht", "weiss nicht", "keine ahnung")
    /** Orders of other lanes inside the topic: a sequence is the mission lane's, a mail the send lane's. */
    private val FOREIGN_VERB = Regex("(?iu)(?<![\\p{L}\\p{N}])(?:schick|schicke|schicken|sende|senden|speicher|speichere|" +
        "speichern|teile|teilen|ruf|rufe|anrufen|öffne|oeffne|öffnen|lies|lese|vorlesen|spiel|spiele|abspielen|" +
        "navigier|navigiere|fahr|fahre|druck|drucke|drucken|lösch|lösche|löschen|merk|merke)$END")

    fun parse(utterance: String, assistantName: String? = null): StudioWish? {
        if (utterance.length !in 6..MAX_UTTERANCE) return null
        val unified = utterance.replace("\r\n", "\n").replace('\r', '\n')
        if (unified.any { it.isISOControl() && it != '\n' }) return null
        val addressed = OwnerAppLookupIntent.stripAddress(unified.trim(), assistantName).trim()
        if (addressed.isEmpty() || LINK.containsMatchIn(addressed) || NEGATION.containsMatchIn(addressed)) return null
        // The plain file orders of the work tools stay theirs, whatever this recogniser would make of them.
        val oneLine = addressed.replace('\n', ' ')
        if (OwnerExportCommand.parse(oneLine, assistantName) != null || OwnerExportCommand.parseMake(oneLine, assistantName) != null) return null
        val order = order(addressed) ?: return null
        return fromLast(order) ?: figures(order) ?: written(order, assistantName)
    }

    /**
     * The owner's answer when the lane asked for the topic of a document: „Über Photosynthese“, „Die Geschichte
     * Wiens“. Null when it is no topic (another order, a question, a no).
     */
    fun topicAnswer(answer: String, assistantName: String? = null): String? {
        val text = OwnerAppLookupIntent.stripAddress(answer.trim(), assistantName).trim().trimEnd('.', '!', ' ')
        if (text.isEmpty() || text.endsWith("?") || text.contains('\n') || NEGATION.containsMatchIn(text)) return null
        if (QUESTION_WORDS.containsMatchIn(text.split(' ').first()) || order(text) != null) return null
        // „Schalte das Licht ein“, „Ruf Anna an“: an order of any lane is no topic.
        if (OwnerVerbLexicon.startsOrder(text)) return null
        // „Moment“, „Warte kurz“, „Hm“, „Alles klar“: the owner thinks or acknowledges – nothing to write a report about.
        if (SpokenControl.parse(text) != null || smallTalk(text)) return null
        val topic = TOPIC_INTRO.matchEntire(text)?.groupValues?.get(1) ?: text
        return topic(topic, assistantName)
    }

    /**
     * Not an answer to a question of the studio, even with a number in it: a question („Wie viel ist 3 mal 4?“), a
     * dialogue word („Moment“, „Stopp“) or an order („Stell einen Timer auf 5 Minuten“) – „Nimm …“ gives the numbers.
     */
    fun otherTurn(answer: String, assistantName: String? = null): Boolean {
        val text = OwnerAppLookupIntent.stripAddress(answer.trim(), assistantName).trim().trimEnd('.', '!', ' ')
        if (text.isEmpty()) return false
        if (text.endsWith("?") || QUESTION_WORDS.containsMatchIn(text.split(' ').first())) return true
        if (SpokenControl.parse(text) != null) return true
        val verb = OwnerVerbLexicon.leading(text) ?: return false
        return verb.word.lowercase(Locale.GERMAN) !in GIVING
    }

    private fun smallTalk(text: String): Boolean {
        val words = text.lowercase(Locale.GERMAN).split(Regex("[^\\p{L}]+")).filter { it.isNotEmpty() }
        return words.isNotEmpty() && (words.joinToString(" ") in GREETINGS || words.all { it in SMALL_TALK })
    }

    /** Words without a subject – assent, thanks, fillers. An answer made only of them names no topic. */
    private val SMALL_TALK = setOf("ja", "jo", "jep", "nein", "ne", "nö", "ok", "okay", "oke", "danke", "dankeschön", "vielen",
        "bitte", "passt", "schon", "super", "cool", "toll", "prima", "perfekt", "gut", "sehr", "schön", "interessant",
        "spannend", "alles", "klar", "ach", "so", "achso", "aha", "oh", "ah", "hm", "hmm", "hmmm", "äh", "ähm", "öhm", "genau",
        "stimmt", "richtig", "hallo", "hi", "hey", "servus", "später", "spaeter", "mal", "noch", "egal", "lass", "sein", "es",
        "das", "ist", "war")
    private val GREETINGS = setOf("gute nacht", "guten abend", "guten tag", "guten morgen", "grüß gott", "grüss gott",
        "schönen abend", "schönen tag")
    private val GIVING = setOf("nimm", "nimmst", "nehm", "nehme")

    // ── The order ────────────────────────────────────────────────────────────────────────────────────────────────

    private class Order(val verb: Verb, val rest: String)

    private fun order(said: String): Order? {
        var text = said.trim().trimEnd('.', '!', '…', ' ').trimEnd('?', ' ')
        repeat(3) { text = text.replace(OPENERS, "") }
        if (text.isEmpty()) return null
        POLITE.matchEntire(text)?.let { return infinitive(it.groupValues[1], Verb.MAKE, required = true) }
        WISH.matchEntire(text)?.let { return infinitive(it.groupValues[1], Verb.MAKE, required = false) }
        val first = Regex("^[\\p{L}]+").find(text)?.value ?: return null
        val lower = first.lowercase(Locale.GERMAN)
        if (QUESTION_WORDS.matches(lower)) return null
        SECOND_PERSON[lower]?.let { verb ->
            val rest = text.substring(first.length).trimStart()
            if (!rest.lowercase(Locale.GERMAN).startsWith("du ")) return null
            return Order(verb, cleanRest(rest.substring(3), verb))
        }
        val verb = IMPERATIVES[lower] ?: return null
        return Order(verb, cleanRest(text.substring(first.length), verb))
    }

    /** „Kannst du mir daraus ein PDF machen“: the infinitive anywhere in [body] is the verb; it is taken out. */
    private fun infinitive(body: String, fallback: Verb, required: Boolean): Order? {
        val words = Regex("(?<![\\p{L}\\p{N}-])(\\p{L}+)$END").findAll(body).toList()
        val verb = words.lastOrNull { it.groupValues[1].lowercase(Locale.GERMAN) in INFINITIVES }
        if (verb == null) return if (required) null else Order(fallback, cleanRest(body, fallback))
        val chosen = INFINITIVES.getValue(verb.groupValues[1].lowercase(Locale.GERMAN))
        val rest = (body.substring(0, verb.range.first) + body.substring(verb.range.last + 1)).replace(Regex("[ \\t]{2,}"), " ")
            .replace(Regex("\\s+([:,;])"), "$1")
        return Order(chosen, cleanRest(rest, chosen))
    }

    private fun cleanRest(rest: String, verb: Verb): String {
        var text = rest.trim().replace(LEADING_FILLERS, "").trim()
        // „Druck das aus“: the separable part of the verb.
        if (verb == Verb.PRINT) text = text.replace(Regex("(?iu)\\s*(?<![\\p{L}])aus$"), "").trim()
        return text
    }

    // ── „Mach daraus ein schönes PDF“ ────────────────────────────────────────────────────────────────────────────

    private class Target(val template: StudioTemplate?, val chart: StudioChartAsk?, val table: Boolean, val rest: String,
                         val adjectives: Boolean, val nouns: Set<String>)

    /** Article, adjectives and one or two target nouns at the start of [text]; null when no target noun starts it. */
    private fun target(text: String): Target? {
        val match = NOUN_PHRASE.matchEntire(text.trim()) ?: return null
        val adjectives = match.groupValues[1].isNotBlank()
        val first = match.groupValues[2].lowercase(Locale.GERMAN)
        var template = DOCUMENT_NOUNS[first]
        var chart = CHART_NOUNS[first]
        var table = first in TABLE_NOUNS
        if (template == null && chart == null && !table) return null
        val nouns = mutableSetOf(first)
        var rest = match.groupValues[3]
        SECOND_NOUN.matchEntire(rest)?.let { second ->
            val noun = second.groupValues[1].lowercase(Locale.GERMAN)
            val secondChart = CHART_NOUNS[noun]
            val secondTable = noun in TABLE_NOUNS
            // Only „Diagramm und Tabelle“ go together; „Bericht und Präsentation“ are two documents.
            if ((chart != null && secondTable && !table) || (table && secondChart != null && chart == null)) {
                chart = chart ?: secondChart
                table = true
                nouns += noun
                rest = second.groupValues[2]
            }
        }
        if (chart != null || table) template = null
        return Target(template, chart, table, rest, adjectives, nouns)
    }

    private fun fromLast(order: Order): StudioWish.FromLast? {
        val text = order.rest
        if (text.contains('\n')) return null
        // „daraus ein schönes PDF“, „aus der letzten Antwort eine Präsentation“
        POINTER_BEFORE.matchEntire(text)?.let { pointer ->
            val tail = pointer.groupValues[2].trim()
            val target = asTarget(tail) ?: return null
            return finish(order, target, pointed = true)
        }
        // „das als Präsentation“, „die letzte Antwort als PDF“, „das zu einer Präsentation“, „Druck das (aus)“
        POINTER_OBJECT.matchEntire(text)?.let { pointer ->
            var tail = pointer.groupValues[2].trim()
            // „Drucke das bitte aus“
            if (order.verb == Verb.PRINT) tail = tail.replace(LEADING_FILLERS, "").trim()
            if (order.verb == Verb.PRINT && (tail.isEmpty() || FORMAT_TAIL.matches(" $tail")))
                return StudioWish.FromLast(StudioTemplate.REPORT, null, print = true)
            val target = AS_OR_TO.matchEntire(tail)?.let { target(it.groupValues[1]) } ?: return null
            return finish(order, target, pointed = true)
        }
        // „eine Präsentation daraus“, „ein schönes PDF aus der letzten Antwort“
        val target = target(text) ?: return null
        POINTER_AFTER.matchEntire(target.rest)?.let { after ->
            return finish(order, Target(target.template, target.chart, target.table, after.groupValues[2], target.adjectives, target.nouns),
                pointed = true)
        }
        // „Mach mir eine Präsentation“, „Mach mir ein schönes PDF“: no pointer, no topic, no numbers.
        if (target.template == null || target.rest.isNotBlank() && TITLE_CLAUSE.matchEntire(target.rest) == null) return null
        if (order.verb !in setOf(Verb.MAKE, Verb.DESIGN, Verb.WRITE, Verb.PRINT)) return null
        if (target.nouns.any { it in FILE_NOUNS } && !target.adjectives) return null
        return finish(order, target, pointed = false)
    }

    /** The target of „daraus …“: „ein schönes PDF“ or „als Präsentation“. */
    private fun asTarget(tail: String): Target? = AS.matchEntire(tail)?.let { target(it.groupValues[1]) } ?: target(tail)

    private fun finish(order: Order, target: Target, pointed: Boolean): StudioWish.FromLast? {
        if (order.verb == Verb.DRAW && target.chart == null && !target.table) return null
        val rest = target.rest.trim()
        val title = if (rest.isEmpty()) null else TITLE_CLAUSE.matchEntire(" $rest")?.let { title(it.groupValues[1]) } ?: return null
        if (rest.isNotEmpty() && title == null) return null
        return StudioWish.FromLast(target.template ?: StudioTemplate.REPORT, title, target.chart, target.table,
            show = order.verb == Verb.SHOW, print = order.verb == Verb.PRINT, pointed = pointed)
    }

    // ── „Mach ein Balkendiagramm: Jänner 3, Februar 5, März 4“ ──────────────────────────────────────────────────

    private fun figures(order: Order): StudioWish.Figures? {
        var text = order.rest
        NUMBERS_AS.matchEntire(text)?.let { text = it.groupValues[1] }
        FROM_NUMBERS.matchEntire(text)?.let { text = it.groupValues[1] }
        var template = StudioTemplate.REPORT
        var target = target(text) ?: return null
        if (target.chart == null && !target.table) {
            // „eine Präsentation mit einem Säulendiagramm: …“
            val inner = WITH_FIGURE.matchEntire(target.rest)?.let { target(it.groupValues[1]) } ?: return null
            if (inner.chart == null && !inner.table) return null
            template = target.template ?: StudioTemplate.REPORT
            target = inner
        }
        var tail = target.rest
        // „für eine Präsentation“ in front of the numbers or „…, als Präsentation“ at the very end.
        TEMPLATE_TAIL.findAll(tail).firstOrNull { found ->
            !hasNumber(tail.substring(0, found.range.first)) || tail.substring(found.range.last + 1).isBlank()
        }?.let { found ->
            val word = found.groupValues[1].lowercase(Locale.GERMAN)
            template = DOCUMENT_NOUNS[word] ?: if (word.startsWith("folie")) StudioTemplate.PRESENTATION else template
            tail = tail.removeRange(found.range)
        }
        val split = split(tail) ?: return null
        var title: String? = split.title
        val headText = split.head.trim().trim(',', ';').trim()
        if (headText.isNotEmpty() && !HEAD_NOISE.matches(headText)) {
            val clause = TITLE_CLAUSE.matchEntire(" $headText")?.groupValues?.get(1)
            val named = clause ?: FIGURE_INTRO.matchEntire(headText)?.groupValues?.get(1) ?: headText
            if (named.split(Regex("\\s+")).size > 12 || FOREIGN_VERB.containsMatchIn(named)) return null
            if (split.data == null && (hasNumber(headText) || FOREIGN_AREA.containsMatchIn(headText) ||
                    FOREIGN_TIME.containsMatchIn(headText))) {
                // No numbers, but a topic of another area or one with numbers in it: not a list to ask for.
                return null
            }
            // „eine Grafik von einem Sonnenuntergang“, „ein Schaubild von einer Katze“: the picture of a thing, not values
            // to ask for – that stays with the drawing and the model.
            if (split.data == null && A_THING.matches(headText)) return null
            title = title(named) ?: title
        }
        return StudioWish.Figures(target.chart, target.table, split.data, title, template, show = order.verb == Verb.SHOW,
            print = order.verb == Verb.PRINT, unreadable = split.unreadable)
    }

    /** Head (the title) and the numbers of a figure order; [data] null when none were named or they cannot be read. */
    private class Split(val head: String, val data: StudioData?, val title: String?, val unreadable: Boolean = false)

    private fun split(tail: String): Split? {
        // „…: Jänner 3, Februar 5“, „… mit dem Titel Besucher 2026: Jänner 120, …“ – the colon ends the head.
        val colon = tail.indexOf(':')
        if (colon >= 0) {
            val (numbers, title) = numbersAndTitle(tail.substring(colon + 1))
            val head = tail.substring(0, colon)
            if (numbers.isEmpty() && !hasNumber(head)) return Split(head, null, title)
            StudioDataReader.read(numbers)?.let { return Split(head, it, title) }
        }
        // „… mit den Werten Jänner 3, …“, „… mit Jänner: 3, Februar: 5“
        DATA_INTRO.findAll(tail).forEach { intro ->
            val (numbers, title) = numbersAndTitle(tail.substring(intro.range.last + 1))
            val head = tail.substring(0, intro.range.first)
            if (!hasNumber(head)) StudioDataReader.read(numbers)?.let { return Split(head, it, title) }
        }
        // Numbers clearly meant but not readable as said („Jänner über 3“): the lane asks again instead of guessing.
        if (colon >= 0 && !hasNumber(tail.substring(0, colon)) && DATA_INTRO.find(tail) == null)
            return Split(tail.substring(0, colon), null, numbersAndTitle(tail.substring(colon + 1)).second, unreadable = true)
        DATA_INTRO.findAll(tail).firstOrNull { DATA_INTRO_NAMED.matches(it.value) }?.let { intro ->
            val head = tail.substring(0, intro.range.first)
            val (numbers, title) = numbersAndTitle(tail.substring(intro.range.last + 1))
            if (!hasNumber(head) && numbers.isNotEmpty()) return Split(head, null, title, unreadable = true)
        }
        val (rest, title) = numbersAndTitle(tail)
        val text = rest.trim()
        if (text.isEmpty()) return Split("", null, title)
        if (!hasNumber(text)) return Split(text, null, title)
        // Without an introducing word everything is numbers: „Jänner 3 Februar 5 März 4“.
        if (FIGURE_INTRO.matchEntire(text) == null) return StudioDataReader.read(text)?.let { Split("", it, title) }
        // „über den Umsatz Jänner 3 Februar 5“: the title runs up to the first place from which the rest reads.
        val starts = Regex("(?<=\\s)\\S").findAll(text).map { it.range.first }.toList()
        for (start in starts) {
            if (hasNumber(text.substring(0, start))) break
            StudioDataReader.read(text.substring(start))?.let { return Split(text.substring(0, start), it, title) }
        }
        return null
    }

    /** The numbers and a title clause at their end („…, mit dem Titel Umsatz 2026“). */
    private fun numbersAndTitle(data: String): Pair<String, String?> {
        val clause = TITLE_CLAUSE.find(data) ?: return data.trim().trim(',', ';').trim() to null
        return data.substring(0, clause.range.first).trim().trim(',', ';').trim() to title(clause.groupValues[1])
    }

    private fun hasNumber(text: String): Boolean = text.any { it.isDigit() } ||
        Regex("(?<![\\p{L}])\\p{L}+").findAll(text).any { StudioNumberWords.value(it.value) != null }

    // ── „Mach mir einen Bericht über …“ ─────────────────────────────────────────────────────────────────────────

    private fun written(order: Order, assistantName: String?): StudioWish.Written? {
        if (order.verb !in setOf(Verb.MAKE, Verb.WRITE, Verb.DESIGN)) return null
        if (order.rest.contains('\n')) return null
        val target = target(order.rest) ?: return null
        val template = target.template ?: return null
        val intro = TOPIC_INTRO.matchEntire(target.rest.trim()) ?: return null
        var topic = intro.groupValues[1].trim()
        var title: String? = null
        TITLE_CLAUSE.find(topic)?.let { clause ->
            title = title(clause.groupValues[1]) ?: return null
            topic = topic.substring(0, clause.range.first)
        }
        var chosen = template
        FORMAT_TAIL.find(topic)?.let { topic = topic.substring(0, it.range.first) }
        TEMPLATE_TAIL.find(topic)?.takeIf { it.range.last == topic.trimEnd().length - 1 }?.let { found ->
            chosen = DOCUMENT_NOUNS[found.groupValues[1].lowercase(Locale.GERMAN)]
                ?: if (found.groupValues[1].lowercase(Locale.GERMAN).startsWith("folie")) StudioTemplate.PRESENTATION else chosen
            topic = topic.substring(0, found.range.first)
        }
        val cleaned = topic(topic, assistantName) ?: return null
        val adjectives = NOUN_PHRASE.matchEntire(order.rest.trim())?.groupValues?.get(1)?.lowercase(Locale.GERMAN).orEmpty()
        val length = when {
            Regex("(?u)(?:kurz|knapp)").containsMatchIn(adjectives) -> StudioLength.SHORT
            Regex("(?u)(?:ausführlich|ausfuehrlich)").containsMatchIn(adjectives) -> StudioLength.LONG
            else -> StudioLength.NORMAL
        }
        return StudioWish.Written(chosen, cleaned, title, length)
    }

    /** The topic as the owner said it, or null when it is none the model may write about. */
    private fun topic(raw: String, assistantName: String?): String? {
        val topic = raw.trim().trim(',', ';', ':', ' ').trim('"', '„', '“', '”', '\'', '«', '»', ' ')
        if (topic.length !in 2..MAX_TOPIC || topic.contains('?') || topic.contains('\n')) return null
        if (topic.none { it.isLetter() } || topic.split(Regex("\\s+")).size > 20) return null
        if (topic.lowercase(Locale.GERMAN) in NO_TOPIC || FOREIGN_THING.matches(topic)) return null
        if (FOREIGN_AREA.containsMatchIn(topic) || FOREIGN_TIME.containsMatchIn(topic) || FOREIGN_PERSONAL.containsMatchIn(topic) ||
            FOREIGN_VERB.containsMatchIn(topic)) return null
        if (assistantName != null && assistantName.length >= 2 && topic.contains(assistantName, ignoreCase = true)) return null
        return topic
    }

    /** A title as the owner said it: without quotes, a leading article or a trailing preposition; null when empty. */
    fun title(raw: String): String? {
        var words = raw.trim().trim('"', '„', '“', '”', '\'', '«', '»', ' ', ',', ';', ':').split(Regex("\\s+")).filter { it.isNotEmpty() }
        while (words.isNotEmpty() && words.first().lowercase(Locale.GERMAN) in TITLE_LEAD) words = words.drop(1)
        while (words.isNotEmpty() && words.last().lowercase(Locale.GERMAN) in TITLE_TAIL) words = words.dropLast(1)
        val text = StudioMarkup.clean(words.joinToString(" ")).trim('"', '„', '“', '”', '\'', ' ')
        if (text.isEmpty() || text.none { it.isLetterOrDigit() }) return null
        val bounded = if (text.length > MAX_TITLE) text.substring(0, MAX_TITLE).substringBeforeLast(' ').ifEmpty { text.take(MAX_TITLE) } else text
        return bounded.replaceFirstChar { if (it.isLowerCase()) it.titlecase(Locale.GERMAN) else it.toString() }
    }

    private val TITLE_LEAD = setOf("der", "die", "das", "den", "dem", "des", "ein", "eine", "einen", "einem", "einer",
        "mein", "meine", "meiner", "meines", "meinen", "meinem", "unser", "unsere", "unserer", "unseres", "unseren", "unserem")
    private val TITLE_TAIL = setOf("für", "fuer", "von", "vom", "mit", "in", "im", "am", "an", "bei", "zu", "zum", "zur", "und", "über", "ueber")
}

/**
 * Numbers as the owner says or types them for a chart: „Jänner 3, Februar 5 und März 4“, „Wien: 1,9; Graz: 0,3“,
 * „2019 4,5 2020 5,1“, „drei, fünf, vier“, „Äpfel 12 Stück, Birnen 7 Stück“, „… in Euro“. Every value is taken as
 * said – a value that is not exact („über 3“, „mehr als 5“) or a word that fits nowhere makes the whole list
 * unreadable rather than guessed.
 */
internal object StudioDataReader {
    const val MAX_ENTRIES = 120
    private const val MAX_LABEL = 80

    private val NUMBER = Regex("^[-−+]?\\d[\\d.]*(?:,\\d+)?$|^[-−+]?\\d+\\.\\d+$")
    private val GLUED = Regex("^([-−+]?\\d[\\d.,]*)(%|€|\\$|[\\p{L}°µ²³]+\\.?)$")
    private val GLUED_BEFORE = Regex("^(€|\\$)([-−+]?\\d[\\d.,]*)$")
    private val SEPARATOR = Regex(";|\\n|,\\s+")
    private val JOINER = Regex("(?iu)\\s+(?:und|sowie)\\s+")
    private val UNIT_TAIL = Regex("(?iu)[,;]?\\s*\\(?\\s*(?:(?:alle|alles)\\s+)?(?:(?:angaben|werte|zahlen|beträge|betraege)\\s+)?" +
        "in\\s+((?:tausend|tsd\\.?|millionen|mio\\.?|milliarden|mrd\\.?)?\\s*[\\p{L}€$%°.]{1,16})\\s*\\)?$")

    private val UNITS: Map<String, String> = mapOf(
        "%" to "%", "prozent" to "%", "€" to "€", "euro" to "€", "eur" to "€", "$" to "$", "dollar" to "$",
        "usd" to "$", "chf" to "CHF", "franken" to "CHF",
        "kwh" to "kWh", "kilowattstunden" to "kWh", "mwh" to "MWh", "wh" to "Wh", "kw" to "kW", "kilowatt" to "kW",
        "w" to "W", "watt" to "W",
        "km" to "km", "kilometer" to "km", "m" to "m", "meter" to "m", "cm" to "cm", "zentimeter" to "cm", "mm" to "mm",
        "kg" to "kg", "kilo" to "kg", "kilogramm" to "kg", "g" to "g", "gramm" to "g", "t" to "t", "tonnen" to "t",
        "l" to "l", "liter" to "l", "ml" to "ml",
        "stück" to "Stück", "stueck" to "Stück", "stk" to "Stück", "stk." to "Stück",
        "h" to "h", "std" to "h", "std." to "h", "stunde" to "h", "stunden" to "h", "min" to "min", "minute" to "min",
        "minuten" to "min", "s" to "s", "sek" to "s", "sekunden" to "s", "tag" to "Tage", "tage" to "Tage",
        "wochen" to "Wochen", "monate" to "Monate", "jahre" to "Jahre",
        "°c" to "°C", "grad" to "°C", "°" to "°",
        "punkte" to "Punkte", "personen" to "Personen", "leute" to "Personen", "besucher" to "Besucher", "kunden" to "Kunden")
    private val SCALES: Map<String, String> = mapOf(
        "tsd" to "Tsd.", "tsd." to "Tsd.", "tausend" to "Tsd.", "mio" to "Mio.", "mio." to "Mio.", "million" to "Mio.",
        "millionen" to "Mio.", "mrd" to "Mrd.", "mrd." to "Mrd.", "milliarde" to "Mrd.", "milliarden" to "Mrd.")
    /** Words before a value that leave it as said („etwa 3“ is printed as 3, as the owner said it). */
    private val APPROXIMATE = setOf("etwa", "ca", "ca.", "circa", "zirka", "rund", "ungefähr", "ungefaehr", "knapp")
    /** Words before a value that make it a bound, not a value: such a list is not drawn. */
    private val BOUNDS = setOf("über", "ueber", "unter", "mehr", "weniger", "mindestens", "höchstens", "hoechstens",
        "maximal", "max", "max.", "min.", "bis", "ab", "fast", "beinahe", "gut")
    private val LABEL_LEAD = setOf("im", "in", "am", "an", "der", "die", "das", "den", "dem", "des", "für", "fuer",
        "bei", "von", "vom", "zum", "zur", "und", "sowie", "mit", "dann", "plus")
    private val LABEL_TAIL = setOf("hat", "hatte", "hatten", "war", "waren", "ist", "sind", "mit", "bei", "es", "gleich",
        "=", ":", "-", "–", "—", "zu", "lag", "lagen", "liegt", "betrug", "beträgt", "betraegt")

    private class Item(val label: String, val value: Double, val unit: String?, val known: Boolean)

    /** The longest text read as a list; a list of [MAX_ENTRIES] named values fits well within it. */
    const val MAX_TEXT = 6_000

    /**
     * The list in [raw], or null when it is no list of exact values. [strict]: the list comes from an answer, not
     * from the owner's mouth – a unit must then stand at every value or at none.
     */
    fun read(raw: String, strict: Boolean = false): StudioData? {
        var text = raw.trim().trimEnd('.', '!', ';', ',', ' ')
        if (text.isEmpty() || text.length > MAX_TEXT) return null
        var tailUnit: String? = null
        UNIT_TAIL.find(text)?.let { match ->
            unitOf(match.groupValues[1])?.let { unit ->
                tailUnit = unit
                text = text.substring(0, match.range.first).trim().trimEnd(',', ';', ' ')
            }
        }
        // „Jänner 3, Februar 5 und März 4“: commas and semicolons part the entries; „und“ only where both sides are
        // entries of their own – „Forschung und Entwicklung 12“ stays one name.
        val pieces = text.split(SEPARATOR).map { it.trim() }.filter { it.isNotEmpty() }.flatMap { piece ->
            val parts = piece.split(JOINER).map { it.trim() }.filter { it.isNotEmpty() }
            if (parts.size > 1 && parts.all { segment(it) != null }) parts else listOf(piece)
        }
        if (pieces.size > MAX_ENTRIES) return null
        val items = pieces.flatMap { piece -> segment(piece)?.let { listOf(it) } ?: scan(tokens(piece)) ?: return null }
        if (items.size !in 2..MAX_ENTRIES) return null
        val labelled = items.count { it.label.isNotEmpty() }
        if (labelled != 0 && labelled != items.size) return null
        val units = (items.mapNotNull { it.unit } + listOfNotNull(tailUnit)).distinct()
        if (units.size > 1) return null
        // A unit said once stands for the list („Jänner 3 kWh, Februar 5“) – but not a word that is no known unit, not
        // a scale („Wien 2 Mio., Graz 300.000“ would make 300.000 Millionen) and not in a list taken from an answer.
        if (items.any { it.unit != null } && items.any { it.unit == null } &&
            (strict || items.any { it.unit != null && (!it.known || SCALED.containsMatchIn(it.unit)) })) return null
        if (items.any { !it.value.isFinite() || kotlin.math.abs(it.value) > StudioChartRules.MAX_VALUE }) return null
        return StudioData(items.map { StudioEntry(it.label, it.value) }, units.singleOrNull())
    }

    /**
     * One „label value unit“ entry between separators: the first value after which only a unit follows. A name may
     * end with a number („Quartal 1 5“) but holds none in its middle – „Jänner 3 Februar 5“ is two entries.
     */
    private fun segment(text: String): Item? {
        val tokens = tokens(text)
        if (tokens.isEmpty()) return null
        for (at in tokens.indices) {
            val (number, used) = value(tokens, at) ?: continue
            val after = tokens.subList(at + used, tokens.size)
            val unit = when (after.size) {
                0 -> null
                1 -> unitOf(after[0]) ?: after[0].takeIf { word -> word.length <= 12 && word.all { it.isLetter() } &&
                    StudioNumberWords.value(word) == null } ?: continue
                2 -> unitOf(after[0] + " " + after[1]) ?: continue
                else -> continue
            }
            val names = tokens.subList(0, at)
            if (names.dropLast(1).any { number(it) != null || StudioNumberWords.value(it) != null }) return null
            val label = label(names) ?: return null
            val known = after.isEmpty() || unitOf(after.joinToString(" ")) != null
            return Item(label, number, unit, known)
        }
        return null
    }

    /** A list without separators: every value ends one entry, known units after it belong to it. */
    private fun scan(tokens: List<String>): List<Item>? {
        if (tokens.isEmpty()) return null
        val items = ArrayList<Item>()
        // Years and values in turn: „2019 4,5 2020 5,1“.
        if (tokens.size >= 4 && tokens.size % 2 == 0 && tokens.indices.all { number(tokens[it]) != null } &&
            tokens.indices.all { it % 2 == 1 || YEAR.matches(tokens[it]) } && tokens.indices.any { it % 2 == 1 && !YEAR.matches(tokens[it]) }) {
            return tokens.chunked(2).map { (year, value) -> Item(year, number(value)!!, null, true) }
        }
        // Only values (and units): „3 5 4 6“.
        if (tokens.indices.all { value(tokens, it) != null || unitOf(tokens[it]) != null }) {
            var index = 0
            while (index < tokens.size) {
                val (number, used) = value(tokens, index) ?: return null
                index += used
                var unit: String? = null
                if (index < tokens.size && unitOf(tokens[index]) != null && value(tokens, index) == null) { unit = unitOf(tokens[index]); index++ }
                items += Item("", number, unit, true)
            }
            return items
        }
        val label = ArrayList<String>()
        var index = 0
        while (index < tokens.size) {
            val found = value(tokens, index)
            // A year before a value is the name of the entry: „2019 4,5 2020 5,1“.
            val year = found != null && label.isEmpty() && found.second == 1 && YEAR.matches(tokens[index]) &&
                index + 1 < tokens.size && value(tokens, index + 1) != null
            if (found == null || year) { label += tokens[index]; index++; continue }
            index += found.second
            var unit: String? = null
            if (index + 1 < tokens.size && unitOf(tokens[index] + " " + tokens[index + 1]) != null && SCALES.containsKey(tokens[index].lowercase(Locale.GERMAN))) {
                unit = unitOf(tokens[index] + " " + tokens[index + 1]); index += 2
            } else if (index < tokens.size && unitOf(tokens[index]) != null) { unit = unitOf(tokens[index]); index++ }
            val name = label(label) ?: return null
            if (name.isEmpty()) return null
            items += Item(name, found.first, unit, true)
            label.clear()
        }
        return if (label.isEmpty()) items else null
    }

    private val YEAR = Regex("^(?:1[5-9]|2[0-9])\\d{2}$")
    private val SCALED = Regex("^(?:Tsd|Mio|Mrd)\\.")

    /** The words of a list: punctuation around words taken off, „12%“ and „3kWh“ split, connectors dropped. */
    private fun tokens(text: String): List<String> {
        val out = ArrayList<String>()
        text.split(Regex("\\s+")).forEach { raw ->
            var word = raw.trim('"', '„', '“', '”', '\'', '(', ')', '[', ']', '«', '»')
            if (word.endsWith(":") || word.endsWith("=")) word = word.dropLast(1)
            word = word.trimEnd(',', ';')
            if (word.isEmpty() || word in setOf(":", "=", "-", "–", "—")) return@forEach
            GLUED_BEFORE.matchEntire(word)?.let { out += it.groupValues[2]; out += it.groupValues[1]; return@forEach }
            GLUED.matchEntire(word)?.takeIf { NUMBER.matches(it.groupValues[1]) }?.let { out += it.groupValues[1]; out += it.groupValues[2]; return@forEach }
            // „Jänner:3“, „Februar=5“
            val colon = word.indexOfFirst { it == ':' || it == '=' }
            if (colon in 1 until word.length - 1) { out += word.substring(0, colon); out += word.substring(colon + 1); return@forEach }
            out += word
        }
        return out
    }

    /** The value starting at [index] and how many words it takes („minus 3“, „drei komma fünf“). */
    private fun value(tokens: List<String>, index: Int): Pair<Double, Int>? {
        val word = tokens[index].lowercase(Locale.GERMAN)
        // A bound before the value makes it no value at all: „über 3“, „mehr als 5“, „bis zu 7“.
        if (bounded(tokens, index)) return null
        if (word == "minus" && index + 1 < tokens.size) return value(tokens, index + 1)?.let { -it.first to it.second + 1 }
        val whole = number(tokens[index]) ?: StudioNumberWords.value(word)?.toDouble() ?: return null
        if (index + 2 < tokens.size && tokens[index + 1].lowercase(Locale.GERMAN) == "komma") {
            val digits = tokens[index + 2].takeIf { it.all(Char::isDigit) } ?: StudioNumberWords.value(tokens[index + 2].lowercase(Locale.GERMAN))?.toString()
            if (digits != null && whole == kotlin.math.floor(whole) && kotlin.math.abs(whole) < 1e15) {
                val joined = "${whole.toLong()}.$digits".toDoubleOrNull()
                if (joined != null) return (if (whole < 0) -kotlin.math.abs(joined) else joined) to 3
            }
        }
        return whole to 1
    }

    private fun bounded(tokens: List<String>, index: Int): Boolean {
        val before = tokens.getOrNull(index - 1)?.lowercase(Locale.GERMAN) ?: return false
        if (before in BOUNDS) return true
        val twoBefore = tokens.getOrNull(index - 2)?.lowercase(Locale.GERMAN)
        return (before == "als" && twoBefore in setOf("mehr", "weniger")) || (before == "zu" && twoBefore == "bis")
    }

    /** German and plain figures: „1.234,5“ → 1234.5, „3,5“ → 3.5, „3.5“ → 3.5, „12.000“ → 12000; „1.“ is an ordinal. */
    fun number(token: String): Double? {
        if (!NUMBER.matches(token) || token.endsWith('.')) return null
        var digits = token.replace('−', '-').removePrefix("+")
        digits = when {
            digits.contains(',') -> digits.replace(".", "").replace(',', '.')
            Regex("^-?\\d{1,3}(?:\\.\\d{3})+$").matches(digits) -> digits.replace(".", "")
            digits.count { it == '.' } > 1 -> return null
            else -> digits
        }
        return digits.toDoubleOrNull()?.takeIf { it.isFinite() }
    }

    /** A unit as it is printed, or null when [word] is none: „Euro“ → „€“, „Mio. Euro“ → „Mio. €“. */
    fun unitOf(word: String): String? {
        val parts = word.trim().lowercase(Locale.GERMAN).split(Regex("\\s+")).filter { it.isNotEmpty() }
        return when (parts.size) {
            1 -> UNITS[parts[0]] ?: SCALES[parts[0]]
            2 -> SCALES[parts[0]]?.let { scale -> UNITS[parts[1]]?.let { "$scale $it" } }
            else -> null
        }?.takeIf { it.length <= StudioChartRules.MAX_UNIT }
    }

    private fun label(words: List<String>): String? {
        var list = words
        while (list.isNotEmpty() && list.first().lowercase(Locale.GERMAN) in LABEL_LEAD) list = list.drop(1)
        while (list.isNotEmpty() && (list.last().lowercase(Locale.GERMAN) in LABEL_TAIL || list.last().lowercase(Locale.GERMAN) in APPROXIMATE))
            list = list.dropLast(1)
        val text = StudioMarkup.clean(list.joinToString(" ")).trim('"', '„', '“', '”', '\'', ' ', ':', '=', '-', '–')
        if (text.length > MAX_LABEL) return null
        if (text.isNotEmpty() && text.none { it.isLetterOrDigit() }) return null
        // „jänner“ typed in lower case is still a month: a word of letters only gets its capital.
        return if (text.isNotEmpty() && text.all { it.isLetter() } && text.all { it.isLowerCase() })
            text.replaceFirstChar { it.titlecase(Locale.GERMAN) } else text
    }
}

/** German number words up to 9999, as speech recognition sometimes writes them: „drei“, „fünfundzwanzig“. */
internal object StudioNumberWords {
    private val SMALL = mapOf("null" to 0, "eins" to 1, "zwei" to 2, "zwo" to 2, "drei" to 3, "vier" to 4, "fünf" to 5,
        "fuenf" to 5, "sechs" to 6, "sieben" to 7, "acht" to 8, "neun" to 9, "zehn" to 10, "elf" to 11, "zwölf" to 12,
        "zwoelf" to 12, "dreizehn" to 13, "vierzehn" to 14, "fünfzehn" to 15, "fuenfzehn" to 15, "sechzehn" to 16,
        "siebzehn" to 17, "achtzehn" to 18, "neunzehn" to 19)
    private val TENS = mapOf("zwanzig" to 20, "dreißig" to 30, "dreissig" to 30, "vierzig" to 40, "fünfzig" to 50,
        "fuenfzig" to 50, "sechzig" to 60, "siebzig" to 70, "achtzig" to 80, "neunzig" to 90)
    private val ONES = mapOf("ein" to 1, "zwei" to 2, "drei" to 3, "vier" to 4, "fünf" to 5, "fuenf" to 5, "sechs" to 6,
        "sieben" to 7, "acht" to 8, "neun" to 9)

    fun value(word: String): Int? {
        val text = word.lowercase(Locale.GERMAN)
        if (text.isEmpty() || text.length > 40 || !text.all { it.isLetter() }) return null
        return belowTenThousand(text)
    }

    private fun belowTenThousand(text: String): Int? {
        val at = text.indexOf("tausend")
        if (at < 0) return belowThousand(text)
        val left = text.substring(0, at)
        val right = text.substring(at + "tausend".length)
        val thousands = if (left.isEmpty() || left == "ein") 1 else ONES[left] ?: return null
        val rest = if (right.isEmpty()) 0 else belowThousand(right) ?: return null
        return thousands * 1000 + rest
    }

    private fun belowThousand(text: String): Int? {
        val at = text.indexOf("hundert")
        if (at < 0) return belowHundred(text)
        val left = text.substring(0, at)
        val right = text.substring(at + "hundert".length)
        val hundreds = if (left.isEmpty() || left == "ein") 1 else ONES[left] ?: return null
        val rest = if (right.isEmpty()) 0 else belowHundred(right) ?: return null
        return hundreds * 100 + rest
    }

    private fun belowHundred(text: String): Int? {
        SMALL[text]?.let { return it }
        TENS[text]?.let { return it }
        val and = text.indexOf("und")
        if (and <= 0) return null
        val one = ONES[text.substring(0, and)] ?: return null
        val ten = TENS[text.substring(and + 3)] ?: return null
        return ten + one
    }
}
