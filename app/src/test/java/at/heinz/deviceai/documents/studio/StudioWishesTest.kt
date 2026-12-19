package at.heinz.deviceai.documents.studio

import at.heinz.deviceai.avatar.stagecraft.FigureWishes
import at.heinz.deviceai.briefing.ContinuumBriefingCommands
import at.heinz.deviceai.chief.ChiefBotAddressRouter
import at.heinz.deviceai.codingagents.CodingAgentOrderParser
import at.heinz.deviceai.cognitive.OwnerChatIntentRouter
import at.heinz.deviceai.cognitive.OwnerChatLocalIntent
import at.heinz.deviceai.cognitive.OwnerCorrectionIntent
import at.heinz.deviceai.cognitive.OwnerDeskCorrection
import at.heinz.deviceai.cognitive.OwnerDocumentIntent
import at.heinz.deviceai.cognitive.OwnerExportCommand
import at.heinz.deviceai.cognitive.OwnerGreeting
import at.heinz.deviceai.cognitive.OwnerGreetingSwitchCommand
import at.heinz.deviceai.cognitive.OwnerInitiativeCommand
import at.heinz.deviceai.cognitive.OwnerLibraryCommand
import at.heinz.deviceai.cognitive.OwnerMissionPlanner
import at.heinz.deviceai.cognitive.OwnerNameCommand
import at.heinz.deviceai.cognitive.OwnerNewsCommand
import at.heinz.deviceai.cognitive.OwnerPageJobCommand
import at.heinz.deviceai.cognitive.OwnerPageSummaryCommand
import at.heinz.deviceai.cognitive.OwnerShareCommand
import at.heinz.deviceai.cognitive.OwnerSharedWorkCommand
import at.heinz.deviceai.cognitive.OwnerToneCommand
import at.heinz.deviceai.devicetools.DeviceToolCommand
import at.heinz.deviceai.media.hub.MediaWishes
import at.heinz.deviceai.phone.PhoneWishes
import at.heinz.deviceai.routines.OwnerRoutineCommands
import at.heinz.deviceai.sending.OwnerSendIntentParser
import at.heinz.deviceai.smarthome.HomeCommandParser
import at.heinz.deviceai.systemintelligence.SystemIntelligenceCommands
import at.heinz.deviceai.voice.VoiceCommands
import at.heinz.deviceai.worldview.WorldQuestions
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/** The document studio's recogniser: what it takes, exactly as said, and the sentences of every neighbour it leaves alone. */
class StudioWishesTest {
    private val name = "Continuum"
    private fun parse(text: String) = StudioWishes.parse(text, name)
    private fun figures(text: String) = parse(text) as? StudioWish.Figures ?: error("no chart order: $text → ${parse(text)}")
    private fun fromLast(text: String) = parse(text) as? StudioWish.FromLast ?: error("no order on the last result: $text → ${parse(text)}")
    private fun written(text: String) = parse(text) as? StudioWish.Written ?: error("no written document: $text → ${parse(text)}")
    private fun entries(wish: StudioWish.Figures) = wish.data!!.entries.map { it.label to it.value }

    // ── The owner's numbers ────────────────────────────────────────────────────────────────────────────────────

    @Test fun theBarChartOfTheTaskGivesExactlyTheNamedNumbers() {
        val wish = figures("Mach ein Balkendiagramm: Jaenner 3, Februar 5, Maerz 4")
        assertEquals(StudioChartAsk.BAR, wish.chart)
        assertFalse(wish.table)
        assertEquals(listOf("Jaenner" to 3.0, "Februar" to 5.0, "Maerz" to 4.0), entries(wish))
        assertNull(wish.data!!.unit)
        assertNull(wish.title)
        assertEquals(StudioTemplate.REPORT, wish.template)
        assertFalse(wish.show || wish.print || wish.unreadable)
        assertEquals(listOf("Jänner" to 3.0, "Februar" to 5.0, "März" to 4.0),
            entries(figures("Mach ein Balkendiagramm: Jänner 3, Februar 5, März 4")))
    }

