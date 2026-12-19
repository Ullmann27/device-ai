package at.heinz.deviceai.understanding

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The question back in front of the model: when it asks, how it reads the answer, and when it stays silent. */
class OwnerClarityDialogueTest {

    private fun wide(text: String, name: String? = null) = OwnerQuestionClarity.wideQuestion(text, name)

    /** Sentences of the neighbouring areas: none of them is a wide question, none of them is an answer. */
    private val neighbours = listOf(
        "Ruf Anna an",
        "Schreib Anna auf WhatsApp, dass ich später komme",
        "Schreib Anna eine SMS: Ich komme später",
        "Zeig mir die verpassten Anrufe",
        "Fass mir die Nachrichten zusammen",
        "Schalte den Fernseher ein",
        "Mach den Fernseher leiser",
        "Spiel Musik von Queen",
        "Spiel das neueste Video auf YouTube",
        "Navigiere nach Graz",
        "Wie lange brauche ich noch bis nach Hause?",
        "Wie viel Sprit hat das Auto noch?",
        "Wie ist der Reifendruck vom Auto?",
        "Öffne die Akte Beispiel",
        "Öffne das PDF Testbericht",
        "Fass Seite 2 zusammen und speichere es als Word",
        "Programmiere mir eine kleine App für Einkaufslisten",
        "Zeig dich im Ganzkörper",
        "Wo ist der Eiffelturm?",
        "Wie wird das Wetter morgen?",
        "Was steht heute in meinem Kalender?",
        "Öffne am Computer den Browser",
        "Stopp",
        "Nein, ich meinte Max"
    )

    // ── which questions are wide ──────────────────────────────────────────────────────────────────────────────

    @Test fun bareWideQuestionsAreWide() {
        listOf(
            "Wie funktioniert ein Auto?",
            "Wie funktionieren Autos?",
            "Kannst du mir erklären, wie ein Computer funktioniert?",
            "Erklär mir, wie künstliche Intelligenz funktioniert.",
            "Wie funktioniert eigentlich ein Smartphone?",
            "Wie arbeitet ein Rechner?",
            "Sag mal, wie funktioniert so ein Handy?"
        ).forEach { assertNotNull(it, wide(it)) }
    }

    @Test fun anyOtherContentWordMakesItClear() {
        listOf(
            "Wie funktioniert mein Auto?",
            "Wie funktioniert ein Auto in Österreich?",
            "Erklär mir kurz, wie ein Auto funktioniert",
            "Wie funktioniert ein Auto allgemein?",
            "Wie funktioniert ein Auto ohne Fahrer?",
            "Wie funktionieren Computer und Handys?",
            "Erzähl mir was über Autos",
            "Wie funktioniert das Auto von Max?"
        ).forEach { assertNull(it, wide(it)) }
    }

    @Test fun definitionsAndStatusQuestionsAreClear() {
        listOf(
            "Was ist ein Auto?",
            "Was ist KI?",
            "Wie läuft der Computer?",
            "Wie geht es dem Handy?",
            "Wie macht man ein Auto?",
            "Die Erklärung zum Auto bitte"
        ).forEach {
            assertNull(it, wide(it))
            assertEquals(it, QuestionClarity.Clear, OwnerQuestionClarity.assess(it))
        }
    }

    @Test fun neighbourSentencesAreNeverWide() {
        neighbours.forEach {
            assertNull(it, wide(it))
            assertEquals(it, QuestionClarity.Clear, OwnerQuestionClarity.assess(it))
        }
    }

    @Test fun theAssistantsNameDoesNotCount() {
        assertNull(wide("Jarvis, wie funktioniert ein Auto?"))
        assertNotNull(wide("Jarvis, wie funktioniert ein Auto?", "Jarvis"))
        assertTrue(OwnerQuestionClarity.assess("Jarvis, wie funktioniert ein Auto?", assistantName = "Jarvis")
            is QuestionClarity.AskBack)
    }

    @Test fun assessAndWideQuestionAgree() {
        val w = checkNotNull(wide("Wie funktioniert ein Auto?"))
        assertEquals(QuestionClarity.AskBack(w.askBack), OwnerQuestionClarity.assess("Wie funktioniert ein Auto?"))
        assertEquals(1, w.askBack.count { it == '?' })
        assertEquals(0, w.overview.count { it == '?' })
        assertTrue(w.overview.contains(w.sideA) && w.overview.contains(w.sideB))
    }

