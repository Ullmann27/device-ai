package at.heinz.deviceai.duewatch

import at.heinz.deviceai.cognitive.OwnerAppLookupIntent
import at.heinz.deviceai.duewatch.SpokenDates.de
import at.heinz.deviceai.duewatch.law.DueAuthority
import at.heinz.deviceai.duewatch.law.DueDelivery
import at.heinz.deviceai.duewatch.law.DueRemedy
import at.heinz.deviceai.duewatch.law.DueUnit
import java.time.DayOfWeek
import java.util.Locale

internal enum class DueKind { DEADLINE, PLAN }

internal enum class DueFilter { ALL, DEADLINES, PLANS }

/** How often a recurring reminder would come; [SHORT]: minutes or hours, which no calendar repeats. */
internal enum class DueCadence { DAILY, WEEKLY, MONTHLY, YEARLY, SHORT }

/**
 * What a sentence says about a deadline. Only the owner's words: what is not said stays null (the lane asks, it never
 * guesses). [dayText]: the part of the sentence that names the delivery day, read later with the lane's clock; null
 * when the only day named is the day the owner fetched a deposited letter (§ 17 Abs 3 ZustG counts the first day of
 * the pick-up period, never the day of fetching) or any other day that is not the one the law counts from (see
 * [DueWishes.dayText]). [exception]: true also for a procedure in which § 222 ZPO does not apply at all.
 */
internal data class DueFacts(
    val delivery: DueDelivery? = null,
    val deliveryUnknown: Boolean = false,
    val dayText: String? = null,
    val dayUnknown: Boolean = false,
    val pickedUp: Boolean = false,
    val authority: DueAuthority = DueAuthority.UNSURE,
    val length: Pair<Int, DueUnit>? = null,
    val remedy: DueRemedy? = null,
    val remedyName: String? = null,
    val exception: Boolean? = null,
    /** Tax, criminal, Verwaltungsgerichtshof or Verfassungsgerichtshof matters: not computed (G3). */
    val outOfScope: Boolean = false,
    /** The owner says he was away when it was delivered (G4). */
    val absent: Boolean = false,
) {
    /** [other]'s facts fill what this one does not know. */
    fun mergedWith(other: DueFacts): DueFacts = DueFacts(
        delivery = delivery ?: other.delivery,
        deliveryUnknown = deliveryUnknown && (delivery ?: other.delivery) == null,
        dayText = dayText ?: other.dayText,
        dayUnknown = dayUnknown && (dayText ?: other.dayText) == null,
        pickedUp = pickedUp || other.pickedUp,
        authority = if (authority != DueAuthority.UNSURE) authority else other.authority,
        length = length ?: other.length,
        remedy = remedy ?: other.remedy,
        remedyName = remedyName ?: other.remedyName,
        exception = exception ?: other.exception,
        outOfScope = outOfScope || other.outOfScope,
        absent = absent || other.absent,
    )
}

internal sealed interface DueWish {
    /** A deadline case begins (§ 3.2 F1, F2): the lane asks for what is missing, at most three questions. */
    data class NewDeadline(val facts: DueFacts) : DueWish
    /** „Ich habe eine Frist bis 15. Jänner“: a fixed calendar day (§ 125 Abs 3 ZPO), taken as it is. */
    data class FixedDeadline(val dayText: String, val title: String) : DueWish
    /** „Erinnere mich morgen um neun an den Anruf beim Installateur“. [whenText]: null when no time was said. */
    data class Remind(val what: String, val whenText: String?) : DueWish
    /** „Erinnere mich jeden Montag an …“: the lane keeps no recurring reminder and says so (coordinator decision). */
    data class Recurring(val what: String, val text: String, val cadence: DueCadence, val weekday: DayOfWeek?) : DueWish
    /** „Ich muss bis Freitag noch die Unterlagen abgeben“: noted only after the owner's yes. */
    data class NoteDue(val what: String, val dayText: String) : DueWish
    /** „Erinnere mich in zehn Minuten an den Herd“: the lane has no alarm; it says so, notes nothing and opens nothing. */
    data class Soon(val what: String) : DueWish
    data class ListAll(val filter: DueFilter, val ref: String? = null) : DueWish
    data class Explain(val ref: String? = null) : DueWish
    data class CalendarCheck(val ref: String? = null) : DueWish
    data class Done(val ref: String, val kind: DueKind? = null) : DueWish
    data class Move(val ref: String, val whenText: String, val kind: DueKind? = null) : DueWish
    data class Delete(val ref: String, val kind: DueKind? = null) : DueWish
    data class DeleteAll(val filter: DueFilter) : DueWish
    data class Recalc(val ref: String? = null) : DueWish
}

/**
 * The recogniser of the area waechter (board 029: pure and refusing – a wish or null). Whole utterances only, no
 * clock, no model. A leading assistant name is dropped; „ae/oe/ue/ss“ count as „ä/ö/ü/ß“. What the sentence is about
 * (the „was“ of a reminder) keeps the owner's own words.
 */
internal object DueWishes {
    const val MAX_CHARS = 300

    private const val I = "(?iu)"

