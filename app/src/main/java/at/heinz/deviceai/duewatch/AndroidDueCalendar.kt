package at.heinz.deviceai.duewatch

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.provider.CalendarContract
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset

/**
 * The calendar of the device, as the lane may use it: its own editor with a proposal (`ACTION_INSERT` – the owner
 * saves there himself; the app writes, changes and deletes nothing in the calendar and needs no WRITE_CALENDAR), and a
 * read of the instances around a day to find the entry again by its marker in the description (READ_CALENDAR, already
 * in the manifest, asked at runtime by the lane).
 *
 * All-day entries are stored by the calendar at midnight UTC, so their day is read as a UTC date; timed ones in the
 * device's zone. Whether a particular calendar app (Samsung) keeps the description and puts an all-day proposal on the
 * right day is to be confirmed on the device (specification § 13); the read-back reports a wrong day either way.
 */
internal class AndroidDueCalendar(
    private val context: Context,
    private val launch: (Intent) -> Boolean,
    private val zone: () -> ZoneId = { ZoneId.systemDefault() },
) : DueCalendarPort {

    override fun open(d: CalendarDraft): Boolean {
        val intent = Intent(Intent.ACTION_INSERT)
            .setData(CalendarContract.Events.CONTENT_URI)
            .putExtra(CalendarContract.Events.TITLE, d.title)
            .putExtra(CalendarContract.Events.DESCRIPTION, d.description)
            .putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, d.beginMillis)
            .putExtra(CalendarContract.EXTRA_EVENT_END_TIME, d.endMillis)
            .putExtra(CalendarContract.EXTRA_EVENT_ALL_DAY, d.allDay)
        return try {
            launch(intent)
        } catch (error: RuntimeException) {
            false
        }
    }

    override fun find(marker: String, day: LocalDate): CalendarFind? {
        if (context.checkSelfPermission(Manifest.permission.READ_CALENDAR) != PackageManager.PERMISSION_GRANTED) return null
        val here = zone()
        val begin = day.minusDays(1).atStartOfDay(here).toInstant().toEpochMilli()
        val end = day.plusDays(2).atStartOfDay(here).toInstant().toEpochMilli()
        val projection = arrayOf(CalendarContract.Instances.TITLE, CalendarContract.Instances.DESCRIPTION,
            CalendarContract.Instances.BEGIN, CalendarContract.Instances.ALL_DAY)
        return try {
            val days = ArrayList<LocalDate>()
            CalendarContract.Instances.query(context.contentResolver, projection, begin, end)?.use { cursor ->
                var rows = 0
                while (cursor.moveToNext() && rows < MAX_ROWS) {
                    rows++
                    if (!DueCalendar.carries(cursor.getString(1), marker)) continue
                    val start = Instant.ofEpochMilli(cursor.getLong(2))
                    days += if (cursor.getInt(3) != 0) start.atZone(ZoneOffset.UTC).toLocalDate() else start.atZone(here).toLocalDate()
                }
            } ?: return null
            DueCalendar.judge(days, day)
        } catch (error: SecurityException) {
            null
        } catch (error: RuntimeException) {
            null
        }
    }

    private companion object {
        /** Three days of a full calendar are a few dozen rows; more are not read. */
        const val MAX_ROWS = 500
    }
}
