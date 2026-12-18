package at.heinz.deviceai.legal.casefile

import at.heinz.deviceai.ToolGate
import at.heinz.deviceai.ToolPolicy
import at.heinz.deviceai.ToolRunner
import at.heinz.deviceai.cognitive.AgentEvaluator
import at.heinz.deviceai.cognitive.AgentLimits
import at.heinz.deviceai.cognitive.AgentModel
import at.heinz.deviceai.cognitive.AgentModelOutput
import at.heinz.deviceai.cognitive.BoundedAgentOrchestrator
import at.heinz.deviceai.cognitive.Evaluation
import at.heinz.deviceai.cognitive.InMemoryExperienceStore
import at.heinz.deviceai.lanes.OwnerAreaDeviceJob
import at.heinz.deviceai.lanes.OwnerAreaPage
import java.util.concurrent.CancellationException

/**
 * Builds the case file of this conversation's papers, on the job's worker thread:
 *  1. reads every page of every paper – from the file, the kept text only where the file cannot be read again;
 *  2. lets the model ON THE DEVICE point at the statements of each piece ([StatementExtraction]) and at the relations
 *     between them ([StatementLinking]), each through the app's bounded agent with the package's own checks as its
 *     evaluator – a reply is asked again at most twice, and only what the checks admit enters the file;
 *  3. builds the [CaseFile], which checks every quote against its page once more.
 *
 * No memory, no experience store beyond this job, no checkpoint: nothing of the papers is kept anywhere but in the
 * returned file. Bounded: pieces per file, relation tasks, output and time per answer.
 */
internal class CaseFileBuilder(private val job: OwnerAreaDeviceJob, private val limits: Limits = Limits()) {
    class Limits(val maxSegments: Int = 48, val maxLinkTasks: Int = 12, val outputBytes: Int = 9_000,
                 val deadlineMillis: Long = 300_000L, val failuresInARow: Int = 3)

    /** One paper as read for the file. [cutAfter]: the last page taken when the paper was longer than the file's bound. */
    class Paper(val entry: PaperEntry, val document: CaseDocument, val fromFile: Int, val kept: List<Int>,
                val withoutText: List<Int>, val unreadable: List<Int>, val cutAfter: Int?)

    /**
     * The built file and what the owner must know about it: papers left out ([left]), page ranges that were not
     * evaluated and why ([notEvaluated]), and how many pieces and relation tasks were done.
     */
    class Outcome(val file: CaseFile, val papers: List<Paper>, val left: List<String>, val notEvaluated: List<String>,
                  val segments: Int, val segmentsFailed: Int, val linkTasks: Int, val linkTasksPossible: Int)

    /** The file cannot be built at all; [message] is the one sentence for the owner. */
    class Refused(message: String) : RuntimeException(message)

    /** One answer of the model failed (empty, broken off); the piece is reported as not evaluated. */
    private class ModelFailure(message: String) : RuntimeException(message)

