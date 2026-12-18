package at.heinz.deviceai.documents.studio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Counter-examples of the review (Gegenprüfung Dokumente): questions, orders of the neighbouring areas and of the
 * lanes in front of the model (document desk, work tools), and the picture of a thing. None of them is the studio's;
 * its own orders stay its own. The sentences are made up.
 */
class StudioWishesReviewTest {
    private fun parse(sentence: String) = StudioWishes.parse(sentence, "Continuum")

    @Test fun questionsAboutDocumentsAreNoOrders() {
        listOf("Was ist ein Balkendiagramm?", "Kannst du Diagramme zeichnen?",
            "Könntest du mir sagen, was ein Säulendiagramm ist?", "Wie mache ich in Excel ein Kreisdiagramm?",
            "Wie schreibe ich einen guten Bericht?", "Was ist der Unterschied zwischen Tabelle und Diagramm?",
            "Hast du den Bericht schon fertig?", "Wer hat die Präsentation gemacht?", "Warum ist das Diagramm so klein?",
            "Ist das PDF schon gespeichert?", "Was hältst du von dem Bericht?")
            .forEach { assertNull(it, parse(it)) }
    }

    @Test fun ordersOfOtherAreasAndOfTheDeskAndTheWorkToolsKeepTheirRoute() {
        listOf(
            // work tools and document desk
            "Speichere das als Word", "Speichere das als PDF", "Mach mir daraus ein PDF", "Schick das per Mail",
            "Öffne das PDF Testbericht", "Fass Seite 2 zusammen", "Lies mir das Dokument vor",
            "Speicher das Diagramm als PDF", "Schick mir den Bericht per Mail",
            // neighbouring areas
            "Zeichne mir ein Auto", "Zeichne ein Haus Strich für Strich", "Zeig mir ein Hologramm vom Motor",
            "Erstelle ein Bild von einem Hund", "Mach mir ein Logo", "Erstelle eine Erinnerung für morgen um acht",
            "Mach ein Foto", "Mach das Licht im Wohnzimmer an", "Schreib Anna eine Nachricht",
            "Fass mir die Nachrichten zusammen", "Schreib mir ein Programm, das Primzahlen findet",
            "Erstelle eine Funktion, die zwei Zahlen addiert", "Mach mir einen Bericht über die Akte", "Fass die Akte zusammen",
            "Erstelle einen Schriftsatz zur Akte", "Navigiere nach Hause", "Spiel ruhige Musik",
            "Zeig mir die Erde auf dem Globus", "Mach eine Tabelle in Excel auf", "Erstelle eine Präsentation in PowerPoint",
            // printing something that is not the chat's result
            "Druck mir das Foto aus", "Drucke die Mail aus", "Druck die Rechnung von gestern aus",
            // what only the owner or the day knows, and changes the studio cannot make
            "Zeichne eine Kurve der Temperatur der letzten Woche", "Schreib einen Bericht über meinen Tag",
            "Mach einen Bericht über die Sitzung von gestern", "Mach mir eine Präsentation über unsere Firma",
            "Mach den Bericht kürzer", "Schreib den Bericht auf Englisch", "Nein, ich meinte ein Kreisdiagramm")
            .forEach { assertNull(it, parse(it)) }
    }

    @Test fun thePictureOfAThingIsNoChartToAskNumbersFor() {
        listOf("Erstelle eine Grafik von einem Sonnenuntergang", "Erstelle eine Grafik von einer Katze",
            "Mach ein Schaubild von einem Motor", "Zeichne mir ein Diagramm von einem Auto")
            .forEach { assertNull(it, parse(it)) }
        // Values stay a chart – named or still to be asked for.
        val sales = parse("Mach mir eine Grafik von den Umsätzen: Q1 3, Q2 5") as StudioWish.Figures
        assertEquals(2, sales.data!!.entries.size)
        val asked = parse("Mach ein Diagramm über die Bevölkerung von Wien") as StudioWish.Figures
        assertNull(asked.data)
        assertEquals("Bevölkerung von Wien", asked.title)
        assertNotNull(parse("Mach ein Säulendiagramm von einem Jahr: Jänner 3, Februar 5"))
        assertNull((parse("Mach mir eine Grafik") as StudioWish.Figures).data)
    }

    @Test fun thinkingAloudOrAnotherTurnIsNoAnswerToAQuestion() {
        // To „Worüber soll der Bericht sein?“
        listOf("Moment", "Warte kurz", "Hm", "Alles klar", "Danke, passt schon", "Super", "Ach so", "Ja bitte", "Gute Nacht",
            "Interessant").forEach { assertNull(it, StudioWishes.topicAnswer(it, "Continuum")) }
        assertEquals("Vulkane", StudioWishes.topicAnswer("Vulkane", "Continuum"))
        assertEquals("Klimawandel in Österreich", StudioWishes.topicAnswer("Klimawandel in Österreich", "Continuum"))
        // To „Welche Zahlen sollen in das Diagramm?“
        listOf("Stell einen Timer auf 5 Minuten", "Wie viel ist 3 mal 4?", "Ruf Anna um 3 an", "Moment", "Stopp")
            .forEach { assertTrue(it, StudioWishes.otherTurn(it, "Continuum")) }
        listOf("Nimm drei, fünf und vier", "Jänner mehr als 3, Februar 5", "Die Werte sind 3, 5 und 4")
            .forEach { assertFalse(it, StudioWishes.otherTurn(it, "Continuum")) }
    }

    @Test fun theStudiosOwnOrdersStayItsOwn() {
        assertTrue(parse("Kannst du einen Bericht über Vulkane schreiben?") is StudioWish.Written)
        assertTrue(parse("Mach mir ein Handout über Photosynthese") is StudioWish.Written)
        assertTrue(parse("Kannst du mir das als Diagramm zeigen?") is StudioWish.FromLast)
        assertTrue(parse("Druck das aus") is StudioWish.FromLast)
        assertTrue(parse("Mach daraus ein schönes PDF") is StudioWish.FromLast)
        assertTrue(parse("Mach ein Balkendiagramm: Jänner 3, Februar 5, März 4") is StudioWish.Figures)
    }
}
