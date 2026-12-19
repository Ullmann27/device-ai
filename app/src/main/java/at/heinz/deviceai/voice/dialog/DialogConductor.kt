package at.heinz.deviceai.voice.dialog

import at.heinz.deviceai.voice.dialog.DialogFlow.Action
import at.heinz.deviceai.voice.dialog.DialogFlow.AnnounceSlot
import at.heinz.deviceai.voice.dialog.DialogFlow.Handover
import at.heinz.deviceai.voice.dialog.DialogFlow.Microphone
import at.heinz.deviceai.voice.dialog.DialogFlow.Phase
import at.heinz.deviceai.voice.dialog.DialogFlow.Prompt
import at.heinz.deviceai.voice.dialog.DialogFlow.Reason

/**
 * Connects [DialogFlow] to the voice path the app already has: the round-based on-device recogniser of the
 * hands-free conversation, the normal send path, the device voice for short questions, and the announcements.
 *
 * Layering (area page stimme, board 071 "alongside"): the existing
 * [at.heinz.deviceai.cognitive.ContinuousConversationMode] keeps the session (on, paused, off), the recogniser
 * recovery and the reply lifecycle exactly as they are. This conductor owns the OWNER'S TURN inside it:
 *  - when a turn is over: [EndOfUtterance] with the owner's thinking pause instead of "every recogniser round is a
 *    turn"; the recogniser is re-armed while the pause runs, so the owner can simply go on speaking;
 *  - the spoken controls ([SpokenControl]): "Stopp" drops the turn and keeps listening, "Warte" asks for patience,
 *    "Weiter" goes at once, "Sprich lauter/leiser" changes the voice, "Pause" rests, "Gespräch beenden" ends;
 *  - asking back ([AskBack]): "Wie bitte?" on sound without words or on a measured low score, "War das schon
 *    alles?" on an unfinished sentence, a read-back when a doubtful hearing would reach outward;
 *  - the moment for announcements ([DialogFlow.announceSlot]).
 *
 * Pure: no Android, no clock and no threads. Every event carries the caller's time; the [Host] does the work. Host
 * calls that can come back into this class (hand over, rest, end) run only after the state is settled, so a nested
 * event always sees a consistent state. It grants nothing: a handed-over turn takes the normal path with every
 * confirmation and `ToolGate` check it has today, and a "ja" here only ever answers this dialogue's own question.
 */
class DialogConductor(private val host: Host) {

    data class Settings(
        val timing: DialogTiming = DialogTiming(),
        /** The dialogue may ask back ("Wie bitte?", "War das schon alles?", the read-back). */
        val askBack: Boolean = true,
        /** The owner switched on interrupting by voice: the app's level monitor runs over the own voice. */
        val bargeIn: Boolean = false,
        /** The assistant's names; "Jarvis, stopp" is a control word, "Jarvis" alone an address. */
        val names: Set<String> = SpokenControl.DEFAULT_NAMES,
    )

    interface Host {
        fun settings(): Settings
        /**
         * Start (re-arm) a recogniser round of the hands-free conversation, unless one runs or is about to start.
         * [cold]: with a freshly created recogniser (after many silent rounds, as the existing mode does).
         */
        fun listen(cold: Boolean)
        /** End the running recogniser round now, without a result; nothing happens when none runs. */
        fun stopListening()
        /** The owner's complete turn: the normal send path, exactly like a recognised utterance today. */
        fun handOver(text: String)
        /** Say one short sentence; report [promptFinished] afterwards, also when it could not be spoken. */
        fun speakPrompt(text: String)
        fun stopSpeaking()
        fun cancelWork()
        /** One step louder or quieter; returns the short sentence that says what happened. */
        fun changeVolume(louder: Boolean): String
        /** "Stopp" ends running side jobs as today (the next step of a mission, a search of the document desk). */
        fun haltJobs(spoken: String)
        /** The interrupted reply could be resumed: tell the owner that "weiter" does it (nothing is spoken). */
        fun offerResume()
        /** The name alone was heard: a short sign of attention. */
        fun acknowledge()
        /** The owner's end word: the conversation ends as today. */
        fun endConversation(spoken: String)
        /** The pause word or the used-up listening window: the conversation pauses until the owner taps. */
        fun restConversation(reason: Reason)
        /** Nobody speaks and nothing is open after a silent round: a waiting announcement may be spoken now. */
        fun offerAnnouncement()
        /** Call [tick] at [atMs]; replaces the previous request; null cancels it. */
        fun wakeAt(atMs: Long?)
        /** How far [text] reaches; only asked when the recogniser gave a score. */
        fun effectOf(text: String): AskBack.Effect
    }