    fun build(entries: List<PaperEntry>): Outcome {
        require(entries.isNotEmpty())
        val left = ArrayList<String>()
        val papers = read(entries, left)
        if (papers.isEmpty()) throw Refused("Keines der Dokumente hat eine lesbare Seite; ohne Text kann ich keine Akte anlegen.")
        val parties = papers.map { it.entry.author }.distinct().map { CaseParty(key(it), it, it.label) }
        var file = try {
            CaseFile(parties, papers.map { it.document })
        } catch (problem: IllegalArgumentException) {
            throw Refused("Die Angaben zu den Dokumenten passen nicht zusammen: ${problem.message}.")
        }

        // 2a. Statements, piece by piece.
        val notEvaluated = ArrayList<String>()
        val statements = LinkedHashMap<String, MutableList<CaseStatement>>()
        var segmentsDone = 0
        var segmentsFailed = 0
        var failuresInARow = 0
        var lastFailure = ""
        for ((paperIndex, paper) in papers.withIndex()) {
            val document = paper.document
            val author = file.party(document.authorId)!!
            val label = file.documentLabel(document.id)
            val segments = StatementExtraction.segments(document, segmentBytes(document, author))
            val found = statements.getOrPut(document.id) { ArrayList() }
            for (segment in segments) {
                if (job.cancelled()) throw CancellationException("gestoppt")
                if (segmentsDone >= limits.maxSegments) {
                    notEvaluated.add("$label, ${pages(segment.firstPage, segments.last().lastPage)} (Grenze von ${limits.maxSegments} Abschnitten je Akte)")
                    break
                }
                segmentsDone++
                job.step("AKTE · Dokument ${paperIndex + 1} von ${papers.size}, Abschnitt ${segment.index} von ${segment.count}")
                val first = found.size + 1
                if (first > 9_999) break
                val admission = try {
                    ask(StatementExtraction.task(segment, author),
                        admit = { reply -> StatementExtraction.admit(StatementExtraction.read(reply, document.kind), segment, first) },
                        evaluation = { it.evaluation() }, score = { it.statements.size })
                } catch (failure: ModelFailure) {
                    lastFailure = failure.message.orEmpty()
                    null
                }
                if (admission == null) {
                    segmentsFailed++
                    notEvaluated.add("$label, ${pages(segment.firstPage, segment.lastPage)} (das Modell hat dazu nicht geantwortet)")
                    if (++failuresInARow >= limits.failuresInARow)
                        throw Refused("Das Modell auf dem Gerät hat ${limits.failuresInARow}-mal hintereinander nicht geantwortet" +
                            (if (lastFailure.isNotBlank()) " ($lastFailure)" else "") + "; ich habe die Akte nicht angelegt.")
                    continue
                }
                failuresInARow = 0
                found.addAll(admission.statements)
            }
        }
        // Not one answer for any piece: that is no file without statements, it is no file.
        if (segmentsDone > 0 && segmentsFailed == segmentsDone)
            throw Refused("Das Modell auf dem Gerät hat zu keinem Abschnitt der Dokumente geantwortet" +
                (if (lastFailure.isNotBlank()) " ($lastFailure)" else "") + "; ich habe die Akte nicht angelegt.")
        file = file.with(statements = statements.values.flatten())

        // 2b. Relations between the statements, in tasks of at most StatementLinking.MAX_SHOWN statements.
        val tasks = linkTasks(file)
        var linkTasksDone = 0
        for ((index, shown) in tasks.take(limits.maxLinkTasks).withIndex()) {
            if (job.cancelled()) throw CancellationException("gestoppt")
            job.step("AKTE · Bezüge prüfen, ${index + 1} von ${minOf(tasks.size, limits.maxLinkTasks)}")
            val (chosen, task) = fitting(file, shown) ?: continue
            linkTasksDone++
            val admission = try {
                ask(task, admit = { reply -> StatementLinking.admit(reply, file, chosen) }, evaluation = { it.evaluation() },
                    score = { it.links.size })
            } catch (_: ModelFailure) {
                null
            } ?: continue
            if (admission.links.isEmpty()) continue
            val current = file
            file = runCatching { current.with(links = admission.links) }.getOrElse {
                // One relation the file refuses does not cost the others.
                admission.links.fold(current) { built, link -> runCatching { built.with(links = listOf(link)) }.getOrDefault(built) }
            }
        }
        return Outcome(file, papers, left, notEvaluated, segmentsDone, segmentsFailed, linkTasksDone, tasks.size)
    }

    // ── Reading ──────────────────────────────────────────────────────────────────────────────────────────────────

