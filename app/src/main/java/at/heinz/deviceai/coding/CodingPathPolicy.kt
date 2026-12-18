package at.heinz.deviceai.coding

import java.util.Locale

/**
 * Which repository paths the coding experts may be handed at all. Pure rules, no file access.
 *
 * A path is repository-relative with `/` separators. Three outcomes:
 * - [Verdict.Usable]: an ordinary file an expert may read and plan for.
 * - [Verdict.Protected]: a real path the experts never plan changes for (version-control internals, build output,
 *   dependencies, pipeline and release definitions, signing material, secrets). The reason is a stable code for the
 *   report.
 * - [Verdict.Invalid]: not a safe repository-relative path (absolute, traversal, control characters, characters
 *   outside the conservative set, a part that starts with a dash, oversize). Such a path is never shown to a model.
 *
 * The protected set is at least as strict as the two contracts that already exist in this repository, and stricter
 * where they are silent:
 * - the read rule of the M8 worker (`UNREADABLE` / `isReadablePath` in `.github/continuum/coding-agent-loop.mjs`):
 *   the segments `.git`, `node_modules`, `build`, `dist`, `secret(s)`, `credential(s)`, `private`, `owner-data`,
 *   `keystore(s)` anywhere, the words secret, token, credential, password and keystore anywhere in the path, and the
 *   endings `.jks`, `.p12`, `.pem`, `.key`, `.env`, `.properties`;
 * - rule 4 of the cloud agents' fixed prompt (`codingagents/CodingAgentPrompt.kt`): workflows and every other CI or
 *   pipeline definition, wherever it lies, secrets, signing files and key stores, signing and release settings.
 *
 * The character set keeps quotes, backticks, angle brackets, backslashes, control and line characters and non-ASCII
 * letters out, so a path can never leave the line or the quoted place it is printed in. It can still be a sequence of
 * words: wherever a path reaches a model it is presented as data, never as an instruction.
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

    private val SEGMENT = Regex("[A-Za-z0-9_.+@()\\[\\]-]+(?: [A-Za-z0-9_.+@()\\[\\]-]+)*")

    private val VCS_SEGMENTS = setOf(".git", ".hg", ".svn")
    /** Never read by the M8 worker, wherever they stand – also as the file name itself. */
    private val M8_GENERATED_SEGMENTS = setOf("node_modules", "build", "dist")
    /** Directories of generated output, caches and environments. */
    private val GENERATED_DIRECTORIES = setOf("out", ".gradle", ".godot", ".idea", "__pycache__", ".venv", "venv", "target")

    /** Directories whose whole content defines a pipeline or a release. */
    private val PIPELINE_DIRECTORIES = setOf(".circleci", ".buildkite", ".woodpecker", ".drone", ".teamcity", ".azure-pipelines",
        "fastlane")
    /** Pipeline and release definitions, recognised by their name in any directory. */
    private val PIPELINE_FILES = setOf(".gitlab-ci.yml", ".gitlab-ci.yaml", "azure-pipelines.yml", "azure-pipelines.yaml",
        "bitbucket-pipelines.yml", "bitbucket-pipelines.yaml", ".travis.yml", ".travis.yaml", ".drone.yml", ".drone.yaml",
        ".woodpecker.yml", ".woodpecker.yaml", "appveyor.yml", "appveyor.yaml", ".appveyor.yml", ".appveyor.yaml",
        "cloudbuild.yml", "cloudbuild.yaml", "codemagic.yml", "codemagic.yaml", "bitrise.yml", "bitrise.yaml", "buildspec.yml",
        "buildspec.yaml", ".cirrus.yml", ".cirrus.yaml", "wercker.yml", "render.yaml", "render.yml")

    private val SIGNING_EXTENSIONS = setOf("jks", "keystore", "p12", "pfx", "pem", "key", "p8", "crt", "cer", "der",
        "mobileprovision", "gpg")
    private val SIGNING_SEGMENTS = setOf("keystore", "keystores")
    /** Signing and release settings of an Android build (passwords, SDK and signing paths). */
    private val SIGNING_NAMES = setOf("signing.properties", "local.properties")
    /** Anywhere in the path, in any case (M8 worker: secret, token, credential, password, keystore). */
    private val SECRET_WORD = Regex("secret|credential|password|passwd|token|apikey|api_key|api-key|private[-_]?key")
    private val SECRET_SEGMENTS = setOf("secrets", "secret", "credentials", "credential", "private", "owner-data")
    private val SECRET_EXTENSIONS = setOf("env", "properties", "kdbx", "ovpn")
    private val SECRET_NAMES = setOf(".env", ".netrc", ".npmrc", ".pypirc", ".htpasswd", ".git-credentials",
        "google-services.json", "googleservice-info.plist")
    private val SSH_KEY_NAME = Regex("id_(?:rsa|dsa|ecdsa|ed25519)(?:[._-].*)?")

    fun verdict(path: String): Verdict {
        if (path.isEmpty()) return Verdict.Invalid(REASON_EMPTY)
        if (path.length > MAX_PATH_CHARS) return Verdict.Invalid(REASON_TOO_LONG)
        if (path.startsWith("/") || path.startsWith("~") || (path.length >= 2 && path[1] == ':')) {
            return Verdict.Invalid(REASON_ABSOLUTE)
        }
        val segments = path.split('/')
        if (segments.size > MAX_SEGMENTS) return Verdict.Invalid(REASON_TOO_DEEP)
        for (segment in segments) {
            if (segment == "." || segment == "..") return Verdict.Invalid(REASON_TRAVERSAL)
            // Empty segments ("a//b", trailing slash) and anything outside the conservative set, including
            // backslashes, control characters, quotes and non-ASCII letters.
            if (!SEGMENT.matches(segment)) return Verdict.Invalid(REASON_CHARACTERS)
            if (segment.endsWith(".") || segment.endsWith(" ")) return Verdict.Invalid(REASON_CHARACTERS)
            // A leading dash could be read as an option where the path – or its part below a project directory –
            // is placed into a fixed command line.
            if (segment.startsWith("-")) return Verdict.Invalid(REASON_CHARACTERS)
        }
        val lower = segments.map { it.lowercase(Locale.ROOT) }
        val name = lower.last()
        val whole = lower.joinToString("/")
        val extension = name.substringAfterLast('.', "")
        if (lower.any { it in VCS_SEGMENTS }) return Verdict.Protected(REASON_VCS)
        if (lower.any { it in M8_GENERATED_SEGMENTS } || lower.dropLast(1).any { it in GENERATED_DIRECTORIES }) {
            return Verdict.Protected(REASON_GENERATED)
        }
        if (isPipeline(lower)) return Verdict.Protected(REASON_PIPELINE)
        if (extension in SIGNING_EXTENSIONS || lower.any { it in SIGNING_SEGMENTS } || whole.contains("keystore") ||
            name in SIGNING_NAMES) {
            return Verdict.Protected(REASON_SIGNING)
        }
        if (name in SECRET_NAMES || name.startsWith(".env.") || extension in SECRET_EXTENSIONS || SSH_KEY_NAME.matches(name) ||
            lower.any { it in SECRET_SEGMENTS } || SECRET_WORD.containsMatchIn(whole) ||
            name.startsWith("service-account") || name.startsWith("serviceaccount")) {
            return Verdict.Protected(REASON_SECRET)
        }
        return Verdict.Usable
    }

    fun usable(path: String): Boolean = verdict(path) == Verdict.Usable

    private fun isPipeline(lower: List<String>): Boolean {
        val name = lower.last()
        for (index in 0 until lower.size - 1) {
            // .github/workflows and .github/actions (composite actions) – also in a nested project.
            if (lower[index] == ".github" && (lower[index + 1] == "workflows" || lower[index + 1] == "actions")) return true
            if (lower[index] == ".gitlab" && lower[index + 1] == "ci") return true
        }
        if (lower.dropLast(1).any { it in PIPELINE_DIRECTORIES }) return true
        return name in PIPELINE_FILES || name == "jenkinsfile" || name.startsWith("jenkinsfile.")
    }
}
