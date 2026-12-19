package at.heinz.deviceai.vision

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Gegenprüfung Paket 8: the open picture question kept across a rebuilt activity (Fold7 unfolded, process ended while
 * the photo picker was in front). Fictitious chat ids only.
 */
class SavedImageQuestionTest {
    private val photoCode = 2252
    private val videoCode = 2253
    private val photo = SavedImageQuestion("chat-test-a", "Was ist auf dem Foto?", false, true, photoCode)
    private val video = SavedImageQuestion("chat-test-a", "Was passiert in dem Video?", true, true, videoCode)

    private fun restore(saved: SavedImageQuestion, session: String = "chat-test-a") =
        SavedImageQuestion.restore(saved, session, photoCode, videoCode)

    @Test fun anOpenPictureQuestionIsRestoredIntoItsOwnChat() {
        assertEquals(photo, restore(photo))
        assertEquals(video, restore(video))
    }

    @Test fun anotherChatOrAnotherPickerNeverReceivesIt() {
        assertNull(restore(photo, session = "chat-test-b"))
        assertNull(restore(photo.copy(requestCode = videoCode)))
        assertNull(restore(video.copy(requestCode = photoCode)))
        assertNull(restore(photo.copy(requestCode = -1)))
        // The owner's words decide photo or video, not a flag that disagrees with them.
        assertNull(restore(photo.copy(video = true, requestCode = videoCode)))
    }

    @Test fun wordsThatAreNoPictureQuestionAreNotRestored() {
        listOf("", "Wo sind meine Fotos?", "Wer ist auf dem Foto?", "Bildeingang wieder einschalten",
            "Was ist auf dem Foto? " + "bitte ".repeat(60)
        ).forEach { assertNull(it, restore(photo.copy(request = it))) }
    }

    @Test fun theCloudVoiceIsDecidedAgainFromTheOwnersWords() {
        val local = photo.copy(request = "Beschreibe das Foto, antworte nur lokal")
        assertFalse(restore(local)!!.allowMaya)
        assertFalse(restore(photo.copy(allowMaya = false))!!.allowMaya)
        assertTrue(restore(photo)!!.allowMaya)
    }

    @Test fun onlyTheWordsAndTheirFrameAreKept() {
        // No picture, no URI: the saved state holds the chat id, the owner's words, photo/video, voice and the code.
        assertEquals(setOf("session", "request", "video", "allowMaya", "requestCode"),
            SavedImageQuestion::class.java.declaredFields.filter { !java.lang.reflect.Modifier.isStatic(it.modifiers) }
                .map { it.name }.toSet())
        assertEquals("continuum_image_selection_v1", SavedImageQuestion.STATE_KEY)
    }
}
