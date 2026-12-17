package at.heinz.deviceai.localmodel

import java.util.concurrent.atomic.AtomicBoolean

/**
 * Owner switch "Schneller schreiben: AN (Standard) | AUS" for speculative decoding (multi-token prediction, MTP)
 * of the LiteRT-LM engine. Owner mandate of 17.12.2026: build in a faster local model path without asking again.
 *
 * What it is: model files such as Gemma 4 E4B carry a small drafter that proposes several tokens at once; the
 * main model verifies them. LiteRT-LM 0.18.0 already exposes it per conversation
 * (`ConversationConfig.enableSpeculativeDecoding`) and reports it per file
 * (`ModelInfo.Llm.hasSpeculativeDecodingSupport`). Same model file, same library; nothing is downloaded.
 * The publisher states the output distribution is unchanged and measured 17.0 → 21.1–29.5 tokens/s (CPU) on a
 * Samsung S26 Ultra for Gemma 4 E4B, with 120–320 MB more memory (model card, litert-community). On the owner's
 * Fold7 NOTHING has been measured by this project (NOT_RUN); every owner text says so.
 *
 * Pure decision logic, no Android dependency. It mirrors [LocalModelAcceleration]:
 *  - Tried only when the imported model file itself reports a drafter.
 *  - A start that throws is repeated once without speculation and the switch goes back to AUS.
 *  - Crash-loop guard: a durable marker is written before the native start and before the first answer of a
 *    model file with speculation. A marker still set at the next load means the process died there: the switch
 *    goes back to AUS and the owner is told.
 * Load admission, the thermal guard, the thread budget and the CPU/GPU switch are untouched.
 */
object LocalSpeculativeDecoding {
    const val PREFERENCES = "continuum.speculative_decoding"
    const val KEY_ENABLED = "enabled"
    const val KEY_LOAD_PENDING = "load_pending"
    const val KEY_GENERATION_PENDING = "generation_pending"
    const val KEY_PROVEN_MODEL = "proven_model_sha256"
    const val KEY_NOTICE = "last_notice"

    /** The owner asked for the faster path; the guards below take it back if the device does not carry it. */
    const val DEFAULT_ENABLED = true
    const val UNMEASURED = "am Gerät noch nicht gemessen"

    enum class Notice(val ownerMessage: String) {
        START_FAILED("Schneller schreiben ($UNMEASURED): Der Start mit Entwurfsmodell ist fehlgeschlagen. " +
            "Das Modell läuft ohne und der Schalter steht auf AUS."),
        LOAD_INTERRUPTED("Schneller schreiben ($UNMEASURED): Beim letzten Laden mit Entwurfsmodell wurde die App " +
            "beendet. Damit das nicht bei jedem Start wieder passiert, steht der Schalter auf AUS."),
        GENERATION_INTERRUPTED("Schneller schreiben ($UNMEASURED): Während der ersten Antwort mit Entwurfsmodell " +
            "wurde die App beendet. Der Schalter steht auf AUS."),
        NOT_IN_MODEL("Schneller schreiben: Diese Modelldatei bringt kein Entwurfsmodell mit. " +
            "Das Modell läuft wie bisher."),
        GUARD_NOT_WRITABLE("Schneller schreiben ($UNMEASURED): Der Absturzschutz konnte nicht gespeichert werden. " +
            "Ohne ihn wird das Entwurfsmodell nicht versucht.")
    }

    data class Plan(val speculate: Boolean, val notice: Notice?)

    /** Result of one engine start: whether speculation is really configured and, if not as asked, why. */
    data class Started<T>(val value: T, val active: Boolean, val notice: Notice?, val failure: Throwable? = null) {
        fun ownerNotice(): String? = notice?.let { it.ownerMessage +
            (failure?.let { cause -> " Technischer Hinweis: " + (cause.message ?: cause.javaClass.simpleName).take(160) } ?: "") }
    }

    fun parseNotice(raw: String?): Notice? = Notice.entries.firstOrNull { it.name == raw }

    fun actionLabel(enabled: Boolean): String =
        if (enabled) "SCHNELLER SCHREIBEN · AUSSCHALTEN" else "SCHNELLER SCHREIBEN · EINSCHALTEN"

