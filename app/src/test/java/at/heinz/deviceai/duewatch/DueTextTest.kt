package at.heinz.deviceai.duewatch

import at.heinz.deviceai.cognitive.OwnerSuggestionKind
import at.heinz.deviceai.duewatch.law.AustrianDeadlines
import at.heinz.deviceai.duewatch.law.DueAuthority
import at.heinz.deviceai.duewatch.law.DueDelivery
import at.heinz.deviceai.duewatch.law.DueInput
import at.heinz.deviceai.duewatch.law.DueOutcome
import at.heinz.deviceai.duewatch.law.DueRemedy
import at.heinz.deviceai.duewatch.law.DueResult
import at.heinz.deviceai.duewatch.law.DueUnit
import at.heinz.deviceai.ui.Command03HoloScript
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset

/** Sentences and displays of § 8 and § 10; made-up entries only. */
class DueTextTest {
    private val today = LocalDate.of(2026, 12, 18)
    private val vienna = ZoneId.of("Europe/Vienna")

    private fun compute(input: DueInput): DueResult = (AustrianDeadlines.compute(input) as DueOutcome.Result).result

    private val s1 = DueInput(LocalDate.of(2026, 12, 21), DueDelivery.DEPOSITED, 14, DueUnit.DAYS,
        DueAuthority.COURT_UNSURE, DueRemedy.APPEAL_LIKE)

    private fun entryOf(r: DueResult, title: String = "Rekurs", id: String = "k7q2mx") = DueEntry(
        id = id, kind = DueKind.DEADLINE, title = title, due = r.lastDay, later = r.later, laterIf = r.laterIf,
        served = r.served, delivery = DueDelivery.DEPOSITED, length = "14 Tage", steps = DueText.tafelLines(r),
        vorfrist = AustrianDeadlines.vorfrist(r.lastDay, today))

    /** Every display of [answer] within the stage's limits; the slots of its cues in order. */
    private fun checkedSlots(answer: String): List<String> {
        val parsed = Command03HoloScript.parse(answer)
        assertFalse(answer, parsed.text.contains("[["))
        assertFalse(answer, parsed.text.contains("]]"))
        assertTrue("no display before the first sentence: $answer", parsed.cues.all { it.relative > 0.0 })
        // A sentence follows every display: the voice brings it, none waits for the end of the answer.
        assertTrue("a sentence after every display: $answer", parsed.cues.all { it.anchor.isNotBlank() })
        assertTrue(parsed.cues.size <= 3)
        for (line in answer.lines().filter { it.startsWith("[[") }) {
            assertTrue(line, line.endsWith("]]"))
            val inner = line.removePrefix("[[").removeSuffix("]]")
            val body = inner.removePrefix(inner.takeWhile { it != ' ' })
            assertTrue("body ≤ 600: $line", body.length <= DueText.MAX_BODY)
        }
        for (cue in parsed.cues) {
            val wire = JSONObject(cue.wire)
            assertTrue(cue.wire, wire.getString("title").length <= 48)
            when (cue.slot) {
                Command03HoloScript.BOARD -> {
                    val lines = wire.getJSONArray("lines")
                    assertTrue(lines.length() in 1..DueText.MAX_BOARD_LINES)
                    for (i in 0 until lines.length()) {
                        val text = lines.getJSONObject(i).getString("text")
                        assertTrue(text, text.length <= DueText.MAX_LINE && !text.contains(";"))
                    }
                }
                "D3" -> assertTrue(wire.getJSONArray("items").length() <= 5)
                "D2" -> assertTrue(wire.getString("value").length <= 16 && wire.getString("label").length <= 90)
            }
        }
        // Every directive was read: none is left in the text, none was dropped.
        assertEquals(answer.lines().count { it.startsWith("[[") }, parsed.cues.size)
        return parsed.cues.map { it.slot }
    }

