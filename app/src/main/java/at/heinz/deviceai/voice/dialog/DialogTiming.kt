package at.heinz.deviceai.voice.dialog

/**
 * Owner-set timing of the spoken dialogue, bounded on every side.
 *
 * Pure values without Android dependencies. Nothing in this package reads a clock: every rule receives the current
 * time from its caller (in the app `SystemClock.elapsedRealtime()`), so a sequence can be replayed and checked to the
 * millisecond.
 *
 * Where the numbers come from:
 *  - [thinkPauseMs] is the owner's "wait some seconds before you start working". It is the silence after a sentence
 *    that sounds finished. Published defaults of voice platforms are far shorter (0.2 to 0.5 s after a model says
 *    "complete"), so this value is a deliberate owner preference, not a platform default.
 *  - [OPEN_MIN_WAIT_MS] and [MAX_SILENCE_MS]: a sentence that sounds unfinished gets 6 to 10 s. One vendor documents
 *    5 s as default and "7000 - 10000" for "users with frequent pauses"; the values here are a design choice inside
 *    that range and are NOT calibrated on a device.
 *  - [HOLD_WAIT_MS] and [MAX_TURN_CHARACTERS] repeat the bounds of the existing `OwnerTurnAssembler` (20 s, 4000
 *    characters); [RESUME_GAP_MS] and [BACKGROUND_GRACE_MS] repeat `CONVERSATION_RESUME_DELAY_MS` (450 ms) and
 *    `ContinuousConversationMode.FOREGROUND_GRACE_MS` (15 s); [MAX_LISTEN_WINDOW_MS] repeats
 *    `ContinuousConversationMode.MAX_SILENCE_WINDOW_MS` (600 s): the microphone never listens without bound.
 *  - [BARGE_IN_GUARD_MS] repeats the guard interval of the existing `VoiceBargeInDetector` (300 ms);
 *    [BARGE_IN_MIN_SPEECH_MS] is a design value (a cough or a door is shorter), not calibrated on a device.
 */
data class DialogTiming(
    /** Silence after a finished-sounding sentence before the turn is handed to work. */
    val thinkPauseMs: Long = DEFAULT_THINK_PAUSE_S * 1_000L,
    /** How long the open microphone waits for a first word before the dialogue goes to rest. */
    val listenWindowMs: Long = DEFAULT_LISTEN_WINDOW_S * 1_000L,
) {
    init {
        require(thinkPauseMs in MIN_THINK_PAUSE_MS..MAX_THINK_PAUSE_MS) { "think pause out of range" }
        require(listenWindowMs in MIN_LISTEN_WINDOW_MS..MAX_LISTEN_WINDOW_MS) { "listen window out of range" }
    }

    /** Silence allowed when nothing tells whether the sentence is finished. */
    val unsureWaitMs: Long get() = (thinkPauseMs + UNSURE_EXTRA_MS).coerceAtMost(MAX_SILENCE_MS)

    /** Silence allowed after an audibly unfinished sentence ("... weil", "... und", "ähm"). */
    val openWaitMs: Long get() = (thinkPauseMs * 2).coerceIn(OPEN_MIN_WAIT_MS, MAX_SILENCE_MS)

    companion object {
        /** Selectable thinking pauses in seconds. */
        val THINK_PAUSE_CHOICES_S: List<Int> = listOf(1, 2, 3, 4, 6, 8)
        const val DEFAULT_THINK_PAUSE_S = 2
        const val MIN_THINK_PAUSE_MS = 1_000L
        const val MAX_THINK_PAUSE_MS = 8_000L

        /** Selectable listening windows in seconds (the non-zero choices of the existing conversation mode). */
        val LISTEN_WINDOW_CHOICES_S: List<Int> = listOf(60, 120, 300, 600)
        const val DEFAULT_LISTEN_WINDOW_S = 120
        const val MIN_LISTEN_WINDOW_MS = 10_000L
        const val MAX_LISTEN_WINDOW_MS = 600_000L

        const val UNSURE_EXTRA_MS = 1_000L
        const val OPEN_MIN_WAIT_MS = 6_000L
        /** No rule in this package waits longer than this for the owner to go on, except after "warte". */
        const val MAX_SILENCE_MS = 10_000L
        /** Patience after the owner asked for time ("warte", "Moment"). */
        const val HOLD_WAIT_MS = 20_000L
        /** One spoken turn never grows beyond this, whatever the owner or the recogniser does. */
        const val MAX_TURN_MS = 120_000L
        const val MAX_TURN_CHARACTERS = 4_000
        /** One recognised piece; the existing speech session cuts at the same length. */
        const val MAX_PIECE_CHARACTERS = 2_000

        /** Gap between the end of our own voice and the reopened microphone. */
        const val RESUME_GAP_MS = 450L
        /** After the wake word (or an announcement at rest) the microphone waits this long for a first word. */
        const val WAKE_WINDOW_MS = 8_000L
        /** Sound that starts this soon after our own speech began is its echo onset, not the owner. */
        const val BARGE_IN_GUARD_MS = 300L
        /** Sound over our own speech counts as an interruption only when it lasts this long. */
        const val BARGE_IN_MIN_SPEECH_MS = 300L
        /** A short absence (screen rotation, permission sheet) resumes by itself; a longer one needs the owner. */
        const val BACKGROUND_GRACE_MS = 15_000L

        /** Stored value to a supported thinking pause; anything unknown falls back to the default. */
        fun thinkPauseSeconds(stored: Int): Int =
            if (stored in THINK_PAUSE_CHOICES_S) stored else DEFAULT_THINK_PAUSE_S

        /** Stored value to a supported listening window; anything unknown falls back to the default. */
        fun listenWindowSeconds(stored: Int): Int =
            if (stored in LISTEN_WINDOW_CHOICES_S) stored else DEFAULT_LISTEN_WINDOW_S

        /** Timing from two stored owner settings; never throws, whatever was stored. */
        fun fromStored(thinkPauseSeconds: Int, listenWindowSeconds: Int): DialogTiming = DialogTiming(
            thinkPauseMs = thinkPauseSeconds(thinkPauseSeconds) * 1_000L,
            listenWindowMs = listenWindowSeconds(listenWindowSeconds) * 1_000L)

        fun thinkPauseLabel(seconds: Int): String =
            if (seconds == 1) "1 Sekunde Denkpause" else "$seconds Sekunden Denkpause"
    }
}
