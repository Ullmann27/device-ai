package at.heinz.deviceai.voice

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.media.AudioManager
import android.widget.Toast
import at.heinz.deviceai.voice.dialog.DialogConductor
import at.heinz.deviceai.voice.dialog.DialogTiming
import at.heinz.deviceai.voice.dialog.SpokenControl
import at.heinz.deviceai.voice.dialog.SpokenVolume
import at.heinz.deviceai.voice.dialog.VoiceStore

/**
 * Android side of the dialogue course of the hands-free conversation ([DialogConductor]): the owner's settings, the
 * volume step for "Sprich lauter/leiser" and the settings dialogs. The activity keeps only the adapter to its voice
 * path. Nothing here sends, buys or renders anything; the settings live next to the existing conversation settings.
 */
internal object DialogCourseAndroid {
    private const val PREFS = "continuum-voice"
    const val KEY_FLOW = "dialog_flow"
    const val KEY_THINK_PAUSE = "dialog_think_pause_s"
    const val KEY_ASK_BACK = "dialog_ask_back"

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** Dialogue course on (default) or the classic course of the existing mode. */
    fun flowEnabled(context: Context): Boolean = prefs(context).getBoolean(KEY_FLOW, true)

    fun askBack(context: Context): Boolean = prefs(context).getBoolean(KEY_ASK_BACK, true)

    fun thinkPauseSeconds(context: Context): Int =
        DialogTiming.thinkPauseSeconds(prefs(context).getInt(KEY_THINK_PAUSE, DialogTiming.DEFAULT_THINK_PAUSE_S))

    /** The dialogue's settings; [silenceWindowMs] is the existing mode's window (owner choice or drive mode). */
    fun settings(context: Context, silenceWindowMs: Long, bargeIn: Boolean, assistantName: String): DialogConductor.Settings =
        DialogConductor.Settings(
            timing = DialogTiming(thinkPauseSeconds(context) * 1_000L, DialogConductor.listenWindowMs(silenceWindowMs)),
            askBack = askBack(context), bargeIn = bargeIn, names = SpokenControl.DEFAULT_NAMES + assistantName)

    data class VolumeStep(val sentence: String, val level: Int?)

    /**
     * One step on the stream the device voice and the network voice play on (media); the system slider shows it.
     * A fixed volume or a refused change is said as such, never claimed as done.
     */
    fun stepVolume(context: Context, louder: Boolean): VolumeStep {
        val audio = context.getSystemService(AudioManager::class.java)
        val stream = AudioManager.STREAM_MUSIC
        val before = runCatching { audio?.getStreamVolume(stream) }.getOrNull() ?: 0
        val after = runCatching {
            if (audio == null || audio.isVolumeFixed) null else {
                val target = SpokenVolume.next(before, audio.getStreamMaxVolume(stream), louder)
                if (target != before) audio.setStreamVolume(stream, target, AudioManager.FLAG_SHOW_UI)
                audio.getStreamVolume(stream)
            }
        }.getOrNull()
        return VolumeStep(SpokenVolume.sentence(louder, before, after), after)
    }

    /** The entries appended to the conversation settings, in this order (see [choose]). */
    fun items(context: Context): List<String> = listOf(
        "Gesprächsführung · " + if (flowEnabled(context)) "mit Denkpause, „Stopp“/„Warte“ und Rückfragen" else "klassisch",
        "Denkpause · " + DialogTiming.thinkPauseLabel(thinkPauseSeconds(context)),
        "Rückfragen („Wie bitte?“, „War das schon alles?“) · " + if (askBack(context)) "an" else "aus",
        "Feste Stimme ohne Netz · nicht eingerichtet")

    /** [index] into [items]. [changed] runs after every stored change; [flowOff] when the classic course is chosen. */
    fun choose(activity: Activity, index: Int, changed: () -> Unit, flowOff: () -> Unit) {
        when (index) {
            0 -> {
                val enable = !flowEnabled(activity)
                prefs(activity).edit().putBoolean(KEY_FLOW, enable).apply()
                if (!enable) flowOff()
                changed()
                Toast.makeText(activity, if (enable)
                    "Gesprächsführung an: Ich warte deine Denkpause ab, „Stopp“ bricht ab, „Warte“ gibt dir Zeit, " +
                        "„Gespräch beenden“ beendet. Bei Unklarem frage ich kurz nach."
                    else "Klassische Gesprächsführung: Nach deiner Sprechpause sende ich, „Stopp“ beendet das Gespräch.",
                    Toast.LENGTH_LONG).show()
            }
            1 -> showThinkPausePicker(activity, changed)
            2 -> {
                val enable = !askBack(activity)
                prefs(activity).edit().putBoolean(KEY_ASK_BACK, enable).apply()
                changed()
                Toast.makeText(activity, if (enable) "Rückfragen sind an: Bei Unklarem frage ich kurz nach."
                    else "Rückfragen sind aus: Ich frage nicht nach, auch wenn ich unsicher bin.", Toast.LENGTH_LONG).show()
            }
            3 -> showFixedVoiceInfo(activity)
        }
    }

    /** How long the conversation waits after a sentence that sounds finished before it works on it. */
    private fun showThinkPausePicker(activity: Activity, changed: () -> Unit) {
        val choices = DialogTiming.THINK_PAUSE_CHOICES_S
        AlertDialog.Builder(activity).setTitle("Denkpause im Gesprächsmodus")
            .setSingleChoiceItems(choices.map { DialogTiming.thinkPauseLabel(it) }.toTypedArray(),
                choices.indexOf(thinkPauseSeconds(activity))) { dialog, which ->
                val seconds = choices.getOrNull(which) ?: return@setSingleChoiceItems
                prefs(activity).edit().putInt(KEY_THINK_PAUSE, seconds).apply()
                changed()
                dialog.dismiss()
                Toast.makeText(activity, DialogTiming.thinkPauseLabel(seconds) +
                    ". Klingt dein Satz unfertig, warte ich länger; „Warte“ gibt dir mehr Zeit.", Toast.LENGTH_LONG).show()
            }.setNegativeButton("Schließen", null).show()
    }

    /**
     * Honest status of the fixed voice without network ([VoiceStore]): the fixed sentences would have to be rendered
     * once by the voice service, which uses characters of the owner's account. Nothing is rendered or bought here.
     */
    fun fixedVoiceInfo(): String {
        val pack = VoiceStore.phrasePack()
        return "Ohne Netz kann deine ElevenLabs-Stimme nur Sätze sprechen, die vorher einmal bei ElevenLabs erzeugt und " +
            "auf dem Gerät gespeichert wurden. Vorgesehen sind ${pack.size} feste Sätze (Rückfragen, Hinweise, kurze " +
            "Lebenszeichen) mit zusammen ${pack.sumOf { it.spoken.length }} Zeichen.\n\n" +
            "Dieses einmalige Erzeugen verbraucht Zeichen deines ElevenLabs-Kontingents und ist deshalb nicht " +
            "eingeschaltet – das entscheidest du. Bis dahin spricht ohne Netz die Gerätestimme, und Rückfragen im " +
            "Gespräch spreche ich immer mit der Gerätestimme."
    }

    private fun showFixedVoiceInfo(activity: Activity) {
        AlertDialog.Builder(activity).setTitle("Feste Stimme ohne Netz").setMessage(fixedVoiceInfo())
            .setPositiveButton("Verstanden", null).show()
    }
}
