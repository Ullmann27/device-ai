package at.heinz.deviceai.localmodel

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Image bounds, request checks, fingerprint and the fixed instruction text (all data fictional). */
class LocalImageInputTest {
    private fun image(edge: Int = 512, bytes: Int = 1_000, mime: String = LocalImage.PNG, seed: Byte = 1) =
        LocalImage(ByteArray(bytes) { seed }, edge, edge / 2, mime)

    private fun photo(vararg images: LocalImage, question: String = "Was ist auf dem Foto?") =
        LocalImageRequest(images.toList(), question, LocalImageSource.PHOTO)

    @Test fun scalingKeepsAspectRatioAndNeverEnlarges() {
        assertEquals(1_024 to 768, LocalImageInput.scaledSize(4_000, 3_000, 1_024))
        assertEquals(768 to 1_024, LocalImageInput.scaledSize(3_000, 4_000, 1_024))
        assertEquals(800 to 600, LocalImageInput.scaledSize(800, 600, 1_024))
        assertEquals(1_024 to 1, LocalImageInput.scaledSize(30_000, 10, 1_024))
    }

    @Test fun decodeSubsamplingStaysAboveTheTargetAndBoundsMemory() {
        assertEquals(2, LocalImageInput.sampleSize(4_000, 3_000, 1_024))
        assertEquals(1, LocalImageInput.sampleSize(1_000, 800, 1_024))
        assertEquals(16, LocalImageInput.sampleSize(20_000, 20_000, 1_024))
        // A huge target would keep 50 000 px edges; the pixel bound forces coarser decoding (32 → 3125² px).
        assertEquals(32, LocalImageInput.sampleSize(100_000, 100_000, 50_000))
    }

    @Test fun requestsOutsideTheBoundsAreRefusedBeforeAnythingIsSent() {
        assertEquals(LocalImageInput.EMPTY, LocalImageInput.refusal(photo(), maxImages = 4))
        assertEquals(LocalImageInput.TOO_MANY, LocalImageInput.refusal(photo(image(), image()), maxImages = 1))
        assertEquals(LocalImageInput.EDGE_TOO_LARGE, LocalImageInput.refusal(photo(image(edge = 2_000)), maxImages = 4))
        assertEquals(LocalImageInput.TOO_LARGE,
            LocalImageInput.refusal(photo(image(bytes = LocalImageInput.LOCAL_MAX_IMAGE_BYTES + 1)), maxImages = 4))
        assertEquals(LocalImageInput.QUESTION_INVALID, LocalImageInput.refusal(photo(image(), question = " "), maxImages = 4))
        assertEquals(LocalImageInput.BAD_FORMAT, LocalImageInput.refusal(
            LocalImageRequest(listOf(image()), "Was passiert?", LocalImageSource.VIDEO_FRAMES), maxImages = 4))
        assertNull(LocalImageInput.refusal(photo(image()), maxImages = 4))
    }

    @Test fun theOnDeviceCheckNeverExceedsTheHardCeiling() {
        val nine = Array(9) { image() }
        assertEquals(LocalImageInput.TOO_MANY, LocalImageInput.localRefusal(photo(*nine), maxImages = 100))
        assertNull(LocalImageInput.localRefusal(photo(*Array(8) { image() }), maxImages = 100))
    }

    @Test fun onlyPngAndJpegAreAccepted() {
        assertTrue(runCatching { LocalImage(ByteArray(4), 2, 2, "image/gif") }.isFailure)
        assertTrue(runCatching { LocalImage(ByteArray(0), 2, 2, LocalImage.PNG) }.isFailure)
    }

    @Test fun fingerprintNamesExactlyThisContent() {
        val base = photo(image(seed = 1))
        assertEquals(base.fingerprint(), photo(image(seed = 1)).fingerprint())
        assertNotEquals(base.fingerprint(), photo(image(seed = 2)).fingerprint())
        assertNotEquals(base.fingerprint(), photo(image(seed = 1), question = "Was steht da?").fingerprint())
        assertEquals(64, base.fingerprint().length)
    }

    @Test fun theInstructionForbidsIdentifyingPeopleAndCarriesTheQuestion() {
        val text = LocalImageInput.prompt(photo(image(), question = "Was ist auf dem Foto?"))
        assertTrue(text.contains("Identifiziere keine Personen"))
        assertTrue(text.contains("Gesichtserkennung"))
        assertTrue(text.endsWith("Frage des Besitzers: Was ist auf dem Foto?"))
        val video = LocalImageInput.prompt(LocalImageRequest(listOf(image(), image()), "Was passiert?",
            LocalImageSource.VIDEO_FRAMES, listOf(5_000L, 65_000L)))
        assertTrue(video.contains("2 Einzelbilder"))
        assertTrue(video.contains("bei 0:05, 1:05"))
    }

    @Test fun clockFormatsFramePositions() {
        assertEquals("0:05", LocalImageInput.clock(5_000))
        assertEquals("1:02:06", LocalImageInput.clock(3_726_000))
    }

    @Test fun everyFailureCodeHasItsOwnHonestSentence() {
        val generic = LocalImageInput.ownerMessage("SOMETHING_ELSE")
        listOf(LocalImageInput.RUNTIME_WITHOUT_IMAGES, LocalImageInput.MODEL_NOT_LOADED, LocalImageInput.MODEL_WITHOUT_VISION,
            LocalImageInput.VISION_DISABLED_AFTER_CRASH, LocalImageInput.VISION_START_FAILED,
            LocalImageInput.VISION_BACKEND_UNAVAILABLE, LocalImageInput.CONTEXT_TOO_SMALL, LocalImageInput.EMPTY,
            LocalImageInput.TOO_MANY, LocalImageInput.TOO_LARGE, LocalImageInput.BAD_FORMAT,
            LocalImageInput.QUESTION_INVALID, LocalImageInput.CLOUD_NOT_APPROVED).forEach { code ->
            assertTrue(code, LocalImageInput.isImageCode(code))
            assertNotEquals(code, generic, LocalImageInput.ownerMessage(code))
        }
        assertFalse(LocalImageInput.isImageCode("LOCAL_MODEL_PAUSED_THERMAL"))
        assertTrue(LocalImageInput.ownerMessage(LocalImageInput.MODEL_WITHOUT_VISION).contains("Gemma 4 E4B"))
    }

    @Test fun theRuntimeSupportDefaultIsHonestlyEmpty() {
        assertFalse(LocalImageSupport.NONE.available)
        assertEquals(LocalImageInput.ownerMessage(LocalImageInput.RUNTIME_WITHOUT_IMAGES), LocalImageSupport.NONE.notice)
    }
}
