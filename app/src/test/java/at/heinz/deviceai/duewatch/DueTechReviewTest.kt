package at.heinz.deviceai.duewatch

import at.heinz.deviceai.cognitive.LocalContextRetentionPolicy
import at.heinz.deviceai.cognitive.LocalConversationContext
import at.heinz.deviceai.cognitive.NonModelReplyKind
import at.heinz.deviceai.lanes.OwnerAreaHost
import at.heinz.deviceai.lanes.OwnerAreaLanes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset

/**
 * The technical cross-check of the area waechter: sentences that are no order of this area (negations, conditions,
 * questions without „?“, orders of other areas, two orders in one sentence), the owner's words on their way into the
 * model's context, the calendar's all-day proposal, and sentences that claim more than is known. Made-up cases; today
 * is Friday, 18 December 2026, 10:00 in Vienna.
 */
class DueTechReviewTest {
    private val vienna = ZoneId.of("Europe/Vienna")
    private val clock = Clock.fixed(Instant.parse("2026-12-18T09:00:00Z"), vienna)
    private val today = LocalDate.of(2026, 12, 18)
    private val host = DueFakeHost()
    private val store = FakeDueStore()
    private val calendar = FakeDueCalendar()
    private val lane = OwnerDueLane(host, clock, store = { store }, calendar = { calendar })
    private val lanes = OwnerAreaLanes(listOf(lane))

    private fun say(sentence: String): Boolean = lanes.serve(sentence) || lanes.handle(sentence)

    private fun book(): List<DueEntry> = DueBook(store) { today }.open().all()

    private fun refused(sentences: List<String>) {
        val taken = sentences.mapNotNull { s -> DueWishes.parse(s)?.let { "„$s“ → $it" } }
        assertTrue("Der Wächter nimmt Sätze, die kein Auftrag an ihn sind:\n" + taken.joinToString("\n"), taken.isEmpty())
    }

    // ---------------------------------------------------------------------------------------------------------------
    // (a) What the recogniser must not take.

    @Test fun aNegatedReminderIsNoOrder() {
        refused(listOf(
            "Erinnere mich morgen nicht an die Vignette", "Erinnere mich bitte nicht mehr an die Vignette",
            "Erinnere mich lieber nicht an die Vignette", "Erinnere mich nie wieder an die Vignette",
            "Erinnere mich morgen bloß nicht an die Arbeit", "Kannst du mich nicht an die Vignette erinnern",
            "Ich muss bis Freitag nicht die Unterlagen abgeben", "Ich muss bis Freitag nichts abgeben",
        ))
        assertFalse(say("Erinnere mich morgen nicht an die Vignette"))
        assertFalse(say("ja"))
        assertEquals(0, store.writes)
        assertTrue(calendar.opened.isEmpty())
        assertTrue(host.replies.isEmpty())
        // A negation inside what is to be remembered stays the owner's words.
        assertTrue(DueWishes.parse("Erinnere mich morgen daran, dass ich die Vignette nicht vergesse") is DueWish.Remind)
    }

    @Test fun aConditionAPlaceOrThePastIsNoReminderOfThisArea() {
        refused(listOf(
            "Erinnere mich, wenn ich in Linz bin", "Erinnere mich, sobald ich zu Hause bin",
            "Kannst du mich erinnern, wenn ich in Linz bin?", "Erinnere mich in Linz an die Vignette",
            "Erinnere mich beim Tanken an die Vignette", "Erinnere mich, wenn ich am Bahnhof bin, an das Paket",
            "Erinnere mich, wenn Anna anruft", "Erinnere mich, wenn der Film anfängt", "Erinnere mich morgen, wenn es regnet",
            "Erinnere mich an den Regenschirm, wenn es morgen regnet", "Erinnere mich an gestern",
            "Erinnere mich an das, was wir gestern besprochen haben", "Erinnere mich daran, was ich dir gestern gesagt habe",
            "Erinnere mich an das Lied von gestern", "Erinnere mich, wie das Passwort war", "Erinnere mich, wer Anna ist",
        ))
        assertFalse(say("Erinnere mich, wenn ich in Linz bin"))
        assertFalse(say("Morgen"))
        assertEquals(0, store.writes)
        // Still the area's: a plain reminder, also with a vague time (asked for), and the one to call someone.
        assertEquals(DueWish.Remind("Anna anzurufen", "Erinnere mich morgen, Anna anzurufen"),
            DueWishes.parse("Erinnere mich morgen, Anna anzurufen"))
        assertEquals("die Winterreifen zu wechseln",
            (DueWishes.parse("Erinnere mich in zwei Wochen daran, die Winterreifen zu wechseln") as DueWish.Remind).what)
        assertEquals(DueWish.Remind("die Vignette", null), DueWishes.parse("Erinnere mich später an die Vignette"))
        assertEquals(DueWish.Remind("die Vignette", null), DueWishes.parse("Erinnere mich am Wochenende an die Vignette"))
        assertEquals(DueWish.Remind("die Vignette", null), DueWishes.parse("Erinnere mich im März an die Vignette"))
    }

