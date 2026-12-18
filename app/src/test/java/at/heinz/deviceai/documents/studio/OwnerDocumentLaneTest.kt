package at.heinz.deviceai.documents.studio

import android.content.Context
import android.content.Intent
import at.heinz.deviceai.cognitive.ApprovedWebResearchSession
import at.heinz.deviceai.cognitive.InternetAccessMode
import at.heinz.deviceai.cognitive.OwnerChatLine
import at.heinz.deviceai.cognitive.OwnerDeliverable
import at.heinz.deviceai.cognitive.WebToolRequest
import at.heinz.deviceai.lanes.OwnerAreaHost
import at.heinz.deviceai.lanes.OwnerAreaLanes
import at.heinz.deviceai.lanes.OwnerAreaRegistry
import at.heinz.deviceai.localmodel.ClaudeBrainFailure
import at.heinz.deviceai.localmodel.LocalModelThermalGuard
import at.heinz.deviceai.ui.Command03HoloDeck
import at.heinz.deviceai.ui.Command03HoloScript
import at.heinz.deviceai.understanding.OwnerIntentLane
import java.io.File
import java.time.LocalDate
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

/**
 * The document studio's lane with a fake host and a fake device side: what the owner hears, what the stage shows,
 * what goes to the print dialog and what Android's answer makes of it – all without Android.
 */
class OwnerDocumentLaneTest {
    private val day = LocalDate.of(2026, 12, 18)

    private class FakeStudio : StudioDevice {
        var subject: OwnerDeliverable? = null
        val asked = mutableListOf<Boolean>()
        val adopted = mutableListOf<OwnerDeliverable>()
        var ready = true
        var budget = 4_000
        val prompts = mutableListOf<String>()
        var writing: ((StudioWriting) -> Unit)? = null
        val shown = mutableListOf<String>()
        val jobs = mutableListOf<StudioPrintJob>()
        var printed: ((StudioPrintOutcome) -> Unit)? = null

        override fun subject(unpointed: Boolean): OwnerDeliverable? { asked += unpointed; return subject }
        // As in the app: what the studio made is „das“ from now on.
        override fun adopt(result: OwnerDeliverable) { adopted += result; subject = result }
        override fun modelReady(): Boolean = ready
        override fun promptBudgetBytes(): Int = budget
        override fun write(request: String, prompt: String, done: (StudioWriting) -> Unit) { prompts += prompt; writing = done }
        override fun show(request: String, text: String) { shown += text }
        override fun print(job: StudioPrintJob, done: (StudioPrintOutcome) -> Unit) { jobs += job; printed = done }

        /** true: the voice is still speaking the answer – what waits for its end is kept in [speaking]. */
        var voice = false
        val speaking = mutableListOf<() -> Unit>()
        override fun afterSpeech(action: () -> Unit) { if (voice) speaking += action else action() }
        fun spoken() { val waiting = speaking.toList(); speaking.clear(); waiting.forEach { it() } }

        /** The owner chose the cloud brain under „Gehirn“: the same model path writes in the cloud. */
        var cloud = false
        override fun cloudBrain(): Boolean = cloud
    }

    private class FakeHost(private val studio: StudioDevice?) : OwnerAreaHost {
        override var sessionId = "chat-1"
        override var ownerTurn = 1L
        override val assistantName: String? = "Continuum"
        override val context: Context get() = error("kein Android im Test")
        var clock = 10_000L
        var free = true
        val turns = mutableListOf<String>()
        val replies = mutableListOf<String>()
        val said = mutableListOf<String>()
        val log = mutableListOf<String>()
        val jobs = mutableListOf<String>()

        override fun nowMillis(): Long = clock
        override fun acceptOwnerTurn(request: String) { turns += request; ownerTurn++ }
        override fun reply(request: String, text: String) { replies += text }
        override fun say(text: String) { said += text }
        override fun activity(line: String) { log += line }
        override fun idle(): Boolean = free
        override fun later(action: () -> Unit) = action()
        override fun afterMillis(millis: Long, action: () -> Unit) = action()
        override fun internetMode(): InternetAccessMode = error("the studio never goes online")
        override fun confirmWeb(call: WebToolRequest, explanation: String?, notGranted: String?,
                                completed: (ApprovedWebResearchSession?) -> Unit): Unit = error("the studio never goes online")
        override fun <T> webRead(session: ApprovedWebResearchSession, request: String, label: String, allowedHosts: Set<String>,
                                 read: (fetch: (String, String) -> String) -> T, done: (Result<T>) -> Unit): Unit =
            error("the studio never goes online")
        override fun <T> runJob(request: String, label: String, work: () -> T, done: (Result<T>) -> Unit) {
            jobs += label
            done(runCatching(work))
        }
        override fun documentStudio(): StudioDevice? = studio
        override fun stage(key: String, payload: JSONObject?): Unit = error("the studio previews through show()")
        override fun panel(display: JSONObject?): Unit = error("the studio has no standing panel")
        override fun launch(intent: Intent): Boolean = error("the studio starts no other app")
        override fun requestPermissions(permissions: Array<String>, done: (Boolean) -> Unit): Unit = error("no permission is needed")
        override fun hasPermission(permission: String): Boolean = error("no permission is needed")
    }

