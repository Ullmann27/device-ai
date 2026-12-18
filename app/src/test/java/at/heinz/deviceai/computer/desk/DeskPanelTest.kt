package at.heinz.deviceai.computer.desk

import at.heinz.deviceai.ui.Command03HoloDeck
import at.heinz.deviceai.ui.Command03HoloScene
import at.heinz.deviceai.ui.Command03HoloScript
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DeskPanelTest {
    /** A tiny, complete JPEG-shaped byte sequence (SOI … EOI); content is irrelevant to the page contract. */
    private val jpeg = byteArrayOf(0xff.toByte(), 0xd8.toByte(), 1, 2, 3, 4, 5, 0xff.toByte(), 0xd9.toByte())

    @Test fun displayIsExactlyTheHoloComputerContract() {
        val uri = checkNotNull(DeskPanel.jpegDataUri(jpeg))
        val display = DeskPanel.display("Beispiel-App", DeskStatus.LIVE, "Ziel gewählt", uri, .5625f,
            marker = DeskMarker(.5f, .1656f, "als Nächstes", DeskMarkerMode.MACHEN))
        assertEquals("computer", display.getString("kind"))
        assertEquals("Computer", display.getString("title"))
        assertEquals("Ziel gewählt", display.getString("note"))
        val screen = display.getJSONObject("screen")
        assertEquals("Beispiel-App", screen.getString("app"))
        assertEquals("LIVE", screen.getString("status"))
        assertFalse(screen.getBoolean("halt"))
        assertEquals(uri, screen.getString("thumbDataUri"))
        assertEquals(.5625, screen.getDouble("aspect"), 1e-9)
        val marker = display.getJSONObject("marker")
        assertEquals(.5, marker.getDouble("x"), 1e-9)
        assertEquals(.1656, marker.getDouble("y"), 1e-9)
        assertEquals("als Nächstes", marker.getString("label"))
        assertEquals("machen", marker.getString("mode"))
        assertEquals(setOf("kind", "title", "note", "screen", "marker"), display.keys().asSequence().toSet())
    }

    @Test fun everyStatusAndHaltTravelsAsTheWordsThePageKnows() {
        for (status in DeskStatus.values()) {
            val screen = DeskPanel.display("App", status, halt = status == DeskStatus.HALT).getJSONObject("screen")
            assertEquals(status.name, screen.getString("status"))
            assertEquals(status == DeskStatus.HALT, screen.getBoolean("halt"))
            assertFalse(screen.has("thumbDataUri"))
        }
        assertEquals(setOf("LIVE", "PAUSIERT", "FREIGABE", "HALT"), DeskStatus.values().map { it.name }.toSet())
        assertEquals(setOf("zeigen", "machen"), DeskMarkerMode.values().map { it.wire }.toSet())
    }

    @Test fun nothingButAReducedJpegBecomesAPreview() {
        assertNull(DeskPanel.jpegDataUri(byteArrayOf(1, 2, 3, 4)))
        assertNull(DeskPanel.jpegDataUri(byteArrayOf(0xff.toByte(), 0xd8.toByte(), 0, 0)))
        assertNull(DeskPanel.jpegDataUri(ByteArray(160_000).also {
            it[0] = 0xff.toByte(); it[1] = 0xd8.toByte(); it[it.size - 2] = 0xff.toByte(); it[it.size - 1] = 0xd9.toByte()
        }))
        assertTrue(DeskPanel.validThumb(DeskPanel.jpegDataUri(jpeg)))
        assertFalse(DeskPanel.validThumb("data:image/png;base64,AAAA"))
        assertFalse(DeskPanel.validThumb("data:image/jpeg;base64,<script>"))
        val display = DeskPanel.display("App", DeskStatus.LIVE, thumbDataUri = "data:image/png;base64,AAAA", aspect = 9f)
        assertFalse(display.getJSONObject("screen").has("thumbDataUri"))
        assertFalse(display.getJSONObject("screen").has("aspect"))
    }

    @Test fun textIsPlainAndBounded() {
        val display = DeskPanel.display("A\u0000pp  \u0007" + "x".repeat(80), DeskStatus.PAUSIERT, "n".repeat(200))
        val app = display.getJSONObject("screen").getString("app")
        assertEquals(DeskPanel.MAX_APP, app.length)
        assertTrue(app.startsWith("App x"))
        assertTrue(app.endsWith("…"))
        assertEquals(DeskPanel.MAX_NOTE, display.getString("note").length)
        assertEquals("Computer", DeskPanel.display("  ", DeskStatus.LIVE).getJSONObject("screen").getString("app"))
        assertFalse(DeskPanel.display("App", DeskStatus.LIVE, "").has("note"))
    }

    @Test fun viewportPutsWindowTargetsOnThePicture() {
        val view = DeskViewport(0f, .25f, 1f, .75f)
        val (x, y) = checkNotNull(view.map(.5f, .5f))
        assertEquals(.5f, x, 1e-6f); assertEquals(.5f, y, 1e-6f)
        assertNull(view.map(.5f, .1f))
        assertEquals(.5f to .5f, DeskViewport.WHOLE.map(.5f, .5f))
        assertNull(DeskWatch.viewport(.5f, 0f, .5f, 1f))
        assertTrue(runCatching { DeskMarker(1.1f, 0f, "x", DeskMarkerMode.ZEIGEN) }.isFailure)
    }

    @Test fun digestSeparatesDifferentPictures() {
        val other = jpeg.copyOf().also { it[3] = 9 }
        assertEquals(DeskPanel.digest(jpeg), DeskPanel.digest(jpeg.copyOf()))
        assertNotEquals(DeskPanel.digest(jpeg), DeskPanel.digest(other))
    }

    @Test fun theComputerWindowTakesTheLargeScreenFromAHologramOfAnEarlierTurnOnly() {
        // Gegenprüfung: a hologram standing from the question before kept the window off the stage, so the live picture
        // lay under the room, was reported hidden and the task stopped before its first input, without a word.
        val deck = Command03HoloDeck()
        fun hologram(title: String) = Command03HoloScript.Cue(Command03HoloScene.SCENE, 0.0,
            JSONObject().put("kind", "scene").put("title", title).put("parts", org.json.JSONArray()).toString())
        assertTrue(deck.present("s", "Zeig mir einen Motor", listOf(hologram("Motor")), staged = false, finished = true))
        deck.beginTurn("s")
        assertEquals("scene", deck.snapshot("s").getString("mode"))
        assertTrue(deck.panel(DeskPanel.display("Beispiel-App", DeskStatus.FREIGABE, "Wartet auf deine Freigabe")))
        val during = deck.snapshot("s")
        assertEquals("big", during.getString("mode"))
        assertEquals("computer", during.getJSONObject("big").getString("kind"))
        // The hologram is not gone: it stands again once the window leaves.
        assertTrue(deck.clearPanel(DeskPanel.KIND))
        val after = deck.snapshot("s")
        assertEquals("scene", after.getString("mode"))
        assertEquals("Motor", after.getJSONObject("big").getString("title"))
        // This answer's own hologram stays in front of the window, as before; so does a navigation instrument's rule.
        assertTrue(deck.panel(DeskPanel.display("Beispiel-App", DeskStatus.LIVE)))
        deck.present("s", "Und ein Getriebe", listOf(hologram("Getriebe")), staged = false, finished = true)
        assertEquals("Getriebe", deck.snapshot("s").getJSONObject("big").getString("title"))
        val other = Command03HoloDeck()
        other.present("s", "Zeig mir einen Motor", listOf(hologram("Motor")), staged = false, finished = true)
        other.beginTurn("s")
        other.panel(JSONObject().put("kind", "navigation").put("title", "Navigation"))
        assertEquals("scene", other.snapshot("s").getString("mode"))
    }

    @Test fun clearingTheComputerWindowLeavesAnotherAreasInstrument() {
        val deck = Command03HoloDeck()
        val navigation = JSONObject().put("kind", "navigation").put("title", "Navigation")
        assertTrue(deck.panel(navigation))
        assertFalse(deck.clearPanel(DeskPanel.KIND))
        assertEquals("navigation", deck.snapshot("s").getJSONObject("big").getString("kind"))
        assertTrue(deck.panel(DeskPanel.display("App", DeskStatus.LIVE)))
        val big = deck.snapshot("s").getJSONObject("big")
        assertEquals("computer", big.getString("kind"))
        assertTrue(big.getBoolean("standing"))
        assertTrue(deck.clearPanel(DeskPanel.KIND))
        // Gegenprüfung: the navigation display waited behind the window and stands again (before, it was gone for good).
        assertEquals("navigation", deck.snapshot("s").getJSONObject("big").getString("kind"))
        assertFalse(deck.clearPanel(DeskPanel.KIND))
        assertTrue(deck.panel(null))
        assertTrue(deck.snapshot("s").isNull("big"))
    }

    @Test fun anotherAreasInstrumentNeitherReplacesNorRemovesTheWindowOfARunningTask() {
        // Gegenprüfung: the navigation lane offers its display again on every guidance update and ends with panel(null).
        // Both replaced or removed the window of a running computer task; its live picture was then covered, reported
        // hidden, and the task stopped without a word.
        val deck = Command03HoloDeck()
        fun navigation(eta: String) = JSONObject().put("kind", "navigation").put("title", "Navigation").put("note", eta)
        assertTrue(deck.panel(navigation("12 min")))
        assertTrue(deck.panel(DeskPanel.display("Beispiel-App", DeskStatus.LIVE)))
        assertTrue(deck.panel(navigation("11 min")))
        assertEquals("computer", deck.snapshot("s").getJSONObject("big").getString("kind"))
        assertTrue(deck.panel(null))
        assertEquals("computer", deck.snapshot("s").getJSONObject("big").getString("kind"))
        assertTrue(deck.panel(navigation("10 min")))
        assertEquals("big", deck.snapshot("s").getString("mode"))
        assertTrue(deck.clearPanel(DeskPanel.KIND))
        val back = deck.snapshot("s").getJSONObject("big")
        assertEquals("navigation", back.getString("kind"))
        assertEquals("10 min", back.getString("note"))
    }
}
