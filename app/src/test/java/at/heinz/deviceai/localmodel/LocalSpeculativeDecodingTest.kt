package at.heinz.deviceai.localmodel

import at.heinz.deviceai.localmodel.LocalSpeculativeDecoding.Notice
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/**
 * Decision logic of the owner switch „Schneller schreiben“ (speculative decoding, MTP). Host tests only: the
 * native LiteRT-LM start with a drafter is NOT_RUN and is represented by the attempt lambda.
 */
class LocalSpeculativeDecodingTest {
    /**
     * In-memory stand-in for the durable store. [snapshot] is "what is on disk at this moment": a controller on a
     * snapshot taken inside a native call models the process being killed there and started again.
     */
    private class Store(enabled: Boolean = LocalSpeculativeDecoding.DEFAULT_ENABLED) : LocalSpeculativeDecodingStore {
        var failWrites = false
        private var enabledValue = enabled
        private var loadValue = false
        private var generationValue = false
        private var provenValue: String? = null
        private var noticeValue: Notice? = null
        fun snapshot() = Store(enabledValue).also {
            it.loadValue = loadValue
            it.generationValue = generationValue
            it.provenValue = provenValue
            it.noticeValue = noticeValue
        }
        private fun <T> stored(value: T): T {
            if (failWrites) throw IllegalStateException("LOCAL_MODEL_SPECULATIVE_STATE_NOT_STORED")
            return value
        }
        override var enabled: Boolean
            get() = enabledValue
            set(value) { enabledValue = stored(value) }
        override var loadPending: Boolean
            get() = loadValue
            set(value) { loadValue = stored(value) }
        override var generationPending: Boolean
            get() = generationValue
            set(value) { generationValue = stored(value) }
        override var provenModel: String?
            get() = provenValue
            set(value) { provenValue = stored(value) }
        override var notice: Notice?
            get() = noticeValue
            set(value) { noticeValue = stored(value) }
    }

    private val sha = "c".repeat(64)

    @Test
    fun theOwnerMandateIsTheDefaultAndADrafterInTheFileIsRequired() {
        assertTrue(LocalSpeculativeDecoding.DEFAULT_ENABLED)
        val store = Store()
        val controller = LocalSpeculativeDecodingController(store)
        val attempts = mutableListOf<Boolean>()

        val started = controller.start(modelSupports = true) { attempts += it; "engine" }

        assertEquals(listOf(true), attempts)
        assertEquals("engine", started.value)
        assertTrue(started.active)
        assertNull(started.notice)
        assertNull(started.ownerNotice())
        assertFalse("the marker is cleared once the native start returned", store.loadPending)
        assertTrue(store.enabled)
    }

    @Test
    fun aFileWithoutDrafterOrAnUnknownFileStartsExactlyAsBeforeAndKeepsTheSwitch() {
        for (reported in listOf(false, null)) {
            val store = Store()
            val attempts = mutableListOf<Boolean>()
            val started = LocalSpeculativeDecodingController(store).start(reported) { attempts += it; 1 }
            assertEquals(listOf(false), attempts)
            assertFalse(started.active)
            assertEquals(Notice.NOT_IN_MODEL, started.notice)
            assertTrue("another model file may carry a drafter", store.enabled)
            assertFalse(store.loadPending)
        }
    }

    @Test
    fun switchedOffNeverTouchesTheDrafterOrTheMarkers() {
        val store = Store(enabled = false)
        val attempts = mutableListOf<Boolean>()
        val started = LocalSpeculativeDecodingController(store).start(true) { attempts += it; 1 }
        assertEquals(listOf(false), attempts)
        assertFalse(started.active)
        assertNull(started.notice)
        assertFalse(store.loadPending)
    }

    @Test
    fun aFailingStartFallsBackOnceAndSwitchesOff() {
        val store = Store()
        val controller = LocalSpeculativeDecodingController(store)
        val attempts = mutableListOf<Boolean>()
        val cause = IllegalStateException("drafter refused")

        val started = controller.start(true) { speculate ->
            attempts += speculate
            if (speculate) throw cause
            "plain"
        }

        assertEquals(listOf(true, false), attempts)
        assertEquals("plain", started.value)
        assertFalse(started.active)
        assertEquals(Notice.START_FAILED, started.notice)
        assertSame(cause, started.failure)
        assertTrue(started.ownerNotice()!!.contains("drafter refused"))
        assertFalse(store.enabled)
        assertFalse(store.loadPending)
        assertEquals(Notice.START_FAILED, controller.notice)
    }

