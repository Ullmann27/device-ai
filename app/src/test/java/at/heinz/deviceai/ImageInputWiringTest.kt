package at.heinz.deviceai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Source wiring of the image input in AgentActivity (Robolectric does not load here, see NavStageWiringTest):
 * the sentence lane, Android's picker, STOP, the stale-result checks, no persistence of the answer and the single
 * place that creates a cloud approval.
 */
class ImageInputWiringTest {
    private val root = if (File("src/main/java").isDirectory) File(".") else File("app")
    private val activity = File(root, "src/main/java/at/heinz/deviceai/AgentActivity.kt").readText()
    private fun flat(text: String) = text.replace(Regex("\\s+"), " ")

    /** Body of the first function whose declaration starts with [signature] (brace matched). */
    private fun body(signature: String): String {
        val start = activity.indexOf(signature)
        assertTrue("missing: $signature", start >= 0)
        val open = activity.indexOf('{', start)
        var depth = 0
        for (index in open until activity.length) {
            when (activity[index]) {
                '{' -> depth++
                '}' -> if (--depth == 0) return activity.substring(open, index + 1)
            }
        }
        error("unbalanced: $signature")
    }

    @Test fun pickerCodesAreUniqueAndHandled() {
        assertEquals(1, Regex("const val IMAGE_ANALYSIS_REQUEST = 2252").findAll(activity).count())
        assertEquals(1, Regex("const val VIDEO_ANALYSIS_REQUEST = 2253").findAll(activity).count())
        assertEquals(1, Regex("= 2252\\b").findAll(activity).count())
        assertEquals(1, Regex("= 2253\\b").findAll(activity).count())
        val result = flat(body("override fun onActivityResult("))
        assertTrue(result.contains("IMAGE_ANALYSIS_REQUEST, VIDEO_ANALYSIS_REQUEST -> {"))
        assertTrue(result.contains("if (!currentImageSelection(selection)) return"))
        assertTrue(result.contains("if (foregroundLearningActive) analyzeSelectedImage(returned) else pendingReturnedImage = returned"))
    }

    @Test fun theSentenceLaneSitsAfterOpenQuestionsAndBeforeOwnerTalk() {
        val send = body("private fun sendCurrentInput(")
        val open = send.indexOf("ownerOpenQuestions.serve(request)")
        val image = send.indexOf("at.heinz.deviceai.vision.OwnerImageIntent.parse(request)")
        val talk = send.indexOf("ownerTalk.handle(request)")
        assertTrue(open in 0 until image)
        assertTrue(image < talk)
        assertTrue(flat(send).contains("selectedBot == null && !neuralCoach.isActive() && computerController?.active != true) { " +
            "at.heinz.deviceai.vision.OwnerImageIntent.parse(request)?.let { intent -> handleOwnerImageIntent(intent, request) return } }"))
    }

    @Test fun withoutAnImageCapableModelTheOwnerHearsWhyAndNoPickerOpens() {
        val handle = flat(body("private fun handleOwnerImageIntent("))
        assertTrue(handle.contains("val support = localRuntime.imageSupport if (!support.available) { addAssistantMessage(support.notice"))
        assertTrue(handle.contains("ImageAnswerText.IDENTIFY_REFUSAL"))
        assertTrue(handle.contains("LocalVisionStartHost.guard(this).reenable()"))
        val picker = flat(body("private fun openImagePicker("))
        assertTrue(picker.contains("ImagePickerIntents.create(video), requestCode"))
        assertTrue(picker.contains("ImagePickerIntents.fallback(video), requestCode"))
        assertTrue(picker.contains("ImageAnswerText.PICKER_UNAVAILABLE"))
    }

