package at.heinz.deviceai.duewatch

import at.heinz.deviceai.duewatch.law.DueDelivery
import at.heinz.deviceai.lanes.OwnerAreaLanes
import at.heinz.deviceai.lanes.OwnerAreaRegistry
import at.heinz.deviceai.understanding.OwnerIntentLane
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset

/**
 * The lane of the area waechter (§ 12.7 of the specification) with a host, a book and a calendar without Android.
 * Today is Friday, 18 December 2026, 10:00 in Vienna. Every case is made up.
 */
class OwnerDueLaneTest {
    private val vienna = ZoneId.of("Europe/Vienna")
    private val clock = Clock.fixed(Instant.parse("2026-12-18T09:00:00Z"), vienna)
    private val today = LocalDate.of(2026, 12, 18)
    private val host = DueFakeHost()
    private val store = FakeDueStore()
    private val calendar = FakeDueCalendar()
    private val lane = OwnerDueLane(host, clock, store = { store }, calendar = { calendar })
    private val lanes = OwnerAreaLanes(listOf(lane))

    private val s1 = "Ich hab einen gelben Zettel vom Gericht, abholbereit ab Montag"

    /** One sentence of the owner as the switch hands it on: first as the answer to an open question, else as an order. */
    private fun say(sentence: String): Boolean = lanes.serve(sentence) || lanes.handle(sentence)

    private fun book(): List<DueEntry> = DueBook(store) { today }.open().openEntries()

    /** Scene S1 up to the result: the yellow slip, then the length. */
    private fun sceneS1() {
        assertTrue(say(s1))
        assertTrue(say("Rekurs, vierzehn Tage"))
    }

    private val logLines = setOf(OwnerDueLane.LOG_ASK, OwnerDueLane.LOG_HINT, OwnerDueLane.LOG_COMPUTED, OwnerDueLane.LOG_PLAN,
        OwnerDueLane.LOG_EDITOR, OwnerDueLane.LOG_READ, OwnerDueLane.LOG_LIST, OwnerDueLane.LOG_CHANGED, OwnerDueLane.LOG_BROKEN,
        OwnerDueLane.LOG_NOT_SAVED)

    /** Nothing went the way of a model answer, and the work log names no deadline and no plan. */
    private fun nothingToTheModel() {
        assertTrue(host.said.toString(), host.said.isEmpty())
        assertTrue(host.log.toString(), host.log.all { it in logLines })
    }

