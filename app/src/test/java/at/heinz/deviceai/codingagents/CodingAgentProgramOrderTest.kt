package at.heinz.deviceai.codingagents

import at.heinz.deviceai.ContinuumWorkerChatRouter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * The bare order of the coding workshop („Programmiere mir …“, „Entwickle …“) on the existing route of the cloud coding
 * agents: taken only when its object is software or a programming language is named. Never a sentence of a
 * neighbouring area, a question, a negation, something that is programmed but is no software (alarm clock, heating,
 * TV) or the M8 worker's own sentence („Jarvis, programmiere …“). Every example is invented.
 */
class CodingAgentProgramOrderTest {
    private val one = listOf("Ullmann27/device-ai")
    private val two = listOf("Ullmann27/device-ai", "Ullmann27/continuum-web")

    private fun parse(sentence: String, allowed: List<String> = one): CodingAgentCommand? =
        CodingAgentOrderParser.parse(sentence, "Jarvis", allowed)

    private fun order(sentence: String, allowed: List<String> = one): CodingAgentCommand.Order {
        val parsed = parse(sentence, allowed)
        assertNotNull("not taken: „$sentence“", parsed)
        return parsed as CodingAgentCommand.Order
    }

    @Test fun theOwnersWholeSentenceIsTheOrder() {
        val app = order("Programmiere mir eine kleine App für Einkaufslisten.")
        assertEquals("Programmiere mir eine kleine App für Einkaufslisten", app.task)
        assertEquals(CodingAgentTaskKind.CODE, app.kind)
        assertEquals(CodingAgentRepoChoice.OnlyAllowed("Ullmann27/device-ai"), app.repository)
        assertEquals("CODE:ONLY:Ullmann27/device-ai", CodingAgentOrderParser.code(app))

        // Review: the bare „Entwickle ein Spiel“ may be a board game and keeps the chat (CodingAgentProgramOrderCounterTest).
        assertEquals("Entwickle ein Computerspiel", order("Entwickle ein Computerspiel").task)
        assertEquals("Programmiere das in Kotlin", order("Programmiere das in Kotlin").task)
        assertEquals("bitte programmiere mal eine Webseite für den Sportverein",
            order("bitte programmiere mal eine Webseite für den Sportverein!").task)
        // The address of the app's assistant is not part of the order.
        assertEquals("programmiere uns einen Taschenrechner", order("Continuum, programmiere uns einen Taschenrechner").task)
    }

    @Test fun theObjectMustBeSoftwareOrALanguageMustBeNamed() {
        listOf(
            "Programmiere mir eine App, die SMS verschickt",
            "Programmiere ein Skript, das meine Fotos nach Datum sortiert",
            "Entwickle eine Einkaufslisten-App",
            "Entwickel mir ein Plugin für den Editor",
            "Programmiere einen Parser für CSV-Dateien",
            "Programmiere Unittests für den Rechner",
            "Entwickle ein Spiel mit Godot",
            "Programmiere ein kleines Tool zum Umbenennen von Dateien",
            "Programmiere einen Server in Node.js",
            "Programmiere das Ganze in Python",
            "Programmiere die Funktion zum Speichern neu",
            "Entwickle eine Benutzeroberfläche für die Rezeptsammlung",
            "Programmiere die Startseite neu"
        ).forEach { assertEquals(it, CodingAgentTaskKind.CODE, order(it).kind) }
    }