    private enum class Saying { NOTHING, PROMPT, STAND_DOWN }

    private var settings = Settings()
    private var flow = DialogFlow()
    private var stale = false
    private var saying = Saying.NOTHING
    private var pendingVolume: Boolean? = null
    private var readBack: String? = null
    private var variation = 0
    private var lastSaid: String? = null
    private val scores = ArrayList<Float>()
    private var lastHeard = ""
    private var silentRounds = 0
    private var coldNext = false
    private var offerAnnouncement = false
    private val deferred = ArrayList<() -> Unit>()
    private var flushing = false

    val phase: Phase get() = flow.phase
    val active: Boolean get() = flow.phase != Phase.OFF

    /** The dialogue wants a recogniser round now (and none is suspended); false while it is off. */
    fun microphoneOpen(nowMs: Long): Boolean = flow.phase != Phase.OFF && flow.microphone(nowMs) == Microphone.OPEN

    // ---------------------------------------------------------------- recogniser rounds

    /** A recogniser round of the hands-free conversation starts, whoever started it. Starts the dialogue if needed. */
    fun roundStarted(nowMs: Long) = event(nowMs) {
        when (flow.phase) {
            Phase.OFF -> begin(nowMs)
            // The reply ended without the dialogue hearing of it (shown only, voice off): listen now.
            Phase.WORKING -> flow.replyWithoutSpeech(nowMs)
            // A tap over the own voice, or a resumed conversation: the round is the owner's.
            Phase.SPEAKING, Phase.PROMPTING, Phase.HALTED, Phase.STANDBY -> {
                saying = Saying.NOTHING
                flow.start(nowMs, byOwner = true)
            }
            // A round that begins inside the short gap after the own voice opens the window at once.
            Phase.LISTENING -> if (flow.opensAtMs(nowMs) != null) flow.start(nowMs, byOwner = true) else emptyList()
            Phase.HEARING, Phase.PAUSE -> emptyList()
        }
    }

    fun speechBegan(nowMs: Long) = event(nowMs) { ensureOn(nowMs) + flow.speechStarted(nowMs) }

    fun speechEnded(nowMs: Long) = event(nowMs) { flow.speechEnded(nowMs) }

    /** The round ended with words. [confidence]: the recogniser's score 0..1, null when it gave none. */
    fun recognized(nowMs: Long, text: String, confidence: Float?) = event(nowMs) {
        val actions = ArrayList(ensureOn(nowMs))
        // The round is over, so the owner's stretch of speech is too, whether or not the recogniser said so.
        if (flow.phase == Phase.HEARING) actions += flow.speechEnded(nowMs)
        silentRounds = 0
        if (confidence != null && !confidence.isNaN() && confidence > 0f && confidence <= 1f) scores += confidence
        lastHeard = text.take(DialogTiming.MAX_PIECE_CHARACTERS)
        val ownTurn = flow.phase == Phase.LISTENING || flow.phase == Phase.HEARING || flow.phase == Phase.PAUSE
        val halting = ownTurn && SpokenControl.parse(text, settings.names) == SpokenControl.Control.HALT
        actions += flow.heard(nowMs, text, final = true)
        if (halting && flow.phase != Phase.WORKING) defer { host.haltJobs(lastHeard) }
        actions
    }

    /**
     * The round ended without words (no match, no speech, timeout). The dialogue re-arms the recogniser itself; while
     * nobody speaks and nothing is open, it offers a waiting announcement first ([Host.offerAnnouncement]).
     */
    fun roundSilent(nowMs: Long) = event(nowMs) {
        val actions = ArrayList(ensureOn(nowMs))
        if (flow.phase == Phase.HEARING) actions += flow.speechEnded(nowMs)
        silentRounds++
        if (silentRounds % COLD_RECOGNIZER_EVERY_SILENT_ROUNDS == 0) coldNext = true
        if (flow.announceSlot(nowMs) == AnnounceSlot.NOW) offerAnnouncement = true
        actions
    }

    /** The round failed for another reason; the existing recovery decides how listening goes on. */
    fun roundFailed(nowMs: Long) = event(nowMs, mayListen = false) {
        if (flow.phase == Phase.HEARING) flow.speechEnded(nowMs) else emptyList()
    }