    @Test fun sceneS1AllTheWay() {
        assertTrue(lane.accepts(s1))
        assertTrue(say(s1))
        assertEquals("Wichtig: Zugestellt ist es schon am ersten Abholtag, Montag, 21. Dezember – auch wenn du es später " +
            "abholst. Ab da läuft die Frist. Soll ich mir das Abholen für Montag merken?", host.replies.single())
        assertTrue(say("Rekurs, vierzehn Tage"))
        val result = host.replies[1]
        assertTrue(result, result.startsWith("Dein letzter sicherer Tag ist Montag, der 4. Jänner – in 17 Tagen."))
        assertTrue(result, result.contains("Nur wenn es ein Zivilprozess ohne Ausnahme ist, verlängert die Weihnachtshemmung " +
            "bis Montag, 18. Jänner; darauf würde ich mich nicht verlassen."))
        assertTrue(result, result.contains(DueText.NO_ADVICE))
        assertTrue(result, result.endsWith("Soll ich den 4. Jänner in deinen Kalender eintragen?"))
        assertFalse(result, result.contains("[["))
        val shown = host.withDisplays.single()
        assertTrue(shown, shown.contains("[[D2 zahl | Letzter sicherer Tag | 17 Tage | bis Mo 04.01.2027]]"))
        assertTrue(shown, shown.contains("[[TAFEL | So habe ich gerechnet · keine Rechtsberatung | "))
        assertTrue(shown, shown.contains("[[D3 zeitachse | Fristverlauf | 21.12.=zugestellt; 28.12.=Vorfrist; 04.01.=letzter Tag; " +
            "18.01.=nur mit Hemmung]]"))
        assertTrue("the calendar opens only after the yes", calendar.opened.isEmpty())
        val entry = book().single()
        assertEquals(DueKind.DEADLINE, entry.kind)
        assertEquals("Rekurs", entry.title)
        assertEquals(LocalDate.of(2026, 12, 21), entry.served)
        assertEquals(LocalDate.of(2027, 1, 4), entry.due)
        assertEquals(LocalDate.of(2027, 1, 18), entry.later)
        assertEquals(LocalDate.of(2026, 12, 28), entry.vorfrist)
        assertTrue(entry.computed)

        assertTrue(say("ja"))
        assertEquals("three sentences, three answers", 3, host.replies.size)
        assertEquals(DueText.CALENDAR_OPEN + " " + DueText.G7, host.replies[2])
        val draft = calendar.opened.single()
        assertTrue(draft.allDay)
        // All-day: midnight UTC, the calendar's convention (technical cross-check; local midnight is the day before in UTC).
        val begin = LocalDate.of(2027, 1, 4).atStartOfDay(ZoneOffset.UTC)
        assertEquals(begin.toInstant().toEpochMilli(), draft.beginMillis)
        assertEquals(begin.plusDays(1).toInstant().toEpochMilli(), draft.endMillis)
        assertEquals("Frist (Rekurs) – letzter Tag", draft.title)
        assertEquals(entry.marker, draft.marker)
        assertTrue(draft.description, draft.description.contains(entry.marker))
        assertTrue(draft.description, draft.description.contains("keine Rechtsberatung"))
        assertTrue(draft.description, draft.description.contains("Rechtsstand 18.12.2026"))
        assertEquals(DueCalendarState.OPENED, book().single().calendar)

        // „gespeichert“: one read of the calendar, with the right to read already given.
        host.granted += OwnerDueLane.READ_CALENDAR
        assertTrue(say("gespeichert"))
        assertEquals(listOf(entry.marker to LocalDate.of(2027, 1, 4)), calendar.looked)
        assertEquals(listOf(OwnerDueLane.JOB_LABEL), host.jobs)
        assertEquals("Steht drin: Montag, 4. Jänner, ganztägig. Soll ich eine Woche vorher, am Montag, 28. Dezember, " +
            "noch einen Vorfrist-Eintrag machen?", host.replies[3])
        assertEquals(DueCalendarState.CONFIRMED, book().single().calendar)
        assertTrue(host.asked.isEmpty())

        // The Vorfrist: a second proposal with a marker of its own.
        assertTrue(say("ja"))
        val second = calendar.opened[1]
        assertEquals("Vorfrist (Rekurs) – letzter Tag 04.01.", second.title)
        assertEquals(entry.marker + "-V", second.marker)
        assertEquals(LocalDate.of(2026, 12, 28).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli(), second.beginMillis)
        assertTrue(say("gespeichert"))
        assertEquals(entry.marker + "-V" to LocalDate.of(2026, 12, 28), calendar.looked[1])
        assertEquals("Steht drin: Montag, 28. Dezember, ganztägig.", host.replies.last())
        assertFalse(lane.awaitingAnswer())
        assertEquals(listOf(s1, "Rekurs, vierzehn Tage", "ja", "gespeichert", "ja", "gespeichert"), host.accepted)
        nothingToTheModel()
    }

    @Test fun noToTheCalendarOpensNothingAndKeepsTheEntry() {
        sceneS1()
        assertTrue(say("nein"))
        assertEquals(DueText.CALENDAR_NO_DEADLINE, host.replies.last())
        assertEquals(DueCalendarState.NONE, book().single().calendar)
        assertTrue(say("Erinnere mich am Freitag an die Vignette"))
        assertTrue(say("nein"))
        assertEquals(DueText.CALENDAR_NO_PLAN, host.replies.last())
        assertTrue(calendar.opened.isEmpty())
        assertEquals(listOf("die Vignette", "Rekurs"), book().map { it.title })
        nothingToTheModel()
    }

    @Test fun withoutTheRightToReadNothingIsRead() {
        sceneS1()
        assertTrue(say("ja"))
        host.permissionAnswer = false
        assertTrue(say("gespeichert"))
        assertEquals(listOf(listOf(OwnerDueLane.READ_CALENDAR)), host.asked)
        assertEquals(listOf(DueText.READ_PERMISSION, DueText.READ_REFUSED), host.replies.takeLast(2))
        assertTrue(calendar.looked.isEmpty())
        assertTrue(host.jobs.isEmpty())
        assertEquals(DueCalendarState.OPENED, book().single().calendar)
        // Later the owner asks himself and allows it: now the calendar is read.
        host.permissionAnswer = true
        assertTrue(say("Steht der Rekurs im Kalender?"))
        assertEquals(2, host.asked.size)
        assertEquals(1, calendar.looked.size)
        assertTrue(host.replies.last(), host.replies.last().startsWith("Steht drin: Montag, 4. Jänner, ganztägig."))
        assertEquals(DueCalendarState.CONFIRMED, book().single().calendar)
    }

