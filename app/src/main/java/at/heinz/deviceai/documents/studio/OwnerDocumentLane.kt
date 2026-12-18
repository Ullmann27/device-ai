package at.heinz.deviceai.documents.studio

import at.heinz.deviceai.briefing.ContinuumNextSteps
import at.heinz.deviceai.cognitive.OwnerAppLookupIntent
import at.heinz.deviceai.cognitive.OwnerDeliverable
import at.heinz.deviceai.lanes.OwnerAreaHost
import at.heinz.deviceai.lanes.OwnerAreaLane
import at.heinz.deviceai.understanding.OwnerIntentLane
import java.time.LocalDate
import java.util.Locale

/**
 * The document studio's lane (DOCUMENT) before the model:
 * - „Mach ein Balkendiagramm: Jänner 3, Februar 5, März 4“ – the owner's numbers as chart and/or table;
 * - „Mach daraus ein schönes PDF“, „Mach aus der letzten Antwort eine Präsentation“, „Druck das aus“ – the chat's last
 *   result as a designed document;
 * - „Mach mir einen Bericht über …“ – the language model on the device writes the text, the way the document desk
 *   writes its summaries; the studio sets it.
 *
 * Every document is rendered with [StudioHtmlRenderer] (templates Bericht, Präsentation, Projektmappe), previewed on
 * the stage (holo-deck displays and board) and handed to Android's print dialog, where the owner chooses „Als PDF
 * speichern“ with the folder, or a printer. Nothing is saved without that choice; what Android reports afterwards is
 * said as it is. The designed result becomes what „speichere das als Word“ and „schick das per Mail“ refer to.
 *
 * The recogniser is [StudioWishes]: the plain file orders of the work tools („Speichere das als PDF“, „Mach mir daraus
 * ein PDF“) stay theirs.
 */