    /** Time has passed; the host calls this at the moment requested with [Host.wakeAt]. */
    fun tick(nowMs: Long) = event(nowMs) { flow.tick(nowMs) }

    // ---------------------------------------------------------------- owner gestures

    /** The owner tapped the microphone while the conversation is on: the own voice stops, the window opens anew. */
    fun ownerTap(nowMs: Long) = event(nowMs) {
        val started = if (flow.phase == Phase.OFF) begin(nowMs) else emptyList()
        saying = Saying.NOTHING
        started + flow.start(nowMs, byOwner = true)
    }

    /**
     * The app's level monitor confirmed that the owner speaks over the own voice. False: not over the own voice or
     * interrupting by voice is off for this dialogue; the caller treats it as a tap then.
     */
    fun bargeIn(nowMs: Long): Boolean {
        var taken = false
        event(nowMs) {
            flow.bargeIn(nowMs).also { actions ->
                if (actions.isNotEmpty()) {
                    saying = Saying.NOTHING
                    taken = true
                }
            }
        }
        return taken
    }

    // ---------------------------------------------------------------- the assistant's side

    /**
     * The existing mode bound spoken output as the reply to the owner's turn: the microphone closes. Also when the
     * dialogue still listened (a reply it did not hand over itself): the own voice is never taken for the owner.
     */
    fun replySpeechStarted(nowMs: Long) = event(nowMs) {
        if (flow.phase == Phase.LISTENING || flow.phase == Phase.HEARING || flow.phase == Phase.PAUSE) flow.workStarted(nowMs)
        flow.replySpeechStarted(nowMs)
    }

    /** The spoken reply ended by itself; listening comes back after the short gap (also when its start was missed). */
    fun replySpeechFinished(nowMs: Long) = event(nowMs) {
        when {
            flow.phase == Phase.SPEAKING && saying != Saying.STAND_DOWN -> flow.replySpeechFinished(nowMs)
            flow.phase == Phase.WORKING -> flow.replySpeechStarted(nowMs) + flow.replySpeechFinished(nowMs)
            else -> emptyList()
        }
    }

    /** The reply came without speech (voice output off, shown only). */
    fun replyWithoutSpeech(nowMs: Long) = event(nowMs) { flow.replyWithoutSpeech(nowMs) }

    /** The sentence of [Host.speakPrompt] has been spoken (or could not be). */
    fun promptFinished(nowMs: Long) = event(nowMs) {
        val was = saying
        saying = Saying.NOTHING
        when {
            was == Saying.STAND_DOWN && flow.phase == Phase.SPEAKING -> flow.replySpeechFinished(nowMs)
            was == Saying.PROMPT && flow.phase == Phase.PROMPTING -> flow.promptFinished(nowMs)
            else -> emptyList()
        }
    }

    // ---------------------------------------------------------------- announcements

    /** May an unasked announcement be spoken now? [AnnounceSlot.NO] while the dialogue is off. */
    fun announceSlot(nowMs: Long): AnnounceSlot = flow.announceSlot(nowMs)

    /** An announcement starts to be spoken: the microphone closes for it. False: it was not the moment. */
    fun announcementStarted(nowMs: Long): Boolean {
        var started = false
        event(nowMs) {
            started = saying == Saying.NOTHING && flow.announcementStarted(nowMs)
            emptyList()
        }
        return started
    }

    /** The announcement is over: listening goes on in the same window. */
    fun announcementFinished(nowMs: Long) = event(nowMs) {
        if (flow.phase == Phase.PROMPTING && saying == Saying.NOTHING) flow.promptFinished(nowMs) else emptyList()
    }

    // ---------------------------------------------------------------- lifecycle

    /** The owner changed a setting: a running conversation takes it over at its next quiet moment. */
    fun settingsChanged(nowMs: Long) {
        if (flow.phase == Phase.OFF) return
        stale = true
        event(nowMs) { emptyList() }
    }

    /**
     * The conversation ended or paused in the existing mode: the dialogue is off until the next round. Host calls of
     * the ended dialogue that are still waiting are dropped.
     */
    fun end() {
        flow = DialogFlow()
        stale = false
        saying = Saying.NOTHING
        pendingVolume = null
        readBack = null
        scores.clear()
        lastHeard = ""
        silentRounds = 0
        coldNext = false
        offerAnnouncement = false
        deferred.clear()
        host.wakeAt(null)
    }

