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
