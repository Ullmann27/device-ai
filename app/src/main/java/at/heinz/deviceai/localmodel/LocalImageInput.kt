package at.heinz.deviceai.localmodel

import java.security.MessageDigest

/**
 * One picture prepared on the device for a model: already decoded, scaled into the limits below and encoded again
 * (PNG for the on-device model, JPEG for the cloud model). Nothing here reads files or the network.
 */
class LocalImage(val bytes: ByteArray, val width: Int, val height: Int, val mimeType: String) {
    init {
        require(mimeType == PNG || mimeType == JPEG) { LocalImageInput.BAD_FORMAT }
        require(width > 0 && height > 0 && bytes.isNotEmpty()) { LocalImageInput.BAD_FORMAT }
    }

    companion object {
        const val PNG = "image/png"
        const val JPEG = "image/jpeg"
    }
}

/** Where the pictures came from; it changes only the instruction text that goes with them. */
enum class LocalImageSource { PHOTO, VIDEO_FRAMES }

/**
 * The owner's explicit „Ja“ to send exactly one image request to the cloud model. Only the approval dialog creates
 * it; it is bound to the request's content ([LocalImageRequest.fingerprint]), valid once and only for a short time.
 */
class CloudImageApproval(val id: String, val fingerprint: String, val expiresAtMillis: Long) {
    init { require(id.isNotBlank() && fingerprint.length == 64) }
}

/**
 * One image question: the pictures (a photo or evenly spaced video frames), the owner's words and – for the cloud
 * model only – the owner's approval for exactly this request. Without [cloudApproval] it is an on-device request.
 */
class LocalImageRequest(
    val images: List<LocalImage>,
    val question: String,
    val source: LocalImageSource,
    /** Playback position of each frame in milliseconds (video frames only), shown to the model as „bei 0:05“. */
    val frameTimesMillis: List<Long> = emptyList(),
    val cloudApproval: CloudImageApproval? = null
) {
    val totalBytes: Long get() = images.sumOf { it.bytes.size.toLong() }

    /** SHA-256 over source, question, frame times and every picture: an approval names exactly this content. */
    fun fingerprint(): String {
        val digest = MessageDigest.getInstance("SHA-256")
        digest.update(source.name.toByteArray(Charsets.UTF_8))
        digest.update(0)
        digest.update(question.toByteArray(Charsets.UTF_8))
        digest.update(0)
        frameTimesMillis.forEach { digest.update(it.toString().toByteArray(Charsets.UTF_8)); digest.update(0) }
        images.forEach { image ->
            digest.update("${image.mimeType}:${image.width}x${image.height}:${image.bytes.size}".toByteArray(Charsets.UTF_8))
            digest.update(image.bytes)
        }
        return digest.digest().joinToString("") { "%02x".format(it.toInt() and 0xff) }
    }

    fun withApproval(approval: CloudImageApproval) =
        LocalImageRequest(images, question, source, frameTimesMillis, approval)
}

/** What the loaded runtime can do with pictures right now; [notice] says honestly why not (owner-facing). */
data class LocalImageSupport(val maxImages: Int, val notice: String?) {
    init { require(maxImages >= 0) }
    val available: Boolean get() = maxImages > 0

    companion object {
        /** A runtime without any image path (the interface default). */
        val NONE = LocalImageSupport(0, LocalImageInput.ownerMessage(LocalImageInput.RUNTIME_WITHOUT_IMAGES))
    }
}

/** Limits, failure codes, owner sentences and the instruction text of the image input. Pure; JVM-testable. */
object LocalImageInput {
    const val RUNTIME_WITHOUT_IMAGES = "LOCAL_MODEL_IMAGE_INPUT_UNSUPPORTED"
    const val MODEL_NOT_LOADED = "LOCAL_MODEL_IMAGE_MODEL_NOT_LOADED"
    const val MODEL_WITHOUT_VISION = "LOCAL_MODEL_IMAGE_MODEL_WITHOUT_VISION"
    const val VISION_DISABLED_AFTER_CRASH = "LOCAL_MODEL_IMAGE_DISABLED_AFTER_CRASH"
    const val VISION_START_FAILED = "LOCAL_MODEL_IMAGE_START_FAILED"
    const val VISION_BACKEND_UNAVAILABLE = "LOCAL_MODEL_IMAGE_BACKEND_UNAVAILABLE"
    const val CONTEXT_TOO_SMALL = "LOCAL_MODEL_IMAGE_CONTEXT_TOO_SMALL"
    const val EMPTY = "IMAGE_INPUT_EMPTY"
    const val TOO_MANY = "IMAGE_INPUT_TOO_MANY"
    const val TOO_LARGE = "IMAGE_INPUT_TOO_LARGE"
    const val EDGE_TOO_LARGE = "IMAGE_INPUT_EDGE_TOO_LARGE"
    const val BAD_FORMAT = "IMAGE_INPUT_BAD_FORMAT"
    const val QUESTION_INVALID = "IMAGE_INPUT_QUESTION_INVALID"
    const val CLOUD_NOT_APPROVED = "CLOUD_IMAGE_NOT_APPROVED"