    // ── reading the answer ─────────────────────────────────────────────────────────────────────────────────────

    @Test fun answersThatPickASideKeepTheOwnersWords() {
        val w = checkNotNull(wide("Wie funktioniert ein Auto?"))
        assertEquals("gemeint: den Motor", OwnerQuestionClarity.clarification(w, "den Motor"))
        assertEquals("gemeint: Eher das Äußere", OwnerQuestionClarity.clarification(w, "Eher das Äußere."))
        assertEquals("gemeint: Die Bremsen", OwnerQuestionClarity.clarification(w, "Die Bremsen"))
        assertEquals("gemeint: Beides, aber vor allem den Lack",
            OwnerQuestionClarity.clarification(w, "Beides, aber vor allem den Lack"))
    }

    @Test fun ordinalAndOverviewAnswers() {
        val w = checkNotNull(wide("Wie funktioniert ein Auto?"))
        assertEquals("gemeint: " + w.sideA, OwnerQuestionClarity.clarification(w, "Das Erste"))
        assertEquals("gemeint: " + w.sideB, OwnerQuestionClarity.clarification(w, "das zweite bitte"))
        assertEquals(w.overviewClarification, OwnerQuestionClarity.clarification(w, "Beides"))
        assertEquals(w.overviewClarification, OwnerQuestionClarity.clarification(w, "egal"))
    }

    @Test fun aNegatedPickIsNoPick() {
        val w = checkNotNull(wide("Wie funktioniert ein Auto?"))
        listOf("Nicht das erste", "Das zweite nicht", "Beides nicht", "Nicht beides", "Keins von beiden",
            "Weder das erste noch das zweite", "Nicht so grob")
            .forEach { assertNull(it, OwnerQuestionClarity.clarification(w, it)) }
        // A named side keeps the owner's own words – the model reads the negation as he said it.
        assertEquals("gemeint: Nicht den Motor, das Äußere",
            OwnerQuestionClarity.clarification(w, "Nicht den Motor, das Äußere"))
        // Through the dialogue: no clarified question, the turn keeps its own route.
        val d = OwnerClarityDialogue()
        assertTrue(d.beforeModel("Wie funktioniert ein Auto?", "s1", 3, mayAsk = true) is OwnerClarityDialogue.Step.Ask)
        assertNull(d.answer("Nicht das erste", "s1", 3))
        assertFalse(d.waiting("s1", 3))
    }

    @Test fun ordersQuestionsAndStrayWordsAreNoAnswer() {
        val w = checkNotNull(wide("Wie funktioniert ein Auto?"))
        (neighbours + listOf("Ja", "Nein", "Danke", "Was ist mit dem Motor?", "Mach den Motor an",
            "Zeig mir den Lack", "Schreib Max, dass der Lack fertig ist", "x".repeat(81),
            "den Motor und das Getriebe und die Kupplung und die Bremsen und den Auspuff bitte"))
            .forEach { assertNull(it, OwnerQuestionClarity.clarification(w, it)) }
    }

    @Test fun anOrderVerbFurtherInIsAnOrderToo() {
        val handy = checkNotNull(wide("Wie funktioniert ein Handy?"))
        listOf(
            "Coding-Agent, schreib Tests für die App",
            "Bitte öffne die Apps",
            "Akku prüfen",
            "Den Akku bitte prüfen",
            "Die Apps löschen",
            "Routine alle 30 Minuten: prüfe den Akku",
            "Speicher die Apps"
        ).forEach { assertNull(it, OwnerQuestionClarity.clarification(handy, it)) }
        // The owner speaking of himself, a word of the question's own sides and a noun that is also an imperative.
        assertEquals("gemeint: ich suche eher was zur Technik",
            OwnerQuestionClarity.clarification(handy, "ich suche eher was zur Technik"))
        val computer = checkNotNull(wide("Wie funktioniert ein Computer?"))
        assertEquals("gemeint: den Speicher", OwnerQuestionClarity.clarification(computer, "den Speicher"))
        val auto = checkNotNull(wide("Wie funktioniert ein Auto?"))
        assertEquals("gemeint: Den technischen Teil", OwnerQuestionClarity.clarification(auto, "Den technischen Teil"))
    }

