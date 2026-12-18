package at.heinz.deviceai.duewatch

import at.heinz.deviceai.cognitive.OwnerSuggestion
import at.heinz.deviceai.cognitive.OwnerSuggestionKind
import at.heinz.deviceai.duewatch.law.AustrianDeadlines
import at.heinz.deviceai.duewatch.law.DueAuthority
import at.heinz.deviceai.duewatch.law.DueDelivery
import at.heinz.deviceai.duewatch.law.DueLaterKind
import at.heinz.deviceai.duewatch.law.DueResult
import at.heinz.deviceai.duewatch.law.DueStepPart
import java.time.LocalDate
import java.time.LocalTime
import java.time.temporal.ChronoUnit
import java.util.Locale

/**
 * Every sentence and display of the area waechter. Displays are written in the stage's own language
 * (`[[D2 zahl | …]]`, `[[TAFEL | …]]`, `[[D3 zeitachse | …]]`), each on a line of its own and never before the first
 * sentence, within the stage's limits: at most three per answer, titles ≤ 48, a number ≤ 16 and its label ≤ 90, a
 * time line ≤ 5 points, the board ≤ 8 lines of ≤ 160 characters and a body ≤ 600 characters.
 */
internal object DueText {
    private val STAGE_SEPARATORS = Regex("[|\\[\\];=\\r\\n\\t]")

    /** The owner's words without the stage's separators `| [ ] ; =` and without line breaks. */
    fun sanitize(words: String): String = words.replace(STAGE_SEPARATORS, " ").replace(Regex("\\s+"), " ").trim()

    // § 10 of the specification: the honest limits.
    const val G1 = "Ich rechne nach den allgemeinen Fristregeln von ZPO, Außerstreitgesetz und AVG, Stand 18. Dezember " +
        "2026. Das ist keine Rechtsberatung – im Zweifel gilt, was in der Rechtsmittelbelehrung steht."
    const val G2 = "Wie lange die Frist ist, steht in der Rechtsmittelbelehrung am Ende des Schreibens. Die Länge rate ich " +
        "nie – sag sie mir, dann rechne ich."
    const val G3 = "Für Steuer-, Straf-, Verwaltungsgerichtshof- und Verfassungsgerichtshof-Sachen rechne ich nicht: Dort " +
        "gelten eigene Regeln, die ich nicht geprüft habe."
    const val G4 = "Wenn du in der Zeit der Zustellung nicht zu Hause warst, gilt etwas anderes. Das rechne ich nicht – im " +
        "Zweifel zählt der erste Abholtag."
    const val G5 = "Ob die Weihnachts- oder Sommerhemmung gilt, hängt von der Verfahrensart ab. Wenn das nicht sicher ist, " +
        "nenne ich dir den früheren Tag."
    /** The greeting names due entries only when the initiative stands on „Aktiv“ – the sentence says so. */
    const val REMIND_LIMIT = "Erinnern kann ich dich nur, wenn du mit mir sprichst: im Briefing und, wenn meine " +
        "Eigeninitiative auf Aktiv steht, beim Begrüßen."
    const val G6 = REMIND_LIMIT + " Wenn du willst, trag ich es in deinen Kalender ein – der meldet sich auch, wenn ich " +
        "zu bin."
    const val G7 = "Wann der Kalender bei einem ganztägigen Eintrag erinnert, stellt dein Kalender selbst ein."
    const val G8 = "Ohne den Zustelltag rechne ich nicht – ein falscher Tag wäre gefährlicher als keiner."
    const val G9 = "Eine gesetzliche Frist verschiebe ich nicht. Wenn ein Datum falsch war, sag: Rechne die Frist neu."
    const val G10 = "Kalendereinträge lösche ich nicht – die bleiben, bis du sie im Kalender löschst."
    fun g11(day: Int, month: String): String = "Den $day. $month gibt es nicht – welchen Tag meinst du?"
    const val G12 = "Meine Fristenliste lässt sich nicht lesen. Ich habe sie nicht überschrieben – sag mir Bescheid, dann " +
        "schauen wir sie gemeinsam an."
    const val G13 = "Meine Fristregeln haben den Stand 18. Dezember 2026 – prüf im RIS, ob sich etwas geändert hat."
    const val G14 = "Den Rechenweg habe ich nur für Fristen, die ich selbst berechnet habe."

    /** From the day after this, [G13] follows every result. */
    val G13_AFTER: LocalDate = LocalDate.of(2028, 6, 18)

    const val NO_ADVICE = "Das ist keine Rechtsberatung – im Zweifel gilt die Rechtsmittelbelehrung."
    const val NO_ADVICE_SHOWN = "keine Rechtsberatung"
    const val RULES_SHOWN = "Rechtsstand 18.12.2026"

    /**
     * How a submission reaches its place in time: § 89 Abs 1 GOG (NOR40243585) and § 33 Abs 3 AVG (NOR40254631) do not
     * count the days of the post; § 89d Abs 1 GOG (NOR40137951): electronically to a court it counts once it has fully
     * arrived.
     */
    const val POST = "Zur Post gebracht genügt am letzten Tag – die Tage des Postlaufs zählen nicht (§ 89 Abs 1 GOG, " +
        "§ 33 Abs 3 AVG). Elektronisch bei Gericht zählt, wann es vollständig eingelangt ist (§ 89d Abs 1 GOG)."