    /**
     * Model-centre status. [active] is what the loaded engine is configured with (null: no model loaded);
     * [modelSupports] is what the loaded model file reports (null: unknown or no model loaded).
     */
    fun statusText(enabled: Boolean, active: Boolean?, modelSupports: Boolean?, notice: Notice?): String = buildString {
        append("Schneller schreiben (Entwurfsmodell, MTP): ").append(if (enabled) "AN" else "AUS").append(". ")
        append(when (active) {
            null -> "Kein Modell geladen."
            true -> "Das geladene Modell schreibt mit Entwurfsmodell."
            false -> "Das geladene Modell schreibt ohne Entwurfsmodell."
        })
        if (active != null && active != enabled && modelSupports != false)
            append(" Die Einstellung wirkt beim nächsten Laden des Modells.")
        when (modelSupports) {
            true -> append("\nDie Modelldatei bringt ein Entwurfsmodell mit.")
            false -> append("\nDie Modelldatei bringt kein Entwurfsmodell mit.")
            null -> {}
        }
        notice?.let { append("\nLetzter Hinweis: ").append(it.ownerMessage) }
        append("\nHerstellerangabe für Gemma 4 E4B auf einem Samsung S26 Ultra (CPU): 17,0 Token je Sekunde ohne und " +
            "21,1 bis 29,5 mit Entwurfsmodell, bei 120 bis 320 MB mehr Arbeitsspeicher; die Antworten " +
            "bleiben laut Hersteller gleich. Auf diesem Gerät ist weder Tempo noch Wärme gemessen – vergleiche mit " +
            "der Evaluation im Modellzentrum. Schlägt der Start fehl oder wird die App dabei beendet, schaltet " +
            "Continuum das Entwurfsmodell selbst wieder aus.")
    }
}

/** Durable owner preference and guard markers. A setter that cannot store its value durably MUST throw. */
interface LocalSpeculativeDecodingStore {
    var enabled: Boolean
    var loadPending: Boolean
    var generationPending: Boolean
    /** SHA-256 of the model file whose answer with speculation completed at least once; null when none. */
    var provenModel: String?
    var notice: LocalSpeculativeDecoding.Notice?
}

class LocalSpeculativeDecodingController(private val store: LocalSpeculativeDecodingStore) {
    val enabled: Boolean
        @Synchronized get() = runCatching { store.enabled }.getOrDefault(false)

    val notice: LocalSpeculativeDecoding.Notice?
        @Synchronized get() = runCatching { store.notice }.getOrNull()

    /** Explicit owner decision. It starts a new attempt: earlier markers and notices no longer apply. */
    @Synchronized fun set(enabled: Boolean) {
        store.enabled = enabled
        store.loadPending = false
        store.generationPending = false
        store.notice = null
    }

    /**
     * Decision for the next engine start. Reading the plan applies the crash-loop guard before any native call.
     * [modelSupports] null (the file could not be asked) is treated like "no drafter".
     */
    @Synchronized fun plan(modelSupports: Boolean?): LocalSpeculativeDecoding.Plan {
        if (!enabled) return LocalSpeculativeDecoding.Plan(false, null)
        val interrupted = runCatching {
            when {
                store.loadPending -> LocalSpeculativeDecoding.Notice.LOAD_INTERRUPTED
                store.generationPending -> LocalSpeculativeDecoding.Notice.GENERATION_INTERRUPTED
                else -> null
            }
        }.getOrElse { LocalSpeculativeDecoding.Notice.GUARD_NOT_WRITABLE }
        if (interrupted != null) {
            runCatching { store.enabled = false }
            runCatching { store.loadPending = false }
            runCatching { store.generationPending = false }
            runCatching { store.notice = interrupted }
            return LocalSpeculativeDecoding.Plan(false, interrupted)
        }
        if (modelSupports != true) {
            // The switch stays as the owner set it: another model file may carry a drafter.
            runCatching { store.notice = LocalSpeculativeDecoding.Notice.NOT_IN_MODEL }
            return LocalSpeculativeDecoding.Plan(false, LocalSpeculativeDecoding.Notice.NOT_IN_MODEL)
        }
        return LocalSpeculativeDecoding.Plan(true, null)
    }

