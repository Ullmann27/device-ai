package at.heinz.deviceai.understanding

import android.content.Context
import android.content.Intent
import at.heinz.deviceai.avatar.stagecraft.FigureWishes
import at.heinz.deviceai.briefing.ContinuumBriefingCommands
import at.heinz.deviceai.codingagents.CodingAgentOrderParser
import at.heinz.deviceai.cognitive.ApprovedWebResearchSession
import at.heinz.deviceai.cognitive.InternetAccessMode
import at.heinz.deviceai.cognitive.OwnerComputerIntentParser
import at.heinz.deviceai.cognitive.OwnerCorrectionIntent
import at.heinz.deviceai.cognitive.OwnerDocumentIntent
import at.heinz.deviceai.cognitive.WebToolRequest
import at.heinz.deviceai.deepclean.DeepCleanCommands
import at.heinz.deviceai.gmail.OwnerMailCommands
import at.heinz.deviceai.lanes.OwnerAreaHost
import at.heinz.deviceai.lanes.OwnerAreaRegistry
import at.heinz.deviceai.media.hub.MediaWishes
import at.heinz.deviceai.navigation.NavWishes
import at.heinz.deviceai.phone.PhoneWishes
import at.heinz.deviceai.routines.OwnerRoutineCommands
import at.heinz.deviceai.sending.OwnerSendIntentParser
import at.heinz.deviceai.smarthome.HomeCommandParser
import at.heinz.deviceai.voice.dialog.SpokenControl
import at.heinz.deviceai.worldview.WorldQuestions
import org.json.JSONObject
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Board 029: two recognisers that take the same sentence are a design error. This test runs every area recogniser
 * that can be called purely – the parsers of the lanes in front of the model and every lane this build registers in
 * lanes/OwnerAreaRegistry (with a host without Android) – over ONE shared list of sentences and reports each sentence
 * that more than one AREA takes (two recognisers of the same area are no overlap).
 *
 * The overlaps found are listed in [KNOWN] – as a report, not as a fix: no recogniser is loosened or changed here, and
 * the list is not an approval. A NEW overlap (a sentence or an area that is not listed) fails, so that whoever merges
 * a recogniser sees it at once; an overlap that disappeared is only reported. The full report is printed and written
 * to build/reports/understanding/erkenner-ueberschneidungen.txt. The examples are made up.
 *
 * The area "verstehen" itself (the question back in front of the model) must never collide: none of the sentences
 * another recogniser takes is a wide question, and none of them is read as the answer to the question back.
 */
class AreaRecognizerOverlapTest {

    private class Recognizer(val name: String, val area: String, val takes: (String) -> Boolean)

    private class Finding(val sentence: String, val intended: String, val areas: Map<String, List<String>>,
                          val errors: List<String>)

    /** The area recognisers and their areas. Lanes of the registry join automatically once an area registers one. */
    private fun recognizers(): List<Recognizer> = buildList {
        add(Recognizer("PhoneWishes", "handy") { PhoneWishes.parse(it) != null })
        add(Recognizer("HomeCommandParser", "zuhause") { HomeCommandParser.parse(it) != null })
        add(Recognizer("MediaWishes", "medien") { MediaWishes.parse(it) != null })
        add(Recognizer("WorldQuestions", "weltblick") { WorldQuestions.parse(it) != null })
        add(Recognizer("FigureWishes", "avatar") { FigureWishes.parse(it) != null })
        add(Recognizer("OwnerComputerIntentParser", "computer") {
            OwnerComputerIntentParser.parse(it) !is OwnerComputerIntentParser.Result.NotComputerCommand
        })
        add(Recognizer("ContinuumBriefingCommands", "briefing") { ContinuumBriefingCommands.parse(it) != null })
        add(Recognizer("OwnerSendIntentParser", "senden") { OwnerSendIntentParser.parse(it) != null })
        add(Recognizer("OwnerMailCommands", "mail") { OwnerMailCommands.standalone(it, null) != null })
        add(Recognizer("OwnerDocumentIntent", "dokumente") { OwnerDocumentIntent.parse(it) != null })
        add(Recognizer("CodingAgentOrderParser", "coding") { CodingAgentOrderParser.parse(it, null, emptyList()) != null })
        add(Recognizer("DeepCleanCommands", "speicher") { DeepCleanCommands.parse(it) != null })
        add(Recognizer("OwnerCorrectionIntent", "korrektur") { OwnerCorrectionIntent.parse(it) != null })
        add(Recognizer("OwnerRoutineCommands", "routinen") { OwnerRoutineCommands.parse(it) != null })
        add(Recognizer("SpokenControl", "stimme") { SpokenControl.parse(it) != null })
        add(Recognizer("OwnerQuestionClarity", VERSTEHEN) { OwnerQuestionClarity.wideQuestion(it) != null })
        OwnerAreaRegistry.lanes(NoAndroidHost()).forEach { lane ->
            add(Recognizer("Spur " + lane.lane.name, areaOf(lane.lane)) { lane.accepts(it) })
        }
        // A lane of the registry never drives here. During a drive the navigation lane takes more ("Wie lange noch?",
        // "Kamera an"); its pure recogniser in that state stands for it.
        add(Recognizer(DRIVING, "navigation") { NavWishes.read(it, null, guiding = true) != null })
    }