    @Test fun spokenListsWithoutPunctuationOrWithWordsAreRead() {
        assertEquals(listOf("Jänner" to 3.0, "Februar" to 5.0, "März" to 4.0),
            entries(figures("Mach ein Balkendiagramm Jänner 3 Februar 5 März 4")))
        assertEquals(listOf("Jänner" to 3.0, "Februar" to 5.0, "März" to 4.0),
            entries(figures("mach ein balkendiagramm jänner drei februar fünf und märz vier")))
        val line = figures("Zeichne mir eine Kurve: drei, fünf, vier, sechs")
        assertEquals(StudioChartAsk.LINE, line.chart)
        assertEquals(listOf("" to 3.0, "" to 5.0, "" to 4.0, "" to 6.0), entries(line))
        assertEquals(listOf("Jänner" to 3.5, "Februar" to -2.0),
            entries(figures("Mach ein Diagramm: Jänner drei komma fünf, Februar minus 2")))
    }

    @Test fun titleUnitAndTemplateAreTakenAsSaid() {
        val sales = figures("Mach mir ein Säulendiagramm über den Umsatz: Jänner 1.200 Euro, Februar 1.350 Euro, März 990 Euro")
        assertEquals(StudioChartAsk.COLUMN, sales.chart)
        assertEquals("Umsatz", sales.title)
        assertEquals("€", sales.data!!.unit)
        assertEquals(listOf(1200.0, 1350.0, 990.0), sales.data.entries.map { it.value })
        val visitors = figures("Ich hätte gern ein Säulendiagramm mit dem Titel Besucher 2026: Jänner 120, Februar 135")
        assertEquals("Besucher 2026", visitors.title)
        assertEquals(2, visitors.data!!.entries.size)
        val budget = figures("Mach ein Kreisdiagramm: Miete 800, Essen 300, Freizeit 150 in Euro")
        assertEquals(StudioChartAsk.PIE, budget.chart)
        assertEquals("€", budget.data!!.unit)
        val slides = figures("Mach eine Präsentation mit einem Säulendiagramm: Q1 3, Q2 5, Q3 4, Q4 6")
        assertEquals(StudioTemplate.PRESENTATION, slides.template)
        assertEquals(StudioChartAsk.COLUMN, slides.chart)
        assertEquals(listOf("Q1", "Q2", "Q3", "Q4"), slides.data!!.entries.map { it.label })
        assertEquals(StudioTemplate.PRESENTATION, figures("Mach ein Liniendiagramm für eine Präsentation: Montag 5, Dienstag 7").template)
        assertEquals(StudioChartAsk.LINE, figures("Kannst du mir ein Liniendiagramm machen: Montag 5, Dienstag 7, Mittwoch 6").chart)
    }

    @Test fun tablesAndChartsWithTablesAreTaken() {
        val table = figures("Erstelle eine Tabelle mit den Werten Wien 12, Graz 7 und Linz 5")
        assertNull(table.chart)
        assertTrue(table.table)
        assertEquals(listOf("Wien" to 12.0, "Graz" to 7.0, "Linz" to 5.0), entries(table))
        val both = figures("Mach ein Diagramm und eine Tabelle: 2019 4,5; 2020 5,1; 2021 5,8")
        assertEquals(StudioChartAsk.ANY, both.chart)
        assertTrue(both.table)
        assertEquals(listOf("2019" to 4.5, "2020" to 5.1, "2021" to 5.8), entries(both))
        val shown = figures("Zeig mir die Zahlen als Diagramm: Wien 1,9; Graz 0,3; Linz 0,2")
        assertTrue(shown.show)
        assertEquals(3, shown.data!!.entries.size)
        assertEquals(listOf("Forschung und Entwicklung" to 12.0, "Vertrieb" to 8.0),
            entries(figures("Mach ein Balkendiagramm: Forschung und Entwicklung 12, Vertrieb 8")))
    }

    @Test fun withoutNumbersTheLaneAsksAndNothingIsMadeUp() {
        val asked = figures("Mach ein Balkendiagramm")
        assertNull(asked.data)
        assertFalse(asked.unreadable)
        assertNull(figures("Zeichne mir ein Diagramm").data)
        assertEquals("Stromverbrauch", figures("Mach mir eine Tabelle über den Stromverbrauch").title)
        // Numbers said, but not as exact values: not guessed, asked again.
        val rough = figures("Mach ein Balkendiagramm: Jänner über 3, Februar 5")
        assertNull(rough.data)
        assertTrue(rough.unreadable)
        assertTrue(figures("Mach ein Säulendiagramm: Jänner mehr als 3, Februar 5").unreadable)
        // A chart of what another area knows, or of a period only the model would fill, is not taken.
        assertNull(parse("Mach ein Diagramm über das Wetter"))
        assertNull(parse("Zeig mir eine Grafik vom Akku"))
        assertNull(parse("Mach eine Tabelle meiner Termine"))
        assertNull(parse("Mach ein Diagramm über die Bevölkerung von 2019 bis 2024"))
    }