    private fun lane(host: FakeHost) = OwnerDocumentLane(host, styles = StudioTestSupport::styles, today = { day }, wallClock = { 77L })

    private fun text(shown: String) = Command03HoloScript.parse(shown).text
    private fun slots(shown: String) = Command03HoloScript.parse(shown).cues.map { it.slot }

    private fun reply(text: String) = OwnerDeliverable.ofReply(OwnerChatLine(text, OwnerChatLine.Kind.MODEL_ANSWER), day, 5L)!!

    private val answer = "# Die Eisenbahn\n\nDie erste öffentliche Eisenbahn fuhr mit Dampf. Sie veränderte Handel und Reisen.\n\n" +
        "# Heute\n\n- Schnellzüge verbinden die Städte\n- Güter fahren auf der Schiene"

    private val modelText = "Gern, hier ist der Bericht:\n\n# Anfänge\n\nDie ersten Bahnen fuhren mit Dampf. Sie zogen Wagen über " +
        "Schienen aus Eisen und veränderten das Reisen.\n\n# Ausbau\n\n- Netze wuchsen schnell\n- Städte rückten zusammen\n" +
        "- Der Handel wurde schneller und billiger"

    private val printHint = "Jetzt öffnet sich der Druckdialog: Wähle dort „Als PDF speichern“ und den Ordner – oder einen Drucker."

    // ── The owner's numbers ────────────────────────────────────────────────────────────────────────────────────

    @Test fun theTasksBarChartIsDrawnPreviewedHandedToThePrintDialogAndReported() {
        val studio = FakeStudio()
        val host = FakeHost(studio)
        val lane = lane(host)
        val order = "Mach ein Balkendiagramm: Jänner 3, Februar 5, März 4"
        assertTrue(lane.accepts(order))
        assertTrue(lane.handle(order))
        assertEquals(listOf(order), host.turns)
        assertEquals(listOf("Dokument gestalten"), host.jobs)
        // The answer comes with the preview, not before it.
        assertTrue(host.replies.isEmpty())
        val shown = studio.shown.single()
        assertEquals(listOf("GROSS"), slots(shown))
        assertEquals("Dein Säulendiagramm mit 3 Werten steht auf der Bühne. Bei einer Zeitreihe stehen die Balken aufrecht, " +
            "als Säulen. $printHint", text(shown))
        val job = studio.jobs.single()
        assertEquals("Diagramm 18.12.2026", job.name)
        assertEquals(StudioTemplate.REPORT, job.template)
        assertTrue(job.html.startsWith("<!DOCTYPE html>"))
        // The printer gives the page its asset base; the page names none of its own.
        assertFalse(job.html.contains("<base"))
        assertTrue(job.html.contains("Zahlen: deine Angaben, 18.12.2026"))
        // From now on „speichere das als Word“ means this chart.
        val result = studio.adopted.single()
        assertEquals("Diagramm", result.title)
        assertEquals(listOf("Jänner bis März:\n- Jänner: 3\n- Februar: 5\n- März: 4"), result.paragraphs)
        assertEquals(77L, result.createdAtMillis)
        // Android reports the job as done; that is said as it is.
        studio.printed!!(StudioPrintOutcome.Completed)
        assertEquals(listOf("Erledigt: Android meldet „Diagramm 18.12.2026“ als abgeschlossen – gespeichert oder gedruckt, so " +
            "wie du es im Dialog gewählt hast."), host.said)
        assertTrue(host.log.contains("DOKUMENT · abgeschlossen"))
        assertFalse(lane.awaitingAnswer())
    }

    @Test fun everyPrintOutcomeIsToldAsItIs() {
        fun after(outcome: StudioPrintOutcome): Pair<FakeHost, OwnerDocumentLane> {
            val studio = FakeStudio()
            val host = FakeHost(studio)
            val lane = lane(host)
            lane.handle("Mach eine Tabelle: Wien 12, Graz 7, Linz 5")
            studio.printed!!(outcome)
            return host to lane
        }
        val (pending, _) = after(StudioPrintOutcome.Pending)
        assertTrue(pending.said.single().startsWith("Android hat „Tabelle 18.12.2026“ übernommen, ist damit aber noch nicht fertig."))
        val (failed, _) = after(StudioPrintOutcome.Failed("Kein Platz."))
        assertEquals("Das Speichern oder Drucken von „Tabelle 18.12.2026“ ist fehlgeschlagen: Kein Platz.", failed.said.single())
        val (missing, lane) = after(StudioPrintOutcome.Unavailable("Kein Druckdienst."))
        assertEquals("Den Druckdialog konnte ich nicht öffnen: Kein Druckdienst. Gespeichert ist nichts.", missing.said.single())
        assertFalse(lane.awaitingAnswer())
    }

