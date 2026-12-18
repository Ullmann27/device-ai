package at.heinz.deviceai.coding

/**
 * Which repository paths the coding experts may be handed at all. Pure rules, no file access.
 *
 * A path is repository-relative with `/` separators. Three outcomes:
 * - [Verdict.Usable]: an ordinary file an expert may read and plan for.
 * - [Verdict.Protected]: a real path the experts never plan changes for (version-control internals, build output,
 *   dependencies, pipeline definitions, signing material, secrets). The reason is a stable code for the report.
 * - [Verdict.Invalid]: not a safe repository-relative path (absolute, traversal, control characters, characters
 *   outside the conservative set, oversize). Such a path is never shown to a model.
 *
 * The protected set follows the two contracts that already exist in this repository: the read rule of the M8 worker
 * (`isReadablePath` in `.github/continuum/coding-agent-loop.mjs`) and rule 4 of the cloud agents' fixed prompt
 * (`codingagents/CodingAgentPrompt.kt`: workflows, secrets, signing and release files). It only ever narrows.
 */
object CodingPathPolicy {
    const val MAX_PATH_CHARS = 240
    const val MAX_SEGMENTS = 24

    sealed interface Verdict {
        data object Usable : Verdict
        data class Protected(val reason: String) : Verdict
        data class Invalid(val reason: String) : Verdict
    }

    const val REASON_EMPTY = "EMPTY"
    const val REASON_TOO_LONG = "TOO_LONG"
    const val REASON_ABSOLUTE = "ABSOLUTE"
    const val REASON_TRAVERSAL = "TRAVERSAL"
    const val REASON_CHARACTERS = "CHARACTERS"
    const val REASON_TOO_DEEP = "TOO_DEEP"
    const val REASON_VCS = "VERSION_CONTROL"
    const val REASON_GENERATED = "GENERATED_OR_DEPENDENCY"
    const val REASON_PIPELINE = "PIPELINE"
    const val REASON_SIGNING = "SIGNING"
    const val REASON_SECRET = "SECRET"

    /** Conservative on purpose: a path is later placed inside a model prompt, so it must not be able to carry text. */
    private val SEGMENT = Regex("[A-Za-z0-9_.+@()\\[\\]-]+(?: [A-Za-z0-9_.+@()\\[\\]-]+)*")

    private val VCS_SEGMENTS = setOf(".git", ".hg", ".svn")
    private val GENERATED_SEGMENTS = setOf("node_modules", "build", "dist", "out", ".gradle", ".godot", ".idea",
        "__pycache__", ".venv", "venv", "target")
    private val SIGNING_EXTENSIONS = setOf("jks", "keystore", "p12", "pfx", "pem", "key", "crt", "cer", "der", "mobileprovision")
    private val SIGNING_NAMES = setOf("keystore.properties", "signing.properties", "local.properties")
    private val SECRET_WORD = Regex("(?i)(secret|credential|password|passwd|token|apikey|api_key|private[-_]?key)")
    private val SECRET_SEGMENTS = setOf("secrets", "secret", "credentials", "private", "owner-data")

    fun verdict(path: String): Verdict {
        if (path.isEmpty()) return Verdict.Invalid(REASON_EMPTY)
        if (path.length > MAX_PATH_CHARS) return Verdict.Invalid(REASON_TOO_LONG)
        if (path.startsWith("/") || path.startsWith("~") || (path.length >= 2 && path[1] == ':')) {
            return Verdict.Invalid(REASON_ABSOLUTE)
        }
        // A leading dash could be read as an option where a path is later placed into a fixed command line.
        if (path.startsWith("-")) return Verdict.Invalid(REASON_CHARACTERS)
        val segments = path.split('/')
        if (segments.size > MAX_SEGMENTS) return Verdict.Invalid(REASON_TOO_DEEP)
        for (segment in segments) {
            if (segment == "." || segment == "..") return Verdict.Invalid(REASON_TRAVERSAL)
            // Empty segments ("a//b", trailing slash) and anything outside the conservative set, including
            // backslashes, control characters, quotes and non-ASCII letters.
            if (!SEGMENT.matches(segment)) return Verdict.Invalid(REASON_CHARACTERS)
            if (segment.endsWith(".") || segment.endsWith(" ")) return Verdict.Invalid(REASON_CHARACTERS)
        }
        val lower = segments.map { it.lowercase() }
        val name = lower.last()
        if (lower.any { it in VCS_SEGMENTS }) return Verdict.Protected(REASON_VCS)
        if (lower.dropLast(1).any { it in GENERATED_SEGMENTS }) return Verdict.Protected(REASON_GENERATED)
        if (isPipeline(lower)) return Verdict.Protected(REASON_PIPELINE)
        if (name.substringAfterLast('.', "") in SIGNING_EXTENSIONS || name in SIGNING_NAMES || name.contains("keystore")) {
            return Verdict.Protected(REASON_SIGNING)
        }
        if (name == ".env" || name.startsWith(".env.") || name == ".netrc" || name == ".npmrc" ||
            lower.dropLast(1).any { it in SECRET_SEGMENTS } || SECRET_WORD.containsMatchIn(name)) {
            return Verdict.Protected(REASON_SECRET)
        }
        return Verdict.Usable
    }

    fun usable(path: String): Boolean = verdict(path) == Verdict.Usable

    private fun isPipeline(lower: List<String>): Boolean {
        val name = lower.last()
        if (lower.size >= 3 && lower[0] == ".github" && lower[1] == "workflows") return true
        if (lower.size >= 2 && lower[0] == ".circleci") return true
        if (lower.size >= 3 && lower[0] == ".gitlab" && lower[1] == "ci") return true
        return lower.size == 1 && (name == ".gitlab-ci.yml" || name == ".gitlab-ci.yaml" || name == "jenkinsfile" ||
            name == "azure-pipelines.yml" || name == "bitbucket-pipelines.yml" || name == "render.yaml")
    }
}
