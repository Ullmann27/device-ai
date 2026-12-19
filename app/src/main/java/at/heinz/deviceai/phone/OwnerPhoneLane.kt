package at.heinz.deviceai.phone

import at.heinz.deviceai.briefing.ContinuumNextSteps
import at.heinz.deviceai.lanes.OwnerAreaHost
import at.heinz.deviceai.lanes.OwnerAreaLane
import at.heinz.deviceai.lanes.PermissionAnswer
import at.heinz.deviceai.localmodel.DeviceLocalOnlyText
import at.heinz.deviceai.sending.OwnerContactPhone
import at.heinz.deviceai.sending.OwnerSendIntentParser
import at.heinz.deviceai.sending.OwnerSendRecipientResolver
import at.heinz.deviceai.understanding.OwnerIntentLane
import java.util.Locale
import java.util.concurrent.CancellationException

/**
 * The phone lane before the model (area handy): dial a number, write an SMS, the call log, reading SMS, answering and
 * ending a call – as [PhoneWishes] reads them.
 *
 * Which edition runs follows from the INSTALLED manifest ([PhoneInstallation.edition]); a permission is asked for at
 * run time, when it is needed. The customer edition (published build, no dangerous permission) opens the dialer with
 * the number, an SMS draft, the call log of the phone app or the SMS app, and says honestly whether a call runs. The
 * full edition (owner build with `-PcontinuumVollversion=true`) also reads the call log and the SMS inbox, sends an
 * SMS, calls directly and answers or ends a call – every effect outside the phone only after the owner's explicit yes
 * to a question that shows recipient, number and the whole text.
 *
 * Not taken here, because other lanes own them and run earlier: „Ruf Anna an“ (briefing, opens the dialer), WhatsApp
 * and mail (sending lane). Short and premium-rate numbers are never called or texted directly – only the dialer or a
 * draft opens for them. Read results (names, numbers, SMS texts) are said through [OwnerAreaHost.replyPrivate]: on the
 * device only, never in the model's context.
 */
