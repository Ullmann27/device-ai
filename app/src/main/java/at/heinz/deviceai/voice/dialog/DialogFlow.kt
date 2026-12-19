package at.heinz.deviceai.voice.dialog

import at.heinz.deviceai.voice.dialog.EndOfUtterance.Completeness
import java.util.EnumSet

/**
 * The course of one spoken dialogue: listen, hear, pause, think pause over, work, speak – with interruption,
 * ask-back, rest on the wake word, and every reason for which listening stops as an explicit transition.
 *
 * Pure state machine without Android dependencies and without a clock of its own: every event carries the
 * caller's time, [tick] is called when time has passed ([nextDeadlineMs] says when at the latest), and the caller
 * keeps the hardware in step with [microphone]. In the app it runs inside the existing half-duplex mode
 * ([at.heinz.deviceai.cognitive.ContinuousConversationMode], unchanged) through [DialogConductor], which feeds it the
 * rounds of the on-device recogniser; the owner can switch back to the classic course in the conversation settings.
 *
 * What the front end must deliver: [speechStarted] and [speechEnded] for the OWNER's voice (the own voice removed
 * or at least not reported), [heard] for recognised text. Nothing here trusts the order of these events.
 *
 * It grants no tool or device-action approval. While an approval prompt owns the window ([Reason.APPROVAL_PENDING])
 * the microphone is closed in every phase, so no voice turn can answer it, and nothing a recogniser delivers is
 * taken as a turn. A spoken "ja" only ever answers a question of this dialogue ([Prompt]).
 *
 * Bounds: one turn lasts at most [DialogTiming.MAX_TURN_MS] and [DialogTiming.MAX_TURN_CHARACTERS]; the open
 * microphone waits at most [DialogTiming.listenWindowMs] for words, and sound without words or an announcement
 * never keeps it open beyond [DialogTiming.MAX_LISTEN_WINDOW_MS]; at most [AskBack.Policy.maxAsksInARow] questions
 * follow each other; no method loops. [microphone] is derived from the state and the time, so a caller that forgets
 * to call [tick] gets a closed microphone, not an open one.
 */
