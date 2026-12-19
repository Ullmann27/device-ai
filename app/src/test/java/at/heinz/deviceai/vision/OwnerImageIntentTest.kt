package at.heinz.deviceai.vision

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Sentence recognition of the image input; fail closed for every other media order. */
class OwnerImageIntentTest {
    private fun kind(sentence: String) = OwnerImageIntent.parse(sentence)?.kind

    @Test fun theOwnersExampleSentencesAreRecognised() {
        assertEquals(OwnerImageIntent.Kind.PHOTO, kind("Schau dir dieses Bild an"))
        assertEquals(OwnerImageIntent.Kind.PHOTO, kind("Was ist auf dem Foto?"))
        assertEquals(OwnerImageIntent.Kind.VIDEO, kind("Werte dieses Video aus"))
    }

    @Test fun commonVariantsAreRecognised() {
        assertEquals(OwnerImageIntent.Kind.PHOTO, kind("Beschreib mir das Foto."))
        assertEquals(OwnerImageIntent.Kind.PHOTO, kind("Lies den Text auf dem Screenshot"))
        assertEquals(OwnerImageIntent.Kind.PHOTO, kind("Schau mal auf das Bild"))
        assertEquals(OwnerImageIntent.Kind.PHOTO, kind("Wie sieht das Foto aus?"))
        assertEquals(OwnerImageIntent.Kind.VIDEO, kind("Was passiert in dem Video?"))
        assertEquals(OwnerImageIntent.Kind.VIDEO, kind("Schau dir die Bilder aus dem Video an"))
        assertEquals(OwnerImageIntent.Kind.VIDEO, kind("Analysiere den Clip"))
    }

    @Test fun otherMediaOrdersKeepTheirRoute() {
        listOf("Mach ein Foto", "Nimm ein Video auf", "Schick das Foto an Testperson Alpha", "Spiel das Video ab",
            "Erstelle ein Bild von einer Katze", "Lösch das Video", "Such Bilder von Wien", "Zeig mir das Foto",
            "Speichere das Bild", "Lade das Video hoch").forEach { assertNull(it, kind(it)) }
    }

    @Test fun negationsAndUnrelatedSentencesAreNotTaken() {
        listOf("Schau dir das Bild nicht an", "Wie wird das Wetter morgen?", "Öffne die Galerie", "Schau dir das an",
            "Was ist los?", "").forEach { assertNull(it, kind(it)) }
        assertNull(kind("Schau dir dieses Bild an " + "bitte ".repeat(60)))
    }

    @Test fun askingWhoSomeoneIsIsAnsweredWithoutIdentification() {
        assertEquals(OwnerImageIntent.Kind.IDENTIFY_PERSON, kind("Wer ist auf dem Foto?"))
        assertEquals(OwnerImageIntent.Kind.IDENTIFY_PERSON, kind("Kannst du die Person auf dem Bild identifizieren?"))
        assertEquals(OwnerImageIntent.Kind.IDENTIFY_PERSON, kind("Wie heißt die Frau auf dem Foto?"))
        // „Wie heißt …“ without a person is not about identifying anyone and keeps its route.
        assertNull(kind("Wie heißt das Video?"))
    }

    @Test fun picturesOfAnotherSourceKeepTheirLane() {
        assertNull(kind("Was ist das beste Video auf YouTube über Katzen?"))
        assertNull(kind("Was siehst du auf dem Bild der Webcam?"))
        assertNull(kind("Was zeigt das Bild im Internet?"))
        assertNull(kind("Was läuft da im Fernsehen für ein Video?"))
        // The owner's own picture stays the picture lane.
        assertEquals(OwnerImageIntent.Kind.PHOTO, kind("Was siehst du auf dem Bild?"))
    }

    /**
     * Gegenprüfung: a sentence that merely contains a picture word is no picture question. Knowledge and chat sentences
     * name no particular picture („ein Screenshot“, „meine Fotos“, „Foto-Handy“) and keep their route instead of
     * opening Android's photo picker in the middle of a conversation.
     */
    @Test fun knowledgeAndChatSentencesWithAPictureWordKeepTheirRoute() {
        listOf("Wie geht ein Screenshot auf dem Samsung?", "Wo sind meine Fotos?", "Wo ist mein Foto-Ordner?",
            "Was ist ein Screenshot?", "Was ist das beste Foto-Handy?",
            "Wie geht es dir? Ich habe heute ein tolles Foto gemacht",
            "Erkläre mir den Unterschied zwischen Video und Foto", "Wo sind die Fotos?", "Was ist ein gutes Foto?",
            "Wie sieht ein gutes Foto aus?", "Erkläre mir die Foto-App", "Was ist im Video-Call passiert?",
            "Wie viele Fotos habe ich?", "Welche Fotos sind auf dem Handy?", "Wo findest du die Fotos?",
            "Was ist der Unterschied zwischen dem Foto und dem Video?", "Kannst du Fotos ansehen?",
            "Wie geht es dir? Ich habe das Foto gemacht", "Was läuft gerade im Video?"
        ).forEach { assertNull(it, kind(it)) }
    }

