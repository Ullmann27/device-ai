package at.heinz.deviceai.coding

import at.heinz.deviceai.ToolGate
import at.heinz.deviceai.ToolPolicy
import at.heinz.deviceai.ToolRunner
import at.heinz.deviceai.codingagents.CodingAgentPlanEnd
import at.heinz.deviceai.codingagents.CodingAgentPlanJob
import at.heinz.deviceai.codingagents.CodingAgentRepositoryFiles
import at.heinz.deviceai.codingagents.CodingAgentRepositoryReader
import at.heinz.deviceai.codingagents.CodingAgentStudy
import at.heinz.deviceai.codingagents.CodingAgentWorkshop
import at.heinz.deviceai.codingagents.CodingAgentWorkshopResult
import at.heinz.deviceai.cognitive.AgentLimits
import at.heinz.deviceai.cognitive.AgentModel
import at.heinz.deviceai.cognitive.AgentModelOutput
import at.heinz.deviceai.cognitive.AgentReflection
import at.heinz.deviceai.cognitive.AgentToolObservation
import at.heinz.deviceai.cognitive.BoundedAgentOrchestrator
import at.heinz.deviceai.cognitive.CancellableAgentModel
import at.heinz.deviceai.cognitive.ContinuumReasoningAdapter
import at.heinz.deviceai.cognitive.InMemoryExperienceStore
import at.heinz.deviceai.cognitive.LocalModelReasoningAdapter
import at.heinz.deviceai.cognitive.MemoryRecord
import at.heinz.deviceai.cognitive.ReasoningPassRequest
import at.heinz.deviceai.cognitive.ReasoningPassRole
import at.heinz.deviceai.localmodel.LocalModelRuntime
import at.heinz.deviceai.localmodel.LocalTurnModelBinding
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID
import java.util.concurrent.CancellationException
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

/**
 * The app's coding workshop in front of the owner's cloud coding agent (`codingagents.CodingAgentController`).
 * Before the owner is asked, it
 *  - finds the files the order names in the file list of the base commit (paths, path endings, class names),
 *  - divides them among the language experts ([CodingWorkSplitter]); the M8 worker's own path rule marks the packages
 *    its test chains could take,
 *  - measures the style of the existing code ([CodingStyleFingerprint]) and turns it into instructions,
 *  - and, when one plan can cover the order, hands the controller a plan job: one run of the existing
 *    [BoundedAgentOrchestrator] with [CodingPlanEvaluator] on the app's on-device model. There is no second planner.
 *
 * Everything it reads goes through the controller's read-only GitHub access with the owner's token: the file list and
 * the beginning of at most [MAX_HEAD_READS] files, never a protected one ([CodingPathPolicy]). What it adds to the run
 * is one separately labelled section of at most [CodingAgentWorkshop.MAX_BRIEF_CHARS] characters. A part that does
 * not fit is left out whole, never cut, and the summary says what went out.
 */
