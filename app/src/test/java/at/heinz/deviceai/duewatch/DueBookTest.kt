package at.heinz.deviceai.duewatch

import at.heinz.deviceai.duewatch.law.DueAuthority
import at.heinz.deviceai.duewatch.law.DueDelivery
import at.heinz.deviceai.duewatch.law.DueRemedy
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.file.Files
import java.time.LocalDate
import java.time.LocalTime

/** The book of § 6.4: made-up entries only. */
class DueBookTest {

    private class MemoryStore(var text: String? = null) : DueStore {
        var writes = 0
        var deletes = 0
        override fun read(): String? = text
        override fun write(text: String) {
            writes++
            this.text = text
        }
        override fun delete() {
            deletes++
            text = null
        }
    }

    private var today = LocalDate.of(2026, 12, 18)

    private fun book(store: DueStore) = DueBook(store) { today }.open()

    private fun rekurs(id: String = DueBook.newId()) = DueEntry(
        id = id, kind = DueKind.DEADLINE, title = "Rekurs", due = LocalDate.of(2027, 1, 4),
        later = LocalDate.of(2027, 1, 18), laterIf = "nur im Zivilprozess ohne Ausnahme",
        served = LocalDate.of(2026, 12, 21), delivery = DueDelivery.DEPOSITED, length = "14 Tage",
        authority = DueAuthority.COURT_UNSURE, remedy = DueRemedy.APPEAL_LIKE,
        steps = listOf("#Zustellung", "Hinterlegt, abholbereit ab Mo 21.12.2026 – gilt als zugestellt (§ 17 Abs 3 ZustG)"),
        created = "2026-12-18T10:00+01:00", calendar = DueCalendarState.CONFIRMED, vorfrist = LocalDate.of(2026, 12, 28),
    )

    private fun plan(title: String, due: LocalDate, time: LocalTime? = null) =
        DueEntry(id = DueBook.newId(), kind = DueKind.PLAN, title = title, due = due, time = time)

    @Test fun anEntryComesBackAsItWasWritten() {
        val store = MemoryStore()
        val entry = rekurs("k7q2mx")
        val added = book(store).add(entry) as AddResult.Added
        assertEquals("CF-K7Q2MX", added.entry.marker)
        val again = book(store).all().single()
        assertEquals(added.entry, again)
        val json = JSONObject(store.text!!)
        assertEquals(1, json.getInt("v"))
        val stored = json.getJSONArray("entries").getJSONObject(0)
        assertEquals("2027-01-04", stored.getString("due"))
        assertEquals("DEADLINE", stored.getString("kind"))
        assertTrue(stored.isNull("time"))
        val vignette = plan("die Vignette", LocalDate.of(2026, 12, 25), LocalTime.of(9, 0))
        val planAdded = (book(store).add(vignette) as AddResult.Added).entry
        assertTrue(planAdded.marker.startsWith("CV-"))
        assertEquals(planAdded, book(store).byId(planAdded.id))
        assertFalse(planAdded.computed)
        assertTrue(again.computed)
    }

    @Test fun entriesAreSortedByDayAndTime() {
        val store = MemoryStore()
        val b = book(store)
        b.add(plan("Paket", LocalDate.of(2027, 1, 10)))
        b.add(plan("Vignette", LocalDate.of(2026, 12, 25), LocalTime.of(15, 0)))
        b.add(plan("Installateur", LocalDate.of(2026, 12, 25), LocalTime.of(9, 0)))
        b.add(rekurs())
        assertEquals(listOf("Installateur", "Vignette", "Rekurs", "Paket"), book(store).all().map { it.title })
        assertEquals(listOf("Rekurs"), book(store).openEntries(DueFilter.DEADLINES).map { it.title })
        assertEquals(3, book(store).openEntries(DueFilter.PLANS).size)
    }

    @Test fun theHundredAndFirstOpenEntryIsRefused() {
        val store = MemoryStore()
        val b = book(store)
        repeat(DueBook.MAX_OPEN) { b.add(plan("Vorhaben $it", today.plusDays(it.toLong()))) }
        assertEquals(100, book(store).openEntries().size)
        val writes = store.writes
        assertEquals(AddResult.Full, book(store).add(plan("eins zu viel", today)))
        assertEquals(writes, store.writes)
        // Something done makes room again.
        val first = book(store).openEntries().first()
        book(store).done(first.id)
        assertTrue(book(store).add(plan("jetzt geht es", today)) is AddResult.Added)
    }

    @Test fun doneEntriesStayThirtyDaysAndAtMostFifty() {
        val store = MemoryStore()
        val b = book(store)
        repeat(60) { b.add(plan("Erledigtes $it", today)) }
        book(store).openEntries().forEach { book(store).done(it.id) }
        assertEquals(DueBook.MAX_DONE, book(store).all().count { it.done })
        assertEquals(DueBook.MAX_DONE, JSONObject(store.text!!).getJSONArray("entries").length())
        // 31 days later they are no longer shown, and they go with the next write.
        today = today.plusDays(31)
        assertTrue(book(store).all().none { it.done })
        book(store).add(plan("Neues", today))
        assertEquals(1, JSONObject(store.text!!).getJSONArray("entries").length())
        // A done entry is never moved; a deadline is never moved (G9).
        val rek = (book(store).add(rekurs()) as AddResult.Added).entry
        assertNull(book(store).move(rek.id, today, null))
    }

