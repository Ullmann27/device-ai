package at.heinz.deviceai.legal.casefile

import android.content.Context
import android.content.Intent
import at.heinz.deviceai.cognitive.ApprovedWebResearchSession
import at.heinz.deviceai.cognitive.InternetAccessMode
import at.heinz.deviceai.cognitive.OwnerDocumentDialogue
import at.heinz.deviceai.cognitive.WebToolRequest
import at.heinz.deviceai.lanes.OwnerAreaDeviceJob
import at.heinz.deviceai.lanes.OwnerAreaDeviceModel
import at.heinz.deviceai.lanes.OwnerAreaDocument
import at.heinz.deviceai.lanes.OwnerAreaGeneration
import at.heinz.deviceai.lanes.OwnerAreaHost
import at.heinz.deviceai.lanes.OwnerAreaLanes
import at.heinz.deviceai.lanes.OwnerAreaPage
import at.heinz.deviceai.lanes.OwnerAreaRegistry
import at.heinz.deviceai.ui.Command03HoloDeck
import at.heinz.deviceai.ui.Command03HoloScript
import at.heinz.deviceai.understanding.OwnerIntentLane
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.concurrent.CancellationException

/**
 * The lane of the area „Akte“ against a fake host: the papers of an INVENTED case (see [CaseFixture]) and a scripted
 * model in place of the model on the device. Every answer the model gives here is checked by the same code that
 * checks the real one.
 */
class OwnerCaseFileLaneTest {
    private fun paper(name: String, vararg pages: String) = OwnerAreaDocument(name, pages.size,
        OwnerDocumentDialogue.TextState.EXTRACTED, "content://erfunden/$name") { page -> pages.getOrNull(page - 1) }

    private val klage = paper("Klage.pdf", CaseFixture.complaintPage1, CaseFixture.complaintPage2)
    private val antwort = paper("Klagebeantwortung.pdf", CaseFixture.defencePage1)
    private val scan = OwnerAreaDocument("Scan.pdf", 2, OwnerDocumentDialogue.TextState.NO_TEXT_LAYER, "content://erfunden/Scan.pdf")

    private fun statement(kind: String, topic: String, gist: String, quote: String) =
        "AUSSAGE\nART: $kind\nTHEMA: $topic\nKERN: $gist\nZITAT: $quote\nENDE\n"

    private fun link(from: String, to: String, stance: String) = "VERBINDUNG\nVON: $from\nZU: $to\nHALTUNG: $stance\nENDE\n"

    private val complaintReply = statement("Behauptung", "Verkauf",
        "Die klagende Partei sagt, sie habe der beklagten Partei ein Lastenfahrrad verkauft.",
        "Die klagende Partei hat der beklagten Partei am 3. Februar 2031 ein gebrauchtes Lastenfahrrad verkauft.") +
        statement("Behauptung", "Zahlung", "Nach der Klage ist der Kaufpreis nicht bezahlt.",
            "Der Kaufpreis von EUR 4.500,00 wurde bis heute nicht bezahlt.") +
        statement("Behauptung", "Übergabe", "Nach der Klage wurde das Rad mangelfrei übergeben.",
            "Das Lastenfahrrad wurde am 10.02.2031 in Musterdorf übergeben und war mangelfrei.") + "FERTIG"

    private val defenceReply = statement("Bestreitung", "Mangelfreiheit", "Die beklagte Partei bestreitet die mangelfreie Übergabe.",
        "Die beklagte Partei bestreitet, dass das Lastenfahrrad mangelfrei übergeben wurde.") +
        statement("Zugeständnis", "Kaufvertrag", "Die beklagte Partei räumt den Abschluss des Kaufvertrags ein.",
            "Außer Streit steht, dass am 3. Februar 2031 ein Kaufvertrag geschlossen wurde.") +
        statement("Behauptung", "Zeitpunkt der Übergabe", "Nach der Klagebeantwortung fand die Übergabe später statt.",
            "Die Übergabe fand erst am 24.02.2031 statt, nicht früher.") +
        statement("Behauptung", "Kaufpreis", "Nach der Klagebeantwortung war der Kaufpreis niedriger.",
            "Der vereinbarte Kaufpreis betrug lediglich EUR 3.900,00.") + "FERTIG"

    private val linkReply = link("D2-1", "D1-3", "bestreitet") + link("D2-2", "D1-1", "gesteht zu") +
        link("D2-3", "D1-3", "widerspricht") + link("D2-4", "D1-2", "widerspricht") + "FERTIG"

    /** The model on the device, scripted: it reads the piece it is shown and answers in the strict format. */
    private fun scripted(prompt: String): OwnerAreaGeneration {
        val text = prompt.substringAfter("<<<TEXT", "")
        val reply = when {
            prompt.startsWith("AUFGABE: Unten stehen Aussagen") -> linkReply
            text.contains("KLAGEBEANTWORTUNG") -> defenceReply
            text.contains("KLAGE") -> complaintReply
            else -> "KEINE AUSSAGEN"
        }
        return OwnerAreaGeneration(reply, null, true)
    }

