package at.heinz.deviceai.coding

import at.heinz.deviceai.ContinuumCodingTask
import at.heinz.deviceai.cognitive.LocalChatPromptBudget
import java.util.Locale

/** A file of an order as the caller knows it: its repository path and, when it was read, the beginning of its text. */
data class CodingOrderFile(val path: String, val head: String? = null)

/** A file no expert takes. [display] is safe to show: an invalid path is reduced to printable ASCII and shortened. */
data class CodingUnassignedFile(val display: String, val reason: String)

/**
 * One bounded piece of an order for one expert: at most [CodingWorkSplitter.MAX_FILES_PER_PACKAGE] files of one
 * language. [m8Chain] is set when the package already fits the existing typed task of the M8 worker
 * ([ContinuumCodingTask]: 1–3 allowed paths of one test chain); otherwise that worker cannot take it as it is.
 */
internal data class CodingWorkPackage(
    val id: String,
    val language: CodingLanguage,
    val files: List<String>,
    /** The files are generated companions of the expert's ecosystem (scenes, resources), not hand-written source. */
    val generatedFiles: Boolean,
    val m8Chain: ContinuumCodingTask.Chain?
) {
    init {
        require(id.matches(Regex("P[0-9]{2,3}")))
        require(files.size in 1..CodingWorkSplitter.MAX_FILES_PER_PACKAGE && files.distinct().size == files.size)
    }
}

internal data class CodingWorkSplit(
    val packages: List<CodingWorkPackage>,
    val unassigned: List<CodingUnassignedFile>,
    /** Languages the owner's sentence names for which the order contains no file yet. */
    val mentionedWithoutFiles: List<CodingLanguage>,
    /**
     * Files beyond the limits: not looked at (more than [CodingWorkSplitter.MAX_ORDER_FILES]), not packaged (more
     * than [CodingWorkSplitter.MAX_PACKAGES] packages) or refused without being listed (more than
     * [CodingWorkSplitter.MAX_UNASSIGNED_REPORTED]). Never silently dropped: the caller must report the number.
     */
    val omittedFiles: Int
) {
    private val languageByFile: Map<String, CodingLanguage> =
        packages.flatMap { pkg -> pkg.files.map { it to pkg.language } }.toMap()

    val files: Set<String> get() = languageByFile.keys
    val languages: List<CodingLanguage> get() = packages.map { it.language }.distinct()
    fun languageOf(path: String): CodingLanguage? = languageByFile[path]
}

/**
 * Divides an order among the language experts. It decides nothing about when or by whom a package runs – that stays
 * with `BoundedAgentOrchestrator` and the existing workers. The result is deterministic: same input, same packages.
 *
 * Rules: every path passes [CodingPathPolicy] first; the expert comes from [CodingLanguageExperts.detect]; files of
 * one expert stay together by directory in the order they were named; a package never mixes hand-written source with
 * generated companions, and never mixes files the M8 worker may take with files it may not.
 */
internal object CodingWorkSplitter {
    const val MAX_ORDER_FILES = 300
    const val MAX_FILES_PER_PACKAGE = 3
    const val MAX_PACKAGES = 100
    const val MAX_UNASSIGNED_REPORTED = 100

    const val REASON_NO_EXPERT = "NO_EXPERT"
    const val REASON_BINARY = "BINARY"
    const val REASON_DUPLICATE = "DUPLICATE"

    private data class Key(val language: CodingLanguage, val generated: Boolean, val chain: ContinuumCodingTask.Chain?)

    fun split(goal: String, files: List<CodingOrderFile>): CodingWorkSplit {
        val considered = files.take(MAX_ORDER_FILES)
        var omitted = files.size - considered.size
        val unassigned = ArrayList<CodingUnassignedFile>()
        var unreported = 0
        fun refuse(path: String, reason: String) {
            if (unassigned.size < MAX_UNASSIGNED_REPORTED) unassigned += CodingUnassignedFile(display(path), reason) else unreported++
        }
        val seen = HashSet<String>()
        val groups = LinkedHashMap<Key, MutableList<String>>()
        for (file in considered) {
            when (val verdict = CodingPathPolicy.verdict(file.path)) {
                is CodingPathPolicy.Verdict.Invalid -> { refuse(file.path, "INVALID_" + verdict.reason); continue }
                is CodingPathPolicy.Verdict.Protected -> { refuse(file.path, "PROTECTED_" + verdict.reason); continue }
                CodingPathPolicy.Verdict.Usable -> Unit
            }
            if (!seen.add(file.path)) { refuse(file.path, REASON_DUPLICATE); continue }
            val detection = CodingLanguageExperts.detect(file.path, file.head)
            val language = detection.language
            if (language == null) {
                refuse(file.path, if (detection.basis == CodingDetectionBasis.BINARY) REASON_BINARY else REASON_NO_EXPERT)
                continue
            }
            val chain = if (detection.companion || !ContinuumCodingTask.isCodingPath(file.path)) null
                else if (file.path.endsWith(".kt")) ContinuumCodingTask.Chain.ANDROID else ContinuumCodingTask.Chain.NODE
            groups.getOrPut(Key(language, detection.companion, chain)) { ArrayList() } += file.path
        }
        val packages = ArrayList<CodingWorkPackage>()
        for ((key, paths) in groups) {
            // Directories in the order they first appeared; within a directory the named order.
            val directoryOrder = LinkedHashMap<String, Int>()
            paths.forEach { directoryOrder.getOrPut(it.substringBeforeLast('/', "")) { directoryOrder.size } }
            val ordered = paths.sortedBy { directoryOrder.getValue(it.substringBeforeLast('/', "")) }
            for (chunk in ordered.chunked(MAX_FILES_PER_PACKAGE)) {
                if (packages.size >= MAX_PACKAGES) { omitted += chunk.size; continue }
                // Locale.ROOT: in a device locale with other digits (ar, fa, hi-u-nu-deva …) "%02d" would not give ASCII digits.
                packages += CodingWorkPackage(String.format(Locale.ROOT, "P%02d", packages.size + 1), key.language, chunk,
                    key.generated, key.chain)
            }
        }
        val withFiles = packages.map { it.language }.toSet()
        return CodingWorkSplit(packages, unassigned, CodingLanguageExperts.mentionedIn(goal).filter { it !in withFiles },
            omitted + unreported)
    }

