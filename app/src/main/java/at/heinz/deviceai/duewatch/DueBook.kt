package at.heinz.deviceai.duewatch

import at.heinz.deviceai.duewatch.law.DueAuthority
import at.heinz.deviceai.duewatch.law.DueDelivery
import at.heinz.deviceai.duewatch.law.DueRemedy
import org.json.JSONArray
import org.json.JSONObject
import java.security.SecureRandom
import java.time.LocalDate
import java.time.LocalTime
import java.util.Locale

/** What the lane knows about the calendar entry of an entry; the calendar itself is only read, never written. */
internal enum class DueCalendarState { NONE, OPENED, CONFIRMED, NOT_FOUND, WRONG_DAY }

/**
 * One entry of the book: a deadline ([DueKind.DEADLINE], computed or a fixed day) or a plan ([DueKind.PLAN], the
 * owner's own words). [steps]: the lines of the board of a computed deadline, at most 8 × 160 characters; empty for a
 * fixed day and for plans. [marker]: „CF-“ (deadline) or „CV-“ (plan) and the id in capitals, written into the
 * description of the calendar entry so that the lane can find it again.
 */
internal data class DueEntry(
    val id: String,
    val kind: DueKind,
    val title: String,
    val due: LocalDate,
    val time: LocalTime? = null,
    val later: LocalDate? = null,
    val laterIf: String? = null,
    val served: LocalDate? = null,
    val delivery: DueDelivery? = null,
    val length: String? = null,
    val authority: DueAuthority? = null,
    val remedy: DueRemedy? = null,
    val exception: Boolean? = null,
    val steps: List<String> = emptyList(),
    val created: String = "",
    val marker: String = markerOf(kind, id),
    val calendar: DueCalendarState = DueCalendarState.NONE,
    val vorfrist: LocalDate? = null,
    val done: Boolean = false,
    val doneAt: LocalDate? = null,
) {
    /** A deadline the lane computed itself (only those have a calculation to show, G14). */
    val computed: Boolean get() = kind == DueKind.DEADLINE && steps.isNotEmpty()

    companion object {
        fun markerOf(kind: DueKind, id: String): String =
            (if (kind == DueKind.DEADLINE) "CF-" else "CV-") + id.uppercase(Locale.ROOT)
    }
}

/** Where the book lies: one text, read anew for every question. */
internal interface DueStore {
    fun read(): String?
    fun write(text: String)
    fun delete()
}

internal sealed interface AddResult {
    data class Added(val entry: DueEntry) : AddResult
    /** 100 open entries: the 101st is refused. */
    data object Full : AddResult
    /** The book cannot be read: nothing is written (G12). */
    data object Broken : AddResult
}

/**
 * The book of deadlines and plans (JSON v1, specification § 6.4). Read anew with [open] before every question, so the
 * briefing and the greeting always see the lane's state. A file that cannot be read, or another version, makes the
 * book [broken]: then it is **never** written – not even emptied – so nothing of the owner's is lost.
 *
 * Limits: at most [MAX_OPEN] open entries; at most [MAX_DONE] done ones, which stay visible [DONE_DAYS] days and go
 * with the next write after that.
 */
internal class DueBook(private val store: DueStore, private val today: () -> LocalDate) {
    var broken: Boolean = false
        private set
    private var entries: List<DueEntry> = emptyList()

    /** Reads the book anew. */
    fun open(): DueBook {
        val text = try {
            store.read()
        } catch (e: Exception) {
            return markBroken()
        }
        if (text == null) {
            broken = false
            entries = emptyList()
            return this
        }
        val read = decode(text) ?: return markBroken()
        broken = false
        entries = read
        return this
    }

    private fun markBroken(): DueBook {
        broken = true
        entries = emptyList()
        return this
    }

    /** All visible entries: open ones by day and time, then done ones of the last [DONE_DAYS] days. */
    fun all(): List<DueEntry> = sorted(entries.filter { visible(it) })

    /** The open entries by day and time. */
    fun openEntries(filter: DueFilter = DueFilter.ALL): List<DueEntry> =
        sorted(entries.filter { !it.done && matches(it, filter) })

    fun byId(id: String): DueEntry? = entries.firstOrNull { it.id == id }

    fun add(entry: DueEntry): AddResult {
        if (broken) return AddResult.Broken
        if (entries.count { !it.done } >= MAX_OPEN) return AddResult.Full
        val fresh = if (entries.any { it.id == entry.id }) entry.copy(id = newId(entries), marker = "") else entry
        val stored = fresh.copy(
            title = DueText.sanitize(fresh.title).take(80).trim(),
            marker = DueEntry.markerOf(fresh.kind, fresh.id),
            steps = fresh.steps.take(MAX_STEPS).map { it.take(MAX_STEP_CHARS) },
        )
        save(entries + stored)
        return AddResult.Added(stored)
    }