    private fun read(entries: List<PaperEntry>, left: MutableList<String>): List<Paper> {
        val papers = ArrayList<Paper>()
        for ((index, entry) in entries.withIndex()) {
            val count = entry.document.pageCount.coerceIn(0, CaseDocument.MAX_PAGES)
            val pages = ArrayList<String>()
            val withoutText = ArrayList<Int>()
            val unreadable = ArrayList<Int>()
            var fromFile = 0
            val kept = ArrayList<Int>()
            var total = 0
            var cutAfter: Int? = if (entry.document.pageCount > CaseDocument.MAX_PAGES) CaseDocument.MAX_PAGES else null
            for (page in 1..count) {
                if (job.cancelled()) throw CancellationException("gestoppt")
                if (page == 1 || page % 5 == 0) job.step("AKTE · Dokument ${index + 1} von ${entries.size} lesen, Seite $page von $count")
                val text = when (val read = job.readPage(entry.document, page)) {
                    is OwnerAreaPage.Text -> { if (read.fromFile) fromFile++ else kept.add(page); read.text.take(CaseDocument.MAX_PAGE_CHARS) }
                    OwnerAreaPage.NoText -> { withoutText.add(page); "" }
                    is OwnerAreaPage.Unreadable -> { unreadable.add(page); "" }
                }
                if (total + text.length > CaseDocument.MAX_DOCUMENT_CHARS) { cutAfter = page - 1; break }
                pages.add(text)
                total += text.length
            }
            if (pages.none { it.isNotBlank() }) {
                left.add("„${entry.name}“: keine lesbare Seite")
                continue
            }
            val id = "D${index + 1}"
            val document = runCatching { CaseDocument(id, entry.kind, key(entry.author), entry.date, pages, entry.mark) }
                .getOrElse { CaseDocument(id, entry.kind, key(entry.author), null, pages, null) }
            papers.add(Paper(entry, document, fromFile, kept, withoutText, unreadable, cutAfter))
        }
        return papers
    }

    // ── Asking the model ─────────────────────────────────────────────────────────────────────────────────────────

    /**
     * One task through the bounded agent; the evaluator is the package's own check. The admitted part of the last
     * clean answer, or – when no answer was clean within the agent's retries – the answer that yielded the most
     * admitted records: every one of them passed every check on its own.
     */
    private fun <A> ask(task: String, admit: (String) -> A, evaluation: (A) -> Evaluation, score: (A) -> Int): A? {
        var best: A? = null
        var bestScore = -1
        val evaluator = AgentEvaluator { response, _ ->
            val admitted = admit(response)
            val value = score(admitted)
            if (value > bestScore) { best = admitted; bestScore = value }
            evaluation(admitted)
        }
        val agent = BoundedAgentOrchestrator(
            model = model,
            memories = { emptyList() },
            toolGate = ToolGate(ToolPolicy(), ToolRunner { error("Der Leser der Akte hat keine Werkzeuge") }),
            evaluator = evaluator,
            experienceStore = InMemoryExperienceStore(),
            limits = AgentLimits(maxToolCalls = 0, maxRetries = 2),
            callIdPrefix = "akte",
            // A form check: it may let an answer through, it never confirms that a statement is true.
            evaluationConfirmsOutcome = false)
        val result = try {
            agent.run(task)
        } catch (failure: ModelFailure) {
            // A later attempt failed; what an earlier one yielded passed every check and stays.
            return best ?: throw failure
        } catch (_: IllegalArgumentException) {
            return best ?: throw ModelFailure("Aufgabe passt nicht in das Modell")
        }
        return if (result.blocker == null) admit(result.response) else best
    }

    /** The model on the device, nothing else: a refused call ends the whole build with the owner's sentence. */
    private val model = AgentModel { task, _, reflection, _ ->
        val prompt = if (reflection == null) task else task + "\n\nKORREKTUR: Die letzte Antwort war so nicht verwendbar: " +
            reflection.failure.take(480) + "\nGib die Antwort noch einmal vollständig und genau im verlangten Format aus."
        if (bytes(prompt) > job.promptBudgetBytes()) throw ModelFailure("Aufgabe zu lang für das Modell")
        val answer = job.generate(prompt, limits.outputBytes, limits.deadlineMillis)
        when (answer.failure) {
            OwnerAreaDeviceJob.CLOUD_REFUSED -> throw Refused(CLOUD_CHOSEN)
            OwnerAreaDeviceJob.NOT_LOADED -> throw Refused(NOT_LOADED)
        }
        // A part of an answer is still read: the format's closing line is missing, so the check asks again.
        if (answer.text.isBlank()) throw ModelFailure(answer.failure ?: "leere Antwort")
        AgentModelOutput("modell-auf-dem-geraet", answer.text.take(CaseRecords.MAX_REPLY))
    }

