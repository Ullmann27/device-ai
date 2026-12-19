package at.heinz.deviceai.phone

import at.heinz.deviceai.cognitive.NodeActionKind
import at.heinz.deviceai.cognitive.NodeSelector
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Package names and captions are invented; no real app's screen is described here. */
class PhoneAppScriptTest {
    private val app = "com.example.remote"

    private fun press(label: String) = PhoneAppStep(PhoneAppStepKind.PRESS, PhoneAppTarget.label(label))
    private fun pressId(id: String) = PhoneAppStep(PhoneAppStepKind.PRESS, PhoneAppTarget.viewId(id))
    private fun type(label: String, text: String?) = PhoneAppStep(PhoneAppStepKind.ENTER_TEXT, PhoneAppTarget.label(label), text)

    private fun ready(steps: List<PhoneAppStep>, packageName: String = app, title: String = "Netflix: Film suchen"): PhoneAppScript =
        when (val result = PhoneAppScripts.checked(packageName, title, steps)) {
            is PhoneAppScriptResult.Ready -> result.script
            is PhoneAppScriptResult.Refused -> error("refused: " + result.reasons)
        }

    private fun refused(steps: List<PhoneAppStep>, packageName: String = app, title: String = "Netflix: Film suchen"): List<String> =
        when (val result = PhoneAppScripts.checked(packageName, title, steps)) {
            is PhoneAppScriptResult.Ready -> error("accepted")
            is PhoneAppScriptResult.Refused -> result.reasons.also { assertTrue(it.isNotEmpty()) }
        }

    @Test fun aPlainSequenceIsAcceptedWholeAndMapsOntoTheExistingExecutor() {
        val script = ready(listOf(press("Suche"), type("Suchfeld", "Green Mile"),
            PhoneAppStep(PhoneAppStepKind.SCROLL_FORWARD, PhoneAppTarget.viewId("$app:id/result_list")),
            PhoneAppStep(PhoneAppStepKind.SCROLL_BACKWARD, PhoneAppTarget.viewId("android:id/list")),
            pressId("$app:id/btn_ok")))
        assertFalse(script.sends)
        assertNull(script.draft)
        assertEquals(PhoneConfirmation.EACH_TIME, script.confirmation)
        assertEquals(5, script.steps.size)
        assertEquals("„Netflix: Film suchen“ in der App com.example.remote – 1. „Suche“ antippen; " +
            "2. in „Suchfeld“ den Text „Green Mile“ eingeben; 3. in dem Bedienelement mit der Kennung result_list weiterblättern; " +
            "4. in dem Bedienelement mit der Kennung list zurückblättern; 5. das Bedienelement mit der Kennung btn_ok antippen.",
            script.summary)

        val requests = script.steps.indices.map { script.request(it, "task-1", epoch = 7, revision = 3) }
        assertEquals(listOf(NodeActionKind.CLICK, NodeActionKind.SET_TEXT, NodeActionKind.SCROLL_FORWARD,
            NodeActionKind.SCROLL_BACKWARD, NodeActionKind.CLICK), requests.map { it.kind })
        assertEquals(listOf("script-1", "script-2", "script-3", "script-4", "script-5"), requests.map { it.stepId })
        assertEquals(NodeSelector(label = "Suche"), requests[0].selector)
        assertEquals(NodeSelector(viewId = "$app:id/result_list"), requests[2].selector)
        assertEquals(listOf(null, "Green Mile", null, null, null), requests.map { it.text })
        for (request in requests) {
            assertEquals(app, request.packageName)
            assertEquals("task-1", request.taskId)
            assertEquals(7L, request.epoch)
            assertEquals(3L, request.revision)
        }
    }

    @Test fun aSendingLastStepNeedsTheStrongConfirmationBoundToTheTypedText() {
        val script = ready(listOf(press("Neue Nachricht"), type("Nachricht", "Entwurf 1"), type("Nachricht", "Komme später"), press("Senden")))
        assertTrue(script.sends)
        assertEquals("Komme später", script.draft)
        assertEquals(PhoneConfirmation.STRONG, script.confirmation)
        assertTrue(script.summary.contains("den Text „Komme später“ eingeben"))
        val last = script.request(3, "task-9", 1, 1)
        assertEquals(NodeActionKind.SEND, last.kind)
        assertEquals("Komme später", last.text)
        assertEquals(NodeActionKind.SET_TEXT, script.request(2, "task-9", 1, 1).kind)
        assertEquals(NodeActionKind.CLICK, script.request(0, "task-9", 1, 1).kind)
        // Recognised by the existing guard through the view id as well.
        assertTrue(ready(listOf(type("Text", "Hallo"), pressId("$app:id/btn_send"))).sends)
        for (caption in listOf("Senden", "Absenden", "Posten", "Veröffentlichen", "Teilen", "Antworten", "Anrufen", "Send", "Share"))
            assertTrue(caption, ready(listOf(type("Text", "Hallo"), press(caption))).sends)
    }

