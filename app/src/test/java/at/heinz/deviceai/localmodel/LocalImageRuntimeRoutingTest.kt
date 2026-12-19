package at.heinz.deviceai.localmodel

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * The interface default sends nothing, the selector keeps pictures on the device unless the request carries an
 * approval, and every gating wrapper gates image generations too (behaviour for the thermal guard, source for the
 * memory and accelerator guards whose Android/controller dependencies are not built here).
 */
class LocalImageRuntimeRoutingTest {
    private class Recording(private val support: LocalImageSupport = LocalImageSupport(4, null)) : LocalModelRuntime {
        val seen = mutableListOf<LocalImageRequest>()
        override val state: LocalModelState = LocalModelState.READY
        override val loadedModel: ImportedLocalModel? = null
        override val imageSupport: LocalImageSupport get() = support
        override fun load(id: String, version: String, callback: (Result<ImportedLocalModel>) -> Unit) = error("unused")
        override fun unload(callback: (Result<Unit>) -> Unit) = callback(Result.success(Unit))
        override fun stream(prompt: String, callback: LocalInferenceCallback) = error("unused")
        override fun streamImages(request: LocalImageRequest, callback: LocalInferenceCallback) {
            seen += request
            callback.onEvent(LocalInferenceEvent.TextDelta("ok"))
        }
        override fun cancel() {}
    }

    /** Implements only what the interface requires: the image entry is the honest default. */
    private class TextOnly : LocalModelRuntime {
        override val state: LocalModelState = LocalModelState.READY
        override val loadedModel: ImportedLocalModel? = null
        override fun load(id: String, version: String, callback: (Result<ImportedLocalModel>) -> Unit) = error("unused")
        override fun unload(callback: (Result<Unit>) -> Unit) = callback(Result.success(Unit))
        override fun stream(prompt: String, callback: LocalInferenceCallback) = error("unused")
        override fun cancel() {}
    }

    private fun request(approved: Boolean = false): LocalImageRequest {
        val base = LocalImageRequest(listOf(LocalImage(ByteArray(8) { 3 }, 4, 4, LocalImage.JPEG)), "Was ist das?",
            LocalImageSource.PHOTO)
        return if (approved) base.withApproval(ClaudeImageRequest.approve(base, 0L)) else base
    }

    @Test fun aRuntimeWithoutImagePathFailsHonestlyAndSendsNothing() {
        val events = mutableListOf<LocalInferenceEvent>()
        val runtime = TextOnly()
        runtime.streamImages(request()) { events += it }
        assertEquals(listOf<LocalInferenceEvent>(LocalInferenceEvent.Failed(LocalImageInput.RUNTIME_WITHOUT_IMAGES)), events)
        assertFalse(runtime.imageSupport.available)
    }

    @Test fun picturesStayOnTheDeviceEvenWhenClaudeIsTheBrain() {
        val local = Recording()
        val claude = Recording(LocalImageSupport(20, null))
        val selector = SelectableModelRuntime(local, claude) { true }
        selector.streamImages(request()) {}
        assertEquals(1, local.seen.size)
        assertEquals(0, claude.seen.size)
        assertEquals(4, selector.imageSupport.maxImages)
    }

    @Test fun onlyAnApprovedRequestReachesTheCloudRuntime() {
        val local = Recording()
        val claude = Recording()
        val selector = SelectableModelRuntime(local, claude) { false }
        selector.streamImages(request(approved = true)) {}
        assertEquals(0, local.seen.size)
        assertEquals(1, claude.seen.size)
    }

    @Test fun theThermalGuardRefusesImageGenerationsWhenTheDeviceIsHot() {
        val native = Recording()
        val events = mutableListOf<LocalInferenceEvent>()
        LocalModelThermalGuard.wrap(native) { LocalModelThermalGuard.SEVERE }.streamImages(request()) { events += it }
        assertEquals(listOf<LocalInferenceEvent>(LocalInferenceEvent.Failed(LocalModelThermalGuard.PAUSED_THERMAL)), events)
        assertTrue(native.seen.isEmpty())
        LocalModelThermalGuard.wrap(native) { 0 }.streamImages(request()) {}
        assertEquals(1, native.seen.size)
    }

    private val root = if (File("src/main/java").isDirectory) File(".") else File("app")
    private fun source(name: String) = File(root, "src/main/java/at/heinz/deviceai/localmodel/$name").readText()
    private fun flat(text: String) = text.replace(Regex("\\s+"), " ")

    @Test fun everyGatingWrapperOverridesTheImageEntry() {
        assertTrue(flat(source("LocalModelHost.kt")).contains(
            "override fun streamImages(request: LocalImageRequest, callback: LocalInferenceCallback) = start(callback) { native.streamImages(request, it) }"))
        assertTrue(flat(source("LocalModelAcceleration.kt")).contains(
            "override fun streamImages(request: LocalImageRequest, callback: LocalInferenceCallback) = guarded(callback) { delegate.streamImages(request, it) }"))
        assertTrue(flat(source("LocalModelThermalGuard.kt")).contains(
            "override fun streamImages(request: LocalImageRequest, callback: LocalInferenceCallback) = guarded(callback) { delegate.streamImages(request, it) }"))
        val native = flat(source("LiteRtLmLocalModelRuntime.kt"))
        assertTrue(native.contains("override fun streamImages(request: LocalImageRequest, callback: LocalInferenceCallback)"))
        assertTrue(native.contains("LocalImageInput.localRefusal(request, plan.maxImages)"))
        // Vision backend and picture count are set only from a plan that the file's declaration allowed.
        assertTrue(native.contains("visionBackend = vision.first"))
        assertTrue(native.contains("maxNumImages = vision.second"))
        assertTrue(native.contains("if (!vision.enabled) return startEngine(model, file, backend(target), contextCapacity, null) to vision"))
        assertTrue(native.contains("val marked = runCatching { visionGuard?.starting(model.sha256) }.isSuccess"))
        val cloud = flat(source("ClaudeModelRuntime.kt"))
        assertTrue(cloud.contains("ClaudeImageRequest.refusal(request, imageApprovals, System.currentTimeMillis())"))
        assertTrue(cloud.contains("tools = emptyList(), messages = listOf(ClaudeImageRequest.message(request))"))
        assertTrue(flat(source("LocalModelHost.kt")).contains("visionGuard = LocalVisionStartHost.guard(app)"))
    }
}
