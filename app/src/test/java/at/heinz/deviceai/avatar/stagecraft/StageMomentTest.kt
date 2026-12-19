package at.heinz.deviceai.avatar.stagecraft

import at.heinz.deviceai.avatar.AvatarState
import at.heinz.deviceai.avatar.stagecraft.StageMoment.OwnerWish
import at.heinz.deviceai.avatar.stagecraft.StageMoment.Place
import at.heinz.deviceai.avatar.stagecraft.StageMoment.Quality
import at.heinz.deviceai.avatar.stagecraft.StageMoment.Room
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Reading the stage's snapshot into a [StageMoment]: strict tokens, bounded input, the head when in doubt. */
class StageMomentTest {
    /** A snapshot shaped like the one of `syncCommand03HtmlState` with the Holo-Deck's `holo` field. */
    private fun snapshot(mode: Any? = "talk", focus: Any? = JSONObject.NULL, open: Any? = true,
                         displays: JSONArray = displays("D1", "D3"), board: Any? = JSONObject.NULL,
                         presence: Any? = "SPEAKING", quality: Any? = "FULL", busy: Any? = false,
                         cloudBrain: Any? = true, scene: Any? = JSONObject.NULL): JSONObject =
        JSONObject().put("busy", busy).put("speaking", true).put("presence", presence).put("quality", quality)
            .put("cloudBrain", cloudBrain).put("scene", scene)
            .put("holo", JSONObject().put("revision", 7).put("open", open).put("mode", mode).put("title", "Frage")
                .put("focus", focus).put("caption", "").put("displays", displays).put("board", board)
                .put("big", JSONObject.NULL).put("screen", JSONObject.NULL).put("shown", 2).put("queue", JSONArray()))

    private fun displays(vararg slots: String): JSONArray =
        JSONArray(slots.map { JSONObject().put("slot", it).put("live", true).put("kind", "zahl").put("tone", "cyan") })

    @Test fun readsTheSnapshotOfAnAnswerBeingExplained() {
        val moment = StageMoment.fromSnapshot(snapshot(focus = "D3", board = JSONObject().put("title", "Herleitung")), narrow = false)
        assertEquals(StageMoment(readable = true, deckOpen = true, room = Room.TALK, focus = Place.D3, displays = 2,
            board = true, presence = AvatarState.SPEAKING, quality = Quality.FULL, resting = false, workScene = false,
            narrow = false, wish = OwnerWish.AUTO), moment)
        assertTrue(moment.hasExhibit)
    }

    @Test fun readsEveryRoomAndEveryPlace() {
        for (room in Room.entries) assertEquals(room, StageMoment.fromSnapshot(snapshot(mode = room.token), narrow = false).room)
        for (place in Place.entries) assertEquals(place, StageMoment.fromSnapshot(snapshot(focus = place.token), narrow = false).focus)
        assertEquals("GROSS", Place.BIG.token)
        assertEquals("SZENE", Place.SCENE.token)
        assertEquals(listOf("talk", "big", "scene", "cinema"), Room.entries.map { it.token })
    }

    @Test fun passesTheWishAndTheWidthThrough() {
        val moment = StageMoment.fromSnapshot(snapshot(), narrow = true, wish = OwnerWish.BODY)
        assertTrue(moment.narrow)
        assertEquals(OwnerWish.BODY, moment.wish)
    }

    @Test fun aSnapshotWithoutTheHoloDeckIsAQuietReadableStage() {
        val plain = JSONObject().put("presence", "IDLE").put("quality", "BALANCED").put("busy", false).put("cloudBrain", true)
        val moment = StageMoment.fromSnapshot(plain, narrow = false)
        assertTrue(moment.readable)
        assertFalse(moment.deckOpen)
        assertEquals(Room.TALK, moment.room)
        assertEquals(0, moment.displays)
        assertFalse(moment.hasExhibit)
        assertEquals(Quality.BALANCED, moment.quality)
    }

    @Test fun noSnapshotIsUnreadableAndNeverACoolDevice() {
        val moment = StageMoment.fromSnapshot(null, narrow = true, wish = OwnerWish.BODY)
        assertFalse(moment.readable)
        assertEquals(Quality.REDUCED, moment.quality)
        assertTrue(moment.narrow)
        assertEquals(OwnerWish.BODY, moment.wish)
        assertFalse(StageMoment.fromSnapshot(JSONObject(), narrow = false).readable)
    }

    @Test fun unknownOrMistypedMandatoryValuesMakeTheMomentUnreadable() {
        val broken = listOf(
            snapshot(mode = "Talk"), snapshot(mode = "talk "), snapshot(mode = ""), snapshot(mode = 3), snapshot(mode = JSONObject.NULL),
            snapshot(mode = "hologram"), snapshot(presence = "speaking"), snapshot(presence = "DANCING"), snapshot(presence = 1),
            snapshot(presence = JSONObject.NULL), snapshot(quality = "full"), snapshot(quality = "ULTRA"), snapshot(quality = true),
            snapshot(quality = JSONObject.NULL))
        for (json in broken) {
            val moment = StageMoment.fromSnapshot(json, narrow = false)
            assertFalse(json.toString(), moment.readable)
        }
        // An unreadable tier is never taken for a cool device.
        assertEquals(Quality.REDUCED, StageMoment.fromSnapshot(snapshot(quality = "ULTRA"), narrow = false).quality)
    }