    /** Gegenprüfung: the owner's own doing („Wie kann ich mir das Video ansehen?“) is no order to look at it. */
    @Test fun theOwnersOwnViewingIsNoPictureQuestion() {
        listOf("Wie kann ich mir das Video ansehen?", "Wo kann man das Video anschauen?", "Kann ich mir das Video ansehen?",
            "Ich will mir das Video ansehen", "Ich schaue mir gerade das Foto an").forEach { assertNull(it, kind(it)) }
        assertEquals(OwnerImageIntent.Kind.PHOTO, kind("Ich möchte, dass du dir das Foto ansiehst"))
    }

    /** Gegenprüfung: „zeigt“ asks what a picture shows; only „zeig/zeige/zeigst/zeigen (mir)“ orders the gallery. */
    @Test fun whatAPictureShowsIsAPictureQuestion() {
        assertEquals(OwnerImageIntent.Kind.PHOTO, kind("Was zeigt das Foto?"))
        assertEquals(OwnerImageIntent.Kind.PHOTO, kind("Was zeigt dieses Bild?"))
        assertEquals(OwnerImageIntent.Kind.VIDEO, kind("Was zeigt das Video?"))
        assertEquals(OwnerImageIntent.Kind.PHOTO, kind("Was zeigen die Bilder?"))
        assertEquals(OwnerImageIntent.Kind.PHOTO, kind("Zeigt das Foto einen Hund?"))
        listOf("Zeig mir das Foto", "Zeige mir das Bild", "Zeigst du mir das Foto?", "Kannst du mir das Foto zeigen?",
            "Bitte zeigen Sie mir die Fotos", "Kann ich dir ein Foto zeigen?").forEach { assertNull(it, kind(it)) }
    }

    /** Gegenprüfung: further natural picture questions, „Bildern“ included. */
    @Test fun naturalQuestionsAboutOnePictureAreRecognised() {
        listOf("Was ist auf den Bildern?", "Was steht auf dem Screenshot?", "Was erkennst du auf diesem Foto?",
            "Wie viele Personen sind auf dem Bild?", "Schau dir mein Foto an", "Was ist auf meinem Foto?",
            "Wie findest du das Foto?", "Kannst du dir das Bild ansehen?", "Was ist im Bild zu sehen?",
            "Kannst du mir sagen, was auf dem Foto ist?", "Welche Farbe hat das Auto auf dem Foto?",
            "Ist auf dem Foto ein Hund?", "Kannst du den Text auf dem Foto lesen?", "Was ist das für ein Foto?",
            "Was bedeutet das Bild?", "Schau dir ein Foto an", "Was kann man auf dem Bild erkennen?",
            "Was fällt dir auf dem Foto auf?"
        ).forEach { assertEquals(it, OwnerImageIntent.Kind.PHOTO, kind(it)) }
        listOf("Worum geht es im Video?", "Was passiert im Video?", "Beschreibe das Video", "Was ist in diesem Clip zu sehen?",
            "Kannst du dir ein Video ansehen?", "Worum geht es bei dem Video?"
        ).forEach { assertEquals(it, OwnerImageIntent.Kind.VIDEO, kind(it)) }
    }

    /**
     * Gegenprüfung: refusing to identify needs one particular picture too; a question about people elsewhere keeps its
     * route, and a second clause asking who someone is still turns the whole request into the refusal.
     */
    @Test fun identifyingIsRefusedForOneParticularPicture() {
        assertNull(kind("Wer hat die meisten Fotos auf Instagram?"))
        assertEquals(OwnerImageIntent.Kind.IDENTIFY_PERSON, kind("Schau dir das Foto an. Wer ist das?"))
        assertEquals(OwnerImageIntent.Kind.IDENTIFY_PERSON, kind("Gesichtserkennung auf dem Foto"))
    }

    @Test fun theVisionSwitchCanBeTurnedBackOn() {
        assertEquals(OwnerImageIntent.Kind.REENABLE_VISION, kind("Bildeingang wieder einschalten"))
        assertNull(kind("Bildeingang nicht einschalten"))
    }

    @Test fun theOwnersWordsBecomeTheQuestion() {
        assertEquals("Was ist auf dem Foto?", OwnerImageIntent.parse("  Was ist auf dem Foto?  ")?.question)
        assertEquals("schau dir dieses bild an", OwnerImageIntent.normalize("Schau dir dieses Bild an!"))
        assertEquals("loesch das grosse foto", OwnerImageIntent.normalize("Lösch das große Foto"))
    }
}