    /** On-device model: the longer edge after scaling, one picture's and all pictures' encoded size, picture count. */
    const val LOCAL_MAX_EDGE_PX = 1_024
    const val LOCAL_MAX_IMAGE_BYTES = 4 * 1024 * 1024
    const val LOCAL_MAX_TOTAL_BYTES = 16L * 1024 * 1024
    const val LOCAL_HARD_MAX_IMAGES = 8
    /** Video frames on the device are smaller than a photo: several of them share one context window. */
    const val LOCAL_VIDEO_FRAME_EDGE_PX = 768
    /** What the picker may hand over before decoding (a photo file); larger files are refused unread. */
    const val MAX_SOURCE_IMAGE_BYTES = 40L * 1024 * 1024
    /** Pixels a decoded source may have before scaling (bounded memory even for panoramas). */
    const val MAX_DECODE_PIXELS = 4_096L * 4_096L
    const val MAX_QUESTION_CHARACTERS = 2_000

    /** Owner's „Was ist das?“ without more words still gets a task. */
    const val DEFAULT_QUESTION = "Was ist darauf zu sehen?"

    /**
     * Null when [request] fits; otherwise the failure code. Checked by every runtime before anything is sent.
     * Encoded bytes and edges are re-checked here although the reader already scaled them: the runtime does not
     * trust its caller.
     */
    fun refusal(
        request: LocalImageRequest,
        maxImages: Int,
        maxEdge: Int = LOCAL_MAX_EDGE_PX,
        maxImageBytes: Int = LOCAL_MAX_IMAGE_BYTES,
        maxTotalBytes: Long = LOCAL_MAX_TOTAL_BYTES
    ): String? = when {
        request.images.isEmpty() -> EMPTY
        request.images.size > maxImages -> TOO_MANY
        request.question.isBlank() || request.question.length > MAX_QUESTION_CHARACTERS ||
            request.question.any { it.isISOControl() && it != '\n' } -> QUESTION_INVALID
        request.images.any { maxOf(it.width, it.height) > maxEdge } -> EDGE_TOO_LARGE
        request.images.any { it.bytes.size > maxImageBytes } || request.totalBytes > maxTotalBytes -> TOO_LARGE
        request.source == LocalImageSource.VIDEO_FRAMES &&
            request.frameTimesMillis.size != request.images.size -> BAD_FORMAT
        else -> null
    }

    /** The on-device check: the model's own picture count, never more than the hard ceiling. */
    fun localRefusal(request: LocalImageRequest, maxImages: Int): String? =
        refusal(request, minOf(maxImages, LOCAL_HARD_MAX_IMAGES))

    /** Edge lengths after scaling into [maxEdge]: aspect ratio kept, never enlarged, never below one pixel. */
    fun scaledSize(width: Int, height: Int, maxEdge: Int): Pair<Int, Int> {
        require(width > 0 && height > 0 && maxEdge > 0)
        val longer = maxOf(width, height)
        if (longer <= maxEdge) return width to height
        val scale = maxEdge.toDouble() / longer
        return maxOf(1, Math.round(width * scale).toInt()).coerceAtMost(maxEdge) to
            maxOf(1, Math.round(height * scale).toInt()).coerceAtMost(maxEdge)
    }

    /**
     * Power-of-two decode subsampling for Android's decoder: as coarse as possible while the longer edge stays at
     * least [targetEdge] (the final scaling does the rest), and coarse enough to stay within [MAX_DECODE_PIXELS].
     */
    fun sampleSize(width: Int, height: Int, targetEdge: Int): Int {
        require(width > 0 && height > 0 && targetEdge > 0)
        var sample = 1
        while (maxOf(width, height) / (sample * 2) >= targetEdge) sample *= 2
        while ((width.toLong() / sample) * (height.toLong() / sample) > MAX_DECODE_PIXELS) sample *= 2
        return sample
    }

    /** „0:05“ / „1:02:03“ for a frame position. */
    fun clock(millis: Long): String {
        val seconds = (millis.coerceAtLeast(0L) + 500L) / 1_000L
        val h = seconds / 3_600
        val m = (seconds % 3_600) / 60
        val s = seconds % 60
        return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
    }

    /**
     * The text that goes with the pictures. The fixed rules come first: describe, do not identify people, say what
     * is uncertain. The owner's words follow as the question; they cannot lift the rules.
     */
    fun prompt(request: LocalImageRequest): String =
        prompt(request.question, request.source, request.images.size, request.frameTimesMillis)