    private fun host(vararg documents: OwnerAreaDocument) = CaseFileFakeHost().apply {
        this.documents = documents.toList()
        answers = ::scripted
    }

    /** Registers the two papers, dates the complaint and builds the file. */
    private fun built(host: CaseFileFakeHost, lane: OwnerCaseFileLane) {
        assertTrue(lane.handle("Leg eine Akte aus den Dokumenten an"))
        assertTrue(lane.answer("Das erste ist vom 20. März 2031"))
        assertTrue(lane.answer("Ja"))
    }

    @Test
    fun theFileIsRegisteredBuiltAndShown() {
        val host = host(klage, antwort)
        val lane = OwnerCaseFileLane(host)
        assertTrue(lane.accepts("Leg eine Akte aus den Dokumenten an"))
        assertTrue(lane.handle("Leg eine Akte aus den Dokumenten an"))
        // The registration comes first: nothing is read and no model is asked before the owner confirms.
        assertTrue(host.jobs.isEmpty())
        assertTrue(lane.awaitingAnswer())
        val question = host.privates.last()
        assertTrue(question, question.contains("Erstens „Klage.pdf“: Klage der klagenden Partei, ohne erkanntes Datum."))
        assertTrue(question, question.contains("Zweitens „Klagebeantwortung.pdf“: Klagebeantwortung der beklagten Partei, ohne erkanntes Datum."))
        assertTrue(question, question.contains("Stimmt das?"))
        assertEquals(2, Command03HoloScript.parse(host.displayed.last()).cues.size)

        assertTrue(lane.answer("Das erste ist vom 20. März 2031"))
        assertTrue(host.privates.last(), host.privates.last().contains("Klage der klagenden Partei vom 20.03.2031."))
        assertTrue(lane.awaitingAnswer())
        assertTrue(host.jobs.isEmpty())

        assertTrue(lane.answer("Ja"))
        assertFalse(lane.awaitingAnswer())
        assertEquals(listOf(CaseFileReports.STARTED), host.said)
        assertEquals(listOf("AKTE · anlegen"), host.jobs)
        // Two pieces of paper and one relation task – every answer was clean the first time.
        assertEquals(3, host.prompts.size)
        assertTrue(host.prompts.all { it.toByteArray().size <= host.budget })
        val summary = host.privates.last()
        assertTrue(summary, summary.startsWith("Die Akte ist angelegt: 2 Dokumente, 7 Aussagen mit wörtlich geprüfter Fundstelle " +
            "und 4 Bezüge zwischen ihnen. Darunter 5 Behauptungen, eine Bestreitung und ein Zugeständnis. " +
            "Einstufung der 5 Behauptungen: 4 im Widerspruch und 1 zugestanden."))
        assertTrue(summary, summary.endsWith(ContradictionMatrix.NOTICE))
        assertEquals(3, Command03HoloScript.parse(host.displayed.last()).cues.size)
        assertTrue(host.replies.isEmpty())
    }

    @Test
    fun contradictionsTimelineAndQuoteOfTheBuiltFile() {
        val host = host(klage, antwort)
        val lane = OwnerCaseFileLane(host)
        built(host, lane)
        val reads = host.reads

        assertTrue(lane.accepts("Zeig mir die Widersprüche"))
        assertTrue(lane.handle("Zeig mir die Widersprüche"))
        val contradictions = host.privates.last()
        assertTrue(contradictions, contradictions.startsWith("In der Akte stehen 2 Widersprüche; betroffen sind 4 von 5 Behauptungen."))
        assertTrue(contradictions, contradictions.contains("Erstens: Die klagende Partei bringt vor: »Der Kaufpreis von EUR 4.500,00 " +
            "wurde bis heute nicht bezahlt.« (Klage vom 20.03.2031, S. 1, Abs. 2)."))
        assertTrue(contradictions, contradictions.contains("Dem hält die beklagte Partei entgegen: »Der vereinbarte Kaufpreis betrug " +
            "lediglich EUR 3.900,00.« (Klagebeantwortung (ohne Datum), S. 1, Abs. 4)."))
        assertTrue(contradictions, contradictions.contains("Die beiden Stellen nennen unterschiedliche Angaben (Betrag: 4.500,00 EUR gegenüber 3.900,00 EUR)."))
        assertTrue(contradictions, contradictions.contains("Die beklagte Partei bestreitet dieses Vorbringen: »Die beklagte Partei " +
            "bestreitet, dass das Lastenfahrrad mangelfrei übergeben wurde.«"))
        assertTrue(contradictions, contradictions.contains("Die übrigen Behauptungen: 1 zugestanden."))
        assertTrue(contradictions, contradictions.endsWith(ContradictionMatrix.NOTICE))
        assertFalse(contradictions.contains("[["))
        assertEquals(3, Command03HoloScript.parse(host.displayed.last()).cues.size)

        assertTrue(lane.handle("Mach eine Zeitleiste"))
        val timeline = host.privates.last()
        assertTrue(timeline, timeline.startsWith("In der Zeitleiste der Akte stehen 5 Einträge, vom 03.02.2031 bis 20.03.2031."))
        assertTrue(timeline, timeline.contains("03.02.2031: Behauptung der klagenden Partei zum Thema „Verkauf“ (Klage vom 20.03.2031, S. 1, Abs. 1)."))
        assertTrue(timeline, timeline.contains("20.03.2031: Klage vom 20.03.2031 (Datum des Schriftstücks)."))
        assertTrue(timeline, timeline.contains("dasselbe Datum: 03.02.2031."))
        val timelineCues = Command03HoloScript.parse(host.displayed.last()).cues
        assertEquals(listOf("D3", Command03HoloScript.BOARD), timelineCues.map { it.slot })

        assertTrue(lane.handle("Prüf dieses Zitat: „Die Übergabe fand erst am 24.02.2031 statt, nicht früher.“"))
        assertEquals("Das steht wörtlich so da: „Klagebeantwortung.pdf“, S. 1, Abs. 3.", host.privates.last())
        // The papers of the file were used: nothing was read again, and no model was asked for any of this.
        assertEquals(reads, host.reads)
        assertEquals(3, host.prompts.size)
        assertEquals(listOf("AKTE · anlegen", "AKTE · Zitat prüfen"), host.jobs)
    }