    @Test fun theResultOfSceneS1() {
        val r = compute(s1)
        val answer = DueText.result(r, DueDelivery.DEPOSITED, today, firstOfSession = true)
        assertEquals(listOf("D2", "TAFEL", "D3"), checkedSlots(answer))
        val spoken = Command03HoloScript.parse(answer).text
        assertTrue(spoken, spoken.startsWith("Dein letzter sicherer Tag ist Montag, der 4. Jänner – in 17 Tagen."))
        assertTrue(spoken, spoken.contains("Nur wenn es ein Zivilprozess ohne Ausnahme ist, verlängert die Weihnachtshemmung " +
            "bis Montag, 18. Jänner; darauf würde ich mich nicht verlassen."))
        assertTrue(spoken, spoken.contains(DueText.NO_ADVICE))
        assertTrue(spoken, spoken.endsWith("Soll ich den 4. Jänner in deinen Kalender eintragen?"))
        val board = JSONObject(Command03HoloScript.parse(answer).cues.first { it.slot == "TAFEL" }.wire)
        assertTrue(board.getString("title").contains("keine Rechtsberatung"))
        val lines = board.getJSONArray("lines")
        assertEquals(8, lines.length())
        assertEquals("Zustellung", lines.getJSONObject(0).getString("text"))
        assertEquals("head", lines.getJSONObject(0).getString("kind"))
        assertEquals("formula", lines.getJSONObject(4).getString("kind"))
        assertEquals("21.12.2026 + 14 Tage = Mo 04.01.2027", lines.getJSONObject(4).getString("text"))
        val timeline = JSONObject(Command03HoloScript.parse(answer).cues.first { it.slot == "D3" }.wire).getJSONArray("items")
        assertEquals(listOf("21.12.", "28.12.", "04.01.", "18.01."), (0 until timeline.length()).map { timeline.getJSONObject(it).getString("when") })
        val number = JSONObject(Command03HoloScript.parse(answer).cues.first { it.slot == "D2" }.wire)
        assertEquals("17 Tage", number.getString("value"))
        assertEquals("bis Mo 04.01.2027", number.getString("label"))
        // The sentence on legal advice is spoken once per session, shown always.
        val again = Command03HoloScript.parse(DueText.result(r, DueDelivery.DEPOSITED, today, firstOfSession = false)).text
        assertFalse(again.contains(DueText.NO_ADVICE))
    }

    @Test fun everyResultStaysWithinTheStage() {
        var answers = 0
        var day = LocalDate.of(2026, 1, 1)
        while (day.isBefore(LocalDate.of(2028, 1, 1))) {
            for (delivery in DueDelivery.entries) for (authority in DueAuthority.entries) for (remedy in DueRemedy.entries) {
                for ((length, unit) in listOf(14 to DueUnit.DAYS, 4 to DueUnit.WEEKS, 1 to DueUnit.MONTHS)) {
                    val r = compute(DueInput(day, delivery, length, unit, authority, remedy))
                    val answer = DueText.result(r, delivery, today, firstOfSession = day.dayOfMonth == 1)
                    assertEquals(answer, listOf("D2", "TAFEL", "D3"), checkedSlots(answer))
                    if (r.lastDay.isBefore(today)) assertFalse(answer.contains("Kalender eintragen"))
                    else assertTrue(answer.contains("Kalender eintragen"))
                    answers++
                }
            }
            day = day.plusDays(9)
        }
        assertTrue(answers > 10_000)
    }

    @Test fun aPastLastDayGetsSentenceJ() {
        val r = compute(DueInput(LocalDate.of(2026, 12, 1), DueDelivery.PERSONAL, 14, DueUnit.DAYS))
        val answer = DueText.result(r, DueDelivery.PERSONAL, today, firstOfSession = false)
        val spoken = Command03HoloScript.parse(answer).text
        assertTrue(spoken, spoken.startsWith("Nach meiner Rechnung war der letzte Tag schon am Dienstag, 15. Dezember."))
        assertTrue(spoken.contains("Ob noch etwas geht, kann dir nur ein Anwalt oder die Stelle sagen"))
        assertFalse(spoken.contains("Kalender"))
        assertEquals("vorbei", JSONObject(Command03HoloScript.parse(answer).cues.first { it.slot == "D2" }.wire).getString("value"))
    }