    /**
     * A fixed day of a letter may be no procedural deadline at all (a payment, a deadline of a contract): the post does
     * not count only for procedural deadlines before a court (§ 89 Abs 1 GOG) or an authority (§ 33 Abs 3 AVG).
     */
    const val POST_FIXED = "Nur bei einer Verfahrensfrist gegenüber Gericht oder Behörde zählen die Tage des Postlaufs " +
        "nicht (§ 89 Abs 1 GOG, § 33 Abs 3 AVG) – für Zahlungen und andere Fristen gilt das nicht."

    /**
     * Where the suspension never applies: § 222 Abs 1 ZPO (NOR40124564) names only appeal proceedings; § 39 Abs 4 ASGG
     * (NOR40124905), § 78 Abs 2 Z 3 EO (NOR40233593) and § 254 Abs 1 Z 4 IO (NOR40254170) exclude it.
     */
    const val HEMMUNG_ONLY = "Die Hemmung gilt nur für Berufung, Rekurs, Revision und Revisionsrekurs samt Beantwortung – " +
        "nie beim Arbeits- und Sozialgericht, in Exekution oder Insolvenz."

    // § 4 A: the questions of a deadline case, at most three, each only when the fact is missing.
    const val ASK_DELIVERY = "Wie kam es zu dir: persönlich übernommen, hinterlegt mit gelbem Zettel, einfach im " +
        "Postkasten oder elektronisch?"
    const val ASK_LENGTH = "Was steht in der Rechtsmittelbelehrung – welches Rechtsmittel und wie lange?"
    const val UNKNOWN_EXPLAINED = "Bei einem gelben Zettel zählt der erste Abholtag, bei persönlicher Übergabe der Tag " +
        "der Übergabe – das steht auf dem Kuvert oder dem Zettel."
    const val AFTER_PICKUP = "Wenn du es hast, sag mir, was in der Rechtsmittelbelehrung steht, zum Beispiel: Rekurs, " +
        "vierzehn Tage."

    fun askDay(delivery: DueDelivery): String = when (delivery) {
        // § 16 Abs 1 ZustG (NOR40096030): handed to an adult of the household, it is served that day.
        DueDelivery.PERSONAL -> "An welchem Tag wurde es übergeben – dir oder jemandem aus deinem Haushalt?"
        DueDelivery.DEPOSITED -> "Ab welchem Tag war es abholbereit? Das steht auf dem gelben Zettel – nicht der Tag, " +
            "an dem du es geholt hast."
        DueDelivery.PLAIN_MAIL -> "Welches Datum steht auf dem Schreiben?"
        DueDelivery.ELECTRONIC -> "An welchem Tag kam das Schreiben oder die erste Verständigung an – nicht, wann du es " +
            "geöffnet hast?"
    }

    /** § 4 A.2: the key hint for a yellow slip – the first day of the pick-up period is the day of service. */
    fun pickupHint(first: LocalDate, today: LocalDate, offerPickup: Boolean): String {
        val hint = "Wichtig: Zugestellt ist es schon am ersten Abholtag, " + SpokenDates.spoken(first, today) +
            " – auch wenn du es später abholst. Ab da läuft die Frist."
        return if (offerPickup) "$hint Soll ich mir das Abholen für ${dayWord(first, today)} merken?" else "$hint $AFTER_PICKUP"
    }

    /** „Montag“ within the coming week, else „den 4. Jänner“. */
    fun dayWord(date: LocalDate, today: LocalDate): String {
        val days = ChronoUnit.DAYS.between(today, date)
        return when (days) {
            0L -> "heute"
            1L -> "morgen"
            in 2L..6L -> SpokenDates.weekdayName(date)
            else -> "den " + SpokenDates.dayAndMonth(date)
        }
    }

    fun pickupTitle(authority: DueAuthority): String = when (authority) {
        DueAuthority.COURT_CIVIL, DueAuthority.COURT_NONCONTENTIOUS, DueAuthority.COURT_UNSURE -> "Gerichtsschreiben abholen"
        DueAuthority.AUTHORITY -> "Behördenschreiben abholen"
        DueAuthority.UNSURE -> "Schreiben abholen"
    }

    // § 4 A.5: the result.

    /**
     * The spoken result with its displays: the earliest safe day, at most one later day with its condition, the board
     * with the calculation, the hint that this is no legal advice (spoken on [firstOfSession], shown always) and the
     * question about the calendar – or [closing] instead of it (the list is full, nothing was stored). A last day that
     * has passed gets sentence J and no calendar question.
     */
    fun result(r: DueResult, delivery: DueDelivery, today: LocalDate, firstOfSession: Boolean, closing: String? = null): String {
        val days = ChronoUnit.DAYS.between(today, r.lastDay)
        val vorfrist = AustrianDeadlines.vorfrist(r.lastDay, today)
        val displays = displays(r, delivery, today, vorfrist)
        val lines = ArrayList<String>()
        if (days < 0) {
            // Every display stands before a sentence of its own, so the voice brings it (none waits for the end).
            lines += "Nach meiner Rechnung war der letzte Tag schon am " + SpokenDates.spoken(r.lastDay, today) +
                ". Prüf bitte das Datum – vielleicht habe ich es falsch verstanden."
            lines += displays[0]
            lines += "Ob noch etwas geht, kann dir nur ein Anwalt oder die Stelle sagen, die das Schreiben geschickt hat."
            lines += displays[1]
            lines += displays[2]
            val tail = ArrayList<String>()
            tail += "Den Rechenweg siehst du auf der Tafel."
            if (firstOfSession) tail += NO_ADVICE
            if (today.isAfter(G13_AFTER)) tail += G13
            lines += tail.joinToString(" ")
            return lines.joinToString("\n")
        }
        lines += "Dein letzter sicherer Tag ist " + lastDayWords(r.lastDay, today) + "."
        lines += displays[0]
        later(r, today)?.let { lines += it }
        lines += displays[1]
        lines += "Den Rechenweg siehst du auf der Tafel."
        lines += displays[2]
        val tail = ArrayList<String>()
        if (firstOfSession) tail += NO_ADVICE
        if (today.isAfter(G13_AFTER)) tail += G13
        tail += closing ?: askCalendar(r.lastDay)
        lines += tail.joinToString(" ")
        return lines.joinToString("\n")
    }