    @Test fun aSendingStepAnywhereElseIsRefused() {
        assertTrue(refused(listOf(type("Text", "Hallo"), press("Senden"), press("OK"))).single().contains("nur als letzter Schritt"))
        assertTrue(refused(listOf(press("Senden"), type("Text", "Hallo"), press("Senden"))).single().startsWith("Schritt 1:"))
        // Nothing typed: the strong confirmation would have no text to be bound to.
        assertTrue(refused(listOf(press("Kontakt"), press("Anrufen"))).single().contains("fehlt ein eingegebener Text"))
        assertTrue(refused(listOf(press("Teilen"))).single().startsWith("Schritt 1:"))
        // A send-like control is pressed, never written into or scrolled.
        assertTrue(refused(listOf(type("Senden", "Hallo"))).any { it.contains("nur angetippt") })
        assertTrue(refused(listOf(type("Text", "Hallo"),
            PhoneAppStep(PhoneAppStepKind.SCROLL_FORWARD, PhoneAppTarget.viewId("$app:id/share_list")))).any { it.contains("nur angetippt") })
    }

    @Test fun thisAppAndTheSystemSurfacesAreNeverOperated() {
        for (target in listOf("at.heinz.deviceai", "at.heinz.deviceai.continuumlocal", "com.android.settings",
            "com.android.systemui", "com.android.vending", "com.android.permissioncontroller",
            "com.google.android.permissioncontroller", "com.android.packageinstaller", "com.google.android.packageinstaller"))
            assertTrue(target, refused(listOf(press("OK")), packageName = target).single().contains("keine Schrittfolge"))
        // A different app that merely starts with the same letters is not this app.
        ready(listOf(press("OK")), packageName = "at.heinz.deviceaix")
    }

    @Test fun onlyARealPackageNameIsAccepted() {
        for (name in listOf("", "remote", "com..remote", ".com.remote", "com.remote.", "1com.remote", "com.re mote",
            "com.remote\n", "com.remote/x", "com.remote;rm", "com.rémote", "a." + "b".repeat(200), "com.example.remote\u202e"))
            assertTrue(name, refused(listOf(press("OK")), packageName = name).contains("Der Paketname der App ist ungültig."))
        ready(listOf(press("OK")), packageName = "a." + "b".repeat(198))
    }

    @Test fun theTitleIsShownAsGivenOrTheScriptIsRefused() {
        assertEquals("Fernseher lauter", ready(listOf(press("OK")), title = "  Fernseher lauter ").title)
        ready(listOf(press("OK")), title = "t".repeat(PhoneAppScripts.MAX_TITLE))
        for (title in listOf("", "   ", "t".repeat(PhoneAppScripts.MAX_TITLE + 1), "Lauter\nund senden", "Lauter\u202e", "Lauter [1]",
            "Lauter\u0000", "Lauter  doppelt", "x".repeat(1_000_000)))
            assertTrue(title.take(20), refused(listOf(press("OK")), title = title).any { it.startsWith("Der Titel") })
    }

    @Test fun theNumberOfStepsIsBounded() {
        assertTrue(refused(emptyList()).contains("Die Schrittfolge ist leer."))
        assertEquals(PhoneAppScripts.MAX_STEPS, ready(List(PhoneAppScripts.MAX_STEPS) { press("Weiter") }).steps.size)
        assertTrue(refused(List(PhoneAppScripts.MAX_STEPS + 1) { press("Weiter") }).single().contains("höchstens 12"))
        // An oversized list is refused without every step being examined.
        val reasons = refused(List(100_000) { type("Passwort", "\u0000") })
        assertTrue(reasons.size <= 1 + PhoneAppScripts.MAX_STEPS * 3)
        assertTrue(reasons.first().contains("100000 Schritte"))
    }

    @Test fun aLaterChangeOfTheCallersListDoesNotChangeTheCheckedScript() {
        val steps = mutableListOf(press("Suche"))
        val script = ready(steps)
        steps += press("Senden")
        assertEquals(1, script.steps.size)
        assertFalse(script.sends)
    }