    @Test fun aCalendarEntryOnAnotherDayIsSaid() {
        calendar.found = { _, _ -> CalendarFind.FoundOn(LocalDate.of(2027, 1, 3)) }
        host.granted += OwnerDueLane.READ_CALENDAR
        sceneS1()
        assertTrue(say("ja"))
        assertTrue(say("gespeichert"))
        assertEquals("Der Kalender hat ihn auf Sonntag, 3. Jänner gelegt. Bitte dort richtigstellen.", host.replies.last())
        assertEquals(DueCalendarState.WRONG_DAY, book().single().calendar)
        assertFalse("no Vorfrist after a wrong day", lane.awaitingAnswer())
        calendar.found = { _, _ -> CalendarFind.NotFound }
        assertTrue(say("Steht der Rekurs im Kalender?"))
        assertEquals(DueText.CALENDAR_NOT_FOUND, host.replies.last())
        assertEquals(DueCalendarState.NOT_FOUND, book().single().calendar)
        calendar.found = { _, _ -> null }
        assertTrue(say("Steht der Rekurs im Kalender?"))
        assertEquals(DueText.CALENDAR_UNREADABLE, host.replies.last())
    }

    @Test fun withoutTheDayOfServiceNothingIsComputed() {
        assertTrue(say("Ich hab einen Beschluss vom Gericht bekommen"))
        assertEquals(DueText.ASK_DELIVERY, host.replies.last())
        assertTrue(say("persönlich übernommen"))
        assertEquals(DueText.askDay(DueDelivery.PERSONAL), host.replies.last())
        assertTrue(say("Weiß ich nicht"))
        assertEquals(DueText.UNKNOWN_EXPLAINED + " " + DueText.G8, host.replies.last())
        assertFalse(lane.awaitingAnswer())
        // Not even the way it came: the same.
        assertTrue(say("Ich hab einen Beschluss vom Gericht bekommen"))
        assertTrue(say("keine Ahnung"))
        assertEquals(DueText.UNKNOWN_EXPLAINED + " " + DueText.G8, host.replies.last())
        assertTrue(book().isEmpty())
        assertEquals(0, store.writes)
        assertTrue(host.withDisplays.isEmpty())
    }

    @Test fun theDayOfFetchingIsNeverTheDayOfService() {
        assertTrue(say("Ich hab heute einen RSa-Brief abgeholt"))
        assertEquals(DueText.askDay(DueDelivery.DEPOSITED), host.replies.single())
        assertTrue(book().isEmpty())
        // Fetched already, but ready only from next Monday: that cannot be – asked again.
        assertTrue(say("ab nächstem Montag"))
        assertEquals("Montag, 21. Dezember liegt noch vor uns. " + DueText.askDay(DueDelivery.DEPOSITED), host.replies.last())
        // „ab Montag“ of a letter fetched today is the Monday that has passed.
        assertTrue(say("ab Montag"))
        assertEquals(DueText.ASK_LENGTH, host.replies.last())
        assertTrue(say("Rekurs, vierzehn Tage"))
        assertTrue(host.replies.last(), host.replies.last().startsWith("Dein letzter sicherer Tag ist Montag, der 28. Dezember – in 10 Tagen."))
        assertEquals(LocalDate.of(2026, 12, 14), book().single().served)
    }

    @Test fun thePickUpIsNotedOnYes() {
        assertTrue(say(s1))
        assertTrue(say("ja"))
        assertEquals("Notiert: Montag, 21. Dezember – Gerichtsschreiben abholen. " + DueText.AFTER_PICKUP, host.replies.last())
        val plan = book().single()
        assertEquals(DueKind.PLAN, plan.kind)
        assertEquals(LocalDate.of(2026, 12, 21), plan.due)
        // The length later in this conversation still belongs to the letter.
        assertTrue(say("Rekurs, vierzehn Tage"))
        assertTrue(host.replies.last(), host.replies.last().startsWith(DueText.JOINED + "Dein letzter sicherer Tag ist Montag, der 4. Jänner"))
        assertEquals(2, book().size)
    }

