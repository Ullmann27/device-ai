package at.heinz.deviceai.documents.studio

import at.heinz.deviceai.cognitive.OwnerDeliverable

/**
 * What the document studio's lane ([OwnerDocumentLane]) needs of the app beyond [at.heinz.deviceai.lanes.OwnerAreaHost]:
 * the result of the chat, the model path the document desk already uses, the stage and the Android print dialog.
 * Implemented once in AgentActivity; a test drives the lane with a fake and no Android.
 *
 * Threading: every method is called on the UI thread and calls its callbacks on the UI thread.
 * [afterSpeech] and [cloudBrain] have defaults (at once; the model on the device), so a fake needs neither.
 */
internal interface StudioDevice {
    /**
     * What „das“ means right now – the same choice the work tools make for „Speichere das als PDF“: the result that
     * is the subject of the chat, the open document's draft, the last answer worth keeping. [unpointed]: the owner
     * said no pointing word („Mach mir eine Präsentation“); then an older result that is no longer the subject is
     * not taken. Null when there is nothing.
     */
    fun subject(unpointed: Boolean): OwnerDeliverable?

    /** From now on [result] is what „speichere das als Word“ and „schick das per Mail“ refer to. */
    fun adopt(result: OwnerDeliverable)

    /** true when the language model on the device is loaded and can write. */
    fun modelReady(): Boolean

    /** The size the model's prompt may have. */
    fun promptBudgetBytes(): Int

    /**
     * The model writes the text of [prompt] on the single work lane, as the document desk's summaries are written:
     * with a visible step, stoppable with „Stopp“, bounded in time and length. [done] is always called.
     */
    fun write(request: String, prompt: String, done: (StudioWriting) -> Unit)

    /**
     * Shows and speaks [text] as the lane's answer to [request]. Holo-deck directives in it (`[[GROSS balken | …]]`)
     * become the preview on the stage and are neither shown as text nor spoken.
     */
    fun show(request: String, text: String)

    /**
     * Opens Android's print dialog for [job]: the owner chooses „Als PDF speichern“ with the folder, or a printer.
     * Nothing is saved or printed without his choice there. [done] gets what Android reports about the job.
     */
    fun print(job: StudioPrintJob, done: (StudioPrintOutcome) -> Unit)

    /**
     * Runs [action] once the answer just shown has been spoken – at once without a voice, after at most about 12 s
     * with one. The print dialog takes the whole screen and Android pauses the app under it: opened at once, it would
     * cut the spoken answer off and cover the preview it talks about. [action] is not run after „Stopp“, after a
     * change of conversation or when the app closes.
     */
    fun afterSpeech(action: () -> Unit) = action()

    /**
     * true when the owner's cloud brain answers instead of the model on the device (setting „Modelle → Gehirn“):
     * [write] then goes to the cloud brain, and the studio must not call the text a draft of the model on the device.
     */
    fun cloudBrain(): Boolean = false
}

/** What the model wrote; [failure] is the runtime's reason (thermal, refused) or null. */
internal data class StudioWriting(val text: String, val failure: String?, val complete: Boolean, val end: End) {
    enum class End { FINISHED, STOPPED, SESSION_CHANGED }
}

/** One page to print: [name] is the job's name in the dialog and the suggested file name. */
internal class StudioPrintJob(val name: String, val html: String, val template: StudioTemplate)

/** What Android reported about a print job. */
internal sealed interface StudioPrintOutcome {
    /** Android reports the job as done: saved as PDF or printed, as the owner chose in the dialog. */
    data object Completed : StudioPrintOutcome
    /** The owner closed the dialog without saving or printing, or cancelled the job. */
    data object Cancelled : StudioPrintOutcome
    /** The job was handed to Android but is not done yet (a printer that is busy, a long document). */
    data object Pending : StudioPrintOutcome
    data class Failed(val reason: String) : StudioPrintOutcome
    /** The dialog could not be opened at all (no print service, no WebView). */
    data class Unavailable(val reason: String) : StudioPrintOutcome
}
