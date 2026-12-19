package at.heinz.deviceai.legal.casefile

import at.heinz.deviceai.cognitive.OwnerDocumentDialogue
import at.heinz.deviceai.lanes.OwnerAreaDeviceModel
import at.heinz.deviceai.lanes.OwnerAreaDocument
import at.heinz.deviceai.lanes.OwnerAreaHost
import at.heinz.deviceai.lanes.OwnerAreaLane
import at.heinz.deviceai.understanding.OwnerIntentLane

/**
 * The case file of this conversation (area „Akte“): from the papers the owner read here, a file of their statements
 * with verified places ([CaseFileBuilder]), its contradictions ([ContradictionMatrix]), its time line ([CaseTimeline]),
 * and the check of a quote against the papers ([QuoteCheck]) – spoken briefly and shown on the holo deck.
 *
 *  - „Leg eine Akte aus den Dokumenten an“: the papers are registered first (what each is, who wrote it, its date –
 *    read from its name and title, confirmed or corrected by the owner), then the model ON THE DEVICE reads them on
 *    the work lane. With Claude chosen as brain, or without a loaded model, the lane says so and builds nothing.
 *  - „Zeig mir die Widersprüche“: the matrix of the file; without a file, the file is built first (same question).
 *  - „Mach eine Zeitleiste“: the file's time line; without a file, the dates that stand literally in the papers.
 *  - „Prüf dieses Zitat: „…““: word for word against every paper of this conversation – no model at all.
 *
 * Nothing leaves the device: every answer that carries words or names of the papers is a private reply (device voice,
 * not kept in the chat's history, not in the model's context), the file lives in this lane's memory for this
 * conversation only, and no model but the device's is asked. Statements are said as statements of their party with
 * their place; no assessment, no legal advice.
 */
internal class OwnerCaseFileLane(private val host: OwnerAreaHost) : OwnerAreaLane {
    override val lane: OwnerIntentLane = OwnerIntentLane.CASEFILE

    /** What the owner gets once the file is built. */
    private enum class Then { SUMMARY, CONTRADICTIONS }

    /**
     * A question waits for the owner's very next turn in the same chat – the app's rule for open questions. [turn] is
     * the owner's turn the question was asked in (recorded after that turn was accepted): a turn an earlier route
     * takes (capabilities, a routine, an incoming message, another lane's question) or a chat switch ends it, so a
     * later „Ja“ that belongs to something else never starts the long build on the device.
     */
    private sealed interface Question {
        val session: String
        val turn: Long

        /** The owner confirms or corrects the registration of [entries]. */
        class Registration(override val session: String, override val turn: Long, val entries: List<PaperEntry>,
                           val left: List<String>, val then: Then, val replacing: Boolean) : Question

        /** The passage to check was not said yet. */
        class Passage(override val session: String, override val turn: Long) : Question
    }

    /** The file of [session]; [seen]: the keys of every paper of the conversation when it was built. */
    private class Built(val session: String, val seen: List<String>, val outcome: CaseFileBuilder.Outcome)

    /** The papers of [session] as read for a check without a model; [keys]: which papers they were. */
    private class Reading(val session: String, val keys: List<String>, val read: SessionReading.Read)

    private var question: Question? = null
    private var built: Built? = null
    private var reading: Reading? = null
    private var running = false

    /** Pure: the sentence is a wish of this area – a bare one („Mach eine Zeitleiste“) only when there are papers here. */
    override fun accepts(request: String): Boolean {
        val wish = CaseFileWishes.parse(request, host.assistantName) ?: return false
        return wish.explicit || host.sessionDocuments().isNotEmpty() || built?.session == host.sessionId
    }

    override fun handle(request: String): Boolean {
        val wish = CaseFileWishes.parse(request, host.assistantName) ?: return false
        val session = host.sessionId
        forgetOtherConversations(session)
        val documents = host.sessionDocuments()
        if (!wish.explicit && documents.isEmpty() && built == null) return false
        host.acceptOwnerTurn(request)
        question = null
        if (running) {
            host.reply(request, CaseFileReports.BUSY)
            return true
        }
        when (wish) {
            is CaseFileWish.Build -> register(request, documents, Then.SUMMARY, preface = null)
            is CaseFileWish.Overview -> overview(request, documents)
            is CaseFileWish.Contradictions -> contradictions(request, documents)
            is CaseFileWish.Timeline -> timeline(request, documents)
            is CaseFileWish.Quote -> quote(request, wish.quote, documents)
        }
        return true
    }

    override fun awaitingAnswer(): Boolean = open() != null

    override fun answer(request: String): Boolean {
        val asked = open() ?: return false
        val wish = CaseFileWishes.parse(request, host.assistantName)
        return when (asked) {
            is Question.Registration -> when {
                // „Leg die Akte an“ once more is a yes to the registration that stands.
                wish is CaseFileWish.Build -> { host.acceptOwnerTurn(request); question = null; start(request, asked); true }
                // Another wish of this area is no answer: it takes its own route.
                wish != null -> false
                else -> registrationAnswer(request, asked)
            }
            is Question.Passage -> if (wish != null) false else passageAnswer(request)
        }
    }

