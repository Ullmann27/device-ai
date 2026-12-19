package at.heinz.deviceai.voice.dialog

import at.heinz.deviceai.briefing.ContinuumBriefingCommand
import at.heinz.deviceai.briefing.ContinuumBriefingCommands
import at.heinz.deviceai.sending.OwnerSendIntentParser
import at.heinz.deviceai.smarthome.HomeCommandParser

/**
 * How far a spoken request reaches, for [AskBack.decide]: [AskBack.Effect.OUTWARD] when one of the existing,
 * deterministic recognisers of an outward lane takes the whole utterance – a call („Ruf Anna an“, briefing lane), a
 * message („Schreib Anna auf WhatsApp …“, sending lane), the television (smarthome). Everything else counts as talk.
 *
 * Reading only: it starts, sends and switches nothing. The lanes keep their own „Soll ich …?“ and every outward effect
 * still stops at `ToolGate`; this only decides whether a doubtful HEARING is read back before the turn goes on.
 */
internal object SpokenEffect {
    fun of(text: String, assistantName: String? = null): AskBack.Effect {
        val call = runCatching { ContinuumBriefingCommands.parse(text, assistantName) }.getOrNull()
        if (call is ContinuumBriefingCommand.Call) return AskBack.Effect.OUTWARD
        if (runCatching { OwnerSendIntentParser.parse(text, assistantName) }.getOrNull() != null) return AskBack.Effect.OUTWARD
        if (runCatching { HomeCommandParser.parse(text) }.getOrNull() != null) return AskBack.Effect.OUTWARD
        return AskBack.Effect.NONE
    }
}