    private fun areaOf(lane: OwnerIntentLane): String = when (lane) {
        OwnerIntentLane.CORRECTION -> "korrektur"
        OwnerIntentLane.CONTACT_CALL -> "briefing"
        OwnerIntentLane.CONTACT_SEND -> "senden"
        OwnerIntentLane.PHONE -> "handy"
        OwnerIntentLane.DEVICE_HOME -> "zuhause"
        OwnerIntentLane.CAR -> "auto"
        OwnerIntentLane.MEDIA -> "medien"
        OwnerIntentLane.NAVIGATION -> "navigation"
        OwnerIntentLane.DUE_WATCH -> "waechter"
        OwnerIntentLane.CASEFILE -> "akte"
        OwnerIntentLane.DOCUMENT -> "dokumente"
        OwnerIntentLane.CODING -> "coding"
        OwnerIntentLane.FIGURE -> "avatar"
        OwnerIntentLane.WORLDVIEW -> "weltblick"
    }

    private fun findings(): List<Finding> {
        val all = recognizers()
        return SENTENCES.map { (intended, sentence) ->
            val areas = LinkedHashMap<String, MutableList<String>>()
            val errors = ArrayList<String>()
            all.forEach { r ->
                val took = runCatching { r.takes(sentence) }.getOrElse { e ->
                    errors += r.name + ": " + e.javaClass.simpleName
                    false
                }
                if (took) areas.getOrPut(r.area) { ArrayList() } += r.name
            }
            Finding(sentence, intended, areas, errors)
        }
    }