    /**
     * A word boundary that knows umlauts: `\b` of the JVM counts only ASCII letters as word letters (since Java 19),
     * Android's counts all – this one behaves the same on both.
     */
    private const val B = """(?:(?<![\p{L}\d])(?=[\p{L}\d])|(?<=[\p{L}\d])(?![\p{L}\d]))"""
    private fun rx(pattern: String) = Regex(I + de(pattern).replace("\\b", B))

    // § 3.1 hard refusals: they belong to other areas or to the model.
    private val REFUSE = listOf(
        rx("""^(merke?|merken sie) (dir|sich)\b"""),
        rx("""\b(nicht erinnern|erinnere? mich nicht|erinner mich nicht|erinnre mich nicht)\b"""),
        rx("""\b(erinnerungen|erinnerst du dich|woran erinnerst du dich)\b"""),
        rx("""\bwegen (den |der )?fristen?\b"""),
        rx("""\bimmer wenn\b"""),
    )
    private val KNOWLEDGE = rx("""^(was ist|was sind|was bedeutet|was heißt|erklär|wie funktioniert|was steht in §|was steht im §)""")

    // § 3.4 lists, the calculation, the calendar.
    private val LIST_DEADLINES = rx("""^(welche|was für) fristen (laufen|habe ich|hab ich|sind offen|stehen an|laufen gerade|laufen noch)$""")
    private val LIST_SHOW = rx("""^zeig(e)? (mir )?(meine|die|alle) (fristen|vorhaben)( und (fristen|vorhaben))?$""")
    private val LIST_PLANS = rx("""^(was (habe|hab) ich mir vorgenommen|welche vorhaben (habe|hab) ich)$""")
    private val LIST_DUE = rx("""^(was ist fällig|was läuft bei mir ab|was ist bei mir fällig)$""")
    private val HOW_LONG = rx("""^wie lange (habe|hab) ich noch (für|bis zu[mr]?) (.{2,60})$""")
    private val EXPLAIN = listOf(
        rx("""^wie hast du (das|die frist) (aus|be)?gerechnet$"""),
        rx("""^zeig(e)? (mir )?den rechenweg(?: (?:für|vom|von der|zum|zur) (.{2,60}))?$"""),
        rx("""^rechne (mir )?(das|die frist) (nochmal |noch einmal )?vor$"""),
    )
    private val CALENDAR = listOf(
        rx("""^steht (?:die frist |das vorhaben )?(.{2,60}) im kalender$"""),
        rx("""^prüf(e)?,? ob (.{2,60}) im kalender steht$"""),
    )

    // § 3.5 keeping the list: only with the word „Frist“ or „Vorhaben“, or with „hak … ab“.
    private val DONE_DEADLINE = rx("""^(die )?frist (für )?(den |die |das )?(.{2,60}?) (ist )?erledigt$""")
    private val DONE_PLAN = rx("""^(das )?vorhaben (.{2,60}?) (ist )?erledigt$""")
    private val DONE_PLAIN = rx("""^erledigt: ?(.{2,60})$""")
    private val TICK = rx("""^hake? (den|die|das) (.{2,60}) ab$""")
    private val MOVE = rx("""^verschieb(e)? (die frist |das vorhaben )(.{2,60}?) auf (.{2,60})$""")
    private val DELETE = rx("""^lösch(e)? (die frist|das vorhaben) (.{2,60})$""")
    private val DELETE_ALL = rx("""^lösch(e)? alle (fristen und vorhaben|vorhaben und fristen|fristen|vorhaben)$""")
    private val RECALC = rx("""^rechne die frist( .{2,60}?)? neu$""")

