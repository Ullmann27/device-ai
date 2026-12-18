package at.heinz.deviceai.avatar.stagecraft

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.FileNotFoundException

/** The Activity's side of the figure stage: the last snapshot, the one listener, the installed figure's folder. */
class FigureStageRelayTest {
    private fun relay(shown: () -> Boolean = { true }, open: (String) -> java.io.InputStream? = { null },
                      list: () -> Array<String>? = { null }, log: (String) -> Unit = {}) =
        FigureStageRelay(shown, { false }, open, list, log)

    @Test fun handsEverySnapshotToTheListenerAndKeepsTheLastWhileTheStageIsShown() {
        var shown = true
        val relay = relay(shown = { shown })
        assertNull(relay.snapshot())
        val seen = mutableListOf<JSONObject>()
        relay.watch { seen += it }
        val first = JSONObject().put("n", 1)
        val second = JSONObject().put("n", 2)
        relay.presented(first)
        relay.presented(second)
        assertEquals(listOf(first, second), seen)
        assertSame(second, relay.snapshot())
        // A closed stage has no snapshot to read, however recent the last one was.
        shown = false
        assertNull(relay.snapshot())
        relay.watch(null)
        relay.presented(JSONObject())
        assertEquals(2, seen.size)
    }

    @Test fun aFailingListenerNeverBreaksTheStagesOwnUpdate() {
        val log = mutableListOf<String>()
        val relay = relay(log = { log += it })
        relay.watch { error("kaputt") }
        val snapshot = JSONObject()
        relay.presented(snapshot)
        assertSame(snapshot, relay.snapshot())
        assertEquals(listOf("Figur: IllegalStateException"), log)
    }

    @Test fun readsTheManifestFromTheFigureFolderAndRefusesWhatCannotBeRead() {
        val asked = mutableListOf<String>()
        val text = "{\"schema\":\"${FigureShelf.SCHEMA}\"}"
        assertEquals(text, relay(open = { asked += it; text.byteInputStream() }).manifest())
        assertEquals(listOf(FigureStage.MANIFEST), asked)
        assertNull(relay(open = { null }).manifest())
        assertNull(relay(open = { throw FileNotFoundException(it) }).manifest())
        assertEquals("continuum-command03/assets/figure", FigureStage.FOLDER)
        assertEquals("figure.json", FigureStage.MANIFEST)
    }

    @Test fun aFileIsThereOnlyWhenTheFolderListsIt() {
        assertTrue(relay(list = { arrayOf("a.glb", "b.glb") }).hasFile("b.glb"))
        assertFalse(relay(list = { arrayOf("a.glb") }).hasFile("b.glb"))
        assertFalse(relay(list = { emptyArray() }).hasFile("a.glb"))
        assertFalse(relay(list = { null }).hasFile("a.glb"))
        assertFalse(relay(list = { throw java.io.IOException("weg") }).hasFile("a.glb"))
    }

    @Test fun readsAtMostOneCharacterMoreThanAManifestMayHave() {
        val limit = FigureShelf.MAX_MANIFEST_CHARS + 1
        val huge = "x".repeat(limit * 3)
        val read = FigureStageRelay.boundedText(ByteArrayInputStream(huge.toByteArray()))
        assertEquals(limit, read.length)
        // Parsing it refuses it as too large, without the rest of the file ever being read.
        assertFalse(FigureShelf.parse(read).ok)
        assertEquals("Körper – Größe", FigureStageRelay.boundedText("Körper – Größe".byteInputStream()))
        assertEquals("", FigureStageRelay.boundedText(ByteArrayInputStream(ByteArray(0))))
        assertEquals("abc", FigureStageRelay.boundedText("abcdef".byteInputStream(), limit = 3))
    }
}
