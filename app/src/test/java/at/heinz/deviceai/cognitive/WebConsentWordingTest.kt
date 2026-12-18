package at.heinz.deviceai.cognitive

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The app's web question in its dialog and in the chat. The questions and explanations are made up. */
class WebConsentWordingTest {
    private val search = WebToolRequest.Search("Wetter in Testdorf")
    private val read = WebToolRequest.Read("https://example.org/testseite")

    @Test fun everyQuestionWithoutAScopeKeepsTodaysWords() {
        assertEquals("Diese Suchfrage wird an öffentliche Suchanbieter übertragen. Externe Webquellen werden unabhängig geprüft. " +
            "Gilt nur für diese Anfrage, ohne Gerätefreigabe oder automatische Folgeaufträge.\n\nWetter in Testdorf",
            WebConsentWording.dialog(search, null, null))
        assertEquals("Diese eine HTTPS-Quelle wird gelesen; sichere öffentliche Weiterleitungen sind begrenzt erlaubt. " +
            "Gilt nur für diese Anfrage, ohne Gerätefreigabe oder automatische Folgeaufträge.\n\nhttps://example.org/testseite",
            WebConsentWording.dialog(read, null, null))
        assertEquals("Für die Testmeldungen wird ein Testdienst gelesen. Gilt nur für diese Anfrage, ohne Gerätefreigabe oder " +
            "automatische Folgeaufträge.\n\nWetter in Testdorf",
            WebConsentWording.dialog(search, "Für die Testmeldungen wird ein Testdienst gelesen. ", null))
        for (call in listOf(search, read)) for (explanation in listOf(null, "Eine erfundene Erklärung. "))
            assertEquals("Soll ich diese Recherche einmal ausführen?\n\n${call.question}\n\n" +
                "Antworte mit „Ja, mach“ oder „Nein“. Die Freigabe gilt nur für diese Anfrage.",
                WebConsentWording.chat(call, explanation, null))
    }

    @Test fun aQuestionWithAScopeSaysHowLongItsYesHoldsInDialogAndChat() {
        val explanation = "Für die Route gehen Standort und Ziel an einen Testdienst. "
        val scope = "Gilt für diese Testfahrt bis zu ihrem Ende."
        val dialog = WebConsentWording.dialog(search, explanation, scope)
        assertEquals(explanation + scope + "\n\nWetter in Testdorf", dialog)
        assertFalse(dialog, dialog.contains("nur für diese Anfrage"))
        // The chat shows the same explanation and the same scope – not only the label.
        val chat = WebConsentWording.chat(search, explanation, scope)
        assertTrue(chat, chat.contains("Wetter in Testdorf") && chat.contains(explanation.trim()) && chat.contains(scope))
        assertTrue(chat, chat.contains("„Ja, mach“") && chat.contains("„Nein“"))
        assertFalse(chat, chat.contains("nur für diese Anfrage"))
        assertFalse(chat, chat.contains("einmal ausführen"))
    }
}