    // § 3.3 plans.
    private val REMIND = rx("""^(bitte )?(erinnere|erinner|erinnre) mich( bitte| doch| mal)?(?=[ ,])(.*)$""")
    private val REMIND_QUESTION = rx("""^(kannst|könntest|würdest) du mich (bitte )?(.+) erinnern( bitte)?$""")
    private val REMIND_QUESTION_THAT = rx("""^(kannst|könntest|würdest) du mich (bitte )?(.*?) ?(daran )?erinnern,? (dass |zu )?(.+)$""")
    private const val EVERY_N = """alle (\d+|zwei|drei|vier|fünf|sechs|sieben|acht|neun|zehn|zwölf|fünfzehn|zwanzig|dreißig|paar)"""
    private val DAILY = rx("""\b(täglich|jeden (tag|morgen|abend|mittag|vormittag|nachmittag)|$EVERY_N tage)\b""")
    private val MONTHLY = rx("""\b(monatlich|jeden monat|$EVERY_N monate)\b""")
    private val YEARLY = rx("""\b(jährlich|jedes jahr)\b""")
    private val RECURRING = rx("""\b(jeden|jede|jedes|immer am|täglich|wöchentlich|monatlich|jährlich|stündlich|""" +
        """$EVERY_N (minuten|stunden|tage|wochen|monate))\b""")
    private val SHORT_CADENCE = rx("""\b($EVERY_N (minuten|stunden)|stündlich|jede (minute|stunde|halbe stunde|viertelstunde))\b""")
    // Technical cross-check: what is no reminder of this area – it goes on to the other areas or the model. A negated
    // one („Erinnere mich morgen nicht an …“), one bound to a condition, a place or a moment the lane cannot see („…,
    // wenn ich in Linz bin“, „beim Tanken“), a look back („an gestern“, „daran, was ich dir gesagt habe“), two orders in
    // one sentence („… und ruf Anna an“, two days). A vague time („später“, „im März“) is no title: the lane asks the
    // day. Minutes and hours: no alarm here, said honestly ([DueWish.Soon]).
    private val FILLERS = rx("""^(?:(?:bitte|unbedingt|auf jeden fall|rechtzeitig|nochmal|noch einmal|noch mal|noch|ja|doch|mal|""" +
        """einmal|lieber|bloß|besser|eher|also|aber|dann|eigentlich|vielleicht|halt|eben|schon|gleich)\b,?\s*)+""")
    private val NEGATED = rx("""^(?:nicht|nie|niemals|nimmer|keinesfalls|nichts|kein\p{L}*|auf keinen fall)\b""")
    private val CONDITION = rx("""\b(wenn|sobald|falls|sofern|bevor|nachdem|während|solange)\b""")
    private val PAST = rx("""\b(gestern|vorgestern|vorhin|damals|neulich|letzte woche|letzten monat|letztes jahr|letztes mal|""" +
        """das letzte mal)\b""")
    private const val MONTH_NAMES = """jänner|januar|feber|februar|märz|april|mai|juni|juli|august|september|oktober|""" +
        """november|dezember"""
    private val VAGUE_LEAD = rx("""^(?:später|bald|demnächst|irgendwann|bei gelegenheit|in nächster zeit|in den nächsten tagen|""" +
        """diese woche|unter der woche|(?:am )?(?:anfang|mitte|ende) (?:der|nächster|kommender) woche|""" +
        """(?:am|übers|nächstes|kommendes|dieses) wochenende|nächstes jahr|nächsten monat|""" +
        """kommenden monat|im (?:$MONTH_NAMES|frühling|frühjahr|sommer|herbst|winter))\b,?\s*""")
    private val PLACE_LEAD = rx("""^(?:(?:in|im|ins|beim|bei|auf|am|an der|an dem|vor|vorm|nach|zur|zum)\s+""" +
        """(?!(?:an|ans|daran|dran|mittag|abend|morgen|vormittag|nachmittag|ende)\b)\p{L}|""" +
        """(?:unterwegs|daheim|zuhause|zu hause|dort|hier|draußen)\b)""")
    private val SHORT_TERM = rx("""\b(?:gleich|sofort|nachher|in kürze|in (?:einer|einer halben|einer viertel|einer dreiviertel|""" +
        """\d{1,3}|ein paar|paar|zwei|drei|vier|fünf|zehn|fünfzehn|zwanzig|dreißig|vierzig|fünfzig) """ +
        """(?:minute|minuten|stunde|stunden|viertelstunde))\b""")
    private val SECOND_ORDER = rx("""(?:\b(?:und|oder|dann|danach|außerdem)|[,;])\s+(?:dann\s+)?(?:ruf|rufe|schalt|schalte|""" +
        """navigier|navigiere|spiel|spiele|zeig|zeige|öffne|öffn|schreib|schreibe|schick|schicke|sende|sag|sage|lies|such|suche|""" +
        """stell|stelle|dreh|drehe|start|starte|erinner|erinnere|erinnre|merk|merke|lösch|lösche|trag|trage|setz|setze|weck|""" +
        """wecke|berechne|rechne|prüf|prüfe|lade|druck|drucke|speicher|speichere|mach|mache|fahr|fahre|leg|lege)\b""")
    private val FUNCTION_ONLY = rx("""^(?:an|ans|am|daran|dran|das|dies|es|dich|mich|dort|da|hier|was|etwas|alles)$""")
    private val AND = rx("""\bund\b""")
    private val LOOK_BACK = rx("""^(?:(?:das|dies|dem|den|der|die|alles),?\s+)?(?:was|wer|wen|wem|wie|wo|wohin|woher|warum|wieso|""" +
        """weshalb|wann|ob|welche[nmrs]?)\b""")

    private val NOTE_SENTENCE = rx("""^ich (muss|soll|sollte|will|möchte) (bis|spätestens)( zum| am| bis)? (DAY) (noch )?(.{2,120})$""")
    private val NOTE_FRONT = rx("""^bis (DAY) (muss|soll|sollte) ich (noch )?(.{2,120})$""")
    private val NOT_A_NOTE = rx("""\b(kannst du|hast du|weißt du|wie|was|warum|tipps?|hilf)\b""")