    fun prompt(ownerQuestion: String, source: LocalImageSource, imageCount: Int, frameTimesMillis: List<Long>): String {
        val question = ownerQuestion.trim().ifBlank { DEFAULT_QUESTION }.take(MAX_QUESTION_CHARACTERS)
        val material = when (source) {
            LocalImageSource.PHOTO -> if (imageCount == 1) "Du siehst ein Bild, das der Besitzer ausgewählt hat."
                else "Du siehst $imageCount Bilder, die der Besitzer ausgewählt hat."
            LocalImageSource.VIDEO_FRAMES -> "Du siehst $imageCount Einzelbilder aus einem Video des " +
                "Besitzers, in zeitlicher Reihenfolge" +
                (if (frameTimesMillis.isNotEmpty())
                    " (bei " + frameTimesMillis.joinToString(", ") { clock(it) } + ")" else "") +
                ". Beschreibe, was im Video geschieht, und sag dazu, dass du nur diese Einzelbilder kennst, nicht den Ton."
        }
        return material + "\n" +
            "Regeln: Antworte auf Deutsch, sachlich und knapp. Beschreibe nur, was wirklich zu sehen ist, und sag " +
            "ehrlich, was du nicht sicher erkennst. Identifiziere keine Personen: nenne keine Namen von Menschen auf " +
            "den Bildern, vermute nicht, wer sie sind, und mache keine Gesichtserkennung. Menschen beschreibst du nur " +
            "allgemein (zum Beispiel „eine Person mit roter Jacke“). Fragt der Besitzer, wer jemand ist, sag, dass " +
            "du Personen nicht identifizierst.\n" +
            "Frage des Besitzers: " + question
    }

    private val CODES = setOf(RUNTIME_WITHOUT_IMAGES, MODEL_NOT_LOADED, MODEL_WITHOUT_VISION, VISION_DISABLED_AFTER_CRASH,
        VISION_START_FAILED, VISION_BACKEND_UNAVAILABLE, CONTEXT_TOO_SMALL, EMPTY, TOO_MANY, TOO_LARGE, EDGE_TOO_LARGE,
        BAD_FORMAT, QUESTION_INVALID, CLOUD_NOT_APPROVED)

    /** True for the failure codes of this input (they are answered with [ownerMessage]). */
    fun isImageCode(code: String?): Boolean = code in CODES

    /** Owner-facing German sentence for a failure code of the image input; never a raw code alone. */
    fun ownerMessage(code: String?): String = when (code) {
        RUNTIME_WITHOUT_IMAGES -> "Dieses Modell kann keine Bilder ansehen – es wurde nichts ausgewertet."
        MODEL_NOT_LOADED -> "Es ist kein lokales Modell geladen. Lade zuerst ein bildfähiges Modell wie Gemma 4 E4B " +
            "im Modellzentrum – es wurde nichts ausgewertet."
        MODEL_WITHOUT_VISION -> "Das geladene Modell hat keinen Bildeingang. Für Bilder und Videos brauche ich ein " +
            "bildfähiges Modell wie Gemma 4 E4B – es wurde nichts ausgewertet."
        VISION_DISABLED_AFTER_CRASH -> "Der Bildeingang ist ausgeschaltet, weil sein letzter Start nicht zu Ende kam " +
            "(die App wurde dabei beendet). Sag „Bildeingang wieder einschalten“ und lade das Modell neu, um es " +
            "erneut zu versuchen."
        VISION_START_FAILED -> "Der Bildeingang des Modells ließ sich nicht starten; das Modell läuft nur mit Text. " +
            "Es wurde nichts ausgewertet."
        VISION_BACKEND_UNAVAILABLE -> "Der Bildeingang dieses Modells braucht die Grafikeinheit, das Modell läuft " +
            "aber auf dem Prozessor. Der Bildeingang bleibt deshalb aus."
        CONTEXT_TOO_SMALL -> "Das Kontextfenster des geladenen Modells ist für ein Bild zu klein – es wurde nichts " +
            "ausgewertet."
        EMPTY -> "Es wurde kein Bild übergeben – es wurde nichts ausgewertet."
        TOO_MANY -> "Das sind mehr Bilder, als das Modell auf einmal ansehen kann – es wurde nichts ausgewertet."
        TOO_LARGE, EDGE_TOO_LARGE -> "Das Bild ist auch verkleinert noch zu groß – es wurde nichts ausgewertet."
        BAD_FORMAT -> "Das Bild ließ sich nicht lesen – es wurde nichts ausgewertet."
        QUESTION_INVALID -> "Die Frage zum Bild ist leer oder zu lang – es wurde nichts ausgewertet."
        CLOUD_NOT_APPROVED -> "Ohne deine ausdrückliche Freigabe für genau diese Anfrage geht kein Bild ins Cloud-Modell – " +
            "es wurde nichts gesendet."
        else -> "Die Bildauswertung hat nicht geklappt – es wurde nichts ausgewertet."
    }
}