class CodingWorkshop(
    private val newJobId: () -> String = { UUID.randomUUID().toString().replace("-", "").take(12) }
) : CodingAgentWorkshop {

    override fun study(task: String, repository: String, baseSha: String, reader: CodingAgentRepositoryReader): CodingAgentStudy {
        val notes = ArrayList<String>()
        val listing = runCatching { reader.files() }.getOrNull()
        when {
            listing == null -> notes += NOTE_NO_LISTING
            !listing.complete -> notes += NOTE_CUT_LISTING
        }
        val reads = Reads(reader)
        val found = CodingNamedFiles.find(task, listing, repository)
        notes += found.notes
        val orderFiles = ArrayList<CodingOrderFile>()
        for (path in found.paths) {
            val usable = CodingPathPolicy.usable(path)
            val head = if (!usable) null
                else reads.head(path, if (styleLanguageOf(path) != null) STYLE_HEAD_BYTES else DETECT_HEAD_BYTES, owner = true)
            // Without the file list a named path counts only once it could be read.
            if (listing == null && usable && head == null) {
                notes += "„" + CodingNamedFiles.shown(path) + "“ ließ sich im Ausgangsstand nicht lesen und bleibt außen vor."
                continue
            }
            orderFiles += CodingOrderFile(path, head?.take(CodingLanguageExperts.MAX_HEAD_CHARS))
        }
        val split = CodingWorkSplitter.split(task, orderFiles)
        val styles = styles(task, split, listing, reads)
        if (reads.refused > 0) notes += NOTE_READ_LIMIT
        val experts = (split.languages + split.mentionedWithoutFiles).distinct()
            .ifEmpty { styles.map { it.language } }.take(MAX_EXPERT_LANGUAGES)
        val fits = split.packages.isNotEmpty() && CodingPlanCodec.fits(split)
        val prompt = if (fits) CodingPlanPrompt.render(task, split) else null
        val blocker = when {
            split.packages.isEmpty() -> PLAN_NO_FILES
            !fits -> PLAN_TOO_MANY
            prompt == null -> PLAN_GOAL_UNFIT
            else -> null
        }
        val id = newJobId().filter { it in 'a'..'z' || it in 'A'..'Z' || it in '0'..'9' }.take(24).ifEmpty { "plan" }
        val job = prompt?.let { PlanJob(it, split, id) }
        return Study(Survey(task, repository, baseSha, split, found.paths.size, styles, experts, notes, blocker), job)
    }

    private fun styles(task: String, split: CodingWorkSplit, listing: CodingAgentRepositoryFiles?, reads: Reads): List<StyleEntry> {
        val handWritten = split.packages.filter { !it.generatedFiles }
        val languages = handWritten.map { it.language }.filter { it in STYLE_LANGUAGES }.distinct()
            .ifEmpty { CodingLanguageExperts.mentionedIn(task).filter { it in STYLE_LANGUAGES } }
            .ifEmpty { commonLanguages(listing) }
            .take(MAX_STYLE_LANGUAGES)
        return languages.map { language ->
            val own = handWritten.filter { it.language == language }.flatMap { it.files }
            val texts = ArrayList<String>()
            for (path in samples(language, own, listing)) {
                if (texts.size >= MAX_STYLE_FILES) break
                reads.head(path, STYLE_HEAD_BYTES, owner = false)?.takeIf { it.isNotBlank() }?.let { texts += it }
            }
            style(language, texts)
        }
    }

    private class Study(private val survey: Survey, private val job: PlanJob?) : CodingAgentStudy {
        override val plan: CodingAgentPlanJob? get() = job
        override fun conclude(planEnd: CodingAgentPlanEnd?): CodingAgentWorkshopResult = compose(survey, job, planEnd)
    }

    /**
     * One bounded plan loop: a single run of [BoundedAgentOrchestrator] (at most [PLAN_ROUNDS] replies) whose
     * evaluator offers every reply to the [CodingPlanRefinement]. The refinement's round limit equals the
     * orchestrator's, so the ledger is always closed when the run returns.
     */
    internal class PlanJob(private val prompt: String, split: CodingWorkSplit, private val id: String) : CodingAgentPlanJob {
        val refinement = CodingPlanRefinement(split, CodingPlanRefinement.Limits(maxRounds = PLAN_ROUNDS, patience = 2))
        private val started = AtomicBoolean()
        @Volatile private var cancelled = false
        @Volatile private var running: BoundedAgentOrchestrator? = null
        /** The model failed in the middle of the loop (deadline, model changed, runtime error). */
        @Volatile var broke = false
            private set

        override fun run(model: AgentModel): CodingAgentPlanEnd {
            if (!started.compareAndSet(false, true)) return CodingAgentPlanEnd.NotRun(PLAN_ALREADY_RAN)
            if (cancelled) return CodingAgentPlanEnd.Stopped
            return try {
                val orchestrator = BoundedAgentOrchestrator(
                    model = model,
                    memories = { emptyList() },
                    toolGate = ToolGate(ToolPolicy(), ToolRunner { error("CODING_PLAN_USES_NO_TOOLS") }),
                    evaluator = CodingPlanEvaluator(refinement),
                    experienceStore = InMemoryExperienceStore(),
                    limits = AgentLimits(maxToolCalls = 0, maxRetries = PLAN_ROUNDS - 1),
                    callIdPrefix = "coding-plan-$id",
                    // Checking the form of a plan confirms no outcome.
                    evaluationConfirmsOutcome = false
                )
                running = orchestrator
                if (cancelled) CodingAgentPlanEnd.Stopped else {
                    orchestrator.run(prompt)
                    if (cancelled) CodingAgentPlanEnd.Stopped else CodingAgentPlanEnd.Ran
                }
            } catch (stop: CancellationException) {
                CodingAgentPlanEnd.Stopped
            } catch (failure: Throwable) {
                // Never thrown on: also an Error of a pass (stack, memory, native library) ends the plan here, so the
                // plan thread returns, the screen frees its lane and the order still reaches its confirmation.
                broke = true
                if (cancelled) CodingAgentPlanEnd.Stopped else CodingAgentPlanEnd.Ran
            } finally {
                running = null
            }
        }

        override fun cancel() {
            cancelled = true
            running?.cancel()
        }
    }

    /** Reads file beginnings within the budget of one order; a protected path is never read. */
    private class Reads(private val reader: CodingAgentRepositoryReader) {
        private val texts = HashMap<String, String?>()
        private var used = 0
        /** Files the order named that were not read because the budget was spent. */
        var refused = 0
            private set

        fun head(path: String, maxBytes: Int, owner: Boolean): String? {
            if (texts.containsKey(path)) return texts[path]
            if (!CodingPathPolicy.usable(path)) return null
            if (used >= MAX_HEAD_READS) {
                if (owner) refused++
                return null
            }
            used++
            val text = runCatching { reader.head(path, maxBytes) }.getOrNull()
            texts[path] = text
            return text
        }
    }

    internal class StyleEntry(val language: CodingLanguage, val basis: String, val text: String, val files: Int) {
        /** The instruction lines without the heading, as the Werkstatt page lists them. */
        val lines: List<String> get() = text.lines().drop(1).map { it.removePrefix("- ").trim() }.filter { it.isNotEmpty() }
    }

    internal class Survey(
        val task: String,
        val repository: String,
        val baseSha: String,
        val split: CodingWorkSplit,
        /** Files the order named that were found (protected ones included). */
        val named: Int,
        val styles: List<StyleEntry>,
        val experts: List<CodingLanguage>,
        val notes: List<String>,
        /** Why no plan job exists for this order, or null when there is one. */
        val planBlocker: String?
    )

    internal class PlanOutcome(
        val status: CodingPlanRefinement.Status?,
        val round: Int,
        val best: CodingPlan?,
        val review: CodingPlanReview?,
        val note: String
    ) {
        /** Only a plan without any open point goes out with the run. */
        val clean: Boolean get() = status == CodingPlanRefinement.Status.DONE_CLEAN && best != null
    }

    companion object {
        /** File beginnings read per order, the owner's named files first. */
        const val MAX_HEAD_READS = 12
        const val STYLE_HEAD_BYTES = 64 * 1024
        const val DETECT_HEAD_BYTES = CodingLanguageExperts.MAX_HEAD_CHARS
        const val MAX_STYLE_LANGUAGES = 2
        const val MAX_STYLE_FILES = 4
        const val MAX_EXPERT_LANGUAGES = 3
        const val STYLE_DESCRIPTION_CHARS = 500
        /** The work split in full when it stays within this; otherwise its whole short form. */
        const val MAX_SPLIT_CHARS = 1_000
        /** One run of the orchestrator allows three replies (`AgentLimits.maxRetries` ≤ 2). */
        const val PLAN_ROUNDS = 3

        const val BASIS_MEASURED = "MEASURED"
        const val BASIS_CONVENTION = "CONVENTION"
        const val BASIS_NONE = "NONE"

        /** Languages whose code has a style worth measuring; data and markup formats do not. */
        val STYLE_LANGUAGES: Set<CodingLanguage> = setOf(CodingLanguage.KOTLIN, CodingLanguage.JAVA, CodingLanguage.JAVASCRIPT,
            CodingLanguage.TYPESCRIPT, CodingLanguage.HTML, CodingLanguage.CSS, CodingLanguage.GDSCRIPT, CodingLanguage.PYTHON,
            CodingLanguage.SHELL)

        const val NOTE_NO_LISTING = "Die Dateiliste des Ausgangsstands ließ sich nicht lesen; berücksichtigt sind nur " +
            "ausdrücklich genannte Pfade, die sich lesen ließen."
        const val NOTE_CUT_LISTING = "GitHub lieferte die Dateiliste gekürzt (sehr großes Repository); gesucht wurde nur in diesem Teil."
        const val NOTE_READ_LIMIT = "Nicht jede genannte Datei wurde angelesen: höchstens $MAX_HEAD_READS Dateianfänge je Auftrag."

        const val PLAN_NO_FILES = "Plan nicht erstellt: Der Auftrag nennt keine Datei, die ein Sprach-Experte übernimmt."
        const val PLAN_TOO_MANY = "Plan nicht erstellt: mehr Dateien, als ein Plan abdecken kann (höchstens " +
            "${CodingPlanCodec.MAX_STEPS} Schritte zu je ${CodingPlanCodec.MAX_STEP_FILES} Dateien)."
        const val PLAN_GOAL_UNFIT = "Plan nicht erstellt: Für die Planung auf dem Gerät ist der Auftrag zu lang (höchstens " +
            "${CodingExpertBrief.MAX_GOAL_CHARS} Zeichen)."
        const val PLAN_STOPPED = "Plan abgebrochen."
        const val PLAN_NOT_MADE = "Plan nicht erstellt."
        const val PLAN_ALREADY_RAN = "Plan nicht erstellt: Diese Planung lief schon einmal."

        /** The expert for [path] when its code has a measurable style; by name and extension only. */
        fun styleLanguageOf(path: String): CodingLanguage? =
            CodingLanguageExperts.detect(path).takeIf { !it.companion }?.language?.takeIf { it in STYLE_LANGUAGES }

        /** The most frequent languages with a style among the usable files of the commit. */
        internal fun commonLanguages(listing: CodingAgentRepositoryFiles?): List<CodingLanguage> =
            listing?.paths.orEmpty().asSequence()
                .filter { CodingPathPolicy.usable(it) }
                .mapNotNull { styleLanguageOf(it) }
                .groupingBy { it }.eachCount().entries
                .sortedWith(compareByDescending<Map.Entry<CodingLanguage, Int>> { it.value }.thenBy { it.key.ordinal })
                .map { it.key }
                .take(MAX_STYLE_LANGUAGES)

        /**
         * Files to measure for [language]: the owner's own files, then others in their directories, then one file from
         * each of the directories that hold the most files of the language – a spread over the project, not its first
         * folder.
         */
        internal fun samples(language: CodingLanguage, own: List<String>, listing: CodingAgentRepositoryFiles?): List<String> {
            val pool = listing?.paths.orEmpty().filter { CodingPathPolicy.usable(it) && styleLanguageOf(it) == language }
            val ownDirectories = own.map { it.substringBeforeLast('/', "") }.toSet()
            val near = pool.filter { it.substringBeforeLast('/', "") in ownDirectories }
            val spread = pool.groupBy { it.substringBeforeLast('/', "") }.entries
                .sortedWith(compareByDescending<Map.Entry<String, List<String>>> { it.value.size }.thenBy { it.key })
                .map { it.value.first() }
            return (own + near + spread).distinct()
        }

        internal fun style(language: CodingLanguage, texts: List<String>): StyleEntry {
            val measured = CodingStyleFingerprint.measureAll(language, texts).describe(STYLE_DESCRIPTION_CHARS)
            if (measured.isNotEmpty()) return StyleEntry(language, BASIS_MEASURED, measured, texts.size)
            val convention = CodingLanguageExperts.of(language).convention ?: return StyleEntry(language, BASIS_NONE, "", 0)
            return StyleEntry(language, BASIS_CONVENTION, CodingExpertBrief.conventionText(convention), 0)
        }
    }
}