    // § 3.2 deadlines.
    private val COURT_PAPER = """beschluss|urteil|versäumungsurteil|zahlungsbefehl|ladung|klage|gerichtsbrief|gerichtspost|""" +
        """(brief|schreiben|post|zettel) (vom|von einem|von dem) (bezirks|landes|oberlandes|handels|arbeits- und sozial)?gericht|""" +
        """rsa(-brief)?|rsb(-brief)?|rückschein(brief)?"""
    private val AUTHORITY_PAPER = """bescheid|strafverfügung|straferkenntnis|""" +
        """(brief|schreiben|zettel) (von der|vom|von einer) (behörde|bh|bezirkshauptmannschaft|magistrat|gemeinde|amt)"""
    private val SLIP = """gelbe[nr]? zettel|hinterlegungsanzeige|verständigung (über|von) (einer )?hinterlegung"""
    private val PAPER = rx("""\b($COURT_PAPER|$AUTHORITY_PAPER|$SLIP)\b""")
    private val EVENT = rx("""\b(bekommen|gekriegt|erhalten|zugestellt|abgeholt|hinterlegt|zugegangen|eingelangt|gekommen|gehabt|""" +
        """gefunden|liegt|lag|abholbereit|abholbar|im (post|brief)kasten|über justizonline|elektronisch)\b|^(ich )?(hab|habe)\b""")
    private val QUESTION_OK = rx("""\b(bis wann|wann endet|frist|letzte tag|letzter tag)\b""")
    // Technical cross-check: a deadline case begins only with the owner's own report. An order of another area that
    // names a letter („Fass den Beschluss zusammen, den ich bekommen habe“, „Schreib Anna eine SMS: …“), a question
    // said without „?“ („Hab ich einen Bescheid bekommen“, „Was steht im Beschluss …“) or a letter that did not come
    // („Ich habe keinen Beschluss bekommen“) is none. „Hab einen gelben Zettel gefunden“ (without „ich“) stays a report.
    private val ORDER_START = rx("""^(?:bitte )?(?:fass|lies|les|öffne|öffn|zeig|zeige|such|suche|mach|mache|speicher|speichere|""" +
        """scann|scanne|schreib|schreibe|sag|sage|schick|schicke|sende|leite|lade|druck|drucke|übersetz|übersetze|kopier|""" +
        """kopiere|teil|teile|exportier|exportiere|vergleich|vergleiche|prüf|prüfe|analysier|analysiere|erstell|erstelle|leg|""" +
        """lege|fotografier|fotografiere|notier|notiere|trag|trage|ruf|rufe|spiel|spiele|navigier|navigiere|hol|hole|bring|""" +
        """bringe)\b(?! mal\b)(?! einmal\b)""")
    private val QUESTION_START = rx("""^(?:bitte )?(?:(?:hab|habe|hätte|hatte) ich|hast|hat|hattest|ist|sind|war|waren|wurde|""" +
        """wurden|kam|kommt|gibt|gab|liegt|lag|kann|kannst|könnte|könntest|weißt|wisst|muss|musst|soll|sollte|darf|wann|was|wo|""" +
        """wie|warum|wieso|weshalb|wer|wem|wen|welche[nmrs]?|ob)\b""")
    private val NO_BEFORE = rx("""\b(?:kein|keine|keinen|keinem|keiner|keines)\s+(?:\p{L}+\s+)?$""")
    private val NOT_RECEIVED = rx("""\b(?:nicht|nie|niemals)\s+(?!(?:da|dort|zu ?hause|daheim|zuhause|im)\b)(?:\p{L}+\s+){0,2}""" +
        """(?:bekommen|erhalten|gekriegt|zugestellt|gekommen|zugegangen|eingelangt)\b""")
    private val COMPUTE = listOf(
        rx("""^(bitte )?berechne (mir )?(die|meine|eine) frist"""),
        rx("""^(kannst|könntest) du (mir )?(die|meine|eine) frist (aus|be)rechnen"""),
        rx("""^wann (endet|läuft) (die|meine) frist( ab)?$"""),
        rx("""\bfristberechnung\b"""),
    )
    private val UNTIL_WHEN = rx("""^bis wann (muss|kann|darf) ich .*\b(REMEDY)\b.*\b(einbringen|erheben|abgeben|einreichen|schicken|machen|einlegen)$""")
    private val FIXED = listOf(
        rx("""^(ich habe|ich hab) (eine|die) frist bis (zum |am )?(.{3,40})$"""),
        rx("""^die frist (für (.{1,40}) )?(endet|läuft) am (.{3,40}?)( ab)?$"""),
    )

    private const val REMEDY = """revisionsrekursbeantwortung|berufungsbeantwortung|rekursbeantwortung|revisionsbeantwortung|""" +
        """klagebeantwortung|revisionsrekurs|berufung|rekurs|revision|einspruch|widerspruch|beschwerde|vorstellung|""" +
        """stellungnahme|äußerung|einwendungen|rechtsmittel"""
    private val REMEDY_RX = rx("""\b($REMEDY)\b""")