    // ── The last result ────────────────────────────────────────────────────────────────────────────────────────

    @Test fun theLastResultAsADesignedDocument() {
        val pdf = fromLast("Mach daraus ein schönes PDF")
        assertEquals(StudioTemplate.REPORT, pdf.template)
        assertTrue(pdf.pointed)
        assertFalse(pdf.print || pdf.show)
        assertEquals(StudioTemplate.PRESENTATION, fromLast("Mach aus der letzten Antwort eine Präsentation").template)
        assertEquals(StudioTemplate.PRESENTATION, fromLast("Mach eine Präsentation daraus").template)
        assertEquals(StudioTemplate.PRESENTATION, fromLast("Gestalte das als Präsentation").template)
        assertEquals(StudioTemplate.PROJECT_FOLDER, fromLast("Mach daraus eine Projektmappe").template)
        assertEquals("Ausflug", fromLast("Mach daraus einen Bericht mit dem Titel Ausflug").title)
        assertTrue(fromLast("Druck das aus").print)
        assertTrue(fromLast("Drucke das bitte aus").print)
        assertEquals(StudioChartAsk.ANY, fromLast("Mach daraus ein Diagramm").chart)
        val table = fromLast("Zeig mir das als Tabelle")
        assertTrue(table.table && table.show)
        assertEquals(StudioChartAsk.COLUMN, fromLast("Kannst du mir daraus ein Säulendiagramm machen?").chart)
    }

    @Test fun anOrderWithoutPointerMeansTheResultOrAsksForTheTopic() {
        val slides = fromLast("Mach mir eine Präsentation")
        assertFalse(slides.pointed)
        assertEquals(StudioTemplate.PRESENTATION, slides.template)
        assertFalse(fromLast("Mach mir ein schönes PDF").pointed)
        assertFalse(fromLast("Erstelle einen Bericht").pointed)
    }

    // ── A document the model writes ────────────────────────────────────────────────────────────────────────────

    @Test fun aDocumentAboutATopic() {
        val report = written("Mach mir einen Bericht über die Geschichte der Eisenbahn")
        assertEquals(StudioTemplate.REPORT, report.template)
        assertEquals("die Geschichte der Eisenbahn", report.topic)
        assertNull(report.title)
        assertEquals(StudioLength.NORMAL, report.length)
        assertEquals("Photosynthese", written("Erstelle eine Präsentation zum Thema Photosynthese").topic)
        assertEquals(StudioTemplate.PRESENTATION, written("Erstelle eine Präsentation zum Thema Photosynthese").template)
        assertEquals(StudioLength.SHORT, written("Schreib mir einen kurzen Bericht über Vulkane").length)
        val long = written("Kannst du mir eine ausführliche Präsentation über erneuerbare Energie erstellen")
        assertEquals(StudioLength.LONG, long.length)
        assertEquals("erneuerbare Energie", long.topic)
        assertEquals("Bienen", written("Mach mir ein Dokument über Bienen").topic)
        // „ein PDF über …“ is no plain file order of the work tools: it needs a text first.
        assertEquals("Katzen", written("Mach mir ein PDF über Katzen").topic)
        val titled = written("Schreib einen Bericht über Vulkane mit dem Titel Feuerberge")
        assertEquals("Feuerberge", titled.title)
        assertEquals("Vulkane", titled.topic)
        assertEquals(StudioTemplate.PRESENTATION, written("Mach mir einen Bericht über Vulkane als Präsentation").template)
    }

    @Test fun aTopicOnlyAnotherAreaOrTheOwnerKnowsIsNotWritten() {
        listOf(
            "Mach mir einen Bericht über die Nachrichten von heute",
            "Mach einen Bericht über meine Termine",
            "Erstelle eine Präsentation über mich",
            "Mach mir einen Bericht über das Auto",
            "Schreib einen Bericht über die Akte",
            "Mach einen Bericht über das Wetter",
            "Mach mir einen Bericht über meine Mails",
            "Mach eine Präsentation über dieses Gespräch",
            "Mach einen Bericht über die letzte Woche",
            "Erstelle eine Präsentation über Vulkane in PowerPoint",
            "Mach mir einen Bericht über dich"
        ).forEach { assertNull(it, parse(it)) }
    }