    @Test fun theLengthSaidLaterJoinsTheLetterOfThisConversationOnly() {
        assertTrue(say(s1))
        assertTrue(say("nein"))
        assertEquals(DueText.AFTER_PICKUP, host.replies.last())
        assertTrue(book().isEmpty())
        assertTrue(say("Rekurs, vierzehn Tage"))
        assertTrue(host.replies.last(), host.replies.last().startsWith(DueText.JOINED + "Dein letzter sicherer Tag ist Montag, der 4. Jänner"))
        assertEquals(LocalDate.of(2027, 1, 4), book().single().due)
        // In another conversation the same words start a new case: nothing of the old letter is taken.
        assertTrue(say(s1))
        assertTrue(say("nein"))
        host.sessionId = "sitzung-2"
        assertTrue(say("Rekurs, vierzehn Tage"))
        assertEquals(DueText.ASK_DELIVERY, host.replies.last())
        assertEquals(1, book().size)
    }

    @Test fun aPlanIsNotedAndTheCalendarOnlyAfterYes() {
        assertTrue(say("Erinnere mich am Freitag an die Vignette"))
        assertEquals("Notiert: Freitag, 25. Dezember (Feiertag: Weihnachten) – die Vignette. " + DueText.REMIND_LIMIT +
            " Soll ich es auch in deinen Kalender eintragen? Der meldet sich auch, wenn ich zu bin.", host.replies.single())
        val plan = book().single()
        assertEquals(DueKind.PLAN, plan.kind)
        assertEquals("die Vignette", plan.title)
        assertEquals(LocalDate.of(2026, 12, 25), plan.due)
        assertNull(plan.time)
        assertTrue(calendar.opened.isEmpty())
        assertTrue(say("ja"))
        assertTrue(calendar.opened.single().allDay)
        assertEquals("die Vignette", calendar.opened.single().title)
        assertEquals(DueText.CALENDAR_OPEN + " " + DueText.G7, host.replies.last())
        // With a time: an appointment of 15 minutes.
        assertTrue(say("Erinnere mich morgen um 9 an den Anruf beim Installateur"))
        assertTrue(host.replies.last(), host.replies.last().startsWith("Notiert: Samstag, 19. Dezember um 9 Uhr – den Anruf beim Installateur."))
        assertTrue(say("ja"))
        val timed = calendar.opened[1]
        assertFalse(timed.allDay)
        val nine = LocalDateTime.of(2026, 12, 19, 9, 0).atZone(vienna).toInstant().toEpochMilli()
        assertEquals(nine, timed.beginMillis)
        assertEquals(nine + 15 * 60_000L, timed.endMillis)
        assertEquals(DueText.CALENDAR_OPEN, host.replies.last())
        // A time already past today is asked again.
        assertTrue(say("Erinnere mich heute um 8 an den Anruf"))
        assertEquals("8 Uhr ist heute schon vorbei – welchen Tag meinst du?", host.replies.last())
        assertEquals(2, book().size)
        nothingToTheModel()
    }

    @Test fun aMustSentenceIsNotedOnlyAfterYes() {
        assertTrue(say("Ich muss bis Freitag noch die Unterlagen abgeben"))
        assertEquals("Soll ich mir ‚die Unterlagen abgeben‘ bis Freitag, 25. Dezember, merken?", host.replies.single())
        assertTrue(book().isEmpty())
        assertTrue(say("nein"))
        assertEquals(DueText.NOT_NOTED, host.replies.last())
        assertTrue(book().isEmpty())
        assertEquals(0, store.writes)
        assertTrue(say("Ich muss bis Freitag noch die Unterlagen abgeben"))
        assertTrue(say("ja"))
        assertEquals("die Unterlagen abgeben", book().single().title)
        assertTrue(host.replies.last(), host.replies.last().startsWith("Notiert: Freitag, 25. Dezember (Feiertag: Weihnachten) – die Unterlagen abgeben."))
    }