    override fun reset() {
        question = null
    }

    /** The open question while this is still the owner's next turn in its chat; an outdated one is dropped. */
    private fun open(): Question? {
        val asked = question ?: return null
        if (asked.session == host.sessionId && asked.turn == host.ownerTurn) return asked
        question = null
        return null
    }

    // ── Registration and building ────────────────────────────────────────────────────────────────────────────────

    private fun register(request: String, documents: List<OwnerAreaDocument>, then: Then, preface: String?) {
        if (documents.isEmpty()) {
            host.reply(request, CaseFileReports.NO_DOCUMENTS)
            return
        }
        val model = host.deviceModel()
        if (model != OwnerAreaDeviceModel.READY) {
            host.reply(request, CaseFileReports.modelUnavailable(model, preface))
            return
        }
        val usable = documents.filter { it.textState == OwnerDocumentDialogue.TextState.EXTRACTED && it.pageCount > 0 }
        val left = documents.filter { it !in usable }.map(CaseFileReports::leftOut)
        if (usable.isEmpty()) {
            host.replyPrivate(request, CaseFileReports.noTextAtAll(left))
            return
        }
        // Asked after [handle] accepted the turn: the owner's next turn is the answer.
        val asked = Question.Registration(host.sessionId, host.ownerTurn,
            usable.take(CaseFile.MAX_DOCUMENTS).map(CaseFileRegistration::guess), left, then, replacing = built != null)
        question = asked
        host.replyPrivateWithDisplays(request, CaseFileReports.registration(asked.entries, left, preface, asked.replacing))
    }

    private fun registrationAnswer(request: String, asked: Question.Registration): Boolean {
        val answer = CaseFileRegistration.answer(request, asked.entries.size) ?: return false
        host.acceptOwnerTurn(request)
        when (answer) {
            CaseFileRegistration.Answer.Yes -> {
                question = null
                start(request, asked)
            }
            CaseFileRegistration.Answer.No -> {
                question = null
                host.reply(request, CaseFileReports.NOT_BUILT)
            }
            is CaseFileRegistration.Answer.Changes -> {
                val (entries, notes) = CaseFileRegistration.apply(asked.entries, answer.changes)
                if (entries.isEmpty()) {
                    question = null
                    host.reply(request, CaseFileReports.NOTHING_LEFT)
                } else {
                    // The correction was this turn; the next one confirms it.
                    val next = Question.Registration(asked.session, host.ownerTurn, entries, asked.left, asked.then, asked.replacing)
                    question = next
                    host.replyPrivateWithDisplays(request,
                        CaseFileReports.registration(entries, asked.left, null, asked.replacing, notes, changed = true))
                }
            }
        }
        return true
    }

    private fun start(request: String, asked: Question.Registration) {
        val model = host.deviceModel()
        if (model != OwnerAreaDeviceModel.READY) {
            host.reply(request, CaseFileReports.modelUnavailable(model))
            return
        }
        val session = host.sessionId
        val seen = host.sessionDocuments().map { it.key }
        val turn = host.ownerTurn
        running = true
        host.say(CaseFileReports.STARTED)
        host.runDeviceJob(request, "AKTE · anlegen", { job -> CaseFileBuilder(job).build(asked.entries) }) { result ->
            running = false
            if (host.sessionId != session) return@runDeviceJob
            result.fold(onSuccess = { outcome ->
                built = Built(session, seen, outcome)
                deliver(request, turn, when (asked.then) {
                    Then.SUMMARY -> CaseFileReports.summary(outcome, outdated = false)
                    Then.CONTRADICTIONS -> CaseFileReports.contradictions(outcome, outdated = false, justBuilt = true)
                })
            }, onFailure = { failure -> host.reply(request, CaseFileReports.failed(failure, CaseFileReports.Work.BUILD)) })
        }
    }

    // ── What the file shows ──────────────────────────────────────────────────────────────────────────────────────

    private fun overview(request: String, documents: List<OwnerAreaDocument>) {
        val file = built
        when {
            file != null -> host.replyPrivateWithDisplays(request, CaseFileReports.summary(file.outcome, outdated(file, documents)))
            documents.isEmpty() -> host.reply(request, CaseFileReports.NO_DOCUMENTS)
            else -> host.replyPrivate(request, CaseFileReports.noFileYet(documents))
        }
    }

    private fun contradictions(request: String, documents: List<OwnerAreaDocument>) {
        val file = built
        if (file != null) host.replyPrivateWithDisplays(request, CaseFileReports.contradictions(file.outcome, outdated(file, documents)))
        else register(request, documents, Then.CONTRADICTIONS, CaseFileReports.CONTRADICTIONS_NEED_FILE)
    }