    @Test fun theTopicAnswerAfterTheQuestion() {
        assertEquals("Photosynthese", StudioWishes.topicAnswer("Über Photosynthese", name))
        assertEquals("Die Geschichte Wiens", StudioWishes.topicAnswer("Die Geschichte Wiens.", name))
        listOf("Ja", "Nein", "Wie spät ist es?", "Schalte das Licht ein", "Ruf Anna an", "Mach ein Balkendiagramm: Jänner 3, Februar 5",
            "Über meine Termine", "Keine Ahnung").forEach { assertNull(it, StudioWishes.topicAnswer(it, name)) }
    }

    // ── What stays with the neighbours ─────────────────────────────────────────────────────────────────────────

    @Test fun thePlainFileOrdersStayWithTheWorkToolsAndTheDesk() {
        listOf(
            "Speichere das als PDF", "Mach mir daraus ein PDF", "Mach daraus ein PDF", "Erstelle bitte eine pdf",
            "Mach mir eine Word-Datei dazu", "fass mir die in Word zusammen", "Speichere die Zusammenfassung als Word-Datei",
            "Exportiere das als PDF", "Mach daraus ein PDF mit dem Titel Ausflug", "Speichere das in meinen Download-Ordner",
            "Öffne das PDF Argon4", "Fass Seite 2 zusammen und speichere es als Word", "Lies diese PDF", "Fass mir die PDF zusammen",
            "Erstelle ein neues Dokument", "Zeig mir das Diagramm", "Druck das Dokument aus", "Drucke die Rechnung aus",
            "Schick das per Mail an Anna"
        ).forEach { assertNull(it, parse(it)) }
        // The work tools really take theirs – the guard above is not the only reason.
        assertNotNull(OwnerExportCommand.parse("Mach mir daraus ein PDF", name))
        assertNotNull(OwnerExportCommand.parseMake("Erstelle bitte eine pdf", name))
    }

    @Test fun theSentencesOfTheOtherAreasAreNotTaken() {
        listOf(
            "Ruf Anna an", "Schreib Anna auf WhatsApp, dass ich später komme", "Fass mir die Nachrichten zusammen",
            "Wie wird das Wetter morgen?", "Was steht heute im Kalender?", "Schalte den Fernseher ein",
            "Mach das Licht im Wohnzimmer an", "Spiel Musik von Mozart", "Spiel das Video auf YouTube", "Navigiere nach Graz",
            "Wie geht es dem Auto?", "Zeig mir den Fehlerspeicher vom Auto", "Öffne die Akte", "Schreib mir einen Schriftsatz",
            "Erstelle eine Klage", "Programmiere mir eine App", "Schreib mir ein Python-Skript", "Zeig mir die Figur von vorne",
            "Wo ist der Eiffelturm?", "Zeig mir die Kamera vom Stephansplatz", "Mach ein Foto", "Mach einen Screenshot",
            "Erstelle einen Termin morgen um 9", "Erinnere mich morgen an den Bericht", "Schreib Anna eine Mail",
            "Mach mir einen Kaffee", "Mach die Musik leiser", "Zeig mir die Route nach Wien"
        ).forEach { assertNull(it, parse(it)) }
    }

    @Test fun questionsNegationsAndLinksAreNoOrders() {
        listOf(
            "Was ist ein Balkendiagramm?", "Wie mache ich ein Diagramm in Excel?", "Kannst du Diagramme zeichnen?",
            "Mach kein Diagramm", "Mach daraus nicht ein schönes PDF", "Mach ein PDF von https://example.org",
            "Ist das ein gutes Diagramm?", "Welche Präsentation meinst du?"
        ).forEach { assertNull(it, parse(it)) }
    }