    /** „Soll ich den 4. Jänner in deinen Kalender eintragen?“ */
    fun askCalendar(day: LocalDate): String = "Soll ich den ${SpokenDates.dayAndMonth(day)} in deinen Kalender eintragen?"

    /** Before a result that joins the facts said earlier in this conversation. */
    const val JOINED = "Zum Schreiben von vorhin: "

    /** § 5.4 Nr 5 (F3, § 125 Abs 3 ZPO): a fixed day is taken as it is, never moved; shown as „fester Tag laut Schreiben“. */
    fun fixedNoted(e: DueEntry, today: LocalDate, closing: String? = null): String {
        val days = ChronoUnit.DAYS.between(today, e.due)
        val lines = ArrayList<String>()
        lines += "Notiert: " + named(e) + " bis " + SpokenDates.spoken(e.due, today) + " – " + SpokenDates.distance(e.due, today) + "."
        lines += stat("Letzter Tag", daysValue(days), "fester Tag laut Schreiben, " + SpokenDates.short(e.due))
        lines += "Den Tag nehme ich, wie er im Schreiben steht – verschoben oder gerechnet habe ich nichts. " +
            (closing ?: askCalendar(e.due))
        return lines.joinToString("\n")
    }

    /** The day of service cannot lie ahead (except the first day of a pick-up period). */
    fun dayAhead(date: LocalDate, today: LocalDate, delivery: DueDelivery): String =
        SpokenDates.spoken(date, today) + " liegt noch vor uns. " + askDay(delivery)

    const val CASE_DROPPED = "Gut, dann rechne ich jetzt nicht."
    const val GONE = "Den Eintrag finde ich nicht mehr in meiner Liste."
    const val DROPPED = "Gut, dann lasse ich es."
    const val NOT_SAVED = "Speichern ging gerade nicht – in meiner Liste steht es nicht. Versuch es bitte gleich noch einmal."
    /** A change of the list (done, deleted, moved, recalculated) that could not be written: the list is as it was. */
    const val NOT_CHANGED = "Speichern ging gerade nicht – meine Liste ist unverändert. Versuch es bitte gleich noch einmal."
    const val NO_VORFRIST = "Gut, kein Vorfrist-Eintrag."

    /** „Rechne die Frist neu“: the questions again; the new result replaces the old entry. */
    fun recalcStart(e: DueEntry): String = "Gut, ich rechne die " + named(e) + " neu. " + ASK_DELIVERY

    /** The old entry was replaced; its calendar entry stays where it is. */
    fun replaced(hadCalendar: Boolean): String = "Die alte Rechnung habe ich ersetzt." +
        if (hadCalendar) " Den alten Kalendereintrag lösche ich nicht – den löschst du dort selbst." else ""

    /** „Steht der Rekurs im Kalender?“ when the editor was never opened for it. */
    fun calendarNever(e: DueEntry): String = "Für " + (if (e.kind == DueKind.DEADLINE) "die " + named(e) else "‚${e.title}‘") +
        " habe ich den Kalender noch nicht geöffnet. " +
        (if (e.kind == DueKind.DEADLINE) askCalendar(e.due) else "Soll ich es in deinen Kalender eintragen?")

    /** The pick-up noted after the key hint of a yellow slip. */
    fun pickupNoted(title: String, day: LocalDate, today: LocalDate): String =
        "Notiert: " + planDay(day, null, today) + " – " + title + ". " + AFTER_PICKUP

    /** „Montag, der 4. Jänner – in 17 Tagen“, „heute, Freitag, 18. Dezember“. */
    private fun lastDayWords(day: LocalDate, today: LocalDate): String = when (ChronoUnit.DAYS.between(today, day)) {
        0L -> "heute, " + SpokenDates.spoken(day, today)
        1L -> "morgen, " + SpokenDates.spoken(day, today)
        2L -> "übermorgen, " + SpokenDates.spoken(day, today)
        else -> SpokenDates.spoken(day, today, article = true) + " – " + SpokenDates.distance(day, today)
    }

    /** The one later day, always with its condition and the advice not to rely on it. */
    fun later(r: DueResult, today: LocalDate): String? {
        val later = r.later ?: return null
        val day = SpokenDates.spoken(later, today)
        return when (r.laterKind) {
            DueLaterKind.HEMMUNG -> "Nur wenn es ein Zivilprozess ohne Ausnahme ist, verlängert die ${hemmung(r)} bis $day; " +
                "darauf würde ich mich nicht verlassen. " + HEMMUNG_ONLY
            DueLaterKind.AVG_CHRISTMAS_EVE -> "Nur bei einer Verwaltungsbehörde zählt der 24. Dezember nicht – dann wäre es " +
                "$day; darauf würde ich mich nicht verlassen."
            DueLaterKind.OPENED_LATER -> "Nur wenn du es nicht vor ${SpokenDates.spoken(r.servedLatest, today)} geöffnet " +
                "hast, wäre es $day; darauf würde ich mich nicht verlassen."
            null -> "Nur ${r.laterIf ?: "unter einer Bedingung"} wäre es $day; darauf würde ich mich nicht verlassen."
        }
    }