class DialogFlow(
    private val timing: DialogTiming = DialogTiming(),
    private val features: Features = Features(),
    private val askPolicy: AskBack.Policy = AskBack.Policy(),
    private val names: Set<String> = SpokenControl.DEFAULT_NAMES,
) {
    data class Features(
        /** A wake-word detector exists and the owner allowed it: rest means "say the name". */
        val wakeWord: Boolean = false,
        /** Speaking over the assistant interrupts it. Without it the microphone is closed while the assistant talks. */
        val bargeIn: Boolean = true,
        /** The dialogue may ask back by itself ("War das schon alles?", "Wie bitte?"). */
        val askBack: Boolean = true,
        /** Sustained speech also cancels running work; without it only the stop word does. */
        val speechCancelsWork: Boolean = false,
        /** After an announcement at rest the microphone opens briefly so the owner can answer. */
        val answerAfterAnnouncement: Boolean = true,
    )

    enum class Phase {
        /** Nothing listens. */
        OFF,
        /** Rest: only the wake word is listened for. */
        STANDBY,
        /** The microphone is open and waits for the owner. */
        LISTENING,
        /** The owner is speaking. */
        HEARING,
        /** The owner stopped speaking; the thinking pause runs. */
        PAUSE,
        /** The assistant says one short thing inside the owner's turn: a question back or an announcement. */
        PROMPTING,
        /** The turn was handed over; the assistant works. */
        WORKING,
        /** The assistant speaks its reply. */
        SPEAKING,
        /** Listening is suspended: something else needs the owner, or the owner has to come back. */
        HALTED,
    }

    enum class Microphone {
        CLOSED,
        /** Only the wake-word detector hears; nothing is transcribed. */
        WAKE_WORD,
        /** Level and stop word only, while the assistant speaks or works; nothing becomes a turn. */
        MONITOR,
        OPEN,
    }

    /** What the mode does today when this happens (see docs/handoff/raum/gebiete/stimme.md, Bestand). */
    enum class Today { MODE_OFF, PAUSED_UNTIL_TAP }

    enum class Handling {
        /** The dialogue ends; only an owner gesture starts it again. */
        OFF,
        /** Rest: back with the wake word when there is one, otherwise with a tap. */
        REST,
        /** The answer ends (and the work, for the stop control), the conversation goes on listening. */
        KEEP_LISTENING,
        /** Listening is suspended while the cause lasts and comes back by itself. */
        HOLD_UNTIL_CLEARED,
        /** Listening is suspended until the owner taps. */
        NEEDS_OWNER,
    }

    /** Every reason for which the existing mode stops listening, and what this course does instead. */
    enum class Reason(val today: Today, val handling: Handling) {
        OWNER_END_WORD(Today.MODE_OFF, Handling.REST),
        OWNER_LONG_PRESS(Today.MODE_OFF, Handling.OFF),
        STOP_CONTROL(Today.MODE_OFF, Handling.KEEP_LISTENING),
        BOT_DIALOG_OPENED(Today.MODE_OFF, Handling.OFF),
        SESSION_CHANGED(Today.MODE_OFF, Handling.OFF),
        RESEARCH_APPROVAL_CHANGED(Today.MODE_OFF, Handling.OFF),
        MICROPHONE_DENIED(Today.MODE_OFF, Handling.OFF),
        HEAT_MEASUREMENT(Today.MODE_OFF, Handling.OFF),
        ACTIVITY_DESTROYED(Today.MODE_OFF, Handling.OFF),
        APPROVAL_PENDING(Today.PAUSED_UNTIL_TAP, Handling.HOLD_UNTIL_CLEARED),
        WINDOW_FOCUS_LOST(Today.PAUSED_UNTIL_TAP, Handling.HOLD_UNTIL_CLEARED),
        DRAFT_PENDING(Today.PAUSED_UNTIL_TAP, Handling.HOLD_UNTIL_CLEARED),
        SEND_REJECTED(Today.PAUSED_UNTIL_TAP, Handling.HOLD_UNTIL_CLEARED),
        BACKGROUND(Today.PAUSED_UNTIL_TAP, Handling.HOLD_UNTIL_CLEARED),
        REPLY_INTERRUPTED(Today.PAUSED_UNTIL_TAP, Handling.KEEP_LISTENING),
        OWNER_PAUSE_WORD(Today.PAUSED_UNTIL_TAP, Handling.REST),
        SILENCE_WINDOW_USED_UP(Today.PAUSED_UNTIL_TAP, Handling.REST),
        RECOGNISER_FAILED(Today.PAUSED_UNTIL_TAP, Handling.NEEDS_OWNER),
    }

    /**
     * Why a turn was handed to work. [CONTROL_WORD]: "weiter" with nothing else said; the normal path carries it out
     * (it resumes the interrupted reply there), so it goes at once, without the thinking pause and without a question.
     */
    enum class Handover { SENTENCE_FINISHED, SILENCE, TURN_LIMIT, OWNER_CONFIRMED, UNANSWERED_CHECK, CONTROL_WORD }

    /** What the assistant says inside the owner's turn. [NOTICE] is a statement, the others are questions. */
    enum class Prompt { REPEAT, CHECK_FINISHED, MISSING, CONFIRM_HEARD, NOTICE }

    enum class StopWhy { BARGE_IN, STOP_WORD, WAKE_WORD, OWNER_TAP, ENDED }

    enum class AnnounceSlot {
        /** Nobody is talking: an announcement may be spoken now. */
        NOW,
        /** The owner's turn, an answer or an open prompt comes first: ask again later. */
        LATER,
        /** The dialogue is off. */
        NO,
    }

    sealed interface Action {
        /**
         * Hand [text] to the normal chat path. [answerTo]: the question this turn answers, if any. [confirmed]: the
         * owner said yes to a read-back of exactly this text that was spoken to its end.
         */
        data class StartWork(val text: String, val why: Handover, val confirmed: Boolean,
                             val answerTo: Prompt?, val truncated: Boolean) : Action
        /** Speak one short prompt of this kind (wording: [AskBackWording]) and report [promptFinished]. */
        data class Say(val prompt: Prompt) : Action
        data class StopSpeaking(val why: StopWhy) : Action
        /** First suspicion of an interruption: lower the own voice. */
        data object DuckSpeech : Action
        /** It was only a short noise: back to normal volume. */
        data object RestoreSpeech : Action
        data object CancelWork : Action
        /** The interruption brought no words: the unspoken rest of the reply may be resumed. */
        data object OfferResume : Action
        /** The wake word or the bare name was heard: a short sign that the assistant listens. */
        data object Acknowledge : Action
        /**
         * "Lauter"/"Leiser": change the assistant's speech volume one step. Outside a turn a [Say] of
         * [Prompt.NOTICE] follows, one short sentence in the new volume (the caller words it); inside a turn the
         * owner's words stay and nothing is said.
         */
        data class ChangeVolume(val louder: Boolean) : Action
    }

    var phase: Phase = Phase.OFF
        private set

    /** Questions asked in a row without a reply in between; input for [AskBack.decide]. */
    var asksInARow: Int = 0
        private set

    /** The last reason that stopped or suspended listening; for the owner-visible status. */
    var lastReason: Reason? = null
        private set

    /** The question whose answer is awaited, if any. */
    var awaiting: Prompt? = null
        private set

    private val blockers: EnumSet<Reason> = EnumSet.noneOf(Reason::class.java)
    private var needsOwner: Reason? = null
    private var backgroundSinceMs = 0L
    private var suspendedSinceMs: Long? = null

    private var listenOpenedAtMs = 0L
    private var listenFromMs = 0L
    private var listenUntilMs = 0L
    private var shortWindow = false
    private var answerUntilMs: Long? = null
    /** The next finished piece may be read as the yes or no to [awaiting]. */
    private var answerOpen = false
    /** The awaited question was spoken to its end (a cut-off read-back cannot be confirmed). */
    private var promptCompleted = false

    private var turnStartedAtMs: Long? = null
    private var ownerSpeaking = false
    private var lastSpeechEndAtMs: Long? = null
    private val held = StringBuilder()
    private var segment = ""
    private var completeness = Completeness.UNKNOWN
    private var holdRequested = false
    private var truncated = false
    private var interruptedReply = false
    private var lastWorkText: String? = null

    private var prompt: Prompt? = null
    private var promptReturn = Phase.LISTENING
    private var assistantSinceMs = 0L
    private var bargeSinceMs: Long? = null
    private var ducked = false

    /** Everything said in the current turn so far. */
    val turnText: String get() = listOf(held.toString(), segment).filter { it.isNotEmpty() }.joinToString(" ")

    /** Reasons that currently suspend listening and clear by themselves. */
    val suspendedBy: Set<Reason> get() = blockers.toSet()

    /** What the hardware may do at [nowMs]. Derived from state and time only. */
    fun microphone(nowMs: Long): Microphone = when {
        blockers.isNotEmpty() -> Microphone.CLOSED
        phase == Phase.STANDBY -> Microphone.WAKE_WORD
        phase == Phase.LISTENING -> if (windowOpen(nowMs)) Microphone.OPEN else Microphone.CLOSED
        phase == Phase.HEARING || phase == Phase.PAUSE -> {
            val startedAt = turnStartedAtMs
            if (startedAt != null && EndOfUtterance.elapsed(startedAt, nowMs) < DialogTiming.MAX_TURN_MS) Microphone.OPEN
            else Microphone.CLOSED
        }
        noticeAtRest() -> if (promptReturn == Phase.STANDBY) Microphone.WAKE_WORD else Microphone.CLOSED
        phase == Phase.PROMPTING || phase == Phase.SPEAKING || phase == Phase.WORKING ->
            if (monitoring(nowMs)) Microphone.MONITOR else Microphone.CLOSED
        else -> Microphone.CLOSED
    }

    /**
     * The time at which [tick] has to be called at the latest; null while nothing is waiting for time to pass.
     * A value that is not later than [nowMs] means "now".
     */
    fun nextDeadlineMs(nowMs: Long): Long? {
        if (blockers.isNotEmpty()) return null
        return when (phase) {
            Phase.LISTENING -> minOf(answerUntilMs ?: Long.MAX_VALUE, listenUntilMs)
            Phase.HEARING, Phase.PAUSE -> when (val verdict = verdict(nowMs)) {
                is EndOfUtterance.Verdict.Wait -> saturatedAdd(nowMs, verdict.recheckInMs)
                else -> nowMs
            }
            Phase.SPEAKING, Phase.PROMPTING, Phase.WORKING -> {
                val since = bargeSinceMs ?: return null
                if (nowMs < since) since else saturatedAdd(since, DialogTiming.BARGE_IN_MIN_SPEECH_MS)
            }
            else -> null
        }
    }

    /**
     * While the microphone waits out the short gap after the own voice ([DialogTiming.RESUME_GAP_MS]): the moment
     * it opens; null otherwise. [nextDeadlineMs] does not report it, because nothing changes state then; a caller
     * that starts its recogniser only when [microphone] says OPEN looks again at this moment.
     */
    fun opensAtMs(nowMs: Long): Long? =
        if (blockers.isEmpty() && phase == Phase.LISTENING && nowMs < listenFromMs && listenFromMs < listenUntilMs)
            listenFromMs else null

    /**
     * Start or wake the dialogue. [byOwner] true: a tap (also "speak now" over a reply and "go on" after a
     * suspension). False: the stored "always listen" setting when the app opens; it only starts from [Phase.OFF]
     * and never over a pending suspension.
     */
    fun start(nowMs: Long, byOwner: Boolean): List<Action> {
        if (!byOwner) {
            if (phase != Phase.OFF || blockers.isNotEmpty()) return emptyList()
            resetAll()
            toListening(nowMs, gapMs = 0L, short = false)
            return emptyList()
        }
        needsOwner = null
        return when (phase) {
            Phase.OFF, Phase.STANDBY, Phase.HALTED -> {
                if (phase == Phase.OFF) resetAll()
                // An open approval prompt keeps the microphone closed; the tap takes effect when it is gone.
                if (blockers.isNotEmpty()) halt(nowMs) else resumeOwnerTurn(nowMs)
                emptyList()
            }
            Phase.SPEAKING -> {
                afterOwnSpeechStopped(nowMs, gapMs = 0L)
                listOf(Action.StopSpeaking(StopWhy.OWNER_TAP))
            }
            Phase.PROMPTING -> {
                endPrompt(nowMs, completed = false, byOwner = true)
                listOf(Action.StopSpeaking(StopWhy.OWNER_TAP))
            }
            Phase.LISTENING -> {
                // "I am here": the window starts anew; an open question and held words stay.
                openWindow(nowMs, gapMs = 0L, short = false)
                emptyList()
            }
            Phase.WORKING, Phase.HEARING, Phase.PAUSE -> emptyList()
        }
    }

    /** The wake-word detector fired. */
    fun wakeWord(nowMs: Long): List<Action> {
        if (!features.wakeWord || blockers.isNotEmpty()) return emptyList()
        return when (phase) {
            Phase.STANDBY -> {
                toListening(nowMs, gapMs = 0L, short = true)
                listOf(Action.Acknowledge)
            }
            Phase.SPEAKING -> if (monitoring(nowMs)) {
                afterOwnSpeechStopped(nowMs, gapMs = 0L)
                listOf(Action.StopSpeaking(StopWhy.WAKE_WORD))
            } else emptyList()
            Phase.PROMPTING -> if (monitoring(nowMs) || (noticeAtRest() && promptReturn == Phase.STANDBY)) {
                endPrompt(nowMs, completed = false, byOwner = true)
                listOf(Action.StopSpeaking(StopWhy.WAKE_WORD))
            } else emptyList()
            else -> emptyList()
        }
    }

    /**
     * A detector of its own (the app's level monitor over the own voice) already confirmed that the owner speaks
     * over the assistant: the same as sustained speech reported by [speechStarted] and [tick], without waiting
     * again. Over a reply that later brings no words, [Action.OfferResume] follows as usual. Only where the monitor
     * may run at all ([Microphone.MONITOR]); work is cancelled only with [Features.speechCancelsWork].
     */
    fun bargeIn(nowMs: Long): List<Action> {
        if (blockers.isNotEmpty() || !monitoring(nowMs)) return emptyList()
        val overAssistant = phase == Phase.SPEAKING || phase == Phase.PROMPTING
        if (!overAssistant && !(phase == Phase.WORKING && features.speechCancelsWork)) return emptyList()
        val actions = confirmBargeIn(nowMs)
        ownerSpeaking = true
        phase = Phase.HEARING
        return actions
    }

    /** The audio front end hears the owner begin to speak. */
    fun speechStarted(nowMs: Long): List<Action> {
        if (blockers.isNotEmpty()) return emptyList()
        when (phase) {
            Phase.LISTENING -> if (windowOpen(nowMs)) beginHearing(nowMs)
            Phase.PAUSE -> beginHearing(nowMs)
            Phase.SPEAKING, Phase.PROMPTING -> {
                if (!monitoring(nowMs) || bargeSinceMs != null) return emptyList()
                // Sound inside the guard interval counts from the end of the guard: the echo onset is not the owner.
                val since = maxOf(nowMs, saturatedAdd(assistantSinceMs, DialogTiming.BARGE_IN_GUARD_MS))
                bargeSinceMs = since
                if (nowMs >= since) {
                    ducked = true
                    return listOf(Action.DuckSpeech)
                }
            }
            Phase.WORKING -> {
                if (features.speechCancelsWork && monitoring(nowMs) && bargeSinceMs == null) bargeSinceMs = nowMs
            }
            else -> Unit
        }
        return emptyList()
    }

    /** The audio front end hears the owner stop speaking. */
    fun speechEnded(nowMs: Long): List<Action> {
        if (blockers.isNotEmpty()) return emptyList()
        when (phase) {
            Phase.HEARING -> {
                ownerSpeaking = false
                lastSpeechEndAtMs = nowMs
                phase = Phase.PAUSE
            }
            Phase.SPEAKING, Phase.PROMPTING, Phase.WORKING -> {
                val since = bargeSinceMs ?: return emptyList()
                if (monitoring(nowMs) && nowMs >= since &&
                    EndOfUtterance.elapsed(since, nowMs) >= DialogTiming.BARGE_IN_MIN_SPEECH_MS) {
                    val actions = confirmBargeIn(since)
                    ownerSpeaking = false
                    lastSpeechEndAtMs = nowMs
                    phase = Phase.PAUSE
                    return actions
                }
                // A cough, a door, the echo onset: it does not count.
                bargeSinceMs = null
                if (ducked) {
                    ducked = false
                    return listOf(Action.RestoreSpeech)
                }
            }
            else -> Unit
        }
        return emptyList()
    }

    /**
     * Recognised text. [final] false: the current stretch so far (replaces the previous partial text). True: one
     * finished piece; it is joined to what was held. [sounds] overrides the text-only reading when a turn model
     * judged the audio. While the assistant talks or works only a control word ("stopp") is taken.
     */
    fun heard(nowMs: Long, text: String, final: Boolean, sounds: Completeness? = null): List<Action> {
        if (blockers.isNotEmpty()) return emptyList()
        val oversized = text.length > DialogTiming.MAX_PIECE_CHARACTERS
        val piece = clean(text)
        return when (phase) {
            Phase.LISTENING, Phase.HEARING, Phase.PAUSE -> {
                if (phase == Phase.LISTENING && !windowOpen(nowMs)) return emptyList()
                if (final) return ownerPiece(nowMs, piece, oversized, sounds)
                if (piece.isNotEmpty()) {
                    // Words while the microphone only waited: the owner is evidently speaking.
                    if (phase == Phase.LISTENING) beginHearing(nowMs)
                    segment = fit(piece, oversized)
                    completeness = sounds ?: Completeness.fromText(turnText)
                }
                emptyList()
            }
            Phase.SPEAKING, Phase.PROMPTING, Phase.WORKING ->
                if (final && monitoring(nowMs)) controlOverAssistant(nowMs, piece) else emptyList()
            else -> emptyList()
        }
    }

    /** Time has passed. Call at the latest at [nextDeadlineMs]; calling more often is harmless. */
    fun tick(nowMs: Long): List<Action> {
        if (blockers.isNotEmpty()) return emptyList()
        return when (phase) {
            Phase.LISTENING -> tickListening(nowMs)
            Phase.HEARING, Phase.PAUSE -> tickOwnerTurn(nowMs)
            Phase.SPEAKING, Phase.PROMPTING, Phase.WORKING -> {
                val since = bargeSinceMs ?: return emptyList()
                if (!monitoring(nowMs)) {
                    clearBargeIn()
                    return emptyList()
                }
                if (nowMs < since) return emptyList()
                if (EndOfUtterance.elapsed(since, nowMs) >= DialogTiming.BARGE_IN_MIN_SPEECH_MS) {
                    val actions = confirmBargeIn(since)
                    ownerSpeaking = true
                    phase = Phase.HEARING
                    actions
                } else if (!ducked && phase != Phase.WORKING) {
                    ducked = true
                    listOf(Action.DuckSpeech)
                } else emptyList()
            }
            else -> emptyList()
        }
    }

    /**
     * A request was started by other means (typed, tapped) while the dialogue listens: its reply is awaited like a
     * spoken one, so the own voice is not taken for the owner. False: the dialogue is not listening; nothing changes.
     */
    fun workStarted(nowMs: Long): Boolean {
        if (blockers.isNotEmpty()) return false
        if (phase != Phase.LISTENING && phase != Phase.HEARING && phase != Phase.PAUSE) return false
        dropQuestion()
        lastWorkText = null
        clearTurn()
        clearBargeIn()
        assistantSinceMs = nowMs
        phase = Phase.WORKING
        return true
    }

    /**
     * The caller understood the turn and [AskBack.decide] wants a question. Only from [Phase.WORKING]. Refused
     * (empty result, nothing changes) when the number of questions in a row is used up: then the caller stands down
     * or proceeds as [AskBack.decide] says for that count.
     */
    fun ask(kind: Prompt, nowMs: Long): List<Action> {
        if (phase != Phase.WORKING || kind == Prompt.NOTICE || asksInARow >= askPolicy.maxAsksInARow) return emptyList()
        if (kind == Prompt.CHECK_FINISHED) {
            // The words stay the owner's turn: a continuation is joined to them, a yes hands them over again.
            held.setLength(0)
            lastWorkText?.let { held.append(it.take(DialogTiming.MAX_TURN_CHARACTERS)) }
            completeness = Completeness.OPEN
        }
        return say(kind, nowMs, returnTo = Phase.LISTENING)
    }

    /** The prompt of [Action.Say] has been spoken to its end (or could not be spoken). */
    fun promptFinished(nowMs: Long): List<Action> {
        if (phase == Phase.PROMPTING) endPrompt(nowMs, completed = true, byOwner = false)
        return emptyList()
    }

    /** The reply to the handed-over turn starts to be spoken. */
    fun replySpeechStarted(nowMs: Long): List<Action> {
        if (phase != Phase.WORKING) return emptyList()
        phase = Phase.SPEAKING
        assistantSinceMs = nowMs
        asksInARow = 0
        lastWorkText = null
        clearBargeIn()
        return emptyList()
    }

    /** The spoken reply ended by itself. */
    fun replySpeechFinished(nowMs: Long): List<Action> {
        if (phase != Phase.SPEAKING) return emptyList()
        clearBargeIn()
        enterListeningOrHalt(nowMs, DialogTiming.RESUME_GAP_MS)
        return emptyList()
    }

    /** The work ended without a spoken reply (shown only, voice output off, cancelled by a button, failed). */
    fun replyWithoutSpeech(nowMs: Long): List<Action> {
        if (phase != Phase.WORKING) return emptyList()
        asksInARow = 0
        lastWorkText = null
        clearBargeIn()
        enterListeningOrHalt(nowMs, gapMs = 0L)
        return emptyList()
    }

    /**
     * May something unasked ("darf ich stören?") be spoken now? Only the moment is decided here: never while the
     * owner speaks, thinks or owes an answer, never while the assistant works or speaks. WHETHER a message is worth
     * it stays with the existing rule (notifications/…); this is the value its "nobody is speaking" needs.
     */
    fun announceSlot(nowMs: Long): AnnounceSlot = when {
        phase == Phase.OFF -> AnnounceSlot.NO
        blockers.isNotEmpty() -> AnnounceSlot.LATER
        phase == Phase.STANDBY || phase == Phase.HALTED -> AnnounceSlot.NOW
        phase == Phase.LISTENING && turnStartedAtMs == null && held.isEmpty() && segment.isEmpty() &&
            awaiting == null && windowOpen(nowMs) -> AnnounceSlot.NOW
        else -> AnnounceSlot.LATER
    }

    /** An announcement starts to be spoken. Only when [announceSlot] is [AnnounceSlot.NOW]; otherwise nothing happens. */
    fun announcementStarted(nowMs: Long): Boolean {
        if (announceSlot(nowMs) != AnnounceSlot.NOW) return false
        say(Prompt.NOTICE, nowMs, returnTo = phase)
        return true
    }

    /**
     * One of the reasons for which listening stops today. See [Reason] for what happens instead. A cause that
     * clears by itself is remembered in every phase, also while the dialogue is off, so that a later start cannot
     * open the microphone over it.
     */
    fun interrupt(reason: Reason, nowMs: Long): List<Action> {
        if (reason.handling == Handling.HOLD_UNTIL_CLEARED && blockers.add(reason) && reason == Reason.BACKGROUND)
            backgroundSinceMs = nowMs
        if (phase == Phase.OFF) return emptyList()
        lastReason = reason
        val assistantTalks = phase == Phase.SPEAKING || phase == Phase.PROMPTING
        val stopTalking: List<Action> = if (assistantTalks) listOf(Action.StopSpeaking(StopWhy.ENDED)) else emptyList()
        return when (reason.handling) {
            Handling.OFF -> {
                resetAll()
                lastReason = reason
                stopTalking
            }
            Handling.REST -> {
                // Running work is not cancelled by going to rest; only its reply is no longer waited for.
                dropQuestion()
                lastWorkText = null
                prompt = null
                clearTurn()
                clearBargeIn()
                toRest(reason)
                stopTalking
            }
            Handling.KEEP_LISTENING -> when {
                assistantTalks -> {
                    if (noticeAtRest()) {
                        // An announcement at rest ends where it began; it opens no microphone.
                        prompt = null
                        clearBargeIn()
                        phase = promptReturn
                    } else afterOwnSpeechStopped(nowMs)
                    // An interrupted reply has stopped already; the stop control still has to stop it.
                    if (reason == Reason.STOP_CONTROL) stopTalking else emptyList()
                }
                reason != Reason.STOP_CONTROL -> emptyList()
                phase == Phase.WORKING -> {
                    lastWorkText = null
                    clearTurn()
                    clearBargeIn()
                    enterListeningOrHalt(nowMs, gapMs = 0L)
                    listOf(Action.CancelWork)
                }
                phase == Phase.LISTENING || phase == Phase.HEARING || phase == Phase.PAUSE -> {
                    dropTurnAndListen(nowMs)
                    emptyList()
                }
                else -> emptyList()
            }
            Handling.HOLD_UNTIL_CLEARED -> {
                if (phase == Phase.WORKING && (reason == Reason.SEND_REJECTED || reason == Reason.DRAFT_PENDING)) {
                    // The turn was not taken: there is no reply to wait for.
                    lastWorkText = null
                    halt(nowMs)
                } else suspendOwnerTurn(nowMs)
                emptyList()
            }
            Handling.NEEDS_OWNER -> {
                needsOwner = reason
                suspendOwnerTurn(nowMs)
                emptyList()
            }
        }
    }

    /** A cause reported with [interrupt] and [Handling.HOLD_UNTIL_CLEARED] is over. */
    fun cleared(reason: Reason, nowMs: Long): List<Action> {
        if (!blockers.remove(reason) || phase == Phase.OFF) return emptyList()
        if (reason == Reason.BACKGROUND &&
            EndOfUtterance.elapsed(backgroundSinceMs, nowMs) > DialogTiming.BACKGROUND_GRACE_MS) {
            // A long absence does not reopen an unattended microphone.
            dropQuestion()
            clearTurn()
            if (phase == Phase.HALTED || phase == Phase.STANDBY) toRest(Reason.BACKGROUND) else needsOwner = Reason.BACKGROUND
            return emptyList()
        }
        if (blockers.isEmpty() && phase == Phase.HALTED && needsOwner == null) resumeOwnerTurn(nowMs)
        return emptyList()
    }

    // ---------------------------------------------------------------- owner's turn

    private fun beginHearing(nowMs: Long) {
        if (turnStartedAtMs == null) turnStartedAtMs = nowMs
        ownerSpeaking = true
        holdRequested = false
        answerUntilMs = null
        phase = Phase.HEARING
    }

    private fun ownerPiece(nowMs: Long, piece: String, oversized: Boolean, sounds: Completeness?): List<Action> {
        segment = ""
        if (piece.isEmpty()) return emptyList()
        val question = awaiting
        val mayAnswer = answerOpen
        // Only the first piece after a question can be its yes or no; later words are words.
        answerOpen = false
        if (mayAnswer && (question == Prompt.CHECK_FINISHED || question == Prompt.CONFIRM_HEARD)) {
            when (SpokenControl.parseAnswer(piece, names)) {
                SpokenControl.Answer.DONE -> {
                    if (question == Prompt.CONFIRM_HEARD && !promptCompleted) {
                        // A yes over a read-back that was cut off confirms nothing: read it back again, or let go.
                        clearTurn()
                        if (mayAsk()) return say(Prompt.CONFIRM_HEARD, nowMs, returnTo = Phase.LISTENING)
                        dropTurnAndListen(nowMs)
                        return emptyList()
                    }
                    val text = if (question == Prompt.CONFIRM_HEARD) lastWorkText.orEmpty() else held.toString()
                    if (text.isNotBlank())
                        return handOver(nowMs, text, Handover.OWNER_CONFIRMED, confirmed = question == Prompt.CONFIRM_HEARD)
                    dropTurnAndListen(nowMs)
                    return emptyList()
                }
                SpokenControl.Answer.MORE -> {
                    if (question == Prompt.CONFIRM_HEARD) {
                        // The read-back was wrong: nothing of it is used.
                        dropTurnAndListen(nowMs)
                    } else {
                        // "Nein, da kommt noch was": patience, exactly as after "warte".
                        awaiting = null
                        holdRequested = true
                        settleAfterPiece(nowMs)
                    }
                    return emptyList()
                }
                // Other words: the owner simply goes on (after the check) or corrects (after the read-back).
                null -> if (question == Prompt.CHECK_FINISHED) awaiting = null else lastWorkText = null
            }
        }
        when (SpokenControl.parse(piece, names)) {
            SpokenControl.Control.HALT -> {
                // "Stopp" while dictating: nothing of this turn is handed over.
                dropTurnAndListen(nowMs)
                return emptyList()
            }
            SpokenControl.Control.END -> return interrupt(Reason.OWNER_END_WORD, nowMs)
            SpokenControl.Control.REST -> return interrupt(Reason.OWNER_PAUSE_WORD, nowMs)
            SpokenControl.Control.WAIT -> {
                holdRequested = true
                settleAfterPiece(nowMs)
                return emptyList()
            }
            SpokenControl.Control.LOUDER -> return changeVolume(nowMs, louder = true)
            SpokenControl.Control.QUIETER -> return changeVolume(nowMs, louder = false)
            null -> Unit
        }
        // "Weiter" on its own goes at once (the normal path resumes the interrupted reply); inside a turn it is one
        // of the owner's words.
        if (held.isEmpty() && SpokenControl.resumes(piece, names))
            return handOver(nowMs, piece, Handover.CONTROL_WORD, confirmed = false)
        // The bare name is an address, not a request: show attention and keep listening.
        if (SpokenControl.addressed(piece, names)?.rest?.isEmpty() == true) {
            answerOpen = mayAnswer
            if (held.isNotEmpty()) settleAfterPiece(nowMs)
            else if (phase != Phase.HEARING) toListening(nowMs, gapMs = 0L, short = shortWindow)
            return listOf(Action.Acknowledge)
        }
        val room = DialogTiming.MAX_TURN_CHARACTERS - held.length - if (held.isEmpty()) 0 else 1
        val fitted = if (piece.length > room) piece.take(room.coerceAtLeast(0)).trimEnd() else piece
        if (oversized || fitted.length < piece.length) truncated = true
        if (fitted.isNotEmpty()) {
            if (held.isNotEmpty()) held.append(' ')
            held.append(fitted)
        }
        completeness = sounds ?: Completeness.fromText(held.toString())
        settleAfterPiece(nowMs)
        // A full turn is handed over at once; nothing more could be added to it.
        if (fitted.length < piece.length || held.length >= DialogTiming.MAX_TURN_CHARACTERS)
            return handOver(nowMs, held.toString(), Handover.TURN_LIMIT, confirmed = false)
        return emptyList()
    }

    /**
     * "Lauter"/"Leiser" in the owner's turn. Held words stay and their thinking pause goes on (a spoken confirmation
     * would cut into the turn); with nothing held the open question is dropped like after any other control word,
     * the window starts anew (the owner spoke) and one short sentence in the changed volume follows.
     */
    private fun changeVolume(nowMs: Long, louder: Boolean): List<Action> {
        val change = Action.ChangeVolume(louder)
        if (held.isNotEmpty()) {
            settleAfterPiece(nowMs)
            return listOf(change)
        }
        dropQuestion()
        lastWorkText = null
        toListening(nowMs, gapMs = 0L, short = shortWindow)
        return listOf(change) + say(Prompt.NOTICE, nowMs, returnTo = Phase.LISTENING)
    }

    /** A finished piece arrived: unless the owner is audibly still speaking, the thinking pause runs. */
    private fun settleAfterPiece(nowMs: Long) {
        if (turnStartedAtMs == null) turnStartedAtMs = nowMs
        answerUntilMs = null
        if (phase == Phase.HEARING) return
        if (lastSpeechEndAtMs == null || phase == Phase.LISTENING) lastSpeechEndAtMs = nowMs
        ownerSpeaking = false
        phase = Phase.PAUSE
    }

    private fun tickListening(nowMs: Long): List<Action> {
        val answerUntil = answerUntilMs
        if (answerUntil != null && nowMs >= answerUntil) {
            // The question was not answered.
            answerUntilMs = null
            answerOpen = false
            val question = awaiting
            if (question == Prompt.CHECK_FINISHED && held.isNotEmpty())
                return if (mayAsk()) say(Prompt.CHECK_FINISHED, nowMs, returnTo = Phase.LISTENING)
                else handOver(nowMs, held.toString(), Handover.UNANSWERED_CHECK, confirmed = false)
            // Nothing is done on an unanswered question; the dialogue simply listens on.
            awaiting = null
            lastWorkText = null
            clearTurn()
            // "Wie bitte?" without an answer is no sign of the owner: the window is not renewed by it.
            if (question == Prompt.REPEAT) keepWindow(nowMs, gapMs = 0L) else openWindow(nowMs, gapMs = 0L, short = shortWindow)
            return emptyList()
        }
        if (nowMs < listenUntilMs) return emptyList()
        if (shortWindow && features.wakeWord) {
            // The wake word was followed by nothing: back to rest without a word.
            dropQuestion()
            clearTurn()
            phase = Phase.STANDBY
            return emptyList()
        }
        return interrupt(Reason.SILENCE_WINDOW_USED_UP, nowMs)
    }

    private fun verdict(nowMs: Long): EndOfUtterance.Verdict =
        EndOfUtterance.decide(EndOfUtterance.Input(nowMs, turnStartedAtMs, ownerSpeaking, lastSpeechEndAtMs,
            completeness, hasWords = held.isNotEmpty() || segment.isNotBlank(), holdRequested = holdRequested), timing)

    private fun tickOwnerTurn(nowMs: Long): List<Action> {
        // Hearing or pausing without a recorded start cannot be judged; it counts from now and stays bounded.
        if (turnStartedAtMs == null) turnStartedAtMs = nowMs
        return when (val verdict = verdict(nowMs)) {
            is EndOfUtterance.Verdict.End -> when (verdict.reason) {
                EndOfUtterance.EndReason.SENTENCE_FINISHED -> handOver(nowMs, turnText, Handover.SENTENCE_FINISHED, false)
                EndOfUtterance.EndReason.SILENCE -> handOver(nowMs, turnText, Handover.SILENCE, false)
                EndOfUtterance.EndReason.TURN_LIMIT -> handOver(nowMs, turnText, Handover.TURN_LIMIT, false)
                EndOfUtterance.EndReason.HOLD_RELEASED -> {
                    // "Warte" and then nothing: the owner spoke, so the window is a fresh one.
                    dropTurnAndListen(nowMs)
                    emptyList()
                }
                EndOfUtterance.EndReason.NO_WORDS -> {
                    val wasInterruption = interruptedReply
                    // A question that got only sound for an answer is asked again as it was.
                    val again = awaiting?.takeIf { it != Prompt.CHECK_FINISHED } ?: Prompt.REPEAT
                    clearTurn()
                    when {
                        wasInterruption -> {
                            toListening(nowMs, gapMs = 0L, short = false)
                            listOf(Action.OfferResume)
                        }
                        mayAsk() -> say(again, nowMs, returnTo = Phase.LISTENING)
                        else -> {
                            // Sound without words does not renew the listening window.
                            dropQuestion()
                            lastWorkText = null
                            keepWindow(nowMs, gapMs = 0L)
                            phase = Phase.LISTENING
                            emptyList()
                        }
                    }
                }
            }
            is EndOfUtterance.Verdict.CheckBack ->
                if (mayAsk()) {
                    commitSegment()
                    holdRequested = false
                    ownerSpeaking = false
                    say(Prompt.CHECK_FINISHED, nowMs, returnTo = Phase.LISTENING)
                } else handOver(nowMs, turnText, Handover.UNANSWERED_CHECK, false)
            else -> emptyList()
        }
    }

    private fun handOver(nowMs: Long, text: String, why: Handover, confirmed: Boolean): List<Action> {
        val action = Action.StartWork(text, why, confirmed, awaiting, truncated)
        lastWorkText = text
        dropQuestion()
        clearTurn()
        clearBargeIn()
        assistantSinceMs = nowMs
        phase = Phase.WORKING
        return listOf(action)
    }

    // ---------------------------------------------------------------- assistant's turn

    private fun mayAsk(): Boolean = features.askBack && asksInARow < askPolicy.maxAsksInARow

    private fun say(kind: Prompt, nowMs: Long, returnTo: Phase): List<Action> {
        if (kind != Prompt.NOTICE) asksInARow++
        dropQuestion()
        prompt = kind
        promptReturn = returnTo
        assistantSinceMs = nowMs
        answerUntilMs = null
        clearBargeIn()
        phase = Phase.PROMPTING
        return listOf(Action.Say(kind))
    }

    /** The prompt is over: spoken to its end ([completed]) or cut by the owner's tap or wake word ([byOwner]). */
    private fun endPrompt(nowMs: Long, completed: Boolean, byOwner: Boolean) {
        val question = prompt?.takeIf { it != Prompt.NOTICE }
        prompt = null
        clearBargeIn()
        awaiting = question
        answerOpen = question != null
        promptCompleted = completed
        val gapMs = if (byOwner) 0L else DialogTiming.RESUME_GAP_MS
        when {
            blockers.isNotEmpty() || needsOwner != null -> halt(nowMs)
            question != null -> {
                // The owner's words (if any) stay; the answer gets its own, shorter wait.
                openWindow(nowMs, gapMs, short = false)
                answerUntilMs = saturatedAdd(listenFromMs, timing.openWaitMs)
                phase = Phase.LISTENING
            }
            byOwner -> toListening(nowMs, gapMs, short = false)
            promptReturn == Phase.STANDBY ->
                if (features.answerAfterAnnouncement) toListening(nowMs, gapMs, short = true) else phase = Phase.STANDBY
            promptReturn == Phase.HALTED -> phase = Phase.HALTED
            else -> {
                // An announcement inside an open window does not prolong listening beyond its hard bound.
                keepWindow(nowMs, gapMs)
                phase = Phase.LISTENING
            }
        }
    }

    /** A control word while the assistant talks or works. Anything else said then is not taken. */
    private fun controlOverAssistant(nowMs: Long, piece: String): List<Action> {
        val control = SpokenControl.parse(piece, names) ?: return emptyList()
        if (phase == Phase.WORKING) return when (control) {
            SpokenControl.Control.HALT -> {
                lastWorkText = null
                clearTurn()
                clearBargeIn()
                enterListeningOrHalt(nowMs, gapMs = 0L)
                listOf(Action.CancelWork)
            }
            SpokenControl.Control.END -> interrupt(Reason.OWNER_END_WORD, nowMs)
            SpokenControl.Control.REST -> interrupt(Reason.OWNER_PAUSE_WORD, nowMs)
            // "Moment" said into the room does not throw work away.
            SpokenControl.Control.WAIT -> emptyList()
            SpokenControl.Control.LOUDER -> listOf(Action.ChangeVolume(louder = true))
            SpokenControl.Control.QUIETER -> listOf(Action.ChangeVolume(louder = false))
        }
        return when (control) {
            SpokenControl.Control.HALT, SpokenControl.Control.WAIT -> {
                if (control == SpokenControl.Control.WAIT && prompt == Prompt.CHECK_FINISHED && held.isNotEmpty()) {
                    // "Warte" over "War das schon alles?" is the answer: patience, the words stay.
                    prompt = null
                    clearBargeIn()
                    dropQuestion()
                    holdRequested = true
                    ownerSpeaking = false
                    lastSpeechEndAtMs = nowMs
                    if (turnStartedAtMs == null) turnStartedAtMs = nowMs
                    phase = Phase.PAUSE
                } else afterOwnSpeechStopped(nowMs)
                listOf(Action.StopSpeaking(StopWhy.STOP_WORD))
            }
            SpokenControl.Control.END -> interrupt(Reason.OWNER_END_WORD, nowMs)
            SpokenControl.Control.REST -> interrupt(Reason.OWNER_PAUSE_WORD, nowMs)
            // Over the own voice: the volume changes while it speaks on.
            SpokenControl.Control.LOUDER -> listOf(Action.ChangeVolume(louder = true))
            SpokenControl.Control.QUIETER -> listOf(Action.ChangeVolume(louder = false))
        }
    }

    /** The assistant's voice was cut: the microphone opens for what the owner wants. */
    private fun afterOwnSpeechStopped(nowMs: Long, gapMs: Long = DialogTiming.RESUME_GAP_MS) {
        prompt = null
        lastWorkText = null
        dropQuestion()
        clearTurn()
        clearBargeIn()
        enterListeningOrHalt(nowMs, gapMs)
    }

    private fun confirmBargeIn(sinceMs: Long): List<Action> {
        val overReply = phase == Phase.SPEAKING
        val action: Action = if (phase == Phase.WORKING) Action.CancelWork else Action.StopSpeaking(StopWhy.BARGE_IN)
        if (phase == Phase.PROMPTING) {
            // An answer spoken over the question keeps the question, but a cut-off read-back cannot be confirmed.
            val question = prompt?.takeIf { it != Prompt.NOTICE }
            awaiting = question
            answerOpen = question != null
            promptCompleted = false
        } else {
            dropQuestion()
            lastWorkText = null
            clearTurn()
        }
        prompt = null
        clearBargeIn()
        interruptedReply = overReply
        if (turnStartedAtMs == null) turnStartedAtMs = sinceMs
        holdRequested = false
        answerUntilMs = null
        return listOf(action)
    }

    private fun clearBargeIn() {
        bargeSinceMs = null
        ducked = false
    }

    /**
     * An announcement spoken while the dialogue rests: the microphone stays what it was at rest (wake word or
     * closed). Talking in the room during it is not a turn; the wake word or a tap is.
     */
    private fun noticeAtRest(): Boolean = phase == Phase.PROMPTING && prompt == Prompt.NOTICE &&
        (promptReturn == Phase.STANDBY || promptReturn == Phase.HALTED)

    /** The level and stop-word monitor may run: wanted, not suspended, not at rest, and not without bound. */
    private fun monitoring(nowMs: Long): Boolean =
        features.bargeIn && blockers.isEmpty() && !noticeAtRest() &&
            EndOfUtterance.elapsed(assistantSinceMs, nowMs) < DialogTiming.MAX_LISTEN_WINDOW_MS

    // ---------------------------------------------------------------- shared transitions

    private fun windowOpen(nowMs: Long): Boolean = nowMs >= listenFromMs && nowMs < listenUntilMs

    /** A fresh listening window. */
    private fun openWindow(nowMs: Long, gapMs: Long, short: Boolean) {
        shortWindow = short
        listenFromMs = saturatedAdd(nowMs, gapMs)
        listenOpenedAtMs = listenFromMs
        listenUntilMs = saturatedAdd(listenFromMs, if (short) DialogTiming.WAKE_WINDOW_MS else timing.listenWindowMs)
    }

    /**
     * Back into the running window after something that is no sign of the owner (an announcement, sound without
     * words): at least [DialogTiming.WAKE_WINDOW_MS] remain, but never more than [DialogTiming.MAX_LISTEN_WINDOW_MS]
     * since the window was really opened.
     */
    private fun keepWindow(nowMs: Long, gapMs: Long) {
        listenFromMs = saturatedAdd(nowMs, gapMs)
        listenUntilMs = minOf(
            maxOf(listenUntilMs, saturatedAdd(listenFromMs, DialogTiming.WAKE_WINDOW_MS)),
            saturatedAdd(listenOpenedAtMs, DialogTiming.MAX_LISTEN_WINDOW_MS))
    }

    private fun toListening(nowMs: Long, gapMs: Long, short: Boolean) {
        clearTurn()
        openWindow(nowMs, gapMs, short)
        phase = Phase.LISTENING
    }

    private fun dropTurnAndListen(nowMs: Long) {
        dropQuestion()
        lastWorkText = null
        toListening(nowMs, gapMs = 0L, short = false)
    }

    private fun dropQuestion() {
        awaiting = null
        answerOpen = false
        promptCompleted = false
    }

    private fun halt(nowMs: Long) {
        phase = Phase.HALTED
        if (suspendedSinceMs == null) suspendedSinceMs = nowMs
    }

    private fun enterListeningOrHalt(nowMs: Long, gapMs: Long) {
        val pending = needsOwner
        when {
            pending != null -> toRest(pending)
            blockers.isNotEmpty() -> halt(nowMs)
            else -> toListening(nowMs, gapMs, short = false)
        }
    }

    /** Listening comes back after a suspension; words from a short one get a fresh thinking pause. */
    private fun resumeOwnerTurn(nowMs: Long) {
        val since = suspendedSinceMs
        suspendedSinceMs = null
        // Words from before a long suspension are not sent after it; the owner starts anew.
        if (since != null && EndOfUtterance.elapsed(since, nowMs) > DialogTiming.BACKGROUND_GRACE_MS) {
            dropQuestion()
            lastWorkText = null
            clearTurn()
        }
        if (held.isNotEmpty()) {
            turnStartedAtMs = nowMs
            ownerSpeaking = false
            lastSpeechEndAtMs = nowMs
            answerUntilMs = null
            phase = Phase.PAUSE
        } else toListening(nowMs, gapMs = 0L, short = false)
    }

    private fun suspendOwnerTurn(nowMs: Long) {
        when (phase) {
            Phase.LISTENING, Phase.HEARING, Phase.PAUSE -> {
                if (phase == Phase.HEARING) lastSpeechEndAtMs = nowMs
                ownerSpeaking = false
                commitSegment()
                halt(nowMs)
            }
            Phase.STANDBY -> if (needsOwner != null) phase = Phase.HALTED
            else -> Unit
        }
    }

    private fun toRest(reason: Reason) {
        lastReason = reason
        suspendedSinceMs = null
        if (features.wakeWord && reason != Reason.RECOGNISER_FAILED) {
            needsOwner = null
            phase = Phase.STANDBY
        } else {
            needsOwner = reason
            phase = Phase.HALTED
        }
    }

    /** What was heard so far of an unfinished stretch becomes part of the held words. */
    private fun commitSegment() {
        if (segment.isEmpty()) return
        val room = DialogTiming.MAX_TURN_CHARACTERS - held.length - if (held.isEmpty()) 0 else 1
        val part = segment.take(room.coerceAtLeast(0))
        if (part.isNotEmpty()) {
            if (held.isNotEmpty()) held.append(' ')
            held.append(part)
        }
        segment = ""
    }

    private fun clearTurn() {
        turnStartedAtMs = null
        ownerSpeaking = false
        lastSpeechEndAtMs = null
        held.setLength(0)
        segment = ""
        completeness = Completeness.UNKNOWN
        holdRequested = false
        truncated = false
        interruptedReply = false
        answerUntilMs = null
    }

    /** Everything but the causes that clear by themselves: they outlive the dialogue being off. */
    private fun resetAll() {
        clearTurn()
        clearBargeIn()
        dropQuestion()
        needsOwner = null
        suspendedSinceMs = null
        prompt = null
        lastWorkText = null
        asksInARow = 0
        shortWindow = false
        lastReason = null
        phase = Phase.OFF
    }

    private fun fit(piece: String, oversized: Boolean): String {
        val room = DialogTiming.MAX_TURN_CHARACTERS - held.length - if (held.isEmpty()) 0 else 1
        if (oversized || piece.length > room) truncated = true
        return piece.take(room.coerceAtLeast(0))
    }

    private companion object {
        /** Bounded piece without control characters; the existing speech session cleans the same way. */
        fun clean(text: String): String {
            val length = minOf(text.length, DialogTiming.MAX_PIECE_CHARACTERS)
            val out = StringBuilder(length)
            for (index in 0 until length) {
                val c = text[index]
                out.append(if (c.isISOControl()) ' ' else c)
            }
            return out.toString().trim()
        }

        fun saturatedAdd(a: Long, b: Long): Long {
            val sum = a + b
            return if (b >= 0 && sum < a) Long.MAX_VALUE else sum
        }
    }
}
