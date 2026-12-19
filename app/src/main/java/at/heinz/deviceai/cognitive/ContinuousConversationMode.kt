package at.heinz.deviceai.cognitive

/**
 * Explicitly started hands-free conversation for the owner chat.
 *
 * A recognized utterance becomes one ordinary chat turn and the microphone reopens only
 * after the assistant's reply has finished (spoken or, with voice output off, rendered).
 * Ordinary dictation is unaffected: it is never routed through this mode.
 *
 * Pure state machine without Android dependencies. It grants NO tool or device-action
 * approval: every turn uses the normal chat path, and the activity pauses the mode while
 * any dialog (for example a consent or approval prompt) owns the window.
 */
class ContinuousConversationMode {
    enum class State { OFF, LISTENING, THINKING, SPEAKING, RESUMING, PAUSED }
    enum class Decision { IGNORE, SEND, STOP, PAUSE, RETRY_LISTEN, LISTEN }
    enum class Command { STOP, PAUSE }

    var state: State = State.OFF
        private set

    /** Increments for every listening turn; stale recognizer callbacks carry an older value. */
    var turn: Long = 0L
        private set

    private var session: String? = null
    private var replyUtterance: String? = null
    private var silentAttempts = 0
    private var recoveryAttempts = 0
    private var foregroundSuspendedAt: Long? = null
    private var silentSince: Long? = null

    /**
     * Owner-selected listening window in milliseconds. A speech pause is not a goodbye: while the
     * window is open, silence only re-arms the microphone. 0 keeps the classic limit of
     * [MAX_SILENT_RETRIES] silent attempts. The window is measured from the first silent result
     * after the last real activity (recognized speech, finished reply, owner tap) and is bounded by
     * [MAX_SILENCE_WINDOW_MS], so the mode still never listens without bound.
     */
    var silenceWindowMs: Long = 0L
        set(value) { field = value.coerceIn(0L, MAX_SILENCE_WINDOW_MS) }

    /** Explicit session interrupted by Android. */
    val foregroundRecoveryPending: Boolean get() = foregroundSuspendedAt != null

    /** True after a recognizer handover failure (busy/client) paused or is being retried: the
     * next microphone start should use a cold (freshly created) native recognizer. */
    var coldRecognizerRecommended: Boolean = false
        private set

    /** Recoverable listen failures of the current turn (0 after any successful recognition). */
    val recoveryAttemptsUsed: Int get() = recoveryAttempts

    val active: Boolean get() = state != State.OFF

    /** Explicit owner gesture. Returns false when the mode is already active. */
    fun start(sessionId: String): Boolean {
        if (active || sessionId.isBlank()) return false
        session = sessionId
        replyUtterance = null
        silentAttempts = 0
        silentSince = null
        recoveryAttempts = 0
        coldRecognizerRecommended = false
        foregroundSuspendedAt = null
        state = State.LISTENING
        turn++
        return true
    }

    fun stop() {
        state = State.OFF
        session = null
        replyUtterance = null
        silentAttempts = 0
        silentSince = null
        recoveryAttempts = 0
        coldRecognizerRecommended = false
        foregroundSuspendedAt = null
        turn++
    }

    /** Stop audio; retain prior consent. */
    fun suspendForBackground(elapsedMs: Long) {
        if (!active || state == State.PAUSED) return
        pause()
        foregroundSuspendedAt = elapsedMs
    }

    /** Brief same-session foreground recovery only. */
    fun restoreForeground(sessionId: String, elapsedMs: Long, canListen: Boolean, busy: Boolean): Decision {
        val at = foregroundSuspendedAt ?: return Decision.IGNORE
        if (session != sessionId) {
            stop()
            return Decision.STOP
        }
        if (elapsedMs < at || elapsedMs - at > FOREGROUND_GRACE_MS) {
            foregroundSuspendedAt = null
            return Decision.PAUSE
        }
        if (busy || !canListen) return Decision.IGNORE
        foregroundSuspendedAt = null
        state = State.LISTENING
        silentAttempts = 0
        silentSince = null
        recoveryAttempts = 0
        coldRecognizerRecommended = true
        turn++
        return Decision.LISTEN
    }