    private val COURT = rx("""\b(gericht|bezirksgericht|landesgericht|oberlandesgericht|beschluss|urteil|zahlungsbefehl|ladung|klage|""" +
        """rsa|rsb|justizonline|richter|außerstreit|zivilprozess|arbeits- und sozialgericht|arbeitsgericht|sozialgericht|""" +
        """handelsgericht|exekutionsgericht)""")
    private val CIVIL = rx("""\b(zahlungsbefehl|klage|zivilprozess|zivilverfahren|mahnverfahren)\b""")
    private val NONCONTENTIOUS = rx("""\b(außerstreit\p{L}*|pflegschaft\p{L}*|verlassenschaft\p{L}*|obsorge\p{L}*)\b""")
    private val AUTHORITY = rx("""\b(bescheid|strafverfügung|straferkenntnis|behörde|bh|bezirkshauptmannschaft|magistrat|gemeinde|amt|""" +
        """landespolizeidirektion|polizei)\b""")
    // G3: tax matters (BAO), criminal matters (StPO), VwGH and VfGH – also as part of a longer word („Einkommensteuer-
    // bescheid“, „Landesgericht für Strafsachen“). Administrative penal matters („Strafverfügung“, „Straferkenntnis“,
    // „Verwaltungsstrafverfahren“) stay: they follow the AVG.
    private val OUT_OF_SCOPE = rx("""\b(finanzamt\p{L}*|finanzämter\p{L}*|zollamt\p{L}*|bundesfinanzgericht\p{L}*|bfg|""" +
        """abgabe(n|bescheid)\p{L}*|\p{L}*steuer\p{L}*|staatsanw\p{L}*|strafsachen?|strafgericht\p{L}*|strafverfahren\p{L}*|""" +
        """strafantrag\p{L}*|strafprozess\p{L}*|strafverteidig\p{L}*|strafbezirksgericht\p{L}*|anklage\p{L}*|""" +
        """vwgh|verwaltungsgerichtshof\p{L}*|vfgh|verfassungsgerichtshof\p{L}*|revision an den)\b""")
    // § 222 Abs 2 ZPO (NOR40124564): matters in which the summer and Christmas periods do not suspend the time limit; and
    // the proceedings in which § 222 ZPO does not apply at all: § 39 Abs 4 ASGG (NOR40124905, labour and social
    // matters), § 78 Abs 2 Z 3 EO (NOR40233593, execution), § 254 Abs 1 Z 4 IO (NOR40254170, insolvency).
    private val EXCEPTION = rx("""\b(unterhalt\p{L}*|einstweilige[nr]? verfügung\p{L}*|verfahrenshilfe\p{L}*|versäumungsurteil|""" +
        """anerkenntnisurteil|besitzstörung\p{L}*|besitzstörungs\p{L}*|wechsel(streit|klage|zahlungsauftrag)\p{L}*|""" +
        """beweissicherung\p{L}*|sicherung von beweisen|wiedereinsetzung\p{L}*|ablehnung\p{L}*|angefangenen baues|""" +
        """oppositionsklage|impugnationsklage|exszindierungsklage|""" +
        """arbeits- und sozialgericht\p{L}*|arbeitsgericht\p{L}*|sozialgericht\p{L}*|arbeitsrechtssache\p{L}*|""" +
        """sozialrechtssache\p{L}*|exekution\p{L}*|insolvenz\p{L}*|konkurs\p{L}*|privatkonkurs\p{L}*|""" +
        """schuldenregulierung\p{L}*|sanierungsverfahren\p{L}*|zahlungsplan\p{L}*|abschöpfung\p{L}*)\b""")
    private val ABSENT = rx("""\b(nicht (zu ?hause|daheim)|urlaub|verreist|im (spital|krankenhaus))\b""")

    private val DEPOSITED = rx("""\b(hinterlegt|gelbe[nr]? zettel|abgeholt|geholt|post(amt|filiale|partner)|abholbereit|abholbar|""" +
        """hinterlegungsanzeige|hinterlegung)\b""")
    private val ELECTRONIC = rx("""\b(elektronisch|justizonline|erv|postkorb|online|e-?mail|digital|app)\b""")
    private val PLAIN_MAIL = rx("""\b((einfach|normal) (im|in den) (post|brief)kasten|ohne (unterschrift|rückschein)|normale[rn]? brief)\b""")
    private val PERSONAL = rx("""\b(persönlich|übernommen|unterschrieben|in die hand|selbst entgegengenommen|jemand (von uns|im haushalt)|""" +
        """vom briefträger|von der briefträgerin|vom postler)\b""")
    private val UNKNOWN = rx("""\b(weiß (ich )?nicht|weiß ich nimmer|keine ahnung|unsicher|kann mich nicht erinnern)\b""")
    private val PICKED_UP = rx("""\b(abgeholt|geholt)\b""")
    private val NOT_PICKED_UP = rx("""\b(?:nicht|nie|noch nicht|noch nie)\s+(?:\p{L}+\s+){0,2}?(?:abgeholt|geholt)\b""")
    // § 17 Abs 3 ZustG (NOR40096031): the first day of the pick-up period – „abholbereit ab Montag“, „ab Montag“, „liegt
    // seit Montag“. A bare „seit“ is no start („ich habe seit gestern einen gelben Zettel“ is the day it was found).
    private val PERIOD_START = rx("""\b(?:(?:abholbereit|abholbar|bereit|hinterlegt|liegt|liegen)\s+(?:ab|seit)|ab)\s+""" +
        """(?:dem |den )?([^,;]{2,40})""")
    private val DAY = SpokenDates.DAY_EXPRESSION
    // The day of the deposit or of the slip: never after the first day of the pick-up period.
    private val DEPOSIT_DAY = rx("""\b(?:hinterlegt (?:am|vom)|hinterlegung (?:am|vom)|zettel vom)\s+(?:dem |den )?""" +
        """(?:letzten |vorigen |vergangenen )?(?:$DAY)""")
    // § 26 Abs 2 ZustG (NOR40096041): served on the third Werktag after the hand-over to the post – the date of the letter
    // at the earliest („Brief vom 14. Dezember“, „datiert mit 14.12.“). The day it lay in the letterbox is later.
    private val LETTER_DATE = rx("""\b(?:vom|datiert(?: mit| am| vom| auf)?|datum(?: ist)?(?: der)?)\s+(?:dem |den )?""" +
        """(?:letzten |vorigen |vergangenen )?(?:$DAY)""")
    // § 35 Abs 5 and 6 ZustG (NOR40211388): served when fetched, at the latest the first Werktag after the notification –
    // the day an electronic letter was opened can be later than both.
    private val OPENED = rx("""\b(geöffnet|aufgemacht|abgerufen|angeschaut|gelesen|heruntergeladen|runtergeladen)\b""")

