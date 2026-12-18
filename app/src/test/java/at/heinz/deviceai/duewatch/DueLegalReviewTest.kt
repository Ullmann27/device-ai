package at.heinz.deviceai.duewatch

import at.heinz.deviceai.duewatch.law.AustrianDeadlines
import at.heinz.deviceai.duewatch.law.DueAuthority
import at.heinz.deviceai.duewatch.law.DueDelivery
import at.heinz.deviceai.duewatch.law.DueInput
import at.heinz.deviceai.duewatch.law.DueOutcome
import at.heinz.deviceai.duewatch.law.DueRemedy
import at.heinz.deviceai.duewatch.law.DueResult
import at.heinz.deviceai.duewatch.law.DueStepPart
import at.heinz.deviceai.duewatch.law.DueUnit
import at.heinz.deviceai.lanes.OwnerAreaLanes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/**
 * Gegenprüfung Recht: what the legal review found against the RIS text, each finding first shown red
 * ([theDateOfTheLetterSaidRightAwayIsTaken] guards what was already right). Today is Friday, 18 December 2026, 10:00 in
 * Vienna. Every case is made up.
 */
class DueLegalReviewTest {
    private val vienna = ZoneId.of("Europe/Vienna")
    private val clock = Clock.fixed(Instant.parse("2026-12-18T09:00:00Z"), vienna)
    private val today = LocalDate.of(2026, 12, 18)
    private val host = DueFakeHost()
    private val store = FakeDueStore()
    private val calendar = FakeDueCalendar()
    private val lane = OwnerDueLane(host, clock, store = { store }, calendar = { calendar })
    private val lanes = OwnerAreaLanes(listOf(lane))

    private fun say(sentence: String): Boolean = lanes.serve(sentence) || lanes.handle(sentence)

    private fun book(): List<DueEntry> = DueBook(store) { today }.open().openEntries()

    private fun compute(input: DueInput): DueResult = (AustrianDeadlines.compute(input) as DueOutcome.Result).result

    // --- The day the owner names must be the day the law counts from -------------------------------------------------

    /**
     * § 26 Abs 2 ZustG (NOR40096041): served on the third Werktag after the hand-over to the post – the date of the
     * letter at the earliest. The day the letter lay in the letterbox is later; counted from it the last day comes too late
     * (letter of Monday 14.12.: served Thursday 17.12., two weeks end on Thursday 31.12.; from the 17th it would be 04.01.).
     */
    @Test fun theDayALetterWasFoundIsNotTheDateOfTheLetter() {
        assertTrue(say("Ich habe gestern einen normalen Brief vom Magistrat im Postkasten gefunden, Einspruch zwei Wochen"))
        assertEquals(DueText.askDay(DueDelivery.PLAIN_MAIL), host.replies.last())
        assertTrue(book().isEmpty())
        assertTrue(say("vom 14. Dezember"))
        val entry = book().single()
        assertEquals(LocalDate.of(2026, 12, 17), entry.served)
        assertEquals(LocalDate.of(2026, 12, 31), entry.due)
    }

    @Test fun theDateOfTheLetterSaidRightAwayIsTaken() {
        assertTrue(say("Ich habe einen normalen Brief vom 14. Dezember im Postkasten gehabt, Einspruch zwei Wochen"))
        assertEquals(LocalDate.of(2026, 12, 31), book().single().due)
    }

    /** A letter that „came today“, then said to have been in the letterbox: today is not the date of the letter. */
    @Test fun aDayOfArrivalSaidFirstIsNotTakenAsTheDateOfTheLetter() {
        assertTrue(say("Heute ist ein Bescheid von der Bezirkshauptmannschaft gekommen, Beschwerde vier Wochen."))
        assertEquals(DueText.ASK_DELIVERY, host.replies.last())
        assertTrue(say("einfach im Postkasten"))
        assertEquals(DueText.askDay(DueDelivery.PLAIN_MAIL), host.replies.last())
        assertTrue(book().isEmpty())
    }

