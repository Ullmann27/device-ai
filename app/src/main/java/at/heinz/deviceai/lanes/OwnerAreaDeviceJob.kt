package at.heinz.deviceai.lanes

import at.heinz.deviceai.cognitive.OwnerDocumentDialogue

/*
 * What an area lane may read and compute ON THE DEVICE through [OwnerAreaHost]: the documents read in this
 * conversation, their pages, and the model on the device. Nothing here goes online or to the cloud brain.
 */

/**
 * A document read in this conversation. [uri]: where its file can be read again (null when not known).
 * [keptPage]: the page's text as the reader kept it (1-based; bounded, so a long document is only partly there).
 */
internal class OwnerAreaDocument(
    val name: String,
    val pageCount: Int,
    val textState: OwnerDocumentDialogue.TextState,
    val uri: String?,
    val keptPage: (Int) -> String? = { null }
) {
    /** Two references to the same reading of the same file have the same key. */
    val key: String get() = "$name\u0000$pageCount\u0000${uri.orEmpty()}"
}

/** One page as an area job reads it. Only [Text] carries anything. */
internal sealed interface OwnerAreaPage {
    /** [fromFile]: read from the file itself now; false: the text the reader kept when the document was opened. */
    data class Text(val text: String, val fromFile: Boolean) : OwnerAreaPage
    /** The page has no text layer (a scan) or is empty. */
    data object NoText : OwnerAreaPage
    /** Neither the file nor the kept text has this page. [reason] is for the owner. */
    data class Unreadable(val reason: String) : OwnerAreaPage
}

/** Whether the model on the device can answer an area job now. */
internal enum class OwnerAreaDeviceModel {
    READY,
    /** The owner chose Claude (cloud) as brain: an area job that must stay on the device asks no model. */
    CLOUD_CHOSEN,
    NOT_LOADED
}

/** [complete]: the model finished its answer; otherwise [failure] says why (the text may be a part). */
internal class OwnerAreaGeneration(val text: String, val failure: String?, val complete: Boolean)

/** What the Activity lends a running area job. Every call is made on the job's worker thread. */
internal interface OwnerAreaDeviceJob {
    /** true once the owner stopped the job; the work ends at its next step. */
    fun cancelled(): Boolean

    /** A visible work step of the job („AKTE · Klage, Abschnitt 2 von 5“); a later call replaces it. */
    fun step(label: String)

    /** Page [page] (1-based) of [document]: from the file when it can be read again, else the kept text. */
    fun readPage(document: OwnerAreaDocument, page: Int): OwnerAreaPage

    /** How many UTF-8 bytes a prompt for [generate] may have. */
    fun promptBudgetBytes(): Int

    /**
     * One text-only answer of the model ON THE DEVICE. Never the cloud: with Claude chosen as brain the call is
     * refused (failure [CLOUD_REFUSED]) and nothing is sent. Throws a CancellationException after a stop.
     */
    fun generate(prompt: String, maxOutputBytes: Int, deadlineMillis: Long): OwnerAreaGeneration

    companion object {
        const val CLOUD_REFUSED = "CLOUD_BRAIN_CHOSEN"
        const val NOT_LOADED = "DEVICE_MODEL_NOT_LOADED"
    }
}
