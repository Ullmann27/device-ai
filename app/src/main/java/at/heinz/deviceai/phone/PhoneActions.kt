package at.heinz.deviceai.phone

/**
 * One thing Android is asked to start, as plain data: an intent without any Android class. The fields are those of
 * the media area's launch record on purpose, so that one adapter can start both; that adapter checks with the
 * package manager that an activity takes the intent before anything is offered to the owner.
 * [uri] holds `tel:` or `smsto:` followed by a checked number (digits and at most one leading `+`).
 */
class PhoneLaunch internal constructor(
    val action: String,
    val uri: String,
    val packageName: String,
    val extras: Map<String, String>,
    val summary: String
) {
    override fun toString(): String = "PhoneLaunch(action=$action, content=redacted)"
}

/** Which calls of the call log are asked for. */
enum class PhoneCallFilter(val words: String) {
    ALL("die letzten Anrufe"),
    MISSED("die verpassten Anrufe"),
    /** Every call that came in: answered, missed or rejected. */
    INCOMING("die eingegangenen Anrufe, angenommen oder verpasst,"),
    OUTGOING("die Anrufe, die du selbst geführt hast,")
}

enum class PhoneCallCommand(val words: String) {
    ANSWER("Den klingelnden Anruf annehmen"),
    END("Den laufenden oder klingelnden Anruf beenden")
}

/**
 * One checked phone action. Only [PhoneActions] creates them, so every number is a [PhoneNumber] and every text
 * passed [PhoneText]. [summary] is what the owner reads before he confirms – the recipient, the number and the whole
 * text, never shortened. `toString()` is redacted.
 *
 * An action carries no permission and starts nothing. It runs only through the common tool gate, after
 * [PhoneAbilities.status] found its [ability] ready and the owner confirmed with [confirmation].
 */
sealed class PhoneAction(val ability: PhoneAbility, val summary: String) {
    open val confirmation: PhoneConfirmation get() = ability.confirmation

    /** Opens the dialer with the number filled in; the owner presses call himself. */
    class Dial internal constructor(val number: PhoneNumber, val launch: PhoneLaunch) : PhoneAction(PhoneAbility.DIAL, launch.summary)

    /** Places the call without the dialer. Only for numbers that are [PhoneNumber.direct]. */
    class Call internal constructor(val number: PhoneNumber, val launch: PhoneLaunch) : PhoneAction(PhoneAbility.CALL, launch.summary)

    /** Opens the SMS app with recipient and text filled in; the owner presses send himself. */
    class SmsDraft internal constructor(val number: PhoneNumber, val text: String, val launch: PhoneLaunch) :
        PhoneAction(PhoneAbility.SMS_DRAFT, launch.summary)

    /** Sends the text itself. Into how many parts the network splits it is known only on the phone. */
    class SmsSend internal constructor(val number: PhoneNumber, val text: String, summary: String) :
        PhoneAction(PhoneAbility.SMS_SEND, summary)

    class CallLog internal constructor(val filter: PhoneCallFilter, val limit: Int, summary: String) :
        PhoneAction(PhoneAbility.CALL_LOG, summary)

    class SmsInbox internal constructor(val unreadOnly: Boolean, val limit: Int, summary: String) :
        PhoneAction(PhoneAbility.SMS_READ, summary)

    class CallControl internal constructor(val command: PhoneCallCommand) : PhoneAction(PhoneAbility.CALL_CONTROL, command.words + ".")

    /** Answers through the reply action the other app put on its own notification. */
    class NotificationReply internal constructor(val notificationKey: String, val text: String, summary: String) :
        PhoneAction(PhoneAbility.NOTIFICATION_REPLY, summary)

    class RunScript internal constructor(val script: PhoneAppScript) : PhoneAction(PhoneAbility.APP_SCRIPT, script.summary) {
        override val confirmation: PhoneConfirmation get() = script.confirmation
    }

    override fun toString(): String = "PhoneAction(${ability.name}, content=redacted)"
}

sealed interface PhoneActionResult {
    data class Ready(val action: PhoneAction) : PhoneActionResult
    /** [sentence] says in the owner's language why nothing was prepared. */
    data class Refused(val sentence: String) : PhoneActionResult
}

/**
 * Builds the checked actions. Pure Kotlin; every input is treated as untrusted (a dictated number, a contact's
 * name, a text a model proposed). Nothing is corrected silently: what cannot be taken as it is, is refused.
 *
 * Sources (read 2026-12-18): Android, "Common intents" – `ACTION_DIAL` and `ACTION_CALL` with a `tel:` address
 * ("The ACTION_CALL action requires that you add the CALL_PHONE permission"), `ACTION_SENDTO` with `smsto:` and the
 * extra `sms_body` ("If you want to make sure that your intent is handled only by a text messaging app … use the
 * ACTION_SENDTO action and include the "smsto:" data scheme"). Android reference, Intent.ACTION_CALL: "this Intent
 * cannot be used to call emergency numbers. Applications can dial emergency numbers using ACTION_DIAL, however."
 */
object PhoneActions {
    const val ACTION_DIAL = "android.intent.action.DIAL"
    const val ACTION_CALL = "android.intent.action.CALL"
    const val ACTION_SENDTO = "android.intent.action.SENDTO"
    const val EXTRA_SMS_BODY = "sms_body"
    const val MAX_CALLS = 50
    const val MAX_MESSAGES = 20
    const val MAX_KEY = 300