    @Test fun theSwitchIsOnlyOnWhenItIsTheBooleanTrue() {
        for (value in listOf<Any>("true", 1, "on", JSONObject.NULL, false))
            assertFalse(value.toString(), StageMoment.fromSnapshot(snapshot(open = value), narrow = false).deckOpen)
        assertTrue(StageMoment.fromSnapshot(snapshot(open = true), narrow = false).deckOpen)
    }

    @Test fun anUnknownPlaceIsNoPlaceButKeepsTheMomentReadable() {
        for (focus in listOf<Any>("D5", "d1", "TAFEL", "AKT", "", 2, JSONObject(), "D1\n", " D1", "x".repeat(100_000))) {
            val moment = StageMoment.fromSnapshot(snapshot(focus = focus), narrow = false)
            assertTrue(moment.readable)
            assertNull(moment.focus)
        }
    }

    @Test fun oversizedTokensAreNotLookedAt() {
        val long = "talk" + " ".repeat(200_000)
        assertFalse(StageMoment.fromSnapshot(snapshot(mode = long), narrow = false).readable)
        assertFalse(StageMoment.fromSnapshot(snapshot(presence = "SPEAKING".repeat(50_000)), narrow = false).readable)
        assertFalse(StageMoment.fromSnapshot(snapshot(quality = "F".repeat(25)), narrow = false).readable)
    }

    @Test fun countsOnlyLiveDisplaysOfTheFourSlotsAndEachOnce() {
        val list = JSONArray()
            .put(JSONObject().put("slot", "D1").put("live", true))
            .put(JSONObject().put("slot", "D1").put("live", true))          // the same slot again
            .put(JSONObject().put("slot", "D2").put("live", false))         // not showing
            .put(JSONObject().put("slot", "D3").put("live", "true"))        // not a boolean
            .put(JSONObject().put("slot", "GROSS").put("live", true))       // not one of the four
            .put(JSONObject().put("slot", 4).put("live", true))
            .put("D4").put(JSONObject.NULL).put(JSONArray())
            .put(JSONObject().put("slot", "D4").put("live", true))
        assertEquals(2, StageMoment.fromSnapshot(snapshot(displays = list), narrow = false).displays)
        assertEquals(0, StageMoment.fromSnapshot(snapshot(displays = JSONArray()), narrow = false).displays)
        assertEquals(4, StageMoment.fromSnapshot(snapshot(displays = displays("D1", "D2", "D3", "D4")), narrow = false).displays)
    }

    @Test fun aHugeDisplayListIsOnlyReadAtItsStart() {
        val list = JSONArray()
        repeat(16) { list.put(JSONObject().put("slot", "X$it").put("live", true)) }
        repeat(100_000) { list.put(JSONObject().put("slot", "D${it % 4 + 1}").put("live", true)) }
        val moment = StageMoment.fromSnapshot(snapshot(displays = list), narrow = false)
        assertTrue(moment.readable)
        assertEquals(0, moment.displays)
    }

    @Test fun theBoardCountsOnlyAsAnObject() {
        assertTrue(StageMoment.fromSnapshot(snapshot(board = JSONObject()), narrow = false).board)
        for (value in listOf<Any>("Herleitung", true, 1, JSONArray(), JSONObject.NULL))
            assertFalse(value.toString(), StageMoment.fromSnapshot(snapshot(board = value), narrow = false).board)
    }

    @Test fun aWorkSceneNeedsItsKind() {
        assertTrue(StageMoment.fromSnapshot(snapshot(scene = JSONObject().put("kind", "mail").put("since", 5)), narrow = false).workScene)
        for (value in listOf<Any>(JSONObject(), JSONObject().put("kind", ""), JSONObject().put("kind", 7), "mail", true, JSONObject.NULL))
            assertFalse(value.toString(), StageMoment.fromSnapshot(snapshot(scene = value), narrow = false).workScene)
    }