    /** Which suspension of § 222 ZPO lies between service and the later day. */
    private fun hemmung(r: DueResult): String {
        val end = r.later ?: r.lastDay
        var christmas = false
        var summer = false
        var d = r.served
        while (!d.isAfter(end)) {
            val md = d.monthValue * 100 + d.dayOfMonth
            if (md >= 1224 || md <= 106) christmas = true
            if (md in 715..817) summer = true
            d = d.plusDays(1)
        }
        return when {
            christmas && summer -> "Sommer- und Weihnachtshemmung"
            summer -> "Sommerhemmung"
            else -> "Weihnachtshemmung"
        }
    }

    // § 8: the displays of a result.

    /** The three displays of a result: the number of days, the board and the time line. */
    fun displays(r: DueResult, delivery: DueDelivery, today: LocalDate, vorfrist: LocalDate?): List<String> {
        val days = ChronoUnit.DAYS.between(today, r.lastDay)
        val number = stat("Letzter sicherer Tag", daysValue(days), "bis " + SpokenDates.short(r.lastDay))
        val points = ArrayList<Pair<String, String>>()
        points += SpokenDates.dotted(r.served) to servedLabel(delivery)
        if (vorfrist != null && vorfrist.isAfter(r.served) && vorfrist.isBefore(r.lastDay)) points += SpokenDates.dotted(vorfrist) to "Vorfrist"
        points += SpokenDates.dotted(r.lastDay) to "letzter Tag"
        r.later?.let { points += SpokenDates.dotted(it) to laterLabel(r.laterKind) }
        return listOf(number, board(tafelLines(r)), timeline("Fristverlauf", points))
    }

    private fun servedLabel(delivery: DueDelivery): String = when (delivery) {
        DueDelivery.PERSONAL -> "übernommen"
        DueDelivery.DEPOSITED, DueDelivery.PLAIN_MAIL -> "zugestellt"
        DueDelivery.ELECTRONIC -> "eingelangt"
    }

    private fun laterLabel(kind: DueLaterKind?): String = when (kind) {
        DueLaterKind.HEMMUNG -> "nur mit Hemmung"
        DueLaterKind.AVG_CHRISTMAS_EVE -> "nur bei Behörde"
        DueLaterKind.OPENED_LATER -> "nur ungeöffnet"
        null -> "nur mit Bedingung"
    }

    /** „17 Tage“, „1 Tag“, „heute“, „vorbei“. */
    fun daysValue(days: Long): String = when {
        days < 0 -> "vorbei"
        days == 0L -> "heute"
        days == 1L -> "1 Tag"
        else -> "$days Tage"
    }

    const val BOARD_TITLE = "So habe ich gerechnet · keine Rechtsberatung"
    const val MAX_BOARD_LINES = 8
    const val MAX_LINE = 160
    const val MAX_BODY = 600

    /**
     * The lines of the board of a result: headings (#), the steps with their sources and the arithmetic (=). Within
     * the stage's limits; the headings go first when there is no room.
     */
    fun tafelLines(r: DueResult): List<String> {
        val withHeads = ArrayList<String>()
        for (part in DueStepPart.entries) {
            val steps = r.steps.filter { it.part == part }
            if (steps.isEmpty()) continue
            withHeads += "#" + when (part) {
                DueStepPart.SERVICE -> "Zustellung"
                DueStepPart.LENGTH -> "Frist"
                DueStepPart.RESULT -> "Ergebnis"
            }
            steps.forEach { step -> withHeads += if (step.formula) "=" + clean(step.text) else clean(step.text) + " (" + clean(step.source) + ")" }
        }
        return fitted(BOARD_TITLE, withHeads)
    }

    /** [lines] within the board's limits: the headings go first, then the longest lines are shortened. */
    private fun fitted(title: String, lines: List<String>): List<String> {
        var fit = lines.map { bounded(clean(it), MAX_LINE) }.filter { it.isNotEmpty() }
        if (fit.size > MAX_BOARD_LINES || bodyOf(title, fit).length > MAX_BODY) fit = fit.filter { !it.startsWith("#") }.ifEmpty { fit }
        fit = fit.take(MAX_BOARD_LINES)
        while (bodyOf(title, fit).length > MAX_BODY) {
            val longest = fit.indices.maxBy { fit[it].length }
            if (fit[longest].length <= 20) break
            fit = fit.mapIndexed { i, line -> if (i == longest) bounded(line, line.length - 10) else line }
        }
        return fit
    }

    /** One line of the board: no separator of the stage inside. */
    private fun clean(text: String): String = text.replace(Regex("[|\\[\\];\\r\\n\\t]"), " ").replace(Regex("\\s+"), " ").trim()

    private fun bounded(text: String, max: Int): String = if (text.length <= max) text else text.take(max - 1).trimEnd() + "…"

    private fun bodyOf(title: String, lines: List<String>): String = " | $title | " + lines.joinToString("; ")