internal class OwnerPhoneLane(
    private val host: OwnerAreaHost,
    private val device: PhoneDevice = AndroidPhoneDevice(host)
) : OwnerAreaLane {
    override val lane: OwnerIntentLane = OwnerIntentLane.PHONE

    /** Who is meant: [name] as the owner or the address book calls the person (only shown), [number] is dialled. */
    private class Target(val name: String?, val number: PhoneNumber)

    private enum class Purpose { SMS, DIAL }

    private sealed interface Question {
        class Recipient(val text: String?) : Question
        /** [sources]: the number of each candidate as the address book stores it, checked again when picked. */
        class Pick(val purpose: Purpose, val candidates: List<OwnerSendRecipientResolver.Candidate>,
                   val sources: List<String>, val text: String?) : Question
        class Text(val target: Target) : Question
        class Call(val action: PhoneAction.Call, val target: Target) : Question
        class Send(val action: PhoneAction.SmsSend, val target: Target) : Question
        class Control(val command: PhoneCallCommand) : Question
    }

    /**
     * A question waits for the owner's very next turn in the same chat, for [MAX_ANSWER_MILLIS] at most – the app's
     * rule for open questions. A turn that an earlier lane takes (capabilities, a routine, an incoming message, another
     * lane's question) ends it: a later „Ja“ belongs to something else and must never call or send.
     */
    private class Asked(val question: Question, val session: String, val turn: Long, val atMillis: Long)

    private var asked: Asked? = null
    /** Raised by [reset] and by every new order: a read or lookup that finishes later belongs to an old order. */
    private var generation = 0L

    override fun accepts(request: String): Boolean = PhoneWishes.parse(request, host.assistantName) != null

    override fun handle(request: String): Boolean {
        val wish = PhoneWishes.parse(request, host.assistantName) ?: return false
        reset()
        host.acceptOwnerTurn(request)
        when (wish) {
            is PhoneWish.Dial -> {
                val number = wish.number
                if (number != null) target(request, Target(null, number), Purpose.DIAL, null)
                else resolveName(request, wish.name.orEmpty(), Purpose.DIAL, null)
            }
            is PhoneWish.SmsWrite -> sms(request, wish)
            is PhoneWish.CallLog -> callLog(request, wish.filter)
            is PhoneWish.SmsInbox -> inbox(request, wish.unreadOnly)
            is PhoneWish.CallControl -> control(request, wish.command)
        }
        return true
    }

    override fun awaitingAnswer(): Boolean {
        val open = asked ?: return false
        if (open.session != host.sessionId || open.turn != host.ownerTurn ||
            host.nowMillis() - open.atMillis !in 0..MAX_ANSWER_MILLIS) {
            asked = null
            return false
        }
        return true
    }

    override fun answer(request: String): Boolean {
        if (!awaitingAnswer()) return false
        val question = asked?.question ?: return false
        val said = request.trim()
        if (isNo(said, question)) {
            asked = null
            host.acceptOwnerTurn(request)
            host.reply(request, declined(question))
            return true
        }
        return when (question) {
            is Question.Call -> confirmed(request, said, question) { call(request, question) }
            is Question.Send -> confirmed(request, said, question) { send(request, question) }
            is Question.Control -> confirmed(request, said, question) { controlConfirmed(request, question.command) }
            is Question.Recipient -> {
                // An order or a question to Continuum („Starte YouTube“, „Fass das zusammen“, „Wie spät ist es“ without
                // its question mark) is no name: it keeps its own route, as in the sending lane.
                if (OwnerSendIntentParser.addressesContinuum(said)) return false
                val (name, number) = PhoneWishes.recipientAnswer(said, host.assistantName) ?: return false
                take(request)
                if (number != null) target(request, Target(null, number), Purpose.SMS, question.text)
                else resolveName(request, name.orEmpty(), Purpose.SMS, question.text)
                true
            }
            is Question.Pick -> {
                val picked = OwnerSendRecipientResolver.pick(said, question.candidates) ?: return false
                take(request)
                chosen(request, picked, question.sources[question.candidates.indexOf(picked)], question.purpose, question.text)
                true
            }
            is Question.Text -> {
                // A question or an order to Continuum is not the message („Wie wird das Wetter?“).
                if (OwnerSendIntentParser.addressesContinuum(said) || PhoneWishes.parse(said, host.assistantName) != null) return false
                take(request)
                deliverSms(request, question.target, OwnerSendIntentParser.capitalised(said))
                true
            }
        }
    }

    override fun reset() {
        asked = null
        generation++
    }

    // ── Orders ──────────────────────────────────────────────────────────────────────────────────────────────────

    private fun sms(request: String, wish: PhoneWish.SmsWrite) {
        val installation = installation()
        blocked(smsAbility(installation), installation)?.let { host.reply(request, "$it Gesendet habe ich nichts."); return }
        val number = wish.number
        val name = wish.name
        val unsplit = wish.unsplit
        when {
            number != null -> target(request, Target(null, number), Purpose.SMS, wish.text)
            name != null -> resolveName(request, name, Purpose.SMS, wish.text)
            unsplit != null -> resolveUnsplit(request, unsplit)
            else -> ask(request, Question.Recipient(wish.text), "An wen soll die SMS gehen? Sag mir einen Namen aus " +
                "deinem Adressbuch oder eine Nummer.")
        }
    }

    private fun callLog(request: String, filter: PhoneCallFilter) {
        val installation = installation()
        if (installation.edition != PhoneEdition.FULL) {
            host.reply(request, if (device.openCallLog()) {
                host.activity("TELEFON · Anrufliste der Telefon-App geöffnet")
                "Die Anrufliste selbst lesen darf ich in dieser Installation nicht. Ich habe sie dir in der Telefon-App geöffnet."
            } else "Die Anrufliste selbst lesen darf ich in dieser Installation nicht, und die Telefon-App ließ sich nicht öffnen.")
            return
        }
        val limit = (PhoneActions.callLog(filter) as? PhoneActionResult.Ready)?.action?.let { (it as PhoneAction.CallLog).limit }
            ?: DEFAULT_CALLS
        read(request, PhoneAbility.CALL_LOG, "Anrufliste lesen", "Die Anrufliste konnte ich gerade nicht lesen.",
            { device.callLog(filter, limit) }) { rows ->
            host.activity("TELEFON · Anrufliste nur gelesen · nichts gespeichert")
            host.replyPrivate(request, PhoneReadouts.callLog(filter, rows, device.now()))
        }
    }

    private fun inbox(request: String, unreadOnly: Boolean) {
        val installation = installation()
        if (installation.edition != PhoneEdition.FULL) {
            host.reply(request, if (device.openMessages()) {
                host.activity("TELEFON · SMS-App geöffnet")
                "SMS selbst lesen darf ich in dieser Installation nicht. Ich habe dir die SMS-App geöffnet."
            } else "SMS selbst lesen darf ich in dieser Installation nicht, und die SMS-App ließ sich nicht öffnen.")
            return
        }
        val limit = (PhoneActions.smsInbox(unreadOnly) as? PhoneActionResult.Ready)?.action?.let { (it as PhoneAction.SmsInbox).limit }
            ?: DEFAULT_MESSAGES
        read(request, PhoneAbility.SMS_READ, "SMS lesen", "Die SMS konnte ich gerade nicht lesen.",
            { device.smsInbox(unreadOnly, limit) }) { rows ->
            host.activity("TELEFON · SMS nur gelesen · nichts gespeichert")
            // Others' words: the cloud brain refuses a later request that carries one of them.
            rows.forEach { DeviceLocalOnlyText.remember(it.body) }
            host.replyPrivate(request, PhoneReadouts.smsInbox(unreadOnly, rows, device.now()))
        }
    }

    private fun control(request: String, command: PhoneCallCommand) {
        val state = device.callState()
        when (state) {
            PhoneCallState.IDLE -> { host.reply(request, "Gerade läuft kein Telefonat, und es klingelt auch nichts."); return }
            PhoneCallState.UNKNOWN -> { host.reply(request, "Ob gerade telefoniert wird, kann ich auf diesem Gerät nicht " +
                "sicher feststellen. Bitte tipp selbst auf den Knopf am Bildschirm."); return }
            PhoneCallState.IN_APP_CALL -> { host.reply(request, "Gerade läuft ein Gespräch über eine App, kein Telefonanruf. " +
                "Annehmen oder beenden kann ich nur Telefonanrufe."); return }
            PhoneCallState.RINGING, PhoneCallState.IN_CALL -> Unit
        }
        val installation = installation()
        blocked(PhoneAbility.CALL_CONTROL, installation)?.let {
            host.reply(request, "$it Bitte tipp selbst auf den Knopf am Bildschirm.")
            return
        }
        when (command) {
            PhoneCallCommand.ANSWER ->
                if (state != PhoneCallState.RINGING) host.reply(request, "Gerade klingelt kein Anruf.")
                else ask(request, Question.Control(command), "Soll ich den Anruf annehmen?")
            PhoneCallCommand.END -> ask(request, Question.Control(command),
                if (state == PhoneCallState.RINGING) "Soll ich den klingelnden Anruf ablehnen?" else "Soll ich das Telefonat beenden?")
        }
    }

    // ── Recipient ───────────────────────────────────────────────────────────────────────────────────────────────

    private fun target(request: String, target: Target, purpose: Purpose, text: String?) {
        when (purpose) {
            Purpose.DIAL -> deliverDial(request, target)
            Purpose.SMS -> if (text == null) ask(request, Question.Text(target), "Was soll in der SMS an ${who(target)} stehen?")
                else deliverSms(request, target, text)
        }
    }

    private fun resolveName(request: String, phrase: String, purpose: Purpose, text: String?) =
        withContacts(request, phrase, purpose) { rows -> resolveRows(request, phrase, rows, purpose, text) }

    private fun resolveRows(request: String, phrase: String, rows: List<OwnerContactPhone>, purpose: Purpose, text: String?) {
        when (val resolution = OwnerSendRecipientResolver.dial(phrase, rows)) {
            is OwnerSendRecipientResolver.Resolution.Resolved ->
                chosen(request, resolution.candidate, source(resolution.candidate, rows), purpose, text)
            is OwnerSendRecipientResolver.Resolution.Ambiguous -> ask(request,
                Question.Pick(purpose, resolution.candidates, resolution.candidates.map { source(it, rows) }, text),
                "Zu „${PhoneText.label(resolution.asked)}“ gibt es mehrere passende Nummern: " +
                    resolution.candidates.joinToString(", ") { PhoneText.label(it.label) } +
                    (if (resolution.total > resolution.candidates.size) " und weitere" else "") + ". Welche meinst du?")
            is OwnerSendRecipientResolver.Resolution.NotFound ->
                host.reply(request, "Im Adressbuch finde ich niemanden zu „${PhoneText.label(resolution.asked)}“. " + nothingDone(purpose))
            is OwnerSendRecipientResolver.Resolution.Unusable ->
                host.reply(request, "Bei „${PhoneText.label(phrase)}“ ist keine Nummer gespeichert, die ich verwenden kann. " +
                    nothingDone(purpose))
        }
    }

    /** „an Anna Beispiel ich komme später“: the address book tells where the name ends. */
    private fun resolveUnsplit(request: String, unsplit: String) {
        if (unsplit.first().let { it == '+' || it.isDigit() }) {
            host.reply(request, "Wo die Nummer endet und der Text beginnt, ist nicht eindeutig. Sag es bitte mit " +
                "Doppelpunkt, zum Beispiel: Schick eine SMS an 0660 1234567: Bin gleich da. Gesendet habe ich nichts.")
            return
        }
        withContacts(request, unsplit, Purpose.SMS) { rows ->
            val split = OwnerSendRecipientResolver.split(unsplit, rows.map { it.displayName }.distinct())
            if (split == null) host.reply(request, "Am Anfang von „${PhoneText.label(unsplit)}“ finde ich keinen Namen aus " +
                "deinem Adressbuch. Sag es bitte mit Doppelpunkt, zum Beispiel: Schreib Anna eine SMS: Bin gleich da. " +
                "Gesendet habe ich nichts.")
            else resolveRows(request, split.first, rows, Purpose.SMS,
                split.second.trim().takeIf { it.isNotEmpty() }?.let(OwnerSendIntentParser::capitalised))
        }
    }

    /** The stored number is checked as it is stored: a `*`, `#` or pause mark in it is refused, never stripped. */
    private fun chosen(request: String, candidate: OwnerSendRecipientResolver.Candidate, source: String, purpose: Purpose,
                       text: String?) {
        when (val parsed = PhoneNumbers.parse(source)) {
            is PhoneNumberResult.Valid -> target(request, Target(candidate.displayName, parsed.number), purpose, text)
            is PhoneNumberResult.Refused -> host.reply(request, "Die gespeicherte Nummer von " +
                "${PhoneText.label(candidate.displayName)} verwende ich so nicht: ${parsed.problem.sentence} " + nothingDone(purpose))
        }
    }

    /** The address book's own spelling of the candidate's number (international form first, as the resolver reads it). */
    private fun source(candidate: OwnerSendRecipientResolver.Candidate, rows: List<OwnerContactPhone>): String =
        rows.firstOrNull { it.contactId == candidate.contactId && dialSource(it).filter { c -> c.isDigit() || c == '+' } == candidate.value }
            ?.let(::dialSource) ?: candidate.value

    private fun dialSource(row: OwnerContactPhone): String = row.e164?.trim()?.takeIf { it.startsWith("+") } ?: row.raw.trim()

    // ── Effects ─────────────────────────────────────────────────────────────────────────────────────────────────

    private fun deliverDial(request: String, target: Target) {
        val installation = installation()
        val ability = if (installation.edition == PhoneEdition.FULL) PhoneAbility.CALL else PhoneAbility.DIAL
        blocked(ability, installation)?.let { host.reply(request, "$it Angerufen habe ich niemanden."); return }
        if (installation.edition == PhoneEdition.FULL) {
            when (val result = PhoneActions.call(target.number.dial, target.name.orEmpty())) {
                is PhoneActionResult.Ready ->
                    ask(request, Question.Call(result.action as PhoneAction.Call, target), "Soll ich ${who(target)} jetzt direkt anrufen?")
                is PhoneActionResult.Refused -> openDialer(request, target, result.sentence)
            }
        } else openDialer(request, target, null)
    }

    private fun openDialer(request: String, target: Target, lead: String?) {
        when (val result = PhoneActions.dial(target.number.dial, target.name.orEmpty())) {
            is PhoneActionResult.Refused -> host.reply(request, result.sentence + " Angerufen habe ich niemanden.")
            is PhoneActionResult.Ready -> host.reply(request, if (device.start((result.action as PhoneAction.Dial).launch)) {
                host.activity("TELEFON · Wähltastatur geöffnet")
                listOfNotNull(lead, "Die Wähltastatur ist offen, mit der Nummer ${who(target)}. Auf Anrufen tippst du selbst.")
                    .joinToString(" ")
            } else "Auf diesem Gerät nimmt keine Telefon-App die Nummer an. Angerufen habe ich niemanden.")
        }
    }

    private fun deliverSms(request: String, target: Target, text: String) {
        val installation = installation()
        blocked(smsAbility(installation), installation)?.let { host.reply(request, "$it Gesendet habe ich nichts."); return }
        if (installation.edition != PhoneEdition.FULL) { draft(request, target, text, null); return }
        when (val result = PhoneActions.smsSend(target.number.dial, text, target.name.orEmpty())) {
            is PhoneActionResult.Ready -> {
                val action = result.action as PhoneAction.SmsSend
                val parts = device.smsParts(action.text)?.takeIf { it > 1 }?.let { " Sie geht in $it Teilen hinaus." }.orEmpty()
                ask(request, Question.Send(action, target), action.summary + parts + " Soll ich sie senden?")
            }
            // A short or premium-rate number gets only a draft; a text that does not pass gets nothing.
            is PhoneActionResult.Refused -> if (!target.number.direct) draft(request, target, text, result.sentence)
                else host.reply(request, result.sentence + " Gesendet habe ich nichts.")
        }
    }

    private fun draft(request: String, target: Target, text: String, lead: String?) {
        when (val result = PhoneActions.smsDraft(target.number.dial, text, target.name.orEmpty())) {
            is PhoneActionResult.Refused -> host.reply(request, result.sentence + " Gesendet habe ich nichts.")
            is PhoneActionResult.Ready -> {
                val action = result.action as PhoneAction.SmsDraft
                host.reply(request, if (device.start(action.launch)) {
                    host.activity("TELEFON · SMS-Entwurf geöffnet · nichts gesendet")
                    listOfNotNull(lead, "Der SMS-Entwurf an ${who(target)} ist offen: „${action.text}“. Auf Senden tippst du selbst.")
                        .joinToString(" ")
                } else "Auf diesem Gerät nimmt keine SMS-App den Entwurf an. Gesendet habe ich nichts.")
            }
        }
    }

    private fun call(request: String, question: Question.Call) = withPermission(request, PhoneAbility.CALL) {
        if (device.start(question.action.launch)) {
            host.activity("TELEFON · Anruf gestartet")
            host.reply(request, "Ich rufe ${who(question.target)} an.")
        } else host.reply(request, "Android hat den Anruf nicht gestartet. Angerufen habe ich niemanden.")
    }

    private fun send(request: String, question: Question.Send) = withPermission(request, PhoneAbility.SMS_SEND) {
        val to = who(question.target)
        host.activity("TELEFON · SMS an Android übergeben")
        host.reply(request, "Ich sende die SMS an $to.")
        // The report comes whatever the owner does meanwhile: the message has left the app. It goes through [later], so
        // a report that arrives after the Activity is gone is dropped instead of reaching a closed screen.
        device.sendSms(question.action.number, question.action.text) { outcome ->
            host.later {
                host.say(when (outcome) {
                    PhoneSmsOutcome.Sent -> "Die SMS an $to ist gesendet."
                    is PhoneSmsOutcome.Failed -> "Die SMS an $to wurde nicht gesendet: ${outcome.reason}."
                    PhoneSmsOutcome.Unknown -> "Ob die SMS an $to gesendet wurde, hat Android nicht gemeldet. Schau bitte in der SMS-App nach."
                })
            }
        }
    }

    private fun controlConfirmed(request: String, command: PhoneCallCommand) {
        val state = device.callState()
        val still = if (command == PhoneCallCommand.ANSWER) state == PhoneCallState.RINGING
            else state == PhoneCallState.RINGING || state == PhoneCallState.IN_CALL
        if (!still) {
            host.reply(request, if (command == PhoneCallCommand.ANSWER) "Es klingelt nicht mehr." else "Das Telefonat ist schon beendet.")
            return
        }
        withPermission(request, PhoneAbility.CALL_CONTROL) {
            when (command) {
                PhoneCallCommand.ANSWER -> if (device.answerCall()) {
                    host.activity("TELEFON · Anruf angenommen")
                    host.reply(request, "Ich nehme den Anruf an.")
                    // Android does not report whether it worked: look once more, and say it when it still rings.
                    host.afterMillis(ANSWER_CHECK_MILLIS) {
                        if (device.callState() == PhoneCallState.RINGING)
                            host.say("Der Anruf klingelt noch; Android hat ihn nicht angenommen. Bitte tipp selbst auf Annehmen.")
                    }
                } else host.reply(request, "Android hat den Anruf nicht angenommen. Bitte tipp selbst auf Annehmen.")
                PhoneCallCommand.END -> if (device.endCall()) {
                    host.activity("TELEFON · Anruf beendet")
                    host.reply(request, if (state == PhoneCallState.RINGING) "Abgelehnt." else "Aufgelegt.")
                } else host.reply(request, "Android hat den Anruf nicht beendet. Bitte tipp selbst auf Auflegen.")
            }
        }
    }

    // ── Helpers ─────────────────────────────────────────────────────────────────────────────────────────────────

    private fun installation(): PhoneInstallation = runCatching { device.installation() }
        // Nothing known about the installation: offer only what needs nothing (the customer edition).
        .getOrElse { PhoneInstallation(emptySet(), emptySet(), listenerDeclared = false, accessOn = emptySet(), telephony = true) }

    private fun smsAbility(installation: PhoneInstallation) =
        if (installation.edition == PhoneEdition.FULL) PhoneAbility.SMS_SEND else PhoneAbility.SMS_DRAFT

    /** The sentence when [ability] cannot run here for a reason other than a permission (that one is asked for). */
    private fun blocked(ability: PhoneAbility, installation: PhoneInstallation): String? =
        when (val status = PhoneAbilities.status(ability, installation)) {
            PhoneAbilityStatus.Ready -> null
            is PhoneAbilityStatus.Unavailable -> status.sentence.takeIf { status.reason != PhoneUnavailable.PERMISSION_MISSING }
        }

    private fun withPermission(request: String, ability: PhoneAbility, then: () -> Unit) {
        val missing = ability.permissions.filterNot(host::hasPermission)
        if (missing.isEmpty()) { then(); return }
        host.askPermissions(missing.sorted().toTypedArray()) { answer ->
            val nothing = if (ability.outward) "Ausgeführt habe ich nichts." else "Gelesen habe ich nichts."
            when (answer) {
                PermissionAnswer.GRANTED -> then()
                // Another question of the app is open in Android: this one was not asked, nothing was refused.
                PermissionAnswer.BUSY -> host.reply(request, BUSY_PERMISSION + nothing)
                PermissionAnswer.REFUSED -> host.reply(request, "Für „${ability.label}“ fehlt die Android-Berechtigung " +
                    missing.sorted().joinToString(" und ") { PhonePermissions.label(it) } + ". Du erteilst sie unter Apps → " +
                    "Continuum → Berechtigungen; ist der Schalter dort gesperrt, erlaubst du zuerst in den App-Infos über das " +
                    "Menü „Eingeschränkte Einstellungen zulassen“. " + nothing)
            }
        }
    }

    private fun withContacts(request: String, phrase: String, purpose: Purpose, then: (List<OwnerContactPhone>) -> Unit) {
        val order = generation
        val lookUp = {
            host.runJob(request, "Kontakt suchen", { device.contacts() }) { result ->
                if (order != generation) return@runJob
                result.onSuccess { rows ->
                    host.activity("TELEFON · Adressbuch nur gelesen · nichts gespeichert")
                    then(rows)
                }.onFailure { error ->
                    if (error !is CancellationException)
                        host.reply(request, "Das Adressbuch konnte ich gerade nicht lesen. " + nothingDone(purpose))
                }
            }
        }
        if (host.hasPermission(READ_CONTACTS)) { lookUp(); return }
        host.askPermissions(arrayOf(READ_CONTACTS)) { answer ->
            if (order != generation) return@askPermissions
            when (answer) {
                PermissionAnswer.GRANTED -> lookUp()
                PermissionAnswer.BUSY -> host.reply(request, BUSY_PERMISSION + nothingDone(purpose))
                PermissionAnswer.REFUSED -> host.reply(request, "Ohne Zugriff auf deine Kontakte finde ich " +
                    "„${PhoneText.label(phrase)}“ nicht. Du kannst mir auch die Nummer sagen. " + nothingDone(purpose))
            }
        }
    }

    private fun <T> read(request: String, ability: PhoneAbility, label: String, failed: String, work: () -> T, then: (T) -> Unit) {
        val order = generation
        withPermission(request, ability) {
            host.runJob(request, label, work) { result ->
                if (order != generation) return@runJob
                result.onSuccess(then).onFailure { error ->
                    if (error !is CancellationException) host.reply(request, failed)
                }
            }
        }
    }

    private fun ask(request: String, question: Question, sentence: String) {
        // Recorded after the turn was accepted ([handle] and [take] accept first), so the next turn is the answer.
        asked = Asked(question, host.sessionId, host.ownerTurn, host.nowMillis())
        host.reply(request, sentence)
    }

    private fun take(request: String) {
        asked = null
        host.acceptOwnerTurn(request)
    }

    private inline fun confirmed(request: String, said: String, question: Question, then: () -> Unit): Boolean {
        if (!isYes(said, question)) return false
        take(request)
        then()
        return true
    }

    private fun plain(said: String): String = said.lowercase(Locale.GERMAN).replace(Regex("[,;:]"), " ")
        .replace(Regex("\\s+"), " ").trim().trimEnd('.', '!').trim()

    private fun isYes(said: String, question: Question): Boolean {
        if (said.trimEnd().endsWith('?')) return false
        if (ContinuumNextSteps.isYes(said, host.assistantName)) return true
        val words = plain(said)
        return when (question) {
            is Question.Send -> OwnerSendIntentParser.isYes(said)
            is Question.Call -> words in CALL_YES
            is Question.Control -> words in (if (question.command == PhoneCallCommand.ANSWER) ANSWER_YES else END_YES)
            else -> false
        }
    }

    private fun isNo(said: String, question: Question): Boolean {
        val words = plain(said)
        if (words in CANCEL) return true
        // „Nein“ to a question that waits for a name or a text is still a no; the text „Nein“ is said in one order.
        return ContinuumNextSteps.isNo(said, host.assistantName) &&
            (question is Question.Call || question is Question.Send || question is Question.Control || words.startsWith("nein"))
    }

    private fun declined(question: Question): String = when (question) {
        is Question.Call -> "Gut, ich rufe nicht an."
        is Question.Send -> "Gut, die SMS sende ich nicht."
        is Question.Control -> if (question.command == PhoneCallCommand.ANSWER) "Gut, ich nehme nicht ab." else "Gut, ich lege nicht auf."
        is Question.Pick -> if (question.purpose == Purpose.DIAL) "Gut, ich wähle nicht." else "Gut, ich schreibe keine SMS."
        is Question.Recipient, is Question.Text -> "Gut, ich schreibe keine SMS."
    }

    private fun nothingDone(purpose: Purpose) = if (purpose == Purpose.DIAL) "Angerufen habe ich niemanden." else "Gesendet habe ich nichts."

    /** „Anna (+43660…)“ – the name the owner or the address book uses, and the number that is really dialled. */
    private fun who(target: Target): String {
        val name = target.name?.let { PhoneText.label(it) }.orEmpty()
        return if (name.isEmpty()) target.number.dial else "$name (${target.number.dial})"
    }

    companion object {
        const val MAX_ANSWER_MILLIS = 120_000L
        const val ANSWER_CHECK_MILLIS = 2_500L
        private const val DEFAULT_CALLS = 10
        private const val DEFAULT_MESSAGES = 5
        private const val READ_CONTACTS = "android.permission.READ_CONTACTS"
        /** Android shows one permission question at a time; another one of the app was still open, so this one was not asked. */
        private const val BUSY_PERMISSION = "Android fragt gerade schon nach einer anderen Freigabe; nach dieser habe ich " +
            "deshalb noch nicht gefragt. Beantworte zuerst diese Frage und sag es dann noch einmal. "
        private val CALL_YES = setOf("ruf an", "ja ruf an", "ja ruf sie an", "ja ruf ihn an", "ruf sie an", "ruf ihn an",
            "anrufen", "ja anrufen", "ja bitte anrufen", "wählen", "ja wählen")
        private val ANSWER_YES = setOf("nimm an", "ja nimm an", "nimm ihn an", "ja nimm ihn an", "annehmen", "ja annehmen",
            "geh ran", "ja geh ran", "heb ab", "ja heb ab")
        private val END_YES = setOf("leg auf", "ja leg auf", "auflegen", "ja auflegen", "beenden", "ja beenden",
            "ablehnen", "ja ablehnen", "lehn ab", "ja lehn ab")
        private val CANCEL = setOf("abbrechen", "abbruch", "stopp", "stop", "doch nicht", "nein doch nicht", "vergiss es",
            "lass es", "lass das", "nicht senden", "nicht anrufen", "nicht auflegen", "nicht annehmen", "auf keinen fall")
    }
}