    /**
     * The other way round: no recogniser that runs before this lane or beside it takes the studio's own sentences –
     * else the owner's order would end up elsewhere.
     */
    @Test fun theStudiosSentencesAreLeftAloneByTheOtherRecognisers() {
        val own = listOf(
            "Mach ein Balkendiagramm: Jänner 3, Februar 5, März 4", "Mach daraus ein schönes PDF",
            "Mach aus der letzten Antwort eine Präsentation", "Druck das aus", "Mach mir eine Präsentation",
            "Mach mir einen Bericht über die Geschichte der Eisenbahn", "Erstelle eine Präsentation zum Thema Photosynthese",
            "Zeig mir die Zahlen als Diagramm: Wien 1,9; Graz 0,3; Linz 0,2", "Mach daraus ein Diagramm",
            "Erstelle eine Tabelle mit den Werten Wien 12, Graz 7 und Linz 5"
        )
        own.forEach { text ->
            assertNotNull(text, parse(text))
            assertNull("export $text", OwnerExportCommand.parse(text, name))
            assertNull("make $text", OwnerExportCommand.parseMake(text, name))
            assertNull("mission $text", OwnerMissionPlanner.plan(text, name))
            assertNull("document $text", OwnerDocumentIntent.parse(text, name))
            assertNull("open $text", OwnerLibraryCommand.parseOpen(text, name))
            assertNull("page job $text", OwnerPageJobCommand.parse(text, name))
            assertNull("page summary $text", OwnerPageSummaryCommand.parse(text, name))
            assertNull("desk correction $text", OwnerDeskCorrection.parse(text, name))
            assertNull("briefing $text", ContinuumBriefingCommands.parse(text, name))
            assertNull("send $text", OwnerSendIntentParser.parse(text, name))
            assertNull("news $text", OwnerNewsCommand.parse(text, name))
            assertNull("share $text", OwnerShareCommand.parse(text, name))
            assertNull("routine $text", OwnerRoutineCommands.parse(text))
            assertNull("correction $text", OwnerCorrectionIntent.parse(text))
            assertNull("phone $text", PhoneWishes.parse(text, name))
            assertNull("home $text", HomeCommandParser.parse(text))
            assertNull("media $text", MediaWishes.parse(text))
            assertNull("figure $text", FigureWishes.parse(text))
            assertNull("world $text", WorldQuestions.parse(text))
            // What the chat asks before any lane: voice, work interruption, switches, coding agents, bots, talk.
            assertNull("voice $text", VoiceCommands.parse(text, name))
            assertFalse("interruption $text", OwnerCorrectionIntent.interruptsWork(text))
            assertNull("device switch $text", DeviceToolCommand.parse(text, name))
            assertNull("coding agents $text", CodingAgentOrderParser.parse(text, name, emptyList()))
            // „X: …“ and „X, …“ are read as a message to a bot named X. The team's bots have one-word names, so the
            // lookup finds none and the sentence comes back to the lanes (AgentActivity.routeBotInput). No sentence
            // of the studio selects a bot or JARVIS.
            when (val address = ChiefBotAddressRouter.parse(text)) {
                null -> Unit
                is ChiefBotAddressRouter.Address.Message -> assertTrue("bot address $text", address.name.trim().contains(' '))
                else -> fail("bot address $text: $address")
            }
            assertFalse("capabilities $text", OwnerChatIntentRouter.route(text) == OwnerChatLocalIntent.CAPABILITIES)
            assertFalse("diagnosis $text", SystemIntelligenceCommands.isDiagnosisRequest(text))
            assertFalse("cache preview $text", SystemIntelligenceCommands.isCachePreviewRequest(text))
            assertNull("tone $text", OwnerToneCommand.parse(text, name))
            assertNull("greeting switch $text", OwnerGreetingSwitchCommand.parse(text, name))
            assertNull("name $text", OwnerNameCommand.parse(text, name))
            assertNull("initiative $text", OwnerInitiativeCommand.parse(text, name))
            assertNull("shared work $text", OwnerSharedWorkCommand.parse(text, name))
            assertFalse("greeting $text", OwnerGreeting.isGreeting(text, name))
        }
    }