// ── What the workshop adds to the run, says to the owner and shows on the Werkstatt page ──────────────────────────

private fun compose(survey: CodingWorkshop.Survey, job: CodingWorkshop.PlanJob?, end: CodingAgentPlanEnd?): CodingAgentWorkshopResult {
    val plan = planOutcome(survey, job, end)
    val split = survey.split
    val sections = ArrayList<Pair<String, String>>()
    sections += "Aufteilung" to splitSection(split)
    sections += "geschützte Dateien" to protectedSection(split)
    sections += "Stil" to styleSection(survey.styles)
    sections += "Plan" to (plan.best?.takeIf { plan.clean }?.let { planSection(it, split) } ?: "")
    survey.experts.forEach { language -> sections += "Regeln ${language.label}" to rulesSection(language) }
    sections += "Prüfbefehle" to commandsSection(survey.experts)
    val chosen = ArrayList<String>()
    val sent = ArrayList<String>()
    var used = 0
    // In this order; a part that does not fit any more is left out whole and a smaller later one may still fit.
    for ((name, text) in sections) {
        if (text.isEmpty()) continue
        val cost = text.length + if (chosen.isEmpty()) 0 else 2
        if (used + cost > CodingAgentWorkshop.MAX_BRIEF_CHARS) continue
        chosen += text
        sent += name
        used += cost
    }
    val brief = if (chosen.isEmpty()) null else chosen.joinToString("\n\n")
    return CodingAgentWorkshopResult(brief, summary(survey, plan, sent), view(survey, plan, sent))
}