    private val ARTICLE = rx("""^(der|die|das|den|dem|meine[nmr]?|mein|eine[nmr]?|ein)\s+""")
    private val PREPOSITION = rx("""^(?:(?:an|ans|am|zu|dass)\b|daran\b,?(?: dass\b| zu\b)?)?\s*(.+)$""")
    private val THAT = rx("""^(?:daran\b,?\s*(?:dass\b|zu\b)?|dass\b)\s*(.+)$""")

    /** The wish of [text], or null. */
    fun parse(text: String, assistantName: String? = null): DueWish? {
        if (text.length > MAX_CHARS) return null
        val spoken = OwnerAppLookupIntent.stripAddress(text.trim(), assistantName).replace(Regex("\\s+"), " ").trim()
        if (spoken.isEmpty()) return null
        val question = spoken.endsWith("?")
        val s = spoken.trimEnd('.', '!', '?', ' ').trim()
        if (s.length < 3) return null
        val lower = s.lowercase(Locale.GERMAN)
        if (REFUSE.any { it.containsMatchIn(s) }) return null
        if (KNOWLEDGE.containsMatchIn(s) && !LIST_DUE.matches(s)) return null

        list(s)?.let { return it }
        keep(s)?.let { return it }
        remind(s)?.let { return it }
        note(s, question)?.let { return it }
        fixed(s)?.let { return it }
        deadline(s, question, lower)?.let { return it }
        return null
    }

    private fun list(s: String): DueWish? {
        if (LIST_DEADLINES.matches(s)) return DueWish.ListAll(DueFilter.DEADLINES)
        LIST_SHOW.matchEntire(s)?.let { m ->
            val words = (m.groupValues[4] + " " + m.groupValues[6]).lowercase(Locale.GERMAN)
            val filter = when {
                "fristen" in words && "vorhaben" in words -> DueFilter.ALL
                "fristen" in words -> DueFilter.DEADLINES
                else -> DueFilter.PLANS
            }
            return DueWish.ListAll(filter)
        }
        if (LIST_PLANS.matches(s)) return DueWish.ListAll(DueFilter.PLANS)
        if (LIST_DUE.matches(s)) return DueWish.ListAll(DueFilter.ALL)
        HOW_LONG.matchEntire(s)?.let { return DueWish.ListAll(DueFilter.ALL, ref(it.groupValues[3])) }
        EXPLAIN.forEach { rx -> rx.matchEntire(s)?.let { m ->
            return DueWish.Explain(m.groupValues.getOrNull(3)?.takeIf { it.isNotBlank() && rx === EXPLAIN[1] }?.let(::ref))
        } }
        CALENDAR.forEach { rx -> rx.matchEntire(s)?.let { m -> return DueWish.CalendarCheck(ref(m.groupValues.last { it.isNotBlank() })) } }
        return null
    }

    private fun keep(s: String): DueWish? {
        DONE_DEADLINE.matchEntire(s)?.let { return DueWish.Done(ref(it.groupValues[4]), DueKind.DEADLINE) }
        DONE_PLAN.matchEntire(s)?.let { return DueWish.Done(ref(it.groupValues[2]), DueKind.PLAN) }
        DONE_PLAIN.matchEntire(s)?.let { return DueWish.Done(ref(it.groupValues[1])) }
        TICK.matchEntire(s)?.let { return DueWish.Done(ref(it.groupValues[2])) }
        MOVE.matchEntire(s)?.let { m ->
            val kind = if (m.groupValues[2].lowercase(Locale.GERMAN).startsWith("die frist")) DueKind.DEADLINE else DueKind.PLAN
            return DueWish.Move(ref(m.groupValues[3]), m.groupValues[4], kind)
        }
        DELETE_ALL.matchEntire(s)?.let { m ->
            val words = m.groupValues[2].lowercase(Locale.GERMAN)
            return DueWish.DeleteAll(when {
                "fristen" in words && "vorhaben" in words -> DueFilter.ALL
                "fristen" in words -> DueFilter.DEADLINES
                else -> DueFilter.PLANS
            })
        }
        DELETE.matchEntire(s)?.let { m ->
            val kind = if (m.groupValues[2].lowercase(Locale.GERMAN).contains("frist")) DueKind.DEADLINE else DueKind.PLAN
            return DueWish.Delete(ref(m.groupValues[3]), kind)
        }
        RECALC.matchEntire(s)?.let { m -> return DueWish.Recalc(m.groupValues[1].trim().takeIf { it.isNotEmpty() }?.let(::ref)) }
        return null
    }

