package at.heinz.deviceai.briefing

import at.heinz.deviceai.duewatch.DueEntry
import at.heinz.deviceai.duewatch.DueKind
import at.heinz.deviceai.duewatch.DueText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalTime

/**
 * The briefing with the owner's own deadlines and plans (area waechter): the sentence follows the appointments, the
 * deadline lines head the task card and the card keeps its four lines. Without them the briefing stays as it was.
 * Made-up entries; today is Friday, 18 December 2026.
 */
class ContinuumBriefingDueTest {
    private val today = LocalDate.of(2026, 12, 18)

    private fun parts(due: ContinuumDueSummary?, work: List<String>) = ContinuumBriefingParts(today, null,
        ContinuumCalendarRead.NotGranted, null, null, ContinuumWeatherOutcome.NoPlace, work, null, emptyList(), emptyList(),
        newsFollows = false, due = due)

    private val work = listOf("Bericht: Seite 2 prüfen", "Archiv: Fotos sortieren", "Notiz: Einkaufsliste")

    @Test fun theDeadlinesAreSaidAfterTheAppointmentsAndHeadTheTaskCard() {
        val summary = DueText.briefing(listOf(
            DueEntry(id = "frst01", kind = DueKind.DEADLINE, title = "Rekurs", due = LocalDate.of(2026, 12, 21)),
            DueEntry(id = "plan01", kind = DueKind.PLAN, title = "Anruf beim Installateur", due = LocalDate.of(2026, 12, 19),
                time = LocalTime.of(9, 0)),
            DueEntry(id = "frst02", kind = DueKind.DEADLINE, title = "Stellungnahme", due = LocalDate.of(2027, 1, 11)),
        ), today)
        assertNotNull(summary)
        val due = ContinuumDueSummary(summary!!.first, summary.second)
        val parts = parts(due, work)
        val spoken = ContinuumBriefingText.spoken(parts)
        assertTrue(spoken, spoken.contains("Fristen: Der Rekurs endet am Montag, 21. Dezember – in 3 Tagen."))
        assertTrue(spoken, spoken.contains("Für morgen: Anruf beim Installateur."))
        val appointments = spoken.indexOf("Termine kann ich dir nicht nennen")
        val deadlines = spoken.indexOf("Fristen:")
        assertTrue(spoken, appointments in 0 until deadlines)
        assertTrue(spoken, deadlines < spoken.indexOf("Für das Wetter"))
        assertTrue(spoken, deadlines < spoken.indexOf("Offen sind noch"))
        val tasks = ContinuumBriefingText.cards(parts).single { it.kind == ContinuumBriefingBoard.Kind.TASKS }
        assertEquals(due.lines.first(), tasks.lines.first())
        assertTrue(tasks.lines.first(), tasks.lines.first().startsWith("Frist Rekurs · Mo 21.12."))
        assertTrue(tasks.lines.toString(), tasks.lines.size <= 4)
        assertEquals("+ 3 weitere", tasks.lines.last())
        assertEquals(ContinuumBriefingBoard.State.ATTENTION, tasks.state)
    }

    @Test fun withoutDeadlinesTheBriefingIsAsBefore() {
        val plain = parts(null, work.take(1))
        val spoken = ContinuumBriefingText.spoken(plain)
        assertFalse(spoken, spoken.contains("Fristen"))
        assertEquals(spoken, ContinuumBriefingText.spoken(plain.copy(due = ContinuumDueSummary(null, emptyList()))))
        val tasks = ContinuumBriefingText.cards(plain).single { it.kind == ContinuumBriefingBoard.Kind.TASKS }
        assertEquals(listOf("Bericht: Seite 2 prüfen"), tasks.lines)
        // Nothing due on the list: DueBriefing gives no summary, so the host gives none.
        assertEquals(null, DueText.briefing(listOf(
            DueEntry(id = "plan02", kind = DueKind.PLAN, title = "die Vignette", due = LocalDate.of(2026, 12, 25))), today))
    }
}