    // ── the dialogue ───────────────────────────────────────────────────────────────────────────────────────────

    @Test fun asksOnceAndTheNextTurnsAnswerGoesToTheModel() {
        val d = OwnerClarityDialogue()
        val step = d.beforeModel("Wie funktioniert ein Auto?", "s1", 7, mayAsk = true)
        assertTrue(step is OwnerClarityDialogue.Step.Ask)
        assertTrue(d.waiting("s1", 7))
        assertEquals("Wie funktioniert ein Auto? – gemeint: den Antrieb", d.answer("den Antrieb", "s1", 7))
        assertFalse(d.waiting("s1", 7))
        // Asked once: the same words later are no answer any more.
        assertNull(d.answer("den Antrieb", "s1", 7))
    }

    @Test fun anythingButTheAnswerDropsTheQuestion() {
        val d = OwnerClarityDialogue()
        d.beforeModel("Wie funktioniert ein Auto?", "s1", 7, mayAsk = true)
        assertNull(d.answer("Ruf Anna an", "s1", 7))
        assertNull("dropped after a sentence that was no answer", d.answer("den Antrieb", "s1", 7))

        d.beforeModel("Wie funktioniert ein Auto?", "s1", 8, mayAsk = true)
        assertNull("another turn was handled in between", d.answer("den Antrieb", "s1", 9))
        d.beforeModel("Wie funktioniert ein Auto?", "s1", 10, mayAsk = true)
        assertNull("another chat", d.answer("den Antrieb", "s2", 10))
        d.beforeModel("Wie funktioniert ein Auto?", "s1", 11, mayAsk = true)
        d.clear()
        assertNull(d.answer("den Antrieb", "s1", 11))
    }

    @Test fun aSentenceAnAreaLaneTakesIsNeverTheAnswer() {
        val d = OwnerClarityDialogue()
        d.beforeModel("Wie funktioniert ein Computer?", "s1", 3, mayAsk = true)
        assertNull(d.answer("die Software", "s1", 3, otherLaneTakes = { true }))
        d.beforeModel("Wie funktioniert ein Computer?", "s1", 4, mayAsk = true)
        assertNull("a lane that throws counts as taking it",
            d.answer("die Software", "s1", 4, otherLaneTakes = { error("kaputt") }))
        d.beforeModel("Wie funktioniert ein Computer?", "s1", 5, mayAsk = true)
        assertEquals("Wie funktioniert ein Computer? – gemeint: die Software",
            d.answer("die Software", "s1", 5, otherLaneTakes = { false }))
    }

    @Test fun whileAnotherQuestionIsOpenItSaysItsAssumptionInstead() {
        val d = OwnerClarityDialogue()
        val step = d.beforeModel("Wie funktioniert ein Auto?", "s1", 7, mayAsk = false)
        assertTrue(step is OwnerClarityDialogue.Step.Assume)
        step as OwnerClarityDialogue.Step.Assume
        assertEquals(0, step.spoken.count { it == '?' })
        assertTrue(step.modelQuestion.startsWith("Wie funktioniert ein Auto? – bitte als kurzer Überblick"))
        assertFalse("nothing waits for an answer", d.waiting("s1", 7))
    }

    @Test fun clearQuestionsAndOrdersProceedUnchanged() {
        val d = OwnerClarityDialogue()
        (neighbours + listOf("Wie funktioniert der Motor vom Auto?", "Erzähl mir einen Witz"))
            .forEach { assertEquals(it, OwnerClarityDialogue.Step.Proceed, d.beforeModel(it, "s1", 1, mayAsk = true)) }
        assertFalse(d.waiting("s1", 1))
    }

    @Test fun aNewWideQuestionReplacesTheOpenOne() {
        val d = OwnerClarityDialogue()
        d.beforeModel("Wie funktioniert ein Auto?", "s1", 1, mayAsk = true)
        d.beforeModel("Wie funktioniert ein Handy?", "s1", 2, mayAsk = true)
        assertEquals("Wie funktioniert ein Handy? – gemeint: die Apps", d.answer("die Apps", "s1", 2))
    }
}
