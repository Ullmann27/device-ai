package at.heinz.deviceai.understanding

/**
 * The "verstehen" area's one question back in front of the model ("unklare Frage -> kurze Rückfrage statt Raten").
 *
 * A wide explanation question ("Wie funktioniert ein Auto?") gets ONE short question back instead of a guess
 * ([OwnerQuestionClarity]); the owner's answer then goes to the model together with the original question. The open
 * question is bound to the chat and to the owner turn it was asked in: it waits for exactly the next owner turn and
 * is dropped by everything else – a turn that is no answer, a new chat, any turn that was handled in between.
 *
 * It never holds up an order: the caller asks only where the model would answer anyway (after every lane in front
 * of the model declined the sentence), and an answer is read only when it is short, holds no order verb, does not
 * start with a question word, and neither an area lane nor any area's order recogniser takes the sentence
 * ([answer]'s otherLaneTakes, [AreaOrders]).
 *
 * Collision rule with the questions of the other lanes: the caller passes mayAsk = false while another lane waits
 * for an answer (OwnerOpenQuestions, a mission, a paused chain …); then nothing is asked and the step is
 * [Step.Assume] – the assumption is said and the model answers under it. The other lanes' answers are served before
 * this one, and its own answer is read only in the very next turn. When the voice area's dialogue flow is wired, its
 * verdict on asking ("ask nothing now") belongs into mayAsk as well; this class keeps no counter of its own.
 *
 * Free of Android; one instance per Activity, used on the UI thread.
 */
class OwnerClarityDialogue {
    sealed interface Step {
        /** Not a wide question: it goes to the model unchanged. */
        object Proceed : Step

        /** Ask [question] now (one question mark); the model waits for the owner's answer. */
        data class Ask(val question: String) : Step

        /** May not ask now: say [spoken] (no question) and let the model answer [modelQuestion]. */
        data class Assume(val spoken: String, val modelQuestion: String) : Step
    }

    private class Open(val session: String, val turn: Long, val original: String, val wide: WideQuestion)

    private var open: Open? = null

    /** true while the question back waits for exactly this owner turn of this chat. */
    fun waiting(session: String, turn: Long): Boolean = open?.let { it.session == session && it.turn == turn } == true

    /**
     * Called where the model is about to answer the owner's [request] ([turn] = the owner turn counter after his
     * sentence was shown). An earlier open question is dropped in any case.
     */
    fun beforeModel(request: String, session: String, turn: Long, mayAsk: Boolean, assistantName: String? = null): Step {
        open = null
        val wide = OwnerQuestionClarity.wideQuestion(request, assistantName) ?: return Step.Proceed
        val original = request.trim()
        if (!mayAsk) return Step.Assume(wide.overview, original + SEPARATOR + wide.overviewClarification)
        open = Open(session, turn, original, wide)
        return Step.Ask(wide.askBack)
    }

    /**
     * The owner's next turn [reply], read before any whole-sentence lane. @return the question for the model – the
     * original question with his clarification – or null when [reply] is not the answer; the question back is gone
     * either way and a null reply keeps its normal route. [otherLaneTakes]: true when a lane of an area would take
     * [reply] as its own order – then it is never read as the answer.
     */
    fun answer(reply: String, session: String, turn: Long, assistantName: String? = null,
               otherLaneTakes: (String) -> Boolean = { false }): String? {
        val asked = open ?: return null
        open = null
        if (asked.session != session || asked.turn != turn) return null
        val clarification = OwnerQuestionClarity.clarification(asked.wide, reply, assistantName) ?: return null
        if (runCatching { otherLaneTakes(reply) }.getOrDefault(true)) return null
        return asked.original + SEPARATOR + clarification
    }

    /** The conversation changed or the owner stopped: the question back is gone. */
    fun clear() {
        open = null
    }

    companion object {
        const val SEPARATOR = " – "
    }
}
