package at.heinz.deviceai.localmodel

import com.anthropic.models.beta.messages.BetaBase64ImageSource
import com.anthropic.models.beta.messages.BetaContentBlockParam
import com.anthropic.models.beta.messages.BetaImageBlockParam
import com.anthropic.models.beta.messages.BetaMessageParam
import java.util.Base64
import java.util.Locale
import java.util.UUID

/** Approval ids that were already used once; an approval can never send a second request. */
class ClaudeImageApprovals {
    private val spent = HashSet<String>()

    /** True exactly once per id. */
    @Synchronized
    fun spend(id: String): Boolean = spent.add(id)
}

/**
 * Pictures for the cloud model (long videos: evenly spaced frames). Builds the request blocks, estimates tokens and
 * cost for the approval dialog and checks the owner's single-use approval. Pure apart from the SDK value types;
 * JVM-testable. Nothing here sends anything.
 */
object ClaudeImageRequest {
    /** Longer edge of a frame sent to the cloud; JPEG. Smaller than the API's ceiling to keep tokens and cost low. */
    const val CLOUD_MAX_EDGE_PX = 1_280
    const val CLOUD_MAX_IMAGES = 20
    /** Encoded bytes per picture and per request (base64 adds a third; the request stays far below its limit). */
    const val CLOUD_MAX_IMAGE_BYTES = 3 * 1024 * 1024
    const val CLOUD_MAX_TOTAL_BYTES = 20L * 1024 * 1024
    const val MAX_OUTPUT_TOKENS = 4_000
    /** Expected answer length for the cost estimate (the bound above is the most it may cost). */
    const val EXPECTED_OUTPUT_TOKENS = 1_200
    const val APPROVAL_VALID_MILLIS = 10 * 60_000L
    /** Visual tokens per picture: ceil(w/28)·ceil(h/28), at most this many (current models, high-resolution tier). */
    const val MAX_VISUAL_TOKENS_PER_IMAGE = 4_784
    private const val PATCH_PX = 28

    const val SYSTEM = "Du wertest für den Besitzer der Android-App Continuum Bilder aus, die er selbst ausgewählt " +
        "hat (Fotos oder Einzelbilder aus seinem Video). Antworte auf Deutsch, sachlich und knapp. Beschreibe nur, was " +
        "zu sehen ist, und sag, was unsicher ist. Identifiziere niemals Personen: keine Namen, keine Vermutungen, wer " +
        "jemand ist, keine Gesichtserkennung; Menschen nur allgemein beschreiben. Fragt der Besitzer danach, sag, dass " +
        "du Personen nicht identifizierst."

    /** The owner's „Ja“ in the dialog: bound to exactly this content, valid once for [APPROVAL_VALID_MILLIS]. */
    fun approve(request: LocalImageRequest, nowMillis: Long, id: String = UUID.randomUUID().toString()): CloudImageApproval =
        CloudImageApproval(id, request.fingerprint(), nowMillis + APPROVAL_VALID_MILLIS)

    /**
     * Null when [request] may be sent; otherwise the failure code. The approval must exist, name exactly this
     * content, be unexpired and unused – it is spent by this check, so a second request with it is refused even
     * if the first one failed later. The cloud limits apply on top.
     */
    fun refusal(request: LocalImageRequest, approvals: ClaudeImageApprovals, nowMillis: Long): String? {
        val approval = request.cloudApproval ?: return LocalImageInput.CLOUD_NOT_APPROVED
        if (approval.fingerprint != request.fingerprint() || nowMillis > approval.expiresAtMillis)
            return LocalImageInput.CLOUD_NOT_APPROVED
        LocalImageInput.refusal(request, CLOUD_MAX_IMAGES, CLOUD_MAX_EDGE_PX, CLOUD_MAX_IMAGE_BYTES,
            CLOUD_MAX_TOTAL_BYTES)?.let { return it }
        if (!approvals.spend(approval.id)) return LocalImageInput.CLOUD_NOT_APPROVED
        return null
    }

    fun visualTokens(width: Int, height: Int): Long {
        require(width > 0 && height > 0)
        val patches = ((width + PATCH_PX - 1) / PATCH_PX).toLong() * ((height + PATCH_PX - 1) / PATCH_PX).toLong()
        return minOf(patches, MAX_VISUAL_TOKENS_PER_IMAGE.toLong())
    }

    /** Input tokens of the request: pictures plus question, rules and system text (characters / 3, rounded up). */
    fun estimatedInputTokens(request: LocalImageRequest): Long =
        request.images.sumOf { visualTokens(it.width, it.height) } +
            (LocalImageInput.prompt(request).length + SYSTEM.length + 2L) / 3

    /** Cost estimate for the approval dialog in nano-USD, with the app's price table (an estimate, not a bill). */
    fun estimatedCostNanoUsd(request: LocalImageRequest, model: ClaudeModel): Long {
        val input = estimatedInputTokens(request)
        return ClaudePricing.costNanoUsd(model.id, model.id, ClaudeTokenUsage(input, EXPECTED_OUTPUT_TOKENS.toLong()))
    }

    /**
     * Estimate before the frames exist (approval dialog of a long video): [frames] pictures of the video's size
     * scaled into the cloud edge (1280×720 assumed when the file does not say), plus question, rules and system text.
     */
    fun estimatedFramesCostNanoUsd(frames: Int, width: Int?, height: Int?, question: String,
                                   framePositionsMillis: List<Long>, model: ClaudeModel): Long {
        require(frames >= 0)
        val (w, h) = LocalImageInput.scaledSize(width?.takeIf { it > 0 } ?: 1_280, height?.takeIf { it > 0 } ?: 720,
            CLOUD_MAX_EDGE_PX)
        val text = LocalImageInput.prompt(question, LocalImageSource.VIDEO_FRAMES, frames, framePositionsMillis)
        val input = frames * visualTokens(w, h) + (text.length + SYSTEM.length + 2L) / 3
        return ClaudePricing.costNanoUsd(model.id, model.id, ClaudeTokenUsage(input, EXPECTED_OUTPUT_TOKENS.toLong()))
    }

    /** „etwa 0,12 US-Dollar“; tiny amounts are named as such instead of „0,00“. */
    fun costLabel(nanoUsd: Long): String {
        val dollars = nanoUsd / 1_000_000_000.0
        return if (dollars < 0.01) "unter 1 US-Cent"
        else "etwa " + String.format(Locale.GERMANY, "%.2f", dollars) + " US-Dollar"
    }

    /** Characters the ledger books when a STOP ends the request before the API reported its usage. */
    fun approximateCharacters(request: LocalImageRequest): Int {
        val characters = estimatedInputTokens(request) * 3
        return characters.coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
    }

    /** Pictures first (base64), then the question with the fixed rules – one user turn, no history. */
    fun blocks(request: LocalImageRequest): List<BetaContentBlockParam> =
        request.images.map { image ->
            BetaContentBlockParam.ofImage(BetaImageBlockParam.builder().source(
                BetaBase64ImageSource.builder()
                    .data(Base64.getEncoder().encodeToString(image.bytes))
                    .mediaType(if (image.mimeType == LocalImage.PNG) BetaBase64ImageSource.MediaType.IMAGE_PNG
                        else BetaBase64ImageSource.MediaType.IMAGE_JPEG)
                    .build()).build())
        } + BetaContentBlockParam.ofText(LocalImageInput.prompt(request))

    fun message(request: LocalImageRequest): BetaMessageParam =
        BetaMessageParam.ofUserOfContentBlockParams(blocks(request))
}
