package at.heinz.deviceai.vision

import at.heinz.deviceai.ContinuumUiCopy
import at.heinz.deviceai.localmodel.DeviceLocalOnlyText
import at.heinz.deviceai.localmodel.LocalImageInput
import at.heinz.deviceai.localmodel.LocalModelThermalGuard

/** Owner-facing sentences of the image input around the model's answer. Pure; JVM-testable. */
object ImageAnswerText {
    const val IDENTIFY_REFUSAL = "Personen auf Bildern identifiziere ich nicht – keine Namen, keine Vermutungen und " +
        "keine Gesichtserkennung. Ich kann dir aber beschreiben, was auf einem Bild zu sehen ist: Sag zum Beispiel " +
        "„Was ist auf dem Foto?“."
    const val NO_PHOTO_CHOSEN = "Kein Bild gewählt – es wurde nichts ausgewertet."
    const val NO_VIDEO_CHOSEN = "Kein Video gewählt – es wurde nichts ausgewertet."
    const val PICKER_UNAVAILABLE = "Die Android-Fotoauswahl ist auf diesem Gerät nicht verfügbar – es wurde nichts gelesen."
    const val BUSY = "Ich bin gerade mit etwas anderem beschäftigt – es wurde nichts ausgewertet. Frag gleich noch einmal."
    const val NO_FRAMES = "Aus dem Video ließ sich kein Einzelbild lesen – es wurde nichts ausgewertet."
    const val EMPTY_ANSWER = "Das Modell hat zu den Bildern keinen Text erzeugt."
    const val VISION_REENABLED = "Der Bildeingang ist wieder freigegeben. Er startet beim nächsten Laden des Modells – " +
        "lade es dazu im Modellzentrum neu."
    const val VISION_WAS_ON = "Der Bildeingang war nicht ausgeschaltet."
    const val CLOUD_DECLINED = "Gut, das Video geht nicht ans Cloud-Modell – es wurde nichts gesendet."
    const val SHORT_VIDEO_NEEDS_LOCAL = " Kurze Videos (bis eine Minute) werte ich nur auf dem Gerät aus."
    const val LONG_VIDEO_HINT = "Auf dem Gerät kann ich gerade keine Bilder ansehen. Ein langes Video (über eine Minute) " +
        "kann ich nach deiner ausdrücklichen Freigabe als Einzelbilder an das Cloud-Modell geben – wähle es aus oder " +
        "brich die Auswahl ab."
    /** In front of a coarse on-device answer to a long video. */
    const val COARSE_NOTE = "Grobe Auswertung auf dem Gerät: Das Video ist lang, ich habe nur wenige Einzelbilder angesehen."
    /** A picture came back from the picker, but its question is gone (STOP, another chat, a newer question). */
    const val SELECTION_LOST = "Die Auswahl gehört zu keiner offenen Bild- oder Videofrage mehr – es wurde nichts " +
        "ausgewertet. Stell die Frage bitte noch einmal."

    /** Answer as shown and spoken; [note] (if any) stands in front of it as its own paragraph. */
    fun answer(modelText: String, note: String?): String {
        val text = modelText.trim().take(MAX_ANSWER_CHARACTERS)
        return if (note.isNullOrBlank()) text else note + "\n\n" + text
    }

    /**
     * An answer about the owner's picture or video stays on this device (Gegenprüfung Paket 8): it is marked for the
     * cloud brain's last check, so a later cloud request that carries it is refused before any network use
     * ([DeviceLocalOnlyText]), and the caller speaks it with the device voice only (allowMaya = false) – never as
     * speech text to ElevenLabs. Returns [answer] unchanged.
     */
    fun keepOnDevice(answer: String): String {
        DeviceLocalOnlyText.remember(answer)
        return answer
    }

    /** The honest sentence for a failed or refused image request; nothing was evaluated or sent. */
    fun failure(code: String?): String = when {
        LocalImageInput.isImageCode(code) -> LocalImageInput.ownerMessage(code)
        LocalModelThermalGuard.isThermal(code) -> LocalModelThermalGuard.ownerMessage(code)
        code == "LOCAL_MODEL_CONTEXT_UNVERIFIED_OR_FULL" ->
            "Die Bilder passen nicht in das Kontextfenster des Modells – es wurde nichts ausgewertet."
        else -> ContinuumUiCopy.modelFailure(code)
    }

    private const val MAX_ANSWER_CHARACTERS = 6_000
}