    /**
     * „Erinnere mich …“ and „Kannst du mich … erinnern?“; recurring ones become [DueWish.Recurring], minutes and hours
     * [DueWish.Soon]. A condition, a look back or a second day is no reminder of this area (see [FILLERS]).
     */
    private fun remind(s: String): DueWish? {
        val rest = REMIND.matchEntire(s)?.groupValues?.get(4)
            ?: REMIND_QUESTION.matchEntire(s)?.groupValues?.get(3)?.let { " $it" }
            ?: REMIND_QUESTION_THAT.matchEntire(s)?.let { m -> " " + m.groupValues[3] + " daran, " + m.groupValues[6] }
            ?: return null
        if (CONDITION.containsMatchIn(rest) || PAST.containsMatchIn(rest)) return null
        if (AND.split(rest).count { SpokenDates.containsTime(it) } > 1) return null
        val recurring = RECURRING.containsMatchIn(s)
        if (!recurring && !SpokenDates.containsTime(rest) && SHORT_TERM.containsMatchIn(rest)) {
            return what(SHORT_TERM.replace(rest, " "))?.let { DueWish.Soon(it) }
        }
        val what = what(rest) ?: return null
        if (recurring) {
            val cadence = when {
                SHORT_CADENCE.containsMatchIn(s) -> DueCadence.SHORT
                DAILY.containsMatchIn(s) -> DueCadence.DAILY
                MONTHLY.containsMatchIn(s) -> DueCadence.MONTHLY
                YEARLY.containsMatchIn(s) -> DueCadence.YEARLY
                else -> DueCadence.WEEKLY
            }
            return DueWish.Recurring(what, s, cadence, SpokenDates.weekdayAfterEvery(s))
        }
        return DueWish.Remind(what, s.takeIf { SpokenDates.containsTime(rest) })
    }

    /**
     * The „was“ of a reminder: after „an“, „ans“, „daran, (dass|zu)“, „, dass“ or „,“, time words, fillers and a vague
     * time taken out; null for a negated reminder, one bound to a place, a bare word or a second order.
     */
    private fun what(rest: String): String? {
        var withoutTime = SpokenDates.withoutTimes(rest).trim().trimStart(',').trim()
        withoutTime = FILLERS.replace(withoutTime, "")
        if (NEGATED.containsMatchIn(withoutTime)) return null
        withoutTime = FILLERS.replace(VAGUE_LEAD.replace(withoutTime, ""), "").trim().trimStart(',').trim()
        if (PLACE_LEAD.containsMatchIn(withoutTime)) return null
        // The word must end after the preposition: „an“ of „Anna anzurufen“ is no preposition.
        val m = PREPOSITION.matchEntire(withoutTime) ?: return null
        var what = m.groupValues[1].trim().trimStart(',').trim().trimEnd(',', ' ')
        // „daran, dass …“ after the time („Erinnere mich morgen daran, dass …“).
        THAT.matchEntire(what)?.let { what = it.groupValues[1] }
        if (what.lowercase(Locale.GERMAN).startsWith("ans ")) what = what.substring(4)
        what = DueText.sanitize(what).trim()
        if (what.count(Char::isLetter) < 2 || FUNCTION_ONLY.matches(what) || NEGATED.containsMatchIn(what)) return null
        if (LOOK_BACK.containsMatchIn(what) || SECOND_ORDER.containsMatchIn(what)) return null
        return what.take(80).trim()
    }

    private fun note(s: String, question: Boolean): DueWish? {
        if (question || NOT_A_NOTE.containsMatchIn(s)) return null
        val day = SpokenDates.DAY_EXPRESSION
        Regex(NOTE_SENTENCE.pattern.replace("DAY", day)).matchEntire(s)?.let { m ->
            val what = DueText.sanitize(m.groupValues.last()).trim()
            if (NEGATED.containsMatchIn(what)) return null
            if (what.count(Char::isLetter) >= 2) return DueWish.NoteDue(what.take(80).trim(), m.groupValues[4])
        }
        Regex(NOTE_FRONT.pattern.replace("DAY", day)).matchEntire(s)?.let { m ->
            val what = DueText.sanitize(m.groupValues.last()).trim()
            if (NEGATED.containsMatchIn(what)) return null
            if (what.count(Char::isLetter) >= 2) return DueWish.NoteDue(what.take(80).trim(), m.groupValues[1])
        }
        return null
    }

    private fun fixed(s: String): DueWish? {
        FIXED[0].matchEntire(s)?.let { m ->
            if (SpokenDates.containsDate(m.groupValues[4])) return DueWish.FixedDeadline(m.groupValues[4], "Frist")
        }
        FIXED[1].matchEntire(s)?.let { m ->
            if (!SpokenDates.containsDate(m.groupValues[4])) return null
            val title = m.groupValues[2].trim().takeIf { it.isNotEmpty() }?.let { DueText.sanitize(ref(it)).take(60) } ?: "Frist"
            return DueWish.FixedDeadline(m.groupValues[4], title)
        }
        return null
    }

    private fun deadline(s: String, question: Boolean, lower: String): DueWish? {
        val compute = COMPUTE.any { it.containsMatchIn(s) } ||
            Regex(UNTIL_WHEN.pattern.replace("REMEDY", de(REMEDY))).matches(s)
        val remedyAndLength = REMEDY_RX.containsMatchIn(s) && SpokenDates.length(s) != null
        val paper = PAPER.containsMatchIn(s) && EVENT.containsMatchIn(s)
        if (!compute && !remedyAndLength && !paper) return null
        if (!compute && (ORDER_START.containsMatchIn(s) || noLetter(s))) return null
        val asks = question || QUESTION_START.containsMatchIn(s)
        if (asks && !compute && !QUESTION_OK.containsMatchIn(s)) return null
        if (lower.startsWith("in ") && !paper && !compute && REMEDY_RX.find(s)?.range?.first?.let { it > 30 } == true) return null
        return DueWish.NewDeadline(facts(s))
    }