    @Test fun aClosedDialogIsOfferedAgainAndYesOpensItOnceMore() {
        val studio = FakeStudio()
        val host = FakeHost(studio)
        val lane = lane(host)
        lane.handle("Mach ein Säulendiagramm: Wien 12, Graz 7")
        studio.printed!!(StudioPrintOutcome.Cancelled)
        assertEquals("Der Druckdialog wurde geschlossen, ohne dass etwas gespeichert oder gedruckt wurde. Soll ich ihn noch " +
            "einmal öffnen?", host.said.single())
        assertTrue(lane.awaitingAnswer())
        assertTrue(lane.answer("Ja, noch einmal"))
        assertEquals("Ich öffne den Druckdialog für „Diagramm“.", host.replies.single())
        assertEquals(2, studio.jobs.size)
        assertEquals(studio.jobs[0].html, studio.jobs[1].html)
        studio.printed!!(StudioPrintOutcome.Cancelled)
        assertTrue(lane.answer("Nein"))
        assertEquals("Gut, dann bleibt es bei der Vorschau auf der Bühne – gespeichert ist nichts.", host.replies.last())
        assertEquals(2, studio.jobs.size)
        assertFalse(lane.awaitingAnswer())
    }

    @Test fun thePrintDialogOpensOnlyOnceTheAnswerHasBeenSpoken() {
        // Opened at once, the dialog would pause the app: the voice would stop in mid-sentence, the preview be covered.
        val studio = FakeStudio()
        studio.voice = true
        val host = FakeHost(studio)
        val lane = lane(host)
        lane.handle("Mach ein Balkendiagramm: Jänner 3, Februar 5, März 4")
        assertEquals(1, studio.shown.size)
        assertTrue(studio.jobs.isEmpty())
        studio.spoken()
        assertEquals("Diagramm 18.12.2026", studio.jobs.single().name)
        // „Druck das aus“ and the „ja“ after a closed dialog wait for their short answer as well.
        studio.printed!!(StudioPrintOutcome.Cancelled)
        assertTrue(lane.answer("Ja"))
        assertEquals(1, studio.jobs.size)
        studio.spoken()
        assertEquals(2, studio.jobs.size)
        studio.printed!!(StudioPrintOutcome.Completed)
        lane.handle("Druck das aus")
        assertEquals("Ich öffne den Druckdialog für „Diagramm“.", host.replies.last())
        assertEquals(2, studio.jobs.size)
        studio.spoken()
        assertEquals(3, studio.jobs.size)
    }

    @Test fun aNewOrderOrAnotherChatWhileTheAnswerIsSpokenKeepsTheDialogClosed() {
        val studio = FakeStudio()
        studio.voice = true
        val host = FakeHost(studio)
        val lane = lane(host)
        lane.handle("Mach ein Balkendiagramm: Jänner 3, Februar 5, März 4")
        // The owner already says the next thing – another lane takes it; the dialog must not cover that.
        host.acceptOwnerTurn("Wie wird das Wetter morgen?")
        studio.spoken()
        assertTrue(studio.jobs.isEmpty())
        assertTrue(host.log.contains("DOKUMENT · Druckdialog nicht geöffnet – inzwischen ein neuer Auftrag"))
        assertFalse(lane.awaitingAnswer())
        // „Druck das aus“ still opens it for the document that was made.
        lane.handle("Druck das aus")
        studio.spoken()
        assertEquals("Diagramm 18.12.2026", studio.jobs.single().name)
        // Another chat in between: nothing opens in the new one.
        val moved = FakeStudio()
        moved.voice = true
        val chat = FakeHost(moved)
        lane(chat).handle("Mach eine Tabelle: Wien 12, Graz 7, Linz 5")
        chat.sessionId = "chat-2"
        moved.spoken()
        assertTrue(moved.jobs.isEmpty())
    }

    @Test fun showFirstAndThePdfOnlyOnYes() {
        val studio = FakeStudio()
        val host = FakeHost(studio)
        val lane = lane(host)
        lane.handle("Zeig mir die Zahlen als Diagramm: Wien 1,9; Graz 0,3; Linz 0,2")
        assertEquals("Dein Säulendiagramm mit 3 Werten steht auf der Bühne. Soll ich es dir auch als PDF setzen?", text(studio.shown.single()))
        assertTrue(studio.jobs.isEmpty())
        assertTrue(lane.awaitingAnswer())
        // Something else is no answer; the open question stays until the lanes drop it.
        assertFalse(lane.answer("Wie spät ist es?"))
        assertTrue(lane.answer("Ja"))
        assertEquals(1, studio.jobs.size)
        // A question is answered only within its time.
        val later = FakeStudio()
        val slow = FakeHost(later)
        val other = lane(slow)
        other.handle("Zeig mir die Zahlen als Diagramm: Wien 1,9; Graz 0,3; Linz 0,2")
        slow.clock += OwnerDocumentLane.ANSWER_WINDOW + 1
        assertFalse(other.awaitingAnswer())
        assertFalse(other.answer("Ja"))
        assertTrue(later.jobs.isEmpty())
        // …and only in its own chat.
        val moved = FakeStudio()
        val chat = FakeHost(moved)
        val third = lane(chat)
        third.handle("Zeig mir die Zahlen als Diagramm: Wien 1,9; Graz 0,3; Linz 0,2")
        chat.sessionId = "chat-2"
        assertFalse(third.answer("Ja"))
        assertTrue(moved.jobs.isEmpty())
    }