    @Test fun anUnreadableBookIsNeverWritten() {
        for (text in listOf("{kaputt", "[]", "{\"entries\":[]}", "{\"v\":\"1\",\"entries\":[]}",
                "{\"v\":1,\"entries\":[{\"id\":\"k7q2mx\",\"kind\":\"FRIST\",\"title\":\"x\",\"due\":\"2027-01-04\"}]}",
                "{\"v\":1,\"entries\":[{\"id\":\"k7q2mx\",\"kind\":\"PLAN\",\"title\":\"x\",\"due\":\"4.1.2027\"}]}")) {
            val store = MemoryStore(text)
            val b = book(store)
            assertTrue(text, b.broken)
            assertEquals(AddResult.Broken, b.add(plan("Vignette", today)))
            assertNull(b.done("k7q2mx"))
            assertNull(b.remove("k7q2mx"))
            assertNull(b.removeAll(DueFilter.ALL))
            assertEquals(0, store.writes)
            assertEquals(0, store.deletes)
            assertEquals(text, store.text)
        }
        val failing = object : DueStore {
            var writes = 0
            override fun read(): String? = throw java.io.IOException("kein Zugriff")
            override fun write(text: String) { writes++ }
            override fun delete() { writes++ }
        }
        val b = book(failing)
        assertTrue(b.broken)
        assertEquals(AddResult.Broken, b.add(plan("Vignette", today)))
        assertEquals(0, failing.writes)
    }

    @Test fun anotherVersionIsNotOverwritten() {
        val text = "{\"v\":2,\"entries\":[]}"
        val store = MemoryStore(text)
        val b = book(store)
        assertTrue(b.broken)
        assertEquals(AddResult.Broken, b.add(plan("Vignette", today)))
        assertEquals(text, store.text)
        assertEquals(0, store.writes)
    }

    @Test fun theFileStoreWritesAtomically() {
        val dir = Files.createTempDirectory("duewatch-test").toFile()
        try {
            val store = DueFileStore(dir)
            assertNull(store.read())
            val b = DueBook(store) { today }.open()
            b.add(rekurs())
            val file = java.io.File(dir, "duewatch/book.json")
            assertTrue(file.isFile)
            assertFalse(java.io.File(dir, "duewatch/book.json.tmp").exists())
            assertEquals(1, DueBook(DueFileStore(dir)) { today }.open().all().size)
            b.add(plan("Vignette", today))
            assertFalse(java.io.File(dir, "duewatch/book.json.tmp").exists())
            assertEquals(2, DueBook(DueFileStore(dir)) { today }.open().all().size)
            store.delete()
            assertFalse(file.exists())
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test fun findGivesEveryMatchingEntry() {
        val store = MemoryStore()
        val b = book(store)
        b.add(rekurs())
        b.add(rekurs().copy(due = LocalDate.of(2027, 1, 11)))
        b.add(plan("die Vignette", today.plusDays(7)))
        assertEquals(2, book(store).find("Rekurs").size)
        assertEquals(2, book(store).find("rekurs").size)
        assertEquals(1, book(store).find("Vignette").size)
        assertEquals(1, book(store).find("die Vignette").size)
        assertEquals(0, book(store).find("Vignette", DueKind.DEADLINE).size)
        assertEquals(0, book(store).find("Berufung").size)
        assertEquals(0, book(store).find("").size)
    }

    @Test fun removeAllEmpties() {
        val store = MemoryStore()
        val b = book(store)
        b.add(rekurs())
        b.add(plan("die Vignette", today.plusDays(7)))
        b.add(plan("das Paket", today.plusDays(8)))
        assertEquals(2, book(store).removeAll(DueFilter.PLANS))
        assertEquals(listOf("Rekurs"), book(store).all().map { it.title })
        assertEquals(1, book(store).removeAll(DueFilter.ALL))
        assertNull(store.text)
        assertEquals(1, store.deletes)
        assertTrue(book(store).all().isEmpty())
        assertFalse(book(store).broken)
    }

    @Test fun theOwnersWordsLoseTheStageSeparators() {
        val store = MemoryStore()
        val added = (book(store).add(plan("die [Vignette] | Pickerl; =", today)) as AddResult.Added).entry
        assertEquals("die Vignette Pickerl", added.title)
        val long = (book(store).add(rekurs().copy(steps = List(12) { "x".repeat(300) })) as AddResult.Added).entry
        assertEquals(DueBook.MAX_STEPS, long.steps.size)
        assertTrue(long.steps.all { it.length <= DueBook.MAX_STEP_CHARS })
    }
}