    /**
     * „Rechne die Frist neu“: [entry] takes the place of [id] in one write (the old one goes, the new one keeps its own
     * id and marker, so the old calendar entry is never taken for the new one).
     */
    fun replace(id: String, entry: DueEntry): AddResult {
        if (broken) return AddResult.Broken
        val rest = entries.filter { it.id != id }
        if (rest.count { !it.done } >= MAX_OPEN) return AddResult.Full
        val fresh = if (rest.any { it.id == entry.id } || entry.id == id) entry.copy(id = newId(entries)) else entry
        val stored = fresh.copy(
            title = DueText.sanitize(fresh.title).take(80).trim(),
            marker = DueEntry.markerOf(fresh.kind, fresh.id),
            steps = fresh.steps.take(MAX_STEPS).map { it.take(MAX_STEP_CHARS) },
        )
        save(rest + stored)
        return AddResult.Added(stored)
    }

    /** Marks [id] done; null when there is no such open entry or the book is broken. */
    fun done(id: String): DueEntry? = change(id) { if (it.done) null else it.copy(done = true, doneAt = today()) }

    /** Moves a plan to [day] and [time]; deadlines are never moved (G9) – null then. */
    fun move(id: String, day: LocalDate, time: LocalTime?): DueEntry? =
        change(id) { if (it.kind != DueKind.PLAN || it.done) null else it.copy(due = day, time = time, calendar = DueCalendarState.NONE) }

    /** Replaces an entry with a changed copy of itself (calendar state, Vorfrist); the id stays. */
    fun update(entry: DueEntry): DueEntry? = change(entry.id) { entry }

    fun remove(id: String): DueEntry? {
        if (broken) return null
        val gone = entries.firstOrNull { it.id == id } ?: return null
        save(entries.filter { it.id != id })
        return gone
    }

    /** Removes every entry of [filter]; [DueFilter.ALL] deletes the file itself. The number removed, or null if broken. */
    fun removeAll(filter: DueFilter): Int? {
        if (broken) return null
        val gone = entries.filter { matches(it, filter) }
        if (filter == DueFilter.ALL) {
            store.delete()
            entries = emptyList()
        } else {
            save(entries - gone.toSet())
        }
        return gone.size
    }

    /**
     * The open entries [ref] names: the title equals it, contains it or begins with it, case and umlaut spelling
     * ignored; an exact title wins over a part.
     */
    fun find(ref: String, kind: DueKind? = null): List<DueEntry> {
        val wanted = folded(ref)
        if (wanted.isEmpty()) return emptyList()
        val candidates = openEntries().filter { kind == null || it.kind == kind }
        val exact = candidates.filter { folded(it.title) == wanted }
        if (exact.isNotEmpty()) return exact
        return candidates.filter { entry ->
            val title = folded(entry.title)
            title.contains(wanted) || wanted.contains(title) && title.length >= 3
        }
    }

    private fun change(id: String, how: (DueEntry) -> DueEntry?): DueEntry? {
        if (broken) return null
        val old = entries.firstOrNull { it.id == id } ?: return null
        val new = how(old) ?: return null
        save(entries.map { if (it.id == id) new else it })
        return new
    }

    private fun save(list: List<DueEntry>) {
        check(!broken) { "a broken book is never written" }
        val keep = trimmed(list)
        store.write(encode(keep))
        entries = keep
    }

    /** Done entries older than [DONE_DAYS] days go; of the rest at most [MAX_DONE], the newest. */
    private fun trimmed(list: List<DueEntry>): List<DueEntry> {
        val done = list.filter { it.done && visible(it) }
            .sortedByDescending { it.doneAt ?: LocalDate.MIN }
            .take(MAX_DONE)
            .toSet()
        return list.filter { !it.done || it in done }
    }

    private fun visible(entry: DueEntry): Boolean =
        !entry.done || (entry.doneAt ?: LocalDate.MIN) >= today().minusDays(DONE_DAYS)

    private fun matches(entry: DueEntry, filter: DueFilter): Boolean = when (filter) {
        DueFilter.ALL -> true
        DueFilter.DEADLINES -> entry.kind == DueKind.DEADLINE
        DueFilter.PLANS -> entry.kind == DueKind.PLAN
    }

    private fun sorted(list: List<DueEntry>): List<DueEntry> =
        list.sortedWith(compareBy<DueEntry>({ it.done }, { it.due }, { it.time ?: LocalTime.MIN }, { it.title }))