private fun planOutcome(survey: CodingWorkshop.Survey, job: CodingWorkshop.PlanJob?, end: CodingAgentPlanEnd?): CodingWorkshop.PlanOutcome {
    fun none(note: String) = CodingWorkshop.PlanOutcome(null, 0, null, null, note)
    if (job == null) return none(survey.planBlocker ?: CodingWorkshop.PLAN_NOT_MADE)
    return when (end) {
        null -> none(CodingWorkshop.PLAN_NOT_MADE)
        is CodingAgentPlanEnd.NotRun -> none(end.reason)
        CodingAgentPlanEnd.Stopped -> none(CodingWorkshop.PLAN_STOPPED)
        CodingAgentPlanEnd.Ran -> {
            val verdict = job.refinement.last()
            val rounds = verdict.round
            val note = when {
                verdict.status == CodingPlanRefinement.Status.DONE_CLEAN ->
                    "Plan auf dem Gerät erstellt und nach festen Regeln geprüft (Form, Zuständigkeit, Abdeckung, Mindestinhalt – " +
                        "nicht auf technische Richtigkeit): kein offener Punkt nach ${count(rounds, "Runde", "Runden")}."
                !verdict.status.finished || job.broke ->
                    "Plan nicht fertig: Die Planung auf dem Gerät brach nach ${count(rounds, "Runde", "Runden")} ab."
                verdict.status == CodingPlanRefinement.Status.DONE_NO_USABLE_PLAN ->
                    "Plan nicht erstellt: Das Modell auf dem Gerät lieferte in ${count(rounds, "Runde", "Runden")} keinen Plan " +
                        "im verlangten Format."
                else -> "Plan nicht mitgeschickt: Nach ${count(rounds, "Runde", "Runden")} hat der beste Plan noch " +
                    count(verdict.bestReview?.open ?: 0, "offenen Punkt", "offene Punkte") + "."
            }
            CodingWorkshop.PlanOutcome(verdict.status, rounds, verdict.best, verdict.bestReview, note)
        }
    }
}