    @Test fun aForeignSentenceIsNoAnswer() {
        assertTrue(say(s1))
        assertTrue(lane.awaitingAnswer())
        assertFalse(lanes.serve("Wie wird das Wetter morgen?"))
        assertFalse("the question is gone", lane.awaitingAnswer())
        assertFalse(lanes.handle("Wie wird das Wetter morgen?"))
        assertEquals(1, host.replies.size)
        assertEquals(0, store.writes)
        // The case went with it: the length alone asks again, nothing is guessed.
        assertTrue(say("Rekurs, vierzehn Tage"))
        assertEquals(DueText.ASK_DELIVERY, host.replies.last())
        // The calendar question the same way.
        lanes.reset()
        sceneS1()
        val writes = store.writes
        assertFalse(lanes.serve("Spiel Musik von Queen"))
        assertFalse(lane.awaitingAnswer())
        assertEquals(writes, store.writes)
        assertTrue(calendar.opened.isEmpty())
    }

    /**
     * Another way of the app (the model, an earlier lane) takes the owner's next turn – it counts the turn as the
     * Activity does. The question is over: a later „Ja“ belongs to something else and opens nothing, deletes nothing.
     */
    @Test fun aQuestionWaitsOnlyForTheVeryNextTurn() {
        sceneS1()
        assertTrue(lane.awaitingAnswer())
        host.acceptOwnerTurn("Lies mir die letzte Benachrichtigung vor")
        assertFalse(lane.awaitingAnswer())
        assertFalse(say("ja"))
        assertTrue(calendar.opened.isEmpty())
        assertTrue(say("Lösch alle Fristen und Vorhaben"))
        assertTrue(lane.awaitingAnswer())
        host.acceptOwnerTurn("Wie spät ist es?")
        assertFalse(say("ja"))
        assertEquals(0, store.deletes)
        assertEquals(1, book().size)
        // Its own very next turn still answers.
        assertTrue(say("Lösch alle Fristen und Vorhaben"))
        assertTrue(say("ja"))
        assertEquals(1, store.deletes)
        assertTrue(book().isEmpty())
    }

    @Test fun questionsWaitTwoMinutesTheCalendarTenMinutes() {
        assertTrue(say(s1))
        host.now += OwnerDueLane.QUESTION_MS
        assertTrue(lane.awaitingAnswer())
        host.now += 1
        assertFalse(lane.awaitingAnswer())
        assertTrue(say("Rekurs, vierzehn Tage"))
        assertTrue(say("ja"))
        host.now += OwnerDueLane.SAVE_MS
        assertTrue(lane.awaitingAnswer())
        host.now += 1
        assertFalse(lane.awaitingAnswer())
        // A question of another conversation is no question here.
        assertTrue(say("Erinnere mich am Freitag an die Vignette"))
        assertTrue(lane.awaitingAnswer())
        host.sessionId = "sitzung-2"
        assertFalse(lane.awaitingAnswer())
    }

    @Test fun resetDropsTheQuestionNotTheBook() {
        sceneS1()
        assertTrue(lane.awaitingAnswer())
        val writes = store.writes
        lanes.reset()
        assertFalse(lane.awaitingAnswer())
        assertEquals(1, book().size)
        assertEquals(writes, store.writes)
        assertEquals(0, store.deletes)
        assertFalse("„ja“ answers nothing any more", say("ja"))
        assertTrue(calendar.opened.isEmpty())
    }

    @Test fun aDeadlineIsNeverMoved() {
        sceneS1()
        assertTrue(say("Verschieb die Frist Rekurs auf Freitag"))
        assertEquals(DueText.G9, host.replies.last())
        assertTrue(say("Welche Fristen laufen?"))
        assertTrue(say("Verschieb den Rekurs auf Freitag"))
        assertEquals(DueText.G9, host.replies.last())
        assertEquals(LocalDate.of(2027, 1, 4), book().single().due)
    }