    // ---------------------------------------------------------------- inside

    private fun begin(nowMs: Long): List<Action> {
        settings = host.settings()
        flow = DialogFlow(settings.timing, DialogFlow.Features(wakeWord = false, bargeIn = settings.bargeIn,
            askBack = settings.askBack, speechCancelsWork = false), AskBack.Policy(), settings.names)
        stale = false
        saying = Saying.NOTHING
        pendingVolume = null
        readBack = null
        scores.clear()
        silentRounds = 0
        coldNext = false
        return flow.start(nowMs, byOwner = true)
    }

    /** A recogniser event while the dialogue is off (switched on during a running round): it starts now. */
    private fun ensureOn(nowMs: Long): List<Action> = if (flow.phase == Phase.OFF) begin(nowMs) else emptyList()

    private fun event(nowMs: Long, mayListen: Boolean = true, block: () -> List<Action>) {
        val before = flow.phase
        perform(nowMs, block())
        if (flow.phase == Phase.HALTED && before != Phase.HALTED) {
            // Without a wake-word detector, rest means: paused until the owner taps (as today).
            val reason = flow.lastReason ?: Reason.SILENCE_WINDOW_USED_UP
            val spoken = lastHeard
            if (reason == Reason.OWNER_END_WORD) defer { host.endConversation(spoken) }
            else defer { host.restConversation(reason) }
        }
        if (stale && idle()) {
            val actions = begin(nowMs)
            perform(nowMs, actions)
        }
        sync(nowMs, mayListen)
        flush()
    }

    private fun idle(): Boolean = flow.phase == Phase.LISTENING && flow.turnText.isEmpty() && flow.awaiting == null &&
        saying == Saying.NOTHING

    private fun perform(nowMs: Long, actions: List<Action>) {
        for (action in actions) when (action) {
            is Action.StartWork -> startWork(nowMs, action)
            is Action.Say -> say(nowMs, action.prompt)
            is Action.StopSpeaking -> {
                saying = Saying.NOTHING
                defer { host.stopSpeaking() }
            }
            // The app reports no level over its own voice; its monitor confirms an interruption by itself (bargeIn).
            Action.DuckSpeech, Action.RestoreSpeech -> Unit
            Action.CancelWork -> defer { host.cancelWork() }
            Action.OfferResume -> defer { host.offerResume() }
            Action.Acknowledge -> defer { host.acknowledge() }
            is Action.ChangeVolume -> pendingVolume = action.louder
        }
        // A change inside a turn is made without a spoken sentence.
        pendingVolume?.let { louder ->
            pendingVolume = null
            defer { host.changeVolume(louder) }
        }
        if (flow.turnText.isEmpty() && flow.phase != Phase.WORKING && flow.awaiting == null) scores.clear()
    }

    private fun startWork(nowMs: Long, work: Action.StartWork) {
        val score = scores.minOrNull()
        scores.clear()
        if (work.why == Handover.CONTROL_WORD || work.confirmed || !settings.askBack) return handOver(work.text)
        // An unknown score is no evidence of doubt: the outward lanes read every order back themselves ("Soll ich
        // …?"), so only a MEASURED doubt adds a question of its own (owner decision open, area page question 10).
        val decision = AskBack.decide(AskBack.Input(text = work.text, heardSpeech = true, confidence = score,
            unfinished = false, missing = emptyList(),
            effect = if (score == null) AskBack.Effect.NONE else host.effectOf(work.text),
            asksInARow = flow.asksInARow, confirmed = false))
        when (decision) {
            AskBack.Decision.Proceed, AskBack.Decision.StayQuiet -> handOver(work.text)
            is AskBack.Decision.Ask -> {
                readBack = decision.detail
                val actions = flow.ask(prompt(decision.kind), nowMs)
                if (actions.isEmpty()) handOver(work.text) else perform(nowMs, actions)
            }
            is AskBack.Decision.StandDown -> {
                // Nothing is guessed: the turn is not handed over, and this sentence is its whole reply.
                val text = AskBackWording.standDown(variation++, lastSaid)
                lastSaid = text
                perform(nowMs, flow.replySpeechStarted(nowMs))
                saying = Saying.STAND_DOWN
                defer { host.speakPrompt(text) }
            }
        }
    }

    private fun handOver(text: String) {
        defer { host.handOver(text) }
    }