private fun count(n: Int, one: String, many: String): String = "$n " + if (n == 1) one else many

private fun splitSection(split: CodingWorkSplit): String {
    if (split.packages.isEmpty() && split.mentionedWithoutFiles.isEmpty()) return ""
    val head = "Arbeitsaufteilung der Sprach-Experten (je Paket ein Experte, höchstens " +
        "${CodingWorkSplitter.MAX_FILES_PER_PACKAGE} Dateien):"
    val mentioned = if (split.mentionedWithoutFiles.isEmpty()) "" else
        "\nIm Auftrag genannt, ohne Datei: " + split.mentionedWithoutFiles.joinToString(", ") { it.label } + "."
    val full = buildString {
        append(head)
        split.packages.forEach { pkg ->
            append("\n- ").append(pkg.id).append(' ').append(pkg.language.label)
            if (pkg.generatedFiles) append(" (vom Werkzeug erzeugt; nur ändern, was der Auftrag nennt)")
            append(": ").append(pkg.files.joinToString(", "))
        }
        append(mentioned)
    }
    if (full.length <= CodingWorkshop.MAX_SPLIT_CHARS) return full
    // Whole, never cut: the short form names each expert and how much it has.
    return buildString {
        append(head)
        split.packages.groupBy { it.language }.forEach { (language, packages) ->
            append("\n- ").append(language.label).append(": ").append(count(packages.sumOf { it.files.size }, "Datei", "Dateien"))
                .append(" in ").append(count(packages.size, "Paket", "Paketen"))
        }
        append(mentioned)
    }
}

private val PROTECTED_REASON = mapOf(
    "PROTECTED_PIPELINE" to "Pipeline",
    "PROTECTED_SIGNING" to "Signatur",
    "PROTECTED_SECRET" to "Geheimnis",
    "PROTECTED_GENERATED_OR_DEPENDENCY" to "erzeugt oder Abhängigkeit",
    "PROTECTED_VERSION_CONTROL" to "Versionsverwaltung"
)

private fun protectedSection(split: CodingWorkSplit): String {
    val shielded = split.unassigned.filter { it.reason.startsWith("PROTECTED_") }
    if (shielded.isEmpty()) return ""
    return "Im Auftrag genannt, aber nach den Regeln der App geschützt (von der Werkstatt weder gelesen noch aufgeteilt):" +
        shielded.joinToString("") { "\n- " + it.display + " (" + (PROTECTED_REASON[it.reason] ?: "geschützt") + ")" }
}

private fun styleSection(styles: List<CodingWorkshop.StyleEntry>): String {
    val texts = styles.map { it.text }.filter { it.isNotEmpty() }
    if (texts.isEmpty()) return ""
    return "Stil des Bestands – so weiterschreiben, wo die Datei selbst nichts anderes zeigt:\n" + texts.joinToString("\n")
}