    @Test fun deletingEverythingAsksFirstAndSaysTheCalendarStays() {
        store.text = DueBook.encode(listOf(
            DueEntry(id = "rekur1", kind = DueKind.DEADLINE, title = "Rekurs", due = LocalDate.of(2027, 1, 4),
                calendar = DueCalendarState.CONFIRMED),
            DueEntry(id = "vign01", kind = DueKind.PLAN, title = "die Vignette", due = LocalDate.of(2026, 12, 25)),
        ))
        assertTrue(say("Lösch alle Vorhaben"))
        assertEquals("Wirklich diesen einen Eintrag löschen? Das kann ich nicht rückgängig machen.", host.replies.last())
        assertTrue(say("nein"))
        assertEquals(DueText.NOT_REMOVED, host.replies.last())
        assertEquals(2, book().size)
        assertTrue(say("Lösch alle Fristen und Vorhaben"))
        assertEquals("Wirklich alle zwei löschen? Das kann ich nicht rückgängig machen.", host.replies.last())
        assertEquals(2, book().size)
        assertEquals(0, store.deletes)
        assertTrue(say("ja"))
        assertEquals("Gelöscht: alle zwei Einträge. " + DueText.G10, host.replies.last())
        assertEquals(1, store.deletes)
        assertTrue(book().isEmpty())
        assertTrue(calendar.opened.isEmpty())
    }

    @Test fun twoEntriesOfTheSameNameAreAskedFor() {
        store.text = DueBook.encode(listOf(
            DueEntry(id = "rekur1", kind = DueKind.DEADLINE, title = "Rekurs", due = LocalDate.of(2027, 1, 4)),
            DueEntry(id = "rekur2", kind = DueKind.DEADLINE, title = "Rekurs", due = LocalDate.of(2027, 1, 11)),
        ))
        assertTrue(say("Lösch die Frist Rekurs"))
        assertEquals("Welche meinst du: 1. Rekurs bis 4. Jänner oder 2. Rekurs bis 11. Jänner?", host.replies.last())
        assertTrue(say("das zweite"))
        assertEquals("Gelöscht: Rekurs.", host.replies.last())
        assertEquals(listOf("rekur1"), book().map { it.id })
        assertTrue(say("Lösch die Frist Berufung"))
        assertEquals("Eine Frist ‚Berufung‘ habe ich nicht in meiner Liste.", host.replies.last())
    }

    @Test fun aBrokenBookIsNeverWritten() {
        store.text = "{kaputt"
        for (sentence in listOf(s1, "Erinnere mich morgen um 9 an den Anruf beim Installateur", "Welche Fristen laufen?",
                "Lösch alle Fristen und Vorhaben", "Ich muss bis Freitag noch die Unterlagen abgeben")) {
            assertTrue(sentence, say(sentence))
            assertEquals(sentence, DueText.G12, host.replies.last())
        }
        assertEquals(0, store.writes)
        assertEquals(0, store.deletes)
        assertEquals("{kaputt", store.text)
        assertTrue(host.log.all { it == OwnerDueLane.LOG_BROKEN })
    }

    @Test fun aFailedWriteIsSaidAndNothingIsPretended() {
        store.failWrites = true
        assertTrue(say("Erinnere mich am Freitag an die Vignette"))
        assertEquals(DueText.NOT_SAVED, host.replies.single())
        assertFalse("no calendar question for an entry that is not there", lane.awaitingAnswer())
        assertTrue(book().isEmpty())
        assertEquals(listOf(OwnerDueLane.LOG_NOT_SAVED), host.log)
    }

    @Test fun withoutDeadlinesOnlyPlansAreTaken() {
        val plans = OwnerDueLane(host, clock, store = { store }, calendar = { calendar }, deadlines = false)
        for (sentence in listOf(s1, "Rekurs, vierzehn Tage", "Welche Fristen laufen?", "Ich habe eine Frist bis 15. Jänner",
                "Wie hast du das gerechnet?", "Rechne die Frist neu", "Verschieb die Frist Rekurs auf Freitag", "Lösch alle Fristen"))
            assertFalse(sentence, plans.accepts(sentence))
        for (sentence in listOf("Erinnere mich am Freitag an die Vignette", "Was habe ich mir vorgenommen?",
                "Ich muss bis Freitag noch die Unterlagen abgeben"))
            assertTrue(sentence, plans.accepts(sentence))
        store.text = DueBook.encode(listOf(
            DueEntry(id = "rekur1", kind = DueKind.DEADLINE, title = "Rekurs", due = LocalDate.of(2027, 1, 4)),
            DueEntry(id = "vign01", kind = DueKind.PLAN, title = "die Vignette", due = LocalDate.of(2026, 12, 25)),
        ))
        assertTrue(plans.handle("Was ist fällig?"))
        assertTrue(host.replies.last(), host.replies.last().startsWith("Du hast ein Vorhaben."))
        assertFalse(host.replies.last(), host.replies.last().contains("Rekurs"))
    }