    @Test fun withoutNumbersTheLaneAsksAndTakesOnlyNumbersAsTheAnswer() {
        val studio = FakeStudio()
        val host = FakeHost(studio)
        val lane = lane(host)
        lane.handle("Mach ein Balkendiagramm")
        assertEquals("Gern. Welche Zahlen sollen in das Balkendiagramm? Sag sie mir zum Beispiel so: „Jänner 3, Februar 5, März 4“ " +
            "– ich nehme nur, was du mir nennst.", host.replies.single())
        assertTrue(studio.shown.isEmpty() && studio.jobs.isEmpty())
        assertTrue(lane.awaitingAnswer())
        assertFalse(lane.answer("Wie spät ist es?"))
        // A new order is no answer: it takes its own route.
        assertFalse(lane.answer("Mach ein Säulendiagramm: Wien 3, Graz 4"))
        assertTrue(lane.answer("Jänner 3, Februar 5 und März 4"))
        assertEquals(listOf("Mach ein Balkendiagramm", "Jänner 3, Februar 5 und März 4"), host.turns)
        assertEquals(listOf("GROSS"), slots(studio.shown.single()))
        assertEquals(1, studio.jobs.size)
        assertFalse(lane.awaitingAnswer())
    }

    @Test fun numbersThatCannotBeReadGetOneMoreTryAndNoEndsIt() {
        val studio = FakeStudio()
        val host = FakeHost(studio)
        val lane = lane(host)
        lane.handle("Mach ein Säulendiagramm: Jänner über 3, Februar 5")
        assertTrue(host.replies.single().startsWith("Die Zahlen konnte ich nicht sicher lesen."))
        assertTrue(lane.answer("Jänner mehr als 3, Februar 5"))
        assertEquals(StudioWords.UNREADABLE_AGAIN, host.replies.last())
        assertFalse(lane.answer("Jänner mehr als 3, Februar 5"))
        assertTrue(lane.answer("Nein"))
        assertEquals("Gut, dann lasse ich das.", host.replies.last())
        assertTrue(studio.shown.isEmpty() && studio.jobs.isEmpty())
        assertFalse(lane.awaitingAnswer())
    }

    @Test fun aQuestionOfTheStudioIsAnsweredOnlyInTheVeryNextTurn() {
        // A turn of the model or of another lane in between: a later sentence or „Ja“ belongs to that one.
        val studio = FakeStudio()
        val host = FakeHost(studio)
        val lane = lane(host)
        lane.handle("Mach mir eine Präsentation")
        assertTrue(lane.awaitingAnswer())
        host.acceptOwnerTurn("Wie wird das Wetter morgen?")
        assertFalse(lane.awaitingAnswer())
        assertFalse(lane.answer("Vulkane"))
        assertTrue(studio.prompts.isEmpty())
        lane.handle("Mach ein Balkendiagramm")
        host.acceptOwnerTurn("Erzähl mir einen Witz")
        assertFalse(lane.answer("Jänner 3, Februar 5"))
        assertTrue(studio.shown.isEmpty())
        lane.handle("Mach ein Säulendiagramm: Wien 12, Graz 7")
        studio.printed!!(StudioPrintOutcome.Cancelled)
        assertTrue(lane.awaitingAnswer())
        host.acceptOwnerTurn("Wie spät ist es?")
        assertFalse(lane.answer("Ja"))
        assertEquals(1, studio.jobs.size)
    }

    @Test fun thinkingAloudOrAnotherLanesOrderIsNoAnswerToTheStudiosQuestion() {
        val studio = FakeStudio()
        val host = FakeHost(studio)
        val lane = lane(host)
        // „Worüber soll die Präsentation sein?“ – no report about „Moment“ or „Alles klar“.
        lane.handle("Mach mir eine Präsentation")
        listOf("Moment", "Warte kurz", "Hm", "Alles klar", "Danke, passt schon").forEach { assertFalse(it, lane.answer(it)) }
        assertTrue(studio.prompts.isEmpty())
        assertTrue(lane.answer("Über Photosynthese"))
        assertEquals(1, studio.prompts.size)
        // „Welche Zahlen …?“ – an order or a question with a number in it is no list that could not be read.
        lane.handle("Mach ein Balkendiagramm")
        listOf("Stell einen Timer auf 5 Minuten", "Wie viel ist 3 mal 4?", "Ruf Anna um 3 an").forEach { assertFalse(it, lane.answer(it)) }
        assertTrue(lane.answer("Nimm drei, fünf und vier"))
        assertEquals(StudioWords.UNREADABLE_AGAIN, host.replies.last())
    }