    @Test fun stopNewChatAndPauseEndTheImageInput() {
        assertTrue(body("private fun cancelLocalRequest(preserveContinuousMode: Boolean").contains("clearImageInput()"))
        val clear = flat(body("private fun clearImageInput("))
        assertTrue(clear.contains("imageInputGeneration++ pendingImageSelection = null pendingReturnedImage = null"))
        assertTrue(clear.contains("imageCloudDialog?.let { runCatching { it.dismiss() } }"))
        assertEquals(2, Regex("clearImageInput\\(\\)").findAll(activity).count() - 1)
        assertTrue(flat(body("override fun onPause(")).contains("pendingReturnedImage = null"))
        assertTrue(flat(body("override fun onResume(")).contains("pendingReturnedImage?.let { returned -> pendingReturnedImage = null analyzeSelectedImage(returned) }"))
    }

    @Test fun answersRunThroughTheGatedChainAndAreNotStored() {
        val step = flat(body("private fun runImageStep("))
        assertTrue(step.contains("activeChatCancellation = cancellation activeLocalRequest = true"))
        assertTrue(step.contains("localAgentExecutor.execute {"))
        assertTrue(step.contains("if (isFinishing || isDestroyed || activeChatCancellation !== cancellation) return@runOnUiThread"))
        assertTrue(step.contains("if (generation != imageInputGeneration || !currentImageSelection(selection)) return@runOnUiThread"))
        assertEquals(3, Regex("persist = false").findAll(step).count())
        assertTrue(step.contains("if (failure is java.util.concurrent.CancellationException) return@fold"))
        val answer = flat(body("private fun localImageAnswer("))
        assertTrue(answer.contains("generateLocal(cancellation) { callback -> localRuntime.streamImages(request, callback) }"))
        assertTrue(answer.contains("generated.failure?.let { return ImageStep.Refused(at.heinz.deviceai.vision.ImageAnswerText.failure(it)) }"))
    }

    @Test fun theCloudApprovalExistsOnlyBehindTheOwnersYes() {
        assertEquals(1, Regex("ClaudeImageRequest\\.approve\\(").findAll(activity).count())
        val cloud = flat(body("private fun startCloudVideo("))
        assertTrue(cloud.contains("ClaudeImageRequest.approve(request, System.currentTimeMillis())"))
        assertTrue(cloud.contains("ImageInputReader.Encoding.JPEG"))
        // At the owner's tap the cloud prerequisites are checked again (internet switched off meanwhile: nothing sent).
        assertTrue(cloud.indexOf("cloudImageRefusal(selection.request)?.let") in 0 until cloud.indexOf("ClaudeImageRequest.approve("))
        assertTrue(cloud.startsWith("{ if (imageLaneBusy(selection)) return"))
        val offer = flat(body("private fun offerLongVideo("))
        assertTrue(offer.contains("val refusal = cloudImageRefusal(selection.request)"))
        assertTrue(offer.contains(".setPositiveButton(\"Ja, einmalig senden\") { _, _ -> imageCloudDialog = null " +
            "if (generation != imageInputGeneration || !currentImageSelection(selection)) return@setPositiveButton " +
            "startCloudVideo(selection, uri, offer.plan.cloudFramesMillis) }"))
        assertFalse(offer.substringBefore(".setPositiveButton").contains("startCloudVideo("))
        val admission = flat(body("private fun cloudImageRefusal("))
        assertTrue(admission.contains("NetworkTurnConstraint.forbidsExternalSpeech(request)"))
        assertTrue(admission.contains("internetMode = internetConsent.mode"))
    }

    @Test fun noNewPermissionOrStageElementIsNeeded() {
        val manifest = File(root, "src/main/AndroidManifest.xml").readText()
        listOf("READ_MEDIA_IMAGES", "READ_MEDIA_VIDEO", "READ_EXTERNAL_STORAGE", "READ_MEDIA_VISUAL_USER_SELECTED")
            .forEach { assertFalse(it, manifest.contains(it)) }
        val pickers = File(root, "src/main/java/at/heinz/deviceai/vision/ImageInputReader.kt").readText()
        assertTrue(pickers.contains("const val ACTION_PICK_IMAGES = \"android.provider.action.PICK_IMAGES\""))
        assertTrue(pickers.contains("Intent(Intent.ACTION_GET_CONTENT)"))
        assertNotNull(Regex("retriever\\.release\\(\\)").find(pickers))
    }
}
