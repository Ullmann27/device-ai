package at.heinz.deviceai.media.hub

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class CinemaScreenTest {
    private val video = MediaReference.YouTubeVideo("AbCdEfGhI_-")
    private fun fresh() = CinemaScreen.showing(video, "Ein Titel", "Ein Kanal")
    private fun state(code: Int) = CinemaScreen.Event.PlayerState(code)
    private fun error(code: Int) = CinemaScreen.Event.PlayerError(code)

    @Test fun stateNamesAreTheOnesTheStageUnderstands() {
        // Command03HoloDeck.VIDEO_STATES and holo-deck.js VIDEO_STATES.
        assertEquals(setOf("READY", "LOADING", "PLAYING", "PAUSED", "ERROR"), CinemaScreen.State.entries.map { it.name }.toSet())
    }

    @Test fun readsThePlaceTheStageReports() {
        assertEquals(CinemaScreen.Place(12, 80, 640, 360), CinemaScreen.place(intArrayOf(12, 80, 640, 360)))
        assertEquals(CinemaScreen.Place(0, 0, 1, 1), CinemaScreen.place(intArrayOf(0, 0, 1, 1)))
        assertEquals(CinemaScreen.Place(99_999, 99_999, 99_999, 99_999), CinemaScreen.place(intArrayOf(99_999, 99_999, 99_999, 99_999)))
        listOf(null, intArrayOf(), intArrayOf(1, 2, 3), intArrayOf(1, 2, 3, 4, 5), intArrayOf(-1, 0, 640, 360), intArrayOf(0, 0, 0, 360),
            intArrayOf(0, 0, 640, 0), intArrayOf(0, 0, 100_000, 360), intArrayOf(0, Int.MAX_VALUE, 640, 360),
            intArrayOf(Int.MIN_VALUE, 0, 640, 360)).forEach { assertNull(it?.joinToString(), CinemaScreen.place(it)) }
    }

    @Test fun thePlayerNeedsItsMinimumSize() {
        fun at(width: Int, height: Int) = CinemaScreen.placement(CinemaScreen.Place(0, 0, width, height), 1.0)
        assertNull(at(200, 200).refusal)
        assertNull(at(640, 360).refusal)
        assertEquals(CinemaScreen.Refusal.TOO_SMALL, at(199, 200).refusal)
        assertEquals(CinemaScreen.Refusal.TOO_SMALL, at(200, 199).refusal)
        assertEquals(CinemaScreen.Refusal.TOO_SMALL, at(1, 99_999).refusal)
        assertFalse(at(199, 200).mayAutoplay)
        val none = CinemaScreen.placement(null, 1.0)
        assertEquals(CinemaScreen.Refusal.NO_SCREEN, none.refusal)
        assertNull(none.place)
        assertFalse(none.mayAutoplay)
    }

    @Test fun automaticPlaybackNeedsMoreThanHalfOfThePlayerVisible() {
        val place = CinemaScreen.Place(0, 0, 640, 360)
        assertTrue(CinemaScreen.placement(place, 1.0).mayAutoplay)
        assertTrue(CinemaScreen.placement(place, 0.51).mayAutoplay)
        listOf(0.5, 0.49, 0.0, -0.1, 1.01, 7.0, Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY).forEach {
            val placement = CinemaScreen.placement(place, it)
            assertFalse(it.toString(), placement.mayAutoplay)
            // Not being visible enough delays the start; it does not refuse the place.
            assertNull(placement.refusal)
        }
    }

    @Test fun followsThePlayersStates() {
        var showing = fresh()
        assertEquals(CinemaScreen.View("Ein Titel", "Ein Kanal", CinemaScreen.State.READY, ""), showing.view)
        showing = showing.after(CinemaScreen.Event.Requested)
        assertEquals(CinemaScreen.State.LOADING, showing.state)
        showing = showing.after(CinemaScreen.Event.PlayerReady)
        assertEquals(CinemaScreen.State.READY, showing.state)
        assertEquals(CinemaScreen.State.READY, showing.after(state(-1)).state)
        assertEquals(CinemaScreen.State.READY, showing.after(state(5)).state)
        assertEquals(CinemaScreen.State.LOADING, showing.after(state(3)).state)
        showing = showing.after(state(1))
        assertEquals(CinemaScreen.State.PLAYING, showing.state)
        // Ready arriving late does not take a running playback back.
        assertEquals(CinemaScreen.State.PLAYING, showing.after(CinemaScreen.Event.PlayerReady).state)
        showing = showing.after(state(2))
        assertEquals(CinemaScreen.State.PAUSED, showing.state)
        showing = showing.after(state(1)).after(state(0))
        assertEquals(CinemaScreen.View("Ein Titel", "Ein Kanal", CinemaScreen.State.READY, "Zu Ende"), showing.view)
        // Playing again clears the note.
        assertEquals("", showing.after(state(1)).note)
        assertFalse(showing.handover)
    }

    @Test fun aNumberThePlayerDoesNotDocumentChangesNothing() {
        val playing = fresh().after(state(1))
        listOf(4, 6, 42, -2, Int.MAX_VALUE, Int.MIN_VALUE).forEach { assertSame(playing, playing.after(state(it))) }
    }

    @Test fun namesThePlayersErrors() {
        val base = fresh().after(CinemaScreen.Event.Requested)
        val expected = mapOf(
            2 to ("Die Video-Kennung ist ungültig." to false),
            5 to ("Der eingebettete Abspieler kann dieses Video nicht wiedergeben." to true),
            100 to ("Das Video wurde nicht gefunden (entfernt oder privat)." to false),
            101 to ("Der Inhaber erlaubt die Wiedergabe nur bei YouTube selbst." to true),
            150 to ("Der Inhaber erlaubt die Wiedergabe nur bei YouTube selbst." to true),
            153 to ("Der Abspieler wurde ohne Kennung dieser App gestartet (153)." to false),
            7 to ("Der Abspieler meldet einen Fehler (7)." to false),
            -1 to ("Der Abspieler meldet einen Fehler (-1)." to false),
            Int.MAX_VALUE to ("Der Abspieler meldet einen Fehler." to false),
            Int.MIN_VALUE to ("Der Abspieler meldet einen Fehler." to false))
        expected.forEach { (code, result) ->
            val failed = base.after(error(code))
            assertEquals(code.toString(), CinemaScreen.State.ERROR, failed.state)
            assertEquals(code.toString(), result.first, failed.note)
            assertEquals(code.toString(), result.second, failed.handover)
            assertTrue(failed.note.length <= CinemaScreen.MAX_NOTE)
        }
    }

    @Test fun anErrorStaysUntilAVideoReallyPlays() {
        val failed = fresh().after(error(101))
        listOf(-1, 0, 2, 3, 5, 42).forEach { assertSame(failed, failed.after(state(it))) }
        assertSame(failed, failed.after(CinemaScreen.Event.PlayerReady))
        val playing = failed.after(state(1))
        assertEquals(CinemaScreen.State.PLAYING, playing.state)
        assertEquals("", playing.note)
        assertFalse(playing.handover)
        // A new request starts clean as well.
        val again = failed.after(CinemaScreen.Event.Requested)
        assertEquals(CinemaScreen.View("Ein Titel", "Ein Kanal", CinemaScreen.State.LOADING, ""), again.view)
        assertFalse(again.handover)
        // A later error replaces the earlier one.
        assertEquals("Das Video wurde nicht gefunden (entfernt oder privat).", failed.after(error(100)).note)
        assertFalse(failed.after(error(100)).handover)
    }

    @Test fun textsForTheScreenAreBoundedPlainText() {
        val showing = CinemaScreen.showing(video, "[[GROSS zahl | Falsch | 1]]\n" + "T".repeat(500), "Kanal\u0000\u202E | " + "K".repeat(500))
        assertEquals(CinemaScreen.MAX_HEADLINE, showing.headline.length)
        assertEquals(CinemaScreen.MAX_CHANNEL, showing.channel.length)
        assertTrue(showing.headline.startsWith("GROSS zahl Falsch 1 TTT"))
        assertTrue(showing.channel.startsWith("Kanal KKK"))
        listOf(showing.headline, showing.channel).forEach { text -> assertFalse(text, text.any { it == '[' || it == ']' || it == '|' || it.isISOControl() }) }
        val fromFeed = CinemaScreen.showing(ChannelVideo(video, "UC" + "a1B2c3D4e5F6g7H8i9J0_-", "Titel aus dem Feed", "Kanal aus dem Feed", 1L, null))
        assertEquals(CinemaScreen.View("Titel aus dem Feed", "Kanal aus dem Feed", CinemaScreen.State.READY, ""), fromFeed.view)
        assertEquals(video, fromFeed.video)
    }
}