    /**
     * The shared list of the areas (board 029, AreaRecognizerOverlapTest of the area verstehen, state 18.12.2026):
     * the studio takes none of it – the four PDF sentences of the list belong to the desk and OwnerDocumentIntent.
     */
    @Test fun theSharedListOfTheAreasIsLeftToTheOthers() {
        listOf(
            "Zeig mir die verpassten Anrufe", "Wer hat mich angerufen?", "Lies mir die neuen SMS vor",
            "Schreib Anna eine SMS: Ich komme später", "Schick eine SMS an Max, dass ich später komme", "Leg auf",
            "Ruf Anna an", "Ruf bitte Max an", "Schreib Anna auf WhatsApp, dass ich später komme",
            "Schick Max eine Mail: Der Termin passt", "Was steht heute an?", "Systemcheck", "Wie wird das Wetter morgen?",
            "Welche Termine habe ich heute?", "Was steht heute in meinem Kalender?", "Fass mir die Nachrichten zusammen",
            "Fass mir die Nachrichten von heute zusammen", "Zeig mir neue Mails", "Schalte den Fernseher ein",
            "Mach den Fernseher leiser", "Schalte den Fernseher auf ORF 1", "Such meine Geräte im WLAN",
            "Mach das Licht im Wohnzimmer an", "Wie viel Sprit hat das Auto noch?", "Wie ist der Reifendruck vom Auto?",
            "Lies den Fehlerspeicher vom Auto aus", "Spiel Musik von Queen", "Spiel das neueste Video von Kurzgesagt auf YouTube",
            "Spiel Bohemian Rhapsody auf dem Fernseher", "Zeig mir den Film Inception auf Netflix", "Nächstes Lied",
            "Navigiere nach Graz", "Bring mich nach Hause", "Wie lange brauche ich noch?", "Wie ist der Verkehr auf der Strecke?",
            "Öffne die Akte Beispiel", "Such in der Akte nach Widersprüchen", "Öffne das PDF Testbericht",
            "Fass Seite 2 zusammen und speichere es als Word", "Erstelle eine Zusammenfassung der ausgewählten PDF",
            "Programmiere mir eine kleine App für Einkaufslisten", "Coding-Agent, schreib Tests für das Projekt beispiel-app",
            "Bereinige mein Handy", "Zeig dich im Ganzkörper", "Zeig nur deinen Kopf", "Winke mal", "Wo ist der Eiffelturm?",
            "Wie viele Leute sind gerade am Hauptplatz?", "Zeig mir eine Webcam vom Hafen in Triest",
            "Welche Geschäfte gibt es in der Herrengasse?", "Öffne am Computer den Browser", "Such in Gmail nach Rechnung",
            "Öffne WhatsApp", "Nein, ich meinte Max", "Nein, ich meinte den vorigen Entwurf",
            "Erinnere mich jeden Morgen um 7 Uhr ans Wassertrinken", "Routine alle 30 Minuten: prüfe den Akku", "Stopp",
            "Warte kurz", "Wo ist Anna?", "Wo ist mein Handy?", "Spiel das neueste Video von Kurzgesagt am Fernseher",
            "Öffne Netflix am Fernseher", "Mach den Fernseher an und spiel YouTube", "Öffne YouTube", "Öffne Spotify",
            "Wie komme ich zum Hauptbahnhof?", "Navigiere zum Eiffelturm", "Zeig mir Graz auf der Karte",
            "Wie ist das Wetter in Graz?", "Ruf Anna auf WhatsApp an", "Spiel Musik im Auto", "Wie viel Akku hat das Auto?",
            "Lies mir die Mail von Max vor", "Schick Anna das Foto per WhatsApp", "Wie viel Speicher ist noch frei?",
            "Lies mir das PDF Testbericht vor", "Fass die Akte Beispiel zusammen", "Wie funktioniert ein Auto?",
            "Wie funktioniert KI?", "Erklär mir, wie ein Computer funktioniert", "Wie funktioniert ein Handy?",
            "Wie funktioniert das Internet?", "Wie funktioniert der Motor vom Auto?", "Erzähl mir einen Witz",
            "Was ist Photosynthese?", "Warum ist der Himmel blau?"
        ).forEach { assertNull(it, parse(it)) }
    }

    @Test fun theRecogniserIsBoundedAndPure() {
        assertNull(parse("Mach"))
        assertNull(parse("Mach ein Balkendiagramm: " + (1..400).joinToString(", ") { "Wert $it" }))
        assertNull(parse("Mach ein Balkendiagramm:\u0007 Jänner 3, Februar 5"))
        val text = "Mach ein Balkendiagramm: Jänner 3, Februar 5"
        assertEquals(parse(text), parse(text))
        assertEquals(StudioWishes.parse("Continuum, mach ein Balkendiagramm: Jänner 3, Februar 5", name), parse(text))
    }
}