    @Test fun aTargetIsExactlyACaptionOrAViewIdOfThatApp() {
        ready(listOf(press("x".repeat(PhoneAppScripts.MAX_TARGET))))
        for (label in listOf("", " OK", "OK ", "x".repeat(PhoneAppScripts.MAX_TARGET + 1), "O\nK", "OK\u0000", "OK\u202e", "\u200bOK"))
            assertTrue(label.take(20), refused(listOf(press(label))).single().contains("Beschriftung"))
        ready(listOf(pressId("$app:id/ok"), pressId("android:id/button1")))
        for (id in listOf("", "ok", "$app/ok", "$app:id/", "$app:id/o k", "$app:id/ok\n", ":id/ok", "$app:layout/ok",
            "$app:id/" + "x".repeat(200), "$app:id/ok;drop"))
            assertTrue(id.take(30), refused(listOf(pressId(id))).single().contains("paket:id/name"))
        for (foreign in listOf("com.other.app:id/ok", "com.example.remote.evil:id/ok", "com.example:id/ok"))
            assertTrue(foreign, refused(listOf(pressId(foreign))).single().contains("anderen App"))
    }

    @Test fun typedTextIsBoundedVisibleAndOnlyOnTypingSteps() {
        ready(listOf(type("Suchfeld", "x".repeat(PhoneAppScripts.MAX_TEXT))))
        ready(listOf(type("Suchfeld", "Grüße 😀 – „Zitat“")))
        assertTrue(refused(listOf(type("Suchfeld", null))).single().contains("fehlt"))
        assertTrue(refused(listOf(type("Suchfeld", ""))).single().contains("fehlt"))
        assertTrue(refused(listOf(type("Suchfeld", "x".repeat(PhoneAppScripts.MAX_TEXT + 1)))).single().contains("höchstens 500"))
        assertTrue(refused(listOf(type("Suchfeld", "x".repeat(1_000_000)))).single().contains("höchstens 500"))
        for (text in listOf("a\nb", "a\tb", "a\u0000b", "a\u202eb", "a\u200bb", "a\u2028b", "a\ud83d"))
            assertTrue(refused(listOf(type("Suchfeld", text))).single().contains("unsichtbare Zeichen"))
        assertTrue(refused(listOf(PhoneAppStep(PhoneAppStepKind.PRESS, PhoneAppTarget.label("OK"), "Text"))).single().contains("Nur ein Eingabe-Schritt"))
        assertTrue(refused(listOf(PhoneAppStep(PhoneAppStepKind.SCROLL_FORWARD, PhoneAppTarget.label("Liste"), ""))).single()
            .contains("Nur ein Eingabe-Schritt"))
    }

    @Test fun nothingIsTypedIntoSecretFields() {
        for (field in listOf("Passwort", "Password", "Kennwort eingeben", "PIN", "Ihre PIN", "TAN eingeben", "PUK", "CVV", "OTP", "Passcode"))
            assertTrue(field, refused(listOf(type(field, "1234"))).single().contains("Passwort-, PIN- oder Code-Felder"))
        for (id in listOf("password_input", "login_pin", "otp_code", "user_passwort", "tan"))
            assertTrue(id, refused(listOf(PhoneAppStep(PhoneAppStepKind.ENTER_TEXT, PhoneAppTarget.viewId("$app:id/$id"), "1234")))
                .single().contains("Passwort-, PIN- oder Code-Felder"))
        // Words that merely contain the letters are ordinary fields; pressing a control named PIN types nothing.
        ready(listOf(type("Pinnwand", "Hallo"), type("Tante Anna", "Hallo"), type("Spinat", "Hallo"), press("PIN ändern")))
    }

    @Test fun everyProblemIsReportedAndNothingIsRepaired() {
        val reasons = refused(listOf(type("Suchfeld", null), press(" OK"), pressId("com.other:id/x")),
            packageName = "com.android.settings", title = "")
        assertEquals(5, reasons.size)
        assertTrue(reasons[0].contains("keine Schrittfolge"))
        assertTrue(reasons[1].startsWith("Der Titel"))
        assertTrue(reasons[2].startsWith("Schritt 1:"))
        assertTrue(reasons[3].startsWith("Schritt 2:"))
        assertTrue(reasons[4].startsWith("Schritt 3:"))
    }

    @Test fun nothingPrivateShowsInDebugText() {
        val script = ready(listOf(type("Nachricht", "Geheimer Inhalt"), press("Senden")))
        for (text in listOf(script.toString(), script.steps[0].toString(), script.steps[0].target.toString(),
            PhoneAppScriptResult.Ready(script).toString())) {
            assertFalse(text, text.contains("Geheimer"))
            assertFalse(text, text.contains("Nachricht"))
        }
    }
}