    @Test fun twoOrdersInOneSentenceAreNotSwallowedIntoOnePlan() {
        refused(listOf(
            "Erinnere mich morgen an die Vignette und ruf Anna an",
            "Erinnere mich morgen an die Vignette und schalte das Licht aus",
            "Erinnere mich morgen an die Vignette und navigiere nach Graz",
            "Erinnere mich morgen an die Vignette und übermorgen an das Paket",
        ))
        assertFalse(say("Erinnere mich morgen an die Vignette und ruf Anna an"))
        assertEquals(0, store.writes)
        // One order with two things to do stays one plan.
        assertTrue(DueWishes.parse("Erinnere mich morgen daran, Brot zu kaufen und die Vignette zu holen") is DueWish.Remind)
    }

    @Test fun aDeadlineCaseBeginsOnlyWithTheOwnersOwnReportOfALetter() {
        refused(listOf(
            // Orders of other areas: documents, the case file, sending, the computer.
            "Fass den Beschluss zusammen, den ich bekommen habe", "Lies mir das Urteil vor, das ich bekommen habe",
            "Öffne das Urteil, das ich gestern bekommen habe", "Zeig mir den Beschluss, den ich gestern bekommen habe",
            "Such im Urteil, das ich bekommen habe, nach Widersprüchen",
            "Mach eine Zeitleiste aus dem Beschluss, den ich bekommen habe",
            "Öffne das PDF mit dem Beschluss, den ich bekommen habe", "Speichere den Beschluss, den ich bekommen habe, als Word",
            "Scanne den Bescheid, den ich bekommen habe", "Schreib Anna, dass der Bescheid gekommen ist",
            "Sag Anna, dass das Urteil zugestellt wurde", "Schick Max den Beschluss, den ich bekommen habe",
            "Leite den Bescheid, den ich bekommen habe, an Anna weiter", "Schreib Anna eine SMS: Ich habe einen Beschluss bekommen",
            "Schick Max eine Mail: Der Bescheid ist gekommen", "Lade den Beschluss aus JustizOnline herunter, den ich bekommen habe",
            "Öffne JustizOnline und schau, ob ich einen Beschluss bekommen habe",
            // Questions, said without „?“.
            "Was steht im Beschluss, den ich bekommen habe", "Hab ich einen Bescheid bekommen", "Habe ich Post vom Gericht bekommen",
            "Ist ein Brief vom Gericht gekommen", "Wann ist der Beschluss gekommen", "Wann habe ich den Beschluss bekommen",
            "Weißt du, wann ich das Urteil bekommen habe", "Kannst du mir sagen ob ich einen Bescheid bekommen habe",
            "Was passiert, wenn ich einen Bescheid bekommen habe", "Was mache ich, wenn ich einen gelben Zettel gefunden habe",
            "Was muss ich tun, wenn ich ein Urteil bekommen habe", "Wo liegt der Beschluss", "Hast du den Beschluss gefunden",
            // Negations.
            "Ich habe keinen Beschluss bekommen", "Ich habe noch keinen Bescheid bekommen", "Es ist kein Bescheid gekommen",
            "Ich habe den Beschluss nicht bekommen", "Mir wurde nie ein Urteil zugestellt",
        ))
        assertFalse(say("Was steht im Beschluss, den ich bekommen habe"))
        assertTrue(host.replies.isEmpty())
        // The owner's own report stays a case – also with „nicht zu Hause“ and with a letter not fetched yet.
        for (sentence in listOf("Ich hab heute ein Urteil bekommen", "Hab einen gelben Zettel vom Gericht gefunden",
                "Ich habe einen gelben Zettel vom Gericht bekommen, weil ich nicht zu Hause war",
                "Ich habe den Beschluss noch nicht abgeholt, abholbereit ab Montag",
                "Mir wurde ein Urteil zugestellt, bis wann muss ich Berufung erheben?")) {
            assertTrue(sentence, DueWishes.parse(sentence) is DueWish.NewDeadline)
        }
    }