    @Test fun anElectronicResultNamesItsCondition() {
        val r = compute(DueInput(LocalDate.of(2026, 12, 7), DueDelivery.ELECTRONIC, 14, DueUnit.DAYS,
            DueAuthority.COURT_UNSURE, DueRemedy.APPEAL_LIKE))
        val answer = DueText.result(r, DueDelivery.ELECTRONIC, LocalDate.of(2026, 12, 8), firstOfSession = false)
        checkedSlots(answer)
        assertTrue(answer, answer.contains("Nur wenn du es nicht vor Mittwoch, 9. Dezember geöffnet hast, wäre es Mittwoch, 23. Dezember"))
        // Two service lines: the headings give way, the board keeps eight lines at most.
        assertTrue(DueText.tafelLines(r).none { it.startsWith("#") })
    }

    @Test fun theOwnersWordsCannotBreakTheStage() {
        assertEquals("a b c d e f", DueText.sanitize("a|b[c]d;e=f"))
        assertEquals("Zeile eins zwei", DueText.sanitize("Zeile\neins\r\n\tzwei"))
        val entries = listOf(
            DueEntry(id = "aaaaaa", kind = DueKind.PLAN, title = "die [Vignette] | kaufen; =jetzt", due = today.plusDays(7)),
            DueEntry(id = "bbbbbb", kind = DueKind.PLAN, title = "x".repeat(80), due = today.plusDays(8), time = LocalTime.of(9, 30)),
        )
        val answer = DueText.list(entries, today, DueFilter.ALL)
        assertEquals(listOf("D2", "D3"), checkedSlots(answer))
    }

    @Test fun theListSpeaksThreeAndShowsTheRest() {
        val entries = (0 until 7).map { i ->
            DueEntry(id = "abcde$i", kind = if (i % 2 == 0) DueKind.DEADLINE else DueKind.PLAN,
                title = if (i % 2 == 0) "Rekurs" else "die Vignette", due = today.plusDays(3L + i))
        }
        val answer = DueText.list(entries, today, DueFilter.ALL)
        assertEquals(listOf("TAFEL", "D2", "D3"), checkedSlots(answer))
        val spoken = Command03HoloScript.parse(answer).text
        assertTrue(spoken, spoken.startsWith("Du hast vier Fristen und drei Vorhaben.\nAlle siehst du auf der Tafel.\n" +
            "Die nächsten: Frist Rekurs bis Montag, 21. Dezember – in 3 Tagen, die Vignette am Dienstag, 22. Dezember"))
        assertTrue(spoken, spoken.endsWith("und vier weitere."))
        // Up to three: no board, the items follow the displays.
        val three = Command03HoloScript.parse(DueText.list(entries.take(2), today, DueFilter.ALL)).text
        assertEquals("Du hast eine Frist und ein Vorhaben.\nFrist Rekurs bis Montag, 21. Dezember – in 3 Tagen, " +
            "die Vignette am Dienstag, 22. Dezember.", three)
        assertEquals(DueText.EMPTY, DueText.list(emptyList(), today, DueFilter.ALL))
        assertEquals(DueText.EMPTY_PLANS, DueText.list(emptyList(), today, DueFilter.PLANS))
    }