    @Test
    fun noSecondEngineWhileTheFailedAttemptStillOwnsNativeHandles() {
        val store = Store()
        val attempts = mutableListOf<Boolean>()
        val cause = IllegalStateException("handles kept")
        try {
            LocalSpeculativeDecodingController(store).start(true, fallbackAllowed = { false }) {
                attempts += it
                throw cause
            }
            fail("the original failure must surface")
        } catch (failure: IllegalStateException) {
            assertSame(cause, failure)
        }
        assertEquals(listOf(true), attempts)
        assertFalse(store.loadPending)
    }

    @Test
    fun aStartThatFailsWithoutTheDrafterTooIsNotBlamedOnTheDrafter() {
        val store = Store()
        val controller = LocalSpeculativeDecodingController(store)
        val first = IllegalStateException("gpu start failed")
        val second = IllegalStateException("gpu start failed again")
        try {
            controller.start(true) { speculate -> throw if (speculate) first else second }
            fail("the plain failure must surface")
        } catch (failure: IllegalStateException) {
            assertSame(second, failure)
            assertSame(first, failure.suppressed.single())
        }
        assertTrue("the caller's own fallback (CPU) may still use the drafter", store.enabled)
        assertNull(store.notice)
        assertFalse(store.loadPending)
    }

    @Test
    fun aProcessKilledInsideTheStartSwitchesOffAtTheNextLoad() {
        val store = Store()
        var onDisk: Store? = null
        LocalSpeculativeDecodingController(store).start(true) { speculate ->
            if (speculate) onDisk = store.snapshot()
            1
        }
        val afterRestart = onDisk!!
        assertTrue("the marker was durable before the native call", afterRestart.loadPending)

        val controller = LocalSpeculativeDecodingController(afterRestart)
        val attempts = mutableListOf<Boolean>()
        val started = controller.start(true) { attempts += it; 1 }

        assertEquals(listOf(false), attempts)
        assertEquals(Notice.LOAD_INTERRUPTED, started.notice)
        assertFalse(afterRestart.enabled)
        assertFalse(afterRestart.loadPending)

        // Only an explicit owner decision starts a new attempt.
        controller.set(true)
        assertNull(controller.notice)
        assertTrue(controller.start(true) { 1 }.active)
    }

    @Test
    fun aProcessKilledInsideTheFirstAnswerSwitchesOffAtTheNextLoad() {
        val store = Store()
        val controller = LocalSpeculativeDecodingController(store)
        assertTrue(controller.generationNeedsMarker(active = true, modelSha256 = sha))
        controller.generationStarting()
        val afterRestart = store.snapshot()

        val plan = LocalSpeculativeDecodingController(afterRestart).plan(true)

        assertFalse(plan.speculate)
        assertEquals(Notice.GENERATION_INTERRUPTED, plan.notice)
        assertFalse(afterRestart.enabled)
        assertFalse(afterRestart.generationPending)
    }

    @Test
    fun onlyACompletedAnswerProvesTheModelFile() {
        val store = Store()
        val controller = LocalSpeculativeDecodingController(store)
        assertFalse(controller.generationNeedsMarker(active = false, modelSha256 = sha))
        assertFalse(controller.generationNeedsMarker(active = null, modelSha256 = sha))
        assertFalse(controller.generationNeedsMarker(active = true, modelSha256 = null))

        controller.generationStarting()
        controller.generationEnded(sha, completed = false)
        assertFalse(store.generationPending)
        assertTrue("a cancelled answer proves survival, not the path", controller.generationNeedsMarker(true, sha))

        controller.generationStarting()
        controller.generationEnded(sha, completed = true)
        assertFalse(controller.generationNeedsMarker(true, sha))
        assertTrue("another model file is unproven", controller.generationNeedsMarker(true, "d".repeat(64)))
    }

    @Test
    fun withoutAWritableGuardTheDrafterIsNotTried() {
        val store = Store().apply { failWrites = true }
        val attempts = mutableListOf<Boolean>()
        val started = LocalSpeculativeDecodingController(store).start(true) { attempts += it; 1 }
        assertEquals(listOf(false), attempts)
        assertFalse(started.active)
        assertEquals(Notice.GUARD_NOT_WRITABLE, started.notice)
    }