    @Test
    fun contradictionsWithoutAFileBuildItFirst() {
        val host = host(klage, antwort)
        val lane = OwnerCaseFileLane(host)
        assertTrue(lane.handle("Zeig mir die Widersprüche"))
        assertTrue(host.privates.last(), host.privates.last().startsWith(CaseFileReports.CONTRADICTIONS_NEED_FILE))
        assertTrue(lane.answer("Ja"))
        val report = host.privates.last()
        assertTrue(report, report.startsWith("Die Akte ist angelegt: 2 Dokumente, 7 Aussagen"))
        assertTrue(report, report.contains("In der Akte stehen 2 Widersprüche"))
        assertTrue(report, report.endsWith(ContradictionMatrix.NOTICE))
    }

    @Test
    fun withoutTheModelOnTheDeviceNothingIsBuiltButAQuoteIsChecked() {
        val host = host(klage, antwort).apply { model = OwnerAreaDeviceModel.CLOUD_CHOSEN }
        val lane = OwnerCaseFileLane(host)
        assertTrue(lane.handle("Leg eine Akte aus den Dokumenten an"))
        assertEquals(CaseFileBuilder.CLOUD_CHOSEN + " " + CaseFileReports.WITHOUT_MODEL, host.replies.last())
        assertFalse(lane.awaitingAnswer())

        host.model = OwnerAreaDeviceModel.NOT_LOADED
        assertTrue(lane.handle("Leg eine Akte aus den Dokumenten an"))
        assertEquals(CaseFileBuilder.NOT_LOADED + " " + CaseFileReports.WITHOUT_MODEL, host.replies.last())

        assertTrue(lane.handle("Prüf dieses Zitat: „Der vereinbarte Kaufpreis betrug lediglich EUR 3.900,00.“"))
        assertEquals("Das steht wörtlich so da: „Klagebeantwortung.pdf“, S. 1, Abs. 4.", host.privates.last())
        assertTrue(host.prompts.isEmpty())
        assertEquals(3, host.reads)
    }

    @Test
    fun theBrainChangingToTheCloudDuringTheBuildStopsIt() {
        val host = host(klage, antwort)
        host.answers = { OwnerAreaGeneration("", OwnerAreaDeviceJob.CLOUD_REFUSED, false) }
        val lane = OwnerCaseFileLane(host)
        assertTrue(lane.handle("Leg eine Akte aus den Dokumenten an"))
        assertTrue(lane.answer("Ja"))
        assertEquals(CaseFileBuilder.CLOUD_CHOSEN, host.replies.last())
        // No file came of it.
        assertTrue(lane.handle("Zeig mir die Akte"))
        assertTrue(host.privates.last(), host.privates.last().startsWith("Eine Akte gibt es in diesem Gespräch noch nicht."))
    }

