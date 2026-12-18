package at.heinz.deviceai.legal.casefile

import java.time.LocalDate

/**
 * The time line of the file: the papers by their own dates, and every date that literally stands in a verified
 * passage, each with its place.
 *
 * No date comes from a model or from a paraphrase – only from [CaseDocument.date] (given by whoever registered the
 * paper) and from [CaseFigures.dates] over [CaseStatement.quote]. A passage that names two dates appears under both;
 * which of them is the date of which event is for the reader, so each entry shows the passage itself.
 */
internal object CaseTimeline {
    enum class Source { PAPER, PASSAGE }

    /** [statement]: null for a paper's own date. [place]: the paper, or paper, page and paragraph of the passage. */
    data class Entry(val date: LocalDate, val source: Source, val documentId: String, val statement: CaseStatement?, val place: String) {
        val written: String get() = CaseFigures.written(date)
    }

    const val MAX_ENTRIES = 600

    /** In order of date; on one day the papers first, then the passages in the order of the file. */
    fun of(file: CaseFile): List<Entry> {
        val order = file.documents.withIndex().associate { it.value.id to it.index }
        val entries = ArrayList<Entry>()
        file.documents.forEach { document ->
            document.date?.let { entries.add(Entry(it, Source.PAPER, document.id, null, file.documentLabel(document.id))) }
        }
        file.statements.forEach { statement ->
            CaseFigures.dates(statement.quote).map { it.date }.distinct().forEach { date ->
                entries.add(Entry(date, Source.PASSAGE, statement.documentId, statement, file.place(statement)))
            }
        }
        val position = file.statements.withIndex().associate { it.value.id to it.index }
        return entries.sortedWith(compareBy<Entry> { it.date }.thenBy { it.source.ordinal }
            .thenBy { order.getValue(it.documentId) }.thenBy { it.statement?.let { s -> position.getValue(s.id) } ?: -1 })
            .take(MAX_ENTRIES)
    }

    /** Days on which passages of different papers name the same date – where the papers meet, or collide. */
    fun sharedDays(entries: List<Entry>): Map<LocalDate, List<Entry>> =
        entries.filter { it.source == Source.PASSAGE }.groupBy { it.date }.filterValues { day -> day.map { it.documentId }.distinct().size > 1 }
}
