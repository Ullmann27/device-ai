package at.heinz.deviceai.understanding

import at.heinz.deviceai.avatar.stagecraft.FigureWishes
import at.heinz.deviceai.briefing.ContinuumBriefingCommands
import at.heinz.deviceai.codingagents.CodingAgentOrderParser
import at.heinz.deviceai.cognitive.OwnerComputerIntentParser
import at.heinz.deviceai.cognitive.OwnerCorrectionIntent
import at.heinz.deviceai.cognitive.OwnerDocumentIntent
import at.heinz.deviceai.deepclean.DeepCleanCommands
import at.heinz.deviceai.gmail.OwnerMailCommands
import at.heinz.deviceai.media.hub.MediaWishes
import at.heinz.deviceai.phone.PhoneWishes
import at.heinz.deviceai.routines.OwnerRoutineCommands
import at.heinz.deviceai.sending.OwnerSendIntentParser
import at.heinz.deviceai.smarthome.HomeCommandParser
import at.heinz.deviceai.voice.dialog.SpokenControl
import at.heinz.deviceai.worldview.WorldQuestions

/**
 * Is a sentence an order of some area, as that area's own pure recogniser reads it? Used only so that the question
 * back of "verstehen" never reads an order as its answer ([OwnerClarityDialogue.answer], otherLaneTakes): the Activity
 * reads the answer before the whole-sentence lanes, and an order must keep its route to them.
 *
 * It decides nothing and routes nothing – a sentence it knows simply keeps its normal route. Every recogniser is
 * called as it is, read-only; one that throws counts as taking the sentence. The lanes of lanes/OwnerAreaRegistry are
 * asked by the caller through OwnerAreaLanes.winner; this list holds the parsers of the lanes the Activity wires
 * itself and the area parsers (the same set the overlap test of board 029 runs).
 */
internal object AreaOrders {
    private val recognizers: List<(String, String?) -> Boolean> = listOf(
        { s, name -> PhoneWishes.parse(s, name) != null },
        { s, _ -> HomeCommandParser.parse(s) != null },
        { s, _ -> MediaWishes.parse(s) != null },
        { s, _ -> WorldQuestions.parse(s) != null },
        { s, _ -> FigureWishes.parse(s) != null },
        { s, _ -> OwnerComputerIntentParser.parse(s) !is OwnerComputerIntentParser.Result.NotComputerCommand },
        { s, name -> ContinuumBriefingCommands.parse(s, name) != null },
        { s, name -> OwnerSendIntentParser.parse(s, name) != null },
        { s, name -> OwnerMailCommands.standalone(s, name) != null },
        { s, name -> OwnerDocumentIntent.parse(s, name) != null },
        { s, name -> CodingAgentOrderParser.parse(s, name, emptyList()) != null },
        { s, name -> DeepCleanCommands.parse(s, name) != null },
        { s, _ -> OwnerCorrectionIntent.parse(s) != null },
        { s, _ -> OwnerRoutineCommands.parse(s) != null },
        { s, _ -> SpokenControl.parse(s) != null }
    )

    /** true when any area's recogniser takes [sentence] (or fails on it). */
    fun takes(sentence: String, assistantName: String? = null): Boolean =
        recognizers.any { recognizer -> runCatching { recognizer(sentence, assistantName) }.getOrDefault(true) }
}
