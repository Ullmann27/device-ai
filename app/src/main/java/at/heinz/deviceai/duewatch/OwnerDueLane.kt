package at.heinz.deviceai.duewatch

import at.heinz.deviceai.briefing.ContinuumNextSteps
import at.heinz.deviceai.cognitive.OwnerAppLookupIntent
import at.heinz.deviceai.duewatch.law.AustrianDeadlines
import at.heinz.deviceai.duewatch.law.DueAuthority
import at.heinz.deviceai.duewatch.law.DueDelivery
import at.heinz.deviceai.duewatch.law.DueInput
import at.heinz.deviceai.duewatch.law.DueOutcome
import at.heinz.deviceai.duewatch.law.DueRemedy
import at.heinz.deviceai.lanes.OwnerAreaHost
import at.heinz.deviceai.lanes.OwnerAreaLane
import at.heinz.deviceai.understanding.OwnerIntentLane
import java.time.Clock
import java.time.LocalDate
import java.time.LocalTime
import java.time.OffsetDateTime
import java.time.temporal.ChronoUnit
import java.util.Locale
import java.util.concurrent.CancellationException

/**
 * The lane of the area waechter at the area switch: Austrian legal deadlines („Ich hab einen gelben Zettel vom
 * Gericht, abholbereit ab Montag“, „Rekurs, vierzehn Tage“) and the owner's own plans („Erinnere mich am Freitag an die
 * Vignette“), kept in the app's private book ([DueBook]) and named again in the briefing and the greeting.
 *
 * What it does and what it never does:
 * - Deadlines are computed on the device by fixed rules ([AustrianDeadlines], rules as of 18.12.2026); the length and
 *   the remedy come only from the owner, the day of service only from his words – missing facts are asked, at most
 *   three questions, never guessed. Recommended is always the earliest safe day; a later one only with its condition.
 * - Nothing goes to a model: every answer goes through [OwnerAreaHost.reply] or [OwnerAreaHost.replyWithDisplays],
 *   never through [OwnerAreaHost.say], and always without the owner's sentence (see [host]) – so neither his words nor
 *   the answer enter the model's context.
 * - Outward only after a question: the calendar's own editor opens with a proposal after the owner's yes, and the owner
 *   saves there himself; the app writes, changes and deletes nothing in the calendar. Reading it back (READ_CALENDAR)
 *   happens only on his word „gespeichert“ or his question, through [OwnerAreaHost.runJob].
 * - No alarm, no timer, no background service: it reminds only when the owner talks to it (briefing, greeting) – the
 *   calendar is the one that rings.
 *
 * [store] and [calendar] are built on first use, so building the lane touches no Android (the registry is also built
 * in JVM tests). [deadlines] = false keeps only the plans (a possible customer version; the owner decides).
 */