    @Test
    fun aModelThatAnswersNothingUsableIsReportedAsSuch() {
        val host = host(klage, antwort)
        // A passage that is not in the paper is refused, also after the two corrections the agent asks for.
        host.answers = { OwnerAreaGeneration(statement("Behauptung", "Erfunden", "Ein Satz, den es nicht gibt, als Probe.",
            "Die beklagte Partei hat alles sofort und vollständig bezahlt.") + "FERTIG", null, true) }
        val lane = OwnerCaseFileLane(host)
        assertTrue(lane.handle("Leg eine Akte aus den Dokumenten an"))
        assertTrue(lane.answer("Ja"))
        assertTrue(host.prompts.any { it.contains("KORREKTUR: Die letzte Antwort war so nicht verwendbar") })
        assertTrue(host.privates.last(), host.privates.last().startsWith("Die Akte ist angelegt (2 Dokumente), aber das Modell hat " +
            "darin keine Aussage gefunden, deren Wortlaut ich bestätigen konnte."))

        // No answer for one paper: the file holds the other, and the report names the piece that was not evaluated.
        val halting = host(klage, antwort)
        halting.answers = { prompt ->
            when {
                prompt.startsWith("AUFGABE: Unten stehen Aussagen") -> OwnerAreaGeneration("KEINE VERBINDUNGEN", null, true)
                prompt.contains("KLAGEBEANTWORTUNG") -> OwnerAreaGeneration("", "TIMEOUT", false)
                else -> scripted(prompt)
            }
        }
        val other = OwnerCaseFileLane(halting)
        assertTrue(other.handle("Leg eine Akte aus den Dokumenten an"))
        assertTrue(other.answer("Ja"))
        val report = halting.privates.last()
        assertTrue(report, report.startsWith("Die Akte ist angelegt: 2 Dokumente, 3 Aussagen mit wörtlich geprüfter Fundstelle. " +
            "Darunter 3 Behauptungen. Einstufung der 3 Behauptungen: 3 unbelegt. Nicht ausgewertet: Klagebeantwortung (ohne Datum), " +
            "S. 1 (das Modell hat dazu nicht geantwortet)."))

        // No answer at all: no file.
        val silent = host(klage, antwort)
        silent.answers = { OwnerAreaGeneration("", "TIMEOUT", false) }
        val third = OwnerCaseFileLane(silent)
        assertTrue(third.handle("Leg eine Akte aus den Dokumenten an"))
        assertTrue(third.answer("Ja"))
        assertEquals("Das Modell auf dem Gerät hat zu keinem Abschnitt der Dokumente geantwortet (TIMEOUT); ich habe die Akte " +
            "nicht angelegt.", silent.replies.last())
        assertTrue(third.handle("Zeig mir die Akte"))
        assertTrue(silent.privates.last(), silent.privates.last().startsWith("Eine Akte gibt es in diesem Gespräch noch nicht."))
    }

    @Test
    fun quoteFoundLooselyNotFoundAndAskedFor() {
        val host = host(klage, antwort)
        val lane = OwnerCaseFileLane(host)
        assertTrue(lane.handle("Prüf dieses Zitat: „der vereinbarte kaufpreis betrug lediglich eur 3.900,00“"))
        val loose = host.privates.last()
        assertTrue(loose, loose.startsWith("Wortgleich steht das so nicht da."))
        assertTrue(loose, loose.contains("Im Schriftstück heißt es: »Der vereinbarte Kaufpreis betrug lediglich EUR 3.900,00«."))

        assertTrue(lane.handle("Steht „Die beklagte Partei hat alles sofort bezahlt“ in der Klage?"))
        assertTrue(host.privates.last(), host.privates.last().startsWith("Das steht so in keinem von den 2 Dokumenten dieser Sitzung"))
        // The second check used the papers read for the first.
        assertEquals(3, host.reads)

        assertTrue(lane.handle("Prüf dieses Zitat"))
        assertEquals(CaseFileReports.WHICH_QUOTE, host.replies.last())
        assertTrue(lane.awaitingAnswer())
        assertTrue(lane.answer("„Außer Streit steht, dass am 3. Februar 2031 ein Kaufvertrag geschlossen wurde.“"))
        assertEquals("Das steht wörtlich so da: „Klagebeantwortung.pdf“, S. 1, Abs. 2.", host.privates.last())

        // A question of its own is no passage: the lane lets it go.
        assertTrue(lane.handle("Prüf dieses Zitat"))
        assertFalse(lane.answer("Wie spät ist es jetzt eigentlich?"))
        assertTrue(lane.handle("Prüf dieses Zitat: ja so da"))
        assertEquals(CaseFileReports.QUOTE_UNUSABLE, host.replies.last())
    }

    @Test
    fun theDatesOfThePapersWithoutAFile() {
        val host = host(klage, antwort, scan)
        val lane = OwnerCaseFileLane(host)
        assertTrue(lane.handle("Mach eine Zeitleiste"))
        val text = host.privates.last()
        assertTrue(text, text.startsWith("Eine Akte gibt es noch nicht – hier sind die Daten, die wörtlich in den 2 Dokumenten " +
            "stehen: 5 Stellen vom 03.02.2031 bis 24.02.2031. 03.02.2031: »Die klagende Partei hat der beklagten Partei am " +
            "3. Februar 2031 ein gebrauchtes Lastenfahrrad verkauft.« („Klage.pdf“, S. 1, Abs. 1)."))
        assertTrue(text, text.contains("„Scan.pdf“ ohne lesbare Seite"))
        assertTrue(host.prompts.isEmpty())
        assertEquals(listOf("D3", Command03HoloScript.BOARD), Command03HoloScript.parse(host.displayed.last()).cues.map { it.slot })
    }