    /**
     * § 17 Abs 3 ZustG (NOR40096031): served on the first day of the pick-up period. The day the slip was found or the
     * letter was fetched can be later – only a day named as the start of the period is taken, else it is asked.
     */
    @Test fun theDayTheSlipWasFoundIsNotTheFirstDayOfThePickUpPeriod() {
        assertTrue(say("Ich habe gestern einen gelben Zettel vom Gericht im Postkasten gefunden, Rekurs vierzehn Tage"))
        assertEquals(DueText.askDay(DueDelivery.DEPOSITED), host.replies.last())
        assertTrue(book().isEmpty())
        // On a Friday „ab Mittwoch“ is either the coming Wednesday or the past one; the later reading would be unsafe.
        assertTrue(say("ab Mittwoch"))
        assertEquals("Kommenden Mittwoch, 23. Dezember, oder vergangenen Mittwoch, 16. Dezember?", host.replies.last())
        assertTrue(book().isEmpty())
        assertTrue(say("den vergangenen"))
        assertEquals(LocalDate.of(2026, 12, 16), book().single().served)
    }

    @Test fun aDayOfReceiptSaidBeforeTheYellowSlipWasNamedIsAskedAgain() {
        assertTrue(say("Ich habe am Montag einen Beschluss vom Gericht auf der Post bekommen, Rekurs vierzehn Tage"))
        assertEquals(DueText.ASK_DELIVERY, host.replies.last())
        assertTrue(say("hinterlegt mit gelbem Zettel"))
        assertEquals(DueText.askDay(DueDelivery.DEPOSITED), host.replies.last())
        assertTrue(book().isEmpty())
    }

    @Test fun theStartOfThePickUpPeriodIsStillTakenRightAway() {
        assertTrue(DueWishes.facts("Ich hab einen gelben Zettel vom Gericht, abholbereit ab Montag").dayText!!.contains("ab Montag"))
        assertTrue(DueWishes.facts("Gelber Zettel vom Gericht, hinterlegt am 14. Dezember").dayText!!.contains("14. Dezember"))
        assertNull(DueWishes.facts("Ich habe gestern einen gelben Zettel gefunden").dayText)
    }

    /**
     * § 35 Abs 5, 6 ZustG (NOR40211388): served when fetched, at the latest on the first Werktag after the first
     * notification. The day it was opened can be later than both.
     */
    @Test fun theDayAnElectronicLetterWasOpenedIsNotItsArrival() {
        assertTrue(say("Ich habe gestern im Postkorb einen Beschluss vom Gericht geöffnet, Rekurs vierzehn Tage"))
        assertEquals(DueText.askDay(DueDelivery.ELECTRONIC), host.replies.last())
        assertTrue(book().isEmpty())
    }

    /** § 16 Abs 1 ZustG (NOR40096030): a hand-over to an adult of the household serves the document that day. */
    @Test fun theQuestionForTheDayOfAHandOverNamesTheHousehold() {
        assertTrue(DueText.askDay(DueDelivery.PERSONAL), DueText.askDay(DueDelivery.PERSONAL).contains("Haushalt"))
    }

    // --- Where the suspension of § 222 ZPO never applies -----------------------------------------------------------

    /**
     * § 39 Abs 4 ASGG (NOR40124905), § 78 Abs 2 Z 3 EO (NOR40233593), § 254 Abs 1 Z 4 IO (NOR40254170): „§ 222 ZPO ist
     * nicht anzuwenden“ – so no suspension is offered there, and its condition says so.
     */
    @Test fun theSuspensionIsNeverOfferedBeforeTheLabourCourtInExecutionOrInsolvency() {
        for (sentence in listOf(
            "Ich habe ein Urteil vom Arbeits- und Sozialgericht bekommen, Berufung vier Wochen",
            "Ich habe ein Urteil vom Arbeitsgericht bekommen, Berufung vier Wochen",
            "Ein Beschluss vom Sozialgericht, Rekurs vierzehn Tage",
            "Ich habe eine Exekutionsbewilligung bekommen, Rekurs vierzehn Tage",
            "Beschluss im Insolvenzverfahren, Rekurs vierzehn Tage",
            "Beschluss im Schuldenregulierungsverfahren, Rekurs vierzehn Tage",
            "Ein Beschluss im Konkurs, Rekurs vierzehn Tage",
        )) assertEquals(sentence, true, DueWishes.facts(sentence).exception)
        assertEquals(DueAuthority.COURT_UNSURE, DueWishes.facts("Ein Schreiben vom Sozialgericht").authority)
        assertTrue(say("Ich habe am Montag ein Urteil vom Arbeits- und Sozialgericht persönlich übernommen, Berufung vier Wochen"))
        val entry = book().single()
        assertEquals(LocalDate.of(2027, 1, 11), entry.due)
        assertNull("keine Hemmung vor dem Arbeits- und Sozialgericht", entry.later)
    }

