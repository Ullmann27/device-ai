package at.heinz.deviceai.phone

import java.time.Instant
import java.time.ZonedDateTime
import java.time.temporal.ChronoUnit

/**
 * What the owner hears and reads when he asks for his call log or his SMS. Pure Kotlin. Every name, number and text
 * is third-party data: it passes [PhoneText.label] (no invisible characters, no brackets of the stage language, bounded
 * length), and nothing is invented – an empty list is said as empty, a withheld number as „unbekannte Nummer“.
 */
internal object PhoneReadouts {
    const val MAX_BODY = 300
    private const val MAX_WHO = 40

    fun callLog(filter: PhoneCallFilter, entries: List<PhoneCallEntry>, now: ZonedDateTime): String {
        if (entries.isEmpty()) return when (filter) {
            PhoneCallFilter.ALL -> "Die Anrufliste ist leer."
            PhoneCallFilter.MISSED -> "In der Anrufliste steht kein verpasster Anruf."
            PhoneCallFilter.INCOMING -> "In der Anrufliste steht kein eingegangener Anruf."
            PhoneCallFilter.OUTGOING -> "In der Anrufliste steht kein Anruf, den du selbst geführt hast."
        }
        val head = when (filter) {
            PhoneCallFilter.ALL -> "Die letzten Anrufe"
            PhoneCallFilter.MISSED -> "Verpasste Anrufe"
            PhoneCallFilter.INCOMING -> "Eingegangene Anrufe"
            PhoneCallFilter.OUTGOING -> "Deine eigenen Anrufe"
        }
        return "$head, neueste zuerst:\n" + entries.joinToString("\n") { entry ->
            val kind = if (filter == PhoneCallFilter.MISSED || filter == PhoneCallFilter.OUTGOING) "" else ", " + entry.kind.words
            "• " + who(entry.name, entry.number) + kind + ", " + whenSaid(entry.atEpochMillis, now) + duration(entry)
        }
    }

    fun smsInbox(unreadOnly: Boolean, entries: List<PhoneSmsEntry>, now: ZonedDateTime): String {
        if (entries.isEmpty()) return if (unreadOnly) "Du hast keine ungelesenen SMS." else "Im SMS-Eingang liegt keine SMS."
        val head = if (unreadOnly) "Ungelesene SMS" else "Die letzten SMS"
        return "$head, neueste zuerst:\n" + entries.joinToString("\n") { entry ->
            val body = PhoneText.label(entry.body, MAX_BODY)
            "• Von " + who(entry.sender, null) + ", " + whenSaid(entry.atEpochMillis, now) + ": " +
                (if (body.isEmpty()) "(ohne lesbaren Text)" else "„$body“")
        }
    }

    /** „Anna“, „0660 1234567“, or „unbekannte Nummer“ when Android has neither. */
    fun who(name: String?, number: String?): String {
        name?.let { PhoneText.label(it, MAX_WHO) }?.takeIf { it.isNotEmpty() }?.let { return it }
        number?.let { PhoneText.label(it, MAX_WHO) }?.takeIf { it.isNotEmpty() }?.let { return it }
        return "unbekannte Nummer"
    }

    /** „heute um 14:05“, „gestern um 9:15“, „am 12.12. um 18:30“, „am 12.12.2025 um 18:30“ – in the phone's zone. */
    fun whenSaid(atEpochMillis: Long, now: ZonedDateTime): String {
        val at = Instant.ofEpochMilli(atEpochMillis).atZone(now.zone)
        val time = "${at.hour}:" + at.minute.toString().padStart(2, '0')
        val days = ChronoUnit.DAYS.between(at.toLocalDate(), now.toLocalDate())
        return when {
            days == 0L -> "heute um $time"
            days == 1L -> "gestern um $time"
            at.year == now.year -> "am ${at.dayOfMonth}.${at.monthValue}. um $time"
            else -> "am ${at.dayOfMonth}.${at.monthValue}.${at.year} um $time"
        }
    }

    private fun duration(entry: PhoneCallEntry): String {
        if (entry.kind != PhoneCallKind.INCOMING && entry.kind != PhoneCallKind.OUTGOING) return ""
        val seconds = entry.durationSeconds
        return when {
            seconds <= 0L -> ""
            seconds < 60L -> ", unter einer Minute"
            seconds < 120L -> ", 1 Minute"
            else -> ", ${seconds / 60} Minuten"
        }
    }
}