    /** The bytes of paper text per piece that leave room for the instruction and one correction in the model's budget. */
    private fun segmentBytes(document: CaseDocument, author: CaseParty): Int {
        val instruction = bytes(StatementExtraction.task(StatementExtraction.Segment(document, 1, 1, "", 9_999, 9_999), author))
        val room = job.promptBudgetBytes() - instruction - CORRECTION_RESERVE - PAGE_HEADERS
        if (room < MIN_SEGMENT) throw Refused("Das Modell auf dem Gerät nimmt nur sehr kurze Aufgaben an; für einen Abschnitt eines " +
            "Schriftstücks reicht das nicht. Ich habe die Akte nicht angelegt.")
        return room.coerceAtMost(StatementExtraction.SEGMENT_BYTES)
    }

    // ── Relations ────────────────────────────────────────────────────────────────────────────────────────────────

    /**
     * The groups of statements laid before the model together: the statements of two papers at a time (up to half a
     * task each), so that a denial meets the assertion it denies; a single paper is compared with itself.
     */
    private fun linkTasks(file: CaseFile): List<List<CaseStatement>> {
        if (file.statements.size < 2) return emptyList()
        val half = StatementLinking.MAX_SHOWN / 2
        val chunks = file.documents.flatMap { document -> file.statements.filter { it.documentId == document.id }.chunked(half) }
        if (chunks.size == 1) return listOf(chunks.single())
        val tasks = ArrayList<List<CaseStatement>>()
        for (i in chunks.indices) for (j in i + 1 until chunks.size) {
            if (chunks[i].first().documentId != chunks[j].first().documentId) tasks.add(chunks[i] + chunks[j])
        }
        // Papers that meet no other paper (only one paper has statements) are still compared within themselves.
        if (tasks.isEmpty()) chunks.forEach { if (it.size >= 2) tasks.add(it) }
        return tasks
    }

    /** [shown], or fewer of them, in a task that fits the agent's and the model's budget; null when none does. */
    private fun fitting(file: CaseFile, shown: List<CaseStatement>): Pair<List<CaseStatement>, String>? {
        var size = shown.size
        while (size >= 2) {
            val chosen = if (size == shown.size) shown else shrink(shown, size)
            val task = StatementLinking.task(file, chosen)
            if (task != null && bytes(task) + CORRECTION_RESERVE <= job.promptBudgetBytes()) return chosen to task
            size = size * 2 / 3
        }
        return null
    }

    /** [size] statements of [shown], taken evenly from both papers of the task. */
    private fun shrink(shown: List<CaseStatement>, size: Int): List<CaseStatement> {
        val groups = shown.groupBy { it.documentId }.values.toList()
        if (groups.size < 2) return shown.take(size)
        val each = size / 2
        return groups[0].take(each) + groups[1].take(size - each)
    }

    companion object {
        const val CLOUD_CHOSEN = "Die Akte lege ich nur mit dem Modell auf dem Gerät an, damit nichts das Gerät verlässt – " +
            "gerade ist aber Claude (Cloud) als Gehirn gewählt. Stell auf das lokale Modell um, dann lege ich sie an."
        const val NOT_LOADED = "Für die Akte brauche ich das Modell auf dem Gerät, und es ist gerade nicht geladen. Lade es im " +
            "Modell-Center, dann lege ich die Akte an."
        private const val CORRECTION_RESERVE = 900
        private const val PAGE_HEADERS = 160
        private const val MIN_SEGMENT = 400

        /** The key of a party in the file: one party per role, named by the role (never by a name on the papers). */
        fun key(role: PartyRole): String = when (role) {
            PartyRole.CLAIMANT -> "K"
            PartyRole.DEFENDANT -> "B"
            PartyRole.INTERVENER -> "N"
            PartyRole.COURT -> "G"
            PartyRole.WITNESS -> "Z"
            PartyRole.EXPERT -> "S"
            PartyRole.THIRD_PARTY -> "DR"
        }

        fun pages(first: Int, last: Int): String = if (first == last) "S. $first" else "S. $first–$last"

        private fun bytes(text: String): Int = text.toByteArray(Charsets.UTF_8).size
    }
}