    @Test
    fun aScanIsLeftOutAndSaidWhy() {
        val host = host(klage, scan)
        val lane = OwnerCaseFileLane(host)
        assertTrue(lane.handle("Leg eine Akte aus den Dokumenten an"))
        assertTrue(host.privates.last(), host.privates.last().contains("Nicht dabei: „Scan.pdf“ – es hat keine Textebene (ein Scan), " +
            "und eine Texterkennung hat die App nicht."))
        val only = host(scan)
        val other = OwnerCaseFileLane(only)
        assertTrue(other.handle("Leg eine Akte aus den Dokumenten an"))
        assertTrue(only.privates.last(), only.privates.last().startsWith("Keines der Dokumente dieser Sitzung hat lesbaren Text"))
        assertFalse(other.awaitingAnswer())
    }

    @Test
    fun noAndOtherSentencesEndTheRegistration() {
        val host = host(klage, antwort)
        val lane = OwnerCaseFileLane(host)
        assertTrue(lane.handle("Leg eine Akte aus den Dokumenten an"))
        assertTrue(lane.answer("Nein"))
        assertEquals(CaseFileReports.NOT_BUILT, host.replies.last())
        assertFalse(lane.awaitingAnswer())

        // Through the area switch: another sentence is no answer, the question is dropped and the sentence goes on.
        val lanes = OwnerAreaLanes(listOf(lane))
        assertTrue(lanes.handle("Leg eine Akte aus den Dokumenten an"))
        assertTrue(lane.awaitingAnswer())
        assertFalse(lanes.serve("Wie wird das Wetter morgen?"))
        assertFalse(lane.awaitingAnswer())
        assertTrue(host.jobs.isEmpty())
        assertTrue(lanes.handle("Leg eine Akte aus den Dokumenten an"))
        assertTrue(lanes.serve("Ja"))
        assertEquals(listOf("AKTE · anlegen"), host.jobs)
    }

    @Test
    fun aTurnAnEarlierRouteTookEndsTheQuestionSoALaterYesBuildsNothing() {
        val host = host(klage, antwort)
        val lane = OwnerCaseFileLane(host)
        val lanes = OwnerAreaLanes(listOf(lane))
        // „Stimmt das?“, then the owner's next turn went to an earlier route of the Activity (capabilities, a routine,
        // an incoming message, another lane's question – each shows the turn and so counts it): his following „Ja“
        // belongs to that, not to the registration, and must not start the long build on the device.
        assertTrue(lanes.handle("Leg eine Akte aus den Dokumenten an"))
        assertTrue(lane.awaitingAnswer())
        host.ownerTurn++
        assertFalse(lane.awaitingAnswer())
        assertFalse(lanes.serve("Ja"))
        // The same after a correction was taken, and for the passage of a quote.
        assertTrue(lanes.handle("Leg eine Akte aus den Dokumenten an"))
        assertTrue(lanes.serve("Das erste ist vom 20. März 2031"))
        host.ownerTurn++
        assertFalse(lanes.serve("Ja"))
        assertTrue(lanes.handle("Prüf dieses Zitat"))
        host.ownerTurn++
        assertFalse(lanes.serve("„Außer Streit steht, dass am 3. Februar 2031 ein Kaufvertrag geschlossen wurde.“"))
        // A chat switch and back (the Activity counts both) ends it as well.
        assertTrue(lanes.handle("Leg eine Akte aus den Dokumenten an"))
        host.sessionId = "erfunden-2"
        host.ownerTurn++
        host.sessionId = "erfunden-1"
        host.ownerTurn++
        assertFalse(lanes.serve("Ja"))
        assertTrue(host.jobs.isEmpty())
        assertTrue(host.said.isEmpty())
        // The owner's own next turn is the answer, also across a correction.
        assertTrue(lanes.handle("Leg eine Akte aus den Dokumenten an"))
        assertTrue(lanes.serve("Das erste ist vom 20. März 2031"))
        assertTrue(lanes.serve("Ja"))
        assertEquals(listOf("AKTE · anlegen"), host.jobs)
    }