    @Test fun theStageRestsWhileTheDeviceItselfComputes() {
        fun resting(presence: String, busy: Boolean, cloudBrain: Any?) =
            StageMoment.fromSnapshot(snapshot(presence = presence, busy = busy, cloudBrain = cloudBrain), narrow = false).resting
        // The cloud brain computes elsewhere: never resting.
        for (presence in AvatarState.entries) for (busy in listOf(true, false)) assertFalse(resting(presence.name, busy, true))
        // The device computes: busy, or a presence during which the model works.
        assertTrue(resting("SPEAKING", busy = true, cloudBrain = false))
        assertTrue(resting("THINKING", busy = false, cloudBrain = false))
        assertTrue(resting("RESEARCHING", busy = false, cloudBrain = false))
        assertTrue(resting("LEARNING", busy = false, cloudBrain = false))
        assertFalse(resting("SPEAKING", busy = false, cloudBrain = false))
        assertFalse(resting("IDLE", busy = false, cloudBrain = false))
        assertFalse(resting("LISTENING", busy = false, cloudBrain = false))
        // Only the boolean true says "cloud"; anything else is taken as the device's own model.
        assertTrue(resting("THINKING", busy = false, cloudBrain = "true"))
        assertTrue(resting("THINKING", busy = false, cloudBrain = JSONObject.NULL))
    }

    @Test fun theWaermeRestLevelRestsTheStageAtEveryLevelButAwake() {
        // Board 050: the body only at rest level "awake". Without the record (today's snapshot) nothing changes.
        fun resting(rest: Any?) = StageMoment.fromSnapshot(snapshot(presence = "IDLE", cloudBrain = true)
            .also { if (rest != null) it.put("rest", rest) }, narrow = false).resting
        assertFalse(resting(null))
        assertFalse(resting(JSONObject.NULL))
        assertFalse(resting(JSONObject().put("level", "awake").put("frameCap", 30)))
        assertTrue(resting(JSONObject().put("level", "calm").put("frameCap", 12)))
        assertTrue(resting(JSONObject().put("level", "still")))
        // A record that cannot be read is no permission to move.
        for (value in listOf<Any>(JSONObject(), JSONObject().put("level", "AWAKE"), JSONObject().put("level", 1),
            JSONObject().put("level", JSONObject.NULL), "awake", true, 0)) assertTrue(value.toString(), resting(value))
        // The rest level only adds rest: a device that computes rests whatever the level says.
        assertTrue(StageMoment.fromSnapshot(snapshot(presence = "THINKING", cloudBrain = false)
            .put("rest", JSONObject().put("level", "awake")), narrow = false).resting)
        // Everything else of the moment is read as before.
        val calm = StageMoment.fromSnapshot(snapshot(focus = "D1").put("rest", JSONObject().put("level", "calm")), narrow = false)
        assertEquals(StageMoment.fromSnapshot(snapshot(focus = "D1"), narrow = false).copy(resting = true), calm)
    }

    @Test fun readRefusesDisplayCountsTheRoomCannotHave() {
        fun read(displays: Int) = StageMoment.read(deckOpen = true, mode = "talk", focus = null, displays = displays,
            board = false, presence = "IDLE", quality = "FULL", busy = false, cloudBrain = true, workScene = false, narrow = false)
        for (count in 0..4) { assertTrue(read(count).readable); assertEquals(count, read(count).displays) }
        for (count in listOf(-1, 5, Int.MAX_VALUE, Int.MIN_VALUE)) {
            assertFalse(read(count).readable)
            assertEquals(0, read(count).displays)
        }
    }

    @Test fun readRefusesMissingTokens() {
        fun read(mode: String?, presence: String?, quality: String?) = StageMoment.read(deckOpen = true, mode = mode,
            focus = "D1", displays = 1, board = false, presence = presence, quality = quality, busy = false,
            cloudBrain = true, workScene = false, narrow = false)
        assertTrue(read("big", "SPEAKING", "FULL").readable)
        assertFalse(read(null, "SPEAKING", "FULL").readable)
        assertFalse(read("big", null, "FULL").readable)
        assertFalse(read("big", "SPEAKING", null).readable)
        // What could be read is still there, the rest is the quiet default.
        val partly = read(null, null, null)
        assertEquals(Room.TALK, partly.room)
        assertEquals(AvatarState.IDLE, partly.presence)
        assertEquals(Quality.REDUCED, partly.quality)
        assertEquals(Place.D1, partly.focus)
    }

    @Test fun somethingToExplainIsADisplayTheBoardTheLargeScreenOrAHologram() {
        val empty = StageMoment.QUIET.copy(deckOpen = true)
        assertFalse(empty.hasExhibit)
        assertTrue(empty.copy(displays = 1).hasExhibit)
        assertTrue(empty.copy(board = true).hasExhibit)
        assertTrue(empty.copy(room = Room.BIG).hasExhibit)
        assertTrue(empty.copy(room = Room.SCENE).hasExhibit)
        // A video is watched, not explained.
        assertFalse(empty.copy(room = Room.CINEMA).hasExhibit)
    }

    @Test fun theQuietMomentIsReadableAndAsksForNothing() {
        val quiet = StageMoment.QUIET
        assertTrue(quiet.readable)
        assertFalse(quiet.deckOpen)
        assertFalse(quiet.hasExhibit)
        assertEquals(OwnerWish.AUTO, quiet.wish)
        assertEquals(AvatarState.IDLE, quiet.presence)
    }
}