    @Test fun calendarTitlesAreNeutralAndDescriptionsComplete() {
        val r = compute(s1)
        val forbidden = listOf("gericht", "bezirksgericht", "landesgericht", "graz", "wien", "anna", "beispiel", "magistrat", "bh")
        for (title in listOf("Rekurs", "Stellungnahme an das Bezirksgericht Graz", "Anna Beispiel", "Frist", "Berufung")) {
            val entry = entryOf(r, title)
            for (calendarTitle in listOf(DueText.calendarTitle(entry), DueText.vorfristTitle(entry))) {
                val words = calendarTitle.lowercase().split(Regex("[^\\p{L}]+"))
                assertTrue(calendarTitle, words.none { it in forbidden })
            }
        }
        assertEquals("Frist (Rekurs) – letzter Tag", DueText.calendarTitle(entryOf(r)))
        assertEquals("Vorfrist (Rekurs) – letzter Tag 04.01.", DueText.vorfristTitle(entryOf(r)))
        val draft = DueCalendar.draft(entryOf(r), vienna)
        assertTrue(draft.allDay)
        // All-day: midnight UTC to midnight UTC (the calendar's convention for all-day entries).
        assertEquals(LocalDate.of(2027, 1, 4).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli(), draft.beginMillis)
        assertEquals(LocalDate.of(2027, 1, 5).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli(), draft.endMillis)
        assertEquals("CF-K7Q2MX", draft.marker)
        for (text in listOf(draft.description, DueCalendar.draft(entryOf(r), vienna, vorfrist = true).description)) {
            assertTrue(text.contains("keine Rechtsberatung"))
            assertTrue(text.contains("Rechtsstand 18.12.2026"))
            assertTrue(text.contains("§ 17 Abs 3 ZustG"))
        }
        assertTrue(DueCalendar.carries(draft.description, "CF-K7Q2MX"))
        val vorfrist = DueCalendar.draft(entryOf(r), vienna, vorfrist = true)
        assertEquals("CF-K7Q2MX-V", vorfrist.marker)
        assertEquals(LocalDate.of(2026, 12, 28).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli(), vorfrist.beginMillis)
        assertFalse(DueCalendar.carries(vorfrist.description, "CF-K7Q2MX"))
        assertTrue(DueCalendar.carries(vorfrist.description, "CF-K7Q2MX-V"))
        // A plan with a time is a 15-minute appointment in its own words.
        val plan = DueEntry(id = "vvvvvv", kind = DueKind.PLAN, title = "den Anruf beim Installateur",
            due = LocalDate.of(2026, 12, 19), time = LocalTime.of(9, 0))
        val timed = DueCalendar.draft(plan, vienna)
        assertFalse(timed.allDay)
        assertEquals("den Anruf beim Installateur", timed.title)
        assertEquals(15 * 60_000L, timed.endMillis - timed.beginMillis)
        assertEquals(LocalDate.of(2026, 12, 19).atTime(9, 0).atZone(vienna).toInstant().toEpochMilli(), timed.beginMillis)
        assertTrue(timed.description.contains("CV-VVVVVV"))
        assertEquals(CalendarFind.FoundOn(LocalDate.of(2027, 1, 4)),
            DueCalendar.judge(listOf(LocalDate.of(2027, 1, 3), LocalDate.of(2027, 1, 4)), LocalDate.of(2027, 1, 4)))
        assertEquals(CalendarFind.FoundOn(LocalDate.of(2027, 1, 3)), DueCalendar.judge(listOf(LocalDate.of(2027, 1, 3)), LocalDate.of(2027, 1, 4)))
        assertEquals(CalendarFind.NotFound, DueCalendar.judge(emptyList(), LocalDate.of(2027, 1, 4)))
    }

    @Test fun theBriefingOfSceneS1() {
        val entries = listOf(entryOf(compute(s1)))
        val (sentence, lines) = DueText.briefing(entries, today)!!
        assertEquals("Fristen: Der Rekurs endet am Montag, 4. Jänner – in 17 Tagen.", sentence)
        assertEquals(listOf("Frist Rekurs · Mo 04.01. · noch 17 Tage"), lines)
        val withPlan = entries + DueEntry(id = "pppppp", kind = DueKind.PLAN, title = "die Vignette", due = today)
        val (both, bothLines) = DueText.briefing(withPlan, today)!!
        assertEquals("Fristen: Der Rekurs endet am Montag, 4. Jänner – in 17 Tagen. Vorgenommen für heute: die Vignette.", both)
        assertEquals(listOf("Frist Rekurs · Mo 04.01. · noch 17 Tage", "Heute: die Vignette"), bothLines)
        assertNull(DueText.briefing(emptyList(), today))
        // A plan next week is no matter of the briefing; a deadline past for more than 7 days neither.
        assertNull(DueText.briefing(listOf(DueEntry(id = "qqqqqq", kind = DueKind.PLAN, title = "Paket", due = today.plusDays(5))), today))
        assertNull(DueText.briefing(listOf(entryOf(compute(s1)).copy(due = today.minusDays(8))), today))
    }