    companion object {
        const val VERSION = 1
        const val MAX_OPEN = 100
        const val MAX_DONE = 50
        const val DONE_DAYS = 30L
        const val MAX_STEPS = 8
        const val MAX_STEP_CHARS = 160
        private const val ID_CHARS = "abcdefghijklmnopqrstuvwxyz0123456789"
        private val random = SecureRandom()

        /** A new id of 6 characters [a-z0-9] that no entry of [taken] has. */
        fun newId(taken: List<DueEntry> = emptyList()): String {
            while (true) {
                val id = buildString { repeat(6) { append(ID_CHARS[random.nextInt(ID_CHARS.length)]) } }
                if (taken.none { it.id == id }) return id
            }
        }

        private fun folded(text: String): String = DueText.sanitize(text).lowercase(Locale.GERMAN)
            .replace("ä", "ae").replace("ö", "oe").replace("ü", "ue").replace("ß", "ss")
            .replace(Regex("^(der|die|das|den|dem|meine[nmr]?|mein) "), "").trim()

        fun encode(list: List<DueEntry>): String {
            val array = JSONArray()
            for (e in list) {
                val o = JSONObject()
                o.put("id", e.id)
                o.put("kind", e.kind.name)
                o.put("title", e.title)
                o.put("due", e.due.toString())
                o.put("time", e.time?.toString() ?: JSONObject.NULL)
                o.put("later", e.later?.toString() ?: JSONObject.NULL)
                o.put("laterIf", e.laterIf ?: JSONObject.NULL)
                o.put("served", e.served?.toString() ?: JSONObject.NULL)
                o.put("delivery", e.delivery?.name ?: JSONObject.NULL)
                o.put("length", e.length ?: JSONObject.NULL)
                o.put("authority", e.authority?.name ?: JSONObject.NULL)
                o.put("remedy", e.remedy?.name ?: JSONObject.NULL)
                o.put("exception", e.exception ?: JSONObject.NULL)
                o.put("steps", JSONArray().also { steps -> e.steps.forEach { steps.put(it) } })
                o.put("created", e.created)
                o.put("marker", e.marker)
                o.put("calendar", e.calendar.name)
                o.put("vorfrist", e.vorfrist?.toString() ?: JSONObject.NULL)
                o.put("done", e.done)
                o.put("doneAt", e.doneAt?.toString() ?: JSONObject.NULL)
                array.put(o)
            }
            return JSONObject().put("v", VERSION).put("entries", array).toString()
        }

        /** The entries of [text]; null for anything that is not a complete book of version 1. */
        fun decode(text: String): List<DueEntry>? = try {
            val root = JSONObject(text)
            if (root.isNull("v") || root.get("v") !is Number || root.getInt("v") != VERSION) {
                null
            } else {
                val array = root.getJSONArray("entries")
                List(array.length()) { i -> entry(array.getJSONObject(i)) }
            }
        } catch (e: Exception) {
            null
        }

        private fun entry(o: JSONObject): DueEntry {
            val kind = DueKind.valueOf(o.getString("kind"))
            val id = o.getString("id")
            require(id.matches(Regex("[a-z0-9]{6}")))
            val steps = if (o.isNull("steps")) emptyList() else o.getJSONArray("steps").let { a -> List(a.length()) { a.getString(it) } }
            return DueEntry(
                id = id,
                kind = kind,
                title = o.getString("title"),
                due = LocalDate.parse(o.getString("due")),
                time = text(o, "time")?.let(LocalTime::parse),
                later = text(o, "later")?.let(LocalDate::parse),
                laterIf = text(o, "laterIf"),
                served = text(o, "served")?.let(LocalDate::parse),
                delivery = text(o, "delivery")?.let(DueDelivery::valueOf),
                length = text(o, "length"),
                authority = text(o, "authority")?.let(DueAuthority::valueOf),
                remedy = text(o, "remedy")?.let(DueRemedy::valueOf),
                exception = if (o.isNull("exception")) null else o.getBoolean("exception"),
                steps = steps,
                created = text(o, "created").orEmpty(),
                marker = text(o, "marker") ?: DueEntry.markerOf(kind, id),
                calendar = text(o, "calendar")?.let(DueCalendarState::valueOf) ?: DueCalendarState.NONE,
                vorfrist = text(o, "vorfrist")?.let(LocalDate::parse),
                done = !o.isNull("done") && o.getBoolean("done"),
                doneAt = text(o, "doneAt")?.let(LocalDate::parse),
            )
        }

        /** A text value; missing and JSON null are null alike (the JVM's and Android's org.json differ there). */
        private fun text(o: JSONObject, key: String): String? = if (o.isNull(key)) null else o.getString(key)
    }
}