    /** The adapter has created a fresh native recognizer; the recommendation is consumed. */
    fun coldRecognizerUsed() { coldRecognizerRecommended = false }

    /** Token for a recognizer started now, or null when this is ordinary dictation. */
    fun listeningTurn(sessionId: String): Long? =
        if (state == State.LISTENING && session == sessionId) turn else null

    fun recognized(turnToken: Long, sessionId: String, text: String, nowMs: Long? = null): Decision {
        if (!current(turnToken, sessionId)) return Decision.IGNORE
        return when (command(text)) {
            Command.STOP -> { stop(); Decision.STOP }
            Command.PAUSE -> { pause(); Decision.PAUSE }
            null -> if (text.isBlank()) silence(nowMs) else {
                state = State.THINKING
                silentAttempts = 0
                silentSince = null
                recoveryAttempts = 0
                coldRecognizerRecommended = false
                replyUtterance = null
                Decision.SEND
            }
        }
    }

    /**
     * Retry silence at most thrice.
     * A recoverable handover failure (recognizer
     * busy/client error, start failure) is retried up to [MAX_RECOVERY_RETRIES] times with a cold
     * recognizer recommended from the second attempt on; afterwards, and for any other error,
     * the mode pauses so the owner decides. The mode never loops without bound.
     */
    fun listenFailed(turnToken: Long, sessionId: String, silence: Boolean, recoverable: Boolean = false,
                     retryBudget: Int = MAX_RECOVERY_RETRIES, nowMs: Long? = null): Decision {
        if (!current(turnToken, sessionId)) return Decision.IGNORE
        if (silence) return silence(nowMs)
        if (recoverable && recoveryAttempts < retryBudget.coerceIn(0, MAX_RECOVERY_RETRIES)) {
            recoveryAttempts++
            // A single-shot budget (service failure) re-arms with a fresh native recognizer at once.
            coldRecognizerRecommended = recoveryAttempts >= 2 || retryBudget <= 1
            turn++
            return Decision.RETRY_LISTEN
        }
        pause()
        // After exhausted recovery the owner's next tap must not reuse the stale recognizer.
        if (recoverable) coldRecognizerRecommended = true
        return Decision.PAUSE
    }

    /**
     * The recognizer delivered an audibly unfinished fragment (see [OwnerTurnCompletion]): the owner is
     * still talking. Listening re-arms at once; this is speech, so it neither counts as a silent round
     * nor ends the turn. The caller bounds how often it asks ([OwnerTurnAssembler]).
     */
    fun ownerContinues(turnToken: Long, sessionId: String): Decision {
        if (!current(turnToken, sessionId)) return Decision.IGNORE
        silentAttempts = 0
        silentSince = null
        recoveryAttempts = 0
        coldRecognizerRecommended = false
        turn++
        return Decision.RETRY_LISTEN
    }

    /** Delay before the automatic re-arm of [failure]; a service failure waits for the rebinding. */
    internal fun retryDelayMs(failure: LocalSpeechInputPolicy.Failure): Long =
        if (failure == LocalSpeechInputPolicy.Failure.SERVICE_FAILURE) SERVICE_FAILURE_RETRY_DELAY_MS
        else recoveryRetryDelayMs()

    /** Read after listenFailed increments the attempt: 800, 800, then 1600 ms. */
    fun recoveryRetryDelayMs(): Long = when (recoveryAttempts) {
        0, 1, 2 -> 800L
        else -> 1_600L
    }

    /** Await correction; retain existing consent. */
    fun ownerCorrection(sessionId: String): Boolean {
        if (!active || state == State.PAUSED) return false
        if (session != sessionId) {
            stop()
            return false
        }
        state = State.THINKING
        replyUtterance = null
        silentAttempts = 0
        silentSince = null
        recoveryAttempts = 0
        foregroundSuspendedAt = null
        turn++
        return true
    }

    /**
     * The dialogue course (voice/dialog/DialogConductor) rests the conversation: the owner's pause word, or its
     * listening window is used up. Paused exactly like after three silent attempts: the next tap resumes it.
     */
    fun rest(): Decision {
        if (!active || state == State.PAUSED) return Decision.IGNORE
        pause()
        coldRecognizerRecommended = true
        return Decision.PAUSE
    }

