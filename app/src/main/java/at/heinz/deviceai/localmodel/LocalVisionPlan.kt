package at.heinz.deviceai.localmodel

/**
 * What the model file itself declares for pictures, read with LiteRT-LM's ModelInfo when the model is loaded:
 * whether it has a vision input at all, on which backends its vision part runs and how many tokens one picture may
 * take (0 or null: the file does not say).
 */
data class LocalVisionDeclaration(
    val vision: Boolean,
    val backends: Set<LocalModelBackend>,
    val tokensPerImage: Int?
)

/**
 * The image input of one loaded engine. [backend] null means the engine was started without a vision part and
 * [notice] (a failure code of [LocalImageInput]) says why; otherwise the engine was configured for [maxImages]
 * pictures per request, each reserved with [tokensPerImage] context tokens.
 */
data class LocalVisionPlan(
    val backend: LocalModelBackend?,
    val maxImages: Int,
    val tokensPerImage: Int,
    val notice: String?
) {
    init { require(maxImages >= 0 && tokensPerImage >= 0) }
    val enabled: Boolean get() = backend != null && maxImages > 0

    companion object {
        fun off(code: String?) = LocalVisionPlan(null, 0, 0, code)
    }
}

/** Load-time decision whether and how the vision part is started. Pure; JVM-testable. */
object LocalVisionPlanner {
    /** Reserved per picture when the file does not state its own vision budget (conservative assumption). */
    const val DEFAULT_TOKENS_PER_IMAGE = 560
    /** Room for the owner's question and the fixed rules that go with the pictures. */
    const val QUESTION_RESERVE = 256
    private const val MAX_TOKENS_PER_IMAGE = 4_096

    /**
     * Only a file that declares VISION gets a vision backend and an image count – never a guess. The vision part
     * runs on the text backend when the file allows that; a GPU-only vision part is not started next to a CPU text
     * engine (that combination is not tested on a device and the GPU may just have failed). The picture count is
     * what the context window holds next to the tool-free preface, the framing, the question and a minimal answer.
     */
    fun plan(
        declaration: LocalVisionDeclaration?,
        textBackend: LocalModelBackend,
        contextTokens: Int,
        disabledAfterCrash: Boolean
    ): LocalVisionPlan {
        if (declaration == null || !declaration.vision) return LocalVisionPlan.off(LocalImageInput.MODEL_WITHOUT_VISION)
        if (disabledAfterCrash) return LocalVisionPlan.off(LocalImageInput.VISION_DISABLED_AFTER_CRASH)
        val backend = when {
            declaration.backends.isEmpty() || textBackend in declaration.backends -> textBackend
            LocalModelBackend.CPU in declaration.backends -> LocalModelBackend.CPU
            else -> return LocalVisionPlan.off(LocalImageInput.VISION_BACKEND_UNAVAILABLE)
        }
        val perImage = declaration.tokensPerImage?.takeIf { it in 1..MAX_TOKENS_PER_IMAGE } ?: DEFAULT_TOKENS_PER_IMAGE
        val room = contextTokens - LocalNativePromptBudget.TOOL_FREE_PREFACE_RESERVE -
            LocalNativePromptBudget.FRAMING_RESERVE - LocalNativePromptBudget.MIN_ANSWER_RESERVE - QUESTION_RESERVE
        val images = if (room <= 0) 0 else minOf(LocalImageInput.LOCAL_HARD_MAX_IMAGES, room / perImage)
        if (images < 1) return LocalVisionPlan.off(LocalImageInput.CONTEXT_TOO_SMALL)
        return LocalVisionPlan(backend, images, perImage, null)
    }
}

/** Durable markers of the vision start guard (Android: SharedPreferences with commit()). */
interface LocalVisionStartStore {
    /** SHA-256 of the model whose vision start is running; survives a process that dies inside the start. */
    var pendingModel: String?
    /** Model files whose vision part is switched off after an interrupted start. */
    var disabledModels: Set<String>
}

/**
 * Crash-loop guard for the vision part, like the accelerator guard: Gemma is restored automatically at app start,
 * so a native crash while the engine initializes its vision part would end every start of the app. The marker is
 * written before that native start and removed after it; a marker that is still there at the next load means the
 * process died inside the start, and the vision part of that model file stays off until the owner says
 * „Bildeingang wieder einschalten“. Text keeps working either way.
 */
class LocalVisionStartGuard(private val store: LocalVisionStartStore) {
    /** At load: settles an interrupted start, then says whether vision may be started for [modelSha]. */
    @Synchronized
    fun admit(modelSha: String): Boolean {
        val interrupted = store.pendingModel
        if (interrupted != null) {
            store.disabledModels = store.disabledModels + interrupted
            store.pendingModel = null
        }
        return modelSha !in store.disabledModels
    }

    @Synchronized
    fun starting(modelSha: String) { store.pendingModel = modelSha }

    @Synchronized
    fun ended() { store.pendingModel = null }

    @Synchronized
    fun disabled(modelSha: String): Boolean = modelSha in store.disabledModels

    /** Owner: „Bildeingang wieder einschalten“. True when something was switched off before. */
    @Synchronized
    fun reenable(): Boolean {
        val wasOff = store.disabledModels.isNotEmpty() || store.pendingModel != null
        store.disabledModels = emptySet()
        store.pendingModel = null
        return wasOff
    }
}