    @Test fun aLetterNotFetchedYetIsNotReadAsFetched() {
        val facts = DueWishes.facts("Ich hab einen gelben Zettel vom Gericht, noch nicht abgeholt, abholbereit ab Montag")
        assertFalse("„noch nicht abgeholt“ is not fetched", facts.pickedUp)
        assertTrue(say("Ich hab einen gelben Zettel vom Gericht, noch nicht abgeholt, abholbereit ab Montag"))
        // § 17 Abs 3 ZustG: served on the first day of the pick-up period – next Monday, not the Monday that has passed.
        assertTrue(host.replies.single(), host.replies.single().contains("Montag, 21. Dezember"))
    }

    /** Minutes and hours: the lane has no alarm. It says so – no question „Wann?“, nothing noted, nothing opened. */
    @Test fun aReminderInMinutesOrHoursIsAnsweredHonestlyAndNothingIsNoted() {
        for (sentence in listOf("Erinnere mich in zehn Minuten an den Herd", "Erinnere mich in einer Stunde an den Kuchen",
                "Erinnere mich gleich an die Wäsche")) {
            assertTrue(sentence, say(sentence))
            val reply = host.replies.last()
            assertTrue(reply, reply.contains("Wecker") && !reply.contains("Wann soll ich dich erinnern"))
            assertFalse(sentence, lane.awaitingAnswer())
        }
        assertEquals(0, store.writes)
        assertTrue(calendar.opened.isEmpty())
        // With a day it stays a plan, without the filler in its words.
        assertEquals(DueWish.Remind("die Wäsche", "Erinnere mich morgen gleich in der Früh an die Wäsche"),
            DueWishes.parse("Erinnere mich morgen gleich in der Früh an die Wäsche"))
    }

    // ---------------------------------------------------------------------------------------------------------------
    // (f) The owner's words of a deadline or a plan never reach the model's context.

    /**
     * Every text the lane hands over as the request its answer belongs to, and the model's context kept exactly as the
     * app keeps it for a lane's answer (AgentActivity.addNonModelReply → LocalContextRetentionPolicy.apply).
     */
    private class ContextHost(private val inner: DueFakeHost) : OwnerAreaHost by inner {
        val contextRequests = mutableListOf<String>()
        val modelContext = LocalConversationContext()
        private fun keep(request: String) {
            contextRequests += request
            LocalContextRetentionPolicy.apply(modelContext, inner.sessionId, request, NonModelReplyKind.READ_ONLY_TOOL)
        }
        override fun reply(request: String, text: String) {
            keep(request)
            inner.reply(request, text)
        }
        override fun replyWithDisplays(request: String, text: String) {
            keep(request)
            inner.replyWithDisplays(request, text)
        }
        // As AgentActivity: the heading only titles the deck, the reply goes with an empty request.
        override fun replyWithDisplaysUnrecorded(heading: String, text: String) {
            keep("")
            inner.replyWithDisplaysUnrecorded(heading, text)
        }
    }

    @Test fun theOwnersWordsOfADeadlineOrAPlanDoNotEnterTheModelsContext() {
        val inner = DueFakeHost()
        val context = ContextHost(inner)
        val own = OwnerAreaLanes(listOf(OwnerDueLane(context, clock, store = { store }, calendar = { calendar })))
        val sentences = listOf("Ich hab einen gelben Zettel vom Gericht, abholbereit ab Montag", "Rekurs, vierzehn Tage", "nein",
            "Erinnere mich morgen um 9 an den Anruf beim Installateur", "nein", "Was ist fällig?", "Wie hast du das gerechnet?")
        for (sentence in sentences) assertTrue(sentence, own.serve(sentence) || own.handle(sentence))
        assertTrue(context.contextRequests.size >= sentences.size)
        val words = listOf("Zettel", "Gericht", "Rekurs", "vierzehn", "Installateur", "morgen", "fällig", "gerechnet")
        val leaked = context.contextRequests.filter { request -> words.any { request.contains(it, ignoreCase = true) } }
        assertTrue("Diese Sätze des Besitzers gingen als Anfrage in den Modellkontext: $leaked", leaked.isEmpty())
        // Every answer is handed over without a request: the app records nothing of it as an owner turn.
        assertTrue(context.contextRequests.toString(), context.contextRequests.all { it.isEmpty() })
        // What the model would get in its next turn, local or cloud: nothing of this conversation.
        val prompt = context.modelContext.render(inner.sessionId)
        assertTrue("Im Modellkontext steht: $prompt", words.none { prompt.contains(it, ignoreCase = true) })
        assertEquals(emptyList<String>(), context.modelContext.sessionEvidence(inner.sessionId).orEmpty())
        // The owner's own line in the chat still shows what he said, and the deck's heading too (screen only).
        assertEquals(sentences, inner.accepted)
        assertTrue(inner.headings.toString(), inner.headings.isNotEmpty() && inner.headings.all { it in sentences })
    }