    /**
     * Runs [attempt] with the planned setting. An attempt with speculation that throws is followed by one without
     * unless [fallbackAllowed] says the failed attempt still owns native resources (then its failure is rethrown).
     * [attempt] is never called while this controller's monitor is held.
     */
    fun <T> start(
        modelSupports: Boolean?,
        fallbackAllowed: () -> Boolean = { true },
        attempt: (Boolean) -> T
    ): LocalSpeculativeDecoding.Started<T> {
        val plan = plan(modelSupports)
        if (!plan.speculate) return LocalSpeculativeDecoding.Started(attempt(false), false, plan.notice)
        val guarded = synchronized(this) { runCatching { store.loadPending = true }.isSuccess }
        if (!guarded) {
            synchronized(this) { runCatching { store.notice = LocalSpeculativeDecoding.Notice.GUARD_NOT_WRITABLE } }
            return LocalSpeculativeDecoding.Started(attempt(false), false,
                LocalSpeculativeDecoding.Notice.GUARD_NOT_WRITABLE)
        }
        val speculative = try {
            Result.success(attempt(true))
        } catch (failure: Throwable) {
            Result.failure(failure)
        }
        // The process survived the native start, whatever its result.
        synchronized(this) { runCatching { store.loadPending = false } }
        if (speculative.isSuccess) {
            synchronized(this) { runCatching { store.notice = null } }
            return LocalSpeculativeDecoding.Started(speculative.getOrThrow(), true, null)
        }
        val failure = speculative.exceptionOrNull()!!
        synchronized(this) {
            runCatching { store.enabled = false }
            runCatching { store.notice = LocalSpeculativeDecoding.Notice.START_FAILED }
        }
        if (!fallbackAllowed()) throw failure
        val plain = try {
            attempt(false)
        } catch (plainFailure: Throwable) {
            // The engine does not start without the drafter either (for example a failing GPU start): the drafter
            // is not the cause, so the owner's switch is put back and the caller's own fallback decides.
            synchronized(this) {
                runCatching { store.enabled = true }
                runCatching { store.notice = null }
            }
            plainFailure.addSuppressed(failure)
            throw plainFailure
        }
        return LocalSpeculativeDecoding.Started(plain, false, LocalSpeculativeDecoding.Notice.START_FAILED, failure)
    }

    /** True while the loaded engine speculates and this model file has not yet completed one answer that way. */
    @Synchronized fun generationNeedsMarker(active: Boolean?, modelSha256: String?): Boolean =
        active == true && modelSha256 != null && runCatching { store.provenModel }.getOrNull() != modelSha256

    @Synchronized fun generationStarting() {
        // An answer the owner asked for is not refused because the marker could not be written.
        runCatching { store.generationPending = true }
    }

    /** Any terminal event proves the process survived; only a completed answer proves the path for this file. */
    @Synchronized fun generationEnded(modelSha256: String, completed: Boolean) {
        runCatching { store.generationPending = false }
        if (completed) runCatching { store.provenModel = modelSha256 }
    }
}

/**
 * Marks the first answer of a model file with speculation (see [LocalSpeculativeDecodingController]). Engines
 * without speculation and model files with a completed answer pass through; events are forwarded unchanged.
 */
object LocalSpeculativeDecodingGuard {
    fun wrap(delegate: LocalModelRuntime, controller: LocalSpeculativeDecodingController): LocalModelRuntime =
        Guarded(delegate, controller)

    private class Guarded(
        private val delegate: LocalModelRuntime,
        private val controller: LocalSpeculativeDecodingController
    ) : LocalModelRuntime by delegate {
        // "by delegate" forwards interface default methods too; every generation entry point is listed.
        override fun stream(prompt: String, callback: LocalInferenceCallback) =
            guarded(callback) { delegate.stream(prompt, it) }

        override fun streamTextOnly(prompt: String, callback: LocalInferenceCallback) =
            guarded(callback) { delegate.streamTextOnly(prompt, it) }

        override fun streamDialogue(request: LocalDialogueRequest, callback: LocalInferenceCallback) =
            guarded(callback) { delegate.streamDialogue(request, it) }

        override fun streamThinking(prompt: String, callback: LocalInferenceCallback) =
            guarded(callback) { delegate.streamThinking(prompt, it) }

        override fun respondToTools(responses: List<LocalToolResponse>, callback: LocalInferenceCallback) =
            guarded(callback) { delegate.respondToTools(responses, it) }

        private fun guarded(callback: LocalInferenceCallback, start: (LocalInferenceCallback) -> Unit) {
            val model = delegate.loadedModel?.sha256
            if (model == null || !controller.generationNeedsMarker(delegate.speculativeDecodingActive, model)) {
                start(callback)
                return
            }
            controller.generationStarting()
            val ended = AtomicBoolean()
            try {
                start(LocalInferenceCallback { event ->
                    val terminal = event is LocalInferenceEvent.Completed || event is LocalInferenceEvent.Cancelled ||
                        event is LocalInferenceEvent.Failed
                    if (terminal && ended.compareAndSet(false, true))
                        controller.generationEnded(model, event is LocalInferenceEvent.Completed)
                    callback.onEvent(event)
                })
            } catch (rejected: Throwable) {
                if (ended.compareAndSet(false, true)) controller.generationEnded(model, false)
                throw rejected
            }
        }
    }
}