    @Test fun theRegistryBuildsWithoutAndroidAndTheSentencesComeHere() {
        val all = OwnerAreaLanes(OwnerAreaRegistry.lanes(DueFakeHost()))
        assertTrue(all.lanes.toString(), OwnerIntentLane.DUE_WATCH in all.lanes)
        for (sentence in listOf(s1, "Rekurs, vierzehn Tage", "Erinnere mich am Freitag an die Vignette",
                "Erinnere mich morgen um 9 an den Anruf beim Installateur", "Ich habe heute einen Beschluss vom Bezirksgericht bekommen",
                "Welche Fristen laufen?", "Was habe ich mir vorgenommen?", "Ich muss bis Freitag noch die Unterlagen abgeben",
                "Erinnere mich morgen, Anna anzurufen", "Erinnere mich jeden Montag an den Müll"))
            assertEquals(sentence, OwnerIntentLane.DUE_WATCH, all.winner(sentence))
        for (sentence in listOf("Wie wird das Wetter morgen?", "Navigiere nach Graz", "Ruf Anna an", "Was ist eine Frist?"))
            assertNotEquals(sentence, OwnerIntentLane.DUE_WATCH, all.winner(sentence))
        assertTrue(all.conflicts.toString(), all.conflicts.isEmpty())
    }

    @Test fun aLastDayThatHasPassedGetsSentenceJAndNoCalendar() {
        assertTrue(say("Ich habe einen Beschluss vom Gericht persönlich übernommen"))
        assertEquals(DueText.askDay(DueDelivery.PERSONAL), host.replies.last())
        assertTrue(say("Am 1. Dezember"))
        assertEquals(DueText.ASK_LENGTH, host.replies.last())
        assertTrue(say("Rekurs, vierzehn Tage"))
        val heard = host.replies.last()
        assertTrue(heard, heard.startsWith("Nach meiner Rechnung war der letzte Tag schon am Dienstag, 15. Dezember."))
        assertTrue(heard, heard.contains("Ob noch etwas geht, kann dir nur ein Anwalt oder die Stelle sagen"))
        assertFalse(heard, heard.contains("Kalender"))
        assertTrue(book().isEmpty())
        assertEquals(0, store.writes)
        assertFalse(lane.awaitingAnswer())
        assertFalse(say("ja"))
        assertTrue(calendar.opened.isEmpty())
    }

    @Test fun afterTheListTheOwnerNamesAnEntryByItsPlace() {
        store.text = DueBook.encode(listOf(
            DueEntry(id = "vign01", kind = DueKind.PLAN, title = "die Vignette", due = LocalDate.of(2026, 12, 25)),
            DueEntry(id = "rekur1", kind = DueKind.DEADLINE, title = "Rekurs", due = LocalDate.of(2027, 1, 4),
                calendar = DueCalendarState.CONFIRMED),
        ))
        assertTrue(say("Was ist fällig?"))
        val shown = host.withDisplays.single()
        assertTrue(shown, shown.contains("[[D2 zahl | Nächste Frist | 17 Tage | Rekurs, Mo 04.01.]]"))
        assertTrue(shown, shown.contains("[[D3 zeitachse | Fristen und Vorhaben | 25.12.=die Vignette; 04.01.=Rekurs]]"))
        assertEquals(listOf(OwnerDueLane.LOG_LIST), host.log)
        assertTrue(say("Verschieb die Vignette auf Montag"))
        assertEquals("Verschoben: die Vignette auf Montag, 21. Dezember.", host.replies.last())
        assertTrue(say("Was ist fällig?"))
        assertTrue(say("Das erste ist erledigt"))
        assertEquals("Erledigt: die Vignette.", host.replies.last())
        assertEquals(listOf("Rekurs"), book().map { it.title })
        assertTrue(say("Die Frist Rekurs ist erledigt"))
        assertEquals("Erledigt: Rekurs. Den Kalendereintrag lösche ich nicht – der bleibt, bis du ihn dort löschst.", host.replies.last())
        assertTrue(book().isEmpty())
        assertTrue(say("Welche Fristen laufen?"))
        assertEquals(DueText.EMPTY_DEADLINES, host.replies.last())
        nothingToTheModel()
    }

