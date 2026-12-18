package at.heinz.deviceai.voice.dialog

import org.junit.Assert.assertEquals
import org.junit.Test

/** The reach of a spoken request is read from the existing recognisers of the outward lanes; it starts nothing. */
class SpokenEffectTest {
    @Test fun callsMessagesAndTheTelevisionReachOutward() {
        for (text in listOf("Ruf Anna an", "Ruf die Rettung an", "Schreib Anna auf WhatsApp: ich komme später",
            "Schalte den Fernseher ein"))
            assertEquals(text, AskBack.Effect.OUTWARD, SpokenEffect.of(text, "Jarvis"))
    }

    @Test fun talkAndReadingStayInsideTheConversation() {
        for (text in listOf("Wie spät ist es?", "Erklär mir, wie Ebbe und Flut entstehen.", "Erzähl mir einen Witz",
            "Soll ich Anna anrufen?", "Anna hat mich angerufen", "weiter", "", "   "))
            assertEquals(text, AskBack.Effect.NONE, SpokenEffect.of(text, "Jarvis"))
    }
}