    @Test fun whatIsProgrammedButIsNoSoftwareKeepsItsRoute() {
        listOf(
            "Programmiere den Wecker auf sieben Uhr",
            "Programmiere die Heizung auf 21 Grad",
            "Programmiere die Waschmaschine auf 40 Grad",
            "Programmiere den Fernseher",
            "Programmiere die Fernbedienung neu",
            "Programmiere einen Timer für das Spiel",
            "Programmiere das Navi auf die Shell-Tankstelle",
            "Programmiere den Code der Alarmanlage",
            "Programmiere eine Playlist für die Party",
            "Programmiere die Route nach Wien",
            "Programmiere eine Erinnerung für morgen",
            "Programmiere eine Lichtszene fürs Wohnzimmer",
            "Programmiere den Sender neu",
            "Entwickle die Fotos vom Urlaub",
            "Entwickle den Film",
            "Entwickle einen Plan für morgen",
            "Entwickle eine Strategie gegen den Stau",
            "Entwickle eine Idee für eine App",
            // Compounds count only when the whole word names software: a programme of a machine or a channel is none.
            "Programmiere das Waschprogramm für Wolle",
            "Programmiere das Fernsehprogramm für heute Abend"
        ).forEach { assertNull(it, parse(it)) }
    }

    @Test fun questionsNegationsAndTheM8WorkersSentenceAreNoOrders() {
        listOf(
            "Programmiere ich gerade eine App?",
            "Kannst du mir eine App programmieren?",
            "Wie programmiere ich eine App?",
            "Programmiere keine App",
            "Programmiere die App nicht",
            "Entwickle niemals ein Spiel",
            "Programmieren macht mir Spaß",
            "Programmierer gesucht",
            "Programmiere"
        ).forEach { assertNull(it, parse(it)) }
        // „Jarvis, programmiere …“ is the M8 worker's draft sentence; it keeps that route.
        listOf("Jarvis, programmiere einen Taschenrechner", "Jarvis programmiere mir eine App",
            "Jarvis, entwickle ein Spiel").forEach { sentence ->
            assertNotNull(sentence, ContinuumWorkerChatRouter.parse(sentence))
            assertNull(sentence, parse(sentence))
        }
    }

    @Test fun aRepositoryCountsOnlyWhenItIsNamedAsThePlace() {
        assertEquals(CodingAgentRepoChoice.Named("Ullmann27/continuum-web"),
            order("Programmiere in continuum-web eine neue Seite für Kontakte", two).repository)
        assertEquals(CodingAgentRepoChoice.Named("Ullmann27/device-ai"),
            order("Programmiere eine App für device-ai", two).repository)
        // None named: with two allowed the owner is asked, never guessed.
        assertEquals(CodingAgentRepoChoice.Ask(two), order("Programmiere mir eine kleine App", two).repository)
        assertEquals(CodingAgentRepoChoice.NoneAllowed, order("Programmiere mir eine kleine App", emptyList()).repository)
    }

    @Test fun sentencesOfTheNeighbouringAreasAreNotTaken() {
        listOf(
            // phone, messages
            "Ruf Anna an", "Wer hat angerufen?", "Schreib Anna auf WhatsApp, dass ich später komme",
            "Schreib eine SMS an Peter", "Fass mir die Nachrichten zusammen", "Lies mir die Nachricht vor",
            // home and TV
            "Schalte den Fernseher ein", "Mach das Licht im Wohnzimmer an", "Starte Netflix auf dem Fernseher",
            // car and navigation
            "Wie viel Sprit habe ich noch?", "Welche Fehlercodes hat das Auto?", "Navigiere nach Wien",
            "Navigiere zur nächsten Tankstelle",
            // music and YouTube
            "Spiel Musik von Queen", "Such auf YouTube nach Katzen", "Spiel ein Spiel mit mir",
            // case files and documents
            "Zeig mir die Akte", "Wo ist die Akte?", "Schreib mir einen Bericht als PDF", "Erstelle ein PDF über meinen Tag",
            // avatar figure and world view
            "Zeig dich ganz", "Zeig mir nur den Kopf", "Wo ist der nächste Supermarkt?", "Wo ist mein Auto?",
            // weather, calendar, small talk
            "Wie wird das Wetter morgen?", "Welche Termine habe ich heute?", "Trag morgen um neun einen Termin ein",
            "Erzähl mir einen Witz", "Danke", "Stopp"
        ).forEach { assertNull(it, parse(it, two)) }
    }
}
