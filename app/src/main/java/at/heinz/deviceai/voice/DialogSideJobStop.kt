package at.heinz.deviceai.voice

import at.heinz.deviceai.cognitive.ContinuousConversationMode
import at.heinz.deviceai.voice.dialog.SpokenControl

/**
 * Coordinator's decision (18.12.2026): which spoken words of the dialogue course end the work that runs beside the
 * answer – an area job on the device (the case file's build, a quote check) and an order of the coding workshop still
 * being prepared.
 *
 * Only the classic stop words of the hands-free conversation do ([ContinuousConversationMode.command] = STOP: „Stopp“,
 * „Stop“, „Halt“, „Ende“, „Beenden“, „Gespräch beenden“, „Gespräch stoppen“, „Gesprächsmodus beenden“,
 * „Gesprächsmodus aus“, „Beende das Gespräch“), exactly the words that ended such work before the dialogue course
 * existed. The dialogue course's other words – „Sei still“, „Sei ruhig“, „Ruhe“, „Das reicht“, „Hör auf“, „Schluss“,
 * „Schluss für heute“ – end only the speaking or the conversation. They are said to the voice, often while the owner
 * waits for that very job: ending a read of the case file or a coding preparation on „Ruhe“ would throw away work
 * nobody asked to stop. The assistant's name in front and courtesy words count as in the dialogue course („Jarvis,
 * stopp“, „Stopp bitte“). A mission and the document desk keep deciding by their own words; this does not touch them.
 * Text analysis only: it starts, stops and grants nothing.
 */
object DialogSideJobStop {
    /** Said at once when such a word really ended a job; the job's own closing message follows when its worker returns. */
    const val ACKNOWLEDGEMENT = "Ich breche das ab."

    /** True when [spoken] is a classic stop word (with [names] of the assistant and courtesy words around it). */
    fun endsDeviceWork(spoken: String?, names: Set<String> = SpokenControl.DEFAULT_NAMES): Boolean {
        val words = spoken?.let { SpokenControl.normalized(it, names) } ?: return false
        return ContinuousConversationMode.command(words) == ContinuousConversationMode.Command.STOP
    }
}
