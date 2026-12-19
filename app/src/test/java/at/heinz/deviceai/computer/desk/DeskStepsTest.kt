package at.heinz.deviceai.computer.desk

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DeskStepsTest {
    private fun click(label: String?, secret: Boolean = false) = DeskStep(DeskStepKind.KLICKEN, target = label, secret = secret)
    private fun type(field: String, text: String, secret: Boolean = false) =
        DeskStep(DeskStepKind.TIPPEN, target = field, text = text, secret = secret)
    private fun key(key: DeskKey) = DeskStep(DeskStepKind.TASTE, key = key)
    private val look = DeskStep(DeskStepKind.ANSEHEN)

    @Test fun theListOfHarmlessStepsIsExactlyTheDocumentedOne() {
        assertTrue(DeskSafety.judge(look).harmless)
        assertTrue(DeskSafety.judge(DeskStep(DeskStepKind.AUSSCHNITT)).harmless)
        assertTrue(DeskSafety.judge(DeskStep(DeskStepKind.ROLLEN, target = "Liste")).harmless)
        assertTrue(DeskSafety.judge(DeskStep(DeskStepKind.WARTEN, waitMillis = 10_000)).harmless)
        assertFalse(DeskSafety.judge(DeskStep(DeskStepKind.WARTEN, waitMillis = 10_001)).harmless)
        assertTrue(DeskSafety.judge(click("Suchen")).harmless)
        assertTrue(DeskSafety.judge(click("Einstellungen")).harmless)
        assertTrue(DeskSafety.judge(type("Suchen", "Beispielort")).harmless)
        assertTrue(DeskSafety.judge(key(DeskKey.ZURUECK)).harmless)
        assertTrue(DeskSafety.judge(key(DeskKey.TAB)).harmless)
        assertTrue(DeskSafety.judge(key(DeskKey.ESCAPE)).harmless)
        assertFalse(DeskSafety.judge(key(DeskKey.ENTER)).harmless)
        assertFalse(DeskSafety.judge(key(DeskKey.LOESCHEN)).harmless)
    }

    @Test fun effectsOutsideTheScreenAlwaysAsk() {
        for (label in listOf("Senden", "Send", "Teilen", "Anrufen", "Löschen", "Jetzt kaufen", "Bezahlen",
                "Kostenpflichtig bestellen", "Abonnieren", "App installieren", "Anmelden", "Sign in", "Bestätigen",
                "Zurücksetzen", "Allow", "Formular absenden", "Überweisen.", "In den Papierkorb")) {
            val judgement = DeskSafety.judge(click(label))
            assertFalse(label, judgement.harmless)
            assertEquals(DeskVerdict.FRAGEN, judgement.verdict)
        }
        assertFalse(DeskSafety.judge(click("")).harmless)
        assertFalse(DeskSafety.judge(click(null)).harmless)
        assertFalse(DeskSafety.judge(click("PIN", secret = true)).harmless)
        assertFalse(DeskSafety.judge(type("Passwort", "erfunden", secret = true)).harmless)
        assertFalse(DeskSafety.judge(DeskStep(DeskStepKind.ROLLEN, target = "Löschen")).harmless)
    }

    @Test fun sendingCompletingAndBareDialogAnswersInsideLongerLabelsAsk() {
        // Gegenprüfung: these labels were judged harmless before – the send word stood after the first word, the order
        // was completed with a noun, or the button only answered a dialog whose question it does not carry.
        for (label in listOf("Jetzt senden", "E-Mail senden", "Antrag übermitteln", "Übermitteln", "Bestellung abschließen",
                "Kauf abschließen", "Jetzt buchen", "Vertrag kündigen", "Stornieren", "Dateien hochladen",
                "Jetzt veröffentlichen", "Beitrag teilen", "OK", "Ja", "Ja, fortfahren", "Yes", "Continue", "Spenden")) {
            assertFalse(label, DeskSafety.judge(click(label)).harmless)
        }
        // A line break in typed text can send it like ENTER; the same text without one stays a draft.
        assertFalse(DeskSafety.judge(type("Nachricht", "Hallo\n")).harmless)
        assertFalse(DeskSafety.judge(type("Nachricht", "Hallo\r")).harmless)
        assertTrue(DeskSafety.judge(type("Nachricht", "Hallo")).harmless)
        // Plain navigation stays in the fast lane; nouns that only contain a risky word are not that word.
        for (label in listOf("Weiter", "Zurück", "Suchen", "Buchungen anzeigen", "Kaufberatung", "Japan")) {
            assertTrue(label, DeskSafety.judge(click(label)).harmless)
        }
    }

    @Test fun wordsAreMatchedAsWordsNotAsFragments() {
        // "Formatvorlagen", "Updates-Verlauf" style fragments are not the risky word itself; whole words are.
        assertTrue(DeskSafety.judge(click("Formatvorlagen")).harmless)
        assertTrue(DeskSafety.judge(click("Krankenkassenliste")).harmless)
        assertFalse(DeskSafety.judge(click("Kasse")).harmless)
        assertFalse(DeskSafety.judge(click("Jetzt löschen")).harmless)
    }

    @Test fun stepsRefuseMismatchedFields() {
        for (bad in listOf<() -> DeskStep>(
            { DeskStep(DeskStepKind.KLICKEN, text = "x") },
            { DeskStep(DeskStepKind.TIPPEN, target = "Feld") },
            { DeskStep(DeskStepKind.TASTE) },
            { DeskStep(DeskStepKind.ANSEHEN, key = DeskKey.TAB) },
            { DeskStep(DeskStepKind.KLICKEN, waitMillis = 5) },
            { DeskStep(DeskStepKind.WARTEN, waitMillis = -1) },
            { DeskStep(DeskStepKind.KLICKEN, target = "x".repeat(201)) },
            { DeskStep(DeskStepKind.TIPPEN, target = "Feld", text = "x".repeat(501)) })) {
            assertTrue(runCatching(bad).isFailure)
        }
    }

    @Test fun fastLaneBundlesHarmlessRunsAndAsksBeforeEachRiskyStep() {
        val steps = listOf(look, click("Suchen"), type("Suchen", "Beispielort"), key(DeskKey.TAB),
            click("Bestellen"), look, DeskStep(DeskStepKind.ROLLEN, target = "Liste"), click("Senden"))
        val batches = DeskFastLane.bundle(steps)
        assertEquals(listOf(false, true, false, true), batches.map { it.ask })
        assertEquals(listOf(4, 1, 2, 1), batches.map { it.steps.size })
        assertEquals(steps, batches.flatMap { it.steps })
        assertEquals(2 to steps.size, DeskFastLane.questions(steps))
    }

    @Test fun fastLaneKeepsOrderAndSplitsLongRuns() {
        val steps = List(20) { look }
        val batches = DeskFastLane.bundle(steps, maxBatch = 8)
        assertEquals(listOf(8, 8, 4), batches.map { it.steps.size })
        assertTrue(batches.none { it.ask })
        assertEquals(0 to 20, DeskFastLane.questions(steps))
        assertTrue(DeskFastLane.bundle(emptyList()).isEmpty())
        assertTrue(runCatching { DeskFastLane.bundle(List(65) { look }) }.isFailure)
        assertTrue(runCatching { DeskFastLane.bundle(steps, maxBatch = 0) }.isFailure)
    }
}