    private fun timeline(request: String, documents: List<OwnerAreaDocument>) {
        val file = built
        when {
            file != null -> host.replyPrivateWithDisplays(request, CaseFileReports.timeline(file.outcome, outdated(file, documents)))
            documents.isEmpty() -> host.reply(request, CaseFileReports.NO_DOCUMENTS)
            // No file yet: the dates that stand literally in the papers – no model.
            else -> withReading(request, documents, "AKTE · Daten suchen", CaseFileReports.Work.DATES) { read ->
                CaseFileReports.paperDates(read, PaperDates.of(read.papers))
            }
        }
    }

    private fun quote(request: String, passage: String?, documents: List<OwnerAreaDocument>) {
        if (passage == null) {
            if (documents.isEmpty()) {
                host.reply(request, CaseFileReports.NO_DOCUMENTS_FOR_QUOTE)
                return
            }
            question = Question.Passage(host.sessionId, host.ownerTurn)
            host.reply(request, CaseFileReports.WHICH_QUOTE)
            return
        }
        check(request, passage, documents)
    }

    private fun passageAnswer(request: String): Boolean {
        val passage = CaseFileWishes.passage(request) ?: return false
        host.acceptOwnerTurn(request)
        question = null
        check(request, passage, host.sessionDocuments())
        return true
    }

    private fun check(request: String, passage: String, documents: List<OwnerAreaDocument>) {
        if (documents.isEmpty()) {
            host.reply(request, CaseFileReports.NO_DOCUMENTS_FOR_QUOTE)
            return
        }
        val wanted = QuoteVerifier.canonical(passage)
        val words = wanted.split(' ').count { word -> word.any { it.isLetterOrDigit() } }
        if (wanted.length !in QuoteVerifier.MIN_QUOTE..QuoteVerifier.MAX_QUOTE || words < QuoteVerifier.MIN_WORDS) {
            host.reply(request, CaseFileReports.QUOTE_UNUSABLE)
            return
        }
        withReading(request, documents, "AKTE · Zitat prüfen", CaseFileReports.Work.QUOTE) { read ->
            CaseFileReports.quote(QuoteCheck.check(passage, read.papers), read)
        }
    }

    /**
     * [compute] over the papers of this conversation on the work lane: the papers of the file or of an earlier check
     * when they are still the papers of this conversation, otherwise read again page by page. No model.
     */
    private fun withReading(request: String, documents: List<OwnerAreaDocument>, label: String, work: CaseFileReports.Work,
                            compute: (SessionReading.Read) -> String) {
        val session = host.sessionId
        val keys = documents.map { it.key }
        val cached = reading?.takeIf { it.session == session && it.keys == keys }?.read ?: fromFile(documents)
        val turn = host.ownerTurn
        running = true
        host.runDeviceJob(request, label, { job ->
            val read = cached ?: SessionReading.read(job, documents, label)
            read to compute(read)
        }) { result ->
            running = false
            if (host.sessionId != session) return@runDeviceJob
            result.fold(onSuccess = { (read, text) ->
                if (cached == null) reading = Reading(session, keys, read)
                deliver(request, turn, text)
            }, onFailure = { failure -> host.reply(request, CaseFileReports.failed(failure, work)) })
        }
    }

    /**
     * The papers of the file when they are every paper of this conversation that has text (the conversation's papers
     * are the ones the file was built from, none was left out at the registration).
     */
    private fun fromFile(documents: List<OwnerAreaDocument>): SessionReading.Read? {
        val file = built?.takeIf { it.session == host.sessionId } ?: return null
        if (file.seen != documents.map { it.key }) return null
        val inFile = file.outcome.papers.map { it.entry.document.key }.toSet()
        val withText = documents.filter { it.textState == OwnerDocumentDialogue.TextState.EXTRACTED && it.pageCount > 0 }
        if (withText.isEmpty() || !withText.all { it.key in inFile }) return null
        return SessionReading.Read(SessionReading.of(file.outcome).papers, documents.filter { it !in withText }.map { it.name })
    }

    // ── Delivery ─────────────────────────────────────────────────────────────────────────────────────────────────

    /** The report of a job: with its displays while the owner's turn is still the one that asked, else plainly. */
    private fun deliver(request: String, turn: Long, text: String) {
        if (host.ownerTurn == turn) host.replyPrivateWithDisplays(request, text)
        else host.replyPrivate(request, CaseFileReports.LATER + CaseFileReports.withoutDisplays(text))
    }

    private fun outdated(file: Built, documents: List<OwnerAreaDocument>): Boolean = file.seen != documents.map { it.key }

    /** The file and the reading belong to one conversation; another conversation starts without them. */
    private fun forgetOtherConversations(session: String) {
        if (built?.session != session) built = null
        if (reading?.session != session) reading = null
        if (question?.session != session) question = null
    }
}