    private fun say(nowMs: Long, prompt: Prompt) {
        if (prompt == Prompt.NOTICE) {
            val louder = pendingVolume
            if (louder == null) {
                // Nothing to say: the notice is over at once.
                perform(nowMs, flow.promptFinished(nowMs))
                return
            }
            pendingVolume = null
            saying = Saying.PROMPT
            defer { host.speakPrompt(host.changeVolume(louder)) }
            return
        }
        val ask = when (prompt) {
            Prompt.REPEAT -> AskBack.Decision.Ask(AskBack.Kind.REPEAT)
            Prompt.CHECK_FINISHED -> AskBack.Decision.Ask(AskBack.Kind.CHECK_FINISHED)
            Prompt.MISSING -> AskBack.Decision.Ask(AskBack.Kind.MISSING, readBack)
            Prompt.CONFIRM_HEARD -> AskBack.Decision.Ask(AskBack.Kind.CONFIRM_HEARD, readBack)
            Prompt.NOTICE -> return
        }
        val text = AskBackWording.question(ask, variation++, lastSaid)
        lastSaid = text
        saying = Saying.PROMPT
        defer { host.speakPrompt(text) }
    }

    private fun prompt(kind: AskBack.Kind): Prompt = when (kind) {
        AskBack.Kind.REPEAT -> Prompt.REPEAT
        AskBack.Kind.CHECK_FINISHED -> Prompt.CHECK_FINISHED
        AskBack.Kind.MISSING -> Prompt.MISSING
        AskBack.Kind.CONFIRM_HEARD -> Prompt.CONFIRM_HEARD
    }

    /** Keeps the recogniser in step with the dialogue and asks for the next moment to look again. */
    private fun sync(nowMs: Long, mayListen: Boolean) {
        when (flow.phase) {
            Phase.OFF -> {
                host.wakeAt(null)
                return
            }
            Phase.WORKING, Phase.PROMPTING, Phase.SPEAKING, Phase.HALTED, Phase.STANDBY -> host.stopListening()
            Phase.LISTENING, Phase.HEARING, Phase.PAUSE ->
                if (mayListen && flow.microphone(nowMs) == Microphone.OPEN) {
                    if (offerAnnouncement) {
                        // The announcement goes first; if it starts, the microphone closes again for it.
                        offerAnnouncement = false
                        defer { host.offerAnnouncement() }
                    }
                    val cold = coldNext
                    coldNext = false
                    host.listen(cold)
                }
        }
        offerAnnouncement = false
        val next = listOfNotNull(flow.nextDeadlineMs(nowMs), flow.opensAtMs(nowMs)).minOrNull()
        // Never sooner than a short moment: a deadline that is already due is acted on at the next tick.
        host.wakeAt(next?.let { maxOf(it, nowMs + MIN_WAKE_MS) })
    }

    private fun defer(call: () -> Unit) {
        deferred += call
    }

    private fun flush() {
        if (flushing) return
        flushing = true
        try {
            while (deferred.isNotEmpty()) deferred.removeAt(0).invoke()
        } finally {
            flushing = false
        }
    }

    companion object {
        /** As the existing mode: a fresh native recogniser every few silent rounds clears a stuck service. */
        const val COLD_RECOGNIZER_EVERY_SILENT_ROUNDS = 6
        /** Shortest time between two looks; a due deadline is acted on at the next one. */
        const val MIN_WAKE_MS = 20L
        /**
         * The existing recovery re-arms a failed round after 800 to 1600 ms
         * ([at.heinz.deviceai.cognitive.ContinuousConversationMode.recoveryRetryDelayMs] and its service-failure
         * delay); the dialogue starts no round of its own before that, so the recovery keeps its pace and its bound.
         */
        const val RECOVERY_GUARD_MS = 1_600L
        /** The classic choice "Kurz · nach drei stillen Versuchen pausieren" as a window: about three silent rounds. */
        const val SHORT_LISTEN_WINDOW_MS = 20_000L

        /** The dialogue's listening window from the existing mode's window (0 = the classic short choice), bounded. */
        fun listenWindowMs(silenceWindowMs: Long): Long =
            (if (silenceWindowMs <= 0L) SHORT_LISTEN_WINDOW_MS else silenceWindowMs)
                .coerceIn(DialogTiming.MIN_LISTEN_WINDOW_MS, DialogTiming.MAX_LISTEN_WINDOW_MS)
    }
}