    @Test fun theCalculationAgainOnlyForComputedDeadlines() {
        sceneS1()
        assertTrue(say("Wie hast du das gerechnet?"))
        val shown = host.withDisplays.last()
        assertTrue(shown, shown.startsWith("So habe ich die Frist Rekurs gerechnet.\n[[TAFEL | So habe ich gerechnet · keine Rechtsberatung | "))
        val heard = host.replies.last()
        assertTrue(heard, heard.contains(DueText.POST))
        assertTrue(heard, heard.contains(DueText.G5))
        assertTrue(heard, heard.endsWith(DueText.G1))
        // A fixed day of the letter: taken as it is, shown as such, and it has no calculation.
        assertTrue(say("Ich habe eine Frist bis 15. Jänner"))
        assertTrue(host.replies.last(), host.replies.last().startsWith("Notiert: Frist bis Freitag, 15. Jänner – in 28 Tagen."))
        assertTrue(host.withDisplays.last(), host.withDisplays.last().contains("[[D2 zahl | Letzter Tag | 28 Tage | fester Tag laut Schreiben, Fr 15.01.2027]]"))
        assertTrue(say("Die Frist für die Stellungnahme endet am 8. Jänner"))
        assertTrue(host.replies.last(), host.replies.last().startsWith("Notiert: Frist Stellungnahme bis Freitag, 8. Jänner – in 21 Tagen."))
        assertTrue(say("Zeig mir den Rechenweg für die Stellungnahme"))
        assertEquals(DueText.G14, host.replies.last())
    }

    @Test fun aRecalculationAsksAgainAndReplacesTheEntry() {
        sceneS1()
        assertTrue(say("ja"))
        val old = book().single()
        assertTrue(say("Rechne die Frist Rekurs neu"))
        assertEquals("Gut, ich rechne die Frist Rekurs neu. " + DueText.ASK_DELIVERY, host.replies.last())
        assertTrue(say("persönlich übernommen"))
        assertEquals(DueText.askDay(DueDelivery.PERSONAL), host.replies.last())
        assertTrue(say("am Montag"))
        assertEquals(DueText.G2, host.replies.last())
        assertTrue(say("vierzehn Tage"))
        assertTrue(host.replies.last(), host.replies.last().startsWith("Die alte Rechnung habe ich ersetzt. Den alten Kalendereintrag " +
            "lösche ich nicht – den löschst du dort selbst. Dein letzter sicherer Tag ist Montag, der 28. Dezember – in 10 Tagen."))
        val now = book().single()
        assertNotEquals(old.id, now.id)
        assertEquals("Rekurs", now.title)
        assertEquals(LocalDate.of(2026, 12, 28), now.due)
        assertEquals(DueCalendarState.NONE, now.calendar)
    }

    @Test fun recurringRemindersAreNotKeptButTheCalendarIsOffered() {
        assertTrue(say("Erinnere mich jeden Montag an den Müll"))
        assertEquals("Wiederkehrende Erinnerungen führe ich nicht – das kann dein Kalender selbst. Soll ich ihn mit dem " +
            "ersten Termin, Montag, 21. Dezember, öffnen? Die Wiederholung stellst du dort ein.", host.replies.single())
        assertTrue(say("ja"))
        val first = calendar.opened.single()
        assertTrue(first.title, first.title.contains("Müll") && !first.title.contains("jeden"))
        assertTrue(first.allDay)
        assertEquals(LocalDate.of(2026, 12, 21).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli(), first.beginMillis)
        assertEquals(DueText.RECURRING_OPEN, host.replies.last())
        assertTrue(say("Erinnere mich alle 30 Minuten ans Trinken"))
        assertEquals(DueText.RECURRING_SHORT, host.replies.last())
        assertFalse(lane.awaitingAnswer())
        assertTrue(say("Erinnere mich jeden Morgen um 7 Uhr ans Wassertrinken"))
        assertTrue(host.replies.last(), host.replies.last().startsWith("Wiederkehrende Erinnerungen führe ich nicht"))
        assertTrue(say("nein"))
        assertEquals(DueText.RECURRING_NO, host.replies.last())
        assertEquals(1, calendar.opened.size)
        assertEquals("nothing recurring is kept", 0, store.writes)
        nothingToTheModel()
    }
}