internal class OwnerDueLane(
    owner: OwnerAreaHost,
    private val clock: Clock = Clock.systemDefaultZone(),
    store: () -> DueStore = { DueFileStore(owner.context.filesDir) },
    calendar: () -> DueCalendarPort = { AndroidDueCalendar(owner.context, owner::launch) },
    private val deadlines: Boolean = true,
) : OwnerAreaLane {
    override val lane: OwnerIntentLane = OwnerIntentLane.DUE_WATCH

    /**
     * The host as this lane speaks through it: every answer is handed over without the owner's sentence. The app keeps
     * the request of a lane's answer as an owner turn of the model's context (AgentActivity.addNonModelReply →
     * LocalContextRetentionPolicy: the request with a fixed label), and a deadline or a plan is said in the owner's own
     * words. With an empty request nothing of it is kept there. His line in the chat still shows what he said
     * ([OwnerAreaHost.acceptOwnerTurn] and [OwnerAreaHost.runJob] get his sentence as it is), and an answer with
     * displays keeps it as the holo deck's heading ([OwnerAreaHost.replyWithDisplaysUnrecorded]: screen only).
     */
    private val host: OwnerAreaHost = Unrecorded(owner)

    private val book: DueBook by lazy { DueBook(store()) { today() } }
    private val calendarPort: DueCalendarPort by lazy(calendar)

    /** A deadline case: the owner's facts so far, the day once read, and the entry a recalculation replaces. */
    private data class Case(val facts: DueFacts, val sessionId: String, val event: LocalDate? = null, val replaces: String? = null)

    private enum class Act { DONE, REMOVE, MOVE, EXPLAIN, CHECK, RECALC }

    private enum class WhenFor { REMIND, NOTE, FIXED, MOVE }

    /** The lane's own open question; its answer comes through [answer]. */
    private sealed interface Ask {
        data class Delivery(val case: Case) : Ask
        data class Day(val case: Case, val options: List<LocalDate> = emptyList()) : Ask
        data class Length(val case: Case) : Ask
        data class Pickup(val case: Case, val first: LocalDate) : Ask
        data class Calendar(val id: String) : Ask
        data class Saved(val id: String, val vorfrist: Boolean) : Ask
        data class Vorfrist(val id: String) : Ask
        /** [what]: the plan's words (the id for [WhenFor.MOVE]); [base]: the day said before „Um wie viel Uhr?“. */
        data class When(val what: String, val purpose: WhenFor, val base: String? = null) : Ask
        data class Note(val what: String, val day: LocalDate, val time: LocalTime?) : Ask
        data class Recurring(val what: String, val day: LocalDate, val time: LocalTime?) : Ask
        data class RemoveAll(val filter: DueFilter, val count: Int) : Ask
        data class Which(val act: Act, val ids: List<String>, val whenText: String? = null) : Ask
        /** After a list: „Das erste ist erledigt“, „Lösch das zweite“, „Verschieb die Vignette auf Montag“. */
        data class Listed(val ids: List<String>) : Ask
    }

    /**
     * A question waits for the owner's very next turn of the same chat ([turn], recorded after his turn was accepted),
     * within [limit]. A turn that another way of the app takes (the model, an earlier lane) ends it: a later „Ja“
     * belongs to something else and must never open the calendar or delete anything.
     */
    private class Open(val ask: Ask, val sessionId: String, val turn: Long, val askedAt: Long, val limit: Long)

    private class Computed(val id: String, val sessionId: String, val at: Long)

    private var open: Open? = null
    /** The case of this conversation that waits for its length (after the hint about the yellow slip). */
    private var waiting: Case? = null
    private var lastComputed: Computed? = null
    /** The conversation in which „Das ist keine Rechtsberatung“ was already spoken (it is shown with every result). */
    private var adviceSaidIn: String? = null

    override fun accepts(request: String): Boolean = wish(request) != null

    private fun wish(request: String): DueWish? = DueWishes.parse(request, host.assistantName)?.takeIf(::allowed)

    /** Without [deadlines] only the plans are taken. */
    private fun allowed(wish: DueWish): Boolean = deadlines || when (wish) {
        is DueWish.NewDeadline, is DueWish.FixedDeadline, is DueWish.Recalc, is DueWish.Explain -> false
        is DueWish.ListAll -> wish.filter != DueFilter.DEADLINES
        is DueWish.DeleteAll -> wish.filter != DueFilter.DEADLINES
        is DueWish.Done -> wish.kind != DueKind.DEADLINE
        is DueWish.Move -> wish.kind != DueKind.DEADLINE
        is DueWish.Delete -> wish.kind != DueKind.DEADLINE
        else -> true
    }

    override fun handle(request: String): Boolean {
        val wish = wish(request) ?: return false
        open = null
        host.acceptOwnerTurn(request)
        if (wish is DueWish.Recurring) {
            recurring(request, wish)
            return true
        }
        if (wish is DueWish.Soon) {
            host.reply(request, DueText.SOON)
            return true
        }
        if (!read()) {
            broken(request)
            return true
        }
        when (wish) {
            is DueWish.NewDeadline -> newDeadline(request, wish.facts)
            is DueWish.FixedDeadline -> planDay(request, wish.title, wish.dayText, WhenFor.FIXED)
            is DueWish.Remind -> if (wish.whenText == null) askWhen(request, wish.what, WhenFor.REMIND, DueText.ASK_WHEN)
                else planDay(request, wish.what, wish.whenText, WhenFor.REMIND)
            is DueWish.NoteDue -> planDay(request, wish.what, wish.dayText, WhenFor.NOTE)
            is DueWish.ListAll -> list(request, wish.filter, wish.ref)
            is DueWish.Explain -> wish.ref?.let { act(request, Act.EXPLAIN, it, DueKind.DEADLINE) } ?: recent(request, Act.EXPLAIN)
            is DueWish.CalendarCheck -> wish.ref?.let { act(request, Act.CHECK, it, null) } ?: recent(request, Act.CHECK)
            is DueWish.Done -> act(request, Act.DONE, wish.ref, wish.kind)
            is DueWish.Move -> if (wish.kind == DueKind.DEADLINE) host.reply(request, DueText.G9)
                else act(request, Act.MOVE, wish.ref, DueKind.PLAN, wish.whenText)
            is DueWish.Delete -> act(request, Act.REMOVE, wish.ref, wish.kind)
            is DueWish.DeleteAll -> deleteAll(request, wish.filter)
            is DueWish.Recalc -> wish.ref?.let { act(request, Act.RECALC, it, DueKind.DEADLINE) } ?: recent(request, Act.RECALC)
            is DueWish.Recurring, is DueWish.Soon -> Unit
        }
        return true
    }

    override fun awaitingAnswer(): Boolean {
        val current = open ?: return false
        if (current.sessionId == host.sessionId && current.turn == host.ownerTurn &&
            host.nowMillis() - current.askedAt <= current.limit) return true
        open = null
        return false
    }

    override fun answer(request: String): Boolean {
        if (!awaitingAnswer()) return false
        val current = open ?: return false
        val text = OwnerAppLookupIntent.stripAddress(request.trim(), host.assistantName).trim()
        if (text.isEmpty() || text.length > DueWishes.MAX_CHARS) return false
        // A whole new order of this area is no answer; it takes its normal route (a new deadline may answer a case).
        val wish = DueWishes.parse(text, host.assistantName)
        val caseQuestion = current.ask is Ask.Delivery || current.ask is Ask.Day || current.ask is Ask.Length || current.ask is Ask.Pickup
        if (wish != null && !(wish is DueWish.NewDeadline && caseQuestion)) return false
        return when (val ask = current.ask) {
            is Ask.Delivery -> deliveryAnswer(request, ask.case, text)
            is Ask.Day -> dayAnswer(request, ask, text)
            is Ask.Length -> lengthAnswer(request, ask.case, text)
            is Ask.Pickup -> pickupAnswer(request, ask, text)
            is Ask.Calendar -> calendarAnswer(request, ask.id, text)
            is Ask.Saved -> savedAnswer(request, ask, text)
            is Ask.Vorfrist -> vorfristAnswer(request, ask.id, text)
            is Ask.When -> whenAnswer(request, ask, text)
            is Ask.Note -> noteAnswer(request, ask, text)
            is Ask.Recurring -> recurringAnswer(request, ask, text)
            is Ask.RemoveAll -> removeAllAnswer(request, ask, text)
            is Ask.Which -> whichAnswer(request, ask, text)
            is Ask.Listed -> listedAnswer(request, ask, text)
        }
    }

    /** Drops the open question and the waiting case; the book stays as it is. */
    override fun reset() {
        open = null
        waiting = null
    }

    // ---------------------------------------------------------------------------------------------------------------
    // Deadlines (§ 4 A)

    private fun newDeadline(request: String, said: DueFacts) {
        val earlier = waiting?.takeIf { it.sessionId == host.sessionId }
        waiting = null
        // „Rekurs, vierzehn Tage“ after the hint about the yellow slip: the facts of that letter, said in this conversation.
        if (earlier != null && namesNoLetter(said)) {
            proceed(request, earlier.copy(facts = said.mergedWith(earlier.facts)), DueText.JOINED)
            return
        }
        proceed(request, Case(said, host.sessionId))
    }

    /** No delivery, no day, no sender: the sentence only adds what the Rechtsmittelbelehrung says. */
    private fun namesNoLetter(f: DueFacts): Boolean =
        f.delivery == null && f.dayText == null && !f.pickedUp && f.authority == DueAuthority.UNSURE && !f.outOfScope

    /** The next missing fact in the order of § 4 – delivery, day, length – then the result. */
    private fun proceed(request: String, case: Case, prefix: String = "") {
        val f = case.facts
        val lead = prefix + if (f.absent) DueText.G4 + " " else ""
        if (f.outOfScope) {
            host.reply(request, DueText.G3)
            return
        }
        val delivery = f.delivery
        if (delivery == null) {
            if (f.deliveryUnknown) return unknown(request)
            ask(Ask.Delivery(case))
            host.activity(LOG_ASK)
            host.reply(request, lead + DueText.ASK_DELIVERY)
            return
        }
        val today = today()
        val event = case.event ?: run {
            val text = f.dayText
            val undated = case.copy(facts = f.copy(dayText = null))
            if (text == null) {
                if (f.dayUnknown) return unknown(request)
                return askDay(request, undated, lead + DueText.askDay(delivery))
            }
            SpokenDates.impossible(text)?.let { (day, month) -> return askDay(request, undated, lead + DueText.g11(day, month)) }
            // Fetched already: the pick-up period has begun, „ab Montag“ is a Monday that has come (today is asked).
            val reading = if (delivery == DueDelivery.DEPOSITED && f.pickedUp) FROM.replace(text, "am") else text
            when (val read = SpokenDates.read(reading, today, SpokenDates.Lean.PAST)) {
                is SpokenDates.Read.Day -> read.date
                is SpokenDates.Read.Ask -> return askDay(request, undated, lead + read.question, read.options)
                SpokenDates.Read.None -> return askDay(request, undated, lead + DueText.askDay(delivery))
            }
        }
        // Only the first day of a pick-up period may lie ahead – and only while the letter waits there.
        if (event.isAfter(today) && (delivery != DueDelivery.DEPOSITED || f.pickedUp)) {
            return askDay(request, case.copy(facts = f.copy(dayText = null), event = null), lead + DueText.dayAhead(event, today, delivery))
        }
        val dated = case.copy(event = event)
        if (f.length == null) {
            if (delivery == DueDelivery.DEPOSITED && !f.pickedUp) {
                // § 17 Abs 3 ZustG: served on the first day of the pick-up period, not on the day of fetching.
                val offer = event.isAfter(today)
                waiting = dated
                host.activity(LOG_HINT)
                if (offer) ask(Ask.Pickup(dated, event))
                host.reply(request, lead + DueText.pickupHint(event, today, offer))
                return
            }
            ask(Ask.Length(dated))
            host.activity(LOG_ASK)
            host.reply(request, lead + if (f.remedy != null) DueText.G2 else DueText.ASK_LENGTH)
            return
        }
        compute(request, dated, lead)
    }

    private fun askDay(request: String, case: Case, question: String, options: List<LocalDate> = emptyList()) {
        ask(Ask.Day(case, options))
        host.activity(LOG_ASK)
        host.reply(request, question)
    }

    /** „Weiß nicht“ for the delivery or its day: no calculation without it (G8). */
    private fun unknown(request: String) {
        waiting = null
        host.reply(request, DueText.UNKNOWN_EXPLAINED + " " + DueText.G8)
    }

    private fun compute(request: String, case: Case, lead: String) {
        val f = case.facts
        val delivery = f.delivery ?: return
        val event = case.event ?: return
        val (length, unit) = f.length ?: return
        waiting = null
        val outcome = AustrianDeadlines.compute(DueInput(event, delivery, length, unit, f.authority, f.remedy ?: DueRemedy.UNSURE, f.exception))
        val result = when (outcome) {
            is DueOutcome.Refused -> {
                host.reply(request, lead + outcome.reason)
                return
            }
            is DueOutcome.Result -> outcome.result
        }
        if (!read()) return broken(request)
        val today = today()
        val first = adviceSaidIn != host.sessionId
        adviceSaidIn = host.sessionId
        host.activity(LOG_COMPUTED)
        if (result.lastDay.isBefore(today)) {
            // Sentence J: the last day has passed – nothing is stored, no calendar.
            host.replyWithDisplays(request, lead + DueText.result(result, delivery, today, first))
            return
        }
        val entry = DueEntry(id = DueBook.newId(book.all()), kind = DueKind.DEADLINE, title = f.remedyName ?: "Frist",
            due = result.lastDay, later = result.later, laterIf = result.laterIf, served = result.served, delivery = delivery,
            length = AustrianDeadlines.lengthText(length, unit), authority = f.authority, remedy = f.remedy, exception = f.exception,
            steps = DueText.tafelLines(result), created = created(), vorfrist = AustrianDeadlines.vorfrist(result.lastDay, today))
        val old = case.replaces?.let(book::byId)
        val added = saving(request, if (old != null) DueText.NOT_CHANGED else DueText.NOT_SAVED) {
            if (old != null) book.replace(old.id, entry) else book.add(entry)
        }.getOrElse { return }
        when (added) {
            is AddResult.Added -> {
                lastComputed = Computed(added.entry.id, host.sessionId, host.nowMillis())
                val replaced = if (old != null) DueText.replaced(old.calendar != DueCalendarState.NONE) + " " else ""
                ask(Ask.Calendar(added.entry.id))
                host.replyWithDisplays(request, lead + replaced + DueText.result(result, delivery, today, first))
            }
            AddResult.Full -> host.replyWithDisplays(request, lead + DueText.result(result, delivery, today, first, closing = DueText.LIST_FULL))
            AddResult.Broken -> broken(request)
        }
    }

    private fun deliveryAnswer(request: String, case: Case, text: String): Boolean {
        val said = DueWishes.facts(text)
        if (said.delivery == null && !said.deliveryUnknown) return dropped(request, text)
        take(request)
        if (said.delivery == null) return true.also { unknown(request) }
        // A day said before the way was known is read again for it: the day a letter came is neither the date of the
        // letter (§ 26 Abs 2 ZustG) nor the first day of a pick-up period (§ 17 Abs 3 ZustG).
        val earlier = case.facts.takeIf { it.delivery == null }
            ?.let { it.copy(dayText = it.dayText?.let { text -> DueWishes.dayText(text, said.delivery) }) } ?: case.facts
        proceed(request, case.copy(facts = said.mergedWith(earlier)))
        return true
    }

    private fun dayAnswer(request: String, ask: Ask.Day, text: String): Boolean {
        val case = ask.case
        val said = DueWishes.facts(text)
        // „Heute oder letzten Montag?“
        val chosen = if (ask.options.size == 2) when {
            LAST.containsMatchIn(text) -> ask.options[1]
            TODAY.containsMatchIn(text) || NEXT.containsMatchIn(text) -> ask.options[0]
            else -> null
        } else null
        if (chosen == null && !SpokenDates.containsDay(text) && SpokenDates.impossible(text) == null) {
            if (said.dayUnknown) {
                take(request)
                unknown(request)
                return true
            }
            return dropped(request, text)
        }
        take(request)
        // The day of fetching is never the day of service: with „abgeholt“ only an „ab …“ counts.
        val dayText = when {
            chosen != null -> null
            said.pickedUp -> said.dayText
            else -> said.dayText ?: text
        }
        val facts = said.copy(dayText = dayText).mergedWith(case.facts.copy(dayText = null))
        proceed(request, case.copy(facts = facts, event = chosen))
        return true
    }

    private fun lengthAnswer(request: String, case: Case, text: String): Boolean {
        val said = DueWishes.facts(text)
        if (said.length == null && said.remedy == null) {
            if (said.dayUnknown) {
                // „Weiß ich nicht“: the length is never guessed (G2); the case waits in this conversation.
                take(request)
                waiting = case
                host.reply(request, DueText.G2)
                return true
            }
            return dropped(request, text)
        }
        take(request)
        proceed(request, case.copy(facts = said.copy(dayText = null).mergedWith(case.facts)))
        return true
    }

    private fun pickupAnswer(request: String, ask: Ask.Pickup, text: String): Boolean {
        val said = DueWishes.facts(text)
        if (said.length != null || said.remedy != null) {
            // „Rekurs, vierzehn Tage“ instead of yes or no: the case goes on.
            take(request)
            proceed(request, ask.case.copy(facts = said.copy(dayText = null).mergedWith(ask.case.facts)))
            return true
        }
        val yes = yes(text)
        if (!yes && !no(text)) return false
        take(request)
        if (!yes) {
            host.reply(request, DueText.AFTER_PICKUP)
            return true
        }
        if (!read()) return true.also { broken(request) }
        val title = DueText.pickupTitle(ask.case.facts.authority)
        val entry = DueEntry(id = DueBook.newId(book.all()), kind = DueKind.PLAN, title = title, due = ask.first, created = created())
        when (saving(request) { book.add(entry) }.getOrElse { return true }) {
            is AddResult.Added -> {
                host.activity(LOG_PLAN)
                host.reply(request, DueText.pickupNoted(title, ask.first, today()))
            }
            AddResult.Full -> host.reply(request, DueText.LIST_FULL)
            AddResult.Broken -> broken(request)
        }
        return true
    }

    // ---------------------------------------------------------------------------------------------------------------
    // The calendar (§ 4 A.6–A.8, G)

    private fun calendarAnswer(request: String, id: String, text: String): Boolean {
        val yes = yes(text)
        if (!yes && !no(text)) return false
        take(request)
        val entry = entry(request, id) ?: return true
        if (!yes) {
            host.reply(request, if (entry.kind == DueKind.DEADLINE) DueText.CALENDAR_NO_DEADLINE else DueText.CALENDAR_NO_PLAN)
            return true
        }
        openCalendar(request, entry, vorfrist = false)
        return true
    }

    /** The calendar's own editor with the proposal; the owner saves there himself. */
    private fun openCalendar(request: String, entry: DueEntry, vorfrist: Boolean) {
        val draft = DueCalendar.draft(entry, clock.zone, vorfrist)
        val opened = try {
            calendarPort.open(draft)
        } catch (error: RuntimeException) {
            false
        }
        if (!opened) {
            host.reply(request, DueText.CALENDAR_FAILED)
            return
        }
        host.activity(LOG_EDITOR)
        if (!vorfrist) runCatching { book.update(entry.copy(calendar = DueCalendarState.OPENED)) }
        ask(Ask.Saved(entry.id, vorfrist), SAVE_MS)
        host.reply(request, DueText.CALENDAR_OPEN + if (draft.allDay) " " + DueText.G7 else "")
    }

    private fun savedAnswer(request: String, ask: Ask.Saved, text: String): Boolean {
        val saved = SAVED.matches(normal(text)) || yes(text)
        if (!saved && !no(text)) return false
        take(request)
        val entry = entry(request, ask.id) ?: return true
        if (!saved) {
            // The editor was open: whether he saved there is not known. The entry stays „opened“ – the list looks
            // again when it may read the calendar – and nothing is said about the calendar.
            host.reply(request, DueText.NOT_LOOKED)
            return true
        }
        check(request, entry, ask.vorfrist)
        return true
    }

    private fun vorfristAnswer(request: String, id: String, text: String): Boolean {
        val yes = yes(text)
        if (!yes && !no(text)) return false
        take(request)
        val entry = entry(request, id) ?: return true
        if (yes) openCalendar(request, entry, vorfrist = true) else host.reply(request, DueText.NO_VORFRIST)
        return true
    }

    /** Reading needs READ_CALENDAR: asked with Android's own dialog, after one sentence why. */
    private fun check(request: String, entry: DueEntry, vorfrist: Boolean) {
        if (host.hasPermission(READ_CALENDAR)) {
            look(request, entry.id, vorfrist)
            return
        }
        host.reply(request, DueText.READ_PERMISSION)
        val turn = host.ownerTurn
        val session = host.sessionId
        host.requestPermissions(arrayOf(READ_CALENDAR)) { granted ->
            // A later sentence of the owner (or another conversation) replaces this request.
            if (host.ownerTurn != turn || host.sessionId != session) return@requestPermissions
            if (granted) look(request, entry.id, vorfrist) else host.reply(request, DueText.READ_REFUSED)
        }
    }

    /** One read of the calendar on the work lane; the state goes into the book, the answer to the same turn only. */
    private fun look(request: String, id: String, vorfrist: Boolean) {
        val entry = entry(request, id) ?: return
        val marker = if (vorfrist) DueCalendar.vorfristMarker(entry) else entry.marker
        val day = if (vorfrist) entry.vorfrist ?: entry.due else entry.due
        val port = calendarPort
        val turn = host.ownerTurn
        host.activity(LOG_READ)
        host.runJob(request, JOB_LABEL, work = { port.find(marker, day) }) { result ->
            result.onSuccess { found -> settled(request, id, vorfrist, day, found, turn) }
                .onFailure { error ->
                    if (error !is CancellationException && host.ownerTurn == turn) host.reply(request, DueText.CALENDAR_UNREADABLE)
                }
        }
    }

    private fun settled(request: String, id: String, vorfrist: Boolean, day: LocalDate, found: CalendarFind?, turn: Long) {
        if (found == null) {
            if (host.ownerTurn == turn) host.reply(request, DueText.CALENDAR_UNREADABLE)
            return
        }
        if (!read()) return
        val entry = book.byId(id) ?: return
        val today = today()
        val state = when {
            found is CalendarFind.FoundOn && found.day == day -> DueCalendarState.CONFIRMED
            found is CalendarFind.FoundOn -> DueCalendarState.WRONG_DAY
            else -> DueCalendarState.NOT_FOUND
        }
        if (!vorfrist) runCatching { book.update(entry.copy(calendar = state)) }
        if (host.ownerTurn != turn) return
        val text = when (found) {
            is CalendarFind.FoundOn -> if (found.day == day) DueText.calendarFound(day, if (vorfrist) null else entry.time, today)
                else DueText.calendarOtherDay(found.day, today)
            CalendarFind.NotFound -> DueText.CALENDAR_NOT_FOUND
        }
        // § 4 A.8: a Vorfrist only after a confirmed entry and only for a last day at least 8 days away.
        val vorfristDay = entry.vorfrist
        if (!vorfrist && state == DueCalendarState.CONFIRMED && entry.kind == DueKind.DEADLINE && vorfristDay != null &&
            vorfristDay.isAfter(today) && ChronoUnit.DAYS.between(today, entry.due) >= 8) {
            ask(Ask.Vorfrist(id))
            host.reply(request, text + " " + DueText.askVorfrist(vorfristDay, today))
            return
        }
        host.reply(request, text)
    }

    private fun checkOf(request: String, entry: DueEntry) {
        if (entry.calendar == DueCalendarState.NONE) {
            ask(Ask.Calendar(entry.id))
            host.reply(request, DueText.calendarNever(entry))
            return
        }
        check(request, entry, vorfrist = false)
    }

    // ---------------------------------------------------------------------------------------------------------------
    // Plans (§ 4 B, C), fixed days (F3) and recurring reminders (coordinator decision)

    /** The day of a plan (or of a fixed deadline); asks again when it is missing, impossible or past. */
    private fun planDay(request: String, what: String, text: String, purpose: WhenFor) {
        val today = today()
        SpokenDates.impossible(text)?.let { (day, month) -> return askWhen(request, what, purpose, DueText.g11(day, month)) }
        when (val read = SpokenDates.read(text, today, SpokenDates.Lean.FUTURE)) {
            is SpokenDates.Read.Ask -> askWhen(request, what, purpose, read.question,
                base = if (read.question == SpokenDates.ASK_TIME) text else null)
            SpokenDates.Read.None -> askWhen(request, what, purpose, DueText.ASK_WHEN)
            is SpokenDates.Read.Day -> {
                val time = read.time.takeIf { purpose != WhenFor.FIXED }
                when {
                    read.date.isBefore(today) -> askWhen(request, what, purpose, DueText.dayAlreadyPast(read.date, today))
                    time != null && read.date == today && !time.isAfter(LocalTime.now(clock)) ->
                        askWhen(request, what, purpose, DueText.timeAlreadyPast(time))
                    purpose == WhenFor.NOTE -> {
                        ask(Ask.Note(what, read.date, time))
                        host.reply(request, DueText.askNote(what, read.date, today))
                    }
                    purpose == WhenFor.FIXED -> fixedDay(request, what, read.date)
                    purpose == WhenFor.MOVE -> moveTo(request, what, read.date, time)
                    else -> addPlan(request, what, read.date, time)
                }
            }
        }
    }

    private fun askWhen(request: String, what: String, purpose: WhenFor, question: String, base: String? = null) {
        ask(Ask.When(what, purpose, base))
        host.activity(LOG_ASK)
        host.reply(request, question)
    }

    private fun addPlan(request: String, what: String, day: LocalDate, time: LocalTime?) {
        val entry = DueEntry(id = DueBook.newId(book.all()), kind = DueKind.PLAN, title = what, due = day, time = time, created = created())
        when (val added = saving(request) { book.add(entry) }.getOrElse { return }) {
            is AddResult.Added -> {
                host.activity(LOG_PLAN)
                ask(Ask.Calendar(added.entry.id))
                host.reply(request, DueText.planNoted(added.entry.title, day, time, today()))
            }
            AddResult.Full -> host.reply(request, DueText.LIST_FULL)
            AddResult.Broken -> broken(request)
        }
    }

    /** F3, § 125 Abs 3 ZPO: the day of the letter is taken as it is. */
    private fun fixedDay(request: String, title: String, day: LocalDate) {
        val entry = DueEntry(id = DueBook.newId(book.all()), kind = DueKind.DEADLINE, title = title, due = day, created = created(),
            vorfrist = AustrianDeadlines.vorfrist(day, today()))
        when (val added = saving(request) { book.add(entry) }.getOrElse { return }) {
            is AddResult.Added -> {
                host.activity(LOG_PLAN)
                ask(Ask.Calendar(added.entry.id))
                host.replyWithDisplays(request, DueText.fixedNoted(added.entry, today()))
            }
            AddResult.Full -> host.reply(request, DueText.LIST_FULL)
            AddResult.Broken -> broken(request)
        }
    }

    private fun whenAnswer(request: String, ask: Ask.When, text: String): Boolean {
        if (!SpokenDates.containsTime(text) && SpokenDates.impossible(text) == null) {
            if (!no(text)) return false
            take(request)
            host.reply(request, DueText.NOT_NOTED)
            return true
        }
        take(request)
        if (!read()) return true.also { broken(request) }
        if (ask.purpose == WhenFor.MOVE && book.byId(ask.what)?.takeIf { !it.done } == null) {
            host.reply(request, DueText.GONE)
            return true
        }
        planDay(request, ask.what, listOfNotNull(ask.base, text).joinToString(" "), ask.purpose)
        return true
    }

    private fun noteAnswer(request: String, ask: Ask.Note, text: String): Boolean {
        val yes = yes(text)
        if (!yes && !no(text)) return false
        take(request)
        if (!yes) {
            host.reply(request, DueText.NOT_NOTED)
            return true
        }
        if (!read()) return true.also { broken(request) }
        addPlan(request, ask.what, ask.day, ask.time)
        return true
    }

    /** Recurring reminders are not kept: said honestly; on yes the calendar opens with the first one. */
    private fun recurring(request: String, wish: DueWish.Recurring) {
        if (wish.cadence == DueCadence.SHORT) {
            host.reply(request, DueText.RECURRING_SHORT)
            return
        }
        val (day, time) = firstOf(wish)
        ask(Ask.Recurring(wish.what, day, time))
        host.reply(request, DueText.recurring(day, time, today()))
    }

    private fun firstOf(wish: DueWish.Recurring): Pair<LocalDate, LocalTime?> {
        val today = today()
        val now = LocalTime.now(clock)
        val time = (SpokenDates.time(wish.text) as? SpokenDates.TimeRead.At)?.time
        fun fits(day: LocalDate) = day.isAfter(today) || time == null || time.isAfter(now)
        wish.weekday?.let { weekday ->
            var day = today
            while (day.dayOfWeek != weekday || !fits(day)) day = day.plusDays(1)
            return day to time
        }
        val named = (SpokenDates.read(wish.text, today, SpokenDates.Lean.FUTURE) as? SpokenDates.Read.Day)?.date
        val day = when {
            named != null && named.isAfter(today) -> named
            fits(today) -> today
            else -> today.plusDays(1)
        }
        return day to time
    }

    private fun recurringAnswer(request: String, ask: Ask.Recurring, text: String): Boolean {
        val yes = yes(text)
        if (!yes && !no(text)) return false
        take(request)
        if (!yes) {
            host.reply(request, DueText.RECURRING_NO)
            return true
        }
        val opened = try {
            calendarPort.open(DueCalendar.firstOfRecurring(ask.what, ask.day, ask.time, clock.zone))
        } catch (error: RuntimeException) {
            false
        }
        if (opened) host.activity(LOG_EDITOR)
        host.reply(request, if (opened) DueText.RECURRING_OPEN else DueText.RECURRING_FAILED)
        return true
    }

    // ---------------------------------------------------------------------------------------------------------------
    // The list and its keeping (§ 4 D, E, F)

    private fun list(request: String, wanted: DueFilter, ref: String?) {
        val filter = if (deadlines) wanted else DueFilter.PLANS
        val entries = ref?.let { find(it, null) } ?: book.openEntries(filter)
        if (ref != null && entries.isEmpty()) {
            host.reply(request, DueText.notFound(ref, null))
            return
        }
        // § 4 D: an editor opened earlier – with the right to read, a look first whether the entry is there now.
        val opened = entries.filter { it.calendar == DueCalendarState.OPENED }.take(MAX_LOOKS)
        if (opened.isEmpty() || !host.hasPermission(READ_CALENDAR)) {
            showList(request, filter, ref)
            return
        }
        val port = calendarPort
        val turn = host.ownerTurn
        host.activity(LOG_READ)
        host.runJob(request, JOB_LABEL, work = { opened.map { it.id to port.find(it.marker, it.due) } }) { result ->
            result.getOrNull()?.let(::settleAll)
            if (host.ownerTurn == turn && result.exceptionOrNull() !is CancellationException) showList(request, filter, ref)
        }
    }

    private fun settleAll(found: List<Pair<String, CalendarFind?>>) {
        if (!read()) return
        for ((id, find) in found) {
            val entry = book.byId(id) ?: continue
            val state = when (find) {
                null -> continue
                is CalendarFind.FoundOn -> if (find.day == entry.due) DueCalendarState.CONFIRMED else DueCalendarState.WRONG_DAY
                CalendarFind.NotFound -> DueCalendarState.NOT_FOUND
            }
            runCatching { book.update(entry.copy(calendar = state)) }
        }
    }

    private fun showList(request: String, filter: DueFilter, ref: String?) {
        if (!read()) return broken(request)
        val entries = ref?.let { find(it, null) } ?: book.openEntries(filter)
        host.activity(LOG_LIST)
        if (entries.isNotEmpty()) ask(Ask.Listed(entries.map { it.id }))
        host.replyWithDisplays(request, DueText.list(entries, today(), filter))
    }

    /** One entry named by [ref]: none, several (which one?) or exactly one. */
    private fun act(request: String, act: Act, ref: String, kind: DueKind?, whenText: String? = null) {
        val found = find(ref, kind)
        when {
            found.isEmpty() -> host.reply(request, DueText.notFound(ref, kind))
            found.size > 1 -> {
                val offered = found.take(MAX_CHOICES)
                ask(Ask.Which(act, offered.map { it.id }, whenText))
                host.reply(request, DueText.which(offered))
            }
            else -> perform(request, act, found.single(), whenText)
        }
    }

    /** Without a name: the deadline computed last in this conversation (30 minutes), else the only one there is. */
    private fun recent(request: String, act: Act) {
        val last = lastComputed?.takeIf { it.sessionId == host.sessionId && host.nowMillis() - it.at <= EXPLAIN_MS }
            ?.let { book.byId(it.id) }?.takeIf { !it.done }
        if (last != null) return perform(request, act, last, null)
        val candidates = book.openEntries(DueFilter.DEADLINES).filter { act != Act.EXPLAIN || it.computed }
        when {
            candidates.isEmpty() -> host.reply(request, if (act == Act.EXPLAIN) DueText.G14 else DueText.EMPTY_DEADLINES)
            candidates.size == 1 -> perform(request, act, candidates.single(), null)
            else -> {
                val offered = candidates.take(MAX_CHOICES)
                ask(Ask.Which(act, offered.map { it.id }))
                host.reply(request, DueText.which(offered))
            }
        }
    }

    private fun perform(request: String, act: Act, entry: DueEntry, whenText: String?) {
        when (act) {
            Act.DONE -> {
                val done = saving(request, DueText.NOT_CHANGED) { book.done(entry.id) }.getOrElse { return }
                host.activity(LOG_CHANGED)
                host.reply(request, DueText.done(done ?: entry))
            }
            Act.REMOVE -> {
                val gone = saving(request, DueText.NOT_CHANGED) { book.remove(entry.id) }.getOrElse { return }
                host.activity(LOG_CHANGED)
                host.reply(request, DueText.removed(gone ?: entry))
            }
            Act.MOVE -> when {
                entry.kind == DueKind.DEADLINE -> host.reply(request, DueText.G9)
                whenText == null -> askWhen(request, entry.id, WhenFor.MOVE, DueText.ASK_WHEN)
                else -> planDay(request, entry.id, whenText, WhenFor.MOVE)
            }
            Act.EXPLAIN -> host.replyWithDisplays(request, DueText.explain(entry, today()))
            Act.CHECK -> checkOf(request, entry)
            Act.RECALC -> {
                val facts = DueFacts(authority = entry.authority ?: DueAuthority.UNSURE, remedy = entry.remedy,
                    remedyName = entry.title.takeIf { it != "Frist" }, exception = entry.exception)
                ask(Ask.Delivery(Case(facts, host.sessionId, replaces = entry.id)))
                host.activity(LOG_ASK)
                host.reply(request, DueText.recalcStart(entry))
            }
        }
    }

    private fun moveTo(request: String, id: String, day: LocalDate, time: LocalTime?) {
        val before = book.byId(id) ?: return host.reply(request, DueText.GONE)
        val moved = saving(request, DueText.NOT_CHANGED) { book.move(id, day, time) }.getOrElse { return }
        if (moved == null) return host.reply(request, DueText.G9)
        host.activity(LOG_CHANGED)
        host.reply(request, DueText.moved(moved, today(), before.calendar != DueCalendarState.NONE))
    }

    private fun deleteAll(request: String, wanted: DueFilter) {
        val filter = if (deadlines) wanted else DueFilter.PLANS
        val count = book.all().count { matches(it, filter) }
        if (count == 0) {
            host.reply(request, DueText.NOTHING_TO_REMOVE)
            return
        }
        ask(Ask.RemoveAll(filter, count))
        host.reply(request, DueText.askRemoveAll(count))
    }

    private fun removeAllAnswer(request: String, ask: Ask.RemoveAll, text: String): Boolean {
        val yes = yes(text)
        if (!yes && !no(text)) return false
        take(request)
        if (!yes) {
            host.reply(request, DueText.NOT_REMOVED)
            return true
        }
        if (!read()) return true.also { broken(request) }
        val hadCalendar = book.all().any { matches(it, ask.filter) && it.calendar != DueCalendarState.NONE }
        val removed = saving(request, DueText.NOT_CHANGED) { book.removeAll(ask.filter) }.getOrElse { return true }
            ?: return true.also { broken(request) }
        host.activity(LOG_CHANGED)
        host.reply(request, if (removed == 0) DueText.NOTHING_TO_REMOVE else DueText.removedAll(removed, hadCalendar))
        return true
    }

    private fun whichAnswer(request: String, ask: Ask.Which, text: String): Boolean {
        val index = pick(text, ask.ids)
        if (index == null) {
            if (!no(text)) return false
            take(request)
            host.reply(request, DueText.DROPPED)
            return true
        }
        take(request)
        if (!read()) return true.also { broken(request) }
        val entry = book.byId(ask.ids[index])?.takeIf { !it.done } ?: return true.also { host.reply(request, DueText.GONE) }
        perform(request, ask.act, entry, ask.whenText)
        return true
    }

    private fun listedAnswer(request: String, ask: Ask.Listed, text: String): Boolean {
        val s = text.trimEnd('.', '!', '?', ' ')
        val (act, ref, whenText) = LISTED_MOVE.matchEntire(s)?.let { Triple(Act.MOVE, it.groupValues[1], it.groupValues[2]) }
            ?: LISTED_DONE.matchEntire(s)?.let { Triple(Act.DONE, it.groupValues[1], null) }
            ?: LISTED_REMOVE.matchEntire(s)?.let { Triple(Act.REMOVE, it.groupValues[1], null) }
            ?: return false
        if (!read()) return false
        val index = pick(ref, ask.ids) ?: run {
            val named = book.find(DueWishes.ref(ref)).filter { it.id in ask.ids }
            if (named.size == 1) ask.ids.indexOf(named.single().id) else null
        } ?: return false
        take(request)
        val entry = book.byId(ask.ids[index])?.takeIf { !it.done } ?: return true.also { host.reply(request, DueText.GONE) }
        perform(request, act, entry, whenText)
        return true
    }

    /** „das erste“, „Nummer zwei“, „die letzte“ – or the day the question named („der bis 11. Jänner“). */
    private fun pick(text: String, ids: List<String>): Int? {
        val words = normal(text).split(' ').filter { it.isNotEmpty() && it !in FILLERS }
        if (words.size in 1..2) {
            ORDINALS.forEachIndexed { index, set -> if (words.any { it in set }) return index.takeIf { it < ids.size } }
            if (words.any { it in LAST_WORDS }) return ids.size - 1
        }
        if (!SpokenDates.containsDate(text)) return null
        val day = (SpokenDates.read(text, today(), SpokenDates.Lean.FUTURE) as? SpokenDates.Read.Day)?.date ?: return null
        return ids.indices.filter { book.byId(ids[it])?.due == day }.singleOrNull()
    }

    // ---------------------------------------------------------------------------------------------------------------

    private fun today(): LocalDate = LocalDate.now(clock)

    private fun created(): String = OffsetDateTime.now(clock).truncatedTo(ChronoUnit.SECONDS).toString()

    /** Reads the book anew; false when it cannot be read – then nothing is ever written (G12). */
    private fun read(): Boolean = !book.open().broken

    private fun broken(request: String) {
        host.activity(LOG_BROKEN)
        host.reply(request, DueText.G12)
    }

    private fun find(ref: String, kind: DueKind?): List<DueEntry> = book.find(ref, if (deadlines) kind else DueKind.PLAN)

    private fun entry(request: String, id: String): DueEntry? {
        if (!read()) {
            broken(request)
            return null
        }
        return book.byId(id) ?: run {
            host.reply(request, DueText.GONE)
            null
        }
    }

    private fun matches(entry: DueEntry, filter: DueFilter): Boolean = when (filter) {
        DueFilter.ALL -> true
        DueFilter.DEADLINES -> entry.kind == DueKind.DEADLINE
        DueFilter.PLANS -> entry.kind == DueKind.PLAN
    }

    /**
     * A change of the book; a failure of the file is said, nothing is pretended: [failed] is [DueText.NOT_SAVED] for a
     * new entry and [DueText.NOT_CHANGED] for a change of the list (the book changes only after a write that worked).
     */
    private inline fun <T> saving(request: String, failed: String = DueText.NOT_SAVED, change: () -> T): Result<T> =
        runCatching(change).onFailure {
            host.activity(LOG_NOT_SAVED)
            host.reply(request, failed)
        }

    private fun ask(question: Ask, limit: Long = QUESTION_MS) {
        open = Open(question, host.sessionId, host.ownerTurn, host.nowMillis(), limit)
    }

    /** The answer is taken: the question is closed and the owner's sentence is shown as his turn. */
    private fun take(request: String) {
        open = null
        host.acceptOwnerTurn(request)
    }

    /** No answer – unless it is a plain no, which ends the case. */
    private fun dropped(request: String, text: String): Boolean {
        if (!no(text)) return false
        take(request)
        waiting = null
        host.reply(request, DueText.CASE_DROPPED)
        return true
    }

    private fun yes(text: String): Boolean = ContinuumNextSteps.isYes(text, host.assistantName) || YES_MORE.matches(normal(text))

    private fun no(text: String): Boolean = ContinuumNextSteps.isNo(text, host.assistantName) || NO_MORE.matches(normal(text))

    private fun normal(text: String): String =
        text.lowercase(Locale.GERMAN).replace(Regex("[,;:.!?]"), " ").replace(Regex("\\s+"), " ").trim()

    /**
     * [OwnerAreaHost] with every answer handed over as [NO_CONTEXT] (see [host]); an answer with displays keeps the
     * owner's sentence only as the deck's heading. Everything else as it is.
     */
    private class Unrecorded(private val inner: OwnerAreaHost) : OwnerAreaHost by inner {
        override fun reply(request: String, text: String) = inner.reply(NO_CONTEXT, text)
        override fun replyPrivate(request: String, text: String) = inner.replyPrivate(NO_CONTEXT, text)
        override fun replyWithDisplays(request: String, text: String) = inner.replyWithDisplaysUnrecorded(request, text)
        override fun replyPrivateWithDisplays(request: String, text: String) = inner.replyPrivateWithDisplays(NO_CONTEXT, text)
    }

    companion object {
        const val JOB_LABEL = "Kalender lesen"
        /** How long a question waits for its answer. */
        const val QUESTION_MS = 120_000L
        /** How long „gespeichert“ is awaited after the calendar's editor was opened. */
        const val SAVE_MS = 600_000L
        /** „Wie hast du das gerechnet?“ means the deadline computed last, within this time. */
        const val EXPLAIN_MS = 30 * 60_000L
        const val READ_CALENDAR = "android.permission.READ_CALENDAR"
        /** The request handed over with every answer (see [host]): empty, so no owner turn of the model's context. */
        const val NO_CONTEXT = ""
        private const val MAX_CHOICES = 5
        private const val MAX_LOOKS = 5

        // Work log lines: what happened, never which deadline or plan.
        const val LOG_ASK = "WÄCHTER · Rückfrage"
        const val LOG_HINT = "WÄCHTER · Hinweis zur Hinterlegung"
        const val LOG_COMPUTED = "WÄCHTER · Frist auf dem Gerät gerechnet"
        const val LOG_PLAN = "WÄCHTER · in die Liste eingetragen"
        const val LOG_EDITOR = "WÄCHTER · Kalender-Editor geöffnet – speichern tut der Besitzer"
        const val LOG_READ = "WÄCHTER · Kalender lesend geprüft"
        const val LOG_LIST = "WÄCHTER · Liste gezeigt"
        const val LOG_CHANGED = "WÄCHTER · Liste geändert"
        const val LOG_BROKEN = "WÄCHTER · Liste nicht lesbar – nichts geschrieben"
        const val LOG_NOT_SAVED = "WÄCHTER · Speichern ging nicht"

        private const val I = "(?iu)"
        private val LAST = Regex(SpokenDates.de("""$I(?<![\p{L}])(letzte[nmrs]?|vorige[nmrs]?|vergangene[nmrs]?)(?![\p{L}])"""))
        private val TODAY = Regex("""$I(?<![\p{L}])heute(?![\p{L}])""")
        /** „den kommenden“ in answer to „Kommenden Mittwoch … oder vergangenen Mittwoch …?“ – the first option. */
        private val NEXT = Regex(SpokenDates.de("""$I(?<![\p{L}])(kommende[nmrs]?|nächste[nmrs]?)(?![\p{L}])"""))
        /** „ab Montag“ – only before a weekday; „ab nächstem Montag“ and „ab 21. Dezember“ stay as they are. */
        private val FROM = Regex("""$I(?<![\p{L}])ab(?=\s+(?:montag|dienstag|mittwoch|donnerstag|freitag|samstag|sonntag)(?![\p{L}]))""")
        private val SAVED = Regex(SpokenDates.de("""^(ja )?(ich )?((hab|habe)( ich| es| ihn| sie)? )?(gespeichert|eingetragen)( hab| habe)?( danke)?$|""" +
            """^(ja )?(fertig|passt|erledigt|ist drin|steht drin|ist gespeichert|ist eingetragen|gemacht|hab ich)( danke)?$"""))
        private val YES_MORE = Regex(SpokenDates.de("""^(ja )?(bitte )?(trag|trage) (ihn|sie|es|das|den) (bitte )?ein( bitte)?$|""" +
            """^(ja )?(bitte )?(eintragen|merken|öffnen)( bitte)?$|^(ja )?(merk|merke) (es|dir das)( bitte)?$|^ja (gerne|bitte|mach)( das)?$"""))
        private val NO_MORE = Regex(SpokenDates.de("""^(nein )?(danke )?(kein kalender|nicht eintragen|nicht merken|lieber nicht|""" +
            """vergiss es|abbrechen|doch nicht|nein doch nicht|brauch ich nicht|nicht nötig)$"""))
        private val LISTED_DONE = Regex(SpokenDates.de("""$I^(?:(?:das|die|der|den) )?(.{2,60}?) (?:ist )?(?:erledigt|abgehakt)$"""))
        private val LISTED_REMOVE = Regex(SpokenDates.de("""$I^lösch(?:e)? (?:(?:das|die|den|der) )?(.{2,60}?)(?: bitte)?$"""))
        private val LISTED_MOVE = Regex(SpokenDates.de("""$I^verschieb(?:e)? (?:(?:das|die|den|der) )?(.{2,60}?) auf (.{2,60})$"""))
        private val FILLERS = setOf("das", "die", "der", "den", "dem", "bitte", "nummer", "punkt", "eintrag", "frist", "vorhaben",
            "ich", "meine", "meinte", "mein", "nimm", "ja", "also", "doch")
        private val ORDINALS = listOf(
            setOf("erste", "erster", "ersten", "erstes", "1", "eins", "erstens"),
            setOf("zweite", "zweiter", "zweiten", "zweites", "2", "zwei", "zweitens"),
            setOf("dritte", "dritter", "dritten", "drittes", "3", "drei", "drittens"),
            setOf("vierte", "vierter", "vierten", "viertes", "4", "vier"),
            setOf("fünfte", "fünfter", "fünften", "fünftes", "5", "fünf"),
        )
        private val LAST_WORDS = setOf("letzte", "letzter", "letzten", "letztes")
    }
}
