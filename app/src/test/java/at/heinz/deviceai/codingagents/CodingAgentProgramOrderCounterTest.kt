package at.heinz.deviceai.codingagents

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * Counter-examples of the review for the bare order („Programmiere …“, „Entwickle …“). The order is read before every
 * area lane and before the chat, so a word that is software only sometimes – Test, Programm, Spiel, Seite, Methode,
 * Funktion, Modul, Klasse – must not take a sentence of school, a celebration, a document or a household device.
 * Such a word counts after „programmiere“, or after „entwickle“ only next to a programming language, a platform, an
 * unambiguous software word or a named allowed repository. A device that is programmed (Spülmaschine, Backofen, Auto)
 * keeps its route unless an unambiguous software word is said. Every example is invented.
 */
class CodingAgentProgramOrderCounterTest {
    private val one = listOf("Ullmann27/device-ai")

    private fun parse(sentence: String): CodingAgentCommand? = CodingAgentOrderParser.parse(sentence, "Jarvis", one)

    private fun order(sentence: String): CodingAgentCommand.Order {
        val parsed = parse(sentence)
        assertNotNull("not taken: „$sentence“", parsed)
        return parsed as CodingAgentCommand.Order
    }

    @Test fun schoolCelebrationsAndDocumentsAreNoSoftware() {
        listOf(
            "Entwickle einen Test für die Klasse 2b",
            "Entwickle einen Test für Klasse 2 zum Zehnerübergang",
            "Entwickle Tests für die Führerscheinprüfung",
            "Entwickle eine Klasse von Aufgaben für die Schularbeit",
            "Entwickle einen Algorithmus zum schriftlichen Addieren",
            "Entwickle eine Methode, um Vokabeln schneller zu lernen",
            "Entwickle eine Funktion, die durch die Punkte A und B geht",
            "Entwickle ein Modul für meinen Deutschkurs",
            "Entwickle ein Programm für die Weihnachtsfeier",
            "Entwickle ein Spiel",
            "Entwickle ein Spiel für den Kindergeburtstag",
            "Entwickle Spiele für den Sportunterricht",
            "Entwickle eine Präsentation über Python",
            "Entwickle einen Kurs für Python-Anfänger",
            "Entwickle eine Methode, um weniger Zeit im Web zu verbringen",
            "Entwickle ein Level für mein Fitnesstraining",
            "Entwickle ein Skript für das Theaterstück",
            "Entwickle eine Seite für mein Fotobuch",
            "Entwickle die erste Seite der Präsentation",
            "Entwickle die Fotos als Seite",
            "Entwickle eine Anwendung der Regel auf meinen Fall",
            "Entwickle eine Schnittstelle zwischen Einkauf und Lager",
            "Entwickle eine Oberfläche aus Holz für den Tisch",
            "Entwickle ein Tool für die Werkstatt",
            "Entwickle eine Bibliothek für das Dorf"
        ).forEach { assertNull(it, parse(it)) }
    }

    @Test fun aProgrammedDeviceKeepsItsRoute() {
        listOf(
            "Programmiere das Programm der Spülmaschine neu",
            "Programmiere ein Programm für die Waschmaschine",
            "Programmiere die Timer-Funktion am Backofen",
            "Programmiere die Funktion der Fußbodenheizung neu",
            "Programmiere das Programm am Fernseher",
            "Programmiere die Funktion im Auto neu",
            "Programmiere eine Funktion für den Garagentoröffner"
        ).forEach { assertNull(it, parse(it)) }
    }

    @Test fun aNegationInTheMainClauseIsNoOrder() {
        listOf(
            "Programmiere die App nicht neu",
            "Programmiere die App heute nicht neu, sondern morgen",
            "Entwickle die Webseite noch nicht weiter"
        ).forEach { assertNull(it, parse(it)) }
        // A negation in a clause of its own describes the software.
        assertEquals("Programmiere eine App, die nicht abstürzt", order("Programmiere eine App, die nicht abstürzt").task)
    }

    @Test fun aSpokenQuestionWithoutItsMarkIsNoOrder() {
        listOf(
            "Programmiere ich die App richtig",
            "Entwickle ich die Webseite richtig weiter",
            "Programmiere ich gerade eine App"
        ).forEach { assertNull(it, parse(it)) }
        assertEquals("Programmiere du mir die App", order("Programmiere du mir die App").task)
    }

    @Test fun realSoftwareOrdersStayTaken() {
        listOf(
            "Programmiere ein Spiel für den Kindergeburtstag",
            "Programmiere ein Spiel, in dem ein Auto über die Brücke fährt",
            "Programmiere einen Test für die Klasse Rechner",
            "Programmiere die Klasse neu",
            "Programmiere eine App für die Heizung",
            "Programmiere die Timer-Funktion für die App",
            "Entwickle eine App für die Klasse 2b",
            "Entwickle eine Webseite für den Kindergarten",
            "Entwickle ein Spiel für Android",
            "Entwickle ein Spiel für den Browser",
            "Entwickle ein Computerspiel",
            "Entwickle einen Test in Kotlin",
            "Entwickle in device-ai eine neue Klasse für die Einstellungen"
        ).forEach { assertEquals(it, CodingAgentTaskKind.CODE, order(it).kind) }
        assertEquals(CodingAgentRepoChoice.Named("Ullmann27/device-ai"),
            order("Entwickle in device-ai eine neue Klasse für die Einstellungen").repository)
    }
}
