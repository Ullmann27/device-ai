package at.heinz.deviceai.localmodel

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Load-time vision decision and the crash-loop guard of the vision start. */
class LocalVisionPlanTest {
    private fun declared(vararg backends: LocalModelBackend, tokens: Int? = 560) =
        LocalVisionDeclaration(true, backends.toSet(), tokens)

    @Test fun onlyAFileThatDeclaresVisionGetsAVisionPart() {
        assertEquals(LocalImageInput.MODEL_WITHOUT_VISION,
            LocalVisionPlanner.plan(null, LocalModelBackend.CPU, 4_096, false).notice)
        val textOnly = LocalVisionPlanner.plan(LocalVisionDeclaration(false, setOf(LocalModelBackend.CPU), null),
            LocalModelBackend.CPU, 4_096, false)
        assertFalse(textOnly.enabled)
        assertEquals(LocalImageInput.MODEL_WITHOUT_VISION, textOnly.notice)
    }

    @Test fun anInterruptedStartKeepsVisionOff() {
        val plan = LocalVisionPlanner.plan(declared(LocalModelBackend.CPU), LocalModelBackend.CPU, 4_096, true)
        assertFalse(plan.enabled)
        assertEquals(LocalImageInput.VISION_DISABLED_AFTER_CRASH, plan.notice)
    }

    @Test fun visionRunsOnTheTextBackendWhenAllowedAndNeverGpuNextToACpuEngine() {
        assertEquals(LocalModelBackend.GPU, LocalVisionPlanner.plan(declared(LocalModelBackend.CPU, LocalModelBackend.GPU),
            LocalModelBackend.GPU, 4_096, false).backend)
        assertEquals(LocalModelBackend.CPU, LocalVisionPlanner.plan(declared(LocalModelBackend.CPU),
            LocalModelBackend.GPU, 4_096, false).backend)
        assertEquals(LocalModelBackend.CPU, LocalVisionPlanner.plan(declared(), LocalModelBackend.CPU, 4_096, false).backend)
        val gpuOnly = LocalVisionPlanner.plan(declared(LocalModelBackend.GPU), LocalModelBackend.CPU, 4_096, false)
        assertFalse(gpuOnly.enabled)
        assertEquals(LocalImageInput.VISION_BACKEND_UNAVAILABLE, gpuOnly.notice)
    }

    @Test fun pictureCountFollowsTheContextWindow() {
        // 4096 - 512 preface - 256 framing - 512 answer - 256 question = 2560 → four pictures of 560 tokens.
        val conservative = LocalVisionPlanner.plan(declared(LocalModelBackend.CPU), LocalModelBackend.CPU, 4_096, false)
        assertEquals(4, conservative.maxImages)
        assertEquals(560, conservative.tokensPerImage)
        assertNull(conservative.notice)
        assertEquals(LocalImageInput.LOCAL_HARD_MAX_IMAGES, LocalVisionPlanner.plan(declared(LocalModelBackend.CPU,
            tokens = 280), LocalModelBackend.CPU, 8_192, false).maxImages)
        assertEquals(LocalVisionPlanner.DEFAULT_TOKENS_PER_IMAGE, LocalVisionPlanner.plan(declared(LocalModelBackend.CPU,
            tokens = null), LocalModelBackend.CPU, 4_096, false).tokensPerImage)
        assertEquals(LocalVisionPlanner.DEFAULT_TOKENS_PER_IMAGE, LocalVisionPlanner.plan(declared(LocalModelBackend.CPU,
            tokens = 0), LocalModelBackend.CPU, 4_096, false).tokensPerImage)
        val tiny = LocalVisionPlanner.plan(declared(LocalModelBackend.CPU), LocalModelBackend.CPU, 1_500, false)
        assertFalse(tiny.enabled)
        assertEquals(LocalImageInput.CONTEXT_TOO_SMALL, tiny.notice)
    }

    private class MemoryStore : LocalVisionStartStore {
        override var pendingModel: String? = null
        override var disabledModels: Set<String> = emptySet()
    }

    @Test fun aStartThatNeverEndedDisablesVisionForThatModelUntilTheOwnerSwitchesItBackOn() {
        val store = MemoryStore()
        val guard = LocalVisionStartGuard(store)
        assertTrue(guard.admit("model-a"))
        guard.starting("model-a")
        // The process died inside the native start: the next process finds the marker.
        val next = LocalVisionStartGuard(store)
        assertFalse(next.admit("model-a"))
        assertNull(store.pendingModel)
        assertTrue(next.disabled("model-a"))
        assertTrue(next.admit("model-b"))
        assertTrue(next.reenable())
        assertTrue(next.admit("model-a"))
        assertFalse(next.reenable())
    }

    @Test fun aStartThatEndedLeavesNoMarker() {
        val store = MemoryStore()
        val guard = LocalVisionStartGuard(store)
        guard.starting("model-a")
        guard.ended()
        assertNull(store.pendingModel)
        assertTrue(LocalVisionStartGuard(store).admit("model-a"))
    }
}