    @Test fun aChartThatCannotHoldTheNumbersSaysWhy() {
        val studio = FakeStudio()
        val host = FakeHost(studio)
        val order = "Mach ein Balkendiagramm: " + (1..30).joinToString(", ") { "Halle $it ${it + 2}" }
        assertTrue(lane(host).handle(order))
        assertEquals("Das kann ich so nicht setzen: Ein Balkendiagramm fasst höchstens 20 Werte – du hast 30 genannt.", host.replies.single())
        assertTrue(studio.shown.isEmpty() && studio.jobs.isEmpty() && studio.adopted.isEmpty())
    }

    // ── The last result ────────────────────────────────────────────────────────────────────────────────────────

    @Test fun theLastAnswerBecomesADesignedReportThenSlidesAndIsPrintedAgainAsItIs() {
        val studio = FakeStudio()
        studio.subject = reply(answer)
        val host = FakeHost(studio)
        val lane = lane(host)
        lane.handle("Mach daraus ein schönes PDF")
        assertEquals(listOf(false), studio.asked)
        val first = studio.shown.single()
        assertEquals(listOf("TAFEL"), slots(first))
        assertEquals("Ich habe die letzte Antwort als Bericht gesetzt: „Die Eisenbahn“. Die Gliederung steht auf der Tafel. $printHint", text(first))
        assertEquals(StudioTemplate.REPORT, studio.jobs.single().template)
        assertEquals("Die Eisenbahn", studio.adopted.single().title)
        // „als Präsentation“ starts again from the same blocks.
        lane.handle("Mach daraus eine Präsentation")
        assertEquals("Ich habe das Dokument als Präsentation mit 3 Folien gesetzt: „Die Eisenbahn“. Die Gliederung steht auf der Tafel. " +
            printHint, text(studio.shown[1]))
        assertEquals(StudioTemplate.PRESENTATION, studio.jobs[1].template)
        assertEquals("Die Eisenbahn 18.12.2026", studio.jobs[1].name)
        // „Druck das aus“ on the studio's own document: the same page once more, not a new one.
        lane.handle("Druck das aus")
        assertEquals("Ich öffne den Druckdialog für „Die Eisenbahn“.", host.replies.single())
        assertEquals(3, studio.jobs.size)
        assertEquals(studio.jobs[1].html, studio.jobs[2].html)
        assertEquals(2, studio.shown.size)
    }

    @Test fun anAnswerOfTheChatIsPrintedAsADesignedReport() {
        val studio = FakeStudio()
        studio.subject = reply(answer)
        val host = FakeHost(studio)
        lane(host).handle("Druck das aus")
        assertEquals(StudioTemplate.REPORT, studio.jobs.single().template)
        assertTrue(studio.jobs.single().html.contains("Die Eisenbahn"))
    }

    @Test fun withNothingToPointAtTheLaneSaysSoOrAsksForTheTopic() {
        val studio = FakeStudio()
        val host = FakeHost(studio)
        val lane = lane(host)
        lane.handle("Mach daraus ein schönes PDF")
        assertEquals(StudioWords.NOTHING, host.replies.single())
        assertFalse(lane.awaitingAnswer())
        lane.handle("Mach mir eine Präsentation")
        assertEquals(listOf(false, true), studio.asked)
        assertEquals("Gern – worüber soll die Präsentation sein? Nenn mir das Thema, zum Beispiel „über die Geschichte der Eisenbahn“.",
            host.replies.last())
        assertTrue(lane.awaitingAnswer())
        assertFalse(lane.answer("Ruf Anna an"))
        assertTrue(lane.answer("Über Photosynthese"))
        assertEquals("Ich schreibe eine Präsentation über „Photosynthese“ mit dem Sprachmodell auf dem Gerät – das dauert bis zu " +
            "zwei Minuten. Mit „Stopp“ brichst du ab.", host.replies.last())
        assertTrue(studio.prompts.single().startsWith("Schreibe auf Deutsch den Text für die Folien einer Präsentation über: Photosynthese"))
    }

    @Test fun anUnpointedOrderTakesTheResultThatIsThere() {
        val studio = FakeStudio()
        studio.subject = reply(answer)
        val host = FakeHost(studio)
        lane(host).handle("Mach mir eine Präsentation")
        assertEquals(listOf(true), studio.asked)
        assertEquals(StudioTemplate.PRESENTATION, studio.jobs.single().template)
        assertTrue(text(studio.shown.single()).startsWith("Ich habe die letzte Antwort als Präsentation mit 3 Folien gesetzt"))
    }