    @Test fun theGreetingOnlyForZeroToThreeDays() {
        val r = compute(s1)
        for (days in 0L..3L) {
            val suggestion = DueText.greeting(listOf(entryOf(r).copy(due = today.plusDays(days))), today)
            assertNotNull(suggestion)
            assertEquals(OwnerSuggestionKind.DUE_SOON, suggestion!!.kind)
            assertNull(suggestion.order)
            assertEquals("k7q2mx:2026-12-18", suggestion.subject)
            assertTrue(suggestion.text.length in 2..160)
        }
        assertEquals("Übrigens: Heute endet die Frist ‚Rekurs‘.", DueText.greeting(listOf(entryOf(r).copy(due = today)), today)!!.text)
        assertEquals("Übrigens: Die Frist ‚Rekurs‘ endet übermorgen, am Sonntag, 20. Dezember.",
            DueText.greeting(listOf(entryOf(r).copy(due = today.plusDays(2))), today)!!.text)
        assertNull(DueText.greeting(listOf(entryOf(r).copy(due = today.plusDays(4))), today))
        assertNull(DueText.greeting(listOf(entryOf(r).copy(due = today.minusDays(1))), today))
        assertNull(DueText.greeting(listOf(entryOf(r).copy(due = today, done = true)), today))
        val plan = DueEntry(id = "pppppp", kind = DueKind.PLAN, title = "die Vignette", due = today)
        assertEquals("Übrigens: Für heute hast du dir ‚die Vignette‘ vorgenommen.", DueText.greeting(listOf(plan), today)!!.text)
        assertNull(DueText.greeting(listOf(plan.copy(due = today.plusDays(1))), today))
    }

    @Test fun g13OnlyAfterTheEighteenthOfJune2028() {
        val r = compute(DueInput(LocalDate.of(2028, 6, 15), DueDelivery.PERSONAL, 14, DueUnit.DAYS))
        assertFalse(DueText.result(r, DueDelivery.PERSONAL, LocalDate.of(2028, 6, 18), false).contains(DueText.G13))
        assertTrue(DueText.result(r, DueDelivery.PERSONAL, LocalDate.of(2028, 6, 19), false).contains(DueText.G13))
        assertFalse(DueText.explain(entryOf(compute(s1)), today).contains(DueText.G13))
    }

    @Test fun theCalculationAgainAndItsLimits() {
        val entry = entryOf(compute(s1))
        val answer = DueText.explain(entry, today)
        assertEquals(listOf("TAFEL"), checkedSlots(answer))
        assertTrue(answer.contains(DueText.POST))
        assertTrue(answer.contains(DueText.G1))
        assertTrue(answer.contains(DueText.G5))
        val fixed = DueEntry(id = "ffffff", kind = DueKind.DEADLINE, title = "Stellungnahme", due = LocalDate.of(2027, 1, 8))
        assertEquals(DueText.G14, DueText.explain(fixed, today))
        assertEquals("Welche meinst du: 1. Rekurs bis 4. Jänner oder 2. Rekurs bis 11. Jänner?",
            DueText.which(listOf(entry, entry.copy(id = "zzzzzz", due = LocalDate.of(2027, 1, 11)))))
        assertEquals("Den 31. Februar gibt es nicht – welchen Tag meinst du?", DueText.g11(31, "Februar"))
        assertEquals("Wirklich alle sieben löschen? Das kann ich nicht rückgängig machen.", DueText.askRemoveAll(7))
        assertEquals("Erledigt: Rekurs.", DueText.done(entry.copy(calendar = DueCalendarState.NONE)))
        assertTrue(DueText.done(entry.copy(calendar = DueCalendarState.CONFIRMED)).contains("lösche ich nicht"))
        assertEquals("Steht drin: Montag, 4. Jänner, ganztägig.", DueText.calendarFound(LocalDate.of(2027, 1, 4), null, today))
        assertEquals("Soll ich eine Woche vorher, am Montag, 28. Dezember, noch einen Vorfrist-Eintrag machen?",
            DueText.askVorfrist(LocalDate.of(2026, 12, 28), today))
        assertEquals("Wichtig: Zugestellt ist es schon am ersten Abholtag, Montag, 21. Dezember – auch wenn du es später " +
            "abholst. Ab da läuft die Frist. Soll ich mir das Abholen für Montag merken?",
            DueText.pickupHint(LocalDate.of(2026, 12, 21), today, offerPickup = true))
        assertTrue(DueText.planNoted("die Vignette", LocalDate.of(2026, 12, 25), null, today)
            .startsWith("Notiert: Freitag, 25. Dezember (Feiertag: Weihnachten) – die Vignette."))
    }
}