    @Test
    fun ownerTextsSayWhatIsMeasuredAndWhatIsNot() {
        val loaded = LocalSpeculativeDecoding.statusText(enabled = true, active = true, modelSupports = true, notice = null)
        assertTrue(loaded.contains("AN"))
        assertTrue(loaded.contains("schreibt mit Entwurfsmodell"))
        assertTrue(loaded.contains("Herstellerangabe"))
        assertTrue(loaded.contains("Auf diesem Gerät ist weder Tempo noch Wärme gemessen"))
        assertFalse(loaded.contains("wirkt beim nächsten Laden"))

        val pending = LocalSpeculativeDecoding.statusText(enabled = true, active = false, modelSupports = true, notice = null)
        assertTrue(pending.contains("wirkt beim nächsten Laden"))

        val none = LocalSpeculativeDecoding.statusText(enabled = true, active = false, modelSupports = false,
            notice = Notice.NOT_IN_MODEL)
        assertTrue(none.contains("bringt kein Entwurfsmodell mit"))
        assertFalse("nothing to wait for when the file has no drafter", none.contains("wirkt beim nächsten Laden"))

        assertTrue(LocalSpeculativeDecoding.statusText(false, null, null, null).contains("Kein Modell geladen."))
        assertEquals("SCHNELLER SCHREIBEN · AUSSCHALTEN", LocalSpeculativeDecoding.actionLabel(true))
        assertEquals("SCHNELLER SCHREIBEN · EINSCHALTEN", LocalSpeculativeDecoding.actionLabel(false))
        Notice.entries.forEach { assertEquals(it, LocalSpeculativeDecoding.parseNotice(it.name)) }
        assertNull(LocalSpeculativeDecoding.parseNotice("garbage"))
    }

    // ---- generation guard around a runtime ----

    private class FakeRuntime(override var speculativeDecodingActive: Boolean?) : LocalModelRuntime {
        override var state = LocalModelState.READY
        override val loadedModel: ImportedLocalModel? = ImportedLocalModel("fixture", "1", "c".repeat(64), 1,
            LocalModelCapabilities(true, false, false, false, true, 4_096, null, setOf(LocalModelBackend.CPU)))
        val starts = mutableListOf<String>()
        var rejectStart = false
        var active: LocalInferenceCallback? = null
        override fun load(id: String, version: String, callback: (Result<ImportedLocalModel>) -> Unit) { error("unused") }
        override fun unload(callback: (Result<Unit>) -> Unit) { error("unused") }
        override fun stream(prompt: String, callback: LocalInferenceCallback) = begin("stream", callback)
        override fun streamTextOnly(prompt: String, callback: LocalInferenceCallback) = begin("text-only", callback)
        override fun streamThinking(prompt: String, callback: LocalInferenceCallback) = begin("thinking", callback)
        override fun respondToTools(responses: List<LocalToolResponse>, callback: LocalInferenceCallback) =
            begin("tools", callback)
        private fun begin(label: String, callback: LocalInferenceCallback) {
            starts += label
            check(!rejectStart) { "A local model is not ready." }
            active = callback
        }
        override fun cancel() {}
        fun emit(event: LocalInferenceEvent) = active!!.onEvent(event)
    }

    private val completed = LocalInferenceEvent.Completed(LocalInferenceMetrics(1, 1, 1, null, null, null, 1))

    @Test
    fun theFirstAnswerWithDrafterIsMarkedUntilItsTerminalEvent() {
        val store = Store()
        val controller = LocalSpeculativeDecodingController(store)
        val fake = FakeRuntime(speculativeDecodingActive = true)
        val runtime = LocalSpeculativeDecodingGuard.wrap(fake, controller)
        val seen = mutableListOf<LocalInferenceEvent>()

        runtime.streamTextOnly("Hallo") { seen += it }
        assertTrue(store.generationPending)
        fake.emit(LocalInferenceEvent.TextDelta("Servus"))
        assertTrue("a delta is not terminal", store.generationPending)
        fake.emit(completed)

        assertFalse(store.generationPending)
        assertEquals(sha, store.provenModel)
        assertEquals(listOf(LocalInferenceEvent.TextDelta("Servus"), completed), seen)
        assertEquals(true, runtime.speculativeDecodingActive)

        // Proven file: later answers pass through without a marker.
        runtime.stream("noch einmal") { seen += it }
        assertFalse(store.generationPending)
        assertEquals(listOf("text-only", "stream"), fake.starts)
    }

    @Test
    fun anEngineWithoutDrafterAndARejectedStartLeaveNoMarker() {
        val plainStore = Store()
        val plain = FakeRuntime(speculativeDecodingActive = false)
        LocalSpeculativeDecodingGuard.wrap(plain, LocalSpeculativeDecodingController(plainStore)).stream("x") {}
        assertFalse(plainStore.generationPending)

        val store = Store()
        val rejecting = FakeRuntime(speculativeDecodingActive = true).apply { rejectStart = true }
        try {
            LocalSpeculativeDecodingGuard.wrap(rejecting, LocalSpeculativeDecodingController(store)).stream("x") {}
            fail("the rejection must surface")
        } catch (expected: IllegalStateException) {
            assertEquals("A local model is not ready.", expected.message)
        }
        assertFalse(store.generationPending)
        assertNull(store.provenModel)
    }
}