    @Test fun aChartFromTheNumbersOfTheLastAnswerAndNoneFromRunningText() {
        val studio = FakeStudio()
        studio.subject = reply("So verteilt sich der Verbrauch:\n\n- Jänner: 3 kWh\n- Februar: 5 kWh\n- März: 4 kWh")
        val host = FakeHost(studio)
        val lane = lane(host)
        lane.handle("Mach daraus ein Diagramm")
        assertEquals(listOf("GROSS"), slots(studio.shown.single()))
        assertTrue(studio.jobs.single().html.contains("Zahlen: aus der letzten Antwort im Gespräch, 18.12.2026"))
        // Running text holds no list: the lane asks for the numbers instead of inventing any.
        val prose = FakeStudio()
        prose.subject = reply("Die erste Eisenbahn fuhr 1825 in England. Sie zog 38 Wagen mit Kohle und Menschen.")
        val asked = FakeHost(prose)
        val other = lane(asked)
        other.handle("Mach daraus ein Diagramm")
        assertEquals(StudioWords.NO_NUMBERS, asked.replies.single())
        assertTrue(prose.shown.isEmpty())
        assertTrue(other.answer("Jänner 3, Februar 5"))
        assertTrue(prose.jobs.single().html.contains("Zahlen: deine Angaben, 18.12.2026"))
    }

    // ── A text the model writes ────────────────────────────────────────────────────────────────────────────────

    @Test fun theModelsTextBecomesADraftOnTheStageAndInThePrintDialog() {
        val studio = FakeStudio()
        val host = FakeHost(studio)
        val lane = lane(host)
        lane.handle("Mach mir einen Bericht über die Geschichte der Eisenbahn")
        assertEquals("Ich schreibe einen Bericht über „die Geschichte der Eisenbahn“ mit dem Sprachmodell auf dem Gerät – das " +
            "dauert bis zu zwei Minuten. Mit „Stopp“ brichst du ab.", host.replies.single())
        assertTrue(studio.prompts.single().contains("über: die Geschichte der Eisenbahn"))
        assertTrue(studio.shown.isEmpty())
        studio.writing!!(StudioWriting(modelText, null, true, StudioWriting.End.FINISHED))
        val shown = studio.shown.single()
        assertEquals(listOf("TAFEL"), slots(shown))
        assertEquals("Der Bericht „Geschichte der Eisenbahn“ ist fertig – ein Entwurf vom Sprachmodell auf dem Gerät, bitte vor " +
            "der Verwendung prüfen. Die Gliederung steht auf der Tafel. $printHint", text(shown))
        val html = studio.jobs.single().html
        assertTrue(html.contains("Entwurf, geschrieben vom Sprachmodell auf dem Gerät"))
        assertFalse(html.contains("Gern, hier ist"))
        assertEquals("Geschichte der Eisenbahn", studio.adopted.single().title)
    }

    @Test fun withTheCloudBrainTheDraftNamesItAndNeverTheModelOnTheDevice() {
        val studio = FakeStudio()
        studio.cloud = true
        val host = FakeHost(studio)
        lane(host).handle("Mach mir einen Bericht über die Geschichte der Eisenbahn")
        assertEquals("Ich schreibe einen Bericht über „die Geschichte der Eisenbahn“ mit dem Cloud-Gehirn – das dauert bis zu " +
            "zwei Minuten. Mit „Stopp“ brichst du ab.", host.replies.single())
        assertTrue(host.log.contains("DOKUMENT · Bericht · Cloud-Gehirn schreibt"))
        studio.writing!!(StudioWriting(modelText, null, true, StudioWriting.End.FINISHED))
        assertEquals("Der Bericht „Geschichte der Eisenbahn“ ist fertig – ein Entwurf vom Cloud-Gehirn, bitte vor der Verwendung " +
            "prüfen. Die Gliederung steht auf der Tafel. $printHint", text(studio.shown.single()))
        val html = studio.jobs.single().html
        assertTrue(html.contains("Entwurf, geschrieben vom Cloud-Gehirn · vor der Verwendung prüfen"))
        assertFalse(html.contains("auf dem Gerät"))
        // „Speichere das als Word“ takes the same note along.
        assertEquals("Entwurf, geschrieben vom Cloud-Gehirn · vor der Verwendung prüfen", studio.adopted.single().note)
        // A failure of the cloud brain is told with its sentence, not with its code.
        val failing = FakeStudio()
        failing.cloud = true
        val offline = FakeHost(failing)
        lane(offline).handle("Mach mir einen Bericht über Vulkane")
        failing.writing!!(StudioWriting("", ClaudeBrainFailure.OFFLINE, false, StudioWriting.End.FINISHED))
        assertEquals(ClaudeBrainFailure.ownerMessage(ClaudeBrainFailure.OFFLINE) + " Es wurde kein Dokument erstellt.", offline.said.single())
        assertFalse(offline.said.single().contains("CLAUDE_"))
        // Not ready, or a topic too long for it: the cloud brain is named there as well.
        val off = FakeStudio()
        off.cloud = true
        off.ready = false
        val idle = FakeHost(off)
        lane(idle).handle("Mach mir einen Bericht über Vulkane")
        assertEquals("Für einen Bericht über „Vulkane“ brauche ich das Cloud-Gehirn, und es ist gerade nicht bereit. Diagramme " +
            "und Tabellen aus deinen Zahlen gehen auch ohne Modell.", idle.replies.single())
        val small = FakeStudio()
        small.cloud = true
        small.budget = 10
        val tight = FakeHost(small)
        lane(tight).handle("Mach mir einen Bericht über Vulkane")
        assertEquals("Das kann ich so nicht setzen: Das Thema ist für das Cloud-Gehirn zu lang.", tight.replies.single())
    }