    fun board(lines: List<String>, title: String = BOARD_TITLE): String {
        val head = bounded(clean(title), 48)
        return "[[TAFEL" + bodyOf(head, fitted(head, lines)) + "]]"
    }

    fun stat(title: String, value: String, label: String): String =
        "[[D2 zahl | ${bounded(clean(title), 48)} | ${bounded(clean(value), 16)} | ${bounded(clean(label), 90)}]]"

    fun timeline(title: String, points: List<Pair<String, String>>): String =
        "[[D3 zeitachse | ${bounded(clean(title), 48)} | " + points.take(5).joinToString("; ") { (at, what) ->
            bounded(sanitize(at), 16) + "=" + bounded(sanitize(what), 80)
        } + "]]"

    // § 4 A.6–A.8: the calendar.
    const val CALENDAR_OPEN = "Der Kalender ist offen. Auf Speichern tippst du selbst – eingetragen ist erst dann etwas. " +
        "Sag danach ‚gespeichert‘, dann schau ich nach."
    const val CALENDAR_NO_DEADLINE = "Gut, kein Kalendereintrag. Die Frist bleibt in meiner Liste, ich nenne sie dir im Briefing."
    const val CALENDAR_NO_PLAN = "Gut, kein Kalendereintrag. Es bleibt in meiner Liste."
    /** „Nein“ after the editor was open: whether the owner saved there is not known, so nothing is said about it. */
    const val NOT_LOOKED = "Gut, dann schau ich nicht nach. In meiner Liste steht es so oder so."
    const val CALENDAR_FAILED = "Ich konnte den Kalender nicht öffnen. Es steht trotzdem in meiner Liste."
    const val READ_PERMISSION = "Damit ich nachsehen kann, ob der Eintrag drin ist, brauche ich das Leserecht für den Kalender."
    const val READ_REFUSED = "Ohne Leserecht kann ich nicht prüfen, ob der Eintrag drin ist."
    const val CALENDAR_NOT_FOUND = "Im Kalender finde ich ihn nicht – gespeichert hast du ihn offenbar nicht. In meiner " +
        "Liste steht es trotzdem."
    const val CALENDAR_UNREADABLE = "Den Kalender konnte ich gerade nicht lesen. In meiner Liste steht es trotzdem."

    fun calendarFound(day: LocalDate, time: LocalTime?, today: LocalDate): String =
        "Steht drin: " + SpokenDates.spoken(day, today) + (if (time == null) ", ganztägig." else ", um " + clock(time) + ".")

    fun calendarOtherDay(day: LocalDate, today: LocalDate): String =
        "Der Kalender hat ihn auf " + SpokenDates.spoken(day, today) + " gelegt. Bitte dort richtigstellen."

    fun askVorfrist(day: LocalDate, today: LocalDate): String =
        "Soll ich eine Woche vorher, am " + SpokenDates.spoken(day, today) + ", noch einen Vorfrist-Eintrag machen?"

    /** „9 Uhr“, „9:30 Uhr“. */
    fun clock(time: LocalTime): String = if (time.minute == 0) "${time.hour} Uhr" else
        "${time.hour}:" + time.minute.toString().padStart(2, '0') + " Uhr"

    // § 4 B and C: plans.
    const val ASK_WHEN = "Wann soll ich dich erinnern?"

    fun dayAlreadyPast(date: LocalDate, today: LocalDate): String =
        "Der " + SpokenDates.spoken(date, today) + " ist schon vorbei – welchen Tag meinst du?"

    fun timeAlreadyPast(time: LocalTime): String = clock(time) + " ist heute schon vorbei – welchen Tag meinst du?"

    /** „Freitag, 25. Dezember um 9 Uhr (Feiertag: Weihnachten)“. */
    fun planDay(date: LocalDate, time: LocalTime?, today: LocalDate): String =
        SpokenDates.spoken(date, today) + (time?.let { " um " + clock(it) } ?: "") +
            (SpokenDates.holiday(date)?.let { " (Feiertag: $it)" } ?: "")

    fun planNoted(what: String, date: LocalDate, time: LocalTime?, today: LocalDate): String =
        "Notiert: " + planDay(date, time, today) + " – " + what + ". " + REMIND_LIMIT +
            " Soll ich es auch in deinen Kalender eintragen? Der meldet sich auch, wenn ich zu bin."

    fun askNote(what: String, date: LocalDate, today: LocalDate): String =
        "Soll ich mir ‚$what‘ bis " + SpokenDates.spoken(date, today) + ", merken?"

    const val NOT_NOTED = "Gut, nicht gemerkt."

    // Recurring reminders (coordinator decision): taken, answered honestly, nothing pretended.
    fun recurring(first: LocalDate, time: LocalTime?, today: LocalDate): String =
        "Wiederkehrende Erinnerungen führe ich nicht – das kann dein Kalender selbst. Soll ich ihn mit dem ersten " +
            "Termin, " + planDay(first, time, today) + ", öffnen? Die Wiederholung stellst du dort ein."

    const val RECURRING_SHORT = "Wiederkehrende Erinnerungen führe ich nicht – und für einen Takt von Minuten oder " +
        "Stunden öffne ich auch keinen Kalendereintrag."
    const val RECURRING_OPEN = "Der Kalender ist offen. Stell dort die Wiederholung ein und tipp auf Speichern – " +
        "eingetragen ist erst dann etwas."
    const val RECURRING_NO = "Gut, dann lasse ich es."
    const val RECURRING_FAILED = "Ich konnte den Kalender nicht öffnen."
    /** „Erinnere mich in zehn Minuten …“: no alarm, no timer – said, nothing noted. */
    const val SOON = "So kurzfristig melde ich mich nicht von selbst – einen Wecker habe ich nicht. Stell dir dafür bitte " +
        "einen Timer in der Uhr-App. Vorhaben mit einem Tag merke ich mir gern."