private fun planSection(plan: CodingPlan, split: CodingWorkSplit): String = buildString {
    append("Plan der Werkstatt (auf dem Gerät erstellt; nach festen Regeln geprüft – Form, Zuständigkeit, Abdeckung, ")
    append("Mindestinhalt –, nicht auf technische Richtigkeit):")
    plan.steps.forEachIndexed { index, step ->
        val pkg = split.packages.firstOrNull { it.files.toSet() == step.files.toSet() }
        append('\n').append(index + 1).append(". ").append(step.language.label).append(" · ")
            .append(pkg?.id ?: step.files.joinToString(", "))
            .append(": ").append(step.action).append(" – Prüfung: ").append(step.check)
    }
}

private fun rulesSection(language: CodingLanguage): String {
    val rules = CodingLanguageExperts.of(language).rules
    if (rules.isEmpty()) return ""
    return "Regeln des Experten für ${language.label}:" + rules.joinToString("") { "\n- $it" }
}

private fun commandsSection(languages: List<CodingLanguage>): String {
    val commands = languages.flatMap { CodingLanguageExperts.of(it).commands }.distinctBy { it.argv }
    if (commands.isEmpty()) return ""
    return "Prüfbefehle der Sprachen (nur, wo das Projekt sie hat):" + commands.joinToString("") { command ->
        "\n- " + command.argv.joinToString(" ") + (command.marker?.let { " (wenn das Projekt $it hat)" } ?: "")
    }
}

private fun summary(survey: CodingWorkshop.Survey, plan: CodingWorkshop.PlanOutcome, sent: List<String>): String = buildString {
    val split = survey.split
    val files = split.files.size
    append(when {
        survey.named == 0 -> "keine Datei des Auftrags im Ausgangsstand gefunden"
        files == 0 -> count(survey.named, "genannte Datei", "genannte Dateien") + ", keine davon für einen Sprach-Experten"
        else -> count(files, "Datei", "Dateien") + " in " + count(split.packages.size, "Paket", "Paketen") + " (" +
            split.languages.joinToString(", ") { it.label } + ")"
    })
    survey.styles.forEach { style ->
        append("; ").append(when (style.basis) {
            CodingWorkshop.BASIS_MEASURED ->
                "Stil gemessen an " + count(style.files, "${style.language.label}-Datei", "${style.language.label}-Dateien")
            CodingWorkshop.BASIS_CONVENTION -> "für ${style.language.label} die veröffentlichte Konvention (nichts gemessen)"
            else -> "für ${style.language.label} kein Stil messbar"
        })
    }
    append(". ").append(plan.note)
    if (plan.clean && "Plan" !in sent) append(" Er passt nicht mehr in die Hinweise und geht nicht mit.")
    survey.notes.firstOrNull { it == CodingWorkshop.NOTE_NO_LISTING || it == CodingWorkshop.NOTE_CUT_LISTING }
        ?.let { append(' ').append(it) }
    append(if (sent.isEmpty()) " Mitgeschickt wird nichts." else " Mitgeschickt: " + sent.joinToString(", ") + ".")
}

/** The state for `ContinuumCoding.show(state)` in assets/continuum-coding/index.html. */
private fun view(survey: CodingWorkshop.Survey, plan: CodingWorkshop.PlanOutcome, sent: List<String>): String {
    val split = survey.split
    val json = JSONObject()
        .put("goal", survey.task)
        .put("repository", survey.repository + " · Stand " + survey.baseSha.take(7))
        .put("packages", JSONArray().apply {
            split.packages.forEach { pkg ->
                put(JSONObject().put("language", pkg.language.label).put("id", pkg.id).put("files", JSONArray(pkg.files))
                    .put("chain", pkg.m8Chain?.name ?: JSONObject.NULL).put("generated", pkg.generatedFiles))
            }
        })
        .put("mentioned", JSONArray(split.mentionedWithoutFiles.map { it.label }))
        .put("styles", JSONArray().apply {
            survey.styles.forEach { style ->
                put(JSONObject().put("language", style.language.label).put("basis", style.basis).put("lines", JSONArray(style.lines)))
            }
        })
        .put("planNote", plan.note)
        .put("unassigned", JSONArray().apply {
            split.unassigned.forEach { put(JSONObject().put("display", it.display).put("reason", it.reason)) }
        })
        .put("omitted", split.omittedFiles)
        .put("notes", JSONArray(survey.notes))
        .put("sent", JSONArray(sent))
    if (plan.status != null) {
        val review = plan.review
        json.put("plan", JSONObject()
            .put("status", plan.status.name)
            .put("round", plan.round)
            .put("open", review?.open ?: 0)
            .put("blocking", review?.blocking ?: 0)
            .put("sent", plan.clean && "Plan" in sent)
            .put("steps", JSONArray().apply {
                plan.best?.steps?.forEach { step ->
                    put(JSONObject().put("expert", step.language.label).put("files", JSONArray(step.files))
                        .put("action", step.action).put("check", step.check))
                }
            })
            .put("findings", JSONArray().apply {
                review?.findings.orEmpty().groupingBy { it.code }.eachCount().forEach { (code, times) ->
                    put(JSONObject().put("code", code.name).put("count", times))
                }
            }))
    }
    return json.toString()
}