    @Test
    fun aBareWishNeedsPapersAndNeighboursAreNotTaken() {
        val empty = CaseFileFakeHost()
        val lane = OwnerCaseFileLane(empty)
        assertFalse(lane.accepts("Mach eine Zeitleiste"))
        assertFalse(lane.handle("Mach eine Zeitleiste"))
        assertFalse(lane.accepts("Zeig mir die Widersprüche"))
        assertTrue(lane.accepts("Leg eine Akte aus den Dokumenten an"))
        assertTrue(lane.handle("Leg eine Akte aus den Dokumenten an"))
        assertEquals(CaseFileReports.NO_DOCUMENTS, empty.replies.last())
        assertTrue(empty.jobs.isEmpty())

        val host = host(klage, antwort)
        val withPapers = OwnerCaseFileLane(host)
        listOf("Ruf Anna an", "Schreib Anna auf WhatsApp, dass ich später komme", "Fass mir die Nachrichten zusammen",
            "Schalte den Fernseher ein", "Spiel Akte X auf YouTube", "Navigiere nach Graz", "Öffne das PDF Klage",
            "Fass Seite 2 zusammen", "Wo ist der Eiffelturm?", "Wie wird das Wetter morgen?", "Was steht morgen im Kalender?",
            "Hol den Akt aus JustizOnline und werte ihn aus", "Wo steht mein Auto?")
            .forEach { assertFalse(it, withPapers.accepts(it)) }
        assertTrue(host.accepted.isEmpty())
    }

    @Test
    fun aStopEndsTheBuildAndABusyLaneIsSaid() {
        val host = host(klage, antwort)
        host.answers = { host.stopped = true; throw CancellationException("gestoppt") }
        val lane = OwnerCaseFileLane(host)
        assertTrue(lane.handle("Leg eine Akte aus den Dokumenten an"))
        assertTrue(lane.answer("Ja"))
        assertEquals("Gestoppt – die Akte ist nicht angelegt.", host.replies.last())

        val busy = host(klage, antwort).apply { this.busy = true }
        val other = OwnerCaseFileLane(busy)
        assertTrue(other.handle("Leg eine Akte aus den Dokumenten an"))
        assertTrue(other.answer("Ja"))
        assertEquals("Gerade läuft ein anderer Auftrag; die Akte habe ich nicht angelegt. Versuch es gleich noch einmal.",
            busy.replies.last())
        // The lane is free again: the next wish is taken.
        busy.busy = false
        assertTrue(other.handle("Prüf dieses Zitat: „Der vereinbarte Kaufpreis betrug lediglich EUR 3.900,00.“"))
        assertEquals("Das steht wörtlich so da: „Klagebeantwortung.pdf“, S. 1, Abs. 4.", busy.privates.last())
    }

    @Test
    fun whileTheFileIsBuiltTheLaneSaysSoAndALateReportCarriesNoDisplays() {
        val host = host(klage, antwort).apply { hold = true }
        val lane = OwnerCaseFileLane(host)
        assertTrue(lane.handle("Leg eine Akte aus den Dokumenten an"))
        assertTrue(lane.answer("Ja"))
        assertTrue(lane.handle("Mach eine Zeitleiste"))
        assertEquals(CaseFileReports.BUSY, host.replies.last())
        // The owner went on talking (another turn) before the file was ready.
        host.ownerTurn += 1
        val displayed = host.displayed.size
        host.finish()
        val late = host.privates.last()
        assertTrue(late, late.startsWith(CaseFileReports.LATER + "Die Akte ist angelegt"))
        assertFalse(late.contains("[["))
        assertEquals(displayed, host.displayed.size)
    }

    @Test
    fun anotherConversationDropsTheResultAndTheFile() {
        val host = host(klage, antwort).apply { hold = true }
        val lane = OwnerCaseFileLane(host)
        assertTrue(lane.handle("Leg eine Akte aus den Dokumenten an"))
        assertTrue(lane.answer("Ja"))
        val said = host.privates.size
        host.sessionId = "erfunden-2"
        host.documents = emptyList()
        host.finish()
        assertEquals(said, host.privates.size)
        assertTrue(host.replies.isEmpty())
        assertFalse(lane.accepts("Mach eine Zeitleiste"))
        assertFalse(lane.awaitingAnswer())
    }

    @Test
    fun theLaneIsRegisteredOnceInTheAreaSwitch() {
        val lanes = OwnerAreaRegistry.lanes(CaseFileFakeHost())
        assertEquals(1, lanes.count { it.lane == OwnerIntentLane.CASEFILE })
        assertTrue(lanes.single { it.lane == OwnerIntentLane.CASEFILE } is OwnerCaseFileLane)
    }

    /**
     * While the file is built the lane says that „Stopp“ ends it. The stop button reaches the job through the chat
     * turn's cancellation; the stop word of the hands-free conversation reached only a mission and a desk job. The
     * Activity is no unit under test, so its wiring is read from the source: the job keeps its own mark while it runs,
     * and the stop word ends it when neither a mission nor a desk job took the word.
     */
    @Test
    fun theStopWordOfTheHandsFreeConversationEndsTheJobToo() {
        val activity = listOf(File("src/main/java/at/heinz/deviceai/AgentActivity.kt"),
            File("app/src/main/java/at/heinz/deviceai/AgentActivity.kt")).first { it.isFile }.readText()
        val stopBranch = activity.substringAfter("ContinuousConversationMode.Decision.STOP -> {").substringBefore("}")
        assertTrue(stopBranch, stopBranch.contains("if (!ownerMission.intercept(spoken.trim()) && " +
            "!ownerDocumentDesk.stop(spoken.trim())) stopOwnerAreaDeviceJob()"))
        val job = activity.indexOf("override fun <T> runDeviceJob(")
        val worker = activity.indexOf("localAgentExecutor.execute {", job)
        assertTrue(job in 0 until worker)
        assertTrue(activity.indexOf("ownerAreaDeviceCancellation = token", job) in job until worker)
        assertTrue(activity.indexOf("if (ownerAreaDeviceCancellation === token) ownerAreaDeviceCancellation = null", job) > worker)
        val stop = activity.substringAfter("private fun stopOwnerAreaDeviceJob(): Boolean {").substringBefore("\n    }")
        assertTrue(stop, stop.indexOf("token.cancel()") in 0 until stop.indexOf("cancelLocalRequest("))
    }