internal class OwnerDocumentLane(
    private val host: OwnerAreaHost,
    private val studioOf: () -> StudioDevice? = { host.documentStudio() },
    private val styles: (StudioTemplate) -> StudioStyles = { template ->
        StudioStyles.load(template) { path -> host.context.assets.open(path).use { it.readBytes().toString(Charsets.UTF_8) } }
    },
    private val today: () -> LocalDate = LocalDate::now,
    private val wallClock: () -> Long = System::currentTimeMillis
) : OwnerAreaLane {
    override val lane: OwnerIntentLane = OwnerIntentLane.DOCUMENT

    /** A document this lane made in this chat: what „druck das aus“ and „als Präsentation“ start from again. */
    private class Made(val session: String, val composition: StudioComposition, val deliverable: OwnerDeliverable?,
                       val html: String, val name: String)

    /**
     * An open question. [turn] is the owner's turn it was asked in ([OwnerAreaHost.ownerTurn], read once that turn was
     * accepted): only the very next turn answers it. After a turn of the model or of another lane a „Ja“ or a sentence
     * belongs to that one, as in the lanes Zuhause, Handy and Medien.
     */
    private sealed interface Question {
        val session: String
        val turn: Long
        val asked: Long

        class Data(override val session: String, override val turn: Long, override val asked: Long, val wish: StudioWish.Figures,
                   val tries: Int = 0) : Question
        class Topic(override val session: String, override val turn: Long, override val asked: Long, val template: StudioTemplate,
                    val title: String?) : Question
        class Print(override val session: String, override val turn: Long, override val asked: Long, val made: Made) : Question
    }

    private var last: Made? = null
    private var question: Question? = null

    override fun accepts(request: String): Boolean = StudioWishes.parse(request, host.assistantName) != null

    override fun handle(request: String): Boolean {
        val wish = StudioWishes.parse(request, host.assistantName) ?: return false
        val studio = studioOf()
        // What „das“ means is read before the owner's sentence becomes the chat's last line.
        val subject = (wish as? StudioWish.FromLast)?.let { studio?.subject(unpointed = !it.pointed) }
        host.acceptOwnerTurn(request)
        question = null
        if (studio == null) { host.reply(request, StudioWords.NO_STUDIO); return true }
        if (!host.idle()) { host.reply(request, StudioWords.BUSY); return true }
        when (wish) {
            is StudioWish.Figures -> figures(request, studio, wish)
            is StudioWish.FromLast -> fromLast(request, studio, wish, subject)
            is StudioWish.Written -> written(request, studio, wish)
        }
        return true
    }

    override fun awaitingAnswer(): Boolean = question?.let {
        it.session == host.sessionId && it.turn == host.ownerTurn && host.nowMillis() - it.asked in 0..ANSWER_WINDOW
    } == true

    override fun answer(request: String): Boolean {
        val open = question ?: return false
        if (!awaitingAnswer()) { question = null; return false }
        val studio = studioOf() ?: return false
        val name = host.assistantName
        // A new order – of this lane or another – is not an answer; it takes its own route.
        if (StudioWishes.parse(request, name) != null) return false
        val text = OwnerAppLookupIntent.stripAddress(request.trim(), name).trim()
        return when (open) {
            is Question.Data -> answerData(request, studio, open, text)
            is Question.Topic -> answerTopic(request, studio, open, text)
            is Question.Print -> answerPrint(request, studio, open, text)
        }
    }

    override fun reset() { question = null }

    // ── The owner's numbers ────────────────────────────────────────────────────────────────────────────────────

    private fun figures(request: String, studio: StudioDevice, wish: StudioWish.Figures) {
        val data = wish.data
        if (data == null) {
            question = Question.Data(host.sessionId, host.ownerTurn, host.nowMillis(), wish)
            host.reply(request, if (wish.unreadable) StudioWords.unreadable() else StudioWords.askData(wish))
            return
        }
        compose(request, studio, StudioCompose.figures(wish, data, today(), StudioWords.ORIGIN_OWNER), wish.show) { made, _ ->
            StudioWords.figuresMade(wish, made, wish.show)
        }
    }

    private fun answerData(request: String, studio: StudioDevice, open: Question.Data, text: String): Boolean {
        val name = host.assistantName
        if (ContinuumNextSteps.isNo(text, name)) {
            host.acceptOwnerTurn(request)
            question = null
            host.reply(request, StudioWords.LEFT)
            return true
        }
        val data = StudioDataReader.read(text)
        if (data == null) {
            // Numbers that cannot be read get one more try with the example; anything else is not an answer – nor is a
            // question, „Moment“ or another lane's order that holds a number („Stell einen Timer auf 5 Minuten“).
            if (!looksLikeNumbers(text) || open.tries >= 1 || StudioWishes.otherTurn(text)) return false
            host.acceptOwnerTurn(request)
            question = Question.Data(open.session, host.ownerTurn, host.nowMillis(), open.wish, open.tries + 1)
            host.reply(request, StudioWords.UNREADABLE_AGAIN)
            return true
        }
        host.acceptOwnerTurn(request)
        question = null
        if (!host.idle()) { host.reply(request, StudioWords.BUSY); return true }
        val wish = open.wish.copy(data = data, unreadable = false)
        compose(request, studio, StudioCompose.figures(wish, data, today(), StudioWords.ORIGIN_OWNER), wish.show) { made, _ ->
            StudioWords.figuresMade(wish, made, wish.show)
        }
        return true
    }

    private fun looksLikeNumbers(text: String): Boolean = text.length <= StudioWishes.MAX_UTTERANCE &&
        (text.any { it.isDigit() } || Regex("\\p{L}+").findAll(text).count { StudioNumberWords.value(it.value) != null } >= 2)

    // ── The last result ────────────────────────────────────────────────────────────────────────────────────────

    private fun fromLast(request: String, studio: StudioDevice, wish: StudioWish.FromLast, subject: OwnerDeliverable?) {
        if (subject == null) {
            if (wish.pointed) { host.reply(request, StudioWords.NOTHING); return }
            question = Question.Topic(host.sessionId, host.ownerTurn, host.nowMillis(), wish.template, wish.title)
            host.reply(request, StudioWords.askTopic(wish.template))
            return
        }
        val mine = last?.takeIf { it.session == host.sessionId && it.deliverable != null && it.deliverable === subject }
        if (wish.chart != null || wish.table) {
            val data = mine?.composition?.data ?: StudioCompose.dataOf(subject)
            val title = wish.title ?: subject.title.takeUnless { it == StudioCompose.GENERIC_TITLE }
            val figures = StudioWish.Figures(wish.chart, wish.table, data, title, wish.template, wish.show, wish.print)
            if (data == null) {
                question = Question.Data(host.sessionId, host.ownerTurn, host.nowMillis(), figures)
                host.reply(request, StudioWords.NO_NUMBERS)
                return
            }
            val origin = if (mine != null) StudioWords.ORIGIN_OWNER else StudioWords.ORIGIN_ANSWER
            compose(request, studio, StudioCompose.figures(figures, data, today(), origin), wish.show) { made, _ ->
                StudioWords.figuresMade(figures, made, wish.show)
            }
            return
        }
        // „Druck das aus“ on a document of this lane: the same document, as it is.
        if (wish.print && mine != null && wish.title == null) {
            host.reply(request, StudioWords.printing(mine.composition.document.title))
            printAfterSpeech(studio, mine)
            return
        }
        val composition = if (mine != null) StudioCompose.retemplate(mine.composition, wish.template, wish.title)
            else StudioCompose.fromResult(subject, wish.template, wish.title)
        val source = StudioWords.source(subject, mine != null)
        compose(request, studio, StudioComposed.Made(composition), wish.show) { made, slides ->
            StudioWords.resultMade(source, made, slides, wish.show)
        }
    }

    private fun answerTopic(request: String, studio: StudioDevice, open: Question.Topic, text: String): Boolean {
        val name = host.assistantName
        if (ContinuumNextSteps.isNo(text, name)) {
            host.acceptOwnerTurn(request)
            question = null
            host.reply(request, StudioWords.LEFT)
            return true
        }
        val topic = StudioWishes.topicAnswer(text, name) ?: return false
        host.acceptOwnerTurn(request)
        question = null
        if (!host.idle()) { host.reply(request, StudioWords.BUSY); return true }
        written(request, studio, StudioWish.Written(open.template, topic, open.title))
        return true
    }

    // ── A text the model writes ────────────────────────────────────────────────────────────────────────────────

    private fun written(request: String, studio: StudioDevice, wish: StudioWish.Written) {
        // With „Gehirn: Claude“ the same model path writes in the cloud: then the cloud brain is named, in the answer
        // and in the document, never the model on the device.
        val cloud = studio.cloudBrain()
        if (!studio.modelReady()) { host.reply(request, StudioWords.noModel(wish, cloud)); return }
        val prompt = StudioCompose.prompt(wish)
        if (prompt.toByteArray(Charsets.UTF_8).size > studio.promptBudgetBytes()) {
            host.reply(request, StudioWords.impossible(StudioWords.topicTooLong(cloud)))
            return
        }
        val session = host.sessionId
        host.reply(request, StudioWords.writing(wish, cloud))
        host.activity("DOKUMENT · ${wish.template.label} · ${if (cloud) "Cloud-Gehirn" else "Sprachmodell"} schreibt")
        studio.write(request, prompt) { writing ->
            if (host.sessionId != session || writing.end == StudioWriting.End.SESSION_CHANGED) return@write
            if (writing.end == StudioWriting.End.STOPPED) { host.say(StudioWords.STOPPED); return@write }
            writing.failure?.let { host.say(StudioWords.modelFailed(it)); return@write }
            val markup = StudioCompose.accept(writing.text, writing.complete)
            val made = markup?.let { StudioCompose.written(wish, it, today(), writing.complete, cloud) }
            if (made == null) { host.say(StudioWords.TOO_LITTLE); return@write }
            compose(request, studio, StudioComposed.Made(made), show = false) { composition, slides ->
                StudioWords.writtenMade(wish, composition, slides, writing.complete, cloud)
            }
        }
    }

    // ── Render, preview, print ─────────────────────────────────────────────────────────────────────────────────

    /**
     * Renders [composed] on the work lane, previews it on the stage with the answer [say] gives, makes it the chat's
     * result and – unless the owner only wanted to see it ([show]) – opens the print dialog once the answer has been
     * spoken.
     */
    private fun compose(request: String, studio: StudioDevice, composed: StudioComposed, show: Boolean,
                        say: (StudioComposition, Int?) -> String) {
        val made = when (composed) {
            is StudioComposed.Impossible -> { host.reply(request, StudioWords.impossible(composed.reason)); return }
            is StudioComposed.Made -> composed.composition
        }
        val session = host.sessionId
        val template = made.document.template
        host.activity("DOKUMENT · ${template.label} gestalten")
        host.runJob(request, "Dokument gestalten", work = { StudioHtmlRenderer.render(made.document, styles(template)) }) { result ->
            if (host.sessionId != session) return@runJob
            val render = result.getOrElse { error -> host.say(StudioWords.failed(error)); return@runJob }
            when (render) {
                is StudioRender.Refused -> host.say(StudioWords.refused(render.problems))
                is StudioRender.Page -> {
                    val deliverable = StudioCompose.deliverable(made, wallClock())
                    deliverable?.let(studio::adopt)
                    val kept = Made(session, made, deliverable, render.html, StudioCompose.jobName(made.document.title, made.document.date))
                    last = kept
                    host.activity("DOKUMENT · ${template.label} · Vorschau auf der Bühne")
                    studio.show(request, (made.stage + say(made, render.slides)).joinToString("\n"))
                    if (show) question = Question.Print(session, host.ownerTurn, host.nowMillis(), kept)
                    else printAfterSpeech(studio, kept)
                }
            }
        }
    }

    /**
     * Opens the print dialog once the answer just given has been spoken ([StudioDevice.afterSpeech]): the dialog covers
     * the app, and Android pauses it – the voice would stop in mid-sentence and the preview would be hidden. If the
     * owner has given a new order or changed the chat by then, the dialog stays closed: it would cover what he is
     * doing now. „Druck das aus“ opens it for this document.
     */
    private fun printAfterSpeech(studio: StudioDevice, made: Made) {
        val turn = host.ownerTurn
        studio.afterSpeech {
            if (host.sessionId != made.session || host.ownerTurn != turn) {
                host.activity("DOKUMENT · Druckdialog nicht geöffnet – inzwischen ein neuer Auftrag")
                return@afterSpeech
            }
            openPrint(studio, made)
        }
    }

    private fun openPrint(studio: StudioDevice, made: Made) {
        host.activity("DOKUMENT · Druckdialog · ${made.name}")
        studio.print(StudioPrintJob(made.name, made.html, made.composition.document.template)) { outcome ->
            if (host.sessionId != made.session) return@print
            host.activity("DOKUMENT · " + when (outcome) {
                StudioPrintOutcome.Completed -> "abgeschlossen"
                StudioPrintOutcome.Cancelled -> "abgebrochen"
                StudioPrintOutcome.Pending -> "noch in Arbeit"
                is StudioPrintOutcome.Failed -> "fehlgeschlagen"
                is StudioPrintOutcome.Unavailable -> "Druckdialog nicht verfügbar"
            })
            host.say(StudioWords.printed(outcome, made.name))
            if (outcome == StudioPrintOutcome.Cancelled) question = Question.Print(made.session, host.ownerTurn, host.nowMillis(), made)
        }
    }

    private fun answerPrint(request: String, studio: StudioDevice, open: Question.Print, text: String): Boolean {
        val name = host.assistantName
        val said = text.lowercase(Locale.GERMAN).replace(Regex("[,;:.!?]"), " ").replace(Regex("\\s+"), " ").trim()
        when {
            ContinuumNextSteps.isYes(text, name) || said in PRINT_YES -> {
                host.acceptOwnerTurn(request)
                question = null
                host.reply(request, StudioWords.printing(open.made.composition.document.title))
                printAfterSpeech(studio, open.made)
            }
            ContinuumNextSteps.isNo(text, name) -> {
                host.acceptOwnerTurn(request)
                question = null
                host.reply(request, StudioWords.KEPT_PREVIEW)
            }
            else -> return false
        }
        return true
    }

    companion object {
        /** How long a question of this lane waits for the owner's answer. */
        const val ANSWER_WINDOW = 3 * 60_000L

        /** Answers to „Soll ich es dir auch als PDF setzen?“ beyond a plain yes. */
        private val PRINT_YES = setOf("als pdf", "ja als pdf", "ja bitte als pdf", "pdf", "ja pdf", "ja ein pdf", "drucken",
            "ja drucken", "ausdrucken", "ja ausdrucken", "speichern", "ja speichern", "ja bitte speichern", "ja speichere es",
            "ja speichere es als pdf", "speichere es als pdf", "ja speichere das als pdf", "ja setz es", "ja setze es",
            "ja öffne den druckdialog", "öffne den druckdialog", "noch einmal", "ja noch einmal", "nochmal", "ja nochmal")
    }
}