/**
 * Which files of the base commit an order names: whole paths, path endings ("ui/Main.kt", "index.html") and names
 * that are a file's base name ("MainActivity", "player_controller", or the word after "Klasse", "Datei", "Szene" …).
 * A name that fits more than [MAX_CANDIDATES] files is not guessed. Directories are no files of the order.
 */
internal object CodingNamedFiles {
    const val MAX_NAMED = CodingPlanCodec.MAX_STEPS * CodingPlanCodec.MAX_STEP_FILES
    const val MAX_CANDIDATES = CodingWorkSplitter.MAX_FILES_PER_PACKAGE

    class Found(val paths: List<String>, val notes: List<String>)

    private val TOKEN = Regex("[A-Za-z0-9_./+@-]+")
    private val EXTENSION = Regex("\\.([A-Za-z0-9]{1,10})$")
    private val CAMEL = Regex("[A-Z][a-z0-9]+(?:[A-Z][A-Za-z0-9]*)+")
    private val SNAKE = Regex("[a-z][a-z0-9]*(?:_[a-z0-9]+)+")
    private val MARKERS = setOf("klasse", "datei", "modul", "skript", "script", "szene", "komponente", "activity",
        "fragment", "interface", "objekt", "class", "file", "module", "scene", "component")
    /** Library names that look like a file: "Next.js" names a framework, not a file of the repository. */
    private val LIBRARIES = setOf("next", "node", "vue", "three", "d3", "chart", "express", "nuxt", "react", "angular",
        "ember", "backbone", "p5", "pixi", "phaser", "anime", "moment", "socket", "babylon", "alpine", "svelte")
    private val KNOWN_EXTENSIONS: Set<String> by lazy {
        CodingLanguageExperts.all.flatMap { it.sourceExtensions + it.companionExtensions }.map { it.lowercase() }.toSet()
    }

    /** A name as it may be shown: printable ASCII only, at most 80 characters. */
    fun shown(name: String): String = name.take(80).map { if (it.code in 0x20..0x7e && it != '"' && it != '`') it else '?' }
        .joinToString("") + if (name.length > 80) "…" else ""

    /** [repository] („Besitzer/Name“) is skipped where the order names it: it is the repository, not a file in it. */
    fun find(task: String, listing: CodingAgentRepositoryFiles?, repository: String? = null): Found {
        val paths = LinkedHashSet<String>()
        val notes = ArrayList<String>()
        var beyond = 0
        val all = listing?.paths.orEmpty()
        val known = all.toHashSet()
        val complete = listing?.complete == true
        val byBase: Map<String, List<String>> by lazy { all.groupBy { baseName(it) } }
        val byLowerBase: Map<String, List<String>> by lazy { all.groupBy { baseName(it).lowercase() } }
        fun take(candidates: List<String>) {
            for (path in candidates) {
                if (path in paths) continue
                if (paths.size >= MAX_NAMED) beyond++ else paths += path
            }
        }
        val tokens = TOKEN.findAll(task.take(CodingLanguageExperts.MAX_GOAL_CHARS)).map { it.value }.toList()
        for ((index, raw) in tokens.withIndex()) {
            val token = clean(raw)
            if (token.isEmpty() || token.none { it.isLetterOrDigit() } || token.equals(repository, ignoreCase = true)) continue
            val extension = EXTENSION.find(token)?.groupValues?.get(1)?.lowercase()?.takeIf { ext -> ext.any { it.isLetter() } }
            val pathLike = '/' in token || (extension != null && token.length > extension.length + 1)
            val afterMarker = index > 0 && clean(tokens[index - 1]).lowercase() in MARKERS
            val identifier = CAMEL.matches(token) || SNAKE.matches(token)
            if (pathLike) {
                val library = '/' !in token && extension == "js" && token.substringBeforeLast('.').lowercase() in LIBRARIES
                val fileName = '/' in token || extension in KNOWN_EXTENSIONS
                if (listing == null) {
                    // Unchecked: the caller counts it only once it could be read.
                    if (!library && fileName && CodingPathPolicy.verdict(token) !is CodingPathPolicy.Verdict.Invalid) take(listOf(token))
                    continue
                }
                val matches = if (token in known) listOf(token) else all.filter { it.endsWith("/$token") }.ifEmpty {
                    val lower = token.lowercase()
                    all.filter { path -> path.lowercase().let { it == lower || it.endsWith("/$lower") } }
                }
                if (matches.size in 1..MAX_CANDIDATES) take(matches)
                else if (matches.size > MAX_CANDIDATES) notes.add(tooMany(token, matches.size))
                // A directory or a library name is no file; a miss is only reported when the list was complete.
                else if (!library && complete && fileName && all.none { it.startsWith("$token/") })
                    notes.add("„${shown(token)}“ steht nicht in der Dateiliste des Ausgangsstands.")
            } else if (listing != null && (afterMarker || identifier)) {
                val candidates = if (identifier) byBase[token] else byLowerBase[token.lowercase()]
                val matches = candidates.orEmpty().filter { CodingLanguageExperts.detect(it).language != null }
                if (matches.size in 1..MAX_CANDIDATES) take(matches)
                else if (matches.size > MAX_CANDIDATES && afterMarker) notes.add(tooMany(token, matches.size))
            }
        }
        if (beyond > 0) notes.add("Der Auftrag nennt mehr als $MAX_NAMED Dateien; " +
            count(beyond, "weitere bleibt", "weitere bleiben") + " außen vor.")
        return Found(paths.toList(), notes)
    }