    @Test fun theConditionOfTheSuspensionNamesWhereItNeverApplies() {
        val condition = AustrianDeadlines.LATER_IF_HEMMUNG
        assertTrue(condition, condition.startsWith("nur im Zivilprozess"))
        for (word in listOf("Arbeits- und Sozialgericht", "Exekution", "Insolvenz", "Berufung", "Rekurs", "Revision")) {
            assertTrue("$word: $condition", condition.contains(word))
        }
        val s1 = compute(DueInput(LocalDate.of(2026, 12, 21), DueDelivery.DEPOSITED, 14, DueUnit.DAYS,
            DueAuthority.COURT_UNSURE, DueRemedy.APPEAL_LIKE))
        val spoken = DueText.later(s1, today)!!
        assertTrue(spoken, spoken.contains("Arbeits- und Sozialgericht"))
        assertTrue(spoken, spoken.contains("Exekution") && spoken.contains("Insolvenz"))
    }

    // --- The honest limits: tax, criminal matters, VwGH, VfGH ------------------------------------------------------

    @Test fun taxAndCriminalMattersAreNotComputedWhateverTheWord() {
        for (sentence in listOf(
            "Ich habe einen Einkommensteuerbescheid persönlich übernommen, am Montag, Beschwerde ein Monat",
            "Ein Bescheid des Finanzamts, Beschwerde ein Monat",
            "Ein Beschluss vom Bundesfinanzgericht, Revision sechs Wochen",
            "Eine Ladung vom Landesgericht für Strafsachen, Einspruch vierzehn Tage",
            "Ein Brief von der Staatsanwältin, Einspruch vierzehn Tage",
            "Ich habe einen Strafantrag bekommen, Einspruch vierzehn Tage",
            "Ich habe eine Anklageschrift bekommen, Einspruch vierzehn Tage",
            "Ein Bescheid über die Umsatzsteuer, Beschwerde ein Monat",
            "Ein Bescheid vom Zollamt, Beschwerde ein Monat",
        )) assertTrue(sentence, DueWishes.facts(sentence).outOfScope)
        // Administrative penal matters stay: they follow the AVG (§ 24 VStG).
        for (sentence in listOf("Eine Strafverfügung der Bezirkshauptmannschaft, Einspruch vierzehn Tage",
                "Ein Straferkenntnis vom Magistrat, Beschwerde vier Wochen", "Ein Verwaltungsstrafverfahren, Einspruch vierzehn Tage")) {
            assertFalse(sentence, DueWishes.facts(sentence).outOfScope)
        }
        assertTrue(say("Ich habe einen Einkommensteuerbescheid persönlich übernommen, am Montag, Beschwerde ein Monat"))
        assertEquals(DueText.G3, host.replies.last())
        assertTrue(book().isEmpty())
    }

    // --- Each step names the rule that carries it ------------------------------------------------------------------

    /** § 33 Abs 2 AVG (NOR40254631) never ends a deadline on the 24th of December: that day stands on § 126 ZPO. */
    @Test fun aRecommendedChristmasEveIsNeverAttributedToTheAvg() {
        val v3 = compute(DueInput(LocalDate.of(2026, 12, 10), DueDelivery.PERSONAL, 2, DueUnit.WEEKS, DueAuthority.AUTHORITY,
            DueRemedy.UNSURE))
        assertEquals(LocalDate.of(2026, 12, 24), v3.lastDay)
        val line = v3.steps.first { it.part == DueStepPart.RESULT }
        assertFalse(line.source, line.source.contains("§ 33 Abs 2 AVG"))
        assertEquals("§ 33 Abs 2 AVG", v3.steps.last().source)
        // A day the AVG itself would end on keeps its source.
        val v15 = compute(DueInput(LocalDate.of(2027, 3, 4), DueDelivery.PERSONAL, 4, DueUnit.WEEKS, DueAuthority.AUTHORITY,
            DueRemedy.UNSURE))
        assertEquals("§ 33 Abs 2 AVG", v15.steps.first { it.part == DueStepPart.RESULT }.source)
    }

    /** § 89 Abs 1 GOG, § 33 Abs 3 AVG: the post does not count for procedural deadlines only – not for a payment. */
    @Test fun aFixedDayCarriesThePostOnlyForProceduralDeadlines() {
        val fixed = DueEntry(id = "f1", kind = DueKind.DEADLINE, title = "Vignette", due = LocalDate.of(2027, 1, 15))
        val text = DueText.calendarDescription(fixed, "kennung")
        assertFalse(text, text.contains(DueText.POST))
        assertTrue(text, text.contains("§ 89 Abs 1 GOG") && text.contains("Zahlung"))
    }
}