    private const val NOT_DIRECT_CALL = "Kurznummern, Notrufe und kostenpflichtige Mehrwertnummern rufe ich nicht direkt an. " +
        "Dafür öffne ich nur die Wähltastatur."
    private const val NOT_DIRECT_TEXT = "An Kurznummern und kostenpflichtige Mehrwertnummern sende ich keine SMS selbst. " +
        "Dafür öffne ich nur einen Entwurf in der SMS-App."
    private const val TEXT_REFUSED = "Den Text kann ich so nicht übernehmen: Er ist leer, zu lang oder enthält " +
        "Steuerzeichen oder unsichtbare Zeichen."

    /** [name]: how the owner calls the person, or empty; only shown, never dialled. */
    fun dial(rawNumber: String, name: String = ""): PhoneActionResult = number(rawNumber) { number ->
        PhoneActionResult.Ready(PhoneAction.Dial(number, PhoneLaunch(ACTION_DIAL, "tel:" + number.dial, "", emptyMap(),
            "Wähltastatur mit der Nummer ${who(number, name)} öffnen. Auf Anrufen tippst du selbst.")))
    }

    fun call(rawNumber: String, name: String = ""): PhoneActionResult = number(rawNumber) { number ->
        if (!number.direct) PhoneActionResult.Refused(NOT_DIRECT_CALL)
        else PhoneActionResult.Ready(PhoneAction.Call(number, PhoneLaunch(ACTION_CALL, "tel:" + number.dial, "", emptyMap(),
            "${who(number, name)} jetzt direkt anrufen.")))
    }

    fun smsDraft(rawNumber: String, rawText: String, name: String = ""): PhoneActionResult = number(rawNumber) { number ->
        val text = PhoneText.message(rawText, PhoneText.MAX_SMS)
        if (text == null) PhoneActionResult.Refused(TEXT_REFUSED)
        else PhoneActionResult.Ready(PhoneAction.SmsDraft(number, text, PhoneLaunch(ACTION_SENDTO, "smsto:" + number.dial, "",
            mapOf(EXTRA_SMS_BODY to text),
            "SMS-Entwurf an ${who(number, name)} öffnen: „$text“. Auf Senden tippst du selbst.")))
    }

    fun smsSend(rawNumber: String, rawText: String, name: String = ""): PhoneActionResult = number(rawNumber) { number ->
        val text = PhoneText.message(rawText, PhoneText.MAX_SMS)
        when {
            !number.direct -> PhoneActionResult.Refused(NOT_DIRECT_TEXT)
            text == null -> PhoneActionResult.Refused(TEXT_REFUSED)
            else -> PhoneActionResult.Ready(PhoneAction.SmsSend(number, text,
                "SMS an ${who(number, name)} senden: „$text“. Das kann je nach Tarif und Länge etwas kosten."))
        }
    }

    fun callLog(filter: PhoneCallFilter, limit: Int = 10): PhoneActionResult =
        if (limit !in 1..MAX_CALLS) PhoneActionResult.Refused("Ich lese höchstens $MAX_CALLS Einträge der Anrufliste auf einmal.")
        else PhoneActionResult.Ready(PhoneAction.CallLog(filter, limit,
            "Aus der Anrufliste ${filter.words} lesen (höchstens $limit Einträge)."))

    fun smsInbox(unreadOnly: Boolean, limit: Int = 5): PhoneActionResult =
        if (limit !in 1..MAX_MESSAGES) PhoneActionResult.Refused("Ich lese höchstens $MAX_MESSAGES SMS auf einmal.")
        else PhoneActionResult.Ready(PhoneAction.SmsInbox(unreadOnly, limit,
            (if (unreadOnly) "Die ungelesenen SMS" else "Die letzten SMS") + " im Eingang lesen (höchstens $limit)."))

    fun callControl(command: PhoneCallCommand): PhoneActionResult = PhoneActionResult.Ready(PhoneAction.CallControl(command))

    /**
     * [notificationKey]: the key Android gave the notification; [appLabel] and [recipient] are third-party data and
     * only shown. Refused when the key is not a plain bounded line or the text does not pass.
     */
    fun notificationReply(notificationKey: String, appLabel: String, recipient: String, rawText: String): PhoneActionResult {
        if (notificationKey.isEmpty() || notificationKey.length > MAX_KEY || !PhoneText.visibleLine(notificationKey))
            return PhoneActionResult.Refused("Diese Benachrichtigung kann ich nicht mehr zuordnen.")
        val app = PhoneText.label(appLabel)
        val to = PhoneText.label(recipient)
        if (app.isEmpty() || to.isEmpty()) return PhoneActionResult.Refused("Mir fehlt die App oder der Empfänger der Antwort.")
        val text = PhoneText.message(rawText, PhoneText.MAX_REPLY) ?: return PhoneActionResult.Refused(TEXT_REFUSED)
        return PhoneActionResult.Ready(PhoneAction.NotificationReply(notificationKey, text,
            "$to über die Benachrichtigung von $app antworten: „$text“."))
    }

    fun runScript(script: PhoneAppScript): PhoneActionResult = PhoneActionResult.Ready(PhoneAction.RunScript(script))

    private inline fun number(raw: String, then: (PhoneNumber) -> PhoneActionResult): PhoneActionResult =
        when (val parsed = PhoneNumbers.parse(raw)) {
            is PhoneNumberResult.Valid -> then(parsed.number)
            is PhoneNumberResult.Refused -> PhoneActionResult.Refused(parsed.problem.sentence)
        }

    /** „Anna (+43660…)“ – the name is the owner's word for the person, the number is what is really dialled. */
    private fun who(number: PhoneNumber, name: String): String {
        val shown = PhoneText.label(name)
        return if (shown.isEmpty()) number.dial else "$shown (${number.dial})"
    }
}