    /** The chat path did not accept the turn (for example busy or a pending draft). */
    fun sendRejected(): Decision {
        if (state != State.THINKING) return Decision.IGNORE
        pause()
        return Decision.PAUSE
    }

    /** Any assistant speech queued while a turn is answered becomes the reply to wait for. */
    fun assistantSpeechQueued(utteranceId: String) {
        if (state == State.THINKING || state == State.SPEAKING || state == State.RESUMING) {
            state = State.SPEAKING
            replyUtterance = utteranceId
        }
    }

    /**
     * Only the bound reply utterance counts. A completed (or failed, but visible) reply
     * reopens listening; an interruption by the owner or a stop action pauses the mode.
     */
    fun assistantSpeechFinished(utteranceId: String, interrupted: Boolean): Decision {
        if (state != State.SPEAKING || utteranceId != replyUtterance) return Decision.IGNORE
        replyUtterance = null
        if (interrupted) {
            pause()
            return Decision.PAUSE
        }
        state = State.RESUMING
        return Decision.LISTEN
    }

    /** Owner stop; callback-independent cancellation. */
    fun stopAssistantSpeech(stop: () -> Unit): Decision {
        val utterance = replyUtterance
        stop()
        return if (utterance == null) Decision.IGNORE
            else assistantSpeechFinished(utterance, interrupted = true)
    }

    /** The reply was rendered without audible speech (voice output off or unavailable). */
    fun replyIdle(): Decision {
        if (state != State.THINKING) return Decision.IGNORE
        state = State.RESUMING
        return Decision.LISTEN
    }

    /** The microphone reopens only when nothing else needs the owner's attention. */
    fun resume(sessionId: String, canListen: Boolean, busy: Boolean): Decision {
        if (state != State.RESUMING) return Decision.IGNORE
        if (sessionId != session) {
            stop()
            return Decision.STOP
        }
        if (busy) {
            state = State.THINKING // More of the reply may still follow.
            return Decision.IGNORE
        }
        if (!canListen) {
            pause()
            return Decision.PAUSE
        }
        state = State.LISTENING
        turn++
        return Decision.LISTEN
    }

    /** Microphone tap while the mode is active: speak now (barge-in) or resume after a pause. */
    fun ownerTap(sessionId: String): Decision {
        if (!active) return Decision.IGNORE
        if (sessionId != session) {
            stop()
            return Decision.STOP
        }
        state = State.LISTENING
        silentAttempts = 0
        silentSince = null
        recoveryAttempts = 0
        replyUtterance = null
        foregroundSuspendedAt = null
        turn++
        return Decision.LISTEN
    }

    private fun current(turnToken: Long, sessionId: String) =
        state == State.LISTENING && turnToken == turn && sessionId == session

    private fun silence(nowMs: Long? = null): Decision {
        val window = silenceWindowMs
        if (window > 0L && nowMs != null) {
            val since = silentSince ?: nowMs.also { silentSince = it }
            // A clock that ran backwards is treated as an expired window, never as an endless one.
            if (nowMs >= since && nowMs - since < window) {
                silentAttempts++
                // The warm recognizer is reused; a fresh one every few silent rounds clears a stuck service.
                coldRecognizerRecommended = silentAttempts % COLD_RECOGNIZER_EVERY_SILENT_ROUNDS == 0
                turn++
                return Decision.RETRY_LISTEN
            }
            pause()
            coldRecognizerRecommended = true
            return Decision.PAUSE
        }
        if (silentAttempts < MAX_SILENT_RETRIES) {
            silentAttempts++
            coldRecognizerRecommended = silentAttempts >= 2
            turn++
            return Decision.RETRY_LISTEN
        }
        pause()
        coldRecognizerRecommended = true
        return Decision.PAUSE
    }

    private fun pause() {
        state = State.PAUSED
        foregroundSuspendedAt = null
        replyUtterance = null
        silentAttempts = 0
        silentSince = null
        recoveryAttempts = 0
        turn++
    }