    @Test fun aStoppedFailedEmptyOrMovedWritingMakesNoDocument() {
        fun run(writing: StudioWriting, change: (FakeHost) -> Unit = {}): Pair<FakeHost, FakeStudio> {
            val studio = FakeStudio()
            val host = FakeHost(studio)
            lane(host).handle("Schreib mir einen kurzen Bericht über Vulkane")
            change(host)
            studio.writing!!(writing)
            assertTrue(studio.shown.isEmpty() && studio.jobs.isEmpty() && studio.adopted.isEmpty())
            return host to studio
        }
        assertEquals(listOf(StudioWords.STOPPED), run(StudioWriting("", null, false, StudioWriting.End.STOPPED)).first.said)
        assertEquals(listOf(LocalModelThermalGuard.ownerMessage(LocalModelThermalGuard.STOPPED_THERMAL) + " Es wurde kein Dokument erstellt."),
            run(StudioWriting("", LocalModelThermalGuard.STOPPED_THERMAL, false, StudioWriting.End.FINISHED)).first.said)
        assertEquals(listOf(StudioWords.TOO_LITTLE), run(StudioWriting("Gern!\n\nVulkane sind Berge.", null, true, StudioWriting.End.FINISHED)).first.said)
        // The work lane was taken in between: the model was never asked, and that is what is said.
        assertEquals(listOf(StudioWords.BUSY), run(StudioWriting("", "Ein anderer Auftrag läuft bereits", false, StudioWriting.End.FINISHED)).first.said)
        assertTrue(run(StudioWriting(modelText, null, true, StudioWriting.End.SESSION_CHANGED)).first.said.isEmpty())
        assertTrue(run(StudioWriting(modelText, null, true, StudioWriting.End.FINISHED)) { it.sessionId = "chat-2" }.first.said.isEmpty())
    }

    @Test fun withoutAModelOrWithATooLongTopicNothingIsWritten() {
        val studio = FakeStudio()
        studio.ready = false
        val host = FakeHost(studio)
        lane(host).handle("Mach mir einen Bericht über Vulkane")
        assertTrue(host.replies.single().startsWith("Für einen Bericht über „Vulkane“ brauche ich das Sprachmodell, und im Moment ist keines geladen."))
        assertTrue(studio.prompts.isEmpty())
        val small = FakeStudio()
        small.budget = 10
        val tight = FakeHost(small)
        lane(tight).handle("Mach mir einen Bericht über Vulkane")
        assertEquals("Das kann ich so nicht setzen: Das Thema ist für das Sprachmodell auf dem Gerät zu lang.", tight.replies.single())
        assertTrue(small.prompts.isEmpty())
    }

    // ── The lane among the others ──────────────────────────────────────────────────────────────────────────────

    @Test fun withoutTheStudioOrWhileBusyTheLaneSaysSo() {
        val none = FakeHost(null)
        assertTrue(lane(none).handle("Mach ein Balkendiagramm: Jänner 3, Februar 5"))
        assertEquals(StudioWords.NO_STUDIO, none.replies.single())
        val studio = FakeStudio()
        val busy = FakeHost(studio)
        busy.free = false
        assertTrue(lane(busy).handle("Mach ein Balkendiagramm: Jänner 3, Februar 5"))
        assertEquals(StudioWords.BUSY, busy.replies.single())
        assertTrue(studio.jobs.isEmpty())
    }

    @Test fun whatTheRecogniserAcceptsTheLaneHandlesAndNothingElse() {
        val sentences = listOf("Mach ein Balkendiagramm: Jänner 3, Februar 5", "Mach daraus ein schönes PDF", "Druck das aus",
            "Mach mir einen Bericht über Vulkane", "Speichere das als PDF", "Mach mir daraus ein PDF", "Ruf Anna an",
            "Wie wird das Wetter morgen?", "Was ist ein Balkendiagramm?")
        sentences.forEach { sentence ->
            val host = FakeHost(FakeStudio())
            val lane = lane(host)
            assertEquals(sentence, lane.accepts(sentence), lane.handle(sentence))
            if (!lane.accepts(sentence)) assertTrue(sentence, host.turns.isEmpty() && host.replies.isEmpty())
        }
    }