    @Test fun overlapsAreReportedAndNoNewOneAppears() {
        val found = findings()
        val overlaps = found.filter { it.areas.size > 1 }
        val fresh = overlaps.filter { f -> KNOWN[f.sentence]?.containsAll(f.areas.keys) != true }
        val gone = KNOWN.filter { (sentence, areas) ->
            overlaps.none { it.sentence == sentence && it.areas.keys.containsAll(areas) }
        }
        val report = buildString {
            append("Gebiets-Erkenner gegen eine gemeinsame Satzliste (Brett 029): ")
            append(SENTENCES.size).append(" Sätze, ").append(recognizers().size).append(" Erkenner\n")
            append("Erkenner: ").append(recognizers().joinToString { it.area + "=" + it.name }).append('\n')
            append("\nÜberschneidungen (").append(overlaps.size).append("):\n")
            overlaps.forEach { f ->
                append("  „").append(f.sentence).append("“ (gedacht: ").append(f.intended).append(") → ")
                append(f.areas.entries.joinToString(" + ") { it.key + " (" + it.value.joinToString() + ")" })
                append(if (f in fresh) "  [NEU]" else "  [bekannt]").append('\n')
            }
            if (gone.isNotEmpty()) {
                append("\nBekannt, in diesem Stand nicht aufgetreten (").append(gone.size).append("):\n")
                gone.forEach { (sentence, areas) -> append("  „").append(sentence).append("“ → ")
                    .append(areas.joinToString(" + ")).append('\n') }
            }
            val unclaimed = found.filter { it.areas.isEmpty() && it.intended != MODEL }
            if (unclaimed.isNotEmpty()) {
                append("\nVon keinem Erkenner genommen, obwohl einem Gebiet zugedacht (").append(unclaimed.size).append("):\n")
                unclaimed.forEach { append("  „").append(it.sentence).append("“ (gedacht: ").append(it.intended).append(")\n") }
            }
            val elsewhere = found.filter { it.areas.isNotEmpty() && it.intended != MODEL && it.intended !in it.areas.keys }
            if (elsewhere.isNotEmpty()) {
                append("\nVon einem anderen Gebiet genommen als gedacht (").append(elsewhere.size).append("):\n")
                elsewhere.forEach { append("  „").append(it.sentence).append("“ (gedacht: ").append(it.intended)
                    .append(") → ").append(it.areas.keys.joinToString(" + ")).append('\n') }
            }
            val modelTaken = found.filter { it.intended == MODEL && it.areas.isNotEmpty() }
            if (modelTaken.isNotEmpty()) {
                append("\nFragen fürs Modell, die ein Erkenner nimmt (").append(modelTaken.size).append("):\n")
                modelTaken.forEach { append("  „").append(it.sentence).append("“ → ").append(it.areas.keys.joinToString(" + ")).append('\n') }
            }
            val errors = found.filter { it.errors.isNotEmpty() }
            if (errors.isNotEmpty()) {
                append("\nErkenner, die beim Erkennen warfen:\n")
                errors.forEach { append("  „").append(it.sentence).append("“: ").append(it.errors.joinToString()).append('\n') }
            }
        }
        println(report)
        runCatching {
            File("build/reports/understanding").apply { mkdirs() }.resolve("erkenner-ueberschneidungen.txt").writeText(report)
        }
        assertTrue("Neue Überschneidung von Gebiets-Erkennern (Brett 029: ein Fehler der Erkenner – abgrenzen, nicht " +
            "hier lockern; bewusst hingenommen nur durch einen Eintrag in KNOWN):\n" +
            fresh.joinToString("\n") { "„" + it.sentence + "“ → " + it.areas.keys.joinToString(" + ") } + "\n\n" + report,
            fresh.isEmpty())
    }

    @Test fun everyParserIsExercisedByTheList() {
        val found = findings()
        val parsers = recognizers().filterNot { it.name.startsWith("Spur ") }
        val idle = parsers.filter { r -> found.none { f -> r.name in f.areas[r.area].orEmpty() } }
        assertTrue("Diese Erkenner nehmen keinen Satz der Liste – die Liste prüft sie nicht: " +
            idle.joinToString { it.name }, idle.isEmpty())
    }

    @Test fun theQuestionBackOfVerstehenCollidesWithNoArea() {
        // The drive's own short orders ("Kamera an" – the camera is a part of a phone) are kept from the question back
        // by the running lane itself: AgentActivity.serveOwnerClarity reads no answer that ownerAreaLanes.winner takes
        // (OwnerNavigationLaneTest.aRunningDriveKeepsTheCameraOrderFromTheQuestionBack); this check is for the rest.
        val others = recognizers().filter { it.area != VERSTEHEN && it.name != DRIVING }
        val taken = SENTENCES.map { it.second }.filter { s -> others.any { r -> runCatching { r.takes(s) }.getOrDefault(false) } }
        assertTrue(taken.size >= 20)
        val wideQuestions = SENTENCES.filter { it.first == VERSTEHEN }.mapNotNull { OwnerQuestionClarity.wideQuestion(it.second) }
        assertTrue(wideQuestions.size >= 4)
        taken.forEach { sentence ->
            assertTrue("„$sentence“ ist kein weites Thema", OwnerQuestionClarity.wideQuestion(sentence) == null)
            wideQuestions.forEach { wide ->
                assertTrue("„$sentence“ ist keine Antwort auf „${wide.askBack}“",
                    OwnerQuestionClarity.clarification(wide, sentence) == null)
            }
        }
    }