    companion object {
        const val MAX_SILENT_RETRIES = 3
        /** Selectable listening windows in seconds; 0 = classic three silent attempts. */
        val SILENCE_WINDOW_CHOICES_S = listOf(0, 60, 120, 300, 600)
        const val DEFAULT_SILENCE_WINDOW_S = 120
        const val MAX_SILENCE_WINDOW_MS = 600_000L
        private const val COLD_RECOGNIZER_EVERY_SILENT_ROUNDS = 6

        /** Stored value → supported window; anything unknown falls back to the default. */
        fun silenceWindowSeconds(stored: Int): Int =
            if (stored in SILENCE_WINDOW_CHOICES_S) stored else DEFAULT_SILENCE_WINDOW_S

        fun silenceWindowLabel(seconds: Int): String = when {
            seconds <= 0 -> "Kurz · nach drei stillen Versuchen pausieren"
            seconds < 120 -> "$seconds Sekunden weiter zuhören"
            else -> "${seconds / 60} Minuten weiter zuhören"
        }
        const val FOREGROUND_GRACE_MS = 15_000L
        /** Automatic retries after „Spracherkenner belegt“ before the owner is asked to tap. */
        const val MAX_RECOVERY_RETRIES = 3

        /**
         * Field P0 (Fold7, Code54): ERROR_SERVER / ERROR_SERVER_DISCONNECTED / unknown codes were
         * re-armed three times, the first time on the same dead pooled recognizer, so the mode
         * visibly switched itself on and off before pausing. A service failure now gets exactly
         * one delayed re-arm with a fresh recognizer, then pauses for a one-tap owner resume.
         */
        const val SERVICE_FAILURE_RETRY_BUDGET = 1
        const val SERVICE_FAILURE_RETRY_DELAY_MS = 1_500L

        /** Automatic re-arms allowed for [failure] within one hands-free turn. */
        internal fun recoveryBudget(failure: LocalSpeechInputPolicy.Failure): Int =
            if (failure == LocalSpeechInputPolicy.Failure.SERVICE_FAILURE) SERVICE_FAILURE_RETRY_BUDGET
            else if (isRecoverable(failure)) MAX_RECOVERY_RETRIES else 0

        /** Failures the on-device service typically clears by itself within seconds. */
        internal fun isRecoverable(failure: LocalSpeechInputPolicy.Failure): Boolean = when (failure) {
            LocalSpeechInputPolicy.Failure.BUSY, LocalSpeechInputPolicy.Failure.START_FAILED,
            LocalSpeechInputPolicy.Failure.AUDIO, LocalSpeechInputPolicy.Failure.SERVICE_FAILURE -> true
            else -> false
        }

        internal fun isSilence(failure: LocalSpeechInputPolicy.Failure): Boolean = when (failure) {
            LocalSpeechInputPolicy.Failure.NO_MATCH, LocalSpeechInputPolicy.Failure.NO_INPUT,
            LocalSpeechInputPolicy.Failure.TIMEOUT -> true
            else -> false
        }

        internal fun pauseReason(failure: LocalSpeechInputPolicy.Failure): String = when {
            isSilence(failure) -> "Ich habe nichts gehört."
            failure == LocalSpeechInputPolicy.Failure.SERVICE_FAILURE -> LocalSpeechInputPolicy.message(failure) +
                " Ein automatischer Versuch mit frischem Erkenner ist fehlgeschlagen; beim nächsten Start wird der Erkenner neu erstellt."
            isRecoverable(failure) -> LocalSpeechInputPolicy.message(failure) +
                " Mehrere automatische Versuche sind fehlgeschlagen; beim nächsten Start wird der Erkenner neu erstellt."
            else -> LocalSpeechInputPolicy.message(failure)
        }

        private val stopPhrases = setOf(
            "stopp", "stop", "halt", "ende", "beenden", "gespräch beenden", "gespräch stoppen",
            "gesprächsmodus beenden", "gesprächsmodus aus", "beende das gespräch"
        )
        private val pausePhrases = setOf("pause", "pause bitte", "warte", "warte kurz", "kurz warten")

        /** Only a whole utterance is a control command; "stopp die Musik" stays a normal turn. */
        fun command(text: String): Command? {
            val normalized = text.lowercase()
                .replace(Regex("[\\p{Punct}„“”‚‘’«»…]"), " ")
                .replace(Regex("\\s+"), " ")
                .trim()
            return when (normalized) {
                in stopPhrases -> Command.STOP
                in pausePhrases -> Command.PAUSE
                else -> null
            }
        }
    }
}