    @Test fun theRegistryCarriesTheLaneAndTheLanesRouteToIt() {
        val studio = FakeStudio()
        val host = FakeHost(studio)
        val lanes = OwnerAreaLanes(OwnerAreaRegistry.lanes(host))
        assertTrue(OwnerIntentLane.DOCUMENT in lanes.lanes)
        assertEquals(OwnerIntentLane.DOCUMENT, lanes.winner("Mach ein Balkendiagramm: Jänner 3, Februar 5, März 4"))
        assertNull(lanes.winner("Speichere das als PDF"))
        assertNull(lanes.winner("Fass mir die Nachrichten zusammen"))
        // The registered lane reads its sheets from the app's assets; without Android that fails – and is said so.
        assertTrue(lanes.handle("Mach ein Balkendiagramm: Jänner 3, Februar 5, März 4"))
        assertEquals(listOf("Das Dokument ließ sich nicht gestalten (kein Android im Test). Es wurde nichts gespeichert."), host.said)
        assertTrue(studio.jobs.isEmpty() && studio.adopted.isEmpty())
    }

    @Test fun anOpenQuestionIsServedFirstAndDroppedByAnotherSentence() {
        val studio = FakeStudio()
        val host = FakeHost(studio)
        val lanes = OwnerAreaLanes(listOf(lane(host)))
        assertTrue(lanes.handle("Mach ein Balkendiagramm"))
        assertTrue(lanes.serve("Jänner 3, Februar 5"))
        assertEquals(1, studio.jobs.size)
        assertTrue(lanes.handle("Mach ein Balkendiagramm"))
        assertFalse(lanes.serve("Wie spät ist es?"))
        assertFalse(lanes.serve("Jänner 3, Februar 5"))
        assertEquals(1, studio.jobs.size)
    }

    // ── Pages for the desk ─────────────────────────────────────────────────────────────────────────────────────

    /**
     * The pages exactly as the lane hands them to the print dialog, written to the build directory so that they can
     * be printed to PDF on the desk (`proben-drucken.js`) and looked at. The copy only gains the asset base that the
     * printer gives the page on the phone. Beside each page: the stage's snapshot after the preview, as the holo deck
     * holds it once everything is shown (`<name>.stage.json`), for a look at the real stage page.
     */
    @Test fun theLanesPagesAreWrittenForPrintingOnTheDesk() {
        val base = "file://" + StudioTestSupport.studioAssets.toURI().rawPath.let { if (it.endsWith("/")) it else "$it/" }
        assumeTrue(Regex("file:///[A-Za-z0-9/._~%-]{1,400}/").matches(base))
        val output = File(StudioTestSupport.assets.absoluteFile.parentFile!!.parentFile!!.parentFile!!, "build/continuum-documents-anschluss")
        output.mkdirs()
        fun made(name: String, order: String, subject: OwnerDeliverable? = null, model: String? = null) {
            val studio = FakeStudio()
            studio.subject = subject
            val host = FakeHost(studio)
            lane(host).handle(order)
            model?.let { studio.writing!!(StudioWriting(it, null, true, StudioWriting.End.FINISHED)) }
            val html = studio.jobs.single().html.replaceFirst("</title>\n", "</title>\n<base href=\"$base\"/>\n")
            StudioTestSupport.parse(html)
            File(output, "$name.html").writeText(html, Charsets.UTF_8)
            // The preview as AgentActivity hands it to the deck; without a voice everything is shown at once.
            val script = Command03HoloScript.parse(studio.shown.single())
            val deck = Command03HoloDeck()
            deck.beginTurn("probe")
            val cues = script.cues.ifEmpty { Command03HoloScript.auto(script.text) }
            assertTrue(deck.present("probe", order, cues, staged = false, finished = true))
            File(output, "$name.stage.json").writeText(JSONObject().put("order", order).put("said", script.text)
                .put("holo", deck.snapshot("probe")).toString(2), Charsets.UTF_8)
        }
        made("1-balken-monate", "Mach ein Balkendiagramm: Jänner 3, Februar 5, März 4")
        made("2-diagramm-und-tabelle", "Mach ein Diagramm und eine Tabelle mit dem Titel Musterwerte: 2019 4,5; 2020 5,1; 2021 5,8; 2022 6,2")
        made("3-anteile", "Mach ein Kreisdiagramm mit dem Titel Musterhaushalt: Miete 800, Essen 300, Freizeit 150 in Euro")
        made("4-praesentation-saeulen", "Mach eine Präsentation mit einem Säulendiagramm: Q1 3, Q2 5, Q3 4, Q4 6")
        made("5-antwort-als-bericht", "Mach daraus ein schönes PDF", reply(answer))
        made("6-antwort-als-praesentation", "Mach aus der letzten Antwort eine Präsentation", reply(answer))
        made("7-modell-bericht", "Mach mir einen Bericht über die Geschichte der Eisenbahn", model = modelText)
        made("8-tabelle", "Erstelle eine Tabelle mit den Werten Wien 12, Graz 7 und Linz 5")
        made("9-dreissig-werte", "Mach ein Liniendiagramm: " + (1..30).joinToString("; ") { (it * 7 % 23 + 3).toString() })
        made("10-zehn-hallen", "Erstelle eine Tabelle mit den Werten " + (1..10).joinToString(", ") { "Halle $it ${it * 10}" })
        assertEquals(10, output.list()!!.count { it.endsWith(".html") })
        assertEquals(10, output.list()!!.count { it.endsWith(".stage.json") })
    }
}