    @Test fun theAnswerGuardKnowsEveryOrderOfTheList() {
        // The Activity reads the answer to the question back before the whole-sentence lanes; AreaOrders must know
        // every sentence an area's parser takes, so that none of them is ever read as that answer.
        val parsers = recognizers().filter { it.area != VERSTEHEN && !it.name.startsWith("Spur ") }
        SENTENCES.map { it.second }
            .filter { s -> parsers.any { r -> runCatching { r.takes(s) }.getOrDefault(false) } }
            .forEach { assertTrue("AreaOrders kennt „$it“ nicht", AreaOrders.takes(it)) }
    }

    @Test fun typicalAnswersToTheQuestionBackAreNoOrderOfAnyArea() {
        listOf("den Motor", "den Antrieb", "eher das Äußere", "die Technik", "die Software", "die Hardware",
            "die Bedienung", "die Apps", "den Akku", "das Training", "die Nutzung im Alltag", "den Router",
            "die Webseiten", "Beides", "das erste", "das zweite bitte", "egal")
            .forEach { assertTrue("„$it“ nimmt ein Gebiet als Befehl", !AreaOrders.takes(it)) }
    }

    /** A host without Android: building the registry and asking accepts() touches none of it. */
    private class NoAndroidHost : OwnerAreaHost {
        override val sessionId: String = "erkenner-test"
        override val ownerTurn: Long = 1L
        override val assistantName: String? = null
        override val context: Context get() = error("kein Android im Test")
        override fun nowMillis(): Long = 5_000_000L
        override fun acceptOwnerTurn(request: String) = error("Erkennen nimmt keinen Zug an")
        override fun reply(request: String, text: String) = error("Erkennen antwortet nicht")
        override fun say(text: String) = error("Erkennen spricht nicht")
        override fun activity(line: String) {}
        override fun idle(): Boolean = true
        override fun later(action: () -> Unit) = error("Erkennen plant nichts")
        override fun afterMillis(millis: Long, action: () -> Unit) = error("Erkennen plant nichts")
        override fun internetMode(): InternetAccessMode = InternetAccessMode.OFF
        override fun confirmWeb(call: WebToolRequest, explanation: String?, notGranted: String?,
                                completed: (ApprovedWebResearchSession?) -> Unit) = error("Erkennen geht nicht ins Netz")
        override fun <T> webRead(session: ApprovedWebResearchSession, request: String, label: String,
                                 allowedHosts: Set<String>, read: (fetch: (String, String) -> String) -> T,
                                 done: (Result<T>) -> Unit) = error("Erkennen geht nicht ins Netz")
        override fun <T> runJob(request: String, label: String, work: () -> T, done: (Result<T>) -> Unit) =
            error("Erkennen arbeitet nicht")
        override fun stage(key: String, payload: JSONObject?) = error("Erkennen zeigt nichts")
        override fun panel(display: JSONObject?) = error("Erkennen zeigt nichts")
        override fun launch(intent: Intent): Boolean = error("Erkennen startet nichts")
        override fun requestPermissions(permissions: Array<String>, done: (Boolean) -> Unit) = error("keine Berechtigung")
        override fun hasPermission(permission: String): Boolean = false
    }

