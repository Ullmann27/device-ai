package at.heinz.deviceai.vision

import at.heinz.deviceai.cognitive.InternetAccessMode
import at.heinz.deviceai.localmodel.ClaudeImageRequest
import at.heinz.deviceai.localmodel.LocalImageInput

/**
 * May video frames be OFFERED to the cloud model at all? Checked before the approval dialog is shown; if not, the
 * owner hears the honest reason and nothing is sent. Passing this is never the approval itself: that is the owner's
 * „Ja“ in the dialog, for exactly one request. Pure; JVM-testable.
 */
object CloudImageAdmission {
    data class State(
        /** The owner's words forbid the internet for this turn („nur lokal“, „ohne Internet“). */
        val ownerVeto: Boolean,
        val internetMode: InternetAccessMode,
        val online: Boolean,
        /** Claude consent given (ClaudeConsentNotice), as for every cloud turn. */
        val consentGiven: Boolean,
        val hasKey: Boolean,
        val spendLimitReached: Boolean
    )

    enum class Refusal { OWNER_VETO, INTERNET_OFF, OFFLINE, NO_CONSENT, NO_API_KEY, SPEND_LIMIT }

    /** First reason in the order the owner can act on; null when the offer may be made. */
    fun refusal(state: State): Refusal? = when {
        state.ownerVeto -> Refusal.OWNER_VETO
        state.internetMode == InternetAccessMode.OFF -> Refusal.INTERNET_OFF
        !state.online -> Refusal.OFFLINE
        !state.consentGiven -> Refusal.NO_CONSENT
        !state.hasKey -> Refusal.NO_API_KEY
        state.spendLimitReached -> Refusal.SPEND_LIMIT
        else -> null
    }

    fun ownerMessage(refusal: Refusal): String = when (refusal) {
        Refusal.OWNER_VETO -> "Du hast in diesem Satz ausgeschlossen, dass etwas ins Internet geht – das Video geht " +
            "deshalb nicht ans Cloud-Modell."
        Refusal.INTERNET_OFF -> "Der Internetzugang der App ist ausgeschaltet – das Video geht deshalb nicht ans Cloud-Modell."
        Refusal.OFFLINE -> "Das Gerät ist gerade nicht mit dem Internet verbunden – das Video geht nicht ans Cloud-Modell."
        Refusal.NO_CONSENT -> "Das Cloud-Modell ist noch nicht freigegeben: Unter „Modelle → Gehirn“ fehlt deine " +
            "Einwilligung – das Video geht nicht ans Cloud-Modell."
        Refusal.NO_API_KEY -> "Für das Cloud-Modell fehlt der API-Schlüssel (unter „Modelle → Gehirn“) – das Video geht " +
            "nicht ans Cloud-Modell."
        Refusal.SPEND_LIMIT -> "Das Monatslimit für das Cloud-Modell ist erreicht – das Video geht nicht ans Cloud-Modell."
    }

    /** The question of the approval dialog: what goes where, how much of it, what it may cost, what is kept. */
    fun approvalText(frames: Int, durationMillis: Long?, modelLabel: String, costLabel: String): String =
        (durationMillis?.let { "Das Video dauert " + LocalImageInput.clock(it) } ?: "Das Video ist lang") +
            " – zu lang für eine gute Auswertung auf dem Gerät. Soll ich $frames Einzelbilder daraus " +
            "(je höchstens ${ClaudeImageRequest.CLOUD_MAX_EDGE_PX} Pixel, ohne Ton) mit deiner Frage einmalig an das " +
            "Cloud-Modell $modelLabel bei Anthropic senden? Geschätzte Kosten: $costLabel. Nur diese eine Anfrage; " +
            "die Antwort wird angezeigt und vorgelesen, aber nicht im Chatverlauf gespeichert."
}