    // § 4 D–G: list, keeping, calculation.
    const val EMPTY = "Es laufen keine Fristen und du hast nichts vorgemerkt."
    const val EMPTY_PLANS = "Du hast nichts vorgemerkt."
    const val EMPTY_DEADLINES = "Es laufen keine Fristen."

    /** The spoken list (at most three, then „und N weitere“) with its displays. */
    fun list(entries: List<DueEntry>, today: LocalDate, filter: DueFilter): String {
        val open = entries.filter { !it.done }
        if (open.isEmpty()) return when (filter) {
            DueFilter.ALL -> EMPTY
            DueFilter.DEADLINES -> EMPTY_DEADLINES
            DueFilter.PLANS -> EMPTY_PLANS
        }
        val deadlines = open.count { it.kind == DueKind.DEADLINE }
        val plans = open.size - deadlines
        val head = listOfNotNull(
            if (deadlines > 0) (if (deadlines == 1) "eine Frist" else "${number(deadlines)} Fristen") else null,
            if (plans > 0) (if (plans == 1) "ein Vorhaben" else "${number(plans)} Vorhaben") else null,
        ).joinToString(" und ")
        val spoken = open.take(3).joinToString(", ") { item(it, today) } +
            if (open.size > 3) " und " + more(open.size - 3) else ""
        val next = open.firstOrNull { it.kind == DueKind.DEADLINE && !it.due.isBefore(today) } ?: open.first()
        val number = stat(if (next.kind == DueKind.DEADLINE) "Nächste Frist" else "Nächstes Vorhaben",
            daysValue(ChronoUnit.DAYS.between(today, next.due)), shortTitle(next) + ", " + SpokenDates.short(next.due).dropLast(4))
        val points = open.take(5).map { (SpokenDates.dotted(it.due) + (it.time?.let { t -> " " + hhmm(t) } ?: "")) to shortTitle(it) }
        // Every display stands before a sentence of its own: the board with „Alle siehst du …“, the number and the time
        // line with the first item – none waits for the end of the answer.
        val lines = ArrayList<String>()
        lines += "Du hast $head."
        if (open.size > 5) {
            lines += board(open.take(MAX_BOARD_LINES).map { boardLine(it, today) }, "Fristen und Vorhaben")
            lines += "Alle siehst du auf der Tafel."
        }
        lines += number
        lines += timeline("Fristen und Vorhaben", points)
        lines += (if (open.size > 3) "Die nächsten: " else "") + spoken.replaceFirstChar { it.titlecase(Locale.GERMAN) } + "."
        return lines.joinToString("\n")
    }

    private fun boardLine(e: DueEntry, today: LocalDate): String =
        bounded(SpokenDates.short(e.due) + " · " + (if (e.kind == DueKind.DEADLINE) shortNamed(e) else shortTitle(e)) + " · " +
            countdown(e, today), MAX_LINE)

    private fun countdown(e: DueEntry, today: LocalDate): String {
        val days = ChronoUnit.DAYS.between(today, e.due)
        return when {
            days < 0 -> "vorbei"
            days == 0L -> "heute"
            days == 1L -> "morgen"
            else -> "noch $days Tage"
        }
    }

    private fun shortTitle(e: DueEntry): String = bounded(sanitize(e.title), 40)

    /** A deadline without the name of a remedy is just „Frist“ – never „Frist Frist“. */
    private fun untitled(e: DueEntry): Boolean = e.kind == DueKind.DEADLINE && e.title.trim().equals("Frist", ignoreCase = true)

    /** „Frist Rekurs“, or „Frist“ alone (spoken). */
    private fun named(e: DueEntry): String = if (untitled(e)) "Frist" else "Frist ${e.title}"

    /** „Frist Rekurs“, or „Frist“ alone (a display or card line). */
    private fun shortNamed(e: DueEntry): String = if (untitled(e)) "Frist" else "Frist " + shortTitle(e)

    /** „Rekurs bis Montag, 4. Jänner – in 17 Tagen“, „die Vignette am Freitag, 25. Dezember um 9 Uhr“. */
    fun item(e: DueEntry, today: LocalDate): String = if (e.kind == DueKind.DEADLINE) {
        if (e.due.isBefore(today)) named(e) + ", schon vorbei seit " + SpokenDates.spoken(e.due, today)
        else named(e) + " bis " + SpokenDates.spoken(e.due, today) + " – " + SpokenDates.distance(e.due, today)
    } else {
        e.title + " am " + planDay(e.due, e.time, today)
    }

    fun done(e: DueEntry): String = "Erledigt: ${e.title}." + if (e.calendar != DueCalendarState.NONE) " Den Kalendereintrag lösche " +
        "ich nicht – der bleibt, bis du ihn dort löschst." else ""

    fun removed(e: DueEntry): String = "Gelöscht: ${e.title}." + if (e.calendar != DueCalendarState.NONE) " $G10" else ""

    fun askRemoveAll(count: Int): String = if (count == 1) "Wirklich diesen einen Eintrag löschen? Das kann ich nicht " +
        "rückgängig machen." else "Wirklich alle ${number(count)} löschen? Das kann ich nicht rückgängig machen."

