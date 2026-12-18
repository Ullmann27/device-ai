package at.heinz.deviceai

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import at.heinz.deviceai.cognitive.LocalSpeechEngine
import at.heinz.deviceai.cognitive.LocalSpeechInputPolicy
import at.heinz.deviceai.cognitive.LocalSpeechSession
import at.heinz.deviceai.cognitive.GermanOnDeviceSpeechLocale
import at.heinz.deviceai.cognitive.SpeechTurnRecovery

/** Owner-gesture, main-thread, bounded on-device recognition. No service launch,
 * download, transcript persistence or automatic tool execution. Android client/busy handover
 * failures are recovered inside the turn by a bounded warm → warm → cold restart
 * ([at.heinz.deviceai.cognitive.SpeechRecoveryPolicy]); every other error ends the turn. */
internal class AndroidOnDeviceSpeechInput(private val context: Context) {
    private val handler = Handler(Looper.getMainLooper())
    /** End-of-sentence silence requested for the round that is created next (see [start]). */
    private var nextEndSilenceMs = SENTENCE_END_SILENCE_MS
    private var warmRecognizer: SpeechRecognizer? = null
    private var warmEngine: LocalSpeechEngine = LocalSpeechEngine.NONE
    private val germanLocale = GermanOnDeviceSpeechLocale()

    private fun destroyWarmRecognizer() {
        val recognizer = warmRecognizer
        warmRecognizer = null
        warmEngine = LocalSpeechEngine.NONE
        runCatching { recognizer?.cancel() }
        runCatching { recognizer?.destroy() }
    }

    private fun acquireWarmRecognizer(): SpeechRecognizer {
        val selected = engine()
        check(selected != LocalSpeechEngine.NONE) { "SPEECH_RECOGNITION_UNAVAILABLE" }
        warmRecognizer?.takeIf { warmEngine == selected }?.let { return it }
        destroyWarmRecognizer()
        return when (selected) {
            LocalSpeechEngine.ON_DEVICE -> if (Build.VERSION.SDK_INT >= 31) {
                SpeechRecognizer.createOnDeviceSpeechRecognizer(context)
            } else error("ON_DEVICE_RECOGNITION_REQUIRES_API_31")
            LocalSpeechEngine.NONE -> error("SPEECH_RECOGNITION_UNAVAILABLE")
        }.also {
            warmRecognizer = it
            warmEngine = selected
        }
    }

