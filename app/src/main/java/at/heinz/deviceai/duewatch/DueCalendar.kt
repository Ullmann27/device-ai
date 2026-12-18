package at.heinz.deviceai.duewatch

import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset

/**
 * A proposal for the calendar's own editor. The app writes nothing into the calendar: the owner saves the entry there
 * himself. [marker] stands in [description], so that the lane can find the entry again by reading.
 */
internal data class CalendarDraft(
    val title: String,
    val description: String,
    val beginMillis: Long,
    val endMillis: Long,
    val allDay: Boolean,
    val marker: String,
)

internal sealed interface CalendarFind {
    data class FoundOn(val day: LocalDate) : CalendarFind
    data object NotFound : CalendarFind
}

/** The calendar as the lane sees it: open its editor with a proposal, and read whether an entry is there. */
internal interface DueCalendarPort {
    /** Opens the calendar's editor; false when no calendar app takes it. */
    fun open(d: CalendarDraft): Boolean

    /** The day of the entry with [marker] around [day]; null when the calendar cannot be read (no right, an error). */
    fun find(marker: String, day: LocalDate): CalendarFind?
}

internal object DueCalendar {
    /** A plan with a time becomes an entry of this length. */
    const val TIMED_MINUTES = 15L

    /** The marker of an entry's Vorfrist („CF-K7Q2MX-V“). */
    fun vorfristMarker(entry: DueEntry): String = entry.marker + "-V"

    /**
     * The proposal for [entry]: a deadline (and a plan without a time) is all-day on its day, from midnight UTC to the
     * next midnight UTC – the calendar's own convention for all-day entries (CalendarContract.Events: an all-day event
     * lies on UTC midnight boundaries; the editor reads its begin as a UTC date, and [AndroidDueCalendar] reads it back
     * the same way). Local midnight would land on the day before east of UTC. A plan with a time is a 15-minute
     * appointment at that time in [zone]. [vorfrist]: the Vorfrist entry of a deadline instead.
     */
    fun draft(entry: DueEntry, zone: ZoneId, vorfrist: Boolean = false): CalendarDraft {
        val day = if (vorfrist) entry.vorfrist ?: entry.due else entry.due
        val marker = if (vorfrist) vorfristMarker(entry) else entry.marker
        val title = if (vorfrist) DueText.vorfristTitle(entry) else DueText.calendarTitle(entry)
        val description = DueText.calendarDescription(entry, marker)
        val time = if (entry.kind == DueKind.PLAN && !vorfrist) entry.time else null
        return if (time == null) {
            val begin = day.atStartOfDay(ZoneOffset.UTC)
            CalendarDraft(title, description, begin.toInstant().toEpochMilli(), begin.plusDays(1).toInstant().toEpochMilli(),
                allDay = true, marker = marker)
        } else {
            val begin = day.atTime(time).atZone(zone)
            CalendarDraft(title, description, begin.toInstant().toEpochMilli(),
                begin.plusMinutes(TIMED_MINUTES).toInstant().toEpochMilli(), allDay = false, marker = marker)
        }
    }

    /** A recurring reminder's first appointment: the owner's words; the repetition is set in the calendar. All-day as [draft]. */
    fun firstOfRecurring(what: String, day: LocalDate, time: java.time.LocalTime?, zone: ZoneId): CalendarDraft {
        val title = DueText.sanitize(what).take(80)
        val description = "Vorgeschlagen von Continuum. Die Wiederholung stellst du hier im Kalender ein."
        return if (time == null) {
            val begin = day.atStartOfDay(ZoneOffset.UTC)
            CalendarDraft(title, description, begin.toInstant().toEpochMilli(), begin.plusDays(1).toInstant().toEpochMilli(),
                allDay = true, marker = "")
        } else {
            val begin = day.atTime(time).atZone(zone)
            CalendarDraft(title, description, begin.toInstant().toEpochMilli(),
                begin.plusMinutes(TIMED_MINUTES).toInstant().toEpochMilli(), allDay = false, marker = "")
        }
    }

    /** true when [description] carries [marker] as a whole word (the Vorfrist's „…-V“ is not the entry's marker). */
    fun carries(description: String?, marker: String): Boolean {
        if (description.isNullOrEmpty() || marker.isEmpty()) return false
        return Regex("(?<![A-Za-z0-9-])" + Regex.escape(marker) + "(?![A-Za-z0-9-])").containsMatchIn(description)
    }

    /**
     * Of the days on which entries with the marker were found, the one that counts: [day] itself when it is among
     * them, else the first; [CalendarFind.NotFound] when none.
     */
    fun judge(found: List<LocalDate>, day: LocalDate): CalendarFind = when {
        day in found -> CalendarFind.FoundOn(day)
        found.isNotEmpty() -> CalendarFind.FoundOn(found.sorted().first())
        else -> CalendarFind.NotFound
    }
}