    fun removedAll(count: Int, hadCalendar: Boolean): String =
        (if (count == 1) "Gelöscht: ein Eintrag." else "Gelöscht: alle ${number(count)} Einträge.") + if (hadCalendar) " $G10" else ""

    const val NOTHING_TO_REMOVE = "Es gibt nichts zu löschen – die Liste ist leer."
    const val NOT_REMOVED = "Gut, ich lösche nichts."
    const val LIST_FULL = "Meine Liste ist voll (100 offene Einträge). Hak erst etwas ab."

    /** [hadCalendar]: the plan had a calendar entry before it was moved – that one stays where it is. */
    fun moved(e: DueEntry, today: LocalDate, hadCalendar: Boolean): String = "Verschoben: ${e.title} auf " +
        planDay(e.due, e.time, today) + "." +
        if (hadCalendar) " Den Kalendereintrag verschiebe ich nicht – den änderst du dort selbst." else ""

    fun notFound(ref: String, kind: DueKind?): String = when (kind) {
        DueKind.DEADLINE -> "Eine Frist ‚$ref‘ habe ich nicht in meiner Liste."
        DueKind.PLAN -> "Ein Vorhaben ‚$ref‘ habe ich nicht in meiner Liste."
        null -> "‚$ref‘ habe ich nicht in meiner Liste."
    }

    /** „Welche meinst du: 1. Rekurs bis 4. Jänner oder 2. Rekurs bis 11. Jänner?“ */
    fun which(entries: List<DueEntry>): String {
        val named = entries.take(5).mapIndexed { i, e ->
            "${i + 1}. ${e.title} " + (if (e.kind == DueKind.DEADLINE) "bis " else "am ") + SpokenDates.dayAndMonth(e.due)
        }
        val list = if (named.size == 1) named[0] else named.dropLast(1).joinToString(", ") + " oder " + named.last()
        return "Welche meinst du: $list?"
    }

    /** § 4 F: the calculation again, with the board. */
    fun explain(e: DueEntry, today: LocalDate): String {
        if (!e.computed) return G14
        val lines = ArrayList<String>()
        lines += "So habe ich die " + named(e) + " gerechnet."
        lines += board(e.steps)
        val tail = ArrayList<String>()
        tail += POST
        if (e.later != null && e.laterIf == AustrianDeadlines.LATER_IF_HEMMUNG) tail += G5
        tail += G1
        if (today.isAfter(G13_AFTER)) tail += G13
        lines += tail.joinToString(" ")
        return lines.joinToString("\n")
    }

    // § 4 H and I: briefing and greeting.

    /**
     * The briefing's sentence and its lines for the task card: every open deadline that is not more than 7 days past
     * (the owner hears each morning how many days are left; at most two spoken, then „und N weitere“), plans of today
     * and tomorrow. Null when nothing is due.
     */
    fun briefing(entries: List<DueEntry>, today: LocalDate): Pair<String?, List<String>>? {
        val open = entries.filter { !it.done }.sortedWith(compareBy({ it.due }, { it.time ?: LocalTime.MIN }))
        val deadlines = open.filter { it.kind == DueKind.DEADLINE && ChronoUnit.DAYS.between(today, it.due) >= -7L }
        val plans = open.filter { it.kind == DueKind.PLAN && ChronoUnit.DAYS.between(today, it.due) in 0L..1L }
        if (deadlines.isEmpty() && plans.isEmpty()) return null
        val parts = ArrayList<String>()
        if (deadlines.isNotEmpty()) {
            parts += "Fristen: " + deadlines.take(2).joinToString(" ") { deadlineSentence(it, today) } +
                if (deadlines.size > 2) " Und " + more(deadlines.size - 2) + "." else ""
        }
        val todayPlans = plans.filter { it.due == today }
        val tomorrowPlans = plans.filter { it.due != today }
        if (todayPlans.isNotEmpty()) parts += "Vorgenommen für heute: " + todayPlans.take(3).joinToString(", ") { it.title } + "."
        if (tomorrowPlans.isNotEmpty()) parts += "Für morgen: " + tomorrowPlans.take(3).joinToString(", ") { it.title } + "."
        val cards = deadlines.map { "${shortNamed(it)} · ${SpokenDates.short(it.due).dropLast(4)} · ${countdown(it, today)}" } +
            todayPlans.map { "Heute: ${shortTitle(it)}" } + tomorrowPlans.map { "Morgen: ${shortTitle(it)}" }
        return parts.joinToString(" ") to cards.take(4)
    }

    /** „Der Rekurs endet am Montag, 4. Jänner – in 17 Tagen.“ */
    private fun deadlineSentence(e: DueEntry, today: LocalDate): String {
        val days = ChronoUnit.DAYS.between(today, e.due)
        val subject = subject(e.title)
        val verb = if (subject.endsWith("Einwendungen")) "enden" else "endet"
        return when {
            days < 0 -> "$subject war am ${SpokenDates.spoken(e.due, today)} fällig – vor ${-days} " + (if (days == -1L) "Tag." else "Tagen.")
            days == 0L -> "$subject $verb heute."
            days == 1L -> "$subject $verb morgen, am ${SpokenDates.spoken(e.due, today)}."
            else -> "$subject $verb am ${SpokenDates.spoken(e.due, today)} – ${SpokenDates.distance(e.due, today)}."
        }
    }