    private fun tooMany(token: String, matches: Int): String =
        "„${shown(token)}“ passt auf $matches Dateien – zu viele für eine Zuordnung; ein genauerer Pfad hilft."

    private fun clean(raw: String): String {
        var token = raw.trimEnd('.', '-', '/')
        while (token.startsWith("./")) token = token.removePrefix("./")
        return token.trimStart('/')
    }

    private fun baseName(path: String): String {
        val name = path.substringAfterLast('/')
        val dot = name.lastIndexOf('.')
        return if (dot > 0) name.substring(0, dot) else name
    }
}

/**
 * The plan loop's model: the app's on-device model, one reasoning pass per round. Never a cloud model: [onDevice] is
 * null when the owner chose Claude as the brain or nothing is loaded, and – as in the M8 planning and every local
 * turn – the pinned model must still be the loaded one before and after every pass.
 */
object CodingPlanModels {
    const val PASS_MILLIS = 60_000L

    fun onDevice(runtime: LocalModelRuntime, onDeviceBrain: () -> Boolean): CancellableAgentModel? {
        if (!onDeviceBrain()) return null
        val pinned = runtime.loadedModel ?: return null
        return passes(LocalModelReasoningAdapter(runtime), bound = {
            onDeviceBrain() && LocalTurnModelBinding.stillBound(pinned, runtime.loadedModel)
        })
    }

    /** One pass of [adapter] per reply; [bound] is checked before and after every pass. */
    internal fun passes(
        adapter: ContinuumReasoningAdapter,
        bound: () -> Boolean,
        clock: () -> Long = System::currentTimeMillis,
        id: String = "coding-plan-" + UUID.randomUUID().toString().replace("-", "").take(12)
    ): CancellableAgentModel = object : CancellableAgentModel {
        private val rounds = AtomicInteger()

        override fun cancelGeneration() = adapter.cancel()

        override fun generate(task: String, memories: List<MemoryRecord>, reflection: AgentReflection?,
                              toolObservations: List<AgentToolObservation>): AgentModelOutput {
            require(toolObservations.isEmpty()) { "CODING_PLAN_USES_NO_TOOLS" }
            check(bound()) { LocalTurnModelBinding.CHANGED }
            // The orchestrator hands the open points of the last round back as the reflection.
            val prompt = if (reflection == null) task else task + "\nResult of the last round: " + reflection.failure
            val result = try {
                adapter.execute(ReasoningPassRequest(id + "-" + rounds.incrementAndGet(), ReasoningPassRole.CANDIDATE, prompt,
                    CodingPlanCodec.MAX_CHARS, clock() + PASS_MILLIS))
            } catch (failure: Exception) {
                adapter.cancel()
                throw failure
            }
            check(bound()) { LocalTurnModelBinding.CHANGED }
            return AgentModelOutput(result.modelId, result.text)
        }
    }
}