    /** „Ich habe keinen Beschluss bekommen“, „Mir wurde nie ein Urteil zugestellt“: the letter did not come. */
    private fun noLetter(s: String): Boolean {
        val first = PAPER.find(s) ?: return false
        return NO_BEFORE.containsMatchIn(s.substring(0, first.range.first)) || NOT_RECEIVED.containsMatchIn(s)
    }

    /** Every fact of a deadline sentence or of an answer to one of the lane's questions. */
    fun facts(text: String): DueFacts {
        val s = text.take(MAX_CHARS)
        // „noch nicht abgeholt“ is no fetching: the pick-up period may still lie ahead (§ 17 Abs 3 ZustG).
        val pickedUp = PICKED_UP.containsMatchIn(NOT_PICKED_UP.replace(s, " "))
        val delivery = when {
            PLAIN_MAIL.containsMatchIn(s) -> DueDelivery.PLAIN_MAIL
            DEPOSITED.containsMatchIn(s) -> DueDelivery.DEPOSITED
            ELECTRONIC.containsMatchIn(s) -> DueDelivery.ELECTRONIC
            PERSONAL.containsMatchIn(s) -> DueDelivery.PERSONAL
            else -> null
        }
        val unknown = UNKNOWN.containsMatchIn(s)
        val remedyMatch = REMEDY_RX.find(s)
        val remedyWord = remedyMatch?.value?.lowercase(Locale.GERMAN)?.replace("ae", "ä")
        val remedy = when {
            remedyWord == null -> null
            remedyWord == "rechtsmittel" -> DueRemedy.UNSURE
            remedyWord == "klagebeantwortung" -> DueRemedy.OTHER
            remedyWord.startsWith("berufung") || remedyWord.startsWith("rekurs") || remedyWord.startsWith("revision") -> DueRemedy.APPEAL_LIKE
            else -> DueRemedy.OTHER
        }
        val court = COURT.containsMatchIn(s)
        val authorityPaper = AUTHORITY.containsMatchIn(s)
        val authority = when {
            NONCONTENTIOUS.containsMatchIn(s) && !authorityPaper -> DueAuthority.COURT_NONCONTENTIOUS
            CIVIL.containsMatchIn(s) && !authorityPaper -> DueAuthority.COURT_CIVIL
            court && !authorityPaper -> DueAuthority.COURT_UNSURE
            authorityPaper && !court -> DueAuthority.AUTHORITY
            else -> DueAuthority.UNSURE
        }
        return DueFacts(
            delivery = delivery,
            deliveryUnknown = unknown && delivery == null,
            dayText = dayText(s, delivery),
            dayUnknown = unknown,
            pickedUp = pickedUp,
            authority = authority,
            length = SpokenDates.length(s),
            remedy = remedy,
            remedyName = remedyMatch?.value?.let(::title),
            exception = if (EXCEPTION.containsMatchIn(s)) true else null,
            outOfScope = OUT_OF_SCOPE.containsMatchIn(s),
            absent = ABSENT.containsMatchIn(s),
        )
    }

    /**
     * The part of [s] that names the day the law counts from for [delivery], or null – then the lane asks. A day of
     * finding, fetching or opening comes after the day of service; counted from it, the last day would come too late:
     * - deposited: only the start of the pick-up period or the day of the deposit (§ 17 Abs 3 ZustG), never the day
     *   of fetching;
     * - letterbox: only the date of the letter (§ 26 Abs 2 ZustG), never the day it was found;
     * - electronic: not when the sentence names the day it was opened (§ 35 Abs 5 and 6 ZustG);
     * - handed over, or the way is not known yet: the sentence as it is (read again once the way is known).
     */
    fun dayText(s: String, delivery: DueDelivery?): String? {
        if (!SpokenDates.containsDay(s)) return null
        fun first(vararg patterns: Regex): String? = patterns.asSequence().flatMap { it.findAll(s) }.map { it.value }
            .firstOrNull { SpokenDates.containsDay(it) && !PICKED_UP.containsMatchIn(it) }
        return when (delivery) {
            DueDelivery.DEPOSITED -> first(PERIOD_START, DEPOSIT_DAY)
            DueDelivery.PLAIN_MAIL -> first(LETTER_DATE)
            DueDelivery.ELECTRONIC -> s.takeUnless { OPENED.containsMatchIn(it) }
            DueDelivery.PERSONAL, null -> s
        }
    }

    /** „Rekurs“, „Berufung“, „Stellungnahme“ – the remedy as the title of the entry. */
    private fun title(word: String): String {
        val w = word.lowercase(Locale.GERMAN).replace("ae", "ä")
        return w.replaceFirstChar { it.titlecase(Locale.GERMAN) }
    }

    /** A reference to an entry, without its article („der Rekurs“ → „Rekurs“). */
    fun ref(text: String): String {
        var r = DueText.sanitize(text).trim().trimEnd('?', '.', '!', ' ')
        repeat(2) { r = ARTICLE.replace(r, "") }
        return r.trim()
    }
}