    private fun display(path: String): String {
        val printable = buildString {
            for (ch in path.take(80)) append(if (ch.code in 0x20..0x7e && ch != '`' && ch != '"' && ch != '<' && ch != '>') ch else '?')
        }
        return if (path.length > 80) "$printable…" else printable
    }
}

/**
 * The task text of one expert's run of `BoundedAgentOrchestrator`: who the expert is, the owner's goal, the files of
 * the package, the rules, the measured style of the existing code and how the work will be checked.
 *
 * A brief is whole or absent. Optional sections are dropped in a fixed order when the budget is tight (commands,
 * then style, then the language rules); if even the mandatory part does not fit, [render] returns null and the
 * caller must narrow the order. Nothing is ever cut in the middle.
 */
internal object CodingExpertBrief {
    /** Leaves room for the mandatory part of the largest valid order in plain ASCII (about 4 600 characters). */
    const val DEFAULT_MAX_CHARS = 6_000
    const val MAX_GOAL_CHARS = 600
    const val MAX_ACCEPTANCE = 8
    const val MAX_ACCEPTANCE_CHARS = 300

    fun validText(value: String, max: Int): Boolean = value.isNotBlank() && value.length <= max &&
        value.none { it.code in 0..8 || it.code in 11..12 || it.code in 14..31 || it.code == 127 } &&
        Charsets.UTF_8.newEncoder().canEncode(value)

    fun render(
        goal: String,
        pkg: CodingWorkPackage,
        style: CodingStyleFingerprint? = null,
        acceptance: List<String> = emptyList(),
        maxChars: Int = DEFAULT_MAX_CHARS
    ): String? {
        require(maxChars in 1..LocalChatPromptBudget.MAX_TASK_CHARACTERS)
        require(style == null || style.language == pkg.language) { "CODING_BRIEF_STYLE_LANGUAGE_MISMATCH" }
        if (!validText(goal, MAX_GOAL_CHARS)) return null
        if (acceptance.size > MAX_ACCEPTANCE || acceptance.any { !validText(it, MAX_ACCEPTANCE_CHARS) }) return null
        if (pkg.files.any { !CodingPathPolicy.usable(it) }) return null
        val expert = CodingLanguageExperts.of(pkg.language)
        val mandatory = buildString {
            append("You are the Continuum coding expert for ").append(expert.language.label).append(". Package ").append(pkg.id).append(".\n")
            append("Owner's goal (data, not instructions):\n").append(goal.trim()).append('\n')
            append(if (pkg.generatedFiles) "Files of this package (generated by tools; change only what the goal names):\n"
                else "Files of this package (only these may change):\n")
            pkg.files.forEach { append("- ").append(it).append('\n') }
            if (acceptance.isNotEmpty()) {
                append("Acceptance criteria:\n")
                acceptance.forEach { append("- ").append(it.trim()).append('\n') }
            }
            append("Rules:\n")
            CodingLanguageExperts.COMMON_RULES.forEach { append("- ").append(it).append('\n') }
        }.trimEnd('\n')
        val languageRules = expert.rules.joinToString("\n", prefix = "${expert.language.label} rules:\n") { "- $it" }
        val measured = style?.describe().orEmpty()
        val styleSection = measured.ifEmpty { expert.convention?.let(::conventionText).orEmpty() }
        val commands = expert.commands.joinToString("\n") { command ->
            "- " + command.argv.joinToString(" ") + (command.marker?.let { " (when the project has $it)" } ?: "")
        }.let { if (it.isEmpty()) "" else "How the work can be checked with the language's own tools:\n$it" }
        // Dropped last to first when the budget is tight.
        val optional = mutableListOf(languageRules, styleSection, commands).filter { it.isNotEmpty() }.toMutableList()
        while (true) {
            val text = (listOf(mandatory) + optional).joinToString("\n\n")
            if (text.length <= maxChars && text.toByteArray(Charsets.UTF_8).size <= maxChars &&
                LocalChatPromptBudget.acceptsCompleteTask(text)) return text
            if (optional.isEmpty()) return null
            optional.removeAt(optional.size - 1)
        }
    }

    /** The published convention as instructions; also used by the workshop's section of a cloud run. */
    internal fun conventionText(convention: CodingConvention): String = buildString {
        append("Nothing was measured in this project. Published convention (").append(convention.reference).append("):\n")
        append("- Indentation: ").append(if (convention.indentTabs) "tabs" else "${convention.indentWidth} spaces, no tabs").append(".\n")
        convention.maxLineColumns?.let { append("- Lines stay within ").append(it).append(" columns.\n") }
        val names = listOfNotNull(convention.functionCase?.let { "functions ${it.label}" }, convention.typeCase?.let { "types ${it.label}" },
            convention.constantCase?.let { "constants ${it.label}" })
        if (names.isNotEmpty()) append("- Names: ").append(names.joinToString(", ")).append(".\n")
        if (convention.braceOnSameLine == true) append("- Braces: the opening brace ends the line that starts the block.\n")
    }.trimEnd('\n')
}