    // ---------------------------------------------------------------------------------------------------------------
    // (d) The calendar's all-day proposal: midnight UTC, the convention of the calendar for all-day entries.

    @Test fun anAllDayProposalBeginsAtMidnightUtcATimedOneAtLocalTime() {
        val winter = DueEntry(id = "frst01", kind = DueKind.DEADLINE, title = "Rekurs", due = LocalDate.of(2027, 1, 4),
            vorfrist = LocalDate.of(2026, 12, 28))
        val summer = winter.copy(id = "frst02", due = LocalDate.of(2027, 7, 15), vorfrist = LocalDate.of(2027, 7, 8))
        for (entry in listOf(winter, summer)) {
            val draft = DueCalendar.draft(entry, vienna)
            assertTrue(draft.allDay)
            assertEquals(entry.due.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli(), draft.beginMillis)
            assertEquals(entry.due.plusDays(1).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli(), draft.endMillis)
            val early = DueCalendar.draft(entry, vienna, vorfrist = true)
            assertEquals(entry.vorfrist!!.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli(), early.beginMillis)
        }
        val first = DueCalendar.firstOfRecurring("den Müll", LocalDate.of(2026, 12, 21), null, vienna)
        assertEquals(LocalDate.of(2026, 12, 21).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli(), first.beginMillis)
        // With a time: the owner's local time.
        val timed = DueCalendar.draft(DueEntry(id = "plan01", kind = DueKind.PLAN, title = "Anruf", due = LocalDate.of(2026, 12, 19),
            time = LocalTime.of(9, 0)), vienna)
        assertFalse(timed.allDay)
        assertEquals(LocalDateTime.of(2026, 12, 19, 9, 0).atZone(vienna).toInstant().toEpochMilli(), timed.beginMillis)
    }

    // ---------------------------------------------------------------------------------------------------------------
    // (g) Nothing is claimed that is not known.

    @Test fun afterTheEditorANoClaimsNothingAboutTheCalendar() {
        assertTrue(say("Ich hab einen gelben Zettel vom Gericht, abholbereit ab Montag"))
        assertTrue(say("Rekurs, vierzehn Tage"))
        assertTrue(say("ja"))
        assertEquals(1, calendar.opened.size)
        // The owner may have saved it or not: the app does not know, so it says nothing about the calendar.
        assertTrue(say("passt schon"))
        assertFalse(host.replies.last(), host.replies.last().contains("kein Kalendereintrag"))
        assertEquals(DueCalendarState.OPENED, book().single().calendar)
    }

    @Test fun aFailedChangeDoesNotSayTheEntryIsGone() {
        store.text = DueBook.encode(listOf(DueEntry(id = "plan01", kind = DueKind.PLAN, title = "die Vignette",
            due = LocalDate.of(2026, 12, 25))))
        store.failWrites = true
        assertTrue(say("Erledigt: Vignette"))
        assertFalse(host.replies.single(), host.replies.single().contains("steht es nicht"))
        assertTrue(host.replies.single(), host.replies.single().contains("unverändert"))
        val entry = book().single()
        assertFalse(entry.done)
    }

    @Test fun aFileThatCannotBeDeletedIsNoSilentSuccess() {
        val dir = Files.createTempDirectory("waechter-technik").toFile()
        try {
            // The book's place is taken by something that cannot be removed with it.
            val place = File(dir, DueFileStore.FOLDER + "/" + DueFileStore.NAME)
            check(place.mkdirs())
            File(place, "inhalt").writeText("x")
            val failed = runCatching { DueFileStore(dir).delete() }.exceptionOrNull()
            assertTrue("delete() must fail loudly when the book is still there", failed is IOException)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test fun aRemovedEverythingIsOnlySaidWhenTheFileIsGone() {
        val dir = Files.createTempDirectory("waechter-technik").toFile()
        try {
            val real = DueFileStore(dir)
            val own = OwnerAreaLanes(listOf(OwnerDueLane(host, clock, store = { real }, calendar = { calendar })))
            assertTrue(own.handle("Erinnere mich am Freitag an die Vignette"))
            assertTrue(own.handle("Lösch alle Fristen und Vorhaben"))
            assertTrue(own.serve("ja"))
            assertTrue(host.replies.last(), host.replies.last().startsWith("Gelöscht"))
            assertFalse(real.file.exists())
            assertNull(real.read())
        } finally {
            dir.deleteRecursively()
        }
    }
}