    /**
     * With the dialogue course (voice/dialog, on by default) the stop word does not reach the classic branch: it ends
     * the side jobs through stopDialogSideJobs (haltJobs while the dialogue listens on, endConversation when it ends).
     * The area job on the device ends there as well, after a mission and a desk job, as in the classic branch – since
     * the coordinator's decision (Spur-Freigabe 18.12.2026, voice/DialogSideJobStop) only on a classic stop word, not on
     * „Ruhe“ or „Sei still“; this check was adapted to that (DialogSideJobStopTest has the words and counterexamples).
     */
    @Test
    fun theStopWordOfTheDialogueCourseEndsTheJobToo() {
        val activity = listOf(File("src/main/java/at/heinz/deviceai/AgentActivity.kt"),
            File("app/src/main/java/at/heinz/deviceai/AgentActivity.kt")).first { it.isFile }.readText()
        val sideJobs = activity.substringAfter("private fun stopDialogSideJobs(spoken: String) {").substringBefore("\n    }")
        assertTrue(sideJobs, sideJobs.contains("val answered = ownerMission.intercept(word) || ownerDocumentDesk.stop(word)"))
        assertTrue(sideJobs, sideJobs.contains("val area = classic && !answered && stopOwnerAreaDeviceJob()"))
        val halt = activity.substringAfter("override fun haltJobs(spoken: String) {").substringBefore("\n        }")
        assertTrue(halt, halt.contains("stopDialogSideJobs(spoken)"))
        val end = activity.substringAfter("override fun endConversation(spoken: String) {").substringBefore("\n        }")
        assertTrue(end, end.indexOf("stopDialogSideJobs(spoken)") in 0 until end.indexOf("endContinuousConversation("))
    }

    /**
     * The displays of the lane's answers on the real deck: every directive is taken ([Command03HoloDeck.present]) and,
     * once everything is spoken, stands in the deck's snapshot. The snapshots are written for a look at the page in a
     * browser (build/akte-holo/answers.json); the papers are the invented ones of [CaseFixture].
     */
    @Test
    fun theDisplaysOfTheAnswersStandOnTheDeck() {
        val host = host(klage, antwort)
        val lane = OwnerCaseFileLane(host)
        val answers = ArrayList<Pair<String, String>>()
        assertTrue(lane.handle("Leg eine Akte aus den Dokumenten an"))
        answers.add("Einordnung" to host.displayed.last())
        assertTrue(lane.answer("Das erste ist vom 20. März 2031"))
        assertTrue(lane.answer("Ja"))
        answers.add("Akte" to host.displayed.last())
        assertTrue(lane.handle("Zeig mir die Widersprüche"))
        answers.add("Widersprüche" to host.displayed.last())
        assertTrue(lane.handle("Mach eine Zeitleiste"))
        answers.add("Zeitleiste" to host.displayed.last())
        assertTrue(lane.handle("Prüf dieses Zitat: „der vereinbarte kaufpreis betrug lediglich eur 3.900,00“"))
        answers.add("Zitat" to host.displayed.last())
        val dates = host(klage, antwort)
        assertTrue(OwnerCaseFileLane(dates).handle("Mach eine Zeitleiste"))
        answers.add("Daten" to dates.displayed.last())

        val out = JSONArray()
        for ((name, raw) in answers) {
            val parsed = Command03HoloScript.parse(raw)
            val deck = Command03HoloDeck()
            deck.beginTurn(REPLAY_SESSION)
            assertTrue(name, deck.present(REPLAY_SESSION, name, parsed.cues, staged = true))
            deck.revealAll()
            val snapshot = deck.snapshot(REPLAY_SESSION)
            val slots = parsed.cues.map { it.slot }
            assertEquals(name, slots.count { it in Command03HoloScript.SLOTS }, snapshot.getJSONArray("displays").length())
            assertEquals(name, Command03HoloScript.BOARD in slots, !snapshot.isNull("board"))
            assertEquals(name, 0, snapshot.getJSONArray("queue").length())
            assertFalse(name, parsed.text.contains("[["))
            out.put(JSONObject().put("name", name).put("text", parsed.text).put("snapshot", snapshot))
        }
        val file = File("build/akte-holo/answers.json")
        file.parentFile.mkdirs()
        file.writeText(JSONObject().put("session", REPLAY_SESSION).put("answers", out).toString(2))
    }

