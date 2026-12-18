package at.heinz.deviceai.phone

import at.heinz.deviceai.sending.OwnerContactPhone
import java.time.ZonedDateTime

/**
 * What the phone is doing right now, as Android's audio mode tells it without any permission
 * (AudioManager.getMode(); reading the call state itself would need READ_PHONE_STATE, which this app does not request).
 */
enum class PhoneCallState {
    /** No call, nothing rings. */
    IDLE,
    RINGING,
    /** A call over the phone network is running. */
    IN_CALL,
    /** A call of an app (internet call, video chat) is running; telephony cannot answer or end it. */
    IN_APP_CALL,
    /** The mode says nothing reliable (call screening, unknown values, no audio service). */
    UNKNOWN
}

object PhoneCallStates {
    /**
     * Values of AudioManager (Android reference, read 2026-12-18): MODE_NORMAL 0, MODE_RINGTONE 1, MODE_IN_CALL 2,
     * MODE_IN_COMMUNICATION 3, MODE_CALL_SCREENING 4, MODE_CALL_REDIRECT 5, MODE_COMMUNICATION_REDIRECT 6. During call
     * screening nobody has picked up yet, but the call is connected to the screening app: neither „rings“ nor „runs“
     * is true, so it counts as unknown.
     */
    fun of(audioMode: Int): PhoneCallState = when (audioMode) {
        0 -> PhoneCallState.IDLE
        1 -> PhoneCallState.RINGING
        2, 5 -> PhoneCallState.IN_CALL
        3, 6 -> PhoneCallState.IN_APP_CALL
        else -> PhoneCallState.UNKNOWN
    }
}

enum class PhoneCallKind(val words: String) {
    INCOMING("angenommen"),
    OUTGOING("von dir"),
    MISSED("verpasst"),
    REJECTED("abgelehnt"),
    BLOCKED("blockiert"),
    VOICEMAIL("Mailbox"),
    OTHER("Anruf")
}

/**
 * One row of the call log as Android keeps it. [name]: the contact name Android cached with the call, null when none;
 * [number]: null for a withheld or unknown number. Third-party data; `toString()` is redacted.
 */
class PhoneCallEntry(val name: String?, val number: String?, val kind: PhoneCallKind, val atEpochMillis: Long,
                     val durationSeconds: Long) {
    override fun toString(): String = "PhoneCallEntry(kind=$kind, content=redacted)"
}

/**
 * One received SMS. [sender]: the contact name when the address book knows the address and may be read, else the
 * address as stored. Third-party data; `toString()` is redacted.
 */
class PhoneSmsEntry(val sender: String, val body: String, val atEpochMillis: Long, val read: Boolean) {
    override fun toString(): String = "PhoneSmsEntry(read=$read, content=redacted)"
}

/** What Android reported about an SMS this app handed over. */
sealed interface PhoneSmsOutcome {
    data object Sent : PhoneSmsOutcome
    /** [reason] is a short phrase for the owner („kein Mobilfunknetz“). */
    data class Failed(val reason: String) : PhoneSmsOutcome
    /** No report within the waiting time. */
    data object Unknown : PhoneSmsOutcome
}

object PhoneSmsResults {
    const val OK = -1

    /** Result codes of SmsManager (Android reference): 1 generic failure, 2 radio off, 3 null PDU, 4 no service. */
    fun reason(code: Int): String = when (code) {
        1 -> "Android meldet einen allgemeinen Fehler beim Senden"
        2 -> "der Mobilfunk ist ausgeschaltet, zum Beispiel im Flugmodus"
        3 -> "Android konnte die Nachricht nicht zusammenstellen"
        4 -> "es gibt gerade kein Mobilfunknetz"
        else -> "Android meldet den Fehlercode $code"
    }
}

/**
 * The phone itself, as the phone lane needs it. The Android side is [AndroidPhoneDevice]; tests use a fake. Each
 * method says on which thread it may run.
 */
internal interface PhoneDevice {
    /** UI thread. What the installed package declares and was granted; the edition follows from it. */
    fun installation(): PhoneInstallation

    /** UI thread. Without any permission. */
    fun callState(): PhoneCallState

    /** The wall clock and zone of the phone, for „heute um 14:05“. */
    fun now(): ZonedDateTime

    /** UI thread. Starts the dialer, a direct call or an SMS draft. false when no app took it. */
    fun start(launch: PhoneLaunch): Boolean

    /** UI thread. Opens the call log of the phone app. false when no app took it. */
    fun openCallLog(): Boolean

    /** UI thread. Opens the SMS app. false when no app took it. */
    fun openMessages(): Boolean

    /** Work lane. The address book's phone numbers (READ_CONTACTS). */
    fun contacts(): List<OwnerContactPhone>

    /** Work lane. The newest calls first, at most [limit] (READ_CALL_LOG). */
    fun callLog(filter: PhoneCallFilter, limit: Int): List<PhoneCallEntry>

    /** Work lane. The newest received SMS first, at most [limit] (READ_SMS). */
    fun smsInbox(unreadOnly: Boolean, limit: Int): List<PhoneSmsEntry>

    /** UI thread. Into how many parts the network splits [text]; null when Android does not say. */
    fun smsParts(text: String): Int?

    /**
     * UI thread. Hands the SMS to Android (SEND_SMS). [done] is called once, on the UI thread, with what Android
     * reported – or [PhoneSmsOutcome.Unknown] after the waiting time.
     */
    fun sendSms(number: PhoneNumber, text: String, done: (PhoneSmsOutcome) -> Unit)

    /** UI thread. Asks Android to answer the ringing call (ANSWER_PHONE_CALLS). false when Android refused. */
    fun answerCall(): Boolean

    /** UI thread. Ends the running call or rejects the ringing one (ANSWER_PHONE_CALLS). false when nothing ended. */
    fun endCall(): Boolean
}