    private companion object {
        const val VERSTEHEN = "verstehen"
        /** Questions no lane should take: they belong to the model. */
        const val MODEL = "modell"
        /** The navigation lane while a guidance runs (see [recognizers]). */
        const val DRIVING = "Spur NAVIGATION (Fahrt läuft)"

        /** The shared list: (area the sentence is meant for, sentence). Names and places are made up. */
        val SENTENCES: List<Pair<String, String>> = listOf(
            "handy" to "Zeig mir die verpassten Anrufe",
            "handy" to "Wer hat mich angerufen?",
            "handy" to "Lies mir die neuen SMS vor",
            "handy" to "Schreib Anna eine SMS: Ich komme später",
            "handy" to "Schick eine SMS an Max, dass ich später komme",
            "handy" to "Leg auf",
            "briefing" to "Ruf Anna an",
            "briefing" to "Ruf bitte Max an",
            "senden" to "Schreib Anna auf WhatsApp, dass ich später komme",
            "senden" to "Schick Max eine Mail: Der Termin passt",
            "briefing" to "Was steht heute an?",
            "briefing" to "Systemcheck",
            "briefing" to "Wie wird das Wetter morgen?",
            "briefing" to "Welche Termine habe ich heute?",
            "briefing" to "Was steht heute in meinem Kalender?",
            "arbeit" to "Fass mir die Nachrichten zusammen",
            "arbeit" to "Fass mir die Nachrichten von heute zusammen",
            "mail" to "Zeig mir neue Mails",
            "zuhause" to "Schalte den Fernseher ein",
            "zuhause" to "Mach den Fernseher leiser",
            "zuhause" to "Schalte den Fernseher auf ORF 1",
            "zuhause" to "Such meine Geräte im WLAN",
            "zuhause" to "Mach das Licht im Wohnzimmer an",
            "auto" to "Wie viel Sprit hat das Auto noch?",
            "auto" to "Wie ist der Reifendruck vom Auto?",
            "auto" to "Lies den Fehlerspeicher vom Auto aus",
            "medien" to "Spiel Musik von Queen",
            "medien" to "Spiel das neueste Video von Kurzgesagt auf YouTube",
            "medien" to "Spiel Bohemian Rhapsody auf dem Fernseher",
            "medien" to "Zeig mir den Film Inception auf Netflix",
            "medien" to "Nächstes Lied",
            "navigation" to "Navigiere nach Graz",
            "navigation" to "Bring mich nach Hause",
            "navigation" to "Wie lange brauche ich noch?",
            "navigation" to "Wie ist der Verkehr auf der Strecke?",
            "akte" to "Öffne die Akte Beispiel",
            "akte" to "Such in der Akte nach Widersprüchen",
            "dokumente" to "Öffne das PDF Testbericht",
            "dokumente" to "Fass Seite 2 zusammen und speichere es als Word",
            "dokumente" to "Erstelle eine Zusammenfassung der ausgewählten PDF",
            "coding" to "Programmiere mir eine kleine App für Einkaufslisten",
            "coding" to "Coding-Agent, schreib Tests für das Projekt beispiel-app",
            "speicher" to "Bereinige mein Handy",
            "avatar" to "Zeig dich im Ganzkörper",
            "avatar" to "Zeig nur deinen Kopf",
            "avatar" to "Winke mal",
            "weltblick" to "Wo ist der Eiffelturm?",
            "weltblick" to "Wie viele Leute sind gerade am Hauptplatz?",
            "weltblick" to "Zeig mir eine Webcam vom Hafen in Triest",
            "weltblick" to "Welche Geschäfte gibt es in der Herrengasse?",
            "computer" to "Öffne am Computer den Browser",
            "computer" to "Such in Gmail nach Rechnung",
            "computer" to "Öffne WhatsApp",
            "korrektur" to "Nein, ich meinte Max",
            "korrektur" to "Nein, ich meinte den vorigen Entwurf",
            "routinen" to "Erinnere mich jeden Morgen um 7 Uhr ans Wassertrinken",
            "routinen" to "Routine alle 30 Minuten: prüfe den Akku",
            "stimme" to "Stopp",
            "stimme" to "Warte kurz",
            "waechter" to "Erinnere mich morgen um 9 an den Anruf beim Installateur",
            "waechter" to "Ich habe heute einen Beschluss vom Bezirksgericht bekommen",
            "waechter" to "Welche Fristen laufen?",
            "waechter" to "Was habe ich mir vorgenommen?",
            "waechter" to "Ich muss bis Freitag noch die Unterlagen abgeben",
            "waechter" to "Erinnere mich morgen, Anna anzurufen",
            // Border sentences between two areas (board 029, 046/047, 020, 085).
            "kontakt" to "Wo ist Anna?",
            "handy" to "Wo ist mein Handy?",
            "zuhause" to "Spiel das neueste Video von Kurzgesagt am Fernseher",
            "zuhause" to "Öffne Netflix am Fernseher",
            "zuhause" to "Mach den Fernseher an und spiel YouTube",
            "computer" to "Öffne YouTube",
            "computer" to "Öffne Spotify",
            "navigation" to "Wie komme ich zum Hauptbahnhof?",
            "navigation" to "Navigiere zum Eiffelturm",
            "weltblick" to "Zeig mir Graz auf der Karte",
            "briefing" to "Wie ist das Wetter in Graz?",
            "briefing" to "Ruf Anna auf WhatsApp an",
            "medien" to "Spiel Musik im Auto",
            "auto" to "Wie viel Akku hat das Auto?",
            "mail" to "Lies mir die Mail von Max vor",
            "senden" to "Schick Anna das Foto per WhatsApp",
            "speicher" to "Wie viel Speicher ist noch frei?",
            "dokumente" to "Lies mir das PDF Testbericht vor",
            "akte" to "Fass die Akte Beispiel zusammen",
            // The camera view of a drive (navigation, only while a guidance runs) and the other areas' cameras.
            "navigation" to "Kamera an",
            "navigation" to "Kamera-Ansicht",
            "navigation" to "Kameraansicht einschalten",
            "navigation" to "Zeig die Straße mit der Kamera",
            "navigation" to "Kamera statt Karte",
            "navigation" to "Schalte die Kamera ein",
            "navigation" to "Kamera aus",
            "navigation" to "Karte statt Kamera",
            "navigation" to "Zurück zur Karte",
            // Everyday words for the two views (cross-check of 18.12.2026): only the drive takes them, no other area.
            "navigation" to "Kamera bitte an",
            "navigation" to "Bitte die Kamera an",
            "navigation" to "Mach mal die Kamera an",
            "navigation" to "Schalte auf Kamera um",
            "navigation" to "Kannst du die Kamera einschalten",
            "navigation" to "Kamera an, nicht die Karte",
            "navigation" to "Kamera zu",
            "navigation" to "Zeig mir die Karte",
            "navigation" to "Karte bitte",
            "navigation" to "Navigiere zur Kameraansicht",
            "navigation" to "Bring mich zur Karte",
            "navigation" to "Wechsel auf die Kameraansicht",
            "navigation" to "Auf die Karte",
            "navigation" to "Route neu berechnen",
            "weltblick" to "Zeig mir die Kamera am Stephansplatz",
            "weltblick" to "Zeig mir eine öffentliche Webcam",
            "computer" to "Öffne die Kamera",
            "computer" to "Kamera öffnen",
            MODEL to "Mach ein Foto",
            MODEL to "Hat das Auto eine Kamera?",
            MODEL to "Kamera nicht an",
            VERSTEHEN to "Wie funktioniert ein Auto?",
            VERSTEHEN to "Wie funktioniert KI?",
            VERSTEHEN to "Erklär mir, wie ein Computer funktioniert",
            VERSTEHEN to "Wie funktioniert ein Handy?",
            VERSTEHEN to "Wie funktioniert das Internet?",
            MODEL to "Wie funktioniert der Motor vom Auto?",
            MODEL to "Erzähl mir einen Witz",
            MODEL to "Was ist Photosynthese?",
            MODEL to "Warum ist der Himmel blau?"
        )

        /**
         * Overlaps found in this build and in the APK integration (state of 18.12.2026), as a report – not approved
         * and not fixed here. Sentence → the areas that take it. In the app the order of the chain decides today
         * (sending and Gmail come before the computer lane); board 029 still counts each line as an error.
         */
        val KNOWN: Map<String, Set<String>> = mapOf(
            "Schreib Anna auf WhatsApp, dass ich später komme" to setOf("computer", "senden"),
            "Such in Gmail nach Rechnung" to setOf("computer", "mail"),
            // Measured in a trial merge of the integration with the TV extension of "zuhause" (board 085, not yet
            // merged): the TV lane and the media lane both take it; DEVICE_HOME wins by the order.
            "Spiel das neueste Video von Kurzgesagt am Fernseher" to setOf("medien", "zuhause")
        )
    }
}