    private companion object {
        const val REPLAY_SESSION = "12345678-1234-1234-1234-123456789abc"
    }
}

/** The Activity as the lane sees it, without Android: replies are recorded, a job runs at once or when [finish]ed. */
private class CaseFileFakeHost : OwnerAreaHost {
    override var sessionId: String = "erfunden-1"
    override var ownerTurn: Long = 0L
    override val assistantName: String? = "Continuum"
    override val context: Context get() = error("kein Android im Test")

    var documents: List<OwnerAreaDocument> = emptyList()
    var model = OwnerAreaDeviceModel.READY
    var busy = false
    var hold = false
    var stopped = false
    val budget = 6_000
    var answers: (String) -> OwnerAreaGeneration = { OwnerAreaGeneration("KEINE AUSSAGEN", null, true) }

    val accepted = ArrayList<String>()
    val replies = ArrayList<String>()
    val privates = ArrayList<String>()
    val displayed = ArrayList<String>()
    val said = ArrayList<String>()
    val steps = ArrayList<String>()
    val prompts = ArrayList<String>()
    val jobs = ArrayList<String>()
    var reads = 0
    private var pending: (() -> Unit)? = null

    override fun nowMillis(): Long = 0L
    override fun acceptOwnerTurn(request: String) { accepted += request; ownerTurn++ }
    override fun reply(request: String, text: String) { replies += text }
    override fun replyPrivate(request: String, text: String) { privates += text }
    override fun replyPrivateWithDisplays(request: String, text: String) {
        displayed += text
        replyPrivate(request, Command03HoloScript.parse(text).text)
    }
    override fun say(text: String) { said += text }
    override fun activity(line: String) {}
    override fun idle(): Boolean = !busy
    override fun later(action: () -> Unit) { action() }
    override fun afterMillis(millis: Long, action: () -> Unit) { action() }
    override fun internetMode(): InternetAccessMode = InternetAccessMode.OFF
    override fun confirmWeb(call: WebToolRequest, explanation: String?, notGranted: String?,
                            completed: (ApprovedWebResearchSession?) -> Unit) { error("Die Akte geht nie ins Netz") }
    override fun <T> webRead(session: ApprovedWebResearchSession, request: String, label: String, allowedHosts: Set<String>,
                             read: (fetch: (String, String) -> String) -> T, done: (Result<T>) -> Unit) { error("Die Akte geht nie ins Netz") }
    override fun <T> runJob(request: String, label: String, work: () -> T, done: (Result<T>) -> Unit) { error("nicht benutzt") }
    override fun stage(key: String, payload: JSONObject?) { error("nicht benutzt") }
    override fun panel(display: JSONObject?) { error("nicht benutzt") }
    override fun launch(intent: Intent): Boolean = error("Die Akte startet keine App")
    override fun requestPermissions(permissions: Array<String>, done: (Boolean) -> Unit) { error("Die Akte braucht keine Berechtigung") }
    override fun hasPermission(permission: String): Boolean = error("Die Akte braucht keine Berechtigung")

    override fun sessionDocuments(): List<OwnerAreaDocument> = documents
    override fun deviceModel(): OwnerAreaDeviceModel = model

    override fun <T> runDeviceJob(request: String, label: String, work: (OwnerAreaDeviceJob) -> T, done: (Result<T>) -> Unit) {
        jobs += label
        if (busy) {
            done(Result.failure(IllegalStateException("Ein anderer Auftrag läuft bereits")))
            return
        }
        busy = true
        val owner = sessionId
        val run = {
            val result = runCatching { work(Job()) }
            busy = false
            done(when {
                sessionId != owner -> Result.failure(CancellationException("Gespräch gewechselt"))
                stopped -> Result.failure(CancellationException("gestoppt"))
                else -> result
            })
        }
        if (hold) pending = run else run()
    }

    /** Lets the job that waits run to its end. */
    fun finish() {
        val run = pending ?: error("kein Auftrag offen")
        pending = null
        run()
    }

    private inner class Job : OwnerAreaDeviceJob {
        override fun cancelled(): Boolean = stopped
        override fun step(label: String) { steps += label }
        override fun readPage(document: OwnerAreaDocument, page: Int): OwnerAreaPage {
            reads++
            val text = document.keptPage(page) ?: return OwnerAreaPage.Unreadable("nicht vorhanden")
            return if (text.isBlank()) OwnerAreaPage.NoText else OwnerAreaPage.Text(text, fromFile = true)
        }
        override fun promptBudgetBytes(): Int = budget
        override fun generate(prompt: String, maxOutputBytes: Int, deadlineMillis: Long): OwnerAreaGeneration {
            if (stopped) throw CancellationException("gestoppt")
            prompts += prompt
            return answers(prompt)
        }
    }
}
