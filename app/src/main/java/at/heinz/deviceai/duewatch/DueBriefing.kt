package at.heinz.deviceai.duewatch

import at.heinz.deviceai.cognitive.OwnerSuggestion
import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/**
 * The bridge for the briefing and the greeting: reads the book (never writes it) and gives the briefing's sentence and
 * task lines, or the greeting's one remark. The texts go only to the briefing and the greeting, never to a model.
 */
object DueBriefing {
    /** The briefing's sentence and lines for [today]; null when nothing is due or there is no book. */
    fun summary(dir: File, today: LocalDate): Pair<String?, List<String>>? {
        val book = DueBook(DueFileStore(dir)) { today }.open()
        if (book.broken) return BROKEN to listOf(BROKEN_LINE)
        return DueText.briefing(book.openEntries(), today)
    }

    /** The greeting's remark at [nowMillis] (wall clock) in [zone]; null when nothing is due soon. */
    fun greeting(dir: File, nowMillis: Long, zone: ZoneId): OwnerSuggestion? {
        val today = Instant.ofEpochMilli(nowMillis).atZone(zone).toLocalDate()
        val book = DueBook(DueFileStore(dir)) { today }.open()
        if (book.broken) return null
        return DueText.greeting(book.openEntries(), today)
    }

    private const val BROKEN = "Fristen: Meine Fristenliste lässt sich gerade nicht lesen – ich habe sie nicht verändert."
    private const val BROKEN_LINE = "Fristenliste nicht lesbar"
}