    private val session = LocalSpeechSession(object : LocalSpeechSession.Platform {
        override fun available() = this@AndroidOnDeviceSpeechInput.available()
        override fun microphoneGranted() = this@AndroidOnDeviceSpeechInput.microphoneGranted()
        override fun scheduleTimeout(task: () -> Unit): () -> Unit {
            val runnable = Runnable(task)
            handler.postDelayed(runnable, 30_000L)
            return { handler.removeCallbacks(runnable) }
        }
        override fun create(callbacks: LocalSpeechSession.Callbacks): LocalSpeechSession.Recognizer {
            var recognizer = acquireWarmRecognizer()
            var closed = false
            lateinit var recovery: SpeechTurnRecovery
            lateinit var listener: RecognitionListener
            val language = germanLocale
            var languageRetry: Runnable? = null
            // A recogniser may ignore these extras; the dialogue course then simply waits for its own end of round.
            val endSilenceMs = nextEndSilenceMs

            fun intent() = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, language.tag)
                putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
                putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, false)
                putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
                putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, endSilenceMs)
                putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, endSilenceMs)
            }

            fun startNative() {
                if (!closed) recognizer.startListening(intent())
            }

            fun restartCold() {
                if (closed) return
                destroyWarmRecognizer()
                recognizer = acquireWarmRecognizer()
                recognizer.setRecognitionListener(listener)
                startNative()
            }

            listener = object : RecognitionListener {
                override fun onReadyForSpeech(params: Bundle?) = callbacks.ready()
                override fun onBeginningOfSpeech() { if (!closed) callbacks.speechBegan() }
                override fun onRmsChanged(rmsdB: Float) {}
                override fun onBufferReceived(buffer: ByteArray?) {}
                override fun onEndOfSpeech() { if (!closed) callbacks.speechEnded() }
                override fun onError(error: Int) {
                    if (closed) return
                    val failure = classifySpeechError(error)
                    if (languageRetry != null) return
                    if (language.retry(failure)) {
                        val retry = Runnable {
                            languageRetry = null
                            if (closed) return@Runnable
                            runCatching { restartCold() }.onFailure {
                                destroyWarmRecognizer()
                                if (!closed) callbacks.failed(LocalSpeechInputPolicy.Failure.START_FAILED)
                            }
                        }
                        languageRetry = retry
                        if (!handler.postDelayed(retry, 250L)) {
                            languageRetry = null
                            callbacks.failed(LocalSpeechInputPolicy.Failure.START_FAILED)
                        }
                        return
                    }
                    // Fold7 (#641): a single warm retry was not enough after TTS released the audio
                    // path. Escalate warm → warm → cold inside this turn before giving up.
                    if (isWarmRetryableSpeechError(error) && recovery.recoverableError(failure)) return
                    if (error != SpeechRecognizer.ERROR_NO_MATCH &&
                        error != SpeechRecognizer.ERROR_SPEECH_TIMEOUT) destroyWarmRecognizer()
                    callbacks.failed(failure)
                }
                override fun onResults(results: Bundle?) {
                    // Optional score of the first result (the one that is used); -1 or missing means none.
                    callbacks.scored(results?.getFloatArray(SpeechRecognizer.CONFIDENCE_SCORES)?.firstOrNull())
                    callbacks.result(results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty())
                }
                override fun onPartialResults(partialResults: Bundle?) {}
                override fun onEvent(eventType: Int, params: Bundle?) {}
            }

            recovery = SpeechTurnRecovery(
                schedule = { delayMs, task ->
                    val runnable = Runnable(task)
                    handler.postDelayed(runnable, delayMs)
                    val cancel: () -> Unit = { handler.removeCallbacks(runnable) }
                    cancel
                },
                startWarm = ::startNative,
                restartCold = ::restartCold,
                giveUp = { failure ->
                    destroyWarmRecognizer()
                    if (!closed) callbacks.failed(failure)
                }
            )

            try {
                recognizer.setRecognitionListener(listener)
            } catch (error: RuntimeException) {
                destroyWarmRecognizer()
                throw error
            }

            return object : LocalSpeechSession.Recognizer {
                override fun start() = startNative()
                override fun cancel() {
                    if (closed) return
                    closed = true
                    recovery.close()
                    languageRetry?.let { handler.removeCallbacks(it) }
                    languageRetry = null
                    runCatching { recognizer.cancel() }
                }
                override fun destroy() {
                    // End this turn lease only. The native recognizer stays warm until Platform.shutdown().
                    closed = true
                    recovery.close()
                    languageRetry?.let { handler.removeCallbacks(it) }
                    languageRetry = null
                }
            }
        }
        override fun shutdown() = destroyWarmRecognizer()
    })

    fun available(): Boolean = engine() != LocalSpeechEngine.NONE

    private fun engine(): LocalSpeechEngine {
        val onDevice = Build.VERSION.SDK_INT >= 31 &&
            runCatching { SpeechRecognizer.isOnDeviceRecognitionAvailable(context) }.getOrDefault(false)
        return LocalSpeechEngine.choose(Build.VERSION.SDK_INT, onDevice)
    }
    fun microphoneGranted() = context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
    fun cancel() { checkMainThread(); session.cancel() }
    fun shutdown() { checkMainThread(); session.shutdown() }
    /** Drop the pooled native recognizer so the next [start] creates a fresh one (cold start). */
    fun resetRecognizer() { checkMainThread(); session.cancel(); destroyWarmRecognizer() }
    /**
     * [events]: speech begin/end and the score of this round, for the dialogue course of the hands-free conversation.
     * [endSilenceMs]: the silence after which the recogniser may end the round (bounded; the device may ignore it).
     * Dictation passes neither and keeps [SENTENCE_END_SILENCE_MS].
     */
    fun start(
        onState: (Boolean) -> Unit,
        onText: (String) -> Unit,
        onError: (String) -> Unit,
        onFailure: ((LocalSpeechInputPolicy.Failure) -> Unit)? = null,
        events: LocalSpeechSession.RoundEvents? = null,
        endSilenceMs: Long = SENTENCE_END_SILENCE_MS
    ) {
        checkMainThread()
        nextEndSilenceMs = endSilenceMs.coerceIn(MIN_END_SILENCE_MS, SENTENCE_END_SILENCE_MS)
        try {
            session.start(onState, onText, onError, onFailure, events)
        } finally {
            nextEndSilenceMs = SENTENCE_END_SILENCE_MS
        }
    }
    private fun checkMainThread() = check(Looper.myLooper() == Looper.getMainLooper())
}

/** Pause after which a spoken sentence counts as finished (hands-free turn and dictation alike). */
internal const val SENTENCE_END_SILENCE_MS = 3_000L

/**
 * Shortest end-of-round silence the dialogue course asks for: it ends recogniser rounds early and decides itself,
 * with the owner's thinking pause, whether the turn is over (voice/dialog/DialogConductor).
 */
internal const val MIN_END_SILENCE_MS = 1_000L

/** Android constants remain at the adapter boundary; the lifecycle policy has no Android dependency. */
internal fun classifySpeechError(error: Int): LocalSpeechInputPolicy.Failure = when (error) {
    SpeechRecognizer.ERROR_NO_MATCH -> LocalSpeechInputPolicy.Failure.NO_MATCH
    SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> LocalSpeechInputPolicy.Failure.NO_INPUT
    SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> LocalSpeechInputPolicy.Failure.PERMISSION
    SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED -> LocalSpeechInputPolicy.Failure.LANGUAGE_UNSUPPORTED
    SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE -> LocalSpeechInputPolicy.Failure.LANGUAGE_UNAVAILABLE
    SpeechRecognizer.ERROR_CLIENT, SpeechRecognizer.ERROR_RECOGNIZER_BUSY,
    SpeechRecognizer.ERROR_TOO_MANY_REQUESTS -> LocalSpeechInputPolicy.Failure.BUSY
    SpeechRecognizer.ERROR_AUDIO -> LocalSpeechInputPolicy.Failure.AUDIO
    SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> LocalSpeechInputPolicy.Failure.NETWORK
    SpeechRecognizer.ERROR_SERVER, SpeechRecognizer.ERROR_SERVER_DISCONNECTED -> LocalSpeechInputPolicy.Failure.SERVICE_FAILURE
    else -> LocalSpeechInputPolicy.Failure.SERVICE_FAILURE
}

internal fun isWarmRetryableSpeechError(error: Int): Boolean =
    error == SpeechRecognizer.ERROR_CLIENT || error == SpeechRecognizer.ERROR_RECOGNIZER_BUSY