    private val MASCULINE = setOf("rekurs", "revisionsrekurs", "einspruch", "widerspruch")
    private val FEMININE = setOf("berufung", "revision", "beschwerde", "vorstellung", "stellungnahme", "äußerung", "frist",
        "klagebeantwortung", "berufungsbeantwortung", "rekursbeantwortung", "revisionsbeantwortung", "revisionsrekursbeantwortung")

    /** „Der Rekurs“, „Die Berufung“, else „Die Frist ‚…‘“. */
    private fun subject(title: String): String {
        val word = title.lowercase(Locale.GERMAN).replace("ae", "ä").replace("ss", "ß").trim()
        return when {
            word in MASCULINE -> "Der $title"
            word in FEMININE -> "Die $title"
            word == "einwendungen" -> "Die Einwendungen"
            else -> "Die Frist ‚$title‘"
        }
    }

    /** One remark of the greeting (initiative „Aktiv“): a deadline in 0 to 3 days, else a plan of today. */
    fun greeting(entries: List<DueEntry>, today: LocalDate): OwnerSuggestion? {
        val open = entries.filter { !it.done }.sortedWith(compareBy({ it.due }, { it.time ?: LocalTime.MIN }))
        open.firstOrNull { it.kind == DueKind.DEADLINE && ChronoUnit.DAYS.between(today, it.due) in 0L..3L }?.let { e ->
            val days = ChronoUnit.DAYS.between(today, e.due)
            val name = if (untitled(e)) "die Frist" else "die Frist ‚${shortTitle(e)}‘"
            val subject = name.replaceFirstChar { it.titlecase(Locale.GERMAN) }
            val text = when (days) {
                0L -> "Übrigens: Heute endet $name."
                1L -> "Übrigens: $subject endet morgen, am ${SpokenDates.spoken(e.due, today)}."
                2L -> "Übrigens: $subject endet übermorgen, am ${SpokenDates.spoken(e.due, today)}."
                else -> "Übrigens: $subject endet in $days Tagen, am ${SpokenDates.spoken(e.due, today)}."
            }
            return OwnerSuggestion(OwnerSuggestionKind.DUE_SOON, text, subject = "${e.id}:$today")
        }
        open.firstOrNull { it.kind == DueKind.PLAN && it.due == today }?.let { e ->
            return OwnerSuggestion(OwnerSuggestionKind.DUE_SOON, "Übrigens: Für heute hast du dir ‚${shortTitle(e)}‘ vorgenommen.",
                subject = "${e.id}:$today")
        }
        return null
    }

    // § 11: the calendar entry – neutral for deadlines, the owner's words for plans.
    private val REMEDY_TITLES = MASCULINE + FEMININE + setOf("einwendungen")

    /** „Frist (Rekurs) – letzter Tag“; a title that is no remedy (it may name a court or a person) stays out. */
    fun calendarTitle(e: DueEntry): String = if (e.kind == DueKind.PLAN) bounded(sanitize(e.title), 80)
        else "Frist" + neutral(e.title)?.let { " ($it)" }.orEmpty() + " – letzter Tag"

    fun vorfristTitle(e: DueEntry): String = "Vorfrist" + neutral(e.title)?.let { " ($it)" }.orEmpty() +
        " – letzter Tag " + SpokenDates.dotted(e.due)

    private fun neutral(title: String): String? {
        val word = title.lowercase(Locale.GERMAN).replace("ae", "ä").replace("ss", "ß").trim()
        return if (word in REMEDY_TITLES && word != "frist") word.replaceFirstChar { it.titlecase(Locale.GERMAN) } else null
    }

    /** The description: the calculation, the post, no legal advice, the rules' date and the marker. */
    fun calendarDescription(e: DueEntry, marker: String): String {
        val lines = ArrayList<String>()
        if (e.kind == DueKind.DEADLINE && !e.computed) {
            lines += "Fester Tag laut Schreiben: " + SpokenDates.short(e.due)
            lines += POST_FIXED
            lines += "Vorgemerkt mit Continuum, nicht berechnet, $NO_ADVICE_SHOWN."
        } else if (e.kind == DueKind.DEADLINE) {
            lines += "Letzter sicherer Tag: " + SpokenDates.short(e.due)
            e.later?.let { lines += "Später nur " + (e.laterIf ?: "unter einer Bedingung").removePrefix("nur ") + ": " + SpokenDates.short(it) }
            e.steps.filter { !it.startsWith("#") }.forEach { lines += it.removePrefix("=") }
            lines += POST
            lines += "Berechnet von Continuum, $NO_ADVICE_SHOWN, $RULES_SHOWN."
        } else {
            lines += "Vorgemerkt mit Continuum."
        }
        lines += "Kennung: $marker"
        return lines.joinToString("\n")
    }

    /** „9:00“. */
    fun hhmm(time: LocalTime): String = "${time.hour}:" + time.minute.toString().padStart(2, '0')

    /** „eine weitere“, „zwei weitere“. */
    private fun more(n: Int): String = if (n == 1) "eine weitere" else number(n) + " weitere"

    /** „sieben“ up to twelve, digits beyond. */
    fun number(n: Int): String = when (n) {
        2 -> "zwei"; 3 -> "drei"; 4 -> "vier"; 5 -> "fünf"; 6 -> "sechs"; 7 -> "sieben"; 8 -> "acht"; 9 -> "neun"
        10 -> "zehn"; 11 -> "elf"; 12 -> "zwölf"; else -> n.toString()
    }
}
